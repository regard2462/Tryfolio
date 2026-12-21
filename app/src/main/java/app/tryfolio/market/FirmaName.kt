package app.tryfolio.market

// Assignment of a name from a government source (WARN notice, patent applicant, parent company in the GHGRP) to the
// company of a security page. Better no match than a wrong one: the name must, after removing legal form and
// additions, correspond exactly to the company name, or it starts with it and only additions follow.
object FirmaName {

    // To be stripped at the end: legal forms and additions without a meaning of their own
    private val ENDE = setOf(
        "the", "group", "company", "companies", "co", "corp", "corporation", "inc", "incorporated", "llc", "lp", "ltd", "limited", "plc",
        "holdings", "holding", "usa", "us", "america", "americas", "north", "international", "and", "sa", "nv", "ag", "se", "na",
    )

    // Allowed after the company name if the register name starts with it ("Amazon.com Services LLC", "Apple Operations")
    private val ZUSATZ = ENDE + setOf("services", "operations", "stores", "logistics", "enterprises", "technologies", "systems", "com", "dba", "public", "sector", "federal")

    // Groups whose transactions with agencies run under the brand (contracts, patents, WARN notices): key of the
    // group name to further names
    private val MARKEN: Map<String, List<String>> = mapOf(
        "alphabet" to listOf("Google"),
        "metaplatforms" to listOf("Facebook"),
    )

    // Words of the name without legal form and additions at the end, without periods, in lower case
    fun woerter(name: String): List<String> {
        val w = Firmenname.worte(name).map { it.replace(Regex("\\.com$"), "").replace(".", "").replace("'", "") }.filter { it.isNotEmpty() }.toMutableList()
        if (w.size > 1 && w.first() == "the") w.removeAt(0)
        while (w.size > 1 && w.last() in ENDE) w.removeAt(w.size - 1)
        return w
    }

    // Key written together ("ExxonMobil" and "Exxon Mobil" equal); empty for a name that is too short
    fun schluessel(name: String): String = woerter(name).joinToString("").takeIf { it.length >= 4 }.orEmpty()

    // Keys of the company from all known names (catalog name, name of the page, long name), without duplicates
    fun schluessel(namen: List<String>): List<String> = namen.map { schluessel(it) }.filter { it.isNotEmpty() }.distinct()

    // Does the name from the source match one of the company keys?
    fun passt(quellenName: String, firma: List<String>): Boolean {
        if (firma.isEmpty()) return false
        val w = woerter(quellenName)
        if (w.isEmpty()) return false
        if (w.joinToString("") in firma) return true
        // Starts with the company name, followed only by additions
        for (i in w.size - 1 downTo 1) {
            if (w.subList(i, w.size).all { it in ZUSATZ } && w.subList(0, i).joinToString("") in firma) return true
        }
        return false
    }

    // All names under which the page knows the company: catalog name, long name and name of the page
    fun namenDerSeite(symbol: String, name: String, langerName: String?): List<String> {
        val katalog = Catalog.loaded()?.aktien?.firstOrNull { it.s == symbol }?.n
        val eigene = listOfNotNull(katalog, langerName?.takeIf { it.isNotBlank() }, name.takeIf { it.isNotBlank() }).distinct()
        return (eigene + eigene.flatMap { MARKEN[schluessel(it)].orEmpty() }).distinct()
    }
}
