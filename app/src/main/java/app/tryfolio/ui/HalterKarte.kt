package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.HalterAnzeige
import app.tryfolio.i18n.S
import app.tryfolio.i18n.dc
import app.tryfolio.i18n.r2
import app.tryfolio.market.Gesamt13f
import app.tryfolio.market.Halter
import app.tryfolio.market.MarketApi
import kotlin.math.abs

/// Largest institutional holders (5.93): share of institutions and insiders in total, below it the reported
// institutes and funds (5.96) with share, share count, value and change versus the previous quarter. Without data the
// card is omitted. Collapsed, the shares and the number of institutes are in the core line; the card loads and computes,
// the lines come as items of the page (halterAbschnitt).
@Composable
internal fun HalterKarte(state: AppState, symbol: String, waehrung: String, seite: SeitenWaehrung, merker: SeitenMerker? = null) {
    var daten by gemerkt<Halter.Daten?>(merker, "halter/$symbol") { null }
    // Once per page, even without a result: do not ask again when scrolling back
    var geladen by gemerkt<Boolean>(merker, "halter/$symbol/geladen") { false }
    LaunchedEffect(symbol) {
        if (geladen) return@LaunchedEffect
        val arbeit: suspend () -> Unit = {
            try {
                daten = kotlinx.coroutines.withTimeoutOrNull(12_000L) { runCatching { state.halterFor(symbol) }.getOrNull() }
            } finally {
                geladen = true
            }
        }
        if (merker?.bereich != null) merker.starte("halter/$symbol/abruf", arbeit) else arbeit()
    }
    val d = daten
    // 13F overall picture: built-in file, without network
    val g13 = remember(symbol) { Gesamt13f.fuer(Gesamt13f.aktuell, symbol) }
    val modell = remember(d, g13, waehrung, seite) { if (d != null || g13 != null) halterModell(d, g13, waehrung, seite) else null }
    ModellAusgabe(merker, "halter", modell)
}

internal fun LazyListScope.halterAbschnitt(merker: SeitenMerker) {
    listenAbschnitt(merker, "halter")
}

private fun halterModell(d: Halter.Daten?, g: Gesamt13f.Wert?, waehrung: String, seite: SeitenWaehrung): ListenModell {
    val u = d?.uebersicht
    val zeilen = ArrayList<ZeilenDaten>()
    if (u != null && (u.institutionen > 0.0 || u.insider > 0.0)) zeilen.add(ZeilenDaten("anteile") { HalterAnteile(u.institutionen, u.insider) })
    val g13 = Gesamt13f.aktuell
    if (g != null && g13 != null) gesamtZeilen(g, g13, seite, zeilen, mitGroessten = d == null || d.halter.isEmpty())
    if (d != null) when (HalterAnzeige.liste(d.halter.size)) {
        HalterAnzeige.Liste.KEINE -> zeilen.add(ZeilenDaten("keine") { PunktText(S.hlKeineNamen, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) })
        HalterAnzeige.Liste.ZEHN -> zeilen.add(ZeilenDaten("kopf") { Zwischenkopf(S.hlGroesste) })
        HalterAnzeige.Liste.TEIL -> zeilen.add(
            ZeilenDaten("kopf") { Zwischenkopf(if (u != null && u.anzahl > d.halter.size) S.hlMitNamen(d.halter.size, u.anzahl) else S.hlGemeldet) },
        )
    }
    d?.halter?.forEachIndexed { i, h -> zeilen.add(ZeilenDaten("h$i") { HalterZeile(h, waehrung, seite, trenner = i > 0) }) }
    if (d != null && d.fonds.isNotEmpty()) {
        zeilen.add(ZeilenDaten("fonds-kopf") { Zwischenkopf(S.hlFonds) })
        d.fonds.forEachIndexed { i, h -> zeilen.add(ZeilenDaten("f$i") { HalterZeile(h, waehrung, seite, trenner = i > 0) }) }
    }
    val hinweis = listOfNotNull(
        S.hlHinweis, if (d != null && d.fonds.isNotEmpty()) S.hlFondsHinweis else null, if (g != null) S.g13Hinweis else null,
        if (d != null && d.ausMeldungen) app.tryfolio.i18n.RueckfallTexte.t("halter.meldungen") else null,
    ).joinToString(" ")
    return ListenModell(
        titel = S.hlTitel,
        gross = true,
        kern = when {
            g != null -> KernZeile(
                listOfNotNull(KernTeil(S.g13KernHalter(Fmt.num(g.halter.toDouble(), 0))), u?.let { KernTeil(S.kernHalter(anteilText(it.institutionen, 1))) }),
                KernTeil(S.g13KernNetto(Fmt.num(abs(g.netto).toDouble(), 0), g.netto >= 0), g.netto.toDouble()),
            )
            u != null -> KernZeile(
                listOf(KernTeil(S.kernHalter(anteilText(u.institutionen, 1)))),
                KernTeil(S.kernHalterUnten(anteilText(u.insider, 1), u.anzahl)),
            )
            else -> null
        },
        zeilen = zeilen,
        immerZu = true,
        nachspann = {
            // Both as-of dates on one line, the filing deadline and mapping behind the info icon
            val stand = listOfNotNull(
                if (g != null && g13 != null) S.g13Stand(Fmt.num(g13.melder.toDouble(), 0), Fmt.date(isoMs(g13.bis))) else null,
                if (d != null && d.stand > 0) S.hlStand(Fmt.date(d.stand)) else null,
            ).joinToString("  ").ifEmpty { null }
            InfoZeile(stand, S.infoErklaerung, hinweis, Modifier.padding(bottom = 6.dp))
        },
    )
}

// Lines of the 13F overall picture of a security: number of holders, net buyers, new and exited, adders and
// reducers, change in share count, holdings and, expandable, the five largest holders (dollar values in display currency).
private fun gesamtZeilen(g: Gesamt13f.Wert, d: Gesamt13f.Datei, seite: SeitenWaehrung, zeilen: MutableList<ZeilenDaten>, mitGroessten: Boolean) {
    zeilen.add(ZeilenDaten("g13-kopf") { Zwischenkopf(S.g13Kopf(quartalKurz(d.stichtag))) })
    zeilen.add(ZeilenDaten("g13-halter") { KeyValueRow(S.g13Halter, Fmt.num(g.halter.toDouble(), 0)) })
    zeilen.add(ZeilenDaten("g13-netto") { RichtungsZeile(S.g13Netto(g.netto >= 0), g.netto.toDouble(), Fmt.num(abs(g.netto).toDouble(), 0)) })
    zeilen.add(ZeilenDaten("g13-neu") { ZweiWerteZeile(r2("g13.neu"), g.neu, r2("g13.weg"), g.weg) })
    zeilen.add(ZeilenDaten("g13-auf") { ZweiWerteZeile(r2("g13.auf"), g.auf, r2("g13.ab"), g.ab) })
    g.aenderung?.let { a -> zeilen.add(ZeilenDaten("g13-stueck") { RichtungsZeile(S.g13Stueck, a, Fmt.pct(abs(a), 1)) }) }
    zeilen.add(ZeilenDaten("g13-bestand") { KeyValueRow(S.g13Bestand, seite.kompakt(g.wert, "USD"), hint = app.tryfolio.i18n.Runde9aTexte.t("g13.bestandHint", quartalKurz(d.stichtag))) })
    // [0.88 Welle 2] Coverage by filers: share, rank, change versus the previous quarter, concentration
    app.tryfolio.engine.Ueberfuellung13f.rechnen(d, g)?.let { u -> zeilen.add(ZeilenDaten("g13-belegung") { UeberfuellungZeilen(u) }) }
    // If the list of the largest holders is already below, the second list from the 13F filings is omitted
    if (mitGroessten && g.top.isNotEmpty()) zeilen.add(ZeilenDaten("g13-top") { GroessteHalter(g, seite) })
}

// [0.88 Welle 2] 13F coverage: share of filers holding the security, with rank in the file, change versus the previous quarter in
// percentage points and share of the five largest holders. A tap on the line explains the numbers and their limits.
@Composable
private fun UeberfuellungZeilen(u: app.tryfolio.engine.Ueberfuellung13f.Ergebnis) {
    var info by rememberBlattOffen("HalterKarte:ueberfuellung#1")
    fun t(k: String, vararg w: String) = app.tryfolio.i18n.Welle2Texte.t(k, *w)
    val stufe = when (u.stufe) {
        app.tryfolio.engine.Ueberfuellung13f.Stufe.SEHR_DICHT -> t("f.stufe.2")
        app.tryfolio.engine.Ueberfuellung13f.Stufe.DICHT -> t("f.stufe.1")
        else -> null
    }
    val hint = listOfNotNull(
        stufe, u.rang?.let { t("f.rang", Fmt.num(it.toDouble(), 0), Fmt.num(u.von.toDouble(), 0)) },
        t("f.melder", Fmt.num(u.halter.toDouble(), 0), Fmt.num(u.melder.toDouble(), 0)),
    ).joinToString(PUNKT)
    Column {
        KeyValueRow(t("f.belegung"), Fmt.pct(u.belegung * 100, 1), onClick = { info = true }, hint = hint)
        u.aenderungPunkte?.let { p ->
            val r = Math.round(p * 10) / 10.0
            RichtungsZeile(t("f.aenderung"), r, t("f.punkte", Fmt.num(abs(r), 1)))
        }
        u.konzentration?.let { KeyValueRow(t("f.konz"), Fmt.pct(it * 100, 0), onClick = { info = true }) }
    }
    if (info) MarktInfoBlatt(t("f.infoTitel"), t("f.info")) { info = false }
}

// Shares of institutions and insiders as one bar, the rest is the remaining free float. Sums over 100 percent
// (filings with multiple counting) are squeezed to the width of the bar.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HalterAnteile(institutionen: Double, insider: Double) {
    val inst = institutionen.coerceAtLeast(0.0)
    val ins = insider.coerceAtLeast(0.0)
    val gesamt = maxOf(100.0, inst + ins)
    val rest = (gesamt - inst - ins).coerceAtLeast(0.0)
    val (fInst, fIns, fRest) = AnteilsFarben.halter()
    fun teil(v: Double) = (v / gesamt).toFloat().coerceAtLeast(0.001f)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(fRest)) {
            if (inst > 0.0) Box(Modifier.weight(teil(inst)).fillMaxHeight().background(fInst))
            if (ins > 0.0) Box(Modifier.weight(teil(ins)).fillMaxHeight().background(fIns))
            if (rest > 0.0) Spacer(Modifier.weight(teil(rest)))
        }
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            @Composable
            fun eintrag(farbe: Color, text: String) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(farbe))
                    Spacer(Modifier.width(6.dp))
                    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                }
            }
            if (inst > 0.0) eintrag(fInst, S.kernHalter(anteilText(inst, 1)))
            if (ins > 0.0) eintrag(fIns, dc("hl.insider", anteilText(ins, 1)))
            if (rest > 0.0) eintrag(fRest, dc("hl.rest", Fmt.pct(rest, 1)))
        }
    }
}

// Two counts with names on one line: on the left the rising one (green, triangle up), on the right the falling one (red, triangle down).
@Composable
private fun ZweiWerteZeile(linksName: String, links: Int, rechtsName: String, rechts: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(linksName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            ChangeValue(change = 1.0, text = Fmt.num(links.toDouble(), 0), style = MaterialTheme.typography.bodyMedium, colored = true, nullAusText = false)
        }
        Spacer(Modifier.width(20.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(rechtsName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            ChangeValue(change = -1.0, text = Fmt.num(rechts.toDouble(), 0), style = MaterialTheme.typography.bodyMedium, colored = true, nullAusText = false)
        }
    }
}

// Label on the left, on the right triangle and number in signal color.
@Composable
private fun RichtungsZeile(label: String, richtung: Double, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        ChangeValue(change = richtung, text = text, style = MaterialTheme.typography.bodyMedium, colored = true)
    }
}

// The five largest 13F holders, collapsed one line with arrow; the state is preserved.
@Composable
private fun GroessteHalter(g: Gesamt13f.Wert, seite: SeitenWaehrung) {
    var offen by rememberSaveable(g.kuerzel) { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().clickable { offen = !offen }.heightIn(min = 44.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(S.g13Groesste, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            AufklappPfeil(offen)
        }
        if (offen) g.top.forEachIndexed { i, h -> HalterZeile(Halter.Eintrag(h.name, 0.0, h.stueck, h.wert, 0L, h.aenderung), "USD", seite, trenner = i > 0) }
    }
}

private fun isoMs(s: String): Long = runCatching { java.time.LocalDate.parse(s).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)

// One line: name, below it share, share count and value, as far as reported; on the right the change in share count
// versus the previous quarter, "unveraendert" (unchanged) at about zero, without a filing without caption; on the right the same size and weight
// as the other values of the section.
@Composable
private fun HalterZeile(h: Halter.Eintrag, waehrung: String, seite: SeitenWaehrung, trenner: Boolean = false) {
    MitTrenner(trenner) { Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(app.tryfolio.market.Edgar13f.lesbar(h.name), style = MaterialTheme.typography.bodyMedium)
            PunktText(
                listOfNotNull(
                    if (h.anteil > 0) anteilText(h.anteil, 2) else null,
                    if (h.stueck > 0) Fmt.compact(h.stueck) + " " + S.pieces else null,
                    if (h.wert > 0) seite.kompakt(h.wert, waehrung) else null,
                ).joinToString("  ")
            )
        }
        val a = HalterAnzeige.aenderung(h.aenderung)
        if (a != null) {
            Spacer(Modifier.width(12.dp))
            if (a == 0.0) {
                Text(
                    S.hlUnveraendert,
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false,
                )
            } else {
                ChangeValue(change = a, text = Fmt.pct(abs(a), 1), style = MaterialTheme.typography.titleSmall, colored = true)
            }
        }
    } }
}

// Share as percentage text; a positive share that would round to zero is shown as "unter" (below) the smallest digit.
private fun anteilText(p: Double, stellen: Int): String = HalterAnzeige.anteil(p, stellen).let { a -> if (a.unter) S.hlUnter(Fmt.pct(a.wert, stellen)) else Fmt.pct(a.wert, stellen) }

// The quarter end (e.g. 2025-09-30) becomes Q3 25, other labels stay short. The quarter end names the
// quarter only approximately, Yahoo names the quarters exactly that way.
internal fun quartalKurz(label: String): String {
    val m = Regex("(\\d{4})-(\\d{2})-\\d{2}").find(label) ?: return label.take(7)
    val monat = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..12 } ?: return label.take(7)
    return "Q${(monat - 1) / 3 + 1} " + m.groupValues[1].takeLast(2)
}
