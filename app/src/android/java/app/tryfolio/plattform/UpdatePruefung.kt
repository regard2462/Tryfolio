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

// New version of the app also with the app closed: Android runs the check about once a day,
// as soon as the device is online. Whether it is due is decided by app.tryfolio.AppState.checkForUpdate.
class UpdatePruefung(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TryfolioApp ?: return Result.success()
        runCatching { app.container.state.checkForUpdate() }
        return Result.success()
    }

    companion object {
        fun scheduleRun(context: Context) {
            val auftrag = PeriodicWorkRequestBuilder<UpdatePruefung>(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(2, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("update-pruefung", ExistingPeriodicWorkPolicy.KEEP, auftrag)
        }
    }
}
