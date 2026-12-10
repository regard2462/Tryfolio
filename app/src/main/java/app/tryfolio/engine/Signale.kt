package app.tryfolio.engine

import app.tryfolio.data.Quote
import app.tryfolio.market.Handelnde
import app.tryfolio.market.SecInsider

// Signale-Kasten auf der Wertpapierseite und Kennzahlen der Insiderliste (0.76). Reine Funktionen ohne Netz:
// Die Oberflaeche liefert die geladenen Daten und zeigt nur, was vorhanden ist.
object Signale {

    private const val TAG = 86_400_000L

    const val KONGRESS_TAGE = 90
    const val STUFUNG_TAGE = 30

    const val INSIDER_TAGE = 90

    // Letzter Tag, den die Insider-Daten abdecken (JJJJ-MM-TT): ihr Stand, sonst die juengste Meldung, hoechstens heute.
    fun datenEnde(stand: String, juengste: String?, heute: String): String = minOf(heute, stand.ifBlank { juengste ?: heute })

    // Tage, die der Stand der Daten hinter heute liegen darf (Wochenende, Meldeverzug), bevor die Zeile ihn nennt.
    const val STAND_TOLERANZ_TAGE = 4L

    // Stand der Daten (JJJJ-MM-TT), wenn er mehr als STAND_TOLERANZ_TAGE Tage vor heute liegt; sonst null. Das Fenster der
    // Zeilen reicht immer bis heute, der Stand sagt, wie weit die Daten darin tatsaechlich reichen.
    fun veralteterStand(stand: String?, heute: java.time.LocalDate): String? {
        val tag = stand?.let { runCatching { java.time.LocalDate.parse(it.trim().take(10)) }.getOrNull() } ?: return null
        return tag.toString().takeIf { tag.isBefore(heute.minusDays(STAND_TOLERANZ_TAGE)) }
    }

    // Fenster der Zeilen Insider und Kongress: 90 Tage bis ende, die Seiten der Wertpapiere rechnen mit ende = null, also
    // bis heute. Ohne Ende (null oder unlesbar) oder mit einem Ende nach heute endet es heute.
    fun fenster(ende: String?, heute: java.time.LocalDate): Konvergenz.Fenster {
        val tag = ende?.let { runCatching { java.time.LocalDate.parse(it.trim().take(10)) }.getOrNull() }?.takeIf { !it.isAfter(heute) } ?: heute
        return Konvergenz.fenster(tag)
    }

    // Erster Tag des Fensters der Insider-Zeile (JJJJ-MM-TT, Handelstag): 90 Tage vor secEnde, ohne Ende (null) 90 Tage
    // vor heute. Die Seiten der Wertpapiere nehmen immer heute, damit keine Meldung aelter als 90 Tage mitzaehlt.
    fun insiderAb(secEnde: String?, heute: java.time.LocalDate): String =
        if (secEnde != null) fenster(secEnde, heute).ab else heute.minusDays(INSIDER_TAGE.toLong()).toString()

    // Insider-Trend der Zeile: US-Meldungen zuerst, dann BaFin, dann die Register weiterer Laender; je Quelle nur, wenn
    // sie Geschaefte des Werts fuehrt und im Fenster ein Kauf oder Verkauf liegt. Kasten, Waage, Widget und die
    // Blaetter dahinter rechnen mit dieser Funktion.
    fun insider(
        sec: List<SecInsider.Geschaeft>?, bafin: List<app.tryfolio.market.Bafin.Geschaeft>?,
        welt: List<app.tryfolio.market.EuInsider.Geschaeft>?, secEnde: String?, heute: java.time.LocalDate,
    ): InsiderTrend.Ergebnis? =
        sec?.takeIf { it.isNotEmpty() }?.let { SecInsider.trend(it, insiderAb(secEnde, heute)) }
            ?: bafin?.takeIf { it.isNotEmpty() }?.let { app.tryfolio.market.Bafin.trend(it, insiderAb(null, heute)) }
            ?: welt?.takeIf { it.isNotEmpty() }?.let { app.tryfolio.market.EuInsider.trend(it, insiderAb(null, heute)) }

    data class Kongress(val kaeufe: Int, val verkaeufe: Int)

    // Geschaefte von Abgeordneten und Senatoren, die im Fenster oeffentlich wurden (Tag der Meldung, wie bei der
    // Konvergenz: bekannt wird ein Geschaeft erst mit der Meldung); null ohne Geschaeft.
    fun kongress(eintraege: List<Handelnde.Eintrag>, f: Konvergenz.Fenster): Kongress? {
        val g = kongressGeschaefte(eintraege, f)
        val k = g.count { it.kauf }
        val v = g.count { it.verkauf }
        return if (k + v == 0) null else Kongress(k, v)
    }

    // Die Geschaefte hinter der Kongress-Zeile, neueste Meldung zuerst.
    fun kongressGeschaefte(eintraege: List<Handelnde.Eintrag>, f: Konvergenz.Fenster): List<app.tryfolio.market.Kongress.Geschaeft> =
        eintraege.filter { it.gruppe == Handelnde.Gruppe.HAUS || it.gruppe == Handelnde.Gruppe.SENAT }
            .flatMap { it.geschaefte }.filter { (it.kauf || it.verkauf) && it.oeffentlich in f.abMs..f.bisMs }.sortedByDescending { it.oeffentlich }

    data class Stufen(val hoch: Int, val ab: Int)

    // Hoch- und Abstufungen der letzten tage Tage; Bestaetigungen und neutrale Erstbewertungen zaehlen nicht.
    fun stufungen(urteile: List<Analystenbilanz.Urteil>, jetzt: Long, tage: Int = STUFUNG_TAGE): Stufen? {
        val ab = jetzt - tage * TAG
        val r = urteile.filter { it.zeit in ab..jetzt }.mapNotNull { Analystenbilanz.richtung(it) }
        val hoch = r.count { it > 0 }
        val runter = r.count { it < 0 }
        return if (hoch + runter == 0) null else Stufen(hoch, runter)
    }

    // Auffaellige Optionen, nur gekaufte: Zahl, Aufteilung nach Calls und Puts, Summe der Praemien (Dollar). Verkaufte und
    // unklare Kontrakte zeigen keine Richtung und zaehlen hier nicht (die Karte Optionen weist sie einzeln aus).
    data class Optionen(val anzahl: Int, val calls: Int, val puts: Int, val praemie: Double)

    fun optionen(e: Optionsanalyse.Ergebnis): Optionen? {
        val gekauft = e.auffaellig.filter { it.seite == Optionsanalyse.Seite.KAUF }
        if (gekauft.isEmpty()) return null
        val c = gekauft.count { it.kontrakt.call }
        return Optionen(gekauft.size, c, gekauft.size - c, gekauft.sumOf { it.praemie })
    }

    // ------------------------------------------------------------ Insiderliste

    // Kurs und Marktwert in US-Dollar aus einer Kursantwort in Euro (nativePrice zu price ist der Wechselkurs);
    // null, wenn der Wert nicht in Dollar notiert ist.
    data class Dollar(val kurs: Double, val marktwert: Double)

    fun dollar(q: Quote?): Dollar? {
        if (q == null || q.nativeCurrency != "USD" || q.price <= 0 || q.nativePrice <= 0) return null
        return Dollar(q.nativePrice, q.marketCap * q.nativePrice / q.price)
    }

    // Kursaenderung seit dem Geschaeft (0,1 = +10 %); null ohne Preis.
    fun seitKauf(preis: Double, kurs: Double): Double? = if (preis > 0 && kurs > 0) kurs / preis - 1 else null

    // Wert des Geschaefts am Marktwert des Unternehmens (0,001 = 0,1 %); null ohne Marktwert.
    fun vomMarktwert(wert: Double, marktwert: Double): Double? = if (wert > 0 && marktwert > 0) wert / marktwert else null

    // Anteil der Verkaeufe aus vorab festgelegten Plaenen (Rule 10b5-1) an der Verkaufssumme; null ohne Verkauf.
    fun planAnteil(l: List<SecInsider.Geschaeft>): Double? {
        val v = l.filter { !it.kauf && it.wert > 0 && !it.unplausibel }
        val summe = v.sumOf { it.wert }
        return if (summe <= 0) null else v.filter { it.plan }.sumOf { it.wert } / summe
    }
}
