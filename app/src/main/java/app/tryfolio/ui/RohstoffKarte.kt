package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Rohstoffe
import app.tryfolio.i18n.S
import androidx.compose.ui.semantics.Role

// Explanation of a commodity on the security page: the first section is open, a tap on the text
// or the arrow shows the further ones and collapses them again.
@Composable
internal fun CommodityCard(symbol: String, schluessel: String) {
    val abschnitte = S.commoditySections(schluessel, Rohstoffe.isFutureSymbol(symbol))
    if (abschnitte.isEmpty()) return
    var offen by rememberSaveable(symbol) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(S.rohstoffTitel, unten = TITEL_VOR_ZWISCHENKOPF)
        Column(
            if (abschnitte.size > 1) Modifier.fillMaxWidth().clickable(role = Role.Button) { offen = !offen } else Modifier.fillMaxWidth()
        ) {
            (if (offen) abschnitte else abschnitte.take(1)).forEachIndexed { i, (titel, text) ->
                IntermediateHeading(titel, oben = if (i == 0) 0.dp else 12.dp)
                Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 4.dp))
            }
            // The arrow shows that there is more; the tap area is the whole text
            if (abschnitte.size > 1) ExpandArrow(offen, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }
    }
}
