package app.tryfolio.plattform

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.tryfolio.MainActivity
import app.tryfolio.R
import app.tryfolio.TryfolioApp
import app.tryfolio.engine.AlarmEinstellung
import app.tryfolio.engine.AlarmHaken
import app.tryfolio.engine.KursLeiste
import app.tryfolio.engine.UsSitzung
import app.tryfolio.i18n.AlarmRadar0812Texte
import app.tryfolio.i18n.Funktionen0812Texte
import app.tryfolio.fetchTickerRows
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.util.concurrent.TimeUnit

// Prices in the notification bar (0.88): one ongoing, silent notification with up to three securities. No foreground service:
// with the app open, TryfolioApp updates the state every 30 seconds from the observed prices, otherwise a WorkManager
// job fetches it about every 15 minutes (smallest interval of WorkManager, only with network). Android 14 lets the user swipe away an ongoing
// notification without a foreground service; the next state shows it again. Live updates (Android 16) are
// progress notifications and do not apply to a price display.
object KursLeisteMitteilung {
    private const val KANAL = "kursleiste"
    private const val NUMMER = 88_001
    private const val NAME = "kursleiste-takt"

    @Volatile private var zuletzt: String? = null

    private fun mayPostNotifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun createTickerChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(KANAL, Funktionen0812Texte.t("kurs.kanal"), NotificationManager.IMPORTANCE_LOW))
    }

    @SuppressLint("MissingPermission") // darf() checks the permission
    fun showIt(context: Context, werte: List<KursLeiste.Zeile>, einst: AlarmEinstellung = AlarmHaken.einst) {
        if (werte.isEmpty() || !mayPostNotifications(context)) return
        // Auto start and auto stop: outside the chosen trading window the notification disappears
        val jetzt = Instant.now()
        if (!UsSitzung.isShown(jetzt, einst.kursStart, einst.kursStopp, einst.kursErweitert)) { removeEntry(context); return }
        val zeilen = KursLeiste.linesFor(werte)
        // Title: session of the US exchange and countdown to open or close
        val lage = UsSitzung.situationOf(jetzt)
        val sitzung = AlarmRadar0812Texte.t(
            when (lage.art) {
                UsSitzung.Art.VORBOERSE -> "sitz.vor"
                UsSitzung.Art.REGULAER -> "sitz.regulaer"
                UsSitzung.Art.NACHBOERSE -> "sitz.nach"
                UsSitzung.Art.OVERNIGHT -> "sitz.nacht"
                UsSitzung.Art.GESCHLOSSEN -> "sitz.zu"
            },
        )
        val rest = when {
            lage.schluss != null -> AlarmRadar0812Texte.t("sitz.schliesst", UsSitzung.durationText(UsSitzung.minutesBetween(jetzt, lage.schluss)))
            lage.eroeffnung != null -> AlarmRadar0812Texte.t("sitz.oeffnet", UsSitzung.durationText(UsSitzung.minutesBetween(jetzt, lage.eroeffnung)))
            else -> ""
        }
        // Title: the countdown; the session is next to it in the header of the notification
        val titel = rest.ifEmpty { sitzung }
        val text = zeilen.joinToString("\n")
        if (text + titel + sitzung == zuletzt) return
        createTickerChannel(context)
        val offnen = PendingIntent.getActivity(
            context, NUMMER, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, KANAL)
            .setSmallIcon(R.drawable.ic_stat_tryfolio)
            .setContentTitle(titel)
            .setSubText(if (rest.isEmpty()) null else sitzung)
            .setContentText(KursLeiste.shortForm(werte))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setCategory(Notification.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(offnen)
            // On the lock screen only the title, as with the other notifications
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, KANAL).setSmallIcon(R.drawable.ic_stat_tryfolio).setContentTitle(titel).build())
            .build()
        if (runCatching { NotificationManagerCompat.from(context).notify(NUMMER, n) }.isSuccess) zuletzt = text + titel + sitzung
    }

    fun removeEntry(context: Context) {
        zuletzt = null
        runCatching { NotificationManagerCompat.from(context).cancel(NUMMER) }
    }

    // Set up or cancel the schedule; aus also removes the notification
    fun scheduleRun(context: Context, an: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (an) {
            wm.enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<KursLeisteArbeit>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
            )
        } else {
            wm.cancelUniqueWork(NAME)
            removeEntry(context)
        }
    }
}

class KursLeisteArbeit(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? TryfolioApp ?: return Result.success()
        val s = runCatching { app.container.settings.flow.first() }.getOrNull() ?: return Result.success()
        if (!s.kursLeisteAn) { KursLeisteMitteilung.removeEntry(applicationContext); return Result.success() }
        val werte = runCatching { app.container.state.fetchTickerRows(s) }.getOrDefault(emptyList())
        KursLeisteMitteilung.showIt(applicationContext, werte, AlarmEinstellung.readFrom(s.alarmEinst))
        return Result.success()
    }
}
