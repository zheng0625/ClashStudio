"""Offline socket-level regression against a pinned real Mihomo executable.
No device changes: upstream DNS, echo targets, downstream proxy and core use loopback.
SKIP_SYSTEM_IPV6_CHECK is set only in the child fixture: host IPv6 loopback, no global prefix needed.
"""
import argparse, contextlib, ipaddress, json, os, socket, socketserver, struct, subprocess, tempfile, threading, time
from pathlib import Path

def rx(s,n):
    b=b''
    while len(b)<n:
        v=s.recv(n-len(b))
        if not v: raise EOFError()
        b+=v
    return b

def query(host,q):
    return struct.pack('!6H',7,256,1,0,0,0)+b''.join(bytes([len(x)])+x.encode() for x in host.split('.'))+b'\0'+struct.pack('!HH',q,1)

def question(b):
    o=12; parts=[]
    while b[o]:
        n=b[o];parts.append(b[o+1:o+n+1].decode());o+=n+1
    return '.'.join(parts),struct.unpack('!H',b[o+1:o+3])[0],o+5

def dns_reply(b):
    host,q,end=question(b)
    if q==28: time.sleep(.25)
    ip={'only4':{1:'127.0.0.1'},'only6':{28:'::1'},'both':{1:'127.0.0.1',28:'::1'}}.get(host.split('.')[0],{}).get(q)
    rec=b''
    if ip:
        a=ipaddress.ip_address(ip).packed
        rec=b'\xc0\x0c'+struct.pack('!HHIH',q,1,10,len(a))+a
    return b[:2]+struct.pack('!5H',0x8180,1,int(bool(ip)),0,0)+b[12:end]+rec

class DNS(socketserver.BaseRequestHandler):
    def handle(self):
        b,s=self.request;s.sendto(dns_reply(b),self.client_address)
class Echo(socketserver.BaseRequestHandler):
    def handle(self): self.request.sendall(b'family='+str(self.server.address_family.value).encode()+b' '+self.request.recv(30))
class Forward(socketserver.BaseRequestHandler):
    def handle(self):
        s=self.request;v,n=rx(s,2);rx(s,n);s.sendall(b'\x05\x00')
        _,cmd,_,t=rx(s,4);assert cmd==1
        if t==3: h=rx(s,rx(s,1)[0]).decode()
        else:h=str(ipaddress.ip_address(rx(s,4 if t==1 else 16)))
        port=struct.unpack('!H',rx(s,2))[0]
        # mock remote SOCKS resolver knows these private test names, no system DNS
        h={'only4.fixture.test':'127.0.0.1','only6.fixture.test':'::1','both.fixture.test':'::1'}.get(h,h)
        with socket.create_connection((h,port),3) as dest:
            s.sendall(b'\x05\x00\x00\x01'+bytes(6));dest.sendall(s.recv(30));s.sendall(dest.recv(100))
class TCP(socketserver.ThreadingTCPServer):
    daemon_threads=True;allow_reuse_address=True
class TCP6(TCP):address_family=socket.AF_INET6
class UDP(socketserver.ThreadingUDPServer):daemon_threads=True
def start(stack,kind,host,handler,port=0):
    srv=stack.enter_context(kind((host,port),handler));threading.Thread(target=srv.serve_forever,daemon=True).start();stack.callback(srv.shutdown)
    return srv.server_address[1]
def listener_pair():
    # Mihomo binds both UDP and TCP. Windows excludes different dynamic port ranges
    # for the two protocols; probing UDP alone makes this fixture intermittently fail.
    while True:
        with contextlib.ExitStack() as stack:
            ports=[]
            try:
                for _ in range(2):
                    tcp=stack.enter_context(socket.socket());tcp.bind(('127.0.0.1',0))
                    port=tcp.getsockname()[1]
                    udp=stack.enter_context(socket.socket(socket.AF_INET,socket.SOCK_DGRAM));udp.bind(('127.0.0.1',port))
                    ports.append(port)
                return ports
            except OSError:continue
def resolve(port,h,q,tcp=False):
    dat=query(h,q)
    with socket.socket(socket.AF_INET,socket.SOCK_STREAM if tcp else socket.SOCK_DGRAM) as s:
        s.settimeout(5);s.connect(('127.0.0.1',port))
        if tcp:s.sendall(struct.pack('!H',len(dat))+dat);out=rx(s,struct.unpack('!H',rx(s,2))[0])
        else:s.send(dat);out=s.recv(4096)
    if not struct.unpack('!H',out[6:8])[0]:return None
    return str(ipaddress.ip_address(out[-(4 if q==1 else 16):]))
def dial(port,dst,ep):
    try: packed=ipaddress.ip_address(dst).packed;address=(b'\x01' if len(packed)==4 else b'\x04')+packed
    except ValueError: address=b'\x03'+bytes([len(dst)])+dst.encode()
    with socket.create_connection(('127.0.0.1',port),4) as s:
        s.sendall(b'\x05\x01\x00');assert rx(s,2)==b'\x05\x00'
        s.sendall(b'\x05\x01\x00'+address+struct.pack('!H',ep));_,rc,_,at=rx(s,4);assert rc==0,(dst,rc)
        rx(s,(4 if at==1 else 16)+2);s.sendall(b'test');r=s.recv(100);assert r.endswith(b' test'),(dst,r);return r
def main(exe):
    with contextlib.ExitStack() as stack:
        dp=start(stack,UDP,'127.0.0.1',DNS)
        ep=start(stack,TCP,'127.0.0.1',Echo)
        start(stack,TCP6,'::1',Echo,ep);fp=start(stack,TCP,'127.0.0.1',Forward)
        checks=0
        for mode in ('fake-ip','redir-host'):
            for proxy in (False,True):
                with tempfile.TemporaryDirectory() as tmp:
                    mp,rp=listener_pair()
                    c={'mixed-port':mp,'allow-lan':False,'bind-address':'127.0.0.1','ipv6':True,'mode':'rule','log-level':'debug',
                       'dns':{'enable':True,'ipv6':True,'ipv6-timeout':1000,'enhanced-mode':mode,'listen':f'127.0.0.1:{rp}',
                              'fake-ip-range':'198.19.0.1/16','fake-ip-range6':'fdfe:dcba:9877::1/64',
                              'nameserver':[f'udp://127.0.0.1:{dp}']},
                       'proxies':[{'name':'fixture','type':'socks5','server':'127.0.0.1','port':fp}],
                       'rules':['MATCH,'+('fixture' if proxy else 'DIRECT')]}
                    f=Path(tmp)/'config.yaml';f.write_text(json.dumps(c))
                    with open(Path(tmp)/'core.log','w+') as log:
                        proc=subprocess.Popen([exe,'-d',tmp,'-f',str(f)],stdout=log,stderr=subprocess.STDOUT,env={**os.environ,'SKIP_SYSTEM_IPV6_CHECK':'true'})
                        try:
                            # The port can accept before the core has a working provider.
                            # Verify the data plane once; never retry an actual matrix case.
                            deadline=time.monotonic()+6
                            while True:
                                if proc.poll() is not None:log.seek(0);raise RuntimeError(log.read())
                                try:
                                    assert dial(mp,'127.0.0.1',ep).endswith(b' test')
                                    break
                                except (OSError,EOFError,AssertionError):
                                    if time.monotonic()>=deadline:raise
                                    time.sleep(.05)
                            for name in ('only4','only6','both'):
                                h=f'{name}.fixture.test'
                                for q in (1,28):
                                    a=resolve(rp,h,q);assert a==resolve(rp,h,q,True);checks+=1
                                    if mode=='redir-host':
                                        expected=(('127.0.0.1' if q==1 else '::1') if name=='both' or name==('only4' if q==1 else 'only6') else None)
                                        assert a==expected,(mode,h,q,a,expected)
                                    else:assert ipaddress.ip_address(a) in ipaddress.ip_network('198.19.0.0/16' if q==1 else 'fdfe:dcba:9877::/64')
                                    if a:
                                        r=dial(mp,a,ep);checks+=1
                                        if name!='both':assert r==f'family={socket.AF_INET.value if name=="only4" else socket.AF_INET6.value} test'.encode(),r
                        except Exception:
                            time.sleep(.2);log.flush();log.seek(0);print(mode,proxy,proc.poll(),log.read(),flush=True);raise
                        finally: proc.terminate();proc.wait(5)
                    print(mode, 'SOCKS' if proxy else 'DIRECT','OK',flush=True)
        print(checks,'checks (DNS UDP/TCP + SOCKS TCP echo)')
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('core');main(str(Path(p.parse_args().core).resolve()))
