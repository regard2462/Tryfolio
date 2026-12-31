package app.tryfolio

import app.tryfolio.engine.BrokerExport
import app.tryfolio.engine.FlexAbgleich
import app.tryfolio.engine.FlexAbruf
import app.tryfolio.engine.FlexBericht
import app.tryfolio.market.Symbols
import app.tryfolio.engine.TradeRepublicImport
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.plattform.Plattform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

// Reconciliation of the portfolio with the Flex report of Interactive Brokers (0.78): fetch the report, assign securities, compute
// a proposal and show it. Booked only after confirmation (uebernehmen). Token and query number come from the
// settings (vault), go only to the broker's host and appear in no message.
class FlexLauf(private val state: AppState, private val scope: CoroutineScope) {

    sealed interface Stand {
        data object Ruht : Stand
        data object Laedt : Stand
        // Token or query number missing.
        data object OhneZugang : Stand
        data class Meldung(val text: String) : Stand
        // hinweis: line above the preview, for instance after a change to the portfolio.
        data class Vorschau(val plan: FlexAbgleich.Plan, val hinweis: String = "") : Stand
    }

    private val _stand = MutableStateFlow<Stand>(Stand.Ruht)
    val stand: StateFlow<Stand> = _stand

    private val netz by lazy { MarketApi() }
    private val abruf by lazy {
        FlexAbruf(
            holen = { url -> netz.bytes(url, mapOf("Accept" to "application/xml, text/xml, */*"), max = MAX_BYTES)?.decodeToString() },
            uhr = { System.currentTimeMillis() },
            warten = { delay(it) },
        )
    }

    private var job: Job? = null
    // Report and assignment of the shown preview, to recompute it on the current portfolio before booking
    private var gelesen: Pair<FlexBericht.Bericht, Map<String, String>>? = null

    // still: reconciliation at startup; shows something only if the report differs from the portfolio.
    fun startUp(still: Boolean = false) {
        if (job?.isActive == true) return
        job = scope.launch {
            val s = state.settings.flow.first()
            if (s.flexToken.isBlank() || s.flexAbfrage.isBlank()) { if (!still) _stand.value = Stand.OhneZugang; return@launch }
            if (!still) _stand.value = Stand.Laedt
            val ergebnis = runCatching { readFrom(s.flexToken, s.flexAbfrage) }.getOrNull()
            ensureActive()
            // Cancelled (closed) or at startup without a result: show nothing
            if (still && ergebnis !is Stand.Vorschau) return@launch
            if (still && (ergebnis as Stand.Vorschau).plan.let { it.leer && it.offen.isEmpty() }) return@launch
            _stand.value = ergebnis ?: Stand.Meldung(S.flex("f.unlesbar"))
        }
    }

    private suspend fun readFrom(token: String, abfrage: String): Stand {
        val xml = when (val e = abruf.reportOf(token, abfrage)) {
            is FlexAbruf.Ergebnis.Ok -> e.xml
            is FlexAbruf.Ergebnis.Fehler -> return Stand.Meldung(S.flex("f." + e.art.name, listOf(e.code.toString())))
            FlexAbruf.Ergebnis.KeineAntwort -> return Stand.Meldung(S.flex("f.netz"))
            FlexAbruf.Ergebnis.Eingabe -> return Stand.Meldung(S.flex("f.eingabe"))
        }
        val bericht = withContext(Dispatchers.Default) { FlexBericht.readFrom(xml) } ?: return Stand.Meldung(S.flex("f.unlesbar"))
        val kuerzel = assignSymbols(FlexAbgleich.wantedInstruments(bericht))
        gelesen = bericht to kuerzel
        return Stand.Vorschau(withContext(Dispatchers.Default) { FlexAbgleich.planOf(bericht, kuerzel, state.account.value, System.currentTimeMillis()) })
    }

    // Symbol of the app per security: ISIN via the catalog, otherwise via search; crypto as pair against euro. Without ISIN
    // nothing is assigned, because the same exchange symbol means a different security on other venues.
    private suspend fun assignSymbols(gesucht: List<FlexAbgleich.Gesucht>): Map<String, String> {
        val katalog = Symbols.all.filter { it.isin.isNotBlank() }.associate { it.isin to it.symbol }
        val gleichzeitig = Semaphore(6)
        return coroutineScope {
            gesucht.map { g ->
                async {
                    gleichzeitig.withPermit {
                        if (g.klasse == "CRYPTO") {
                            val k = TradeRepublicImport.cryptoTicker(g.schluessel)
                            "$k-EUR".takeIf { c -> runCatching { state.market.snapshot(listOf(c))[c]?.price ?: 0.0 }.getOrDefault(0.0) > 0 }?.let { k to it }
                        } else if (BrokerExport.looksLikeIsin(g.schluessel)) {
                            (katalog[g.schluessel] ?: runCatching { state.lookupSymbolByIsin(g.schluessel) }.getOrNull())?.let { g.schluessel to it }
                        } else null
                    }
                }
            }.awaitAll().filterNotNull().toMap()
        }
    }

    // Book the proposal. If the portfolio has changed since the preview such that the proposal turns out differently,
    // the new preview appears instead of a booking.
    fun takeOver() {
        val v = _stand.value as? Stand.Vorschau ?: return
        val (bericht, kuerzel) = gelesen ?: return
        val neu = runCatching { FlexAbgleich.planOf(bericht, kuerzel, state.account.value, System.currentTimeMillis()) }.getOrNull()
        if (neu == null) { _stand.value = Stand.Meldung(S.flex("f.unlesbar")); return }
        if (neu.unterschiede != v.plan.unterschiede || neu.buchungen != v.plan.buchungen || neu.einzahlung != v.plan.einzahlung) {
            _stand.value = Stand.Vorschau(neu, S.flex("depotGeaendert"))
            return
        }
        if (neu.leer) { closeIt(); return }
        if (state.applySyncedAccount(neu.konto)) state.showToast(S.flex("fertig"))
        closeIt()
    }

    fun closeIt() {
        job?.cancel()
        gelesen = null
        _stand.value = Stand.Ruht
    }

    // At startup, if switched on: at most every six hours and never while the app is locked.
    suspend fun onAppStart() {
        if (!Plattform.kursabruf || state.store.gesperrt.value) return
        val s = state.settings.flow.first()
        if (!s.flexBeimStart || s.flexToken.isBlank() || s.flexAbfrage.isBlank()) return
        val jetzt = System.currentTimeMillis()
        if (jetzt - s.flexZuletzt in 0 until START_ABSTAND_MS) return
        state.settings.update { it.copy(flexZuletzt = jetzt) }
        startUp(still = true)
    }

    private companion object {
        const val MAX_BYTES = 16_000_000
        const val START_ABSTAND_MS = 6 * 3_600_000L
    }
}
