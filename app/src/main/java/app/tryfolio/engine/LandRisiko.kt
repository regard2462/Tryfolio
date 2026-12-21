package app.tryfolio.engine

// [0.73] Political and structural risk of a country as a score from 0 to 100 for the stock finder
// (50 = unremarkable, more = better). The basis is the average of the six World Bank indicators for
// governance (voice and accountability, political stability, effectiveness, regulatory quality, rule of law,
// control of corruption) as percentile of all countries; deductions (political ones together at most 30) come from sanctions, armed conflicts,
// travel advisories of the US State Department and structural problems from the world map. All figures the
// app loads for the country sheets anyway; a rating, not investment advice.
object LandRisiko {

    // What is known about the country; null or 0 means no information.
    data class Fakten(
        // Average of the six WGI percentiles 0 to 100
        val wgi: Double? = null,
        // Percentile „Politische Stabilitaet“ alone. It already measures violence and conflicts; with a conflict deduction the
        // average without this indicator counts so that a conflict does not take effect twice.
        val stabilitaet: Double? = null,
        // Number of EU sanctions regimes and US programmes against the country
        val sanktionenEu: Int = 0,
        val sanktionenUs: Int = 0,
        // Hits in the OpenSanctions register with seat in the country
        val openSanctions: Int? = null,
        // Most severe armed conflict that takes place in the country or attacks the country (UCDP: 1 armed, 2 and more
        // war); see conflictLevel
        val konflikt: Int? = null,
        // Travel advisory of the US State Department 1 to 4 (4 = do not travel)
        val reise: Int? = null,
        // Number of structural problems from strukturen.json
        val strukturen: Int = 0,
    )

    // Highest level of the conflicts that concern the country itself: they take place in the country or the country is attacked.
    // If the country's government is only one of several in a coalition on one side (the USA and the
    // United Kingdom against Yemen), that is participation in a foreign conflict and does not count.
    // namen: the spellings of the country in Laenderrisiken.norm (Laenderrisiken.schluessel); null without conflicts.
    fun conflictLevel(konflikte: List<Konflikte.Konflikt>, namen: List<String>): Int? {
        fun governmentSides(seite: String): List<String> = seite.split("Government of ").map { it.trim(' ', ',') }.filter { it.isNotEmpty() }
        fun isMeantCountry(r: String) = Laenderrisiken.norm(r) in namen || Laenderrisiken.norm(r.substringBefore('(').trim()) in namen
        return konflikte.filter { k ->
            val seiten = listOf(governmentSides(k.seiteA), governmentSides(k.seiteB))
            val eigene = seiten.firstOrNull { s -> s.any { isMeantCountry(it) } }
            eigene == null || eigene.size == 1
        }.maxOfOrNull { it.stufe }
    }

    // [RM-25] Deduction for hits in the OpenSanctions register with seat in the country: only for countries against which an EU sanctions
    // regime or a US programme is running. Without a regime, intermediaries and subsidiaries are located there (Switzerland, United Kingdom, Cyprus,
    // USA), which says nothing about the country's risk. 5 from 50 hits, 3 from 5 hits.
    fun registerDeduction(f: Fakten): Double {
        if (f.sanktionenEu + f.sanktionenUs == 0) return 0.0
        val os = f.openSanctions ?: 0
        return if (os >= 50) 5.0 else if (os >= 5) 3.0 else 0.0
    }

    // [RM-28] Upper limit of all political deductions together (sanctions, register, conflict, travel advisory). To a
    // large extent they describe the same risk: a war triggers sanctions and the highest travel warning.
    const val POLITIK_DECKEL = 30.0

    // Political deductions as positive points in display order (SANKTIONEN_EU, SANKTIONEN_US, REGISTER, KONFLIKT or KRIEG,
    // REISE), already capped at POLITIK_DECKEL. Per building block: 6 per sanctions list (EU, USA), 5 or 3 for the register,
    // 8 for armed conflicts and 15 for war, 8 for the travel advisory of the highest level and 4 for the one below.
    // When the cap is reached, the travel advisory is dropped first, then register and sanctions, the conflict last;
    // the building block that hits the cap counts only partially.
    fun politicalDeductions(f: Fakten): List<Pair<String, Double>> {
        val konfliktKey = if ((f.konflikt ?: 0) >= 2) "KRIEG" else "KONFLIKT"
        val roh = linkedMapOf(
            "SANKTIONEN_EU" to (if (f.sanktionenEu > 0) 6.0 else 0.0),
            "SANKTIONEN_US" to (if (f.sanktionenUs > 0) 6.0 else 0.0),
            "REGISTER" to registerDeduction(f),
            konfliktKey to when (f.konflikt ?: 0) { 0 -> 0.0; 1 -> 8.0; else -> 15.0 },
            "REISE" to when (f.reise) { 4 -> 8.0; 3 -> 4.0; else -> 0.0 },
        )
        var rest = POLITIK_DECKEL
        val erlaubt = HashMap<String, Double>()
        for (key in listOf(konfliktKey, "SANKTIONEN_EU", "SANKTIONEN_US", "REGISTER", "REISE")) {
            val w = minOf(roh.getValue(key), rest)
            erlaubt[key] = w
            rest -= w
        }
        return roh.keys.mapNotNull { k -> erlaubt.getValue(k).takeIf { it > 0.0 }?.let { k to it } }
    }

    // Points from the facts; null if nothing is known about anything. The deductions: political ones (politicalDeductions, together at most 30)
    // and 3 per structural problem up to three.
    fun pointsOf(f: Fakten): Double? {
        if (f.wgi == null && f.sanktionenEu == 0 && f.sanktionenUs == 0 && f.openSanctions == null &&
            f.konflikt == null && f.reise == null && f.strukturen == 0
        ) return null
        var p = f.wgi ?: 50.0
        if ((f.konflikt ?: 0) > 0 && f.wgi != null && f.stabilitaet != null) p = (f.wgi * 6.0 - f.stabilitaet) / 5.0
        p -= politicalDeductions(f).sumOf { it.second }
        p -= 3.0 * f.strukturen.coerceIn(0, 3)
        return p.coerceIn(0.0, 100.0)
    }

    // [Locations] Clearly risky country: only hard findings, not the score. The score is squeezed closely together by deductions
    // that hit many countries (register hits, structural problems) and does not separate emerging markets like
    // India, Brazil or Mexico from sanctioned and war countries. A country is high if
    // - governance (WGI average) is below 25, i.e. in the bottom quarter of the world,
    // - there is war in the country (conflict of level 2) and governance is below the world median,
    // - the US travel advisory has the highest level 4 or
    // - at least three EU sanctions regimes and US programmes are running against the country.
    // Without any information on the country null.
    const val HOCH_WGI_UNTER = 25.0
    const val HOCH_KRIEG_WGI_UNTER = 50.0
    const val HOCH_SANKTIONEN_AB = 3

    fun highOf(f: Fakten): Boolean? {
        if (pointsOf(f) == null) return null
        val w = f.wgi
        return (w != null && w < HOCH_WGI_UNTER) ||
            ((f.konflikt ?: 0) >= 2 && (w == null || w < HOCH_KRIEG_WGI_UNTER)) ||
            f.reise == 4 ||
            f.sanktionenEu + f.sanktionenUs >= HOCH_SANKTIONEN_AB
    }
}
