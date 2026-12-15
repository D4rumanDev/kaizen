---
title: Verificación en la Shield - uniones portables (1-dic-2026)
type: verification
tags:
  - kaizen
  - sdd
  - uniones
timestamp: 2026-12-01T10:30:00Z
---

# Verificación T024 en la Shield (1-dic-2026)

Equipo: Shield, 6.3.0 (266). Plan validado por el usuario el 1-dic; el paso 4 (`SPLIT` de prueba) **se omitió por decisión del usuario («por ahora A»)** porque no existe forma comprobada de deshacerlo.

| Criterio | Medida | Resultado |
| --- | --- | --- |
| C4 favoritos, vistos y progreso intactos | `STATUS`: 304 favoritos, 6807 vistos (6769 el 29-nov; la subida son capítulos vistos desde entonces) | cumplido (sin pérdidas; no hay cifras previas exactas del mismo día) |
| C2 `audit.py groups` a 0 | Con la copia directa: 151 de 5983, pero la fotografía es del 28-nov (anterior a la migración): **no válida**. Reconstruido en el PC con `PartitionDeCopiaTest` sobre `backups/tv-2026-12-01/`: **0 de 6150**, 0 separaciones rotas, 2016 separaciones y 9 uniones | cumplido **solo por reconstrucción**, no medido en la tele |
| C9 sin `FATAL` ni `ANR` | `tv.js logs` (`backups/tv-logs/2026-12-01-09-58-29`): 0 `FATAL EXCEPTION` en `debug.log` y logcat, 0 `ANR in` | cumplido |
| C5 idempotencia | La migración de arranque se anota en cada arranque (1, 32, 14, 3 y 3 ms): no repite trabajo. El texto del registro dice «solo la primera vez» aunque sale siempre | cumplido; texto del registro engañoso |
| C6 importar fichero antiguo sin uniones | hecho el 29-nov (`b93d5840`: 0 altas) | cumplido el 29-nov |
| C7 seis enlaces no se quitan dos veces | sin medir hoy | pendiente |
| `SPLIT` de prueba y su deshacer | no ejecutado | **omitido** (sin mecanismo de deshacer) |
| Comprobación con el mando | no hecha (la hace el usuario) | pendiente |

Errores del registro, ajenos a las uniones: `Poca memoria libre` (E16, 7), nombres sin resolver de servidores muertos o filtrados (`uqload.is`, `mixdrop.ps`, `byselapuix.com`), `animegratis.net` con 403 y la Shield sin llegar al NAS (`SmbException`).

Copia previa de esta verificación: `backups/tv-2026-12-01/` (`kaizen-backup-20261201-101812.json`).
