package app.tryfolio.engine

import kotlinx.serialization.Serializable

// [Globus Depot 0.70] Headquarters, exchange and country of operation of a company. For the country diversification of the portfolio, what counts is where the
// company does business: holding seats (Mauritius, Cayman Islands, Bermuda ...) with activity elsewhere go to the country of operation.
// The source of the country of operation is the company description (Yahoo, English); rules see recherche-e/herkunft.md.
object Taetigkeit {
    // Headquarters, country of operation (null: same as headquarters or unknown) and country of the exchange (alpha-2). land is the country
    // for the diversification.
    // weltweit: no country predominates; taetig is then the country of the operational centre
    data class Herkunft(val sitz: String?, val taetig: String?, val boerse: String?, val weltweit: Boolean = false) {
        val land: String? get() = taetig ?: sitz
        // Headquarters and country of operation differ
        val abweichend: Boolean get() = taetig != null && sitz != null && taetig != sitz
    }

    // Entry in the cache (herkunft.json): z = time of calculation in ms
    @Serializable
    data class Eintrag(val s: String? = null, val t: String? = null, val z: Long = 0L)

    // Countries where holdings are based whose business lies elsewhere (tax and financial centres)
    val HOLDING_SITZE: Set<String> = setOf("MU", "KY", "BM", "VG", "JE", "GG", "LU", "IM", "GI", "BS", "PA", "MH", "LI", "CY", "CW", "AI", "SC", "LR")

    // For commodity companies the value lies at the deposit, not at the headquarters: Yahoo sector or catalogue sector
    private val RESSOURCEN_SEKTOREN = setOf("Basic Materials", "Energy")
    private val RESSOURCEN_BRANCHEN = setOf("BERGBAU", "OEL_GAS", "ROHSTOFFE")
    fun isResourceBusiness(sektor: String?, katalogBranche: String?): Boolean =
        sektor in RESSOURCEN_SEKTOREN || katalogBranche in RESSOURCEN_BRANCHEN

    // English country names (and common spellings) to alpha-2
    class Namen(namen: Map<String, String>) {
        private val karte: Map<String, String> = (namen + ALIASE).filterKeys { it !in AUSGESCHLOSSEN }
        private val muster: Regex? = karte.keys.sortedByDescending { it.length }.takeIf { it.isNotEmpty() }?.let { k ->
            Regex("(?:^|[^\\p{L}])(" + k.joinToString("|") { Regex.escape(it) } + ")(?![\\p{L}])")
        }

        fun code(name: String): String? = karte[name.trim()] ?: karte.entries.firstOrNull { it.key.equals(name.trim(), ignoreCase = true) }?.value

        // All mentions in order of appearance: country and position in the text. Longer names take precedence
        // (Democratic Republic of the Congo over Congo); Gulf of Mexico, New Mexico, New Jersey and Niger Delta do not count.
        fun countryMentions(text: String): List<Pair<String, Int>> {
            val m = muster ?: return emptyList()
            return m.findAll(text).mapNotNull { tr ->
                val r = tr.groups[1]!!
                val name = r.value
                val von = r.range.first
                val vor = text.substring(maxOf(0, von - 8), von)
                val nach = text.substring(r.range.last + 1, minOf(text.length, r.range.last + 8))
                val unecht = (name == "Mexico" && (vor.endsWith("Gulf of ") || vor.endsWith("New "))) ||
                    (name == "Jersey" && vor.endsWith("New ")) || (name == "Niger" && nach.startsWith(" Delta"))
                if (unecht) null else karte.getValue(name) to von
            }.toList()
        }

        companion object {
            // Names that as a word usually mean something else
            private val AUSGESCHLOSSEN = setOf("Georgia", "Chad", "Guinea")
            private val ALIASE = mapOf(
                "United States" to "US", "United States of America" to "US", "U.S." to "US", "USA" to "US",
                "UK" to "GB", "U.K." to "GB", "Great Britain" to "GB", "England" to "GB", "Scotland" to "GB",
                "Democratic Republic of Congo" to "CD", "Democratic Republic of the Congo" to "CD", "DR Congo" to "CD", "DRC" to "CD",
                "Congo-Kinshasa" to "CD", "Congo" to "CD", "Republic of Congo" to "CG", "Congo-Brazzaville" to "CG",
                "Republic of the Congo" to "CG", "Czechia" to "CZ", "Türkiye" to "TR", "Korea" to "KR", "Republic of Korea" to "KR",
                "People's Republic of China" to "CN", "PRC" to "CN", "Mainland China" to "CN", "Russian Federation" to "RU",
                "Côte d'Ivoire" to "CI", "Cote d'Ivoire" to "CI", "Netherlands" to "NL", "The Netherlands" to "NL",
                "Hong Kong SAR" to "HK", "Macao" to "MO", "UAE" to "AE", "Burma" to "MM", "Swaziland" to "SZ",
            )
        }
    }

    // Word stems that mark a mention as a place of business (mine, project, plant ...) and that mark headquarters or a
    // listing (then the mention does not count as activity)
    private val BETRIEB = Regex("(?i)(operat|\\bmine|mining|project|located|assets|produc|explor|concession|licen|deposit|\\bfield|plant|facilit|refiner|subsidiar|\\bsite|\\brig\\b|offshore|\\bblock|farm|plantation|smelter|pipeline|develop|manufactur|stores|branches|customers|clients)")
    private val SITZ = Regex("(?i)(listed on|listed in|incorporated|headquartered|registered|domiciled|based in|exchange in|stock exchange|formerly|originally|founded in|established in)")

    // Weight per country: mentions, mentions of operations count double
    private class Gewicht(var summe: Int = 0, var betrieb: Int = 0)

    private fun weightsOf(beschreibung: String, namen: Namen): Map<String, Gewicht> {
        val aus = LinkedHashMap<String, Gewicht>()
        for ((code, pos) in namen.countryMentions(beschreibung)) {
            val vor = beschreibung.substring(maxOf(0, pos - 70), pos)
            // Cut off the start of the sentence: only the sentence of the mention counts for classification
            val satz = vor.substringAfterLast(". ")
            if (SITZ.containsMatchIn(satz.takeLast(40))) continue
            val g = aus.getOrPut(code) { Gewicht() }
            g.summe++
            if (BETRIEB.containsMatchIn(satz)) g.betrieb++
        }
        return aus
    }

    // Country of operation according to the description; null if the headquarters apply.
    // Holding seat: the country the description clearly names most strongly (at least twice as strongly as the second).
    // Commodity company headquartered elsewhere: only with a single country with a mention of operations, when the headquarters country is nowhere named.
    fun operatingCountry(sitz: String?, beschreibung: String, ressource: Boolean, namen: Namen): String? {
        if (beschreibung.isBlank()) return null
        val alle = weightsOf(beschreibung, namen)
        val fremd = alle.filterKeys { it != sitz && it !in HOLDING_SITZE }
        if (fremd.isEmpty()) return null
        fun pointsOf(g: Gewicht) = g.summe + g.betrieb
        val reihe = fremd.entries.sortedByDescending { pointsOf(it.value) }
        val bester = reihe.first()
        val zweiter = reihe.getOrNull(1)
        if (zweiter != null && pointsOf(bester.value) < 2 * pointsOf(zweiter.value)) return null
        if (sitz != null && sitz in HOLDING_SITZE) return bester.key
        if (sitz != null && ressource && bester.value.betrieb >= 1 && sitz !in alle) return bester.key
        return null
    }

    // Origin: headquarters (catalogue or profile), country of operation and exchange
    fun originOf(sitz: String?, symbol: String, beschreibung: String, ressource: Boolean, namen: Namen): Herkunft =
        Herkunft(sitz, operatingCountry(sitz, beschreibung, ressource, namen), exchangeOf(symbol))

    // [0.73] Substantiated country of operation per ticker from assets/globus/taetigkeit.json: {"stand":"2026-11","w":{"CRH":"US"}}
    fun parseOriginFile(text: String): Map<String, String> = runCatching {
        kotlinx.serialization.json.Json.parseToJsonElement(text).let { e ->
            (e as kotlinx.serialization.json.JsonObject)["w"]?.let { w ->
                (w as kotlinx.serialization.json.JsonObject).mapNotNull { (k, v) ->
                    (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.length == 2 }?.let { k to it }
                }.toMap()
            }
        }
    }.getOrNull().orEmpty()

    // Centres of companies spread worldwide: "z" in taetigkeit.json, ticker to country of the operational centre
    fun parseHeadquarters(text: String): Map<String, String> = runCatching {
        (kotlinx.serialization.json.Json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject)["z"]?.let { w ->
            (w as kotlinx.serialization.json.JsonObject).mapNotNull { (k, v) ->
                (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.length == 2 }?.let { k to it }
            }.toMap()
        }
    }.getOrNull().orEmpty()

    // Order: the person's own choice, substantiated country of the data file, description (text analysis). If the headquarters are in a
    // holding or registration country and nothing else results, the country of the main exchange applies.
    fun refineOrigin(
        h: Herkunft, symbol: String, datei: Map<String, String> = emptyMap(), wahl: String? = null, zentralen: Map<String, String> = emptyMap(),
    ): Herkunft {
        if (wahl != null) return Herkunft(h.sitz, wahl, h.boerse)
        datei[symbol]?.let { return Herkunft(h.sitz, it, h.boerse) }
        zentralen[symbol]?.let { return Herkunft(h.sitz, it, h.boerse, weltweit = true) }
        val b = h.boerse
        if (h.taetig == null && h.sitz != null && h.sitz in HOLDING_SITZE && b != null && b != h.sitz) return Herkunft(h.sitz, b, b)
        return h
    }

    fun extendedOrigin(
        sitz: String?, symbol: String, beschreibung: String, ressource: Boolean, namen: Namen,
        datei: Map<String, String> = emptyMap(), wahl: String? = null,
    ): Herkunft = refineOrigin(originOf(sitz, symbol, beschreibung, ressource, namen), symbol, datei, wahl)

    private val BOERSEN = mapOf(
        "V" to "CA", "TO" to "CA", "CN" to "CA", "NE" to "CA", "DE" to "DE", "F" to "DE", "SG" to "DE", "BE" to "DE", "DU" to "DE", "HM" to "DE",
        "MU" to "DE", "HA" to "DE", "L" to "GB", "IL" to "GB", "PA" to "FR", "AS" to "NL", "MI" to "IT", "MC" to "ES", "SW" to "CH", "ST" to "SE",
        "HE" to "FI", "CO" to "DK", "OL" to "NO", "VI" to "AT", "BR" to "BE", "LS" to "PT", "IR" to "IE", "AX" to "AU", "NZ" to "NZ", "HK" to "HK",
        "T" to "JP", "KS" to "KR", "KQ" to "KR", "TW" to "TW", "TWO" to "TW", "SS" to "CN", "SZ" to "CN", "NS" to "IN", "BO" to "IN", "SI" to "SG",
        "JO" to "ZA", "SA" to "BR", "MX" to "MX", "TA" to "IL", "IS" to "TR", "WA" to "PL", "PR" to "CZ", "AT" to "GR", "KL" to "MY", "BK" to "TH",
        "JK" to "ID", "SR" to "SA", "CR" to "VE",
    )

    // Country of the exchange according to the ticker suffix (AFM.V = Toronto Venture); without a suffix the US exchanges
    fun exchangeOf(symbol: String): String? {
        if (symbol.startsWith("^") || symbol.contains("=")) return null
        if (symbol.endsWith("-USD") || symbol.endsWith("-EUR")) return null
        // Securities from further price sources: Moscow Exchange
        if (symbol.startsWith("MOEX:")) return "RU"
        val ende = symbol.substringAfterLast('.', "")
        if (ende.isEmpty()) return "US"
        return BOERSEN[ende.uppercase()]
    }
}
