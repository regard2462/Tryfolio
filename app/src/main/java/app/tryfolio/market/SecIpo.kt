package app.tryfolio.market

// IPOs from the SEC's daily index (since 5.93): prospectuses (S-1, F-1, with /A as amendment)
// and pricings (424B4). As all SEC fetches only with a contact address under „Zugaenge“.
object SecIpo {
    enum class Art { PROSPEKT, AENDERUNG, PREIS }

    // A filing in the daily index: type, company, CIK, filing day (YYYY-MM-DD), file in the archive and form.
    data class Eintrag(
        val art: Art,
        val name: String,
        val cik: String,
        val tag: String,
        val datei: String,
        val formular: String,
    ) {
        val link: String get() = "https://www.sec.gov/Archives/$datei"
    }

    // Line of the daily index: form, company name, CIK, date (YYYYMMDD) and file in the archive.
    private val zeile = Regex("^(S-1/A|S-1|F-1/A|F-1|424B4)\\s+(.+?)\\s+(\\d+)\\s+(\\d{8})\\s+(edgar/data/\\S+)$")

    // Entries of a daily index: only the five form types, duplicate files only once,
    // newest day first, same days alphabetically by company.
    fun readFrom(idx: String): List<Eintrag> = idx.lineSequence().map { it.trim() }.mapNotNull { z ->
        val m = zeile.matchEntire(z) ?: return@mapNotNull null
        val formular = m.groupValues[1]
        val art = when (formular) {
            "S-1", "F-1" -> Art.PROSPEKT
            "S-1/A", "F-1/A" -> Art.AENDERUNG
            else -> Art.PREIS
        }
        val d = m.groupValues[4]
        Eintrag(art, m.groupValues[2].trim(), m.groupValues[3], "${d.substring(0, 4)}-${d.substring(4, 6)}-${d.substring(6, 8)}", m.groupValues[5], formular)
    }.distinctBy { it.datei }.sortedWith(compareByDescending<Eintrag> { it.tag }.thenBy { it.name }).toList()
}
