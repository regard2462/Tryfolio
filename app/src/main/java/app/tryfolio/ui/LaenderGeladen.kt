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
import app.tryfolio.engine.LaenderLaden090
import app.tryfolio.engine.LaenderMarkt
import app.tryfolio.engine.LaenderZusatz
import app.tryfolio.engine.Weltbank
import app.tryfolio.i18n.I18n
import app.tryfolio.market.ohneAbbruch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
    // [0.90] teilFertig: Steckbrief und Karte (gebuendelte Dateien) sind da, der Rest trifft nach und nach ein; mehrFertig: alles beendet
    var teilFertig by mutableStateOf(false)
    var mehrFertig by mutableStateOf(false)
    // Weltbank-Reihen: noch offen, ohne Daten beendet, insgesamt; fristUm: die Frist fuer den Hinweis ist abgelaufen
    var wbOffen by mutableStateOf(0)
    var wbAus by mutableStateOf(0)
    var wbGesamt by mutableStateOf(0)
    var fristUm by mutableStateOf(false)
    // Exporte nach Waren und Abnehmern (UN Comtrade): erst der gespeicherte Stand, dann der frisch geholte; ohne Meldung null
    var handel by mutableStateOf<LaenderZusatz.Handel?>(null)

    fun ladeStand(): LaenderLaden090.Stand = LaenderLaden090.stand(if (fristUm) LaenderLaden090.FRIST_MS else 0L, wbOffen, wbAus)
}

private fun MehrDaten.mit(
    reihen: Map<String, Weltbank.Reihe?> = this.reihen,
    feiertage: List<LaenderZusatz.Feiertag> = this.feiertage,
    meldungen: List<LaenderZusatz.Meldung> = this.meldungen,
) = MehrDaten(steck, reihen, karte, feiertage, meldungen)

// [0.90] Alles gleichzeitig, jedes Teilergebnis sofort ins Blatt: Steckbrief und Karte kommen aus gebuendelten Dateien, Feiertage und
// Schlagzeilen sind je ein Abruf, die 23 Weltbank-Reihen laufen einzeln (eine haengende Reihe haelt die anderen nicht auf).
private suspend fun ladenMehr(state: AppState, land: GlobusLand, deutsch: Boolean, g: LaenderGeladen) {
    val steck = ohneAbbruch { state.globusSteckbrief() }.getOrNull()?.get(land.a2)
    val karte = ohneAbbruch { state.globusKarte() }.getOrNull()
    g.mehr = MehrDaten(steck, emptyMap(), karte, emptyList(), emptyList())
    g.teilFertig = true
    val kennungen = LaenderZusatz.KENNUNGEN.distinct()
    g.wbGesamt = kennungen.size
    g.wbOffen = kennungen.size
    val quellen = ArrayList<Pair<String, suspend () -> Any?>>()
    quellen.add("feiertage" to suspend { ohneAbbruch { state.globusFeiertage(land.a2) }.getOrDefault(emptyList()) })
    quellen.add("meldungen" to suspend { ohneAbbruch { state.globusMeldungen(land.a2, land.name(deutsch)) }.getOrDefault(emptyList()) })
    for (k in kennungen) quellen.add("wb:$k" to suspend { state.weltbank(k) })
    LaenderLaden090.sammeln(quellen) { name, r ->
        val m = g.mehr ?: return@sammeln
        if (name == "feiertage") {
            @Suppress("UNCHECKED_CAST") val liste = r as? List<LaenderZusatz.Feiertag>
            g.mehr = m.mit(feiertage = liste.orEmpty())
        } else if (name == "meldungen") {
            @Suppress("UNCHECKED_CAST") val liste = r as? List<LaenderZusatz.Meldung>
            g.mehr = m.mit(meldungen = liste.orEmpty())
        } else {
            val reihe = r as? Weltbank.Reihe
            if (reihe != null) g.mehr = m.mit(reihen = m.reihen + (name.removePrefix("wb:") to reihe)) else g.wbAus++
            g.wbOffen--
        }
    }
}

@Composable
internal fun rememberLaenderGeladen(state: AppState, land: GlobusLand): LaenderGeladen {
    val g = remember(land) { LaenderGeladen() }
    val deutsch = I18n.locale.language == "de"
    LaunchedEffect(land) {
        coroutineScope {
            launch { g.struktur = ohneAbbruch { state.globusStruktur(land.a3) }.getOrNull(); g.struktGeladen = true }
            launch { g.markt = ohneAbbruch { state.globusMarkt(land.a2) }.getOrNull(); g.marktGeladen = true }
            launch { delay(LaenderLaden090.FRIST_MS); g.fristUm = true }
            launch { ohneAbbruch { ladenMehr(state, land, deutsch, g) }; g.mehrFertig = true; if (g.mehr == null) g.teilFertig = true }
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
        if (!g.mehrFertig || googleAus || m.meldungen.isNotEmpty()) return@LaunchedEffect
        val neu = ohneAbbruch { state.globusMeldungen(land.a2, land.name(deutsch)) }.getOrDefault(emptyList())
        if (neu.isNotEmpty()) g.mehr = m.mit(meldungen = neu)
    }
    return g
}
