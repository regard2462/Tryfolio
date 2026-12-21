package app.tryfolio

import app.tryfolio.data.Range
import app.tryfolio.data.WidgetKarte
import app.tryfolio.data.WidgetKartenBau
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.engine.Branchentrends
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.IndexBeitrag
import app.tryfolio.engine.InsiderTrend
import app.tryfolio.engine.IvHistorie
import app.tryfolio.engine.KongressKennzahlen
import app.tryfolio.engine.OptionsVola
import app.tryfolio.engine.Optionsanalyse
import app.tryfolio.engine.Signale
import app.tryfolio.engine.Themenkoerbe
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.heatmapQuelleTitel
import app.tryfolio.ui.istUsAktie
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Data of the widgets of 0.78 (theme baskets, contribution to the index, sectors, Congress flow, signals and volatility of a security).
// Same calculation as the app's sections, only without UI; time limits and store are in WidgetKartenQuellen.kt.

// The security of a widget without a chosen security: the default of the single-security widgets (first watchlist, otherwise largest position).
internal fun AppState.widgetWertOderStandard(variante: String?): String? =
    variante?.takeIf { it.isNotBlank() } ?: widgetEinzelStandard().takeIf { it.isNotBlank() }

// Theme baskets: the change of the day from the batch query, per basket the median and the number of rising securities.
internal suspend fun AppState.quelleThemen(stand: String, jetzt: Long): WidgetKarte? {
    val kurse = market.snapshot(Themenkoerbe.ALLE_SYMBOLE)
    val aenderung = kurse.mapNotNull { (s, q) -> q.takeIf { it.prevClose > 0 && it.price > 0 }?.let { s to it.sitzungPct } }.toMap()
    if (aenderung.isEmpty()) return null
    val koerbe = Themenkoerbe.KOERBE.mapIndexedNotNull { i, k ->
        val e = Themenkoerbe.auswerten(k, aenderung)
        e.median?.let { WidgetKartenBau.Korb(S.korbName(i), it, e.anzahlSteigend, e.anzahl) }
    }
    return if (koerbe.isEmpty()) null else WidgetKartenBau.themen(koerbe, stand, jetzt)
}

// Contribution to the index: the same heatmap as on the page (daily change, weight by market capitalization), the drivers up and down.
internal suspend fun AppState.quelleIndexBeweger(variante: String?, stand: String, jetzt: Long): WidgetKarte? {
    val quelle = variante ?: HeatmapQuelle.MARKT
    val werte = heatmap(quelle).takeIf { it.isNotEmpty() } ?: return null
    // On a cold start the batch fetch sometimes brings only the portfolio's prices; do not compute an index from few securities
    val erwartet = if (quelle == HeatmapQuelle.MARKT) MARKT_KACHELN else Catalog.get().aktien.count { quelle in it.x }
    if (werte.count { it.aenderung != null } < erwartet * 0.6) return null
    val e = IndexBeitrag.berechnen(werte.map { IndexBeitrag.Eingabe(it.symbol, it.name, it.gewicht, it.aenderung) }) ?: return null
    // Instead of a numeric symbol the name is shown (for a long name its first word); without a name the symbol
    fun treiber(l: List<IndexBeitrag.Beitrag>) = l.map {
        val kandidaten = HeatmapBeschriftung.kandidaten(it.symbol, it.name)
        WidgetKartenBau.Treiber(kandidaten.firstOrNull() ?: it.symbol, it.symbol, it.punkte, kandidaten.getOrNull(1).orEmpty())
    }
    return WidgetKartenBau.indexBeweger(heatmapQuelleTitel(quelle), quelle, e.gesamt, treiber(e.hoch), treiber(e.runter), stand, jetzt)
}

// Sectors: the daily change of the sector ETFs from the closing prices of the Trends tab (stored for 15 minutes).
internal suspend fun AppState.quelleSektoren(stand: String, jetzt: Long): WidgetKarte? {
    val kurse = branchenKurse().takeIf { it.isNotEmpty() } ?: return null
    val deutsch = settingsFlow.value.sprache.code == "de"
    val l = Branchentrends.BRANCHEN.mapNotNull { b ->
        kurse[b.symbol]?.let { Branchentrends.veraenderung(it, 1) }?.let { WidgetKartenBau.Sektor(if (deutsch) b.de else b.en, it) }
    }
    return if (l.isEmpty()) null else WidgetKartenBau.sektoren(l, stand, jetzt)
}

// Congress flow: purchases and sales of the last 90 days per sector, as on the page (the trades are in memory for six hours).
internal suspend fun AppState.quelleKongressFlow(stand: String, jetzt: Long): WidgetKarte? {
    val handel = kongressHandel().takeIf { it.isNotEmpty() } ?: return null
    val fluss = withContext(Dispatchers.Default) {
        Catalog.get()
        KongressKennzahlen.fluss(handel, jetzt, sektor = { k ->
            Catalog.industryOf(k)?.let { S.industryShort(it) } ?: Symbols.find(k)?.sector?.takeIf { it.isNotBlank() }?.let { S.sectorName(it) }
        })
    }
    if (fluss.sektoren.isEmpty()) return null
    return WidgetKartenBau.kongressFlow(
        fluss.sektoren.map { WidgetKartenBau.FlussSektor(it.name, it.seite.kaufSumme, it.seite.verkaufSumme, it.seite.kaeufe, it.seite.verkaeufe) }, stand, jetzt,
    )
}

// A card without rows does not replace an existing one with rows: an error during the fetch shall not empty it.
private fun leerOderAlt(vorher: WidgetKarte?, leer: WidgetKarte): WidgetKarte? = if (vorher == null || vorher.zeilen.isEmpty()) leer else null

// Signals of a security: the same rows as the box of the security page (insiders 90 days, Congress 90 days, upgrades and
// downgrades 30 days, conspicuous options). Insiders from the states on the device, the rest from cached fetches.
internal suspend fun AppState.quelleSignale(symbol: String, vorher: WidgetKarte?, stand: String, jetzt: Long): WidgetKarte? {
    runCatching { secOhneNetz() }
    runCatching { bafinLaden(netz = false) }
    val isin = isinFor(symbol)
    if (isin.length == 12) {
        app.tryfolio.market.EuInsider.landFuerIsin(isin)?.let { runCatching { euLaden(it, netz = false) } }
    }
    val quote = market.snapshot(listOf(symbol))[symbol]
    val usWert = istUsAktie(symbol, quote?.nativeCurrency)
    // Insiders and Congress with the calculation and the window of the security page
    val insider: InsiderTrend.Ergebnis? = app.tryfolio.ui.signalInsider(sec.value, bafin.value, euInsider.value, weltInsider.value, symbol, isin)
    val kongress = if (!usWert) null else runCatching { app.tryfolio.ui.signalKongress(this, symbol) }.getOrNull()
    val land = runCatching { profileFor(symbol) }.getOrNull()?.country
    val stufen = runCatching { analystenDaten(symbol, land) }.getOrNull()?.let { Signale.stufungen(it.verlauf.urteile, jetzt) }
    val optionen = if (!usWert) null else runCatching { market.optionskette(symbol) }.getOrNull()
        ?.let { Signale.optionen(Optionsanalyse.auswerten(it.first, it.second)) }

    val zeilen = widgetSignaleZeilen(insider, kongress, stufen, optionen)
    val karte = WidgetKartenBau.signale(symbol, zeilen, stand, jetzt, quote?.name?.takeIf { it.isNotBlank() } ?: app.tryfolio.market.Symbols.find(symbol)?.name.orEmpty())
    // If a row is missing because a fetch has no response yet, the more complete card stays for up to one day
    if (vorher != null && vorher.sprache == widgetKartenKennung() && zeilen.size < vorher.zeilen.size &&
        jetzt - vorher.am < 86_400_000L) return null
    return if (zeilen.isNotEmpty()) karte else leerOderAlt(vorher, karte)
}

// Rows of the signals box from the four states; the security page and the widget build them with this function.
internal fun widgetSignaleZeilen(
    insider: InsiderTrend.Ergebnis?, kongress: Signale.Kongress?, stufen: Signale.Stufen?, optionen: Signale.Optionen?,
): List<WidgetKartenBau.Signal> {
    val zeilen = ArrayList<WidgetKartenBau.Signal>()
    insider?.takeIf { it.kaeufer + it.verkaeufer > 0 }?.let { i ->
        zeilen += WidgetKartenBau.Signal(S.sgInsider, S.sgInsiderWert(i.kaeufer, i.verkaeufer), i.verkaufBetrag, i.kaufBetrag)
    }
    kongress?.let { k -> zeilen += WidgetKartenBau.Signal(S.sgKongress, S.sgKaeufeVerkaeufe(k.kaeufe, k.verkaeufe), k.verkaeufe.toDouble(), k.kaeufe.toDouble()) }
    stufen?.let { s -> zeilen += WidgetKartenBau.Signal(S.sgStufungen, S.sgHochAb(s.hoch, s.ab), s.ab.toDouble(), s.hoch.toDouble()) }
    optionen?.let { o ->
        zeilen += WidgetKartenBau.Signal(S.sgOptionen, S.sgOptionenWert(o.anzahl, o.calls, o.puts), o.puts.toDouble(), o.calls.toDouble())
    }
    return zeilen
}

// The security page has computed the signals of a security: if there is a signals widget for it on the home screen, it shows
// the same state as the page (otherwise an older options state would be there for up to six hours).
internal suspend fun AppState.widgetSignaleAblegen(symbol: String, zeilen: List<WidgetKartenBau.Signal>) {
    if (zeilen.isEmpty()) return
    val schluessel = app.tryfolio.plattform.Widgets.kartenSchluessel()
    val art = app.tryfolio.data.WidgetKarten.SIGNALE
    val key = schluessel.firstOrNull { it.equals(WidgetVorgabe.kartenSchluessel(art, symbol), true) }
        ?: art.takeIf { art in schluessel && widgetWertOderStandard(null).equals(symbol, true) }
        ?: return
    val jetzt = System.currentTimeMillis()
    val name = market.snapshot(listOf(symbol))[symbol]?.name?.takeIf { it.isNotBlank() } ?: Symbols.find(symbol)?.name.orEmpty()
    widgetKarteAblegen(key, WidgetKartenBau.signale(symbol, zeilen, S.widgetStand(Fmt.time(jetzt)), jetzt, name))
    widgetsSchieben()
}

// Volatility of a security: IV30 against realized volatility, ratio and IV rank as in the options card. The IV is
// recorded there as here in the daily values on the device.
internal suspend fun AppState.quelleVolatilitaet(symbol: String, vorher: WidgetKarte?, stand: String, jetzt: Long): WidgetKarte? {
    val name = app.tryfolio.market.Symbols.find(symbol)?.name.orEmpty()
    val leer = WidgetKartenBau.volatilitaet(symbol, null, null, null, null, stand, jetzt, name)
    val kette = runCatching { market.optionskette(symbol) }.getOrNull() ?: return leerOderAlt(vorher, leer)
    val jetztS = jetzt / 1000
    val schluesse = runCatching { candles(symbol, Range.Y1).map { it.close } }.getOrDefault(emptyList())
    val v = OptionsVola.berechnen(kette.first, kette.second, schluesse, jetztS) ?: return leerOderAlt(vorher, leer)
    var rang: Double? = null
    v.iv30?.let { iv ->
        val alt = market.ivVerlauf(symbol)
        val neu = IvHistorie.merken(alt, (jetztS / 86_400L).toInt(), iv)
        if (neu != alt) market.ivMerken(symbol, neu)
        rang = IvHistorie.lage(IvHistorie.lesen(neu), iv)?.rang
    }
    if (v.iv30 == null && v.rv30 == null) return leerOderAlt(vorher, leer)
    return WidgetKartenBau.volatilitaet(symbol, v.iv30, v.rv30, v.verhaeltnis, rang, stand, jetzt, name)
}

// Option writer: the tool in Analytics, as soon as it has computed its values, stores the best ones here (only if an
// option writer widget is on the home screen). The widget shows the state last computed in the app.
internal suspend fun AppState.widgetStillhalterMerken(werte: List<WidgetKartenBau.Stillhalt>) {
    if (werte.isEmpty() || app.tryfolio.data.WidgetKarten.STILLHALTER !in app.tryfolio.plattform.Widgets.arten()) return
    widgetStillhaltMerken(werte)
    val jetzt = System.currentTimeMillis()
    val karte = WidgetKartenBau.stillhalter(werte, S.widgetStand(Fmt.time(jetzt)), jetzt)
    widgetKarteAblegen(app.tryfolio.data.WidgetKarten.STILLHALTER, karte)
    widgetsSchieben()
}
