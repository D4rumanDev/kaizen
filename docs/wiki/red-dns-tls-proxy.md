---
title: Red: DNS, TLS y proxy local
type: reference
tags:
  - kaizen
  - red
  - tls
  - dns
updated: 2026-12-11
---

# Red: DNS, TLS y proxy local

Qué hace la app con la red y dónde están sus límites. Los ajustes se cambian en Configuración › Servidores y red. Esta página dice lo que se comprobó en el código el 20-nov-2026; lo que no se revisó va marcado.

## Qué cliente valida qué

La validación TLS la decide [`TlsPolicy`](../../app/src/main/java/app/kaizen/commons/TlsPolicy.kt): la del sistema por defecto y, si el usuario activa «permisiva» (solo en memoria, hasta cerrar la app), acepta cualquier certificado.

| Cliente | Política | Para qué |
|---|---|---|
| `AppHttpClient.streaming()` | `TlsPolicy` (la permisiva les afecta) | Fuentes por scraping (`SourceHttp`), el proxy local y las imágenes de la app |
| `AppHttpClient.get()` | `TlsPolicy` | Variante con caché en disco; hoy no la usa nadie en `src/main` |
| `AppHttpClient.strict()` | Sistema, siempre | AniList y AniSkip: sus respuestas se guardan y no deben poder falsearse |
| Cliente de `LaLigaBlock` | Sistema, siempre | Servicio de un tercero |
| `AppHttpClient.strict()` en `UpdateChecker` y `UpdateFlow` | Sistema, siempre | Aviso y descarga de versiones nuevas (GitHub); ver más abajo |

Por qué `strict()`: con el modo permisivo activo para arreglar un servidor de vídeo, un intermediario podría falsificar las respuestas de AniList y con ellas los enlaces y las fichas guardadas. `strict()` comparte dispatcher y pool con el cliente base (así `AppHttpClient.shutdown()` lo corta también) pero no su fábrica de sockets: una conexión abierta con la política permisiva no se reutiliza. Las imágenes siguen con la política permisiva a propósito: no llevan datos sensibles y algunas fuentes tienen certificados rotos.

No revisado para esta página: `JsExtractor`, `WebDavStore` y `WarpTunnel`, que construyen su propio cliente.

## Aviso de versiones nuevas y actualización desde la app

[`UpdateChecker`](../../app/src/main/java/app/kaizen/commons/UpdateChecker.kt) mira la última release de `D4rumanDev/kaizen` (`api.github.com/repos/D4rumanDev/kaizen/releases/latest`). Si es más nueva que la instalada, muestra la etiqueta «Nueva versión X» en Inicio, junto a la hora; al pulsarla se abre un diálogo para **descargar e instalar**, dejarlo para más tarde u omitir esa versión.

- **Ajuste:** Configuración › Acerca de › Actualizaciones › «Avisar de versiones nuevas» (Avisar, de fábrica, o No mirar: sin peticiones ni etiqueta). «Comprobar ahora» mira aunque esté en «No mirar», no respeta el límite de 24 h y devuelve la etiqueta si se había omitido.
- **Cuándo mira:** 20 s después de abrir la app, en segundo plano, como mucho una vez cada 24 h (6 h tras un fallo). Nunca durante la reproducción.
- **Qué se acepta de la API:** solo etiquetas numéricas (`v6.3.0`, `6.3`); borradores, prereleases y cualquier otra etiqueta se ignoran. La dirección que se enseña sale de la etiqueta validada, no del `html_url` de la respuesta. El cuerpo se lee con tope de 256 KB.

### Descargar e instalar ([`UpdateFlow`](../../app/src/main/java/app/kaizen/commons/UpdateFlow.kt), [`UpdateInstaller`](../../app/src/main/java/app/kaizen/commons/UpdateInstaller.kt), [`UpdateInstall`](../../app/src/main/java/app/kaizen/commons/UpdateInstall.kt))

Falla cerrado: si cualquier comprobación falla, se borra el fichero y no se instala nada. En este orden:

1. **Permiso:** `REQUEST_INSTALL_PACKAGES` está declarado en el manifiesto de `tv` (antes se quitaba a propósito). Android pide una vez «instalar apps desconocidas» para Kaizen; si esa TV no tiene la pantalla, el diálogo lo dice y remite a la dirección de la release.
2. **Asset exacto:** `app-tv.apk` de la release avisada (no borrador ni prerelease), `state` «uploaded», tamaño entre 1 B y 60 MB, y `browser_download_url` igual a `https://github.com/D4rumanDev/kaizen/releases/download/<etiqueta>/app-tv.apk`.
3. **Huella obligatoria:** el `digest` `sha256:…` que publica la API de GitHub. **Sin `digest` no se instala.**
4. **Descarga:** cliente estricto (TLS siempre con el sistema), `FallbackDns`, sin redirecciones entre https y http (las de GitHub a `objects.githubusercontent.com` sí, son https), el tamaño recibido debe ser exactamente el anunciado y se corta si lo pasa. Va a `cacheDir/updates/app-tv.apk.part` y se renombra al terminar; se borra ante cualquier fallo o cancelación.
5. **SHA-256** del fichero igual al `digest`.
6. **Paquete:** `getPackageArchiveInfo` del fichero: mismo paquete, `versionCode` mayor que el instalado y **exactamente las mismas firmas** (SHA-256 de los certificados) que la app instalada. Si no se puede leer la firma instalada, no se instala.
7. **Instalación:** sesión de `PackageInstaller` (sin `FileProvider`). El sistema pide la confirmación final y vuelve a comprobar la firma. El resultado llega a `UpdateInstallReceiver` (no exportado).

- **Qué se guarda** (`kaizen_update_*`): cuándo se miró y se intentó, la etiqueta más nueva, la de la que ya se avisó y la omitida. Nada de esto entra en la copia de ajustes.
- **Privacidad:** las peticiones a `api.github.com` y `github.com` (y al host al que GitHub redirija la descarga) revelan la IP y el User-Agent de la app (`UserAgent.current()`); nada más, sin identificadores ni correo.
- **Límite de la defensa:** quien controle la release pero no la clave de firma no puede instalar nada (la huella la publica la misma cuenta, así que la comprobación de firma es la que protege). Quien tuviera la clave de firma sí podría. No hay revocación: una versión mala ya instalada solo se arregla publicando otra mayor.
- **Límite de GitHub:** la API sin credenciales admite 60 peticiones por hora y IP; con una al día no se acerca.

## Bloqueos de LaLiga: desvío de IP

Los operadores bloquean por IP las direcciones de Cloudflare compartidas con webs pirata (lista en `hayahora.futbol`, que la app lee cada 5 minutos). [`BlockDetour`](../../app/src/main/java/app/kaizen/commons/BlockDetour.kt) rodea el bloqueo sin túnel: si el DNS de la red resolvió un nombre y **todas** sus IP son de Cloudflare ([`CloudflareRanges`](../../app/src/main/java/app/kaizen/commons/CloudflareRanges.kt)) y están bloqueadas, se conecta por otra IP de Cloudflare vista al resolver otros nombres (Cloudflare enruta por SNI).

- **No se salta el filtro de la red:** actúa solo sobre lo que el DNS de la red ya resolvió; lo que AdGuard filtra sigue fallando. La lista de `hayahora` solo excluye IP, nunca elige destinos.
- **TLS:** el certificado se valida contra el nombre real; con la validación permisiva el desvío no actúa. Una IP alternativa que no sirve se descarta 10 minutos.
- **Ajuste:** Configuración › Servidores y red › Bloqueos › «Rodear bloqueos cambiando de IP de Cloudflare» (`desvio_bloqueos`, activado de fábrica).
- **Pantalla Fuentes (simplificada el 29-nov):** arriba, una sola línea de estado («Conexión correcta · Wi-Fi»); si algo falla o avisa, solo esos pasos en lista, en lenguaje llano, y un botón «Arreglar conexión» ([`ConnectionDoctor`](../../app/src/main/java/app/kaizen/commons/ConnectionDoctor.kt): enciende el desvío, relee los bloqueos, comprueba las fuentes activas y, si siguen bloqueadas, pone WARP en «solo con bloqueo»). La hora y el DNS no se arreglan desde la app: se dicen y se explica cómo. El modelo paso a paso sigue en [`ConnectionSteps`](../../app/src/main/java/app/kaizen/tv/ui/ConnectionSteps.kt) (seis pasos, con «Esperando» para los que dependen de otro que falla); el modo de WARP se cambia en Configuración › Bloqueos. Debajo, las fuentes con su camino y su causa.

## Cómo sale una petición a una fuente, paso a paso

```
 0  HORA            ¿la fecha y hora de la tele son correctas?            [HECHO: ClockCheck]
    │               Con la hora mal, todos los certificados fallan. Se compara con la
    │               cabecera Date de cualquier respuesta; si difiere >5 min: aviso
    ▼               «La hora de la tele está mal» y no se culpa a la fuente.
                    (`ClockCheck`: una muestra por web, mediana, tolerancia de 5 min; anota
                    también los certificados fuera de fecha.)
 1  CONEXIÓN        ¿hay red con salida? Wi-Fi / Ethernet / ninguna       [HECHO: NetworkState]
    │               Sin salida: «Sin Internet», no se mide ni se pausa nada.
    ▼               (Mostrar el tipo de red en la tarjeta Internet: propuesto.)
 2  DNS DE LA RED   el DNS de casa (AdGuard) resuelve el nombre           [HECHO: FallbackDns]
    │               · no resuelve o da 0.0.0.0  → FILTRADO: se respeta y se dice
    │                 «tu DNS no resuelve el nombre» (nunca se salta el filtro)
    ▼               · resuelve → siguen las IP que dio la red.
 3  BLOQUEOS        ¿están esas IP en la lista de LaLiga? (hayahora, 5 min) [NUEVO: LaLigaBlock]
    │               · no → se usan tal cual
    ▼               · lista desconocida → se usan tal cual (se corrige en el paso 6)
 4  DESVÍO DE IP    ¿todas bloqueadas y de Cloudflare?                    [NUEVO: BlockDetour]
    │               sí → otra IP de Cloudflare libre (el nombre y el certificado, los de la web)
    ▼               no → las mismas IP.
 5  CONEXIÓN SEGURA TCP + TLS estricto contra el nombre real             [HECHO: TlsPolicy]
    │               Con TLS «permisivo» el desvío y el relevo no actúan.
    ▼
 6  SI FALLA        la red resolvió pero no conecta:                      [NUEVO]
    │               1º otra IP de Cloudflare (forzada 2 min) → 2º DNS de relevo (Quad9, 2 min)
    ▼               un nombre sin resolver NO pasa por aquí.
 7  RESPUESTA       Cloudflare pide verificación → bypass (WebView)       [HECHO: bypass]
    │               HTTP 403/5xx seguidos → pausa de la fuente 2/5/10 min y 1 h
    ▼
 8  ÚLTIMO RECURSO  si sigue bloqueada: túnel WARP «solo con bloqueo»     [HECHO]
    │               Lleva todo internet menos la red local (`WarpRoutes`), usa el DNS de la
    │               red, baja 5 min después de levantarse el bloqueo y «solo con bloqueo» solo
    │               sube si la fuente bloqueada además falla. Limitar `AllowedIPs` a los rangos
    │               de Cloudflare: pendiente de medir (ver pendientes).
    ▼
 9  PANEL FUENTES   por qué camino responde cada fuente (red, otra IP, relevo, WARP),
                    la causa del fallo y «Arreglar conexión» (una pulsación).
```

## DNS

[`FallbackDns`](../../app/src/main/java/app/kaizen/commons/FallbackDns.kt) resuelve con el DNS de la red y solo recurre al de relevo si la red **resolvió** el nombre y no se consigue conectar (un nombre sin resolver o con `0.0.0.0` es un filtro de la red y se respeta; tampoco con TLS permisivo):

- El relevo es DNS sobre TLS (puerto 853, certificado comprobado). De fábrica Quad9; Cloudflare y Google son alternativas (`FallbackDns.Provider`).
- Un servidor pasado al relevo se resuelve así durante 2 minutos; las respuestas se recuerdan 5 minutos y una sin respuesta 30 segundos. Tope de 512 nombres.
- Solo acepta IPv4 públicas del relevo y descarta las demás. Solo consulta registros A.
- `noRelay` en una petición respeta el filtro de la red (p. ej. AdGuard): lo que bloquea falla.
- `diagnose` distingue, para un nombre que la red no resuelve, si lo filtra la red (el relevo sí lo tiene), si no existe (el relevo tampoco) o si no se sabe (el relevo no contesta o contesta con error). Sirve para avisar y para las estadísticas; la respuesta no se usa para conectar y los nombres de la red local no se preguntan.

## Estadísticas: qué cuenta como fallo

Un fallo causado por la red o el operador no es de la fuente ni del servidor: se anota como incidencia (Estadísticas › Conexión, apartado «De tu red, tu operador o sin comprobar») pero no suma a su porcentaje de fallos, que es lo que ordena fuentes y servidores (`OUTSIDE_CAUSES`, desde el 11-dic-2026).

| Código | Cuándo | ¿Cuenta? |
|---|---|---|
| E01 Nombre sin resolver | Ni la red ni el relevo resuelven el nombre | Sí |
| E23 Bloqueo de LaLiga | La IP del error está en la lista; o, si el error no la dice (tiempo, corte, certificado), todas las IPv4 del servidor lo están y la app no iba por otro camino | No |
| E29 Bloqueado por tu DNS | La red no resuelve el nombre y el relevo sí, o la red lo manda a una dirección vacía (`0.0.0.0` o una privada) | No |
| E30 Nombre sin comprobar | La red no lo resuelve y el relevo no contesta | No |

Límites: sin lista de bloqueos (aviso, desvío y WARP «solo con bloqueo» apagados) no se reconoce E23. El registro de errores no hace estas consultas, así que ahí un nombre filtrado sale como E01. Lo anotado antes del cambio no se corrige.

## Proxy local para reproductores externos

[`KaizenProxy`](../../app/src/main/java/app/kaizen/commons/KaizenProxy.kt) escucha solo en `127.0.0.1` (puertos 6992 a 7010), con un máximo de 16 sesiones, identificadas por un UUID y caducadas a las 6 horas sin uso. Cada sesión solo puede pedir los hosts de su vídeo y los que aparezcan en sus listas o redirecciones.

Desde el 20-nov-2026 no llega a direcciones privadas ([`PrivateAddress`](../../app/src/main/java/app/kaizen/commons/PrivateAddress.kt)): el propio equipo, `0/8`, `10/8`, `172.16/12`, `192.168/16`, enlace local (`169.254/16`, `fe80::/10`), `100.64/10` (CGNAT), `198.18/15` (pruebas de red), `fc00::/7`, multicast, difusión e IPv4 mapeada en IPv6. La comprobación está en el socket (`GuardedSocketFactory`), en el momento de conectar, para cubrir nombres resueltos, IP literales (OkHttp no consulta el DNS con ellas) y los saltos de una redirección. Para que ningún camino se la salte, el cliente del proxy no usa el proxy del sistema (un SOCKS crea su propio socket) y tiene su propio pool de conexiones (no reutiliza una abierta por otro cliente sin guardián). También resuelve con `FallbackDns`. Un destino bloqueado así no cuenta como servidor caído en `HostGate`.

## Límites conocidos

- El relevo DNS no consulta registros AAAA: en una red solo IPv6 o con NAT64 no daría nada útil. Añadirlos tiene el riesgo de esperas largas con un IPv6 roto.
- El filtro de direcciones privadas no cubre los prefijos que traducen IPv4 dentro de IPv6 (NAT64, `64:ff9b::/96`).
- No hay fijación de certificados.
- La clave privada de WARP (cuenta gratuita anónima) se guarda cifrada con el Keystore de Android (desde el 29-nov; la clave antigua en claro se migra al primer uso); la protegen además el sandbox de Android y `allowBackup=false`. «Renovar la cuenta de WARP» crea una cuenta nueva.
- Tráfico sin cifrar solo a `127.0.0.1` y `localhost`, el proxy local (`network_security.xml`, desde el 11-dic-2026).
