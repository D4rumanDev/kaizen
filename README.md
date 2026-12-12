# KAIZEN

Aplicación de anime para **Android TV** (probada en NVIDIA Shield TV, Sony BRAVIA y tableta). Reúne varias fuentes web en una sola interfaz 100 % navegable con el mando a distancia (y adaptada también a pantalla táctil): `animeav1`, `animeflv`, `animeflv.ar`, `animegratis`, `jkanime`, `monoschinos` y `verani`.

## Qué hace

- **Catálogo unificado y AniList:** recorre periódicamente las fuentes activas (o importa semillas portables firmadas) y agrupa las series repetidas mediante emparejado con **AniList**, con revisión interactiva de dudas, puntuaciones claras y carátula común.
- **Inicio y exploración:** secciones configurables (*Inicio*, *Favoritos*, *Mi lista*, *Vistos*, *Recomendados*, *Mejores*, *Emisión*, *Fuentes*), filas «Continuar viendo» y «Capítulos recientes», búsqueda tolerante a acentos y vocales largas, filtros por estado/género y orden personalizable.
- **Reproductor Media3 (ExoPlayer):** controles adaptados al mando y al toque en tableta, cambio automático de refresco (AFR), salto de intro y cierre con **AniSkip** (validado por duración), cuenta atrás de siguiente capítulo, decodificador alternativo y ordenación inteligente de servidores según su **calidad real medida**.
- **Red resistente a bloqueos:** bypass de Cloudflare con el mismo protocolo de pausas que las fuentes, desvío de IP ante bloqueos de LaLiga (`hayahora.futbol`), DNS de relevo sobre TLS (Quad9) y túnel **WARP** integrado exclusivo para Kaizen.
- **Copias y sincronización multi-dispositivo:** copias locales, en carpeta de red **SMB** (con asistente mDNS) y sincronización remota (**WebDAV** o SMB) de favoritos, historial, estados, reglas de unión, enlaces de AniList y ajustes de comportamiento entre televisores.
- **Estadísticas, Ayuda y Actualizaciones:** estadísticas de actividad, conexión (separando bloqueos de operador/DNS) y calidad por servidor; ayuda integrada pensada para Smart TV en `Configuración › Ayuda`; y aviso e instalación verificada de nuevas versiones desde GitHub Releases.
- **Modo parental:** desenfoque de carátulas de contenido sensible en Android TV 9+.

## Compilar y probar

Requiere **JDK 17** y el **SDK de Android**. La variante de producción se llama `tv`.

```bash
# Pruebas unitarias en la JVM
./gradlew --no-daemon :app:testDebugUnitTest

# Compilación de la variante TV
./gradlew --no-daemon :app:assembleTv
```

### Herramientas principales (`tools/`)

- `node tools/tv.js deploy` — compila, instala de forma segura (`-r -f` en memoria interna) y verifica el arranque en la TV por ADB.
- `node tools/tv.js logs` — recoge `debug.jsonl` y `logcat` de la TV.
- `node tools/ship.js check` — ejecuta comprobaciones de seguridad, pruebas unitarias y compilación generando el SHA de auditoría.
- `node tools/release.js` — automatización de release en GitHub e instalación.
- `tools/build-kaizen.sh` — script clásico en Git Bash para compilar, firmar, instalar y comprobar arranque.

## Documentación

- **[Mapa del código](docs/CODEBASE-MAP.md)** — puntos de entrada, paquetes, ficheros clave y comandos de verificación.
- **[Base de conocimiento (Wiki)](docs/wiki/index.md)** — índice general de guías, referencias, pendientes y bitácora.
- **[Mapa de arquitectura](docs/wiki/architecture.md)** — subsistemas internos y flujo de datos de la web a la pantalla.
- **[Manual de herramientas](tools/README.md)** — guía completa de scripts (`tv.js`, `ship.js`, `release.js`, `bench.js`, auditoría y conectores).

## Licencia

MIT. Ver [LICENSE](LICENSE). El código de UKIKU en el que se basa este proyecto, lo que KAIZEN toma de SmartTube y los agradecimientos a todos los proyectos y personas de los que depende están en [THIRD_PARTY.md](THIRD_PARTY.md).
