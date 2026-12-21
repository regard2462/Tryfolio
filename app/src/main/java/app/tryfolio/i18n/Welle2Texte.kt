package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of 08.12.2026 (0.88, wave 2): signal cluster in "Fuer und Wider", warning signs at partners in the interconnections,
// ETF share in the impact network and 13F coverage for the holders. State and number, no judgments. One key per text, placeholders {0};
// the test compares both languages.
internal object Welle2Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Name of a source of the signal cluster; dafuer: direction of the source
    fun quelle(deutsch: Boolean, gruppe: String, dafuer: Boolean): String = text(deutsch, "h.g.$gruppe." + if (dafuer) "p" else "m")

    fun quelle(gruppe: String, dafuer: Boolean): String = quelle(I18n.lang == Lang.DE, gruppe, dafuer)

    private val DE = mapOf(
        "h.titel" to "Signal-Häufung",
        "h.titelStark" to "Starke Signal-Häufung",
        "h.dafuer" to "{0} Quellen dafür",
        "h.dagegen" to "{0} Quellen dagegen",
        "h.unter" to "Letzte 30 Tage, jede Quelle zählt einmal",
        "h.aktuell" to "aktuell",
        "h.g.INSIDER.p" to "Insiderkäufe",
        "h.g.INSIDER.m" to "Insiderverkäufe",
        "h.g.WARNZEICHEN.p" to "Entwarnung in 8-K-Meldungen",
        "h.g.WARNZEICHEN.m" to "Schwere 8-K-Warnzeichen oder verspäteter Bericht",
        "h.g.RUECKKAUF.p" to "Aktienrückkäufe",
        "h.g.RUECKKAUF.m" to "Aktienrückkäufe",
        "h.g.KAPITAL.p" to "Neue Aktien",
        "h.g.KAPITAL.m" to "Neue Aktien (Shelf, 424B5, Privatplatzierung)",
        "h.g.ANALYSTEN.p" to "Analysten stufen hoch",
        "h.g.ANALYSTEN.m" to "Analysten stufen ab",
        "h.g.GROSSHALTER.p" to "13D-Meldung eines Großaktionärs",
        "h.g.GROSSHALTER.m" to "13D-Meldung eines Großaktionärs",
        "h.g.LEERVERKAUF.p" to "Leerverkäufe sinken",
        "h.g.LEERVERKAUF.m" to "Viele Leerverkäufe",
        "h.g.HAUS_GEGENLAUF.p" to "Analysehaus rät zum Verkauf und stockt auf",
        "h.g.HAUS_GEGENLAUF.m" to "Analysehaus rät zum Kauf und verkleinert",
        "h.info" to "Zählt, wie viele unabhängige Quellen in den letzten 30 Tagen in dieselbe Richtung zeigen. Jede Quelle zählt einmal, auch bei mehreren Meldungen. Quellen: Insidergeschäfte, schwere 8-K-Warnzeichen und verspätete Berichte (NT 10-K), neue Aktien, Rückkäufe, Hoch- und Abstufungen, 13D-Meldungen, Leerverkäufe (viele oder sinkende) und Analysehäuser, die gegen ihren eigenen 13F-Bestand handeln. Ab drei Quellen steht die Marke hier, ab vier gilt sie als stark. Sie zählt nicht zusätzlich in die Waage. Gezählt wird der Tag der Meldung, nicht der des Geschäfts. Es sind Meldungen und kein Beleg für den Kurs.",
        "a.kopf1" to "Warnzeichen bei 1 Partner",
        "a.kopfN" to "Warnzeichen bei {0} Partnern",
        "a.titel" to "Warnzeichen bei Partnern",
        "a.bezug.ZULIEFERER" to "Lieferant",
        "a.bezug.KUNDE" to "Kunde",
        "a.bezug.BETEILIGUNG" to "Beteiligung",
        "a.bezug.GROSSAKTIONAER" to "Großaktionär",
        "a.bezug.MUTTER" to "Mutter",
        "a.bezug.TOCHTER" to "Tochter",
        "a.bezug.FINANZIERUNG" to "Finanzierung",
        "a.zeile" to "{0} ({1})",
        "a.grund" to "{0}, {1}",
        "a.geprueft" to "Geprüft: {0} von {1} Partnern mit Börsenkürzel",
        "a.info" to "Ein Partner aus den Verflechtungen (Lieferant, Kunde, Beteiligung, Mutter, Finanzierung) hat in den letzten 12 Monaten ein schweres Warnzeichen gemeldet: Korrektur von Abschlüssen, Delisting-Hinweis, Insolvenz oder Abmeldung von der Börse (8-K und Formulare 15 und 25 bei der SEC). Geprüft werden die vier gewichtigsten Partner mit US-Börsenkürzel. Wie stark die Firma betroffen ist, sagt die Meldung nicht.",
        "w.etf" to "davon über ETFs {0}",
        "w.durch" to "Depot zu {0} durchgeschaut",
        "w.ueberEtf" to "über ETFs {0}",
        "f.belegung" to "Belegung durch Melder",
        "f.stufe.1" to "Dicht besetzt",
        "f.stufe.2" to "Sehr dicht besetzt",
        "f.rang" to "Rang {0} von {1}",
        "f.melder" to "{0} von {1} Meldern",
        "f.aenderung" to "Belegung zum Vorquartal",
        "f.punkte" to "{0} Prozentpunkte",
        "f.konz" to "Anteil der fünf größten Halter",
        "f.infoTitel" to "Belegung durch Melder",
        "f.info" to "Belegung: Anteil der 13F-Melder des Quartals, die den Wert halten. Die Stufe vergleicht mit allen Werten der Datei mit mindestens 50 Haltern (obere 10 Prozent: dicht, obere 1 Prozent: sehr dicht besetzt). Die Veränderung ist die Belegung gegenüber dem Vorquartal. Sind viele Fonds im selben Wert, können gemeinsame Verkäufe den Kurs stärker bewegen. Die fünf größten Halter sind meist Indexhäuser. Die 13F erfasst nur US-Wertpapiere und Melder ab 100 Mio. Dollar, der Stand ist das Quartalsende.",
    )

    private val EN = mapOf(
        "h.titel" to "Signal cluster",
        "h.titelStark" to "Strong signal cluster",
        "h.dafuer" to "{0} sources positive",
        "h.dagegen" to "{0} sources negative",
        "h.unter" to "Last 30 days, each source counts once",
        "h.aktuell" to "current",
        "h.g.INSIDER.p" to "Insider purchases",
        "h.g.INSIDER.m" to "Insider sales",
        "h.g.WARNZEICHEN.p" to "All-clear in 8-K filings",
        "h.g.WARNZEICHEN.m" to "Serious 8-K warning signs or late report",
        "h.g.RUECKKAUF.p" to "Share buybacks",
        "h.g.RUECKKAUF.m" to "Share buybacks",
        "h.g.KAPITAL.p" to "New shares",
        "h.g.KAPITAL.m" to "New shares (shelf, 424B5, private placement)",
        "h.g.ANALYSTEN.p" to "Analysts upgrade",
        "h.g.ANALYSTEN.m" to "Analysts downgrade",
        "h.g.GROSSHALTER.p" to "13D filing by a large holder",
        "h.g.GROSSHALTER.m" to "13D filing by a large holder",
        "h.g.LEERVERKAUF.p" to "Short interest falling",
        "h.g.LEERVERKAUF.m" to "High short interest",
        "h.g.HAUS_GEGENLAUF.p" to "Analyst firm says sell and adds to its stake",
        "h.g.HAUS_GEGENLAUF.m" to "Analyst firm says buy and cuts its stake",
        "h.info" to "Counts how many independent sources point the same way in the last 30 days. Each source counts once, even with several filings. Sources: insider trades, serious 8-K warning signs and late reports (NT 10-K), new shares, buybacks, upgrades and downgrades, 13D filings, short interest (high or falling) and analyst firms that trade against their own 13F position. The marker appears from three sources and counts as strong from four. It does not count again in the scale. The day of the filing counts, not the day of the trade. These are filings and no proof for the price.",
        "a.kopf1" to "Warning signs at 1 partner",
        "a.kopfN" to "Warning signs at {0} partners",
        "a.titel" to "Warning signs at partners",
        "a.bezug.ZULIEFERER" to "Supplier",
        "a.bezug.KUNDE" to "Customer",
        "a.bezug.BETEILIGUNG" to "Stake",
        "a.bezug.GROSSAKTIONAER" to "Large shareholder",
        "a.bezug.MUTTER" to "Parent",
        "a.bezug.TOCHTER" to "Subsidiary",
        "a.bezug.FINANZIERUNG" to "Financing",
        "a.zeile" to "{0} ({1})",
        "a.grund" to "{0}, {1}",
        "a.geprueft" to "Checked: {0} of {1} partners with a ticker",
        "a.info" to "A partner from the links (supplier, customer, stake, parent, financing) reported a serious warning sign in the last 12 months: restated financial statements, delisting notice, bankruptcy or deregistration (8-K and forms 15 and 25 at the SEC). The four most important partners with a US ticker are checked. The filing does not say how strongly the company is affected.",
        "w.etf" to "of which via ETFs {0}",
        "w.durch" to "Portfolio {0} looked through",
        "w.ueberEtf" to "via ETFs {0}",
        "f.belegung" to "Held by filers",
        "f.stufe.1" to "Crowded",
        "f.stufe.2" to "Very crowded",
        "f.rang" to "Rank {0} of {1}",
        "f.melder" to "{0} of {1} filers",
        "f.aenderung" to "Held by filers vs. prior quarter",
        "f.punkte" to "{0} percentage points",
        "f.konz" to "Share of the five largest holders",
        "f.infoTitel" to "Held by filers",
        "f.info" to "Share of the quarter's 13F filers that hold the stock. The level compares with all stocks in the file that have at least 50 holders (top 10 percent: crowded, top 1 percent: very crowded). The change is the share against the prior quarter. When many funds sit in the same stock, joint selling can move the price more. The five largest holders are mostly index providers. The 13F covers only US securities and filers from 100 million dollars, the date is the quarter end.",
    )
}
