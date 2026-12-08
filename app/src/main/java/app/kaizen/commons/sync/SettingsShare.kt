package app.kaizen.commons.sync

import app.kaizen.commons.DebugLog
import app.kaizen.commons.KaizenSettings
import app.kaizen.commons.SettingsBackup
import app.kaizen.control.AdbSettings
import app.kaizen.commons.runCatchingCoop
import kotlin.time.Duration.Companion.minutes

/**
 * Los **ajustes** viajan por la misma carpeta que los estados, cada equipo en su fichero (`kaizen-preferencias-<id>.json`, nunca dos escriben el mismo) y gana el cambio más
 * reciente de todo el conjunto. Solo viajan los de comportamiento y la disposición ([SYNCED]): lo de cada pantalla (tamaños, memoria, búfer), las rutas y claves de red, la
 * copia y el registro se quedan en cada equipo. Un fichero ajeno solo puede tocar lo que esté en [SYNCED]: lo demás lo rechaza [SettingsBackup.apply].
 *
 * «Cuándo cambió» no se anota en cada ajuste: se compara el contenido de ahora con el de la última sincronización; si difiere, lo cambió el usuario ahora. Al aplicar lo de otro
 * equipo se guarda su contenido y su hora, para que no vuelva como cambio propio. Antes de aplicar se guarda una copia local de los ajustes ([SettingsBackup.export]).
 */
object SettingsShare {
    const val PREFIX = "kaizen-preferencias-"
    private val NAME = Regex("kaizen-preferencias-([0-9a-f]{8})[.]json")
    private const val MAX_BYTES = 256 * 1024

    /** Lo que se perdona de adelanto al reloj de otro equipo; una copia más adelantada se ignora (si no, ganaría siempre y revertiría los cambios de aquí). */
    internal val CLOCK_TOLERANCE = 5.minutes

    /** Los ajustes que viajan entre equipos (nombres de [AdbSettings]); la disposición (fuentes, menú, botones) va siempre con ellos. */
    val SYNCED = setOf(
        "saltar_opening", "aniskip", "velocidad", "salto_segundos", "salto_maximo_segundos", "reanudar_tras_segundos", "ocultar_controles_segundos",
        "siguiente_automatico", "reanudar_sin_preguntar", "servidor_preferido", "calidad_maxima", "reloj_24h"
    )

    /** Qué pasó. [applied] es el equipo cuyo fichero se aplicó aquí, o null. */
    class Report(val applied: String?, val seen: Int, val uploaded: Boolean) {
        override fun toString() = "Ajustes: " + (applied?.let { "aplicados los del equipo $it" } ?: "sin cambios de otros equipos") + "; ${seen} copia(s) de otros equipos leída(s)" + if (uploaded) "; copia propia subida" else ""
    }

    /** Una copia de otro equipo, ya leída. */
    class Remote(val device: String, val data: SettingsBackup.Data)

    /** El contenido que se compara (sin la hora): los ajustes y la disposición ordenados. */
    internal fun digest(data: SettingsBackup.Data): String = data.settings.toSortedMap().toString() + "|" + data.layout

    /**
     * La copia de otro equipo que hay que aplicar, o null: la más reciente, solo si es **posterior** al último cambio de aquí ([changedAt]) y su contenido difiere del de ahora ([currentDigest]).
     * Las que traen una hora más adelantada que [now] (más la tolerancia) vienen de un reloj mal puesto y no se tienen en cuenta.
     */
    internal fun pick(remotes: List<Remote>, changedAt: Long, currentDigest: String, now: Long): Remote? =
        remotes.filter { it.data.createdAt <= now + CLOCK_TOLERANCE.inWholeMilliseconds }.maxByOrNull { it.data.createdAt }?.takeIf { it.data.createdAt > changedAt && digest(it.data) != currentDigest }

    /** Cuándo cambió el contenido de aquí: [now] si difiere del de la última sincronización ([storedDigest]), la hora guardada si no. Sin sincronización previa, 0: un equipo nuevo adopta lo que haya. */
    internal fun localChangedAt(digest: String, storedDigest: String?, storedChangedAt: Long, now: Long): Long = when {
        storedDigest == null -> 0L
        storedDigest != digest -> now
        else -> storedChangedAt
    }

    /** Una copia solo gana si es posterior al último cambio de aquí y a la última copia ajena ya aplicada. */
    internal fun floor(changedAt: Long, seenAt: Long): Long = maxOf(changedAt, seenAt)

    private fun synced() = AdbSettings.all.filter { it.name in SYNCED }

    private fun snapshot(at: Long) = SettingsBackup.snapshot(synced(), SettingsBackup.currentLayout(), at)

    suspend fun run(store: RemoteStore, deviceId: String): Report {
        val now = System.currentTimeMillis()
        var current = snapshot(0L)
        var changedAt = localChangedAt(digest(current), KaizenSettings.settingsDigest, KaizenSettings.settingsChangedAt, now)
        val own = "$PREFIX$deviceId.json"
        val remotes = store.list().mapNotNull { n -> NAME.matchEntire(n.substringAfterLast('/'))?.groupValues?.get(1)?.takeIf { it != deviceId } }.distinct().mapNotNull { id ->
            val bytes = runCatching { store.read("$PREFIX$id.json") }.getOrNull()?.takeIf { it.size <= MAX_BYTES } ?: return@mapNotNull null
            SettingsBackup.decode(String(bytes, Charsets.UTF_8))?.let { Remote(id, it) }
        }
        remotes.filter { it.data.createdAt > now + CLOCK_TOLERANCE.inWholeMilliseconds }.forEach { DebugLog.error("Datos", "Ajustes del equipo ${it.device} ignorados: su hora está adelantada (reloj mal puesto)") }
        var chosen = pick(remotes, floor(changedAt, KaizenSettings.settingsSeenAt), digest(current), now)
        if (chosen != null) {
            // Sin copia previa no se aplica nada: es la garantía de poder volver atrás.
            val saved = runCatchingCoop { SettingsBackup.export() }.onFailure { DebugLog.error("Datos", "Ajustes: no se pudo guardar la copia previa; no se aplican los del equipo ${chosen?.device}: ${it.message}") }.isSuccess
            if (!saved) chosen = null
        }
        if (chosen != null) {
            val report = SettingsBackup.applyNow(chosen.data, synced())
            DebugLog.info("Datos", "Ajustes del equipo ${chosen.device} aplicados: $report")
            current = snapshot(0L)
            // La hora propia nunca queda en el futuro (el reloj del otro equipo puede ir adelantado hasta la tolerancia) y la de la copia se recuerda aparte para no reaplicarla.
            changedAt = minOf(chosen.data.createdAt, now)
            KaizenSettings.settingsSeenAt = maxOf(KaizenSettings.settingsSeenAt, chosen.data.createdAt)
        }
        KaizenSettings.settingsDigest = digest(current)
        KaizenSettings.settingsChangedAt = changedAt
        // Sin ningún cambio ni copia anterior (changedAt 0) no se sube nada: un equipo nuevo no debe presentar sus valores de fábrica como lo más reciente.
        val upload = changedAt > 0
        if (upload) store.write(own, SettingsBackup.encode(snapshot(changedAt)).toByteArray(Charsets.UTF_8))
        return Report(chosen?.device, remotes.size, upload)
    }
}
