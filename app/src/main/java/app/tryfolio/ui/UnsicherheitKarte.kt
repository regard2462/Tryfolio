package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Epu
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.Gpr
import app.tryfolio.engine.Monatsreihe
import app.tryfolio.engine.MonatsreiheRechnung
import app.tryfolio.i18n.S

// [Lange Lage] Political uncertainty in the world situation: geopolitical risk (Caldara and Iacoviello), economic
// policy uncertainty and stock market in the news (Baker, Bloom and Davis) as monthly series. Collapsed one bar per
// index with the rank of the latest value against all months of the series, expanded the histories since 1900 and 1985 respectively.

private class UnsicherheitZeile(val schluessel: String, val reihe: Monatsreihe, val ab: Int, val lage: Gpr.Lage)

private fun bucketColor(s: MonatsreiheRechnung.Stufe, warn: Color, ocker: Color, blau: Color): Color = when (s) {
    MonatsreiheRechnung.Stufe.HOCH -> warn
    MonatsreiheRechnung.Stufe.ERHOEHT -> ocker
    else -> blau
}

@Composable
internal fun UncertaintySection() {
    val gpr = LangeLageDaten.gpr.rememberFileData()
    val epu = LangeLageDaten.epu.rememberFileData()
    if (gpr == null && epu == null) return
    var offen by rememberSaveable("unsicherheit") { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val signal = LocalSignal.current
    val ocker = Kategorie.ocker
    val blau = Kategorie.blau
    val zeilen = remember(gpr, epu) {
        buildList<UnsicherheitZeile> {
            gpr?.let { d -> Gpr.situationOf(d.g)?.let { add(UnsicherheitZeile("gpr", d.g, d.g.von, it)) } }
            epu?.let { d ->
                Epu.situationOf(d.us, Epu.AB)?.let { add(UnsicherheitZeile("epu", d.us, Epu.AB, it)) }
                Epu.situationOf(d.gl)?.let { add(UnsicherheitZeile("gl", d.gl, d.gl.von, it)) }
                Epu.situationOf(d.emv, Epu.AB)?.let { add(UnsicherheitZeile("emv", d.emv, Epu.AB, it)) }
            }
        }
    }
    if (zeilen.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                longViewText("u.titel"), style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f, fill = false)
                    .textClick(0.dp, role = androidx.compose.ui.semantics.Role.Button) { info = true },
            )
        }
        ExpandArrow(offen)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        for (z in zeilen) {
            SituationBarRow(
                longViewText("u.zeile", longViewText("u." + z.schluessel), longViewText("u.stufe." + z.lage.stufe.name)),
                Fmt.num(z.lage.wert, 0), (z.lage.perzentil / 100.0).coerceIn(0.0, 1.0),
                bucketColor(z.lage.stufe, signal.warn, ocker, blau), { offen = !offen }, marke = 0.5,
            )
        }
    }
    if (offen) {
        val primaer = MaterialTheme.colorScheme.primary
        if (gpr != null) {
            // Since 1900 (three newspapers) as the overall picture, then threats and acts separately since 1985
            val lang = remember(gpr) { MonatsreiheRechnung.pointsOf(gpr.h) }
            UncertaintyHistory(longViewText("u.c.gpr"), listOf(HistLinie(longViewText("u.n.gpr"), lang, primaer)))
            val droh = remember(gpr) { MonatsreiheRechnung.pointsOf(gpr.t) }
            val hand = remember(gpr) { MonatsreiheRechnung.pointsOf(gpr.d) }
            UncertaintyHistory(longViewText("u.c.td"), listOf(HistLinie(longViewText("u.n.droh"), droh, primaer), HistLinie(longViewText("u.n.hand"), hand, ocker)))
            zeilen.firstOrNull { it.schluessel == "gpr" }?.let { UncertaintyPeak(it) }
        }
        if (epu != null) {
            val us = remember(epu) { MonatsreiheRechnung.pointsOf(epu.us, Epu.AB) }
            UncertaintyHistory(longViewText("u.c.epu"), listOf(HistLinie(longViewText("u.n.epu"), us, primaer)))
            zeilen.firstOrNull { it.schluessel == "epu" }?.let { UncertaintyPeak(it) }
            val gl = remember(epu) { MonatsreiheRechnung.pointsOf(epu.gl) }
            UncertaintyHistory(longViewText("u.c.gl"), listOf(HistLinie(longViewText("u.n.gl"), gl, primaer)))
            zeilen.firstOrNull { it.schluessel == "gl" }?.let { UncertaintyPeak(it) }
            val emv = remember(epu) { MonatsreiheRechnung.pointsOf(epu.emv, Epu.AB) }
            UncertaintyHistory(longViewText("u.c.emv"), listOf(HistLinie(longViewText("u.n.emv"), emv, primaer)))
            zeilen.firstOrNull { it.schluessel == "emv" }?.let { UncertaintyPeak(it) }
        }
    }
    if (info) {
        val quellen = listOfNotNull(gpr?.zitat) + epu?.zitat.orEmpty()
        val abruf = listOfNotNull(gpr?.stand, epu?.stand).maxOrNull()?.let { S.histFetched(dayToDateText(it)) }.orEmpty()
        MarketInfoSheet(
            longViewText("u.titel"),
            longViewText("u.info") + "\n\n" + longViewText("u.quellen", quellen.joinToString("\n")) + "\n\n" + abruf,
        ) { info = false }
    }
}

// History of one or two series across the full width, names and last values at the end of the lines
@Composable
private fun UncertaintyHistory(titel: String, linien: List<HistLinie>) {
    val von = linien.minOf { it.punkte.first().first }
    val bis = linien.maxOf { it.punkte.last().first }
    LbSubHeader(titel)
    HistChart(
        linien, von, bis, log = false, marken = emptyList(),
        achsenText = { Fmt.num(it, 0) }, endeText = { Fmt.num(it, 0) }, beschreibung = titel, hoehe = 150.dp,
    )
}

// Line below the history: when the index last stood this high, with the month of the latest value below it
@Composable
private fun UncertaintyPeak(z: UnsicherheitZeile) {
    val seit = z.lage.hoechsterSeit
    KeyValueRow(
        longViewText("u.seit"),
        if (seit != null) Monatsreihe.markOf(seit) else longViewText("u.rekord", Monatsreihe.yearFor(maxOf(z.ab, z.reihe.von)).toString()),
        hint = longViewText("u.stand", Monatsreihe.markOf(z.lage.monat)),
    )
}

// [Lange Lage] Tension sheet: geopolitical risk of the countries involved (monthly values since 1985). Shows the two
// countries of the region with the highest rank. Returns whether something was shown (for the source attribution).
@Composable
internal fun GprCountries(laender: List<String>, karte: GlobusKarte?, deutsch: Boolean): Boolean {
    val d = LangeLageDaten.gpr.rememberFileData() ?: return false
    val lagen = remember(d, laender) { Gpr.countrySituations(d, laender, 2) }
    if (lagen.isEmpty()) return false
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    val farben = listOf(MaterialTheme.colorScheme.primary, Kategorie.ocker)
    val namen = lagen.map { (iso, _) -> karte?.landByA3(iso)?.name(deutsch) ?: iso }
    val linien = lagen.mapIndexed { i, (iso, _) -> HistLinie(namen[i], MonatsreiheRechnung.pointsOf(d.lm.getValue(iso)), farben[i % farben.size]) }
    DependencySectionHeader(longViewText("g.sp"))
    lagen.forEachIndexed { i, (_, lage) ->
        val stufe = longViewText("u.stufe." + lage.stufe.name)
        KeyValueRow(
            namen[i], stufe,
            onClick = { info = namen[i] to (longViewText("g.sp.zeile", namen[i], stufe, Fmt.num(lage.perzentil, 0)) + "\n\n" + longViewText("g.sp.info") + "\n\n" + d.zitat + "\n" + S.histFetched(dayToDateText(d.stand))) },
        )
    }
    HistChart(
        linien, linien.minOf { it.punkte.first().first }, linien.maxOf { it.punkte.last().first }, log = false, marken = emptyList(),
        achsenText = { Fmt.num(it, 1) }, endeText = { Fmt.num(it, 1) }, beschreibung = longViewText("g.sp"), hoehe = 150.dp,
    )
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
    return true
}
