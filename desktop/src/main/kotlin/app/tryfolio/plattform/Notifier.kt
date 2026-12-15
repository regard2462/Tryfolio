package app.tryfolio.plattform

import app.tryfolio.engine.Stichpunkte
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

// Systemmitteilungen auf dem Desktop: unter Windows als Meldung am Infobereich der Taskleiste, unter Linux ueber
// notify-send (libnotify), am Mac ueber die Mitteilungszentrale (osascript), sonst ueber den Infobereich, wenn die Oberflaeche einen hat. Nur solange die App laeuft.
// Gleiche Bausteine wie auf Android (Kanaele, enabled), damit AppState unveraendert bleibt.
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

    // Kanaele, deren Art in den Einstellungen ausgeschaltet ist (0.68).
    @Volatile var gesperrt: Set<String> = emptySet()

    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
    private val mac = System.getProperty("os.name").orEmpty().startsWith("Mac")
    private var tray: TrayIcon? = null

    // Adresse der letzten Meldung mit Link; ein Klick auf die Meldung oeffnet sie im Browser.
    @Volatile private var link: String? = null

    // Seite der App zur letzten Meldung; ein Klick oeffnet sie ueber beiZiel.
    @Volatile private var ziel: String? = null

    // Oeffnet eine Seite der App; setzt AppState.
    @Volatile var beiZiel: (String) -> Unit = {}

    fun refreshChannelNames() {}

    fun canNotify(): Boolean = true

    fun notify(channel: String, title: String, text: String, link: String? = null, ziel: String? = null, kurz: String? = null, alarm: app.tryfolio.engine.AlarmBezug? = null) {
        if (!enabled || channel in gesperrt) return
        this.link = link
        this.ziel = ziel
        // Stichpunkte mit dem Punkt am Rand; Systemmeldungen kennen keinen haengenden Einzug
        val anzeige = Stichpunkte.fuerMitteilung(text)
        if (mac) {
            if (macMitteilung(title, anzeige)) return
        } else if (!windows && notifySend(title, anzeige)) return
        runCatching { trayIcon()?.displayMessage(title, anzeige, if (channel == CHANNEL_ALERTS) TrayIcon.MessageType.WARNING else TrayIcon.MessageType.INFO) }
    }

    // Mac: Mitteilungszentrale ueber AppleScript; ein Klick auf die Meldung holt die App nicht nach vorn (kein Rueckruf)
    private fun macMitteilung(title: String, text: String): Boolean = runCatching {
        ProcessBuilder(app.tryfolio.desktop.SystemBefehle.macMitteilung(title, text)).redirectErrorStream(true).start().waitFor() == 0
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
                    l != null -> { link = null; Browser.oeffnen(l) }
                    z != null -> { ziel = null; beiZiel(z); onKlick() }
                    else -> onKlick()
                }
            }
        }
        SystemTray.getSystemTray().add(icon)
        tray = icon
        return icon
    }

    // Beim Beenden das Symbol wieder entfernen.
    fun schliessen() {
        tray?.let { t -> runCatching { SystemTray.getSystemTray().remove(t) } }
        tray = null
    }
}
