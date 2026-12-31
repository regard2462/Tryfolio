package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of 08.12.2026 (0.88): research house against its own 13F holding in the scale (point) and in the analyst sheet (line). Two facts are shown
// side by side, the explanation names the limit of the statement. One key per text, placeholders {0}; the test compares both languages.
internal object Gegenlauf0712Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun keyOf(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Sentence of the scale point on the most important case; weitere: number of further houses on the same side
    fun pointOf(
        deutsch: Boolean, kauft: Boolean, ausgestiegen: Boolean, neu: Boolean, haus: String, datum: String, quartal: String, prozent: String, weitere: Int,
    ): String {
        val art = when {
            kauft && ausgestiegen -> "punkt.aus"
            kauft -> "punkt.minus"
            neu -> "punkt.neu"
            else -> "punkt.plus"
        }
        val rest = when {
            weitere <= 0 -> ""
            weitere == 1 -> text(deutsch, "punkt.weitere1")
            else -> text(deutsch, "punkt.weitereN", weitere.toString())
        }
        return text(deutsch, art, haus, datum, quartal, prozent) + rest
    }

    // Explanation on tapping the point
    fun reasonText(deutsch: Boolean, schluessel: String): String = when (schluessel) {
        "HAUS_GEGENLAUF_KAUFEN" -> text(deutsch, "warum.kauft")
        "HAUS_GEGENLAUF_VERKAUFEN" -> text(deutsch, "warum.verkauft")
        else -> ""
    }

    fun reasonText(schluessel: String): String = reasonText(I18n.lang == Lang.DE, schluessel)

    // Line in the analyst sheet below the house
    fun zeile(deutsch: Boolean, kauft: Boolean, ausgestiegen: Boolean, neu: Boolean, quartal: String, prozent: String): String = text(
        deutsch,
        when {
            kauft && ausgestiegen -> "zeile.aus"
            kauft -> "zeile.minus"
            neu -> "zeile.neu"
            else -> "zeile.plus"
        },
        quartal, prozent,
    )

    private val DE = mapOf(
        "punkt.minus" to "{0} empfiehlt Kaufen ({1}), hat aber im {2} den Bestand um {3} verringert",
        "punkt.aus" to "{0} empfiehlt Kaufen ({1}), hat aber im {2} den Bestand ganz abgegeben",
        "punkt.plus" to "{0} empfiehlt Verkaufen ({1}), hat aber im {2} den Bestand um {3} erhöht",
        "punkt.neu" to "{0} empfiehlt Verkaufen ({1}), hat aber im {2} einen Bestand aufgebaut",
        "punkt.weitere1" to " (und ein weiteres Haus)",
        "punkt.weitereN" to " (und {0} weitere Häuser)",
        "warum.kauft" to "Gezählt wird, wenn ein Haus zuletzt Kaufen empfiehlt und seine 13F-Meldung im selben oder folgenden Quartal mindestens 20 % weniger Aktien zeigt (Änderung über 10 Mio. Dollar). Die Bestände großer Banken enthalten auch Kundendepots, Vermögensverwaltung, Absicherungen und Market-Making. Research ist davon getrennt. Ein Hinweis, kein Beweis.",
        "warum.verkauft" to "Gezählt wird, wenn ein Haus zuletzt Verkaufen empfiehlt und seine 13F-Meldung im selben oder folgenden Quartal mindestens 20 % mehr Aktien zeigt (Änderung über 10 Mio. Dollar). Die Bestände großer Banken enthalten auch Kundendepots, Vermögensverwaltung, Absicherungen und Market-Making. Research ist davon getrennt. Ein Hinweis, kein Beweis.",
        "zeile.minus" to "13F: Bestand im {0} um {1} verringert",
        "zeile.aus" to "13F: Bestand im {0} ganz abgegeben",
        "zeile.plus" to "13F: Bestand im {0} um {1} erhöht",
        "zeile.neu" to "13F: Bestand im {0} aufgebaut",
    )

    private val EN = mapOf(
        "punkt.minus" to "{0} recommends buying ({1}) but cut its holding by {3} in {2}",
        "punkt.aus" to "{0} recommends buying ({1}) but gave up its whole holding in {2}",
        "punkt.plus" to "{0} recommends selling ({1}) but raised its holding by {3} in {2}",
        "punkt.neu" to "{0} recommends selling ({1}) but built a holding in {2}",
        "punkt.weitere1" to " (and one more house)",
        "punkt.weitereN" to " (and {0} more houses)",
        "warum.kauft" to "Counted when a house last recommended buying and its 13F filing for the same or the following quarter shows at least 20% fewer shares (change above 10 million dollars). The holdings of large banks also include client accounts, wealth management, hedges and market making. Research is kept apart from them. A hint, no proof.",
        "warum.verkauft" to "Counted when a house last recommended selling and its 13F filing for the same or the following quarter shows at least 20% more shares (change above 10 million dollars). The holdings of large banks also include client accounts, wealth management, hedges and market making. Research is kept apart from them. A hint, no proof.",
        "zeile.minus" to "13F: holding cut by {1} in {0}",
        "zeile.aus" to "13F: whole holding given up in {0}",
        "zeile.plus" to "13F: holding raised by {1} in {0}",
        "zeile.neu" to "13F: holding built in {0}",
    )
}
