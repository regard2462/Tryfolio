package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.DepotStreuung
import app.tryfolio.engine.Durchschau
import app.tryfolio.engine.EtfStreuung
import app.tryfolio.engine.Komponenten
import app.tryfolio.etfCountryLookThrough
import app.tryfolio.etfCountryPoints
import app.tryfolio.i18n.EtfTexte
import app.tryfolio.i18n.S
import app.tryfolio.countryNames
import app.tryfolio.market.Symbols
import app.tryfolio.market.rethrowCancellation

// ETF look-through on the page of an ETF: first the diversification (classification, bar of the largest positions with remainder),
// then positions, countries with country risk, currencies, sectors and asset classes; if the portfolio holds several securities,
// below that the companies of this ETF that have the largest share in the whole portfolio. Without data it is omitted.
// oeffnen: route to a security ("instrument/…") or country ("land/…").
@Composable
internal fun EtfLookThroughCard(state: AppState, symbol: String, merker: SeitenMerker, oeffnen: (String) -> Unit = {}) {
    // Everything in the page's memo: nothing is fetched again when scrolling back, and the card does not jump
    // The card shares holdings and positions with daily change with the heatmap below the chart (Vorbild078H.kt)
    val bestand = loadEtfHoldings(state, symbol, merker)
    val komponenten = loadEtfComponents(state, symbol, merker, bestand)
    var wirkung by remembered<List<Durchschau.Wirkung>>(merker, "etf/wirkung") { emptyList() }
    var wirkungGeholt by remembered(merker, "etf/wirkung-geholt") { false }
    LaunchedEffect(symbol) {
        if (wirkungGeholt) return@LaunchedEffect
        wirkung = state.portfolioLookThrough()
        wirkungGeholt = true
    }
    // Countries of the fund (index from the bundle, otherwise domicile of the positions) and their country risk
    var laender by remembered<EtfStreuung.Laender?>(merker, "etf/laender") { null }
    var namen by remembered<Map<String, Pair<String, String>>>(merker, "etf/namen") { emptyMap() }
    var punkte by remembered<Map<String, Double>>(merker, "etf/punkte") { emptyMap() }
    var landGeholt by remembered(merker, "etf/land-geholt") { false }
    LaunchedEffect(bestand) {
        val b = bestand ?: return@LaunchedEffect
        if (landGeholt) return@LaunchedEffect
        val l = rethrowCancellation { state.etfCountryLookThrough(symbol, b.positionen) }.getOrNull()
        if (l != null) {
            namen = state.countryNames()
            laender = l
            punkte = rethrowCancellation { state.etfCountryPoints(l.liste.map { it.a2 }) }.getOrDefault(emptyMap())
        }
        landGeholt = true
    }
    val b = bestand
    // Only the costs known (5.94): the card is omitted, the TER is used by the portfolio check
    if (b == null || (b.positionen.isEmpty() && b.branchen.isEmpty() && b.aktien + b.anleihen + b.bar <= 0)) {
        ReportModel(merker, "etf", null)
        return
    }
    val allePos = merker.zustand("etf/alle-pos") { false }
    val alleLaender = merker.zustand("etf/alle-laender") { false }
    val alleBranchen = merker.zustand("etf/alle-branchen") { false }
    val alleDepot = merker.zustand("etf/alle-depot") { false }
    var vergleichOffen by remembered(merker, "etf/vergleich") { false }
    val weg = rememberUpdatedState(oeffnen)
    val l0 = laender
    val modell = remember(b, wirkung, komponenten, l0, namen, punkte, allePos.value, alleLaender.value, alleBranchen.value, alleDepot.value) {
        etfLookThroughModel(state, b, wirkung, komponenten, l0, namen, punkte, allePos, alleLaender, alleBranchen, alleDepot, { vergleichOffen = true }) { weg.value(it) }
    }
    ReportModel(merker, "etf", modell)
    if (vergleichOffen) {
        val etfName = remember(symbol) { Symbols.find(symbol)?.name ?: symbol }
        EtfOverlapSheet(
            state = state,
            symbolA = symbol,
            nameA = etfName,
            bestandA = b,
            onDismiss = { vergleichOffen = false },
            onOpen = { ziel ->
                vergleichOffen = false
                weg.value(ziel)
            },
        )
    }
}

internal fun LazyListScope.etfLookThroughSection(merker: SeitenMerker) {
    listSection(merker, "etf")
}

// The card as individual items of the LazyColumn: one line per metric, position, country, currency, sector and portfolio company.
private fun etfLookThroughModel(
    state: AppState, b: Durchschau.Bestand, wirkung: List<Durchschau.Wirkung>, komponenten: List<Komponenten.Komponente>,
    laender: EtfStreuung.Laender?, namen: Map<String, Pair<String, String>>, punkte: Map<String, Double>,
    allePos: MutableState<Boolean>, alleLaender: MutableState<Boolean>, alleBranchen: MutableState<Boolean>, alleDepot: MutableState<Boolean>,
    onVergleich: () -> Unit,
    oeffnen: (String) -> Unit,
): ListenModell {
    fun pct(v: Double) = if (v > 0.0005) Fmt.pct(v * 100, 1) else ""
    val rows = ArrayList<ZeilenDaten>()
    val positionen = b.positionen.sortedByDescending { it.anteil }
    val k = EtfStreuung.metricsFor(positionen)
    val risiko = laender?.let { EtfStreuung.riskOf(it, punkte::get) }
    val riskant = risiko?.laender.orEmpty().map { it.a2 }.toSet()
    fun countryOf(a2: String) = shortCountryName(countryNameOf(namen, a2))

    // Key message: classification of the diversification, on the right the largest country of the index
    if (k != null) {
        val erstes = laender?.takeIf { it.ausIndex }?.liste?.firstOrNull()
        rows.add(ZeilenDaten("kern") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                Text(
                    EtfTexte.t("stufe." + k.stufe.name), style = MaterialTheme.typography.titleMedium,
                    color = if (k.stufe == EtfStreuung.Stufe.STARK) LocalSignal.current.warn else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f).alignByBaseline(),
                )
                if (erstes != null) {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        countryOf(erstes.a2) + " " + Fmt.pct(erstes.anteil * 100, 1), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline(),
                    )
                }
            }
        })
        val teile = EtfStreuung.concentrationBar(k, positionen)
        if (teile.size > 1) rows.add(ZeilenDaten("leiste") { StackedShareBar(teile, mitRest = k.rest > 0) })
        rows.add(ZeilenDaten("top") {
            LbRow(if (k.genannt == 1) EtfTexte.t("top.eine") else EtfTexte.t("top", k.genannt.toString()), Fmt.pct(k.top * 100, 1))
        })
        // Remainder as 100 minus the rounded sum of the named ones, so that rounded numbers add up to 100 (3504: 1.2 plus 98.9)
        if (k.rest > 0.0005) rows.add(ZeilenDaten("rest") { LbRow(EtfTexte.t("rest"), Fmt.pct(EtfStreuung.remainderPercent(k), 1)) })
        k.anzahl?.let { n -> rows.add(ZeilenDaten("anzahl") { LbRow(EtfTexte.t("anzahl"), Fmt.num(n.toDouble(), 0)) }) }
        k.wirksam?.let { w -> rows.add(ZeilenDaten("wirksam") { LbRow(EtfTexte.t("wirksam"), Fmt.num(w, 1)) }) }
    }

    // Asset classes: bar only for mixed funds, the line names the shares
    val klassen = S.etfAssetClasses(pct(b.aktien), pct(b.anleihen), pct(b.bar))
    if (klassen.isNotBlank()) {
        val k3 = listOf(b.aktien, b.anleihen, b.bar).filter { it > 0.0005 }
        val gemischt = k3.size > 1 && k3.sortedDescending()[1] >= 0.05 && k3.sum() <= EtfStreuung.SUMME_HOECHSTENS
        rows.add(ZeilenDaten("klassen") {
            Column {
                if (gemischt) StackedShareBar(k3 + listOfNotNull((1.0 - k3.sum()).takeIf { it > 0.0005 }), mitRest = 1.0 - k3.sum() > 0.0005)
                Text(
                    klassen, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        })
    }

    // Largest positions: one line per position with logo, name and daily change, sorted by weight. Weight
    // and contribution are shown by the heatmap below the chart.
    if (positionen.isNotEmpty()) {
        // The number on the right is today's change, not the weight in the fund: the header line says so (3506)
        rows.add(ZeilenDaten("top-kopf") {
            val (gewichtBreite, aenderungBreite) = numberColumnWidths()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                IntermediateHeading(S.etfTop, Modifier.weight(1f))
                Text(
                    app.tryfolio.i18n.Runde15Texte.t("etf.gewicht"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(gewichtBreite).padding(bottom = 4.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    app.tryfolio.i18n.Runde15Texte.t("etf.aenderung"), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.width(aenderungBreite).padding(end = 0.dp, bottom = 4.dp),
                )
                Spacer(Modifier.width(20.dp))
            }
        })
        val zeilen = Komponenten.makeUnique(komponenten.ifEmpty { positionen.map { Komponenten.Komponente(it.symbol, it.name, it.anteil, null) } })
        val zuerst = EtfStreuung.initialCount(zeilen.size)
        (if (allePos.value) zeilen else zeilen.take(zuerst)).forEachIndexed { i, p ->
            val bekannt = p.symbol.isNotBlank() && Symbols.find(p.symbol) != null
            rows.add(ZeilenDaten("pos-$i") {
                ComponentRow(state, p, trenner = i > 0, onClick = if (bekannt) ({ oeffnen("instrument/${p.symbol}") }) else null, mitGewicht = true)
            })
        }
        if (zeilen.size > zuerst) rows.add(ZeilenDaten("pos-mehr") { ShowMoreRow(allePos, zeilen.size) })
        rows.add(ZeilenDaten("overlap-einstieg") { NavRow(app.tryfolio.i18n.EtfVola084Texte.t("ov.einstieg"), onClick = onVergleich) })
    }

    // Countries: bars in proportion to the largest country; countries with high country risk in the warning color
    if (laender != null && laender.liste.isNotEmpty()) {
        rows.add(ZeilenDaten("land-kopf") { IntermediateHeading(EtfTexte.t("laender")) })
        if (risiko != null && risiko.anteil > 0.0005) {
            // Each country once: a country that appears in the list below (there in the warning color) is not named again here
            val sichtbar = (if (alleLaender.value) laender.liste else laender.liste.take(EtfStreuung.initialCount(laender.liste.size))).map { it.a2 }.toSet()
            val nurHier = risiko.laender.filter { it.a2 !in sichtbar }
            val genannt = nurHier.take(RISIKO_NAMEN).joinToString(", ") { countryOf(it.a2) }
            val mehr = nurHier.size - RISIKO_NAMEN
            val hint = if (nurHier.isEmpty()) null else if (mehr > 0) genannt + ", " + EtfTexte.t("weitere", mehr.toString()) else genannt
            rows.add(ZeilenDaten("land-risiko") {
                KeyValueRow(
                    EtfTexte.t("risiko"), Fmt.pct(risiko.anteil * 100, 1),
                    valueColor = if (risiko.anteil > 0.0005) LocalSignal.current.warn else null, hint = hint,
                )
            })
        }
        val groesst = laender.liste.first().anteil
        val zuerst = EtfStreuung.initialCount(laender.liste.size)
        (if (alleLaender.value) laender.liste else laender.liste.take(zuerst)).forEachIndexed { i, l ->
            rows.add(ZeilenDaten("land-${l.a2}") {
                ShareRow(
                    countryOf(l.a2), Fmt.pct(l.anteil * 100, 1), l.anteil / groesst,
                    if (l.a2 in riskant) LocalSignal.current.warn else AnteilsFarben.sequenceOf(i),
                    onClick = if (l.a2 in namen) ({ oeffnen("land/${l.a2}") }) else null,
                )
            })
        }
        if (laender.liste.size > zuerst) rows.add(ZeilenDaten("land-mehr") { ShowMoreRow(alleLaender, laender.liste.size) })
        // What the countries above do not cover (with positions shown, the remaining securities): a line "Uebrige" (Others), so the sum is 100
        val uebrig = 1.0 - laender.liste.sumOf { it.anteil }
        if (uebrig >= 0.005 && (alleLaender.value || laender.liste.size <= zuerst)) {
            rows.add(ZeilenDaten("land-uebrige") {
                ShareRow(EtfTexte.t("uebrige"), Fmt.pct(uebrig * 100, 1), (uebrig / groesst).coerceIn(0.0, 1.0), MaterialTheme.colorScheme.outline)
            })
        }

        // Currencies only from the distribution of the index (the positions shown alone say too little about this)
        val waehrungen = if (laender.ausIndex) EtfStreuung.currencyShares(laender, DepotStreuung::currencyOfCountry).filter { it.second >= 0.01 }.take(WAEHRUNGEN_HOECHSTENS) else emptyList()
        if (waehrungen.isNotEmpty()) {
            rows.add(ZeilenDaten("waehrung-kopf") { IntermediateHeading(EtfTexte.t("waehrungen")) })
            val max = waehrungen.first().second
            waehrungen.forEachIndexed { i, (code, a) ->
                rows.add(ZeilenDaten("waehrung-$code") { ShareRow(code, Fmt.pct(a * 100, 1), a / max, AnteilsFarben.sequenceOf(i)) })
            }
        }
    }

    if (b.branchen.isNotEmpty()) {
        rows.add(ZeilenDaten("branchen-kopf") { IntermediateHeading(S.etfBranchen) })
        val max = b.branchen.maxOf { it.second }
        val zuerst = EtfStreuung.initialCount(b.branchen.size)
        (if (alleBranchen.value) b.branchen else b.branchen.take(zuerst)).forEachIndexed { i, (name, a) ->
            rows.add(ZeilenDaten("branche-$i") { ShareRow(S.sectorName(name), Fmt.pct(a * 100, 1), a / max, AnteilsFarben.sequenceOf(i)) })
        }
        if (b.branchen.size > zuerst) rows.add(ZeilenDaten("branche-mehr") { ShowMoreRow(alleBranchen, b.branchen.size) })
    }
    // Only the companies of this ETF that together have the largest share in the portfolio: one line per company, name on the left,
    // on the right the share of the portfolio; the path across several ETFs is shown small before it
    val eigene = run {
        val hier = b.positionen.map { Durchschau.isSameAs(it.symbol) }.toSet()
        wirkung.filter { it.symbol in hier && it.gesamt >= 0.005 }
    }
    if (eigene.isNotEmpty()) {
        rows.add(ZeilenDaten("depot-kopf") { HeaderWithInfo(S.etfDepotTitel, S.etfDepotHinweis, gross = false) })
        (if (alleDepot.value) eigene else eigene.take(DEPOT_ZUERST)).forEachIndexed { i, w ->
            rows.add(ZeilenDaten("depot-$i") { WithDivider(i > 0) { DepotZeile(w.name, Fmt.pct(w.gesamt * 100, 1), if (w.etfs.size > 1) EtfTexte.t("ueber", w.etfs.size.toString()) else null) } })
        }
        if (eigene.size > DEPOT_ZUERST) rows.add(ZeilenDaten("depot-mehr") { ShowMoreRow(alleDepot, eigene.size) })
    }
    // Explanation behind the info icon on the title: source, thresholds of the classification, origin of the countries
    val hinweis = buildList {
        add(S.etfHinweis)
        if (k != null) add(EtfTexte.t("hinweis.stufe", Fmt.pct(EtfStreuung.KONZENTRIERT_AB * 100, 0), Fmt.pct(EtfStreuung.STARK_AB * 100, 0)))
        if (k?.wirksam != null) add(EtfTexte.t("hinweis.wirksam"))
        if (laender != null) add(EtfTexte.t(if (laender.ausIndex) "hinweis.index" else "hinweis.gezeigt"))
        if (risiko != null) add(EtfTexte.t("hinweis.risiko", Fmt.num(EtfStreuung.RISIKO_UNTER, 0)))
    }.joinToString("\n\n")
    return ListenModell(titel = "", gross = true, kern = null, zeilen = rows, immerOffen = true, kappe = Int.MAX_VALUE, kopf = { HeaderWithInfo(S.etfTitel, hinweis, gross = true) })
}

// The line names this many countries with high country risk, the rest follows as a number
private const val RISIKO_NAMEN = 5
private const val WAEHRUNGEN_HOECHSTENS = 5
private const val DEPOT_ZUERST = 5

// Shade of a position in bar and list: the largest full, each further one slightly lighter
private fun bucketColor(farbe: Color, i: Int, n: Int): Color =
    farbe.copy(alpha = if (n <= 1) 1f else 1f - 0.6f * i / (n - 1))

// Stacked bar across the full width: one segment per share, largest first; mitRest: the last segment is
// the remainder and uses the track's shade.
@Composable
private fun StackedShareBar(teile: List<Double>, mitRest: Boolean) {
    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
    val farbe = Kategorie.blau
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).height(14.dp).clip(RoundedCornerShape(4.dp))) {
        val luecke = 1.5.dp.toPx()
        val n = if (mitRest) teile.size - 1 else teile.size
        var x = 0f
        teile.forEachIndexed { i, t ->
            val w = (size.width * t).toFloat()
            val rest = mitRest && i == teile.lastIndex
            val breite = if (i == teile.lastIndex) size.width - x else (w - luecke).coerceAtLeast(1f)
            if (breite > 0f) drawRect(if (rest) spur else bucketColor(farbe, i, n), Offset(x, 0f), Size(breite, size.height))
            x += w
        }
    }
}

// One line of a share list: label on the left (wraps, always shown in full), next to it a narrow bar in
// proportion to the largest value of the list, on the right the value on one line. name: company name that shows the longest fitting
// version.
@Composable
private fun ShareRow(label: String, wert: String, anteil: Double, farbe: Color, name: Boolean = false, onClick: (() -> Unit)? = null) {
    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (name) NameText(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        else Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Canvas(Modifier.width(72.dp).height(6.dp)) {
            val r = CornerRadius(size.height / 2, size.height / 2)
            drawRoundRect(spur, cornerRadius = r)
            val w = (size.width * anteil.coerceIn(0.0, 1.0)).toFloat()
            if (w > 0f) drawRoundRect(farbe, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
        }
        Text(
            wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 64.dp),
        )
    }
}

// Expanding a long list, as with the components of an index
@Composable
private fun ShowMoreRow(alle: MutableState<Boolean>, n: Int) {
    Text(
        if (alle.value) S.less else S.bbAll(n), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
        modifier = Modifier.textClick(20.dp) { alle.value = !alle.value }.padding(horizontal = 20.dp, vertical = 12.dp),
    )
}

// Title of a section with info icon on the right; the notes on the section are only in the sheet behind it.
@Composable
private fun HeaderWithInfo(titel: String, info: String, gross: Boolean) {
    var offen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { offen = true }, verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f)) { if (gross) SectionHeader(titel) else IntermediateHeading(titel) }
    }
    if (offen) MarketInfoSheet(titel, info) { offen = false }
}

// A company in the portfolio: name on the left (wraps), on the right share of the portfolio; the path across several ETFs small before it.
@Composable
private fun DepotZeile(name: String, wert: String, zusatz: String?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        NameText(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        if (zusatz != null) {
            Text(zusatz, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
        }
        Text(wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
    }
}
