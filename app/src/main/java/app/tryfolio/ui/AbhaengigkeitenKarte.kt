package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.engine.Abhaengigkeiten
import app.tryfolio.engine.Abhaengigkeiten.Abschnitt
import app.tryfolio.engine.Abhaengigkeiten.Zeile
import app.tryfolio.engine.Abhaengigkeiten.Zeilentyp
import app.tryfolio.engine.Einflussverzeichnis
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import app.tryfolio.engine.Empfindlichkeit
import app.tryfolio.engine.Kernaussagen
import app.tryfolio.engine.Rohstoffmengen
import app.tryfolio.engine.Rohstoffprofil
import app.tryfolio.engine.LandRisikoBausteine
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.dependencyInput
import app.tryfolio.etfLookThroughPositions
import app.tryfolio.companyReport
import app.tryfolio.parentCompany
import app.tryfolio.market.Firmenberichte
import app.tryfolio.market.SecBericht
import app.tryfolio.market.Symbols
import app.tryfolio.countryNames
import app.tryfolio.stockOrigin
import app.tryfolio.stockPictureOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

// [Big picture 0.73, 0.76] Card "Abhaengigkeiten und Risiken" on the security page. Closed on opening. Expanded,
// a summary for exactly this company (key statements) is on top, below it the subsections: first what the
// company itself reports or what is measured on the price (what it lives on, country and headquarters, price sensitivity), then the
// inferences from the industry (commodities, influences, politics). Details expand on the page; a way to other
// pages remains as a quiet line at the end. The type of each statement (reported, measured, derived) is shown by a small
// mark, explained once in the legend. Stocks show all sections, ETFs the influences of their largest
// positions, commodities on the futures market producer countries and influences.

private const val SICHTBAR = 4

// This long the expanded card waits for country, figures and annual report before showing what is there
private const val FRIST_MS = 3_000L

// Order of the subsections of a stock: its own data before the inferences from the industry
private val ABSCHNITTE_AKTIE = listOf(
    Abschnitt.HERKUNFT, Abschnitt.EMPFINDLICHKEIT, Abschnitt.ROHSTOFFE, Abschnitt.EINFLUESSE, Abschnitt.POLITIK, Abschnitt.LUECKEN,
)

// From the security picture, what is fixed without fetches (index and catalogue): rows for the summary under the heading
private fun summaryOf(z: List<Zeile>, mitLand: Boolean, mitEmpf: Boolean, mitZahlen: Boolean): String = S.abhSummary(
    mitLand, z.count { it.typ == Zeilentyp.ROHSTOFF },
    z.count { it.typ == Zeilentyp.GROESSE && it.abschnitt == Abschnitt.EINFLUESSE },
    z.any { it.abschnitt == Abschnitt.POLITIK }, mitEmpf, mitZahlen,
)

// Loaded data of the card, held above the list entry (see DependenciesCard)
internal class AbhaengigkeitenZustand {
    var wert by mutableStateOf<Wertbild?>(null)
    var herkunft by mutableStateOf<app.tryfolio.engine.Taetigkeit.Herkunft?>(null)
    var eingabe by mutableStateOf<Abhaengigkeiten.Eingabe?>(null)
    var etf by mutableStateOf<Pair<List<Pair<Wertbild, Double>>, Double>?>(null)
    var namen by mutableStateOf<Map<String, Pair<String, String>>>(emptyMap())
    var bericht by mutableStateOf<Firmenberichte.Ergebnis?>(null)
    var mutter by mutableStateOf<Abhaengigkeiten.Konzernmutter?>(null)
}

// Loader of the card: gets the data, computes the rows once (result in the state and in the page's memo) and hands them as a
// model to the page's LazyColumn (dependenciesSection): header, expanded one entry per row. Draws nothing itself.
@Composable
internal fun DependenciesCard(
    state: AppState, symbol: String, art: AssetType, profile: MarketApi.Profile?, usWert: Boolean,
    merker: SeitenMerker,
    zustand: AbhaengigkeitenZustand = remember(symbol) { AbhaengigkeitenZustand() },
    // If the security is in the portfolio: link to the portfolio tool „Was waere, wenn“
    onWasWaere: (() -> Unit)? = null,
    // App routes: overall picture and country risk lead expanded to the country sheet
    oeffnen: ((String) -> Unit)? = null,
) {
    if (art != AssetType.STOCK && art != AssetType.ETF && art != AssetType.COMMODITY) return
    val index = remember { Einflussverzeichnis.geladen }
    val heute = remember { LocalDate.now().toEpochDay() }
    val offenZustand = merker.zustand("abh/offen") { false }
    val offen = offenZustand.value
    // Loaded data lives in the page's state, not in the list entry: if the entry is discarded on scrolling away,
    // it comes back with the same data and the same height, and the page does not jump.
    var wert by zustand::wert
    var herkunft by zustand::herkunft
    var eingabe by zustand::eingabe
    var etf by zustand::etf
    var namen by zustand::namen
    var bericht by zustand::bericht
    var mutter by zustand::mutter

    // [0.76] The assignment of commodities works with the description that the page shows under "Informationen": Yahoo and
    // Wikipedia (English and German)
    val infos by state.companies.collectAsState()
    val zusatz = infos[symbol]?.let { state.descriptionsFor(symbol) }.orEmpty()

    // Stage 1: headquarters and industry; light, so that the heading shows a summary right away
    LaunchedEffect(symbol, profile, zusatz) {
        namen = state.countryNames()
        when (art) {
            AssetType.STOCK -> {
                val h = state.stockOrigin(symbol, profile)
                herkunft = h
                val neu = stockPictureOf(symbol, h, profile, zusatz)
                wert = neu
                // If only the description has changed, the card continues computing with the new security picture
                eingabe = eingabe?.copy(wert = neu)
            }
            AssetType.ETF -> { etf = withContext(Dispatchers.Default) { state.etfLookThroughPositions(symbol) } }
            else -> wert = Wertbild(symbol, null, null)
        }
    }
    // Stage 2: only on expanding, the fetches for country, figures and price sensitivity
    LaunchedEffect(wert, offen) {
        val w = wert ?: return@LaunchedEffect
        if (offen && eingabe == null) eingabe = state.dependencyInput(w, herkunft, usWert)
    }

    // The company's statements on the breakdown of revenue (annual report, parent company at GLEIF): only on expanding, state from the
    // device. Further sources for segments deliver their result via state.firmenbericht in the same form.
    LaunchedEffect(symbol, offen) {
        if (!offen || art != AssetType.STOCK) return@LaunchedEffect
        val name = Symbols.find(symbol)?.name ?: profile?.longName?.ifBlank { null } ?: symbol
        if (bericht == null || bericht?.status == SecBericht.Status.FEHLER) bericht = state.companyReport(symbol, name)
        if (mutter == null) mutter = state.parentCompany(symbol)?.let { m ->
            Abhaengigkeiten.Konzernmutter(m.name, m.land, LocalDate.now().toEpochDay())
        }
    }

    // When expanded, the rows only appear once country, figures and (for stocks) the annual report know their state: otherwise
    // early loaded sections would appear at the top and slide down as soon as key statements and commodities load before them.
    // After FRIST_MS, what is there is shown, so that a slow fetch does not block the card.
    var frist by remember(symbol, offen) { mutableStateOf(false) }
    LaunchedEffect(symbol, offen) {
        if (offen) { delay(FRIST_MS); frist = true }
    }

    // [0.76] SEC statements on commodities (Form SD, commodity section), as soon as the report is loaded
    val secRohstoffe = bericht?.takeIf { it.sd.isNotBlank() || it.roh.isNotEmpty() }?.let { Rohstoffprofil.SecAngaben(it.sd, it.roh) }
    val zeilen: List<Zeile> = merker.computed("abh/zeilen", listOf(art, wert, eingabe, etf, herkunft, mutter, secRohstoffe)) {
        when (art) {
            AssetType.STOCK -> wert?.let {
                Abhaengigkeiten.cardOf(index, (eingabe ?: Abhaengigkeiten.Eingabe(it, taetigkeit = herkunft?.taetig, usWert = usWert, empfindlichkeitZuKurz = false)).copy(konzernmutter = mutter, sec = secRohstoffe), heute)
            }
            AssetType.ETF -> etf?.let { (p, erfasst) -> Abhaengigkeiten.etfDependencyCard(index, p, erfasst, heute) }
            else -> wert?.let { Abhaengigkeiten.commodityDependencyCard(index, eingabe ?: Abhaengigkeiten.Eingabe(it), heute) }
        }.orEmpty()
    }
    // Without data (ETF without holdings) the card stays away
    if (zeilen.none { it.typ == Zeilentyp.GROESSE || it.typ == Zeilentyp.ROHSTOFF || it.abschnitt == Abschnitt.HERKUNFT || it.abschnitt == Abschnitt.EMPFINDLICHKEIT } && art != AssetType.STOCK) {
        ReportModel(merker, "abh", null)
        return
    }
    if (art == AssetType.STOCK && wert == null) {
        ReportModel(merker, "abh", null)
        return
    }

    val aktie = art == AssetType.STOCK
    // The header states numbers only once country, figures and annual report are loaded: the same amount of data as the content. Before that only
    // the topics are there, so that after expanding the header does not show a different number than before.
    val bereit = frist || when (art) {
        AssetType.STOCK -> eingabe != null && bericht != null
        AssetType.ETF -> true
        else -> eingabe != null
    }
    val unter = if (aktie) summaryOf(zeilen, wert?.land != null, true, bereit) else summaryOf(zeilen, false, false, bereit)
    val kopf: @Composable () -> Unit = { ExpandHeader(S.abhTitel, unter, offen) { offenZustand.value = !offenZustand.value } }
    if (!offen) {
        ReportModel(merker, "abh", ListenModell(titel = "", gross = true, kern = null, zeilen = emptyList(), kopf = kopf, immerOffen = true))
        return
    }

    if (!bereit) {
        val warte = listOf(ZeilenDaten("laedt") {
            Text(S.toolLoading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        })
        ReportModel(merker, "abh", ListenModell(titel = "", gross = true, kern = null, zeilen = warte, kopf = kopf, immerOffen = true))
        return
    }

    val gliederung = bericht?.takeIf { it.status == SecBericht.Status.OK }?.bericht
    val saetze = if (aktie) merker.computed("abh/saetze", listOf(zeilen, gliederung, namen)) { Kernaussagen.deriveFrom(index, zeilen, gliederung).map { keyStatementText(it, index, namen) } } else emptyList()
    val bericht0 = bericht
    val namen0 = namen
    val reihenfolge = if (aktie) ABSCHNITTE_AKTIE else Abschnitt.entries
    val rows = ArrayList<ZeilenDaten>()
    if (aktie) {
        rows.add(ZeilenDaten("kern") { KeyStatementsBlock(saetze) })
        rows.add(ZeilenDaten("legende") { LegendeZeile() })
        rows.add(ZeilenDaten("wovon") { RevenueSources(bericht0, namen0) })
        // [0.88] Quarterly figures per segment and operating metrics from the 10-Q, only with a read annual report (CIK known)
        if (bericht0?.status == SecBericht.Status.OK) rows.add(ZeilenDaten("quartal") { QuarterlySection(state, symbol) })
        // If the SEC is resting and the annual report is therefore missing, the note is at this spot
        else if (bericht0 == null || bericht0.status == SecBericht.Status.FEHLER) secNoticeText(symbol)?.let { h -> rows.add(ZeilenDaten("quartal") { activeSecNotice(symbol)?.let { SecNoticeRow(it) } }) }
    } else rows.add(ZeilenDaten("legende") { LegendeZeile() })
    // [0.77] Explanation assistant: the statements of the card and the names of the displayed rows
    val titelName = Symbols.find(symbol)?.name ?: profile?.longName?.ifBlank { null } ?: symbol
    rows.add(ZeilenDaten("erklaeren") {
        ExplainButton(state, {
            app.tryfolio.engine.Erklaerer.dependencyContext(
                titelName, symbol, saetze,
                reihenfolge.mapNotNull { a ->
                    val z = zeilen.filter { it.abschnitt == a }
                    if (z.isEmpty() || a == Abschnitt.LUECKEN) null else dependencySectionTitle(a, aktie, z) to z.mapNotNull { zl -> shortRowsText(zl, index, namen0) }
                },
            )
        }, symbol = symbol)
    })
    val empfWeitere = zeilen.any { it.typ == Zeilentyp.EMPF_FAKTOR }
    for (a in reihenfolge) {
        val z = zeilen.filter { it.abschnitt == a }
        if (z.isEmpty()) continue
        if (a == Abschnitt.LUECKEN) {
            z.forEachIndexed { i, l -> rows.add(ZeilenDaten("luecke-$i") { Luecke(l) }) }
            continue
        }
        val titel = dependencySectionTitle(a, aktie, z)
        val zusatzText = dependencySectionSuffix(a, z)
        // [0.84] Price sensitivity: a tap on the header explains R²
        val kopfZeile = if (a == Abschnitt.EMPFINDLICHKEIT) z.firstOrNull { it.zahl2 != null } else null
        rows.add(ZeilenDaten("kopf-${a.name}") { DependencySectionHeader(titel, zusatzText, kopfZeile?.let { k -> { EmpfErklaerung.headerText(k) } }) })
        val alleZustand = merker.zustand("abh/alle/${a.name}") { false }
        val sichtbar = if (alleZustand.value) z else z.take(SICHTBAR)
        sichtbar.forEachIndexed { i, zl -> rows.add(ZeilenDaten("z-${a.name}-$i") { DependencyRowView(zl, index, namen0, offenStart = art == AssetType.COMMODITY, oeffnen = oeffnen, empfWeitere = empfWeitere) }) }
        if (z.size > SICHTBAR) rows.add(ZeilenDaten("mehr-${a.name}") { ListArrow(alleZustand.value, label = if (alleZustand.value) S.less else S.bbAll(z.size)) { alleZustand.value = !alleZustand.value } })
    }
    if (zeilen.any { it.typ == Zeilentyp.ROHSTOFF }) {
        val usgsJahr = if (index.rohstoffQuelle.contains("2026")) "2026" else "2025"
        ReportSources(QuelleLink("U.S. Geological Survey, Mineral Commodity Summaries $usgsJahr", "https://pubs.usgs.gov/periodicals/mcs$usgsJahr/mcs$usgsJahr.pdf"))
        // Production volumes per country and capacity of the mines (public domain, CC0)
        val mengenQuellen = Rohstoffmengen.quantitySources(zeilen.filter { it.typ == Zeilentyp.ROHSTOFF }.mapNotNull { index.rohstoffe[it.schluessel] })
        if (Rohstoffmengen.QUELLE_MYB in mengenQuellen || zeilen.any { it.anlage != null }) {
            ReportSources(QuelleLink("U.S. Geological Survey, Minerals Yearbook 2024, Volume III (CC0)", "https://doi.org/10.5066/P1KEQASH"))
        }
        // Annual averages of prices from the World Bank's Pink Sheet (CC BY 4.0)
        if (zeilen.filter { it.typ == Zeilentyp.ROHSTOFF }.any { index.rohstoffe[it.schluessel]?.mengen?.preisQuelle == "wb" }) {
            ReportSources(QuelleLink("World Bank, Commodity Price Data (The Pink Sheet)", "https://www.worldbank.org/en/research/commodity-markets"))
        }
        // Commodities with their own source of production shares (uranium)
        zeilen.filter { it.typ == Zeilentyp.ROHSTOFF }.mapNotNull { index.rohstoffe[it.schluessel] }.filter { it.quelle != null && it.quelleUrl != null }
            .distinctBy { it.quelle }.forEach { ReportSources(QuelleLink(it.quelle.orEmpty(), it.quelleUrl.orEmpty())) }
    }
    if (onWasWaere != null) rows.add(ZeilenDaten("was-waere") { NavRow(S.ptTitle("SCENARIO"), S.abhWasWaereDepot, onClick = onWasWaere) })
    ReportModel(merker, "abh", ListenModell(titel = "", gross = true, kern = null, zeilen = rows, kopf = kopf, immerOffen = true, kappe = Int.MAX_VALUE))
}

// The card as entries of the LazyColumn: header, expanded key statements, legend and one entry per row.
internal fun LazyListScope.dependenciesSection(merker: SeitenMerker) {
    UnterkategorieScope(this).listSection(merker, "abh")
}

// Title of a subsection; a stock's inferences from the industry carry it in the title
// [0.76] Commodities are called "des Unternehmens" as soon as a row comes from statements about the company, otherwise "der Branche"
private fun dependencySectionTitle(a: Abschnitt, aktie: Boolean, z: List<Zeile>): String = S.abhSection(
    when {
        aktie && a == Abschnitt.EINFLUESSE -> "EINFLUESSE_BRANCHE"
        a == Abschnitt.ROHSTOFFE && z.any { it.rohstoff?.firmenbezogen == true } -> "ROHSTOFFE_FIRMA"
        else -> a.name
    },
)

// Small line under the title: state, for price sensitivity first R² and period (once for all rows)
private fun dependencySectionSuffix(a: Abschnitt, z: List<Zeile>): String? {
    val stand = z.mapNotNull { it.stand }.filter { it > 0 }.minOrNull()?.let { S.abhAsOf(monthAndYear(it)) }
    val empf = if (a == Abschnitt.EMPFINDLICHKEIT) z.firstOrNull { it.zahl2 != null && it.ganz != null }
        ?.let { S.abhSensitivityNote(Fmt.num(it.zahl2 ?: 0.0, 2), it.ganz ?: 0) } else null
    return listOfNotNull(empf, stand).joinToString(PUNKT).ifEmpty { null }
}

// Short form of a row for the explanation assistant: name and, where the card shows it, the number
private fun shortRowsText(z: Zeile, index: Einflussverzeichnis.Index, namen: Map<String, Pair<String, String>>): String? = when (z.typ) {
    Zeilentyp.SITZ, Zeilentyp.TAETIGKEIT, Zeilentyp.MUTTER -> countryNameOf(namen, z.schluessel)
    Zeilentyp.GESAMTBILD, Zeilentyp.LANDRISIKO -> z.zahl?.let { S.abhOf100(it.roundToInt().toString()) }
    Zeilentyp.ROHSTOFF -> commodityDisplayName(index, z.schluessel)
    Zeilentyp.GROESSE -> influenceMagnitudeName(index, z.schluessel)
    Zeilentyp.EMPF_FAKTOR, Zeilentyp.EMPF_MARKT -> z.aussage?.let { a -> S.abhFactor(z.schluessel) + " " + (z.zahl?.let { sensitivityStatementText(a, it) } ?: S.abhStatement(a.name)) }
    else -> null
}

// Number with sign for slopes
private fun slopeText(v: Double): String {
    val digits = if (abs(v) < 0.1) 2 else 1
    return (if (v >= 0) "+" else "−") + Fmt.num(abs(v), digits)
}

// Quantity with unit: from one million in short form (22,98 Mio. t), otherwise written out
internal fun amountText(m: Double, einheit: String): String = (if (m >= 1e6) Fmt.compact(m) else Fmt.num(m, 0)) + " " + S.abhCommodityUnit(einheit)

private fun commodityDisplayName(index: Einflussverzeichnis.Index, id: String): String = index.rohstoffe[id]?.name(isGermanUi()) ?: id

// [0.77] A name in an enumeration does not wrap within itself ("Nachfrage aus China", "Zinsen (10 Jahre)")
private fun asFixed(s: String): String = s.replace(' ', '\u00A0')

// Sentence for a key statement in the app language
private fun keyStatementText(a: Kernaussagen.Aussage, index: Einflussverzeichnis.Index, namen: Map<String, Pair<String, String>>): String = when (a.typ) {
    Kernaussagen.Typ.SEGMENT -> S.abhCoreSegment(segmentName(a.posten!!, namen, false), shareText(a.zahl))
    Kernaussagen.Typ.REGION -> S.abhCoreRegion(segmentName(a.posten!!, namen, true), shareText(a.zahl))
    Kernaussagen.Typ.KUNDE -> S.abhCoreCustomer(shareText(a.zahl))
    Kernaussagen.Typ.KURS -> S.abhCorePrice(
        a.liste.joinToString(", ") { p ->
            val v = p.zahl ?: 0.0
            if (v >= 0) S.abhCoreWith(S.abhFactor(p.schluessel), slopeText(v)) else S.abhCoreAgainst(S.abhFactor(p.schluessel), slopeText(v))
        },
    )
    Kernaussagen.Typ.FOERDERT -> a.liste.joinToString(", ") { asFixed(commodityDisplayName(index, it.schluessel)) }.let { if (a.zahl >= 2.0) S.abhCoreLicense(it) else if (a.zahl >= 1.0) S.abhCoreExtracts(it) else S.abhCoreProduces(it) }
    Kernaussagen.Typ.ROHSTOFFE -> {
        val liste = a.liste.joinToString(", ") { asFixed(commodityDisplayName(index, it.schluessel) + " " + Fmt.pct(it.zahl ?: 0.0, 0)) }
        if (a.firma) S.abhCoreCompanyCommodities(shortCountryName(countryNameOf(namen, a.land)), liste) else S.abhCoreCommodities(shortCountryName(countryNameOf(namen, a.land)), liste)
    }
    Kernaussagen.Typ.KRITISCH -> if (a.firma) S.abhCoreCriticalCompany(a.zahl.toInt()) else S.abhCoreCritical(a.zahl.toInt())
    Kernaussagen.Typ.LAND -> S.abhCoreCountry(
        a.sitz.takeIf { it.isNotEmpty() }?.let { countryNameOf(namen, it) }.orEmpty(), countryNameOf(namen, a.land), S.abhLevel((a.stufe ?: Kernaussagen.Stufe.MITTEL).name),
    )
    Kernaussagen.Typ.AUFFAELLIG -> S.abhCoreNotable(a.liste.joinToString(", ") { asFixed(influenceMagnitudeName(index, it.schluessel)) })
    Kernaussagen.Typ.EINFLUESSE -> S.abhCoreInfluences(a.liste.joinToString(", ") { asFixed(influenceMagnitudeName(index, it.schluessel)) })
}

// Colour of a bar by points (high is good) or by share of production (high is a cluster)
@Composable
private fun scoreLevelColor(p: Double): Color = when (Kernaussagen.levelOf(p)) {
    Kernaussagen.Stufe.NIEDRIG -> LocalSignal.current.up
    Kernaussagen.Stufe.MITTEL -> LocalSignal.current.warn
    Kernaussagen.Stufe.HOCH -> LocalSignal.current.down
}

@Composable
private fun concentrationColor(prozent: Int): Color = when {
    prozent >= 70 -> LocalSignal.current.down
    prozent >= 50 -> LocalSignal.current.warn
    else -> MaterialTheme.colorScheme.primary
}

// Word and slope of a measured relationship ("läuft mit +0,4"); without evidence only the word
private fun sensitivityStatementText(a: Empfindlichkeit.Aussage, v: Double): String = when (a) {
    Empfindlichkeit.Aussage.LAEUFT_MIT, Empfindlichkeit.Aussage.LAEUFT_GEGEN -> S.abhStatement(a.name) + " " + slopeText(v)
    else -> S.abhStatement(a.name)
}

// Gaps are quiet lines at the end, without a subsection of their own
@Composable
private fun Luecke(z: Zeile) {
    when (z.typ) {
        Zeilentyp.LUECKE_SEGMENTE -> QuietLine(S.abhEtfErfasst + ": " + Fmt.pct((z.zahl ?: 0.0) * 100, 0))
        Zeilentyp.LUECKE_ABGELAUFEN -> {
            QuietLine(S.abhAbgelaufen + ": " + (z.ganz ?: 0))
            QuietLine(S.abhExpiredNote(Fmt.date((z.zahl ?: 0.0).toLong() * 86_400_000L)))
        }
        else -> {}
    }
}

// One row of the card: label, value, where sensible a bar; details expand below
@Composable
private fun DependencyRowView(
    z: Zeile, index: Einflussverzeichnis.Index, namen: Map<String, Pair<String, String>>, offenStart: Boolean, oeffnen: ((String) -> Unit)? = null,
    empfWeitere: Boolean = false,
) {
    // Link row to the country sheet of the country (overall picture and country risk compute differently, the sheet shows both in detail)
    val zumLand: (@Composable () -> Unit)? = z.ziel?.takeIf { oeffnen != null && it.startsWith("land/") }?.let { ziel ->
        { LinkText(countryNameOf(namen, z.schluessel), Modifier.padding(top = 2.dp)) { oeffnen?.invoke(ziel) } }
    }
    when (z.typ) {
        Zeilentyp.SITZ -> DependencyCardRow(S.abhSitz, countryNameOf(namen, z.schluessel), z.art)
        Zeilentyp.TAETIGKEIT -> DependencyCardRow(S.abhTaetigkeit, countryNameOf(namen, z.schluessel), z.art)
        Zeilentyp.MUTTER -> DependencyCardRow(S.abhMutter, countryNameOf(namen, z.schluessel), z.art, unter = z.liste.firstOrNull())
        Zeilentyp.GESAMTBILD -> {
            val p = z.zahl ?: 0.0
            DependencyCardRow(
                S.abhGesamtbild, S.abhOf100(p.roundToInt().toString()), z.art, anteil = (p / 100.0).toFloat(), balkenFarbe = scoreLevelColor(p),
                details = if (z.ganz == null && zumLand == null) null else {
                    {
                        z.ganz?.let { jahr -> DependencyDetailText(jahr.toString()) }
                        zumLand?.invoke()
                    }
                },
            )
        }
        Zeilentyp.LANDRISIKO -> {
            val p = z.zahl ?: 0.0
            val stufe = S.abhLevel(Kernaussagen.levelOf(p).name)
            val bausteine = z.fakten?.let { LandRisikoBausteine.splitApart(it) }.orEmpty()
            DependencyCardRow(
                S.abhLandrisiko, S.abhOf100(p.roundToInt().toString()), z.art, unter = countryNameOf(namen, z.schluessel) + PUNKT + stufe + PUNKT + app.tryfolio.i18n.Ui2911Texte.t("land.skala"),
                anteil = (p / 100.0).toFloat(), balkenFarbe = scoreLevelColor(p),
                details = if (bausteine.isEmpty() && zumLand == null) null else {
                    {
                        bausteine.forEach { b ->
                            DependencyDetailRow(S.abhBuildingBlock(b.key), (if (b.wert < 0) "−" else "") + Fmt.num(abs(b.wert), 0))
                        }
                        zumLand?.invoke()
                    }
                },
            )
        }
        Zeilentyp.KATASTROPHEN -> DependencyCardRow(S.abhKatastrophen, S.abhDisasterValue(z.ganz ?: 0, (z.zahl ?: 0.0).toInt()), z.art)
        Zeilentyp.ROHSTOFF -> CommodityRow(z, index, namen, offenStart)
        Zeilentyp.GROESSE -> DriverRow(z, index, namen)
        Zeilentyp.EMPF_MARKT, Zeilentyp.EMPF_FAKTOR -> {
            val a = z.aussage ?: Empfindlichkeit.Aussage.KEIN_BELEG
            var erklaeren by rememberSheetOpen("AbhaengigkeitenKarte:erklaeren#1")
            DependencyCardRow(S.abhFactor(z.schluessel), sensitivityStatementText(a, z.zahl ?: 0.0), z.art, onTipp = { erklaeren = true })
            if (erklaeren) MarketInfoSheet(EmpfErklaerung.titleOf(z), EmpfErklaerung.text(z, empfWeitere)) { erklaeren = false }
        }
        Zeilentyp.EMPF_OHNE -> {
            var erklaeren by rememberSheetOpen("AbhaengigkeitenKarte:erklaeren#2")
            DependencyCardRow(S.abhEmpfOhne, S.abhKeinBeleg, z.art, unter = z.liste.joinToString(", ") { asFixed(S.abhFactor(it)) }, onTipp = { erklaeren = true })
            if (erklaeren) MarketInfoSheet(EmpfErklaerung.titleOf(z), EmpfErklaerung.text(z, empfWeitere)) { erklaeren = false }
        }
        Zeilentyp.EMPF_ZU_KURZ -> QuietLine(S.abhEmpfZuKurz)
        Zeilentyp.LUECKE_SEGMENTE, Zeilentyp.LUECKE_ABGELAUFEN -> Luecke(z)
    }
}

// A commodity of the industry: a bar with the largest producer country and its share. Expanded, the further
// producer countries, the concentration, whether the commodity is critical in the EU, and what is measured on the price are shown.
@Composable
private fun CommodityRow(z: Zeile, index: Einflussverzeichnis.Index, namen: Map<String, Pair<String, String>>, offenStart: Boolean) {
    val r = index.rohstoffe[z.schluessel]
    val laender = z.liste.mapNotNull { s ->
        val teile = s.split(':')
        val p = teile.getOrNull(1)?.toIntOrNull() ?: 0
        if (p > 0) teile[0] to p else null
    }
    val spitze = laender.firstOrNull()
    val name = r?.name(isGermanUi()) ?: z.schluessel
    // [0.76] Second line: use at the company and route
    // [0.77] The origin of the assignment is shown expanded, so that the row stays short; without use and route it is shown here.
    // Own search or production is not a processing route. Each part stays together, the line break falls at the separator.
    val t = z.rohstoff
    val herkunft = t?.takeIf { it.rolle != Rohstoffprofil.Rolle.GENANNT }?.let { S.abhCommoditySource(it.quelle.name) }
    val teile = t?.let {
        listOfNotNull(
            it.verwendung?.let { v -> S.abhUsage(v).let { x -> if (!it.firmenbezogen) S.abhSectorTypical(x) else x } },
            it.weg?.takeIf { _ -> !it.selbst && it.firmenbezogen }?.let { w -> S.abhPath(w.name) },
            if (it.rolle == Rohstoffprofil.Rolle.GENANNT) S.abhRohGenannt else null,
        )
    }.orEmpty()
    val herkunftUnten = teile.isNotEmpty() && t?.quelle != Rohstoffprofil.Quelle.SEC && !(t?.firmenbezogen == false && t.verwendung != null)
    val zuordnung = (if (teile.isEmpty()) listOfNotNull(herkunft) else teile).joinToString(PUNKT) { asFixed(it) }.ifEmpty { null }
    // [0.77] If the commodity is an own product or only mentioned in the description, no producer country is shown next to it
    // as a cluster; expanded, the producer countries remain visible
    val selbst = t != null && !t.einsatz
    DependencyCardRow(
        label = name,
        wert = if (selbst) "" else spitze?.let { shortCountryName(countryNameOf(namen, it.first)) + "\u00A0" + Fmt.pct(it.second.toDouble(), 0) }.orEmpty(),
        art = z.art,
        unter = listOfNotNull(zuordnung, if (spitze == null && !selbst) S.abhAnteileOffen else null).joinToString(PUNKT).ifEmpty { null },
        anteil = if (selbst) null else spitze?.let { it.second / 100f },
        balkenFarbe = spitze?.let { concentrationColor(it.second) } ?: MaterialTheme.colorScheme.primary,
        grau = z.grau,
        startOffen = offenStart,
        details = {
            val auf = r?.let { Rohstoffmengen.quantityBreakdown(it) }
            if (auf != null) {
                DependencyDetailRow(S.abhCommodityWorld(auf.jahr), amountText(auf.welt, auf.einheit))
                auf.weltWert?.let { DependencyDetailRow(S.abhCommodityValue(auf.preisJahr), Fmt.compactDollar(it)) }
                z.firmaMenge?.let { f ->
                    DependencyDetailRow(
                        S.abhCommodityCompany(f.jahr),
                        listOfNotNull(amountText(f.menge, auf.einheit), Rohstoffmengen.valueFor(f.menge, r?.mengen?.preis)?.let { Fmt.compactDollar(it) }).joinToString(PUNKT),
                    )
                }
                QuantityTable(
                    MengenZeile(S.abhRohFoerderland, S.abhRohMenge, S.abhRohAnteil, if (auf.weltWert != null) S.abhRohWertKopf else null),
                    auf.zeilen.map { MengenZeile(it.land?.let { c -> shortCountryName(countryNameOf(namen, c)) } ?: S.abhRohUebrige, amountText(it.menge, auf.einheit), sharePercentText(it.anteil), it.wert?.let { w -> Fmt.compactDollar(w) }) },
                )
                // Capacity of the company's mines for this commodity, total and per country
                r?.let { Rohstoffmengen.plantCapacity(it, z.anlage) }?.let { kap ->
                    DependencyDetailRow(S.abhCommodityCapacity(kap.jahr), amountText(kap.gesamt, kap.einheit))
                    if (kap.luecken) DependencyDetailRow(S.abhRohAnlagen, S.abhCommodityPlantsValue(kap.verwertbar, kap.anlagen))
                    QuantityTable(
                        MengenZeile(S.abhRohLand, S.abhRohKapKopf, S.abhRohAnteil, null),
                        kap.zeilen.map { MengenZeile(shortCountryName(countryNameOf(namen, it.land)), amountText(it.menge, kap.einheit), sharePercentText(it.anteil), null) },
                    )
                }
            } else laender.forEach { (c, p) -> CountryBar(shortCountryName(countryNameOf(namen, c)), p) }
            z.zahl?.let { DependencyDetailText(S.abhTop3(Fmt.pct(it, 0))) }
            if (z.ganz == 1) DependencyDetailText(S.abhKritisch)
            if (herkunftUnten && herkunft != null) DependencyDetailRow(S.abhRohZuordnung, herkunft)
            if (t != null && (t.sec and Rohstoffprofil.SEC_SD) != 0) DependencyDetailText(S.abhRohSd)
            if (t != null && (t.sec and Rohstoffprofil.SEC_BERICHT) != 0) DependencyDetailText(S.abhRohBericht)
            z.messung?.let { DependencyDetailText(S.abhMeasurement(S.abhFactor(it.faktor.name) + " " + sensitivityStatementText(it.aussage, it.wert))) }
        },
    )
}

// [0.77] Area to which an industry link is restricted (EU or one country); null: everywhere
private fun regionSetText(im: Set<String>?, namen: Map<String, Pair<String, String>>): String? = when {
    im == null -> null
    im == Einflussverzeichnis.EU -> "EU"
    im.size == 1 -> countryNameOf(namen, im.first())
    else -> null
}

// [0.77] Evidence without the name of the data source at the end
private fun evidenceWithoutSource(beleg: String): String = beleg.replace(Regex(",? (IWF|IMF) PortWatch$"), "")

// [0.77] Paragraphs under the name of an influencing factor: the route by which it affects this company (with direction, where it is
// evidenced), for programmes first what the programme regulates
private fun pathParagraphs(z: Zeile, g: Einflussverzeichnis.Groesse?, kette: String?, namen: Map<String, Pair<String, String>>): List<String> {
    val w = z.weg
    val programm = g?.typ == Einflussverzeichnis.Typ.PROGRAMM
    val text = when {
        w == null -> null
        programm && w.ziel.art == Einflussverzeichnis.ZielArt.BRANCHE -> S.abhAppliesTo(S.industryName(w.ziel.schluessel), regionSetText(w.im, namen))
        else -> evidenceWithoutSource(w.evidenceOf(isGermanUi()))
    }
    val zeile = when {
        z.richtung != 0 -> S.abhIncrease(z.richtung) + (text?.let { ": $it" } ?: "")
        text != null -> S.abhWegPraefix + ": " + text
        else -> null
    }
    return listOfNotNull(if (programm) kette else null, zeile)
}

// An influencing factor: name and effect on the company (supports, burdens), below it the route and, where figures exist, the
// strength: measured on the company's price, otherwise for the route or area (named that way); expanded, what the factor is
@Composable
private fun DriverRow(z: Zeile, index: Einflussverzeichnis.Index, namen: Map<String, Pair<String, String>>) {
    val g = index.groessen[z.schluessel]
    val name = g?.let { influenceMagnitudeName(it) } ?: z.schluessel
    val kette = g?.chainOf(isGermanUi())?.takeIf { it.isNotBlank() }
    val messung = z.messung?.let { S.abhMeasurement(S.abhFactor(it.faktor.name) + " " + sensitivityStatementText(it.aussage, it.wert)) }
    val absaetze = pathParagraphs(z, g, kette, namen)
    // Route and measurement are shown expanded; under the name only a short line remains
    val keteOffen = kette?.takeIf { g?.typ != Einflussverzeichnis.Typ.PROGRAMM }
    val weg: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? =
        if (absaetze.isEmpty() && keteOffen == null) null else { { absaetze.forEach { DependencyDetailText(it) }; keteOffen?.let { DependencyDetailText(it) } } }
    when {
        z.zahl2 != null -> DependencyCardRow(
            name, Fmt.pct(z.zahl2 * 100, 0), z.art, unter = S.abhEtfAffects(z.ganz ?: 0), anteil = z.zahl2.toFloat(), balkenFarbe = AnteilsFarben.sequenceOf(0), grau = z.grau,
            details = kette?.let { k -> { DependencyDetailText(k) } },
        )
        g?.typ == Einflussverzeichnis.Typ.ENGPASS && z.zahl != null -> DependencyCardRow(
            name, Fmt.signedPct(z.zahl, 0), z.art, unter = S.abhStaerkeRoute,
            anteil = (abs(z.zahl) / 100.0).toFloat(), grau = z.grau,
            details = weg,
        )
        g?.typ == Einflussverzeichnis.Typ.SPANNUNG && z.zahl != null -> DependencyCardRow(
            name, Fmt.num(z.zahl, 1) + "×", z.art, unter = S.abhStaerkeGebiet, grau = z.grau,
            details = weg,
        )
        else -> DependencyCardRow(
            name, if (z.richtung != 0) S.abhDirection(z.richtung) else "", z.art,
            grau = z.grau,
            details = if (weg == null && messung == null) null else { { messung?.let { DependencyDetailText(it) }; weg?.invoke(this) } },
        )
    }
}
