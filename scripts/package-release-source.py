"""Package allowlisted corresponding sources without local data or toolchains."""
import argparse
import hashlib
import json
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[1]
VERSION = json.loads((ROOT / 'src-tauri/tauri.conf.json').read_text(encoding='utf-8'))['version']
DIRECTORIES = [
    'server', 'vendor/app', 'vendor/examples', 'frontend/src', 'frontend/public', 'frontend/tests',
    'src-tauri/src', 'src-tauri/backend', 'src-tauri/capabilities', 'src-tauri/icons', 'scripts', 'tests',
    'docs', 'licenses', 'launcher', 'desktop-gpui', 'android/app/src', 'android/native-preview/src', 'android/gradle',
    'android/vpn-probe/src', 'android/lifecycle-probe/src',
]
FILES = [
    'run.py', 'requirements.txt', 'LICENSE', 'THIRD_PARTY_NOTICES.md', 'README.md',
    'README.en.md', 'BUILDING.md', 'CHANGELOG.md', 'AGENTS.md', 'dev-env.ps1',
    'build-tauri.ps1', 'frontend/package.json', 'frontend/pnpm-lock.yaml', 'frontend/pnpm-workspace.yaml', 'frontend/build-review.mjs', 'frontend/settings-study.html', 'frontend/studio-study.html',
    'frontend/index.html', 'frontend/ui-components.html', 'frontend/ui-android-components.html', 'frontend/ui-component-frame.html', 'frontend/ui-preview.html', 'frontend/ui-editor.html',
    'frontend/ui-android.html', 'frontend/ui-proposal.html', 'frontend/ui-window-preview.html', 'frontend/tsconfig.json', 'frontend/vite.config.ts',
    'src-tauri/Cargo.toml', 'src-tauri/Cargo.lock', 'src-tauri/build.rs',
    'src-tauri/tauri.conf.json', 'src-tauri/tauri.ui-test.conf.json', 'src-tauri/tauri.tun-recovery.conf.json', 'android/build.gradle.kts', 'android/settings.gradle.kts',
    'android/gradle.properties', 'android/gradlew', 'android/gradlew.bat',
    'android/native-preview/build.gradle.kts', 'android/native-preview/production.pro', 'android/native-preview/preview-rules.pro',
    'android/app/build.gradle.kts', 'android/vpn-probe/build.gradle.kts',
    'android/lifecycle-probe/build.gradle.kts', 'android/README.md',
    'bin/source.json', 'bin/linux-core-source.json', 'bin/geodata/source.json',
]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--android-native', action='store_true')
    native = parser.parse_args().android_native
    version = '1.7' if native else VERSION
    stem = f'ClashStudio-{version}' + ('-android' if native else '')
    output = ROOT / 'artifacts/releases' / f'{stem}-source.zip'
    if output.exists():
        raise SystemExit('Keep the existing source release; choose a new version.')
    output.parent.mkdir(parents=True, exist_ok=True)
    files, directories = FILES, DIRECTORIES
    if native:
        files = [name for name in FILES if name.startswith('android/') or name in {
            'CHANGELOG.md', 'LICENSE', 'THIRD_PARTY_NOTICES.md', 'scripts/package-release-source.py'}]
        files += ['bin/geodata/' + name for name in ('source.json', 'Country.mmdb', 'ASN.mmdb', 'geoip.dat', 'geosite.dat')]
        directories = [name for name in DIRECTORIES if name.startswith('android/')] + ['tests/fixtures', 'licenses']
        for name in files + directories:
            if not (ROOT / name).exists():
                raise SystemExit(f'Missing Android source input: {name}')
    paths = {ROOT / name for name in files if (ROOT / name).is_file()}
    for folder in directories:
        paths.update(p for p in (ROOT / folder).rglob('*') if p.is_file())
    entries = []
    with zipfile.ZipFile(output, 'x', zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
        for path in sorted(paths):
            relative = path.relative_to(ROOT)
            if any(part in {'__pycache__', '.git', 'node_modules', '.gradle', 'build', 'target', 'data', 'artifacts'} for part in relative.parts):
                continue
            if path.suffix in {'.pyc', '.jks', '.keystore', '.p12', '.key', '.exe', '.dll', '.aar'} or path.name.startswith('.env') or path.name == 'local.properties':
                continue
            data = path.read_bytes()
            archive.writestr(stem + '/' + relative.as_posix(), data)
            entries.append({'path': relative.as_posix(), 'bytes': len(data), 'sha256': hashlib.sha256(data).hexdigest()})
        archive.writestr(stem + '/SOURCE-MANIFEST.json', json.dumps({'version': version, 'files': entries}, ensure_ascii=False, indent=2))
    with zipfile.ZipFile(output) as archive:
        if archive.testzip() is not None:
            raise SystemExit('Source archive integrity check failed')
    digest = hashlib.sha256(output.read_bytes()).hexdigest()
    output.with_suffix('.zip.sha256').write_text(f'{digest}  {output.name}\n', encoding='ascii')
    print(json.dumps({'archive': str(output), 'source_files': len(entries), 'bytes': output.stat().st_size, 'sha256': digest}, ensure_ascii=False))


if __name__ == '__main__':
    main()
