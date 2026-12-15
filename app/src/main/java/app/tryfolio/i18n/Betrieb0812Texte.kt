package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte vom 08.12.2026 (0.88): Quartalszahlen je Segment und Betriebskennzahlen aus dem 10-Q (market/QuartalsXbrl.kt), als Zeilen
// im Abschnitt "Wovon sie lebt". Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Betrieb0812Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "kopf" to "Quartal {0}",
        "segmente" to "Umsatz nach Segment",
        "regionen" to "Umsatz nach Region",
        "betrieb" to "Betriebskennzahlen",
        "vorjahr" to "{0} zum Vorjahr",
        "vorjahrWert" to "Vorjahr {0}",
        "bk.stores" to "Filialen",
        "bk.restaurants" to "Restaurants",
        "bk.subscribers" to "Abonnenten",
        "bk.members" to "Mitglieder",
        "bk.memberships" to "Mitgliedschaften",
        "bk.branches" to "Filialen",
        "bk.locations" to "Standorte",
        "bk.hotels" to "Hotels",
        "bk.properties" to "Immobilien",
        "bk.vehicles" to "Fahrzeuge",
        "bk.warehouses" to "Warehouse-Märkte",
        "bk.clubs" to "Clubs",
        "bk.paidmembers" to "Zahlende Mitglieder",
        "bk.paidmemberships" to "Zahlende Mitgliedschaften",
        "bk.paidsubscribers" to "Zahlende Abonnenten",
        "bk.activeusers" to "Aktive Nutzer",
        "bk.monthlyactiveusers" to "Monatlich aktive Nutzer",
        "bk.dailyactiveusers" to "Täglich aktive Nutzer",
        "bk.activecustomers" to "Aktive Kunden",
        "bk.customeraccounts" to "Kundenkonten",
        "bk.customers" to "Kunden",
        "info.titel" to "Quartalszahlen aus dem 10-Q",
        "info.text" to "Quelle ist der letzte Quartalsbericht (10-Q) bei der SEC, Angaben aus dem XBRL-Teil.\n\nSegmente erscheinen nur, wenn ihre Summe 90 bis 110 % des Konzernumsatzes im Quartal ergibt. Der Anteil ist Segmentumsatz geteilt durch Konzernumsatz, die Veränderung vergleicht mit dem Vorjahresquartal.\n\nBetriebskennzahlen stehen nur da, wenn die Firma sie im XBRL-Teil meldet, etwa Filialen oder Abonnenten. Viele Firmen nennen sie nur im Text, dann fehlen sie hier.",
        "info.konzern" to "Konzernumsatz im Quartal: {0}, {1} zum Vorjahresquartal.",
    )

    private val EN = mapOf(
        "kopf" to "Quarter {0}",
        "segmente" to "Revenue by segment",
        "regionen" to "Revenue by region",
        "betrieb" to "Operating metrics",
        "vorjahr" to "{0} year over year",
        "vorjahrWert" to "Prior year {0}",
        "bk.stores" to "Stores",
        "bk.restaurants" to "Restaurants",
        "bk.subscribers" to "Subscribers",
        "bk.members" to "Members",
        "bk.memberships" to "Memberships",
        "bk.branches" to "Branches",
        "bk.locations" to "Locations",
        "bk.hotels" to "Hotels",
        "bk.properties" to "Properties",
        "bk.vehicles" to "Vehicles",
        "bk.warehouses" to "Warehouses",
        "bk.clubs" to "Clubs",
        "bk.paidmembers" to "Paid members",
        "bk.paidmemberships" to "Paid memberships",
        "bk.paidsubscribers" to "Paid subscribers",
        "bk.activeusers" to "Active users",
        "bk.monthlyactiveusers" to "Monthly active users",
        "bk.dailyactiveusers" to "Daily active users",
        "bk.activecustomers" to "Active customers",
        "bk.customeraccounts" to "Customer accounts",
        "bk.customers" to "Customers",
        "info.titel" to "Quarterly figures from the 10-Q",
        "info.text" to "The source is the latest quarterly report (10-Q) at the SEC, taken from the XBRL part.\n\nSegments appear only if their sum is 90 to 110% of group revenue for the quarter. The share is segment revenue divided by group revenue, the change compares with the same quarter a year earlier.\n\nOperating metrics appear only if the company reports them in the XBRL part, such as stores or subscribers. Many companies give them only in the text, then they are missing here.",
        "info.konzern" to "Group revenue in the quarter: {0}, {1} year over year.",
    )
}
