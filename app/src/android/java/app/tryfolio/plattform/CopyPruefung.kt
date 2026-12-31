package app.tryfolio.plattform

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.tryfolio.TryfolioApp
import java.util.concurrent.TimeUnit

// Runs about every six hours when there is a connection, also with the app closed.
// Without persons with a bell it ends immediately.
class CopyPruefung(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TryfolioApp ?: return Result.success()
        val state = app.container.state
        // Cancellation of the work (termination by the system) must not be swallowed; every other error leads to a
        // retry with a waiting time, at most three times per run, after that the next run in six hours applies.
        try {
            state.checkCopyTrades()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return if (runAttemptCount < MAX_VERSUCHE) Result.retry() else Result.success()
        }
        return if (state.copyFehler > 0 && runAttemptCount < MAX_VERSUCHE) Result.retry() else Result.success()
    }

    companion object {
        private const val MAX_VERSUCHE = 3

        fun scheduleRun(context: Context) {
            val auftrag = PeriodicWorkRequestBuilder<CopyPruefung>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("copy-pruefung", ExistingPeriodicWorkPolicy.KEEP, auftrag)
        }
    }
}
