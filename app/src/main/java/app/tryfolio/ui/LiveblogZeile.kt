package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Liveblog
import app.tryfolio.i18n.Krieg0912Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.LiveblogAbruf
import app.tryfolio.market.LiveblogFassung
import app.tryfolio.market.MarketApi
import app.tryfolio.market.rethrowCancellation
import app.tryfolio.ui.umbruch.Text

// „Liveblog“ row in the current news of a conflict (0.89). Collapsed there is only the name with the sources. Expanded,
// below it is a tinted tile like the breakthrough table: per source with history (ZDFheute, n-tv, CNBC) a source header with
// a timeline (time in a fixed column on the left, headline on the right, in the uncensored version the teaser below), at the end all
// sources that only link to blogs (Guardian, Al Jazeera, NZZ, FAZ), as identically built rows with title, source and arrow.
// A tap on an entry opens it like the other news. Without a matching blog for the conflict (Liveblog.thema) nothing appears.
// mitSchlagzeilen: the Google News headlines follow below, they get a subheading outside the tile.
@Composable
internal fun LiveblogRow(kennung: String, mitSchlagzeilen: Boolean = false) {
    val thema = remember(kennung) { Liveblog.topicOf(kennung) } ?: return
    val quellen = remember(thema) { LiveblogFassung.sourcesOf(thema) }
    val verlauf = remember(quellen) { quellen.filterNot { Liveblog.isLinkSource(it) } }
    val verweise = remember(quellen) { quellen.filter { Liveblog.isLinkSource(it) } }
    var offen by rememberSaveable(kennung) { mutableStateOf(false) }
    var artikel by remember { mutableStateOf<MarketApi.NewsItem?>(null) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().rowClick { offen = !offen }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Krieg0912Texte.t("liveblog"), style = MaterialTheme.typography.bodyMedium.priceHeadline())
                // Expanded, the source headers in the tile carry the names
                if (!offen) DotSeparatedText(quellen.joinToString(PUNKT) { it.name }, style = MaterialTheme.typography.bodySmall, color = grau)
            }
            Spacer(Modifier.width(8.dp))
            ExpandArrow(offen)
        }
        if (offen) {
            Tinted(PaddingValues(0.dp)) {
                verlauf.forEachIndexed { i, q ->
                    if (i > 0) Spacer(Modifier.height(6.dp))
                    HistorySource(q, onOeffnen = { artikel = it })
                }
                if (verweise.isNotEmpty()) {
                    if (verlauf.isNotEmpty()) {
                        Text(
                            Krieg0912Texte.t("liveblog.weitere"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                        )
                    }
                    LinkRows(verweise, onOeffnen = { artikel = it })
                }
            }
        } else FineDivider()
        // Subheading: below it follow the Google News headlines that do not belong to the live blog's sources
        if (mitSchlagzeilen) Text(
            Krieg0912Texte.t("liveblog.schlagzeilen"), style = smallHeadingStyle(),
            modifier = Modifier.padding(top = if (offen) 14.dp else 18.dp, bottom = 4.dp),
        )
    }
    artikel?.let { NewsSheet(it, onDismiss = { artikel = null }) }
}

// Margin over which the tap feedback in the tile extends (inner margin of the tile)
private val KACHEL_RAND = 14.dp

// Header of a source in the tile: small dot as a live sign in the accent colour, name of the source; for the sources that only
// load on tap, with an expand arrow
@Composable
private fun SourceHeader(name: String, auf: Boolean?, onKlick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().then(if (onKlick != null) Modifier.rowClick(KACHEL_RAND, onClick = onKlick) else Modifier).padding(top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        Spacer(Modifier.width(8.dp))
        Text(name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        if (auf != null) { Spacer(Modifier.width(8.dp)); ExpandArrow(auf) }
    }
}

// A source with history: the one loaded right away (ZDFheute) shows its entries immediately, all others load on tapping the header
@Composable
private fun HistorySource(q: Liveblog.Quelle, onOeffnen: (MarketApi.NewsItem) -> Unit) {
    var auf by rememberSaveable(q.id) { mutableStateOf(q.sofort) }
    var liste by remember(q.id) { mutableStateOf<List<Liveblog.Eintrag>?>(null) }
    var fertig by remember(q.id) { mutableStateOf(false) }
    LaunchedEffect(q.id, auf) {
        if (auf && !fertig) {
            liste = rethrowCancellation { LiveblogAbruf.getOrFetch(q) }.getOrNull()
            fertig = true
        }
    }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    SourceHeader(q.name, if (q.sofort) null else auf, if (q.sofort) null else ({ auf = !auf }))
    if (!auf) return
    val jetzt = remember(liste) { System.currentTimeMillis() }
    val l = liste
    when {
        !fertig -> Text(S.trLaedt, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(bottom = 10.dp))
        l.isNullOrEmpty() -> Text(Krieg0912Texte.t("liveblog.leer"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(bottom = 10.dp))
        else -> {
            // Time column: as wide as the source's widest time (also with date, also with large type), never wrapped
            val zeitStil = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
            val zeiten = remember(l, jetzt) { l.map { liveblogTimeText(it, jetzt) } }
            val messer = rememberTextMeasurer()
            val dichte = LocalDensity.current
            val breite = remember(zeiten, zeitStil, dichte) {
                with(dichte) { (zeiten.maxOfOrNull { messer.measure(it, zeitStil, softWrap = false).size.width } ?: 0).toDp() + 1.dp }
            }
            l.forEachIndexed { i, e ->
                if (i > 0) FineDivider()
                Row(
                    Modifier.fillMaxWidth()
                        .rowClick(KACHEL_RAND) { onOeffnen(MarketApi.NewsItem(title = liveblogTitleText(e.titel), link = e.link, published = e.zeit, source = q.name)) }
                        .padding(vertical = 9.dp),
                ) {
                    if (zeiten.any { it.isNotEmpty() }) {
                        Text(zeiten[i], style = zeitStil, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f), softWrap = false, modifier = Modifier.width(breite))
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(liveblogTitleText(e.titel), style = MaterialTheme.typography.bodyMedium.priceHeadline())
                        if (e.anriss.isNotBlank()) Text(e.anriss, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
    }
}

// Sources that only link to blogs: per blog one row with title, below it the source's name, on the right the arrow. Fixed links
// are there immediately; the Guardian and Al Jazeera (uncensored) load when the tile is expanded (cached, quiet on errors).
// Until then each source shows „Lädt“ (loading), without a blog „Kein Liveblog geladen“ (no live blog loaded),
// so every source of the summary line stays visible.
@Composable
private fun LinkRows(verweise: List<Liveblog.Quelle>, onOeffnen: (MarketApi.NewsItem) -> Unit) {
    val geladen = remember(verweise) { mutableStateMapOf<String, List<Liveblog.Eintrag>>() }
    verweise.forEach { q ->
        LaunchedEffect(q.id) {
            geladen[q.id] = if (q.art == Liveblog.ART_LINK) Liveblog.linkEntries(q) else rethrowCancellation { LiveblogAbruf.getOrFetch(q) }.getOrNull().orEmpty()
        }
    }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // One row per blog; title null: source still without a response or without a blog
    val zeilen = verweise.flatMap { q ->
        val l = geladen[q.id]
        when {
            l == null -> listOf(Triple(q, null as Liveblog.Eintrag?, S.trLaedt))
            l.isEmpty() -> listOf(Triple(q, null, Krieg0912Texte.t("liveblog.leer")))
            else -> l.map { Triple(q, it as Liveblog.Eintrag?, liveblogTitleText(it.titel)) }
        }
    }
    zeilen.forEachIndexed { i, (q, e, titel) ->
        if (i > 0) FineDivider()
        val tipp = if (e == null) Modifier else Modifier.rowClick(KACHEL_RAND) { onOeffnen(MarketApi.NewsItem(title = titel, link = e.link, published = 0L, source = q.name)) }
        Row(Modifier.fillMaxWidth().then(tipp).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(titel, style = MaterialTheme.typography.bodyMedium.priceHeadline(), color = if (e == null) grau else Color.Unspecified)
                Text(q.name, style = MaterialTheme.typography.bodySmall, color = grau)
            }
            if (e != null) { Spacer(Modifier.width(8.dp)); ChevronRight(color = grau.copy(alpha = 0.7f)) }
        }
    }
}

// Time of the entry in local time; if it does not fall on today, the date is shown before it; n-tv gives only the time; empty without a time
private fun liveblogTimeText(e: Liveblog.Eintrag, jetzt: Long): String = when {
    e.uhr.isNotBlank() -> e.uhr
    e.zeit <= 0L -> ""
    app.tryfolio.engine.Runde8bLogik.isDifferentDay(e.zeit, jetzt, java.time.ZoneId.systemDefault()) -> Fmt.dayMonthNum(e.zeit) + " " + Fmt.time(e.zeit)
    else -> Fmt.time(e.zeit)
}

// Fixed links carry a text key as title („liveblog.aj“), all other titles are already there
private fun liveblogTitleText(titel: String): String = if (titel.startsWith("liveblog.")) Krieg0912Texte.t(titel) else titel
