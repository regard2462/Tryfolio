package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Lizenztext
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde8bTexte
import app.tryfolio.i18n.S
import app.tryfolio.plattform.Plattform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Route of the licences page
const val LIZENZEN = "lizenzen"

// Shows the collected file with the licences of the bundled libraries
// (since 5.95), text in the English original; read the file off the main thread.
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val absaetze = produceState<List<Lizenztext.Absatz>?>(null) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                // Only the library list of the own package, title and introduction in the app's language (round 8b)
                val paket = if (Plattform.desktop) Lizenztext.Paket.DESKTOP else if (Plattform.webAnsicht) Lizenztext.Paket.ANDROID else Lizenztext.Paket.IOS
                val deutsch = I18n.lang == Lang.DE
                Lizenztext.paragraphsForPackage(Lizenztext.paragraphsOf(Plattform.asset(Lizenztext.DATEI).decodeToString()), paket) { Runde8bTexte.licenseTranslation(deutsch, it) }
            }.getOrDefault(emptyList())
        }
    }.value
    val liste = rememberLazyListState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { !liste.canScrollBackward },
        state = liste
    ) {
        item { ScreenHeader(S.lizenzenTitel, null, onBack) }
        item { NoteInfo(S.lizenzenHinweis) }
        if (absaetze == null) {
            // Loading in progress: only header and note, no placeholder
        } else if (absaetze.isEmpty()) {
            item { EmptyHint(S.lizenzenFehlt) }
        } else {
            itemsIndexed(absaetze, key = { zi, _ -> "absatz-$zi" }) { _, absatz ->
                if (absatz.titel) {
                    Text(
                        absatz.text,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)
                    )
                } else {
                    Text(
                        absatz.text,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    )
                }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}
