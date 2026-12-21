package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.ZoneOffset
import app.tryfolio.engine.findAllSparingly

// Senate and government: securities transactions of US senators and of the President as well as
// the holdings of the Vice President. Both come with the app as a snapshot.
// assets/copytrading/senat.json comes from the Senate eFD system (efdsearch.senate.gov). The snapshot is produced
// in the GitHub workflow „Senat“ (tools/senat/holen.py).
// assets/copytrading/regierung.json comes from the filings to the U.S. Office of Government Ethics (OGE Form
// 278-T for transactions, 278e for the annual report). The President's filings are scanned forms;
// they are read and checked in advance, rows without a reliable date, type or amount are missing.
// The transactions are mapped to Kongress.Geschaeft, so that pages, history and replication stay the same.
object Politik {

    // One transaction in the compact format of both files.
    @Serializable
    data class G(
        // Date YYYY-MM-DD.
        val d: String,
        // Owner: empty self, SP spouse, JT joint, DC child.
        val i: String = "",
        val k: String? = null,
        val n: String,
        // Type of asset: Senate in the wording of the filing („Stock“), government as abbreviation (ST, EF, CS, GS, MB, OT).
        val t: String,
        // K purchase, V sale, T partial sale, X exchange.
        val a: String,
        val von: Long,
        val bis: Long? = null,
        // Comment of the filing (Senate).
        val c: String? = null,
        // Reported late, more than 30 days after the transaction (government).
        val s: Boolean = false,
    )

    @Serializable
    data class SenatMeldung(
        val id: String,
        val vorname: String,
        val nachname: String,
        val amt: String = "",
        val eingang: String,
        val titel: String = "",
        val papier: Boolean = false,
        val geschaefte: List<G> = emptyList(),
    ) {
        // Key of a person: last name and first name, without punctuation.
        // Filings in capital letters („JOHN FETTERMAN“) belong to the person in the usual spelling (Runde 9a, 2505)
        val person: String get() = app.tryfolio.engine.Runde9a.nameCasing(sanitized(nachname)) + "|" + app.tryfolio.engine.Runde9a.nameCasing(sanitized(vorname))
        val name: String get() = (app.tryfolio.engine.Runde9a.nameCasing(sanitized(vorname)).substringBefore(' ') + " " + app.tryfolio.engine.Runde9a.nameCasing(sanitized(nachname))).trim()
    }

    @Serializable
    data class SenatDatei(val stand: String, val quelle: String = "", val von: String = "", val meldungen: List<SenatMeldung> = emptyList())

    @Serializable
    data class RMeldung(
        val datei: String,
        val unterschrieben: String,
        val eingang: String = "",
        val seiten: Int = 0,
        val zeilen: Int = 0,
        val ausgelassen: Int = 0,
        val geschaefte: List<G> = emptyList(),
    )

    @Serializable
    data class BPos(val n: String, val k: String? = null, val t: String = "OT", val von: Long, val bis: Long? = null) {
        // Midpoint of the range as estimate, for an open range the lower bound.
        val mitte: Double get() = if (bis == null) von.toDouble() else (von + bis) / 2.0
    }

    @Serializable
    data class Bestand(val stichtag: String, val datei: String = "", val positionen: List<BPos> = emptyList())

    // vermoegen: range according to the annual filing (OGE 278e), computed as for representatives (since 5.92, tools/praesident/vermoegen.py).
    @Serializable
    data class RPerson(val id: String, val name: String, val meldungen: List<RMeldung> = emptyList(), val bestand: Bestand? = null, val vermoegen: Vermoegen.E? = null)

    @Serializable
    data class RDatei(val stand: String, val quelle: String = "", val personen: List<RPerson> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }

    fun senatorHit(text: String): SenatDatei? = runCatching { json.decodeFromString<SenatDatei>(text) }.getOrNull()

    // List of disclosures of the White House; every transaction report of the President appears there as a PDF.
    const val WEISSES_HAUS = "https://www.whitehouse.gov/disclosures/"

    // Number of filings of a person in this list: transaction reports (278-T) and annual reports,
    // recognized by the surname name in the file name; null if none is in it.
    fun whiteHouseFilingCount(html: String, name: String): Int? =
        Regex("href=\"([^\"]+\\.pdf)\"", RegexOption.IGNORE_CASE).findAllSparingly(html).map { it.groupValues[1] }
            .filter { it.contains(name, true) && (it.contains("Periodic-Transaction-Report", true) || it.contains("Annual-Report", true)) }
            .toSet().size.takeIf { it > 0 }
    fun parseGovernment(text: String): RDatei? = runCatching { json.decodeFromString<RDatei>(text) }.getOrNull()

    // Filings of a member of government at the OGE (since 5.9): the OGE often posts new 278-T weeks before
    // whitehouse.gov. The OGE search delivers JSON with date of addition, type and link to the PDF.
    data class OgeMeldung(val tag: String, val art: String, val pdf: String)

    fun ogeUrl(nachname: String) =
        "https://extapps2.oge.gov/201/Presiden.nsf/API.xsp/v3/rest?draw=1&start=0&length=100&search%5Bvalue%5D=" + java.net.URLEncoder.encode(nachname, "UTF-8")

    // Entries of the person („Trump, Donald J.“), newest first; only transaction reports and annual reports.
    fun ogeFilings(text: String, nachname: String, vorname: String): List<OgeMeldung> = runCatching {
        val daten = json.parseToJsonElement(text).jsonObject["data"]?.jsonArray ?: return emptyList()
        daten.mapNotNull { e ->
            val o = e.jsonObject
            fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
            val name = s("name")
            if (!name.startsWith("$nachname, $vorname", true)) return@mapNotNull null
            val typ = s("type")
            val pdf = Regex("href='([^']+\\.pdf)'", RegexOption.IGNORE_CASE).find(typ)?.groupValues?.get(1) ?: return@mapNotNull null
            val art = typ.replace(Regex("<[^>]+>"), "").substringBefore('(').trim()
            if (!art.contains("Transaction", true) && !art.contains("Annual", true)) return@mapNotNull null
            OgeMeldung(s("docDate").take(10), art, pdf)
        }.sortedByDescending { it.tag }
    }.getOrDefault(emptyList())

    // ID of an OGE file (the first eight characters after „PAS+Index/“), the same for shortened and full addresses.
    fun ogeId(url: String): String? = Regex("PAS\\+Index/([0-9A-Fa-f]{8})").find(url)?.groupValues?.get(1)?.uppercase()

    // Filings at the OGE that are still missing in the shipped state.
    fun newOgeFilings(oge: List<OgeMeldung>, p: RPerson): List<OgeMeldung> {
        val bekannt = p.meldungen.mapNotNull { ogeId(it.datei) }.toSet()
        return oge.filter { m -> ogeId(m.pdf)?.let { it !in bekannt } ?: false }
    }

    private fun sanitized(s: String) = s.replace(Regex("\\s+"), " ").trim().trim(',', ' ')

    // File name for downloading a PDF from its address (since 5.92): last part of the path, without characters
    // that file systems do not like, with extension .pdf.
    fun fileNameFor(url: String): String {
        val roh = runCatching { java.net.URLDecoder.decode(url.substringBefore('?').substringAfterLast('/').replace("+", "%2B"), "UTF-8") }
            .getOrDefault(url.substringAfterLast('/'))
        val name = roh.replace(Regex("[\\\\/:*?\"<>|$]"), "_").replace(Regex("\\s+"), " ").trim().ifBlank { "meldung" }
        return if (name.endsWith(".pdf", true)) name else "$name.pdf"
    }

    // Date YYYY-MM-DD as midnight UTC; 0 for an unreadable date.
    fun dayOf(iso: String): Long = runCatching { LocalDate.parse(iso.trim()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)

    // Type of asset as abbreviation, as for the House of Representatives.
    fun companyType(t: String): String = when (t.trim()) {
        "Stock" -> "ST"
        "Stock Option" -> "OP"
        "Corporate Bond" -> "CS"
        "Municipal Security" -> "MB"
        "ST", "OP", "EF", "CS", "GS", "MB", "OT" -> t.trim()
        else -> "OT"
    }

    fun kindFor(a: String): Kongress.Art = when (a) {
        "K" -> Kongress.Art.KAUF
        "V" -> Kongress.Art.VERKAUF
        "T" -> Kongress.Art.TEILVERKAUF
        else -> Kongress.Art.TAUSCH
    }

    // Symbol, if the filing names one („--“ means none).
    fun tickerOf(k: String?): String? = k?.trim()?.takeIf { it.isNotEmpty() && it.any { c -> c.isLetter() } && !it.startsWith("-") }

    // Symbol from the name if the filing names none (stocks only): "Name (ADRX)" at the end, "ACN - Name" at the start or the
    // name itself is a symbol like "SMCI". Options ("SMCI CALL"), bonds and funds stay without a symbol, so that an
    // option is never counted as a stock.
    private val NAME_KUERZEL_KLAMMER = Regex("\\(([A-Z][A-Z0-9.\\-/]{0,9})\\)")
    private val NAME_KUERZEL_VORN = Regex("^([A-Z][A-Z0-9.]{0,5}(?:-[A-Z])?)\\s*-\\s+\\S")
    private val NAME_KUERZEL_PUR = Regex("^[A-Z]{1,5}$")
    private val KEIN_KUERZEL = setOf("ADR", "ADS", "USA", "US", "ETF", "ETN", "NYSE", "REIT", "NV", "PLC", "LLC", "INC", "CORP", "CALL", "PUT")

    fun tickerFromFileName(name: String, typ: String): String? {
        if (typ != "ST") return null
        val n = name.trim()
        val k = NAME_KUERZEL_KLAMMER.findAll(n).lastOrNull()?.groupValues?.get(1)
            ?: NAME_KUERZEL_VORN.find(n)?.groupValues?.get(1)
            ?: n.takeIf { NAME_KUERZEL_PUR.matches(it) }
        return k?.takeIf { it !in KEIN_KUERZEL }
    }

    fun businessOf(g: G, gemeldet: Long): Kongress.Geschaeft {
        val t = companyType(g.t)
        return Kongress.Geschaeft(g.i, g.n, tickerOf(g.k) ?: tickerFromFileName(g.n, t), t, kindFor(g.a), dayOf(g.d), gemeldet, g.von, g.bis)
    }

    // Senate

    data class Person(val schluessel: String, val name: String, val meldungen: List<SenatMeldung>) {
        val letzte: Long get() = meldungen.maxOfOrNull { dayOf(it.eingang) } ?: 0L
        val geschaefte: Int get() = meldungen.sumOf { it.geschaefte.size }
    }

    // Persons with filings, the most active of the last twelve months first.
    fun personsOf(d: SenatDatei, jetzt: Long): List<Person> {
        val grenze = jetzt - 365L * 86_400_000L
        return d.meldungen.groupBy { app.tryfolio.engine.Runde9a.keyOfPerson(it.person) }.map { (_, l) ->
            val schreibweise = l.firstOrNull { m -> m.person.any { it.isLowerCase() } } ?: l.first()
            Person(schreibweise.person, l.maxBy { dayOf(it.eingang) }.name, l.sortedByDescending { dayOf(it.eingang) })
        }.sortedWith(
            compareByDescending<Person> { p -> p.meldungen.filter { dayOf(it.eingang) >= grenze }.sumOf { it.geschaefte.size } }
                .thenByDescending { it.letzte },
        )
    }

    // Header of a Senate filing in the format of the pages of the House of Representatives.
    fun headerOf(m: SenatMeldung): Kongress.Meldung {
        val t = dayOf(m.eingang)
        return Kongress.Meldung(m.id, sanitized(m.nachname), sanitized(m.vorname), "", "", t, LocalDate.parse(m.eingang.ifBlank { "1970-01-01" }).year)
    }

    // Filings with transactions; paper filings have none (null).
    fun daten(meldungen: List<SenatMeldung>): List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>> =
        meldungen.sortedByDescending { dayOf(it.eingang) }.map { m ->
            headerOf(m) to if (m.papier) null else m.geschaefte.map { businessOf(it, dayOf(m.eingang)) }
        }

    // Government

    fun headerOf(p: RPerson, m: RMeldung, nr: Int): Kongress.Meldung {
        val datum = dayOf(m.eingang.ifBlank { m.unterschrieben })
        return Kongress.Meldung("r-${p.id}-$nr", p.name, "", "", "", datum, LocalDate.parse(m.unterschrieben.ifBlank { "1970-01-01" }).year)
    }

    fun daten(p: RPerson): List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>> =
        p.meldungen.mapIndexed { i, m -> headerOf(p, m, i) to m.geschaefte.map { businessOf(it, dayOf(m.eingang.ifBlank { m.unterschrieben })) } }
            .sortedByDescending { it.first.datum }

    // Weights for replicating holdings: securities with symbol by the middle of their range, at most anzahl.
    fun weightsOf(b: Bestand, anzahl: Int): List<Pair<String, Double>> {
        val mit = b.positionen.filter { tickerOf(it.k) != null && it.mitte > 0 }.sortedByDescending { it.mitte }.take(anzahl)
        val summe = mit.sumOf { it.mitte }
        if (summe <= 0) return emptyList()
        return mit.map { tickerOf(it.k)!! to it.mitte / summe }
    }
}
