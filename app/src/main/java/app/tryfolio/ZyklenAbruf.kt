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

// Abrufe fuer die Zyklen (0.88): die Reihen eines Zyklus bei FRED (frei, mit Quellenangabe) und die Verteidigungsquoten der
// Weltbank (CC BY 4.0, Daten des SIPRI). FRED verbietet das Speichern: Die Reihen bleiben nur im Arbeitsspeicher der offenen
// Ansicht (gleichzeitige Abrufe teilen sich eine Anfrage, FredAbruf), nie auf dem Geraet. Was nicht antwortet, fehlt.
internal object ZyklenAbruf {

    // Beginn der langen Reihen (FRED liefert ab dem ersten Wert)
    private val LANG = LocalDate.of(1945, 1, 1)

    const val WELTBANK_KENNZAHL = "MS.MIL.XPND.GD.ZS"

    // Zeichen der Fruehwarnung und die FRED-Reihe, die ersatzweise denselben Wert gibt
    val ERSATZ_FRED = mapOf("ZINSKURVE" to "T10Y3M", "SAHM" to "SAHMREALTIME", "HOCHZINS" to "BAMLH0A0HYM2", "STRESS" to "STLFSI4")

    fun weltbankAdresse(land: String) = "https://api.worldbank.org/v2/country/$land/indicator/$WELTBANK_KENNZAHL?format=json&per_page=100"

    // Jahreswerte der Weltbank als (Monatszahl des Januars, Wert), aelteste zuerst; Antwort: [ {Seite}, [ {date, value}, ... ] ]
    fun weltbankLesen(text: String): List<Pair<Int, Double>> = runCatching {
        val liste = (Json.parseToJsonElement(text) as? JsonArray)?.getOrNull(1) as? JsonArray ?: return emptyList()
        liste.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val v = o["value"]?.takeIf { it !is JsonNull }?.let { (it as? JsonPrimitive)?.doubleOrNull } ?: return@mapNotNull null
            val j = (o["date"] as? JsonPrimitive)?.content?.take(4)?.toIntOrNull() ?: return@mapNotNull null
            Zyklen.monat(j, 1) to v
        }.sortedBy { it.first }
    }.getOrDefault(emptyList())

    private suspend fun fred(id: String, von: LocalDate): List<Pair<Int, Double>> = runCatching {
        FredAbruf.geteilt("zyklen:$id:$von") {
            HistorieSpeicher.netz.anfrage(
                Fruehindikatoren.fredAdresse(von, id), mapOf("Accept" to "text/csv", "User-Agent" to Ersatzabrufe.KENNUNG), max = 2_000_000,
            ).takeIf { it.ok }?.text?.let(Fruehindikatoren::fredLesen)
        }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()?.let { Zyklen.monatlich(it) }.orEmpty()

    private suspend fun weltbank(land: String): List<Pair<Int, Double>> = runCatching {
        FredAbruf.geteilt("zyklen:wb:$land") {
            HistorieSpeicher.netz.anfrage(weltbankAdresse(land), mapOf("User-Agent" to Ersatzabrufe.KENNUNG), max = 500_000)
                .takeIf { it.ok }?.text?.let(::weltbankLesen)
        }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull().orEmpty()

    // Rechnet einen Zyklus mit frisch geholten Reihen. land: alpha-3 beim Zyklus der Laender. null, wenn die Hauptreihe fehlt.
    suspend fun rechne(state: AppState, d: ZyklenKatalog.Def, land: String? = null, mitAnzeichen: Boolean = true): ZyklenKatalog.Ergebnis? = coroutineScope {
        val heute = LocalDate.now(ZoneOffset.UTC)
        val kurz = heute.minusYears(4)
        val haupt = async {
            when (d.quelle) {
                ZyklenKatalog.Quelle.FRED -> fred(d.reihe, LANG)
                ZyklenKatalog.Quelle.WELTBANK -> weltbank(d.reihe)
                ZyklenKatalog.Quelle.CLI -> land?.let { fred(ZyklenKatalog.cliReihe(it), LANG) }.orEmpty()
                ZyklenKatalog.Quelle.NBER -> emptyList()
            }
        }
        val fredIds = if (!mitAnzeichen) emptyList() else ZyklenKatalog.fredReihen(d).filter { it != d.reihe || d.quelle != ZyklenKatalog.Quelle.FRED }
        val fredAndere = fredIds.map { id -> id to async { fred(id, kurz) } }
        val wbIds = if (!mitAnzeichen) emptyList() else ZyklenKatalog.weltbankReihen(d).filter { it != d.reihe || d.quelle != ZyklenKatalog.Quelle.WELTBANK }
        val wbAndere = wbIds.map { id -> id to async { weltbank(id) } }
        val brauchtZeichen = mitAnzeichen && d.anzeichen.any { it.quelle in ZyklenKatalog.ZEICHEN }
        val zeichen = async {
            if (!brauchtZeichen) emptyMap() else {
                val m = HashMap<String, Double>()
                runCatching { state.fruehwarnung() }.getOrDefault(emptyList()).forEach { m[it.schluessel.uppercase()] = it.wert }
                // Fehlt ein Zeichen der Fruehwarnung (Quelle gerade nicht erreichbar), liefert FRED denselben Wert
                for ((zeichen, id) in ERSATZ_FRED) {
                    if (zeichen in m || d.anzeichen.none { it.quelle == zeichen }) continue
                    fred(id, kurz).lastOrNull()?.second?.let { m[zeichen] = it }
                }
                if (d.anzeichen.any { it.quelle == ZyklenKatalog.NYFED }) {
                    val r = runCatching { state.nyFedRezession() }.getOrNull() ?: nyFedRezessionBekannt()
                    r?.let { app.tryfolio.engine.RezessionNyFed.aktuell(it) }?.let { m[ZyklenKatalog.NYFED] = it.second }
                }
                m
            }
        }
        val h = haupt.await()
        val reihen = HashMap<String, List<Pair<Int, Double>>>()
        fredAndere.forEach { (id, a) -> reihen[id] = a.await() }
        wbAndere.forEach { (id, a) -> reihen["WB:$id"] = a.await() }
        // Die Hauptreihe dient auch den Anzeichen, die dieselbe Kennung nennen
        if (d.quelle == ZyklenKatalog.Quelle.FRED) reihen[d.reihe] = h
        if (d.quelle == ZyklenKatalog.Quelle.WELTBANK) reihen["WB:${d.reihe}"] = h
        val daten = ZyklenKatalog.Daten(reihen, zeichen.await())
        val datei = nyFedRezessionBekannt()
        val rezessionen = ZyklenKatalog.nberListe(Weisheiten.NBER, datei)
        val jetzt = Zyklen.monat(heute.year, heute.monthValue)
        if (d.quelle != ZyklenKatalog.Quelle.NBER && h.isEmpty()) null
        else ZyklenKatalog.rechne(d, h, daten, rezessionen, jetzt, land)
    }
}
