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
        "sub.checked" to "{0} von 4 selbst geprüft",
        "loading" to "Die Meldungen der Firma werden gelesen.",
        "contact" to "Für US-Firmen liest die App hier die Pflichtmeldungen. Dafür braucht die US-Börsenaufsicht eine Kontaktadresse, die du unter Zugänge einträgst.",
        "foreign" to "Für diese Firma liest die App keinen Geschäftsbericht. Die Fragen kannst du mit dem Bericht auf der Seite der Firma selbst beantworten.",
        "nothing" to "Dazu fand die App nichts in den Meldungen.",
        "failed" to "Ein Teil der Meldungen war nicht erreichbar. Beim nächsten Öffnen der Seite versucht die App es wieder.",
        "source" to "Aus den Pflichtmeldungen an die US-Börsenaufsicht SEC, Jahresbericht vom {0}. Zitate stehen im Wortlaut der Firma. Der Aktienanteil der Führung kommt von Yahoo Finance.",
        "alert" to "Zuerst lesen",
        "check" to "Selbst geprüft",
        "check.note" to "Mit dem nächsten Jahresbericht gilt ein Haken nicht mehr.",
        "translate" to "Zitate übersetzen",
        "t.PRODUCT" to "Produkt",
        "t.MANAGEMENT" to "Führung",
        "t.CONTRACTS" to "Verträge",
        "t.RISKS" to "Risiken",
        "q.PRODUCT" to "Verstehst du, wofür Kunden zahlen und warum sie nicht zur Konkurrenz gehen?",
        "q.MANAGEMENT" to "Hat die Führung gehalten, was sie versprach, und verdient sie mit den Aktionären?",
        "q.CONTRACTS" to "Was passiert, wenn der größte Kunde oder Lieferant ausfällt?",
        "q.RISKS" to "Welches Risiko könnte die Firma wirklich gefährden, und wie viel davon trägst du mit?",
        "business" to "So beschreibt die Firma ihr Geschäft:",
        "segment" to "Der größte Bereich {0} bringt {1} des Umsatzes.",
        "competitors" to "Als Konkurrenten nennt sie: {0}",
        "competition" to "Zur Konkurrenz schreibt sie:",
        "leaves.CEO" to "Ein Wechsel an der Spitze wurde am {0} gemeldet.",
        "leaves.CFO" to "Ein Wechsel im Finanzressort wurde am {0} gemeldet.",
        "leaves.CEO_CFO" to "Ein Wechsel an der Spitze und im Finanzressort wurde am {0} gemeldet.",
        "pay" to "Die Vergütung an der Spitze betrug {1} im Jahr {0}.",
        "pay.both" to "Die Vergütung an der Spitze betrug {1} im Jahr {0} ({2}), die Aktie brachte {3}.",
        "pay.against" to "Die Vergütung an der Spitze stieg im Jahr {0} auf {1} ({2}), während die Aktie {3} brachte.",
        "stake" to "Führung und Aufsicht halten {0} der Aktien.",
        "customer" to "Der größte Kunde steht für {0} des Umsatzes.",
        "backlog" to "Fest zugesagt sind Aufträge über {0}.",
        "backlog.change" to "Fest zugesagt sind Aufträge über {0}, {1} zum Vorjahr.",
        "cancelled" to "Die Kündigung eines wichtigen Vertrags wurde am {0} gemeldet.",
        "doubt" to "Der Bericht nennt Zweifel, ob die Firma fortbestehen kann.",
        "weakness" to "Der Bericht nennt eine Schwäche in der internen Kontrolle der Zahlen.",
        "new.1" to "Neu gegenüber dem Vorjahr ist ein Risiko:",
        "new.all" to "Neu gegenüber dem Vorjahr sind {0} Risiken:",
        "new.n" to "Neu gegenüber dem Vorjahr sind {0} Risiken. Darunter:",
        "same" to "Gegenüber dem Vorjahr kam kein Risiko dazu.",
        "first" to "Diese Risiken nennt die Firma zuerst:",
        "case.1" to "Der Bericht nennt ein Gerichtsverfahren:",
        "case.all" to "Der Bericht nennt {0} Gerichtsverfahren:",
        "case.n" to "Der Bericht nennt {0} Gerichtsverfahren. Darunter:",
    )

    private val EN = mapOf(
        "title" to "What the numbers do not show",
        "sub" to "Product, management, contracts and risks",
        "sub.checked" to "{0} of 4 checked by yourself",
        "loading" to "Reading the company's filings.",
        "contact" to "For US companies the app reads the mandatory filings here. The US securities regulator asks for a contact address, which you enter under Access.",
        "foreign" to "The app does not read an annual report for this company. You can answer the questions with the report on the company's website.",
        "nothing" to "The app found nothing about this in the filings.",
        "failed" to "Some of the filings could not be reached. The app tries again the next time you open the page.",
        "source" to "From the mandatory filings with the US securities regulator SEC, annual report of {0}. Quotes are in the company's own words. The management's stake comes from Yahoo Finance.",
        "alert" to "Read first",
        "check" to "Checked by yourself",
        "check.note" to "A tick expires with the next annual report.",
        "translate" to "Translate quotes",
        "t.PRODUCT" to "Product",
        "t.MANAGEMENT" to "Management",
        "t.CONTRACTS" to "Contracts",
        "t.RISKS" to "Risks",
        "q.PRODUCT" to "Do you understand what customers pay for and why they do not go to a competitor?",
        "q.MANAGEMENT" to "Has the management kept its promises, and does it earn together with the shareholders?",
        "q.CONTRACTS" to "What happens if the largest customer or supplier drops out?",
        "q.RISKS" to "Which risk could really endanger the company, and how much of it do you carry?",
        "business" to "This is how the company describes its business:",
        "segment" to "The largest segment {0} brings {1} of revenue.",
        "competitors" to "It names as competitors: {0}",
        "competition" to "About its competition it writes:",
        "leaves.CEO" to "A change of the chief executive was reported on {0}.",
        "leaves.CFO" to "A change of the chief financial officer was reported on {0}.",
        "leaves.CEO_CFO" to "A change of the chief executive and the chief financial officer was reported on {0}.",
        "pay" to "The chief executive's pay was {1} in {0}.",
        "pay.both" to "The chief executive's pay was {1} in {0} ({2}), the stock returned {3}.",
        "pay.against" to "The chief executive's pay rose to {1} in {0} ({2}) while the stock returned {3}.",
        "stake" to "Management and directors hold {0} of the shares.",
        "customer" to "The largest customer accounts for {0} of revenue.",
        "backlog" to "Firmly committed orders amount to {0}.",
        "backlog.change" to "Firmly committed orders amount to {0}, {1} on the year before.",
        "cancelled" to "The termination of an important agreement was reported on {0}.",
        "doubt" to "The report mentions doubts whether the company can continue to exist.",
        "weakness" to "The report mentions a weakness in the internal control of the figures.",
        "new.1" to "One risk is new compared with last year:",
        "new.all" to "{0} risks are new compared with last year:",
        "new.n" to "{0} risks are new compared with last year. Among them:",
        "same" to "No risk was added compared with last year.",
        "first" to "The company names these risks first:",
        "case.1" to "The report mentions one court case:",
        "case.all" to "The report mentions {0} court cases:",
        "case.n" to "The report mentions {0} court cases. Among them:",
    )
}
