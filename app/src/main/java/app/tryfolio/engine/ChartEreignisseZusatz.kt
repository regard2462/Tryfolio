package app.tryfolio.engine

import app.tryfolio.engine.ChartEreignisse.Art
import app.tryfolio.engine.ChartEreignisse.Ereignis
import app.tryfolio.market.TruthNews

// [0.88, Nr. 13] Weitere Marker im Chart: wichtige Schlagzeilen, Beitraege des Praesidenten, die die Firma nennen, und Termine.
// Reine Auswahl auf schon geladenen Daten, ohne Netz und ohne Uhrzeiten der Geraeteuhr: Der Aufrufer liefert den Tag in New York
// (Tage seit 1970) und die Stunde dort. Gesammelt wird in ui/EreignisSpurZusatz.kt.
object ChartEreignisseZusatz {

    // Eine Meldung nach Schluss (ab 16 Uhr New York) wirkt erst am naechsten Handelstag (wie BewegungsGrund).
    const val NACH_SCHLUSS = 16

    // Hoechstens so viele Schlagzeilen und Beitraege als Marker, die neuesten zuerst; mehr macht die Spur unlesbar.
    const val MAX_NEWS = 40
    const val MAX_TRUMP = 30

    class Meldung(val tag: Long, val stunde: Int, val titel: String, val quelle: String, val link: String?, val punkte: Int)

    private fun bekannt(tag: Long, stunde: Int): Long = tag + if (stunde >= NACH_SCHLUSS) 1L else 0L

    // Schlagzeilen ab der Schwelle (Wichtig.SCHWELLE), je Tag nur die mit den meisten Punkten (gleiche Punkte: die juengere). Der Titel
    // des Markers ist die Art (kurz), die Schlagzeile steht als Zusatz darunter.
    fun nachrichten(l: List<Meldung>, schwelle: Int, titel: String, max: Int = MAX_NEWS): List<Ereignis> =
        l.filter { it.punkte >= schwelle && it.titel.isNotBlank() }
            .groupBy { it.tag }.values
            .map { tag -> tag.maxWithOrNull(compareBy<Meldung> { it.punkte }.thenBy { it.stunde })!! }
            .sortedByDescending { it.tag }.take(max)
            .map { Ereignis(it.tag, Art.NEWS, titel, it.titel, it.quelle, it.link, bekannt = bekannt(it.tag, it.stunde)) }

    // Ein kuenftiger Termin (hinter dem Tag der gewaehlten Kerze): Das Blatt zeigt ihn unter "Kommende Termine" und nicht
    // unter den Ereignissen des Kerzendatums.
    fun kommend(e: Ereignis, kerzenTag: Long): Boolean = e.art == Art.TERMIN && e.tag > kerzenTag

    class Beitrag(val tag: Long, val stunde: Int, val text: String, val link: String?)

    // Das Kuerzel ohne Boersenendung (SAP.DE wird SAP, BRK-B bleibt), nur 1 bis 5 Buchstaben; sonst null.
    fun kuerzelFuerBeitraege(symbol: String): String? =
        symbol.trim().uppercase().substringBefore('.').takeIf { Regex("[A-Z]{1,5}(-[A-Z])?").matches(it) }

    // Ob ein Beitrag die Firma nennt: ihr Name (nur Namen, die TruthNews.firmen() kennt: Aktien der grossen US-Indizes) oder ihr
    // Kuerzel mit Dollarzeichen. Marktbezug und Ausschluesse (Wahlempfehlungen, Personen gleichen Namens) legt TruthNews.themen fest.
    fun nenntFirma(text: String, name: String?, kuerzel: String?, firmen: List<String>): Boolean {
        val n = name?.trim()?.takeIf { it in firmen }
        val themen = TruthNews.themen(text, if (n != null) listOf(n) else emptyList())
        return (n != null && "firma:$n" in themen) || (kuerzel != null && "firma:$kuerzel" in themen)
    }

    // Beitraege, die die Firma nennen; je Tag der juengste, hoechstens max. zusatz: erster Satz des Beitrags.
    fun trump(l: List<Beitrag>, titel: String, quelle: String, nennt: (String) -> Boolean, max: Int = MAX_TRUMP): List<Ereignis> =
        l.filter { it.text.isNotBlank() && nennt(it.text) }
            .groupBy { it.tag }.values.map { tag -> tag.maxByOrNull { it.stunde }!! }
            .sortedByDescending { it.tag }.take(max)
            .map { Ereignis(it.tag, Art.TRUMP, titel, TruthNews.ueberschrift(it.text), quelle, it.link, bekannt = bekannt(it.tag, it.stunde)) }
}
