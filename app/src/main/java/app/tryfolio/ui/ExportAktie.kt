package app.tryfolio.ui

import app.tryfolio.ausblickDerFirma
import app.tryfolio.firmentextDerFirma
import app.tryfolio.umsatzAnteilDerBranche
import app.tryfolio.kapitalverwendung
import app.tryfolio.kursfaktoren
import app.tryfolio.firmenbericht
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
import app.tryfolio.kapitalUmfeld
import app.tryfolio.bazinZiel
import app.tryfolio.residualBleibt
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
import app.tryfolio.finderLandRisiko
import app.tryfolio.i18n.BewertungsmodelleTexte
import app.tryfolio.i18n.Bewertungsmodelle085Texte
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.PolitikTexte
import app.tryfolio.i18n.S
import app.tryfolio.konzernGespeichert
import app.tryfolio.konzernKuerzel
import app.tryfolio.konzernLaden
import app.tryfolio.konzernSegmente
import app.tryfolio.katalogWertbild
import app.tryfolio.market.Bafin
import app.tryfolio.market.EuInsider
import app.tryfolio.market.FdicApi
import app.tryfolio.market.Historie078Abruf
import app.tryfolio.market.InsiderWelt
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Nahestehend
import app.tryfolio.market.SecInsider
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.plattform.exportBildMoeglich
import app.tryfolio.plattform.rememberSpeichernBytes
import app.tryfolio.plattform.seiteAlsPng
import app.tryfolio.szenarienMessungen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

// Aktie exportieren (Kopfzeile der Wertpapierseite): Kurzuebersicht als Bild oder PDF, Bericht als PDF. Die Seite laedt vor dem
// Export einmal, was ihr fehlt (gespeicherte Staende zuerst), und baut daraus ExportDaten; Seitenaufbau und PDF stehen in
// engine/ExportBericht.kt und engine/ExportSeiten.kt, das Bild entsteht in plattform/Seitenausgabe.kt.

internal enum class ExportArt { KURZ_BILD, KURZ_PDF, BERICHT_PDF, DOSSIER }

// Was die Seite schon geladen hat
// waage: Waage aus dem Fuer und Wider der Seite (fliesst in die Einstufung der Modelle ein), null ohne
// typ: Art des Wertpapiers; ETF und Kryptowerte bekommen die Kurzuebersicht mit ihren Kennzahlen, keinen Bericht
internal class ExportEingang(
    val quote: Quote?, val profile: MarketApi.Profile?, val news: List<MarketApi.NewsItem>, val waage: app.tryfolio.engine.BullBear.Waage? = null,
    val typ: app.tryfolio.data.AssetType? = null,
) {
    val mitBericht: Boolean get() = typ == null || typ == app.tryfolio.data.AssetType.STOCK
}

// vorschau: das fertige Bild (Bytes, Dateiname) in der Vorschau vor dem Speichern, ui/BildVorschau.kt
// art: was gerade erstellt wird (fuer den Text im Fortschrittsfenster), abbrechen: bricht die Erstellung ab
internal class AktienExport(
    val menue: MutableState<Boolean>, val laeuft: MutableState<Boolean>, val vorschau: MutableState<Pair<ByteArray, String>?>,
    val art: MutableState<ExportArt?>, val abbrechen: () -> Unit, val mitBericht: () -> Boolean, val starten: (ExportArt) -> Unit,
)

// Laenger als das darf keine Erstellung dauern: Danach bricht sie mit einer Meldung ab (der Bericht laedt Konzern, Kurshistorie und Register)
private const val ERSTELLEN_GRENZE_MS = 150_000L

@Composable
// bereit: wartet (hoechstens bis die Frist der Seite ablaeuft) auf Waage und Insider-Stand der Seite, damit ein frueher Export vollstaendig ist; danach wird die Eingabe gelesen
internal fun rememberAktienExport(state: AppState, symbol: String, name: String, bereit: suspend () -> Unit = {}, eingang: () -> ExportEingang): AktienExport {
    val scope = rememberCoroutineScope()
    val zwischenablage = androidx.compose.ui.platform.LocalClipboardManager.current
    val menue = remember { mutableStateOf(false) }
    val laeuft = remember { mutableStateOf(false) }
    val art = remember { mutableStateOf<ExportArt?>(null) }
    val job = remember { arrayOfNulls<Job>(1) }
    // Die fertige Datei liegt im Prozess und nicht im Aufbau der Seite: Wird die Seite waehrend der Zielwahl des Systems neu aufgebaut
    // (Drehen, Speicherknappheit), bekommt die Rueckmeldung des Systems sie trotzdem (B9, sonst blieb eine leere Datei zurueck)
    val ausgabe = ExportAblage.platz
    val melden: (Boolean) -> Unit = { ok -> if (!ok) state.showToast(S.exportFailed) }
    val pdf by rememberUpdatedState(rememberSpeichernBytes({ ausgabe[0] }, "application/pdf", melden))
    val vorschau = remember { mutableStateOf<Pair<ByteArray, String>?>(null) }
    val aktuell by rememberUpdatedState(eingang)
    return remember(symbol, name) {
        val abbrechen = { job[0]?.cancel(); Unit }
        AktienExport(menue, laeuft, vorschau, art, abbrechen, { aktuell().mitBericht }) { wahl ->
            if (laeuft.value) { state.showToast(ExportTexte.t("laeuftNoch")); return@AktienExport }
            laeuft.value = true
            art.value = wahl
            job[0] = scope.launch {
                // [0.90] Waage und Insider der Seite kommen mit ihrem Netzstand (bis INSIDER_FRIST_MS nach dem Oeffnen); ein Export davor wartet, statt sie ohne zu schreiben
                try { bereit() } catch (z: kotlinx.coroutines.CancellationException) { laeuft.value = false; art.value = null; throw z } catch (_: Throwable) { }
                val e = aktuell()
                // [0.88 Welle 3] Dossier kopieren: Klartext in die Zwischenablage, keine Datei
                if (wahl == ExportArt.DOSSIER) {
                    var dossier: String? = null
                    try {
                        dossier = withTimeout(ERSTELLEN_GRENZE_MS) { withContext(Dispatchers.Default) { ExportBauer.dossier(state, symbol, name, e) } }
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
                    ergebnis = withTimeout(ERSTELLEN_GRENZE_MS) { withContext(Dispatchers.Default) { ExportBauer.erzeugen(state, symbol, name, e, wahl) } }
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
                // Ein leeres Ergebnis wird nie gespeichert: Hinweis statt Datei
                if (ergebnis == null || ergebnis.first.isEmpty()) { state.showToast(fehler ?: S.exportFailed); return@launch }
                ausgabe[0] = ergebnis.first
                if (wahl == ExportArt.KURZ_BILD) vorschau.value = ergebnis else pdf(ergebnis.second)
            }
        }
    }
}

@Composable
internal fun AktienExportMenue(e: AktienExport) {
    DropdownMenu(expanded = e.menue.value, onDismissRequest = { e.menue.value = false }) {
        // [0.81] Je Eintrag eine Zeile, was drin steht; das Bild zeigt vor dem Speichern eine Vorschau (unten)
        if (exportBildMoeglich) DropdownMenuItem(text = { ExportEintrag(ExportTexte.t("menue.kurzBild"), app.tryfolio.i18n.Rest081Texte.t("ex.kurz")) }, onClick = { e.menue.value = false; e.starten(ExportArt.KURZ_BILD) })
        DropdownMenuItem(text = { ExportEintrag(ExportTexte.t("menue.kurzPdf"), app.tryfolio.i18n.Rest081Texte.t("ex.kurz")) }, onClick = { e.menue.value = false; e.starten(ExportArt.KURZ_PDF) })
        if (e.mitBericht()) DropdownMenuItem(text = { ExportEintrag(ExportTexte.t("menue.berichtPdf"), app.tryfolio.i18n.Rest081Texte.t("ex.bericht")) }, onClick = { e.menue.value = false; e.starten(ExportArt.BERICHT_PDF) })
        DropdownMenuItem(text = { ExportEintrag(app.tryfolio.i18n.Welle3Texte.t("do.menue"), app.tryfolio.i18n.Welle3Texte.t("do.menue.hint")) }, onClick = { e.menue.value = false; e.starten(ExportArt.DOSSIER) })
    }
    e.vorschau.value?.let { (bytes, name) -> BildVorschau(bytes, name, onZu = { e.vorschau.value = null }) }
    // Solange die Datei entsteht (der Bericht dauert bis zu einer Minute), steht ein Fenster mit Fortschrittsanzeige da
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
private fun ExportEintrag(titel: String, inhalt: String) {
    androidx.compose.foundation.layout.Column {
        Text(titel)
        Text(inhalt, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Ablage der fertigen Datei bis zur Rueckmeldung des Systems (Zielwahl)
internal object ExportAblage {
    val platz = arrayOfNulls<ByteArray>(1)
}

internal object ExportBauer {
    private const val TAG_MS = 86_400_000L

    // [0.84] Texte in der Sprache des Exports, nicht der gerade eingestellten Sprache der App
    private fun sx(de: Boolean): app.tryfolio.i18n.Strings = if (de) app.tryfolio.i18n.De else app.tryfolio.i18n.En

    // Rohdaten des zuletzt exportierten Werts (zehn Minuten, unabhaengig von der Sprache): Bild, PDF und Bericht in beiden Sprachen
    // tragen dieselben Zahlen und denselben Stand
    private val rohSpeicher = ExportRohSpeicher<ExportEingang> { System.currentTimeMillis() }

    // [0.88 Welle 3] Dossier als Klartext fuer die Zwischenablage, aus demselben Datensatz wie die Kurzuebersicht
    suspend fun dossier(state: AppState, symbol: String, name: String, e: ExportEingang): String {
        val de = I18n.lang == Lang.DE
        val fonds = e.typ == app.tryfolio.data.AssetType.ETF || e.typ == app.tryfolio.data.AssetType.CRYPTO
        val roh = rohSpeicher.holen(symbol + "|" + e.typ, e)
        val d = if (fonds) datenFonds(state, symbol, name, roh, de) else daten(state, symbol, name, roh, true, de)
        return app.tryfolio.engine.Dossier.text(d, de)
    }

    // Bytes und Dateiname. Alle drei Formen bauen aus demselben Datensatz (die Kurzuebersicht laedt dafuer dasselbe wie der Bericht).
    suspend fun erzeugen(state: AppState, symbol: String, name: String, e: ExportEingang, art: ExportArt): Pair<ByteArray, String> {
        val de = I18n.lang == Lang.DE
        val bericht = art == ExportArt.BERICHT_PDF
        val fonds = e.typ == app.tryfolio.data.AssetType.ETF || e.typ == app.tryfolio.data.AssetType.CRYPTO
        val roh = rohSpeicher.holen(symbol + "|" + e.typ, e)
        val d = if (fonds) datenFonds(state, symbol, name, roh, de) else daten(state, symbol, name, roh, true, de)
        val seiten: List<ExportSeite> = if (bericht) ExportBericht.bericht(d, de) else ExportBericht.kurzuebersicht(d, de)
        val sauber = symbol.map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
        val basis = "tryfolio-" + sauber + "-" + ExportTexte.t(if (bericht) "datei.bericht" else "datei.kurz") + "-" + Uhr.heute().toString()
        val titel = d.name + " " + ExportTexte.t(if (bericht) "kap.bericht" else "kurz.chart")
        return when (art) {
            ExportArt.KURZ_BILD -> (seiteAlsPng(seiten.first(), 1080) ?: throw IllegalStateException("png")) to app.tryfolio.engine.BildVorschauLogik.dateiname(basis, "png")
            else -> ExportPdf.schreiben(seiten, titel) to "$basis.pdf"
        }
    }

    // [0.83] Zeitpunkt der Erstellung in derselben Zone wie die Kurszeit (Handelsplatz des gezeigten Kurses), dazu die UTC-Zeit
    private fun zeitText(ms: Long, de: Boolean, zone: java.time.ZoneId): String = ExportZeit.stand(ms, zone, de)

    // [0.83] Zone aller Zeitangaben einer Seite: Kryptowerte UTC, sonst der Platz, dessen Kurs gezeigt wird (deutsche Zweitnotiz: Berlin,
    // sonst die Boerse des Werts, ohne Angabe die Zone des Geraets)
    internal fun anzeigeZone(symbol: String, q: Quote?): java.time.ZoneId = when {
        q?.exchange == "CCC" -> java.time.ZoneOffset.UTC
        q != null && q.secondaryExchange.isNotBlank() -> java.time.ZoneId.of("Europe/Berlin")
        else -> boersenZone(symbol)
    }

    // [0.83] Kursreihe des Jahres: Schlusskurse plus der aktuelle Kurs, der als solcher gilt, solange der Handelstag nicht abgeschlossen ist
    private fun reiheFuer(kurse: List<Candle>, q: Quote?, jetzt: Long): ExportSchluss.Reihe {
        val kurs = q?.let { it.nativePrice.takeIf { n -> n > 0 } ?: it.price.takeIf { n -> n > 0 } }
        val ms = q?.let { it.marketTime.takeIf { m -> m > 0L } ?: it.updatedAt } ?: 0L
        return ExportSchluss.reihe(schluss(kurse), kurs, ms, q?.marketState.orEmpty(), jetzt)
    }

    // Zahl als Wort bis zehn (Ueberschriften), sonst als Ziffern
    private fun zahlWort(n: Int, de: Boolean): String {
        val de10 = listOf("null", "eine", "zwei", "drei", "vier", "f\u00fcnf", "sechs", "sieben", "acht", "neun", "zehn")
        val en10 = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
        return if (n in 0..10) (if (de) de10 else en10)[n] else n.toString()
    }

    // Kurzuebersicht eines ETFs oder Kryptowerts aus den Daten, die die App ohnehin hat: Kurs, Chart, Kennzahlen; beim ETF die groessten
    // Positionen, Anlageklassen, Branchen und Laender (Laender nach dem Index, den der Fonds abbildet)
    suspend fun datenFonds(state: AppState, symbol: String, name: String, r: ExportRoh<ExportEingang>, de: Boolean): ExportDaten = coroutineScope {
        val e = r.eingang
        val q = e.quote
        val etf = e.typ == app.tryfolio.data.AssetType.ETF
        val fx = r.je("fx") { state.market.fxKurse.value }
        val profilJob = async { r.je("profil") { e.profile ?: runCatching { state.profileFor(symbol) }.getOrNull() } }
        val kurseJob = async { r.je("kurse") { state.kurseNativ(symbol) } }
        val bestandJob = async { r.je("bestand") { if (etf) runCatching { state.etfBestand(symbol) }.getOrNull() else null } }
        val divJob = async { r.je("div") { if (etf) runCatching { state.dividendenVerlauf(symbol) }.getOrNull() else null } }
        val p = profilJob.await()
        val kurse = kurseJob.await()
        val bestand = bestandJob.await()
        val reihe = reiheFuer(kurse, q, r.ms)
        val jahrKurse = reihe.kerzen
        val zielWaehrung = q?.nativeCurrency?.ifBlank { null } ?: q?.currency.orEmpty()
        val kurs = q?.let { it.nativePrice.takeIf { n -> n > 0 } ?: it.price.takeIf { n -> n > 0 } }
        val aenderung = q?.takeIf { it.price > 0 && it.prevClose > 0 }?.let { (it.price / it.prevClose - 1.0) * 100.0 }
        // Ohne laufenden Kurs gilt der Wechselkurs der Tabelle, damit die Dividende in der Waehrung des Kurses steht und nicht in Euro (3514)
        val inEuro = q?.takeIf { it.nativePrice > 0 && it.price > 0 }?.let { it.price / it.nativePrice }
            ?: app.tryfolio.engine.ExchangeRates.rate(zielWaehrung, fx)?.let { 1.0 / it } ?: 0.0
        fun t(k: String, vararg w: String) = ExportTexte.text(de, k, w.toList())
        val zeilen = ArrayList<Pair<String, String>>()
        var onChain = false
        val isin = r.je("isin") { runCatching { state.isinFor(symbol) }.getOrDefault("") }
        if (isin.isNotBlank() && !app.tryfolio.engine.Derivatives.istAppIsin(isin)) zeilen += t("fonds.isin") to isin
        if (etf) {
            val ter = bestand?.ter ?: app.tryfolio.market.Catalog.loaded()?.etfs?.firstOrNull { it.s == symbol }?.ter
            ter?.let { zeilen += t("fonds.ter") to ExportFormat.prozent(it, 2, de) }
            // [0.84] Index, Ertragsverwendung und Domizil (ISIN-Laenderkennung) aus dem Katalog
            val katalogEtf = app.tryfolio.market.Catalog.loaded()?.etfs?.firstOrNull { it.s == symbol }
            katalogEtf?.x?.takeIf { it.isNotBlank() }?.let { zeilen += t("fonds.index") to app.tryfolio.market.Catalog.indexName(it) }
            when (katalogEtf?.d) {
                "acc" -> zeilen += t("fonds.ertrag") to t("fonds.ertragAcc")
                "dist" -> zeilen += t("fonds.ertrag") to t("fonds.ertragDist")
            }
            if (isin.length >= 2 && !app.tryfolio.engine.Derivatives.istAppIsin(isin)) {
                val cc = isin.take(2).uppercase()
                val land = if (cc.all { it in 'A'..'Z' }) java.util.Locale("", cc).getDisplayCountry(if (de) java.util.Locale.GERMAN else java.util.Locale.ENGLISH) else ""
                if (land.isNotBlank() && land != cc) zeilen += t("fonds.domizil") to land
            }
            // [3011] Nachbildung (physisch oder Swap) aus den Anbieterdaten
            runCatching { state.etfReplikation(symbol) }.getOrNull()?.let { phys ->
                zeilen += app.tryfolio.i18n.Offene3011Texte.text(de, "fonds.replikation") to app.tryfolio.i18n.Offene3011Texte.text(de, if (phys) "fonds.replikPhys" else "fonds.replikSwap")
            }
            val div = divJob.await()?.let { ev ->
                runCatching {
                    DividendenUeberblick.werte(ev, 0.0, 0.0, 0L, 0L, q?.price ?: 0.0, jeAktieProfilEuro = (p?.dividendRate ?: 0.0) * inEuro, land = Alarmarten.land(symbol))
                }.getOrNull()
            }
            div?.rendite?.takeIf { it > 0 }?.let { zeilen += t("fonds.rendite") to ExportFormat.prozent(it, 2, de) }
        }
        p?.marketCap?.takeIf { it > 0 }?.let { zeilen += t(if (etf) "fonds.groesse" else "krypto.groesse") to ExportFormat.kompakt(it, de) + " " + zielWaehrung }
        if (!etf) {
            // [0.84] Handelsvolumen (24 Stunden), Umlaufmenge (Marktkapitalisierung durch Kurs) und Abstand zum 52-Wochen-Hoch
            q?.volume?.takeIf { it > 0 }?.let { zeilen += t("krypto.volumen") to ExportFormat.kompakt(it, de) + " " + zielWaehrung }
            val mk = p?.marketCap
            if (mk != null && mk > 0 && kurs != null && kurs > 0) zeilen += t("krypto.umlauf") to ExportFormat.kompakt(mk / kurs, de)
            q?.takeIf { it.weekHigh52 > 0 && it.price > 0 }?.let { zeilen += t("krypto.hoch") to ExportFormat.anteil(it.price / it.weekHigh52 - 1.0, 1, de, true) }
            // [0.84] Bitcoin: Gebuehren, Mempool und Netzwerk (mempool.space)
            if (app.tryfolio.market.MempoolSpaceApi.istBitcoin(symbol)) {
                val oc = runCatching { app.tryfolio.market.MempoolSpaceApi.laden() }.getOrNull()
                if (oc != null && oc.vorhanden) {
                    onChain = true
                    oc.gebuehren?.let { zeilen += t("krypto.btcFee") to it.fastestFee.toString() + " sat/vB" }
                    oc.mempool?.let { zeilen += t("krypto.btcMempool") to ExportFormat.zahl(it.count.toDouble(), 0, de) }
                    oc.mining?.hashrateEhs?.let { zeilen += t("krypto.btcHash") to ExportFormat.zahl(it, 1, de) + " EH/s" }
                    oc.mining?.difficultyTrillion?.let { zeilen += t("krypto.btcDiff") to ExportFormat.zahl(it, 2, de) + " T" }
                }
            }
        }
        // [0.83] Rendite aus derselben Reihe wie der Chart (erster bis letzter Punkt), sonst passen die genannten Kurse nicht zur Zahl
        ExportRechnung.renditeReihe(jahrKurse)?.let {
            // "ohne Ausschuettungen" nur bei einem ETF, der ausschuettet (Dividendenzeile da); sonst steht nur der Kurs
            val ausschuettend = etf && zeilen.any { z -> z.first == t("fonds.rendite") }
            zeilen += t(if (ausschuettend) "fonds.rendite1j" else "fonds.rendite1jKurs") to ExportFormat.anteil(it, 1, de, true)
        }
        // Ein Hinweis auf das hohe Risiko steht bei Kryptowerten immer da; die Schwankung wird beim Wert erklaert
        // Schwankung: Standardabweichung der Tagesrenditen des letzten Jahres, auf ein Jahr hochgerechnet
        val schwankung = ExportRechnung.schwankungProzent(jahrKurse, krypto = !etf)
        if (schwankung != null) zeilen += t("fonds.schwankung") to ExportFormat.prozent(schwankung, 1, de)
        val fondsHinweise = ArrayList<String>()
        if (schwankung != null) fondsHinweise += t("fonds.schwankungHinweis")
        if (!etf) fondsHinweise += t("krypto.hinweis")
        val listen = ArrayList<ExportDaten.BalkenListe>()
        if (bestand != null) {
            val klassen = listOf(t("fonds.aktien") to bestand.aktien, t("fonds.anleihen") to bestand.anleihen, t("fonds.bar") to bestand.bar).filter { it.second > 0.0005 }
            if (klassen.size >= 2) listen += ExportDaten.BalkenListe(t("fonds.klassen"), klassen)
            if (bestand.positionen.isNotEmpty()) {
                // Aktienklassen derselben Firma (Alphabet A und C) stehen als eine Position, Namen ohne Rechtsform
                val top = Runde17x.positionenZusammen(bestand.positionen.map { it.name to it.anteil }).take(10)
                // [0.83] Die Zahl steht so, wie viele Zeilen gezeigt werden (Aktienklassen derselben Firma sind eine Position), die Summe aus den
                // gezeigten, auf eine Stelle gerundeten Werten
                val summeText = ExportFormat.zahl(top.sumOf { kotlin.math.round(it.second * 1000.0) / 10.0 }, 1, de) + (if (de) " %" else "%")
                listen += ExportDaten.BalkenListe(t("fonds.positionen"), top, t(if (top.size == 1) "fonds.positionenHinweis1" else "fonds.positionenHinweis", zahlWort(top.size, de), summeText) + " " + t("fonds.balkenHinweis"))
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
                    val daten = withContext(Dispatchers.Default) { EtfLaender.lesen(app.tryfolio.market.Daten.text("globus/etf-laender.json")) }
                    val c = withContext(Dispatchers.IO) { app.tryfolio.market.Catalog.get() }.etfs.firstOrNull { it.s == symbol }
                    val key = EtfLaender.schluessel(c?.n ?: name, c?.x, c?.r, c?.i, daten)
                    daten.verteilung(key)
                }.getOrNull()
            }
            if (land != null) {
                val karte = r.je("karte") { runCatching { state.globusKarte() }.getOrNull() }
                val sortiert = land.entries.sortedByDescending { it.value }
                val top = sortiert.take(8).map { (a2, v) -> (karte?.nachA2(a2)?.name(de) ?: a2) to v }
                val rest = 1.0 - top.sumOf { it.second }
                listen += ExportDaten.BalkenListe(
                    t("fonds.laender"), top + (if (rest >= 0.005) listOf(t("fonds.uebrige") to rest) else emptyList()), t("fonds.laenderHinweis") + " " + t("fonds.balkenHinweis"),
                )
            }
        }
        val zone = anzeigeZone(symbol, q)
        val yahooAktiv = Quellenwahl.erlaubt(Quellenrang.Q.YAHOO)
        ExportDaten(
            symbol = symbol, name = name, waehrung = zielWaehrung, kurs = kurs, aenderung = aenderung, stand = zeitText(r.ms, de, zone),
            kurve = jahrKurse.map { it.close }, kurveVon = jahrKurse.firstOrNull()?.let { ExportFormat.datum(it.t, de, zone) }.orEmpty(),
            kurveBis = jahrKurse.lastOrNull()?.let { ExportFormat.datum(it.t, de, zone) }.orEmpty(),
            branche = t(if (etf) "fonds.artEtf" else "fonds.artKrypto"),
            kennzahlen = zeilen, kennzahlenTitel = t(if (etf) "fonds.kennzahlen" else "krypto.kennzahlen"), balkenListen = listen, kennzahlenHinweise = fondsHinweise,
            kursStand = kursStandText(q, de, symbol), kurveZeit = jahrKurse.map { it.t }, kurveAktuell = reihe.letzterAktuell,
            eurJeEinheit = inEuro, yahooGenutzt = yahooAktiv, zeitZone = zone.id, onChainGenutzt = onChain,
        ).also { d ->
            d.quellen = quellenFuer(ExportBericht.quellenIds(d), de)
            d.quellenAufloeser = { ids -> quellenFuer(ids, de) }
        }
    }

    // Zeitzone der Boerse, an der der Wert notiert ist (Frankfurt: Berlin, Nasdaq: New York); ohne Angabe die des Geraets
    internal fun boersenZone(symbol: String): java.time.ZoneId {
        val land = app.tryfolio.engine.Taetigkeit.boerse(symbol)
        return land?.let { app.tryfolio.engine.Boersenzeiten.NACH_LAND[it]?.zone } ?: java.time.ZoneId.systemDefault()
    }

    // [0.83] Boersenzeit des Kurses in der Zone des Handelsplatzes, dessen Kurs die Seite zeigt (Zweitnotiz: dieser Platz, nicht der Heimatplatz);
    // fehlt sie, steht die Zeit des Abrufs und wird so genannt
    private fun kursStandText(q: Quote?, de: Boolean, symbol: String): String {
        if (q == null) return ""
        val boersenzeit = q.marketTime > 0L
        val ms = q.marketTime.takeIf { it > 0L } ?: q.updatedAt.takeIf { it > 0L } ?: return ""
        val ort = if (q.exchange == "CCC") (if (de) "Kryptomarkt" else "crypto market") else q.secondaryExchange.ifBlank { q.exchange }.ifBlank { "\u2013" }
        return ExportTexte.text(de, if (boersenzeit) "kurz.kursStand" else "kurz.kursAbruf", listOf(ExportZeit.uhr(ms, anzeigeZone(symbol, q), de), ort)).replace(", \u2013", "")
    }

    // Leitindex der Boerse des Werts fuer den Marktvergleich: Kuerzel und Name; sonst der S&P 500
    internal fun marktIndex(symbol: String): Pair<String, String> = when (app.tryfolio.engine.Taetigkeit.boerse(symbol)) {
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

    private fun schluss(k: List<Candle>): List<Candle> {
        val letzte = k.lastOrNull() ?: return emptyList()
        val ab = k.filter { it.t >= letzte.t - 366L * TAG_MS }
        return if (ab.size >= 2) ab else k.takeLast(250)
    }

    private fun rolle(de: Boolean, p: Konzern.Person): String {
        val r = p.rollen.firstOrNull().orEmpty()
        return if (p.titel.isNotBlank()) InsiderAnzeige.titel(p.titel, de) else when (r) {
            Konzern.Rolle.CEO -> if (de) "Vorstandsvorsitzender" else "CEO"
            Konzern.Rolle.CFO -> if (de) "Finanzvorstand" else "CFO"
            Konzern.Rolle.VORSITZ -> ExportTexte.text(de, "rolle.vorsitz")
            Konzern.Rolle.MITGLIED -> if (de) "Mitglied des Verwaltungsrats" else "Board member"
            Konzern.Rolle.OFFICER -> if (de) "Führungskraft" else "Officer"
            else -> if (de) "Leitung" else "Management"
        }
    }

    // Leitung mit lesbaren Namen und Funktionen; fehlt der CEO, steht er aus den Insider-Meldungen da; keine Doppelten
    private fun leitungListe(de: Boolean, personen: List<Konzern.Person>, insider: List<ExportDaten.InsiderZeile>, sekRoh: Set<String>): List<Pair<String, String>> {
        // Alle Personen mit Rolle, Vorstandschef zuerst; Namen einheitlich geschrieben
        fun rang(p: Konzern.Person) = when {
            Konzern.Rolle.CEO in p.rollen -> 0
            Konzern.Rolle.VORSITZ in p.rollen -> 1
            Konzern.Rolle.CFO in p.rollen -> 2
            Konzern.Rolle.OFFICER in p.rollen -> 3
            Konzern.Rolle.LEITUNG in p.rollen -> 4
            else -> 5
        }
        val roh = personen.sortedBy { rang(it) }.map { p -> ExportHilfen.nameEinheitlich(if (p.name.lowercase() in sekRoh) ExportHilfen.sekName(p.name) else p.name) to rolle(de, p) }
        val hatCeo = personen.any { Konzern.Rolle.CEO in it.rollen || it.titel.contains("chief executive", true) || it.titel.trim().equals("ceo", true) }
        fun nachname(n: String) = n.lowercase().split(' ', ',').filter { it.length > 1 && !it.endsWith(".") }.lastOrNull().orEmpty()
        val bekannt = roh.map { nachname(it.first) }.toSet()
        // Nennen die SEC-Meldungen der letzten zwoelf Monate einen CEO, der in der Liste fehlt (etwa nach einem Wechsel, den die Personendaten
        // noch nicht kennen), steht er mit der Herkunft der Angabe da
        val ceo = insider.firstOrNull { it.rolle.contains("chief executive", true) || it.rolle.trim().equals("ceo", true) || it.rolle.startsWith("CEO", true) }
            ?.takeIf { !hatCeo || nachname(it.person) !in bekannt }
        val ceoText = if (hatCeo) ExportTexte.text(de, "leitung.ceoInsider") else if (de) "Vorstandsvorsitzender" else ExportTexte.text(de, "leitung.ceoErgaenzt")
        val liste = if (ceo != null) listOf(ExportHilfen.nameEinheitlich(ceo.person) to ceoText) + roh else roh
        return ExportHilfen.ohneDoppelte(liste)
    }

    suspend fun daten(state: AppState, symbol: String, name: String, r: ExportRoh<ExportEingang>, bericht: Boolean, de: Boolean): ExportDaten = coroutineScope {
        val e = r.eingang
        val q = e.quote
        // Jeder Abruf geht ueber die Rohdaten (r.je): einmal geladen, in jeder Sprache dasselbe
        val fx = r.je("fx") { state.market.fxKurse.value }
        val riskFree = r.je("riskFree") { state.riskFree }
        val profilJob = async { r.je("profil") { e.profile ?: runCatching { state.profileFor(symbol) }.getOrNull() } }
        val jahreJob = async { r.je("jahre") { runCatching { state.jahresabschluesse(symbol) }.getOrDefault(emptyList()) } }
        val kurseJob = async { r.je("kurse") { state.kurseNativ(symbol) } }
        val marktJob = async { r.je("markt") { state.kurseNativ("^GSPC") } }
        // Leitindex der Boerse des Werts (DAX fuer Frankfurt, S&P 500 ohne eigenen Index oder ohne Kurse); Kuerzel, Name, Kurse
        val indexJob = async {
            r.je("marktIndex") {
                val (sym, nm) = marktIndex(symbol)
                if (sym == "^GSPC") Triple(sym, nm, marktJob.await())
                else state.kurseNativ(sym).takeIf { it.size >= 2 }?.let { Triple(sym, nm, it) } ?: Triple("^GSPC", "S&P 500", marktJob.await())
            }
        }
        val vixJob = async { r.je("vix") { state.kurseNativ("^VIX") } }
        // [0.83] Kursfaktoren (Beta gegen Index, Zinsen, Dollar, Oel) nur im Bericht
        val faktorJob = if (bericht) async { r.je("kursfaktoren") { runCatching { state.kursfaktoren(symbol) }.getOrNull() } } else null
        val zinsJob = async { r.je("zins") { state.kurseNativ("^TNX") } }
        val divJob = async { r.je("div") { runCatching { state.dividendenVerlauf(symbol) }.getOrNull() } }
        val segJob = async { r.je("seg") { runCatching { state.konzernSegmente(symbol) }.getOrDefault(emptyList()) } }
        val umsatzJob = async {
            r.je("umsatzBericht") {
                runCatching { state.firmenbericht(symbol, name).takeIf { it.status == app.tryfolio.market.SecBericht.Status.OK }?.bericht }.getOrNull()
            }
        }
        // Ausblick und Texte des 10-K brauchen die CIK, die der Abruf des Jahresberichts ablegt: erst danach laden, sonst bliebe das Ergebnis zehn Minuten leer
        val ausblickJob = async { r.je("ausblick") { umsatzJob.await(); runCatching { state.ausblickDerFirma(symbol) }.getOrNull() } }
        val firmentextJob = if (bericht) async {
            r.je("firmentext") {
                umsatzJob.await()
                runCatching { withTimeoutOrNull(60_000L) { state.firmentextDerFirma(symbol) } }.getOrNull()
            }
        } else null
        // [0.82] Umsatzanteil in der Branche (hoechstens zehn Abrufe, eine Woche gemerkt)
        val anteilJob = if (bericht) async {
            r.je("umsatzAnteil") {
                val p0 = profilJob.await()
                runCatching { withTimeoutOrNull(45_000L) { state.umsatzAnteilDerBranche(symbol, name, p0?.industry.orEmpty()) } }.getOrNull()
            }
        } else null
        // [0.83] Kapitalverwendung und Schuldenfaelligkeiten (SEC, US-Firmen), nur im Bericht
        val kapitalJob = if (bericht) async { r.je("kapital") { runCatching { withTimeoutOrNull(45_000L) { state.kapitalverwendung(symbol) } }.getOrNull() } } else null
        // [0.85 F-1] US-Bankqualitaet (FDIC BankFind, Public Domain), nur im Bericht fuer US-Banken
        val fdicJob = if (bericht) async {
            r.je("fdic") {
                val p0 = profilJob.await() ?: return@je null
                val zw0 = q?.nativeCurrency?.ifBlank { null } ?: q?.currency.orEmpty()
                if (!FdicApi.istUsBank(symbol, p0.country, zw0, p0.sector, p0.industry)) null
                else runCatching { withTimeoutOrNull(15_000L) { FdicApi.ladeKennzahlen(name) } }.getOrNull()
            }
        } else null
        val konzernJob = async {
            r.je("konzern") {
                if (bericht) runCatching { state.konzernLaden(symbol, name) }.getOrNull() ?: state.konzernGespeichert(symbol)
                else state.konzernGespeichert(symbol)
            }
        }
        // Die Meldungen dieses Werts werden abgerufen wie auf der Seite des Werts (sonst fehlt ein frischer Insiderkauf, den die Nachrichten nennen)
        val secJob = async { r.je("sec") { runCatching { state.secLaden(symbol = symbol, netz = bericht) }.getOrNull() } }
        val langJob = if (bericht) async { r.je("lang") { runCatching { state.gesamtHistorie(symbol) }.getOrDefault(emptyList()) } } else null
        val langMarktJob = if (bericht) async { r.je("langMarkt") { runCatching { state.gesamtHistorie("^GSPC") }.getOrDefault(emptyList()) } } else null
        val messJob = if (bericht) async { r.je("mess") { runCatching { state.szenarienMessungen(listOf(symbol)) { _, _ -> } }.getOrDefault(emptyMap())[symbol] } } else null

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
        val reihe = reiheFuer(kurse, q, r.ms)
        val jahrKurse = reihe.kerzen
        val zielWaehrung = q?.nativeCurrency?.ifBlank { null } ?: q?.currency.orEmpty()
        val kurs = q?.let { it.nativePrice.takeIf { n -> n > 0 } ?: it.price.takeIf { n -> n > 0 } }
        val aenderung = q?.takeIf { it.price > 0 && it.prevClose > 0 }?.let { (it.price / it.prevClose - 1.0) * 100.0 }

        // Kennzahlen
        val kgv = konsistentesKgv(kurs, p?.eps, zielWaehrung, p?.financialCurrency.orEmpty(), Bewertungsblick.kgv(p?.trailingPe, q?.peRatio))
        // Ein Branchen-KGV fuer den ganzen Export: der Median der Vergleichsaktien, sonst der US-Branchendurchschnitt; ausserhalb
        // von 3 bis 60 zaehlt keiner von beiden. Zeile, Gegenpunkt, Reverse DCF und das Modell rechnen mit demselben Wert.
        // Die Seite vergleicht mit dem US-Branchendurchschnitt (Damodaran); der Export nimmt zuerst denselben Wert und nur ohne
        // ihn den Median der Vergleichsaktien. Seite und Kurzuebersicht nennen so dieselbe Branchenzahl und dieselbe Aussage.
        val brancheDam = if (p != null) Runde17x.brancheKgvOk(r.je("brancheDam") { damodaranKgv(p) }) else null
        val brancheMedian = if (brancheDam == null && p != null) Runde17x.brancheKgvOk(r.je("brancheKgv") { runCatching { branchenKgv(state, symbol) }.getOrNull() }) else null
        val brancheKgv = brancheMedian ?: brancheDam
        val mult = p?.let {
            // Ein erwartetes KGV unter 15 % des aktuellen (Gewinnschaetzung ein Mehrfaches des Gewinns) wird nicht gezeigt, sondern genannt
            // Nennt der Anbieter kein erwartetes KGV, steht wie auf der Seite die Schaetzung der App da, als geschaetzt gekennzeichnet
            val kgvErwAnbieter = it.forwardPe.takeIf { v -> v > 0 }
            val kgvErwSchaetzung = if (kgvErwAnbieter == null) KgvSchaetzungAnzeige.fuer(it, q)?.kgv?.takeIf { v -> v > 0 } else null
            val kgvErw = kgvErwAnbieter ?: kgvErwSchaetzung
            val erwartetAus = if (kgv != null && kgvErw != null && kgvErw < kgv * FinderExport.MIN_ANTEIL_ERWARTET) kgvErw else null
            ExportDaten.Multiplikatoren(
                kgv = kgv, kgvErwartet = if (erwartetAus != null) null else kgvErw, kgvErwartetAus = erwartetAus, kgvErwartetGeschaetzt = kgvErwSchaetzung != null && erwartetAus == null, kbv = it.priceToBook.takeIf { v -> v > 0 },
                kuv = it.priceToSales.takeIf { v -> v > 0 }, evEbitda = it.evToEbitda.takeIf { v -> v > 0 },
                boersenwert = it.marketCap.takeIf { v -> v > 0 }, unternehmenswert = it.enterpriseValue.takeIf { v -> v > 0 },
                gewinnJeAktie = it.eps.takeIf { v -> v != 0.0 }, brancheKgv = brancheKgv, brancheDamodaran = brancheDam != null,
            )
        }

        // Bilanzqualitaet
        // Piotroski gilt nicht fuer Banken und Versicherer (Bilanzaufbau anders)
        val piotroski = if (p != null && Qualitaet.ausgenommen(p.sector, p.industry)) null else Qualitaet.piotroski(jahre)
        val fassung = p?.let { Qualitaet.fassung(it.sector, it.industry) }
        // [0.90] Hersteller mit Finanzsparte: kein Altman Z
        val altman = if (p != null && fassung != null && jahre.isNotEmpty() && !Qualitaet.finanzsparte(p.industry, jahre)) {
            val mv = p.marketCap.takeIf { it > 0 && (p.financialCurrency.isBlank() || p.financialCurrency == zielWaehrung) }
            runCatching { Qualitaet.altman(jahre.last(), mv, fassung) }.getOrNull()
        } else null

        // Dividende
        // Ohne laufenden Kurs gilt der Wechselkurs der Tabelle, damit die Dividende in der Waehrung des Kurses steht und nicht in Euro (3514)
        val inEuro = q?.takeIf { it.nativePrice > 0 && it.price > 0 }?.let { it.price / it.nativePrice }
            ?: app.tryfolio.engine.ExchangeRates.rate(zielWaehrung, fx)?.let { 1.0 / it } ?: 0.0
        val div = divJob.await()?.let { ev ->
            p?.let {
                runCatching {
                    DividendenUeberblick.werte(
                        ev, it.dividendYield, it.payoutRatio, it.exDividendDate, it.dividendDate, q?.price ?: 0.0,
                        jeAktieProfilEuro = it.dividendRate * inEuro, land = Alarmarten.land(symbol),
                    )
                }.getOrNull()
            }
        }

        // Analysten
        // Die Ziele stehen in der Berichtswaehrung der Firma, der Kurs in der Handelswaehrung (Hallador: Ziele in USD, Notierung in EUR):
        // wo es einen Kurs gibt, rechnet der Export um, sonst nennt er die Waehrung der Ziele
        val finW = p?.financialCurrency.orEmpty()
        val analysten = p?.takeIf { it.analystCount > 0 || it.targetPrice > 0 || it.recommendationMean > 0 }?.let {
            var faktor = 1.0
            var zw = ""
            if (finW.isNotBlank() && zielWaehrung.isNotBlank() && finW != zielWaehrung) {
                val f = Historie078.waehrungsFaktor(zielWaehrung, finW)
                if (f != null && f > 0.0) faktor = 1.0 / f
                else {
                    val (v, w) = SeitenWaehrung(zielWaehrung, fx).umrechnen(1.0, finW)
                    if (w == zielWaehrung) faktor = v else zw = finW
                }
            }
            fun ziel(v: Double): Double? = v.takeIf { x -> x > 0 }?.let { x -> x * faktor }
            ExportDaten.Analysten(it.analystCount, it.recommendationMean.takeIf { v -> v > 0 }, ziel(it.targetLow), ziel(it.targetPrice), ziel(it.targetHigh), zw)
        }

        // Insider und grosse Halter aus allen Quellen der App (SEC, BaFin, Register weiterer Laender, Welt), ein Jahr
        val isin = r.je("isin") { runCatching { state.isinFor(symbol) }.getOrDefault("") }
        val insiderErg = insiderLaden(state, r, symbol, isin, name, sec, bericht, de)

        // Konzern
        val karte = r.je("karte") { runCatching { state.globusKarte() }.getOrNull() }
        val zone = anzeigeZone(symbol, q)
        val yahooAktiv = Quellenwahl.erlaubt(Quellenrang.Q.YAHOO)
        val fdic = fdicJob?.await()
        val konzernDaten = konzern?.takeIf { !it.leer }?.let { k ->
            val modell = if (bericht) runCatching {
                val kuerzel = konzernKuerzel(k.toechter + Konzern.Tochter(k.mutter), symbol)
                konzernOrg(k, name, segmente, kuerzel, { a2 -> if (a2.isEmpty()) "?" else karte?.nachA2(a2)?.name(de)?.let { landKurz(it) } ?: a2 }, de, emptySet())
            }.getOrNull() else null
            ExportDaten.KonzernDaten(
                mutter = k.mutter, leitung = leitungListe(de, k.leitung, insiderErg.zeilen, insiderErg.sekRoh),
                toechter = k.toechter.size, laender = k.toechter.map { it.a2 }.filter { it.isNotBlank() }.distinct().size, modell = modell,
                ohneLand = k.toechter.count { it.a2.isBlank() },
                stand = k.abgerufen.takeIf { it > 0L }?.let { ExportFormat.datum(it, de, zone) }.orEmpty(),
                quelle = k.quellen.filter { it == "WIKIDATA" || it == "SEC" }.joinToString(if (de) " und " else " and ") { if (it == "WIKIDATA") "Wikidata" else "SEC" },
            )
        }

        // [0.84] Gibt es kein brauchbares Organigramm (GLEIF), steht das Basisnetz aus Halter, ETF, Vergleichsfirmen, Index und Branche da
        val basisNetz = if (bericht && (konzernDaten?.modell?.let { ExportBericht.orgBrauchbar(it) } != true)) runCatching { basisNetzZeilen(symbol, name, de) }.getOrDefault(emptyList()) else emptyList()

        // Land
        val a2 = konzern?.land?.takeIf { it.isNotBlank() } ?: p?.country?.takeIf { it.isNotBlank() }?.let { c ->
            karte?.laender?.firstOrNull { it.en.equals(c, true) || it.de.equals(c, true) || it.a2.equals(c, true) }?.a2
                // Namen der Quelle wie "United States" ordnet dieselbe Tabelle zu wie die Herkunft der Werte in der App
                ?: karte?.let { k -> app.tryfolio.engine.Taetigkeit.Namen(k.laender.filter { it.a2.isNotEmpty() }.associate { it.en to it.a2 }).code(c) }
        }
        val landObj = a2?.let { karte?.nachA2(it) }
        // Laender der groessten Umsatzregionen (Jahresbericht), ohne das Sitzland: Region mit Laenderkuerzel oder einem Landesnamen
        val namenZuA2 = karte?.let { k -> app.tryfolio.engine.Taetigkeit.Namen(k.laender.filter { it.a2.isNotEmpty() }.associate { it.en to it.a2 }) }
        val regionKandidaten = if (bericht) umsatzBericht?.takeIf { it.regionenStatus == 0 }?.regionen.orEmpty().sortedByDescending { it.w }.mapNotNull { pst ->
            if (pst.w < 0.05) return@mapNotNull null
            val code = (when (pst.k) { 3 -> pst.l.uppercase(); 0 -> namenZuA2?.code(pst.n); else -> null })?.takeIf { it.length == 2 } ?: return@mapNotNull null
            if (code.equals(landObj?.a2, true)) null else code to pst.w
        }.distinctBy { it.first }.take(3) else emptyList()
        if (landObj != null || regionKandidaten.isNotEmpty()) r.je("landRisiko") { runCatching { state.finderLandRisiko() } }
        val umsatzLaender = regionKandidaten.mapNotNull { (code, w) ->
            val land = karte?.nachA2(code) ?: return@mapNotNull null
            val punkte = finderLandFakten?.get(code)?.let { LandRisiko.punkte(it) } ?: return@mapNotNull null
            ExportDaten.UmsatzLand(land.name(de), w, punkte, umsatzBericht?.jahr ?: 0)
        }
        val landDaten = if (landObj == null) null else {
            val fakten = finderLandFakten?.get(landObj.a2)
            val punkte = fakten?.let { LandRisiko.punkte(it) }
            val bausteine = fakten?.let { f -> LandRisikoBausteine.zerlegen(f).map { it.key to it.wert } }.orEmpty()
            val system = if (bericht) runCatching {
                val pd = r.je("politik") { PolitikLader.laden() }
                val l = pd?.let { LaenderPolitik.fuer(it, landObj) }
                if (l == null) emptyList() else LaenderPolitik.kernSystem(
                    l.form?.je(de), l.chef?.amt?.je(de), l.chef?.name?.je(de), l, de,
                ) { k, w -> PolitikTexte.text(de, k, w) }
            }.getOrDefault(emptyList()) else emptyList()
            ExportDaten.LandDaten(landObj.name(de), punkte, bausteine, system)
        }

        // Marktumfeld und Krisen
        val marktGsp = marktJob.await()
        val marktIdx = indexJob.await()
        val markt = marktIdx.third
        val vix = vixJob.await()
        val zins = zinsJob.await()
        val marktJahr = schluss(markt)
        val schlussKurse = reihe.schluss
        val marktDaten = if (markt.size >= 2 && schlussKurse.size >= 2) ExportDaten.MarktDaten(
            index = marktIdx.second, stand = markt.lastOrNull()?.let { ExportFormat.datum(it.t, de, zone) }.orEmpty(), indexRendite = ExportRechnung.renditeReihe(marktJahr), abstand200 = ExportRechnung.abstand200(markt),
            vix = vix.lastOrNull()?.close, zins = zins.lastOrNull()?.close, aktieRendite = ExportRechnung.renditeReihe(schlussKurse),
            // Eine Zahl, ein Startdatum: Rendite und Grafik "Start = 100" nutzen dieselbe Reihe (erster bis letzter Schlusskurs)
            aktieVon = schlussKurse.firstOrNull()?.let { ExportFormat.datum(it.t, de, zone) }.orEmpty(), indexVon = marktJahr.firstOrNull()?.let { ExportFormat.datum(it.t, de, zone) }.orEmpty(),
            verlaufAktie = ExportRechnung.indexiert(schlussKurse.map { it.close }, 60), verlaufIndex = ExportRechnung.indexiert(marktJahr.map { it.close }, 60),
            kursfaktoren = faktorJob?.await(),
        ) else null
        val krisen = if (bericht) {
            val lang = langJob?.await().orEmpty().ifEmpty { kurse }
            val langMarkt = langMarktJob?.await().orEmpty().ifEmpty { marktGsp }
            ExportRechnung.KRISEN.map { f ->
                ExportDaten.Krise(
                    ExportTexte.text(de, "krise." + f.key), ExportFormat.iso(f.von, de) + (if (de) " bis " else " to ") + ExportFormat.iso(f.bis, de),
                    ExportRechnung.rueckgang(lang, f.von, f.bis), ExportRechnung.rueckgang(langMarkt, f.von, f.bis),
                )
            }.filter { it.aktie != null }
        } else emptyList()
        val szenZeilen = ArrayList<ExportDaten.SzenarioZeile>()
        messJob?.await()?.let { m ->
            for (s in Szenarien.Szenario.entries) {
                if (s.berechenbar) {
                    for (schock in s.stufen) {
                        val z = Szenarien.rechnen(s, schock, listOf(Szenarien.Posten(symbol, name, 1.0)), mapOf(symbol to m))
                        if (z.belegt > 0.0) {
                            val label = ExportTexte.text(de, "szen." + s.name, listOf(ExportFormat.anteil(schock / 100.0, 0, de, true)))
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
        val ereignisse = if (bericht) runCatching { ereignisseRechnen(symbol, name, de) }.getOrDefault(emptyList()) else emptyList()
        val szenarien = if (bericht && (szenZeilen.isNotEmpty() || krisen.isNotEmpty() || beta != null || ereignisse.isNotEmpty())) ExportDaten.SzenarienDaten(szenZeilen, krisen, beta, ereignisse) else null

        // Bewertung gegen die eigene Geschichte (nur im Bericht): dieselben Zahlen wie die Karte der App
        val historie = if (bericht && p != null && q != null) r.je("historie") { runCatching { historieLaden(state, symbol, p, q, jahre, mult) }.getOrDefault(emptyList()) } else emptyList()

        // [0.84] Form 144, Schedule 13D/13G und Form N-PX der SEC (gespeicherter Stand, mit Kontaktadresse unter Zugaenge auch frisch geholt)
        val secStand = if (bericht) r.je("secformen") { runCatching { state.secFormenLaden(symbol); state.secFormen.value[symbol] }.getOrNull() } else null
        val secVerkaeufe = secStand?.let { s ->
            app.tryfolio.market.SecFormen.angekuendigt(s, Uhr.heute().minusDays(90).toString()).take(8)
        }.orEmpty()
        val secHalter = secStand?.let { s ->
            app.tryfolio.market.SecFormen.grossaktionaere(s).filter { !app.tryfolio.engine.Runde9a.istEigeneFirma(it.name, name) }.take(8)
        }.orEmpty()
        val secNpx = secStand?.npx?.takeIf { it.anzahl > 0 }
        // [0.84] Volatilitaetskegel aus den Tagesschlusskursen der ganzen Notierung (Bericht)
        val kegel = if (bericht) runCatching { app.tryfolio.engine.VolaKegel084.berechnen(langJob?.await().orEmpty().map { it.close }) }.getOrNull() else null

        // Bewertungsmodelle (Auftrag q81b)
        val waageDaten = waageDaten(e.waage, p, q, de, reihe, insiderErg.zeilen.isNotEmpty(), div?.rendite)
        val modellErg = if (p != null && jahre.isNotEmpty()) runCatching { modelleRechnen(state, r, fx, riskFree, symbol, p, q, jahre, kurse, zins.lastOrNull()?.close, de, e.waage, brancheKgv, brancheDam != null, waageDaten) }.getOrNull() else null
        val wachstum = if (p != null) runCatching { wachstumRechnen(state, r, symbol, p, q, jahre, fx) }.getOrNull() else null
        val keineEinstufung = if (modellErg?.urteil != null && modellErg.urteil.einstufung.isNotBlank()) "" else if (modellErg?.urteil != null) ExportBericht.einzahl(de, "urteil.zuWenigKurz", modellErg.urteil.anzahl, Widerspruch.MIN_MODELLE_URTEIL.toString()) else when {
            p == null -> ExportTexte.text(de, "lk.kurz.profil")
            jahre.isEmpty() -> ExportTexte.text(de, "lk.kurz.jahre")
            else -> ExportTexte.text(de, "lk.kurz.wenig", listOf(modellErg?.gruende.orEmpty().ifBlank { ExportTexte.text(de, "grund.sonst") }))
        }

        val beschreibung = r.je("beschreibung|" + de) { runCatching { state.descriptionFor(symbol, p) }.getOrNull() }
        val alleNachrichten = e.news.distinctBy { it.id }
        val jetztMs = r.ms
        val auswahl = ExportHilfen.nachrichten(
            alleNachrichten.map { ExportHilfen.Meldung(it.title, it.source, it.published, it.summary) }, name, symbol, jetztMs,
            branche = p?.industry.orEmpty(),
        )
        // Nennt eine Nachricht ein Insidergeschaeft, das die Quellen der App nicht fuehren, sagt das Kapitel Nicht enthalten es
        val insiderNachricht = if (insiderErg.zeilen.isEmpty()) auswahl.behalten.firstOrNull { Runde17x.nenntInsiderGeschaeft(it.titel) }?.titel else null
        val nachrichten = auswahl.behalten.map {
            ExportDaten.Nachricht(it.titel, it.quelle, if (it.ms > 0) ExportFormat.datum(it.ms, de, zone) else "")
        }

        // Meldet eine Schlagzeile der letzten vier Monate einen Fuehrungswechsel, steht beim Konzern der Hinweis, die Besetzung zu pruefen
        // Nur Meldungen mit Bezug zur Firma (dieselbe Auswahl wie im Block Aktuell), nicht jede Schlagzeile des Verlaufs
        val bezogen = ExportHilfen.nachrichten(
            alleNachrichten.map { ExportHilfen.Meldung(it.title, it.source, it.published, it.summary) }, name, symbol, jetztMs, maxAnzahl = 40, branche = p?.industry.orEmpty(),
        ).behalten
        val wechsel = bezogen.filter { it.ms <= 0L || jetztMs - it.ms <= 120L * TAG_MS }.firstOrNull { ExportHilfen.fuehrungswechsel(it.titel) }?.titel.orEmpty()
        // Was zuletzt passiert ist: Quartalszahlen mit Veraenderung zum Vorjahresquartal, Ausblick gegen Erwartung, Kursreaktion, wichtigste Nachrichten
        val aktuell = if (bericht && p != null) runCatching {
            val qd = p.quartal
            val dollar = qd != null && (qd.umsatzWaehrung == "USD" || (qd.umsatzWaehrung == null && p.financialCurrency == "USD"))
            ExportAktuell.berechnen(
                ExportAktuell.Eingabe(
                    quartal = ExportAktuell.juengstesQuartal(p.quarterly),
                    umsatzWachstum = p.revenueGrowth.takeIf { it != 0.0 }, gewinnWachstum = p.earningsGrowth.takeIf { it != 0.0 },
                    waehrung = p.financialCurrency, ausblick = ausblick,
                    erwartung = if (dollar) (qd?.umsatz?.mittel ?: qd?.umsatzMittel) else null,
                    kurs = jahrKurse.map { it.close }, kursZeit = jahrKurse.map { it.t }, kursWaehrung = zielWaehrung,
                    nachrichten = bezogen,
                    jetztMs = jetztMs, abruf = ExportBericht.datumTeil(zeitText(r.ms, de, zone)), zeitZone = zone,
                ),
                de,
            )
        }.getOrNull() else null

        val ergebnis = ExportDaten(
            symbol = symbol, name = name, waehrung = zielWaehrung, kurs = kurs, aenderung = aenderung, stand = zeitText(r.ms, de, zone),
            kurve = jahrKurse.map { it.close }, kurveVon = jahrKurse.firstOrNull()?.let { ExportFormat.datum(it.t, de, zone) }.orEmpty(),
            kurveBis = jahrKurse.lastOrNull()?.let { ExportFormat.datum(it.t, de, zone) }.orEmpty(),
            sektor = p?.sector?.takeIf { it.isNotBlank() }?.let { sx(de).sectorName(it) }.orEmpty(),
            branche = p?.industry?.takeIf { it.isNotBlank() }?.let { sx(de).sectorName(ExportHilfen.branche(symbol, it)) }.orEmpty(),
            land = p?.country?.takeIf { it.isNotBlank() }?.let { sx(de).countryName(it) }.orEmpty(),
            mitarbeiter = p?.employees ?: 0, beschreibung = beschreibung?.text.orEmpty(), beschreibungWikipedia = beschreibung?.wikipedia == true,
            segmente = segmente, umsatzBericht = umsatzBericht, ausblick = ausblick, jahre = jahre, jahreWaehrung = p?.financialCurrency.orEmpty(),
            bilanzProfil = p?.takeIf { it.totalAssets > 0 && it.totalLiabilities > 0 }?.let { it.totalAssets to it.totalLiabilities },
            piotroski = piotroski, altman = altman, multiplikatoren = mult,
            modelle = modellErg?.zeilen.orEmpty(), urteil = modellErg?.urteil, wachstum = wachstum,
            analysten = analysten, revisionen = app.tryfolio.engine.Revisionen.alle(p?.revisionen.orEmpty()), dividende = div, insider = insiderErg.zeilen, insiderQuellen = insiderErg.quellen, halter = insiderErg.halter, historie = historie, landRisiko = landDaten, konzern = konzernDaten,
            szenarien = szenarien, markt = marktDaten, nachrichten = nachrichten,
            kursStand = kursStandText(q, de, symbol), kurveZeit = jahrKurse.map { it.t }, kurveAktuell = reihe.letzterAktuell, keineEinstufung = keineEinstufung,
            eurJeEinheit = inEuro, nachrichtenGesamt = alleNachrichten.size, waage = waageDaten,
            secVerkaeufe = secVerkaeufe, secHalter = secHalter, npx = secNpx, basisNetz = basisNetz, kegel = kegel,
            letztesJahrEnde = p?.mehr?.jahrEnde?.takeIf { it > 0L }?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString() }.orEmpty(),
            firmentext = firmentext, umsatzAnteil = umsatzAnteil, kapital = kapital, aktuell = aktuell, umsatzLaender = umsatzLaender, modellNotizen = modellErg?.notizen.orEmpty(), fuehrungswechsel = wechsel,
            fdic = fdic, yahooGenutzt = yahooAktiv, zeitZone = zone.id,
        )
        ergebnis.quellen = quellenFuer(ExportBericht.quellenIds(ergebnis), de)
        ergebnis.quellenAufloeser = { ids -> quellenFuer(ids, de) }
        // Kapitel, die fehlen, mit dem Grund
        val da = ExportBericht.kapitel(ergebnis).toSet()
        val fehlt = ArrayList<Pair<String, String>>()
        fun luecke(k: ExportKapitel, text: String) { if (k !in da) fehlt += k.name to text }
        luecke(ExportKapitel.BILANZ, ExportTexte.text(de, "lk.BILANZ"))
        luecke(ExportKapitel.BEWERTUNG, ExportTexte.text(de, "lk.BEWERTUNG"))
        luecke(
            ExportKapitel.MODELLE,
            when {
                p == null -> ExportTexte.text(de, "lk.MODELLE.profil")
                jahre.isEmpty() -> ExportTexte.text(de, "lk.MODELLE.jahre")
                else -> ExportTexte.text(de, "lk.MODELLE.wenig", listOf(modellErg?.gruende.orEmpty().ifBlank { ExportTexte.text(de, "grund.sonst") }))
            },
        )
        luecke(ExportKapitel.DIVIDENDE, ExportTexte.text(de, "lk.DIVIDENDE"))
        luecke(ExportKapitel.SZENARIEN, ExportTexte.text(de, "lk.SZENARIEN"))
        luecke(ExportKapitel.LAND, p?.country?.takeIf { it.isNotBlank() }?.let { ExportTexte.text(de, "lk.LAND.land", listOf(sx(de).countryName(it))) } ?: ExportTexte.text(de, "lk.LAND"))
        luecke(ExportKapitel.KONZERN, ExportTexte.text(de, "lk.KONZERN"))
        luecke(ExportKapitel.INSIDER, if (insiderNachricht != null) ExportTexte.text(de, "lk.INSIDER.news", listOf(insiderNachricht)) else ExportTexte.text(de, "lk.INSIDER"))
        // Teilluecken: das Kapitel ist da, ein Teil davon fehlt (Leitung, Insidergeschaefte, Beta, Kennzahlen)
        // Stehen Personen der Leitung in der Insider-Tabelle, sagt die Luecke das (keine Leitungsliste), nicht "keine Personen"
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

    // ------------------------------------------------------------ Bewertungsmodelle (Auftrag q81b)

    private fun annahmeText(a: Bewertungsmodelle.Annahme, bericht: String, de: Boolean): String = when (a.art.einheit) {
        Bewertungsmodelle.Einheit.PROZENT -> ExportFormat.prozent(a.wert, 1, de)
        Bewertungsmodelle.Einheit.GELD -> ExportFormat.preis(a.wert, de) + " " + bericht
        Bewertungsmodelle.Einheit.FAKTOR -> ExportFormat.zahl(a.wert, 1, de) + "×"
        Bewertungsmodelle.Einheit.ZAHL -> if (a.art == Bewertungsmodelle.Art.JAHRE) BewertungsmodelleTexte.text(de, "jahre", listOf(ExportFormat.zahl(a.wert, 0, de)))
            else if (a.art == Bewertungsmodelle.Art.LEASING) app.tryfolio.i18n.Bewertung090Texte.text(de, if (a.wert > 0.5) "leasing.1" else "leasing.0") else ExportFormat.zahl(a.wert, 2, de)
    }

    // Begruendung der Einstufung: der Satz nennt die Regel, die das Urteil tatsaechlich ausgeloest hat (Spanne, Waage, Bank, sonst die
    // Grundschwellen), damit Urteil und Begruendung dieselbe Regel nennen
    internal fun grundSatz(h: Bewertungsmodelle.Herleitung, anzahl: Int, de: Boolean): String {
        fun marge(v: Double) = ExportFormat.prozentKlug(v, de, true)
        return when {
            h.spanne > 0 -> ExportTexte.text(de, "urteil.grundSpanne", listOf(marge(h.marge), marge(-Bewertungsmodelle.SPANNE_MARGE_MIN), anzahl.toString()))
            h.falle -> ExportTexte.text(de, "urteil.grundFalle", listOf(marge(h.marge), ExportFormat.mitVorzeichen((h.waage ?: 0).toDouble(), 0, de)))
            h.bankFalle -> ExportTexte.text(de, "urteil.grundBank", listOf(marge(h.marge)))
            else -> when (h.ergebnis) {
                Bewertungsmodelle.Einstufung.KAUFEN -> ExportTexte.text(de, "urteil.grundKaufen", listOf(marge(h.marge), marge(h.kaufenAb)))
                Bewertungsmodelle.Einstufung.VERKAUFEN -> ExportTexte.text(de, "urteil.grundVerkaufen", listOf(marge(h.marge), marge(h.verkaufenUnter)))
                else -> ExportTexte.text(de, "urteil.grundHalten", listOf(marge(h.marge), marge(h.verkaufenUnter), marge(h.kaufenAb)))
            }
        }
    }

    private fun annahmeText085(a: app.tryfolio.engine.Bewertungsmodelle085.Annahme, bericht: String, de: Boolean): String = when (a.art.einheit) {
        Bewertungsmodelle.Einheit.PROZENT -> ExportFormat.prozent(a.wert, 1, de)
        Bewertungsmodelle.Einheit.GELD -> ExportFormat.preis(a.wert, de) + " " + bericht
        Bewertungsmodelle.Einheit.FAKTOR -> ExportFormat.zahl(a.wert, 1, de) + "×"
        Bewertungsmodelle.Einheit.ZAHL -> if (a.art == app.tryfolio.engine.Bewertungsmodelle085.Art.JAHRE || a.art == app.tryfolio.engine.Bewertungsmodelle085.Art.HALBWERTSZEIT)
            BewertungsmodelleTexte.text(de, "jahre", listOf(ExportFormat.zahl(a.wert, 0, de)))
        else if (a.art == app.tryfolio.engine.Bewertungsmodelle085.Art.LEASING) app.tryfolio.i18n.Bewertung090Texte.text(de, if (a.wert > 0.5) "leasing.1" else "leasing.0")
        else ExportFormat.zahl(a.wert, 2, de)
    }

    // gruende: die haeufigsten Gruende, warum Modelle nicht rechenbar sind, als Text (leer, wenn alle rechenbar waren)
    private class ModellErgebnis(val zeilen: List<ExportDaten.ModellZeile>, val urteil: ExportDaten.Urteil?, val gruende: String, val notizen: List<String> = emptyList())

    // Eine Zeile je anwendbarem Modell (nicht anwendbare entfallen) und das Gesamturteil mit Einstufung, Kursziel und Sicherheitsmarge
    // US-Branchendurchschnitt des KGV (Damodaran) fuer die Branche des Werts; null ohne Daten
    private suspend fun damodaranKgv(p: MarketApi.Profile): Double? = withContext(Dispatchers.Default) {
        runCatching { Damodaran.lesen(app.tryfolio.market.Daten.text(Damodaran.DATEI))?.let { d -> Damodaran.branche(d, p.industry)?.werte?.lastOrNull() } }.getOrNull()
    }

    // [0.83] KGV konsistent zum gezeigten Kurs und LTM-EPS, wenn beide positiv und in derselben Waehrung stehen; sonst das KGV des Anbieters
    internal fun konsistentesKgv(kurs: Double?, eps: Double?, kursWaehrung: String, berichtWaehrung: String, anbieterKgv: Double?): Double? {
        val gleicheWaehrung = berichtWaehrung.isBlank() || kursWaehrung.isBlank() || berichtWaehrung == kursWaehrung
        if (gleicheWaehrung && kurs != null && kurs > 0.0 && kurs.isFinite() && eps != null && eps > 0.0 && eps.isFinite()) {
            return kurs / eps
        }
        return anbieterKgv
    }

    // [0.85 E-2] Punktestand (-100..+100) konsistent aus den gezeigten Punkten der Waage berechnen (gleiche Formel wie BullBear.waage)
    internal fun waageWert(punkte: List<ExportDaten.WaagePunkt>): Int? {
        val plus = punkte.filter { it.dafuer }.sumOf { it.gewicht }
        val minus = punkte.filter { !it.dafuer }.sumOf { it.gewicht }
        if (plus + minus <= 0.0) return null
        return Math.round((plus - minus) / (plus + minus) * 100.0).toInt()
    }

    // Die Punkte der Waage der Wertpapierseite mit Gewicht und Text in der Sprache des Exports (die Waage kommt mit ihren Punkten aus
    // der Seite); null ohne Waage oder ohne Punkte
    // [RM-31] divRendite: Dividendenrendite des Dividendenkapitels in Prozent (Zahlungen der letzten zwoelf Monate durch den Kurs). Der Satz der
    // Waage nennt dieselbe Zahl statt der Rendite des Anbieters (3,2 gegen 3,10 auf einer Seite).
    internal fun waageDaten(w: app.tryfolio.engine.BullBear.Waage?, p: MarketApi.Profile?, q: Quote?, de: Boolean, reihe: ExportSchluss.Reihe, hatInsider: Boolean = true, divRendite: Double? = null): ExportDaten.WaageDaten? {
        if (w == null || w.punkte.isEmpty()) return null
        val waehrung = p?.financialCurrency?.ifBlank { null } ?: q?.nativeCurrency.orEmpty()
        val quartal = p?.let { ExportAktuell.juengstesQuartal(it.quarterly) }?.label?.takeIf { it.isNotBlank() }?.let { ExportAktuell.quartalName(it, de) }
        val schlusse = reihe.schluss.map { it.close }
        val punkte = w.punkte.mapNotNull { pt ->
            if (!hatInsider && (pt.schluessel == "INSIDER_KAUFEN" || pt.schluessel == "INSIDER_VERKAUFEN")) return@mapNotNull null
            val ptText = if (pt.kennzahl == app.tryfolio.engine.BullBear.Kennzahl.DIVIDENDE_SOLIDE && divRendite != null && divRendite > 0.0 && pt.werte.isNotEmpty()) {
                pt.copy(werte = listOf(divRendite) + pt.werte.drop(1))
            } else pt
            val text = runCatching { bbPunktText(ptText, q?.nativeCurrency.orEmpty(), sx(de)) { v -> ExportFormat.kompakt(v, de) + (if (waehrung.isBlank()) "" else " $waehrung") } }.getOrNull()
            // Die Aenderungen der Quartalszahlen nennen ihren Zeitraum: gegenueber dem Vorjahresquartal, [0.83] mit dem Quartal, wenn es bekannt ist
            val zeitraum = if (pt.schluessel in setOf("WACHSTUM", "SCHRUMPFT", "GEWINNWACHSTUM", "GEWINN_FAELLT"))
                " " + (if (quartal != null) ExportTexte.text(de, "waage.vorjahresquartalQ", listOf(quartal)) else ExportTexte.text(de, "waage.vorjahresquartal")) else ""
            if (text.isNullOrBlank()) null else {
                val fertig = when (pt.schluessel) {
                    // [0.83] Der Kursrueckgang der Waage rechnet gegen das 52-Wochen-Hoch der Quelle (Tageshoechstkurs). Im Export steht der Abstand zum
                    // hoechsten Schlusskurs des Charts, damit die Prozentzahl zu den Zahlen der Seite passt
                    "WEIT_UNTER_HOCH" -> ExportSchluss.abstandZumHoch(schlusse, q?.let { it.nativePrice.takeIf { n -> n > 0 } ?: it.price } ?: 0.0)
                        ?.takeIf { it < 0.0 }?.let { ExportTexte.text(de, "waage.untenHoch", listOf(ExportFormat.anteil(-it, 0, de))) } ?: text
                    // [0.83] Kursziele nennen die Waehrung wie der Rest der Seite (Kuerzel statt Zeichen)
                    "ANALYSTEN_POSITIV", "ANALYSTEN_SKEPTISCH", "ANALYSTEN_VERHALTEN" -> waehrungKuerzel(text, q?.nativeCurrency.orEmpty())
                    else -> text
                }
                ExportDaten.WaagePunkt(pt.seite == app.tryfolio.engine.BullBear.Seite.BULL, pt.gewicht, fertig + zeitraum, pt.schluessel)
            }
        }
        val wert = waageWert(punkte) ?: return null
        return ExportDaten.WaageDaten(wert, punkte)
    }

    // [0.85 E-1] "Kursziel 3,50 $" -> "Kursziel 3,50 USD", "target $185.00" -> "target USD 185.00": Waehrungszeichen hinter und vor Zahlen durch das Kuerzel ersetzen
    internal fun waehrungKuerzel(text: String, waehrung: String): String {
        if (waehrung.length != 3 || waehrung != waehrung.uppercase()) return text
        val zeichen = app.tryfolio.engine.Derivatives.currencySymbol(waehrung)
        if (zeichen == waehrung) return text
        val esc = Regex.escape(zeichen)
        val nach = Regex("(?<=\\d)[ \\u00A0]$esc").replace(text, " $waehrung")
        return Regex("(?<!\\p{L})$esc[ \\u00A0]?(?=\\d)").replace(nach, "$waehrung ")
    }

    // [0.86] Eingepreistes und bisheriges Wachstum mit derselben Rechnung und denselben Eingaben wie die Bewertungszeile der Seite
    // (KGV des Anbieters, Dividendenrendite des Profils, Branchen-KGV aus den Katalogwerten, Gewinne des Profils, Schnitt bei Gewinnspitze)
    private suspend fun wachstumRechnen(
        state: AppState, r: ExportRoh<ExportEingang>, symbol: String, p: MarketApi.Profile, q: Quote?, jahre: List<Qualitaet.Jahr>, fx: Map<String, Double>,
    ): ExportDaten.Wachstum? {
        val branche = r.je("brancheKgvSeite") { runCatching { branchenKgv(state, symbol) }.getOrNull() }
        val lage = bewertungslage(p, q, branche) ?: return null
        val seite = SeitenWaehrung(Fmt.anzeigeWaehrung, fx)
        val schnitt = if (p.jeAktieGesperrt || jahre.isEmpty()) null else {
            val handel = q?.nativeCurrency.orEmpty()
            val bericht = jahre.last().waehrung.ifBlank { p.financialCurrency }.ifBlank { handel }
            berichtsKurs(q?.nativePrice ?: 0.0, handel, bericht, seite)?.let { k ->
                val splits = if (GewinnSchnitt.splitVerdacht(jahre, p.mehr.aktien)) r.je("splits") { ohneAbbruch { state.market.splits(symbol) }.getOrNull().orEmpty() } else emptyList()
                GewinnSchnitt.berechne(jahre, splits, p.mehr.aktien, k)
            }
        }
        val (noetig, _) = noetigWachstum(lage, p, schnitt)
        return ExportDaten.Wachstum(noetig, lage.zielKgv, lage.bisher, lage.von, lage.bis, lage.erwartet)
    }

    // Eine Zeile je anwendbarem Modell (nicht anwendbare entfallen) und das Gesamturteil mit Einstufung, Kursziel und Sicherheitsmarge
    private suspend fun modelleRechnen(
        state: AppState, r: ExportRoh<ExportEingang>, fx: Map<String, Double>, riskFree: Double,
        symbol: String, p: MarketApi.Profile, q: Quote?, jahre: List<Qualitaet.Jahr>, kurse: List<Candle>, tnx: Double?, de: Boolean,
        waage: app.tryfolio.engine.BullBear.Waage? = null, brancheKgv: Double? = null, brancheDam: Boolean = false, waageDaten: ExportDaten.WaageDaten? = null,
    ): ModellErgebnis {
        fun bt(key: String, vararg w: String) = BewertungsmodelleTexte.text(de, key, w.toList())
        val seite = SeitenWaehrung(Fmt.anzeigeWaehrung, fx)
        // [0.90] Dieselbe Eingabe wie die Wertpapierseite: eine gemeinsame Ladefunktion (Zinsen, Kurse, SEC-Stichtage, Dividenden, Splits), keine Kopie
        val daten = modellDatenLaden(state, symbol, q, p, jahre)
        val lage = modellEingabe(p, q, jahre, seite, riskFree * 100.0, daten, brancheKgv, laenderPraemieFuer(p.country))
        // [0.86] Waage des Urteils: derselbe (ggf. gefilterte) Wert, der im PDF hergeleitet wird
        val effektiveWaage = when {
            waageDaten != null -> waageDaten.wert
            waage != null && waage.punkte.isEmpty() -> waage.wert
            else -> null
        }
        // Eine Quelle fuer Modellmenge, Median und Urteil: dieselbe Funktion wie die Wertpapierseite (Basis- und Zusatzmodelle)
        val aus = Bewertungsmodelle085.auswerten(lage.eingabe, effektiveWaage, kennzahlenFehlen(p, q))
        val ergebnisse = aus.basis
        val kurs = lage.eingabe.kurs
        val bericht = lage.bericht
        // Nur die Modelle, die auch in Median und Spanne zaehlen (ohne Net-Net): "Alle 8" und "von 9 gezeigt" waren widerspruechlich
        val zeilenBasis = aus.zaehlendeBasis.filter { it.anwendbar && it.wertJeAktie != null && it.modell.gesamt }.map { e ->
            val v = e.wertJeAktie ?: 0.0
            ExportDaten.ModellZeile(
                bt("m." + e.modell.name), ExportFormat.preis(v, de) + " " + bericht,
                e.annahmen.joinToString(", ") { a ->
                    // [3011] Rueckfall auf den Jahresabschluss: Hinweis statt Zahl
                    if (a.art == Bewertungsmodelle.Art.ABSCHLUSS_STATT_TTM) return@joinToString app.tryfolio.i18n.Offene3011Texte.text(de, "bm.abschlussExport")
                    (if (e.modell == Bewertungsmodelle.Modell.KGV_BRANCHE && a.art == Bewertungsmodelle.Art.KGV) ExportTexte.text(de, if (brancheDam) "modelle.brancheDamodaran" else "bew.brancheQuelle")
                    else if (a.art == Bewertungsmodelle.Art.JAHRE) ExportTexte.text(de, "a.zeitraum") else bt("a." + a.art.name).ifBlank { app.tryfolio.i18n.Bewertung090Texte.text(de, "a." + a.art.name) }) +
                        " " + annahmeText(a, bericht, de)
                },
                // Marge je Modell mit derselben Bezugsgroesse wie die Sicherheitsmarge: (Wert minus Kurs) durch Wert
                Bewertungsmodelle.margeJeModell(v, kurs)?.let { ExportBericht.margeText(it, de) }.orEmpty(),
                v,
            )
        }
        // Zusatzmodelle (EV/FCF, Entity-FCF, EVA, REIT, Dividenden-H-Modell): zaehlen in Median und Spanne wie auf der Seite
        val zeilenErweitert = aus.zaehlendeErweiterung.map { e ->
            val v = e.wertJeAktie ?: 0.0
            ExportDaten.ModellZeile(
                Bewertungsmodelle085Texte.text(de, "m." + e.modell.name).ifBlank { app.tryfolio.i18n.Bewertung090Texte.text(de, "m." + e.modell.name) }, ExportFormat.preis(v, de) + " " + bericht,
                e.annahmen.joinToString(", ") { a ->
                    Bewertungsmodelle085Texte.text(de, "a." + a.art.name).ifBlank { app.tryfolio.i18n.Bewertung090Texte.text(de, "a." + a.art.name) } + " " + annahmeText085(a, bericht, de)
                },
                Bewertungsmodelle.margeJeModell(v, kurs)?.let { ExportBericht.margeText(it, de) }.orEmpty(),
                v,
            )
        }
        val zeilen = zeilenBasis + zeilenErweitert
        // Rechenweg des Ertragswerts: Gewinn je Aktie durch Kapitalkosten, dazu Kasse minus Finanzschulden je Aktie (sonst passt der Wert nicht zur Formel)
        val notizen = ArrayList<String>()
        if (daten.vorlaeufig) notizen += app.tryfolio.i18n.Bewertung090Texte.text(de, "vorlaeufig.satz")
        ergebnisse.firstOrNull { it.modell == Bewertungsmodelle.Modell.EPV && it.anwendbar && it.wertJeAktie != null }?.let { ep ->
            val v = ep.wertJeAktie ?: return@let
            val kk = ep.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.KAPITALKOSTEN }?.wert
            val eps = ep.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.GEWINN_JE_AKTIE }?.wert
            if (kk != null && eps != null) ExportHilfen.ertragswertRechnung(eps, kk, v, bericht, de)?.let { notizen += it }
        }
        // Zeitbezug des Buchwerts (Geschaeftsjahr) gegen das KBV des Anbieters
        ergebnisse.firstOrNull { it.modell == Bewertungsmodelle.Modell.GRAHAM_ZAHL && it.anwendbar }?.let { gz ->
            val bw = gz.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.BUCHWERT_JE_AKTIE }?.wert
            ExportHilfen.buchwertHinweis(bw, kurs, p.priceToBook.takeIf { it > 0.0 }, jahre.lastOrNull()?.ende?.take(4), bericht, de)?.let { notizen += it }
        }
        val gruende = ergebnisse.filter { !it.anwendbar }.mapNotNull { it.grund }.groupingBy { it }.eachCount().entries
            .sortedByDescending { it.value }.take(2).map { ExportTexte.text(de, "grund." + it.key.name).ifBlank { ExportTexte.text(de, "grund.sonst") } }
            .distinct().joinToString(", ")
        // [0.85 E-2] Gesamturteil rechnet mit demselben (ggf. gefilterten) Waage-Wert, der im PDF hergeleitet wird (oben bestimmt)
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
            fun marge(v: Double) = ExportFormat.prozentKlug(v, de, true)
            // Ein Urteil braucht mindestens vier Modelle mit Wert (Bewertungsmodelle.SPANNE_MIN_MODELLE); darunter steht nur die Spanne, mit Grund
            val tragfaehig = Runde17x.tragfaehig(it.anzahl)
            val werteAlle = aus.werte
            val lagKurs = Runde17x.lage(kurs, werteAlle)
            val streu = aus.streuFaktor
            val grund = if (!tragfaehig) ExportBericht.einzahl(de, "urteil.zuWenig", it.anzahl, Widerspruch.MIN_MODELLE_URTEIL.toString()) else herl?.let { h ->
                // Der Satz nennt die Regel, die das Urteil tatsaechlich ausgeloest hat (Spanne, Waage, Bank), nicht nur die Grundschwellen
                val satz = grundSatz(h, it.anzahl, de)
                if (h.waage != null && h.spanne == 0 && !h.falle && !h.bankFalle && Bewertungsmodelle.genannteSchwelleVerschoben(h.kaufenAb, h.verkaufenUnter, h.ergebnis)) {
                    val w = ExportFormat.mitVorzeichen(h.waage.toDouble(), 0, de)
                    satz + " " + (if (waageDaten != null) ExportTexte.text(de, "urteil.grundWaage", listOf(w, ExportFormat.zahl(waageDaten.dafuer, 1, de), ExportFormat.zahl(waageDaten.dagegen, 1, de)))
                    else ExportTexte.text(de, "urteil.grundWaage0", listOf(w)))
                } else satz
            }.orEmpty()
            // Die Einordnung nennt, wo der Kurs gegen alle Modellwerte liegt, wenn er ausserhalb liegt (sonst wuerde "fair bewertet" neben einem Kurs ueber allen Werten stehen)
            val einordnung = when {
                !tragfaehig -> ""
                lagKurs == 1 -> ExportTexte.text(de, "urteil.ueberAlle")
                lagKurs == -1 -> ExportTexte.text(de, "urteil.unterAlle")
                else -> ""
            }
            val warnung = if (tragfaehig) streu?.takeIf { f -> f > Runde17x.STREUUNG_WARNUNG }?.let { f -> ExportTexte.text(de, "urteil.uneinig", listOf(ExportFormat.zahl(f, 1, de))) }.orEmpty() else ""
            // Bei Uneinheitlich (Streuung ueber der Grenze des Berichts) endet die Herleitung auf "Uneinheitlich" und nennt den Median allein in einem Satz
            // Dieselbe Streuung wie ExportBericht.streuung(d): die Modellwerte der gezeigten Zeilen
            val streuBericht = aus.streuFaktor
            val uneinheitlichDa = tragfaehig && aus.uneinheitlich
            val medianAussage = if (!uneinheitlichDa) "" else (it.einstufung?.let { s -> bt("stufe." + s.name) }.orEmpty())
            val herleitungListe = if (!tragfaehig) emptyList() else BewertungsmodelleTexte.herleitung(
                de, it, ExportFormat.preis(it.median, de) + " " + bericht, kurs?.let { k -> ExportFormat.preis(k, de) + " " + bericht } ?: "–",
                effektiveStufe?.let { st -> sx(de).bbStufe(st.ordinal) },
                { v -> ExportFormat.prozentKlug(v, de) }, { v -> ExportFormat.prozentKlug(v, de, true) }, { v -> ExportFormat.zahl(v, 1, de) },
                uneinheitlich = if (uneinheitlichDa) (streuBericht ?: 0.0) to medianAussage else null,
            )
            ExportDaten.Urteil(
                einstufung = if (tragfaehig) it.einstufung?.let { s -> bt("stufe." + s.name) }.orEmpty() else "", kursziel = it.kursziel,
                sicherheitsmarge = it.sicherheitsmarge?.let { m -> m / 100.0 },
                einordnung = einordnung,
                methode = ExportTexte.text(de, "urteil.methodeText", listOf(it.anzahl.toString())),
                spanne = ExportFormat.preis(it.unten, de) + (if (de) " bis " else " to ") + ExportFormat.preis(it.oben, de) + " " + bericht,
                waehrung = bericht,
                stufe = if (tragfaehig) it.einstufung else null,
                herleitung = herleitungListe, medianAussage = medianAussage,
                grenzen = BewertungsmodelleTexte.grenzen(de) { v -> ExportFormat.prozent(v, 0, de) },
                grenzeKurz = if (tragfaehig) BewertungsmodelleTexte.grenzeKurz(de, it.einordnung) else "",
                spanneAlle = if (werteAlle.size >= 2) ExportFormat.preis(werteAlle.min(), de) + (if (de) " bis " else " to ") + ExportFormat.preis(werteAlle.max(), de) + " " + bericht else "",
                grund = grund, anzahl = it.anzahl, warnung = warnung,
            )
        }
        return ModellErgebnis(zeilen, urteil, gruende, notizen)
    }

    // ------------------------------------------------------------ Insider und grosse Halter

    // sekRoh: die Namen so, wie die SEC sie schreibt (klein), damit dieselben Namen anderswo gleich lesbar werden
    private class InsiderErgebnis(val zeilen: List<ExportDaten.InsiderZeile>, val quellen: List<String>, val halter: List<ExportDaten.Halter>, val sekRoh: Set<String> = emptySet())

    // [0.83] BaFin-Abruf im Export: Netzabruf mit Zeitgrenze und sicherem Rueckfall auf den lokalen Bestand
    internal suspend fun bafinFuerExport(
        mitNetz: Boolean,
        laden: suspend (Boolean) -> Bafin.Datei?,
        lokal: () -> Bafin.Datei?,
        zeitgrenzeMs: Long = 15_000L,
    ): Bafin.Datei? {
        if (mitNetz) {
            val frisch = ohneAbbruch { withTimeoutOrNull(zeitgrenzeMs) { laden(true) } }.getOrNull()
            if (frisch != null) return frisch
        }
        return lokal() ?: ohneAbbruch { laden(false) }.getOrNull()
    }

    // [0.85 R-1] BaFin-Rolle in DE und EN lokalisieren; bei anonymisierten nahestehenden Personen leer (Name traegt die Rolle schon)
    internal fun bafinRolle(rolle: String, nahestehend: Boolean, de: Boolean): String {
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

    // [0.85 R-1] EU-/Welt-Insider-Rolle: bei nahestehenden Personen leer (keine Redundanz), bei r == "N" "Nahestehende Person" statt SEC-"Grossaktionaer"
    internal fun euRolle(rolle: String, titel: String, nahestehend: Boolean, de: Boolean): String {
        if (nahestehend) return ""
        if (titel.isNotBlank()) return titel
        if (rolle == "N") return ExportTexte.text(de, "rolle.euN")
        return ExportTexte.text(de, "rolle." + rolle)
    }

    private suspend fun insiderLaden(
        state: AppState, r: ExportRoh<ExportEingang>, symbol: String, isin: String, name: String, sec: SecInsider.Datei?, bericht: Boolean, de: Boolean,
    ): InsiderErgebnis {
        val ab = Uhr.heute().minusDays(365).toString()
        val zeilen = ArrayList<ExportDaten.InsiderZeile>()
        val quellen = LinkedHashSet<String>()
        // SEC (US-Meldungen, gespeicherter Stand)
        // Bei einer Notierung ausserhalb der USA (H7H.F, UBER.WA) fuehrt die SEC die Firma unter dem Kuerzel des Emittenten
        val kuerzel = ExportHilfen.sekKuerzel(symbol, isin, name, sec?.geschaefte.orEmpty().map { it.k to it.e }.distinct())
        val sekRoh = HashSet<String>()
        for (g in sec?.geschaefte.orEmpty()) {
            if (!g.k.equals(kuerzel, true) || g.d < ab) continue
            sekRoh += g.person.lowercase()
            zeilen += ExportDaten.InsiderZeile(g.d, InsiderAnzeige.person(g.p), InsiderAnzeige.titel(g.t.ifBlank { ExportTexte.text(de, "rolle." + g.r) }, de), g.kauf, g.wert.takeIf { it > 0 }, "USD")
            quellen += "sec"
        }
        // BaFin (Deutschland): Eigengeschaefte und Stimmrechtsmeldungen
        val bafin = r.je("bafin") {
            bafinFuerExport(
                mitNetz = bericht && isin.isNotBlank() && !isin.startsWith("US"),
                laden = { netz -> state.bafinLaden(netz = netz, isin = isin) },
                lokal = { state.bafin.value },
            )
        }
        var halter = emptyList<ExportDaten.Halter>()
        if (bafin != null) {
            for (g in bafin.eigengeschaefte) {
                val meins = (isin.isNotBlank() && g.isin == isin) || g.k == symbol
                if (!meins || g.d < ab || !(g.kauf || g.verkauf) || !(g.i.isBlank() || g.i.equals("Aktie", true))) continue
                zeilen += ExportDaten.InsiderZeile(
                    g.d, ExportHilfen.personName(ExportHilfen.nameNormal(Nahestehend.anzeige(g.p, de = de))),
                    bafinRolle(g.r, Nahestehend.ist(g.p), de), g.kauf, g.vol?.takeIf { it > 0 }, g.w.ifBlank { "EUR" }, g.pk,
                )
                quellen += "bafin"
            }
            val roh = Bafin.anteileAn(name, bafin.stimmrechte).take(10)
            val zweiJahre = Uhr.heute().minusYears(2).toString()
            fun alt(d: String) = d.length >= 10 && d.take(10) < zweiJahre
            // Meldungen mit demselben Anteil sind Zurechnungen derselben Stimmrechte (Familie, Holding): eine Zeile mit der Zahl;
            // Meldungen aelter als zwei Jahre tragen ein graues Datum
            halter = Runde17x.halterGruppen(roh.map { Triple(ExportHilfen.personName(ExportHilfen.nameNormal(it.m)), it.gesamt, it.d) }).flatMap { gr ->
                if (gr.anzahl >= 3) listOf(ExportDaten.Halter(ExportTexte.text(de, "halter.gruppe", listOf(gr.erster, (gr.anzahl - 1).toString())), gr.anteil, gr.datum, gr.anzahl, alt(gr.datum)))
                else gr.stellen.map { i -> ExportDaten.Halter(ExportHilfen.personName(ExportHilfen.nameNormal(roh[i].m)), roh[i].gesamt, roh[i].d, 1, alt(roh[i].d)) }
            }
            if (halter.isNotEmpty()) quellen += "bafin"
        }
        // Register weiterer Laender und weltweit (wie die Karte "Insider" der Seite)
        val boerse = InsiderWelt.ort(symbol, isin)
        val eu: List<EuInsider.Geschaeft> = r.je("eu") { runCatching {
            if (boerse != null) {
                if (bericht) state.weltLaden(symbol, isin)
                state.weltInsider.value[symbol]?.second.orEmpty()
            } else if (isin.length == 12) {
                isin.take(2).uppercase().takeIf { it !in EuInsider.LAENDER }?.let { runCatching { state.euLaden(it, netz = false) } }
                val land0 = EuInsider.landFuerIsin(isin)
                for (land in listOfNotNull(land0).ifEmpty { EuInsider.LAENDER }) {
                    val d = runCatching { state.euLaden(land, netz = false) }.getOrNull() ?: continue
                    if (bericht && (land0 == land || d.geschaefte.any { it.isin == isin })) runCatching { state.euLaden(land) }
                }
                state.euInsider.value.values.maxByOrNull { l -> l.geschaefte.count { it.isin == isin } }?.geschaefte.orEmpty().filter { it.isin == isin }
            } else emptyList()
        }.getOrDefault(emptyList()) }
        for (g in eu) {
            if (g.d < ab || !(g.kauf || g.verkauf)) continue
            zeilen += ExportDaten.InsiderZeile(
                g.d, ExportHilfen.personName(ExportHilfen.nameNormal(Nahestehend.anzeige(g.p, g.e, de))),
                euRolle(g.r, g.t, Nahestehend.ist(g.p), de), g.kauf, g.wert.takeIf { it > 0 }, g.w.ifBlank { "EUR" }, g.pk,
            )
            quellen += if (boerse != null) "welt" else "europa"
        }
        return InsiderErgebnis(zeilen.sortedByDescending { it.datum }, quellen.toList(), halter, sekRoh)
    }

    // ------------------------------------------------------------ Vielfache ueber die Jahre

    // [0.84] Zeilen des Basisnetzes (Rolle, Name, Wert), ohne Netzabruf aus Katalog, 13F und ETF-Bestaenden
    private fun basisNetzZeilen(symbol: String, name: String, de: Boolean): List<Triple<String, String, String>> {
        val basis = app.tryfolio.engine.Netz.basis()
        val firma = netzKnoten(basis, symbol, name)
        val g0 = netzGraph(basis, firma, null)
        val erg = app.tryfolio.engine.NetzBasis.ergaenzen(firma, g0, NetzAnzeige.heute(), app.tryfolio.data.AssetType.STOCK)
        if (!erg.istBasis) return emptyList()
        return erg.graph.kanten(firma.id).filter { app.tryfolio.engine.NetzBasis.istBasisKante(it) }.mapNotNull { k ->
            val andere = erg.graph.knoten[if (k.von == firma.id) k.nach else k.von] ?: return@mapNotNull null
            val art = k.id.removePrefix(app.tryfolio.engine.NetzBasis.PRAEFIX).substringBefore(':')
            val rolle = ExportTexte.text(de, "basis." + art).ifBlank { return@mapNotNull null }
            val wert = k.umfang?.takeIf { it.einheit == app.tryfolio.engine.Netz.Einheit.USD && it.wert > 0.0 }?.let { ExportFormat.kompakt(it.wert, de) + " USD" }.orEmpty()
            Triple(rolle, andere.anzeige(de), wert)
        }
    }

    // Bewertung gegen die eigene Geschichte: Quelle und Rechnung der Karte in der App (spannenLader, Historie078.bandAnsicht), Ansicht "Alle"
    // ohne ausgeblendete Stichtage, dazu die Zeitraeume 3, 5 und 10 Jahre. Das Vielfache im Kapitel Bewertung steht dabei, wenn es abweicht.
    private suspend fun historieLaden(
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
            bandDaten(z, kapitel)
        }

    // ------------------------------------------------------------ Ereignisse ohne Zahl (Taiwan, Hormus, Embargo)

    // Alle drei, wenn die Aktie bei mindestens einem im Einflussverzeichnis betroffen ist; sonst keine
    private fun ereignisseRechnen(symbol: String, name: String, de: Boolean): List<ExportDaten.Ereignis> {
        val index = Einflussverzeichnis.geladen
        val bestand = listOf(Einflussverzeichnis.Bestand(katalogWertbild(symbol), name, 1.0))
        val heute = Uhr.heute().toEpochDay()
        val liste = Szenarien.Ereignis.entries.map { e ->
            val b = Szenarien.ereignis(e, index, bestand, heute).betroffen.firstOrNull()
            val detail = when {
                b == null -> ""
                b.rohstoffe.isNotEmpty() -> sx(de).szBraucht(b.rohstoffe.joinToString(", ") { if (de) it.de else it.en.lowercase() })
                // Der Beleg steht nur auf Deutsch, wo kein englischer Text vorliegt, entfaellt er in der englischen Fassung
                else -> if (de) b.beleg else b.belegEn
            }
            ExportDaten.Ereignis(ExportTexte.text(de, "ev." + e.name), b != null, detail)
        }
        return if (liste.any { it.betroffen }) liste else emptyList()
    }

    // ------------------------------------------------------------ Quellen aus der Quellenliste der App

    private fun nameUndLizenz(text: String): Pair<String, String> {
        val i = text.indexOf(" (")
        return if (i < 0) text to "" else text.substring(0, i) to text.substring(i + 2).removeSuffix(")")
    }

    // Name und Lizenz je Kennung aus Quellenbuendel.ARTEN und der Datenquellen-Seite (S.dqName, S.dqLizenz); die Quellen des
    // Laenderrisikos mit der Lizenzangabe der Laenderblaetter (pflichtQuelle)
    internal fun quellenFuer(ids: List<String>, de: Boolean): List<Pair<String, String>> = quellenRoh(ids, de).map { (n, l) ->
        n to (if (l.startsWith("Gemeinfrei") || l.startsWith("Public domain")) l.replaceFirstChar { it.lowercase() } else l)
    }

    private fun quellenRoh(ids: List<String>, de: Boolean): List<Pair<String, String>> = ids.mapNotNull { id ->
        when (id) {
            "land:worldbank" -> pflichtQuelle("Weltbank", "https://data.worldbank.org", de)?.let { nameUndLizenz(it.name) }
            "land:ucdp" -> pflichtQuelle("UCDP", "https://ucdp.uu.se", de)?.let { nameUndLizenz(it.name) }
            "land:opensanctions" -> pflichtQuelle("OpenSanctions", "https://www.opensanctions.org", de)?.let { nameUndLizenz(it.name) }
            "land:sanktionen" -> ExportTexte.text(de, "q.sanktionen") to ExportTexte.text(de, "lic.amtlich")
            "land:reise" -> ExportTexte.text(de, "q.reise") to ExportTexte.text(de, "lic.gemeinfrei")
            "land:factbook" -> ExportTexte.text(de, "q.factbook") to ExportTexte.text(de, "lic.gemeinfrei")
            "cboe" -> ExportTexte.text(de, "q.cboe") to ExportTexte.text(de, "lic.cboe")
            "damodaran" -> ExportTexte.text(de, "q.damodaran") to ExportTexte.text(de, "lic.damodaran")
            "fdic" -> ExportTexte.text(de, "q.fdic") to ExportTexte.text(de, "lic.gemeinfrei")
            "news" -> ExportTexte.text(de, "q.nachrichten") to ExportTexte.text(de, "lic.titel")
            "modelle" -> ExportTexte.text(de, "q.modelle") to ExportTexte.text(de, "lic.eigen")
            "mempool" -> app.tryfolio.market.MempoolSpaceApi.QUELLE_NAME to ""
            else -> Quellenbuendel.ARTEN.firstOrNull { it.id == id }?.let { a -> (if (id == "yahoo") "Yahoo Finance" else sx(de).dqName(id)) to (if (a.lizenz == Quellenbuendel.Lizenz.GEMEINFREI) ExportTexte.text(de, "lic.gemeinfrei") else sx(de).dqLizenz(a.lizenz)) }
        }
    }
}
