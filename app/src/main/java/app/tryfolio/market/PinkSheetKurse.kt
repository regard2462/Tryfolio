package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.GdpNowAtlanta
import app.tryfolio.engine.Splits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Monatsmittel der Rohstoffpreise aus dem Pink Sheet der Weltbank ("World Bank Commodity Price Data (The Pink Sheet)"), Excel-Datei
// mit Preisen in US-Dollar ab 1960. Ersatz für den Monatsverlauf von Metallen und Agrarrohstoffen, wenn Yahoo nichts liefert.
// Lizenz: Creative Commons Attribution 4.0 (Standardlizenz für Datensätze der Weltbank, siehe datacatalog.worldbank.org/public-licenses),
// Quellenangabe "World Bank, Commodity Price Data (The Pink Sheet)", Umrechnung der Einheit gekennzeichnet (siehe NOTICE).
// Es sind Monatsmittel eines Referenzpreises und keine Kurse des Terminkontrakts: die Quelle liefert nur Monatskerzen
// (Open, High, Low und Close gleich dem Monatsmittel, Zeit ist der Monatserste), nie einen laufenden Kurs.
object PinkSheetKurse {
    const val NAME = "Weltbank Pink Sheet"
    const val SEITE = "https://www.worldbank.org/en/research/commodity-markets"
    const val BLATT = "Monthly Prices"

    private const val TAG = 86_400_000L

    // spalte: Überschrift im Blatt (ohne Sternchen), faktor: Umrechnung vom Dollar je Einheit der Weltbank auf die Einheit des Kürzels
    class Spalte(val titel: String, val faktor: Double)

    private const val LB_JE_MT = 2204.62262
    private const val KG_JE_LB = 0.45359237

    // Zuordnung nach Einheit: Gold, Silber, Platin in Dollar je Feinunze wie der Kontrakt; Kupfer von Dollar je Tonne auf Dollar je
    // Pfund; Kaffee und Zucker von Dollar je Kilogramm auf US-Cent je Pfund; Kakao von Dollar je Kilogramm auf Dollar je Tonne; Mais und
    // Weizen von Dollar je Tonne auf US-Cent je Bushel (25,4012 und 27,2155 Kilogramm). Erdöl und Erdgas hat die EIA (Tageswerte),
    // Palladium führt das Blatt nicht.
    private val ZUORDNUNG: Map<String, Spalte> = mapOf(
        "GC=F" to Spalte("Gold", 1.0),
        "SI=F" to Spalte("Silver", 1.0),
        "PL=F" to Spalte("Platinum", 1.0),
        "HG=F" to Spalte("Copper", 1.0 / LB_JE_MT),
        "KC=F" to Spalte("Coffee, Arabica", 100.0 * KG_JE_LB),
        "SB=F" to Spalte("Sugar, world", 100.0 * KG_JE_LB),
        "CC=F" to Spalte("Cocoa", 1000.0),
        "ZC=F" to Spalte("Maize", 25.4012 / 10.0),
        "ZW=F" to Spalte("Wheat, US SRW", 27.2155 / 10.0),
    )

    fun spalte(symbol: String): Spalte? = ZUORDNUNG[symbol.trim().uppercase()]

    // Adresse der Monatsdatei aus der Seite der Weltbank (der Pfad enthält je Ausgabe eine andere Kennung); null ohne Fund
    fun dateiAdresse(seite: String): String? =
        Regex("https://thedocs\\.worldbank\\.org/[^\"'\\s<>]*CMO-Historical-Data-Monthly\\.xlsx").find(seite)?.value

    private val MONAT = Regex("^(\\d{4})M(\\d{2})$")

    private fun titel(t: String) = t.replace("*", "").trim()

    // Monatsmittel je Überschrift (nur die zugeordneten) aus dem Blatt "Monthly Prices": Spalte A "JJJJMmm", Kopfzeile mit den
    // Namen, fehlende Werte als Zeichen statt Zahl. Ergebnis je Überschrift (Tag des Monatsersten seit 1970, Wert), aufsteigend.
    // null, wenn die Datei nicht den erwarteten Aufbau hat.
    fun lesen(xlsx: ByteArray): Map<String, List<Pair<Long, Double>>>? = runCatching {
        val kopf = GdpNowAtlanta.eintraege(xlsx, setOf("xl/workbook.xml", "xl/_rels/workbook.xml.rels"))
        val pfade = GdpNowAtlanta.blattPfade(kopf["xl/workbook.xml"] ?: return null, kopf["xl/_rels/workbook.xml.rels"] ?: return null)
        val pfad = pfade[BLATT] ?: return null
        val teile = GdpNowAtlanta.eintraege(xlsx, setOf("xl/sharedStrings.xml", pfad))
        val zeilen = GdpNowAtlanta.zeilen(teile[pfad] ?: return null, GdpNowAtlanta.texte(teile["xl/sharedStrings.xml"] ?: return null))
        auswerten(zeilen)
    }.getOrNull()

    internal fun auswerten(zeilen: List<Map<Int, String>>): Map<String, List<Pair<Long, Double>>>? {
        val gesucht = ZUORDNUNG.values.map { it.titel }.toSet()
        // Die Kopfzeile ist die erste Zeile ohne Zelle in Spalte A, in der mindestens zwei gesuchte Überschriften stehen
        val kopf = zeilen.firstOrNull { z -> !z.containsKey(0) && z.values.count { titel(it) in gesucht } >= 2 } ?: return null
        val spalten = kopf.entries.filter { titel(it.value) in gesucht }.associate { it.key to titel(it.value) }
        val aus = HashMap<String, MutableList<Pair<Long, Double>>>()
        for (z in zeilen) {
            val m = MONAT.find(z[0].orEmpty().trim()) ?: continue
            val j = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            if (mo !in 1..12) continue
            val tag = java.time.LocalDate.of(j, mo, 1).toEpochDay()
            for ((sp, name) in spalten) z[sp]?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }?.let { aus.getOrPut(name) { ArrayList() } += tag to it }
        }
        if (aus.isEmpty()) return null
        return aus.mapValues { (_, l) -> l.sortedBy { it.first } }
    }

    // Monatskerzen eines Kürzels in der Einheit des Kürzels
    fun kerzen(symbol: String, reihen: Map<String, List<Pair<Long, Double>>>): List<Candle> {
        val s = spalte(symbol) ?: return emptyList()
        return reihen[s.titel].orEmpty().map { (t, p) -> (p * s.faktor).let { Candle(t * TAG, it, it, it, it) } }
    }
}

// Die Quelle: antwortet nur mit Monatskerzen (Abstand "1mo") für die Kürzel der Zuordnung. Kurs, Tages- und Wochenkerzen gibt es nicht.
// Die Seite der Weltbank liefert die Adresse der Datei, die Datei wird höchstens einmal am Tag geholt (nach einem Fehlschlag erst
// nach einer halben Stunde wieder) und bleibt im Speicher.
class PinkSheetQuelle(
    private val seite: suspend (String) -> String?,
    private val datei: suspend (String) -> ByteArray?,
    private val uhr: () -> Long = System::currentTimeMillis,
) : KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    private class Stand(val am: Long, val reihen: Map<String, List<Pair<Long, Double>>>)

    @Volatile private var stand: Stand? = null
    private val sperre = Mutex()

    private suspend fun reihen(): Map<String, List<Pair<Long, Double>>> {
        fun frisch(s: Stand?) = s != null && uhr() - s.am < (if (s.reihen.isEmpty()) FEHLER_MS else FRISCH_MS)
        stand?.takeIf(::frisch)?.let { return it.reihen }
        return sperre.withLock {
            stand?.takeIf(::frisch)?.let { return@withLock it.reihen }
            val r = runCatching {
                val adresse = seite(PinkSheetKurse.SEITE)?.let(PinkSheetKurse::dateiAdresse) ?: return@runCatching emptyMap()
                val bytes = datei(adresse) ?: return@runCatching emptyMap()
                withContext(Dispatchers.Default) { PinkSheetKurse.lesen(bytes) }.orEmpty()
            }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else emptyMap() }
            stand = Stand(uhr(), r)
            r
        }
    }

    override suspend fun kurse(kennungen: List<String>): Map<String, Quote> = emptyMap()

    override suspend fun kerzen(kennung: String, range: String, interval: String): Series {
        if (interval != "1mo" || PinkSheetKurse.spalte(kennung) == null) return Series(emptyList())
        val k = PinkSheetKurse.kerzen(kennung, reihen()).takeIf { it.isNotEmpty() } ?: return Series(emptyList())
        val ab = if (range == "max") 0L else k.last().t - Kursarchiv.tage(range) * 86_400_000L
        return Series(k.filter { it.t >= ab })
    }

    override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        if (interval != "1mo" || PinkSheetKurse.spalte(kennung) == null) return Series(emptyList())
        return Series(PinkSheetKurse.kerzen(kennung, reihen()).filter { it.t in vonMs..bisMs })
    }

    override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun wechselkurse(): Map<String, Double> = emptyMap()

    private companion object {
        const val FRISCH_MS = 24 * 3_600_000L
        const val FEHLER_MS = 30 * 60_000L
    }
}
