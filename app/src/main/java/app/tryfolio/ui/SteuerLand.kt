package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.data.TaxState
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.Regionen
import app.tryfolio.engine.Steuerland
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.SteuerTexte
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

// Tax of the country of residence (0.80): values of the country, own rate and sources on the tax page, short version for the profile.
// Germany keeps its tax page with tax allowance (Freistellungsauftrag) and loss pots (TaxScreen).

private fun inGerman() = I18n.lang == Lang.DE
private fun t(key: String, vararg w: String) = SteuerTexte.text(inGerman(), key, *w)

// Rate with as many decimal places as needed, at most three: 27.5 %, 20 %, 20.315 %
internal fun taxRateText(prozent: Double): String {
    for (d in 0..2) {
        val f = 10.0.pow(d)
        if (abs(prozent * f - round(prozent * f)) < 1e-6) return Fmt.pct(prozent, d)
    }
    return Fmt.pct(prozent, 3)
}

// Rule of the country from the settings (country, own rate); without a country Germany.
internal fun countryTaxRule(land: String, eigenerSatz: Double): Steuerland.Regel =
    Steuerland.ruleOf(land.ifBlank { Regionen.DE.code }, eigenerSatz.takeIf { it >= 0.0 })

private fun rateOrTaxFreeText(prozent: Double) = if (prozent <= 0.0) t("frei") else taxRateText(prozent)

// One line for the profile: key statement of the country's tax, e.g. „KESt 27,5 %“ or „Kursgewinne 0 %, Dividenden 30 %“.
internal fun taxRuleSummary(r: Steuerland.Regel): String {
    val k = r.kursSatz * 100.0
    val e = r.ertragSatz * 100.0
    return if (abs(k - e) < 1e-9) t("profil.gleich", r.begriff.ifBlank { t("begriff") }, taxRateText(k)) else t("profil.getrennt", taxRateText(k), taxRateText(e))
}

// Note of the sell tool and the dividend preview: Germany with tax allowance (Freistellungsauftrag), otherwise the country's tax
internal fun saleTaxNote(): String =
    if (Steuerland.activeOnes().istDe) app.tryfolio.i18n.S.toolSellNote else t("verkauf.note")

internal fun dividendTaxNote(): String {
    val s = app.tryfolio.i18n.S.ptDivNote
    return if (Steuerland.activeOnes().istDe) s else s.substringBeforeLast(". ") + ". " + t("div.land")
}

private fun sourceDomainName(url: String): String = url.substringAfter("://").removePrefix("www.").substringBefore("/")

private fun historyDateText(iso: String): String {
    val teile = iso.split("-")
    return if (teile.size == 3 && inGerman()) "${teile[2]}.${teile[1]}.${teile[0]}" else iso
}

// Sources of the country for the appendix at the end of the page; two links of the same site are numbered.
internal fun taxSources(r: Steuerland.Regel): List<QuelleLink> {
    val namen = r.e.quelle.map(::sourceDomainName)
    return r.e.quelle.mapIndexed { i, u ->
        val n = namen[i]
        QuelleLink(if (namen.count { it == n } > 1) "$n ${namen.take(i + 1).count { it == n }}" else n, u)
    }
}

// Section „Steuer in {Land}“: rates, allowance, holding period, losses, withholding tax, deduction, own rate and the explanation
// behind the info icon.
@Composable
internal fun CountryTaxSection(r: Steuerland.Regel, wertpapiere: Double, onEigenerSatz: () -> Unit) {
    val e = r.e
    val land = Regionen.countryOf(r.code).name(inGerman())
    SectionHeader(t("titel", land))
    KeyValueRow(t("kurs"), rateOrTaxFreeText(r.kursSatz * 100.0))
    KeyValueRow(t("ertrag"), rateOrTaxFreeText(r.ertragSatz * 100.0))
    if (e.frist != null) {
        val kurz = r.kursKurz
        val wert = when {
            kurz != null && e.nachFrist >= 100.0 -> t("halt.kurz", e.frist.toString(), taxRateText(kurz * e.kursAnteil / 100.0))
            e.nachFrist <= 0.0 -> t("halt.nach", e.frist.toString())
            e.nachFrist < 100.0 -> t("halt.teil", e.frist.toString(), taxRateText(e.nachFrist))
            else -> "–"
        }
        KeyValueRow(t("halt"), wert)
    }
    if (e.kryptoFrist != null || e.kryptoSatz != null) {
        val wert = if (e.kryptoFrist != null) t("halt.nach", e.kryptoFrist.toString()) else taxRateText(e.kryptoSatz!! * e.kursAnteil / 100.0)
        KeyValueRow(t("krypto"), wert)
    }
    val symbol = Derivatives.currencySymbol(e.fbW)
    AssetClassTaxRows(e, Derivatives.currencySymbol(Steuerland.allowanceCurrency(r)))
    if (e.fbKurs > 0.0) KeyValueRow(t("fb.kurs"), Fmt.moneyIn(e.fbKurs, symbol, 0))
    if (e.fbErtrag > 0.0) KeyValueRow(t("fb.ertrag"), Fmt.moneyIn(e.fbErtrag, symbol, 0))
    if (e.fbKurs <= 0.0 && e.fbErtrag <= 0.0) KeyValueRow(t("freibetrag"), t("fb.keiner"))
    KeyValueRow(t("verluste"), t(if (e.vortrag) "verl.vortrag" else "verl.jahr"), hint = t(if (e.verlustErtrag) "verl.alles" else "verl.gewinne"))
    KeyValueRow(t("qst"), t(if (e.qst) "qst.ja" else "qst.nein"))
    e.vorab?.let { KeyValueRow(t("vorab"), t("vorab.wert", taxRateText(it))) }
    KeyValueRow(t("abzug"), t(if (e.broker) "abzug.broker" else "abzug.selbst"))
    if (e.pauschal != null) KeyValueRow(t("pauschal"), Fmt.fixedEuro(Steuerland.flatWealthTax(r, wertpapiere), 0))
    if (r.eigenerSatzMoeglich) {
        NavRow(t("eigen"), if (r.eigen != null) taxRateText(r.eigen) else t("eigen.standard"), onEigenerSatz)
    }
    val info = buildList {
        add(r.noteFor(inGerman()))
        when {
            r.generisch -> add(t("info.generisch", land, taxRateText(e.kurs)))
            e.belegt != "voll" -> add(t("info.teil"))
        }
        if (!e.broker) add(t("info.broker"))
        // Foreign currencies: without the country's own information the standard model applies (0.80)
        if (e.devArt == null && e.devSatz == null) add(app.tryfolio.i18n.DevisenTexte.t("dev.standard"))
        if (e.stand.isNotBlank()) add(t("stand", historyDateText(e.stand)))
        add(t("info.depot"))
    }.filter { it.isNotBlank() }.joinToString("\n\n")
    InfoRow(null, t("titel", land), info)
}

// Foreign currencies and government bonds, where the country has its own rules (0.80)
@Composable
private fun AssetClassTaxRows(e: Steuerland.Eintrag, symbol: String) {
    fun c(key: String, vararg w: String) = app.tryfolio.i18n.DevisenTexte.t(key, *w)
    fun kindFor(a: String?, satz: Double?): String = when {
        satz != null -> if (satz <= 0.0) c("st.frei") else taxRateText(satz)
        a == "FREI" -> c("st.frei")
        a == "ERTRAG" -> c("st.ertrag")
        a == "TERMIN" -> c("st.termin")
        else -> c("st.kurs")
    }
    if (e.devArt != null || e.devSatz != null) {
        val wert = listOfNotNull(kindFor(e.devArt, e.devSatz), e.devFrist?.takeIf { e.devArt != "FREI" }?.let { c("st.fristfrei", it.toString()) })
            .joinToString(", ")
        val hint = listOfNotNull(
            e.devFreigrenze.takeIf { it > 0.0 }?.let { c("st.grenze", Fmt.moneyIn(it, symbol, 0)) },
            e.devAusnahme.takeIf { it > 0.0 }?.let { c("st.ausnahme", Fmt.moneyIn(it, symbol, 0)) },
        ).joinToString(", ").ifBlank { null }
        KeyValueRow(c("st.dev"), wert, hint = hint)
    }
    val anders = e.anleiheKupon != "ERTRAG" || e.anleiheKurs != "KURS" || e.anleiheKursSatz != null || e.anleiheKuponSatz != null || !e.anleiheStueckzinsenAbzug ||
        e.anleiheKuponFrei.isNotEmpty() || e.anleiheKursFrei.isNotEmpty()
    if (anders) {
        val kupon = c("st.kupon", kindFor(if (e.anleiheKupon == "ERTRAG" && e.anleiheKuponSatz == null) "ERTRAG" else e.anleiheKupon, e.anleiheKuponSatz)).let { s ->
            if (e.anleiheKupon != "FREI" && e.anleiheKuponFrei.isNotEmpty()) s + " (" + c("st.nur", c("st.frei"), e.anleiheKuponFrei.joinToString()) + ")" else s
        }
        val kurs = c("st.kursgewinn", kindFor(e.anleiheKurs, e.anleiheKursSatz)).let { s ->
            if (e.anleiheKurs != "FREI" && e.anleiheKursFrei.isNotEmpty()) s + " (" + c("st.nur", c("st.frei"), e.anleiheKursFrei.joinToString()) + ")" else s
        }
        KeyValueRow(c("st.anl"), kupon + "\n" + kurs, hint = if (!e.anleiheStueckzinsenAbzug) c("st.stueck") else null)
    }
}

// Tax status of the year for countries other than Germany.
@Composable
internal fun CountryTaxStatus(
    r: Steuerland.Regel, tax: TaxState, einbehalten: Double, verdeckt: Boolean = false,
    kursgewinne: Double = tax.gainsStocks, ertraege: Double = tax.gainsGeneral,
    topf: Double = tax.lossPotStocks + tax.lossPotGeneral,
) {
    val eu: (Double) -> String = { if (verdeckt) "•••• " + Fmt.symbol else Fmt.parseEuroAmount(it) }
    KeyValueRow(app.tryfolio.i18n.S.taxWithheld, eu(einbehalten))
    KeyValueRow(t("jahr.gewinne"), eu(kursgewinne))
    KeyValueRow(t("jahr.ertrag"), eu(ertraege))
    if (topf > 0.005) KeyValueRow(t(if (r.e.vortrag) "jahr.vortrag" else "jahr.verlust"), eu(topf))
    // The allowance belongs to the country and is in its currency; the used part is converted back at the same rate
    val frei = Steuerland.taxAllowanceFor(r, Steuerland.Art.KURS) + Steuerland.taxAllowanceFor(r, Steuerland.Art.ERTRAG)
    if (frei > 0.0) {
        val w = r.e.fbW
        val je = Steuerland.fx(w)
        if (w == "EUR" || !(je.isFinite() && je > 0.0)) {
            KeyValueRow(t("jahr.freibetrag"), t("von", Fmt.fixedEuro(tax.allowanceUsed), Fmt.fixedEuro(frei)))
        } else {
            val symbol = Derivatives.currencySymbol(w)
            KeyValueRow(t("jahr.freibetrag"), t("von", Fmt.moneyIn(tax.allowanceUsed * je, symbol), Fmt.moneyIn(frei * je, symbol)))
        }
    }
}

// Sheet for the own rate in percent; „Standard“ resets to the country's rate.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaxRateSheet(r: Steuerland.Regel, onDismiss: () -> Unit, onSave: (Double?) -> Unit) {
    // Default: the own rate, otherwise the country's applicable rate (894)
    var input by remember { mutableStateOf(app.tryfolio.engine.Runde8aLogik.inputDefault(r.eigen ?: (if (r.e.variabel == "ERTRAG") r.ertrag else r.kurs))) }
    val v = parseAmount(input)
    val betrifft = t(
        when (r.e.variabel) { "KURS" -> "eigen.kurs"; "ERTRAG" -> "eigen.ertrag"; else -> "eigen.beide" },
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(t("eigen"), style = MaterialTheme.typography.headlineSmall)
            Text(t("eigen.text", betrifft), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(20.dp))
            Text(
                "${displayAmount(input)} %", style = MaterialTheme.typography.displayLarge, maxLines = 1, softWrap = false,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
            Text(
                app.tryfolio.i18n.Runde8aTexte.t("sz.grenze"), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                color = if (v > 100.0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { onSave(null) }.padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(t("eigen.standard"), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.height(14.dp))
            Keypad(allowDecimal = true, onDigit = { input = appendDigit(input, it) }, onBackspace = { input = input.dropLast(1) })
            Spacer(Modifier.height(16.dp))
            FloatingPill(label = app.tryfolio.i18n.S.save, enabled = input.isNotEmpty() && v in 0.0..100.0, modifier = Modifier.fillMaxWidth()) { onSave(v) }
        }
    }
}
