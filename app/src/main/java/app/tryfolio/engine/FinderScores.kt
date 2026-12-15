package app.tryfolio.engine

// Weitere Scores im Aktienfinder: Warnzeichen mit Abzug auf die Punktzahl und Sortierwerte der Einzelscores.
// Alle Rechnungen stehen schon in der App (Qualitaet, Beneish, Levermann, Bewertungsmodelle); hier werden nur ihre Ergebnisse
// je Aktie gesammelt, bewertet und fuer die Sortierung vergleichbar gemacht. Reine Rechnung.
object FinderScores {

    // Warnzeichen mit Abzug in Punkten auf die Gesamtpunktzahl (0 bis 100). Eine Zone, ein Wert oder eine Punktzahl, die
    // die Seite der Wertpapiere schon als Warnung fuehrt: Altman gefaehrdet, Beneish ueber der Schwelle (Beneish.SCHWELLE),
    // Piotroski bis BullBear.PIOTROSKI_SCHWACH_BIS von neun Punkten.
    enum class Warnung(val abzug: Double) { ALTMAN(15.0), BENEISH(15.0), PIOTROSKI(10.0) }

    // Mehr als so viele Punkte ziehen alle Warnzeichen zusammen nicht ab.
    const val ABZUG_MAX = 30.0

    // [0.90] C_SCORE (Montier, niedriger ist besser), G_SCORE (Mohanram, nur Wachstumswerte), QMJ (Perzentil), GROSS_PROFIT (Bruttogewinn je Bilanzsumme)
    enum class Art { PIOTROSKI, ALTMAN, BENEISH, LEVERMANN, MODELLE, WAAGE, C_SCORE, G_SCORE, QMJ, GROSS_PROFIT }

    // Levermann-Punkte und Abstand des Medians der Bewertungsmodelle zum Kurs (Sicherheitsmarge in Prozent des Medians,
    // positiv: Kurs unter dem Median), gerechnet mit denselben Funktionen wie die Wertpapierseite. null ohne Wert.
    // [0.90] vereinfacht: der Median kommt aus den Jahresabschluessen, weil die Baender der Geschichte (wie auf der Seite) nicht im Speicher lagen
    data class Bewertung(val levermann: Int?, val levermannBewertet: Int, val levermannMoeglich: Int, val marge: Double?, val modelle: Int, val vereinfacht: Boolean = false)

    // altmanZ: Wert der Altman-Rechnung (Hersteller oder Z''), beneish: M-Score des letzten Jahres gegen das Vorjahr.
    // [0.90] cScore, gScore, qmj, altmanEm und roh090 stammen aus Scores090 (gScore und qmj erst mit der ganzen Liste, Scores090.listenScores).
    data class Scores(
        val altmanZ: Double? = null, val beneish: Double? = null, val bewertung: Bewertung? = null,
        val cScore: Scores090.MontierC.Ergebnis? = null, val gScore: Scores090.MohanramG.Ergebnis? = null, val gAnwendbar: Boolean = false,
        val qmj: Double? = null, val altmanEm: Scores090.AltmanEm? = null, val roh090: Scores090.Roh? = null,
    )

    // Warnzeichen zaehlen nur, wenn die Kategorie der Firma bekannt ist und Bilanzkennzahlen fuer sie gelten: Ohne Branche und
    // Sektor wuerde eine Bank mit der Fassung fuer Hersteller gerechnet, Finanzwerte sind in Altman und Beneish ausgenommen.
    fun warnbar(d: Aktienfinder.Daten): Boolean =
        Aktienfinder.mitBilanz(d.branche) && (d.branche.isNotBlank() || d.sektor.isNotBlank()) && !Qualitaet.ausgenommen(d.sektor, d.industrie)

    fun warnungen(d: Aktienfinder.Daten): List<Warnung> {
        if (!warnbar(d)) return emptyList()
        return buildList {
            if (d.zone == Qualitaet.Zone.GEFAEHRDET) add(Warnung.ALTMAN)
            if (d.scores.beneish?.let { it.isFinite() && it > Beneish.SCHWELLE } == true) add(Warnung.BENEISH)
            if (d.fScore?.takeIf { it in 0.0..9.0 }?.let { Math.round(it).toInt() <= BullBear.PIOTROSKI_SCHWACH_BIS } == true) add(Warnung.PIOTROSKI)
        }
    }

    fun abzug(w: List<Warnung>): Double = w.sumOf { it.abzug }.coerceAtMost(ABZUG_MAX)

    // Punktzahl nach dem Abzug, nie unter null.
    fun nachAbzug(roh: Double, w: List<Warnung>): Double = (roh - abzug(w)).coerceAtLeast(0.0)

    private fun zonenRang(z: Qualitaet.Zone): Int = when (z) { Qualitaet.Zone.SICHER -> 2; Qualitaet.Zone.GRAU -> 1; Qualitaet.Zone.GEFAEHRDET -> 0 }

    // Sortierwert, hoeher ist besser; null: fehlt, die Zeile steht am Ende. Altman erst nach Zone, dann nach Wert: die beiden
    // Fassungen (Hersteller, Z'') haben verschiedene Skalen, und bei Buyback-Bluechips weicht die Zone vom Wert ab.
    fun sortWert(d: Aktienfinder.Daten, art: Art, jetzt: Long = System.currentTimeMillis()): Double? = when (art) {
        Art.PIOTROSKI -> d.fScore?.takeIf { it in 0.0..9.0 }
        Art.ALTMAN -> {
            val z = d.zone
            val w = d.scores.altmanZ?.takeIf { it.isFinite() }
            if (z == null || w == null || !warnbarOderLeer(d)) null else zonenRang(z) * 1000.0 + w.coerceIn(-100.0, 100.0)
        }
        Art.BENEISH -> d.scores.beneish?.takeIf { it.isFinite() && warnbar(d) }?.let { -it }
        Art.LEVERMANN -> d.scores.bewertung?.levermann?.toDouble()
        Art.MODELLE -> d.scores.bewertung?.marge?.takeIf { it.isFinite() }
        // Waage aus den Finder-Daten (BullBear.ausFinderDaten, ohne Schlagzeilen, Kongress, Stufungen, 8-K und FDA); null ohne Profil
        Art.WAAGE -> BullBear.ausFinderDaten(d, jetzt)?.wert?.toDouble()
        // Weniger Punkte sind besser: negativ, damit die hoechste Zahl zuerst steht; auf sechs Signale hochgerechnet
        Art.C_SCORE -> d.scores.cScore?.takeIf { warnbar(d) }?.let { -(it.punkte * 6.0 / it.geprueft) }
        Art.G_SCORE -> d.scores.gScore?.takeIf { d.scores.gAnwendbar && warnbar(d) }?.hochgerechnet
        Art.QMJ -> d.scores.qmj?.takeIf { warnbar(d) }
        Art.GROSS_PROFIT -> d.werte[FinderVorlagen.Feld.GP_BILANZ]?.takeIf { it.isFinite() && warnbar(d) }
    }

    // Ohne bekannte Kategorie (ETF-Titel ausserhalb des Katalogs vor dem Einzelabruf) gilt nur der Wert, kein Warnzeichen.
    private fun warnbarOderLeer(d: Aktienfinder.Daten): Boolean = Aktienfinder.mitBilanz(d.branche) && !Qualitaet.ausgenommen(d.sektor, d.industrie)

    // Welche Stufe die Sortierung braucht: Levermann und Modelle brauchen den Abruf der Bewertung, die anderen die Abschluesse.
    fun brauchtBewertung(art: Art): Boolean = art == Art.LEVERMANN || art == Art.MODELLE

    // Ergebnis einer gesuchten Aktie, gemessen an der Liste des gewaehlten Markts: Mittel der Branche und Raenge gelten in der Liste, deshalb
    // wird die Aktie in die Liste gesetzt. Ist sie schon darin, ersetzen die geladenen Daten ihren Eintrag; mit gleichen Daten ist das
    // Ergebnis das der Liste.
    fun einzeln(
        liste: List<Aktienfinder.Daten>, einzel: Aktienfinder.Daten,
        gewichte: Map<Aktienfinder.Bereich, Double> = Aktienfinder.Bereich.entries.associateWith { it.gewicht.toDouble() },
    ): Aktienfinder.Ergebnis? {
        val dabei = liste.any { it.symbol == einzel.symbol }
        val gemischt = if (dabei) liste.map { if (it.symbol == einzel.symbol) einzel else it } else liste + einzel
        return Aktienfinder.bewerten(gemischt, gewichte).firstOrNull { it.symbol == einzel.symbol }
    }

    // Levermann und Modellmedian aus den fertigen Ergebnissen der Seite zusammenfassen.
    fun bewertung(lev: Levermann.Ergebnis?, gesamt: Bewertungsmodelle.Gesamt?, vereinfacht: Boolean = false): Bewertung? {
        if (lev == null && gesamt == null) return null
        return Bewertung(
            levermann = lev?.takeIf { it.bewertet > 0 }?.punkte,
            levermannBewertet = lev?.bewertet ?: 0,
            levermannMoeglich = lev?.moeglich ?: 0,
            marge = gesamt?.sicherheitsmarge,
            modelle = gesamt?.anzahl ?: 0,
            vereinfacht = vereinfacht && gesamt != null,
        )
    }
}
