package app.tryfolio.engine

import kotlin.math.roundToInt
import kotlin.math.sqrt

// Portfolio profile (0.80): six axes with six checks each, weighted by portfolio share. Each check is based on a
// calculation the app already has (source per check at the enum entry). Pure computation without fetch; loading and
// display are in ui/DepotProfilLader.kt and ui/DepotProfilKarte.kt.
//
// A check of a security is passed, failed or not checked (missing from the map). Missing data
// never count as failed: crypto has no metrics, banks have no Altman. In the portfolio a check is passed if at
// least half of the checked portfolio share passes it, and checked only if at least a quarter of the portfolio
// has data. Diversification is a property of the whole portfolio and comes from the portfolio check.
object DepotProfil {

    enum class Achse { BEWERTUNG, WACHSTUM, ENTWICKLUNG, GESUNDHEIT, EINKOMMEN, STREUUNG }

    // The 36 checks, six per axis in display order.
    enum class Pruefung(val achse: Achse) {
        // Valuation (Levermann, FairesKgv, Bewertungsblick and ReverseDcf, Aktienfinder, Kapitalkennzahlen)
        KGV(Achse.BEWERTUNG), FAIRES_KGV(Achse.BEWERTUNG), EINGEPREIST(Achse.BEWERTUNG), PEG(Achse.BEWERTUNG),
        OWNER_RENDITE(Achse.BEWERTUNG), KURSZIEL(Achse.BEWERTUNG),
        // Growth (Bewertungsblick.wachstum, Levermann, ReverseDcf.bisher)
        UMSATZ(Achse.WACHSTUM), GEWINN(Achse.WACHSTUM), GEWINN_ERWARTET(Achse.WACHSTUM), UMSATZ_ERWARTET(Achse.WACHSTUM),
        REVISION(Achse.WACHSTUM), GEWINN_JAHRE(Achse.WACHSTUM),
        // Performance so far (Aktienkennzahlen and the result of the position)
        RENDITE_1J(Achse.ENTWICKLUNG), RENDITE_5J(Achse.ENTWICKLUNG), RENDITE_10J(Achse.ENTWICKLUNG), RUECKGANG(Achse.ENTWICKLUNG),
        UNTER_HOCH(Achse.ENTWICKLUNG), ERGEBNIS_KAUF(Achse.ENTWICKLUNG),
        // Financial health (Qualitaet, Bewertungsblick.bankBilanz, Kapitalkennzahlen, Levermann)
        BILANZ(Achse.GESUNDHEIT), ALTMAN(Achse.GESUNDHEIT), ZINSDECKUNG(Achse.GESUNDHEIT), ROIC(Achse.GESUNDHEIT),
        EK_QUOTE(Achse.GESUNDHEIT), CASHFLOW(Achse.GESUNDHEIT),
        // Income (DividendenUeberblick and the stock's profile)
        ZAHLT(Achse.EINKOMMEN), DIV_RENDITE(Achse.EINKOMMEN), AUSSCHUETTUNG(Achse.EINKOMMEN), ERHOEHT(Achse.EINKOMMEN),
        WACHSTUM5(Achse.EINKOMMEN), NICHT_GEKUERZT(Achse.EINKOMMEN),
        // Diversification (DepotCheck, DepotStreuung)
        GROESSTE(Achse.STREUUNG), ANZAHL(Achse.STREUUNG), BRANCHE(Achse.STREUUNG), LAENDER(Achse.STREUUNG),
        WAEHRUNG(Achse.STREUUNG), RISIKOANTEIL(Achse.STREUUNG),
    }

    const val PRUEFUNGEN_JE_ACHSE = 6

    // In the portfolio: from this checked share of the portfolio a check counts, and this share of it must pass it.
    const val MIN_GEPRUEFT = 0.25
    const val MEHRHEIT = 0.5

    // Thresholds the app already uses elsewhere are there (Levermann, Bewertungsblick, DepotCheck). Here only
    // the limits that did not exist yet.
    const val OWNER_RENDITE_MIN = 5.0         // Percent of the market capitalization
    const val UMSATZ_MIN = 3.0                // Percent, like Bewertungsblick.wachstum
    const val ZINSDECKUNG_MIN = 5.0
    const val DIVIDENDE_MIN = 2.0             // Percent dividend yield
    const val AUSSCHUETTUNG_MAX = 70.0        // Percent of earnings
    const val ERHOEHT_JAHRE = 3
    const val RUECKGANG_MAX = 0.5             // Fraction, like the deep losses in the portfolio check (50 percent)
    const val UNTER_HOCH_MAX_TAGE = 3 * 365L
    const val PEG_FAIR_PUNKTE = 50.0          // Aktienfinder.pegPoints: PEG 1 gives 50 points
    const val EFFEKTIV_LAENDER_MIN = 2.0      // like DepotStreuung.konzentration: below it highly concentrated

    // Data of a position for the individual checks; null means unknown. Percentages as percent (5,0 = 5 %),
    // the price returns as a fraction (0,08 = 8 %), as Aktienkennzahlen delivers them.
    data class Eingabe(
        val bank: Boolean = false,
        // Valuation
        val kgv: Double? = null, val fairAbstand: Double? = null, val eingepreist: Bewertungsblick.Ampel? = null,
        val peg: Double? = null, val ownerRendite: Double? = null, val kurszielPotenzial: Double? = null,
        // Growth
        val umsatzWachstum: Double? = null, val gewinnWachstum: Double? = null, val gewinnErwartet: Double? = null,
        val umsatzErwartet: Double? = null, val revision: Double? = null, val gewinnJeJahr: Double? = null,
        // Performance
        val rendite1: Double? = null, val rendite5: Double? = null, val rendite10: Double? = null,
        val maxRueckgang: Double? = null, val unterHochTage: Long? = null, val ergebnisSeitKauf: Double? = null,
        // Health
        val piotroski: Qualitaet.Stufe? = null, val bankBilanz: Bewertungsblick.Ampel? = null, val altman: Qualitaet.Zone? = null,
        val zinsdeckung: Double? = null, val roic: Double? = null, val ekQuote: Double? = null, val ownerEarnings: Double? = null,
        // Income: zahlt null = unknown; whoever pays nothing does not pass the dividend checks
        val zahlt: Boolean? = null, val dividendeRendite: Double? = null, val ausschuettung: Double? = null,
        val jahreErhoeht: Int? = null, val wachstum5: Double? = null, val nichtGekuerzt: Boolean? = null,
    )

    // Individual checks of a position without diversification. What is missing is not in the map.
    fun profileChecks(e: Eingabe): Map<Pruefung, Boolean> {
        val m = LinkedHashMap<Pruefung, Boolean>()
        fun s(p: Pruefung, v: Boolean?) { if (v != null) m[p] = v }

        // Valuation
        s(Pruefung.KGV, Levermann.pePoints(e.kgv)?.let { it >= 0 })
        s(Pruefung.FAIRES_KGV, FairesKgv.trafficLightOf(e.fairAbstand)?.let { it == Bewertungsblick.Ampel.GRUEN })
        s(Pruefung.EINGEPREIST, e.eingepreist?.let { it == Bewertungsblick.Ampel.GRUEN })
        s(Pruefung.PEG, e.peg?.takeIf { it > 0 && it.isFinite() }?.let { Aktienfinder.pegPoints(it) >= PEG_FAIR_PUNKTE })
        s(Pruefung.OWNER_RENDITE, e.ownerRendite?.takeIf { it.isFinite() }?.let { it >= OWNER_RENDITE_MIN })
        s(Pruefung.KURSZIEL, e.kurszielPotenzial?.takeIf { it.isFinite() }?.let { it > 0.0 })

        // Growth
        s(Pruefung.UMSATZ, e.umsatzWachstum?.takeIf { it.isFinite() }?.let { it > UMSATZ_MIN })
        s(Pruefung.GEWINN, e.gewinnWachstum?.takeIf { it.isFinite() }?.let { it > 0.0 })
        s(Pruefung.GEWINN_ERWARTET, e.gewinnErwartet?.takeIf { it.isFinite() }?.let { it > Levermann.SCHWELLE })
        s(Pruefung.UMSATZ_ERWARTET, e.umsatzErwartet?.takeIf { it.isFinite() }?.let { it > UMSATZ_MIN })
        s(Pruefung.REVISION, e.revision?.takeIf { it.isFinite() }?.let { it >= -Levermann.SCHWELLE })
        s(Pruefung.GEWINN_JAHRE, e.gewinnJeJahr?.takeIf { it.isFinite() }?.let { it >= Levermann.SCHWELLE })

        // Performance so far
        s(Pruefung.RENDITE_1J, e.rendite1?.takeIf { it.isFinite() }?.let { it > 0.0 })
        s(Pruefung.RENDITE_5J, e.rendite5?.takeIf { it.isFinite() }?.let { it >= Bewertungsblick.RENDITE / 100.0 })
        s(Pruefung.RENDITE_10J, e.rendite10?.takeIf { it.isFinite() }?.let { it >= Bewertungsblick.RENDITE / 100.0 })
        s(Pruefung.RUECKGANG, e.maxRueckgang?.takeIf { it.isFinite() }?.let { it > -RUECKGANG_MAX })
        s(Pruefung.UNTER_HOCH, e.unterHochTage?.let { it <= UNTER_HOCH_MAX_TAGE })
        s(Pruefung.ERGEBNIS_KAUF, e.ergebnisSeitKauf?.takeIf { it.isFinite() }?.let { it > 0.0 })

        // Financial health
        s(Pruefung.BILANZ, if (e.bank) e.bankBilanz?.let { it == Bewertungsblick.Ampel.GRUEN } else e.piotroski?.let { it == Qualitaet.Stufe.STARK })
        s(Pruefung.ALTMAN, e.altman?.let { it == Qualitaet.Zone.SICHER })
        s(Pruefung.ZINSDECKUNG, e.zinsdeckung?.takeIf { it.isFinite() }?.let { it >= ZINSDECKUNG_MIN })
        s(Pruefung.ROIC, e.roic?.takeIf { it.isFinite() }?.let { it >= Bewertungsblick.RENDITE })
        s(Pruefung.EK_QUOTE, e.ekQuote?.takeIf { it.isFinite() }?.let { it > if (e.bank) Levermann.EK_QUOTE_FINANZ_GUT else Levermann.EK_QUOTE_GUT })
        s(Pruefung.CASHFLOW, e.ownerEarnings?.takeIf { it.isFinite() }?.let { it > 0.0 })

        // Income
        s(Pruefung.ZAHLT, e.zahlt)
        if (e.zahlt == false) {
            // Whoever pays nothing has neither yield nor increases; payout ratio and cuts cannot be checked
            m[Pruefung.DIV_RENDITE] = false
            m[Pruefung.ERHOEHT] = false
            m[Pruefung.WACHSTUM5] = false
        } else {
            s(Pruefung.DIV_RENDITE, e.dividendeRendite?.takeIf { it.isFinite() }?.let { it >= DIVIDENDE_MIN })
            s(Pruefung.ERHOEHT, e.jahreErhoeht?.let { it >= ERHOEHT_JAHRE })
            s(Pruefung.WACHSTUM5, e.wachstum5?.takeIf { it.isFinite() }?.let { it > 0.0 })
            s(Pruefung.AUSSCHUETTUNG, e.ausschuettung?.takeIf { it.isFinite() && it > 0 }?.let { it <= AUSSCHUETTUNG_MAX })
            s(Pruefung.NICHT_GEKUERZT, e.nichtGekuerzt)
        }
        return m
    }

    // ---------------------------------------------------------------------------------------------- Diversification of the portfolio

    // Result of a check for the whole portfolio. erfuellt: share of the portfolio that keeps within the limit (0 to 1). wert,
    // wert2 and name give the measured quantity for the display.
    class Depotweit(
        val bestanden: Boolean, val erfuellt: Double, val wert: Double? = null, val wert2: Double? = null,
        val name: String = "", val schwach: List<Schwach> = emptyList(),
    )

    // The six diversification checks from the findings of the portfolio check (DepotCheck.pruefen) and the effective
    // number of countries (DepotStreuung.bilanz, null without country data). Broadly diversified ETFs count as diversified.
    fun dispersionOf(werte: List<DepotCheck.Wert>, befunde: List<DepotCheck.Befund>, effektiveLaender: Double?): Map<Pruefung, Depotweit> {
        val depot = werte.filter { it.wert > 0 && it.wert.isFinite() }
        val summe = depot.sumOf { it.wert }
        if (summe <= 0) return emptyMap()
        val aus = LinkedHashMap<Pruefung, Depotweit>()
        fun findingFor(r: DepotCheck.Regel) = befunde.firstOrNull { it.regel == r }
        fun weakestHoldings(l: List<DepotCheck.Wert>) = l.sortedByDescending { it.wert }.map { Schwach(it.name, it.symbol, it.wert / summe) }

        // Largest single position: good up to 10 percent (level GUT or HINWEIS)
        val gross = depot.filter { it.art != DepotCheck.Art.ETF && it.wert / summe > DepotCheck.POSITION_DEUTLICH }
        val g = findingFor(DepotCheck.Regel.GROESSTE)
        aus[Pruefung.GROESSTE] = Depotweit(
            bestanden = g == null || g.stufe == DepotCheck.Stufe.GUT || g.stufe == DepotCheck.Stufe.HINWEIS,
            erfuellt = (1.0 - gross.sumOf { it.wert } / summe).coerceIn(0.0, 1.0),
            wert = g?.anteil, name = g?.name.orEmpty(), schwach = weakestHoldings(gross),
        )

        // Number of single stocks or at least half in ETFs
        findingFor(DepotCheck.Regel.ANZAHL)?.let { b ->
            val ok = b.stufe == DepotCheck.Stufe.GUT
            aus[Pruefung.ANZAHL] = Depotweit(ok, if (ok) 1.0 else 0.0, b.anzahl.toDouble(), b.anteil)
        }

        // Largest industry among the stocks, measured against the whole portfolio
        findingFor(DepotCheck.Regel.BRANCHE)?.let { b ->
            val ok = b.stufe == DepotCheck.Stufe.GUT
            val in_ = depot.filter { it.art == DepotCheck.Art.AKTIE && it.branche == b.name }
            aus[Pruefung.BRANCHE] = Depotweit(ok, if (ok) 1.0 else 0.0, b.anteil, name = b.name, schwach = if (ok) emptyList() else weakestHoldings(in_))
        }

        // Countries: effective number of countries
        effektiveLaender?.takeIf { it.isFinite() && it > 0 }?.let { eff ->
            val ok = eff >= EFFEKTIV_LAENDER_MIN
            aus[Pruefung.LAENDER] = Depotweit(ok, if (ok) 1.0 else 0.0, eff)
        }

        // Currency
        findingFor(DepotCheck.Regel.WAEHRUNG)?.let { b ->
            val ok = b.stufe == DepotCheck.Stufe.GUT
            aus[Pruefung.WAEHRUNG] = Depotweit(ok, if (ok) 1.0 else 0.0, b.anteil)
        }

        // Leveraged products and crypto at most 10 percent each
        val hebel = findingFor(DepotCheck.Regel.HEBEL)
        val krypto = findingFor(DepotCheck.Regel.KRYPTO)
        val ok = (hebel?.stufe ?: DepotCheck.Stufe.GUT) == DepotCheck.Stufe.GUT && (krypto?.stufe ?: DepotCheck.Stufe.GUT) == DepotCheck.Stufe.GUT
        val anteil = (hebel?.anteil ?: 0.0) + (krypto?.anteil ?: 0.0)
        aus[Pruefung.RISIKOANTEIL] = Depotweit(
            ok, (1.0 - anteil).coerceIn(0.0, 1.0), anteil,
            schwach = if (ok) emptyList() else weakestHoldings(depot.filter { it.art == DepotCheck.Art.DERIVAT || it.art == DepotCheck.Art.KRYPTO }),
        )
        return aus
    }

    // ---------------------------------------------------------------------------------------------- Evaluation in the portfolio

    // A position with its share of the portfolio (the shares of all positions add up to 1; positions without metrics
    // are included with an empty map so that the checked share is right).
    class Posten(val key: String, val name: String, val symbol: String, val gewicht: Double, val ergebnis: Map<Pruefung, Boolean>)

    class Schwach(val name: String, val symbol: String, val gewicht: Double)

    // bestanden null: not checked. erfuellt and geprueft: shares of the whole portfolio (0 to 1).
    class PruefErgebnis(
        val pruefung: Pruefung, val bestanden: Boolean?, val erfuellt: Double, val geprueft: Double,
        val schwach: List<Schwach>, val depot: Depotweit? = null,
    ) {
        // Share of the checked portfolio that passes the check; null without a check
        val quote: Double? get() = if (geprueft > 0) (erfuellt / geprueft).coerceIn(0.0, 1.0) else null
    }

    class AchsenErgebnis(val achse: Achse, val pruefungen: List<PruefErgebnis>) {
        val punkte: Int get() = pruefungen.count { it.bestanden == true }
        val geprueftZahl: Int get() = pruefungen.count { it.bestanden != null }

        // Mean checked share of the six checks
        val anteilGeprueft: Double get() = if (pruefungen.isEmpty()) 0.0 else pruefungen.sumOf { it.geprueft } / pruefungen.size

        // Share of the checked portfolio that passes the checks of the axis; null without a checked portfolio
        val anteilErfuellt: Double? get() {
            val g = pruefungen.sumOf { it.geprueft }
            return if (g > 0) (pruefungen.sumOf { it.erfuellt } / g).coerceIn(0.0, 1.0) else null
        }

        // Radius in the radar chart (0 to 6): passed checks scaled up to six, unchecked ones are not counted
        val netz: Double get() = if (geprueftZahl == 0) 0.0 else punkte * PRUEFUNGEN_JE_ACHSE.toDouble() / geprueftZahl
    }

    class Profil(val achsen: List<AchsenErgebnis>) {
        val punkte: Int get() = achsen.sumOf { it.punkte }
        val geprueftZahl: Int get() = achsen.sumOf { it.geprueftZahl }
        val moeglich: Int get() = achsen.sumOf { it.pruefungen.size }
        fun axisFor(a: Achse): AchsenErgebnis = achsen.first { it.achse == a }
    }

    // Evaluates all checks. depotweit: results concerning the whole portfolio (streuung). If a check is missing there
    // and for all positions, it is not checked.
    fun evaluate(posten: List<Posten>, depotweit: Map<Pruefung, Depotweit> = emptyMap()): Profil {
        val gesamt = posten.sumOf { it.gewicht.coerceAtLeast(0.0) }
        val achsen = Achse.entries.map { a ->
            AchsenErgebnis(a, Pruefung.entries.filter { it.achse == a }.map { p -> evaluateCheck(p, posten, gesamt, depotweit[p]) })
        }
        return Profil(achsen)
    }

    private fun evaluateCheck(p: Pruefung, posten: List<Posten>, gesamt: Double, dw: Depotweit?): PruefErgebnis {
        if (dw != null) return PruefErgebnis(p, dw.bestanden, dw.erfuellt, 1.0, dw.schwach, dw)
        if (p.achse == Achse.STREUUNG || gesamt <= 0) return PruefErgebnis(p, null, 0.0, 0.0, emptyList())
        val gepr = posten.filter { it.ergebnis.containsKey(p) && it.gewicht > 0 }
        val g = gepr.sumOf { it.gewicht } / gesamt
        val erf = gepr.filter { it.ergebnis[p] == true }.sumOf { it.gewicht } / gesamt
        val bestanden = if (g < MIN_GEPRUEFT) null else erf / g >= MEHRHEIT
        val schwach = gepr.filter { it.ergebnis[p] == false }.sortedByDescending { it.gewicht }.map { Schwach(it.name, it.symbol, it.gewicht / gesamt) }
        return PruefErgebnis(p, bestanden, erf, g, schwach)
    }

    // ---------------------------------------------------------------------------------------------- Key statement

    // Strengths (from two thirds of the checked points) and weaknesses (up to one third), each ordered by distance.
    // Axes with fewer than three checked points are left out.
    const val KERN_MIN_GEPRUEFT = 3

    class Kern(val stark: List<Achse>, val schwach: List<Achse>)

    fun coreOf(p: Profil, maxStark: Int = 2, maxSchwach: Int = 2): Kern {
        val achsen = p.achsen.filter { it.geprueftZahl >= KERN_MIN_GEPRUEFT }
        fun shareOf(a: AchsenErgebnis) = a.punkte.toDouble() / a.geprueftZahl
        val stark = achsen.filter { shareOf(it) >= 2.0 / 3.0 - 1e-9 }.sortedByDescending { shareOf(it) }.take(maxStark).map { it.achse }
        val schwach = achsen.filter { shareOf(it) <= 1.0 / 3.0 + 1e-9 }.sortedBy { shareOf(it) }.take(maxSchwach).map { it.achse }
        return Kern(stark, schwach)
    }

    // ---------------------------------------------------------------------------------------------- Diversification tile

    enum class StreuStufe { BREIT, AUSGEWOGEN, KONZENTRIERT, SEHR_KONZENTRIERT }

    // Limits of the score like the colors of the Herfindahl diversification figure (AnteilsFarben.herfindahl): HHI below 1,500
    // green, up to 2,500 neutral, above that concentrated. Score = 100 times (1 minus HHI as a fraction).
    const val STREU_BREIT = 85
    const val STREU_AUSGEWOGEN = 75
    const val STREU_SEHR = 50

    // Score 0 to 100: 100 times (1 minus sum of the squared shares of the single positions). Broadly diversified ETFs do not
    // count as concentration (as in the portfolio check), leveraged products and crypto do. auffaellig: single positions above the
    // threshold of the significant weighting of the portfolio check (10 percent).
    class StreuKachel(val punkte: Int, val stufe: StreuStufe, val auffaellig: Int)

    fun spreadLevel(punkte: Int): StreuStufe = when {
        punkte >= STREU_BREIT -> StreuStufe.BREIT
        punkte >= STREU_AUSGEWOGEN -> StreuStufe.AUSGEWOGEN
        punkte >= STREU_SEHR -> StreuStufe.KONZENTRIERT
        else -> StreuStufe.SEHR_KONZENTRIERT
    }

    fun spreadTile(werte: List<DepotCheck.Wert>): StreuKachel? {
        val depot = werte.filter { it.wert > 0 && it.wert.isFinite() }
        val summe = depot.sumOf { it.wert }
        if (summe <= 0) return null
        val einzeln = depot.filter { it.art != DepotCheck.Art.ETF }
        val hhi = einzeln.sumOf { (it.wert / summe) * (it.wert / summe) }
        val punkte = ((1.0 - hhi) * 100.0).roundToInt().coerceIn(0, 100)
        val auffaellig = einzeln.count {
            val s = DepotCheck.positionLevel(it.wert / summe)
            s == DepotCheck.Stufe.ACHTUNG || s == DepotCheck.Stufe.KRITISCH
        }
        return StreuKachel(punkte, spreadLevel(punkte), auffaellig)
    }

    // ---------------------------------------------------------------------------------------------- Risk tile

    enum class RisikoStufe { NIEDRIG, MITTEL, HOCH, SEHR_HOCH }

    // Volatility per year in percent: below 10 low, up to 20 medium (world stock market), up to 30 high, above that very high.
    const val SCHWANKUNG_NIEDRIG = 10.0
    const val SCHWANKUNG_MITTEL = 20.0
    const val SCHWANKUNG_HOCH = 30.0

    fun riskLevel(prozent: Double): RisikoStufe = when {
        prozent < SCHWANKUNG_NIEDRIG -> RisikoStufe.NIEDRIG
        prozent < SCHWANKUNG_MITTEL -> RisikoStufe.MITTEL
        prozent < SCHWANKUNG_HOCH -> RisikoStufe.HOCH
        else -> RisikoStufe.SEHR_HOCH
    }

    // schwankung: standard deviation of the daily returns annualized in percent. abstandHoch: today's value against the
    // all-time high in percent (0 or negative).
    class RisikoKachel(val schwankung: Double, val stufe: RisikoStufe, val abstandHoch: Double)

    // jahr: portfolio curve of the last twelve months adjusted for cash flows (time, value), gesamt: the whole curve for the
    // all-time high. null for too short a series (Risiko.kennzahlen requires a good month of daily data).
    fun riskTile(jahr: List<Pair<Long, Double>>, gesamt: List<Pair<Long, Double>> = jahr): RisikoKachel? {
        val k = Risiko.metricsFor(jahr) ?: return null
        val r = Risiko.dailyReturns(jahr)
        if (r.size < 20) return null
        val m = r.average()
        val sd = sqrt(r.sumOf { (it - m) * (it - m) } / (r.size - 1))
        val schwankung = sd * sqrt(k.proJahr) * 100.0
        if (!schwankung.isFinite()) return null
        val abstand = RisikoDiagramme.underwaterSeries(gesamt).lastOrNull()?.second ?: 0.0
        return RisikoKachel(schwankung, riskLevel(schwankung), minOf(0.0, abstand))
    }

    // ---------------------------------------------------------------------------------------------- Dividends tile

    // One piece of the ring: position and expected dividend of the next twelve months (gross, euros). key empty: others.
    class DivSegment(val key: String, val name: String, val betrag: Double)

    // aenderung: expected sum against the received one of the last twelve months in percent; null without comparison.
    class DivKachel(val naechste: Double, val letzte: Double?, val aenderung: Double?, val segmente: List<DivSegment>)

    fun dividendTile(erwartet: List<PortfolioTools.ExpectedDividend>, erhalten: Double?, maxSegmente: Int = 6): DivKachel? {
        val summe = erwartet.sumOf { it.amount }
        if (!(summe >= 0.01) || !summe.isFinite()) return null
        val je = erwartet.groupBy { it.key }.map { (k, l) -> DivSegment(k, l.first().name, l.sumOf { it.amount }) }.sortedByDescending { it.betrag }
        val segmente = if (je.size > maxSegmente) je.take(maxSegmente - 1) + DivSegment("", "", je.drop(maxSegmente - 1).sumOf { it.betrag }) else je
        val letzte = erhalten?.takeIf { it > 0.005 && it.isFinite() }
        return DivKachel(summe, letzte, letzte?.let { (summe / it - 1.0) * 100.0 }, segmente)
    }
}
