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
import app.tryfolio.kursLeisteHolen
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.util.concurrent.TimeUnit

// Kurse in der Mitteilungsleiste (0.88): eine laufende, stille Mitteilung mit bis zu drei Werten. Kein Vordergrunddienst:
// Bei offener App zieht TryfolioApp den Stand alle 30 Sekunden aus den beobachteten Kursen nach, sonst holt ein Auftrag von
// WorkManager ihn etwa alle 15 Minuten (kleinster Takt von WorkManager, nur mit Netz). Android 14 erlaubt dem Nutzer, eine laufende
// Mitteilung ohne Vordergrunddienst wegzuwischen; der naechste Stand zeigt sie wieder. Live-Updates (Android 16) sind
// Fortschrittsmitteilungen und gelten fuer eine Kursanzeige nicht.
object KursLeisteMitteilung {
    private const val KANAL = "kursleiste"
    private const val NUMMER = 88_001
    private const val NAME = "kursleiste-takt"

    @Volatile private var zuletzt: String? = null

    private fun darf(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun kanalAnlegen(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(KANAL, Funktionen0812Texte.t("kurs.kanal"), NotificationManager.IMPORTANCE_LOW))
    }

    @SuppressLint("MissingPermission") // darf() prueft die Berechtigung
    fun zeigen(context: Context, werte: List<KursLeiste.Zeile>, einst: AlarmEinstellung = AlarmHaken.einst) {
        if (werte.isEmpty() || !darf(context)) return
        // Auto-Start und Auto-Stopp: ausserhalb des gewaehlten Handelsfensters verschwindet die Mitteilung
        val jetzt = Instant.now()
        if (!UsSitzung.sichtbar(jetzt, einst.kursStart, einst.kursStopp, einst.kursErweitert)) { entfernen(context); return }
        val zeilen = KursLeiste.zeilen(werte)
        // Titel: Sitzung der US-Boerse und Countdown bis Eroeffnung oder Schluss
        val lage = UsSitzung.lage(jetzt)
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
            lage.schluss != null -> AlarmRadar0812Texte.t("sitz.schliesst", UsSitzung.dauerText(UsSitzung.minuten(jetzt, lage.schluss)))
            lage.eroeffnung != null -> AlarmRadar0812Texte.t("sitz.oeffnet", UsSitzung.dauerText(UsSitzung.minuten(jetzt, lage.eroeffnung)))
            else -> ""
        }
        // Titel: der Countdown; die Sitzung steht daneben in der Kopfzeile der Mitteilung
        val titel = rest.ifEmpty { sitzung }
        val text = zeilen.joinToString("\n")
        if (text + titel + sitzung == zuletzt) return
        kanalAnlegen(context)
        val offnen = PendingIntent.getActivity(
            context, NUMMER, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, KANAL)
            .setSmallIcon(R.drawable.ic_stat_tryfolio)
            .setContentTitle(titel)
            .setSubText(if (rest.isEmpty()) null else sitzung)
            .setContentText(KursLeiste.kurz(werte))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setCategory(Notification.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(offnen)
            // Auf dem Sperrbildschirm nur der Titel, wie bei den anderen Mitteilungen
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, KANAL).setSmallIcon(R.drawable.ic_stat_tryfolio).setContentTitle(titel).build())
            .build()
        if (runCatching { NotificationManagerCompat.from(context).notify(NUMMER, n) }.isSuccess) zuletzt = text + titel + sitzung
    }

    fun entfernen(context: Context) {
        zuletzt = null
        runCatching { NotificationManagerCompat.from(context).cancel(NUMMER) }
    }

    // Takt einrichten oder aufheben; aus entfernt auch die Mitteilung
    fun planen(context: Context, an: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (an) {
            wm.enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<KursLeisteArbeit>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
            )
        } else {
            wm.cancelUniqueWork(NAME)
            entfernen(context)
        }
    }
}

class KursLeisteArbeit(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? TryfolioApp ?: return Result.success()
        val s = runCatching { app.container.settings.flow.first() }.getOrNull() ?: return Result.success()
        if (!s.kursLeisteAn) { KursLeisteMitteilung.entfernen(applicationContext); return Result.success() }
        val werte = runCatching { app.container.state.kursLeisteHolen(s) }.getOrDefault(emptyList())
        KursLeisteMitteilung.zeigen(applicationContext, werte, AlarmEinstellung.lesen(s.alarmEinst))
        return Result.success()
    }
}
