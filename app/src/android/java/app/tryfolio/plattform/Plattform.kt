package app.tryfolio.plattform

import android.annotation.SuppressLint
import android.content.Context

// Was Android und Desktop unterschiedlich erledigen. Das Gegenstueck fuer Windows und Linux liegt in
// desktop/src/main/kotlin unter demselben Namen; beide muessen dieselben oeffentlichen Teile haben.
@SuppressLint("StaticFieldLeak") // nur der Anwendungskontext, der so lange lebt wie die App
object Plattform {
    private lateinit var app: Context

    // Anwendungskontext fuer andere Plattformteile (Tresor).
    internal val kontext: Context get() = app

    // Einmal beim Start (TryfolioApp).
    fun init(context: Context) {
        app = context.applicationContext
        // Netzrueckkehr melden, damit die Kurse nach einem Ausfall von selbst wiederkommen
        NetzBeobachter.starten(app)
    }

    // Seiten lassen sich in der App zeigen (Web-Ansicht); sonst nur im Browser.
    val webAnsicht: Boolean = true

    // Windows oder Linux (Maus und Tastatur statt Finger).
    val desktop: Boolean = false

    // Bewegungssensor fuer „Schütteln blendet Beträge aus“.
    val schuetteln: Boolean = true

    // Neue Fassungen kommen als Paket; die App fragt danach.
    val aktualisierbar: Boolean = true

    // Es gibt Mitteilungen (im Browser nicht).
    val mitteilungen: Boolean = true

    // Kurse kommen live aus dem Netz (im Browser aus einem mitgelieferten Stand).
    val kursabruf: Boolean = true

    // Datei der App; in genau passender Groesse gelesen: readBytes() hielte bei grossen Dateien (sec.json, 18 MB) Puffer und Kopie
    // gleichzeitig im Speicher.
    fun asset(name: String): ByteArray = app.assets.open(name).use { s ->
        val erwartet = s.available()
        if (erwartet <= 0) return@use s.readBytes()
        val b = ByteArray(erwartet)
        var o = 0
        while (o < erwartet) {
            val r = s.read(b, o, erwartet - o)
            if (r < 0) break
            o += r
        }
        // Meldet der Strom weniger, als er liefert, kommt der Rest dazu
        val rest = if (o == erwartet) s.readBytes() else ByteArray(0)
        if (o < erwartet) b.copyOf(o) else if (rest.isEmpty()) b else b + rest
    }

    // App-Einstellungen des Systems (dort liegen Akku-Optimierung und Hintergrundnutzung).
    fun appEinstellungenOeffnen() {
        runCatching {
            app.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + app.packageName))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private val logoPrefs by lazy { app.getSharedPreferences("logo_looks", Context.MODE_PRIVATE) }

    // Gemerkte Darstellung der Logos (Symbol -> „F|Farbe“ oder „M|Farbe“).
    fun logoLooksLaden(): Map<String, String> =
        logoPrefs.all.mapNotNull { (symbol, v) -> (v as? String)?.let { symbol to it } }.toMap()

    fun logoLookSpeichern(symbol: String, wert: String) {
        logoPrefs.edit().putString(symbol, wert).apply()
    }

    // [0.85] Falsch nur, wenn gerade eine Verbindung besteht, die Datenvolumen kostet (Mobilfunk oder getaktet). Ohne Verbindung,
    // ohne Auskunft des Systems oder ohne Kontext gilt wahr: es wird nichts geladen, also auch kein Volumen verbraucht.
    fun istWlan(): Boolean {
        if (!::app.isInitialized) return true
        return runCatching {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return true
            val netz = cm.activeNetwork ?: return true
            val caps = cm.getNetworkCapabilities(netz) ?: return true
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.getOrDefault(true)
    }
}
