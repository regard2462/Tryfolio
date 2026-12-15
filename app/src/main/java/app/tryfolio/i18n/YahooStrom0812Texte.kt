package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte vom 08.12.2026 (0.88): Schalter für den Yahoo-Livestrom in den Datenquellen. Ein Schlüssel je Text; der Test
// vergleicht die Schlüssel beider Sprachen.
internal object YahooStrom0812Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "ys.titel" to "Yahoo-Livekurse",
        "ys.hinweis" to "Kurse ohne Wartezeit für offene Seite, Depot und Merkliste (bis {0} Werte), solange die App vorn steht. Inoffizieller Weg von Yahoo, kann jederzeit ausfallen oder gesperrt werden. Dann gelten wieder die üblichen Abrufe. Kostet Akku und Datenvolumen. Nur reguläre Handelszeit.",
    )

    private val EN = mapOf(
        "ys.titel" to "Yahoo live prices",
        "ys.hinweis" to "Prices without delay for the open page, portfolio and watchlist (up to {0} symbols) while the app is in front. Unofficial Yahoo route that can fail or be blocked at any time. The usual requests then take over again. Uses battery and data. Regular trading hours only.",
    )
}
