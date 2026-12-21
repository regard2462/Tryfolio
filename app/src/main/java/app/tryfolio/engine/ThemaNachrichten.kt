package app.tryfolio.engine

// Current news per topic and per conflict in Maerkte (Markets) (0.88), modelled on the breakthroughs: search at Google News with
// a time window, stored for one hour (AppState.topicNews), display like the „Neu“ (New) rows of the breakthroughs (ui/AktuelleNachrichten).
// This object knows no network: search terms per topic of the situation and per conflict, German and English.
object ThemaNachrichten {
    // Time window of the search in days: topics of the situation one week, conflicts two weeks (small conflicts report less often)
    const val TAGE_THEMA = 7
    const val TAGE_KONFLIKT = 14

    // Search part per language, without time window
    class Suche(val de: String, val en: String)

    // Topics of the situation with their own search. Technology is missing: the breakthroughs show their own reports there.
    private val LAGE: Map<Lagebild.Thema, Suche> = mapOf(
        Lagebild.Thema.KONJUNKTUR to Suche(
            "(Konjunktur OR Wirtschaftswachstum OR Inflation OR Rezession OR Arbeitsmarkt OR BIP OR Zölle OR Strafzölle OR Zollstreit OR Handelskrieg)",
            "(economy OR \"economic growth\" OR inflation OR recession OR GDP OR \"jobs report\" OR tariff OR tariffs OR \"trade war\")",
        ),
        Lagebild.Thema.ZINSEN to Suche(
            "(Leitzins OR Zinsentscheid OR Zinssenkung OR Zinserhöhung OR Notenbank OR EZB OR Fed)",
            "(\"interest rates\" OR \"rate cut\" OR \"rate hike\" OR \"central bank\" OR Fed OR ECB)",
        ),
        Lagebild.Thema.GEOPOLITIK to Suche(
            "(Krieg OR Sanktionen OR Waffenstillstand OR Geopolitik OR \"bewaffneter Konflikt\" OR Militäreinsatz)",
            "(war OR sanctions OR ceasefire OR geopolitics OR \"armed conflict\" OR \"military strike\")",
        ),
        Lagebild.Thema.ROHSTOFFE to Suche(
            "(Ölpreis OR Gaspreis OR Erdgas OR OPEC OR Rohstoffpreise OR \"Straße von Hormus\" OR \"Rotes Meer\")",
            "(\"oil price\" OR \"natural gas\" OR OPEC OR \"commodity prices\" OR \"Strait of Hormuz\" OR \"Red Sea\")",
        ),
        Lagebild.Thema.KLIMA to Suche(
            "(Klima OR \"El Niño\" OR \"La Niña\" OR Hitzewelle OR Dürre OR Hochwasser OR Waldbrand OR Wirbelsturm OR Klimawandel)",
            "(climate OR \"El Niño\" OR \"La Niña\" OR heatwave OR drought OR flood OR wildfire OR hurricane OR \"global warming\")",
        ),
    )

    fun situationOf(t: Lagebild.Thema): Suche? = LAGE[t]

    val LAGE_THEMEN: List<Lagebild.Thema> get() = LAGE.keys.toList()

    // Complete search query: search part, time window of the topics
    fun buildRequest(teil: String, tage: Int): String = "$teil when:${tage}d"

    // Filler words and group suffixes from the conflict titles that only disturb the search
    private val FUELL = Regex(
        "\\b(gegen|vs|und|and|other groups|weitere Gruppen|allies|Verbündete|Militär|military|army|Armee|Anhänger|loyalists|coalition|Rebellenbündnis|rebel)\\b\\.?|[:,/()]",
        RegexOption.IGNORE_CASE,
    )

    // Core of the search for a conflict: the names of the sides from the title („Russland gegen Ukraine“ yields „Russland Ukraine“)
    fun conflictCore(titel: String): String =
        FUELL.replace(titel, " ").replace(Regex("\\s+"), " ").trim().take(80)

    // Search for a conflict: core and signal words. Without a title a general search for armed conflicts.
    fun conflictQuery(titel: String, deutsch: Boolean): String {
        val kern = conflictCore(titel).ifBlank { if (deutsch) "bewaffneter Konflikt" else "armed conflict" }
        return buildRequest("$kern (" + (if (deutsch) KriegStichwoerter.SIGNAL_DE else KriegStichwoerter.SIGNAL_EN) + ")", TAGE_KONFLIKT)
    }

    // Key of the storage: ID as a hash, because file names tolerate only simple characters
    fun widgetPrefs(kennung: String): String = "n" + (kennung.hashCode().toLong() and 0xffffffffL).toString(16)
}
