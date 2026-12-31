package app.tryfolio.market

import app.tryfolio.engine.Splits
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

// Company history as a timeline: events from Wikidata (founding, IPO, predecessors and successors, owners,
// subsidiaries over time, names, tickers, headquarters, CEO), from the SEC's list (former names), from stock splits and from the
// 8-K (takeovers, management changes, bankruptcy). Pure functions; the fetch is in FirmaHintergrundLader.kt.
// An event carries only type and values, the text is created in the UI (bilingual).
object FirmaGeschichte {
    enum class Art {
        GRUENDUNG, BOERSENGANG, VORGAENGER, NACHFOLGER, EIGNER, MUTTER, MUTTER_ENDE, NEUE_TOCHTER, TOCHTER_ENDE, NAME, KUERZEL, SITZ,
        CEO, SPLIT, AUFLOESUNG, DEAL_ANGEKUENDIGT, DEAL_ANGEBOT, DEAL_ABGESCHLOSSEN, FUEHRUNG, INSOLVENZ,
        // Index: a is the name of the index
        INDEX_AUFNAHME, INDEX_STREICHUNG,
    }

    // tag: YYYY, YYYY-MM or YYYY-MM-DD. a and b: values depending on the type (name, ticker, ratio, price), link: source.
    @Serializable
    class Ereignis(val art: Art, val tag: String, val a: String = "", val b: String = "", val link: String = "") {
        val jahr: Int get() = tag.take(4).toIntOrNull() ?: 0
        val taggenau: Boolean get() = tag.length == 10
    }

    @Serializable
    class Daten(val abgerufen: Long = 0L, val kennung: String = "", val ereignisse: List<Ereignis> = emptyList())

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun writeOut(d: Daten): String = json.encodeToString(Daten.serializer(), d)

    fun readFrom(text: String): Daten? = runCatching { json.decodeFromString(Daten.serializer(), text) }.getOrNull()

    // ------------------------------------------------------------ Reading Wikidata

    // Properties that eventsFromWikidata reads (fetched individually, see WikidataAnspruch)
    val EIGENSCHAFTEN = listOf("P571", "P414", "P1365", "P1366", "P127", "P749", "P355", "P1448", "P159", "P169", "P576", "P361")

    fun entityUrl(id: String) = "https://www.wikidata.org/wiki/Special:EntityData/$id.json"

    fun pageFor(id: String) = "https://www.wikidata.org/wiki/$id"

    // A statement: value (identifier of an item, text or number) with the time details and qualifiers
    class Aussage(
        val id: String?, val text: String?, val start: String?, val ende: String?, val punkt: String?, val anteil: Double?, val ticker: String?,
    ) {
        val zeit: String? get() = punkt ?: start ?: ende
    }

    fun parseClaim(antwort: String, id: String): JsonObject? = runCatching {
        Json.parseToJsonElement(antwort).jsonObject["entities"]?.jsonObject?.get(id)?.jsonObject?.get("claims")?.jsonObject
    }.getOrNull()

    // "+1980-12-00T00:00:00Z" with precision 10 (month): "1980-12"; precision 9 (year): "1980". Before Christ: null.
    internal fun timeOf(wert: JsonObject?): String? {
        val z = wert?.get("time")?.jsonPrimitive?.contentOrNull ?: return null
        val m = Regex("^\\+?(\\d{1,4})-(\\d{2})-(\\d{2})").find(z) ?: return null
        val genau = wert["precision"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 9
        val j = m.groupValues[1].toInt()
        if (j <= 0) return null
        val mo = m.groupValues[2].toInt(); val t = m.groupValues[3].toInt()
        val jahr = j.toString().padStart(4, '0')
        return when {
            genau >= 11 && mo in 1..12 && t in 1..31 -> "$jahr-${m.groupValues[2]}-${m.groupValues[3]}"
            genau >= 10 && mo in 1..12 -> "$jahr-${m.groupValues[2]}"
            else -> jahr
        }
    }

    private fun claimValue(el: JsonElement?): JsonElement? = (el as? JsonObject)?.get("datavalue")?.let { (it as? JsonObject)?.get("value") }

    private fun qualifierTime(q: JsonObject?, prop: String): String? =
        ((q?.get(prop) as? JsonArray)?.firstOrNull() as? JsonObject)?.let { timeOf(claimValue(it) as? JsonObject) }

    fun statementsOf(anspruch: JsonObject?, prop: String): List<Aussage> =
        ((anspruch?.get(prop) as? JsonArray).orEmpty()).mapNotNull { c ->
            val o = c as? JsonObject ?: return@mapNotNull null
            if ((o["rank"] as? JsonPrimitive)?.contentOrNull == "deprecated") return@mapNotNull null
            val main = o["mainsnak"] as? JsonObject
            val v = claimValue(main)
            val q = o["qualifiers"] as? JsonObject
            val zeitWert = (v as? JsonObject)?.takeIf { it.containsKey("time") }
            val id = (v as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
            val text = when {
                zeitWert != null -> timeOf(zeitWert)
                v is JsonObject -> v["text"]?.jsonPrimitive?.contentOrNull
                v is JsonPrimitive -> v.contentOrNull
                else -> null
            }
            val anteil = ((q?.get("P1107") as? JsonArray)?.firstOrNull() as? JsonObject)?.let { (claimValue(it) as? JsonObject)?.get("amount")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() }
            val ticker = ((q?.get("P249") as? JsonArray)?.firstOrNull() as? JsonObject)?.let { (claimValue(it) as? JsonPrimitive)?.contentOrNull }
            if (id == null && text == null) return@mapNotNull null
            Aussage(id, text, qualifierTime(q, "P580"), qualifierTime(q, "P582"), qualifierTime(q, "P585"), anteil, ticker)
        }

    // Order for the timeline: incomplete dates lie in the middle of the period
    internal fun sortableDate(tag: String): String = when (tag.length) { 4 -> "$tag-07-01"; 7 -> "$tag-15"; else -> tag }

    // ------------------------------------------------------------ Events from Wikidata

    // name delivers the label of an item; null: the event is dropped. Only statements with a time are included.
    fun eventsFromWikidata(anspruch: JsonObject, kennung: String, name: (String) -> String?): List<Ereignis> {
        val aus = ArrayList<Ereignis>()
        val eigen = pageFor(kennung)
        val gegruendet = statementsOf(anspruch, "P571").firstNotNullOfOrNull { it.text }
        gegruendet?.let { aus += Ereignis(Art.GRUENDUNG, it, link = eigen) }

        // IPO: earliest start of a listing; ticker change on the same exchange
        val notierungen = statementsOf(anspruch, "P414").filter { it.start != null && it.id != null }
        notierungen.minByOrNull { sortableDate(it.start.orEmpty()) }?.let { n ->
            name(n.id.orEmpty())?.let { aus += Ereignis(Art.BOERSENGANG, n.start.orEmpty(), a = it, link = eigen) }
        }
        for ((_, gruppe) in notierungen.filter { it.ticker != null }.groupBy { it.id }) {
            val s = gruppe.sortedBy { sortableDate(it.start.orEmpty()) }
            for (i in 1 until s.size) {
                val alt = s[i - 1].ticker.orEmpty(); val neu = s[i].ticker.orEmpty()
                if (alt != neu) aus += Ereignis(Art.KUERZEL, s[i].start.orEmpty(), a = alt, b = neu, link = eigen)
            }
        }

        for (v in statementsOf(anspruch, "P1365")) {
            val z = v.zeit ?: continue
            val i = v.id ?: continue
            val n = name(i) ?: continue
            aus += Ereignis(Art.VORGAENGER, z, a = n, link = pageFor(i))
        }
        for (v in statementsOf(anspruch, "P1366")) {
            val z = v.ende ?: v.zeit ?: continue
            val i = v.id ?: continue
            val n = name(i) ?: continue
            aus += Ereignis(Art.NACHFOLGER, z, a = n, link = pageFor(i))
        }
        // Majority owner and parent with start
        for (v in statementsOf(anspruch, "P127")) {
            if ((v.anteil ?: 0.0) < 0.5) continue
            val z = v.start ?: continue
            val i = v.id ?: continue
            val n = name(i) ?: continue
            aus += Ereignis(Art.EIGNER, z, a = n, link = pageFor(i))
        }
        for (v in statementsOf(anspruch, "P749")) {
            val i = v.id ?: continue
            val n = name(i) ?: continue
            v.start?.let { aus += Ereignis(Art.MUTTER, it, a = n, link = pageFor(i)) }
            v.ende?.let { aus += Ereignis(Art.MUTTER_ENDE, it, a = n, link = pageFor(i)) }
        }
        // Subsidiaries with start or end
        for (v in statementsOf(anspruch, "P355")) {
            if (v.start == null && v.ende == null) continue
            val i = v.id ?: continue
            val n = name(i) ?: continue
            v.start?.let { aus += Ereignis(Art.NEUE_TOCHTER, it, a = n, link = pageFor(i)) }
            v.ende?.let { aus += Ereignis(Art.TOCHTER_ENDE, it, a = n, link = pageFor(i)) }
        }
        // Names with time: every name from the second on
        val namen = statementsOf(anspruch, "P1448").filter { it.start != null && it.text != null }
        val sortiert = namen.sortedBy { sortableDate(it.start.orEmpty()) }
        for (i in 1 until sortiert.size) {
            val alt = sortiert[i - 1].text.orEmpty(); val neu = sortiert[i].text.orEmpty(); val z = sortiert[i].start.orEmpty()
            if (alt != neu && z.isNotEmpty()) aus += Ereignis(Art.NAME, z, a = alt, b = neu, link = eigen)
        }
        // Headquarters move only if there was headquarters at another place before: another object that started earlier or ended before
        // the start of the new one. A start date alone at a single headquarters is not a move.
        val sitze = statementsOf(anspruch, "P159").filter { it.id != null }
        for (s in sitze) {
            val z = s.start ?: continue
            val i = s.id ?: continue
            val frueher = sitze.any { o ->
                o.id != i && (
                    (o.start != null && sortableDate(o.start) < sortableDate(z)) ||
                        (o.start == null && o.ende != null && sortableDate(o.ende) <= sortableDate(z))
                    )
            }
            if (!frueher) continue
            name(i)?.let { aus += Ereignis(Art.SITZ, z, a = it, link = pageFor(i)) }
        }
        // CEO with start
        for (v in statementsOf(anspruch, "P169")) {
            val z = v.start ?: continue
            val i = v.id ?: continue
            val n = name(i) ?: continue
            aus += Ereignis(Art.CEO, z, a = n, link = pageFor(i))
        }
        statementsOf(anspruch, "P576").firstNotNullOfOrNull { it.text }?.let { aus += Ereignis(Art.AUFLOESUNG, it, link = eigen) }
        aus += app.tryfolio.engine.IndexZugehoerigkeit.eventsFromWikidata(anspruch, eigen)
        return aus
    }

    // Identifiers whose label eventsFromWikidata needs (to be loaded afterwards)
    fun requiredEntityIds(anspruch: JsonObject, kennung: String): List<String> {
        val ids = LinkedHashSet<String>()
        eventsFromWikidata(anspruch, kennung) { ids += it; "?" }
        return ids.toList()
    }

    // ------------------------------------------------------------ SEC list: former names

    fun normalizeSecName(subs: String, cik: String): List<Ereignis> = runCatching {
        val o = Json.parseToJsonElement(subs).jsonObject
        val aktuell = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val alt = (o["formerNames"] as? JsonArray).orEmpty().mapNotNull { e ->
            val x = e as? JsonObject ?: return@mapNotNull null
            val n = x["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val bis = x["to"]?.jsonPrimitive?.contentOrNull?.take(10)?.takeIf { it.length == 10 } ?: return@mapNotNull null
            Triple(n, x["from"]?.jsonPrimitive?.contentOrNull?.take(10).orEmpty(), bis)
        }.sortedBy { it.third }
        alt.mapIndexed { i, (n, _, bis) ->
            val neu = alt.getOrNull(i + 1)?.first ?: aktuell
            Ereignis(Art.NAME, bis, a = n.trim(), b = neu.trim(), link = "https://www.sec.gov/edgar/browse/?CIK=" + cik.trimStart('0'))
        }.filter { it.a.isNotBlank() && it.b.isNotBlank() && !isSameCompanyName(it.a, it.b) }
    }.getOrDefault(emptyList())

    private fun isSameCompanyName(a: String, b: String) = SecBericht.companyNameCore(a) == SecBericht.companyNameCore(b) && a.lowercase().replace(Regex("[^a-z0-9]"), "") == b.lowercase().replace(Regex("[^a-z0-9]"), "")

    // ------------------------------------------------------------ Splits

    fun eventsFromSplits(splits: List<Splits.Split>): List<Ereignis> = splits.map { s ->
        Ereignis(Art.SPLIT, LocalDate.ofEpochDay(Math.floorDiv(s.t, 86_400_000L)).toString(), a = s.text, b = if (s.verhaeltnis < 1.0) "REVERSE" else "")
    }

    // ------------------------------------------------------------ 8-K (24 months)

    // Takeovers, management changes (CEO and CFO) and bankruptcies from the result of the 8-K query
    fun eventsFromEightK(erg: AchtKAbruf.Ergebnis): List<Ereignis> {
        fun addressFrom(accession: String, datei: String) = SecInsider.filingArchiveUrl(erg.cik, accession, datei)
        val deals = erg.vorgaenge.map { v ->
            val art = when (v.art) {
                AchtK.VorgangsArt.ANGEKUENDIGT -> Art.DEAL_ANGEKUENDIGT
                AchtK.VorgangsArt.ANGEBOT -> Art.DEAL_ANGEBOT
                AchtK.VorgangsArt.ABGESCHLOSSEN -> Art.DEAL_ABGESCHLOSSEN
            }
            Ereignis(art, v.tag, a = v.gegenseite.orEmpty(), b = v.preis?.toString().orEmpty(), link = addressFrom(v.accession, v.datei))
        }
        val warn = erg.warnzeichen.mapNotNull { w ->
            when (w.art) {
                AchtK.Art.FUEHRUNG -> Ereignis(Art.FUEHRUNG, w.tag, a = w.detail?.person.orEmpty(), b = w.rolle.name, link = addressFrom(w.accession, w.datei))
                AchtK.Art.INSOLVENZ -> Ereignis(Art.INSOLVENZ, w.tag, a = (w.detail?.kapitel ?: 0).toString(), link = addressFrom(w.accession, w.datei))
                else -> null
            }
        }
        return deals + warn
    }

    // ------------------------------------------------------------ Merging

    // Duplicates are dropped (same type, day and values); a Wikidata name next to an SEC name in the same or a
    // neighbouring year is dropped. Newest first.
    fun mergeEntries(liste: List<Ereignis>, secNamen: List<Ereignis>): List<Ereignis> {
        val wd = liste.filter { e -> e.art != Art.NAME || secNamen.none { s -> kotlin.math.abs(s.jahr - e.jahr) <= 1 } }
        return (wd + secNamen).distinctBy { listOf(it.art, it.tag, it.a, it.b) }
            .sortedWith(compareByDescending<Ereignis> { sortableDate(it.tag) }.thenBy { it.art.ordinal })
    }

    class Kern(val gegruendet: Int?, val boersengang: Int?, val uebernahmen: Int)

    fun coreOf(liste: List<Ereignis>): Kern = Kern(
        liste.firstOrNull { it.art == Art.GRUENDUNG }?.jahr?.takeIf { it > 0 },
        liste.filter { it.art == Art.BOERSENGANG }.minByOrNull { sortableDate(it.tag) }?.jahr?.takeIf { it > 0 },
        liste.count { it.art == Art.NEUE_TOCHTER || it.art == Art.DEAL_ABGESCHLOSSEN },
    )

    // This many entries are shown first, older ones are collapsed
    const val ZUERST = 6
}
