package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.halterEbene
import app.tryfolio.i18n.S
import app.tryfolio.i18n.StrukturTexte
import app.tryfolio.market.EbeneEintrag
import app.tryfolio.market.HalterEbene

// Ebene unter einem Halter im Organigramm von "Eigentuemer und Rechte": wem er gehoert, was er sonst haelt, seine Toechter (Wikidata, CC0).
// Geladen wird erst, wenn der Halter aufgeklappt wird; jeder Eintrag laesst sich selbst aufklappen, bis zu drei Ebenen tief.
private const val MAX_TIEFE = 3

private fun t(key: String): String = StrukturTexte.t(key)

@Composable
internal fun HalterEbeneAnzeige(state: AppState, name: String, qid: String, tiefe: Int, merker: SeitenMerker?, oeffne: (String) -> Unit) {
    val schluessel = "struktur/ebene/" + qid.ifBlank { name }
    var ebene by gemerkt<HalterEbene?>(merker, schluessel) { null }
    var geladen by gemerkt<Boolean>(merker, "$schluessel/geladen") { false }
    // Ohne Ergebnis (kein Netz, Wikidata gedrosselt) wird beim naechsten Aufklappen neu gefragt
    LaunchedEffect(schluessel) {
        if (ebene != null) return@LaunchedEffect
        geladen = false
        ebene = runCatching { state.halterEbene(name, qid) }.getOrNull()
        geladen = true
    }
    val offene = merker?.zustand<List<String>>("$schluessel/offen") { emptyList() } ?: androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(emptyList<String>()) }
    val e = ebene
    if (e != null && !e.leer) QuellenMelden(QuelleLink(t("org.ebene.quelle"), "https://www.wikidata.org"))
    val linie = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    Column(
        Modifier.fillMaxWidth().padding(start = (46 + 14 * (tiefe - 1)).dp, end = 20.dp, top = 2.dp, bottom = 4.dp)
            .drawBehind { drawLine(linie, Offset(0f, 2.dp.toPx()), Offset(0f, size.height - 2.dp.toPx()), 1.5.dp.toPx()) }
            .padding(start = 12.dp),
    ) {
        when {
            e == null && !geladen -> Text(S.trLaedt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            e == null || e.leer -> Text(t("org.ebene.leer"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            else -> {
                val abschnitte = listOf(t("org.ebene.eigner") to e.eigner, t("org.ebene.haelt") to e.haelt, t("org.ebene.toechter") to e.toechter)
                abschnitte.filter { it.second.isNotEmpty() }.forEach { (titel, liste) ->
                    ZeilenTitel(titel, Modifier.padding(top = 6.dp, bottom = 2.dp))
                    liste.forEach { eintrag ->
                        val offen = eintrag.qid in offene.value
                        EbeneZeile(eintrag, if (tiefe < MAX_TIEFE) offen else null, { oeffne(eintrag.name) }) {
                            offene.value = if (offen) offene.value - eintrag.qid else offene.value + eintrag.qid
                        }
                        if (offen && tiefe < MAX_TIEFE) HalterEbeneAnzeige(state, eintrag.name, eintrag.qid, tiefe + 1, merker, oeffne)
                    }
                }
            }
        }
    }
}

// Eine Zeile: Name (bricht um, wird nie gekuerzt), Anteil rechts in einer Zeile, danach der Pfeil zum Aufklappen
@Composable
private fun EbeneZeile(e: EbeneEintrag, pfeil: Boolean?, onName: () -> Unit, onPfeil: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            e.name, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).clickable(role = Role.Button, onClick = onName).padding(vertical = 4.dp),
        )
        e.anteil?.let {
            Spacer(Modifier.width(8.dp))
            Text(Fmt.pct(it, if (it >= 10.0) 1 else 2), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
        }
        if (pfeil != null) {
            Box(
                Modifier.padding(start = 4.dp).size(28.dp).clip(RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button, onClickLabel = if (pfeil) S.less else S.more, onClick = onPfeil),
                contentAlignment = Alignment.Center,
            ) { AufklappPfeil(pfeil) }
        } else Spacer(Modifier.width(32.dp))
    }
}
