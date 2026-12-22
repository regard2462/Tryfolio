package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte

// "Auf einen Blick" at the top of the short overview of the export: what speaks for and against, from the numbers the export shows anyway
// (balance sheet quality, valuation, analysts, insiders, dividend, models, balance sheet, country, crises). At most four points per side,
// each with its number; if the basis is missing, the point is omitted. It is not a recommendation: the rating comes from the
// valuation models (ExportDaten.urteil), the footer "Keine Anlageberatung" stands next to it.
object ExportSchnellblick {
    const val MAX_PUNKTE = 4

    class Ergebnis(val pro: List<String>, val kontra: List<String>) {
        val leer: Boolean get() = pro.isEmpty() && kontra.isEmpty()
    }

    // a point with weight (stronger first) and finished text
    private class Punkt(val gewicht: Double, val text: String)

    // points of the scale by weight, at most MAX_PUNKTE per side. The price decline (over 25 % against the high of the last 12 months) is added
    // as a counterpoint if the scale does not already name it; analyst targets carry the note if they may be outdated.
    internal fun resultFromScale(d: ExportDaten, de: Boolean, w: ExportDaten.WaageDaten): Ergebnis {
        fun t(key: String, vararg x: String) = ExportTexte.text(de, key, x.toList())
        val veraltet = ExportBericht.areTargetsStale(d)
        fun text(p: ExportDaten.WaagePunkt) =
            if (veraltet && p.schluessel.startsWith("ANALYSTEN_POSITIV")) p.text + " (" + t("pk.veraltetZusatz") + ")" else p.text
        // the main reason of the verdict (price against the median of the models) comes first in Dafuer or Dagegen
        val median = medianScalePoint(d, de)
        val pro = (listOfNotNull(median?.takeIf { it.first }?.second) + w.punkte.filter { it.dafuer }.sortedByDescending { it.gewicht }.map { text(it) }).take(MAX_PUNKTE)
        val kontra = ArrayList<String>((listOfNotNull(median?.takeIf { !it.first }?.second) + w.punkte.filter { !it.dafuer }.sortedByDescending { it.gewicht }.map { text(it) }).take(MAX_PUNKTE))
        val rueck = ExportBericht.declineFromHigh(d)?.takeIf { it <= ExportBericht.RUECKGANG_STARK }
        val schonDa = w.punkte.any { !it.dafuer && it.schluessel == "WEIT_UNTER_HOCH" }
        if (rueck != null && !schonDa) {
            val extra = t("pk.kursrueckgang", ExportFormat.shareOf(-rueck, 0, de))
            if (kontra.size >= MAX_PUNKTE) kontra[MAX_PUNKTE - 1] = extra else kontra += extra
        }
        return Ergebnis(pro, kontra)
    }

    // Distance of the price from the median of the models from which it is a point for or against, as fractions. The same limits as in the rating: a price above the
    // median is the normal case (Bewertungsmodelle.USUAL_ABOVE) and speaks against the stock only from where it can count as overvalued.
    private const val MODELS_PRO_FROM = Bewertungsmodelle.KAUFEN_AB / 100.0
    private const val MODELS_CONTRA_FROM = -Bewertungsmodelle.SPANNE_MARGE_MIN / 100.0

    // point from the distance to the median of the models: (for yes/no, text); null without a sound verdict or for a usual distance
    internal fun medianScalePoint(d: ExportDaten, de: Boolean): Pair<Boolean, String>? {
        val u = d.urteil?.takeIf { it.einstufung.isNotBlank() } ?: return null
        val s = u.sicherheitsmarge?.takeIf { it.isFinite() } ?: return null
        return if (s >= MODELS_PRO_FROM) true to ExportTexte.text(de, "pk.modellePro", listOf(ExportFormat.smartShare(s, de)))
        else if (s <= MODELS_CONTRA_FROM) false to ExportTexte.text(de, "pk.modelleKontra", listOf(ExportFormat.smartShare(-s, de)))
        else null
    }

    fun calculate(d: ExportDaten, de: Boolean): Ergebnis {
        fun t(key: String, vararg w: String) = ExportTexte.text(de, key, w.toList())
        fun numberFrom(v: Double, nk: Int = 1) = ExportFormat.numberFrom(v, nk, de)
        fun percentOf(v: Double, nk: Int = 0) = ExportFormat.percentOf(v, nk, de)
        // the list follows the scale: the highest-weighted points per side; a current sharp price decline is included
        val waage = d.waage?.takeIf { it.punkte.isNotEmpty() }
        if (waage != null) return resultFromScale(d, de, waage)
        val pro = ArrayList<Punkt>()
        val kontra = ArrayList<Punkt>()

        // balance sheet quality: Piotroski (0 to 9) and Altman Z
        d.piotroski?.takeIf { it.geprueft >= 6 }?.let { p ->
            val von = p.geprueft.toString()
            if (p.score >= 7) pro += Punkt(p.score / 9.0, t("pk.piotroskiPro", p.score.toString(), von))
            else if (p.score <= 3) kontra += Punkt((9 - p.score) / 9.0, t("pk.piotroskiKontra", p.score.toString(), von))
        }
        d.altman?.let { a ->
            when (a.zone) {
                Qualitaet.Zone.SICHER -> pro += Punkt(0.8, t("pk.altmanPro", numberFrom(a.z, 2)))
                Qualitaet.Zone.GEFAEHRDET -> kontra += Punkt(1.0, t("pk.altmanKontra", numberFrom(a.z, 2)))
                Qualitaet.Zone.GRAU -> {}
            }
        }
        // valuation against the industry
        val m = d.multiplikatoren
        val kgv = m?.kgv?.takeIf { it > 0.0 && it.isFinite() }
        val branche = m?.brancheKgv?.takeIf { it > 0.0 && it.isFinite() && !Qualitaet.isExcludedByTemplate(d.sektor, d.branche) && Damodaran.noVerdictReason(it, d.land) == null }
        if (kgv != null && branche != null) {
            // the same threshold as the page's card (Damodaran.vergleich): cheaper or more expensive from a 10 percent difference
            when (Damodaran.comparisonOf(kgv, branche)?.lage) {
                Damodaran.Lage.GUENSTIGER -> pro += Punkt(1.0 - kgv / branche, t("pk.kgvPro", numberFrom(kgv), numberFrom(branche)))
                Damodaran.Lage.TEURER -> kontra += Punkt(kgv / branche - 1.0, t("pk.kgvKontra", numberFrom(kgv), numberFrom(branche)))
                else -> {}
            }
        }
        // models: margin of safety
        d.urteil?.sicherheitsmarge?.let { s ->
            // the same number as the margin of safety in the verdict box: distance of the price from the median of the models, in percent of the median
            if (s >= MODELS_PRO_FROM) pro += Punkt(s, t("pk.modellePro", ExportFormat.smartShare(s, de)))
            else if (s <= MODELS_CONTRA_FROM) kontra += Punkt(-s, t("pk.modelleKontra", ExportFormat.smartShare(-s, de)))
        }
        // analysts: grade and mean target against the price
        d.analysten?.takeIf { it.anzahl >= 5 }?.let { a ->
            val note = a.note?.takeIf { it in 1.0..5.0 }
            val abstand = if (a.zielMittel != null && d.kurs != null && d.kurs > 0.0) a.zielMittel / d.kurs - 1.0 else null
            if (note != null && note <= 2.2 && (abstand == null || abstand > 0.0)) pro += Punkt(0.7, t("pk.analystenPro", numberFrom(note), a.anzahl.toString()))
            else if (note != null && note >= 3.5) kontra += Punkt(0.7, t("pk.analystenKontra", numberFrom(note), a.anzahl.toString()))
            if (abstand != null && abstand >= 0.15) pro += Punkt(abstand, t(if (ExportBericht.areTargetsStale(d)) "pk.zielProAlt" else "pk.zielPro", ExportFormat.shareOf(abstand, 0, de)))
            else if (abstand != null && abstand <= -0.05) kontra += Punkt(-abstand, t("pk.zielKontra", ExportFormat.shareOf(-abstand, 0, de)))
        }
        // insiders: purchases against sales
        if (d.insider.isNotEmpty()) {
            val k = d.insider.count { it.kauf }
            val v = d.insider.size - k
            if (k > v) pro += Punkt(0.6, t("pk.insiderPro", k.toString(), v.toString()))
            else if (v >= 3 && v >= 2 * k) {
                val z = ExportBericht.insiderCounts(d, de)
                val meld = ExportBericht.filingCountText(v, de)
                val pers = ExportBericht.personCountText(z.personenVerkauf, de)
                kontra += Punkt(0.5, if (z.groessterVerkauf.isBlank()) t("pk.insiderKontraOhne", k.toString(), meld, pers) else t("pk.insiderKontra", k.toString(), meld, pers, z.groessterVerkauf))
            }
        }
        // Dividend
        // A dividend is a plus point only if earnings and free cash flow support it: with a payout above
        // 100 % of earnings it is a counterpoint, with negative free cash flow the plus point is dropped
        ExportBericht.dividendDisplay(d)?.let { dv ->
            val quote = dv.quote
            val fcf = d.jahre.lastOrNull { it.freierCashflow != null }?.freierCashflow
            if (quote != null && quote > 100.0) kontra += Punkt(0.8, t("pk.dividendeKontra", percentOf(quote, 0)))
            else if (fcf == null || fcf >= 0.0) dv.rendite?.takeIf { it >= 3.0 }?.let { pro += Punkt(it / 10.0, t("pk.dividendePro", percentOf(it, 1))) }
        }
        // balance sheet: equity ratio from total assets and liabilities
        ExportBericht.balanceScale(d)?.takeIf { !Qualitaet.isExcludedByTemplate(d.sektor, d.branche) }?.let { w ->
            if (w.summe > 0.0) {
                val quote = 1.0 - w.verbindlichkeiten / w.summe
                if (quote >= 0.40) pro += Punkt(quote, t("pk.eigenkapitalPro", percentOf(quote * 100.0)))
                else if (quote in 0.0..0.15) kontra += Punkt(1.0 - quote, t("pk.eigenkapitalKontra", percentOf(quote * 100.0)))
            }
        }
        // revenue in the last year
        val ums = d.jahre.mapNotNull { it.umsatz }.takeIf { it.size >= 2 }
        if (ums != null && ums[ums.size - 2] > 0.0) {
            val g = ums.last() / ums[ums.size - 2] - 1.0
            if (g >= 0.08) pro += Punkt(g, t("pk.umsatzPro", percentOf(g * 100.0)))
            else if (g <= -0.05) kontra += Punkt(-g, t("pk.umsatzKontra", percentOf(-g * 100.0)))
        }
        // country and earlier crises
        d.landRisiko?.punkte?.let { p ->
            if (p >= 60.0) pro += Punkt(0.3, t("pk.landPro", numberFrom(p, 0)))
            else if (p < 40.0) kontra += Punkt(0.6, t("pk.landKontra", numberFrom(p, 0)))
        }
        d.szenarien?.krisen?.mapNotNull { it.aktie }?.minOrNull()?.takeIf { it <= -0.40 }?.let {
            kontra += Punkt(-it, t("pk.krisenKontra", ExportFormat.shareOf(-it, 0, de)))
        }
        // valuation without industry comparison: very high P/E
        if (kgv != null && branche == null && kgv >= 40.0) kontra += Punkt(0.4, t("pk.kgvHoch", numberFrom(kgv)))

        fun selectionOf(l: List<Punkt>) = l.sortedByDescending { it.gewicht }.take(MAX_PUNKTE).map { it.text }
        return Ergebnis(selectionOf(pro), selectionOf(kontra))
    }
}
