package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.floor

// [0.88] Einsichten als Saetze auf der Wertpapierseite: Aus Zahlen, die die App schon rechnet, entstehen bis zu sechs kurze
// Saetze (Lage im 52-Wochen-Bereich, KGV gegen den eigenen Median, operativer Hebel, Bilanz der Gewinnueberraschungen,
// groesstes Segment). Reine Rechnung ohne Netz und ohne java.*; der Aufrufer reicht fertige Zahlen und einen Formatierer.
// Jede Einsicht nennt den Fall (Schluessel des Satzes in i18n/Einsichten0812Texte), die eingesetzten Werte als Text und die
// Rechnung dahinter, die beim Antippen erscheint. Fehlt eine Grundlage, fehlt der Satz; nichts wird geschaetzt.
object Einsichten {

    enum class Art { LAGE_52, KGV_EIGEN, HEBEL, BILANZ, SEGMENT }

    // Einsicht: fall zusammen mit art ergibt den Textschluessel "<art>.<fall>"; args gehen in den Satz, rechnung in die Erklaerung.
    class Einsicht(val art: Art, val fall: String, val args: List<String>, val rechnung: List<String>, val werte: List<Double> = emptyList())

    interface Format {
        fun pct(v: Double, stellen: Int): String
        fun zahl(v: Double, stellen: Int): String
        fun preis(v: Double): String
        fun kompakt(v: Double): String
    }

    // ------------------------------------------------------------ Schwellen

    // Bis zu diesem Abstand unter dem 52-Wochen-Hoch gilt der Kurs als nahe am Hoch
    const val NAH_HOCH = 0.02

    // Bis zu diesem Abstand ueber dem 52-Wochen-Tief gilt der Kurs als nahe am Tief
    const val NAH_TIEF = 0.05

    // Ein Kurs weiter als diesen Faktor ausserhalb der 52-Wochen-Spanne passt nicht zu ihr (andere Waehrung oder Datenfehler)
    const val KURS_TOLERANZ = 1.5

    // Abstand zum eigenen Median, ab dem das KGV als ueber oder unter dem Schnitt gilt
    const val KGV_ABSTAND = 0.10

    // Kleiner als dieser Umsatzwandel (Anteil) macht den Quotienten des Hebels unbrauchbar
    const val MIN_UMSATZWANDEL = 0.02

    // Hebel ab diesem Wert: Gewinn waechst (oder faellt) deutlich staerker als der Umsatz; unter HEBEL_GLEICH hinkt er hinterher
    const val HEBEL_HOCH = 1.5
    const val HEBEL_GLEICH = 0.8

    // Mindestzahl der Quartale mit Erwartung fuer die Bilanz, gewertet werden die letzten ANZAHL_QUARTALE
    const val MIN_QUARTALE = 3
    const val ANZAHL_QUARTALE = 4

    // Ab diesem Anteil am Umsatz gilt das groesste Segment als Schwerpunkt
    const val SEGMENT_STARK = 0.60

    const val MAX_SAETZE = 6

    // ------------------------------------------------------------ Eingaben

    class Lage(val preis: Double, val hoch: Double, val tief: Double)

    // heute, median: Vielfaches (KGV); vonTag und bisTag: Tage seit 1970 der Reihe, aus der der Median stammt; n: Zahl der Stichtage
    class KgvSchnitt(val heute: Double, val median: Double, val vonTag: Long, val bisTag: Long, val n: Int)

    // Zwei Geschaeftsjahre: neu und alt, mit Bezeichnung (z. B. "2025"), Umsatz und operativem Gewinn in der Berichtswaehrung
    class JahrePaar(val labelNeu: String, val labelAlt: String, val umsatzNeu: Double, val umsatzAlt: Double, val ergNeu: Double, val ergAlt: Double)

    // ist und erwartet je Quartal, aelteste zuerst
    class Quartale(val paare: List<Pair<Double, Double>>)

    // Segmente (Name, Anteil am Umsatz als Anteil 0 bis 1) des Jahresberichts mit Geschaeftsjahr
    class Segmente(val anteile: List<Pair<String, Double>>, val jahr: Int)

    // ------------------------------------------------------------ Rechnung

    // Anteil als Prozentzahl ohne Vorzeichen; unter 10 Prozent mit einer Nachkommastelle
    internal fun prozent(f: Format, anteil: Double): String {
        val p = abs(anteil) * 100.0
        return f.pct(p, if (p < 10.0) 1 else 0)
    }

    fun lage(e: Lage?, f: Format): Einsicht? {
        if (e == null || !(e.preis > 0.0 && e.hoch > 0.0 && e.tief > 0.0) || e.hoch < e.tief) return null
        if (e.preis > e.hoch * KURS_TOLERANZ || e.preis < e.tief / KURS_TOLERANZ) return null
        val zumHoch = e.preis / e.hoch - 1.0
        val zumTief = e.preis / e.tief - 1.0
        val lage = if (e.hoch > e.tief) ((e.preis - e.tief) / (e.hoch - e.tief)).coerceIn(0.0, 1.0) else 1.0
        val rechnung = listOf(f.preis(e.preis), f.preis(e.hoch), f.preis(e.tief), f.pct(zumHoch * 100.0, 1), f.pct(zumTief * 100.0, 1), f.pct(lage * 100.0, 0))
        val werte = listOf(zumHoch, zumTief, lage)
        val fall = when {
            e.preis >= e.hoch -> "amHoch"
            zumHoch >= -NAH_HOCH -> "hoch"
            e.preis <= e.tief -> "amTief"
            zumTief <= NAH_TIEF -> "tief"
            lage >= 2.0 / 3.0 -> "mitteO"
            lage <= 1.0 / 3.0 -> "mitteU"
            else -> "mitteM"
        }
        val args = when (fall) {
            "amHoch", "amTief" -> emptyList()
            "tief" -> listOf(prozent(f, zumTief))
            else -> listOf(prozent(f, zumHoch))
        }
        return Einsicht(Art.LAGE_52, fall, args, rechnung, werte)
    }

    // Jahr aus Tagen seit 1970
    internal fun jahrAusTag(tag: Long): Int = 1970 + floor(tag / 365.2425).toInt()

    fun kgv(e: KgvSchnitt?, f: Format): Einsicht? {
        if (e == null || !(e.heute > 0.0 && e.median > 0.0) || e.n <= 0) return null
        val abstand = e.heute / e.median - 1.0
        val fall = when {
            abstand >= KGV_ABSTAND -> "ueber"
            abstand <= -KGV_ABSTAND -> "unter"
            else -> "gleich"
        }
        val jahr = jahrAusTag(e.vonTag).toString()
        val args = listOf(f.zahl(e.heute, 1), prozent(f, abstand), f.zahl(e.median, 1), jahr)
        val rechnung = listOf(f.zahl(e.heute, 1), f.pct(abstand * 100.0, 1), f.zahl(e.median, 1), jahr, e.n.toString())
        return Einsicht(Art.KGV_EIGEN, fall, args, rechnung, listOf(abstand))
    }

    fun hebel(e: JahrePaar?, f: Format): Einsicht? {
        if (e == null || !(e.umsatzNeu > 0.0 && e.umsatzAlt > 0.0 && e.ergNeu > 0.0 && e.ergAlt > 0.0)) return null
        if (!(e.ergNeu.isFinite() && e.umsatzNeu.isFinite())) return null
        val wu = e.umsatzNeu / e.umsatzAlt - 1.0
        val we = e.ergNeu / e.ergAlt - 1.0
        if (abs(wu) < MIN_UMSATZWANDEL) return null
        val h = we / wu
        val fall = if (wu > 0.0) {
            when {
                we < 0.0 -> "schwachMinus"
                h >= HEBEL_HOCH -> "hoch"
                h >= HEBEL_GLEICH -> "gleich"
                else -> "schwachPlus"
            }
        } else {
            when {
                we >= 0.0 -> "abwaertsPlus"
                h >= HEBEL_HOCH -> "abwaerts"
                else -> "abwaertsMild"
            }
        }
        val args = listOf(prozent(f, wu), prozent(f, we), f.zahl(h, 1))
        val rechnung = listOf(
            e.labelNeu, e.labelAlt, f.kompakt(e.umsatzNeu), f.kompakt(e.umsatzAlt), f.kompakt(e.ergNeu), f.kompakt(e.ergAlt),
            f.pct(wu * 100.0, 1), f.pct(we * 100.0, 1), f.zahl(h, 1),
        )
        return Einsicht(Art.HEBEL, fall, args, rechnung, listOf(wu, we, h))
    }

    fun bilanz(e: Quartale?, f: Format): Einsicht? {
        if (e == null) return null
        val brauchbar = e.paare.filter { Gewinnueberraschung.vergleichbar(it.first, it.second) && Gewinnueberraschung.abweichung(it.first, it.second) != null }
        val b = Gewinnueberraschung.bilanz(brauchbar, ANZAHL_QUARTALE)
        if (b.gezaehlt < MIN_QUARTALE) return null
        val rahmen = b.gezaehlt - b.uebertroffen - b.verfehlt
        val fall = when {
            b.uebertroffen == b.gezaehlt -> "alle"
            b.verfehlt == b.gezaehlt -> "keine"
            rahmen == b.gezaehlt -> "rahmen"
            else -> "gemischt"
        }
        val args = listOf(b.gezaehlt.toString(), b.uebertroffen.toString(), b.verfehlt.toString())
        val rechnung = listOf(f.pct(Gewinnueberraschung.SCHWELLE, 0), b.gezaehlt.toString(), b.uebertroffen.toString(), b.verfehlt.toString(), rahmen.toString())
        return Einsicht(Art.BILANZ, fall, args, rechnung, listOf(b.uebertroffen.toDouble(), b.verfehlt.toDouble(), b.gezaehlt.toDouble()))
    }

    fun segment(e: Segmente?, f: Format): Einsicht? {
        if (e == null) return null
        val s = e.anteile.filter { it.second.isFinite() && it.second > 0.0 && it.first.isNotBlank() }.sortedByDescending { it.second }
        if (s.size < 2) return null
        val vorn = s[0]
        val fall = if (vorn.second >= SEGMENT_STARK) "stark" else "vorn"
        val args = listOf(vorn.first, prozent(f, vorn.second))
        val rechnung = listOf(e.jahr.toString(), s[1].first, prozent(f, s[1].second), prozent(f, SEGMENT_STARK))
        return Einsicht(Art.SEGMENT, fall, args, rechnung, listOf(vorn.second, s[1].second))
    }

    // Alle Einsichten in fester Reihenfolge, hoechstens MAX_SAETZE
    fun alle(lage: Lage?, kgv: KgvSchnitt?, hebel: JahrePaar?, bilanz: Quartale?, segment: Segmente?, f: Format): List<Einsicht> =
        listOfNotNull(lage(lage, f), kgv(kgv, f), hebel(hebel, f), bilanz(bilanz, f), segment(segment, f)).take(MAX_SAETZE)
}
