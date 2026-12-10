package app.tryfolio.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

// Reine Rechnung der Korrekturen aus Runde 8b (Widgets, Wertpapierseite). Ohne Netz und ohne Oberflaeche, damit der Test sie
// pruefen kann.
object Runde8bLogik {

    // Indexstand in Punkten: Die App fuehrt Kurse in Euro, ein Index ist aber kein Geldbetrag. wert ist eine Groesse in Euro
    // (der Stand oder eine Aenderung), preisEuro der Stand in Euro, nativ der Stand in der Heimatwaehrung des Index; der
    // Quotient bringt den Wert zurueck in die Punkte, die die Boerse meldet (932).
    fun indexPunkte(wert: Double, preisEuro: Double, nativ: Double): Double =
        if (nativ > 0 && preisEuro > 0 && nativ.isFinite() && preisEuro.isFinite()) wert * nativ / preisEuro else wert

    // Jede Meldung steht nur einmal (938): gleiche Schluessel nach Gross- und Kleinschreibung und Leerzeichen.
    fun <T> eindeutig(liste: List<T>, schluessel: (T) -> String): List<T> =
        liste.distinctBy { schluessel(it).trim().lowercase().replace(Regex("\\s+"), " ") }

    // Ampelreihe und Zeilen einer Karte zeigen gleich viele Punkte wie Zeilen (933, 934): passen nur gezeigt der alle Zeilen
    // auf das Widget, kuerzt die Reihe auf die gezeigten.
    fun ampelnZuZeilen(g: app.tryfolio.data.WidgetGrafik, alle: Int, gezeigt: Int): app.tryfolio.data.WidgetGrafik =
        if (g.art == app.tryfolio.data.WidgetGrafik.AMPELN && g.ton.size == alle && gezeigt in 1 until alle) g.copy(ton = g.ton.take(gezeigt)) else g

    // Stelle einer Uhrzeit t auf einer Zeitachse von von bis bis, die breite Pixel misst (961). Ausserhalb bleibt sie am Rand.
    fun zeitX(t: Long, von: Long, bis: Long, breite: Float): Float =
        if (bis <= von) 0f else ((t - von).toFloat() / (bis - von).toFloat()).coerceIn(0f, 1f) * breite

    // Liegen beide Zeitpunkte an verschiedenen Kalendertagen der Zone?
    fun andererTag(von: Long, bis: Long, zone: ZoneId): Boolean =
        Instant.ofEpochMilli(von).atZone(zone).toLocalDate() != Instant.ofEpochMilli(bis).atZone(zone).toLocalDate()

    // Kalendertage zwischen zwei Zeitpunkten in der Zone, nie unter 0: gestern 17:15 ist heute 1 Tag her, nicht 0 (962).
    fun kalenderTage(von: Long, bis: Long, zone: ZoneId): Long =
        (Instant.ofEpochMilli(bis).atZone(zone).toLocalDate().toEpochDay() - Instant.ofEpochMilli(von).atZone(zone).toLocalDate().toEpochDay()).coerceAtLeast(0)

    // Anlage-These nach dem Storno einer Kauforder (965): Wurde der Wert nie gekauft und wartet keine weitere Kauforder, faellt die
    // These weg, die mit der Order entstand, samt dem Kaufgrund in der Notiz. acc ist der Stand nach dem Storno, o die stornierte Order.
    fun theseNachStorno(acc: app.tryfolio.data.Account, o: app.tryfolio.data.Order): app.tryfolio.data.Account {
        if (o.side != app.tryfolio.data.Side.BUY || o.derivative != null) return acc
        val sym = o.symbol
        val t = acc.thesen[sym] ?: return acc
        // Die These entstand mit der Order (nicht davor)
        if (t.seit < o.createdAt - 60_000L) return acc
        if (acc.positions.any { it.symbol == sym && it.qty > 0 }) return acc
        if (acc.orders.any { it.id != o.id && it.symbol == sym && it.side == app.tryfolio.data.Side.BUY && it.status == app.tryfolio.data.OrderStatus.OPEN }) return acc
        var a = acc.copy(thesen = acc.thesen - sym)
        val g = t.grund.trim()
        if (g.isNotEmpty()) {
            val neu = a.notizen[sym].orEmpty().replace(g, "").trim()
            a = a.copy(notizen = if (neu.isEmpty()) a.notizen - sym else a.notizen + (sym to neu))
        }
        return a.copy(theseZaehler = a.theseZaehler.copy(mitThese = (a.theseZaehler.mitThese - 1).coerceAtLeast(0)))
    }

    // Eine Tagesreihe (Tagesnummer zu Wert) auf die Chartpunkte legen, aber nur an Tagen mit eigenem Wert; anders als bei den Linien
    // der Indikatoren wird der letzte Wert nicht in die Luecken fortgeschrieben (969). faktor gleicht die Waehrung an.
    fun aufChartTage(zeiten: List<Long>, tage: java.util.TreeMap<Long, Double>, faktor: Double = 1.0): List<Double?> =
        zeiten.map { t -> tage[Math.floorDiv(t, 86_400_000L)]?.times(faktor) }

    // Enthaelt die Reihe mit Ertraegen (Gesamtrendite) mehr als der reine Kurs? Dann steht der Wert heute nicht fuer Stueck mal Kurs (971).
    fun mitDividenden(kurs: Double?, gesamt: Double?): Boolean =
        kurs != null && gesamt != null && kurs > 0 && gesamt > 0 && kotlin.math.abs(gesamt / kurs - 1) > 0.001

    // Freier Cashflow nie ueber dem operativen (974): sonst 0.0, die App zeigt ihn dann nicht. Fehlt der operative, bleibt der freie.
    fun freierCashflow(operativ: Double, frei: Double): Double =
        if (operativ > 0 && frei > operativ * 1.0001) 0.0 else frei

    // Stetiger Wachser trotz Gewinnwachstum ab 20 % (978): der Umsatz waechst unter 10 %, darum nicht schnell. Liefert Gewinn- und
    // Umsatzwachstum, damit die Zeile den Grund nennt statt nur das hohe Gewinnwachstum.
    fun lynchUmsatzBremst(e: LynchTyp.Ergebnis): Pair<Double, Double>? {
        val g = e.wachstum ?: return null
        val u = e.umsatzwachstum ?: return null
        return if (e.typ == LynchTyp.Typ.STETIG && e.grund == LynchTyp.Grund.GEWINNWACHSTUM && g >= LynchTyp.SCHNELL_AB && u < LynchTyp.UMSATZ_MIN) g to u else null
    }

    // Name in Grossbuchstaben ("TAN LIP BU") als Name mit grossen Anfangsbuchstaben ("Tan Lip Bu"); Namen mit Kleinbuchstaben und
    // einzelne Woerter bleiben, wie sie sind (985). Die Reihenfolge der Namensteile aendert sich nicht.
    fun personName(name: String): String {
        val t = name.trim()
        if (!t.contains(' ') || t.none { it.isLetter() } || t.any { it.isLowerCase() }) return name
        val sb = StringBuilder(t.length)
        var anfang = true
        for (c in t) {
            sb.append(if (anfang && c.isLetter()) c.uppercaseChar() else c.lowercaseChar())
            anfang = !c.isLetter()
        }
        return sb.toString()
    }

    // Handelsstatus der Heimatboerse eines Werts (960): wer sein Depot nach den Zeiten eines Landes fuehrt, sieht bei einem
    // Wert einer anderen Boerse deren Zeiten, nicht die des Depotlands. null, wenn die Zeiten des Depotlands gelten.
    class Heimat(val name: String, val offen: Boolean, val heute: Boolean, val wochentag: DayOfWeek, val uhr: LocalTime, val zone: ZoneId, val wechsel: java.time.ZonedDateTime? = null) {
        // Beginn der nächsten Sitzung (oder Ende der laufenden) in der Zeit des Geräts: Tag, Wochentag und Uhr nach der Uhr des Nutzers
        fun amGeraet(jetzt: Instant, geraet: ZoneId): Heimat = wechsel?.withZoneSameInstant(geraet)?.let { g ->
            Heimat(name, offen, g.toLocalDate() == jetzt.atZone(geraet).toLocalDate(), g.dayOfWeek, g.toLocalTime(), geraet, wechsel)
        } ?: this
    }

    // Indizes haben keine Endung: ihre Heimatboerse nach dem Kuerzel (der DAX oeffnet in Frankfurt, nicht in New York)
    private val INDEX_LAND = mapOf(
        "^GDAXI" to "DE", "^MDAXI" to "DE", "^SDAXI" to "DE", "^TECDAX" to "DE", "^STOXX50E" to "DE", "^STOXX" to "DE",
        "^FTSE" to "GB", "^FCHI" to "FR", "^AEX" to "NL", "^BFX" to "BE", "^IBEX" to "ES", "^SSMI" to "CH", "^ATX" to "AT",
        "^N225" to "JP", "^HSI" to "HK", "^KS11" to "KR", "^AXJO" to "AU",
    )

    // Depot mit den Zeiten des Heimatlands (LS Exchange, 7:30 bis 23:00): bei einem Wert einer anderen Börse als der US-Plätze zeigt die Zeile
    // die Hauptbörse des Werts (SAP: Xetra, Toyota: Tokio), nicht die Zeiten des Handelsplatzes der App. US-Werte behalten die Zeiten des Depots.
    fun heimatStatusLs(symbol: String, jetzt: Instant): Heimat? {
        val land = Taetigkeit.boerse(symbol) ?: INDEX_LAND[symbol.uppercase()] ?: return null
        if (land == "US") return null
        return heimatStatus(symbol, "LS", jetzt)
    }

    fun heimatStatus(symbol: String, depotLand: String?, jetzt: Instant): Heimat? {
        if (depotLand == null) return null
        val land = Taetigkeit.boerse(symbol) ?: INDEX_LAND[symbol.uppercase()] ?: return null
        if (land == depotLand) return null
        val b = Boersenzeiten.NACH_LAND[land] ?: return null
        val st = Boersenzeiten.status(land, jetzt) ?: return null
        val heute = jetzt.atZone(b.zone).toLocalDate()
        return Heimat(b.name, st.offen, st.wechsel.toLocalDate() == heute, st.wechsel.dayOfWeek, st.wechsel.toLocalTime(), b.zone, st.wechsel)
    }
}
