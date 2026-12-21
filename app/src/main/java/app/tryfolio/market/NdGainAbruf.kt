package app.tryfolio.market

import app.tryfolio.engine.Alter
import app.tryfolio.engine.LaenderNdGain
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToLong
import app.tryfolio.engine.findAllSparsam

// ND-GAIN Country Index (University of Notre Dame Global Adaptation Initiative), loaded at runtime from gain.nd.edu and stored as a
// small file in the app's folder (interface like LaenderNdGain.lesen). The page „Download data“ states the
// address of the ZIP file with the year in its name (ndgain_countryindex_<Jahr>.zip); it contains one CSV per sub-index with
// ISO3, name and one column per year: gain/gain.csv (overall value 0 to 100), vulnerability/vulnerability.csv and
// readiness/readiness.csv (0 to 1 in the source).
object NdGainAbruf {

    const val SEITE = "https://gain.nd.edu/our-work/country-index/download-data/"
    private const val HOST = "https://gain.nd.edu"
    private const val MAX_ZIP = 12_000_000
    private const val MAX_CSV = 4_000_000
    const val MIN_LAENDER = 170

    // New fetch after this many days (the edition appears once a year); after a failure after this many hours
    const val FRISCH_TAGE = 120
    const val RETRY_STUNDEN = 12

    // Address of the ZIP file on the download page; null if the page states none
    fun zipAdresse(html: String): String? {
        val m = Regex("""(?:https?://gain\.nd\.edu)?(/assets/\d+/ndgain_countryindex_(\d{4})\.zip)""").findAllSparsam(html)
            .maxByOrNull { it.groupValues[2].toInt() } ?: return null
        return HOST + m.groupValues[1]
    }

    // A CSV line with fields in quotation marks
    fun felder(zeile: String): List<String> {
        val aus = ArrayList<String>()
        val s = StringBuilder()
        var innen = false
        var i = 0
        while (i < zeile.length) {
            val c = zeile[i]
            when {
                c == '"' && innen && i + 1 < zeile.length && zeile[i + 1] == '"' -> { s.append('"'); i++ }
                c == '"' -> innen = !innen
                c == ',' && !innen -> { aus += s.toString(); s.setLength(0) }
                else -> s.append(c)
            }
            i++
        }
        aus += s.toString()
        return aus
    }

    // {ISO3: {year: value}} from a CSV; null if the header row does not name ISO3, name and years
    fun tabelle(csv: String): Map<String, Map<Int, Double>>? {
        val zeilen = csv.removePrefix("\uFEFF").lineSequence().filter { it.isNotBlank() }.toList()
        val kopf = felder(zeilen.firstOrNull() ?: return null).map { it.trim() }
        if (kopf.size < 3 || kopf[0] != "ISO3" || kopf[1] != "Name" || kopf[2].toIntOrNull() == null) return null
        val aus = LinkedHashMap<String, Map<Int, Double>>()
        for (z in zeilen.drop(1)) {
            val f = felder(z)
            val a3 = f.getOrNull(0)?.trim().orEmpty()
            if (f.size < kopf.size || !Regex("[A-Z]{3}").matches(a3)) continue
            val je = HashMap<Int, Double>()
            for (i in 2 until kopf.size) {
                val j = kopf[i].toIntOrNull() ?: continue
                f[i].trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.let { je[j] = it }
            }
            aus[a3] = je
        }
        return aus
    }

    private fun gerundet(x: Double): Double = (x * 10.0).roundToLong() / 10.0

    // File from the three tables: the latest year in which all three end, with the overall value ten years before for comparison.
    // The sub-indices range from 0 to 1 in the source and are scaled to 0 to 100. null with too few countries or values
    // outside 0 to 100.
    fun datei(gain: Map<String, Map<Int, Double>>, vul: Map<String, Map<Int, Double>>, rdy: Map<String, Map<Int, Double>>, stand: String): LaenderNdGain.Datei? {
        fun ende(t: Map<String, Map<Int, Double>>) = t.values.flatMap { it.keys }.maxOrNull()
        val jahr = minOf(ende(gain) ?: return null, ende(vul) ?: return null, ende(rdy) ?: return null)
        fun faktor(t: Map<String, Map<Int, Double>>) = if ((t.values.flatMap { it.values }.maxOrNull() ?: 0.0) <= 1.0) 100.0 else 1.0
        val fv = faktor(vul)
        val fr = faktor(rdy)
        val vor = jahr - 10
        val aus = LinkedHashMap<String, LaenderNdGain.Eintrag>()
        for (a3 in gain.keys.sorted()) {
            val je = gain.getValue(a3)
            val g = je[jahr] ?: continue
            val v = (vul[a3]?.get(jahr) ?: continue) * fv
            val r = (rdy[a3]?.get(jahr) ?: continue) * fr
            if (listOf(g, v, r).any { it !in 0.0..100.0 }) return null
            aus[a3] = LaenderNdGain.Eintrag(gerundet(g), gerundet(v), gerundet(r), je[vor]?.let { gerundet(it) })
        }
        return if (aus.size < MIN_LAENDER) null else LaenderNdGain.Datei(stand, jahr, vor, aus)
    }

    // File from the bytes of the ZIP file; null if a part is missing or does not fit
    fun ausZip(zip: ByteArray, stand: String): LaenderNdGain.Datei? {
        val e = ZipLeser.lesen(zip, MAX_CSV) { n -> !n.startsWith("__MACOSX") && n.endsWith(".csv", ignoreCase = true) } ?: return null
        fun teil(suffix: String) = e.entries.firstOrNull { it.key.endsWith(suffix) }?.value?.decodeToString()?.let { tabelle(it) }
        return datei(
            teil("gain/gain.csv") ?: return null, teil("vulnerability/vulnerability.csv") ?: return null,
            teil("readiness/readiness.csv") ?: return null, stand,
        )
    }

    // Page and ZIP file one after the other (two seconds pause); null if something is missing
    suspend fun holen(api: MarketApi, heute: LocalDate): LaenderNdGain.Datei? {
        val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA)
        val html = api.datei(SEITE, 2_000_000, kopf)?.decodeToString() ?: return null
        val adresse = zipAdresse(html) ?: return null
        delay(2_000)
        val zip = api.datei(adresse, MAX_ZIP, kopf) ?: return null
        return ausZip(zip, heute.toString())
    }

    // State stored in the app's folder; fetched anew if it is missing or older than FRISCH_TAGE
    class Lader(private val ordner: File, private val api: MarketApi, private val netzErlaubt: () -> Boolean = { true }) {
        private val sperre = Mutex()
        private val datei get() = SichereDatei(File(ordner, "ndgain.json"))
        @Volatile private var gemerkt: LaenderNdGain.Datei? = null
        @Volatile private var naechsterVersuch = 0L

        private fun gespeichert(): LaenderNdGain.Datei? =
            gemerkt ?: runCatching { LaenderNdGain.lesen(datei.lesen().toString(Charsets.UTF_8)) }.getOrNull()?.also { gemerkt = it }

        // netz = false: only the saved state. Without data the result stays null (the display hides itself).
        suspend fun laden(netz: Boolean = true): LaenderNdGain.Datei? = sperre.withLock {
            val alt = gespeichert()
            val jetzt = System.currentTimeMillis()
            val heute = LocalDate.now(java.time.ZoneOffset.UTC)
            val tag = alt?.let { Alter.tag(it.stand) }
            val frisch = tag != null && heute.toEpochDay() - tag < FRISCH_TAGE
            if (!netz || !netzErlaubt() || frisch || jetzt < naechsterVersuch) return@withLock alt
            val neu = ohneAbbruch { NdGainAbruf.holen(api, heute) }.getOrNull()
            if (neu == null) {
                naechsterVersuch = jetzt + RETRY_STUNDEN * 3_600_000L
                return@withLock alt
            }
            gemerkt = neu
            runCatching {
                ordner.mkdirs()
                datei.schreiben(LaenderNdGain.schreiben(neu).toByteArray(Charsets.UTF_8))
            }
            neu
        }
    }
}
