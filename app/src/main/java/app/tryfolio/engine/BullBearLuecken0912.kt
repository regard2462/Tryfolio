package app.tryfolio.engine

import app.tryfolio.data.Candle

// [0912, points 23 to 27 from IDEEN-088] Bear points that so far were missing from the balance because they rested on only a single number
// (beta, P/E from 50, last quarter). Example Umicore: 5 points for, 0 against, although valuation was red, balance sheet yellow and the price
// was below the 200-day line. The inputs come from the same computations as the rows of the security page (the traffic lights are
// the same functions there), this file only decides whether they become a point. Pure computation without network; if an input is
// missing, there is no point.
object BullBearLuecken {

    // Volatility from this value in percent per year (standard deviation of daily returns, annualized). Market about 15 to 20 %,
    // Umicore 46 %. Applies only if the balance has no beta point (from 1.5).
    const val VOLA_AB = 40.0

    // Margin and profit decline
    const val MARGE_DUENN_BIS = 5.0
    const val GEWINN_SCHWUND_AB = 5.0
    const val SCHWUND_SCHRITTE = 2

    // Balance sheet light: yellow counts half, red in full
    const val BILANZ_GELB_FAKTOR = 0.5

    // Valuation light red next to a low forward P/E counts half: both statements concern the price
    const val BEWERTUNG_NIEDRIG_FAKTOR = 0.5

    // Reasons of the balance sheet light as a bit mask for the text
    const val G_PIOTROSKI_MITTEL = 1
    const val G_ALTMAN_GRAU = 2
    const val G_SCHULDEN = 4
    const val G_BANK = 8
    const val G_PIOTROSKI_SCHWACH = 16
    const val G_ALTMAN_GEFAEHRDET = 32

    // Price below the 200-day line (percent, positive) and whether the overall direction of the indicators is rather falling or falling
    data class Trend(val unter200: Double, val fallend: Boolean)

    // Growth per year priced into the price (reverse DCF, percent) and the comparison growth: past or expected (percent, null
    // without). ausserhalb: solution at the edge of the search range (more than 150 % per year). Only set when the light of the row Valuation is red.
    data class Bewertung(val steckt: Double, val ausserhalb: Boolean, val vergleich: Double?, val vergleichIstBisher: Boolean)

    // The page's balance sheet light yellow (rot = false) or red, plus the reasons (bit mask G_...)
    data class Bilanz(val rot: Boolean, val gruende: Int)

    // Net margin of the last year and average earnings change per year over the years of the page (both percent),
    // schritte: number of year steps in which earnings fell; spanne: years from the first to the last year of the series
    data class Marge(val marge: Double, val gewinnProJahr: Double, val schritte: Int, val spanne: Int)

    // All inputs, null = unknown
    data class Eingabe(
        val vola: Double? = null,
        val bewertung: Bewertung? = null,
        val bilanz: Bilanz? = null,
        val trend: Trend? = null,
        val marge: Marge? = null,
        // [0912, point 1] ATM program, variable conversion, authorized shares (from filings and reports at the SEC)
        val vertraege: VerwaesserungText.Vertraege? = null,
    )

    // ------------------------------------------------------------ Inputs from prices and annual figures

    // Volatility from the last good 250 daily prices, as in the export of a stock (ExportRechnung.schwankungProzent); null with too few prices
    fun volaPercent(kerzen: List<Candle>): Double? =
        ExportRechnung.volatilityPercent(kerzen.filter { it.close > 0.0 && it.close.isFinite() }.takeLast(253), krypto = false)?.takeIf { it.isFinite() }

    // Distance of the last price below the 200-day average (percent) and direction of the indicators. unter200 null if the price is above the
    // line or the series is too short.
    fun trend(unter200Abstand: Double?, wort: Gesamtrichtung.Wort?): Trend? {
        val a = unter200Abstand?.takeIf { it.isFinite() && it < 0.0 } ?: return null
        val w = wort ?: return null
        return Trend(-a, w == Gesamtrichtung.Wort.EHER_FALLEND || w == Gesamtrichtung.Wort.FALLEND)
    }

    // Margin and earnings development from the years of the page (oldest first, pairs of revenue and net income). Like the row Valuation,
    // the growth counts from the first to the last year (ReverseDcf.bisher); null without positive starting and ending earnings or without revenue.
    fun marginOf(jahre: List<Pair<Double, Double>>): Marge? {
        if (jahre.size < SCHWUND_SCHRITTE + 1) return null
        val wachstum = ReverseDcf.pastGrowth(jahre.map { it.second }) ?: return null
        val letzt = jahre.last()
        if (!(letzt.first > 0.0) || !letzt.first.isFinite() || !letzt.second.isFinite()) return null
        val gesunken = jahre.map { it.second }.zipWithNext().count { (a, b) -> b < a }
        return Marge(letzt.second / letzt.first * 100.0, wachstum, gesunken, jahre.size - 1)
    }

    // ------------------------------------------------------------ Points

    // New points in addition to the existing metrics: duplications with existing points are dropped or count less.
    fun pointsOf(f: BullBear.Fakten, vorhanden: Set<BullBear.Kennzahl>, bilanzgeschaeft: Boolean): List<BullBear.Punkt> {
        val e = f.luecken ?: return emptyList()
        val aus = ArrayList<BullBear.Punkt>()
        fun k(kz: BullBear.Kennzahl, faktor: Double, vararg w: Double) {
            aus += BullBear.Punkt(kz.seite, kennzahl = kz, werte = w.toList(), faktor = faktor)
        }
        // 23: own volatility if the beta point is missing (often no beta for European values)
        e.vola?.takeIf { it >= VOLA_AB && BullBear.Kennzahl.SCHWANKUNG !in vorhanden }?.let { k(BullBear.Kennzahl.SCHWANKUNG_EIGEN, 1.0, it) }
        // 24: valuation light red; a P/E from 50 already reports the same expensiveness, a low forward P/E half contradicts it
        e.bewertung?.takeIf { !bilanzgeschaeft && BullBear.Kennzahl.BEWERTUNG_HOCH !in vorhanden }?.let { b ->
            val faktor = if (BullBear.Kennzahl.BEWERTUNG_NIEDRIG in vorhanden) BEWERTUNG_NIEDRIG_FAKTOR else 1.0
            val art = if (b.vergleich == null) 0.0 else if (b.vergleichIstBisher) 1.0 else 2.0
            k(BullBear.Kennzahl.BEWERTUNG_ROT, faktor, b.steckt, if (b.ausserhalb) 1.0 else 0.0, b.vergleich ?: 0.0, art)
        }
        // 25: balance sheet light yellow or red if no individual balance sheet point (Altman, Beneish, Piotroski) is there yet
        e.bilanz?.takeIf {
            BullBear.Kennzahl.BILANZ_GEFAEHRDET !in vorhanden && BullBear.Kennzahl.BILANZ_AUFFAELLIG !in vorhanden &&
                BullBear.Kennzahl.PIOTROSKI_SCHWACH !in vorhanden
        }?.let { b -> k(BullBear.Kennzahl.BILANZ_AMPEL, if (b.rot) 1.0 else BILANZ_GELB_FAKTOR, if (b.rot) 1.0 else 0.0, b.gruende.toDouble()) }
        // 26: price below the 200-day line and indicators together rather falling
        e.trend?.takeIf { it.fallend && it.unter200 > 0.0 }?.let { k(BullBear.Kennzahl.TREND_ABWAERTS, 1.0, it.unter200) }
        // 27: thin margin and profit falling over several years; a loss has its own point, banks have no net margin
        e.marge?.takeIf { !bilanzgeschaeft && BullBear.Kennzahl.VERLUST !in vorhanden }?.let { m ->
            if (m.marge > 0.0 && m.marge <= MARGE_DUENN_BIS && m.gewinnProJahr <= -GEWINN_SCHWUND_AB && m.schritte >= SCHWUND_SCHRITTE)
                k(BullBear.Kennzahl.MARGE_SCHRUMPFT, 1.0, m.marge, m.gewinnProJahr, m.spanne.toDouble())
        }
        // 1: dilution through contracts (ATM, variable conversion price, authorized shares almost issued); counts half if the share count has already
        // risen (VERWAESSERUNG), and not for banks
        e.vertraege?.takeIf { !it.leer && !bilanzgeschaeft }?.let { v ->
            k(BullBear.Kennzahl.VERWAESSERUNG_VERTRAG, if (BullBear.Kennzahl.VERWAESSERUNG in vorhanden) 0.5 else 1.0, v.maske.toDouble(), v.atmBetrag, v.genehmigtAnteil)
        }
        return aus
    }
}
