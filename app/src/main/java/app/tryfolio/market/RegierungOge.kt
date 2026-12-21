package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparingly

// Securities transactions of further members of the US government (since 5.91): secretaries, Fed governors and
// top officials report purchases and sales on form OGE 278-T. The OGE links the filings of the offices confirmed
// by the Senate, the White House those of its staff. Both bodies issue text PDFs from Integrity.gov.
// The reports fall under 5 U.S.C. 13107 (no commercial use): the app fetches list and PDFs only on the
// device and for the user's own use, none of it is in the program. The President has a page of his own
// (Politik, shipped state) and is missing here.
object RegierungOge {
    // Term of the government: start, end, President and Vice President (ID in regierung.json and names in the lists
    // of the OGE and the White House). The values come from copytrading/amt.json and change with the change of office;
    // the built-in ones apply if the file is missing.
    @Serializable
    data class Amt(
        val seit: String = "2025-01-20",
        val bis: String = "2029-01-20",
        val praesidentId: String = "trump",
        val nachname: String = "Trump",
        val vorname: String = "Donald",
        val vizeId: String = "vance",
        val vize: String = "Vance",
    ) {
        // Year in which the term began
        val seitJahr: Int get() = seit.take(4).toIntOrNull() ?: 2025

        // Is the term over (today as YYYY-MM-DD)?
        fun isOver(heute: String): Boolean = bis.isNotEmpty() && heute >= bis
    }

    const val AMT_DATEI = "copytrading/amt.json"

    fun parseOfficeTerm(text: String): Amt? = runCatching {
        val a = json.decodeFromString(Amt.serializer(), text)
        val tag = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
        // Names of letters only, they end up in patterns for file names
        val name = Regex("^[A-Za-z][A-Za-z.-]*$")
        a.takeIf {
            tag.matches(it.seit) && (it.bis.isEmpty() || tag.matches(it.bis)) && name.matches(it.nachname) && name.matches(it.vize) &&
                it.vorname.isNotBlank() && it.praesidentId.isNotBlank() && it.vizeId.isNotBlank()
        }
    }.getOrNull()

    @Volatile private var amtGesetzt: Amt? = null
    private val amtGeladen: Amt by lazy {
        runCatching { parseOfficeTerm(Daten.text(AMT_DATEI)) }.getOrNull() ?: Amt()
    }

    // Current term; tests set it with applyOfficeTerm.
    val amt: Amt get() = amtGesetzt ?: amtGeladen

    internal fun applyOfficeTerm(a: Amt?) { amtGesetzt = a }

    // OGE search for linked 278-T („Transaction</a>“ matches only entries with PDF); at most 100 per page.
    fun ogeListUrl(start: Int) =
        "https://extapps2.oge.gov/201/Presiden.nsf/API.xsp/v3/rest?draw=1&start=$start&length=100&search%5Bvalue%5D=Transaction%3C%2Fa%3E"

    const val WEISSES_HAUS = Politik.WEISSES_HAUS

    // An entry of a list: name like „Kupor, Scott A“, agency, office, day of addition, PDF and source (OGE or WH).
    data class Eintrag(val name: String, val behoerde: String, val amt: String, val tag: String, val pdf: String, val quelle: String)

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    // Page of the OGE list: total number of hits and the linked 278-T since the start of the term, without the President.
    fun parseOgeList(text: String): Pair<Int, List<Eintrag>> = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val gesamt = o["recordsFiltered"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
        val liste = o["data"]?.jsonArray.orEmpty().mapNotNull { e ->
            val m = e.jsonObject
            fun s(k: String) = m[k]?.jsonPrimitive?.contentOrNull.orEmpty()
            val typ = s("type")
            val pdf = Regex("href='([^']+\\.pdf)'", RegexOption.IGNORE_CASE).find(typ)?.groupValues?.get(1) ?: return@mapNotNull null
            if (!typ.replace(Regex("<[^>]+>"), "").contains("Transaction", true)) return@mapNotNull null
            val name = s("name").trim()
            val tag = s("docDate").take(10)
            if (tag < amt.seit || presidentCycleCard(name)) return@mapNotNull null
            Eintrag(name, s("agency").trim(), s("title").trim(), tag, pdf, "OGE")
        }
        gesamt to liste
    }.getOrDefault(0 to emptyList())

    private fun presidentCycleCard(name: String) = name.startsWith(amt.nachname + ", " + amt.vorname, true)

    // Transaction reports of staff on whitehouse.gov („Borg-Jared-Periodic-Transaction-Report-05.08.25.pdf“),
    // without the President's scanned filings. Name and day from the file name; the PDF states them more precisely.
    fun parseWhiteHouseFilings(html: String): List<Eintrag> =
        Regex("href=\"([^\"]+\\.pdf)\"", RegexOption.IGNORE_CASE).findAllSparingly(html).map { InsiderQuellen.entitiesOf(it.groupValues[1]) }
            .filter { it.contains("Periodic-Transaction-Report", true) && !it.contains("President", true) && !it.contains(amt.nachname, true) }
            .distinct().mapNotNull { url ->
                val datei = java.net.URLDecoder.decode(url.substringAfterLast('/').replace("+", "%2B"), "UTF-8")
                val vorne = datei.substringBefore("-Periodic-Transaction-Report", "").ifBlank { return@mapNotNull null }
                val teile = vorne.split('-').filter { it.isNotBlank() }
                if (teile.size < 2) return@mapNotNull null
                val tag = Regex("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{2,4})").findAll(datei).lastOrNull()?.destructured?.let { (m, t, j) ->
                    val jahr = if (j.length == 2) "20$j" else j
                    "$jahr-${m.padStart(2, '0')}-${t.padStart(2, '0')}"
                }.orEmpty()
                Eintrag(teile.first() + ", " + teile.drop(1).joinToString(" "), "White House", "", tag, url, "WH")
            }.toList()

    // ------------------------------------------------------------ State on the device

    @Serializable
    data class Meldung(
        val pdf: String,
        // Day of addition to the list and source (OGE, WH).
        val tag: String,
        val q: String = "OGE",
        // Read (also without transactions, e.g. for funds without symbols) and day of signature.
        val gelesen: Boolean = false,
        val unterschrieben: String = "",
        val geschaefte: List<Politik.G> = emptyList(),
    )

    @Serializable
    data class Person(
        val id: String,
        val name: String,
        val amt: String = "",
        val behoerde: String = "",
        val meldungen: List<Meldung> = emptyList(),
        // Linked wealth disclosures (OGE 278e, since 5.92), newest first.
        val vermoegen: List<VMeldung> = emptyList(),
    ) {
        val letzte: String get() = meldungen.maxOfOrNull { it.tag }.orEmpty()
        val offen: Int get() = meldungen.count { !it.gelesen }
    }

    // vAbgerufen: last fetch of the lists of wealth disclosures (since 5.92).
    @Serializable
    data class Datei(val abgerufen: Long = 0L, val personen: List<Person> = emptyList(), val vAbgerufen: Long = 0L)

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // ID of a person from last and first name („kupor-scott“), the same for OGE and White House.
    fun identifierOf(name: String): String {
        val nach = name.substringBefore(',').trim()
        val vor = name.substringAfter(',', "").trim().split(' ').firstOrNull().orEmpty()
        return listOf(nach, vor).filter { it.isNotBlank() }.joinToString("-") { it.lowercase().replace(Regex("[^a-z0-9]"), "") }
    }

    // „Kupor, Scott A“ as „Scott Kupor“; single letters (middle names) are dropped.
    fun displayOf(name: String): String {
        if (!name.contains(',')) return name.trim()
        val vor = name.substringAfter(',').trim().split(' ').filter { it.length > 1 || !it[0].isLetter() }.joinToString(" ").trimEnd('.')
        return (vor + " " + name.substringBefore(',').trim()).trim()
    }

    // Incorporate new list entries: each PDF once, read filings stay; office and agency according to the
    // newest OGE entry.
    fun mergeForeignPayload(alt: Datei, eintraege: List<Eintrag>, jetzt: Long): Datei {
        val personen = LinkedHashMap<String, Person>()
        alt.personen.forEach { personen[it.id] = it }
        for (e in eintraege.sortedBy { it.tag }) {
            val id = identifierOf(e.name)
            if (id.isBlank()) continue
            val p = personen[id] ?: Person(id, displayOf(e.name))
            val bekannt = p.meldungen.any { it.pdf == e.pdf }
            val neu = p.copy(
                amt = if (e.quelle == "OGE" || p.amt.isBlank()) e.amt.ifBlank { p.amt } else p.amt,
                behoerde = if (e.quelle == "OGE" || p.behoerde.isBlank()) e.behoerde.ifBlank { p.behoerde } else p.behoerde,
                meldungen = if (bekannt) p.meldungen else p.meldungen + Meldung(e.pdf, e.tag, e.quelle),
            )
            personen[id] = neu
        }
        return alt.copy(abgerufen = jetzt, personen = personen.values.map { p -> p.copy(meldungen = p.meldungen.sortedByDescending { it.tag }) }.sortedByDescending { it.letzte })
    }

    // Enter a read filing; from the PDF also office (White House) and signature.
    fun enterInto(d: Datei, id: String, pdf: String, b: Bericht?): Datei = d.copy(
        personen = d.personen.map { p ->
            if (p.id != id) p else p.copy(
                amt = p.amt.ifBlank { b?.amt.orEmpty() },
                meldungen = p.meldungen.map { m ->
                    if (m.pdf != pdf) m else m.copy(gelesen = true, unterschrieben = b?.unterschrieben.orEmpty(), geschaefte = b?.geschaefte.orEmpty())
                },
            )
        },
    )

    // ------------------------------------------------------------ Reading 278-T

    data class Bericht(val name: String, val amt: String, val unterschrieben: String, val geschaefte: List<Politik.G>)

    private val DATUM = Regex("(\\d{2})/(\\d{2})/(\\d{4})")
    // Type alone in the cell or before the day; „Exchange Income Corp.“ is a description
    private val ART = Regex("^(Purchase|Sale|Exchange)(\\s*\\(([^)]*)\\))?(?=\\s*$|\\s+\\d{2}/\\d{2}/\\d{4})", RegexOption.IGNORE_CASE)
    private val BETRAG = Regex("^(\\$|Over\\b|None\\b|Spouse\\b)", RegexOption.IGNORE_CASE)
    private val ENDE = Regex("^(PART|Endnotes|Summary of Contents|Privacy Act Statement)$|.+ - Page \\d+$")
    private val KEIN_KUERZEL = setOf("IRA", "LLC", "LP", "USD", "ETF", "REIT", "ADR", "SP", "JT", "DC", "INC", "CORP", "LTD", "NA", "II", "III", "IV", "ROTH")

    private fun iso(t: String) = DATUM.find(t)?.destructured?.let { (m, d, j) -> "$j-$m-$d" }.orEmpty()

    // Amount range of the OGE („$1,001 - $15,000“, „Over $50,000,000“); null if no range is recognizable.
    fun spreadOf(text: String): Pair<Long, Long?>? {
        val t = text.replace(Regex("\\s+"), " ")
        Regex("(?i)over\\s*\\$\\s?([\\d,]+)").find(t)?.let { m -> return (m.groupValues[1].replace(",", "").toLong() + 1) to null }
        val z = Regex("\\$\\s?([\\d,]+)").findAllSparingly(t).mapNotNull { it.groupValues[1].replace(",", "").toLongOrNull() }.toList()
        return when {
            z.size >= 2 -> z[0] to z[1]
            z.size == 1 && Regex("-\\s*$").containsMatchIn(t.trim()) -> z[0] to null
            z.size == 1 -> z[0] to z[0]
            else -> null
        }
    }

    // Ticker symbol from the description: in parentheses at the end („Okta, Inc. (OKTA)“) or in front („SPY (S&P 500 ETF)“).
    fun tickerOf(beschreibung: String): String? {
        val b = beschreibung.trim()
        Regex("\\(([A-Z][A-Z0-9]{0,5}(?:[.\\-][A-Z])?)\\)\\s*$").find(b)?.groupValues?.get(1)?.takeIf { it !in KEIN_KUERZEL }?.let { return it }
        Regex("^([A-Z]{1,5})\\s+\\(").find(b)?.groupValues?.get(1)?.takeIf { it !in KEIN_KUERZEL }?.let { return it }
        return null
    }

    // Type of asset as abbreviation as for the House of Representatives: funds and ETFs EF, bonds GS or CS, with symbol ST.
    private fun companyType(beschreibung: String, kuerzel: String?): String {
        val b = beschreibung.lowercase()
        return when {
            Regex("\\betf\\b|\\bfund\\b|index|spdr|ishares|vanguard").containsMatchIn(b) -> "EF"
            Regex("treasury|t-bill|\\bbond\\b|\\bnotes?\\b due").containsMatchIn(b) -> if (b.contains("treasury") || b.contains("t-bill")) "GS" else "CS"
            Regex("\\boption\\b|\\bcall\\b|\\bput\\b").containsMatchIn(b) && kuerzel != null -> "OP"
            kuerzel != null -> "ST"
            else -> "OT"
        }
    }

    // Table „Transactions“ of a 278-T from Integrity.gov: per row number, description, type, day, note on late
    // notification and range. Depending on the PDF the cells come individually or partly together („04/10/2025 No“); a
    // row begins with its sequence number, header and footer lines separate the pages.
    fun parseTradeReport(zeilen: List<String>): Bericht? {
        val z = zeilen.map { it.replace(Char(0xA0), ' ').replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
        if (z.none { it.contains("278-T") || it.contains("Periodic Transaction Report", true) }) return null
        val info = z.indexOfFirst { it.startsWith("Filer's Information", true) || it.startsWith("Filer’s Information", true) }
        val name = z.getOrNull(info + 1).takeIf { info >= 0 }.orEmpty()
        val amt = z.getOrNull(info + 2).takeIf { info >= 0 && it?.startsWith("Electronic Signature") == false }.orEmpty()
            .substringBefore(", " + amt.nachname + "-" + amt.vize).substringBefore(" - White House").trim()
        val unterschrieben = z.firstOrNull { it.contains("electronically signed on", true) }?.let { iso(it) }.orEmpty()
        // Table areas: after the header line „AMOUNT“ up to the end of the page or the endnotes
        val bereich = ArrayList<String>()
        var drin = false
        for (s in z) {
            if (s == "AMOUNT" || s.endsWith(" AMOUNT")) { drin = true; continue }
            if (!drin) continue
            if (ENDE.matches(s) || s.length > 120) { drin = false; continue }
            bereich += s
        }
        // Split into rows: a row begins with the next sequence number
        val reihen = ArrayList<MutableList<String>>()
        var naechste = 1
        for (s in bereich) {
            val m = Regex("^(\\d{1,3})(?:\\s+(.+))?$").find(s)
            if (m != null && m.groupValues[1].toInt() == naechste) {
                reihen += mutableListOf(m.groupValues[2])
                naechste++
            } else reihen.lastOrNull()?.add(s)
        }
        val geschaefte = reihen.mapNotNull { r ->
            var art: String? = null
            var tag = ""
            val beschreibung = ArrayList<String>()
            val betrag = ArrayList<String>()
            for (s in r.filter { it.isNotBlank() }) {
                val a = ART.find(s)
                when {
                    a != null -> {
                        if (art == null) art = when {
                            a.groupValues[1].equals("Purchase", true) -> "K"
                            a.groupValues[1].equals("Exchange", true) -> "X"
                            a.groupValues[3].contains("partial", true) -> "T"
                            else -> "V"
                        }
                        if (tag.isEmpty()) tag = iso(s)
                        val rest = s.substring(a.range.last + 1).replace(DATUM, "").replace(Regex("\\b(Yes|No)\\b"), "").trim()
                        if (BETRAG.containsMatchIn(rest)) betrag += rest
                    }
                    DATUM.containsMatchIn(s) && s.startsWith(DATUM.find(s)!!.value) -> {
                        if (tag.isEmpty()) tag = iso(s)
                        val rest = s.replace(DATUM, "").replace(Regex("\\b(Yes|No)\\b"), "").trim()
                        if (BETRAG.containsMatchIn(rest)) betrag += rest
                    }
                    BETRAG.containsMatchIn(s) -> betrag += s
                    s == "Yes" || s == "No" || s.equals("See Endnote", true) -> {}
                    else -> beschreibung += s.replace(Regex("(?i)\\s*See Endnote\\s*"), " ").trim()
                }
            }
            val b = beschreibung.filter { it.isNotBlank() }.joinToString(" ").trim()
            val (von, bis) = spreadOf(betrag.joinToString(" ")) ?: return@mapNotNull null
            if (art == null || tag.isEmpty() || b.isEmpty()) return@mapNotNull null
            val k = tickerOf(b)
            Politik.G(d = tag, k = k, n = b, t = companyType(b, k), a = art!!, von = von, bis = bis)
        }
        return Bericht(name, amt, unterschrieben, geschaefte)
    }

    // ------------------------------------------------------------ Wealth (since 5.92)

    // Wealth disclosure (OGE 278e) of a person: annual filing (J), entry (A, „Nominee“ and „New Entrant“) or
    // departure (E, „Termination“). Read with the sums of the value ranges as for the President (vermoegen.py):
    // assets from parts 2, 5 and 6, liabilities from part 8.
    @Serializable
    data class VMeldung(
        val pdf: String,
        // Day of addition to the list (at whitehouse.gov the month of upload) and source (OGE, WH).
        val tag: String,
        val q: String = "OGE",
        val art: String = "J",
        val gelesen: Boolean = false,
        val unterschrieben: String = "",
        val jahr: Int = 0,
        val av: Long = 0,
        val ab: Long = 0,
        val ao: Boolean = false,
        val sv: Long = 0,
        val sb: Long = 0,
        val so: Boolean = false,
        // Number of assets and of liabilities with range.
        val z: Int = 0,
        val n: Int = 0,
    ) {
        val hatWerte: Boolean get() = gelesen && z > 0
        val stand: String get() = unterschrieben.ifBlank { tag }
    }

    // A list entry of a wealth disclosure.
    data class VEintrag(val name: String, val tag: String, val pdf: String, val art: String, val quelle: String)

    // OGE search terms for linked wealth disclosures: annual filings since the start of the term, entry and departure.
    fun findOgeAssetReports(jahr: Int): List<String> = (amt.seitJahr..maxOf(jahr, amt.seitJahr) + 1).map { "Annual ($it)</a>" } + listOf("Nominee 278</a>", "Termination</a>")

    fun ogeSearchUrl(begriff: String, start: Int) =
        "https://extapps2.oge.gov/201/Presiden.nsf/API.xsp/v3/rest?draw=1&start=$start&length=100&search%5Bvalue%5D=" +
            java.net.URLEncoder.encode(begriff, "UTF-8").replace("+", "%20")

    private fun kindFrom(text: String): String? = when {
        text.contains("Termination", true) -> "E"
        text.contains("Annual", true) -> "J"
        text.contains("Nominee", true) || text.contains("New Entrant", true) -> "A"
        else -> null
    }

    // Page of a search for wealth disclosures: total number and the linked filings since the start of the term, without the President.
    fun parseOgeAssetList(text: String): Pair<Int, List<VEintrag>> = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val gesamt = o["recordsFiltered"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
        val liste = o["data"]?.jsonArray.orEmpty().mapNotNull { e ->
            val m = e.jsonObject
            fun s(k: String) = m[k]?.jsonPrimitive?.contentOrNull.orEmpty()
            val typ = s("type")
            val pdf = Regex("href='([^']+\\.pdf)'", RegexOption.IGNORE_CASE).find(typ)?.groupValues?.get(1) ?: return@mapNotNull null
            // Only the linked label counts („Annual (2026)</a> (Amended …)“)
            val art = kindFrom(Regex(">([^<]*)</a>").find(typ)?.groupValues?.get(1).orEmpty()) ?: return@mapNotNull null
            val name = s("name").trim()
            val tag = s("docDate").take(10)
            if (tag < amt.seit || presidentCycleCard(name)) return@mapNotNull null
            VEintrag(name, tag, pdf, art, "OGE")
        }
        gesamt to liste
    }.getOrDefault(0 to emptyList())

    private val WH_PFAD = Regex("/uploads/(\\d{4})/(\\d{2})/")
    private fun whExcludedNamePattern() = Regex("(?i)President|" + amt.nachname + "|" + amt.vize + "|Memo|Waiver|Agreement|Certif|Letter|Report-to-Congress|Periodic")

    // Wealth disclosures of staff on whitehouse.gov: „Borg-Jared-2026-Annual.pdf“ (annual filing),
    // „Boyle-Daniel-Termination.pdf“ (departure) and „Adams-Patrick.pdf“ (entry). The day is the month of upload;
    // the type is stated more precisely in the PDF.
    fun parseWhiteHouseAssets(html: String): List<VEintrag> =
        Regex("href=\"([^\"]+\\.pdf)\"", RegexOption.IGNORE_CASE).findAllSparingly(html).map { InsiderQuellen.entitiesOf(it.groupValues[1]) }
            .distinct().mapNotNull { url ->
                val datei = runCatching { java.net.URLDecoder.decode(url.substringAfterLast('/').replace("+", "%2B"), "UTF-8") }.getOrNull()
                    ?.removeSuffix(".pdf")?.removeSuffix(".PDF") ?: return@mapNotNull null
                if (whExcludedNamePattern().containsMatchIn(datei)) return@mapNotNull null
                val art = when {
                    datei.contains("Termination", true) -> "E"
                    datei.contains("Annual", true) -> "J"
                    else -> "A"
                }
                val vorne = datei.replace(Regex("(?i)-Termination(-Report)?.*$"), "").replace(Regex("(?i)-\\d{4}-Annual.*$"), "")
                    .replace(Regex("-\\d{1,2}$"), "")
                if (!Regex("^[A-Za-z'’.]+(-[A-Za-z'’.]+){1,3}$").matches(vorne)) return@mapNotNull null
                val teile = vorne.split('-')
                val tag = WH_PFAD.find(url)?.destructured?.let { (j, m) -> "$j-$m-01" } ?: return@mapNotNull null
                if (tag < amt.seit.take(7) + "-01") return@mapNotNull null
                VEintrag(teile.first() + ", " + teile.drop(1).joinToString(" "), tag, url, art, "WH")
            }.toList()

    // Assign wealth disclosures to the persons of the list (same ID); read ones stay, newest first.
    // Persons without 278-T do not get an entry of their own.
    fun mergeAssetEntries(d: Datei, eintraege: List<VEintrag>): Datei {
        val nachPerson = eintraege.groupBy { identifierOf(it.name) }
        return d.copy(
            personen = d.personen.map { p ->
                val neu = nachPerson[p.id].orEmpty().filter { e -> p.vermoegen.none { it.pdf == e.pdf } }
                if (neu.isEmpty()) p
                else p.copy(vermoegen = (p.vermoegen + neu.distinctBy { it.pdf }.map { VMeldung(it.pdf, it.tag, it.quelle, it.art) }).sortedByDescending { it.tag })
            },
        )
    }

    // Next wealth disclosure of a person to read: the newest unread one before the first with values. A
    // scanned or empty PDF is thus skipped to the next older one.
    fun pendingAssetFiling(p: Person): VMeldung? = p.vermoegen.sortedByDescending { it.tag }.takeWhile { !it.hatWerte }.firstOrNull { !it.gelesen }

    // Newest read wealth disclosure with values; null without a public filing.
    fun currentAssetFiling(p: Person): VMeldung? = p.vermoegen.sortedByDescending { it.tag }.firstOrNull { it.hatWerte }

    // Enter a read wealth disclosure; without a report (no 278e, no text) it stays read without values.
    fun recordAssetReport(d: Datei, id: String, pdf: String, b: VBericht?): Datei = d.copy(
        personen = d.personen.map { p ->
            if (p.id != id) p else p.copy(
                vermoegen = p.vermoegen.map { m ->
                    if (m.pdf != pdf) m else if (b == null) m.copy(gelesen = true) else m.copy(
                        gelesen = true, art = b.art.ifBlank { m.art }, unterschrieben = b.unterschrieben, jahr = b.jahr,
                        av = b.av, ab = b.ab, ao = b.ao, sv = b.sv, sb = b.sb, so = b.so, z = b.z, n = b.n,
                    )
                },
            )
        },
    )

    // Range of a read filing in the format of the annual filings (Vermoegen.E), for the shared display.
    fun toAssetRange(p: Person, m: VMeldung): Vermoegen.E =
        Vermoegen.E(m.pdf, p.name, "", "", m.jahr, m.av, m.ab, m.ao, m.sv, m.sb, m.so, m.z)

    data class VBericht(
        val art: String, val jahr: Int, val unterschrieben: String,
        val av: Long, val ab: Long, val ao: Boolean, val sv: Long, val sb: Long, val so: Boolean, val z: Int, val n: Int,
    )

    private val REIHE = Regex("^(\\d{1,3}(?:\\.\\d{1,3})*)(?:\\s+(.*))?$")
    // Value after the column EIF (Yes, No, N/A); income comes only after that and has its own ranges.
    private val WERT = Regex("\\b(?:Yes|No|N/A)\\s+(?:See Endnote\\s+)?(\\$\\s?[\\d,]+\\s*-\\s*\\$\\s?[\\d,]+|(?:Spouse/DC\\s+)?Over\\s+\\$\\s?[\\d,]+)", RegexOption.IGNORE_CASE)
    private val SCHULD = Regex("(\\$\\s?[\\d,]+\\s*-\\s*\\$\\s?[\\d,]+|Over\\s+\\$\\s?[\\d,]+)", RegexOption.IGNORE_CASE)
    private val SEITE = Regex(".+ - Page \\d+$")
    // Mortgages on the owner-occupied home: the house itself is not in the filing, so the loan does not count.
    private val EIGENHEIM = Regex("(?i)(personal|primary) residence")

    // Possible next row number of a table after akt („1.4“ -> 1.4.1, 1.5, 2).
    private fun nextAfter(akt: String?): Set<String> {
        if (akt == null) return setOf("1")
        val t = akt.split('.').map { it.toInt() }
        val aus = hashSetOf("$akt.1")
        for (i in t.size downTo 1) aus += (t.take(i - 1) + (t[i - 1] + 1)).joinToString(".")
        return aus
    }

    // Read a wealth disclosure (OGE Form 278e) from Integrity.gov. Headings and tables are separate per page,
    // so the reader recognizes the tables by their header: „DESCRIPTION EIF VALUE INCOME TYPE …“ for assets
    // (parts 2, 5 and 6), „CREDITOR NAME TYPE AMOUNT …“ for liabilities (part 8). A row begins with
    // its number (1, 1.1, 2 …), a header on the next page continues the table. Per asset the
    // range directly after the column EIF counts; values without range („value not readily ascertainable“) are missing. Paid-off
    // loans and mortgages on one's own home do not count. null if the PDF is not a 278e.
    fun parseAssetReport(zeilen: List<String>): VBericht? {
        val z = zeilen.map { it.replace(Char(0xA0), ' ').replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
        if (z.none { it.contains("278e") }) return null
        val art = z.firstOrNull { it.startsWith("Report Type:", true) }?.let { kindFrom(it) }.orEmpty()
        val unterschrieben = z.firstOrNull { it.contains("electronically signed on", true) }?.let { iso(it) }.orEmpty()
        val jahr = z.firstNotNullOfOrNull { Regex("^(?:Report Year|Year \\(Annual Report only\\)):\\s*(\\d{4})").find(it)?.groupValues?.get(1)?.toInt() }
            ?: unterschrieben.take(4).toIntOrNull() ?: 0
        // Collect table rows: type of table (A assets, S liabilities, X other), number, text
        val reihen = ArrayList<Triple<Char, String, StringBuilder>>()
        var tabelle: Char? = null
        var kopf: StringBuilder? = null
        var akt: String? = null
        for (s in z) {
            if (s == "Summary of Contents" || s == "Privacy Act Statement") break
            if (SEITE.matches(s)) continue
            if (s == "#" || s.startsWith("# ")) { kopf = StringBuilder(s.drop(1)); tabelle = null; continue }
            val m = REIHE.find(s)
            if (kopf != null) {
                if (m == null || (m.groupValues[1] != "1" && m.groupValues[1] !in nextAfter(akt))) { kopf.append(' ').append(s); continue }
                val k = kopf.toString().uppercase()
                tabelle = when {
                    k.contains("EIF") && k.contains("VALUE") -> 'A'
                    k.contains("CREDITOR") -> 'S'
                    else -> 'X'
                }
                kopf = null
                // „1“ begins a new table, otherwise the previous one continues on the new page
                if (m.groupValues[1] !in nextAfter(akt)) akt = null
            }
            val t = tabelle ?: continue
            if (m != null && m.groupValues[1] in nextAfter(akt)) {
                akt = m.groupValues[1]
                reihen += Triple(t, akt, StringBuilder(m.groupValues[2]))
            } else reihen.lastOrNull()?.third?.append(' ')?.append(s)
        }
        var av = 0L; var ab = 0L; var ao = false; var anzahl = 0
        var sv = 0L; var sb = 0L; var so = false; var schulden = 0
        for ((t, _, text) in reihen) {
            val zeile = text.toString()
            when (t) {
                'A' -> {
                    val w = WERT.find(zeile) ?: continue
                    val (von, bis) = spreadOf(w.groupValues[1]) ?: continue
                    av += von; ab += bis ?: von; ao = ao || bis == null; anzahl++
                }
                'S' -> {
                    if (zeile.contains("paid off", true) || EIGENHEIM.containsMatchIn(zeile)) continue
                    val w = SCHULD.find(zeile) ?: continue
                    val (von, bis) = spreadOf(w.groupValues[1]) ?: continue
                    sv += von; sb += bis ?: von; so = so || bis == null; schulden++
                }
            }
        }
        return VBericht(art, jahr, unterschrieben, av, ab, ao, sv, sb, so, anzahl, schulden)
    }

    // ------------------------------------------------------------ Presentation

    // Filings of a person in the format of the pages of Congress; unread ones have no transactions yet (null).
    fun daten(p: Person): List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>> =
        p.meldungen.mapIndexed { i, m ->
            val datum = Politik.dayOf(m.tag)
            Kongress.Meldung("o-${p.id}-$i", p.name, "", "", "", datum, m.tag.take(4).toIntOrNull() ?: 0) to
                if (m.gelesen) m.geschaefte.map { Politik.businessOf(it, datum) } else null
        }.sortedByDescending { it.first.datum }

    // All read transactions of a person.
    fun tradesOf(p: Person): List<Kongress.Geschaeft> = daten(p).flatMap { it.second.orEmpty() }
}
