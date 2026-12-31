package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.engine.Wirkungskette
import app.tryfolio.engine.Wirkungskette.Aussage
import app.tryfolio.engine.Wirkungskette.Fall
import app.tryfolio.engine.Wirkungskette.Lage
import app.tryfolio.engine.Wirkungskette.Reaktion
import app.tryfolio.engine.Wirkungskette.ZeilenArt
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.NasdaqKalender
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.LocalDate
import kotlin.math.abs

// [Wirkungskette] Cards „Was die Zahlen bedeuten“ (what the figures mean) in the Outlook tab, short reference in the event list and line in the
// daily review. The calculation is in engine/Wirkungskette.kt, only presentation here.

private fun inGerman() = I18n.lang == Lang.DE

private fun valueFor(t: String) = NasdaqKalender.economicValueText(t, inGerman())

private fun chainItemText(p: Wirkungskette.Posten): String =
    if (p.lage == Lage.ERWARTET) S.wkValueEqual(p.art.name, valueFor(p.ist)) + ", " +
        (if (p.bezug == Wirkungskette.Bezug.ERWARTUNG) S.qzExpected(valueFor(p.referenz)) else S.nkPrevious(valueFor(p.referenz)))
    else S.wkValueInstead(p.art.name, valueFor(p.ist), valueFor(p.referenz))

// Heading: statement in one line, then the most important value
private fun headerText(a: Aussage): String {
    val k = a.kopf
    val satz = when (a.fall) {
        Fall.ZINS_STRAFFER, Fall.ZINS_LOCKERER, Fall.ZINS_ERWARTET -> S.wkRateHeader(S.wkCentralBank(a.region.name), a.fall.name)
        Fall.GOLDILOCKS, Fall.HEISS, Fall.STAGFLATION, Fall.SCHWACH_ENTSPANNT, Fall.GEMISCHT, Fall.ERWARTET -> S.wkCaseHeader(a.fall.name)
        else -> if (k != null) S.wkSituation(k.art.thema.name, k.lage.name) else S.wkCaseHeader(Fall.ERWARTET.name)
    }
    val zusatz = if (k != null && k.bezug == Wirkungskette.Bezug.VORWERT && a.fall != Fall.ZINS_STRAFFER && a.fall != Fall.ZINS_LOCKERER) S.wkVorwertZusatz else ""
    return satz + zusatz + (k?.let { ": " + chainItemText(it) }.orEmpty())
}

private fun sectorListText(liste: List<Wirkungskette.Sektor>): String {
    val n = liste.map { S.wkSectorText(it.name) }
    return if (n.size <= 1) n.joinToString("") else n.dropLast(1).joinToString(", ") + " " + S.wkUnd + " " + n.last()
}

// Links of the chain in the order interest rate, yield, currency, sectors
private fun chainLinks(a: Aussage): List<String> {
    val k = a.kette ?: return emptyList()
    val glieder = ArrayList<String>()
    k.zins?.let { glieder += S.wkRate(it.name, S.wkCentralBank(a.region.name)) }
    k.rendite?.let { glieder += S.wkYield(it.name) }
    k.waehrung?.let { glieder += S.wkCurrency(it.name, S.wkCurrencyName(a.region.name)) }
    val s = ArrayList<String>()
    if (k.belastet.isNotEmpty()) s += S.wkPressured(sectorListText(k.belastet))
    if (k.gestuetzt.isNotEmpty()) s += S.wkSupported(sectorListText(k.gestuetzt))
    if (s.isNotEmpty()) glieder += s.joinToString(", ")
    return glieder
}

private fun basisPointsText(v: Double): String = (if (abs(v) < 0.05) "" else if (v > 0) "+" else "−") + Fmt.num(abs(v), 1) + " " + S.wkBp

private fun trendRowName(z: Wirkungskette.Zeile): String =
    if (z.art == ZeilenArt.SEKTOR) S.wkSectorText(z.schluessel).replaceFirstChar { it.uppercase() } else S.wkMarketText(z.schluessel)

private fun chainRowValue(z: Wirkungskette.Zeile): String = if (z.bp) basisPointsText(z.aenderung) else Fmt.signedPct(z.aenderung, 1)

private fun ratePathText(zp: Wirkungskette.ZinsPfad): String = S.wkRateFutures(Fmt.num(zp.vorher, 2) + " %", Fmt.num(zp.nachher, 2) + " %")

// Derivation as text of the info sheet
private fun explanationSheetText(a: Aussage, r: Reaktion?, zp: Wirkungskette.ZinsPfad?): String {
    val sb = StringBuilder()
    sb.append(S.wkBlattMeldungen).append('\n')
    for (p in a.posten) {
        val kopf = if (p.art == Wirkungskette.Art.ZINSENTSCHEID) S.wkRateHeader(S.wkCentralBank(p.region.name), when (p.lage) {
            Lage.STAERKER -> Fall.ZINS_STRAFFER.name
            Lage.SCHWAECHER -> Fall.ZINS_LOCKERER.name
            else -> Fall.ZINS_ERWARTET.name
        }) else S.wkSituation(p.art.thema.name, p.lage.name)
        sb.append("• ").append(kopf).append(": ").append(chainItemText(p))
        if (p.bezug == Wirkungskette.Bezug.VORWERT) sb.append(S.wkVorwertZusatz)
        sb.append('\n')
    }
    sb.append('\n').append(S.wkBlattHerleitung).append('\n')
    val k = a.kette
    if (k == null) sb.append(S.wkNoConsequence(a.fall.name)).append('\n')
    else {
        k.zins?.let { sb.append("• ").append(S.wkWhyRate(it.name)).append('\n') }
        k.rendite?.let { sb.append("• ").append(S.wkWhyYield(it.name)).append('\n') }
        k.waehrung?.let { sb.append("• ").append(S.wkWhyCurrency(it.name)).append('\n') }
        for (s in k.belastet + k.gestuetzt) sb.append("• ").append(S.wkWhySector(s.name)).append('\n')
    }
    if (r != null && r.zeilen.isNotEmpty()) {
        sb.append('\n').append(S.wkBlattReaktion).append('\n')
        for (z in r.zeilen) sb.append("• ").append(trendRowName(z)).append(": ").append(chainRowValue(z)).append('\n')
        zp?.let { sb.append("• ").append(ratePathText(it)).append('\n') }
        if (r.sektoren.isNotEmpty()) {
            sb.append('\n').append(S.wkBlattSektoren).append('\n')
            for (z in r.sektoren) sb.append("• ").append(trendRowName(z)).append(": ").append(chainRowValue(z)).append('\n')
        }
        sb.append(S.wkVerdict(r.urteil.name).replaceFirstChar { it.uppercase() }).append(". ").append(S.wkReaktionErklaerung).append('\n')
    }
    sb.append('\n').append(S.wkBlattGrenzen).append('\n').append(S.wkGrenzen).append('\n')
    sb.append('\n').append(S.wkBlattBelege).append('\n').append(S.wkBelege).append('\n')
    return sb.toString()
}

// Section in the outlook; shows nothing while there are no usable releases
@Composable
internal fun ImpactSection(state: AppState) {
    var aussagen by remember { mutableStateOf<List<Aussage>>(emptyList()) }
    var kurse by remember { mutableStateOf<Map<String, List<Candle>>>(emptyMap()) }
    LaunchedEffect(Unit) {
        val a = rethrowCancellation { state.impactStatements() }.getOrNull().orEmpty()
        currentCoroutineContext().ensureActive()
        // at most six cards, US first within the day (order of the engine)
        aussagen = a.take(6)
        if (aussagen.isEmpty()) return@LaunchedEffect
        kurse = rethrowCancellation { state.impactPrices(aussagen.map { it.region }.toSet()) }.getOrNull().orEmpty()
    }
    if (aussagen.isEmpty()) return
    val heute = remember { java.time.LocalDate.now(java.time.ZoneId.of("America/New_York")) }
    Column {
        MarketInfoHeader(S.wkTitel, null)
        for (a in aussagen) ImpactCard(a, kurse, heute)
    }
}

@Composable
private fun ImpactCard(a: Aussage, kurse: Map<String, List<Candle>>, heute: LocalDate) {
    val signal = LocalSignal.current
    var info by rememberSheetOpen("WirkungsKarten:info#1")
    val reaktion = remember(a, kurse) { if (kurse.isEmpty()) null else Wirkungskette.marketReaction(a, kurse) }
    val zp = remember(a, kurse) {
        if (a.region != Wirkungskette.Region.US || kurse.isEmpty()) null
        else {
            val h = LocalDate.now(java.time.ZoneOffset.UTC)
            Wirkungskette.ratePath(kurse, Wirkungskette.rateContracts(h.year, h.monthValue), a.tag)
        }
    }
    val tag = LocalDate.ofEpochDay(a.tag)
    val land = Wirkungskette.statementCountry(a)?.let { nkCountryName(it) }.orEmpty()
    val glieder = remember(a, I18n.lang) { chainLinks(a) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(role = Role.Button) { info = true }.padding(16.dp),
    ) {
        // The country as a colored label at the front, the date faint behind it (cards of different countries are stacked)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            if (land.isNotBlank()) {
                Row(
                    Modifier.clip(RoundedCornerShape(6.dp)).background(signal.link.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    val landEn = Wirkungskette.statementCountry(a).orEmpty()
                    if (flagCode(landEn) != null) {
                        CountryFlag(landEn)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        land, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = signal.link, maxLines = 1, softWrap = false,
                    )
                }
                Spacer(Modifier.width(10.dp))
            }
            Text(
                if (tag == heute) S.today else weekdayLabel(tag) + " " + Fmt.dayMonthNum(noonMillis(tag)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.padding(top = 4.dp))
        Text(headerText(a), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 2.dp))
        Text(
            if (glieder.isEmpty()) S.wkNoConsequence(a.fall.name) else glieder.joinToString(" → "),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp),
        )
        if (a.posten.size > 1) {
            Column(Modifier.padding(top = 8.dp)) {
                // Same kind several times (for instance three retail sales): the name of the release distinguishes the rows
                val doppelt = a.posten.take(4).groupingBy { it.art }.eachCount()
                for (p in a.posten.take(4)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(if ((doppelt[p.art] ?: 0) > 1) (if (inGerman()) app.tryfolio.engine.WirtschaftNamen.inGerman(p.name) else p.name) else S.wkKind(p.art.name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        // Two values: the current one in text color, the reference faint beside it
                        Text(valueFor(p.ist), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (p.bezug == Wirkungskette.Bezug.ERWARTUNG) S.qzExpected(valueFor(p.referenz)) else S.nkPrevious(valueFor(p.referenz)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        }
        // The heading follows the releases that deviate beyond the tolerance; the others are within range
        if (a.posten.size > 1) {
            val abweichend = a.posten.count { it.lage != Lage.ERWARTET }
            if (abweichend in 1 until a.posten.size) Text(
                app.tryfolio.i18n.Runde7eTexte.t(if (abweichend == 1) "wk.abweich1" else "wk.abweich", abweichend.toString(), a.posten.size.toString()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (reaktion != null && reaktion.zeilen.isNotEmpty()) {
            // [UI-22] Only today is called "heute" (today); otherwise the day is in the heading
            RowTitle(
                if (tag == heute) S.wkReaktion else app.tryfolio.i18n.Ui2911Texte.t("wk.reaktionAm", weekdayLabel(tag) + " " + Fmt.dayMonthNum(noonMillis(tag))),
                Modifier.padding(top = 12.dp),
            )
            for (z in reaktion.zeilen) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(trendRowName(z), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    Text(chainRowValue(z), style = MaterialTheme.typography.bodyMedium, color = signal.forChange(if (abs(z.aenderung) < 0.05) 0.0 else z.aenderung), maxLines = 1, softWrap = false)
                }
            }
            zp?.let { Text(ratePathText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }
            Text(S.wkVerdict(reaktion.urteil.name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
    }
    if (info) MarketInfoSheet(headerText(a), explanationSheetText(a, reaktion, zp)) { info = false }
}

// Short reference below a published economic event: first link of the chain, only on a deviation
@Composable
internal fun ImpactMeaning(t: NasdaqKalender.Wirtschaftstermin) {
    if (t.ist == null) return
    val a = remember(t) { Wirkungskette.singleSymbol(t) } ?: return
    val folge = a.kette?.zins ?: return
    Text(
        S.wkMeaning(S.wkRate(folge.name, S.wkCentralBank(a.region.name))),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
    )
}

// Line in the daily review: overall statement of the day's economic data, if there was one
@Composable
internal fun ImpactDayRow(state: AppState, tag: Long) {
    var text by remember(tag, I18n.lang) { mutableStateOf<String?>(null) }
    LaunchedEffect(tag, I18n.lang) {
        val l = rethrowCancellation { state.impactStatementsOfDay(LocalDate.ofEpochDay(tag)) }.getOrNull().orEmpty()
        currentCoroutineContext().ensureActive()
        val a = l.firstOrNull { it.fall != Fall.ERWARTET && it.fall != Fall.GEMISCHT && it.fall != Fall.ZINS_ERWARTET }
        text = a?.let {
            val folge = it.kette?.zins?.let { z -> S.wkRate(z.name, S.wkCentralBank(it.region.name)) }
            app.tryfolio.engine.Runde8aLogik.withoutDoubledStart(S.wkReview(headerText(it).substringBefore(": "), folge))
        }
    }
    text?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp)) }
}
