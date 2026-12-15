package app.kaizen.commons

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Process
import kotlinx.coroutines.cancelChildren
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * **Todo lo que pasa al salir de la app (Atrás dos veces) está aquí.** Corta el trabajo en segundo plano (catálogo, notas, recientes), el proxy y las conexiones abiertas, cierra las
 * pantallas y **mata el proceso**, para que no quede nada en marcha ni en memoria. Antes se dejaba vivo y lo que colgaba de [AppScope] se quedaba cancelado para siempre al volver a
 * abrir (el icono de «visto» dejaba de actualizarse).
 *
 * Antes de matar se termina lo que está a medias, siempre con un tope de espera (si el disco no contesta, se sale igual): el progreso pendiente de escribir ([KaizenProgress.writes]) y
 * la destrucción de la pantalla que pidió la salida, porque Android termina los `apply()` de las preferencias al pararla (`QueuedWork.waitToFinish`) y matar antes los perdería.
 * Una escritura de Room confirmada está en el disco y una sin confirmar no existe (SQLite no deja medias); un trabajo de WorkManager a medias (la copia diaria) se repite solo.
 */
object AppExit {
    private val DISK_WAIT = 2.seconds
    private val SCREEN_WAIT = 2.5.seconds

    @Volatile
    private var exiting = false

    fun exit(activity: Activity) {
        if (exiting) return
        exiting = true
        val screenGone = awaitDestroyed(activity)
        stopWork(activity)
        activity.finishAffinity()
        // Esperar al disco y a la pantalla bloquearía el hilo principal: va aparte, y al final se mata el proceso.
        Thread({
            runCatching { drained(KaizenProgress.writes, DISK_WAIT) }
            runCatching { screenGone.await(SCREEN_WAIT) }
            Process.killProcess(Process.myPid())
        }, "kaizen-exit").start()
    }

    /** Corta lo que sigue en marcha: aviso de salida, tareas de fondo, proxy (y su servicio) y conexiones. */
    private fun stopWork(activity: Activity) {
        // Antes de cancelar las tareas: el temporizador del aviso «Pulsa Atrás otra vez» es una de ellas y, perdido, el aviso reaparecía al reabrir la app.
        app.kaizen.tv.ui.KaizenToast.clear()
        AppScope.coroutineContext.cancelChildren()
        KaizenProxy.stop()
        activity.stopService(Intent(activity, KaizenProxyService::class.java))
        AppHttpClient.shutdown()
    }

    /** Un cerrojo que se abre cuando [activity] se destruye (o enseguida si ya no hay quien lo avise). */
    private fun awaitDestroyed(activity: Activity): CountDownLatch {
        val latch = CountDownLatch(1)
        activity.application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityDestroyed(destroyed: Activity) { if (destroyed === activity) latch.countDown() }
            override fun onActivityCreated(a: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(a: Activity) = Unit
            override fun onActivityResumed(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, state: Bundle) = Unit
        })
        return latch
    }
}

/** Espera a que [executor] termine lo que ya tiene encolado, hasta [timeout]; false si no llegó a tiempo o ya estaba parado. */
internal fun drained(executor: ExecutorService, timeout: Duration): Boolean = try {
    executor.submit {}.get(timeout)
    true
} catch (_: Exception) {
    false
}
