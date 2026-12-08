package app.kaizen.jobscheduler

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.kaizen.commons.DebugLog
import app.kaizen.commons.KaizenSettings
import app.kaizen.commons.logError
import app.kaizen.commons.sync.SyncManager
import app.kaizen.commons.sync.SyncRetry
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.toJavaDuration

/**
 * Reintento diferido de la sincronización de estados tras un fallo de conexión (ver [SyncRetry]). Cada fallo de red programa el siguiente reintento; con éxito, o
 * cuando ya no quedan, termina. Solo hay uno pendiente a la vez (cada uno se programa al fallar el anterior), y una sincronización que salga bien por otro camino lo cancela.
 */
class SyncRetryWork(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val index = inputData.getInt(INDEX, 0)
        if (!(KaizenSettings.syncAuto && SyncManager.configured)) return Result.success()
        try {
            SyncManager.now()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError(e)
            if (SyncRetry.isTransient(e)) schedule(index + 1)
        }
        return Result.success()
    }

    companion object {
        // Un nombre por reintento: un trabajo que se reprograma a sí mismo con el suyo se cancelaría a sí mismo (REPLACE sobre el que está corriendo).
        private fun name(index: Int) = "kaizen-sync-retry-$index"
        private const val INDEX = "index"

        /** Programa el reintento diferido número [index] (ver [SyncRetry.laterDelay]); si ya no quedan, no hace nada. */
        fun schedule(index: Int) {
            val delay = SyncRetry.laterDelay(index) ?: return DebugLog.info("Datos", "Sincronización: sin más reintentos; se espera a la siguiente normal")
            val request = OneTimeWorkRequestBuilder<SyncRetryWork>().setInitialDelay(delay.toJavaDuration()).setInputData(workDataOf(INDEX to index)).build()
            WorkManager.getInstance(app.kaizen.App.context).enqueueUniqueWork(name(index), ExistingWorkPolicy.REPLACE, request)
        }

        /** Una sincronización salió bien: ya no hace falta el reintento pendiente. */
        fun cancel() {
            val manager = WorkManager.getInstance(app.kaizen.App.context)
            SyncRetry.LATER.indices.forEach { manager.cancelUniqueWork(name(it)) }
        }

        /**
         * La sincronización automática (al abrir la app y la diaria): con un fallo de conexión se reintenta a los 15 s y, si sigue, queda programado el reintento diferido.
         * Relanza el último fallo para que quien llama lo registre.
         */
        suspend fun syncWithRetry() {
            SyncRetry.run(
                attempt = { SyncManager.now().also { cancel() } },
                wait = { delay(it) },
                scheduleLater = ::schedule,
                onRetry = { DebugLog.info("Datos", "Sincronización: $it") }
            )
        }
    }
}
