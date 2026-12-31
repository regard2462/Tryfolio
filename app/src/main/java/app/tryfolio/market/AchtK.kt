package app.tryfolio.market

import app.tryfolio.data.Candle
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import app.tryfolio.engine.findAllSparingly

// Warning signs and takeovers from an issuer's filings with the SEC [0.77]: the list data.sec.gov/submissions
// names the items of each 8-K (4.01 auditor, 4.02 restatement, 5.02 leadership, 3.01 listing, 1.03 bankruptcy, 2.06
// impairment, 2.04 accelerated debt, 1.01 agreement, 2.01 completion). Added to these are the forms on
// mergers and offers (425, DEFM14A, SC TO-T, SC 14D9). Only reading and detection as pure functions are here;
// the fetch is in AchtKAbruf.
object AchtK {
    const val MONATE = 24
    const val VORLAUF_TAGE = 60

    // Types of warning signs with the item of the 8-K; severe: restatement, delisting and bankruptcy.
    // [0.88] Plus (new) further items (1.05 cyber incident, 2.05 restructuring, 5.03 bylaws, 3.02 private placement) and forms of the
    // list without their own fetch (formen): late reports (NT), deregistration and delisting (Form 15 and 25), shelf (S-3),
    // offering (424B5), employee shares (S-8). REVERSE_SPLIT arises from a bylaw filing (5.03) whose text names a
    // reverse stock split. schwer here is only the base value; isSevere(w) also considers a missing report.
    enum class Art(val item: String, val schwer: Boolean, val formen: Set<String> = emptySet(), val neu: Boolean = false) {
        PRUEFER("4.01", false), KORREKTUR("4.02", true), FUEHRUNG("5.02", false), DELISTING("3.01", true),
        INSOLVENZ("1.03", true), ABSCHREIBUNG("2.06", false), VERBINDLICHKEIT("2.04", false),
        CYBER("1.05", false, neu = true), RESTRUKTURIERUNG("2.05", false, neu = true), SATZUNG("5.03", false, neu = true),
        PRIVATPLATZIERUNG("3.02", false, neu = true), REVERSE_SPLIT("", false, neu = true),
        VERSPAETET("", false, setOf("NT 10-K", "NT 10-Q", "NT 20-F"), true),
        ABMELDUNG("", true, setOf("15", "15-12B", "15-12G", "15-15D", "15F-12B", "15F-12G", "15F-15D", "25", "25-NSE"), true),
        SHELF("", false, setOf("S-3", "S-3ASR", "F-3", "F-3ASR"), true),
        AKTIENANGEBOT("", false, setOf("424B5"), true), MITARBEITERAKTIEN("", false, setOf("S-8"), true),
        // [0.88 wave 1] Termination of a material agreement (1.02) and new financial obligation (2.03)
        KUENDIGUNG("1.02", false, neu = true), NEUE_SCHULD("2.03", false, neu = true),
        // [0912] Cover page of a 10-K with the "error correction" box checked (dei:DocumentFinStmtErrorCorrectionFlag); serious with the
        // second box (restatement with recovery analysis). Arises only from reports that were read (reportRestatements).
        BERICHT_KORREKTUR("", false, neu = true),
    }

    // CEO or CFO departing; KEINE: read, but neither CEO nor CFO affected; UNBEKANNT: document not readable
    // or role cannot be determined with certainty.
    enum class Rolle { KEINE, CEO, CFO, CEO_CFO, UNBEKANNT }

    data class Meldung(val accession: String, val form: String, val eingang: String, val items: Set<String>, val datei: String)

    // Classification of an item 3.01 (listing).
    enum class Unterart { ANGEDROHT, REGEL, BESCHLOSSEN, WECHSEL, ENTWARNUNG }

    // Reason for a listing notice.
    enum class Grund { BERICHT, KURS, EIGENKAPITAL, AUSSCHUSS, VERSAMMLUNG }

    // What the filing contains: departure (5.02), auditor (4.01).
    enum class Ereignis { RUECKTRITT, ENTLASSUNG, ABGANG, PRUEFER_RUECKTRITT, PRUEFER_ENTLASSUNG, PRUEFER_NEU }

    // Details read from the text of the filing, only some of them depending on the type. berichte: "10-K;2024", "10-Q;09/2024".
    // frist: ISO date or "180d". wirksam: ISO date.
    @Serializable
    data class Detail(
        val unterart: Unterart? = null,
        val grund: Grund? = null,
        val berichte: List<String> = emptyList(),
        val frist: String = "",
        val person: String = "",
        val ereignis: Ereignis? = null,
        val sofort: Boolean = false,
        val wirksam: String = "",
        val nachfolge: Boolean? = null,
        val pruefer: String = "",
        val neuerPruefer: String = "",
        val streit: Boolean = false,
        val maengel: Boolean = false,
        val jahrVon: Int = 0,
        val jahrBis: Int = 0,
        val kapitel: Int = 0,
        val betrag: Double = 0.0,
        // [0.88] form: form (forms of the list) or item; anzahl: filings within twelve months (combined rows);
        // nachgereicht and ernst: NT notice, report arrived within 35 days / is missing after 35 days; routine: does not count;
        // reverse and umkehr: bylaw filing names a reverse stock split (1 for umkehr, 0 without a stated number)
        val form: String = "",
        val anzahl: Int = 0,
        val nachgereicht: Boolean = false,
        val ernst: Boolean = false,
        val routine: Boolean = false,
        val reverse: Boolean = false,
        val umkehr: Int = 0,
    )

    data class Warnzeichen(val art: Art, val tag: String, val rolle: Rolle, val accession: String, val datei: String, val detail: Detail? = null)

    enum class VorgangsArt { ANGEKUENDIGT, ANGEBOT, ABGESCHLOSSEN }

    // gruppe: running number of the transaction (announcement, offer and completion of a deal share the same one).
    data class Vorgang(
        val art: VorgangsArt, val tag: String, val gegenseite: String?, val preis: Double?,
        val accession: String, val datei: String, val gruppe: Int,
    )

    // Details read from a document on an agreement or a completion.
    @Serializable
    data class DealDoc(val vereinbarung: Boolean, val abschluss: Boolean, val gegenseite: String?, val preis: Double?)

    private val json = Json { ignoreUnknownKeys = true }

    // ------------------------------------------------------------ List of filings

    fun submissionsUrl(cik: String) = SecFormen.submissionsUrl(cik)

    fun name(text: String): String? = runCatching { json.parseToJsonElement(text).jsonObject["name"]?.jsonPrimitive?.contentOrNull }.getOrNull()

    // All filings of the list „recent“ with form, items, filing date and primary document.
    fun messagesOf(text: String): List<Meldung> = runCatching {
        val r = json.parseToJsonElement(text).jsonObject["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return emptyList()
        fun columnOf(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = columnOf("form"); val nummern = columnOf("accessionNumber"); val tage = columnOf("filingDate")
        val items = columnOf("items"); val dateien = columnOf("primaryDocument")
        formen.indices.mapNotNull { i ->
            val nr = nummern.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Meldung(
                nr, formen[i], tage.getOrNull(i).orEmpty(),
                items.getOrNull(i).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                dateien.getOrNull(i).orEmpty().substringAfterLast('/'),
            )
        }
    }.getOrDefault(emptyList())

    fun limitOf(heute: LocalDate): String = heute.minusMonths(MONATE.toLong()).toString()

    // ------------------------------------------------------------ Warning signs

    // Types that an 8-K reports. On completion of a takeover (2.01 with change of control or end of listing), a
    // delisting notice and departure of management are consequences of the deal and not a warning sign.
    fun kindsOf(m: Meldung): List<Art> {
        if (m.form != "8-K") return emptyList()
        val vollzug = "2.01" in m.items && ("5.01" in m.items || "3.01" in m.items)
        return Art.entries.filter { it.item in m.items }.filter { !(vollzug && (it == Art.DELISTING || it == Art.FUEHRUNG || it == Art.KUENDIGUNG)) }
    }

    // 8-K with item 5.02 from the last 24 months whose document has not been read yet, newest first.
    fun managementCandidates(liste: List<Meldung>, heute: LocalDate, schon: Set<String>, hoechstens: Int): List<Meldung> {
        val ab = limitOf(heute)
        return liste.filter { it.eingang >= ab && Art.FUEHRUNG in kindsOf(it) && it.accession !in schon }
            .sortedByDescending { it.eingang }.take(hoechstens)
    }

    // Warning signs of the last 24 months, newest first. 5.02 counts only with a role that was read (CEO or CFO) or, if
    // the document was not readable (UNBEKANNT), as a change in management without a role; unread and unaffected
    // filings are absent.
    fun warningFlagsCard(liste: List<Meldung>, heute: LocalDate, rollen: Map<String, Rolle>, details: Map<String, Detail> = emptyMap()): List<Warnzeichen> {
        val ab = limitOf(heute)
        val alle = liste.filter { it.eingang >= ab }.sortedByDescending { it.eingang }.flatMap { m ->
            kindsOf(m).mapNotNull { art ->
                if (art != Art.FUEHRUNG) {
                    // [0.88 wave 1] Termination together with a new agreement (1.01) in the same filing is a replacement: routine
                    val d = details[detailKey(m.accession, art)] ?: if (art == Art.KUENDIGUNG && "1.01" in m.items) Detail(form = "1.02", routine = true) else null
                    // [0.88] A bylaw filing that names a reverse stock split is a warning sign of its own
                    return@mapNotNull Warnzeichen(if (art == Art.SATZUNG && d?.reverse == true) Art.REVERSE_SPLIT else art, m.eingang, Rolle.KEINE, m.accession, m.datei, d)
                }
                val r = rollen[m.accession] ?: return@mapNotNull null
                if (r == Rolle.KEINE) null else Warnzeichen(art, m.eingang, r, m.accession, m.datei, details[detailKey(m.accession, art)])
            }
        }
        return (withoutFollowUps(consolidatedWarnings(alle, heute, isLargeCompany(liste, heute))) + formWarnings(liste, heute) + reportRestatements(liste, heute, details)).sortedByDescending { it.tag }
    }

    // [0.88] Item 3.02 (private placement) often appears dozens of times for small companies: one row with the latest filing of the
    // last twelve months and the number of filings.
    // [0.88 wave 1] Item 2.03 (new financial obligation) is combined the same way; for large companies (shelf S-3ASR) it is routine.
    private fun consolidatedWarnings(alle: List<Warnzeichen>, heute: LocalDate, grosse: Boolean = false): List<Warnzeichen> {
        val ab12 = heute.minusMonths(12).toString()
        val privat = alle.filter { it.art == Art.PRIVATPLATZIERUNG && it.tag >= ab12 }
        val rest = alle.filter { it.art != Art.PRIVATPLATZIERUNG && it.art != Art.NEUE_SCHULD }
        val schuld = alle.filter { it.art == Art.NEUE_SCHULD && it.tag >= ab12 }
        val schuldZeile = schuld.firstOrNull()?.copy(detail = Detail(form = "2.03", anzahl = schuld.size, routine = grosse))
        if (privat.isEmpty()) return (rest + listOfNotNull(schuldZeile)).sortedByDescending { it.tag }
        return (rest + listOfNotNull(schuldZeile) + privat.first().copy(detail = Detail(form = "3.02", anzahl = privat.size))).sortedByDescending { it.tag }
    }

    // ------------------------------------------------------------ [0.88] Forms of the list

    // [0912] Annual reports (10-K and amendments) of the last 24 months whose cover page has not been read yet, newest first.
    fun reportCandidates(liste: List<Meldung>, heute: LocalDate, schon: Set<String>, hoechstens: Int): List<Meldung> {
        val ab = limitOf(heute)
        return liste.filter { it.eingang >= ab && it.form.uppercase() in app.tryfolio.engine.BerichtKorrektur.FORMEN && detailKey(it.accession, Art.BERICHT_KORREKTUR) !in schon }
            .sortedByDescending { it.eingang }.take(hoechstens)
    }

    // [0912] Warning signs from cover pages that were read: only reports with the box checked (a read report without the box is listed as routine).
    // A restatement often leaves the box checked on several reports (10-K and 10-K/A): one row with the latest report and the
    // number of reports, serious if one of them carries the recovery analysis.
    fun reportRestatements(liste: List<Meldung>, heute: LocalDate, details: Map<String, Detail>): List<Warnzeichen> {
        val ab = limitOf(heute)
        val treffer = liste.filter { it.eingang >= ab && it.form.uppercase() in app.tryfolio.engine.BerichtKorrektur.FORMEN }.mapNotNull { m ->
            details[detailKey(m.accession, Art.BERICHT_KORREKTUR)]?.takeIf { !it.routine }?.let { m to it }
        }.sortedByDescending { it.first.eingang }
        val neu = treffer.firstOrNull() ?: return emptyList()
        val m = neu.first
        // If the company already announced the restatement with an 8-K item 4.02 (within 150 days before), the report is listed as a row but is not counted twice
        val tagBericht = runCatching { LocalDate.parse(m.eingang).toEpochDay() }.getOrNull()
        val angekuendigt = tagBericht != null && liste.any { x ->
            x.form == "8-K" && "4.02" in x.items && runCatching { tagBericht - LocalDate.parse(x.eingang).toEpochDay() }.getOrNull()?.let { it in 0L..150L } == true
        }
        val d = neu.second.copy(anzahl = treffer.size, ernst = treffer.any { it.second.ernst }, routine = angekuendigt)
        return listOf(Warnzeichen(Art.BERICHT_KORREKTUR, m.eingang, Rolle.KEINE, m.accession, m.datei, d))
    }

    // Types whose document is read; the forms of the list need no fetch
    val LESBAR: Set<Art> = setOf(Art.DELISTING, Art.PRUEFER, Art.KORREKTUR, Art.INSOLVENZ, Art.ABSCHREIBUNG, Art.SATZUNG)

    private val NT_ZIEL = mapOf("NT 10-K" to "10-K", "NT 10-Q" to "10-Q", "NT 20-F" to "20-F")
    private val PERIODISCH = setOf("10-K", "10-Q", "20-F", "40-F", "10-KT")
    private val SHELF_FORMEN = Art.SHELF.formen

    private fun isoDatePlusDays(iso: String, tage: Long): String? = runCatching { LocalDate.parse(iso).plusDays(tage).toString() }.getOrNull()

    private fun daysBetween(von: String, bis: LocalDate): Long? = runCatching { bis.toEpochDay() - LocalDate.parse(von).toEpochDay() }.getOrNull()

    // Takeover around day d: merger or offer form within a year before and 30 days after, or a completion (8-K 2.01 with
    // change of control or end of listing) within 60 days. Then the end of the listing is a consequence of the deal.
    private fun isTakeoverAround(liste: List<Meldung>, d: LocalDate): Boolean = liste.any { m ->
        val t = runCatching { LocalDate.parse(m.eingang) }.getOrNull() ?: return@any false
        val diff = d.toEpochDay() - t.toEpochDay()
        val form = m.form.uppercase()
        ((isMergerForm(form) || isOfferForm(form) || form.startsWith("SC14D9C")) && diff in -30L..365L) ||
            (form == "8-K" && "2.01" in m.items && ("5.01" in m.items || "3.01" in m.items) && kotlin.math.abs(diff) <= 60L)
    }

    // Warning signs from the forms of the list alone (no fetch of a document): late reports (NT), deregistration and delisting
    // (Form 15 and 25, only when substantiated and without a takeover), shelf (S-3), offerings (424B5) and employee shares (S-8) of the last twelve months.
    // Report: if the matching report arrived within 35 days, it counts as filed late; if it is missing after 35 days, the filing is serious.
    // Form 15 counts only if the company does not continue to report afterwards. Form 25 and 25-NSE (also for individual bonds) count only with a
    // listing notice (8-K item 3.01) within 45 days or a Form 15 within 120 days afterwards. Several filings within 45 days are one case.
    // 424B5 is also used for bonds: for a company whose latest shelf is an S-3ASR (large company), up to two offerings do not count.
    fun formWarnings(liste: List<Meldung>, heute: LocalDate): List<Warnzeichen> {
        val ab = limitOf(heute)
        val ab12 = heute.minusMonths(12).toString()
        val bis = heute.toString()
        val im = liste.filter { it.eingang in ab..bis }.sortedByDescending { it.eingang }
        val aus = ArrayList<Warnzeichen>()
        fun w(art: Art, m: Meldung, d: Detail) = Warnzeichen(art, m.eingang, Rolle.KEINE, m.accession, m.datei, d)
        // Late reports
        for (m in im) {
            val f = m.form.uppercase()
            val ziel = NT_ZIEL[f] ?: continue
            val frist = isoDatePlusDays(m.eingang, 35) ?: continue
            val nach = liste.any { it.form.uppercase() == ziel && it.eingang > m.eingang && it.eingang <= frist }
            val alt = (daysBetween(m.eingang, heute) ?: 0L) > 35L
            aus += w(Art.VERSPAETET, m, Detail(form = f, nachgereicht = nach, ernst = !nach && alt))
        }
        // Deregistration and delisting
        var letzte: LocalDate? = null
        for (m in im.filter { it.form.uppercase() in Art.ABMELDUNG.formen }.sortedBy { it.eingang }) {
            val d = runCatching { LocalDate.parse(m.eingang) }.getOrNull() ?: continue
            if (letzte != null && d.toEpochDay() - letzte.toEpochDay() <= 45L) continue
            if (isTakeoverAround(liste, d)) continue
            val f = m.form.uppercase()
            val belegt = if (f.startsWith("15")) {
                val grenze30 = isoDatePlusDays(m.eingang, 30) ?: continue
                liste.none { it.form.uppercase() in PERIODISCH && it.eingang > grenze30 }
            } else {
                val grenze120 = isoDatePlusDays(m.eingang, 120) ?: continue
                liste.any { x ->
                    val t = runCatching { LocalDate.parse(x.eingang) }.getOrNull() ?: return@any false
                    val diff = t.toEpochDay() - d.toEpochDay()
                    (x.form == "8-K" && "3.01" in x.items && kotlin.math.abs(diff) <= 45L) ||
                        (x.form.uppercase().startsWith("15") && x.eingang >= m.eingang && x.eingang <= grenze120)
                }
            }
            if (!belegt) continue
            letzte = d
            aus += w(Art.ABMELDUNG, m, Detail(form = f))
        }
        // Shelf: an S-3 counts, an S-3ASR (large company, automatically effective) is routine
        val shelfs = im.filter { it.form.uppercase() in SHELF_FORMEN }
        val shelf = shelfs.firstOrNull { !it.form.uppercase().endsWith("ASR") }
        if (shelf != null) aus += w(Art.SHELF, shelf, Detail(form = shelf.form.uppercase(), anzahl = shelfs.size))
        else shelfs.firstOrNull()?.let { aus += w(Art.SHELF, it, Detail(form = it.form.uppercase(), anzahl = shelfs.size, routine = true)) }
        // Offerings (424B5) and employee shares (S-8) of the last twelve months
        val angebote = im.filter { it.eingang >= ab12 && it.form.uppercase() == "424B5" }
        if (angebote.isNotEmpty()) {
            val grosse = liste.filter { it.form.uppercase() in SHELF_FORMEN }.maxByOrNull { it.eingang }?.form?.uppercase()?.endsWith("ASR") == true
            aus += w(Art.AKTIENANGEBOT, angebote.first(), Detail(form = "424B5", anzahl = angebote.size, routine = grosse && angebote.size <= 2))
        }
        val s8 = im.filter { it.eingang >= ab12 && it.form.uppercase() == "S-8" }
        if (s8.isNotEmpty()) aus += w(Art.MITARBEITERAKTIEN, s8.first(), Detail(form = "S-8", anzahl = s8.size, routine = true))
        return aus
    }

    // Number of filings on new securities (shelf, 424B5, item 3.02) of the last twelve months, without routine: for the scale
    fun capitalFilingCount(liste: List<Warnzeichen>, heute: LocalDate): Int {
        val ab12 = heute.minusMonths(12).toString()
        return liste.filter { it.art in KAPITAL && countsMetric(it) && it.tag >= ab12 }
            .sumOf { if (it.art == Art.SHELF) 1 else maxOf(it.detail?.anzahl ?: 1, 1) }
    }

    private val KAPITAL = setOf(Art.SHELF, Art.AKTIENANGEBOT, Art.PRIVATPLATZIERUNG)

    // [0.88 wave 1] Large company: an automatically effective shelf (S-3ASR, F-3ASR) within the last three years
    internal fun isLargeCompany(liste: List<Meldung>, heute: LocalDate): Boolean {
        val ab = heute.minusYears(3).toString()
        return liste.any { it.eingang >= ab && it.form.uppercase().let { f -> f == "S-3ASR" || f == "F-3ASR" } }
    }

    // [0.88 wave 1] Event rows from the forms of the list (without fetching a document): registration on Form 10 (10-12B, 10-12G,
    // mostly a spin-off) and registration of shares for a merger or an exchange offer (S-4, F-4). The form names the
    // company that files it: Form 10 the new company, S-4 and F-4 the buyer. Amendments (/A) and follow-up filings within 150 days
    // count as one event (day of the first filing, number of filings); supplements for automatic merging (MEF) do not count.
    enum class EreignisArt { ABSPALTUNG, FUSIONSANMELDUNG }

    data class FormEreignis(val art: EreignisArt, val tag: String, val form: String, val anzahl: Int, val accession: String, val datei: String)

    private fun eventKindOf(form: String): EreignisArt? {
        val f = form.uppercase().removeSuffix("/A")
        return when {
            f == "10-12B" || f == "10-12G" -> EreignisArt.ABSPALTUNG
            f == "S-4" || f == "F-4" -> EreignisArt.FUSIONSANMELDUNG
            else -> null
        }
    }

    fun formEvents(liste: List<Meldung>, heute: LocalDate): List<FormEreignis> {
        val ab = limitOf(heute)
        val bis = heute.toString()
        val aus = ArrayList<FormEreignis>()
        for (art in EreignisArt.entries) {
            val m = liste.filter { it.eingang in ab..bis && eventKindOf(it.form) == art }.sortedBy { it.eingang }
            var gruppe = ArrayList<Meldung>()
            var letzter: LocalDate? = null
            fun finishUp() {
                if (gruppe.isEmpty()) return
                val erste = gruppe.first()
                aus += FormEreignis(art, erste.eingang, erste.form.uppercase().removeSuffix("/A"), gruppe.size, erste.accession, erste.datei)
                gruppe = ArrayList()
            }
            for (x in m) {
                val d = runCatching { LocalDate.parse(x.eingang) }.getOrNull() ?: continue
                if (letzter != null && d.toEpochDay() - letzter.toEpochDay() > 150L) finishUp()
                gruppe.add(x)
                letzter = d
            }
            finishUp()
        }
        return aus.sortedByDescending { it.tag }
    }

    // Correspondence with the SEC (CORRESP: the company's reply, UPLOAD: the SEC's letter, 24 months) and solicitations to shareholders
    // (PX14A6G, twelve months) from the same list; not warning signs, only details for the proceedings row and the shareholder page.
    data class Zusatz(val corresp: Int = 0, val upload: Int = 0, val brief: Meldung? = null, val px: Int = 0, val pxLetzte: Meldung? = null) {
        val briefe: Int get() = corresp + upload
    }

    fun extrasOf(liste: List<Meldung>, heute: LocalDate): Zusatz {
        val ab = limitOf(heute)
        val ab12 = heute.minusMonths(12).toString()
        val bis = heute.toString()
        val briefe = liste.filter { it.eingang in ab..bis && it.form.uppercase().let { f -> f == "CORRESP" || f == "UPLOAD" } }
        val px = liste.filter { it.eingang in ab12..bis && it.form.uppercase() == "PX14A6G" }
        return Zusatz(
            briefe.count { it.form.uppercase() == "CORRESP" }, briefe.count { it.form.uppercase() == "UPLOAD" },
            briefe.maxByOrNull { it.eingang }, px.size, px.maxByOrNull { it.eingang },
        )
    }

    // One departure, several filings (announcement, later succession): same role and same effective date
    // count once. The first filing is kept, name and successor are added from the later ones.
    internal fun withoutFollowUps(liste: List<Warnzeichen>): List<Warnzeichen> {
        fun keyOf(w: Warnzeichen): String? =
            w.detail?.wirksam?.takeIf { w.art == Art.FUEHRUNG && it.isNotEmpty() }?.let { w.rolle.name + "|" + it }
        val gruppen = liste.filter { keyOf(it) != null }.groupBy { keyOf(it)!! }.filterValues { it.size > 1 }
        if (gruppen.isEmpty()) return liste
        return liste.mapNotNull { w ->
            val g = gruppen[keyOf(w)] ?: return@mapNotNull w
            val erste = g.minBy { it.tag }
            if (w !== erste) return@mapNotNull null
            val d = w.detail!!
            w.copy(detail = d.copy(
                person = d.person.ifEmpty { g.firstNotNullOfOrNull { it.detail?.person?.takeIf { p -> p.isNotEmpty() } }.orEmpty() },
                nachfolge = if (g.any { it.detail?.nachfolge == true }) true else d.nachfolge,
            ))
        }
    }

    fun detailKey(accession: String, art: Art): String = accession + "|" + art.name

    // Classification of a warning sign for counting in the header, the scale and the widget: change of exchange and all-clear
    // on item 3.01 are not warning signs. Unread filings count as reported.
    // [0.88] Routine does not count: bylaw change without a reverse split, S-8, S-3ASR, a few 424B5 of large companies.
    fun countsMetric(w: Warnzeichen): Boolean =
        !(w.art == Art.DELISTING && (w.detail?.unterart == Unterart.WECHSEL || w.detail?.unterart == Unterart.ENTWARNUNG)) &&
            w.art != Art.SATZUNG && w.art != Art.MITARBEITERAKTIEN && w.detail?.routine != true

    // Severe: restatement, delisting notice, bankruptcy, deregistration (Form 15 and 25) and a late report that is missing after 35 days
    fun isSevere(w: Warnzeichen): Boolean = w.art.schwer || w.detail?.ernst == true

    fun countOf(liste: List<Warnzeichen>): Int = liste.count { countsMetric(it) }

    // Severe warning signs (restatement, delisting notice, bankruptcy) without change of exchange and all-clear.
    fun severeCount(liste: List<Warnzeichen>): Int = liste.count { isSevere(it) && countsMetric(it) }

    // ------------------------------------------------------------ Text of a filing

    private val QUOTES = Regex("[\u201C\u201D\u201E\u00AB\u00BB\uFFFD]")
    private val APOSTROPH = Regex("[\u2018\u2019]")

    // Visible text of an 8-K document in one line: without the hidden XBRL data, entities resolved,
    // typographic quotation marks as straight ones.
    fun toPlainText(html: String): String {
        val ohne = html.replace(Regex("(?is)<ix:header>.*?</ix:header>"), " ")
        return InsiderQuellen.htmlToLines(ohne).joinToString(" ")
            .replace(QUOTES, "\"").replace(APOSTROPH, "'").replace(Char(0xA0), ' ').replace(Regex("\\s+"), " ").trim()
    }

    // Text of an item up to the next item or the signature. The heading comes before a capital letter
    // ("Item 5.02 Departure of ..."), references in the text continue in lower case ("Item 5.02 of this Current Report"); without
    // a heading the whole text applies.
    fun sectionOf(text: String, item: String): String {
        val kopf = Regex("(?i)\\bItem\\s+" + Regex.escape(item) + "\\.?(?:\\([a-z]\\))?\\s+(\\S)")
        val start = kopf.findAllSparingly(text).firstOrNull { it.groupValues[1][0].isUpperCase() }?.range?.first ?: return text
        val rest = text.substring(start + 5)
        val ende = Regex("(?i)\\bItem\\s+\\d\\.\\d\\d\\.?(?:\\([a-z]\\))?\\s+(\\S)|\\bSIGNATURES?\\b").findAllSparingly(rest)
            .firstOrNull { it.groupValues[1].isEmpty() || it.groupValues[1][0].isUpperCase() }?.range?.first ?: rest.length
        return text.substring(start, start + 5 + ende)
    }

    // Title of item 5.02 (in variants): contains „Departure“ and is not part of the content.
    internal val TITEL_502 = Regex("(?i)item\\s+5\\.02\\.?\\s+departure of directors or certain officers;.*?compensatory arrangements of certain officers\\.?")

    // ------------------------------------------------------------ Management: CEO or CFO

    internal val CEO = Regex("(?i)chief executive officer|chief executive|\\bceo\\b|principal executive officer")
    internal val CFO = Regex("(?i)chief financial officer|chief financial|\\bcfo\\b|principal financial officer")

    // Departure: resigned, stepped down, retired, dismissed, left. The nouns are listed without
    // „termination“ as a noun, so that severance clauses do not count.
    internal val ABGANG = Regex(
        "(?i)\\b(resign(s|ed|ing|ation)?|step(s|ped|ping)? down|retire(s|d|ment)?|depart(s|ed|ure)?|" +
            "(will|to|has|have|had) (leave|left)|terminated (his|her|\\w+'s) employment|employment (was|has been|had been) terminated|" +
            "(was|were|been|is|are) (terminated|removed|dismissed|fired|ousted|replaced)|ceas(e|ed|es|ing) (to serve|to be|serving)|" +
            "no longer (serve|serving|be|employed)|separat(ed|ion) from the company)\\b",
    )
    internal val RENTE = Regex("(?i)retirement (plan|savings|benefit|account|age)s?")

    // Formula on the term of office in an appointment ("until his or her earlier death, resignation, retirement,
    // disqualification or removal"): names departure words but does not report a departure.
    private val AMTSDAUER = Regex(
        "(?i)\\buntil\\s+(?:(?:his|her|their|his or her|such \\w+'s)\\s+)?(?:(?:earlier|prior)\\s+)?" +
            "(?:death|resignation|retirement|disqualification|removal|incapacity)" +
            "(?:\\s*,?\\s*(?:or\\s+)?(?:death|resignation|retirement|disqualification|removal|incapacity))*",
    )

    // Text of item 5.02 without the heading and without term-of-office formulas.
    internal fun text502(klartext: String): String = sectionOf(klartext, "5.02").replace(TITEL_502, " ").replace(AMTSDAUER, " ")

    // Resignation only from the board seat ("resigned as a Class II director", "resigned from the Board"): no departure from
    // office, even if the sentence introduces the person as CEO or CFO.
    private val NUR_BOARD = Regex(
        "(?i)^\\W*(?:(?:from\\s+)?(?:his|her|their)\\s+(?:position|role|seat)\\s+)?" +
            "(?:as\\s+(?:an?\\s+)?(?:Class\\s+[IV]+\\s+)?(?:director|member of the Board)|from\\s+the\\s+Board)\\b",
    )

    internal fun isBoardOnly(satz: String): Boolean {
        val m = ABGANG.findAll(satz).firstOrNull { RENTE.find(satz, it.range.first)?.range?.first != it.range.first } ?: return false
        val nach = satz.substring(m.range.last + 1)
        return NUR_BOARD.containsMatchIn(nach) && !CEO.containsMatchIn(nach) && !CFO.containsMatchIn(nach)
    }

    // Clauses that name a departure only as a condition (severance, compensation upon termination).
    internal val BEDINGUNG = Regex(
        "(?i)\\b(in the event (of|that)|if (he|she|the|his|her|such|a|any)\\b|should (he|she)\\b|in case of|" +
            "upon (his|her|a|any|the)( \\w+){0,2} (termination|resignation|retirement|departure|death)|following (a|any) (change|termination))",
    )

    private val ABKUERZUNGEN = listOf("Mr.", "Mrs.", "Ms.", "Dr.", "Inc.", "Corp.", "Co.", "Ltd.", "U.S.", "No.", "Jr.", "Sr.", "St.", "Messrs.", "M.D.", "Ph.D.", "L.L.C.", "L.P.")

    fun sentencesOf(text: String, beiSemikolon: Boolean = true): List<String> {
        var s = text
        ABKUERZUNGEN.forEach { a -> s = s.replace(a, a.replace('.', '\u0001')) }
        val aus = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < s.length) {
            val c = s[i]
            // A single capital letter before the period is a name initial ("David L. Calhoun"), not the end of a sentence
            val kuerzel = c == '.' && i >= 1 && s[i - 1].isUpperCase() && (i == 1 || s[i - 2] == ' ')
            if ((c == '.' || (c == ';' && beiSemikolon)) && !kuerzel && (i + 1 == s.length || s[i + 1] == ' ')) {
                aus += s.substring(start, i + 1).replace('\u0001', '.').trim()
                start = i + 1
            }
            i++
        }
        if (start < s.length) aus += s.substring(start).replace('\u0001', '.').trim()
        return aus.filter { it.isNotEmpty() }
    }

    // The unit often follows the role: "Chief Executive Officer of Boeing Defense, Space & Security" or
    // "Chief Executive Officer, Boeing Commercial Airplanes" means the head of a division. The role applies to the company
    // if no unit follows or the unit is the company itself ("of the Company", name of the issuer).
    private val ROLLE_FOLGE = Regex("^\\s*(?:of|at|,)\\s+(?!effective\\b|as of\\b|and\\b|who\\b|but\\b|which\\b|\\d)(?:the\\s+)?([A-Z][^,.;]{1,70})")
    private val FIRMA_WORTE = setOf("company", "corporation", "registrant", "issuer")
    private val NAMENSFUELL = setOf("the", "company", "corporation", "inc", "corp", "co", "ltd", "plc")

    private fun coreOf(name: String): List<String> = Firmenname.wordTokens(name).filter { it !in NAMENSFUELL }

    internal fun roleAppliesToCompany(satz: String, muster: Regex, emittent: String): Boolean {
        val eigen = coreOf(emittent)
        return muster.findAll(satz).any { m ->
            val x = ROLLE_FOLGE.find(satz.substring(m.range.last + 1))?.groupValues?.get(1)?.trim() ?: return@any true
            x.lowercase() in FIRMA_WORTE || (eigen.isNotEmpty() && coreOf(x) == eigen)
        }
    }

    // Offices that a departure sentence names without them ending: "remains CFO" and a temporary dual chief post
    // (Co-CEO). The end of an interim dual post is not a departure of the CEO, the person stays in office (Intel, 2025).
    private val BLEIBT_AMT = Regex(
        "(?i)\\b(?:continu\\w*|remain\\w*)\\b(?:\\s+to\\s+(?:serve|be|hold|act))?(?:\\s+as)?(?:\\s+(?:the|our|its|executive|senior|vice|president|and|evp|evp,))*\\s*" +
            "(?:chief executive officer|chief financial officer|ceo|cfo|principal (?:executive|financial) officer)",
    )
    private val DOPPELSPITZE = Regex("(?i)(?:\\b(?:interim|acting)\\s+)?co-?\\s*(?:chief executive officers?|ceos?)")

    // Sentence without the offices that do not end; the departure itself stays.
    internal fun withoutRetainedRoles(satz: String): String = satz.replace(BLEIBT_AMT, " ").replace(DOPPELSPITZE, " ")

    // Appointment: a sentence about an appointment names the role of the new person, not of a departure.
    internal val ANTRITT = Regex("(?i)\\b(appoint\\w*|elect\\w*|named|succe\\w+|replac\\w+|join\\w*|promot\\w*)\\b")

    // Item 5.02 with paragraph (e) alone is about pay. Departures belong to (b); a departure mentioned in (e) was reported before.
    private val PARAGRAPH_502 = Regex("\\(([b-e])\\)")

    internal fun isPayOnly(item: String): Boolean = PARAGRAPH_502.findAll(item).map { it.groupValues[1] }.toSet() == setOf("e")

    // Role from the text of item 5.02: a sentence with a departure and CEO or CFO of the company names the role with certainty; heads
    // of divisions do not count. If the role appears only in a sentence next to the departure, it is
    // not certain (UNBEKANNT). Without a departure or without a role in the item, neither CEO nor CFO is affected.
    fun parseRole(html: String, emittent: String = ""): Rolle {
        val t = toPlainText(html)
        if (t.isBlank()) return Rolle.UNBEKANNT
        val s = text502(t)
        if (isPayOnly(s)) return Rolle.KEINE
        val liste = sentencesOf(s).map { withoutRetainedRoles(it) }
        var ceo = false
        var cfo = false
        var rolleImSatz = false
        var unsicher = false
        liste.forEachIndexed { i, satz ->
            val abgang = ABGANG.containsMatchIn(satz.replace(RENTE, " ")) && !BEDINGUNG.containsMatchIn(satz) && !isBoardOnly(satz)
            if (!abgang) return@forEachIndexed
            if (CEO.containsMatchIn(satz) || CFO.containsMatchIn(satz)) rolleImSatz = true
            if (roleAppliesToCompany(satz, CEO, emittent)) ceo = true
            if (roleAppliesToCompany(satz, CFO, emittent)) cfo = true
            // The role is in the neighbouring sentence (for instance "Mr. Smith has served as CFO since 2019"), not in an appointment
            if (listOf(i - 1, i + 1).mapNotNull { liste.getOrNull(it) }.any { (CEO.containsMatchIn(it) || CFO.containsMatchIn(it)) && !ANTRITT.containsMatchIn(it) }) unsicher = true
        }
        return when {
            ceo && cfo -> Rolle.CEO_CFO
            ceo -> Rolle.CEO
            cfo -> Rolle.CFO
            unsicher && !rolleImSatz -> Rolle.UNBEKANNT
            else -> Rolle.KEINE
        }
    }

    // ------------------------------------------------------------ Takeovers

    private val MERGER_FORMEN = setOf("425", "DEFM14A", "DEFM14C")

    private fun isOfferForm(form: String): Boolean {
        val f = form.uppercase()
        if (f.endsWith("/A")) return false
        return f.startsWith("SC TO-T") || f.startsWith("SCHEDULE TO-T") || f == "SC 14D9" || f == "SCHEDULE 14D-9"
    }

    private fun isMergerForm(form: String): Boolean = form.uppercase() in MERGER_FORMEN

    // 8-K whose document is to be read: completion (2.01) first, then agreements (1.01) close to merger forms,
    // then 1.01 without credit items (2.03, 3.02). 1.01 with 2.03 alone is usually a credit agreement and stays unread.
    fun dealCandidates(liste: List<Meldung>, heute: LocalDate, schon: Set<String>, hoechstens: Int): List<Meldung> {
        val ab = limitOf(heute)
        val formTage = liste.filter { it.eingang >= ab && (isMergerForm(it.form) || isOfferForm(it.form) || it.form.uppercase().startsWith("SC14D9C")) }
            .mapNotNull { runCatching { LocalDate.parse(it.eingang) }.getOrNull() }
        fun closeTo(tag: String): Boolean {
            val d = runCatching { LocalDate.parse(tag) }.getOrNull() ?: return false
            return formTage.any { kotlin.math.abs(it.toEpochDay() - d.toEpochDay()) <= 10 }
        }
        fun rankOf(m: Meldung): Int = when {
            "2.01" in m.items -> 0
            "1.01" in m.items && closeTo(m.eingang) -> 1
            "1.01" in m.items && "2.03" !in m.items && "3.02" !in m.items -> 2
            else -> -1
        }
        return liste.filter { it.form == "8-K" && it.eingang >= ab && it.accession !in schon && rankOf(it) >= 0 }
            .sortedWith(compareBy<Meldung> { rankOf(it) }.thenByDescending { it.eingang }).take(hoechstens)
    }

    // Agreement: the text names a merger, purchase or tender offer agreement. Credit agreements mention „acquisitions“
    // only as a permitted purpose and do not have these terms.
    private val VEREINBARUNG = Regex(
        "(?i)agreement and plan of merger|merger agreement|plan of merger|agreement and plan of reorganization|business combination agreement|" +
            "\\b(stock|share|equity|asset|membership interest|unit)s? purchase agreement|transaction agreement|tender offer|offer to purchase|" +
            "to be acquired by|will merge with|merge with and into|\\bmerger sub\\b",
    )

    private val KERN = Regex(
        "(?i)\\b(merger|acquisition|acquire[sd]?|tender offer|the offer|offer consideration|business combination|transaction agreement|purchase agreement|purchaser)\\b",
    )

    // Price per share: only a single dollar amount with „per share“ or „in cash“ after phrases such as „right to receive“
    // or „in exchange for“. With several amounts or contingent extra rights (CVR) there is no price.
    private val PREIS = Regex(
        "(?i)(?:right to receive|in exchange for|for|price of|consideration of|receive|payable)\\s+\\$\\s?(\\d{1,4}(?:,\\d{3})*(?:\\.\\d{1,4})?)\\s*(?:per\\s+(?:common\\s+|ordinary\\s+)?(?:share|ads)\\b|in cash)",
    )

    fun parseDealPrice(abschnitt: String): Double? {
        if (Regex("(?i)contingent value right|\\bCVRs?\\b").containsMatchIn(abschnitt)) return null
        val betraege = PREIS.findAllSparingly(abschnitt).mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }.filter { it > 0 }.toSet()
        return betraege.singleOrNull()
    }

    // Party with description and short name in parentheses: „Hewlett Packard Enterprise Company, a Delaware corporation
    // („HPE“ or „Parent“)“. The description may contain a parenthesis („( Aktieselskab )“).
    private val PARTEI = Regex(
        "([A-Z][\\w&.'\\-/]*(?: (?:[A-Z0-9&][\\w&.'\\-/]*|of|and|de|van|von|the|for))*(?:,\\s+(?:Inc|LLC|L\\.L\\.C|Ltd|Corp|Co|LP|L\\.P|LLP)\\.?)?),\\s+(?:a|an)\\s+" +
            "((?:[^()]|\\([^()]{0,40}\\)){3,220}?)" +
            "\\(\\s*(?:the\\s+)?\"\\s*([A-Za-z][A-Za-z ]{1,30}?)\\s*\"\\s*(?:or\\s+(?:the\\s+)?\"\\s*([A-Za-z][A-Za-z ]{1,30}?)\\s*\"\\s*)?\\)",
    )
    private val HAUPT_ROLLEN = setOf("parent", "buyer", "acquirer", "acquiror", "acquiring company", "seller", "target")

    // Counterparty of the deal: the party with the role Parent, Buyer, Acquirer, Seller or Target that is not the
    // issuer itself. Only if there is exactly one such party; otherwise null.
    fun parseCounterparty(abschnitt: String, emittent: String): String? {
        val eigen = Firmenname.wordTokens(emittent)
        val namen = PARTEI.findAllSparingly(abschnitt).mapNotNull { m ->
            val roh = m.groupValues[1].trim().trimEnd(',', '.', ' ').let { if (it.endsWith(" Inc") || it.endsWith(" Corp") || it.endsWith(" Co")) "$it." else it }
            val rollen = listOf(m.groupValues[3], m.groupValues[4]).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            if (rollen.none { it in HAUPT_ROLLEN }) return@mapNotNull null
            if (roh.length < 3 || roh.length > 60 || roh.first().isLowerCase() || roh.startsWith("The ")) return@mapNotNull null
            val w = Firmenname.wordTokens(roh)
            if (w.isEmpty() || (eigen.isNotEmpty() && (w == eigen || (w.size >= 2 && eigen.take(w.size) == w) || (eigen.size >= 2 && w.take(eigen.size) == eigen)))) return@mapNotNull null
            roh
        }.toSet()
        return namen.singleOrNull()
    }

    private val KOPFZEILE_201 = Regex("(?i)item\\s+2\\.01\\s+completion of acquisition or disposition of assets\\.?")

    // Details of an 8-K document. item: 1.01 (agreement) or 2.01 (completion). On completion, any text with
    // terms of a purchase or merger counts; the header line of the item always names „Acquisition“ and is removed.
    fun parseDeal(html: String, item: String, emittent: String): DealDoc {
        val t = toPlainText(html)
        val s = sectionOf(t, item)
        val ohneKopf = s.replace(KOPFZEILE_201, " ")
        val vereinbarung = item == "1.01" && VEREINBARUNG.containsMatchIn(s)
        val abschluss = item == "2.01" && (KERN.containsMatchIn(ohneKopf) || VEREINBARUNG.containsMatchIn(ohneKopf))
        if (!vereinbarung && !abschluss) return DealDoc(false, false, null, null)
        return DealDoc(vereinbarung, abschluss, parseCounterparty(s, emittent), parseDealPrice(s))
    }

    // Transactions of the last 24 months, newest first. docs contains the 8-K that were read (accession to details). Forms
    // and filings of one deal are at most 150 days apart and form one transaction with a common
    // counterparty and common price, each type at most once (the first).
    fun dealProceedings(liste: List<Meldung>, docs: Map<String, DealDoc>, heute: LocalDate): List<Vorgang> {
        val ab = limitOf(heute)
        class Roh(val art: VorgangsArt, val ausDoc: Boolean, val m: Meldung, val doc: DealDoc?)
        val roh = ArrayList<Roh>()
        for (m in liste) {
            if (m.eingang < ab) continue
            when {
                m.form == "8-K" -> {
                    val d = docs[m.accession] ?: continue
                    if ("2.01" in m.items && d.abschluss) roh += Roh(VorgangsArt.ABGESCHLOSSEN, true, m, d)
                    else if ("1.01" in m.items && d.vereinbarung) roh += Roh(VorgangsArt.ANGEKUENDIGT, true, m, d)
                }
                isMergerForm(m.form) -> roh += Roh(VorgangsArt.ANGEKUENDIGT, false, m, null)
                isOfferForm(m.form) -> roh += Roh(VorgangsArt.ANGEBOT, false, m, null)
            }
        }
        val sortiert = roh.sortedBy { it.m.eingang }
        val gruppen = ArrayList<MutableList<Roh>>()
        var letzter: LocalDate? = null
        for (r in sortiert) {
            val d = runCatching { LocalDate.parse(r.m.eingang) }.getOrNull() ?: continue
            if (letzter == null || d.toEpochDay() - letzter.toEpochDay() > 150) gruppen.add(ArrayList())
            gruppen.last().add(r)
            letzter = d
        }
        val aus = ArrayList<Vorgang>()
        gruppen.forEachIndexed { nr, g ->
            val info = g.firstOrNull { it.doc != null && (it.doc.gegenseite != null || it.doc.preis != null) }?.doc
            fun firstOne(art: VorgangsArt): Roh? =
                if (art == VorgangsArt.ANGEKUENDIGT) g.firstOrNull { it.art == art && it.ausDoc } ?: g.firstOrNull { it.art == art }
                else g.firstOrNull { it.art == art }
            for (art in VorgangsArt.entries) {
                val r = firstOne(art) ?: continue
                // A merger form after the offer is no longer an announcement
                if (art == VorgangsArt.ANGEKUENDIGT && !r.ausDoc && (firstOne(VorgangsArt.ANGEBOT)?.m?.eingang ?: "9999") < r.m.eingang) continue
                val d = r.doc?.takeIf { it.gegenseite != null || it.preis != null } ?: info
                aus += Vorgang(art, r.m.eingang, d?.gegenseite, d?.preis, r.m.accession, r.m.datei, nr)
            }
        }
        return aus.sortedWith(compareByDescending<Vorgang> { it.tag }.thenByDescending { it.art.ordinal })
    }

    // ------------------------------------------------------------ Insiders and price

    data class Davor(val verkaeufer: Int, val summe: Double)

    // Insider sales in the 60 days up to the filing date: number of persons and total in dollars; null without a sale.
    fun insiderActivityBefore(geschaefte: List<SecInsider.Geschaeft>, symbol: String, tag: String): Davor? {
        val ende = runCatching { LocalDate.parse(tag) }.getOrNull() ?: return null
        val von = ende.minusDays(VORLAUF_TAGE.toLong()).toString()
        val v = geschaefte.filter { !it.kauf && it.wert > 0 && it.k.equals(symbol, true) && it.d >= von && it.d <= tag }
        if (v.isEmpty()) return null
        return Davor(v.map { it.person.trim().lowercase() }.distinct().size, v.sumOf { it.wert })
    }

    // Price move in percent from the previous day's close: on the filing date (or the first trading day after it) and five
    // trading days after that. Each value null without a price.
    data class Reaktion(val tag0: Double, val tag5: Double?)

    fun marketReaction(kerzen: List<Candle>, tag: String): Reaktion? {
        val tagD = runCatching { LocalDate.parse(tag) }.getOrNull() ?: return null
        val soll = tagD.toEpochDay()
        val tage = kerzen.map { Math.floorDiv(it.t, 86_400_000L) }
        val i = tage.indexOfFirst { it >= soll }
        if (i < 1 || tage[i] - soll > 4) return null
        val vor = kerzen[i - 1].close
        if (vor <= 0) return null
        val t0 = (kerzen[i].close / vor - 1) * 100
        val t5 = kerzen.getOrNull(i + 5)?.let { (it.close / vor - 1) * 100 }
        return Reaktion(t0, t5)
    }
}
