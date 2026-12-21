package app.tryfolio

import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.Weisheiten
import app.tryfolio.engine.Zyklen
import app.tryfolio.engine.ZyklenKatalog
import app.tryfolio.market.Ersatzabrufe
import app.tryfolio.market.FredAbruf
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.time.LocalDate
import java.time.ZoneOffset

// Fetches for the cycles (0.88): the series of a cycle at FRED (free, with attribution) and the defense ratios of the
// World Bank (CC BY 4.0, SIPRI data). FRED forbids storing: the series stay only in the working memory of the open
// view (concurrent fetches share one request, FredAbruf), never on the device. What does not respond is missing.
internal object ZyklenAbruf {

    // Start of the long series (FRED delivers from the first value)
    private val LANG = LocalDate.of(1945, 1, 1)

    const val WELTBANK_KENNZAHL = "MS.MIL.XPND.GD.ZS"

    // Signs of the early warning and the FRED series that gives the same value as a substitute
    val ERSATZ_FRED = mapOf("ZINSKURVE" to "T10Y3M", "SAHM" to "SAHMREALTIME", "HOCHZINS" to "BAMLH0A0HYM2", "STRESS" to "STLFSI4")

    fun worldBankUrl(land: String) = "https://api.worldbank.org/v2/country/$land/indicator/$WELTBANK_KENNZAHL?format=json&per_page=100"

    // Annual values of the World Bank as (month number of January, value), oldest first; response: [ {Seite}, [ {date, value}, ... ] ]
    fun parseWorldBank(text: String): List<Pair<Int, Double>> = runCatching {
        val liste = (Json.parseToJsonElement(text) as? JsonArray)?.getOrNull(1) as? JsonArray ?: return emptyList()
        liste.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val v = o["value"]?.takeIf { it !is JsonNull }?.let { (it as? JsonPrimitive)?.doubleOrNull } ?: return@mapNotNull null
            val j = (o["date"] as? JsonPrimitive)?.content?.take(4)?.toIntOrNull() ?: return@mapNotNull null
            Zyklen.monthOf(j, 1) to v
        }.sortedBy { it.first }
    }.getOrDefault(emptyList())

    private suspend fun fredAnnualSeries(id: String, von: LocalDate): List<Pair<Int, Double>> = runCatching {
        FredAbruf.geteilt("zyklen:$id:$von") {
            HistorieSpeicher.netz.buildRequest(
                Fruehindikatoren.fredUrl(von, id), mapOf("Accept" to "text/csv", "User-Agent" to Ersatzabrufe.KENNUNG), max = 2_000_000,
            ).takeIf { it.ok }?.text?.let(Fruehindikatoren::parseFredSeries)
        }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()?.let { Zyklen.monthlySeries(it) }.orEmpty()

    private suspend fun worldBankSeries(land: String): List<Pair<Int, Double>> = runCatching {
        FredAbruf.geteilt("zyklen:wb:$land") {
            HistorieSpeicher.netz.buildRequest(worldBankUrl(land), mapOf("User-Agent" to Ersatzabrufe.KENNUNG), max = 500_000)
                .takeIf { it.ok }?.text?.let(::parseWorldBank)
        }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull().orEmpty()

    // Computes a cycle with freshly fetched series. land: alpha-3 for the cycle of the countries. null if the main series is missing.
    suspend fun computeCycle(state: AppState, d: ZyklenKatalog.Def, land: String? = null, mitAnzeichen: Boolean = true): ZyklenKatalog.Ergebnis? = coroutineScope {
        val heute = LocalDate.now(ZoneOffset.UTC)
        val kurz = heute.minusYears(4)
        val haupt = async {
            when (d.quelle) {
                ZyklenKatalog.Quelle.FRED -> fredAnnualSeries(d.reihe, LANG)
                ZyklenKatalog.Quelle.WELTBANK -> worldBankSeries(d.reihe)
                ZyklenKatalog.Quelle.CLI -> land?.let { fredAnnualSeries(ZyklenKatalog.cliSeriesId(it), LANG) }.orEmpty()
                ZyklenKatalog.Quelle.NBER -> emptyList()
            }
        }
        val fredIds = if (!mitAnzeichen) emptyList() else ZyklenKatalog.fredSeriesIds(d).filter { it != d.reihe || d.quelle != ZyklenKatalog.Quelle.FRED }
        val fredAndere = fredIds.map { id -> id to async { fredAnnualSeries(id, kurz) } }
        val wbIds = if (!mitAnzeichen) emptyList() else ZyklenKatalog.worldBankSeriesIds(d).filter { it != d.reihe || d.quelle != ZyklenKatalog.Quelle.WELTBANK }
        val wbAndere = wbIds.map { id -> id to async { worldBankSeries(id) } }
        val brauchtZeichen = mitAnzeichen && d.anzeichen.any { it.quelle in ZyklenKatalog.ZEICHEN }
        val zeichen = async {
            if (!brauchtZeichen) emptyMap() else {
                val m = HashMap<String, Double>()
                runCatching { state.earlyWarning() }.getOrDefault(emptyList()).forEach { m[it.schluessel.uppercase()] = it.wert }
                // If a sign of the early warning is missing (source currently not reachable), FRED delivers the same value
                for ((zeichen, id) in ERSATZ_FRED) {
                    if (zeichen in m || d.anzeichen.none { it.quelle == zeichen }) continue
                    fredAnnualSeries(id, kurz).lastOrNull()?.second?.let { m[zeichen] = it }
                }
                if (d.anzeichen.any { it.quelle == ZyklenKatalog.NYFED }) {
                    val r = runCatching { state.nyFedRecession() }.getOrNull() ?: knownNyFedRecession()
                    r?.let { app.tryfolio.engine.RezessionNyFed.currentOne(it) }?.let { m[ZyklenKatalog.NYFED] = it.second }
                }
                m
            }
        }
        val h = haupt.await()
        val reihen = HashMap<String, List<Pair<Int, Double>>>()
        fredAndere.forEach { (id, a) -> reihen[id] = a.await() }
        wbAndere.forEach { (id, a) -> reihen["WB:$id"] = a.await() }
        // The main series also serves the indicators that name the same identifier
        if (d.quelle == ZyklenKatalog.Quelle.FRED) reihen[d.reihe] = h
        if (d.quelle == ZyklenKatalog.Quelle.WELTBANK) reihen["WB:${d.reihe}"] = h
        val daten = ZyklenKatalog.Daten(reihen, zeichen.await())
        val datei = knownNyFedRecession()
        val rezessionen = ZyklenKatalog.nberRecessionList(Weisheiten.NBER, datei)
        val jetzt = Zyklen.monthOf(heute.year, heute.monthValue)
        if (d.quelle != ZyklenKatalog.Quelle.NBER && h.isEmpty()) null
        else ZyklenKatalog.computeCycle(d, h, daten, rezessionen, jetzt, land)
    }
}
