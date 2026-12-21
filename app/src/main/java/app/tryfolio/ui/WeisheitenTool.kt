package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Kursmuster
import app.tryfolio.engine.MarktSchlagen
import app.tryfolio.engine.Weisheiten
import app.tryfolio.engine.Weisheiten.Art
import app.tryfolio.engine.Weisheiten.Karte
import app.tryfolio.engine.Weisheiten.Urteil
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.WeisheitenTexte
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Page „Börsenweisheiten“ (0.81) in the bundle „Märkte langfristig“: per saying a row with the saying, verdict and core number,
// expanded origin, test with numbers and graphic. Numbers from engine/Weisheiten.kt (bundled evaluation of the
// daily series of the S&P 500); the app computes the diversification from the annual series of the market history.

internal fun weisheitText(key: String, vararg w: String): String = WeisheitenTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Value of a metric according to the file's format code (n0 n1 number, p0 p1 p2 percent, s0 s1 s2 percent with sign, y year)
internal fun weisheitWert(v: Double, code: String): String = when (code) {
    "n0" -> Fmt.num(v, 0)
    "n1" -> Fmt.num(v, 1)
    "p0" -> Fmt.pct(v, 0)
    "p1" -> Fmt.pct(v, 1)
    "p2" -> Fmt.pct(v, 2)
    "s0" -> Fmt.signedPct(v, 0)
    "s1" -> Fmt.signedPct(v, 1)
    "s2" -> Fmt.signedPct(v, 2)
    "y" -> v.toInt().toString()
    else -> Fmt.num(v, 1)
}

// Metrics of a card as texts in the order of the placeholders
internal fun weisheitZahlen(k: Karte): Array<String> {
    val codes = k.f.split(",")
    return Array(k.z.size) { i -> weisheitWert(k.z[i], codes.getOrElse(i) { "n1" }) }
}

// start: card that is expanded and scrolled into view (link from the outlook); onBack: as its own page with back arrow
// and swipe down to dismiss (route weisheit/<Karte>)
@Composable
internal fun WeisheitenSeite(state: AppState, mitTitel: Boolean = true, start: String? = null, onBack: (() -> Unit)? = null) {
    val datei = remember { Weisheiten.datei }
    // Cards from the series of the market history (diversification, 100 minus age, 4 % rule, 60/40, rebalancing) appear after loading
    val laufzeit by produceState<List<Karte>>(emptyList()) {
        value = withContext(Dispatchers.Default) {
            runCatching { LangeSichtLader.laden()?.let { Weisheiten.laufzeit(it.anlagen, it.jst) } }.getOrNull().orEmpty()
        }
    }
    // One-way street computes from the price series of the S&P 500 (from 1928); without network the card does not appear
    val einbahn by produceState<Karte?>(null) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                state.market.langeIndexHistorie("^GSPC").takeIf { it.size > 1000 }?.let { k ->
                    Weisheiten.einbahnLaufzeit(LongArray(k.size) { Math.floorDiv(k[it].t, 86_400_000L) }, DoubleArray(k.size) { k[it].close })
                }
            }.getOrNull()
        }
    }
    val karten = remember(datei, laufzeit, einbahn) {
        val alle = datei?.karten.orEmpty() + laufzeit + listOfNotNull(einbahn)
        Weisheiten.GRUPPEN.map { (g, ids) -> g to ids.mapNotNull { id -> alle.firstOrNull { it.id == id } } }.filter { it.second.isNotEmpty() }
    }
    var offen by rememberSaveable { mutableStateOf(listOfNotNull(start).toSet()) }
    var info by rememberBlattOffen("WeisheitenTool:info#1")
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val rollzustand = rememberLazyListState()
    val dismiss = rememberSwipeDownDismiss(onBack ?: {})
    var gerollt by rememberSaveable { mutableStateOf(false) }
    // The link's card is far down: scroll there once as soon as it is in the list
    LaunchedEffect(start, karten) {
        if (start == null || gerollt) return@LaunchedEffect
        val schluessel = buildList {
            add("kopf")
            if (karten.isEmpty()) add("leer")
            karten.forEach { (g, l) -> add("g-" + g.name); l.forEach { add("k-" + it.id) } }
        }
        val i = schluessel.indexOf("k-$start")
        if (i >= 0) { rollzustand.scrollToItem(i); gerollt = true }
    }
    val rahmen = if (onBack != null) Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !rollzustand.canScrollBackward } else Modifier.fillMaxSize()
    LazyColumn(rahmen, state = rollzustand, contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "kopf", contentType = "kopf") {
            Column {
                if (onBack != null) ScreenHeader(S.ptTitle("WEISHEITEN"), null, onBack)
                else if (mitTitel) Text(S.ptTitle("WEISHEITEN"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
                Text(S.ptSubtitle("WEISHEITEN"), style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
                Row(
                    Modifier.clickable { info = true }.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(weisheitText("urteil.titel"), style = MaterialTheme.typography.labelLarge, color = grau)
                }
                if (info) MarktInfoBlatt(weisheitText("urteil.titel"), weisheitText("urteil.info")) { info = false }
            }
        }
        if (karten.isEmpty()) {
            item(key = "leer", contentType = "leer") {
                Text(weisheitText("leer"), style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
            }
        }
        karten.forEach { (gruppe, liste) ->
            item(key = "g-" + gruppe.name, contentType = "gruppe") { Zwischenkopf(weisheitText("gruppe." + gruppe.name)) }
            liste.forEachIndexed { i, k ->
                item(key = "k-" + k.id, contentType = "karte") {
                    Column {
                        if (i > 0) Trennlinie()
                        WeisheitZeile(k, k.id in offen) { offen = if (k.id in offen) offen - k.id else offen + k.id }
                    }
                }
            }
        }
        if (laufzeit.isEmpty()) {
            item(key = "laedt", contentType = "laedt") {
                Text(weisheitText("laedt"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            }
        }
        item(key = "quellen", contentType = "quellen") {
            val ids = karten.flatMap { it.second }.map { it.id }.toSet()
            QuellenAnhang(
                listOfNotNull(
                    QuelleLink("Yahoo Finance, S&P 500 (^GSPC)", "https://finance.yahoo.com/quote/%5EGSPC/"),
                    QuelleLink(MarktSchlagen.BARBER_ODEAN_2000.name, MarktSchlagen.BARBER_ODEAN_2000.url),
                    histQuelle(),
                    QuelleLink("Robert Shiller", app.tryfolio.engine.Ersatzquellen.SHILLER_SEITE).takeIf { ids.any { it in SHILLER_KARTEN } },
                    QuelleLink("Kenneth R. French Data Library", app.tryfolio.market.FaktorAbruf.FRENCH_SEITE).takeIf { ids.any { it in FRENCH_KARTEN } },
                    QuelleLink("National Bureau of Economic Research, US Business Cycle Expansions and Contractions", "https://www.nber.org/research/data/us-business-cycle-expansions-and-contractions")
                        .takeIf { "REZVORWEG" in ids || "ZINSKURVE" in ids },
                ),
            )
        }
    }
}

// Route to the page „Börsenweisheiten“ with an expanded card, e.g. weisheit/SELLMAY (link from the outlook)
internal const val WEISHEIT_ROUTE = "weisheit/"

// Own page for a card with back arrow, opened via the route weisheit/<Karte>
@Composable
internal fun WeisheitenScreen(state: AppState, start: String?, onBack: () -> Unit) {
    WeisheitenSeite(state, mitTitel = false, start = start, onBack = onBack)
}

@Composable
private fun urteilFarbe(u: Urteil): Color {
    val signal = LocalSignal.current
    return when (u) {
        Urteil.STIMMT -> signal.up
        Urteil.STIMMT_NICHT -> signal.down
        Urteil.HAENGT_AB, Urteil.OFFEN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

// Cards with data from Robert Shiller and from the Kenneth R. French Data Library (sources at the end of the page)
private val SHILLER_KARTEN = setOf("SHILLER", "RULE20", "DIVZINS", "PESSIMISMUS")
private val FRENCH_KARTEN = setOf("KLEIN", "WERT", "MOMENTUM")

// Saying and verdict on one line, below it the core number; expanded origin, sentence, graphic and limits of the test
@Composable
private fun WeisheitZeile(k: Karte, auf: Boolean, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val w = weisheitZahlen(k)
    fun t(key: String) = weisheitText(k.id + "." + key, *w)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(t("spruch"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(12.dp))
                    Text(weisheitText("urteil." + k.urteil.name), style = MaterialTheme.typography.titleSmall, color = urteilFarbe(k.urteil), maxLines = 1, softWrap = false)
                }
                Text(if (k.urteil == Urteil.OFFEN) weisheitText("offen.kern") else t("kern"), style = MaterialTheme.typography.bodySmall, color = grau)
            }
            Spacer(Modifier.width(8.dp))
            AufklappPfeil(auf)
        }
        if (auf) {
            // [0.83] Rule of 40: profile of the rule, the origin line is there
            if (k.id == "RULE40") AnalyseSteckbrief("rule40", Modifier.padding(top = 6.dp), mitName = false, rand = 0.dp)
            Spacer(Modifier.height(6.dp))
            if (k.id != "RULE40") Text(t("herkunft"), style = MaterialTheme.typography.labelSmall, color = grau)
            Spacer(Modifier.height(6.dp))
            Text(t("satz"), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            WeisheitGrafik(k)
            t("satz2").takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
            t("grenze").takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 6.dp)) }
            // Own basis of the card (other series than the S&P 500), otherwise that of the index; calculator cards without a series have none
            val eigene = weisheitText(k.id + ".grundlage", k.von.toString(), k.bis.toString())
            val grund = eigene.ifEmpty { if (k.von > 0 && k.id !in Weisheiten.LAUFZEIT_IDS) weisheitText("grundlage", k.von.toString(), k.bis.toString()) else "" }
            if (grund.isNotEmpty()) {
                Text(grund, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun WeisheitGrafik(k: Karte) {
    when (k.art) {
        Art.RENDITE -> {
            val werte = remember(k) { k.balken.map { Kursmuster.Wert(it.w, 0, 0) } }
            // Few bars: value above each bar so that both sides are comparable without tapping
            val wert: ((Int) -> String)? = if (k.balken.size <= 6) { i -> weisheitWert(k.balken[i].w, k.balken[i].f) } else null
            MusterBalken(werte, 0, name = { weisheitText(k.id + "." + k.balken[it].k) }, wert = wert) { i ->
                weisheitText(k.id + "." + k.balken[i].k) + " " + weisheitWert(k.balken[i].w, k.balken[i].f)
            }
        }
        Art.ANTEIL -> {
            val signal = LocalSignal.current
            val max = k.balken.maxOfOrNull { it.w }?.takeIf { it > 0.0 } ?: 1.0
            k.balken.forEach { b ->
                val farbe = when (b.ton) {
                    "down" -> signal.down
                    "up" -> signal.up
                    "bezug" -> Kategorie.blau
                    else -> MaterialTheme.colorScheme.onSurface
                }
                LageBalkenZeile(weisheitText(k.id + "." + b.k), weisheitWert(b.w, b.f), b.w / max, farbe, null)
            }
        }
        Art.PUNKTE -> JahrePunkte(k.reihe)
        Art.KEINE -> {}
    }
}

// One dot per year in the order of the years, green from zero, otherwise red
@Composable
private fun JahrePunkte(werte: List<Double>) {
    if (werte.isEmpty()) return
    val signal = LocalSignal.current
    val spalten = minOf(25, werte.size)
    val zeilen = (werte.size + spalten - 1) / spalten
    Canvas(Modifier.fillMaxWidth().aspectRatio(spalten.toFloat() / zeilen)) {
        val zelle = size.width / spalten
        val radius = zelle * 0.34f
        werte.forEachIndexed { i, v ->
            drawCircle(if (v >= 0.0) signal.up else signal.down, radius, Offset((i % spalten + 0.5f) * zelle, (i / spalten + 0.5f) * zelle))
        }
    }
}
