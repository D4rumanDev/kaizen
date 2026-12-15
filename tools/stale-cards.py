#!/usr/bin/env python3
"""Informe de «Tarjeta desfasada» (el icono de «visto» que falta) a partir de un debug.jsonl.

Uso:  python tools/stale-cards.py <debug.jsonl> [--json]
      (el fichero lo baja `node tools/tv.js logs`, a backups/tv-logs/<fecha>/debug.jsonl)

Qué cuenta, por cada vida del proceso (la separan las líneas «Libro de series cargado en memoria»):
  - cuántas anotaciones y ráfagas de «Tarjeta desfasada» hubo y cuánto tardó la primera en salir;
  - si el conjunto de vistos «lo contiene» alguna vez (true = la causa es otra, no un conjunto congelado);
  - si el capítulo figura en los registros de la ficha con el mismo id de serie (false = id distinto);
  - las series y capítulos más repetidos y las aperturas de la app (línea «Datos al abrir la app») cercanas.

Lectura: anotaciones solo en procesos largos y ninguna en los cortos = el conjunto de vistos dejó de seguir a Room en ese proceso
(causa hallada el 15-dic-2026: AppExit cancelaba el ámbito del que colgaba). Solo lectura: no toca la TV ni la base.
"""
import collections
import json
import re
import sys
from datetime import datetime

TS = "%Y-%m-%d %H:%M:%S"
STALE = "Tarjeta desfasada"
PROCESS_START = "Libro de series cargado en memoria"
APP_OPEN = "Datos al abrir la app"


def load(path):
    rows = []
    with open(path, encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if line:
                try:
                    rows.append(json.loads(line))
                except ValueError:
                    pass
    return rows


def when(row):
    return datetime.strptime(row["t"], TS)


def parse_stale(row):
    m = row["m"]
    cap = re.search(r"(\S+) cap=([\d.]+) sin marca", m)
    sid = re.search(r"memoria=(\d+)", m)
    contains = re.search(r"lo contiene=(true|false)", m)
    regs = m.split("registros de la ficha: ", 1)[1] if "registros de la ficha: " in m else ""
    hit = re.search(r"cap=%s eid=\d+ serie=(\d+)" % re.escape(cap.group(2)), regs) if cap else None
    return {
        "ficha": cap.group(1) if cap else "?",
        "cap": cap.group(2) if cap else "?",
        "set_contains": contains.group(1) == "true" if contains else None,
        "record_same_id": bool(hit and sid and hit.group(1) == sid.group(1)),
    }


def report(rows):
    starts = sorted(when(r) for r in rows if PROCESS_START in r["m"])
    opens = sorted(when(r) for r in rows if APP_OPEN in r["m"])
    stale = [(when(r), parse_stale(r)) for r in rows if STALE in r["m"]]
    lives = []
    for i, s in enumerate(starts):
        end = starts[i + 1] if i + 1 < len(starts) else datetime.max
        mine = [(t, p) for t, p in stale if s <= t < end]
        bursts = sorted({t for t, _ in mine})
        lives.append({
            "inicio": str(s),
            "anotaciones": len(mine),
            "rafagas": len(bursts),
            "primera_tras_s": int((bursts[0] - s).total_seconds()) if bursts else None,
        })
    return {
        "anotaciones": len(stale),
        "procesos": len(starts),
        "aperturas": len(opens),
        "vidas": lives,
        "conjunto_lo_contiene_true": sum(1 for _, p in stale if p["set_contains"]),
        "registro_con_mismo_id": sum(1 for _, p in stale if p["record_same_id"]),
        "mas_repetidas": collections.Counter("%s cap=%s" % (p["ficha"], p["cap"]) for _, p in stale).most_common(5),
        "capitulos": collections.Counter(p["cap"] for _, p in stale).most_common(5),
    }


def main(argv):
    args = [a for a in argv if not a.startswith("--")]
    if not args:
        print(__doc__)
        return 2
    out = report(load(args[0]))
    if "--json" in argv:
        print(json.dumps(out, ensure_ascii=False, indent=2))
        return 0
    print("Anotaciones de «%s»: %d en %d procesos (%d aperturas de la app)" % (STALE, out["anotaciones"], out["procesos"], out["aperturas"]))
    for v in out["vidas"]:
        if v["anotaciones"]:
            print("  proceso desde %s: %d anotaciones en %d ráfagas; la primera a las %.1f h de arrancar"
                  % (v["inicio"], v["anotaciones"], v["rafagas"], v["primera_tras_s"] / 3600))
    sin = sum(1 for v in out["vidas"] if not v["anotaciones"])
    print("  procesos sin ninguna anotación: %d" % sin)
    print("El conjunto de vistos lo contenía (true): %d  |  el registro estaba con el mismo id de serie: %d" % (out["conjunto_lo_contiene_true"], out["registro_con_mismo_id"]))
    print("Más repetidas:", "; ".join("%s ×%d" % kv for kv in out["mas_repetidas"]))
    print("Capítulos:", "; ".join("%s ×%d" % kv for kv in out["capitulos"]))
    return 0


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main(sys.argv[1:]))
