package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.IpoBlatt
import app.tryfolio.engine.IpoProspekt
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.IpoTexte
import kotlin.math.abs

// Graphics of the detail sheet of an IPO (0.78): price range, size against the other offerings, the first
// trading day of other IPOs, their price after the start, shareholders and banks from the prospectus.

internal fun ipoText(key: String, vararg w: String): String = IpoTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Distance of a day from today in words.
internal fun ipoDaysText(tage: Long): String = when {
    tage > 1 -> ipoText("tage.in", Fmt.num(tage.toDouble(), 0))
    tage == 1L -> ipoText("tage.morgen")
    tage == 0L -> ipoText("tage.heute")
    tage == -1L -> ipoText("tage.gestern")
    else -> ipoText("tage.vor", Fmt.num(abs(tage).toDouble(), 0))
}

// Price range: bar with a line in the middle, below it lowest price, middle and highest price.
@Composable
internal fun IpoRange(von: Double, bis: Double, modifier: Modifier = Modifier) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val stil = MaterialTheme.typography.bodySmall
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val h = 8.dp.toPx()
            val oben = (size.height - h) / 2
            drawRoundRect(bahn, Offset(0f, oben), Size(size.width, h), CornerRadius(h / 2))
            drawLine(grau, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 1.5.dp.toPx())
        }
        Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(ipoSinglePrice(von), style = stil, maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.CenterStart))
            Text(
                app.tryfolio.i18n.S.ipoSpanneMitte + " " + ipoSinglePrice((von + bis) / 2), style = stil, color = grau,
                maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.Center),
            )
            Text(ipoSinglePrice(bis), style = stil, maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }
}

// Volume of this offering, median of the others and the largest other one as bars on the same scale.
@Composable
internal fun IpoSizeBars(g: IpoBlatt.Groesse) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        // This offering in the first, median and largest offering in the following colours of the shared sequence
        SituationBarRow(ipoText("groesse.dieses"), ipoDollarText(g.volumen), g.anteil, AnteilsFarben.sequenceOf(0), null)
        SituationBarRow(ipoText("groesse.median"), ipoDollarText(g.median), g.anteilMedian, AnteilsFarben.sequenceOf(1), null)
        if (g.ausserSkala) {
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(g.groesstesName, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
                Text(ipoDollarText(g.groesstes), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
            }
        } else SituationBarRow(g.groesstesName, ipoDollarText(g.groesstes), g.anteilGroesstes, AnteilsFarben.sequenceOf(2), null)
    }
}

// First trading day per IPO as bars around the zero line, ascending; this offering bold, the others
// pale. Below the ends are the weakest and the strongest value.
@Composable
internal fun IpoFirstDaysBars(e: IpoBlatt.ErsteTage) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val stil = MaterialTheme.typography.bodySmall
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(72.dp)) {
            val n = e.werte.size
            val luecke = 2.dp.toPx()
            val w = ((size.width - luecke * (n - 1)) / n).coerceAtLeast(1f)
            val hoch = maxOf(e.staerkster, 0.0)
            val tief = minOf(e.schwaechster, 0.0)
            val spanne = (hoch - tief).takeIf { it > 1e-9 } ?: 1.0
            val null_ = (size.height * (hoch / spanne)).toFloat()
            val mindest = 1.dp.toPx()
            e.werte.forEachIndexed { i, v ->
                val h = maxOf((size.height * (abs(v) / spanne)).toFloat(), mindest)
                val farbe = (if (v > 0) signal.up else if (v < 0) signal.down else grau).copy(alpha = if (e.eigen < 0 || i == e.eigen) 1f else 0.45f)
                barRect(farbe, Offset(i * (w + luecke), if (v >= 0) null_ - h else null_), Size(w, h))
            }
            drawLine(grau.copy(alpha = 0.6f), Offset(0f, null_), Offset(size.width, null_), strokeWidth = 1.dp.toPx())
        }
        Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(
                Fmt.signedPct(e.schwaechster, 1), style = stil, color = signal.forChange(e.schwaechster), maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.CenterStart),
            )
            Text(
                Fmt.signedPct(e.staerkster, 1), style = stil, color = signal.forChange(e.staerkster), maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
        // The bold bar gets its name
        if (e.eigen >= 0) {
            val v = e.werte[e.eigen]
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 6.dp, height = 12.dp).background(if (v > 0) signal.up else if (v < 0) signal.down else grau))
                Spacer(Modifier.width(8.dp))
                Text(ipoText("erste.eigen"), style = stil, color = grau)
            }
        }
    }
}

// Number without decimals with thousands separator dot
internal fun ipoCountText(n: Int): String = Fmt.num(n.toDouble(), 0)

// „Median −3,2 % · 212 Börsengänge“ below the bar of a period; jahre: time span of the sample.
internal fun ipoDeadlineSuffix(f: IpoBlatt.Frist, jahre: String? = null): String = ipoText(
    "verlauf.zusatz", Fmt.signedPct(f.median, 1),
    if (jahre == null) ipoText("verlauf.anzahl", ipoCountText(f.anzahl)) else ipoText("verlauf.anzahlJahre", ipoCountText(f.anzahl), jahre),
)

// One period after the start: share below the issue price as the red part of the bar, the rest green; below it
// median and number of cases.
@Composable
internal fun IpoDeadlineRow(f: IpoBlatt.Frist, zusatz: String) {
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        SituationBarRow(
            ipoText("verlauf." + f.tage), Fmt.pct(f.anteilUnter * 100.0, 0), 0.0, signal.down, null,
            balken = { SituationBar(1.0, signal.up, vorn = f.anteilUnter, vornFarbe = signal.down) },
        )
        Text(zusatz, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
    }
}

// A shareholder: name, share before the offering and bar against the largest.
@Composable
internal fun IpoHolderRow(h: IpoProspekt.Halter, groesster: Double) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        SituationBarRow(h.name, Fmt.pct(h.anteil, 1), if (groesster > 0) h.anteil / groesster else 0.0, AnteilsFarben.sequenceOf(h.name.hashCode()), null)
    }
}

// A bank: with share counts, its share of the allocation as a bar, otherwise only the name.
@Composable
internal fun IpoBankRow(b: IpoProspekt.Bank, summe: Long, groesste: Long) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        val aktien = b.aktien
        if (aktien != null && summe > 0) {
            SituationBarRow(b.name, Fmt.pct(aktien * 100.0 / summe, 0), aktien.toDouble() / groesste, AnteilsFarben.sequenceOf(b.name.hashCode()), null)
        } else Text(b.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 5.dp))
    }
}

// Share count compact, without a line break within the value
internal fun ipoShareCount(n: Long): String = Fmt.compact(n.toDouble()).replace(' ', ' ')

// „7,5 Mio. (60 %)“ to the right of a bar's name
private fun ipoShareFraction(n: Long, ganz: Long, stellen: Int = 0): String =
    ipoShareCount(n) + " (" + Fmt.pct(n * 100.0 / ganz, stellen) + ")"

// Offering according to the prospectus: free float share, split of new shares versus sale by existing shareholders,
// over-allotment, share classes with votes and the shares added at the end of the lock-up period. Whatever the
// prospectus does not name has no row. ende: date on which a period of that many days expires (if known).
internal fun LazyListScope.ipoOffering(prospekt: IpoProspekt.Auszug, ende: (Int) -> String?) {
    val ang = prospekt.angebot ?: return
    val angeboten = ang.angeboten?.takeIf { it > 0 }
    val danach = ang.danach
    val frei = ang.frei
    val neu = ang.neu
    val verkauf = ang.verkauf
    val teilung = angeboten != null && neu != null && verkauf != null && neu + verkauf == angeboten
    val gattungen = if (danach != null && danach > 0 && abs(ang.gattungen.sumOf { it.aktien } - danach) <= danach / 10_000) ang.gattungen.filter { it.aktien * 10_000L >= danach } else emptyList()
    val freigabe = if (prospekt.sperrfristTage != null) IpoProspekt.releasedShares(ang, prospekt.gesperrt) else null
    if (frei == null && danach == null && !teilung && ang.mehrzuteilung == null && gattungen.isEmpty() && freigabe == null) return
    item(key = "ang-titel") { SectionHeader(ipoText("angebot.titel")) }
    if (frei != null) item(key = "ang-frei") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            SituationBarRow(ipoText("angebot.frei"), Fmt.pct(frei, 1), frei / 100.0, AnteilsFarben.sequenceOf(0), null)
        }
    }
    if (danach != null) item(key = "ang-danach") { KeyValueRow(ipoText("angebot.danach"), ipoShareCount(danach)) }
    if (teilung && angeboten != null && neu != null && verkauf != null) {
        if (neu > 0 && verkauf > 0) item(key = "ang-teilung") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                SituationBarRow(ipoText("angebot.neu"), ipoShareFraction(neu, angeboten), neu.toDouble() / angeboten, AnteilsFarben.sequenceOf(1), null)
                SituationBarRow(ipoText("angebot.verkauf"), ipoShareFraction(verkauf, angeboten), verkauf.toDouble() / angeboten, AnteilsFarben.sequenceOf(2), null)
            }
        } else item(key = "ang-teilung") {
            val nurNeu = neu > 0
            KeyValueRow(
                ipoText("angebot.herkunft"), ipoText(if (nurNeu) "angebot.nurNeu" else "angebot.nurVerkauf"),
                hint = ipoText(if (nurNeu) "angebot.nurNeuHint" else "angebot.nurVerkaufHint"),
            )
        }
    }
    ang.mehrzuteilung?.let { m ->
        item(key = "ang-mehr") {
            KeyValueRow(
                ipoText("angebot.mehr"), ipoShareCount(m),
                hint = angeboten?.let { ipoText("angebot.mehrAnteil", Fmt.pct(m * 100.0 / it, 0)) },
            )
        }
    }
    if (gattungen.isNotEmpty()) {
        item(key = "ang-gattungen") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                gattungen.forEachIndexed { i, g ->
                    val name = g.stimmen?.let { s ->
                        ipoText("angebot.klasseMit", g.name, if (s == 1) ipoText("angebot.stimme1") else ipoText("angebot.stimmen", s.toString()))
                    } ?: ipoText("angebot.klasse", g.name)
                    SituationBarRow(name, ipoShareFraction(g.aktien, danach ?: 1L, 1), g.aktien.toDouble() / (danach ?: 1L), AnteilsFarben.sequenceOf(3 + i), null)
                }
            }
        }
        ang.stimmenAnteil?.let { x -> item(key = "ang-stimmen") { KeyValueRow(ipoText("angebot.stimmanteil"), Fmt.pct(x, 1)) } }
    }
    if (freigabe != null && danach != null && danach > 0) item(key = "ang-freigabe") {
        val tage = prospekt.sperrfristTage ?: 0
        val wann = ende(tage)?.let { ipoText("freigabe.ab", it) } ?: ipoText("freigabe.nach", Fmt.num(tage.toDouble(), 0))
        KeyValueRow(
            ipoText("freigabe"), ipoShareCount(freigabe),
            hint = ipoText("freigabe.hint", Fmt.pct(freigabe * 100.0 / danach, 1), wann),
        )
    }
}

// Staggered release of the existing shares: per step the days and the share that is free by then. Only with unambiguous
// steps in the prospectus.
internal fun LazyListScope.ipoStages(prospekt: IpoProspekt.Auszug, ende: (Int) -> String?) {
    if (prospekt.stufen.isEmpty()) return
    item(key = "stufen-titel") { SectionHeader(ipoText("stufen.titel")) }
    items(prospekt.stufen, key = { "stufe-" + it.tage }, contentType = { "stufe" }) { st ->
        KeyValueRow(
            ipoText("stufen.zeile", Fmt.num(st.tage.toDouble(), 0)), ipoText("stufen.bis", Fmt.pct(st.anteil, 0)),
            hint = ende(st.tage)?.let { ipoText("freigabe.ab", it) },
        )
    }
}
