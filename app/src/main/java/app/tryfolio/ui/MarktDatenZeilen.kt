package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.KursNachZahlen
import app.tryfolio.engine.KurszielVerlauf
import app.tryfolio.engine.ListenAuswahl
import app.tryfolio.engine.Szenario
import app.tryfolio.engine.Trendregime
import app.tryfolio.i18n.MarktDaten0812Texte as T
import app.tryfolio.plattform.horizontalScrollMaus
import app.tryfolio.ui.umbruch.Text

// Zeilen aus der Runde vom 08.12.2026, alle in vorhandenen Abschnitten: Kursreaktion nach Zahlen, Kursziel-Verlauf, Szenarien
// unter dem Reverse-DCF, Trendregime im Indikatorblatt, Filter der Boersengaenge.

// Zeile mit Bezeichnung und Wert; ein Tipp zeigt darunter die Erklaerung.
@Composable
internal fun ErklaerWert(label: String, wert: String, farbe: Color?, info: String) {
    var offen by rememberSaveable(label) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        KeyValueRow(label, wert, valueColor = farbe, onClick = { offen = !offen })
        if (offen) Text(
            info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
    }
}

// Pausiert die Hauptquelle Yahoo gerade nach einer Ablehnung (zu viele Abrufe)? Die Pause steht auf dem Geraet (AbrufAblage).
internal fun quelleKurzPausiert(): Boolean = app.tryfolio.engine.AnzeigeZustand.fehlerart(
    ohneNetz = false, quelleAus = false,
    pausiert = app.tryfolio.engine.Quellenbuendel.sperrSchluesselFuer("yahoo", listOf("query1.finance.yahoo.com", "query2.finance.yahoo.com"))
        .any { app.tryfolio.market.AbrufAblage.gesperrt(it) },
) == app.tryfolio.engine.AnzeigeZustand.Fehlerart.PAUSIERT

// Alter als Text: gerade eben, vor N Min., vor N Std., gestern, vor N Tagen
internal fun relativText(alterMs: Long): String {
    val r = app.tryfolio.engine.AnzeigeZustand.relativ(alterMs)
    return when (r.alter) {
        app.tryfolio.engine.AnzeigeZustand.Alter.GERADE -> T.t("rel.gerade")
        app.tryfolio.engine.AnzeigeZustand.Alter.MINUTEN -> T.t("rel.min", r.einheit.toString())
        app.tryfolio.engine.AnzeigeZustand.Alter.STUNDEN -> T.t("rel.std", r.einheit.toString())
        app.tryfolio.engine.AnzeigeZustand.Alter.GESTERN -> T.t("rel.gestern")
        app.tryfolio.engine.AnzeigeZustand.Alter.TAGE -> T.t("rel.tage", r.einheit.toString())
    }
}

@Composable
private fun farbeFuer(p: Double): Color? = if (p > 0.0) LocalSignal.current.up else if (p < 0.0) LocalSignal.current.down else null

// Eroeffnungsluecke, 7 und 30 Tage nach der Reaktion, dazu Umsatz gegen das Vorjahresquartal
@Composable
internal fun KursNachZahlenZeilen(f: KursNachZahlen.Folge?, umsatzVorjahr: Double?, secHinweis: String? = null) {
    val info = T.t("kz.info")
    f?.luecke?.let { ErklaerWert(T.t("kz.luecke"), Fmt.signedPct(it, 1), farbeFuer(it), info) }
    f?.tag7?.let { ErklaerWert(T.t("kz.tag7"), Fmt.signedPct(it, 1), farbeFuer(it), info) }
    f?.tag30?.let { ErklaerWert(T.t("kz.tag30"), Fmt.signedPct(it, 1), farbeFuer(it), info) }
    umsatzVorjahr?.let { KeyValueRow(T.t("kz.umsatz"), Fmt.signedPct(it, 1), valueColor = farbeFuer(it)) }
    if (umsatzVorjahr == null && secHinweis != null) SecHinweisZeile(secHinweis)
}

// Mittleres Kursziel der Haeuser heute und vor 3, 6 und 12 Monaten
@Composable
internal fun KurszielVerlaufZeilen(staende: List<KurszielVerlauf.Stand>, preis: (Double) -> String) {
    if (staende.size < 2) return
    val info = T.t("ziel.info")
    staende.forEach { s ->
        Column(Modifier.fillMaxWidth()) {
            KeyValueRow(
                if (s.monateZurueck == 0) T.t("ziel.heute") else T.t("ziel.vor", s.monateZurueck.toString()),
                preis(s.mittel), hint = T.t("ziel.haeuser", s.anzahl.toString()),
            )
        }
    }
    Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
}

// Drei Faelle und Hoechstkurs unter dem Reverse-DCF
@Composable
internal fun SzenarioZeilen(e: Szenario.Ergebnis, rendite: Double, hoechstPreis: String?) {
    Text(
        T.t("sz.titel"), style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp),
    )
    val info = T.t("sz.info", Fmt.num(e.spanne, 1))
    listOf("sz.bear" to e.bear, "sz.base" to e.base, "sz.bull" to e.bull).forEach { (k, f) ->
        ErklaerWert(T.t(k, Fmt.pct(f.wachstum, 1)), T.t("sz.wert", Fmt.signedPct(f.rendite, 1)), farbeFuer(f.rendite), info)
    }
    if (hoechstPreis != null) ErklaerWert(T.t("sz.hoechst", Fmt.pct(rendite, 1)), hoechstPreis, null, info)
    // Rechtshinweis nur, wo die Fassung ihn fuehrt (Schluessel fehlt sonst)
    T.t("sz.recht").takeIf { it.isNotBlank() }?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    }
}

// Trendregime in einer Zeile oben im Indikatorblatt
@Composable
internal fun TrendregimeZeile(r: Trendregime.Regime) {
    val farbe = when (Trendregime.richtung(r)) { 1 -> LocalSignal.current.up; -1 -> LocalSignal.current.down; else -> null }
    ErklaerWert(T.t("tr.titel"), T.t("tr." + r.name), farbe, T.t("tr.info"))
}

// Filterleiste der Boersengaenge: Dealgroesse und Typ als Pillen
@Composable
internal fun IpoFilterLeiste(
    groesse: ListenAuswahl.Groesse, typ: ListenAuswahl.Typ, onGroesse: (ListenAuswahl.Groesse) -> Unit, onTyp: (ListenAuswahl.Typ) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ListenAuswahl.Groesse.entries.forEach { g ->
            Chip(T.t(when (g) { ListenAuswahl.Groesse.ALLE -> "ipo.alle"; ListenAuswahl.Groesse.AB_100 -> "ipo.g100"; ListenAuswahl.Groesse.AB_500 -> "ipo.g500"; ListenAuswahl.Groesse.AB_1000 -> "ipo.g1000" }), groesse == g) { onGroesse(g) }
        }
        ListenAuswahl.Typ.entries.filter { it != ListenAuswahl.Typ.ALLE }.forEach { t ->
            Chip(T.t(if (t == ListenAuswahl.Typ.OHNE_SPAC) "ipo.ohneSpac" else "ipo.nurSpac"), typ == t) { onTyp(if (typ == t) ListenAuswahl.Typ.ALLE else t) }
        }
    }
}
