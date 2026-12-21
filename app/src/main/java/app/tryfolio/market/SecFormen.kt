package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparingly

// Further filings at the SEC (since 5.91): Form 144 announces the sale of shares from holdings of management
// or major shareholders (usually shortly before the sale), Schedule 13D and 13G report stakes from 5 %. 13D means:
// the holder wants to exert influence (activist), 13G: they hold the shares only as an investment. Both have existed as XML
// since 18.12.2024. As with Form 4 they are fetched only with a contact address under „Zugaenge“, per opened stock.
object SecFormen {
    @Serializable
    data class Verkauf(
        // ID of the filing, person, relationship to the issuer.
        val a: String,
        val p: String,
        val rolle: String = "",
        // Units, estimated market value in dollars, planned day and day of the filing (YYYY-MM-DD).
        val n: Double = 0.0,
        val wert: Double = 0.0,
        val tag: String = "",
        val gemeldet: String = "",
        val klasse: String = "",
    )

    @Serializable
    data class Halter(
        val a: String,
        val name: String,
        // Share in percent and units according to the filing.
        val anteil: Double = 0.0,
        val n: Double = 0.0,
        // 13D (active) or 13G (passive), amendment filing, day of the event and of the filing.
        val aktiv: Boolean = false,
        val aenderung: Boolean = false,
        val tag: String = "",
        val gemeldet: String = "",
        // Since 0.88: company in which the filing shows the stakes (name and CIK of the issuer according to the filing). For a filing by one
        // company on another this is the holding (Nvidia in CoreWeave).
        val emittent: String = "",
        val emittentCik: String = "",
        // Since 0.88 (Welle 1): intention of the holder according to Item 4 of a Schedule 13D (AKTIVISTISCH, UEBERNAHME, PASSIV; "-" without a readable statement,
        // empty for 13G and for states before Welle 1) and a short sentence from it.
        val absicht: String = "",
        val absichtText: String = "",
    )

    // Initial statement of an insider under Form 3 (since 0.88): who was newly reported when as director, officer or owner over 10 %.
    // rolle: S top, F management, A supervision, N 10 percent owner or other (like SecInsider.Geschaeft.r); firma: filer is a
    // company; n: units according to the filing (held directly), 0 without securities.
    @Serializable
    data class Erst(
        val a: String,
        val p: String,
        val cik: String = "",
        val rolle: String = "N",
        val titel: String = "",
        val tag: String = "",
        val n: Double = 0.0,
        val firma: Boolean = false,
    )

    @Serializable
    data class NpxEintrag(
        val accession: String,
        val form: String,
        val eingang: String,
        val berichtsDatum: String = "",
        val datei: String = "",
        val link: String = "",
    )

    @Serializable
    data class NpxUebersicht(
        val cik: String = "",
        val anzahl: Int = 0,
        val letztesDatum: String = "",
        val letzterLink: String = "",
        val eintraege: List<NpxEintrag> = emptyList(),
    )

    @Serializable
    data class Stand(
        val abgerufen: Long = 0L,
        val verkaeufe: List<Verkauf> = emptyList(),
        val halter: List<Halter> = emptyList(),
        val gelesen: List<String> = emptyList(),
        val npx: NpxUebersicht? = null,
        val erst: List<Erst> = emptyList(),
    )

    @Serializable
    data class Datei(val werte: Map<String, Stand> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // ------------------------------------------------------------ List of filings of an issuer

    fun submissionsUrl(cik: String) = "https://data.sec.gov/submissions/CIK" + cik.trimStart('0').padStart(10, '0') + ".json"

    // Mapping symbol to CIK for securities without a Form 4 filing in the state.
    const val KUERZEL = "https://www.sec.gov/files/company_tickers.json"

    // [0.90] Symbols whose company has a new holding company at the SEC: the symbol there leads to the holding with a short history, the figures before are under the
    // predecessor. Exxon: in the symbol list XOM has belonged to ExxonMobil Holdings Corp since 2026 (CIK 2115436, only the recent reports), Exxon Mobil Corp (CIK 34088)
    // has the reports since 2007. Without the predecessor there was no SEC series for Exxon, and the bands took the four years from Yahoo ("seit 2023").
    // Further cases (holding formations under section 251(g)) are entered here when the symbol list carries their holding.
    val VORGAENGER: Map<String, List<String>> = mapOf("XOM" to listOf("34088"))

    fun cikFromTickers(text: String, symbol: String): String? =
        Regex("\"cik_str\":\\s*(\\d+),\\s*\"ticker\":\\s*\"${Regex.escape(symbol.uppercase().replace('-', '.'))}\"").find(text)?.groupValues?.get(1)
            ?: Regex("\"cik_str\":\\s*(\\d+),\\s*\"ticker\":\\s*\"${Regex.escape(symbol.uppercase())}\"").find(text)?.groupValues?.get(1)

    data class Eintrag(val accession: String, val form: String, val eingang: String, val datei: String)

    // Form 144 and Schedule 13D/13G in XML format from the list data.sec.gov/submissions; the main file is listed there
    // with a rendering folder („xslF144X01/primary_doc.xml“), the XML itself without.
    fun listEntries(text: String): List<Eintrag> = runCatching {
        val r = json.parseToJsonElement(text).jsonObject["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return emptyList()
        fun columnOf(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = columnOf("form"); val nummern = columnOf("accessionNumber"); val tage = columnOf("filingDate"); val dateien = columnOf("primaryDocument")
        formen.indices.mapNotNull { i ->
            val f = formen[i]
            if (f != "144" && f != "144/A" && f != "3" && !f.startsWith("SCHEDULE 13D") && !f.startsWith("SCHEDULE 13G")) return@mapNotNull null
            val d = dateien.getOrNull(i).orEmpty().substringAfterLast('/')
            if (!d.endsWith(".xml", true)) return@mapNotNull null
            Eintrag(nummern.getOrNull(i) ?: return@mapNotNull null, f, tage.getOrNull(i).orEmpty(), d)
        }
    }.getOrDefault(emptyList())

    // Checks whether an SEC form designation is a Form N-PX (fund voting behavior / proxy voting).
    fun isNpxForm(form: String): Boolean {
        val f = form.trim().uppercase()
        return f == "N-PX" || f.startsWith("N-PX/") || f.startsWith("N-PX-")
    }

    // Direct SEC EDGAR archive link to an N-PX filing.
    fun npxLink(cik: String, accession: String, datei: String = ""): String {
        val cikKurz = cik.trim().trimStart('0').ifEmpty { return "" }
        val accClean = accession.trim()
        val accOhne = accClean.replace("-", "")
        if (accOhne.isEmpty()) return ""
        val sauber = datei.trim().substringAfterLast('/')
        return if (sauber.isNotEmpty()) {
            "https://www.sec.gov/Archives/edgar/data/$cikKurz/$accOhne/$sauber"
        } else {
            "https://www.sec.gov/Archives/edgar/data/$cikKurz/$accOhne/$accClean-index.htm"
        }
    }

    // Evaluates Form N-PX (proxy voting filings of funds, ETFs and companies) from data.sec.gov/submissions JSON.
    fun npxFromSubmissions(text: String, cik: String = ""): NpxUebersicht? = runCatching {
        val root = json.parseToJsonElement(text).jsonObject
        val effCik = cik.trim().ifEmpty { root["cik"]?.jsonPrimitive?.contentOrNull.orEmpty().trim() }
        val r = root["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return null
        fun columnOf(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = columnOf("form")
        val nummern = columnOf("accessionNumber")
        val tage = columnOf("filingDate")
        val berichte = columnOf("reportDate")
        val dateien = columnOf("primaryDocument")

        val treffer = formen.indices.mapNotNull { i ->
            val f = formen[i].trim()
            if (!isNpxForm(f)) return@mapNotNull null
            val acc = nummern.getOrNull(i)?.trim().orEmpty()
            if (acc.isEmpty()) return@mapNotNull null
            val datum = tage.getOrNull(i)?.trim().orEmpty()
            val bericht = berichte.getOrNull(i)?.trim().orEmpty()
            val datei = dateien.getOrNull(i)?.trim().orEmpty().substringAfterLast('/')
            NpxEintrag(
                accession = acc,
                form = f,
                eingang = datum,
                berichtsDatum = bericht,
                datei = datei,
                link = npxLink(effCik, acc, datei),
            )
        }.sortedWith(compareByDescending<NpxEintrag> { it.eingang }.thenByDescending { it.accession })

        if (treffer.isEmpty()) return null
        val neueste = treffer.first()
        NpxUebersicht(
            cik = effCik.trimStart('0'),
            anzahl = treffer.size,
            letztesDatum = neueste.eingang,
            letzterLink = neueste.link,
            eintraege = treffer.take(10),
        )
    }.getOrNull()

    // ------------------------------------------------------------ Reading XML

    // Content of the first element with this name, also with namespace prefix („ns1:issuerName“).
    private fun fieldOf(xml: String, name: String): String =
        Regex("<(?:[A-Za-z0-9]+:)?$name(?:\\s[^>]*)?>\\s*([^<]*?)\\s*</(?:[A-Za-z0-9]+:)?$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)
            ?.let { InsiderQuellen.entitiesOf(it).replace(Regex("\\s+"), " ").trim() }.orEmpty()

    private fun blockCount(xml: String, name: String): List<String> =
        Regex("<(?:[A-Za-z0-9]+:)?$name(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9]+:)?$name>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(xml).map { it.groupValues[1] }.toList()

    // Date MM/DD/YYYY or YYYY-MM-DD as YYYY-MM-DD.
    fun dayOf(s: String): String {
        Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(s)?.let { return it.value }
        return Regex("(\\d{1,2})/(\\d{1,2})/(\\d{4})").find(s)?.destructured?.let { (m, d, j) -> "$j-${m.padStart(2, '0')}-${d.padStart(2, '0')}" }.orEmpty()
    }

    private fun numberFrom(s: String) = s.replace(",", "").replace("$", "").trim().toDoubleOrNull() ?: 0.0

    // Form 144: person for whose account the sale is made, relationship, per securities class units, market value and
    // approximate day of sale.
    fun parseForm144(xml: String, accession: String, eingang: String = ""): List<Verkauf> {
        val person = fieldOf(xml, "nameOfPersonForWhoseAccountTheSecuritiesAreToBeSold")
        if (person.isBlank()) return emptyList()
        val rolle = blockCount(xml, "relationshipToIssuer").map { InsiderQuellen.entitiesOf(it).trim() }.filter { it.isNotBlank() }.distinct().joinToString(", ")
            .ifBlank { fieldOf(xml, "relationshipsToIssuer") }
        val gemeldet = dayOf(fieldOf(xml, "noticeDate")).ifBlank { eingang }
        return blockCount(xml, "securitiesInformation").mapNotNull { b ->
            val n = numberFrom(fieldOf(b, "noOfUnitsSold"))
            if (n <= 0) return@mapNotNull null
            Verkauf(accession, person, rolle, n, numberFrom(fieldOf(b, "aggregateMarketValue")), dayOf(fieldOf(b, "approxSaleDate")), gemeldet, fieldOf(b, "securitiesClassTitle"))
        }
    }

    // Schedule 13D/13G: per reporting person name, share in percent and units. The blocks are named differently depending on the
    // form, so it reads from each name up to the next.
    fun readSchedule13(xml: String, form: String, accession: String, eingang: String = ""): List<Halter> {
        val aktiv = form.contains("13D", true) || Regex("<(?:[A-Za-z0-9]+:)?submissionType>\\s*SCHEDULE 13D").containsMatchIn(xml)
        val aenderung = form.endsWith("/A") || Regex("<(?:[A-Za-z0-9]+:)?submissionType>[^<]*/A").containsMatchIn(xml) || fieldOf(xml, "amendmentNo").isNotBlank()
        val tag = dayOf(fieldOf(xml, "dateOfEvent").ifBlank { fieldOf(xml, "eventDateRequiresFilingThisStatement") })
        // "-": filing without a readable statement of the issuer (distinguishes it from states read before 0.88)
        val emittentCik = fieldOf(xml, "issuerCik").ifBlank { fieldOf(xml, "issuerCIK") }.trimStart('0').ifBlank { "-" }
        val emittent = fieldOf(xml, "issuerName")
        val namen = Regex("<(?:[A-Za-z0-9]+:)?reportingPersonName>\\s*([^<]+?)\\s*</").findAllSparingly(xml).toList()
        val ab = if (aktiv) intentions(extractItem4(xml)) else ("" to "")
        return namen.mapIndexedNotNull { i, m ->
            val ende = namen.getOrNull(i + 1)?.range?.first ?: xml.length
            val teil = xml.substring(m.range.first, ende)
            val anteil = listOf("classPercent", "percentOfClass", "percentOwned").firstNotNullOfOrNull { fieldOf(teil, it).replace("%", "").trim().toDoubleOrNull() } ?: return@mapIndexedNotNull null
            val n = listOf("aggregateAmountOwned", "reportingPersonBeneficiallyOwnedAggregateNumberOfShares", "aggregateAmount").firstNotNullOfOrNull { fieldOf(teil, it).takeIf { s -> s.isNotBlank() } }?.let { numberFrom(it) } ?: 0.0
            Halter(accession, InsiderQuellen.entitiesOf(m.groupValues[1]).trim(), anteil, n, aktiv, aenderung, tag, eingang, emittent, emittentCik, ab.first, ab.second)
        }
    }

    // ------------------------------------------------------------ [0.88 Welle 1] Item 4 of Schedule 13D (intention of the holder)

    // Text of Item 4 from the XML of the filing ("item4", containing "transactionPurpose"); the element name was chosen according to the SEC's description
    // and not verified against a real file, therefore only the name of the element is searched for and its whole text taken.
    // Empty if the element does not exist.
    fun extractItem4(xml: String): String {
        val block = Regex("<(?:[A-Za-z0-9]+:)?item4(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9]+:)?item4>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)
            ?: Regex("<(?:[A-Za-z0-9]+:)?transactionPurpose(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9]+:)?transactionPurpose>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)
            ?: return ""
        return InsiderQuellen.entitiesOf(block.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()
    }

    // Reservations that show a statement only as a possibility (almost every 13D contains them as a boilerplate sentence)
    private val VORBEHALT = Regex("(?i)\\b(?:may|might|could|would|should|reserves?|reserved|from time to time|in the future|depending on|depends on|whether|potentially|possibly|possible)\\b")
    private val UEBERNAHME_MUSTER = Regex(
        "(?i)\\b(?:going|take)[- ]private\\b|\\bmerger agreement\\b|\\btender offer\\b|" +
            "\\b(?:proposal|offer|letter)\\b[^.]{0,120}\\b(?:acquire|acquisition|purchase|buy|merge|merger)\\b[^.]{0,80}\\b(?:all|remaining|outstanding|entire)\\b|" +
            "\\b(?:submitted|made|delivered|sent|proposed|received)\\b[^.]{0,100}\\b(?:proposal|offer)\\b[^.]{0,100}\\b(?:acquire|acquisition|merger|merge|purchase)\\b",
    )
    private val AKTIVISTISCH_MUSTER = Regex(
        "(?i)\\b(?:engaged|held|met|spoke|sent|delivered|submitted|nominat\\w+|requested|urged|demand\\w*|called (?:for|on|upon)|calls (?:for|on|upon)|" +
            "intends? to (?:nominate|propose|seek|engage|communicate|call|solicit)|plans? to (?:nominate|propose|seek|engage|communicate|call|solicit)|" +
            "will (?:nominate|propose|seek|engage|solicit))\\b[^.]{0,140}\\b(?:board|directors?|management|special meeting|proxy|proxies|strategic alternatives|nominees?|slate|" +
            "sale of the company|spin-?off|buybacks?|repurchases?|capital allocation|shareholders|stockholders)\\b|" +
            "\\b(?:cooperation|settlement|support|standstill) agreement\\b|\\bdissident\\b|\\bproxy (?:contest|fight|solicitation)\\b",
    )
    private val PASSIV_MUSTER = Regex("(?i)\\b(?:solely )?for investment purposes?\\b|\\bas an investment\\b|\\bno (?:present )?plans? or proposals?\\b")

    // Classification of the intention from the text of Item 4 and a short sentence from it: AKTIVISTISCH, UEBERNAHME or PASSIV only from firm
    // statements (sentences without reservation such as "may" or "reserves the right"); takeover before activist before passive. Without a hit ("-", "").
    // The sentence is a whole sentence of up to 240 characters, without shortening.
    fun intentions(item4: String): Pair<String, String> {
        if (item4.isBlank()) return "-" to ""
        val saetze = AchtK.sentencesOf(item4, beiSemikolon = true).filter { it.length >= 20 }
        val fest = saetze.filter { !VORBEHALT.containsMatchIn(it) }
        fun sentenceOrRate(muster: Regex): String? = fest.filter { muster.containsMatchIn(it) }.let { l -> l.firstOrNull { it.length <= 240 } }
        val kein = fest.none { UEBERNAHME_MUSTER.containsMatchIn(it) || AKTIVISTISCH_MUSTER.containsMatchIn(it) }
        return when {
            fest.any { UEBERNAHME_MUSTER.containsMatchIn(it) } -> "UEBERNAHME" to sentenceOrRate(UEBERNAHME_MUSTER).orEmpty()
            fest.any { AKTIVISTISCH_MUSTER.containsMatchIn(it) } -> "AKTIVISTISCH" to sentenceOrRate(AKTIVISTISCH_MUSTER).orEmpty()
            kein && saetze.any { PASSIV_MUSTER.containsMatchIn(it) } -> "PASSIV" to (saetze.firstOrNull { PASSIV_MUSTER.containsMatchIn(it) && it.length <= 240 }.orEmpty())
            else -> "-" to ""
        }
    }

    // ------------------------------------------------------------ Evaluation

    // Announced sales of the last tage days, newest first.
    fun announcedSales(s: Stand, abTag: String): List<Verkauf> =
        s.verkaeufe.filter { it.gemeldet >= abTag || it.tag >= abTag }.distinctBy { "${it.a}|${it.klasse}|${it.n}" }
            .sortedWith(compareByDescending<Verkauf> { it.gemeldet }.thenByDescending { it.tag })

    // Per holder the latest filing; holders under 5 % (after a sale) stay in with their last state,
    // largest first. A latest filing with 0 % (13G/A after dropping below the threshold) shows no holder anymore:
    // the filer is then not in the list, not even with their older filing.
    fun majorShareholders(s: Stand): List<Halter> =
        s.halter.groupBy { it.name.lowercase().replace(Regex("[^a-z0-9]"), "") }
            .mapNotNull { (_, l) -> l.maxWithOrNull(compareBy<Halter> { it.gemeldet }.thenBy { it.tag }.thenBy { it.a }) }
            .filter { it.anteil > 0.0 }
            .sortedByDescending { it.anteil }
}
