package app.tryfolio.i18n

import app.tryfolio.data.Lang

// [0.84] Zweisprachige Texte fuer die Klimawandel-Laenderansicht (B18, OFFEN-Fassung mit CCKP + Weltbank CC BY 4.0).
internal object KlimaLaender084Texte {

    fun text(deutsch: Boolean, schluessel: String, vararg werte: String): String {
        var aus = (if (deutsch) DE else EN)[schluessel] ?: return ""
        werte.forEachIndexed { i, v -> aus = aus.replace("{$i}", v) }
        return aus
    }

    fun t(schluessel: String, vararg werte: String): String = text(I18n.lang == Lang.DE, schluessel, *werte)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Klimawandel und Klimarisiko",
        "szenario" to "Szenario",
        "zeitraum" to "Zeitraum",
        "zeit.MITTE" to "2040 bis 2059",
        "zeit.ENDE" to "2080 bis 2099",
        "laedt" to "Klimadaten werden geladen",
        "keineDaten" to "Keine Angabe",
        "exposition.titel" to "Klimarisiko-Index (eigene Rechnung)",
        "exposition.punkte" to "{0} von 100",
        "exposition.faktoren" to "{0} von {1} Faktoren vorhanden",
        "exposition.physisch" to "Direkt",
        "exposition.uebergang" to "Umstellung",
        "exposition.erk" to "Eigener Index aus Weltbank-Daten: 70 % direkte Klimarisiken (Erwärmung, Hitzetage, Küste, Agrar, Wasserstress) und 30 % Umstellungsrisiken (CO2 je BIP, Rohstoffabhängigkeit). Fehlende Daten zählen nicht als Null. Keine Prognose oder Anlageberatung.",
        "stufe.NIEDRIG" to "Niedrig",
        "stufe.MITTEL" to "Mittel",
        "stufe.ERHOEHT" to "Erhöht",
        "stufe.HOCH" to "Hoch",
        "cckp.kopf" to "Klimaprojektion ({0}, {1})",
        "cckp.erwaermung" to "Erwärmung (Median)",
        "cckp.spanne" to "Spanne p10 bis p90",
        "cckp.heisseTage" to "Zusätzliche Tage über 35 °C",
        "cckp.heissesterTag" to "Heißester Tag im Jahr",
        "cckp.niederschlag" to "Niederschlag (Änderung)",
        "cckp.einheit.tage" to "Tage",
        "cckp.einheit.mm" to "mm",
        "wb.kopf" to "Struktur und Übergangsrisiko (Weltbank)",
        "wb.kueste" to "Bevölkerung unter 5 m Höhe ({0})",
        "wb.agrar" to "Landwirtschaft am BIP ({0})",
        "wb.wasser" to "Wasserstress ({0})",
        "wb.co2Kopf" to "CO2 je Kopf ({0})",
        "wb.co2Intensitaet" to "CO2-Intensität des BIP ({0})",
        "wb.erneuerbar" to "Erneuerbarer Strom ({0})",
        "wb.rohstoffrenten" to "Rohstoffrenten am BIP ({0})",
        "ct.kopf" to "Emissionen laut Climate TRACE ({0})",
        "ct.co2e" to "Treibhausgase (CO2-Äquivalente)",
        "ct.einheit" to "Mio. t",
        "ct.rang" to "Rang unter den Ländern",
        "ct.anteil" to "Anteil an den Weltemissionen",
        "ct.hinweis" to "Aus Satelliten- und Sensordaten, unabhängig von den Meldungen der Staaten. Quelle: Climate TRACE (CC BY 4.0).",
        "bip.kopf" to "Globale BIP-Spannen (keine Landeszahl)",
        "bip.hinweis" to "Für einzelne Länder gibt es keine frei belegte, belastbare BIP-Verlustzahl. Die Studie Kotz et al. 2024 wurde im Dezember 2025 in Nature zurückgezogen.",
        "bip.kalkuhl" to "Kalkuhl und Wenz (2020): global 7 bis 14 % geringeres BIP bis 2100 bei rund 3,5 °C Erwärmung, ohne Meeresspiegel und Extremereignisse.",
        "bip.burke" to "Burke, Hsiang und Miguel (2015): rund 23 % geringeres globales Einkommen bis 2100 ohne Klimaschutz.",
        "bip.ngfs" to "NGFS Phase V (2024): globale BIP-Spannen von 7 bis 15 % bis 2050, einzelne Variablen nach der Rücknahme von Kotz et al. in Überprüfung.",
        "quelle" to "Quelle: Weltbank CCKP / World Bank (CC BY 4.0)",
    )

    private val EN = mapOf(
        "titel" to "Climate change and exposure",
        "szenario" to "Scenario",
        "zeitraum" to "Period",
        "zeit.MITTE" to "2040 to 2059",
        "zeit.ENDE" to "2080 to 2099",
        "laedt" to "Loading climate data",
        "keineDaten" to "No data",
        "exposition.titel" to "Exposure index (own calculation)",
        "exposition.punkte" to "{0} of 100",
        "exposition.faktoren" to "{0} of {1} factors available",
        "exposition.physisch" to "Physical",
        "exposition.uebergang" to "Transition",
        "exposition.erk" to "Own index from World Bank data (CCKP climate data and indicators): 70% direct climate risks (warming, hot days, coast, agriculture, water stress) and 30% transition risks (CO2 per GDP, resource rents). Missing data never count as zero. Not a forecast and not investment advice.",
        "stufe.NIEDRIG" to "Low",
        "stufe.MITTEL" to "Moderate",
        "stufe.ERHOEHT" to "Elevated",
        "stufe.HOCH" to "High",
        "cckp.kopf" to "Climate projection ({0}, {1})",
        "cckp.erwaermung" to "Warming (median)",
        "cckp.spanne" to "Range p10 to p90",
        "cckp.heisseTage" to "Additional days above 35 °C",
        "cckp.heissesterTag" to "Hottest day of the year",
        "cckp.niederschlag" to "Precipitation (change)",
        "cckp.einheit.tage" to "days",
        "cckp.einheit.mm" to "mm",
        "wb.kopf" to "Structure and transition risk (World Bank)",
        "wb.kueste" to "Population below 5 m elevation ({0})",
        "wb.agrar" to "Agriculture share of GDP ({0})",
        "wb.wasser" to "Water stress ({0})",
        "wb.co2Kopf" to "CO2 per capita ({0})",
        "wb.co2Intensitaet" to "CO2 intensity of GDP ({0})",
        "wb.erneuerbar" to "Renewable electricity ({0})",
        "wb.rohstoffrenten" to "Resource rents of GDP ({0})",
        "ct.kopf" to "Emissions according to Climate TRACE ({0})",
        "ct.co2e" to "Greenhouse gases (CO2 equivalents)",
        "ct.einheit" to "Mt",
        "ct.rang" to "Rank among countries",
        "ct.anteil" to "Share of world emissions",
        "ct.hinweis" to "From satellite and sensor data, independent of the reports of the states. Source: Climate TRACE (CC BY 4.0).",
        "bip.kopf" to "Global GDP ranges (no country figure)",
        "bip.hinweis" to "There is no freely verified, reliable country-level GDP loss figure. The study Kotz et al. 2024 was retracted in Nature in December 2025.",
        "bip.kalkuhl" to "Kalkuhl and Wenz (2020): global 7 to 14% lower GDP by 2100 at about 3.5 °C warming, excluding sea level rise and extreme events.",
        "bip.burke" to "Burke, Hsiang and Miguel (2015): around 23% lower global income by 2100 without climate action.",
        "bip.ngfs" to "NGFS Phase V (2024): global GDP ranges of 7 to 15% by 2050, with individual variables under review after the retraction of Kotz et al.",
        "quelle" to "Source: Weltbank CCKP / World Bank (CC BY 4.0)",
    )
}
