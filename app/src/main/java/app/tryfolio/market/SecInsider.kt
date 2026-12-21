package app.tryfolio.market

import app.tryfolio.engine.InsiderTrend
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import app.tryfolio.engine.findAllSparingly

// Insider transactions on US exchanges (since 5.6): filings under Form 4 at the SEC. Officers, directors and shareholders
// over 10 % report purchases and sales of shares of their company. Only purchases (P) and sales (S)
// on the exchange are counted; combined per filing and direction.
// The app fetches the filings on the device (daily indexes and the list per issuer) and stores them only there. This
// works only if a contact address for the SEC is entered under „Zugaenge“: the SEC delivers its archive only to fetches
// with contact information in the identifier.
object SecInsider {
    const val QUELLE = "U.S. Securities and Exchange Commission (EDGAR, Form 4)"

    @Serializable
    data class Geschaeft(
        // ID of the filing (Accession Number).
        val a: String,
        // Ticker symbol and name of the issuer, CIK.
        val k: String,
        val e: String,
        val c: String = "",
        // Reporting person, role (S top, F management, A supervision/director, N 10 % shareholder or other), title.
        val p: String,
        val r: String = "N",
        val t: String = "",
        // Purchase (true) or sale.
        val kauf: Boolean,
        // Day of the transaction and of the filing, YYYY-MM-DD.
        val d: String,
        val f: String = "",
        // Units, average price and value in US dollars, holdings afterwards.
        val n: Double = 0.0,
        val preis: Double = 0.0,
        val wert: Double = 0.0,
        val nach: Double? = null,
        // Sale from a plan set up in advance (Rule 10b5-1).
        val plan: Boolean = false,
        // Units only from directly held rows (since 5.94); null for older states without this figure.
        val nd: Double? = null,
        // Exercise price per share of an option that was exercised (code M) and sold on the same day (since 0.79); null without
        // exercise on the day of the sale or for grants without price. Only for sales.
        val ap: Double? = null,
        // ID of a closely associated private individual (salted, see Nahestehend); then p holds the placeholder.
        val pk: String = "",
    ) {
        // Key of the person for counting and grouping: the name, for closely associated persons placeholder with ID.
        val person: String get() = Nahestehend.personOf(p, pk)

        // Name for display, for closely associated persons the role without name.
        val anzeigeName: String get() = Nahestehend.displayOf(p, e)

        private val nDirekt: Double get() = nd ?: n

        // Amount beyond SecInsider.BETRAG_MAX
        val unplausibel: Boolean get() = wert > BETRAG_MAX

        // Share of own direct holdings (see InsiderTrend.Geschaeft.anteil); null without holdings figure.
        val anteil: Double?
            get() {
                val b = nach ?: return null
                val m = nDirekt
                if (m <= 0) return null
                return if (kauf) (if (b > 0) (m / b).coerceAtMost(1.0) else null) else m / (b + m)
            }

        // Holdings before the transaction, from holdings afterwards and number of units.
        val vor: Double? get() = nach?.let { if (kauf) (it - nDirekt).coerceAtLeast(0.0) else it + nDirekt }

        val rolle: InsiderTrend.Rolle
            get() = when (r) {
                "S" -> InsiderTrend.Rolle.SPITZE
                "F" -> InsiderTrend.Rolle.FUEHRUNG
                "A" -> InsiderTrend.Rolle.AUFSICHT
                else -> InsiderTrend.Rolle.NAHE
            }
    }

    @Serializable
    data class Datei(
        val stand: String = "",
        val quelle: String = QUELLE,
        val geschaefte: List<Geschaeft> = emptyList(),
        val abgerufen: Long = 0L,
        // Span without data between the shipped state and the period fetched later (YYYY-MM-DD), empty without a gap.
        val lueckeVon: String = "",
        val lueckeBis: String = "",
        // Per symbol the date of this security's filings (since 0.79), if the app has fetched them individually (SEC list of the issuer or Nasdaq).
        val standJe: Map<String, Nq> = emptyMap(),
        // Loaded quarterly data sets of the SEC ("2026q3"), each quarter only once.
        val quartale: List<String> = emptyList(),
        // Time (ms) at which the list of quarterly files was last read.
        val quartalPruefung: Long = 0L,
        // Day of the daily indexes at which the catch-up after the quarter end stands (YYYY-MM-DD), and how many of its filings
        // have already been read; empty without an open day.
        val tagCursor: String = "",
        val tagPos: Int = 0,
        // Start of the period that the first load of the quarters is still fetching (YYYY-MM-DD); empty if nothing is open. Only in memory.
        val nachholVon: String = "",
    ) {
        fun gapIn(): app.tryfolio.engine.Luecke.Spanne? = app.tryfolio.engine.Luecke.Spanne(lueckeVon, lueckeBis).takeIf { !it.leer }

        // State and gap that apply to a symbol: if the app has fetched the filings of this security individually, the data of this
        // security reaches up to their date, and the gap of the overall state is closed for it (unless the response was truncated).
        fun spanFor(symbol: String): Pair<String, app.tryfolio.engine.Luecke.Spanne?> {
            val q = standJe[symbol.trim().uppercase()] ?: return stand to gapIn()
            if (q.stand <= stand) return stand to gapIn()
            val l = app.tryfolio.engine.Luecke.Spanne(q.lueckeVon, q.lueckeBis).takeIf { !it.leer }
            return q.stand to l
        }
    }

    // Single fetch for a symbol: day (YYYY-MM-DD) and, if the response did not reach back to the state, the gap.
    @Serializable
    data class Nq(val stand: String = "", val lueckeVon: String = "", val lueckeBis: String = "")

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    // States without the marker "namen" (older stored ones) still carry the names as the SEC does
    // ("Musk Elon"): on reading, convert once to the display form. Written states carry the marker.
    private const val NAMEN = "namen"

    // Read and write without an intermediate tree: a stored state has tens of thousands of filings (several MB). As a JsonElement tree
    // it occupies a multiple of that in memory and exhausted the memory on devices with a 192 MB heap; read in typed form,
    // only the filings themselves remain. The marker is the last field (schreiben appends it).
    private fun isFlaggedRelated(text: String): Boolean = text.takeLast(64).contains("\"$NAMEN\":1")

    fun readFrom(text: String): Datei? = runCatching {
        val d = json.decodeFromString(Datei.serializer(), text)
        if (isFlaggedRelated(text)) d else d.copy(geschaefte = d.geschaefte.map { it.copy(p = displayNameOf(it.p)) })
    }.getOrNull()

    // Like lesen(text), but without holding the whole file as text: the filings are cut out of the bytes one by one and
    // each read on its own; the rest of the file (state, gap ...) is in a small text without the list. Peak memory
    // demand: the bytes and the read filings. Same result as lesen(bytes.decodeToString()).
    fun readFrom(bytes: ByteArray): Datei? = runCatching {
        val marke = "\"geschaefte\":[".encodeToByteArray()
        var von = -1
        for (k in 0..bytes.size - marke.size) {
            if (marke.indices.all { bytes[k + it] == marke[it] }) { von = k; break }
        }
        if (von < 0) return@runCatching readFrom(bytes.decodeToString())
        val liste = ArrayList<Geschaeft>()
        var i = von + marke.size
        var tiefe = 0
        var start = 0
        var imText = false
        var maskiert = false
        while (i < bytes.size) {
            val b = bytes[i].toInt().toChar()
            if (imText) {
                if (maskiert) maskiert = false else if (b == '\\') maskiert = true else if (b == '"') imText = false
            } else when (b) {
                '"' -> imText = true
                '{' -> { if (tiefe == 0) start = i; tiefe++ }
                '}' -> { tiefe--; if (tiefe == 0) liste += json.decodeFromString(Geschaeft.serializer(), bytes.decodeToString(start, i + 1)) }
                ']' -> if (tiefe == 0) break
            }
            i++
        }
        val rest = bytes.decodeToString(0, von + marke.size) + "]" + bytes.decodeToString(minOf(i + 1, bytes.size), bytes.size)
        val d = json.decodeFromString(Datei.serializer(), rest).copy(geschaefte = liste)
        if (isFlaggedRelated(bytes.decodeToString(maxOf(0, bytes.size - 64), bytes.size))) d else d.copy(geschaefte = d.geschaefte.map { it.copy(p = displayNameOf(it.p)) })
    }.getOrNull()

    fun writeOut(d: Datei): String = encodeFileBytes(d).decodeToString()

    // Like writeOut(d), but without a text of the whole file: each filing is encoded individually and copied into an array of exactly
    // fitting size. Peak demand: the encoded filings and the finished bytes, instead of a text buffer of a multiple of the file.
    fun encodeFileBytes(d: Datei): ByteArray {
        val kopf = json.encodeToString(Datei.serializer(), d.copy(geschaefte = emptyList())).trim().removePrefix("{").removeSuffix("}")
        val anfang = "{\"geschaefte\":[".encodeToByteArray()
        val ende = ("]" + (if (kopf.isEmpty()) "" else ",$kopf") + ",\"$NAMEN\":1}").encodeToByteArray()
        val teile = ArrayList<ByteArray>(d.geschaefte.size)
        var groesse = anfang.size + ende.size + maxOf(0, d.geschaefte.size - 1)
        for (g in d.geschaefte) json.encodeToString(Geschaeft.serializer(), g).encodeToByteArray().also { teile += it; groesse += it.size }
        val aus = ByteArray(groesse)
        anfang.copyInto(aus, 0)
        var o = anfang.size
        for ((i, t) in teile.withIndex()) {
            if (i > 0) aus[o++] = ','.code.toByte()
            t.copyInto(aus, o)
            o += t.size
        }
        ende.copyInto(aus, o)
        return aus
    }

    // Role from the details of the filing: CEO, CFO, President, Chair to the top, other officers, directors, otherwise close.
    // Vice presidents and deputies do not count as top (17 CFR 240.16a-1(f) separates them from the President).
    private val CEO_CFO = Regex("chief executive|\\bceo\\b|chief financial|\\bcfo\\b|principal executive|principal financial")
    private val VIZE = Regex("\\bvice\\b|\\bvp\\b|\\bsvp\\b|\\bevp\\b|deputy|assistant|co-president")
    private val PRAESIDENT = Regex("\\bpresident\\b|\\bchair(man|woman|person)?\\b")

    fun roleOf(director: Boolean, officer: Boolean, titel: String): String {
        val t = titel.lowercase()
        val spitze = CEO_CFO.containsMatchIn(t) || (!VIZE.containsMatchIn(t) && PRAESIDENT.containsMatchIn(t))
        return when {
            (officer || director) && spitze -> "S"
            officer -> "F"
            director -> "A"
            else -> "N"
        }
    }

    // ------------------------------------------------------------ Reading Form 4 (XML)

    private fun valueFor(xml: String, tag: String): String =
        Regex("<$tag>\\s*(?:<value>)?\\s*([^<]*?)\\s*(?:</value>)?\\s*(?:<footnoteId[^>]*/>\\s*)*</$tag>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim().orEmpty()

    private fun ja(s: String) = s == "1" || s.equals("true", true)

    // [0.88 Welle 1] Filings before April 2023 do not have the checkbox "aff10b5One"; there the footnotes name the plan ("pursuant to a Rule
    // 10b5-1 trading plan"). The fallback applies only if the element is missing: an explicitly empty checkbox (0, false) remains decisive.
    // A footnote that negates the plan ("not pursuant to ... 10b5-1") does not count.
    private val PLAN_TEXT = Regex("(?i)\\b10b5-1\\b")
    private val PLAN_NEIN = Regex("(?i)\\b(?:not|no|without)\\b[^.]{0,60}\\b10b5-1\\b")

    internal fun hasPlanInFootnote(xml: String): Boolean {
        if (Regex("<aff10b5One>").containsMatchIn(xml)) return false
        return Regex("<footnote\\b[^>]*>(.*?)</footnote>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(xml).any { f ->
            val t = f.groupValues[1]
            PLAN_TEXT.containsMatchIn(t) && !PLAN_NEIN.containsMatchIn(t)
        }
    }

    private val FIRMA = Regex(
        "\\b(INC|LLC|L\\.?L\\.?C|L\\.?P|LTD|LIMITED|CORP|CORPORATION|CO|COMPANY|TRUST|FUND|PARTNERS|PARTNERSHIP|HOLDINGS?|CAPITAL|GROUP|" +
            "MANAGEMENT|ADVISORS?|ADVISERS?|BANK|PLC|S\\.?A|AG|N\\.?V|GMBH|FOUNDATION|ASSOCIATES|INVESTMENTS?|ESTATE|VENTURES|SECURITIES|FAMILY)\\b\\.?",
        RegexOption.IGNORE_CASE,
    )
    private val ZUSATZ = setOf("JR", "JR.", "SR", "SR.", "II", "III", "IV")

    // Form 4 names persons "last first middle" ("Musk Elon"): shown is "first middle last", suffixes like Jr.
    // stay at the end; all caps becomes initial capitals. Companies and single words stay as they are.
    fun displayNameOf(roh: String): String {
        val t = roh.trim()
        if (t.isEmpty() || FIRMA.containsMatchIn(t) || t.any { it.isDigit() || it == '&' || it == '/' }) return t
        val teile = (if (',' in t) t.split(',', limit = 2).let { (n, v) -> listOf(n.trim()) + v.trim().split(' ') } else t.split(' '))
            .filter { it.isNotBlank() }
        if (teile.size < 2) return t
        val zusatz = teile.drop(1).filter { it.uppercase() in ZUSATZ }
        val vor = teile.drop(1).filter { it.uppercase() !in ZUSATZ }
        if (vor.isEmpty()) return t
        return app.tryfolio.engine.Runde8bLogik.personName((vor + teile.first() + zusatz).joinToString(" "))
    }

    private fun text(s: String) = s.replace("&amp;", "&").replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").trim()

    internal data class Zeile(val kauf: Boolean, val tag: String, val stueck: Double, val preis: Double, val nach: Double?, val direkt: Boolean)

    // Details of a reporting person: relationships to the issuer, title, text for "Other" and name in display form.
    internal class Melder(
        val director: Boolean, val officer: Boolean, val zehnProzent: Boolean, val andere: Boolean,
        val titel: String, val andererText: String, val name: String,
    )

    private val VERWANDT = Regex(
        "\\b(spouse|wife|husband|son|daughter|father|mother|brother|sister|sibling|child|children|parent|relative|in-law|family member|immediate family|" +
            "grandson|granddaughter|grandfather|grandmother|stepson|stepdaughter|stepfather|stepmother)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Closely associated private individual: reports only under "Other" (neither director nor officer nor 10 % shareholder), has the name
    // of a natural person (not a company), and the text on the relationship names a family tie.
    internal fun isRelatedParty(m: Melder): Boolean =
        m.andere && !m.director && !m.officer && !m.zehnProzent && Nahestehend.isNaturalName(m.name) && VERWANDT.containsMatchIn(m.andererText)

    // Purchases and sales of a filing, combined per direction. With several reporting persons the one with the highest
    // role counts, name and title come from them; a closely associated private individual appears only with placeholder and salted ID.
    // ausuebung: per day units and sum of units times exercise price of the options (code M); empty without data.
    internal fun groupByTopic(
        accession: String, eingang: String, symbol: String, name: String, cik: String, melder: List<Melder>, plan: Boolean,
        zeilen: List<Zeile>, ausuebung: Map<String, Pair<Double, Double>> = emptyMap(),
    ): List<Geschaeft> {
        if (melder.isEmpty() || zeilen.isEmpty()) return emptyList()
        val rollen = melder.map { roleOf(it.director, it.officer, it.titel) }
        val r = listOf("S", "F", "A", "N").first { it in rollen }
        val erster = melder[rollen.indexOf(r)]
        val nahe = r == "N" && isRelatedParty(erster)
        val person = if (nahe) Nahestehend.PLATZHALTER else erster.name
        val pk = if (nahe) Nahestehend.keyOf(erster.name, cik.ifBlank { name }) else ""
        val titel = if (nahe) "" else erster.titel
        return zeilen.groupBy { it.kauf }.map { (kauf, g) ->
            val n = g.sumOf { it.stueck }
            val w = g.sumOf { it.stueck * it.preis }
            val direkt = g.filter { it.direkt }
            Geschaeft(
                a = accession, k = symbol, e = name, c = cik, p = person, r = r, t = titel, kauf = kauf,
                d = g.maxOf { it.tag }, f = eingang, n = n, preis = if (n > 0) w / n else 0.0, wert = w,
                nach = direkt.lastOrNull { it.nach != null }?.nach, plan = plan && !kauf, nd = direkt.sumOf { it.stueck },
                ap = if (kauf) null else ausuebung[g.maxOf { it.tag }]?.let { (st, sum) -> if (st > 0) sum / st else null },
                pk = pk,
            )
        }
    }

    // Purchases and sales of a Form 4 filing, combined per direction; empty for other transactions.
    fun parseForm4(xml: String, accession: String, eingang: String = ""): List<Geschaeft> {
        if (!xml.contains("<ownershipDocument")) return emptyList()
        val symbol = text(valueFor(xml, "issuerTradingSymbol")).uppercase()
        if (symbol.isBlank() || symbol == "NONE") return emptyList()
        val name = text(valueFor(xml, "issuerName"))
        val cik = valueFor(xml, "issuerCik").trimStart('0')
        val eigner = Regex("<reportingOwner>.*?</reportingOwner>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(xml).map { it.value }.toList()
        if (eigner.isEmpty()) return emptyList()
        val melder = eigner.map {
            Melder(
                ja(valueFor(it, "isDirector")), ja(valueFor(it, "isOfficer")), ja(valueFor(it, "isTenPercentOwner")), ja(valueFor(it, "isOther")),
                text(valueFor(it, "officerTitle")), text(valueFor(it, "otherText")), displayNameOf(text(valueFor(it, "rptOwnerName"))),
            )
        }
        val plan = ja(valueFor(xml, "aff10b5One")) || hasPlanInFootnote(xml)
        val zeilen = Regex("<nonDerivativeTransaction>.*?</nonDerivativeTransaction>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(xml).mapNotNull { m ->
            val g = m.value
            val code = valueFor(g, "transactionCode")
            if (code != "P" && code != "S") return@mapNotNull null
            val stueck = valueFor(g, "transactionShares").toDoubleOrNull() ?: return@mapNotNull null
            val preis = valueFor(g, "transactionPricePerShare").toDoubleOrNull() ?: 0.0
            // D direct, I indirect (e.g. via a trust); each row has its own holdings afterwards
            val direkt = valueFor(g, "directOrIndirectOwnership") != "I"
            Zeile(code == "P", valueFor(g, "transactionDate").take(10), stueck, preis, valueFor(g, "sharesOwnedFollowingTransaction").toDoubleOrNull(), direkt)
        }.toList()
        // Exercises of options (code M) per day with the exercise price, weighted by units
        val ausuebung = HashMap<String, Pair<Double, Double>>()
        Regex("<derivativeTransaction>.*?</derivativeTransaction>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(xml).forEach { m ->
            val g = m.value
            if (valueFor(g, "transactionCode") != "M") return@forEach
            val stueck = valueFor(g, "transactionShares").toDoubleOrNull() ?: return@forEach
            val preis = valueFor(g, "conversionOrExercisePrice").toDoubleOrNull()?.takeIf { it > 0 } ?: return@forEach
            val tag = valueFor(g, "transactionDate").take(10)
            val alt = ausuebung[tag] ?: (0.0 to 0.0)
            ausuebung[tag] = (alt.first + stueck) to (alt.second + stueck * preis)
        }
        return groupByTopic(accession, eingang, symbol, name, cik, melder, plan, zeilen, ausuebung)
    }

    // ------------------------------------------------------------ Evaluation

    // Merge new and known filings (one row per filing and direction), only from abTag, newest first.
    fun mergeTrades(alt: List<Geschaeft>, neu: List<Geschaeft>, abTag: String): List<Geschaeft> {
        val m = LinkedHashMap<String, Geschaeft>()
        (alt + neu).forEach { m[it.a + "|" + it.kauf] = it }
        return tidyUp(m.values.filter { it.d >= abTag }.sortedWith(compareByDescending<Geschaeft> { it.d }.thenByDescending { it.f }.thenByDescending { it.a }))
    }

    // Compensate two errors of the filings themselves:
    // 1. The field for the price per share holds the total proceeds (price over 10,000 dollars, divided by the number of units
    //    a normal price): the value is then the reported amount, not units times amount.
    // 2. The same transaction by several joint filers (same security, day, direction, units, price, holdings afterwards):
    //    it counts once; the filing of the person with an office remains, otherwise the first.
    internal fun tidyUp(liste: List<Geschaeft>): List<Geschaeft> {
        // Nasdaq rows (ID nq-) give way to an SEC filing for the same person, the same day and the same direction
        fun personOf(g: Geschaeft) = Triple(g.k + "|" + NasdaqInsider.personKey(g.p), g.d, g.kauf)
        val sec = liste.filter { !it.a.startsWith(NasdaqInsider.KENNUNG) }.mapTo(HashSet()) { personOf(it) }
        val ohneDoppelte = liste.filter { !it.a.startsWith(NasdaqInsider.KENNUNG) || personOf(it) !in sec }
        val gerade = ohneDoppelte.map { g ->
            if (g.preis > 10_000.0 && g.n > 0.0 && g.preis / g.n < 1_000.0 && !g.k.startsWith("BRK")) g.copy(wert = g.preis, preis = g.preis / g.n) else g
        }
        fun keyOf(g: Geschaeft) = listOf(g.k, g.d, g.kauf, g.n, g.preis, g.nach).joinToString("|")
        val gruppen = gerade.filter { it.wert > 0 && it.nach != null }.groupBy(::keyOf).filterValues { v -> v.size > 1 && v.map { it.person.trim().lowercase() }.distinct().size > 1 }
        if (gruppen.isEmpty()) return gerade
        val bleibt = gruppen.mapValues { (_, v) -> v.firstOrNull { it.r != "N" } ?: v.first() }
        return gerade.filter { g -> if (g.wert > 0 && g.nach != null) bleibt[keyOf(g)]?.let { it === g } ?: true else true }
    }

    // [0.81] Amount of a single filing from which it is no longer credible (unit count or price entered wrongly, e.g. units times
    // total amount): a filing with more than this value or with more than the company's market value counts in no sum, no ranking
    // and no trend and stands as the filing's figure without a sum. Sales and purchases treated the same.
    const val BETRAG_MAX = 5_000_000_000.0

    // Leadership roles: top, management, supervision
    val LEITUNG: Set<String> = setOf("S", "F", "A")

    fun isImplausibleValue(wert: Double, marktwert: Double?): Boolean =
        wert > BETRAG_MAX || (marktwert != null && marktwert > 0 && wert > marktwert)

    fun trend(liste: List<Geschaeft>, abTag: String): InsiderTrend.Ergebnis? =
        InsiderTrend.evaluate(liste.filter { it.wert > 0 && !it.unplausibel }.map { InsiderTrend.Geschaeft(it.person, it.rolle, it.kauf, it.wert, it.d, it.plan, it.anteil) }, abTag)

    // Holdings of a person after their latest filing: units (only held directly) and value at the price kurs.
    data class Bestand(val person: String, val rolle: String, val titel: String, val stueck: Double, val tag: String)

    // Per person the holdings after the latest transaction with a holdings figure, largest first.
    fun holdingsByPerson(liste: List<Geschaeft>): List<Bestand> =
        liste.filter { it.nach != null }.groupBy { it.person.trim().lowercase() }.mapNotNull { (_, g) ->
            val j = g.maxWithOrNull(compareBy<Geschaeft> { it.d }.thenBy { it.f }.thenBy { it.a }) ?: return@mapNotNull null
            Bestand(j.anzeigeName, j.r, j.t, j.nach ?: 0.0, j.d)
        }.filter { it.stueck > 0 }.sortedByDescending { it.stueck }

    data class Firma(val kuerzel: String, val name: String, val kaeufe: Double, val verkaeufe: Double, val anzahlKaeufe: Int, val anzahlVerkaeufe: Int) {
        val netto: Double get() = kaeufe - verkaeufe
    }

    // Per company from abTag, strongest net purchases first.
    // nurLeitung: only executive board, executives and supervisory board (role S, F, A). Major shareholders and funds (role N, e.g. a
    // group that buys millions of additional shares over weeks) do not belong in a ranking of management: their sums are
    // not purchases of insiders in the sense of the list.
    fun companiesOf(liste: List<Geschaeft>, abTag: String, nurLeitung: Boolean = false): List<Firma> =
        liste.filter { it.d >= abTag && it.wert > 0 && !it.unplausibel && (!nurLeitung || it.r in LEITUNG) }.groupBy { it.k }.map { (k, g) ->
            Firma(k, g.first().e, g.filter { it.kauf }.sumOf { it.wert }, g.filter { !it.kauf }.sumOf { it.wert }, g.count { it.kauf }, g.count { !it.kauf })
        }.sortedByDescending { it.netto }

    // Is the address the random address generated by the app (twelve characters at example.org)? Then the person has not entered one of their own.
    fun isRandomContact(kontakt: String): Boolean = Regex("^[a-z0-9]{12}@example\\.org$").matches(kontakt.trim())

    // Alternative way if the SEC does not deliver the daily index (403): the list of filings per issuer at data.sec.gov
    // (submissions/CIK<cik>.json). At most ERSATZ_CIKS issuers are read, the opened security first, then portfolio and
    // watchlist, then the others with purchases.
    const val ERSATZ_CIKS = 40

    fun fallbackOrder(symbolCik: String?, eigene: Set<String>, gesucht: Set<String>, max: Int = ERSATZ_CIKS): List<String> =
        (listOfNotNull(symbolCik?.trimStart('0')) + eigene.map { it.trimStart('0') }.sorted() + gesucht.map { it.trimStart('0') }.sorted())
            .filter { it.isNotBlank() }.distinct().take(max)

    // Form 4 filings (only form "4", no 4/A) from the list of an issuer (submissions): Accession Numbers with date received
    // from ab (YYYY-MM-DD), in the order of the list (newest first), at most max.
    fun form4Accessions(submissions: String, ab: String, max: Int = 10): List<String> {
        val r = runCatching {
            val filings = (Json.parseToJsonElement(submissions) as? kotlinx.serialization.json.JsonObject)?.get("filings") as? kotlinx.serialization.json.JsonObject
            filings?.get("recent") as? kotlinx.serialization.json.JsonObject
        }.getOrNull() ?: return emptyList()
        fun columnOf(n: String) = (r[n] as? kotlinx.serialization.json.JsonArray)?.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty() }.orEmpty()
        val formen = columnOf("form")
        val nummern = columnOf("accessionNumber")
        val tage = columnOf("filingDate")
        return formen.indices.filter { formen[it] == "4" && (tage.getOrNull(it) ?: "") >= ab }.mapNotNull { nummern.getOrNull(it)?.takeIf { n -> n.isNotBlank() } }.take(max)
    }

    // Contact information without any link to a person: twelve random characters at a domain reserved for examples. Is
    // generated once per installation and prefilled if the user does not enter their own address.
    fun randomContact(): String = buildString { repeat(12) { append("abcdefghijklmnopqrstuvwxyz0123456789".random()) } } + "@example.org"

    // Identifier for the SEC: app, version and the entered contact address. null without address (then no fetch).
    fun identifierOf(kontakt: String): String? = Browserkennung.secUserAgent(kontakt)

    // SEC daily index with all filings of a day by form (form.JJJJMMTT.idx in the quarter folder).
    // The SEC's robots.txt allows /Archives but blocks /cgi-bin.
    fun dailyIndexUrl(tag: java.time.LocalDate): String =
        "https://www.sec.gov/Archives/edgar/daily-index/${tag.year}/QTR${(tag.monthValue - 1) / 3 + 1}/form." +
            tag.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + ".idx"

    // The last n trading days up to today, newest first; weekends and holidays of the US exchanges are dropped.
    fun recentTradingDays(heute: java.time.LocalDate, n: Int = 3): List<java.time.LocalDate> =
        generateSequence(heute) { it.minusDays(1) }.take(maxOf(15, n * 2 + 7)).filter { app.tryfolio.engine.WeitereQuellen.isUsTradingDay(it) }.take(n).toList()

    // Form 4 entries of a daily index: Accession Number and CIK from the file name, without 4/A and other
    // forms. Each filing is in the index once per party, it counts only once.
    fun parseDailyIndex(idx: String): List<Pair<String, String>> {
        val datei = Regex("edgar/data/(\\d+)/(\\d{10}-\\d{2}-\\d{6})\\.txt")
        return idx.lineSequence().filter { it.startsWith("4 ") }
            .mapNotNull { z -> datei.find(z)?.let { it.groupValues[2] to it.groupValues[1] } }
            .distinctBy { it.first }.toList()
    }

    // At most this many filings does one fetch load (two fetches with a pause per filing).
    const val ABRUF_BUDGET = 150

    // Issuers (CIK) whose new filings a daily fetch reads: those with a purchase on the exchange in the last 180 days
    // (basis of the buyer lists and clusters), plus the opened security. A daily index carries about 1,700
    // Form 4 rows; reading all of them would be neither necessary nor possible.
    fun wantedCiks(liste: List<Geschaeft>, symbol: String?, heute: String): Set<String> {
        val ab = runCatching { java.time.LocalDate.parse(heute).minusDays(180).toString() }.getOrDefault("")
        return liste.filter { it.c.isNotBlank() && ((it.kauf && it.d >= ab) || (symbol != null && it.k.equals(symbol, true))) }.mapTo(HashSet()) { it.c.trimStart('0') }
    }

    // Day-by-day advancing: days from old to new, per day the filings of the sought issuers that are still missing. A day
    // counts as covered if all its sought filings fit into this fetch budget (the first day always, so that the state
    // advances). After that advancing ends; the next fetch continues from there.
    class Vorlauf(private val budget: Int = ABRUF_BUDGET) {
        val abrufen = LinkedHashMap<String, String>()
        // First and last covered day (YYYY-MM-DD), null without a covered day
        var ab: String? = null
            private set
        var bis: String? = null
            private set

        // false if the day no longer fits into the budget (fetch ends before it)
        fun dayOf(tag: String, eintraege: List<Pair<String, String>>, gesucht: Set<String>, bekannt: Set<String>): Boolean {
            val noetig = eintraege.filter { (a, cik) -> cik.trimStart('0') in gesucht && a !in bekannt && a !in abrufen }
            if (abrufen.isNotEmpty() && abrufen.size + noetig.size > budget) return false
            noetig.forEach { (a, cik) -> abrufen[a] = cik }
            if (ab == null) ab = tag
            bis = tag
            return true
        }
    }

    // Archive address of a filing.
    fun filingArchiveUrl(cik: String, accession: String, datei: String): String =
        "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${accession.replace("-", "")}/$datei"

    fun filingDirectoryUrl(cik: String, accession: String): String =
        "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${accession.replace("-", "")}/index.json"

    // Accession Number and CIK from links to filing pages in the archive.
    fun parseLatestAtom(atom: String): List<Pair<String, String>> =
        Regex("/Archives/edgar/data/(\\d+)/\\d+/(\\d{10}-\\d{2}-\\d{6})-index\\.htm").findAllSparingly(atom)
            .map { it.groupValues[2] to it.groupValues[1] }.distinct().toList()

    // XML file of the filing in the directory (index.json): the first .xml except the schema.
    fun xmlFileName(indexJson: String): String? =
        Regex("\"name\"\\s*:\\s*\"([^\"]+\\.xml)\"").findAllSparingly(indexJson).map { it.groupValues[1] }.firstOrNull { !it.contains("index", true) }
}
