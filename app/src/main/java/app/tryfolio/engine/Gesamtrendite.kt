package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle

// Gesamtrendite (Kurs mit am Ex-Tag wiederangelegten Dividenden), gemeinsame Rechnung fuer Hebel-Simulator, Effizienzgrenze,
// Faktoren, Crash-Test, Risiko, Korrelation, Musterdepots, Kennzahlen-Vergleich und die Rendite eines Werts.
object Gesamtrendite {
    private const val TAG = 86_400_000L

    // Eine Dividende ueber diesem Anteil des Vortageskurses gilt als Fehler der Quelle und zaehlt nicht
    const val MAX_ANTEIL = 0.5

    // Reihe der Gesamtrendite aus Kerzen und Dividenden: Die Dividende (Ex-Tag in ms, Betrag je Stueck in der Waehrung der Kerzen)
    // wird am Ex-Tag wiederangelegt, Tagesrendite = (Kurs + Dividende) / Kurs des Vortags. Der Verlauf beginnt beim ersten Kurs, die
    // Reihe ist also ein Index und kein Kurs (Hoch, Tief und Eroeffnung fallen mit dem Schluss zusammen). Ohne Dividenden bleiben
    // die Kerzen unveraendert (nur ohne ungueltige Kurse, sortiert).
    fun reihe(kerzen: List<Candle>, dividenden: List<Pair<Long, Double>>): List<Candle> {
        val k = kerzen.filter { it.close.isFinite() && it.close > 0.0 }.sortedBy { it.t }
        if (k.size < 2 || dividenden.isEmpty()) return k
        val je = DoubleArray(k.size)
        for ((t, d) in dividenden) {
            if (!d.isFinite() || d <= 0.0) continue
            // Erste Kerze ab dem Ex-Tag (Kerzen tragen den Zeitpunkt der Eroeffnung, auch der Ex-Tag)
            val i = k.binarySearchBy(t - TAG / 2) { it.t }.let { if (it >= 0) it else -it - 1 }
            if (i in 1 until k.size) je[i] += d
        }
        var wert = k[0].close
        val aus = ArrayList<Candle>(k.size)
        aus += Candle(k[0].t, wert, wert, wert, wert, k[0].volume)
        for (i in 1 until k.size) {
            val davor = k[i - 1].close
            val d = je[i].takeIf { it <= MAX_ANTEIL * davor } ?: 0.0
            wert *= (k[i].close + d) / davor
            aus += Candle(k[i].t, wert, wert, wert, wert, k[i].volume)
        }
        return aus
    }

    // Inflationsbereinigte Reihe (real, in Kaufkraft des ersten Tags): jeder Wert geteilt durch die Preissteigerung seit dem ersten
    // Tag mit Preisindex. Tage vor Beginn des Indexes fallen weg; null, wenn weniger als zwei Punkte bleiben. Wie die Reihe selbst
    // ein Index, Hoch, Tief und Eroeffnung fallen mit dem Schluss zusammen.
    fun real(reihe: List<Candle>, preise: Kaufkraft.Index): List<Candle>? {
        val mit = reihe.mapNotNull { c -> preise.wert(c.t)?.takeIf { it > 0.0 }?.let { c to it } }
        if (mit.size < 2) return null
        val basis = mit.first().second
        return mit.map { (c, p) -> (c.close * basis / p).let { v -> Candle(c.t, v, v, v, v, c.volume) } }
    }

    // Kennwerte einer Reihe: groesster Rueckgang vom Hoch (Prozent, negativ) und die Rendite pro Jahr (Prozent) ueber alle rollierenden
    // 10-Jahres-Fenster, Median und schwaechstes Fenster. Jeder Wert null, wo die Reihe nicht reicht (Fenster ab MIN_FENSTER Starttagen).
    class Kennwerte(val maxRueckgang: Double?, val rendite10Median: Double?, val rendite10Schlecht: Double?)

    const val MIN_FENSTER_10J = 120

    // Preisindex zur Waehrung der Reihe: Dollar mit den US-Verbraucherpreisen, Euro mit denen des Euroraums, sonst keiner
    fun preisindex(waehrung: String?, usa: Kaufkraft.Index?, euro: Kaufkraft.Index?): Kaufkraft.Index? = when (waehrung?.trim()?.uppercase()) {
        "USD" -> usa
        "EUR" -> euro
        else -> null
    }?.takeIf { !it.leer }

    // Kennwerte nominal oder real; real ohne Preisindex zur Waehrung oder ohne Ueberdeckung ist null
    fun kennwerte(reihe: List<Candle>, real: Boolean, waehrung: String?, usa: Kaufkraft.Index?, euro: Kaufkraft.Index?): Kennwerte? {
        if (!real) return kennwerte(reihe)
        val index = preisindex(waehrung, usa, euro) ?: return null
        return real(reihe, index)?.let { kennwerte(it) }
    }

    fun kennwerte(reihe: List<Candle>): Kennwerte {
        val p = reihe.map { it.t to it.close }
        val r = PortfolioBacktest.rueckgang(p)?.tiefe?.times(100.0)
        val h = PortfolioBacktest.haltedauer(p, 10, MIN_FENSTER_10J)
        return Kennwerte(r, h?.median?.times(100.0), h?.min?.times(100.0))
    }

    // Wirft nur etwas ab, wo es Dividenden geben kann: Aktien und ETFs. Krypto, Devisen, Indizes, Rohstoffe und Anleihen
    // bleiben bei ihren Kursen, ohne dass ein Dividendenabruf noetig ist.
    fun traegtDividenden(art: AssetType): Boolean = art == AssetType.STOCK || art == AssetType.ETF
}
