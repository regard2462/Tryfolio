package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Fruehwarnung.Ampel

// Bubble detector (since 5.92): metrics that stood high before earlier excesses on the stock market, and
// those that speak against it. Each gets a traffic light: red means „spricht fuer eine Ueberhitzung“ (points to overheating), green „spricht
// dagegen“ (speaks against it). None predicts the time of a crash; valuations can stay high for a long time.
// Data: Yahoo (prices, P/E, Wilshire 5000, Renaissance IPO ETF, yield of 10-year US bonds), World Bank
// (US gross domestic product, CC BY 4.0), Wikimedia (page views), CNN Fear & Greed (otherwise own fear-greed index). From the fallback sources
// (engine/Ersatzquellen.kt) come in addition the Shiller P/E from shillerdata.com and margin debt from the
// Fed's financial accounts (FRED).
object Blasen {

    const val KGV = "kgv"
    const val BUFFETT = "buffett"
    const val PRAEMIE = "praemie"
    const val TREND = "trend"
    const val KONZENTRATION = "konzentration"
    const val BREITE = "breite"
    const val IPO = "ipo"
    const val STIMMUNG = "stimmung"
    const val ERWAEHNUNG = "erwaehnung"
    const val GEWINN = "gewinn"
    const val CAPE = "cape"
    const val MARGIN = "margin"

    // Display order: first what would speak for a bubble, then what speaks against it.
    val DAFUER = listOf(CAPE, KGV, BUFFETT, MARGIN, TREND, KONZENTRATION, IPO, STIMMUNG, ERWAEHNUNG)
    val DAGEGEN = listOf(GEWINN, PRAEMIE, BREITE)

    // World Bank: US gross domestic product in dollars, the last years.
    const val BIP = "https://api.worldbank.org/v2/country/US/indicator/NY.GDP.MKTP.CD?format=json&per_page=5"

    // Wikipedia articles whose views serve as a measure of the talk about a bubble.
    const val BLASEN_ARTIKEL = "Economic_bubble"

    // zusatz and stand only for some: for CAPE the rank since 1881 in % and the month (day since 1970), for
    // margin debt the level in billions of dollars and the quarter.
    data class Indikator(val schluessel: String, val wert: Double, val ampel: Ampel, val zusatz: Double? = null, val stand: Long? = null)

    // ------------------------------------------------------------ Thresholds and reference points

    // STEIGT: high values speak for a bubble, FAELLT: low ones.
    enum class Richtung { STEIGT, FAELLT }

    // Thresholds of a metric. STEIGT: yellow from gelb, red from rot (rotUeber: red only above rot). FAELLT: yellow below gelb,
    // red below rot. von and bis: usual range of the scale on the card (value and reference points extend it).
    data class Schwellen(
        val gelb: Double, val rot: Double, val von: Double, val bis: Double,
        val richtung: Richtung = Richtung.STEIGT, val rotUeber: Boolean = false,
    )

    // The traffic lights compute from these thresholds and the card draws its scale from them (ui/BlasenKarte.kt).
    val SCHWELLEN: Map<String, Schwellen> = mapOf(
        CAPE to Schwellen(22.0, 30.0, 5.0, 50.0),
        MARGIN to Schwellen(20.0, 40.0, -40.0, 80.0),
        KGV to Schwellen(20.0, 25.0, 5.0, 40.0),
        // [RM-34] Own definition, not a study: Buffett's marks are at 70 to 80 % (buy) and near 200 % (fire)
        BUFFETT to Schwellen(110.0, 150.0, 50.0, 220.0),
        TREND to Schwellen(8.0, 15.0, -20.0, 30.0),
        KONZENTRATION to Schwellen(27.0, 35.0, 10.0, 50.0),
        IPO to Schwellen(20.0, 50.0, -60.0, 120.0),
        STIMMUNG to Schwellen(60.0, 75.0, 0.0, 100.0, rotUeber = true),
        ERWAEHNUNG to Schwellen(60.0, 80.0, 0.0, 100.0),
        GEWINN to Schwellen(10.0, 3.0, -10.0, 30.0, Richtung.FAELLT),
        PRAEMIE to Schwellen(2.0, 0.0, -3.0, 8.0, Richtung.FAELLT),
        BREITE to Schwellen(4.0, 10.0, -15.0, 25.0),
    )

    // Traffic light of a metric from SCHWELLEN; green without an entry.
    fun trafficLightOf(schluessel: String, wert: Double): Ampel {
        val s = SCHWELLEN[schluessel] ?: return Ampel.GRUEN
        return when (s.richtung) {
            Richtung.STEIGT -> when {
                if (s.rotUeber) wert > s.rot else wert >= s.rot -> Ampel.ROT
                wert >= s.gelb -> Ampel.GELB
                else -> Ampel.GRUEN
            }
            Richtung.FAELLT -> when {
                wert < s.rot -> Ampel.ROT
                wert < s.gelb -> Ampel.GELB
                else -> Ampel.GRUEN
            }
        }
    }

    // A section of the scale with its color.
    data class Zone(val von: Double, val bis: Double, val ampel: Ampel)

    // Zones from left to right between lo and hi, from the same thresholds as the traffic light. Empty without thresholds.
    fun indicatorZones(schluessel: String, lo: Double, hi: Double): List<Zone> {
        val s = SCHWELLEN[schluessel] ?: return emptyList()
        val teile = when (s.richtung) {
            Richtung.STEIGT -> listOf(Zone(lo, s.gelb, Ampel.GRUEN), Zone(s.gelb, s.rot, Ampel.GELB), Zone(s.rot, hi, Ampel.ROT))
            Richtung.FAELLT -> listOf(Zone(lo, s.rot, Ampel.ROT), Zone(s.rot, s.gelb, Ampel.GELB), Zone(s.gelb, hi, Ampel.GRUEN))
        }
        return teile.map { Zone(it.von.coerceIn(lo, hi), it.bis.coerceIn(lo, hi), it.ampel) }.filter { it.bis > it.von }
    }

    // Range of the scale: the usual range, extended to include the value and the reference points with some margin. Without
    // thresholds a range around the value.
    fun scaleFor(schluessel: String, wert: Double, punkte: List<Double> = emptyList()): Pair<Double, Double> {
        val s = SCHWELLEN[schluessel]
        val alle = (punkte + wert).filter { it.isFinite() }
        if (s == null) {
            val b = kotlin.math.abs(wert).coerceAtLeast(1.0)
            return (wert - b) to (wert + b)
        }
        val rand = (s.bis - s.von) * 0.04
        val lo = minOf(s.von, (alle.minOrNull() ?: s.von) - rand)
        val hi = maxOf(s.bis, (alle.maxOrNull() ?: s.bis) + rand)
        return lo to hi
    }

    // Label of a reference point for the long-term average (otherwise a year is shown there).
    const val SCHNITT = "schnitt"

    // Reference point on the scale. wert: value from the record (null: only from the series). vonJahr to bisJahr:
    // years whose maximum in the series yields the point (the label is then the year of the maximum).
    // reiheSchnitt: for the average, the mean of the whole series instead of wert.
    data class Vergleich(val marke: String, val wert: Double?, val vonJahr: Int? = null, val bisJahr: Int? = null, val reiheSchnitt: Boolean = false)

    // Reference points per metric, as given in the comments of the computation above.
    val VERGLEICHE: Map<String, List<Vergleich>> = mapOf(
        CAPE to listOf(
            Vergleich(SCHNITT, 17.0, reiheSchnitt = true), Vergleich("1929", 32.0, 1929, 1929),
            Vergleich("1999", 44.2, 1999, 2000), Vergleich("2021", null, 2021, 2021),
        ),
        MARGIN to listOf(Vergleich("2000", null, 1999, 2000), Vergleich("2021", null, 2021, 2021)),
        KGV to listOf(Vergleich(SCHNITT, 16.0)),
        BUFFETT to listOf(Vergleich(SCHNITT, 100.0), Vergleich("2000", 140.0)),
        KONZENTRATION to listOf(Vergleich(SCHNITT, 20.0), Vergleich("2000", 25.0)),
    )

    // A displayed reference point; ausReihe: computed from the loaded data.
    data class Punkt(val marke: String, val wert: Double, val ausReihe: Boolean)

    // Reference points of a metric. reihe: (time in ms, value), oldest first; what it provides replaces the
    // recorded value. Points without a value and without data are missing.
    fun comparisonPoints(schluessel: String, reihe: List<Pair<Long, Double>> = emptyList()): List<Punkt> {
        val tagMs = 86_400_000L
        fun yearFor(t: Long) = java.time.LocalDate.ofEpochDay(Math.floorDiv(t, tagMs)).year
        val r = reihe.filter { it.second.isFinite() }
        return VERGLEICHE[schluessel].orEmpty().mapNotNull { v ->
            when {
                v.reiheSchnitt && r.size >= 120 -> Punkt(v.marke, r.sumOf { it.second } / r.size, true)
                v.vonJahr != null && v.bisJahr != null -> {
                    val im = r.filter { yearFor(it.first) in v.vonJahr..v.bisJahr }
                    val hoch = im.maxByOrNull { it.second }
                    if (hoch != null) Punkt(yearFor(hoch.first).toString(), hoch.second, true) else v.wert?.let { Punkt(v.marke, it, false) }
                }
                else -> v.wert?.let { Punkt(v.marke, it, false) }
            }
        }
    }

    // Shiller P/E (CAPE): price divided by the inflation-adjusted earnings of the last ten years. Long-term
    // average about 17, in 1929 a good 32, end of 1999 a good 44 (peak 44.20 in December). Yellow from 22, red from 30.
    fun cape(c: Ersatzquellen.Cape?): Indikator? = c?.takeIf { it.wert.isFinite() && it.wert > 0 }?.let {
        Indikator(CAPE, it.wert, trafficLightOf(CAPE, it.wert), it.rang, it.stand)
    }

    // Margin debt: growth against the previous year in %. Stocks bought on credit grew before the highs of 2000 and
    // 2021 by more than half in a year. Yellow from 20 %, red from 40 %.
    fun margin(m: Ersatzquellen.Margin?): Indikator? = m?.takeIf { it.wachstum.isFinite() }?.let {
        Indikator(MARGIN, it.wachstum, trafficLightOf(MARGIN, it.wachstum), it.milliarden, it.stand)
    }

    // Price-earnings ratio of the S&P 500 (SPY, last twelve months). Long-term average about 16.
    fun priceEarningsOrNull(pe: Double?): Indikator? = pe?.takeIf { it.isFinite() && it > 0 }?.let {
        Indikator(KGV, it, trafficLightOf(KGV, it))
    }

    // Buffett indicator: value of all US stocks (Wilshire 5000, one point about one billion dollars) relative
    // to economic output, in percent. Long-term average about 100 %, around 140 % in 2000. GDP comes
    // since 5.94 as the latest quarter annualized from FRED (stand = first day of the quarter), otherwise as
    // the annual value of the World Bank.
    fun buffett(wilshirePunkte: Double?, bipDollar: Double?, stand: Long? = null): Indikator? {
        val w = wilshirePunkte?.takeIf { it.isFinite() && it > 0 } ?: return null
        val b = bipDollar?.takeIf { it.isFinite() && it > 0 } ?: return null
        val p = w * 1e9 / b * 100
        return Indikator(BUFFETT, p, trafficLightOf(BUFFETT, p), stand = stand)
    }

    // Earnings yield of stocks (100 / P/E) minus yield of ten-year US government bonds, in percentage points. Below
    // zero, safe bonds return more than the earnings of stocks; then much depends on future growth.
    fun premiumOf(pe: Double?, zins10: Double?): Indikator? {
        val k = pe?.takeIf { it.isFinite() && it > 0 } ?: return null
        val z = zins10?.takeIf { it.isFinite() } ?: return null
        val p = 100 / k - z
        return Indikator(PRAEMIE, p, trafficLightOf(PRAEMIE, p))
    }

    // Distance of the S&P 500 from its 200-day line in percent: far above counts as overheated.
    fun trend(zu200: Double?): Indikator? = zu200?.takeIf { it.isFinite() }?.let {
        Indikator(TREND, it, trafficLightOf(TREND, it))
    }

    // One symbol per company: secondary share classes such as GOOG and GOOGL, FOX and FOXA, NWS and NWSA carry the market cap of the
    // whole company and would otherwise count twice. The first symbol of the company in the list remains. land: country of domicile per symbol.
    fun onePerCompany(symbole: List<String>, namen: Map<String, String>, land: Map<String, String?>): List<String> {
        val eintraege = symbole.map { GleicheFirma.Eintrag(it, namen[it] ?: it, land[it]?.ifBlank { null }, null) }
        return GleicheFirma.groupsOf(eintraege).map { symbole[it.first()] }
    }

    // Share of the ten largest values in the market cap of all (S&P 500 in the catalog), in percent. Formerly around 20 %.
    fun concentrationIndicator(boersenwerte: List<Double>): Indikator? {
        val w = boersenwerte.filter { it.isFinite() && it > 0 }.sortedDescending()
        if (w.size < 50) return null
        val p = w.take(10).sum() / w.sum() * 100
        return Indikator(KONZENTRATION, p, trafficLightOf(KONZENTRATION, p))
    }

    // Market breadth: lead of the market-cap-weighted S&P 500 (SPY) over the equal-weighted one (RSP) over twelve months, in
    // percentage points. If only a few large values carry the rise, it stands on narrow feet.
    fun breadthOf(spyJahr: Double?, rspJahr: Double?): Indikator? {
        val a = spyJahr?.takeIf { it.isFinite() } ?: return null
        val b = rspJahr?.takeIf { it.isFinite() } ?: return null
        val d = a - b
        return Indikator(BREITE, d, trafficLightOf(BREITE, d))
    }

    // IPO fever: price gain of the Renaissance IPO ETF over twelve months, in percent.
    fun ipo(jahr: Double?): Indikator? = jahr?.takeIf { it.isFinite() }?.let {
        Indikator(IPO, it, trafficLightOf(IPO, it))
    }

    // Sentiment: CNN's Fear & Greed for stocks (otherwise own index) from 0 to 100; greed above 75 counts as extreme (as in the
    // sentiment barometer: up to 75 greed, above that extreme greed).
    fun moodOf(wert: Double?): Indikator? = wert?.takeIf { it.isFinite() }?.let {
        Indikator(STIMMUNG, it, trafficLightOf(STIMMUNG, it))
    }

    // Mentions: where the views of the last seven days lie compared with the year, 0 to 100 (see rang).
    fun mentionIndicator(aufrufe: List<Int>): Indikator? = rankOf(aufrufe)?.let {
        Indikator(ERWAEHNUNG, it, trafficLightOf(ERWAEHNUNG, it))
    }

    // Expected earnings growth in the next fiscal year in percent. Strongly rising earnings justify
    // higher prices and speak against a bubble.
    fun profitOf(wachstum: Double?): Indikator? = wachstum?.takeIf { it.isFinite() }?.let {
        Indikator(GEWINN, it, trafficLightOf(GEWINN, it))
    }

    // One value for earnings growth: market cap, price (same currency), EPS of the last twelve
    // months and expected in the next fiscal year.
    data class Gewinne(val boersenwert: Double, val kurs: Double, val epsJetzt: Double, val epsErwartet: Double)

    // Earnings growth of all values together, weighted by share count (sum of earnings). Values with a loss are
    // left out; the expectation per value counts at most twice and at least half as much as today's earnings,
    // so that a one-off earnings slump does not distort everything. Null with fewer than 50 values.
    fun aggregateEarningsGrowth(werte: List<Gewinne>): Double? {
        val gut = werte.filter {
            it.boersenwert > 0 && it.kurs > 0 && it.epsJetzt > 0 && it.epsErwartet.isFinite() && it.boersenwert.isFinite()
        }
        if (gut.size < 50) return null
        val jetzt = gut.sumOf { it.boersenwert / it.kurs * it.epsJetzt }
        val spaeter = gut.sumOf { it.boersenwert / it.kurs * it.epsErwartet.coerceIn(it.epsJetzt * 0.5, it.epsJetzt * 2) }
        return if (jetzt > 0) (spaeter / jetzt - 1) * 100 else null
    }

    // Where the average of the last seven days lies among all seven-day averages of the series, 0 (as little as never)
    // to 100 (as much as never). aufrufe oldest first; null with fewer than 60 days.
    fun rankOf(aufrufe: List<Int>): Double? {
        if (aufrufe.size < 60) return null
        val schnitte = (6 until aufrufe.size).map { i -> aufrufe.subList(i - 6, i + 1).average() }
        val jetzt = schnitte.last()
        val darunter = schnitte.count { it < jetzt }
        return darunter * 100.0 / (schnitte.size - 1).coerceAtLeast(1)
    }

    // FRED series GDP (billions of dollars, annualized, public domain): latest quarter as (day since 1970, dollars).
    fun parseFredGdp(csv: String): Pair<Long, Double>? =
        Fruehindikatoren.parseFredSeries(csv).lastOrNull()?.takeIf { it.second > 0 }?.let { (t, w) -> t to w * 1e9 }

    // Economic output from the World Bank's response: the latest year with a value (year, dollars).
    fun parseGdp(text: String): Pair<Int, Double>? = runCatching {
        val w = kotlinx.serialization.json.Json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonArray ?: return null
        val daten = w.getOrNull(1) as? kotlinx.serialization.json.JsonArray ?: return null
        daten.mapNotNull { e ->
            val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val jahr = (o["date"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: return@mapNotNull null
            val wert = (o["value"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
            jahr to wert
        }.maxByOrNull { it.first }
    }.getOrNull()

    enum class Stufe { GERING, ERHOEHT, HOCH }

    // Overall picture: red counts two points, yellow one. Elevated from a third of the possible points, high from 60 %.
    // Null with fewer than three metrics.
    fun overallOf(liste: List<Indikator>): Stufe? {
        val anteil = shareOf(liste) ?: return null
        return when {
            anteil >= GRENZE_HOCH -> Stufe.HOCH
            anteil >= GRENZE_ERHOEHT -> Stufe.ERHOEHT
            else -> Stufe.GERING
        }
    }

    const val GRENZE_ERHOEHT = 1.0 / 3
    const val GRENZE_HOCH = 0.6

    // Share of the possible points (0 to 1) on which the level is based; null with fewer than three metrics.
    fun shareOf(liste: List<Indikator>): Double? {
        if (liste.size < 3) return null
        val punkte = liste.sumOf { when (it.ampel) { Ampel.ROT -> 2; Ampel.GELB -> 1; Ampel.GRUEN -> 0 }.toInt() }
        return punkte / (2.0 * liste.size)
    }

    // How far a red metric is above its red threshold (1 = exactly on the threshold), for ranking the strongest.
    // Rising ones: value divided by red threshold. Falling ones: 1 plus distance below the red threshold, measured against the yellow threshold.
    private fun excessAmount(i: Indikator): Double {
        val s = SCHWELLEN[i.schluessel] ?: return 1.0
        return when (s.richtung) {
            Richtung.STEIGT -> i.wert / s.rot
            Richtung.FAELLT -> 1 + (s.rot - i.wert) / s.gelb
        }
    }

    // The n strongest signs of overheating: first the red ones by distance to the threshold, then, if room, the yellow ones
    // in display order. Only counted metrics.
    fun strongestIndicators(liste: List<Indikator>, n: Int): List<Indikator> {
        val reihenfolge = DAFUER + DAGEGEN
        val l = countedIndicators(liste)
        val rot = l.filter { it.ampel == Ampel.ROT }.sortedByDescending { excessAmount(it) }
        val gelb = l.filter { it.ampel == Ampel.GELB }.sortedBy { reihenfolge.indexOf(it.schluessel) }
        return (rot + gelb).take(n)
    }

    // Count for the header of the outlook: only the metrics of this detector are counted (DAFUER and DAGEGEN).
    // The early signals and the early warning signs of the sentiment page have their own count.
    class Zaehlung(
        val rot: Int, val gelb: Int, val gruen: Int,
        val dafuerRot: Int, val dafuerGesamt: Int, val dagegenRot: Int, val dagegenGesamt: Int,
    ) {
        val gesamt: Int get() = rot + gelb + gruen
    }

    private fun countedIndicators(liste: List<Indikator>): List<Indikator> = liste.filter { it.schluessel in DAFUER || it.schluessel in DAGEGEN }

    fun tallyOf(liste: List<Indikator>): Zaehlung {
        val l = countedIndicators(liste)
        val dafuer = l.filter { it.schluessel in DAFUER }
        val dagegen = l.filter { it.schluessel in DAGEGEN }
        return Zaehlung(
            l.count { it.ampel == Ampel.ROT }, l.count { it.ampel == Ampel.GELB }, l.count { it.ampel == Ampel.GRUEN },
            dafuer.count { it.ampel == Ampel.ROT }, dafuer.size, dagegen.count { it.ampel == Ampel.ROT }, dagegen.size,
        )
    }

    // The counted metrics for the overview in the header: red first, then yellow, then green; within a color in
    // display order (first DAFUER, then DAGEGEN).
    fun overviewOf(liste: List<Indikator>): List<Indikator> {
        val reihenfolge = DAFUER + DAGEGEN
        return countedIndicators(liste).sortedWith(
            compareBy<Indikator> { when (it.ampel) { Ampel.ROT -> 0; Ampel.GELB -> 1; Ampel.GRUEN -> 2 } }.thenBy { reihenfolge.indexOf(it.schluessel) },
        )
    }

    // A sector in the bubble check: price gain over twelve months and distance from the 200-day line, both in percent.
    data class Sektor(val symbol: String, val jahr: Double, val zu200: Double, val ampel: Ampel) {
        val hitze: Double get() = zu200 + jahr / 2
    }

    // Red if a sector has risen by at least 40 % in a year and is 20 % above its 200-day line;
    // yellow from 12 % above the line or 30 % in a year. Null with fewer than 200 prices.
    fun sectorBubble(symbol: String, kurse: List<Candle>): Sektor? {
        val k = kurse.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
        if (k.size < 200) return null
        val linie = k.takeLast(200).sumOf { it.close } / 200
        val zu200 = (k.last().close / linie - 1) * 100
        val jahr = Branchentrends.changeBetween(k, 365) ?: Branchentrends.changeBetween(k, 330) ?: return null
        val ampel = when {
            jahr >= 40 && zu200 >= 20 -> Ampel.ROT
            zu200 >= 12 || jahr >= 30 -> Ampel.GELB
            else -> Ampel.GRUEN
        }
        return Sektor(symbol, jahr, zu200, ampel)
    }
}
