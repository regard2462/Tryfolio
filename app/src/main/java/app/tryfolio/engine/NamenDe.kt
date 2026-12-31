package app.tryfolio.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

// German names for parties, courts and authorities in the country sheets, assignment of the governing parties to the
// seat distribution, election dates and missing finance ministries. Pure logic without UI.
//
// Names: only exact hits (country and English name) or clearly defined patterns ("Supreme Court of <Land>"). What does not fit
// stays unchanged (proper names, national language). The file applies to all countries; extensions come as a line in the tables.
object NamenDe {

    // ------------------------------------------------------------ Parties (country|English name)

    private val PARTEIEN: Map<String, String> = mapOf(
        "MMR|Union Solidarity and Development Party (USDP)" to "Partei für Union, Solidarität und Entwicklung (USDP)",
        "LBY|Government of National Unity" to "Regierung der Nationalen Einheit", "LBY|Government of National Stability" to "Regierung der Nationalen Stabilität",
        "USA|Republican Party" to "Republikanische Partei", "USA|Democratic Party" to "Demokratische Partei",
        "DEU|Christian Democratic Union (CDU)" to "Christlich Demokratische Union (CDU)",
        "DEU|Christian Social Union of Bavaria (CSU)" to "Christlich-Soziale Union in Bayern (CSU)",
        "DEU|Social Democratic Party (SPD)" to "Sozialdemokratische Partei (SPD)", "DEU|Social Democratic Party" to "Sozialdemokratische Partei (SPD)",
        "DEU|Alternative for Germany (AfD)" to "Alternative für Deutschland (AfD)", "DEU|Green Party" to "Bündnis 90/Die Grünen",
        "DEU|Left Party (Die Linke)" to "Die Linke", "DEU|Free Democratic Party (FDP)" to "Freie Demokratische Partei (FDP)",
        "DEU|Free Democratic Party" to "Freie Demokratische Partei (FDP)",
        "DEU|Sahra Wagenknecht Alliance (BSW)" to "Bündnis Sahra Wagenknecht (BSW)",
        "JPN|Liberal Democratic Party (LDP)" to "Liberaldemokratische Partei (LDP)", "JPN|Liberal Democratic Party" to "Liberaldemokratische Partei (LDP)",
        "JPN|Constitutional Democratic Party of Japan" to "Konstitutionell-Demokratische Partei Japans",
        "JPN|Nippon Ishin (Japan Innovation Party)" to "Nippon Ishin (Japanische Erneuerungspartei)",
        "JPN|Democratic Party for the People" to "Demokratische Partei für das Volk",
        "JPN|Japanese Communist Party" to "Kommunistische Partei Japans",
        "IND|Indian National Congress (INC)" to "Indischer Nationalkongress (INC)", "IND|Indian National Congress" to "Indischer Nationalkongress (INC)",
        "GBR|Labour Party" to "Labour-Partei", "GBR|Conservative Party" to "Konservative Partei", "GBR|Liberal Democrats" to "Liberaldemokraten",
        "GBR|Scottish National Party" to "Schottische Nationalpartei (SNP)",
        "FRA|National Rally (RN)" to "Rassemblement National (RN)", "FRA|The Republicans (LR)" to "Die Republikaner (LR)",
        "FRA|Ensemble (presidential majority)" to "Ensemble (Präsidentenmehrheit)", "FRA|Socialist Party" to "Sozialistische Partei",
        "ITA|Five Star Movement (M5s)" to "Fünf-Sterne-Bewegung (M5S)",
        "ESP|People's Party (PP)" to "Volkspartei (PP)", "ESP|Spanish Socialist Workers' Party (PSOE)" to "Sozialistische Arbeiterpartei Spaniens (PSOE)",
        "CAN|Liberal Party" to "Liberale Partei", "CAN|Conservative Party" to "Konservative Partei",
        "CAN|New Democratic Party (NDP)" to "Neue Demokratische Partei (NDP)",
        "AUS|Australian Labor Party (ALP)" to "Australische Labor-Partei (ALP)", "AUS|Liberal National coalition" to "Liberal-Nationale Koalition",
        "BRA|Workers' Party (PT)" to "Arbeiterpartei (PT)", "BRA|Liberal Party (PL)" to "Liberale Partei (PL)",
        "BRA|Brazilian Democratic Movement (MDB)" to "Brasilianische Demokratische Bewegung (MDB)",
        "BRA|Social Democratic Party (PSD)" to "Sozialdemokratische Partei (PSD)", "BRA|Progressive Party (PP)" to "Progressive Partei (PP)",
        "CHN|Chinese Communist Party" to "Kommunistische Partei Chinas", "CHN|Communist Party of China" to "Kommunistische Partei Chinas",
        "RUS|United Russia" to "Geeintes Russland", "RUS|A Just Russia" to "Gerechtes Russland",
        "RUS|Communist Party (KPRF)" to "Kommunistische Partei (KPRF)", "RUS|Liberal Democratic Party of Russia (LDPR)" to "Liberal-Demokratische Partei Russlands (LDPR)",
        "TUR|Justice and Development Party (Ak Party)" to "Partei für Gerechtigkeit und Aufschwung (AKP)",
        "TUR|Republican People's Party (CHP)" to "Republikanische Volkspartei (CHP)", "TUR|Nationalist Action Party (MHP)" to "Partei der Nationalistischen Bewegung (MHP)",
        "KOR|Democratic Party of Korea" to "Demokratische Partei Koreas", "KOR|People Power Party" to "Partei der Volksmacht",
        "ZAF|African National Congress" to "Afrikanischer Nationalkongress (ANC)", "ZAF|Democratic Alliance" to "Demokratische Allianz (DA)",
        "CHE|Swiss People's Party (SVP/UDC)" to "Schweizerische Volkspartei (SVP)", "CHE|Socialist Party (SP/PS)" to "Sozialdemokratische Partei (SP)",
        "CHE|Centre Party" to "Die Mitte", "CHE|Green Party (GPS/PES)" to "Grüne Partei (GPS)", "CHE|Liberal Green Party (GLP/PVL)" to "Grünliberale Partei (GLP)",
        "CHE|FDP/The Liberals (FDP/PLR)" to "FDP.Die Liberalen (FDP)",
        "AUT|Freedom Party (FPÖ)" to "Freiheitliche Partei (FPÖ)", "AUT|People's Party (ÖVP)" to "Volkspartei (ÖVP)",
        "AUT|Social Democratic Party (SPÖ)" to "Sozialdemokratische Partei (SPÖ)", "AUT|Greens" to "Die Grünen",
        "NLD|Party for Freedom (PVV)" to "Partei für die Freiheit (PVV)", "NLD|People's Party for Freedom and Democracy (VVD)" to "Volkspartei für Freiheit und Demokratie (VVD)",
        "NLD|Christian Democratic Appeal (CDA)" to "Christlich-Demokratischer Aufruf (CDA)", "NLD|Democrats 66 (D66)" to "Demokraten 66 (D66)",
        "MEX|National Regeneration Movement (MORENA)" to "Bewegung der Nationalen Erneuerung (MORENA)",
        "MEX|National Action Party (PAN)" to "Partei der Nationalen Aktion (PAN)", "MEX|Institutional Revolutionary Party (PRI)" to "Partei der Institutionellen Revolution (PRI)",
        "NAM|SWAPO Party" to "SWAPO", "NAM|SWAPO" to "SWAPO",
        "POL|Law and Justice (PiS)" to "Recht und Gerechtigkeit (PiS)", "POL|Civic Coalition (KO)" to "Bürgerkoalition (KO)",
    )

    // A name of the government or seat distribution in German; null if no exact hit
    fun germanPartyName(en: String, a3: String): String? {
        PARTEIEN["$a3|$en"]?.let { return it }
        // Federal and party alliance of India: "NDA (BJP, ...)"
        if (a3 == "IND" && en.startsWith("NDA")) {
            val inhalt = en.substringAfter('(', "").substringBeforeLast(')', "")
            return "Nationale Demokratische Allianz (NDA)" + if (inhalt.isNotBlank()) ": $inhalt" else ""
        }
        return partyPattern(en)
    }

    // General rule for names of the form "<adjective> Party" with optional abbreviation: "Social Democratic Party (SPD)" becomes
    // "Sozialdemokratische Partei (SPD)". Only if the adjective is in the table; proper names and everything else stay unchanged.
    private val PARTEI_ADJEKTIV: Map<String, String> = mapOf(
        "Social Democratic" to "Sozialdemokratische", "Democratic" to "Demokratische", "Liberal" to "Liberale", "Conservative" to "Konservative",
        "Green" to "Grüne", "Socialist" to "Sozialistische", "Communist" to "Kommunistische", "Christian Democratic" to "Christlich-Demokratische",
        "National" to "Nationale", "Progressive" to "Progressive", "Republican" to "Republikanische", "Centre" to "Zentrumspartei",
        "Liberal Democratic" to "Liberaldemokratische", "Christian" to "Christliche", "Labour" to "Labour", "Workers'" to "Arbeiter",
        "People's" to "Volks", "Freedom" to "Freiheits", "Justice" to "Gerechtigkeits", "Unity" to "Einheits", "Patriotic" to "Patriotische",
        "Islamic" to "Islamische", "Nationalist" to "Nationalistische", "Reform" to "Reform", "Agrarian" to "Agrar", "Peasant" to "Bauern",
    )
    private val PARTEI_MUSTER = Regex("^(.+?) Party(?: \\((.*)\\))?$")

    private fun partyPattern(en: String): String? {
        val m = PARTEI_MUSTER.matchEntire(en) ?: return null
        val de = PARTEI_ADJEKTIV[m.groupValues[1]] ?: return null
        val kern = when (de) {
            "Zentrumspartei" -> de
            "Labour", "Arbeiter", "Volks", "Freiheits", "Gerechtigkeits", "Einheits", "Reform", "Agrar", "Bauern" ->
                if (de == "Labour" || de == "Reform") "$de-Partei" else "${de}partei"
            else -> "$de Partei"
        }
        val kuerzel = m.groupValues[2]
        return if (kuerzel.isNotEmpty()) "$kern ($kuerzel)" else kern
    }

    // ------------------------------------------------------------ Courts

    private val GERICHTE: Map<String, String> = mapOf(
        "US Supreme Court" to "Oberster Gerichtshof der Vereinigten Staaten", "Federal Court of Justice" to "Bundesgerichtshof",
        "Supreme Court" to "Oberster Gerichtshof", "Supreme Court of Justice" to "Oberster Gerichtshof", "Court of Appeal" to "Berufungsgericht",
        "Court of Cassation" to "Kassationshof", "Supreme Court of Cassation" to "Oberster Kassationshof", "Constitutional Court" to "Verfassungsgericht",
        "Federal Supreme Court" to "Bundesgerichtshof", "High Court" to "Hoher Gerichtshof", "Supreme People's Court" to "Oberstes Volksgericht",
        "People's Supreme Court" to "Oberstes Volksgericht", "Supreme Court of Appeals" to "Oberster Berufungsgerichtshof",
        "Supreme Court of Judicature" to "Oberster Gerichtshof", "Supreme Court of the Republic" to "Oberster Gerichtshof der Republik",
        "Supreme Federal Court" to "Oberstes Bundesgericht", "National Court of Justice" to "Nationaler Gerichtshof",
        "Supreme Court of the Russian Federation" to "Oberstes Gericht der Russischen Föderation",
        "High Court of Australia" to "Oberster Gerichtshof von Australien",
        "Federal Constitutional Court" to "Bundesverfassungsgericht", "National Supreme Court" to "Nationaler Oberster Gerichtshof",
        "Supreme Court of the Union" to "Oberster Gerichtshof der Union",
    )

    fun germanCourtName(en: String, a3: String, landEn: String, landDe: String): String? {
        if (a3 == "CHE" && en == "Federal Supreme Court") return "Bundesgericht"
        GERICHTE[en]?.let { return it }
        countryPattern(en, "Supreme Court of ", landEn, landDe, "Oberster Gerichtshof von ")?.let { return it }
        countryPattern(en, "Court of Appeal of ", landEn, landDe, "Berufungsgericht von ")?.let { return it }
        countryPattern(en, "High Court of ", landEn, landDe, "Hoher Gerichtshof von ")?.let { return it }
        countryPattern(en, "Constitutional Court of ", landEn, landDe, "Verfassungsgericht von ")?.let { return it }
        return null
    }

    // "<prefix><country in English>" becomes "<German prefix><country in German>"; only for the country of the sheet
    private fun countryPattern(en: String, praefix: String, landEn: String, landDe: String, deutsch: String): String? {
        if (!en.startsWith(praefix) || landEn.isBlank() || landDe.isBlank()) return null
        val rest = en.removePrefix(praefix).removePrefix("the ")
        return if (rest.equals(landEn, ignoreCase = true)) deutsch + landDe else null
    }

    // ------------------------------------------------------------ Authorities

    private val BEHOERDEN: Map<String, String> = mapOf(
        "Federal Reserve" to "Federal Reserve (US-Notenbank)", "Securities and Exchange Commission" to "US-Börsenaufsicht",
        "New York Stock Exchange, Inc" to "New Yorker Börse", "Texas Stock Exchange" to "Texas-Börse",
        "Internal Revenue Service" to "US-Bundessteuerbehörde", "U.S. Census Bureau" to "US-Statistikamt (Census Bureau)",
        "Federal Statistical Office" to "Statistisches Bundesamt", "Swiss Federal Statistical Office" to "Bundesamt für Statistik",
        "Statistics Austria" to "Statistik Austria", "Central Bank of the Republic of Austria" to "Oesterreichische Nationalbank",
        "Financial Market Authority" to "Finanzmarktaufsicht", "Swiss National Bank" to "Schweizerische Nationalbank",
        "Swiss Financial Market Supervisory Authority" to "Eidgenössische Finanzmarktaufsicht",
        "Financial Services Agency" to "Finanzdienstleistungsagentur", "Statistics Bureau of Japan" to "Statistikamt Japans",
        "Bank of Japan" to "Bank von Japan", "Sapporo Securities Exchange" to "Wertpapierbörse Sapporo",
        "Ministry of Statistics and Programme Implementation" to "Ministerium für Statistik und Programmumsetzung",
        "National Stock Exchange of India" to "Nationale Börse Indiens",
        "Federal State Statistics Service" to "Föderaler Statistikdienst", "Central Bank of the Russian Federation" to "Zentralbank der Russischen Föderation",
        "Statistics Netherlands" to "Statistik Niederlande", "UK Statistics Authority" to "Britische Statistikbehörde",
        "His Majesty's Revenue & Customs" to "Britische Steuer- und Zollbehörde (HMRC)",
        "Australian Bureau of Statistics" to "Australisches Statistikamt", "Reserve Bank of Australia" to "Reserve Bank von Australien",
        "Canada Revenue Agency" to "Kanadische Steuerbehörde", "Statistics Canada" to "Statistik Kanada",
        "Central Bank of Brazil" to "Zentralbank von Brasilien", "Federal Revenues of Brazil" to "Bundessteuerbehörde Brasiliens",
        "Bank of France" to "Banque de France", "Bank of Italy" to "Banca d'Italia", "Bank of Spain" to "Banco de España",
        "Bank of Mexico" to "Banco de México", "Italian Revenue Agency" to "Agenzia delle Entrate",
        "Spanish Tax Agency (AEAT)" to "Spanische Steuerbehörde (AEAT)", "General Directorate of Public Finances" to "Generaldirektion für öffentliche Finanzen",
        "National Institut of Statistics" to "Nationales Statistikinstitut", "Statistics Korea" to "Statistikamt Südkoreas",
        "National Bureau of Statistics of China" to "Nationales Statistikamt Chinas", "People's Bank of China" to "Chinesische Volksbank",
        "China Securities Regulatory Commission" to "Chinesische Wertpapieraufsicht", "South African Reserve Bank" to "Südafrikanische Zentralbank",
        "Statistics South Africa" to "Statistik Südafrika", "Turkish Statistical Institute" to "Türkisches Statistikinstitut",
        "Capital Markets Board" to "Kapitalmarktrat", "Central Bank of the Republic of Türkiye" to "Zentralbank der Republik Türkei",
        "Financial Services Commission/Financial Supervisory Service" to "Finanzdienstleistungsaufsicht", "Korea Exchange (Stock Market)" to "Koreanische Börse",
        "Swiss Federal Tax Administration FTA" to "Eidgenössische Steuerverwaltung", "Nigerian Exchange Limited" to "Nigerianische Börse (NGX)",
        "Revenue and Customs Control Agency (ARCA)" to "Agentur für Steuer- und Zollkontrolle (ARCA)",
        "Bank of Namibia" to "Bank von Namibia", "Namibian Stock Exchange" to "Namibische Börse", "Central Bureau of Statistics" to "Zentrales Statistikbüro",
        "Bureau of Statistics" to "Statistikamt", "Department of Statistics" to "Statistikbehörde", "Statistics Department" to "Statistikabteilung",
        "Central Statistical Office" to "Zentrales Statistikamt", "National Statistical Office" to "Nationales Statistikamt",
        "National Statistics Office" to "Nationales Statistikamt", "National Bureau of Statistics" to "Nationales Statistikamt",
        "National Institute of Statistics" to "Nationales Statistikinstitut", "Securities Commission" to "Wertpapieraufsicht",
        "Financial Services Commission" to "Finanzdienstleistungsaufsicht", "Capital Markets Authority" to "Kapitalmarktaufsicht",
        "Capital Market Authority" to "Kapitalmarktaufsicht", "National Tax Service" to "Nationale Steuerbehörde",
        "General Directorate of Taxation" to "Generaldirektion für Steuern", "General Directorate of Internal Taxes" to "Generaldirektion für Steuern",
        "General Directorate of Revenues" to "Generaldirektion für Steuern", "Tax Administration Service" to "Steuerverwaltung",
        "Lao Statistics Bureau" to "Statistikamt von Laos", "Lao Securities Exchange" to "Wertpapierbörse von Laos",
    )

    private val DEUTSCHSPRACHIG = setOf("DEU", "AUT", "CHE", "LIE")
    private val LAND_PRAEFIXE = listOf(
        "Bank of " to "Bank von ", "Central Bank of " to "Zentralbank von ", "National Bank of " to "Nationalbank von ",
        "Reserve Bank of " to "Reservebank von ", "Statistics " to "Statistik ",
    )
    // "Ministry of Finance", "Department of Treasury", "Ministry of Economy and Finance": ministries by their field
    private val MINISTERIUM = Regex("^(Ministry|Department|Federal Ministry|Federal Department) of (?:the )?(.+)$")
    private val MINISTERIEN: Map<String, String> = mapOf(
        "Finance" to "Finanzministerium", "Finances" to "Finanzministerium", "Treasury" to "Finanzministerium",
        "Finance and Public Credit" to "Finanzministerium", "Economy and Finance" to "Ministerium für Wirtschaft und Finanzen",
        "Economy" to "Wirtschaftsministerium", "Economy and Finances" to "Ministerium für Wirtschaft und Finanzen",
        "Commerce" to "Handelsministerium", "Trade and Industry" to "Ministerium für Handel und Industrie",
        "Statistics" to "Statistikministerium", "Planning and Statistics" to "Ministerium für Planung und Statistik",
        "Finance and Economic Planning" to "Ministerium für Finanzen und Wirtschaftsplanung",
        "Finance and Planning" to "Ministerium für Finanzen und Planung", "Finance and Economic Development" to "Ministerium für Finanzen und wirtschaftliche Entwicklung",
        "Finance and Public Enterprises" to "Ministerium für Finanzen und öffentliche Unternehmen",
    )
    private val BOERSE = Regex("""^([A-Z][A-Za-zäöüé]+) (Stock|Securities) Exchange( Ltd\.?| Limited)?$""")

    // Name of an authority in German. landessprache: name in the national language from the file (German in the German-speaking area)
    fun authorityOf(en: String, a3: String, a2: String, landessprache: String?, landEn: String, landDe: String): String? {
        if (a3 in DEUTSCHSPRACHIG && !landessprache.isNullOrBlank()) return landessprache
        // The translation "US-Boersenaufsicht" applies only to the American SEC, not to regulators of the same name in other countries
        if (en == "Securities and Exchange Commission" && a3 != "USA") return "Wertpapier- und Börsenaufsicht"
        BEHOERDEN[en]?.let { return it }
        for ((e, d) in LAND_PRAEFIXE) countryPattern(en, e, landEn, landDe, d)?.let { return it }
        MINISTERIUM.matchEntire(en)?.let { m ->
            val fach = MINISTERIEN[m.groupValues[2]]
            if (fach != null) return fach
        }
        BOERSE.matchEntire(en)?.let { m ->
            val ort = m.groupValues[1]
            val land = landDe.takeIf { it.isNotBlank() && a2.isNotBlank() && LaenderAdjektive.fitsTo(ort.lowercase(), a2) }
            return "Börse " + (land ?: ort)
        }
        return null
    }

    // ------------------------------------------------------------ Country as a whole

    // Missing finance ministries of the major economies (name, national language, address); public-domain details of the ministries themselves
    private class Min(val en: String, val de: String, val url: String)
    private val FINANZMINISTERIEN: Map<String, Min> = mapOf(
        "USA" to Min("Department of the Treasury", "US-Finanzministerium", "https://home.treasury.gov/"),
        "JPN" to Min("Ministry of Finance", "Finanzministerium", "https://www.mof.go.jp/"),
        "GBR" to Min("HM Treasury", "Britisches Finanzministerium (HM Treasury)", "https://www.gov.uk/government/organisations/hm-treasury"),
        "FRA" to Min("Ministry of Economy and Finance", "Ministerium für Wirtschaft und Finanzen", "https://www.economie.gouv.fr/"),
        "CAN" to Min("Department of Finance Canada", "Finanzministerium", "https://www.canada.ca/en/department-finance.html"),
        "AUS" to Min("Department of the Treasury", "Finanzministerium (Treasury)", "https://treasury.gov.au/"),
        "CHN" to Min("Ministry of Finance", "Finanzministerium", ""),
        "IND" to Min("Ministry of Finance", "Finanzministerium", ""),
        "BRA" to Min("Ministry of Finance", "Finanzministerium", "https://www.gov.br/fazenda/"),
        "MEX" to Min("Secretariat of Finance and Public Credit", "Finanz- und Kreditministerium", "https://www.gob.mx/shcp"),
        "ITA" to Min("Ministry of Economy and Finance", "Ministerium für Wirtschaft und Finanzen", "https://www.mef.gov.it/"),
        "ESP" to Min("Ministry of Finance", "Finanzministerium", "https://www.hacienda.gob.es/"),
        "ZAF" to Min("National Treasury", "Finanzministerium (National Treasury)", "https://www.treasury.gov.za/"),
        "RUS" to Min("Ministry of Finance", "Finanzministerium", "https://minfin.gov.ru/"),
        "TUR" to Min("Ministry of Treasury and Finance", "Ministerium für Schatzamt und Finanzen", "https://www.hmb.gov.tr/"),
        "NLD" to Min("Ministry of Finance", "Finanzministerium", "https://www.rijksoverheid.nl/ministeries/ministerie-van-financien"),
    )

    // The country with German names and, where the file names none, with the finance ministry
    fun countryOf(l: LaenderPolitik.Land, a3: String, a2: String, landEn: String, landDe: String): LaenderPolitik.Land {
        fun t(x: LaenderPolitik.Text, de: String?): LaenderPolitik.Text = if (de == null || x.de != x.en) x else LaenderPolitik.Text(de, x.en)
        val parlament = l.parlament?.let { p ->
            val parteien = p.parteien.map { x -> LaenderPolitik.Partei(t(x.name, germanPartyName(x.name.en, a3)), x.sitze, x.regierung) }
            LaenderPolitik.Parlament(p.name, p.kammern, p.parteiKammer, parteien, p.parteiStand)
        }
        val gerichtDe = l.gericht?.let { g -> t(g, germanCourtName(g.en, a3, landEn, landDe)) }
        val behoerden = ArrayList<LaenderPolitik.Behoerde>()
        for (b in l.behoerden) {
            val de = authorityOf(b.name.en, a3, a2, b.landessprache, landEn, landDe)
            behoerden += LaenderPolitik.Behoerde(b.art, t(b.name, de), b.landessprache, b.kuerzel, b.url, b.leitung, b.unabhaengig)
        }
        if (behoerden.none { it.art == LaenderPolitik.Art.FINANZMINISTERIUM }) {
            val hatMinisteriumInSteuer = behoerden.any { it.art == LaenderPolitik.Art.STEUER && it.name.en.contains("Ministry", ignoreCase = true) }
            FINANZMINISTERIEN[a3]?.takeIf { !hatMinisteriumInSteuer }?.let {
                behoerden += LaenderPolitik.Behoerde(LaenderPolitik.Art.FINANZMINISTERIUM, LaenderPolitik.Text(it.de, it.en), null, null, it.url.ifEmpty { null }, null, null)
            }
        }
        return LaenderPolitik.Land(l.form, l.oberhaupt, l.chef, parlament, gerichtDe, l.wahl, behoerden)
    }

    // ------------------------------------------------------------ Governing parties in the seat distribution

    private fun norm(s: String): String = buildString { for (c in s.lowercase()) if (c in 'a'..'z' || c in '0'..'9') append(c) }

    // Names under which a government may appear in the seat distribution: the name without parentheses and the abbreviations in the parentheses
    private fun candidatesFor(regierung: String): Set<String> {
        val aus = HashSet<String>()
        aus += norm(regierung.replace(Regex("""\(.*?\)"""), ""))
        Regex("""\(([^)]*)\)""").findAll(regierung).forEach { m -> m.groupValues[1].split(',', '/').forEach { aus += norm(it) } }
        return aus.filter { it.length >= 3 }.toSet()
    }

    // Does the party of the seat distribution belong to the government (same name, same abbreviation or the government's name is in the name)?
    fun isInGovernment(partei: String, regierung: String): Boolean {
        val n = norm(partei)
        val kuerzel = Regex("""\(([^)]*)\)""").findAll(partei).map { norm(it.groupValues[1]) }.toSet()
        for (c in candidatesFor(regierung)) {
            if (n == c || c in kuerzel) return true
            if (c.length >= 4 && n.contains(c)) return true
        }
        return false
    }

    // ------------------------------------------------------------ Election dates

    // Last possible day of a date (day, month or year); null for unreadable text
    fun latestElectionDate(tag: String): LocalDate? = runCatching {
        when (tag.length) {
            4 -> LocalDate.of(tag.toInt(), 12, 31)
            7 -> YearMonth.parse(tag).atEndOfMonth()
            else -> LocalDate.parse(tag.take(10))
        }
    }.getOrNull()

    // US midterm and presidential election: Tuesday after the first Monday in November (2 U.S.C. 7, 3 U.S.C. 1)
    fun usElectionDay(jahr: Int): LocalDate {
        var d = LocalDate.of(jahr, 11, 1)
        while (d.dayOfWeek != DayOfWeek.MONDAY) d = d.plusDays(1)
        return d.plusDays(1)
    }

    // Date as of today: a past date is called "Letzte Wahl"; for the US (fixed rule) the next one follows.
    fun choiceOf(w: LaenderPolitik.Wahl, a3: String, heute: LocalDate): LaenderPolitik.Wahl {
        var tag = w.tag
        if (a3 == "USA" && tag.length == 7 && tag.endsWith("-11")) tag = usElectionDay(tag.take(4).toInt()).toString()
        val ende = latestElectionDate(tag) ?: return w
        if (!ende.isBefore(heute)) return LaenderPolitik.Wahl(w.name, tag)
        if (a3 == "USA") {
            var j = tag.take(4).toInt()
            var n = usElectionDay(j)
            while (n.isBefore(heute)) { j += 2; n = usElectionDay(j) }
            return LaenderPolitik.Wahl(w.name, n.toString(), vorbei = false, vorher = tag)
        }
        return LaenderPolitik.Wahl(w.name, tag, vorbei = true)
    }

    // Day of an election according to the seat distribution (ISO strings), otherwise null: then the seat distribution is no longer correct
    fun newerElection(w: LaenderPolitik.Wahl?, parteiStand: String?): String? {
        if (w == null) return null
        val t = w.vorher ?: w.tag.takeIf { w.vorbei } ?: return null
        return if (parteiStand == null || t > parteiStand) t else null
    }
}
