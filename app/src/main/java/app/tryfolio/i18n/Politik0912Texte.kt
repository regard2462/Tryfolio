package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts on politics and macro in the impact network (09.12.2026): tariffs and posts of the president as influencing factors, revenue per country.
// One key per text, placeholders {0}, {1}, {2}; the test compares both languages.
internal object Politik0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key].orEmpty()
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "zoll.name" to "Zölle laut Beiträgen des Präsidenten",
        "zoll.kette" to "Genannte Länder und Branchen, dazu Firmen mit Umsatz in diesen Ländern",
        "trump.name" to "Marktbezogene Beiträge des Präsidenten",
        "trump.kette" to "Genannte Firmen, Branchen und Länder aus den Beiträgen der letzten Wochen",
        "beleg.post" to "Genannt im Beitrag vom {0}: {1}",
        "beleg.branche" to "Branche oder Land genannt im Beitrag vom {0}",
        "beleg.umsatz" to "Umsatz in den genannten Ländern: {0} % ({1}), Jahresbericht {2}",
        "beleg.land" to "Umsatz in {0}: {1} % laut Jahresbericht {2}",
    )

    private val EN = mapOf(
        "zoll.name" to "Tariffs according to posts by the President",
        "zoll.kette" to "Named countries and industries, plus firms with sales in those countries",
        "trump.name" to "Market-related posts by the President",
        "trump.kette" to "Named firms, industries and countries from the posts of the last weeks",
        "beleg.post" to "Named in the post of {0}: {1}",
        "beleg.branche" to "Industry or country named in the post of {0}",
        "beleg.umsatz" to "Sales in the named countries: {0} % ({1}), annual report {2}",
        "beleg.land" to "Sales in {0}: {1} % per annual report {2}",
    )
}
