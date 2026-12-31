package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.TxType
import app.tryfolio.engine.Anlegerprofil
import app.tryfolio.engine.DepotCheck
import app.tryfolio.i18n.Runde7bTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols


// Portfolio check: the rules from DepotCheck with traffic light, metric and reasoning. Counted is the portfolio
// without bets; fees and order volume from the purchases and sales of the last twelve months.
// onSeite switches to another page of the portfolio check, onOpen opens a page of the app.
@Composable
internal fun PortfolioCheckTool(state: AppState, onOpen: (String) -> Unit = {}, onSeite: (PortfolioTool) -> Unit = {}) {
    val valuation = portfolioValuation(state)
    val account = portfolioAccount(state)
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val fremd = LocalFremdesDepot.current
    // Ongoing costs of the ETFs (5.94) from the look-through, queried once a day per fund
    val etfs = valuation.positions.filter { !it.position.isDerivative && it.value > 0 && Symbols.typeOf(it.position.symbol) == AssetType.ETF }
        .map { it.position.symbol }.distinct()
    val ter by produceState(emptyMap<String, Double>(), etfs) { value = etfCosts(state, etfs) }
    // Countries of the funds for the foreign currency, like the currencies on the diversification page
    val etfLaender by produceState<Map<String, Map<String, Double>>>(emptyMap(), etfs) {
        value = app.tryfolio.market.rethrowCancellation { state.etfCountries(valuation.positions) }.getOrNull()?.first ?: emptyMap()
    }
    // Country distribution (0.81) only once the funds' countries are there, otherwise a wrong traffic light would briefly show
    val laenderBereit = etfs.isEmpty() || etfLaender.isNotEmpty()
    val laenderSchluessel = valuation.positions.joinToString("|") { "${it.key}:${it.qty}" }
    val laender by produceState<app.tryfolio.engine.DepotStreuung.Bilanz?>(null, laenderBereit, laenderSchluessel, etfLaender) {
        value = if (!laenderBereit) null else DepotProfilLader.countryBreakdown(state, valuation.positions.filter { it.value > 0 && !it.position.isDerivative }, etfLaender)
    }
    val landName by produceState("", laender?.groesstes?.first) {
        val a2 = laender?.groesstes?.first
        val deutsch = app.tryfolio.i18n.I18n.locale.language == "de"
        value = if (a2 == null) "" else app.tryfolio.market.rethrowCancellation { state.globeMap() }.getOrNull()?.landByA2(a2)?.name(deutsch) ?: a2
    }
    // Sold options count with the amount of their liability among the leveraged products
    val werte = valuation.positions.filter { it.value > 0 || it.position.verkauft }.flatMap { vp ->
        val s = vp.position.symbol
        val typ = Symbols.typeOf(s)
        val w = DepotCheck.Wert(
            name = positionDisplayName(vp.position),
            wert = kotlin.math.abs(vp.value),
            art = when {
                vp.position.isDerivative -> DepotCheck.Art.DERIVAT
                typ == AssetType.ETF -> DepotCheck.Art.ETF
                typ == AssetType.CRYPTO -> DepotCheck.Art.KRYPTO
                typ == AssetType.STOCK -> DepotCheck.Art.AKTIE
                else -> DepotCheck.Art.SONST
            },
            waehrung = quotes[s]?.nativeCurrency?.takeIf { it.isNotBlank() } ?: Symbols.find(s)?.currency ?: "EUR",
            branche = Catalog.industryOf(s)?.let { S.industryName(it) } ?: Symbols.find(s)?.sector?.takeIf { it.isNotBlank() }?.let { S.sectorName(it) },
            ergebnisProzent = vp.profitPct,
            ter = if (vp.position.isDerivative) null else ter[s],
            terVorher = if (vp.position.isDerivative || ter[s] == null) null else state.previousTer(s),
            symbol = if (vp.position.isDerivative) "" else s,
            verkauft = vp.position.verkauft,
        )
        // For persons: options on a security as their own leveraged product
        val opt = fremd?.optionen?.get(vp.position.symbol) ?: 0.0
        if (opt <= 0 || opt >= w.wert) listOf(w)
        else listOf(w.copy(wert = w.wert - opt), w.copy(wert = opt, art = DepotCheck.Art.DERIVAT))
    }
    // Own rules and evaluation of the theses (since 5.91) also with an empty portfolio
    if (werte.isEmpty()) {
        ToolNote(S.ptNoPositions)
        if (fremd == null) { OwnRules(state); InvestorProfilePart(account.transactions, onOpen); SelfCheck() }
        return
    }
    val seit = System.currentTimeMillis() - 365L * 86_400_000L
    // Taken-over positions are not orders of the app and cost nothing
    val orders = account.transactions.filter { (it.type == TxType.BUY || it.type == TxType.SELL) && it.ts >= seit && !it.via.startsWith("IMPORT") }
    val befunde = DepotCheck.verify(
        // Reserve is only the balance that sold options do not tie up
        werte, account.cash - account.gebunden, orders.sumOf { it.fee }, orders.sumOf { it.qty * it.price }, orders.size, account.plans.size,
        heim = fremd?.heim ?: app.tryfolio.engine.Regionen.homeCurrency(), mitKonto = fremd == null, etf = { s -> etfLaender[s] }, laender = laender,
    )
    // Points with a traffic light count in the total, grey notes come after them: rows = rated + notes
    val zaehlung = DepotCheck.tallyOf(befunde)
    // [7b] The header line names all lights: green of rated, plus critical, caution and notes (every number from the rows)
    val kopf = S.dcSummary(zaehlung.gut, zaehlung.bewertet) + listOfNotNull(
        zaehlung.kritisch.takeIf { it > 0 }?.let { Runde7bTexte.t("d.dcKritisch", it.toString()) },
        zaehlung.achtung.takeIf { it > 0 }?.let { Runde7bTexte.t("d.dcAchtung", it.toString()) },
        when (zaehlung.hinweise) {
            0 -> null
            1 -> Runde7bTexte.t("d.dcHinweis1")
            else -> Runde7bTexte.t("d.dcHinweise", zaehlung.hinweise.toString())
        },
    ).let { if (it.isEmpty()) "" else Runde7bTexte.t("d.dcDazu", it.joinToString(", ")) }
    Text(
        kopf, style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 4.dp),
    )
    // Distribution of the traffic lights as one bar
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 6.dp).height(6.dp).clip(RoundedCornerShape(3.dp))) {
        listOf(
            DepotCheck.Stufe.GUT to signal.up, DepotCheck.Stufe.ACHTUNG to signal.warn,
            DepotCheck.Stufe.KRITISCH to signal.down, DepotCheck.Stufe.HINWEIS to MaterialTheme.colorScheme.surfaceContainerHighest,
        ).forEach { (stufe, f) ->
            val n = befunde.count { it.stufe == stufe }
            if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(f))
        }
    }
    befunde.forEach { b ->
        val farbe = trafficLightColor(b.stufe, signal, MaterialTheme.colorScheme.onSurfaceVariant)
        // The largest single position is listed with all shares on the diversification page
        val zurStreuung = b.regel == DepotCheck.Regel.GROESSTE
        val prozent = Fmt.pct(b.anteil * 100, if (b.regel == DepotCheck.Regel.KOSTEN || b.regel == DepotCheck.Regel.FONDSKOSTEN || b.regel == DepotCheck.Regel.TER_GESTIEGEN) 2 else 0)
        // Position, industry: short name and number on the right in the header line, as with the other metric rows
        val imKopf = b.regel == DepotCheck.Regel.GROESSTE || b.regel == DepotCheck.Regel.BRANCHE
        val land = b.regel == DepotCheck.Regel.LAND
        CheckRow(
            b.stufe, farbe, if (land) tA("land.titel") else S.dcTitle(b.regel.name), if (land) tA("land.info") else S.dcExplain(b.regel.name),
            kopfNamen = if (imKopf) shortenedNameCandidates(b.name) else emptyList(), kopfWert = if (imKopf) prozent else null,
            weiter = if (zurStreuung) ({ onSeite(PortfolioTool.DIVERSIFICATION) }) else null,
        ) {
            if (land) Text(tA("land.wert", prozent, landName.ifBlank { b.name }, Fmt.num(laender?.effektiv ?: 0.0, 1)), style = MaterialTheme.typography.bodyMedium, color = farbe)
            else if (!imKopf) Text(S.dcValue(b.regel.name, prozent, if (b.regel == DepotCheck.Regel.FONDSKOSTEN) Fmt.parseEuroAmount(b.anzahl.toDouble(), 0) else b.name, b.anzahl), style = MaterialTheme.typography.bodyMedium, color = farbe)
            limitText(b.regel)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (b.regel == DepotCheck.Regel.GROESSTE && b.anzahl > 1) Text(S.dcSingleStocks(b.anzahl), style = MaterialTheme.typography.bodySmall, color = farbe)
            if (b.regel == DepotCheck.Regel.FONDSKOSTEN && b.name.isNotBlank()) NameSupplement(S.dcTeuersten, shortenedNameCandidates(b.name))
            // Several affected positions: names in one sentence, wraps at word boundaries
            if (b.namenListe.isNotEmpty()) Text(b.namenListe.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    ToolNote(S.dcNote)
    if (fremd == null) { OwnRules(state); InvestorProfilePart(account.transactions, onOpen); SelfCheck() }
}

private fun tA(k: String, vararg w: String): String =
    app.tryfolio.i18n.AuswertungTexte.text(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, k, w.toList())

// Limit of the rule next to the measured value, from the same constants as the calculation (DepotCheck). Without a line: rules without a numeric limit.
private fun limitText(r: DepotCheck.Regel): String? {
    fun p(a: Double, stellen: Int = 0) = Fmt.pct(a * 100, stellen)
    return when (r) {
        DepotCheck.Regel.GROESSTE -> tA("g.GROESSTE", p(DepotCheck.POSITION_HINWEIS), p(DepotCheck.POSITION_DEUTLICH), p(DepotCheck.POSITION_KRITISCH))
        DepotCheck.Regel.ANZAHL -> tA("g.ANZAHL", DepotCheck.ANZAHL_HINWEIS.toString(), p(DepotCheck.ETF_GESTREUT))
        DepotCheck.Regel.BRANCHE -> tA("g.BRANCHE", p(DepotCheck.BRANCHE_ACHTUNG), p(DepotCheck.BRANCHE_KRITISCH))
        DepotCheck.Regel.WAEHRUNG -> tA("g.WAEHRUNG", p(DepotCheck.FREMD_ACHTUNG))
        DepotCheck.Regel.HEBEL -> tA("g.HEBEL", p(DepotCheck.HEBEL_ACHTUNG), p(DepotCheck.HEBEL_KRITISCH))
        DepotCheck.Regel.KRYPTO -> tA("g.KRYPTO", p(DepotCheck.KRYPTO_ACHTUNG), p(DepotCheck.KRYPTO_KRITISCH))
        DepotCheck.Regel.KOSTEN -> tA("g.KOSTEN", p(DepotCheck.KOSTEN_ACHTUNG, 1), p(DepotCheck.KOSTEN_KRITISCH, 1))
        DepotCheck.Regel.FONDSKOSTEN -> tA("g.FONDSKOSTEN", Fmt.pct(DepotCheck.TER_ACHTUNG, 1), Fmt.pct(DepotCheck.TER_KRITISCH, 1))
        DepotCheck.Regel.RESERVE -> tA("g.RESERVE", p(DepotCheck.RESERVE_MIN), p(DepotCheck.RESERVE_MAX))
        DepotCheck.Regel.LAND -> tA("g.LAND", Fmt.num(DepotCheck.LAENDER_ACHTUNG, 1), Fmt.num(DepotCheck.LAENDER_KRITISCH, 1))
        DepotCheck.Regel.VERLUSTE -> tA("g.VERLUSTE", Fmt.pct(DepotCheck.VERLUST_TIEF, 0))
        DepotCheck.Regel.TER_GESTIEGEN, DepotCheck.Regel.SPARPLAN -> null
    }
}

private fun trafficLightColor(s: DepotCheck.Stufe, signal: Signal, grau: Color): Color = when (s) {
    DepotCheck.Stufe.GUT -> signal.up
    DepotCheck.Stufe.ACHTUNG -> signal.warn
    DepotCheck.Stufe.KRITISCH -> signal.down
    DepotCheck.Stufe.HINWEIS -> grau
}

// Versions of a display name, longest first, without fund and legal form additions
private fun shortenedNameCandidates(name: String): List<String> = nameAbbreviations(name).sortedByDescending { it.length }

private fun trafficLightSymbol(s: DepotCheck.Stufe): String = when (s) {
    DepotCheck.Stufe.GUT -> AmpelZeichen.GUT
    DepotCheck.Stufe.ACHTUNG -> AmpelZeichen.ACHTUNG
    DepotCheck.Stufe.KRITISCH -> AmpelZeichen.KRITISCH
    DepotCheck.Stufe.HINWEIS -> AmpelZeichen.HINWEIS
}

// Row of the check: traffic light, title (with short name and number on the right if kopfWert is set), below it the finding. The
// explanation is behind the info icon and also opens on tapping the row; weiter leads to a page of the app.
@Composable
private fun CheckRow(
    stufe: DepotCheck.Stufe, farbe: Color, titel: String, erklaerung: String,
    kopfNamen: List<String>, kopfWert: String?, weiter: (() -> Unit)?,
    inhalt: @Composable () -> Unit,
) {
    var offen by rememberSheetOpen("DepotCheckTool:offen#1")
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable { offen = true }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        TrafficLightDot(trafficLightSymbol(stufe), farbe, Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (kopfWert != null) HeaderNamesValue(titel, kopfNamen, kopfWert, farbe)
            else Text(titel, style = MaterialTheme.typography.titleSmall)
            inhalt()
        }
        if (weiter != null) ChevronRight(Modifier.padding(start = 8.dp, top = 4.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = weiter).tradeDescription(titel))
    }
    if (offen) MarketInfoSheet(titel, erklaerung) { offen = false }
}

// Title left (may wrap), on the right in one line the longest name that fits next to the title, and the number
@Composable
private fun HeaderNamesValue(titel: String, namen: List<String>, wert: String, farbe: Color) {
    val titelStil = MaterialTheme.typography.titleSmall
    val stil = MaterialTheme.typography.bodyMedium
    val messer = rememberTextMeasurer()
    val abstand = with(LocalDensity.current) { 12.dp.roundToPx() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val breite = constraints.maxWidth
        // The title keeps at least its longest word next to the value. If the space is not enough (large system font),
        // name and number are right-aligned below the title, never a word split in the middle.
        val (rechts, darunter) = remember(titel, namen, wert, breite, stil, titelStil) {
            fun w(t: String, s: androidx.compose.ui.text.TextStyle) = messer.measure(t, s, softWrap = false).size.width
            val titelB = w(titel, titelStil)
            val wortB = titel.split(' ').maxOf { w(it, titelStil) }
            val wertB = w(wert, stil)
            fun rb(n: String) = w("$n  $wert", stil)
            val neben = breite - abstand - wortB
            val frei = breite - abstand - maxOf(wortB, minOf(titelB, (breite * 0.4f).toInt()))
            var darunter = false
            var name = namen.firstOrNull { rb(it) <= frei }
            if (name == null) {
                val kurz = namen.lastOrNull()
                if (kurz != null && rb(kurz) <= neben) name = kurz
                else if (wertB <= neben) name = ""
                else { darunter = true; name = namen.firstOrNull { rb(it) <= breite }.orEmpty() }
            }
            (if (name.isEmpty()) wert else "$name  $wert") to darunter
        }
        val text = buildAnnotatedString {
            append(rechts.substring(0, rechts.length - wert.length))
            withStyle(SpanStyle(color = farbe)) { append(wert) }
        }
        if (darunter) {
            Column(Modifier.fillMaxWidth()) {
                Text(titel, style = titelStil)
                Text(text, style = stil, color = MaterialTheme.colorScheme.onSurface, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
            }
        } else Row(verticalAlignment = Alignment.Top) {
            Text(titel, style = titelStil, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(text, style = stil, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        }
    }
}

// Line below the title: label left, on the right the short name on one line
@Composable
private fun NameSupplement(label: String, namen: List<String>) {
    val stil = MaterialTheme.typography.bodySmall
    val messer = rememberTextMeasurer()
    val abstand = with(LocalDensity.current) { 12.dp.roundToPx() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val breite = constraints.maxWidth
        val name = remember(label, namen, breite, stil) {
            val frei = breite - abstand - messer.measure(label, stil, maxLines = 1, softWrap = false).size.width
            namen.firstOrNull { messer.measure(it, stil, maxLines = 1, softWrap = false).size.width <= frei } ?: namen.lastOrNull().orEmpty()
        }
        Row {
            Text(label, style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            Text(name, style = stil, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        }
    }
}

// Investor profile from the own trades (5.94), with a traffic light like the rules above.
@Composable
private fun InvestorProfilePart(txs: List<app.tryfolio.data.Transaction>, onOpen: (String) -> Unit) {
    val signal = LocalSignal.current
    val befunde = androidx.compose.runtime.remember(txs, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { Anlegerprofil.evaluate(txs) }
    SectionHeader(S.apUeberschrift)
    if (befunde.none { it.merkmal == Anlegerprofil.Merkmal.TREFFER }) ToolNote(S.apZuWenig)
    befunde.forEach { b ->
        val farbe = trafficLightColor(b.stufe, signal, MaterialTheme.colorScheme.onSurfaceVariant)
        val (a, z) = when (b.merkmal) {
            Anlegerprofil.Merkmal.HALTEDAUER -> Fmt.num(b.wert, 0) to ""
            Anlegerprofil.Merkmal.TREFFER, Anlegerprofil.Merkmal.HEBEL -> Fmt.pct(b.wert * 100, 0) to ""
            Anlegerprofil.Merkmal.CHANCE_RISIKO -> Fmt.num(b.wert, 1) to Fmt.signedPct(b.wert2, 1)
            Anlegerprofil.Merkmal.DISPOSITION -> Fmt.num(b.wert, 0) to Fmt.num(b.wert2, 0)
            Anlegerprofil.Merkmal.HAEUFIGKEIT -> Fmt.num(b.wert, 1) to ""
            Anlegerprofil.Merkmal.NACHKAUF -> "" to ""
        }
        CheckRow(b.stufe, farbe, S.apTitel(b.merkmal.name), S.apExplanation(b.merkmal.name), emptyList(), null, null) {
            // Under one month of history the number of orders since the first trade is shown instead of a rate per month
            val kurz = b.merkmal == Anlegerprofil.Merkmal.HAEUFIGKEIT && b.wert2 < 1.0
            val haltKurz = b.merkmal == Anlegerprofil.Merkmal.HALTEDAUER && app.tryfolio.engine.Runde9bLogik.isUnderOneDay(b.wert)
            Text(
                when {
                    kurz -> app.tryfolio.i18n.Runde9bTexte.t("ap.haeufigKurz", b.zahl.toString())
                    haltKurz -> app.tryfolio.i18n.Runde9bTexte.t("ap.haltKurz", b.zahl.toString())
                    else -> S.apValue(b.merkmal.name, a, z, b.zahl)
                },
                style = MaterialTheme.typography.bodyMedium, color = farbe,
            )
        }
        // Profit factor and average of the same sales are in the portfolio history
        if (b.merkmal == Anlegerprofil.Merkmal.TREFFER) NavRow(S.ptClosedSales, S.dp("ap.zuVerkaeufenUnter")) { onOpen(SEITEN_PRAEFIX + DEPOTVERLAUF_VERKAEUFE) }
    }
    NoteInfo(S.apHinweis)
}

// Self-check (5.94): statements to tick off that no number of the app can verify. Remembered only for this page.
@Composable
private fun SelfCheck() {
    val fragen = S.scFragen
    val an = rememberSaveable(saver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<Int>, Int>(save = { it.toList() }, restore = { mutableStateListOf(*it.toTypedArray()) })) {
        mutableStateListOf<Int>()
    }
    SectionHeader(S.scTitel)
    Text(S.scProgress(an.size, fragen.size), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp))
    fragen.forEachIndexed { i, f ->
        val gesetzt = i in an
        Row(
            Modifier.fillMaxWidth().clickable { if (gesetzt) an.remove(i) else an.add(i) }.padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = gesetzt, onCheckedChange = { if (gesetzt) an.remove(i) else an.add(i) }, modifier = Modifier.tradeDescription(f))
            Text(f, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}
