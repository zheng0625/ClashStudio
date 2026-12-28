"""Real TUN smoke: IPv4 and IPv6 packets → fake addresses → IPv4/IPv6-only origins.
Run inside a disposable Linux network namespace; refuses the host namespace.
No host routes, WAN, credentials, OS-wide settings, or physical phone are used.
sudo unshare --net -- python3 scripts/test-mihomo-dualstack-tun.py /absolute/path/to/mihomo
"""
import contextlib, importlib.util, json, os, socket, subprocess, sys, tempfile, threading, time
from pathlib import Path
p = Path(__file__).with_name('test-mihomo-dualstack.py')
spec = importlib.util.spec_from_file_location('fixture', p)
fx = importlib.util.module_from_spec(spec); spec.loader.exec_module(fx)
def ip(*args): subprocess.run(['ip',*args],check=True)
class UdpEcho(fx.socketserver.BaseRequestHandler):
    def handle(self):
        data,s=self.request;s.sendto(b'udp-'+str(self.server.address_family.value).encode()+b':'+data,self.client_address)
class Udp6(fx.UDP):address_family=socket.AF_INET6
def main(core):
    assert os.geteuid()==0 and os.readlink('/proc/self/ns/net')!=os.readlink('/proc/1/ns/net'),'use a fresh root network namespace'
    # A fresh namespace starts with only lo. Never operate on a production namespace.
    assert [n for _,n in socket.if_nameindex()]==['lo']
    ip('link','set','lo','up');ip('-6','addr','add','fd00:9988::1/128','dev','lo')
    with contextlib.ExitStack() as stack, tempfile.TemporaryDirectory() as tmp:
        dp=fx.start(stack,fx.UDP,'127.0.0.1',fx.DNS)
        ep=fx.start(stack,fx.TCP,'127.0.0.1',fx.Echo);fx.start(stack,fx.TCP6,'::1',fx.Echo,ep)
        up=fx.start(stack,fx.UDP,'127.0.0.1',UdpEcho);fx.start(stack,Udp6,'::1',UdpEcho,up)
        c={'mode':'direct','ipv6':True,'log-level':'debug','dns':{'enable':True,'ipv6':True,'ipv6-timeout':1000,'enhanced-mode':'fake-ip',
           'fake-ip-range':'198.19.0.1/16','fake-ip-range6':'fdfe:dcba:9877::1/64','nameserver':[f'udp://127.0.0.1:{dp}']},
           'tun':{'enable':True,'device':'fixturetun','stack':'gvisor','auto-route':False,'auto-detect-interface':False,
           'inet4-address':['198.19.0.1/30'],'inet6-address':['fdfe:dcba:9876::1/126'],
           'dns-hijack':['198.19.0.2:53','[fdfe:dcba:9876::2]:53'],'mtu':1500}}
        f=Path(tmp)/'config.yaml';f.write_text(json.dumps(c))
        with open(Path(tmp)/'fixture.log','w+') as log:
            proc=subprocess.Popen([core,'-d',tmp,'-f',str(f)],stdout=log,stderr=subprocess.STDOUT)
            try:
                for _ in range(150):
                    if proc.poll() is not None:raise RuntimeError('core stopped')
                    if 'fixturetun' in [n for _,n in socket.if_nameindex()]:break
                    time.sleep(.03)
                ip('link','set','fixturetun','up');time.sleep(.3)
                ip('route','replace','198.19.0.0/16','dev','fixturetun');ip('-6','route','replace','fdfe:dcba:9877::/64','dev','fixturetun')
                # Mihomo can derive its own v6 interface address from the v6 fake-ip pool on Linux.
                ip('-6','route','replace','fdfe:dcba:9876::2/128','dev','fixturetun')
                checks=0
                for domain in ('only4','only6','both'):
                    for q in (1,28):
                        family=socket.AF_INET if q==1 else socket.AF_INET6
                        dns='198.19.0.2' if q==1 else 'fdfe:dcba:9876::2'
                        msg=fx.query(domain+'.fixture.test',q)
                        with socket.socket(family,socket.SOCK_DGRAM) as s:
                            s.settimeout(5);s.sendto(msg,(dns,53));reply=s.recv(4096)
                        end=fx.question(reply)[2]
                        assert len(reply)>end
                        dst=str(fx.ipaddress.ip_address(reply[-(4 if q==1 else 16):]))
                        with socket.socket(family,socket.SOCK_STREAM) as s:
                            s.settimeout(6);s.connect((dst,ep));s.sendall(b'probe');result=s.recv(100)
                            assert result.endswith(b' probe'),result
                            if domain!='both': assert result.startswith(b'family='+str((socket.AF_INET if domain=='only4' else socket.AF_INET6).value).encode()),result
                        with socket.socket(family,socket.SOCK_DGRAM) as s:
                            s.settimeout(6);s.sendto(b'probe',(dst,up));result=s.recv(100)
                            assert result.endswith(b':probe'),result
                            if domain!='both': assert result.startswith(b'udp-'+str((socket.AF_INET if domain=='only4' else socket.AF_INET6).value).encode()),result
                        print('TUN DNS, TCP, UDP:',domain,'via',dst,'OK',flush=True);checks+=3
                print(checks,'TUN checks')
            except Exception:
                log.flush();log.seek(0);print(log.read());raise
            finally:proc.terminate();proc.wait(5)
if __name__=='__main__':main(str(Path(sys.argv[1]).resolve()))
