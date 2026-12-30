"""Run under 'unshare -n' as root. The host interfaces/routes must never be touched.
Arguments: real Linux Mihomo, JSON produced by backend-contract op:prepare (CN enhancement enabled).
Validates actual literal CN IP direct; unknown domains stay with existing fallback (no DNS-forcing).
"""
import contextlib,ipaddress,json,os,shutil,socket,sys,struct,subprocess,tempfile,time
from pathlib import Path
from importlib.util import spec_from_file_location,module_from_spec
spec=spec_from_file_location('fx',Path(__file__).with_name('test-mihomo-dualstack.py'));fx=module_from_spec(spec);spec.loader.exec_module(fx)
v4='1.1.8.42';v6='2001:250::42'
class DNS(fx.socketserver.BaseRequestHandler):
    def handle(self):
        b,s=self.request;h,q,e=fx.question(b);ip={'unlisted-v4.fixture.invalid':{1:v4},'unlisted-v6.fixture.invalid':{28:v6}}.get(h,{}).get(q)
        a=ipaddress.ip_address(ip).packed if ip else b'';r=b'\xc0\x0c'+struct.pack('!HHIH',q,1,5,len(a))+a if a else b''
        s.sendto(b[:2]+struct.pack('!5H',0x8180,1,int(bool(a)),0,0)+b[12:e]+r,self.client_address)
def main(core,source):
    if os.readlink('/proc/self/ns/net')==os.readlink('/proc/1/ns/net'):raise RuntimeError('refusing host network namespace')
    if [x['ifname'] for x in json.loads(subprocess.check_output(['ip','-j','link']))]!=['lo']:raise RuntimeError('require isolated loopback-only namespace')
    for args in (['link','set','lo','up'],['addr','add',v4+'/32','dev','lo'],['-6','addr','add',v6+'/128','dev','lo','nodad']):subprocess.run(['ip',*args],check=True)
    with contextlib.ExitStack() as stack,tempfile.TemporaryDirectory() as tmp:
        ep=fx.start(stack,fx.TCP,v4,fx.Echo);fx.start(stack,fx.TCP6,v6,fx.Echo,ep);dp=fx.start(stack,fx.UDP,'127.0.0.1',DNS)
        mp,rp=fx.listener_pair();c=json.loads(Path(source).read_text());c['dns']={'enable':True,'ipv6':True,'ipv6-timeout':1000,'enhanced-mode':'fake-ip','nameserver':[f'udp://127.0.0.1:{dp}'],'listen':f'127.0.0.1:{rp}','fake-ip-range6':'fdfe:dcba:9877::1/64'}
        c['mixed-port']=mp;c['log-level']='debug';c.pop('external-controller',None);c.pop('secret',None)
        home=Path(tmp);shutil.copytree(Path(__file__).resolve().parents[1]/'android/app/src/main/assets/cn-direct',home/'studio-cn')
        f=home/'config.yaml';f.write_text(json.dumps(c));log=stack.enter_context((home/'core.log').open('w+'))
        proc=subprocess.Popen([core,'-d',tmp,'-f',str(f)],stdout=log,stderr=subprocess.STDOUT,env={**os.environ,'SKIP_SYSTEM_IPV6_CHECK':'true'})
        try:
            for _ in range(100):
                try:
                    with socket.create_connection(('127.0.0.1',mp),.1):break
                except OSError:time.sleep(.05)
            for h,family in [(v4,socket.AF_INET),(v6,socket.AF_INET6)]:
                assert fx.dial(mp,h,ep)==f'family={family.value} test'.encode(),h
            for h in ('unlisted-v4.fixture.invalid','unlisted-v6.fixture.invalid'):
                try:fx.dial(mp,h,ep)
                except (AssertionError,EOFError,OSError):pass
                else:raise AssertionError('unknown domain unexpectedly bypassed REJECT: '+h)
            print('PASS: DIRECT via shipped CN IP provider for 2 literal IPs; 2 unknown domains preserve REJECT, empty external routing table.')
        finally:proc.terminate();proc.wait(5)
if __name__=='__main__':main(*sys.argv[1:])
