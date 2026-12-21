package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of 09.12.2026: new points of the scale (BullBearLuecken), the lines on dilution through contracts (ATM, variable conversion,
// authorized against outstanding shares) and the clawback note. One key per text, placeholders {0}, {1}; the test compares both languages.
internal object BullBear0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun keyOf(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Reasons of the balance sheet traffic light (bit mask BullBearLuecken.G_...), separated by commas
    fun balanceSheetReasons(deutsch: Boolean, maske: Int): String =
        listOf(1, 2, 4, 8, 16, 32).filter { maske and it != 0 }.mapNotNull { text(deutsch, "g.$it") }.joinToString(", ")

    // Findings of the contracts as an enumeration (mask VerwaesserungText.ATM, WANDEL, GENEHMIGT, ERHOEHUNG); betrag and anteil as finished texts, empty without a value
    fun contractParts(deutsch: Boolean, maske: Int, betrag: String, anteil: String): String = buildList {
        if (maske and 1 != 0) text(deutsch, if (betrag.isBlank()) "v.atm" else "v.atm.betrag", betrag)?.let { add(it) }
        if (maske and 2 != 0) text(deutsch, "v.wandel")?.let { add(it) }
        if (maske and 4 != 0) text(deutsch, "v.genehmigt", anteil)?.let { add(it) }
        if (maske and 8 != 0) text(deutsch, "v.erhoehung")?.let { add(it) }
    }.joinToString(", ")

    // Text of the point in the scale. w: values of the page as finished texts (see bullBearPointText)
    fun metricOf(deutsch: Boolean, key: String, w: List<String>): String? {
        fun a(i: Int) = w.getOrElse(i) { "" }
        return when (key) {
            "SCHWANKUNG_EIGEN" -> text(deutsch, "kz.SCHWANKUNG_EIGEN", a(0))
            "BEWERTUNG_ROT" -> text(deutsch, "kz.BEWERTUNG_ROT." + (if (a(2).isBlank() || a(2) == "0") "ohne" else if (a(2) == "1") "bisher" else "erwartet"), a(0), a(1))
            "BILANZ_AMPEL" -> text(deutsch, if (a(0) == "1") "kz.BILANZ_AMPEL.rot" else "kz.BILANZ_AMPEL.gelb", balanceSheetReasons(deutsch, a(1).toIntOrNull() ?: 0))
            "TREND_ABWAERTS" -> text(deutsch, "kz.TREND_ABWAERTS", a(0))
            "MARGE_SCHRUMPFT" -> text(deutsch, "kz.MARGE_SCHRUMPFT", a(0), a(1), a(2))
            "VERWAESSERUNG_VERTRAG" -> text(deutsch, "kz.VERWAESSERUNG_VERTRAG", contractParts(deutsch, a(0).toIntOrNull() ?: 0, a(1), a(2)))
            else -> null
        }
    }

    fun reasonText(deutsch: Boolean, key: String): String? = when (key) {
        "SCHWANKUNG_EIGEN", "BEWERTUNG_ROT", "BILANZ_AMPEL", "TREND_ABWAERTS", "MARGE_SCHRUMPFT", "VERWAESSERUNG_VERTRAG" -> text(deutsch, "warum.$key")
        else -> null
    }

    private val DE = mapOf(
        "kz.SCHWANKUNG_EIGEN" to "Kurs schwankt stark: {0} im Jahr (aus den Tageskursen berechnet)",
        "kz.BEWERTUNG_ROT.bisher" to "Hohe Erwartungen im Kurs: nötig sind {0} Gewinnwachstum im Jahr, bisher waren es {1}",
        "kz.BEWERTUNG_ROT.erwartet" to "Hohe Erwartungen im Kurs: nötig sind {0} Gewinnwachstum im Jahr, Analysten erwarten {1}",
        "kz.BEWERTUNG_ROT.ohne" to "Hohe Erwartungen im Kurs: nötig sind {0} Gewinnwachstum im Jahr",
        "kz.BILANZ_AMPEL.gelb" to "Bilanzampel gelb: {0}",
        "kz.BILANZ_AMPEL.rot" to "Bilanzampel rot: {0}",
        "kz.TREND_ABWAERTS" to "Kurs {0} unter der 200-Tage-Linie, die Indikatoren zeigen zusammen eher fallend",
        "kz.MARGE_SCHRUMPFT" to "Dünne Nettomarge von {0}, der Gewinn sinkt seit {2} Jahren im Schnitt um {1} pro Jahr",
        "g.1" to "Piotroski mittel",
        "g.2" to "Altman im Grenzbereich",
        "g.4" to "Schulden kritisch",
        "g.8" to "Kapitalrendite oder Eigenkapitalquote schwach",
        "g.16" to "Piotroski schwach",
        "g.32" to "Altman in der gefährdeten Zone",
        "warum.SCHWANKUNG_EIGEN" to "Starke Kursausschläge treffen bei Rückschlägen hart. Gemessen wird, wie stark die Tageskurse des letzten Jahres streuen, auf ein Jahr hochgerechnet (Volatilität). Der Punkt gilt ab 40 % im Jahr. Hat die Aktie ein Beta ab 1,5, zählt dieses.",
        "warum.BEWERTUNG_ROT" to "Der Kurs setzt mehr Gewinnwachstum voraus, als die Firma bisher geliefert hat. Das Rückwärts-Modell (Reverse DCF) rechnet aus dem heutigen KGV zurück, welches Wachstum über zehn Jahre bei 8 % Rendite nötig ist. Rot heißt: mehr als 5 Prozentpunkte über dem bisherigen (sonst erwarteten) Wachstum, ohne Vergleichswert über 10 % im Jahr. Es ist dieselbe Ampel wie in der Zeile Bewertung.",
        "warum.BILANZ_AMPEL" to "Die Bilanzampel fasst Piotroski (neun Prüfungen zu Gewinn, Schulden und Effizienz) und Altman (Pleiterisiko) zusammen, bei Banken Kapitalrendite und Eigenkapitalquote. Gelb zählt halb, Rot voll. Steht schon ein einzelner Bilanzpunkt in der Liste, entfällt dieser.",
        "warum.TREND_ABWAERTS" to "Die 200-Tage-Linie ist der Durchschnitt der letzten 200 Schlusskurse. Liegt der Kurs darunter und zeigen die Indikatoren zusammen nach unten, läuft ein Abwärtstrend. Das beschreibt die Lage, es sagt keinen Kurs voraus. Mit dem Abstand zum Jahreshoch zählt der Trend höchstens eineinhalbfach.",
        "warum.MARGE_SCHRUMPFT" to "Bei dünner Marge bleibt wenig Puffer, schon kleine Kostensteigerungen drücken den Gewinn stark. Gezählt werden die Jahresgewinne der Seite. Die Nettomarge liegt höchstens bei 5 %, der Gewinn sinkt im Schnitt um mindestens 5 % im Jahr und fiel in mindestens zwei Jahren. Ein einzelnes starkes Quartal ändert das nicht.",
        // Dilution through contracts (SEC texts, see VerwaesserungText)
        "kz.VERWAESSERUNG_VERTRAG" to "Neue Aktien über laufende Verträge möglich: {0}",
        "v.atm" to "ATM-Programm (laufender Verkauf neuer Aktien zum Börsenkurs)",
        "v.atm.betrag" to "ATM-Programm über bis zu {0} (laufender Verkauf neuer Aktien zum Börsenkurs)",
        "v.wandel" to "Wandlung zu variablem Preis (Abschlag auf den Kurs)",
        "v.genehmigt" to "genehmigte Aktien zu {0} ausgegeben",
        "v.erhoehung" to "Antrag auf mehr genehmigte Aktien",
        "warum.VERWAESSERUNG_VERTRAG" to "Ein ATM-Programm erlaubt der Firma, laufend neue Aktien zum Börsenkurs zu verkaufen. Bei Wandelanleihen mit variablem Preis steigt die Zahl neuer Aktien, wenn der Kurs fällt. Sind fast alle genehmigten Aktien ausgegeben, braucht die Firma für mehr eine Zustimmung der Aktionäre. Gefunden wird das im Text von Meldungen und Berichten bei der SEC (Stichwortsuche). Der Punkt sagt, dass es möglich ist, nicht, dass es schon geschah.",
    )

    private val EN = mapOf(
        "kz.SCHWANKUNG_EIGEN" to "Price swings strongly: {0} a year (from daily prices)",
        "kz.BEWERTUNG_ROT.bisher" to "High expectations in the price: {0} profit growth a year needed, so far it was {1}",
        "kz.BEWERTUNG_ROT.erwartet" to "High expectations in the price: {0} profit growth a year needed, analysts expect {1}",
        "kz.BEWERTUNG_ROT.ohne" to "High expectations in the price: {0} profit growth a year needed",
        "kz.BILANZ_AMPEL.gelb" to "Balance sheet rated yellow: {0}",
        "kz.BILANZ_AMPEL.rot" to "Balance sheet rated red: {0}",
        "kz.TREND_ABWAERTS" to "Price {0} below the 200-day line, the indicators together point down",
        "kz.MARGE_SCHRUMPFT" to "Thin net margin of {0}, profit has fallen {1} a year on average for {2} years",
        "g.1" to "Piotroski medium",
        "g.2" to "Altman in the grey zone",
        "g.4" to "debt critical",
        "g.8" to "return on assets or equity ratio weak",
        "g.16" to "Piotroski weak",
        "g.32" to "Altman in the distressed zone",
        "warum.SCHWANKUNG_EIGEN" to "Large price swings hurt in a setback. It measures how widely the daily prices of the last year spread, scaled to one year (volatility). The point applies from 40 % a year. If the stock has a beta of 1.5 or more, the beta counts instead.",
        "warum.BEWERTUNG_ROT" to "The price needs more profit growth than the company has delivered so far. The reverse model (reverse DCF) works back from today's P/E to the growth needed over ten years at an 8 % return. Red means: more than 5 percentage points above past (otherwise expected) growth, or above 10 % a year with nothing to compare. It is the same light as in the Valuation row.",
        "warum.BILANZ_AMPEL" to "The balance sheet rating combines Piotroski (nine checks on profit, debt and efficiency) and Altman (bankruptcy risk), for banks return on assets and equity ratio. Yellow counts half, red counts fully. If a single balance sheet point is already in the list, this one drops out.",
        "warum.TREND_ABWAERTS" to "The 200-day line is the average of the last 200 closing prices. If the price sits below it and the indicators together point down, a downtrend is running. This describes the situation and predicts no price. Together with the distance from the yearly high, the trend counts at most one and a half times.",
        "warum.MARGE_SCHRUMPFT" to "With a thin margin there is little cushion, so small cost increases hit profit hard. The yearly profits shown on the page are counted. The net margin is at most 5 %, profit falls by at least 5 % a year on average and fell in at least two years. A single strong quarter does not change that.",
        "kz.VERWAESSERUNG_VERTRAG" to "New shares possible through running agreements: {0}",
        "v.atm" to "at-the-market program (ongoing sale of new shares at the market price)",
        "v.atm.betrag" to "at-the-market program of up to {0} (ongoing sale of new shares at the market price)",
        "v.wandel" to "conversion at a variable price (discount to the share price)",
        "v.genehmigt" to "authorized shares {0} issued",
        "v.erhoehung" to "proposal for more authorized shares",
        "warum.VERWAESSERUNG_VERTRAG" to "An at-the-market program lets the company sell new shares continuously at the market price. With convertibles at a variable price, the number of new shares grows when the price falls. When almost all authorized shares are issued, the company needs shareholder approval for more. This is found in the text of filings and reports at the SEC (keyword search). The point says it is possible, not that it already happened.",
    )
}
