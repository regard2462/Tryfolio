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

// With the app closed, checks about every 30 minutes for new headlines and for price alerts, as soon as the device is online.
// If these notifications are off, it fetches no feeds.
class NewsPruefung(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TryfolioApp ?: return Result.success()
        runCatching { app.container.state.newsMelden(laden = true) }
        // Important news on securities with a bell
        runCatching { app.container.state.newsWertMelden(laden = true) }
        // Trend history of Reddit
        runCatching { app.container.state.trendsMitschreiben() }
        // Daily review in the evening, also with the app closed
        runCatching { app.container.state.rueckblickPruefen() }
        // Price alerts (only if any are set)
        runCatching { app.container.state.alarmeImHintergrund() }
        return Result.success()
    }

    companion object {
        fun planen(context: Context) {
            val auftrag = PeriodicWorkRequestBuilder<NewsPruefung>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("news-pruefung", ExistingPeriodicWorkPolicy.KEEP, auftrag)
        }
    }
}
