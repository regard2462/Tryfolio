package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.LaenderMarkt
import app.tryfolio.engine.LaenderZusatz
import app.tryfolio.engine.Weltbank
import app.tryfolio.i18n.I18n
import app.tryfolio.market.ohneAbbruch
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

// [Laenderblatt 0.70] Was das Laenderblatt zu einem Land laedt, an einer Stelle: Kopf, Wirtschaft, Markt und die Abschnitte Land,
// Handel, Gesellschaft teilen sich dieselben Daten, jede Quelle wird einmal abgerufen (AppState speichert sie zwischen).

// Alles, was die Abschnitte Land, Handel, Gesellschaft, Staat, Energie, Feiertage und Schlagzeilen zeigen; ohne Netz sind Teile leer.
internal class MehrDaten(
    val steck: LaenderZusatz.Steckbrief?,
    val reihen: Map<String, Weltbank.Reihe?>,
    val karte: GlobusKarte?,
    val feiertage: List<LaenderZusatz.Feiertag>,
    val meldungen: List<LaenderZusatz.Meldung>,
)

internal class LaenderGeladen {
    var struktur by mutableStateOf<LaenderMarkt.Struktur?>(null)
    var struktGeladen by mutableStateOf(false)
    var markt by mutableStateOf<LaenderMarkt.Markt?>(null)
    var marktGeladen by mutableStateOf(false)
    var mehr by mutableStateOf<MehrDaten?>(null)
    var mehrFertig by mutableStateOf(false)
    // Exporte nach Waren und Abnehmern (UN Comtrade): erst der gespeicherte Stand, dann der frisch geholte; ohne Meldung null
    var handel by mutableStateOf<LaenderZusatz.Handel?>(null)
}

private suspend fun ladenMehr(state: AppState, land: GlobusLand, deutsch: Boolean): MehrDaten = coroutineScope {
    val feiertage = async { ohneAbbruch { state.globusFeiertage(land.a2) }.getOrDefault(emptyList()) }
    val meldungen = async { ohneAbbruch { state.globusMeldungen(land.a2, land.name(deutsch)) }.getOrDefault(emptyList()) }
    val steck = ohneAbbruch { state.globusSteckbrief() }.getOrNull()?.get(land.a2)
    val karte = ohneAbbruch { state.globusKarte() }.getOrNull()
    // Die Weltbank-Abrufe laufen gleichzeitig (hoechstens sechs), jeder ist eine Woche gespeichert.
    val reihen = ohneAbbruch { state.weltbankViele(LaenderZusatz.KENNUNGEN) }.getOrDefault(emptyMap())
    MehrDaten(steck, reihen, karte, feiertage.await(), meldungen.await())
}

@Composable
internal fun rememberLaenderGeladen(state: AppState, land: GlobusLand): LaenderGeladen {
    val g = remember(land) { LaenderGeladen() }
    val deutsch = I18n.locale.language == "de"
    LaunchedEffect(land) {
        coroutineScope {
            launch { g.struktur = ohneAbbruch { state.globusStruktur(land.a3) }.getOrNull(); g.struktGeladen = true }
            launch { g.markt = ohneAbbruch { state.globusMarkt(land.a2) }.getOrNull(); g.marktGeladen = true }
            launch { g.mehr = ohneAbbruch { ladenMehr(state, land, deutsch) }.getOrNull(); g.mehrFertig = true }
            launch {
                g.handel = ohneAbbruch { state.globusHandel(land.a3, false) }.getOrNull()
                ohneAbbruch { state.globusHandel(land.a3, true) }.getOrNull()?.let { g.handel = it }
            }
        }
    }
    // Gibt der Nutzer die Zustimmung zu Google News erst jetzt, holen sich die Schlagzeilen gleich nach (0.89)
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsState()
    val googleAus = app.tryfolio.engine.QuelleLeer.googleNewsAus().also { ausWahl.size }
    LaunchedEffect(land, googleAus, g.mehrFertig) {
        val m = g.mehr ?: return@LaunchedEffect
        if (googleAus || m.meldungen.isNotEmpty()) return@LaunchedEffect
        val neu = ohneAbbruch { state.globusMeldungen(land.a2, land.name(deutsch)) }.getOrDefault(emptyList())
        if (neu.isNotEmpty()) g.mehr = MehrDaten(m.steck, m.reihen, m.karte, m.feiertage, neu)
    }
    return g
}
