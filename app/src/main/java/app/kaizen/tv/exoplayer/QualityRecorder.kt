package app.kaizen.tv.exoplayer

import android.os.SystemClock
import androidx.media3.exoplayer.analytics.AnalyticsListener
import app.kaizen.domain.QualityStats
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val MIN_PLAYED = 1.minutes
private const val STALL_COUNT = 2
private val STALL_WAIT = 10.seconds

/** ¿Tuvo cortes? null si la reproducción no cuenta (sin imagen o menos de un minuto reproduciendo). */
internal fun stalledIfCounts(session: PlaybackSession, playedMs: Long, now: Long): Boolean? {
    if (session.startupMs < 0 || playedMs < MIN_PLAYED.inWholeMilliseconds) return null
    return session.rebuffers >= STALL_COUNT || session.rebufferMsAt(now) >= STALL_WAIT.inWholeMilliseconds
}

/** Tiempo reproduciendo de verdad (no la posición del vídeo: reanudar en el minuto 20 o saltar no suman). */
internal class PlayTime {
    private var total = 0L
    private var since = -1L

    fun changed(playing: Boolean, at: Long) {
        if (since >= 0) total += at - since
        since = if (playing) at else -1L
    }

    /** Lo acumulado hasta [at]; lo reinicia. */
    fun take(at: Long): Long {
        changed(playing = false, at = at)
        return total.also { total = 0 }
    }
}

/** Anota en [QualityStats] la calidad que dio la fuente y el servidor de cada reproducción, al cerrarla. */
class QualityRecorder : AnalyticsListener {
    private val time = PlayTime()
    private var bandwidthBps = 0L

    override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) =
        time.changed(isPlaying, SystemClock.elapsedRealtime())

    override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
        bandwidthBps = bitrateEstimate
    }

    /** [session] es la de antes de cerrarla; [height], el alto del vídeo que se estaba viendo (0 si no se sabe). */
    fun close(video: Video?, session: PlaybackSession, height: Int) {
        val now = SystemClock.elapsedRealtime()
        val played = time.take(now)
        val kbps = bandwidthBps / 1000
        bandwidthBps = 0
        val stalled = stalledIfCounts(session, played, now) ?: return
        video ?: return
        QualityStats.record(video.linkSource, video.serverName, height, kbps, stalled)
    }
}
