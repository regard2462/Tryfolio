package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

// [Globe overall picture 0.73] Overall picture per country: points from 0 to 100, weighted mean of five areas (each 0 to 100).
// Prosperity, growth and stability come from the IMF series of the selected year (for countries without an IMF series from the
// fallback chain ImfErsatz), governance from the World Bank indicators, security from conflicts, sanctions and
// travel advisories (each the latest state). A missing area counts with the mean of the available ones, at most 70.
// A country needs at least three areas, among them one of the first three; with exactly three areas at most 70 points count.
object GlobusGesamt {
    enum class Bereich { WOHLSTAND, WACHSTUM, STABILITAET, REGIERUNG, SICHERHEIT }

    // Ingredients of an area: for the value see Zutat.wert
    enum class Art {
        BIP_KOPF, LEBENSERWARTUNG, WACHSTUM, INFLATION, SCHULDEN, HAUSHALT, ARBEITSLOS, LEISTUNG, WGI,
        KRIEG, KONFLIKT, KONFLIKT_AUSLAND, SANKTION_EU, SANKTION_US, REISE, KEINE_ABZUEGE,
        // [0.90] Upper limits of stability (wert = maximum score)
        DECKEL_KRIEG, DECKEL_KONFLIKT, DECKEL_PV,
    }

    // wert: the country's number (growth: mean of the years from to; governance: percentile; travel advisory: level;
    // deductions: points deducted). kennung: dimension of governance (PV, GE, ...).
    // jahr and quelle (WB, UN, CIA): set if the number is a substitute value and does not come from the IMF
    class Zutat(
        val art: Art, val wert: Double, val kennung: String = "", val von: Int = 0, val bis: Int = 0,
        val jahr: Int = 0, val quelle: String = "",
    )

    // Security situation: most severe level of the conflicts in the country (0 none, 1 armed, 2 war), number of EU regimes and
    // US programmes against the country, US travel advisory (0 without an advisory)
    // konfliktAusland: involvement in a conflict outside its own territory (0 none, otherwise most severe level)
    class Sicherheit(val konflikt: Int, val sanktionenEu: Int, val sanktionenUs: Int, val reise: Int, val konfliktAusland: Int = 0)

    // Numbers per country that do not come from the IMF (each the latest state); if a source is missing, the field stays empty
    class Zusatz(val lebenserwartung: Double? = null, val wgi: Map<String, Double> = emptyMap(), val sicherheit: Sicherheit? = null)

    class BereichErgebnis(val bereich: Bereich, val punkte: Double, val zutaten: List<Zutat>)

    class Ergebnis(val jahr: Int, val punkte: Double, val bereiche: List<BereichErgebnis>) {
        fun bereich(b: Bereich): BereichErgebnis? = bereiche.firstOrNull { it.bereich == b }
    }

    // Weights in percent; if an area is missing, it counts with the mean of the available ones, at most with DECKEL_FEHLEND points
    val GEWICHT: Map<Bereich, Int> = mapOf(
        Bereich.WOHLSTAND to 25, Bereich.WACHSTUM to 10, Bereich.STABILITAET to 20, Bereich.REGIERUNG to 25, Bereich.SICHERHEIT to 20,
    )
    const val DECKEL_FEHLEND = 70.0

    // Thresholds: GDP per capita (purchasing power, Int.-$) logarithmic from 1,500 (0) to 100,000 (100); life expectancy 55 to 85 years;
    // growth -2 % to +7 % (upper limit falls with income to +4 %, wachstumObergrenze); inflation: distance to 2 % from 0 (100) to 13 points (0); debt 30 % (100) to 150 % (0);
    // budget balance 0 (100) to -8 % (0); unemployment 3 % (100) to 18 % (0); current account 0 (100) to -10 % (0).
    private const val BIP_UNTEN = 1_500.0
    private const val BIP_OBEN = 100_000.0
    const val FENSTER = 2

    // linear from unten (0) to oben (100), clipped outside; unten may be larger than oben (falling scale)
    private fun linear(x: Double, unten: Double, oben: Double): Double = ((x - unten) / (oben - unten) * 100.0).coerceIn(0.0, 100.0)

    private fun einkommen(e: Double): Double =
        if (e <= 0.0) 0.0 else (ln(e / BIP_UNTEN) / ln(BIP_OBEN / BIP_UNTEN) * 100.0).coerceIn(0.0, 100.0)

    private fun lebenserwartung(l: Double) = linear(l, 55.0, 85.0)
    // [RM-26] Absolute growth favours poor countries (catching up). The upper limit (100 points) falls with income
    // continuously from 7 % (GDP per capita up to 4,000) to 4 % (from 40,000, purchasing power), the lower one stays at -2 %.
    const val WACHSTUM_OBEN_ARM = 7.0
    const val WACHSTUM_OBEN_REICH = 4.0
    const val WACHSTUM_EINKOMMEN_ARM = 4_000.0
    const val WACHSTUM_EINKOMMEN_REICH = 40_000.0

    fun wachstumObergrenze(bipKopf: Double?): Double {
        if (bipKopf == null || !bipKopf.isFinite() || bipKopf <= 0.0) return WACHSTUM_OBEN_ARM
        val t = (ln(bipKopf / WACHSTUM_EINKOMMEN_ARM) / ln(WACHSTUM_EINKOMMEN_REICH / WACHSTUM_EINKOMMEN_ARM)).coerceIn(0.0, 1.0)
        return WACHSTUM_OBEN_ARM - (WACHSTUM_OBEN_ARM - WACHSTUM_OBEN_REICH) * t
    }

    private fun wachstum(w: Double, bipKopf: Double? = null) = linear(w, -2.0, wachstumObergrenze(bipKopf))
    private fun inflation(i: Double) = (100.0 * (1.0 - abs(i - 2.0) / 13.0)).coerceIn(0.0, 100.0)
    // [RM-26] States that borrow in their own reserve currency (USD, JPY, GBP, CHF) carry higher debt and,
    // due to worldwide demand for their bonds, have permanent current account deficits: wider scales for debt (zero points
    // only at 250 % instead of 150 %) and current account (zero points only at -15 % instead of -10 %). Euro countries have no currency of their own.
    val RESERVEWAEHRUNG: Set<String> = setOf("USA", "JPN", "GBR", "CHE")
    const val SCHULDEN_NULL_PUNKTE = 150.0
    const val SCHULDEN_NULL_PUNKTE_RESERVE = 250.0
    const val LEISTUNG_NULL_PUNKTE = -10.0
    const val LEISTUNG_NULL_PUNKTE_RESERVE = -15.0

    private fun schulden(s: Double, reserve: Boolean = false) = linear(s, if (reserve) SCHULDEN_NULL_PUNKTE_RESERVE else SCHULDEN_NULL_PUNKTE, 30.0)
    private fun haushalt(h: Double) = linear(h, -8.0, 0.0)
    private fun arbeitslos(a: Double) = linear(a, 18.0, 3.0)
    private fun leistung(l: Double, reserve: Boolean = false) = linear(l, if (reserve) LEISTUNG_NULL_PUNKTE_RESERVE else LEISTUNG_NULL_PUNKTE, 0.0)

    const val ABZUG_KRIEG = 60
    const val ABZUG_KONFLIKT = 30
    const val ABZUG_AUSLAND = 10
    const val ABZUG_SANKTION = 15
    // Political stability (World Bank WGI PV, percentile 0..100): below the worldwide median (50) a deduction of up to 25 points,
    // only if governance is computed without PV (fewer than three WGI values); otherwise PV already counts there.
    const val PV_SCHWELLE = 50.0

    // [0.90, BU-10] Stability must not ignore war and low political stability: the five IMF numbers (inflation, debt,
    // budget, unemployment, current account) only reflect the economy, a country at war with rank 0 in political stability
    // (Yemen) still got 61 points. Stability is therefore capped: war in the country (UCDP, at least 1,000 battle deaths
    // per year) at most DECKEL_STAB_KRIEG, armed conflict in the country DECKEL_STAB_KONFLIKT, political stability (World Bank WGI PV, percentile)
    // below the threshold: DECKEL_STAB_PV_NULL points at percentile 0, rising linearly to 100 points at percentile PV_SCHWELLE.
    // The lowest limit applies; if the mean of the IMF numbers is below it, the mean stays.
    const val DECKEL_STAB_KRIEG = 25.0
    const val DECKEL_STAB_KONFLIKT = 50.0
    const val DECKEL_STAB_PV_NULL = 30.0

    fun deckelPv(pv: Double): Double =
        if (pv >= PV_SCHWELLE) 100.0 else DECKEL_STAB_PV_NULL + (100.0 - DECKEL_STAB_PV_NULL) * pv.coerceAtLeast(0.0) / PV_SCHWELLE

    fun abzugReise(stufe: Int): Int = when (stufe) { 4 -> 30; 3 -> 15; 2 -> 5; else -> 0 }

    fun abzugStabilitaet(pv: Double): Int =
        if (pv < PV_SCHWELLE) ((PV_SCHWELLE - pv.coerceAtLeast(0.0)) * 0.5).roundToInt() else 0

    // Security points: 100 minus deductions, not below 0
    private fun sicherheitBereich(s: Sicherheit, pv: Double? = null): BereichErgebnis {
        val z = ArrayList<Zutat>()
        var abzug = 0
        fun ab(art: Art, punkte: Int) { abzug += punkte; z += Zutat(art, punkte.toDouble()) }
        when {
            s.konflikt >= 2 -> ab(Art.KRIEG, ABZUG_KRIEG)
            s.konflikt == 1 -> ab(Art.KONFLIKT, ABZUG_KONFLIKT)
            // Smaller deduction if the country is involved in a conflict outside its territory (e.g. USA in Yemen)
            s.konfliktAusland >= 1 -> ab(Art.KONFLIKT_AUSLAND, ABZUG_AUSLAND)
        }
        if (s.sanktionenEu > 0) ab(Art.SANKTION_EU, ABZUG_SANKTION)
        if (s.sanktionenUs > 0) ab(Art.SANKTION_US, ABZUG_SANKTION)
        val r = abzugReise(s.reise)
        if (r > 0) z += Zutat(Art.REISE, s.reise.toDouble()).also { abzug += r }
        val p = pv?.let(::abzugStabilitaet) ?: 0
        if (p > 0 && pv != null) z += Zutat(Art.WGI, pv, kennung = "PV").also { abzug += p }
        if (z.isEmpty()) z += Zutat(Art.KEINE_ABZUEGE, 0.0)
        return BereichErgebnis(Bereich.SICHERHEIT, (100 - abzug).coerceAtLeast(0).toDouble(), z)
    }

    // Deduction for a travel advisory or low political stability in points
    fun abzugVon(z: Zutat): Int = when (z.art) {
        Art.REISE -> abzugReise(z.wert.toInt())
        Art.WGI -> if (z.kennung == "PV") abzugStabilitaet(z.wert) else 0
        else -> z.wert.toInt()
    }

    // Value of an IMF series with the substitute value, if it applies instead of the IMF
    private fun iwf(d: Imf.Datensatz, kennung: String, code: String, jahr: Int): Pair<Double, Imf.ErsatzWert?>? =
        Imf.wert(d, kennung, code, jahr)?.let { it to Imf.herkunft(d, kennung, code, jahr) }

    private fun zutat(art: Art, wert: Double, e: Imf.ErsatzWert?) = Zutat(art, wert, jahr = e?.jahr ?: 0, quelle = e?.quelle.orEmpty())

    // Overall picture of a country for the year; null if there are too few areas.
    fun rechnen(d: Imf.Datensatz, code: String, jahr: Int, zusatz: Zusatz? = null): Ergebnis? {
        val liste = bereiche(d, code, jahr, zusatz)
        val ersten = liste.count { it.bereich == Bereich.WOHLSTAND || it.bereich == Bereich.WACHSTUM || it.bereich == Bereich.STABILITAET }
        if (liste.size < 3 || ersten < 1) return null
        return Ergebnis(jahr, gesamt(liste), liste)
    }

    // Weighted mean; missing areas count with the weighted mean of the available ones, at most with DECKEL_FEHLEND
    fun gesamt(liste: List<BereichErgebnis>): Double {
        val gewichte = liste.sumOf { GEWICHT.getValue(it.bereich) }
        val summe = liste.sumOf { GEWICHT.getValue(it.bereich) * it.punkte }
        val fuellung = minOf(summe / gewichte, DECKEL_FEHLEND)
        val fehlend = Bereich.entries.filter { b -> liste.none { it.bereich == b } }.sumOf { GEWICHT.getValue(it) }
        val punkte = (summe + fehlend * fuellung) / 100.0
        // With only three areas the rating is thin: at most DECKEL_FEHLEND points
        return if (liste.size <= 3) minOf(punkte, DECKEL_FEHLEND) else punkte
    }

    // The available areas of a country, without the minimum rule for the overall picture
    fun bereiche(d: Imf.Datensatz, code: String, jahr: Int, zusatz: Zusatz? = null): List<BereichErgebnis> {
        val liste = ArrayList<BereichErgebnis>(5)

        // Prosperity
        run {
            val teile = ArrayList<Double>(); val z = ArrayList<Zutat>()
            iwf(d, Imf.BIP_KOPF_KKP, code, jahr)?.let { (v, e) -> teile += einkommen(v); z += zutat(Art.BIP_KOPF, v, e) }
            zusatz?.lebenserwartung?.let { teile += lebenserwartung(it); z += Zutat(Art.LEBENSERWARTUNG, it) }
            if (teile.isNotEmpty()) liste += BereichErgebnis(Bereich.WOHLSTAND, teile.average(), z)
        }
        // Growth: mean of the years from jahr-2 to jahr+2, at least three of them available
        run {
            val von = jahr - FENSTER; val bis = jahr + FENSTER
            // only values of exactly these years: a substitute value is not carried forward over several years
            val reihe = (von..bis).mapNotNull { Imf.wertGenau(d, Imf.WACHSTUM, code, it) }
            if (reihe.size >= 3) {
                val m = reihe.average()
                val bip = iwf(d, Imf.BIP_KOPF_KKP, code, jahr)?.first
                liste += BereichErgebnis(Bereich.WACHSTUM, wachstum(m, bip), listOf(Zutat(Art.WACHSTUM, m, von = von, bis = bis)))
            }
        }
        // Stability: at least two values
        run {
            val teile = ArrayList<Double>(); val z = ArrayList<Zutat>()
            val reserve = code in RESERVEWAEHRUNG
            iwf(d, Imf.INFLATION, code, jahr)?.let { (v, e) -> teile += inflation(v); z += zutat(Art.INFLATION, v, e) }
            iwf(d, Imf.SCHULDEN, code, jahr)?.let { (v, e) -> teile += schulden(v, reserve); z += zutat(Art.SCHULDEN, v, e) }
            iwf(d, Imf.HAUSHALT, code, jahr)?.let { (v, e) -> teile += haushalt(v); z += zutat(Art.HAUSHALT, v, e) }
            iwf(d, Imf.ARBEITSLOS, code, jahr)?.let { (v, e) -> teile += arbeitslos(v); z += zutat(Art.ARBEITSLOS, v, e) }
            iwf(d, Imf.LEISTUNG, code, jahr)?.let { (v, e) -> teile += leistung(v, reserve); z += zutat(Art.LEISTUNG, v, e) }
            if (teile.size >= 2) {
                val mittel = teile.average()
                var punkte = mittel
                // Only limits that actually lower the mean are listed in the ingredients
                fun deckel(art: Art, g: Double, kennung: String = "") {
                    if (g < mittel) z += Zutat(art, g, kennung = kennung)
                    punkte = minOf(punkte, g)
                }
                val konflikt = zusatz?.sicherheit?.konflikt ?: 0
                if (konflikt >= 2) deckel(Art.DECKEL_KRIEG, DECKEL_STAB_KRIEG)
                else if (konflikt == 1) deckel(Art.DECKEL_KONFLIKT, DECKEL_STAB_KONFLIKT)
                zusatz?.wgi?.get("PV")?.takeIf { it < PV_SCHWELLE }?.let { pv -> deckel(Art.DECKEL_PV, deckelPv(pv), "PV") }
                liste += BereichErgebnis(Bereich.STABILITAET, punkte, z)
            }
        }
        // Governance: mean of the World Bank percentiles, at least three of the six
        zusatz?.wgi?.takeIf { it.size >= 3 }?.let { w ->
            liste += BereichErgebnis(Bereich.REGIERUNG, w.values.average(), w.map { (k, v) -> Zutat(Art.WGI, v, kennung = k) })
        }
        zusatz?.sicherheit?.let { si ->
            val pvAbzug = zusatz.wgi["PV"].takeIf { zusatz.wgi.size < 3 }
            liste += sicherheitBereich(si, pvAbzug)
        }
        return liste
    }

    // Codes of all countries with any IMF number (without the world)
    fun laender(d: Imf.Datensatz): Set<String> =
        d.werte.values.flatMapTo(HashSet()) { it.keys } + d.ersatz.values.flatMap { it.keys } - Imf.WELT

    // States of the ranking: 193 members of the United Nations plus Taiwan, Kosovo, Palestine and the Vatican (alpha-3 as in the
    // map). All other entries (Hong Kong, Macau, Bermuda, Puerto Rico, Greenland, ...) count as territories.
    val STAATEN: Set<String> = (
        "AFG ALB DZA AND AGO ATG ARG ARM AUS AUT AZE BHS BHR BGD BRB BLR BEL BLZ BEN BTN BOL BIH BWA BRA BRN BGR BFA BDI CPV KHM CMR " +
            "CAN CAF TCD CHL CHN COL COM COG COD CRI CIV HRV CUB CYP CZE DNK DJI DMA DOM ECU EGY SLV GNQ ERI EST SWZ ETH FJI FIN FRA " +
            "GAB GMB GEO DEU GHA GRC GRD GTM GIN GNB GUY HTI HND HUN ISL IND IDN IRN IRQ IRL ISR ITA JAM JPN JOR KAZ KEN KIR PRK KOR " +
            "KWT KGZ LAO LVA LBN LSO LBR LBY LIE LTU LUX MDG MWI MYS MDV MLI MLT MHL MRT MUS MEX FSM MDA MCO MNG MNE MAR MOZ MMR NAM " +
            "NRU NPL NLD NZL NIC NER NGA MKD NOR OMN PAK PLW PAN PNG PRY PER PHL POL PRT QAT ROU RUS RWA KNA LCA VCT WSM SMR STP SAU " +
            "SEN SRB SYC SLE SGP SVK SVN SLB SOM ZAF SSD ESP LKA SDN SUR SWE CHE SYR TJK TZA THA TLS TGO TON TTO TUN TUR TKM TUV UGA " +
            "UKR ARE GBR USA URY UZB VUT VEN VNM YEM ZMB ZWE TWN KOS PSE VAT"
        ).split(" ").toSet()

    // IMF codes of Kosovo and West Bank/Gaza
    private val STAAT_IWF = setOf("UVK", "WBG")

    fun istStaat(code: String): Boolean = code in STAATEN || code in STAAT_IWF

    fun nurStaaten(rangliste: List<GlobusEbenen.Rang>): List<GlobusEbenen.Rang> = rangliste.filter { istStaat(it.code) }

    // All countries with a result, best first (on a tie by code so that the order stays stable).
    fun rangliste(d: Imf.Datensatz, codes: Collection<String>, jahr: Int, zusatz: Map<String, Zusatz>): List<GlobusEbenen.Rang> =
        codes.distinct().mapNotNull { c -> rechnen(d, c, jahr, zusatz[c])?.let { GlobusEbenen.Rang(c, it.punkte) } }
            .sortedWith(compareByDescending<GlobusEbenen.Rang> { it.wert }.thenBy { it.code })

    // Place (from 1) of a country in the ranking; null if it has no points
    fun platz(rangliste: List<GlobusEbenen.Rang>, code: String): Int? =
        rangliste.indexOfFirst { it.code == code }.takeIf { it >= 0 }?.plus(1)

    // Additional numbers from the loaded sources. lebenserwartung and wgi per country (alpha-3); sicherheit only with loaded
    // conflict and sanctions data.
    fun zusatz(
        lebenserwartung: Double?, wgi: Map<String, Double>, konflikt: Int?, sanktionenEu: Int?, sanktionenUs: Int?, reise: Int?,
        konfliktAusland: Int = 0,
    ): Zusatz = Zusatz(
        lebenserwartung, wgi,
        if (konflikt != null && sanktionenEu != null && sanktionenUs != null) Sicherheit(konflikt, sanktionenEu, sanktionenUs, reise ?: 0, konfliktAusland) else null,
    )
}
