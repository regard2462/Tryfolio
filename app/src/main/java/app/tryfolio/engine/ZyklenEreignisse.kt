package app.tryfolio.engine

// Ereignisse, die Zyklen angestossen, beendet oder gepraegt haben (0.88). Jedes hat ein Datum und eine Quelle (Seite der
// freien Enzyklopaedie, Fed oder NATO), der Text steht in i18n/ZyklenTexte (Titel und Wirkung, eigene Worte nach der Quelle).
// Die Phase des Zyklus zum Zeitpunkt des Ereignisses rechnet die App aus den Phasen des Zyklus, sie steht nicht hier.
// Die Daten sind Tatsachen mit Datum, die Adresse nennt die Quellseite. Nichts davon ist eine Vorhersage.
object ZyklenEreignisse {

    // id, Datum (Jahr, Monat, Tag), Quelle (Name der Seite, Adresse)
    class Ereignis(val id: String, val jahr: Int, val monat: Int, val tag: Int, val quelle: String, val adresse: String) {
        val monatszahl: Int get() = Zyklen.monat(jahr, monat)
        val sortierung: Int get() = jahr * 10_000 + monat * 100 + tag
    }

    private const val WIKI = "https://en.wikipedia.org/wiki/"
    private const val WIKI_DE = "https://de.wikipedia.org/wiki/"

    val ALLE: List<Ereignis> = listOf(
        Ereignis("tonkin", 1964, 8, 7, "Gulf of Tonkin Resolution", WIKI + "Gulf_of_Tonkin_Resolution"),
        Ereignis("opec1973", 1973, 10, 17, "1973 oil crisis", WIKI + "1973_oil_crisis"),
        Ereignis("volcker", 1979, 10, 6, "Volcker shock", WIKI + "Volcker_shock"),
        Ereignis("afghanistan1979", 1979, 12, 24, "Soviet invasion of Afghanistan", WIKI + "Soviet%E2%80%93Afghan_War"),
        Ereignis("golf1990", 1990, 8, 2, "Invasion of Kuwait", WIKI + "Iraqi_invasion_of_Kuwait"),
        Ereignis("udssr", 1991, 12, 26, "Dissolution of the Soviet Union", WIKI + "Dissolution_of_the_Soviet_Union"),
        Ereignis("dotcom", 2000, 3, 10, "Dot-com bubble", WIKI + "Dot-com_bubble"),
        Ereignis("elf11", 2001, 9, 11, "September 11 attacks", WIKI + "September_11_attacks"),
        Ereignis("wto2001", 2001, 12, 11, "China and the World Trade Organization", WIKI + "Accession_of_China_to_the_World_Trade_Organization"),
        Ereignis("hera2008", 2008, 7, 30, "Housing and Economic Recovery Act of 2008", WIKI + "Housing_and_Economic_Recovery_Act_of_2008"),
        Ereignis("lehman", 2008, 9, 15, "Bankruptcy of Lehman Brothers", WIKI + "Bankruptcy_of_Lehman_Brothers"),
        Ereignis("bca2011", 2011, 8, 2, "Budget Control Act of 2011", WIKI + "Budget_Control_Act_of_2011"),
        Ereignis("krim", 2014, 3, 18, "Annexation of Crimea by the Russian Federation", WIKI + "Annexation_of_Crimea_by_the_Russian_Federation"),
        Ereignis("wales", 2014, 9, 5, "2014 Wales summit", WIKI + "2014_Wales_summit"),
        Ereignis("opec2014", 2014, 11, 27, "2014 oil price crash", WIKI + "2014%E2%80%932016_oil_glut"),
        Ereignis("opec2016", 2016, 11, 30, "OPEC+", WIKI + "OPEC%2B"),
        Ereignis("tcja", 2017, 12, 22, "Tax Cuts and Jobs Act of 2017", WIKI + "Tax_Cuts_and_Jobs_Act"),
        Ereignis("pandemie", 2020, 3, 11, "COVID-19 pandemic", WIKI + "COVID-19_pandemic"),
        Ereignis("fedNull2020", 2020, 3, 15, "Federal funds rate", WIKI + "Federal_funds_rate"),
        Ereignis("oelpreiskrieg", 2020, 3, 6, "2020 Russia–Saudi Arabia oil price war", WIKI + "2020_Russia%E2%80%93Saudi_Arabia_oil_price_war"),
        Ereignis("suez", 2021, 3, 23, "2021 Suez Canal obstruction", WIKI + "2021_Suez_Canal_obstruction"),
        Ereignis("ukraine", 2022, 2, 24, "Russian invasion of Ukraine", WIKI + "Russian_invasion_of_Ukraine"),
        Ereignis("zeitenwende", 2022, 2, 27, "Sondervermögen Bundeswehr", WIKI_DE + "Sonderverm%C3%B6gen_Bundeswehr"),
        Ereignis("fed2022", 2022, 3, 16, "Federal funds rate", WIKI + "Federal_funds_rate"),
        Ereignis("chips", 2022, 8, 9, "CHIPS and Science Act", WIKI + "CHIPS_and_Science_Act"),
        Ereignis("ira", 2022, 8, 16, "Inflation Reduction Act", WIKI + "Inflation_Reduction_Act"),
        Ereignis("exportkontrolle", 2022, 10, 7, "United States New export controls on advanced computing and semiconductors to China", WIKI + "United_States_New_export_controls_on_advanced_computing_and_semiconductors_to_China"),
        Ereignis("chatgpt", 2022, 11, 30, "ChatGPT", WIKI + "ChatGPT"),
        Ereignis("svb", 2023, 3, 10, "Collapse of Silicon Valley Bank", WIKI + "Collapse_of_Silicon_Valley_Bank"),
        Ereignis("hamas", 2023, 10, 7, "October 7 attacks", WIKI + "October_7_attacks"),
        Ereignis("fed2024", 2024, 9, 18, "Federal funds rate", WIKI + "Federal_funds_rate"),
        Ereignis("schuldenbremse", 2025, 3, 18, "Schuldenbremse", WIKI_DE + "Schuldenbremse"),
        Ereignis("haag", 2025, 6, 25, "2025 NATO summit", WIKI + "2025_NATO_summit"),
    )

    fun ereignis(id: String): Ereignis? = ALLE.firstOrNull { it.id == id }

    // Ereignisse eines Zyklus, das juengste zuerst
    fun fuer(ids: List<String>): List<Ereignis> = ids.mapNotNull(::ereignis).sortedByDescending { it.sortierung }

    // Phase, in der der Zyklus zum Monat des Ereignisses war (der Lauf, der den Monat enthaelt), null davor oder ohne Phase.
    // Der Monat des Ereignisses zaehlt zur Phase, die dort schon lief: beginnt eine Phase in diesem Monat, gilt sie.
    fun phaseZu(laeufe: List<Zyklen.Lauf>, monat: Int): Zyklen.Lauf? =
        laeufe.lastOrNull { it.von <= monat && (it.bis == null || monat < it.bis) }
}
