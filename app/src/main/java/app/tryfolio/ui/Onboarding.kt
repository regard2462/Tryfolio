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

// Ergebnis der Einrichtung; das Startguthaben in Euro, wie die App bucht.
data class Einrichtung(
    val name: String,
    val kapitalEuro: Double,
    val land: String,
    val waehrung: String,
    val handelszeiten: String,
    val handelVon: Int,
    val handelBis: Int,
)

// Betrag auf eine Ziffer gerundet, damit Startguthaben in jeder Waehrung glatt aussehen (58.000 -> 60.000).
internal fun glatt(v: Double): Double {
    if (v <= 0) return v
    val stelle = Math.pow(10.0, Math.floor(Math.log10(v)))
    return Math.round(v / stelle) * stelle
}

// Erster Start: Sprache, Name, Land (Vorschlag nach der Zeitzone), Waehrung, Handelszeiten und Startguthaben.
// kurse: Wechselkurse je Euro fuer das Startguthaben in der gewaehlten Waehrung; ohne Kurs in Euro.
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
    var land by rememberSaveable { mutableStateOf(Regionen.vorschlag()) }
    var waehrung by rememberSaveable { mutableStateOf(Regionen.land(land).waehrung) }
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
                    LandAuswahl(land) { neu -> land = neu; waehrung = Regionen.land(neu).waehrung }
                }
                2 -> {
                    Text(S.startCapital, style = MaterialTheme.typography.headlineLarge)
                    Text(S.startCapitalText, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp, bottom = 28.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Betraege in der gewaehlten Waehrung, glatt gerundet; gebucht wird der Gegenwert in Euro
                        val kurs = if (waehrung == "EUR") 1.0 else kurse[waehrung]?.takeIf { it > 0 }
                        listOf(1_000.0, 10_000.0, 50_000.0, 100_000.0).forEach { v ->
                            val active = capital == v
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card))
                                    .background(if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainer)
                                    .clickable { capital = v }.padding(horizontal = 20.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(if (kurs == null) Fmt.euro(v, 0) else Fmt.moneyIn(glatt(v * kurs), Derivatives.currencySymbol(waehrung), 0), style = MaterialTheme.typography.titleMedium,
                                    color = if (active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                if (active) CheckMark(size = 18.dp, color = MaterialTheme.colorScheme.surface)
                            }
                        }
                    }
                }
                3 -> {
                    DarstellungWahl(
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
        // Zurueck und Weiter stehen in jedem Schritt an derselben Stelle am unteren Rand. Ist Weiter grau, steht der Grund darueber.
        Weiter(
            Modifier.align(Alignment.BottomCenter).imePadding(),
            onBack = if (step > 0) ({ step -= 1 }) else null,
            weiter = if (step == schritte - 1) S.letsGo else S.next,
            aktiv = step != 0 || name.isNotBlank(),
            grund = if (step == 0 && name.isBlank()) Korrektur081Texte.t("ob.name") else null,
        ) {
            if (step < schritte - 1) step += 1
            else {
                val kurs = if (waehrung == "EUR") 1.0 else kurse[waehrung]?.takeIf { it > 0 }
                val euro = if (kurs == null) capital else glatt(capital * kurs) / kurs
                onDone(Einrichtung(name.trim(), euro, land, waehrung, zeiten, von, bis))
            }
        }
    }
}

// Wahl von Logofarbe, Logoform und Trennlinien, je zwei Karten mit kleiner Vorschau; die Auswahl gilt sofort.
@Composable
internal fun DarstellungWahl(
    beispielWerte: List<Pair<String, String>>,
    farbig: Boolean, rund: Boolean, linien: Boolean, entfernen: Boolean,
    onFarbig: (Boolean) -> Unit, onRund: (Boolean) -> Unit, onLinien: (Boolean) -> Unit, onEntfernen: (Boolean) -> Unit,
) {
    val beispiele = darstellungListe(beispielWerte)
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        WahlGruppe(S.logos, listOf(S.logosFarbig, S.logosSchwarzWeiss), if (farbig) 0 else 1, { onFarbig(it == 0) }) { i ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                beispiele.forEach { b -> DarstellungLogo(b, size = 28, farbig = i == 0, rund = rund, ohneHintergrund = entfernen) }
            }
        }
        WahlGruppe(S.logoForm, listOf(S.logoRund, S.logoEckig), if (rund) 0 else 1, { onRund(it == 0) }) { i ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                beispiele.take(2).forEach { b -> DarstellungLogo(b, size = 36, farbig = farbig, rund = i == 0, ohneHintergrund = entfernen) }
            }
        }
        WahlGruppe(S.logoHintergrund, listOf(S.hintergrundBehalten, S.hintergrundEntfernen), if (entfernen) 1 else 0, { onEntfernen(it == 1) }) { i ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                beispiele.take(2).forEach { b -> DarstellungLogo(b, size = 36, farbig = farbig, rund = rund, ohneHintergrund = i == 1) }
            }
        }
        WahlGruppe(S.trennlinien, listOf(S.trennAn, S.trennAus), if (linien) 0 else 1, { onLinien(it == 0) }) { i ->
            Column(Modifier.fillMaxWidth()) {
                beispiele.take(2).forEachIndexed { k, b ->
                    if (k > 0) androidx.compose.material3.HorizontalDivider(
                        thickness = 1.5.dp,
                        color = if (i == 0) MaterialTheme.colorScheme.outline.copy(alpha = 0.5f) else androidx.compose.ui.graphics.Color.Transparent,
                    )
                    // Zwei Zeilen passen ganz in die 44 dp hohe Vorschau
                    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DarstellungLogo(b, size = 16, farbig = farbig, rund = rund, ohneHintergrund = entfernen)
                        Text(b.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

// Titel und zwei Wahlkarten nebeneinander; die gewaehlte Karte hat einen Rahmen in Textfarbe.
// Mehr als zwei Optionen stehen in Reihen zu je zwei Karten.
@Composable
internal fun WahlGruppe(titel: String, optionen: List<String>, gewaehlt: Int, onWahl: (Int) -> Unit, vorschau: @Composable (Int) -> Unit) {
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

// Zurueck und Weiter am unteren Rand der Einrichtung.
@Composable
private fun Weiter(modifier: Modifier, onBack: (() -> Unit)?, weiter: String, aktiv: Boolean, grund: String?, onNext: () -> Unit) {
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

// Einrichtung mit den Wechselkursen der App; am Ende bucht AppState.einrichten Startguthaben und Einstellungen.
@Composable
fun EinrichtungSeite(state: AppState, onLanguage: (Lang) -> Unit) {
    val kurse by state.market.fxKurse.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { state.market.dollarKurs() } }
    val konto by state.account.collectAsStateWithLifecycle()
    val beispielWerte = remember(konto.positions, konto.watchlist) { darstellungBeispiele(konto) }
    Onboarding(
        kurse, onLanguage, beispielWerte = beispielWerte,
        onLogos = { state.setLogosFarbig(it) }, onLogoRund = { state.setLogoRund(it) }, onHintergrund = { state.setLogoHintergrundEntfernen(it) }, onTrennlinien = { state.setTrennlinien(it) },
    ) { state.einrichten(it) }
}
