package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.engine.ImportAnleihen
import app.tryfolio.i18n.ImportTexte
import app.tryfolio.market.EigeneImporte

// Unternehmensanleihe aus einer eigenen Datei: Rendite bis Faelligkeit aus dem Kurs der Datei, darunter Kennzahlen.
// Erreichbar ueber die Anleihenliste (Gruppe Eigene Anleihen) und die Suche.
@Composable
fun EigeneAnleiheScreen(symbol: String, onBack: () -> Unit) {
    val importStand by EigeneImporte.stand.collectAsStateWithLifecycle()
    val isin = symbol.removePrefix(ImportAnleihen.PRAEFIX)
    val a = remember(isin, importStand) { ImportAnleihen.finden(isin) }
    val heute = remember { Math.floorDiv(System.currentTimeMillis(), 86_400_000L) }
    val stand = remember(a, heute) { a?.let { ImportAnleihen.stand(it, heute) } }
    val rollen = rememberScrollState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { rollen.value == 0 }.verticalScroll(rollen)) {
        ScreenHeader(a?.name ?: isin, a?.let { listOf(it.isin, it.rating).filter { x -> x.isNotBlank() }.joinToString(PUNKT) }, onBack)
        if (a == null) {
            Text(ImportTexte.t("anl.nichtGefunden"), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
            if (stand != null) {
                Text(Fmt.pct(stand.rendite), style = MaterialTheme.typography.displayMedium)
                Text(
                    ImportTexte.t("anl.ytm") + PUNKT + ImportTexte.t("anl.kursZeile", Fmt.num(a.kurs, 2)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(ImportTexte.t("anl.abgelaufen", app.tryfolio.engine.ImportKern.tagText(a.faelligkeit)), style = MaterialTheme.typography.bodyMedium)
            }
        }
        SectionHeader(ImportTexte.t("anl.kennzahlen"))
        KeyValueRow(ImportTexte.t("anl.kupon"), Fmt.pct(a.kupon, 2))
        KeyValueRow(ImportTexte.t("anl.faellig"), Fmt.date(a.faelligkeit * 86_400_000L + 43_200_000L))
        if (stand != null) {
            val jahre = stand.restTage / 365
            val monate = (stand.restTage % 365) / 30
            KeyValueRow(ImportTexte.t("anl.rest"), ImportTexte.t("anl.restFormat", jahre.toString(), monate.toString()))
            KeyValueRow(ImportTexte.t("anl.laufend"), Fmt.pct(stand.laufend))
            KeyValueRow(ImportTexte.t("anl.stueckzinsen"), Fmt.pct(stand.stueckzinsen))
            KeyValueRow(ImportTexte.t("anl.duration"), ImportTexte.t("anl.dauerFormat", Fmt.num(stand.duration, 2)))
        }
        KeyValueRow(ImportTexte.t("anl.waehrung"), a.waehrung)
        if (a.rating.isNotBlank()) KeyValueRow(ImportTexte.t("anl.rating"), a.rating)
        KeyValueRow(ImportTexte.t("anl.zahlungen"), a.frequenz.toString())
        Text(
            ImportTexte.t("anl.quelle"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        )
        Spacer(Modifier.height(40.dp))
    }
}
