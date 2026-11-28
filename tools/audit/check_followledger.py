"""Comprueba en SQLite con el esquema real de `user-db` que `UserRows.followLedger` no pierde favoritos ni vistos cuando varias fichas cambian de serie a la vez.

Uso:  python -I tools/audit/check_followledger.py

Reproduce los UPDATE/DELETE de `UserRowsDao` (copiados tal cual, en dos variantes):
  - `viejo`: un `UPDATE OR IGNORE` por tabla seguido de un `DELETE` de lo que no pudo seguir a su ficha. Con una cadena (una fila entra en el id que otra
    fila está dejando en la misma sentencia) la fila que entra choca, se ignora y el DELETE la borra: pérdida silenciosa.
  - `nuevo` (el de la app desde la corrección de la auditoría): primero las filas que deben cambiar pasan a un id temporal negativo (único por fila) y después
    al definitivo; solo se descarta lo que de verdad coincide con otra fila de su serie.
Sale con código 1 si la variante nueva pierde algo o si la vieja ya no reproduce el fallo (la prueba dejaría de probar nada).
"""
import glob
import json
import sqlite3
import sys


def schema():
    path = sorted(glob.glob("app/schemas/app.kaizen.database.UserDB/*.json"), key=lambda p: int(p.replace("\\", "/").split("/")[-1].split(".")[0]))[-1]
    entities = {e["tableName"]: e["createSql"].replace("${TABLE_NAME}", e["tableName"]) for e in json.load(open(path, encoding="utf-8"))["database"]["entities"]}
    return [entities[t] for t in ("Ficha", "FavoriteAV1", "Record")]


FAV_MISMATCH = "EXISTS (SELECT 1 FROM Ficha m WHERE m.fuente = FavoriteAV1.source AND m.slug = FavoriteAV1.slug AND m.seriesId != FavoriteAV1.seriesId)"
REC_MISMATCH = "EXISTS (SELECT 1 FROM Ficha m WHERE m.fuente = Record.source AND m.slug = Record.slug AND m.seriesId != Record.seriesId)"

OLD = [
    "UPDATE OR IGNORE FavoriteAV1 SET seriesId = (SELECT m.seriesId FROM Ficha m WHERE m.fuente = FavoriteAV1.source AND m.slug = FavoriteAV1.slug) WHERE " + FAV_MISMATCH,
    "DELETE FROM FavoriteAV1 WHERE " + FAV_MISMATCH,
    "UPDATE OR IGNORE Record SET seriesId = (SELECT m.seriesId FROM Ficha m WHERE m.fuente = Record.source AND m.slug = Record.slug) WHERE " + REC_MISMATCH,
    "DELETE FROM Record WHERE " + REC_MISMATCH,
]

# Fase 1: las filas que deben cambiar salen de su id a uno temporal negativo y único (los ids de serie reales son siempre > 0);
# fase 2: entran en el definitivo; las que choquen con una fila que ya estaba en esa serie se ignoran y se borran (una por serie).
NEW = [
    "UPDATE FavoriteAV1 SET seriesId = -(1 + rowid) WHERE " + FAV_MISMATCH,
    "UPDATE OR IGNORE FavoriteAV1 SET seriesId = (SELECT m.seriesId FROM Ficha m WHERE m.fuente = FavoriteAV1.source AND m.slug = FavoriteAV1.slug) WHERE seriesId < 0",
    "DELETE FROM FavoriteAV1 WHERE seriesId < 0",
    "UPDATE Record SET seriesId = -(1 + rowid) WHERE " + REC_MISMATCH,
    "UPDATE OR IGNORE Record SET seriesId = (SELECT m.seriesId FROM Ficha m WHERE m.fuente = Record.source AND m.slug = Record.slug) WHERE seriesId < 0",
    "DELETE FROM Record WHERE seriesId < 0",
]


def run(statements, before_rows, ficha_after, favs, recs):
    db = sqlite3.connect(":memory:")
    for sql in schema():
        db.execute(sql)
    # Estado anterior: las filas del usuario con los ids de antes (el orden de inserción es el de rowid).
    for fuente, slug, sid in before_rows:
        db.execute("INSERT INTO Ficha (fuente, slug, seriesId) VALUES (?,?,?)", (fuente, slug, sid))
    for fuente, slug, sid in favs:
        db.execute("INSERT INTO FavoriteAV1 (aid, name, slug, type, category, source, seriesId) VALUES (0,'n',?, 't','_NONE_',?,?)", (slug, fuente, sid))
    for fuente, slug, sid, number in recs:
        db.execute("INSERT INTO Record (eid, name, number, aid, slug, date, source, seriesId) VALUES (0,'n',?,0,?,0,?,?)", (number, slug, fuente, sid))
    # El libro cambia (SeriesLedger.apply).
    for fuente, slug, sid in ficha_after:
        db.execute("UPDATE Ficha SET seriesId = ? WHERE fuente = ? AND slug = ?", (sid, fuente, slug))
    for sql in statements:
        db.execute(sql)
    got_f = sorted(db.execute("SELECT source, slug, seriesId FROM FavoriteAV1").fetchall())
    got_r = sorted(db.execute("SELECT source, slug, seriesId, number FROM Record").fetchall())
    return got_f, got_r


def main():
    A, B, X = 1000, 2000, 3000
    # La serie B tenía dos fichas (b y d); d se separa a X y la ficha c, que era de A, se une a B. Cada serie tenía un favorito y un capítulo visto.
    before = [("s", "b", B), ("s", "d", B), ("s", "c", A)]
    after = [("s", "d", X), ("s", "c", B)]
    # El favorito de A se insertó antes que el de B: es el orden de rowid en el que el UPDATE viejo lo procesa primero.
    favs = [("s", "c", A), ("s", "d", B)]
    recs = [("s", "c", A, 1.0), ("s", "d", B, 1.0)]
    expect_f = [("s", "c", B), ("s", "d", X)]
    expect_r = [("s", "c", B, 1.0), ("s", "d", X, 1.0)]
    old = run(OLD, before, after, favs, recs)
    new = run(NEW, before, after, favs, recs)
    ok = True
    print("viejo:", old)
    print("nuevo:", new)
    if old == (expect_f, expect_r):
        print("AVISO: la variante vieja ya no reproduce el fallo; la prueba no prueba nada")
        ok = False
    if new != (expect_f, expect_r):
        print("FALLO: la variante nueva pierde o mueve mal filas")
        ok = False
    # Caso sin cadena: dos favoritos que de verdad acaban en la misma serie dejan uno solo (el que ya estaba), y el otro se descarta.
    before2 = [("s", "p", A), ("s", "q", B)]
    after2 = [("s", "q", A)]
    favs2 = [("s", "p", A), ("s", "q", B)]
    got = run(NEW, before2, after2, favs2, [])
    if got[0] != [("s", "p", A)]:
        print("FALLO: un duplicado real no se resolvió quedándose el que ya estaba:", got)
        ok = False
    # Caso trivial: sin cambios no se toca nada.
    same = run(NEW, [("s", "p", A)], [], [("s", "p", A)], [("s", "p", A, 2.0)])
    if same != ([("s", "p", A)], [("s", "p", A, 2.0)]):
        print("FALLO: sin cambios se tocó algo:", same)
        ok = False
    print("OK" if ok else "FALLO")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
