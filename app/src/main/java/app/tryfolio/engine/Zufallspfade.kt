package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.max
import kotlin.math.min

// Random paths (0.78): new price histories from the real trading days of a period. Each day is a building block of
// open, high, low and close relative to the previous day's close; the whole day is always drawn, so that
// rules on open, high and low still compute. The candles before the period stay real (the indicators
// settle in on them), the timestamps stay the real ones. Everything reproducible with a fixed seed.
object Zufallspfade {

    // EINFACH: each day drawn individually with replacement. BLOCK: stationary block bootstrap, the block length is
    // geometrically distributed. UMKEHR: the days stay in their order, rising and falling are swapped section by section.
    enum class Verfahren { EINFACH, BLOCK, UMKEHR }

    // Mean block lengths of the block bootstrap in trading days; the paths are spread evenly across them.
    val BLOCKLAENGEN = listOf(10, 20, 60, 120)

    // Mean length of a section of the same direction in the trend reversal: each day the direction changes with
    // probability 1 divided by this value, the first section starts flipped or real with equal chance.
    const val UMKEHR_BLOCK = 60

    // From this quota of paths on, a lead over buy and hold counts as held.
    const val HAELT_AB = 0.5

    private const val MIN_TAGE = 250

    // Days start to bis (exclusive) relative to the previous day's close. A missing open, high or low
    // is replaced by the close; high and low always enclose open and close.
    class Bausteine(val kerzen: List<Candle>, val start: Int, val bis: Int) {
        val tage = bis - start
        val schluss = DoubleArray(tage)
        val eroeffnung = DoubleArray(tage)
        val hoch = DoubleArray(tage)
        val tief = DoubleArray(tage)

        init {
            for (i in start until bis) {
                val k = kerzen[i]
                val vor = kerzen[i - 1].close
                val c = k.close / vor
                val o = (k.open.takeIf { it.isFinite() && it > 0 } ?: k.close) / vor
                val h = (k.high.takeIf { it.isFinite() && it > 0 } ?: k.close) / vor
                val l = (k.low.takeIf { it.isFinite() && it > 0 } ?: k.close) / vor
                schluss[i - start] = c
                eroeffnung[i - start] = o
                hoch[i - start] = max(h, max(o, c))
                tief[i - start] = min(l, min(o, c))
            }
        }
    }

    // Drawn days of a path: quelle[j] is the building block for day j, gedreht[j] whether it is mirrored. For Taktik
    // the same draw applies to all series (traded security, signal security, alternative security), the relationship is preserved.
    class Zug(val quelle: IntArray, val gedreht: BooleanArray)

    // Random draw for m days. Consumption of the random stream as before: first (for UMKEHR) the start direction, then per day.
    fun drawPathStep(m: Int, verfahren: Verfahren, rng: PortfolioTools.Rng, block: Int = UMKEHR_BLOCK): Zug {
        val wechsel = 1.0 / max(block, 1)
        val quelle = IntArray(m)
        val gedreht = BooleanArray(m)
        var q = 0
        var g = verfahren == Verfahren.UMKEHR && rng.nextDouble() < 0.5
        for (j in 0 until m) {
            when (verfahren) {
                Verfahren.EINFACH -> q = drawPathStep(rng, m)
                Verfahren.BLOCK -> q = if (j == 0 || rng.nextDouble() < wechsel) drawPathStep(rng, m) else (q + 1) % m
                Verfahren.UMKEHR -> {
                    q = j
                    if (j > 0 && rng.nextDouble() < wechsel) g = !g
                }
            }
            quelle[j] = q
            gedreht[j] = g
        }
        return Zug(quelle, gedreht)
    }

    // Path from a draw: real candles up to start, reassembled after that. In the reversal a day is mirrored in the
    // logarithm: factor f becomes 1 / f, high and low swap.
    fun pathFor(b: Bausteine, z: Zug): List<Candle> {
        val aus = ArrayList<Candle>(b.bis)
        for (i in 0 until b.start) aus.add(b.kerzen[i])
        var vor = b.kerzen[b.start - 1].close
        for (j in 0 until b.tage) {
            val quelle = z.quelle[j]
            val c: Double
            val o: Double
            val h: Double
            val l: Double
            if (z.gedreht[j]) {
                c = 1.0 / b.schluss[quelle]
                o = 1.0 / b.eroeffnung[quelle]
                h = 1.0 / b.tief[quelle]
                l = 1.0 / b.hoch[quelle]
            } else {
                c = b.schluss[quelle]
                o = b.eroeffnung[quelle]
                h = b.hoch[quelle]
                l = b.tief[quelle]
            }
            val echt = b.kerzen[b.start + j]
            aus.add(Candle(echt.t, vor * o, vor * h, vor * l, vor * c, echt.volume))
            vor *= c
        }
        return aus
    }

    // A path: real candles up to start, reassembled after that. block: mean block length (BLOCK) or mean
    // length of a section of the same direction (UMKEHR); without meaning for EINFACH.
    fun pathFor(b: Bausteine, verfahren: Verfahren, rng: PortfolioTools.Rng, block: Int = UMKEHR_BLOCK): List<Candle> =
        pathFor(b, drawPathStep(b.tage, verfahren, rng, block))

    private fun drawPathStep(rng: PortfolioTools.Rng, m: Int): Int = (rng.nextDouble() * m).toInt().coerceIn(0, m - 1)

    // Result of a method. rendite and rueckgang: return per year and largest drawdown of the rule per path,
    // ascending. mindestens: share of paths with at least the real return. hoechstens: share with at most
    // the real drawdown. beides: both on the same path. lageRendite: share of paths below the real return,
    // lageRueckgang: share with a larger drawdown than real. schlaegtRendite and schlaegtRueckgang: share of the
    // paths on which the rule had more return or a smaller drawdown than buy and hold on the
    // same path.
    class Auswertung(
        val verfahren: Verfahren,
        val pfade: Int,
        val rendite: DoubleArray,
        val rueckgang: DoubleArray,
        val mindestens: Double,
        val hoechstens: Double,
        val beides: Double,
        val lageRendite: Double,
        val lageRueckgang: Double,
        val schlaegtRendite: Double,
        val schlaegtRueckgang: Double,
    )

    // Real history (rule and buy and hold in the same period) and the three methods.
    class Ergebnis(
        val regelRendite: Double,
        val regelRueckgang: Double,
        val haltenRendite: Double,
        val haltenRueckgang: Double,
        val verfahren: List<Auswertung>,
    )

    // Paths per method by length of the period: about 600,000 trading days per method, at least 200, at most
    // 1,000 paths. On a computer this takes under a second, a phone stays at a few seconds.
    fun pathCount(tage: Int): Int = (600_000 / max(tage, 1)).coerceIn(200, 1000)

    // Rule and buy and hold on pfade paths per method, with the same costs and the same exit as in
    // the real history. Null with fewer than 250 days or without a return per year. abbruch is called per path.
    fun calculateIt(
        kerzen: List<Candle>, ab: Int, kosten: StrategieLabor.Kosten, regel: StrategieLabor.Regel,
        ausstieg: StrategieLabor.Ausstieg = StrategieLabor.REGELAUSSTIEG,
        pfade: Int = pathCount(kerzen.size - max(ab, 1)), seed: Long = 7L, abbruch: () -> Unit = {},
        taktik: Taktik.Reihen? = null,
    ): Ergebnis? {
        val n = kerzen.size
        val start = max(ab, 1)
        if (n - start < MIN_TAGE || pfade < 1) return null
        val halten = StrategieLabor.Regel(StrategieLabor.Art.HALTEN)
        // With Taktik, signal and alternative security compute along on the same trading days; the paths draw all series together
        val d = taktik?.daten(n) ?: StrategieLabor.Daten(kerzen)
        val echt = StrategieLabor.simulate(d, StrategieLabor.targetOf(d, regel), start, n, kosten, leicht = true, ausstieg = ausstieg) ?: return null
        val echtHalten = StrategieLabor.simulate(d, StrategieLabor.targetOf(d, halten), start, n, kosten, leicht = true) ?: return null
        val echtRendite = echt.renditeJahr ?: return null
        val haltenRendite = echtHalten.renditeJahr ?: return null
        val b = Bausteine(kerzen, start, n)
        val bSignal = taktik?.signal?.let { Bausteine(it.subList(0, n), start, n) }
        val bAusweich = taktik?.ausweich?.let { Bausteine(it.subList(0, n), start, n) }
        val immer = BooleanArray(n) { true }
        val liste = Verfahren.entries.map { v ->
            // Separate random stream per method: the result of one method does not depend on the others
            val rng = PortfolioTools.Rng(seed * 1_000_003L + v.ordinal + 1)
            val renditen = DoubleArray(pfade)
            val rueckgaenge = DoubleArray(pfade)
            var anzahl = 0
            var mindestens = 0
            var hoechstens = 0
            var beides = 0
            var schlaegtRendite = 0
            var schlaegtRueckgang = 0
            for (p in 0 until pfade) {
                abbruch()
                val block = if (v == Verfahren.BLOCK) BLOCKLAENGEN[p % BLOCKLAENGEN.size] else UMKEHR_BLOCK
                val pd = if (bSignal == null && bAusweich == null) {
                    StrategieLabor.Daten(pathFor(b, v, rng, block))
                } else {
                    val z = drawPathStep(b.tage, v, rng, block)
                    StrategieLabor.Daten(pathFor(b, z), signal = bSignal?.let { StrategieLabor.Daten(pathFor(it, z)) }, ausweich = bAusweich?.let { StrategieLabor.Daten(pathFor(it, z)) })
                }
                val r = StrategieLabor.simulate(pd, StrategieLabor.targetOf(pd, regel), start, n, kosten, leicht = true, ausstieg = ausstieg) ?: continue
                val h = StrategieLabor.simulate(pd, immer, start, n, kosten, leicht = true) ?: continue
                val rj = r.renditeJahr ?: continue
                val hj = h.renditeJahr ?: continue
                renditen[anzahl] = rj
                rueckgaenge[anzahl] = r.maxRueckgang
                anzahl++
                val gut = rj >= echtRendite - 1e-12
                val klein = r.maxRueckgang <= echt.maxRueckgang + 1e-12
                if (gut) mindestens++
                if (klein) hoechstens++
                if (gut && klein) beides++
                if (rj > hj) schlaegtRendite++
                if (r.maxRueckgang < h.maxRueckgang) schlaegtRueckgang++
            }
            if (anzahl == 0) return null
            val z = anzahl.toDouble()
            Auswertung(
                v, anzahl,
                renditen.copyOf(anzahl).also { it.sort() }, rueckgaenge.copyOf(anzahl).also { it.sort() },
                mindestens / z, hoechstens / z, beides / z,
                1.0 - mindestens / z, 1.0 - hoechstens / z,
                schlaegtRendite / z, schlaegtRueckgang / z,
            )
        }
        return Ergebnis(echtRendite, echt.maxRueckgang, haltenRendite, echtHalten.maxRueckgang, liste)
    }

    // Key statement on a figure: whether the rule was ahead of buy and hold in the real history, and in which
    // methods it was ahead on at least half of the paths (haelt) or not (faellt).
    class Kern(val echtVorn: Boolean, val haelt: List<Verfahren>, val faellt: List<Verfahren>)

    fun coreReturn(e: Ergebnis): Kern =
        Kern(e.regelRendite > e.haltenRendite, e.verfahren.filter { it.schlaegtRendite >= HAELT_AB }.map { it.verfahren }, e.verfahren.filter { it.schlaegtRendite < HAELT_AB }.map { it.verfahren })

    fun coreDrawdown(e: Ergebnis): Kern =
        Kern(e.regelRueckgang < e.haltenRueckgang, e.verfahren.filter { it.schlaegtRueckgang >= HAELT_AB }.map { it.verfahren }, e.verfahren.filter { it.schlaegtRueckgang < HAELT_AB }.map { it.verfahren })

    // Value at position q (0 to 1) of an ascending series, linear between the neighbors.
    fun quantileOfSorted(sortiert: DoubleArray, q: Double): Double {
        if (sortiert.isEmpty()) return Double.NaN
        val x = q.coerceIn(0.0, 1.0) * (sortiert.size - 1)
        val i = x.toInt().coerceAtMost(sortiert.size - 1)
        val j = min(i + 1, sortiert.size - 1)
        return sortiert[i] + (sortiert[j] - sortiert[i]) * (x - i)
    }
}
