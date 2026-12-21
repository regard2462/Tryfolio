package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.S

// A source for the appendix: name as the source's terms require it (e.g. with license), and link.
// zusatz: mandatory sentence of the source (e.g. the BLS note), shown small below the names in the expanded appendix
data class QuelleLink(val name: String, val url: String? = null, val zusatz: String? = null)

// Sentence that the BLS API terms require for retrieved data ("must clearly state", without specifying the place)
const val BLS_PFLICHTSATZ = "BLS.gov cannot vouch for the data or analyses derived from these data after the data have been retrieved from BLS.gov."

// Sources of a page collected at the end of the page (0.70): collapsed only the gray row „Quellen“ (sources) with arrow, expanded
// the names side by side, each tappable with link (opens in the app's viewer). Only include sources whose
// terms require attribution. Duplicate names appear once.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SourcesAppendix(quellen: List<QuelleLink>, modifier: Modifier = Modifier, rand: androidx.compose.ui.unit.Dp = 20.dp) {
    val liste = quellen.distinctBy { it.name }
    if (liste.isEmpty()) return
    var offen by rememberSaveable { mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val links = appLinks()
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { offen = !offen }.heightIn(min = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) 48.dp else 40.dp).padding(horizontal = rand),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(S.quellenAnhang, style = MaterialTheme.typography.labelSmall, color = grau)
            Spacer(Modifier.width(6.dp))
            ExpandArrow(offen, color = grau)
        }
        if (offen) {
            FlowRow(
                Modifier.fillMaxWidth().padding(start = rand, end = rand, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                liste.forEach { q ->
                    val url = q.url
                    Text(
                        q.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = grau,
                        textDecoration = if (url != null) TextDecoration.Underline else null,
                        modifier = if (url != null) Modifier.textClick(0.dp, role = Role.Button) { links.openUri(url) } else Modifier,
                    )
                }
            }
            liste.mapNotNull { it.zusatz }.distinct().forEach { z ->
                Text(z, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(start = rand, end = rand, bottom = 8.dp))
            }
        }
    }
}
