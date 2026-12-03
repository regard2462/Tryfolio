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

// Laeuft etwa alle sechs Stunden bei bestehender Verbindung, auch bei geschlossener App.
// Ohne Personen mit Glocke endet sie sofort.
class CopyPruefung(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TryfolioApp ?: return Result.success()
        val state = app.container.state
        // Abbruch der Arbeit (Beenden durch das System) darf nicht verschluckt werden; jeder andere Fehler fuehrt zu einer
        // Wiederholung mit Wartezeit, hoechstens dreimal je Lauf, danach gilt der naechste Lauf in sechs Stunden.
        try {
            state.copyPruefen()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return if (runAttemptCount < MAX_VERSUCHE) Result.retry() else Result.success()
        }
        return if (state.copyFehler > 0 && runAttemptCount < MAX_VERSUCHE) Result.retry() else Result.success()
    }

    companion object {
        private const val MAX_VERSUCHE = 3

        fun planen(context: Context) {
            val auftrag = PeriodicWorkRequestBuilder<CopyPruefung>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("copy-pruefung", ExistingPeriodicWorkPolicy.KEEP, auftrag)
        }
    }
}
