package app.tryfolio.plattform

import app.tryfolio.engine.Stichpunkte
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

// System notifications on the desktop: on Windows as a message at the taskbar notification area, on Linux via
// notify-send (libnotify), on Mac via the notification centre (osascript), otherwise via the notification area if the UI has one. Only while the app is running.
// Same building blocks as on Android (channels, enabled) so that AppState stays unchanged.
class Notifier(private val onKlick: () -> Unit = {}) {

    companion object {
        const val CHANNEL_TRADES = "trades"
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_CASH = "cash"
        const val CHANNEL_UPDATES = "updates"
        const val CHANNEL_NEWS = "news"
        const val CHANNEL_RUECKBLICK = "rueckblick"
        const val CHANNEL_COPY = "copytrading"
        const val CHANNEL_WELT = "welt"
    }

    @Volatile var enabled: Boolean = true

    // Channels whose kind is turned off in the settings (0.68).
    @Volatile var gesperrt: Set<String> = emptySet()

    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
    private val mac = System.getProperty("os.name").orEmpty().startsWith("Mac")
    private var tray: TrayIcon? = null

    // Address of the last notification with a link; a click on the notification opens it in the browser.
    @Volatile private var link: String? = null

    // Page of the app for the last notification; a click opens it via beiZiel.
    @Volatile private var ziel: String? = null

    // Opens a page of the app; set by AppState.
    @Volatile var beiZiel: (String) -> Unit = {}

    fun refreshChannelNames() {}

    fun canNotify(): Boolean = true

    fun notify(channel: String, title: String, text: String, link: String? = null, ziel: String? = null, kurz: String? = null, alarm: app.tryfolio.engine.AlarmBezug? = null) {
        if (!enabled || channel in gesperrt) return
        this.link = link
        this.ziel = ziel
        // Bullet points with the bullet at the margin; system notifications have no hanging indent
        val anzeige = Stichpunkte.textForNotification(text)
        if (mac) {
            if (macNotificationCommand(title, anzeige)) return
        } else if (!windows && notifySend(title, anzeige)) return
        runCatching { trayIcon()?.displayMessage(title, anzeige, if (channel == CHANNEL_ALERTS) TrayIcon.MessageType.WARNING else TrayIcon.MessageType.INFO) }
    }

    // Mac: notification centre via AppleScript; a click on the notification does not bring the app to the front (no callback)
    private fun macNotificationCommand(title: String, text: String): Boolean = runCatching {
        ProcessBuilder(app.tryfolio.desktop.SystemBefehle.macNotificationCommand(title, text)).redirectErrorStream(true).start().waitFor() == 0
    }.getOrDefault(false)

    private fun notifySend(title: String, text: String): Boolean = runCatching {
        ProcessBuilder("notify-send", "--app-name=Tryfolio", title, text).redirectErrorStream(true).start().waitFor() == 0
    }.getOrDefault(false)

    @Synchronized
    private fun trayIcon(): TrayIcon? {
        tray?.let { return it }
        if (!SystemTray.isSupported()) return null
        val bild: BufferedImage = javaClass.classLoader.getResourceAsStream("tryfolio.png")?.use { ImageIO.read(it) } ?: return null
        val icon = TrayIcon(bild, "Tryfolio").apply {
            isImageAutoSize = true
            addActionListener {
                val l = link
                val z = ziel
                when {
                    l != null -> { link = null; Browser.openResource(l) }
                    z != null -> { ziel = null; beiZiel(z); onKlick() }
                    else -> onKlick()
                }
            }
        }
        SystemTray.getSystemTray().add(icon)
        tray = icon
        return icon
    }

    // Remove the icon again on exit.
    fun closeIt() {
        tray?.let { t -> runCatching { SystemTray.getSystemTray().remove(t) } }
        tray = null
    }
}
