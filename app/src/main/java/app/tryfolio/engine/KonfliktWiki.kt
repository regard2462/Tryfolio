package app.tryfolio.engine

import kotlinx.serialization.Serializable
import java.net.URLEncoder
import java.text.Normalizer

// Wikipedia links for UCDP conflicts as well as live fetch and reconciliation of ongoing armed conflicts directly
// from the permitted Wikipedia HTML pages under /wiki/ ("List of ongoing armed conflicts" / "Liste von Kriegen und bewaffneten Konflikten").
// Strictly extracts only facts and titles (conflict name, region, start, intensity, page link), no running text (CC BY-SA 4.0).
object KonfliktWiki {
    const val EN_LISTE_URL = "https://en.wikipedia.org/wiki/List_of_ongoing_armed_conflicts"
    const val DE_LISTE_URL = "https://de.wikipedia.org/wiki/Liste_der_andauernden_Kriege_und_bewaffneten_Konflikte"

    // 24-hour cache, 2 seconds pause between requests
    const val GUELTIG_MS = 24L * 3_600_000L
    const val PAUSE_MS = 2_000L

    // Intensity levels of the Wikipedia table (facts, no running text)
    const val INT_SCHWER = "MAJOR_WAR"
    const val INT_KRIEG = "WAR"
    const val INT_BEGRENZT = "MINOR"
    const val INT_SCHARMUETZEL = "SKIRMISH"
    const val INT_UNBEKANNT = "UNKNOWN"

    @Serializable
    data class Eintrag(
        val name: String,
        val region: String = "",
        val beginn: String = "",
        val intensitaet: String = INT_UNBEKANNT,
        val url: String = "",
        val sprache: String = "en",
        val laender: List<String> = emptyList(),
    )

    @Serializable
    data class Stand(
        val abgerufen: Long,
        val sprache: String,
        val listeUrl: String,
        val eintraege: List<Eintrag>,
    )

    // ------------------------------------------------------------ Wikipedia links for UCDP conflicts

    private class WikiPaar(val de: String?, val en: String)

    private fun deWikiUrl(slug: String) = "https://de.wikipedia.org/wiki/$slug"
    private fun enWikiUrl(slug: String) = "https://en.wikipedia.org/wiki/$slug"

    // Curated mapping of all UCDP conflict keys ("SideA|SideB") to German (preferred) and English Wikipedia articles.
    private val KONFLIKT_LINKS: Map<String, WikiPaar> = mapOf(
        "Government of Philippines|CPP" to WikiPaar("Kommunistischer_Revolutionskampf_auf_den_Philippinen", "CPP%E2%80%93NPA%E2%80%93NDF_rebellion"),
        "Government of India|Government of Pakistan" to WikiPaar("Kaschmir-Konflikt", "Kashmir_conflict"),
        "Government of India|CPI-Maoist" to WikiPaar("Naxaliten", "Naxalite%E2%80%93Maoist_insurgency"),
        "Government of India|Kashmir insurgents" to WikiPaar("Kaschmir-Konflikt", "Insurgency_in_Jammu_and_Kashmir"),
        "Government of India|UNLFW" to WikiPaar("Separatistische_Organisationen_im_Nordosten_Indiens", "Insurgency_in_Northeast_India"),
        "Government of Pakistan|BRAS" to WikiPaar("Belutschistankonflikt", "Insurgency_in_Balochistan"),
        "Government of Pakistan|HGB, IMP, TTP" to WikiPaar("Tehrik-i-Taliban_Pakistan", "Insurgency_in_Khyber_Pakhtunkhwa"),
        "Government of Afghanistan|Government of Pakistan" to WikiPaar("Durand-Linie", "Afghanistan%E2%80%93Pakistan_border_skirmishes"),
        "Government of Pakistan|IS" to WikiPaar("Islamischer_Staat_%E2%80%93_Provinz_Khorasan", "Islamic_State_%E2%80%93_Khorasan_Province"),
        "Government of Myanmar (Burma)|KNU" to WikiPaar("B%C3%BCrgerkrieg_in_Myanmar_seit_2021", "Karen_conflict"),
        "Government of Myanmar (Burma)|NUG, PSLF" to WikiPaar("B%C3%BCrgerkrieg_in_Myanmar_seit_2021", "Myanmar_civil_war_(2021%E2%80%93present)"),
        "Government of Myanmar (Burma)|ULA" to WikiPaar("Arakan_Army", "Arakan_Army"),
        "Government of Myanmar (Burma)|KIO" to WikiPaar("Kachin_Independence_Army", "Kachin_conflict"),
        "Government of Myanmar (Burma)|KNPP" to WikiPaar("B%C3%BCrgerkrieg_in_Myanmar_seit_2021", "Myanmar_civil_war_(2021%E2%80%93present)"),
        "Government of Yemen (North Yemen)|Forces of the Presidential Leadership Council" to WikiPaar("Milit%C3%A4rintervention_im_Jemen_seit_2015", "Yemeni_civil_war_(2014%E2%80%93present)"),
        "Government of Yemen (North Yemen)|STC" to WikiPaar("S%C3%BCdlicher_%C3%9Cbergangsrat", "Yemeni_civil_war_(2014%E2%80%93present)"),
        "Government of United Kingdom, Government of United States of America|Government of Yemen (North Yemen)" to WikiPaar("Krise_am_Roten_Meer", "Red_Sea_crisis"),
        "Government of Israel|Government of Yemen (North Yemen)" to WikiPaar("Krise_am_Roten_Meer", "Red_Sea_crisis"),
        "Government of Israel|Hamas, Palestinian Mujahideen Movement, PIJ, PRC" to WikiPaar("Krieg_in_Israel_und_Gaza_seit_2023", "Gaza_war"),
        "Government of Israel|Government of Syria" to WikiPaar("B%C3%BCrgerkrieg_in_Syrien_seit_2011", "Israeli_invasion_of_Syria_(2024%E2%80%93present)"),
        "Government of Israel|Hezbollah" to WikiPaar("Hisbollah", "Israel%E2%80%93Hezbollah_conflict_(2023%E2%80%93present)"),
        "Government of Iran|Government of Israel" to WikiPaar("Israelisch-iranischer_Krieg_2025", "Twelve-Day_War"),
        "Government of Iraq|IS" to WikiPaar("Islamischer_Staat_(Terrororganisation)", "Islamic_State_insurgency_in_Iraq_(2017%E2%80%93present)"),
        "Government of DR Congo (Zaire)|AFC, CRP" to WikiPaar(null, "M23_campaign_(2022%E2%80%93present)"),
        "Government of DR Congo (Zaire)|IS" to WikiPaar("Allied_Democratic_Forces", "Allied_Democratic_Forces_insurgency"),
        "Government of Colombia|ELN, EMBF, FARC-EMC" to WikiPaar("Bewaffneter_Konflikt_in_Kolumbien", "Colombian_conflict"),
        "Government of Indonesia|OPM" to WikiPaar("Papuakonflikt", "Papua_conflict"),
        "Government of Cambodia (Kampuchea)|Government of Thailand" to WikiPaar("Grenzkonflikt_zwischen_Kambodscha_und_Thailand", "Cambodian%E2%80%93Thai_border_dispute"),
        "Government of Thailand|Patani insurgents" to WikiPaar("Konflikt_in_S%C3%BCdthailand", "South_Thailand_insurgency"),
        "Government of Nigeria|JAS" to WikiPaar("Boko_Haram", "Boko_Haram_insurgency"),
        "Government of Nigeria|IPOB" to WikiPaar(null, "Insurgency_in_Southeastern_Nigeria"),
        "Government of Nigeria|IS" to WikiPaar("Boko_Haram", "Boko_Haram_insurgency"),
        "Government of Syria|Military Council for the Liberation of Syria" to WikiPaar("B%C3%BCrgerkrieg_in_Syrien_seit_2011", "Syrian_civil_war"),
        "Government of Syria|IS" to WikiPaar("B%C3%BCrgerkrieg_in_Syrien_seit_2011", "Syrian_civil_war"),
        "Government of Syria|SDF" to WikiPaar("Demokratische_Kr%C3%A4fte_Syriens", "Syrian_civil_war"),
        "Government of Sudan|RSF, SFA, SPLM/A-North" to WikiPaar("Krieg_im_Sudan_(seit_2023)", "Sudanese_civil_war_(2023%E2%80%93present)"),
        "Government of Mozambique|Naparama" to WikiPaar(null, "Insurgency_in_Cabo_Delgado"),
        "Government of Mozambique|IS" to WikiPaar(null, "Insurgency_in_Cabo_Delgado"),
        "Government of Afghanistan|NRF" to WikiPaar("Nationale_Widerstandsfront_von_Afghanistan", "Republican_insurgency_in_Afghanistan"),
        "Government of Afghanistan|IS" to WikiPaar("Islamischer_Staat_%E2%80%93_Provinz_Khorasan", "Islamic_State%E2%80%93Taliban_conflict"),
        "Government of Somalia|Al-Shabaab" to WikiPaar("Somalischer_B%C3%BCrgerkrieg", "Somali_Civil_War"),
        "Government of Somalia|IS" to WikiPaar("Somalischer_B%C3%BCrgerkrieg", "Islamic_State_insurgency_in_Puntland"),
        "Government of Iran|Jaish al-Adl" to WikiPaar("Belutschistankonflikt", "Sistan_and_Baluchestan_insurgency"),
        "Government of Cameroon|JAS" to WikiPaar("Boko_Haram", "Boko_Haram_insurgency"),
        "Government of Cameroon|IS" to WikiPaar("Boko_Haram", "Boko_Haram_insurgency"),
        "Government of Cameroon|Ambazonia insurgents" to WikiPaar("Ambazonien", "Anglophone_Crisis"),
        "Government of Turkey|PKK" to WikiPaar("Konflikt_zwischen_der_Republik_T%C3%BCrkei_und_der_PKK", "Kurdish%E2%80%93Turkish_conflict"),
        "Government of Togo|JNIM" to WikiPaar("Dscham%C4%81%CA%BFat_Nusrat_al-Isl%C4%81m_wa-l-Muslim%C4%ABn", "Jama'at_Nusrat_al-Islam_wal-Muslimin"),
        "Government of Burkina Faso|JNIM" to WikiPaar("Dscham%C4%81%CA%BFat_Nusrat_al-Isl%C4%81m_wa-l-Muslim%C4%ABn", "Islamist_insurgency_in_Burkina_Faso"),
        "Government of Burkina Faso|IS" to WikiPaar("Islamischer_Staat_in_der_Gr%C3%B6%C3%9Feren_Sahara", "Jihadist_insurgency_in_Burkina_Faso"),
        "Government of Rwanda|FDLR-FOCA" to WikiPaar("Forces_D%C3%A9mocratiques_de_Lib%C3%A9ration_du_Rwanda", "Kivu_conflict"),
        "Government of Haiti|Viv Ansanm" to WikiPaar(null, "Gang_war_in_Haiti"),
        "Government of Angola|FLEC-FAC-TN" to WikiPaar("Cabinda-Konflikt", "Cabinda_War"),
        "Government of Ethiopia|OLA" to WikiPaar(null, "OLA_insurgency"),
        "Government of Ethiopia|Fano" to WikiPaar("Fano_(Miliz)", "War_in_Amhara"),
        "Government of Central African Republic|CMSPR, CPC, CPC-F" to WikiPaar("B%C3%BCrgerkrieg_in_der_Zentralafrikanischen_Republik_(seit_2012)", "Central_African_Republic_Civil_War"),
        "Government of Niger|JNIM" to WikiPaar("Dscham%C4%81%CA%BFat_Nusrat_al-Isl%C4%81m_wa-l-Muslim%C4%ABn", "Islamist_insurgency_in_Niger"),
        "Government of Niger|IS" to WikiPaar("Islamischer_Staat_in_der_Gr%C3%B6%C3%9Feren_Sahara", "Jihadist_insurgency_in_Niger"),
        "Government of South Sudan|SPLM/A - IO" to WikiPaar("B%C3%BCrgerkrieg_im_S%C3%BCdsudan", "South_Sudanese_Civil_War"),
        "Government of Mali|JNIM" to WikiPaar("Konflikt_in_Mali_(seit_2012)", "Mali_War"),
        "Government of Mali|IS" to WikiPaar("Konflikt_in_Mali_(seit_2012)", "Mali_War"),
        "Government of Mali|FLA" to WikiPaar("Konflikt_in_Mali_(seit_2012)", "Mali_War"),
        "Government of Russia (Soviet Union)|Government of Ukraine" to WikiPaar("Russisch-Ukrainischer_Krieg", "Russo-Ukrainian_war"),
        "Government of Kenya|Al-Shabaab" to WikiPaar("Al-Shabaab_(Somalia)", "Somali_Civil_War"),
        "Government of Benin|JNIM" to WikiPaar("Dscham%C4%81%CA%BFat_Nusrat_al-Isl%C4%81m_wa-l-Muslim%C4%ABn", "Islamist_insurgency_in_Benin"),
    )

    // Address the parser builds from the name for a row of the list without an article link (red link or text without a link)
    internal fun constructedWikiUrl(name: String, sprache: String): String =
        "https://$sprache.wikipedia.org/wiki/" + URLEncoder.encode(name.replace(' ', '_'), "UTF-8")

    // [0.88] Row of the German list without a confirmed article: the address is built from the name, the article may be missing.
    // English rows and real links stay as they are.
    fun hasNoArticleLink(e: Eintrag): Boolean = e.sprache == "de" && (e.url.isBlank() || e.url == constructedWikiUrl(e.name, "de"))

    // Search in the English Wikipedia for the name of a row if no article was found (never a dead link)
    fun englishSearchUrl(name: String): String =
        "https://en.wikipedia.org/w/index.php?search=" + URLEncoder.encode(KonfliktArtikel.listSearchTerm(name), "UTF-8")

    // Matching Wikipedia link for a UCDP conflict key ("SideA|SideB"): German preferred, otherwise English.
    // For unknown future conflicts a clean fallback to the Wikipedia search or the conflict list.
    fun wikiLink(schluessel: String, deutsch: Boolean): String {
        val paar = KONFLIKT_LINKS[schluessel]
        if (paar != null) {
            return if (deutsch && !paar.de.isNullOrBlank()) deWikiUrl(paar.de) else enWikiUrl(paar.en)
        }
        val teile = schluessel.split("|")
        val a = teile.getOrElse(0) { "" }.removePrefix("Government of ").substringBefore('(').trim()
        val b = teile.getOrElse(1) { "" }.removePrefix("Government of ").substringBefore('(').trim()
        val suche = listOf(a, b).filter { it.isNotBlank() }.joinToString(" ")
        if (suche.isBlank()) return if (deutsch) DE_LISTE_URL else EN_LISTE_URL
        val basis = if (deutsch) "https://de.wikipedia.org/w/index.php?search=" else "https://en.wikipedia.org/w/index.php?search="
        return basis + URLEncoder.encode(suche, "UTF-8")
    }

    fun wikiLink(k: Konflikte.Konflikt, deutsch: Boolean): String = wikiLink(k.seiteA + "|" + k.seiteB, deutsch)

    fun hasCuratedLink(schluessel: String): Boolean = schluessel in KONFLIKT_LINKS

    // Titles of the curated articles (decoded, with spaces) for the check at runtime; de null without a German article
    internal fun curatedDe(schluessel: String): String? =
        KONFLIKT_LINKS[schluessel]?.de?.takeIf { it.isNotBlank() }?.let { KonfliktArtikel.titleFromSlug(it) }

    internal fun curatedEn(schluessel: String): String? =
        KONFLIKT_LINKS[schluessel]?.en?.takeIf { it.isNotBlank() }?.let { KonfliktArtikel.titleFromSlug(it) }

    // Wikipedia link for a country's conflict series (since 1946): German or English conflict list
    fun wikiLinkForCountry(land: GlobusLand, deutsch: Boolean): String {
        val name = land.name(deutsch).trim()
        if (name.isBlank()) return if (deutsch) DE_LISTE_URL else EN_LISTE_URL
        return if (deutsch) {
            "https://de.wikipedia.org/w/index.php?search=" + URLEncoder.encode("$name Konflikt Krieg", "UTF-8")
        } else {
            "https://en.wikipedia.org/w/index.php?search=" + URLEncoder.encode("List of wars involving $name", "UTF-8")
        }
    }

    fun conflictListUrl(deutsch: Boolean): String = if (deutsch) DE_LISTE_URL else EN_LISTE_URL

    // ------------------------------------------------------------ Parsing the Wikipedia HTML pages (/wiki/...)

    // Reads the page HTML of the Wikipedia conflict list directly into a state.
    fun parseConflictPage(html: String, sprache: String, jetzt: Long): Stand? = runCatching {
        if (html.isBlank()) return null
        val eintraege = parseHtml(html, sprache)
        if (eintraege.isEmpty()) null
        else Stand(jetzt, sprache, if (sprache == "de") DE_LISTE_URL else EN_LISTE_URL, eintraege)
    }.getOrNull()

    private val BLOCK = Regex("""(?is)<h([2-4])[^>]*>(.*?)</h\1>|<table[^>]*class="[^"]*wikitable[^"]*"[^>]*>(.*?)</table>""")
    private val ZEILE = Regex("""(?is)<tr[^>]*>(.*?)</tr>""")
    private val ZELLE = Regex("""(?is)<t([dh])[^>]*>(.*?)</t\1>""")
    // Depending on the response format, links appear as "/wiki/Title", "./Title" or with the full address in the href
    private val LINK = Regex("""(?is)<a\b[^>]*href="((?:https?://[a-z.]*wikipedia\.org)?(?:/wiki/|\./)[^"#?]+)"[^>]*>(.*?)</a>""")
    private val KOMMENTAR = Regex("""(?s)<!--.*?-->""")
    private val DATA_MW = Regex("""\sdata-mw=(?:'[^']*'|"[^"]*")""")
    private val KLAMMER_ZUSATZ = Regex("""\s*\([^)]*\)""")
    private val LISTEN_ANFANG = Regex("""(?is)<li\b[^>]*>""")
    private val LISTEN_ENDE = Regex("""(?is)<ul\b|<li\b|</li>|</ul>""")
    private val JAHR = Regex("""\b(19\d{2}|20\d{2})\b""")
    private val TAGS = Regex("""(?is)<(sup|style|script)[^>]*>.*?</\1>|<[^>]+>""")
    private val KLAMMER_REF = Regex("""\[[^\]]*]""")

    fun parseHtml(html: String, sprache: String): List<Eintrag> {
        val aus = ArrayList<Eintrag>()
        val gesehen = HashSet<String>()
        var aktuelleIntensitaet = INT_UNBEKANNT
        var aktuelleRegion = ""

        for (m in BLOCK.findAllSparingly(html)) {
            val ueberschrift = m.groupValues[2]
            val tabelle = m.groupValues[3]
            if (ueberschrift.isNotBlank()) {
                val kopf = toPlainText(ueberschrift)
                detectIntensity(kopf)?.let { aktuelleIntensitaet = it }
                detectRegion(kopf)?.let { aktuelleRegion = it }
                continue
            }
            if (tabelle.isBlank()) continue

            var spalten: Map<String, Int> = emptyMap()
            for (tr in ZEILE.findAllSparingly(tabelle)) {
                val zellen = ZELLE.findAll(tr.groupValues[1]).toList()
                if (zellen.isEmpty()) continue
                val istKopf = zellen.all { it.groupValues[1].equals("h", ignoreCase = true) }
                if (istKopf) {
                    spalten = detectColumns(zellen.map { toPlainText(it.groupValues[2]) })
                    continue
                }
                if (spalten.isEmpty()) continue
                val inhalte = zellen.map { it.groupValues[2] }
                val eintrag = buildHtmlEntry(inhalte, spalten, sprache, aktuelleIntensitaet, aktuelleRegion) ?: continue
                val schluessel = norm(eintrag.name)
                if (schluessel.isNotEmpty() && gesehen.add(schluessel)) aus += eintrag
            }
        }
        return aus
    }

    private fun detectColumns(koepfe: List<String>): Map<String, Int> {
        val m = HashMap<String, Int>()
        koepfe.forEachIndexed { idx, roh ->
            val k = roh.lowercase()
            when {
                "start" in k || "beginn" in k || "seit" in k || "jahr" in k -> if ("beginn" !in m) m["beginn"] = idx
                "conflict" in k || "konflikt" in k || "name" in k || "krieg" in k -> if ("name" !in m) m["name"] = idx
                "continent" in k || "kontinent" in k || "region" in k -> if ("region" !in m) m["region"] = idx
                "location" in k || "country" in k || "staat" in k || "land" in k || "länder" in k || "beteiligt" in k -> if ("laender" !in m) m["laender"] = idx
                "intens" in k || "art" in k || "typ" in k || "tote" in k || "fatalit" in k || "casualt" in k -> if ("intensitaet" !in m) m["intensitaet"] = idx
            }
        }
        // Only tables with name and start (or region and country) are conflict lists, rankings with death tolls are not
        if (koepfe.any { k -> k.trim().lowercase().let { it == "rank" || it == "rang" || it == "platz" || it == "#" } }) return emptyMap()
        return if ("name" in m && ("beginn" in m || ("region" in m && "laender" in m))) m else emptyMap()
    }

    private fun buildHtmlEntry(
        zellen: List<String>, spalten: Map<String, Int>, sprache: String,
        abschnittsIntensitaet: String, abschnittsRegion: String,
    ): Eintrag? {
        val nameHtml = spalten["name"]?.let { zellen.getOrNull(it) } ?: return null
        val kopfHtml = conflictHeading(nameHtml)
        val nameLink = firstArticleLink(kopfHtml, sprache) ?: firstArticleLink(nameHtml, sprache)
        val name = cleanConflictTitle(kopfHtml).ifBlank { nameLink?.second.orEmpty() }.trim()
        if (name.length < 3 || name.length > 140) return null
        val url = nameLink?.first ?: constructedWikiUrl(name, sprache)

        val beginnRoh = spalten["beginn"]?.let { zellen.getOrNull(it) }?.let(::toPlainText).orEmpty()
        val beginn = JAHR.find(beginnRoh)?.groupValues?.get(1).orEmpty()

        val region = spalten["region"]?.let { zellen.getOrNull(it) }?.let(::toPlainText)?.ifBlank { null } ?: abschnittsRegion

        val laenderHtml = spalten["laender"]?.let { zellen.getOrNull(it) }.orEmpty()
        val laender = extractCountriesHtml(laenderHtml)

        val intText = spalten["intensitaet"]?.let { zellen.getOrNull(it) }?.let(::toPlainText).orEmpty()
        val intensitaet = if (abschnittsIntensitaet != INT_UNBEKANNT) abschnittsIntensitaet
        else detectIntensity(intText) ?: INT_UNBEKANNT

        return Eintrag(
            name = name,
            region = region.take(60),
            beginn = beginn,
            intensitaet = intensitaet,
            url = url,
            sprache = sprache,
            laender = laender,
        )
    }

    // Turns an href (relative, absolute or /wiki/...) into the full article address; namespaces (File:, Category:) are null.
    private fun wikiArticleUrl(href: String, sprache: String): String? {
        val titel = when {
            "/wiki/" in href -> href.substringAfter("/wiki/")
            href.startsWith("./") -> href.removePrefix("./")
            else -> return null
        }
        if (titel.isBlank() || titel.contains(':')) return null
        return "https://$sprache.wikipedia.org/wiki/$titel"
    }

    private fun firstArticleLink(html: String, sprache: String): Pair<String, String>? {
        for (m in LINK.findAllSparingly(html)) {
            val url = wikiArticleUrl(m.groupValues[1], sprache) ?: continue
            val text = toPlainText(m.groupValues[2])
            if (text.length < 2) continue
            return url to text
        }
        return null
    }

    // The name cell of the Wikipedia list is a tree (parent conflict, sub-conflicts below). For the map only
    // the top level counts: the text of the first list item up to the first sublist.
    internal fun conflictHeading(zelleHtml: String): String {
        val html = zelleHtml.replace(KOMMENTAR, "").replace(DATA_MW, "")
        val start = LISTEN_ANFANG.find(html)
        val ab = if (start != null) html.substring(start.range.last + 1) else html
        val ende = LISTEN_ENDE.find(ab)
        return if (ende != null) ab.substring(0, ende.range.first) else ab
    }

    // Plain text without parenthetical additions like "( since 2022 )": one title per conflict
    internal fun cleanConflictTitle(html: String): String =
        toPlainText(html).replace(KLAMMER_ZUSATZ, "").replace(Regex("\\s+"), " ").trim().trimEnd('/', ',', ' ').trim()

    private val REGIONEN: List<Triple<String, String, String>> = listOf(
        // English, German, detection (lowercase)
        Triple("North America", "Nordamerika", "north america"),
        Triple("South America", "Südamerika", "south america"),
        Triple("Central America", "Mittelamerika", "central america"),
        Triple("North America", "Nordamerika", "nordamerika"),
        Triple("South America", "Südamerika", "südamerika"),
        Triple("South America", "Südamerika", "suedamerika"),
        Triple("Central America", "Mittelamerika", "mittelamerika"),
        Triple("Middle East", "Naher Osten", "middle east"),
        Triple("Middle East", "Naher Osten", "naher osten"),
        Triple("Middle East", "Naher Osten", "mittlerer osten"),
        Triple("Oceania", "Ozeanien", "oceania"),
        Triple("Oceania", "Ozeanien", "ozeanien"),
        Triple("Africa", "Afrika", "africa"),
        Triple("Africa", "Afrika", "afrika"),
        Triple("Asia", "Asien", "asia"),
        Triple("Asia", "Asien", "asien"),
        Triple("Europe", "Europa", "europe"),
        Triple("Europe", "Europa", "europa"),
        Triple("Americas", "Amerika", "americas"),
        Triple("Americas", "Amerika", "amerika"),
    )

    // Region in the app's language (the list delivers it in the language of the Wikipedia page)
    fun localizedRegion(region: String, deutsch: Boolean): String {
        val k = region.trim().lowercase()
        if (k.isEmpty()) return ""
        val t = REGIONEN.firstOrNull { it.third == k } ?: return region.trim()
        return if (deutsch) t.second else t.first
    }

    private fun extractCountriesHtml(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val links = LINK.findAllSparingly(html)
            .filter { wikiArticleUrl(it.groupValues[1], "en") != null }
            .map { toPlainText(it.groupValues[2]) }
            .filter { it.length >= 2 && !it.all { c -> c.isDigit() } }
            .distinct()
            .toList()
        if (links.isNotEmpty()) return links.take(8)
        return toPlainText(html).split(',', '/', '\n').map { it.trim() }.filter { it.length >= 2 }.distinct().take(8)
    }

    private fun detectIntensity(text: String): String? {
        val k = text.lowercase()
        return when {
            "major war" in k || "10,000" in k || "10.000" in k || "großer krieg" in k || "grosser krieg" in k -> INT_SCHWER
            "minor war" in k || "1,000–9,999" in k || "1,000-9,999" in k || "1.000–9.999" in k -> INT_KRIEG
            "minor" in k || "100–999" in k || "100-999" in k || "begrenzt" in k -> INT_BEGRENZT
            "skirmish" in k || "clashes" in k || "fewer than 100" in k || "scharmützel" in k || "scharmuetzel" in k -> INT_SCHARMUETZEL
            "war" in k || "1,000" in k || "1.000" in k || "krieg" in k -> INT_KRIEG
            else -> null
        }
    }

    // Recognises a region in a heading and returns it in the language of the page
    private fun detectRegion(text: String): String? {
        val k = text.trim().lowercase()
        val t = REGIONEN.firstOrNull { it.third in k } ?: return null
        val deutsch = t.third == t.second.lowercase() || t.third == "suedamerika" || t.third == "mittlerer osten"
        return if (deutsch) t.second else t.first
    }

    internal fun toPlainText(html: String): String {
        var t = html.replace(KOMMENTAR, "").replace(DATA_MW, "").replace(TAGS, " ").replace(KLAMMER_REF, "")
        t = t.replaceSparingly(Regex("&#([xX]?)([0-9a-fA-F]+);")) { m ->
            val z = m.groupValues[2].toIntOrNull(if (m.groupValues[1].isEmpty()) 10 else 16)
            if (z != null && z in 1..0xFFFF) z.toChar().toString() else " "
        }
        t = t.replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&ndash;", "-")
            .replace("&mdash;", "-")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    // ------------------------------------------------------------ Normalisation & UCDP reconciliation

    private val STOPPWOERTER = setOf(
        "the", "of", "in", "and", "or", "on", "to", "for", "at", "by", "from", "with", "vs",
        "war", "wars", "conflict", "conflicts", "civil", "insurgency", "crisis", "campaign", "rebellion", "border", "dispute", "skirmishes", "clashes", "present", "ongoing", "government",
        "der", "die", "das", "im", "in", "am", "und", "oder", "von", "seit", "gegen", "zwischen", "mit", "auf", "den",
        "krieg", "kriege", "konflikt", "konflikte", "buergerkrieg", "aufstand", "krise", "regierung", "militaer", "armee", "grenzkonflikt", "bandenkrieg",
    )

    fun norm(text: String): String {
        val ohneAkzent = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
            .replace("Ä", "ae").replace("Ö", "oe").replace("Ü", "ue")
        return ohneAkzent.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
    }

    internal fun coreKeywords(text: String): Set<String> =
        norm(text).split(' ')
            .filter { it.length >= 3 && it !in STOPPWOERTER && !it.all(Char::isDigit) }
            .map { stemOf(it) }
            .toSet()

    // Simple stem form for adjectives/country names (e.g. "sudanese" -> "sudan", "ukrainian" -> "ukrain", "russian" -> "russi")
    private fun stemOf(w: String): String = when {
        w.endsWith("ian") && w.length >= 6 -> w.dropLast(3)
        w.endsWith("ese") && w.length >= 6 -> w.dropLast(3)
        w.endsWith("isch") && w.length >= 7 -> w.dropLast(4)
        w.endsWith("ische") && w.length >= 8 -> w.dropLast(5)
        w.endsWith("ischer") && w.length >= 9 -> w.dropLast(6)
        w.endsWith("ischen") && w.length >= 9 -> w.dropLast(6)
        w.endsWith("s") && w.length >= 5 -> w.dropLast(1)
        else -> w
    }

    private fun slugFromUrl(url: String): String =
        url.substringAfter("/wiki/", "").substringBefore('#').substringBefore('?').lowercase()

    // Reconciles Wikipedia conflicts against existing UCDP conflicts and returns only additional/new conflicts.
    fun reconcile(
        wiki: List<Eintrag>,
        ucdp: Konflikte.Stand?,
        karte: GlobusKarte? = null,
        erklaerungen: LageErklaerungen.Datei? = null,
    ): List<Eintrag> {
        if (ucdp == null || ucdp.nachLand.isEmpty()) return wiki

        val ucdpSchluessel = ucdp.nachLand.values.flatten().map { it.seiteA + "|" + it.seiteB }.distinct()
        val bekannteSlugs = HashSet<String>()
        val ucdpTokenSaetze = ArrayList<Set<String>>()
        val ucdpLaenderNorm = HashSet<String>()

        for (s in ucdpSchluessel) {
            KONFLIKT_LINKS[s]?.let { p ->
                p.de?.let { bekannteSlugs += it.lowercase() }
                bekannteSlugs += p.en.lowercase()
            }
            val token = HashSet<String>()
            token += coreKeywords(s.replace("|", " "))
            erklaerungen?.konflikte?.get(s)?.let { t ->
                token += coreKeywords(t.tde)
                token += coreKeywords(t.ten)
            }
            if (token.isNotEmpty()) ucdpTokenSaetze += token
        }

        for (a3 in ucdp.nachLand.keys) {
            ucdpLaenderNorm += a3.lowercase()
            karte?.landByA3(a3)?.let { land ->
                ucdpLaenderNorm += norm(land.de)
                ucdpLaenderNorm += norm(land.en)
                ucdpLaenderNorm += Laenderrisiken.keyOf(land)
            }
            // Also derive from the UCDP government names in case no map was passed (e.g. in tests)
            for (k in ucdp.nachLand[a3].orEmpty()) {
                for (seite in listOf(k.seiteA, k.seiteB)) {
                    if (seite.startsWith("Government of ")) {
                        val landName = seite.removePrefix("Government of ").substringBefore('(').trim()
                        ucdpLaenderNorm += norm(landName)
                    }
                }
            }
        }

        return wiki.filterNot { eintrag ->
            isInUcdp(eintrag, bekannteSlugs, ucdpTokenSaetze, ucdpLaenderNorm)
        }
    }

    private fun isInUcdp(
        eintrag: Eintrag,
        bekannteSlugs: Set<String>,
        ucdpTokenSaetze: List<Set<String>>,
        ucdpLaenderNorm: Set<String>,
    ): Boolean {
        // 1. Direct Wikipedia article matching
        val slug = slugFromUrl(eintrag.url)
        if (slug.isNotEmpty() && slug in bekannteSlugs) return true

        // 2. Check core words from conflict name and countries against UCDP conflicts
        val nameWoerter = coreKeywords(eintrag.name)
        val alleWoerter = nameWoerter + eintrag.laender.flatMap { coreKeywords(it) }
        if (alleWoerter.isEmpty()) return false

        for (ucdpWoerter in ucdpTokenSaetze) {
            val treffer = alleWoerter.count { w -> ucdpWoerter.any { u -> w == u || (w.length >= 4 && u.length >= 4 && (w.startsWith(u) || u.startsWith(w))) } }
            if (treffer >= 2) return true
            // Single unambiguous conflict/place name (e.g. "Gaza", "Boko", "Haiti", "Myanmar", "Sudan", "Ukraine")
            if (treffer == 1 && nameWoerter.size == 1 && eintrag.laender.any { norm(it) in ucdpLaenderNorm }) return true
        }
        return false
    }

    // Filters additional Wikipedia conflicts that concern a particular country (for country pages).
    fun conflictsForCountry(eintraege: List<Eintrag>, land: GlobusLand): List<Eintrag> {
        val namen = (Laenderrisiken.keyOf(land) + listOf(norm(land.de), norm(land.en))).filter { it.length >= 3 }.toSet()
        return eintraege.filter { e ->
            e.laender.any { norm(it) in namen } || namen.any { n -> n in norm(e.name) }
        }
    }
}
