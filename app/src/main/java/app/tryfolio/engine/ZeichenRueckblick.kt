package app.tryfolio.engine

import app.tryfolio.engine.Fruehwarnung.Ampel
import app.tryfolio.engine.WarnRueckblick.Quellen
import app.tryfolio.engine.WarnRueckblick.Reihe
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

// Review for bottom signs and bubble detector (0.78): how did the signs look at the big lows of the S&P 500, how
// the detector's measures at the highs before its crashes? Computed with the series and the
// publication delay of the warning sign review (WarnRueckblick.Reihe). The file
// assets/indikatoren/zeichen_rueckblick.json carries only the values of that time; the app computes the assessment (met, near,
// struck) on reading with the thresholds from engine/Boden.kt and engine/Blasen.kt.
// The file is built with :desktop:zeichenRueckblick. All days are days since 1970.
object ZeichenRueckblick {

    const val DATEI = "indikatoren/zeichen_rueckblick.json"

    // Major bottom: low after a decline of 20 % or more from the high, from which the index rose by at least 50 % without
    // falling lower first. The second condition separates interim lows (November 1929) from the low of the bear market.
    const val RUECKGANG_AB = 20.0
    const val ERHOLUNG_AB = 50.0

    // Detector measures: high in this window before the peak (days)
    const val FENSTER = 365

    // Phases of a bottom sign: breaks of up to RUHE days count in; a bottom belongs to the phase if it is at most
    // NAEHE days before its start or after its end.
    const val RUHE = 183
    const val NAEHE = 183

    // Additional input series besides those of the warning sign review: long interest rate series (monthly values) for the years
    // before the daily values, S&P 500 by market value and equal-weighted, IPOs
    const val R_ZINS_LANG = "zinslang"
    const val R_SPY = "spy"
    const val R_RSP = "rsp"
    const val R_IPO = "ipo"
    const val VERZUG_ZINS_LANG = 30

    // Shiller P/E: if the month of the day is still missing in the source, the month before applies (days since its start of month)
    const val CAPE_ALTER = 62

    // ID of the count „viele Bodenzeichen“ (Boden.Stufe.VIELE) alongside the individual signs
    const val VIELE = "viele"

    // Detector measures with a historical series, in display order
    val BLASEN_MIT_REIHE = (Blasen.DAFUER + Blasen.DAGEGEN).filter {
        it in setOf(Blasen.CAPE, Blasen.KGV, Blasen.BUFFETT, Blasen.MARGIN, Blasen.TREND, Blasen.PRAEMIE, Blasen.BREITE, Blasen.IPO)
    }
    val BLASEN_OHNE_REIHE = (Blasen.DAFUER + Blasen.DAGEGEN) - BLASEN_MIT_REIHE.toSet()

    // Thresholds of the bottom signs in fixed order; the file carries them along so that the phase count applies only
    // as long as it matches engine/Boden.kt.
    fun bottomThresholds(): List<Double> = listOf(
        Boden.KGV_ERFUELLT, Boden.KGV_NAHE, Boden.PRAEMIE_ERFUELLT, Boden.PRAEMIE_NAHE, Boden.JAHR_ERFUELLT,
        Boden.ZWEI_JAHRE_ERFUELLT, Boden.RUECKGANG_NAHE, Boden.VIX_ERFUELLT, Boden.VIX_NAHE,
    )

    // ------------------------------------------------------------ File

    // Value of a sign at that time. zusatz: for the price decline the change over two years, for the detector's
    // measures the strongest value in the year before the high.
    @Serializable
    data class Wert(val id: String, val wert: Double, val zusatz: Double? = null)

    // A major bottom: day of the preceding high and of the low, decline in percent, change twelve months after the
    // low in percent (null: less than a year ago), values of the signs at the low (without data the sign is missing).
    @Serializable
    data class Tief(val hoch: Int, val tief: Int, val rueckgang: Double, val danach: Double? = null, val werte: List<Wert> = emptyList())

    // A high before a crash of 20 % or more: day of the high and of the low after it, decline in percent, values of the
    // measures at the high.
    @Serializable
    data class Hoch(val hoch: Int, val tief: Int, val rueckgang: Double, val werte: List<Wert> = emptyList())

    // How often a bottom sign was met: ab (first day with data), phases in total, with a major bottom
    // nearby, without (false alarms) and still open; boeden: major bottoms with data, erfuellt: at how many of them the sign
    // was met at the low; zeit: share of days with the sign met.
    @Serializable
    data class Alarm(
        val id: String, val ab: Int, val phasen: Int = 0, val mitBoden: Int = 0, val fehlalarme: Int = 0, val offen: Int = 0,
        val boeden: Int = 0, val erfuellt: Int = 0, val zeit: Double = 0.0,
    )

    @Serializable
    data class Datei(
        val stand: String, val von: Int, val bis: Int, val schwellen: List<Double> = emptyList(),
        val boeden: List<Tief>, val alarme: List<Alarm> = emptyList(), val blasen: List<Hoch>, val version: Int = 1,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { it.boeden.isNotEmpty() && it.blasen.isNotEmpty() }

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    val datei: Datei? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }

    // ------------------------------------------------------------ Assessment with the app's thresholds

    // State of a bottom sign from its value at that time, with the rules from engine/Boden.kt
    fun situationOf(w: Wert): Boden.Lage? = when (w.id) {
        Boden.KGV -> Boden.priceEarningsOrNull(w.wert)?.lage
        Boden.PRAEMIE -> Boden.premiumOf(w.wert)?.lage
        Boden.RUECKGANG -> Boden.declineOf(w.wert, w.zusatz)?.lage
        Boden.SCHWANKUNG -> Boden.fluctuationOf(w.wert)?.lage
        else -> null
    }

    // Met signs and signs with data at a bottom
    fun tallyOf(t: Tief): Pair<Int, Int> {
        val l = t.werte.mapNotNull { situationOf(it) }
        return l.count { it == Boden.Lage.ERFUELLT } to l.size
    }

    // Traffic light of a detector measure: the stronger state from the value at the high and the strongest value in the year before
    fun trafficLightOf(w: Wert): Ampel {
        val a = Blasen.trafficLightOf(w.id, w.wert)
        val b = w.zusatz?.let { Blasen.trafficLightOf(w.id, it) } ?: a
        return if (b.ordinal > a.ordinal) b else a
    }

    // Did the traffic light come only from the year before the high (at the high itself the measure was weaker)?
    fun warnsOnlyBefore(w: Wert): Boolean = w.zusatz != null && Blasen.trafficLightOf(w.id, w.zusatz).ordinal > Blasen.trafficLightOf(w.id, w.wert).ordinal

    // Struck (red) measures and measures with data at a high
    fun tallyOf(h: Hoch): Pair<Int, Int> {
        val l = h.werte.filter { it.id in BLASEN_MIT_REIHE }
        return l.count { trafficLightOf(it) == Ampel.ROT } to l.size
    }

    // Measures with a series for which no data were yet available at this high
    fun seriesWithoutData(h: Hoch): List<String> = BLASEN_MIT_REIHE.filter { k -> h.werte.none { it.id == k } }

    // Bottom signs without data at this bottom
    fun seriesWithoutData(t: Tief): List<String> = Boden.ALLE.filter { k -> t.werte.none { it.id == k } }

    // The phase count applies only if the file was computed with today's thresholds
    fun alarme(d: Datei): List<Alarm> = if (d.schwellen == bottomThresholds()) d.alarme.filter { it.phasen > 0 || it.boeden > 0 } else emptyList()

    fun yearAndMonth(tag: Int): Pair<Int, Int> = LocalDate.ofEpochDay(tag.toLong()).let { it.year to it.monthValue }

    // ------------------------------------------------------------ Bottoms and highs from the daily series

    // A downswing from high to low as positions in the series
    class Schwung(val hoch: Int, val tief: Int)

    // boeden: confirmed major bottoms, oldest first. offenAb: position of the high of an ongoing decline of 20 % or more
    // whose low is not yet confirmed (otherwise null).
    class Wenden(val boeden: List<Schwung>, val offenAb: Int?)

    fun findTurnpoints(kurs: DoubleArray, ab: Double = RUECKGANG_AB, auf: Double = ERHOLUNG_AB): Wenden {
        val aus = ArrayList<Schwung>()
        if (kurs.isEmpty()) return Wenden(aus, null)
        var hoch = 0
        var tief = 0
        var faellt = false
        for (i in 1 until kurs.size) {
            if (!faellt) {
                if (kurs[i] >= kurs[hoch]) hoch = i
                else if (kurs[i] <= kurs[hoch] * (1 - ab / 100)) { faellt = true; tief = i }
            } else {
                if (kurs[i] < kurs[tief]) tief = i
                else if (kurs[i] >= kurs[tief] * (1 + auf / 100)) { aus += Schwung(hoch, tief); faellt = false; hoch = i }
            }
        }
        return Wenden(aus, if (faellt) hoch else null)
    }

    // Change in percent from the day at position i to the last trading day at most `tage` days later; null if the
    // series does not reach that far.
    fun returnAfter(tage: LongArray, kurs: DoubleArray, i: Int, spanne: Int = 365): Double? {
        val ziel = tage[i] + spanne
        if (tage.last() < ziel) return null
        val j = WarnRueckblick.lowerBound(tage, ziel + 1) - 1
        return if (j <= i || kurs[i] <= 0) null else (kurs[j] / kurs[i] - 1) * 100
    }

    // ------------------------------------------------------------ Values of the signs on a day

    // Yield of ten-year US bonds: daily value, before that the monthly value of the long series
    private fun rateAt(q: Quellen, t: Long): Double? =
        WarnRueckblick.latestValueAt(q.reihen[WarnRueckblick.R_ZINS10], t) ?: WarnRueckblick.latestValueAt(q.reihen[R_ZINS_LANG], t)

    private fun premiumOf(q: Quellen, t: Long): Double? = Blasen.premiumOf(WarnRueckblick.validPe(q, t), rateAt(q, t))?.wert

    // Shiller P/E in the month of day t: the monthly value of the source, unchanged. This is the figure the bubble detector
    // shows and the warning sign review computes with. The value carries the first day of its month; here it applies to
    // the whole month, even though it was published only afterwards.
    fun cape(q: Quellen, t: Long): Double? {
        val r = q.reihen[WarnRueckblick.R_CAPE] ?: return null
        val n = WarnRueckblick.lowerBound(r.tage, t + 1)
        return if (n == 0 || t - r.tage[n - 1] > CAPE_ALTER) null else r.werte[n - 1]
    }

    // Change of a daily series over `spanne` days up to day t, with the rule of the bottom signs (Boden.veraenderung)
    private fun changeBetween(r: Reihe?, t: Long, spanne: Int): Double? {
        val x = r ?: return null
        val n = x.currentOne(t) ?: return null
        val von = WarnRueckblick.lowerBound(x.tage, x.tage[n - 1] - spanne - 12)
        return Boden.changeBetween(x.pairsOf(n, n - von), spanne)
    }

    // The bottom signs on day t in display order; whatever has no data is missing.
    fun bottomSignsAt(q: Quellen, t: Long): List<Boden.Zeichen> {
        val sp = q.reihen[WarnRueckblick.R_SP]
        return listOfNotNull(
            Boden.priceEarningsOrNull(WarnRueckblick.validPe(q, t)), Boden.premiumOf(premiumOf(q, t)),
            Boden.declineOf(changeBetween(sp, t, 365), changeBetween(sp, t, 730)),
            Boden.fluctuationOf(WarnRueckblick.latestValueAt(q.reihen[WarnRueckblick.R_VIX], t)),
        )
    }

    // The detector's measures on day t, as far as series exist: ID to value
    fun bubbleValuesAt(q: Quellen, t: Long): Map<String, Double> {
        val aus = LinkedHashMap<String, Double>()
        fun setValueOf(k: String, v: Double?) { if (v != null && v.isFinite()) aus[k] = v }
        setValueOf(Blasen.CAPE, cape(q, t))
        setValueOf(Blasen.KGV, Blasen.priceEarningsOrNull(WarnRueckblick.validPe(q, t))?.wert)
        setValueOf(Blasen.BUFFETT, WarnRueckblick.buffettValues(q, t)?.let { (w, b) -> Blasen.buffett(w, b)?.wert })
        setValueOf(Blasen.MARGIN, WarnRueckblick.marginDebtGrowth(q, t))
        setValueOf(Blasen.TREND, WarnRueckblick.simpleStatement(q, WarnRueckblick.R_SP, t)?.let { (r, n) -> WarnRueckblick.distanceTo200Day(r, n) })
        setValueOf(Blasen.PRAEMIE, premiumOf(q, t))
        setValueOf(Blasen.BREITE, Blasen.breadthOf(changeBetween(q.reihen[R_SPY], t, 365), changeBetween(q.reihen[R_RSP], t, 365))?.wert)
        setValueOf(Blasen.IPO, changeBetween(q.reihen[R_IPO], t, 365))
        return aus
    }

    // The stronger of two values of a measure (further towards red)
    private fun strongerReading(k: String, a: Double, b: Double): Double =
        if (Blasen.SCHWELLEN[k]?.richtung == Blasen.Richtung.FAELLT) minOf(a, b) else maxOf(a, b)

    private fun roundValue(v: Double, stellen: Int = 2): Double = WarnRueckblick.roundValue(v, stellen)

    // ------------------------------------------------------------ Overall computation

    // tage, kurs: daily series of the S&P 500; q: series of the warning sign review and the additional ones from above
    fun calculateIt(tage: LongArray, kurs: DoubleArray, q: Quellen, stand: String): Datei {
        val w = findTurnpoints(kurs)
        val boeden = w.boeden.map { s ->
            val z = bottomSignsAt(q, tage[s.tief])
            Tief(
                tage[s.hoch].toInt(), tage[s.tief].toInt(), roundValue((1 - kurs[s.tief] / kurs[s.hoch]) * 100, 1),
                returnAfter(tage, kurs, s.tief)?.let { roundValue(it, 1) },
                z.map { Wert(it.schluessel, roundValue(it.wert), it.zusatz?.let { x -> roundValue(x) }) },
            )
        }
        val blasen = WarnRueckblick.eventList(tage, kurs).filter { it.tiefe >= WarnRueckblick.EINBRUCH }.map { e ->
            val amHoch = bubbleValuesAt(q, e.hoch.toLong())
            val spitze = HashMap<String, Double>()
            val von = WarnRueckblick.lowerBound(tage, e.hoch.toLong() - FENSTER)
            val bis = WarnRueckblick.lowerBound(tage, e.hoch.toLong())
            for (i in von..bis) for ((k, v) in bubbleValuesAt(q, tage[i])) spitze[k] = spitze[k]?.let { strongerReading(k, it, v) } ?: v
            Hoch(
                e.hoch, e.tief, roundValue(e.tiefe, 1),
                BLASEN_MIT_REIHE.mapNotNull { k ->
                    val v = amHoch[k] ?: return@mapNotNull null
                    val s = spitze[k]?.takeIf { roundValue(it) != roundValue(v) }
                    Wert(k, roundValue(v), s?.let { roundValue(it) })
                },
            )
        }
        return Datei(
            stand, tage.first().toInt(), tage.last().toInt(), bottomThresholds(), boeden,
            alarme(tage, q, w.boeden.map { tage[it.tief] }, w.offenAb?.let { tage[it] }), blasen,
        )
    }

    // Phases from days with the sign met: pairs of start, end; breaks of up to RUHE days count in
    fun phasesOf(tage: LongArray, erfuellt: BooleanArray): List<LongArray> = WarnRueckblick.phasesOf(tage, erfuellt, RUHE)

    // Count of a sign. zustand per trading day: 0 no data, 1 not met, 2 met. tiefs: days of the major
    // bottoms; offenAb: start of an ongoing decline without a confirmed low. A phase without a bottom nearby is a
    // false alarm; if it extends into the ongoing decline or to shortly before the end of the series, it stays open.
    fun alarmFor(id: String, tage: LongArray, zustand: IntArray, tiefs: List<Long>, offenAb: Long?): Alarm? {
        val i0 = zustand.indexOfFirst { it != 0 }
        if (i0 < 0) return null
        val ph = phasesOf(tage, BooleanArray(tage.size) { zustand[it] == 2 })
        val letzter = tage.last()
        var mit = 0
        var fehl = 0
        var offen = 0
        for (p in ph) {
            when {
                tiefs.any { it >= p[0] - NAEHE && it <= p[1] + NAEHE } -> mit++
                p[1] + NAEHE > letzter || (offenAb != null && p[1] >= offenAb) -> offen++
                else -> fehl++
            }
        }
        val mitDaten = tiefs.filter { t -> zustand[WarnRueckblick.lowerBound(tage, t)] != 0 }
        val tageMit = (i0 until tage.size).count { zustand[it] != 0 }
        return Alarm(
            id, tage[i0].toInt(), ph.size, mit, fehl, offen, mitDaten.size,
            mitDaten.count { t -> zustand[WarnRueckblick.lowerBound(tage, t)] == 2 },
            if (tageMit > 0) roundValue(zustand.count { it == 2 }.toDouble() / tageMit, 3) else 0.0,
        )
    }

    private fun alarme(tage: LongArray, q: Quellen, tiefs: List<Long>, offenAb: Long?): List<Alarm> {
        val zustand = (Boden.ALLE + VIELE).associateWith { IntArray(tage.size) }
        for (i in tage.indices) {
            val z = bottomSignsAt(q, tage[i])
            for (k in Boden.ALLE) zustand.getValue(k)[i] = z.firstOrNull { it.schluessel == k }?.let { if (it.lage == Boden.Lage.ERFUELLT) 2 else 1 } ?: 0
            zustand.getValue(VIELE)[i] = Boden.overallOf(z)?.let { if (it == Boden.Stufe.VIELE) 2 else 1 } ?: 0
        }
        return (Boden.ALLE + VIELE).mapNotNull { alarmFor(it, tage, zustand.getValue(it), tiefs, offenAb) }
    }
}
