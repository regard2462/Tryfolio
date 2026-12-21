package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the comprehensibility corrections (0.81). One key per text, placeholders {0}, {1};
// the test compares both languages.
internal object Verstaendnis081Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In the chosen language
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Block Einschätzungen im Überblick: one line per source
        "sb.titel" to "Einschätzungen",
        "sb.keine" to "Keine Anlageberatung",
        "sb.keineDaten" to "Keine Daten",
        "sb.keineEinordnung" to "Keine Einordnung",
        "sb.widerspruch" to "Die Einschätzungen widersprechen sich.",
        "sb.modelle" to "Bewertungsmodelle",
        "sb.modelle.n" to "{0} Modelle, Median {1}",
        "sb.analysten" to "Analysten",
        "sb.an.n1" to "1 Einschätzung",
        "sb.an.n" to "{0} Einschätzungen",
        "sb.an.kaufen" to "Raten zum Kauf",
        "sb.an.halten" to "Raten zum Halten",
        "sb.an.verkaufen" to "Raten zum Verkauf",
        "sb.lev" to "Levermann",
        "sb.lev.ja" to "Kaufschwelle erreicht",
        "sb.lev.mittel" to "Unter der Kaufschwelle",
        "sb.lev.nein" to "Punktsumme negativ",
        "sb.waage" to "Waage",
        "sb.waage.hint" to "Positive gegen negative Punkte aus {0}",
        "sb.stufe" to "Einstufung: {0}",
        // What a value means, visible without tapping
        "v.lev" to "Zählt Punkte für Gewinn, Bewertung, Analysten und Kursverlauf. Erst ab der Kaufschwelle spricht das System für einen Kauf.",
        "v.lynch" to "Ordnet die Firma einem Typ zu, je Typ gelten andere Maßstäbe.",
        "v.pio" to "Prüft in bis zu neun Punkten, wie gesund die Bilanz gegenüber dem Vorjahr wirkt.",
        "v.pio.fehlt" to "Gezählt werden {0} prüfbare Punkte, {1} entfallen mangels Daten.",
        "v.alt" to "Vergleicht die Bilanz mit Pleite- und gesunden Firmen. Je höher der Wert, desto sicherer.",
        "v.ben.auf" to "Die Zahlen ähneln denen von Firmen mit geschönten Gewinnen.",
        "v.ben.un" to "Die Zahlen sehen nicht nach geschönten Gewinnen aus.",
        // Derivatives
        "dv.amGeld" to "Nahe am Kurs",
        "dv.nachAbstand" to "Nach Abstand zum Kurs",
        "dv.delta" to "Delta: Anteil der Aktienbewegung, den der Schein mitmacht. Nahe 0 kaum wert, 1 tief im Geld. Lange Laufzeiten weit vom Kurs können ebenfalls 0,5 haben.",
        "dv.ko" to "Hebel: Vielfaches der Aktienbewegung. Abstand: So weit darf der Kurs bis zur Schwelle laufen.",
        "dv.total" to "Totalverlust möglich: Berührt der Kurs die Schwelle, endet das Produkt sofort.",
        "dv.calls" to "Long",
        "dv.puts" to "Short",
        "dv.verfall" to "Verfall {0}",
        "dv.stueck" to "1 Stück entspricht {0} des Basiswerts. Der Preis gilt je Stück.",
        // Order window
        "tk.menge" to "Menge: {0} Stück",
        "tk.mengeFehlt" to "Menge fehlt",
        "tk.ganze" to "Nur ganze Stück möglich",
        "tk.limitFehlt" to "Limitpreis fehlt",
        "tk.nurLimit" to "Börse geschlossen: oben Limit wählen",
        "tk.stoppFehlt" to "Stoppkurs fehlt",
        "tk.trailFehlt" to "Abstand fehlt, erlaubt sind bis 50 %",
        // Stock finder
        "af.von100" to "Punktzahl von 100",
        // Copytrading: first page
        "cp.was" to "Copytrading zeigt, was US-Abgeordnete, Senatoren, die Regierung und bekannte Investoren kaufen und verkaufen. Die Meldungen sind öffentlich und kommen mit Verzögerung.",
        "cp.hinweis" to "Die Berichte der Politiker dürfen nur privat genutzt werden. Mit „Bestätigen“ sagst du das zu. Die App fragt danach nicht mehr.",
        // Globe, situation, outlook
        "gl.wachstum" to "Wachstum des realen BIP gegenüber dem Vorjahr, Quelle IWF. Rot: Schrumpfung, grün: Wachstum.",
        "gl.ausblick" to "IWF-Prognose: Wachstum im Folgejahr minus Wachstum im gewählten Jahr, in Prozentpunkten. Grün: beschleunigt, rot: bremst.",
        "gl.inflation" to "Preisanstieg gegenüber dem Vorjahr, Quelle IWF. Je ockerer, desto höher.",
        "lg.kopf" to "Kennzahlen, die ihre Warnschwelle überschreiten, aus Konjunktur, Zinsen, Geopolitik, Rohstoffen, Klima und Technik.",
        "lg.zuLand" to "Zu {0}",
        "ag.ohne" to "Ohne Angabe, zu wenige Einträge: {0}",
        // Trading calendar
        "kal.termine" to "Termine",
        // Who trades the security: source of the figures
        "wh.quelle" to "Quelle: {0}, 12 Monate",
    )

    private val EN = mapOf(
        "sb.titel" to "Assessments",
        "sb.keine" to "Not investment advice",
        "sb.keineDaten" to "No data",
        "sb.keineEinordnung" to "No assessment",
        "sb.widerspruch" to "The assessments disagree.",
        "sb.modelle" to "Valuation models",
        "sb.modelle.n" to "{0} models, median {1}",
        "sb.analysten" to "Analysts",
        "sb.an.n1" to "1 estimate",
        "sb.an.n" to "{0} estimates",
        "sb.an.kaufen" to "Advise buying",
        "sb.an.halten" to "Advise holding",
        "sb.an.verkaufen" to "Advise selling",
        "sb.lev" to "Levermann",
        "sb.lev.ja" to "Buy threshold reached",
        "sb.lev.mittel" to "Below the buy threshold",
        "sb.lev.nein" to "Score negative",
        "sb.waage" to "Net score",
        "sb.waage.hint" to "Positive against negative points from {0}",
        "sb.stufe" to "Rating: {0}",
        "v.lev" to "Counts points for earnings, valuation, analysts and price trend. Only above the buy threshold does the system favor buying.",
        "v.lynch" to "Sorts the company into a type, each type has its own yardstick.",
        "v.pio" to "Checks in up to nine points how healthy the balance sheet looks against the prior year.",
        "v.pio.fehlt" to "{0} checkable points count, {1} dropped for lack of data.",
        "v.alt" to "Compares the balance sheet with failed and healthy firms. The higher the value, the safer.",
        "v.ben.auf" to "The figures resemble those of companies with inflated earnings.",
        "v.ben.un" to "The figures do not look like inflated earnings.",
        "wh.quelle" to "Source: {0}, 12 months",
        "dv.amGeld" to "Near the price",
        "dv.nachAbstand" to "By distance from the price",
        "kal.termine" to "Dates",
        "gl.wachstum" to "Growth of real GDP against the prior year, source IMF. Red: contraction, green: growth.",
        "gl.ausblick" to "IMF forecast: growth in the following year minus growth in the chosen year, in percentage points. Green: accelerating, red: slowing.",
        "gl.inflation" to "Price increase against the prior year, source IMF. The more ochre, the higher.",
        "lg.kopf" to "Indicators above their warning threshold, from economy, interest rates, geopolitics, commodities, climate and technology.",
        "lg.zuLand" to "To {0}",
        "ag.ohne" to "No entry, too few entries: {0}",
        "cp.was" to "Copytrading shows what US representatives, senators, the government and well-known investors buy and sell. The filings are public and arrive with a delay.",
        "cp.hinweis" to "The politicians' reports may only be used privately. With “Confirm” you agree to that. The app does not ask again.",
        "af.von100" to "score out of 100",
        "dv.calls" to "Long",
        "dv.puts" to "Short",
        "dv.verfall" to "Expiry {0}",
        "dv.stueck" to "1 piece equals {0} of the underlying. The price is per piece.",
        "tk.menge" to "Quantity: {0} pieces",
        "tk.mengeFehlt" to "Quantity missing",
        "tk.ganze" to "Whole pieces only",
        "tk.limitFehlt" to "Limit price missing",
        "tk.nurLimit" to "Market closed: choose Limit above",
        "tk.stoppFehlt" to "Stop price missing",
        "tk.trailFehlt" to "Distance missing, up to 50 % allowed",
        "dv.delta" to "Delta: share of the stock move the warrant follows. Near 0 hardly worth anything, 1 deep in the money. Long maturities far from the price can also show 0.5.",
        "dv.ko" to "Leverage: multiple of the stock move. Distance: how far the price may run to the barrier.",
        "dv.total" to "Total loss possible: if the price touches the barrier, the product ends at once.",
    )
}
