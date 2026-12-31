package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import app.tryfolio.engine.findAllSparingly

// Filings of German issuers from the databases of BaFin (since 5.5), accessible without registration:
// - Managers' transactions under Art. 19 MAR (Directors' Dealings): management boards, supervisory boards and
//   persons closely associated with them report buys and sales of shares of their company. The database
//   shows the filings of the last twelve months.
// - Major holdings of voting rights under §§ 33, 38, 39 WpHG: who holds 3 % or more of a company's voting rights.
// The app fetches both on the device from BaFin and stores it only there: the first time the managers' transactions of the last
// twelve months in stages, after that the filings of the last month. BaFin's terms of use require the
// attribution QUELLE.
object Bafin {
    const val QUELLE = "© Bundesanstalt für Finanzdienstleistungsaufsicht / www.bafin.de"
    const val SEITE = "https://portal.mvp.bafin.de/database/DealingsInfo/"
    private const val BASIS = "https://portal.mvp.bafin.de/database/"

    // A filing. Short fields as in the stored file.
    @Serializable
    data class Geschaeft(
        // Identifier of the filing at BaFin and identifier in the search result (BaFin assigns it per filing).
        val id: String,
        val pid: String = "",
        val isin: String = "",
        // Issuer, person obliged to notify, position/status, type of instrument, type of transaction.
        val e: String,
        val p: String,
        val r: String = "",
        val i: String = "",
        val art: String = "",
        // Date of the transaction and of publication, YYYY-MM-DD.
        val d: String,
        val o: String = "",
        val v: String = "",
        // Exchange ticker (Yahoo), if known.
        val k: String? = null,
        // Average price and volume according to aggregated details, currency.
        val preis: Double? = null,
        val vol: Double? = null,
        val w: String = "",
        // Key of the person when the name is replaced by the placeholder (closely associated natural persons, see Nahestehend).
        val pk: String = "",
    ) {
        // Name or, for closely associated persons, placeholder with key: for grouping and counting.
        val person: String get() = Nahestehend.personOf(p, pk)

        // Name for display.
        // [3011] BaFin writes "Last name, first name": the display shows "First name Last name" like the SEC names and the export
        val anzeigeName: String get() = app.tryfolio.engine.ExportHilfen.normalizedName(Nahestehend.displayOf(p))
        val kauf: Boolean get() = art.equals("Kauf", true)
        val verkauf: Boolean get() = art.equals("Verkauf", true)
    }

    // Voting rights holding: issuer with registered office, notifying party with registered office and country, shares in percent (voting rights under
    // §§ 33, 34, instruments under §§ 38, 39, total) and date of publication.
    @Serializable
    data class Anteil(
        val e: String,
        val es: String = "",
        val m: String,
        val ms: String = "",
        val ml: String = "",
        val s: Double? = null,
        val inst: Double? = null,
        val summe: Double? = null,
        val d: String = "",
    ) {
        // Total share: the total, otherwise the voting rights.
        val gesamt: Double get() = summe?.takeIf { it > 0 } ?: s ?: 0.0
    }

    @Serializable
    data class Datei(
        val stand: String = "",
        val quelle: String = QUELLE,
        val eigengeschaefte: List<Geschaeft> = emptyList(),
        val stimmrechte: List<Anteil> = emptyList(),
        // Time of the last fetch of our own.
        val abgerufen: Long = 0L,
        // Span without data between the stored state and the backfilled period (YYYY-MM-DD), empty without a gap.
        val lueckeVon: String = "",
        val lueckeBis: String = "",
        // First backfill of the twelve months: offen holds the identifiers of the persons whose filings are still missing (newest first);
        // nachholVon names the start of the period and is empty when there is nothing more to backfill.
        val offen: List<String> = emptyList(),
        val nachholVon: String = "",
        // Time of the last fetch of the voting rights holdings.
        val stimmrechteAbgerufen: Long = 0L,
    ) {
        fun gapIn(): app.tryfolio.engine.Luecke.Spanne? = app.tryfolio.engine.Luecke.Spanne(lueckeVon, lueckeBis).takeIf { !it.leer }
    }

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    // States without the flag "namen" or with an older stage carry names of closely associated persons or their identifier without
    // salt: convert once on reading. Written states carry the flag.
    fun readFrom(text: String): Datei? = runCatching {
        val d = json.decodeFromString(Datei.serializer(), text)
        if (Nahestehend.isFlaggedRelated(text)) d else d.copy(eigengeschaefte = d.eigengeschaefte.map(Nahestehend::anonymizeOldBafin))
    }.getOrNull()

    fun writeOut(d: Datei): String = Nahestehend.markAnonymized(json.encodeToString(Datei.serializer(), d))

    // ------------------------------------------------------------ Pages of the database

    // Period of the search: the last month or all twelve months that the database shows.
    const val ZEITRAUM_MONAT = 2
    const val ZEITRAUM_ALLE = 0

    // Search result, page seite (20 filings per page), optionally of one issuer only.
    fun searchUrl(seite: Int, zeitraum: Int = ZEITRAUM_MONAT, isin: String = ""): String = BASIS + "DealingsInfo/sucheForm.do?meldepflichtigerName=&zeitraum=$zeitraum&emittentName=&zeitraumVon=" +
        "&emittentIsin=" + URLEncoder.encode(isin, "UTF-8") + "&zeitraumBis=&d-5010980-p=$seite"

    // Full export of the major voting rights holdings (CSV, semicolon).
    const val STIMMRECHTE_ADRESSE = BASIS + "AnteileInfo/aktiengesellschaft.do?d-3611442-e=1&cmd=zeigeGesamtExport&6578706f7274=1"

    // Rows of the export: issuer, registered office, notifying party with registered office and country, shares in percent and date of publication.
    // The export is UTF-8, otherwise Latin-1.
    fun parseVotingRights(roh: ByteArray): List<Anteil> {
        val utf8 = roh.decodeToString().trimStart('\uFEFF')
        val text = if ('�' in utf8) String(roh, Charsets.ISO_8859_1) else utf8
        fun x(s: String): Double? = numberFrom(s)?.first
        return text.lineSequence().mapNotNull { zeile ->
            val f = zeile.split(';').map { it.trim().trim('"') }
            if (f.size < 10 || f[0].isEmpty() || f[3].isEmpty()) return@mapNotNull null
            // Header line: no date
            val tag = dateOf(f[9])
            if (tag.isEmpty() && f[9].isNotEmpty()) return@mapNotNull null
            Anteil(e = f[0], es = f[1], m = f[3], ms = f[4], ml = f[5], s = x(f[6]), inst = x(f[7]), summe = x(f[8]), d = tag)
        }.toList()
    }

    fun bafinPersonUrl(id: String): String = BASIS + "DealingsInfo/ergebnisListe.do?cmd=loadEmittentenAction&meldepflichtigerId=" +
        URLEncoder.encode(id, "UTF-8")

    fun bafinDetailUrl(emittent: String, meldung: String): String = BASIS + "DealingsInfo/transaktionListe.do?cmd=loadTransaktionenAction" +
        "&emittentBafinId=" + URLEncoder.encode(emittent, "UTF-8") + "&meldungId=" + URLEncoder.encode(meldung, "UTF-8")

    private val ZAHL = Regex("^\\d{1,12}$")

    // Identifiers on a search page (one per filing, pointing to the page of the person obliged to notify).
    fun personsOf(html: String): List<String> =
        Regex("meldepflichtigerId=(\\d+)").findAllSparingly(html).map { it.groupValues[1] }.filter { ZAHL.matches(it) }.distinct().toList()

    // Highest page number of the search result.
    fun lastPageNumber(html: String, hoechstens: Int = 50): Int =
        Regex("d-5010980-p=(\\d+)").findAllSparingly(html).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull()?.coerceAtMost(hoechstens) ?: 1

    private fun text(s: String): String =
        s.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim()

    private fun rowCells(zeile: String): List<String> =
        Regex("<t[dh][^>]*>(.*?)</t[dh]>", RegexOption.DOT_MATCHES_ALL).findAll(zeile).map { text(it.groupValues[1]) }.toList()

    // DD.MM.YYYY (also with time) as YYYY-MM-DD; empty if not a date.
    fun dateOf(s: String): String = Regex("(\\d{2})\\.(\\d{2})\\.(\\d{4})").find(s)?.let { "${it.groupValues[3]}-${it.groupValues[2]}-${it.groupValues[1]}" }.orEmpty()

    // „174.549,99 EUR“ as number and currency.
    fun numberFrom(s: String): Pair<Double, String>? {
        val m = Regex("(-?[\\d.]+(?:,\\d+)?)\\s*([A-Z]{3})?").find(s.trim()) ?: return null
        val x = m.groupValues[1].replace(".", "").replace(",", ".").toDoubleOrNull() ?: return null
        return x to m.groupValues[2]
    }

    private val MELDUNG = Regex("transaktionListe\\.do\\?cmd=loadTransaktionenAction&amp;emittentBafinId=(\\d+)&amp;meldungId=(\\d+)")

    // Filings on the page for the identifier pid, with the issuer's identifier at BaFin (for the details).
    fun messagesOf(html: String, pid: String = ""): List<Pair<String, Geschaeft>> =
        Regex("<tr class=\"(?:odd|even)\">.*?</tr>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(html).mapNotNull { m ->
            val zeile = m.value
            val link = MELDUNG.find(zeile) ?: return@mapNotNull null
            val z = rowCells(zeile)
            if (z.size < 10) return@mapNotNull null
            link.groupValues[1] to Nahestehend.bafin(Geschaeft(
                id = link.groupValues[2], pid = pid, isin = z[2], e = z[0], p = z[3], r = z[4], i = z[5], art = z[6],
                d = dateOf(z[7]), o = z[8], v = dateOf(z[9]),
            ))
        }.toList()

    // Price and volume from the aggregated details of a filing; several transactions are added up.
    fun parseTradeDetails(html: String, g: Geschaeft): Geschaeft {
        val preise = Regex("<td>Preis:</td>\\s*<td>([^<]*)</td>").findAllSparingly(html).mapNotNull { numberFrom(it.groupValues[1]) }.toList()
        val volumen = Regex("<td>Aggregiertes Volumen:</td>\\s*<td>([^<]*)</td>").findAllSparingly(html).mapNotNull { numberFrom(it.groupValues[1]) }.toList()
        val w = volumen.firstOrNull()?.second?.ifBlank { null } ?: preise.firstOrNull()?.second.orEmpty()
        return g.copy(preis = preise.firstOrNull()?.first, vol = volumen.takeIf { it.isNotEmpty() }?.sumOf { it.first }, w = w)
    }

    // ------------------------------------------------------------ Evaluation

    // Merge new and known filings: the newer version per identifier, only from abTag on, newest first.
    fun mergeTrades(alt: List<Geschaeft>, neu: List<Geschaeft>, abTag: String): List<Geschaeft> {
        val m = LinkedHashMap<String, Geschaeft>()
        alt.forEach { m[it.id] = it }
        neu.forEach { g ->
            m[g.id] = m[g.id]?.let { a -> g.copy(pid = g.pid.ifBlank { a.pid }, pk = g.pk.ifBlank { a.pk }, k = g.k ?: a.k, preis = g.preis ?: a.preis, vol = g.vol ?: a.vol, w = g.w.ifBlank { a.w }) } ?: g
        }
        return m.values.filter { it.d >= abTag }.sortedWith(compareByDescending<Geschaeft> { it.d }.thenByDescending { it.v }.thenByDescending { it.id })
    }

    // Buys and sales of a company's management.
    data class Firma(
        val isin: String, val name: String, val kuerzel: String?, val kaeufe: Double, val verkaeufe: Double,
        val anzahlKaeufe: Int, val anzahlVerkaeufe: Int, val letztes: String, val waehrung: String,
    ) {
        val netto: Double get() = kaeufe - verkaeufe
    }

    // Per company (ISIN) from abTag on, only shares with known volume in one currency; strongest net buys first.
    fun companiesOf(liste: List<Geschaeft>, abTag: String): List<Firma> =
        liste.filter { it.d >= abTag && it.isin.isNotBlank() && it.vol != null && (it.kauf || it.verkauf) && it.i.equals("Aktie", true) }
            .groupBy { it.isin }
            .map { (isin, g) ->
                val w = g.groupBy { it.w }.maxByOrNull { it.value.size }?.key.orEmpty()
                val gleich = g.filter { it.w == w }
                Firma(
                    isin, g.first().e, g.firstNotNullOfOrNull { it.k },
                    gleich.filter { it.kauf }.sumOf { it.vol ?: 0.0 }, gleich.filter { it.verkauf }.sumOf { it.vol ?: 0.0 },
                    g.count { it.kauf }, g.count { it.verkauf }, g.maxOf { it.d }, w,
                )
            }
            .sortedByDescending { it.netto }

    // Insider trend from the share transactions from abTag on (buy and sale, weight by position/status).
    fun trend(liste: List<Geschaeft>, abTag: String): app.tryfolio.engine.InsiderTrend.Ergebnis? =
        app.tryfolio.engine.InsiderTrend.evaluate(
            liste.filter { (it.kauf || it.verkauf) && it.i.equals("Aktie", true) && (it.vol ?: 0.0) > 0 }.map {
                app.tryfolio.engine.InsiderTrend.Geschaeft(
                    it.person, app.tryfolio.engine.InsiderTrend.bafinRole(it.r), it.kauf, it.vol ?: 0.0, it.d,
                )
            },
            abTag,
        )

    // Voting rights holdings in a company, recognized by the name (without legal form); largest first.
    fun stakesIn(name: String, liste: List<Anteil>): List<Anteil> {
        if (name.isBlank()) return emptyList()
        // Same name stem (also short names such as SAP) or equal when abbreviated
        val stamm = Gleichwerte.stemOf(name)
        val emittenten = liste.map { it.e }.distinct().filter { (stamm.isNotEmpty() && Gleichwerte.stemOf(it) == stamm && !Gleichwerte.incConflict(it, name)) || Gleichwerte.namesMatch(it, name) }
        if (emittenten.size != 1) return emptyList()
        return consolidateAttributions(liste.filter { it.e == emittenten[0] && it.gesamt > 0 }).sortedByDescending { it.gesamt }
    }

    // In a chain of holdings every notifying party of the chain reports separately, with the same share on the same day (family members who
    // control a holding company, the companies above it). Such filings are one holder, not twelve: they are combined into one row,
    // named after the topmost recognizable company, otherwise after the most frequent family name.
    internal fun consolidateAttributions(liste: List<Anteil>): List<Anteil> {
        val deutsch = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
        // Per chain the combined row and the names of its members
        val ketten = liste.groupBy { Triple(Math.round(it.gesamt * 100.0), it.d, it.inst ?: 0.0) }.values.map { g ->
            if (g.size < 2) return@map g[0] to g.map { it.m }
            val firmen = g.filter { !isNaturalPerson(it.m) }
            val spitze = firmen.firstOrNull { STAAT.containsMatchIn(it.m) } ?: firmen.firstOrNull { FONDS.containsMatchIn(it.m) } ?: firmen.firstOrNull()
            val name = if (spitze != null) spitze.m else {
                val familie = g.map { it.m.substringBefore(',').substringBefore('-').trim() }.filter { it.isNotEmpty() }
                    .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                if (familie == null) g[0].m else (if (deutsch) "Familie $familie" else "$familie family")
            }
            val zusatz = if (deutsch) " (${g.size} Meldende, zugerechnet)" else " (${g.size} filers, attributed)"
            (spitze ?: g[0]).copy(m = name + zusatz) to g.map { it.m }
        }
        // An earlier reported chain of the same family or holding (common name word) is replaced by the newer filing
        fun wordList(namen: List<String>) = namen.flatMap { n -> n.lowercase().split(Regex("[^\\p{L}]+")) }.filter { it.length >= 5 && it !in NAMENSFUELLER }.toSet()
        val mitWoertern = ketten.map { (a, namen) -> Triple(a, namen, wordList(namen)) }
        return mitWoertern.filter { (a, _, w) ->
            mitWoertern.none { (b, _, wb) -> b.d > a.d && b.d.take(4).toIntOrNull()?.let { yb -> a.d.take(4).toIntOrNull()?.let { ya -> yb - ya >= 1 } } == true && w.any { it in wb } }
        }.map { it.first }
    }

    // State, country and fund come before the companies below them („State of Qatar“ before „Qatar Holding LLC“)
    private val STAAT = Regex("^(State of|Land |Free State|Freistaat|Republic|Bundesrepublik)", RegexOption.IGNORE_CASE)
    private val FONDS = Regex("Authority|Government|Regierung", RegexOption.IGNORE_CASE)

    // Words in company names that say nothing about membership in a chain
    private val NAMENSFUELLER = setOf("gmbh", "holding", "gesellschaft", "aktiengesellschaft", "beschränkter", "haftung", "beteiligung", "beteiligungs", "verwaltung", "vermögensverwaltung", "group", "limited", "company", "investment", "investments", "capital", "management", "trust", "fonds", "stiftung")

    // „Last name, first name“ without a legal form: a person
    private fun isNaturalPerson(m: String): Boolean =
        m.contains(',') && !Regex("\\b(GmbH|AG|SE|LLC|KG|B\\.V\\.|S\\.a|Ltd|Inc|Holding|Gesellschaft|Stiftung|Fonds|Authority)\\b", RegexOption.IGNORE_CASE).containsMatchIn(m)
}
