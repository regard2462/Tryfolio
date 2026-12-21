package app.tryfolio.engine

import app.tryfolio.market.IpoKalender

// [0812, point 16] Selection in existing lists: filter of the IPOs by deal size and type, and the order of the
// recently used tools.
object ListenAuswahl {

    enum class Groesse(val ab: Double) { ALLE(0.0), AB_100(100e6), AB_500(500e6), AB_1000(1e9) }

    enum class Typ { ALLE, OHNE_SPAC, NUR_SPAC }

    // Placeholder amounts of filed offers without a price are not a deal size (IpoUebersicht.platzhalter): with a
    // size selection they drop out.
    fun upcomingIpos(liste: List<IpoKalender.Angebot>, groesse: Groesse, typ: Typ): List<IpoKalender.Angebot> = liste.filter { a ->
        val typOk = when (typ) { Typ.ALLE -> true; Typ.OHNE_SPAC -> !a.spac; Typ.NUR_SPAC -> a.spac }
        val groesseOk = groesse == Groesse.ALLE || (!IpoUebersicht.placeholderFiling(a) && (a.volumen ?: 0.0) >= groesse.ab)
        typOk && groesseOk
    }

    private const val MAX_ZULETZT = 4

    // Remembered keys, most recent first, separated by commas
    fun zuletzt(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun rememberIt(text: String, schluessel: String): String =
        (listOf(schluessel) + zuletzt(text).filter { it != schluessel }).take(MAX_ZULETZT).joinToString(",")

    // Order of a group: recently used first (most recent at the front), the rest in the previous order
    fun putInOrder(schluessel: List<String>, zuletzt: List<String>): List<String> {
        val vorn = zuletzt.filter { it in schluessel }
        return vorn + schluessel.filter { it !in vorn }
    }
}
