package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.Sec0712Texte
import app.tryfolio.market.Politik
import app.tryfolio.market.SecErst
import app.tryfolio.market.SecInsider
import app.tryfolio.ui.umbruch.Text
import java.time.LocalDate
import java.time.ZoneOffset

// Zeilen zur Insideranzeige einer US-Aktie [0.88], im aufgeklappten Kopf der Meldungen: Wer kauft gerade (Insider und Melder einer
// Schedule 13D in den letzten 90 Tagen) und neue Insider nach Form 3. Die Daten der Form 3 und der 13D kommen mit den übrigen
// Meldungen des Emittenten (AppState.secFormenLaden, Karte „Form 144 und Schedule 13“ der Seite).
private fun tagText(iso: String): String = Politik.tag(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

@Composable
internal fun SecErstKaeuferZeilen(state: AppState, symbol: String, firma: String, eigen: List<SecInsider.Geschaeft>) {
    val alle by state.secFormen.collectAsStateWithLifecycle()
    val geld = rememberInsiderGeld(state)
    val s = alle[symbol]
    val heute = remember { LocalDate.now(ZoneOffset.UTC) }
    val neue = remember(s) { SecErst.neue(s, SecErst.neuAb(heute)).take(5) }
    val kaeufer = remember(eigen, s) { SecErst.kaeufer(eigen, s?.halter.orEmpty(), firma, heute.minusDays(SecErst.KAEUFER_TAGE.toLong()).toString()) }
    if (neue.isEmpty() && kaeufer.leer) { WerKauftZusatzZeilen(state, symbol); return }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        if (!kaeufer.leer) {
            Text(Sec0712Texte.t("kauft.kopf"), style = MaterialTheme.typography.labelLarge, color = grau)
            if (kaeufer.insider.isNotEmpty()) {
                val teile = kaeufer.insider.take(3).map { it.name + " (" + geld.text(it.wert, "USD").first + ")" }
                val mehr = kaeufer.insider.size - 3
                Text(
                    Sec0712Texte.t("kauft.insider", teile.joinToString(", ") + if (mehr > 0) " " + Sec0712Texte.t("kauft.mehr", mehr.toString()) else ""),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (kaeufer.aktiv.isNotEmpty()) {
                Text(
                    Sec0712Texte.t("kauft.aktiv", kaeufer.aktiv.take(2).joinToString(", ") { it.name + " (" + Fmt.pct(it.anteil, 1) + ")" }),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (neue.isNotEmpty()) {
            Text(Sec0712Texte.t("erst.kopf"), style = MaterialTheme.typography.labelLarge, color = grau, modifier = Modifier.padding(top = if (kaeufer.leer) 0.dp else 8.dp))
            neue.forEach { e ->
                Text(e.p, style = MaterialTheme.typography.bodyMedium)
                PunktZeile(
                    listOfNotNull(
                        Sec0712Texte.t("erst.rolle." + e.rolle).takeIf { it.isNotBlank() }, tagText(e.tag),
                        if (e.n > 0) Sec0712Texte.t("erst.stueck", Fmt.compact(e.n)) else null,
                    ),
                    style = MaterialTheme.typography.bodySmall, color = grau,
                )
            }
        }
    }
    WerKauftZusatzZeilen(state, symbol)
}

// Unter einer Meldung (Form 4) einer Person, die in den letzten Monaten per Form 3 neu gemeldet wurde: die Erstmeldung.
@Composable
internal fun ErstMarke(state: AppState, symbol: String, g: SecInsider.Geschaeft) {
    val alle by state.secFormen.collectAsStateWithLifecycle()
    val s = alle[symbol] ?: return
    val e = remember(s, g.p) { SecErst.zuPerson(s, g.p, SecErst.neuAb(LocalDate.now(ZoneOffset.UTC))) } ?: return
    Text(
        Sec0712Texte.t("erst.marke", tagText(e.tag)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
    )
}
