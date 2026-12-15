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

// Krisen, Schwankung und Streuung im Rueckblick des Aktienfinders (0.80): je Abschnitt die Kernaussage, darunter eine
// kleine Tabelle Top 20 gegen MSCI World und S&P 500, die Erklaerung hinter dem Info-Symbol. Die Zahlen stehen im Block
// "risiko" der mitgelieferten Zusammenfassung; ohne ihn (aeltere Datei) entfaellt der Abschnitt.

private fun rkText(key: String, vararg w: String): String = FinderRisikoTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Breite einer Wertspalte: Zahl mit Vorzeichen und Prozentzeichen bleibt einzeilig.
private val SPALTE = 72.dp

private class RkZelle(val text: String, val unter: String? = null, val farbe: Color? = null)

private class RkZeile(val name: String, val hint: String?, val zellen: List<RkZelle>)

@Composable
internal fun FinderRisikoAbschnitt(r: FinderRisiko.Block?) {
    if (r == null || r.leer) return
    val farben = Kategorie.farben
    // Reihenfolge der Spalten ist ueberall gleich: Top 20, MSCI World, S&P 500
    val spalten = listOf(rkText("top20") to farben[0], rkText("msci") to farben[1], rkText("spx") to farben[3])
    if (r.krisen.isNotEmpty() || r.richtung != null) RisikoKrisen(r.krisen, r.richtung, spalten)
    r.schwankung?.let { RisikoSchwankung(it, spalten) }
    r.streuung?.let { RisikoStreuung(it, listOf(spalten[0], spalten[2])) }
}

// Kernaussage links, Info-Symbol rechts.
@Composable
private fun RisikoKopf(titel: String, kern: String, info: String) {
    var offen by rememberBlattOffen("FinderRisiko:offen#1")
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Zwischenkopf(titel)
    Row(
        Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { offen = true }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(kern, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
    if (offen) MarktInfoBlatt(titel, info) { offen = false }
}

// Tabelle: Bezeichnung links (bricht um, mit kurzer Zeile darunter), Wertspalten rechts mit Farbpunkt und Namen im Kopf.
// Werte bleiben einzeilig. Unter einem Wert steht optional eine kleine Zeile.
@Composable
private fun RisikoTabelle(spalten: List<Pair<String, Color>>, zeilen: List<RkZeile>) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Spacer(Modifier.weight(1f))
            spalten.forEach { (name, farbe) ->
                Column(Modifier.width(SPALTE).padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                    BtPunkt(farbe, 8.dp)
                    Text(name, style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.End)
                }
            }
        }
        zeilen.forEachIndexed { i, z ->
            if (i > 0) Trennlinie(Modifier)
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

// Hinweis, solange die Kursreihen von S&P 500 und MSCI World nicht geladen sind
internal fun finderIndexOffenText(): String = rkText("index.offen")

private fun pct0(x: Double) = Fmt.pct(x * 100, 0)

private fun pct1(x: Double) = Fmt.pct(x * 100, 1)

// Monat und Jahr eines Tags (ISO) kurz, etwa "Sep 18".
private fun monatKurz(tag: String): String = YearMonth.from(LocalDate.parse(tag)).let { Fmt.monthShortYear(it) }

// Bezeichnung eines Einbruchs nach den Jahren: "2020" oder "2007/08".
private fun krisenJahr(k: FinderRisiko.Krise): String {
    val a = k.hoch.take(4)
    val b = k.tief.take(4)
    return if (a == b) a else a + "/" + b.takeLast(2)
}

@Composable
private fun RisikoKrisen(krisen: List<FinderRisiko.Krise>, richtung: FinderRisiko.Richtung?, spalten: List<Pair<String, Color>>) {
    val signal = LocalSignal.current
    val kern = remember(krisen, I18n.lang) {
        // Werte der Indizes kommen aus deren Kursreihen; solange sie fehlen, steht ein Strich
        fun mittel(f: (FinderRisiko.Krise) -> Double?): String = krisen.mapNotNull(f).takeIf { it.size == krisen.size }?.let { pct0(it.average()) } ?: "–"
        when {
            krisen.isEmpty() -> rkText("krise.keine")
            krisen.size == 1 -> krisen[0].let {
                rkText("krise.kern1", krisenJahr(it), pct0(it.top20.verlust), it.msci?.let { p -> pct0(p.verlust) } ?: "–", it.spx?.let { p -> pct0(p.verlust) } ?: "–")
            }
            else -> rkText("krise.kern", krisen.size.toString(), pct0(krisen.map { it.top20.verlust }.average()), mittel { it.msci?.verlust }, mittel { it.spx?.verlust })
        }
    }
    RisikoKopf(rkText("krise.titel"), kern, rkText("krise.info"))
    val zeilen = remember(krisen, richtung, I18n.lang) {
        fun zelle(p: FinderRisiko.Phase?) = if (p == null) RkZelle("–") else RkZelle(
            if (p.verlust > 0) Fmt.signedPct(-p.verlust * 100, 1) else pct1(0.0),
            if (p.verlust <= 0) "–" else p.erholung?.let { rkText("krise.monate", it.toString()) } ?: rkText("krise.offen"),
            if (p.verlust > 0) signal.down else null,
        )
        val k = krisen.map { x ->
            RkZeile(
                rkText("krise.name", krisenJahr(x)), rkText("krise.zeit", monatKurz(x.hoch), monatKurz(x.tief)),
                listOf(zelle(x.top20), zelle(x.msci), zelle(x.spx)),
            )
        }
        val rt = richtung?.let { x ->
            listOf(
                RkZeile(
                    rkText("richtung.ab"), rkText("richtung.ab.hint", x.monateAb.toString()),
                    listOf(x.top20, x.msci, x.spx).map { g -> RkZelle(x.abAnteil(g)?.let { pct0(it) } ?: "–") },
                ),
                RkZeile(
                    rkText("richtung.auf"), rkText("richtung.auf.hint", x.monateAuf.toString()),
                    listOf(x.top20, x.msci, x.spx).map { g -> RkZelle(x.aufAnteil(g)?.let { pct0(it) } ?: "–") },
                ),
            )
        }.orEmpty()
        k + rt
    }
    if (krisen.any { it.spx == null || it.msci == null }) Text(
        finderIndexOffenText(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
    if (krisen.isNotEmpty()) Text(
        rkText("krise.unter"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
    RisikoTabelle(spalten, zeilen)
}

@Composable
private fun RisikoSchwankung(s: FinderRisiko.Schwankung, spalten: List<Pair<String, Color>>) {
    val signal = LocalSignal.current
    RisikoKopf(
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
    RisikoTabelle(spalten, zeilen)
}

@Composable
private fun RisikoStreuung(s: FinderRisiko.Streuung, spalten: List<Pair<String, Color>>) {
    RisikoKopf(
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
    RisikoTabelle(spalten, zeilen)
    if (s.vorn.isNotBlank()) KeyValueRow(rkText("str.vorn"), S.industryName(s.vorn), hint = rkText("str.vorn.hint", pct0(s.vornAnteil)))
    if (s.spxVorn.isNotBlank()) KeyValueRow(rkText("str.vornSpx"), S.industryName(s.spxVorn))
    KeyValueRow(rkText("str.austausch"), pct0(s.austausch), hint = rkText("str.austausch.hint"))
}
