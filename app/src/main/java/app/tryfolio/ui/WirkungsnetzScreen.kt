package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Einflussverzeichnis
import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Empfindlichkeit
import app.tryfolio.engine.PolitikWirkung0912
import app.tryfolio.engine.Wirkungsnetz
import app.tryfolio.i18n.S
import app.tryfolio.countryNames
import app.tryfolio.impactHoldings
import app.tryfolio.impactHoldingsWithLookThrough
import app.tryfolio.impactMeasurements
import java.time.LocalDate

// [Grosses Ganzes 0.73] "Was heisst das fuer mich?" (what does this mean for me?): from an influencing factor to countries, sectors and the own
// securities. Without an ID the overview of all factors that hit at least one own security; with an ID (route
// wirkung/<id>) the sheet of one factor. A direction is only shown where it is documented or measured.

private class Netz(val depot: List<Bestand>, val watch: List<Bestand>, val messungen: Map<String, Empfindlichkeit.Ergebnis>, val durchgeschaut: Double? = null)

@Composable
fun ImpactNetworkScreen(state: AppState, id: String?, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit) {
    val basis = remember { Einflussverzeichnis.geladen }
    val heute = remember { LocalDate.now().toEpochDay() }
    var netz by remember { mutableStateOf<Netz?>(null) }
    var namen by remember { mutableStateOf<Map<String, Pair<String, String>>>(emptyMap()) }
    // [0.88, no. 18] Tariffs and posts of the President as additional factors, plus the revenue per country (arrives after the list)
    var politik by remember { mutableStateOf<PolitikStand?>(null) }
    val index = remember(politik) { politik?.let { PolitikWirkung0912.expandGraph(basis, it.ergebnis) } ?: basis }
    LaunchedEffect(Unit) {
        namen = state.countryNames()
        val schnell = state.impactHoldingsWithLookThrough(false)
        val d = schnell.depot
        val w = schnell.watch
        netz = Netz(d, w, emptyMap())
        // The measurements arrive later: the list is already there, the direction is filled in
        val m = state.impactMeasurements(d + w)
        netz = Netz(d, w, m)
        // [0.88 wave 2] Then the look-through with full holdings lists: the network shows the real exposure via ETFs
        val voll = state.impactHoldingsWithLookThrough(true)
        if (voll.durchgeschaut != null) netz = Netz(voll.depot, voll.watch, m + state.impactMeasurements(voll.depot + voll.watch), voll.durchgeschaut)
    }
    LaunchedEffect(netz != null) {
        val n0 = netz ?: return@LaunchedEffect
        politik = runCatching { loadPolitics(state, n0.depot + n0.watch, namen) { politik = it } }.getOrNull() ?: politik
    }
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    val n = netz
    val titel = when {
        id == null -> S.wnTitel
        id.startsWith("land:") -> countryNameOf(namen, id.removePrefix("land:"))
        else -> influenceMagnitudeName(index, id)
    }

    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(titel, if (id == null) null else index.groessen[id]?.stand?.takeIf { it > 0 }?.let { S.abhAsOf(monthAndYear(it)) }, onBack) }
        if (n == null) {
            item { EmptyHint(S.wnLaedt) }
        } else if (id == null) {
            overviewOf(index, n, heute, oeffnen)
        } else {
            sheetFor(index, n, id, heute, namen, onOpen, oeffnen, politik?.umsatz.orEmpty())
        }
        item { NoteInfo(S.wnInfo) }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 40.dp)) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.overviewOf(
    index: Einflussverzeichnis.Index, n: Netz, heute: Long, oeffnen: (String) -> Unit,
) {
    val alle = Wirkungsnetz.overviewOf(index, n.depot, n.watch, n.messungen, heute)
    val treffer = Wirkungsnetz.withHits(alle)
    if (treffer.isEmpty()) item { EmptyHint(S.wnLeer) }
    n.durchgeschaut?.let { d -> item(key = "durchgeschaut") { Text(app.tryfolio.i18n.Welle2Texte.t("w.durch", Fmt.pct(d * 100, 0)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) } }
    // [0.75] Expired factors are missing from the list; that is stated (count, expiry)
    Wirkungsnetz.isHiddenByAge(index, heute)?.let { (zahl, bis) ->
        item(key = "abgelaufen") { WorldRow(S.abhAbgelaufen, zahl.toString(), listOf(S.abhExpiredNote(Fmt.date(bis * 86_400_000L)))) }
    }
    itemsIndexed(treffer, key = { _, it -> "t" + it.groesse.id }) { zi, e ->
        WithDivider(zi > 0) {
            WorldRow(
                influenceMagnitudeName(e.groesse), "",
                listOfNotNull(S.wnAffects(e.depot.size, e.watchlist.size, e.depotAnteil.let { a -> if (a > 0.0 && a * 100 < 0.5) "< " + Fmt.pct(1.0, 0) else Fmt.pct(a * 100, 0) }), e.groesse.chainOf(isGermanUi()).takeIf { it.isNotBlank() }, e.etfAnteil.takeIf { it >= 0.005 }?.let { app.tryfolio.i18n.Welle2Texte.t("w.etf", Fmt.pct(it * 100, 0)) }),
                S.wnType(e.groesse.typ.name), onClick = { oeffnen("wirkung/" + e.groesse.id) },
            )
        }
    }
    val ohne = alle.filter { it.treffer == 0 }
    if (ohne.isNotEmpty()) item(key = "ohne") {
        var offen by rememberSaveable { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth()) {
            IntermediateHeading(S.wnOhneTreffer)
            ListArrow(offen, label = if (offen) null else S.bbAll(ohne.size)) { offen = !offen }
            if (offen) ohne.forEachIndexed { zi, e ->
                WithDivider(zi > 0) { WorldRow(influenceMagnitudeName(e.groesse), "", kennzeichnung = S.wnType(e.groesse.typ.name), onClick = { oeffnen("wirkung/" + e.groesse.id) }) }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.sheetFor(
    index: Einflussverzeichnis.Index, n: Netz, id: String, heute: Long, namen: Map<String, Pair<String, String>>,
    onOpen: (String) -> Unit, oeffnen: (String) -> Unit, umsatz: Map<String, Pair<Int, Map<String, Double>>> = emptyMap(),
) {
    val e = Wirkungsnetz.entryFor(index, id, n.depot, n.watch, n.messungen, heute, umsatz) { a2, de -> namen[a2]?.let { if (de) it.first else it.second } ?: a2 }
    if (e == null) {
        // [0.75] An expired factor says until when it applied, instead of only "offen" (open)
        val bis = Wirkungsnetz.isExpired(index, id, heute)
        item { EmptyHint(if (bis != null) S.abhExpiredNote(Fmt.date(bis * 86_400_000L)) else S.lbOffen) }
        return
    }
    val g = e.groesse
    g.chainOf(isGermanUi()).takeIf { it.isNotBlank() }?.let { k ->
        item { IntermediateHeading(S.wnWirkung); Text(k, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) }
    }
    val zur = S.wnTo(g.typ.name)
    val route = when (g.typ) {
        Einflussverzeichnis.Typ.ENGPASS, Einflussverzeichnis.Typ.SPANNUNG, Einflussverzeichnis.Typ.KLIMA -> "globus/engpaesse"
        Einflussverzeichnis.Typ.DURCHBRUCH -> "maerkte/trends"
        Einflussverzeichnis.Typ.ZINS -> "maerkte/ausblick"
        else -> null
    }
    if (zur.isNotEmpty() && route != null) item { NavRow(zur, "") { oeffnen(route) } }
    // If the factor itself has the same name as the country (Taiwan), it is not listed again under "Laender" (countries)
    val titelName = influenceMagnitudeName(index, id)
    val laenderZeilen = e.laender.filter { a2 -> countryNameOf(namen, a2) != titelName }
    if (laenderZeilen.isNotEmpty() && g.typ != Einflussverzeichnis.Typ.LAND) {
        item { IntermediateHeading(S.wnLaender) }
        itemsIndexed(laenderZeilen, key = { _, it -> "l$it" }) { zi, a2 -> WithDivider(zi > 0) { WorldRow(countryNameOf(namen, a2), "", onClick = { oeffnen("land/$a2") }) } }
    }
    if (e.branchen.isNotEmpty()) {
        item { IntermediateHeading(S.wnBranchen) }
        itemsIndexed(e.branchen, key = { _, it -> "b$it" }) { zi, b -> WithDivider(zi > 0) { WorldRow(S.industryName(b), "") } }
    }
    effects(S.wnDepot, "d", e.depot, onOpen, true)
    effects(S.wnWatchlist, "w", e.watchlist, onOpen, false)
    if (e.depot.isEmpty() && e.watchlist.isEmpty()) item { EmptyHint(S.wnLeer) }
    if (e.belege.isNotEmpty()) {
        item { IntermediateHeading(S.wnBelege) }
        items(e.belege, key = { "q$it" }) { b -> Text(b, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.effects(titel: String, vorsatz: String, liste: List<Wirkungsnetz.Wirkung>, onOpen: (String) -> Unit, mitAnteil: Boolean) {
    if (liste.isEmpty()) return
    item(key = "k$vorsatz") { IntermediateHeading(titel) }
    itemsIndexed(liste, key = { _, it -> vorsatz + it.bestand.wert.symbol }) { zi, w ->
        val richtung = when (w.richtung) { 1 -> S.abhStatement("LAEUFT_MIT"); -1 -> S.abhStatement("LAEUFT_GEGEN"); else -> S.abhBetroffen }
        val politisch = w.kante.groesse.startsWith("politik:")
        val ueber = if (w.gemessen != null || politisch) null else when (w.kante.ziel.art) { Einflussverzeichnis.ZielArt.WERT -> S.wnGenannt; Einflussverzeichnis.ZielArt.PROFIL -> S.wnUeberProfil; Einflussverzeichnis.ZielArt.LAND -> null; else -> S.wnUeberBranche }
        // [0.88, no. 18] For politics and countries the basis is stated: post and date or the revenue in the country
        val grundlage = if (w.gemessen == null && (politisch || w.kante.groesse.startsWith("land:"))) w.kante.evidenceOf(isGermanUi()).takeIf { it.isNotBlank() } else null
        WithDivider(zi > 0) {
            WorldRow(
                w.bestand.name, if (mitAnteil) Fmt.pct(w.bestand.gewicht * 100, 1) else "",
                listOfNotNull(richtung, ueber, grundlage, w.bestand.ueberEtf.takeIf { mitAnteil && it >= 0.0005 }?.let { app.tryfolio.i18n.Welle2Texte.t("w.ueberEtf", Fmt.pct(it * 100, 1)) }).filter { it.isNotBlank() },
                kindAsOfText(w.art, w.kante.stand.takeIf { w.gemessen == null }), onClick = { onOpen(w.bestand.wert.symbol) },
            )
        }
    }
}
