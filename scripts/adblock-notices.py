"""Generate notices bundled alongside the JNI library from the pinned ARM dependencies."""
import json
from pathlib import Path
import subprocess

root = Path(__file__).resolve().parents[1]
metadata = subprocess.check_output([
    'cargo', 'metadata', '--format-version', '1', '--locked', '--offline',
    '--manifest-path', str(root / 'native/adblock/Cargo.toml'),
    '--filter-platform', 'aarch64-linux-android',
])
packages = [p for p in json.loads(metadata)['packages'] if p['source']]
texts = {}
apache = next(Path(p['manifest_path']).parent / 'LICENSE-APACHE' for p in packages if p['name'] == 'jni')
for pkg in packages:
    name = pkg['name']
    folder = Path(pkg['manifest_path']).parent
    license_id = pkg['license']
    if 'Apache-2.0' in license_id:
        licenses = [apache.read_text()]
        if 'Unicode-3.0' in license_id:
            licenses.append((folder / 'LICENSE-UNICODE').read_text())
    elif name == 'seahash':
        # The crate declares MIT and lists its authors, but ships no separate license file.
        template = (apache.parent / 'LICENSE-MIT').read_text()
        licenses = ['Copyright ' + ', '.join(pkg['authors']) + '\n\nPermission is hereby granted' +
                    template.split('Permission is hereby granted', 1)[1]]
    else:
        file = folder / 'LICENSE-MIT'
        licenses = [(file if file.exists() else folder / 'LICENSE').read_text()]
    for text in licenses:
        normalized = '\n'.join(line.rstrip() for line in text.strip().splitlines())
        texts.setdefault(normalized, []).append(f"{name} {pkg['version']}")

output = root / 'app/src/main/assets/adblock-licenses.txt'
output.parent.mkdir(parents=True, exist_ok=True)
with output.open('w', encoding='utf-8') as file:
    file.write('Browser network filtering: adblock-rust and its dependencies\n')
    file.write('Unmodified adblock source (MPL 2.0): https://crates.io/crates/adblock/0.14.0\n')
    for text, names in texts.items():
        file.write('\n' + ', '.join(names) + '\n\n' + text + '\n')
