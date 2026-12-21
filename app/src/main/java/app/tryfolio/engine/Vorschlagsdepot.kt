package app.tryfolio.engine

import kotlin.math.max

// Suggested portfolio of individual stocks (0.77): fixed, traceable selection from the securities of the chosen market.
// Admitted are securities with a high total score, a non-negative scale (without scale: no area clearly in the minus) and
// at least a narrow market power. For diversification at most two securities per sector and upper limits per sector and country;
// weighting is by score with a cap per security. Pure calculation.
object Vorschlagsdepot {

    // Minimum score, number of securities, limits of the diversification
    const val MIN_PUNKTE = 60.0
    const val MAX_WERTE = 20
    const val JE_BRANCHE = 2
    const val JE_SEKTOR = 5
    const val JE_LAND = 8

    // Cap per security; with fewer than thirteen securities it is not enough for 100 %, then the equal share applies.
    const val DECKEL = 0.08

    // Without a scale no area with data may be below this score.
    const val MINDEST_BEREICH = 35.0

    private val PRUEF_BEREICHE = listOf(Aktienfinder.Bereich.BEWERTUNG, Aktienfinder.Bereich.QUALITAET, Aktienfinder.Bereich.ANALYSTEN, Aktienfinder.Bereich.TREND)

    enum class Sektor { TECHNOLOGIE, GESUNDHEIT, FINANZEN, INDUSTRIE, KONSUM_ZYKLISCH, KONSUM_BASIS, ENERGIE, ROHSTOFFE, VERSORGER, IMMOBILIEN, KOMMUNIKATION }

    // Sector of the catalogue industries; null for unknown keys.
    fun sectorBubble(branche: String): Sektor? = when (branche) {
        "SOFTWARE", "HALBLEITER", "COMPUTER", "ELEKTRO" -> Sektor.TECHNOLOGIE
        "GESUNDHEIT", "PHARMA", "BIOTECH" -> Sektor.GESUNDHEIT
        "BANKEN", "VERSICHERUNG", "HOLDINGS" -> Sektor.FINANZEN
        "MASCHINEN", "BAU", "LUFTFAHRT", "VERKEHR", "DIENSTLEISTUNGEN" -> Sektor.INDUSTRIE
        "FAHRZEUGE", "EINZELHANDEL", "TEXTIL", "GASTGEWERBE", "KONSUM" -> Sektor.KONSUM_ZYKLISCH
        "NAHRUNG", "ALKOHOL_TABAK", "HANDEL" -> Sektor.KONSUM_BASIS
        "OEL_GAS" -> Sektor.ENERGIE
        "BERGBAU", "CHEMIE", "FORST" -> Sektor.ROHSTOFFE
        "VERSORGER", "UMWELT" -> Sektor.VERSORGER
        "IMMOBILIEN" -> Sektor.IMMOBILIEN
        "TELEKOM", "MEDIEN" -> Sektor.KOMMUNIKATION
        else -> null
    }

    class Eintrag(val ergebnis: Aktienfinder.Ergebnis, val sektor: Sektor, val gewicht: Double, val waage: Int?)

    class Depot(val eintraege: List<Eintrag>, val zugelassen: Int) {
        val sektoren: List<Pair<Sektor, Double>> = eintraege.groupBy { it.sektor }.map { (s, l) -> s to l.sumOf { it.gewicht } }.sortedByDescending { it.second }
        val laender: List<Pair<String, Double>> = eintraege.groupBy { it.ergebnis.daten.land }.map { (c, l) -> c to l.sumOf { it.gewicht } }.sortedByDescending { it.second }
        val branchen: Int = eintraege.map { it.ergebnis.daten.branche }.distinct().size
    }

    // Scale of the security where the data support it.
    private fun balanceScale(d: Aktienfinder.Daten, jetzt: Long): Int? = FinderVorlagen.valueFor(d, FinderVorlagen.Feld.WAAGE, jetzt)?.let { Math.round(it).toInt() }

    // Whether the security meets the fixed conditions (without diversification).
    fun isSuitable(e: Aktienfinder.Ergebnis, jetzt: Long): Boolean {
        val d = e.daten
        if (e.gesamt < MIN_PUNKTE || sectorBubble(d.branche) == null) return false
        val stufe = d.marktmacht?.stufe
        if (stufe != Marktmacht.Stufe.HOCH && stufe != Marktmacht.Stufe.MITTEL) return false
        val w = balanceScale(d, jetzt)
        return if (w != null) w >= 0 else PRUEF_BEREICHE.all { b -> (e.bereiche[b] ?: 100.0) >= MINDEST_BEREICH }
    }

    // Shares by score, each at most deckel (at least the equal share); sum 1.
    fun weightsOf(punkte: List<Double>, deckel: Double = DECKEL): List<Double> {
        val n = punkte.size
        if (n == 0) return emptyList()
        val grenze = max(deckel, 1.0 / n)
        val fest = BooleanArray(n)
        val w = DoubleArray(n)
        while (true) {
            val frei = (0 until n).filter { !fest[it] }
            if (frei.isEmpty()) break
            val rest = 1.0 - (0 until n).filter { fest[it] }.sumOf { w[it] }
            val summe = frei.sumOf { punkte[it].coerceAtLeast(1.0) }
            var neu = false
            for (i in frei) {
                w[i] = rest * punkte[i].coerceAtLeast(1.0) / summe
                if (w[i] > grenze + 1e-12) { fest[i] = true; w[i] = grenze; neu = true }
            }
            if (!neu) break
        }
        return w.toList()
    }

    // Assembles the portfolio: the best of the admitted securities as long as industry, sector and country still have room.
    // The upper limit per country only applies if the admitted ones come from at least three countries (a market from one
    // country would otherwise never have enough securities).
    fun assembleExamples(liste: List<Aktienfinder.Ergebnis>, jetzt: Long = System.currentTimeMillis()): Depot {
        val zugelassen = liste.filter { isSuitable(it, jetzt) }
            .sortedWith(compareByDescending<Aktienfinder.Ergebnis> { it.gesamt }.thenBy { it.symbol })
        val mitLandgrenze = zugelassen.map { it.daten.land }.distinct().size >= 3
        val je = ArrayList<Aktienfinder.Ergebnis>()
        val branche = HashMap<String, Int>()
        val sektor = HashMap<Sektor, Int>()
        val land = HashMap<String, Int>()
        for (e in zugelassen) {
            if (je.size >= MAX_WERTE) break
            val d = e.daten
            val s = sectorBubble(d.branche) ?: continue
            if ((branche[d.branche] ?: 0) >= JE_BRANCHE || (sektor[s] ?: 0) >= JE_SEKTOR) continue
            if (mitLandgrenze && (land[d.land] ?: 0) >= JE_LAND) continue
            je += e
            branche.merge(d.branche, 1, Int::plus)
            sektor.merge(s, 1, Int::plus)
            land.merge(d.land, 1, Int::plus)
        }
        val w = weightsOf(je.map { it.gesamt })
        return Depot(je.mapIndexed { i, e -> Eintrag(e, sectorBubble(e.daten.branche)!!, w[i], balanceScale(e.daten, jetzt)) }, zugelassen.size)
    }
}
