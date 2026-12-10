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

// Ergaenzungen im Glockenblatt eines Werts (ungewoehnliche Bewegung, Trefferschaetzung, Abkuehlzeit, Pausen, zeitkritisch)
// und in der Seite Mitteilungen (Radar, Ruhezeit, Erinnerungen). Keine eigenen Kacheln: Zeilen in den vorhandenen Blaettern.

private fun t(key: String, vararg w: String) = AlarmRadar0812Texte.t(key, *w)
private fun zahl(wert: Double) = AlarmRadar0812Texte.zahl(I18n.lang == app.tryfolio.data.Lang.DE, String.format(java.util.Locale.ROOT, "%.1f", wert))
private fun uhr(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)
private fun stufenName(s: SigmaAlarm.Stufe) = t("stufe." + s.name.lowercase())

// Zeile „Ungewoehnliche Bewegung“ mit Schalter; eingeschaltet die Voreinstellungen, die Trefferschaetzung und die Wiederholung.
@Composable
internal fun SigmaGlocke(state: AppState, symbol: String, name: String, aktuell: PriceAlert?, schluesse: List<Double>?) {
    SchalterZeile(
        if (aktuell == null) t("sigma.name") else t("sigma.zeile", Fmt.pct(aktuell.tagesProzent, 1), zahl(aktuell.sigma)),
        aktuell != null,
    ) { an -> state.wertArtenSetzen(symbol, name, listOf(Alarmarten.SIGMA), an) }
    if (aktuell == null) return
    val stufen = SigmaAlarm.Stufe.values().toList()
    BpsRow(stufen.indices.toList(), SigmaAlarm.Stufe.von(aktuell.tagesProzent, aktuell.sigma)?.ordinal ?: -1, labels = stufen.map { stufenName(it) }) {
        state.sigmaStufeSetzen(symbol, name, stufen[it])
    }
    Hinweis(t("sigma.hinweis", Fmt.pct(aktuell.tagesProzent, 1), zahl(aktuell.sigma)))
    TrefferZeile(schluesse, aktuell.tagesProzent, aktuell.sigma)
    AbkuehlZeile(state, symbol, Alarmarten.SIGMA, aktuell.abkuehlMin)
}

// Zusatz unter der Tagesbewegung: Trefferschaetzung und Wiederholung
@Composable
internal fun BewegungZusatz(state: AppState, symbol: String, aktuell: PriceAlert, schluesse: List<Double>?) {
    TrefferZeile(schluesse, aktuell.tagesProzent, null)
    AbkuehlZeile(state, symbol, Wertglocke.BEWEGUNG, aktuell.abkuehlMin)
}

@Composable
private fun Hinweis(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

// „In den letzten 250 Handelstagen haette das 7 mal ausgeloest“: Rueckrechnung aus den Schlusskursen
@Composable
internal fun TrefferZeile(schluesse: List<Double>?, prozent: Double, sigma: Double?) {
    val treffer = remember(schluesse, prozent, sigma) { schluesse?.let { SigmaAlarm.treffer(it, prozent, sigma) } }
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
private fun AbkuehlZeile(state: AppState, symbol: String, art: String, aktuell: Int) {
    Text(
        t("abkuehl.titel"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
    BpsRow(SigmaAlarm.ABKUEHL_STUFEN, aktuell, labels = SigmaAlarm.ABKUEHL_STUFEN.map { t("abkuehl.$it") }) { state.abkuehlSetzen(symbol, art, it) }
    if (aktuell > 0) Hinweis(t("abkuehl.hinweis"))
}

// Zeilen am Fuss des Glockenblatts: zurueckgestellt oder stumm, pausierte Arten, „auch in der Ruhezeit melden“
@Composable
internal fun AlarmRuheBlock(state: AppState, symbol: String, alarme: List<PriceAlert>) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val e = remember(settings.alarmEinst) { AlarmEinstellung.lesen(settings.alarmEinst) }
    val bis = e.ruhend[symbol]
    if (bis != null && bis > System.currentTimeMillis()) {
        AktionsZeile(if (bis == AlarmEinstellung.STUMM) t("ruht.stumm") else t("ruht.zurueck", Fmt.time(bis)), t("ruht.an")) {
            scope.launch { state.alarmWiederAn(symbol) }
        }
    }
    alarme.filter { it.pausiert }.map { Wertglocke.artVon(it) }.distinct().forEach { art ->
        AktionsZeile(t("pause.zeile", if (art == Wertglocke.BEWEGUNG) S.glockeBewegung(null) else S.glockeArt(art)), t("pause.an")) {
            state.alarmPausieren(symbol, art, false)
        }
    }
    val zk = AlarmAktionen.zeitkritisch(alarme, symbol)
    SchalterZeile(t("zk.titel"), zk) { state.zeitkritischSetzen(symbol, it) }
    if (zk) Hinweis(t("zk.hinweis"))
}

// Zeile mit Text links und einem Knopf rechts (wie die Zeile einer Kursmarke)
@Composable
private fun AktionsZeile(text: String, knopf: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        ) { Text(knopf, style = MaterialTheme.typography.labelSmall, softWrap = false) }
    }
}

private fun aendern(state: AppState, scope: CoroutineScope, f: (AlarmEinstellung) -> AlarmEinstellung) {
    scope.launch { state.settings.update { it.copy(alarmEinst = f(AlarmEinstellung.lesen(it.alarmEinst)).kodieren()) } }
}

// Unter der Art „Alarme“ der Seite Mitteilungen: Radar der Merkliste, Ruhezeit, Erinnerungen
@Composable
internal fun AlarmZusatzAbschnitt(state: AppState) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val e = remember(settings.alarmEinst) { AlarmEinstellung.lesen(settings.alarmEinst) }
    var uhrOffen by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        ToggleRow(t("radar.titel"), e.radarAn) { v -> aendern(state, scope) { it.copy(radarAn = v) } }
        if (e.radarAn) {
            Hinweis(t("radar.hinweis"))
            Text(
                t("radar.stufe"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            val stufen = SigmaAlarm.Stufe.values().toList()
            BpsRow(stufen.indices.toList(), e.radarStufe.ordinal, labels = stufen.map { stufenName(it) }) { i -> aendern(state, scope) { it.copy(radarStufe = stufen[i]) } }
            Hinweis(t("stufe.zahlen", Fmt.pct(e.radarStufe.prozent, 0), zahl(e.radarStufe.sigma)))
            ToggleRow(t("radar.buendel"), e.radarBuendel, t("radar.buendel.hinweis")) { v -> aendern(state, scope) { it.copy(radarBuendel = v) } }
        }
        ToggleRow(t("ruhe.titel"), e.ruheAn) { v -> aendern(state, scope) { it.copy(ruheAn = v) } }
        if (e.ruheAn) {
            Hinweis(t("ruhe.hinweis"))
            Zeitwahl(t("ruhe.von"), e.ruheVon, listOf(20, 21, 22, 23, 0).map { it * 60 }) { m -> aendern(state, scope) { it.copy(ruheVon = m) } }
            Zeitwahl(t("ruhe.bis"), e.ruheBis, listOf(5, 6, 7, 8, 9).map { it * 60 }) { m -> aendern(state, scope) { it.copy(ruheBis = m) } }
            if (AlarmHaken.verfuegbar) NavRow(t("ruhe.kanal")) { AlarmHaken.kanalOeffnen() }
        }
        Text(
            t("erin.titel"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        KeyValueRow(t("erin.uhr"), uhr(e.erinnerungMin), onClick = { uhrOffen = !uhrOffen })
        if (uhrOffen) {
            val zeiten = (listOf(6, 7, 8, 9, 10, 12, 15, 18).map { it * 60 } + e.erinnerungMin).distinct().sorted()
            BpsRow(zeiten, e.erinnerungMin, labels = zeiten.map { uhr(it) }) { m -> aendern(state, scope) { it.copy(erinnerungMin = m) } }
        }
        ToggleRow(t("erin.ipo"), e.ipoErinnerung, t("erin.ipo.hinweis")) { v -> aendern(state, scope) { it.copy(ipoErinnerung = v) } }
        ToggleRow(t("erin.makro"), e.makroErinnerung, t("erin.makro.hinweis")) { v -> aendern(state, scope) { it.copy(makroErinnerung = v) } }
    }
}

// Auto-Start und Auto-Stopp der laufenden Kursmitteilung (nur Android, mit eingeschalteter Mitteilung)
@Composable
internal fun KursLeisteZeitUi(state: AppState) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val e = remember(settings.alarmEinst) { AlarmEinstellung.lesen(settings.alarmEinst) }
    ToggleRow(t("kz.start"), e.kursStart) { v -> aendern(state, scope) { it.copy(kursStart = v) } }
    ToggleRow(t("kz.stopp"), e.kursStopp) { v -> aendern(state, scope) { it.copy(kursStopp = v) } }
    ToggleRow(t("kz.erweitert"), e.kursErweitert) { v -> aendern(state, scope) { it.copy(kursErweitert = v) } }
    Hinweis(t("kz.hinweis"))
}

@Composable
private fun Zeitwahl(label: String, aktuell: Int, optionen: List<Int>, onPick: (Int) -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
    val zeiten = (optionen + aktuell).distinct()
    BpsRow(zeiten, aktuell, labels = zeiten.map { uhr(it) }, onPick = onPick)
}
