"""Maintainer refresh: obtain reviewed immutable source ref & hashes separately; never run by clients."""
import argparse,hashlib,ipaddress,json,re,subprocess,tempfile,urllib.request
from pathlib import Path
root=Path(__file__).resolve().parents[1];assets=root/'android/app/src/main/assets/cn-direct'
def stage(source,target,kind,digest,core):
    b=source.read(16*1024*1024+1)
    if len(b)>16*1024*1024 or hashlib.sha256(b).hexdigest()!=digest:raise ValueError(kind+' SHA-256 mismatch/oversize')
    target.write_bytes(b);out=target.with_suffix('.txt')
    subprocess.run([core,'convert-ruleset','domain' if kind=='geosite' else 'ipcidr','mrs',str(target),str(out)],check=True)
    rows=out.read_text().splitlines()
    if kind=='geosite':
        if len(rows)<10000 or not {'+.ipip.net','+.baidu.com'}<=set(rows) or any(x in ('','*','+','+.','+.*','+.com','+.net','+.org') for x in rows):raise ValueError('unexpected CN domain contents')
    else:
        blocks=[ipaddress.ip_network(x,strict=True) for x in rows]
        if len(blocks)<1000 or {x.version for x in blocks}!={4,6} or any(x.prefixlen==0 for x in blocks):raise ValueError('unexpected CN address contents')
    return {'sha256':digest,'entries':len(rows)}
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('core');p.add_argument('revision');p.add_argument('domain_sha');p.add_argument('ip_sha');a=p.parse_args()
    if not re.fullmatch('[0-9a-f]{40}',a.revision):p.error('immutable git revision required')
    with tempfile.TemporaryDirectory(dir=assets) as t:
        d=Path(t);files={}
        for k,h in [('geosite',a.domain_sha),('geoip',a.ip_sha)]:
            url=f'https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/{a.revision}/geo/{k}/cn.mrs'
            with urllib.request.urlopen(url,timeout=20) as response:files[k]=stage(response,d/(k+'.mrs'),k,h,str(Path(a.core).resolve()))
        (d/'source.json').write_text(json.dumps({'repository':'https://github.com/MetaCubeX/meta-rules-dat','revision':a.revision,'files':files},indent=2)+'\n')
        names=('geosite.mrs','geoip.mrs','source.json');old={n:(assets/n).read_bytes() for n in names};installed=[]
        try:
            for n in names:(d/n).replace(assets/n);installed.append(n)
        except Exception:
            for n in reversed(installed):(d/n).write_bytes(old[n]);(d/n).replace(assets/n)
            raise
if __name__=='__main__':main()
