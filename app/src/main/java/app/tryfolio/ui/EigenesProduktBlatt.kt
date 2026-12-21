package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll as grundScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.engine.EigenesHebelprodukt
import app.tryfolio.engine.EigenesHebelprodukt.Art
import app.tryfolio.engine.Pricing
import app.tryfolio.i18n.EigenesHebel0912Texte
import app.tryfolio.i18n.S
import app.tryfolio.ui.umbruch.Text

// Real leveraged product of an issuer by ISIN, with the master data from the key information document. The price is calculated from the page's
// underlying and is marked as such. The sheet lies on the underlying's derivatives page; onDerivat receives the identifier.
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CustomProductSheet(
    state: AppState, symbol: String, name: String, vol: Double, long: Boolean,
    onDismiss: () -> Unit, onDerivat: (String) -> Unit,
) {
    fun t(k: String, vararg w: String) = EigenesHebel0912Texte.t(k, *w)
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val q = quotes[symbol]
    val ccy = q?.nativeCurrency?.ifBlank { null } ?: "EUR"
    var isin by rememberSaveable { mutableStateOf("") }
    var artName by rememberSaveable { mutableStateOf(if (long) Art.KO_CALL.name else Art.KO_PUT.name) }
    var emittent by rememberSaveable { mutableStateOf("") }
    var basispreis by rememberSaveable { mutableStateOf("") }
    var schwelle by rememberSaveable { mutableStateOf("") }
    var bezug by rememberSaveable { mutableStateOf("") }
    var faktor by rememberSaveable { mutableStateOf("") }
    var endlos by rememberSaveable { mutableStateOf(true) }
    var verfall by rememberSaveable { mutableStateOf("") }
    var kaufkurs by rememberSaveable { mutableStateOf("") }
    val art = Art.valueOf(artName)
    // Warrants need an expiry, factor certificates have none
    val mitDatum = EigenesHebelprodukt.isWarrantKind(art) || (EigenesHebelprodukt.hasExpiry(art) && !endlos)

    val tag = if (mitDatum) EigenesHebelprodukt.parseExpiryDay(verfall) else 0L
    val ergebnis = run {
        val zahl = { s: String -> EigenesHebelprodukt.parseNumberInput(s) }
        val e = EigenesHebelprodukt.Eingabe(
            isin = isin, art = art, emittent = emittent, symbol = symbol, name = name, waehrung = ccy,
            basispreis = zahl(basispreis) ?: 0.0, schwelle = zahl(schwelle) ?: 0.0, bezug = zahl(bezug) ?: 0.0,
            faktor = zahl(faktor) ?: 0.0, verfallTag = tag ?: 0L, kaufkurs = zahl(kaufkurs) ?: 0.0,
        )
        val spotNative = q?.nativePrice ?: 0.0
        val spot = q?.price ?: 0.0
        EigenesHebelprodukt.buildFrom(e, spotNative, spot, vol)
    }
    val d = ergebnis.produkt
    val fx = q?.fx ?: 1.0
    val kurs = d?.let { Pricing.price(it, q?.price ?: 0.0, System.currentTimeMillis(), fx, state.riskFree) } ?: 0.0
    val abstand = EigenesHebelprodukt.deviationPercent(kurs, EigenesHebelprodukt.parseNumberInput(kaufkurs) ?: 0.0)
    val eingabeDa = isin.isNotBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        // Main button as a fixed footer (like TradeSheet): stays visible even if the fields do not fit entirely on the sheet; scroll area
        // and footer are within the margin of the navigation bar, the scroll area uses the Compose version under a different name
        Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).grundScroll(rememberScrollState())) {
            Text(t("titel"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
            Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))

            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Art.entries.forEach { a -> Chip(t("art." + a.name), a == art) { artName = a.name } }
            }

            Feld(isin, { isin = it.filter { c -> c.isLetterOrDigit() }.uppercase().take(12) }, t("isin"), KeyboardType.Ascii)
            Feld(emittent, { emittent = it.take(40) }, t("emittent"), KeyboardType.Text)
            if (art.kind.isFactor) {
                Feld(faktor, { faktor = filterDigits(it) }, t("faktor"), KeyboardType.Decimal)
            } else {
                Feld(basispreis, { basispreis = filterDigits(it) }, t("basispreis", Derivatives_ccy(ccy)), KeyboardType.Decimal)
                if (art.kind.isKnockout) Feld(schwelle, { schwelle = filterDigits(it) }, t("schwelle", Derivatives_ccy(ccy)), KeyboardType.Decimal, t("schwelle.hint"))
                Feld(bezug, { bezug = filterDigits(it) }, t("bezug"), KeyboardType.Decimal, t("bezug.hint"))
            }
            if (EigenesHebelprodukt.hasExpiry(art) && !EigenesHebelprodukt.isWarrantKind(art)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(t("endlos"), endlos) { endlos = true }
                    Chip(t("verfall").substringBefore(" ("), !endlos) { endlos = false }
                }
            }
            if (mitDatum) Feld(verfall, { verfall = it.filter { c -> c.isDigit() || c == '.' || c == '-' }.take(10) }, t("verfall"), KeyboardType.Decimal)
            Feld(kaufkurs, { kaufkurs = filterDigits(it) }, t("kaufkurs"), KeyboardType.Decimal)

            Spacer(Modifier.height(16.dp))
            if (d != null) {
                KeyValueRow(t("kurs"), Fmt.price(kurs), hint = t("berechnet"))
                if (abstand != null) KeyValueRow(t("abweichung"), Fmt.signedPct(abstand))
                if (ergebnis.ausgeknockt) Text(t("ko.schon"), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.down, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            } else if (eingabeDa && ergebnis.fehler != null) {
                Text(t("f." + ergebnis.fehler.name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            FloatingPill(label = t("weiter"), filled = true, enabled = d != null, modifier = Modifier.weight(1f)) {
                if (d != null) { state.registerDerivatives(listOf(d)); onDerivat(d.id) }
            }
        }
        }
    }
}

private fun Derivatives_ccy(ccy: String): String = app.tryfolio.engine.Derivatives.currencySymbol(ccy)

private fun filterDigits(s: String): String = s.filter { it.isDigit() || it == ',' || it == '.' }.take(14)

@Composable
private fun Feld(wert: String, onChange: (String) -> Unit, label: String, tastatur: KeyboardType, hint: String = "") {
    OutlinedTextField(
        value = wert, onValueChange = onChange, singleLine = true, label = { Text(label) },
        supportingText = if (hint.isBlank()) null else ({ Text(hint) }),
        shape = RoundedCornerShape(Radius.field), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp),
        keyboardOptions = KeyboardOptions(keyboardType = tastatur),
    )
}
