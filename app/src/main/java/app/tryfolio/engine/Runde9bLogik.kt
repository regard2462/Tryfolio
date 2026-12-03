package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

// Runde 9b (Analytics, Werkzeuge, Aktienfinder): kleine, ohne Netz testbare Rechnungen der Korrekturen. Texte: i18n/Runde9bTexte.kt.
object Runde9bLogik {

    // ------------------------------------------------------------ Quelle des Kursverlaufs im Bildexport des Charts

    private val verlaufQuellen = ConcurrentHashMap<String, String>()

    private fun verlaufKey(symbol: String, art: Quellenrang.Datenart) = art.name + "|" + symbol

    // Die Kette der Kursquellen meldet, welche Stufe den Verlauf eines Kuerzels geliefert hat (null: Stufe mit mehreren Anbietern, etwa
    // Kraken und Binance; dann gilt der Kurs des Werts)
    fun verlaufQuelleMerken(symbol: String, art: Quellenrang.Datenart, schluessel: String?) {
        val k = verlaufKey(symbol, art)
        if (schluessel == null) verlaufQuellen.remove(k) else verlaufQuellen[k] = schluessel
    }

    fun verlaufQuelle(symbol: String, intraday: Boolean): String? =
        verlaufQuellen[verlaufKey(symbol, if (intraday) Quellenrang.Datenart.HISTORIE_INTRADAY else Quellenrang.Datenart.HISTORIE_TAGE)]

    fun verlaufQuellenLeeren() = verlaufQuellen.clear()

    // Name der Quelle, die den Kursverlauf des Charts wirklich geliefert hat: zuerst die gemerkte Stufe der Kette, dann die Quelle des
    // Kurses (Quote.exchange nennt sie, wenn sie nicht die Hauptquelle ist), dann die Boerse hinter dem Kuerzel (MOEX:...), zuletzt die
    // Hauptquelle. Mit eigener Kursdatei steht sie dahinter, weil sie Luecken fuellt.
    fun chartQuelle(gemerkt: String?, exchange: String?, symbol: String, eigeneDatei: Boolean, deutsch: Boolean): String {
        val basis = when {
            gemerkt != null && Quellenrang.quelle(gemerkt) != null -> Quellenrang.name(gemerkt, deutsch)
            Quellenrang.quelleZuAnzeige(exchange)?.takeIf { it.schluessel != Quellenrang.Q.EIGENE } != null ->
                Quellenrang.quelleZuAnzeige(exchange)!!.anzeige(deutsch)
            symbol.startsWith("MOEX:") -> Quellenrang.name(Quellenrang.Q.MOEX, deutsch)
            else -> Quellenrang.name(Quellenrang.Q.YAHOO, deutsch)
        }
        return if (eigeneDatei) basis + ", " + Quellenrang.name(Quellenrang.Q.EIGENE, deutsch) else basis
    }

    // ------------------------------------------------------------ Depotverlauf: Marken (1407)

    const val VIERTELSTUNDE = 15 * 60_000L
    private const val TAG = 86_400_000L

    // Bei den Kurven der ersten Tage (feine Punkte) bekommt jede Viertelstunde eine eigene Marke, danach genuegt eine je Tag
    // (-1 = nach Tag zusammengefasst).
    fun markenSlot(ts: Long, jetzt: Long): Long = if (jetzt - ts <= 7 * TAG) Math.floorDiv(ts, VIERTELSTUNDE) else -1L

    // Zeitpunkt, an dem eine Marke gezeichnet wird: im Bereich der Kurve dort, wo sie liegt; kurz davor (Kauf vor dem ersten Kurs der
    // Reihe) auf dem ersten Punkt; sonst nicht.
    fun markeZeit(t: Long, t0: Long, t1: Long, toleranz: Long = 2 * 3_600_000L): Long? = when {
        t in t0..t1 -> t
        t < t0 && t0 - t <= toleranz -> t0
        else -> null
    }

    // Kopfzeile der Tageserklaerung: ein Tag mit Kauf rechnet ab dem Kaufkurs
    fun tagKopfSchluessel(zufluss: Double): String = if (zufluss > 0.0) "dv.tagKauf" else "dv.tagGanz"

    // ------------------------------------------------------------ Analytics (1411)

    // Beginn der Rechnung des groessten Rueckgangs, wenn er genannt werden soll: fehlen die aeltesten Buchungen (unvollstaendigAb), sonst
    // bei einem jungen Depot (erster Kauf vor weniger als 30 Tagen). Null sonst.
    fun rechenBeginn(unvollstaendigAb: Long?, ersterKauf: Long, jetzt: Long): Long? =
        unvollstaendigAb ?: ersterKauf.takeIf { it > 0 && jetzt - it < 30 * TAG }

    // Schwankung und Risikokennzahlen gibt es erst ab Runde2Logik.MIN_TAGE_KENNZAHL Tagen Verlauf (von, bis in ms)
    fun genugTage(von: Long, bis: Long): Boolean = (bis - von) / TAG.toDouble() >= Runde2Logik.MIN_TAGE_KENNZAHL

    // Name einer verkauften Option in Listen: Richtung, Basiswert (fehlt er, entfaellt er), Option und Verfall
    fun optionsName(richtung: String, basiswert: String?, option: String, verfall: String?): String =
        richtung + " · " + listOfNotNull(basiswert?.takeIf { it.isNotBlank() }, option).joinToString(" ") +
            (verfall?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")

    // Haltedauer in Tagen, die auf 0 Tage rundet
    fun unterEinemTag(tage: Double): Boolean = tage.isFinite() && Math.round(tage) <= 0L

    // ------------------------------------------------------------ Zielfelder (1505)

    // Zahl fuer ein Eingabefeld: auf eine Stelle gerundet, eine ganze Zahl ohne Nachkomma, mit dem Dezimaltrennzeichen der Sprache
    fun zahlEingabe(z: Double, trenner: Char): String {
        if (!z.isFinite()) return ""
        val r = Math.round(z * 10.0) / 10.0
        return (if (r == Math.floor(r)) r.toLong().toString() else r.toString()).replace('.', trenner)
    }

    // Betrag fuer ein Eingabefeld: ganze Einheiten ohne Nachkommastellen, sonst mit zwei, ohne Tausendertrennung
    fun betragText(b: Double, trenner: Char): String {
        val c = Math.round(b * 100)
        return if (c % 100 == 0L) (c / 100).toString() else "${c / 100}$trenner${(c % 100).toString().padStart(2, '0')}"
    }

    // ------------------------------------------------------------ Faktoren (1520)

    // Die Zerlegung ist unsicher: das Modell erklaert weniger als die Haelfte der Schwankung, eine Ladung liegt ueber 3 (die USA-Werte liegen
    // zwischen -1 und +1) oder eine Spanne ist weiter als 6 Einheiten
    fun faktorUnsicher(r2: Double, ladungen: List<Double>, breiten: List<Double>): Boolean =
        r2 < 0.5 || ladungen.any { abs(it) > 3.0 } || breiten.any { it > 6.0 }

    // ------------------------------------------------------------ Geldregler (1522)

    // Auf ein Vielfaches von schritt gerundet (schritt 0 oder kleiner: unveraendert)
    fun aufSchritt(v: Double, schritt: Double): Double = if (schritt > 0 && v.isFinite()) Math.round(v / schritt) * schritt else v

    // ------------------------------------------------------------ Fremdwaehrung (1512)

    // Waehrungsanteile eines Postens fuer Crash-Test und Was waere wenn: wie im Depot-Check zaehlt ein Devisenpaar als die Seite, die nicht
    // die Heimatwaehrung ist (DepotStreuung.postenWaehrung), alles andere in seiner Handelswaehrung, Fonds nach den Waehrungen ihrer Laender.
    fun waehrungVerteilung(symbol: String, handel: String, heim: String, etf: (String) -> Map<String, Double>?): Map<String, Double> =
        Waehrungsschock.verteilung(symbol, DepotStreuung.postenWaehrung(symbol, Waehrungsschock.code(handel), Waehrungsschock.code(heim)), etf)

    // ------------------------------------------------------------ Indexvergleich (1403, 1409, 1415)

    // Ergebnis in Prozent: Wert gegen eingesetztes Geld. null ohne Einsatz.
    fun ergebnisProzent(wert: Double, eingesetzt: Double): Double? =
        if (eingesetzt > 0.0 && eingesetzt.isFinite() && wert.isFinite()) (wert / eingesetzt - 1.0) * 100.0 else null

    // Abstand in Prozentpunkten, der auf eine Stelle gerundet null ist: weder vor noch hinter dem Index
    fun gleichauf(abstand: Double): Boolean = abs(abstand) < 0.05

    // Vergleichslinie bis zum letzten Kurs: Ist die Reihe aelter als der laufende Kurs, haengt er (bei offener Boerse) als letzter Punkt an.
    // Eine viel aeltere Reihe (gemerkter Stand), ein Kurs ohne Zeit und ein Fehlkurs (ueber 20 %) bleiben aussen vor.
    fun reiheMitLivePunkt(reihe: List<Pair<Long, Double>>, preis: Double, kursZeit: Long, jetzt: Long, offen: Boolean): List<Pair<Long, Double>> {
        val letzte = reihe.lastOrNull() ?: return reihe
        if (!offen || !(preis > 0.0) || !preis.isFinite()) return reihe
        val t = minOf(if (kursZeit > 0) kursZeit else jetzt, jetzt)
        if (t <= letzte.first || t - letzte.first > 30 * 60_000L) return reihe
        if (letzte.second > 0 && abs(preis / letzte.second - 1.0) > 0.2) return reihe
        return reihe + (t to preis)
    }

    // Preis zum Zeitpunkt einer feinen Kerze: ihre Eroeffnung (die Kerze steht fuer die Zeit danach, ihr Schluss waere ein spaeterer Kurs)
    fun kerzeAlsZeitpreis(c: Candle): Candle = if (c.open > 0.0 && c.open.isFinite()) c.copy(close = c.open) else c
}
