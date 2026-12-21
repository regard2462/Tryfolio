package app.tryfolio.engine

import kotlin.math.abs

// [0.88] Why is the stock moving, locally: an unusual daily movement (the same jump as in the chart, ChartEreignisse.sprunge:
// more than 2.5 times the usual daily volatility of the last 60 trading days) is assigned to the items that the page
// knows anyway: quarterly results, 8-K, analyst changes, filings of major shareholders and headlines. Jump, day assignment
// and the events themselves come from engine/ChartEreignisse.kt and ui/EreignisSpur.kt; new are the rule for the time window
// and the ranking, plus the headlines. Pure calculation on days since 1970, without network and without java.*.
//
// Time window: a candidate with a known time of day (headline) only counts on the same trading day; an item after the close of trading is
// already placed on the next trading day (caller). A candidate without a time of day (results, 8-K, analysts, major shareholders) counts
// on the same trading day or on the trading day before, because it came before the open or after the close. What came only after the jump
// is never the cause. An analyst change against the direction of the movement does not count.
//
// Ranking: kind (results, acquisition, warning sign, analyst, major shareholder, important headline, other headline), then the
// same trading day before the previous day, then the score of the headline (Wichtig.bewerten), then the more recent day.
object BewegungsGrund {

    enum class Art(val rang: Int) { ZAHLEN(0), UEBERNAHME(1), WARNZEICHEN(2), ANALYST(3), GROSSHALTER(4), MELDUNG_WICHTIG(5), MELDUNG(6) }

    // tag: day on which the item takes effect (days since 1970; weekends and holidays land on the next trading day).
    // richtung: +1 speaks for a rising, -1 for a falling price, 0 without direction. zeitBekannt: tag is already placed on the trading day.
    class Kandidat(
        val art: Art, val tag: Long, val titel: String, val zusatz: String = "", val quelle: String = "", val link: String? = null,
        val richtung: Int = 0, val zeitBekannt: Boolean = false, val punkte: Int = 0,
    )

    // abstand: 0 same trading day, -1 trading day before
    class Grund(val kandidat: Kandidat, val abstand: Int)

    // streuung: usual daily volatility as a share (0.02 = 2 %), tag: day of the jump
    class Erklaerung(val sprung: ChartEreignisse.Sprung, val tag: Long, val streuung: Double, val gruende: List<Grund>)

    const val MAX_GRUENDE = 4

    // Jump on the last candle (the last trading day); otherwise null
    fun lastJump(kerzenTage: LongArray, schluss: DoubleArray): ChartEreignisse.Sprung? {
        val n = minOf(kerzenTage.size, schluss.size)
        if (n < 2) return null
        return ChartEreignisse.detectJumps(kerzenTage, schluss).lastOrNull()?.takeIf { it.index == n - 1 }
    }

    // Candidates from the events of the chart: only kinds that can trigger a movement (not dividend, split, insider)
    fun candidatesFromEvents(ereignisse: List<ChartEreignisse.Ereignis>): List<Kandidat> = ereignisse.mapNotNull { e ->
        val art = when (e.art) {
            ChartEreignisse.Art.ZAHLEN -> Art.ZAHLEN
            ChartEreignisse.Art.UEBERNAHME -> Art.UEBERNAHME
            ChartEreignisse.Art.WARNZEICHEN -> Art.WARNZEICHEN
            ChartEreignisse.Art.ANALYST_HOCH, ChartEreignisse.Art.ANALYST_RUNTER -> Art.ANALYST
            ChartEreignisse.Art.GROSSHALTER -> Art.GROSSHALTER
            else -> return@mapNotNull null
        }
        val richtung = when (e.art) { ChartEreignisse.Art.ANALYST_HOCH -> 1; ChartEreignisse.Art.ANALYST_RUNTER -> -1; else -> 0 }
        Kandidat(art, e.wirksam, e.titel, e.zusatz, e.quelle, e.link, richtung)
    }

    // Headline with score by Wichtig.bewerten: up to 0 points (guides, buy lists) it does not count, from Wichtig.SCHWELLE as important
    fun candidateFromHeadline(titel: String, wirkTag: Long, punkte: Int, schwelle: Int, quelle: String = "", link: String? = null): Kandidat? =
        if (punkte <= 0) null
        else Kandidat(if (punkte >= schwelle) Art.MELDUNG_WICHTIG else Art.MELDUNG, wirkTag, titel, "", quelle, link, 0, true, punkte)

    // Reasons for a jump in ranking order, at most MAX_GRUENDE; same kind with same title only once
    fun moveReasons(sprung: ChartEreignisse.Sprung, kerzenTage: LongArray, kandidaten: List<Kandidat>): List<Grund> {
        val richtung = if (sprung.aenderung >= 0) 1 else -1
        return kandidaten.mapNotNull { k ->
            val h = ChartEreignisse.tradingIndex(k.tag, kerzenTage)
            if (h < 0) return@mapNotNull null
            val abstand = h - sprung.index
            val imFenster = if (k.zeitBekannt) abstand == 0 else abstand == 0 || abstand == -1
            if (!imFenster || (k.richtung != 0 && k.richtung != richtung)) null else Grund(k, abstand)
        }.sortedWith(compareBy({ it.kandidat.art.rang }, { -it.abstand }, { -it.kandidat.punkte }, { -it.kandidat.tag }))
            .distinctBy { it.kandidat.art to it.kandidat.titel }.take(MAX_GRUENDE)
    }

    // Explanation of the last daily movement; null without a jump on the last trading day. Without a matching item gruende stays empty.
    fun explainMessages(kerzenTage: LongArray, schluss: DoubleArray, kandidaten: List<Kandidat>): Erklaerung? {
        val s = lastJump(kerzenTage, schluss) ?: return null
        val streuung = if (s.vielfaches > 0.0) abs(s.aenderung) / s.vielfaches else 0.0
        return Erklaerung(s, kerzenTage[s.index], streuung, moveReasons(s, kerzenTage, kandidaten))
    }
}
