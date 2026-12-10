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
import app.tryfolio.faktorNotenHolen
import app.tryfolio.engine.Faktornoten
import app.tryfolio.engine.Faktornoten.Baustein
import app.tryfolio.engine.Faktornoten.Ebene
import app.tryfolio.engine.Faktornoten.Einheit
import app.tryfolio.engine.Faktornoten.Kz
import app.tryfolio.i18n.FaktornotenTexte
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.ui.umbruch.Text

// Faktornoten A+ bis F und Dividendennoten einer Aktie (engine/Faktornoten.kt). Die Zeile steht im Abschnitt „Bewertung und Kennzahlen“
// neben der Levermann-Zeile und oeffnet das Blatt. Das Blatt laedt die Vergleichswerte (FaktorAbruf.kt) und zeigt nach jeder Stufe, was
// schon gerechnet ist. Je Note eine Zeile mit Gruppe und Pille; ein Tipp klappt die Kernaussage und die Kennzahlen mit ihrem Rang auf.
// Die Anzeige (FaktornotenInhalt) kennt keinen AppState, damit die Bildtests sie mit festen Daten zeigen.

@Composable
internal fun FaktornotenZeile(state: AppState, symbol: String, name: String) {
    var offen by remember(symbol) { mutableStateOf(false) }
    // Die Gesamtnote steht in der Unterzeile, sobald die Noten einmal berechnet sind (Zwischenspeicher der Noten)
    val gesamtnote = remember(symbol, offen) { FaktorSpeicher.standFrisch(symbol, System.currentTimeMillis())?.gesamt?.gesamtnote }
    NavRow(
        FaktornotenTexte.t("zeile"),
        if (gesamtnote != null) FaktornotenTexte.t("zeile.hint.gesamt", gesamtnote.note.text) else FaktornotenTexte.t("zeile.hint"),
    ) { offen = true }
    if (offen) FaktornotenBlatt(state, symbol, name) { offen = false }
}

@Composable
internal fun FaktornotenBlatt(state: AppState, symbol: String, name: String, onDismiss: () -> Unit) {
    var stand by remember(symbol) { mutableStateOf(FaktorSpeicher.standFrisch(symbol, System.currentTimeMillis())) }
    var fertig by remember(symbol) { mutableStateOf(stand != null) }
    var keine by remember(symbol) { mutableStateOf(false) }
    LaunchedEffect(symbol) {
        if (fertig) return@LaunchedEffect
        // Die Ladeanzeige endet immer, auch bei einem Fehler im Abruf; ein Abbruch (Blatt geschlossen) wird weitergereicht
        try {
            val e = state.faktorNotenHolen(symbol, name, { }, { stand = it })
            if (e != null) stand = e else if (stand == null) keine = true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            if (stand == null) keine = true
        } finally {
            fertig = true
        }
    }
    DetailBlatt(FaktornotenTexte.t("titel"), name, onDismiss) {
        FaktornotenInhalt(stand?.gesamt, laedt = !fertig && stand?.fertig != true, keineDaten = keine, ladeStufe = stand?.stufe ?: 1)
    }
}

// Farbe der Note in den Bewertungsfarben der App: A und B gruen, C gelb, D und F rot, ohne Note grau.
@Composable
internal fun notenFarbe(n: Faktornoten.Note?): Color {
    val signal = LocalSignal.current
    return when {
        n == null -> MaterialTheme.colorScheme.onSurfaceVariant
        n.ordinal <= Faktornoten.Note.B_MINUS.ordinal -> signal.up
        n.ordinal <= Faktornoten.Note.C_MINUS.ordinal -> signal.warn
        else -> signal.down
    }
}

internal fun gruppenText(g: Faktornoten.Gruppe): String = when (g.ebene) {
    Ebene.BRANCHE -> FaktornotenTexte.t("gruppe.BRANCHE", S.industryName(g.schluessel), g.groesse.toString())
    Ebene.SEKTOR -> FaktornotenTexte.t("gruppe.SEKTOR", FaktornotenTexte.t("sektor." + g.schluessel), g.groesse.toString())
    Ebene.MARKT -> FaktornotenTexte.t("gruppe.MARKT", g.groesse.toString())
}

private val MIT_VORZEICHEN = setOf(
    Kz.UMSATZ_CAGR, Kz.EPS_CAGR, Kz.GEWINN_ERWARTET, Kz.GEWINN_FOLGEJAHR, Kz.UMSATZ_QUARTAL, Kz.RENDITE_12M, Kz.LINIE200, Kz.LINIE50,
    Kz.HOCH52, Kz.REV_90, Kz.REV_30, Kz.REV_BREITE, Kz.DPS_CAGR3, Kz.DPS_CAGR5,
)

// Wert einer Kennzahl so, wie die Zeile ihn zeigt. Ersatzwerte fuer Verlust und fehlenden Ueberschuss stehen als Wort.
internal fun kennzahlText(kz: Kz, v: Double): String {
    if (kz == Kz.GEWINNRENDITE || kz == Kz.GEWINNRENDITE_ERW) if (v <= Faktornoten.VERLUST_RENDITE + 0.001) return FaktornotenTexte.t("wert.verlust")
    if (kz == Kz.GEWINN_PAYOUT && v >= Faktornoten.SCHLECHTESTER_PAYOUT - 0.001) return FaktornotenTexte.t("wert.verlust")
    if (kz == Kz.FCF_PAYOUT && v >= Faktornoten.SCHLECHTESTER_PAYOUT - 0.001) return FaktornotenTexte.t("wert.ohneUeberschuss")
    if (kz == Kz.BUCHWERT_RENDITE && v <= 0.0) return FaktornotenTexte.t("wert.negativ")
    val a = kz.anzeige(v) ?: return "–"
    return when (kz.einheit) {
        Einheit.PROZENT -> if (kz in MIT_VORZEICHEN) Fmt.signedPct(a, 1) else Fmt.pct(a, 1)
        Einheit.FAKTOR -> Fmt.num(a, 1) + "×"
        Einheit.PUNKTE -> Fmt.num(a, 0) + "/9"
        Einheit.JAHRE, Einheit.ANZAHL -> Fmt.num(a, 0)
    }
}

@Composable
private fun RangBalken(p: Double, farbe: Color, modifier: Modifier = Modifier) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val r = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(bahn, Offset.Zero, Size(size.width, size.height), r)
        val breite = (size.width * (p / 100.0).toFloat()).coerceIn(size.height, size.width)
        drawRoundRect(farbe, Offset.Zero, Size(breite, size.height), r)
    }
}

// Eine Note: Titel und Gruppe links, Pille rechts. Aufgeklappt die Kernaussage, je Kennzahl Wert und Rang, Hinweise.
@Composable
private fun NotenBlock(e: Faktornoten.Ergebnis, offen: Boolean, onToggle: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbe = notenFarbe(e.note)
    val zusatz = when {
        e.gruppe != null -> gruppenText(e.gruppe)
        e.grund == Faktornoten.Grund.ZU_WENIG_KENNZAHLEN && e.verfuegbar == 0 && (e.baustein == Baustein.DIV_WACHSTUM || e.baustein == Baustein.DIV_BESTAENDIGKEIT) ->
            FaktornotenTexte.t("keine.div.kurz")
        e.grund == Faktornoten.Grund.ZU_WENIG_KENNZAHLEN -> FaktornotenTexte.t("keine.ZU_WENIG_KENNZAHLEN", e.verfuegbar.toString(), e.moeglich.toString())
        e.baustein == Baustein.DIV_WACHSTUM || e.baustein == Baustein.DIV_BESTAENDIGKEIT -> FaktornotenTexte.t("keine.ZU_WENIG_VERGLEICH.div")
        else -> FaktornotenTexte.t("keine.ZU_WENIG_VERGLEICH")
    }
    TitelMitPille(
        Modifier.fillMaxWidth().zeilenKlick(onClick = onToggle).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        titelEinzeilig = false, mitte = true, hatZusatz = true,
        titel = { Text(FaktornotenTexte.t("baustein." + e.baustein.name), style = MaterialTheme.typography.titleSmall) },
        zusatz = { Text(zusatz, style = MaterialTheme.typography.bodySmall, color = grau) },
        pille = { EinstufungsPille(e.note?.text ?: FaktornotenTexte.t("keine"), farbe) },
    )
    if (!offen || e.note == null || e.perzentil == null || e.gruppe == null) return
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Text(
            FaktornotenTexte.t("kern", Fmt.num(e.perzentil, 0)),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
        )
        if (e.kennzahlen.size > 1 || e.hinweis != null) e.kennzahlen.forEach { k ->
            KeyValueRow(FaktornotenTexte.t("kz." + k.kz.name), kennzahlText(k.kz, k.wert))
            RangBalken(k.perzentil, notenFarbe(Faktornoten.note(k.perzentil)), Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp))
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

// Gesamtnote ganz oben: Pille wie bei den Einzelnoten, darunter die Zahl der Faktoren. Ein Tipp erklaert die Rechnung in einem Satz.
@Composable
private fun GesamtnoteBlock(g: Faktornoten.Gesamtnote) {
    var offen by remember { mutableStateOf(false) }
    TitelMitPille(
        Modifier.fillMaxWidth().zeilenKlick(onClick = { offen = !offen }).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        titelEinzeilig = false, mitte = true, hatZusatz = true,
        titel = { Text(FaktornotenTexte.t("gesamt"), style = MaterialTheme.typography.titleSmall) },
        zusatz = { Text(FaktornotenTexte.t("gesamt.aus", g.anzahl.toString()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        pille = { EinstufungsPille(g.note.text, notenFarbe(g.note)) },
    )
    if (offen) Text(
        FaktornotenTexte.t("gesamt.erklaerung", g.anzahl.toString()), style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
    )
}

// Anzeige der Noten aus fertigen Ergebnissen. laedt: Es kommen noch Werte (Fortschrittsbalken und Hinweis oben).
@Composable
internal fun FaktornotenInhalt(
    gesamt: Faktornoten.Gesamt?, laedt: Boolean, keineDaten: Boolean = false, startOffen: Set<Baustein> = emptySet(), ladeStufe: Int = 1,
    // Zeitpunkt der Berechnung fuer die Offenlegungszeile; 0 = jetzt (nur die Bildtests setzen einen festen Wert)
    jetzt: Long = 0L,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val offen = remember { mutableStateListOf<Baustein>().apply { addAll(startOffen) } }
    fun umschalten(b: Baustein) { if (b in offen) offen.remove(b) else offen.add(b) }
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
    gesamt.gesamtnote?.let { GesamtnoteBlock(it) }
    SectionHeader(FaktornotenTexte.t("abschnitt.faktoren"))
    gesamt.faktoren.forEachIndexed { i, e ->
        if (i > 0) Trennlinie()
        NotenBlock(e, e.baustein in offen) { umschalten(e.baustein) }
    }
    gesamt.dividende?.let { d ->
        SectionHeader(FaktornotenTexte.t("abschnitt.dividende"))
        d.teile.forEachIndexed { i, e ->
            if (i > 0) Trennlinie()
            NotenBlock(e, e.baustein in offen) { umschalten(e.baustein) }
        }
    }
    // Die Noten sind Urteile: der Hinweis steht als eigene Zeile darunter
    Text(
        Verstaendnis081Texte.t("sb.keine"), style = MaterialTheme.typography.labelMedium, color = grau,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 4.dp),
    )
    OffenlegungZeile(0L, jetzt = jetzt)
    ErklaerungAufklappen(FaktornotenTexte.t("methode"))
}
