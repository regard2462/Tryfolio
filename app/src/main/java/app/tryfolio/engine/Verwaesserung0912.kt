package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// [0912, IDEEN-088 item 1] Dilution through contracts that can entail new shares, from filings and reports with the SEC:
//  - ATM program ("at the market", Sales Agreement, Equity Distribution Agreement) in 424B5, 8-K and the company's report
//  - convertible bonds and warrants with a variable conversion price (discount to prices of the last days) in the notes of 10-Q and 10-K
//  - authorised versus outstanding shares (XBRL CommonStockSharesAuthorized and CommonStockSharesOutstanding from the companyfacts)
//    and a proposal for more authorised shares (DEF 14A)
// Pure text rules and calculation without network. The rules each need several features in the same sentence or context, so that accounting
// vocabulary ("conversion price" in every convertible bond, "market" in every report) alone reports nothing. Hits are indications from the
// wording, not a finding: the text of a report may name a terminated program.
object VerwaesserungText {

    // [0.90] Terms that authorizedShares() reads from the companyfacts (FaktenFilter)
    val BEGRIFFE: Set<String> = setOf("CommonStockSharesAuthorized", "CommonStockSharesOutstanding", "EntityCommonStockSharesOutstanding")

    // Bit mask of the findings
    const val ATM = 1
    const val WANDEL = 2
    const val GENEHMIGT = 4
    const val ERHOEHUNG = 8

    // Only in the document read (never in the mask of the contracts): the text reports the ATM program as terminated
    const val BEENDET = 16

    // Share of the authorised shares from which the finding applies (issued divided by authorised)
    const val GENEHMIGT_AB = 0.90

    // ------------------------------------------------------------ Text

    // Text on one line with straight quotes and hyphens, lower case (the rules are written in lower case)
    internal fun smoothed(text: String): String = text.lowercase()
        .replace(Regex("[\\u2010-\\u2015\\u2212]"), "-").replace(Regex("[\\u201C\\u201D\\u201E\\u00AB\\u00BB]"), "\"").replace(Regex("[\\u2018\\u2019]"), "'")
        .replace(Char(0xA0), ' ').replace(Regex("\\s+"), " ")
        // Periods in abbreviations and initials ("Co.,", "H.C. Wainwright", "U.S.") end no sentence; the rules search within a sentence
        .replace(Regex("\\b(co|inc|corp|ltd|llc|lp|no|nos)\\."), "\$1").replace(Regex("\\b([a-z])\\.(?=[ a-z])"), "\$1")

    private const val IM_MARKT = "at[- ]the[- ]market"
    private const val VERTRAG = "(?:sales|equity distribution|open market sale|controlled equity offering|at market issuance sales|equity offering sales|capital on demand(?:\\(tm\\))? sales|sales agency|equity sales|at-the-market issuance sales)(?: agency)? agreement"

    // Gap within a sentence: no period, except in numbers ("$0.00001 per share" often stands between program and contract)
    private const val LUECKE = "(?:[^.]|\\.(?=\\d))"

    private val ATM_MIT_VERTRAG = Regex("$IM_MARKT$LUECKE{0,400}$VERTRAG|$VERTRAG$LUECKE{0,400}$IM_MARKT")
    private val ATM_ABKUERZUNG = Regex("\\batm (?:program|offering|facility|agreement|sales agreement|equity program)\\b")
    private val ATM_VERTRAG_ALLEIN = Regex("\\b(?:open market sale agreement|equity distribution agreement|controlled equity offering(?:\\(sm\\))? sales agreement)\\b")
    private val ATM_VERKAUFSSTELLE = Regex("$IM_MARKT (?:offering|offerings|issuance|program)$LUECKE{0,300}(?:sales agent|placement agent|agent)")
    // Cover page of a prospectus supplement: the amount stands before the share class ("Up to $8,000,000 Common Stock"); a credit line in an 8-K does not count
    private val KREDIT = Regex("credit|revolv|loan|borrow|drawn")
    private val BETRAG_TITEL = Regex("up to (?:an aggregate (?:offering price|amount) of )?\\$\\s?([\\d.,]+)\\s*(million|billion)?\\s*(?:of )?(?:our )?(?:shares of )?(?:common stock|ordinary shares|american depositary|class a)")
    private val BETRAG = Regex("up to (?:an aggregate (?:offering price|amount) of )?\\$\\s?([\\d.,]+)\\s*(million|billion)?")

    // ATM program in the text of a filing. betrag: maximum amount in dollars, if stated (null otherwise). Searched in the first
    // 60 000 characters (for 424B5 and 8-K it is on the cover page or in the first section, in the report in liquidity and notes).
    class Atm(val betrag: Double?)

    fun detectAtmProgram(text: String): Atm? {
        val t = smoothed(text.take(1_500_000))
        // A sentence that connects "at the market" and a contract name, or a contract name that stands only for ATM programs,
        // or the abbreviation ATM with program; a bare "at the market" (e.g. "Aufträge zum Marktpreis" (orders at market price)) does not count
        val treffer = ATM_MIT_VERTRAG.find(t) ?: ATM_ABKUERZUNG.find(t) ?: ATM_VERTRAG_ALLEIN.find(t) ?: ATM_VERKAUFSSTELLE.find(t) ?: return null
        // Exchange trading in a bank's own shares or price "at the market" without a sale of new shares: the hit needs shares nearby
        val umfeld = t.substring(maxOf(0, treffer.range.first - 600), minOf(t.length, treffer.range.last + 1200))
        if (!Regex("\\b(?:shares|common stock|ordinary shares|american depositary|ads)\\b").containsMatchIn(umfeld)) return null
        val b = BETRAG.find(umfeld)?.let { m ->
            // A credit line ("up to $20 million may be drawn under the credit facility") is not a program about new shares
            if (KREDIT.containsMatchIn(umfeld.substring(m.range.last + 1).take(100))) return@let null
            val zahl = m.groupValues[1].trimEnd('.', ',').replace(",", "").toDoubleOrNull() ?: return@let null
            zahl * when (m.groupValues[2]) { "million" -> 1e6; "billion" -> 1e9; else -> 1.0 }
        }?.takeIf { it >= 1_000_000.0 }
        // Prospectus supplement: the maximum amount is on the cover page ("Up to $5,000,000 Common Stock"), far before the position of the contract
        ?: if (treffer.range.first < 12_000) BETRAG_TITEL.find(t.take(3_000))?.let { m ->
            val zahl = m.groupValues[1].trimEnd('.', ',').replace(",", "").toDoubleOrNull() ?: return@let null
            zahl * when (m.groupValues[2]) { "million" -> 1e6; "billion" -> 1e9; else -> 1.0 }
        }?.takeIf { it >= 1_000_000.0 } else null
        return Atm(b)
    }

    // ------------------------------------------------------------ Terminated ATM program
    // Termination stands in the 8-K (Item 1.02), in the report or in a prospectus supplement as a statement in the past tense ("terminated the
    // Sales Agreement"). Contract clauses ("may be terminated by either party", "until terminated") and negations do not count, nor
    // does replacement by a new contract in the same filing.
    private val BEENDET_VERB = Regex(
        "\\b(?:we|us|company|parties|issuer|registrant|agent|(?:[a-z.&,-]+ ){1,4}(?:and|&) (?:[a-z.&,-]+ ){0,3}[a-z.&,-]+) (?:have |has |had |hereby |mutually |each |both |voluntarily |also |subsequently |then )*terminated\\b" +
            "|\\b(?:was|were|been|hereby|now) (?:mutually |voluntarily |effectively |subsequently |duly )?terminated\\b" +
            "|\\b(?:delivered|gave|provided|sent|issued|received) (?:\\w+ ){0,3}notice of (?:its |our |their |the )?termination\\b" +
            "|\\b(?:are|is) no longer (?:offering|selling|issuing|able to (?:offer|sell))\\b",
    )
    private val BEENDET_VERNEINT = Regex("\\b(?:not|never|no|neither|nor|unless|until|if|once|upon|whether) (?:\\w+ ){0,4}$")
    private val BEENDET_ERSATZ = Regex("\\b(?:replac\\w+|supersed\\w+|in lieu|in place of|amended and restated|new (?:sales|equity distribution|at[- ]the[- ]market|open market|controlled equity|atm)|simultaneously|concurrently|successor)\\b")
    private val ATM_BEZUG = Regex("sales agreement|equity distribution|at[- ]the[- ]market|\\batm\\b|open market sale|controlled equity|sales agency|equity offering|offering agreement")

    // streng: the text must also name an ATM program otherwise (report, prospectus supplement). An 8-K with Item 1.02 stands on its own:
    // the sentence names the contract, shares or a sales agent must occur in the text.
    fun isAtmEnded(text: String, streng: Boolean = true): Boolean {
        val t = smoothed(text.take(6_000_000))
        if (streng && detectAtmProgram(t) == null) return false
        if (!streng && !Regex("\\b(?:shares|common stock|ordinary shares|sales agent|placement agent|agent)\\b").containsMatchIn(t)) return false
        for ((n, m) in BEENDET_VERB.findAllSparingly(t).withIndex()) {
            if (n >= 40) break
            val r = sentenceAround(t, m.range.first)
            val satz = t.substring(r.first, minOf(t.length, r.last + 1))
            if (!ATM_BEZUG.containsMatchIn(satz)) continue
            // Negation or condition directly before the verb ("has not terminated", "if the agreement is terminated")
            val vor = t.substring(maxOf(r.first, m.range.first - 40), m.range.first + m.value.indexOf("terminated").coerceAtLeast(0))
            if (BEENDET_VERNEINT.containsMatchIn(vor) || Regex("\\b(?:be|may|can|shall|will|would|could) (?:\\w+ ){0,2}$").containsMatchIn(vor)) continue
            val naechster = t.indexOf(". ", r.last + 1).let { e -> if (e < 0) t.length else minOf(t.length, e + 1) }
            if (BEENDET_ERSATZ.containsMatchIn(t.substring(r.first, maxOf(naechster, r.last + 1)))) continue
            return true
        }
        return false
    }

    // Convertible bonds or warrants with a variable price: the sentence names a conversion or exercise and a price that follows from prices of the
    // last days with a discount, or explicitly a variable conversion price or full ratchet protection for warrants.
    private val VARIABEL_AUSDRUECKLICH = Regex("\\bvariable (?:conversion|exercise) (?:price|rate)\\b|\\bfull[- ]ratchet\\b[^.]{0,200}(?:warrant|convertible|conversion)|(?:warrant|convertible)[^.]{0,200}\\bfull[- ]ratchet\\b")
    private val NUR_BEISPIEL = Regex("\\b(?:may|could|would|might) (?:also )?(?:be|become) convertible\\b|\\bnon-convertible\\b")
    private val ABSCHLAG = Regex("\\bdiscount\\b[^.]{0,60}\\b(?:to|of|from)\\b[^.]{0,40}\\b(?:lowest|volume[- ]weighted|vwap|average|closing|trading price|market price)|\\d{2,3}(?:\\.\\d+)?% of (?:the )?(?:lowest|average|volume[- ]weighted|vwap|closing|market|trading)")
    private val SCHULDTITEL = Regex("\\b(?:notes?|debentures?|preferred|convertible|warrants?)\\b")

    // Sentence around position i: up to the next period with space before and after, at most 500 characters per side
    private fun sentenceAround(t: String, i: Int): IntRange {
        var von = maxOf(0, i - 500)
        val vp = t.lastIndexOf(". ", i)
        if (vp >= von) von = vp + 2
        var bis = minOf(t.length, i + 500)
        val np = t.indexOf(". ", i)
        if (np in 0 until bis) bis = np + 1
        return von until bis
    }

    fun isVariableConversion(text: String): Boolean {
        val t = smoothed(text.take(6_000_000))
        if (VARIABEL_AUSDRUECKLICH.containsMatchIn(t)) return true
        var i = t.indexOf("conver")
        while (i >= 0) {
            val r = sentenceAround(t, i)
            val s = t.substring(r.first, r.last + 1)
            if ((s.contains("price") || s.contains("rate")) && !NUR_BEISPIEL.containsMatchIn(s) && SCHULDTITEL.containsMatchIn(s) && ABSCHLAG.containsMatchIn(s)) return true
            i = t.indexOf("conver", maxOf(r.last + 1, i + 6))
        }
        return false
    }

    // Proposal for more authorised shares in an invitation to the annual general meeting (DEF 14A, PRE 14A)
    private val ERHOEHUNG_ANTRAG = Regex(
        "(?:proposal|amend\\w*|vote)[^.]{0,300}\\bincrease (?:the )?(?:total |aggregate )?(?:number of )?(?:our )?(?:authorized|authorised)(?: number of)? shares(?: of (?:our )?common stock)?" +
            "|\\bincrease (?:the )?(?:total |aggregate )?(?:number of )?(?:our )?(?:authorized|authorised)(?: number of)? shares of (?:our )?common stock (?:from|by|to)\\b",
    )

    fun isIncreaseApproved(text: String): Boolean = ERHOEHUNG_ANTRAG.containsMatchIn(smoothed(text))

    // ------------------------------------------------------------ Authorised versus outstanding shares (companyfacts)

    // anteil: issued divided by authorised shares (0 to 1); ende: reference date of the figure
    class Genehmigt(val genehmigt: Double, val ausgegeben: Double, val anteil: Double, val ende: String)

    private val json = Json { ignoreUnknownKeys = true }

    private class P(val ende: String, val wert: Double, val konto: String, val eingang: String)

    private fun pointsOf(namensraum: JsonObject?, name: String): List<P> {
        val reihe = ((namensraum?.get(name) as? JsonObject)?.get("units") as? JsonObject)?.get("shares") as? JsonArray ?: return emptyList()
        return reihe.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val ende = (o["end"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.length >= 10 } ?: return@mapNotNull null
            val v = (o["val"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            P(ende, v, (o["accn"] as? JsonPrimitive)?.contentOrNull.orEmpty(), (o["filed"] as? JsonPrimitive)?.contentOrNull.orEmpty())
        }
    }

    // Latest balance sheet in which authorised and issued shares of the same filing stand. Issued: CommonStockSharesOutstanding,
    // otherwise the cover page (dei). A ratio above 1.05 contradicts itself (several share classes, only one named) and does not apply. Reference date
    // at most 18 months before today (YYYY-MM-DD).
    fun authorizedShares(factsText: String, heute: String): Genehmigt? = runCatching {
        val facts = (json.parseToJsonElement(factsText) as? JsonObject)?.get("facts") as? JsonObject ?: return@runCatching null
        val gaap = facts["us-gaap"] as? JsonObject ?: return@runCatching null
        val dei = facts["dei"] as? JsonObject
        val genehmigt = pointsOf(gaap, "CommonStockSharesAuthorized")
        if (genehmigt.isEmpty()) return@runCatching null
        val aus = pointsOf(gaap, "CommonStockSharesOutstanding")
        val grenze = ExportRechnung.daysOf(heute)?.minus(548L)
        for (g in genehmigt.sortedWith(compareByDescending<P> { it.ende }.thenByDescending { it.eingang })) {
            if (grenze != null && (ExportRechnung.daysOf(g.ende) ?: 0L) < grenze) return@runCatching null
            val a = aus.firstOrNull { it.konto == g.konto && it.ende == g.ende }
                ?: pointsOf(dei, "EntityCommonStockSharesOutstanding").firstOrNull { it.konto == g.konto }
                ?: continue
            val anteil = a.wert / g.wert
            if (anteil > 1.05) return@runCatching null
            return@runCatching Genehmigt(g.wert, a.wert, anteil.coerceAtMost(1.0), g.ende)
        }
        null
    }.getOrNull()

    // ------------------------------------------------------------ Result

    // Findings of a company: maske (ATM, WANDEL, GENEHMIGT, ERHOEHUNG), maximum amount of the ATM program (0 unknown) and share of
    // authorised shares (0 unknown)
    data class Vertraege(val maske: Int = 0, val atmBetrag: Double = 0.0, val genehmigtAnteil: Double = 0.0) {
        val leer: Boolean get() = maske == 0
    }

    fun contractMap(atm: Atm?, wandel: Boolean, genehmigt: Genehmigt?, erhoehung: Boolean): Vertraege {
        var m = 0
        if (atm != null) m = m or ATM
        if (wandel) m = m or WANDEL
        val voll = genehmigt != null && genehmigt.anteil >= GENEHMIGT_AB
        if (voll) m = m or GENEHMIGT
        // A proposal for more authorised shares counts together with the level of authorised shares, even if it is still below 90 %
        if (erhoehung) m = m or ERHOEHUNG
        return Vertraege(m, atm?.betrag ?: 0.0, if (genehmigt != null && (voll || erhoehung)) genehmigt.anteil else 0.0)
    }
}
