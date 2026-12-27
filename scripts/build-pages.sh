#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=${1:-_site}
mkdir -p "$out"
if [[ -n $(ls -A "$out") ]]; then echo 'Use an empty output directory.' >&2; exit 1; fi
install -Dm644 docs/index.html "$out/index.html"
install -Dm644 docs/preview.svg "$out/preview.svg"
install -Dm644 docs/icon.svg "$out/icon.svg"
install -Dm644 docs/share.jpg "$out/share.jpg"
python3 - "$out" <<'PYTHON'
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urlsplit,unquote
import sys
root=Path(sys.argv[1]).resolve()
class Links(HTMLParser):
    def handle_starttag(self,tag,attrs):
        for key,value in attrs:
            if key not in ('href','src') or not value: continue
            url=urlsplit(value)
            if url.scheme or url.netloc or not url.path: continue
            target=(page.parent/unquote(url.path)).resolve()
            if target.is_dir(): target=target/'index.html'
            if not target.is_relative_to(root) or not target.is_file():
                raise SystemExit(f'{page} links to missing {value}')
for page in root.rglob('*.html'):
    Links().feed(page.read_text())
print('Static links OK')
PYTHON
