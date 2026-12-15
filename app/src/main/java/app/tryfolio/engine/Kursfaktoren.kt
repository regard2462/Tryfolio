package app.tryfolio.engine

import app.tryfolio.data.Candle

// [0.83] Was bewegt den Kurs: Beta eines Werts gegen Leitindex, Zinsen (10-jaehrige Rendite), Dollar und Ölpreis aus den
// Tagesrenditen der letzten zwei Jahre. Je Faktor eine eigene einfache Regression (kleinste Quadrate mit
// Achsenabschnitt), R² dazu als Aussagekraft. Gleiche Boersentage: Beide Reihen werden auf die gemeinsamen Tage
// gelegt, die Rendite laeuft von gemeinsamem Tag zu gemeinsamem Tag. Ohne mindestens MIN_TAGE gemeinsame Renditen oder bei
// einer konstanten Reihe gibt es kein Ergebnis. Rechenergebnis aus der Vergangenheit, keine Vorhersage.
// Grenze: Schliessen Boerse und Faktor zu verschiedenen Zeiten (Europa gegen US-Zinsen), faellt das Beta eher zu klein
// aus (siehe Aktienkennzahlen, dort deshalb Wochenkurse).
object Kursfaktoren {
    enum class Faktor(val differenz: Boolean) {
        // differenz: Aenderung in Prozentpunkten statt Rendite (Zinsen)
        INDEX(false), ZINS(true), DOLLAR(false), OEL(false);

        // Reihe bei Yahoo; INDEX hat je Boerse ein eigenes Kuerzel
        val symbol: String? get() = when (this) { INDEX -> null; ZINS -> "^TNX"; DOLLAR -> "DX-Y.NYB"; OEL -> "CL=F" }
    }

    // beta: Steigung der Rendite des Werts je Rendite des Faktors (Zinsen: je Prozentpunkt, als Anteil)
    class Beta(val faktor: Faktor, val beta: Double, val r2: Double, val renditen: Int, val von: Long, val bis: Long)

    class Ergebnis(val betas: List<Beta>, val index: String) {
        fun von(f: Faktor): Beta? = betas.firstOrNull { it.faktor == f }
    }

    const val MIN_TAGE = 250
    const val FENSTER_TAGE = 730

    // Welche Faktoren fuer eine Art sinnvoll sind: Aktien alle vier, ETFs und Krypto nur Index und Dollar
    fun faktorenFuer(aktie: Boolean): List<Faktor> = if (aktie) Faktor.entries else listOf(Faktor.INDEX, Faktor.DOLLAR)

    private fun tage(k: List<Candle>, nurPositiv: Boolean): Map<Long, Double> {
        val m = HashMap<Long, Double>()
        for (c in k.sortedBy { it.t }) {
            if (!c.close.isFinite() || (nurPositiv && c.close <= 0.0)) continue
            m[Tagesrueckblick.kerzenTag(c.t)] = c.close
        }
        return m
    }

    // Einzelne Regression; null bei zu wenig gemeinsamen Tagen oder konstanter Reihe
    fun beta(wert: List<Candle>, reihe: List<Candle>, faktor: Faktor): Beta? {
        val w = tage(wert, true)
        val f = tage(reihe, !faktor.differenz)
        val gemeinsam = w.keys.intersect(f.keys).sorted()
        if (gemeinsam.isEmpty()) return null
        val ab = gemeinsam.last() - FENSTER_TAGE
        val tg = gemeinsam.filter { it >= ab }
        val n = tg.size - 1
        if (n < MIN_TAGE) return null
        val y = DoubleArray(n) { w.getValue(tg[it + 1]) / w.getValue(tg[it]) - 1.0 }
        val x = DoubleArray(n) { if (faktor.differenz) f.getValue(tg[it + 1]) - f.getValue(tg[it]) else f.getValue(tg[it + 1]) / f.getValue(tg[it]) - 1.0 }
        val mx = x.average(); val my = y.average()
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        for (i in 0 until n) {
            sxx += (x[i] - mx) * (x[i] - mx); syy += (y[i] - my) * (y[i] - my); sxy += (x[i] - mx) * (y[i] - my)
        }
        if (sxx <= 1e-18 || syy <= 1e-18) return null
        val b = sxy / sxx
        val r2 = (sxy * sxy / (sxx * syy)).coerceIn(0.0, 1.0)
        if (!b.isFinite()) return null
        return Beta(faktor, b, r2, n, tg.first(), tg.last())
    }

    // Alle Faktoren mit Reihe; null, wenn keiner ein Ergebnis hat
    fun rechnen(wert: List<Candle>, reihen: Map<Faktor, List<Candle>>, indexName: String): Ergebnis? {
        val liste = Faktor.entries.mapNotNull { f -> reihen[f]?.let { beta(wert, it, f) } }
        return if (liste.isEmpty()) null else Ergebnis(liste, indexName)
    }

    // Aussagekraft in Worten: unter 0,10 schwach, ab 0,30 deutlich
    enum class Kraft { SCHWACH, MITTEL, DEUTLICH }

    fun kraft(r2: Double): Kraft = when {
        r2 >= 0.30 -> Kraft.DEUTLICH
        r2 >= 0.10 -> Kraft.MITTEL
        else -> Kraft.SCHWACH
    }

    // Wirkung als Prozent je 1 Prozent Bewegung des Faktors (Zinsen: je Prozentpunkt)
    fun wirkungProzent(b: Beta): Double = if (b.faktor.differenz) b.beta * 100.0 else b.beta
}
