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

// Alle Datenquellen auf einer Seite, nach Gruppen: Name, Zweck, Status, Schalter oder Freigabe, Schluessel dort, wo einer
// gebraucht wird. Dienste mit Zugang, die in keiner Rangfolge stehen, tragen ihren Eintrag auf der Seite Zugaenge; hier zeigt
// die Zeile den Stand und fuehrt dorthin. Die Quellen kommen aus Quellenrang.alleQuellen() (je Ausgabe der App).

// Wie viele schaltbare Quellen laufen (ohne die, denen Schluessel oder Kontakt fehlt) und wie viele es gibt
internal fun quellenAktivZahl(s: Settings, aus: Set<String>, gesundheit: Map<String, app.tryfolio.engine.Quellenbuendel.Gesundheit>, jetzt: Long): Pair<Int, Int> {
    val alle = Quellenrang.alleQuellen().filter { it.schaltbar }
    val an = alle.count { q ->
        q.schluessel !in aus && !Quellenwahl.vomBuendelGesperrt(q.schluessel) && quellenZustand(q, null, s, gesundheit, jetzt).let {
            it !is Quellenrang.Zustand.KeinSchluessel && it !is Quellenrang.Zustand.KeinKontakt
        }
    }
    return an to alle.size
}

// Ob ein Dienst mit eigenem Zugang einen Eintrag hat (Schluessel, Adresse oder Zugangsdaten)
internal fun dienstGesetzt(id: String, s: Settings): Boolean = when (id) {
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
internal fun QuellenGruppenListe(state: AppState, s: Settings, aus: Set<String>, jetzt: Long, oeffnen: (String) -> Unit) {
    val deutsch = I18n.lang == Lang.DE
    val gesundheit by Quellen.gesundheit.collectAsStateWithLifecycle()
    val zugestimmt by Quellenwahl.zugestimmtFlow.collectAsStateWithLifecycle()
    zugestimmt.size
    val quellen = remember { Quellenrang.alleQuellen() }
    var zustimmen by remember { mutableStateOf<Quellenrang.Quelle?>(null) }
    val schalten = { q: Quellenrang.Quelle, an: Boolean -> if (an && q.zustimmung) zustimmen = q else state.datenquelleSchalten(q.schluessel, an) }
    zustimmen?.let { q -> ZustimmungsDialog(q) { zustimmen = null } }

    val (anZahl, gesamt) = quellenAktivZahl(s, aus, gesundheit, jetzt)
    Text(
        T.t("anzahl", anZahl.toString(), gesamt.toString()), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
    )

    for (g in QuellenGruppen.Gruppe.values()) {
        val qs = quellen.filter { QuellenGruppen.gruppe(it.schluessel) == g }
        val ds = QuellenGruppen.DIENSTE.filter { it.gruppe == g }
        if (qs.isEmpty() && ds.isEmpty()) continue
        SectionHeader(T.t("gruppe." + g.name.lowercase()))
        qs.forEachIndexed { i, q ->
            MitTrenner(i > 0) { QuelleZeile(state, q, s, aus, gesundheit, jetzt, deutsch, schalten) }
        }
        ds.forEachIndexed { i, d ->
            MitTrenner(qs.isNotEmpty() || i > 0) { DienstZeile(d.id, s, oeffnen) }
        }
    }
}

@Composable
private fun QuelleZeile(
    state: AppState, q: Quellenrang.Quelle, s: Settings, aus: Set<String>,
    gesundheit: Map<String, app.tryfolio.engine.Quellenbuendel.Gesundheit>, jetzt: Long, deutsch: Boolean,
    schalten: (Quellenrang.Quelle, Boolean) -> Unit,
) {
    val gesperrt = Quellenwahl.vomBuendelGesperrt(q.schluessel)
    val zustand = quellenZustand(q, null, s, gesundheit, jetzt)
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
    // SEC mit der erzeugten Zufallsadresse und 403: der Hinweis steht in der Statuszeile der Quelle
    val sec403 = q.schluessel == Quellenrang.Q.SEC && app.tryfolio.market.SecInsider.istZufallsKontakt(s.secKontakt) &&
        gesundheit["sec"]?.let { it.inFolge > 0 && it.art == app.tryfolio.engine.Quellenbuendel.Fehler.GESPERRT && it.code == 403 } == true
    val status = (if (Quellenwahl.ohneZustimmung(q.schluessel)) T.t("freigabe") else zustandText(zustand, jetzt)) + if (sec403) " · " + T.t("sec403") else ""
    val zweck = T.t("q." + q.schluessel).ifEmpty { T.t("q.weitere") }
    val klick: () -> Unit = {
        if (eingabe) offen = !offen else if (q.schaltbar && !gesperrt) schalten(q, !an)
    }
    QuellenZeileAnsicht(
        name = q.anzeige(deutsch), zweck = zweck, status = status, zeichen = zeichen, farbe = farbe,
        statusWarnt = zustand is Quellenrang.Zustand.Ruht || gesperrt,
        schalter = if (q.schaltbar) an else null, schalterAktiv = !gesperrt && !ohneZugang,
        pfeil = if (eingabe) offen else null, onKlick = klick, onSchalter = { schalten(q, it) },
    )
    if (offen && eingabe) ZugangsFeld(state, q, s)
}

// Eingabe unter der Zeile: Schluessel des Anbieters oder Kontaktadresse fuer die SEC, gespeichert kurz nach dem Tippen
@Composable
private fun ZugangsFeld(state: AppState, q: Quellenrang.Quelle, s: Settings) {
    // Keine Bildschirmfotos, solange ein Feld offen ist, in das ein Schluessel gehoert
    app.tryfolio.plattform.Bildschutz(s.screenshots != app.tryfolio.data.Bildschirmfotos.ERLAUBT)
    val uri = externeLinks()
    val name = q.name
    when (q.schluessel) {
        Quellenrang.Q.SEC -> KontaktFeld(state, s.secKontakt)
        Quellenrang.Q.FINNHUB -> SchluesselZeile(state, Abrufkontingent.FINNHUB, s.keyFinnhub, name, "https://finnhub.io/register", uri)
        Quellenrang.Q.ALPHAVANTAGE -> SchluesselZeile(state, Abrufkontingent.ALPHAVANTAGE, s.keyAlphaVantage, name, "https://www.alphavantage.co/support/#api-key", uri)
        Quellenrang.Q.MASSIVE -> SchluesselZeile(state, Abrufkontingent.MASSIVE, s.keyMassive, name, app.tryfolio.market.MassiveKurse.SEITE, uri)
        Quellenrang.Q.TIINGO -> SchluesselZeile(state, Abrufkontingent.TIINGO, s.keyTiingo, name, app.tryfolio.market.TiingoKurse.ANMELDUNG, uri)
        Quellenrang.Q.TWELVE -> SchluesselZeile(state, Abrufkontingent.TWELVEDATA, s.keyTwelveData, name, app.tryfolio.market.TwelveDataKurse.ANMELDUNG, uri)
    }
}

@Composable
private fun SchluesselZeile(state: AppState, dienst: String, gespeichert: String, name: String, holen: String, uri: androidx.compose.ui.platform.UriHandler) {
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 8.dp)) {
        SchluesselFeld(gespeichert, S.zgKey) { state.schluesselSetzen(dienst, it) }
        Text(
            S.zgGetKey(name), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textKlick(8.dp) { runCatching { uri.openUri(holen) } }.padding(8.dp),
        )
    }
}

@Composable
private fun KontaktFeld(state: AppState, gespeichert: String) {
    var eingabe by remember(gespeichert) { mutableStateOf(gespeichert) }
    val t = eingabe.trim()
    val gueltig = t.isEmpty() || app.tryfolio.market.SecInsider.kennung(t) != null
    LaunchedEffect(t) {
        if (t == gespeichert || !gueltig) return@LaunchedEffect
        delay(700)
        state.schluesselSetzen(SEC_KONTAKT, t)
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

// Dienst mit Zugang auf der Seite Zugaenge: Stand hier, Eintrag dort
@Composable
private fun DienstZeile(id: String, s: Settings, oeffnen: (String) -> Unit) {
    val gesetzt = dienstGesetzt(id, s)
    val adresse = id == "polymarket" || id == "flex" || id == "erklaerer"
    DienstZeileAnsicht(
        T.t("d.$id.name"), T.t("d.$id.zweck"), T.t(if (gesetzt) "dienst.ja" else if (adresse) "dienst.nein.adresse" else "dienst.nein"), gesetzt,
    ) { oeffnen("zugaenge") }
}

@Composable
internal fun DienstZeileAnsicht(name: String, zweck: String, status: String, gesetzt: Boolean, onKlick: () -> Unit) {
    val signal = LocalSignal.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onKlick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AmpelPunkt(if (gesetzt) AmpelZeichen.GUT else "", if (gesetzt) signal.up else signal.rand, Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Text(zweck, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// Eine Zeile der Seite ohne Zustand: Punkt, Name, Zweck, Status, Pfeil (falls aufklappbar) und Schalter (falls schaltbar)
@Composable
internal fun QuellenZeileAnsicht(
    name: String, zweck: String, status: String, zeichen: String, farbe: androidx.compose.ui.graphics.Color, statusWarnt: Boolean,
    schalter: Boolean?, schalterAktiv: Boolean, pfeil: Boolean?, onKlick: () -> Unit, onSchalter: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onKlick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AmpelPunkt(zeichen, farbe, Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Text(zweck, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(status, style = MaterialTheme.typography.bodySmall, color = if (statusWarnt) LocalSignal.current.warn else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (pfeil != null) AufklappPfeil(pfeil, Modifier.padding(start = 12.dp))
        if (schalter != null) {
            Spacer(Modifier.width(12.dp))
            QuellenSwitch(schalter, onSchalter, enabled = schalterAktiv, beschreibung = name)
        }
    }
}
