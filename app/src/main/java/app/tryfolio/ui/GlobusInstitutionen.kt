package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.Institutionen
import app.tryfolio.engine.LaenderBoersen
import app.tryfolio.engine.LaenderParteien
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.InstitutionenTexte
import app.tryfolio.plattform.horizontalMouseScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [Globale Institutionen 0.81] Section in the globe: info cards on UN, WHO, IMF, WTO and further institutions. A selection
// (chips) shows the card: key message for investors first, then members (can be marked on the globe), leadership, headquarters,
// founded, website, dates. Data: engine/Institutionen.kt, globus/institutionen.json.

internal fun ix(key: String, vararg w: String): String = InstitutionenTexte.text(I18n.lang == Lang.DE, key, w.toList())

// A bundled file read once, valid for all places in the app
internal class BuendelLader<T : Any>(private val datei: String, private val lesen: (String) -> T?) {
    @Volatile private var stand: T? = null
    @Volatile private var versucht = false

    fun storedValue(): T? = stand

    suspend fun loadFrom(): T? {
        if (versucht) return stand
        val d = withContext(Dispatchers.Default) { runCatching { lesen(app.tryfolio.market.Daten.text(datei)) }.getOrNull() }
        stand = d
        versucht = true
        return d
    }
}

internal val InstitutionenLader = BuendelLader(Institutionen.DATEI) { Institutionen.readFrom(it) }
internal val BoersenLader = BuendelLader(LaenderBoersen.DATEI) { LaenderBoersen.readFrom(it) }
internal val ParteienLader = BuendelLader(LaenderParteien.DATEI) { LaenderParteien.readFrom(it) }

// As-of date YYYY-MM-DD as month and year; unreadable stays unchanged
internal fun dataAsOfText(stand: String): String = app.tryfolio.engine.Alter.markOf(stand).ifEmpty { stand }

@Composable
internal fun GlobeInstitutions(markiert: String?, onMarkieren: (String?) -> Unit) {
    var datei by remember { mutableStateOf(InstitutionenLader.storedValue()) }
    LaunchedEffect(Unit) { if (datei == null) datei = InstitutionenLader.loadFrom() }
    val d = datei ?: return
    var offen by rememberSaveable("inst-offen") { mutableStateOf(false) }
    var wahl by rememberSaveable("inst-wahl") { mutableStateOf(d.karten.first().id) }
    var info by rememberSheetOpen("GlobusInstitutionen:info#1")
    val deutsch = I18n.lang == Lang.DE
    val karte = d.karten.firstOrNull { it.id == wahl } ?: d.karten.first()
    val links = appLinks()

    CountryHistoryHeader(ix("inst.titel"), offen) { offen = !offen }
    DotSeparatedRow(
        listOf(ix("inst.kern", d.karten.size.toString())),
        Modifier.fillMaxWidth().clickable { info = true }.padding(horizontal = 20.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
    )
    if (offen) {
        Row(
            Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (k in d.karten) Chip(k.kurz, k.id == karte.id) { wahl = k.id }
        }
        Column(Modifier.fillMaxWidth()) {
            Text(karte.name.je(deutsch), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            Text(
                karte.zweck.je(deutsch), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            IntermediateHeading(ix("inst.anleger"))
            Text(karte.anleger.je(deutsch), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp))
            if (karte.mitglieder.isNotEmpty()) {
                KeyValueRow(ix("inst.mitglieder"), if (karte.anzahl == 1) app.tryfolio.i18n.Runde7dTexte.t("inst.einLand") else ix("inst.mitgliederWert", karte.anzahl.toString()))
                val an = markiert == karte.id
                Text(
                    if (an) ix("inst.markierungAus") else ix("inst.markieren"), style = MaterialTheme.typography.labelLarge,
                    color = LocalSignal.current.link,
                    modifier = Modifier.padding(horizontal = 20.dp).textClick(0.dp, onClick = { onMarkieren(if (an) null else karte.id) }).padding(vertical = 8.dp),
                )
            }
            // An office without a name says nothing: the line is omitted
            karte.leitung?.takeIf { it.name != null }?.let { l -> KeyValueRow(ix("inst.leitung"), Institutionen.leadershipText(l, deutsch)) }
            karte.sitz?.let { KeyValueRow(ix("inst.sitz"), it.je(deutsch)) }
            karte.jahr?.let { KeyValueRow(ix("inst.gegruendet"), it.toString()) }
            karte.web?.let { u ->
                KeyValueRow(ix("inst.web"), u.removePrefix("https://").removePrefix("www.").trimEnd('/'), LocalSignal.current.link, { runCatching { links.openUri(u) } })
            }
            karte.termine?.let {
                IntermediateHeading(ix("inst.termine"))
                Text(it.je(deutsch), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp))
            }
        }
    }
    if (info) MarketInfoSheet(ix("inst.titel"), ix("inst.info", dataAsOfText(d.stand))) { info = false }
}

// Note below the globe while the members of an institution are marked
@Composable
internal fun InstitutionHighlight(markiert: String, onAus: () -> Unit) {
    var datei by remember { mutableStateOf(InstitutionenLader.storedValue()) }
    LaunchedEffect(Unit) { if (datei == null) datei = InstitutionenLader.loadFrom() }
    val k = datei?.karten?.firstOrNull { it.id == markiert } ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (k.anzahl == 1) app.tryfolio.i18n.Runde7dTexte.t("inst.markiertEins", k.kurz) else ix("inst.markiert", k.kurz, k.anzahl.toString()), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            ix("inst.markierungAus"), style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
            modifier = Modifier.textClick(10.dp, onClick = onAus).padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}
