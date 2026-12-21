package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test

// Real probe for the reconciliation of the house against its own holdings. Runs only with HAUS_LIVE=1 (otherwise skipped, no network).
// Verdicts and holders come live from Yahoo (the app's fetch, two seconds pause, on a missing response the probe of the stock ends).
// The houses' holdings for Q1 and Q2 2026 come from the SEC's Form 13F Data Sets (HAUS_PROBE, extracted beforehand, only for
// the probe). HAUS_AUSGABE names the output file. HAUS_REPLAY: reference date of the look back (YYYY-MM-DD) on which the 13F for Q2 was already
// available; without it only today's holder lists.
class Fassung0712HausGegenlaufLive {
    private val symbole = (System.getenv("HAUS_SYMBOLE") ?: "AAPL,NVDA,TSLA,INTC,AAMI").split(",").map { it.trim() }.filter { it.isNotEmpty() }

    private fun ms(s: String) = LocalDate.parse(s).toEpochDay() * 86_400_000L
    private fun tag(ms: Long) = LocalDate.ofEpochDay(Math.floorDiv(ms, 86_400_000L)).toString()

    @Test
    fun probe() {
        assumeTrue(System.getenv("HAUS_LIVE") == "1")
        val aus = StringBuilder()
        val api = MarketApi()
        val probe = System.getenv("HAUS_PROBE")?.let { Json.parseToJsonElement(File(it).readText()).jsonObject }
        val replay = System.getenv("HAUS_REPLAY")?.let { ms(it) }
        val heute = System.currentTimeMillis()
        for (sym in symbole) {
            aus.appendLine("== $sym")
            // Raw responses from Yahoo (fetched beforehand, quoteSummary with upgradeDowngradeHistory and institutionOwnership)
            val roh = File(System.getenv("HAUS_YAHOO") ?: ".", "yahoo-$sym.json").takeIf { it.exists() }?.readText()
            if (roh == null) { aus.appendLine("keine Antwort von Yahoo"); continue }
            val h = app.tryfolio.market.Halter.parse(roh)
            val hist = (Json.parseToJsonElement(roh).jsonObject["quoteSummary"]!!.jsonObject["result"]!!.jsonArray[0].jsonObject["upgradeDowngradeHistory"]!!.jsonObject["history"]!!.jsonArray)
            val v = object { val urteile = hist.map { e ->
                val o = e.jsonObject
                Analystenbilanz.Urteil(o["firm"]!!.jsonPrimitive.content.trim(), o["epochGradeDate"]!!.jsonPrimitive.content.toLong() * 1000L,
                    o["toGrade"]?.jsonPrimitive?.content.orEmpty(), o["fromGrade"]?.jsonPrimitive?.content.orEmpty(), o["action"]?.jsonPrimitive?.content.orEmpty())
            } }
            val urteile = v.urteile
            aus.appendLine("Urteile: ${urteile.size}, juengstes ${urteile.maxOfOrNull { it.zeit }?.let { tag(it) }}")
            fun zeige(titel: String, jetzt: Long, bestaende: List<HausGegenlauf.Bestand>) {
                val haltungen = HausGegenlauf.haltungen(urteile, jetzt)
                val inListe = haltungen.filter { HausListe.finde(it.haus) != null }
                aus.appendLine("$titel (Stand ${tag(jetzt)}): ${haltungen.size} Haeuser mit Haltung, davon ${inListe.size} in der Liste: " +
                    inListe.joinToString { (if (it.richtung > 0) "+" else "-") + it.haus })
                val f = HausGegenlauf.faelle(urteile, bestaende, jetzt)
                if (f.isEmpty()) aus.appendLine("  keine Faelle")
                f.forEach {
                    aus.appendLine("  FALL ${it.haus}: ${if (it.kauft) "Kaufen" else "Verkaufen"} (${it.empfehlung}) am ${tag(it.zeit)}, ${HausGegenlauf.quartalName(it.stichtag)} " +
                        "${it.prozent?.let { p -> "%.1f %%".format(p) } ?: "neu"}, Betrag ${"%.0f".format(it.betrag / 1e6)} Mio. Dollar, Quelle ${it.quelle}")
                }
            }
            // Holder lists from Yahoo (last reported quarter, top 10)
            val yahoo = h?.halter.orEmpty().mapNotNull { HausGegenlauf.ausHalter(it.name, it.stichtag, it.stueck, it.wert, it.aenderung, HausGegenlauf.Quelle.YAHOO) }
            aus.appendLine("Yahoo-Halter: ${h?.halter?.size ?: 0}, davon mit Aenderung ${yahoo.size}, Stichtag ${h?.halter?.maxOfOrNull { it.stichtag }?.let { tag(it) }}")
            aus.appendLine("  Haeuser unter den Top 10 mit Eintrag der Liste: " + h?.halter.orEmpty().filter { HausListe.finde(it.name) != null }
                .joinToString { it.name + " " + (it.aenderung?.let { a -> "%.1f %%".format(a) } ?: "-") })
            zeige("Heute, nur Yahoo-Halter", heute, yahoo)
            // Look back with the houses' 13F holdings for Q1 and Q2
            if (probe != null && replay != null) {
                val kurs = { stichtag: String -> (probe["kurs"] as? JsonObject)?.get("$stichtag|$sym")?.jsonPrimitive?.doubleOrNull ?: 0.0 }
                val bestaende = ArrayList<HausGegenlauf.Bestand>()
                for (haus in HausListe.LISTE) {
                    val je = probe[haus.cik]?.jsonObject ?: continue
                    val sums = je.entries.map { (st, o) ->
                        val ob = o.jsonObject
                        HausGegenlauf.QuartalSumme(st, ob["zeilen"]!!.jsonPrimitive.content.toInt(), ob[sym]?.jsonPrimitive?.doubleOrNull ?: 0.0)
                    }
                    val a = HausGegenlauf.aenderungen(sums, kurs)
                    if (a.isNotEmpty()) bestaende += HausGegenlauf.Bestand(haus.name, a)
                }
                zeige("Rueckschau mit 13F Q1/Q2", replay, bestaende + yahoo.filter { false })
            }
        }
        File(System.getenv("HAUS_AUSGABE") ?: "haus-live.txt").writeText(aus.toString())
    }
}
