package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lot
import app.tryfolio.data.Position
import app.tryfolio.market.Portfolioverlauf
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap

// [0.90] Kaufwert in der Anzeigewaehrung mit dem Wechselkurs vom Kauftag.
// Die App bucht in Euro: avgPrice und Posten stehen in Euro zum Kurs des Kaufs. Zeigt die App eine andere Waehrung, nahm sie
// bisher den Kurs von heute auch fuer den Kaufwert. Dann fehlt der Waehrungseffekt im Ergebnis: Eine Euro-Aktie, gekauft bei
// 1,05 Dollar je Euro und heute bei 1,15 Dollar je Euro, zeigte in Dollar 0 Prozent, obwohl der Dollarwert gestiegen ist.
// Hier gilt: Kaufwert in Anzeigewaehrung = Summe (Stueck x Euro-Kaufpreis x Kurs am Kauftag). Je Kauf (Posten) getrennt, Kurs am
// Kauftag oder letzter Handelstag davor. Ist Handels- gleich Anzeigewaehrung, ergibt das genau den Kaufpreis in dieser Waehrung.
// Damit alle Anzeigen (Depotliste, Position, Summe, Widgets) ohne Umbau weiter in Euro rechnen und mit dem Kurs von heute umgestellt
// werden, liefert faktor den Quotienten Kurs am Kauftag durch Kurs heute: Kaufwert in Euro mal faktor, dann mal Kurs von heute,
// ergibt den Kaufwert in der Anzeigewaehrung. Fehlt der Verlauf (offline, noch nicht geladen), ist der Faktor 1 (Kurs von heute).
object KaufTagKurs {
    // Anzeigewaehrung und ihr Kurs je Euro (heute); die Oberflaeche setzt sie. Euro und Vorgabe: kein Eingriff.
    @Volatile var anzeige: () -> Pair<String, Double> = { "EUR" to 1.0 }

    // Tagesschlusskurse je Waehrung (Einheiten je Euro), Tag seit 1970 -> Kurs
    @Volatile private var reihen: Map<String, TreeMap<Long, Double>> = emptyMap()
    private val zwischen = ConcurrentHashMap<String, Double>()

    // Stand des Verlaufs; die Oberflaeche liest ihn mit, damit Anzeigen nach dem Laden neu rechnen.
    @Volatile var stand: Int = 0
        private set

    fun hat(waehrung: String): Boolean = reihen[waehrung]?.isNotEmpty() == true

    // Verlauf des Paars EUR<waehrung>=X merken (aufsteigend); leer oder zu kurz wird nicht gemerkt.
    fun setzen(waehrung: String, verlauf: List<Candle>) {
        val karte = handelstagKarte(verlauf)
        if (karte.isEmpty()) return
        reihen = reihen + (waehrung to karte)
        zwischen.clear()
        stand++
    }

    // [0.90] Handelstag einer Tageskerze. Yahoo stempelt Devisen-Tageskerzen auf 00:00 Londoner Zeit, im Sommer also 23:00 UTC des
    // Vortags (Kerze mit Stempel 20.07. 23:00 UTC = Handelstag 21.07.); im Winter 00:00 UTC. Wer einfach das UTC-Datum nimmt, ordnet
    // im Sommer den Kurs dem Vortag zu und ein Kauf am Montag bekommt den Kurs vom Dienstag. Alles ab 21:00 UTC gehoert zum
    // naechsten Tag (auch Boersen vor UTC wie Sydney); sonst bleibt das UTC-Datum.
    private const val TAGESBEGINN_VERSCHIEBUNG_MS = 3 * 3_600_000L
    fun handelstag(t: Long): Long = Portfolioverlauf.tag(t + TAGESBEGINN_VERSCHIEBUNG_MS)

    fun handelstagKarte(kerzen: List<Candle>): TreeMap<Long, Double> = TreeMap<Long, Double>().apply {
        kerzen.sortedBy { it.t }.forEach { if (it.close.isFinite() && it.close > 0) put(handelstag(it.t), it.close) }
    }

    // [0.90] Devisenkerzen mit dem Stempel auf ihren Handelstag gesetzt (00:00 UTC des Handelstags), fuer Zuordnungen nach Tag
    // (Depotverlauf, Hebel-Umrechnung, Berichtswaehrung). Eine Kerze je Handelstag, aufsteigend.
    fun handelstagKerzen(kerzen: List<Candle>): List<Candle> {
        val m = TreeMap<Long, Candle>()
        kerzen.sortedBy { it.t }.forEach { val t = Portfolioverlauf.ms(handelstag(it.t)); m[t] = it.copy(t = t) }
        return m.values.toList()
    }

    // Zuruecksetzen (Tests)
    fun leeren() { reihen = emptyMap(); zwischen.clear(); stand++; anzeige = { "EUR" to 1.0 } }

    // Kurs je Euro am Zeitpunkt ts: Schluss des Tages oder des letzten Handelstags davor; vor dem Beginn der Reihe der erste.
    // Ohne Zeitpunkt oder ohne Reihe null.
    fun kursAm(karte: TreeMap<Long, Double>?, ts: Long): Double? {
        if (karte == null || karte.isEmpty() || ts <= 0L) return null
        return (Portfolioverlauf.kursAm(karte, Portfolioverlauf.tag(ts)) ?: karte.firstEntry().value).takeIf { it.isFinite() && it > 0 }
    }

    fun posten(p: Position): List<Lot> = p.lots.ifEmpty { listOf(Lot(p.qty, p.avgPrice, p.openedAt)) }

    // Kaufwert der Posten in Euro mal Kurs am Kauftag (je Posten), also in der Waehrung der Karte. Posten ohne Kauftag oder
    // ohne Kurs zaehlen mit heute.
    fun kaufwertInAnzeige(posten: List<Lot>, karte: TreeMap<Long, Double>?, heute: Double): Double =
        posten.sumOf { it.qty * it.price * kursFuer(karte, it.ts, heute) }

    // Kurs fuer einen Kauf: der des Kauftags; ein Kauf am letzten Tag der Reihe oder danach (heute) gilt mit dem Kurs von heute.
    private fun kursFuer(karte: TreeMap<Long, Double>?, ts: Long, heute: Double): Double {
        if (karte == null || karte.isEmpty() || ts <= 0L || Portfolioverlauf.tag(ts) >= karte.lastKey()) return heute
        return kursAm(karte, ts) ?: heute
    }

    // [0.90] Kurs je Euro, mit dem ein Kauf am Zeitpunkt ts in der Waehrung gebucht und angezeigt wird: derselbe wie fuer den Kaufwert
    // (Tagesschluss des Kauftags oder letzter Handelstag davor; heute und ohne Verlauf der Kurs von heute).
    fun kursFuerKauf(waehrung: String, ts: Long, heute: Double): Double {
        if (waehrung == "EUR" || waehrung.isEmpty() || !heute.isFinite() || heute <= 0.0) return heute
        return kursFuer(reihen[waehrung], ts, heute)
    }

    // [0.90] Kurs je Euro, mit dem die Anzeige eines Werts in seiner eigenen Handelswaehrung rechnet: zeigt die App die Waehrung, in der
    // der Wert notiert, rechnet das Positionsdetail mit dem Kurs der Notierung selbst (nativePrice durch price), nicht mit dem
    // Kurs der Anzeigewaehrung. Buchung (Import) und Anzeige nehmen diesen einen Kurs, sonst weicht die Anzeige um den Unterschied
    // der beiden Kursquellen von der Eingabe ab. Null: kein solcher Fall, es gilt der Kurs der Anzeigewaehrung.
    fun nativKurs(anzeige: String, nativWaehrung: String, nativFaktor: Double): Double? =
        if (anzeige != "EUR" && anzeige.isNotEmpty() && anzeige == nativWaehrung && nativFaktor.isFinite() && nativFaktor > 0.0) nativFaktor else null

    // Getippter Kaufpreis in der Anzeigewaehrung als Euro-Preis der Buchung: Kurs vom Kauftag, damit die Anzeige (Euro mal Kurs vom
    // Kauftag) genau die Eingabe zeigt. Nicht gerundet, die Anzeige rundet auf Cent.
    fun eingabeInEuro(eingabe: Double, waehrung: String, heute: Double, ts: Long): Double =
        Eingabegeld.inEuro(eingabe, kursFuerKauf(waehrung, ts, heute))

    // Euro-Preis eines Kaufs vom Zeitpunkt ts in der Anzeigewaehrung (Vorbelegung des Eingabefelds, etwa der Schlusskurs des Tages).
    fun euroInEingabe(euro: Double, waehrung: String, heute: Double, ts: Long): Double =
        Eingabegeld.inAnzeige(euro, kursFuerKauf(waehrung, ts, heute))

    // [0.90] Schlusskurs des Kauftags (Euro, Tagesverlauf der App: Notierung zum Kurs von heute umgerechnet) als Vorschlag in der
    // Anzeigewaehrung. Notiert der Wert in der Anzeigewaehrung (nativ), ist es der echte Schlusskurs in ihr, Euro mal Kurs von heute,
    // so wie ihn die Zeile "Schlusskurs" nennt; sonst der Euro-Preis zum Kurs vom Kauftag (Euro-Aktie in Dollar).
    fun vorschlag(euro: Double, waehrung: String, heute: Double, ts: Long, nativ: Boolean): Double =
        if (nativ) Eingabegeld.inAnzeige(euro, heute) else euroInEingabe(euro, waehrung, heute, ts)

    // Quotient Kaufwert in Anzeigewaehrung durch (Kaufwert in Euro mal Kurs von heute); 1, wenn nichts zu tun ist.
    fun faktor(posten: List<Lot>, karte: TreeMap<Long, Double>?, heute: Double): Double {
        if (karte == null || !heute.isFinite() || heute <= 0.0) return 1.0
        val euro = posten.sumOf { it.qty * it.price }
        if (!euro.isFinite() || euro == 0.0) return 1.0
        val f = kaufwertInAnzeige(posten, karte, heute) / (euro * heute)
        return if (f.isFinite() && f > 0.0) f else 1.0
    }

    // Faktor einer Position fuer die Waehrung (heute: ihr Kurs je Euro). Zwischengespeichert je Position und Stand des Verlaufs.
    fun faktor(p: Position, waehrung: String, heute: Double): Double {
        if (waehrung == "EUR" || waehrung.isEmpty()) return 1.0
        val karte = reihen[waehrung] ?: return 1.0
        val schluessel = "$waehrung|${p.key}|${p.qty}|${p.avgPrice}|${p.openedAt}|${p.lots.size}|${p.lots.lastOrNull()?.ts}|$heute"
        if (zwischen.size > 4000) zwischen.clear()
        return zwischen.getOrPut(schluessel) { faktor(posten(p), karte, heute) }
    }

    // Faktor einer Position fuer die gerade gezeigte Anzeigewaehrung.
    fun faktor(p: Position): Double {
        val (w, heute) = anzeige()
        return faktor(p, w, heute)
    }
}
