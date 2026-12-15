package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.KonfliktWiki
import app.tryfolio.engine.Konflikte
import app.tryfolio.engine.Sanktionen
import app.tryfolio.engine.Spannungen
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Konflikte084Texte
import app.tryfolio.i18n.S
import app.tryfolio.konfliktWikiBekannt
import app.tryfolio.konfliktLink
import app.tryfolio.konfliktWikiLive
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ohneAbbruch
import kotlinx.coroutines.launch

// [Engpaesse] Spannungsgebiete in der Weltlage: Berichtsdichte der letzten sieben Tage gegen die Wochen davor (GDELT), Blatt
// mit Konflikten (UCDP), Sanktionen, Werten und Schlagzeilen. Geladen wird erst, wenn der Abschnitt aufgeklappt ist.
@Composable
internal fun SpannungsAbschnitt(state: AppState, onOpen: (String) -> Unit) {
    var offen by rememberSaveable { mutableStateOf(false) }
    var werte by remember { mutableStateOf<Map<String, Spannungen.Wert>>(emptyMap()) }
    var fertig by remember { mutableStateOf(false) }
    var gewaehlt by rememberSaveable { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    val deutsch = I18n.locale.language == "de"
    var wikiStand by remember { mutableStateOf(state.konfliktWikiBekannt(deutsch)) }
    var ucdpStand by remember { mutableStateOf<Konflikte.Stand?>(null) }
    var karte by remember { mutableStateOf(state.globusKarteBekannt()) }
    // Im Hintergrund geladen (gespeicherter Stand zuerst), damit die höchsten Gebiete schon zugeklappt zu sehen sind
    LaunchedEffect(Unit) {
        fertig = false
        // GDELT erlaubt eine Anfrage je fuenf Sekunden: Gebiet fuer Gebiet, jedes erscheint, sobald es da ist
        for (g in Spannungen.GEBIETE) ohneAbbruch { state.spannungWert(g) }.getOrNull()?.let { werte = werte + (g.id to it) }
        fertig = true
    }
    LaunchedEffect(deutsch) {
        if (karte == null) karte = ohneAbbruch { state.globusKarte() }.getOrNull()
        if (ucdpStand == null) ucdpStand = ohneAbbruch { state.risikoKonflikte() }.getOrNull()
        ohneAbbruch { state.konfliktWikiLive(deutsch) }.getOrNull()?.let { wikiStand = it }
    }
    Row(
        Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                S.spTitel, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f, fill = false)
                    .textKlick(0.dp, role = androidx.compose.ui.semantics.Role.Button) { info = S.spTitel to S.spErklaerung },
            )
        }
        AufklappPfeil(offen)
    }
    // Zugeklappt die drei höchsten Gebiete mit Faktor, aufgeklappt alle
    val sortiert = Spannungen.sortiert(werte.values.toList())
    // Balken im Verhaeltnis zum hoechsten Faktor (mindestens 3x), Marke bei 1x (wie in den Wochen davor)
    val skala = (sortiert.maxOfOrNull { it.faktor } ?: 1.0).coerceAtLeast(3.0)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        for (w in if (offen) sortiert else sortiert.take(3)) {
            // Warnfarbe ab derselben Schwelle wie in der Lage
            val hoch = w.faktor >= app.tryfolio.engine.Lagebild.SPANNUNG_HOCH
            LageBalkenZeile(
                S.spName(w.id), Fmt.num(w.faktor, 1) + "×", (w.faktor / skala).coerceIn(0.0, 1.0),
                if (hoch) LocalSignal.current.warn else Kategorie.blau, { gewaehlt = w.id }, marke = 1.0 / skala,
            )
        }
    }
    if (!offen && werte.isNotEmpty()) { } else if (!fertig) Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    else if (werte.isEmpty()) Text(app.tryfolio.i18n.Runde7dTexte.t("sp.leer"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    val weitereWiki = remember(wikiStand, ucdpStand, karte) {
        wikiStand?.let { KonfliktWiki.abgleichen(it.eintraege, ucdpStand, karte) }.orEmpty()
    }
    if (offen && weitereWiki.isNotEmpty() && wikiStand != null) {
        WeitereKonflikteKarte(weitereWiki, wikiStand!!.listeUrl, Modifier.padding(top = 8.dp), state = state)
    }
    gewaehlt?.let { id -> SpannungsBlatt(state, id, werte[id], onOpen) { gewaehlt = null } }
    info?.let { (titel, text) -> MarktInfoBlatt(titel, text) { info = null } }
}

private class SpannungsDaten(
    val karte: GlobusKarte?,
    val konflikte: Konflikte.Stand?,
    val sanktionen: Sanktionen.Liste?,
    val meldungen: List<app.tryfolio.engine.LaenderZusatz.Meldung>,
)

// Blatt zu einem Spannungsgebiet fuer andere Seiten (Lage): holt den Wert des Gebiets selbst (zwischengespeichert) und oeffnet das Blatt.
@Composable
internal fun SpannungsBlattOeffnen(state: AppState, id: String, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    var wert by remember { mutableStateOf<Spannungen.Wert?>(null) }
    LaunchedEffect(id) {
        Spannungen.GEBIETE.firstOrNull { it.id == id }?.let { g -> wert = ohneAbbruch { state.spannungWert(g) }.getOrNull() }
    }
    SpannungsBlatt(state, id, wert, onOpen, onDismiss)
}

// Nach dem geoeffneten Wert oder dem Wirkungsnetz steht das Blatt wieder da
@Composable
private fun SpannungsBlatt(state: AppState, id: String, wert: Spannungen.Wert?, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    WiederkehrBlatt("spannung-" + id) { w -> SpannungsBlattInnen(state, id, wert, { s -> w.verlassen(); onOpen(s) }, onDismiss) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpannungsBlattInnen(state: AppState, id: String, wert: Spannungen.Wert?, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    val g = Spannungen.gebiet(id) ?: return
    val deutsch = I18n.locale.language == "de"
    var daten by remember(id) { mutableStateOf<SpannungsDaten?>(null) }
    var info by remember(id) { mutableStateOf<Pair<String, String>?>(null) }
    var konfliktDetail by remember(id) { mutableStateOf<Pair<String, List<Konflikte.Konflikt>>?>(null) }
    var artikel by remember(id) { mutableStateOf<MarketApi.NewsItem?>(null) }
    // Gibt der Nutzer die Zustimmung zu Google News, laden die Schlagzeilen gleich nach
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsState()
    val quelleAus = app.tryfolio.engine.QuelleLeer.googleNewsAus().also { ausWahl.size }
    LaunchedEffect(id, quelleAus) {
        val k = ohneAbbruch { state.globusKarte() }.getOrNull()
        val c = ohneAbbruch { state.risikoKonflikte() }.getOrNull()
        val s = ohneAbbruch { state.risikoSanktionenListe() }.getOrNull()
        daten = SpannungsDaten(k, c, s, emptyList())
        val m = ohneAbbruch { state.engpassMeldungen("sp$id", S.spSuche(id)) }.getOrDefault(emptyList())
        daten = SpannungsDaten(k, c, s, m)
    }
    val d = daten
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(S.spName(id), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(horizontal = 20.dp))
            if (wert != null) {
                Text(
                    S.spGegenDavor(Fmt.num(wert.faktor, 1) + "×"), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp), maxLines = 1, softWrap = false,
                )
                KeyValueRow(S.spFaktor, Fmt.num(wert.faktor, 1) + "×", onClick = { info = S.spFaktor to S.spFaktorInfo })
                KeyValueRow(S.spArtikel, Fmt.num(wert.artikel.toDouble(), 0), onClick = { info = S.spArtikel to S.spArtikelInfo })
                Text(
                    S.engStand(Fmt.date(wert.bis * 86_400_000L + 43_200_000L)), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            // Konflikte der beteiligten Staaten (gebuendelte Daten von UCDP)
            val c = d?.konflikte
            val karte = d?.karte
            var konflikteGezeigt = false
            if (c != null && karte != null) {
                val zeilen = g.laender.mapNotNull { a3 -> karte.nachA3(a3)?.let { l -> Konflikte.fuer(c, l).takeIf { it.isNotEmpty() }?.let { l to it } } }
                if (zeilen.isNotEmpty()) {
                    konflikteGezeigt = true
                    AbschnittKopf(S.spKonflikte(c.jahr))
                    for ((l, liste) in zeilen) {
                        val name = l.name(deutsch)
                        KeyValueRow(name, S.spKonfliktAnzahl(liste.size), onClick = { konfliktDetail = name to liste })
                    }
                }
            }
            val gprGezeigt = GprLaender(g.laender, karte, deutsch)
            SanktionsZeilen(g.laender, karte, d?.sanktionen) { info = it }
            if (g.werte.isNotEmpty()) {
                AbschnittKopf(S.engWerte)
                WerteListe(g.werte, onOpen)
            }
            NavRow(S.wnTitel, S.abhWirkungUnter) { onOpen(WIRKUNG_PRAEFIX + "spannung:" + id) }
            SchlagzeilenListe(d?.meldungen.orEmpty(), onOpen) { artikel = it }
            QuellenAnhang(
                listOfNotNull(
                    QuelleLink("GDELT", "https://www.gdeltproject.org").takeIf { wert != null },
                    QuelleLink("UCDP (CC BY 4.0)", "https://ucdp.uu.se").takeIf { konflikteGezeigt },
                    QuelleLink("Geopolitical Risk Index (CC BY), Caldara und Iacoviello", "https://www.matteoiacoviello.com/gpr.htm").takeIf { gprGezeigt },
                ),
                Modifier.padding(top = 8.dp),
            )
        }
    }
    info?.let { (titel, text) -> MarktInfoBlatt(titel, text) { info = null } }
    konfliktDetail?.let { (landName, liste) -> SpannungsKonfliktBlatt(state, landName, liste, deutsch) { konfliktDetail = null } }
    artikel?.let { NewsSheet(it, onDismiss = { artikel = null }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpannungsKonfliktBlatt(state: AppState, landName: String, liste: List<Konflikte.Konflikt>, deutsch: Boolean, onDismiss: () -> Unit) {
    val uri = appLinks()
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text(landName, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            for (k in liste) {
                val zeile = S.spKonfliktZeile(Konflikte.seite(k.seiteA, deutsch), Konflikte.seite(k.seiteB, deutsch), k.stufe)
                val schluessel = k.seiteA + "|" + k.seiteB
                Text(zeile, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    Konflikte084Texte.t("link.artikel"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable(role = Role.Button) { scope.launch { runCatching { uri.openUri(state.konfliktLink(schluessel, deutsch)) } } }
                        .padding(top = 2.dp, bottom = 10.dp),
                )
            }
            Text(S.spKonfliktInfo, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
