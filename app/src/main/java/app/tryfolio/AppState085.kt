package app.tryfolio

import app.tryfolio.data.AssetType
import app.tryfolio.data.DepotVerwaltung085
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.DepotDurchschau085
import app.tryfolio.engine.EtfAnbieterBestand
import app.tryfolio.engine.EtfZwillinge
import app.tryfolio.engine.NportBestand
import app.tryfolio.engine.SpeicherVerwaltung085
import app.tryfolio.i18n.Ausbau085Texte
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.Plattform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.time.LocalDate

// Extensions to AppState for the 0.85 expansion features (own file for clean separation).

fun AppState.isLargeFetchAllowed(): Boolean =
    !settingsFlow.value.nurWlan || Plattform.isWifi()

// Loads the complete holdings for all ETFs in the portfolio (or in the holdings passed in)
// (directly from the provider iShares/SPDR/Invesco/Amundi or via the US twin or N-PORT)
// and computes the real overall look-through across ETFs and individual stocks.
suspend fun AppState.portfolioLookThrough085(
    positionen: List<ValuedPosition> = valuation.value.positions,
): DepotDurchschau085.Ergebnis = multiLookThrough085(listOf(positionen)).first()

// Several versions of the portfolio (e.g. before and after an order) with the same loaded ETF holdings: the holdings lists
// are fetched once for all ETFs of all versions, computed per version.
suspend fun AppState.multiLookThrough085(
    varianten: List<List<ValuedPosition>>,
): List<DepotDurchschau085.Ergebnis> = withContext(Dispatchers.Default) {
    val positionen = if (varianten.size == 1) varianten[0] else varianten.flatten().distinctBy { it.position.key }
    val katalog = withContext(Dispatchers.IO) { runCatching { Catalog.get() }.getOrNull() }
    val stammNachSymbol = HashMap<String, DepotDurchschau085.Stamm>()
    val stammNachIsin = HashMap<String, DepotDurchschau085.Stamm>()
    val firmen = companies.value
    katalog?.aktien?.forEach { a ->
        val isin = isinFor(a.s).ifBlank { firmen[a.s]?.isin.orEmpty() }
        val st = DepotDurchschau085.Stamm(
            symbol = a.s,
            name = a.n,
            isin = isin,
            land = a.c,
            branche = a.i,
        )
        stammNachSymbol[a.s] = st
        isin.takeIf { EtfAnbieterBestand.looksLikeIsin(it) }?.let { stammNachIsin[it.uppercase()] = st }
    }
    katalog?.etfs?.forEach { e ->
        val st = DepotDurchschau085.Stamm(symbol = e.s, name = e.n, isin = e.isin)
        stammNachSymbol.putIfAbsent(e.s, st)
    }

    val etfs = positionen.filter { it.position.derivative == null && it.value > 0.0 && Symbols.typeOf(it.position.symbol) == AssetType.ETF }
    val erlaubterAbruf = isLargeFetchAllowed()
    val etfBestaende = HashMap<String, List<NportBestand.Position>>()

    if (erlaubterAbruf && etfs.isNotEmpty()) {
        val geladen = coroutineScope {
            etfs.map { vp ->
                async(Dispatchers.IO) {
                    val sym = vp.position.symbol
                    val katEtf = katalog?.etfs?.firstOrNull { it.s == sym }
                    val isin = katEtf?.isin?.ifBlank { null } ?: firmen[sym]?.isin.orEmpty()
                    val name = katEtf?.n ?: vp.position.name
                    val katAnbieter = katEtf?.a.orEmpty()
                    val liste = try {
                        if (NportBestand.usTicker(sym)) {
                            market.nportBestand(sym, name)?.positionen
                        } else {
                            val vomAnbieter = if (EtfAnbieterBestand.looksLikeIsin(isin)) {
                                market.etfProviderHoldings(isin, name, katAnbieter)?.positionen
                            } else null
                            vomAnbieter ?: EtfZwillinge.findMatch(isin, sym)?.let { z ->
                                market.nportBestand(z.ticker, "")?.positionen
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    sym to liste.orEmpty()
                }
            }.awaitAll()
        }
        for ((sym, pos) in geladen) {
            if (pos.isNotEmpty()) etfBestaende[sym] = pos
        }
    }

    val laenderPaar = runCatching { etfCountries(positionen) }.getOrNull()
    // Direct positions and ETF constituents should get the same key: the ISIN of the direct positions from the app's master
    // data (not only from opened companies), the constituents without a known ISIN via their name in the catalog (without a network fetch)
    val isinNachSymbol = HashMap<String, String>()
    for (vp in positionen) {
        if (vp.position.derivative != null) continue
        val sym = vp.position.symbol
        isinFor(sym).takeIf { EtfAnbieterBestand.looksLikeIsin(it) }?.let { isinNachSymbol[sym] = it.uppercase() }
    }
    val namenNachSymbol = if (katalog == null || etfBestaende.isEmpty()) emptyMap() else {
        val namen = etfBestaende.values.flatMap { l -> l.map { it.name } }
        mapNamesToSymbols(namen, katalog.aktien)
    }
    varianten.map { fassung ->
        DepotDurchschau085.calculate(
            positionen = fassung,
            etfBestaende = etfBestaende,
            stammNachSymbol = stammNachSymbol,
            stammNachIsin = stammNachIsin,
            etfLaender = laenderPaar?.first.orEmpty(),
            namenNachSymbol = namenNachSymbol,
            isinNachSymbol = isinNachSymbol,
        )
    }
}

suspend fun AppState.storageUsage085(): List<SpeicherVerwaltung085.Stand> =
    withContext(Dispatchers.IO) { SpeicherVerwaltung085.measureUp(store.ordner) }

suspend fun AppState.clearStorage085(kategorie: SpeicherVerwaltung085.Kategorie? = null): Long =
    withContext(Dispatchers.IO) { SpeicherVerwaltung085.clearAll(store.ordner, kategorie).also { app.tryfolio.market.Kursspur.reloadIntent() } }

suspend fun AppState.createPortfolio085(name: String, startgeld: Double): DepotVerwaltung085.Eintrag? {
    if (store.gesperrt.value) { showToast(Ausbau085Texte.t("depot.gesperrt")); return null }
    val neu = store.createPortfolio(name, startgeld, wechseln = true)
    if (neu == null) { showToast(Ausbau085Texte.t("depot.fehler")); return null }
    portfolioSwitched()
    showToast(Ausbau085Texte.t("depot.angelegt", neu.name))
    return neu
}

suspend fun AppState.switchPortfolio085(id: String): Boolean {
    if (store.gesperrt.value) { showToast(Ausbau085Texte.t("depot.gesperrt")); return false }
    val name = store.depotVerzeichnis.value.eintraege.firstOrNull { it.id == id }?.name ?: return false
    val ok = store.switchPortfolio(id)
    if (ok) {
        portfolioSwitched()
        showToast(Ausbau085Texte.t("depot.gewechselt", name))
    } else showToast(Ausbau085Texte.t("depot.fehler"))
    return ok
}

suspend fun AppState.renamePortfolio085(id: String, neuerName: String): Boolean =
    store.renamePortfolio(id, neuerName)

suspend fun AppState.deletePortfolio085(id: String): Boolean {
    if (store.gesperrt.value) { showToast(Ausbau085Texte.t("depot.gesperrt")); return false }
    val warAktiv = store.depotVerzeichnis.value.aktiv == id
    val ok = store.deletePortfolio(id)
    if (ok) {
        if (warAktiv) portfolioSwitched()
        showToast(Ausbau085Texte.t("depot.geloescht"))
    } else showToast(Ausbau085Texte.t("depot.fehler"))
    return ok
}
