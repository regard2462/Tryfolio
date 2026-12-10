package app.tryfolio.plattform

import android.Manifest
import android.annotation.SuppressLint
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
import app.tryfolio.MainActivity
import app.tryfolio.R
import app.tryfolio.engine.AlarmAktionen
import app.tryfolio.engine.AlarmBezug
import app.tryfolio.engine.AlarmHaken
import app.tryfolio.engine.Stichpunkte
import app.tryfolio.i18n.AlarmRadar0812Texte
import app.tryfolio.i18n.S
import java.util.concurrent.atomic.AtomicInteger

// Eigene Kanaele je Art der Mitteilung, damit sie sich einzeln stummschalten lassen.
class Notifier(private val context: Context) {

    companion object {
        const val CHANNEL_TRADES = "trades"
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_CASH = "cash"
        const val CHANNEL_UPDATES = "updates"
        const val CHANNEL_NEWS = "news"
        const val CHANNEL_RUECKBLICK = "rueckblick"
        const val CHANNEL_COPY = "copytrading"
        const val CHANNEL_WELT = "welt"
        // 0.88: Alarme von Werten mit „zeitkritisch“ und Alarme in der Ruhezeit (leise)
        const val CHANNEL_ZEITKRITISCH = "alerts_zeitkritisch"
        const val CHANNEL_LEISE = "alerts_leise"
    }

    @Volatile var enabled: Boolean = true

    // Kanaele, deren Art in den Einstellungen ausgeschaltet ist (0.68).
    @Volatile var gesperrt: Set<String> = emptySet()

    // Auf dem Desktop oeffnet ein Klick auf eine Meldung damit eine Seite; auf Android traegt die Mitteilung das Ziel selbst.
    @Volatile var beiZiel: (String) -> Unit = {}

    private val ids = AtomicInteger(0)

    init { createChannels() }

    private fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL_TRADES, S.channelTrades, NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ALERTS, S.priceAlerts, NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_CASH, S.channelCash, NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_UPDATES, S.channelUpdates, NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_NEWS, S.news, NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_RUECKBLICK, S.rbTitel, NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_COPY, S.copyTitle, NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_WELT, S.mtWelt, NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ZEITKRITISCH, AlarmRadar0812Texte.t("kanal.zeitkritisch"), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_LEISE, AlarmRadar0812Texte.t("kanal.leise"), NotificationManager.IMPORTANCE_LOW))
    }

    // Beim Sprachwechsel die Kanalnamen nachziehen.
    fun refreshChannelNames() = createChannels()

    fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    // canNotify prueft die Berechtigung; Lint erkennt das durch die Hilfsfunktion nicht. Mit link oeffnet ein Tipp
    // die Adresse im Browser, mit ziel diese Seite der App, sonst die App.
    @SuppressLint("MissingPermission")
    fun notify(channel: String, title: String, text: String, link: String? = null, ziel: String? = null, kurz: String? = null, alarm: AlarmBezug? = null) {
        if (!enabled || channel in gesperrt || !canNotify()) return
        // Alarme: ein Wert mit „zeitkritisch“ nutzt seinen eigenen Kanal, in der Ruhezeit laeuft der Alarm leise ein
        val jetztLokal = java.time.LocalTime.now()
        val kanal = when {
            channel != CHANNEL_ALERTS -> channel
            alarm?.zeitkritisch == true -> CHANNEL_ZEITKRITISCH
            AlarmHaken.einst.inRuhe(jetztLokal.hour * 60 + jetztLokal.minute) -> CHANNEL_LEISE
            else -> channel
        }
        // Links aus Feeds nur als Webadresse, kein intent:, market: oder anderes Schema
        val launch = link?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
            ?.let { Intent(Intent.ACTION_VIEW, android.net.Uri.parse(it)).addCategory(Intent.CATEGORY_BROWSABLE) }
            ?: ziel?.let { z ->
                Intent(context, MainActivity::class.java).putExtra(Widgets.ZIEL, z).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            ?: context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, MainActivity::class.java)
        // Eigene Nummer je Mitteilung: mit einer gemeinsamen ersetzte FLAG_UPDATE_CURRENT das Ziel aelterer Mitteilungen
        val nummer = ids.updateAndGet { app.tryfolio.engine.Mitteilungsnummer.naechste(it, System.currentTimeMillis() / 1000L) }
        val pending = PendingIntent.getActivity(
            context, nummer, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Stichpunkte: Punkt am Rand, Folgezeilen haengend eingerueckt um die Breite von „• “
        val anzeige = mitEinzug(Stichpunkte.fuerMitteilung(text))
        val builder = NotificationCompat.Builder(context, kanal)
            .setSmallIcon(R.drawable.ic_stat_tryfolio)
            .setContentTitle(title)
            .setContentText(kurz?.let { Stichpunkte.fuerMitteilung(it) } ?: anzeige)
            .setStyle(NotificationCompat.BigTextStyle().bigText(anzeige))
            .setAutoCancel(true)
            .setContentIntent(pending)
            // Auf dem Sperrbildschirm nur der Titel: Betraege und Schlagzeilen erst nach dem Entsperren
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, kanal).setSmallIcon(R.drawable.ic_stat_tryfolio).setContentTitle(title)
                    .setAutoCancel(true).setContentIntent(pending).build(),
            )
        // Aktionen (Android zeigt hoechstens drei)
        alarm?.aktionen?.take(3)?.forEachIndexed { i, a ->
            val beschriftung = AlarmRadar0812Texte.t(
                when (a) {
                    AlarmAktionen.Aktion.ZURUECK -> "akt.zurueck"
                    AlarmAktionen.Aktion.STUMM -> "akt.stumm"
                    AlarmAktionen.Aktion.SCHARF -> "akt.scharf"
                    AlarmAktionen.Aktion.PAUSE -> "akt.pause"
                },
            )
            val aktion = PendingIntent.getBroadcast(
                context, nummer * 10 + i, AlarmAktion.intent(context, a, alarm, nummer), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, beschriftung, aktion)
        }
        val n = builder.build()
        runCatching { NotificationManagerCompat.from(context).notify(nummer, n) }
    }

    // Haengender Einzug je Stichpunkt-Absatz; die Breite misst „•\u00A0“ in der Groesse des Mitteilungstexts (14 sp).
    private fun mitEinzug(text: String): CharSequence {
        val bereiche = Stichpunkte.punktAbsaetze(text)
        if (bereiche.isEmpty()) return text
        val metrik = context.resources.displayMetrics
        val stift = android.text.TextPaint().apply {
            textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 14f, metrik)
        }
        val breite = kotlin.math.ceil(stift.measureText("•\u00A0")).toInt()
        val s = android.text.SpannableString(text)
        for (b in bereiche) {
            // Absatz-Spans reichen bis einschliesslich Zeilenumbruch oder bis zum Textende
            val ende = minOf(text.length, b.last + 2)
            s.setSpan(android.text.style.LeadingMarginSpan.Standard(0, breite), b.first, ende, android.text.Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        }
        return s
    }
}
