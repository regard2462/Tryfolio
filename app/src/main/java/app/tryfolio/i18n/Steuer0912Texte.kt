package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Steuerseite (09.12.2026): Vorabpauschale fuers eigene Depot, Quellensteuer auf Auslandsdividenden, CSV der Buchungen
// mit Steuer. Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Steuer0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "vap.titel" to "Vorabpauschale {0}",
        "vap.infoTitel" to "Vorabpauschale",
        "vap.info" to "Thesaurierende ETFs zahlen nichts aus, das Finanzamt rechnet trotzdem einen Mindestertrag an. Das ist die Vorabpauschale.\n" +
            "• Basisertrag: Wert am 1. Januar mal Basiszins mal 0,7\n" +
            "• Höchstens der Wertzuwachs des Jahres plus Ausschüttungen, abzüglich der Ausschüttungen\n" +
            "• Kauf im Jahr: für jeden vollen Monat vor dem Kaufmonat ein Zwölftel weniger\n" +
            "• Danach Teilfreistellung (Aktienfonds 30 %), Verlusttopf der sonstigen Erträge und Sparer-Pauschbetrag des Folgejahres\n" +
            "• Fällig am ersten Werktag des Folgejahres, die Bank bucht die Steuer vom Verrechnungskonto ab\n" +
            "• Schätzung mit dem heutigen Kurs als Jahresendkurs, das Übungsdepot bucht nichts. Kirchensteuer fehlt\n" +
            "• Grundlage: § 18 InvStG, Basiszins laut Bundesfinanzministerium",
        "vap.hint.wert" to "Kurs am 1. Januar {0}, Teilfreistellung {1}",
        "vap.hint.deckel" to ", durch den Wertzuwachs begrenzt",
        "vap.hint.unterjaehrig" to ", anteilig nach Kaufmonat",
        "vap.hint.aus" to ", abzüglich {0} Ausschüttung",
        "vap.summe" to "Vorabpauschale gesamt",
        "vap.pflicht" to "Steuerpflichtig nach Teilfreistellung",
        "vap.topf" to "Verlusttopf sonstige Erträge",
        "vap.freibetrag" to "Sparer-Pauschbetrag {0}",
        "vap.nach" to "Steuerpflichtig nach Abzug",
        "vap.steuer" to "Geschätzte Steuer im Januar {0}",
        "vap.konto" to "Verrechnungskonto",
        "vap.reicht" to "{0}, reicht",
        "vap.reichtNicht" to "{0}, reicht nicht, es fehlen {1}",
        "vap.basiszins" to "Basiszins {0}",
        "vap.basiszinsGeschaetzt" to "Für {0} noch nicht festgesetzt, es gilt der Satz von {1}",

        "qst.titel" to "Quellensteuer auf Auslandsdividenden",
        "qst.infoTitel" to "Quellensteuer",
        "qst.info" to "Ausländische Staaten behalten auf Dividenden eine Quellensteuer ein. Deutschland rechnet sie nur bis zu einem Satz auf die Abgeltungsteuer an, den Rest holst du beim Quellenstaat zurück.\n" +
            "• Gesetzlich: Satz nach dem Recht des Staates\n" +
            "• Anrechenbar: Satz, bis zu dem die Bank auf die Abgeltungsteuer anrechnet (Doppelbesteuerungsabkommen)\n" +
            "• Rückforderbar: gesetzlicher minus anrechenbarer Satz, Antrag beim Quellenstaat\n" +
            "• Beträge aus den erwarteten Dividenden der nächsten zwölf Monate, bei vollem gesetzlichem Satz. Behält der Broker schon den ermäßigten Satz ein, bleibt weniger zurückzuholen\n" +
            "• Das Übungsdepot bucht keine Quellensteuer\n" +
            "• Quelle: Bundeszentralamt für Steuern, Anrechenbarkeit der Quellensteuer auf Dividenden und Zinsen, Stand 1. Januar 2026",
        "qst.summe.dividenden" to "Erwartete Dividenden, 12 Monate",
        "qst.summe.einbehalten" to "Einbehalten bei vollem Satz",
        "qst.summe.angerechnet" to "Auf die Steuer angerechnet",
        "qst.summe.zurueck" to "Höchstens rückforderbar",
        "qst.zeile.hint" to "{0}, gesetzlich {1}, anrechenbar {2}",
        "qst.ohne" to "Ohne Angabe in der Übersicht: {0}",
        "qst.detail" to "Land: {0}\nGesetzlicher Satz: {1} (BZSt: {2})\nNach Abkommen höchstens: {3}\nAnrechenbar: {4} (BZSt: {5})\nRückforderbar: {6} Prozentpunkte\nQuelle: BZSt, Stand 1. Januar 2026, Seite {7}",
        "qst.detail.hinweis" to "\n{0} Quelle: {1}",
        "qst.detail.teilweise" to "\nDie Rückforderung greift ganz oder teilweise, der Betrag ist eine Obergrenze.",
        "qst.w8ben" to "W-8BEN liegt vor",
        "qst.w8ben.hint" to "USA: Broker behält 15 % statt 30 % ein, dann ist nichts zurückzufordern",
        "qst.detail.w8ben.an" to "\nMit W-8BEN behält der Broker nur den Abkommenssatz ein. {0}",
        "qst.detail.w8ben.aus" to "\nOhne W-8BEN gilt der gesetzliche Satz, der Abkommenssatz lässt sich dann zurückholen. {0}",

        "csv.titel" to "Buchungen mit Steuer (CSV)",
        "csv.unter" to "{0} Buchungen, Steuer und Quellensteuer je Zeile",
        "csv.fertig" to "{0} Buchungen exportiert",
        "csv.hinweis" to "Betrag mit Vorzeichen wie auf dem Verrechnungskonto. Quellensteuer steht nur bei übernommenen Auslandsdividenden, sonst bleibt die Spalte leer.",
    )

    private val EN = mapOf(
        "vap.titel" to "Advance lump sum {0}",
        "vap.infoTitel" to "Advance lump sum (Vorabpauschale)",
        "vap.info" to "Accumulating ETFs pay nothing out, but the tax office still assumes a minimum return. That is the Vorabpauschale.\n" +
            "• Base return: value on 1 January times base rate times 0.7\n" +
            "• At most the gain in value over the year plus distributions, minus the distributions\n" +
            "• Bought during the year: one twelfth less for each full month before the month of purchase\n" +
            "• Then partial exemption (equity funds 30%), loss pot for other income and next year's savings allowance\n" +
            "• Due on the first working day of the following year, the bank debits the tax from the settlement account\n" +
            "• Estimate that uses today's price as the year-end price, the practice account books nothing. Church tax is not included\n" +
            "• Basis: section 18 InvStG, base rate set by the Federal Ministry of Finance",
        "vap.hint.wert" to "Price on 1 January {0}, partial exemption {1}",
        "vap.hint.deckel" to ", capped by the gain in value",
        "vap.hint.unterjaehrig" to ", pro rata by purchase month",
        "vap.hint.aus" to ", minus {0} distributions",
        "vap.summe" to "Advance lump sum total",
        "vap.pflicht" to "Taxable after partial exemption",
        "vap.topf" to "Loss pot other income",
        "vap.freibetrag" to "Savings allowance {0}",
        "vap.nach" to "Taxable after deduction",
        "vap.steuer" to "Estimated tax in January {0}",
        "vap.konto" to "Settlement account",
        "vap.reicht" to "{0}, sufficient",
        "vap.reichtNicht" to "{0}, not sufficient, {1} short",
        "vap.basiszins" to "Base rate {0}",
        "vap.basiszinsGeschaetzt" to "Not yet set for {0}, the rate of {1} applies",

        "qst.titel" to "Withholding tax on foreign dividends",
        "qst.infoTitel" to "Withholding tax",
        "qst.info" to "Foreign countries withhold tax on dividends. Germany credits it against the flat tax only up to a rate, you reclaim the rest from the source country.\n" +
            "• Statutory: rate under the law of the country\n" +
            "• Creditable: rate up to which the bank credits against the flat tax (tax treaty)\n" +
            "• Reclaimable: statutory minus creditable rate, application to the source country\n" +
            "• Amounts from the expected dividends of the next twelve months at the full statutory rate. If the broker already withholds the reduced rate, less is left to reclaim\n" +
            "• The practice account books no withholding tax\n" +
            "• Source: German Federal Central Tax Office, creditability of withholding tax on dividends and interest, as of 1 January 2026",
        "qst.summe.dividenden" to "Expected dividends, 12 months",
        "qst.summe.einbehalten" to "Withheld at the full rate",
        "qst.summe.angerechnet" to "Credited against tax",
        "qst.summe.zurueck" to "Reclaimable at most",
        "qst.zeile.hint" to "{0}, statutory {1}, creditable {2}",
        "qst.ohne" to "Not in the overview: {0}",
        "qst.detail" to "Country: {0}\nStatutory rate: {1} (BZSt: {2})\nTreaty maximum: {3}\nCreditable: {4} (BZSt: {5})\nReclaimable: {6} percentage points\nSource: BZSt, as of 1 January 2026, page {7}",
        "qst.detail.hinweis" to "\n{0} Quelle: {1}",
        "qst.detail.teilweise" to "\nThe refund applies in full or in part, the amount is an upper limit.",
        "qst.w8ben" to "W-8BEN on file",
        "qst.w8ben.hint" to "US: the broker withholds 15% instead of 30%, so there is nothing to reclaim",
        "qst.detail.w8ben.an" to "\nWith a W-8BEN the broker withholds only the treaty rate. {0}",
        "qst.detail.w8ben.aus" to "\nWithout a W-8BEN the statutory rate applies, the part above the treaty rate can be reclaimed. {0}",

        "csv.titel" to "Transactions with tax (CSV)",
        "csv.unter" to "{0} transactions, tax and withholding tax per row",
        "csv.fertig" to "{0} transactions exported",
        "csv.hinweis" to "Amount with sign as on the settlement account. Withholding tax appears only for imported foreign dividends, otherwise the column stays empty.",
    )
}
