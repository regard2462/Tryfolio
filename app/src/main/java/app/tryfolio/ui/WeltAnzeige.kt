package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.Einflussverzeichnis
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import java.time.LocalDate
import java.time.YearMonth

// [Grosses Ganzes 0.73] Shared building blocks for card, impact network and situation picture.

// Prefix with which sheets jump via their icon opener (onOpen) to the impact network of a quantity
internal const val WIRKUNG_PRAEFIX = "wirkung:"

internal fun isGermanUi(): Boolean = I18n.lang == Lang.DE

// Name of an influencing quantity: bottlenecks, tension areas and ENSO carry their names in the texts of the pages
internal fun influenceMagnitudeName(g: Einflussverzeichnis.Groesse): String = when (g.typ) {
    Einflussverzeichnis.Typ.ENGPASS -> S.engName(g.kurz)
    Einflussverzeichnis.Typ.SPANNUNG -> S.spName(g.kurz)
    Einflussverzeichnis.Typ.KLIMA -> S.ensoTitel
    else -> g.name(isGermanUi()).ifBlank { g.id }
}

internal fun influenceMagnitudeName(i: Einflussverzeichnis.Index, id: String): String = i.groessen[id]?.let { influenceMagnitudeName(it) } ?: id

// Name of a country (alpha-2) in the app language; without an entry the code
internal fun countryNameOf(namen: Map<String, Pair<String, String>>, a2: String): String =
    namen[a2]?.let { if (isGermanUi()) it.first else it.second } ?: a2

// [0.77] Short country name for values in rows and for table columns, so that the name does not wrap
private val LAND_KURZ = mapOf(
    "Demokratische Republik Kongo" to "DR Kongo", "Vereinigte Staaten" to "USA", "Vereinigte Staaten von Amerika" to "USA",
    "Vereinigtes Königreich" to "Großbritannien", "Vereinigte Arabische Emirate" to "VAE", "Zentralafrikanische Republik" to "Zentralafrika",
    "Dominikanische Republik" to "Dom. Republik", "Bosnien und Herzegowina" to "Bosnien", "Russische Föderation" to "Russland",
    "Democratic Republic of the Congo" to "DR Congo", "Congo, Democratic Republic of the" to "DR Congo", "United States" to "USA",
    "United States of America" to "USA", "United Kingdom" to "UK", "United Arab Emirates" to "UAE", "Central African Republic" to "CAR",
    "Dominican Republic" to "Dominican Rep.", "Bosnia and Herzegovina" to "Bosnia", "Russian Federation" to "Russia",
    "Volksrepublik China" to "China", "People's Republic of China" to "China", "Republik Kongo" to "Kongo", "Republic of the Congo" to "Congo",
    "Republik Korea" to "Südkorea", "Republic of Korea" to "South Korea",
)

internal fun shortCountryName(name: String): String = LAND_KURZ[name] ?: name

// Month and year of a day since 1970
internal fun monthAndYear(tag: Long): String = Fmt.monthYear(YearMonth.from(LocalDate.ofEpochDay(tag)))

// Marking below a row: kind (reported, measured, derived) and date, subtle
internal fun kindAsOfText(art: Einflussverzeichnis.Art?, stand: Long?): String? =
    listOfNotNull(art?.let { S.abhKind(it.name) }, stand?.takeIf { it > 0 }?.let { S.abhAsOf(monthAndYear(it)) }).joinToString("  ").ifEmpty { null }

// One row with label on the left and value on the right (the value never wraps, long labels run onto the next
// line), below it details and the subtle marking. grau: outdated state. With onClick an arrow on the right.
@Composable
internal fun WorldRow(
    label: String, wert: String, einzelheiten: List<String> = emptyList(), kennzeichnung: String? = null,
    grau: Boolean = false, onClick: (() -> Unit)? = null,
) {
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .alpha(if (grau) 0.55f else 1f).padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (wert.isNotEmpty()) Text(wert, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End, softWrap = false, maxLines = 1)
            if (onClick != null) {
                ChevronRight(Modifier.padding(top = 5.dp))
            }
        }
        einzelheiten.filter { it.isNotBlank() }.forEach { DotSeparatedText(it, style = MaterialTheme.typography.bodySmall, color = sv) }
        kennzeichnung?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = sv.copy(alpha = 0.75f)) }
    }
}
