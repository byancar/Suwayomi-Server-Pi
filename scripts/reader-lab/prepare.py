'''Copy a bounded sample from downloads into an empty benchmark fixture directory.'''
import argparse
import csv
import json
import os
import shutil
from pathlib import Path


def sample(downloads, manifest, target):
    os.umask(0o077)
    target.mkdir(mode=0o700, exist_ok=False)
    cover_dir = target / 'thumbnails'
    cover_dir.mkdir()
    for cover in (downloads / 'thumbnails').iterdir():
        if cover.is_file() and not cover.is_symlink() and cover.stem.isdigit():
            shutil.copy2(cover, cover_dir / cover.name)

    titles = {}
    for source in (downloads / 'mangas').iterdir():
        if source.is_dir() and not source.is_symlink():
            for title in source.iterdir():
                if title.is_dir() and not title.is_symlink():
                    titles.setdefault(title.name, []).append(title)

    routes = []
    seen = set()
    with manifest.open(encoding='utf-8', newline='') as stream:
        rows = csv.reader(stream)
        next(rows)
        for manga, title, source, name, scanlator, order in rows:
            if manga in seen or len(titles.get(title, [])) != 1:
                continue
            if not (manga.isdigit() and order.isdigit() and source.lstrip('-').isdigit()):
                continue
            label = f'{scanlator}_{name}' if scanlator else name
            if not label or label in ('.', '..') or '/' in label or '\\' in label:
                continue
            folder = titles[title][0] / label
            if not folder.is_dir() or folder.is_symlink():
                continue
            files = sorted(f for f in folder.iterdir() if not f.is_symlink() and f.is_file()
                           and f.suffix.lower() in ('.jpg', '.png', '.webp'))
            if len(files) < 12 or sum(f.stat().st_size for f in files[:12]) > 24 * 1024**2:
                continue
            dest = target / 'mangas' / source / title / label
            dest.mkdir(parents=True, exist_ok=True)
            for index, page in enumerate(files[:12]):
                shutil.copy2(page, dest / page.name)
                routes.append([f'/api/v1/manga/{manga}/chapter/{order}/page/{index}',
                               str((dest / page.name).relative_to(target))])
            seen.add(manga)
            if len(seen) == 3:
                break
    if not routes:
        raise ValueError('No matching downloaded chapter')
    (target / 'routes.json').write_text(json.dumps(routes), encoding='utf-8')
    print('Sampled pages:', len(routes))


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    for key in ('downloads', 'manifest', 'target'):
        parser.add_argument(key, type=Path)
    args = parser.parse_args()
    sample(args.downloads, args.manifest, args.target)
