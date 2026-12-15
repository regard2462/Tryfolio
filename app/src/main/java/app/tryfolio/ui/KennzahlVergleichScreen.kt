package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalScrollMaus
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.rechnungslegung
import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote
import app.tryfolio.LangeGesamtreihe
import app.tryfolio.Gesamtreihen
import app.tryfolio.engine.Gesamtrendite
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.Kaufkraft
import app.tryfolio.i18n.Historie0112Texte
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.tryfolio.engine.Kapitalkennzahlen
import app.tryfolio.engine.Kennzahlvergleich
import app.tryfolio.engine.Kennzahlvergleich.Zeile
import app.tryfolio.engine.Paare
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Rechnungslegung
import app.tryfolio.engine.Risikokennzahlen
import app.tryfolio.i18n.Quelle086Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Hoechstens so viele Aktien nebeneinander.
private const val KV_MAX = 5

// Kennzahlen einer Aktie aus Profil und Kurs; Prozentwerte von Yahoo stehen schon in Prozent (MarketApi).
private fun kvWerte(p: MarketApi.Profile, q: Quote?, k: Kapitalkennzahlen.Ergebnis?, r: Risikokennzahlen.Ergebnis?): Kennzahlvergleich.Werte {
    val o = Kennzahlvergleich::oderNull
    return Kennzahlvergleich.Werte(
        kgv = o(p.trailingPe) ?: q?.peRatio?.let(o),
        kgvErwartet = o(p.forwardPe) ?: KgvSchaetzungAnzeige.fuer(p, q)?.kgv?.takeIf { it > 0 },
        kgvErwartetGeschaetzt = o(p.forwardPe) == null && KgvSchaetzungAnzeige.fuer(p, q) != null,
        kuv = o(p.priceToSales),
        kbv = o(p.priceToBook),
        evEbitda = o(p.evToEbitda),
        bruttomarge = o(p.grossMargin),
        operativeMarge = o(p.operatingMargin),
        umsatzwachstum = o(p.revenueGrowth),
        verschuldung = o(p.debtToEquity),
        // Keine Dividende ist eine echte Angabe
        dividende = p.dividendYield,
        kursziel = Kennzahlvergleich.abstandKursziel(q?.nativePrice?.takeIf { it > 0 } ?: p.currentPrice, p.targetPrice),
        kursCashflow = k?.kursCashflow,
        roic = k?.roic,
        ownerEarnings = k?.ownerRendite,
        zinsdeckung = k?.zinsdeckung,
        beta = o(p.beta),
        volatilitaet = r?.volatilitaet,
        maxRueckgang = r?.maxRueckgang,
    )
}

private fun kvText(z: Zeile, v: Double): String = when (z) {
    Zeile.KGV, Zeile.KGV_ERWARTET -> Fmt.num(v, 2) + "×"
    Zeile.KUV, Zeile.KBV, Zeile.EV_EBITDA, Zeile.KURS_CASHFLOW, Zeile.ZINSDECKUNG -> Fmt.num(v, 1) + "×"
    Zeile.VERSCHULDUNG -> Fmt.num(v, 2)
    Zeile.BETA -> Fmt.num(v, 2)
    Zeile.KURSZIEL, Zeile.UMSATZWACHSTUM, Zeile.OWNER_EARNINGS, Zeile.MAX_RUECKGANG -> Fmt.signedPct(v, 1)
    else -> Fmt.pct(v, 1)
}

// Bezeichnung einer Zeile: die vorhandenen Namen fuer KGV, erwartetes KGV und Dividendenrendite, damit deren
// Erklaerung (S.kennzahlErklaerung) dieselbe ist wie bei den Kennzahlen der Wertpapierseite.
// Hoehe einer Tabellenzeile, auch fuer zweizeilige Begriffe.
private val KV_ZEILE = 36.dp

// Zeilen aus den Jahresabschluessen; sie haben erst einen Wert, sobald die Abschluesse geladen sind
private val KV_BILANZ = setOf(Zeile.KURS_CASHFLOW, Zeile.ROIC, Zeile.OWNER_EARNINGS, Zeile.ZINSDECKUNG)

// Zeilen aus den Tageskursen des letzten Jahres
private val KV_KURSE = setOf(Zeile.VOLATILITAET, Zeile.MAX_RUECKGANG)

private fun kvLabel(z: Zeile): String = when (z) {
    Zeile.KGV_ERWARTET -> S.forwardPe
    Zeile.DIVIDENDE -> S.dividendYield
    else -> S.kvZeile(z.name)
}

// Name, unter dem S.kennzahlErklaerung die Zeile erklaert; dieselbe Quelle wie auf der Wertpapierseite.
private fun kvErklaerLabel(z: Zeile): String = when (z) {
    Zeile.KGV -> S.peRatio
    Zeile.KUV -> S.bkKuv
    Zeile.KBV -> S.priceToBook
    Zeile.EV_EBITDA -> S.bkEvEbitda
    Zeile.BRUTTOMARGE -> S.grossMargin
    Zeile.OPERATIVE_MARGE -> S.operatingMargin
    Zeile.UMSATZWACHSTUM -> S.revenueGrowth
    Zeile.VERSCHULDUNG -> S.bkVerschuldung
    Zeile.KURS_CASHFLOW -> S.bkKursCashflow
    Zeile.ROIC -> S.bkRoic
    Zeile.OWNER_EARNINGS -> S.bkOwnerEarnings
    Zeile.ZINSDECKUNG -> S.bkZinsdeckung
    else -> kvLabel(z)
}

// Fundamentalvergleich von 2 bis 5 Aktien als Tabelle: Zeilen sind die Kennzahlen, Spalten die Aktien. Der beste Wert
// jeder Zeile ist hervorgehoben, ein Tipp auf eine Kennzahl erklaert sie. Vorschlaege aus Yahoo (aehnliche Werte) und
// aus derselben Branche des Katalogs, dazu freie Auswahl ueber die Suche.
@Composable
fun KennzahlVergleichScreen(state: AppState, symbol: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var gewaehltText by rememberSaveable(symbol) { mutableStateOf(symbol) }
    val gewaehlt = gewaehltText.split(',').filter { it.isNotBlank() }
    fun umschalten(s: String) {
        gewaehltText = (if (s in gewaehlt) gewaehlt - s else if (gewaehlt.size >= KV_MAX) gewaehlt else gewaehlt + s).joinToString(",")
    }
    // Namen von Vorschlaegen, die weder im Katalog noch unter den Kursen stehen (Kurs-Abruf des Vorschlags)
    val fremdNamen = remember { mutableStateMapOf<String, String>() }
    fun name(s: String) = Symbols.find(s)?.name ?: quotes[s]?.name?.ifBlank { null } ?: Catalog.get().aktien.firstOrNull { it.s == s }?.n ?: fremdNamen[s] ?: s

    // Profile je Aktie (zwischengespeichert in AppState), Kurse fuer KGV und Kursziel; Jahresabschluesse je Symbol fuer
    // die Kennzahlen aus der Bilanz (nach Symbol gespeichert, deshalb nebenlaufig sicher)
    val profile = remember { mutableStateMapOf<String, MarketApi.Profile?>() }
    val abschluss = remember { mutableStateMapOf<String, List<Qualitaet.Jahr>>() }
    val risiko = remember { mutableStateMapOf<String, Risikokennzahlen.Ergebnis?>() }
    val risikoFertig = remember { mutableStateMapOf<String, Boolean>() }
    // Rechnungslegung je Aktie nach den SEC-Daten (US-Werte mit Kontakt bei der SEC); ohne Angabe unbekannt
    val standards = remember { mutableStateMapOf<String, Rechnungslegung.Standard>() }
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // [0.86] Rueckgang und rollierende 10-Jahres-Rendite aus der langen Gesamtrendite, nominal oder real. Die Verbraucherpreise
    // (FRED darf nicht gespeichert werden) bleiben nur im Speicher der offenen Ansicht.
    var real by rememberSaveable { mutableStateOf(false) }
    val lang = remember { mutableStateMapOf<String, LangeGesamtreihe>() }
    var preiseUsa by remember { mutableStateOf<Kaufkraft.Index?>(null) }
    var preiseEuro by remember { mutableStateOf<Kaufkraft.Index?>(null) }
    var preiseFertig by remember { mutableStateOf(false) }
    LaunchedEffect(real) {
        if (!real || preiseFertig) return@LaunchedEffect
        val us = try { Gesamtreihen.preiseUsa(state) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        val eu = try { Gesamtreihen.preiseEuro(state) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        preiseUsa = us.takeIf { it.size >= 36 }?.let { Kaufkraft.Index(it) }
        preiseEuro = eu.takeIf { it.size >= 36 }?.let { Kaufkraft.Index(it) }
        preiseFertig = true
    }
    LaunchedEffect(gewaehltText) {
        state.market.track(gewaehlt)
        gewaehlt.filter { it !in profile }.forEach { s -> scope.launch { profile[s] = state.profileFor(s) } }
        gewaehlt.filter { it !in lang }.forEach { s ->
            scope.launch {
                lang[s] = try { Gesamtreihen.reihe(state, s) } catch (e: CancellationException) { throw e } catch (_: Exception) { LangeGesamtreihe(emptyList(), null) }
            }
        }
        gewaehlt.filter { it !in risikoFertig }.forEach { s ->
            scope.launch {
                risiko[s] = try { Risikokennzahlen.berechne(state.dailyGesamt(s).map { it.close }) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                risikoFertig[s] = true
            }
        }
        gewaehlt.filter { it !in standards }.forEach { s ->
            scope.launch {
                standards[s] = try { state.rechnungslegung(s) ?: Rechnungslegung.Standard.UNBEKANNT } catch (e: CancellationException) { throw e } catch (_: Exception) { Rechnungslegung.Standard.UNBEKANNT }
            }
        }
        // Ein Fehler beim Abruf zaehlt als „keine Daten“, ein Abbruch bleibt Abbruch
        gewaehlt.filter { it !in abschluss }.forEach { s ->
            scope.launch { abschluss[s] = try { state.jahresabschluesse(s) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() } }
        }
    }

    // Vorschlaege: aehnlich laut Yahoo, dazu die groessten Werte derselben Branche im Katalog
    var aehnlich by remember(symbol) { mutableStateOf<List<String>>(emptyList()) }
    var branche by remember(symbol) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(symbol) {
        val katalog = Catalog.get()
        val ind = katalog.aktien.firstOrNull { it.s == symbol }?.i?.takeIf { it.isNotBlank() }
        // Die Liste der Quelle schlaegt auch Werte anderer Sektoren vor (ein Versicherer zu einem Industriekonzern): nur Werte
        // des eigenen Sektors bleiben; ist der Sektor eines Werts nicht zu ermitteln, bleibt er
        fun sektorKatalog(s: String): String = app.tryfolio.engine.Faktornoten.sektorVon(katalog.aktien.firstOrNull { it.s == s }?.i.orEmpty(), "")
        val eigenSektor = sektorKatalog(symbol).ifBlank {
            app.tryfolio.engine.Faktornoten.sektorVon("", runCatching { state.profileFor(symbol)?.sector }.getOrNull().orEmpty())
        }
        val roh = state.aehnliche(symbol).filter { it != symbol && Symbols.typeOf(it) == AssetType.STOCK }.take(10)
        aehnlich = roh.filter { s ->
            if (eigenSektor.isBlank()) return@filter true
            val fremd = sektorKatalog(s).ifBlank {
                app.tryfolio.engine.Faktornoten.sektorVon("", runCatching { state.profileFor(s)?.sector }.getOrNull().orEmpty())
            }
            fremd.isBlank() || fremd == eigenSektor
        }.take(6)
        // Name statt Kuerzel (BAS.F): fehlt er im Katalog, kommt er mit dem Kurs
        val ohneName = aehnlich.filter { s -> name(s) == s }
        if (ohneName.isNotEmpty()) runCatching { state.market.snapshot(ohneName) }.getOrDefault(emptyMap()).forEach { (s, q) ->
            q.name.takeIf { it.isNotBlank() }?.let { fremdNamen[s] = it }
        }
        if (ind != null) {
            val kandidaten = katalog.aktien.filter { it.i == ind && it.s != symbol }.map { it.s }.take(80)
            val kurse = runCatching { state.market.snapshot(kandidaten) }.getOrDefault(emptyMap())
            branche = kandidaten.sortedByDescending { kurse[it]?.marketCap ?: 0.0 }.filter { it !in aehnlich }.take(6)
        }
        // Beim ersten Oeffnen zwei Vorschlaege vorbelegen, die aus derselben Branche zuerst
        if (gewaehltText == symbol) {
            // Wettbewerber laut Yahoo zuerst, dann die groessten Werte der Branche
            val vorschlag = (aehnlich + branche).distinct().take(2)
            if (vorschlag.isNotEmpty()) gewaehltText = (listOf(symbol) + vorschlag).joinToString(",")
        }
    }

    // Suche nach weiteren Aktien
    var suche by rememberSaveable { mutableStateOf("") }
    var treffer by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(suche) {
        val q = suche.trim()
        val lokal = if (q.length >= 2) Symbols.search(q).filter { it.type == AssetType.STOCK }.map { it.symbol to it.name } else emptyList()
        treffer = lokal.take(8)
        if (q.length < 2) return@LaunchedEffect
        try {
            delay(350)
            val bekannt = lokal.map { it.first }.toSet()
            val fern = state.market.search(q).filter { it.type == "EQUITY" && it.symbol !in bekannt }.map { it.symbol to it.name }
            treffer = (lokal + fern).distinctBy { it.first }.take(10)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    val werte = gewaehlt.map { s -> profile[s]?.let { p -> kvWerte(p, quotes[s], abschluss[s]?.let { kapitalAus(it, p, quotes[s], fx) }, risiko[s]) } }
    var erklaert by remember { mutableStateOf<Zeile?>(null) }
    var erklaertExtra by remember { mutableStateOf<String?>(null) }
    var medianErklaert by remember { mutableStateOf(false) }
    val kennwerte by produceState<Map<String, Gesamtrendite.Kennwerte?>>(emptyMap(), gewaehltText, lang.size, real, preiseUsa, preiseEuro) {
        val stand = lang.toMap()
        value = withContext(Dispatchers.Default) {
            stand.mapValues { (_, l) -> Gesamtrendite.kennwerte(l.kerzen, real, l.waehrung, preiseUsa, preiseEuro) }
        }
    }
    val extras = listOf<Pair<String, (Gesamtrendite.Kennwerte) -> Double?>>(
        "kv.rueckgang" to { k -> k.maxRueckgang },
        "kv.roll.med" to { k -> k.rendite10Median },
        "kv.roll.min" to { k -> k.rendite10Schlecht },
    )
    // Stehen US-GAAP und IFRS nebeneinander, verschiebt Leasing EBITDA und operativen Cashflow: Kennzeichen je Spalte und ein Satz
    val gemischt = Rechnungslegung.gemischt(gewaehlt.mapNotNull { standards[it] })
    // Paare der gewaehlten Aktie mit den groessten Werten derselben Branche: ein Tipp ersetzt die Auswahl durch genau diese beiden
    // Jedes Paar enthaelt die gewaehlte Aktie selbst
    val paare = (branche + aehnlich.filter { it !in branche }).distinct().take(3).map { symbol to it }
    // Platz der Suche in der Liste: Kopf, gewaehlte Aktien, Tabelle, Paare und je eine Zeile Vorschlaege davor (Runde 8b, 979)
    val sucheIndex = 2 + (if (gewaehlt.size >= 2) 1 else 0) + (if (paare.isNotEmpty()) 1 else 0) + listOf(aehnlich, branche).count { it.isNotEmpty() }

    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding().sheetDismiss(dismiss) { !liste.canScrollBackward },
        state = liste,
    ) {
        item { ScreenHeader(S.kvTitel, name(symbol), onBack) }

        // Gewaehlte Aktien zum Entfernen
        item {
            Row(
                Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                gewaehlt.forEach { s -> Chip(name(s) + if (s != symbol) "  ×" else "", active = true) { if (s != symbol) umschalten(s) } }
                // Hinzufuegen: der Knopf springt zur Suche und den Vorschlaegen darunter
                if (gewaehlt.size < KV_MAX) Chip(app.tryfolio.i18n.Runde8bTexte.t("kv.plus"), active = false) { scope.launch { liste.animateScrollToItem(sucheIndex) } }
            }
        }

        // Tabelle
        if (gewaehlt.size >= 2) item {
            val spalte = 100.dp
            val laedtText = "…"
            // Namensspalte so breit wie das laengste einzelne Wort der Zeilennamen: keines bricht mitten im Wort um,
            // auch nicht bei grosser Systemschrift oder Schriftskalierung; darunter nie schmaler als 140 dp (5.93)
            val begriffStil = MaterialTheme.typography.bodySmall
            val messer = rememberTextMeasurer()
            val dichte = LocalDensity.current
            val namenBreite = remember(begriffStil, dichte) {
                val wort = Zeile.entries.maxOf { z -> kvLabel(z).split(' ').maxOf { w -> messer.measure(w, begriffStil).size.width } }
                (with(dichte) { wort.toDp() } + 6.dp).coerceAtLeast(140.dp)
            }
            // Hoehe je Zeile fuer Namen und Werte: so hoch wie der umgebrochene Begriff, damit beide Seiten buendig bleiben (nie abgeschnitten)
            val zeilenHoehen = remember(namenBreite, begriffStil, dichte) {
                val breite = with(dichte) { (namenBreite - 6.dp).roundToPx() }
                val stil = begriffStil.copy(lineHeight = 15.sp)
                (Zeile.entries.map { kvLabel(it) } + extras.map { Historie0112Texte.t(it.first) }).map { t ->
                    maxOf(KV_ZEILE, with(dichte) { messer.measure(t, stil, constraints = androidx.compose.ui.unit.Constraints(maxWidth = breite)).size.height.toDp() } + 4.dp)
                }
            }
            // Kopfhoehe: mindestens 44 dp, waechst mit dem laengsten Namen (Namen brechen um, nie abgeschnitten)
            var kopfHoehe by remember(gewaehlt.size) { mutableStateOf(44.dp) }
            ToolChoice(null, listOf(Historie0112Texte.t("kv.nominal") to false, Historie0112Texte.t("kv.real") to true), real) { real = it }
            // Der Wertbereich scrollt bis zum Bildschirmrand; die Namensspalte bleibt stehen
            Row(Modifier.fillMaxWidth().padding(start = 20.dp).padding(top = 12.dp)) {
                // Begriffe brechen nur an Leerzeichen um; jede Zeile ist links und rechts gleich hoch (5.92)
                Column(Modifier.width(namenBreite)) {
                    Spacer(Modifier.height(kopfHoehe))
                    Zeile.entries.forEachIndexed { zi, z ->
                        Text(
                            kvLabel(z), style = MaterialTheme.typography.bodySmall, lineHeight = 15.sp,
                            color = if (erklaert == z) MaterialTheme.colorScheme.onSurface else grau,
                            modifier = Modifier.height(zeilenHoehen[zi]).textKlick(0.dp, 6.dp) { erklaert = if (erklaert == z) null else z }
                                .wrapContentHeight(Alignment.CenterVertically).padding(end = 6.dp),
                        )
                    }
                    extras.forEachIndexed { ei, (schluessel, _) ->
                        Text(
                            Historie0112Texte.t(schluessel), style = MaterialTheme.typography.bodySmall, lineHeight = 15.sp,
                            color = if (erklaertExtra == schluessel) MaterialTheme.colorScheme.onSurface else grau,
                            modifier = Modifier.height(zeilenHoehen[Zeile.entries.size + ei]).textKlick(0.dp, 6.dp) { erklaertExtra = if (erklaertExtra == schluessel) null else schluessel }
                                .wrapContentHeight(Alignment.CenterVertically).padding(end = 6.dp),
                        )
                    }
                }
                // Reicht die Breite nicht, deutet ein Verlauf mit Pfeil am rechten Rand auf weitere Spalten
                val rollen = rememberScrollState()
                Box(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().horizontalScrollMaus(rollen)) {
                    Row(Modifier.padding(end = 20.dp)) {
                        gewaehlt.forEachIndexed { i, s ->
                            Column(Modifier.width(spalte), horizontalAlignment = Alignment.End) {
                                Column(
                                    Modifier.heightIn(min = kopfHoehe).onSizeChanged { h -> val d = with(dichte) { h.height.toDp() }; if (d > kopfHoehe) kopfHoehe = d }
                                        .textKlick(6.dp, 0.dp) { onOpen(s) }.padding(start = 6.dp, top = 2.dp),
                                    horizontalAlignment = Alignment.End,
                                ) {
                                    // Bei einem Zahlenkuerzel steht nur der Name darunter, nie die Zahl
                                    if (!HeatmapBeschriftung.nurZiffern(s)) Text(s.substringBefore('.'), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
                                        NamenText(name(s), modifier = Modifier.wrapContentWidth(), style = MaterialTheme.typography.labelSmall, color = grau)
                                    }
                                    if (gemischt) standards[s]?.takeIf { it != Rechnungslegung.Standard.UNBEKANNT }?.let { st ->
                                        Text(
                                            Quelle086Texte.standard(istDeutsch(), st), style = MaterialTheme.typography.labelSmall, color = grau,
                                        )
                                    }
                                }
                                Zeile.entries.forEachIndexed { zi, z ->
                                    val v = werte[i]?.wert(z)
                                    val best = z.hervorheben && Kennzahlvergleich.bester(werte.map { it?.wert(z) }, z.richtung) == i
                                    val geschaetzt = z == Zeile.KGV_ERWARTET && v != null && werte[i]?.kgvErwartetGeschaetzt == true
                                    Column(Modifier.height(zeilenHoehen[zi]), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.End) {
                                        Text(
                                            when {
                                                s !in profile || (z in KV_BILANZ && s !in abschluss) || (z in KV_KURSE && risikoFertig[s] != true) -> laedtText
                                                v == null -> "–"
                                                else -> kvText(z, v)
                                            },
                                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End,
                                            fontWeight = if (best) FontWeight.SemiBold else null,
                                            color = if (best) signal.up else MaterialTheme.colorScheme.onSurface,
                                        )
                                        // Schaetzung der App, nicht der Wert des Anbieters
                                        if (geschaetzt) Text(
                                            app.tryfolio.i18n.Bewertung086Texte.t("kz.forwardPe.hint"), style = MaterialTheme.typography.labelSmall, color = grau,
                                            textAlign = TextAlign.End,
                                        )
                                    }
                                }
                                extras.forEachIndexed { ei, (_, wert) ->
                                    val laedt = s !in lang || (real && !preiseFertig) || (s !in kennwerte)
                                    val v = kennwerte[s]?.let(wert)
                                    Text(
                                        when { laedt -> laedtText; v == null -> "–"; else -> Fmt.signedPct(v, 1) },
                                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.height(zeilenHoehen[Zeile.entries.size + ei]).wrapContentHeight(Alignment.CenterVertically),
                                    )
                                }
                            }
                        }
                        // Median der verglichenen Werte je Zeile, ab drei Aktien und drei Werten
                        if (gewaehlt.size >= 3) Column(Modifier.width(spalte), horizontalAlignment = Alignment.End) {
                            Column(Modifier.heightIn(min = kopfHoehe).textKlick(6.dp, 0.dp) { medianErklaert = !medianErklaert }.padding(start = 6.dp, top = 2.dp), horizontalAlignment = Alignment.End) {
                                Text(app.tryfolio.i18n.BranchenPeerTexte.t("med.kopf"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Zeile.entries.forEachIndexed { zi, z ->
                                val m = app.tryfolio.engine.BranchenPeer.median(werte.map { it?.wert(z) }, mindest = 3)
                                Column(Modifier.height(zeilenHoehen[zi]), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.End) {
                                    Text(m?.let { kvText(z, it) } ?: "–", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, color = grau)
                                }
                            }
                            extras.forEachIndexed { ei, (_, wert) ->
                                val m = app.tryfolio.engine.BranchenPeer.median(gewaehlt.map { s -> kennwerte[s]?.let(wert) }, mindest = 3)
                                Text(
                                    m?.let { Fmt.signedPct(it, 1) } ?: "–", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, color = grau,
                                    modifier = Modifier.height(zeilenHoehen[Zeile.entries.size + ei]).wrapContentHeight(Alignment.CenterVertically),
                                )
                            }
                        }
                    }
                }
                if (rollen.canScrollForward) Box(
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(36.dp)
                        .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, MaterialTheme.colorScheme.background))),
                    contentAlignment = Alignment.CenterEnd,
                ) { ChevronRight() }
                }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                erklaert?.let { z ->
                    val label = kvLabel(z)
                    Text(label, style = MaterialTheme.typography.labelLarge)
                    StichpunktText(S.kennzahlErklaerung(kvErklaerLabel(z)).orEmpty(), style = MaterialTheme.typography.bodySmall, color = grau)
                }
                erklaertExtra?.let { k ->
                    Text(Historie0112Texte.t(k), style = MaterialTheme.typography.labelLarge)
                    StichpunktText(Historie0112Texte.t(if (k == "kv.rueckgang") "kv.erkl.rueckgang" else "kv.erkl.roll"), style = MaterialTheme.typography.bodySmall, color = grau)
                }
                if (real) Text(Historie0112Texte.t("kv.real.hinweis"), style = MaterialTheme.typography.labelSmall, color = grau)
                if (gewaehlt.size >= 3 && medianErklaert) {
                    Text(app.tryfolio.i18n.BranchenPeerTexte.t("med.kopf"), style = MaterialTheme.typography.labelLarge)
                    StichpunktText(app.tryfolio.i18n.BranchenPeerTexte.t("med.erkl"), style = MaterialTheme.typography.bodySmall, color = grau)
                }
                if (gemischt) Text(Quelle086Texte.t("ifrs.hinweis"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
                if (gewaehlt.any { it !in profile }) Text(S.kvLaden, style = MaterialTheme.typography.labelSmall, color = grau)
            }
        }

        if (paare.isNotEmpty()) item(key = "paare") {
            SectionHeader(S.vbPaare)
            Row(
                Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                paare.forEach { (a, b) ->
                    Chip(HeatmapBeschriftung.bezeichnung(a, name(a)).orEmpty() + " / " + HeatmapBeschriftung.bezeichnung(b, name(b)).orEmpty(), active = gewaehlt.size == 2 && a in gewaehlt && b in gewaehlt) { gewaehltText = "$a,$b" }
                }
            }
        }

        // Vorschlaege
        listOf(S.kvAehnlich to aehnlich, S.kvBranche to branche).filter { it.second.isNotEmpty() }.forEach { (titel, l) ->
            item(key = "v-$titel") {
                SectionHeader(titel)
                Row(
                    Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    l.forEach { s -> Chip(name(s), active = s in gewaehlt) { umschalten(s) } }
                }
            }
        }

        // Suche
        item {
            SectionHeader(S.kvSuche)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(Radius.field))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (suche.isEmpty()) Text(S.kvSucheHinweis, style = MaterialTheme.typography.bodyLarge, color = grau)
                    BasicTextField(
                        value = suche, onValueChange = { suche = it }, singleLine = true,
                        textStyle = LocalTextStyle.current.merge(MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        itemsIndexed(treffer, key = { _, it -> "t-" + it.first }) { zi, (s, n) ->
            MitTrenner(zi > 0) { Row(
                Modifier.fillMaxWidth().clickable { umschalten(s) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InstrumentLogo(state, s, n, size = 28)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    NamenText(n, style = MaterialTheme.typography.bodyMedium)
                    Text(s, style = MaterialTheme.typography.bodySmall, color = grau)
                }
                if (s in gewaehlt) CheckMark(size = 14.dp)
            } }
        }

        item { AufklappText(S.kvHinweis, Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) }
        if (real) item(key = "fred-quelle") { QuellenAnhang(listOf(fredQuelle("CPIAUCSL"))) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
