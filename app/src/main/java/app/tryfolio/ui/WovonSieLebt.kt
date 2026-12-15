package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.DepotStreuung
import app.tryfolio.engine.Einflussverzeichnis
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.SegmentQualitaet
import app.tryfolio.i18n.Qualitaet083Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Firmenberichte
import app.tryfolio.market.SecBericht
import app.tryfolio.market.SecBericht.Posten
import app.tryfolio.market.SecBericht.Status

// [Grosses Ganzes 0.74] Abschnitt "Wovon sie lebt" der Karte "Abhaengigkeiten und Risiken": Umsatz nach Segment, Region
// und Grosskunde aus dem juengsten Jahresbericht. Je Gruppe hoechstens fuenf Zeilen mit Balken und Anteil rechts, der Rest
// als "Uebrige"; die Marke "gemeldet" und das Geschaeftsjahr stehen einmal im Kopf der Gruppe. Balken und Anteil stehen in
// festen Spalten. [0.76] Fehlt die Gliederung, steht eine knappe Zeile statt eines ganzen Unterabschnitts. Die Anzeige
// kennt nur Firmenberichte.Ergebnis: Eine weitere Quelle (Europa, Asien) liefert dieselbe Datenform (Status.OK mit
// SecBericht.Auswertung) und erscheint ohne Umbau; ohne Quelle bleibt es bei einer Zeile mit Erklaerung.

private const val MAX_ZEILEN = 5

@Composable
internal fun WovonSieLebt(ergebnis: Firmenberichte.Ergebnis?, namen: Map<String, Pair<String, String>>) {
    when (ergebnis?.status) {
        null -> Hinweis(S.wsLuecke(S.wsLaedt))
        Status.OK -> {
            val b = ergebnis?.bericht
            if (b == null) Hinweis(S.wsLuecke(S.wsNichtLesbar)) else Auswertung(b, namen)
        }
        Status.KEIN_SEC -> Luecke(S.wsLuecke(S.wsNichtVerfuegbar), S.wsInfo("KEIN_SEC"))
        Status.KEIN_BERICHT -> Luecke(S.wsLuecke(S.wsNichtVerfuegbar), S.wsInfo("KEIN_BERICHT"))
        Status.OHNE_KONTAKT -> Luecke(S.wsLuecke(S.wsOhneKontakt), S.wsInfo("OHNE_KONTAKT"))
        Status.ZU_GROSS -> Hinweis(S.wsLuecke(S.wsZuGross))
        Status.NICHT_LESBAR -> Hinweis(S.wsLuecke(S.wsNichtLesbar))
        Status.FEHLER -> Hinweis(S.wsLuecke(S.wsFehler))
    }
}

@Composable
private fun Auswertung(b: SecBericht.Auswertung, namen: Map<String, Pair<String, String>>) {
    val leer = b.segmente.isEmpty() && b.regionen.isEmpty() && b.kunden.isEmpty() && b.segmenteStatus == 2 && b.regionenStatus == 2
    if (leer) {
        Luecke(S.wsLuecke(S.wsNichtVerfuegbar), S.wsInfo("LEER"))
        return
    }
    Zwischenkopf(S.wsTitel)
    Gruppe("SEGMENTE", b.segmente, b.segmenteStatus, b.jahr, namen, mitUebrige = true, gewinn = SegmentQualitaet.segmente(b), waehrung = b.gewinnWaehrung)
    Gruppe("REGIONEN", b.regionen, b.regionenStatus, b.jahr, namen, mitUebrige = true)
    Gruppe("KUNDEN", b.kunden, if (b.kunden.isEmpty()) 2 else 0, b.jahr, namen, mitUebrige = false)
}

// Bezeichnung eines Postens in der App-Sprache
internal fun postenName(p: Posten, namen: Map<String, Pair<String, String>>, gebiet: Boolean): String = when (p.k) {
    1 -> S.wsKunde(p.nr)
    2 -> S.wsKundenGruppe(p.nr)
    3 -> landName(namen, p.l)
    4 -> S.wsSitzland
    5 -> S.wsNichtUsa
    // Segmentnamen aus dem Bericht: haeufige englische Namen deutsch (USA, Kanada, Uebriges Ausland), Unbekanntes bleibt im Original
    else -> if (gebiet) S.wsGebiet(p.n) else app.tryfolio.engine.QuartalsNamen.segment(p.n, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE)
}

internal fun anteilText(a: Double): String = (a * 100).let { Fmt.pct(it, if (it < 10) 1 else 0) }

// status: 0 vorhanden, 1 nicht eindeutig gemeldet, 2 nicht gemeldet (die Gruppe fehlt dann)
@Composable
private fun Gruppe(
    key: String, posten: List<Posten>, status: Int, jahr: Int, namen: Map<String, Pair<String, String>>, mitUebrige: Boolean,
    gewinn: SegmentQualitaet.SegmentErgebnis? = null, waehrung: String = "",
) {
    if (status == 2) return
    if (status == 1) {
        Luecke(S.wsGruppe(key) + ": " + S.wsNichtEindeutig, S.wsInfo(key))
        return
    }
    GruppenKopf(S.wsGruppe(key), S.wsInfo(key), S.wsStand(jahr))
    val sichtbar: List<Triple<String, Double, DepotStreuung.Region?>> =
        if (mitUebrige && posten.size > MAX_ZEILEN) {
            posten.take(MAX_ZEILEN - 1).map { Triple(postenName(it, namen, key == "REGIONEN"), it.w, regionVon(key, it)) } +
                Triple(S.wsUebrige, posten.drop(MAX_ZEILEN - 1).sumOf { it.w }, null)
        } else posten.take(MAX_ZEILEN).map { Triple(postenName(it, namen, key == "REGIONEN"), it.w, regionVon(key, it)) }
    var gewinnInfo by rememberBlattOffen("WovonSieLebt:gewinnInfo#1")
    sichtbar.forEachIndexed { i, (name, anteil, region) ->
        val farbe = when {
            name == S.wsUebrige -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            region != null -> AnteilsFarben.region(region)
            else -> AnteilsFarben.folge(i)
        }
        // [0.83] Gewinn, Marge und Gewinnanteil des Segments in derselben Zeile, ein Tipp erklaert
        val z = gewinn?.zeilen?.firstOrNull { it.name == posten.getOrNull(i)?.n && name != S.wsUebrige }
        BalkenZeile(name, anteil, farbe, unter = z?.let { gewinnTeile(it.gewinn, it.marge, it.anteil, waehrung) }.orEmpty(), onClick = if (z != null) ({ gewinnInfo = true }) else null)
    }
    if (gewinn?.nichtZugeordnet != null) {
        val nz = gewinn.nichtZugeordnet ?: 0.0
        UnzugeordnetZeile(gewinnTeile(nz, null, gewinn.nichtZugeordnetAnteil, waehrung)) { gewinnInfo = true }
    }
    if (gewinnInfo) MarktInfoBlatt(Qualitaet083Texte.t("seg.titel"), Qualitaet083Texte.t("seg.info")) { gewinnInfo = false }
}

// [0.83] Teile unter einem Segment: Gewinn (mit Waehrungszeichen, wenn der Bericht die Waehrung nennt), Marge, Anteil am Konzerngewinn.
// Ein Verlust ist rot. Jeder Teil bleibt als Ganzes in einer Zeile.
internal class GewinnTeil(val text: String, val verlust: Boolean)

internal fun gewinnTeile(gewinn: Double, marge: Double?, anteil: Double?, waehrung: String): List<GewinnTeil> = buildList {
    val betrag = Fmt.compact(gewinn)
    add(GewinnTeil(if (waehrung.isBlank()) betrag else Fmt.mitSymbol(betrag, Derivatives.currencySymbol(waehrung)), gewinn < 0.0))
    marge?.let { add(GewinnTeil(Qualitaet083Texte.t("seg.marge", Fmt.pct(it * 100, 1)), it < 0.0)) }
    anteil?.let { add(GewinnTeil(Qualitaet083Texte.t("seg.anteil", Fmt.pct(it * 100, 0)), it < 0.0)) }
}

// Zeile fuer den Teil des Konzerngewinns ausserhalb der Segmente (Konzernkosten, Eliminierungen)
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnzugeordnetZeile(teile: List<GewinnTeil>, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 5.dp)) {
        Text(Qualitaet083Texte.t("seg.nichtZugeordnet"), style = MaterialTheme.typography.bodyMedium)
        GewinnZeilenTeile(teile)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GewinnZeilenTeile(teile: List<GewinnTeil>) {
    if (teile.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        teile.forEach { t ->
            Text(
                t.text, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false,
                color = if (t.verlust) LocalSignal.current.down else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// Region eines Postens der Gruppe REGIONEN (gleiche Farbe wie in der Streuung); Segmente und Kunden folgen der Farbfolge
private fun regionVon(key: String, p: Posten): DepotStreuung.Region? =
    if (key != "REGIONEN") null else AnteilsFarben.regionVon(p.n, if (p.k == 3) p.l else "")

// Zeile mit Bezeichnung, Balken und Anteil; Balken und Anteil stehen in festen Spalten, lange Bezeichnungen laufen in eine zweite Zeile
@Composable
internal fun BalkenZeile(name: String, anteil: Double, farbe: Color, unter: List<GewinnTeil> = emptyList(), onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            GewinnZeilenTeile(unter)
        }
        Spacer(Modifier.width(8.dp))
        Balken(anteil, farbe, Modifier.width(96.dp))
        Spacer(Modifier.width(8.dp))
        Text(anteilText(anteil), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 44.dp))
    }
}

@Composable
private fun Balken(anteil: Double, farbe: Color, modifier: Modifier) {
    Box(modifier.height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(anteil.toFloat().coerceIn(0.02f, 1f)).fillMaxHeight().balken(farbe))
    }
}

// Titel einer Gruppe mit der Marke "gemeldet" und dem Geschaeftsjahr rechts; ein Tipp zeigt die Erklaerung
@Composable
private fun GruppenKopf(titel: String, info: String, stand: String) {
    var offen by rememberBlattOffen("WovonSieLebt:offen#1")
    Row(
        Modifier.fillMaxWidth().clickable { offen = true }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtMarke(Einflussverzeichnis.Art.GEMELDET)
        Spacer(Modifier.width(10.dp))
        Text(titel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(stand, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f), maxLines = 1, softWrap = false)
    }
    if (offen) MarktInfoBlatt(titel, info) { offen = false }
}

// Knappe Zeile mit einer Aussage ueber die Quelle; ein Tipp zeigt den Grund
@Composable
private fun Luecke(text: String, info: String) {
    var offen by rememberBlattOffen("WovonSieLebt:offen#2")
    Row(
        Modifier.fillMaxWidth().clickable { offen = true }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (offen) MarktInfoBlatt(S.wsTitel, info) { offen = false }
}

@Composable
private fun Hinweis(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
}
