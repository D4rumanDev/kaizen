package app.kaizen.domain

/** De quién es el problema, según la causa (corregido con la historia del servidor y la fuente: ver [diagnose]). */
enum class Origin(val label: String) {
    DEVICE("Esta TV"), NETWORK("Tu red"), SERVER("El servidor"), SOURCE("La fuente (web de capítulos)"),
    FILE("El archivo de vídeo"), APP("Kaizen (el extractor)"), UNKNOWN("Sin determinar")
}

/**
 * **El único catálogo de errores de la app**: conexiones (fuentes, servidores, enlaces) y reproducción. Cada causa lleva su número (E01…, el mismo en
 * «Estadísticas» y en el panel de depuración), qué significa, de quién suele ser ([origin]) y cómo se arregla ([fix]). Se guarda por [code]: no cambiarlo.
 */
enum class Cause(val number: Int, val code: String, val label: String, val meaning: String, val origin: Origin, val fix: String) {
    DNS(1, "dns", "Nombre sin resolver", "No se puede resolver el nombre del servidor: puede que el dominio ya no exista. Si lo filtra tu DNS, en las estadísticas sale como E29.", Origin.NETWORK,
        "Probar con otro servidor del capítulo; si todos fallan, revisar el DNS de la red."),
    TIMEOUT(2, "timeout", "Sin respuesta a tiempo", "El servidor tardó demasiado o la comprobación se cortó por tiempo: está saturado o lento.", Origin.SERVER,
        "Reintentar en unos minutos o elegir otro servidor."),
    CONNECTION(3, "conexion", "Conexión rechazada o cortada", "No se pudo abrir o mantener la conexión (rechazada, reiniciada o sin ruta): el servidor está caído o te bloquea.", Origin.NETWORK,
        "Comprobar la red de la TV; si otras webs van, cambiar de servidor."),
    TLS(4, "tls", "Error de seguridad (TLS)", "Falla el certificado o el cifrado: la web tiene el certificado caducado o no coincide con su nombre.", Origin.SERVER,
        "Revisar fecha y hora de la TV (si están mal, es de la TV); si son correctas, cambiar de servidor."),
    BLOCKED(5, "bloqueo", "Bloqueo (403)", "La web rechaza las peticiones de la app: protección anti-bots o bloqueo por IP.", Origin.SERVER,
        "Reabrir el capítulo para obtener un enlace nuevo; si persiste, otro servidor."),
    NOT_FOUND(6, "no-existe", "No encontrado (404)", "La página o el vídeo ya no existe en esa dirección.", Origin.SOURCE,
        "Reabrir el capítulo (enlace nuevo) u otro servidor; si es siempre de la misma fuente, esa fuente ofrece enlaces muertos."),
    REJECTED(7, "rechazo", "Petición rechazada (4xx)", "El servidor no acepta lo que se le pide (405: método no admitido, 429: demasiadas peticiones…): el extractor puede estar desactualizado.", Origin.SERVER,
        "Esperar un minuto y reintentar; si no cambia, el extractor de ese servidor está desactualizado."),
    SERVER_ERROR(8, "servidor", "Error del servidor (5xx)", "El servidor falla por dentro o está en mantenimiento.", Origin.SERVER,
        "No es cosa de la app: probar otro servidor o más tarde."),
    EXTRACTOR(9, "extractor", "Página no entendida", "La web respondió, pero con algo distinto de lo esperado (una verificación de Cloudflare, otro formato…): el extractor de ese servidor está desactualizado o la web lo bloquea.", Origin.APP,
        "Probar otro servidor; si siempre falla el mismo, hay que actualizar su extractor."),
    NO_VIDEO(10, "sin-video", "Sin vídeo", "El servidor respondió, pero no dio ningún vídeo reproducible: el vídeo se borró o el extractor ya no entiende su página.", Origin.SERVER,
        "Otro servidor del mismo capítulo."),
    BAD_FILE(11, "fichero", "Vídeo dañado o no admitido", "El vídeo llegó, pero su contenedor está corrupto o su formato no lo entiende ningún decodificador (ni el del sistema ni el de software).", Origin.FILE,
        "Reintentar (puede ser una descarga cortada) u otro servidor o calidad; el panel de depuración enseña el códec."),
    DECODER(12, "decodificador", "El decodificador falla", "El decodificador no arranca o se rompe a mitad: el vídeo excede lo que soporta la TV (resolución, 10 bits…) o falta memoria.", Origin.DEVICE,
        "Probar el decodificador de software o una calidad menor."),
    AUDIO_OUTPUT(13, "salida-audio", "La salida de audio falla", "El sistema no consigue abrir o escribir en la salida de audio (HDMI, receptor).", Origin.DEVICE,
        "Reiniciar el reproductor; si persiste, revisar la salida de audio de la TV."),
    SLOW(14, "lenta", "Cargas lentas", "El vídeo se detiene a esperar datos o el audio se corta: llega menos de lo que el vídeo necesita.", Origin.NETWORK,
        "Elegir una calidad menor u otro servidor; revisar el Wi-Fi (mejor cable)."),
    DROPPED(15, "saltos", "Saltos de imagen", "Se pierden fotogramas: el decodificador no llega a tiempo o la TV va justa de CPU.", Origin.DEVICE,
        "Cambiar de decodificador (hardware o software) o bajar la calidad."),
    LOW_MEMORY(16, "memoria", "Poca memoria libre", "La app se acerca al límite de memoria: el sistema puede cerrarla o ralentizarla.", Origin.DEVICE,
        "Cerrar otras apps de la TV y reiniciar Kaizen."),
    NO_NETWORK(17, "sin-red", "Sin red", "La TV no tiene conexión a Internet (Wi-Fi caído, router apagado, cable suelto): no es culpa de ningún servidor.", Origin.NETWORK,
        "Revisar el router y el Wi-Fi o el cable de la TV; en cuanto vuelva la red se recupera solo."),
    IMAGE(18, "imagen", "Carátula no cargada", "Una portada o un fotograma no se pudo descargar ni decodificar: la imagen está rota, no existe o su servidor no contesta.", Origin.SOURCE,
        "No afecta a ver el capítulo; se reintenta al volver a la pantalla. Si son muchas de la misma fuente, esa fuente tiene el CDN de imágenes caído."),
    CACHE(19, "cache", "Caché ilegible", "Lo guardado en el disco (respuestas de las fuentes o imágenes) está corrupto o no se puede leer ni escribir.", Origin.DEVICE,
        "Configuración › Borrar la caché: se vuelve a descargar todo."),
    STORAGE(20, "almacenamiento", "Almacenamiento lleno o sin acceso", "La TV no tiene espacio libre o la app no puede escribir en su carpeta.", Origin.DEVICE,
        "Liberar espacio en la TV (borrar apps o la caché) y reintentar."),
    DATABASE(21, "base-datos", "Base de datos dañada", "Falla la base de datos local (favoritos, historial, catálogo): puede estar corrupta o bloqueada.", Origin.DEVICE,
        "Reiniciar Kaizen; si persiste, restaurar la copia desde Configuración › Copia de seguridad."),
    INTERNAL(22, "interno", "Fallo interno de la app", "Un error de programación de Kaizen (un dato que faltaba, un índice fuera de rango…) que no viene de la red.", Origin.APP,
        "No lo causa tu red ni un servidor: guardar el debug.log (adb pull) para corregirlo."),
    LALIGA(23, "laliga", "Bloqueo de LaLiga", "Tu operador bloquea por IP las direcciones de Cloudflare mientras hay un partido de LaLiga, y la fuente está detrás de ellas.", Origin.NETWORK,
        "Se pasa solo al acabar el partido (suele ser un par de horas). Una VPN lo evita; cambiar el DNS no."),
    NO_INTERNET(24, "sin-internet", "Red sin salida a Internet", "La TV está conectada a una red (el móvil como repetidor sin datos, un router sin línea) pero por ella no sale nada: fallan a la vez varias webs distintas y Android no da la red por validada.", Origin.NETWORK,
        "Revisar los datos del móvil o la línea del router. Mientras tanto se usa lo guardado y no se abren pausas; al volver la salida se recupera solo."),
    OFFLINE(25, "modo-sin-conexion", "Modo sin conexión activado", "El interruptor «Modo sin conexión» está encendido: no se pide nada a las webs y se usa solo lo guardado. No es un fallo.", Origin.DEVICE,
        "Apagarlo en Configuración › Datos y caché › Modo sin conexión."),
    PAUSED(26, "en-pausa", "Fuente en pausa", "Una web falló varias veces seguidas y se deja de consultar un rato (2 min, 5 min, 10 min y luego 1 h) para no parecer un ataque ni arriesgar que bloqueen la IP.", Origin.SOURCE,
        "Esperar a que acabe la pausa o volver a abrir «Fuentes», que mide todas al entrar; si responde, vuelve a usarse."),
    CLOUDFLARE(27, "cloudflare", "Cloudflare no responde", "El bypass de Cloudflare no consigue la verificación o ni siquiera llega a Cloudflare, así que las webs que la piden no se abren.", Origin.SERVER,
        "Esperar a que acabe la pausa del bypass o lanzarlo a mano desde «Fuentes › Bypass Cloudflare»."),
    HOME_CHANNEL(28, "canal-inicio", "Miniatura del canal de inicio no disponible", "El launcher descarga por su cuenta las imágenes del canal «Capítulos recientes» de la pantalla de inicio y, sin red o sin la imagen guardada, pinta un «!».", Origin.DEVICE,
        "Con conexión se rellenan solas al renovar los recientes; las ya guardadas se sirven sin red."),
    DNS_FILTERED(29, "dns-filtrado", "Bloqueado por tu DNS", "El DNS de tu red (AdGuard, Pi-hole o el del operador) no resuelve ese nombre, o lo manda a una dirección vacía, y otro DNS sí lo conoce.", Origin.NETWORK,
        "Permitir el dominio en tu filtro DNS. No es un fallo del servidor y no suma a sus fallos."),
    DNS_UNKNOWN(30, "dns-sin-comprobar", "Nombre sin comprobar", "Tu DNS no resuelve el nombre y el DNS de relevo no contestó: no se sabe si lo filtra tu red o si el dominio ya no existe.", Origin.UNKNOWN,
        "Revisar que la red deje salir al DNS de relevo (puerto 853). No suma a los fallos del servidor."),
    OTHER(99, "otro", "Otro", "Un error que no encaja en los anteriores.", Origin.UNKNOWN,
        "Mirar el detalle técnico y el registro de depuración.");

    /** «E03»: el número como se enseña. */
    val tag: String get() = "E%02d".format(number)
}

/** Las causas que pueden salir de un intento de conexión con una fuente o un servidor (lo que cuentan las pestañas de Conexión); el resto son del reproductor y de la app. */
val CONNECTION_CAUSES: List<Cause> = listOf(
    Cause.DNS, Cause.TIMEOUT, Cause.CONNECTION, Cause.TLS, Cause.BLOCKED, Cause.NOT_FOUND, Cause.REJECTED,
    Cause.SERVER_ERROR, Cause.EXTRACTOR, Cause.NO_VIDEO, Cause.LALIGA, Cause.DNS_FILTERED, Cause.DNS_UNKNOWN, Cause.OTHER
)

/** Fallos de la red o el operador, o que no se sabe de quién son: se anotan como incidencia, pero no suman al porcentaje de fallos del servidor ni de la fuente. */
val OUTSIDE_CAUSES: Set<Cause> = setOf(Cause.LALIGA, Cause.DNS_FILTERED, Cause.DNS_UNKNOWN)
