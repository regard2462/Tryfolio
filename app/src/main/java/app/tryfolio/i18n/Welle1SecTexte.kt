package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu Welle 1 SEC (0.88): Ereigniszeilen zu Form 10 und S-4/F-4, Warnzeichen zu Item 1.02 und 2.03, nachgemeldete Positionen
// einer 13F-HR/A, Absicht aus Item 4 einer Schedule 13D, verliehene Wertpapiere eines Fonds (N-PORT). Ein Schluessel je Text,
// Platzhalter {0}, {1}. Der Test vergleicht beide Sprachen.
internal object Welle1SecTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Zweite Zeile eines Warnzeichens zu Item 1.02 und 2.03; null ohne Angabe
    fun detail(deutsch: Boolean, art: String, anzahl: Int, routine: Boolean): String? = when (art) {
        "KUENDIGUNG" -> if (routine) text(deutsch, "det.kuend.ersatz") else null
        "NEUE_SCHULD" -> text(deutsch, if (routine) "det.schuld.gross" else "det.schuld", anzahl.toString())
        else -> null
    }

    // [0912] Zweite Zeile des Warnzeichens aus dem Deckblatt eines Berichts: Formular und ob die Rueckforderungsanalyse gesetzt ist
    fun berichtDetail(deutsch: Boolean, form: String, rueckforderung: Boolean): String? =
        text(deutsch, if (rueckforderung) "det.korr.rueck" else "det.korr", form.uppercase())

    private val DE = mapOf(
        "art.ABSPALTUNG" to "Anmeldung nach Form 10 (meist Abspaltung)",
        "art.FUSIONSANMELDUNG" to "Aktien für Fusion oder Umtausch angemeldet",
        "art.KUENDIGUNG" to "Wesentlicher Vertrag gekündigt",
        "art.BERICHT_KORREKTUR" to "Fehler im Abschluss korrigiert",
        "erkl.BERICHT_KORREKTUR" to "Das Deckblatt des Jahresberichts (10-K) trägt den Haken: Der Abschluss enthält die Korrektur eines Fehlers. Ist auch der zweite Haken gesetzt, wurden frühere Zahlen neu gefasst, und die Firma muss prüfen, ob sie zu viel gezahlte Vergütung vom Vorstand zurückfordert (Clawback). Berichte ohne Haken zählen nicht mit.",
        "det.korr" to "{0}: Abschluss enthält eine Fehlerkorrektur",
        "det.korr.rueck" to "{0}: Neufassung, Rückforderung von Vergütung wird geprüft",
        "art.NEUE_SCHULD" to "Neue Finanzverbindlichkeit",
        "erkl.ABSPALTUNG" to "Die Firma hat sich mit Form 10 bei der SEC angemeldet (10-12B mit Börsennotierung, 10-12G ohne). Das geschieht meist, wenn eine Mutterfirma einen Geschäftsbereich abspaltet und dessen Aktien an ihre Aktionäre verteilt (Spin-off). Auch Firmen ohne Börsengang-Prospekt melden sich so an. Ob die Abspaltung zustande kommt, zeigt erst der Vollzug.",
        "erkl.FUSIONSANMELDUNG" to "Die Firma meldet neue Aktien an, die sie bei einer Übernahme oder Fusion an die Aktionäre der Zielfirma ausgibt (Form S-4, bei Firmen außerhalb der USA F-4). Das Formular gilt auch für Umtauschangebote bei Anleihen. Ob die Fusion zustande kommt, zeigt erst der Vollzug.",
        "erkl.KUENDIGUNG" to "Die Firma hat einen wesentlichen Vertrag vorzeitig beendet (Item 1.02), etwa mit einem Großkunden, Lieferanten oder Kreditgeber. Schließt sie in derselben Meldung eine neue Vereinbarung, ist es ein Ersatz und zählt nicht mit. Ein Vertrag, der planmäßig ausläuft, wird nicht gemeldet.",
        "erkl.NEUE_SCHULD" to "Die Firma hat eine wesentliche Schuld aufgenommen oder dafür gebürgt (Item 2.03), etwa einen Kredit oder eine Anleihe. Angegeben ist die Zahl der Meldungen in zwölf Monaten. Bei großen Firmen ist das Routine und zählt nicht mit.",
        "det.ereignis.1" to "Form {0}",
        "det.ereignis.n" to "Form {0}, {1} Einreichungen mit Änderungen",
        "deal.titel.1" to "1 Übernahme oder Abspaltung in 24 Monaten",
        "deal.titel.n" to "{0} Übernahmen und Abspaltungen in 24 Monaten",
        "det.kuend.ersatz" to "Ersetzt durch neue Vereinbarung (Item 1.01 in derselben Meldung)",
        "det.schuld" to "Item 2.03: {0} in 12 Monaten",
        "det.schuld.gross" to "Item 2.03: {0} in 12 Monaten, große Firma, zählt nicht mit",
        "copy.nachgemeldet" to "nachgemeldet",
        "copy.nachgemeldetHinweis" to "Positionen mit „nachgemeldet“ stehen in einer Berichtigung (13F-HR/A, Art NEW HOLDINGS) und fehlten in der ersten Meldung.",
        "absicht.AKTIVISTISCH" to "aktivistisch",
        "absicht.UEBERNAHME" to "Übernahme",
        "absicht.PASSIV" to "passiv",
        "absicht.info" to "Bei 13D steht die Absicht des Halters (Item 4 der Meldung): aktivistisch (Gespräche mit Vorstand, Sitze im Aufsichtsrat, Verkauf oder Umbau der Firma), Übernahme (Angebot für alle Aktien) oder passiv (reine Kapitalanlage). Die Einstufung liest nur feste Aussagen im Text. Vorbehalte wie „kann“ oder „behält sich vor“ zählen nicht.",
        "nport.verliehen" to "{0} des Fondsvermögens verliehen",
        "nport.verliehenInfo" to "Wertpapierleihe: Der Fonds verleiht Wertpapiere gegen Sicherheiten und erhält dafür Gebühren. Gezeigt ist der Wert der verliehenen Positionen laut Meldung im Verhältnis zum Gesamtwert der gelisteten Positionen.",
    )

    private val EN = mapOf(
        "art.ABSPALTUNG" to "Registration on Form 10 (often a spin-off)",
        "art.FUSIONSANMELDUNG" to "Shares registered for a merger or exchange offer",
        "art.KUENDIGUNG" to "Material agreement terminated",
        "art.BERICHT_KORREKTUR" to "Error in financial statements corrected",
        "erkl.BERICHT_KORREKTUR" to "The cover page of the annual report (10-K) carries a checked box: the financial statements include the correction of an error. If the second box is checked too, earlier figures were restated, and the company must assess whether to claw back excess pay from executives. Reports without a checked box do not count.",
        "det.korr" to "{0}: financial statements include an error correction",
        "det.korr.rueck" to "{0}: restatement, clawback of pay under review",
        "art.NEUE_SCHULD" to "New financial obligation",
        "erkl.ABSPALTUNG" to "The company has registered with the SEC on Form 10 (10-12B with a stock exchange listing, 10-12G without). This usually happens when a parent company splits off a business and hands its shares to its own shareholders (spin-off). Companies that go public without an offering prospectus also register this way. Only completion shows whether the spin-off happens.",
        "erkl.FUSIONSANMELDUNG" to "The company registers new shares that it issues to the shareholders of the target in a takeover or merger (Form S-4, or F-4 for companies outside the US). The form also covers exchange offers for bonds. Only completion shows whether the merger happens.",
        "erkl.KUENDIGUNG" to "The company ended a material agreement early (Item 1.02), for example with a major customer, supplier or lender. If it signs a new agreement in the same filing, it is a replacement and does not count. A contract that simply expires is not reported.",
        "erkl.NEUE_SCHULD" to "The company took on a material debt or guaranteed one (Item 2.03), such as a loan or a bond. The number shown is the count of filings in twelve months. For large companies this is routine and does not count.",
        "det.ereignis.1" to "Form {0}",
        "det.ereignis.n" to "Form {0}, {1} filings with amendments",
        "deal.titel.1" to "1 takeover or spin-off in 24 months",
        "deal.titel.n" to "{0} takeovers and spin-offs in 24 months",
        "det.kuend.ersatz" to "Replaced by a new agreement (Item 1.01 in the same filing)",
        "det.schuld" to "Item 2.03: {0} in 12 months",
        "det.schuld.gross" to "Item 2.03: {0} in 12 months, large company, does not count",
        "copy.nachgemeldet" to "filed later",
        "copy.nachgemeldetHinweis" to "Positions marked “filed later” appear in an amendment (13F-HR/A, type NEW HOLDINGS) and were missing from the first filing.",
        "absicht.AKTIVISTISCH" to "activist",
        "absicht.UEBERNAHME" to "takeover",
        "absicht.PASSIV" to "passive",
        "absicht.info" to "For 13D filings, the holder's intent (Item 4 of the filing) is shown: activist (talks with management, board seats, sale or restructuring of the company), takeover (offer for all shares) or passive (pure investment). The rating reads firm statements only. Reservations such as “may” or “reserves the right” do not count.",
        "nport.verliehen" to "{0} of fund assets on loan",
        "nport.verliehenInfo" to "Securities lending: the fund lends securities against collateral and earns fees. Shown is the value of the loaned positions according to the filing, relative to the total value of the listed positions.",
    )
}
