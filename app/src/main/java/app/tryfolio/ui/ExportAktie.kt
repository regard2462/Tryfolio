package app.tryfolio.ui

import app.tryfolio.companyOutlook
import app.tryfolio.textOfCompany
import app.tryfolio.industryRevenueShare
import app.tryfolio.capitalAllocation
import app.tryfolio.factorsOfPrice
import app.tryfolio.companyReport
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.capitalEnvironment
import app.tryfolio.bazinTarget
import app.tryfolio.residualPersistence
import app.tryfolio.engine.Alarmarten
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.Bewertungsmodelle085
import app.tryfolio.engine.InsiderAnzeige
import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.Einflussverzeichnis
import app.tryfolio.engine.GewinnSchnitt
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Quellenbuendel
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.engine.DividendenUeberblick
import app.tryfolio.engine.ExportAktuell
import app.tryfolio.engine.ExportSchluss
import app.tryfolio.engine.ExportZeit
import app.tryfolio.engine.ExportBericht
import app.tryfolio.engine.ExportDaten
import app.tryfolio.engine.EtfLaender
import app.tryfolio.engine.ExportFormat
import app.tryfolio.engine.ExportHilfen
import app.tryfolio.engine.ExportKapitel
import app.tryfolio.engine.ExportRoh
import app.tryfolio.engine.ExportRohSpeicher
import app.tryfolio.engine.ExportPdf
import app.tryfolio.engine.ExportRechnung
import app.tryfolio.engine.ExportSeite
import app.tryfolio.engine.Konzern
import app.tryfolio.engine.LandRisiko
import app.tryfolio.engine.LandRisikoBausteine
import app.tryfolio.engine.LaenderPolitik
import app.tryfolio.engine.MarketHours
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.FinderExport
import app.tryfolio.engine.Runde17x
import app.tryfolio.engine.Widerspruch
import app.tryfolio.engine.Szenarien
import app.tryfolio.engine.Uhr
import app.tryfolio.finderLandFakten
import app.tryfolio.loadFinderCountryRisk
import app.tryfolio.i18n.BewertungsmodelleTexte
import app.tryfolio.i18n.Bewertungsmodelle085Texte
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.PolitikTexte
import app.tryfolio.i18n.S
import app.tryfolio.storedGroupStructure
import app.tryfolio.subsidiaryTickers
import app.tryfolio.loadGroupStructure
import app.tryfolio.groupSegments
import app.tryfolio.catalogStockPicture
import app.tryfolio.market.Bafin
import app.tryfolio.market.EuInsider
import app.tryfolio.market.FdicApi
import app.tryfolio.market.Historie078Abruf
import app.tryfolio.market.InsiderWelt
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Nahestehend
import app.tryfolio.market.SecInsider
import app.tryfolio.market.rethrowCancellation
import app.tryfolio.plattform.exportBildMoeglich
import app.tryfolio.plattform.rememberBytesSaver
import app.tryfolio.plattform.pageAsPng
import app.tryfolio.scenarioMeasurements
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

// Export stock (header of the security page): short overview as image or PDF, report as PDF. Before the
// export the page loads once what it lacks (stored snapshots first) and builds ExportDaten from it; page layout and PDF are in
// engine/ExportBericht.kt and engine/ExportSeiten.kt, the image is created in plattform/Seitenausgabe.kt.

internal enum class ExportArt { KURZ_BILD, KURZ_PDF, BERICHT_PDF, DOSSIER }

// What the page has already loaded
// waage: balance from the page's pros and cons (feeds into the rating of the models), null without it
// typ: kind of security; ETFs and cryptocurrencies get the short overview with their metrics, no report
internal class ExportEingang(
    val quote: Quote?, val profile: MarketApi.Profile?, val news: List<MarketApi.NewsItem>, val waage: app.tryfolio.engine.BullBear.Waage? = null,
    val typ: app.tryfolio.data.AssetType? = null,
) {
    val mitBericht: Boolean get() = typ == null || typ == app.tryfolio.data.AssetType.STOCK
}

// vorschau: the finished image (bytes, file name) in the preview before saving, ui/BildVorschau.kt
// art: what is currently being created (for the text in the progress window), abbrechen: cancels the creation
internal class AktienExport(
    val menue: MutableState<Boolean>, val laeuft: MutableState<Boolean>, val vorschau: MutableState<Pair<ByteArray, String>?>,
    val art: MutableState<ExportArt?>, val abbrechen: () -> Unit, val mitBericht: () -> Boolean, val starten: (ExportArt) -> Unit,
)

// No creation may take longer than this: after that it aborts with a message (the report loads group structure, price history and registers)
private const val ERSTELLEN_GRENZE_MS = 150_000L

@Composable
// bereit: waits (at most until the page's deadline expires) for the page's balance and insider data, so that an early export is complete; after that the input is read
internal fun rememberStockExport(state: AppState, symbol: String, name: String, bereit: suspend () -> Unit = {}, eingang: () -> ExportEingang): AktienExport {
    val scope = rememberCoroutineScope()
    val zwischenablage = androidx.compose.ui.platform.LocalClipboardManager.current
    val menue = remember { mutableStateOf(false) }
    val laeuft = remember { mutableStateOf(false) }
    val art = remember { mutableStateOf<ExportArt?>(null) }
    val job = remember { arrayOfNulls<Job>(1) }
    // The finished file lives in the process and not in the page's composition: if the page is rebuilt while the system's destination
    // picker is open (rotation, low memory), the system's callback still gets it (B9, otherwise an empty file was left behind)
    val ausgabe = ExportAblage.platz
    val melden: (Boolean) -> Unit = { ok -> if (!ok) state.showToast(S.exportFailed) }
    val pdf by rememberUpdatedState(rememberBytesSaver({ ausgabe[0] }, "application/pdf", melden))
    val vorschau = remember { mutableStateOf<Pair<ByteArray, String>?>(null) }
    val aktuell by rememberUpdatedState(eingang)
    return remember(symbol, name) {
        val abbrechen = { job[0]?.cancel(); Unit }
        AktienExport(menue, laeuft, vorschau, art, abbrechen, { aktuell().mitBericht }) { wahl ->
            if (laeuft.value) { state.showToast(ExportTexte.t("laeuftNoch")); return@AktienExport }
            laeuft.value = true
            art.value = wahl
            job[0] = scope.launch {
                // [0.90] Balance and insiders of the page come with its network data (until INSIDER_FRIST_MS after opening); an export before that waits instead of writing them without it
                try { bereit() } catch (z: kotlinx.coroutines.CancellationException) { laeuft.value = false; art.value = null; throw z } catch (_: Throwable) { }
                val e = aktuell()
                // [0.88 Welle 3] Copy dossier: plain text to the clipboard, no file
                if (wahl == ExportArt.DOSSIER) {
                    var dossier: String? = null
                    try {
                        dossier = withTimeout(ERSTELLEN_GRENZE_MS) { withContext(Dispatchers.Default) { ExportBauer.buildDossier(state, symbol, name, e) } }
                    } catch (z: TimeoutCancellationException) {
                    } catch (z: kotlinx.coroutines.CancellationException) {
                        laeuft.value = false; art.value = null
                        throw z
                    } catch (z: Throwable) {
                    }
                    laeuft.value = false
                    art.value = null
                    if (dossier.isNullOrBlank()) state.showToast(app.tryfolio.i18n.Welle3Texte.t("do.fehler"))
                    else { zwischenablage.setText(androidx.compose.ui.text.AnnotatedString(dossier)); state.showToast(app.tryfolio.i18n.Welle3Texte.t("do.kopiert")) }
                    return@launch
                }
                var ergebnis: Pair<ByteArray, String>? = null
                var fehler: String? = null
                try {
                    ergebnis = withTimeout(ERSTELLEN_GRENZE_MS) { withContext(Dispatchers.Default) { ExportBauer.createExport(state, symbol, name, e, wahl) } }
                } catch (z: TimeoutCancellationException) {
                    fehler = ExportTexte.t("zuLang")
                } catch (z: kotlinx.coroutines.CancellationException) {
                    laeuft.value = false; art.value = null
                    throw z
                } catch (z: Throwable) {
                    fehler = if (z is OutOfMemoryError) ExportTexte.t("speicher") else S.exportFailed
                }
                laeuft.value = false
                art.value = null
                // An empty result is never saved: notice instead of a file
                if (ergebnis == null || ergebnis.first.isEmpty()) { state.showToast(fehler ?: S.exportFailed); return@launch }
                ausgabe[0] = ergebnis.first
                if (wahl == ExportArt.KURZ_BILD) vorschau.value = ergebnis else pdf(ergebnis.second)
            }
        }
    }
}

@Composable
internal fun StockExportMenu(e: AktienExport) {
    DropdownMenu(expanded = e.menue.value, onDismissRequest = { e.menue.value = false }) {
        // [0.81] One line per entry saying what is in it; the image shows a preview before saving (below)
        if (exportBildMoeglich) DropdownMenuItem(text = { ExportMenuEntry(ExportTexte.t("menue.kurzBild"), app.tryfolio.i18n.Rest081Texte.t("ex.kurz")) }, onClick = { e.menue.value = false; e.starten(ExportArt.KURZ_BILD) })
        DropdownMenuItem(text = { ExportMenuEntry(ExportTexte.t("menue.kurzPdf"), app.tryfolio.i18n.Rest081Texte.t("ex.kurz")) }, onClick = { e.menue.value = false; e.starten(ExportArt.KURZ_PDF) })
        if (e.mitBericht()) DropdownMenuItem(text = { ExportMenuEntry(ExportTexte.t("menue.berichtPdf"), app.tryfolio.i18n.Rest081Texte.t("ex.bericht")) }, onClick = { e.menue.value = false; e.starten(ExportArt.BERICHT_PDF) })
        DropdownMenuItem(text = { ExportMenuEntry(app.tryfolio.i18n.Welle3Texte.t("do.menue"), app.tryfolio.i18n.Welle3Texte.t("do.menue.hint")) }, onClick = { e.menue.value = false; e.starten(ExportArt.DOSSIER) })
    }
    e.vorschau.value?.let { (bytes, name) -> ImagePreview(bytes, name, onZu = { e.vorschau.value = null }) }
    // While the file is being created (the report takes up to a minute) a window with a progress indicator is shown
    if (e.laeuft.value) AlertDialog(
        onDismissRequest = {},
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(24.dp),
        title = { Text(ExportTexte.t(if (e.art.value == ExportArt.BERICHT_PDF) "laedt.bericht" else "laedt.kurz")) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 16.dp))
                Text(ExportTexte.t(if (e.art.value == ExportArt.BERICHT_PDF) "laedt.textBericht" else "laedt.textKurz"))
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = e.abbrechen) { Text(S.cancel) } },
    )
}

@Composable
private fun ExportMenuEntry(titel: String, inhalt: String) {
    androidx.compose.foundation.layout.Column {
        Text(titel)
        Text(inhalt, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Holding place of the finished file until the system's callback (destination picker)
internal object ExportAblage {
    val platz = arrayOfNulls<ByteArray>(1)
}

internal object ExportBauer {
    private const val TAG_MS = 86_400_000L

    // [0.84] Texts in the language of the export, not the language currently set in the app
    private fun sx(de: Boolean): app.tryfolio.i18n.Strings = if (de) app.tryfolio.i18n.De else app.tryfolio.i18n.En

    // Raw data of the last exported security (ten minutes, independent of the language): image, PDF and report in both languages
    // carry the same numbers and the same as-of date
    private val rohSpeicher = ExportRohSpeicher<ExportEingang> { System.currentTimeMillis() }

    // [0.88 Welle 3] Dossier as plain text for the clipboard, from the same record as the short overview
    suspend fun buildDossier(state: AppState, symbol: String, name: String, e: ExportEingang): String {
        val de = I18n.lang == Lang.DE
        val fonds = e.typ == app.tryfolio.data.AssetType.ETF || e.typ == app.tryfolio.data.AssetType.CRYPTO
        val roh = rohSpeicher.fetchOrGet(symbol + "|" + e.typ, e)
        val d = if (fonds) fundExportData(state, symbol, name, roh, de) else daten(state, symbol, name, roh, true, de)
        return app.tryfolio.engine.Dossier.text(d, de)
    }

    // Bytes and file name. All three forms build from the same record (the short overview loads the same for it as the report).
    suspend fun createExport(state: AppState, symbol: String, name: String, e: ExportEingang, art: ExportArt): Pair<ByteArray, String> {
        val de = I18n.lang == Lang.DE
        val bericht = art == ExportArt.BERICHT_PDF
        val fonds = e.typ == app.tryfolio.data.AssetType.ETF || e.typ == app.tryfolio.data.AssetType.CRYPTO
        val roh = rohSpeicher.fetchOrGet(symbol + "|" + e.typ, e)
        val d = if (fonds) fundExportData(state, symbol, name, roh, de) else daten(state, symbol, name, roh, true, de)
        val seiten: List<ExportSeite> = if (bericht) ExportBericht.reportOf(d, de) else ExportBericht.shortOverview(d, de)
        val sauber = symbol.map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
        val basis = "tryfolio-" + sauber + "-" + ExportTexte.t(if (bericht) "datei.bericht" else "datei.kurz") + "-" + Uhr.heute().toString()
        val titel = d.name + " " + ExportTexte.t(if (bericht) "kap.bericht" else "kurz.chart")
        return when (art) {
            ExportArt.KURZ_BILD -> (pageAsPng(seiten.first(), 1080) ?: throw IllegalStateException("png")) to app.tryfolio.engine.BildVorschauLogik.fileNameFor(basis, "png")
            else -> ExportPdf.writeOut(seiten, titel) to "$basis.pdf"
        }
    }

    // [0.83] Creation time in the same zone as the price time (trading venue of the price shown), plus the UTC time
    private fun formatMillis(ms: Long, de: Boolean, zone: java.time.ZoneId): String = ExportZeit.stateOf(ms, zone, de)

    // [0.83] Zone of all times on a page: cryptocurrencies UTC, otherwise the venue whose price is shown (German secondary listing: Berlin,
    // otherwise the security's exchange, without that information the device's zone)
    internal fun displayZone(symbol: String, q: Quote?): java.time.ZoneId = when {
        q?.exchange == "CCC" -> java.time.ZoneOffset.UTC
        q != null && q.secondaryExchange.isNotBlank() -> java.time.ZoneId.of("Europe/Berlin")
        else -> exchangeZone(symbol)
    }

    // [0.83] Price series of the year: closing prices plus the current price, which counts as such as long as the trading day is not over
    private fun exportSeriesFor(kurse: List<Candle>, q: Quote?, jetzt: Long): ExportSchluss.Reihe {
        val kurs = q?.let { it.nativePrice.takeIf { n -> n > 0 } ?: it.price.takeIf { n -> n > 0 } }
        val ms = q?.let { it.marketTime.takeIf { m -> m > 0L } ?: it.updatedAt } ?: 0L
        return ExportSchluss.seriesOf(priorDayClose(kurse), kurs, ms, q?.marketState.orEmpty(), jetzt)
    }

    // Number as a word up to ten (headings), otherwise as digits
    private fun numberWord(n: Int, de: Boolean): String {
        val de10 = listOf("null", "eine", "zwei", "drei", "vier", "f\u00fcnf", "sechs", "sieben", "acht", "neun", "zehn")
        val en10 = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
        return if (n in 0..10) (if (de) de10 else en10)[n] else n.toString()
    }

    // Short overview of an ETF or cryptocurrency from the data the app has anyway: price, chart, metrics; for ETFs the largest
    // positions, asset classes, sectors and countries (countries by the index the fund tracks)
    suspend fun fundExportData(state: AppState, symbol: String, name: String, r: ExportRoh<ExportEingang>, de: Boolean): ExportDaten = coroutineScope {
        val e = r.eingang
        val q = e.quote
        val etf = e.typ == app.tryfolio.data.AssetType.ETF
        val fx = r.je("fx") { state.market.fxKurse.value }
        val profilJob = async { r.je("profil") { e.profile ?: runCatching { state.profileFor(symbol) }.getOrNull() } }
        val kurseJob = async { r.je("kurse") { state.nativePrices(symbol) } }
        val bestandJob = async { r.je("bestand") { if (etf) runCatching { state.etfHoldings(symbol) }.getOrNull() else null } }
        val divJob = async { r.je("div") { if (etf) runCatching { state.dividendPastPayments(symbol) }.getOrNull() else null } }
        val p = profilJob.await()
        val kurse = kurseJob.await()
        val bestand = bestandJob.await()
        val reihe = exportSeriesFor(kurse, q, r.ms)
        val jahrKurse = reihe.kerzen
        val zielWaehrung = q?.nativeCurrency?.ifBlank { null } ?: q?.currency.orEmpty()
        val kurs = q?.let { it.nativePrice.takeIf { n -> n > 0 } ?: it.price.takeIf { n -> n > 0 } }
        val aenderung = q?.takeIf { it.price > 0 && it.prevClose > 0 }?.let { (it.price / it.prevClose - 1.0) * 100.0 }
        // Without a live price the table's exchange rate applies, so that the dividend is in the price's currency and not in euros (3514)
        val inEuro = q?.takeIf { it.nativePrice > 0 && it.price > 0 }?.let { it.price / it.nativePrice }
            ?: app.tryfolio.engine.ExchangeRates.rate(zielWaehrung, fx)?.let { 1.0 / it } ?: 0.0
        fun t(k: String, vararg w: String) = ExportTexte.text(de, k, w.toList())
        val zeilen = ArrayList<Pair<String, String>>()
        var onChain = false
        val isin = r.je("isin") { runCatching { state.isinFor(symbol) }.getOrDefault("") }
        if (isin.isNotBlank() && !app.tryfolio.engine.Derivatives.isAppIsin(isin)) zeilen += t("fonds.isin") to isin
        if (etf) {
            val ter = bestand?.ter ?: app.tryfolio.market.Catalog.loaded()?.etfs?.firstOrNull { it.s == symbol }?.ter
            ter?.let { zeilen += t("fonds.ter") to ExportFormat.percentOf(it, 2, de) }
            // [0.84] Index, use of income and domicile (ISIN country code) from the catalog
            val katalogEtf = app.tryfolio.market.Catalog.loaded()?.etfs?.firstOrNull { it.s == symbol }
            katalogEtf?.x?.takeIf { it.isNotBlank() }?.let { zeilen += t("fonds.index") to app.tryfolio.market.Catalog.indexName(it) }
            when (katalogEtf?.d) {
                "acc" -> zeilen += t("fonds.ertrag") to t("fonds.ertragAcc")
                "dist" -> zeilen += t("fonds.ertrag") to t("fonds.ertragDist")
            }
            if (isin.length >= 2 && !app.tryfolio.engine.Derivatives.isAppIsin(isin)) {
                val cc = isin.take(2).uppercase()
                val land = if (cc.all { it in 'A'..'Z' }) java.util.Locale("", cc).getDisplayCountry(if (de) java.util.Locale.GERMAN else java.util.Locale.ENGLISH) else ""
                if (land.isNotBlank() && land != cc) zeilen += t("fonds.domizil") to land
            }
            // [3011] Replication (physical or swap) from the provider data
            runCatching { state.etfReplication(symbol) }.getOrNull()?.let { phys ->
                zeilen += app.tryfolio.i18n.Offene3011Texte.text(de, "fonds.replikation") to app.tryfolio.i18n.Offene3011Texte.text(de, if (phys) "fonds.replikPhys" else "fonds.replikSwap")
            }
            val div = divJob.await()?.let { ev ->
                runCatching {
                    DividendenUeberblick.valuesOf(ev, 0.0, 0.0, 0L, 0L, q?.price ?: 0.0, jeAktieProfilEuro = (p?.dividendRate ?: 0.0) * inEuro, land = Alarmarten.countryOf(symbol))
                }.getOrNull()
            }
            div?.rendite?.takeIf { it > 0 }?.let { zeilen += t("fonds.rendite") to ExportFormat.percentOf(it, 2, de) }
        }
        p?.marketCap?.takeIf { it > 0 }?.let { zeilen += t(if (etf) "fonds.groesse" else "krypto.groesse") to ExportFormat.compacted(it, de) + " " + zielWaehrung }
        if (!etf) {
            // [0.84] Trading volume (24 hours), circulating supply (market cap divided by price) and distance to the 52-week high
            q?.volume?.takeIf { it > 0 }?.let { zeilen += t("krypto.volumen") to ExportFormat.compacted(it, de) + " " + zielWaehrung }
            val mk = p?.marketCap
            if (mk != null && mk > 0 && kurs != null && kurs > 0) zeilen += t("krypto.umlauf") to ExportFormat.compacted(mk / kurs, de)
            q?.takeIf { it.weekHigh52 > 0 && it.price > 0 }?.let { zeilen += t("krypto.hoch") to ExportFormat.shareOf(it.price / it.weekHigh52 - 1.0, 1, de, true) }
            // [0.84] Bitcoin: fees, mempool and network (mempool.space)
            if (app.tryfolio.market.MempoolSpaceApi.isBitcoin(symbol)) {
                val oc = runCatching { app.tryfolio.market.MempoolSpaceApi.loadFrom() }.getOrNull()
                if (oc != null && oc.vorhanden) {
                    onChain = true
                    oc.gebuehren?.let { zeilen += t("krypto.btcFee") to it.fastestFee.toString() + " sat/vB" }
                    oc.mempool?.let { zeilen += t("krypto.btcMempool") to ExportFormat.numberFrom(it.count.toDouble(), 0, de) }
                    oc.mining?.hashrateEhs?.let { zeilen += t("krypto.btcHash") to ExportFormat.numberFrom(it, 1, de) + " EH/s" }
                    oc.mining?.difficultyTrillion?.let { zeilen += t("krypto.btcDiff") to ExportFormat.numberFrom(it, 2, de) + " T" }
                }
            }
        }
        // [0.83] Return from the same series as the chart (first to last point), otherwise the prices named do not match the number
        ExportRechnung.seriesReturn(jahrKurse)?.let {
            // "without distributions" only for an ETF that distributes (dividend line present); otherwise only the price is shown
            val ausschuettend = etf && zeilen.any { z -> z.first == t("fonds.rendite") }
            zeilen += t(if (ausschuettend) "fonds.rendite1j" else "fonds.rendite1jKurs") to ExportFormat.shareOf(it, 1, de, true)
        }
        // A note on the high risk is always there for cryptocurrencies; the volatility is explained at the value
        // Volatility: standard deviation of the daily returns of the last year, annualized
        val schwankung = ExportRechnung.volatilityPercent(jahrKurse, krypto = !etf)
        if (schwankung != null) zeilen += t("fonds.schwankung") to ExportFormat.percentOf(schwankung, 1, de)
        val fondsHinweise = ArrayList<String>()
        if (schwankung != null) fondsHinweise += t("fonds.schwankungHinweis")
        if (!etf) fondsHinweise += t("krypto.hinweis")
        val listen = ArrayList<ExportDaten.BalkenListe>()
        if (bestand != null) {
            val klassen = listOf(t("fonds.aktien") to bestand.aktien, t("fonds.anleihen") to bestand.anleihen, t("fonds.bar") to bestand.bar).filter { it.second > 0.0005 }
            if (klassen.size >= 2) listen += ExportDaten.BalkenListe(t("fonds.klassen"), klassen)
            if (bestand.positionen.isNotEmpty()) {
                // Share classes of the same company (Alphabet A and C) are one position, names without legal form
                val top = Runde17x.mergePositions(bestand.positionen.map { it.name to it.anteil }).take(10)
                // [0.83] The number states how many lines are shown (share classes of the same company are one position), the sum is from the
                // values shown, rounded to one digit
                val summeText = ExportFormat.numberFrom(top.sumOf { kotlin.math.round(it.second * 1000.0) / 10.0 }, 1, de) + (if (de) " %" else "%")
                listen += ExportDaten.BalkenListe(t("fonds.positionen"), top, t(if (top.size == 1) "fonds.positionenHinweis1" else "fonds.positionenHinweis", numberWord(top.size, de), summeText) + " " + t("fonds.balkenHinweis"))
            }
            if (bestand.branchen.isNotEmpty()) {
                val gezeigt = bestand.branchen.take(6)
                val rest = 1.0 - gezeigt.sumOf { it.second }
                listen += ExportDaten.BalkenListe(
                    t("fonds.branchen"), gezeigt.map { sx(de).sectorName(it.first) to it.second } + (if (rest >= 0.005) listOf(t("fonds.uebrige") to rest) else emptyList()),
                    t("fonds.balkenHinweis"),
                )
            }
        }
        if (etf) {
            val land = r.je("etfLand") {
                runCatching {
                    val daten = withContext(Dispatchers.Default) { EtfLaender.readFrom(app.tryfolio.market.Daten.text("globus/etf-laender.json")) }
                    val c = withContext(Dispatchers.IO) { app.tryfolio.market.Catalog.get() }.etfs.firstOrNull { it.s == symbol }
                    val key = EtfLaender.keyOf(c?.n ?: name, c?.x, c?.r, c?.i, daten)
                    daten.distributionOf(key)
                }.getOrNull()
            }
            if (land != null) {
                val karte = r.je("karte") { runCatching { state.globeMap() }.getOrNull() }
                val sortiert = land.entries.sortedByDescending { it.value }
                val top = sortiert.take(8).map { (a2, v) -> (karte?.landByA2(a2)?.name(de) ?: a2) to v }
                val rest = 1.0 - top.sumOf { it.second }
                listen += ExportDaten.BalkenListe(
                    t("fonds.laender"), top + (if (rest >= 0.005) listOf(t("fonds.uebrige") to rest) else emptyList()), t("fonds.laenderHinweis") + " " + t("fonds.balkenHinweis"),
                )
            }
        }
        val zone = displayZone(symbol, q)
        val yahooAktiv = Quellenwahl.allowed(Quellenrang.Q.YAHOO)
        ExportDaten(
            symbol = symbol, name = name, waehrung = zielWaehrung, kurs = kurs, aenderung = aenderung, stand = formatMillis(r.ms, de, zone),
            kurve = jahrKurse.map { it.close }, kurveVon = jahrKurse.firstOrNull()?.let { ExportFormat.dateOf(it.t, de, zone) }.orEmpty(),
            kurveBis = jahrKurse.lastOrNull()?.let { ExportFormat.dateOf(it.t, de, zone) }.orEmpty(),
            branche = t(if (etf) "fonds.artEtf" else "fonds.artKrypto"),
            kennzahlen = zeilen, kennzahlenTitel = t(if (etf) "fonds.kennzahlen" else "krypto.kennzahlen"), balkenListen = listen, kennzahlenHinweise = fondsHinweise,
            kursStand = priceAsOfText(q, de, symbol), kurveZeit = jahrKurse.map { it.t }, kurveAktuell = reihe.letzterAktuell,
            eurJeEinheit = inEuro, yahooGenutzt = yahooAktiv, zeitZone = zone.id, onChainGenutzt = onChain,
        ).also { d ->
            d.quellen = sourcesBelongingTo(ExportBericht.sourceIds(d), de)
            d.quellenAufloeser = { ids -> sourcesBelongingTo(ids, de) }
        }
    }

    // Time zone of the exchange where the security is listed (Frankfurt: Berlin, Nasdaq: New York); without that information the device's
    internal fun exchangeZone(symbol: String): java.time.ZoneId {
        val land = app.tryfolio.engine.Taetigkeit.exchangeOf(symbol)
        return land?.let { app.tryfolio.engine.Boersenzeiten.NACH_LAND[it]?.zone } ?: java.time.ZoneId.systemDefault()
    }

    // [0.83] Exchange time of the price in the zone of the trading venue whose price the page shows (secondary listing: this venue, not the home venue);
    // if it is missing, the time of the fetch is shown and labeled as such
    private fun priceAsOfText(q: Quote?, de: Boolean, symbol: String): String {
        if (q == null) return ""
        val boersenzeit = q.marketTime > 0L
        val ms = q.marketTime.takeIf { it > 0L } ?: q.updatedAt.takeIf { it > 0L } ?: return ""
        val ort = if (q.exchange == "CCC") (if (de) "Kryptomarkt" else "crypto market") else q.secondaryExchange.ifBlank { q.exchange }.ifBlank { "\u2013" }
        return ExportTexte.text(de, if (boersenzeit) "kurz.kursStand" else "kurz.kursAbruf", listOf(ExportZeit.clockText(ms, displayZone(symbol, q), de), ort)).replace(", \u2013", "")
    }

    // Benchmark index of the security's exchange for the market comparison: ticker and name; otherwise the S&P 500
    internal fun marketIndexFor(symbol: String): Pair<String, String> = when (app.tryfolio.engine.Taetigkeit.exchangeOf(symbol)) {
        "DE" -> "^GDAXI" to "DAX"
        "FR" -> "^FCHI" to "CAC 40"
        "GB" -> "^FTSE" to "FTSE 100"
        "CH" -> "^SSMI" to "SMI"
        "NL" -> "^AEX" to "AEX"
        "ES" -> "^IBEX" to "IBEX 35"
        "JP" -> "^N225" to "Nikkei 225"
        "CA" -> "^GSPTSE" to "S&P/TSX"
        else -> "^GSPC" to "S&P 500"
    }

    private fun priorDayClose(k: List<Candle>): List<Candle> {
        val letzte = k.lastOrNull() ?: return emptyList()
        val ab = k.filter { it.t >= letzte.t - 366L * TAG_MS }
        return if (ab.size >= 2) ab else k.takeLast(250)
    }

    private fun roleOf(de: Boolean, p: Konzern.Person): String {
        val r = p.rollen.firstOrNull().orEmpty()
        return if (p.titel.isNotBlank()) InsiderAnzeige.titleOf(p.titel, de) else when (r) {
            Konzern.Rolle.CEO -> if (de) "Vorstandsvorsitzender" else "CEO"
            Konzern.Rolle.CFO -> if (de) "Finanzvorstand" else "CFO"
            Konzern.Rolle.VORSITZ -> ExportTexte.text(de, "rolle.vorsitz")
            Konzern.Rolle.MITGLIED -> if (de) "Mitglied des Verwaltungsrats" else "Board member"
            Konzern.Rolle.OFFICER -> if (de) "Führungskraft" else "Officer"
            else -> if (de) "Leitung" else "Management"
        }
    }

    // Management with readable names and functions; if the CEO is missing, taken from the insider filings; no duplicates
    private fun leadershipList(de: Boolean, personen: List<Konzern.Person>, insider: List<ExportDaten.InsiderZeile>, sekRoh: Set<String>): List<Pair<String, String>> {
        // All persons with role, chief executive first; names written uniformly
        fun rankOf(p: Konzern.Person) = when {
            Konzern.Rolle.CEO in p.rollen -> 0
            Konzern.Rolle.VORSITZ in p.rollen -> 1
            Konzern.Rolle.CFO in p.rollen -> 2
            Konzern.Rolle.OFFICER in p.rollen -> 3
            Konzern.Rolle.LEITUNG in p.rollen -> 4
            else -> 5
        }
        val roh = personen.sortedBy { rankOf(it) }.map { p -> ExportHilfen.unifyName(if (p.name.lowercase() in sekRoh) ExportHilfen.cleanSecName(p.name) else p.name) to roleOf(de, p) }
        val hatCeo = personen.any { Konzern.Rolle.CEO in it.rollen || it.titel.contains("chief executive", true) || it.titel.trim().equals("ceo", true) }
        fun lastNameOf(n: String) = n.lowercase().split(' ', ',').filter { it.length > 1 && !it.endsWith(".") }.lastOrNull().orEmpty()
        val bekannt = roh.map { lastNameOf(it.first) }.toSet()
        // If the SEC filings of the last twelve months name a CEO who is missing from the list (e.g. after a change the personnel data
        // does not yet know), the CEO is shown with the origin of the information
        val ceo = insider.firstOrNull { it.rolle.contains("chief executive", true) || it.rolle.trim().equals("ceo", true) || it.rolle.startsWith("CEO", true) }
            ?.takeIf { !hatCeo || lastNameOf(it.person) !in bekannt }
        val ceoText = if (hatCeo) ExportTexte.text(de, "leitung.ceoInsider") else if (de) "Vorstandsvorsitzender" else ExportTexte.text(de, "leitung.ceoErgaenzt")
        val liste = if (ceo != null) listOf(ExportHilfen.unifyName(ceo.person) to ceoText) + roh else roh
        return ExportHilfen.deduplicateHeatmap(liste)
    }

    suspend fun daten(state: AppState, symbol: String, name: String, r: ExportRoh<ExportEingang>, bericht: Boolean, de: Boolean): ExportDaten = coroutineScope {
        val e = r.eingang
        val q = e.quote
        // Every fetch goes through the raw data (r.je): loaded once, the same in every language
        val fx = r.je("fx") { state.market.fxKurse.value }
        val riskFree = r.je("riskFree") { state.riskFree }
        val profilJob = async { r.je("profil") { e.profile ?: runCatching { state.profileFor(symbol) }.getOrNull() } }
        val jahreJob = async { r.je("jahre") { runCatching { state.annualStatements(symbol) }.getOrDefault(emptyList()) } }
        val kurseJob = async { r.je("kurse") { state.nativePrices(symbol) } }
        val marktJob = async { r.je("markt") { state.nativePrices("^GSPC") } }
        // Benchmark index of the security's exchange (DAX for Frankfurt, S&P 500 without its own index or without prices); ticker, name, prices
        val indexJob = async {
            r.je("marktIndex") {
                val (sym, nm) = marketIndexFor(symbol)
                if (sym == "^GSPC") Triple(sym, nm, marktJob.await())
                else state.nativePrices(sym).takeIf { it.size >= 2 }?.let { Triple(sym, nm, it) } ?: Triple("^GSPC", "S&P 500", marktJob.await())
            }
        }
        val vixJob = async { r.je("vix") { state.nativePrices("^VIX") } }
        // [0.83] Price factors (beta against index, interest rates, dollar, oil) only in the report
        val faktorJob = if (bericht) async { r.je("kursfaktoren") { runCatching { state.factorsOfPrice(symbol) }.getOrNull() } } else null
        val zinsJob = async { r.je("zins") { state.nativePrices("^TNX") } }
        val divJob = async { r.je("div") { runCatching { state.dividendPastPayments(symbol) }.getOrNull() } }
        val segJob = async { r.je("seg") { runCatching { state.groupSegments(symbol) }.getOrDefault(emptyList()) } }
        val umsatzJob = async {
            r.je("umsatzBericht") {
                runCatching { state.companyReport(symbol, name).takeIf { it.status == app.tryfolio.market.SecBericht.Status.OK }?.bericht }.getOrNull()
            }
        }
        // Outlook and texts of the 10-K need the CIK, which the annual report fetch stores: load only afterwards, otherwise the result would stay empty for ten minutes
        val ausblickJob = async { r.je("ausblick") { umsatzJob.await(); runCatching { state.companyOutlook(symbol) }.getOrNull() } }
        val firmentextJob = if (bericht) async {
            r.je("firmentext") {
                umsatzJob.await()
                runCatching { withTimeoutOrNull(60_000L) { state.textOfCompany(symbol) } }.getOrNull()
            }
        } else null
        // [0.82] Revenue share in the sector (at most ten fetches, remembered for a week)
        val anteilJob = if (bericht) async {
            r.je("umsatzAnteil") {
                val p0 = profilJob.await()
                runCatching { withTimeoutOrNull(45_000L) { state.industryRevenueShare(symbol, name, p0?.industry.orEmpty()) } }.getOrNull()
            }
        } else null
        // [0.83] Capital allocation and debt maturities (SEC, US companies), only in the report
        val kapitalJob = if (bericht) async { r.je("kapital") { runCatching { withTimeoutOrNull(45_000L) { state.capitalAllocation(symbol) } }.getOrNull() } } else null
        // [0.85 F-1] US bank quality (FDIC BankFind, public domain), only in the report for US banks
        val fdicJob = if (bericht) async {
            r.je("fdic") {
                val p0 = profilJob.await() ?: return@je null
                val zw0 = q?.nativeCurrency?.ifBlank { null } ?: q?.currency.orEmpty()
                if (!FdicApi.isUsBank(symbol, p0.country, zw0, p0.sector, p0.industry)) null
                else runCatching { withTimeoutOrNull(15_000L) { FdicApi.loadBankMetrics(name) } }.getOrNull()
            }
        } else null
        val konzernJob = async {
            r.je("konzern") {
                if (bericht) runCatching { state.loadGroupStructure(symbol, name) }.getOrNull() ?: state.storedGroupStructure(symbol)
                else state.storedGroupStructure(symbol)
            }
        }
        // The filings of this security are fetched as on the security's page (otherwise a fresh insider purchase that the news mentions is missing)
        val secJob = async { r.je("sec") { runCatching { state.loadSecInsiders(symbol = symbol, netz = bericht) }.getOrNull() } }
        val langJob = if (bericht) async { r.je("lang") { runCatching { state.totalReturnHistory(symbol) }.getOrDefault(emptyList()) } } else null
        val langMarktJob = if (bericht) async { r.je("langMarkt") { runCatching { state.totalReturnHistory("^GSPC") }.getOrDefault(emptyList()) } } else null
        val messJob = if (bericht) async { r.je("mess") { runCatching { state.scenarioMeasurements(listOf(symbol)) { _, _ -> } }.getOrDefault(emptyMap())[symbol] } } else null

        val p = profilJob.await()
        val jahre = jahreJob.await()
        val kurse = kurseJob.await()
        val konzern = konzernJob.await()
        val segmente = segJob.await()
        val umsatzBericht = umsatzJob.await()
        val ausblick = ausblickJob.await()
        val firmentext = firmentextJob?.await()
        val umsatzAnteil = anteilJob?.await()
        val kapital = kapitalJob?.await()?.takeIf { it.waehrung == "USD" }
        val sec = secJob.await()
        val reihe = exportSeriesFor(kurse, q, r.ms)
        val jahrKurse = reihe.kerzen
        val zielWaehrung = q?.nativeCurrency?.ifBlank { null } ?: q?.currency.orEmpty()
        val kurs = q?.let { it.nativePrice.takeIf { n -> n > 0 } ?: it.price.takeIf { n -> n > 0 } }
        val aenderung = q?.takeIf { it.price > 0 && it.prevClose > 0 }?.let { (it.price / it.prevClose - 1.0) * 100.0 }

        // Metrics
        val kgv = consistentPe(kurs, p?.eps, zielWaehrung, p?.financialCurrency.orEmpty(), Bewertungsblick.priceEarningsOrNull(p?.trailingPe, q?.peRatio))
        // One sector P/E for the whole export: the median of the peer stocks, otherwise the US sector average; outside
        // of 3 to 60 neither counts. Line, counterpoint, reverse DCF and the model compute with the same value.
        // The page compares with the US sector average (Damodaran); the export takes the same value first and only without
        // it the median of the peer stocks. Page and short overview thus name the same sector figure and make the same statement.
        val brancheDam = if (p != null) Runde17x.validSectorPe(r.je("brancheDam") { damodaranPe(p) }) else null
        val brancheMedian = if (brancheDam == null && p != null) Runde17x.validSectorPe(r.je("brancheKgv") { runCatching { sectorPe(state, symbol) }.getOrNull() }) else null
        val brancheKgv = brancheMedian ?: brancheDam
        val mult = p?.let {
            // A forward P/E below 15 % of the current one (earnings estimate a multiple of the earnings) is not shown but mentioned
            // If the provider names no forward P/E, the app's estimate is shown as on the page, marked as estimated
            val kgvErwAnbieter = it.forwardPe.takeIf { v -> v > 0 }
            val kgvErwSchaetzung = if (kgvErwAnbieter == null) KgvSchaetzungAnzeige.forItem(it, q)?.kgv?.takeIf { v -> v > 0 } else null
            val kgvErw = kgvErwAnbieter ?: kgvErwSchaetzung
            val erwartetAus = if (kgv != null && kgvErw != null && kgvErw < kgv * FinderExport.MIN_ANTEIL_ERWARTET) kgvErw else null
            ExportDaten.Multiplikatoren(
                kgv = kgv, kgvErwartet = if (erwartetAus != null) null else kgvErw, kgvErwartetAus = erwartetAus, kgvErwartetGeschaetzt = kgvErwSchaetzung != null && erwartetAus == null, kbv = it.priceToBook.takeIf { v -> v > 0 },
                kuv = it.priceToSales.takeIf { v -> v > 0 }, evEbitda = it.evToEbitda.takeIf { v -> v > 0 },
                boersenwert = it.marketCap.takeIf { v -> v > 0 }, unternehmenswert = it.enterpriseValue.takeIf { v -> v > 0 },
                gewinnJeAktie = it.eps.takeIf { v -> v != 0.0 }, brancheKgv = brancheKgv, brancheDamodaran = brancheDam != null,
            )
        }

        // Balance sheet quality
        // Piotroski does not apply to banks and insurers (balance sheet structure differs)
        val piotroski = if (p != null && Qualitaet.isExcludedByTemplate(p.sector, p.industry)) null else Qualitaet.piotroski(jahre)
        val fassung = p?.let { Qualitaet.modelVariant(it.sector, it.industry) }
        // [0.90] Manufacturer with a financing arm: no Altman Z
        val altman = if (p != null && fassung != null && jahre.isNotEmpty() && !Qualitaet.isFinancialSegment(p.industry, jahre)) {
            val mv = p.marketCap.takeIf { it > 0 && (p.financialCurrency.isBlank() || p.financialCurrency == zielWaehrung) }
            runCatching { Qualitaet.altman(jahre.last(), mv, fassung) }.getOrNull()
        } else null

        // Dividend
        // Without a live price the table's exchange rate applies, so that the dividend is in the price's currency and not in euros (3514)
        val inEuro = q?.takeIf { it.nativePrice > 0 && it.price > 0 }?.let { it.price / it.nativePrice }
            ?: app.tryfolio.engine.ExchangeRates.rate(zielWaehrung, fx)?.let { 1.0 / it } ?: 0.0
        val div = divJob.await()?.let { ev ->
            p?.let {
                runCatching {
                    DividendenUeberblick.valuesOf(
                        ev, it.dividendYield, it.payoutRatio, it.exDividendDate, it.dividendDate, q?.price ?: 0.0,
                        jeAktieProfilEuro = it.dividendRate * inEuro, land = Alarmarten.countryOf(symbol),
                    )
                }.getOrNull()
            }
        }

        // Analysts
        // The targets are in the company's reporting currency, the price in the trading currency (Hallador: targets in USD, listing in EUR):
        // where there is a price, the export converts, otherwise it names the currency of the targets
        val finW = p?.financialCurrency.orEmpty()
        val analysten = p?.takeIf { it.analystCount > 0 || it.targetPrice > 0 || it.recommendationMean > 0 }?.let {
            var faktor = 1.0
            var zw = ""
            if (finW.isNotBlank() && zielWaehrung.isNotBlank() && finW != zielWaehrung) {
                val f = Historie078.currencyFactor(zielWaehrung, finW)
                if (f != null && f > 0.0) faktor = 1.0 / f
                else {
                    val (v, w) = SeitenWaehrung(zielWaehrung, fx).convertAmount(1.0, finW)
                    if (w == zielWaehrung) faktor = v else zw = finW
                }
            }
            fun targetOf(v: Double): Double? = v.takeIf { x -> x > 0 }?.let { x -> x * faktor }
            ExportDaten.Analysten(it.analystCount, it.recommendationMean.takeIf { v -> v > 0 }, targetOf(it.targetLow), targetOf(it.targetPrice), targetOf(it.targetHigh), zw)
        }

        // Insiders and large holders from all sources of the app (SEC, BaFin, registers of further countries, world), one year
        val isin = r.je("isin") { runCatching { state.isinFor(symbol) }.getOrDefault("") }
        val insiderErg = loadInsiderExport(state, r, symbol, isin, name, sec, bericht, de)

        // Group
        val karte = r.je("karte") { runCatching { state.globeMap() }.getOrNull() }
        val zone = displayZone(symbol, q)
        val yahooAktiv = Quellenwahl.allowed(Quellenrang.Q.YAHOO)
        val fdic = fdicJob?.await()
        val konzernDaten = konzern?.takeIf { !it.leer }?.let { k ->
            val modell = if (bericht) runCatching {
                val kuerzel = subsidiaryTickers(k.toechter + Konzern.Tochter(k.mutter), symbol)
                corporateGroupOrg(k, name, segmente, kuerzel, { a2 -> if (a2.isEmpty()) "?" else karte?.landByA2(a2)?.name(de)?.let { shortCountryName(it) } ?: a2 }, de, emptySet())
            }.getOrNull() else null
            ExportDaten.KonzernDaten(
                mutter = k.mutter, leitung = leadershipList(de, k.leitung, insiderErg.zeilen, insiderErg.sekRoh),
                toechter = k.toechter.size, laender = k.toechter.map { it.a2 }.filter { it.isNotBlank() }.distinct().size, modell = modell,
                ohneLand = k.toechter.count { it.a2.isBlank() },
                stand = k.abgerufen.takeIf { it > 0L }?.let { ExportFormat.dateOf(it, de, zone) }.orEmpty(),
                quelle = k.quellen.filter { it == "WIKIDATA" || it == "SEC" }.joinToString(if (de) " und " else " and ") { if (it == "WIKIDATA") "Wikidata" else "SEC" },
            )
        }

        // [0.84] If there is no usable organization chart (GLEIF), the basic network of holders, ETFs, peer companies, index and sector is shown
        val basisNetz = if (bericht && (konzernDaten?.modell?.let { ExportBericht.isOrgChartUsable(it) } != true)) runCatching { basicNetworkRows(symbol, name, de) }.getOrDefault(emptyList()) else emptyList()

        // Country
        val a2 = konzern?.land?.takeIf { it.isNotBlank() } ?: p?.country?.takeIf { it.isNotBlank() }?.let { c ->
            karte?.laender?.firstOrNull { it.en.equals(c, true) || it.de.equals(c, true) || it.a2.equals(c, true) }?.a2
                // Names from the source such as "United States" are mapped by the same table as the origin of securities in the app
                ?: karte?.let { k -> app.tryfolio.engine.Taetigkeit.Namen(k.laender.filter { it.a2.isNotEmpty() }.associate { it.en to it.a2 }).code(c) }
        }
        val landObj = a2?.let { karte?.landByA2(it) }
        // Countries of the largest revenue regions (annual report), without the home country: region with country code or a country name
        val namenZuA2 = karte?.let { k -> app.tryfolio.engine.Taetigkeit.Namen(k.laender.filter { it.a2.isNotEmpty() }.associate { it.en to it.a2 }) }
        val regionKandidaten = if (bericht) umsatzBericht?.takeIf { it.regionenStatus == 0 }?.regionen.orEmpty().sortedByDescending { it.w }.mapNotNull { pst ->
            if (pst.w < 0.05) return@mapNotNull null
            val code = (when (pst.k) { 3 -> pst.l.uppercase(); 0 -> namenZuA2?.code(pst.n); else -> null })?.takeIf { it.length == 2 } ?: return@mapNotNull null
            if (code.equals(landObj?.a2, true)) null else code to pst.w
        }.distinctBy { it.first }.take(3) else emptyList()
        if (landObj != null || regionKandidaten.isNotEmpty()) r.je("landRisiko") { runCatching { state.loadFinderCountryRisk() } }
        val umsatzLaender = regionKandidaten.mapNotNull { (code, w) ->
            val land = karte?.landByA2(code) ?: return@mapNotNull null
            val punkte = finderLandFakten?.get(code)?.let { LandRisiko.pointsOf(it) } ?: return@mapNotNull null
            ExportDaten.UmsatzLand(land.name(de), w, punkte, umsatzBericht?.jahr ?: 0)
        }
        val landDaten = if (landObj == null) null else {
            val fakten = finderLandFakten?.get(landObj.a2)
            val punkte = fakten?.let { LandRisiko.pointsOf(it) }
            val bausteine = fakten?.let { f -> LandRisikoBausteine.splitApart(f).map { it.key to it.wert } }.orEmpty()
            val system = if (bericht) runCatching {
                val pd = r.je("politik") { PolitikLader.loadFrom() }
                val l = pd?.let { LaenderPolitik.forItem(it, landObj) }
                if (l == null) emptyList() else LaenderPolitik.coreSystem(
                    l.form?.je(de), l.chef?.amt?.je(de), l.chef?.name?.je(de), l, de,
                ) { k, w -> PolitikTexte.text(de, k, w) }
            }.getOrDefault(emptyList()) else emptyList()
            ExportDaten.LandDaten(landObj.name(de), punkte, bausteine, system)
        }

        // Market environment and crises
        val marktGsp = marktJob.await()
        val marktIdx = indexJob.await()
        val markt = marktIdx.third
        val vix = vixJob.await()
        val zins = zinsJob.await()
        val marktJahr = priorDayClose(markt)
        val schlussKurse = reihe.schluss
        val marktDaten = if (markt.size >= 2 && schlussKurse.size >= 2) ExportDaten.MarktDaten(
            index = marktIdx.second, stand = markt.lastOrNull()?.let { ExportFormat.dateOf(it.t, de, zone) }.orEmpty(), indexRendite = ExportRechnung.seriesReturn(marktJahr), abstand200 = ExportRechnung.distanceTo200Day(markt),
            vix = vix.lastOrNull()?.close, zins = zins.lastOrNull()?.close, aktieRendite = ExportRechnung.seriesReturn(schlussKurse),
            // One number, one start date: return and chart "Start = 100" use the same series (first to last closing price)
            aktieVon = schlussKurse.firstOrNull()?.let { ExportFormat.dateOf(it.t, de, zone) }.orEmpty(), indexVon = marktJahr.firstOrNull()?.let { ExportFormat.dateOf(it.t, de, zone) }.orEmpty(),
            verlaufAktie = ExportRechnung.indexedSeries(schlussKurse.map { it.close }, 60), verlaufIndex = ExportRechnung.indexedSeries(marktJahr.map { it.close }, 60),
            kursfaktoren = faktorJob?.await(),
        ) else null
        val krisen = if (bericht) {
            val lang = langJob?.await().orEmpty().ifEmpty { kurse }
            val langMarkt = langMarktJob?.await().orEmpty().ifEmpty { marktGsp }
            ExportRechnung.KRISEN.map { f ->
                ExportDaten.Krise(
                    ExportTexte.text(de, "krise." + f.key), ExportFormat.iso(f.von, de) + (if (de) " bis " else " to ") + ExportFormat.iso(f.bis, de),
                    ExportRechnung.declineOf(lang, f.von, f.bis), ExportRechnung.declineOf(langMarkt, f.von, f.bis),
                )
            }.filter { it.aktie != null }
        } else emptyList()
        val szenZeilen = ArrayList<ExportDaten.SzenarioZeile>()
        messJob?.await()?.let { m ->
            for (s in Szenarien.Szenario.entries) {
                if (s.berechenbar) {
                    for (schock in s.stufen) {
                        val z = Szenarien.calculateIt(s, schock, listOf(Szenarien.Posten(symbol, name, 1.0)), mapOf(symbol to m))
                        if (z.belegt > 0.0) {
                            val label = ExportTexte.text(de, "szen." + s.name, listOf(ExportFormat.shareOf(schock / 100.0, 0, de, true)))
                            szenZeilen += ExportDaten.SzenarioZeile(label, z.von, z.bis)
                        }
                    }
                } else {
                    val st = m.steigungen[s.faktor] ?: continue
                    szenZeilen += ExportDaten.SzenarioZeile(ExportTexte.text(de, "szen." + s.name), null, null, if (st.gesamt > 0) 1 else -1)
                }
            }
        }
        val beta = p?.beta?.takeIf { it > 0 }
        val ereignisse = if (bericht) runCatching { computeExportEvents(symbol, name, de) }.getOrDefault(emptyList()) else emptyList()
        val szenarien = if (bericht && (szenZeilen.isNotEmpty() || krisen.isNotEmpty() || beta != null || ereignisse.isNotEmpty())) ExportDaten.SzenarienDaten(szenZeilen, krisen, beta, ereignisse) else null

        // Valuation against own history (only in the report): the same numbers as the app's card
        val historie = if (bericht && p != null && q != null) r.je("historie") { runCatching { loadExportHistory(state, symbol, p, q, jahre, mult) }.getOrDefault(emptyList()) } else emptyList()

        // [0.84] Form 144, Schedule 13D/13G and Form N-PX of the SEC (stored snapshot, with a contact address under Zugaenge also fetched fresh)
        val secStand = if (bericht) r.je("secformen") { runCatching { state.loadSecForms(symbol); state.secFormen.value[symbol] }.getOrNull() } else null
        val secVerkaeufe = secStand?.let { s ->
            app.tryfolio.market.SecFormen.announcedSales(s, Uhr.heute().minusDays(90).toString()).take(8)
        }.orEmpty()
        val secHalter = secStand?.let { s ->
            app.tryfolio.market.SecFormen.majorShareholders(s).filter { !app.tryfolio.engine.Runde9a.isOwnCompany(it.name, name) }.take(8)
        }.orEmpty()
        val secNpx = secStand?.npx?.takeIf { it.anzahl > 0 }
        // [0.84] Volatility cone from the daily closing prices of the whole listing (report)
        val kegel = if (bericht) runCatching { app.tryfolio.engine.VolaKegel084.calculate(langJob?.await().orEmpty().map { it.close }) }.getOrNull() else null

        // Valuation models (task q81b)
        val waageDaten = scaleExportData(e.waage, p, q, de, reihe, insiderErg.zeilen.isNotEmpty(), div?.rendite)
        val modellErg = if (p != null && jahre.isNotEmpty()) runCatching { computeModels(state, r, fx, riskFree, symbol, p, q, jahre, kurse, zins.lastOrNull()?.close, de, e.waage, brancheKgv, brancheDam != null, waageDaten) }.getOrNull() else null
        val wachstum = if (p != null) runCatching { computeGrowth(state, r, symbol, p, q, jahre, fx) }.getOrNull() else null
        val keineEinstufung = if (modellErg?.urteil != null && modellErg.urteil.einstufung.isNotBlank()) "" else if (modellErg?.urteil != null) ExportBericht.pluralText(de, "urteil.zuWenigKurz", modellErg.urteil.anzahl, Widerspruch.MIN_MODELLE_URTEIL.toString()) else when {
            p == null -> ExportTexte.text(de, "lk.kurz.profil")
            jahre.isEmpty() -> ExportTexte.text(de, "lk.kurz.jahre")
            else -> ExportTexte.text(de, "lk.kurz.wenig", listOf(modellErg?.gruende.orEmpty().ifBlank { ExportTexte.text(de, "grund.sonst") }))
        }

        val beschreibung = r.je("beschreibung|" + de) { runCatching { state.descriptionFor(symbol, p) }.getOrNull() }
        val alleNachrichten = e.news.distinctBy { it.id }
        val jetztMs = r.ms
        val auswahl = ExportHilfen.messagesFor(
            alleNachrichten.map { ExportHilfen.Meldung(it.title, it.source, it.published, it.summary) }, name, symbol, jetztMs,
            branche = p?.industry.orEmpty(),
        )
        // If a news item names an insider transaction that the app's sources do not list, the chapter Not included says so
        val insiderNachricht = if (insiderErg.zeilen.isEmpty()) auswahl.behalten.firstOrNull { Runde17x.mentionsInsiderTrade(it.titel) }?.titel else null
        val nachrichten = auswahl.behalten.map {
            ExportDaten.Nachricht(it.titel, it.quelle, if (it.ms > 0) ExportFormat.dateOf(it.ms, de, zone) else "")
        }

        // If a headline of the last four months reports a management change, the group section carries the note to check the lineup
        // Only filings related to the company (the same selection as in the Current block), not every headline of the history
        val bezogen = ExportHilfen.messagesFor(
            alleNachrichten.map { ExportHilfen.Meldung(it.title, it.source, it.published, it.summary) }, name, symbol, jetztMs, maxAnzahl = 40, branche = p?.industry.orEmpty(),
        ).behalten
        val wechsel = bezogen.filter { it.ms <= 0L || jetztMs - it.ms <= 120L * TAG_MS }.firstOrNull { ExportHilfen.isLeadershipChange(it.titel) }?.titel.orEmpty()
        // What happened recently: quarterly results with change versus the prior-year quarter, outlook versus expectation, price reaction, most important news
        val aktuell = if (bericht && p != null) runCatching {
            val qd = p.quartal
            val dollar = qd != null && (qd.umsatzWaehrung == "USD" || (qd.umsatzWaehrung == null && p.financialCurrency == "USD"))
            ExportAktuell.calculate(
                ExportAktuell.Eingabe(
                    quartal = ExportAktuell.latestQuarter(p.quarterly),
                    umsatzWachstum = p.revenueGrowth.takeIf { it != 0.0 }, gewinnWachstum = p.earningsGrowth.takeIf { it != 0.0 },
                    waehrung = p.financialCurrency, ausblick = ausblick,
                    erwartung = if (dollar) (qd?.umsatz?.mittel ?: qd?.umsatzMittel) else null,
                    kurs = jahrKurse.map { it.close }, kursZeit = jahrKurse.map { it.t }, kursWaehrung = zielWaehrung,
                    nachrichten = bezogen,
                    jetztMs = jetztMs, abruf = ExportBericht.datePart(formatMillis(r.ms, de, zone)), zeitZone = zone,
                ),
                de,
            )
        }.getOrNull() else null

        val ergebnis = ExportDaten(
            symbol = symbol, name = name, waehrung = zielWaehrung, kurs = kurs, aenderung = aenderung, stand = formatMillis(r.ms, de, zone),
            kurve = jahrKurse.map { it.close }, kurveVon = jahrKurse.firstOrNull()?.let { ExportFormat.dateOf(it.t, de, zone) }.orEmpty(),
            kurveBis = jahrKurse.lastOrNull()?.let { ExportFormat.dateOf(it.t, de, zone) }.orEmpty(),
            sektor = p?.sector?.takeIf { it.isNotBlank() }?.let { sx(de).sectorName(it) }.orEmpty(),
            branche = p?.industry?.takeIf { it.isNotBlank() }?.let { sx(de).sectorName(ExportHilfen.sectorOf(symbol, it)) }.orEmpty(),
            land = p?.country?.takeIf { it.isNotBlank() }?.let { sx(de).countryName(it) }.orEmpty(),
            mitarbeiter = p?.employees ?: 0, beschreibung = beschreibung?.text.orEmpty(), beschreibungWikipedia = beschreibung?.wikipedia == true,
            segmente = segmente, umsatzBericht = umsatzBericht, ausblick = ausblick, jahre = jahre, jahreWaehrung = p?.financialCurrency.orEmpty(),
            bilanzProfil = p?.takeIf { it.totalAssets > 0 && it.totalLiabilities > 0 }?.let { it.totalAssets to it.totalLiabilities },
            piotroski = piotroski, altman = altman, multiplikatoren = mult,
            modelle = modellErg?.zeilen.orEmpty(), urteil = modellErg?.urteil, wachstum = wachstum,
            analysten = analysten, revisionen = app.tryfolio.engine.Revisionen.allOf(p?.revisionen.orEmpty()), dividende = div, insider = insiderErg.zeilen, insiderQuellen = insiderErg.quellen, halter = insiderErg.halter, historie = historie, landRisiko = landDaten, konzern = konzernDaten,
            szenarien = szenarien, markt = marktDaten, nachrichten = nachrichten,
            kursStand = priceAsOfText(q, de, symbol), kurveZeit = jahrKurse.map { it.t }, kurveAktuell = reihe.letzterAktuell, keineEinstufung = keineEinstufung,
            eurJeEinheit = inEuro, nachrichtenGesamt = alleNachrichten.size, waage = waageDaten,
            secVerkaeufe = secVerkaeufe, secHalter = secHalter, npx = secNpx, basisNetz = basisNetz, kegel = kegel,
            letztesJahrEnde = p?.mehr?.jahrEnde?.takeIf { it > 0L }?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString() }.orEmpty(),
            firmentext = firmentext, umsatzAnteil = umsatzAnteil, kapital = kapital, aktuell = aktuell, umsatzLaender = umsatzLaender, modellNotizen = modellErg?.notizen.orEmpty(), fuehrungswechsel = wechsel,
            fdic = fdic, yahooGenutzt = yahooAktiv, zeitZone = zone.id,
        )
        ergebnis.quellen = sourcesBelongingTo(ExportBericht.sourceIds(ergebnis), de)
        ergebnis.quellenAufloeser = { ids -> sourcesBelongingTo(ids, de) }
        // Chapters that are missing, with the reason
        val da = ExportBericht.exportChapters(ergebnis).toSet()
        val fehlt = ArrayList<Pair<String, String>>()
        fun gapIn(k: ExportKapitel, text: String) { if (k !in da) fehlt += k.name to text }
        gapIn(ExportKapitel.BILANZ, ExportTexte.text(de, "lk.BILANZ"))
        gapIn(ExportKapitel.BEWERTUNG, ExportTexte.text(de, "lk.BEWERTUNG"))
        gapIn(
            ExportKapitel.MODELLE,
            when {
                p == null -> ExportTexte.text(de, "lk.MODELLE.profil")
                jahre.isEmpty() -> ExportTexte.text(de, "lk.MODELLE.jahre")
                else -> ExportTexte.text(de, "lk.MODELLE.wenig", listOf(modellErg?.gruende.orEmpty().ifBlank { ExportTexte.text(de, "grund.sonst") }))
            },
        )
        gapIn(ExportKapitel.DIVIDENDE, ExportTexte.text(de, "lk.DIVIDENDE"))
        gapIn(ExportKapitel.SZENARIEN, ExportTexte.text(de, "lk.SZENARIEN"))
        gapIn(ExportKapitel.LAND, p?.country?.takeIf { it.isNotBlank() }?.let { ExportTexte.text(de, "lk.LAND.land", listOf(sx(de).countryName(it))) } ?: ExportTexte.text(de, "lk.LAND"))
        gapIn(ExportKapitel.KONZERN, ExportTexte.text(de, "lk.KONZERN"))
        gapIn(ExportKapitel.INSIDER, if (insiderNachricht != null) ExportTexte.text(de, "lk.INSIDER.news", listOf(insiderNachricht)) else ExportTexte.text(de, "lk.INSIDER"))
        // Partial gaps: the chapter is there, part of it is missing (management, insider transactions, beta, metrics)
        // If members of management appear in the insider table, the gap says so (no management list), not "no persons"
        if (ExportKapitel.KONZERN in da && ergebnis.konzern?.leitung?.isEmpty() == true) fehlt += "LEITUNG" to ExportTexte.text(de, if (ergebnis.insider.isNotEmpty()) "lk.LEITUNG.insider" else "lk.LEITUNG")
        if (ExportKapitel.INSIDER in da && ergebnis.insider.isEmpty()) fehlt += "INSIDERGESCH" to ExportTexte.text(de, if (insiderNachricht != null) "lk.INSIDER.news" else "lk.INSIDERGESCH", listOf(insiderNachricht.orEmpty()))
        if (ExportKapitel.SZENARIEN in da && ergebnis.szenarien?.beta == null) fehlt += "BETA" to ExportTexte.text(de, "lk.BETA")
        if (p != null && p.sector.isBlank() && p.industry.isBlank()) fehlt += "BRANCHE" to ExportTexte.text(de, "lk.BRANCHE")
        if (ergebnis.dividende != null && ergebnis.dividende.quote == null) fehlt += "QUOTE" to ExportTexte.text(de, "lk.QUOTE")
        ergebnis.multiplikatoren?.takeIf { !it.leer }?.let { m ->
            val kz = ArrayList<String>()
            if (m.kgvErwartet == null && m.kgvErwartetAus == null) kz += if (de) "KGV erwartet" else "forward P/E"
            if (m.kbv == null) kz += if (de) "KBV" else "P/B"
            if (m.kuv == null) kz += if (de) "KUV" else "P/S"
            if (m.evEbitda == null) kz += "EV/EBITDA"
            if (kz.isNotEmpty()) fehlt += "KENNZAHLEN" to ExportTexte.text(de, "lk.KENNZAHLEN", listOf(kz.joinToString(", ")))
        }
        ergebnis.luecken = fehlt
        ergebnis
    }

    // ------------------------------------------------------------ Valuation models (task q81b)

    private fun assumptionText(a: Bewertungsmodelle.Annahme, bericht: String, de: Boolean): String = when (a.art.einheit) {
        Bewertungsmodelle.Einheit.PROZENT -> ExportFormat.percentOf(a.wert, 1, de)
        Bewertungsmodelle.Einheit.GELD -> ExportFormat.priceFor(a.wert, de) + " " + bericht
        Bewertungsmodelle.Einheit.FAKTOR -> ExportFormat.numberFrom(a.wert, 1, de) + "×"
        Bewertungsmodelle.Einheit.ZAHL -> if (a.art == Bewertungsmodelle.Art.JAHRE) BewertungsmodelleTexte.text(de, "jahre", listOf(ExportFormat.numberFrom(a.wert, 0, de)))
            else if (a.art == Bewertungsmodelle.Art.LEASING) app.tryfolio.i18n.Bewertung090Texte.text(de, if (a.wert > 0.5) "leasing.1" else "leasing.0") else ExportFormat.numberFrom(a.wert, 2, de)
    }

    // Justification of the rating: the sentence names the rule that actually triggered the verdict (range, balance, bank, otherwise the
    // base thresholds), so that verdict and justification name the same rule
    internal fun derivationSentence(h: Bewertungsmodelle.Herleitung, anzahl: Int, de: Boolean): String {
        fun marginOf(v: Double) = ExportFormat.smartPercent(v, de, true)
        return when {
            h.spanne > 0 -> ExportTexte.text(de, "urteil.grundSpanne", listOf(marginOf(h.marge), marginOf(-Bewertungsmodelle.SPANNE_MARGE_MIN), anzahl.toString()))
            h.falle -> ExportTexte.text(de, "urteil.grundFalle", listOf(marginOf(h.marge), ExportFormat.signedText((h.waage ?: 0).toDouble(), 0, de)))
            h.bankFalle -> ExportTexte.text(de, "urteil.grundBank", listOf(marginOf(h.marge)))
            else -> when (h.ergebnis) {
                Bewertungsmodelle.Einstufung.KAUFEN -> ExportTexte.text(de, "urteil.grundKaufen", listOf(marginOf(h.marge), marginOf(h.kaufenAb)))
                Bewertungsmodelle.Einstufung.VERKAUFEN -> ExportTexte.text(de, "urteil.grundVerkaufen", listOf(marginOf(h.marge), marginOf(h.verkaufenUnter)))
                else -> ExportTexte.text(de, "urteil.grundHalten", listOf(marginOf(h.marge), marginOf(h.verkaufenUnter), marginOf(h.kaufenAb)))
            }
        }
    }

    private fun assumptionText085(a: app.tryfolio.engine.Bewertungsmodelle085.Annahme, bericht: String, de: Boolean): String = when (a.art.einheit) {
        Bewertungsmodelle.Einheit.PROZENT -> ExportFormat.percentOf(a.wert, 1, de)
        Bewertungsmodelle.Einheit.GELD -> ExportFormat.priceFor(a.wert, de) + " " + bericht
        Bewertungsmodelle.Einheit.FAKTOR -> ExportFormat.numberFrom(a.wert, 1, de) + "×"
        Bewertungsmodelle.Einheit.ZAHL -> if (a.art == app.tryfolio.engine.Bewertungsmodelle085.Art.JAHRE || a.art == app.tryfolio.engine.Bewertungsmodelle085.Art.HALBWERTSZEIT)
            BewertungsmodelleTexte.text(de, "jahre", listOf(ExportFormat.numberFrom(a.wert, 0, de)))
        else if (a.art == app.tryfolio.engine.Bewertungsmodelle085.Art.LEASING) app.tryfolio.i18n.Bewertung090Texte.text(de, if (a.wert > 0.5) "leasing.1" else "leasing.0")
        else ExportFormat.numberFrom(a.wert, 2, de)
    }

    // gruende: the most frequent reasons why models cannot be computed, as text (empty if all could be computed)
    private class ModellErgebnis(val zeilen: List<ExportDaten.ModellZeile>, val urteil: ExportDaten.Urteil?, val gruende: String, val notizen: List<String> = emptyList())

    // One line per applicable model (inapplicable ones are dropped) and the overall verdict with rating, price target and margin of safety
    // US sector average of the P/E (Damodaran) for the security's sector; null without data
    private suspend fun damodaranPe(p: MarketApi.Profile): Double? = withContext(Dispatchers.Default) {
        runCatching { Damodaran.readFrom(app.tryfolio.market.Daten.text(Damodaran.DATEI))?.let { d -> Damodaran.sectorOf(d, p.industry)?.werte?.lastOrNull() } }.getOrNull()
    }

    // [0.83] P/E consistent with the price shown and LTM EPS, if both are positive and in the same currency; otherwise the provider's P/E
    internal fun consistentPe(kurs: Double?, eps: Double?, kursWaehrung: String, berichtWaehrung: String, anbieterKgv: Double?): Double? {
        val gleicheWaehrung = berichtWaehrung.isBlank() || kursWaehrung.isBlank() || berichtWaehrung == kursWaehrung
        if (gleicheWaehrung && kurs != null && kurs > 0.0 && kurs.isFinite() && eps != null && eps > 0.0 && eps.isFinite()) {
            return kurs / eps
        }
        return anbieterKgv
    }

    // [0.85 E-2] Compute the score (-100..+100) consistently from the balance's points shown (same formula as BullBear.waage)
    internal fun scaleValue(punkte: List<ExportDaten.WaagePunkt>): Int? {
        val plus = punkte.filter { it.dafuer }.sumOf { it.gewicht }
        val minus = punkte.filter { !it.dafuer }.sumOf { it.gewicht }
        if (plus + minus <= 0.0) return null
        return Math.round((plus - minus) / (plus + minus) * 100.0).toInt()
    }

    // The points of the security page's balance with weight and text in the language of the export (the balance comes with its points from
    // the page); null without a balance or without points
    // [RM-31] divRendite: dividend yield of the dividend chapter in percent (payments of the last twelve months divided by the price). The balance's
    // sentence names the same number instead of the provider's yield (3.2 versus 3.10 on one page).
    internal fun scaleExportData(w: app.tryfolio.engine.BullBear.Waage?, p: MarketApi.Profile?, q: Quote?, de: Boolean, reihe: ExportSchluss.Reihe, hatInsider: Boolean = true, divRendite: Double? = null): ExportDaten.WaageDaten? {
        if (w == null || w.punkte.isEmpty()) return null
        val waehrung = p?.financialCurrency?.ifBlank { null } ?: q?.nativeCurrency.orEmpty()
        val quartal = p?.let { ExportAktuell.latestQuarter(it.quarterly) }?.label?.takeIf { it.isNotBlank() }?.let { ExportAktuell.quarterName(it, de) }
        val schlusse = reihe.schluss.map { it.close }
        val punkte = w.punkte.mapNotNull { pt ->
            if (!hatInsider && (pt.schluessel == "INSIDER_KAUFEN" || pt.schluessel == "INSIDER_VERKAUFEN")) return@mapNotNull null
            val ptText = if (pt.kennzahl == app.tryfolio.engine.BullBear.Kennzahl.DIVIDENDE_SOLIDE && divRendite != null && divRendite > 0.0 && pt.werte.isNotEmpty()) {
                pt.copy(werte = listOf(divRendite) + pt.werte.drop(1))
            } else pt
            val text = runCatching { bullBearPointText(ptText, q?.nativeCurrency.orEmpty(), sx(de)) { v -> ExportFormat.compacted(v, de) + (if (waehrung.isBlank()) "" else " $waehrung") } }.getOrNull()
            // The changes of the quarterly results name their period: versus the prior-year quarter, [0.83] with the quarter if it is known
            val zeitraum = if (pt.schluessel in setOf("WACHSTUM", "SCHRUMPFT", "GEWINNWACHSTUM", "GEWINN_FAELLT"))
                " " + (if (quartal != null) ExportTexte.text(de, "waage.vorjahresquartalQ", listOf(quartal)) else ExportTexte.text(de, "waage.vorjahresquartal")) else ""
            if (text.isNullOrBlank()) null else {
                val fertig = when (pt.schluessel) {
                    // [0.83] The balance's price decline computes against the source's 52-week high (intraday high). In the export the distance to the
                    // highest closing price of the chart is shown, so that the percentage matches the numbers of the page
                    "WEIT_UNTER_HOCH" -> ExportSchluss.distanceToHigh(schlusse, q?.let { it.nativePrice.takeIf { n -> n > 0 } ?: it.price } ?: 0.0)
                        ?.takeIf { it < 0.0 }?.let { ExportTexte.text(de, "waage.untenHoch", listOf(ExportFormat.shareOf(-it, 0, de))) } ?: text
                    // [0.83] Price targets name the currency like the rest of the page (code instead of symbol)
                    "ANALYSTEN_POSITIV", "ANALYSTEN_SKEPTISCH", "ANALYSTEN_VERHALTEN" -> appendCurrencyCode(text, q?.nativeCurrency.orEmpty())
                    else -> text
                }
                ExportDaten.WaagePunkt(pt.seite == app.tryfolio.engine.BullBear.Seite.BULL, pt.gewicht, fertig + zeitraum, pt.schluessel)
            }
        }
        val wert = scaleValue(punkte) ?: return null
        return ExportDaten.WaageDaten(wert, punkte)
    }

    // [0.85 E-1] "Kursziel 3,50 $" -> "Kursziel 3,50 USD", "target $185.00" -> "target USD 185.00": replace currency symbols after and before numbers with the code
    internal fun appendCurrencyCode(text: String, waehrung: String): String {
        if (waehrung.length != 3 || waehrung != waehrung.uppercase()) return text
        val zeichen = app.tryfolio.engine.Derivatives.currencySymbol(waehrung)
        if (zeichen == waehrung) return text
        val esc = Regex.escape(zeichen)
        val nach = Regex("(?<=\\d)[ \\u00A0]$esc").replace(text, " $waehrung")
        return Regex("(?<!\\p{L})$esc[ \\u00A0]?(?=\\d)").replace(nach, "$waehrung ")
    }

    // [0.86] Priced-in and past growth with the same computation and the same inputs as the valuation line of the page
    // (provider's P/E, profile's dividend yield, sector P/E from the catalog values, profile's earnings, average at earnings peak)
    private suspend fun computeGrowth(
        state: AppState, r: ExportRoh<ExportEingang>, symbol: String, p: MarketApi.Profile, q: Quote?, jahre: List<Qualitaet.Jahr>, fx: Map<String, Double>,
    ): ExportDaten.Wachstum? {
        val branche = r.je("brancheKgvSeite") { runCatching { sectorPe(state, symbol) }.getOrNull() }
        val lage = assessValuation(p, q, branche) ?: return null
        val seite = SeitenWaehrung(Fmt.anzeigeWaehrung, fx)
        val schnitt = if (p.jeAktieGesperrt || jahre.isEmpty()) null else {
            val handel = q?.nativeCurrency.orEmpty()
            val bericht = jahre.last().waehrung.ifBlank { p.financialCurrency }.ifBlank { handel }
            priceInReportCurrency(q?.nativePrice ?: 0.0, handel, bericht, seite)?.let { k ->
                val splits = if (GewinnSchnitt.isSplitSuspected(jahre, p.mehr.aktien)) r.je("splits") { rethrowCancellation { state.market.splits(symbol) }.getOrNull().orEmpty() } else emptyList()
                GewinnSchnitt.computeFrom(jahre, splits, p.mehr.aktien, k)
            }
        }
        val (noetig, _) = requiredGrowthFor(lage, p, schnitt)
        return ExportDaten.Wachstum(noetig, lage.zielKgv, lage.bisher, lage.von, lage.bis, lage.erwartet)
    }

    // One line per applicable model (inapplicable ones are dropped) and the overall verdict with rating, price target and margin of safety
    private suspend fun computeModels(
        state: AppState, r: ExportRoh<ExportEingang>, fx: Map<String, Double>, riskFree: Double,
        symbol: String, p: MarketApi.Profile, q: Quote?, jahre: List<Qualitaet.Jahr>, kurse: List<Candle>, tnx: Double?, de: Boolean,
        waage: app.tryfolio.engine.BullBear.Waage? = null, brancheKgv: Double? = null, brancheDam: Boolean = false, waageDaten: ExportDaten.WaageDaten? = null,
    ): ModellErgebnis {
        fun bt(key: String, vararg w: String) = BewertungsmodelleTexte.text(de, key, w.toList())
        val seite = SeitenWaehrung(Fmt.anzeigeWaehrung, fx)
        // [0.90] The same input as the security page: one shared loading function (interest rates, prices, SEC reference dates, dividends, splits), no copy
        val daten = loadModelData(state, symbol, q, p, jahre)
        val lage = modelInput(p, q, jahre, seite, riskFree * 100.0, daten, brancheKgv, countryPremiumFor(p.country))
        // [0.86] Balance of the verdict: the same (possibly filtered) value that is derived in the PDF
        val effektiveWaage = when {
            waageDaten != null -> waageDaten.wert
            waage != null && waage.punkte.isEmpty() -> waage.wert
            else -> null
        }
        // One source for model set, median and verdict: the same function as the security page (base and additional models)
        val aus = Bewertungsmodelle085.evaluate(lage.eingabe, effektiveWaage, areMetricsMissing(p, q))
        val ergebnisse = aus.basis
        val kurs = lage.eingabe.kurs
        val bericht = lage.bericht
        // Only the models that also count in median and range (without Net-Net): "Alle 8" (All 8) and "von 9 gezeigt" (of 9 shown) were contradictory
        val zeilenBasis = aus.zaehlendeBasis.filter { it.anwendbar && it.wertJeAktie != null && it.modell.gesamt }.map { e ->
            val v = e.wertJeAktie ?: 0.0
            ExportDaten.ModellZeile(
                bt("m." + e.modell.name), ExportFormat.priceFor(v, de) + " " + bericht,
                e.annahmen.joinToString(", ") { a ->
                    // [3011] Fallback to the annual financial statements: note instead of number
                    if (a.art == Bewertungsmodelle.Art.ABSCHLUSS_STATT_TTM) return@joinToString app.tryfolio.i18n.Offene3011Texte.text(de, "bm.abschlussExport")
                    (if (e.modell == Bewertungsmodelle.Modell.KGV_BRANCHE && a.art == Bewertungsmodelle.Art.KGV) ExportTexte.text(de, if (brancheDam) "modelle.brancheDamodaran" else "bew.brancheQuelle")
                    else if (a.art == Bewertungsmodelle.Art.JAHRE) ExportTexte.text(de, "a.zeitraum") else bt("a." + a.art.name).ifBlank { app.tryfolio.i18n.Bewertung090Texte.text(de, "a." + a.art.name) }) +
                        " " + assumptionText(a, bericht, de)
                },
                // Margin per model with the same reference as the margin of safety: (value minus price) divided by value
                Bewertungsmodelle.safetyMarginPerModel(v, kurs)?.let { ExportBericht.marginText(it, de) }.orEmpty(),
                v,
            )
        }
        // Additional models (EV/FCF, entity FCF, EVA, REIT, dividend H-model): count in median and range as on the page
        val zeilenErweitert = aus.zaehlendeErweiterung.map { e ->
            val v = e.wertJeAktie ?: 0.0
            ExportDaten.ModellZeile(
                Bewertungsmodelle085Texte.text(de, "m." + e.modell.name).ifBlank { app.tryfolio.i18n.Bewertung090Texte.text(de, "m." + e.modell.name) }, ExportFormat.priceFor(v, de) + " " + bericht,
                e.annahmen.joinToString(", ") { a ->
                    Bewertungsmodelle085Texte.text(de, "a." + a.art.name).ifBlank { app.tryfolio.i18n.Bewertung090Texte.text(de, "a." + a.art.name) } + " " + assumptionText085(a, bericht, de)
                },
                Bewertungsmodelle.safetyMarginPerModel(v, kurs)?.let { ExportBericht.marginText(it, de) }.orEmpty(),
                v,
            )
        }
        val zeilen = zeilenBasis + zeilenErweitert
        // Computation of the earnings value: EPS divided by cost of capital, plus cash minus financial debt per share (otherwise the value does not match the formula)
        val notizen = ArrayList<String>()
        if (daten.vorlaeufig) notizen += app.tryfolio.i18n.Bewertung090Texte.text(de, "vorlaeufig.satz")
        ergebnisse.firstOrNull { it.modell == Bewertungsmodelle.Modell.EPV && it.anwendbar && it.wertJeAktie != null }?.let { ep ->
            val v = ep.wertJeAktie ?: return@let
            val kk = ep.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.KAPITALKOSTEN }?.wert
            val eps = ep.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.GEWINN_JE_AKTIE }?.wert
            if (kk != null && eps != null) ExportHilfen.earningsValueCalculation(eps, kk, v, bericht, de)?.let { notizen += it }
        }
        // Time reference of the book value (fiscal year) versus the provider's P/B
        ergebnisse.firstOrNull { it.modell == Bewertungsmodelle.Modell.GRAHAM_ZAHL && it.anwendbar }?.let { gz ->
            val bw = gz.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.BUCHWERT_JE_AKTIE }?.wert
            ExportHilfen.bookValueNote(bw, kurs, p.priceToBook.takeIf { it > 0.0 }, jahre.lastOrNull()?.ende?.take(4), bericht, de)?.let { notizen += it }
        }
        val gruende = ergebnisse.filter { !it.anwendbar }.mapNotNull { it.grund }.groupingBy { it }.eachCount().entries
            .sortedByDescending { it.value }.take(2).map { ExportTexte.text(de, "grund." + it.key.name).ifBlank { ExportTexte.text(de, "grund.sonst") } }
            .distinct().joinToString(", ")
        // [0.85 E-2] Overall verdict computes with the same (possibly filtered) balance value that is derived in the PDF (determined above)
        val effektiveStufe = effektiveWaage?.let { wv ->
            when {
                wv <= -50 -> app.tryfolio.engine.BullBear.Stufe.KLAR_DAGEGEN
                wv < -15 -> app.tryfolio.engine.BullBear.Stufe.EHER_DAGEGEN
                wv <= 15 -> app.tryfolio.engine.BullBear.Stufe.AUSGEWOGEN
                wv < 50 -> app.tryfolio.engine.BullBear.Stufe.EHER_DAFUER
                else -> app.tryfolio.engine.BullBear.Stufe.KLAR_DAFUER
            }
        }
        val g = aus.gesamt
        val urteil = g?.let {
            val herl = it.herleitung
            fun marginOf(v: Double) = ExportFormat.smartPercent(v, de, true)
            // A verdict needs at least four models with a value (Bewertungsmodelle.SPANNE_MIN_MODELLE); below that only the range is shown, with reason
            val tragfaehig = Runde17x.isVerdictViable(it.anzahl)
            val werteAlle = aus.werte
            val lagKurs = Runde17x.situationOf(kurs, werteAlle)
            val streu = aus.streuFaktor
            val grund = if (!tragfaehig) ExportBericht.pluralText(de, "urteil.zuWenig", it.anzahl, Widerspruch.MIN_MODELLE_URTEIL.toString()) else herl?.let { h ->
                // The sentence names the rule that actually triggered the verdict (range, balance, bank), not only the base thresholds
                val satz = derivationSentence(h, it.anzahl, de)
                if (h.waage != null && h.spanne == 0 && !h.falle && !h.bankFalle && Bewertungsmodelle.isStatedThresholdShifted(h.kaufenAb, h.verkaufenUnter, h.ergebnis)) {
                    val w = ExportFormat.signedText(h.waage.toDouble(), 0, de)
                    satz + " " + (if (waageDaten != null) ExportTexte.text(de, "urteil.grundWaage", listOf(w, ExportFormat.numberFrom(waageDaten.dafuer, 1, de), ExportFormat.numberFrom(waageDaten.dagegen, 1, de)))
                    else ExportTexte.text(de, "urteil.grundWaage0", listOf(w)))
                } else satz
            }.orEmpty()
            // The classification names where the price stands against all model values if it lies outside them (otherwise "fairly valued" would appear next to a price above all values)
            val einordnung = when {
                !tragfaehig -> ""
                lagKurs == 1 -> ExportTexte.text(de, "urteil.ueberAlle")
                lagKurs == -1 -> ExportTexte.text(de, "urteil.unterAlle")
                else -> ""
            }
            val warnung = if (tragfaehig) streu?.takeIf { f -> f > Runde17x.STREUUNG_WARNUNG }?.let { f -> ExportTexte.text(de, "urteil.uneinig", listOf(ExportFormat.numberFrom(f, 1, de))) }.orEmpty() else ""
            // For Inconsistent (spread above the report's limit) the derivation ends in "Uneinheitlich" (Inconsistent) and names the median alone in one sentence
            // The same spread as ExportBericht.dispersionOf(d)
            val streuBericht = aus.streuFaktor
            val uneinheitlichDa = tragfaehig && aus.uneinheitlich
            val medianAussage = if (!uneinheitlichDa) "" else (it.einstufung?.let { s -> bt("stufe." + s.name) }.orEmpty())
            val herleitungListe = if (!tragfaehig) emptyList() else BewertungsmodelleTexte.ratingDerivation(
                de, it, ExportFormat.priceFor(it.median, de) + " " + bericht, kurs?.let { k -> ExportFormat.priceFor(k, de) + " " + bericht } ?: "–",
                effektiveStufe?.let { st -> sx(de).bbLevel(st.ordinal) },
                { v -> ExportFormat.smartPercent(v, de) }, { v -> ExportFormat.smartPercent(v, de, true) }, { v -> ExportFormat.numberFrom(v, 1, de) },
                uneinheitlich = if (uneinheitlichDa) (streuBericht ?: 0.0) to medianAussage else null,
            )
            ExportDaten.Urteil(
                einstufung = if (tragfaehig) it.einstufung?.let { s -> bt("stufe." + s.name) }.orEmpty() else "", kursziel = it.kursziel,
                sicherheitsmarge = it.sicherheitsmarge?.let { m -> m / 100.0 },
                einordnung = einordnung,
                methode = ExportTexte.text(de, "urteil.methodeText", listOf(it.anzahl.toString())),
                spanne = ExportFormat.priceFor(it.unten, de) + (if (de) " bis " else " to ") + ExportFormat.priceFor(it.oben, de) + " " + bericht,
                waehrung = bericht,
                stufe = if (tragfaehig) it.einstufung else null,
                herleitung = herleitungListe, medianAussage = medianAussage,
                grenzen = BewertungsmodelleTexte.boundsOf(de) { v -> ExportFormat.percentOf(v, 0, de) },
                grenzeKurz = if (tragfaehig) BewertungsmodelleTexte.shortLimitText(de, it.einordnung) else "",
                spanneAlle = if (werteAlle.size >= 2) ExportFormat.priceFor(werteAlle.min(), de) + (if (de) " bis " else " to ") + ExportFormat.priceFor(werteAlle.max(), de) + " " + bericht else "",
                grund = grund, anzahl = it.anzahl, warnung = warnung, spread = aus.streuFaktor,
            )
        }
        return ModellErgebnis(zeilen, urteil, gruende, notizen)
    }

    // ------------------------------------------------------------ Insiders and large holders

    // sekRoh: the names as the SEC writes them (lowercase), so that the same names become equally readable elsewhere
    private class InsiderErgebnis(val zeilen: List<ExportDaten.InsiderZeile>, val quellen: List<String>, val halter: List<ExportDaten.Halter>, val sekRoh: Set<String> = emptySet())

    // [0.83] BaFin fetch in the export: network fetch with time limit and safe fallback to the local data
    internal suspend fun bafinForExport(
        mitNetz: Boolean,
        laden: suspend (Boolean) -> Bafin.Datei?,
        lokal: () -> Bafin.Datei?,
        zeitgrenzeMs: Long = 15_000L,
    ): Bafin.Datei? {
        if (mitNetz) {
            val frisch = rethrowCancellation { withTimeoutOrNull(zeitgrenzeMs) { laden(true) } }.getOrNull()
            if (frisch != null) return frisch
        }
        return lokal() ?: rethrowCancellation { laden(false) }.getOrNull()
    }

    // [0.85 R-1] Localize the BaFin role into DE and EN; empty for anonymized closely associated persons (the name already carries the role)
    internal fun bafinRoleName(rolle: String, nahestehend: Boolean, de: Boolean): String {
        if (nahestehend) return ""
        if (de) return rolle
        return when (rolle.trim().lowercase()) {
            "vorstand" -> "Management board"
            "aufsichtsrat" -> "Supervisory board"
            "in enger beziehung" -> "Closely associated"
            "geschäftsführer", "geschäftsführung" -> "Managing director"
            "verwaltungsrat" -> "Board of directors"
            "sonstige führungsperson" -> "Other executive"
            else -> rolle
        }
    }

    // [0.85 R-1] EU/world insider role: empty for closely associated persons (no redundancy), for r == "N" "Nahestehende Person" (Closely associated person) instead of the SEC's "Grossaktionaer" (Major shareholder)
    internal fun euRole(rolle: String, titel: String, nahestehend: Boolean, de: Boolean): String {
        if (nahestehend) return ""
        if (titel.isNotBlank()) return titel
        if (rolle == "N") return ExportTexte.text(de, "rolle.euN")
        return ExportTexte.text(de, "rolle." + rolle)
    }

    private suspend fun loadInsiderExport(
        state: AppState, r: ExportRoh<ExportEingang>, symbol: String, isin: String, name: String, sec: SecInsider.Datei?, bericht: Boolean, de: Boolean,
    ): InsiderErgebnis {
        val ab = Uhr.heute().minusDays(365).toString()
        val zeilen = ArrayList<ExportDaten.InsiderZeile>()
        val quellen = LinkedHashSet<String>()
        // SEC (US filings, stored snapshot)
        // For a listing outside the USA (H7H.F, UBER.WA) the SEC lists the company under the issuer's ticker
        val kuerzel = ExportHilfen.secTicker(symbol, isin, name, sec?.geschaefte.orEmpty().map { it.k to it.e }.distinct())
        val sekRoh = HashSet<String>()
        for (g in sec?.geschaefte.orEmpty()) {
            if (!g.k.equals(kuerzel, true) || g.d < ab) continue
            sekRoh += g.person.lowercase()
            zeilen += ExportDaten.InsiderZeile(g.d, InsiderAnzeige.personOf(g.p), InsiderAnzeige.titleOf(g.t.ifBlank { ExportTexte.text(de, "rolle." + g.r) }, de), g.kauf, g.wert.takeIf { it > 0 }, "USD")
            quellen += "sec"
        }
        // BaFin (Germany): managers' transactions and voting rights filings
        val bafin = r.je("bafin") {
            bafinForExport(
                mitNetz = bericht && isin.isNotBlank() && !isin.startsWith("US"),
                laden = { netz -> state.loadBafin(netz = netz, isin = isin) },
                lokal = { state.bafin.value },
            )
        }
        var halter = emptyList<ExportDaten.Halter>()
        if (bafin != null) {
            for (g in bafin.eigengeschaefte) {
                val meins = (isin.isNotBlank() && g.isin == isin) || g.k == symbol
                if (!meins || g.d < ab || !(g.kauf || g.verkauf) || !(g.i.isBlank() || g.i.equals("Aktie", true))) continue
                zeilen += ExportDaten.InsiderZeile(
                    g.d, ExportHilfen.personName(ExportHilfen.normalizedName(Nahestehend.displayOf(g.p, de = de))),
                    bafinRoleName(g.r, Nahestehend.isWarHeadline(g.p), de), g.kauf, g.vol?.takeIf { it > 0 }, g.w.ifBlank { "EUR" }, g.pk,
                )
                quellen += "bafin"
            }
            val roh = Bafin.stakesIn(name, bafin.stimmrechte).take(10)
            val zweiJahre = Uhr.heute().minusYears(2).toString()
            fun oldOne(d: String) = d.length >= 10 && d.take(10) < zweiJahre
            // Filings with the same stake are attributions of the same voting rights (family, holding company): one line with the number;
            // filings older than two years carry a grey date
            halter = Runde17x.holderGroups(roh.map { Triple(ExportHilfen.personName(ExportHilfen.normalizedName(it.m)), it.gesamt, it.d) }).flatMap { gr ->
                if (gr.anzahl >= 3) listOf(ExportDaten.Halter(ExportTexte.text(de, "halter.gruppe", listOf(gr.erster, (gr.anzahl - 1).toString())), gr.anteil, gr.datum, gr.anzahl, oldOne(gr.datum)))
                else gr.stellen.map { i -> ExportDaten.Halter(ExportHilfen.personName(ExportHilfen.normalizedName(roh[i].m)), roh[i].gesamt, roh[i].d, 1, oldOne(roh[i].d)) }
            }
            if (halter.isNotEmpty()) quellen += "bafin"
        }
        // Registers of further countries and worldwide (like the page's "Insider" card)
        val boerse = InsiderWelt.placeOffset(symbol, isin)
        val eu: List<EuInsider.Geschaeft> = r.je("eu") { runCatching {
            if (boerse != null) {
                if (bericht) state.loadWorldInsiders(symbol, isin)
                state.weltInsider.value[symbol]?.second.orEmpty()
            } else if (isin.length == 12) {
                isin.take(2).uppercase().takeIf { it !in EuInsider.LAENDER }?.let { runCatching { state.loadEuInsiders(it, netz = false) } }
                val land0 = EuInsider.countryForIsin(isin)
                for (land in listOfNotNull(land0).ifEmpty { EuInsider.LAENDER }) {
                    val d = runCatching { state.loadEuInsiders(land, netz = false) }.getOrNull() ?: continue
                    if (bericht && (land0 == land || d.geschaefte.any { it.isin == isin })) runCatching { state.loadEuInsiders(land) }
                }
                state.euInsider.value.values.maxByOrNull { l -> l.geschaefte.count { it.isin == isin } }?.geschaefte.orEmpty().filter { it.isin == isin }
            } else emptyList()
        }.getOrDefault(emptyList()) }
        for (g in eu) {
            if (g.d < ab || !(g.kauf || g.verkauf)) continue
            zeilen += ExportDaten.InsiderZeile(
                g.d, ExportHilfen.personName(ExportHilfen.normalizedName(Nahestehend.displayOf(g.p, g.e, de))),
                euRole(g.r, g.t, Nahestehend.isWarHeadline(g.p), de), g.kauf, g.wert.takeIf { it > 0 }, g.w.ifBlank { "EUR" }, g.pk,
            )
            quellen += if (boerse != null) "welt" else "europa"
        }
        return InsiderErgebnis(zeilen.sortedByDescending { it.datum }, quellen.toList(), halter, sekRoh)
    }

    // ------------------------------------------------------------ Multiples over the years

    // [0.84] Lines of the basic network (role, name, value), without network fetch, from catalog, 13F and ETF holdings
    private fun basicNetworkRows(symbol: String, name: String, de: Boolean): List<Triple<String, String, String>> {
        val basis = app.tryfolio.engine.Netz.basisOf()
        val firma = networkNode(basis, symbol, name)
        val g0 = mergedNetworkGraph(basis, firma, null)
        val erg = app.tryfolio.engine.NetzBasis.supplement(firma, g0, NetzAnzeige.heute(), app.tryfolio.data.AssetType.STOCK)
        if (!erg.istBasis) return emptyList()
        return erg.graph.edgesOf(firma.id).filter { app.tryfolio.engine.NetzBasis.isBaseEdge(it) }.mapNotNull { k ->
            val andere = erg.graph.knoten[if (k.von == firma.id) k.nach else k.von] ?: return@mapNotNull null
            val art = k.id.removePrefix(app.tryfolio.engine.NetzBasis.PRAEFIX).substringBefore(':')
            val rolle = ExportTexte.text(de, "basis." + art).ifBlank { return@mapNotNull null }
            val wert = k.umfang?.takeIf { it.einheit == app.tryfolio.engine.Netz.Einheit.USD && it.wert > 0.0 }?.let { ExportFormat.compacted(it.wert, de) + " USD" }.orEmpty()
            Triple(rolle, andere.displayOf(de), wert)
        }
    }

    // Valuation against own history: source and computation of the card in the app (spannenLader, Historie078.bandView), view "Alle" (All)
    // without hidden reference dates, plus the periods 3, 5 and 10 years. The multiple in the Valuation chapter is shown alongside if it differs.
    private suspend fun loadExportHistory(
        state: AppState, symbol: String, p: MarketApi.Profile, q: Quote, jahre: List<Qualitaet.Jahr>, mult: ExportDaten.Multiplikatoren?,
    ): List<ExportDaten.Historie> =
        spannenLader(state, symbol, q, p, state.settingsFlow.value.secKontakt, jahre).mapNotNull { z ->
            val kapitel = when (z.art) {
                Historie078.Art.KGV -> mult?.kgv
                Historie078.Art.KUV -> mult?.kuv
                Historie078.Art.EV_EBITDA -> mult?.evEbitda
                Historie078.Art.KBV -> mult?.kbv
                Historie078.Art.KCV -> null
            }
            bandExportData(z, kapitel)
        }

    // ------------------------------------------------------------ Events without a number (Taiwan, Hormuz, embargo)

    // All three if the stock is affected by at least one in the impact directory; otherwise none
    private fun computeExportEvents(symbol: String, name: String, de: Boolean): List<ExportDaten.Ereignis> {
        val index = Einflussverzeichnis.geladen
        val bestand = listOf(Einflussverzeichnis.Bestand(catalogStockPicture(symbol), name, 1.0))
        val heute = Uhr.heute().toEpochDay()
        val liste = Szenarien.Ereignis.entries.map { e ->
            val b = Szenarien.eventOf(e, index, bestand, heute).betroffen.firstOrNull()
            val detail = when {
                b == null -> ""
                b.rohstoffe.isNotEmpty() -> sx(de).szNeeds(b.rohstoffe.joinToString(", ") { if (de) it.de else it.en.lowercase() })
                // The evidence exists only in German, where there is no English text it is omitted in the English version
                else -> if (de) b.beleg else b.belegEn
            }
            ExportDaten.Ereignis(ExportTexte.text(de, "ev." + e.name), b != null, detail)
        }
        return if (liste.any { it.betroffen }) liste else emptyList()
    }

    // ------------------------------------------------------------ Sources from the app's source list

    private fun splitNameAndLicense(text: String): Pair<String, String> {
        val i = text.indexOf(" (")
        return if (i < 0) text to "" else text.substring(0, i) to text.substring(i + 2).removeSuffix(")")
    }

    // Name and license per id from Quellenbuendel.ARTEN and the data sources page (S.dqName, S.dqLicense); the sources of
    // country risk with the license statement of the country sheets (requiredSource)
    internal fun sourcesBelongingTo(ids: List<String>, de: Boolean): List<Pair<String, String>> = rawSourceList(ids, de).map { (n, l) ->
        n to (if (l.startsWith("Gemeinfrei") || l.startsWith("Public domain")) l.replaceFirstChar { it.lowercase() } else l)
    }

    private fun rawSourceList(ids: List<String>, de: Boolean): List<Pair<String, String>> = ids.mapNotNull { id ->
        when (id) {
            "land:worldbank" -> requiredSource("Weltbank", "https://data.worldbank.org", de)?.let { splitNameAndLicense(it.name) }
            "land:ucdp" -> requiredSource("UCDP", "https://ucdp.uu.se", de)?.let { splitNameAndLicense(it.name) }
            "land:opensanctions" -> requiredSource("OpenSanctions", "https://www.opensanctions.org", de)?.let { splitNameAndLicense(it.name) }
            "land:sanktionen" -> ExportTexte.text(de, "q.sanktionen") to ExportTexte.text(de, "lic.amtlich")
            "land:reise" -> ExportTexte.text(de, "q.reise") to ExportTexte.text(de, "lic.gemeinfrei")
            "land:factbook" -> ExportTexte.text(de, "q.factbook") to ExportTexte.text(de, "lic.gemeinfrei")
            "cboe" -> ExportTexte.text(de, "q.cboe") to ExportTexte.text(de, "lic.cboe")
            "damodaran" -> ExportTexte.text(de, "q.damodaran") to ExportTexte.text(de, "lic.damodaran")
            "fdic" -> ExportTexte.text(de, "q.fdic") to ExportTexte.text(de, "lic.gemeinfrei")
            "news" -> ExportTexte.text(de, "q.nachrichten") to ExportTexte.text(de, "lic.titel")
            "modelle" -> ExportTexte.text(de, "q.modelle") to ExportTexte.text(de, "lic.eigen")
            "mempool" -> app.tryfolio.market.MempoolSpaceApi.QUELLE_NAME to ""
            else -> Quellenbuendel.ARTEN.firstOrNull { it.id == id }?.let { a -> (if (id == "yahoo") "Yahoo Finance" else sx(de).dqName(id)) to (if (a.lizenz == Quellenbuendel.Lizenz.GEMEINFREI) ExportTexte.text(de, "lic.gemeinfrei") else sx(de).dqLicense(a.lizenz)) }
        }
    }
}
