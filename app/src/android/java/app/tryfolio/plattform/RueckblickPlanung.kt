package app.tryfolio.plattform

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.tryfolio.TryfolioApp
import app.tryfolio.engine.Tagesrueckblick
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

// Creates the daily review at the chosen time even with the app closed and reports it; without network
// the job waits until the device is online. Missed ones are caught up by the check with the news (NewsPruefung).
class RueckblickPlanung(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TryfolioApp ?: return Result.success()
        runCatching { app.container.state.checkReview() }
        // Schedule the next execution; the running job does not cancel itself
        val s = runCatching { app.container.settings.flow.first() }.getOrNull()
        if (s != null && s.tagesrueckblick) enqueueReview(applicationContext, s.rueckblickMinute, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val NAME = "rueckblick-uhrzeit"

        // Schedule; aus means: delete the job. ersetzen only on a change, at startup a scheduled
        // (or currently running) job stays.
        fun scheduleRun(context: Context, an: Boolean, ab: Int, ersetzen: Boolean = true) {
            if (an) enqueueReview(context, ab, if (ersetzen) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)
            else WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }

        private fun enqueueReview(context: Context, ab: Int, policy: ExistingWorkPolicy) {
            val jetzt = System.currentTimeMillis()
            val auftrag = OneTimeWorkRequestBuilder<RueckblickPlanung>()
                .setInitialDelay(maxOf(0L, Tagesrueckblick.nextReviewRun(jetzt, ab) - jetzt), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, policy, auftrag)
        }
    }
}
