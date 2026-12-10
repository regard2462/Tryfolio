package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.engine.BranchenPeer
import app.tryfolio.engine.BranchenPeer.Kennzahl
import app.tryfolio.i18n.BranchenPeerTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.BranchenPeerAbruf
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecInsider
import java.time.LocalDate
import kotlin.math.abs

// Branchenvergleich (0.87) in den vorhandenen Blaettern: Peer-Band je Vielfaches in der Karte "Bewertung gegen die eigene Geschichte" und
// Rangplatz bei einigen Kernkennzahlen als Zeilen darunter. Daten: SEC frames und SIC-Branche (market/BranchenPeerAbruf.kt). Nur fuer
// US-Firmen mit SEC-Daten, sonst bleibt alles wie bisher.

private fun tp(key: String, vararg w: String): String = BranchenPeerTexte.t(key, *w)

// Ladeweg des Branchenvergleichs; die Bildtests setzen einen Ersatz ohne Netz
internal var peerLader: suspend (AppState, String, Quote, MarketApi.Profile, String) -> BranchenPeer.Ergebnis? =
    { s, sym, q, p, k -> peersLaden(s, sym, q, p, k) }

internal suspend fun peersLaden(state: AppState, symbol: String, quote: Quote, p: MarketApi.Profile, kontakt: String): BranchenPeer.Ergebnis? {
    val kennung = SecInsider.kennung(kontakt) ?: return null
    // Nur US-Firmen: Handel in Dollar, Kuerzel ohne Boersenendung, Berichte in Dollar
    if (quote.nativeCurrency != "USD" || symbol.contains('.') || p.financialCurrency.let { it.isNotBlank() && it != "USD" }) return null
    val ablage = BranchenPeerAbruf.Ablage(
        lesen = { k -> state.market.datenGespeichert(k)?.let { it.t to it.wert } },
        schreiben = { k, v -> runCatching { state.market.datenMerken(k, v) } },
    )
    return BranchenPeerAbruf.laden(symbol, kennung, LocalDate.now(), ablage)
}

// Laedt den Branchenvergleich einer Firma, sobald die Karte steht; null, solange er fehlt oder wenn es ihn nicht gibt.
@Composable
internal fun rememberPeers(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, kontakt: String): BranchenPeer.Ergebnis? {
    var peers by remember(symbol) { mutableStateOf<BranchenPeer.Ergebnis?>(null) }
    LaunchedEffect(symbol, kontakt, quote != null, profile != null) {
        val q = quote ?: return@LaunchedEffect
        val p = profile ?: return@LaunchedEffect
        peers = runCatching { peerLader(state, symbol, q, p, kontakt) }.getOrNull()
    }
    return peers
}

// Name der Branche: die Beschreibung der SEC, sonst der Code. Bei erweiterter Branche zeigt das x im Code (357x), dass die Gruppe zaehlt.
private fun brancheName(e: BranchenPeer.Ergebnis): String = e.branche.ifBlank { "SIC " + BranchenPeer.sicAnzeige(e.sic) }

// Band der Branche: Mitte der Branche (25. bis 75. Perzentil) als Balken, der Median als Strich, die Firma als Punkt.
@Composable
private fun PeerBalken(v: BranchenPeer.Verteilung, heute: Double?) {
    val spur = MaterialTheme.colorScheme.outlineVariant
    val band = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.40f)
    val strich = MaterialTheme.colorScheme.onSurface
    val punkt = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(22.dp).padding(vertical = 4.dp)) {
        val breite = (v.p75 - v.p25).coerceAtLeast(1e-9)
        val lo = minOf(v.p25 - breite * 0.3, heute ?: Double.MAX_VALUE)
        val hi = maxOf(v.p75 + breite * 0.3, heute ?: -Double.MAX_VALUE).let { if (it - lo < 1e-9) lo + 1.0 else it }
        val rand = 7.dp.toPx()
        fun x(w: Double) = rand + ((w - lo) / (hi - lo)).toFloat() * (size.width - 2 * rand)
        val mitte = size.height / 2f
        drawLine(spur, Offset(x(lo), mitte), Offset(x(hi), mitte), strokeWidth = 2.dp.toPx())
        drawRoundRect(band, Offset(x(v.p25), mitte - 5.dp.toPx()), Size(x(v.p75) - x(v.p25), 10.dp.toPx()), CornerRadius(5.dp.toPx(), 5.dp.toPx()))
        drawLine(strich, Offset(x(v.median), mitte - 7.dp.toPx()), Offset(x(v.median), mitte + 7.dp.toPx()), strokeWidth = 2.dp.toPx())
        if (heute != null) drawCircle(punkt, 6.dp.toPx(), Offset(x(heute), mitte))
    }
}

// Zeile mit Branchenmedian und Band unter dem Vielfachen einer Firma. mal formatiert ein Vielfaches (zwei Stellen beim KGV).
@Composable
internal fun PeerAbschnitt(e: BranchenPeer.Ergebnis, v: BranchenPeer.Verteilung, eigen: Double?, mal: (Double) -> String) {
    var offen by rememberSaveable("peer-erkl-${e.sic}-${v.median}") { mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Die Aktie steht mit dem Vielfachen, das die Karte darüber zeigt (eigen), damit Zahl und Satz zusammenpassen
    val abstand = BranchenPeer.abstandProzent(eigen, v.median)
    val lage = if (abstand == null) null else when (BranchenPeer.lage(abstand)) {
        BranchenPeer.Lage.GLEICH -> tp("peer.lage.gleich", e.jahr.toString())
        BranchenPeer.Lage.UEBER -> tp("peer.lage.ueber", Fmt.pct(abstand, 0), e.jahr.toString())
        BranchenPeer.Lage.UNTER -> tp("peer.lage.unter", Fmt.pct(-abstand, 0), e.jahr.toString())
        BranchenPeer.Lage.WEIT_UEBER -> tp("peer.lage.weit.ueber", e.jahr.toString())
        BranchenPeer.Lage.WEIT_UNTER -> tp("peer.lage.weit.unter", e.jahr.toString())
    }
    KeyValueRow(tp("peer.median"), mal(v.median), onClick = { offen = !offen }, hint = lage)
    PeerBalken(v, eigen)
    Text(
        tp("peer.band", mal(v.p25), mal(v.p75)), style = MaterialTheme.typography.bodySmall, color = grau,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
    )
    if (offen) StichpunktText(
        tp("peer.erkl", v.n.toString(), BranchenPeer.sicAnzeige(e.sic), brancheName(e), e.jahr.toString()),
        style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

// Rangplatz in der Branche: eine Kopfzeile mit der Branche, darunter je Kernkennzahl der Platz (2 bis 4 Zeilen). Ohne mindestens zwei
// Plaetze steht nichts da. Ein Tipp auf eine Zeile erklaert sie.
@Composable
internal fun BranchenRangZeilen(symbol: String, e: BranchenPeer.Ergebnis, mal: (Kennzahl, Double) -> String) {
    val zeilen = BranchenPeer.RANG_KENNZAHLEN.filter { it in e.raenge }
    if (zeilen.size < 2) return
    var erkl by rememberSaveable("peer-rang-$symbol") { mutableStateOf("") }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    KeyValueRow(
        tp("rang.titel"), tp("rang.sic", BranchenPeer.sicAnzeige(e.sic)), titel = true,
        hint = tp("rang.hint", brancheName(e), (e.anzahl + 1).toString()),
        onClick = { erkl = if (erkl == "titel") "" else "titel" },
    )
    if (erkl == "titel") StichpunktText(
        tp("rang.erkl.titel", BranchenPeer.MAX_PEERS.toString()), style = MaterialTheme.typography.bodySmall, color = grau,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
    for (k in zeilen) {
        val r = e.raenge[k] ?: continue
        val name = when (k) {
            Kennzahl.ROE -> tp("rang.roe")
            Kennzahl.WACHSTUM -> tp("rang.wachstum")
            else -> S.hqArt(k.art?.ordinal ?: 0)
        }
        // Richtung des Rangs je Kennzahl: Platz 1 ist bei Vielfachen der niedrigste Wert (guenstigste Bewertung), bei Rendite und Wachstum der hoechste
        val richtung = tp(if (k.hoeherBesser) "rang.richtung.hoch" else "rang.richtung.niedrig")
        KeyValueRow(
            name, tp("rang.platz", r.platz.toString(), r.von.toString()),
            hint = e.eigene[k]?.let { tp("rang.eigen", mal(k, it), e.jahr.toString(), richtung) } ?: richtung,
            onClick = { erkl = if (erkl == k.name) "" else k.name },
        )
        if (erkl == k.name) StichpunktText(
            tp(if (k.hoeherBesser) "rang.erkl.hoch" else "rang.erkl.niedrig", e.jahr.toString()), style = MaterialTheme.typography.bodySmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
}

// Schalter "Ausreisser ausblenden" im aufgeklappten Verlauf: alle auffaelligen Berichte auf einmal. Einzelne bleiben ueber die Pillen darunter waehlbar.
@Composable
internal fun AusreisserSchalter(auffaellig: Int, an: Boolean, onChange: (Boolean) -> Unit) {
    ToggleRow(
        tp("aus.schalter"), an, hint = if (auffaellig == 1) tp("aus.hint.1") else tp("aus.hint.n", auffaellig.toString()), onChange = onChange,
    )
}
