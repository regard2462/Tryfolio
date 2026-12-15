package app.tryfolio.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.produceState
import app.tryfolio.engine.NachrichtEinordnung
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.engine.Lesemodus
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Rss
import app.tryfolio.market.Sonderleser
import app.tryfolio.plattform.ArtikelLeser
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.WebBaustein
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Nachricht in der App lesen: Schlagzeile, Datum, Quelle und den aus der Artikelseite herausgeloesten Text.
// Nur bei amtlichen Stellen, Notenbanken und Wikipedia (Rss.automatischLesen) liest die App eine Seite automatisch mit
// (Lesemodus.automatisch), laedt sie unsichtbar im Hintergrund und wird nur mit „Originalseite anzeigen“ sichtbar. Ausgelesen wird dann schon waehrend des Ladens und jede halbe Sekunde, damit
// Werbung und Nachladeteile nicht abgewartet werden muessen.
// Klappt es auch nach dem Laden nicht, etwa wegen einer Einwilligungsseite, erscheint ein Hinweis.
// ArtikelLeser liest auf Android in der Web-Ansicht, unter Windows und Linux direkt aus dem HTML.
// Pressemitteilungen der EU-Kommission kommen ueber deren Schnittstelle (Sonderleser.eu). Bleibt eine Seite ohne
// Text, wird das verlinkte Dokument gelesen (Sonderleser.dokument), sonst auch ein kurzer Text gezeigt.
// Lesemodus: Die Originalseite fuellt das ganze Blatt, darueber bleibt nur eine schmale Leiste. „Nur Text
// anzeigen“ erscheint nach dem Laden fuer alle Quellen. Liegt noch kein Text vor, liest der Tipp nur den sichtbaren
// Text aus der schon geladenen Seite, ohne neuen Abruf. Alle Seiten ausser der Positivliste (Zeitungen, Sender, Agenturen,
// Portale, eigene Feeds, unbekannte Rechner) liest die App nur auf diesen Tipp. Ohne Web-Ansicht liest die App den Text
// erst auf den Tipp „Nur Text anzeigen“.
// MarketWatch oeffnet am Rechner im Fenster des eingebetteten Browsers (WebBaustein); „Nur Text anzeigen“ liest nach dem
// Laden auf Tipp aus dieser Seite.
// Seiten aus Rss.keinLesemodus (5.95) liest die App nie aus: kein Text-Knopf und kein
// Auslesen; zu sehen bleibt die Originalseite im eingebetteten Browser.
// Seiten aus Rss.nurSchlagzeile (0.84) laedt die App gar nicht: nur Schlagzeile, Quelle, Zeit und „Im Browser oeffnen“.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsSheet(
    item: MarketApi.NewsItem,
    onDismiss: () -> Unit,
    actionsTop: Boolean = false,
    wikipedia: Boolean = false,
    // Vorhandener Text steht sofort da, die Seite laedt erst auf Wunsch.
    text: List<String>? = null,
    // Der vorhandene Text kommt noch.
    textLaedt: Boolean = false,
    // Hinweis statt „kein Text“.
    ohneText: String? = null,
    // Unter dem Text.
    fuss: (@Composable () -> Unit)? = null,
    // Kuerzel, die die Schlagzeile schon traegt, und der Weg zur Wertpapierseite (ohne ihn keine Reihe).
    symbole: List<String> = emptyList(),
    onOpenSymbol: ((String) -> Unit)? = null,
    // Wert, auf dessen Seite das Blatt liegt; er steht nicht in der Reihe.
    ohneSymbol: String? = null,
) {
    // Im Browser oeffnen geht immer nach draussen, auch wenn die App Links selbst zeigt (AppLinks)
    val uriHandler = externeLinks()
    var paragraphs by remember(item.link, text) { mutableStateOf(text.orEmpty()) }
    // Kurzer Text, der waehrend des Ladens nicht reicht, am Ende aber besser ist als keiner.
    var kurz by remember(item.link) { mutableStateOf<List<String>>(emptyList()) }
    val scope = rememberCoroutineScope()
    // Hintergrund der Textansicht (Weiss, Papier, Grau, Schwarz); Standard folgt dem Design der App
    var leseArt by remember { mutableStateOf(app.tryfolio.engine.LeseHintergrundHaken.wahl) }
    val ueberSchnittstelle = remember(item.link, text) { text == null && Sonderleser.euAdresse(item.link) != null }
    // 0.84: Seiten aus Rss.nurSchlagzeile zeigen nur Schlagzeile, Quelle, Zeit und „Im Browser oeffnen“, ohne Anriss und ohne Seite
    val nurLink = remember(item.link, item.source) { Rss.nurSchlagzeile(item.link, item.source) }
    // 5.95: Bei Seiten aus Rss.keinLesemodus bleibt jeder Ausleseversuch aus (keinText)
    val keinText = remember(item.link, item.source) { nurLink || Rss.keinLesemodus(item.link, item.source) }
    // MarketWatch-Artikel oeffnen am Rechner im Fenster des eingebetteten Browsers (WebBaustein).
    val mitBaustein = remember(item.link, text, item.source) { text == null && !keinText && WebBaustein.noetig(item.link) }
    val seiteZuerst = remember(item.link, text, wikipedia) {
        text == null && item.link.startsWith("http") && !wikipedia && !ueberSchnittstelle && !mitBaustein && !nurLink && !Rss.textErlaubt(item.link)
    }
    // Automatisch gelesen wird nur bei der Positivliste (Rss.automatischLesen); sonst erst auf Tipp
    val lesemodus = remember(item.link, item.source) { Lesemodus.automatisch(item.link, item.source) }
    // Ohne Web-Ansicht: der Tipp „Nur Text anzeigen“ hat das Lesen gestartet
    var tippGelesen by remember(item.link) { mutableStateOf(false) }
    val liesAuto = !keinText && (lesemodus || tippGelesen)
    var showOriginal by remember(item.link) { mutableStateOf(seiteZuerst && Plattform.webAnsicht) }
    // Ohne Web-Ansicht liest die App den Text erst, wenn er gewuenscht ist
    var textGewollt by remember(item.link) { mutableStateOf(!seiteZuerst || Plattform.webAnsicht) }
    // Ohne Adresse oder Lesemodus gibt es nichts zu lesen
    var loading by remember(item.link, textLaedt) { mutableStateOf((text == null && item.link.startsWith("http") && lesemodus && textGewollt) || textLaedt) }
    var bausteinDa by remember { mutableStateOf(WebBaustein.installiert) }
    var bausteinFortschritt by remember { mutableStateOf<Float?>(null) }
    var bausteinFehler by remember { mutableStateOf(false) }
    // Artikelfenster am Rechner: offen und fertig geladen.
    var imFenster by remember(item.link) { mutableStateOf(false) }
    var fensterGeladen by remember(item.link) { mutableStateOf(false) }
    // Lesemodus auf Tipp: Ladezustand der Seite, laufende und fertige Auslese des sichtbaren Textes.
    var geladen by remember(item.link) { mutableStateOf(false) }
    var leseAnfrage by remember(item.link) { mutableStateOf(0) }
    var liest by remember(item.link) { mutableStateOf(false) }
    var gelesen by remember(item.link) { mutableStateOf(false) }
    // Abgewiesene Seite: Status ab 400, 0 bei Ladefehler; eine neue Navigation setzt ihn zurueck.
    var fehler by remember(item.link) { mutableStateOf<Int?>(null) }
    // Der Text der Einwilligungsseite von Google ist nie ein Artikel: statt seiner steht ein Hinweis mit dem Weg in den Browser
    val einwilligung = remember(paragraphs) { Lesemodus.einwilligung(paragraphs) }
    // Die Seite zeigt eine Bot-Pruefung statt des Artikels: nur melden, nie umgehen
    var bot by remember(item.link) { mutableStateOf(false) }
    val hasText = paragraphs.isNotEmpty() && !einwilligung
    LaunchedEffect(einwilligung) { if (einwilligung) { showOriginal = false; loading = false; liest = false } }
    // Bei Wikipedia laedt in der App die mobile Seite, der Browser bekommt die Adresse des Artikels.
    val ladeAdresse = remember(item.link, wikipedia) { if (wikipedia) mobileWikipedia(item.link) else item.link }
    // Google News leitet oft auf die Zustimmungsseite von Google: nach 12 Sekunden ohne Text endet der Ladezustand mit einem Hinweis
    var haengt by remember(item.link) { mutableStateOf(false) }
    LaunchedEffect(item.link) {
        if (!Lesemodus.zwischenseite(ladeAdresse)) return@LaunchedEffect
        delay(12_000)
        if (paragraphs.isEmpty() && text == null) { haengt = true; loading = false; liest = false }
    }
    // Zustimmungsseite von Google: die Web-Ansicht wird ausgeblendet, Hinweis und Knopf stehen in voller Breite untereinander
    val zustimmung = (einwilligung || haengt || bot) && !hasText
    LaunchedEffect(haengt) { if (haengt && !hasText) showOriginal = false }
    val textScroll = rememberScrollState()
    // Erwaehnte Aktien aus Titel, Anriss und gelesenem Text; die Suche laeuft abseits der Oberflaeche.
    val erwaehnt by produceState(emptyList<Pair<String, String>>(), item.title, item.summary, paragraphs, symbole, onOpenSymbol == null) {
        value = if (onOpenSymbol == null) emptyList() else withContext(Dispatchers.Default) {
            NachrichtEinordnung.erwaehnt(listOf(item.title, item.summary) + paragraphs, katalogPaare, symbole).filter { it.first != ohneSymbol }
        }
    }
    // Die Web-Ansicht gibt ihr Scrollen nicht an das Blatt weiter (ArtikelLeser), deshalb darf das Blatt auch bei
    // sichtbarer Originalseite per Zug an der Leiste schliessen.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Erst uebernehmen, wenn es genug Text ist und mehr als zuvor.
    fun aufnehmen(list: List<String>) {
        if (text != null || fehler != null) return
        if (Lesemodus.botPruefung(list)) { bot = true; loading = false; return }
        if (list.size >= 2 && list.sumOf { it.length } > 300 && list.size > paragraphs.size) {
            paragraphs = list
            loading = false
        } else if (list.sumOf { it.length } > kurz.sumOf { it.length }) {
            kurz = list.filter { it.length >= 40 }
        }
    }

    // Seite fertig, aber zu wenig Text: verlinktes Dokument lesen, sonst den kurzen Text zeigen.
    fun seiteFertig() {
        if (paragraphs.isNotEmpty() || text != null || !liesAuto || fehler != null) { loading = false; return }
        scope.launch {
            // Auf der Zwischenseite von Google steht kein Artikel der Zeitung.
            val doku = if (Lesemodus.zwischenseite(ladeAdresse)) null
                else runCatching { Sonderleser.dokument(ladeAdresse) }.getOrNull()
            if (paragraphs.isEmpty()) paragraphs = doku ?: kurz.takeIf { l -> l.sumOf { it.length } >= 80 }.orEmpty()
            loading = false
        }
    }

    // Am Rechner oeffnet ein MarketWatch-Artikel im Fenster; gelesen wird nur auf Tipp.
    LaunchedEffect(item.link, mitBaustein, bausteinDa) {
        if (!mitBaustein) return@LaunchedEffect
        loading = false
        if (!bausteinDa) return@LaunchedEffect
        imFenster = runCatching { WebBaustein.artikelOeffnen(item.link, item.title) }.getOrDefault(false)
    }
    // Ladezustand des Fensters fuer den Knopf „Nur Text anzeigen“
    LaunchedEffect(item.link, imFenster) {
        if (!imFenster) return@LaunchedEffect
        while (true) {
            fensterGeladen = WebBaustein.artikelGeladen
            // Fenster geschlossen: der Knopf „Seite im Fenster oeffnen“ oeffnet es wieder
            if (!WebBaustein.artikelOffen) { imFenster = false; fensterGeladen = false; break }
            delay(500)
        }
    }

    LaunchedEffect(item.link, ueberSchnittstelle) {
        if (!ueberSchnittstelle) return@LaunchedEffect
        val eu = runCatching { Sonderleser.eu(item.link) }.getOrNull()
        if (eu != null) { paragraphs = eu; loading = false } else seiteFertig()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Griff immer, auch ueber der ladenden Originalseite: die Web-Ansicht faengt das Wischen ab, am Griff schliesst das Blatt
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        // Lesemodus-Knopf und Im Browser oeffnen, in der Leiste und bei den Aktionen gleich.
        val knoepfe: @Composable () -> Unit = {
            // Abgewiesene Seite ohne Text: nichts zu lesen, kein Umschalten
            val knopfArt = if (nurLink || (fehler != null && !hasText)) Lesemodus.Knopf.KEINER
                else Lesemodus.knopf(Plattform.webAnsicht, item.link.startsWith("http"), showOriginal, geladen, hasText, lesemodus, loading, liest, gelesen, erlaubt = !keinText)
            when (knopfArt) {
                Lesemodus.Knopf.NUR_TEXT -> {
                    Text(
                        S.showText, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.textKlick(0.dp) {
                            if (Lesemodus.ausSeiteLesen(hasText, geladen)) { liest = true; leseAnfrage++ } else showOriginal = false
                        }.padding(vertical = 8.dp),
                    )
                    Spacer(Modifier.padding(horizontal = 10.dp))
                }
                Lesemodus.Knopf.ORIGINAL -> {
                    Text(
                        S.showOriginal, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.textKlick(0.dp) { showOriginal = true }.padding(vertical = 8.dp),
                    )
                    Spacer(Modifier.padding(horizontal = 10.dp))
                }
                Lesemodus.Knopf.LAEDT -> {
                    // Die Seite ist zu sehen, der Text wird noch gelesen
                    Text(S.articleLoading, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                    Spacer(Modifier.padding(horizontal = 10.dp))
                }
                Lesemodus.Knopf.KEINER -> {}
            }
            if (!Plattform.webAnsicht && !keinText && seiteZuerst && !textGewollt && (wikipedia || lesemodus)) {
                Text(
                    S.showText, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                    modifier = Modifier.textKlick(0.dp) { tippGelesen = true; textGewollt = true; loading = true }.padding(vertical = 8.dp),
                )
                Spacer(Modifier.padding(horizontal = 10.dp))
            }
            val nurBrowserDesktop = !Plattform.webAnsicht && !wikipedia && !lesemodus && !ueberSchnittstelle && !mitBaustein
            if (item.link.startsWith("http") && !(zustimmung && !showOriginal)) Text(
                S.openInBrowser, style = MaterialTheme.typography.labelMedium,
                color = if (nurBrowserDesktop) LocalSignal.current.link else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.textKlick(0.dp) { runCatching { uriHandler.openUri(item.link) } }.padding(vertical = 8.dp),
            )
        }
        // Schmale Leiste ueber der Originalseite: Quelle und Titel (bricht um), Schliessen, darunter die Knoepfe.
        val leiste: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp)) {
                // Quelle ueber dem Titel, der Titel in voller Breite neben dem Schliessen
                if (item.source.isNotBlank() && item.source != item.title) {
                    Text(item.source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall.schlagzeile(), modifier = Modifier.weight(1f))
                    IconButton(onClick = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }) {
                        Icon(Icons.Filled.Close, contentDescription = S.close)
                    }
                }
                Row { knoepfe() }
                // Erwaehnte Aktien auch ueber der Originalseite: eine Zeile zum Wischen, Logo und Name
                if (erwaehnt.isNotEmpty() && onOpenSymbol != null) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        erwaehnt.forEach { (s, n) ->
                            Row(
                                Modifier.textKlick(0.dp, 14.dp) { onOpenSymbol(s) }.padding(end = 14.dp).padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                InstrumentLogo(s, n, 22)
                                Spacer(Modifier.width(6.dp))
                                Text(n, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
        // Unten bei Nachrichten, sonst gleich unter der Ueberschrift.
        val aktionen: @Composable () -> Unit = {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) { knoepfe() }
        }
        Column(Modifier.fillMaxWidth().then(if (showOriginal) Modifier.fillMaxHeight() else Modifier)) {
            if (showOriginal) leiste()
            if (!showOriginal) LeseTheme(if (hasText) leseArt else app.tryfolio.engine.LeseHintergrund.Art.STANDARD) { Column(
                Modifier.fillMaxWidth().weight(1f, fill = false)
                    .then(if (hasText && leseArt != app.tryfolio.engine.LeseHintergrund.Art.STANDARD) Modifier.background(androidx.compose.ui.graphics.Color(leseArt.grund)) else Modifier)
                    .verticalScroll(textScroll).rollstandHalten(textScroll).padding(bottom = 30.dp),
            ) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(item.title, style = MaterialTheme.typography.headlineMedium.schlagzeile(), lineHeight = 32.sp)
                    Spacer(Modifier.height(10.dp))
                    if (item.published > 0) Text(Fmt.weekdayDateTime(item.published), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.source.isNotBlank()) Text(S.newsSource(item.source), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (hasText) LeseHintergrundWahl(leseArt) { leseArt = it; app.tryfolio.engine.LeseHintergrundHaken.speichern(it) }
                if (actionsTop) aktionen()
                Column(Modifier.padding(horizontal = 20.dp)) {
                    if (!nurLink && item.summary.isNotBlank() && paragraphs.none { it.contains(item.summary.take(40)) }) {
                        Spacer(Modifier.height(14.dp))
                        MitBlende(item.summaryGekuerzt, klein = false) {
                            StichpunktText("• " + item.summary, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp), color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    if (loading && !hasText && !showOriginal && textGewollt) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurface, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        Text(S.articleLoading, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (hasText && !showOriginal) {
                        Spacer(Modifier.height(12.dp))
                        paragraphs.forEach { p ->
                            Text(p, style = MaterialTheme.typography.bodyLarge, lineHeight = 26.sp, modifier = Modifier.padding(vertical = 8.dp))
                        }
                    }
                    // Eingebetteter Browser fehlt: einmal laden.
                    if (mitBaustein && !bausteinDa && !hasText) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            if (bausteinFehler) S.webBausteinFehler else S.webBausteinAngebot(WebBaustein.groesseMb),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val f = bausteinFortschritt
                        if (f == null) {
                            Text(
                                S.webBausteinLaden, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                                modifier = Modifier.textKlick(0.dp) {
                                    bausteinFortschritt = 0f
                                    bausteinFehler = false
                                    scope.launch {
                                        val ok = WebBaustein.installieren { bausteinFortschritt = it }
                                        bausteinFortschritt = null
                                        if (ok) bausteinDa = true else bausteinFehler = true
                                    }
                                }.padding(vertical = 10.dp),
                            )
                        } else {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurface,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                            Text(S.webBausteinLaedt(Fmt.pct(f * 100.0, 0)), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        }
                    } else if (mitBaustein && !hasText) {
                        Spacer(Modifier.height(14.dp))
                        if (gelesen || imFenster) Text(if (gelesen) S.webBausteinLeer else S.webBausteinImFenster, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (liest) Text(S.articleLoading, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 10.dp))
                            else if (fensterGeladen) Text(
                                S.showText, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                                modifier = Modifier.textKlick(0.dp) {
                                    liest = true
                                    scope.launch {
                                        val l = runCatching { WebBaustein.artikelText() }.getOrNull()
                                        if (!l.isNullOrEmpty()) paragraphs = l
                                        if (l != null) gelesen = true
                                        liest = false
                                    }
                                }.padding(vertical = 10.dp),
                            )
                            if (liest || fensterGeladen) Spacer(Modifier.padding(horizontal = 10.dp))
                            Text(
                                S.webBausteinFenster, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                                modifier = Modifier.textKlick(0.dp) {
                                    scope.launch { imFenster = runCatching { WebBaustein.artikelOeffnen(item.link, item.title) }.getOrDefault(false) }
                                }.padding(vertical = 10.dp),
                            )
                        }
                    } else if ((einwilligung || haengt || bot) && !hasText && !showOriginal) {
                        Spacer(Modifier.height(14.dp))
                        Text(if (bot) app.tryfolio.i18n.Nachrichten0812Texte.t("bot.meldung") else app.tryfolio.i18n.Runde7dTexte.t("news.zustimmung"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (item.link.startsWith("http")) Text(
                            S.openInBrowser, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                            modifier = Modifier.textKlick(0.dp) { runCatching { uriHandler.openUri(item.link) } }.padding(vertical = 10.dp),
                        )
                    } else if (gelesen && !hasText && !showOriginal) {
                        Spacer(Modifier.height(14.dp))
                        Text(S.lesemodusLeer, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (!nurLink && !loading && !hasText && !showOriginal && (textGewollt || keinText || Plattform.webAnsicht || !seiteZuerst)) {
                        Spacer(Modifier.height(14.dp))
                        val f = fehler
                        if (f != null) SeitenFehlerZeilen(f)
                        else Text(ohneText ?: if (!keinText) S.articleNoText else S.newsOhneLesemodus, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // MarketWatch zeigt ohne Abo nur den Anfang; der Text ist das, was die Seite im Fenster zeigt.
                    if (mitBaustein && hasText && !showOriginal && paragraphs.sumOf { it.length } < 4000) {
                        Spacer(Modifier.height(12.dp))
                        Text(S.webBausteinNurAnfang, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (fuss != null && !showOriginal) {
                        Spacer(Modifier.height(12.dp))
                        fuss()
                    }
                    if (erwaehnt.isNotEmpty() && !showOriginal && onOpenSymbol != null) {
                        Spacer(Modifier.height(18.dp))
                        ZeilenTitel(S.nwErwaehnt)
                        // Je Aktie eine Zeile mit Logo und ganzem Namen, damit kein Name abgeschnitten wird
                        Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            erwaehnt.forEach { (s, n) ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).clickable { onOpenSymbol(s) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    InstrumentLogo(s, n, 32)
                                    Spacer(Modifier.width(12.dp))
                                    NamenText(n, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
                if (!actionsTop) aktionen()
            } }
            // Die Web-Ansicht bleibt an derselben Stelle der Komposition, damit die Seite beim Umschalten nicht neu laedt.
            Box(if (showOriginal) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth().height(1.dp).graphicsLayer { alpha = 0f }) {
                // Mit vorhandenem Text laedt die Seite erst, wenn sie gezeigt werden soll.
                if (!nurLink && item.link.startsWith("http") && ((text == null && !ueberSchnittstelle && !mitBaustein && textGewollt) || showOriginal)) {
                    val f = fehler
                    ArtikelLeser(
                        adresse = ladeAdresse,
                        wikipedia = wikipedia,
                        auslesen = text == null && !ueberSchnittstelle && liesAuto,
                        // Bei abgewiesener Seite tritt der ruhige Zustand an die Stelle der Ansicht; sie laedt nicht neu.
                        modifier = if (f != null) Modifier.size(0.dp) else Modifier.fillMaxSize(),
                        textDa = { paragraphs.size >= 2 && !loading },
                        onAbsaetze = { aufnehmen(it) },
                        onEnde = { seiteFertig() },
                        onGeladen = { geladen = it; if (!it) { liest = false; fehler = null } },
                        onFehler = { fehler = it; loading = false; liest = false },
                        leseAnfrage = leseAnfrage,
                        onLesemodus = { l ->
                            if (Lesemodus.botPruefung(l)) bot = true
                            else if (paragraphs.isEmpty() && l.isNotEmpty() && fehler == null) paragraphs = l
                            liest = false
                            gelesen = true
                            loading = false
                            showOriginal = false
                        },
                    )
                    if (f != null && showOriginal) SeiteAbgewiesen(
                        f, item.summary,
                        if (item.link.startsWith("http")) { { runCatching { uriHandler.openUri(item.link) } } } else null,
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    )
                }
            }
        }
    }
}

// Katalog als (Kuerzel, Name), einmal gebaut; die Liste bleibt dieselbe, damit NachrichtEinordnung ihre Muster behaelt.
private val katalogPaare: List<Pair<String, String>> by lazy { app.tryfolio.market.Catalog.get().aktien.map { it.s to it.n } }

// de.wikipedia.org wird zu de.m.wikipedia.org.
internal fun mobileWikipedia(url: String): String =
    url.replaceFirst(Regex("^(https?://[a-z]{2,3})\\.wikipedia\\.org/"), "$1.m.wikipedia.org/")
