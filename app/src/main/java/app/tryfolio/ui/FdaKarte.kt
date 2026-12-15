package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.FdaAnzeige
import app.tryfolio.engine.ListenKern
import app.tryfolio.market.Fda
import app.tryfolio.i18n.S
import app.tryfolio.market.Politik

// Zulassungen und Rueckrufe der FDA (seit 5.9) bei Pharma-, Biotech- und Medizintechnik-Aktien: die letzten zwoelf
// Monate. Kernzeile mit den Zahlen, Zeitleiste der Zulassungen, je Marke eine Zeile; Rueckrufe je Produkt und Grund eine
// Zeile mit Klasse als Pille, die volle Beschreibung der FDA erst nach einem Tipp (0.80).
@Composable
internal fun FdaKarte(state: AppState, symbol: String, firma: String, merker: SeitenMerker? = null) {
    val alle by state.fda.collectAsStateWithLifecycle()
    LaunchedEffect(symbol, firma) { runCatching { state.fdaLaden(symbol, firma) } }
    val e = alle[symbol]
    // Kopf, Zulassungen, Rueckrufe und Fuss als einzelne Modelle: auf der Seite je Zeile ein Eintrag der LazyColumn
    val modelle = remember(e, symbol, merker) { e?.let { fdaModelle(merker, it) } }
    ModellAusgabe(merker, "fda-kopf", modelle?.get(0))
    ModellAusgabe(merker, "fda-zul", modelle?.get(1))
    ModellAusgabe(merker, "fda-rueck", modelle?.get(2))
    ModellAusgabe(merker, "fda-fuss", modelle?.get(3))
    // Quelle am Seitenende statt im Inhalt
    if (e != null && (e.zulassungen.isNotEmpty() || e.rueckrufe.isNotEmpty())) QuellenMelden(QuelleLink("openFDA (api.fda.gov)", "https://open.fda.gov"))
}

internal fun LazyListScope.fdaAbschnitte(merker: SeitenMerker) {
    listenAbschnitt(merker, "fda-kopf")
    listenAbschnitt(merker, "fda-zul")
    listenAbschnitt(merker, "fda-rueck")
    listenAbschnitt(merker, "fda-fuss")
}


private fun fdaTag(iso: String) = Politik.tag(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

// Kleine Pille: ein kurzes Wort auf getoenter Flaeche, bricht nie um
@Composable
private fun FdaPille(text: String, flaeche: Color) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(flaeche).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
    }
}

// Kernzeile: Zahl der Zulassungen und der Rueckrufe in den letzten zwoelf Monaten
@Composable
private fun FdaKern(zulassungen: Int, rueckrufe: Int) {
    PunktText(
        S.fdaZahlZulassungen(zulassungen) + PUNKT + S.fdaZahlRueckrufe(rueckrufe) + PUNKT + app.tryfolio.i18n.DiagrammTexte.t("fda.monate"),
        Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
    )
}

// Zeitleiste ueber zwoelf Kalendermonate: ein Punkt je Zulassung, Punkte am selben Ort stapeln sich nach oben
@Composable
private fun FdaZeitleiste(achse: FdaAnzeige.Achse, tage: List<String>) {
    val linie = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    val punkt = MaterialTheme.colorScheme.primary
    val lagen = remember(tage, achse) { tage.mapNotNull { FdaAnzeige.position(it, achse) }.sorted() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(34.dp)) {
            val basis = size.height - 6.dp.toPx()
            val strich = 1.5.dp.toPx()
            drawLine(linie, Offset(0f, basis), Offset(size.width, basis), strich)
            for (i in 0..12) {
                val x = size.width * i / 12f
                drawLine(linie, Offset(x, basis - 3.dp.toPx()), Offset(x, basis + 3.dp.toPx()), strich)
            }
            val r = 4.5.dp.toPx()
            val gestapelt = ArrayList<Float>()
            for (p in lagen) {
                val x = size.width * p
                val lage = gestapelt.count { ox -> kotlin.math.abs(ox - x) < 2 * r }
                gestapelt.add(x)
                drawCircle(punkt, r, Offset(x, basis - r - 2.dp.toPx() - lage * (2 * r - 1.dp.toPx())))
            }
        }
        // Beschriftung alle drei Monate am Monatsanfang
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            for (q in 0 until 4) {
                val tag = achse.monat(q * 3).withDayOfMonth(15).atTime(12, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
                Box(Modifier.weight(1f)) {
                    // Das Jahr steht am ersten Monat
                    Text(
                        Fmt.monthShort(tag) + if (q == 0) " " + achse.monat(0).year else "",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}

// Eine Zeile je Marke: Name links, Datum rechts, darunter Wirkstoff und Pillen fuer Art und Haeufigkeit
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZulassungsZeileAnzeige(z: FdaAnzeige.ZulassungsZeile) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val neutral = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Text(z.marke, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(fdaTag(z.tag), style = MaterialTheme.typography.bodyMedium, color = grau, maxLines = 1, softWrap = false)
        }
        FlowRow(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (z.wirkstoff.isNotBlank()) Text(z.wirkstoff, style = MaterialTheme.typography.bodySmall, color = grau)
            z.arten.forEach { FdaPille(S.fdaArt(it.name, false), if (it == Fda.Art.NEU) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else neutral) }
            if (z.vorrang) FdaPille(S.fdaVorrang, neutral)
            if (z.anzahl > 1) FdaPille(S.fdaMehrfach(z.anzahl), neutral)
        }
    }
}

// Eine Zeile je Produkt und Grund: Name mit Staerke links, Datum rechts, Kurzgrund, Pillen fuer Klasse, Art und Status.
// Ein Tipp klappt die volle Beschreibung der FDA auf.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RueckrufZeileAnzeige(r: FdaAnzeige.RueckrufZeile) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    val neutral = MaterialTheme.colorScheme.surfaceContainerHigh
    var offen by rememberSaveable("fda/${r.schluessel}") { mutableStateOf(false) }
    val titel = listOfNotNull(app.tryfolio.engine.Runde9a.klammerZu(r.name + (r.staerke?.let { " $it" } ?: "")), if (r.packungen > 1) S.fdaPackungen(r.packungen) else null).joinToString(PUNKT)
    Column(Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Text(titel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(fdaTag(r.tag), style = MaterialTheme.typography.bodyMedium, color = grau, maxLines = 1, softWrap = false)
        }
        if (r.grund.isNotBlank()) Text(r.grund, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 1.dp))
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                S.fdaKlasseKurz(r.klasse)?.let { k ->
                    FdaPille(k, when (r.klasse) { 1 -> signal.down.copy(alpha = 0.3f); 2 -> signal.warn.copy(alpha = 0.3f); else -> neutral })
                }
                FdaPille(S.fdaTyp(r.geraet), neutral)
                if (r.laufend) FdaPille(S.fdaLaeuft, neutral)
            }
            Spacer(Modifier.width(10.dp))
            AufklappPfeil(offen)
        }
        if (offen) {
            Column(Modifier.padding(top = 6.dp)) {
                Text(S.fdaGrund, style = MaterialTheme.typography.labelSmall, color = grau)
                r.gruende.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                Text(S.fdaBeschreibung, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 6.dp))
                r.beschreibungen.forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp)) }
            }
        }
    }
}

private fun fdaModelle(merker: SeitenMerker?, e: Fda.Ergebnis): List<ListenModell?> {
    // Ohne Funde keine Karte
    if (e.zulassungen.isEmpty() && e.rueckrufe.isEmpty()) return listOf(null, null, null, null)
    val zeilenZ = FdaAnzeige.zulassungsZeilen(e.zulassungen)
    val zeilenR = FdaAnzeige.rueckrufZeilen(e.rueckrufe)
    val bis = if (e.abgerufen > 0) java.time.Instant.ofEpochMilli(e.abgerufen).atZone(java.time.ZoneOffset.UTC).toLocalDate()
    else (e.zulassungen.map { it.tag } + e.rueckrufe.map { it.tag }).maxOrNull()?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: java.time.LocalDate.now()
    val achse = FdaAnzeige.achse(bis)
    val kopfZeilen = ArrayList<ZeilenDaten>()
    kopfZeilen += ZeilenDaten("kern") { FdaKern(e.zulassungen.size, zeilenR.size) }
    if (e.zulassungen.isNotEmpty()) kopfZeilen += ZeilenDaten("zeit") { FdaZeitleiste(achse, e.zulassungen.map { it.tag }) }
    val kopf = ListenModell(
        titel = S.fdaTitel, gross = true, kern = null, zeilen = kopfZeilen, immerOffen = true, info = S.fdaHinweis,
    )
    val zul = if (zeilenZ.isEmpty()) null else {
        ListenModell(
            titel = S.fdaZulassungen, gross = false, kern = null, immerOffen = true,
            zeilen = zeilenZ.mapIndexed { i, z ->
                ZeilenDaten("z$i") {
                    if (i > 0) Trennlinie()
                    ZulassungsZeileAnzeige(z)
                }
            },
        )
    }
    val rueck = if (zeilenR.isEmpty()) null else {
        ListenModell(
            titel = S.fdaRueckrufe, gross = false, kern = null, immerOffen = true,
            zeilen = zeilenR.mapIndexed { i, r ->
                ZeilenDaten("r$i") {
                    if (i > 0) Trennlinie()
                    RueckrufZeileAnzeige(r)
                }
            },
        )
    }
    return listOf(kopf, zul, rueck, null)
}
