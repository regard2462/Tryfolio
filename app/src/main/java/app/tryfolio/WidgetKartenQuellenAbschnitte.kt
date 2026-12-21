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
import app.tryfolio.ui.istUsAktie
import app.tryfolio.ui.standEnde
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
private fun beiFehler(vorher: WidgetKarte?, hinweis: WidgetKarte): WidgetKarte? = if (vorher == null) hinweis else null

// Name as in the app's lists; the catalog must be loaded for this.
private suspend fun katalogLaden() { withContext(Dispatchers.Default) { runCatching { Catalog.get() } } }

private fun tagMs(iso: String): Long = Politik.tag(iso)

// ------------------------------------------------------------ Convergence

internal fun widgetKonvergenz(l: List<Konvergenz.Zeile>, bis: String, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.konvergenz(
        l.map { WidgetKartenBauAbschnitte.Konv(widgetFirmenname(CopyRouten.name(it.symbol, it.name)), CopyRouten.symbol(it.symbol), it.insider, it.kongress, it.fonds) },
        tagMs(bis), am,
    )

internal suspend fun AppState.quelleKonvergenz(vorher: WidgetKarte?, jetzt: Long): WidgetKarte? {
    val e = runCatching { KonvergenzDaten.laden(this) }.getOrNull() ?: return beiFehler(vorher, widgetKonvergenz(emptyList(), "", 0L))
    katalogLaden()
    return widgetKonvergenz(e.zeilen, e.fenster.bis, jetzt)
}

// ------------------------------------------------------------ Rare insider purchases

// Legal form at the end of a reported company name ("Kodiak Sciences Inc.", "ADARx Pharmaceuticals, Inc.")
private val WIDGET_RECHTSFORM = Regex(",?\\s+(Inc|Incorporated|Corp|Corporation|Ltd|Limited|LLC|PLC|Co|LP)\\.?$", RegexOption.IGNORE_CASE)

// Company name for a widget row: without legal form at the end, so that the row does not end in the middle of the suffix.
internal fun widgetFirmenname(name: String): String {
    var s = name.trim()
    repeat(2) { s = s.replace(WIDGET_RECHTSFORM, "").trim().trimEnd(',').trim() }
    return s.ifBlank { name }
}

internal fun widgetSelten(funde: List<InsiderSeltenheit.Fund>, ende: String, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.selten(
        funde.map {
            WidgetKartenBauAbschnitte.Selten(
                widgetFirmenname(CopyRouten.name(it.symbol, it.name)), CopyRouten.symbol(it.symbol), it.art.ordinal, tagMs(it.tag), it.betrag, it.monate, it.seitBeginn, it.zahl,
                Fmt.num(it.faktor, 1), it.seitJahr,
            )
        },
        tagMs(ende), am,
    )

internal suspend fun AppState.quelleInsiderSelten(vorher: WidgetKarte?, jetzt: Long): WidgetKarte? {
    val d = runCatching { secLaden() }.getOrNull()
    if (d == null || d.geschaefte.isEmpty()) return beiFehler(vorher, widgetSelten(emptyList(), "", 0L))
    katalogLaden()
    return withContext(Dispatchers.Default) {
        runCatching {
            val beginn = InsiderSeltenheit.beginn(d.geschaefte) ?: return@runCatching null
            val ende = standEnde(d)
            widgetSelten(InsiderSeltenheit.besteJeFirma(InsiderSeltenheit.funde(d.geschaefte, ende, beginn)), ende, jetzt)
        }.getOrNull()
    }
}

// ------------------------------------------------------------ Insider simulator

// Default rule: the shipped retrospective (no network, no computing with prices).
internal fun widgetInsiderSim(c: WirktDas.Cluster?, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.insiderSim(
        c?.let {
            WidgetKartenBauAbschnitte.Sim(
                it.rendite, it.index, it.treffer, it.halten, it.ausgewertet, it.ab.take(4), it.median, it.schlechtester.r, it.schlechtester.k,
            )
        },
        am,
    )

internal suspend fun quelleInsiderSim(jetzt: Long): WidgetKarte =
    withContext(Dispatchers.Default) { widgetInsiderSim(runCatching { WirktDas.clusterLesen(Daten.text("copytrading/cluster.json")) }.getOrNull(), jetzt) }

// ------------------------------------------------------------ Proposal portfolio and sector

// Result of the stock finder with the default weights from the app's storage (the last loaded universe); null as long as
// the stock finder has loaded nothing yet. The widget loads nothing.
private fun finderErgebnisse(): List<Aktienfinder.Ergebnis>? {
    val daten = FinderLauf.zustand.value.daten.ifEmpty { AktienfinderSpeicher.daten }.takeIf { it.isNotEmpty() } ?: return null
    return Aktienfinder.bewerten(daten)
}

internal fun widgetVorschlag(depot: Vorschlagsdepot.Depot?, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.vorschlag(
        depot?.eintraege.orEmpty().map { WidgetKartenBauAbschnitte.Position(it.ergebnis.daten.name, it.ergebnis.symbol, it.gewicht, S.vsdSektor(it.sektor.name)) },
        depot?.eintraege?.size ?: 0, depot?.sektoren?.size ?: 0, depot != null, am,
    )

internal suspend fun quelleVorschlag(vorher: WidgetKarte?, jetzt: Long): WidgetKarte? = withContext(Dispatchers.Default) {
    val erg = finderErgebnisse()
    // Without data the last card stays; without a last card the hint is shown (am = 0: new right away once the finder has loaded)
    if (erg == null) return@withContext if (vorher == null || vorher.zeilen.isEmpty()) widgetVorschlag(null, 0L) else null
    widgetVorschlag(Vorschlagsdepot.zusammenstellen(erg), jetzt)
}

// The group of the sector (schluessel; null: the strongest) with its securities.
internal fun widgetBranche(ergebnisse: List<Aktienfinder.Ergebnis>?, schluessel: String?, am: Long): WidgetKarte {
    val gruppen = ergebnisse?.let { FinderBranchen.gruppen(it) }.orEmpty()
    val g = if (schluessel == null) gruppen.firstOrNull() else gruppen.firstOrNull { it.branche == schluessel }
    val titel = when {
        g != null && g.branche == FinderBranchen.SAMMEL -> S.fbrSammel
        g != null -> S.industryName(g.branche)
        schluessel != null -> S.industryName(schluessel)
        else -> S.afAnsichtBranchen
    }
    return WidgetKartenBauAbschnitte.branche(
        titel, g?.werte.orEmpty().map { WidgetKartenBauAbschnitte.BrancheWert(it.daten.name, it.symbol, it.gesamt) }, g?.werte?.size ?: 0, ergebnisse != null, am,
    )
}

internal suspend fun quelleBranche(schluessel: String?, vorher: WidgetKarte?, jetzt: Long): WidgetKarte? = withContext(Dispatchers.Default) {
    val erg = finderErgebnisse()
    if (erg == null) return@withContext if (vorher == null || vorher.zeilen.isEmpty()) widgetBranche(null, schluessel, 0L) else null
    widgetBranche(erg, schluessel, jetzt)
}

// ------------------------------------------------------------ Warning signs

internal fun widgetWarnzeichen(symbol: String, liste: List<AchtK.Warnzeichen>, stand: String, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.warnzeichen(
        symbol,
        // Exchange change and all-clear do not count (AchtK.zaehlt); a read listing filing carries its exact classification
        liste.filter { AchtK.zaehlt(it) }.map { w ->
            val titel = w.detail?.unterart?.let { S.achtArt(it.name) } ?: if (w.art == AchtK.Art.FUEHRUNG) S.achtRolle(w.rolle.name) else S.achtArt(w.art.name)
            WidgetKartenBauAbschnitte.Warn(titel, tagMs(w.tag), AchtK.schwer(w))
        },
        stand, am,
    )

// 8-K filings of the last 24 months as in the card of the security page (AchtKAbruf: the SEC's list, at most ten documents,
// remembered for twelve hours). Only with a contact address under Zugaenge, only for US stocks.
internal suspend fun AppState.quelleWarnzeichen(symbol: String, vorher: WidgetKarte?, stand: String, jetzt: Long): WidgetKarte? {
    val kennung = SecInsider.kennung(settingsFlow.value.secKontakt)
        ?: return WidgetKartenBauAbschnitte.warnzeichenHinweis(symbol, S.widgetWarnOhneKennung, 0L)
    runCatching { secOhneNetz() }
    val quote = runCatching { market.snapshot(listOf(symbol))[symbol] }.getOrNull()
    if (!istUsAktie(symbol, quote?.nativeCurrency)) return WidgetKartenBauAbschnitte.warnzeichenHinweis(symbol, S.widgetWarnNurUs, jetzt)
    val cik = sec.value?.geschaefte?.firstOrNull { it.k.equals(symbol, true) }?.c?.ifBlank { null }
    val erg = runCatching { AchtKAbruf.laden(symbol, kennung, cik, LocalDate.now(ZoneOffset.UTC)) }.getOrNull()
        ?: return beiFehler(vorher, WidgetKartenBauAbschnitte.warnzeichenHinweis(symbol, S.widgetWarnFehler, jetzt))
    return widgetWarnzeichen(symbol, erg.warnzeichen, stand, jetzt)
}

// ------------------------------------------------------------ Presidential documents

internal fun widgetPraesidial(liste: List<Praesidialdokumente.Dokument>, stand: String, am: Long): WidgetKarte =
    WidgetKartenBauAbschnitte.praesidial(liste.map { WidgetKartenBauAbschnitte.Dok(it.titel, S.pdArt(it.art.name), tagMs(it.tag)) }, stand, am)

// Federal Register, one fetch with the documents of the last twelve months (six hours in memory), like the list in Copytrading.
internal suspend fun quellePraesidial(vorher: WidgetKarte?, stand: String, jetzt: Long): WidgetKarte? {
    val ab = Uhr.heute().minusYears(1).toString()
    val liste = runCatching { Praesidialdokumente.laden(ab, jetzt) }.getOrNull() ?: return beiFehler(vorher, widgetPraesidial(emptyList(), stand, jetzt))
    return widgetPraesidial(liste, stand, jetzt)
}
