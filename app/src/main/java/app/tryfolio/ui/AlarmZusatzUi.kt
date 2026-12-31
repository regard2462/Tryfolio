package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.PriceAlert
import app.tryfolio.engine.AlarmAktionen
import app.tryfolio.engine.AlarmEinstellung
import app.tryfolio.engine.AlarmHaken
import app.tryfolio.engine.Alarmarten
import app.tryfolio.engine.SigmaAlarm
import app.tryfolio.engine.Wertglocke
import app.tryfolio.i18n.AlarmRadar0812Texte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// Additions in the bell sheet of a security (unusual movement, hit estimate, cooldown, pauses, time-critical)
// and in the Mitteilungen page (radar, quiet time, reminders). No tiles of their own: rows in the existing sheets.

private fun t(key: String, vararg w: String) = AlarmRadar0812Texte.t(key, *w)
private fun numberFrom(wert: Double) = AlarmRadar0812Texte.numberFrom(I18n.lang == app.tryfolio.data.Lang.DE, String.format(java.util.Locale.ROOT, "%.1f", wert))
private fun clockText(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)
private fun sigmaLevelName(s: SigmaAlarm.Stufe) = t("stufe." + s.name.lowercase())

// Row „Ungewoehnliche Bewegung“ with switch; when on, the presets, the hit estimate and the repetition.
@Composable
internal fun SigmaBell(state: AppState, symbol: String, name: String, aktuell: PriceAlert?, schluesse: List<Double>?) {
    LabeledSwitchRow(
        if (aktuell == null) t("sigma.name") else t("sigma.zeile", Fmt.pct(aktuell.tagesProzent, 1), numberFrom(aktuell.sigma)),
        aktuell != null,
    ) { an -> state.setStockAlertKinds(symbol, name, listOf(Alarmarten.SIGMA), an) }
    if (aktuell == null) return
    val stufen = SigmaAlarm.Stufe.values().toList()
    BpsRow(stufen.indices.toList(), SigmaAlarm.Stufe.von(aktuell.tagesProzent, aktuell.sigma)?.ordinal ?: -1, labels = stufen.map { sigmaLevelName(it) }) {
        state.setSigmaLevel(symbol, name, stufen[it])
    }
    Hinweis(t("sigma.hinweis", Fmt.pct(aktuell.tagesProzent, 1), numberFrom(aktuell.sigma)))
    AlertHitRow(schluesse, aktuell.tagesProzent, aktuell.sigma)
    CooldownRow(state, symbol, Alarmarten.SIGMA, aktuell.abkuehlMin)
}

// Addition below the daily movement: hit estimate and repetition
@Composable
internal fun MoveAlertExtras(state: AppState, symbol: String, aktuell: PriceAlert, schluesse: List<Double>?) {
    AlertHitRow(schluesse, aktuell.tagesProzent, null)
    CooldownRow(state, symbol, Wertglocke.BEWEGUNG, aktuell.abkuehlMin)
}

@Composable
private fun Hinweis(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

// „In den letzten 250 Handelstagen haette das 7 mal ausgeloest“: back-calculation from the closing prices
@Composable
internal fun AlertHitRow(schluesse: List<Double>?, prozent: Double, sigma: Double?) {
    val treffer = remember(schluesse, prozent, sigma) { schluesse?.let { SigmaAlarm.matchFor(it, prozent, sigma) } }
    if (treffer == null || treffer.tage < 40) return
    Hinweis(
        when (treffer.anzahl) {
            0 -> t("treffer.null", "0", treffer.tage.toString())
            1 -> t("treffer.eins", "1", treffer.tage.toString())
            else -> t("treffer.n", treffer.anzahl.toString(), treffer.tage.toString())
        },
    )
}

@Composable
private fun CooldownRow(state: AppState, symbol: String, art: String, aktuell: Int) {
    Text(
        t("abkuehl.titel"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
    BpsRow(SigmaAlarm.ABKUEHL_STUFEN, aktuell, labels = SigmaAlarm.ABKUEHL_STUFEN.map { t("abkuehl.$it") }) { state.setCooldown(symbol, art, it) }
    if (aktuell > 0) Hinweis(t("abkuehl.hinweis"))
}

// Rows at the foot of the bell sheet: deferred or muted, paused types, „auch in der Ruhezeit melden“
@Composable
internal fun AlertQuietBlock(state: AppState, symbol: String, alarme: List<PriceAlert>) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val e = remember(settings.alarmEinst) { AlarmEinstellung.readFrom(settings.alarmEinst) }
    val bis = e.ruhend[symbol]
    if (bis != null && bis > System.currentTimeMillis()) {
        ActionRow(if (bis == AlarmEinstellung.STUMM) t("ruht.stumm") else t("ruht.zurueck", Fmt.time(bis)), t("ruht.an")) {
            scope.launch { state.unmuteAlert(symbol) }
        }
    }
    alarme.filter { it.pausiert }.map { Wertglocke.kindOf(it) }.distinct().forEach { art ->
        ActionRow(t("pause.zeile", if (art == Wertglocke.BEWEGUNG) S.bellMovement(null) else S.bellKind(art)), t("pause.an")) {
            state.pauseAlert(symbol, art, false)
        }
    }
    val zk = AlarmAktionen.isTimeCritical(alarme, symbol)
    LabeledSwitchRow(t("zk.titel"), zk) { state.setTimeCritical(symbol, it) }
    if (zk) Hinweis(t("zk.hinweis"))
}

// Row with text on the left and a button on the right (like the row of a price mark)
@Composable
private fun ActionRow(text: String, knopf: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        ) { Text(knopf, style = MaterialTheme.typography.labelSmall, softWrap = false) }
    }
}

private fun editPlan(state: AppState, scope: CoroutineScope, f: (AlarmEinstellung) -> AlarmEinstellung) {
    scope.launch { state.settings.update { it.copy(alarmEinst = f(AlarmEinstellung.readFrom(it.alarmEinst)).encodeText()) } }
}

// Under the type „Alarme“ of the Mitteilungen page: watchlist radar, quiet time, reminders
@Composable
internal fun AlertExtrasSection(state: AppState) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val e = remember(settings.alarmEinst) { AlarmEinstellung.readFrom(settings.alarmEinst) }
    var uhrOffen by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        ToggleRow(t("radar.titel"), e.radarAn) { v -> editPlan(state, scope) { it.copy(radarAn = v) } }
        if (e.radarAn) {
            Hinweis(t("radar.hinweis"))
            Text(
                t("radar.stufe"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            val stufen = SigmaAlarm.Stufe.values().toList()
            BpsRow(stufen.indices.toList(), e.radarStufe.ordinal, labels = stufen.map { sigmaLevelName(it) }) { i -> editPlan(state, scope) { it.copy(radarStufe = stufen[i]) } }
            Hinweis(t("stufe.zahlen", Fmt.pct(e.radarStufe.prozent, 0), numberFrom(e.radarStufe.sigma)))
            ToggleRow(t("radar.buendel"), e.radarBuendel, t("radar.buendel.hinweis")) { v -> editPlan(state, scope) { it.copy(radarBuendel = v) } }
        }
        ToggleRow(t("ruhe.titel"), e.ruheAn) { v -> editPlan(state, scope) { it.copy(ruheAn = v) } }
        if (e.ruheAn) {
            Hinweis(t("ruhe.hinweis"))
            TimeChoice(t("ruhe.von"), e.ruheVon, listOf(20, 21, 22, 23, 0).map { it * 60 }) { m -> editPlan(state, scope) { it.copy(ruheVon = m) } }
            TimeChoice(t("ruhe.bis"), e.ruheBis, listOf(5, 6, 7, 8, 9).map { it * 60 }) { m -> editPlan(state, scope) { it.copy(ruheBis = m) } }
            if (AlarmHaken.verfuegbar) NavRow(t("ruhe.kanal")) { AlarmHaken.kanalOeffnen() }
        }
        Text(
            t("erin.titel"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        KeyValueRow(t("erin.uhr"), clockText(e.erinnerungMin), onClick = { uhrOffen = !uhrOffen })
        if (uhrOffen) {
            val zeiten = (listOf(6, 7, 8, 9, 10, 12, 15, 18).map { it * 60 } + e.erinnerungMin).distinct().sorted()
            BpsRow(zeiten, e.erinnerungMin, labels = zeiten.map { clockText(it) }) { m -> editPlan(state, scope) { it.copy(erinnerungMin = m) } }
        }
        ToggleRow(t("erin.ipo"), e.ipoErinnerung, t("erin.ipo.hinweis")) { v -> editPlan(state, scope) { it.copy(ipoErinnerung = v) } }
        ToggleRow(t("erin.makro"), e.makroErinnerung, t("erin.makro.hinweis")) { v -> editPlan(state, scope) { it.copy(makroErinnerung = v) } }
    }
}

// Auto start and auto stop of the ongoing price notification (Android only, with the notification switched on)
@Composable
internal fun PriceBarTimeUi(state: AppState) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val e = remember(settings.alarmEinst) { AlarmEinstellung.readFrom(settings.alarmEinst) }
    ToggleRow(t("kz.start"), e.kursStart) { v -> editPlan(state, scope) { it.copy(kursStart = v) } }
    ToggleRow(t("kz.stopp"), e.kursStopp) { v -> editPlan(state, scope) { it.copy(kursStopp = v) } }
    ToggleRow(t("kz.erweitert"), e.kursErweitert) { v -> editPlan(state, scope) { it.copy(kursErweitert = v) } }
    Hinweis(t("kz.hinweis"))
}

@Composable
private fun TimeChoice(label: String, aktuell: Int, optionen: List<Int>, onPick: (Int) -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
    val zeiten = (optionen + aktuell).distinct()
    BpsRow(zeiten, aktuell, labels = zeiten.map { clockText(it) }, onPick = onPick)
}
