package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.ImportFormate
import app.tryfolio.i18n.ImportTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.EigeneImporte
import app.tryfolio.market.TranskriptPaket
import app.tryfolio.plattform.rememberOeffnenQuelle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Importbereich fuer eigene Dateien: ein Eintrag je Format (Dateiwahl), Erkennung am Inhalt, Vorschau mit
// Spaltenzuordnung und Fehlern je Zeile, darunter die gespeicherten Importe mit Loeschen. Am Desktop nimmt der Bereich auch
// Dateien per Ziehen an (ImportAblage).

// Uebergabe fuer abgelegte Dateien (Desktop): Der Bereich meldet sich an, solange er offen ist.
object ImportAblage {
    @Volatile var beiAblage: ((name: String, daten: ByteArray) -> Unit)? = null

    // Dateien ueber der Grenze fuer den Import im Speicher (Transkripte des Datensatzes): Quelle statt Bytes. Die Quelle gehoert dem Empfaenger.
    @Volatile var beiGrosseAblage: ((name: String, quelle: app.tryfolio.engine.ParquetQuelle) -> Unit)? = null

    fun grosseAblegen(name: String, quelle: app.tryfolio.engine.ParquetQuelle): Boolean {
        val h = beiGrosseAblage ?: return false
        h(name, quelle)
        return true
    }

    // Von der Plattform aufgerufen; false, wenn gerade kein Importbereich offen ist
    fun ablegen(name: String, daten: ByteArray): Boolean {
        val h = beiAblage ?: return false
        h(name, daten)
        return true
    }
}

@Composable
fun ImportBereich(state: AppState, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val eintraege by EigeneImporte.eintraege.collectAsStateWithLifecycle()
    var sitzung by remember { mutableStateOf<ImportFormate.Sitzung?>(null) }
    var dateiname by remember { mutableStateOf("") }
    var gewuenscht by remember { mutableStateOf<String?>(null) }
    var transkript by remember { mutableStateOf<app.tryfolio.engine.ImportTranskript.Dokument?>(null) }
    var fundAbruf by remember { mutableStateOf(false) }

    // Abgelegte Dateien (Desktop) warten, bis die vorige Vorschau geschlossen ist
    val warte = remember { androidx.compose.runtime.mutableStateListOf<Pair<String, ByteArray>>() }

    fun oeffnen(format: String?, name: String, daten: ByteArray?) {
        if (daten == null || daten.isEmpty()) { state.showToast(ImportTexte.t("unlesbar")); return }
        if (daten.size > ImportFormate.MAX_BYTES) { state.showToast(ImportTexte.t("zuGross")); return }
        scope.launch {
            val s = withContext(Dispatchers.Default) { runCatching { ImportFormate.oeffnen(format, name, daten) }.getOrNull() }
            if (s == null) {
                val g = ImportFormate.fehlerGrund
                state.showToast(if (g != null) ImportTexte.t(g.first, g.second) else ImportTexte.t(if (format == null) "nichtErkannt" else "unlesbar"))
            } else { dateiname = name; sitzung = s }
        }
    }

    // Gewaehlte Datei: die Transkripte des Datensatzes (Parquet, mehrere GB) werden Gruppe fuer Gruppe gelesen, alles andere, soweit klein
    // genug, in den Speicher geholt und wie bisher geoeffnet
    fun quelleOeffnen(format: String?, name: String, quelle: app.tryfolio.engine.ParquetQuelle?) {
        if (quelle == null) { state.showToast(ImportTexte.t("unlesbar")); return }
        state.transkriptDateiImport(quelle) { q ->
            val gross = q.laenge > ImportFormate.MAX_BYTES
            val daten = if (!gross && q.laenge > 0) runCatching { q.lesen(0, q.laenge.toInt()) }.getOrNull() else null
            q.schliessen()
            if (gross) state.showToast(ImportTexte.t("zuGross")) else oeffnen(format, name, daten)
        }
    }

    val waehlen = rememberOeffnenQuelle { name, quelle -> quelleOeffnen(gewuenscht, name, quelle) }
    // Dateien per Ziehen (Desktop): das Format wird erkannt
    DisposableEffect(Unit) {
        ImportAblage.beiAblage = { name, daten -> warte.add(name to daten) }
        ImportAblage.beiGrosseAblage = { name, quelle -> quelleOeffnen(null, name, quelle) }
        onDispose { ImportAblage.beiAblage = null; ImportAblage.beiGrosseAblage = null }
    }
    val paket by TranskriptPaket.zustand.collectAsStateWithLifecycle()
    LaunchedEffect(sitzung, warte.size) {
        if (sitzung == null && warte.isNotEmpty()) { val (n, d) = warte.removeAt(0); oeffnen(null, n, d) }
    }

    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward },
        state = liste,
    ) {
        item(key = "kopf", contentType = "kopf") {
            Column {
                ScreenHeader(ImportTexte.t("titel"), null, onBack)
                Text(
                    ImportTexte.t("einleitung"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
        }
        (paket as? TranskriptPaket.Zustand.Laedt)?.let { z ->
            item(key = "transkript-import", contentType = "zeile") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(S.transkriptLaedt(megabyte(z.gelesen), megabyte(z.gesamt)), style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(
                            progress = { if (z.gesamt > 0) (z.gelesen.toFloat() / z.gesamt).coerceIn(0f, 1f) else 0f },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        )
                    }
                    TextButton(onClick = { state.transkriptImportAbbrechen() }) { Text(S.transkriptAbbrechen) }
                }
            }
        }
        item(key = "auto", contentType = "zeile") {
            NavRow(ImportTexte.t("waehlen"), ImportTexte.t("waehlenHinweis")) { gewuenscht = null; waehlen() }
        }
        items(ImportFormate.ALLE, key = { "format-$it" }, contentType = { "zeile" }) { f ->
            NavRow(ImportTexte.t("format.$f"), ImportTexte.t("format.$f.hinweis")) { gewuenscht = f; waehlen() }
        }
        item(key = "fund-abruf", contentType = "zeile") {
            NavRow(ImportTexte.t("fund.abrufTitel"), ImportTexte.t("fund.abrufHinweis")) { fundAbruf = true }
        }
        item(key = "gespeichert-kopf", contentType = "kopf") { SectionHeader(ImportTexte.t("gespeichertTitel")) }
        if (eintraege.isEmpty()) item(key = "keine", contentType = "text") {
            Text(
                ImportTexte.t("keine"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        items(eintraege, key = { "e-" + it.art + "/" + it.id }, contentType = { "eintrag" }) { e ->
            val oeffnenTipp: (() -> Unit)? = when (e.art) {
                EigeneImporte.Art.TRANSKRIPT -> ({ transkript = EigeneImporte.lesen(e.art, e.id)?.let { app.tryfolio.engine.ImportTranskript.dekodieren(it) } })
                EigeneImporte.Art.ANLEIHEN -> null
                else -> null
            }
            Row(
                Modifier.fillMaxWidth().then(if (oeffnenTipp != null) Modifier.clickable(onClick = oeffnenTipp) else Modifier).padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(e.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        listOf(ImportTexte.t("format." + e.art), e.kennung, e.anzahl.toString(), e.zeitraum).filter { it.isNotBlank() }.joinToString(PUNKT),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    ImportTexte.t("loeschen"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                    modifier = Modifier.textKlick(8.dp, role = Role.Button) {
                        EigeneImporte.loeschen(e.art, e.id)
                        state.showToast(ImportTexte.t("geloescht"))
                    }.padding(8.dp),
                )
            }
        }
        item(key = "ende", contentType = "ende") { Spacer(Modifier.height(40.dp)) }
    }

    if (fundAbruf) FundamentalAbruf(state) { fundAbruf = false }
    transkript?.let { d -> TranskriptBlatt(app.tryfolio.engine.ImportTranskript.protokoll(d), state, d.titel) { transkript = null } }
    sitzung?.let { s ->
        ImportVorschau(
            s, dateiname,
            speichern = {
                scope.launch {
                    val n = withContext(Dispatchers.Default) { runCatching { s.speichern() }.getOrDefault(0) }
                    sitzung = null
                    state.showToast(if (n > 0) ImportTexte.t("gespeichert", n.toString()) else ImportTexte.t("nichtGespeichert"))
                }
            },
            zu = { sitzung = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportVorschau(s: ImportFormate.Sitzung, dateiname: String, speichern: () -> Unit, zu: () -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    var modell by remember { mutableStateOf<ImportFormate.Modell?>(null) }
    LaunchedEffect(tick) { modell = withContext(Dispatchers.Default) { runCatching { s.modell() }.getOrNull() } }
    ModalBottomSheet(
        onDismissRequest = zu,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        val m = modell
        LazyColumn(Modifier.fillMaxWidth()) {
            item(key = "kopf", contentType = "kopf") {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(ImportTexte.t("format." + s.format), style = MaterialTheme.typography.headlineSmall)
                    Text(dateiname, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (m != null && m.erkannt.isNotBlank()) Text(ImportTexte.t("erkannt", m.erkannt), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (m == null) return@LazyColumn
            if (m.parameter.isNotEmpty()) items(m.parameter, key = { "p-" + it.id }, contentType = { "param" }) { p ->
                var text by remember(p.id) { mutableStateOf(p.wert) }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; s.parameter(p.id, it); tick++ },
                    label = { Text(ImportTexte.t("param." + p.id)) },
                    shape = RoundedCornerShape(Radius.field),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            if (m.spalten.isNotEmpty()) {
                item(key = "spalten-kopf", contentType = "kopf") { Zwischenkopf(ImportTexte.t("spalten")) }
                items(m.felder, key = { "f-" + it.id }, contentType = { "feld" }) { f ->
                    var offen by remember { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth().clickable { offen = true }.padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(ImportTexte.t("feld." + f.id) + if (f.pflicht) " *" else "", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(
                            m.spalten.getOrNull(f.spalte)?.ifBlank { null } ?: ImportTexte.t("nichtZugeordnet"),
                            style = MaterialTheme.typography.titleSmall,
                            color = if (f.spalte < 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                        DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
                            DropdownMenuItem(text = { Text(ImportTexte.t("nichtZugeordnet")) }, onClick = { offen = false; s.spalte(f.id, null); tick++ })
                            m.spalten.forEachIndexed { i, n ->
                                if (n.isNotBlank()) DropdownMenuItem(text = { Text(n) }, onClick = { offen = false; s.spalte(f.id, i); tick++ })
                            }
                        }
                    }
                }
            }
            if (m.zeilen.isNotEmpty()) item(key = "vorschau", contentType = "vorschau") {
                // Spaltenbreite nach dem laengsten Text, damit die Spalten untereinander stehen
                val spaltenZahl = maxOf(m.kopf.size, m.zeilen.maxOfOrNull { it.size } ?: 0)
                val breiten = List(spaltenZahl) { c -> ((listOf(m.kopf.getOrElse(c) { "" }) + m.zeilen.map { it.getOrElse(c) { "" } }).maxOf { it.length } * 8 + 20).coerceAtLeast(72) }
                Column(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                    if (m.kopf.isNotEmpty()) Row { m.kopf.forEachIndexed { c, t -> Zelle(t, true, breiten[c]) } }
                    m.zeilen.forEach { z -> Row { z.forEachIndexed { c, t -> Zelle(t, false, breiten[c]) } } }
                }
            }
            if (m.summe.isNotEmpty()) item(key = "summe", contentType = "summe") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    m.summe.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            if (m.fehlerGesamt > 0) item(key = "fehler", contentType = "fehler") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                    Text(ImportTexte.t("fehlerKopf", m.fehlerGesamt.toString()), style = MaterialTheme.typography.titleSmall, color = LocalSignal.current.down)
                    m.fehler.forEach { f ->
                        Text(
                            ImportTexte.t("fehlerZeile", f.zeile.toString(), ImportTexte.t("fehler." + f.grund, f.wert)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (m.fehlerGesamt > m.fehler.size) Text("+" + (m.fehlerGesamt - m.fehler.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item(key = "knoepfe", contentType = "knoepfe") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)) {
                    TextButton(onClick = zu) { Text(ImportTexte.t("abbrechen")) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = speichern, enabled = m.bereit) { Text(ImportTexte.t("importieren")) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun Zelle(text: String, kopf: Boolean, breite: Int) {
    Text(
        text, style = if (kopf) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
        color = if (kopf) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        maxLines = 1, softWrap = false,
        modifier = Modifier.width(breite.dp).padding(end = 12.dp, top = 3.dp, bottom = 3.dp),
    )
}

// Kennung des FMP-Schluessels in AppState.schluesselSetzen
const val FMP_SCHLUESSEL = "fmp_schluessel"

// Fundamentaldaten mit dem eigenen Schluessel abrufen (engine/ImportFundamental.kt): Anbieter waehlen, Schluessel und Kuerzel
// eintragen. Der Schluessel liegt im Tresor des Geraets (FMP neu, EODHD derselbe wie fuer die Nachrichten) und steht in keiner Meldung.
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FundamentalAbruf(state: AppState, zu: () -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var anbieter by remember { mutableStateOf("fmp") }
    var schluessel by remember(anbieter) { mutableStateOf(if (anbieter == "eodhd") settings.keyEodhd else settings.keyFmp) }
    var symbol by remember { mutableStateOf("") }
    var laeuft by remember { mutableStateOf(false) }
    var meldung by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = zu,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text(ImportTexte.t("fund.abrufTitel"), style = MaterialTheme.typography.headlineSmall)
            Text(ImportTexte.t("fund.hinweis"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                app.tryfolio.engine.ImportFundamental.ADAPTER.forEach { id ->
                    Chip(if (id == "fmp") "Financial Modeling Prep" else "EODHD", anbieter == id) { anbieter = id; meldung = "" }
                }
            }
            OutlinedTextField(
                value = schluessel, onValueChange = { schluessel = it },
                label = { Text(ImportTexte.t("fund.schluessel")) },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                singleLine = true, shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
            OutlinedTextField(
                value = symbol, onValueChange = { symbol = app.tryfolio.engine.ImportKern.kennung(it, 16) },
                label = { Text(ImportTexte.t("param.symbol")) },
                singleLine = true, shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            if (meldung.isNotEmpty()) Text(meldung, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                TextButton(onClick = zu) { Text(ImportTexte.t("abbrechen")) }
                Spacer(Modifier.weight(1f))
                TextButton(
                    enabled = !laeuft && schluessel.isNotBlank() && symbol.isNotBlank(),
                    onClick = {
                        laeuft = true
                        meldung = ImportTexte.t("fund.laeuft")
                        val k = schluessel
                        // Der Schluessel wird nur gespeichert, wenn er sich geaendert hat
                        val alt = if (anbieter == "eodhd") settings.keyEodhd else settings.keyFmp
                        if (k.trim() != alt) state.schluesselSetzen(if (anbieter == "eodhd") app.tryfolio.market.Abrufkontingent.EODHD else FMP_SCHLUESSEL, k)
                        scope.launch {
                            val r = state.fundamentalAbrufen(anbieter, symbol, k)
                            laeuft = false
                            meldung = if (r.startsWith("ok:")) ImportTexte.t("fund.ok", r.removePrefix("ok:")) else ImportTexte.t("fund.fehler.$r")
                        }
                    },
                ) { Text(ImportTexte.t("fund.abrufen")) }
            }
        }
    }
}
