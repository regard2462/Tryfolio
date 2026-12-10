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
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.ui.umbruch.Text

// Zeile „Liveblog“ in den aktuellen Nachrichten eines Konflikts (0.89). Zugeklappt steht nur der Name mit den Quellen. Aufgeklappt
// steht darunter eine getoente Kachel wie die Durchbruch-Tabelle: Je Quelle mit Verlauf (ZDFheute, n-tv, CNBC) ein Quellenkopf mit
// Zeitleiste (Uhrzeit in fester Spalte links, Ueberschrift rechts, in der unzensierten Fassung der Anriss darunter), am Ende alle
// Quellen, die nur auf Blogs verweisen (Guardian, Al Jazeera, NZZ, FAZ), als gleich gebaute Zeilen mit Titel, Quelle und Pfeil.
// Ein Tipp auf einen Eintrag oeffnet ihn wie die uebrigen Meldungen. Ohne passenden Blog zum Konflikt (Liveblog.thema) erscheint nichts.
// mitSchlagzeilen: darunter folgen die Schlagzeilen von Google News, sie bekommen eine Zwischenueberschrift ausserhalb der Kachel.
@Composable
internal fun LiveblogZeile(kennung: String, mitSchlagzeilen: Boolean = false) {
    val thema = remember(kennung) { Liveblog.thema(kennung) } ?: return
    val quellen = remember(thema) { LiveblogFassung.quellen(thema) }
    val verlauf = remember(quellen) { quellen.filterNot { Liveblog.istVerweis(it) } }
    val verweise = remember(quellen) { quellen.filter { Liveblog.istVerweis(it) } }
    var offen by rememberSaveable(kennung) { mutableStateOf(false) }
    var artikel by remember { mutableStateOf<MarketApi.NewsItem?>(null) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().zeilenKlick { offen = !offen }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Krieg0912Texte.t("liveblog"), style = MaterialTheme.typography.bodyMedium.schlagzeile())
                // Aufgeklappt tragen die Quellenkoepfe in der Kachel die Namen
                if (!offen) PunktText(quellen.joinToString(PUNKT) { it.name }, style = MaterialTheme.typography.bodySmall, color = grau)
            }
            Spacer(Modifier.width(8.dp))
            AufklappPfeil(offen)
        }
        if (offen) {
            Getoent(PaddingValues(0.dp)) {
                verlauf.forEachIndexed { i, q ->
                    if (i > 0) Spacer(Modifier.height(6.dp))
                    VerlaufQuelle(q, onOeffnen = { artikel = it })
                }
                if (verweise.isNotEmpty()) {
                    if (verlauf.isNotEmpty()) {
                        Text(
                            Krieg0912Texte.t("liveblog.weitere"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                        )
                    }
                    VerweisZeilen(verweise, onOeffnen = { artikel = it })
                }
            }
        } else Fein()
        // Zwischenueberschrift: darunter folgen die Schlagzeilen von Google News, die nicht zu den Quellen des Liveblogs gehoeren
        if (mitSchlagzeilen) Text(
            Krieg0912Texte.t("liveblog.schlagzeilen"), style = kleineUeberschrift(),
            modifier = Modifier.padding(top = if (offen) 14.dp else 18.dp, bottom = 4.dp),
        )
    }
    artikel?.let { NewsSheet(it, onDismiss = { artikel = null }) }
}

// Rand, ueber den die Tippbestaetigung in der Kachel reicht (Innenrand der Kachel)
private val KACHEL_RAND = 14.dp

// Kopf einer Quelle in der Kachel: kleiner Punkt als Live-Zeichen in der Akzentfarbe, Name der Quelle; bei den Quellen, die erst auf
// Antippen laden, mit Aufklapppfeil
@Composable
private fun QuellenKopf(name: String, auf: Boolean?, onKlick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().then(if (onKlick != null) Modifier.zeilenKlick(KACHEL_RAND, onClick = onKlick) else Modifier).padding(top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        Spacer(Modifier.width(8.dp))
        Text(name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        if (auf != null) { Spacer(Modifier.width(8.dp)); AufklappPfeil(auf) }
    }
}

// Eine Quelle mit Verlauf: die sofort geladene (ZDFheute) zeigt gleich ihre Eintraege, alle anderen laden beim Antippen des Kopfes
@Composable
private fun VerlaufQuelle(q: Liveblog.Quelle, onOeffnen: (MarketApi.NewsItem) -> Unit) {
    var auf by rememberSaveable(q.id) { mutableStateOf(q.sofort) }
    var liste by remember(q.id) { mutableStateOf<List<Liveblog.Eintrag>?>(null) }
    var fertig by remember(q.id) { mutableStateOf(false) }
    LaunchedEffect(q.id, auf) {
        if (auf && !fertig) {
            liste = ohneAbbruch { LiveblogAbruf.hole(q) }.getOrNull()
            fertig = true
        }
    }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    QuellenKopf(q.name, if (q.sofort) null else auf, if (q.sofort) null else ({ auf = !auf }))
    if (!auf) return
    val jetzt = remember(liste) { System.currentTimeMillis() }
    val l = liste
    when {
        !fertig -> Text(S.trLaedt, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(bottom = 10.dp))
        l.isNullOrEmpty() -> Text(Krieg0912Texte.t("liveblog.leer"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(bottom = 10.dp))
        else -> {
            // Spalte der Uhrzeit: so breit wie die breiteste Zeit der Quelle (auch mit Datum, auch bei grosser Schrift), nie umgebrochen
            val zeitStil = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
            val zeiten = remember(l, jetzt) { l.map { uhrText(it, jetzt) } }
            val messer = rememberTextMeasurer()
            val dichte = LocalDensity.current
            val breite = remember(zeiten, zeitStil, dichte) {
                with(dichte) { (zeiten.maxOfOrNull { messer.measure(it, zeitStil, softWrap = false).size.width } ?: 0).toDp() + 1.dp }
            }
            l.forEachIndexed { i, e ->
                if (i > 0) Fein()
                Row(
                    Modifier.fillMaxWidth()
                        .zeilenKlick(KACHEL_RAND) { onOeffnen(MarketApi.NewsItem(title = titelText(e.titel), link = e.link, published = e.zeit, source = q.name)) }
                        .padding(vertical = 9.dp),
                ) {
                    if (zeiten.any { it.isNotEmpty() }) {
                        Text(zeiten[i], style = zeitStil, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f), softWrap = false, modifier = Modifier.width(breite))
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(titelText(e.titel), style = MaterialTheme.typography.bodyMedium.schlagzeile())
                        if (e.anriss.isNotBlank()) Text(e.anriss, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
    }
}

// Quellen, die nur auf Blogs verweisen: je Blog eine Zeile mit Titel, darunter der Name der Quelle, rechts der Pfeil. Feste Verweise
// stehen sofort da; der Guardian und Al Jazeera (unzensiert) laden beim Aufklappen der Kachel (zwischengespeichert, leise bei Fehlern).
// Bis dahin steht je Quelle „Lädt“, ohne Blog „Kein Liveblog geladen“, damit jede Quelle der Sammelzeile sichtbar bleibt.
@Composable
private fun VerweisZeilen(verweise: List<Liveblog.Quelle>, onOeffnen: (MarketApi.NewsItem) -> Unit) {
    val geladen = remember(verweise) { mutableStateMapOf<String, List<Liveblog.Eintrag>>() }
    verweise.forEach { q ->
        LaunchedEffect(q.id) {
            geladen[q.id] = if (q.art == Liveblog.ART_LINK) Liveblog.verweis(q) else ohneAbbruch { LiveblogAbruf.hole(q) }.getOrNull().orEmpty()
        }
    }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Eine Zeile je Blog; Titel null: Quelle noch ohne Antwort oder ohne Blog
    val zeilen = verweise.flatMap { q ->
        val l = geladen[q.id]
        when {
            l == null -> listOf(Triple(q, null as Liveblog.Eintrag?, S.trLaedt))
            l.isEmpty() -> listOf(Triple(q, null, Krieg0912Texte.t("liveblog.leer")))
            else -> l.map { Triple(q, it as Liveblog.Eintrag?, titelText(it.titel)) }
        }
    }
    zeilen.forEachIndexed { i, (q, e, titel) ->
        if (i > 0) Fein()
        val tipp = if (e == null) Modifier else Modifier.zeilenKlick(KACHEL_RAND) { onOeffnen(MarketApi.NewsItem(title = titel, link = e.link, published = 0L, source = q.name)) }
        Row(Modifier.fillMaxWidth().then(tipp).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(titel, style = MaterialTheme.typography.bodyMedium.schlagzeile(), color = if (e == null) grau else Color.Unspecified)
                Text(q.name, style = MaterialTheme.typography.bodySmall, color = grau)
            }
            if (e != null) { Spacer(Modifier.width(8.dp)); ChevronRight(color = grau.copy(alpha = 0.7f)) }
        }
    }
}

// Uhrzeit des Eintrags in Ortszeit; faellt er nicht auf den heutigen Tag, steht das Datum davor; n-tv nennt nur die Uhrzeit; ohne Zeitangabe leer
private fun uhrText(e: Liveblog.Eintrag, jetzt: Long): String = when {
    e.uhr.isNotBlank() -> e.uhr
    e.zeit <= 0L -> ""
    app.tryfolio.engine.Runde8bLogik.andererTag(e.zeit, jetzt, java.time.ZoneId.systemDefault()) -> Fmt.dayMonthNum(e.zeit) + " " + Fmt.time(e.zeit)
    else -> Fmt.time(e.zeit)
}

// Feste Verweise tragen als Titel einen Schluessel der Texte („liveblog.aj“), alle anderen Titel stehen schon da
private fun titelText(titel: String): String = if (titel.startsWith("liveblog.")) Krieg0912Texte.t(titel) else titel
