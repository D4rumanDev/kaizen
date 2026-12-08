package app.kaizen.tv.exoplayer

import app.kaizen.tv.ui.theme.*

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.kaizen.tv.TVBaseActivity
import app.kaizen.tv.TVServersFactory

/** Reproductor: la pantalla es [PlayerScreen] (Compose) y lo que hace, [PlaybackController]. */
class TVPlayer : TVBaseActivity(), TVServersFactory.ServersInterface {
    // Kaizen: capítulo anterior/siguiente pedido desde el propio reproductor.
    private lateinit var playback: PlaybackController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Pantalla completa de verdad (tablet): sin barras de estado ni de navegación; se ven con un gesto desde el borde.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        playback = PlaybackController(this)
        setContent { KaizenTheme { PlayerScreen(playback) } }
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    // Tras un diálogo del sistema o volver de otra app las barras pueden quedar a la vista: se ocultan de nuevo al recuperar el foco.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    // Con el vídeo sonando no se oscurece la pantalla; en pausa, sí (tras el tiempo de Ajustes).
    override fun isScreenBusy(): Boolean = ::playback.isInitialized && playback.isPlaying

    override fun onStart() {
        super.onStart()
        app.kaizen.source.AnilistSyncRunner.playerStarted()
        playback.onStart()
    }

    override fun onPause() {
        playback.onPause()
        super.onPause()
    }

    override fun onStop() {
        playback.onStop()
        app.kaizen.source.AnilistSyncRunner.playerStopped()
        super.onStop()
    }

    /** El capítulo nuevo se abre en otro reproductor: este se cierra. */
    override fun onFinish(started: Boolean, success: Boolean) {
        if (success) runOnUiThread { finish() }
    }
}
