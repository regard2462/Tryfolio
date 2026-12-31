package app.tryfolio.engine

import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.FinderVorlagen.Grenze
import app.tryfolio.engine.FinderVorlagen.Pruefung
import kotlin.math.ceil

// Selection grid in the stock finder (0.78): rules that go beyond the fixed limits of a security and need the whole
// chosen market. Share limits (the cheapest part of the market), „mindestens n von m“ (at least n of m), the n highest or
// lowest securities and the rank sum over several fields. Also the fields from the annual financial statements. Pure calculation.
object FinderRaster {

    // ------------------------------------------------------------ Rank sum

    // a field of the rank sum; oben: the highest value gets rank 1.
    data class Rangfeld(val feld: Feld, val oben: Boolean = true)

    // ranks from 1 (best value); equal values share the middle rank.
    fun percentileRanks(werte: Map<String, Double>, oben: Boolean = true): Map<String, Double> {
        val sortiert = werte.entries.filter { it.value.isFinite() }.sortedBy { if (oben) -it.value else it.value }
        val aus = HashMap<String, Double>(sortiert.size)
        var i = 0
        while (i < sortiert.size) {
            var j = i
            while (j + 1 < sortiert.size && sortiert[j + 1].value == sortiert[i].value) j++
            val rang = (i + j) / 2.0 + 1.0
            for (k in i..j) aus[sortiert[k].key] = rang
            i = j + 1
        }
        return aus
    }

    // sum of the ranks across all series (values per key and whether the highest value is the best). Only
    // keys with a value in every series are counted; the ranks apply among exactly these. The smallest sum is the best.
    fun rankSum(reihen: List<Pair<Map<String, Double>, Boolean>>): Map<String, Double> {
        if (reihen.isEmpty()) return emptyMap()
        val alle = reihen.map { r -> r.first.filterValues { it.isFinite() }.keys }.reduce { a, b -> a intersect b }
        val aus = HashMap<String, Double>(alle.size)
        for ((werte, oben) in reihen) percentileRanks(werte.filterKeys { it in alle }, oben).forEach { (k, r) -> aus[k] = (aus[k] ?: 0.0) + r }
        return aus
    }

    // ------------------------------------------------------------ Share, selection, top

    // a share limit needs at least this many values in the market.
    const val ANTEIL_MIN = 5

    // threshold for the share (0 to 1) of the lowest values, with oben the highest: the last value that still
    // belongs to it. null with fewer than ANTEIL_MIN values.
    fun quantileThreshold(werte: List<Double>, anteil: Double, oben: Boolean = false): Double? {
        val s = werte.filter { it.isFinite() }.sorted()
        if (s.size < ANTEIL_MIN || !(anteil > 0)) return null
        val n = ceil(s.size * anteil - 1e-9).toInt().coerceIn(1, s.size)
        return if (oben) s[s.size - n] else s[n - 1]
    }

    // „Mindestens n von m“: JA as soon as n parts are met; NEIN if that is no longer possible even with the open ones.
    fun minimumMetricCount(teile: List<Pruefung>, n: Int): Pruefung {
        val ja = teile.count { it == Pruefung.JA }
        val offen = teile.count { it == Pruefung.OFFEN }
        return when {
            ja >= n -> Pruefung.JA
            ja + offen < n -> Pruefung.NEIN
            else -> Pruefung.OFFEN
        }
    }

    // the n keys with the highest (oben) or lowest values; on a tie the key decides.
    fun topOf(werte: Map<String, Double>, n: Int, oben: Boolean): Set<String> =
        werte.entries.filter { it.value.isFinite() }
            .sortedWith(compareBy<Map.Entry<String, Double>> { if (oben) -it.value else it.value }.thenBy { it.key })
            .take(n.coerceAtLeast(0)).mapTo(HashSet()) { it.key }

    // catalog industries and Yahoo sectors that a preset excludes.
    fun isExcludedByTemplate(d: Aktienfinder.Daten, v: FinderVorlagen.Vorlage?): Boolean {
        val ohne = v?.ohneBranchen.orEmpty()
        if (ohne.isEmpty()) return false
        if (d.branche in ohne) return true
        if ("BANKEN" in ohne && (d.sektor.isNotBlank() || d.industrie.isNotBlank()) && Qualitaet.isExcludedByTemplate(d.sektor, d.industrie)) return true
        return "VERSORGER" in ohne && d.sektor.lowercase().contains("utilit")
    }

    // Checks all securities of the market against the limits. Fixed limits like FinderVorlagen.pruefen; share limits against the
    // threshold among all securities of the market that fall within the fixed frame of the limit; limits with wahl count
    // together as „mindestens n von m“ (n from the preset, without preset all); limits with spitze finally keep, in
    // their order, only the n best of the certainly matching securities. As long as values are missing, thresholds and top are provisional.
    fun verify(liste: List<Aktienfinder.Daten>, grenzen: List<Grenze>, v: FinderVorlagen.Vorlage?, jetzt: Long = System.currentTimeMillis()): Map<String, Pruefung> {
        val aus = HashMap<String, Pruefung>(liste.size)
        val dabei = ArrayList<Aktienfinder.Daten>(liste.size)
        for (d in liste) if (isExcludedByTemplate(d, v)) aus[d.symbol] = Pruefung.NEIN else dabei += d
        val schwellen = HashMap<Grenze, Double?>()
        val vollstaendig = HashMap<Grenze, Boolean>()
        for (g in grenzen) {
            val a = g.anteil ?: continue
            schwellen[g] = quantileThreshold(dabei.mapNotNull { FinderVorlagen.valueFor(it, g.feld, jetzt) }.filter { g.fitsTo(it) }, a, g.oben)
            vollstaendig[g] = dabei.all { FinderVorlagen.isStageLoaded(it, g.feld.stufe) }
        }
        fun evaluateCheck(d: Aktienfinder.Daten, g: Grenze): Pruefung {
            val w = FinderVorlagen.valueFor(d, g.feld, jetzt)
            val da = FinderVorlagen.isStageLoaded(d, g.feld.stufe)
            if (w == null) {
                // without a reported short position a pure upper limit counts as met (like FinderVorlagen.pruefen)
                if (g.feld == Feld.LEER && g.min == null && g.anteil == null && g.spitze == 0 && da) return Pruefung.JA
                return if (da) Pruefung.NEIN else Pruefung.OFFEN
            }
            if (!g.fitsTo(w)) return Pruefung.NEIN
            if (g.anteil == null) return Pruefung.JA
            val s = schwellen[g] ?: return if (vollstaendig[g] == true) Pruefung.NEIN else Pruefung.OFFEN
            return if (if (g.oben) w >= s else w <= s) Pruefung.JA else Pruefung.NEIN
        }
        val pflicht = grenzen.filter { !it.wahl }
        val wahl = grenzen.filter { it.wahl }
        val n = (v?.mindestens?.takeIf { it > 0 } ?: wahl.size).coerceAtMost(wahl.size)
        for (d in dabei) {
            var offen = false
            var nein = false
            for (g in pflicht) {
                when (evaluateCheck(d, g)) {
                    Pruefung.NEIN -> nein = true
                    Pruefung.OFFEN -> offen = true
                    Pruefung.JA -> {}
                }
                if (nein) break
            }
            if (!nein && n > 0) when (minimumMetricCount(wahl.map { evaluateCheck(d, it) }, n)) {
                Pruefung.NEIN -> nein = true
                Pruefung.OFFEN -> offen = true
                Pruefung.JA -> {}
            }
            aus[d.symbol] = if (nein) Pruefung.NEIN else if (offen) Pruefung.OFFEN else Pruefung.JA
        }
        for (g in grenzen) {
            if (g.spitze <= 0) continue
            val sicher = dabei.filter { aus[it.symbol] == Pruefung.JA }
            val bleibt = topOf(sicher.mapNotNull { d -> FinderVorlagen.valueFor(d, g.feld, jetzt)?.let { d.symbol to it } }.toMap(), g.spitze, g.oben)
            for (d in sicher) if (d.symbol !in bleibt) aus[d.symbol] = Pruefung.NEIN
            // open securities stay open only as long as they can still get into the n best: if the top is full,
            // it needs a known value better than the weakest of the top.
            if (bleibt.size < g.spitze) continue
            val grenzwert = sicher.filter { it.symbol in bleibt }.mapNotNull { FinderVorlagen.valueFor(it, g.feld, jetzt) }
                .let { if (g.oben) it.minOrNull() else it.maxOrNull() } ?: continue
            for (d in dabei) if (aus[d.symbol] == Pruefung.OFFEN) {
                val w = FinderVorlagen.valueFor(d, g.feld, jetzt)
                if (w == null || !(if (g.oben) w > grenzwert else w < grenzwert)) aus[d.symbol] = Pruefung.NEIN
            }
        }
        return aus
    }

    // ------------------------------------------------------------ Fields from the annual financial statements

    // the last fiscal year must not be older, otherwise there are no fields (Yahoo no longer updates the company).
    const val FRISCH_TAGE = 800L

    // years for the average earnings in the Graham P/E.
    const val SCHNITT_JAHRE = 3

    private const val TAG_MS = 86_400_000L
    private const val LUECKE_TAGE = 400L

    // fields of the presets from the annual financial statements (oldest first, amounts in the reporting currency).
    // boersenwert: market value in the reporting currency. jeEuro: units of the reporting currency per euro, for revenue in
    // euros. mitNeuenFeldern: the fetch requested property, plant and equipment, debt and cash; only then does missing debt count
    // as zero (Yahoo lists debt-free companies without the item). If any other input is missing, the field is missing.
    fun balanceSheetValues(jahre: List<Qualitaet.Jahr>, boersenwert: Double?, jeEuro: Double?, mitNeuenFeldern: Boolean, jetzt: Long = System.currentTimeMillis()): Map<Feld, Double> {
        val j = jahre.lastOrNull() ?: return emptyMap()
        val ende = Historie078.dateOf(j.ende) ?: return emptyMap()
        if (jetzt / TAG_MS - ende > FRISCH_TAGE) return emptyMap()
        val aus = HashMap<Feld, Double>()
        fun setValueOf(f: Feld, v: Double?) { if (v != null && v.isFinite()) aus[f] = v }
        val mv = boersenwert?.takeIf { it > 0 && it.isFinite() }
        val umsatz = j.umsatz?.takeIf { it > 0 }
        if (umsatz != null) {
            if (jeEuro != null && jeEuro > 0) setValueOf(Feld.UMSATZ, umsatz / jeEuro)
            j.nettogewinn?.let { setValueOf(Feld.MARGE, it / umsatz * 100.0) }
            if (mv != null) setValueOf(Feld.KUV, mv / umsatz)
        }
        if (mv != null) {
            // average earnings of the last three contiguous fiscal years; only for a positive average
            val letzte = jahre.takeLast(SCHNITT_JAHRE)
            val tage = letzte.map { Historie078.dateOf(it.ende) }
            val gewinne = letzte.mapNotNull { it.nettogewinn }
            val zusammen = tage.all { it != null } && tage.filterNotNull().zipWithNext().all { (a, b) -> b - a in 1..LUECKE_TAGE }
            if (letzte.size == SCHNITT_JAHRE && gewinne.size == SCHNITT_JAHRE && zusammen) {
                val schnitt = gewinne.average()
                if (schnitt > 0) setValueOf(Feld.KGV_SCHNITT3, (mv / schnitt).takeIf { it < 1000 })
            }
            val umlauf = j.umlaufvermoegen
            val verbindlichkeiten = j.verbindlichkeiten
            if (umlauf != null && verbindlichkeiten != null) setValueOf(Feld.NETTO_UMLAUF, (umlauf - verbindlichkeiten) / mv * 100.0)
            (j.cashflowLaufend ?: j.cashflow)?.takeIf { it > 0 }?.let { setValueOf(Feld.KCF, mv / it) }
            (j.freierCashflowLaufend ?: j.freierCashflow)?.takeIf { it > 0 }?.let { setValueOf(Feld.KFCF, mv / it) }
        }
        val ebit = j.ebit
        if (ebit != null && mitNeuenFeldern) {
            // earnings yield: EBIT divided by enterprise value (market value plus debt minus cash)
            val kasse = j.kasse
            if (mv != null && kasse != null && j.bilanzsumme != null) {
                val ev = mv + (j.gesamtschulden ?: 0.0) - kasse
                if (ev > 0) setValueOf(Feld.GEWINNRENDITE, ebit / ev * 100.0)
            }
            // return on capital: EBIT divided by net working capital plus property, plant and equipment
            val netto = netWorkingCapitalExCash(j)
            val anlagen = j.sachanlagen
            if (netto != null && anlagen != null) {
                val kapital = netto + anlagen
                if (kapital > 0) setValueOf(Feld.KAPITALRENDITE, ebit / kapital * 100.0)
            }
        }
        return aus
    }

    // [0.90] share of cash (including short-term investments) that is removed from net working capital as excess.
    // Greenblatt, The Little Book That Beats the Market (2005): excess cash and interest-bearing short-term debt do not count toward
    // operating working capital. The book does not say how much cash the business needs; Yahoo does not separate it. So all of it counts as
    // excess (1.0). A value below 1.0 would be an estimate of our own.
    const val KASSE_UEBERSCHUSS = 1.0

    // Net working capital per Greenblatt: (current assets minus short-term debt) minus excess cash plus short-term
    // financial debt (interest-bearing, hence not operating), never below zero (customers pay in advance, which ties up no capital).
    // null without cash or without current assets and short-term debt.
    fun netWorkingCapitalExCash(j: Qualitaet.Jahr): Double? {
        val umlauf = j.umlaufvermoegen?.takeIf { it.isFinite() } ?: return null
        val kurz = j.kurzfristSchulden?.takeIf { it.isFinite() } ?: return null
        val kasse = j.kasse?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val finanz = j.kurzfristFinanzschulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        return (umlauf - kurz - KASSE_UEBERSCHUSS * kasse + finanz).coerceAtLeast(0.0)
    }

    // Magic formula per Greenblatt from the last fiscal year: earnings yield (EBIT divided by enterprise value) and
    // return on capital (EBIT divided by net working capital plus property, plant and equipment), both in percent; null if one is missing.
    fun magicFormula(jahre: List<Qualitaet.Jahr>, boersenwert: Double?, jetzt: Long = System.currentTimeMillis()): Pair<Double, Double>? {
        val w = balanceSheetValues(jahre, boersenwert, null, true, jetzt)
        val gewinn = w[Feld.GEWINNRENDITE] ?: return null
        val kapital = w[Feld.KAPITALRENDITE] ?: return null
        return gewinn to kapital
    }
}
