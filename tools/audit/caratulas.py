#!/usr/bin/env python3
"""Mide si la carátula de la web sirve para reconocer el anime de AniList (huella perceptual dHash).

    python tools/audit/caratulas.py CARPETA_COPIA CARPETA_CACHE [--muestra 150] [--libs CARPETA]

CARPETA_COPIA es una `backups/tv-<fecha>` (la de `node tools/tv.js backup`). Toma series vistas o favoritas ya emparejadas y compara la portada
de su web con la de su ficha de AniList (positivos), con la de otra serie al azar y con la del nombre más parecido (negativos difíciles).
También repite los positivos con la portada de AniList encogida a 120 px y muy comprimida, para ver cuánto afecta la calidad.
Descarga imágenes de las webs y de AniList, de una en una y con pausa; lo bajado se guarda en CARPETA_CACHE. Necesita Pillow
(`pip install --target CARPETA pillow` y `--libs CARPETA`). No escribe nada en la app.
"""
import argparse, base64, glob, gzip, hashlib, io, json, random, sys, time, urllib.request
from pathlib import Path

args = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
args.add_argument('copia')
args.add_argument('cache')
args.add_argument('--muestra', type=int, default=150)
args.add_argument('--libs')
args = args.parse_args()
if args.libs:
    sys.path.insert(0, args.libs)
from PIL import Image

PAUSA = 0.6
cache = Path(args.cache)
cache.mkdir(parents=True, exist_ok=True)
plantillas = {}
for spec in Path(__file__).resolve().parents[2].glob('app/src/main/assets/sources/*.json'):
    datos = json.loads(spec.read_text(encoding='utf-8'))
    if isinstance(datos, dict):
        url = (datos.get('images') or {}).get('cover') or datos.get('coverFallback')
        if url and ('{aid}' in url or '{slug}' in url):
            plantillas[spec.stem] = url


def ultima(patron):
    return sorted(glob.glob(str(Path(args.copia) / patron)))[-1]


copia = json.load(open(ultima('kaizen-backup-*.json'), encoding='utf-8'))
series = {(x['source'], x['slug']): x for x in copia['records'] + copia['favorites']}
enlaces = {(x['fuente'], x['slug']): x['anilistId'] for x in json.load(gzip.open(ultima('anilist-links.json.gz'), 'rt', encoding='utf-8'))['links']
           if x['estado'] == 'aplicado' and x['anilistId']}
fichas = {}
with gzip.open(ultima('fichas-anilist-*.jsonl.gz'), 'rt', encoding='utf-8') as fichero:
    fichero.readline()
    for linea in fichero:
        fila = json.loads(linea)
        if 'json' not in fila:  # la última línea solo marca el final
            continue
        datos = json.loads(gzip.decompress(base64.b64decode(fila['json'])))
        portada = (datos.get('coverImage') or {}).get('large') or (datos.get('coverImage') or {}).get('extraLarge')
        if portada and 'anilist' in portada:
            fichas[fila['anilistId']] = (portada, (fila.get('tituloRomaji') or '').lower())


def bajar(url):
    destino = cache / hashlib.sha1(url.encode()).hexdigest()
    if not destino.exists():
        time.sleep(PAUSA)
        try:
            peticion = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0'})
            destino.write_bytes(urllib.request.urlopen(peticion, timeout=20).read())
        except Exception:
            destino.write_bytes(b'')
    try:
        return Image.open(io.BytesIO(destino.read_bytes())).convert('L')
    except Exception:
        return None


def huella(imagen, lado):
    """dHash: cada bit dice si un punto de la miniatura es más claro que el de su derecha. Se usa la proporción 2:3 de un cartel y se promedia por bloques, como la app (`CoverHash`)."""
    ancho, alto = imagen.size
    util = min(ancho, alto * 2 // 3)
    alto_util = min(alto, util * 3 // 2)
    centro = imagen.crop(((ancho - util) // 2, (alto - alto_util) // 2, (ancho + util) // 2, (alto + alto_util) // 2))
    puntos = centro.resize((lado + 1, lado), Image.BOX).tobytes()
    bits = 0
    for fila in range(lado):
        for columna in range(lado):
            i = fila * (lado + 1) + columna
            bits = bits << 1 | (puntos[i] > puntos[i + 1])
    return bits


def distancia(a, b, lado):
    return bin(huella(a, lado) ^ huella(b, lado)).count('1') / (lado * lado)


def degradada(imagen):
    pequena = imagen.resize((120, max(1, imagen.size[1] * 120 // imagen.size[0])), Image.LANCZOS)
    salida = io.BytesIO()
    pequena.save(salida, 'JPEG', quality=25)
    return Image.open(io.BytesIO(salida.getvalue())).convert('L')


def parecido_nombre(a, b):
    x, y = set(a.split()), set(b.split())
    return len(x & y) / len(x | y) if x | y else 0.0


azar = random.Random(7)
candidatas = [(clave, enlaces[clave]) for clave in series if clave[0] in plantillas and enlaces.get(clave) in fichas]
azar.shuffle(candidatas)
ids = list(fichas)
casos = {'positivo': [], 'azar': [], 'nombre parecido': [], 'baja calidad': []}
fallidas = {}
for (fuente, slug), anime in candidatas:
    if len(casos['positivo']) >= args.muestra:
        break
    web = bajar(plantillas[fuente].replace('{aid}', str(series[(fuente, slug)]['aid'])).replace('{slug}', slug))
    buena = bajar(fichas[anime][0]) if web else None
    if not web or not buena:
        fallidas[fuente] = fallidas.get(fuente, 0) + 1
        continue
    casos['positivo'].append((fuente, web, buena))
    casos['baja calidad'].append((fuente, degradada(buena), buena))
    otra = bajar(fichas[azar.choice([i for i in ids if i != anime])][0])
    if otra:
        casos['azar'].append((fuente, web, otra))
    cercana = max((i for i in ids if i != anime), key=lambda i: parecido_nombre(fichas[anime][1], fichas[i][1]))
    if parecido_nombre(fichas[anime][1], fichas[cercana][1]) >= 0.4:
        vecina = bajar(fichas[cercana][0])
        if vecina:
            casos['nombre parecido'].append((fuente, web, vecina))

print('plantillas:', ', '.join(sorted(plantillas)), '· portadas que no se pudieron bajar:', fallidas or 'ninguna')
for lado in (8, 16):
    print(f'\nHuella de {lado}x{lado} · distancia = fracción de bits distintos (0 = iguales)')
    medidas = {nombre: [(f, distancia(a, b, lado)) for f, a, b in lista] for nombre, lista in casos.items()}
    for umbral in (0.10, 0.15, 0.20, 0.25, 0.30):
        trozos = [f'{n} {sum(d <= umbral for _, d in m)}/{len(m)}' for n, m in medidas.items() if m]
        print(f'  distancia <= {umbral:.2f}: ' + ' · '.join(trozos))
    if lado == 16:
        por_fuente = {}
        for fuente, d in medidas['positivo']:
            por_fuente.setdefault(fuente, []).append(d <= 0.25)
        print('  positivos reconocidos (<= 0.25) por web:', ' · '.join(f'{f} {sum(v)}/{len(v)}' for f, v in sorted(por_fuente.items())))


# Variantes de la huella de 8x8 de la app: además de la imagen entera, comparar recortes (quitar un marco, o la franja del título de abajo) y quedarse con la menor distancia.
def recorte(imagen, borde=0.0, abajo=0.0):
    ancho, alto = imagen.size
    return imagen.crop((int(ancho * borde), int(alto * borde), ancho - int(ancho * borde), alto - int(alto * (borde + abajo))))


def bits_distintos(a, b):
    return bin(huella(a, 8) ^ huella(b, 8)).count('1')


def con_borde(m):
    return lambda a, b: [(a, recorte(b, borde=m)), (recorte(a, borde=m), b)]


def sin_franja(m):
    return lambda a, b: [(recorte(a, abajo=m), recorte(b, abajo=m))]


VARIANTES = {
    'base (como la app)': [],
    'borde 4 %': [con_borde(0.04)],
    'borde 4 y 8 %': [con_borde(0.04), con_borde(0.08)],
    'sin franja 20 %': [sin_franja(0.20)],
    'borde 4 % + franja 20 %': [con_borde(0.04), sin_franja(0.20)],
    'borde 4 y 8 % + franja 15 y 25 %': [con_borde(0.04), con_borde(0.08), sin_franja(0.15), sin_franja(0.25)],
}

print('\nVariantes de recorte (huella 8x8, menor distancia en bits de 64; la app acepta hasta 9)')
for nombre, extras in VARIANTES.items():
    minimas = {caso: [min(bits_distintos(x, y) for x, y in [(a, b)] + [p for e in extras for p in e(a, b)]) for _, a, b in lista] for caso, lista in casos.items()}
    for umbral in (7, 8, 9):
        print(f'  {nombre:34s} <= {umbral}: ' + ' · '.join(f'{c} {sum(d <= umbral for d in m)}/{len(m)}' for c, m in minimas.items() if m))

# La carátula como una resta de 10 puntos como mucho: 0 si la app la reconoce (<= 9 bits); si no, 10 x (bits distintos, con tope en 32) / 32.
print('\nResta de la carátula con un máximo de 10 puntos (huella 8x8 sin recortes)')
for caso, lista in casos.items():
    if not lista:
        continue
    restas = [0.0 if (d := bits_distintos(a, b)) <= 9 else 10 * min(d, 32) / 32 for _, a, b in lista]
    tramos = ' · '.join(f'{nombre} {sum(lo <= r < hi for r in restas) * 100 // len(restas)} %' for nombre, lo, hi in (('0', 0, 0.001), ('1 a 4', 0.001, 5), ('5 a 7', 5, 8), ('8 a 10', 8, 11)))
    print(f'  {caso:16s} media {sum(restas) / len(restas):4.1f} · reparto de puntos restados: {tramos}')
