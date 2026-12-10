package app.tryfolio.engine

import app.tryfolio.market.IpoKalender

// [0812, Punkt 16] Auswahl in vorhandenen Listen: Filter der Boersengaenge nach Dealgroesse und Typ, und die Reihenfolge
// der zuletzt genutzten Werkzeuge.
object ListenAuswahl {

    enum class Groesse(val ab: Double) { ALLE(0.0), AB_100(100e6), AB_500(500e6), AB_1000(1e9) }

    enum class Typ { ALLE, OHNE_SPAC, NUR_SPAC }

    // Platzhalterbetraege eingereichter Angebote ohne Preis sind keine Dealgroesse (IpoUebersicht.platzhalter): bei einer
    // Groessenwahl fallen sie heraus.
    fun ipos(liste: List<IpoKalender.Angebot>, groesse: Groesse, typ: Typ): List<IpoKalender.Angebot> = liste.filter { a ->
        val typOk = when (typ) { Typ.ALLE -> true; Typ.OHNE_SPAC -> !a.spac; Typ.NUR_SPAC -> a.spac }
        val groesseOk = groesse == Groesse.ALLE || (!IpoUebersicht.platzhalter(a) && (a.volumen ?: 0.0) >= groesse.ab)
        typOk && groesseOk
    }

    private const val MAX_ZULETZT = 4

    // Gemerkte Schluessel, juengster zuerst, durch Komma getrennt
    fun zuletzt(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun merken(text: String, schluessel: String): String =
        (listOf(schluessel) + zuletzt(text).filter { it != schluessel }).take(MAX_ZULETZT).joinToString(",")

    // Reihenfolge einer Gruppe: zuletzt genutzte zuerst (juengste vorn), der Rest in der bisherigen Reihenfolge
    fun ordnen(schluessel: List<String>, zuletzt: List<String>): List<String> {
        val vorn = zuletzt.filter { it in schluessel }
        return vorn + schluessel.filter { it !in vorn }
    }
}
