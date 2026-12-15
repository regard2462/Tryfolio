package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.FINDER_DETAILS
import app.tryfolio.FINDER_REGIONEN
import app.tryfolio.FinderBilanzSpeicher
import app.tryfolio.FinderEtfLauf
import app.tryfolio.FinderLauf
import app.tryfolio.RadarSpeicher
import app.tryfolio.finderAktienIm
import app.tryfolio.finderAlarmeLesen
import app.tryfolio.finderAlarmUmschalten
import app.tryfolio.finderAlarmePruefen
import app.tryfolio.finderOhneAntwortKuerzlich
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.Aktienfinder.Kennzahl
import app.tryfolio.engine.FinderEtf
import app.tryfolio.engine.FinderExport
import app.tryfolio.engine.FinderScores
import app.tryfolio.engine.FinderRueckblick
import app.tryfolio.engine.FinderVorlagen
import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.Radar
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.market.Catalog
import app.tryfolio.market.Region
import app.tryfolio.plattform.horizontalScrollMaus
import app.tryfolio.plattform.mausWischen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import app.tryfolio.i18n.I18n
import kotlin.math.roundToInt

// Route des Aktienfinders (Kachel der Startseite); in Analytics steht er als Werkzeug.
const val AKTIENFINDER_ROUTE = "aktienfinder"

// Universen: alle Aktien, USA, die Laender und Regionen nach Land und die Indizes, deren
// Zusammensetzung der Katalog vollstaendig hat.
internal val UNIVERSEN = listOf(
    "ALLE", "USA", "EUROPA", "DEUTSCHLAND", "GROSSBRITANNIEN", "SCHWEIZ", "JAPAN", "KANADA", "ASIEN", "SCHWELLEN",
    "SP500", "NDX", "DJIA", "DAX", "MDAX", "SDAX", "TECDAX", "ESTX50", "FTSE100", "CAC40", "SMI",
    "AEX", "IBEX35", "FTSEMIB", "ATX", "OMXS30", "OMXC25", "OMXH25", "OBX", "NIKKEI225",
)

internal fun universumName(code: String): String = when {
    code in FINDER_REGIONEN -> S.dfUniversumName(code)
    FinderEtf.istEtf(code) -> app.tryfolio.i18n.FinderEtfTexte.t("chip", FinderEtfLauf.stand(code)?.name ?: FinderEtf.symbolVon(code).orEmpty())
    else -> Catalog.indexName(code)
}

// [0.83] Bei weniger als 20 Treffern die tatsaechliche Zahl nennen statt "Top 20" (Text-Keys in Runde24Texte bleiben unveraendert).
internal fun finderWatchlistText(vorlage: String, treffer: Int): String {
    val n = minOf(20, treffer).coerceAtLeast(1)
    return if (n == 20) vorlage else vorlage.replaceFirst("20", n.toString())
}

// Vorhandene Kennzahlen, nach denen die Sortierung zusaetzlich waehlbar ist (Verschuldung aufsteigend, die uebrigen absteigend).
private val FINDER_KENNZAHL_SORT = listOf(Feld.ROE, Feld.FCF_RENDITE, Feld.JAHR, Feld.GEWINN_FUENF, Feld.NETTOKASSE, Feld.INSIDER, Feld.VERSCHULDUNG, Feld.GEWINNRENDITE)

// Wahl im Aktienfinder; bleibt erhalten, solange die App laeuft.
private object FinderWahl {
    var universum by mutableStateOf("ALLE")
    val gewichte = mutableStateMapOf<Bereich, Float>()
    var filter by mutableStateOf(Aktienfinder.Filter())
    var radar by mutableStateOf(false)
    // [0.77] Weg neben Liste und Radar: 1 Branchen, 2 Vorschlagsdepot, seit 0.78 3 Kursmuster, 4 Quadrant
    var weg by mutableIntStateOf(0)
    var nurGespraech by mutableStateOf(false)
    var sortierung by mutableStateOf<Aktienfinder.Sortierung>(Aktienfinder.Sortierung.Gesamt)
    // Grundmenge Bestaende eines ETFs (null: Katalog); universum traegt dann den Code ETF:Kuerzel
    var etf by mutableStateOf<FinderEtf.Etf?>(null)
    // Grundmenge ETF-Produkte (ui/EtfProdukteUi.kt): die ETFs selbst statt der Aktien
    var produkte by mutableStateOf(false)
}

// [Wischen] Zuletzt geladener Stand je Markt, damit ein schon gesehener Markt beim Wischen sofort steht (ohne Ladebalken und
// ohne neuen Abruf). FinderLauf haelt nur einen Markt; hier liegen die anderen. Frisch bleibt ein Stand so lange wie der Sammelabruf.
private object FinderSeiten {
    class Stand(val daten: List<Aktienfinder.Daten>, val stand: Long)
    val staende = HashMap<String, Stand>()
    // Gezeigte Zeilen je Markt, damit die Liste beim Zurueckwischen nicht auf 20 springt
    val zeigen = HashMap<String, Int>()
    // [0.84] Gezeigte Reihenfolge je Markt: beim Zurueckwischen steht die Liste wie verlassen und ordnet sich nicht mit den
    // inzwischen nachgeladenen Bilanzdaten neu (das tut sie am Ende des Ladens oder auf "Neu ordnen")
    val ordnungen = HashMap<String, List<String>>()
    var wiederher: String? = null
    const val FRISCH_MS = 30 * 60_000L
    fun frisch(s: Stand, jetzt: Long) = s.stand > 0 && jetzt - s.stand < FRISCH_MS
}

// Aus der Liste „Glocken“ in den Aktienfinder: Markt, Vorlage und Grenzen des Alarms, Ansicht Liste.
internal fun finderAlarmOeffnen(a: app.tryfolio.FinderAlarm) {
    // [0.88] Alarm auf einen gespeicherten Filter: die ganze gespeicherte Auswahl
    a.filter?.let { fd ->
        FinderWahl.universum = a.universum
        finderFilterUebernehmen(fd)
        FinderWahl.radar = false
        FinderWahl.weg = 0
        return
    }
    val v = FinderVorlagen.vorlage(a.vorlage) ?: return
    FinderWahl.universum = a.universum
    FinderWahl.filter = Aktienfinder.Filter(grenzen = app.tryfolio.finderAlarmGrenzen(v, a), vorlage = v.id, land = if (v.nurUs) "US" else null)
    FinderWahl.radar = false
    FinderWahl.weg = 0
}

// [0.88] Gespeicherte Auswahl in die Oberflaeche: Filter, Sortierung und Gewichte (nur die abweichenden)
private fun finderFilterUebernehmen(fd: app.tryfolio.FinderFilterDaten) {
    FinderWahl.filter = app.tryfolio.FinderFilterUmsetzung.filter(fd)
    FinderWahl.sortierung = app.tryfolio.FinderFilterUmsetzung.sortierung(fd)
    FinderWahl.gewichte.clear()
    app.tryfolio.FinderFilterUmsetzung.gewichte(fd).forEach { (b, x) -> if (x != b.gewicht.toDouble()) FinderWahl.gewichte[b] = x.toFloat() }
}

// Von Kachel oder altem Radar-Weg in den Aktienfinder mit Radar-Ansicht (5.93).
internal fun finderRadarOeffnen() { FinderWahl.radar = true }

// Von der Wertpapierseite eines ETFs oder aus der Auswahl im Finder: Grundmenge sind die Bestaende dieses ETFs, Liste nach Punktzahl.
internal fun finderEtfOeffnen(symbol: String, name: String) {
    val e = FinderEtf.waehlen(FinderWahl.universum, FinderWahl.etf, symbol, name)
    FinderWahl.etf = e
    FinderWahl.universum = FinderEtf.code(e.symbol)
    FinderWahl.filter = Aktienfinder.Filter()
    FinderWahl.sortierung = Aktienfinder.Sortierung.Gesamt
    FinderWahl.nurGespraech = false
    FinderWahl.radar = false
    FinderWahl.weg = 0
}

// Laedt den zuletzt gewaehlten Markt neu, aus der Sammelstelle „Selbst anstossen“; startet wie „Aktien einordnen“.
internal fun finderAnstossen(state: AppState) {
    val katalog = Catalog.loaded() ?: return
    val u = FinderLauf.zustand.value.universum ?: FinderWahl.universum
    val aktien = finderAktienIm(u, katalog)
    // Eine ETF-Grundmenge ohne geladenen Bestand (nach einem Neustart) ist leer: dann nichts anstossen
    if (aktien.isEmpty()) return
    FinderWahl.universum = u
    val gewichte = Bereich.entries.associateWith { (FinderWahl.gewichte[it] ?: it.gewicht.toFloat()).toDouble() }
    FinderLauf.starten(state, u, aktien, gewichte)
}

// Aktienfinder als eigene Seite.
@Composable
fun AktienfinderScreen(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberScrollState()
    // Die Urteile der Liste („niedrig bewertet“, Analystennote) stehen auf vielen Bildschirmen: der Hinweis bleibt als feste Zeile am unteren Rand
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.weight(1f).fillMaxWidth().sheetDismiss(dismiss) { liste.value == 0 }.verticalScroll(liste)) {
            ScreenHeader(S.afTitel, null, onBack)
            AktienfinderInhalt(state, onOpen, oeffnen)
            Spacer(Modifier.height(40.dp))
        }
        Text(
            app.tryfolio.i18n.Korrektur081Texte.t("keine"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(horizontal = 20.dp, vertical = 6.dp),
        )
    }
}

// Inhalt des Aktienfinders, auch als Werkzeug in Analytics: Markt waehlen, einordnen, filtern und sortieren, je Aktie
// Punkte und Gruende; Gewichte, Erklaerung und Nachbilden darunter.
@Composable
internal fun AktienfinderInhalt(state: AppState, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    katalogBereit()
    val w = FinderWahl
    val scope = rememberCoroutineScope()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Zustand des Hintergrund-Auftrags: nur was zum gewaehlten Markt gehoert, wird angezeigt
    val lauf by FinderLauf.zustand.collectAsState()
    val meins = lauf.universum == w.universum
    // Grundmenge Bestaende eines ETFs: Stand der Bestandsliste und Anteil je Wert (FinderEtfLauf)
    val etf = w.etf
    val etfLage by FinderEtfLauf.zustand.collectAsState()
    val etfFertig = if (etf != null) FinderEtfLauf.stand(w.universum) else null
    val etfAnteile = etfFertig?.abbildung?.anteile
    val etfPhase = etfLage?.takeIf { etf != null && it.symbol == etf.symbol }?.phase
    val etfLaedt = etf != null && etfFertig == null && etfPhase != FinderEtfLauf.Phase.KEINER
    val etfKeiner = etf != null && etfFertig == null && etfPhase == FinderEtfLauf.Phase.KEINER
    val rohDaten = if (meins) lauf.daten else emptyList()
    val daten = remember(rohDaten, etfAnteile) { if (etfAnteile == null) rohDaten else rohDaten.map { it.copy(etfAnteil = etfAnteile[it.symbol]) } }
    val stand = if (meins) lauf.stand else 0L
    val laedt = if (meins) lauf.laedt else null
    val details = if (meins) lauf.details else null
    val bilanzAktiv = meins && lauf.bilanzAktiv
    // [0.75] Der letzte Lauf bekam keine Antwort: Hinweis mit Knopf, der Stand bleibt der vorherige
    val ohneAntwort = meins && lauf.ohneAntwort
    val bilanzNeu = lauf.bilanzNeu
    var offen by remember { mutableStateOf<String?>(null) }
    var zeigen by remember { mutableIntStateOf(20) }
    var gewichteOffen by remember { mutableStateOf(false) }
    var nachbilden by rememberBlattOffen("AktienfinderScreen:nachbilden#1")
    // Reihenfolge halten und neu ordnen, solange Bilanzdaten eintreffen
    var halten by remember { mutableStateOf(false) }
    var neuOrdnen by remember { mutableIntStateOf(0) }
    // Stand des Radars (5.93): kennzeichnet Werte im Gespraech und fuellt die Radar-Ansicht
    var radarStand by remember { mutableStateOf(RadarSpeicher.stand) }
    val gespraech = remember(radarStand) { radarStand?.treffer?.filter { Radar.imGespraech(it) }?.map { it.symbol }?.toSet().orEmpty() }
    val gewichte = Bereich.entries.associateWith { (w.gewichte[it] ?: it.gewicht.toFloat()).toDouble() }
    // Ergebnis mit den Daten, aus denen es gerechnet ist; neu gerechnet wird im Hintergrund
    val gerechnet by produceState(emptyList<Aktienfinder.Daten>() to emptyList<Aktienfinder.Ergebnis>(), daten, gewichte) {
        val d = daten
        value = d to withContext(Dispatchers.Default) { Aktienfinder.bewerten(d, gewichte) }
    }
    val ergebnisse = gerechnet.second
    val aktuell = gerechnet.first === daten
    // [0.78] Mit dem Pruefergebnis je Wert: Regeln ueber den ganzen Markt lassen sich spaeter nicht am einzelnen Wert nachpruefen
    val geprueft = remember(ergebnisse, w.filter, w.sortierung) {
        Aktienfinder.auswahlGeprueft(ergebnisse, w.filter, w.sortierung, regionVon = { Region.ofCountry(it) })
    }
    // [0.83] Kandidaten (inkl. Pruefung.OFFEN) nur fuer die Nachlade-Warteschlange; Trefferliste/Zaehler/Watchlist zeigen nur sicher gepruefte Treffer
    val kandidaten = remember(geprueft, w.nurGespraech, gespraech) {
        geprueft.liste.let { l -> if (w.nurGespraech) l.filter { it.symbol in gespraech } else l }
    }
    val sortiert = remember(geprueft, w.nurGespraech, gespraech) {
        geprueft.treffer.let { l -> if (w.nurGespraech) l.filter { it.symbol in gespraech } else l }
    }
    // Solange Bilanzdaten eintreffen, die Reihenfolge halten; am Ende freigeben (ist eine Aktie aufgeklappt, erst auf Tipp).
    // Die Reihenfolge bleibt auch nach dem Lauf stehen, bis der Nutzer „Neu ordnen“ tippt oder Filter, Sortierung oder Markt ändert
    LaunchedEffect(bilanzAktiv) { if (bilanzAktiv) halten = true }
    // Solange Bilanzdaten eintreffen, bleibt die Reihenfolge stehen; neu geordnet wird bei jeder Wahl des Nutzers,
    // auf Tipp und am Ende des Durchlaufs (ist dann eine Aktie aufgeklappt, erst auf Tipp).
    val ordnung = remember(w.filter, w.sortierung, gewichte, neuOrdnen, w.universum, w.nurGespraech) {
        arrayOfNulls<List<String>>(1).also { a ->
            if (FinderSeiten.wiederher == w.universum) a[0] = FinderSeiten.ordnungen[w.universum]
            FinderSeiten.wiederher = null
        }
    }
    // Zuletzt gezeigte Reihenfolge: Sie wird festgehalten, wenn der Bilanzlauf beginnt, nicht erst die danach neu berechnete
    val zuletzt = remember(w.filter, w.sortierung, gewichte, neuOrdnen, w.universum, w.nurGespraech) { arrayOfNulls<List<String>>(1) }
    // Die gezeigte Reihenfolge bleibt stehen, sobald die Liste einmal da ist: neue Punktzahlen aktualisieren die Zeilen, ordnen sie aber nicht um.
    // Neu geordnet wird bei „Neu ordnen“ und bei jeder Wahl des Nutzers (Filter, Sortierung, Markt). Herausfallende Werte entfallen, neue stehen unten.
    val auswahl = remember(sortiert, ordnung, aktuell) {
        val alt = ordnung[0] ?: zuletzt[0]
        val l = if (alt != null) Aktienfinder.ordnungHalten(sortiert, alt) else sortiert
        // Mit veralteten Ergebnissen (gleich nach dem Marktwechsel) bleibt die gemerkte Reihenfolge unberuehrt
        if (aktuell) { val ids = l.map { it.symbol }; ordnung[0] = ids; zuletzt[0] = ids } else ordnung[0] = alt
        l
    }

    // [0.76] Treffer als CSV: nur Werte, die alle eingeschalteten Grenzen sicher erfuellen
    var csvMeldung by remember { mutableStateOf<String?>(null) }
    val csvSpeichern = app.tryfolio.plattform.rememberSpeichern(
        inhalt = {
            val t = FinderExport.treffer(auswahl, geprueft.pruefung)
            val deutsch = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
            // Einheit je Spalte (Boersenwerte stehen in Euro), Stand der Datei, nur Spalten mit genug Werten (ausser den gewaehlten Grenzen)
            fun einheit(f: FinderVorlagen.Feld): String = when {
                f == FinderVorlagen.Feld.LEER -> if (deutsch) "% des Streubesitzes" else "% of float"
                f == FinderVorlagen.Feld.DIVIDENDE -> if (deutsch) "% Rendite" else "% yield"
                f == FinderVorlagen.Feld.VERSCHULDUNG -> if (deutsch) "Fremd- zu Eigenkapital" else "debt to equity"
                else -> when (f.einheit) {
                    FinderVorlagen.Einheit.EURO -> "EUR"
                    FinderVorlagen.Einheit.PROZENT -> "%"
                    FinderVorlagen.Einheit.FAKTOR -> "x"
                    FinderVorlagen.Einheit.PUNKTE -> if (deutsch) "Punkte" else "points"
                    FinderVorlagen.Einheit.STUECK -> if (deutsch) "Stück" else "shares"
                    FinderVorlagen.Einheit.TAGE -> if (deutsch) "Tage" else "days"
                    else -> ""
                }
            }
            FinderExport.csv(
                t, FinderExport.felder(w.filter.grenzen), S.afCsvSpalten,
                deutsch = deutsch, branche = { b -> if (b.isBlank()) b else S.industryName(b) }, einheit = ::einheit,
                pflicht = w.filter.grenzen.map { it.feld }.toSet(), stand = java.time.LocalDate.now().toString(),
                standKopf = if (deutsch) "Stand" else "As of", bom = deutsch,
            ) { S.afFeld(it.name) }
        },
        mime = "text/csv",
    ) { text, ok -> csvMeldung = if (ok) S.afCsvFertig(text.lineSequence().count { it.isNotBlank() } - 1) else S.exportFailed }

    // Vorlagen (5.94): Werte, die die Grenzen des Sammelabrufs bestehen, aber noch auf Profil oder Tageskurse warten.
    // Erst die Tageskurse (20 Werte je Abfrage), das Profil nur fuer Werte, die danach noch passen. Drei Runden laufen
    // von selbst, weitere auf Tipp.
    // Die Waage als Score zieht dieselben Abrufe nach sich wie das Feld Waage (Profil)
    val sortFeld = (w.sortierung as? Aktienfinder.Sortierung.NachFeld)?.feld
        ?: FinderVorlagen.Feld.WAAGE.takeIf { (w.sortierung as? Aktienfinder.Sortierung.Score)?.art == FinderScores.Art.WAAGE }
    val stufen = remember(w.filter.grenzen, sortFeld) { FinderVorlagen.stufen(w.filter.grenzen, sortFeld) }
    // Werte, die eben keine Antwort bekamen, warten eine Stunde, sonst stuenden sie in jeder Runde wieder vorn. Zaehler und
    // Abruf nutzen dieselbe Bedingung; der Minutentakt und das Ende eines Laufs rechnen sie neu.
    val takt by produceState(0L, stufen.isEmpty()) {
        if (stufen.isNotEmpty()) while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(60_000L) }
    }
    fun kerzenOffen(e: Aktienfinder.Ergebnis, jetzt: Long) =
        FinderVorlagen.Stufe.KERZEN in stufen && !e.daten.mitKerzen && !finderOhneAntwortKuerzlich('k', e.symbol, jetzt)
    fun profilOffen(e: Aktienfinder.Ergebnis, jetzt: Long) =
        FinderVorlagen.Stufe.EINZEL in stufen && !e.daten.mitDetails &&
            (e.daten.mitKerzen || FinderVorlagen.Stufe.KERZEN !in stufen) && !finderOhneAntwortKuerzlich('d', e.symbol, jetzt)
    val ungeprueft = remember(kandidaten, stufen, details == null, laedt == null, takt) {
        val jetzt = System.currentTimeMillis()
        if (stufen.isEmpty()) emptyList() else kandidaten.filter { kerzenOffen(it, jetzt) || profilOffen(it, jetzt) }
    }
    fun vorlagePruefen() {
        val jetzt = System.currentTimeMillis()
        val kerzen = kandidaten.filter { kerzenOffen(it, jetzt) }.take(VORLAGE_KERZEN).map { it.symbol }
        val einzeln = kandidaten.filter { profilOffen(it, jetzt) }.take(VORLAGE_EINZELN).map { it.symbol }
        FinderLauf.vorlageStarten(state, einzeln, kerzen)
    }
    var runden by remember(w.filter.vorlage, w.universum, sortFeld) { mutableIntStateOf(0) }
    // laedt als Key: endet ein Lauf ohne neue ungepruefte Treffer, startet die naechste Runde trotzdem.
    // [0.72] Runden auch ohne Vorlage, wenn nach einem Feld der spaeteren Stufen sortiert wird (Waage, RSI)
    LaunchedEffect(ungeprueft.size, details == null, laedt == null, aktuell, w.filter.vorlage, sortFeld) {
        if (aktuell && (w.filter.vorlage != null || sortFeld != null) && details == null && laedt == null && ungeprueft.isNotEmpty() && runden < 3) { runden++; vorlagePruefen() }
    }

    // Sortierung nach Levermann oder Abstand zum Fairwert: beide rechnen wie die Wertpapierseite und brauchen je Wert einen Abruf (Profil,
    // Abschluesse, Kurse). Wie bei Waage und Indikatoren laufen bis zu drei Runden fuer die besten Werte, der Rest steht am Ende.
    val scoreArt = (w.sortierung as? Aktienfinder.Sortierung.Score)?.art
    val bewertungNoetig = scoreArt != null && FinderScores.brauchtBewertung(scoreArt)
    val bewertungOffen = remember(kandidaten, bewertungNoetig, takt) {
        val jetzt = System.currentTimeMillis()
        if (!bewertungNoetig) emptyList() else kandidaten.filter { it.daten.scores.bewertung == null && !app.tryfolio.FinderBewertungSpeicher.kuerzlichOhneAntwort(it.symbol, jetzt) }.take(VORLAGE_EINZELN).map { it.symbol }
    }
    var bewertungRunden by remember(w.universum, scoreArt) { mutableIntStateOf(0) }
    LaunchedEffect(bewertungOffen, details == null, laedt == null, aktuell, scoreArt) {
        if (aktuell && bewertungNoetig && details == null && laedt == null && bewertungOffen.isNotEmpty() && bewertungRunden < 3) { bewertungRunden++; FinderLauf.bewertungStarten(state, bewertungOffen) }
    }

    // Fehlende Jahresabschluesse des Markts im Hintergrund-Auftrag nachholen
    fun bilanzLaden() = FinderLauf.bilanzStarten(state, w.universum, gewichte)

    // Beim Oeffnen mit gespeicherten Daten: Fehlendes nachholen; der Auftrag prueft selbst, ob er laufen darf
    LaunchedEffect(Unit) { if (daten.isNotEmpty()) bilanzLaden() }

    // Markt neu laden im Hintergrund-Auftrag, der beim Verlassen des Bildschirms weiterlaeuft
    // Grundmenge ETF: Bestandsliste holen und danach den Finder mit den bewertbaren Aktien starten
    fun etfStarten(neu: Boolean = false, weitere: Boolean = false) {
        val e = w.etf ?: return
        FinderEtfLauf.starten(state, e.symbol, e.name, gewichte, neu, weitere)
    }
    fun laden() {
        val katalog = Catalog.loaded() ?: return
        if (w.etf != null) { if (laedt == null) etfStarten(); return }
        if (laedt != null) return
        offen = null
        FinderLauf.starten(state, w.universum, finderAktienIm(w.universum, katalog), gewichte)
    }
    // Netz zurueck nach einem Lauf ohne Antwort: der Markt laedt von selbst neu (3307), wie Kurse und Chart der Wertpapierseite
    val netzNeuFinder by state.market.netzZaehler.collectAsState()
    LaunchedEffect(netzNeuFinder) { if (netzNeuFinder > 0 && ohneAntwort && laedt == null) laden() }

    // Laden sofort beim Oeffnen: hat dieser Markt keine gespeicherten Daten und laeuft nichts, startet der Abruf ohne Knopf
    // (nicht nach einem Lauf ohne Antwort)
    LaunchedEffect(Unit) {
        var n = 0
        while (Catalog.loaded() == null && n++ < 20) kotlinx.coroutines.delay(500)
        FinderLauf.uebernehmen(w.universum)
        val z = FinderLauf.zustand.value
        val meine = z.universum == w.universum
        val vorhanden = meine && z.daten.isNotEmpty()
        val ohne = meine && z.ohneAntwort
        // [0.83] Bei bestehender Verbindung nach einem frueheren Lauf ohne Antwort beim Wiederbetreten automatisch neu versuchen
        val kannLaden = !state.market.ohneVerbindung() && !app.tryfolio.engine.Quellenwahl.hauptquelleAus()
        if (z.laedt == null && ((!vorhanden && !ohne) || (ohne && kannLaden))) laden()
    }

    // Einzelabrufe fuer die sichtbaren besten Werte
    fun detailsLaden(symbole: List<String>) {
        if (symbole.isEmpty() || details != null) return
        FinderLauf.detailsStarten(state, symbole)
    }

    // Markt wechseln; war der alte geladen, laedt der neue gleich mit
    fun wechseln(u: String) {
        if (u == w.universum) return
        val geladen = daten.isNotEmpty()
        offen = null
        FinderSeiten.zeigen[w.universum] = zeigen
        // Die angezeigte Reihenfolge (waehrend Bilanzdaten eintreffen, ist das Ergebnis oft gerade in Arbeit)
        if (auswahl.isNotEmpty()) FinderSeiten.ordnungen[w.universum] = auswahl.map { it.symbol }
        // Zurueck in einen schon gesehenen Markt: dessen Reihenfolge bleibt stehen
        halten = FinderSeiten.ordnungen[u] != null
        FinderSeiten.wiederher = if (halten) u else null
        w.universum = u
        zeigen = FinderSeiten.zeigen[u] ?: 20
        // Hat der Hintergrund-Auftrag diesen Markt zuletzt geladen, dessen Daten uebernehmen
        FinderLauf.uebernehmen(u)
        // [Wischen] Sonst den gemerkten Stand dieses Markts einsetzen: kein Ladebalken, kein neuer Abruf, solange er frisch ist
        val gemerkt = FinderSeiten.staende[u]
        if (FinderLauf.zustand.value.universum != u && gemerkt != null) {
            FinderLauf.zustand.update { it.copy(universum = u, daten = gemerkt.daten, stand = gemerkt.stand, laedt = null, details = null, bilanzAktiv = false, ohneAntwort = false) }
            if (FinderSeiten.frisch(gemerkt, System.currentTimeMillis())) bilanzLaden() else laden()
            return
        }
        // daten ergibt sich aus FinderLauf; hat der neue Markt keine, laedt er gleich mit, wenn der alte geladen war
        if (geladen && FinderLauf.zustand.value.universum != u) laden() else bilanzLaden()
    }

    // [Wischen] Stand dieses Markts merken, sobald er steht (nicht waehrend des Ladens); schluesselt nur auf Daten und Stand
    LaunchedEffect(meins, daten, stand, laedt == null) {
        if (meins && laedt == null && daten.isNotEmpty()) FinderSeiten.staende[w.universum] = FinderSeiten.Stand(daten, stand)
    }

    // Maerkte als Reiter: Wischen ueber die Liste blaettert zum Nachbarmarkt, die Pille wandert mit.
    // Gewechselt wird erst, wenn die Seite steht, damit beim Durchwischen nichts unnoetig laedt.
    val pager = rememberPagerState(initialPage = UNIVERSEN.indexOf(w.etf?.vorher ?: w.universum).coerceAtLeast(0)) { UNIVERSEN.size }
    // [0.81] Der Effekt laeuft ueber alle Neuzeichnungen; ohne rememberUpdatedState rechnete er mit den Daten der ersten Zeichnung
    // (leer): "war der alte geladen" war immer falsch, der neue Markt startete nicht und blieb ohne Daten.
    val wechselnNeu by rememberUpdatedState<(String) -> Unit> { u -> wechseln(u) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { if (w.etf == null) wechselnNeu(UNIVERSEN[it]) } }
    // Grundmenge ETF: waehlen, Zurueck zum Katalog ueber das X im Chip
    fun etfWaehlen(symbol: String, name: String) {
        offen = null
        FinderSeiten.zeigen[w.universum] = zeigen
        zeigen = 20
        halten = false
        finderEtfOeffnen(symbol, name)
        FinderLauf.uebernehmen(w.universum)
        val z = FinderLauf.zustand.value
        if (z.universum != w.universum || z.daten.isEmpty()) etfStarten()
    }
    fun etfEntfernen() {
        val e = w.etf ?: return
        FinderEtfLauf.abbrechen()
        val ziel = FinderEtf.zuruecksetzen(e)
        w.etf = null
        offen = null
        wechseln(ziel)
        scope.launch { pager.scrollToPage(UNIVERSEN.indexOf(ziel).coerceAtLeast(0)) }
    }
    FinderGrundmenge(
        state, if (w.produkte) null else w.etf, onWahl = { s, n -> w.produkte = false; etfWaehlen(s, n) }, onEntfernen = { etfEntfernen() },
        produkte = w.produkte, onProdukte = { w.produkte = it },
    )
    if (w.produkte) { EtfProdukteSuche(state, onOpen); return }
    if (etf == null) Text(S.rbMarkt, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 6.dp))
    val wm = rememberReiterWidgetMenue(state) { i -> UNIVERSEN.getOrNull(i)?.let { app.tryfolio.data.WidgetVorgabe.aktienfinder(it) } }
    if (etf == null) MitlaufendeReiter(UNIVERSEN.size, pager, titel = { universumName(UNIVERSEN[it]) }, langDruecken = wm.langDruecken, menue = { i -> wm.menue(i) }) { i -> scope.launch { pager.animateScrollToPage(i) } }

    // Nachbarmaerkte zeigen beim Wischen nur, was nach dem Wechsel kommt: Ladebalken oder den Start
    val vorher = daten.isNotEmpty()
    // [Wischen] Hoehe der stehenden Seite: Nachbarseiten halten sie frei, damit beim Wischen nichts springt
    var seitenHoehe by remember { mutableIntStateOf(0) }
    val seitenHoeheDp = with(androidx.compose.ui.platform.LocalDensity.current) { seitenHoehe.toDp() }
    // Eine Seite des Markts; in der Grundmenge ETF gibt es nur diese eine (seite -1) und kein Wischen
    val seitenInhalt: @Composable (Int) -> Unit = { seite ->
    val seitenCode = if (seite < 0) w.universum else UNIVERSEN[seite]
    Column(Modifier.fillMaxWidth().then(if (seitenCode == w.universum) Modifier.onSizeChanged { seitenHoehe = it.height } else Modifier.heightIn(min = seitenHoeheDp))) {
    if (seitenCode != w.universum) {
        // Ein schon gesehener Markt zeigt beim Wischen keinen Ladebalken: er steht nach dem Wechsel sofort da
        if (FinderSeiten.staende.containsKey(seitenCode)) return@Column
        if (vorher) {
            LinearProgressIndicator(progress = { 0f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp))
            Text(S.afLaedt, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        } else {
            Spacer(Modifier.height(8.dp))
            ActionLineWide(S.afStart) { scope.launch { pager.animateScrollToPage(seite) } }
        }
        return@Column
    }

    // Grundmenge ETF: Kopf mit der Zahl bewertbarer Aktien, solange die Bestandsliste fehlt der Ladestand
    if (etf != null) {
        etfFertig?.let { FinderEtfKopf(it) { etfStarten(neu = true, weitere = true) } }
        if (etfLaedt || etfKeiner) FinderEtfLadeStand(etfLage?.takeIf { it.symbol == etf.symbol }) { etfStarten(true) }
    }
    val f = laedt
    if (f != null) {
        // Gerüst der Liste mit dem Ladebalken an der Stelle der Standzeile: nach dem Laden bleibt keine Lücke unter den Märkten
        if (!w.radar && w.weg == 0 && etf == null) FinderGeruest(f)
        else {
            LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp))
            Text(S.afLaedt, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
    } else if (ohneAntwort) {
        // Bei abgeschaltetem Yahoo steht die Ursache mit dem Sprung zu den Datenquellen da (der Sammelabruf fragt nur Yahoo)
        QuellenAusHinweis(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), oeffnen)
        // Ist die Hauptquelle abgeschaltet, steht dabei nicht, die Verbindung fehle (3307)
        val grundAf = app.tryfolio.engine.Runde12.grund(state.market.ohneVerbindung(), app.tryfolio.engine.Quellenwahl.hauptquelleAus())
        EmptyHint(
            if (grundAf == app.tryfolio.engine.Runde12.Grund.QUELLE_AUS) app.tryfolio.i18n.Runde15Texte.t("af.aus", app.tryfolio.i18n.Runde12Texte.quelleName(app.tryfolio.engine.Quellenrang.Q.YAHOO))
            else if (daten.isEmpty()) app.tryfolio.i18n.Runde4Texte.t("af.ohneLeer") else S.afOhneAntwort,
            S.erneutVersuchen to { laden() },
        )
    } else if (daten.isEmpty() && !etfLaedt && !etfKeiner) {
        Spacer(Modifier.height(8.dp))
        ActionLineWide(S.afStart) { laden() }
    }

    if (daten.isNotEmpty() && f == null) {
        // Ansicht wechseln (5.93): Liste mit Filtern, Radar, Branchen, Vorschlagsdepot, Kursmuster oder Quadrant
        val ansichtRoll = rememberScrollState()
        Row(
            Modifier.fillMaxWidth().randVerlauf(ansichtRoll).horizontalScrollMaus(ansichtRoll).padding(horizontal = 20.dp).padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WidgetLangDruck(state, (if (w.etf == null) app.tryfolio.data.WidgetVorgabe.aktienfinder(w.universum) else null)) { Chip(S.afAnsichtListe, active = !w.radar && w.weg == 0) { w.radar = false; w.weg = 0 } }
            WidgetLangDruck(state, (if (w.etf == null) app.tryfolio.data.WidgetVorgabe.aktienfinder(w.universum) else null)) { Chip(S.afAnsichtRadar, active = w.radar) { w.radar = true; w.weg = 0 } }
            Chip(S.afAnsichtBranchen, active = !w.radar && w.weg == 1) { w.radar = false; w.weg = 1 }
            Chip(S.afAnsichtDepot, active = !w.radar && w.weg == 2) { w.radar = false; w.weg = 2 }
            // [0.78] Scan nach Kursmustern auf Tagesschlusskursen
            Chip(S.km("ansicht"), active = !w.radar && w.weg == 3) { w.radar = false; w.weg = 3 }
            // [0.84] Quadranten-Streudiagramm mit frei waehlbaren Kennzahl-Achsen
            Chip(quadrantAnsichtTitel(), active = !w.radar && w.weg == 4) { w.radar = false; w.weg = 4 }
            // [0.84] Rueckblick Top 20 je Monat seit 2012 (eigene Seite, Reiter 6)
            Chip(finderTop20Titel(), active = !w.radar && w.weg == 6) { w.radar = false; w.weg = 6 }
        }
        if (w.radar) FinderRadarAnsicht(
            state, ergebnisse, if (w.universum == "ALLE") null else ergebnisse.map { it.symbol }.toSet(), radarStand, { radarStand = it }, onOpen,
        )
        else if (w.weg == 4) FinderQuadrantAnsicht(state, auswahl.ifEmpty { ergebnisse }, onOpen)
        else if (w.weg == 6) FinderTop20Ansicht(state, onOpen)
        else if (w.weg == 3) FinderKursmusterAnsicht(state, w.universum, daten, onOpen)
        else if (w.weg == 1 || w.weg == 2) {
            BilanzFortschritt(daten, bilanzNeu, bilanzAktiv, vorlaeufig = w.weg == 2) { bilanzLaden() }
            if (w.weg == 1) FinderBranchenAnsicht(state, ergebnisse, onOpen) else FinderVorschlagAnsicht(state, ergebnisse, onOpen, stand)
        }
        else {
        // Einzelne Aktie suchen, auch ausserhalb des Markts; die Punktzahl misst sich an der Liste dieses Markts
        FinderEinzelSuche(state, daten, gewichte, universumName(w.universum), onOpen)
        // [0.88] Eigene Filter: speichern, abrufen, Alarm (nicht in der Grundmenge ETF)
        if (etf == null) FinderMeineFilter(state, w.universum, app.tryfolio.FinderFilterUmsetzung.daten(w.filter, w.sortierung, gewichte), daten) { g ->
            val fd = g.filter ?: return@FinderMeineFilter
            offen = null
            if (g.universum != w.universum && g.universum in UNIVERSEN) {
                wechseln(g.universum)
                scope.launch { pager.scrollToPage(UNIVERSEN.indexOf(g.universum)) }
            }
            finderFilterUebernehmen(fd)
            w.radar = false
            w.weg = 0
            zeigen = 20
        }
        val filterRoll = rememberScrollState()
        Row(
            Modifier.fillMaxWidth().randVerlauf(filterRoll).horizontalScrollMaus(filterRoll).padding(horizontal = 20.dp).padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val vorlagen = listOf(null) + FinderVorlagen.VORLAGEN
            MenuePille(
                w.filter.vorlage?.let { S.afVorlage(it) } ?: S.afVorlageKeine, w.filter.vorlage != null,
                vorlagen.map { v -> v?.let { S.afVorlage(it.id) } ?: S.afVorlageKeine }, vorlagen.indexOfFirst { it?.id == w.filter.vorlage },
            ) { i ->
                val v = vorlagen[i]
                w.filter = if (v == null) Aktienfinder.Filter() else Aktienfinder.Filter(grenzen = v.grenzen, vorlage = v.id, land = if (v.nurUs) "US" else null)
                w.sortierung = v?.rang?.takeIf { it.isNotEmpty() }?.let { Aktienfinder.Sortierung.Rang(it) }
                    ?: v?.sortierung?.let { Aktienfinder.Sortierung.NachFeld(it, v.aufsteigend) } ?: Aktienfinder.Sortierung.Gesamt
                zeigen = 20
            }
            // [0.72] Waage und Indikatoren als eigene Sortierungen; sie ziehen Profil- und Tageskursabrufe nach sich
            val feldSort = listOf(FinderVorlagen.Feld.RSI)
            val sortierungen = listOf<Aktienfinder.Sortierung>(Aktienfinder.Sortierung.Gesamt) + (if (etf != null) listOf(Aktienfinder.Sortierung.EtfAnteil) else emptyList()) +
                Bereich.entries.map { Aktienfinder.Sortierung.Teil(it) } +
                listOf(Aktienfinder.Sortierung.Dividende, Aktienfinder.Sortierung.Boersenwert) +
                feldSort.map { Aktienfinder.Sortierung.NachFeld(it) } +
                // Weitere Scores (Bilanz, Levermann, Fairwert) und vorhandene Kennzahlen
                FinderScores.Art.entries.map { Aktienfinder.Sortierung.Score(it) } +
                FINDER_KENNZAHL_SORT.map { Aktienfinder.Sortierung.NachFeld(it, it == Feld.VERSCHULDUNG) } +
                listOfNotNull((w.sortierung as? Aktienfinder.Sortierung.NachFeld)?.takeIf { it.feld !in feldSort && it.feld !in FINDER_KENNZAHL_SORT }, w.sortierung as? Aktienfinder.Sortierung.Rang)
            MenuePille(S.afSortierung(sortName(w.sortierung)), true, sortierungen.map { sortName(it) }, sortierungen.indexOf(w.sortierung)) {
                w.sortierung = sortierungen[it]
            }
            val einordnungen = listOf(null) + Aktienfinder.Einordnung.entries.filter { it != Aktienfinder.Einordnung.UNKLAR }
            MenuePille(
                w.filter.einordnung?.let { S.afEinordnung(it.name) } ?: S.afJedeBewertung, w.filter.einordnung != null,
                einordnungen.map { e -> e?.let { S.afEinordnung(it.name) } ?: S.afJedeBewertung }, einordnungen.indexOf(w.filter.einordnung),
            ) { w.filter = w.filter.copy(einordnung = einordnungen[it]) }
            FilterPill(S.afNurSolide, active = w.filter.solideBilanz) { w.filter = w.filter.copy(solideBilanz = !w.filter.solideBilanz) }
            FilterPill(app.tryfolio.i18n.FinderScoreTexte.t("filter"), active = w.filter.ohneWarnung) { w.filter = w.filter.copy(ohneWarnung = !w.filter.ohneWarnung) }
            // Pille auch ohne Stand zeigen, wenn der Filter an ist, sonst liesse er sich nicht mehr ausschalten
            if (radarStand != null || w.nurGespraech) FilterPill(S.afImGespraech, active = w.nurGespraech) { w.nurGespraech = !w.nurGespraech }
            val branchen = listOf(null) + daten.map { it.branche }.filter { it.isNotBlank() }.distinct().sortedBy { S.industryName(it) }
            MenuePille(
                w.filter.branche?.let { S.industryName(it) } ?: S.afAlleBranchen, w.filter.branche != null,
                branchen.map { b -> b?.let { S.industryName(it) } ?: S.afAlleBranchen }, branchen.indexOf(w.filter.branche),
            ) { w.filter = w.filter.copy(branche = branchen[it]) }
            val regionen = listOf(null) + daten.map { Region.ofCountry(it.land) }.distinct().sortedBy { S.regionName(it) }
            if (regionen.size > 2) MenuePille(
                w.filter.region?.let { S.regionName(it) } ?: S.afAlleRegionen, w.filter.region != null,
                regionen.map { r -> r?.let { S.regionName(it) } ?: S.afAlleRegionen }, regionen.indexOf(w.filter.region),
            ) { w.filter = w.filter.copy(region = regionen[it], land = null) }
            val laender = listOf(null) + daten.filter { w.filter.region == null || Region.ofCountry(it.land) == w.filter.region }
                .map { it.land }.filter { it.isNotBlank() }.distinct().sortedBy { S.countryLabel(it) }
            if (laender.size > 2) MenuePille(
                w.filter.land?.let { S.countryLabel(it) } ?: S.afAlleLaender, w.filter.land != null,
                laender.map { l -> l?.let { S.countryLabel(it) } ?: S.afAlleLaender }, laender.indexOf(w.filter.land),
            ) { w.filter = w.filter.copy(land = laender[it]) }
            val groessen = listOf(null) + Aktienfinder.Groesse.entries
            MenuePille(
                w.filter.groesse?.let { S.afGroesse(it.name) } ?: S.afAlleGroessen, w.filter.groesse != null,
                groessen.map { g -> g?.let { S.afGroesse(it.name) } ?: S.afAlleGroessen }, groessen.indexOf(w.filter.groesse),
            ) { w.filter = w.filter.copy(groesse = groessen[it]) }
            val dividenden = listOf(null, 1.0, 2.0, 3.0, 4.0, 5.0)
            MenuePille(
                w.filter.dividende?.let { S.afDividendeAb(Fmt.pct(it, 0)) } ?: S.afJedeDividende, w.filter.dividende != null,
                dividenden.map { d -> d?.let { S.afDividendeAb(Fmt.pct(it, 0)) } ?: S.afJedeDividende }, dividenden.indexOf(w.filter.dividende),
            ) { w.filter = w.filter.copy(dividende = dividenden[it]) }
            val mindest = listOf(0, 50, 60, 70, 80)
            MenuePille(
                S.afMindest(w.filter.mindest.roundToInt()), w.filter.mindest > 0, mindest.map { S.afMindest(it) }, mindest.indexOf(w.filter.mindest.roundToInt()),
            ) { w.filter = w.filter.copy(mindest = mindest[it].toDouble()) }
        }
        FinderVorlagen.vorlage(w.filter.vorlage)?.let { v ->
            // Alarm auf neue Treffer dieser Vorlage im gewaehlten Markt (5.94)
            var alarmAn by remember(v.id, w.universum) { mutableStateOf(false) }
            LaunchedEffect(v.id, w.universum) { alarmAn = state.finderAlarmeLesen().any { it.universum == w.universum && it.vorlage == v.id } }
            VorlagenKasten(v, w.filter.grenzen, ungeprueft.size, details == null && laedt == null, onGrenze = { g ->
                val an = g in w.filter.grenzen
                w.filter = w.filter.copy(grenzen = if (an) w.filter.grenzen - g else v.grenzen.filter { it == g || it in w.filter.grenzen })
            }, onWeiter = { vorlagePruefen() }, alarmMoeglich = etf == null, alarm = alarmAn, onAlarm = {
                val nummern = w.filter.grenzen.map { v.grenzen.indexOf(it) }.filter { it >= 0 }
                scope.launch {
                    alarmAn = state.finderAlarmUmschalten(w.universum, v.id, nummern)
                    // Den heutigen Stand gleich merken, damit nur spaeter neue Treffer gemeldet werden
                    if (alarmAn) state.finderAlarmePruefen(w.universum, daten, mitAbruf = false)
                }
            })
        }
        PunktText(
            S.afTreffer(auswahl.size, ergebnisse.size) + "  " + Verstaendnis081Texte.t("af.von100") + (if (stand > 0) "  " + S.afStand(Fmt.relative(stand)) else ""),
            style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 4.dp),
        )
        // [UI-17] Fehlt der Sortierwert bei Treffern, steht die Reihenfolge nach Punktzahl; das sagt eine Zeile
        val sortWartet = remember(auswahl, zeigen, w.sortierung) { sortWertFehlt(auswahl.take(zeigen), w.sortierung) }
        if (sortWartet) Text(
            app.tryfolio.i18n.Ui2911Texte.t("af.sortWartet"), style = MaterialTheme.typography.labelSmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
        )
        // Dezenter Stand der Bilanzdaten, solange welche fehlen oder die Reihenfolge gehalten wird
        val (bilanzDa, bilanzAlle) = remember(daten, bilanzNeu) { FinderBilanzSpeicher.stand(daten) }
        if (bilanzAlle > 0 && (bilanzAktiv || halten || bilanzDa < bilanzAlle)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    S.afBilanzStand(bilanzDa, bilanzAlle) + (if (halten) "  " + app.tryfolio.i18n.Rest081Texte.t("af.haelt") else ""),
                    style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f), minLines = 2,
                )
                if (!bilanzAktiv && bilanzDa < bilanzAlle) Text(
                    S.afBilanzWeiter, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link,
                    modifier = Modifier.textKlick(12.dp, 0.dp) { bilanzLaden() }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                )
                if (halten) Text(
                    S.afNeuOrdnen, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link,
                    modifier = Modifier.textKlick(12.dp, 0.dp) { neuOrdnen++; if (!bilanzAktiv) halten = false }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                )
            }
            // Der Platz der Linie bleibt immer reserviert, sie wird nur ein- und ausgeblendet (die Liste darunter rutscht nicht)
            LinearProgressIndicator(
                progress = { if (bilanzAlle > 0) bilanzDa.toFloat() / bilanzAlle else 0f },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 2.dp, bottom = 4.dp).height(2.dp).alpha(if (bilanzAktiv) 1f else 0f),
            )
        }

        if (auswahl.isEmpty() && ergebnisse.isNotEmpty()) {
            EmptyHint(S.afKeine)
            // Die Grenze, bei deren Wegfall die meisten Werte passen, mit der Zahl der Treffer
            val lockern = remember(ergebnisse, w.filter, w.sortierung) {
                if (w.filter.grenzen.isEmpty()) null else w.filter.grenzen.map { g ->
                    g to Aktienfinder.auswahlGeprueft(ergebnisse, w.filter.copy(grenzen = w.filter.grenzen - g), w.sortierung, regionVon = { Region.ofCountry(it) }).treffer.size
                }.maxByOrNull { it.second }?.takeIf { it.second > 0 }
            }
            lockern?.let { (g, n) ->
                Text(
                    app.tryfolio.i18n.Runde8cTexte.t("af.lockern", grenzeText(g), n.toString()), style = MaterialTheme.typography.bodySmall, color = grau,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }
        // Das Land nur, wenn der Markt mehrere hat
        val mitLand = remember(daten) { daten.map { it.land }.distinct().size > 1 }
        // Fehlt der Sortierwert noch, stehen Platzhalterzeilen statt der unsortierten Liste (höchstens bis zur Ladefrist). Ordnet sich die Liste
        // später neu, gleiten die Zeilen an ihren neuen Platz.
        var sortFrist by remember(w.universum, w.sortierung) { mutableStateOf(true) }
        LaunchedEffect(w.universum, w.sortierung) { kotlinx.coroutines.delay(6_000L); sortFrist = false }
        // Solange die Ergebnisse noch gerechnet werden, stehen ebenfalls Platzhalterzeilen da
        val rechnet = ergebnisse.isEmpty() && daten.isNotEmpty()
        if (rechnet) repeat(5) { PlatzhalterZeile(trenner = it > 0, mitUnterzeile = true) }
        else if (sortWartet && sortFrist && auswahl.isNotEmpty()) repeat(5) { PlatzhalterZeile(trenner = it > 0, mitUnterzeile = true) }
        else auswahl.take(zeigen).forEachIndexed { zi, e ->
            androidx.compose.runtime.key(e.symbol) { Box(Modifier.platzAnimation()) {
                MitTrenner(zi > 0) { FinderZeile(e, gewichte, offen == e.symbol, mitLand, e.symbol in gespraech, bilanzAktiv, w.sortierung, onToggle = { offen = if (offen == e.symbol) null else e.symbol }, onOpen = onOpen) }
            } }
        }
        if (auswahl.size > zeigen) ActionLineWide(S.afMehrZeigen(minOf(20, auswahl.size - zeigen))) { zeigen += 20 }
        // Weniger steht auch, solange noch mehr zu zeigen waere
        if (zeigen > 20) ActionLineWide(S.afWeniger) { zeigen = 20 }
        // Grundmenge ETF: Titel ohne Bewertung stehen am Ende mit ihrem Anteil
        etfFertig?.abbildung?.let { FinderEtfFehlt(it) }
        if (auswahl.isNotEmpty()) {
            ActionLineWide(S.afCsv) { csvMeldung = null; csvSpeichern(S.afCsvDatei((w.filter.vorlage?.lowercase() ?: "aktienfinder") + "-" + java.time.LocalDate.now())) }
            csvMeldung?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) }
            // Die obersten Treffer (bis 20) in eine eigene Watchlist legen; bei weniger als 20 die tatsaechliche Zahl nennen
            val topN = minOf(20, auswahl.size)
            if (topN > 0) ActionLineWide(finderWatchlistText(app.tryfolio.i18n.Runde24Texte.t("tw.knopf"), topN)) {
                val heute = java.time.LocalDate.now()
                val name = finderWatchlistText(
                    app.tryfolio.i18n.Runde24Texte.t("tw.name", String.format("%02d.%02d.", heute.dayOfMonth, heute.monthValue)),
                    topN,
                )
                state.watchlisteAusSymbolen(name, auswahl.take(topN).map { it.symbol })
            }
        }

        // Einzelabrufe fuer die sichtbaren besten Werte, die noch keine haben
        val d = details
        if (d != null) {
            LinearProgressIndicator(progress = { d }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp))
            Text(S.afDetailsLaedt, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        } else {
            val ohne = auswahl.take(FINDER_DETAILS).filter { !it.daten.mitDetails }.map { it.symbol }
            if (ohne.isNotEmpty()) {
                ActionLineWide(S.afDetailsMehr(minOf(FINDER_DETAILS, auswahl.size))) { detailsLaden(ohne) }
                // Die Punktzahlen dieser Werte sind bis dahin vorlaeufig
                Text(app.tryfolio.i18n.Runde8cTexte.t("af.genauer"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
            }
        }

        val n = minOf(10, auswahl.size)
        if (n > 0) ActionLineWide(S.afNachbilden(n)) { nachbilden = true }
        if (nachbilden) NachbildenBlatt(
            state = state, titel = S.afTitel, mitAnzahl = false, notiz = S.afHinweis,
            gewichte = { _ -> auswahl.take(n).map { it.symbol to 1.0 / n } }, onDismiss = { nachbilden = false },
        )
        }
    }
    }
    }
    if (etf != null) seitenInhalt(-1) else HorizontalPager(state = pager, verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().mausWischen(pager), key = { UNIVERSEN[it] }) { seite -> seitenInhalt(seite) }

    // Reiter Rueckblick Top 20: eigene Seite, darunter stehen weder Gewichte noch Methodik oder Quellen des Finders
    if (daten.isNotEmpty() && laedt == null && !w.radar && w.weg == 6) return

    // Gewichte, aufklappbar
    Row(
        Modifier.fillMaxWidth().clickable { gewichteOffen = !gewichteOffen }.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(S.afGewichte, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        // Zusammengeklappt zeigt ein Balken die Verteilung der Gewichte statt unbenannter Zahlen
        val summeGewicht = Bereich.entries.sumOf { gewichte.getValue(it) }
        if (summeGewicht > 0) Row(Modifier.padding(end = 10.dp).width(72.dp).height(6.dp).clip(RoundedCornerShape(3.dp))) {
            Bereich.entries.forEachIndexed { i, b ->
                val g = gewichte.getValue(b)
                if (g > 0) Box(Modifier.weight(g.toFloat()).fillMaxHeight().background(AnteilsFarben.folge(i)))
            }
        }
        AufklappPfeil(gewichteOffen)
    }
    if (gewichteOffen) {
        Text(S.afGewichteHinweis, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
        Bereich.entries.forEach { b ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(S.afBereich(b.name), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(Fmt.num(gewichte.getValue(b), 0), style = MaterialTheme.typography.bodyMedium, color = grau)
                }
                Slider(value = (w.gewichte[b] ?: b.gewicht.toFloat()), onValueChange = { w.gewichte[b] = (it / 5f).roundToInt() * 5f }, valueRange = 0f..50f, steps = 9)
            }
        }
        if (w.gewichte.isNotEmpty()) ActionLineWide(S.afStandard) { w.gewichte.clear() }
    }

    // Methodik, fruehere Ergebnisse und langes Halten eingeklappt (0.68)
    ErklaerungAufklappen(S.afErklaerung + "\n\n" + app.tryfolio.i18n.FinderScoreTexte.t("abzug.regel"), Modifier.padding(top = 8.dp), titel = S.afSoRechnet)
    // Rueckblick-Test: Kernzahlen aus der mitgelieferten Zusammenfassung
    // Zweites Universum (Nasdaq-100), sobald seine Zusammenfassung beiliegt
    val ndx100 = FINDER_RUECKBLICK_NDX100
    var universum by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    if (ndx100 != null) FinderUniversumWahl(universum) { universum = it }
    if (ndx100 != null && universum == UNIVERSUM_NDX100) FinderUniversumBlock(ndx100)
    else FINDER_RUECKBLICK?.let { datei ->
        // Vergleichswerte des S&P 500 und des MSCI World rechnet die App aus deren Kursreihen; die Datei traegt sie nicht
        val reihen by produceState<Pair<List<app.tryfolio.data.Candle>, List<app.tryfolio.data.Candle>>?>(null) {
            value = withContext(Dispatchers.Default) {
                val spx = runCatching { state.market.langeIndexHistorie(app.tryfolio.engine.FinderRueckblickMessung.SPX_SYMBOL) }.getOrNull().orEmpty()
                val msci = runCatching { state.market.langeIndexHistorie(app.tryfolio.engine.FinderRueckblickMessung.MSCI_SYMBOL) }.getOrNull().orEmpty()
                if (spx.size > 250 && msci.size > 250) spx to msci else null
            }
        }
        val r = remember(datei, reihen) { reihen?.let { (spx, msci) -> app.tryfolio.engine.FinderRueckblickMessung.mitIndexReihen(datei, spx, msci) } ?: datei }
        val h = r.horizont(12) ?: return@let
        // Gemessen mit den Gewichten der Datei; weichen sie von den heutigen ab, steht das an der Zeile
        val alt = if (r.passtZuGewichten(FinderRueckblick.aktuelleGewichte())) null else S.afRueckblickAlt
        // Abdeckung der damaligen Mitglieder: Schnitt, erstes und letztes Jahr (nur Dateien mit Mitgliederliste)
        val abdeckung = r.abdeckungSchnitt()?.let { a ->
            fun p(x: Double) = Fmt.pct(x * 100.0, 0).replace(' ', ' ')
            val jahre = r.abdeckungJeJahr().let { l -> listOfNotNull(l.firstOrNull(), l.lastOrNull()?.takeIf { l.size > 1 }) }
            S.afRueckblickAbdeckung(p(a), jahre.map { (j, x) -> j.toString() to p(x) }, Math.round(a * 100.0) >= 100)
        }
        // Nach dem Rendite-Absatz Krisen, Schwankung und Streuung (0.80), danach die Grenzen. Ohne den Block (aeltere Datei)
        // steht beides wie bisher in einem Text.
        val renditeText = S.afRueckblickText(r.von.take(4), r.bis.take(4), r.werte, Fmt.signedPct(h.top20 * 100.0, 1), Fmt.signedPct(h.msci * 100.0, 1), Fmt.signedPct(h.spx * 100.0, 1), Fmt.pct(h.treffer * 100.0, 0))
        val grenzenText = r.ics.filter { it.bereich == Bereich.BEWERTUNG.name }.let { bew ->
            val ab = bew.minOfOrNull { it.ab }
            S.afRueckblickGrenzen(ab?.take(4), ab != null && ab.take(7) <= r.von.take(7), h.ic, h.icSe, bew.firstOrNull { it.monate == 12 }?.let { it.ic to it.se }, abdeckung)
        }
        val risiko = r.risiko?.takeIf { !it.leer }
        // Fassung der Bilanzzahlen: zuerst berichtet, ohne spaetere Korrekturen (XbrlFassung)
        val grenzenFassung = grenzenText + "\n\n" + app.tryfolio.i18n.Quelle086Texte.t(app.tryfolio.engine.XbrlFassung.textSchluessel(FinderRueckblick.FASSUNG))
        if (risiko == null) ErklaerungAufklappen(renditeText + "\n\n" + grenzenFassung, titel = S.afRueckblickTitel, zusatz = alt)
        else ErklaerungAufklappen(
            renditeText, titel = S.afRueckblickTitel, zusatz = alt,
            zwischen = { FinderRisikoAbschnitt(risiko) }, nach = grenzenFassung,
        )
        FinderZufallAbschnitt(r)
        // Kaufen und halten (5.93): erster Stichtag bis heute und die langen Horizonte, nur wenn die Datei sie hat
        if (r.halten.isNotEmpty() || r.haltenHeute != null) {
            val zeilen = listOfNotNull(
                r.haltenHeute?.let {
                    S.afHaltenSeit(
                        it.von.take(4), Fmt.num(it.jahre, 0), Fmt.signedPct(it.top20 * 100.0, 0),
                        it.msci?.let { x -> Fmt.signedPct(x * 100.0, 0) } ?: "–", it.spx?.let { x -> Fmt.signedPct(x * 100.0, 0) } ?: "–",
                    )
                },
            ) + r.halten.sortedBy { it.monate }.map {
                S.afHaltenZeile((it.monate / 12).toString(), Fmt.signedPct(it.top20 * 100.0, 0), Fmt.signedPct(it.msci * 100.0, 0), Fmt.signedPct(it.spx * 100.0, 0))
            } + listOf("", S.afHaltenHinweis(Fmt.pct(r.fehlend * 100.0, 0))) +
                // Solange die Kursreihen der Indizes fehlen, stehen deren Werte als Strich da
                (if (r.haltenHeute?.spx == null && r.haltenHeute != null) listOf(finderIndexOffenText()) else emptyList())
            ErklaerungAufklappen(zeilen.joinToString("\n"), titel = S.afHaltenTitel, zusatz = alt)
        }
    }
    ToolNote(S.afHinweis)
    OffenlegungZeile(0L)
    QuellenAnhang(
        listOf(QuelleLink("BaFin", "https://www.bafin.de"), QuelleLink("ApeWisdom", "https://apewisdom.io")) +
            // Quellen des Landbereichs und des Radars, die der Text nennt
            listOf(
                QuelleLink("World Bank, Worldwide Governance Indicators", "https://www.worldbank.org/en/publication/worldwide-governance-indicators"),
                QuelleLink("OpenSanctions", "https://www.opensanctions.org"),
                QuelleLink("Uppsala Conflict Data Program (UCDP)", "https://ucdp.uu.se"),
                QuelleLink("U.S. Department of State, Travel Advisories", "https://travel.state.gov"),
                QuelleLink("Wikimedia, Seitenaufrufe", "https://www.wikimedia.org"),
                QuelleLink("U.S. House, Clerk disclosures", "https://disclosures-clerk.house.gov"),
                QuelleLink("U.S. Senate, financial disclosures", "https://efdsearch.senate.gov"),
                QuelleLink("SEC EDGAR", "https://www.sec.gov/edgar"),
            ) +
            // Mitglieder des S&P 500 im Rueckblick (MIT, Urheber nennen)
            listOfNotNull(
                FINDER_RUECKBLICK?.takeIf { it.abdeckung.isNotEmpty() }?.let { QuelleLink("Farrell J. Aultman, sp500 (MIT)", "https://github.com/fja05680/sp500") },
                ndx100?.let { QuelleLink("Jeff McCarrell, n100tickers (MIT)", NDX100_QUELLE) },
            ),
    )
}

// [0.77] Stand der Bilanzdaten in den Wegen Branchen und Vorschlagsdepot, solange welche fehlen
@Composable
private fun BilanzFortschritt(daten: List<Aktienfinder.Daten>, bilanzNeu: Int, bilanzAktiv: Boolean, vorlaeufig: Boolean = false, onWeiter: () -> Unit) {
    val (da, alle) = remember(daten, bilanzNeu) { FinderBilanzSpeicher.stand(daten) }
    if (alle <= 0 || (!bilanzAktiv && da >= alle)) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(S.afBilanzStand(da, alle), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (!bilanzAktiv && da < alle) Text(
            S.afBilanzWeiter, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link,
            modifier = Modifier.textKlick(12.dp, 0.dp) { onWeiter() }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
        )
    }
    if (bilanzAktiv) LinearProgressIndicator(
        progress = { da.toFloat() / alle },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 2.dp, bottom = 4.dp).height(2.dp),
    )
    // Das Vorschlagsdepot rechnet mit den Bilanzdaten, die schon da sind: bis alle geladen sind, ist es vorläufig
    if (vorlaeufig) Text(
        app.tryfolio.i18n.Runde3Texte.t("af.vorlaeufig"), style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.warn,
        modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
    )
}

// Zusammenfassung des Rueckblick-Tests (mitgeliefert, nur Kennzahlen), einmal gelesen.
private val FINDER_RUECKBLICK: app.tryfolio.engine.FinderRueckblickMessung.Datei? by lazy {
    runCatching {
        app.tryfolio.engine.FinderRueckblickMessung.lesen(app.tryfolio.plattform.Plattform.asset("indikatoren/finder_rueckblick.json").decodeToString())
    }.getOrNull()?.takeIf { it.stichtage > 0 }
}

private fun sortName(s: Aktienfinder.Sortierung): String = when (s) {
    Aktienfinder.Sortierung.Gesamt -> S.afPunktzahl
    is Aktienfinder.Sortierung.Teil -> S.afBereich(s.bereich.name)
    Aktienfinder.Sortierung.Dividende -> S.afDividende
    Aktienfinder.Sortierung.Boersenwert -> S.afBoersenwert
    Aktienfinder.Sortierung.EtfAnteil -> app.tryfolio.i18n.FinderEtfTexte.t("sort")
    // "Nach Seit Jahresanfang" liest sich falsch: bei Kursfeldern steht, dass es um den Kurs geht
    is Aktienfinder.Sortierung.NachFeld -> S.afSortFeld(app.tryfolio.i18n.Runde8cTexte.t("sort." + s.feld.name).ifEmpty { app.tryfolio.i18n.Scores090Texte.t("sort." + s.feld.name) }.ifEmpty { S.afFeld(s.feld.name) }, s.aufsteigend)
    is Aktienfinder.Sortierung.Rang -> S.afRangsumme
    is Aktienfinder.Sortierung.Score -> app.tryfolio.i18n.FinderScoreTexte.t("sort." + s.art.name)
}

private fun sortWertFehlt(l: List<Aktienfinder.Ergebnis>, s: Aktienfinder.Sortierung): Boolean =
    (s is Aktienfinder.Sortierung.NachFeld || s is Aktienfinder.Sortierung.Teil || s is Aktienfinder.Sortierung.Score) && l.any { sortWertText(it, s) == null }

// Wert der aktiven Sortierung fuer die Zusatzzeile einer Trefferzeile; bei der Punktzahl steht er schon im Kreis (UI-16)
private fun sortWertText(e: Aktienfinder.Ergebnis, s: Aktienfinder.Sortierung): String? {
    val d = e.daten
    fun beschr(name: String, wert: String) = name.replaceFirstChar { it.uppercase() } + " " + wert
    return when (s) {
        Aktienfinder.Sortierung.Gesamt, Aktienfinder.Sortierung.EtfAnteil, is Aktienfinder.Sortierung.Rang -> null
        is Aktienfinder.Sortierung.Teil -> e.bereiche[s.bereich]?.let { beschr(S.afBereich(s.bereich.name), Fmt.num(it, 0)) }
        Aktienfinder.Sortierung.Dividende -> d.dividende?.let { beschr(S.afDividende, Fmt.pct(it, 1)) }
        Aktienfinder.Sortierung.Boersenwert -> d.boersenwert?.let { beschr(S.afBoersenwert, Fmt.compactEuro(it)) }
        is Aktienfinder.Sortierung.NachFeld -> FinderVorlagen.wert(d, s.feld)?.let { beschr(S.afFeld(s.feld.name), Fmt.num(it, 1)) }
        is Aktienfinder.Sortierung.Score -> finderScoreSortText(d, s.art)
    }
}

// Je Runde hoechstens so viele Werte mit Tageskursen (20 je Abfrage) und mit Profil (eine Abfrage je Wert).
private const val VORLAGE_KERZEN = 400
private const val VORLAGE_EINZELN = 45

// Vorlage (5.94): Grenzen als Pillen (Tipp schaltet eine aus oder wieder an), Alarm und wie viele Werte noch auf Profil
// oder Tageskurse warten; Idee, Luecken und Hinweise eingeklappt (0.68).
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun VorlagenKasten(
    v: FinderVorlagen.Vorlage, aktiv: List<FinderVorlagen.Grenze>, offen: Int, frei: Boolean,
    onGrenze: (FinderVorlagen.Grenze) -> Unit, onWeiter: () -> Unit, alarmMoeglich: Boolean = true, alarm: Boolean = false, onAlarm: () -> Unit = {},
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                v.grenzen.filter { !it.wahl }.forEach { g -> FilterPill(grenzeText(g), active = g in aktiv) { onGrenze(g) } }
            }
            // [0.78] Grenzen, von denen nur ein Teil passen muss, als eigene Gruppe mit der noetigen Zahl
            val wahl = v.grenzen.filter { it.wahl }
            if (wahl.isNotEmpty()) {
                val an = wahl.count { it in aktiv }
                Text(
                    S.afMindestens(minOf(v.mindestens.takeIf { it > 0 } ?: an, an), an), style = MaterialTheme.typography.labelSmall, color = grau,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    wahl.forEach { g -> FilterPill(grenzeText(g), active = g in aktiv) { onGrenze(g) } }
                }
            }
            if (alarmMoeglich) Row(Modifier.padding(top = 8.dp)) { FilterPill(S.afAlarm, active = alarm) { onAlarm() } }
            // Rueckmeldung zum Schalter: was gemerkt ist und wann gemeldet wird
            if (alarm) Text(app.tryfolio.i18n.Runde8cTexte.t("af.alarmAn"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
            if (offen > 0) Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.afVorlageStand(offen), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f))
                if (frei) Text(
                    S.afVorlageWeiter, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link,
                    modifier = Modifier.textKlick(12.dp, 0.dp) { onWeiter() }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                )
            }
        }
        // Idee, Notizen und Alarm-Hinweis zusammen hinter Titel und Pfeil (0.68)
        // [0.83] Vorlagen nach bekannten Anlegern haben einen Steckbrief, der Satz zur Idee steht dann dort
        val steckbrief = finderSteckbrief(v.id)
        val texte = listOfNotNull(
            if (steckbrief == null) S.afVorlageIdee(v.id) else null, if (v.nurUs) S.afVorlageNurUs else null,
            // [UI-20] Rang 1 kann laut Punktzahl hoch bewertet sein, obwohl er Grahams Regeln besteht
            if (v.id == "GRAHAM") app.tryfolio.i18n.Ui2911Texte.t("af.grahamHinweis") else null,
            // Der Hinweis auf die Herkunft und die Dollargrenzen gilt nur fuer die Vorlagen bis Nummer 23
            if (v.unvollstaendig) S.afVorlageFehlt(v.id) else null, if (v.nummer <= 23) S.afVorlageHinweis else null, S.afAlarmHinweis,
        ).filter { it.isNotEmpty() }
        val kuerzel = v.grenzen.map { it.feld.name }.distinct().mapNotNull { app.tryfolio.i18n.Runde8cTexte.t("kz." + it).ifEmpty { null } }
        ErklaerungAufklappen(
            (texte + listOfNotNull(kuerzel.takeIf { it.isNotEmpty() }?.joinToString("\n") { "• $it" })).joinToString("\n\n"), titel = S.infoErklaerung,
            kopf = steckbrief?.let { id -> { AnalyseSteckbrief(id, Modifier.padding(bottom = 10.dp)) } },
        )
    }
}

// Steckbrief (engine/Steckbriefe) zu einer Vorlage des Aktienfinders; null, wo die Vorlage keinem Anleger folgt.
internal fun finderSteckbrief(vorlage: String): String? = when (vorlage) {
    "CANSLIM" -> "finder_canslim"
    "GRAHAM" -> "finder_graham"
    "ZAUBERFORMEL" -> "magicformula"
    "GALLEA" -> "finder_gallea"
    "NEFF" -> "finder_neff"
    "FISHER" -> "finder_fisher"
    "DREMAN" -> "finder_dreman"
    "OSHAUGHNESSY" -> "finder_oshaughnessy"
    else -> null
}

// Runder Betrag fuer die Anzeige einer Grenze: ab 100 auf 5, ab 10 auf 1, ab 1 auf 0,50, darunter auf 0,05.
private fun rundeBetrag(a: Double): Double = when {
    a >= 100 -> Math.round(a / 5) * 5.0
    a >= 10 -> Math.round(a).toDouble()
    a >= 1 -> Math.round(a * 2) / 2.0
    else -> Math.round(a * 20) / 20.0
}

// Zahl einer Grenze in der Einheit ihres Felds, ohne ueberfluessige Nachkommastelle.
private fun grenzeZahl(f: Feld, x: Double): String {
    fun knapp(t: String) = t.replace(Regex("[.,]0(?=\\D|$)"), "")
    fun minus(t: String) = if (t.startsWith("-")) "\u2212" + t.drop(1) else t
    return when (f.einheit) {
        FinderVorlagen.Einheit.PROZENT -> minus(Fmt.pct(x, if (x % 1.0 == 0.0) 0 else 1))
        // Nachkommastellen nach dem umgerechneten Betrag: 3 Euro sind 3,29 Dollar und stehen nicht als "3 $" da
        FinderVorlagen.Einheit.EURO -> if (x >= 1e4) knapp(Fmt.compactEuro(x)) else {
            // [UI-19] Runder Betrag in der Anzeigewaehrung (aus 3 Euro werden 3,29 Dollar, angezeigt 3,50 Dollar)
            val a0 = Fmt.anzeige(x)
            val a = if (abs(Fmt.anzeigeJeEuro - 1.0) < 1e-9) a0 else rundeBetrag(a0)
            Fmt.euro(if (a0 != 0.0 && a0 != a) x * a / a0 else x, app.tryfolio.engine.Runde8cLogik.stellenFuerBetrag(a))
        }
        FinderVorlagen.Einheit.STUECK -> knapp(Fmt.compact(x))
        // Eine Schreibweise: ganze Zahlen ohne ",0", sonst eine oder zwei Stellen; 0,01 als Untergrenze heisst 0
        else -> if (x == 0.01 || x == 0.001) "0" else if (x == 0.999) "1" else if (x % 1.0 == 0.0) Fmt.num(x, 0) else knapp(Fmt.num(x, if (abs(x * 10 - Math.round(x * 10)) > 1e-9) 2 else 1))
    }
}

internal fun grenzeText(g: FinderVorlagen.Grenze): String {
    val f = g.feld
    val min = g.min
    val max = g.max
    val linie = f == Feld.LINIE20 || f == Feld.LINIE50 || f == Feld.LINIE200 || f == Feld.SMA50_200
    return when {
        // [0.78] Die n hoechsten oder niedrigsten Werte, der guenstigste Teil des Markts, mindestens so weit unter dem Jahreshoch
        g.spitze > 0 -> S.afFeldSpitze(S.afFeld(f.name), g.spitze, g.oben)
        g.anteil != null -> S.afFeldAnteil(S.afFeld(f.name), Fmt.pct(g.anteil * 100.0, 0), g.oben)
        f == Feld.HOCH52 && max != null && min == null -> S.afUnterHoch52(Fmt.pct(-max, 0))
        f == Feld.KREUZUNG -> S.afKreuzung
        (f == Feld.HOCH20 || f == Feld.HOCH50) && min == 0.0 && max == null -> S.afNeuesHoch(if (f == Feld.HOCH20) 20 else 50)
        f == Feld.HOCH52 && min != null && max == null -> S.afNahHoch52(Fmt.pct(-min, 0))
        f == Feld.ZAHLEN_TAGE && max != null -> S.afZahlenIn(max.toInt())
        linie && min == 0.0 && max == null -> S.afUeberLinie(f.name)
        linie && max == 0.0 && min == null -> S.afUnterLinie(f.name)
        min == 0.01 && max == null -> S.afFeldPositiv(S.afFeld(f.name))
        max == -0.01 && min == null -> S.afFeldNegativ(S.afFeld(f.name))
        min != null && max != null -> S.afFeldZwischen(S.afFeld(f.name), grenzeZahl(f, min), grenzeZahl(f, max))
        min != null -> S.afFeldAb(S.afFeld(f.name), grenzeZahl(f, min))
        max != null -> S.afFeldBis(S.afFeld(f.name), grenzeZahl(f, max))
        else -> S.afFeld(f.name)
    }
}

// Pille mit Menue: Tipp oeffnet die Liste, ein Eintrag waehlt. gewaehlt bekommt den Haken.
@Composable
internal fun MenuePille(
    label: String, aktiv: Boolean, eintraege: List<String>, gewaehlt: Int, waehlen: (Int) -> Unit,
) {
    var auf by remember { mutableStateOf(false) }
    Box {
        FilterPill(label, active = aktiv, chevron = true) { auf = true }
        DropdownMenu(expanded = auf, onDismissRequest = { auf = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            eintraege.forEachIndexed { i, t ->
                DropdownMenuItem(
                    text = { Text(t) },
                    trailingIcon = if (i == gewaehlt) { { CheckMark(size = 15.dp) } } else null,
                    onClick = { auf = false; waehlen(i) },
                )
            }
        }
    }
}

// Eine Aktie: Punktzahl, Name, Einordnung und der wichtigste Grund; aufgeklappt die Bereiche, alle Gruende und der Weg
// zur Wertpapierseite.
@Composable
private fun FinderZeile(
    e: Aktienfinder.Ergebnis, gewichte: Map<Bereich, Double>, offen: Boolean, mitLand: Boolean, gespraech: Boolean, bilanzAktiv: Boolean,
    sortierung: Aktienfinder.Sortierung = Aktienfinder.Sortierung.Gesamt,
    onToggle: () -> Unit, onOpen: (String) -> Unit,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val d = e.daten
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
            Text(Fmt.num(e.gesamt, 0), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(d.name, style = MaterialTheme.typography.titleSmall)
            PunktZeile(
                listOfNotNull(S.afEinordnung(e.einordnung.name), S.industryName(d.branche), S.countryLabel(d.land).takeIf { mitLand }, d.etfAnteil?.let { finderEtfAnteilText(it) }, S.afImGespraech.takeIf { gespraech }, sortWertText(e, sortierung)),
                color = grau,
            )
            FinderWarnZeile(e)
            if (!offen) e.gruende.firstOrNull()?.let { Text(grundText(it), style = MaterialTheme.typography.bodySmall, color = grau) }
        }
        Spacer(Modifier.width(8.dp))
        AufklappPfeil(offen)
    }
    if (!offen) return
    // Breite der Bereichsnamen nach dem laengsten (Wettbewerbsvorteil brach mitten im Wort um)
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    val bereichStil = MaterialTheme.typography.bodySmall
    val bereichBreite = remember(bereichStil, dichte, I18n.lang) {
        with(dichte) { Bereich.entries.maxOf { messer.measure(S.afBereich(it.name), bereichStil, maxLines = 1, softWrap = false).size.width }.toDp() } + 4.dp
    }
    // Spalte der Punktzahl nach "100" gemessen (bei grosser Schrift brach "100" in zwei Zeilen)
    val zahlBreite = remember(bereichStil, dichte) { with(dichte) { messer.measure("100", bereichStil, softWrap = false).size.width.toDp() } + 10.dp }
    Column(Modifier.fillMaxWidth().padding(start = 72.dp, end = 20.dp, bottom = 6.dp)) {
        Bereich.entries.forEachIndexed { i, b ->
            // Land und Rohstoffbindung werden berechnet und gezeigt, auch wenn sie kein Gewicht haben
            if ((gewichte[b] ?: 0.0) <= 0.0 && b != Bereich.LAND && b != Bereich.WELT) return@forEachIndexed
            val p = e.bereiche[b]
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.afBereich(b.name), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false, modifier = Modifier.width(bereichBreite))
                Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                    if (p != null) Box(Modifier.fillMaxHeight().fillMaxWidth((p / 100.0).toFloat().coerceIn(0.02f, 1f)).clip(RoundedCornerShape(4.dp)).background(AnteilsFarben.folge(0)))
                }
                Text(p?.let { Fmt.num(it, 0) } ?: "–", style = MaterialTheme.typography.bodySmall, color = grau, softWrap = false, modifier = Modifier.width(zahlBreite).padding(start = 8.dp))
            }
        }
        // [0.72] Waage der Kennzahlen und Indikatoren aus den Tageskursen, sobald die Stufen da sind
        val waage = FinderVorlagen.wert(d, FinderVorlagen.Feld.WAAGE)
        val rsi = FinderVorlagen.wert(d, FinderVorlagen.Feld.RSI)
        val kennlinie = listOfNotNull(
            // Kurs in der Anzeigewaehrung (der Sammelabruf liefert ihn in Euro)
            d.werte[FinderVorlagen.Feld.KURS]?.let { Fmt.euro(it, 2) },
            waage?.let { S.afWaage(Math.round(it).toInt()) },
            rsi?.let { S.afRsi(Fmt.num(it, 0)) },
            d.werte[FinderVorlagen.Feld.LINIE50]?.let { S.afLinieKurz(50, Fmt.signedPct(it, 1)) },
            d.werte[FinderVorlagen.Feld.LINIE200]?.let { S.afLinieKurz(200, Fmt.signedPct(it, 1)) },
        )
        if (kennlinie.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            PunktZeile(kennlinie, color = grau)
        }
        // Bilanz als eigene Zeile: Ampel und Satz wie auf der Wertpapierseite, darunter F-Score und Altman-Zone
        val bilanzZeile = Aktienfinder.mitBilanz(d.branche) && (d.bilanz != null || (bilanzAktiv && !FinderBilanzSpeicher.vorhanden(d.symbol)))
        if (bilanzZeile) {
            val a = d.bilanz
            Row(Modifier.padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.Top) {
                AmpelPunkt(ampelZeichen(a), ampelFarbe(a), Modifier.padding(end = 8.dp, top = 1.dp))
                Column {
                    Text(
                        if (a != null) S.bkBilanzSatz(a.ordinal, d.bilanzGruende.map { S.bkGrund(it.name) }) else S.afBilanzFolgt,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val zahlen = S.afBilanzZahlen(d.fScore?.let { Fmt.num(it, 0) }, d.zone?.let { S.qsZone(it.name) })
                    if (a != null && zahlen.isNotBlank()) Text(zahlen, style = MaterialTheme.typography.labelSmall, color = grau)
                }
            }
        }
        // [0.77] Marktmacht als eigener Block mit Stufe und Gruenden
        val mm = d.marktmacht?.takeIf { it.stufe != null }
        mm?.let { MarktmachtBlock(it) }
        // Gruende ohne die Bilanz und die Marktmacht, wenn sie schon als eigene Zeile stehen
        val gruende = (if (bilanzZeile) e.gruende.filter { it.kennzahl !in Aktienfinder.BILANZTEIL && it.kennzahl != Kennzahl.BILANZ } else e.gruende)
            .filter { mm == null || it.kennzahl.bereich != Bereich.MARKTMACHT }
        if (gruende.isNotEmpty()) Spacer(Modifier.height(6.dp))
        gruende.forEach { g ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                AmpelPunkt(
                    if (g.gut) AmpelZeichen.GUT else AmpelZeichen.ACHTUNG, if (g.gut) LocalSignal.current.up else LocalSignal.current.warn,
                    Modifier.padding(end = 8.dp),
                )
                Text(grundText(g), style = MaterialTheme.typography.bodySmall)
            }
        }
        // Weitere Scores: Altman-Wert, Beneish, Levermann und Abstand zum Fairwert, soweit geladen
        finderScoreWerte(d, mitPiotroski = false).takeIf { it.isNotEmpty() }?.let { PunktZeile(it, color = grau, modifier = Modifier.padding(top = 6.dp)) }
        Text(S.afDatenlage(Fmt.pct(e.abdeckung * 100, 0)), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 6.dp))
        Text(
            S.afZurAktie, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
            modifier = Modifier.textKlick(0.dp) { onOpen(d.symbol) }.padding(vertical = 10.dp),
        )
    }
}

// Satz zu einem Grund mit dem Wert in der passenden Form.
internal fun grundText(g: Aktienfinder.Grund): String {
    val k = g.kennzahl
    val wert = when (k) {
        Kennzahl.KGV, Kennzahl.KGV_ERWARTET, Kennzahl.KBV, Kennzahl.PEG, Kennzahl.KUV, Kennzahl.EV_EBITDA, Kennzahl.NOTE -> Fmt.num(g.wert, 1)
        Kennzahl.IM_KURS, Kennzahl.FCF_RENDITE, Kennzahl.RENDITE, Kennzahl.MARGE, Kennzahl.LEER -> Fmt.pct(g.wert, 1)
        Kennzahl.STELLUNG -> Fmt.pct(g.wert, if (g.wert < 10.0) 1 else 0)
        Kennzahl.PREIS_BRUTTO, Kennzahl.PREIS_BETRIEB, Kennzahl.BESTAENDIG -> Fmt.pct(g.wert, 0)
        // Das erwartete Wachstum ist auf -50 bis +100 % begrenzt: am Rand steht "ueber" bzw. "unter"
        Kennzahl.WACHSTUM -> if (g.wert >= 100.0) app.tryfolio.i18n.Runde8cTexte.t("af.wachstum.ueber") else if (g.wert <= -50.0) app.tryfolio.i18n.Runde8cTexte.t("af.wachstum.unter") else Fmt.signedPct(g.wert, 0)
        Kennzahl.KURSZIEL, Kennzahl.JAHR -> Fmt.signedPct(g.wert, 0)
        Kennzahl.LINIE200 -> Fmt.pct(abs(g.wert), 0)
        Kennzahl.SCHULDEN -> Fmt.pct(g.wert * 100.0, 0)
        Kennzahl.ERWAEHNUNGEN, Kennzahl.PIOTROSKI, Kennzahl.LAND, Kennzahl.ROHSTOFFE -> Fmt.num(g.wert, 0)
        Kennzahl.BILANZ, Kennzahl.ALTMAN, Kennzahl.BEREINIGT, Kennzahl.INSIDER, Kennzahl.RSI, Kennzahl.LINIE50 -> ""
    }
    val vergleich = g.vergleich?.let { v ->
        when (k) {
            Kennzahl.IM_KURS -> Fmt.pct(v, 1)
            Kennzahl.ERWAEHNUNGEN, Kennzahl.STELLUNG, Kennzahl.BESTAENDIG -> Fmt.num(v, 0)
            Kennzahl.PREIS_BRUTTO, Kennzahl.PREIS_BETRIEB -> Fmt.pct(v, 0)
            Kennzahl.MARGE -> Fmt.pct(v, 1)
            else -> Fmt.num(v, 1)
        }
    }
    if (k == Kennzahl.FCF_RENDITE) return app.tryfolio.i18n.Bewertungsmodelle085Texte.afFcfGrund(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, g.gut, wert)
    return S.afGrund(k.name, g.gut, wert, vergleich)
}
