package app.tryfolio.ui

import app.tryfolio.capitalEnvironment
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote
import app.tryfolio.data.Range
import app.tryfolio.data.TxType
import app.tryfolio.data.ValuedPosition
import app.tryfolio.data.Valuation
import app.tryfolio.engine.Aktienkennzahlen
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.DepotCheck
import app.tryfolio.engine.DepotProfil
import app.tryfolio.engine.DepotProfil.Pruefung
import app.tryfolio.engine.DepotStreuung
import app.tryfolio.engine.DividendenUeberblick
import app.tryfolio.engine.FairesKgv
import app.tryfolio.engine.Kapitalkennzahlen
import app.tryfolio.engine.Levermann
import app.tryfolio.engine.PortfolioTools
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Regionen
import app.tryfolio.engine.ReverseDcf
import app.tryfolio.engine.Widerspruch
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

// Loading and calculating for the portfolio profile in analytics (engine/DepotProfil.kt). Per security profile, annual statements,
// price metrics and dividends are fetched from the app's fetches (they keep their own caches) and assembled into the
// inputs of the individual checks; the inputs without the position's result stay here for six hours.
// Everything runs off the main thread.

internal class Teil<T>(val fertig: Boolean, val wert: T?)

internal object DepotProfilLader {

    private const val GUELTIG_MS = 6 * 3_600_000L
    private const val DAY = 86_400_000L
    private val eingaben = ConcurrentHashMap<String, Pair<Long, DepotProfil.Eingabe>>()

    // Portfolio-wide data: the values for the portfolio check, the positions for it in the same order and the diversification
    internal class Basis(
        val positionen: List<ValuedPosition>, val werte: List<DepotCheck.Wert>,
        val streuung: Map<Pruefung, DepotProfil.Depotweit>, val kachel: DepotProfil.StreuKachel?,
    )

    // Portfolio diversification without fetching the metrics: portfolio check findings, effective number of countries and the tile
    suspend fun basisOf(state: AppState, valuation: Valuation): Basis? {
        val positionen = valuation.positions.filter { it.value > 0 || it.position.verkauft }
        if (positionen.isEmpty()) return null
        val quotes = state.quotes.value
        val items = valuation.positions.filter { it.value > 0 }
        val etfAlles = rethrowCancellation { state.etfCountries(items) }.getOrNull()
        val etfLand = etfAlles?.first ?: emptyMap()
        val werte = positionen.map { vp ->
            val s = vp.position.symbol
            val typ = Symbols.typeOf(s)
            DepotCheck.Wert(
                name = positionDisplayName(vp.position),
                wert = abs(vp.value),
                art = when {
                    vp.position.isDerivative -> DepotCheck.Art.DERIVAT
                    typ == AssetType.ETF -> DepotCheck.Art.ETF
                    typ == AssetType.CRYPTO -> DepotCheck.Art.KRYPTO
                    typ == AssetType.STOCK -> DepotCheck.Art.AKTIE
                    else -> DepotCheck.Art.SONST
                },
                waehrung = quotes[s]?.nativeCurrency?.takeIf { it.isNotBlank() } ?: Symbols.find(s)?.currency ?: "EUR",
                branche = Catalog.industryOf(s)?.let { S.industryName(it) } ?: Symbols.find(s)?.sector?.takeIf { it.isNotBlank() }?.let { S.sectorName(it) },
                ergebnisProzent = vp.profitPct,
                symbol = if (vp.position.isDerivative) "" else s,
            )
        }
        val befunde = DepotCheck.verify(
            werte, 0.0, 0.0, 0.0, 0, 0, heim = Regionen.homeCurrency(), mitKonto = false, etf = { s -> etfLand[s] },
        )
        // Effective number of countries as on the diversification page (stocks by country of operation, ETFs by the countries of their index)
        val effektiv = countryBreakdown(state, items, etfAlles?.first)?.effektiv
        return Basis(positionen, werte, DepotProfil.dispersionOf(werte, befunde, effektiv), DepotProfil.spreadTile(werte))
    }

    // Country distribution of the portfolio as on the diversification page (stocks by country of operation, ETFs by the countries of their
    // index); null without positions or without country data. Shared by the profile and the country rule of the portfolio check.
    suspend fun countryBreakdown(state: AppState, items: List<ValuedPosition>, etfLaender: Map<String, Map<String, Double>>?): DepotStreuung.Bilanz? {
        if (items.isEmpty()) return null
        val katalog = withContext(Dispatchers.IO) { Catalog.get() }
        val herkunft = rethrowCancellation { state.portfolioOrigin(items) }.getOrNull() ?: emptyMap()
        val etfFun: ((String) -> Map<String, Double>?)? = etfLaender?.let { m -> { s: String -> m[s] } }
        return withContext(Dispatchers.Default) {
            val sitz = catalogCountries(katalog)
            val anteile = DepotStreuung.sharesOf(
                items.map { Triple(it.position.symbol, it.value, etfLaender?.containsKey(it.position.symbol) == true || Symbols.typeOf(it.position.symbol) == AssetType.ETF) },
                { s -> herkunft[s]?.land ?: sitz[s] },
                etfFun,
            )
            DepotStreuung.balanceOf(anteile, emptyMap(), Regionen.aktuell)
        }
    }

    // The profile: fetch inputs per security (at most four at a time), weight by portfolio share and evaluate
    suspend fun profileOf(state: AppState, valuation: Valuation, basis: Basis): DepotProfil.Profil {
        val symbole = basis.positionen.filter { !it.position.isDerivative && it.value > 0 }.map { it.position.symbol }.distinct()
            .filter { Symbols.typeOf(it).let { t -> t == AssetType.STOCK || t == AssetType.ETF || t == AssetType.CRYPTO || t == AssetType.INDEX } }
        val sperre = Semaphore(4)
        val fx = state.market.fxKurse.value
        val je = coroutineScope {
            symbole.map { s -> async { sperre.withPermit { s to loadProfileInput(state, s, fx) } } }.awaitAll()
        }.toMap()
        return withContext(Dispatchers.Default) {
            val summe = basis.positionen.sumOf { abs(it.value) }
            val posten = basis.positionen.map { vp ->
                val e = (if (vp.position.isDerivative) null else je[vp.position.symbol]) ?: DepotProfil.Eingabe()
                DepotProfil.Posten(
                    vp.key, positionDisplayName(vp.position), if (vp.position.isDerivative) "" else vp.position.symbol,
                    if (summe > 0) abs(vp.value) / summe else 0.0,
                    DepotProfil.profileChecks(e.copy(ergebnisSeitKauf = vp.profitPct)),
                )
            }
            DepotProfil.evaluate(posten, basis.streuung)
        }
    }

    private suspend fun loadProfileInput(state: AppState, symbol: String, fx: Map<String, Double>): DepotProfil.Eingabe {
        val jetzt = System.currentTimeMillis()
        eingaben[symbol]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return it.second }
        val typ = Symbols.typeOf(symbol)
        val aktie = typ == AssetType.STOCK
        val mitProfil = aktie || typ == AssetType.ETF
        val quote = state.quotes.value[symbol]
        val p = if (mitProfil) rethrowCancellation { state.profileFor(symbol) }.getOrNull() else null
        val jahre = if (aktie) rethrowCancellation { state.annualStatements(symbol) }.getOrNull().orEmpty() else emptyList()
        val kz = rethrowCancellation { state.stockMetrics(symbol, p?.country?.takeIf { it.isNotBlank() }) }.getOrNull()?.first
        val div = if (mitProfil && p != null) rethrowCancellation { state.dividendPastPayments(symbol) }.getOrNull() else null
        val branche = if (aktie && p != null) rethrowCancellation { sectorPe(state, symbol) }.getOrNull() else null
        // [0.90] Cost of capital of the bank traffic light from the central rate (interest by trading currency, premium, beta, country premium)
        val bankKosten = if (aktie && p != null && Bewertungsblick.isBalanceSheetBusiness(p.industry)) {
            rethrowCancellation { state.capitalEnvironment(quote?.nativeCurrency.orEmpty()) }.getOrNull()?.let { u ->
                app.tryfolio.engine.Kapitalkosten.sentenceOrRate(u.zins.wert, u.zins.quelle, p.beta.takeIf { it != 0.0 }, u.erp, countryPremiumFor(p.country)).eigenkapital
            }
        } else null
        val e = withContext(Dispatchers.Default) { profileInput(typ, p, jahre, kz, div, quote, fx, branche, bankKosten) }
        // Do not memoize without any fetch so that the next call tries again
        if (p != null || kz != null) eingaben[symbol] = jetzt to e
        return e
    }

    // Inputs of the individual checks from a security's data; pure calculation. What does not fit the security type (balance sheet
    // for an ETF) or is missing stays null and counts as not checked.
    internal fun profileInput(
        typ: AssetType, p: MarketApi.Profile?, jahre: List<Qualitaet.Jahr>, kz: Aktienkennzahlen.Ergebnis?,
        div: List<MarketApi.DividendEvent>?, quote: Quote?, fx: Map<String, Double>, brancheKgv: Double?, bankKosten: Double? = null,
    ): DepotProfil.Eingabe {
        var e = DepotProfil.Eingabe(
            rendite1 = kz?.rendite1, rendite5 = kz?.rendite5, rendite10 = kz?.rendite10,
            maxRueckgang = kz?.maxRueckgang, unterHochTage = kz?.laengsterRueckgangTage,
        )
        if (p == null) return e
        val aktie = typ == AssetType.STOCK
        // Income: stocks and ETFs
        run {
            val dw = DividendenUeberblick.valuesOf(div.orEmpty(), p.dividendYield, p.payoutRatio, p.exDividendDate, p.dividendDate, quote?.price ?: 0.0)
            val zahlt: Boolean? = when {
                p.dividendYield > 0 || dw != null -> true
                div == null -> null
                else -> false
            }
            val voll = dw?.jahre.orEmpty()
            val letzte = voll.lastOrNull()
            val davor = voll.getOrNull(voll.size - 2)
            val nichtGekuerzt = if (letzte != null && davor != null && letzte.first == davor.first + 1) letzte.second >= davor.second * 0.999 else null
            e = e.copy(
                zahlt = zahlt,
                dividendeRendite = dw?.rendite ?: p.dividendYield.takeIf { it > 0 },
                ausschuettung = if (aktie) p.payoutRatio.takeIf { it > 0 } else null,
                jahreErhoeht = dw?.jahreErhoeht, wachstum5 = dw?.wachstum5 ?: dw?.wachstum, nichtGekuerzt = nichtGekuerzt,
            )
        }
        if (!aktie) return e

        val bank = Qualitaet.isExcludedByTemplate(p.sector, p.industry)
        val kgvHeute = Bewertungsblick.priceEarningsOrNull(p.trailingPe, quote?.peRatio)
        val kgv = kgvHeute ?: p.forwardPe.takeIf { it > 0 } ?: if (p.eps < 0) -1.0 else null
        val gewinne = jahre.takeLast(5).mapNotNull { it.nettogewinn }.let { aus -> if (aus.size >= FairesKgv.MIN_JAHRE) aus else p.yearly.map { it.earnings } }
        val fair = if (bank) null else FairesKgv.computeFrom(gewinne, null, p.profitMargin.takeIf { it != 0.0 }, p.returnOnEquity.takeIf { it != 0.0 })
        val eingepreist = if (Bewertungsblick.isBalanceSheetBusiness(p.industry)) Bewertungsblick.bankValuation(p.priceToBook, p.returnOnEquity, p.beta.takeIf { it != 0.0 }, bankKosten)?.ampel
        else assessValuation(p, quote, brancheKgv)?.bewertung?.ampel
        val kap = if (jahre.isNotEmpty()) capitalMetricsFrom(jahre, p, quote, fx) else null
        val letztes = jahre.lastOrNull()
        val ekQuote = Bewertungsblick.equityRatio(letztes?.bilanzsumme, letztes?.verbindlichkeiten)
            ?: if (p.totalAssets > 0 && p.equity > 0 && p.equity < p.totalAssets) p.equity / p.totalAssets * 100.0 else null
        val (f, z) = if (jahre.isNotEmpty()) qualityFrom(jahre, p, quote, fx) else (null to null)
        val y = p.yearly
        val jetzt = y.lastOrNull()
        val vor = y.getOrNull(y.size - 2)
        val beide = jetzt != null && vor != null && jetzt.revenue > 0 && vor.revenue > 0
        e = e.copy(
            bank = bank,
            kgv = kgv, fairAbstand = fair?.let { FairesKgv.gapOf(kgvHeute, it.fair) }, eingepreist = eingepreist,
            peg = p.mehr.peg.takeIf { it > 0 && it < 20 }, ownerRendite = kap?.ownerRendite,
            kurszielPotenzial = if (p.targetPrice > 0 && p.currentPrice > 0) (p.targetPrice / p.currentPrice - 1.0) * 100.0 else null,
            umsatzWachstum = if (beide) Bewertungsblick.changeBetween(jetzt!!.revenue, vor!!.revenue) else null,
            gewinnWachstum = if (beide) Bewertungsblick.changeBetween(Widerspruch.positiveAnnualValue(jetzt!!.earnings), Widerspruch.positiveAnnualValue(vor!!.earnings)) else null,
            gewinnErwartet = p.mehr.gewinnWachstumFolgejahr.takeIf { it != 0.0 },
            umsatzErwartet = p.mehr.umsatzWachstumFolgejahr.takeIf { it != 0.0 },
            revision = p.quartal?.let { Levermann.revisionPercent(it.gewinnJetzt, it.gewinnVor30) },
            gewinnJeJahr = ReverseDcf.pastGrowth(y.map { it.earnings }),
            piotroski = if (bank) null else f?.let { Qualitaet.levelOf(it) }, altman = z?.zone,
            bankBilanz = if (bank) Bewertungsblick.bankBalanceSheet(p.mehr.gesamtkapitalRendite.takeIf { it != 0.0 }, ekQuote)?.ampel else null,
            zinsdeckung = kap?.zinsdeckung, roic = kap?.roic, ekQuote = ekQuote,
            ownerEarnings = if (bank || letztes == null) null else Kapitalkennzahlen.unleveredCashFlow(letztes),
        )
        return e
    }

    // Volatility and distance from the peak from the flow-adjusted portfolio curve (without deposits and withdrawals)
    suspend fun riskOf(state: AppState): DepotProfil.RisikoKachel? {
        val jahr = rethrowCancellation { state.portfolioSeries(Range.Y1) }.getOrNull()?.candles?.map { it.t to it.close }.orEmpty()
        if (jahr.size < 2) return null
        val gesamt = rethrowCancellation { state.portfolioSeries(Range.MAX) }.getOrNull()?.candles?.map { it.t to it.close }.orEmpty()
        return withContext(Dispatchers.Default) { DepotProfil.riskTile(jahr, gesamt.ifEmpty { jahr }) }
    }

    // Expected dividends of the next twelve months (gross) as in the dividend calendar, plus those received in the last
    // twelve months (gross) if the portfolio is that old
    suspend fun dividendsOf(state: AppState, valuation: Valuation, account: Account): DepotProfil.DivKachel? {
        val bestand = valuation.positions.filter {
            !it.position.isDerivative && Symbols.typeOf(it.position.symbol).let { t -> t == AssetType.STOCK || t == AssetType.ETF }
        }
        if (bestand.isEmpty()) return null
        val sperre = Semaphore(4)
        val quellen = coroutineScope {
            bestand.map { vp -> async { sperre.withPermit { dividendSource(state, vp.key, vp.position.name, vp.position.symbol, vp.qty) } } }.awaitAll()
        }
        val jetzt = System.currentTimeMillis()
        val seit = jetzt - 365L * DAY
        val erster = account.transactions.minOfOrNull { it.ts }
        val erhalten = if (erster != null && erster <= seit)
            account.transactions.filter { it.type == TxType.DIVIDEND && it.ts >= seit }.sumOf { it.amount + it.tax } else null
        return withContext(Dispatchers.Default) { DepotProfil.dividendTile(PortfolioTools.expectedDividends(quellen, jetzt), erhalten) }
    }
}
