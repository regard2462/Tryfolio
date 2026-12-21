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
import app.tryfolio.finderInBackground
import java.util.concurrent.TimeUnit

// With the app closed, reloads the last chosen market of the stock finder about every twelve hours, above
// all the annual financial statements. Without a chosen market it ends immediately.
class FinderVorladen(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TryfolioApp ?: return Result.success()
        runCatching { app.container.state.finderInBackground() }
        return Result.success()
    }

    companion object {
        fun scheduleRun(context: Context) {
            val auftrag = PeriodicWorkRequestBuilder<FinderVorladen>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("finder-vorladen", ExistingPeriodicWorkPolicy.KEEP, auftrag)
        }
    }
}
