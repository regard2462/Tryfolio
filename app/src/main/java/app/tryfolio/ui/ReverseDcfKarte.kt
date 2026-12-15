package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.engine.ReverseDcf
import app.tryfolio.i18n.Korrektur081Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.MarketApi
import kotlin.math.roundToInt

// Mittleres KGV der Branche eines Werts aus den Kursen der Katalogaktien derselben Branche; null ohne genug Werte.
internal suspend fun branchenKgv(state: AppState, symbol: String): Double? {
    val katalog = Catalog.get()
    val branche = katalog.aktien.firstOrNull { it.s == symbol }?.i?.takeIf { it.isNotBlank() } ?: return null
    val andere = katalog.aktien.filter { it.i == branche && it.s != symbol }.map { it.s }.take(80)
    if (andere.size < 5) return null
    val kurse = runCatching { state.market.snapshot(andere) }.getOrDefault(emptyMap())
    return ReverseDcf.branchenKgv(kurse.values.map { it.peRatio })
}

// Reverse DCF bei den Bewertungszahlen einer Aktie: welches Gewinnwachstum ueber zehn Jahre im heutigen KGV steckt,
// bei waehlbarer Renditeerwartung und waehlbarem KGV am Ende. Bei Verlust (kein positives KGV) bleibt sie weg.
@Composable
fun ReverseDcfKarte(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, kgvSchnitt: Double? = null) {
    val p = profile ?: return
    val kgv = seitenKgv(p, quote) ?: return
    // Bei einer Gewinnspitze rechnet auch die Bewertungszeile der Seite mit dem KGV auf den Schnittgewinn
    val kgvRechnung = kgvSchnitt ?: kgv
    if (p.eps < 0) return
    var branche by remember(symbol) { mutableStateOf<Double?>(null) }
    var brancheGeladen by remember(symbol) { mutableStateOf(false) }
    LaunchedEffect(symbol) { branche = branchenKgv(state, symbol); brancheGeladen = true }
    var rendite by rememberSaveable(symbol) { mutableFloatStateOf(8f) }
    // Ziel-KGV: 0 = noch nicht gewaehlt, dann Branchenschnitt oder 15
    var ziel by rememberSaveable(symbol) { mutableFloatStateOf(0f) }
    val brancheRund = branche?.let { it.roundToInt().coerceIn(8, 35).toFloat() }
    val zielKgv = if (ziel > 0f) ziel else app.tryfolio.engine.Bewertungsblick.zielKgv(branche).toFloat()
    val e = ReverseDcf.wachstum(kgvRechnung, rendite.toDouble(), zielKgv.toDouble(), dividendenrendite = p.dividendYield) ?: return

    SectionHeader(S.rdTitel)
    val satz = if (e.ausserhalb) S.rdSatzRand(Fmt.pct(e.wachstum, 0), e.wachstum > 0) else S.rdSatz(Fmt.pct(e.wachstum, 1))
    Text(satz, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    Text(S.rdKgvJetzt(Fmt.num(kgv, 2) + "×"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp))
    if (kgvSchnitt != null) {
        Text(Korrektur081Texte.t("rd.schnitt", Fmt.num(kgvSchnitt, 2) + "×"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp))
    }
    SliderRow(S.rdRendite, Fmt.pct(rendite.toDouble(), 1), rendite, 6f..12f, 0.5f) { rendite = it }
    SliderRow(S.rdZielKgv, Fmt.num(zielKgv.toDouble(), 0) + "×", zielKgv, 8f..35f, 1f) { ziel = it }
    if (brancheGeladen) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("15×", zielKgv == 15f) { ziel = 15f }
            brancheRund?.let { b -> Chip(S.rdBranche(Fmt.num(b.toDouble(), 0) + "×"), zielKgv == b) { ziel = b } }
        }
    }
    // Zum Vergleich: bisheriges Gewinnwachstum (Jahresgewinne) und die Erwartung der Analysten (erwartetes gegen
    // heutiges KGV, der Kurs kuerzt sich heraus)
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    ReverseDcf.bisher(p.yearly.map { it.earnings })?.let { g ->
        Text(S.rdBisher(Fmt.signedPct(g, 1), p.yearly.size - 1), style = MaterialTheme.typography.bodySmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp))
        // [0.90] Ein Startjahr weit unter den uebrigen (Salesforce 0,2 Mrd. auf 7,5 Mrd.: 230 % pro Jahr) macht das bisherige Wachstum zu einer Erholung
        if (app.tryfolio.engine.LynchTyp.startjahrSchwach(p.yearly.map { it.earnings })) {
            Text(
                app.tryfolio.i18n.Fassung090Befunde2Texte.t("rd.basisjahr", p.yearly.first().label.take(4)), style = MaterialTheme.typography.bodySmall, color = grau,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 2.dp),
            )
        }
    }
    p.forwardPe.takeIf { it > 0 }?.let { f ->
        Text(S.rdAnalysten(Fmt.signedPct((kgv / f - 1.0) * 100.0, 1)), style = MaterialTheme.typography.bodySmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
    }
    // [0812] Szenarien: Base mit der Erwartung der Analysten (sonst dem bisherigen Wachstum), Bear und Bull eine Standardabweichung des bisherigen Wachstums darunter und darueber
    val erwartetWachstum = p.forwardPe.takeIf { it > 0 }?.let { (kgv / it - 1.0) * 100.0 }
    // [0.90] Ein-Jahres-Erwartung und Streuung weniger Jahre laufen nicht zehn Jahre fort: Basis und Spanne sind begrenzt (Szenario.begrenzt)
    val basisRoh = erwartetWachstum ?: ReverseDcf.bisher(p.yearly.map { it.earnings })
    val streuungRoh = app.tryfolio.engine.Szenario.spanneAusStreuung(p.yearly.map { it.earnings })
    val begrenzt = if (basisRoh != null && streuungRoh != null) app.tryfolio.engine.Szenario.begrenzt(basisRoh, streuungRoh) else null
    val basisWachstum = begrenzt?.first
    val streuung = begrenzt?.second
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    if (basisWachstum != null && streuung != null) {
        val sz = app.tryfolio.engine.Szenario.rechnen(kgvRechnung, zielKgv.toDouble(), app.tryfolio.engine.Bewertungsblick.JAHRE, basisWachstum, streuung, rendite.toDouble(), p.dividendYield)
        if (sz != null) {
            // [0.90] Der Hoechstkurs steht wie alle Preise des Blatts in der Anzeigewaehrung
            val hoechst = quote?.takeIf { it.nativePrice > 0 }?.let { q ->
                SeitenWaehrung(Fmt.anzeigeWaehrung, fx).preis(q.nativePrice * sz.hoechstFaktor, q.nativeCurrency)
            }
            SzenarioZeilen(sz, rendite.toDouble(), hoechst)
        }
    }
    HinweisInfo(S.rdHinweis)
}
