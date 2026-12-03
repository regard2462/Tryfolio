package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 8c (Analytics, Werkzeuge, Aktienfinder). Ein Schluessel je Text, Platzhalter {0}, {1};
// der Test vergleicht beide Sprachen. Unbekannte Schluessel ergeben "".
internal object Runde8cTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "bt.regel.nie" to "ohne Umschichtung",
        "bt.rueckgang.unter" to "{0}: tiefster Stand {1} unter dem Hoch",
        "bt.real.zusatz" to ", real",
        "waehr.steigt" to "Steigt die Linie, ist der Dollar mehr wert.",
        "lang.ende.kurz" to "Aus {0} wurden real",
        "lang.max" to "Höchstens {0} Mischungen, eine neue ersetzt die älteste Wahl.",
        "stufen.nur" to "Nur {0}",
        "stufen.keinDepot" to "Keine Aktien im Depot",
        "stufen.keineWatch" to "Keine Aktien in der Watchlist",
        "derivat.option" to "Option",
        "rr.unter" to "Größter Rückgang und Erholungszeit",
        "sort.JAHRESANFANG" to "Kurs seit Jahresanfang",
        "sort.WOCHE" to "Kurs der Woche",
        "sort.JAHR" to "Kurs im Jahr",
        "sort.TAG" to "Kurs heute",
        "af.lockern" to "Ohne die Grenze „{0}“ passen {1} Werte. Tippe sie an, um sie auszuschalten.",
        "af.alarmAn" to "Alarm an. Gemerkt ist der heutige Stand, gemeldet werden nur spätere neue Treffer.",
        "af.wachstum.ueber" to "über +100 %",
        "af.wachstum.unter" to "unter −50 %",
        "af.genauer" to "Die Punktzahlen dieser Werte ändern sich, sobald mehr Zahlen da sind.",
        "radar.zaehler" to "{0} von {1} Hinweisen",
        "lern.zusatz" to "Beide Teile ergeben zusammen nicht genau die Gesamtrendite, weil die Prüfzeit mit frischem Startbetrag und neuen Gewichten beginnt.",
        "kz.KBV" to "KBV: Kurs-Buchwert-Verhältnis, Kurs geteilt durch das Eigenkapital je Aktie",
        "kz.KUV" to "KUV: Kurs-Umsatz-Verhältnis, Börsenwert geteilt durch den Jahresumsatz",
        "kz.PEG" to "PEG: KGV geteilt durch das erwartete Gewinnwachstum, unter 1 gilt als günstig",
        "kz.RSI" to "RSI: Stärkeindex von 0 bis 100, über 70 gilt als überkauft, unter 30 als überverkauft",
        "kz.BETA" to "Beta: Schwankung gegenüber dem Markt, 1 heißt gleich stark",
        "kz.LIQUIDITAET" to "Liquidität 3. Grades: Umlaufvermögen geteilt durch kurzfristige Schulden",
        "kz.LIQUIDITAET_SCHNELL" to "Liquidität 2. Grades: flüssige Mittel und Forderungen geteilt durch kurzfristige Schulden",
        "kz.AUSSCHUETTUNG" to "Ausschüttungsquote: Anteil des Gewinns, der als Dividende fließt",
        "kz.GRAHAM_PRODUKT" to "KGV mal KBV: Graham setzte die Grenze bei 22,5",
    )

    private val EN = mapOf(
        "bt.regel.nie" to "no rebalancing",
        "bt.rueckgang.unter" to "{0}: lowest point {1} below the high",
        "bt.real.zusatz" to ", real",
        "waehr.steigt" to "A rising line means the dollar is worth more.",
        "lang.ende.kurz" to "{0} became, in real terms",
        "lang.max" to "Up to {0} mixes, a new one replaces the oldest choice.",
        "stufen.nur" to "Only {0}",
        "stufen.keinDepot" to "No stocks in the portfolio",
        "stufen.keineWatch" to "No stocks in the watchlist",
        "derivat.option" to "Option",
        "rr.unter" to "Deepest decline and recovery time",
        "sort.JAHRESANFANG" to "Price since the start of the year",
        "sort.WOCHE" to "Price over the week",
        "sort.JAHR" to "Price over the year",
        "sort.TAG" to "Price today",
        "af.lockern" to "Without the limit “{0}” {1} stocks match. Tap it to switch it off.",
        "af.alarmAn" to "Alert on. Today's hits are saved, only later new hits are reported.",
        "af.wachstum.ueber" to "above +100%",
        "af.wachstum.unter" to "below −50%",
        "af.genauer" to "The scores of these stocks change once more figures are in.",
        "radar.zaehler" to "{0} of {1} hints",
        "lern.zusatz" to "The two parts together do not add up exactly to the total return, because the test period starts with a fresh amount and new weights.",
        "kz.KBV" to "P/B: price to book, price divided by equity per share",
        "kz.KUV" to "P/S: price to sales, market cap divided by yearly sales",
        "kz.PEG" to "PEG: P/E divided by expected earnings growth, below 1 counts as cheap",
        "kz.RSI" to "RSI: strength index from 0 to 100, above 70 counts as overbought, below 30 as oversold",
        "kz.BETA" to "Beta: fluctuation against the market, 1 means equally strong",
        "kz.LIQUIDITAET" to "Current ratio: current assets divided by short-term debt",
        "kz.LIQUIDITAET_SCHNELL" to "Quick ratio: cash and receivables divided by short-term debt",
        "kz.AUSSCHUETTUNG" to "Payout ratio: share of earnings paid out as dividends",
        "kz.GRAHAM_PRODUKT" to "P/E times P/B: Graham set the limit at 22.5",
    )
}
