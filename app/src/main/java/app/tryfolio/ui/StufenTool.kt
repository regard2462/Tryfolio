package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.engine.AnalystenStufen
import app.tryfolio.engine.Analystenbilanz
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.horizontalMouseScroll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// Cache of the verdicts per stock: one hour for portfolio, watchlist and searched securities, twelve hours for
// the large securities of the index lists.
internal object StufenUrteile {
    val karte = HashMap<String, Pair<Long, List<Analystenbilanz.Urteil>>>()
    const val FRIST_MS = 60 * 60_000L
    const val FRIST_GROSS_MS = 12 * 60 * 60_000L

    // Pause before every fetch
    const val PAUSE_MS = 300L

    // Large US securities from the catalog (Dow Jones and Nasdaq 100); Yahoo carries verdicts only for US stocks.
    val INDIZES = setOf("DJIA", "NDX")

    // Specifically searched securities, most recent first, until the program ends
    val gezielt = mutableStateListOf<String>()

    // Names of searched securities that the catalog does not know
    val namen = HashMap<String, String>()

    // A Frankfurt listing (NVD.DE) carries the name of the primary listing, not its ticker
    // One name in all tabs: first the catalog name (also via the primary listing), then the remembered position name
    fun name(symbol: String): String = Symbols.find(symbol)?.name?.ifBlank { null }
        ?: app.tryfolio.market.Gleichwerte.familien.value[symbol].orEmpty().firstNotNullOfOrNull { Symbols.find(it)?.name?.ifBlank { null } }
        ?: namen[symbol]
        ?: app.tryfolio.market.Gleichwerte.familien.value[symbol].orEmpty().firstNotNullOfOrNull { namen[it] } ?: symbol

    fun isSameAs(a: String, b: String): Boolean = b in app.tryfolio.market.Gleichwerte.familien.value[a].orEmpty()
}

// Upgrades and downgrades grouped per company (0.78): one row per company, expanded the individual ratings.
// Securities: searched ones, portfolio, watchlist and the large US securities of the index lists, together at most
// AnalystenStufen.OBERGRENZE. The fetches run one after another with a pause; the period only filters what the fetch per
// security delivers anyway.
@Composable
internal fun RatingChangesPage(state: AppState, onOpen: (String) -> Unit, mitTitel: Boolean = true) {
    val konto by state.account.collectAsState()
    val depot = remember(konto.positions) {
        konto.positions.filter { !it.isDerivative }.map { it.symbol }.distinct().filter { Symbols.typeOf(it) == AssetType.STOCK }
    }
    val watchlist = remember(konto.watchlist) { konto.watchlist.filter { Symbols.typeOf(it) == AssetType.STOCK } }
    // Names of the held securities that the catalog does not know (Frankfurt listings)
    remember(konto.positions) { konto.positions.forEach { p -> if (!p.isDerivative && p.name.isNotBlank()) StufenUrteile.namen.putIfAbsent(p.symbol, p.name) }; true }
    val grosse by produceState<List<String>?>(null) {
        value = withContext(Dispatchers.Default) {
            runCatching { Catalog.get().aktien.filter { a -> a.x.any { it in StufenUrteile.INDIZES } }.map { it.s } }.getOrDefault(emptyList())
        }
    }
    val gezielt = StufenUrteile.gezielt.toList()
    val symbole = remember(depot, watchlist, grosse, gezielt) {
        grosse?.let { AnalystenStufen.selectionOf(gezielt, depot, watchlist, it) }
    }
    val jetzt = remember { System.currentTimeMillis() }
    val geladen = remember { HashMap<String, List<Analystenbilanz.Urteil>>() }
    var stand by remember { mutableIntStateOf(0) }
    var fertig by remember { mutableIntStateOf(0) }
    var abgebrochen by remember { mutableStateOf(false) }
    LaunchedEffect(symbole) {
        val liste = symbole ?: return@LaunchedEffect
        fertig = 0
        abgebrochen = false
        geladen.keys.retainAll(liste.toSet())
        stand++
        val kurz = (gezielt + depot + watchlist).toSet()
        var fehler = 0
        for (s in liste) {
            val alt = StufenUrteile.karte[s]
            val frist = if (s in kurz) StufenUrteile.FRIST_MS else StufenUrteile.FRIST_GROSS_MS
            var urteile = alt?.takeIf { System.currentTimeMillis() - it.first < frist }?.second
            if (urteile == null) {
                delay(StufenUrteile.PAUSE_MS)
                val neu = try { state.market.analystSituation(s)?.urteile } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (neu != null) {
                    StufenUrteile.karte[s] = System.currentTimeMillis() to neu
                    fehler = 0
                } else fehler++
                // Without a response the older state stays
                urteile = neu ?: alt?.second
            }
            if (urteile != null) {
                geladen[s] = urteile
                stand++
            }
            if (fehler >= AnalystenStufen.FEHLER_MAX) { abgebrochen = true; break }
            fertig++
        }
    }

    var tage by rememberSaveable { mutableIntStateOf(AnalystenStufen.ZEITRAUM_VORGABE) }
    var kreisName by rememberSaveable { mutableStateOf(AnalystenStufen.Kreis.ALLE.name) }
    val kreis = AnalystenStufen.Kreis.valueOf(kreisName)
    var offen by rememberSaveable { mutableStateOf(setOf<String>()) }
    // The list does not jump: while loading a snapshot stays, new entries come with a tap
    val ladeLauf = symbole == null || (!abgebrochen && fertig < (symbole?.size ?: 0))
    var gezeigt by remember { mutableIntStateOf(-1) }
    var schnapp by remember { mutableStateOf<Map<String, List<Analystenbilanz.Urteil>>>(emptyMap()) }
    LaunchedEffect(fertig, ladeLauf, stand) {
        if (((gezeigt < 0 && fertig >= 15) || !ladeLauf) && gezeigt != stand) { schnapp = HashMap(geladen); gezeigt = stand }
    }
    // Selected search hit: the list shows only this stock (its verdicts as soon as they are there), with a button to undo
    var fokus by rememberSaveable { mutableStateOf("") }
    val gruppen = remember(gezeigt, tage, kreis, depot, watchlist, gezielt, fokus, if (fokus.isNotEmpty()) stand else 0) {
        if (fokus.isNotEmpty()) {
            AnalystenStufen.bundle(
                hashMapOf<String, List<Analystenbilanz.Urteil>>().also { m -> geladen[fokus]?.let { m[fokus] = it } }, jetzt, tage,
                AnalystenStufen.allowed(AnalystenStufen.Kreis.ALLE, depot, watchlist), listOf(fokus),
            ).filter { it.symbol == fokus }
        } else AnalystenStufen.bundle(HashMap(schnapp), jetzt, tage, AnalystenStufen.allowed(kreis, depot, watchlist), emptyList(), StufenUrteile::isSameAs) { Symbols.find(it) != null }
    }
    val zaehler = remember(gruppen) { AnalystenStufen.upDownCounts(gruppen) }

    // Search: hits from the catalog immediately, those from Yahoo after a short wait in addition
    var suche by rememberSaveable { mutableStateOf("") }
    var online by remember { mutableStateOf<List<MarketApi.SearchHit>>(emptyList()) }
    LaunchedEffect(suche) {
        val q = suche.trim()
        online = emptyList()
        if (q.length < 2) return@LaunchedEffect
        delay(300)
        online = try { state.market.searchYahoo(q) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }
    val treffer = remember(suche, online) {
        val q = suche.trim()
        if (q.length < 2) emptyList()
        else (Symbols.search(q).filter { it.type == AssetType.STOCK }.take(6).map { Triple(it.symbol, it.name.ifBlank { it.symbol }, it.symbol) } +
            online.filter { it.type == "EQUITY" }.map { h ->
                Triple(h.symbol, h.name.ifBlank { h.symbol }, listOf(h.symbol, h.exchange).filter { it.isNotBlank() }.joinToString("  "))
            }).distinctBy { it.first }.take(10)
    }

    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val gesamt = symbole?.size ?: 0
    val laedt = symbole == null || (!abgebrochen && fertig < gesamt)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "kopf", contentType = "kopf") {
            Column {
                // In the bundle the title is in the pill row
                if (mitTitel) Text(S.ptTitle(PortfolioTool.STUFEN.name), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
                Text(S.ptSubtitle(PortfolioTool.STUFEN.name), style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
                Spacer(Modifier.height(8.dp))
                ChipStrip {
                    AnalystenStufen.ZEITRAEUME.forEach { t ->
                        Chip(if (t == 365) S.su("jahr") else S.su("tage", listOf(t.toString())), active = t == tage) { tage = t }
                    }
                }
                Spacer(Modifier.height(8.dp))
                ChipStrip {
                    AnalystenStufen.Kreis.entries.forEach { k ->
                        Chip(S.su(k.name.lowercase()), active = k == kreis) { kreisName = k.name }
                    }
                }
                OutlinedTextField(
                    value = suche, onValueChange = { suche = it.take(40) }, singleLine = true, placeholder = { Text(S.su("suche")) },
                    shape = RoundedCornerShape(Radius.field), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                )
                if (fokus.isNotEmpty()) ChipStrip {
                    Chip(app.tryfolio.i18n.Runde8cTexte.t("stufen.nur", StufenUrteile.name(fokus)), active = true) { fokus = "" }
                }
            }
        }
        itemsIndexed(treffer, key = { _, it -> "t-" + it.first }, contentType = { _, _ -> "treffer" }) { zi, (symbol, name, unter) ->
            WithDivider(zi > 0) { Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).rowClick(role = Role.Button) {
                    StufenUrteile.namen[symbol] = name
                    StufenUrteile.gezielt.remove(symbol)
                    StufenUrteile.gezielt.add(0, symbol)
                    while (StufenUrteile.gezielt.size > AnalystenStufen.GEZIELT_MAX) StufenUrteile.gezielt.removeAt(StufenUrteile.gezielt.size - 1)
                    kreisName = AnalystenStufen.Kreis.ALLE.name
                    fokus = symbol
                    suche = ""
                }.heightIn(min = 48.dp).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(unter, style = MaterialTheme.typography.bodySmall, color = grau)
            } }
        }
        item(key = "stand", contentType = "stand") {
            Column {
                // The counters only appear after loading; before that they jump with every batch of new verdicts
                if (zaehler.first + zaehler.second > 0 && !ladeLauf) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ChangeValue(1.0, Fmt.num(zaehler.first.toDouble(), 0), style = MaterialTheme.typography.titleSmall, nullAusText = false)
                        ChangeValue(-1.0, Fmt.num(zaehler.second.toDouble(), 0), style = MaterialTheme.typography.titleSmall, nullAusText = false)
                    }
                }
                val zeile = when {
                    // Without stocks in scope the empty state says so instead of denying verdicts
                    kreis == AnalystenStufen.Kreis.DEPOT && depot.isEmpty() -> app.tryfolio.i18n.Runde8cTexte.t("stufen.keinDepot")
                    kreis == AnalystenStufen.Kreis.WATCHLIST && watchlist.isEmpty() -> app.tryfolio.i18n.Runde8cTexte.t("stufen.keineWatch")
                    abgebrochen -> S.su("abbruch", listOf(fertig.toString(), gesamt.toString()))
                    symbole == null -> S.slLaedt
                    laedt -> S.su("laedt", listOf(fertig.toString(), gesamt.toString()))
                    gruppen.isEmpty() -> S.su("leer")
                    else -> null
                }
                zeile?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
                if (laedt && gezeigt >= 0 && stand > gezeigt) Text(
                    app.tryfolio.i18n.Runde6Texte.t("stufen.neu"), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
                    modifier = Modifier.clickable { schnapp = HashMap(geladen); gezeigt = stand }.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
        gruppen.forEachIndexed { i, g ->
            val auf = g.symbol in offen && g.eintraege.isNotEmpty()
            item(key = "g-" + g.symbol, contentType = "gruppe") {
                Column {
                    if (i > 0) SeparatorLine()
                    GroupRow(g, StufenUrteile.name(g.symbol), auf) {
                        if (g.eintraege.isEmpty()) onOpen(g.symbol)
                        else offen = if (g.symbol in offen) offen - g.symbol else offen + g.symbol
                    }
                }
            }
            if (auf) itemsIndexed(g.eintraege, key = { n, _ -> "e-" + g.symbol + "-" + n }, contentType = { _, _ -> "stufe" }) { _, e ->
                RatingChangeRow(e) { onOpen(e.symbol) }
            }
        }
        // Origin of the verdicts: data provider
        item(key = "quelle", contentType = "quelle") {
            DotSeparatedText(
                app.tryfolio.engine.AnalystenNennung.zeile(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, 0, false, 0L) { Fmt.date(it) },
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
            DisclosureRow(0L)
        }
    }
}

@Composable
private fun ChipStrip(inhalt: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { inhalt() }
}

private fun priceTarget(v: Double) = Fmt.price(v, "$")

// Row of a company: name, number of upgrades and downgrades, below it the most recent date and price target.
@Composable
private fun GroupRow(g: AnalystenStufen.Gruppe, name: String, offen: Boolean, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val leer = g.eintraege.isEmpty()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp)
            .rowClick(role = Role.Button, onClickLabel = if (leer) null else if (offen) S.less else S.more, onClick = onClick)
            .heightIn(min = 48.dp).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (g.hoch > 0) {
                Spacer(Modifier.width(12.dp))
                ChangeValue(1.0, Fmt.num(g.hoch.toDouble(), 0), style = MaterialTheme.typography.titleSmall, nullAusText = false)
            }
            if (g.runter > 0) {
                Spacer(Modifier.width(12.dp))
                ChangeValue(-1.0, Fmt.num(g.runter.toDouble(), 0), style = MaterialTheme.typography.titleSmall, nullAusText = false)
            }
            if (!leer) {
                Spacer(Modifier.width(10.dp))
                ExpandArrow(offen)
            }
        }
        if (leer) {
            Text(S.su("ohne"), style = MaterialTheme.typography.bodySmall, color = grau)
        } else {
            Text(Fmt.date(g.juengste), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
            // Average with the number of firms it is based on
            if (g.zielZahl > 0) {
                Text(
                    if (g.zielZahl > 1) S.su("zielMittel", listOf(priceTarget(g.zielMittel))) + " " + app.tryfolio.i18n.Runde2Texte.t("an.q.aus", g.zielZahl.toString())
                    else S.anPriceTarget(priceTarget(g.zielMittel)),
                    style = MaterialTheme.typography.bodySmall, color = grau,
                )
            }
        }
    }
}

// A rating change in the expanded area: firm and date, old and new rating with triangle, price target on its own line.
// A tap opens the security page.
@Composable
private fun RatingChangeRow(e: AnalystenStufen.Eintrag, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    fun note(g: String) = Analystenbilanz.levelOf(g)?.let { S.anLevel(it) } ?: g.ifBlank { "–" }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).rowClick(onClick = onClick).padding(start = 12.dp, top = 6.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Text(e.haus, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(Fmt.date(e.zeit), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
        }
        val stufen = if (e.von.isBlank() || e.aktion == "init") S.stErst + ": " + note(e.nach) else note(e.von) + " → " + note(e.nach)
        Row(verticalAlignment = Alignment.CenterVertically) {
            DirectionTriangle(e.richtung.toDouble(), width = 9.dp)
            Spacer(Modifier.width(6.dp))
            Text(stufen, style = MaterialTheme.typography.bodyMedium)
        }
        if (e.ziel > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(S.su("ziel"), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text(
                    if (e.zielVorher > 0 && e.zielVorher != e.ziel) priceTarget(e.zielVorher) + " → " + priceTarget(e.ziel) else priceTarget(e.ziel),
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}
