package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.FaktorSpeicher
import app.tryfolio.fetchFactorGrades
import app.tryfolio.engine.Faktornoten
import app.tryfolio.engine.Faktornoten.Baustein
import app.tryfolio.engine.Faktornoten.Ebene
import app.tryfolio.engine.Faktornoten.Einheit
import app.tryfolio.engine.Faktornoten.Kz
import app.tryfolio.i18n.FaktornotenTexte
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.ui.umbruch.Text

// Factor grades A+ to F and dividend grades of a stock (engine/Faktornoten.kt). The line is in the section „Bewertung und Kennzahlen“ (Valuation and metrics)
// next to the Levermann line and opens the sheet. The sheet loads the comparison values (FaktorAbruf.kt) and shows after each stage what
// has already been computed. One line per grade with group and pill; a tap expands the key message and the metrics with their rank.
// The display (FactorGradesContent) knows no AppState, so that the image tests show it with fixed data.

@Composable
internal fun FactorGradesRow(state: AppState, symbol: String, name: String) {
    var offen by remember(symbol) { mutableStateOf(false) }
    // The overall grade is in the subtitle as soon as the grades have been computed once (grade cache)
    val gesamtnote = remember(symbol, offen) { FaktorSpeicher.freshFactorState(symbol, System.currentTimeMillis())?.gesamt?.gesamtnote }
    NavRow(
        FaktornotenTexte.t("zeile"),
        if (gesamtnote != null) FaktornotenTexte.t("zeile.hint.gesamt", gesamtnote.note.text) else FaktornotenTexte.t("zeile.hint"),
    ) { offen = true }
    if (offen) FactorGradesSheet(state, symbol, name) { offen = false }
}

@Composable
internal fun FactorGradesSheet(state: AppState, symbol: String, name: String, onDismiss: () -> Unit) {
    var stand by remember(symbol) { mutableStateOf(FaktorSpeicher.freshFactorState(symbol, System.currentTimeMillis())) }
    var fertig by remember(symbol) { mutableStateOf(stand != null) }
    var keine by remember(symbol) { mutableStateOf(false) }
    LaunchedEffect(symbol) {
        if (fertig) return@LaunchedEffect
        // The loading indicator always ends, even on an error in the fetch; a cancellation (sheet closed) is passed on
        try {
            val e = state.fetchFactorGrades(symbol, name, { }, { stand = it })
            if (e != null) stand = e else if (stand == null) keine = true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            if (stand == null) keine = true
        } finally {
            fertig = true
        }
    }
    ValuationDetailSheet(FaktornotenTexte.t("titel"), name, onDismiss) {
        FactorGradesContent(stand?.gesamt, laedt = !fertig && stand?.fertig != true, keineDaten = keine, ladeStufe = stand?.stufe ?: 1)
    }
}

// Color of the grade in the app's rating colors: A and B green, C yellow, D and F red, without grade grey.
@Composable
internal fun gradeColor(n: Faktornoten.Note?): Color {
    val signal = LocalSignal.current
    return when {
        n == null -> MaterialTheme.colorScheme.onSurfaceVariant
        n.ordinal <= Faktornoten.Note.B_MINUS.ordinal -> signal.up
        n.ordinal <= Faktornoten.Note.C_MINUS.ordinal -> signal.warn
        else -> signal.down
    }
}

internal fun gradeGroupText(g: Faktornoten.Gruppe): String = when (g.ebene) {
    Ebene.BRANCHE -> FaktornotenTexte.t("gruppe.BRANCHE", S.industryName(g.schluessel), g.groesse.toString())
    Ebene.SEKTOR -> FaktornotenTexte.t("gruppe.SEKTOR", FaktornotenTexte.t("sektor." + g.schluessel), g.groesse.toString())
    Ebene.MARKT -> FaktornotenTexte.t("gruppe.MARKT", g.groesse.toString())
}

private val MIT_VORZEICHEN = setOf(
    Kz.UMSATZ_CAGR, Kz.EPS_CAGR, Kz.GEWINN_ERWARTET, Kz.GEWINN_FOLGEJAHR, Kz.UMSATZ_QUARTAL, Kz.RENDITE_12M, Kz.LINIE200, Kz.LINIE50,
    Kz.HOCH52, Kz.REV_90, Kz.REV_30, Kz.REV_BREITE, Kz.DPS_CAGR3, Kz.DPS_CAGR5,
)

// Value of a metric as the line shows it. Substitute values for loss and missing surplus are written as a word.
internal fun metricValueText(kz: Kz, v: Double): String {
    if (kz == Kz.GEWINNRENDITE || kz == Kz.GEWINNRENDITE_ERW) if (v <= Faktornoten.VERLUST_RENDITE + 0.001) return FaktornotenTexte.t("wert.verlust")
    if (kz == Kz.GEWINN_PAYOUT && v >= Faktornoten.SCHLECHTESTER_PAYOUT - 0.001) return FaktornotenTexte.t("wert.verlust")
    if (kz == Kz.FCF_PAYOUT && v >= Faktornoten.SCHLECHTESTER_PAYOUT - 0.001) return FaktornotenTexte.t("wert.ohneUeberschuss")
    if (kz == Kz.BUCHWERT_RENDITE && v <= 0.0) return FaktornotenTexte.t("wert.negativ")
    val a = kz.displayOf(v) ?: return "–"
    return when (kz.einheit) {
        Einheit.PROZENT -> if (kz in MIT_VORZEICHEN) Fmt.signedPct(a, 1) else Fmt.pct(a, 1)
        Einheit.FAKTOR -> Fmt.num(a, 1) + "×"
        Einheit.PUNKTE -> Fmt.num(a, 0) + "/9"
        Einheit.JAHRE, Einheit.ANZAHL -> Fmt.num(a, 0)
    }
}

@Composable
private fun RankBar(p: Double, farbe: Color, modifier: Modifier = Modifier) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val r = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(bahn, Offset.Zero, Size(size.width, size.height), r)
        val breite = (size.width * (p / 100.0).toFloat()).coerceIn(size.height, size.width)
        drawRoundRect(farbe, Offset.Zero, Size(breite, size.height), r)
    }
}

// A grade: title and group on the left, pill on the right. Expanded the key message, per metric value and rank, notes.
@Composable
private fun GradeBlock(e: Faktornoten.Ergebnis, offen: Boolean, onToggle: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbe = gradeColor(e.note)
    val zusatz = when {
        e.gruppe != null -> gradeGroupText(e.gruppe)
        e.grund == Faktornoten.Grund.ZU_WENIG_KENNZAHLEN && e.verfuegbar == 0 && (e.baustein == Baustein.DIV_WACHSTUM || e.baustein == Baustein.DIV_BESTAENDIGKEIT) ->
            FaktornotenTexte.t("keine.div.kurz")
        e.grund == Faktornoten.Grund.ZU_WENIG_KENNZAHLEN -> FaktornotenTexte.t("keine.ZU_WENIG_KENNZAHLEN", e.verfuegbar.toString(), e.moeglich.toString())
        e.baustein == Baustein.DIV_WACHSTUM || e.baustein == Baustein.DIV_BESTAENDIGKEIT -> FaktornotenTexte.t("keine.ZU_WENIG_VERGLEICH.div")
        else -> FaktornotenTexte.t("keine.ZU_WENIG_VERGLEICH")
    }
    TitleWithPill(
        Modifier.fillMaxWidth().rowClick(onClick = onToggle).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        titelEinzeilig = false, mitte = true, hatZusatz = true,
        titel = { Text(FaktornotenTexte.t("baustein." + e.baustein.name), style = MaterialTheme.typography.titleSmall) },
        zusatz = { Text(zusatz, style = MaterialTheme.typography.bodySmall, color = grau) },
        pille = { RatingPill(e.note?.text ?: FaktornotenTexte.t("keine"), farbe) },
    )
    if (!offen || e.note == null || e.perzentil == null || e.gruppe == null) return
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Text(
            FaktornotenTexte.t("kern", Fmt.num(e.perzentil, 0)),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
        )
        if (e.kennzahlen.size > 1 || e.hinweis != null) e.kennzahlen.forEach { k ->
            KeyValueRow(FaktornotenTexte.t("kz." + k.kz.name), metricValueText(k.kz, k.wert))
            RankBar(k.perzentil, gradeColor(Faktornoten.note(k.perzentil)), Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp))
        }
        e.hinweis?.let {
            Text(
                FaktornotenTexte.t("hinweis." + it.name), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
            )
        }
        if (e.baustein.dividende && (e.baustein == Baustein.DIV_WACHSTUM || e.baustein == Baustein.DIV_BESTAENDIGKEIT)) {
            Text(
                FaktornotenTexte.t("teil.stand"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
            )
        }
    }
}

// Overall grade at the very top: pill as for the individual grades, below it the number of factors. A tap explains the computation in one sentence.
@Composable
private fun OverallGradeBlock(g: Faktornoten.Gesamtnote) {
    var offen by remember { mutableStateOf(false) }
    TitleWithPill(
        Modifier.fillMaxWidth().rowClick(onClick = { offen = !offen }).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        titelEinzeilig = false, mitte = true, hatZusatz = true,
        titel = { Text(FaktornotenTexte.t("gesamt"), style = MaterialTheme.typography.titleSmall) },
        zusatz = { Text(FaktornotenTexte.t("gesamt.aus", g.anzahl.toString()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        pille = { RatingPill(g.note.text, gradeColor(g.note)) },
    )
    if (offen) Text(
        FaktornotenTexte.t("gesamt.erklaerung", g.anzahl.toString()), style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
    )
}

// Display of the grades from finished results. laedt: values are still coming (progress bar and note at the top).
@Composable
internal fun FactorGradesContent(
    gesamt: Faktornoten.Gesamt?, laedt: Boolean, keineDaten: Boolean = false, startOffen: Set<Baustein> = emptySet(), ladeStufe: Int = 1,
    // Time of the computation for the disclosure line; 0 = now (only the image tests set a fixed value)
    jetzt: Long = 0L,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val offen = remember { mutableStateListOf<Baustein>().apply { addAll(startOffen) } }
    fun toggleIt(b: Baustein) { if (b in offen) offen.remove(b) else offen.add(b) }
    if (gesamt == null) {
        if (keineDaten) Text(FaktornotenTexte.t("keineDaten"), style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        else {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp))
            Text(FaktornotenTexte.t("lade"), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        return
    }
    if (laedt) {
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp))
        Text(FaktornotenTexte.t(if (ladeStufe >= 2) "lade.div" else "lade.rest"), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    }
    gesamt.gesamtnote?.let { OverallGradeBlock(it) }
    SectionHeader(FaktornotenTexte.t("abschnitt.faktoren"))
    gesamt.faktoren.forEachIndexed { i, e ->
        if (i > 0) SeparatorLine()
        GradeBlock(e, e.baustein in offen) { toggleIt(e.baustein) }
    }
    gesamt.dividende?.let { d ->
        SectionHeader(FaktornotenTexte.t("abschnitt.dividende"))
        d.teile.forEachIndexed { i, e ->
            if (i > 0) SeparatorLine()
            GradeBlock(e, e.baustein in offen) { toggleIt(e.baustein) }
        }
    }
    // The grades are judgments: the note is on its own line below
    Text(
        Verstaendnis081Texte.t("sb.keine"), style = MaterialTheme.typography.labelMedium, color = grau,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 4.dp),
    )
    DisclosureRow(0L, jetzt = jetzt)
    ExpandableExplanation(FaktornotenTexte.t("methode"))
}
