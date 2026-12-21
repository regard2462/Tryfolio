package app.tryfolio.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Uhr
import app.tryfolio.i18n.UnternehmenTexte
import app.tryfolio.market.FirmaEmissionen
import app.tryfolio.market.FirmaEntlassungen
import app.tryfolio.market.FirmaPatente
import app.tryfolio.market.SecInsider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope

// Block „Unternehmen“ on the security page of a stock: collapsed a header row with the topics that exist, expanded
// the building blocks one below another. Each building block has its own load entry directly before its rows. A shared load entry
// at the top of the block would be discarded when scrolling out of view, and cards finishing later would never report their model.

// Order of the building blocks in the block
internal enum class UnternehmenThema { STANDORTE, GESCHICHTE, AUFTRAG, PRUEFER, RECHT, ENTLASSUNGEN, PATENTE, EMISSIONEN, STAATSGELD }

// Starts a fetch in the page's scope as long as it is not finished. It keeps running when the loading entry scrolls out of
// view. If it ended without a result (no network), the next call restarts it; a running one does not start twice.
internal fun SeitenMerker.abrufBisFertig(schluessel: String, fertig: () -> Boolean, block: suspend CoroutineScope.() -> Unit) {
    if (fertig() || bereich == null) return
    val laeuft = zustand<Boolean>("$schluessel/laeuft") { false }
    if (laeuft.value) return
    val zaehler = zustand<Int>("$schluessel/n") { 0 }
    laeuft.value = true
    zaehler.value = zaehler.value + 1
    starte("$schluessel#${zaehler.value}") {
        try {
            coroutineScope { block() }
        } finally {
            laeuft.value = false
        }
    }
}

// Topics that the block names: those that can exist for this stock, without those where a finished fetch found nothing.
// Layoffs and issuances are bundled with the app and are already known exactly while collapsed (without network); the fetches of the
// others only start in the expanded block.
@Composable
internal fun rememberUnternehmenThemen(
    state: AppState, symbol: String, name: String, langerName: String?,
    aktie: Boolean, usWert: Boolean, extern: Boolean, merker: SeitenMerker,
    // false: all possible topics, including those whose fetch came up empty (for the load entries)
    pruefeLeer: Boolean = true,
): List<UnternehmenThema> {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val moeglich = aktie && !extern

    val entl = merker.zustand<FirmaEntlassungen.Auswertung?>("fu/entl") { null }
    val entlGelesen = merker.zustand("fu/entl/gelesen") { false }
    val emi = merker.zustand<FirmaEmissionen.Stand?>("fu/emi") { null }
    val emiGelesen = merker.zustand("fu/emi/gelesen") { false }
    LaunchedEffect(symbol, moeglich) {
        if (!moeglich) return@LaunchedEffect
        if (!entlGelesen.value) {
            entl.value = entlassungenLesen(state, symbol)
            entlGelesen.value = true
        }
        if (!emiGelesen.value) {
            emi.value = emissionenLesen(symbol, name, langerName)
            emiGelesen.value = true
        }
    }
    if (!moeglich) return emptyList()

    // A building block without data: fetch finished, but no model reported
    fun leer(geladen: String, modell: String): Boolean =
        pruefeLeer && merker.zustand(geladen) { false }.value && merker.zustand<ListenModell?>("modell/$modell") { null }.value == null

    val sec = usWert && SecInsider.kennung(settings.secKontakt) != null
    val letztes = Uhr.heute().year - 1
    val patNamen = merker.zustand<List<String>?>("fu/pat/namen") { null }.value
    val patJahre = merker.zustand<Map<Int, Int>>("fu/pat/jahre") { emptyMap() }.value
    return buildList {
        if (!leer("standorte/geladen", "standorte")) add(UnternehmenThema.STANDORTE)
        if (!leer("geschichte/geladen", "geschichte")) add(UnternehmenThema.GESCHICHTE)
        if (sec && !leer("fa-ab/$symbol/geladen", "fa-auftrag")) add(UnternehmenThema.AUFTRAG)
        if (sec && !leer("fa-pr/$symbol/geladen", "fa-pruefer")) add(UnternehmenThema.PRUEFER)
        // Lawsuits and rulings (EU courts, CMA, Department of Justice) exist even without SEC access and for companies outside the USA
        if (!leer("fa-rs/$symbol/geladen", "fa-recht")) add(UnternehmenThema.RECHT)
        if (!(entlGelesen.value && entl.value == null)) add(UnternehmenThema.ENTLASSUNGEN)
        if (settings.keyUspto.isNotBlank() && !(patNamen != null && FirmaPatente.kern(patJahre.toList(), letztes) == null)) add(UnternehmenThema.PATENTE)
        if (!(emiGelesen.value && emi.value == null)) add(UnternehmenThema.EMISSIONEN)
        if (!leer("fa-sg/$symbol/geladen", "fa-staatsgeld")) add(UnternehmenThema.STAATSGELD)
    }
}

// Header and building blocks of the block as entries of the page. Without a topic the block is omitted.
internal fun LazyListScope.unternehmenAbschnitt(
    themen: List<UnternehmenThema>, moegliche: List<UnternehmenThema>, offen: Boolean, umschalten: () -> Unit,
    state: AppState, symbol: String, firma: String, name: String, langerName: String?,
    onOpenRoute: (String) -> Unit, merker: SeitenMerker,
    profil: app.tryfolio.market.MarketApi.Profile? = null,
) {
    if (themen.isEmpty()) return
    item(key = "unternehmen") {
        AufklappKopf(
            UnternehmenTexte.t("titel"),
            UnternehmenTexte.unter(themen.map { UnternehmenTexte.t("t." + it.name) }),
            offen, onClick = umschalten,
        )
    }
    if (!offen) return
    // The building blocks are subcategories of „Unternehmen“: headings one step smaller (LocalUnterkategorie)
    UnterkategorieScope(this).bausteine(moegliche, themen, state, symbol, firma, name, langerName, onOpenRoute, merker, profil)
}

private fun LazyListScope.bausteine(
    moegliche: List<UnternehmenThema>, themen: List<UnternehmenThema>,
    state: AppState, symbol: String, firma: String, name: String, langerName: String?,
    onOpenRoute: (String) -> Unit, merker: SeitenMerker,
    profil: app.tryfolio.market.MarketApi.Profile?,
) {
    // Load entries for all possible topics: a card only reports its model after the finished fetch. If its entry were dropped
    // as soon as the fetch is finished and no model is there yet, it would never report it. Without a model the entry stays empty.
    // They all stand before the gate and have no height.
    for (thema in moegliche) {
        when (thema) {
            UnternehmenThema.STANDORTE -> item(key = "standorte-lader", contentType = "lader") { StandorteKarte(state, symbol, firma, onOpenRoute, merker) }
            UnternehmenThema.GESCHICHTE -> item(key = "geschichte-lader", contentType = "lader") { GeschichteKarte(state, symbol, firma, merker) }
            UnternehmenThema.AUFTRAG -> item(key = "auftrag-lader", contentType = "lader") { AuftragsbestandKarte(state, symbol, merker) }
            UnternehmenThema.PRUEFER -> item(key = "pruefer-lader", contentType = "lader") { PrueferKarte(state, symbol, merker) }
            UnternehmenThema.RECHT -> item(key = "recht-lader", contentType = "lader") { RechtsstreitKarte(state, symbol, firma, merker) }
            UnternehmenThema.STAATSGELD -> item(key = "staatsgeld-lader", contentType = "lader") { StaatsgeldKarte(state, symbol, name, langerName, profil, merker) }
            else -> {}
        }
    }
    // Gate: only when the fetches are finished (or after three seconds) do all building blocks appear in fixed order,
    // instead of later-finishing ones pushing the earlier ones down.
    val ladezustaende = buildList {
        add("standorte/geladen"); add("geschichte/geladen")
        add("fa-ab/$symbol/geladen"); add("fa-pr/$symbol/geladen"); add("fa-rs/$symbol/geladen"); add("fa-sg/$symbol/geladen")
    }
    item(key = "unternehmen-tor", contentType = "lader") { BlockTorLader(merker, "unternehmen", ladezustaende) }
    if (!merker.torOffen("unternehmen")) return
    for (thema in moegliche) {
        when (thema) {
            UnternehmenThema.STANDORTE -> listenAbschnitt(merker, "standorte")
            UnternehmenThema.GESCHICHTE -> listenAbschnitt(merker, "geschichte")
            UnternehmenThema.AUFTRAG -> listenAbschnitt(merker, "fa-auftrag")
            UnternehmenThema.PRUEFER -> listenAbschnitt(merker, "fa-pruefer")
            UnternehmenThema.RECHT -> listenAbschnitt(merker, "fa-recht")
            // Header and rows of these three are in the same entry as their loading
            UnternehmenThema.ENTLASSUNGEN -> if (thema in themen) item(key = "firma-entlassungen", contentType = "firma") { EntlassungenKarte(state, symbol, merker) }
            UnternehmenThema.PATENTE -> if (thema in themen) item(key = "firma-patente", contentType = "firma") { PatenteKarte(state, symbol, name, langerName, merker) }
            UnternehmenThema.EMISSIONEN -> if (thema in themen) item(key = "firma-emissionen", contentType = "firma") { EmissionenKarte(symbol, name, langerName, merker) }
            UnternehmenThema.STAATSGELD -> listenAbschnitt(merker, "fa-staatsgeld")
        }
    }
}
