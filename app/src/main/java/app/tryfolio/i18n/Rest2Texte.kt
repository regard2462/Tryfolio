package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the second leftover round (0.81). One key per text, placeholders {0}, {1}; the test compares both languages.
internal object Rest2Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Valuation against one's own history: multiple above the plausibility limit
        "hq.unp.0" to "KGV nicht aussagekräftig: Der Gewinn je Aktie ist im Verhältnis zum Kurs winzig (über {0}×).",
        "hq.unp.1" to "KUV nicht aussagekräftig: Der Umsatz ist im Verhältnis zum Börsenwert winzig (über {0}×).",
        "hq.unp.2" to "KCV (Kurs zu Cashflow) nicht aussagekräftig: Der Cashflow ist im Verhältnis zum Börsenwert winzig (über {0}×).",
        "hq.unp.3" to "EV/EBITDA nicht aussagekräftig: Das EBITDA ist im Verhältnis zum Unternehmenswert winzig (über {0}×).",
        "hq.unp.4" to "KBV nicht aussagekräftig: Das Eigenkapital ist im Verhältnis zum Börsenwert winzig (über {0}×).",
        // Copytrading, investors: reference of the percentage on the right
        "cp.seitTitel" to "Gemeldetes Depot",
        "cp.seitInfo" to "Gesamtentwicklung der Bestände aus den 13F-Meldungen seit dem genannten Datum: Der Bestand eines Stichtags gilt bis zum nächsten und wird mit den Kursen bewertet. Das ist nicht pro Jahr und nicht die Rendite des Fonds: Käufe und Verkäufe zwischen den Stichtagen, Leerverkäufe und Werte außerhalb der USA fehlen. Ein Vergleich mit einem Index steht hier nicht.",
    )

    private val EN = mapOf(
        "hq.unp.0" to "P/E not meaningful: earnings per share are tiny relative to the price (above {0}x).",
        "hq.unp.1" to "P/S not meaningful: revenue is tiny relative to market cap (above {0}x).",
        "hq.unp.2" to "P/CF not meaningful: operating cash flow is tiny relative to market cap (above {0}x).",
        "hq.unp.3" to "EV/EBITDA not meaningful: EBITDA is tiny relative to enterprise value (above {0}x).",
        "hq.unp.4" to "P/B not meaningful: equity is tiny relative to market cap (above {0}x).",
        "cp.seitTitel" to "Reported portfolio",
        "cp.seitInfo" to "Total change of the holdings from the 13F filings since the date shown: the holdings of one reporting date count until the next and are valued at market prices. This is not per year and not the fund's return: trades between reporting dates, short positions and non-US securities are missing. There is no comparison with an index here.",
    )
}
