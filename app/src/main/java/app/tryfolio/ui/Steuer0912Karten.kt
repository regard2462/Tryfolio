package app.tryfolio.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Lang
import app.tryfolio.data.Range
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.PortfolioTools
import app.tryfolio.engine.Quellensteuer
import app.tryfolio.engine.Steuerwerte
import app.tryfolio.engine.Tax
import app.tryfolio.engine.Trading
import app.tryfolio.engine.Uhr
import app.tryfolio.engine.Vorabpauschale
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Steuer0912Texte
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

// Tax page Germany, extensions of 09.12.2026: Vorabpauschale of the ETFs in the portfolio and withholding tax on foreign dividends.
// Both cards compute in the background and appear when there is something to show.

private fun pctKurz(v: Double): String = if (v == Math.rint(v)) Fmt.pct(v, 0) else Fmt.pct(v, 1)

// ---------------------------------------------------------------- Vorabpauschale

private data class VapDaten(val ergebnis: Vorabpauschale.Ergebnis, val jahr: Int, val basiszins: Double, val geschaetzt: Boolean, val basiszinsJahr: Int)

private suspend fun vapRechnen(state: AppState, account: Account, positionen: List<ValuedPosition>, freibetrag: Double): VapDaten? {
    val jahr = Uhr.heute().year
    val werte = Steuerwerte.fuer(jahr)
    val basiszins = werte.basiszins ?: return null
    val etfs = positionen.filter { !it.position.isDerivative && it.qty > 0.0 && it.price > 0.0 && (it.position.artOderNull ?: Symbols.typeOf(it.position.symbol)) == AssetType.ETF }
    if (etfs.isEmpty()) return null
    val beginn = Vorabpauschale.jahrBeginn(jahr)
    val fonds = coroutineScope {
        etfs.map { vp ->
            async {
                val kerzen = runCatching { state.candles(vp.position.symbol, Range.Y1) }.getOrDefault(emptyList())
                val verh = Vorabpauschale.verhaeltnisAnfang(kerzen, beginn) ?: return@async null
                val posten = Vorabpauschale.posten(vp.position.lots, vp.qty, vp.position.openedAt, jahr)
                if (posten.isEmpty()) return@async null
                Vorabpauschale.fonds(
                    vp.key, vp.position.name, posten, kursAnfang = vp.price * verh, kursJetzt = vp.price,
                    ausschuettung = Vorabpauschale.ausschuettungJeStueck(account.transactions, vp.key, vp.qty, jahr),
                    basiszins = basiszins, teilfreistellung = Trading.teilfreistellung(vp.position.symbol, vp.position.name, AssetType.ETF),
                )
            }
        }.awaitAll().filterNotNull()
    }
    if (fonds.isEmpty()) return null
    val erg = Vorabpauschale.gesamt(fonds.sortedByDescending { it.vorab }, Tax.RATE, account.tax.lossPotGeneral, freibetrag, account.cash)
    val bzJahr = Steuerwerte.feldJahr(jahr) { it.basiszins } ?: jahr
    return VapDaten(erg, jahr, basiszins, Steuerwerte.geschaetzt(jahr) { it.basiszins }, bzJahr)
}

@Composable
internal fun VorabpauschaleKarte(state: AppState, account: Account, positionen: List<ValuedPosition>, freibetrag: Double, eu: (Double) -> String) {
    val schluessel = positionen.joinToString("|") { "${it.key}:${it.qty}:${it.position.lots.size}" } + "#" + account.tax.lossPotGeneral + "#" + freibetrag + "#" + account.transactions.size
    val daten by produceState<VapDaten?>(null, schluessel) {
        value = withContext(Dispatchers.Default) { runCatching { vapRechnen(state, account, positionen, freibetrag) }.getOrNull() }
    }
    val d = daten ?: return
    val e = d.ergebnis
    val folgejahr = (d.jahr + 1).toString()
    SectionHeaderMitInfo(Steuer0912Texte.t("vap.titel", d.jahr.toString()), Steuer0912Texte.t("vap.infoTitel"), Steuer0912Texte.t("vap.info"))
    // Key statement first: the tax in January and whether the settlement account covers it
    KeyValueRow(Steuer0912Texte.t("vap.steuer", folgejahr), eu(e.steuer), titel = true)
    KeyValueRow(
        Steuer0912Texte.t("vap.konto"),
        if (e.reicht) Steuer0912Texte.t("vap.reicht", eu(e.kasse)) else Steuer0912Texte.t("vap.reichtNicht", eu(e.kasse), eu(e.steuer - e.kasse)),
    )
    // Per fund the Vorabpauschale before partial exemption
    e.fonds.forEach { f ->
        val hint = Steuer0912Texte.t("vap.hint.wert", eu(f.kursAnfang), Fmt.pct(f.teilfreistellung * 100.0, 0)) +
            (if (f.gedeckelt) Steuer0912Texte.t("vap.hint.deckel") else "") +
            (if (f.unterjaehrig) Steuer0912Texte.t("vap.hint.unterjaehrig") else "") +
            (if (f.ausschuettung > 0.0) Steuer0912Texte.t("vap.hint.aus", eu(f.ausschuettung * f.stueck)) else "")
        KeyValueRow(f.name, eu(f.vorab), hint = hint)
    }
    KeyValueRow(Steuer0912Texte.t("vap.summe"), eu(e.vorab))
    KeyValueRow(Steuer0912Texte.t("vap.pflicht"), eu(e.steuerpflichtig))
    if (e.verlusttopf > 0.0) KeyValueRow(Steuer0912Texte.t("vap.topf"), eu(e.verlusttopf))
    KeyValueRow(Steuer0912Texte.t("vap.freibetrag", folgejahr), eu(e.freibetrag))
    KeyValueRow(Steuer0912Texte.t("vap.nach"), eu(e.nachAbzug))
    KeyValueRow(Steuer0912Texte.t("vap.basiszins", d.jahr.toString()), Fmt.pct(d.basiszins, 2))
    if (d.geschaetzt) {
        Text(
            Steuer0912Texte.t("vap.basiszinsGeschaetzt", d.jahr.toString(), d.basiszinsJahr.toString()),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
}

// ---------------------------------------------------------------- Withholding tax

private class QstZeile(val name: String, val land: String, val rechnung: Quellensteuer.Rechnung)

private data class QstDaten(val zeilen: List<QstZeile>, val ohne: List<String>)

private suspend fun qstRechnen(state: AppState, positionen: List<ValuedPosition>, mitFormular: Boolean): QstDaten? {
    val aktien = positionen.filter { !it.position.isDerivative && it.qty > 0.0 && (it.position.artOderNull ?: Symbols.typeOf(it.position.symbol)) == AssetType.STOCK }
        .mapNotNull { vp ->
            val staat = Quellensteuer.staat(Catalog.landVon(vp.position.symbol), state.isinFor(vp.position.symbol))
            if (staat.isEmpty() || staat == "DE") null else vp to staat
        }
    if (aktien.isEmpty()) return null
    val jetzt = System.currentTimeMillis()
    val quellen = coroutineScope {
        aktien.map { (vp, _) -> async { dividendenQuelle(state, vp.key, vp.position.name, vp.position.symbol, vp.qty) } }.awaitAll()
    }
    val brutto = PortfolioTools.expectedDividends(quellen, jetzt).groupBy { it.key }.mapValues { (_, v) -> v.sumOf { it.amount } }
    val zeilen = ArrayList<QstZeile>()
    val ohne = ArrayList<String>()
    for ((vp, staat) in aktien) {
        val r = Quellensteuer.rechnen(staat, brutto[vp.key] ?: 0.0, mitFormular = mitFormular)
        if (r.land == null) ohne += vp.position.name else zeilen += QstZeile(vp.position.name, staat, r)
    }
    if (zeilen.isEmpty()) return null
    return QstDaten(zeilen.sortedWith(compareByDescending<QstZeile> { it.rechnung.rueckforderbar }.thenBy { it.name }), ohne)
}

@Composable
internal fun QuellensteuerKarte(state: AppState, positionen: List<ValuedPosition>, eu: (Double) -> String) {
    val schluessel = positionen.joinToString("|") { "${it.key}:${it.qty}" }
    val einst by state.settingsFlow.collectAsStateWithLifecycle()
    val w8ben = einst.w8ben
    val scope = rememberCoroutineScope()
    val daten by produceState<QstDaten?>(null, schluessel, w8ben) {
        value = withContext(Dispatchers.Default) { runCatching { qstRechnen(state, positionen, w8ben) }.getOrNull() }
    }
    val d = daten ?: return
    val deutsch = I18n.lang == Lang.DE
    var detail by remember { mutableStateOf<QstZeile?>(null) }
    SectionHeaderMitInfo(Steuer0912Texte.t("qst.titel"), Steuer0912Texte.t("qst.infoTitel"), Steuer0912Texte.t("qst.info"))
    // USA: with W-8BEN the broker withholds only the treaty rate, then there is nothing to reclaim
    if (d.zeilen.any { it.rechnung.land?.w8ben == true }) {
        ToggleRow(Steuer0912Texte.t("qst.w8ben"), w8ben, hint = Steuer0912Texte.t("qst.w8ben.hint")) { an -> scope.launch { state.settings.update { it.copy(w8ben = an) } } }
    }
    // Key statement first: what can be reclaimed in the source state
    KeyValueRow(Steuer0912Texte.t("qst.summe.zurueck"), eu(d.zeilen.sumOf { it.rechnung.rueckforderbar }), titel = true)
    KeyValueRow(Steuer0912Texte.t("qst.summe.dividenden"), eu(d.zeilen.sumOf { it.rechnung.brutto }))
    KeyValueRow(Steuer0912Texte.t("qst.summe.einbehalten"), eu(d.zeilen.sumOf { it.rechnung.einbehalten }))
    KeyValueRow(Steuer0912Texte.t("qst.summe.angerechnet"), eu(d.zeilen.sumOf { it.rechnung.angerechnet }))
    d.zeilen.forEach { z ->
        val l = z.rechnung.land ?: return@forEach
        KeyValueRow(
            z.name, eu(z.rechnung.rueckforderbar),
            hint = Steuer0912Texte.t("qst.zeile.hint", l.name(deutsch), pctKurz(l.einbehalt(w8ben)), pctKurz(l.anrechenbar)),
            onClick = { detail = z },
        )
    }
    if (d.ohne.isNotEmpty()) {
        Text(
            Steuer0912Texte.t("qst.ohne", d.ohne.joinToString(", ")),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
    detail?.let { z ->
        val l = z.rechnung.land
        if (l != null) {
            val text = Steuer0912Texte.t(
                "qst.detail", l.name(deutsch), pctKurz(l.gesetzlich), l.gesetzlichRoh + " %", pctKurz(l.dba), pctKurz(l.anrechenbar),
                l.anrechenbarRoh + " %", Fmt.num(l.rueckforderbar(w8ben), if (l.rueckforderbar(w8ben) == Math.rint(l.rueckforderbar(w8ben))) 0 else 1), l.seite.toString(),
            ) + (if (l.w8ben) Steuer0912Texte.t(if (w8ben) "qst.detail.w8ben.an" else "qst.detail.w8ben.aus", l.w8benQuelle) else "") + (l.hinweis(deutsch).takeIf { it.isNotBlank() }?.let { Steuer0912Texte.t("qst.detail.hinweis", it, l.hinweisQuelle) } ?: "") +
                (if (l.teilweise) Steuer0912Texte.t("qst.detail.teilweise") else "")
            MarktInfoBlatt(z.name, text) { detail = null }
        } else detail = null
    }
}
