package app.tryfolio.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

// Faires KGV (0.78, erweitert 0.85): welches KGV zur Firma passt, aus Stabilitaet, Marktstellung, Rentabilitaet und
// stetigem Gewinnwachstum. Die Stufen sind Festlegungen der App.
//   faires KGV = min(obergrenze(wachstum), (Sockel + Aufschlag Stabilitaet + Aufschlag Marktstellung + Aufschlag Wachstum) × Faktor Rentabilitaet)
//  - Sockel 8: das KGV einer Firma ohne besondere Staerken.
//  - Stabilitaet, 0,5 bis 2 Punkte: wachstumsbereinigte Schwankung der Jahresgewinne (relative Abweichung vom nicht-negativen
//    exponentiellen Trend, mindestens drei Jahre). Stetiges Wachstum wird nicht als Instabilitaet bestraft. Bis 0,15 gibt 2,
//    bis 0,30 gibt 1,5, bis 0,50 gibt 1, darueber oder mit einem Verlustjahr 0,5.
//  - Marktstellung, 0 bis 3 Punkte: Punktzahl der Marktmacht (0 bis 100, ab zwei Bausteinen) mal 3 durch 100.
//    Ersatzweise die Umsatzrendite in fuenf Stufen: bis 3 % gibt 0, bis 5 % 0,75, bis 7 % 1,5, bis 12 % 2,25,
//    darueber 3.
//  - Wachstum: ab 5 % stabilem Gewinnwachstum pro Jahr (Schwankung bis 0,30) bis 25 % ein Aufschlag von 0,5 Punkten je
//    Prozentpunkt Ueberwachstum; die Obergrenze steigt damit wachstumsabhaengig von 18,2 auf bis zu 35,0.
//  - Rentabilitaet: Eigenkapitalrendite durch 12 %, begrenzt auf 0,7 bis 1,4.
// Fehlt eine der drei Grundangaben, gibt es kein Ergebnis. Reine Rechnung.
object FairesKgv {

    const val SOCKEL = 8.0
    const val MIN_JAHRE = 3

    // Wachstumsbereinigte Schwankung der Gewinne (relative Streuung um den Trend) bis zu dieser Grenze gibt den Aufschlag daneben.
    val STABIL_STUFEN = listOf(0.15 to 2.0, 0.30 to 1.5, 0.50 to 1.0)
    const val STABIL_MIN = 0.5

    // Umsatzrendite in Prozent bis zu dieser Grenze gibt den Aufschlag daneben.
    val MARGE_STUFEN = listOf(3.0 to 0.0, 5.0 to 0.75, 7.0 to 1.5, 12.0 to 2.25)
    const val MARKT_MAX = 3.0

    const val RENDITE_NORMAL = 12.0
    const val FAKTOR_MIN = 0.7
    const val FAKTOR_MAX = 1.4

    // Wachstumsaufschlag und wachstumsabhaengige Obergrenze (0.85): ab 5 % stabilem Gewinnwachstum pro Jahr bis 25 %
    const val WACHSTUM_SCHWELLE = 5.0
    const val WACHSTUM_MAX = 25.0
    const val WACHSTUM_FAKTOR = 0.5
    const val WACHSTUM_STABIL_MAX = 0.30
    const val OBERGRENZE_BASIS = (SOCKEL + 2.0 + MARKT_MAX) * FAKTOR_MAX // 18.2
    const val OBERGRENZE_MAX = 35.0

    // schwankung: wachstumsbereinigte Streuung der Gewinne um den Trend, null bei einem Verlustjahr. ausMarktmacht: die
    // Marktstellung stammt aus der Marktmacht, sonst aus der Umsatzrendite. marktWert: Punktzahl der Marktmacht bzw.
    // Umsatzrendite in Prozent. wachstum: historisches Gewinnwachstum in Prozent pro Jahr (null ohne positive Reihe).
    data class Ergebnis(
        val fair: Double,
        val stabil: Double, val schwankung: Double?, val jahre: Int,
        val markt: Double, val ausMarktmacht: Boolean, val marktWert: Double,
        val faktor: Double, val rendite: Double,
        val wachstum: Double? = null,
        val wachstumAufschlag: Double = 0.0,
    )

    // Aufschlag fuer stabile Gewinne mit der wachstumsbereinigten Schwankung; null mit weniger als drei Jahren.
    // Rechnet die relative Streuung um den nicht-negativen exponentiellen Trend (Steigung b >= 0): stetig wachsende Gewinne
    // ergeben eine Streuung nahe 0 (volle Stabilitaet 2,0), schrumpfende oder stark schwankende Gewinne bleiben abgestraft.
    fun stabilitaet(gewinne: List<Double>): Pair<Double, Double?>? {
        val g = gewinne.filter { it.isFinite() }
        if (g.size < MIN_JAHRE) return null
        if (g.any { it <= 0 }) return STABIL_MIN to null
        val n = g.size
        val y = DoubleArray(n) { ln(g[it]) }
        val xMean = (n - 1) / 2.0
        val yMean = y.average()
        var sxy = 0.0
        var sxx = 0.0
        for (i in 0 until n) {
            val dx = i - xMean
            sxy += dx * (y[i] - yMean)
            sxx += dx * dx
        }
        // Nur nicht-negatives Wachstum als Trend abziehen; stetiges Schrumpfen gilt nicht als stabil
        val b = if (sxx > 0.0) maxOf(0.0, sxy / sxx) else 0.0
        val a = yMean - b * xMean
        var sumSq = 0.0
        for (i in 0 until n) {
            val trend = exp(a + b * i)
            val rel = (g[i] - trend) / trend
            sumSq += rel * rel
        }
        val vk = sqrt(sumSq / n)
        return (STABIL_STUFEN.firstOrNull { vk <= it.first }?.second ?: STABIL_MIN) to vk
    }

    // Wachstumsabhaengige Obergrenze fuer das faire KGV: 18,2 bei 0 bis 5 % Wachstum, darueber linear bis 35,0 bei 25 %+.
    fun obergrenze(wachstumProzent: Double?): Double {
        if (wachstumProzent == null || !wachstumProzent.isFinite() || wachstumProzent <= WACHSTUM_SCHWELLE) return OBERGRENZE_BASIS
        val anteil = ((wachstumProzent - WACHSTUM_SCHWELLE) / (WACHSTUM_MAX - WACHSTUM_SCHWELLE)).coerceIn(0.0, 1.0)
        return OBERGRENZE_BASIS + anteil * (OBERGRENZE_MAX - OBERGRENZE_BASIS)
    }

    // Aufschlag aus stetigem Gewinnwachstum (Prozent pro Jahr) und das gemessene Wachstum selbst.
    fun wachstumAufschlag(gewinne: List<Double>, schwankung: Double?): Pair<Double, Double?> {
        val g = gewinne.filter { it.isFinite() }
        if (g.size < MIN_JAHRE || g.any { it <= 0 }) return 0.0 to null
        val cagr = ReverseDcf.bisher(g)?.takeIf { it.isFinite() } ?: return 0.0 to null
        if (schwankung == null || schwankung > WACHSTUM_STABIL_MAX || cagr <= WACHSTUM_SCHWELLE) return 0.0 to cagr
        val ueber = (cagr - WACHSTUM_SCHWELLE).coerceIn(0.0, WACHSTUM_MAX - WACHSTUM_SCHWELLE)
        return (ueber * WACHSTUM_FAKTOR) to cagr
    }

    // Aufschlag aus der Umsatzrendite in Prozent.
    fun marktAusMarge(marge: Double): Double = MARGE_STUFEN.firstOrNull { marge <= it.first }?.second ?: MARKT_MAX

    // Aufschlag aus der Punktzahl der Marktmacht (0 bis 100).
    fun marktAusPunkten(punkte: Double): Double = punkte.coerceIn(0.0, 100.0) / 100.0 * MARKT_MAX

    fun faktor(ekRendite: Double): Double = (ekRendite / RENDITE_NORMAL).coerceIn(FAKTOR_MIN, FAKTOR_MAX)

    // gewinne: Jahresgewinne, aelteste zuerst. marktmacht: Punktzahl 0 bis 100, nur wenn sie eine Stufe hat.
    // umsatzrendite und ekRendite in Prozent; null ohne Angabe.
    fun berechne(gewinne: List<Double>, marktmacht: Double?, umsatzrendite: Double?, ekRendite: Double?): Ergebnis? {
        val (stabil, vk) = stabilitaet(gewinne) ?: return null
        val roe = ekRendite?.takeIf { it.isFinite() } ?: return null
        val mm = marktmacht?.takeIf { it.isFinite() }
        val marge = umsatzrendite?.takeIf { it.isFinite() }
        val markt = mm?.let { marktAusPunkten(it) } ?: marge?.let { marktAusMarge(it) } ?: return null
        val f = faktor(roe)
        val (wAufschlag, cagr) = wachstumAufschlag(gewinne, vk)
        val roh = (SOCKEL + stabil + markt + wAufschlag) * f
        val fair = minOf(roh, obergrenze(if (wAufschlag > 0.0) cagr else null))
        return Ergebnis(fair, stabil, vk, gewinne.count { it.isFinite() }, markt, mm != null, mm ?: marge!!, f, roe, cagr, wAufschlag)
    }

    // Aktuelles KGV gegen das faire in Prozent (positiv: teurer als fair); null ohne positives KGV.
    fun abstand(kgv: Double?, fair: Double): Double? = if (kgv != null && kgv > 0 && fair > 0) (kgv / fair - 1.0) * 100.0 else null

    // Ampel der Zeile (Anzeige der App): gruen bis zum fairen KGV, gelb bis 25 % darueber, sonst rot.
    const val SPIELRAUM = 25.0

    fun ampel(abstand: Double?): Bewertungsblick.Ampel? = when {
        abstand == null -> null
        abstand <= 0.0 -> Bewertungsblick.Ampel.GRUEN
        abstand <= SPIELRAUM -> Bewertungsblick.Ampel.GELB
        else -> Bewertungsblick.Ampel.ROT
    }
}
