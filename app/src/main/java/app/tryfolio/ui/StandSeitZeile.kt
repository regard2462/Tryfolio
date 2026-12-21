package app.tryfolio.ui

import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import app.tryfolio.engine.StandSeit
import app.tryfolio.i18n.S

// „Hoechster Stand seit 12.03.2020“ as a muted line below a value (engine/StandSeit.kt). Sits on its own
// line, the value above stays untouched. Without a statement (distance under one year) nothing appears.
@Composable
internal fun StandSeitZeile(e: StandSeit.Ergebnis?, modifier: Modifier = Modifier) {
    e ?: return
    Text(
        standSeitText(e), modifier, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

internal fun standSeitText(e: StandSeit.Ergebnis): String = S.standSeit(
    e.art == StandSeit.Art.HOCH,
    if (e.rekord) java.time.Instant.ofEpochMilli(e.seit).atZone(java.time.ZoneOffset.UTC).year.toString() else Fmt.date(e.seit),
    e.rekord,
)

// From a series (time in ms, value; the last point is today's value)
@Composable
internal fun StandSeitZeile(punkte: List<Pair<Long, Double>>, modifier: Modifier = Modifier, vollstaendig: Boolean = false) {
    val e = androidx.compose.runtime.remember(punkte, vollstaendig) { StandSeit.pruefen(punkte, vollstaendig) }
    StandSeitZeile(e, modifier)
}
