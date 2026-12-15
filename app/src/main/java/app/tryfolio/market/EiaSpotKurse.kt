package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import app.tryfolio.engine.XlsLeser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Spotpreise der US-Energiebehoerde EIA (oeffentliche Daten, Quellenangabe mit Datum): WTI (Cushing), Brent (Europa) und Henry Hub
// als Tageswerte in Excel-Dateien ohne Schluessel. Ersatz hinter Yahoo fuer die Kuerzel CL=F, BZ=F und NG=F. Es sind Spotpreise
// und keine Terminkontrakte, der Wert kommt mit rund einer Woche Verzug und nur als Tageswert mit Datum, nie als laufender Kurs.
// Hier stehen Adressen, Zuordnung und Leser als reine Funktionen, darunter die Quelle.
object EiaSpotKurse {
    // Herkunft eines Kurses aus dieser Quelle (Quote.exchange und Name in der Rangfolge)
    const val NAME = "EIA Spot"
    const val SEITE = "https://www.eia.gov/dnav/pet/"

    private const val TAG = 86_400_000L

    // pfad: Teil der Adresse (pet fuer Erdoel, ng fuer Erdgas); datei: Reihe ohne Endung
    class Reihe(val pfad: String, val datei: String)

    // Reihe zu einem Kuerzel der App; null fuer jedes andere Kuerzel
    fun reihe(symbol: String): Reihe? = when (symbol.trim().uppercase()) {
        "CL=F" -> Reihe("pet", "RWTCd")
        "BZ=F" -> Reihe("pet", "RBRTEd")
        "NG=F" -> Reihe("ng", "RNGWHHDd")
        else -> null
    }

    fun adresse(r: Reihe): String = "https://www.eia.gov/dnav/${r.pfad}/hist_xls/${r.datei}.xls"

    // Tageskerzen aus (Tag seit 1970, Preis), aelteste zuerst. Werte ab null (WTI notierte im April 2020 negativ) fehlen in
    // der Reihe, weil die Charts der App positive Preise brauchen; Open, High und Low gleich dem Tageswert.
    fun kerzen(reihe: List<Pair<Long, Double>>): List<Candle> =
        reihe.filter { it.second > 0 && it.second.isFinite() }.sortedBy { it.first }.map { (t, p) -> Candle(t * TAG, p, p, p, p) }

    // Kurs aus den letzten zwei Tageswerten; Zeit des Kurses ist der Tag des Werts
    fun quote(symbol: String, kerzen: List<Candle>, jetzt: Long): Quote? {
        val l = kerzen.lastOrNull()?.takeIf { it.close > 0 } ?: return null
        val vor = kerzen.getOrNull(kerzen.size - 2)?.close?.takeIf { it > 0 } ?: l.close
        val jahr = kerzen.filter { it.t >= l.t - 365 * TAG }
        return Quote(
            symbol = symbol, name = Symbols.name(symbol), price = l.close, prevClose = vor, open = l.close,
            dayHigh = l.close, dayLow = l.close, weekHigh52 = jahr.maxOf { it.close }, weekLow52 = jahr.minOf { it.close },
            nativeCurrency = "USD", nativePrice = l.close, exchange = NAME, marketState = "CLOSED", updatedAt = jetzt,
            regularPrice = l.close, marketTime = l.t,
        )
    }
}

// Die Quelle: antwortet nur fuer CL=F, BZ=F und NG=F, sonst leer. Jede Datei wird hoechstens alle sechs Stunden geholt (nach
// einem Fehlschlag erst nach einer halben Stunde wieder) und bleibt im Speicher. Kerzen nur als Tages-, Wochen- und
// Monatskerzen, kein Verlauf im Tagesablauf. Dividenden, Splits und Suche gibt es nicht.
class EiaQuelle(
    private val datei: suspend (String) -> ByteArray?,
    private val uhr: () -> Long = System::currentTimeMillis,
) : KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    private class Stand(val am: Long, val kerzen: List<Candle>)

    private val speicher = java.util.concurrent.ConcurrentHashMap<String, Stand>()
    private val sperre = Mutex()

    private suspend fun tageswerte(symbol: String): List<Candle> {
        val r = EiaSpotKurse.reihe(symbol) ?: return emptyList()
        val adr = EiaSpotKurse.adresse(r)
        fun frisch(s: Stand?) = s != null && uhr() - s.am < (if (s.kerzen.isEmpty()) FEHLER_MS else FRISCH_MS)
        speicher[adr]?.takeIf(::frisch)?.let { return it.kerzen }
        return sperre.withLock {
            speicher[adr]?.takeIf(::frisch)?.let { return@withLock it.kerzen }
            val k = runCatching {
                val bytes = datei(adr) ?: return@runCatching emptyList()
                withContext(Dispatchers.Default) { EiaSpotKurse.kerzen(XlsLeser.reihe(bytes)) }
            }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else emptyList() }
            speicher[adr] = Stand(uhr(), k)
            k
        }
    }

    override suspend fun kurse(kennungen: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        for (k in kennungen) {
            if (EiaSpotKurse.reihe(k) == null) continue
            EiaSpotKurse.quote(k, tageswerte(k), uhr())?.let { aus[k] = it }
        }
        return aus
    }

    override suspend fun kerzen(kennung: String, range: String, interval: String): Series {
        if (interval !in MassiveKurse.ABSTAENDE) return Series(emptyList())
        val k = tageswerte(kennung).takeIf { it.isNotEmpty() } ?: return Series(emptyList())
        val ab = if (range == "max") 0L else k.last().t - Kursarchiv.tage(range) * 86_400_000L
        return Series(MassiveKurse.verdichten(k.filter { it.t >= ab }, interval))
    }

    override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in MassiveKurse.ABSTAENDE) return Series(emptyList())
        return Series(MassiveKurse.verdichten(tageswerte(kennung).filter { it.t in vonMs..bisMs }, interval))
    }

    override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun wechselkurse(): Map<String, Double> = emptyMap()

    private companion object {
        const val FRISCH_MS = 6 * 3_600_000L
        const val FEHLER_MS = 30 * 60_000L
    }
}
