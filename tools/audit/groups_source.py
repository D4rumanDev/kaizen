"""De dónde salen los grupos de fichas («fuente:slug» que forman una serie) y las decisiones del usuario, según la versión de la copia de la TV.

Compartido por `wrong_groups.py` (audit.py groups) y `unions.py` (audit.py unions). Solo lectura.

- Copias de la versión 2 (app hasta 6.2.x): `groups` de la `kaizen-backup-*.json` y `titles` (reglas por id de serie).
- Copias de la versión 3 (app 6.3.0 y posteriores): la copia ya no lleva `groups` (las series se derivan de las fichas y de las decisiones) y las decisiones
  del usuario van en `rules` (por id de ficha: SHA-256 de fuente + 0x00 + slug). Los grupos se leen de `catalog-snapshot.json.gz` de la misma carpeta
  (la fotografía semanal del catálogo: lleva el id de serie de cada ficha) o, si no, de `series-ledger.json.gz` de una copia antigua.
- Si no hay de dónde sacar grupos NO se devuelve una lista vacía (parecería «0 sospechosos»): se sale con un error claro.

Una copia simulada (la que escribe `ReproUnionesV3Test`) trae `groups` con datos y se usa tal cual.
"""
import gzip
import hashlib
import json
import sys
from collections import defaultdict
from pathlib import Path


def ficha_id(fuente, slug):
    """El id de ficha de la app (`FichaId.of`): 63 bits positivos, en hexadecimal de 16 caracteres."""
    head = hashlib.sha256(fuente.encode('utf-8') + b'\x00' + slug.encode('utf-8')).digest()[:8]
    return format(int.from_bytes(head, 'big') & 0x7FFFFFFFFFFFFFFF, '016x')


def _from_map(rows):
    by_series = defaultdict(list)
    for m in rows:
        by_series[m['seriesId']].append(f"{m['sourceId']}:{m['slug']}")
    return [sorted(g) for g in by_series.values() if len(g) > 1]


def load_groups(folder, backup):
    """(grupos, origen): los grupos de más de una ficha y de dónde salen. Sale del programa con código 2 si no hay ninguna fuente."""
    folder = Path(folder)
    groups = backup.get('groups') or []
    if groups:
        return groups, 'groups de la copia'
    snap = folder / 'catalog-snapshot.json.gz'
    if snap.is_file():
        data = json.load(gzip.open(snap, 'rt', encoding='utf8'))
        rows = data.get('map')
        if rows:
            return _from_map(rows), f"catalog-snapshot.json.gz (createdAt {data.get('createdAt')}; es la fotografía semanal: puede ir por detrás de la copia)"
    ledger = folder / 'series-ledger.json.gz'
    if ledger.is_file():
        return _from_map(json.load(gzip.open(ledger, 'rt', encoding='utf8'))['map']), 'series-ledger.json.gz (copia antigua)'
    sys.exit('ERROR: la copia no trae `groups` (versión 3) y la carpeta no tiene catalog-snapshot.json.gz ni series-ledger.json.gz: '
             'no hay de dónde sacar las series. Baja también catalog-snapshot.json.gz; no se informa de 0 grupos porque sería falso.')


def user_decisions(backup):
    """Las decisiones del usuario como {'unir': [(ida, idb)], 'separar': [(ida, idb)], 'portada': n}, con ids de ficha en hexadecimal, de una copia v3; None si no es v3."""
    raw = backup.get('rules')
    if not raw:
        return None
    out = {'unir': [], 'separar': [], 'portada': 0}
    for d in json.loads(raw).get('decisions', []):
        if d.get('s') != 1:
            continue
        if d['k'] == 'u' and d.get('b'):
            out['unir'].append((d['a'], d['b']))
        elif d['k'] == 's' and d.get('b'):
            out['separar'].append((d['a'], d['b']))
        elif d['k'] == 'p':
            out['portada'] += 1
    return out
