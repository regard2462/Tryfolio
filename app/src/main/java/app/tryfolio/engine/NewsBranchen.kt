package app.tryfolio.engine

// [0.86] News by industry or topic. The list comes from markets, trends (TrendListe.EINTRAEGE) and the industries of the
// industry phase that have no row of their own there (autos, chemicals, construction, travel, retail, transport). A headline belongs
// to a topic if
// 1. the title names a security of the topic (stocks of the topic basket and the stocks of the catalog with a matching industry), or
// 2. the title hits an unambiguous topic word (keyword list German and English, with word boundaries), or
// 3. the teaser contains at least two different topic words.
// Better no assignment than a wrong one: single words like "Bank", "Oel" or "chip" only appear in phrases that mean the topic
// (no oil painting, no olive oil, no potato chips, no park bench).
object NewsBranchen {

    // A security of the catalog: ticker, name and industry key of the catalog (empty if unknown)
    class Wert(val symbol: String, val name: String, val branche: String = "")

    // Securities against which titles are checked. The pairs and the catalog cache of company recognition are built once per list.
    class Werte(val liste: List<Wert>) {
        internal val paare: List<Pair<String, String>> = liste.map { it.symbol to it.name }
        internal val je: Map<String, Wert> = liste.associateBy { it.symbol }
    }

    class Thema(
        val id: String,
        // Entry of the row in TrendListe; null for industries without a row of their own
        val trend: String?,
        // Name only for topics without a row in the trends
        val de: String,
        val en: String,
        // Topic words that suffice already in the title
        val woerter: Regex,
        // Stock basket (Themenkoerbe.KOERBE) and industry keys of the catalog
        val korb: String? = null,
        val branchen: Set<String> = emptySet(),
        // Search terms for the search in Google News, German and English
        val sucheDe: String,
        val sucheEn: String,
    ) {
        fun suche(deutsch: Boolean) = if (deutsch) sucheDe else sucheEn
    }

    private const val L = "(?<![\\p{L}\\p{N}])"
    private const val R = "(?![\\p{L}\\p{N}])"

    // Alternatives with word boundaries left and right; endings are in the alternatives themselves (for example "solar\\p{L}*")
    private fun b(vararg alt: String) = Regex(L + "(?iu:(?:" + alt.joinToString("|") + "))" + R)

    // Like b, but case counts (abbreviations like AI, KI, BTC, EV)
    private fun g(vararg alt: String) = Regex(L + "(?:" + alt.joinToString("|") + ")" + R)

    private fun bothRegex(vararg r: Regex) = Regex(r.joinToString("|") { "(?:" + it.pattern + ")" })

    private val KOERBE: Map<String, Set<String>> by lazy { Themenkoerbe.KOERBE.associate { it.schluessel to it.symbole.toSet() } }

    // The topics. Order as in the trends, then the industries without a row.
    val THEMEN: List<Thema> = listOf(
        Thema(
            "technologie", "technologie", "", "",
            b("tech (?:stocks?|shares|sector|giants?|selloff|rally|earnings|companies)", "big[- ]tech", "technology (?:stocks?|shares|sector|giants?|companies)", "magnificent seven",
                "techwerte", "tech-werte", "techaktien", "tech-aktien", "techkonzern\\p{L}*", "tech-konzern\\p{L}*", "techsektor", "tech-sektor", "technologiewerte", "technologieaktien", "technologiesektor", "technologiekonzern\\p{L}*"),
            sucheDe = "Techwerte OR Technologiewerte OR Techkonzern OR Technologiesektor", sucheEn = "\"tech stocks\" OR \"big tech\" OR \"technology sector\"",
        ),
        Thema(
            "halbleiter", "halbleiter", "", "",
            b("semiconductors?", "chip ?makers?", "chip (?:stocks?|shares|shortage|export\\p{L}*|demand|sector|industry|equipment|designers?|giants?|rules|curbs|controls|sales)",
                "memory chips?", "foundr(?:y|ies)", "wafers?", "lithography", "GPUs?", "halbleiter\\p{L}*", "chip(?:hersteller|industrie|konzern|werte|aktien|knappheit|mangel|krise|sektor)\\p{L}*", "mikrochips?"),
            korb = "HALBLEITER", branchen = setOf("HALBLEITER"),
            sucheDe = "Halbleiter OR Chiphersteller OR Chipindustrie", sucheEn = "semiconductors OR chipmakers OR \"chip stocks\"",
        ),
        Thema(
            "ki", "ki", "", "",
            bothRegex(
                g("AI", "KI", "LLMs?", "A\\.I\\."),
                b("artificial intelligence", "generative AI", "chatbots?", "chatgpt", "large language models?", "machine learning", "openai", "anthropic", "deepseek",
                    "data cent(?:er|re)s?", "k(?:ü|ue)nstliche intelligenz", "sprachmodell\\p{L}*", "rechenzentr\\p{L}+", "maschinelles lernen"),
            ),
            korb = "KI",
            sucheDe = "\"künstliche Intelligenz\" OR KI OR OpenAI OR Rechenzentrum", sucheEn = "\"artificial intelligence\" OR OpenAI OR chatbot OR \"data center\"",
        ),
        Thema(
            "software", "software", "", "",
            b("software", "saas", "cloud(?:[- ]\\p{L}+)?", "cloud (?:computing|software|services|providers?|stocks?)", "softwarekonzern\\p{L}*", "softwarehaus", "softwareaktien?"),
            branchen = setOf("SOFTWARE"),
            sucheDe = "Software OR Cloud OR SaaS", sucheEn = "software OR SaaS OR \"cloud computing\"",
        ),
        Thema(
            "cyber", "cyber", "", "",
            b("cyber\\p{L}*", "ransomware", "hackers?", "hacked", "data breach(?:es)?", "data leaks?", "malware", "phishing", "zero-day", "hackerangriff\\p{L}*",
                "datenleck\\p{L}*", "datenpanne\\p{L}*", "schadsoftware", "erpressungssoftware", "sicherheitsl(?:ü|ue)cke\\p{L}*", "datenklau"),
            korb = "CYBER",
            sucheDe = "Cyberangriff OR Cybersicherheit OR Hackerangriff OR Ransomware", sucheEn = "cyberattack OR cybersecurity OR ransomware OR \"data breach\"",
        ),
        Thema(
            "quanten", "quanten", "", "",
            b("quantum", "qubits?", "quanten\\p{L}*"),
            sucheDe = "Quantencomputer OR Quantentechnologie", sucheEn = "\"quantum computing\" OR quantum computer",
        ),
        Thema(
            "kommunikation", "kommunikation", "", "",
            b("telecom\\p{L}*", "5G", "6G", "mobile (?:operators?|carriers?|network)", "wireless carriers?", "broadband", "social media", "streaming(?:[- ]\\p{L}+)?",
                "mobilfunk\\p{L}*", "telekommunikation", "glasfaser\\p{L}*", "breitband\\p{L}*", "netzbetreiber", "streamingdienst\\p{L}*", "soziale netzwerke", "funkmast\\p{L}*"),
            branchen = setOf("TELEKOM", "MEDIEN"),
            sucheDe = "Telekommunikation OR Mobilfunk OR Streaming OR \"soziale Medien\"", sucheEn = "telecom OR \"social media\" OR streaming OR broadband",
        ),
        Thema(
            "spiele", "spiele", "", "",
            b("video ?games?", "gamers?", "esports?", "e-sports?", "playstation", "xbox", "nintendo", "game (?:publishers?|developers?|studios?|makers?)",
                "gaming (?:stocks?|industry|company|companies|giants?)", "videospiel\\p{L}*", "computerspiel\\p{L}*", "spielehersteller", "spielekonzern\\p{L}*", "konsolenspiel\\p{L}*"),
            korb = "SPIELE",
            sucheDe = "Videospiele OR Computerspiele OR Playstation OR Nintendo", sucheEn = "\"video games\" OR gaming OR Nintendo OR PlayStation",
        ),
        Thema(
            "robotik", "robotik", "", "",
            b("robots?", "robotics?", "humanoid\\p{L}*", "industrial automation", "cobots?", "roboter\\p{L}*", "robotik", "automatisierung"),
            korb = "ROBOTIK",
            sucheDe = "Roboter OR Robotik OR Humanoide", sucheEn = "robots OR robotics OR humanoid",
        ),
        Thema(
            "konsum", "konsum", "", "",
            b("consumer (?:spending|sentiment|confidence|demand|discretionary)", "luxury", "shoppers?", "holiday (?:sales|shopping)", "black friday",
                "konsumklima", "konsumausgaben", "konsumlaune", "verbraucherstimmung", "luxusg(?:ü|ue)ter\\p{L}*", "luxuskonzern\\p{L}*", "kaufzur(?:ü|ue)ckhaltung", "weihnachtsgesch(?:ä|ae)ft"),
            branchen = setOf("TEXTIL", "EINZELHANDEL", "GASTGEWERBE"),
            sucheDe = "Konsumklima OR Konsumausgaben OR Luxusgüter", sucheEn = "\"consumer spending\" OR \"consumer confidence\" OR luxury",
        ),
        Thema(
            "basiskonsum", "basiskonsum", "", "",
            b("consumer staples", "packaged foods?", "grocery", "groceries", "supermarkets?", "food (?:prices?|makers?|companies|inflation)", "beverages?", "soft drinks?",
                "tobacco", "cigarettes?", "nahrungsmittel\\p{L}*", "lebensmittel\\p{L}*", "getr(?:ä|ae)nke\\p{L}*", "tabak\\p{L}*", "zigaretten", "discounter", "supermarkt\\p{L}*",
                "supermärkte", "brauerei\\p{L}*", "s(?:ü|ue)(?:ß|ss)waren", "haushaltswaren"),
            branchen = setOf("NAHRUNG", "ALKOHOL_TABAK", "KONSUM"),
            sucheDe = "Lebensmittel OR Nahrungsmittel OR Getränke OR Supermarkt", sucheEn = "\"consumer staples\" OR \"food prices\" OR beverages OR grocery",
        ),
        Thema(
            "gesundheit", "gesundheit", "", "",
            b("health(?:care)? (?:stocks?|shares|sector|companies|services)", "health insurers?", "gesundheitswerte", "gesundheitsaktien", "gesundheitssektor", "gesundheitsbranche", "gesundheitskonzern\\p{L}*", "krankenkassen?", "krankenversicherung\\p{L}*"),
            sucheDe = "Gesundheitswerte OR Gesundheitssektor OR Gesundheitsbranche OR Krankenkassen", sucheEn = "\"healthcare stocks\" OR \"health sector\" OR \"health insurers\"",
        ),
        Thema(
            "pharma", "pharma", "", "",
            b("pharma\\p{L}*", "drug ?makers?", "drug (?:prices?|pricing|approval)", "fda", "vaccines?", "clinical trials?", "phase [123] (?:trial|study|results?|data)", "prescription", "generics?",
                "health ?care", "arzneimittel\\p{L}*", "medikament\\p{L}*", "impfstoff\\p{L}*", "klinische studie\\p{L}*", "zulassungsstudie\\p{L}*", "wirkstoff\\p{L}*", "gesundheitswesen", "krankenhaus\\p{L}*",
                "klinikkonzern\\p{L}*", "medicines?"),
            branchen = setOf("PHARMA", "GESUNDHEIT"),
            sucheDe = "Pharma OR Arzneimittel OR Medikament OR Impfstoff", sucheEn = "pharma OR drugmaker OR FDA OR vaccine",
        ),
        Thema(
            "abnehmen", "abnehmen", "", "",
            b("weight[- ]loss", "obesity", "glp-1", "ozempic", "wegovy", "zepbound", "mounjaro", "semaglutide", "tirzepatide", "abnehmspritze\\p{L}*", "abnehmmittel", "adipositas",
                "fettleibigkeit", "abnehm\\p{L}*"),
            korb = "ABNEHMEN",
            sucheDe = "Abnehmspritze OR Abnehmmittel OR Adipositas OR Ozempic", sucheEn = "\"weight loss\" drug OR obesity OR Ozempic OR GLP-1",
        ),
        Thema(
            "biotech", "biotech", "", "",
            b("biotech\\p{L}*", "gene therapy", "crispr", "mrna", "genom\\p{L}*", "oncology", "cancer (?:drug|treatment|therapy|vaccine)", "antibod(?:y|ies)", "gentherapie\\p{L}*",
                "krebs(?:medikament|therapie|forschung|impfstoff|mittel)\\p{L}*"),
            branchen = setOf("BIOTECH"),
            sucheDe = "Biotech OR Biotechnologie OR Gentherapie OR Krebstherapie", sucheEn = "biotech OR \"gene therapy\" OR CRISPR OR oncology",
        ),
        Thema(
            "medizintechnik", "medizintechnik", "", "",
            b("medical devices?", "medtech", "surgical robots?", "pacemakers?", "implants?", "diagnostics", "insulin pumps?", "medizintechnik\\p{L}*", "medizinprodukt\\p{L}*", "herzschrittmacher",
                "diagnostik\\p{L}*", "implantat\\p{L}*"),
            sucheDe = "Medizintechnik OR Medizinprodukte OR Diagnostik", sucheEn = "\"medical devices\" OR medtech OR diagnostics",
        ),
        Thema(
            "finanzen", "finanzen", "", "",
            b("financials?", "financial (?:stocks?|shares|sector|firms|companies|services)", "finanzwerte", "finanzaktien", "finanzsektor", "finanzbranche", "finanzkonzern\\p{L}*", "finanzdienstleister\\p{L}*"),
            sucheDe = "Finanzwerte OR Finanzsektor OR Finanzbranche OR Finanzkonzern", sucheEn = "\"financial stocks\" OR \"financial sector\" OR financials",
        ),
        Thema(
            "banken", "banken", "", "",
            Regex(
                L + "(?:banks|banking|lenders?|bank (?:stocks?|shares|earnings|failure|collapse|run|regulators?)|(?:regional|investment|major|big|commercial|us|european) banks?|mortgage lenders?|" +
                    "banken(?:\\p{L}*)|kreditinstitut\\p{L}*|sparkasse\\p{L}*|volksbank\\p{L}*|geldh(?:ä|ae)us\\p{L}*|geldhaus|gro(?:ß|ss)bank\\p{L}*|landesbank\\p{L}*|bankaktie\\p{L}*)" + R,
                RegexOption.IGNORE_CASE,
            ),
            branchen = setOf("BANKEN"),
            sucheDe = "Banken OR Großbank OR Sparkasse OR Bankaktien", sucheEn = "banks OR banking OR lenders OR \"bank stocks\"",
        ),
        Thema(
            "versicherungen", "versicherungen", "", "",
            b("insurers?", "insurance", "reinsur\\p{L}+", "underwriting", "catastrophe bonds?", "versicher\\p{L}+", "r(?:ü|ue)ckversicher\\p{L}+", "assekuranz", "lebensversicherung\\p{L}*"),
            branchen = setOf("VERSICHERUNG"),
            sucheDe = "Versicherer OR Versicherung OR Rückversicherer", sucheEn = "insurers OR insurance OR reinsurance",
        ),
        Thema(
            "krypto", "krypto", "", "",
            bothRegex(
                g("BTC", "NFTs?"),
                b("bitcoin\\p{L}*", "ethereum", "crypto(?!graph)\\p{L}*", "stablecoins?", "altcoins?", "blockchain", "defi", "solana", "dogecoin", "binance", "coinbase",
                    "krypto(?!graph|graf|log|nit)\\p{L}*", "digitale w(?:ä|ae)hrung\\p{L}*"),
            ),
            korb = "KRYPTO",
            sucheDe = "Bitcoin OR Krypto OR Kryptowährung OR Ethereum", sucheEn = "bitcoin OR crypto OR cryptocurrency OR ethereum",
        ),
        Thema(
            "oel", "oel", "", "",
            Regex(
                L + "(?<!olive )(?<!cooking )(?<!coconut )(?<!palm )(?<!essential )(?<!vegetable )(?<!sunflower )(?<!fish )(?<!baby )(?<!hair )(?<!massage )(?<!engine )(?<!motor )(?<!sesame )(?<!canola )(?<!lamp )(?:oil prices?|crude(?: oil)?|brent|opec\\+?|oil (?:and|&) gas|oil(?:field|fields|majors?|producers?|production|output|exports?|supply|demand|stocks?|giants?|companies|company|market|industry|tankers?|drillers?|rigs?)|" +
                    "natural gas|lng|shale|refiner(?:y|ies)|petroleum|fracking|" +
                    "oil(?! paint\\p{L}*| change\\p{L}*| and vinegar| portrait| on canvas)|" +
                    "(?:öl|oel)|(?:öl|oel)(?:preis|förder|foerder|feld|konzern|industrie|markt|krise|nachfrage|produktion|unternehm|firma|firmen|raffiner|multi|riese|tanker|plattform|bohr|lieferung|embargo)\\p{L}*|" +
                    "roh(?:öl|oel)|erd(?:öl|oel)|erdgas|fl(?:ü|ue)ssiggas|gaspreis\\p{L}*|gasspeicher\\p{L}*|gasliefer\\p{L}*|mineral(?:öl|oel)\\p{L}*|gasf(?:ö|oe)rder\\p{L}*)" + R,
                RegexOption.IGNORE_CASE,
            ),
            branchen = setOf("OEL_GAS"),
            sucheDe = "Ölpreis OR Rohöl OR Erdgas OR Opec OR Ölkonzern", sucheEn = "\"oil prices\" OR crude OR OPEC OR \"natural gas\" OR oil",
        ),
        Thema(
            "energie", "energie", "", "",
            b("renewables?", "renewable energy", "clean energy", "green energy", "wind (?:power|farms?|turbines?|energy|park)", "offshore wind", "geothermal\\p{L}*", "hydropower", "heat pumps?",
                "windkraft\\p{L}*", "windpark\\p{L}*", "windrad\\p{L}*", "erneuerbare\\p{L}*", "(?:ö|oe)kostrom", "energiewende", "gr(?:ü|ue)ner strom", "geothermie", "w(?:ä|ae)rmepumpe\\p{L}*", "wasserkraft"),
            sucheDe = "Erneuerbare Energien OR Windkraft OR Energiewende OR Ökostrom", sucheEn = "\"renewable energy\" OR \"clean energy\" OR \"wind power\" OR offshore wind",
        ),
        Thema(
            "solar", "solar", "", "",
            Regex(
                L + "(?:solar(?:energie|anlage\\p{L}*|modul\\p{L}*|park\\p{L}*|strom|zell\\p{L}*|dach|panel\\p{L}*|kraft\\p{L}*|branche|aktie\\p{L}*|projekt\\p{L}*|industrie|speicher|haus)?" +
                    "(?! system| eclipse| storm| flare| orbiter| wind)|photovoltaic\\p{L}*|photovoltaik|pv-anlage\\p{L}*|sonnenenergie)" + R,
                RegexOption.IGNORE_CASE,
            ),
            korb = "SOLAR",
            sucheDe = "Solarenergie OR Photovoltaik OR Solarmodule", sucheEn = "solar OR \"solar panels\" OR photovoltaic",
        ),
        Thema(
            "wasserstoff", "wasserstoff", "", "",
            b("hydrogen", "electroly[sz]ers?", "fuel cells?", "wasserstoff\\p{L}*", "elektrolyseur\\p{L}*", "brennstoffzelle\\p{L}*"),
            korb = "WASSERSTOFF",
            sucheDe = "Wasserstoff OR Elektrolyseur OR Brennstoffzelle", sucheEn = "hydrogen OR electrolyzer OR \"fuel cell\"",
        ),
        Thema(
            "kernenergie", "kernenergie", "", "",
            b("nuclear (?:power|energy|plants?|reactors?|fuel|industry|utilit(?:y|ies)|capacity|waste|generation)", "uranium", "reactors?", "smrs?", "small modular reactors?",
                "fusion (?:energy|power|reactor|plant)", "atomkraft\\p{L}*", "kernkraft\\p{L}*", "kernenergie", "atomstrom", "uran", "reaktor\\p{L}*", "kernfusion", "atomkraftwerk\\p{L}*"),
            korb = "KERNENERGIE",
            sucheDe = "Kernenergie OR Atomkraft OR Uran OR Kernkraftwerk", sucheEn = "\"nuclear power\" OR uranium OR \"nuclear energy\" OR reactor",
        ),
        Thema(
            "batterie", "batterie", "", "",
            b("batter(?:y|ies)", "lithium(?:[- ]ion)?", "solid-state", "cathodes?", "gigafactor(?:y|ies)", "batterie\\p{L}*", "akkus?", "akku\\p{L}+", "lithium\\p{L}*", "batteriezell\\p{L}*"),
            sucheDe = "Batterie OR Akku OR Lithium OR Batteriezellen", sucheEn = "battery OR batteries OR lithium OR \"solid-state battery\"",
        ),
        Thema(
            "versorger", "versorger", "", "",
            b("utilit(?:y|ies)", "power grids?", "electricity (?:prices?|grid|demand|market)", "grid operators?", "power plants?", "energy suppliers?", "versorger\\p{L}*", "stadtwerke", "stromnetz\\p{L}*",
                "strompreis\\p{L}*", "stromversorg\\p{L}*", "energieversorg\\p{L}*", "stromerzeug\\p{L}*", "kraftwerk\\p{L}*", "netzentgelt\\p{L}*"),
            branchen = setOf("VERSORGER"),
            sucheDe = "Energieversorger OR Stromnetz OR Strompreis OR Stadtwerke", sucheEn = "utilities OR \"power grid\" OR \"electricity prices\"",
        ),
        Thema(
            "industrie", "industrie", "", "",
            b("manufacturing", "industrial (?:production|output|orders|companies|stocks|sector)", "factory (?:orders|output|activity)", "machinery", "pmi", "capital goods", "auftragseingang",
                "industrieproduktion", "industrieauftr(?:ä|ae)ge", "maschinenbau\\p{L}*", "industriekonzern\\p{L}*", "verarbeitendes gewerbe", "einkaufsmanagerindex"),
            branchen = setOf("MASCHINEN", "ELEKTRO"),
            sucheDe = "Industrieproduktion OR Maschinenbau OR Auftragseingang", sucheEn = "manufacturing OR \"industrial production\" OR \"factory orders\" OR machinery",
        ),
        Thema(
            "ruestung", "ruestung", "", "",
            b("defen[cs]e (?:stocks?|spending|contractors?|budget|industry|ministry|minister|company|companies)", "arms (?:makers?|deals?|industry)", "weapons?", "missiles?", "military", "fighter jets?",
                "warships?", "r(?:ü|ue)stung\\p{L}*", "waffen(?!stillstand|ruhe)\\p{L}*", "verteidigungs\\p{L}+", "bundeswehr", "munition\\p{L}*", "kampfjet\\p{L}*", "panzer\\p{L}*", "raketen\\p{L}*", "drohnen\\p{L}*",
                "milit(?:ä|ae)r\\p{L}*", "nato"),
            korb = "VERTEIDIGUNG",
            sucheDe = "Rüstung OR Verteidigung OR Bundeswehr OR Waffen", sucheEn = "defense OR \"defense stocks\" OR weapons OR military",
        ),
        Thema(
            "raumfahrt", "raumfahrt", "", "",
            b("rocket launch\\p{L}*", "launch(?:es|ed)? (?:a |its )?(?:rocket|satellite)s?", "satellites?", "space(?:x|flight|craft| station| agency| company| force| telescope)", "nasa", "starship", "starlink",
                "lunar lander", "moon (?:mission|landing)", "raumfahrt\\p{L}*", "satellit\\p{L}*", "weltraum\\p{L}*", "raketenstart\\p{L}*", "raumschiff", "raumsonde", "mondlandung", "esa"),
            korb = "WELTRAUM",
            sucheDe = "Raumfahrt OR Satellit OR Weltraum OR Raketenstart", sucheEn = "\"space industry\" OR satellite OR SpaceX OR \"rocket launch\"",
        ),
        Thema(
            "metalle", "metalle", "", "",
            Regex(
                L + "(?<!bitcoin )(?<!crypto )(?<!data )(?:metals?|mining|miners?|copper|alumin(?:i)?um|steel|iron ore|nickel|zinc|rare earths?|cobalt|metall\\p{L}*|bergbau\\p{L}*|kupfer\\p{L}*|stahl\\p{L}*|" +
                    "eisenerz|zink|seltene erden|kobalt|rohstoffkonzern\\p{L}*|minenbetreiber)" + R,
                RegexOption.IGNORE_CASE,
            ),
            branchen = setOf("BERGBAU"),
            sucheDe = "Metalle OR Kupfer OR Bergbau OR Stahl OR Aluminium", sucheEn = "metals OR copper OR mining OR steel OR aluminum",
        ),
        Thema(
            "goldminen", "goldminen", "", "",
            Regex(
                L + "(?:(?<!olympic )(?<!world cup )gold(?! medal\\p{L}*| cup| coast| standard| rush hour)|silver (?:price|prices|mining|miners)|bullion|goldminen\\p{L}*|goldf(?:ö|oe)rder\\p{L}*|goldpreis\\p{L}*|goldkurs\\p{L}*|" +
                    "goldrausch|goldrally|gold(?:unze|barren|bestand)\\p{L}*|silberpreis\\p{L}*|(?:gold|silber)(?:unze|barren)\\p{L}*)" + R,
                RegexOption.IGNORE_CASE,
            ),
            sucheDe = "Goldpreis OR Gold OR Goldminen OR Silberpreis", sucheEn = "\"gold price\" OR gold OR \"gold miners\" OR bullion",
        ),
        Thema(
            "materialien", "materialien", "", "",
            b("commodit(?:y|ies)", "raw materials?", "agricultural commodities", "wheat", "corn", "soybeans?", "cocoa", "coffee prices?", "sugar prices?", "rohstoff\\p{L}*", "grundstoff\\p{L}*",
                "weizen\\p{L}*", "kakao\\p{L}*", "kaffeepreis\\p{L}*", "zuckerpreis\\p{L}*", "getreide\\p{L}*", "baustoff\\p{L}*"),
            branchen = setOf("FORST"),
            sucheDe = "Rohstoffe OR Rohstoffpreise OR Weizen OR Kakao", sucheEn = "commodities OR \"raw materials\" OR wheat OR cocoa",
        ),
        Thema(
            "klima", "klima", "", "",
            b("climate\\p{L}*", "global warming", "emissions?", "carbon", "co2", "greenhouse", "drought", "heat ?waves?", "floods?", "wildfires?", "hurricanes?", "extreme weather", "net[- ]zero",
                "paris agreement", "klima\\p{L}*", "erderw(?:ä|ae)rmung", "treibhaus\\p{L}*", "emission\\p{L}*", "d(?:ü|ue)rre\\p{L}*", "hitzewelle\\p{L}*", "hochwasser", "(?:ü|ue)berschwemmung\\p{L}*",
                "waldbrand\\p{L}*", "wirbelsturm", "wetterextrem\\p{L}*", "dekarbonis\\p{L}*"),
            sucheDe = "Klimawandel OR Klima OR Emissionen OR Dürre OR Hochwasser", sucheEn = "\"climate change\" OR emissions OR drought OR \"extreme weather\"",
        ),
        Thema(
            "immobilien", "immobilien", "", "",
            b("real estate", "property (?:market|prices?|developers?)", "reits?", "housing (?:market|starts|prices?)", "home (?:sales|prices)", "mortgage rates?", "commercial property", "office (?:market|vacancy)",
                "landlords?", "immobilien\\p{L}*", "wohnungsmarkt", "mietpreis\\p{L}*", "mietmarkt", "mietwohnung\\p{L}*", "mietspiegel", "baufinanzierung", "hypothek\\p{L}*", "bauzinsen", "h(?:ä|ae)userpreis\\p{L}*",
                "wohnungsbau"),
            branchen = setOf("IMMOBILIEN"),
            sucheDe = "Immobilien OR Immobilienmarkt OR Wohnungsmarkt OR Mietpreise", sucheEn = "\"real estate\" OR \"housing market\" OR REIT OR \"property market\"",
        ),
        // ---- Industries of the industry phase without a row of their own in the trends
        Thema(
            "autos", null, "Autos und Zulieferer", "Automobiles and parts",
            bothRegex(
                g("EVs?"),
                b("carmakers?", "automakers?", "electric (?:vehicles?|cars?)", "car sales", "auto sales", "auto industry", "auto parts", "car industry", "new car registrations", "autobauer", "autohersteller\\p{L}*",
                    "autoindustrie", "autozulieferer\\p{L}*", "automobil\\p{L}*", "elektroauto\\p{L}*", "e-auto\\p{L}*", "pkw", "neuzulassung\\p{L}*", "autoabsatz", "verbrenner\\p{L}*", "autobranche"),
            ),
            branchen = setOf("FAHRZEUGE"),
            sucheDe = "Autobauer OR Autoindustrie OR Elektroauto OR Autozulieferer", sucheEn = "carmakers OR \"auto industry\" OR \"electric vehicles\" OR \"car sales\"",
        ),
        Thema(
            "chemie", null, "Chemie", "Chemicals",
            b("chemicals?", "chemical (?:industry|makers?|company|companies|plant|sector)", "plastics?", "fertili[sz]ers?", "chemie\\p{L}*", "chemikalie\\p{L}*", "chemiekonzern\\p{L}*", "chemiebranche", "kunststoff\\p{L}*", "d(?:ü|ue)ngemittel",
                "d(?:ü|ue)nger"),
            branchen = setOf("CHEMIE"),
            sucheDe = "Chemie OR Chemiekonzern OR Chemieindustrie OR Düngemittel", sucheEn = "chemicals OR \"chemical industry\" OR fertilizer OR plastics",
        ),
        Thema(
            "bau", null, "Bau und Baustoffe", "Construction and materials",
            b("construction(?: output| spending| permits| sector| industry| firms?| companies)?", "homebuilders?", "housebuilders?", "cement", "building materials", "infrastructure (?:bill|spending|projects?)",
                "bau(?:branche|gewerbe|industrie|konzern|wirtschaft|stoffe?|genehmigung\\p{L}*|investition\\p{L}*|sektor)", "baustelle\\p{L}*", "bauunternehm\\p{L}*", "hochbau", "tiefbau", "infrastruktur\\p{L}*",
                "zementhersteller", "zement"),
            branchen = setOf("BAU"),
            sucheDe = "Bauindustrie OR Baugewerbe OR Baustoffe OR Bauwirtschaft", sucheEn = "construction OR homebuilders OR cement OR \"building materials\"",
        ),
        Thema(
            "reisen", null, "Reisen und Freizeit", "Travel and leisure",
            b("airlines?", "air ?travel", "flights", "airfare", "hotels?", "cruises?", "cruise lines?", "tourism", "tourists?", "travel (?:demand|stocks?|restrictions|industry)", "holiday bookings", "airports?",
                "fluggesellschaft\\p{L}*", "airline\\p{L}*", "flughafen", "fluggäste", "flugverkehr", "flugstreik\\p{L}*", "tourismus", "touristen", "reisebranche", "reiseveranstalter\\p{L}*", "urlaub\\p{L}*", "hotel\\p{L}*",
                "kreuzfahrt\\p{L}*", "reisewelle", "lufthansa"),
            branchen = setOf("GASTGEWERBE"),
            sucheDe = "Reisebranche OR Fluggesellschaft OR Tourismus OR Kreuzfahrt OR Hotels", sucheEn = "airlines OR tourism OR \"travel demand\" OR cruise OR hotels",
        ),
        Thema(
            "einzelhandel", null, "Einzelhandel", "Retail",
            Regex(
                L + "(?:retail(?!\\s+(?:investors?|traders?|trading|brokers?|brokerage|banking|crypto|depositors?|participation))\\p{L}*|supermarkets?|department stores?|store closures?|e-commerce|online shopping|" +
                    "einzelhandel\\p{L}*|einzelh(?:ä|ae)ndler\\p{L}*|handelskette\\p{L}*|supermarkt\\p{L}*|warenhaus\\p{L}*|filialschlie(?:ß|ss)ung\\p{L}*|onlinehandel|versandh(?:ä|ae)ndler\\p{L}*|discounter)" + R,
                RegexOption.IGNORE_CASE,
            ),
            branchen = setOf("EINZELHANDEL"),
            sucheDe = "Einzelhandel OR Handelskette OR Warenhaus OR Onlinehandel", sucheEn = "retail OR retailers OR \"department stores\" OR e-commerce",
        ),
        Thema(
            "verkehr", null, "Verkehr und Logistik", "Transport and logistics",
            b("shipping", "freight", "logistics", "container (?:ships?|rates?|lines?)", "(?:container |sea |major |busiest )ports?", "port (?:congestion|strike|workers)", "railways?", "railroads?", "trucking", "truckers?",
                "cargo", "supply chain", "parcel", "red sea", "suez", "panama canal", "spedition\\p{L}*", "logistik\\p{L}*", "fracht\\p{L}*", "reederei\\p{L}*", "containerschiff\\p{L}*", "hafen\\p{L}*", "h(?:ä|ae)fen",
                "bahn(?:streik|chef|konzern|verkehr|strecke|netz|kunden|preise|aktie)\\p{L}*", "deutsche bahn", "lkw\\p{L}*", "lieferkette\\p{L}*", "paketdienst\\p{L}*", "schifffahrt", "g(?:ü|ue)terverkehr"),
            branchen = setOf("VERKEHR"),
            sucheDe = "Logistik OR Spedition OR Schifffahrt OR Lieferkette OR Güterverkehr", sucheEn = "shipping OR logistics OR freight OR \"supply chain\" OR railways",
        ),
    )

    // Topic for an industry ETF of the industry phase (US via the rows of the trends, otherwise the ETFs of the regions); null without a matching topic
    private val BRANCHEN_ETF: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (e in TrendListe.EINTRAEGE) e.branche?.let { m[it] = e.id }
        m.putAll(
            mapOf(
                "EXV1.DE" to "banken", "EXV2.DE" to "kommunikation", "EXV4.DE" to "pharma", "EXV5.DE" to "autos", "EXV6.DE" to "metalle", "EXV7.DE" to "chemie",
                "EXV8.DE" to "bau", "EXV9.DE" to "reisen", "EXH1.DE" to "oel", "EXH3.DE" to "basiskonsum", "EXH4.DE" to "industrie", "EXH5.DE" to "versicherungen",
                "EXH6.DE" to "kommunikation", "EXH7.DE" to "basiskonsum", "EXH8.DE" to "einzelhandel", "EXH9.DE" to "versorger", "EXI5.DE" to "immobilien",
                "IXJ" to "pharma", "IXG" to "banken", "IXC" to "oel", "IXP" to "kommunikation", "KXI" to "basiskonsum", "RXI" to "konsum", "EXI" to "industrie",
                "MXI" to "materialien", "JXI" to "versorger", "REET" to "immobilien",
                "1617.T" to "basiskonsum", "1618.T" to "oel", "1619.T" to "bau", "1620.T" to "chemie", "1621.T" to "pharma", "1622.T" to "autos", "1623.T" to "metalle",
                "1624.T" to "industrie", "1626.T" to "software", "1627.T" to "versorger", "1628.T" to "verkehr", "1630.T" to "einzelhandel", "1631.T" to "banken",
                "1633.T" to "immobilien",
                "XEG.TO" to "oel", "XFN.TO" to "banken", "XIT.TO" to "software", "XMA.TO" to "materialien", "XGD.TO" to "goldminen", "XRE.TO" to "immobilien",
                "XUT.TO" to "versorger", "XST.TO" to "basiskonsum", "XHC.TO" to "pharma",
            ),
        )
        m
    }

    fun topicForSector(symbol: String): String? = BRANCHEN_ETF[symbol]

    fun topicOf(id: String?): Thema? = if (id == null) null else THEMEN.firstOrNull { it.id == id }

    // ---- Securities of the catalog

    // Topics a security belongs to: stock basket of the topic or industry in the catalog
    fun topicsFrom(w: Wert): List<String> = THEMEN.filter { t ->
        (t.korb != null && w.symbol in KOERBE[t.korb].orEmpty()) || (w.branche.isNotEmpty() && w.branche in t.branchen)
    }.map { it.id }

    // The securities of the stock baskets that are not in the catalog are added with the name from the symbol list (namen: ticker to name)
    fun valuesFromCatalog(katalog: List<Wert>, name: (String) -> String?): Werte {
        val da = katalog.mapTo(HashSet()) { it.symbol }
        val dazu = KOERBE.values.flatten().distinct().filter { it !in da }.mapNotNull { s -> name(s)?.takeIf { it.isNotBlank() }?.let { Wert(s, it) } }
        return Werte(katalog + dazu)
    }

    // The securities of the app, built once
    val werte: Werte by lazy {
        val k = app.tryfolio.market.Catalog.get().aktien.map { Wert(it.s, it.n, it.i) }
        valuesFromCatalog(k) { app.tryfolio.market.Symbols.find(it)?.name }
    }

    private const val ANRISS_ZEICHEN = 400
    private const val MAX_WERTE = 8

    // Names from the catalog that are also ordinary words. A hit only counts with a company reference or topic word in the title.
    private val GEWOEHNLICHE_NAMEN = setOf(
        "Target", "Shell", "Block", "Orange", "Evolution", "Continental", "Progressive", "Disco", "Rational", "Waters", "Gemini", "Admiral",
        "Orion", "Lucid", "Chime", "Douglas", "Medios", "Dover", "Mosaic", "Coherent", "Frontline", "Snap-on", "Informa", "Pearson", "Aberdeen",
    )

    private val FIRMEN_KONTEXT = Regex(
        L + "(?iu:(?:aktie\\p{L}*|stock|shares?|earnings|quartal\\p{L}*|quarter\\p{L}*|ceo|cfo|dividend\\p{L}*|gewinn\\p{L}*|profit|revenue|umsatz\\p{L}*|kursziel|analysts?|upgrade[sd]?|downgrade[sd]?|" +
            "prognose|guidance|outlook))" + R,
    )

    // Is the company name in the title the way it is written (capital letter at the start)? "price target" is not "Target".
    // Lowercase catalog names (thyssenkrupp, easyJet) also count with a capital first letter; a ticker written like
    // an exchange reference ($ABC, (ABC), NYSE: ABC) always counts.
    private val TRENNER = Regex("[^\\p{L}\\p{N}&]+")

    internal fun normalizedTitle(s: String): String = s.replace(TRENNER, " ").trim()

    internal fun isNameMentioned(titel: String, w: Wert, norm: String = normalizedTitle(titel)): Boolean {
        val erstes = normalizedTitle(w.name).substringBefore(' ')
        if (erstes.isNotEmpty()) {
            val gross = erstes.replaceFirstChar { it.uppercaseChar() }
            val re = Regex(L + "(?:" + Regex.escape(erstes) + "|" + Regex.escape(gross) + ")" + R)
            if (re.containsMatchIn(norm)) return true
        }
        val kuerzel = w.symbol.substringBefore('.').substringBefore('-')
        return kuerzel.length >= 2 && NachrichtEinordnung.isTickerMentioned(titel, kuerzel)
    }

    // Topics of a headline: IDs from THEMEN. Empty if nothing surely fits.
    fun topicsOf(titel: String, text: String = "", w: Werte = werte): Set<String> {
        if (titel.isBlank()) return emptySet()
        val treffer = LinkedHashSet<String>()
        // 1. Securities of the topic in the title
        // Hyphen, apostrophe (also typographic), period and space count the same, as in the name stem of the catalog
        val norm = normalizedTitle(titel)
        for ((s, _) in NachrichtEinordnung.companiesIn(norm, w.paare, MAX_WERTE)) {
            val wert = w.je[s] ?: continue
            if (!isNameMentioned(titel, wert, norm)) continue
            val ids = topicsFrom(wert)
            if (wert.name.substringBefore(' ') in GEWOEHNLICHE_NAMEN) {
                // A name that is also an ordinary word (Target, Shell, Block): only with a company reference or a topic word in the title
                val kontext = FIRMEN_KONTEXT.containsMatchIn(titel)
                treffer += ids.filter { id -> kontext || topicOf(id)?.woerter?.containsMatchIn(titel) == true }
            } else treffer += ids
        }
        // 2. Topic words in the title, 3. at least two different ones in the teaser
        val kurz = text.take(ANRISS_ZEICHEN)
        for (t in THEMEN) {
            if (t.id in treffer) continue
            if (t.woerter.containsMatchIn(titel)) { treffer += t.id; continue }
            if (kurz.isNotEmpty() && t.woerter.findAll(kurz).map { it.value.lowercase() }.distinct().take(2).count() >= 2) treffer += t.id
        }
        return treffer
    }

    // Headlines of a topic from a list: by time, newest first. titel/text/zeit/id come from the report.
    fun <T> filter(liste: List<T>, id: String?, ids: (T) -> Set<String>): List<T> = if (id == null) liste else liste.filter { id in ids(it) }

    // Counts per topic the reports it matches
    fun countThem(zuordnungen: List<Set<String>>): Map<String, Int> {
        val z = HashMap<String, Int>()
        for (s in zuordnungen) for (id in s) z[id] = (z[id] ?: 0) + 1
        return z
    }
}
