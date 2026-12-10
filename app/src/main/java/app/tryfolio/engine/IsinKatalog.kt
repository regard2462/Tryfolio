package app.tryfolio.engine

import app.tryfolio.market.Daten

// ISIN der Katalogaktien als mitgeliefertes Datenpaket (assets/katalog-isin.csv, erzeugt mit tools/isin/katalog_isin.py aus
// Wikidata P946, CC0). Eine Zeile je Wert: KUERZEL,ISIN; Kommentarzeilen beginnen mit #. Die Zuordnung ist je Wert geprueft:
// ISIN-Land passt zum Sitzland des Katalogs, Boerse oder Name passen, bei mehreren ISIN gleichen Landes gilt die, die GLEIF
// als lebend kennt. Die gelieferte ISIN geht der Angabe aus den Firmendaten vor (dort steht die erste Aussage von Wikidata,
// bei Umicore zum Beispiel die alte ISIN von vor dem Aktiensplit).
object IsinKatalog {
    const val DATEI = "katalog-isin.csv"

    class Bestand(val nachKuerzel: Map<String, String>, val nachIsin: Map<String, String>)

    // Zeilen lesen; Eintraege mit falscher Pruefziffer fallen weg
    fun lesen(text: String): Bestand {
        val k = LinkedHashMap<String, String>()
        val i = HashMap<String, String>()
        for (z in text.lineSequence()) {
            val t = z.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            val teile = t.split(',')
            if (teile.size != 2) continue
            val kuerzel = teile[0].trim()
            val isin = teile[1].trim().uppercase()
            if (kuerzel.isEmpty() || !Wertsuche.pruefzifferOk(isin)) continue
            k[kuerzel] = isin
            i.putIfAbsent(isin, kuerzel)
        }
        return Bestand(k, i)
    }

    @Volatile private var bestand: Bestand? = null

    private fun holen(): Bestand = bestand ?: synchronized(this) {
        bestand ?: (runCatching { lesen(Daten.text(DATEI)) }.getOrNull() ?: Bestand(emptyMap(), emptyMap())).also { bestand = it }
    }

    // Fuer Tests: Bestand setzen oder (null) neu laden lassen
    internal fun setzen(b: Bestand?) { bestand = b }

    // ISIN zu einem Katalogkuerzel, leer ohne Eintrag
    fun fuer(symbol: String): String = holen().nachKuerzel[symbol].orEmpty()

    // Katalogkuerzel zu einer ISIN, null ohne Eintrag
    fun symbolFuer(isin: String): String? = holen().nachIsin[isin.trim().uppercase()]

    fun anzahl(): Int = holen().nachKuerzel.size

    // WKN aus einer deutschen ISIN (DE000 + WKN + Pruefziffer); null bei jeder anderen oder ungueltigen ISIN
    fun wkn(isin: String): String? {
        val i = isin.trim().uppercase()
        return if (i.startsWith("DE000") && Wertsuche.pruefzifferOk(i)) i.substring(5, 11) else null
    }

    // Eine Aussage P946 eines Wikidata-Eintrags: rang 2 bevorzugt, 1 normal, 0 abgelehnt; beendet bei Endzeit (P582)
    class Aussage(val isin: String, val rang: Int, val beendet: Boolean)

    // Gueltige Kandidaten (Pruefziffer, nicht abgelehnt, nicht beendet), ohne Doppelte, in dieser Reihenfolge: die gesuchte
    // ISIN, dann die mit dem Land der Boerse des Kuerzels (land, leer ohne Angabe), dann nach Rang, bei Gleichstand wie geliefert.
    fun kandidaten(aussagen: List<Aussage>, gesucht: String = "", land: String = ""): List<String> {
        val g = gesucht.trim().uppercase()
        return aussagen.withIndex()
            .filter { (_, a) -> a.rang > 0 && !a.beendet && Wertsuche.pruefzifferOk(a.isin.trim().uppercase()) }
            .sortedWith(compareBy({ if (it.value.isin.trim().uppercase() == g) 0 else 1 }, { if (land.isNotEmpty() && it.value.isin.trim().uppercase().startsWith(land)) 0 else 1 }, { -it.value.rang }, { it.index }))
            .map { it.value.isin.trim().uppercase() }.distinct()
    }

    // Erste Wahl aus den Kandidaten; leer ohne gueltige Aussage
    fun wahl(aussagen: List<Aussage>, gesucht: String = "", land: String = ""): String = kandidaten(aussagen, gesucht, land).firstOrNull().orEmpty()

    // Land der Hauptboerse zum Yahoo-Zusatz eines Kuerzels (".BR" gibt BE); leer ohne Zusatz oder unbekannt
    fun landDerBoerse(symbol: String): String = when (Wertsuche.zusatz(symbol)) {
        ".DE", ".F" -> "DE"; ".L" -> "GB"; ".PA" -> "FR"; ".AS" -> "NL"; ".BR" -> "BE"; ".MI" -> "IT"; ".MC" -> "ES"; ".LS" -> "PT"
        ".SW" -> "CH"; ".VI" -> "AT"; ".ST" -> "SE"; ".CO" -> "DK"; ".OL" -> "NO"; ".HE" -> "FI"; ".IR" -> "IE"; ".WA" -> "PL"
        ".TO" -> "CA"; ".AX" -> "AU"; ".T" -> "JP"; ".HK" -> "HK"; ".KS" -> "KR"; ".TW" -> "TW"; ".SI" -> "SG"; ".NS" -> "IN"
        ".SA" -> "BR"; ".MX" -> "MX"; ".JO" -> "ZA"; ".IS" -> "TR"; ".SS" -> "CN"
        else -> ""
    }

    // Anzahl der Treffer in einer GLEIF-Antwort (meta.pagination.total); null, wenn die Antwort sie nicht nennt
    fun gleifTreffer(antwort: String): Int? = Regex(""""total"\s*:\s*(\d+)""").find(antwort)?.groupValues?.get(1)?.toIntOrNull()
}
