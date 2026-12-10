package app.tryfolio.i18n

import app.tryfolio.data.Lang
import app.tryfolio.engine.Laender083

// Texte der elf Weltbank-Zeilen im Laenderblatt (Wirtschaftsstruktur und Schuldentragfaehigkeit) und der Hinweis auf
// SIPRI bei den Militaerausgaben (0.83). Ein Schluessel je Text, lb.<NAME> Bezeichnung, info.<NAME> Erklaerung; der Test
// vergleicht beide Sprachen.
internal object Laender083Texte {

    fun text(deutsch: Boolean, key: String): String = (if (deutsch) DE else EN)[key] ?: ""

    fun t(key: String): String = text(I18n.lang == Lang.DE, key)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    fun label(k: Laender083.Kennzahl): String = t("lb." + k.name)

    fun info(k: Laender083.Kennzahl): String = t("info." + k.name)

    private val DE = mapOf(
        "lb.BOERSENWERT_USD" to "Börsenwert in Dollar",
        "lb.AKTIENHANDEL" to "Aktienhandel zum BIP",
        "lb.AKTIENZUFLUSS" to "Aktienzuflüsse netto",
        "lb.HANDELSOFFENHEIT" to "Handelsoffenheit",
        "lb.SPARQUOTE" to "Sparquote",
        "lb.INVESTITIONSQUOTE" to "Investitionsquote",
        "lb.FAULE_KREDITE" to "Faule Bankkredite",
        "lb.BANKEIGENKAPITAL" to "Eigenkapital der Banken",
        "lb.PRIVATKREDITE" to "Kredite an Private",
        "lb.AUSLANDSSCHULDEN" to "Auslandsschulden",
        "lb.AUSLANDSSCHULDENDIENST" to "Auslandsschuldendienst",
        "info.BOERSENWERT_USD" to "Marktwert aller an inländischen Börsen gelisteten inländischen Firmen in US-Dollar am Jahresende. Zeigt die absolute Größe des Aktienmarkts.\n\n• Der Wert in Prozent des BIP steht unter Börsenwert zum BIP.\n• Der Betrag bleibt in Dollar und wird nicht in die Anzeigewährung umgerechnet.",
        "info.AKTIENHANDEL" to "Wert aller im Jahr gehandelten Aktien in Prozent des BIP. Zeigt, wie rege Aktien gehandelt werden.\n\n• Hohe Werte heißen viel Umschlag, niedrige einen Markt mit wenig Handel.\n• Käufe und Verkäufe zählen mit, Werte über 100 % sind möglich.",
        "info.AKTIENZUFLUSS" to "Netto-Zufluss ausländischen Kapitals in Aktien und Aktienzertifikate des Landes in US-Dollar im Jahr. Direktinvestitionen zählen nicht dazu.\n\n• Positiv heißt Zufluss, negativ Abfluss.\n• Die Werte schwanken stark von Jahr zu Jahr.",
        "info.HANDELSOFFENHEIT" to "Exporte plus Importe von Waren und Diensten in Prozent des BIP. Zeigt, wie stark die Wirtschaft mit dem Ausland verflochten ist.\n\n• Kleine Länder und Handelsdrehscheiben haben strukturell hohe Werte.\n• Werte über 100 % sind möglich.",
        "info.SPARQUOTE" to "Bruttoersparnis der Volkswirtschaft in Prozent des BIP, also das Einkommen abzüglich Konsum von Haushalten und Staat.\n\n• Eine hohe Sparquote finanziert Investitionen aus eigener Kraft.\n• Eine niedrige macht das Land von ausländischem Kapital abhängig.",
        "info.INVESTITIONSQUOTE" to "Bruttoinvestitionen in Prozent des BIP: Maschinen, Gebäude, Straßen und Lagerbestände.\n\n• Hohe Werte stützen das künftige Wachstum.\n• Der Unterschied zur Sparquote entspricht ungefähr der Leistungsbilanz.",
        "info.FAULE_KREDITE" to "Anteil der notleidenden Kredite an allen Krediten der Banken in Prozent. Notleidend heißt: Zinsen oder Tilgung sind überfällig, meist seit 90 Tagen.\n\n• Hohe Werte belasten Gewinn und Eigenkapital der Banken.\n• Die Abgrenzung unterscheidet sich je Land.",
        "info.BANKEIGENKAPITAL" to "Eigenkapital der Banken in Prozent ihrer Aktiva. Ein höherer Wert heißt mehr Puffer für Verluste.\n\nLänder grenzen Eigenkapital und Aktiva verschieden ab, die Werte sind nur bedingt vergleichbar.",
        "info.PRIVATKREDITE" to "Kredite von Banken und anderen Finanzinstituten an Unternehmen und Haushalte in Prozent des BIP.\n\n• Hohe Werte zeigen einen tiefen Kreditmarkt.\n• Ein rascher Anstieg gilt als Warnzeichen für eine Kreditblase.",
        "info.AUSLANDSSCHULDEN" to "Gesamte Auslandsschulden von Staat und Privaten in US-Dollar: Verbindlichkeiten gegenüber Gebietsfremden, die in Geld, Gütern oder Diensten zu tilgen sind.\n\n• Die Weltbank führt die Reihe nur für Länder mit niedrigem und mittlerem Einkommen.\n• Der Betrag bleibt in Dollar und wird nicht in die Anzeigewährung umgerechnet.",
        "info.AUSLANDSSCHULDENDIENST" to "Zinsen und Tilgung auf Auslandsschulden in Prozent der Exporte von Waren, Diensten und Einkommen. Ein hoher Wert heißt: Ein großer Teil der Deviseneinnahmen geht an Gläubiger.\n\nDie Weltbank führt die Reihe nur für Länder mit niedrigem und mittlerem Einkommen.",
        "sipri.hinweis" to "Die Zahl stammt aus der SIPRI Military Expenditure Database. Die Weltbank gibt sie unter den Bedingungen von SIPRI weiter.",
        "sipri.quelle" to "SIPRI Military Expenditure Database",
    )

    private val EN = mapOf(
        "lb.BOERSENWERT_USD" to "Market cap in dollars",
        "lb.AKTIENHANDEL" to "Stock trading to GDP",
        "lb.AKTIENZUFLUSS" to "Net equity inflows",
        "lb.HANDELSOFFENHEIT" to "Trade openness",
        "lb.SPARQUOTE" to "Savings rate",
        "lb.INVESTITIONSQUOTE" to "Investment rate",
        "lb.FAULE_KREDITE" to "Bad bank loans",
        "lb.BANKEIGENKAPITAL" to "Bank capital",
        "lb.PRIVATKREDITE" to "Credit to the private sector",
        "lb.AUSLANDSSCHULDEN" to "External debt",
        "lb.AUSLANDSSCHULDENDIENST" to "External debt service",
        "info.BOERSENWERT_USD" to "Market value of all domestic companies listed on domestic exchanges in US dollars at year end. Shows the absolute size of the stock market.\n\n• The value in percent of GDP is under Market cap to GDP.\n• The amount stays in dollars and is not converted into the display currency.",
        "info.AKTIENHANDEL" to "Value of all shares traded in the year in percent of GDP. Shows how actively the stock market is traded.\n\n• High values mean heavy turnover, low values a market with little trading.\n• Buys and sells both count, so values above 100% are possible.",
        "info.AKTIENZUFLUSS" to "Net inflow of foreign capital into the country's shares and depositary receipts in US dollars for the year. Direct investment is not included.\n\n• Positive means inflow, negative means outflow.\n• The values swing strongly from year to year.",
        "info.HANDELSOFFENHEIT" to "Exports plus imports of goods and services in percent of GDP. Shows how closely the economy is tied to the rest of the world.\n\n• Small countries and trade hubs have structurally high values.\n• Values above 100% are possible.",
        "info.SPARQUOTE" to "Gross savings of the economy in percent of GDP, that is income minus consumption of households and government.\n\n• A high savings rate funds investment from within.\n• A low one makes the country depend on foreign capital.",
        "info.INVESTITIONSQUOTE" to "Gross investment in percent of GDP: machinery, buildings, roads and inventories.\n\n• High values support future growth.\n• The gap to the savings rate roughly equals the current account.",
        "info.FAULE_KREDITE" to "Share of nonperforming loans in all bank loans in percent. Nonperforming means interest or repayment is overdue, usually for 90 days.\n\n• High values weigh on bank profit and capital.\n• The definition differs by country.",
        "info.BANKEIGENKAPITAL" to "Bank capital in percent of bank assets. A higher value means a bigger buffer against losses.\n\nCountries define capital and assets differently, so the values are only partly comparable.",
        "info.PRIVATKREDITE" to "Loans from banks and other financial institutions to companies and households in percent of GDP.\n\n• High values show a deep credit market.\n• A rapid rise is seen as a warning sign of a credit bubble.",
        "info.AUSLANDSSCHULDEN" to "Total external debt of government and private borrowers in US dollars: liabilities to non-residents that are repaid in money, goods or services.\n\n• The World Bank reports the series only for low and middle income countries.\n• The amount stays in dollars and is not converted into the display currency.",
        "info.AUSLANDSSCHULDENDIENST" to "Interest and repayment on external debt in percent of exports of goods, services and income. A high value means a large part of foreign currency earnings goes to creditors.\n\nThe World Bank reports the series only for low and middle income countries.",
        "sipri.hinweis" to "The figure comes from the SIPRI Military Expenditure Database. The World Bank passes it on under SIPRI's terms.",
        "sipri.quelle" to "SIPRI Military Expenditure Database",
    )
}
