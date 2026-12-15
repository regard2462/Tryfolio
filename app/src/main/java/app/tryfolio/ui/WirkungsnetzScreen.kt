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
import app.tryfolio.landNamen
import app.tryfolio.wirkungsBestand
import app.tryfolio.wirkungsBestandMitDurchschau
import app.tryfolio.wirkungsMessungen
import java.time.LocalDate

// [Grosses Ganzes 0.73] "Was heisst das fuer mich?": von einer Einflussgroesse zu Laendern, Branchen und den eigenen
// Werten. Ohne Kennung die Uebersicht aller Groessen, die mindestens einen eigenen Wert treffen; mit Kennung (Route
// wirkung/<id>) das Blatt einer Groesse. Eine Richtung steht nur, wo sie belegt oder gemessen ist.

private class Netz(val depot: List<Bestand>, val watch: List<Bestand>, val messungen: Map<String, Empfindlichkeit.Ergebnis>, val durchgeschaut: Double? = null)

@Composable
fun WirkungsnetzScreen(state: AppState, id: String?, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit) {
    val basis = remember { Einflussverzeichnis.geladen }
    val heute = remember { LocalDate.now().toEpochDay() }
    var netz by remember { mutableStateOf<Netz?>(null) }
    var namen by remember { mutableStateOf<Map<String, Pair<String, String>>>(emptyMap()) }
    // [0.88, Nr. 18] Zoelle und Beitraege des Praesidenten als zusaetzliche Groessen, dazu der Umsatz je Land (kommt nach der Liste)
    var politik by remember { mutableStateOf<PolitikStand?>(null) }
    val index = remember(politik) { politik?.let { PolitikWirkung0912.erweitern(basis, it.ergebnis) } ?: basis }
    LaunchedEffect(Unit) {
        namen = state.landNamen()
        val schnell = state.wirkungsBestandMitDurchschau(false)
        val d = schnell.depot
        val w = schnell.watch
        netz = Netz(d, w, emptyMap())
        // Die Messungen kommen nach: die Liste steht schon, die Richtung ergaenzt sich
        val m = state.wirkungsMessungen(d + w)
        netz = Netz(d, w, m)
        // [0.88 Welle 2] Danach die Durchschau mit vollen Bestandslisten: das Netz zeigt das wirkliche Exposure ueber ETFs
        val voll = state.wirkungsBestandMitDurchschau(true)
        if (voll.durchgeschaut != null) netz = Netz(voll.depot, voll.watch, m + state.wirkungsMessungen(voll.depot + voll.watch), voll.durchgeschaut)
    }
    LaunchedEffect(netz != null) {
        val n0 = netz ?: return@LaunchedEffect
        politik = runCatching { politikLaden(state, n0.depot + n0.watch, namen) { politik = it } }.getOrNull() ?: politik
    }
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    val n = netz
    val titel = when {
        id == null -> S.wnTitel
        id.startsWith("land:") -> landName(namen, id.removePrefix("land:"))
        else -> groesseName(index, id)
    }

    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(titel, if (id == null) null else index.groessen[id]?.stand?.takeIf { it > 0 }?.let { S.abhStand(monatJahr(it)) }, onBack) }
        if (n == null) {
            item { EmptyHint(S.wnLaedt) }
        } else if (id == null) {
            uebersicht(index, n, heute, oeffnen)
        } else {
            blatt(index, n, id, heute, namen, onOpen, oeffnen, politik?.umsatz.orEmpty())
        }
        item { HinweisInfo(S.wnInfo) }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 40.dp)) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.uebersicht(
    index: Einflussverzeichnis.Index, n: Netz, heute: Long, oeffnen: (String) -> Unit,
) {
    val alle = Wirkungsnetz.uebersicht(index, n.depot, n.watch, n.messungen, heute)
    val treffer = Wirkungsnetz.mitTreffern(alle)
    if (treffer.isEmpty()) item { EmptyHint(S.wnLeer) }
    n.durchgeschaut?.let { d -> item(key = "durchgeschaut") { Text(app.tryfolio.i18n.Welle2Texte.t("w.durch", Fmt.pct(d * 100, 0)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) } }
    // [0.75] Abgelaufene Groessen fehlen in der Liste; das steht da (Anzahl, Ablauf)
    Wirkungsnetz.ausgeblendet(index, heute)?.let { (zahl, bis) ->
        item(key = "abgelaufen") { WeltZeile(S.abhAbgelaufen, zahl.toString(), listOf(S.abhAbgelaufenHinweis(Fmt.date(bis * 86_400_000L)))) }
    }
    itemsIndexed(treffer, key = { _, it -> "t" + it.groesse.id }) { zi, e ->
        MitTrenner(zi > 0) {
            WeltZeile(
                groesseName(e.groesse), "",
                listOfNotNull(S.wnBetrifft(e.depot.size, e.watchlist.size, e.depotAnteil.let { a -> if (a > 0.0 && a * 100 < 0.5) "< " + Fmt.pct(1.0, 0) else Fmt.pct(a * 100, 0) }), e.groesse.kette(istDeutsch()).takeIf { it.isNotBlank() }, e.etfAnteil.takeIf { it >= 0.005 }?.let { app.tryfolio.i18n.Welle2Texte.t("w.etf", Fmt.pct(it * 100, 0)) }),
                S.wnTyp(e.groesse.typ.name), onClick = { oeffnen("wirkung/" + e.groesse.id) },
            )
        }
    }
    val ohne = alle.filter { it.treffer == 0 }
    if (ohne.isNotEmpty()) item(key = "ohne") {
        var offen by rememberSaveable { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth()) {
            Zwischenkopf(S.wnOhneTreffer)
            ListenPfeil(offen, label = if (offen) null else S.bbAlle(ohne.size)) { offen = !offen }
            if (offen) ohne.forEachIndexed { zi, e ->
                MitTrenner(zi > 0) { WeltZeile(groesseName(e.groesse), "", kennzeichnung = S.wnTyp(e.groesse.typ.name), onClick = { oeffnen("wirkung/" + e.groesse.id) }) }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.blatt(
    index: Einflussverzeichnis.Index, n: Netz, id: String, heute: Long, namen: Map<String, Pair<String, String>>,
    onOpen: (String) -> Unit, oeffnen: (String) -> Unit, umsatz: Map<String, Pair<Int, Map<String, Double>>> = emptyMap(),
) {
    val e = Wirkungsnetz.eintrag(index, id, n.depot, n.watch, n.messungen, heute, umsatz) { a2, de -> namen[a2]?.let { if (de) it.first else it.second } ?: a2 }
    if (e == null) {
        // [0.75] Eine abgelaufene Groesse sagt, bis wann sie galt, statt nur "offen"
        val bis = Wirkungsnetz.abgelaufen(index, id, heute)
        item { EmptyHint(if (bis != null) S.abhAbgelaufenHinweis(Fmt.date(bis * 86_400_000L)) else S.lbOffen) }
        return
    }
    val g = e.groesse
    g.kette(istDeutsch()).takeIf { it.isNotBlank() }?.let { k ->
        item { Zwischenkopf(S.wnWirkung); Text(k, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) }
    }
    val zur = S.wnZur(g.typ.name)
    val route = when (g.typ) {
        Einflussverzeichnis.Typ.ENGPASS, Einflussverzeichnis.Typ.SPANNUNG, Einflussverzeichnis.Typ.KLIMA -> "globus/engpaesse"
        Einflussverzeichnis.Typ.DURCHBRUCH -> "maerkte/trends"
        Einflussverzeichnis.Typ.ZINS -> "maerkte/ausblick"
        else -> null
    }
    if (zur.isNotEmpty() && route != null) item { NavRow(zur, "") { oeffnen(route) } }
    // Heisst die Groesse selbst wie das Land (Taiwan), steht es nicht noch einmal unter "Laender"
    val titelName = groesseName(index, id)
    val laenderZeilen = e.laender.filter { a2 -> landName(namen, a2) != titelName }
    if (laenderZeilen.isNotEmpty() && g.typ != Einflussverzeichnis.Typ.LAND) {
        item { Zwischenkopf(S.wnLaender) }
        itemsIndexed(laenderZeilen, key = { _, it -> "l$it" }) { zi, a2 -> MitTrenner(zi > 0) { WeltZeile(landName(namen, a2), "", onClick = { oeffnen("land/$a2") }) } }
    }
    if (e.branchen.isNotEmpty()) {
        item { Zwischenkopf(S.wnBranchen) }
        itemsIndexed(e.branchen, key = { _, it -> "b$it" }) { zi, b -> MitTrenner(zi > 0) { WeltZeile(S.industryName(b), "") } }
    }
    wirkungen(S.wnDepot, "d", e.depot, onOpen, true)
    wirkungen(S.wnWatchlist, "w", e.watchlist, onOpen, false)
    if (e.depot.isEmpty() && e.watchlist.isEmpty()) item { EmptyHint(S.wnLeer) }
    if (e.belege.isNotEmpty()) {
        item { Zwischenkopf(S.wnBelege) }
        items(e.belege, key = { "q$it" }) { b -> Text(b, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.wirkungen(titel: String, vorsatz: String, liste: List<Wirkungsnetz.Wirkung>, onOpen: (String) -> Unit, mitAnteil: Boolean) {
    if (liste.isEmpty()) return
    item(key = "k$vorsatz") { Zwischenkopf(titel) }
    itemsIndexed(liste, key = { _, it -> vorsatz + it.bestand.wert.symbol }) { zi, w ->
        val richtung = when (w.richtung) { 1 -> S.abhAussage("LAEUFT_MIT"); -1 -> S.abhAussage("LAEUFT_GEGEN"); else -> S.abhBetroffen }
        val politisch = w.kante.groesse.startsWith("politik:")
        val ueber = if (w.gemessen != null || politisch) null else when (w.kante.ziel.art) { Einflussverzeichnis.ZielArt.WERT -> S.wnGenannt; Einflussverzeichnis.ZielArt.PROFIL -> S.wnUeberProfil; Einflussverzeichnis.ZielArt.LAND -> null; else -> S.wnUeberBranche }
        // [0.88, Nr. 18] Bei Politik und Laendern steht die Grundlage dabei: Beitrag und Datum oder der Umsatz in dem Land
        val grundlage = if (w.gemessen == null && (politisch || w.kante.groesse.startsWith("land:"))) w.kante.beleg(istDeutsch()).takeIf { it.isNotBlank() } else null
        MitTrenner(zi > 0) {
            WeltZeile(
                w.bestand.name, if (mitAnteil) Fmt.pct(w.bestand.gewicht * 100, 1) else "",
                listOfNotNull(richtung, ueber, grundlage, w.bestand.ueberEtf.takeIf { mitAnteil && it >= 0.0005 }?.let { app.tryfolio.i18n.Welle2Texte.t("w.ueberEtf", Fmt.pct(it * 100, 1)) }).filter { it.isNotBlank() },
                artStand(w.art, w.kante.stand.takeIf { w.gemessen == null }), onClick = { onOpen(w.bestand.wert.symbol) },
            )
        }
    }
}
