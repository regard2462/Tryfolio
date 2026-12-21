package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Approvals and recalls of the US drug authority FDA (since 5.9) for pharma, biotech and medical technology stocks,
// via openFDA (api.fda.gov, CC0, without a key, 1000 fetches per day per IP). Approvals from Drugs@FDA (new
// drugs and biologics, expansions of use), recalls from the Enforcement Reports for drugs and
// medical devices. The FDA names companies with its own names and abbreviations; the app matches them with the company name.
object Fda {
    const val QUELLE = "U.S. Food and Drug Administration, openFDA (api.fda.gov)"

    data class Zulassung(val nummer: String, val marke: String, val wirkstoff: String, val art: Art, val tag: String, val vorrang: Boolean)

    // NEU: new active ingredient; ORIGINAL: other first approval; ANWENDUNG: new use of an approved drug.
    enum class Art { NEU, ORIGINAL, ANWENDUNG }

    // klasse 1 to 3 (I: serious health hazard); geraet: medical device instead of drug.
    data class Rueckruf(val nummer: String, val klasse: Int, val produkt: String, val grund: String, val tag: String, val laufend: Boolean, val geraet: Boolean)

    data class Ergebnis(val zulassungen: List<Zulassung>, val rueckrufe: List<Rueckruf>, val abgerufen: Long)

    private val branche = Regex("drug|biotech|medical|diagnostic|pharma|health ?care", RegexOption.IGNORE_CASE)

    // Whether a stock's industry fits the FDA (Yahoo industry or sector).
    fun affectedOnes(industrie: String, sektor: String): Boolean =
        branche.containsMatchIn(industrie) || (industrie.isBlank() && sektor.equals("Healthcare", true))

    private val endungen = setOf(
        "INC", "INCORPORATED", "CORP", "CORPORATION", "CO", "COMPANY", "LTD", "LIMITED", "LLC", "LP", "LLP", "PLC", "AG",
        "SA", "SE", "NV", "BV", "AB", "GMBH", "HOLDINGS", "HOLDING", "GROUP", "THE", "US", "USA", "PHARMACEUTICALS",
        "PHARMACEUTICAL", "PHARMS", "PHARMA", "LABS", "LABORATORIES", "THERAPEUTICS", "BIOSCIENCES", "BIOTECHNOLOGY",
        "AS", "A", "S", "ASA", "OYJ", "SPA", "AND", "ADR", "ORD", "CLASS", "INDUSTRIES", "INTERNATIONAL",
    )

    // Upper case without accents, & as AND, without punctuation, without "DBA ..." and without legal form and filler words at the end.
    fun normal(name: String): String {
        var s = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFKD).replace(app.tryfolio.engine.Muster.re("\\p{M}"), "")
            .uppercase().replace("&", " AND ")
        s = s.replace(Regex("\\b(D/B/A|DBA)\\b.*"), " ").replace(Regex("[^A-Z0-9 ]"), " ")
        val worte = s.split(' ').filter { it.isNotBlank() }.toMutableList()
        while (worte.size > 1 && worte.last() in endungen) worte.removeAt(worte.lastIndex)
        if (worte.size > 1 && worte.first() == "THE") worte.removeAt(0)
        return worte.joinToString(" ")
    }

    // Subsidiaries and abbreviations of the FDA per normalized company name.
    private val ALIAS = mapOf(
        "PFIZER" to listOf("HOSPIRA", "WYETH", "PARKE DAVIS", "KING", "MERIDIAN MEDICAL TECHNOLOGIES"),
        "JOHNSON AND JOHNSON" to listOf("JANSSEN", "J AND J", "ETHICON", "DEPUY", "JOHNSON AND JOHNSON"),
        "ELI LILLY" to listOf("LILLY"),
        "MERCK" to listOf("MERCK SHARP DOHME", "MERCK SHARP AND DOHME"),
        "ABBVIE" to listOf("ALLERGAN"),
        "BRISTOL MYERS SQUIBB" to listOf("BRISTOL MYERS", "CELGENE"),
        "AMGEN" to listOf("AMGEN"),
        "GILEAD SCIENCES" to listOf("GILEAD"),
        "MEDTRONIC" to listOf("MEDTRONIC"),
        "BAXTER" to listOf("BAXTER"),
        "BECTON DICKINSON" to listOf("BECTON DICKINSON", "CAREFUSION", "BARD"),
        "MERCK KGAA" to listOf("EMD SERONO", "MERCK KGAA"),
        "ABBOTT" to listOf("ABBOTT"),
        "TEVA" to listOf("TEVA"),
        "VIATRIS" to listOf("MYLAN"),
        "NOVO NORDISK" to listOf("NOVO NORDISK"),
        "GLAXOSMITHKLINE" to listOf("GLAXOSMITHKLINE", "GSK"),
        "GSK" to listOf("GLAXOSMITHKLINE", "GSK"),
        "ASTRAZENECA" to listOf("ASTRAZENECA"),
        "NOVARTIS" to listOf("NOVARTIS", "SANDOZ"),
        "SANOFI" to listOf("SANOFI", "GENZYME"),
        "BAYER" to listOf("BAYER"),
        "ROCHE" to listOf("GENENTECH", "HOFFMANN LA ROCHE", "ROCHE"),
        "FRESENIUS MEDICAL CARE" to listOf("FRESENIUS MEDCL", "FRESENIUS MEDICAL"),
    )

    // Names under which the FDA may list the company: the normalized name and known subsidiaries.
    fun namesOf(firma: String): List<String> {
        val n = normal(firma)
        val kurz = n.split(' ').take(2).joinToString(" ")
        return (listOf(n) + (ALIAS[n] ?: ALIAS[kurz] ?: ALIAS[n.substringBefore(' ')]).orEmpty()).distinct()
    }

    // Whether an FDA company name matches one of the names: equal, as the start of a word (at least five letters in the first
    // word, so that short names do not hit unrelated companies) or as „A <NAME> COMPANY“ and „SUBSIDIARY OF <NAME>“.
    fun fitsTo(fdaName: String, namen: List<String>): Boolean {
        val f = normal(fdaName)
        val roh = " " + fdaName.uppercase().replace(Regex("[^A-Z0-9 ]"), " ").replace(Regex(" +"), " ") + " "
        return namen.any { n ->
            f == n || (n.substringBefore(' ').length >= 5 && (f.startsWith("$n ") || " $f ".contains(" $n "))) ||
                roh.contains(" A $n COMPANY ") || roh.contains(" SUBSIDIARY OF $n ") || roh.contains(" OF $n ")
        }
    }

    private fun toApiDate(iso: String) = iso.replace("-", "")
    private fun toIsoDate(api: String) = if (api.length == 8) "${api.take(4)}-${api.substring(4, 6)}-${api.substring(6)}" else api

    // Drugs@FDA: applications (NDA, BLA) with submissions in the period, sponsor starts with the first word of the name.
    fun approvalUrl(name: String, von: String, bis: String): String {
        val wort = name.substringBefore(' ')
        return "https://api.fda.gov/drug/drugsfda.json?search=sponsor_name:$wort*+AND+(application_number:NDA*+OR+application_number:BLA*)" +
            "+AND+submissions.submission_status_date:[${toApiDate(von)}+TO+${toApiDate(bis)}]&limit=100"
    }

    fun recallUrl(geraet: Boolean, name: String, von: String, bis: String): String {
        val art = if (geraet) "device" else "drug"
        val q = java.net.URLEncoder.encode("\"$name\"", "UTF-8")
        return "https://api.fda.gov/$art/enforcement.json?search=recalling_firm:$q+AND+report_date:[${toApiDate(von)}+TO+${toApiDate(bis)}]&sort=report_date:desc&limit=100"
    }

    private fun JsonObject.text(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()

    private fun resultsOf(text: String): JsonArray =
        runCatching { Json.parseToJsonElement(text).jsonObject["results"]?.jsonArray }.getOrNull() ?: JsonArray(emptyList())

    // The company's approvals in the period: first approvals (ORIG) and new uses (supplement EFFICACY), only approved ones.
    fun parseApprovals(text: String, namen: List<String>, von: String, bis: String): List<Zulassung> {
        val aus = mutableListOf<Zulassung>()
        for (e in resultsOf(text)) {
            val o = e.jsonObject
            if (!fitsTo(o.text("sponsor_name"), namen)) continue
            val produkt = o["products"]?.jsonArray?.firstOrNull()?.jsonObject
            val marke = produkt?.text("brand_name").orEmpty()
            val wirkstoff = produkt?.get("active_ingredients")?.jsonArray?.joinToString(", ") { it.jsonObject.text("name") }.orEmpty()
            for (s in o["submissions"]?.jsonArray.orEmpty()) {
                val su = s.jsonObject
                if (su.text("submission_status") != "AP") continue
                val tag = toIsoDate(su.text("submission_status_date"))
                if (tag < von || tag > bis) continue
                val typ = su.text("submission_type")
                val klasse = su.text("submission_class_code")
                val art = when {
                    typ == "ORIG" && (klasse.startsWith("TYPE 1") || o.text("application_number").startsWith("BLA")) -> Art.NEU
                    typ == "ORIG" -> Art.ORIGINAL
                    typ == "SUPPL" && klasse == "EFFICACY" -> Art.ANWENDUNG
                    else -> continue
                }
                aus.add(Zulassung(o.text("application_number"), marke, wirkstoff, art, tag, su.text("review_priority") == "PRIORITY"))
            }
        }
        return aus.distinctBy { it.marke.ifBlank { it.nummer } + it.tag + it.art }.sortedByDescending { it.tag }
    }

    fun parseRecalls(text: String, namen: List<String>, geraet: Boolean): List<Rueckruf> =
        resultsOf(text).mapNotNull { e ->
            val o = e.jsonObject
            if (!fitsTo(o.text("recalling_firm"), namen)) return@mapNotNull null
            val klasse = when (o.text("classification").substringAfter("Class ").trim()) { "I" -> 1; "II" -> 2; "III" -> 3; else -> 0 }
            Rueckruf(
                o.text("recall_number"), klasse, o.text("product_description").replace(Regex("\\s+"), " ").trim(),
                o.text("reason_for_recall").replace(Regex("\\s+"), " ").trim(), toIsoDate(o.text("report_date")),
                o.text("status").equals("Ongoing", true), geraet,
            )
        }
}
