package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Bilanzqualitaet aus Jahresabschluessen: Piotroski-F-Score (neun Ja-Nein-Pruefungen zu Gewinn, Verschuldung und
// Effizienz, Joseph Piotroski 2000) und Altman-Z-Score (Insolvenznaehe aus Bilanzkennzahlen, Edward Altman: Fassung
// von 1968 fuer boersennotierte Hersteller, Z'' fuer andere Firmen). Fuer Banken, Versicherer und andere Finanzwerte
// passen beide nicht, weil deren Bilanzen anders aufgebaut sind, fuer Immobiliengesellschaften Altman nicht.
// Betraege in der Berichtswaehrung.
object Qualitaet {

    // Felder des Yahoo-Endpunkts ws/fundamentals-timeseries (Jahreswerte).
    val FELDER = listOf(
        "annualNetIncome", "annualTotalAssets", "annualOperatingCashFlow", "annualLongTermDebt", "annualCurrentAssets",
        "annualCurrentLiabilities", "annualOrdinarySharesNumber", "annualShareIssued", "annualGrossProfit", "annualTotalRevenue",
        // [08.12.] Bei manchen Werten (Apple, Nvidia) fuehrt Yahoo den Gesamtumsatz leer, den operativen Umsatz aber gefuellt
        "annualOperatingRevenue",
        "annualWorkingCapital", "annualRetainedEarnings", "annualEBIT", "annualOperatingIncome", "annualTotalLiabilitiesNetMinorityInterest",
        "annualInterestExpense", "annualTaxRateForCalcs", "annualInvestedCapital", "annualCapitalExpenditure", "annualFreeCashFlow",
        // Forschung und Entwicklung, Aktienrueckkaeufe
        "annualResearchAndDevelopment", "annualRepurchaseOfCapitalStock",
        // [0.83] Gezahlte Dividenden (negativ gemeldet), erst die Summe, sonst nur Stammaktien
        "annualCashDividendsPaid", "annualCommonStockDividendPaid",
        "trailingOperatingCashFlow", "trailingFreeCashFlow", "annualDilutedEPS",
        "annualNetPPE", "annualTotalDebt", "annualCashCashEquivalentsAndShortTermInvestments", "annualCashAndCashEquivalents",
        // [0.78] Beneish-M-Score (Beneish.kt)
        "annualAccountsReceivable", "annualReceivables", "annualDepreciationAndAmortization", "annualSellingGeneralAndAdministration",
        "annualCurrentDebt", "annualIncomeTaxPayable",
        // [0.90] Montier C-Score, Mohanram G-Score: Vorraete, sonstiges Umlaufvermoegen, Sachanlagen brutto, Vertriebs- und Marketingkosten
        "annualInventory", "annualOtherCurrentAssets", "annualGrossPPE", "annualSellingAndMarketingExpense",
        // [0.90] Bank- und Net-Cash-Modelle (Bewertungsmodelle090): Eigenkapital der Stammaktionaere, Tangible Book Value, Eigenkapitaleffekt
        // ohne Gewinnruecklage (Entsprechung zum AOCI), Gewinn der Stammaktionaere, Wertpapiere (Kiyohara), Vorsteuergewinn und Kreditvorsorge
        // (P/PPNR). Probe 15.12.2026: JPM, DBK.DE, ALV.DE, AAPL, 7203.T, 6758.T, SAP.DE je vier Jahre, die Felder fehlen nur, wo es sie nicht gibt.
        "annualCommonStockEquity", "annualStockholdersEquity", "annualTangibleBookValue", "annualGainsLossesNotAffectingRetainedEarnings",
        "annualNetIncomeCommonStockholders", "annualAvailableForSaleSecurities", "annualInvestmentinFinancialAssets", "annualInvestmentsAndAdvances",
        "annualPretaxIncome", "annualCreditLossesProvision", "annualProvisionForLoanLeaseAndOtherLosses",
        // [0.90] Exxon fuehrt kein DepreciationAndAmortization, aber ReconciledDepreciation (25,99 Mrd. 2025): Ersatz fuer Owner Earnings, 10-Cap, Beneish
        "annualReconciledDepreciation",
        // [0.90] Paket 4: aktienbasierte Verguetung (SBC) und Netto-Ausgabe von Aktien (negativ = Netto-Rueckkauf). Probe 15.12.2026: SBC bei AAPL, MSFT, KO,
        // CRM, F je vier Jahre, bei JPM und BASF leer; NetCommonStockIssuance bei allen sieben Werten.
        "annualStockBasedCompensation", "annualNetCommonStockIssuance", "annualIssuanceOfCapitalStock",
        // [0.90] Tangible Book Value des juengsten Quartals (Allianz: 30.09.2026 mit 41,6 statt 44,1 Mrd. EUR zum Jahresende): P/TBV und ROTCE rechnen mit dem aktuellen Stand
        "quarterlyTangibleBookValue",
        // [0.90] Altman Z mit dem juengsten Quartal statt dem elf Monate alten Jahresabschluss (Bilanzposten des Quartals, EBIT und Umsatz der letzten zwoelf Monate)
        "quarterlyTotalAssets", "quarterlyTotalLiabilitiesNetMinorityInterest", "quarterlyCurrentAssets", "quarterlyCurrentLiabilities", "quarterlyRetainedEarnings",
        "trailingEBIT", "trailingTotalRevenue",
    )

    // Ein Geschaeftsjahr; null, wo die Angabe fehlt. Serialisierbar fuer den Zwischenspeicher des Aktienfinders.
    @Serializable
    data class Jahr(
        val ende: String,
        val waehrung: String = "",
        val nettogewinn: Double? = null,
        val bilanzsumme: Double? = null,
        val cashflow: Double? = null,
        val langfristSchulden: Double? = null,
        val umlaufvermoegen: Double? = null,
        val kurzfristSchulden: Double? = null,
        val aktien: Double? = null,
        val bruttogewinn: Double? = null,
        val umsatz: Double? = null,
        val betriebskapital: Double? = null,
        val gewinnruecklagen: Double? = null,
        val ebit: Double? = null,
        val verbindlichkeiten: Double? = null,
        val zinsaufwand: Double? = null,
        val steuersatz: Double? = null,
        val investiertesKapital: Double? = null,
        val capex: Double? = null,
        val freierCashflow: Double? = null,
        // Operativer Cashflow der letzten zwoelf Monate (Typ mit Praefix trailing), gehoert zum juengsten Jahr
        val cashflowLaufend: Double? = null,
        // Freier Cashflow der letzten zwoelf Monate (operativer Cashflow minus Investitionen, seit 5.94)
        val freierCashflowLaufend: Double? = null,
        // Ausgegebene Aktien samt eigenen Aktien im Bestand (0.77); aktien sind die Aktien im Umlauf
        val aktienAusgegeben: Double? = null,
        // Verwaesserter Gewinn je Aktie des Geschaeftsjahrs (Yahoo rechnet ihn meist auf spaetere Splits um)
        val gewinnJeAktie: Double? = null,
        // [0.78] Fuer die Auswahlraster im Aktienfinder: Sachanlagen netto, verzinsliche Schulden, Kasse samt kurzfristigen Anlagen
        val sachanlagen: Double? = null,
        val gesamtschulden: Double? = null,
        val kasse: Double? = null,
        // [0.78] Fuer den Beneish-M-Score: Forderungen aus Lieferungen und Leistungen, Abschreibungen (samt denen auf
        // immaterielle Werte), Vertriebs- und Verwaltungskosten, kurzfristige Finanzschulden, Steuerschulden
        val forderungen: Double? = null,
        val abschreibungen: Double? = null,
        val vertriebVerwaltung: Double? = null,
        val kurzfristFinanzschulden: Double? = null,
        val steuerschuld: Double? = null,
        // Ausgaben fuer Forschung und Entwicklung (positiv), Rueckkauf eigener Aktien (positiv gemeldet)
        val forschung: Double? = null,
        val rueckkauf: Double? = null,
        // [0.83] Gezahlte Dividenden (positiv)
        val dividenden: Double? = null,
        // [08.12.] Operatives Ergebnis (ohne Zins- und Nebenerträge), wo Yahoo es getrennt vom EBIT führt; für die Einsichten
        val betriebsergebnis: Double? = null,
        // [0.90] Fuer Montier C-Score und Mohanram G-Score (Scores090): Vorraete, sonstiges Umlaufvermoegen, Sachanlagen vor
        // Abschreibung, Vertriebs- und Marketingkosten (Naeherung fuer die Werbeausgaben, Yahoo fuehrt sie nicht getrennt)
        val vorraete: Double? = null,
        val sonstigesUmlauf: Double? = null,
        val sachanlagenBrutto: Double? = null,
        val werbung: Double? = null,
        // [0.90] Eigenkapital der Stammaktionaere (ohne Vorzugsaktien), Tangible Book Value, Eigenkapitaleffekt ohne Gewinnruecklage (AOCI-Entsprechung),
        // Gewinn der Stammaktionaere, Anlagewertpapiere (AvailableForSale, sonst InvestmentinFinancialAssets, sonst InvestmentsAndAdvances),
        // Vorsteuergewinn und Kreditvorsorge als Aufwand (positiv). Null, wo Yahoo das Feld nicht fuehrt.
        val eigenkapitalStamm: Double? = null,
        val sachBuchwert: Double? = null,
        val aoci: Double? = null,
        val nettogewinnStamm: Double? = null,
        val wertpapiere: Double? = null,
        val vorsteuergewinn: Double? = null,
        val kreditvorsorge: Double? = null,
        // [0.90] Paket 4: aktienbasierte Verguetung (positiv) und Netto-Rueckkauf eigener Aktien (positiv = Rueckkauf nach Abzug neu ausgegebener Aktien,
        // negativ = netto neue Aktien). Null, wo Yahoo das Feld nicht fuehrt.
        val aktienVerguetung: Double? = null,
        val nettoRueckkauf: Double? = null,
        // [0.90] Tangible Book Value des juengsten Quartals (gehoert zum juengsten Jahr, wie der laufende Cashflow); sachBuchwertQuartalAm: Stichtag "JJJJ-MM-TT"
        val sachBuchwertQuartal: Double? = null,
        val sachBuchwertQuartalAm: String? = null,
        // [0.90] Die Bilanz des juengsten Quartals (nur wenn alle fuenf Posten fuer denselben Stichtag da sind): Altman Z rechnet mit ihr
        val quartal: Quartal? = null,
    )

    // Bilanzposten des juengsten Quartals; ebitTtm und umsatzTtm: Werte der letzten zwoelf Monate (null: dann gelten die des Geschaeftsjahrs)
    @Serializable
    data class Quartal(
        val ende: String, val bilanzsumme: Double, val verbindlichkeiten: Double, val umlaufvermoegen: Double, val kurzfristSchulden: Double,
        val gewinnruecklagen: Double, val ebitTtm: Double? = null, val umsatzTtm: Double? = null,
    )

    // Das Jahr mit den Posten des juengsten Quartals, wenn es eines gibt (Altman Z): Bilanz und Gewinnruecklagen vom Quartal, EBIT und Umsatz der letzten zwoelf Monate
    fun mitQuartal(j: Jahr): Jahr {
        val q = j.quartal ?: return j
        return j.copy(
            bilanzsumme = q.bilanzsumme, verbindlichkeiten = q.verbindlichkeiten, umlaufvermoegen = q.umlaufvermoegen, kurzfristSchulden = q.kurzfristSchulden,
            betriebskapital = null, gewinnruecklagen = q.gewinnruecklagen, ebit = q.ebitTtm ?: j.ebit, umsatz = q.umsatzTtm ?: j.umsatz, quartal = null,
        )
    }

    // Liest die Antwort von ws/fundamentals-timeseries: je Feld eine Liste von Jahreswerten mit asOfDate und
    // reportedValue.raw (einzelne Eintraege koennen null sein). Ergebnis nach Jahresende sortiert, aelteste zuerst.
    fun lesen(text: String): List<Jahr> {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        val ergebnis = ((wurzel["timeseries"] as? JsonObject)?.get("result") as? JsonArray).orEmpty()
        val werte = HashMap<String, HashMap<String, Double>>()
        val waehrung = HashMap<String, String>()
        // Werte mit Praefix trailing (letzte zwoelf Monate) gehoeren zu keinem Stichtag: je Typ zaehlt der juengste Stand
        val laufend = HashMap<String, Pair<String, Double>>()
        for (e in ergebnis) {
            val o = e as? JsonObject ?: continue
            val typ = ((o["meta"] as? JsonObject)?.get("type") as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.content } ?: continue
            for (p in (o[typ] as? JsonArray).orEmpty()) {
                val po = p as? JsonObject ?: continue
                val datum = (po["asOfDate"] as? JsonPrimitive)?.content ?: continue
                val roh = ((po["reportedValue"] as? JsonObject)?.get("raw") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                if (!roh.isFinite()) continue
                if (typ.startsWith("trailing") || typ.startsWith("quarterly")) {
                    val alt = laufend[typ]
                    if (alt == null || datum > alt.first) laufend[typ] = datum to roh
                    continue
                }
                werte.getOrPut(datum) { HashMap() }[typ] = roh
                (po["currencyCode"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && typ != "annualOrdinarySharesNumber" && typ != "annualShareIssued" }
                    ?.let { waehrung[datum] = it }
            }
        }
        val jahre = werte.keys.sorted().map { d ->
            val f = werte.getValue(d)
            Jahr(
                ende = d, waehrung = waehrung[d].orEmpty(),
                nettogewinn = f["annualNetIncome"], bilanzsumme = f["annualTotalAssets"], cashflow = f["annualOperatingCashFlow"],
                langfristSchulden = f["annualLongTermDebt"], umlaufvermoegen = f["annualCurrentAssets"],
                kurzfristSchulden = f["annualCurrentLiabilities"], aktien = f["annualOrdinarySharesNumber"] ?: f["annualShareIssued"],
                bruttogewinn = f["annualGrossProfit"], umsatz = f["annualTotalRevenue"] ?: f["annualOperatingRevenue"], betriebskapital = f["annualWorkingCapital"],
                gewinnruecklagen = f["annualRetainedEarnings"], ebit = f["annualEBIT"] ?: f["annualOperatingIncome"], betriebsergebnis = f["annualOperatingIncome"],
                verbindlichkeiten = f["annualTotalLiabilitiesNetMinorityInterest"], zinsaufwand = f["annualInterestExpense"],
                steuersatz = f["annualTaxRateForCalcs"], investiertesKapital = f["annualInvestedCapital"], capex = f["annualCapitalExpenditure"],
                freierCashflow = f["annualFreeCashFlow"], aktienAusgegeben = f["annualShareIssued"], gewinnJeAktie = f["annualDilutedEPS"],
                sachanlagen = f["annualNetPPE"], gesamtschulden = f["annualTotalDebt"],
                kasse = f["annualCashCashEquivalentsAndShortTermInvestments"] ?: f["annualCashAndCashEquivalents"],
                forderungen = f["annualAccountsReceivable"] ?: f["annualReceivables"], abschreibungen = f["annualDepreciationAndAmortization"] ?: f["annualReconciledDepreciation"],
                vertriebVerwaltung = f["annualSellingGeneralAndAdministration"], kurzfristFinanzschulden = f["annualCurrentDebt"],
                steuerschuld = f["annualIncomeTaxPayable"],
                vorraete = f["annualInventory"], sonstigesUmlauf = f["annualOtherCurrentAssets"], sachanlagenBrutto = f["annualGrossPPE"],
                werbung = f["annualSellingAndMarketingExpense"]?.let { kotlin.math.abs(it) },
                eigenkapitalStamm = f["annualCommonStockEquity"] ?: f["annualStockholdersEquity"], sachBuchwert = f["annualTangibleBookValue"],
                aoci = f["annualGainsLossesNotAffectingRetainedEarnings"], nettogewinnStamm = f["annualNetIncomeCommonStockholders"],
                wertpapiere = f["annualAvailableForSaleSecurities"] ?: f["annualInvestmentinFinancialAssets"] ?: f["annualInvestmentsAndAdvances"],
                vorsteuergewinn = f["annualPretaxIncome"],
                // CreditLossesProvision ist negativ, wenn es Aufwand ist (JPM 2025: minus 14,24 Mrd.), ProvisionForLoanLeaseAndOtherLosses positiv
                kreditvorsorge = f["annualCreditLossesProvision"]?.let { -it } ?: f["annualProvisionForLoanLeaseAndOtherLosses"],
                forschung = f["annualResearchAndDevelopment"]?.let { kotlin.math.abs(it) },
                rueckkauf = f["annualRepurchaseOfCapitalStock"]?.let { kotlin.math.abs(it) },
                dividenden = (f["annualCashDividendsPaid"] ?: f["annualCommonStockDividendPaid"])?.let { kotlin.math.abs(it) },
                aktienVerguetung = f["annualStockBasedCompensation"]?.let { kotlin.math.abs(it) },
                // NetCommonStockIssuance ist negativ, wenn mehr zurueckgekauft als ausgegeben wurde (AAPL 2026: minus 86,4 Mrd.); fehlt es: Rueckkauf minus Ausgabe
                nettoRueckkauf = f["annualNetCommonStockIssuance"]?.let { -it }
                    ?: f["annualRepurchaseOfCapitalStock"]?.let { kotlin.math.abs(it) - (f["annualIssuanceOfCapitalStock"]?.let { a -> kotlin.math.abs(a) } ?: 0.0) },
            )
        }
        // Laufender Cashflow gehoert zum juengsten Jahr, nicht zu einem eigenen Stichtag
        val cf = laufend["trailingOperatingCashFlow"]
        val fcf = laufend["trailingFreeCashFlow"]
        val mitCf = if (jahre.isNotEmpty() && (cf != null || fcf != null))
            jahre.dropLast(1) + jahre.last().copy(cashflowLaufend = cf?.second, freierCashflowLaufend = fcf?.second) else jahre
        // Bilanz des juengsten Quartals: alle fuenf Posten am selben Stichtag, juenger als das Geschaeftsjahr
        val qTa = laufend["quarterlyTotalAssets"]
        val quartal = qTa?.let { ta ->
            fun am(typ: String) = laufend[typ]?.takeIf { it.first == ta.first }?.second
            val tl = am("quarterlyTotalLiabilitiesNetMinorityInterest"); val ca = am("quarterlyCurrentAssets"); val cl = am("quarterlyCurrentLiabilities"); val re = am("quarterlyRetainedEarnings")
            if (jahre.isNotEmpty() && ta.first > jahre.last().ende && ta.second > 0.0 && tl != null && tl > 0.0 && ca != null && cl != null && re != null)
                Quartal(ta.first, ta.second, tl, ca, cl, re, laufend["trailingEBIT"]?.second, laufend["trailingTotalRevenue"]?.second?.takeIf { it > 0.0 })
            else null
        }
        val tbvQ = laufend["quarterlyTangibleBookValue"]
        val mitTbv = if (mitCf.isNotEmpty() && tbvQ != null && tbvQ.first > mitCf.last().ende && tbvQ.second > 0.0)
            mitCf.dropLast(1) + mitCf.last().copy(sachBuchwertQuartal = tbvQ.second, sachBuchwertQuartalAm = tbvQ.first) else mitCf
        return einheitBereinigt(if (quartal != null && mitTbv.isNotEmpty()) mitTbv.dropLast(1) + mitTbv.last().copy(quartal = quartal) else mitTbv)
    }

    // Bilanzzahlen in Millionen oder Tausend statt in Einheiten (SAP: Bilanzsumme 79,1 Tsd. statt 79,1 Mrd.).
    // Eine Bilanzsumme mehr als 500 mal unter Umsatz oder Boersenwert (Runde20.bilanzFaktor) wird mit 1.000 oder 1.000.000 auf die
    // Einheit des Umsatzes gebracht, ebenso jeder Bilanzposten, der in derselben Einheit steht (hoechstens das 1,5-Fache der falschen
    // Bilanzsumme). Passt kein Faktor, entfallen Bilanzsumme und Verbindlichkeiten. Gilt beim Lesen und bei jeder Rechnung (auch
    // fuer gemerkte Jahre). Die Ertragszahlen der letzten zwoelf Monate stehen schon in der Einheit des Umsatzes. boersenwert: in der Berichtswaehrung, optional.
    fun einheitBereinigt(jahre: List<Jahr>, boersenwert: Double? = null): List<Jahr> {
        val umsatzFallback = jahre.lastOrNull { (it.umsatz ?: 0.0) > 0.0 }?.umsatz
        var geaendert = false
        val neu = jahre.map { j ->
            val ta = j.bilanzsumme ?: return@map j
            val f = Runde20.bilanzFaktor(ta, j.umsatz?.takeIf { it > 0.0 } ?: umsatzFallback, boersenwert) ?: run {
                geaendert = true
                return@map j.copy(bilanzsumme = null, verbindlichkeiten = null)
            }
            if (f == 1.0) return@map j
            geaendert = true
            val grenze = ta * 1.5
            fun g(x: Double?): Double? = if (x != null && kotlin.math.abs(x) <= grenze) x * f else x
            j.copy(
                bilanzsumme = ta * f, verbindlichkeiten = g(j.verbindlichkeiten), langfristSchulden = g(j.langfristSchulden),
                umlaufvermoegen = g(j.umlaufvermoegen), kurzfristSchulden = g(j.kurzfristSchulden), betriebskapital = g(j.betriebskapital),
                gewinnruecklagen = g(j.gewinnruecklagen), investiertesKapital = g(j.investiertesKapital), sachanlagen = g(j.sachanlagen),
                gesamtschulden = g(j.gesamtschulden), kasse = g(j.kasse), forderungen = g(j.forderungen),
                kurzfristFinanzschulden = g(j.kurzfristFinanzschulden), steuerschuld = g(j.steuerschuld),
                vorraete = g(j.vorraete), sonstigesUmlauf = g(j.sonstigesUmlauf), sachanlagenBrutto = g(j.sachanlagenBrutto),
                eigenkapitalStamm = g(j.eigenkapitalStamm), sachBuchwert = g(j.sachBuchwert), sachBuchwertQuartal = g(j.sachBuchwertQuartal), quartal = j.quartal?.let { q -> q.copy(bilanzsumme = q.bilanzsumme * f, verbindlichkeiten = q.verbindlichkeiten * f, umlaufvermoegen = q.umlaufvermoegen * f, kurzfristSchulden = q.kurzfristSchulden * f, gewinnruecklagen = q.gewinnruecklagen * f) }, aoci = g(j.aoci), wertpapiere = g(j.wertpapiere),
                aktienVerguetung = g(j.aktienVerguetung), nettoRueckkauf = g(j.nettoRueckkauf),
            )
        }
        return if (geaendert) neu else jahre
    }

    // Banken, Versicherer und Finanzdienstleister (Sektor und Branche wie bei Yahoo).
    fun ausgenommen(sektor: String, branche: String): Boolean {
        val s = sektor.lowercase()
        val b = branche.lowercase()
        return s.contains("financial") || listOf("bank", "insurance", "financial", "capital markets", "asset management", "credit services", "mortgage")
            .any { b.contains(it) }
    }

    // Piotroski

    enum class Punkt { RENDITE, CASHFLOW, RENDITE_STEIGT, CASHFLOW_UEBER_GEWINN, SCHULDEN_SINKEN, LIQUIDITAET_STEIGT, KEINE_NEUEN_AKTIEN, MARGE_STEIGT, UMSCHLAG_STEIGT }

    // Eine Pruefung: erfuellt (null = nicht pruefbar), dazu der Wert im letzten und im Vorjahr fuer die Begruendung.
    data class Pruefung(val punkt: Punkt, val erfuellt: Boolean?, val jetzt: Double? = null, val vorher: Double? = null)

    data class Piotroski(val jahr: String, val vorjahr: String, val pruefungen: List<Pruefung>) {
        val score: Int get() = pruefungen.count { it.erfuellt == true }
        val geprueft: Int get() = pruefungen.count { it.erfuellt != null }
    }

    // Spielraum bei der Aktienzahl (0.77): bis zu einem halben Prozent mehr zaehlt als unveraendert. So viel kommt durch
    // Mitarbeiterprogramme und gerundete Angaben zusammen, ohne dass die Firma Kapital aufnimmt.
    const val AKTIEN_SPIELRAUM = 0.005

    private fun teil(a: Double?, b: Double?): Double? = if (a != null && b != null && b != 0.0) a / b else null

    // Neun Pruefungen fuer das juengste Jahr gegen das Vorjahr. Renditen auf die Bilanzsumme zu Jahresbeginn (also
    // die des Vorjahres), wenn vorhanden, sonst zum Jahresende. null mit weniger als zwei Jahren.
    fun piotroski(jahreRoh: List<Jahr>): Piotroski? {
        val jahre = einheitBereinigt(jahreRoh)
        if (jahre.size < 2) return null
        val j = jahre[jahre.size - 1]
        val v = jahre[jahre.size - 2]
        val vv = jahre.getOrNull(jahre.size - 3)
        val basis = v.bilanzsumme ?: j.bilanzsumme
        val basisVorher = vv?.bilanzsumme ?: v.bilanzsumme
        val roa = teil(j.nettogewinn, basis)
        val roaVorher = teil(v.nettogewinn, basisVorher)
        val cfoQuote = teil(j.cashflow, basis)
        // Langfristige Schulden je durchschnittlicher Bilanzsumme (Piotroski), ohne Vorjahressumme zum Jahresende
        fun mittel(a: Double?, b: Double?) = if (a != null && b != null) (a + b) / 2 else a
        // [RM-7] Ein Jahr ohne Angabe zu langfristigen Schulden zaehlt nicht als schuldenfrei: Es gilt die Gesamtverschuldung ohne kurzfristige
        // Finanzschulden, sonst ist der Punkt nicht pruefbar (kein Gratispunkt fuer ein fehlendes Jahr)
        fun langfrist(x: Jahr): Double? = x.langfristSchulden ?: x.gesamtschulden?.let { g -> (g - (x.kurzfristFinanzschulden ?: 0.0)).coerceAtLeast(0.0) }
        val langJ = langfrist(j)
        val langV = langfrist(v)
        val hebel = langJ?.takeIf { j.bilanzsumme != null }?.let { teil(it, mittel(j.bilanzsumme, v.bilanzsumme)) }
        val hebelVorher = langV?.takeIf { v.bilanzsumme != null }?.let { teil(it, mittel(v.bilanzsumme, vv?.bilanzsumme)) }
        // Ohne Angabe in einem der beiden Jahre: nicht pruefbar
        val hebelPruefbar = langJ != null && langV != null
        val liq = teil(j.umlaufvermoegen, j.kurzfristSchulden)
        val liqVorher = teil(v.umlaufvermoegen, v.kurzfristSchulden)
        val marge = teil(j.bruttogewinn, j.umsatz)
        val margeVorher = teil(v.bruttogewinn, v.umsatz)
        val umschlag = teil(j.umsatz, basis)
        val umschlagVorher = teil(v.umsatz, basisVorher)
        fun groesser(a: Double?, b: Double?): Boolean? = if (a != null && b != null) a > b else null
        // Neue Aktien: gezaehlt werden die ausgegebenen Aktien. Die Aktien im Umlauf steigen auch, wenn die Firma eigene
        // Aktien aus dem Bestand abgibt (Mitarbeiterprogramme); das ist keine Ausgabe neuer Aktien. Ohne die Angabe in
        // beiden Jahren zaehlen die Aktien im Umlauf.
        val ausgegeben = j.aktienAusgegeben != null && v.aktienAusgegeben != null
        val stueck = if (ausgegeben) j.aktienAusgegeben else j.aktien
        val stueckVorher = if (ausgegeben) v.aktienAusgegeben else v.aktien
        return Piotroski(
            j.ende, v.ende,
            listOf(
                Pruefung(Punkt.RENDITE, roa?.let { it > 0 }, roa),
                Pruefung(Punkt.CASHFLOW, j.cashflow?.let { it > 0 }, j.cashflow),
                Pruefung(Punkt.RENDITE_STEIGT, groesser(roa, roaVorher), roa, roaVorher),
                Pruefung(Punkt.CASHFLOW_UEBER_GEWINN, groesser(cfoQuote, roa), cfoQuote, roa),
                // Schulden: gesunken (ohne Schulden in beiden Jahren gilt der Punkt als erfuellt)
                Pruefung(Punkt.SCHULDEN_SINKEN, if (hebelPruefbar && hebel != null && hebelVorher != null) hebel < hebelVorher || (hebel == 0.0 && hebelVorher == 0.0) else null, hebel, hebelVorher),
                Pruefung(Punkt.LIQUIDITAET_STEIGT, groesser(liq, liqVorher), liq, liqVorher),
                Pruefung(Punkt.KEINE_NEUEN_AKTIEN, if (stueck != null && stueckVorher != null) stueck <= stueckVorher * (1 + AKTIEN_SPIELRAUM) else null, stueck, stueckVorher),
                Pruefung(Punkt.MARGE_STEIGT, groesser(marge, margeVorher), marge, margeVorher),
                Pruefung(Punkt.UMSCHLAG_STEIGT, groesser(umschlag, umschlagVorher), umschlag, umschlagVorher),
            ),
        )
    }

    // Einordnung: 7 bis 9 stark, 4 bis 6 mittel, 0 bis 3 schwach (gemessen an den pruefbaren Punkten).
    enum class Stufe { STARK, MITTEL, SCHWACH }

    fun stufe(p: Piotroski): Stufe? {
        if (p.geprueft < 6) return null
        // Fehlen Pruefungen, gilt die Stufe nur, wenn sie mit jedem Ausgang der fehlenden dieselbe waere
        fun von(punkte: Int) = when { punkte >= 7 -> Stufe.STARK; punkte >= 4 -> Stufe.MITTEL; else -> Stufe.SCHWACH }
        val fehlend = p.pruefungen.size - p.geprueft
        val schlecht = von(p.score)
        return if (von(p.score + fehlend) == schlecht) schlecht else null
    }

    // Altman

    enum class Zone { SICHER, GRAU, GEFAEHRDET }

    // HERSTELLER: Fassung von 1968 mit Umsatz und Boersenwert. ANDERE: Z'' fuer Nichtproduzenten (Altman, Hartzell,
    // Peck 1995; Altman u. a. 2017) mit Buchwert statt Boersenwert und ohne Umsatz, der anlagearme Firmen hebt.
    enum class Fassung { HERSTELLER, ANDERE }

    private val NICHT_HERSTELLER = Regex("retail|restaurant|software|services|internet|travel|lodging|leisure|gambling|resort|education|staffing|consulting|airline|rental|trucking|railroad|shipping|freight|logistics|biotechnology|health care plans|healthcare plans|medical care|medical distribution|diagnostics|utilit|telecom|entertainment|broadcasting|publishing|advertising|waste|security & protection|personal services|stores|dealerships|distribution|engineering & construction|specialty business")

    // Fassung nach Sektor und Branche wie bei Yahoo; null fuer Immobilien (und Finanzwerte, siehe ausgenommen).
    // [0.90] Hersteller mit eigener Finanzsparte (Toyota, Ford, VW, GM, BMW, Mercedes): Yahoo meldet nur die Konzernbilanz, deren Schulden zum grossen Teil
    // Kundenkredite und Leasing der Finanzsparte sind. Erkannt an der Branche Autohersteller und Finanzschulden ab 30 % der Bilanzsumme.
    // Handrechnung: Toyota Schulden 43 Bio. bei Bilanzsumme 90 Bio. gleich 48 %: Finanzsparte. Tesla 7 Mrd. bei 120 Mrd. gleich 6 %: keine.
    const val FINANZSPARTE_SCHULDEN_AB = 0.30

    fun finanzsparte(branche: String, jahre: List<Jahr>): Boolean {
        if (!branche.lowercase().contains("auto manufacturers")) return false
        val l = jahre.maxByOrNull { it.ende } ?: return false
        val s = l.gesamtschulden?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val b = l.bilanzsumme?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        return s / b >= FINANZSPARTE_SCHULDEN_AB
    }

    fun fassung(sektor: String, branche: String): Fassung? {
        val s = sektor.lowercase()
        val b = branche.lowercase()
        if (s.contains("real estate") || b.contains("reit") || ausgenommen(sektor, branche)) return null
        val herstellerSektor = listOf("industrials", "basic materials", "energy", "consumer cyclical", "consumer defensive", "technology", "healthcare")
            .any { s.contains(it) }
        return if (herstellerSektor && !NICHT_HERSTELLER.containsMatchIn(b)) Fassung.HERSTELLER else Fassung.ANDERE
    }

    private val HERSTELLER_BRANCHEN = setOf(
        "ALKOHOL_TABAK", "BAU", "BERGBAU", "CHEMIE", "COMPUTER", "ELEKTRO", "HALBLEITER", "FAHRZEUGE", "LUFTFAHRT", "FORST",
        "KONSUM", "MASCHINEN", "NAHRUNG", "PHARMA", "ROHSTOFFE", "TEXTIL", "OEL_GAS",
    )

    // Fassung nach den Branchen des Aktienfinders; null fuer Immobilien, Banken und Versicherer.
    fun fassungFinder(branche: String): Fassung? = when (branche) {
        "IMMOBILIEN", "BANKEN", "VERSICHERUNG" -> null
        in HERSTELLER_BRANCHEN, "" -> Fassung.HERSTELLER
        else -> Fassung.ANDERE
    }

    // Hersteller: ueber 2,99 sicher, unter 1,81 gefaehrdet. Andere (Z''): ueber 2,6 sicher, unter 1,1 gefaehrdet.
    fun zone(z: Double, fassung: Fassung = Fassung.HERSTELLER): Zone = when (fassung) {
        Fassung.HERSTELLER -> when {
            z > 2.99 -> Zone.SICHER
            z >= 1.81 -> Zone.GRAU
            else -> Zone.GEFAEHRDET
        }
        Fassung.ANDERE -> when {
            z > 2.6 -> Zone.SICHER
            z >= 1.1 -> Zone.GRAU
            else -> Zone.GEFAEHRDET
        }
    }

    // Die Bausteine mit ihrem Gewicht: Betriebskapital, Gewinnruecklagen, EBIT und Umsatz je Bilanzsumme, Boersenwert
    // (bei ANDERE Buchwert des Eigenkapitals) je Verbindlichkeiten; umsatz ist bei ANDERE 0.
    data class Altman(val z: Double, val zone: Zone, val betriebskapital: Double, val ruecklagen: Double, val ebit: Double, val boersenwert: Double, val umsatz: Double, val fassung: Fassung = Fassung.HERSTELLER)

    // [0.85] Buyback-Bluechips (z. B. McDonald's, Starbucks, Home Depot): negatives Buch-Eigenkapital durch Aktienrueckkaeufe
    // bei starkem operativen Geschaeft (positives EBIT, positiver FCF, Zinsdeckung > 5 oder zinsfrei) ist kein Pleite-Alarm.
    fun istBuybackBluechip(j: Jahr): Boolean {
        val ta = j.bilanzsumme?.takeIf { it > 0 && it.isFinite() } ?: return false
        val tl = j.verbindlichkeiten?.takeIf { it > 0 && it.isFinite() } ?: return false
        if (ta >= tl) return false
        val ebit = j.ebit?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val fcf = (j.freierCashflowLaufend ?: j.freierCashflow ?: Kapitalkennzahlen.freierCashflow(j))
            ?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val deckung = Kapitalkennzahlen.zinsdeckung(j)
        val zinsOk = (deckung != null && deckung.isFinite() && deckung > 5.0) || Kapitalkennzahlen.zinsFrei(j)
        return zinsOk && ebit > 0.0 && fcf > 0.0
    }

    // boersenwert in der Berichtswaehrung (nur bei HERSTELLER noetig). Fehlt das Betriebskapital, gilt Umlaufvermoegen
    // minus kurzfristige Schulden. null, wenn ein Baustein fehlt.
    fun altman(jRohJahr: Jahr, boersenwert: Double?, fassung: Fassung = Fassung.HERSTELLER): Altman? {
        // [0.90] Mit der Bilanz des juengsten Quartals, wenn die Quelle sie fuehrt (der Boersenwert ist von heute, die Bilanz soll es auch nahe sein)
        val jRoh = mitQuartal(jRohJahr)
        val j = einheitBereinigt(listOf(jRoh), boersenwert).first()
        val ta = j.bilanzsumme?.takeIf { it > 0 } ?: return null
        val tl = j.verbindlichkeiten?.takeIf { it > 0 } ?: return null
        val wc = j.betriebskapital ?: j.umlaufvermoegen?.let { a -> j.kurzfristSchulden?.let { a - it } } ?: return null
        val re = j.gewinnruecklagen ?: return null
        val ebit = j.ebit ?: return null
        if (fassung == Fassung.ANDERE) {
            val a = 6.56 * wc / ta
            val b = 3.26 * re / ta
            val c = 6.72 * ebit / ta
            val d = 1.05 * (ta - tl) / tl
            val z = a + b + c + d
            if (!Runde20.altmanBrauchbar(z)) return null
            val zZone = zone(z, fassung)
            val finaleZone = if (zZone == Zone.GEFAEHRDET && istBuybackBluechip(j)) Zone.GRAU else zZone
            return Altman(z, finaleZone, a, b, c, d, 0.0, fassung)
        }
        val mv = boersenwert?.takeIf { it > 0 && it.isFinite() } ?: return null
        val umsatz = j.umsatz ?: return null
        val a = 1.2 * wc / ta
        val b = 1.4 * re / ta
        val c = 3.3 * ebit / ta
        val d = 0.6 * mv / tl
        val e = 1.0 * umsatz / ta
        val z = a + b + c + d + e
        return if (Runde20.altmanBrauchbar(z)) Altman(z, zone(z), a, b, c, d, e) else null
    }
}
