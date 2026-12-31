package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.pow

// Owners and rights, calculation part: cover page of an annual or quarterly report (Inline XBRL) on share classes, indications from
// the text of the documents, Schedule 13D/13G (XML), merging with the maintained bundle and the rights per share class.
// Pure functions; what has not been read reliably remains null.
object StrukturRegeln {

    // ------------------------------------------------------------ Cover page

    class Titel(val ctx: String, val titel: String, val kuerzel: String, val boerse: String)

    // klasse: letter of the share class (A, B ...), empty without a class axis; stueck already converted with scale
    class Anzahl(val klasse: String, val stueck: Double)

    class Deckblatt(val titel: List<Titel>, val anzahl: List<Anzahl>)

    private val KONTEXT = Regex("(?s)<xbrli:context\\s+id=\"([^\"]+)\"[^>]*>(.*?)</xbrli:context>")
    private val GLIED = Regex("explicitMember[^>]*dimension=\"([^\"]+)\"[^>]*>\\s*([^<\\s]+)\\s*<")
    private val NONNUM = Regex("(?s)<ix:nonNumeric\\b([^>]*)>(.*?)</ix:nonNumeric>")
    private val NONFRAC = Regex("(?s)<ix:nonFraction\\b([^>]*)>(.*?)</ix:nonFraction>")
    private val TAG = Regex("(?s)<[^>]*>")
    private val KLASSE_GLIED = Regex("Class([A-Z])(?![a-z])")
    private val KLASSE_TITEL = Regex("(?i)\\bclass\\s*([A-Z])\\b")

    private fun attr(a: String, n: String): String? = Regex("\\b$n=\"([^\"]*)\"").find(a)?.groupValues?.get(1)

    private fun toPlainText(s: String): String = Zahlenmitteilung.entitiesOf(s.replace(TAG, " ")).replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim()

    private fun numberFrom(text: String, format: String?, scale: Int): Double? {
        val f = format.orEmpty().lowercase()
        if (f.contains("zerodash") || f.contains("fixed-zero")) return 0.0
        val t = text.replace(Regex("[^0-9.,]"), "")
        if (t.isEmpty()) return null
        val norm = if (f.contains("comma-decimal")) t.replace(".", "").replace(',', '.') else t.replace(",", "")
        return norm.toDoubleOrNull()?.times(10.0.pow(scale))
    }

    // Titles of the securities and share counts per class from the beginning of the main document (cover page, Inline XBRL).
    fun coverPage(html: String): Deckblatt {
        // Context: ID to class (letter from the member name of the class axis, otherwise empty)
        val klasseJeKontext = HashMap<String, String>()
        for (m in KONTEXT.findAllSparingly(html)) {
            val glieder = GLIED.findAll(m.groupValues[2]).map { it.groupValues[1] to it.groupValues[2] }.toList()
            val klasse = glieder.firstOrNull { it.first.contains("ClassOfStock", true) }
            klasseJeKontext[m.groupValues[1]] = if (klasse == null) "" else KLASSE_GLIED.find(klasse.second)?.groupValues?.get(1) ?: ("#" + klasse.second.substringAfter(':'))
        }
        val titel = LinkedHashMap<String, String>()
        val kuerzel = HashMap<String, String>()
        val boerse = HashMap<String, String>()
        for (m in NONNUM.findAllSparingly(html)) {
            val name = attr(m.groupValues[1], "name") ?: continue
            val ctx = attr(m.groupValues[1], "contextRef") ?: continue
            val t = toPlainText(m.groupValues[2])
            when (name) {
                "dei:Security12bTitle" -> titel.putIfAbsent(ctx, t)
                "dei:TradingSymbol" -> kuerzel.putIfAbsent(ctx, t)
                "dei:SecurityExchangeName" -> boerse.putIfAbsent(ctx, t)
            }
        }
        val anzahl = ArrayList<Anzahl>()
        for (m in NONFRAC.findAllSparingly(html)) {
            val a = m.groupValues[1]
            if (attr(a, "name") != "dei:EntityCommonStockSharesOutstanding") continue
            val ctx = attr(a, "contextRef") ?: continue
            val v = numberFrom(toPlainText(m.groupValues[2]), attr(a, "format"), attr(a, "scale")?.toIntOrNull() ?: 0) ?: continue
            anzahl += Anzahl(klasseJeKontext[ctx].orEmpty(), v)
        }
        return Deckblatt(titel.map { (c, t) -> Titel(c, t, kuerzel[c].orEmpty(), boerse[c].orEmpty()) }, anzahl.distinctBy { it.klasse to it.stueck })
    }

    private val KEINE_AKTIE = Regex("(?i)\\bnotes?\\b|debentures?|bonds?|warrants?|\\bunits?\\b|preferred|\\brights?\\b|subordinated|convertible|\\bdue\\s+20")
    private val ADS_TITEL = Regex("(?i)american depositary|\\bADSs?\\b")
    private val ADS_VERHAELTNIS = Regex("(?i)each\\s+(?:ADS\\s+)?representing\\s+(\\d+(?:\\.\\d+)?|one|two|three|four|five|six|eight|ten|twelve|a)\\b")
    private val ZAHLWORT = mapOf("one" to 1.0, "a" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0, "eight" to 8.0, "ten" to 10.0, "twelve" to 12.0)

    // Par value suffix in the title of the share class („, $0.00001 par value per share“, „, par value $0.01“, „, no par value“), only for the display
    private val ZUSATZ_OHNE_NENNWERT = Regex("(?i)\\s*,?\\s*\\(?\\s*(?:no|without)\\s+(?:stated\\s+)?par\\s+value(?:\\s+per\\s+share)?\\s*\\)?")
    private val ZUSATZ_NENNWERT = Regex(
        "(?i)\\s*,?\\s*\\(?\\s*(?:(?:par|nominal|stated)\\s+value\\s*(?:of\\s*)?(?:US\\\$|[A-Z]{3}\\s*|[\$€£]\\s*)?\\d(?:[\\d.,]*\\d)?(?:\\s*(?:per\\s+share|each))?" +
            "|(?:US\\\$|[A-Z]{3}\\s*|[\$€£]\\s*)?\\d(?:[\\d.,]*\\d)?\\s*(?:par|nominal|stated)\\s+value(?:\\s+(?:per\\s+share|each))?)\\s*\\)?",
    )

    // Name of the share class for the display: without par value suffix („Common Stock, $0.00001 par value per share“ becomes „Common Stock“)
    fun displayHeadline(titel: String): String {
        val kurz = titel.replace(ZUSATZ_OHNE_NENNWERT, "").replace(ZUSATZ_NENNWERT, "").trim().trimEnd(',', ' ')
        return kurz.ifBlank { titel }
    }

    fun isShareClassTitle(titel: String): Boolean = !KEINE_AKTIE.containsMatchIn(titel) || ADS_TITEL.containsMatchIn(titel) && !Regex("(?i)preferred").containsMatchIn(titel)

    // Share classes from the cover page. A single share class without indications of special voting rights has one vote per share
    // (normal case); with several classes the number of votes remains open (not checked).
    fun shareClasses(d: Deckblatt, hinweise: Set<String>): List<Struktur.Gattung> {
        val aktien = d.titel.filter { isShareClassTitle(it.titel) }
        val aus = ArrayList<Struktur.Gattung>()
        aktien.forEachIndexed { i, t ->
            val ads = ADS_TITEL.containsMatchIn(t.titel)
            val klasse = KLASSE_TITEL.find(t.titel)?.groupValues?.get(1)?.uppercase()
            val id = if (ads) "ADS" else klasse ?: "S$i"
            val verhaeltnis = if (ads) ADS_VERHAELTNIS.find(t.titel)?.let { m -> m.groupValues[1].toDoubleOrNull() ?: ZAHLWORT[m.groupValues[1].lowercase()] } else null
            if (aus.none { it.id == id }) aus += Struktur.Gattung(
                id = id, titel = displayHeadline(t.titel), kuerzel = t.kuerzel, symbole = listOfNotNull(t.kuerzel.ifBlank { null }),
                art = if (ads) Struktur.GArt.ADS else Struktur.GArt.STAMM, wirtschaftlich = !ads, ads = verhaeltnis,
            )
        }
        val ohneAds = aus.filter { it.art != Struktur.GArt.ADS }
        // Share counts: per class, without class for exactly one share class
        val mitZahl = ArrayList(aus)
        for (a in d.anzahl) {
            val i = mitZahl.indexOfFirst { it.id == a.klasse }
            when {
                i >= 0 && mitZahl[i].aktien == null -> mitZahl[i] = mitZahl[i].copy(aktien = a.stueck)
                a.klasse.isEmpty() && ohneAds.size == 1 -> {
                    val j = mitZahl.indexOfFirst { it.id == ohneAds[0].id }
                    if (mitZahl[j].aktien == null) mitZahl[j] = mitZahl[j].copy(aktien = a.stueck)
                }
                a.klasse.isEmpty() && ohneAds.isEmpty() && mitZahl.none { it.id == "S" } ->
                    mitZahl += Struktur.Gattung(id = "S", titel = "", aktien = a.stueck, boerse = false)
                a.klasse.isNotEmpty() && i < 0 && !a.klasse.startsWith("#") ->
                    mitZahl += Struktur.Gattung(id = a.klasse, titel = "Class ${a.klasse}", aktien = a.stueck, boerse = false)
                a.klasse.startsWith("#") && i < 0 && ohneAds.size == 1 && ohneAds[0].aktien == null -> {
                    val j = mitZahl.indexOfFirst { it.id == ohneAds[0].id }
                    mitZahl[j] = mitZahl[j].copy(aktien = a.stueck)
                }
            }
        }
        // One vote per share only applies if the standard sentence on voting rights has been read in the document
        val einzeln = mitZahl.count { it.art != Struktur.GArt.ADS } == 1 && Struktur.Flag.EINE_STIMME in hinweise &&
            Struktur.Flag.MEHRSTIMMEN !in hinweise && Struktur.Flag.OHNE_STIMME !in hinweise && Struktur.Flag.GOLDEN !in hinweise
        val basis = mitZahl.firstOrNull { it.art != Struktur.GArt.ADS }?.id
        return mitZahl.map { g ->
            when {
                g.art == Struktur.GArt.ADS -> g.copy(basis = basis.takeIf { mitZahl.count { x -> x.art != Struktur.GArt.ADS } == 1 })
                einzeln -> g.copy(stimmen = 1.0)
                else -> g
            }
        }
    }

    // ------------------------------------------------------------ Indications from the text

    private val H_MEHR = Regex("(?i)\\b(?:two|three|four|five|ten|twenty|fifty|\\d{2,3})\\s+votes?\\s+per\\s+share|super-?voting|multiple[- ]votes?|\\bten\\s+votes\\b")
    private val H_OHNE = Regex("(?i)non-?voting|no\\s+voting\\s+rights|without\\s+voting\\s+rights")
    private val H_GOLD = Regex("(?i)golden\\s+share|special\\s+share")
    private val H_VIE = Regex("(?i)variable\\s+interest\\s+entit")
    private val H_EINE = Regex("(?i)entitled\\s+to\\s+(?:one|1)\\s+vote|(?:one|1)\\s+vote\\s+per\\s+(?:share|ordinary\\s+share|common\\s+share)|each\\s+(?:share|ordinary\\s+share|common\\s+share)[^.]{0,80}?\\bone\\s+vote\\b")
    private val H_ADR = Regex("(?i)american\\s+depositary")

    // No indication of a class without votes: „voting and non-voting stock held by non-affiliates“ (market value on the cover page),
    // terms of employee plans („no voting rights with respect to the Restricted Stock Units“) and preferred stock
    // that is authorised but not issued.
    private val O_VORAN = Regex("(?i)\\bvoting\\s+(?:and|or|and/or)\\s*$")
    private val O_PLAN = Regex("(?i)restricted\\s+stock\\s+units?|\\bRSUs?\\b|\\bawards?\\b|stock\\s+options?|equity\\s+(?:incentive\\s+)?plan|dividend\\s+equivalent|\\bparticipants?\\b|non-employee\\s+director")
    private val O_VORZUG = Regex("(?i)preferred")
    private val O_LEER = Regex("(?i)\\bauthori[sz]ed\\b|\\bnone\\b|\\bno\\s+shares\\b|not\\s+(?:been\\s+)?issued|\\bblank\\s+check\\b")

    private fun isNonVoting(text: String): Boolean = H_OHNE.findAllSparingly(text).any { m ->
        val davor = toPlainText(text.substring(maxOf(0, m.range.first - 400), m.range.first))
        val danach = toPlainText(text.substring(m.range.last + 1, minOf(text.length, m.range.last + 401)))
        if (O_VORAN.containsMatchIn(davor)) return@any false
        val satz = davor.substringAfterLast(". ") + " " + toPlainText(m.value) + " " + danach.substringBefore(". ")
        !(O_PLAN.containsMatchIn(satz) || O_VORZUG.containsMatchIn(satz) && O_LEER.containsMatchIn(satz))
    }

    // Keywords as an indication (never as a number)
    fun structureClues(text: String): Set<String> {
        val s = LinkedHashSet<String>()
        if (H_MEHR.containsMatchIn(text)) s += Struktur.Flag.MEHRSTIMMEN
        if (isNonVoting(text)) s += Struktur.Flag.OHNE_STIMME
        if (H_GOLD.containsMatchIn(text)) s += Struktur.Flag.GOLDEN
        if (H_VIE.containsMatchIn(text)) s += Struktur.Flag.VIE
        if (H_ADR.containsMatchIn(text)) s += Struktur.Flag.ADR
        if (H_EINE.containsMatchIn(text)) s += Struktur.Flag.EINE_STIMME
        return s
    }

    // ------------------------------------------------------------ Holders

    private val FONDS = Regex("(?i)vanguard|blackrock|state street|fidelity|\\bFMR\\b|t\\.? rowe|capital (group|world|research)|geode|invesco|wellington|norges|amundi|\\bubs\\b|morgan stanley|jpmorgan|j\\.p\\. morgan|dimensional|northern trust|\\bfunds?\\b|pensionsfonds|\\bfonds\\b|asset management|investment")
    private val STIFTUNG = Regex("(?i)\\btrust\\b|foundation|stiftung|\\bfonds\\b.*stiftung")
    private val STIFTUNG_KERN = Regex("(?i)foundation|stiftung")
    private val STAAT = Regex("(?i)government|ministry|\\bstate of\\b|republic|sovereign|kingdom|\\bstate\\b.*\\bfund\\b|staatlich\\w*\\s+pensionsfonds|staatsfonds|\\bland\\b|freistaat")

    fun holderType(name: String, gesellschaft: Boolean): String = when {
        STAAT.containsMatchIn(name) -> Struktur.Art.STAAT
        FONDS.containsMatchIn(name) && !STIFTUNG_KERN.containsMatchIn(name) -> Struktur.Art.FONDS
        STIFTUNG.containsMatchIn(name) -> Struktur.Art.STIFTUNG
        gesellschaft -> Struktur.Art.HOLDING
        else -> Struktur.Art.PERSON
    }

    // Holders from the "Security Ownership" table (DEF 14A, 20-F): percent of votes, if the table names only these
    fun holdersFromTable(e: IpoProspekt.Eigner, beleg: Int): List<Struktur.Halter> {
        val aus = ArrayList<Struktur.Halter>()
        e.halter.forEach { h ->
            aus += Struktur.Halter(
                name = h.name, art = holderType(h.name, h.gesellschaft),
                kapital = if (e.stimmrechte) null else h.anteil, stimmen = if (e.stimmrechte) h.anteil else null, beleg = beleg,
            )
        }
        e.gruppe?.let { g ->
            aus += Struktur.Halter(
                name = "", art = Struktur.Art.GRUPPE, kapital = if (e.stimmrechte) null else g, stimmen = if (e.stimmrechte) g else null, beleg = beleg,
            )
        }
        return aus
    }

    private val KLASSE_SPALTE = Regex("(?i)\\bclass\\s*([A-Z])\\b")

    // Holders from a table with columns per class and a voting column: percent per class (klassen), percent of total votes
    // (stimmen) and, where a "gesamt" (total) column occurs, percent of all shares (kapital). null if no column is recognisable
    // (then the reader with one percent column, holdersFromTable, applies).
    fun holdersFromColumns(zeilen: List<IpoProspekt.SpaltenZeile>, gattungen: List<Struktur.Gattung>, beleg: Int): List<Struktur.Halter>? {
        val ids = gattungen.map { it.id }.toSet()
        class Art(val stimmen: Boolean, val klasse: String?, val kapital: Boolean)
        fun kindFor(kopf: String): Art? = when {
            kopf.contains("voting") -> Art(true, null, false)
            KLASSE_SPALTE.find(kopf) != null -> KLASSE_SPALTE.find(kopf)!!.groupValues[1].uppercase().let { id -> if (ids.isEmpty() || id in ids) Art(false, id, false) else null }
            kopf.contains("total") -> Art(false, null, true)
            else -> null
        }
        var erkannt = false
        val aus = zeilen.map { z ->
            var stimmen: Double? = null
            var kapital: Double? = null
            val klassen = LinkedHashMap<String, Double>()
            for ((kopf, p) in z.spalten) {
                val a = kindFor(kopf) ?: continue
                erkannt = true
                when {
                    a.stimmen -> if (stimmen == null) stimmen = p
                    a.klasse != null -> klassen.putIfAbsent(a.klasse, p)
                    a.kapital -> if (kapital == null) kapital = p
                }
            }
            val einzeln = klassen.size == 1
            Struktur.Halter(
                name = z.name, art = if (z.gruppe) Struktur.Art.GRUPPE else holderType(z.name, z.gesellschaft), kapital = kapital, stimmen = stimmen,
                gattung = if (einzeln) klassen.keys.first() else null, klasse = if (einzeln) klassen.values.first() else null,
                klassen = if (einzeln) emptyMap() else klassen, beleg = beleg,
            )
        }
        return aus.takeIf { erkannt }
    }

    class Meldung13(
        val name: String,
        val prozent: Double,
        val titel: String,
        val ereignis: String = "",
        val zweck: String = "",
        val issuerCik: String = "",
        val issuerName: String = "",
    )

    private fun fieldOf(x: String, vararg tags: String): String? {
        for (t in tags) Regex("<(?:\\w+:)?$t>\\s*([^<]*?)\\s*</(?:\\w+:)?$t>").find(x)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { return it }
        return null
    }

    private fun text(s: String) = s.replace("&amp;", "&").replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").trim()

    // Schedule 13G/13D (XML): name of the first reporting person and its share of the class; null if nothing is readable or share is zero
    fun parseSchedule13(xml: String): Meldung13? {
        val name = fieldOf(xml, "reportingPersonName")?.let { text(it) } ?: return null
        val p = fieldOf(xml, "classPercent", "percentOfClass")?.replace(",", ".")?.toDoubleOrNull() ?: return null
        if (p <= 0.0 || p > 100.0) return null
        val datum = fieldOf(xml, "dateOfEvent")?.let { d ->
            Regex("^(\\d{2})/(\\d{2})/(\\d{4})$").find(d)?.let { "${it.groupValues[3]}-${it.groupValues[1]}-${it.groupValues[2]}" }
        }.orEmpty()
        val issuerCik = fieldOf(xml, "issuerCik")?.trim().orEmpty()
        val issuerName = fieldOf(xml, "issuerName")?.let { text(it) }.orEmpty()
        return Meldung13(name, p, fieldOf(xml, "securitiesClassTitle")?.let { text(it) }.orEmpty(), datum, fieldOf(xml, "transactionPurpose")?.let { text(it) }.orEmpty(), issuerCik, issuerName)
    }

    // Checks whether the 13G/13D filing concerns the target company as issuer (and not another firm from the company's own ownership filing)
    fun isSchedule13Match(mel: Meldung13, zielCik: String): Boolean {
        val z = zielCik.trimStart('0')
        val ic = mel.issuerCik.trimStart('0')
        return ic.isBlank() || z.isBlank() || ic == z
    }

    // Hits of the search for 13D/13G: accession number (with dashes), name of the filer, filing date; per filer the newest
    class Treffer13(val adsh: String, val melder: String, val cik: String, val tag: String)

    fun schedule13Hits(suchJson: String, ziel: String, alle: Boolean = false): List<Treffer13> = runCatching {
        val hits = kotlinx.serialization.json.Json.parseToJsonElement(suchJson) as kotlinx.serialization.json.JsonObject
        val liste = ((hits["hits"] as kotlinx.serialization.json.JsonObject)["hits"] as kotlinx.serialization.json.JsonArray)
        val aus = LinkedHashMap<String, Treffer13>()
        for (h in liste) {
            val q = (h as kotlinx.serialization.json.JsonObject)["_source"] as? kotlinx.serialization.json.JsonObject ?: continue
            val ciks = (q["ciks"] as? kotlinx.serialization.json.JsonArray).orEmpty().map { (it as kotlinx.serialization.json.JsonPrimitive).content.trimStart('0') }
            val namen = (q["display_names"] as? kotlinx.serialization.json.JsonArray).orEmpty().map { (it as kotlinx.serialization.json.JsonPrimitive).content }
            val adsh = (q["adsh"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: continue
            val tag = (q["file_date"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            val z = ziel.trimStart('0')
            val i = ciks.indexOfFirst { it != z }
            if (i < 0) continue
            val altName = namen.getOrNull(i).orEmpty().replace(Regex("\\s*\\(CIK\\s*\\d+\\)\\s*$"), "").replace(Regex("\\s{2,}\\([A-Z0-9][A-Z0-9, .\\-]*\\)\\s*$"), "").trim()
            val schluessel = if (alle) adsh else ciks[i]
            val alt = aus[schluessel]
            if (alt == null || tag > alt.tag) aus[schluessel] = Treffer13(adsh, app.tryfolio.market.Edgar13f.isReadable(altName), ciks[i], tag)
        }
        aus.values.sortedByDescending { it.tag }
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------ Merging

    private fun norm(s: String) = s.uppercase().replace(Regex("[^A-Z0-9]"), "")

    // Does the ticker or ISIN of a maintained entry match the symbol and ISIN of the page? Exchange suffix (.DE) does not count,
    // class suffix (BRK-B, BRK.B) stays equal.
    fun fitsTo(s: Struktur.Sonderfall, symbol: String, isin: String, cik: String): Boolean {
        val n = norm(symbol)
        if (isin.isNotBlank() && s.isins.any { it.equals(isin, true) }) return true
        if (cik.isNotBlank() && s.ciks.any { it.trimStart('0') == cik.trimStart('0') }) return true
        return s.symbole.any { norm(it) == n }
    }

    fun curatedCase(b: Struktur.Buendel?, symbol: String, isin: String, cik: String): Struktur.Sonderfall? =
        b?.eintraege?.firstOrNull { fitsTo(it, symbol, isin, cik) }

    // Today (YYYY-MM-DD) after expiry?
    fun isExpired(ablauf: String, heute: String): Boolean = ablauf.isNotBlank() && heute > ablauf

    // Maintained entry as the basis; share counts and indications from the fetches fill gaps. Holders from the bundle take precedence.
    fun joinTogether(g: Struktur.Sonderfall?, auto: Struktur.Ergebnis?, heute: String): Struktur.Ergebnis? {
        if (g == null) return auto
        val e = g.eintrag
        val autoG = auto?.gattungen.orEmpty()
        val gattungen = e.gattungen.map { x ->
            val a = autoG.firstOrNull { it.id == x.id }
            x.copy(aktien = x.aktien ?: a?.aktien, kuerzel = x.kuerzel.ifBlank { a?.kuerzel.orEmpty() })
        }.ifEmpty { autoG }
        // Sources of the fetch after those of the bundle, their references shift by that count
        val versatz = e.belege.size
        val belege = e.belege + auto?.belege.orEmpty()
        fun v(i: Int) = if (i < 0) i else i + versatz
        val autoHalter = auto?.halter.orEmpty().map { it.copy(beleg = v(it.beleg)) }
        // Activists from 13D are included even with maintained holders
        val dazu = autoHalter.filter { h -> h.aktivist && e.halter.none { it.name.equals(h.name, true) } }
        val halter = if (e.halter.isEmpty()) autoHalter else e.halter + dazu
        return e.copy(
            firma = e.firma.ifBlank { auto?.firma.orEmpty() }, gattungen = gattungen, halter = halter, belege = belege,
            flags = (e.flags + auto?.flags.orEmpty()).distinct(), mutter = e.mutter.ifBlank { auto?.mutter.orEmpty() },
            stand = g.stand, gepflegt = true, veraltet = isExpired(g.ablauf, heute),
            versammlungen = e.versammlungen.ifEmpty { auto?.versammlungen.orEmpty().map { it.copy(beleg = v(it.beleg)) } },
            aktivisten = e.aktivisten.ifEmpty {
                auto?.aktivisten.orEmpty().map { a -> a.copy(aktuell = a.aktuell.copy(beleg = v(a.aktuell.beleg)), verlauf = a.verlauf.map { it.copy(beleg = v(it.beleg)) }) }
            },
            geprueft = (listOf("BUENDEL") + auto?.geprueft.orEmpty()).distinct(),
        )
    }

    // ------------------------------------------------------------ Calculating shares

    // Shares per class: capital (only classes with a claim, by economic weight) and votes. Null if the share count
    // or votes of any participating class are missing and no fixed value is maintained.
    class Verteilung(val kapital: Map<String, Double?>, val stimmen: Map<String, Double?>)

    fun distributionOf(gs: List<Struktur.Gattung>): Verteilung {
        val echte = gs.filter { it.art != Struktur.GArt.ADS }
        val kapGattungen = echte.filter { it.wirtschaftlich }
        val kapOk = kapGattungen.isNotEmpty() && kapGattungen.all { it.aktien != null }
        val kapSumme = if (kapOk) kapGattungen.sumOf { (it.aktien ?: 0.0) * it.gewicht } else 0.0
        val kapital = echte.associate { g ->
            g.id to (g.kapitalAnteil ?: when {
                !g.wirtschaftlich -> 0.0
                kapOk && kapSumme > 0 -> (g.aktien ?: 0.0) * g.gewicht * 100.0 / kapSumme
                else -> null
            })
        }
        val festSumme = echte.mapNotNull { it.stimmenAnteil }.sum()
        val offen = echte.filter { it.stimmenAnteil == null }
        // Classes without votes need no share count
        val stimmenOk = offen.all { it.stimmen == 0.0 || (it.aktien != null && it.stimmen != null) }
        val summe = offen.sumOf { (it.aktien ?: 0.0) * (it.stimmen ?: 0.0) }
        val stimmen = echte.associate { g ->
            g.id to (g.stimmenAnteil ?: when {
                !stimmenOk -> null
                // Fixed quotas of other classes do not take away the rest of the votes: the rest is spread over the open ones
                summe > 0 -> (g.aktien ?: 0.0) * (g.stimmen ?: 0.0) * (100.0 - festSumme).coerceAtLeast(0.0) / summe
                g.stimmen == 0.0 -> 0.0
                else -> null
            })
        }
        return Verteilung(kapital, stimmen)
    }

    // Percentages of a holder, as far as derivable from klasse and the distribution
    fun holderShares(h: Struktur.Halter, v: Verteilung): Pair<Double?, Double?> {
        // Several classes (table with columns per class): sum of the shares of the classes, weighted by the class
        fun acrossShareClasses(anteil: Map<String, Double?>): Double? {
            if (h.klassen.isEmpty()) return null
            val teile = h.klassen.mapNotNull { (id, p) -> anteil[id]?.let { p * it / 100.0 } }
            return if (teile.size == h.klassen.size) teile.sum() else null
        }
        val k = h.kapital ?: acrossShareClasses(v.kapital) ?: h.klasse?.let { kl -> h.gattung?.let { v.kapital[it] }?.let { kl * it / 100.0 } }
        val s = h.stimmen ?: acrossShareClasses(v.stimmen) ?: h.klasse?.let { kl -> h.gattung?.let { v.stimmen[it] }?.let { kl * it / 100.0 } }
        return k to s
    }

    // ------------------------------------------------------------ The user's rights

    enum class Board { JA, NEIN_KONTROLLE, NEIN_OHNE_STIMME, UNBEKANNT }

    class Eigen(val stueck: Double, val kapital: Double?, val stimmen: Double?)

    // Rights of the share class shown on the page. null in a field means: not checked.
    class Rechte(
        val gattung: Struktur.Gattung,
        val stimmenJeAktie: Double?,
        val stimmenAnteil: Double?,
        val kapitalAnteil: Double?,
        val board: Board,
        val kontrolle: String?,
        val ads: Boolean,
        val adsJeAktie: Double?,
        val vie: Boolean,
        val vorzugOhneStimme: Boolean,
        val genuss: Boolean,
        val eigen: Eigen?,
    )

    // Share class of the page: ticker or ISIN match, otherwise the only class, otherwise the only one with an exchange listing
    fun shareClassOfPage(e: Struktur.Ergebnis, symbol: String, isin: String): Struktur.Gattung? {
        val n = norm(symbol)
        e.gattungen.firstOrNull { g -> g.symbole.any { norm(it) == n } || (g.kuerzel.isNotBlank() && norm(g.kuerzel) == n) || (isin.isNotBlank() && g.isin.equals(isin, true)) }?.let { return it }
        if (e.gattungen.size == 1) return e.gattungen[0]
        return e.gattungen.filter { it.boerse && it.art != Struktur.GArt.ADS }.singleOrNull()
    }

    // Who holds more than half of all votes alone or as a reported group (null: nobody or unknown)
    fun controllingHolder(halter: List<Struktur.Halter>, v: Verteilung): String? =
        halter.filter { it.art != Struktur.Art.STREUBESITZ && it.art != Struktur.Art.INSTITUTIONEN }
            .mapNotNull { h -> holderShares(h, v).second?.takeIf { it > 50.0 }?.let { h } }
            .maxByOrNull { holderShares(it, v).second ?: 0.0 }?.name

    fun votingRights(e: Struktur.Ergebnis, symbol: String, isin: String, stueck: Double?): Rechte? {
        val g = shareClassOfPage(e, symbol, isin) ?: return null
        val v = distributionOf(e.gattungen)
        val ads = g.art == Struktur.GArt.ADS
        val basis = if (ads) e.gattungen.firstOrNull { it.id == g.basis } else g
        val stimmenJe = if (ads) basis?.stimmen else g.stimmen
        val anteilStimmen = basis?.let { v.stimmen[it.id] }
        val anteilKapital = basis?.let { v.kapital[it.id] }
        val kontrolle = controllingHolder(e.halter, v)
        val board = when {
            stimmenJe == 0.0 -> Board.NEIN_OHNE_STIMME
            kontrolle != null -> Board.NEIN_KONTROLLE
            stimmenJe == null || anteilStimmen == null && e.halter.none { it.stimmen != null || it.klasse != null } -> Board.UNBEKANNT
            else -> Board.JA
        }
        val eigen = stueck?.takeIf { it > 0 }?.let { st ->
            val einheiten = if (ads) st * (g.ads ?: 1.0) else st
            val aktienBasis = basis?.aktien?.takeIf { it > 0 }
            val kap = if (aktienBasis != null) anteilKapital?.let { it * einheiten / aktienBasis } else null
            val sti = if (aktienBasis != null) anteilStimmen?.let { it * einheiten / aktienBasis } else null
            Eigen(st, kap, sti)
        }
        return Rechte(
            gattung = g, stimmenJeAktie = stimmenJe, stimmenAnteil = anteilStimmen, kapitalAnteil = anteilKapital,
            board = board, kontrolle = kontrolle, ads = ads, adsJeAktie = g.ads, vie = Struktur.Flag.VIE in e.flags,
            vorzugOhneStimme = g.art == Struktur.GArt.VORZUG && g.stimmen == 0.0, genuss = g.art == Struktur.GArt.GENUSS, eigen = eigen,
        )
    }

    // Free float: the rest, if all named holders have a number (capital and votes separately)
    fun freeFloatShares(halter: List<Struktur.Halter>, v: Verteilung): Pair<Double?, Double?> {
        // With the aggregate line of institutions (Yahoo) the funds are contained in it; they are then not counted twice
        val mitInst = halter.any { it.art == Struktur.Art.INSTITUTIONEN }
        val echte = halter.filter {
            it.art != Struktur.Art.STREUBESITZ && it.art != Struktur.Art.GRUPPE && (it.art == Struktur.Art.INSTITUTIONEN || !(mitInst && it.art == Struktur.Art.FONDS))
        }
        if (echte.isEmpty()) return null to null
        val a = echte.map { holderShares(it, v) }
        val k = if (a.all { it.first != null }) (100.0 - a.sumOf { it.first ?: 0.0 }).takeIf { it >= 0.05 } else null
        val s = if (a.all { it.second != null }) (100.0 - a.sumOf { it.second ?: 0.0 }).takeIf { it >= 0.05 } else null
        return k to s
    }

    // Different percentages (capital versus votes), only then do both values stand side by side
    fun doesDeviate(kapital: Double?, stimmen: Double?): Boolean = kapital != null && stimmen != null && abs(kapital - stimmen) >= 0.05

    // ------------------------------------------------------------ Wikidata

    // ------------------------------------------------------------ Duplicate and weak entries

    private val NAMENSZUSATZ = setOf(
        "the", "inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited", "llc", "lp", "llp", "plc", "group",
        "holdings", "holding", "sa", "ag", "nv", "se", "de",
    )

    // Name without legal form, "The" and punctuation in lower case: "The Vanguard Group" and "VANGUARD GROUP INC" yield "vanguard",
    // "BlackRock Fund Advisors" stays "blackrock fund advisors" (a different entity)
    fun holderKey(name: String): String = name.lowercase().replace('&', ' ').replace(Regex("[^a-z0-9äöüß ]"), " ")
        .split(' ').filter { it.isNotEmpty() && it !in NAMENSZUSATZ }.joinToString(" ")

    // Merge filings of the same holder under different spellings: the filing with the latest source date
    // remains, at equal date the one with the larger share; the position of the first occurrence stays, activist applies if one
    // filing says so. Aggregate lines without names (institutions, free float, group) remain unchanged.
    fun deduplicateHeatmap(halter: List<Struktur.Halter>, belege: List<Struktur.Beleg>): List<Struktur.Halter> {
        fun stateOf(h: Struktur.Halter) = belege.getOrNull(h.beleg)?.stand.orEmpty()
        fun shareOf(h: Struktur.Halter) = maxOf(h.kapital ?: 0.0, h.klasse ?: 0.0, h.stimmen ?: 0.0)
        val aus = ArrayList<Struktur.Halter>()
        val stellen = HashMap<String, Int>()
        for (h in halter) {
            val sammel = h.art == Struktur.Art.INSTITUTIONEN || h.art == Struktur.Art.STREUBESITZ || h.art == Struktur.Art.GRUPPE
            val k = if (h.name.isBlank() || sammel) "" else holderKey(h.name)
            if (k.isEmpty()) { aus += h; continue }
            val i = stellen[k]
            if (i == null) { stellen[k] = aus.size; aus += h; continue }
            val alt = aus[i]
            val neuer = stateOf(h) > stateOf(alt) || (stateOf(h) == stateOf(alt) && shareOf(h) > shareOf(alt))
            aus[i] = (if (neuer) h else alt).copy(aktivist = alt.aktivist || h.aktivist)
        }
        return aus
    }

    // Shares over 100 percent or below zero are not a value (faulty data, e.g. from Wikidata): they are dropped, the holder remains
    private fun isPlausible(v: Double?): Double? = v?.takeIf { it > 0.0 && it <= 100.0 }

    // Result without duplicate holders and without impossible shares; the display and the hand-over to other parts of the app go through it
    fun cleaned(e: Struktur.Ergebnis): Struktur.Ergebnis {
        val sauber = e.halter.map { h -> h.copy(kapital = isPlausible(h.kapital), stimmen = isPlausible(h.stimmen), klasse = isPlausible(h.klasse)) }
        return e.copy(halter = deduplicateHeatmap(sauber, e.belege))
    }

    class Eigner(val id: String, val prozent: Double?)

    // Owners (P127) of an entry from Special:EntityData with share (P1107, fraction), where given
    fun wikidataOwners(entityJson: String, id: String): List<Eigner> = runCatching {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(entityJson) as kotlinx.serialization.json.JsonObject
        val e = (root["entities"] as kotlinx.serialization.json.JsonObject)[id] as kotlinx.serialization.json.JsonObject
        val claims = ((e["claims"] as kotlinx.serialization.json.JsonObject)["P127"] as? kotlinx.serialization.json.JsonArray).orEmpty()
        claims.mapNotNull { c ->
            val o = c as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val wert = (((o["mainsnak"] as? kotlinx.serialization.json.JsonObject)?.get("datavalue") as? kotlinx.serialization.json.JsonObject)?.get("value") as? kotlinx.serialization.json.JsonObject)
            val oid = (wert?.get("id") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
            // Statements marked as outdated (rank deprecated) do not count, nor do ended holdings (end date P582)
            if ((o["rank"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "deprecated") return@mapNotNull null
            val q = o["qualifiers"] as? kotlinx.serialization.json.JsonObject
            if (q?.containsKey("P582") == true) return@mapNotNull null
            val a = (q?.get("P1107") as? kotlinx.serialization.json.JsonArray)?.firstOrNull() as? kotlinx.serialization.json.JsonObject
            val betrag = (((a?.get("datavalue") as? kotlinx.serialization.json.JsonObject)?.get("value") as? kotlinx.serialization.json.JsonObject)?.get("amount") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
            Eigner(oid, betrag?.takeIf { it > 0 && it <= 1.0 }?.times(100.0))
        }
    }.getOrDefault(emptyList())
}
