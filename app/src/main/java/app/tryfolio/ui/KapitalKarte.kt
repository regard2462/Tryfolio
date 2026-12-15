package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Kapitalverwendung
import app.tryfolio.engine.XbrlFassung
import app.tryfolio.i18n.Kapital083Texte
import app.tryfolio.i18n.S

// [0.83] Kapitalverwendung (unter Cashflow) und Schuldenfaelligkeiten (unter Bilanz) in den Finanzen einer US-Aktie. Betraege stehen in
// Dollar und folgen der Waehrung der Seite (umr). Ein Tipp auf eine Zeile zeigt ihre Erklaerung.

private fun t(key: String, vararg w: String) = Kapital083Texte.t(key, *w)

// Betraege stehen in der Berichtswaehrung der Firma (meist US-Dollar), die Seite rechnet in ihre Waehrung um
private fun dollar(umr: SeitenWaehrung, v: Double, waehrung: String = "USD") = umr.kompakt(v, waehrung)

// Renditen ohne Plus, nur Verluste tragen das Minuszeichen
private fun renditeText(v: Double) = if (v < 0) Fmt.signedPct(v, 1) else Fmt.pct(v, 1)

private fun pctGanz(v: Double) = Fmt.signedPct(v, if (kotlin.math.abs(v) >= 10.0) 0 else 1)

@Composable
private fun KapitalZeile(
    schluessel: String, label: String, wert: String, hint: String?, erklaerung: String, richtung: Double? = null,
    quelle: (@Composable () -> Unit)? = null,
) {
    var offen by rememberSaveable(schluessel) { mutableStateOf(false) }
    Column {
        if (richtung == null) KeyValueRow(label, wert, hint = hint, onClick = { offen = !offen })
        else Row(
            Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.padding(start = 12.dp)) { ChangeValue(richtung, wert, style = MaterialTheme.typography.bodyMedium, colored = false) }
        }
        if (offen) {
            StichpunktText(erklaerung, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = if (quelle == null) 10.dp else 4.dp))
            quelle?.invoke()
        }
    }
}

// Kapitalverwendung des juengsten Geschaeftsjahrs: Satz (aufklappbar mit dem Verlauf je Jahr), Aktienzahl, Aktienverguetung, Free Cashflow
@Composable
internal fun KapitalVerwendungAbschnitt(k: Kapitalverwendung.Ergebnis, umr: SeitenWaehrung, boersenwert: Double? = null, dividendenRendite: Double? = null) {
    val letzte = k.jahre.lastOrNull() ?: return
    val w = k.waehrung
    // Quelle und Art unter der Erklaerung: die Eingangsgroessen der Zeile mit Formular, Periode, Einreichungstag und Link
    fun quelle(vararg rollen: Pair<String, String?>): (@Composable () -> Unit)? {
        val e = rollen.mapNotNull { (r, art) -> letzte.quellen[r]?.let { QuellEintrag(r, art, it) } }
        if (e.isEmpty()) return null
        return { FaktQuellenBlock(e, k.cik, k.standard, XbrlFassung.Regel.ZULETZT, Modifier.padding(bottom = 6.dp)) }
    }
    val satz = k.satz?.let { Kapital083Texte.satz((app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE), it, ::pctGanz) { v -> dollar(umr, v, w) } }
    var offen by rememberSaveable("kapital083-verlauf") { mutableStateOf(false) }
    SectionHeader(t("k.titelJahr", letzte.ende.take(4)))
    if (satz != null) AufklappZeile(satz, "", offen) { offen = !offen }
    else if (k.jahre.size >= 2) AufklappZeile(t("k.verlauf"), "", offen) { offen = !offen }
    if (offen && k.jahre.size >= 2) {
        FinTabelle(
            kopf = listOf(
                Kopf(S.finJahr),
                Kopf(t("k.kopf.aktien"), erklaerung = t("k.verlauf.erkl")),
                Kopf(t("k.kopf.verg"), erklaerung = t("k.verlauf.erkl")),
                Kopf(t("k.kopf.fcf"), erklaerung = t("k.verlauf.erkl")),
            ).filterIndexed { i, _ -> i == 0 || spalteDa(k, i) },
            zeilen = k.jahre.reversed().map { j ->
                val z = ArrayList<Zelle>()
                if (spalteDa(k, 1)) z += j.aktienPct?.let { Zelle(Fmt.pct(kotlin.math.abs(it), 1), it) } ?: Zelle("–")
                if (spalteDa(k, 2)) z += Zelle(j.verguetungAnteil?.let { Fmt.pct(it, 1) } ?: "–")
                if (spalteDa(k, 3)) z += Zelle(j.fcfNachVerguetung?.let { dollar(umr, it, w) } ?: "–")
                j.ende.take(4) to z
            },
        )
    }
    letzte.aktien?.let { a ->
        KapitalZeile(
            "k-aktien", t("k.aktien"), letzte.aktienPct?.let { Fmt.pct(kotlin.math.abs(it), 1) } ?: "–",
            t("k.aktien.hint", Fmt.compact(a)), t("k.aktien.erkl"), letzte.aktienPct,
            quelle = quelle("aktien" to "verwaessert"),
        )
    }
    letzte.verguetungAnteil?.let { a ->
        KapitalZeile("k-verg", t("k.verg"), Fmt.pct(a, 1), letzte.verguetung?.let { dollar(umr, it, w) }, t("k.verg.erkl"), quelle = quelle("verguetung" to null, "umsatz" to null))
    }
    letzte.fcfNachVerguetung?.let { f ->
        KapitalZeile(
            "k-fcf", t("k.fcf"), dollar(umr, f, w), letzte.fcf?.let { t("k.fcf.hint", dollar(umr, it, w)) }, t("k.fcf.erkl"),
            quelle = quelle("betrieb" to null, "invest" to null, "verguetung" to null),
        )
    }
    // [0.88] Renditen nach Aktienverguetung; ohne Boersenwert oder ohne die noetigen Angaben fehlt die Zeile
    Kapitalverwendung.nachVerguetung(letzte, boersenwert, dividendenRendite)?.let { r ->
        val z = app.tryfolio.i18n.Zusatz0912Texte
        r.fcfRendite?.let { KapitalZeile("k-rend", z.t("k.rend"), renditeText(it), z.t("k.rend.hint"), z.t("k.rend.erkl")) }
        r.netto?.let { n ->
            KapitalZeile(
                "k-netto", z.t("k.netto"), renditeText(n),
                z.t("k.netto.hint", Fmt.pct(r.dividende ?: 0.0, 1), Fmt.pct(r.rueckkauf ?: 0.0, 1), Fmt.pct(r.verguetung ?: 0.0, 1)),
                z.t("k.netto.erkl"),
            )
        }
    }
}

private fun spalteDa(k: Kapitalverwendung.Ergebnis, i: Int): Boolean = when (i) {
    1 -> k.jahre.any { it.aktienPct != null }
    2 -> k.jahre.any { it.verguetungAnteil != null }
    else -> k.jahre.any { it.fcfNachVerguetung != null }
}

// Faelligkeiten in der Bilanz: Summe der naechsten fuenf Jahre, Balken je Jahr, Deckung. mitKopf: ohne Bilanzblock darueber steht die Ueberschrift.
@Composable
internal fun SchuldenFaelligkeit(
    f: Kapitalverwendung.Faelligkeit, umr: SeitenWaehrung, mitKopf: Boolean, waehrung: String = "USD", cik: String = "",
    standard: app.tryfolio.engine.Rechnungslegung.Standard = app.tryfolio.engine.Rechnungslegung.Standard.US_GAAP,
) {
    if (mitKopf) SectionHeader(S.balance)
    val basis = f.ende.take(4).toIntOrNull()
    KapitalZeile(
        "f-summe", t("f.titel"), dollar(umr, f.summe, waehrung), f.danach?.let { t("f.danach", dollar(umr, it, waehrung)) },
        t("f.erkl", app.tryfolio.market.Politik.tag(f.ende).takeIf { it > 0 }?.let { Fmt.date(it) } ?: f.ende),
        quelle = f.quelle?.let { q ->
            { FaktQuellenBlock(listOf(QuellEintrag("faellig", null, q)), cik, standard, XbrlFassung.Regel.ZULETZT, Modifier.padding(bottom = 6.dp)) }
        },
    )
    if (basis != null) {
        FaelligBalken(
            f.jahre, List(f.jahre.size) { "'" + ((basis + 1 + it) % 100).toString().padStart(2, '0') }, { dollar(umr, it, waehrung) },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
    val d = f.deckung
    val signal = LocalSignal.current
    when {
        f.faellig2 <= 0.0 -> if (f.mittel != null) KapitalZeile("f-deckung", t("f.deckung"), t("f.deckung.keine"), null, t("f.deckung.erkl"))
        d != null -> {
            var offen by rememberSaveable("f-deckung") { mutableStateOf(false) }
            Column {
                KeyValueRow(
                    t("f.deckung"), t("f.deckung.wert", Fmt.num(d, 1)), valueColor = if (d < 1.0) signal.down else null,
                    hint = t("f.deckung.hint", dollar(umr, f.mittel ?: 0.0, waehrung), dollar(umr, f.faellig2, waehrung)), onClick = { offen = !offen },
                )
                if (offen) StichpunktText(t("f.deckung.erkl"), modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp))
            }
        }
    }
}

// Balken je Jahr in der Farbe der Kategorie Blau, der Betrag klein darueber, wenn er bei allen Balken passt
@Composable
private fun FaelligBalken(werte: List<Double>, jahre: List<String>, text: (Double) -> String, modifier: Modifier = Modifier) {
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.labelSmall
    val hoechst = (werte.maxOrNull() ?: 0.0).coerceAtLeast(1e-9)
    BoxWithConstraints(modifier) {
        val breite = constraints.maxWidth / werte.size
        val betraege = remember(werte) { werte.map(text) }
        val passt = betraege.all { messer.measure(it, stil, maxLines = 1, softWrap = false).size.width + 8 <= breite }
        Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            werte.forEachIndexed { i, v ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (passt) Text(betraege[i], style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    Box(
                        Modifier.padding(top = 2.dp).fillMaxWidth(0.7f).height((44.0 * (v / hoechst).coerceIn(0.0, 1.0)).dp.coerceAtLeast(2.dp))
                            .clip(RoundedCornerShape(3.dp)).background(Kategorie.blau),
                    )
                    Text(jahre[i], style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}
