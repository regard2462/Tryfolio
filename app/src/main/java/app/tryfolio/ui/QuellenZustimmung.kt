package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.data.Lang
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.QuellenZustimmungTexte as T

// Quellen mit inoffizieller Schnittstelle oder eingeschraenkten Bedingungen sind nach der Installation aus. Einschalten
// zeigt den Hinweis zum Bestaetigen; ausschalten geht jederzeit. Alle Stellen (Datenquellen, Kurzanleitung, Hinweis ohne Kurse,
// einmaliger Hinweis) benutzen dieselbe Einstellung (Quellenwahl.zustimmen, gespeichert in Settings.quellenZustimmung).

// Hinweis zum Bestaetigen. onOk: Zustimmung wird gespeichert, danach schliesst der Dialog.
@Composable
fun ZustimmungsDialog(quelle: Quellenrang.Quelle, onDismiss: () -> Unit) {
    val deutsch = I18n.lang == Lang.DE
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T.t("dlg.titel", quelle.anzeige(deutsch))) },
        text = {
            Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                Text(T.t(if (quelle.hinweis == Quellenrang.Hinweis.BEDINGUNGEN) "dlg.zeile1b" else "dlg.zeile1"), style = MaterialTheme.typography.bodyMedium)
                Text(T.t("dlg.zeile2"), style = MaterialTheme.typography.bodyMedium)
                Text(T.t("dlg.zeile3"), style = MaterialTheme.typography.bodyMedium)
                Text(T.t("dlg.zeile4"), style = MaterialTheme.typography.bodyMedium)
                Text(T.t("dlg.zeile5"), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = { Quellenwahl.zustimmen(quelle.schluessel, true); onDismiss() }) { Text(T.t("dlg.ok")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(T.t("dlg.abbruch")) } },
    )
}

// Kennung der einmaligen Frage nach den Firmenlogos (seit 0.87)
internal const val LOGOS_HINWEIS = "fmplogos-087"

// Einmalige Frage "Firmenlogos von FMP laden?" beim Start (Neuinstallation nach der Einrichtung und dem Datenquellen-Hinweis,
// bestehende Installationen beim naechsten Start). Zwei gleichwertige Knoepfe, nichts vorausgewaehlt; die Antwort wird gemerkt
// und die Frage kommt nicht wieder. Die Wahl bleibt unter Profil > Datenquellen aenderbar.
@Composable
fun LogosZustimmungHinweis(state: app.tryfolio.AppState) {
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val gesehen by app.tryfolio.market.Quellen.gesehen.collectAsStateWithLifecycle()
    val zugestimmt by Quellenwahl.zugestimmtFlow.collectAsStateWithLifecycle()
    if (Quellenrang.quelle(Quellenrang.Q.FMPLOGOS) == null) return
    // Erst nach der Einrichtung und der Yahoo-Frage, damit nie zwei Fragen uebereinander stehen
    if (app.tryfolio.engine.QuellenFragen.naechste(einstellungen.onboarded, einstellungen.quellenHinweisGesehen, LOGOS_HINWEIS in gesehen, Quellenrang.Q.FMPLOGOS in zugestimmt) != app.tryfolio.engine.QuellenFragen.Frage.LOGOS) return
    AlertDialog(
        onDismissRequest = {},
        title = { Text(T.t("logos.titel")) },
        text = {
            Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                Text(T.t("logos.text"), style = MaterialTheme.typography.bodyMedium)
                Text(T.t("logos.hinweis"), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = { Quellenwahl.zustimmen(Quellenrang.Q.FMPLOGOS, true); app.tryfolio.market.Quellen.hinweisGesehen(LOGOS_HINWEIS) }) { Text(T.t("logos.laden")) }
        },
        dismissButton = { TextButton(onClick = { app.tryfolio.market.Quellen.hinweisGesehen(LOGOS_HINWEIS) }) { Text(T.t("logos.nicht")) } },
    )
}

@Composable
fun QuellenSwitch(an: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, beschreibung: String = "") {
    Switch(
        checked = an, onCheckedChange = onChange, enabled = enabled,
        modifier = if (beschreibung.isBlank()) Modifier else Modifier.beschreibung(beschreibung),
        colors = SwitchDefaults.colors(
            checkedThumbColor = MaterialTheme.colorScheme.onPrimary, checkedTrackColor = MaterialTheme.colorScheme.primary,
            checkedBorderColor = Color.Transparent, uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh, uncheckedBorderColor = Color.Transparent,
        ),
    )
}

// Zeile mit Name und Schalter fuer eine Quelle mit Zustimmung. Einschalten fragt erst den Hinweis ab.
@Composable
fun ZustimmungsZeile(quelle: Quellenrang.Quelle, modifier: Modifier = Modifier) {
    val zugestimmt by Quellenwahl.zugestimmtFlow.collectAsStateWithLifecycle()
    val ausWahl by Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahl.size
    val deutsch = I18n.lang == Lang.DE
    var dialog by remember { mutableStateOf(false) }
    val an = Quellenwahl.erlaubt(quelle.schluessel) && quelle.schluessel in zugestimmt
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(quelle.anzeige(deutsch), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        QuellenSwitch(an, { neu -> if (neu) dialog = true else Quellenwahl.zustimmen(quelle.schluessel, false) }, beschreibung = quelle.anzeige(deutsch))
    }
    if (dialog) ZustimmungsDialog(quelle) { dialog = false }
}

// Zeile im Hinweis ohne Kurse: Satz "Quelle ist aus" und Schalter. Einschalten fragt erst den Hinweis ab, wenn die Zustimmung
// fehlt; sonst schaltet es die Quelle wie die Seite Datenquellen ein (auch wenn der Nutzer sie dort abgeschaltet hatte).
@Composable
fun ZustimmungsHinweisZeile(quelle: Quellenrang.Quelle) {
    val deutsch = I18n.lang == Lang.DE
    var dialog by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            app.tryfolio.i18n.Runde11Texte.t("aus.eine", quelle.anzeige(deutsch)), style = MaterialTheme.typography.bodySmall,
            color = LocalSignal.current.warn, modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        QuellenSwitch(false, { neu ->
            if (neu) { if (Quellenwahl.ohneZustimmung(quelle.schluessel)) dialog = true else Quellenwahl.nutzerSchalten(quelle.schluessel, true) }
        }, beschreibung = quelle.anzeige(deutsch))
    }
    if (dialog) ZustimmungsDialog(quelle) { dialog = false }
}

// Einmaliger Hinweis beim ersten Start nach dem Update oder nach der Einrichtung ohne Besuch der Anleitungsseite zu den Datenquellen.
@Composable
fun QuellenZustimmungHinweis(state: app.tryfolio.AppState) {
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf(false) }
    val yahoo = Quellenrang.quelle(Quellenrang.Q.YAHOO) ?: return
    if (dialog) { ZustimmungsDialog(yahoo) { dialog = false; state.quellenHinweisGesehen() }; return }
    if (app.tryfolio.engine.QuellenFragen.naechste(einstellungen.onboarded, einstellungen.quellenHinweisGesehen, true, true) != app.tryfolio.engine.QuellenFragen.Frage.YAHOO) return
    AlertDialog(
        // Nur eine Antwort (Einschalten oder Spaeter) merkt die Frage; Tippen daneben oder Zurueck lassen sie stehen
        onDismissRequest = {},
        title = { Text(T.t("hinweis.titel")) },
        text = { Text(T.t("hinweis.text"), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = { dialog = true }) { Text(T.t("hinweis.an")) } },
        dismissButton = { TextButton(onClick = { state.quellenHinweisGesehen() }) { Text(T.t("hinweis.spaeter")) } },
    )
}
