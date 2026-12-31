package app.tryfolio.engine

// Block „Signale“ at the top of the security page (0.81): per source one line with its classification in a common
// color scale. Nothing is recalculated here: every source delivers its existing result, this file only assigns it
// to one of three states (green, yellow, red). There is no overall verdict; if the states diverge, there is only
// the sentence that the signals contradict each other.
object SignalUeberblick {
    enum class Quelle { MODELLE, ANALYSTEN, LEVERMANN, INSIDER, WAAGE }

    // POSITIV green, GEMISCHT yellow (balanced, medium), NEGATIV red
    enum class Lage { POSITIV, GEMISCHT, NEGATIV }

    class Zeile(val quelle: Quelle, val lage: Lage)

    // At least two sources: a single line would only repeat the section it leads to.
    const val MIN_ZEILEN = 2

    fun showIt(zeilen: List<Zeile>): Boolean = zeilen.size >= MIN_ZEILEN

    // Contradiction: at least one source positive and at least one negative. Yellow lines contradict nothing.
    fun hasContradiction(zeilen: List<Zeile>): Boolean =
        zeilen.any { it.lage == Lage.POSITIV } && zeilen.any { it.lage == Lage.NEGATIV }

    fun modelsOf(einordnung: Bewertungsmodelle.Einordnung?): Lage? = when (einordnung) {
        Bewertungsmodelle.Einordnung.UNTERBEWERTET -> Lage.POSITIV
        Bewertungsmodelle.Einordnung.FAIR -> Lage.GEMISCHT
        Bewertungsmodelle.Einordnung.UEBERBEWERTET -> Lage.NEGATIV
        null -> null
    }

    // Direction of the recommendation (1 buy, 0 hold, -1 sell, see AnalystenAnzeige.richtung); without the number of
    // assessments or without a level no line.
    fun analystSituation(richtung: Int?, anzahl: Int): Lage? = when {
        anzahl <= 0 || richtung == null -> null
        richtung > 0 -> Lage.POSITIV
        richtung < 0 -> Lage.NEGATIV
        else -> Lage.GEMISCHT
    }

    fun levermannSituation(ampel: Bewertungsblick.Ampel?): Lage? = when (ampel) {
        Bewertungsblick.Ampel.GRUEN -> Lage.POSITIV
        Bewertungsblick.Ampel.GELB -> Lage.GEMISCHT
        Bewertungsblick.Ampel.ROT -> Lage.NEGATIV
        null -> null
    }

    fun insider(stufe: InsiderTrend.Stufe): Lage = when (stufe) {
        InsiderTrend.Stufe.KLAR_KAUFEND, InsiderTrend.Stufe.EHER_KAUFEND -> Lage.POSITIV
        InsiderTrend.Stufe.GEMISCHT -> Lage.GEMISCHT
        InsiderTrend.Stufe.KLAR_VERKAUFEND, InsiderTrend.Stufe.EHER_VERKAUFEND -> Lage.NEGATIV
    }

    // A single person is not a „klares“ (clear) picture: with only one buyer or seller the level in the overview stays at „eher“ (rather).
    fun insiderLevel(stufe: InsiderTrend.Stufe, personen: Int): InsiderTrend.Stufe =
        if (personen >= 2) stufe else when (stufe) {
            InsiderTrend.Stufe.KLAR_VERKAUFEND -> InsiderTrend.Stufe.EHER_VERKAUFEND
            InsiderTrend.Stufe.KLAR_KAUFEND -> InsiderTrend.Stufe.EHER_KAUFEND
            else -> stufe
        }

    fun balanceScale(stufe: BullBear.Stufe): Lage = when (stufe) {
        BullBear.Stufe.KLAR_DAFUER, BullBear.Stufe.EHER_DAFUER -> Lage.POSITIV
        BullBear.Stufe.AUSGEWOGEN -> Lage.GEMISCHT
        BullBear.Stufe.EHER_DAGEGEN, BullBear.Stufe.KLAR_DAGEGEN -> Lage.NEGATIV
    }
}
