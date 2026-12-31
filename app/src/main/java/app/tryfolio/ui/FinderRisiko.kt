package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.FinderRisiko
import app.tryfolio.i18n.FinderRisikoTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import java.time.LocalDate
import java.time.YearMonth

// Crises, volatility and diversification in the stock finder's look back (0.80): per section the key message, below it a
// small table Top 20 versus MSCI World and S&P 500, the explanation behind the info icon. The numbers are in the block
// "risiko" of the bundled summary; without it (older file) the section is omitted.

private fun rkText(key: String, vararg w: String): String = FinderRisikoTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Width of a value column: number with sign and percent sign stays on one line.
private val SPALTE = 72.dp

private class RkZelle(val text: String, val unter: String? = null, val farbe: Color? = null)

private class RkZeile(val name: String, val hint: String?, val zellen: List<RkZelle>)

@Composable
internal fun FinderRiskSection(r: FinderRisiko.Block?) {
    if (r == null || r.leer) return
    val farben = Kategorie.farben
    // Order of the columns is the same everywhere: Top 20, MSCI World, S&P 500
    val spalten = listOf(rkText("top20") to farben[0], rkText("msci") to farben[1], rkText("spx") to farben[3])
    if (r.krisen.isNotEmpty() || r.richtung != null) RiskCrises(r.krisen, r.richtung, spalten)
    r.schwankung?.let { RiskVolatility(it, spalten) }
    r.streuung?.let { RiskDispersion(it, listOf(spalten[0], spalten[2])) }
}

// Key message on the left, info icon on the right.
@Composable
private fun RiskHeader(titel: String, kern: String, info: String) {
    var offen by rememberSheetOpen("FinderRisiko:offen#1")
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    IntermediateHeading(titel)
    Row(
        Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { offen = true }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(kern, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
    if (offen) MarketInfoSheet(titel, info) { offen = false }
}

// Table: label on the left (wraps, with a short line below), value columns on the right with color dot and name in the header.
// Values stay on one line. Below a value there is optionally a small line.
@Composable
private fun RiskTable(spalten: List<Pair<String, Color>>, zeilen: List<RkZeile>) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Spacer(Modifier.weight(1f))
            spalten.forEach { (name, farbe) ->
                Column(Modifier.width(SPALTE).padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                    BtDot(farbe, 8.dp)
                    Text(name, style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.End)
                }
            }
        }
        zeilen.forEachIndexed { i, z ->
            if (i > 0) SeparatorLine(Modifier)
            Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(end = 4.dp)) {
                    Text(z.name, style = MaterialTheme.typography.bodyMedium, color = grau)
                    if (z.hint != null) Text(z.hint, style = MaterialTheme.typography.labelSmall, color = grau)
                }
                z.zellen.forEach { c ->
                    Column(Modifier.width(SPALTE).padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                        Text(
                            c.text, style = MaterialTheme.typography.bodyMedium, color = c.farbe ?: MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.End, maxLines = 1, softWrap = false,
                        )
                        if (c.unter != null) Text(c.unter, style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

// Note while the price series of S&P 500 and MSCI World are not loaded
internal fun finderIndexPendingText(): String = rkText("index.offen")

private fun pct0(x: Double) = Fmt.pct(x * 100, 0)

private fun pct1(x: Double) = Fmt.pct(x * 100, 1)

// Month and year of a day (ISO) short, e.g. "Sep 18".
private fun shortMonthLabel(tag: String): String = YearMonth.from(LocalDate.parse(tag)).let { Fmt.monthShortYear(it) }

// Label of a drawdown by years: "2020" or "2007/08".
private fun crisisYearLabel(k: FinderRisiko.Krise): String {
    val a = k.hoch.take(4)
    val b = k.tief.take(4)
    return if (a == b) a else a + "/" + b.takeLast(2)
}

@Composable
private fun RiskCrises(krisen: List<FinderRisiko.Krise>, richtung: FinderRisiko.Richtung?, spalten: List<Pair<String, Color>>) {
    val signal = LocalSignal.current
    val kern = remember(krisen, I18n.lang) {
        // Values of the indices come from their price series; while they are missing, a dash is shown
        fun meanOf(f: (FinderRisiko.Krise) -> Double?): String = krisen.mapNotNull(f).takeIf { it.size == krisen.size }?.let { pct0(it.average()) } ?: "–"
        when {
            krisen.isEmpty() -> rkText("krise.keine")
            krisen.size == 1 -> krisen[0].let {
                rkText("krise.kern1", crisisYearLabel(it), pct0(it.top20.verlust), it.msci?.let { p -> pct0(p.verlust) } ?: "–", it.spx?.let { p -> pct0(p.verlust) } ?: "–")
            }
            else -> rkText("krise.kern", krisen.size.toString(), pct0(krisen.map { it.top20.verlust }.average()), meanOf { it.msci?.verlust }, meanOf { it.spx?.verlust })
        }
    }
    RiskHeader(rkText("krise.titel"), kern, rkText("krise.info"))
    val zeilen = remember(krisen, richtung, I18n.lang) {
        fun cellOf(p: FinderRisiko.Phase?) = if (p == null) RkZelle("–") else RkZelle(
            if (p.verlust > 0) Fmt.signedPct(-p.verlust * 100, 1) else pct1(0.0),
            if (p.verlust <= 0) "–" else p.erholung?.let { rkText("krise.monate", it.toString()) } ?: rkText("krise.offen"),
            if (p.verlust > 0) signal.down else null,
        )
        val k = krisen.map { x ->
            RkZeile(
                rkText("krise.name", crisisYearLabel(x)), rkText("krise.zeit", shortMonthLabel(x.hoch), shortMonthLabel(x.tief)),
                listOf(cellOf(x.top20), cellOf(x.msci), cellOf(x.spx)),
            )
        }
        val rt = richtung?.let { x ->
            listOf(
                RkZeile(
                    rkText("richtung.ab"), rkText("richtung.ab.hint", x.monateAb.toString()),
                    listOf(x.top20, x.msci, x.spx).map { g -> RkZelle(x.downCaptureRatio(g)?.let { pct0(it) } ?: "–") },
                ),
                RkZeile(
                    rkText("richtung.auf"), rkText("richtung.auf.hint", x.monateAuf.toString()),
                    listOf(x.top20, x.msci, x.spx).map { g -> RkZelle(x.upCaptureRatio(g)?.let { pct0(it) } ?: "–") },
                ),
            )
        }.orEmpty()
        k + rt
    }
    if (krisen.any { it.spx == null || it.msci == null }) Text(
        finderIndexPendingText(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
    if (krisen.isNotEmpty()) Text(
        rkText("krise.unter"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
    RiskTable(spalten, zeilen)
}

@Composable
private fun RiskVolatility(s: FinderRisiko.Schwankung, spalten: List<Pair<String, Color>>) {
    val signal = LocalSignal.current
    RiskHeader(
        rkText("schw.titel"), rkText("schw.kern", pct0(s.top20.schwankung), pct0(s.msci.schwankung), pct0(s.spx.schwankung)),
        rkText("schw.info", s.monate.toString()),
    )
    val zeilen = remember(s, I18n.lang) {
        val alle = listOf(s.top20, s.msci, s.spx)
        listOf(
            RkZeile(rkText("schw.schwankung"), null, alle.map { RkZelle(pct1(it.schwankung)) }),
            RkZeile(rkText("schw.rueckgang"), null, alle.map { RkZelle(if (it.rueckgang > 0) Fmt.signedPct(-it.rueckgang * 100, 1) else pct1(0.0), farbe = if (it.rueckgang > 0) signal.down else null) }),
            RkZeile(rkText("schw.schlecht"), null, alle.map { RkZelle(Fmt.signedPct(it.schlecht12 * 100, 1), farbe = signal.forChange(it.schlecht12)) }),
            RkZeile(rkText("schw.je"), rkText("schw.je.hint"), alle.map { RkZelle(Fmt.num(it.jeSchwankung, 2)) }),
        )
    }
    RiskTable(spalten, zeilen)
}

@Composable
private fun RiskDispersion(s: FinderRisiko.Streuung, spalten: List<Pair<String, Color>>) {
    RiskHeader(
        rkText("str.titel"), rkText("str.kern", Fmt.num(s.branchen, 1), pct0(s.anteil)),
        rkText("str.info", pct0(s.bekannt), s.stichtage.toString()),
    )
    val zeilen = remember(s, I18n.lang) {
        listOf(
            RkZeile(rkText("str.branchen"), null, listOf(RkZelle(Fmt.num(s.branchen, 1)), RkZelle(Fmt.num(s.spxBranchen, 1)))),
            RkZeile(rkText("str.anteil"), null, listOf(RkZelle(pct0(s.anteil)), RkZelle(pct0(s.spxAnteil)))),
            RkZeile(rkText("str.anteilMax"), null, listOf(RkZelle(pct0(s.anteilMax)), RkZelle(pct0(s.spxAnteilMax)))),
        )
    }
    RiskTable(spalten, zeilen)
    if (s.vorn.isNotBlank()) KeyValueRow(rkText("str.vorn"), S.industryName(s.vorn), hint = rkText("str.vorn.hint", pct0(s.vornAnteil)))
    if (s.spxVorn.isNotBlank()) KeyValueRow(rkText("str.vornSpx"), S.industryName(s.spxVorn))
    KeyValueRow(rkText("str.austausch"), pct0(s.austausch), hint = rkText("str.austausch.hint"))
}
