package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.engine.KongressBestand
import kotlinx.coroutines.launch
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.market.Kongress
import app.tryfolio.market.Politik
import app.tryfolio.market.Portfolioverlauf

// Copytrading: Senat und Regierung und die gemeinsame Seite einer handelnden Person (Repraesentantenhaus,
// Senat, Praesident). Die Daten kommen aus Politik (mitgelieferte Schnappschuesse) und Kongress (Laufzeitabruf).

// Geschaefte mit Kuerzel aus den juengsten Meldungen, neueste zuerst.
private fun neuesteGeschaefte(daten: List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>>, anzahl: Int) =
    daten.flatMap { (m, g) -> g.orEmpty().filter { it.kuerzel != null && it.art != Kongress.Art.TAUSCH }.map { m to it } }
        .sortedWith(compareByDescending<Pair<Kongress.Meldung, Kongress.Geschaeft>> { it.second.datum }.thenByDescending { it.first.datum })
        .take(anzahl)

// Senat

// Ergebnisse je Datenstand merken, damit die Politik-Reiter Personen und Geschaefte nicht bei jedem Wechsel neu
// rechnen. Verglichen wird der Datenstand nach Identitaet.
internal object ListenMerker {
    private val merk = java.util.concurrent.ConcurrentHashMap<String, Pair<Any, Any?>>()

    @Suppress("UNCHECKED_CAST")
    fun <T> von(name: String, stand: Any, rechnen: () -> T): T {
        merk[name]?.let { (s, w) -> if (s === stand) return w as T }
        val w = rechnen()
        merk[name] = stand to w
        return w
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> vorhanden(name: String, stand: Any): T? = merk[name]?.takeIf { it.first === stand }?.second as T?

    fun merken(name: String, stand: Any, wert: Any?) { merk[name] = stand to wert }
}

@Composable
internal fun SenatListe(state: AppState, gefolgt: Set<String>, liste: LazyListState, oeffnen: (String) -> Unit) {
    val d = state.senat
    var suche by rememberSaveable { mutableStateOf("") }
    val personen = remember(d) { d?.let { s -> ListenMerker.von("senat-personen", s) { Politik.personen(s, System.currentTimeMillis()) } }.orEmpty() }
    // Mitglieder und Ehemalige (5.96); die Suche findet auch ausgeblendete Ehemalige
    val bestand = remember(d) { state.kongressMitglieder() }
    val verzeichnis = remember(d) { state.kongressVerzeichnis() }
    val (gezeigt, ehemalige) = remember(personen, suche, verzeichnis) {
        val q = suche.trim()
        val treffer = if (q.isEmpty()) personen else personen.filter { app.tryfolio.engine.Runde9a.namePasst(it.name, q) }
        KongressBestand.aufteilen(
            treffer, { p -> verzeichnis?.senat(p.schluessel.substringBefore('|'), p.schluessel.substringAfter('|', "")) },
            { it.letzte }, System.currentTimeMillis(), q.isNotEmpty(),
        )
    }
    val neueste = remember(d) { d?.let { s -> ListenMerker.von("senat-neueste", s) { neuesteGeschaefte(Politik.daten(s.meldungen.take(40)), 25) } }.orEmpty() }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        val einleitung = S.ersSenatIntro(d?.stand?.let { Fmt.date(Politik.tag(it)) } ?: "")
        if (d == null || personen.isEmpty()) {
            item { EmptyHint(S.copyUnavailable) }
            item { CopyHinweis(einleitung) }
            return@LazyColumn
        }
        item {
            OutlinedTextField(
                value = suche, onValueChange = { suche = it.take(40) }, singleLine = true,
                placeholder = { Text(S.sortName) },
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        if (suche.isBlank()) {
            item { NavRow(S.cuTitel, S.cuNavUnter) { oeffnen(CopyRouten.uebersicht("SENAT")) } }
            item { SectionHeader(S.copyLatestTrades) }
            itemsIndexed(neueste, key = { i, (m, _) -> "sn-$i-${m.docId}" }, contentType = { _, _ -> "geschaeft" }) { zi, (m, g) ->
                MitTrenner(zi > 0) { GeschaeftZeile(state, g, untertitel = Fmt.date(g.datum), person = m.name) { oeffnen(CopyRouten.senator(Politik.SenatMeldung("", m.vorname, m.nachname, eingang = "").person)) } }
            }
            item { SectionHeader(S.copySenators) }
        }
        // Suche ohne Treffer: Hinweis, dass nur Senatoren mit Meldungen geführt werden (Runde 9a, 2504)
        if (suche.isNotBlank() && gezeigt.isEmpty() && ehemalige.isEmpty()) item(key = "keine-treffer") { EmptyHint(app.tryfolio.i18n.Runde9aTexte.t("sn.keine")) }
        itemsIndexed(gezeigt, key = { _, it -> "sp-" + it.schluessel }, contentType = { _, _ -> "senator" }) { zi, p -> MitTrenner(zi > 0) { SenatorZeile(state, bestand, p, gefolgt, oeffnen) } }
        // Ausgeschiedene mit ihren bisherigen Meldungen (5.96)
        if (ehemalige.isNotEmpty()) {
            item { SectionHeader(S.copyFormer) }
            itemsIndexed(ehemalige, key = { _, it -> "se-" + it.schluessel }, contentType = { _, _ -> "senator" }) { zi, p -> MitTrenner(zi > 0) { SenatorZeile(state, bestand, p, gefolgt, oeffnen) } }
        }
        item { CopyFuss(einleitung, S.copySenateNote + " " + S.copyMitgliederNote) }
        item { QuellenAnhang(listOf(CONGRESS_TRADING_MONITOR)) }
    }
}

// Zeile eines Senators, bei Ehemaligen mit Zeitraum (5.96).
@Composable
private fun SenatorZeile(state: AppState, bestand: Any?, p: Politik.Person, gefolgt: Set<String>, oeffnen: (String) -> Unit) {
    val info = remember(bestand, p.schluessel) { Infos.von(state, "n:${p.schluessel}") }
    val foto = remember(bestand, p.schluessel) { Fotos.von(state, "n:${p.schluessel}") }
    val unter = remember(info, p.meldungen.size, p.letzte) {
        listOfNotNull(Infos.kurz(info), Infos.zeitraum(info), S.copyFilings(p.meldungen.size), S.copyLast(Fmt.date(p.letzte))).joinToString(" · ")
    }
    PersonZeile(
        name = p.name,
        unter = unter,
        gefolgt = "n:${p.schluessel}" in gefolgt,
        foto = foto,
    ) { oeffnen(CopyRouten.senator(p.schluessel)) }
}

@Composable
fun SenatorScreen(state: AppState, schluessel: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val meldungen = remember(schluessel) { state.senat?.meldungen?.filter { it.person == schluessel }.orEmpty() }
    val daten = remember(meldungen) { Politik.daten(meldungen) }
    val name = meldungen.maxByOrNull { Politik.tag(it.eingang) }?.name ?: schluessel.split('|').let { "${it.getOrElse(1) { "" }} ${it[0]}".trim() }
    PolitikerSeite(
        state = state, titel = name, untertitel = S.copySenatorOf.takeIf { Infos.von(state, "n:$schluessel") == null }, folgeKey = "n:$schluessel",
        daten = daten, meldungenText = S.copyFilingsAll, papier = daten.filter { it.second == null },
        verlaufBereit = true, verlauf = { alle -> VerlaufLader.kongress(state, "n:$schluessel", alle) },
        hinweis = null, notiz = S.copySenateNote, anhang = listOf(CONGRESS_TRADING_MONITOR), onBack = onBack, onOpen = onOpen, foto = Fotos.von(state, "n:$schluessel"),
        info = Infos.von(state, "n:$schluessel"),
    )
}

// Regierung

@Composable
internal fun RegierungListe(state: AppState, gefolgt: Set<String>, liste: LazyListState, oeffnen: (String) -> Unit) {
    val d = state.regierung
    // Weitere Mitglieder ueber OGE und Weisses Haus (seit 5.91), hoechstens einmal am Tag neu
    val oge by state.ogeRegierung.collectAsStateWithLifecycle()
    var ogeLaedt by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { runCatching { state.ogeLaden() }; ogeLaedt = false }
    val praesidial = rememberPraesidial()
    val praesidialLaedt by PraesidialStatus.laedt.collectAsStateWithLifecycle()
    val netzPd by state.market.netzZaehler.collectAsStateWithLifecycle()
    LaunchedEffect(netzPd) { if (netzPd > 0 && praesidial == null) PraesidialStatus.nochmal() }
    var praesidialOffen by rememberSaveable { mutableStateOf(PraesidialStart.nehmen()) }
    var praesidialAlle by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        if (d == null) {
            item { EmptyHint(S.copyUnavailable) }
            ogePersonen(state, oge, ogeLaedt, gefolgt, oeffnen)
            return@LazyColumn
        }
        item { NavRow(S.cuTitel, S.cuNavUnter) { oeffnen(CopyRouten.uebersicht("REGIERUNG")) } }
        // Scheitert der Abruf der Praesidialdokumente, steht ein Hinweis mit neuem Versuch da statt nichts
        // Beim neuen Versuch steht „Lädt“ da (der Knopf bewirkt sichtbar etwas), danach wieder der Hinweis mit dem Knopf
        if (praesidial == null) item(key = "praesidial-fehler") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                if (praesidialLaedt) {
                    Text(S.loading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(app.tryfolio.i18n.Runde11Texte.t("pd.fehler"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(S.erneutVersuchen, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.textKlick(0.dp) { PraesidialStatus.nochmal() }.padding(vertical = 4.dp))
                }
            }
        }
        praesidialAbschnitt(state, praesidial, praesidialOffen, { praesidialOffen = !praesidialOffen }, praesidialAlle, { praesidialAlle = !praesidialAlle })
        // Auch der Vizepraesident (Bestand aus dem Jahresbericht) steht in der Liste: Der Filter auf Personen ohne Bestand liess
        // nur den Praesidenten uebrig (2510); sein Tipp oeffnet die Bestandsseite.
        itemsIndexed(ListenMerker.von("regierung-personen", d) { d.personen }, key = { _, it -> "r-" + it.id }, contentType = { _, _ -> "regierung-person" }) { zi, p ->
            val foto = remember(p.id) { Fotos.von(state, "r:${p.id}") }
            val anzahl = remember(p) { p.meldungen.sumOf { it.geschaefte.size } }
            val letzte = remember(p) { p.meldungen.maxOfOrNull { Politik.tag(it.eingang.ifBlank { it.unterschrieben }) } ?: 0L }
            // Vermoegen laut Jahresmeldung, soweit ausgewertet (seit 5.92, beim Praesidenten); Amt in eigener Zeile wie bei
            // den weiteren Mitgliedern
            val punkte = listOfNotNull(
                p.vermoegen?.let { vermoegenKurz(it) },
                if (anzahl > 0) S.copyTradesCount(anzahl) else null,
                if (letzte > 0) S.copyLast(Fmt.date(letzte)) else p.bestand?.let { S.copyHoldingsAsOf(Fmt.date(Politik.tag(it.stichtag))) },
            )
            MitTrenner(zi > 0) { RegierungZeile(p.name, amt(p.id), punkte, "r:${p.id}" in gefolgt, foto) { oeffnen(CopyRouten.regierung(p.id)) } }
        }
        ogePersonen(state, oge, ogeLaedt, gefolgt, oeffnen)
        item { CopyFuss(S.copyGovIntro, S.copyGovNote(Fmt.date(Politik.tag(d.stand))) + " " + S.copyPhotosCommons) }
    }
}

// Amt der Person; nach dem Ende der Amtszeit (copytrading/amt.json) mit Datum statt als Gegenwart.
private fun amt(id: String): String? {
    val a = app.tryfolio.market.RegierungOge.amt
    val titel = when (id) {
        a.praesidentId -> S.copyPresident
        a.vizeId -> S.copyVicePresident
        else -> return null
    }
    val heute = app.tryfolio.engine.Uhr.heute().toString()
    return if (a.vorbei(heute)) S.copyAmtBis(titel, Fmt.date(Politik.tag(a.bis))) else titel
}

@Composable
fun RegierungScreen(state: AppState, id: String, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    val p = state.regierung?.personen?.firstOrNull { it.id == id }
    // Mit Bestand aus dem Jahresbericht (Vizepraesident): Bestandsseite, seine wenigen Geschaefte darunter
    if (p?.bestand != null) {
        BestandSeite(state, p, onBack, onOpen)
        return
    }
    val daten = remember(p) { p?.let { Politik.daten(it) }.orEmpty() }
    // Neue Meldungen bei der OGE, die noch nicht ausgelesen in der App stehen (hoechstens einmal am Tag geprueft)
    val neu by state.regierungNeu.collectAsStateWithLifecycle()
    LaunchedEffect(id) { runCatching { state.regierungPruefen(id) } }
    // Nur Meldungen, die neuer sind als die letzte bekannte (eine Jahresmeldung von vor 17 Monaten ist nicht „neu“; Runde 9a, 2512)
    val bekanntBis = p?.meldungen?.maxOfOrNull { Politik.tag(it.eingang.ifBlank { it.unterschrieben }) } ?: 0L
    val offen = neu[id].orEmpty().filter { Politik.tag(it.tag) > bekanntBis }
    val laden = rememberPdfLaden(state)
    PolitikerSeite(
        state = state, titel = p?.name ?: id, untertitel = amt(id), folgeKey = "r:$id",
        daten = daten, meldungenText = S.copyFilingsAll, papier = emptyList(),
        verlaufBereit = p != null, verlauf = { alle -> VerlaufLader.kongress(state, "r:$id", alle) },
        hinweis = null,
        notiz = S.copyGovNote(Fmt.date(Politik.tag(state.regierung?.stand ?: ""))), onBack = onBack, onOpen = onOpen, foto = Fotos.von(state, "r:$id"),
        // Beim Praesidenten: Vermoegen laut Jahresmeldung und seine Truth-Social-Beitraege aus einem unabhaengigen Archiv
        zusatz = if (id == app.tryfolio.market.RegierungOge.amt.praesidentId || offen.isNotEmpty() || p?.vermoegen != null) {
            {
                p?.vermoegen?.let { VermoegenZeile(it, S.vmHinweisOge) }
                if (offen.isNotEmpty()) {
                    NavRow(S.copyOgeNeu2(offen.size, Fmt.date(Politik.tag(offen.first().tag))), S.pdfLaden) { laden(offen.first().pdf) }
                }
                if (id == app.tryfolio.market.RegierungOge.amt.praesidentId) NavRow(S.truthTitle) { oeffnen(CopyRouten.TRUTH) }
            }
        } else null,
        info = Infos.von(state, "r:$id"),
        // Meldungs-Kopf r-<id>-<Nummer>: Nummer in der Liste der Meldungen
        pdf = { m -> m.docId.substringAfterLast('-').toIntOrNull()?.let { p?.meldungen?.getOrNull(it)?.datei }?.takeIf { it.startsWith("http") } },
    )
}

// Bestand laut Jahresbericht (Vizepraesident): Werte mit Spanne, Anteil nach der Mitte der Spanne, Nachbilden.
@Composable
private fun BestandSeite(state: AppState, p: Politik.RPerson, onBack: () -> Unit, onOpen: (String) -> Unit) {
    katalogBereit()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val b = p.bestand ?: return
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    var nachbilden by rememberBlattOffen("PolitikScreen:nachbilden#1")
    val summe = remember(b) { b.positionen.sumOf { it.mitte }.coerceAtLeast(1.0) }
    val sortiertePositionen = remember(b) { b.positionen.sortedByDescending { it.mitte } }
    val gewichte = remember(b) { Politik.gewichte(b, 20) }
    val daten = remember(p) { Politik.daten(p).filter { !it.second.isNullOrEmpty() } }
    val importListe = remember(gewichte) { app.tryfolio.engine.Watchlisten.ausPositionen(gewichte.map { CopyRouten.symbol(it.first) to it.second }, 20) }
    val folgeKey = "r:${p.id}"
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item {
            ScreenHeader(p.name, amt(p.id), onBack, trailing = {
                Row {
                    GlockenKnopf(state, folgeKey, p.name)
                    FolgenKnopf(folgeKey in state.gefolgt(settings)) { state.folgen(folgeKey, it) }
                }
            })
        }
        item { PersonKopfbild(Fotos.von(state, "r:${p.id}"), p.name) }
        item { HinweisInfo(S.copyVanceNote(Fmt.date(Politik.tag(b.stichtag)))) }
        item {
            Kennzahlen(
                listOf(
                    S.copyAsOf to Fmt.date(Politik.tag(b.stichtag)),
                    S.positions to b.positionen.size.toString(),
                    S.value to spanne(b.positionen.sumOf { it.von }, if (b.positionen.any { it.bis == null }) null else b.positionen.sumOf { it.bis ?: 0L }),
                    S.calTrades to p.meldungen.sumOf { it.geschaefte.size }.toString(),
                ),
            )
        }
        if (gewichte.isNotEmpty()) item { ActionLineWide(S.copyReplicate) { nachbilden = true } }
        if (importListe.isNotEmpty()) item { ActionLineWide(app.tryfolio.i18n.Runde24Texte.t("cw.knopf")) { state.watchlisteAusSymbolen(p.name, importListe.map { it.first }, importListe.toMap()) } }
        item { SectionHeader(S.copyHoldings) }
        itemsIndexed(sortiertePositionen, key = { _, pos -> "b-" + pos.n + pos.k }, contentType = { _, _ -> "bestand" }) { zeile, pos ->
            val k = remember(pos.k) { Politik.kuerzel(pos.k) }
            val sym = remember(k) { k?.let { CopyRouten.symbol(it) } }
            val name = remember(k, pos.n) { CopyRouten.name(k, pos.n) }
            val anteil = pos.mitte / summe
            Column {
            if (zeile > 0) Trennlinie()
            Row(
                Modifier.fillMaxWidth().clickable(enabled = sym != null) { sym?.let(onOpen) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (sym != null) InstrumentLogo(state, sym, name, size = 36) else InstrumentAvatar(name, name, size = 36)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    NamenText(name, style = MaterialTheme.typography.titleSmall, zusatz = k?.let { " ($it)" } ?: "")
                    Text(ungeteilt(spanne(pos.von, pos.bis)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                        Box(Modifier.fillMaxWidth(anteil.toFloat().coerceIn(0.01f, 1f)).fillMaxSize().background(positionsFarbe(pos.n + pos.k)))
                    }
                }
                Text(Fmt.pct(anteil * 100, 1), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp), maxLines = 1, softWrap = false)
            }
            }
        }
        if (daten.isNotEmpty()) item { SectionHeader(S.copyAllTrades) }
        daten.forEach { (m, g) ->
            itemsIndexed(g.orEmpty(), key = { i, _ -> "bg-${m.docId}-$i" }, contentType = { _, _ -> "geschaeft" }) { zi, t ->
                MitTrenner(zi > 0) { GeschaeftZeile(state, t, untertitel = Fmt.date(t.datum)) { t.kuerzel?.let { onOpen(CopyRouten.symbol(it)) } } }
            }
        }
        item { Fussnote(S.copyGovNote(Fmt.date(Politik.tag(state.regierung?.stand ?: "")))) }
    }
    if (nachbilden) {
        NachbildenBlatt(
            state = state, titel = p.name, mitAnzahl = false, notiz = S.copyNote(p.name),
            gewichte = { n -> Politik.gewichte(b, maxOf(n, 20)).map { CopyRouten.symbol(it.first) to it.second } },
            namen = { sym -> b.positionen.firstOrNull { Politik.kuerzel(it.k)?.let { k -> CopyRouten.symbol(k) } == sym }?.let { CopyRouten.name(Politik.kuerzel(it.k), it.n) } },
            hochgerechnet = true,
            onDismiss = { nachbilden = false },
        )
    }
}

// Gemeinsame Personenseite

// Vorsatz fuer onOpen: oeffnet die Derivateseite statt einer Wertpapierseite.
internal const val DERIVAT_ROUTE = "derivat:"

// Kurzbeschreibung eines Derivats: Art, Basispreis, Verfall und Zahl der Kontrakte, soweit gemeldet.
internal fun derivatText(d: app.tryfolio.market.Derivate.Derivat): String = when (d.art) {
    app.tryfolio.market.Derivate.Art.STRUKTUR -> S.derivStructured
    app.tryfolio.market.Derivate.Art.SONST -> S.derivOther
    else -> listOfNotNull(
        if (d.art == app.tryfolio.market.Derivate.Art.CALL) S.call else S.put,
        d.strike?.let { S.derivStrike(Fmt.num(it, if (it % 1.0 == 0.0) 0 else 2)) },
        d.verfall?.let { S.derivExpiry(Fmt.date(it)) },
        d.kontrakte?.let { S.derivContracts(Fmt.num(it.toDouble(), 0)) },
    ).joinToString(" · ")
}

// Seite einer handelnden Person (Repraesentantenhaus, Senat, Praesident): Kennzahlen, Verlauf aus den Geschaeften,
// meistgehandelte Werte, alle Geschaefte je Meldung, Nachbilden. daten null heisst: wird noch geladen.
@Composable
internal fun PolitikerSeite(
    state: AppState,
    titel: String,
    untertitel: String?,
    folgeKey: String,
    daten: List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>>?,
    meldungenText: String,
    papier: List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>>,
    verlaufBereit: Boolean,
    verlauf: suspend (List<Kongress.Geschaeft>) -> Portfolioverlauf.KongressVerlauf?,
    hinweis: String?,
    notiz: String?,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    // Quellen mit Nennungspflicht, am Seitenende zugeklappt.
    anhang: List<QuelleLink> = emptyList(),
    meldungenAnzahl: Int = daten?.size ?: 0,
    leer: Boolean = false,
    foto: app.tryfolio.market.Personenbilder.Foto? = null,
    // Eigene Zeile unter den Kennzahlen.
    zusatz: (@Composable () -> Unit)? = null,
    // Partei, Staat und Ausschuesse (seit 5.92).
    info: app.tryfolio.market.Personeninfo.Info? = null,
    // Adresse des Originals einer Meldung als PDF, null ohne (seit 5.92).
    pdf: ((Kongress.Meldung) -> String?)? = null,
) {
    katalogBereit()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val alle = remember(daten) {
        daten.orEmpty().flatMap { (m, g) -> g.orEmpty().map { if (it.eingereicht > 0 || m.datum <= 0) it else it.copy(eingereicht = m.datum) } }
    }
    val posten = remember(alle) { Kongress.posten(alle) }
    // Geschaefte je Meldung, neueste zuerst; einmal sortiert (beim Praesidenten fast 10.000)
    val nachMeldung = remember(daten) { daten.orEmpty().filter { (_, g) -> !g.isNullOrEmpty() }.map { (m, g) -> m to g.orEmpty().sortedByDescending { it.datum } } }
    val kaufSumme = remember(alle) { alle.filter { it.kauf }.sumOf { it.mitte } }
    // Meldeverzug (0.76): Tage vom Geschaeft bis zur Veroeffentlichung der Meldung
    val verzug = remember(alle) { app.tryfolio.engine.KongressKennzahlen.verzug(alle.map { app.tryfolio.engine.KongressKennzahlen.Eintrag(it.datum, it.oeffentlich, it.mitte) }, System.currentTimeMillis()) }
    // Optionen stehen als Unterzweige bei den Aktuellen Positionen; in der Liste der Geschaefte oeffnen sie den Schein
    val derivatScope = androidx.compose.runtime.rememberCoroutineScope()
    val verkaufSumme = remember(alle) { alle.filter { it.verkauf }.sumOf { it.mitte } }
    var nachbilden by rememberBlattOffen("PolitikScreen:nachbilden#2")
    var alleGehandelt by rememberSaveable { mutableStateOf(false) }
    var pv by remember { mutableStateOf<Portfolioverlauf.KongressVerlauf?>(null) }
    var pvLaedt by remember { mutableStateOf(true) }
    LaunchedEffect(folgeKey, verlaufBereit, daten != null) {
        if (!verlaufBereit || daten == null) return@LaunchedEffect
        pv = runCatching { verlauf(alle) }.getOrNull()
        pvLaedt = false
    }
    val pvMarken = remember(pv) { pv?.let { kongressMarken(it) }.orEmpty() }
    var werkzeuge by remember { mutableStateOf(false) }
    var personWerkzeug by remember { mutableStateOf<PortfolioTool?>(null) }
    val werkzeugRueck = rememberWiederkehr()
    // Nettowert der Aktien/ETFs/Optionen (ohne Anleihen): dient fuer vorberechnete Bestaende (Praesident),
    // damit Apple & Co. denselben realen USD/EUR-Wert wie im Handel zeigen statt durch Anleihen aufgeblaeht zu werden.
    val aktienSumme = remember(alle, kaufSumme, verkaufSumme) {
        Portfolioverlauf.aktienNettoUsd(alle).takeIf { it > 0 } ?: (kaufSumme - verkaufSumme).takeIf { it > 0 } ?: kaufSumme
    }
    val aktuelleWerte = remember(pv, aktienSumme) {
        val v = pv
        when {
            v == null -> emptyList()
            v.werte.isNotEmpty() -> v.werte.sortedByDescending { it.usd }
            v.bestand.isNotEmpty() && aktienSumme > 0 -> Portfolioverlauf.werteAusBestand(v.bestand, aktienSumme)
            else -> emptyList()
        }
    }
    var posAlle by remember { mutableStateOf(false) }
    var posEingeklappt by remember { mutableStateOf(emptySet<String>()) }
    val fremdesDepot = rememberFremdesDepot(state, titel, pv, aktienSumme)
    // [0.82] Geschaetzter Bestand (Wert in Dollar, ohne Bestandswerte der Anteil) als Watchlist mit diesen Gewichten
    val importListe = remember(pv) {
        val v = pv
        val paare: List<Pair<String?, Double>> = if (v == null) emptyList()
            else v.werte.takeIf { it.isNotEmpty() }?.map { CopyRouten.symbol(it.kuerzel) to it.usd } ?: v.bestand.map { CopyRouten.symbol(it.first) to it.second }
        app.tryfolio.engine.Watchlisten.ausPositionen(paare, 20)
    }
    val signal = LocalSignal.current
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    val laden = rememberPdfLaden(state)

    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item {
            ScreenHeader(titel, untertitel, onBack, trailing = {
                Row {
                    GlockenKnopf(state, folgeKey, titel)
                    FolgenKnopf(folgeKey in state.gefolgt(settings)) { state.folgen(folgeKey, it) }
                }
            })
        }
        item { PersonKopfbild(foto, titel) }
        info?.let { i -> item(key = "info") { PersonInfoBlock(i) } }
        hinweis?.let { item { CopyHinweis(it) } }
        item {
            Kennzahlen(
                listOf(
                    meldungenText to Fmt.num(meldungenAnzahl.toDouble(), 0),
                    S.calTrades to (if (daten == null) "…" else Fmt.num(alle.size.toDouble(), 0)),
                    S.copyBuysEst to Fmt.dollarKompakt(kaufSumme),
                    S.copySalesEst to Fmt.dollarKompakt(verkaufSumme),
                ),
            )
        }
        if (daten != null && verzug.median != null && verzug.spaet != null) item(key = "meldeverzug") {
            Kennzahlen(
                listOf(
                    S.mvMedian to S.mvTage(verzug.median),
                    S.mvSpaet to Fmt.pct(verzug.spaet * 100, 0),
                    S.mvGeschaefte90 to verzug.geschaefte90.toString(),
                    S.mvVolumen90 to Fmt.dollarKompakt(verzug.volumen90),
                ),
                erklaerungen = mapOf(
                    S.mvMedian to app.tryfolio.i18n.Offene3011Texte.t("mv.medianInfo"),
                    S.mvSpaet to app.tryfolio.i18n.Offene3011Texte.t("mv.spaetInfo"),
                ),
            )
        }
        zusatz?.let { z -> item { z() } }
        if (daten == null && meldungenAnzahl > 0) item { CopyLade() }
        if (posten.any { it.netto > 0 }) item { ActionLineWide(S.copyReplicate) { nachbilden = true } }
        if (importListe.isNotEmpty()) item { ActionLineWide(app.tryfolio.i18n.Runde24Texte.t("cw.knopf")) { state.watchlisteAusSymbolen(titel, importListe.map { it.first }, importListe.toMap()) } }
        if (meldungenAnzahl > 0) {
            item { SectionHeader(S.pvTitle) }
            item {
                val v = pv
                PortfolioKarte(
                    state, titel = titel, haupt = v?.reihe?.takeIf { it.size >= 2 }?.let { it to Portfolioverlauf.Waehrung.USD },
                    laedt = pvLaedt && v == null, hinweis = v?.hinweis ?: app.tryfolio.i18n.Runde9aTexte.pvNote(v?.gemeldet?.takeIf { it >= 0 } ?: alle.size, v?.imVerlauf ?: 0, v?.ohneKurs ?: 0, v?.ohneBestand ?: 0, v?.unstimmig ?: 0),
                    eigener = folgeKey, marken = pvMarken, standardZeitraum = VerlaufZeitraum.MAX,
                    leerText = if (v != null && v.reihe.isEmpty()) (if (v.handel.isEmpty() && alle.isNotEmpty()) app.tryfolio.i18n.Runde9aTexte.t("pv.keinKurs", alle.size.toString()) else S.pvCongressNoBuys) else S.pvNone,
                    kalender = if (alle.isEmpty()) null else { { GeschaeftsKalender(state, alle, onOpen) } },
                )
            }
        }
        // Handelstag gegen Meldetag: wie viel von der Entwicklung bleibt, wenn man erst nach der Meldung nachbildet
        pv?.takeIf { it.abMeldung.size >= 2 }?.let { v -> item(key = "meldetag") { MeldetagKarte(v) } }
        // Aktuelle Positionen (virtualisiert in der LazyColumn) und Werkzeuge mit dem geschaetzten Bestand
        pv?.let { v ->
            if (aktuelleWerte.isNotEmpty() || v.bestand.isNotEmpty()) {
                aktuellePositionen(
                    state = state,
                    werte = aktuelleWerte,
                    bestand = v.bestand,
                    alle = posAlle,
                    onAlle = { posAlle = !posAlle },
                    eingeklappt = posEingeklappt,
                    onUmschalten = { kuerzel -> posEingeklappt = if (kuerzel in posEingeklappt) posEingeklappt - kuerzel else posEingeklappt + kuerzel },
                    onOpen = onOpen,
                )
                item(key = "werkzeuge", contentType = "nav") { NavRow(S.toolsTitle, S.copyToolsRow) { werkzeuge = true } }
            }
        }
        // Auswertung der Geschaefte, sobald sie geladen sind
        if (daten != null && alle.isNotEmpty()) item(key = "auswertung") { AuswertungKarte(state, alle) }
        // Im Preis? (5.92): Lauf der juengsten Kaeufe seit der Meldung
        if (daten != null && alle.any { it.kauf }) item(key = "impreis") { KaeufeImPreis(state, alle, onOpen) }
        // Gekaufte Werte, die heute unter dem Einstiegskurs stehen
        if (daten != null && alle.any { it.kauf || it.verkauf }) item(key = "einstieg") { Column { UnterEinstiegskurs(state, alle, onOpen) } }
        if (posten.isNotEmpty()) {
            item { SectionHeader(S.copyMostTraded) }
            itemsIndexed(if (alleGehandelt) posten else posten.take(12), key = { _, p -> "m-" + p.kuerzel }, contentType = { _, _ -> "posten" }) { zeile, p ->
                val gesamt = (p.kaeufe + p.verkaeufe).coerceAtLeast(1.0)
                val sym = remember(p.kuerzel) { CopyRouten.symbol(p.kuerzel) }
                val name = remember(p.kuerzel, p.name) { CopyRouten.name(p.kuerzel, p.name) }
                Column {
                if (zeile > 0) Trennlinie()
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(sym) }.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InstrumentLogo(state, sym, name, size = 36)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        NamenText(name, zusatz = " (${p.kuerzel})", style = MaterialTheme.typography.titleSmall)
                        PunktText(
                            S.copyBuySellEst(Fmt.dollarKompakt(p.kaeufe), Fmt.dollarKompakt(p.verkaeufe), p.anzahl) + if (p.optionen) " · " + S.copyTypeOption else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(4.dp).clip(RoundedCornerShape(2.dp))) {
                            if (p.kaeufe > 0) Box(Modifier.weight((p.kaeufe / gesamt).toFloat()).fillMaxSize().background(signal.up))
                            if (p.verkaeufe > 0) Box(Modifier.weight((p.verkaeufe / gesamt).toFloat()).fillMaxSize().background(signal.down))
                        }
                    }
                }
                }
            }
            if (posten.size > 12) item(key = "meistgehandelt-mehr", contentType = "pfeil") {
                ListenPfeil(alleGehandelt, label = if (alleGehandelt) S.less else "${S.more} (${posten.size - 12})") { alleGehandelt = !alleGehandelt }
            }
        }
        if (nachMeldung.isNotEmpty()) item { SectionHeader(S.copyAllTrades) }
        nachMeldung.forEach { (m, g) ->
            item(key = "h-${m.docId}", contentType = "meldung-kopf") {
                // Mit bekanntem Original: Tipp laedt das PDF herunter
                val url = pdf?.invoke(m)
                Row(
                    Modifier.fillMaxWidth().then(if (url != null) Modifier.clickable { laden(url) } else Modifier)
                        .padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        S.copyFiledOn(Fmt.date(m.datum)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (url != null) {
                        Text(S.pdfKurz, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link)
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.Outlined.FileDownload, S.pdfLaden,
                            tint = LocalSignal.current.link, modifier = Modifier.padding(start = 4.dp).size(16.dp),
                        )
                    }
                }
            }
            itemsIndexed(g.orEmpty(), key = { i, _ -> "g-${m.docId}-$i" }, contentType = { _, _ -> "geschaeft" }) { zi, t ->
                val d = remember(t) { app.tryfolio.market.Derivate.aus(t) }
                MitTrenner(zi > 0) { GeschaeftZeile(state, t, untertitel = Fmt.date(t.datum)) {
                    val basis = (d?.basis ?: t.kuerzel)?.let { CopyRouten.symbol(it) }
                    // Option mit Basispreis und Verfall: der passende Optionsschein der App, sonst der Basiswert
                    if (basis != null && d != null && d.bewertbar) derivatScope.launch {
                        val id = state.derivatFuerOption(basis, d.art == app.tryfolio.market.Derivate.Art.CALL, d.strike!!, d.verfall!!)
                        onOpen(if (id != null) DERIVAT_ROUTE + id else basis)
                    } else basis?.let { onOpen(it) }
                } }
            }
        }
        if (papier.isNotEmpty()) item { CopyHinweis(S.copyPaper(papier.size, papier.joinToString(", ") { Fmt.date(it.first.datum) })) }
        if (leer) item { EmptyHint(S.copyNoFilings) }
        if (!notiz.isNullOrBlank()) item { Fussnote(notiz) }
        if (anhang.isNotEmpty()) item { QuellenAnhang(anhang) }
    }

    // Werkzeuge der Person: nach einem geoeffneten Wert wieder dasselbe Werkzeug. [0.75] Das Blatt oeffnet sofort, auch
    // solange die Kurse des Bestands fehlen (dann zeigt es, dass es laedt); geschlossen springt es nicht spaeter auf.
    if (werkzeuge) {
        val d = fremdesDepot
        WiederkehrBlatt("personwerkzeuge", werkzeugRueck) { PersonWerkzeuge(
            state, titel, d, onDismiss = { werkzeuge = false; personWerkzeug = null; werkzeugRueck.vergessen() },
            onOpen = { werkzeugRueck.verlassen(); onOpen(it) },
            werkzeug = personWerkzeug, onWerkzeug = { personWerkzeug = it }, sofort = werkzeugRueck.sofort,
        ) }
        if (d != null) BlattBild(werkzeugRueck, "personwerkzeuge") { PersonWerkzeugeBild(state, d, personWerkzeug) }
    }
    if (nachbilden) {
        NachbildenBlatt(
            state = state,
            titel = titel,
            gewichte = { n -> Kongress.gewichte(posten, n).map { CopyRouten.symbol(it.first) to it.second } },
            namen = { sym -> posten.firstOrNull { CopyRouten.symbol(it.kuerzel) == sym }?.let { CopyRouten.name(it.kuerzel, it.name) } },
            hochgerechnet = true,
            mitAnzahl = true,
            notiz = S.copyNote(titel),
            onDismiss = { nachbilden = false },
        )
    }
}

// PDF einer Meldung in den Download-Ordner laden (seit 5.92), mit kurzer Rueckmeldung.
@Composable
internal fun rememberPdfLaden(state: AppState): (String) -> Unit {
    val laden = app.tryfolio.plattform.rememberHerunterladen { ok -> state.showToast(if (ok) S.pdfGestartet else S.pdfFehler) }
    return { url -> laden(url, Politik.dateiname(url)) }
}

// Neuere Senatsmeldungen stammen aus dem Congress Trading Monitor (MIT-Lizenz, verlangt den Lizenzvermerk).
private val CONGRESS_TRADING_MONITOR = QuelleLink("Congress Trading Monitor (MIT)", "https://github.com/kadoa-org/congress-trading-monitor")

// Rendite des nachgebildeten Depots am Handelstag und am Meldetag, im gemeinsamen Zeitraum; der Abstand misst, wie gut sich
// das Depot nach der Meldung nachbilden laesst (klein = gut).
@Composable
private fun MeldetagKarte(v: Portfolioverlauf.KongressVerlauf) {
    val a = remember(v) { Portfolioverlauf.meldeAbstand(v.reihe, v.abMeldung) } ?: return
    val signal = LocalSignal.current
    SectionHeader(app.tryfolio.i18n.Runde6Texte.t("mt.titel"))
    Kennzahlen(
        listOf(
            app.tryfolio.i18n.Runde6Texte.t("mt.handel") to Fmt.signedPct(a.handelstag * 100, 1),
            app.tryfolio.i18n.Runde6Texte.t("mt.melde") to Fmt.signedPct(a.meldetag * 100, 1),
            // Der Abstand ist die Differenz der gezeigten, auf eine Stelle gerundeten Renditen (64,7 minus 61,1 sind 3,6)
            app.tryfolio.i18n.Runde6Texte.t("mt.abstand") to app.tryfolio.i18n.Runde6Texte.t("mt.punkte", Fmt.num(kotlin.math.abs(Portfolioverlauf.abstandGezeigt(a)), 1)),
        ),
    )
    Text(
        app.tryfolio.i18n.Runde6Texte.t("mt.erkl", Fmt.date(a.ab)),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
}
