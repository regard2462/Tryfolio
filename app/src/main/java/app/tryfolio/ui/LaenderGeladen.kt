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
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// [Country sheet 0.70] What the country sheet loads for a country, in one place: header, economy, market and the sections country,
// trade, society share the same data, each source is fetched once (AppState caches them).

// Everything the sections country, trade, society, state, energy, holidays and headlines show; without network parts are empty.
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
    // [0.90] teilFertig: fact sheet and map (bundled files) are there, the rest arrives bit by bit; mehrFertig: everything finished
    var teilFertig by mutableStateOf(false)
    var mehrFertig by mutableStateOf(false)
    // World Bank series: still open, finished without data, total; fristUm: the deadline for the note has passed
    var wbOffen by mutableStateOf(0)
    var wbAus by mutableStateOf(0)
    var wbGesamt by mutableStateOf(0)
    var fristUm by mutableStateOf(false)
    // Exports by goods and buyers (UN Comtrade): first the stored state, then the freshly fetched one; null without a report
    var handel by mutableStateOf<LaenderZusatz.Handel?>(null)

    fun countryLoadState(): LaenderLaden090.Stand = LaenderLaden090.stateOf(if (fristUm) LaenderLaden090.FRIST_MS else 0L, wbOffen, wbAus)
}

private fun MehrDaten.mit(
    reihen: Map<String, Weltbank.Reihe?> = this.reihen,
    feiertage: List<LaenderZusatz.Feiertag> = this.feiertage,
    meldungen: List<LaenderZusatz.Meldung> = this.meldungen,
) = MehrDaten(steck, reihen, karte, feiertage, meldungen)

// [0.90] Everything at once, each partial result into the sheet immediately: fact sheet and map come from bundled files, holidays and
// headlines are one fetch each, the 23 World Bank series run individually (a hanging series does not hold up the others).
private suspend fun loadMoreCountryData(state: AppState, land: GlobusLand, deutsch: Boolean, g: LaenderGeladen) {
    val steck = rethrowCancellation { state.globeFactSheets() }.getOrNull()?.get(land.a2)
    val karte = rethrowCancellation { state.globeMap() }.getOrNull()
    g.mehr = MehrDaten(steck, emptyMap(), karte, emptyList(), emptyList())
    g.teilFertig = true
    val kennungen = LaenderZusatz.KENNUNGEN.distinct()
    g.wbGesamt = kennungen.size
    g.wbOffen = kennungen.size
    val quellen = ArrayList<Pair<String, suspend () -> Any?>>()
    quellen.add("feiertage" to suspend { rethrowCancellation { state.globeHolidays(land.a2) }.getOrDefault(emptyList()) })
    quellen.add("meldungen" to suspend { rethrowCancellation { state.globeNewsItems(land.a2, land.name(deutsch)) }.getOrDefault(emptyList()) })
    for (k in kennungen) quellen.add("wb:$k" to suspend { state.worldBankSeries(k) })
    LaenderLaden090.collectAll(quellen) { name, r ->
        val m = g.mehr ?: return@collectAll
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
internal fun rememberCountryData(state: AppState, land: GlobusLand): LaenderGeladen {
    val g = remember(land) { LaenderGeladen() }
    val deutsch = I18n.locale.language == "de"
    LaunchedEffect(land) {
        coroutineScope {
            launch { g.struktur = rethrowCancellation { state.globeStructure(land.a3) }.getOrNull(); g.struktGeladen = true }
            launch { g.markt = rethrowCancellation { state.globeMarket(land.a2) }.getOrNull(); g.marktGeladen = true }
            launch { delay(LaenderLaden090.FRIST_MS); g.fristUm = true }
            launch { rethrowCancellation { loadMoreCountryData(state, land, deutsch, g) }; g.mehrFertig = true; if (g.mehr == null) g.teilFertig = true }
            launch {
                g.handel = rethrowCancellation { state.globeTrade(land.a3, false) }.getOrNull()
                rethrowCancellation { state.globeTrade(land.a3, true) }.getOrNull()?.let { g.handel = it }
            }
        }
    }
    // If the user only now consents to Google News, the headlines are fetched right away (0.89)
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsState()
    val googleAus = app.tryfolio.engine.QuelleLeer.isGoogleNewsOff().also { ausWahl.size }
    LaunchedEffect(land, googleAus, g.mehrFertig) {
        val m = g.mehr ?: return@LaunchedEffect
        if (!g.mehrFertig || googleAus || m.meldungen.isNotEmpty()) return@LaunchedEffect
        val neu = rethrowCancellation { state.globeNewsItems(land.a2, land.name(deutsch)) }.getOrDefault(emptyList())
        if (neu.isNotEmpty()) g.mehr = m.mit(meldungen = neu)
    }
    return g
}
