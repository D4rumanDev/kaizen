#!/usr/bin/env python3
"""Primera evaluación de huérfanos del repositorio: SOLO LEE, no borra nada.

Uso: python tools/audit/orphans.py [--days N]

Tres listas:
  1. Regenerables: carpetas ignoradas que se vuelven a crear solas (build, caches). Se pueden borrar sin pérdida.
  2. Seguidos por git y sin ninguna mención en el resto de ficheros seguidos (candidatos a huérfanos; recuperables con git).
  3. NO recuperables (ignorados/sin seguir): copias de backups/ y worktrees; solo se informa de tamaño y edad, nunca se proponen.

Nunca lee ficheros de secretos (.env, local.properties): solo trabaja con la lista de git y con ficheros de texto seguidos.
"""
import os, re, subprocess, sys, time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TEXT = {'.kt', '.kts', '.java', '.xml', '.md', '.py', '.js', '.json', '.gradle', '.yml', '.yaml', '.txt', '.properties', '.sh', '.bat', '.toml', '.pro', '.html', '.css', '.num', '.mjs'}
# Ficheros que nadie menciona pero que son puntos de entrada reconocidos.
ENTRY = {'README.md', 'LICENSE', 'THIRD_PARTY.md', 'build.gradle', 'settings.gradle', 'gradlew', 'gradlew.bat', 'gradle.properties', 'version.num', '.gitignore', 'AndroidManifest.xml', 'proguard-rules.pro'}
REGENERABLE = ['build',  # build/ de la raíz: diffs y resultados de tools/ship.js
    'app/build', '.gradle', '.kotlin', 'tools/__pycache__', 'tools/audit/__pycache__', 'tools/audit/kotlin-psi/.gradle', 'tools/audit/kotlin-psi/build']


def git(*args):
    return subprocess.run(['git', *args], cwd=ROOT, capture_output=True, text=True, encoding='utf-8', errors='replace').stdout


def size_of(path: Path) -> int:
    if path.is_file():
        return path.stat().st_size
    total = 0
    for base, _, files in os.walk(path):
        for f in files:
            try:
                total += os.path.getsize(os.path.join(base, f))
            except OSError:
                pass
    return total


def human(n: int) -> str:
    for unit in ('B', 'KB', 'MB', 'GB'):
        if n < 1024 or unit == 'GB':
            return f'{n:.0f} {unit}' if unit == 'B' else f'{n:.1f} {unit}'
        n /= 1024
    return str(n)


def main():
    days = int(sys.argv[sys.argv.index('--days') + 1]) if '--days' in sys.argv else 30
    tracked = [p for p in git('ls-files').splitlines() if p]

    print('== 1. Regenerables (ignorados; se recrean al compilar o ejecutar) ==')
    total = 0
    for rel in REGENERABLE:
        p = ROOT / rel
        if p.exists():
            s = size_of(p)
            total += s
            print(f'  {human(s):>9}  {rel}')
    print(f'  {human(total):>9}  total regenerable\n')

    print('== 2. Seguidos por git sin ninguna mención en otros ficheros seguidos ==')
    corpus = {}
    for rel in tracked:
        p = ROOT / rel
        if p.suffix.lower() in TEXT and p.is_file() and p.stat().st_size < 3_000_000:
            try:
                corpus[rel] = p.read_text(encoding='utf-8', errors='ignore')
            except OSError:
                pass
    blob_by_file = corpus
    orphans = []
    for rel in tracked:
        name = Path(rel).name
        # Los tests los descubre el ejecutor y el código Kotlin lo mira `code_graph.py dead|unused` (el nombre del fichero no es el de la clase): aquí solo ruido.
        if name in ENTRY or rel.startswith(('app/src/main/res/', 'app/schemas/', 'gradle/')) or '/res/' in rel or '/src/test/' in rel or '/src/androidTest/' in rel or rel.endswith('.kt'):
            continue
        stem = Path(rel).stem
        needles = {name, stem} if len(stem) >= 4 else {name}
        hit = False
        for other, text in blob_by_file.items():
            if other == rel:
                continue
            if any(n in text for n in needles):
                hit = True
                break
        if not hit:
            orphans.append(rel)
    for rel in sorted(orphans):
        print(f'  {human((ROOT / rel).stat().st_size) if (ROOT / rel).exists() else "?":>9}  {rel}')
    print(f'  {len(orphans)} candidatos de {len(tracked)} seguidos (comprobar uno a uno: reflexión, manifiesto, ejecución a mano)\n')

    print(f'== 3. NO recuperables con git (solo informe; nunca se proponen para borrar) ==')
    now = time.time()
    for top in ('backups', '.worktrees', 'art', 'pending-anilist.json'):
        p = ROOT / top
        if not p.exists():
            continue
        if p.is_dir():
            kids = sorted(p.iterdir(), key=lambda k: k.stat().st_mtime)
            old = [k for k in kids if (now - k.stat().st_mtime) / 86400 > days]
            print(f'  {human(size_of(p)):>9}  {top}/  ({len(kids)} entradas, {len(old)} con más de {days} días)')
            for k in old[:15]:
                print(f'             - {k.name}  {human(size_of(k))}  {(now - k.stat().st_mtime) / 86400:.0f} d')
        else:
            print(f'  {human(size_of(p)):>9}  {top}  {(now - p.stat().st_mtime) / 86400:.0f} d')
    wt = git('worktree', 'list')
    print('\n  Worktrees:\n' + ''.join('    ' + l + '\n' for l in wt.splitlines()))


if __name__ == '__main__':
    main()
