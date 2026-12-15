package app.tryfolio.engine

// Aktuelle Nachrichten je Thema und je Konflikt in Maerkte (0.88), nach dem Vorbild der Durchbrueche: Suche bei Google News mit
// Zeitfenster, eine Stunde gespeichert (AppState.themaMeldungen), Anzeige wie die Zeilen „Neu“ der Durchbrueche (ui/AktuelleNachrichten).
// Dieses Objekt kennt kein Netz: Suchbegriffe je Thema der Lage und je Konflikt, Deutsch und Englisch.
object ThemaNachrichten {
    // Zeitfenster der Suche in Tagen: Themen der Lage eine Woche, Konflikte zwei Wochen (kleine Konflikte melden seltener)
    const val TAGE_THEMA = 7
    const val TAGE_KONFLIKT = 14

    // Suchteil je Sprache, ohne Zeitfenster
    class Suche(val de: String, val en: String)

    // Themen der Lage mit eigener Suche. Technik fehlt: die Durchbrueche zeigen dort ihre eigenen Meldungen.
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

    fun lage(t: Lagebild.Thema): Suche? = LAGE[t]

    val LAGE_THEMEN: List<Lagebild.Thema> get() = LAGE.keys.toList()

    // Vollstaendige Suchanfrage: Suchteil, Zeitfenster der Themen
    fun anfrage(teil: String, tage: Int): String = "$teil when:${tage}d"

    // Fuellwoerter und Gruppenzusaetze aus den Titeln der Konflikte, die in der Suche nur stoeren
    private val FUELL = Regex(
        "\\b(gegen|vs|und|and|other groups|weitere Gruppen|allies|Verbündete|Militär|military|army|Armee|Anhänger|loyalists|coalition|Rebellenbündnis|rebel)\\b\\.?|[:,/()]",
        RegexOption.IGNORE_CASE,
    )

    // Kern der Suche nach einem Konflikt: die Namen der Seiten aus dem Titel („Russland gegen Ukraine“ ergibt „Russland Ukraine“)
    fun konfliktKern(titel: String): String =
        FUELL.replace(titel, " ").replace(Regex("\\s+"), " ").trim().take(80)

    // Suche nach einem Konflikt: Kern und Signalwoerter. Ohne Titel eine allgemeine Suche nach bewaffneten Konflikten.
    fun konflikt(titel: String, deutsch: Boolean): String {
        val kern = konfliktKern(titel).ifBlank { if (deutsch) "bewaffneter Konflikt" else "armed conflict" }
        return anfrage("$kern (" + (if (deutsch) KriegStichwoerter.SIGNAL_DE else KriegStichwoerter.SIGNAL_EN) + ")", TAGE_KONFLIKT)
    }

    // Schluessel der Ablage: Kennung als Hash, weil Dateinamen nur einfache Zeichen vertragen
    fun ablage(kennung: String): String = "n" + (kennung.hashCode().toLong() and 0xffffffffL).toString(16)
}
