package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import app.tryfolio.i18n.Verstaendnis081Texte
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.Durchbrueche
import app.tryfolio.engine.Enso
import app.tryfolio.engine.Engpaesse
import app.tryfolio.engine.GlobusFarbe
import app.tryfolio.engine.Imf
import app.tryfolio.engine.KonfliktArtikel
import app.tryfolio.engine.KonfliktWiki
import app.tryfolio.conflictArticle
import app.tryfolio.market.rethrowCancellation
import app.tryfolio.engine.Konflikte
import app.tryfolio.engine.LageErklaerungen
import app.tryfolio.engine.Klima084
import app.tryfolio.engine.Lagebild
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Klima084Texte
import app.tryfolio.i18n.Konflikte084Texte
import app.tryfolio.i18n.Krieg0912Texte
import app.tryfolio.i18n.S
import java.time.YearMonth
import kotlin.math.abs

// [0.78] Expandable tables of the situation, in the style of the breakthroughs: under each card a tinted table with
// subsections that start collapsed; expanded, first a muted sentence on what it is about, then the rows.
// The last row is the only way out of the card (globe, outlook, breakthroughs). Everything else opens a
// sheet over the situation (country, chokepoint, tension area, breakthrough topic) or expands a subsection.
// Each row is its own entry of the list; the card and the tinted area are drawn piece by piece.

// What a tap in the situation triggers. Only Seite switches the page (the way at the end of the table); everything else stays in the situation.
internal sealed interface LageTipp {
    data class Land(val a3: String) : LageTipp
    data class Engpass(val id: String) : LageTipp
    data class Spannung(val id: String) : LageTipp
    data class Durchbruch(val id: String) : LageTipp
    data class Abschnitt(val schluessel: String) : LageTipp
    data class Seite(val route: String) : LageTipp
}

internal object LageWege {
    // Tap on a row of a table; null if the row opens nothing (interest rate months) or has several targets
    // (conflict of several countries: then each country name is its own tap)
    fun zeile(tabelle: String, z: Lagebild.Zeile): LageTipp? = when (tabelle) {
        "WACHSTUM_LAND", "INFLATION_LAND", "KATASTROPHEN_LAND" -> LageTipp.Land(z.id)
        "KRIEGE", "KONFLIKTE" -> z.teile.singleOrNull()?.let { LageTipp.Land(it) }
        "SPANNUNG" -> LageTipp.Spannung(z.id)
        "ENGPAESSE" -> LageTipp.Engpass(z.id)
        "DURCHBRUCH_THEMA" -> LageTipp.Durchbruch(z.id)
        else -> null
    }

    // Last row of a topic's table
    fun pathOf(t: Lagebild.Thema): LageTipp = LageTipp.Seite(Lagebild.pathOf(t))

    // Key of a subsection in the memory list of open sections
    fun sectionOf(t: Lagebild.Thema, tabelle: String): String = t.name + "." + tabelle

    // Does the situation stay visible after the tap (sheet on top or expanding)?
    fun staysInSituation(t: LageTipp): Boolean = t !is LageTipp.Seite
}

// Open subsections as text (keys separated by semicolons), so rememberSaveable holds it without its own store
internal object LageOffenText {
    private const val TRENNER = ";"
    fun containsAny(text: String, k: String): Boolean = text.split(TRENNER).contains(k)
    fun switchTo(text: String, k: String): String {
        val l = text.split(TRENNER).filter { it.isNotEmpty() }
        return (if (k in l) l - k else l + k).joinToString(TRENNER)
    }
    fun openResource(text: String, k: String): String = if (containsAny(text, k)) text else switchTo(text, k)
}

@Stable
internal class LageOffen(start: String) {
    var text by mutableStateOf(start)
    fun isWarHeadline(k: String): Boolean = LageOffenText.containsAny(text, k)
    fun switchTo(k: String) { text = LageOffenText.switchTo(text, k) }
}

// One row of the table as its own entry of the list
internal class LageZeile(val key: String, val inhalt: @Composable () -> Unit)

// A subsection: title, summary on the right of the collapsed row, explanation, header row, rows (built only on expanding)
internal class LageAbschnitt(
    val schluessel: String, val titel: String, val anzahl: Int, val zusammenfassung: String?, val erklaerung: String?,
    val kopf: (@Composable () -> Unit)? = null, val mehrAb: Int = LAGE_SOFORT, val zeilen: () -> List<LageZeile>,
)

// This many rows are there immediately, the arrow below shows the rest
internal const val LAGE_SOFORT = 15

// Counts the entries of the list, so a jump from the overall picture finds a topic's card
internal class LageIndex {
    var n = 0
    val karten = HashMap<String, Int>()
}

internal fun LazyListScope.situationEntry(ix: LageIndex, key: String, typ: String, inhalt: @Composable () -> Unit) {
    ix.n++
    item(key = key, contentType = typ) { inhalt() }
}

// Piece of a card spanning several entries: at the top it begins (rounded, spacing), at the bottom it ends
@Composable
internal fun CardSegment(oben: Boolean, unten: Boolean, inhalt: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = if (oben) 6.dp else 0.dp, bottom = if (unten) 6.dp else 0.dp)
            .clip(segmentShape(Radius.card, oben, unten)).background(MaterialTheme.colorScheme.surfaceContainer),
        content = inhalt,
    )
}

private val TABELLE_EINZUG = PaddingValues(start = 12.dp, end = 12.dp)

// Piece of the tinted table in the card; tief: piece of the deeper area of an open subsection (top, bottom)
@Composable
private fun TableSegment(oben: Boolean = false, unten: Boolean = false, tief: Pair<Boolean, Boolean>? = null, inhalt: @Composable () -> Unit) {
    CardSegment(false, unten) {
        Tinted(TABELLE_EINZUG, oben, unten) {
            if (tief == null) inhalt() else Indented(tief.first, tief.second) { inhalt() }
        }
    }
}

// Part of the deeper area of an open subsection; trenner: fine line before it
private class TabellenTeil(val key: String, val typ: String, val trenner: Boolean, val inhalt: @Composable () -> Unit)

// The table of a card: subsections and as the last row the way out
internal fun LazyListScope.situationTable(ix: LageIndex, thema: Lagebild.Thema, abschnitte: List<LageAbschnitt>, offen: LageOffen, weg: String, onWeg: () -> Unit) {
    abschnitte.forEachIndexed { i, a ->
        val k = LageWege.sectionOf(thema, a.schluessel)
        val auf = offen.isWarHeadline(k)
        situationEntry(ix, "t-$k", "lage-unter") {
            TableSegment(oben = i == 0) {
                if (i > 0) FineDivider()
                Subsection(a.titel, a.anzahl, auf, a.zusammenfassung, erklaerung = a.erklaerung) { offen.switchTo(k) }
            }
        }
        if (!auf) return@forEachIndexed
        val alle = a.zeilen()
        val gekuerzt = alle.size > a.mehrAb
        val alleOffen = offen.isWarHeadline("$k.alle")
        // Parts of the deeper area: header, rows, arrow (the explanation is behind the info icon on the title); divider before every row except the first
        val teile = ArrayList<TabellenTeil>()
        a.kopf?.let { kopf -> teile += TabellenTeil("t-$k-kopf", "lage-kopf-" + a.schluessel, false, kopf) }
        val zeilen = if (gekuerzt && !alleOffen) alle.take(a.mehrAb) else alle
        zeilen.forEachIndexed { j, z -> teile += TabellenTeil("t-$k-z-" + z.key, "lage-zeile-" + a.schluessel, j > 0, z.inhalt) }
        if (gekuerzt) teile += TabellenTeil("t-$k-mehr", "lage-mehr", false) { ListArrow(alleOffen) { offen.switchTo("$k.alle") } }
        teile.forEachIndexed { j, teil ->
            situationEntry(ix, teil.key, teil.typ) {
                TableSegment(tief = (j == 0) to (j == teile.lastIndex)) {
                    if (teil.trenner) FineDivider()
                    teil.inhalt()
                }
            }
        }
    }
    situationEntry(ix, "t-" + thema.name + "-weg", "lage-weg") {
        TableSegment(oben = abschnitte.isEmpty(), unten = true) {
            if (abschnitte.isNotEmpty()) FineDivider()
            PathRow(weg, onWeg)
        }
    }
}

// Minimum width of a number column; wider values make the column wider instead of wrapping
private val SPALTE = 56.dp

// Row of the table: name on the left (may wrap), on the right optionally comparison value and value (never wrap), below it
// muted lines; at the bottom a separate part (country names of a conflict). With onClick and no value, an arrow on the right.
@Composable
private fun SituationTableRow(
    name: String, wert: String? = null, farbe: Color = MaterialTheme.colorScheme.onSurface, vorher: String? = null,
    unter: List<String> = emptyList(), onClick: (() -> Unit)? = null, unten: (@Composable () -> Unit)? = null,
    // Explanation of the row on tapping the name (with its own tap) or the whole row
    erklaerung: (() -> Unit)? = null,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val zeilenTipp = onClick ?: erklaerung
    Column(Modifier.fillMaxWidth().then(if (zeilenTipp != null) Modifier.rowClick(onClick = zeilenTipp) else Modifier).padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Row(Modifier.weight(1f)) {
                Text(
                    name, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f, fill = false)
                        .then(if (erklaerung != null && onClick != null) Modifier.textClick(0.dp, role = androidx.compose.ui.semantics.Role.Button, onClick = erklaerung) else Modifier),
                )
            }
            if (vorher != null) {
                Spacer(Modifier.width(8.dp))
                Text(vorher, style = MaterialTheme.typography.labelLarge, color = grau, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = SPALTE))
            }
            if (wert != null) {
                Spacer(Modifier.width(8.dp))
                Text(wert, style = MaterialTheme.typography.labelLarge, color = farbe, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = SPALTE))
            } else if (onClick != null) {
                Spacer(Modifier.width(8.dp))
                ChevronRight(color = grau.copy(alpha = 0.7f), modifier = Modifier.padding(top = 5.dp))
            }
        }
        for (u in unter) Text(u, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
        unten?.invoke()
    }
}

// Header of the country tables: previous year and year above the number columns
@Composable
private fun YearHeader(jahr: Int) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text((jahr - 1).toString(), style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = SPALTE))
        Spacer(Modifier.width(8.dp))
        Text(jahr.toString(), style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = SPALTE))
    }
}

private fun inGerman(): Boolean = I18n.lang == Lang.DE

private fun dataStateText(tag: Long?): String? = tag?.takeIf { it > 0 }?.let { S.lbAsOf(Fmt.date(it * 86_400_000L + 43_200_000L)) }

private fun splitTimestamp(text: String, tag: Long?): String = dataStateText(tag)?.let { "$text $it" } ?: text

// Side of a conflict briefly in the app language: governments as country name (several with „und“), groups as in the data
internal fun conflictSideName(seite: String, z: LageZiele, deutsch: Boolean): String {
    if (!seite.startsWith("Government of ")) return seite
    return seite.removePrefix("Government of ").split(", Government of ").joinToString(S.lbUnd) { teil ->
        shortCountryName(Konflikte.displayConflictSide("Government of " + teil.trim(), z.karte, deutsch))
    }
}

// Title of a conflict: curated title, otherwise both sides
internal fun conflictTitle(id: String, z: LageZiele, erk: LageErklaerungen.Datei?, deutsch: Boolean): String =
    erk?.konflikte?.get(id)?.titleOf(deutsch)
        ?: id.split("|").let { s -> S.lbVersus(conflictSideName(s[0], z, deutsch), conflictSideName(s.getOrElse(1) { "" }, z, deutsch)) }

// Subsections of a card's table, from the statement's tables, metrics (ENSO) and the content of the breakthroughs
internal fun situationSections(
    a: Lagebild.Aussage, z: LageZiele, erk: LageErklaerungen.Datei?, beschleunigung: Durchbrueche.Beschleunigung?,
    info: (Pair<String, String>) -> Unit,
): List<LageAbschnitt> {
    val de = inGerman()
    val aus = ArrayList<LageAbschnitt>()
    fun findTable(s: String) = a.tabellen.firstOrNull { it.schluessel == s }?.takeIf { it.zeilen.isNotEmpty() }
    fun onMetricTap(t: Lagebild.Tabelle, r: Lagebild.Zeile): (() -> Unit)? = LageWege.zeile(t.schluessel, r)?.let { x -> { z.tippen(x) } }
    when (a.thema) {
        Lagebild.Thema.KONJUNKTUR -> {
            findTable("WACHSTUM_LAND")?.let { t ->
                val minus = t.zeilen.count { (it.wert ?: 0.0) < 0.0 }
                aus += LageAbschnitt(t.schluessel, S.lbTab(t.schluessel), t.zeilen.size, minus.takeIf { it > 0 }?.let { S.lbNegative(it) }, S.lbExplain(t.schluessel, ""), { YearHeader(t.jahr) }) {
                    t.zeilen.map { r -> LageZeile(r.id) { CountryYearRow(r, z, inflation = false, onClick = onMetricTap(t, r)) } }
                }
            }
            findTable("INFLATION_LAND")?.let { t ->
                val schwelle = Fmt.pct(Imf.SCHWELLE_INFLATION_ERHOEHT, 0)
                val hoch = t.zeilen.count { (it.wert ?: 0.0) >= Imf.SCHWELLE_INFLATION_ERHOEHT }
                aus += LageAbschnitt(t.schluessel, S.lbTab(t.schluessel), t.zeilen.size, hoch.takeIf { it > 0 }?.let { S.lbFromThreshold(it, schwelle) }, S.lbExplain(t.schluessel, schwelle), { YearHeader(t.jahr) }) {
                    t.zeilen.map { r -> LageZeile(r.id) { CountryYearRow(r, z, inflation = true, onClick = onMetricTap(t, r)) } }
                }
            }
        }
        // Interest rates without a table: the sentence per month is shown by the interest rate card in the outlook, the way there is at the end of the card
        Lagebild.Thema.ZINSEN -> {}
        Lagebild.Thema.GEOPOLITIK -> {
            for (s in listOf("KRIEGE", "KONFLIKTE")) findTable(s)?.let { t ->
                aus += LageAbschnitt(t.schluessel, S.lbTab(t.schluessel), t.zeilen.size, null, S.lbExplain(t.schluessel, t.jahr.toString())) {
                    t.zeilen.map { r -> LageZeile(r.id) { ConflictRow(r, z, erk, de) } }
                }
            }
            findTable("SPANNUNG")?.let { t ->
                val schwelle = Fmt.num(Lagebild.SPANNUNG_HOCH, 1) + "×"
                val hoechst = t.zeilen.maxOfOrNull { it.wert ?: 0.0 } ?: 1.0
                aus += LageAbschnitt(t.schluessel, S.lbTab(t.schluessel), t.zeilen.size, null, splitTimestamp(S.lbExplain(t.schluessel, schwelle), t.stand)) {
                    t.zeilen.map { r -> LageZeile(r.id) { TensionRow(r, erk?.gebiete?.get(r.id)?.sentenceOrRate(de), onMetricTap(t, r), hoechst, info) } }
                }
            }
        }
        Lagebild.Thema.ROHSTOFFE -> findTable("ENGPAESSE")?.let { t ->
            val schwelle = Fmt.pct(abs(Engpaesse.STOERUNG_PROZENT), 0)
            val gestoert = t.zeilen.count { (it.wert ?: 0.0) <= Engpaesse.STOERUNG_PROZENT && (it.vorher ?: 0.0) >= Engpaesse.MIND_VORJAHR }
            val groesste = t.zeilen.maxOfOrNull { abs(it.wert ?: 0.0) }?.takeIf { it > 0 } ?: 1.0
            aus += LageAbschnitt(t.schluessel, S.lbTab(t.schluessel), t.zeilen.size, gestoert.takeIf { it > 0 }?.let { S.lbDisrupted(it) }, splitTimestamp(S.lbExplain(t.schluessel, schwelle), t.stand)) {
                t.zeilen.map { r -> LageZeile(r.id) { ChokepointRow(r, erk?.engpaesse?.get(r.id)?.sentenceOrRate(de), onMetricTap(t, r), groesste, info) } }
            }
        }
        Lagebild.Thema.KLIMA -> {
            val zustand = a.kennzahlen.firstOrNull { it.schluessel == "ENSO_ZUSTAND" }
            val index = a.kennzahlen.firstOrNull { it.schluessel == "ENSO_INDEX" }
            if (zustand != null || index != null) {
                aus += LageAbschnitt("ENSO", S.lbTab("ENSO"), 0, zustand?.let { S.ensoStateText(it.zusatz.orEmpty()) }, S.lbExplain("ENSO", "")) {
                    listOfNotNull(
                        zustand?.let { k -> LageZeile("status") { SituationTableRow(S.ensoStatus, S.ensoStateText(k.zusatz.orEmpty()), onClick = { info(S.ensoStatus to S.ensoStatusInfo) }) } },
                        index?.let { k ->
                            LageZeile("index") {
                                SituationTableRow(S.ensoIndex, lbValueText(k), unter = listOfNotNull(k.posten.lastOrNull()?.name), onClick = { info(S.ensoIndex to S.ensoIndexInfo) })
                            }
                        },
                    )
                }
            }
            findTable("KATASTROPHEN_LAND")?.let { t ->
                aus += LageAbschnitt(t.schluessel, S.lbTab(t.schluessel), t.zeilen.size, null, splitTimestamp(S.lbExplain(t.schluessel, ""), t.stand)) {
                    t.zeilen.map { r -> LageZeile(r.id) { DisasterRow(r, z, onMetricTap(t, r)) } }
                }
            }
            // [0.84] All climate indicators: last value, comparison value, month of the value; a tap explains measured quantity and threshold
            findTable("KLIMA_WERTE")?.let { t ->
                aus += LageAbschnitt(t.schluessel, Klima084Texte.t("h.indikatoren"), t.zeilen.size, null, splitTimestamp(Klima084Texte.t("h.indikatorenErk"), t.stand)) {
                    t.zeilen.mapNotNull { r -> a.kennzahlen.firstOrNull { it.schluessel == r.id }?.let { k -> LageZeile(r.id) { ClimateValueRow(k, info) } } }
                }
            }
        }
        Lagebild.Thema.TECHNIK -> {
            findTable("DURCHBRUCH_THEMA")?.let { t ->
                aus += LageAbschnitt(t.schluessel, S.lbTab(t.schluessel), t.zeilen.size, null, S.lbExplain(t.schluessel, "")) {
                    t.zeilen.map { r -> LageZeile(r.id) { BreakthroughRow(r, de, onMetricTap(t, r)) } }
                }
            }
            val reihen = beschleunigung?.reihen.orEmpty().filter { r -> r.p.count { it.size >= 2 && it[1] > 0 } >= 2 }
            if (reihen.isNotEmpty()) {
                aus += LageAbschnitt("BESCHLEUNIGT", S.lbTab("BESCHLEUNIGT"), reihen.size, null, S.lbExplain("BESCHLEUNIGT", "")) {
                    reihen.map { r ->
                        LageZeile(r.id) {
                            val name = r.name(de)
                            SituationTableRow(
                                name, unter = listOfNotNull(r.doublingTime()?.let { v -> S.dbRate(v.faellt, v.monate) }),
                                erklaerung = r.reasonText(de).ifBlank { null }?.let { w -> { info(name to w) } },
                            )
                        }
                    }
                }
            }
        }
    }
    // Current news (0.88) on the topic, as the first subsection like „Neu“ (new) for the breakthroughs
    app.tryfolio.engine.ThemaNachrichten.situationOf(a.thema)?.let { s ->
        val tage = app.tryfolio.engine.ThemaNachrichten.TAGE_THEMA
        aus.add(0, LageAbschnitt("NACHRICHTEN", app.tryfolio.i18n.Krieg0912Texte.t("nachrichten"), 0, null, app.tryfolio.i18n.Krieg0912Texte.t("nachrichten.erk", tage.toString())) {
            listOf(LageZeile("nachrichten") {
                CurrentNewsRows(
                    z.state, "lage-" + a.thema.name,
                    app.tryfolio.engine.ThemaNachrichten.buildRequest(s.de, tage), app.tryfolio.engine.ThemaNachrichten.buildRequest(s.en, tage),
                    { r -> z.tippen(LageTipp.Seite(r)) },
                )
            })
        })
    }
    return aus
}

// Row of a climate indicator: name, previous and value on the right, below it the month or day of the value; tap explains
@Composable
private fun ClimateValueRow(k: Lagebild.Kennzahl, info: (Pair<String, String>) -> Unit) {
    val name = S.lbName(k.schluessel, "").trim()
    val stufe = Lagebild.levelOf(k)
    val farbe = if (stufe == 0) MaterialTheme.colorScheme.onSurface else marketPowerColor(stufe)
    val erk = when (k.schluessel) {
        "K_DUERRE" -> Klima084Texte.t("e.K_DUERRE", Fmt.pct(Klima084.SCHWELLE_DUERRE, 0))
        "K_KAUB" -> Klima084Texte.t("e.K_KAUB", Fmt.num(Klima084.KAUB_HALB, 0), Fmt.num(Klima084.KAUB_VIERTEL, 0))
        else -> Klima084Texte.t("e." + k.schluessel)
    }
    SituationTableRow(
        name, lbValueText(k), farbe, vorher = k.vorher?.let { lbValueText(Lagebild.Kennzahl(k.schluessel, k.einheit, it)) },
        unter = listOfNotNull(k.zusatz), onClick = { info(name to erk) },
    )
}

// Country with value in the year and the previous year; growth below zero in the loss colour, inflation from the threshold on in the warning colour
@Composable
private fun CountryYearRow(r: Lagebild.Zeile, z: LageZiele, inflation: Boolean, onClick: (() -> Unit)?) {
    val signal = LocalSignal.current
    val w = r.wert ?: return
    val farbe = when {
        inflation && w >= Imf.SCHWELLE_INFLATION_ERHOEHT -> signal.warn
        !inflation && w < 0.0 -> signal.down
        else -> MaterialTheme.colorScheme.onSurface
    }
    SituationTableRow(z.countryNameOf(r.id), Fmt.pct(w, 1), farbe, vorher = r.vorher?.let { Fmt.pct(it, 1) } ?: "", onClick = onClick)
}

// Conflict: title with arrow on the right. Tapping the row opens the conflict sheet (sentence on what it is about, and per country with
// a country page a row leading there). If the data lists several countries, each country additionally has its own tap
// below, the remaining area opens the sheet.
@Composable
private fun ConflictRow(r: Lagebild.Zeile, z: LageZiele, erk: LageErklaerungen.Datei?, deutsch: Boolean) {
    val satz = erk?.konflikte?.get(r.id)?.sentenceOrRate(deutsch)
    var blatt by androidx.compose.runtime.saveable.rememberSaveable(r.id) { mutableStateOf(false) }
    val ziele = r.teile.filter { z.karte?.landByA3(it) != null }
    val laender: (@Composable () -> Unit)? = if (r.teile.size < 2) null else {
        {
            Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (a3 in r.teile) {
                    Text(
                        z.countryNameOf(a3), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false,
                        modifier = Modifier.textClick(0.dp, onClick = z.countryOf(a3)).padding(vertical = 6.dp),
                    )
                }
            }
        }
    }
    val titel = conflictTitle(r.id, z, erk, deutsch)
    SituationTableRow(titel, onClick = { blatt = true }, unten = laender)
    // Search for current news (0.88) from the conflict's title, German and English
    val suche = app.tryfolio.engine.ThemaNachrichten.conflictQuery(conflictTitle(r.id, z, erk, true), true) to app.tryfolio.engine.ThemaNachrichten.conflictQuery(conflictTitle(r.id, z, erk, false), false)
    if (blatt) ConflictSheet(r.id, titel, satz, ziele, z, deutsch, suche) { blatt = false }
}

// Conflict sheet: title, sentence on the conflict, Wikipedia link and per involved country with a country page a row "Zu <Land>" (to <country>).
// The tap closes the sheet and opens the country sheet over the situation or the Wikipedia article.
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ConflictSheet(id: String, titel: String, satz: String?, laender: List<String>, z: LageZiele, deutsch: Boolean, suche: Pair<String, String>, onDismiss: () -> Unit) {
    val uri = appLinks()
    // Article and introduction come from Wikipedia (confirmed via the API); until then and without a response the fixed link and short text apply
    var artikel by remember(id, deutsch) { mutableStateOf(KonfliktArtikel.remembered(id, deutsch)?.artikel) }
    LaunchedEffect(id, deutsch) {
        val state = z.state ?: return@LaunchedEffect
        rethrowCancellation { state.conflictArticle(id, deutsch) }.getOrNull()?.let { artikel = it }
    }
    val wikiUrl = artikel?.url ?: KonfliktWiki.wikiLink(id, deutsch)
    val einleitung = artikel?.takeIf { it.auszug.isNotBlank() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
        ) {
            Text(titel, style = MaterialTheme.typography.headlineSmall)
            // The sentence on the pair first (it describes exactly these conflict parties), below it the introduction of the article
            if (satz != null) {
                Spacer(Modifier.height(12.dp))
                BulletText(satz, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            if (einleitung != null) {
                Spacer(Modifier.height(12.dp))
                ExpandableText(einleitung.auszug, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                WikiLanguageNote(einleitung.sprache)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp)
                    .rowClick(role = androidx.compose.ui.semantics.Role.Button) { runCatching { uri.openUri(wikiUrl) } }
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(Konflikte084Texte.t("link.artikel"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                ChevronRight(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
            }
            for (a3 in laender) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp)
                        .rowClick(role = androidx.compose.ui.semantics.Role.Button) { onDismiss(); z.countryOf(a3)() }
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(Verstaendnis081Texte.t("lg.zuLand", z.countryNameOf(a3)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    ChevronRight(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                }
            }
            // Current news (0.88) on the conflict, like the „Neu“ rows of the breakthroughs
            Spacer(Modifier.height(16.dp))
            Text(Krieg0912Texte.t("nachrichten"), style = MaterialTheme.typography.titleSmall)
            CurrentNewsRows(z.state, "konflikt-$id", suche.first, suche.second) { r -> z.tippen(LageTipp.Seite(r)) }
            // Wikipedia requires title, licence with link and the note on the abridgement wherever an extract is shown
            if (einleitung != null) {
                SourcesAppendix(WikiQuellen.wikiArticleSourceLink(einleitung.url, einleitung.titel, deutsch = deutsch), Modifier.padding(top = 8.dp), rand = 0.dp)
            }
        }
    }
}

@Composable
private fun TensionRow(r: Lagebild.Zeile, satz: String?, onClick: (() -> Unit)?, hoechst: Double, info: (Pair<String, String>) -> Unit) {
    val f = r.wert ?: return
    val farbe = if (f >= Lagebild.SPANNUNG_HOCH) LocalSignal.current.warn else MaterialTheme.colorScheme.onSurface
    val name = S.spName(r.id)
    SituationTableRow(
        name, Fmt.num(f, 1) + "×", farbe, onClick = onClick, erklaerung = satz?.let { s -> { info(name to s) } },
        unten = { Spacer(Modifier.height(4.dp)); SituationBar(if (hoechst > 0) f / hoechst else 0.0, farbe) },
    )
}

@Composable
private fun ChokepointRow(r: Lagebild.Zeile, satz: String?, onClick: (() -> Unit)?, groesste: Double, info: (Pair<String, String>) -> Unit) {
    val signal = LocalSignal.current
    val abw = r.wert
    val farbe = abw?.let { Color(GlobusFarbe.bottleneckColor(it, signal.up.toArgb(), signal.down.toArgb())) } ?: MaterialTheme.colorScheme.onSurface
    val name = S.engName(r.id)
    SituationTableRow(
        name, abw?.let { Fmt.signedPct(it, 0) } ?: Fmt.num(r.zahl.toDouble(), 0), farbe, onClick = onClick, erklaerung = satz?.let { s -> { info(name to s) } },
        unten = if (abw == null) null else ({ Spacer(Modifier.height(4.dp)); SituationBar(kotlin.math.abs(abw) / groesste, farbe) }),
    )
}

@Composable
private fun DisasterRow(r: Lagebild.Zeile, z: LageZiele, onClick: (() -> Unit)?) {
    val signal = LocalSignal.current
    val n = (r.wert ?: 0.0).toInt()
    val text = if (r.zahl > 0) S.lbRed(n.toString(), r.zahl.toString()) else n.toString()
    val arten = r.teile.joinToString(", ") { S.rkDisasterKind(it) }
    SituationTableRow(z.countryNameOf(r.id), text, if (r.zahl > 0) signal.down else signal.warn, unter = listOfNotNull(arten.ifEmpty { null }), onClick = onClick)
}

@Composable
private fun BreakthroughRow(r: Lagebild.Zeile, deutsch: Boolean, onClick: (() -> Unit)?) {
    val n = (r.wert ?: 0.0).toInt()
    val name = Durchbrueche.topicOf(r.id)?.name(deutsch) ?: r.id
    val alter = r.zeit?.let { Durchbrueche.relativeAge(it, System.currentTimeMillis()).let { x -> S.dbAge(x.wert, x.einheit) } }
    val titel = r.teile.getOrNull(0)?.ifBlank { null }
    val quelle = listOfNotNull(r.teile.getOrNull(1)?.ifBlank { null }, alter).joinToString("  ").ifBlank { null }
    SituationTableRow(name, if (n > 0) S.dbNewCount(n) else null, MaterialTheme.colorScheme.primary, unter = listOfNotNull(titel, quelle), onClick = onClick)
}
