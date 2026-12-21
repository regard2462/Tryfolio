package app.tryfolio.engine

import app.tryfolio.market.AchtK
import java.time.LocalDate

// [0.88 wave 2] Signal clustering: if within the last 30 days several independent sources point in the same direction, a mark
// appears in the card "Fuer und Wider" (pros and cons). Pure calculation without network.
//
// Rules (plain so that they remain traceable):
// - A source (group) counts at most once, however many filings it has. Several insider transactions are one signal.
// - The direction of a source is that of the majority of its filings in the window. Equally many in both directions: the source says nothing.
// - Counted is the day on which a signal was public (filing day), not the day of the transaction.
// - Cluster from three sources in one direction, strong from four. If the other side shows equally many or more sources, there is no mark.
// - The scale counts the same facts with its own weight. The mark is therefore not a point of the scale and does not feed into it.
object SignalHaeufung {
    const val FENSTER_TAGE = 30
    const val MIN_GRUPPEN = 3
    const val STARK_AB = 4

    // Deadline of the 13F filing after quarter end: a case "house against own holdings" is only public then
    const val MELDEFRIST_13F_TAGE = 45L

    // RUECKKAUF: buybacks of the last statement (state). KAPITAL: new shares (shelf, 424B5, private placement). WARNZEICHEN counts
    // serious 8-K warning signs and late reports (NT 10-K, NT 10-Q).
    enum class Gruppe { INSIDER, WARNZEICHEN, ANALYSTEN, GROSSHALTER, LEERVERKAUF, HAUS_GEGENLAUF, RUECKKAUF, KAPITAL }

    // tag: day on which the signal was public (days since 1970); richtung: +1 for, -1 against; anzahl: filings
    data class Signal(val gruppe: Gruppe, val richtung: Int, val tag: Long, val anzahl: Int = 1)

    // A source in the result: direction, number of filings in this direction, latest day. aktuell: state instead of event (short sales, ratings)
    data class Teil(val gruppe: Gruppe, val richtung: Int, val anzahl: Int, val juengster: Long, val aktuell: Boolean)

    enum class Stufe { HAEUFUNG, STARK }

    // teile: sources in the direction of the cluster (latest first); gegen: sources of the other side
    class Ergebnis(val richtung: Int, val stufe: Stufe, val teile: List<Teil>, val gegen: List<Teil>) {
        val quellen: Int get() = teile.size
    }

    // Sources with a state instead of an event always carry today's day
    private val STAND = setOf(Gruppe.ANALYSTEN, Gruppe.LEERVERKAUF, Gruppe.RUECKKAUF)

    // Per source the majority direction in the window (today and the 29 days before)
    fun partsOf(signale: List<Signal>, heute: Long, tage: Int = FENSTER_TAGE): List<Teil> {
        val ab = heute - tage + 1
        return signale.filter { it.tag in ab..heute && it.richtung != 0 && it.anzahl > 0 }.groupBy { it.gruppe }.mapNotNull { (g, l) ->
            val netto = l.sumOf { it.richtung.coerceIn(-1, 1) * it.anzahl }
            if (netto == 0) return@mapNotNull null
            val r = if (netto > 0) 1 else -1
            val mit = l.filter { it.richtung.coerceIn(-1, 1) == r }
            Teil(g, r, mit.sumOf { it.anzahl }, mit.maxOf { it.tag }, g in STAND)
        }.sortedWith(compareByDescending<Teil> { it.juengster }.thenBy { it.gruppe.ordinal })
    }

    fun calculateIt(signale: List<Signal>, heute: Long, tage: Int = FENSTER_TAGE): Ergebnis? {
        val alle = partsOf(signale, heute, tage)
        val dafuer = alle.filter { it.richtung > 0 }
        val dagegen = alle.filter { it.richtung < 0 }
        val r = when {
            dafuer.size >= MIN_GRUPPEN && dafuer.size > dagegen.size -> 1
            dagegen.size >= MIN_GRUPPEN && dagegen.size > dafuer.size -> -1
            else -> return null
        }
        val eigene = if (r > 0) dafuer else dagegen
        return Ergebnis(r, if (eigene.size >= STARK_AB) Stufe.STARK else Stufe.HAEUFUNG, eigene, if (r > 0) dagegen else dafuer)
    }

    // Day from which a case "house against own holdings" was public: not before the classification and not before the filing deadline
    // of the quarter has passed (quarter end plus 45 days). Without a readable reference date the day of the classification counts.
    fun counterMoveDay(zeitMs: Long, stichtag: String): Long {
        val einstufung = Math.floorDiv(zeitMs, 86_400_000L)
        val ende = runCatching { LocalDate.parse(stichtag).toEpochDay() }.getOrNull() ?: return einstufung
        return maxOf(einstufung, ende + MELDEFRIST_13F_TAGE)
    }

    // Short sales: level as Bewertungsblick.leerStufe (0 to 3), trend as Bewertungsblick.leerTrend. If they fall with at least
    // some bets, that counts in favor. Otherwise many bets (from level 2) count against. State, hence today's day.
    fun shortInterestSignal(stufe: Int, fallend: Boolean, heute: Long): Signal? = when {
        stufe >= 1 && fallend -> Signal(Gruppe.LEERVERKAUF, 1, heute)
        stufe >= 2 -> Signal(Gruppe.LEERVERKAUF, -1, heute)
        else -> null
    }

    // Buybacks of the last twelve months at least as large as this share of market cap (0,01 = 1 %): in favor. State, hence today.
    const val RUECKKAUF_MIN = 0.01

    fun buybackSignal(rendite: Double, heute: Long): Signal? =
        if (rendite.isFinite() && rendite >= RUECKKAUF_MIN) Signal(Gruppe.RUECKKAUF, 1, heute) else null

    private val KAPITAL = setOf(AchtK.Art.SHELF, AchtK.Art.AKTIENANGEBOT, AchtK.Art.PRIVATPLATZIERUNG)

    // 8-K and related filings of a company: serious warning signs and late reports against (source WARNZEICHEN), new shares against
    // (source KAPITAL). Day of the filing; filings without a readable day are missing. Exchange changes and all-clear do not count (AchtK.zaehlt).
    fun eightKSignals(w: List<AchtK.Warnzeichen>): List<Signal> = w.filter { AchtK.countsMetric(it) }.mapNotNull { z ->
        val t = runCatching { LocalDate.parse(z.tag.take(10)).toEpochDay() }.getOrNull() ?: return@mapNotNull null
        when {
            z.art in KAPITAL -> Signal(Gruppe.KAPITAL, -1, t)
            AchtK.isSevere(z) || z.art == AchtK.Art.VERSPAETET -> Signal(Gruppe.WARNZEICHEN, -1, t)
            else -> null
        }
    }

    // Analyst changes of the last 30 days (Signale.Stufen): more upgrades than downgrades in favor, the reverse against, equally many nothing
    fun ratingChangeSignal(hoch: Int, ab: Int, heute: Long): Signal? = when {
        hoch > ab -> Signal(Gruppe.ANALYSTEN, 1, heute, hoch - ab)
        ab > hoch -> Signal(Gruppe.ANALYSTEN, -1, heute, ab - hoch)
        else -> null
    }
}
