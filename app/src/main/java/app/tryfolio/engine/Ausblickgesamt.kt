package app.tryfolio.engine

import app.tryfolio.engine.Tendenz.Richtung

// [Ausblick 0.70] Overall statement in the outlook tab: from the trends of all entries (Tendenz.kt), per market and
// time horizon a direction with strength is formed. Every entry counts with a weight from the reliability of the source
// and the recency of the status, signals counting twice (same group) are combined into one. Shows a
// weighting of the signals, no forecast and no recommendation.
object Ausblickgesamt {
    enum class Markt { AKTIEN, OEL, GAS, ANLEIHEN, GOLD, GETREIDE }
    enum class Horizont { KURZ, MITTEL }
    enum class Urteil { AUFWAERTS, SEITWAERTS, ABWAERTS, UNEINHEITLICH, ZU_WENIG }
    enum class Staerke { SCHWACH, MAESSIG, DEUTLICH }

    // An entry from the tab. ziel: market in the sense of Tendenz.Lage.ziel. alter: days since the status of the data.
    // zustand and wert: display in the strongest reasons (state in words, value with it), empty without information.
    data class Beitrag(
        val schluessel: String, val name: String, val ziel: String, val richtung: Richtung, val alter: Long = 0,
        val zustand: String = "", val wert: String = "",
    )

    // Several contributions of a group combined. wert: -1 (bearish) to 1 (bullish).
    data class Einheit(
        val schluessel: String, val name: String, val markt: Markt, val wert: Double, val gewicht: Double,
        val horizonte: Set<Horizont>, val abschnitt: String, val mitglieder: Int, val zustand: String = "", val wertText: String = "",
    ) {
        val richtung: Richtung get() = if (wert >= SCHWELLE_EINHEIT) Richtung.BULLISH else if (wert <= -SCHWELLE_EINHEIT) Richtung.BEARISH else Richtung.NEUTRAL
    }

    data class Ergebnis(
        val markt: Markt, val horizont: Horizont?, val urteil: Urteil, val staerke: Staerke, val punktzahl: Double,
        val positiv: Int, val neutral: Int, val negativ: Int,
        val gewichtPositiv: Double, val gewichtNeutral: Double, val gewichtNegativ: Double,
        val treiberPositiv: List<Einheit>, val treiberNegativ: List<Einheit>,
    ) {
        val anzahl: Int get() = positiv + neutral + negativ
        private val summe: Double get() = gewichtPositiv + gewichtNeutral + gewichtNegativ
        // Shares of the total weight in whole percent; neutral is the rest, the three always add up to 100.
        val prozentPositiv: Int get() = if (summe > 0) Math.round(gewichtPositiv / summe * 100).toInt() else 0
        val prozentNegativ: Int get() = if (summe > 0) Math.round(gewichtNegativ / summe * 100).toInt().coerceAtMost(100 - prozentPositiv) else 0
        val prozentNeutral: Int get() = if (summe > 0) 100 - prozentPositiv - prozentNegativ else 0
    }

    // Reliability and cadence per source. basis: weight before freshness (market prices with real money and official
    // weekly series 1.0 to 1.2, surveys, bets on fringe topics and industry figures 0.4 to 0.8). takt: days between
    // two publications. gruppe: same basis, counts only once (highest weight of the group).
    data class Quelle(val basis: Double, val takt: Int, val horizonte: Set<Horizont>, val gruppe: String? = null)

    private val BEIDE = setOf(Horizont.KURZ, Horizont.MITTEL)
    private val MITTEL = setOf(Horizont.MITTEL)
    private val KURZ = setOf(Horizont.KURZ)

    private val QUELLEN: Map<String, Quelle> = mapOf(
        // Interest rates: futures and bets depend on the same event
        "zins" to Quelle(1.2, 7, BEIDE, "fed"),
        "fed" to Quelle(0.8, 7, BEIDE, "fed"),
        "fed_jahr" to Quelle(0.5, 7, BEIDE, "fed"),
        "ezb" to Quelle(0.6, 7, BEIDE, "ezb"),
        // Bets and yield curve aim at the same event
        "rezession" to Quelle(1.2, 7, MITTEL, "rezession"),
        // Weight by the measured level 2 of 4 (AusblickStaerke), monthly
        NyFedMessung.SCHLUESSEL to Quelle(0.6, 30, MITTEL, "rezession"),
        "inflation" to Quelle(0.8, 7, MITTEL),
        "oel" to Quelle(0.6, 7, BEIDE),
        "hormus" to Quelle(0.6, 7, MITTEL),
        "iran" to Quelle(0.6, 7, BEIDE),
        // Early signals (weekly)
        Fruehindikatoren.ROHOEL to Quelle(1.0, 7, BEIDE),
        Fruehindikatoren.GAS_US to Quelle(1.0, 7, BEIDE),
        Fruehindikatoren.GAS_EU to Quelle(1.0, 7, BEIDE),
        Fruehindikatoren.ERSTANTRAEGE to Quelle(1.0, 7, BEIDE),
        Fruehindikatoren.FLUGGAESTE to Quelle(0.4, 7, KURZ),
        Fruehindikatoren.DUERRE to Quelle(0.8, 7, BEIDE),
        // Fallback sources (monthly) and further sources
        Ersatzquellen.LIEFERKETTEN to Quelle(0.7, 45, MITTEL),
        Ersatzquellen.FRACHT to Quelle(0.5, 45, MITTEL),
        Ersatzquellen.BAHN to Quelle(0.5, 45, BEIDE, "bahn"),
        "aar" to Quelle(0.5, 7, BEIDE, "bahn"),
        Ersatzquellen.HALBLEITER to Quelle(0.5, 45, MITTEL, "chips"),
        "wsts" to Quelle(0.5, 45, MITTEL, "chips"),
        "wci" to Quelle(0.4, 7, KURZ),
    )

    private val STANDARD = Quelle(0.5, 30, BEIDE)

    fun quelle(schluessel: String): Quelle = QUELLEN[schluessel] ?: STANDARD

    // All set sources with weight and cadence, for the table in the info text.
    fun tableOf(): List<Pair<String, Quelle>> = QUELLEN.entries.map { it.key to it.value }

    // Section in the tab to which an entry belongs (keys of the list entries in ui/Ausblick.kt)
    fun sectionOf(schluessel: String): String = when (schluessel) {
        "zins" -> "zins"
        "fed", "fed_jahr", "ezb", "rezession", "inflation", "oel", "hormus", "iran" -> "e-$schluessel"
        Fruehindikatoren.ROHOEL, Fruehindikatoren.GAS_US, Fruehindikatoren.GAS_EU, Fruehindikatoren.ERSTANTRAEGE,
        Fruehindikatoren.FLUGGAESTE, Fruehindikatoren.DUERRE, NyFedMessung.SCHLUESSEL -> "fruehsignale"
        Ersatzquellen.LIEFERKETTEN, Ersatzquellen.FRACHT, Ersatzquellen.BAHN, Ersatzquellen.HALBLEITER, "aar", "wsts", "wci" -> "ersatzsignale"
        else -> "kern"
    }

    // Market of a trend target. Industries and regions count towards the stock market (contributions with a small base weight).
    fun marketOf(ziel: String): Markt? = when (ziel) {
        Tendenz.AKTIEN, Tendenz.AKTIEN_EU, Tendenz.CHIPS, Tendenz.TRANSPORT, Tendenz.REEDEREIEN, Tendenz.FLUGLINIEN -> Markt.AKTIEN
        Tendenz.OEL, Tendenz.BENZIN, Tendenz.DIESEL -> Markt.OEL
        Tendenz.GAS_US, Tendenz.GAS_EU -> Markt.GAS
        Tendenz.ANLEIHEN -> Markt.ANLEIHEN
        Tendenz.GOLD -> Markt.GOLD
        Tendenz.GETREIDE -> Markt.GETREIDE
        else -> null
    }

    // Freshness: full up to one and a half cadences after publication, then linearly down to 0.4 after four cadences.
    fun freshness(alter: Long, takt: Int): Double {
        val t = takt.coerceAtLeast(1).toDouble()
        val a = alter.coerceAtLeast(0).toDouble()
        return when {
            a <= t * 1.5 -> 1.0
            a >= t * 4 -> 0.4
            else -> 1.0 - 0.6 * (a - t * 1.5) / (t * 2.5)
        }
    }

    fun weightOf(b: Beitrag): Double = quelle(b.schluessel).basis * freshness(b.alter, quelle(b.schluessel).takt)

    fun valueFor(r: Richtung): Double = when (r) { Richtung.BULLISH -> 1.0; Richtung.NEUTRAL -> 0.0; Richtung.BEARISH -> -1.0 }

    // Entries without a market (such as elections) and without weight are dropped. One unit per group and market: value as the direction
    // averaged by weight, weight the largest of the group, name and section from the heaviest member.
    fun groupUnits(beitraege: List<Beitrag>): List<Einheit> {
        val liste = beitraege.mapNotNull { b -> marketOf(b.ziel)?.let { m -> Triple(b, m, weightOf(b)) } }.filter { it.third > 0 }
        val gruppiert = liste.groupBy { (b, m, _) -> (quelle(b.schluessel).gruppe ?: b.schluessel) + "|" + m.name }
        return gruppiert.values.map { g ->
            val summe = g.sumOf { it.third }
            val schwer = g.maxByOrNull { it.third }!!
            val q = quelle(schwer.first.schluessel)
            Einheit(
                schluessel = schwer.first.schluessel, name = schwer.first.name, markt = schwer.second,
                wert = g.sumOf { valueFor(it.first.richtung) * it.third } / summe,
                gewicht = schwer.third, horizonte = g.flatMap { quelle(it.first.schluessel).horizonte }.toSet().ifEmpty { q.horizonte },
                abschnitt = sectionOf(schwer.first.schluessel), mitglieder = g.size,
                zustand = schwer.first.zustand, wertText = schwer.first.wert,
            )
        }
    }

    // From this averaging on, a combined unit counts as positive or negative.
    const val SCHWELLE_EINHEIT = 0.25
    // From this score (weighted average from -1 to 1) the direction points up or down.
    const val SCHWELLE_RICHTUNG = 0.2
    // Both sides with at least this share of the total weight and no clear score: mixed.
    const val ANTEIL_GEGENSEITE = 0.25
    const val PUNKTZAHL_UNEINHEITLICH = 0.35

    // Minimum amount for a statement: stocks from many sources, other markets have only a few signals.
    private fun minUnits(m: Markt) = if (m == Markt.AKTIEN) 4 else 2
    private fun minWeight(m: Markt) = if (m == Markt.AKTIEN) 2.5 else 1.0

    fun strengthOf(punktzahl: Double): Staerke = when {
        kotlin.math.abs(punktzahl) < 0.35 -> Staerke.SCHWACH
        kotlin.math.abs(punktzahl) < 0.6 -> Staerke.MAESSIG
        else -> Staerke.DEUTLICH
    }

    fun calculate(beitraege: List<Beitrag>, markt: Markt, horizont: Horizont? = null): Ergebnis =
        evaluate(groupUnits(beitraege), markt, horizont)

    fun evaluate(alle: List<Einheit>, markt: Markt, horizont: Horizont? = null): Ergebnis {
        val e = alle.filter { it.markt == markt && (horizont == null || horizont in it.horizonte) }
        val pos = e.filter { it.richtung == Richtung.BULLISH }
        val neg = e.filter { it.richtung == Richtung.BEARISH }
        val neu = e.filter { it.richtung == Richtung.NEUTRAL }
        val gp = pos.sumOf { it.gewicht }
        val gn = neg.sumOf { it.gewicht }
        val gz = neu.sumOf { it.gewicht }
        val gesamt = gp + gn + gz
        val punkt = if (gesamt > 0) e.sumOf { it.wert * it.gewicht } / gesamt else 0.0
        // The card shows a direction only if the weight of that side also exceeds that of the opposite side; this way
        // the sentence with the weight shares never contradicts the direction above it.
        val beideSeiten = gesamt > 0 && gp / gesamt >= ANTEIL_GEGENSEITE && gn / gesamt >= ANTEIL_GEGENSEITE
        val urteil = when {
            e.size < minUnits(markt) || gesamt < minWeight(markt) -> Urteil.ZU_WENIG
            beideSeiten && kotlin.math.abs(punkt) < PUNKTZAHL_UNEINHEITLICH -> Urteil.UNEINHEITLICH
            punkt >= SCHWELLE_RICHTUNG && gp > gn -> Urteil.AUFWAERTS
            punkt <= -SCHWELLE_RICHTUNG && gn > gp -> Urteil.ABWAERTS
            beideSeiten -> Urteil.UNEINHEITLICH
            else -> Urteil.SEITWAERTS
        }
        return Ergebnis(
            markt, horizont, urteil, strengthOf(punkt), punkt, pos.size, neu.size, neg.size, gp, gz, gn,
            pos.sortedByDescending { it.gewicht * it.wert }.take(3), neg.sortedByDescending { it.gewicht * -it.wert }.take(3),
        )
    }
}
