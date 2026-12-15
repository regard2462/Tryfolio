package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 9, Teil a (Wertpapierseite: Derivate und Hintergrund, Copytrading). Ein Schlüssel je Text,
// Platzhalter {0}, {1}, {2}; der Test vergleicht beide Sprachen.
internal object Runde9aTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Hinweis unter dem Verlauf einer Person des Kongresses: wie viele der gemeldeten Geschäfte im Verlauf stehen
    fun pvNote(deutsch: Boolean, gesamt: Int, imVerlauf: Int, ohneKurs: Int, ohneBestand: Int, unstimmig: Int = 0): String =
        text(deutsch, "pv.a", gesamt.toString(), imVerlauf.toString()) +
            (if (ohneKurs > 0) " " + text(deutsch, if (ohneKurs == 1) "pv.kurs1" else "pv.kurs", ohneKurs.toString()) else "") +
            (if (ohneBestand > 0) " " + text(deutsch, if (ohneBestand == 1) "pv.best1" else "pv.best", ohneBestand.toString()) else "") +
            (if (unstimmig > 0) " " + text(deutsch, if (unstimmig == 1) "pv.unst1" else "pv.unst", unstimmig.toString()) else "") +
            " " + text(deutsch, "pv.vgl")

    fun pvNote(gesamt: Int, imVerlauf: Int, ohneKurs: Int, ohneBestand: Int, unstimmig: Int = 0): String =
        pvNote(I18n.lang == Lang.DE, gesamt, imVerlauf, ohneKurs, ohneBestand, unstimmig)

    private val DE = mapOf(
        "erneut" to "Erneut versuchen",
        "dv.stueck" to "1 Stück entspricht {0} Einheiten des Basiswerts. Der Preis gilt je Stück.",
        "dv.stueck1" to "1 Stück entspricht 1 Einheit des Basiswerts. Der Preis gilt je Stück.",
        "fk.total" to "Hohes Risiko: Fällt die Aktie an einem Tag um {0} geteilt durch den Faktor oder mehr, bleiben dem Zertifikat nur {1} seines Werts.",
        "fk.totalShort" to "Hohes Risiko: Steigt die Aktie an einem Tag um {0} geteilt durch den Faktor oder mehr, bleiben dem Zertifikat nur {1} seines Werts.",
        "hebel.ab" to "Hebel ab",
        "faktor.ab" to "Faktor ab",
        "faktor.titel" to "Eigener Faktor",
        "faktor.bereich" to "Ganze Zahl von {0} bis {1}",
        "hebel.bereich" to "{0} bis {1}",
        "opt.delta" to "So stark ändert sich der Optionspreis, wenn der Basiswert um 1 steigt. 0,5 heißt: halb so viel wie der Basiswert. Angabe je Aktie.",
        "opt.delta.put" to "So stark ändert sich der Optionspreis, wenn der Basiswert um 1 steigt. Beim Put ist das Delta negativ, denn der Preis fällt, wenn der Basiswert steigt. Angabe je Aktie.",
        "opt.gamma" to "So stark ändert sich das Delta, wenn der Basiswert um 1 steigt. Angabe je Aktie in der Währung des Basiswerts.",
        "opt.vega" to "So viel ändert sich der Preis, wenn die erwartete Schwankung um 1 Prozentpunkt steigt. Angabe je Schein.",
        "opt.theta" to "Wertverlust pro Tag allein durch die Zeit. Angabe je Schein.",
        "opt.schwelle.put" to "Kurs des Basiswerts bei Fälligkeit, bis zu dem die Option den Kaufpreis wieder einspielt.",
        "bestens.hebel" to "Ausführung zum Kurs im Moment der Order. Bei Hebelprodukten kann er sich in dieser Zeit stark ändern.",
        "tr.kernQuelle" to "{0} ({1})",
        "hg.leer" to "Bisher keine Daten zu diesem Wert",
        "co.keine" to "Keine Treffer. Die Liste führt nur Personen mit Meldungen.",
        "sn.keine" to "Keine Treffer. Die Liste führt nur Senatoren mit Meldungen.",
        "co.meld12" to "{0} Meldungen in 12 Monaten",
        "co.meld12.eins" to "1 Meldung in 12 Monaten",
        "ausschuss.gremien" to "Ausschüsse und Gremien",
        "ins.meistTage" to "Meiste Käufe der Führung, {0} Tage",
        "inv.seit" to "seit {0}",
        "pv.keinKurs" to "Keines der {0} Geschäfte hat einen Kurs. Es sind meist Anteile an nicht börsennotierten Fonds und Beteiligungen. Ein Verlauf entfällt.",
        "pv.a" to "Von {0} gemeldeten Geschäften stehen {1} im Verlauf. Beträge zählen als Mitte der gemeldeten Spanne, Optionen mit Basispreis und Verfall nach Black-Scholes, sonst als Basiswert. Kurse ohne Dividenden. Frühere Bestände sind unbekannt.",
        "pv.kurs1" to "1 Geschäft ohne Kurs bleibt außen vor.",
        "pv.kurs" to "{0} Geschäfte ohne Kurs bleiben außen vor.",
        "pv.best1" to "1 Verkauf betrifft Bestände von vor dem Zeitraum und bleibt außen vor.",
        "pv.best" to "{0} Verkäufe betreffen Bestände von vor dem Zeitraum und bleiben außen vor.",
        "pv.unst1" to "1 als Vollverkauf gemeldeter Verkauf liegt weit unter dem Bestand und zählt als Teilverkauf.",
        "pv.unst" to "{0} als Vollverkauf gemeldete Verkäufe liegen weit unter dem Bestand und zählen als Teilverkäufe.",
        "pv.vgl" to "Anleihen und Geldmarkt fehlen. Die Vergleichsindizes sind Euro-ETFs mit Dividenden und weichen deshalb vom Dollar-Index im Internet ab.",
        "st.ohne" to "Ohne Phase",
        "rg.mindest" to "Gewertet werden Personen ab {0} Käufen.",
        "g13.bestandHint" to "Bewertet zum Kurs vom Quartalsende ({0}). Dieselben Aktien können bei mehreren Meldern zählen. Die Summe kann den heutigen Börsenwert übersteigen.",
        "ka.verlauf" to "Kursverlauf",
        "rg.berechnet" to "Neu berechnet {0}",
        "aw.anteilVon" to "von {0} gemeldeten Geschäften, auch Optionen und Anleihen",
        "pos.ergebnis" to "Das Ergebnis je Position gilt für die geschätzt gehaltenen Stücke. „Unter Einstiegskurs“ nimmt den Durchschnitt aller Käufe. Daher können die Werte abweichen.",
        "tr.nurWoche" to "7 Tage {0}, Aufzeichnung seit {1}",
        "st.zeitraumHint" to "Die Kennzahlen gelten für diesen Zeitraum, das Diagramm hat eine eigene Wahl",
    )

    private val EN = mapOf(
        "erneut" to "Try again",
        "dv.stueck" to "1 piece equals {0} units of the underlying. The price is per piece.",
        "dv.stueck1" to "1 piece equals 1 unit of the underlying. The price is per piece.",
        "fk.total" to "High risk: if the stock falls in one day by {0} divided by the factor or more, the certificate keeps only {1} of its value.",
        "fk.totalShort" to "High risk: if the stock rises in one day by {0} divided by the factor or more, the certificate keeps only {1} of its value.",
        "hebel.ab" to "Leverage from",
        "faktor.ab" to "Factor from",
        "faktor.titel" to "Custom factor",
        "faktor.bereich" to "Whole number from {0} to {1}",
        "hebel.bereich" to "{0} to {1}",
        "opt.delta" to "How much the option price moves when the underlying rises by 1. 0.5 means half as much as the underlying. Given per share.",
        "opt.delta.put" to "How much the option price moves when the underlying rises by 1. For a put the delta is negative, because the price falls when the underlying rises. Given per share.",
        "opt.gamma" to "How much the delta changes when the underlying rises by 1. Given per share in the currency of the underlying.",
        "opt.vega" to "How much the price changes when expected volatility rises by 1 percentage point. Given per warrant.",
        "opt.theta" to "Value lost per day from the passing of time alone. Given per warrant.",
        "opt.schwelle.put" to "Price of the underlying at expiry up to which the option earns back its purchase price.",
        "bestens.hebel" to "Executed at the price at the moment of the order. For leveraged products it can change a lot in that time.",
        "tr.kernQuelle" to "{0} ({1})",
        "hg.leer" to "No data for this security yet",
        "co.keine" to "No matches. The list only has people with filings.",
        "sn.keine" to "No matches. The list only has senators with filings.",
        "co.meld12" to "{0} filings in 12 months",
        "co.meld12.eins" to "1 filing in 12 months",
        "ausschuss.gremien" to "Committees and bodies",
        "ins.meistTage" to "Most bought by management, {0} days",
        "inv.seit" to "since {0}",
        "pv.keinKurs" to "None of the {0} trades has a price. They are mostly shares in unlisted funds and holdings, so there is no history.",
        "pv.a" to "Of {0} reported trades, {1} are in the history. Amounts count as the middle of the reported range, options with strike and expiry by Black-Scholes, otherwise as the underlying. Prices without dividends. Earlier holdings are unknown.",
        "pv.kurs1" to "1 trade without a price is left out.",
        "pv.kurs" to "{0} trades without a price are left out.",
        "pv.best1" to "1 sale concerns holdings from before the period and is left out.",
        "pv.best" to "{0} sales concern holdings from before the period and are left out.",
        "pv.unst1" to "1 sale reported as a full sale is far below the holding and counts as a partial sale.",
        "pv.unst" to "{0} sales reported as full sales are far below the holding and count as partial sales.",
        "pv.vgl" to "Bonds and money market are not included. The comparison indices are euro ETFs with dividends, so they differ from the dollar index quoted online.",
        "st.ohne" to "No phase",
        "rg.mindest" to "Only people with at least {0} purchases are ranked.",
        "g13.bestandHint" to "Valued at the price at quarter end ({0}). The same shares can count for several filers. The total can exceed today's market value.",
        "ka.verlauf" to "Price history",
        "rg.berechnet" to "Recalculated {0}",
        "aw.anteilVon" to "of {0} reported trades, including options and bonds",
        "pos.ergebnis" to "The result per position applies to the pieces estimated as held. “Below entry price” uses the average of all purchases, so the values can differ.",
        "tr.nurWoche" to "7 days {0}, recorded since {1}",
        "st.zeitraumHint" to "The figures apply to this period, the chart has its own choice",
    )
}
