#!/usr/bin/env python3
"""Add a version selector to an assembled guide and API documentation site."""
import argparse
import html
import json
import os
import re
from pathlib import Path

VERSION = re.compile(r'^(\d+)\.(\d+)\.(\d+)$')
MARKER = 'data-knapshots-versions'


def assemble(site: Path) -> None:
    site = site.resolve()
    if not (site / 'index.html').is_file():
        raise ValueError('The main documentation site is missing')
    script = site / 'assets/javascripts/versions.js'
    if not script.is_file():
        raise ValueError('The version selector script is missing')
    releases = []
    for path in site.iterdir():
        match = VERSION.fullmatch(path.name)
        if path.is_dir() and match and (path / 'index.html').is_file():
            releases.append((tuple(map(int, match.groups())), path))
    releases.sort(key=lambda item: item[0], reverse=True)
    versions = [{'label': 'main', 'path': ''}] + [
        {'label': path.name, 'path': f'{path.name}/'} for _, path in releases
    ]
    (site / 'versions.json').write_text(json.dumps(versions, indent=2) + '\n', encoding='utf-8')
    roots = [site] + [path for _, path in releases]
    for root in roots:
        pages = root.rglob('*.html') if root != site else (
            path for path in site.rglob('*.html')
            if not any(path.is_relative_to(release) for _, release in releases)
        )
        for page in pages:
            contents = page.read_text(encoding='utf-8')
            if MARKER in contents or '<html' not in contents.lower():
                continue
            if '</body>' not in contents:
                raise ValueError(f'Missing HTML body in {page}')
            src = html.escape(Path(os.path.relpath(script, page.parent)).as_posix(), quote=True)
            style = '<style data-knapshots-versions>.knapshots-version{margin:0 1rem}.knapshots-version select{color:inherit;background:transparent;border:1px solid currentColor;border-radius:4px;padding:4px;max-width:9rem}.knapshots-version option{color:#222;background:#fff}</style>'
            tag = f'<script {MARKER} defer src="{src}"></script>'
            page.write_text(contents.replace('</body>', style + tag + '</body>', 1), encoding='utf-8')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('site', type=Path)
    assemble(parser.parse_args().site)
