package app.tryfolio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.LeseHintergrund
import app.tryfolio.i18n.AlarmRadar0812Texte
import app.tryfolio.ui.umbruch.Text

// Background of the article text view: colours of surface and type change for the content, the rest of the app stays.
@Composable
internal fun ReadingTheme(art: LeseHintergrund.Art, content: @Composable () -> Unit) {
    if (art == LeseHintergrund.Art.STANDARD) { content(); return }
    val text = Color(art.text)
    val farben = MaterialTheme.colorScheme.copy(
        background = Color(art.grund), surface = Color(art.grund), onBackground = text, onSurface = text, onSurfaceVariant = Color(art.text2),
    )
    MaterialTheme(colorScheme = farben, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalContentColor provides text) { content() }
    }
}

// Choice as a row of small circles: default (edge in the app's text colour), white, paper, grey, black
@Composable
internal fun ReadingBackgroundChoice(aktuell: LeseHintergrund.Art, onPick: (LeseHintergrund.Art) -> Unit) {
    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(AlarmRadar0812Texte.t("lese.titel"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LeseHintergrund.Art.values().forEach { a ->
            val gewaehlt = a == aktuell
            val farbe = if (a == LeseHintergrund.Art.STANDARD) MaterialTheme.colorScheme.surfaceContainerHigh else Color(a.grund)
            val name = AlarmRadar0812Texte.t("lese." + (a.kennung.ifEmpty { "standard" }))
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(farbe)
                    .border(BorderStroke(if (gewaehlt) 2.dp else 1.dp, if (gewaehlt) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant), CircleShape)
                    .clickable(role = Role.RadioButton, onClickLabel = name) { onPick(a) }.tradeDescription(name),
            )
        }
    }
}
