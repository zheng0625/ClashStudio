"""Exercise real Mihomo + the production Java relay with a deterministic stand-in for Android DnsResolver.
On desktop Mihomo's 'system' uses desktop resolver internals. Substitute the same
loopback endpoint as the Android bridge would register, only in this fixture.
"""
import contextlib, importlib.util, ipaddress, json, os, socket, struct, subprocess, sys, tempfile, time
from pathlib import Path
p=Path(__file__).with_name('test-mihomo-dualstack.py')
spec=importlib.util.spec_from_file_location('fx',p);fx=importlib.util.module_from_spec(spec);spec.loader.exec_module(fx)
root=p.resolve().parents[1]
def response(b):
    h,q,end=fx.question(b)
    if h.startswith('alias.'):
        # Answer includes canonical target and its address, exactly as upstream recursive DNS.
        alias=b'\x05only6\x07fixture\x04test\x00'
        cname=b'\xc0\x0c'+struct.pack('!HHIH',5,1,20,len(alias))+alias
        extra=b''
        if q==28:
            data=ipaddress.ip_address('::1').packed
            extra=alias+struct.pack('!HHIH',28,1,20,len(data))+data
        return b[:2]+struct.pack('!5H',0x8180,1,1+bool(extra),0,0)+b[12:end]+cname+extra
    return fx.dns_reply(b)
class DNS(fx.socketserver.BaseRequestHandler):
    def handle(self): b,s=self.request;s.sendto(response(b),self.client_address)
class Missing(fx.socketserver.BaseRequestHandler):
    def handle(self):
        b,s=self.request; _,_,end=fx.question(b)
        s.sendto(b[:2]+struct.pack('!5H',0x8182,1,0,0,0)+b[12:end],self.client_address)
def main(core):
    with contextlib.ExitStack() as stack, tempfile.TemporaryDirectory() as work:
        dp=fx.start(stack,fx.UDP,'127.0.0.1',DNS)
        missing=fx.start(stack,fx.UDP,'127.0.0.1',Missing)
        ep=fx.start(stack,fx.TCP,'127.0.0.1',fx.Echo);fx.start(stack,fx.TCP6,'::1',fx.Echo,ep)
        bridge=root/'android/app/src/main/java/studio/clash/android/SystemDnsRelay.java'
        subprocess.run(['javac','-d',work,str(bridge),str(root/'scripts/SystemDnsRelayFixture.java')],check=True)
        java=subprocess.Popen(['java','-cp',work,'studio.clash.android.SystemDnsRelayFixture',str(dp)],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
        stack.callback(lambda:(java.stdin.close(),java.wait(5)))
        relay=java.stdout.readline().strip();assert relay.startswith('127.0.0.1:')
        for healthy in (False,True):
            with tempfile.TemporaryDirectory() as tmp:
                mp,rp=fx.listener_pair()
                c={'mode':'rule','ipv6':True,'log-level':'warning','mixed-port':mp,'allow-lan':False,'bind-address':'127.0.0.1',
                    'dns':{'enable':True,'ipv6':True,'ipv6-timeout':1000,'enhanced-mode':'fake-ip','listen':f'127.0.0.1:{rp}',
                        'fake-ip-range':'198.19.0.1/16','fake-ip-range6':'fdfe:dcba:9877::1/64',
                        'nameserver':[f'udp://127.0.0.1:{missing}'],
                        'nameserver-policy':{'+.fixture.test':['udp://'+(relay if healthy else f'127.0.0.1:{missing}')]}},
                    'rules':['DOMAIN-SUFFIX,fixture.test,DIRECT','MATCH,REJECT']}
                f=Path(tmp)/'config.yaml';f.write_text(json.dumps(c));proc=subprocess.Popen([core,'-d',tmp,'-f',str(f)],env={**os.environ,'SKIP_SYSTEM_IPV6_CHECK':'true'},stdout=subprocess.DEVNULL,stderr=subprocess.STDOUT)
                try:
                    deadline=time.monotonic()+6
                    while True:
                        try:
                            with socket.create_connection(('127.0.0.1',mp),.1):break
                        except OSError:
                            if time.monotonic()>deadline:raise
                            time.sleep(.05)
                    time.sleep(.5)
                    for name in ('only4','only6','both','alias'):
                        for q in (1,28):
                            fake=fx.resolve(rp,name+'.fixture.test',q);assert fake
                            try:r=fx.dial(mp,fake,ep)
                            except (OSError,EOFError,AssertionError):
                                if healthy:raise
                                continue
                            assert healthy, 'missing resolver unexpectedly succeeded'
                            if name=='only6' or name=='alias':assert r.startswith(b'family='+str(socket.AF_INET6.value).encode()),r
                            if name=='only4':assert r.startswith(b'family='+str(socket.AF_INET.value).encode()),r
                            print(name,q,'OK')
                    print('configured relay' if healthy else 'missing system resolver reproduced')
                finally:proc.terminate();proc.wait(5)
if __name__=='__main__':main(str(Path(sys.argv[1]).resolve()))
