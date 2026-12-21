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

// [0.83] Use of capital (under cash flow) and debt maturities (under balance sheet) in the financials of a US stock. Amounts are in
// dollars and follow the page's currency (umr). A tap on a row shows its explanation.

private fun t(key: String, vararg w: String) = Kapital083Texte.t(key, *w)

// Amounts are in the company's reporting currency (mostly US dollar), the page converts to its currency
private fun dollar(umr: SeitenWaehrung, v: Double, waehrung: String = "USD") = umr.compacted(v, waehrung)

// Yields without a plus, only losses carry the minus sign
private fun returnPercentText(v: Double) = if (v < 0) Fmt.signedPct(v, 1) else Fmt.pct(v, 1)

private fun signedWholePct(v: Double) = Fmt.signedPct(v, if (kotlin.math.abs(v) >= 10.0) 0 else 1)

@Composable
private fun CapitalRow(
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
            BulletText(erklaerung, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = if (quelle == null) 10.dp else 4.dp))
            quelle?.invoke()
        }
    }
}

// Use of capital of the latest fiscal year: sentence (expandable with the history per year), share count, stock compensation, free cash flow
@Composable
internal fun CapitalUseSection(k: Kapitalverwendung.Ergebnis, umr: SeitenWaehrung, boersenwert: Double? = null, dividendenRendite: Double? = null) {
    val letzte = k.jahre.lastOrNull() ?: return
    val w = k.waehrung
    // Source and type below the explanation: the input figures of the row with form, period, filing date and link
    fun quelle(vararg rollen: Pair<String, String?>): (@Composable () -> Unit)? {
        val e = rollen.mapNotNull { (r, art) -> letzte.quellen[r]?.let { QuellEintrag(r, art, it) } }
        if (e.isEmpty()) return null
        return { FactSourcesBlock(e, k.cik, k.standard, XbrlFassung.Regel.ZULETZT, Modifier.padding(bottom = 6.dp)) }
    }
    val satz = k.satz?.let { Kapital083Texte.sentenceOrRate((app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE), it, ::signedWholePct) { v -> dollar(umr, v, w) } }
    var offen by rememberSaveable("kapital083-verlauf") { mutableStateOf(false) }
    SectionHeader(t("k.titelJahr", letzte.ende.take(4)))
    if (satz != null) ExpandRow(satz, "", offen) { offen = !offen }
    else if (k.jahre.size >= 2) ExpandRow(t("k.verlauf"), "", offen) { offen = !offen }
    if (offen && k.jahre.size >= 2) {
        FinTable(
            kopf = listOf(
                Kopf(S.finJahr),
                Kopf(t("k.kopf.aktien"), erklaerung = t("k.verlauf.erkl")),
                Kopf(t("k.kopf.verg"), erklaerung = t("k.verlauf.erkl")),
                Kopf(t("k.kopf.fcf"), erklaerung = t("k.verlauf.erkl")),
            ).filterIndexed { i, _ -> i == 0 || hasColumnData(k, i) },
            zeilen = k.jahre.reversed().map { j ->
                val z = ArrayList<Zelle>()
                if (hasColumnData(k, 1)) z += j.aktienPct?.let { Zelle(Fmt.pct(kotlin.math.abs(it), 1), it) } ?: Zelle("–")
                if (hasColumnData(k, 2)) z += Zelle(j.verguetungAnteil?.let { Fmt.pct(it, 1) } ?: "–")
                if (hasColumnData(k, 3)) z += Zelle(j.fcfNachVerguetung?.let { dollar(umr, it, w) } ?: "–")
                j.ende.take(4) to z
            },
        )
    }
    letzte.aktien?.let { a ->
        CapitalRow(
            "k-aktien", t("k.aktien"), letzte.aktienPct?.let { Fmt.pct(kotlin.math.abs(it), 1) } ?: "–",
            t("k.aktien.hint", Fmt.compact(a)), t("k.aktien.erkl"), letzte.aktienPct,
            quelle = quelle("aktien" to "verwaessert"),
        )
    }
    letzte.verguetungAnteil?.let { a ->
        CapitalRow("k-verg", t("k.verg"), Fmt.pct(a, 1), letzte.verguetung?.let { dollar(umr, it, w) }, t("k.verg.erkl"), quelle = quelle("verguetung" to null, "umsatz" to null))
    }
    letzte.fcfNachVerguetung?.let { f ->
        CapitalRow(
            "k-fcf", t("k.fcf"), dollar(umr, f, w), letzte.fcf?.let { t("k.fcf.hint", dollar(umr, it, w)) }, t("k.fcf.erkl"),
            quelle = quelle("betrieb" to null, "invest" to null, "verguetung" to null),
        )
    }
    // [0.88] Yields after stock compensation; without market capitalisation or without the necessary data the row is missing
    Kapitalverwendung.afterCompensation(letzte, boersenwert, dividendenRendite)?.let { r ->
        val z = app.tryfolio.i18n.Zusatz0912Texte
        r.fcfRendite?.let { CapitalRow("k-rend", z.t("k.rend"), returnPercentText(it), z.t("k.rend.hint"), z.t("k.rend.erkl")) }
        r.netto?.let { n ->
            CapitalRow(
                "k-netto", z.t("k.netto"), returnPercentText(n),
                z.t("k.netto.hint", Fmt.pct(r.dividende ?: 0.0, 1), Fmt.pct(r.rueckkauf ?: 0.0, 1), Fmt.pct(r.verguetung ?: 0.0, 1)),
                z.t("k.netto.erkl"),
            )
        }
    }
}

private fun hasColumnData(k: Kapitalverwendung.Ergebnis, i: Int): Boolean = when (i) {
    1 -> k.jahre.any { it.aktienPct != null }
    2 -> k.jahre.any { it.verguetungAnteil != null }
    else -> k.jahre.any { it.fcfNachVerguetung != null }
}

// Maturities in the balance sheet: sum of the next five years, bar per year, coverage. mitKopf: without a balance sheet block above, the heading is shown.
@Composable
internal fun DebtMaturity(
    f: Kapitalverwendung.Faelligkeit, umr: SeitenWaehrung, mitKopf: Boolean, waehrung: String = "USD", cik: String = "",
    standard: app.tryfolio.engine.Rechnungslegung.Standard = app.tryfolio.engine.Rechnungslegung.Standard.US_GAAP,
) {
    if (mitKopf) SectionHeader(S.balance)
    val basis = f.ende.take(4).toIntOrNull()
    CapitalRow(
        "f-summe", t("f.titel"), dollar(umr, f.summe, waehrung), f.danach?.let { t("f.danach", dollar(umr, it, waehrung)) },
        t("f.erkl", app.tryfolio.market.Politik.dayOf(f.ende).takeIf { it > 0 }?.let { Fmt.date(it) } ?: f.ende),
        quelle = f.quelle?.let { q ->
            { FactSourcesBlock(listOf(QuellEintrag("faellig", null, q)), cik, standard, XbrlFassung.Regel.ZULETZT, Modifier.padding(bottom = 6.dp)) }
        },
    )
    if (basis != null) {
        MaturityBars(
            f.jahre, List(f.jahre.size) { "'" + ((basis + 1 + it) % 100).toString().padStart(2, '0') }, { dollar(umr, it, waehrung) },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
    val d = f.deckung
    val signal = LocalSignal.current
    when {
        f.faellig2 <= 0.0 -> if (f.mittel != null) CapitalRow("f-deckung", t("f.deckung"), t("f.deckung.keine"), null, t("f.deckung.erkl"))
        d != null -> {
            var offen by rememberSaveable("f-deckung") { mutableStateOf(false) }
            Column {
                KeyValueRow(
                    t("f.deckung"), t("f.deckung.wert", Fmt.num(d, 1)), valueColor = if (d < 1.0) signal.down else null,
                    hint = t("f.deckung.hint", dollar(umr, f.mittel ?: 0.0, waehrung), dollar(umr, f.faellig2, waehrung)), onClick = { offen = !offen },
                )
                if (offen) BulletText(t("f.deckung.erkl"), modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp))
            }
        }
    }
}

// Bar per year in the colour of the blue category, the amount small above it if it fits for all bars
@Composable
private fun MaturityBars(werte: List<Double>, jahre: List<String>, text: (Double) -> String, modifier: Modifier = Modifier) {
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
