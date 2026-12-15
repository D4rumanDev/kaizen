"""Convierte un icono vectorial de Android (XML) en un <svg> en línea, para páginas sin ficheros externos (assets/ayuda.html).

Uso: python tools/vector2svg.py icono.xml [...]   Solo trata <path> (sin <group>): falla si hay grupos.
"""
import sys
import xml.etree.ElementTree as ET

A = '{http://schemas.android.com/apk/res/android}'


def convert(path):
    root = ET.parse(path).getroot()
    if root.find('group') is not None:
        raise ValueError(f'{path}: tiene <group>, no se convierte')
    paths = ''.join(
        f'<path d="{p.get(A + "pathData")}"' + (' fill-rule="evenodd"' if p.get(A + 'fillType') == 'evenOdd' else '') + '/>'
        for p in root.findall('path'))
    return f'<svg viewBox="0 0 {root.get(A + "viewportWidth")} {root.get(A + "viewportHeight")}" fill="currentColor">{paths}</svg>'


if __name__ == '__main__':
    for name in sys.argv[1:]:
        print(convert(name))
