package app.tryfolio.engine

import app.tryfolio.engine.Fruehindikatoren.Lage as Bestand
import app.tryfolio.engine.Fruehwarnung.Ampel

// Tendency per entry in the outlook (5.93): whether a signal points more to rising (bullish) or falling prices (bearish)
// and for which market. Rough rules of thumb from the explanations of the entries, not a recommendation.
object Tendenz {
    enum class Richtung { BULLISH, NEUTRAL, BEARISH }
    data class Lage(val richtung: Richtung, val ziel: String)

    // Markets for which a direction applies (texts in S.tdText)
    const val AKTIEN = "aktien"
    const val AKTIEN_EU = "aktien_eu"
    const val ANLEIHEN = "anleihen"
    const val OEL = "oel"
    const val BENZIN = "benzin"
    const val DIESEL = "diesel"
    const val GAS_US = "gas_us"
    const val GAS_EU = "gas_eu"
    const val FLUGLINIEN = "fluglinien"
    const val GETREIDE = "getreide"
    const val GOLD = "gold"
    const val CHIPS = "chips"
    const val TRANSPORT = "transport"
    const val REEDEREIEN = "reedereien"

    // Bubble signs: red speaks against stocks, green only means „keine Uebertreibung“ (no excess) and stays neutral.
    fun bubbleStance(a: Ampel) = Lage(if (a == Ampel.ROT) Richtung.BEARISH else Richtung.NEUTRAL, AKTIEN)

    // Green speaks for the market, red against it.
    fun stanceFromLight(a: Ampel, ziel: String) = Lage(
        when (a) { Ampel.GRUEN -> Richtung.BULLISH; Ampel.GELB -> Richtung.NEUTRAL; Ampel.ROT -> Richtung.BEARISH }, ziel,
    )

    // Inventories: scarce supports the price, plentiful pushes it down.
    private fun stanceFromStorage(l: Bestand?, ziel: String) = Lage(
        when (l) {
            Bestand.DARUNTER, Bestand.KNAPP -> Richtung.BULLISH
            Bestand.REICHLICH, Bestand.DARUEBER -> Richtung.BEARISH
            else -> Richtung.NEUTRAL
        },
        ziel,
    )

    // Inventories and economic data (early signals).
    fun earlySignalStance(s: Fruehindikatoren.Signal): Lage = when (s.schluessel) {
        Fruehindikatoren.ROHOEL, Fruehindikatoren.CUSHING, Fruehindikatoren.SPR -> stanceFromStorage(s.lage, OEL)
        Fruehindikatoren.BENZIN -> stanceFromStorage(s.lage, BENZIN)
        Fruehindikatoren.DESTILLAT -> stanceFromStorage(s.lage, DIESEL)
        Fruehindikatoren.GAS_US -> stanceFromStorage(s.lage, GAS_US)
        Fruehindikatoren.GAS_EU -> stanceFromStorage(s.lage, GAS_EU)
        Fruehindikatoren.FLUGGAESTE -> stanceFromLight(s.ampel, FLUGLINIEN)
        // Much land in drought: harvests suffer, grain is likely to get more expensive
        Fruehindikatoren.DUERRE -> Lage(
            when (s.lage) {
                Bestand.DARUEBER, Bestand.REICHLICH -> Richtung.BULLISH
                Bestand.DARUNTER, Bestand.KNAPP -> Richtung.BEARISH
                else -> Richtung.NEUTRAL
            },
            GETREIDE,
        )
        else -> stanceFromLight(s.ampel, AKTIEN)
    }

    // Freight, supply chains and semiconductors (fallback sources and further sources).
    fun fallbackFor(schluessel: String, ampel: Ampel): Lage = when (schluessel) {
        Ersatzquellen.FRACHT, Ersatzquellen.BAHN, "aar" -> stanceFromLight(ampel, TRANSPORT)
        Ersatzquellen.HALBLEITER, "wsts" -> stanceFromLight(ampel, CHIPS)
        else -> stanceFromLight(ampel, AKTIEN)
    }

    // Container freight: rising rates earn shipping companies more. Below 5 % in the week neutral, like the traffic light
    // ("Frachtraten kaum veraendert" (freight rates barely changed) up to 5 %).
    fun containerFreightStance(woche: Double): Lage = Lage(
        when {
            woche >= 5 -> Richtung.BULLISH
            woche <= -5 -> Richtung.BEARISH
            else -> Richtung.NEUTRAL
        },
        REEDEREIEN,
    )

    // Direction of interest rates (-1 cut, 0 same, 1 hike): cuts support stocks.
    fun stanceFromRates(richtung: Int?, ziel: String = AKTIEN) = Lage(
        when (richtung) { -1 -> Richtung.BULLISH; 1 -> Richtung.BEARISH; else -> Richtung.NEUTRAL }, ziel,
    )

    // Negation in the name of an outcome, e.g. „No change“ or „No cuts“.
    private val NEIN = Regex("""\b(no|not|without|none)\b""")
    private fun wordFor(n: String, vararg w: String) = w.any { Regex("""\b""" + Regex.escape(it)).containsMatchIn(n) }

    // Rate step from the name of an outcome at Polymarket, e.g. „25 bps decrease“ or „No change“. Negations
    // first: „No cut“ means unchanged. The search is at the start of words, so that „threshold“ does not count as „hold“.
    fun rateStep(name: String): Int? {
        val n = name.lowercase()
        return when {
            NEIN.containsMatchIn(n) || wordFor(n, "unchanged", "hold", "maintain", "pause") -> 0
            wordFor(n, "decrease", "cut", "lower") -> -1
            wordFor(n, "increase", "hike", "raise") -> 1
            else -> null
        }
    }

    private val ZAHL = Regex("""(\d+(?:[.,]\d+)?)""")
    private fun numberFrom(s: String): Double? = ZAHL.find(s)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()

    // Probabilities from Polymarket per topic (keys from Markterwartung.THEMEN). ausgaenge: all open
    // outcomes with probability; zinsSchritte: expected Fed steps in twelve months from the futures.
    fun expectationOf(thema: String, ausgaenge: List<Pair<String, Double>>, zinsSchritte: Double?): Lage {
        val top = ausgaenge.maxByOrNull { it.second }
        val ja = ausgaenge.singleOrNull()?.second ?: top?.second
        return when (thema) {
            "fed" -> stanceFromRates(top?.let { rateStep(it.first) } ?: Ausblickdeutung.rateDirection(zinsSchritte))
            "ezb" -> stanceFromRates(top?.let { rateStep(it.first) }, AKTIEN_EU)
            // Number of cuts in the year: two or more support, none weighs
            "fed_jahr" -> when (val n = top?.let { t -> if (NEIN.containsMatchIn(t.first.lowercase())) 0.0 else numberFrom(t.first) }) {
                null -> stanceFromRates(Ausblickdeutung.rateDirection(zinsSchritte))
                else -> Lage(if (n >= 2) Richtung.BULLISH else if (n < 1) Richtung.BEARISH else Richtung.NEUTRAL, AKTIEN)
            }
            "rezession" -> Lage(
                when (Ausblickdeutung.recessionLevel(ja)) { 0 -> Richtung.BULLISH; 2 -> Richtung.BEARISH; else -> Richtung.NEUTRAL }, AKTIEN,
            )
            // High inflation keeps rates high and weighs on bonds. Thresholds like „4 %“ are usually cumulative
            // (sum far above 1): then the highest threshold with at least 50 % counts (thresholds already reached
            // are listed with 100 %), otherwise the most probable outcome.
            "inflation" -> {
                val summe = ausgaenge.sumOf { it.second }
                val stufe = if (summe in 0.8..1.25) top?.let { numberFrom(it.first) }
                else ausgaenge.filter { it.second >= 0.5 }.mapNotNull { numberFrom(it.first) }.maxOrNull()
                // No level with at least 50 %: only if already the lowest threshold is at 3 % or below does this mean
                // low inflation, otherwise it remains open
                val niedrigste = ausgaenge.mapNotNull { numberFrom(it.first) }.minOrNull()
                Lage(
                    when {
                        stufe == null -> if (summe !in 0.8..1.25 && niedrigste != null && niedrigste <= 3.0) Richtung.BULLISH else Richtung.NEUTRAL
                        stufe >= 3.5 -> Richtung.BEARISH
                        stufe <= 2.5 -> Richtung.BULLISH
                        else -> Richtung.NEUTRAL
                    },
                    ANLEIHEN,
                )
            }
            // Oil price: strongest probability upwards against the one downwards
            "oel" -> {
                fun max(vararg w: String) = ausgaenge.filter { (n, _) -> w.any { it in n.lowercase() } }.maxOfOrNull { it.second } ?: 0.0
                val hoch = max("↑", "high", "above")
                val tief = max("↓", "low", "below")
                Lage(if (hoch > tief + 0.1) Richtung.BULLISH else if (tief > hoch + 0.1) Richtung.BEARISH else Richtung.NEUTRAL, OEL)
            }
            // A closure of the strait drives the oil price
            "hormus" -> Lage(if ((ja ?: 0.0) >= 0.25) Richtung.BULLISH else Richtung.NEUTRAL, OEL)
            // Tensions around Iran drive gold
            "iran" -> Lage(if ((ja ?: 0.0) >= 0.3) Richtung.BULLISH else Richtung.NEUTRAL, GOLD)
            else -> Lage(Richtung.NEUTRAL, AKTIEN)
        }
    }
}
