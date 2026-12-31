package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate

// A company's government money: what it gets from the state as a client (public contracts) and as a funder (grants, payments,
// loans). Pure reading and calculation, without network; the fetches are in StaatsgeldAbruf.
//   USA: USAspending.gov (public domain), obligations per month via the recipient of the parent company including subsidiaries.
//   EU: TED (contract award notices with winner), only awards whose winners all belong to the company.
//   UK: Contracts Finder (Open Government Licence), only awards to exactly one supplier that belongs to the company.
//   EU budget: the EU Commission's Financial Transparency System, bundled (firmen/staatsgeld-eu.json).
// Matching as for emissions (FirmaName): better no hit than a wrong one.
object Staatsgeld {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonElement?.numberFrom(): Double? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.doubleOrNull ?: it.content.replace(",", "").toDoubleOrNull() }

    // USA, TED, UK; EU is the budget of the EU Commission
    enum class Quelle { USA, TED, UK, EU }

    // ZUSCHUSS covers grants, direct payments and other aid; KREDIT does not count towards the total
    enum class Art { AUFTRAG, ZUSCHUSS, KREDIT }

    // Amount in the source's currency; monat 1 to 12, 0 for annual totals; kaeufer: contracting authority where the source names it
    class Posten(val quelle: Quelle, val art: Art, val jahr: Int, val monat: Int, val betrag: Double, val waehrung: String, val kaeufer: String = "")

    // Names of winners and recipients arrive from the sources with HTML entities
    fun decrypt(s: String): String = s.replace("&quot;", "\"").replace("&amp;", "&").replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").trim()

    private fun quoteAsJson(s: String): String = Json.encodeToString(kotlinx.serialization.serializer<String>(), s)

    // European legal forms at the end of a name that FirmaName does not know (GmbH, SRL, SAS, BV, Sp. z o.o. and similar)
    private val EU_FORMEN = setOf("gmbh", "mbh", "kg", "kgaa", "co", "srl", "sas", "sarl", "bv", "sl", "slu", "oy", "aps", "llp", "ug", "ohg", "sp", "z", "o", "oo", "zoo")

    // Does a name from a notice belong to the company? Like FirmaName.passt, after stripping European legal forms.
    fun fitsTo(name: String, schluessel: List<String>): Boolean {
        val w = name.lowercase().replace(".", "").split(Regex("[\\s,]+")).filter { it.isNotEmpty() }.toMutableList()
        while (w.size > 1 && (w.last() in EU_FORMEN || w.last() == "&")) w.removeAt(w.size - 1)
        return FirmaName.fitsTo(w.joinToString(" "), schluessel)
    }

    // A company's search term for the sources: words of the name without legal form, only letters and digits
    fun searchKeyword(name: String): String =
        FirmaName.wordList(name).joinToString(" ") { it.filter { c -> c.isLetterOrDigit() } }.trim()

    // ------------------------------------------------------------ USA: USAspending

    const val USA = "https://api.usaspending.gov/api/v2"

    // Contracts (A to D), grants (02 to 05), direct payments (06, 10), loans (07, 08), other aid (09, 11)
    private val USA_ALLE = listOf("A", "B", "C", "D", "02", "03", "04", "05", "06", "07", "08", "09", "10", "11")
    private val USA_HILFEN = listOf("02", "03", "04", "05", "06", "09", "10", "11")
    private fun joinCodesJson(l: List<String>) = l.joinToString(",") { "\"$it\"" }

    fun usaRecipientBody(suchwort: String) =
        """{"keyword":${quoteAsJson(suchwort)},"limit":50,"page":1,"order":"desc","sort":"amount"}"""

    // ebene: P parent company, C subsidiary, R recipient without a parent
    class Empfaenger(val id: String, val name: String, val ebene: String, val betrag: Double)

    fun parseUsaRecipients(text: String): List<Empfaenger> = runCatching {
        json.parseToJsonElement(text).jsonObject["results"].arr().orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            Empfaenger(
                o["id"].text() ?: return@mapNotNull null, o["name"].text() ?: return@mapNotNull null,
                o["recipient_level"].text().orEmpty(), o["amount"].numberFrom() ?: 0.0,
            )
        }
    }.getOrDefault(emptyList())

    // The recipient whose name matches the company (parent company or recipient without a parent, never a subsidiary under
    // its own name). Several hits: the one with the highest amount. For the parent, the identifier covers all subsidiaries.
    fun chooseUsaRecipient(liste: List<Empfaenger>, schluessel: List<String>): Empfaenger? =
        liste.filter { it.ebene == "P" || it.ebene == "R" }
            .filter { FirmaName.fitsTo(it.name, schluessel) }
            .maxByOrNull { it.betrag }

    // Maximum number of recipients that are added up (four fetches per recipient)
    const val USA_MAX_EMPFAENGER = 3

    // The part before the suffix -P, -C or -R: the same recipient at different levels shares it
    fun usaRecipientStem(id: String): String = id.substringBeforeLast('-')

    // Candidates for the total: all recipients with an amount whose name matches the company, including subsidiaries (C) under their own
    // name. The same recipient at several levels counts once: the parent level (P) with amount, because it includes the
    // subsidiaries, otherwise the subsidiary level. Largest amount first, at most USA_MAX_EMPFAENGER + 1 (reserve for the
    // check for double counting).
    fun usaCandidates(liste: List<Empfaenger>, schluessel: List<String>): List<Empfaenger> =
        liste.filter { it.betrag > 0 && FirmaName.fitsTo(it.name, schluessel) }
            .groupBy { usaRecipientStem(it.id) }
            .map { (_, l) -> l.filter { it.ebene == "P" }.maxByOrNull { it.betrag } ?: l.maxByOrNull { it.betrag }!! }
            .sortedByDescending { it.betrag }
            .take(USA_MAX_EMPFAENGER + 1)

    // Identifiers of the parent companies from the individual query of a recipient (GET /recipient/{id}/, field parents)
    fun parseUsaParents(text: String): List<String> = runCatching {
        json.parseToJsonElement(text).jsonObject["parents"].arr().orEmpty().mapNotNull { it.obj()?.get("parent_id").text() }
    }.getOrDefault(emptyList())

    // Without double counting: a candidate is dropped if one of its parent companies (other than itself) is another
    // candidate at parent level; that identifier already covers it. eltern: candidate identifier to the identifiers of its
    // parent companies (empty if unknown). The amount of the parent level takes precedence, on a tie the first.
    fun mergeUsaRecipients(kandidaten: List<Empfaenger>, eltern: Map<String, List<String>>): List<Empfaenger> {
        val muetter = kandidaten.filter { it.ebene == "P" }.associateBy { usaRecipientStem(it.id) }
        return kandidaten.filter { k ->
            val stamm = usaRecipientStem(k.id)
            eltern[k.id].orEmpty().none { p -> usaRecipientStem(p) != stamm && muetter[usaRecipientStem(p)]?.let { it.id != k.id } == true }
        }.take(USA_MAX_EMPFAENGER)
    }

    // Merge totals per name from several recipients (agencies, programmes), largest first
    fun mergeUsaCategories(listen: List<List<Pair<String, Double>>>, max: Int = 6): List<Pair<String, Double>> =
        listen.flatten().groupBy { it.first }.map { (n, l) -> n to l.sumOf { it.second } }.sortedByDescending { it.second }.take(max)

    // Merge contracts of several recipients: without duplicates (same identifier), largest first
    fun mergeUsaContracts(listen: List<List<Behoerden.Auftrag>>, max: Int = 5): List<Behoerden.Auftrag> =
        listen.flatten().distinctBy { it.intern.ifEmpty { it.id + "|" + it.betrag } }.sortedByDescending { it.betrag }.take(max)

    private fun usaFilterJson(id: String, codes: List<String>, von: String, bis: String) =
        """{"recipient_id":${quoteAsJson(id)},"award_type_codes":[${joinCodesJson(codes)}],"time_period":[{"start_date":"$von","end_date":"$bis"}]}"""

    fun usaHistoryBody(id: String, von: String, bis: String) =
        """{"group":"month","filters":${usaFilterJson(id, USA_ALLE, von, bis)}}"""

    // Calendar month to the US government's fiscal year and fiscal month (the fiscal year starts in October): 1 = October
    internal fun fiscalToCalendarMonth(haushaltsjahr: Int, haushaltsmonat: Int): Pair<Int, Int> {
        val monat = (haushaltsmonat + 8) % 12 + 1
        val jahr = if (haushaltsmonat <= 3) haushaltsjahr - 1 else haushaltsjahr
        return jahr to monat
    }

    // Per month: contracts, grants (with direct payments and other aid) and loans in dollars
    fun parseUsaHistory(text: String): List<Posten> = runCatching {
        val aus = ArrayList<Posten>()
        for (e in json.parseToJsonElement(text).jsonObject["results"].arr().orEmpty()) {
            val o = e.obj() ?: continue
            val z = o["time_period"].obj() ?: continue
            val fj = z["fiscal_year"].text()?.toIntOrNull() ?: continue
            val hm = z["month"].text()?.toIntOrNull() ?: continue
            if (hm !in 1..12) continue
            val (j, m) = fiscalToCalendarMonth(fj, hm)
            fun add(art: Art, v: Double) { if (v != 0.0) aus += Posten(Quelle.USA, art, j, m, v, "USD") }
            add(Art.AUFTRAG, o["Contract_Obligations"].numberFrom() ?: 0.0)
            add(Art.ZUSCHUSS, (o["Grant_Obligations"].numberFrom() ?: 0.0) + (o["Direct_Obligations"].numberFrom() ?: 0.0) + (o["Other_Obligations"].numberFrom() ?: 0.0))
            add(Art.KREDIT, o["Loan_Obligations"].numberFrom() ?: 0.0)
        }
        aus
    }.getOrDefault(emptyList())

    fun usaAgenciesBody(id: String, von: String, bis: String) =
        """{"filters":${usaFilterJson(id, listOf("A", "B", "C", "D", "02", "03", "04", "05", "06", "09", "10", "11"), von, bis)},"limit":6,"page":1}"""

    fun usaProgramsBody(id: String, von: String, bis: String) =
        """{"filters":${usaFilterJson(id, USA_HILFEN, von, bis)},"limit":6,"page":1}"""

    // Name and amount per row of a category (agency, programme); entries without an amount are dropped
    fun parseUsaCategory(text: String): List<Pair<String, Double>> = runCatching {
        json.parseToJsonElement(text).jsonObject["results"].arr().orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val n = o["name"].text()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val b = o["amount"].numberFrom()?.takeIf { it > 0 } ?: return@mapNotNull null
            n to b
        }
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------ EU: TED

    const val TED = "https://api.ted.europa.eu/v3/notices/search"
    const val TED_SEITE = 250
    private val TED_FELDER = listOf("publication-date", "winner-name", "total-value", "tender-value-cur", "buyer-name")

    // Contract award notices from a date on in which a winner's name starts with the search term, newest first
    fun tedRequestBody(suchwort: String, ab: LocalDate, seite: Int): String {
        val tag = ab.toString().replace("-", "")
        val q = "winner-name=\"${suchwort.replace("\"", "")}*\" AND notice-type=can-standard AND publication-date>=$tag"
        return """{"query":${quoteAsJson(q)},"fields":[${TED_FELDER.joinToString(",") { "\"$it\"" }}],"limit":$TED_SEITE,"page":$seite,"scope":"ALL","paginationMode":"PAGE_NUMBER","sortField":"publication-date","sortOrder":"DESC"}"""
    }

    class Zuschlag(val nummer: String, val datum: String, val gewinner: List<String>, val wert: Double?, val waehrung: String?, val kaeufer: String)

    // All names of a field that holds one list per language; without duplicates
    private fun namesInAllLanguages(e: JsonElement?): List<String> = e.obj()?.values.orEmpty().flatMap { v -> v.arr().orEmpty().mapNotNull { it.text() } }.map { decrypt(it) }.filter { it.isNotEmpty() }.distinct()

    class TedSeite(val zuschlaege: List<Zuschlag>, val gesamt: Int)

    fun parseTed(text: String): TedSeite? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val liste = o["notices"].arr() ?: return null
        val aus = liste.mapNotNull { e ->
            val n = e.obj() ?: return@mapNotNull null
            Zuschlag(
                n["publication-number"].text() ?: return@mapNotNull null,
                n["publication-date"].text().orEmpty().take(10),
                namesInAllLanguages(n["winner-name"]),
                n["total-value"].numberFrom(),
                n["tender-value-cur"].arr()?.firstOrNull().text(),
                namesInAllLanguages(n["buyer-name"]).firstOrNull().orEmpty(),
            )
        }
        TedSeite(aus, o["totalNoticeCount"].numberFrom()?.toInt() ?: aus.size)
    }.getOrNull()

    private fun yearAndMonth(datum: String): Pair<Int, Int>? {
        if (datum.length < 7) return null
        val j = datum.substring(0, 4).toIntOrNull() ?: return null
        val m = datum.substring(5, 7).toIntOrNull() ?: return null
        return if (m in 1..12) j to m else null
    }

    // Awards whose winners all belong to the company (otherwise the amount cannot be attributed to the company), with amount and
    // currency. Only from the year abJahr (with a truncated list only whole years count).
    fun tedItems(zuschlaege: List<Zuschlag>, schluessel: List<String>, abJahr: Int = 0): List<Posten> =
        zuschlaege.mapNotNull { z ->
            val w = z.wert?.takeIf { it > 0 } ?: return@mapNotNull null
            val cur = z.waehrung?.takeIf { it.length == 3 } ?: return@mapNotNull null
            if (z.gewinner.isEmpty() || !z.gewinner.all { fitsTo(it, schluessel) }) return@mapNotNull null
            val (j, m) = yearAndMonth(z.datum) ?: return@mapNotNull null
            if (j < abJahr) return@mapNotNull null
            Posten(Quelle.TED, Art.AUFTRAG, j, m, w, cur, z.kaeufer)
        }

    fun tedNoticeUrl(nummer: String) = "https://ted.europa.eu/en/notice/-/detail/$nummer"

    // ------------------------------------------------------------ UK: Contracts Finder

    const val UK = "https://www.contractsfinder.service.gov.uk/api/rest/2/search_notices/json"

    fun ukRequestBody(suchwort: String, ab: LocalDate) =
        """{"searchCriteria":{"keyword":${quoteAsJson(suchwort)},"types":["Contract"],"statuses":["Awarded"],"publishedFrom":"$ab"},"size":1000}"""

    class UkZuschlag(val id: String, val kennung: String, val kaeufer: String, val lieferant: String, val wert: Double, val datum: String)

    fun parseUkAwards(text: String): List<UkZuschlag> = runCatching {
        json.parseToJsonElement(text).jsonObject["noticeList"].arr().orEmpty().mapNotNull { e ->
            val i = e.obj()?.get("item").obj() ?: return@mapNotNull null
            UkZuschlag(
                i["id"].text().orEmpty(), i["noticeIdentifier"].text() ?: return@mapNotNull null,
                decrypt(i["organisationName"].text().orEmpty()), decrypt(i["awardedSupplier"].text() ?: return@mapNotNull null),
                i["awardedValue"].numberFrom() ?: return@mapNotNull null,
                (i["awardedDate"].text() ?: i["publishedDate"].text()).orEmpty().take(10),
            )
        }
    }.getOrDefault(emptyList())

    // Awards to exactly one supplier that belongs to the company (several suppliers are listed comma-separated, the amount
    // then applies to all of them). Amounts under 1,000 are placeholders. A notice counts once.
    fun ukItems(liste: List<UkZuschlag>, schluessel: List<String>): List<Posten> =
        liste.distinctBy { it.kennung }.mapNotNull { z ->
            if (z.wert < 1000 || z.lieferant.contains(",")) return@mapNotNull null
            if (!fitsTo(z.lieferant, schluessel)) return@mapNotNull null
            val (j, m) = yearAndMonth(z.datum) ?: return@mapNotNull null
            Posten(Quelle.UK, Art.AUFTRAG, j, m, z.wert, "GBP", z.kaeufer)
        }

    fun ukNoticeUrl(id: String) = "https://www.contractsfinder.service.gov.uk/notice/$id"

    // ------------------------------------------------------------ EU budget (bundled)

    const val DATEI_EU = "firmen/staatsgeld-eu.json"

    // f: euros per year from jahr0; p: programmes with the euros of the last year (one line of the file per programme)
    class EuFirma(val name: String, val betraege: List<Double>, val programme: List<Pair<String, Double>>)

    // Key "y:KUERZEL" or company name written together
    class EuDatei(val stand: String, val jahr0: Int, val firmen: Map<String, EuFirma>)

    fun parseEuCases(text: String): EuDatei? = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return null
        if ((o["format"] as? JsonPrimitive)?.intOrNull != 1) return null
        val jahr0 = (o["jahr0"] as? JsonPrimitive)?.intOrNull ?: return null
        val jahre = (o["jahre"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 } ?: return null
        val aus = LinkedHashMap<String, EuFirma>()
        for (e in o["firmen"].arr() ?: return null) {
            val f = e.obj() ?: continue
            val name = f["n"].text().orEmpty()
            val b = f["f"].arr().orEmpty().map { it.numberFrom() ?: 0.0 }
            if (b.size != jahre) continue
            val p = f["p"].arr().orEmpty().mapNotNull { x ->
                val a = x.arr() ?: return@mapNotNull null
                val n = a.getOrNull(0).text() ?: return@mapNotNull null
                val v = a.getOrNull(1).numberFrom() ?: return@mapNotNull null
                n to v
            }
            val kuerzel = f["y"].arr().orEmpty().mapNotNull { it.text()?.takeIf { s -> s.isNotEmpty() } }
            val schluessel = if (kuerzel.isEmpty()) listOf(FirmaName.keyOf(name)) else kuerzel.map { "y:$it" }
            val neu = EuFirma(name, b, p)
            for (k in schluessel) if (k.isNotEmpty() && aus[k] == null) aus[k] = neu
        }
        if (aus.isEmpty()) null else EuDatei(o["stand"].text().orEmpty(), jahr0, aus)
    }.getOrNull()

    // Hit via the ticker in the catalogue, otherwise via the company name, only if unambiguous
    fun euCompanyFor(d: EuDatei?, namen: List<String>, symbol: String?): EuFirma? {
        d ?: return null
        if (symbol != null) d.firmen["y:$symbol"]?.let { return it }
        return FirmaName.keyOf(namen).mapNotNull { d.firmen[it] }.distinct().singleOrNull()
    }

    val europa: EuDatei? by lazy { runCatching { parseEuCases(Daten.text(DATEI_EU)) }.getOrNull() }

    // Annual totals of the EU budget as items in euros (years without an amount are dropped)
    fun euItems(d: EuDatei, f: EuFirma): List<Posten> =
        f.betraege.mapIndexedNotNull { i, v -> if (v > 0) Posten(Quelle.EU, Art.ZUSCHUSS, d.jahr0 + i, 0, v, "EUR") else null }

    // ------------------------------------------------------------ Evaluation

    // One row per source: total of the last twelve months (EU budget: the last year of the file, jahr > 0)
    class Zeile(val quelle: Quelle, val auftraege: Double, val zuschuesse: Double, val kredite: Double, val jahr: Int = 0) {
        val summe: Double get() = auftraege + zuschuesse
    }

    class Stand(
        // Contracts plus grants of the last twelve months (without the EU budget, which only has annual values), in dollars
        val zwoelf: Double,
        val auftraege: Double,
        val zuschuesse: Double,
        val kredite: Double,
        // The twelve months before; null if nothing was to be seen before that
        val vorher: Double?,
        // Calendar years (without the current one) with contracts and grants from all sources, in dollars
        val jahre: List<Pair<Int, Double>>,
        val zeilen: List<Zeile>,
        val auftraggeber: List<Pair<String, Double>>,
        val programme: List<Pair<String, Double>>,
    ) {
        val aenderung: Double? get() = vorher?.takeIf { it > 0 && zwoelf > 0 }?.let { (zwoelf / it - 1) * 100 }
    }

    // Month number used to compare windows
    private fun nr(jahr: Int, monat: Int) = jahr * 12 + monat - 1

    // usd: dollars per unit of the currency, null if no rate is known (the source is then left out of the calculation).
    // extraAuftraggeber and extraProgramme: totals of the last twelve months in dollars from additional fetches (USA).
    fun evaluate(
        posten: List<Posten>, heute: LocalDate, usd: (String) -> Double?,
        extraAuftraggeber: List<Pair<String, Double>> = emptyList(), extraProgramme: List<Pair<String, Double>> = emptyList(),
        programmeEu: List<Pair<String, Double>> = emptyList(),
    ): Stand? {
        class P(val q: Quelle, val a: Art, val j: Int, val m: Int, val d: Double, val k: String)
        val p = posten.mapNotNull { x -> usd(x.waehrung)?.let { k -> P(x.quelle, x.art, x.jahr, x.monat, x.betrag * k, x.kaeufer) } }
        if (p.isEmpty()) return null
        // The last twelve complete months and the twelve before them
        val jetzt = nr(heute.year, heute.monthValue)
        val ende = jetzt - 1
        fun windowOf(von: Int, bis: Int) = p.filter { it.m > 0 && nr(it.j, it.m) in von..bis }
        val aktuell = windowOf(ende - 11, ende)
        val davor = windowOf(ende - 23, ende - 12)
        fun totalOf(l: List<P>, a: Art) = l.filter { it.a == a }.sumOf { it.d }
        fun sumWithoutLoans(l: List<P>) = totalOf(l, Art.AUFTRAG) + totalOf(l, Art.ZUSCHUSS)
        val zwoelf = sumWithoutLoans(aktuell)
        val vorher = sumWithoutLoans(davor).takeIf { it > 0 }
        // Calendar years: only complete ones, at most the last six, from the first one with an amount
        val jahreRoh = p.filter { it.a != Art.KREDIT && it.j < heute.year && it.d > 0 }.groupBy { it.j }.mapValues { (_, l) -> l.sumOf { it.d } }
        val letztes = heute.year - 1
        val jahre = (letztes - 5..letztes).mapNotNull { j -> jahreRoh[j]?.let { j to it } }
            .let { l -> val erst = l.indexOfFirst { it.second > 0 }; if (erst < 0) emptyList() else l.drop(erst) }
        val zeilen = ArrayList<Zeile>()
        for (q in listOf(Quelle.USA, Quelle.TED, Quelle.UK)) {
            val a = aktuell.filter { it.q == q }
            val alle = p.any { it.q == q }
            if (alle) zeilen += Zeile(q, totalOf(a, Art.AUFTRAG), totalOf(a, Art.ZUSCHUSS), totalOf(a, Art.KREDIT))
        }
        val eu = p.filter { it.q == Quelle.EU }
        eu.maxOfOrNull { it.j }?.let { j -> zeilen += Zeile(Quelle.EU, 0.0, eu.filter { it.j == j }.sumOf { it.d }, 0.0, j) }
        // Contracting bodies: US agencies, buyers from TED and Contracts Finder (twelve months)
        val besteller = aktuell.filter { it.a == Art.AUFTRAG && it.k.isNotEmpty() }.groupBy { it.k }.map { (k, l) -> k to l.sumOf { it.d } }
        val auftraggeber = (extraAuftraggeber + besteller).filter { it.second > 0 }.sortedByDescending { it.second }.take(5)
        val programme = (extraProgramme + programmeEu).filter { it.second > 0 }.sortedByDescending { it.second }.take(5)
        val kredite = totalOf(aktuell, Art.KREDIT)
        if (zwoelf <= 0 && kredite <= 0 && jahre.isEmpty() && eu.isEmpty()) return null
        return Stand(zwoelf, totalOf(aktuell, Art.AUFTRAG), totalOf(aktuell, Art.ZUSCHUSS), kredite, vorher, jahre, zeilen, auftraggeber, programme)
    }

    // Share of the total in annual revenue in percent; null without revenue or if the total exceeds revenue (committed
    // multi-year amounts can exceed it, in which case the share says nothing)
    fun shareOf(zwoelf: Double, umsatzUsd: Double?): Double? {
        val u = umsatzUsd?.takeIf { it > 0 } ?: return null
        if (zwoelf <= 0) return null
        val a = zwoelf / u * 100
        return a.takeIf { it <= 100.0 }
    }
}
