package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.data.Settings
import app.tryfolio.engine.QuellenGruppen
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.QuellenGruppenTexte as T
import app.tryfolio.i18n.S
import app.tryfolio.market.Abrufkontingent
import app.tryfolio.market.Quellen
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.delay

// All data sources on one page, by group: name, purpose, status, switch or approval, key where one is
// needed. Services with an access that are in no ranking carry their entry on the Zugaenge (accesses) page; here
// the row shows the state and leads there. The sources come from Quellenrang.allSources() (per app edition).

// How many switchable sources are running (without those lacking key or contact) and how many there are
internal fun activeSourceCount(s: Settings, aus: Set<String>, gesundheit: Map<String, app.tryfolio.engine.Quellenbuendel.Gesundheit>, jetzt: Long): Pair<Int, Int> {
    val alle = Quellenrang.allSources().filter { it.schaltbar }
    val an = alle.count { q ->
        q.schluessel !in aus && !Quellenwahl.isBlockedByBundle(q.schluessel) && sourceState(q, null, s, gesundheit, jetzt).let {
            it !is Quellenrang.Zustand.KeinSchluessel && it !is Quellenrang.Zustand.KeinKontakt
        }
    }
    return an to alle.size
}

// Whether a service with its own access has an entry (key, address or credentials)
internal fun isServiceConfigured(id: String, s: Settings): Boolean = when (id) {
    "guardian" -> s.keyGuardian
    "deepl" -> s.keyDeepl
    "eodhd" -> s.keyEodhd
    "finra" -> s.keyFinraId
    "fec" -> s.keyFec
    "courtlistener" -> s.keyCourtListener
    "dart" -> s.keyDart
    "reddit" -> s.keyRedditId
    "bluesky" -> s.bskyAppPasswort
    "uspto" -> s.keyUspto
    "dol" -> s.keyDol
    "agsi" -> s.keyAgsi
    "entsoe" -> s.keyEntsoe
    "polymarket" -> s.polyAdresse
    "metaculus" -> s.keyMetaculus
    "erklaerer" -> s.keyErklaerer
    "flex" -> s.flexToken
    else -> ""
}.isNotBlank()

@Composable
internal fun SourceGroupList(state: AppState, s: Settings, aus: Set<String>, jetzt: Long, oeffnen: (String) -> Unit) {
    val deutsch = I18n.lang == Lang.DE
    val gesundheit by Quellen.gesundheit.collectAsStateWithLifecycle()
    val zugestimmt by Quellenwahl.zugestimmtFlow.collectAsStateWithLifecycle()
    zugestimmt.size
    val quellen = remember { Quellenrang.allSources() }
    var zustimmen by remember { mutableStateOf<Quellenrang.Quelle?>(null) }
    val schalten = { q: Quellenrang.Quelle, an: Boolean -> if (an && q.zustimmung) zustimmen = q else state.toggleDataSource(q.schluessel, an) }
    zustimmen?.let { q -> ConsentDialog(q) { zustimmen = null } }

    val (anZahl, gesamt) = activeSourceCount(s, aus, gesundheit, jetzt)
    Text(
        T.t("anzahl", anZahl.toString(), gesamt.toString()), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
    )

    for (g in QuellenGruppen.Gruppe.values()) {
        val qs = quellen.filter { QuellenGruppen.groupFor(it.schluessel) == g }
        val ds = QuellenGruppen.DIENSTE.filter { it.gruppe == g }
        if (qs.isEmpty() && ds.isEmpty()) continue
        SectionHeader(T.t("gruppe." + g.name.lowercase()))
        qs.forEachIndexed { i, q ->
            WithDivider(i > 0) { SourceTextRow(state, q, s, aus, gesundheit, jetzt, deutsch, schalten) }
        }
        ds.forEachIndexed { i, d ->
            WithDivider(qs.isNotEmpty() || i > 0) { ServiceRow(d.id, s, oeffnen) }
        }
    }
}

@Composable
private fun SourceTextRow(
    state: AppState, q: Quellenrang.Quelle, s: Settings, aus: Set<String>,
    gesundheit: Map<String, app.tryfolio.engine.Quellenbuendel.Gesundheit>, jetzt: Long, deutsch: Boolean,
    schalten: (Quellenrang.Quelle, Boolean) -> Unit,
) {
    val gesperrt = Quellenwahl.isBlockedByBundle(q.schluessel)
    val zustand = sourceState(q, null, s, gesundheit, jetzt)
    val ohneZugang = zustand is Quellenrang.Zustand.KeinSchluessel || zustand is Quellenrang.Zustand.KeinKontakt
    val an = q.schluessel !in aus && !gesperrt && !ohneZugang
    val eingabe = q.zugang != Quellenrang.Zugang.OFFEN
    var offen by rememberSaveable(q.schluessel) { mutableStateOf(false) }
    val signal = LocalSignal.current
    val (zeichen, farbe) = when (zustand) {
        is Quellenrang.Zustand.Antwortet -> AmpelZeichen.GUT to signal.up
        is Quellenrang.Zustand.Ruht -> AmpelZeichen.ACHTUNG to signal.warn
        Quellenrang.Zustand.AusBuendel -> AmpelZeichen.KRITISCH to signal.down
        else -> "" to signal.rand
    }
    // SEC with the generated random address and 403: the hint is in the status line of the source
    val sec403 = q.schluessel == Quellenrang.Q.SEC && app.tryfolio.market.SecInsider.isRandomContact(s.secKontakt) &&
        gesundheit["sec"]?.let { it.inFolge > 0 && it.art == app.tryfolio.engine.Quellenbuendel.Fehler.GESPERRT && it.code == 403 } == true
    val status = (if (Quellenwahl.lacksConsent(q.schluessel)) T.t("freigabe") else sourceStateText(zustand, jetzt)) + if (sec403) "  " + T.t("sec403") else ""
    val zweck = T.t("q." + q.schluessel).ifEmpty { T.t("q.weitere") }
    val klick: () -> Unit = {
        if (eingabe) offen = !offen else if (q.schaltbar && !gesperrt) schalten(q, !an)
    }
    SourceRowView(
        name = q.displayOf(deutsch), zweck = zweck, status = status, zeichen = zeichen, farbe = farbe,
        statusWarnt = zustand is Quellenrang.Zustand.Ruht || gesperrt,
        schalter = if (q.schaltbar) an else null, schalterAktiv = !gesperrt && !ohneZugang,
        pfeil = if (eingabe) offen else null, onKlick = klick, onSchalter = { schalten(q, it) },
    )
    if (offen && eingabe) AccessField(state, q, s)
}

// Input below the row: the provider's key or contact address for the SEC, stored shortly after typing
@Composable
private fun AccessField(state: AppState, q: Quellenrang.Quelle, s: Settings) {
    // No screenshots while a field that takes a key is open
    app.tryfolio.plattform.ScreenshotProtection(s.screenshots != app.tryfolio.data.Bildschirmfotos.ERLAUBT)
    val uri = externalLinks()
    val name = q.name
    when (q.schluessel) {
        Quellenrang.Q.SEC -> ContactField(state, s.secKontakt)
        Quellenrang.Q.FINNHUB -> ApiKeyRow(state, Abrufkontingent.FINNHUB, s.keyFinnhub, name, "https://finnhub.io/register", uri)
        Quellenrang.Q.ALPHAVANTAGE -> ApiKeyRow(state, Abrufkontingent.ALPHAVANTAGE, s.keyAlphaVantage, name, "https://www.alphavantage.co/support/#api-key", uri)
        Quellenrang.Q.MASSIVE -> ApiKeyRow(state, Abrufkontingent.MASSIVE, s.keyMassive, name, app.tryfolio.market.MassiveKurse.SEITE, uri)
        Quellenrang.Q.TIINGO -> ApiKeyRow(state, Abrufkontingent.TIINGO, s.keyTiingo, name, app.tryfolio.market.TiingoKurse.ANMELDUNG, uri)
        Quellenrang.Q.TWELVE -> ApiKeyRow(state, Abrufkontingent.TWELVEDATA, s.keyTwelveData, name, app.tryfolio.market.TwelveDataKurse.ANMELDUNG, uri)
    }
}

@Composable
private fun ApiKeyRow(state: AppState, dienst: String, gespeichert: String, name: String, holen: String, uri: androidx.compose.ui.platform.UriHandler) {
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 8.dp)) {
        KeyField(gespeichert, S.zgKey) { state.setApiKey(dienst, it) }
        Text(
            S.zgGetKey(name), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri(holen) } }.padding(8.dp),
        )
    }
}

@Composable
private fun ContactField(state: AppState, gespeichert: String) {
    var eingabe by remember(gespeichert) { mutableStateOf(gespeichert) }
    val t = eingabe.trim()
    val gueltig = t.isEmpty() || app.tryfolio.market.SecInsider.identifierOf(t) != null
    LaunchedEffect(t) {
        if (t == gespeichert || !gueltig) return@LaunchedEffect
        delay(700)
        state.setApiKey(SEC_KONTAKT, t)
    }
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 8.dp)) {
        OutlinedTextField(
            value = eingabe, onValueChange = { eingabe = it.trim().take(120) }, label = { Text(S.zgSecFeld) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), shape = RoundedCornerShape(Radius.field),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (!gueltig) Text(
            S.zgSecUngueltig, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
    }
}

// Service with access on the Zugaenge page: state here, entry there
@Composable
private fun ServiceRow(id: String, s: Settings, oeffnen: (String) -> Unit) {
    val gesetzt = isServiceConfigured(id, s)
    val adresse = id == "polymarket" || id == "flex" || id == "erklaerer"
    ServiceRowView(
        T.t("d.$id.name"), T.t("d.$id.zweck"), T.t(if (gesetzt) "dienst.ja" else if (adresse) "dienst.nein.adresse" else "dienst.nein"), gesetzt,
    ) { oeffnen("zugaenge") }
}

@Composable
internal fun ServiceRowView(name: String, zweck: String, status: String, gesetzt: Boolean, onKlick: () -> Unit) {
    val signal = LocalSignal.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onKlick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrafficLightDot(if (gesetzt) AmpelZeichen.GUT else "", if (gesetzt) signal.up else signal.rand, Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Text(zweck, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// A row of the page without state: dot, name, purpose, status, arrow (if expandable) and switch (if switchable)
@Composable
internal fun SourceRowView(
    name: String, zweck: String, status: String, zeichen: String, farbe: androidx.compose.ui.graphics.Color, statusWarnt: Boolean,
    schalter: Boolean?, schalterAktiv: Boolean, pfeil: Boolean?, onKlick: () -> Unit, onSchalter: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onKlick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrafficLightDot(zeichen, farbe, Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Text(zweck, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(status, style = MaterialTheme.typography.bodySmall, color = if (statusWarnt) LocalSignal.current.warn else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (pfeil != null) ExpandArrow(pfeil, Modifier.padding(start = 12.dp))
        if (schalter != null) {
            Spacer(Modifier.width(12.dp))
            SourceSwitch(schalter, onSchalter, enabled = schalterAktiv, beschreibung = name)
        }
    }
}
