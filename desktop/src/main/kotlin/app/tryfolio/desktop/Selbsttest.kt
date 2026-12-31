package app.tryfolio.desktop

import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.tryfolio.market.Catalog
import app.tryfolio.plattform.Artikel
import app.tryfolio.plattform.Finanzwissen
import app.tryfolio.plattform.Netz
import app.tryfolio.plattform.Plattform
import app.tryfolio.ui.TryfolioTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.URI

// Checks in the finished package, without a window, whether the bundled Java runtime can do everything the app needs.
// Invocation: Tryfolio --selbsttest <result file>. Works in its own folder next to the result file,
// never in the app's data folder.
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal object Selbsttest {
    fun runSync(ziel: String?): Int {
        val ausgabe = File(ziel ?: "tryfolio-selbsttest.txt").absoluteFile
        val ordner = File(ausgabe.parentFile, "tryfolio-selbsttest-daten").apply { mkdirs() }
        Plattform.init(ordner)
        val zeilen = mutableListOf<String>()
        var fehler = 0
        var netzFehler = 0
        var netzOk = 0
        // Fetches from the network can fail on the provider's side; they only count if none succeeds. Everything else must work in the package.
        fun checkIt(name: String, netz: Boolean = false, block: () -> String) {
            val r = runCatching(block)
            when {
                r.isSuccess && netz -> netzOk++
                r.isFailure && netz -> netzFehler++
                r.isFailure -> fehler++
            }
            zeilen += (if (r.isSuccess) "OK    " else "FEHLER") + " $name: " + (r.getOrNull() ?: r.exceptionOrNull().toString())
        }
        zeilen += "Java ${System.getProperty("java.version")}  ${System.getProperty("os.name")} ${System.getProperty("os.arch")}"
        checkIt("Yahoo-Kurse", netz = true) { loadCycle("https://query1.finance.yahoo.com/v8/finance/chart/SAP.DE?range=1d&interval=5m") }
        checkIt("Yahoo-Schlagzeilen", netz = true) { loadCycle("https://feeds.finance.yahoo.com/rss/2.0/headline?s=SAP.DE&region=DE&lang=de-DE") }
        checkIt("tagesschau", netz = true) { loadCycle("https://www.tagesschau.de/wirtschaft/index~rss2.xml") }
        checkIt("EZB", netz = true) { loadCycle("https://www.ecb.europa.eu/rss/press.html") }
        checkIt("Federal Reserve", netz = true) { loadCycle("https://www.federalreserve.gov/feeds/press_all.xml") }
        checkIt("Logo aus dem Netz", netz = true) {
            val b = Netz.bytes("https://www.google.com/s2/favicons?domain=sap.com&sz=128") ?: error("kein Bild")
            val img = org.jetbrains.skia.Image.makeFromEncoded(b)
            "${img.width}x${img.height}"
        }
        checkIt("Bild lesen (Skia)") {
            val img = org.jetbrains.skia.Image.makeFromEncoded(Plattform.asset("tryfolio.png"))
            "${img.width}x${img.height}"
        }
        checkIt("HTML lesen (Jsoup)") {
            val doc = org.jsoup.Jsoup.parse("<article><p>${"a".repeat(60)}</p><p>${"b".repeat(60)}</p></article>")
            "${Artikel.paragraphsOf(doc).size} Absaetze"
        }
        checkIt("Artikel aus dem Netz", netz = true) {
            val p = Artikel.readFrom("https://de.m.wikipedia.org/wiki/SAP", wikipedia = true) ?: error("keine Seite")
            check(p.size >= 2) { "zu wenig Absaetze" }
            "${p.size} Absaetze"
        }
        checkIt("Oberflaeche (Compose und Skia, ohne Fenster)") {
            val scene = ImageComposeScene(400, 200) { TryfolioTheme(dark = true) { Text("Tryfolio") } }
            val bild = scene.render()
            scene.close()
            "${bild.width}x${bild.height}"
        }
        checkIt("Deutsche Monatsnamen und Zahlen") {
            val de = java.util.Locale.GERMANY
            val datum = java.time.format.DateTimeFormatter.ofPattern("d. MMM yyyy, EEEE", de).format(java.time.LocalDate.of(2026, 10, 17))
            val zahl = String.format(de, "%,.2f", 1234.5)
            check(datum == "17. Okt. 2026, Samstag" && zahl == "1.234,50") { "$datum  $zahl" }
            "$datum  $zahl"
        }
        checkIt("Katalog") { "${Catalog.get().basiswerte.size} Basiswerte" }
        checkIt("Einstellungen (DataStore)") {
            val key = stringPreferencesKey("test")
            val ds = PreferenceDataStoreFactory.create { File(ordner, "test.preferences_pb") }
            runBlocking {
                ds.edit { it[key] = "ok" }
                ds.data.first()[key] ?: error("nicht gespeichert")
            }
        }
        checkIt("Finanzwissen (Webserver)") {
            val url = Finanzwissen.addressFrom("dunkel", "de") ?: error("Server startet nicht")
            val html = URI(url).toURL().readText()
            check("<html" in html.lowercase()) { "keine Seite" }
            Finanzwissen.stopSpeaking()
            "${html.length} Zeichen"
        }
        val ok = fehler == 0 && netzOk > 0
        zeilen += when {
            ok && netzFehler == 0 -> "ALLES OK"
            ok -> "OK, $netzFehler Abrufe aus dem Netz gescheitert"
            netzOk == 0 -> "FEHLER: kein Abruf aus dem Netz gelungen"
            else -> "$fehler FEHLER"
        }
        ausgabe.writeText(zeilen.joinToString("\n") + "\n")
        return if (ok) 0 else 1
    }

    private fun loadCycle(url: String): String {
        val b = Netz.bytes(url) ?: error("keine Antwort")
        return "${b.size} Bytes"
    }
}
