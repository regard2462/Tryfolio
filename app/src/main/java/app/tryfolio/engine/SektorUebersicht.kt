package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.Instant
import java.time.ZoneOffset

// [0812, Punkt 11 der Zusatzliste] Die elf Sektoren des S&P 500 ueber die SPDR-Sektor-ETFs: Aenderung heute und ueber 7 Tage.
// Reine Rechnung; die Kurse holt die Oberflaeche mit den vorhandenen Abrufen.
object SektorUebersicht {

    // Schluessel der Namen in MarktDaten0812Texte ("sek.<schluessel>")
    class Sektor(val symbol: String, val schluessel: String)

    val SEKTOREN: List<Sektor> = listOf(
        Sektor("XLK", "tech"), Sektor("XLF", "fin"), Sektor("XLV", "gesund"), Sektor("XLY", "zykl"), Sektor("XLC", "komm"),
        Sektor("XLI", "indu"), Sektor("XLP", "basis"), Sektor("XLE", "energie"), Sektor("XLU", "versorger"), Sektor("XLRE", "immo"),
        Sektor("XLB", "material"),
    )

    const val TAGE = 7
    private const val TAG_MS = 86_400_000L

    private fun tag(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()

    // Aenderung des letzten Schlusses gegen den letzten Schluss, der mindestens TAGE Kalendertage davor lag; null ohne solche Kerze
    fun wochenAenderung(kerzen: List<Candle>): Double? {
        val ok = kerzen.filter { it.close > 0 && it.close.isFinite() }.sortedBy { it.t }
        val letzte = ok.lastOrNull() ?: return null
        val ziel = tag(letzte.t) - TAGE
        val vorher = ok.lastOrNull { tag(it.t) <= ziel } ?: return null
        if (tag(letzte.t) - tag(vorher.t) > TAGE + 4) return null
        return (letzte.close / vorher.close - 1.0) * 100.0
    }
}
