package app.tryfolio.engine

import java.time.LocalDate

// [0.90] Feiertage im Laenderblatt: deutsche Namen fuer die englischen Namen von Nager.Date und feste Termine fuer Laender, die Nager.Date
// nicht fuehrt (Indien, Myanmar). Nager.Date liefert den englischen Namen in "name" und den Namen der Landessprache in "localName";
// nur fuer Laender mit deutschem Namen (DE, AT, CH, LI) steht der lokale Name schon auf Deutsch. Unbekannte Namen bleiben englisch.
object FeiertagNamen {

    private fun schluessel(n: String) = n.lowercase().replace('’', '\'').replace("'", "").replace(".", "").replace(",", "").replace("-", " ").replace("  ", " ").trim()

    private val DE: Map<String, String> = listOf(
        "New Year's Day" to "Neujahr",
        "Epiphany" to "Heilige Drei Könige",
        "Good Friday" to "Karfreitag",
        "Holy Saturday" to "Karsamstag",
        "Easter Sunday" to "Ostersonntag",
        "Easter Monday" to "Ostermontag",
        "Ascension Day" to "Christi Himmelfahrt",
        "Whit Monday" to "Pfingstmontag",
        "Pentecost" to "Pfingsten",
        "Corpus Christi" to "Fronleichnam",
        "Labour Day" to "Tag der Arbeit",
        "Labor Day" to "Tag der Arbeit",
        "May Day" to "Tag der Arbeit",
        "International Workers' Day" to "Tag der Arbeit",
        "Christmas Eve" to "Heiligabend",
        "Christmas Day" to "Weihnachtstag",
        "Boxing Day" to "Zweiter Weihnachtstag",
        "St. Stephen's Day" to "Stephanstag",
        "New Year's Eve" to "Silvester",
        "Assumption Day" to "Mariä Himmelfahrt",
        "Assumption of Mary" to "Mariä Himmelfahrt",
        "All Saints' Day" to "Allerheiligen",
        "All Souls' Day" to "Allerseelen",
        "Immaculate Conception" to "Mariä Empfängnis",
        "Independence Day" to "Unabhängigkeitstag",
        "National Day" to "Nationalfeiertag",
        "Republic Day" to "Tag der Republik",
        "Victory Day" to "Tag des Sieges",
        "Constitution Day" to "Verfassungstag",
        "Armed Forces Day" to "Tag der Streitkräfte",
        "Martyrs' Day" to "Märtyrertag",
        "Flag Day" to "Tag der Flagge",
        // USA
        "Martin Luther King, Jr. Day" to "Martin-Luther-King-Tag",
        "Martin Luther King Jr. Day" to "Martin-Luther-King-Tag",
        "Presidents Day" to "Präsidententag",
        "Washington's Birthday" to "Präsidententag",
        "Memorial Day" to "Gedenktag der Gefallenen",
        "Juneteenth" to "Juneteenth",
        "Juneteenth National Independence Day" to "Juneteenth",
        "Columbus Day" to "Kolumbustag",
        "Indigenous Peoples' Day" to "Tag der indigenen Völker",
        "Veterans Day" to "Veteranentag",
        "Thanksgiving Day" to "Erntedankfest",
        "Thanksgiving" to "Erntedankfest",
        // Japan, China, Korea
        "Coming of Age Day" to "Tag der Volljährigkeit",
        "National Foundation Day" to "Tag der Staatsgründung",
        "The Emperor's Birthday" to "Geburtstag des Kaisers",
        "Emperor's Birthday" to "Geburtstag des Kaisers",
        "Vernal Equinox Day" to "Frühlingsanfang",
        "Showa Day" to "Shōwa-Tag",
        "Constitution Memorial Day" to "Tag der Verfassung",
        "Greenery Day" to "Tag des Grüns",
        "Children's Day" to "Kindertag",
        "Marine Day" to "Tag des Meeres",
        "Mountain Day" to "Tag der Berge",
        "Respect for the Aged Day" to "Tag der Ehrung der Älteren",
        "Autumnal Equinox Day" to "Herbstanfang",
        "Sports Day" to "Tag des Sports",
        "Health and Sports Day" to "Tag des Sports",
        "Culture Day" to "Tag der Kultur",
        "Labor Thanksgiving Day" to "Tag des Dankes an die Arbeit",
        "Spring Festival" to "Frühlingsfest",
        "Chinese New Year" to "Chinesisches Neujahr",
        "Lunar New Year" to "Mondneujahr",
        "Tomb-Sweeping Day" to "Qingming-Fest",
        "Qingming Festival" to "Qingming-Fest",
        "Dragon Boat Festival" to "Drachenbootfest",
        "Mid-Autumn Festival" to "Mittherbstfest",
        "Mid Autumn Festival" to "Mittherbstfest",
        "National Day Golden Week" to "Nationalfeiertag",
        "Golden Week" to "Goldene Woche",
        "Double Ninth Festival" to "Doppelneunfest",
        "Lantern Festival" to "Laternenfest",
        // islamische Feiertage
        "Eid al-Fitr" to "Fest des Fastenbrechens",
        "Eid al Fitr" to "Fest des Fastenbrechens",
        "Eid al-Adha" to "Opferfest",
        "Eid al Adha" to "Opferfest",
        "Ramadan Feast" to "Fest des Fastenbrechens",
        "Sacrifice Feast" to "Opferfest",
        "Islamic New Year" to "Islamisches Neujahr",
        "Ashura" to "Aschura",
        "Mawlid" to "Mawlid",
        "Prophet's Birthday" to "Geburtstag des Propheten",
        // Tuerkei
        "National Sovereignty and Children's Day" to "Tag der Nationalen Souveränität und der Kinder",
        "Commemoration of Atatürk, Youth and Sports Day" to "Atatürk-Gedenk-, Jugend- und Sporttag",
        "Commemoration of Ataturk, Youth and Sports Day" to "Atatürk-Gedenk-, Jugend- und Sporttag",
        "Democracy and National Unity Day" to "Tag der Demokratie und der Nationalen Einheit",
        "Victory Day (Turkey)" to "Tag des Sieges",
        "Republic Day Eve" to "Vorabend des Tags der Republik",
        // Brasilien, Argentinien und weitere Lateinamerika
        "Carnival" to "Karneval",
        "Carnival Monday" to "Rosenmontag",
        "Carnival Tuesday" to "Faschingsdienstag",
        "Shrove Tuesday" to "Faschingsdienstag",
        "Ash Wednesday" to "Aschermittwoch",
        "Tiradentes' Day" to "Tiradentes-Tag",
        "Our Lady of Aparecida" to "Unsere Liebe Frau von Aparecida",
        "Republic Proclamation Day" to "Tag der Ausrufung der Republik",
        "Black Awareness Day" to "Tag des schwarzen Bewusstseins",
        "National Day for Zumbi and Black Awareness" to "Tag des schwarzen Bewusstseins",
        "Day of Remembrance for Truth and Justice" to "Gedenktag für Wahrheit und Gerechtigkeit",
        "Day of the Fallen in the Malvinas War" to "Gedenktag der Gefallenen im Falklandkrieg",
        "Malvinas Day" to "Falklandtag",
        "Day of Affirmation of Argentine Sovereignty over the Malvinas, Sandwich and South Atlantic Islands" to "Tag der argentinischen Souveränität über die Falklandinseln",
        "May Revolution" to "Mairevolution",
        "May Revolution Day" to "Mairevolution",
        "Anniversary of the Death of General Martín Miguel de Güemes" to "Todestag von General Güemes",
        "Anniversary of the Death of General Manuel Belgrano" to "Todestag von General Belgrano",
        "Day of the Flag" to "Tag der Flagge",
        "Anniversary of the Death of General José de San Martín" to "Todestag von General San Martín",
        "Day of Respect for Cultural Diversity" to "Tag des Respekts vor der kulturellen Vielfalt",
        "Day of National Sovereignty" to "Tag der Nationalen Souveränität",
        "Bridge Public Holiday" to "Brückentag",
        "Bridge Day" to "Brückentag",
        "Bridging Holiday" to "Brückentag",
        // Afrika und Naher Osten
        "Revolution Day" to "Tag der Revolution",
        "Liberation Day" to "Tag der Befreiung",
        "Freedom Day" to "Tag der Freiheit",
        "Heroes' Day" to "Heldentag",
        "Democracy Day" to "Tag der Demokratie",
        "Workers' Day" to "Tag der Arbeit",
        "Unity Day" to "Tag der Einheit",
        "Gandhi Jayanti" to "Gandhis Geburtstag",
        "Peasants' Day" to "Tag der Bauern",
        "Union Day" to "Unionstag",
        "Mahatma Gandhi's Birthday" to "Gandhis Geburtstag",
        "Day of the Dead" to "Tag der Toten",
        "Saint Patrick's Day" to "Sankt-Patrick-Tag",
        "Saint George's Day" to "Georgstag",
        "Saint Nicholas Day" to "Nikolaustag",
    ).associate { (en, de) -> schluessel(en) to de }

    // Deutscher Name zu einem englischen; null, wenn keiner bekannt ist
    fun deutsch(englisch: String): String? {
        DE[schluessel(englisch)]?.let { return it }
        // "Eid al-Fitr First Day (Tentative Date)": Name, Tag des Fests und der Hinweis auf ein noch nicht festes Datum
        val m = TAG.matchEntire(englisch.trim()) ?: return null
        val basis = DE[schluessel(m.groupValues[1])] ?: return null
        val tag = m.groupValues[2].takeIf { it.isNotEmpty() }?.let { ORDINAL[it.lowercase()] }
        val zusatz = listOfNotNull(tag, if (m.groupValues[3].isNotEmpty()) "voraussichtlich" else null)
        return if (zusatz.isEmpty()) basis else basis + " (" + zusatz.joinToString(", ") + ")"
    }

    private val TAG = Regex("""^(.+?)(?:\s+(First|Second|Third|Fourth|Fifth) Day)?(\s*\(Tentative Date\))?$""")
    private val ORDINAL = mapOf("first" to "erster Tag", "second" to "zweiter Tag", "third" to "dritter Tag", "fourth" to "vierter Tag", "fifth" to "fünfter Tag")

    class Fest(val monat: Int, val tag: Int, val name: String)

    // Feste Termine fuer Laender, die Nager.Date nicht fuehrt (Antwort 404). Bewegliche Feiertage (Diwali, Holi, Thingyan, das Fest des
    // Fastenbrechens) hängen von Mond- oder Landeskalendern ab und stehen darum nicht darin.
    private val FEST: Map<String, List<Fest>> = mapOf(
        "IN" to listOf(
            Fest(1, 26, "Republic Day"), Fest(8, 15, "Independence Day"), Fest(10, 2, "Gandhi Jayanti"), Fest(12, 25, "Christmas Day"),
        ),
        "MM" to listOf(
            Fest(1, 4, "Independence Day"), Fest(2, 12, "Union Day"), Fest(3, 2, "Peasants' Day"), Fest(3, 27, "Armed Forces Day"),
            Fest(5, 1, "Labour Day"), Fest(7, 19, "Martyrs' Day"), Fest(12, 25, "Christmas Day"),
        ),
    )

    fun hatFeste(a2: String) = a2 in FEST

    // [0.90] Amtliche Listen mit beweglichen Feiertagen je Jahr: (Monat, Tag, englischer Name, deutscher Name).
    // Indien 2027: Personalministerium, Mitteilung F.No.12/2/2023-JCA vom 16.07.2026, Anlage I (Zentralregierung Delhi).
    // Myanmar 2027: Bekanntmachung der Unionsregierung im Staatsanzeiger (Bericht von Eleven Media/ANN vom 31.10.2026);
    // Opferfest und Diwali waren dort noch ohne Datum. Mehrtaegige Feiertage stehen mit dem ersten Tag.
    private class Amtlich(val monat: Int, val tag: Int, val en: String, val de: String)

    private val AMTLICH: Map<String, Map<Int, List<Amtlich>>> = mapOf(
        "IN" to mapOf(2027 to listOf(
            Amtlich(1, 26, "Republic Day", "Tag der Republik"),
            Amtlich(3, 10, "Id-ul-Fitr", "Fest des Fastenbrechens"),
            Amtlich(3, 23, "Holi", "Holi"),
            Amtlich(3, 26, "Good Friday", "Karfreitag"),
            Amtlich(4, 15, "Ram Navami", "Ram Navami"),
            Amtlich(4, 19, "Mahavir Jayanti", "Mahavir Jayanti"),
            Amtlich(5, 17, "Id-ul-Zuha (Bakrid)", "Opferfest"),
            Amtlich(5, 20, "Budha Purnima", "Buddha Purnima"),
            Amtlich(6, 16, "Muharram", "Muharram"),
            Amtlich(8, 15, "Independence Day and Milad-un-Nabi", "Unabhängigkeitstag und Geburtstag des Propheten"),
            Amtlich(8, 25, "Janmashtami (Vaishnav)", "Janmashtami"),
            Amtlich(10, 2, "Mahatma Gandhi's Birthday", "Gandhis Geburtstag"),
            Amtlich(10, 9, "Dussehra (Vijaya Dashmi)", "Dussehra"),
            Amtlich(10, 29, "Diwali (Deepavali)", "Diwali"),
            Amtlich(11, 14, "Guru Nanak's Birthday", "Geburtstag von Guru Nanak"),
            Amtlich(12, 25, "Christmas Day", "Weihnachtstag"),
        )),
        "MM" to mapOf(2027 to listOf(
            Amtlich(1, 1, "New Year's Day", "Neujahr"),
            Amtlich(1, 4, "Independence Day", "Unabhängigkeitstag"),
            Amtlich(1, 8, "Karen New Year", "Karen-Neujahr"),
            Amtlich(2, 7, "Chinese New Year", "Chinesisches Neujahr"),
            Amtlich(2, 12, "Union Day", "Unionstag"),
            Amtlich(3, 1, "Peasants' Day (2 days)", "Tag der Bauern (2 Tage)"),
            Amtlich(3, 22, "Full Moon Day of Tabaung", "Vollmondtag von Tabaung"),
            Amtlich(3, 27, "Armed Forces Day", "Tag der Streitkräfte"),
            Amtlich(4, 10, "Thingyan, Myanmar New Year (9 days)", "Thingyan, Myanmar-Neujahr (9 Tage)"),
            Amtlich(5, 1, "Labour Day", "Tag der Arbeit"),
            Amtlich(5, 20, "Full Moon Day of Kason (2 days)", "Vollmondtag von Kason (2 Tage)"),
            Amtlich(7, 18, "Full Moon Day of Waso", "Vollmondtag von Waso"),
            Amtlich(7, 19, "Martyrs' Day", "Märtyrertag"),
            Amtlich(10, 14, "Thadingyut (3 days)", "Thadingyut (3 Tage)"),
            Amtlich(11, 13, "Full Moon Day of Tazaungmone", "Vollmondtag von Tazaungmone"),
            Amtlich(11, 22, "National Victory Day (2 days)", "Nationaler Siegestag (2 Tage)"),
            Amtlich(12, 25, "Christmas Day", "Weihnachtstag"),
            Amtlich(12, 27, "Karen New Year (2 days)", "Karen-Neujahr (2 Tage)"),
        )),
    )

    // Die naechsten n Feiertage ab heute (heute eingeschlossen); leer fuer Laender ohne Liste. Fuer Jahre mit amtlicher Liste gilt
    // sie (amtlich = true), sonst nur die festen Termine (fest = true).
    fun naechsteFeste(a2: String, heute: LocalDate, n: Int = 3): List<LaenderZusatz.Feiertag> {
        val liste = FEST[a2] ?: return emptyList()
        val alle = (heute.year..heute.year + 1).flatMap { jahr ->
            val amtlich = AMTLICH[a2]?.get(jahr)
            if (amtlich != null) amtlich.map { LaenderZusatz.Feiertag(LocalDate.of(jahr, it.monat, it.tag), it.en, it.de, amtlich = true) }
            else liste.map { LaenderZusatz.Feiertag(LocalDate.of(jahr, it.monat, it.tag), it.name, it.name, fest = true) }
        }
        return alle.filter { !it.datum.isBefore(heute) }.sortedBy { it.datum }.take(n)
    }

    fun hatAmtlicheListe(a2: String, jahr: Int) = AMTLICH[a2]?.containsKey(jahr) == true
}
