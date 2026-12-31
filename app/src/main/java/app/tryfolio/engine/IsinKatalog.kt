package app.tryfolio.engine

import app.tryfolio.market.Daten

// ISIN of the catalogue stocks as a shipped data package (assets/katalog-isin.csv, generated with tools/isin/katalog_isin.py from
// Wikidata P946, CC0). One line per security: KUERZEL,ISIN; comment lines start with #. The mapping is checked per security:
// the ISIN country matches the country of domicile of the catalogue, exchange or name match, with several ISINs of the same country the one that GLEIF
// knows as live applies. The delivered ISIN takes precedence over the one from the company data (there the first statement of Wikidata is used,
// for Umicore, for example, the old ISIN from before the stock split).
object IsinKatalog {
    const val DATEI = "katalog-isin.csv"

    class Bestand(val nachKuerzel: Map<String, String>, val nachIsin: Map<String, String>)

    // Read lines; entries with a wrong check digit are dropped
    fun readFrom(text: String): Bestand {
        val k = LinkedHashMap<String, String>()
        val i = HashMap<String, String>()
        for (z in text.lineSequence()) {
            val t = z.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            val teile = t.split(',')
            if (teile.size != 2) continue
            val kuerzel = teile[0].trim()
            val isin = teile[1].trim().uppercase()
            if (kuerzel.isEmpty() || !Wertsuche.isCheckDigitValid(isin)) continue
            k[kuerzel] = isin
            i.putIfAbsent(isin, kuerzel)
        }
        return Bestand(k, i)
    }

    @Volatile private var bestand: Bestand? = null

    private fun fetchOrGet(): Bestand = bestand ?: synchronized(this) {
        bestand ?: (runCatching { readFrom(Daten.text(DATEI)) }.getOrNull() ?: Bestand(emptyMap(), emptyMap())).also { bestand = it }
    }

    // For tests: set the holdings or (null) have them reloaded
    internal fun setTo(b: Bestand?) { bestand = b }

    // ISIN for a catalogue symbol, empty without an entry
    fun forItem(symbol: String): String = fetchOrGet().nachKuerzel[symbol].orEmpty()

    // Catalogue symbol for an ISIN, null without an entry
    fun symbolForExchange(isin: String): String? = fetchOrGet().nachIsin[isin.trim().uppercase()]

    fun countOf(): Int = fetchOrGet().nachKuerzel.size

    // WKN from a German ISIN (DE000 + WKN + check digit); null for every other or invalid ISIN
    fun wkn(isin: String): String? {
        val i = isin.trim().uppercase()
        return if (i.startsWith("DE000") && Wertsuche.isCheckDigitValid(i)) i.substring(5, 11) else null
    }

    // One P946 statement of a Wikidata entry: rang 2 preferred, 1 normal, 0 deprecated; ended if there is an end time (P582)
    class Aussage(val isin: String, val rang: Int, val beendet: Boolean)

    // Valid candidates (check digit, not deprecated, not ended), without duplicates, in this order: the sought
    // ISIN, then those with the country of the symbol's exchange (land, empty if not stated), then by rank, on a tie as delivered.
    fun candidatesFor(aussagen: List<Aussage>, gesucht: String = "", land: String = ""): List<String> {
        val g = gesucht.trim().uppercase()
        return aussagen.withIndex()
            .filter { (_, a) -> a.rang > 0 && !a.beendet && Wertsuche.isCheckDigitValid(a.isin.trim().uppercase()) }
            .sortedWith(compareBy({ if (it.value.isin.trim().uppercase() == g) 0 else 1 }, { if (land.isNotEmpty() && it.value.isin.trim().uppercase().startsWith(land)) 0 else 1 }, { -it.value.rang }, { it.index }))
            .map { it.value.isin.trim().uppercase() }.distinct()
    }

    // First choice from the candidates; empty without a valid statement
    fun choiceOf(aussagen: List<Aussage>, gesucht: String = "", land: String = ""): String = candidatesFor(aussagen, gesucht, land).firstOrNull().orEmpty()

    // Country of the main exchange for the Yahoo suffix of a symbol (".BR" gives BE); empty without a suffix or unknown
    fun exchangeCountry(symbol: String): String = when (Wertsuche.extrasOf(symbol)) {
        ".DE", ".F" -> "DE"; ".L" -> "GB"; ".PA" -> "FR"; ".AS" -> "NL"; ".BR" -> "BE"; ".MI" -> "IT"; ".MC" -> "ES"; ".LS" -> "PT"
        ".SW" -> "CH"; ".VI" -> "AT"; ".ST" -> "SE"; ".CO" -> "DK"; ".OL" -> "NO"; ".HE" -> "FI"; ".IR" -> "IE"; ".WA" -> "PL"
        ".TO" -> "CA"; ".AX" -> "AU"; ".T" -> "JP"; ".HK" -> "HK"; ".KS" -> "KR"; ".TW" -> "TW"; ".SI" -> "SG"; ".NS" -> "IN"
        ".SA" -> "BR"; ".MX" -> "MX"; ".JO" -> "ZA"; ".IS" -> "TR"; ".SS" -> "CN"
        else -> ""
    }

    // Number of hits in a GLEIF response (meta.pagination.total); null if the response does not state it
    fun gleifHitCount(antwort: String): Int? = Regex(""""total"\s*:\s*(\d+)""").find(antwort)?.groupValues?.get(1)?.toIntOrNull()
}
