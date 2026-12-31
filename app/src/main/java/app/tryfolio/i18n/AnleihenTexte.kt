package app.tryfolio.i18n

// Texts on the government bonds of the position (ui/AnleiheScreen.kt, engine/Anleihen.kt). One key per text, placeholders
// {0}, {1} ... for values.
internal object AnleihenTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // Group name: fixed texts, otherwise the country name of the issuer
    fun groupFor(deutsch: Boolean, key: String): String =
        text(deutsch, "gruppe.$key").ifEmpty { app.tryfolio.engine.Anleihen.issuerByCode(key.removePrefix("BOND_"))?.countryNameOf(deutsch).orEmpty() }

    // Type below the title: daily curves with their own text, monthly values with country name and currency
    fun kindFor(deutsch: Boolean, a: app.tryfolio.engine.Anleihen.Aussteller): String =
        if (a.taeglich || !a.zusatz) text(deutsch, "art." + a.code) else text(deutsch, "art.monat", listOf(a.countryNameOf(deutsch), a.waehrung))

    // Source of the curve for the calculation steps
    fun curveFor(deutsch: Boolean, a: app.tryfolio.engine.Anleihen.Aussteller): String =
        if (a.taeglich) text(deutsch, "kurve." + a.code) else text(deutsch, "kurve.monat")

    fun keyOf(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Anleihen",
        "klasse" to "Anleihen",
        "gruppe.BOND_DE" to "Deutschland", "gruppe.BOND_US" to "USA", "gruppe.BOND_EU" to "Euroraum",
        "gruppe.BOND_GB" to "Großbritannien", "gruppe.BOND_CA" to "Kanada", "gruppe.BOND_JP" to "Japan", "gruppe.BOND_NO" to "Norwegen", "gruppe.BOND_CH" to "Schweiz",
        "gruppe.BOND_MONAT" to "Weitere Länder",
        "gruppe.BOND_EIGEN" to "Eigene Anleihen",
        "art.DE" to "Staatsanleihe der Bundesrepublik Deutschland",
        "art.US" to "Staatsanleihe der USA, in US-Dollar",
        "art.EU" to "Korb aus AAA-Staatsanleihen im Euroraum",
        "art.GB" to "Staatsanleihe Großbritanniens, in Pfund",
        "art.CA" to "Staatsanleihe Kanadas, in kanadischen Dollar",
        "art.JP" to "Staatsanleihe Japans, in Yen",
        "art.NO" to "Staatsanleihe Norwegens, in Kronen",
        "art.CH" to "Staatsanleihe der Schweiz, in Schweizer Franken",
        "art.monat" to "Staatsanleihe {0}, in {1}, Monatswert",
        "zeile" to "Rendite {0}  Kupon {1}",
        "zeileMonat" to "Rendite {0}  Kupon {1}  Monatswert",
        "laufzeit" to "{0} Jahre",
        "kurs" to "Kurs {0} vom Nennwert",
        "rendite" to "Rendite bis Fälligkeit",
        "kupon" to "Kupon",
        "kuponZahlung" to "{0} im Jahr",
        "faellig" to "Fälligkeit",
        "rest" to "Restlaufzeit",
        "restFormat" to "{0} J. {1} M.",
        "stueckzinsen" to "Stückzinsen",
        "duration" to "Modifizierte Duration",
        "anstieg" to "Zinsanstieg um 1 Prozentpunkt",
        "naechster" to "Nächster Kupon",
        "geldBrief" to "Geld / Brief",
        "nennwert" to "Nennwert",
        "dauerEinheit" to "{0} Jahre",
        "stueckNennwert" to "1 Stück = {1} {0} Nennwert",
        "kennzahlen" to "Kennzahlen",
        "ladeKurs" to "Der Kurs erscheint, sobald die Zinskurve geladen ist.",
        "nurAusgabe" to "Kaufen geht nur über die Ausgabe von heute in der Suche.",
        "alleStand" to "Stand von heute, kein Verlauf",
        "infoTitel" to "So rechnet die Anleihe",
        "info" to "Die App gibt die Anleihe selbst aus und bewertet sie täglich mit der Zinskurve des Ausstellers.\n\n• Kupon beim Kauf: aktuelle Rendite der Laufzeit, gerundet auf {0} Prozentpunkte, nie unter null\n• Kurs: Barwert (heutiger Wert) aller Zahlungen mit der Rendite zur Restlaufzeit (linear zwischen den Kurvenpunkten), Stückzinsen act/act\n• Wert im Depot: Kurs plus Stückzinsen\n• Kupons kommen am Termin aufs Guthaben, bei Fälligkeit zahlt die App 100 % zurück\n• Spanne zwischen Geld und Brief: {1} Prozentpunkte vom Nennwert\n• Kurve: {2}\n• Steuer: Kupons wie Zinsen, Kursgewinne samt Stückzinsen wie Kursgewinne, nach den Regeln des gewählten Landes, ohne Quellensteuer. Die Haltedauer zählt nicht\n• Fremdwährung wird zum heutigen Kurs umgerechnet",
        "kurve.DE" to "Svensson-Kurve der Deutschen Bundesbank für Bundeswertpapiere",
        "kurve.US" to "Par Yield Curve des US-Finanzministeriums",
        "kurve.EU" to "AAA-Kurve der Europäischen Zentralbank (Euroraum)",
        "kurve.GB" to "Par-Renditen der Bank of England für 5, 10 und 20 Jahre",
        "kurve.CA" to "Benchmark-Renditen der Bank of Canada für 2 bis 10 Jahre",
        "kurve.JP" to "Renditen des japanischen Finanzministeriums für 1 bis 40 Jahre",
        "kurve.NO" to "Renditen der Norges Bank für 3 bis 10 Jahre",
        "kurve.CH" to "Renditen schweizerischer Bundesobligationen der Schweizerischen Nationalbank für 1 bis 30 Jahre",
        "kurveTitel.CH" to "Schweiz, Bundesobligationen",
        "kurveTitel.DEMONAT" to "Deutschland, Bundesanleihe 10 Jahre (EZB, Monatswert)",
        "kurve.monat" to "Monatswert der Rendite zehnjähriger Staatsanleihen (EZB), flach für alle Restlaufzeiten. Der Kurs ändert sich mit dem Monatswert und der Restlaufzeit",
        "stueckzinsenInfo" to "Aufgelaufener Kupon seit dem letzten Termin, im Wert der Position enthalten",
    )

    private val EN = mapOf(
        "titel" to "Bonds",
        "klasse" to "Bonds",
        "gruppe.BOND_DE" to "Germany", "gruppe.BOND_US" to "USA", "gruppe.BOND_EU" to "Euro area",
        "gruppe.BOND_GB" to "United Kingdom", "gruppe.BOND_CA" to "Canada", "gruppe.BOND_JP" to "Japan", "gruppe.BOND_NO" to "Norway", "gruppe.BOND_CH" to "Switzerland",
        "gruppe.BOND_MONAT" to "More countries",
        "gruppe.BOND_EIGEN" to "Own bonds",
        "art.DE" to "Government bond of the Federal Republic of Germany",
        "art.US" to "US government bond, in US dollars",
        "art.EU" to "Basket of AAA euro area government bonds",
        "art.GB" to "UK government bond, in pounds",
        "art.CA" to "Canadian government bond, in Canadian dollars",
        "art.JP" to "Japanese government bond, in yen",
        "art.NO" to "Norwegian government bond, in kroner",
        "art.CH" to "Swiss government bond, in Swiss francs",
        "art.monat" to "{0} government bond, in {1}, monthly value",
        "zeile" to "Yield {0}  coupon {1}",
        "zeileMonat" to "Yield {0}  coupon {1}  monthly value",
        "laufzeit" to "{0} years",
        "kurs" to "Price {0} of par",
        "rendite" to "Yield to maturity",
        "kupon" to "Coupon",
        "kuponZahlung" to "{0} a year",
        "faellig" to "Maturity",
        "rest" to "Time to maturity",
        "restFormat" to "{0} y {1} m",
        "stueckzinsen" to "Accrued interest",
        "duration" to "Modified duration",
        "anstieg" to "Yield up 1 percentage point",
        "naechster" to "Next coupon",
        "geldBrief" to "Bid / ask",
        "nennwert" to "Face value",
        "dauerEinheit" to "{0} years",
        "stueckNennwert" to "1 unit = {1} {0} face value",
        "kennzahlen" to "Key figures",
        "ladeKurs" to "The price appears once the yield curve has loaded.",
        "nurAusgabe" to "Buying works only through today's issue in search.",
        "alleStand" to "Today's level, no history",
        "infoTitel" to "How the bond is calculated",
        "info" to "The app issues the bond itself and values it daily with the issuer's yield curve.\n\n• Coupon at purchase: current yield of the term, rounded to {0} percentage points, never below zero\n• Price: present value of all payments at the yield for the remaining term (linear between curve points), accrued interest act/act\n• Value in the portfolio: price plus accrued interest\n• Coupons are credited to cash on the payment date, at maturity the app repays 100 %\n• Bid/ask spread: {1} percentage points of face value\n• Curve: {2}\n• Tax: coupons like interest, capital gains including accrued interest like capital gains, under the rules of the selected country, with no withholding tax. Holding period does not count\n• Amounts in foreign currencies are converted at today's rate",
        "kurve.DE" to "Svensson curve of the Deutsche Bundesbank for federal securities",
        "kurve.US" to "Par yield curve of the US Treasury",
        "kurve.EU" to "AAA curve of the European Central Bank (euro area)",
        "kurve.GB" to "Par yields of the Bank of England for 5, 10 and 20 years",
        "kurve.CA" to "Benchmark yields of the Bank of Canada for 2 to 10 years",
        "kurve.JP" to "Yields of the Japanese Ministry of Finance for 1 to 40 years",
        "kurve.NO" to "Yields of Norges Bank for 3 to 10 years",
        "kurve.CH" to "Swiss Confederation bond yields from the Swiss National Bank for 1 to 30 years",
        "kurveTitel.CH" to "Switzerland, Confederation bonds",
        "kurveTitel.DEMONAT" to "Germany, 10-year federal bond (ECB, monthly value)",
        "kurve.monat" to "Monthly value of the ten-year government bond yield (ECB), flat for all remaining terms. The price moves with the monthly value and the remaining term",
        "stueckzinsenInfo" to "Coupon accrued since the last payment date, included in the position value",
    )
}
