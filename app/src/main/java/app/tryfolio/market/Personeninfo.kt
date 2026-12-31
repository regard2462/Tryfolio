package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Short info on persons in copytrading (since 5.92): party, chamber, state and district, since when in the chamber and
// committees with role. Representatives and senators by Bioguide ID (p) from unitedstates/congress-legislators
// (CC0), other members of government by ID (x, party only, from Wikidata, CC0). Shipped under
// copytrading/personen.json, built by tools/copytrading/personen.py and regierung_bilder.py.
@Serializable
data class Personeninfo(
    val stand: String = "",
    val quelle: String = "",
    val p: Map<String, Info> = emptyMap(),
    val x: Map<String, Info> = emptyMap(),
) {
    @Serializable
    data class Info(
        // Party: R, D, I (independent) or L.
        val pa: String = "",
        // Chamber: rep (House of Representatives) or sen (Senate).
        val k: String = "",
        // State (abbreviation) and district (0 = whole state).
        val st: String = "",
        val d: Int? = null,
        // Start of the current run of terms in this chamber (YYYY-MM-DD).
        val seit: String = "",
        // Committees: name and role (empty, Chair, Chairman, Ranking Member, Vice Chair ...).
        val a: List<List<String>> = emptyList(),
        // End of membership for former members (5.96), otherwise empty.
        val bis: String = "",
    ) {
        val seitJahr: Int? get() = seit.take(4).toIntOrNull()
        val bisJahr: Int? get() = bis.take(4).toIntOrNull()

        // Committees with a role first; role empty for ordinary members.
        val ausschuesse: List<Pair<String, String>> get() = a.mapNotNull { z -> z.getOrNull(0)?.let { it to z.getOrElse(1) { "" } } }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun readFrom(text: String): Personeninfo? = runCatching { json.decodeFromString<Personeninfo>(text) }.getOrNull()

        // Names of the states and territories (proper names, the same in both languages except California).
        val STAATEN = mapOf(
            "AL" to "Alabama", "AK" to "Alaska", "AZ" to "Arizona", "AR" to "Arkansas", "CA" to "California", "CO" to "Colorado",
            "CT" to "Connecticut", "DE" to "Delaware", "FL" to "Florida", "GA" to "Georgia", "HI" to "Hawaii", "ID" to "Idaho",
            "IL" to "Illinois", "IN" to "Indiana", "IA" to "Iowa", "KS" to "Kansas", "KY" to "Kentucky", "LA" to "Louisiana",
            "ME" to "Maine", "MD" to "Maryland", "MA" to "Massachusetts", "MI" to "Michigan", "MN" to "Minnesota", "MS" to "Mississippi",
            "MO" to "Missouri", "MT" to "Montana", "NE" to "Nebraska", "NV" to "Nevada", "NH" to "New Hampshire", "NJ" to "New Jersey",
            "NM" to "New Mexico", "NY" to "New York", "NC" to "North Carolina", "ND" to "North Dakota", "OH" to "Ohio", "OK" to "Oklahoma",
            "OR" to "Oregon", "PA" to "Pennsylvania", "RI" to "Rhode Island", "SC" to "South Carolina", "SD" to "South Dakota",
            "TN" to "Tennessee", "TX" to "Texas", "UT" to "Utah", "VT" to "Vermont", "VA" to "Virginia", "WA" to "Washington",
            "WV" to "West Virginia", "WI" to "Wisconsin", "WY" to "Wyoming", "DC" to "District of Columbia", "PR" to "Puerto Rico",
            "GU" to "Guam", "VI" to "U.S. Virgin Islands", "AS" to "American Samoa", "MP" to "Northern Mariana Islands",
        )
    }
}
