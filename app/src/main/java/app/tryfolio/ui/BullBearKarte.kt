package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.houseCountertrend
import app.tryfolio.marketPowerFor
import app.tryfolio.capitalAllocation
import app.tryfolio.data.Quote
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.Derivatives
import app.tryfolio.i18n.S
import app.tryfolio.market.Leerpositionen
import app.tryfolio.market.MarketApi

// Opportunities and risks on a stock's page (since 5.7 as bull and bear case, since 5.92 with analysts, sentiment
// from options and short sales and details per tap): what speaks for and what against, from headlines
// (with tappable evidence) and metrics. How the balance calculates is behind the info icon.

// Details that a tap on a point opens.
internal enum class Detail { ANALYSTEN, INSIDER, LEER, OPTIONEN, BEWERTUNG, BILANZ, EREIGNISSE, KONGRESS, FDA, WARNZEICHEN }

// Where a point leads; null if a tap only shows the explanation.
private fun targetOf(pt: BullBear.Punkt): Detail? = when (pt.kennzahl) {
    BullBear.Kennzahl.INSIDER_KAUFEN, BullBear.Kennzahl.INSIDER_VERKAUFEN -> Detail.INSIDER
    BullBear.Kennzahl.LEERVERKAUF_HOCH -> Detail.LEER
    BullBear.Kennzahl.ANALYSTEN_POSITIV, BullBear.Kennzahl.ANALYSTEN_SKEPTISCH, BullBear.Kennzahl.ANALYSTEN_VERHALTEN,
    BullBear.Kennzahl.STUFEN_HOCH, BullBear.Kennzahl.STUFEN_AB, BullBear.Kennzahl.HAUS_GEGENLAUF_KAUFEN, BullBear.Kennzahl.HAUS_GEGENLAUF_VERKAUFEN -> Detail.ANALYSTEN
    BullBear.Kennzahl.BEWERTUNG_HOCH, BullBear.Kennzahl.BEWERTUNG_NIEDRIG, BullBear.Kennzahl.BEWERTUNG_ROT -> Detail.BEWERTUNG
    BullBear.Kennzahl.SCHULDEN, BullBear.Kennzahl.NETTOKASSE, BullBear.Kennzahl.BILANZ_GEFAEHRDET, BullBear.Kennzahl.BILANZ_AUFFAELLIG, BullBear.Kennzahl.PIOTROSKI_SCHWACH, BullBear.Kennzahl.BILANZ_AMPEL -> Detail.BILANZ
    BullBear.Kennzahl.UEBERTROFFEN, BullBear.Kennzahl.VERFEHLT -> Detail.EREIGNISSE
    BullBear.Kennzahl.KONGRESS_KAUFT, BullBear.Kennzahl.KONGRESS_VERKAUFT -> Detail.KONGRESS
    BullBear.Kennzahl.FDA_ZULASSUNG, BullBear.Kennzahl.FDA_RUECKRUF -> Detail.FDA
    BullBear.Kennzahl.WARNZEICHEN, BullBear.Kennzahl.VERWAESSERUNG, BullBear.Kennzahl.VERWAESSERUNG_VERTRAG -> Detail.WARNZEICHEN
    else -> if (pt.thema == BullBear.Thema.ABSTUFUNG) Detail.ANALYSTEN else null
}

// ISIN countries whose insider filings are in euros
private val EURO_LAENDER = setOf("DE", "NL", "FR", "AT", "IT", "ES", "BE", "FI", "IE", "PT", "LU")

// What the card's dialogs need from the loader: options data and level of the balance.
internal class ChancenDialogDaten(val optionen: MarketApi.OptionVolumes?, val waageStufe: Int?)

@Composable
private fun ReportDialogData(merker: SeitenMerker, daten: ChancenDialogDaten?) {
    val ziel = merker.zustand<ChancenDialogDaten?>("chancen/dialog") { null }
    SideEffect {
        val alt = ziel.value
        if (alt?.optionen !== daten?.optionen || alt?.waageStufe != daten?.waageStufe) ziel.value = daten
    }
}

// Loader of the card: fetches the states, calculates the points once (result in the page memo) and hands the rows as a model
// to the page's LazyColumn (opportunitiesSection). It draws nothing itself; dialogs and sheets are in OpportunityDialogs.
@Composable
internal fun OpportunitiesAndRisks(
    state: AppState, symbol: String, isin: String, quote: Quote?, profile: MarketApi.Profile?, news: List<MarketApi.NewsItem>,
    // Bull and bear case only for stocks
    aktie: Boolean,
    usWert: Boolean,
    // Options on US exchanges for this security
    mitOptionen: Boolean,
    seite: SeitenWaehrung,
    ziel: Geldanzeige,
    // [0.77] Congress and upgrades/downgrades from the same data as the signals row below the chart
    signale: SignaleStand? = null,
    merker: SeitenMerker,
    // [0.90] false as long as the insiders' network state is pending: insider points, cluster and balance wait instead of jumping with the intermediate state (rememberInsiderReady)
    insiderBereit: Boolean = true,
    onNews: (MarketApi.NewsItem) -> Unit,
) {
    // Only the states on the device, without a fetch: the cards with a fetch open only in the sheet
    LaunchedEffect(symbol, isin) {
        runCatching { state.secWithoutNetwork() }
        runCatching { state.loadBafin(netz = false) }
        if (isin.length == 12) {
            app.tryfolio.market.EuInsider.countryForIsin(isin)?.let { runCatching { state.loadEuInsiders(it, netz = false) } }
            Leerpositionen.countryForIsin(isin)?.let { runCatching { state.loadShortPositions(it, netz = false) } }
        }
    }
    // Annual statements for the balance's Altman and Beneish values
    var abschluesse by remembered<List<app.tryfolio.engine.Qualitaet.Jahr>?>(merker, "chancen/abschluesse") { null }
    LaunchedEffect(symbol, aktie) { if (aktie && abschluesse == null) abschluesse = runCatching { state.annualStatements(symbol) }.getOrNull() }
    var optionen by remembered<MarketApi.OptionVolumes?>(merker, "chancen/optionen") { null }
    // [0.88] Institutions against their own 13F holdings: first the memoized cases, then the fetch in the background (US stocks)
    var gegenlauf by remembered<List<app.tryfolio.engine.HausGegenlauf.Fall>>(merker, "chancen/gegenlauf") { app.tryfolio.cachedHouseCountertrend(symbol) }
    // [0.90] The balance waits for insiders, 13F counter-run and contracts (at most INSIDER_FRIST_MS) so that it does not flip after appearing
    var gegenlaufFertig by remembered(merker, "chancen/gegenlaufFertig") { !(aktie && usWert) }
    LaunchedEffect(symbol, aktie, usWert) {
        if (aktie && usWert) gegenlauf = runCatching { state.houseCountertrend(symbol, profile?.country) }.getOrDefault(gegenlauf)
        gegenlaufFertig = true
    }
    val vertraegeFertig = remembered(merker, "chancen/vertraegeFertig") { !(aktie && usWert) }
    val waageFrist = rememberDeadlineExpired("waage" to symbol, INSIDER_FRIST_MS)
    LaunchedEffect(symbol, mitOptionen, isin) { if (mitOptionen) optionen = runCatching { state.market.optionVolumes(symbol, isin) }.getOrNull() }
    val sec by state.sec.collectAsStateWithLifecycle()
    val bafin by state.bafin.collectAsStateWithLifecycle()
    val leer by state.leerpositionen.collectAsStateWithLifecycle()
    val fda by state.fda.collectAsStateWithLifecycle()
    val eu by state.euInsider.collectAsStateWithLifecycle()
    val welt by state.weltInsider.collectAsStateWithLifecycle()
    val achtkSchwer by app.tryfolio.market.AchtKAbruf.schwere.collectAsStateWithLifecycle()
    val secFormenStand by state.secFormen.collectAsStateWithLifecycle()
    val fxRaten by state.market.fxKurse.collectAsStateWithLifecycle()
    // [0912] Points 23 to 27: own volatility, valuation and balance sheet traffic light, trend, thin margin (inputs like the page's rows)
    val vertraege = rememberContracts(state, symbol, aktie, usWert, quote, achtkSchwer[symbol], merker, vertraegeFertig)
    val luecken = rememberGapInput(state, symbol, quote, profile, aktie, abschluesse, seite, fxRaten, merker, vertraege)
    val leerTitel = merker.computed("chancen/leerTitel", listOf(leer, isin)) { Leerpositionen.LAENDER.firstNotNullOfOrNull { leer[it]?.titel?.get(isin) } }
    // [0.88] Share count year over year (SEC, diluted): from storage; the companyfacts are only fetched if the company has registered new
    // securities (shelf, 424B5, Item 3.02), otherwise the balance costs no fetch
    var kapital by remember(symbol) { mutableStateOf<app.tryfolio.engine.Kapitalverwendung.Ergebnis?>(null) }
    LaunchedEffect(symbol, aktie, usWert, achtkSchwer[symbol]) {
        if (!aktie || !usWert) return@LaunchedEffect
        val erg = app.tryfolio.market.AchtKAbruf.remembered(symbol) ?: return@LaunchedEffect
        val meldungen = app.tryfolio.market.AchtK.capitalFilingCount(erg.warnzeichen, java.time.LocalDate.now(java.time.ZoneOffset.UTC))
        kapital = app.tryfolio.market.KapitalAbruf.remembered(erg.cik) ?: if (meldungen > 0) runCatching { state.capitalAllocation(symbol) }.getOrNull() else null
    }
    // The points run off the composition: when scrolling back the memoized result comes as long as the inputs are the same
    val punkte = merker.computed(
        "chancen/punkte",
        listOf(quote?.nativePrice, quote?.marketCap, fxRaten, profile, news, sec, bafin, leerTitel, fda, eu, welt, aktie, signale?.kongress, signale?.stufen, achtkSchwer[symbol], abschluesse, gegenlauf, kapital, luecken, insiderBereit),
    ) {
        if (!aktie) return@computed emptyList<BullBear.Punkt>()
        val fdaJetzt = fda[symbol]
        // Insider trend of the signals row: the same calculation, the same window (90 days)
        val insiderErgebnis = if (insiderBereit) insiderSignal(sec, bafin, eu, welt, symbol, isin) else null
        val insider = insiderErgebnis?.wert
        // Short sales as in the row below: US stocks against free float, otherwise the reported positions against share capital
        val leerUs = usWert && (profile?.mehr?.leerQuote ?: 0.0) > 0
        val p = profile
        // Market value in the currency of the statement numbers (cash, debt, cash flow are there)
        val marktwert = p?.let { marketCapInReportCurrency(it.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }, it, quote, fxRaten) } ?: 0.0
        // Altman only in the distress zone, Beneish only above the threshold (as in the Bilanz sheet)
        val letzterAbschluss = abschluesse?.lastOrNull()
        // [0.90] Manufacturer with a finance arm: no Altman Z (customer loans would count as industrial debt)
        val altmanZ = letzterAbschluss?.takeIf { !app.tryfolio.engine.Qualitaet.isFinancialSegment(p?.industry.orEmpty(), abschluesse.orEmpty()) }?.let { l -> app.tryfolio.engine.Qualitaet.modelVariant(p?.sector.orEmpty(), p?.industry.orEmpty())?.let { fa -> runCatching { app.tryfolio.engine.Qualitaet.altman(l, marktwert.takeIf { it > 0.0 }, fa) }.getOrNull() } }
            ?.takeIf { it.zone == app.tryfolio.engine.Qualitaet.Zone.GEFAEHRDET }?.z
        val beneishM = abschluesse?.takeIf { !app.tryfolio.engine.Qualitaet.isExcludedByTemplate(p?.sector.orEmpty(), p?.industry.orEmpty()) }?.let { runCatching { app.tryfolio.engine.Beneish.computeFrom(it) }.getOrNull() }?.takeIf { it.auffaellig }?.m
        val firmenStamm = app.tryfolio.market.Gleichwerte.stemOf(quote?.name?.ifBlank { null } ?: p?.longName ?: p?.shortName ?: symbol)
        val f = BullBear.Fakten(
            altman = altmanZ, beneish = beneishM,
            piotroski = abschluesse?.let { runCatching { app.tryfolio.engine.Qualitaet.piotroski(it) }.getOrNull() }?.takeIf { it.geprueft >= 6 }?.score,
            // The sum only where the filings are in USD or EUR (US stocks and euro countries); otherwise unknown
            insiderKauf = insiderErgebnis?.kaufBetrag?.takeIf { usWert || isin.take(2) in EURO_LAENDER },
            kurs = quote?.nativePrice ?: 0.0, kursziel = p?.targetPrice ?: 0.0, empfehlung = p?.recommendationMean ?: 0.0,
            // Yahoo values come in percent (MarketApi multiplies by 100), BullBear expects fractions
            analysten = p?.analystCount ?: 0, umsatzWachstum = (p?.revenueGrowth ?: 0.0) / 100, gewinnWachstum = (p?.earningsGrowth ?: 0.0) / 100,
            gewinnMarge = (p?.profitMargin ?: 0.0) / 100, kasse = p?.totalCash ?: 0.0, schulden = p?.totalDebt ?: 0.0,
            // [RM-16] Buybacks of the last statement relative to market capitalization, [RM-18] return on total assets of the last statement
            rueckkaufRendite = run {
                val l = abschluesse?.let { app.tryfolio.engine.Qualitaet.unitCorrected(it) }?.maxByOrNull { it.ende }
                val rk = l?.rueckkauf?.takeIf { it > 0.0 && it.isFinite() }
                if (rk != null && marktwert > 0.0) rk / marktwert else 0.0
            },
            roa = letzterAbschluss?.let { l ->
                val n = l.nettogewinn?.takeIf { it.isFinite() }
                val s = l.bilanzsumme?.takeIf { it > 0.0 && it.isFinite() }
                if (n != null && s != null) n / s else 0.0
            } ?: 0.0,
            freierCashflow = p?.freeCashflow ?: 0.0, marktwert = marktwert, kgv = quote?.peRatio ?: 0.0,
            kgvErwartet = p?.forwardPe ?: 0.0, beta = p?.beta ?: 0.0,
            // The same ratio as in the report: dividend per share divided by EPS if both are in one currency, otherwise the provider's number
            ausschuettung = run {
                val gleich = p != null && p.eps > 0.0 && (p.financialCurrency.isBlank() || p.financialCurrency == quote?.nativeCurrency)
                BullBear.payoutQuote((p?.payoutRatio ?: 0.0) / 100, if (gleich) p?.dividendRate ?: 0.0 else 0.0, if (gleich) p?.eps ?: 0.0 else 0.0)
            },
            zumHoch = quote?.takeIf { it.weekHigh52 > 0 && it.price > 0 }?.let { it.price / it.weekHigh52 } ?: 0.0,
            dividendenRendite = (p?.dividendYield ?: 0.0) / 100, eigenkapitalRendite = (p?.returnOnEquity ?: 0.0) / 100,
            branche = p?.sector.orEmpty(), industrie = p?.industry.orEmpty(),
            ergebnisse = p?.epsHistory.orEmpty().map { it.actual to it.estimate }, insider = insider,
            leerverkauf = if (leerUs) p?.mehr?.leerQuote else leerTitel?.summe, leerUs = leerUs,
            fdaZulassungen = fdaJetzt?.zulassungen?.count { it.art != app.tryfolio.market.Fda.Art.ANWENDUNG },
            fdaRueckrufe = fdaJetzt?.rueckrufe?.count { it.klasse == 1 },
            kongress = signale?.kongress?.let { it.kaeufe to it.verkaeufe }, stufen = signale?.stufen?.let { it.hoch to it.ab }, warnzeichen = achtkSchwer[symbol], hausGegenlauf = gegenlauf,
            luecken = luecken,
            warnThemen = BullBear.warningTopics(
                app.tryfolio.market.AchtKAbruf.remembered(symbol)?.warnzeichen.orEmpty()
                    .filter { app.tryfolio.market.AchtK.isSevere(it) && app.tryfolio.market.AchtK.countsMetric(it) }.map { it.art.name },
            ),
            aktienPlus = kapital?.let { app.tryfolio.engine.Kapitalverwendung.shareIncrease(it, java.time.LocalDate.now(java.time.ZoneOffset.UTC)) },
            kapitalMeldungen = app.tryfolio.market.AchtKAbruf.remembered(symbol)
                ?.let { app.tryfolio.market.AchtK.capitalFilingCount(it.warnzeichen, java.time.LocalDate.now(java.time.ZoneOffset.UTC)) } ?: 0,
                   stamm = firmenStamm,
            // [0.86] Currency, country and legal form of the company: filings of a company of the same name elsewhere do not count in the balance
            zuordnung = app.tryfolio.engine.NewsZuordnung.isInContext(quote?.name?.ifBlank { null } ?: p?.longName ?: p?.shortName ?: symbol, symbol, isin, listOf(quote?.nativeCurrency, p?.financialCurrency)),
        )
        val schlagzeilen = BullBear.aboutCompany(news.map { BullBear.Schlagzeile(it.title, it.published, it.id) }, symbol, firmenStamm)
        BullBear.evaluate(f, schlagzeilen, System.currentTimeMillis())
    }
    val analystenDa = profile?.let { it.targetPrice > 0 || it.recommendation.isNotBlank() } == true
    // Short sales in one row: US stocks from the Yahoo metrics, otherwise from the lists in Paris, Stockholm, London.
    // At the top the verdict in words, below it small the number and direction (5.94).
    val leerZeile: Pair<String, String>? = run {
        val m = profile?.mehr
        if (usWert && m != null && m.leerQuote > 0) {
            S.lvLevel(Bewertungsblick.shortInterestLevel(m.leerQuote, true)) to
                S.crShort(Fmt.pct(m.leerQuote, 2), Bewertungsblick.shortInterestTrend(m.leerAktien, m.leerAktienVormonat)?.ordinal, true)
        } else leerTitel?.let { t ->
            val vor = t.verlauf.getOrNull(t.verlauf.size - 5)?.s
            S.lvLevel(Bewertungsblick.shortInterestLevel(t.summe, false)) to
                S.crShort(Fmt.pct(t.summe, 2), Bewertungsblick.shortInterestTrend(t.summe, vor)?.ordinal, false)
        }
    }
    val o = optionen?.takeIf { it.total > 0 }
    // [0.88 wave 2] Signal cluster from the page's states, without its own fetch; does not count in the balance
    val leerStand: Pair<Int, Boolean>? = run {
        val m = profile?.mehr
        if (usWert && m != null && m.leerQuote > 0) Bewertungsblick.shortInterestLevel(m.leerQuote, true) to (Bewertungsblick.shortInterestTrend(m.leerAktien, m.leerAktienVormonat) == Bewertungsblick.Trend.FALLEND)
        else leerTitel?.let { t -> Bewertungsblick.shortInterestLevel(t.summe, false) to (Bewertungsblick.shortInterestTrend(t.summe, t.verlauf.getOrNull(t.verlauf.size - 5)?.s) == Bewertungsblick.Trend.FALLEND) }
    }
    val heuteTag = app.tryfolio.engine.Uhr.heute().toEpochDay()
    // Buybacks of the last statement relative to market capitalization, as in the balance
    val rueckkaufAnteil = run {
        val l = abschluesse?.let { app.tryfolio.engine.Qualitaet.unitCorrected(it) }?.maxByOrNull { it.ende }
        val rk = l?.rueckkauf?.takeIf { it > 0.0 && it.isFinite() }
        val mw = profile?.let { marketCapInReportCurrency(it.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }, it, quote, fxRaten) } ?: 0.0
        if (rk != null && mw > 0.0) rk / mw else 0.0
    }
    val haeufung = merker.computed("chancen/haeufung", listOf(sec, bafin, eu, welt, aktie, signale?.stufen, achtkSchwer[symbol], gegenlauf, leerStand, secFormenStand[symbol], isin, heuteTag, rueckkaufAnteil, insiderBereit)) {
        if (!aktie || !insiderBereit) null
        else app.tryfolio.engine.SignalHaeufung.calculateIt(
            clusterSignals(symbol, isin, sec, bafin, eu, welt, app.tryfolio.market.AchtKAbruf.remembered(symbol), signale?.stufen, secFormenStand[symbol], gegenlauf, leerStand?.first, leerStand?.second ?: false, heuteTag, rueckkaufAnteil),
            heuteTag,
        )
    }
    // The balance is only shown after the insiders' network state and, where present, the 13F counter-run and the contracts (otherwise it
    // jumped, and with it the thresholds of the valuation by models); the insiders' network state has its own deadline, the other fetches at
    // most until the same deadline expires
    val waageBereit = insiderBereit && ((gegenlaufFertig && vertraegeFertig.value) || waageFrist)
    val waageBereitMerker = merker.zustand<Boolean>(WAAGE_BEREIT_SCHLUESSEL) { false }
    SideEffect { if (waageBereitMerker.value != waageBereit) waageBereitMerker.value = waageBereit }
    // [0.90] If 13F counter-run and contracts arrive only after the deadline, the balance first shows the state without them and switches exactly once to the full state (stable afterwards), instead of flipping on each arrival
    val waageVoll = gegenlaufFertig && vertraegeFertig.value
    val waageLive = if (waageBereit) BullBear.balanceScale(punkte) else null
    var waageGezeigt by remembered<BullBear.Waage?>(merker, "chancen/waageGezeigt") { null }
    val waage = if (waageLive != null && (waageGezeigt == null || waageVoll)) waageLive else waageGezeigt
    SideEffect { if (waage != waageGezeigt) waageGezeigt = waage }
    // For the valuation by models and the export of the same page
    val waageMerker = merker.zustand<BullBear.Waage?>(WAAGE_SCHLUESSEL) { null }
    SideEffect { if (waageMerker.value != waage) waageMerker.value = waage }
    val marktmacht by androidx.compose.runtime.produceState<app.tryfolio.engine.Marktmacht.Ergebnis?>(null, symbol, aktie) {
        value = if (aktie) runCatching { state.marketPowerFor(symbol) }.getOrNull() else null
    }
    // Own option chains from an import: the options row is shown even without current options data
    val importStand by app.tryfolio.market.EigeneImporte.stand.collectAsStateWithLifecycle()
    val eigeneKetten = remember(symbol, importStand) { app.tryfolio.engine.ImportOptionen.hasEntry(symbol) }
    val leer0 = punkte.isEmpty() && !analystenDa && leerZeile == null && marktmacht?.stufe == null
    ReportDialogData(merker, if (leer0) null else ChancenDialogDaten(o, waage?.stufe?.ordinal))
    val modell = remember(punkte, waage, analystenDa, leerZeile, o, profile, quote, seite, ziel, news, symbol, usWert, leer0, marktmacht, eigeneKetten, haeufung) {
        if (leer0) null else opportunitiesModel(merker, punkte, waage, analystenDa, leerZeile, o, profile, quote, seite, ziel, news, onNews, marktmacht, eigeneKetten, haeufung)
    }
    ReportModel(merker, "chancen", modell)
}

// The card's rows as entries of the LazyColumn: header with info icon, analysts, sentiment, balance, then one row per point.
internal fun LazyListScope.opportunitiesSection(merker: SeitenMerker) {
    UnterkategorieScope(this).listSection(merker, "chancen")
}

private fun opportunitiesModel(
    merker: SeitenMerker, punkte: List<BullBear.Punkt>, waage: BullBear.Waage?, analystenDa: Boolean, leerZeile: Pair<String, String>?,
    o: MarketApi.OptionVolumes?, profile: MarketApi.Profile?, quote: Quote?, seite: SeitenWaehrung, ziel: Geldanzeige,
    news: List<MarketApi.NewsItem>, onNews: (MarketApi.NewsItem) -> Unit,
    marktmacht: app.tryfolio.engine.Marktmacht.Ergebnis? = null,
    eigeneKetten: Boolean = false,
    haeufung: app.tryfolio.engine.SignalHaeufung.Ergebnis? = null,
): ListenModell {
    val detail = merker.zustand<Detail?>("chancen/detail") { null }
    val info = merker.zustand("chancen/info") { false }
    val haeufungInfo = merker.zustand("chancen/haeufungInfo") { false }
    // Explanations of the points (5.95): hidden, a tap on the point shows or hides them, without an arrow
    val erklaert = merker.zustand("chancen/erklaert") { mutableStateMapOf<String, Boolean>() }.value
    val zeilen = ArrayList<ZeilenDaten>()
    if (analystenDa && profile != null) {
        zeilen.add(ZeilenDaten("analysten") {
            Column {
                Spacer(Modifier.height(8.dp))
                AnalystCard(profile, quote, seite) { detail.value = Detail.ANALYSTEN }
                Spacer(Modifier.height(6.dp))
            }
        })
    }
    // Sentiment on the stock: short sales in one row. Options are on the page in the Derivate section and do not feed into the balance.
    leerZeile?.let { (urteil, zahl) -> zeilen.add(ZeilenDaten("leer") { SentimentRow(S.bhLeer, urteil, null, unter = zahl) { detail.value = Detail.LEER } }) }
    // Balance: which side weighs more, as a bar; the explanatory sentence is behind the info icon
    waage?.let { w ->
        zeilen.add(ZeilenDaten("waage") {
            val signal = LocalSignal.current
            Column(Modifier.fillMaxWidth().clickable { info.value = true }.padding(horizontal = 20.dp, vertical = 8.dp)) {
                WrappingRow(Modifier.fillMaxWidth(), minAbstand = 12.dp) {
                    Text(S.bbWaage, style = smallHeadingStyle())
                    Text(S.bbLevel(w.stufe.ordinal), style = smallHeadingStyle(), color = trendColor(w.wert))
                }
                val plus = ((w.wert + 100) / 200f).coerceIn(0f, 1f)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).height(8.dp).clip(RoundedCornerShape(4.dp))) {
                    if (plus > 0f) Box(Modifier.weight(plus).fillMaxHeight().background(signal.up))
                    if (plus < 1f) Box(Modifier.weight(1f - plus).fillMaxHeight().background(signal.down))
                }
                if (w.duenn) Text(
                    app.tryfolio.i18n.Runde12Texte.t(if (w.anzahl == 1) "waage.duenn1" else "waage.duennN", w.anzahl.toString()),
                    style = MaterialTheme.typography.labelMedium, color = signal.warn, modifier = Modifier.padding(top = 2.dp),
                )
            }
        })
    }
    // [0.88 wave 2] Signal cluster: several independent sources within 30 days in the same direction, with a list
    haeufung?.let { h -> zeilen.add(ZeilenDaten("haeufung") { ClusterRow(h, haeufungInfo) }) }
    // [0.77] Company's market power from the statements in the stock finder's storage
    marktmacht?.takeIf { it.stufe != null }?.let { mm -> zeilen.add(ZeilenDaten("marktmacht") { MarketPowerRow(mm) }) }
    // Points that are already above as a card or row count in the balance but do not appear twice
    fun tradeDedupKey(pt: BullBear.Punkt): Boolean = when (pt.kennzahl) {
        BullBear.Kennzahl.ANALYSTEN_POSITIV, BullBear.Kennzahl.ANALYSTEN_SKEPTISCH, BullBear.Kennzahl.ANALYSTEN_VERHALTEN -> analystenDa
        BullBear.Kennzahl.LEERVERKAUF_HOCH -> leerZeile != null
        else -> false
    }
    val w = profile?.financialCurrency?.ifBlank { null } ?: quote?.nativeCurrency.orEmpty()
    fun moneyText(v: Double) = seite.compacted(v, w)
    fun text(pt: BullBear.Punkt): String = bullBearPointText(pt, quote?.nativeCurrency.orEmpty(), geld = ::moneyText)
    listOf(BullBear.Seite.BULL to S.bbDafuer, BullBear.Seite.BEAR to S.bbDagegen).forEach { (seiteBb, titel) ->
        // Heaviest points first, all visible; a tap on the point shows the explanation
        val sortiert = punkte.filter { it.seite == seiteBb && !tradeDedupKey(it) }.sortedByDescending { it.gewicht }
        if (sortiert.isEmpty()) return@forEach
        val bull = seiteBb == BullBear.Seite.BULL
        zeilen.add(ZeilenDaten(if (bull) "titel-dafuer" else "titel-dagegen") {
            val signal = LocalSignal.current
            Text(
                titel, style = smallHeadingStyle(), color = if (bull) signal.up else signal.down,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 2.dp),
            )
        })
        sortiert.forEachIndexed { i, pt ->
            zeilen.add(ZeilenDaten("pt-${if (bull) "d" else "g"}-$i-${pt.schluessel}") {
                val signal = LocalSignal.current
                val wohin = targetOf(pt)
                val warum = S.bbWhy(pt.schluessel).ifBlank { app.tryfolio.i18n.Gegenlauf0712Texte.reasonText(pt.schluessel) }
                // With an explanation a tap toggles it, the arrow on the right leads on; without an explanation the
                // whole row leads on
                val antippen: (() -> Unit)? = when {
                    warum.isNotBlank() -> { { erklaert[pt.schluessel] = erklaert[pt.schluessel] != true } }
                    wohin != null -> { { detail.value = wohin } }
                    else -> null
                }
                WithDivider(i > 0) {
                Row(
                    Modifier.fillMaxWidth().then(if (antippen != null) Modifier.clickable(onClick = antippen) else Modifier)
                        .heightIn(min = 40.dp).padding(start = 20.dp, end = if (wohin != null && warum.isNotBlank()) 8.dp else 20.dp, top = 4.dp, bottom = 4.dp),
                ) {
                    DirectionTriangle(if (bull) 1.0 else -1.0, Modifier.padding(top = 6.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(text(pt), style = MaterialTheme.typography.bodyMedium)
                        if (warum.isNotBlank() && erklaert[pt.schluessel] == true) Text(warum, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 2.dp))
                        pt.belege.forEach { b ->
                            val n = news.firstOrNull { it.id == b.id }
                            Text(
                                S.bhQuote(b.titel) + (if (b.zeit > 0) "  " + Fmt.relative(b.zeit) else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (n != null) signal.link else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp).then(if (n != null) Modifier.textClick(0.dp) { onNews(n) } else Modifier),
                            )
                        }
                    }
                    if (wohin != null) {
                        Spacer(Modifier.width(8.dp))
                        // Own tap area for the arrow if the rest of the row toggles the explanation
                        val pfeil = if (warum.isNotBlank()) Modifier.clip(CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button) { detail.value = wohin }.tradeDescription(S.more).padding(12.dp) else Modifier.padding(top = 4.dp)
                        ChevronRight(modifier = pfeil)
                    }
                }
                }
            })
        }
    }
    return ListenModell(
        titel = "", gross = true, kern = null, zeilen = zeilen, immerOffen = true,
        // Header like SectionHeader, tapping the heading explains the balance
        kopf = {
            Row(
                Modifier.fillMaxWidth()
                    .then(if (punkte.isNotEmpty()) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { info.value = true } else Modifier)
                    .padding(start = 20.dp, end = 8.dp).padding(top = 28.dp, bottom = 4.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(S.bwFuerUndWider, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
        },
    )
}

// Dialogs and sheets of the card, outside the list: they stay even if the rows scroll out of view.
@Composable
internal fun OpportunityDialogs(
    state: AppState, merker: SeitenMerker, symbol: String, isin: String, name: String, quote: Quote?, profile: MarketApi.Profile?,
    seite: SeitenWaehrung, usWert: Boolean, euInsider: Boolean,
    // Number of the signals' Congress row for the sheet behind the Congress point
    kongress: app.tryfolio.engine.Signale.Kongress? = null,
    onOpenRoute: (String) -> Unit,
) {
    var detail by merker.zustand<Detail?>("chancen/detail") { null }
    var info by merker.zustand("chancen/info") { false }
    val daten = merker.zustand<ChancenDialogDaten?>("chancen/dialog") { null }.value
    val o = daten?.optionen?.takeIf { it.total > 0 }
    if (info) {
        ValuationDetailSheet(S.bwFuerUndWider, name, { info = false }) {
            // [0.83] Profile card of the balance first, below it the situation and the weights
            AnalysisProfileSheet("bullbear", Modifier.padding(top = 4.dp), mitName = false)
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 14.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    daten?.waageStufe?.let { Text(S.bbBalanceSentence(it), style = MaterialTheme.typography.bodyMedium) }
                    // Weighting of the points as a small table
                    Column {
                        listOf(S.bbGewichtKopf).plus(S.bbGewichte).forEachIndexed { i, (gewicht, beispiele) ->
                            Row(Modifier.padding(vertical = 3.dp)) {
                                Text(gewicht, style = if (i == 0) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
                                    color = if (i == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1, softWrap = false, modifier = Modifier.width(76.dp))
                                Text(beispiele, style = if (i == 0) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
                                    color = if (i == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    Text(S.bbMehrfach, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(S.bbHinweis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    // If a sheet opens a subpage, it waits and after going back is at the same position again
    if (detail != null) ReturnableSheet("chancen-detail") { w -> when (detail) {
        Detail.ANALYSTEN -> AnalystSheet(state, symbol, name, profile, seite, oeffnen = { w.leave(); onOpenRoute(it) }) { detail = null }
        Detail.INSIDER -> InsiderSheet(state, symbol, isin, name, usWert, euInsider, oeffnen = { w.leave(); onOpenRoute(it) }) { detail = null }
        Detail.KONGRESS -> CongressSheet(state, symbol, name, usWert, kongress, oeffnen = { w.leave(); onOpenRoute(it) }) { detail = null }
        // The topics from the page's background: FDA approvals and recalls, warning signs from the 8-Ks
        Detail.FDA -> ValuationDetailSheet(S.bwHintergrund, name, { detail = null }) { FdaCard(state, symbol, profile?.longName?.ifBlank { null } ?: name) }
        Detail.WARNZEICHEN -> ValuationDetailSheet(S.bwHintergrund, name, { detail = null }) { EightKCard(state, symbol) }
        Detail.LEER -> ValuationDetailSheet(S.bhLeer, name, { detail = null }) {
            if (usWert) ShortHistoryCard(state, symbol, quote, profile)
            ShortSaleCard(state, symbol, isin, usWert, kopf = false, oeffnen = { w.leave(); onOpenRoute(it) })
            if (!usWert) ExpandableExplanation(S.lvKurz)
            if (usWert) DarkPoolCard(state, symbol)
        }
        Detail.OPTIONEN -> ValuationDetailSheet(S.opTitel, name, { detail = null }) {
            o?.takeIf { app.tryfolio.engine.Optionsanalyse.hasEnoughTrading(it.total, it.offen) }?.let { LongShortBars(it.longPct, onLong = { w.leave(); onOpenRoute("derivate/L/$symbol") }, onShort = { w.leave(); onOpenRoute("derivate/S/$symbol") }, wortLong = app.tryfolio.i18n.Verstaendnis081Texte.t("dv.calls"), wortShort = app.tryfolio.i18n.Verstaendnis081Texte.t("dv.puts")) }
            if (o != null && !app.tryfolio.engine.Optionsanalyse.hasEnoughTrading(o.total, o.offen)) ToolNote(app.tryfolio.i18n.Widerspruch081Texte.t("o.zuWenig"))
            val hv by androidx.compose.runtime.produceState<Double?>(null, symbol) { value = runCatching { state.measuredVolatility(symbol) }.getOrNull() }
            OptionsCard(state, symbol, quote?.nativeCurrency?.ifBlank { null } ?: "USD", hv, kopf = false, onDerivat = { w.leave(); onOpenRoute("derivative/$it") }, onListe = { r -> w.leave(); onOpenRoute(r) })
        }
        Detail.BEWERTUNG -> ValuationSheet(state, symbol, name, quote, profile, seite) { detail = null }
        Detail.BILANZ -> BalanceSheetSheet(state, symbol, name, quote, profile) { detail = null }
        Detail.EREIGNISSE -> EventsSheet(state, symbol, name, profile, seite, onDismiss = { detail = null })
        null -> {}
    } }
}

// One row of sentiment on the stock: title, value, optionally an explanatory sentence and for options a narrow long/short bar;
// a tap opens the details.
@Composable
private fun SentimentRow(titel: String, wert: String, anteilLong: Double?, unter: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            RowTitle(titel)
            Text(wert, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            unter?.let { DotSeparatedText(it, Modifier.padding(top = 2.dp), maxZeilen = 2) }
            anteilLong?.let { a ->
                val l = a.toFloat().coerceIn(0f, 1f)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).clip(RoundedCornerShape(3.dp))) {
                    if (l > 0f) Box(Modifier.weight(l).fillMaxHeight().background(MaterialTheme.colorScheme.onSurfaceVariant))
                    if (l < 1f) Box(Modifier.weight(1f - l).fillMaxHeight().background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)))
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        ChevronRight()
    }
}

// Text of a point of the balance (page and export): topic as a sentence, metric with its values. geld formats amounts in the reporting currency.
internal fun bullBearPointText(pt: BullBear.Punkt, nativeCurrency: String, strings: app.tryfolio.i18n.Strings = S, geld: (Double) -> String): String {
    pt.thema?.let { return strings.bbTopic(it.name) }
    val v = pt.werte
    val kz = pt.kennzahl ?: return ""
    // [0.88] Institution against its own holdings: the most important case as a sentence, further institutions as a number
    if (kz == BullBear.Kennzahl.HAUS_GEGENLAUF_KAUFEN || kz == BullBear.Kennzahl.HAUS_GEGENLAUF_VERKAUFEN) {
        val f = pt.faelle.firstOrNull() ?: return ""
        return app.tryfolio.i18n.Gegenlauf0712Texte.pointOf(
            strings.locale.language == "de", f.kauft, f.ausgestiegen, f.prozent == null, f.haus, Fmt.date(f.zeit),
            app.tryfolio.engine.HausGegenlauf.quarterName(f.stichtag).orEmpty(), f.prozent?.let { Fmt.pct(kotlin.math.abs(it), 0) }.orEmpty(), pt.faelle.size - 1,
        )
    }
    val werte = when (kz) {
        BullBear.Kennzahl.ANALYSTEN_POSITIV, BullBear.Kennzahl.ANALYSTEN_SKEPTISCH, BullBear.Kennzahl.ANALYSTEN_VERHALTEN ->
            listOf(Fmt.price(v[0], Derivatives.currencySymbol(nativeCurrency)), Fmt.signedPct(v[1], 0), v[2].toInt().toString(), v.getOrNull(3)?.let { Fmt.num(it, 1) }.orEmpty())
        BullBear.Kennzahl.NETTOKASSE, BullBear.Kennzahl.CASHFLOW_NEGATIV -> listOf(geld(kotlin.math.abs(v[0])))
        BullBear.Kennzahl.SCHULDEN, BullBear.Kennzahl.CASHFLOW_POSITIV -> listOf(geld(v[0]), Fmt.pct(v[1], 0))
        BullBear.Kennzahl.UEBERTROFFEN, BullBear.Kennzahl.VERFEHLT -> listOf(v[0].toInt().toString(), v[1].toInt().toString())
        // Above +300 % the old earnings were close to zero: then no number but "mehr als verdreifacht" (more than tripled; empty value)
        BullBear.Kennzahl.GEWINNE_STEIGEN -> listOf(Fmt.num(v[0], 1), Fmt.num(v[1], 1), if (v[2] > 300.0) "" else Fmt.signedPct(v[2], 0))
        BullBear.Kennzahl.BEWERTUNG_HOCH -> listOf(Fmt.num(v[0], 1), if (v.getOrNull(1) == 1.0) "erwartet" else "")
        BullBear.Kennzahl.SCHWANKUNG -> listOf(Fmt.num(v[0], 1))
        BullBear.Kennzahl.BILANZ_GEFAEHRDET, BullBear.Kennzahl.BILANZ_AUFFAELLIG -> listOf(Fmt.num(v[0], 2))
        BullBear.Kennzahl.PIOTROSKI_SCHWACH -> listOf(v[0].toInt().toString())
        BullBear.Kennzahl.ZYKLISCH -> listOf(v.firstOrNull()?.toInt()?.toString().orEmpty())
        BullBear.Kennzahl.INSIDER_KAUFEN, BullBear.Kennzahl.INSIDER_VERKAUFEN -> listOf(v[0].toInt().toString().replace('-', '\u2212'))
        BullBear.Kennzahl.LEERVERKAUF_HOCH -> listOf(Fmt.pct(v[0], 1), if (v.getOrNull(1) == 1.0) "US" else "")
        BullBear.Kennzahl.FDA_ZULASSUNG, BullBear.Kennzahl.FDA_RUECKRUF, BullBear.Kennzahl.WARNZEICHEN -> listOf(v[0].toInt().toString())
        BullBear.Kennzahl.KONGRESS_KAUFT, BullBear.Kennzahl.KONGRESS_VERKAUFT, BullBear.Kennzahl.STUFEN_HOCH, BullBear.Kennzahl.STUFEN_AB ->
            listOf(v[0].toInt().toString(), v[1].toInt().toString())
        BullBear.Kennzahl.DIVIDENDE_SOLIDE -> {
            // [RM-16] With buybacks (third value): shareholder yield as the sum, buyback share separate
            val rueck = v.getOrNull(2)?.takeIf { it > 0.0 }
            listOf(Fmt.pct(v[0], 1), Fmt.pct(v[1], 0), rueck?.let { Fmt.pct(it, 1) }.orEmpty(), rueck?.let { Fmt.pct(v[0] + it, 1) }.orEmpty())
        }
        BullBear.Kennzahl.BEWERTUNG_NIEDRIG -> listOf(Fmt.num(v[0], 1))
        BullBear.Kennzahl.VERWAESSERUNG -> listOf(Fmt.signedPct(v[0], 1), v.getOrElse(1) { 0.0 }.toInt().toString())
        // [0912] Points 23 to 27
        BullBear.Kennzahl.SCHWANKUNG_EIGEN -> listOf(Fmt.pct(v[0], 0))
        BullBear.Kennzahl.BEWERTUNG_ROT -> {
            fun wz(x: Double) = if (x >= 0) Fmt.pct(x, 1) else Fmt.signedPct(x, 1)
            val de = strings.locale.language == "de"
            val art = v.getOrElse(3) { 0.0 }.toInt()
            listOf(if (v.getOrElse(1) { 0.0 } == 1.0) (if (de) "über 150 %" else "above 150 %") else wz(v[0]), if (art == 0) "" else wz(v.getOrElse(2) { 0.0 }), art.toString())
        }
        BullBear.Kennzahl.BILANZ_AMPEL -> listOf(v[0].toInt().toString(), v.getOrElse(1) { 0.0 }.toInt().toString())
        BullBear.Kennzahl.TREND_ABWAERTS -> listOf(Fmt.pct(v[0], 1))
        BullBear.Kennzahl.MARGE_SCHRUMPFT -> listOf(Fmt.pct(v[0], 1), Fmt.pct(kotlin.math.abs(v[1]), 1), v.getOrElse(2) { 0.0 }.toInt().toString())
        BullBear.Kennzahl.VERWAESSERUNG_VERTRAG -> listOf(
            v[0].toInt().toString(), v.getOrElse(1) { 0.0 }.takeIf { it > 0.0 }?.let { Fmt.compactDollar(it) }.orEmpty(),
            v.getOrElse(2) { 0.0 }.takeIf { it > 0.0 }?.let { Fmt.pct(it * 100.0, 0) }.orEmpty(),
        )
        else -> listOf(Fmt.pct(kotlin.math.abs(v.firstOrNull() ?: 0.0), 0))
    }
    return strings.bbMetric(kz.name, werte)
}
