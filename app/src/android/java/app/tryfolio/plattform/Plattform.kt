package app.tryfolio.plattform

import android.annotation.SuppressLint
import android.content.Context

// What Android and desktop handle differently. The counterpart for Windows and Linux is in
// desktop/src/main/kotlin under the same name; both must have the same public parts.
@SuppressLint("StaticFieldLeak") // only the application context, which lives as long as the app
object Plattform {
    private lateinit var app: Context

    // Application context for other platform parts (Tresor).
    internal val kontext: Context get() = app

    // Once at startup (TryfolioApp).
    fun init(context: Context) {
        app = context.applicationContext
        // Report network return, so that the prices come back by themselves after an outage
        NetzBeobachter.starten(app)
    }

    // Pages can be shown in the app (web view); otherwise only in the browser.
    val webAnsicht: Boolean = true

    // Windows or Linux (mouse and keyboard instead of fingers).
    val desktop: Boolean = false

    // Motion sensor for “shake to hide amounts”.
    val schuetteln: Boolean = true

    // New versions come as a package; the app asks for them.
    val aktualisierbar: Boolean = true

    // There are notifications (not in the browser).
    val mitteilungen: Boolean = true

    // Prices come live from the network (in the browser from a bundled snapshot).
    val kursabruf: Boolean = true

    // File of the app; read in exactly matching size: readBytes() would hold buffer and copy in memory at the same time for large files
    // (sec.json, 18 MB).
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
        // If the stream reports less than it delivers, the rest is added
        val rest = if (o == erwartet) s.readBytes() else ByteArray(0)
        if (o < erwartet) b.copyOf(o) else if (rest.isEmpty()) b else b + rest
    }

    // App settings of the system (battery optimization and background usage are there).
    fun appEinstellungenOeffnen() {
        runCatching {
            app.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + app.packageName))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private val logoPrefs by lazy { app.getSharedPreferences("logo_looks", Context.MODE_PRIVATE) }

    // Remembered display of the logos (symbol -> „F|Farbe“ or „M|Farbe“).
    fun logoLooksLaden(): Map<String, String> =
        logoPrefs.all.mapNotNull { (symbol, v) -> (v as? String)?.let { symbol to it } }.toMap()

    fun logoLookSpeichern(symbol: String, wert: String) {
        logoPrefs.edit().putString(symbol, wert).apply()
    }

    // [0.85] False only when there is currently a connection that costs data volume (mobile or metered). Without a connection,
    // without information from the system or without a context it is true: nothing is loaded, so no volume is used either.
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
