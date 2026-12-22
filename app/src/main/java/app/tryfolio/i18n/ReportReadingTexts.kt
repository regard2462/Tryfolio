package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the section on product, management, contracts and risks (ui/ReportReadingSection.kt). One key per text, placeholders {0}, {1}; the test compares both.
internal object ReportReadingTexts {

    fun text(german: Boolean, key: String, vararg w: String): String {
        var t = (if (german) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun keys(german: Boolean): Set<String> = (if (german) DE else EN).keys

    private val DE = mapOf(
        "title" to "Was nicht in Zahlen steht",
        "sub" to "Produkt, Führung, Verträge und Risiken",
        "loading" to "Die Berichte der Firma werden gelesen.",
        "contact" to "Für den Jahresbericht braucht die US-Börsenaufsicht eine Kontaktadresse. Du trägst sie unter Zugänge ein.",
        "noreport" to "Den Jahresbericht dieser Firma kann die App nicht lesen.",
        "failed" to "Ein Teil der Berichte war nicht erreichbar. Beim nächsten Öffnen der Seite versucht die App es wieder.",
        "missing" to "Nicht gefunden: {0}",
        "source" to "Jahresbericht vom {0}, Zitate im Wortlaut",
        "from.profile" to "Aus dem Firmenprofil",
        "from.wikipedia" to "Aus Wikipedia",
        "open" to "Jahresbericht im Original öffnen",
        "ir" to "Seite für Anleger öffnen",
        "more1" to "1 weiteres Zitat",
        "more" to "{0} weitere Zitate",
        "less" to "Weniger zeigen",
        "translate" to "Zitate übersetzen",
        "new" to "Neu seit dem Vorjahr",
        "quoted" to "„{0}“",
        "t.PRODUCT" to "Produkt",
        "t.MANAGEMENT" to "Führung",
        "t.CONTRACTS" to "Verträge",
        "t.RISKS" to "Risiken",
        "alerts1" to "1 Auffälligkeit",
        "alerts" to "{0} Auffälligkeiten",
        "a.leaves.CEO" to "Abgang an der Spitze",
        "a.leaves.CFO" to "Abgang im Finanzressort",
        "a.leaves.CEO_CFO" to "Abgang an der Spitze und im Finanzressort",
        "a.cancelled" to "Wichtiger Vertrag beendet",
        "filed" to "Gemeldet am {0}",
        "a.pay.stock" to "Vergütung gestiegen, Aktie gefallen",
        "a.pay.stock.sub" to "Aktie im Jahr {0}: {1}",
        "a.customer" to "{0} des Umsatzes mit einem Kunden",
        "a.backlog" to "Zugesagte Aufträge um {0} gesunken",
        "a.doubt" to "Zweifel am Fortbestand",
        "a.weakness" to "Schwäche in der internen Kontrolle",
        "inreport" to "Steht im Jahresbericht",
        "f.segment" to "größter Bereich",
        "f.competitors" to "Konkurrenten",
        "f.chief" to "An der Spitze",
        "f.pay" to "Vergütung an der Spitze",
        "f.stake" to "Aktien bei Führung und Aufsicht",
        "f.customer" to "Größter Kunde",
        "f.customers" to "{0} größte Kunden",
        "ofrevenue" to "vom Umsatz",
        "f.backlog" to "Zugesagte Aufträge",
        "f.backlog.sub" to "Noch nicht als Umsatz gebucht",
        "f.cases" to "Gerichtsverfahren",
    )

    private val EN = mapOf(
        "title" to "What the numbers do not show",
        "sub" to "Product, management, contracts and risks",
        "loading" to "Reading the company's reports.",
        "contact" to "For the annual report the US securities regulator asks for a contact address. You enter it under Access.",
        "noreport" to "The app cannot read the annual report of this company.",
        "failed" to "Some of the reports could not be reached. The app tries again the next time you open the page.",
        "missing" to "Not found: {0}",
        "source" to "Annual report of {0}, quotes verbatim",
        "from.profile" to "From the company profile",
        "from.wikipedia" to "From Wikipedia",
        "open" to "Open the original annual report",
        "ir" to "Open the investor page",
        "more1" to "1 more quote",
        "more" to "{0} more quotes",
        "less" to "Show less",
        "translate" to "Translate quotes",
        "new" to "New since last year",
        "quoted" to "“{0}”",
        "t.PRODUCT" to "Product",
        "t.MANAGEMENT" to "Management",
        "t.CONTRACTS" to "Contracts",
        "t.RISKS" to "Risks",
        "alerts1" to "1 warning sign",
        "alerts" to "{0} warning signs",
        "a.leaves.CEO" to "Chief executive leaves",
        "a.leaves.CFO" to "Finance chief leaves",
        "a.leaves.CEO_CFO" to "Chief executive and finance chief leave",
        "a.cancelled" to "Important agreement ended",
        "filed" to "Reported on {0}",
        "a.pay.stock" to "Pay rose, stock fell",
        "a.pay.stock.sub" to "Stock in {0}: {1}",
        "a.customer" to "{0} of revenue from one customer",
        "a.backlog" to "Committed orders down {0}",
        "a.doubt" to "Doubts about survival",
        "a.weakness" to "Weakness in internal control",
        "inreport" to "Stated in the annual report",
        "f.segment" to "largest segment",
        "f.competitors" to "Competitors",
        "f.chief" to "Chief executive",
        "f.pay" to "Pay of the chief executive",
        "f.stake" to "Shares held by management and directors",
        "f.customer" to "Largest customer",
        "f.customers" to "{0} largest customers",
        "ofrevenue" to "of revenue",
        "f.backlog" to "Committed orders",
        "f.backlog.sub" to "Not yet booked as revenue",
        "f.cases" to "Court cases",
    )
}
