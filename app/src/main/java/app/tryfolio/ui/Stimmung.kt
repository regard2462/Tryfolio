package app.tryfolio.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import app.tryfolio.engine.Verlaufsdarstellung
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.makroregimeLage
import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.engine.WarnRueckblick
import app.tryfolio.engine.Gesamtstimmung
import app.tryfolio.engine.Stimmungsbarometer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import app.tryfolio.engine.Stimmungsbarometer.Barometer
import app.tryfolio.engine.Stimmungsbarometer.Stufe
import app.tryfolio.i18n.S
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity

// Marktlage im Reiter „Stimmung“ der Seite Maerkte. Ganz oben die Gesamtstimmung (5.95) als Ueberblick, darunter Stimmung:
// Fear & Greed von CNN, alternative.me, AAII-Umfrage, Put/Call der Cboe, Tradestie fuer
// r/wallstreetbets, Sorgen auf Wikipedia, VIX (Yahoo Finance) und sichere Haefen (Aktien gegen Staatsanleihen). Fruehwarnzeichen als Ampeln.
// Ein Tipp zeigt Verlauf und Einzelheiten. Die Quelle steht jeweils direkt bei den Daten.
internal class StimmungsStand(
    val st: AppState.Stimmungen?,
    val stimmung: AppState.Stimmungen?,
    val fw: List<Fruehwarnung.Zeichen>?,
    val pos: List<app.tryfolio.engine.Positionierung.Lage>?,
    val phasen: List<app.tryfolio.engine.Marktphase.Phase>?,
    val putCall: app.tryfolio.engine.WeitereQuellen.PutCall?,
    val gesamt: Gesamtstimmung.Ergebnis?,
    val gesamtLaedt: Boolean,
    val fehlend: Set<String>,
)

@Composable
internal fun rememberStimmungsStand(state: AppState): StimmungsStand {
    var st by remember { mutableStateOf<AppState.Stimmungen?>(null) }
    var fw by remember { mutableStateOf<List<Fruehwarnung.Zeichen>?>(null) }
    // CNN Fear & Greed braucht die Zustimmung; wird sie hier gegeben, holt die Seite die Stimmung gleich neu
    val zugestimmt by app.tryfolio.engine.Quellenwahl.zugestimmtFlow.collectAsStateWithLifecycle()
    val cnnAn = app.tryfolio.engine.Quellenrang.Q.CNNFG in zugestimmt
    LaunchedEffect(cnnAn) {
        val neu = cnnAn && st != null && st?.cnn == null
        st = runCatching { state.stimmungen(neu = neu) }.getOrNull() ?: st ?: AppState.Stimmungen(null, null, null, null)
    }
    LaunchedEffect(Unit) { fw = runCatching { state.fruehwarnung() }.getOrNull().orEmpty() }
    // Sorgen auf Wikipedia kommen langsamer (Wikimedia begrenzt die Abfragen) und werden nachgereicht
    var sorgen by remember { mutableStateOf<Stimmungsbarometer.Barometer?>(null) }
    // Merker: Quelle fertig geladen (Antwort darf auch null sein); fuer die Ladeanzeige der Gesamtstimmung
    var sorgenFertig by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { sorgen = runCatching { state.sorgenBarometer() }.getOrNull(); sorgenFertig = true }
    var pos by remember { mutableStateOf<List<app.tryfolio.engine.Positionierung.Lage>?>(null) }
    LaunchedEffect(Unit) { pos = runCatching { state.positionierung() }.getOrNull().orEmpty() }
    var phasen by remember { mutableStateOf<List<app.tryfolio.engine.Marktphase.Phase>?>(null) }
    LaunchedEffect(Unit) { phasen = runCatching { state.marktphase() }.getOrNull().orEmpty() }
    // Put/Call-Verhaeltnis der Cboe als achtes Barometer
    var putCall by remember { mutableStateOf<app.tryfolio.engine.WeitereQuellen.PutCall?>(null) }
    var putCallFertig by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { putCall = state.putCall(); putCallFertig = true }
    // Zusaetzliche Bestandteile der Gesamtstimmung: VVIX, MOVE, Marktbreite, Umfrage, Margin
    var zusatz by remember { mutableStateOf<Map<String, Gesamtstimmung.Wert>?>(null) }
    LaunchedEffect(Unit) { zusatz = runCatching { state.stimmungZusatz() }.getOrNull().orEmpty() }
    val stimmung = remember(st, sorgen) { st?.let { s -> sorgen?.let { s.copy(sorgen = it) } ?: s } }
    val gesamt = remember(stimmung, fw, pos, zusatz) { stimmung?.let { state.gesamtstimmungAus(it, fw.orEmpty(), pos.orEmpty(), zusatz.orEmpty()) } }
    val gesamtLaedt = stimmung == null || fw == null || pos == null || zusatz == null || !sorgenFertig
    // Barometer, deren Quelle fertig geladen hat und nicht geantwortet hat: sie bleiben als Kachel „Keine Daten“ stehen
    val fehlend = remember(stimmung, sorgenFertig, putCallFertig, putCall) {
        buildSet {
            if (stimmung != null) {
                if (stimmung.cnn == null && stimmung.aktien == null) add("cnn")
                if (stimmung.krypto == null) add("krypto")
                if (stimmung.aaii == null) add("aaii")
                if (stimmung.wsb == null) add("wsb")
                if (stimmung.vix == null) add("vix")
                if (stimmung.sicher == null) add("sicher")
                if (sorgenFertig && stimmung.sorgen == null) add("sorgen")
                if (putCallFertig && putCall?.let { Stimmungsbarometer.putCallBarometer(it) } == null) add("putcall")
            }
        }
    }
    return remember(st, stimmung, fw, pos, phasen, putCall, gesamt, gesamtLaedt, fehlend) {
        StimmungsStand(st, stimmung, fw, pos, phasen, putCall, gesamt, gesamtLaedt, fehlend)
    }
}

// Einzelne Eintraege fuer die LazyColumn, damit nur die sichtbaren Abschnitte aufgebaut und gemessen werden.
internal fun LazyListScope.stimmungsAbschnitte(
    state: AppState,
    daten: StimmungsStand,
    onOpen: (String) -> Unit,
    oeffnen: ((String) -> Unit)? = null,
    onKurven: () -> Unit,
) {
    item(key = "stimmung-inhalt", contentType = "stimmung") {
        StimmungsInhalt(
            daten.stimmung, onOpen, daten.putCall, daten.gesamt, daten.gesamtLaedt,
            fehlend = daten.fehlend, zuTrends = oeffnen?.let { o -> { o("maerkte/trends/reddit") } }, state = state,
            oeffnen = oeffnen,
        )
    }
    item(key = "stimmung-marktphase", contentType = "marktphase") { MarktphaseInhalt(daten.phasen, state, oeffnen) }
    item(key = "stimmung-kursumsatz", contentType = "kursumsatz") { KursUmsatzInhalt(state) }
    item(key = "stimmung-fruehwarn", contentType = "fruehwarn") { FruehwarnInhalt(daten.fw, state, zuKurven = onKurven) }
    item(key = "stimmung-warnrueckblick", contentType = "warnrueckblick") { WarnRueckblickEintrag(state) }
    item(key = "stimmung-kurven-nav", contentType = "nav") { NavRow(S.mkTitel, S.mkUntertitel, onClick = onKurven) }
    item(key = "stimmung-positionierung", contentType = "positionierung") { PositionierungInhalt(daten.pos) }
    item(key = "stimmung-waehrung", contentType = "waehrung") { WaehrungsStaerkeKarte(state) }
    item(key = "stimmung-quellen", contentType = "quellen") {
        QuellenAnhang(stimmungQuellen(daten.st, daten.fw.orEmpty(), daten.putCall, daten.gesamt, cot = !daten.pos.isNullOrEmpty()))
    }
}

@Composable
// oeffnen: Routen der App fuer die Verweise (Trends); ohne bleibt die Verweiszeile weg.
internal fun StimmungsAbschnitt(state: AppState, onOpen: (String) -> Unit, oeffnen: ((String) -> Unit)? = null) {
    val daten = rememberStimmungsStand(state)
    var kurven by rememberBlattOffen("Stimmung:kurven#1")
    StimmungsInhalt(
        daten.stimmung, onOpen, daten.putCall, daten.gesamt, daten.gesamtLaedt, fehlend = daten.fehlend, zuTrends = oeffnen?.let { o -> { o("maerkte/trends/reddit") } }, state = state,
        oeffnen = oeffnen,
    )
    MarktphaseInhalt(daten.phasen, state, oeffnen)
    KursUmsatzInhalt(state) // [0.78] Kurs und Umsatz
    // Zinskurven und VIX-Kurve in eigenem Blatt (seit 5.91); auch Ziel der Verweiszeile unter der Zinskurve
    FruehwarnInhalt(daten.fw, state, zuKurven = { kurven = true })
    WarnRueckblickEintrag(state)
    NavRow(S.mkTitel, S.mkUntertitel) { kurven = true }
    if (kurven) MarktkurvenSheet(state) { kurven = false }
    PositionierungInhalt(daten.pos)
    // [0.84] Waehrungsstaerke (8 Majors) und 2J-Zinsdifferenz gegen 3M-FX-Spot
    WaehrungsStaerkeKarte(state)
    QuellenAnhang(stimmungQuellen(daten.st, daten.fw.orEmpty(), daten.putCall, daten.gesamt, cot = !daten.pos.isNullOrEmpty()))
}

// Quellen der Seite, soweit ihre Bedingungen eine Nennung verlangen oder unklar sind; nur wenn ihre Daten gezeigt werden.
private fun stimmungQuellen(
    st: AppState.Stimmungen?, fw: List<Fruehwarnung.Zeichen>, putCall: app.tryfolio.engine.WeitereQuellen.PutCall?, gesamt: Gesamtstimmung.Ergebnis?,
    cot: Boolean = false,
): List<QuelleLink> {
    val teile = gesamt?.teile?.map { it.schluessel }.orEmpty()
    val zeichen = fw.map { it.schluessel }
    return listOfNotNull(
        QuelleLink("CNN", Stimmungsbarometer.CNN_SEITE).takeIf { st?.cnn != null },
        QuelleLink("AAII", Fruehwarnung.AAII_SEITE).takeIf { st?.aaii != null },
        QuelleLink("alternative.me", Stimmungsbarometer.KRYPTO_SEITE).takeIf { st?.krypto != null },
        QuelleLink("Tradestie", Stimmungsbarometer.WSB_SEITE).takeIf { st?.wsb != null },
        QuelleLink(S.quelleCboe, app.tryfolio.engine.WeitereQuellen.CBOE_SEITE).takeIf {
            st?.vix != null || putCall != null || "vix" in zeichen || "vix" in teile
        },
        // Das BLS verlangt seinen Hinweis bei abgerufenen Daten; er steht wie die anderen Nennungen im Anhang
        fw.firstOrNull { it.schluessel == Fruehwarnung.SAHM && it.abgerufen > 0 }?.let { QuelleLink(S.blsHinweis(Fmt.date(it.abgerufen)), "https://www.bls.gov", BLS_PFLICHTSATZ) },
        QuelleLink("ICE Data Indices, LLC", "https://www.ice.com/indices").takeIf { "hochzins" in zeichen || "hochzins" in teile },
        QuelleLink("University of Michigan", Gesamtstimmung.UMICH_SEITE).takeIf { "umich" in teile },
        fredQuelle("STLFSI4").takeIf { "stress" in zeichen || "stress" in teile },
        fredQuelle("BAMLH0A0HYM2").takeIf { "hochzins" in zeichen || "hochzins" in teile },
        // Die Aufschlaege je Ratingklasse stehen im Hochzins-Zeichen, wenn es sie geladen hat
        *app.tryfolio.engine.KreditSpreads.ZUSATZ.map { (_, id) -> fredQuelle(id).takeIf { fw.any { z -> z.schluessel == "hochzins" && z.zeilen.isNotEmpty() } } }.toTypedArray(),
        fredQuelle(app.tryfolio.engine.Ersatzquellen.MARGIN_REIHE).takeIf { "margin" in zeichen || "margin" in teile },
        fredQuelle("UMCSENT").takeIf { "umich" in zeichen || "umich" in teile },
        // Die CFTC bittet um Nennung
        QuelleLink("CFTC", app.tryfolio.engine.Positionierung.SEITE).takeIf { cot },
    )
}

// Bullen- oder Baerenmarkt (seit 5.9, knapp seit 5.92): je Index eine Zeile mit Ampel, Phase seit wann und Abstand zum
// Hoch. Ein Tipp zeigt zwei Jahre Kursverlauf mit der Schwelle, an der die Phase kippen wuerde, die 200-Tage-Linie und
// das letzte Golden oder Death Cross. Die Erklaerung steht hinter dem Info-Symbol.
@Composable
// oeffnen: Routen der App; ohne fehlt die Zeile "Nachrichten" bei den Branchen.
internal fun MarktphaseInhalt(phasen: List<app.tryfolio.engine.Marktphase.Phase>?, state: AppState? = null, oeffnen: ((String) -> Unit)? = null) {
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth()) {
        if (state != null) MarktInfoKopf(state, "marktphase", S.mpTitel, S.mpHinweis) else MarktInfoKopf(S.mpTitel, S.mpHinweis)
        when {
            phasen == null -> EmptyHint(S.trLaedt)
            // [0.84] Ohne Yahoo Finance gibt es keine Indexkurse: das sagen statt "keine Kurse erreichbar"
            phasen.isEmpty() && app.tryfolio.engine.Quellenwahl.nutzerAus(app.tryfolio.engine.Quellenrang.Q.YAHOO) ->
                EmptyHint(app.tryfolio.i18n.QuellenrangTexte.t("haupt.aus.titel"))
            phasen.isEmpty() -> EmptyHint(S.heatmapLeer)
            else -> {
                val bullen = phasen.count { it.art == app.tryfolio.engine.Marktphase.Art.BULLE && !it.korrektur }
                Text(S.mpGesamt(bullen, phasen.size), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp))
                var offen by remember { mutableStateOf<String?>(null) }
                for (p in phasen) {
                    MarktphaseZeile(p, S.mpIndex(p.schluessel), offen == p.schluessel) { offen = if (offen == p.schluessel) null else p.schluessel }
                }
            }
        }
        if (state != null) BranchenPhasen(state, oeffnen)
        Spacer(Modifier.height(10.dp))
    }
}

// Eine Phasenzeile (Index oder Branche): Ampel, Name, Phase seit wann, Abstand zum Hoch; aufgeklappt Verlauf, 200-Tage-Linie, Kreuz.
@Composable
internal fun MarktphaseZeile(
    p: app.tryfolio.engine.Marktphase.Phase, name: String, auf: Boolean, nachrichten: (@Composable () -> Unit)? = null, onClick: () -> Unit,
) {
    val signal = LocalSignal.current
    val ampel = when {
        p.art == app.tryfolio.engine.Marktphase.Art.BAER -> Fruehwarnung.Ampel.ROT
        p.korrektur -> Fruehwarnung.Ampel.GELB
        else -> Fruehwarnung.Ampel.GRUEN
    }
    val seit = java.time.Instant.ofEpochMilli(p.seit).atZone(java.time.ZoneOffset.UTC).let { java.time.YearMonth.of(it.year, it.monthValue) }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize()
        .padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AmpelPunkt(fwAmpelZeichen(ampel), fwAmpelFarbe(ampel))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(S.mpPhase(p.art.name, p.korrektur, Fmt.monthYear(seit)), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                // [0.84] Scheinbarer Widerspruch (Bulle weit unter dem Rekord, Baer nahe dran): der Abstand zum Tief erklaert die Einstufung
                val bulle = p.art == app.tryfolio.engine.Marktphase.Art.BULLE
                if ((bulle && p.vomHoch <= -20.0) || (!bulle && p.vomHoch > -20.0)) Text(S.mpUeberTief(Fmt.signedPct(p.vomTief, 1)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.signedPct(p.vomHoch, 1), style = MaterialTheme.typography.titleSmall)
                Text(S.mpVomHochKurz, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        StandSeitZeile(p.standSeit, Modifier.padding(start = 30.dp))
        if (auf) {
            Spacer(Modifier.height(6.dp))
            VerlaufFrei(p.verlauf, p.schwelle)
            p.zur200?.let {
                Text(S.mp200(Fmt.signedPct(it, 1)), style = MaterialTheme.typography.bodySmall,
                    color = if (it >= 0) signal.up else signal.down)
            }
            Text(S.mpDetail(p.art.name, Fmt.signedPct(p.vomTief, 1), p.golden, p.kreuzSeit?.let { Fmt.date(it) }),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            nachrichten?.invoke()
        }
    }
}

// Branchen (seit 0.84): je Region eine aufklappbare Zeile unter den Indizes (Branchenphase.REGIONEN: USA, Europa, Global,
// Japan, Kanada); geladen wird erst hier, nicht mit der Seite.
@Composable
private fun BranchenPhasen(state: AppState, oeffnen: ((String) -> Unit)? = null) {
    var daten by remember { mutableStateOf<Map<String, List<app.tryfolio.engine.Marktphase.Phase>>?>(null) }
    LaunchedEffect(Unit) { daten = runCatching { state.branchenphase() }.getOrNull() ?: emptyMap() }
    var regime by remember { mutableStateOf<Map<String, app.tryfolio.engine.Makroregime.Lage>>(emptyMap()) }
    LaunchedEffect(Unit) { regime = runCatching { state.makroregimeLage() }.getOrNull().orEmpty() }
    val d = daten
    // Zahl der Schlagzeilen je Branche fuer die Zeile "Nachrichten" (nur mit Verweis)
    val zahlen = if (oeffnen != null) rememberNewsBranchenZahlen(state) else null
    if (d == null) { EmptyHint(S.trLaedt); return }
    val bp = app.tryfolio.engine.Branchenphase
    val englisch = app.tryfolio.i18n.I18n.lang != app.tryfolio.data.Lang.DE
    var offen by remember { mutableStateOf<String?>(null) }
    for (r in bp.REGIONEN) {
        val phasen = d[r.schluessel].orEmpty()
        if (phasen.isEmpty()) continue
        val liste = r.liste
        val titel = when (r.schluessel) {
            "usa" -> S.mpBranchenUsa
            "europa" -> S.mpBranchenEuropa
            "global" -> S.mpBranchenGlobal
            "japan" -> S.mpBranchenJapan
            else -> S.mpBranchenKanada
        }
        var auf by androidx.compose.runtime.saveable.rememberSaveable(titel) { mutableStateOf(false) }
        val baer = phasen.count { it.art == app.tryfolio.engine.Marktphase.Art.BAER }
        val korr = phasen.count { it.korrektur }
        AufklappZeile(titel, S.mpBranchenUnter(baer, korr, phasen.size), auf) { auf = !auf }
        if (auf) for (p in phasen) {
            val thema = if (oeffnen != null) app.tryfolio.engine.NewsBranchen.themaFuerBranche(p.schluessel) else null
            val nachrichten: (@Composable () -> Unit)? = thema?.let { id ->
                {
                    TeilZeile(
                        app.tryfolio.i18n.NewsBranchenTexte.t(englisch.not(), "bn.zeile"), null, zahlen?.get(id)?.takeIf { it > 0 }?.toString(),
                        MaterialTheme.colorScheme.onSurfaceVariant, false,
                    ) { oeffnen?.invoke("news/branche/$id") }
                }
            }
            MarktphaseZeile(p, bp.name(liste, p.schluessel, englisch), offen == p.schluessel, nachrichten) { offen = if (offen == p.schluessel) null else p.schluessel }
        }
        regime[r.schluessel]?.let { RegimeZeile(state, r.schluessel, liste, it, englisch) }
    }
}

// Positionierung an den Terminmaerkten (seit 5.8, als Balken seit 5.92): oben die Kernaussage, je Markt ein Satz und
// ein Balken, wo die Nettoposition grosser Spekulanten im Vergleich zu drei Jahren steht. Ein Tipp zeigt Verlauf und Zahlen.
@Composable
internal fun PositionierungInhalt(lagen: List<app.tryfolio.engine.Positionierung.Lage>?) {
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth()) {
        MarktInfoKopf(S.cotTitel, S.cotInfo)
        when {
            lagen == null -> EmptyHint(S.trLaedt)
            lagen.isEmpty() -> EmptyHint(S.heatmapLeer)
            else -> {
                val extrem = lagen.filter { it.index >= 80 || it.index <= 20 }.maxByOrNull { kotlin.math.abs(it.index - 50) }
                Text(S.cotKern(extrem?.let { S.cotMarkt(it.schluessel) }, extrem?.index), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp))
                var offen by remember { mutableStateOf<String?>(null) }
                val vorn = lagen.take(app.tryfolio.engine.Positionierung.OFFEN)
                val weitere = lagen.drop(app.tryfolio.engine.Positionierung.OFFEN)
                vorn.forEachIndexed { zi, l -> MitTrenner(zi > 0) { CotZeile(l, offen == l.schluessel) { offen = if (offen == l.schluessel) null else l.schluessel } } }
                if (weitere.isNotEmpty()) {
                    var mehr by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                    AufklappZeile(S.cotWeitere(weitere.size), S.cotWeitereUnter(weitere.count { it.index >= 80 || it.index <= 20 }), mehr) { mehr = !mehr }
                    if (mehr) weitere.forEachIndexed { zi, l -> MitTrenner(zi > 0) { CotZeile(l, offen == l.schluessel) { offen = if (offen == l.schluessel) null else l.schluessel } } }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

// Ein Markt: Name, Satz zum Vergleich mit drei Jahren und Balken; darunter gedaempft die Einordnung gegen das ganze Archiv
// („so stark netto long wie seit … nicht“). Aufgeklappt der Verlauf ueber die ganze Geschichte, Zahlen und Rang.
@Composable
private fun CotZeile(l: app.tryfolio.engine.Positionierung.Lage, auf: Boolean, onClick: () -> Unit) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(S.cotMarkt(l.schluessel), style = MaterialTheme.typography.titleSmall)
                Text(S.cotSatz(l.index), style = MaterialTheme.typography.bodySmall,
                    color = when { l.index >= 80 -> signal.up; l.index <= 20 -> signal.down; else -> grau })
            }
            Spacer(Modifier.width(10.dp))
            PerzentilBalken(l.index, Modifier.width(COT_BALKEN).height(16.dp))
        }
        l.seit?.let { e ->
            Text(
                S.cotSeit(e.art == app.tryfolio.engine.StandSeit.Art.HOCH, l.anteil >= 0, if (e.rekord) jahrVon(e.seit).toString() else Fmt.date(e.seit), e.rekord),
                style = MaterialTheme.typography.labelSmall, color = grau,
            )
        }
        if (auf) {
            Spacer(Modifier.height(6.dp))
            if (l.lang.size > l.verlauf.size) VerlaufFrei(l.lang, 0.0, wertText = { Fmt.signedPct(it, 1) })
            else VerlaufFrei(l.verlauf, 0.0)
            val d = l.anteil - l.vorwoche
            Text(
                S.cotDetail(Fmt.signedPct(l.anteil, 1), (if (d >= 0.05) "+" else if (d <= -0.05) "−" else "±") + Fmt.num(kotlin.math.abs(d), 1), l.index),
                style = MaterialTheme.typography.bodySmall, color = grau,
            )
            l.rang?.let { Text(S.cotRang(it, jahrVon(l.ab)), style = MaterialTheme.typography.bodySmall, color = grau) }
        }
    }
}

private fun jahrVon(ms: Long): Int = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).year

private val COT_BALKEN = 112.dp

// Wo ein Wert von 0 bis 100 liegt: Bahn mit den Randbereichen (unter 20 und ueber 80) eingefaerbt, darauf ein Punkt.
@Composable
private fun PerzentilBalken(index: Int, modifier: Modifier) {
    val signal = LocalSignal.current
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val punkt = MaterialTheme.colorScheme.onSurface
    val rand = MaterialTheme.colorScheme.background
    Canvas(modifier) {
        val h = 6.dp.toPx()
        val y = size.height / 2
        val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
        drawRoundRect(bahn, Offset(0f, y - h / 2), Size(size.width, h), r)
        drawRoundRect(signal.down.copy(alpha = 0.55f), Offset(0f, y - h / 2), Size(size.width * 0.2f, h), r)
        drawRoundRect(signal.up.copy(alpha = 0.55f), Offset(size.width * 0.8f, y - h / 2), Size(size.width * 0.2f, h), r)
        val x = (size.width * index.coerceIn(0, 100) / 100f).coerceIn(h, size.width - h)
        drawCircle(rand, radius = 7.dp.toPx(), center = Offset(x, y))
        drawCircle(punkt, radius = 5.dp.toPx(), center = Offset(x, y))
    }
}

// Eine Kachel der Stimmung: Titel, Barometer, Zeile unter der Skala, Einzelheiten beim Aufklappen.
private class StimmungsKachel(
    val schluessel: String, val name: String, val b: Barometer, val zeile: String,
    // Zahl der Kachel in eigener Spalte rechts statt hinter einem Punkt
    val zahl: String? = null,
    // Titel und Anbieter, wenn sie nicht aus den Texten der Barometer kommen
    val titel: String? = null, val anbieter: String? = null,
    // Quelle ohne Daten: Skala ohne Zeiger, Zeile „Keine Daten“
    val leer: Boolean = false,
    val mehr: @Composable () -> Unit,
)

// null: wird noch geladen.
@Composable
internal fun StimmungsInhalt(
    s: AppState.Stimmungen?, onOpen: (String) -> Unit, putCall: app.tryfolio.engine.WeitereQuellen.PutCall? = null, gesamt: Gesamtstimmung.Ergebnis? = null, gesamtLaedt: Boolean = false,
    // Verweis unter den Wertelisten von r/wallstreetbets zu den meistbesprochenen Werten in den Trends
    zuTrends: (() -> Unit)? = null,
    // Fuer den Rueckblick in der Put/Call-Kachel (Abruf des Archivs); ohne ihn entfaellt der Rueckblick
    state: AppState? = null,
    oeffnen: ((String) -> Unit)? = null,
    // Schluessel der Barometer ohne Daten (cnn, krypto, aaii, wsb, vix, sicher, sorgen, putcall): eine Kachel „Keine Daten“ an ihrem Platz
    fehlend: Set<String> = emptySet(),
) {
    Column(Modifier.fillMaxWidth()) {
        // Die Erklaerung der Barometer steht im aufgeklappten Teil der Gesamtkachel
        MarktInfoKopf(S.sbTitel, null)
        // Ohne Gesamtkachel steht die Erklaerung direkt unter dem Kopf
        if (gesamt == null && !gesamtLaedt) AufklappText(S.sbHinweis, Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp), nachZeile = true)
        // Gesamtstimmung (5.95) als Kachel ueber die volle Breite, fester Platz direkt unter dem Kopf
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
            when {
                gesamt != null -> GesamtKachel(gesamt, gesamtLaedt)
                gesamtLaedt -> GesamtPlatzhalter(state, oeffnen ?: {})
            }
        }
        // Ohne Zustimmung zu CNN steht der eigene Index an seiner Stelle: Satz und Schalter zum Einschalten
        // Auch die anderen Quellen der Barometer (AAII, Cboe, Yahoo) bekommen hier ihren Schalter, wenn sie aus sind
        if (s != null && oeffnen != null) {
            val q = app.tryfolio.engine.Quellenrang.Q
            QuellenAusHinweis(listOfNotNull(q.CNNFG.takeIf { s.cnn == null }, q.AAII, q.CBOE, q.YAHOO), oeffnen, Modifier.padding(bottom = 6.dp))
        }
        val kacheln = if (s == null) emptyList() else listOfNotNull(
            s.cnn?.let { b ->
                StimmungsKachel("cnn", S.sbCnn, b, S.sbStufe(b.stufe.ordinal), zahl = Fmt.num(b.wert, 0)) {
                    Verlaufslinie(b.verlauf)
                    for (t in b.teile) PunktText(
                        S.sbTeil(t.schluessel) + ": " + Fmt.num(t.wert, 0) + "  " + S.sbStufe(t.stufe.ordinal),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } ?: s.aktien?.let { b ->
                // CNN antwortet nicht: der eigene Index (Yahoo und FRED) steht an derselben Stelle
                StimmungsKachel("aktien", S.sbKachel("aktien"), b, S.sbStufe(b.stufe.ordinal), zahl = Fmt.num(b.wert, 0)) {
                    Verlaufslinie(b.verlauf)
                    Text(app.tryfolio.i18n.Rest081Texte.t("st.index"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    for (t in b.teile) PunktText(
                        S.sbTeil(t.schluessel) + ": " + Fmt.num(t.wert, 0) + "  " + S.sbStufe(t.stufe.ordinal),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } ?: leereKachel("cnn", fehlend),
            s.aaii?.let { a ->
                StimmungsKachel("aaii", S.sbAaii, a.barometer, S.sbStufe(a.barometer.stufe.ordinal), zahl = Fmt.num(a.barometer.wert, 0)) {
                    Verlaufslinie(a.barometer.verlauf)
                    Text(S.sbAaiiMehr(Fmt.num(a.woche.bullisch, 1), Fmt.num(a.woche.neutral, 1), Fmt.num(a.woche.baerisch, 1), Fmt.date(a.woche.zeit)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } ?: leereKachel("aaii", fehlend),
            s.krypto?.let { b ->
                StimmungsKachel("krypto", S.sbKrypto, b, S.sbStufe(b.stufe.ordinal), zahl = Fmt.num(b.wert, 0)) {
                    // Ganzes Archiv ab 2018 mit Einordnung; ohne Anschluss an das Archiv nur die geladenen Tage
                    val lang = remember(b) { app.tryfolio.engine.KryptoArchiv.reihe(app.tryfolio.engine.KryptoArchiv.datei, b.verlauf) }
                    if (lang == null) Verlaufslinie(b.verlauf) else {
                        StandSeitZeile(remember(lang) { app.tryfolio.engine.KryptoArchiv.seit(lang) })
                        VerlaufFrei(lang, 50.0, wertText = { Fmt.num(it, 0) }, schwelleGrund = MaterialTheme.colorScheme.surfaceContainer)
                    }
                }
            } ?: leereKachel("krypto", fehlend),
            s.wsb?.let { r ->
                val lage = r.lage
                val anlass = lage?.anlass
                val zuWenig = lage?.unklar == true
                val T = app.tryfolio.i18n.Runde7eTexte
                val grau = MaterialTheme.colorScheme.onSurfaceVariant
                // Zu wenig Kommentare (0.84): eine kurze Zeile ohne Zahl und ohne Zeiger, nie ein geratener Wert
                StimmungsKachel(
                    "wsb", S.sbWsb, r.barometer, if (zuWenig) T.t("wsb.zuwenig") else S.sbStufe(r.barometer.stufe.ordinal),
                    zahl = if (zuWenig) null else Fmt.num(r.barometer.wert, 0), leer = zuWenig,
                ) {
                    anlass?.let { a ->
                        Text(S.sbWsbAnlass(a.ticker, Fmt.signedPct(a.aenderung, 0)), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    val n = lage?.stichprobe ?: 0
                    val tage = (lage?.tage ?: 1).toString()
                    if (zuWenig) Text(T.t("wsb.zuwenig.mehr", n.toString(), Stimmungsbarometer.WSB_MIN_STICHPROBE.toString(), tage), style = MaterialTheme.typography.bodySmall, color = grau)
                    else {
                        Text(T.t("wsb.methode"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(bottom = 6.dp))
                        Text(T.t("wsb.basis", n.toString(), r.werte.size.toString(), tage), style = MaterialTheme.typography.bodySmall, color = grau)
                    }
                    val steigend = r.werte.filter(Stimmungsbarometer::wsbTonPositiv)
                    val fallend = r.werte.filter(Stimmungsbarometer::wsbTonNegativ)
                    val offen = r.werte.filter { !Stimmungsbarometer.wsbTonPositiv(it) && !Stimmungsbarometer.wsbTonNegativ(it) }
                    if (steigend.isNotEmpty()) WsbListe(S.sbWsbSteigend, steigend, r.aenderungen, onOpen)
                    if (fallend.isNotEmpty()) WsbListe(S.sbWsbFallend, fallend, r.aenderungen, onOpen)
                    if (offen.isNotEmpty()) WsbListe(S.sbWsbOffen, offen, r.aenderungen, onOpen)
                    if (zuTrends != null && (steigend.isNotEmpty() || fallend.isNotEmpty() || offen.isNotEmpty())) VerweisText(S.trendsTitel, Modifier.padding(top = 4.dp), zuTrends)
                }
            } ?: leereKachel("wsb", fehlend),
            s.sorgen?.let { b ->
                StimmungsKachel("sorgen", S.sbSorgen, b, S.sbStufe(b.stufe.ordinal), zahl = Fmt.num(b.wert, 0)) {
                    Verlaufslinie(b.verlauf)
                    Text(S.sbSorgenMehr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } ?: leereKachel("sorgen", fehlend),
            s.vix?.let { b ->
                // In der Zeile der VIX-Stand (Schlusskurs wie im Fruehwarnzeichen), der Rang im letzten Jahr steht aufgeklappt
                val vixStand = b.teile.firstOrNull()?.wert
                StimmungsKachel("vix", S.sbVix, b, S.sbStufe(b.stufe.ordinal), zahl = vixStand?.let { "VIX " + Fmt.num(it, 1) } ?: Fmt.num(b.wert, 0)) {
                    Verlaufslinie(b.verlauf)
                    Text(S.ml("vw.vix.rang", listOf(Fmt.num(b.wert, 0))), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(quellenText(S.quelleVixYahoo), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } ?: leereKachel("vix", fehlend),
            s.sicher?.let { b ->
                StimmungsKachel("sicher", S.sbSicher, b, S.sbStufe(b.stufe.ordinal), zahl = Fmt.num(b.wert, 0)) {
                    Verlaufslinie(b.verlauf)
                    Text(S.sbSicherMehr(Fmt.signedPct(b.teile.firstOrNull()?.wert ?: 0.0, 1)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } ?: leereKachel("sicher", fehlend),
            putCall?.let { p -> Stimmungsbarometer.putCallBarometer(p)?.let { b -> p to b } }?.let { (p, b) ->
                val r = Fmt.num(b.teile.first().wert, 2)
                StimmungsKachel("putcall", S.sbPutCall, b, S.sbStufe(b.stufe.ordinal), zahl = r) {
                    Text(S.sbPutCallMehr(r), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        S.wqPcZeile(p.gesamt?.takeIf { p.aktien != null }?.let { Fmt.num(it, 2) }, p.index?.let { Fmt.num(it, 2) }, Fmt.date(p.tag * 86_400_000L)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state != null) PutCallRueckblickTeil(state, b.teile.first().wert)
                }
            } ?: leereKachel("putcall", fehlend),
        )
        when {
            s == null -> EmptyHint(S.trLaedt)
            kacheln.isEmpty() -> { if (gesamt == null && !gesamtLaedt) EmptyHint(S.heatmapLeer) }
            else -> {
                var offen by remember { mutableStateOf(-1) }
                // Alle Kacheln so hoch wie die hoechste, in jeder Reihe und ueber alle Reihen
                var kachelHoehe by remember { mutableStateOf(0) }
                val dichte = LocalDensity.current
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    kacheln.chunked(2).forEachIndexed { reihe, paar ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            paar.forEachIndexed { j, k ->
                                val i = reihe * 2 + j
                                KachelBarometer(
                                    k, i == offen,
                                    Modifier.weight(1f).heightIn(min = with(dichte) { kachelHoehe.toDp() }).onSizeChanged { if (it.height > kachelHoehe) kachelHoehe = it.height },
                                ) { offen = if (offen == i) -1 else i }
                            }
                            if (paar.size == 1) Spacer(Modifier.weight(1f))
                        }
                        // Einzelheiten der gewaehlten Kachel direkt unter ihrer Reihe
                        val k = kacheln.getOrNull(offen)
                        if (k != null && offen / 2 == reihe) {
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer)
                                    .animateContentSize().padding(16.dp),
                            ) {
                                NamenText(k.name, style = MaterialTheme.typography.titleSmall)
                                vergleich(k.b)?.let { PunktText(it) }
                                // Krypto ordnet selbst gegen das ganze Archiv ein
                                if (k.schluessel != "krypto" && k.b.verlauf.lastOrNull()?.second == k.b.wert) StandSeitZeile(k.b.verlauf)
                                Spacer(Modifier.height(6.dp))
                                k.mehr()
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

// Kachel „Keine Daten“ fuer ein Barometer, dessen Quelle nicht geantwortet hat; null, solange die Quelle nicht fehlt.
// [0.84] Quelle je Barometer mit Zustimmungspflicht: ist sie unter Datenquellen aus, sagt die leere Kachel das
internal val KACHEL_QUELLE = mapOf(
    "putcall" to app.tryfolio.engine.Quellenrang.Q.CBOE,
    "cnn" to app.tryfolio.engine.Quellenrang.Q.CNNFG,
    "aaii" to app.tryfolio.engine.Quellenrang.Q.AAII,
    "vix" to app.tryfolio.engine.Quellenrang.Q.YAHOO,
    "sicher" to app.tryfolio.engine.Quellenrang.Q.YAHOO,
)

private fun leereKachel(schluessel: String, fehlend: Set<String>): StimmungsKachel? {
    if (schluessel !in fehlend) return null
    val t = app.tryfolio.i18n.Rest081Texte
    val aus = KACHEL_QUELLE[schluessel]?.takeIf { app.tryfolio.engine.Quellenwahl.nutzerAus(it) }
    val zeile = if (aus != null) t.t("st.aus") else t.t("st.leer")
    val mehr = aus?.let { t.t("st.aus.mehr", app.tryfolio.engine.Quellenrang.name(it, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE)) } ?: t.t("st.leer.mehr")
    return StimmungsKachel(schluessel, S.sbKachel(schluessel), Barometer(50.0, Stufe.NEUTRAL), zeile, leer = true) {
        Text(mehr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Zeile 2 der Kachel: Stufe und Zahl in einer Zeile („Extreme Angst 25“). Reicht die Breite nicht, steht die Stufe kuerzer
// („Extr. Angst 25“, dann „Angst 25“), die Zahl bleibt in der Zeile und die Schrift gleich gross. Zahl und Stufe hängen ueber
// ein geschuetztes Leerzeichen zusammen.
private fun kachelZeile(zeile: String, zahl: String?): List<String> {
    if (zahl == null) return listOf(zeile)
    val extrem = Regex("^Extreme\\s+", RegexOption.IGNORE_CASE)
    return listOf(zeile, zeile.replace(extrem, "Extr. "), zeile.replace(extrem, "")).distinct().map { it + "\u00A0" + zahl }
}

// Genau drei Zeilen: Name, Stufe mit Zahl, Quelle. Skala in der Groesse von 0.80 (72 mal 44, dazu die Zeile fuer 0 und 100).
@Composable
private fun KachelBarometer(k: StimmungsKachel, gewaehlt: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(Radius.card))
            .background(if (gewaehlt) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick).padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 10.dp),
        // [0.84] Text zentriert unter dem Tacho, oben weniger Rand, mehr Abstand zwischen Skala und Text
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Skala(k.b.wert, Modifier.size(width = 72.dp, height = 60.dp), leer = k.leer)
        }
        Spacer(Modifier.height(8.dp))
        val mitte = TextAlign.Center
        NamenText(k.titel ?: S.sbKachel(k.schluessel), style = MaterialTheme.typography.labelLarge.copy(textAlign = mitte))
        PassenderText(
            kachelZeile(k.zeile, k.zahl), style = MaterialTheme.typography.bodySmall.copy(textAlign = mitte),
            color = if (k.leer) MaterialTheme.colorScheme.onSurfaceVariant else stufenFarbe(k.b.stufe),
        )
        NamenText(k.anbieter ?: S.sbAnbieter(k.schluessel), style = MaterialTheme.typography.labelSmall.copy(textAlign = mitte), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Platzhalter der Gesamtkachel mit gleichem Aufbau wie die zugeklappte Kachel, damit beim Erscheinen nichts springt
@Composable
private fun GesamtPlatzhalter(state: AppState?, oeffnen: (String) -> Unit) {
    // Nach der Ladefrist steht der Grund da, keine endlose Ladeanzeige
    val frist = rememberLadeFrist(true)
    if (frist && state != null) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
            Text(S.sgTitel, style = MaterialTheme.typography.labelLarge)
            KeineKurseHinweis(state, oeffnen, app.tryfolio.i18n.Runde12Texte.t("leer.kurse"), Modifier.padding(top = 8.dp))
        }
        return
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(S.sgTitel, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            Box(Modifier.padding(top = 10.dp).size(width = 112.dp, height = 68.dp))
            Text(S.trLaedt, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 6.dp))
            Text(S.sgLaedtNoch, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

// Gewichte als ausgerichtete Liste, Name links, Wert rechtsbuendig; zwei Spalten nur, wenn jeder Eintrag in eine halbe Breite passt
@Composable
private fun GewichtListe(eintraege: List<Pair<String, String>>) {
    val stil = MaterialTheme.typography.bodySmall
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val breite = maxWidth
        // Messung nur neu, wenn sich Eintraege oder Breite aendern
        val zweiSpalten = remember(eintraege, breite) {
            val halb = (breite - 16.dp) / 2
            eintraege.isNotEmpty() && eintraege.all { (name, wert) ->
                val bName = with(dichte) { messer.measure(name, stil, maxLines = 1, softWrap = false).size.width.toDp() }
                val bWert = with(dichte) { messer.measure(wert, stil, maxLines = 1, softWrap = false).size.width.toDp() }
                bName + 8.dp + bWert <= halb
            }
        }
        if (zweiSpalten) {
            // Spaltenweise fuellen, damit die Liste von oben nach unten absteigend gelesen wird
            val teil = (eintraege.size + 1) / 2
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    for ((name, wert) in eintraege.take(teil)) GewichtZeile(name, wert)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    for ((name, wert) in eintraege.drop(teil)) GewichtZeile(name, wert)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                for ((name, wert) in eintraege) GewichtZeile(name, wert)
            }
        }
    }
}

// Eine Zeile der Gewichtsliste, Name darf umbrechen, Wert bleibt einzeilig am rechten Rand
@Composable
private fun GewichtZeile(name: String, wert: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(wert, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
    }
}

// Ruhige Zeile zum Auf- und Zuklappen eines Abschnitts in der Kachel
@Composable
private fun KachelAufklappen(titel: String, inhalt: @Composable () -> Unit) {
    var offen by remember(titel) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (offen) S.less else S.more) { offen = !offen }.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(titel, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        AufklappPfeil(offen)
    }
    if (offen) inhalt()
}

// Gesamtstimmung (5.95) als Kachel ueber die volle Breite, mittig Titel, Barometer und Stufe.
// Ein Tipp auf das Barometer zeigt Zusammensetzung und Gewichte als Liste, kurze Stichpunkte und zum Aufklappen die Rechnung, die Barometer und alle Bestandteile; ein weiterer Tipp klappt zu.
@Composable
private fun GesamtKachel(g: Gesamtstimmung.Ergebnis, laedt: Boolean) {
    var offen by remember { mutableStateOf(false) }
    // Ganze Prozent, die zusammen 100 ergeben (sonst stuende bei Rundung 99 da)
    val ganz = remember(g) { app.tryfolio.engine.Runde7eLogik.ganzProzent(g.gruppen.map { it.second }) }
    fun prozent(schluessel: String, anteil: Double) = Fmt.pct(ganz.getOrNull(g.gruppen.indexOfFirst { it.first == schluessel })?.toDouble() ?: (anteil * 100), 0)
    // Die Tippbestaetigung (kurzes Aufleuchten) gilt der ganzen Kachel, auch wenn nur der Kopf auf- und zuklappt (0.84)
    val tippQuelle = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card))
            .background(if (offen) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer)
            .indication(tippQuelle, androidx.compose.foundation.LocalIndication.current)
            .padding(16.dp),
    ) {
        // Kopf mittig, ein Tipp auf Barometer oder Titel klappt die Zusammensetzung auf und wieder zu
        Column(
            Modifier.fillMaxWidth().clickable(interactionSource = tippQuelle, indication = null, role = Role.Button, onClickLabel = if (offen) S.less else S.more) { offen = !offen },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(S.sgTitel, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            Skala(g.wert, Modifier.padding(top = 10.dp).size(width = 112.dp, height = 80.dp))
            // Wert und Stufe auf eigener Zeile ueber die volle Kachelbreite, ohne Umbruch oder Kuerzung
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.sbStufe(g.stufe.ordinal), style = MaterialTheme.typography.titleMedium, color = stufenFarbe(g.stufe), maxLines = 1, softWrap = false)
                Text(Fmt.num(g.wert, 0), style = MaterialTheme.typography.titleMedium, color = stufenFarbe(g.stufe), maxLines = 1, softWrap = false)
            }
            if (laedt) Text(S.sgLaedtNoch, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        // Inhalt und Hoehe klappen gemeinsam auf und zu (AnimatedVisibility statt if und animateContentSize): die Kachel bleibt beim Zuklappen nicht leer und gross
        AnimatedVisibility(visible = offen, enter = expandVertically(), exit = shrinkVertically()) {
          Column {
            Spacer(Modifier.height(12.dp))
            PunktText(S.sgAnzahl(g.vorhanden, g.moeglich))
            Spacer(Modifier.height(10.dp))
            Text(S.sgGewichte, style = MaterialTheme.typography.labelMedium)
            // Gewichte der Gruppen absteigend als ausgerichtete Liste
            GewichtListe(g.gruppen.sortedByDescending { it.second }.map { S.sgGruppe(it.first) to prozent(it.first, it.second) })
            Spacer(Modifier.height(10.dp))
            // Kurze Stichpunkte sichtbar, Details zum Aufklappen
            StichpunktText(S.sgKurz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KachelAufklappen(S.sgRechnungTitel) {
                StichpunktText(S.sgRechnung, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            KachelAufklappen(S.sgBarometerTitel) {
                // Der erste Absatz von sbHinweis wiederholt die Skala aus sgKurz, daher nur der Rest
                StichpunktText(S.sbHinweis.substringAfter("\n\n"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            KachelAufklappen(S.sgTeileTitel) {
                Column {
                    // Je Gruppe Gewicht und Begruendung, darunter ihre Bestandteile in der Reihenfolge des Ergebnisses
                    for ((k, anteil) in g.gruppen) {
                        Row(Modifier.padding(top = 12.dp)) {
                            NamenText(S.sgGruppe(k), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text(prozent(k, anteil), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                        }
                        Text(S.sgGruppeWarum(k), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        for (t in g.teile.filter { it.gruppe == k }) {
                            // Name in eigener Zeile, er darf an Wortgrenzen umbrechen und enthaelt keinen Wert
                            Text(S.sgTeil(t.schluessel), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(Fmt.num(t.wert, 0), style = MaterialTheme.typography.bodyMedium, color = stufenFarbe(Stimmungsbarometer.stufe(t.wert)), maxLines = 1, softWrap = false)
                                Text(S.sbStufe(Stimmungsbarometer.stufe(t.wert).ordinal), style = MaterialTheme.typography.bodyMedium, color = stufenFarbe(Stimmungsbarometer.stufe(t.wert)), maxLines = 1, softWrap = false)
                            }
                            PunktText(listOfNotNull(sgRohText(t), S.sgGewicht(Fmt.pct(t.anteil * 100, 1)), t.stand.takeIf { it > 0 }?.let { S.sgStand(Fmt.date(it)) }).joinToString("  "))
                            Text(S.sgMethode(t.schluessel), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (g.fehlen.isNotEmpty()) Text(S.sgFehlen(g.fehlen.joinToString(", ") { S.sgTeil(it) }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
          }
        }
    }
}

// Rohwert eines Bestandteils mit Einheit; null, wenn es keinen gibt oder der Wert selbst schon die Zahl ist
private fun sgRohText(t: Gesamtstimmung.Bestandteil): String? {
    val roh = t.roh ?: return null
    return when (t.schluessel) {
        "vix", "vvix", "move", "umich" -> S.sgRoh(t.schluessel, Fmt.num(roh, 1))
        "vix_struktur", "stress", "hochzins" -> S.sgRoh(t.schluessel, Fmt.num(roh, 2))
        "trend_sp500", "trend_dax", "sicher", "cot_sp500", "cot_nasdaq", "margin" -> S.sgRoh(t.schluessel, Fmt.signedPct(roh, 1))
        "breite200" -> S.sgRoh(t.schluessel, Fmt.pct(roh, 0))
        "hochtief" -> S.sgHochTief(roh.toInt(), (t.roh2 ?: 0.0).toInt())
        "zinskurve", "sahm" -> S.sgRoh(t.schluessel, (if (roh >= 0) "+" else "−") + Fmt.num(kotlin.math.abs(roh), 2))
        else -> null
    }
}

// null: wird noch geladen.
@Composable
// zuKurven: Verweiszeile unter der aufgeklappten Zinskurve zu den Marktkurven.
internal fun FruehwarnInhalt(zeichen: List<Fruehwarnung.Zeichen>?, state: AppState? = null, zuKurven: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth()) {
        if (state != null) MarktInfoKopf(state, "fruehwarnung", S.fwTitel, S.fwHinweis) else MarktInfoKopf(S.fwTitel, S.fwHinweis)
        when {
            zeichen == null -> EmptyHint(S.trLaedt)
            zeichen.isEmpty() -> EmptyHint(S.heatmapLeer)
            else -> {
                val rot = zeichen.count { it.ampel == Fruehwarnung.Ampel.ROT }
                val gelb = zeichen.count { it.ampel == Fruehwarnung.Ampel.GELB }
                // Punkte in eigener Zeile, die Zusammenfassung darunter ueber die volle Breite, damit nichts umbricht
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        for (z in zeichen) {
                            AmpelPunkt(fwAmpelZeichen(z.ampel), fwAmpelFarbe(z.ampel), Modifier.padding(end = 6.dp))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(S.fwZusammen(rot, gelb, zeichen.size), style = MaterialTheme.typography.titleSmall)
                }
                var offen by remember { mutableStateOf<String?>(null) }
                for (z in zeichen) {
                    val auf = offen == z.schluessel
                    Column(Modifier.fillMaxWidth().clickable { offen = if (auf) null else z.schluessel }.animateContentSize()
                        .padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AmpelPunkt(fwAmpelZeichen(z.ampel), fwAmpelFarbe(z.ampel))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(S.fwName(z.schluessel), style = MaterialTheme.typography.titleSmall)
                                Text(S.fwLage(z.schluessel, z.ampel.ordinal), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(fwWert(z), style = MaterialTheme.typography.titleSmall, softWrap = false)
                        }
                        // Rueckblick ueber die volle Breite unter Titel und Wert
                        when (z.schluessel) {
                            Fruehwarnung.TREND_DAX -> WarnKurzzeile(WarnRueckblick.TREND, "dax", Modifier.padding(start = 30.dp))
                            Fruehwarnung.TREND_SP500 -> WarnKurzzeile(WarnRueckblick.TREND, modifier = Modifier.padding(start = 30.dp))
                            else -> WarnKurzzeile(z.schluessel, modifier = Modifier.padding(start = 30.dp))
                        }
                        // VIX und VIX gegen VIX3M kommen ueber Yahoo Finance
                        if (z.schluessel == Fruehwarnung.VIX || z.schluessel == Fruehwarnung.VIX_STRUKTUR) {
                            Text(quellenText(S.quelleVixYahoo), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 30.dp, top = 2.dp))
                        }
                        // Nur wenn die Reihe mit dem gezeigten Wert endet
                        if (z.verlauf.lastOrNull()?.second == z.wert) StandSeitZeile(z.verlauf, Modifier.padding(start = 30.dp))
                        if (auf) {
                            // [0.83] Steckbrief der Zinskurve und der Sahm-Regel vor dem Verlauf, die Erklärung kürzt sich auf die Rechnung
                            val steckbrief = when (z.schluessel) { Fruehwarnung.ZINSKURVE -> "zinskurve"; Fruehwarnung.SAHM -> "sahm"; else -> null }
                            if (steckbrief != null) AnalyseSteckbrief(steckbrief, Modifier.padding(top = 8.dp), mitName = false, rand = 0.dp)
                            Spacer(Modifier.height(6.dp))
                            VerlaufFrei(z.verlauf, if (z.schluessel == Fruehwarnung.VIX_STRUKTUR) 1.0 else if (z.schluessel == Fruehwarnung.VIX) 20.0 else if (z.schluessel == Fruehwarnung.VIX_ABSTAND) Fruehwarnung.ABSTAND_SCHWELLE else 0.0)
                            if (z.zeilen.isNotEmpty()) KreditZeilen(z.zeilen)
                            StichpunktText(
                                S.fwErklaerung(z.schluessel).let { if (steckbrief != null) it.substringBefore("\n\n") else it },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (z.schluessel == Fruehwarnung.ZINSKURVE && zuKurven != null) VerweisText(S.mkTitel, Modifier.padding(top = 6.dp), zuKurven)
                        }
                    }
                }
                // Hinweis des BLS zu den abgerufenen Daten steht seit 0.84 im Quellenanhang der Seite (stimmungQuellen)
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

// Wert eines Zeichens in der passenden Einheit.
private fun fwWert(z: Fruehwarnung.Zeichen): String = when (z.schluessel) {
    Fruehwarnung.ZINSKURVE, Fruehwarnung.SAHM -> (if (z.wert >= 0) "+" else "−") + Fmt.num(kotlin.math.abs(z.wert), 2) + " " + S.fwPunkte
    Fruehwarnung.VIX -> Fmt.num(z.wert, 1)
    Fruehwarnung.VIX_STRUKTUR -> Fmt.num(z.wert, 2)
    Fruehwarnung.STRESS -> (if (z.wert >= 0) "+" else "−") + Fmt.num(kotlin.math.abs(z.wert), 2)
    Fruehwarnung.HOCHZINS -> Fmt.num(z.wert, 2) + " " + S.fwPunkte
    else -> (if (z.wert >= 0) "+" else "−") + Fmt.pct(kotlin.math.abs(z.wert), 1)
}

internal fun fwAmpelZeichen(a: Fruehwarnung.Ampel): String = when (a) {
    Fruehwarnung.Ampel.GRUEN -> AmpelZeichen.GUT
    Fruehwarnung.Ampel.GELB -> AmpelZeichen.ACHTUNG
    Fruehwarnung.Ampel.ROT -> AmpelZeichen.KRITISCH
}

@Composable
internal fun fwAmpelFarbe(a: Fruehwarnung.Ampel): Color = when (a) {
    Fruehwarnung.Ampel.GRUEN -> LocalSignal.current.up
    Fruehwarnung.Ampel.GELB -> LocalSignal.current.warn
    Fruehwarnung.Ampel.ROT -> LocalSignal.current.down
}

// Verlauf mit eigener Skala und einer Linie bei schwelle. Ab zehn Punkten eine Linie, darunter je Punkt ein Balken (siehe
// Verlaufsdarstellung). Der Finger liest: Tippen oder Ziehen zeigt Zeit und Wert des naechsten Punkts im Diagramm.
// Ohne Antippen steht da (seit 0.81): letzter Wert am Linienende, Wert der Schwelle am linken Rand ihrer Linie, unter
// dem Chart erstes und letztes Datum (bei Rezessionen dazwischen deren Anfangsjahre) und die Legende der Baender.
@Composable
internal fun VerlaufFrei(
    punkte: List<Pair<Long, Double>>,
    schwelle: Double,
    wertText: (Double) -> String = { Fmt.num(it, 1) },
    zeitText: (Long) -> String = { Fmt.date(it) },
    // ohneLuecken: Punkte in gleichem Abstand statt nach Uhrzeit, damit Naechte und Wochenenden keine langen Geraden ergeben
    ohneLuecken: Boolean = false,
    // Feste Skala (zum Beispiel 0 bis 100), sonst nach den Werten
    skala: ClosedFloatingPointRange<Double>? = null,
    // Hintergrund der Karte: mit ihm steht der Wert der Schwelle auf einem Grund und bleibt lesbar, wo die Kurve ihn kreuzt
    schwelleGrund: Color? = null,
) {
    if (punkte.size < 2) return
    val art = Verlaufsdarstellung.art(punkte.size)
    val farbe = MaterialTheme.colorScheme.onSurface
    val linie = MaterialTheme.colorScheme.outlineVariant
    val schrift = MaterialTheme.colorScheme.onSurfaceVariant
    val klein = MaterialTheme.typography.labelSmall
    val messer = rememberTextMeasurer()
    // Band oben ueber der Linie fuer den letzten Wert (und die Auswahl): mindestens 16 dp, bei grosser Schrift so hoch wie die Zeile plus Luft fuer den Punkt am Linienende,
    // damit die Beschriftung die Linie nie beruehrt
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    val bandH = remember(klein, dichte) { with(dichte) { maxOf(16.dp.toPx(), messer.measure("0", klein).size.height.toFloat() + 3.dp.toPx()).toDp() } }
    var gewaehlt by remember(punkte) { mutableStateOf<Int?>(null) }
    val lo = skala?.start ?: minOf(punkte.minOf { it.second }, schwelle)
    val hi = (skala?.endInclusive ?: maxOf(punkte.maxOf { it.second }, schwelle)).let { if (it - lo < 1e-9) lo + 1 else it }
    val t0 = punkte.first().first
    val t1 = punkte.last().first.coerceAtLeast(t0 + 1L)
    // Naechster Punkt zu einer Stelle x der Breite breite: bei der Linie nach Zeit, bei Balken nach Spalte
    fun naechster(x: Float, breite: Float): Int =
        if (art == Verlaufsdarstellung.Art.LINIE && ohneLuecken) {
            ((x / breite).coerceIn(0f, 1f) * (punkte.size - 1)).roundToInt()
        } else if (art == Verlaufsdarstellung.Art.LINIE) {
            val ziel = t0 + ((x / breite).coerceIn(0f, 1f) * (t1 - t0)).toLong()
            punkte.indices.minByOrNull { kotlin.math.abs(punkte[it].first - ziel) } ?: 0
        } else (x / (breite / punkte.size)).toInt().coerceIn(0, punkte.size - 1)
    // Eine Zeit fuehrt zu einem Platz der Breite breite; ohne Luecken liegen die Punkte nach Platz, eine Zeit also ueber
    // den Platz zwischen ihren Nachbarn
    fun xZeit(t: Long, breite: Float): Float = if (!ohneLuecken) (t - t0).toFloat() / (t1 - t0) * breite else {
        var lo2 = 0
        var hi2 = punkte.size - 1
        while (hi2 - lo2 > 1) { val m = (lo2 + hi2) / 2; if (punkte[m].first <= t) lo2 = m else hi2 = m }
        val a = punkte[lo2].first; val b = punkte[hi2].first
        val f = if (b > a) ((t - a).toFloat() / (b - a)).coerceIn(0f, 1f) else 0f
        (lo2 + f) / (punkte.size - 1) * breite
    }
    Column {
    Canvas(
        Modifier.fillMaxWidth().height(bandH + 52.dp).padding(vertical = 4.dp).fingerLesen(punkte) { p, groesse ->
            gewaehlt = p?.let { naechster(it.x, groesse.width.toFloat()) }
        },
    ) {
        val oben = bandH.toPx()
        fun x(t: Long) = xZeit(t, size.width)
        fun xi(i: Int) = if (ohneLuecken) i.toFloat() / (punkte.size - 1) * size.width else x(punkte[i].first)
        fun y(v: Double) = oben + (size.height - oben) * (1f - ((v.coerceIn(lo, hi) - lo) / (hi - lo)).toFloat())
        drawLine(linie, Offset(0f, y(schwelle)), Offset(size.width, y(schwelle)), strokeWidth = 1.5f)
        val spalte = size.width / punkte.size
        if (art == Verlaufsdarstellung.Art.LINIE) {
            val p = Path()
            punkte.forEachIndexed { i, (_, v) -> if (i == 0) p.moveTo(xi(i), y(v)) else p.lineTo(xi(i), y(v)) }
            drawPath(p, farbe, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            // Letzter Wert in der Farbe der Linie, rechts oben ueber dem Chart; beim Ziehen steht dort die Auswahl
            if (gewaehlt == null) {
                val e = messer.measure(wertText(punkte.last().second), klein.copy(color = farbe))
                drawCircle(farbe, 3.dp.toPx(), Offset(xi(punkte.size - 1).coerceAtMost(size.width - 3.dp.toPx()), y(punkte.last().second)))
                drawText(e, topLeft = Offset((size.width - e.size.width).coerceAtLeast(0f), 0f))
            }
        } else {
            val breite = (spalte * 0.6f).coerceAtMost(24.dp.toPx())
            punkte.forEachIndexed { i, (_, v) ->
                val mitte = spalte * i + spalte / 2
                val yv = y(v)
                val yb = y(lo)
                drawRoundRect(farbe.copy(alpha = if (gewaehlt == i) 1f else 0.7f), Offset(mitte - breite / 2, minOf(yv, yb - 2.dp.toPx())), Size(breite, maxOf(yb - yv, 2.dp.toPx())), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
            }
        }
        // Wert der Schwelle klein am linken Rand ihrer Linie. Er steht dort, wo seine Flaeche weder Linie noch Balken noch
        // den letzten Wert beruehrt: am liebsten links, ueber oder unter der Schwelle, sonst weiter rechts entlang der Schwelle,
        // zuletzt links im freien Band oben (dort verlaeuft die Linie nie). Gezeichnet nach der Kurve, mit Grund.
        run {
            val m = messer.measure(wertText(schwelle), klein.copy(color = schrift))
            val ys = y(schwelle)
            val huelle = VerlaufHuelle(size.width.toInt().coerceAtLeast(1))
            if (art == Verlaufsdarstellung.Art.LINIE) {
                huelle.linie(FloatArray(punkte.size) { xi(it) }, FloatArray(punkte.size) { y(punkte[it].second) })
                val e = messer.measure(wertText(punkte.last().second), klein)
                val r = 3.dp.toPx()
                val ex = xi(punkte.size - 1).coerceAtMost(size.width - r)
                val ey = y(punkte.last().second)
                huelle.rechteck(ex - r, ey - r, ex + r, ey + r)
                if (gewaehlt == null) huelle.rechteck((size.width - e.size.width).coerceAtLeast(0f), 0f, size.width, e.size.height.toFloat())
            } else {
                val breite = (spalte * 0.6f).coerceAtMost(24.dp.toPx())
                punkte.forEachIndexed { i, (_, v) ->
                    val mitte = spalte * i + spalte / 2
                    huelle.rechteck(mitte - breite / 2, minOf(y(v), y(lo) - 2.dp.toPx()), mitte + breite / 2, y(lo))
                }
            }
            val davor = (0 until punkte.size).filter { xi(it) <= m.size.width + 6.dp.toPx() }.map { punkte[it].second }
            val kurveDarueber = davor.isNotEmpty() && davor.average() >= schwelle
            val flaecheB = m.size.width.toFloat() + 4.dp.toPx()
            val st = VerlaufPlatz.stelle(
                huelle, size.width, flaecheB, m.size.height.toFloat(), ys, 1.dp.toPx(),
                untenBevorzugt = art != Verlaufsdarstellung.Art.LINIE || kurveDarueber, maxY = size.height + 2.dp.toPx(),
                rand = 2.dp.toPx(), schritt = 4.dp.toPx(),
            )
            if (schwelleGrund != null) drawRoundRect(schwelleGrund.copy(alpha = 0.9f), Offset(st.x, st.y), Size(flaecheB, m.size.height.toFloat()), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
            drawText(m, topLeft = Offset(st.x + if (schwelleGrund != null) 2.dp.toPx() else 0f, st.y))
        }
        gewaehlt?.let { i ->
            val (t, v) = punkte[i]
            val px = if (art == Verlaufsdarstellung.Art.LINIE) xi(i) else spalte * i + spalte / 2
            drawLine(schrift, Offset(px, oben), Offset(px, size.height), strokeWidth = 1f)
            drawCircle(farbe, 3.dp.toPx(), Offset(px, y(v)))
            val m = messer.measure(zeitText(t) + "  " + wertText(v), klein.copy(color = schrift))
            drawText(m, topLeft = Offset((px - m.size.width / 2).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), 0f))
        }
    }
    // Zeitrand: Balken stehen je Spalte, ihr Zeitrand sind die Zeiten der ersten und letzten Spalte
    val (rl, rr) = zeitRandTexte(t0, t1, false, zeitText, zeitText)
    ZeitRandZeile(t0, t1, rl, rr, xZeit = ::xZeit)
    }
}

private fun vergleich(b: Barometer): String? = listOfNotNull(
    b.vortag?.let { S.sbVortag + " " + Fmt.num(it, 0) },
    b.woche?.let { S.sbWoche + " " + Fmt.num(it, 0) },
    b.monat?.let { S.sbMonat + " " + Fmt.num(it, 0) },
    b.jahr?.let { S.year + " " + Fmt.num(it, 0) },
).takeIf { it.isNotEmpty() }?.joinToString("  ")

@Composable
private fun stufenFarbe(s: Stufe): Color {
    val sig = LocalSignal.current
    return when (s) {
        Stufe.EXTREME_ANGST, Stufe.ANGST -> sig.down
        Stufe.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
        Stufe.GIER, Stufe.EXTREME_GIER -> sig.up
    }
}

// Halbrunde Skala von 0 (links, Angst) bis 100 (rechts, Gier) mit Zeiger.
@Composable
private fun Skala(wert: Double, modifier: Modifier, leer: Boolean = false) {
    val sig = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val zeiger = MaterialTheme.colorScheme.onSurface
    val farben = listOf(sig.down, sig.down.copy(alpha = 0.55f), grau.copy(alpha = 0.6f), sig.up.copy(alpha = 0.55f), sig.up)
    // Grenzen der Stufen wie bei CNN
    val grenzen = listOf(0.0, 25.0, 45.0, 55.0, 75.0, 100.0)
    val messer = rememberTextMeasurer()
    val enden = MaterialTheme.typography.labelSmall.copy(color = grau)
    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            // Unter den Enden des Bogens steht „0“ und „100“; dafuer bleibt eine Textzeile frei
            val ende = messer.measure("100", enden)
            val randH = ende.size.height.toFloat()
            val dicke = (size.height - randH) * 0.16f
            val r = minOf(size.width / 2f, size.height - randH) - dicke / 2f
            val mitte = Offset(size.width / 2f, size.height - randH - dicke / 4f)
            val ecke = Offset(mitte.x - r, mitte.y - r)
            for (i in 0 until 5) {
                val von = 180f + (grenzen[i] / 100.0 * 180.0).toFloat() + 1.5f
                val weite = ((grenzen[i + 1] - grenzen[i]) / 100.0 * 180.0).toFloat() - 3f
                drawArc(farben[i], von, weite, useCenter = false, topLeft = ecke, size = Size(2 * r, 2 * r), style = Stroke(dicke, cap = StrokeCap.Butt))
            }
            // Ohne Daten steht kein Zeiger, nur der Bogen
            if (!leer) {
                val w = (PI * (1.0 - wert.coerceIn(0.0, 100.0) / 100.0)).toFloat()
                val spitze = Offset(mitte.x + cos(w) * r * 0.82f, mitte.y - sin(w) * r * 0.82f)
                drawLine(zeiger, mitte, spitze, strokeWidth = dicke * 0.45f, cap = StrokeCap.Round)
                drawCircle(zeiger, radius = dicke * 0.45f, center = mitte)
            }
            for ((text, mx) in listOf("0" to mitte.x - r, "100" to mitte.x + r)) {
                val m = messer.measure(text, enden)
                drawText(m, topLeft = Offset((mx - m.size.width / 2f).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), mitte.y + dicke / 4f + 1.dp.toPx()))
            }
        }
    }
}

// Verlauf der Stimmungswerte auf der festen Skala von 0 bis 100 mit der Mitte bei 50: Zeitrand, letzter Wert und Mitte
// beschriftet wie bei jedem Verlauf (VerlaufFrei).
@Composable
private fun Verlaufslinie(punkte: List<Pair<Long, Double>>) {
    VerlaufFrei(punkte, 50.0, wertText = { Fmt.num(it, 0) }, skala = 0.0..100.0, schwelleGrund = MaterialTheme.colorScheme.surfaceContainer)
}

@Composable
private fun WsbListe(titel: String, werte: List<Stimmungsbarometer.WsbWert>, aenderungen: Map<String, Double>, onOpen: (String) -> Unit) {
    Text(titel, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
    // Die ersten fuenf, der Rest auf Tipp
    var alle by remember(werte) { mutableStateOf(false) }
    // Je Wert Kuerzel und Kursaenderung ueber fuenf Handelstage (5.94), damit Ton und Kurs nebeneinander stehen;
    // Eintraege umbrechen als Ganzes in die naechste Zeile
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth()) {
        for (w in if (alle) werte else werte.take(5)) Row(
            Modifier.textKlick(0.dp, 14.dp) { onOpen(w.ticker) }.padding(end = 14.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(w.ticker, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link, maxLines = 1, softWrap = false)
            aenderungen[w.ticker.uppercase()]?.let { c ->
                Text(
                    "\u00A0" + Fmt.signedPct(c, 0), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false,
                    color = if (c >= 0) LocalSignal.current.up else LocalSignal.current.down,
                )
            }
        }
    }
    if (werte.size > 5) Text(
        if (alle) S.less else S.bbAlle(werte.size), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
        modifier = Modifier.textKlick(0.dp) { alle = !alle }.padding(vertical = 6.dp),
    )
}
