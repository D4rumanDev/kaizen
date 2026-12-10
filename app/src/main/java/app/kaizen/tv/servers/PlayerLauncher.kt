package app.kaizen.tv.servers

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import app.kaizen.App
import app.kaizen.commons.BypassUtil
import app.kaizen.commons.KaizenProxy
import app.kaizen.commons.KaizenSettings
import app.kaizen.pojos.av1.Record
import app.kaizen.tv.exoplayer.TVPlayer
import app.kaizen.videoservers.Option
import java.io.IOException

/** El servidor en uso: el texto elegido y, para las estadísticas, su nombre y la fuente que ofreció el enlace. */
internal data class UsedServer(val label: String, val name: String, val linkSource: String)

/** Construye el intent del reproductor (interno o externo, según Ajustes) para un capítulo. */
internal class PlayerLauncher(
    private val activity: ComponentActivity,
    private val title: String,
    private val chapter: String,
    private val record: Record
) {
    /** Lanza [IOException] si no se puede preparar el vídeo e [IllegalStateException] si no hay reproductor externo. */
    fun intent(option: Option, used: UsedServer?): Intent =
        if (KaizenSettings.useInternalPlayer) internal(option, used) else external(option, used)

    private fun Intent.withVideoExtras(uri: String, option: Option, used: UsedServer?): Intent = apply {
        setDataAndType(Uri.parse(uri), "video/*")
        putExtra("title", title)
        putExtra("chapter", chapter)
        putExtra("eid", record.eid)
        putExtra("server", used?.label)
        putExtra("anime_url", record.animeUrl())
        putExtra("number", record.number)
        putExtra("aid", record.aid)
        putExtra("slug", record.slug)
        putExtra("source", record.source)
        putExtra("server_name", used?.name)
        putExtra("link_source", used?.linkSource)
        putStringArrayListExtra("headers", ArrayList(option.headers?.createHeadersList() ?: emptyList()))
    }

    private fun internal(option: Option, used: UsedServer?): Intent =
        Intent(activity, TVPlayer::class.java).withVideoExtras(option.url ?: "", option, used)

    /**
     * Los reproductores externos no envían las cabeceras que exige el servidor: se les da una
     * URL del proxy local (KaizenProxy) que las añade, también a los segmentos HLS.
     */
    private fun external(option: Option, used: UsedServer?): Intent {
        val headers = option.headers?.createHeadersMap() ?: hashMapOf()
        if (headers.keys.none { it.equals("User-Agent", true) })
            headers["User-Agent"] = BypassUtil.userAgent
        val proxied = KaizenProxy.urlFor(option.url ?: throw IOException("Sin URL de vídeo"), headers)
        val intent = Intent(Intent.ACTION_VIEW).withVideoExtras(proxied, option, used).apply {
            // MX Player y compatibles leen las cabeceras como String[] alternado.
            putExtra("headers", (option.headers?.createHeadersList() ?: emptyList()).toTypedArray())
        }
        val resolveInfo = App.context.packageManager.queryIntentActivities(intent, 0)
        val excluded = resolveInfo.filter {
            it.activityInfo.packageName == activity.packageName ||
                it.activityInfo.packageName == "com.google.android.tv.frameworkpackagestubs"
        }.map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        if (resolveInfo.size - excluded.size <= 0) throw IllegalStateException("No player found")
        return Intent.createChooser(intent, "Selecciona un reproductor").apply {
            putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, excluded.toTypedArray())
        }
    }
}
