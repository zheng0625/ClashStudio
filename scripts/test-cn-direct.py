"""Loopback-only end-to-end: actual compiled desktop configuration and real Mihomo data plane."""
from urllib.request import Request,urlopen
import contextlib, ipaddress, json, os, shutil, socket, struct, subprocess, sys, tempfile, threading, time
from pathlib import Path
from importlib.util import spec_from_file_location,module_from_spec
root=Path(__file__).resolve().parents[1]
spec=spec_from_file_location("fx",root/"scripts/test-mihomo-dualstack.py"); fx=module_from_spec(spec);spec.loader.exec_module(fx)
core,contract=map(lambda x:str(Path(x).resolve()),sys.argv[1:3])
class Remote(fx.socketserver.BaseRequestHandler):
    def handle(self):
        s=self.request;_,n=fx.rx(s,2);fx.rx(s,n);s.sendall(b'\x05\x00')
        _,_,_,t=fx.rx(s,4);fx.rx(s,fx.rx(s,1)[0] if t==3 else 4 if t==1 else 16);fx.rx(s,2)
        s.sendall(b'\x05\x00\x00\x01'+bytes(6));s.sendall(b'proxy '+s.recv(30))
class DefaultDns(fx.DNS):
    seen=[]
    def handle(self):
        host,q,_=fx.question(self.request[0]);self.seen.append((host,q))
        if "cold.foreign" in host:time.sleep(.55)
        super().handle()
class PhysicalDns(fx.DNS):
    seen=[]
    def handle(self):
        self.seen.append(fx.question(self.request[0])[:2]);super().handle()
def api(port,path,method,data):
    with urlopen(Request(f'http://127.0.0.1:{port}'+path,data=json.dumps(data).encode(),method=method,headers={'Authorization':'Bearer isolated-fixture','Content-Type':'application/json'}),timeout=4) as r:assert 200<=r.status<300
def prepare(profile,on,linux=False,extra=None):
    r={'op':'prepare','settings':{'cn_direct_enhanced':on,**(extra or {})},'config':profile,'linux':linux}
    line=subprocess.check_output([contract],input=json.dumps(r)+'\n',encoding='utf8');v=json.loads(line);assert v['ok'],v;return v['data']
def main():
    with contextlib.ExitStack() as stack:
        dp=fx.start(stack,fx.UDP,'127.0.0.1',DefaultDns)
        physical=fx.start(stack,fx.UDP,'127.0.0.1',PhysicalDns)
        ep=fx.start(stack,fx.TCP,'127.0.0.1',fx.Echo)
        dual='--ipv4-only' not in sys.argv
        if dual:fx.start(stack,fx.TCP6,'::1',fx.Echo,ep)
        fp=fx.start(stack,fx.TCP,'127.0.0.1',Remote)
        for dns_mode in ('fake-ip','redir-host'):
            for on in (False,True):
                with tempfile.TemporaryDirectory() as td:
                    home=Path(td);mp,rp=fx.listener_pair();dn=f'udp://127.0.0.1:{dp}'
                    profile={'dns':{'enable':True,'nameserver':[dn],'ipv6':True,'enhanced-mode':dns_mode,'ipv6-timeout':1000,
                        'nameserver-policy':{'+.manual.invalid':[dn],'+.cn':['system']},'fake-ip-range':'198.19.0.1/16','fake-ip-range6':'fdfe:dcba:9877::1/64'},
                        'proxies':[{'name':'node','type':'socks5','server':'127.0.0.1','port':fp}],
                        'rules':['DOMAIN,only4.magpie.test,DIRECT','DOMAIN,only4.bailian.test,DIRECT','DOMAIN-SUFFIX,googleapis.cn,node','MATCH,node']}
                    c=prepare(profile,on); linux=prepare(profile,on,True)
                    assert c['rules']==linux['rules'] and c.get('rule-providers')==linux.get('rule-providers')
                    if not on:assert c['rules']==profile['rules'] and not c.get('rule-providers')
                    else:
                        assert c['rules'][:3]==profile['rules'][:3] and c['rules'][-1]=='MATCH,node'
                        p=home/'studio-cn';shutil.copytree(root/'android/app/src/main/assets/cn-direct',p)
                    # Bind test listeners/controller to loopback with fixture-only credentials. No host changes.
                    cp=fx.listener_pair()[0];c['mixed-port']=mp;c['external-controller']=f'127.0.0.1:{cp}';c['secret']='isolated-fixture';
                    assert 'direct-nameserver' not in c['dns'] and c['dns']['nameserver-policy']==profile['dns']['nameserver-policy']
                    # Substitute only the physical-resolver transport, never use external DNS.
                    c['dns']['nameserver-policy']['+.cn']=[f'udp://127.0.0.1:{physical}']
                    PhysicalDns.seen.clear()
                    c['find-process-mode']='off';c['log-level']='debug'
                    c['dns']['listen']=f'127.0.0.1:{rp}'
                    cfg=home/'config.yaml';cfg.write_text(json.dumps(c))
                    with (home/'core.log').open('w+',encoding='utf8') as log:
                        proc=subprocess.Popen([core,'-d',td,'-f',str(cfg)],stdout=log,stderr=subprocess.STDOUT,env={**os.environ,'SKIP_SYSTEM_IPV6_CHECK':'true'})
                        try:
                            deadline=time.monotonic()+10
                            while True:
                                try:
                                    if fx.dial(mp,'only4.magpie.test',ep).startswith(b'family='):break
                                except (AssertionError,OSError,EOFError):pass
                                if proc.poll() is not None or time.monotonic()>deadline:raise RuntimeError('not ready')
                                time.sleep(.08)
                            cases=[('only4.magpie.test',True),('only4.bailian.test',True),('only4.googleapis.cn',False),('only4.foreign.test',False),('only4.myip.ipip.net',on)]
                            if dual:cases.append(('only6.myip.ipip.net',on))
                            DefaultDns.seen.clear()
                            start=time.monotonic();assert fx.dial(mp,'only4.cold.foreign.test',ep).startswith(b'proxy');elapsed=(time.monotonic()-start)*1000
                            assert not any('cold.foreign' in h for h,q in DefaultDns.seen), DefaultDns.seen
                            print('cold unknown overseas: %.1f ms, 0 local lookups'%elapsed,flush=True)
                            for name,direct in cases:
                                direct_result=fx.dial(mp,name,ep)
                                assert direct_result.startswith(b'family=' if direct else b'proxy'),(name,direct_result,on)
                                # Fake-IP must recover domain from both A/AAAA before selecting the outbound.
                                for q in ((1,28) if dual else (1,)):
                                    a=fx.resolve(rp,name,q)
                                    if dns_mode=='fake-ip':
                                        assert ipaddress.ip_address(a) in ipaddress.ip_network('198.19.0.0/16' if q==1 else 'fdfe:dcba:9877::/64')
                                        assert fx.dial(mp,a,ep).startswith(b'family=' if direct else b'proxy'),(name,q,on)
                                    else:
                                        expect=(('127.0.0.1' if q==1 else None) if name.startswith('only4.') else ('::1' if q==28 else None))
                                        assert a==expect,(name,q,a)
                            # No unrelated DNS rewrite; both explicit and new non-.cn DIRECT retain ordinary DNS.
                            assert not any(h.endswith(('magpie.test','bailian.test','ipip.net','foreign.test')) for h,q in PhysicalDns.seen), PhysicalDns.seen
                            # Same live core, as the actual clients switch modes with PATCH.
                            api(cp,'/proxies/GLOBAL','PUT',{'name':'node'})
                            for mode,h,prefix in [('global','only4.myip.ipip.net',b'proxy'),('direct','only4.foreign.test',b'family='),('rule','only4.myip.ipip.net',b'family=' if on else b'proxy')]:
                                api(cp,'/configs','PATCH',{'mode':mode});assert fx.dial(mp,h,ep).startswith(prefix),(mode,h)
                            print(dns_mode,'on' if on else 'off','PASS: domain routes / independent direct and proxy responders; IPv6 data plane '+('tested' if dual else 'not tested'),flush=True)
                        except:
                            log.flush();log.seek(0);print(log.read()[-5000:]);raise
                        finally:proc.terminate();proc.wait(5)
if __name__=='__main__':main()
