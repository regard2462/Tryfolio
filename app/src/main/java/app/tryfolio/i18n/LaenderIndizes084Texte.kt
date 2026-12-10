package app.tryfolio.i18n

import app.tryfolio.data.Lang

// [0.84] Zweisprachige Texte fuer die Laenderzeilen aus WIPO (Global Innovation Index) und Damodaran (Laenderrisikopraemie).
internal object LaenderIndizes084Texte {

    fun text(deutsch: Boolean, schluessel: String, vararg werte: String): String {
        var aus = (if (deutsch) DE else EN)[schluessel] ?: return ""
        werte.forEachIndexed { i, v -> aus = aus.replace("{$i}", v) }
        return aus
    }

    fun t(schluessel: String, vararg werte: String): String = text(I18n.lang == Lang.DE, schluessel, *werte)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "innov.name" to "Innovation (WIPO)",
        "innov.kurz" to "Innovation",
        "innov.info" to "Global Innovation Index der WIPO von 0 bis 100.\n\n" +
            "Er misst, wie gut ein Land Innovation ermöglicht (Institutionen, Bildung und Forschung, Infrastruktur, Märkte, Unternehmen) und was dabei herauskommt (Wissen, Technologie, Kreatives). Platz 1 hat der höchste Wert. Der Rang wird hier unter den erfassten Ländern gezählt.\n\n" +
            "Daten: WIPO, Global Innovation Index 2025, Lizenz CC BY 4.0 (creativecommons.org/licenses/by/4.0). Gesamtwert, Anzeige mit einer Stelle.",
        "korr.name" to "Korruptionswahrnehmung (TI)",
        "korr.kurz" to "Korruption",
        "korr.info" to "Corruption Perceptions Index von Transparency International, Punktzahl von 0 bis 100.\n\n" +
            "100 heißt sehr sauber, 0 heißt hochgradig korrupt. Punktzahl und Platz stehen hier so, wie Transparency International sie veröffentlicht.\n\n" +
            "Daten: Transparency International, Corruption Perceptions Index, Lizenz CC BY-ND 4.0 (creativecommons.org/licenses/by-nd/4.0).",
        "quelle.ti" to "Transparency International, Corruption Perceptions Index {0}, CC BY-ND 4.0",
        "quelle.tiLizenz" to "CC BY-ND 4.0, Lizenztext",
        "ndgain.kopf" to "Klimaanfälligkeit (ND-GAIN)",
        "ndgain.gesamt" to "ND-GAIN-Wert",
        "ndgain.rang" to "Rang unter den Ländern",
        "ndgain.rangWert" to "Platz {0} von {1}",
        "ndgain.verwundbarkeit" to "Verwundbarkeit",
        "ndgain.bereitschaft" to "Bereitschaft",
        "ndgain.aenderung" to "Veränderung seit {0}",
        "ndgain.hinweis" to "Werte von 0 bis 100. Ein hoher Gesamtwert heißt gut gerüstet. Bei der Verwundbarkeit ist ein niedriger Wert besser.",
        "quelle.ndgain" to "ND-GAIN Country Index, University of Notre Dame",
        "praemie.kopf" to "Risikoprämie für Aktien",
        "praemie.laender" to "Länderrisikoprämie",
        "praemie.erp" to "Aktienrisikoprämie gesamt",
        "praemie.geschaetzt" to "{0} (geschätzt)",
        "praemie.laender.info" to "Aufschlag, den Anleger für Aktien in diesem Land gegenüber einem reifen Markt verlangen. Damodaran leitet ihn aus dem Staatsrating und der höheren Schwankung von Aktien gegenüber Staatsanleihen ab.\n\n" +
            "In Bewertungsrechnungen (DCF) erhöht er den Kapitalkostensatz für Firmen mit Geschäft in diesem Land.\n\n" +
            "Stand {0}. Quelle: Aswath Damodaran, NYU Stern (freie Nutzung mit Nennung).",
        "praemie.erp.info" to "Zusätzliche Rendite über dem risikolosen Zins, die Anleger für Aktien in diesem Land erwarten: reifer Markt ({0}) plus Länderrisikoprämie.\n\n" +
            "Stand {1}. Quelle: Aswath Damodaran, NYU Stern (freie Nutzung mit Nennung).",
        "praemie.geschaetzt.info" to "\n\nDieses Land hat kein Staatsrating. Damodaran schätzt den Wert aus einem Risikowert eines Datenanbieters.",
        "quelle.wipo" to "WIPO, Global Innovation Index (CC BY 4.0)",
        "zoll.label" to "US-Zoll auf Einfuhren",
        "zoll.info" to "Effektiver Zollsatz der USA auf Einfuhren aus diesem Land: berechneter Zoll geteilt durch Zollwert, Mittel der Monate {0} bis {1}. Dieselben drei Monate ein Jahr davor: {2}. Alle Herkunftsländer zusammen: {3}.\n\nOhne Anti-Dumping- und Ausgleichszölle. Der Satz ist ein Mittel über alle Waren aus dem Land.\n\nDaten: ETRX (etrxindex.com) mit Zahlen des US Census Bureau, Lizenz CC BY 4.0 (creativecommons.org/licenses/by/4.0).",
        "quelle.etrx" to "ETRX, US-Zoll auf Einfuhren, Zahlen des US Census Bureau, CC BY 4.0",
        "quelle.damodaran" to "Aswath Damodaran, NYU Stern",
        "fatf.kopf" to "Geldwäsche-Aufsicht (FATF)",
        "fatf.label" to "FATF-Liste",
        "fatf.GRAU" to "Graue Liste",
        "fatf.SCHWARZ_SORGFALT" to "Schwarze Liste, Sorgfalt",
        "fatf.SCHWARZ_GEGENMASSNAHMEN" to "Schwarze Liste, Gegenmaßnahmen",
        "fatf.GRAU.info" to "Die FATF führt dieses Land auf ihrer grauen Liste (verstärkte Überwachung). Es hat zugesagt, Mängel bei der Bekämpfung von Geldwäsche und Terrorfinanzierung nach einem Aktionsplan zu beheben.\n\n" +
            "Für Banken heißt das mehr Prüfaufwand bei Geschäften mit dem Land. Stand der Liste: {0}.",
        "fatf.SCHWARZ_SORGFALT.info" to "Die FATF führt dieses Land auf ihrer schwarzen Liste. Sie ruft alle Staaten auf, bei Geschäften mit dem Land verstärkte Sorgfalt anzuwenden.\n\n" +
            "Stand der Liste: {0}.",
        "fatf.SCHWARZ_GEGENMASSNAHMEN.info" to "Die FATF führt dieses Land auf ihrer schwarzen Liste. Sie ruft alle Staaten auf, Gegenmaßnahmen gegen das Land anzuwenden, zum Beispiel Korrespondenzbeziehungen zu seinen Banken zu beenden.\n\n" +
            "Stand der Liste: {0}.",
        "fatf.hinweis" to "Angepasst nach einem Werk der FATF, keine Stellungnahme der FATF. Lizenz CC BY 4.0.",
        "quelle.fatf" to "FATF ({0}), Jurisdictions under Increased Monitoring and High-Risk Jurisdictions subject to a Call for Action (CC BY 4.0)",
    )

    private val EN = mapOf(
        "innov.name" to "Innovation (WIPO)",
        "innov.kurz" to "Innovation",
        "innov.info" to "WIPO Global Innovation Index from 0 to 100.\n\n" +
            "It measures how well a country enables innovation (institutions, education and research, infrastructure, markets, businesses) and what comes out of it (knowledge, technology, creative output). Rank 1 has the highest value. The rank is counted here among the countries covered.\n\n" +
            "Data: WIPO, Global Innovation Index 2025, licence CC BY 4.0 (creativecommons.org/licenses/by/4.0). Overall score, shown with one decimal.",
        "korr.name" to "Perceived corruption (TI)",
        "korr.kurz" to "Corruption",
        "korr.info" to "Corruption Perceptions Index of Transparency International, score from 0 to 100.\n\n" +
            "100 means very clean, 0 means highly corrupt. Score and rank are shown here as Transparency International publishes them.\n\n" +
            "Data: Transparency International, Corruption Perceptions Index, licence CC BY-ND 4.0 (creativecommons.org/licenses/by-nd/4.0).",
        "quelle.ti" to "Transparency International, Corruption Perceptions Index {0}, CC BY-ND 4.0",
        "quelle.tiLizenz" to "CC BY-ND 4.0, licence text",
        "ndgain.kopf" to "Climate vulnerability (ND-GAIN)",
        "ndgain.gesamt" to "ND-GAIN score",
        "ndgain.rang" to "Rank among countries",
        "ndgain.rangWert" to "Rank {0} of {1}",
        "ndgain.verwundbarkeit" to "Vulnerability",
        "ndgain.bereitschaft" to "Readiness",
        "ndgain.aenderung" to "Change since {0}",
        "ndgain.hinweis" to "Values from 0 to 100. A high overall score means well prepared. For vulnerability a low value is better.",
        "quelle.ndgain" to "ND-GAIN Country Index, University of Notre Dame",
        "praemie.kopf" to "Equity risk premium",
        "praemie.laender" to "Country risk premium",
        "praemie.erp" to "Total equity risk premium",
        "praemie.geschaetzt" to "{0} (estimated)",
        "praemie.laender.info" to "Extra return investors demand for stocks in this country compared with a mature market. Damodaran derives it from the sovereign rating and the higher volatility of stocks relative to government bonds.\n\n" +
            "In valuation models (DCF) it raises the cost of capital for companies with business in this country.\n\n" +
            "As of {0}. Source: Aswath Damodaran, NYU Stern (free use with attribution).",
        "praemie.erp.info" to "Extra return over the risk-free rate that investors expect for stocks in this country: mature market ({0}) plus country risk premium.\n\n" +
            "As of {1}. Source: Aswath Damodaran, NYU Stern (free use with attribution).",
        "praemie.geschaetzt.info" to "\n\nThis country has no sovereign rating. Damodaran estimates the value from a risk score of a data provider.",
        "quelle.wipo" to "WIPO, Global Innovation Index (CC BY 4.0)",
        "zoll.label" to "US tariff on imports",
        "zoll.info" to "Effective US tariff rate on imports from this country: calculated duty divided by customs value, average of the months {0} to {1}. The same three months a year earlier: {2}. All origin countries together: {3}.\n\nExcludes anti-dumping and countervailing duties. The rate is an average over all goods from the country.\n\nData: ETRX (etrxindex.com) with figures of the US Census Bureau, license CC BY 4.0 (creativecommons.org/licenses/by/4.0).",
        "quelle.etrx" to "ETRX, US tariff on imports, figures of the US Census Bureau, CC BY 4.0",
        "quelle.damodaran" to "Aswath Damodaran, NYU Stern",
        "fatf.kopf" to "Money laundering oversight (FATF)",
        "fatf.label" to "FATF list",
        "fatf.GRAU" to "Grey list",
        "fatf.SCHWARZ_SORGFALT" to "Black list, due diligence",
        "fatf.SCHWARZ_GEGENMASSNAHMEN" to "Black list, countermeasures",
        "fatf.GRAU.info" to "The FATF lists this country on its grey list (increased monitoring). It has committed to fix weaknesses in fighting money laundering and terrorist financing under an action plan.\n\n" +
            "For banks this means more checks on business with the country. List as of {0}.",
        "fatf.SCHWARZ_SORGFALT.info" to "The FATF lists this country on its black list. It calls on all states to apply enhanced due diligence to business with the country.\n\n" +
            "List as of {0}.",
        "fatf.SCHWARZ_GEGENMASSNAHMEN.info" to "The FATF lists this country on its black list. It calls on all states to apply countermeasures against the country, for example ending correspondent relationships with its banks.\n\n" +
            "List as of {0}.",
        "fatf.hinweis" to "Adapted from a work of the FATF, not the official view of the FATF. Licence CC BY 4.0.",
        "quelle.fatf" to "FATF ({0}), Jurisdictions under Increased Monitoring and High-Risk Jurisdictions subject to a Call for Action (CC BY 4.0)",
    )
}
