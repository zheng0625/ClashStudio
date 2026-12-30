"""Isolated service rollback + probe concurrency with real Mihomo, no external traffic."""
import argparse, contextlib, concurrent.futures as cf, json, os, shutil, socket, socketserver, subprocess, tempfile, threading, time
from pathlib import Path
from urllib.request import Request, build_opener, ProxyHandler
from urllib.error import HTTPError
ROOT=Path(__file__).resolve().parents[1]
def rx(s,n):
    out=b''
    while len(out)<n:
        data=s.recv(n-len(out))
        if not data:raise EOFError()
        out+=data
    return out
def port():
    with socket.socket() as s:s.bind(('127.0.0.1',0));return s.getsockname()[1]
class Stub(socketserver.BaseRequestHandler):
    """SOCKS server accepts but deliberately fails HTTPS; never contacts a real node."""
    guard=threading.Lock(); active=0; peak=0; count=0
    def handle(self):
        s=self.request;s.settimeout(5)
        try:
            v,n=rx(s,2);rx(s,n);s.sendall(b'\x05\x00')
            v,cmd,r,t=rx(s,4);rx(s,rx(s,1)[0] if t==3 else 4 if t==1 else 16);rx(s,2)
            s.sendall(b'\x05\x00\x00\x01'+bytes(6))
            with Stub.guard:
                Stub.active+=1;Stub.peak=max(Stub.peak,Stub.active);Stub.count+=1
            try:time.sleep(3.2)
            finally:
                with Stub.guard:Stub.active-=1
        except (OSError, EOFError):pass
class Server(socketserver.ThreadingTCPServer):
    daemon_threads=True;allow_reuse_address=True;request_queue_size=64
@contextlib.contextmanager
def service(exe,root,data):
    p=port(); token='fixture-token'
    env={**os.environ,'CLASH_STUDIO_DESKTOP_TOKEN':token}
    with tempfile.TemporaryFile() as log:
        proc=subprocess.Popen([str(exe),'--native-backend','--root',str(root),'--data-dir',str(data),'--port',str(p),'--parent',str(os.getpid())],stdout=log,stderr=subprocess.STDOUT,env=env)
        def api(path,method='GET',body=None):
            req=Request(f'http://127.0.0.1:{p}'+path,data=None if body is None else json.dumps(body).encode(),method=method,headers={'X-Clash-Studio':'1','X-Clash-Desktop-Token':token,'Content-Type':'application/json'})
            try:r=build_opener(ProxyHandler({})).open(req,timeout=25)
            except HTTPError as e:r=e
            with r:return r.status,json.loads(r.read())
        try:
            for _ in range(100):
                if proc.poll() is not None:
                    log.seek(0);raise AssertionError(log.read())
                try:
                    if api('/api/client/settings')[0]==200:break
                except OSError:pass
                time.sleep(.05)
            else:raise AssertionError('backend unavailable')
            yield api
        finally:
            if proc.poll() is None:
                try:api('/api/client/probe/stop','POST',{})
                except (OSError,ValueError):pass
                proc.terminate();proc.wait(10)
def ok(api,path,method='GET',body=None):
    status,value=api(path,method,body)
    assert status in (200,201),(path,status,value);return value
def main(new,old):
    with tempfile.TemporaryDirectory() as td, Server(('127.0.0.1',0),Stub) as stub:
        threading.Thread(target=stub.serve_forever,daemon=True).start()
        root=Path(td);data=root/'data';data.mkdir();(root/'bin').mkdir()
        shutil.copy2(ROOT/'bin/mihomo-windows-amd64-compatible.exe',root/'bin/mihomo-windows-amd64-compatible.exe')
        with service(old,root,data) as api:
            initial=ok(api,'/api/client/settings')['settings']
            assert 'cn_direct_enhanced' not in initial
        for enabled in (False,True):
            with service(new,root,data) as api:
                settings=ok(api,'/api/client/settings')['settings']
                settings['cn_direct_enhanced']=enabled
                assert ok(api,'/api/client/settings','PUT',settings)['settings']['cn_direct_enhanced']==enabled
            base=json.loads((data/'client-settings.json').read_text('utf-8'))
            assert 'cn_direct_enhanced' not in base
            with service(old,root,data) as api:
                settings=ok(api,'/api/client/settings')['settings']
                assert 'cn_direct_enhanced' not in settings and settings['ipv6']==initial['ipv6']
            with service(new,root,data) as api:
                assert ok(api,'/api/client/settings')['settings']['cn_direct_enhanced']==enabled
            print('real old 1.6 -> new -> old -> new, cn_enabled=',enabled,'PASS',flush=True)
        with service(new,root,data) as api:
            nodes=[{'name':f'n{i}','type':'socks5','server':'127.0.0.1','port':stub.server_address[1]} for i in range(18)]
            profile={'proxies':nodes,'proxy-groups':[], 'rules':['DOMAIN,example.invalid,DIRECT','MATCH,REJECT']}
            row=ok(api,'/api/subscriptions','POST',{'title':'loopback fixture','source_type':'file','yaml':json.dumps(profile)})
            key=row['id']
            preview=ok(api,'/api/client/preview/'+key)
            assert preview['config']['rules']==profile['rules']
            assert preview['runtime_rules']['added_rules'][-1].endswith(',DIRECT,no-resolve')
            assert preview['runtime_rules']['insertion_index']==1
            ok(api,'/api/client/probe/prepare','POST',{'profile_id':key})
            def delay(i):return api('/api/client/runtime/delay','POST',{'profile_id':key,'profile_revision':row['revision'],'workspace_revision':preview['workspace_revision'],'name':f'n{i}','timeout_ms':5000,'endpoint':'cloudflare'})
            with cf.ThreadPoolExecutor(max_workers=20) as pool:
                futures=[pool.submit(delay,i) for i in range(16)]
                end=time.monotonic()+6
                while Stub.peak<16 and time.monotonic()<end:time.sleep(.01)
                assert Stub.peak==16,Stub.peak
                start=time.monotonic();ok(api,'/api/client/runtime');elapsed=time.monotonic()-start
                assert elapsed<1.1,elapsed
                assert delay(0)[0]==429
                assert delay(16)[0]==429
                values=[f.result() for f in futures]
                assert all(status==200 and value['status']=='unreachable' for status,value in values),values
                assert delay(17)[0]==200
            print('real Mihomo peak',Stub.peak,'16/16 unreachable, duplicate and overflow 429, recovery PASS; concurrent status %.1f ms'%(elapsed*1000),flush=True)
        stub.shutdown()
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('new');p.add_argument('old');args=p.parse_args()
    main(Path(args.new).resolve(),Path(args.old).resolve())
