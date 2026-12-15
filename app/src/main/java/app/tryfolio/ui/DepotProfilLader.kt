package app.tryfolio.ui

import app.tryfolio.kapitalUmfeld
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
import app.tryfolio.market.ohneAbbruch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

// Laden und Rechnen fuer das Depot-Profil in Analytics (engine/DepotProfil.kt). Je Wert werden Profil, Jahresabschluesse,
// Kurskennzahlen und Dividenden aus den Abrufen der App geholt (sie halten ihre eigenen Zwischenspeicher) und zu den
// Eingaben der Einzelpruefungen zusammengesetzt; die Eingaben ohne das Ergebnis der Position bleiben sechs Stunden hier.
// Alles laeuft abseits des Hauptfadens.

internal class Teil<T>(val fertig: Boolean, val wert: T?)

internal object DepotProfilLader {

    private const val GUELTIG_MS = 6 * 3_600_000L
    private const val DAY = 86_400_000L
    private val eingaben = ConcurrentHashMap<String, Pair<Long, DepotProfil.Eingabe>>()

    // Depotweite Angaben: die Werte fuer den Depot-Check, die Positionen dazu in gleicher Reihenfolge und die Streuung
    internal class Basis(
        val positionen: List<ValuedPosition>, val werte: List<DepotCheck.Wert>,
        val streuung: Map<Pruefung, DepotProfil.Depotweit>, val kachel: DepotProfil.StreuKachel?,
    )

    // Streuung des Depots ohne Abruf der Kennzahlen: Depot-Check-Befunde, effektive Laenderzahl und die Kachel
    suspend fun basis(state: AppState, valuation: Valuation): Basis? {
        val positionen = valuation.positions.filter { it.value > 0 || it.position.verkauft }
        if (positionen.isEmpty()) return null
        val quotes = state.quotes.value
        val items = valuation.positions.filter { it.value > 0 }
        val etfAlles = ohneAbbruch { state.etfLaender(items) }.getOrNull()
        val etfLand = etfAlles?.first ?: emptyMap()
        val werte = positionen.map { vp ->
            val s = vp.position.symbol
            val typ = Symbols.typeOf(s)
            DepotCheck.Wert(
                name = positionsName(vp.position),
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
        val befunde = DepotCheck.pruefen(
            werte, 0.0, 0.0, 0.0, 0, 0, heim = Regionen.heimWaehrung(), mitKonto = false, etf = { s -> etfLand[s] },
        )
        // Effektive Laenderzahl wie auf der Seite Streuung (Aktien nach Taetigkeitsland, ETFs nach den Laendern ihres Index)
        val effektiv = laenderBilanz(state, items, etfAlles?.first)?.effektiv
        return Basis(positionen, werte, DepotProfil.streuung(werte, befunde, effektiv), DepotProfil.streuKachel(werte))
    }

    // Laenderverteilung des Depots wie auf der Seite Streuung (Aktien nach Taetigkeitsland, ETFs nach den Laendern ihres
    // Index); null ohne Positionen oder ohne Laenderdaten. Gemeinsam fuer das Profil und die Laenderregel des Depot-Checks.
    suspend fun laenderBilanz(state: AppState, items: List<ValuedPosition>, etfLaender: Map<String, Map<String, Double>>?): DepotStreuung.Bilanz? {
        if (items.isEmpty()) return null
        val katalog = withContext(Dispatchers.IO) { Catalog.get() }
        val herkunft = ohneAbbruch { state.depotHerkunft(items) }.getOrNull() ?: emptyMap()
        val etfFun: ((String) -> Map<String, Double>?)? = etfLaender?.let { m -> { s: String -> m[s] } }
        return withContext(Dispatchers.Default) {
            val sitz = katalogLaender(katalog)
            val anteile = DepotStreuung.anteile(
                items.map { Triple(it.position.symbol, it.value, etfLaender?.containsKey(it.position.symbol) == true || Symbols.typeOf(it.position.symbol) == AssetType.ETF) },
                { s -> herkunft[s]?.land ?: sitz[s] },
                etfFun,
            )
            DepotStreuung.bilanz(anteile, emptyMap(), Regionen.aktuell)
        }
    }

    // Das Profil: Eingaben je Wert holen (hoechstens vier gleichzeitig), nach Depotanteil gewichten und auswerten
    suspend fun profil(state: AppState, valuation: Valuation, basis: Basis): DepotProfil.Profil {
        val symbole = basis.positionen.filter { !it.position.isDerivative && it.value > 0 }.map { it.position.symbol }.distinct()
            .filter { Symbols.typeOf(it).let { t -> t == AssetType.STOCK || t == AssetType.ETF || t == AssetType.CRYPTO || t == AssetType.INDEX } }
        val sperre = Semaphore(4)
        val fx = state.market.fxKurse.value
        val je = coroutineScope {
            symbole.map { s -> async { sperre.withPermit { s to eingabeGeladen(state, s, fx) } } }.awaitAll()
        }.toMap()
        return withContext(Dispatchers.Default) {
            val summe = basis.positionen.sumOf { abs(it.value) }
            val posten = basis.positionen.map { vp ->
                val e = (if (vp.position.isDerivative) null else je[vp.position.symbol]) ?: DepotProfil.Eingabe()
                DepotProfil.Posten(
                    vp.key, positionsName(vp.position), if (vp.position.isDerivative) "" else vp.position.symbol,
                    if (summe > 0) abs(vp.value) / summe else 0.0,
                    DepotProfil.pruefungen(e.copy(ergebnisSeitKauf = vp.profitPct)),
                )
            }
            DepotProfil.auswerten(posten, basis.streuung)
        }
    }

    private suspend fun eingabeGeladen(state: AppState, symbol: String, fx: Map<String, Double>): DepotProfil.Eingabe {
        val jetzt = System.currentTimeMillis()
        eingaben[symbol]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return it.second }
        val typ = Symbols.typeOf(symbol)
        val aktie = typ == AssetType.STOCK
        val mitProfil = aktie || typ == AssetType.ETF
        val quote = state.quotes.value[symbol]
        val p = if (mitProfil) ohneAbbruch { state.profileFor(symbol) }.getOrNull() else null
        val jahre = if (aktie) ohneAbbruch { state.jahresabschluesse(symbol) }.getOrNull().orEmpty() else emptyList()
        val kz = ohneAbbruch { state.aktienkennzahlen(symbol, p?.country?.takeIf { it.isNotBlank() }) }.getOrNull()?.first
        val div = if (mitProfil && p != null) ohneAbbruch { state.dividendenVerlauf(symbol) }.getOrNull() else null
        val branche = if (aktie && p != null) ohneAbbruch { branchenKgv(state, symbol) }.getOrNull() else null
        // [0.90] Kapitalkosten der Bank-Ampel aus dem zentralen Satz (Zins nach Handelswaehrung, Praemie, Beta, Laenderpraemie)
        val bankKosten = if (aktie && p != null && Bewertungsblick.bilanzgeschaeft(p.industry)) {
            ohneAbbruch { state.kapitalUmfeld(quote?.nativeCurrency.orEmpty()) }.getOrNull()?.let { u ->
                app.tryfolio.engine.Kapitalkosten.satz(u.zins.wert, u.zins.quelle, p.beta.takeIf { it != 0.0 }, u.erp, laenderPraemieFuer(p.country)).eigenkapital
            }
        } else null
        val e = withContext(Dispatchers.Default) { profilEingabe(typ, p, jahre, kz, div, quote, fx, branche, bankKosten) }
        // Ohne jeden Abruf nicht merken, damit der naechste Aufruf es noch einmal versucht
        if (p != null || kz != null) eingaben[symbol] = jetzt to e
        return e
    }

    // Eingaben der Einzelpruefungen aus den Daten eines Werts; reine Rechnung. Was zur Art des Werts nicht passt (Bilanz
    // bei einem ETF) oder fehlt, bleibt null und gilt als nicht geprueft.
    internal fun profilEingabe(
        typ: AssetType, p: MarketApi.Profile?, jahre: List<Qualitaet.Jahr>, kz: Aktienkennzahlen.Ergebnis?,
        div: List<MarketApi.DividendEvent>?, quote: Quote?, fx: Map<String, Double>, brancheKgv: Double?, bankKosten: Double? = null,
    ): DepotProfil.Eingabe {
        var e = DepotProfil.Eingabe(
            rendite1 = kz?.rendite1, rendite5 = kz?.rendite5, rendite10 = kz?.rendite10,
            maxRueckgang = kz?.maxRueckgang, unterHochTage = kz?.laengsterRueckgangTage,
        )
        if (p == null) return e
        val aktie = typ == AssetType.STOCK
        // Einkommen: Aktien und ETFs
        run {
            val dw = DividendenUeberblick.werte(div.orEmpty(), p.dividendYield, p.payoutRatio, p.exDividendDate, p.dividendDate, quote?.price ?: 0.0)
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

        val bank = Qualitaet.ausgenommen(p.sector, p.industry)
        val kgvHeute = Bewertungsblick.kgv(p.trailingPe, quote?.peRatio)
        val kgv = kgvHeute ?: p.forwardPe.takeIf { it > 0 } ?: if (p.eps < 0) -1.0 else null
        val gewinne = jahre.takeLast(5).mapNotNull { it.nettogewinn }.let { aus -> if (aus.size >= FairesKgv.MIN_JAHRE) aus else p.yearly.map { it.earnings } }
        val fair = if (bank) null else FairesKgv.berechne(gewinne, null, p.profitMargin.takeIf { it != 0.0 }, p.returnOnEquity.takeIf { it != 0.0 })
        val eingepreist = if (Bewertungsblick.bilanzgeschaeft(p.industry)) Bewertungsblick.bankBewertung(p.priceToBook, p.returnOnEquity, p.beta.takeIf { it != 0.0 }, bankKosten)?.ampel
        else bewertungslage(p, quote, brancheKgv)?.bewertung?.ampel
        val kap = if (jahre.isNotEmpty()) kapitalAus(jahre, p, quote, fx) else null
        val letztes = jahre.lastOrNull()
        val ekQuote = Bewertungsblick.ekQuote(letztes?.bilanzsumme, letztes?.verbindlichkeiten)
            ?: if (p.totalAssets > 0 && p.equity > 0 && p.equity < p.totalAssets) p.equity / p.totalAssets * 100.0 else null
        val (f, z) = if (jahre.isNotEmpty()) qualitaetAus(jahre, p, quote, fx) else (null to null)
        val y = p.yearly
        val jetzt = y.lastOrNull()
        val vor = y.getOrNull(y.size - 2)
        val beide = jetzt != null && vor != null && jetzt.revenue > 0 && vor.revenue > 0
        e = e.copy(
            bank = bank,
            kgv = kgv, fairAbstand = fair?.let { FairesKgv.abstand(kgvHeute, it.fair) }, eingepreist = eingepreist,
            peg = p.mehr.peg.takeIf { it > 0 && it < 20 }, ownerRendite = kap?.ownerRendite,
            kurszielPotenzial = if (p.targetPrice > 0 && p.currentPrice > 0) (p.targetPrice / p.currentPrice - 1.0) * 100.0 else null,
            umsatzWachstum = if (beide) Bewertungsblick.veraenderung(jetzt!!.revenue, vor!!.revenue) else null,
            gewinnWachstum = if (beide) Bewertungsblick.veraenderung(Widerspruch.jahreswert(jetzt!!.earnings), Widerspruch.jahreswert(vor!!.earnings)) else null,
            gewinnErwartet = p.mehr.gewinnWachstumFolgejahr.takeIf { it != 0.0 },
            umsatzErwartet = p.mehr.umsatzWachstumFolgejahr.takeIf { it != 0.0 },
            revision = p.quartal?.let { Levermann.revision(it.gewinnJetzt, it.gewinnVor30) },
            gewinnJeJahr = ReverseDcf.bisher(y.map { it.earnings }),
            piotroski = if (bank) null else f?.let { Qualitaet.stufe(it) }, altman = z?.zone,
            bankBilanz = if (bank) Bewertungsblick.bankBilanz(p.mehr.gesamtkapitalRendite.takeIf { it != 0.0 }, ekQuote)?.ampel else null,
            zinsdeckung = kap?.zinsdeckung, roic = kap?.roic, ekQuote = ekQuote,
            ownerEarnings = if (bank || letztes == null) null else Kapitalkennzahlen.freierCashflow(letztes),
        )
        return e
    }

    // Schwankung und Abstand vom Hoechststand aus der einflussbereinigten Depotkurve (ohne Ein- und Auszahlungen)
    suspend fun risiko(state: AppState): DepotProfil.RisikoKachel? {
        val jahr = ohneAbbruch { state.portfolioSeries(Range.Y1) }.getOrNull()?.candles?.map { it.t to it.close }.orEmpty()
        if (jahr.size < 2) return null
        val gesamt = ohneAbbruch { state.portfolioSeries(Range.MAX) }.getOrNull()?.candles?.map { it.t to it.close }.orEmpty()
        return withContext(Dispatchers.Default) { DepotProfil.risikoKachel(jahr, gesamt.ifEmpty { jahr }) }
    }

    // Erwartete Dividenden der naechsten zwoelf Monate (brutto) wie im Dividendenkalender, dazu die erhaltenen der letzten
    // zwoelf Monate (brutto), wenn das Depot so alt ist
    suspend fun dividenden(state: AppState, valuation: Valuation, account: Account): DepotProfil.DivKachel? {
        val bestand = valuation.positions.filter {
            !it.position.isDerivative && Symbols.typeOf(it.position.symbol).let { t -> t == AssetType.STOCK || t == AssetType.ETF }
        }
        if (bestand.isEmpty()) return null
        val sperre = Semaphore(4)
        val quellen = coroutineScope {
            bestand.map { vp -> async { sperre.withPermit { dividendenQuelle(state, vp.key, vp.position.name, vp.position.symbol, vp.qty) } } }.awaitAll()
        }
        val jetzt = System.currentTimeMillis()
        val seit = jetzt - 365L * DAY
        val erster = account.transactions.minOfOrNull { it.ts }
        val erhalten = if (erster != null && erster <= seit)
            account.transactions.filter { it.type == TxType.DIVIDEND && it.ts >= seit }.sumOf { it.amount + it.tax } else null
        return withContext(Dispatchers.Default) { DepotProfil.divKachel(PortfolioTools.expectedDividends(quellen, jetzt), erhalten) }
    }
}
