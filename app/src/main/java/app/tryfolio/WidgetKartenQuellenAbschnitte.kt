package app.tryfolio

import app.tryfolio.data.WidgetKarte
import app.tryfolio.data.WidgetKartenBauAbschnitte
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.FinderBranchen
import app.tryfolio.engine.InsiderSeltenheit
import app.tryfolio.engine.Konvergenz
import app.tryfolio.engine.Uhr
import app.tryfolio.engine.Vorschlagsdepot
import app.tryfolio.engine.WirktDas
import app.tryfolio.i18n.S
import app.tryfolio.market.AchtK
import app.tryfolio.market.AchtKAbruf
import app.tryfolio.market.Catalog
import app.tryfolio.market.Daten
import app.tryfolio.market.Politik
import app.tryfolio.market.Praesidialdokumente
import app.tryfolio.market.SecInsider
import app.tryfolio.ui.CopyRouten
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.KonvergenzDaten
import app.tryfolio.ui.isUsStock
import app.tryfolio.ui.dataEndDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset

// Data of the widgets for the sections of 0.77: convergence, rare insider purchases, insider simulator, proposal portfolio, sector,
// warning signs, presidential documents. Each source takes the way the section in the app already takes (insider state with
// contact address under Zugaenge, Congress trades, 13F bundle, stock finder storage, 8-K fetch, Federal Register);
// computed only when the card's time limit has passed (WidgetKartenQuellen.kt). If a fetch fails, the last card stays;
// without a last card a hint is shown, so that the widget does not show "Laedt" permanently.

// When a fetch fails: keep the last card, without it the hint.
private fun onErrorCard(vorher: WidgetKarte?, hinweis: WidgetKarte): WidgetKarte? = if (vorher == null) hinweis else null

// Name as in the app's lists; the catalog must be loaded for this.
private suspend fun loadCatalog() { withContext(Dispatchers.Default) { runCatching { Catalog.get() } } }

private fun dayMillis(iso: String): Long = Politik.dayOf(iso)

// ------------------------------------------------------------ Convergence

internal fun widgetConvergence(l: List<Konvergenz.Zeile>, bis: String, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.convergenceCard(
        l.map { WidgetKartenBauAbschnitte.Konv(widgetCompanyName(CopyRouten.name(it.symbol, it.name)), CopyRouten.symbolFor(it.symbol), it.insider, it.kongress, it.fonds) },
        dayMillis(bis), am,
    )

internal suspend fun AppState.convergenceCardSource(vorher: WidgetKarte?, jetzt: Long): WidgetKarte? {
    val e = runCatching { KonvergenzDaten.loadFrom(this) }.getOrNull() ?: return onErrorCard(vorher, widgetConvergence(emptyList(), "", 0L))
    loadCatalog()
    return widgetConvergence(e.zeilen, e.fenster.bis, jetzt)
}

// ------------------------------------------------------------ Rare insider purchases

// Legal form at the end of a reported company name ("Kodiak Sciences Inc.", "ADARx Pharmaceuticals, Inc.")
private val WIDGET_RECHTSFORM = Regex(",?\\s+(Inc|Incorporated|Corp|Corporation|Ltd|Limited|LLC|PLC|Co|LP)\\.?$", RegexOption.IGNORE_CASE)

// Company name for a widget row: without legal form at the end, so that the row does not end in the middle of the suffix.
internal fun widgetCompanyName(name: String): String {
    var s = name.trim()
    repeat(2) { s = s.replace(WIDGET_RECHTSFORM, "").trim().trimEnd(',').trim() }
    return s.ifBlank { name }
}

internal fun widgetRareInsiders(funde: List<InsiderSeltenheit.Fund>, ende: String, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.rareInsidersCard(
        funde.map {
            WidgetKartenBauAbschnitte.Selten(
                widgetCompanyName(CopyRouten.name(it.symbol, it.name)), CopyRouten.symbolFor(it.symbol), it.art.ordinal, dayMillis(it.tag), it.betrag, it.monate, it.seitBeginn, it.zahl,
                Fmt.num(it.faktor, 1), it.seitJahr,
            )
        },
        dayMillis(ende), am,
    )

internal suspend fun AppState.rareInsiderCardSource(vorher: WidgetKarte?, jetzt: Long): WidgetKarte? {
    val d = runCatching { loadSecInsiders() }.getOrNull()
    if (d == null || d.geschaefte.isEmpty()) return onErrorCard(vorher, widgetRareInsiders(emptyList(), "", 0L))
    loadCatalog()
    return withContext(Dispatchers.Default) {
        runCatching {
            val beginn = InsiderSeltenheit.startOf(d.geschaefte) ?: return@runCatching null
            val ende = dataEndDay(d)
            widgetRareInsiders(InsiderSeltenheit.bestPerCompany(InsiderSeltenheit.rarityFindings(d.geschaefte, ende, beginn)), ende, jetzt)
        }.getOrNull()
    }
}

// ------------------------------------------------------------ Insider simulator

// Default rule: the shipped retrospective (no network, no computing with prices).
internal fun widgetInsiderSimulation(c: WirktDas.Cluster?, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.insiderSimCard(
        c?.let {
            WidgetKartenBauAbschnitte.Sim(
                it.rendite, it.index, it.treffer, it.halten, it.ausgewertet, it.ab.take(4), it.median, it.schlechtester.r, it.schlechtester.k,
            )
        },
        am,
    )

internal suspend fun insiderSimCardSource(jetzt: Long): WidgetKarte =
    withContext(Dispatchers.Default) { widgetInsiderSimulation(runCatching { WirktDas.parseCluster(Daten.text("copytrading/cluster.json")) }.getOrNull(), jetzt) }

// ------------------------------------------------------------ Proposal portfolio and sector

// Result of the stock finder with the default weights from the app's storage (the last loaded universe); null as long as
// the stock finder has loaded nothing yet. The widget loads nothing.
private fun finderResults(): List<Aktienfinder.Ergebnis>? {
    val daten = FinderLauf.zustand.value.daten.ifEmpty { AktienfinderSpeicher.daten }.takeIf { it.isNotEmpty() } ?: return null
    return Aktienfinder.assess(daten)
}

internal fun widgetSuggestion(depot: Vorschlagsdepot.Depot?, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.suggestionFor(
        depot?.eintraege.orEmpty().map { WidgetKartenBauAbschnitte.Position(it.ergebnis.daten.name, it.ergebnis.symbol, it.gewicht, S.vsdSectorName(it.sektor.name)) },
        depot?.eintraege?.size ?: 0, depot?.sektoren?.size ?: 0, depot != null, am,
    )

internal suspend fun suggestionCardSource(vorher: WidgetKarte?, jetzt: Long): WidgetKarte? = withContext(Dispatchers.Default) {
    val erg = finderResults()
    // Without data the last card stays; without a last card the hint is shown (am = 0: new right away once the finder has loaded)
    if (erg == null) return@withContext if (vorher == null || vorher.zeilen.isEmpty()) widgetSuggestion(null, 0L) else null
    widgetSuggestion(Vorschlagsdepot.assembleExamples(erg), jetzt)
}

// The group of the sector (schluessel; null: the strongest) with its securities.
internal fun widgetSector(ergebnisse: List<Aktienfinder.Ergebnis>?, schluessel: String?, am: Long): WidgetKarte {
    val gruppen = ergebnisse?.let { FinderBranchen.groupsOf(it) }.orEmpty()
    val g = if (schluessel == null) gruppen.firstOrNull() else gruppen.firstOrNull { it.branche == schluessel }
    val titel = when {
        g != null && g.branche == FinderBranchen.SAMMEL -> S.fbrSammel
        g != null -> S.industryName(g.branche)
        schluessel != null -> S.industryName(schluessel)
        else -> S.afAnsichtBranchen
    }
    return WidgetKartenBauAbschnitte.sectorOf(
        titel, g?.werte.orEmpty().map { WidgetKartenBauAbschnitte.BrancheWert(it.daten.name, it.symbol, it.gesamt) }, g?.werte?.size ?: 0, ergebnisse != null, am,
    )
}

internal suspend fun sectorCardSource(schluessel: String?, vorher: WidgetKarte?, jetzt: Long): WidgetKarte? = withContext(Dispatchers.Default) {
    val erg = finderResults()
    if (erg == null) return@withContext if (vorher == null || vorher.zeilen.isEmpty()) widgetSector(null, schluessel, 0L) else null
    widgetSector(erg, schluessel, jetzt)
}

// ------------------------------------------------------------ Warning signs

internal fun widgetWarningFlags(symbol: String, liste: List<AchtK.Warnzeichen>, stand: String, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.warningFlagsCard(
        symbol,
        // Exchange change and all-clear do not count (AchtK.zaehlt); a read listing filing carries its exact classification
        liste.filter { AchtK.countsMetric(it) }.map { w ->
            val titel = w.detail?.unterart?.let { S.achtKind(it.name) } ?: if (w.art == AchtK.Art.FUEHRUNG) S.achtRole(w.rolle.name) else S.achtKind(w.art.name)
            WidgetKartenBauAbschnitte.Warn(titel, dayMillis(w.tag), AchtK.isSevere(w))
        },
        stand, am,
    )

// 8-K filings of the last 24 months as in the card of the security page (AchtKAbruf: the SEC's list, at most ten documents,
// remembered for twelve hours). Only with a contact address under Zugaenge, only for US stocks.
internal suspend fun AppState.warningFlagsCardSource(symbol: String, vorher: WidgetKarte?, stand: String, jetzt: Long): WidgetKarte? {
    val kennung = SecInsider.identifierOf(settingsFlow.value.secKontakt)
        ?: return WidgetKartenBauAbschnitte.warningFlagsNoteCard(symbol, S.widgetWarnOhneKennung, 0L)
    runCatching { secWithoutNetwork() }
    val quote = runCatching { market.snapshot(listOf(symbol))[symbol] }.getOrNull()
    if (!isUsStock(symbol, quote?.nativeCurrency)) return WidgetKartenBauAbschnitte.warningFlagsNoteCard(symbol, S.widgetWarnNurUs, jetzt)
    val cik = sec.value?.geschaefte?.firstOrNull { it.k.equals(symbol, true) }?.c?.ifBlank { null }
    val erg = runCatching { AchtKAbruf.loadFrom(symbol, kennung, cik, LocalDate.now(ZoneOffset.UTC)) }.getOrNull()
        ?: return onErrorCard(vorher, WidgetKartenBauAbschnitte.warningFlagsNoteCard(symbol, S.widgetWarnFehler, jetzt))
    return widgetWarningFlags(symbol, erg.warnzeichen, stand, jetzt)
}

// ------------------------------------------------------------ Presidential documents

internal fun widgetPresidential(liste: List<Praesidialdokumente.Dokument>, stand: String, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.presidentialCard(liste.map { WidgetKartenBauAbschnitte.Dok(it.titel, S.pdKind(it.art.name), dayMillis(it.tag)) }, stand, am)

// Federal Register, one fetch with the documents of the last twelve months (six hours in memory), like the list in Copytrading.
internal suspend fun presidentialCardSource(vorher: WidgetKarte?, stand: String, jetzt: Long): WidgetKarte? {
    val ab = Uhr.heute().minusYears(1).toString()
    val liste = runCatching { Praesidialdokumente.loadFrom(ab, jetzt) }.getOrNull() ?: return onErrorCard(vorher, widgetPresidential(emptyList(), stand, jetzt))
    return widgetPresidential(liste, stand, jetzt)
}
