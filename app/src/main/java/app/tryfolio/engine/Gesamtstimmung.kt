package app.tryfolio.engine

// Overall sentiment (since 5.95): higher-level sentiment barometer from 0 (extreme fear) to 100
// (extreme greed) from all sentiment barometers and early warning signs of the app plus further free
// sources. Each component is first normalized to 0..100 (high = greed); closely related measures
// are in groups so that related ones do not count twice. Missing components drop out,
// their weight goes to the others of the same group; if a whole group is missing, the
// group weights of the other groups are scaled up to 100 %. No recommendation.
object Gesamtstimmung {

    // type of normalization of a component to 0..100
    enum class Art { PERZENTIL, SPANNE, GRENZEN, FERTIG, AMPEL }

    // a component with weight relative to the other members of its group
    data class Mitglied(val schluessel: String, val gewicht: Double, val art: Art)

    // group of closely related measures; weight in percent, all group weights together add up to 100
    data class Gruppe(val schluessel: String, val gewicht: Double, val mitglieder: List<Mitglied>)

    // Reasons for the weights: volatility highest, option prices react daily and are considered
    // the most reliable short-term measure of fear; VIX, term structure, VVIX and MOVE are closely
    // connected, hence one group. Price, breadth and credit each high: daily, long history, each
    // its own side of the market. CNN only 10 because the index overlaps with price, breadth, volatility,
    // options, credit and safe havens. Survey 10 as the only direct poll
    // of investors. Positioning weekly and sluggish, web noisy and not very meaningful,
    // crypto its own market, economy slow and more about the economy than the stock market, leverage only
    // quarterly and delayed.
    val GRUPPEN = listOf(
        Gruppe("schwankung", 14.0, listOf(
            Mitglied("vix", 3.0, Art.PERZENTIL), Mitglied("vix_struktur", 2.0, Art.PERZENTIL),
            Mitglied("vvix", 1.0, Art.PERZENTIL), Mitglied("move", 1.0, Art.PERZENTIL))),
        Gruppe("kurs", 14.0, listOf(
            Mitglied("momentum", 2.0, Art.PERZENTIL), Mitglied("trend_sp500", 1.0, Art.PERZENTIL),
            Mitglied("trend_dax", 1.0, Art.PERZENTIL))),
        Gruppe("breite", 12.0, listOf(
            Mitglied("breite200", 2.0, Art.GRENZEN), Mitglied("hochtief", 2.0, Art.GRENZEN),
            Mitglied("rsp", 1.0, Art.PERZENTIL))),
        Gruppe("kredit", 12.0, listOf(
            Mitglied("hochzins", 2.0, Art.PERZENTIL), Mitglied("stress", 1.0, Art.PERZENTIL))),
        Gruppe("cnn", 10.0, listOf(Mitglied("cnn", 1.0, Art.FERTIG))),
        Gruppe("umfrage", 10.0, listOf(Mitglied("aaii", 1.0, Art.FERTIG))),
        Gruppe("sicher", 8.0, listOf(Mitglied("sicher", 1.0, Art.PERZENTIL))),
        Gruppe("position", 6.0, listOf(
            Mitglied("cot_sp500", 2.0, Art.SPANNE), Mitglied("cot_nasdaq", 1.0, Art.SPANNE))),
        Gruppe("netz", 4.0, listOf(
            Mitglied("wsb", 1.0, Art.FERTIG), Mitglied("sorgen", 1.0, Art.PERZENTIL))),
        Gruppe("krypto", 4.0, listOf(Mitglied("krypto", 1.0, Art.FERTIG))),
        Gruppe("konjunktur", 4.0, listOf(
            Mitglied("umich", 2.0, Art.PERZENTIL), Mitglied("zinskurve", 1.0, Art.AMPEL),
            Mitglied("sahm", 1.0, Art.GRENZEN))),
        Gruppe("hebel", 2.0, listOf(Mitglied("margin", 1.0, Art.GRENZEN))))

    // all keys in display order
    val ALLE: List<String> = GRUPPEN.flatMap { g -> g.mitglieder.map { it.schluessel } }

    // group of a key, null if unknown
    fun moodGroupOf(schluessel: String): String? {
        for (g in GRUPPEN) if (g.mitglieder.any { it.schluessel == schluessel }) return g.schluessel
        return null
    }

    // normalization type of a key, null if unknown
    fun kindOf(schluessel: String): Art? {
        for (g in GRUPPEN) for (m in g.mitglieder) if (m.schluessel == schluessel) return m.art
        return null
    }

    // input of a component: normalized value 0..100, raw value in its unit, data date in ms
    data class Wert(val wert: Double, val roh: Double? = null, val stand: Long = 0L, val roh2: Double? = null)

    // component in the result with actual share of the overall value (all together add up to 1)
    data class Bestandteil(
        val schluessel: String, val gruppe: String, val art: Art, val wert: Double,
        val roh: Double?, val roh2: Double?, val stand: Long, val anteil: Double)

    // overall result; gruppen are group shares, the keys without data are missing
    data class Ergebnis(
        val wert: Double, val stufe: Stimmungsbarometer.Stufe, val teile: List<Bestandteil>,
        val fehlen: List<String>, val gruppen: List<Pair<String, Double>>, val stand: Long) {
        val vorhanden: Int get() = teile.size
        val moeglich: Int get() = teile.size + fehlen.size
    }

    // fewer components or groups give no result
    const val MINDESTENS = 3
    const val MINDESTENS_GRUPPEN = 2
    // minimum sum of the group weights with data, otherwise a few slow parts alone could yield an overall value
    const val MINDEST_GEWICHT = 30.0

    // overall value from all available components. Unknown and non-finite values count
    // as missing, values are limited to 0..100. The weight of missing members goes to the
    // others of the group, that of missing groups to the other groups. teile and gruppen are
    // sorted by share descending, on a tie in display or group order.
    fun calculateIt(werte: Map<String, Wert>): Ergebnis? {
        val vorh = LinkedHashMap<String, Wert>()
        for (s in ALLE) {
            val w = werte[s] ?: continue
            if (!w.wert.isFinite()) continue
            vorh[s] = w.copy(wert = w.wert.coerceIn(0.0, 100.0))
        }
        if (vorh.size < MINDESTENS) return null
        val nutzbar = GRUPPEN.filter { g -> g.mitglieder.any { it.schluessel in vorh } }
        if (nutzbar.size < MINDESTENS_GRUPPEN) return null
        val gruppenSumme = nutzbar.sumOf { it.gewicht }
        if (gruppenSumme < MINDEST_GEWICHT) return null
        val ort = HashMap<String, Int>(ALLE.size)
        for ((i, s) in ALLE.withIndex()) ort[s] = i
        val ortGruppe = HashMap<String, Int>(GRUPPEN.size)
        for ((i, g) in GRUPPEN.withIndex()) ortGruppe[g.schluessel] = i
        val teile = ArrayList<Bestandteil>()
        var gesamt = 0.0
        for (g in nutzbar) {
            val da = g.mitglieder.filter { it.schluessel in vorh }
            val summe = da.sumOf { it.gewicht }
            for (m in da) {
                val w = vorh[m.schluessel] ?: continue
                val anteil = g.gewicht / gruppenSumme * (m.gewicht / summe)
                teile += Bestandteil(m.schluessel, g.schluessel, m.art, w.wert, w.roh, w.roh2, w.stand, anteil)
                gesamt += anteil * w.wert
            }
        }
        return Ergebnis(
            gesamt, Stimmungsbarometer.levelOf(gesamt),
            teile.sortedWith(compareByDescending<Bestandteil> { it.anteil }.thenBy { ort[it.schluessel] ?: 0 }),
            ALLE.filter { it !in vorh },
            nutzbar.map { it.schluessel to it.gewicht / gruppenSumme }
                .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { ortGruppe[it.first] ?: 0 }),
            teile.maxOf { it.stand })
    }

    // ---- Normalization

    // rank of the last value among the last fenster values (including itself), times 100. With gier
    // the share less than or equal to the last counts, otherwise greater than or equal. Non-finite
    // values are dropped beforehand; fewer than mindestens values give null.
    fun percentileOf(reihe: List<Double>, gier: Boolean, fenster: Int = 260, mindestens: Int = 20): Double? {
        val werte = reihe.filter { it.isFinite() }.takeLast(fenster)
        if (werte.size < mindestens) return null
        val x = werte.last()
        val treffer = werte.count { if (gier) it <= x else it >= x }
        return 100.0 * treffer / werte.size
    }

    // linear between angst (0) and gier (100), limited on both sides. angst may be above gier,
    // then the scale falls; angst equal to gier gives 50.
    fun boundsOf(x: Double, angst: Double, gier: Double): Double =
        if (angst == gier) 50.0 else ((x - angst) / (gier - angst) * 100.0).coerceIn(0.0, 100.0)

    // traffic light as a value: green 70, yellow 40, red 20
    fun trafficLightOf(a: Fruehwarnung.Ampel): Double = when (a) {
        Fruehwarnung.Ampel.GRUEN -> 70.0
        Fruehwarnung.Ampel.GELB -> 40.0
        Fruehwarnung.Ampel.ROT -> 20.0
    }

    // time series as a component: percentile of the values, roh = last value, stand = last time
    fun moodFromSeries(reihe: List<Pair<Long, Double>>, gier: Boolean, fenster: Int = 260, mindestens: Int = 20): Wert? {
        val letzte = reihe.lastOrNull() ?: return null
        val p = percentileOf(reihe.map { it.second }, gier, fenster, mindestens) ?: return null
        return Wert(p, letzte.second, letzte.first)
    }

    // early warning sign as a component, the key stays; roh = z.wert, stand = last history time.
    // VIX_STRUKTUR, STRESS (weekly values, two years) and HOCHZINS (daily values, two years) as
    // fear percentile, the trends as greed percentile, yield curve as traffic light, Sahm with fixed limits.
    // Everything else (also VIX, which comes from the volatility barometer) gives null.
    fun moodFromSignal(z: Fruehwarnung.Zeichen): Pair<String, Wert>? {
        val stand = z.verlauf.lastOrNull()?.first ?: 0L
        fun p(gier: Boolean, fenster: Int = 260, mindestens: Int = 20): Double? =
            percentileOf(z.verlauf.map { it.second }, gier, fenster, mindestens)
        return when (z.schluessel) {
            Fruehwarnung.VIX_STRUKTUR -> p(gier = false)?.let { z.schluessel to Wert(it, z.wert, stand) }
            Fruehwarnung.STRESS -> p(gier = false, fenster = 104)?.let { z.schluessel to Wert(it, z.wert, stand) }
            Fruehwarnung.HOCHZINS -> p(gier = false, fenster = 520, mindestens = 60)?.let { z.schluessel to Wert(it, z.wert, stand) }
            Fruehwarnung.TREND_SP500, Fruehwarnung.TREND_DAX -> p(gier = true)?.let { z.schluessel to Wert(it, z.wert, stand) }
            Fruehwarnung.ZINSKURVE -> z.schluessel to Wert(trafficLightOf(z.ampel), z.wert, stand)
            Fruehwarnung.SAHM -> z.schluessel to Wert(boundsOf(z.wert, 0.5, -0.1), z.wert, stand)
            else -> null
        }
    }

    // ---- Market breadth

    // price position of an S&P 500 security; null or less than or equal to 0 means unknown
    data class Kurslage(val kurs: Double, val linie200: Double?, val hoch52: Double?, val tief52: Double?)

    // count over several price positions; only securities with kurs above 0 count
    data class Breite(val ueber200: Int, val mitLinie: Int, val hochs: Int, val tiefs: Int, val mitSpanne: Int)

    // high means at most 3 % below the 52-week high, low at most 3 % above the low
    fun breadthOf(lagen: List<Kurslage>): Breite {
        var ueber200 = 0; var mitLinie = 0; var hochs = 0; var tiefs = 0; var mitSpanne = 0
        for (l in lagen) {
            if (l.kurs <= 0) continue
            val linie = l.linie200
            if (linie != null && linie > 0) {
                mitLinie++
                if (l.kurs >= linie) ueber200++
            }
            val hoch = l.hoch52
            val tief = l.tief52
            if (hoch != null && hoch > 0 && tief != null && tief > 0) {
                mitSpanne++
                if (l.kurs >= 0.97 * hoch) hochs++
                if (l.kurs <= 1.03 * tief) tiefs++
            }
        }
        return Breite(ueber200, mitLinie, hochs, tiefs, mitSpanne)
    }

    // share above the 200-day line, 20 % counts as fear (0) and 80 % as greed (100); mindestens is the smallest number of securities with a line
    fun breadth200(b: Breite, stand: Long, mindestens: Int = 100): Wert? {
        if (b.mitLinie < mindestens) return null
        val anteil = 100.0 * b.ueber200 / b.mitLinie
        return Wert(boundsOf(anteil, 20.0, 80.0), anteil, stand)
    }

    // highs minus lows in percent of all securities with a range, fixed limits: -30 % gives 0 and +30 % gives 100.
    // A ratio of highs to highs plus lows would almost always be at greed in a rising market because lows are then rare.
    fun highLowBreadth(b: Breite, stand: Long, mindestens: Int = 100): Wert? {
        if (b.mitSpanne < mindestens) return null
        return Wert(boundsOf(100.0 * (b.hochs - b.tiefs) / b.mitSpanne, -30.0, 30.0), b.hochs.toDouble(), stand, b.tiefs.toDouble())
    }

    // ---- Further sources

    // page of the University of Michigan consumer survey at FRED, for the source line with link
    const val UMICH_SEITE = "https://fred.stlouisfed.org/series/UMCSENT"

    // margin debt: growth against the previous year, -20 % counts as fear (0) and +30 % as greed (100);
    // stand is in days since 1970 and becomes milliseconds.
    fun margin(m: Ersatzquellen.Margin): Wert =
        Wert(boundsOf(m.wachstum, -20.0, 30.0), m.wachstum, m.stand * 86_400_000L)

    // all inputs from the existing barometers, signs and positions; zusatz is added unchanged
    fun moodInputs(
        cnn: Stimmungsbarometer.Barometer?, aktien: Stimmungsbarometer.Barometer?, vix: Stimmungsbarometer.Barometer?,
        sicher: Stimmungsbarometer.Barometer?, aaii: Stimmungsbarometer.Barometer?, krypto: Stimmungsbarometer.Barometer?,
        wsb: Stimmungsbarometer.RedditBarometer?, sorgen: Stimmungsbarometer.Barometer?,
        zeichen: List<Fruehwarnung.Zeichen>, cot: List<Positionierung.Lage>, zusatz: Map<String, Wert>,
    ): Map<String, Wert> {
        val aus = LinkedHashMap<String, Wert>()
        cnn?.let { aus["cnn"] = Wert(it.wert, it.wert, it.stand) }
        // own stock index: momentum and breadth as separate components
        aktien?.let { b ->
            b.teile.firstOrNull { it.schluessel == "momentum" }?.let { aus["momentum"] = Wert(it.wert, null, b.stand) }
            b.teile.firstOrNull { it.schluessel == "breite" }?.let { aus["rsp"] = Wert(it.wert, null, b.stand) }
        }
        vix?.let { aus["vix"] = Wert(it.wert, it.teile.firstOrNull()?.wert, it.stand) }
        sicher?.let { aus["sicher"] = Wert(it.wert, it.teile.firstOrNull()?.wert, it.stand) }
        aaii?.let { aus["aaii"] = Wert(it.wert, it.wert, it.stand) }
        krypto?.let { aus["krypto"] = Wert(it.wert, it.wert, it.stand) }
        // WSB only in a clear situation, otherwise the value would be guessed
        if (wsb != null && wsb.lage?.unklar != true)
            aus["wsb"] = Wert(wsb.barometer.wert, wsb.barometer.wert, wsb.barometer.stand)
        sorgen?.let { aus["sorgen"] = Wert(it.wert, null, it.stand) }
        for (z in zeichen) moodFromSignal(z)?.let { aus[it.first] = it.second }
        for (l in cot) when (l.schluessel) {
            "sp500" -> aus["cot_sp500"] = Wert(l.index.toDouble(), l.anteil, l.stand)
            "nasdaq" -> aus["cot_nasdaq"] = Wert(l.index.toDouble(), l.anteil, l.stand)
        }
        aus.putAll(zusatz)
        return aus
    }
}
