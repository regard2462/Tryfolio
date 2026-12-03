package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte fuer US-Banken-Qualitaetskennzahlen (FDIC BankFind) sowie Waehrungsstaerke (8 Majors) und 2J-Zinsdifferenz (0.84).
// Kein (i)-Symbol, keine Gedankenstriche, keine Semikolons.
internal object BankFx084Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // FDIC US-Banken
        "fdic.titel" to "US-Bankqualität (FDIC)",
        "fdic.unter" to "{0} · {1}",
        "fdic.nim" to "Nettozinsmarge (NIM)",
        "fdic.npl" to "Notleidende Kredite (NPL)",
        "fdic.abschreibung" to "Netto-Abschreibungen",
        "fdic.abschreibungQuote" to "{0} der Kredite",
        "fdic.tier1" to "Tier-1-Leverage",
        "fdic.bilanzsumme" to "Bilanzsumme",
        "fdic.roa" to "Gesamtkapitalrendite (ROA)",
        "fdic.pleitenTitel" to "US-Bankpleiten (letzte 5 Jahre)",
        "fdic.pleitenAnzahl" to "{0} Institute",
        "fdic.pleitenKeine" to "Keine gemeldeten Bankpleiten im Zeitraum",
        "fdic.pleitenBilanz" to "Bilanz {0}",
        "fdic.pleitenUebernehmer" to "Übernommen von {0}",
        "fdic.info" to "Quartalszahlen der US-Einlagensicherung FDIC (BankFind Suite, Public Domain). Die Daten beziehen sich auf die größte zugeordnete US-Banktochter des Konzerns. Nettozinsmarge (NIM): Zinsüberschuss im Verhältnis zu verzinslichen Aktiva. Notleidende Kredite (NPL): Anteil der Kredite mit Zahlungsverzug über 90 Tage oder ohne Zinsabgrenzung. Netto-Abschreibungen: endgültig abgeschriebene Kredite abzüglich Eingängen. Tier-1-Leverage: Kernkapital im Verhältnis zur durchschnittlichen Bilanzsumme.",
        // Waehrungsstaerke (8 Majors) und 2J-Zinsdifferenz
        "fx.titel" to "Währungsstärke (8 Majors)",
        "fx.unter" to "Relative Stärke gegen die 7 übrigen Majors",
        "fx.z.WOCHE_1" to "1W",
        "fx.z.MONAT_1" to "1M",
        "fx.z.MONAT_3" to "3M",
        "fx.z.JAHR_1" to "1J",
        "fx.w.USD" to "US-Dollar",
        "fx.w.EUR" to "Euro",
        "fx.w.JPY" to "Japanischer Yen",
        "fx.w.GBP" to "Britisches Pfund",
        "fx.w.CHF" to "Schweizer Franken",
        "fx.w.CAD" to "Kanadischer Dollar",
        "fx.w.AUD" to "Australischer Dollar",
        "fx.w.NZD" to "Neuseeland-Dollar",
        "fx.zinsTitel" to "2J-Zinsdifferenz gegen 3M-FX-Spot",
        "fx.zinsKopfPaar" to "Paar",
        "fx.zinsKopfDiff" to "Zinsdiff.",
        "fx.zinsKopfSpot" to "3M Spot",
        "fx.zinsLaufzeit" to "{0}J-Rendite",
        "fx.zinsPp" to "{0} Pp.",
        "fx.info" to "Die Währungsstärke misst die durchschnittliche prozentuale Entwicklung jeder Hauptwährung gegen die übrigen sieben Majors im gewählten Zeitraum. Darunter steht die Differenz der zweijährigen Staatsanleiherenditen (Basiswährung minus Gegenwährung) neben der dreimonatigen Wechselkursbewegung. Steigt der Zinsvorteil einer Währung, stützt das häufig ihren Wechselkurs.",
    )

    private val EN = mapOf(
        // FDIC US banks
        "fdic.titel" to "US bank quality (FDIC)",
        "fdic.unter" to "{0} · {1}",
        "fdic.nim" to "Net interest margin (NIM)",
        "fdic.npl" to "Noncurrent loans (NPL)",
        "fdic.abschreibung" to "Net charge-offs",
        "fdic.abschreibungQuote" to "{0} of loans",
        "fdic.tier1" to "Tier 1 leverage",
        "fdic.bilanzsumme" to "Total assets",
        "fdic.roa" to "Return on assets (ROA)",
        "fdic.pleitenTitel" to "US bank failures (last 5 years)",
        "fdic.pleitenAnzahl" to "{0} institutions",
        "fdic.pleitenKeine" to "No reported bank failures in this period",
        "fdic.pleitenBilanz" to "Assets {0}",
        "fdic.pleitenUebernehmer" to "Acquired by {0}",
        "fdic.info" to "Quarterly call report metrics from the US Federal Deposit Insurance Corporation (FDIC BankFind Suite, Public Domain). Figures refer to the largest matched US bank subsidiary of the group. Net interest margin (NIM): net interest income relative to earning assets. Noncurrent loans (NPL): share of loans 90 days or more past due or in nonaccrual status. Net charge-offs: loans written off minus recoveries. Tier 1 leverage: core capital relative to average total assets.",
        // Currency strength (8 majors) and 2Y yield spread
        "fx.titel" to "Currency strength (8 majors)",
        "fx.unter" to "Relative strength against the other 7 majors",
        "fx.z.WOCHE_1" to "1W",
        "fx.z.MONAT_1" to "1M",
        "fx.z.MONAT_3" to "3M",
        "fx.z.JAHR_1" to "1Y",
        "fx.w.USD" to "US dollar",
        "fx.w.EUR" to "Euro",
        "fx.w.JPY" to "Japanese yen",
        "fx.w.GBP" to "British pound",
        "fx.w.CHF" to "Swiss franc",
        "fx.w.CAD" to "Canadian dollar",
        "fx.w.AUD" to "Australian dollar",
        "fx.w.NZD" to "New Zealand dollar",
        "fx.zinsTitel" to "2Y yield spread vs 3M FX spot",
        "fx.zinsKopfPaar" to "Pair",
        "fx.zinsKopfDiff" to "Spread",
        "fx.zinsKopfSpot" to "3M spot",
        "fx.zinsLaufzeit" to "{0}Y yield",
        "fx.zinsPp" to "{0} pp",
        "fx.info" to "Currency strength measures the average percentage move of each major currency against the other seven majors over the selected horizon. Below it, the two-year government bond yield spread (base minus quote currency) is shown alongside the three-month spot exchange rate move. A higher yield advantage often supports a currency.",
    )
}
