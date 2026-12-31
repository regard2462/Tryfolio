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

// Own channels per kind of notification, so that they can be muted individually.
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
        // 0.88: alerts of securities with “time-critical” and alerts in the quiet period (silent)
        const val CHANNEL_ZEITKRITISCH = "alerts_zeitkritisch"
        const val CHANNEL_LEISE = "alerts_leise"
    }

    @Volatile var enabled: Boolean = true

    // Channels whose kind is turned off in the settings (0.68).
    @Volatile var gesperrt: Set<String> = emptySet()

    // On the desktop a click on a notification opens a page this way; on Android the notification carries the target itself.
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

    // Update the channel names on a language change.
    fun refreshChannelNames() = createChannels()

    fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    // canNotify checks the permission; lint does not recognize this because of the helper function. With link a tap opens
    // the address in the browser, with ziel this page of the app, otherwise the app.
    @SuppressLint("MissingPermission")
    fun notify(channel: String, title: String, text: String, link: String? = null, ziel: String? = null, kurz: String? = null, alarm: AlarmBezug? = null) {
        if (!enabled || channel in gesperrt || !canNotify()) return
        // Alerts: a security with “time-critical” uses its own channel, in the quiet period the alert arrives silently
        val jetztLokal = java.time.LocalTime.now()
        val kanal = when {
            channel != CHANNEL_ALERTS -> channel
            alarm?.zeitkritisch == true -> CHANNEL_ZEITKRITISCH
            AlarmHaken.einst.isInQuietHours(jetztLokal.hour * 60 + jetztLokal.minute) -> CHANNEL_LEISE
            else -> channel
        }
        // Links from feeds only as web address, no intent:, market: or other scheme
        val launch = link?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
            ?.let { Intent(Intent.ACTION_VIEW, android.net.Uri.parse(it)).addCategory(Intent.CATEGORY_BROWSABLE) }
            ?: ziel?.let { z ->
                Intent(context, MainActivity::class.java).putExtra(Widgets.ZIEL, z).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            ?: context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, MainActivity::class.java)
        // Own number per notification: with a shared one, FLAG_UPDATE_CURRENT replaced the target of older notifications
        val nummer = ids.updateAndGet { app.tryfolio.engine.Mitteilungsnummer.nextAfter(it, System.currentTimeMillis() / 1000L) }
        val pending = PendingIntent.getActivity(
            context, nummer, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Bullet points: dot at the margin, following lines with a hanging indent by the width of “• ”
        val anzeige = withIndent(Stichpunkte.textForNotification(text))
        val builder = NotificationCompat.Builder(context, kanal)
            .setSmallIcon(R.drawable.ic_stat_tryfolio)
            .setContentTitle(title)
            .setContentText(kurz?.let { Stichpunkte.textForNotification(it) } ?: anzeige)
            .setStyle(NotificationCompat.BigTextStyle().bigText(anzeige))
            .setAutoCancel(true)
            .setContentIntent(pending)
            // On the lock screen only the title: amounts and headlines only after unlocking
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, kanal).setSmallIcon(R.drawable.ic_stat_tryfolio).setContentTitle(title)
                    .setAutoCancel(true).setContentIntent(pending).build(),
            )
        // Actions (Android shows at most three)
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

    // Hanging indent per bullet paragraph; the width measures “•\u00A0” in the size of the notification text (14 sp).
    private fun withIndent(text: String): CharSequence {
        val bereiche = Stichpunkte.bulletRanges(text)
        if (bereiche.isEmpty()) return text
        val metrik = context.resources.displayMetrics
        val stift = android.text.TextPaint().apply {
            textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 14f, metrik)
        }
        val breite = kotlin.math.ceil(stift.measureText("•\u00A0")).toInt()
        val s = android.text.SpannableString(text)
        for (b in bereiche) {
            // Paragraph spans reach up to and including the line break or to the end of the text
            val ende = minOf(text.length, b.last + 2)
            s.setSpan(android.text.style.LeadingMarginSpan.Standard(0, breite), b.first, ende, android.text.Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        }
        return s
    }
}
