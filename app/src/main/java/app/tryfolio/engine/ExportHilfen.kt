package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte

// Pure helpers for the export of a stock (ui/ExportAktie.kt): make names and functions of the leadership readable, filter out news,
// find the exchange ticker at the SEC for a foreign listing, time statements with time zone.
object ExportHilfen {

    // ------------------------------------------------------------ Names

    private val FIRMENWORTE = setOf(
        "inc", "llc", "lp", "llp", "corp", "corporation", "trust", "fund", "funds", "group", "ltd", "limited", "co", "company", "partners",
        "capital", "holdings", "holding", "management", "foundation", "bank", "ag", "se", "plc", "sa", "nv", "gmbh", "investments", "advisors",
    )
    private val NAMENSZUSATZ = setOf("jr", "sr", "ii", "iii", "iv")

    // The SEC writes "Last First Middle" ("Cook Timothy D"); this becomes "Timothy D. Cook". Companies and already
    // readable names (comma, period) stay unchanged.
    fun cleanSecName(roh: String): String {
        if (app.tryfolio.market.Nahestehend.isWarHeadline(roh)) return app.tryfolio.market.Nahestehend.displayOf(roh)
        val t = roh.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (t.size < 2 || roh.contains(',')) return roh.trim()
        if (t.any { it.lowercase().trim('.') in FIRMENWORTE }) return roh.trim()
        val zusatz = t.last().takeIf { it.lowercase().trim('.') in NAMENSZUSATZ }
        val rest = if (zusatz != null) t.dropLast(1) else t
        if (rest.size < 2) return roh.trim()
        val nach = rest.first()
        val vor = rest.drop(1).joinToString(" ") { if (it.length == 1) "$it." else it }
        fun largeForm(w: String) = if (w.length > 1 && w == w.uppercase()) w.lowercase().replaceFirstChar { it.uppercase() } else w
        return largeForm(vor) + " " + largeForm(nach) + (if (zusatz != null) " " + zusatz.trimEnd('.').replaceFirstChar { it.uppercase() } + "." else "")
    }

    // uniform spelling of a name: all-caps words (JEN) with an initial capital, initials with a period (F. instead of F), Jr and Sr with a period
    fun unifyName(roh: String): String {
        val roemisch = setOf("II", "III", "IV", "V")
        val teile = roh.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return teile.joinToString(" ") { w ->
            val ohnePunkt = w.trimEnd('.')
            when {
                ohnePunkt.length == 1 && ohnePunkt[0].isLetter() -> ohnePunkt.uppercase() + "."
                ohnePunkt.lowercase() == "jr" || ohnePunkt.lowercase() == "sr" -> ohnePunkt.lowercase().replaceFirstChar { it.uppercase() } + "."
                ohnePunkt in roemisch -> ohnePunkt
                ohnePunkt.length > 1 && ohnePunkt.all { it.isLetter() } && ohnePunkt == ohnePunkt.uppercase() -> ohnePunkt.lowercase().replaceFirstChar { it.uppercase() } + w.substring(ohnePunkt.length)
                else -> w
            }
        }
    }

    // [0.84] name of a person in uniform spelling (Arthur D. Levinson, Jen Hsun Huang). Companies (legal form in the name), one-word
    // names and names entirely in capitals (abbreviations such as UBS) stay unchanged.
    fun personName(roh: String): String {
        val t = roh.trim()
        val worte = t.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        if (worte.size < 2) return t
        if (worte.any { it.lowercase().trim('.') in FIRMENWORTE }) return t
        if (worte.all { w -> w.length > 1 && w.filter { it.isLetter() }.let { l -> l.isNotEmpty() && l == l.uppercase() } }) return t
        return unifyName(t)
    }

    // BaFin and registers of other countries write "Last, First": this becomes "First Last" as with the SEC names; companies
    // (legal form in the name) and names without exactly one comma are kept
    fun normalizedName(roh: String): String {
        val t = roh.trim()
        val teile = t.split(',')
        if (teile.size != 2) return t
        val nach = teile[0].trim()
        val vor = teile[1].trim()
        if (nach.isEmpty() || vor.isEmpty() || nach.contains(' ')) return t
        if (t.split(Regex("[\\s,]+")).any { it.lowercase().trim('.') in FIRMENWORTE }) return t
        return "$vor $nach"
    }

    // addition after the name of a source so that a layperson knows what it stands for (only if the name stands alone)
    fun plainSourceName(name: String, de: Boolean): String {
        if (name.contains('(')) return ""
        val k = name.lowercase()
        return when {
            k.startsWith("ucdp") -> if (de) " (Konfliktdaten der Universität Uppsala)" else " (conflict data of Uppsala University)"
            k.startsWith("gleif") -> if (de) " (Register der Rechtsträgerkennungen)" else " (register of legal entity identifiers)"
            k.startsWith("opensanctions") -> if (de) " (Sanktionslisten und Personenregister)" else " (sanctions lists and persons register)"
            else -> ""
        }
    }

    // license abbreviations with their meaning
    fun plainLicenseName(lizenz: String, de: Boolean): String {
        val regeln = listOf(
            "CC BY-NC 4.0" to (if (de) "nicht kommerziell, mit Namensnennung" else "non-commercial, with attribution"),
            "CC BY-SA 4.0" to (if (de) "mit Namensnennung, Weitergabe unter gleichen Bedingungen" else "with attribution, share alike"),
            "CC BY 4.0" to (if (de) "mit Namensnennung" else "with attribution"),
        )
        for ((k, v) in regeln) if (lizenz.contains(k) && !lizenz.contains("$k (")) return lizenz.replace(k, "$k ($v)")
        return lizenz
    }

    private class Ersatz(val muster: Regex, val text: String)

    private fun e(wort: String, text: String) = Ersatz(Regex("\\b" + wort + "\\b", RegexOption.IGNORE_CASE), text)

    private val TITEL_DE = listOf(
        e("chief executive officer", "CEO (Vorstandsvorsitz)"), e("chief financial officer", "CFO (Finanzchef)"),
        e("chief operating officer", "COO (Betriebschef)"), e("chief accounting officer", "Leiter Rechnungswesen"),
        e("principal accounting officer", "Leiter Rechnungswesen"), e("chief legal officer", "Chefjurist"), e("general counsel", "Chefjurist"),
        e("chief technology officer", "CTO (Technikchef)"), e("chief compliance officer", "Compliance-Chef"),
        e("executive chairman", "Executive Chair (Vorsitz mit operativer Rolle)"), e("executive chair", "Executive Chair (Vorsitz mit operativer Rolle)"),
        e("chairman of the board", "Vorsitzender des Verwaltungsrats"), e("chair of the board", "Vorsitzender des Verwaltungsrats"),
        e("chairman", "Vorsitzender"), e("senior vice president", "Senior Vice President"), e("svp", "Senior Vice President"),
        e("evp", "Executive Vice President"), e("vp", "Vice President"), e("gc", "Chefjurist"), e("director", "Verwaltungsrat"),
        e("officer", "Führungskraft"), e("and", "und"),
    )
    private val TITEL_EN = listOf(
        e("svp", "Senior Vice President"), e("evp", "Executive Vice President"), e("vp", "Vice President"), e("gc", "General Counsel"),
        e("clo", "Chief Legal Officer"), e("cao", "Chief Accounting Officer"), e("sec", "Secretary"),
    )

    // function in the language of the export: abbreviations spelled out, in the German version the common titles in German
    // [0.84] if the source cut the title off mid-sentence (ends on "und", "and", "of", comma), the dangling final words are dropped
    private val TITEL_VERBINDER = setOf("und", "and", "&", "of", "for", "the", "der", "die", "das", "für", "fuer", "von", "to", "at", "in", "de", "des", "du", "la", "le", "für", "sowie", "or", "oder")

    fun titleWithoutCutoff(roh: String): String {
        var s = roh.trim().trimEnd(',', ';', '-', '/', ' ')
        while (true) {
            val i = s.lastIndexOf(' ')
            val letztes = (if (i < 0) s else s.substring(i + 1)).trim(',', ';').lowercase()
            if (i < 0 || letztes !in TITEL_VERBINDER) break
            s = s.substring(0, i).trimEnd(',', ';', '-', '/', ' ')
        }
        return s
    }

    fun titleOf(rohText: String, de: Boolean): String {
        val roh = titleWithoutCutoff(rohText)
        // German as in the org charts (RollenTitel): Vorstandsvorsitzender, Finanzvorstand, Mitglied des Board
        if (de) return RollenTitel.inGerman(roh)
        var s = roh.trim()
        for (r in if (de) TITEL_DE else TITEL_EN) s = r.muster.replace(s, r.text)
        return s.replace(Regex("\\s+"), " ").trim().trim(',').trim()
    }

    // names without duplicates (same name, same function)
    fun deduplicateHeatmap(leute: List<Pair<String, String>>): List<Pair<String, String>> =
        leute.distinctBy { it.first.lowercase().filter { c -> c.isLetter() } + "|" + it.second.lowercase() }

    // ------------------------------------------------------------ News

    class Meldung(val titel: String, val quelle: String, val ms: Long, val text: String = "")

    class Auswahl(val behalten: List<Meldung>, val gesamt: Int)

    private val KURSSEITE = listOf(
        "aktienkurs", "aktie kurs", "kurs und verlauf", "kurse und charts", "kurse & charts", "stock price", "stock quote", "share price",
        " price chart", "kursdaten", "historische kurse", "realtime", "echtzeit", "kurs aktuell", "aktien kurs", "stock chart", "kurs, chart",
        "aktie |", "aktie - ",
    )
    private val ZUSATZ_ENDE = listOf("...hier anschauen", "... hier anschauen", "hier anschauen", "weiterlesen", "read more")
    private val FIRMENENDEN = setOf(
        "inc", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "ag", "se", "sa", "nv", "gmbh", "holdings", "holding", "group",
        "the", "de", "class", "a", "b", "c", "vz", "st", "aktie", "stock",
    )

    // well-known brands under which a company appears in the news
    private val ALIAS = mapOf(
        "alphabet" to listOf("google", "youtube", "waymo"), "meta" to listOf("facebook", "instagram", "whatsapp"),
        "mercedes" to listOf("daimler"), "volkswagen" to listOf("vw", "audi", "porsche", "skoda"), "comcast" to listOf("nbcuniversal"),
    )

    // company names that also mean something else: words that mark an item as being about something else (Michelin is
    // also a restaurant guide, Apple a fruit, Orange a color). Applies only if the company's industry does not match them.
    private val ANDERE_BEDEUTUNG = mapOf(
        "michelin" to listOf("stern", "sterne", "star", "stars", "restaurant", "restaurants", "guide", "hotel", "hotels", "koch", "köche", "chef", "chefs", "küche", "kulinarik", "gastronomie", "gourmet", "bib", "dining", "culinary", "kulinarisch", "speisekarte", "menü"),
        "apple" to listOf("apfel", "äpfel", "obst", "ernte", "orchard", "cider", "fruit", "pie"),
        "orange" to listOf("frucht", "früchte", "saft", "juice", "fruit"),
    )
    // industries in which the other meaning would be the right one
    private val GASTRO = listOf("restaurant", "hotel", "food", "beverage", "lodging", "leisure")

    private fun wordTokens(t: String): List<String> = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    // core word(s) of the company name without legal forms ("Hallador Energy Company" gives "hallador energy")
    internal fun coreWords(name: String): List<String> = wordTokens(name).filter { it !in FIRMENENDEN }

    private fun cleaned(t: String): String {
        var s = t.trim()
        for (z in ZUSATZ_ENDE) if (s.lowercase().endsWith(z)) s = s.substring(0, s.length - z.length).trim().trimEnd('.', '-', '|', ',').trim()
        return s
    }

    // Own research by a bank or broker on other securities ("Deutsche Bank Research stuft Sanofi auf Kaufen", "Deutsche Bank hebt Kursziel
    // fuer CCEP") does not belong in the news of the bank itself, even if its name is in the title. Only for banks and brokers, and only if the title
    // begins with the company name as author or names "<company> Research/Analyst" and carries a research signal. Own announcements ("hebt Gewinnziel",
    // "Rating der Bank") stay, because only ratings, price targets and research count as signals.
    private val RESEARCH_SIGNAL = Regex(
        "\\b(research|kursziel|kursziele|stuft|belässt|belaesst|price targets?|upgrades|downgrades|initiates coverage|maintains (buy|hold|sell)|top pick|reiterates (buy|hold|sell))\\b",
        RegexOption.IGNORE_CASE,
    )

    fun isOwnResearchOnOthers(titel: String, firma: String, branche: String): Boolean {
        val b = branche.lowercase()
        if (!(Bewertungsblick.isBalanceSheetBusiness(branche) || b.contains("capital markets") || b.contains("brokerage"))) return false
        val kern = coreWords(firma).joinToString(" ")
        if (kern.isBlank() || !RESEARCH_SIGNAL.containsMatchIn(titel)) return false
        // The company is the author only if the research word or verb follows right after its name ("Deutsche Bank Research stuft ...", "Deutsche Bank hebt Kursziel
        // fuer ...", also "Sanofi: Deutsche Bank hebt Kursziel"). "Deutsche Bank: JPMorgan hebt Kursziel" or "Analysten stufen Deutsche Bank hoch" stay.
        val t = wordTokens(titel).joinToString(" ")
        return Regex("(^| )" + Regex.escape(kern) + " (research|analysts?|stuft|belässt|belaesst|hebt|senkt|upgrades|downgrades|initiates|maintains|reiterates|raises|cuts|lowers)( |$)").containsMatchIn(t)
    }

    // Industry for display: Yahoo lists global major banks (G-SIB) under "Banks - Regional" (Deutsche Bank, BNP Paribas, UBS ...). There
    // "Banks - Diversified" applies. All other values stay unchanged.
    private val GSIB = setOf(
        "DBK.DE", "DB", "BNP.PA", "GLE.PA", "ACA.PA", "SAN.MC", "SAN", "INGA.AS", "ING", "UBSG.SW", "UBS", "HSBA.L", "HSBC", "BARC.L", "BCS", "STAN.L",
        "UCG.MI", "JPM", "BAC", "C", "GS", "MS", "WFC", "BK", "STT",
    )

    fun sectorOf(symbol: String, roh: String): String =
        if (symbol.uppercase() in GSIB && roh.equals("Banks - Regional", ignoreCase = true)) "Banks - Diversified" else roh

    // Keep: items related to the company (name or ticker in title or text), no quote pages, no duplicates (similar
    // title), not older than 180 days (if the date is known), newest first, at most maxAnzahl.
    fun messagesFor(liste: List<Meldung>, name: String, symbol: String, jetztMs: Long, maxAnzahl: Int = 8, branche: String = ""): Auswahl {
        val kern = coreWords(name)
        val andere = if (GASTRO.any { branche.lowercase().contains(it) }) emptyList() else kern.firstNotNullOfOrNull { ANDERE_BEDEUTUNG[it] }.orEmpty()
        val ticker = symbol.substringBefore('.').lowercase().filter { it.isLetterOrDigit() }.takeIf { it.length >= 3 && it.any { c -> c.isLetter() } }
        val erstes = kern.firstOrNull()
        fun relationOf(m: Meldung): Boolean {
            val w = (wordTokens(m.titel) + wordTokens(m.text)).toSet()
            // an item about something else under the same name (restaurant guide, fruit) does not count
            if (andere.isNotEmpty() && wordTokens(m.titel).any { it in andere }) return false
            if (kern.isNotEmpty() && kern.all { it in w }) return true
            if (kern.size >= 2 && erstes != null && erstes.length >= 5 && erstes in w) return true
            if (kern.size == 1 && kern[0] in w) return true
            if (erstes != null && ALIAS[erstes]?.any { it in w } == true) return true
            return ticker != null && ticker in w
        }
        fun isQuotePage(m: Meldung): Boolean {
            val l = m.titel.lowercase()
            if (KURSSEITE.any { l.contains(it) }) return true
            // title is only the name with "Aktie" or the ticker
            val rest = wordTokens(m.titel).filter { it !in kern && it !in FIRMENENDEN && it != ticker }
            return rest.isEmpty()
        }
        val sortiert = liste.sortedByDescending { it.ms }
        val aus = ArrayList<Meldung>()
        val gesehen = ArrayList<Set<String>>()
        for (m0 in sortiert) {
            val m = Meldung(cleaned(m0.titel), m0.quelle, m0.ms, m0.text)
            // [0.82] ads, memes and titles truncated by the source do not go into the report (NachrichtenRegeln)
            if (m.titel.isBlank() || isQuotePage(m) || !relationOf(m) || !NachrichtenRegeln.usableUrl(m.titel) || isOwnResearchOnOthers(m.titel, name, branche)) continue
            if (m.ms > 0L && jetztMs - m.ms > 180L * 86_400_000L) continue
            val w = wordTokens(m.titel).toSet()
            if (gesehen.any { a -> a.isNotEmpty() && w.isNotEmpty() && a.intersect(w).size.toDouble() / a.union(w).size >= 0.55 }) continue
            gesehen += w
            aus += m
            if (aus.size >= maxOf(maxAnzahl, 40)) break
        }
        // figure reports (quarter, results, outlook) get up to three slots, the newest fill the rest
        return Auswahl(NachrichtenRegeln.selectItems(aus, maxAnzahl, jetztMs), liste.size)
    }

    // ------------------------------------------------------------ Calculation of the earnings value

    // Sentence on the earnings value without growth: EPS divided by cost of capital (percent) gives a base, the rest up to the value per share is cash minus
    // financial debt per share (negative: debt exceeds cash). null without valid cost of capital.
    fun earningsValueCalculation(gewinnJeAktie: Double, kapitalkosten: Double, wert: Double, waehrung: String, de: Boolean): String? {
        if (!(kapitalkosten > 0.0) || !gewinnJeAktie.isFinite() || !wert.isFinite()) return null
        val basis = gewinnJeAktie / (kapitalkosten / 100.0)
        val rest = wert - basis
        fun moneyText(x: Double) = ExportFormat.priceFor(x, de) + " " + waehrung
        return ExportTexte.text(
            de, if (rest >= 0.0) "modelle.epvPlus" else "modelle.epvMinus",
            listOf(moneyText(gewinnJeAktie), ExportFormat.percentOf(kapitalkosten, 0, de), moneyText(basis), moneyText(kotlin.math.abs(rest)), moneyText(wert)),
        )
    }

    // Time reference of book value and P/B: the Graham number uses the book value per share of the last fiscal year, the provider's P/B
    // belongs to a different date. If the two differ by more than 10 %, the report states that; otherwise null.
    internal fun bookValueNote(buchwert: Double?, kurs: Double?, kbv: Double?, jahr: String?, waehrung: String, de: Boolean): String? {
        if (buchwert == null || kurs == null || kbv == null || !(buchwert > 0.0) || !(kurs > 0.0) || !(kbv > 0.0)) return null
        val impl = kurs / kbv
        if (!impl.isFinite() || kotlin.math.abs(impl / buchwert - 1.0) < 0.10) return null
        fun moneyText(x: Double) = ExportFormat.priceFor(x, de) + " " + waehrung
        return ExportTexte.text(de, "modelle.buchwertZeit", listOf(moneyText(buchwert), jahr.orEmpty(), ExportFormat.numberFrom(kbv, 1, de) + "\u00D7", moneyText(impl)))
    }

    // ------------------------------------------------------------ Leadership changes in headlines

    private val WECHSEL_DIREKT = listOf(
        "\\bex-?(chef|ceo|vorstandschef|konzernchef|vorstandsvorsitzende[rn]?)\\b",
        "\\bformer (ceo|chief executive|chairman|cfo)\\b",
        "\\bneue[rn]? (ceo|chef|vorstandschef|konzernchef|finanzvorstand|vorstandsvorsitzende[rn]?)\\b",
        "\\bnew (ceo|chief executive|cfo)\\b",
        "\\b(names|named|appoints|appointed|hires|hired|picks|picked) (a |an |the )?(new )?(ceo|chief executive|cfo)\\b",
        "\\b(interim|acting) (ceo|chief executive)\\b",
        "\\b(übergangs|interims)-?(ceo|chef|vorstandschef)\\b",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }
    private val WECHSEL_AMT = Regex("\\b(ceo|chief executive|cfo|vorstandschefs?|vorstandsvorsitzende[rn]?|konzernchefs?|firmenchefs?|finanzvorstands?|firmengründer|gründer|founder|co-?founder)\\b", RegexOption.IGNORE_CASE)
    private val WECHSEL_WORT = Regex(
        "\\b(resign\\w*|steps? down|stepped down|quits?|retire\\w*|depart\\w*|exits?|ousted|ousts?|fired|sacked|removed|dismissed|replaced|forced out|pushed out|" +
            "successor|succession|rücktritt|rauswurf|abgang|abberufen\\w*|abgesetzt|entlassen|entlassung|nachfolger\\w*|tritt zurück|verlässt)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Whether a headline reports a change at the top (resignation, departure, ex-boss, new boss). Extends the patterns of the leadership topics of the
    // scale (BullBear.Thema.PERSONAL) by ex-boss and new boss; job cuts count there separately as BullBear.Thema.STELLENABBAU.
    fun isLeadershipChange(titel: String): Boolean =
        WECHSEL_DIREKT.any { it.containsMatchIn(titel) } || (WECHSEL_AMT.containsMatchIn(titel) && WECHSEL_WORT.containsMatchIn(titel))

    // ------------------------------------------------------------ SEC ticker of a foreign listing

    private fun companyCore(name: String): String = coreWords(name).joinToString(" ")

    // Ticker under which the SEC filings list the company: its own if there are filings for it, otherwise, for a US ISIN and
    // a listing with suffix (H7H.F, UBER.WA), the ticker of the issuer with the same name. Otherwise its own.
    fun secTicker(symbol: String, isin: String, name: String, emittenten: List<Pair<String, String>>): String {
        if (emittenten.any { it.first.equals(symbol, true) }) return symbol
        if (!isin.startsWith("US") || !symbol.contains('.')) return symbol
        val kern = companyCore(name)
        if (kern.isBlank()) return symbol
        return emittenten.firstOrNull { companyCore(it.second) == kern }?.first ?: symbol
    }

    // ------------------------------------------------------------ Time

    // "UTC+1", "UTC", "UTC+5:30" from the offset in seconds
    fun zone(versatzSekunden: Int): String {
        if (versatzSekunden == 0) return "UTC"
        val vz = if (versatzSekunden > 0) "+" else "-"
        val a = kotlin.math.abs(versatzSekunden)
        val h = a / 3600
        val m = (a % 3600) / 60
        return "UTC" + vz + h + (if (m != 0) ":" + m.toString().padStart(2, '0') else "")
    }
}
