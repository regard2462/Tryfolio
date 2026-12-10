package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Historie078.Punkt

// Gewinnlinie im Kurschart: Gewinn je Aktie (verwaessert, zwoelf Monate gleitend, sonst Jahreswerte) mal einem KGV.
// Das KGV ist 15 oder der eigene Median des Werts. Nur Rechnung ohne Oberflaeche. Die Gewinne kommen aus den vorhandenen
// Stichtagen (Historie078.Basis), die Linie liegt in der Waehrung der Kerzen.
object Gewinnlinie {
    const val KGV_FEST = 15.0

    // Groesster Abstand zweier Stichtage, ueber den die Linie noch verbindet (Jahreswerte liegen etwa 365 Tage auseinander).
    const val MAX_LUECKE_TAGE = 400L

    // Gemerkt wird die Wahl im Text der Indikatoren (kommagetrennte Schluessel), neben den eigentlichen Indikatoren.
    const val SCHLUESSEL_FEST = "gewinn15"
    const val SCHLUESSEL_MEDIAN = "gewinnmedian"

    enum class Modus(val schluessel: String) { FEST(SCHLUESSEL_FEST), MEDIAN(SCHLUESSEL_MEDIAN) }

    enum class Grund { KEINE_DATEN, VERLUST, WAEHRUNG }

    // eps: Gewinn je Aktie je Stichtag in der Waehrung der Kerzen (aufsteigend nach Tag, auch nicht positive Werte), medianKgv:
    // Median des eigenen KGV an den Stichtagen (null bei zu wenig Stichtagen), grund: warum es keine Linie gibt (sonst null).
    class Daten(val eps: List<Punkt>, val medianKgv: Double?, val grund: Grund?) {
        val verfuegbar: Boolean get() = grund == null && eps.isNotEmpty()
    }

    fun leer(grund: Grund) = Daten(emptyList(), null, grund)

    // Linie mit dem KGV, das sie benutzt.
    class Ergebnis(val werte: List<Double?>, val kgv: Double)

    // Gewaehlte Art aus den Schluesseln des Indikatortexts; null = aus.
    fun modus(schluessel: Collection<String>): Modus? = when {
        SCHLUESSEL_MEDIAN in schluessel -> Modus.MEDIAN
        SCHLUESSEL_FEST in schluessel -> Modus.FEST
        else -> null
    }

    fun istSchluessel(s: String) = s == SCHLUESSEL_FEST || s == SCHLUESSEL_MEDIAN

    // Indikatortext mit der neuen Wahl: die anderen Schluessel bleiben, die Gewinnlinie steht hinten.
    fun mitModus(text: String, modus: Modus?): String =
        (text.split(',').map { it.trim() }.filter { it.isNotEmpty() && !istSchluessel(it) } + listOfNotNull(modus?.schluessel)).joinToString(",")

    // Indikatortext ohne die Gewinnlinie und der Rest, wenn die Indikatoren neu geschrieben werden.
    fun ohneGewinnlinie(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() && !istSchluessel(it) }

    fun kgv(d: Daten, modus: Modus): Double? = when (modus) {
        Modus.FEST -> KGV_FEST
        Modus.MEDIAN -> d.medianKgv?.takeIf { it.isFinite() && it > 0 }
    }

    fun tag(zeitMs: Long): Long = zeitMs.floorDiv(86_400_000L)

    // Gewinn je Aktie an einem Tag: am Stichtag selbst sein Wert, zwischen zwei Stichtagen geradlinig, nach dem letzten gleich
    // dem letzten Wert (bis zur Luecke). Vor dem ersten Stichtag, in zu grossen Luecken und bei einem nicht positiven Wert an
    // einem der beiden Enden null, die Linie setzt dort aus.
    fun epsAn(eps: List<Punkt>, tag: Long): Double? {
        var lo = 0
        var hi = eps.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (eps[m].tag <= tag) lo = m + 1 else hi = m
        }
        val i = lo - 1
        if (i < 0) return null
        val a = eps[i]
        if (!(a.wert > 0.0) || !a.wert.isFinite()) return null
        if (tag == a.tag) return a.wert
        val b = eps.getOrNull(i + 1)
        if (b == null) return if (tag - a.tag <= MAX_LUECKE_TAGE) a.wert else null
        val luecke = b.tag - a.tag
        if (luecke > MAX_LUECKE_TAGE || !(b.wert > 0.0) || !b.wert.isFinite()) return null
        return a.wert + (b.wert - a.wert) * (tag - a.tag).toDouble() / luecke
    }

    // Linie je Kerze (zeiten: Zeitpunkte der Kerzen in Millisekunden); null ohne Daten oder ohne gewaehltes KGV.
    fun linie(d: Daten, modus: Modus, zeiten: List<Long>): Ergebnis? {
        if (!d.verfuegbar) return null
        val k = kgv(d, modus) ?: return null
        val werte = zeiten.map { t -> epsAn(d.eps, tag(t))?.let { it * k } }
        return if (werte.any { it != null }) Ergebnis(werte, k) else null
    }

    // Median des eigenen KGV an den Stichtagen (Kurs aus kurse in Handelswaehrung, faktor in die Berichtswaehrung); null, wenn
    // weniger als Historie078.MINDEST_PUNKTE Stichtage ein sinnvolles KGV ergeben.
    fun medianKgv(basen: List<Historie078.Basis>, kurse: List<Candle>, faktor: Double): Double? {
        if (kurse.isEmpty()) return null
        val werte = Historie078.reihe(Historie078.Art.KGV, basen, kurse, faktor)
            .map { it.wert }.filter { it <= Historie078.obergrenze(Historie078.Art.KGV) }.sorted()
        if (werte.size < Historie078.MINDEST_PUNKTE) return null
        return Historie078.perzentil(werte, 0.5).takeIf { it > 0 }
    }

    // Daten aus den Stichtagen. waehrungsFaktor: Kurs in Berichtswaehrung je Kurs in Handelswaehrung (Historie078.waehrungsFaktor),
    // null bei verschiedenen Waehrungen. euroJeHandel: Euro je Einheit der Handelswaehrung, mit dem die Kerzen umgerechnet sind.
    fun daten(basen: List<Historie078.Basis>, kurse: List<Candle>, waehrungsFaktor: Double?, euroJeHandel: Double?): Daten {
        if (waehrungsFaktor == null || !(waehrungsFaktor > 0.0)) return leer(Grund.WAEHRUNG)
        if (euroJeHandel == null || !(euroJeHandel > 0.0) || !euroJeHandel.isFinite()) return leer(Grund.KEINE_DATEN)
        val roh = basen.mapNotNull { b -> b.eps?.takeIf { it.isFinite() }?.let { Punkt(b.tag, it) } }.sortedBy { it.tag }
        if (roh.isEmpty()) return leer(Grund.KEINE_DATEN)
        if (roh.none { it.wert > 0.0 }) return leer(Grund.VERLUST)
        val eps = roh.map { Punkt(it.tag, it.wert / waehrungsFaktor * euroJeHandel) }
        return Daten(eps, medianKgv(basen, kurse, waehrungsFaktor), null)
    }
}
