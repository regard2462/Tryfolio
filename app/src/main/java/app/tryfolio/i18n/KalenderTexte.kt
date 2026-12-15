package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte des Handelskalenders zu Insidern und weiteren Markierungen (0.79).
// Ein Schluessel je Text, Platzhalter {0}, {1} fuer Werte.
internal object KalenderTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In der Sprache der App
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    // Alle Schluessel einer Sprache (der Test vergleicht beide Sprachen)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "insider" to "Insider",
        "insider.kauf" to "Kauf",
        "insider.verkauf" to "Verkauf",
        "zahlen" to "Quartalszahlen",
        "zahlen.ergebnis" to "Ergebnis, Erwartung {0}",
        "zahlen.ergebnis.ohne" to "Ergebnis",
        "zahlen.erwartet" to "Termin, Erwartung {0}",
        "zahlen.erwartet.ohne" to "Termin",
        "zahlen.geschaetzt" to "Termin geschätzt",
        "zahlen.geschaetzt.erwartung" to "Termin geschätzt, Erwartung {0}",
        "kongress" to "Kongress",
        "kongress.haus" to "Repräsentantenhaus",
        "kongress.senat" to "Senat",
        "verfall" to "Verfall",
        "verfall.verkauft" to "verkaufte Option",
        "exdiv" to "Ex-Dividende",
        "exdiv.erhalten" to "Ex-Tag",
        "exdiv.erwartet" to "Ex-Tag erwartet",
        "analysten" to "Analysten",
        "analysten.hoch" to "Hochstufung",
        "analysten.runter" to "Abstufung",
        "kauf" to "Käufe",
        "kauf.stueck" to "Kauf  {0} Stk. zu {1}",
        "sparplan.stueck" to "Sparplan  {0} Stk. zu {1}",
        "makro" to "Makrotermine",
        "makro.legende" to "Fed, EZB, BoE, BoJ, SNB, CPI",
        "anleihe" to "Anleihen",
        "anleihe.legende" to "Anleihe fällig",
        "kupon.legende" to "Kupon",
        "anleihe.faellig.depot" to "Fälligkeit, Rückzahlung zu 100 %",
        "anleihe.faellig.watch" to "Fälligkeit, auf der Watchlist",
        "anleihe.kupon.depot" to "Nächster Kupon",
        "anleihe.kupon.watch" to "Nächster Kupon, auf der Watchlist",
        "feiertag" to "Börse geschlossen oder verkürzt",
        "boerse.zu" to "geschlossen",
        "boerse.kurz" to "Handel verkürzt, vorzeitiger Schluss",
        "boerse.kurz.us" to "Handel verkürzt bis 13:00 Uhr Ortszeit",
    )

    private val EN = mapOf(
        "insider" to "Insider",
        "insider.kauf" to "Buy",
        "insider.verkauf" to "Sale",
        "zahlen" to "Earnings",
        "zahlen.ergebnis" to "Result, expected {0}",
        "zahlen.ergebnis.ohne" to "Result",
        "zahlen.erwartet" to "Report, expected {0}",
        "zahlen.erwartet.ohne" to "Report",
        "zahlen.geschaetzt" to "Date estimated",
        "zahlen.geschaetzt.erwartung" to "Date estimated, expected {0}",
        "kongress" to "Congress",
        "kongress.haus" to "House",
        "kongress.senat" to "Senate",
        "verfall" to "Expiry",
        "verfall.verkauft" to "sold option",
        "exdiv" to "Ex-dividend",
        "exdiv.erhalten" to "Ex-date",
        "exdiv.erwartet" to "Ex-date expected",
        "analysten" to "Analysts",
        "analysten.hoch" to "Upgrade",
        "analysten.runter" to "Downgrade",
        "kauf" to "Buys",
        "kauf.stueck" to "Buy  {0} sh. at {1}",
        "sparplan.stueck" to "Savings plan  {0} sh. at {1}",
        "makro" to "Macro events",
        "makro.legende" to "Fed, ECB, BoE, BoJ, SNB, CPI",
        "anleihe" to "Bonds",
        "anleihe.legende" to "Bond matures",
        "kupon.legende" to "Coupon",
        "anleihe.faellig.depot" to "Maturity, repaid at 100 %",
        "anleihe.faellig.watch" to "Maturity, on your watchlist",
        "anleihe.kupon.depot" to "Next coupon",
        "anleihe.kupon.watch" to "Next coupon, on your watchlist",
        "feiertag" to "Market closed or shortened",
        "boerse.zu" to "closed",
        "boerse.kurz" to "shortened trading, early close",
        "boerse.kurz.us" to "shortened trading, closes 1:00 pm local time",
    )
}
