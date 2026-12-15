package app.tryfolio.engine

import kotlinx.serialization.Serializable
import java.net.URLEncoder
import java.text.Normalizer

// Wikipedia-Links zu UCDP-Konflikten sowie Live-Abruf und Abgleich laufender bewaffneter Konflikte direkt
// aus den erlaubten Wikipedia-HTML-Seiten unter /wiki/ ("List of ongoing armed conflicts" / "Liste von Kriegen und bewaffneten Konflikten").
// Extrahiert strikt nur Fakten und Titel (Konfliktname, Region, Beginn, Intensitaet, Seitenlink), keinen Fliesstext (CC BY-SA 4.0).
object KonfliktWiki {
    const val EN_LISTE_URL = "https://en.wikipedia.org/wiki/List_of_ongoing_armed_conflicts"
    const val DE_LISTE_URL = "https://de.wikipedia.org/wiki/Liste_der_andauernden_Kriege_und_bewaffneten_Konflikte"

    // 24 Stunden Zwischenspeicher, 2 Sekunden Pause zwischen Requests
    const val GUELTIG_MS = 24L * 3_600_000L
    const val PAUSE_MS = 2_000L

    // Intensitaetsstufen der Wikipedia-Tabelle (Fakten, kein Fliesstext)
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

    // ------------------------------------------------------------ Wikipedia-Links fuer UCDP-Konflikte

    private class WikiPaar(val de: String?, val en: String)

    private fun deUrl(slug: String) = "https://de.wikipedia.org/wiki/$slug"
    private fun enUrl(slug: String) = "https://en.wikipedia.org/wiki/$slug"

    // Kuratierte Zuordnung aller UCDP-Konfliktschluessel ("SeiteA|SeiteB") zu deutschen (bevorzugt) und englischen Wikipedia-Artikeln.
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

    // Adresse, die der Parser fuer eine Zeile der Liste ohne Artikellink aus dem Namen baut (Rotlink oder Text ohne Link)
    internal fun gebauteAdresse(name: String, sprache: String): String =
        "https://$sprache.wikipedia.org/wiki/" + URLEncoder.encode(name.replace(' ', '_'), "UTF-8")

    // [0.88] Zeile der deutschen Liste ohne bestaetigten Artikel: die Adresse ist aus dem Namen gebaut, der Artikel kann fehlen.
    // Englische Zeilen und echte Links bleiben, wie sie sind.
    fun ohneArtikelLink(e: Eintrag): Boolean = e.sprache == "de" && (e.url.isBlank() || e.url == gebauteAdresse(e.name, "de"))

    // Suche im englischen Wikipedia nach dem Namen einer Zeile, wenn kein Artikel gefunden wurde (nie ein toter Link)
    fun englischeSuche(name: String): String =
        "https://en.wikipedia.org/w/index.php?search=" + URLEncoder.encode(KonfliktArtikel.listenSuchbegriff(name), "UTF-8")

    // Passender Wikipedia-Link fuer einen UCDP-Konfliktschluessel ("SeiteA|SeiteB"): deutsch bevorzugt, sonst englisch.
    // Fuer unbekannte zukuenftige Konflikte ein sauberer Rueckfall auf die Wikipedia-Suche bzw. Konfliktliste.
    fun wikiLink(schluessel: String, deutsch: Boolean): String {
        val paar = KONFLIKT_LINKS[schluessel]
        if (paar != null) {
            return if (deutsch && !paar.de.isNullOrBlank()) deUrl(paar.de) else enUrl(paar.en)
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

    fun hatKuratiertenLink(schluessel: String): Boolean = schluessel in KONFLIKT_LINKS

    // Titel der kuratierten Artikel (entkodiert, mit Leerzeichen) fuer die Pruefung zur Laufzeit; de null ohne deutschen Artikel
    internal fun kuratiertDe(schluessel: String): String? =
        KONFLIKT_LINKS[schluessel]?.de?.takeIf { it.isNotBlank() }?.let { KonfliktArtikel.titelAusSlug(it) }

    internal fun kuratiertEn(schluessel: String): String? =
        KONFLIKT_LINKS[schluessel]?.en?.takeIf { it.isNotBlank() }?.let { KonfliktArtikel.titelAusSlug(it) }

    // Wikipedia-Link fuer die Konfliktreihe eines Landes (seit 1946): deutsche oder englische Konfliktliste
    fun wikiLinkFuerLand(land: GlobusLand, deutsch: Boolean): String {
        val name = land.name(deutsch).trim()
        if (name.isBlank()) return if (deutsch) DE_LISTE_URL else EN_LISTE_URL
        return if (deutsch) {
            "https://de.wikipedia.org/w/index.php?search=" + URLEncoder.encode("$name Konflikt Krieg", "UTF-8")
        } else {
            "https://en.wikipedia.org/w/index.php?search=" + URLEncoder.encode("List of wars involving $name", "UTF-8")
        }
    }

    fun listeUrl(deutsch: Boolean): String = if (deutsch) DE_LISTE_URL else EN_LISTE_URL

    // ------------------------------------------------------------ Parsing der Wikipedia-HTML-Seiten (/wiki/...)

    // Liest das Seiten-HTML der Wikipedia-Konfliktliste direkt in einen Stand ein.
    fun parseSeite(html: String, sprache: String, jetzt: Long): Stand? = runCatching {
        if (html.isBlank()) return null
        val eintraege = parseHtml(html, sprache)
        if (eintraege.isEmpty()) null
        else Stand(jetzt, sprache, if (sprache == "de") DE_LISTE_URL else EN_LISTE_URL, eintraege)
    }.getOrNull()

    private val BLOCK = Regex("""(?is)<h([2-4])[^>]*>(.*?)</h\1>|<table[^>]*class="[^"]*wikitable[^"]*"[^>]*>(.*?)</table>""")
    private val ZEILE = Regex("""(?is)<tr[^>]*>(.*?)</tr>""")
    private val ZELLE = Regex("""(?is)<t([dh])[^>]*>(.*?)</t\1>""")
    // Links stehen je nach Antwortformat als "/wiki/Titel", "./Titel" oder mit voller Adresse im href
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

        for (m in BLOCK.findAllSparsam(html)) {
            val ueberschrift = m.groupValues[2]
            val tabelle = m.groupValues[3]
            if (ueberschrift.isNotBlank()) {
                val kopf = klartext(ueberschrift)
                erkenneIntensitaet(kopf)?.let { aktuelleIntensitaet = it }
                erkenneRegion(kopf)?.let { aktuelleRegion = it }
                continue
            }
            if (tabelle.isBlank()) continue

            var spalten: Map<String, Int> = emptyMap()
            for (tr in ZEILE.findAllSparsam(tabelle)) {
                val zellen = ZELLE.findAll(tr.groupValues[1]).toList()
                if (zellen.isEmpty()) continue
                val istKopf = zellen.all { it.groupValues[1].equals("h", ignoreCase = true) }
                if (istKopf) {
                    spalten = erkenneSpalten(zellen.map { klartext(it.groupValues[2]) })
                    continue
                }
                if (spalten.isEmpty()) continue
                val inhalte = zellen.map { it.groupValues[2] }
                val eintrag = baueHtmlEintrag(inhalte, spalten, sprache, aktuelleIntensitaet, aktuelleRegion) ?: continue
                val schluessel = norm(eintrag.name)
                if (schluessel.isNotEmpty() && gesehen.add(schluessel)) aus += eintrag
            }
        }
        return aus
    }

    private fun erkenneSpalten(koepfe: List<String>): Map<String, Int> {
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
        // Nur Tabellen mit Name und Beginn (oder Region und Land) sind Konfliktlisten, Ranglisten mit Todeszahlen nicht
        if (koepfe.any { k -> k.trim().lowercase().let { it == "rank" || it == "rang" || it == "platz" || it == "#" } }) return emptyMap()
        return if ("name" in m && ("beginn" in m || ("region" in m && "laender" in m))) m else emptyMap()
    }

    private fun baueHtmlEintrag(
        zellen: List<String>, spalten: Map<String, Int>, sprache: String,
        abschnittsIntensitaet: String, abschnittsRegion: String,
    ): Eintrag? {
        val nameHtml = spalten["name"]?.let { zellen.getOrNull(it) } ?: return null
        val kopfHtml = konfliktKopf(nameHtml)
        val nameLink = ersteArtikelLink(kopfHtml, sprache) ?: ersteArtikelLink(nameHtml, sprache)
        val name = saubererTitel(kopfHtml).ifBlank { nameLink?.second.orEmpty() }.trim()
        if (name.length < 3 || name.length > 140) return null
        val url = nameLink?.first ?: gebauteAdresse(name, sprache)

        val beginnRoh = spalten["beginn"]?.let { zellen.getOrNull(it) }?.let(::klartext).orEmpty()
        val beginn = JAHR.find(beginnRoh)?.groupValues?.get(1).orEmpty()

        val region = spalten["region"]?.let { zellen.getOrNull(it) }?.let(::klartext)?.ifBlank { null } ?: abschnittsRegion

        val laenderHtml = spalten["laender"]?.let { zellen.getOrNull(it) }.orEmpty()
        val laender = extrahiereLaenderHtml(laenderHtml)

        val intText = spalten["intensitaet"]?.let { zellen.getOrNull(it) }?.let(::klartext).orEmpty()
        val intensitaet = if (abschnittsIntensitaet != INT_UNBEKANNT) abschnittsIntensitaet
        else erkenneIntensitaet(intText) ?: INT_UNBEKANNT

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

    // Macht aus einem href (relativ, absolut oder /wiki/...) die volle Artikeladresse; Namensraeume (File:, Category:) sind null.
    private fun artikelUrl(href: String, sprache: String): String? {
        val titel = when {
            "/wiki/" in href -> href.substringAfter("/wiki/")
            href.startsWith("./") -> href.removePrefix("./")
            else -> return null
        }
        if (titel.isBlank() || titel.contains(':')) return null
        return "https://$sprache.wikipedia.org/wiki/$titel"
    }

    private fun ersteArtikelLink(html: String, sprache: String): Pair<String, String>? {
        for (m in LINK.findAllSparsam(html)) {
            val url = artikelUrl(m.groupValues[1], sprache) ?: continue
            val text = klartext(m.groupValues[2])
            if (text.length < 2) continue
            return url to text
        }
        return null
    }

    // Die Namenszelle der Wikipedia-Liste ist ein Baum (Oberkonflikt, darunter Teilkonflikte). Fuer die Karte zaehlt
    // nur die oberste Ebene: der Text des ersten Listenpunkts bis zur ersten Unterliste.
    internal fun konfliktKopf(zelleHtml: String): String {
        val html = zelleHtml.replace(KOMMENTAR, "").replace(DATA_MW, "")
        val start = LISTEN_ANFANG.find(html)
        val ab = if (start != null) html.substring(start.range.last + 1) else html
        val ende = LISTEN_ENDE.find(ab)
        return if (ende != null) ab.substring(0, ende.range.first) else ab
    }

    // Klartext ohne Klammerzusaetze wie "( since 2022 )": ein Titel je Konflikt
    internal fun saubererTitel(html: String): String =
        klartext(html).replace(KLAMMER_ZUSATZ, "").replace(Regex("\\s+"), " ").trim().trimEnd('/', ',', ' ').trim()

    private val REGIONEN: List<Triple<String, String, String>> = listOf(
        // englisch, deutsch, Erkennung (klein)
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

    // Region in der Sprache der App (die Liste liefert sie in der Sprache der Wikipedia-Seite)
    fun regionLokal(region: String, deutsch: Boolean): String {
        val k = region.trim().lowercase()
        if (k.isEmpty()) return ""
        val t = REGIONEN.firstOrNull { it.third == k } ?: return region.trim()
        return if (deutsch) t.second else t.first
    }

    private fun extrahiereLaenderHtml(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val links = LINK.findAllSparsam(html)
            .filter { artikelUrl(it.groupValues[1], "en") != null }
            .map { klartext(it.groupValues[2]) }
            .filter { it.length >= 2 && !it.all { c -> c.isDigit() } }
            .distinct()
            .toList()
        if (links.isNotEmpty()) return links.take(8)
        return klartext(html).split(',', '/', '\n').map { it.trim() }.filter { it.length >= 2 }.distinct().take(8)
    }

    private fun erkenneIntensitaet(text: String): String? {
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

    // Erkennt eine Region in einer Ueberschrift und gibt sie in der Sprache der Seite zurueck
    private fun erkenneRegion(text: String): String? {
        val k = text.trim().lowercase()
        val t = REGIONEN.firstOrNull { it.third in k } ?: return null
        val deutsch = t.third == t.second.lowercase() || t.third == "suedamerika" || t.third == "mittlerer osten"
        return if (deutsch) t.second else t.first
    }

    internal fun klartext(html: String): String {
        var t = html.replace(KOMMENTAR, "").replace(DATA_MW, "").replace(TAGS, " ").replace(KLAMMER_REF, "")
        t = t.replaceSparsam(Regex("&#([xX]?)([0-9a-fA-F]+);")) { m ->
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

    // ------------------------------------------------------------ Normalisierung & UCDP-Abgleich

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

    internal fun kernwoerter(text: String): Set<String> =
        norm(text).split(' ')
            .filter { it.length >= 3 && it !in STOPPWOERTER && !it.all(Char::isDigit) }
            .map { stamm(it) }
            .toSet()

    // Einfache Stammform fuer Adjektive/Laendernamen (z.B. "sudanese" -> "sudan", "ukrainian" -> "ukrain", "russian" -> "russi")
    private fun stamm(w: String): String = when {
        w.endsWith("ian") && w.length >= 6 -> w.dropLast(3)
        w.endsWith("ese") && w.length >= 6 -> w.dropLast(3)
        w.endsWith("isch") && w.length >= 7 -> w.dropLast(4)
        w.endsWith("ische") && w.length >= 8 -> w.dropLast(5)
        w.endsWith("ischer") && w.length >= 9 -> w.dropLast(6)
        w.endsWith("ischen") && w.length >= 9 -> w.dropLast(6)
        w.endsWith("s") && w.length >= 5 -> w.dropLast(1)
        else -> w
    }

    private fun slugAusUrl(url: String): String =
        url.substringAfter("/wiki/", "").substringBefore('#').substringBefore('?').lowercase()

    // Gleicht Wikipedia-Konflikte gegen bestehende UCDP-Konflikte ab und liefert nur zusaetzliche/neue Konflikte zurueck.
    fun abgleichen(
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
            token += kernwoerter(s.replace("|", " "))
            erklaerungen?.konflikte?.get(s)?.let { t ->
                token += kernwoerter(t.tde)
                token += kernwoerter(t.ten)
            }
            if (token.isNotEmpty()) ucdpTokenSaetze += token
        }

        for (a3 in ucdp.nachLand.keys) {
            ucdpLaenderNorm += a3.lowercase()
            karte?.nachA3(a3)?.let { land ->
                ucdpLaenderNorm += norm(land.de)
                ucdpLaenderNorm += norm(land.en)
                ucdpLaenderNorm += Laenderrisiken.schluessel(land)
            }
            // Auch aus den UCDP-Regierungsnamen ableiten, falls keine Karte uebergeben wurde (z.B. im Test)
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
            istInUcdp(eintrag, bekannteSlugs, ucdpTokenSaetze, ucdpLaenderNorm)
        }
    }

    private fun istInUcdp(
        eintrag: Eintrag,
        bekannteSlugs: Set<String>,
        ucdpTokenSaetze: List<Set<String>>,
        ucdpLaenderNorm: Set<String>,
    ): Boolean {
        // 1. Direkter Wikipedia-Artikel-Abgleich
        val slug = slugAusUrl(eintrag.url)
        if (slug.isNotEmpty() && slug in bekannteSlugs) return true

        // 2. Kernwoerter aus Konfliktname und Laendern gegen UCDP-Konflikte pruefen
        val nameWoerter = kernwoerter(eintrag.name)
        val alleWoerter = nameWoerter + eintrag.laender.flatMap { kernwoerter(it) }
        if (alleWoerter.isEmpty()) return false

        for (ucdpWoerter in ucdpTokenSaetze) {
            val treffer = alleWoerter.count { w -> ucdpWoerter.any { u -> w == u || (w.length >= 4 && u.length >= 4 && (w.startsWith(u) || u.startsWith(w))) } }
            if (treffer >= 2) return true
            // Einzelner eindeutiger Konflikt-/Ortsname (z.B. "Gaza", "Boko", "Haiti", "Myanmar", "Sudan", "Ukraine")
            if (treffer == 1 && nameWoerter.size == 1 && eintrag.laender.any { norm(it) in ucdpLaenderNorm }) return true
        }
        return false
    }

    // Filtert Wikipedia-Zusatzkonflikte, die ein bestimmtes Land betreffen (fuer Laenderseiten).
    fun fuerLand(eintraege: List<Eintrag>, land: GlobusLand): List<Eintrag> {
        val namen = (Laenderrisiken.schluessel(land) + listOf(norm(land.de), norm(land.en))).filter { it.length >= 3 }.toSet()
        return eintraege.filter { e ->
            e.laender.any { norm(it) in namen } || namen.any { n -> n in norm(e.name) }
        }
    }
}
