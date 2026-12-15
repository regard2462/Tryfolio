package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.data.Candle
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.time.LocalDate
import kotlin.math.pow
import kotlin.math.sqrt

// Krisen, Schwankung und Streuung im Rueckblick des Aktienfinders (0.80): dieselben Stichtage und dieselbe Auswahl
// wie das monatliche Umschichten (FinderRueckblickMessung.monate), Top 20 nach Kosten gegen MSCI World und S&P 500.
// Alle Reihen sind Kurse ohne Dividenden. Die Zusammenfassung (nur Kennzahlen) steht im Block "risiko" von
// assets/indikatoren/finder_rueckblick.json; aeltere Dateien ohne den Block bleiben lesbar.
object FinderRisiko {

    // Ein Einbruch zaehlt ab diesem Rueckgang des S&P 500 vom Hoch.
    const val KRISE = 0.15

    // Mindestzahl an Monaten fuer Schwankung und Richtung.
    const val MIN_MONATE = 12

    // Mindestzahl an Werten mit bekannter Branche, damit ein Stichtag fuer die Streuung zaehlt.
    const val MIN_BRANCHE = 5

    // ------------------------------------------------------------ Datenklassen

    // Ergebnis einer Reihe im Einbruch: Verlust vom eigenen Hoch bis zum eigenen Tief im Zeitfenster (Anteil, positiv),
    // Monate vom Tief bis zum alten Stand (null: bis zum Ende der Daten nicht erreicht).
    @Serializable
    data class Phase(val verlust: Double = 0.0, val erholung: Int? = null)

    // Ein Einbruch des S&P 500: Tag des Hochs und des Tiefs (Tageskurse), dazu je Reihe das Ergebnis in diesem Fenster.
    // msci und spx stehen nicht in der Datei: die App rechnet sie aus den Kursreihen der Indizes (mitIndexReihen); null, solange
    // die Reihen fehlen.
    @Serializable
    data class Krise(
        val hoch: String = "", val tief: String = "",
        val top20: Phase = Phase(), @Transient val msci: Phase? = null, @Transient val spx: Phase? = null,
    )

    // Mittlere Monatsrendite in Monaten, in denen der S&P 500 fiel (ab) und in denen er stieg (auf).
    @Serializable
    data class Mittel(val ab: Double = 0.0, val auf: Double = 0.0)

    @Serializable
    data class Richtung(
        val monateAb: Int = 0, val monateAuf: Int = 0,
        val top20: Mittel = Mittel(), val msci: Mittel = Mittel(), val spx: Mittel = Mittel(),
    ) {
        // Wie viel vom mittleren Minus des S&P 500 in fallenden Monaten eine Reihe mitnahm (1,0 = gleich viel)
        fun abAnteil(g: Mittel): Double? = if (spx.ab < 0) g.ab / spx.ab else null

        // Wie viel vom mittleren Plus in steigenden Monaten (1,0 = gleich viel)
        fun aufAnteil(g: Mittel): Double? = if (spx.auf > 0) g.auf / spx.auf else null
    }

    // Schwankung pro Jahr (Standardabweichung der Monatsrenditen mal Wurzel 12), groesster Rueckgang ueber den ganzen
    // Zeitraum (Anteil, positiv), schlechteste zwoelf Monate (Rendite, meist negativ) und Rendite pro Jahr.
    @Serializable
    data class Kennzahl(val schwankung: Double = 0.0, val rueckgang: Double = 0.0, val schlecht12: Double = 0.0, val rendite: Double = 0.0) {
        // Rendite pro Jahr je Einheit Schwankung (ohne Zins)
        val jeSchwankung: Double get() = if (schwankung > 1e-12) rendite / schwankung else 0.0
    }

    @Serializable
    data class Schwankung(val monate: Int = 0, val top20: Kennzahl = Kennzahl(), val msci: Kennzahl = Kennzahl(), val spx: Kennzahl = Kennzahl())

    // Branchen unter den Top 20 (Schnitt der Stichtage) und im S&P 500 laut Mitgliederliste (alle bewerteten Werte,
    // gleich gewichtet, weil Marktwerte fehlen). anteil: Anteil der groessten Branche im Schnitt, anteilMax im Hoechstfall.
    // vorn: Branche, die an den meisten Stichtagen den groessten Anteil hatte, vornAnteil: Anteil dieser Stichtage.
    // austausch: mittlerer Anteil neuer Werte je Monat. bekannt: Anteil der Top-20-Werte mit bekannter Branche.
    @Serializable
    data class Streuung(
        val stichtage: Int = 0,
        val branchen: Double = 0.0, val anteil: Double = 0.0, val anteilMax: Double = 0.0, val vorn: String = "", val vornAnteil: Double = 0.0,
        val spxBranchen: Double = 0.0, val spxAnteil: Double = 0.0, val spxAnteilMax: Double = 0.0, val spxVorn: String = "",
        val austausch: Double = 0.0, val bekannt: Double = 0.0,
    )

    @Serializable
    data class Block(
        val krisen: List<Krise> = emptyList(),
        val richtung: Richtung? = null,
        val schwankung: Schwankung? = null,
        val streuung: Streuung? = null,
    ) {
        val leer: Boolean get() = krisen.isEmpty() && richtung == null && schwankung == null && streuung == null
    }

    // ------------------------------------------------------------ Reihen

    // Stand am Ende jedes Monats nach Rendite je Monat: Index 0 ist der erste Stichtag (1,0), n die Zahl der Monate.
    fun staende(r: List<Double>): DoubleArray {
        val l = DoubleArray(r.size + 1)
        l[0] = 1.0
        for (i in r.indices) l[i + 1] = l[i] * (1.0 + r[i])
        return l
    }

    // Tage zu den Staenden: die Stichtage, am Ende das Monatsende nach dem letzten.
    fun tage(m: List<FinderRueckblickMessung.Monat>): LongArray {
        val t = LongArray(m.size + 1)
        for (i in m.indices) t[i] = m[i].tag
        val letzter = LocalDate.ofEpochDay(m.last().tag).plusMonths(1)
        t[m.size] = letzter.withDayOfMonth(letzter.lengthOfMonth()).toEpochDay()
        return t
    }

    // ------------------------------------------------------------ Krisen

    // Ein Einbruch in einer Reihe aus (Tag, Stand): Tag des Hochs, des Tiefs und der Rueckkehr zum alten Stand (null: nie).
    data class Fenster(val hoch: Long, val tief: Long, val erholt: Long?)

    // Einbrueche vom Hoch um mindestens schwelle. Ein Einbruch dauert, bis der alte Stand wieder erreicht ist; ein
    // Zwischenhoch darunter beendet ihn nicht. Das Tief ist der tiefste Stand in dieser Zeit.
    fun einbrueche(reihe: List<Pair<Long, Double>>, schwelle: Double = KRISE): List<Fenster> {
        if (reihe.size < 2) return emptyList()
        val aus = ArrayList<Fenster>()
        var hoch = 0
        var tief = 0
        var offen = false
        for (i in 1 until reihe.size) {
            val v = reihe[i].second
            if (!offen) {
                if (v >= reihe[hoch].second) hoch = i
                else if (1.0 - v / reihe[hoch].second >= schwelle) { offen = true; tief = i }
            } else {
                if (v < reihe[tief].second) tief = i
                if (v >= reihe[hoch].second) {
                    aus += Fenster(reihe[hoch].first, reihe[tief].first, reihe[i].first)
                    offen = false
                    hoch = i
                }
            }
        }
        if (offen) aus += Fenster(reihe[hoch].first, reihe[tief].first, null)
        return aus
    }

    // Groesster Rueckgang einer Reihe innerhalb der Staende a bis b: Verlust vom Hoch bis Tief, danach Monate bis der
    // Stand des Hochs wieder erreicht ist (null: nicht mehr im Zeitraum).
    fun phase(l: DoubleArray, a: Int, b: Int): Phase {
        var hoch = a
        var verlust = 0.0
        var vonHoch = a
        var tief = a
        for (j in a..minOf(b, l.size - 1)) {
            if (l[j] > l[hoch]) hoch = j
            val dd = 1.0 - l[j] / l[hoch]
            if (dd > verlust) { verlust = dd; vonHoch = hoch; tief = j }
        }
        if (verlust <= 0.0) return Phase(0.0, 0)
        val zurueck = (tief + 1 until l.size).firstOrNull { l[it] >= l[vonHoch] }
        return Phase(verlust, zurueck?.let { it - tief })
    }

    // Die Einbrueche des S&P 500 mit dem Ergebnis der drei Reihen im selben Zeitfenster (Monatsenden). taeglich: Tageskurse
    // des S&P 500 zur Bestimmung der Einbrueche; ohne sie dienen die Monatsenden. Einbrueche nach dem letzten Monat
    // der Messung zaehlen nicht.
    fun krisen(m: List<FinderRueckblickMessung.Monat>, taeglich: List<Pair<Long, Double>> = emptyList(), schwelle: Double = KRISE): List<Krise> {
        if (m.size < 2) return emptyList()
        val t = tage(m)
        val spx = staende(m.map { it.spx })
        val top = staende(m.map { it.netto })
        val msci = staende(m.map { it.msci })
        val reihe = taeglich.filter { it.first in t.first()..t.last() }.sortedBy { it.first }
            .takeIf { it.size >= 2 } ?: t.indices.map { t[it] to spx[it] }
        return einbrueche(reihe, schwelle).map { f ->
            val a = t.indices.lastOrNull { t[it] <= f.hoch } ?: 0
            val b = (t.indices.firstOrNull { t[it] >= f.tief } ?: (t.size - 1)).coerceAtLeast(minOf(a + 1, t.size - 1))
            Krise(
                FinderRueckblick.datum(f.hoch), FinderRueckblick.datum(f.tief),
                phase(top, a, b), phase(msci, a, b), phase(spx, a, b),
            )
        }
    }

    // ------------------------------------------------------------ Richtung

    private fun mittelOderNull(x: List<Double>): Double = if (x.isEmpty()) 0.0 else x.sum() / x.size

    // Mittlere Monatsrendite in Monaten mit fallendem und mit steigendem S&P 500 (Monate ohne Aenderung zaehlen nicht).
    fun richtung(m: List<FinderRueckblickMessung.Monat>): Richtung? {
        val ab = m.filter { it.spx < 0 }
        val auf = m.filter { it.spx > 0 }
        if (m.size < MIN_MONATE || ab.isEmpty() || auf.isEmpty()) return null
        fun mittel(f: (FinderRueckblickMessung.Monat) -> Double) = Mittel(mittelOderNull(ab.map(f)), mittelOderNull(auf.map(f)))
        return Richtung(ab.size, auf.size, mittel { it.netto }, mittel { it.msci }, mittel { it.spx })
    }

    // ------------------------------------------------------------ Schwankung

    // Standardabweichung der Stichprobe.
    fun streuungswert(x: List<Double>): Double {
        if (x.size < 2) return 0.0
        val mw = x.average()
        return sqrt(x.sumOf { (it - mw).pow(2) } / (x.size - 1))
    }

    fun kennzahl(r: List<Double>): Kennzahl {
        val l = staende(r)
        var hoch = 1.0
        var rueck = 0.0
        for (v in l) { hoch = maxOf(hoch, v); rueck = maxOf(rueck, 1.0 - v / hoch) }
        // Schlechteste zwoelf aufeinanderfolgende Monate
        val schlecht = if (r.size >= 12) (0..r.size - 12).minOf { l[it + 12] / l[it] - 1.0 } else 0.0
        val rendite = if (r.isEmpty()) 0.0 else l.last().pow(12.0 / r.size) - 1.0
        return Kennzahl(streuungswert(r) * sqrt(12.0), rueck, schlecht, rendite)
    }

    fun schwankung(m: List<FinderRueckblickMessung.Monat>): Schwankung? {
        if (m.size < MIN_MONATE) return null
        return Schwankung(m.size, kennzahl(m.map { it.netto }), kennzahl(m.map { it.msci }), kennzahl(m.map { it.spx }))
    }

    // ------------------------------------------------------------ Streuung

    // Branche bekannt? Werte ohne Eintrag im Katalog tragen leer oder ein Fragezeichen mit dem Kuerzel.
    fun bekannt(branche: String): Boolean = branche.isNotBlank() && !branche.startsWith("?")

    private data class Zaehlung(val anzahl: Int, val anteil: Double, val vorn: String)

    // Branchen einer Auswahl: Zahl der Branchen, Anteil der groessten und ihr Name (bei Gleichstand die zuerst im Alphabet).
    private fun zaehlen(werte: List<FinderRueckblickMessung.Wert>): Zaehlung? {
        val b = werte.map { it.branche }.filter { bekannt(it) }
        if (b.size < MIN_BRANCHE) return null
        val je = b.groupingBy { it }.eachCount()
        val vorn = je.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first()
        return Zaehlung(je.size, vorn.value.toDouble() / b.size, vorn.key)
    }

    private fun haeufigste(namen: List<String>): Pair<String, Double> {
        if (namen.isEmpty()) return "" to 0.0
        val e = namen.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first()
        return e.key to e.value.toDouble() / namen.size
    }

    // Streuung der Top 20 gegen alle bewerteten Werte (S&P 500 laut Mitgliederliste) an den Stichtagen der Monatsreihe,
    // dazu der Austausch je Monat.
    fun streuung(st: List<FinderRueckblickMessung.Stichtag>, gewichte: Map<Bereich, Double>, m: List<FinderRueckblickMessung.Monat>): Streuung? {
        val jeTag = st.associateBy { it.tag }
        val top = ArrayList<Zaehlung>()
        val alle = ArrayList<Zaehlung>()
        var bekanntSumme = 0
        var werteSumme = 0
        for (x in m) {
            val s = jeTag[x.tag] ?: continue
            val auswahl = FinderRueckblickMessung.sortiert(s, gewichte).take(FinderRueckblickMessung.TOP)
            bekanntSumme += auswahl.count { bekannt(it.branche) }
            werteSumme += auswahl.size
            val z = zaehlen(auswahl) ?: continue
            top += z
            zaehlen(s.werte)?.let { alle += it }
        }
        if (top.isEmpty() || alle.isEmpty()) return null
        val vorn = haeufigste(top.map { it.vorn })
        val spxVorn = haeufigste(alle.map { it.vorn })
        return Streuung(
            stichtage = top.size,
            branchen = top.map { it.anzahl }.average(), anteil = top.map { it.anteil }.average(), anteilMax = top.maxOf { it.anteil },
            vorn = vorn.first, vornAnteil = vorn.second,
            spxBranchen = alle.map { it.anzahl }.average(), spxAnteil = alle.map { it.anteil }.average(), spxAnteilMax = alle.maxOf { it.anteil },
            spxVorn = spxVorn.first,
            austausch = m.drop(1).map { it.umschlag }.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
            bekannt = if (werteSumme > 0) bekanntSumme.toDouble() / werteSumme else 0.0,
        )
    }

    // ------------------------------------------------------------ Alles zusammen

    fun berechnen(
        st: List<FinderRueckblickMessung.Stichtag>, gewichte: Map<Bereich, Double>, m: List<FinderRueckblickMessung.Monat>,
        taeglich: List<Pair<Long, Double>> = emptyList(),
    ): Block? {
        if (m.size < MIN_MONATE) return null
        val b = Block(krisen(m, taeglich), richtung(m), schwankung(m), streuung(st, gewichte, m))
        return b.takeUnless { it.leer }
    }

    // ------------------------------------------------------------ Vergleichswerte der Indizes zur Laufzeit

    // Stand eines Index am Ende jedes Monats, wie das monatliche Umschichten ihn verkettet: je Stichtag die Rendite bis zum
    // Stichtag des Folgemonats (FinderRueckblick.rendite), Start 1,0. Null, wenn die Reihe einen Monat nicht abdeckt.
    internal fun staendeAusReihe(stichtage: List<Long>, kurse: List<Candle>): DoubleArray? {
        if (kurse.isEmpty() || stichtage.isEmpty()) return null
        val heute = FinderRueckblick.tag(kurse.last().t)
        val r = stichtage.map { FinderRueckblick.rendite(kurse, it, 1, heute) ?: return null }
        return staende(r)
    }

    // Tage zu den Staenden: die Stichtage, am Ende das Monatsende nach dem letzten (wie tage()).
    internal fun tageAusStichtagen(stichtage: List<Long>): LongArray {
        val t = LongArray(stichtage.size + 1)
        for (i in stichtage.indices) t[i] = stichtage[i]
        val letzter = LocalDate.ofEpochDay(stichtage.last()).plusMonths(1)
        t[stichtage.size] = letzter.withDayOfMonth(letzter.lengthOfMonth()).toEpochDay()
        return t
    }

    // Die Krisen der Datei mit dem Ergebnis der beiden Indizes im selben Zeitfenster (wie krisen()); ohne Stichtage oder bei einer
    // Luecke in einer Reihe bleiben die Werte leer.
    fun mitIndexReihen(b: Block, stichtage: List<Long>, spx: List<Candle>, msci: List<Candle>): Block {
        if (b.krisen.isEmpty() || stichtage.size < 2) return b
        val t = tageAusStichtagen(stichtage)
        val ls = staendeAusReihe(stichtage, spx)
        val lm = staendeAusReihe(stichtage, msci)
        if (ls == null && lm == null) return b
        return b.copy(
            krisen = b.krisen.map { k ->
                val hoch = FinderRueckblick.tag(k.hoch) ?: return@map k
                val tief = FinderRueckblick.tag(k.tief) ?: return@map k
                val a = t.indices.lastOrNull { t[it] <= hoch } ?: 0
                val e = (t.indices.firstOrNull { t[it] >= tief } ?: (t.size - 1)).coerceAtLeast(minOf(a + 1, t.size - 1))
                k.copy(spx = ls?.let { phase(it, a, e) }, msci = lm?.let { phase(it, a, e) })
            },
        )
    }
}
