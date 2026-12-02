package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.i18n.S
import app.tryfolio.ui.umbruch.Text

// Terminzeile unter "Ereignisse": Datumsfeld, Titel mit Zeile darunter, rechts Ampel mit Abweichung, Glocke, Pfeil.
// Der Titel bricht nie mitten im Wort: Reicht die Breite neben dem Wert rechts nicht fuer das laengste Wort des Titels
// (grosse Schrift), steht der Wert mit der Ampel unter dem Titel statt rechts.
@Composable
internal fun EreignisZeile(
    title: String, ts: Long, subtitle: String?, onClick: (() -> Unit)?,
    ueberraschung: Bewertungsblick.Ueberraschung?, unterschied: String?,
    onGlocke: (() -> Unit)?, glockeAn: Boolean,
) {
    val titelStil = MaterialTheme.typography.titleSmall
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val feld = datumsFeldBreite(app.tryfolio.data.Lang.DE == app.tryfolio.i18n.I18n.lang, titelStil, MaterialTheme.typography.labelSmall)
    val rechts = ueberraschung?.let { u -> if (u.prozentSinnvoll) Fmt.signedPct(u.abweichung, 1) else unterschied }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stapeln = if (ueberraschung == null) false else {
            fun breite(t: String) = messer.measure(t, titelStil, softWrap = false).size.width
            val wort = title.split(' ', ' ').filter { it.isNotEmpty() }.maxOfOrNull { breite(it) } ?: 0
            val wert = with(dichte) { ((rechts?.let { breite(it) } ?: 0).toDp() + AMPEL_GROESSE + 22.dp) }
            val rest = maxWidth - 40.dp - feld - 14.dp - (if (onGlocke != null) 36.dp else 0.dp) - (if (onClick != null) 24.dp else 0.dp) - wert
            with(dichte) { wort.toDp() } > rest
        }
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DatumsFeld(ts)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(title, style = titelStil)
                if (stapeln && ueberraschung != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    AmpelPunkt(ampelZeichen(ueberraschung.ampel), ampelFarbe(ueberraschung.ampel))
                    Spacer(Modifier.width(6.dp))
                    if (rechts != null) Text(rechts, style = titelStil, softWrap = false)
                }
                Text(subtitle ?: Fmt.untilDay(ts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!stapeln) ueberraschung?.let { u ->
                Spacer(Modifier.width(8.dp))
                AmpelPunkt(ampelZeichen(u.ampel), ampelFarbe(u.ampel))
                Spacer(Modifier.width(6.dp))
                if (rechts != null) Text(rechts, style = titelStil, softWrap = false)
                Spacer(Modifier.width(8.dp))
            }
            if (onGlocke != null) IconButton(onClick = onGlocke, modifier = Modifier.size(36.dp)) {
                Icon(
                    if (glockeAn) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone, S.glockeTermin,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp),
                )
            }
            if (onClick != null) ChevronRight()
        }
    }
}
