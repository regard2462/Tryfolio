package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.engine.Quellenbuendel
import app.tryfolio.engine.Quellenbuendel.Ampel
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenstand
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.i18n.QuellenrangTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Quellen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val DATENQUELLEN = "datenquellen"

// Datenquellen (seit 5.92): Ampel je Quelle mit letztem Erfolg, Hinweise und Stand des signierten Quellen-Buendels.
// Die Zaehler fuehrt Quellen.abfang bei jedem Abruf ueber MarketApi.
@Composable
fun DatenquellenScreen(state: app.tryfolio.AppState, onBack: () -> Unit, oeffnen: (String) -> Unit = {}) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberScrollState()
    val links = appLinks()
    val scope = rememberCoroutineScope()
    val gesundheit by Quellen.gesundheit.collectAsStateWithLifecycle()
    val gesehen by Quellen.gesehen.collectAsStateWithLifecycle()
    // Zeitangaben einmal je Minute frisch
    var jetzt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); jetzt = System.currentTimeMillis() } }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { liste.value == 0 }.verticalScroll(liste)) {
        ScreenHeader(S.dqTitel, null, onBack)

        // Hinweise aus dem Buendel, solange nicht ausgeblendet
        Quellen.aktiv.hinweise.filter { it.gilt(app.tryfolio.market.Aktualisierung.FASSUNG) && it.id !in gesehen }.forEach { h ->
            Column(
                Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
            ) {
                if (S.dqHinweisTitel(h).isNotBlank()) Text(S.dqHinweisTitel(h), style = MaterialTheme.typography.titleSmall)
                Text(S.dqHinweisText(h), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 4.dp)) {
                    if (h.link.isNotEmpty()) Text(
                        S.dqHinweisLink, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.textKlick(0.dp, 16.dp) { runCatching { links.openUri(h.link) } }.padding(vertical = 6.dp).padding(end = 16.dp),
                    )
                    Text(
                        S.dqAusblenden, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.textKlick(0.dp) { Quellen.hinweisGesehen(h.id) }.padding(vertical = 6.dp),
                    )
                }
            }
        }

        // [0.81] Hauptquelle abgeschaltet: deutlicher Hinweis oben
        val ausWahl by Quellenwahl.ausFlow.collectAsStateWithLifecycle()
        val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
        var yahooDialog by rememberSaveable { mutableStateOf(false) }
        if (Quellenrang.Q.YAHOO in ausWahl || Quellenwahl.vomBuendelGesperrt(Quellenrang.Q.YAHOO)) HauptquelleAusKarte(Quellenrang.Q.YAHOO in ausWahl) { yahooDialog = true }
        // Einschalten einer Quelle mit Zustimmungspflicht zeigt erst den Hinweis
        if (yahooDialog) Quellenrang.quelle(Quellenrang.Q.YAHOO)?.let { ZustimmungsDialog(it) { yahooDialog = false } }

        // Reihenfolge je Datenart fuer die gewaehlte Anlageklasse, danach die Schalter je Quelle
        // Oben alle Quellen nach Gruppen mit Schalter, Status und Zugang (QuellenGruppenListe), darunter die Reihenfolge
        QuellenGruppenListe(state, einstellungen, ausWahl, jetzt, oeffnen)
        YahooStromSchalter(state)
        ReihenfolgeAbschnitt(einstellungen, gesundheit, jetzt, ausWahl)

        // Bedeutung der Ampel hinter dem Info-Symbol am Kopf
        SectionHeaderMitInfo(S.dqQuellen, S.dqQuellen, S.dqEinleitung)
        // Genutzte Quellen zuerst, die mit Problemen oben; ungenutzte am Ende
        val reihe = remember(gesundheit, jetzt) {
            Quellenbuendel.ARTEN.map { a ->
                val aus = Quellen.aktiv.quelle(a.id).aus
                Triple(a.id, Quellenbuendel.gruppenAmpel(a.id, gesundheit, aus, jetzt), aus)
            }.sortedBy { (_, ampel, _) -> when (ampel) { Ampel.ROT -> 0; Ampel.GELB -> 1; Ampel.GRUEN -> 2; Ampel.GRAU -> 3 } }
        }
        reihe.forEachIndexed { zi, (id, ampel, aus) -> MitTrenner(zi > 0) { QuellenReihe(id, ampel, aus, gesundheit[id], jetzt) } }

        val inhalte by Quellen.inhalte.collectAsStateWithLifecycle()
        if (inhalte.isNotEmpty()) {
            SectionHeader(S.dqInhalteKopf)
            // Mehrere Kennungen mit demselben lesbaren Namen (die Engpaesse im Seehandel) stehen einmal, mit dem juengsten Stand
            inhalte.entries.groupBy { S.dqInhalt(it.key.removePrefix("risiko-")) }.toList().sortedBy { it.first }.forEach { (name, liste) ->
                val gueltig = liste.maxOf { it.value.gueltig }
                KeyValueRow(name, if (gueltig > 0) Fmt.relative(gueltig, jetzt) else S.dqNie)
            }
        }
        Column(Modifier.padding(horizontal = 8.dp)) {
            ActionLine(S.dqZuruecksetzen) { Quellen.zaehlerZuruecksetzen() }
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun QuellenReihe(id: String, ampel: Ampel, aus: Boolean, g: Quellenbuendel.Gesundheit?, jetzt: Long) {
    val farbe: Color = when (ampel) {
        Ampel.GRUEN -> LocalSignal.current.up
        Ampel.GELB -> LocalSignal.current.warn
        Ampel.ROT -> LocalSignal.current.down
        Ampel.GRAU -> LocalSignal.current.rand
    }
    val zeichen = when (ampel) {
        Ampel.GRUEN -> AmpelZeichen.GUT
        Ampel.GELB -> AmpelZeichen.ACHTUNG
        Ampel.ROT -> AmpelZeichen.KRITISCH
        Ampel.GRAU -> ""
    }
    val alle = Quellen.gesundheit.collectAsStateWithLifecycle().value
    val erfolg = g?.letzterErfolg?.takeIf { it > 0 }?.let { Fmt.relative(it, jetzt) }
    // Gruppe mit mehreren Betreibern: lehnt ein Host ab, nennt die Zeile ihn, auch wenn die anderen antworten
    val hostFehler = Quellenbuendel.hostKennungen(id).mapNotNull { alle[id + "@" + it] }.filter { it.inFolge > 0 }.maxByOrNull { it.letzterFehler }
    val zeile = when {
        aus -> S.dqAus
        g == null || ampel == Ampel.GRAU -> S.dqNie
        hostFehler != null && g.inFolge == 0 -> S.dqFehler(S.dqArt(hostFehler.art, hostFehler.code), erfolg)
        g.inFolge == 0 && g.umweg.isNotEmpty() -> S.dqUmweg(erfolg.orEmpty())
        g.inFolge == 0 -> S.dqAntwortet(erfolg.orEmpty())
        else -> S.dqFehler(S.dqArt(g.art, g.code), erfolg)
    }
    var offen by remember(id) { mutableStateOf(false) }
    val art = remember(id) { Quellenbuendel.ARTEN.firstOrNull { it.id == id } }
    Row(
        Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AmpelPunkt(zeichen, farbe, Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(S.dqName(id), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            PunktText(zeile)
        }
        if (art != null) AufklappPfeil(offen, Modifier.padding(start = 12.dp))
    }
    if (offen && art != null) QuellenVerzeichnis(art, alle, jetzt)
}

// Eingeklappter Teil je Quelle: Lizenz in Kurzform, Links zu den Bedingungen, Rueckfall bei Ausfall. Die Daten stehen
// zentral an der Quelldefinition (Quellenbuendel.ARTEN).
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun QuellenVerzeichnis(a: Quellenbuendel.Art, gesundheit: Map<String, Quellenbuendel.Gesundheit>, jetzt: Long) {
    val links = appLinks()
    val stil = MaterialTheme.typography.bodySmall
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(start = 50.dp, end = 20.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Gruppen mit mehreren Betreibern: Status je Host, Pause und Zaehler gelten nur fuer den Host, der ablehnt
        Quellenbuendel.hostKennungen(a.id).forEach { k ->
            Text(buildAnnotatedString {
                withStyle(SpanStyle(color = grau)) { append(k + ": ") }
                append(hostStatusText(a.id, k, gesundheit[a.id + "@" + k], jetzt))
            }, style = stil)
        }
        Text(buildAnnotatedString {
            withStyle(SpanStyle(color = grau)) { append(S.dqLizenzLabel + ": ") }
            append(S.dqLizenz(a.lizenz))
        }, style = stil)
        if (a.bedingungen.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text(S.dqBedingungenLabel + ":", style = stil, color = grau, modifier = Modifier.padding(vertical = 6.dp))
            a.bedingungen.forEach { url ->
                Text(
                    url.substringAfter("://").substringBefore('/').removePrefix("www."), style = stil, color = LocalSignal.current.link,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.textKlick(0.dp, 14.dp) { runCatching { links.openUri(url) } }.padding(vertical = 6.dp),
                )
            }
        }
        Text(buildAnnotatedString {
            withStyle(SpanStyle(color = grau)) { append(S.dqAusfallLabel + ": ") }
            // Yahoo: die tatsaechliche Rangfolge der Kurse (engine/Quellenrang) statt einer festen Liste
            append(if (a.id == "yahoo") S.dqAusfall(QuellenrangTexte.ersatzListe(), false) else S.dqAusfall(a.ersatz, a.ersatzSchluessel))
        }, style = stil)
    }
}

// ------------------------------------------------------------ Reihenfolge und Schalter (0.81)

private fun hatZugang(q: Quellenrang.Quelle, s: app.tryfolio.data.Settings): Boolean = when (q.schluessel) {
    Quellenrang.Q.FINNHUB -> s.keyFinnhub.isNotBlank()
    Quellenrang.Q.MASSIVE -> s.keyMassive.isNotBlank()
    Quellenrang.Q.TIINGO -> s.keyTiingo.isNotBlank()
    Quellenrang.Q.TWELVE -> s.keyTwelveData.isNotBlank()
    Quellenrang.Q.ALPHAVANTAGE -> s.keyAlphaVantage.isNotBlank()
    Quellenrang.Q.SEC -> s.secKontakt.isNotBlank()
    else -> true
}

// Quellen mit eigenem Eintrag im Buendel melden ihre Gesundheit dort; sonst zaehlt nur, was die Ketten eingetragen haben
private val EIGENER_EINTRAG = setOf(Quellenrang.Q.YAHOO, Quellenrang.Q.SEC, Quellenrang.Q.NASDAQ, Quellenrang.Q.EZB, Quellenrang.Q.COINGECKO)

// Status eines Hosts in einer Gruppe mit mehreren Betreibern: Pause, sonst Antwort oder letzter Fehler
internal fun hostStatusText(id: String, kennung: String, g: Quellenbuendel.Gesundheit?, jetzt: Long): String {
    val bis = app.tryfolio.market.AbrufAblage.gesperrtBis("q:$id@$kennung")
    if (bis > jetzt) return zustandText(Quellenrang.Zustand.Ruht(bis), jetzt)
    val erfolg = g?.letzterErfolg?.takeIf { it > 0 }?.let { Fmt.relative(it, jetzt) }
    return when {
        g == null || (g.erfolge == 0 && g.fehler == 0) -> S.dqNie
        g.inFolge == 0 && g.umweg.isNotEmpty() -> S.dqUmweg(erfolg.orEmpty())
        g.inFolge == 0 -> S.dqAntwortet(erfolg.orEmpty())
        else -> S.dqFehler(S.dqArt(g.art, g.code), erfolg)
    }
}

internal fun quellenZustand(
    q: Quellenrang.Quelle, art: Quellenrang.Datenart?, s: app.tryfolio.data.Settings, gesundheit: Map<String, Quellenbuendel.Gesundheit>, jetzt: Long,
): Quellenrang.Zustand {
    val eigene = if (art != null) Quellenstand.zuletzt(art, q.schluessel) else Quellenstand.zuletztIrgendwo(q.schluessel)
    val bund = if (q.schluessel in EIGENER_EINTRAG) q.artId?.let { gesundheit[it]?.letzterErfolg } ?: 0L else 0L
    // Pause je Host: in Gruppen mit mehreren Betreibern zaehlen nur die Hosts dieser Quelle
    val pause = q.artId?.let { id -> Quellenbuendel.sperrSchluesselFuer(id, q.hosts).maxOf { app.tryfolio.market.AbrufAblage.gesperrtBis(it) } } ?: 0L
    return Quellenrang.zustand(
        q, Quellenwahl.nutzerAus(q.schluessel), Quellenwahl.vomBuendelGesperrt(q.schluessel), hatZugang(q, s), pause, maxOf(eigene, bund), jetzt,
    )
}

internal fun zustandText(z: Quellenrang.Zustand, jetzt: Long): String =
    QuellenrangTexte.zustand(z, { ms -> Fmt.relative(jetzt - ms, jetzt) }, { t -> Fmt.time(t) })

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ReihenfolgeAbschnitt(s: app.tryfolio.data.Settings, gesundheit: Map<String, Quellenbuendel.Gesundheit>, jetzt: Long, ausWahl: Set<String>) {
    val klassen = Quellenrang.Klasse.values()
    var gewaehlt by rememberSaveable { mutableStateOf(0) }
    val klasse = klassen[gewaehlt.coerceIn(0, klassen.lastIndex)]
    SectionHeader(QuellenrangTexte.t("kopf"))
    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        klassen.forEachIndexed { i, k -> Chip(QuellenrangTexte.klasse(k), i == gewaehlt) { gewaehlt = i } }
    }
    Spacer(Modifier.height(8.dp))
    val arten = Quellenrang.Datenart.values().filter { Quellenrang.gilt(it, klasse) }
    if (arten.isEmpty()) Text(
        QuellenrangTexte.t("keine", QuellenrangTexte.klasse(klasse)), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
    arten.forEachIndexed { zi, art -> MitTrenner(zi > 0) { ReihenfolgeZeile(art, klasse, s, gesundheit, jetzt, ausWahl) } }
}

@Composable
private fun ReihenfolgeZeile(art: Quellenrang.Datenart, klasse: Quellenrang.Klasse, s: app.tryfolio.data.Settings, gesundheit: Map<String, Quellenbuendel.Gesundheit>, jetzt: Long, ausWahl: Set<String>) {
    var offen by rememberSaveable(art.name) { mutableStateOf(false) }
    val stufen = remember(art, klasse) { Quellenrang.rangfolge(art, klasse) }
    val deutsch = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
    Row(Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(QuellenrangTexte.datenart(art), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            // Kernaussage zuerst: die Hauptquelle und wie viele Ersatzquellen dahinter stehen
            // Abgeschaltete Quellen zaehlen nicht: die erste gefragte Quelle steht vorn, die abgeschalteten dahinter genannt
            val (hauptKey, rest) = remember(stufen, ausWahl) { app.tryfolio.engine.Runde11.hauptUndRest(stufen.map { it.quelle }) { app.tryfolio.engine.Quellenwahl.erlaubt(it) } }
            val haupt = hauptKey?.let { Quellenrang.name(it, deutsch) }.orEmpty()
            val ausNamen = remember(stufen, ausWahl) { stufen.map { it.quelle }.filter { !app.tryfolio.engine.Quellenwahl.erlaubt(it) }.map { Quellenrang.name(it, deutsch) } }
            Text(
                (if (rest > 0) "$haupt + $rest" else haupt) +
                    (if (ausNamen.isNotEmpty()) "  " + app.tryfolio.i18n.Runde11Texte.t("reihe.aus", app.tryfolio.i18n.Runde11Texte.liste(ausNamen, deutsch)) else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AufklappPfeil(offen, Modifier.padding(start = 12.dp))
    }
    if (offen) Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        stufen.forEachIndexed { i, st ->
            val q = Quellenrang.quelle(st.quelle)
            val zustand = q?.let { quellenZustand(it, art, s, gesundheit, jetzt) }
            val farbe = when (zustand) {
                is Quellenrang.Zustand.Ruht, Quellenrang.Zustand.AusNutzer, Quellenrang.Zustand.AusBuendel -> LocalSignal.current.warn
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(verticalAlignment = Alignment.Top) {
                Text("${i + 1}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(22.dp))
                Column(Modifier.weight(1f)) {
                    val abgeschaltet = zustand is Quellenrang.Zustand.AusNutzer || zustand is Quellenrang.Zustand.AusBuendel
                    Text(
                        Quellenrang.name(st.quelle, deutsch), style = MaterialTheme.typography.bodyMedium,
                        textDecoration = if (abgeschaltet) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                        color = if (abgeschaltet) MaterialTheme.colorScheme.onSurfaceVariant else androidx.compose.ui.graphics.Color.Unspecified,
                    )
                    val bed = QuellenrangTexte.bedingung(st.bedingung)
                    val stand = zustand?.let { zustandText(it, jetzt) }.orEmpty()
                    if (bed.isNotEmpty()) Text(bed, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (stand.isNotEmpty()) Text(stand, style = MaterialTheme.typography.bodySmall, color = farbe)
                }
            }
        }
    }
}

// Hauptquelle aus: Hinweis oben auf der Seite; der Nutzer kann sie hier wieder einschalten, eine Sperre des Buendels nicht
@Composable
private fun HauptquelleAusKarte(vomNutzer: Boolean, einschalten: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Text(QuellenrangTexte.t("haupt.aus.titel"), style = MaterialTheme.typography.titleSmall, color = LocalSignal.current.warn)
        Text(QuellenrangTexte.t("haupt.aus.text"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        if (vomNutzer) Text(
            QuellenrangTexte.t("haupt.aus.an"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.textKlick(0.dp) { einschalten() }.padding(top = 8.dp, bottom = 4.dp),
        )
    }
}

// Alter der App: nach 12 und nach 24 Monaten ohne neuere Fassung ein einmaliger Hinweis (je Stufe und Fassung), auch ohne
// Antwort von GitHub. aktiv: false, wenn der Nutzer den Update-Hinweis ausgeschaltet hat.
@Composable
fun AppAlterDialog(aktiv: Boolean) {
    val gesehen by Quellen.gesehen.collectAsStateWithLifecycle()
    val links = appLinks()
    val monate = remember { app.tryfolio.market.Aktualisierung.alterMonate(app.tryfolio.engine.Uhr.jetzt()) }
    val stufe = app.tryfolio.market.Aktualisierung.alterStufe(monate)
    if (!aktiv || stufe == 0) return
    val id = "app-alter-$stufe-${app.tryfolio.market.Aktualisierung.FASSUNG}"
    if (id in gesehen) return
    AlertDialog(
        onDismissRequest = { Quellen.hinweisGesehen(id) },
        title = { Text(S.altTitel(monate)) },
        text = { Text(S.altText) },
        confirmButton = { TextButton(onClick = { Quellen.hinweisGesehen(id) }) { Text(S.dqVerstanden) } },
        dismissButton = {
            TextButton(onClick = { runCatching { links.openUri(Quellen.link("releases", "https://github.com/regard2462/Tryfolio/releases")) }; Quellen.hinweisGesehen(id) }) { Text(S.dqHinweisLink) }
        },
    )
}

// Dringende Hinweise des Quellen-Buendels als Dialog, einmal je Hinweis.
@Composable
fun QuellenHinweisDialog() {
    val gesehen by Quellen.gesehen.collectAsStateWithLifecycle()
    val links = appLinks()
    val h = remember(gesehen) { Quellen.aktiv.hinweise.firstOrNull { it.dringend && it.gilt(app.tryfolio.market.Aktualisierung.FASSUNG) && it.id !in gesehen } } ?: return
    AlertDialog(
        onDismissRequest = { Quellen.hinweisGesehen(h.id) },
        title = { Text(S.dqHinweisTitel(h)) },
        text = { Text(S.dqHinweisText(h)) },
        confirmButton = { TextButton(onClick = { Quellen.hinweisGesehen(h.id) }) { Text(S.dqVerstanden) } },
        dismissButton = if (h.link.isEmpty()) null else {
            { TextButton(onClick = { runCatching { links.openUri(h.link) }; Quellen.hinweisGesehen(h.id) }) { Text(S.dqHinweisLink) } }
        },
    )
}
