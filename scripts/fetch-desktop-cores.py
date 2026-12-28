"""Recreate the binary assets (excluded from git) from the tracked release locks."""
import argparse, gzip, hashlib, io, json, pathlib, urllib.request, zipfile

ROOT=pathlib.Path(__file__).resolve().parents[1]
def download(os_name):
    windows=os_name=='windows'
    lock=json.loads((ROOT/'bin'/('source.json' if windows else 'linux-core-source.json')).read_text('utf8'))
    if windows:
        name=lock['name'];tag=name.rsplit('-v',1)[1].removesuffix('.zip')
        url=f'https://github.com/MetaCubeX/mihomo/releases/download/v{tag}/{name}';digest=lock['digest'].split(':')[1]
    else:
        url=lock['url'];digest=lock['download_sha256']
    with urllib.request.urlopen(url,timeout=180) as resp: packed=resp.read()
    if hashlib.sha256(packed).hexdigest()!=digest:raise ValueError('Official download does not match pinned archive digest')
    if windows:
        with zipfile.ZipFile(io.BytesIO(packed)) as archive:
            exe,=[n for n in archive.namelist() if n.endswith('.exe')]; unpacked=archive.read(exe)
    else:
        unpacked=gzip.decompress(packed)
        if hashlib.sha256(unpacked).hexdigest()!=lock['binary_sha256']:raise ValueError('Unpacked Linux digest mismatch')
    dest=ROOT/'bin'/('mihomo-windows-amd64-compatible.exe' if windows else 'mihomo-linux-amd64')
    temp=dest.with_suffix('.download.tmp');temp.write_bytes(unpacked);temp.chmod(0o755);temp.replace(dest)
    print(dest)
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('platform',choices=['windows','linux','all']);a=p.parse_args()
    for platform in (['windows','linux'] if a.platform=='all' else [a.platform]):download(platform)
