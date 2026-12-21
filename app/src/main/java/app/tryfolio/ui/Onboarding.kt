package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.MarketHours
import app.tryfolio.engine.Regionen
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Korrektur081Texte
import app.tryfolio.i18n.S

// Result of the setup; the starting balance in euros, as the app books it.
data class Einrichtung(
    val name: String,
    val kapitalEuro: Double,
    val land: String,
    val waehrung: String,
    val handelszeiten: String,
    val handelVon: Int,
    val handelBis: Int,
)

// Amount rounded to one digit so that starting balances look even in every currency (58.000 -> 60.000).
internal fun smoothed(v: Double): Double {
    if (v <= 0) return v
    val stelle = Math.pow(10.0, Math.floor(Math.log10(v)))
    return Math.round(v / stelle) * stelle
}

// First start: language, name, country (suggestion by time zone), currency, trading hours and starting balance.
// kurse: exchange rates per euro for the starting balance in the selected currency; without a rate in euros.
@Composable
fun Onboarding(
    kurse: Map<String, Double> = emptyMap(),
    onLanguage: (Lang) -> Unit = {},
    onLogos: (Boolean) -> Unit = {},
    onLogoRund: (Boolean) -> Unit = {},
    onHintergrund: (Boolean) -> Unit = {},
    onTrennlinien: (Boolean) -> Unit = {},
    beispielWerte: List<Pair<String, String>> = emptyList(),
    onDone: (Einrichtung) -> Unit,
) {
    var step by rememberSaveable { mutableStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }
    var capital by rememberSaveable { mutableStateOf(50_000.0) }
    var land by rememberSaveable { mutableStateOf(Regionen.suggestionFor()) }
    var waehrung by rememberSaveable { mutableStateOf(Regionen.countryOf(land).waehrung) }
    var zeiten by rememberSaveable { mutableStateOf(MarketHours.LAND) }
    var von by rememberSaveable { mutableStateOf(8 * 60) }
    var bis by rememberSaveable { mutableStateOf(22 * 60) }
    var logosFarbig by rememberSaveable { mutableStateOf(LogoAnzeige.farbig) }
    var logoRund by rememberSaveable { mutableStateOf(LogoAnzeige.rund) }
    var trennlinien by rememberSaveable { mutableStateOf(LogoAnzeige.trennlinien) }
    var hintergrundEntfernen by rememberSaveable { mutableStateOf(LogoAnzeige.hintergrundEntfernen) }
    val schritte = 4

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp)
                .padding(top = 60.dp, bottom = 112.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(S.stepOf(step + 1, schritte), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Lang.entries.forEach { l ->
                        val active = I18n.lang == l
                        Text(
                            l.code.uppercase(), style = MaterialTheme.typography.labelMedium,
                            color = if (active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clip(RoundedCornerShape(Radius.chip))
                                .background(if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { I18n.lang = l; onLanguage(l) }.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            when (step) {
                0 -> {
                    Text(S.welcome, style = MaterialTheme.typography.headlineLarge)
                    Text(S.welcomeText, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp, bottom = 28.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(40) },
                        label = { Text(S.firstName) },
                        singleLine = true,
                        shape = RoundedCornerShape(Radius.field),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedBorderColor = LocalSignal.current.rand,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                1 -> {
                    Text(S.regLandTitel, style = MaterialTheme.typography.headlineLarge)
                    Text(S.regLandText, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp, bottom = 12.dp))
                    CountryPicker(land) { neu -> land = neu; waehrung = Regionen.countryOf(neu).waehrung }
                }
                2 -> {
                    Text(S.startCapital, style = MaterialTheme.typography.headlineLarge)
                    Text(S.startCapitalText, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp, bottom = 28.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Amounts in the selected currency, rounded evenly; the euro equivalent is booked
                        val kurs = if (waehrung == "EUR") 1.0 else kurse[waehrung]?.takeIf { it > 0 }
                        listOf(1_000.0, 10_000.0, 50_000.0, 100_000.0).forEach { v ->
                            val active = capital == v
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card))
                                    .background(if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainer)
                                    .clickable { capital = v }.padding(horizontal = 20.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(if (kurs == null) Fmt.parseEuroAmount(v, 0) else Fmt.moneyIn(smoothed(v * kurs), Derivatives.currencySymbol(waehrung), 0), style = MaterialTheme.typography.titleMedium,
                                    color = if (active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                if (active) CheckMark(size = 18.dp, color = MaterialTheme.colorScheme.surface)
                            }
                        }
                    }
                }
                3 -> {
                    AppearanceChoice(
                        beispielWerte = beispielWerte,
                        farbig = logosFarbig, rund = logoRund, linien = trennlinien, entfernen = hintergrundEntfernen,
                        onFarbig = { logosFarbig = it; onLogos(it) },
                        onRund = { logoRund = it; onLogoRund(it) },
                        onLinien = { trennlinien = it; onTrennlinien(it) },
                        onEntfernen = { hintergrundEntfernen = it; onHintergrund(it) },
                    )
                }
            }
        }
        // Back and Next are at the same place at the bottom edge in every step. If Next is gray, the reason is shown above it.
        ContinueButton(
            Modifier.align(Alignment.BottomCenter).imePadding(),
            onBack = if (step > 0) ({ step -= 1 }) else null,
            weiter = if (step == schritte - 1) S.letsGo else S.next,
            aktiv = step != 0 || name.isNotBlank(),
            grund = if (step == 0 && name.isBlank()) Korrektur081Texte.t("ob.name") else null,
        ) {
            if (step < schritte - 1) step += 1
            else {
                val kurs = if (waehrung == "EUR") 1.0 else kurse[waehrung]?.takeIf { it > 0 }
                val euro = if (kurs == null) capital else smoothed(capital * kurs) / kurs
                onDone(Einrichtung(name.trim(), euro, land, waehrung, zeiten, von, bis))
            }
        }
    }
}

// Choice of logo color, logo shape and dividers, two cards each with a small preview; the selection applies immediately.
@Composable
internal fun AppearanceChoice(
    beispielWerte: List<Pair<String, String>>,
    farbig: Boolean, rund: Boolean, linien: Boolean, entfernen: Boolean,
    onFarbig: (Boolean) -> Unit, onRund: (Boolean) -> Unit, onLinien: (Boolean) -> Unit, onEntfernen: (Boolean) -> Unit,
) {
    val beispiele = toAppearanceExamples(beispielWerte)
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ChoiceGroup(S.logos, listOf(S.logosFarbig, S.logosSchwarzWeiss), if (farbig) 0 else 1, { onFarbig(it == 0) }) { i ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                beispiele.forEach { b -> AppearanceLogo(b, size = 28, farbig = i == 0, rund = rund, ohneHintergrund = entfernen) }
            }
        }
        ChoiceGroup(S.logoForm, listOf(S.logoRund, S.logoEckig), if (rund) 0 else 1, { onRund(it == 0) }) { i ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                beispiele.take(2).forEach { b -> AppearanceLogo(b, size = 36, farbig = farbig, rund = i == 0, ohneHintergrund = entfernen) }
            }
        }
        ChoiceGroup(S.logoHintergrund, listOf(S.hintergrundBehalten, S.hintergrundEntfernen), if (entfernen) 1 else 0, { onEntfernen(it == 1) }) { i ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                beispiele.take(2).forEach { b -> AppearanceLogo(b, size = 36, farbig = farbig, rund = rund, ohneHintergrund = i == 1) }
            }
        }
        ChoiceGroup(S.trennlinien, listOf(S.trennAn, S.trennAus), if (linien) 0 else 1, { onLinien(it == 0) }) { i ->
            Column(Modifier.fillMaxWidth()) {
                beispiele.take(2).forEachIndexed { k, b ->
                    if (k > 0) androidx.compose.material3.HorizontalDivider(
                        thickness = 1.5.dp,
                        color = if (i == 0) MaterialTheme.colorScheme.outline.copy(alpha = 0.5f) else androidx.compose.ui.graphics.Color.Transparent,
                    )
                    // Two lines fit fully into the 44 dp high preview
                    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppearanceLogo(b, size = 16, farbig = farbig, rund = rund, ohneHintergrund = entfernen)
                        Text(b.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

// Title and two choice cards side by side; the selected card has a frame in the text color.
// More than two options are placed in rows of two cards each.
@Composable
internal fun ChoiceGroup(titel: String, optionen: List<String>, gewaehlt: Int, onWahl: (Int) -> Unit, vorschau: @Composable (Int) -> Unit) {
    Column {
        Text(titel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            optionen.withIndex().chunked(2).forEach { reihe ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    reihe.forEach { (i, label) ->
                        val aktiv = i == gewaehlt
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(Radius.card))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .border(2.dp, if (aktiv) MaterialTheme.colorScheme.onSurface else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(Radius.card))
                                .clickable { onWahl(i) }.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) { vorschau(i) }
                            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

// Back and Next at the bottom edge of the setup.
@Composable
private fun ContinueButton(modifier: Modifier, onBack: (() -> Unit)?, weiter: String, aktiv: Boolean, grund: String?, onNext: () -> Unit) {
    Column(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding()
            .padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 28.dp),
    ) {
        if (!aktiv && grund != null) Text(grund, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onBack != null) FloatingPill(label = S.back, filled = false, modifier = Modifier.weight(1f), onClick = onBack)
            FloatingPill(label = weiter, enabled = aktiv, modifier = Modifier.weight(1f), onClick = onNext)
        }
    }
}

// Setup with the app's exchange rates; at the end AppState.einrichten books starting balance and settings.
@Composable
fun SetupPage(state: AppState, onLanguage: (Lang) -> Unit) {
    val kurse by state.market.fxKurse.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { state.market.dollarRate() } }
    val konto by state.account.collectAsStateWithLifecycle()
    val beispielWerte = remember(konto.positions, konto.watchlist) { appearanceExamples(konto) }
    Onboarding(
        kurse, onLanguage, beispielWerte = beispielWerte,
        onLogos = { state.setLogosColored(it) }, onLogoRund = { state.setLogoRound(it) }, onHintergrund = { state.setRemoveLogoBackground(it) }, onTrennlinien = { state.setDividers(it) },
    ) { state.setUp(it) }
}
