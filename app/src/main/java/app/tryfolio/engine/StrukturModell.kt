package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Owners and rights (structure): data model. Holders are at the top of the organisation chart, below them the company's share classes.
// Everything that was not read is null and appears as "nicht geprueft" (not checked), never as a guess.
object Struktur {

    // Kind of a holder (string, because the model is stored and read from the maintained bundle)
    object Art {
        const val PERSON = "PERSON"
        const val FAMILIE = "FAMILIE"
        const val STIFTUNG = "STIFTUNG"
        const val HOLDING = "HOLDING"
        const val STAAT = "STAAT"
        const val FONDS = "FONDS"
        const val INSTITUTIONEN = "INSTITUTIONEN"
        const val STREUBESITZ = "STREUBESITZ"
        const val GRUPPE = "GRUPPE"
        const val MUTTER = "MUTTER"
        const val TRUST = "TRUST"
    }

    // Kind of a share class
    object GArt {
        const val STAMM = "STAMM"
        const val VORZUG = "VORZUG"
        const val ADS = "ADS"
        const val GENUSS = "GENUSS"
        const val ZERTIFIKAT = "ZERTIFIKAT"
    }

    // Indications from the text of the documents (indication, not a number)
    object Flag {
        const val ADR = "ADR"
        const val VIE = "VIE"
        const val MEHRSTIMMEN = "MEHRSTIMMEN"
        const val OHNE_STIMME = "OHNE_STIMME"
        const val GOLDEN = "GOLDEN"
        const val DE_VORZUG = "DE_VORZUG"
        // The normal case "one vote per share" is in the document (sentence on voting rights read)
        const val EINE_STIMME = "EINE_STIMME"
    }

    @Serializable
    data class Text(val de: String, val en: String) {
        fun je(deutsch: Boolean): String = if (deutsch) de else en
    }

    // Source with link; stand YYYY-MM-DD of the document
    @Serializable
    data class Beleg(val name: String, val url: String? = null, val stand: String = "")

    // kapital: percent of all shares; stimmen: percent of all votes; klasse: percent of the class (if reported that way).
    // Missing percentages are calculated by the display from klasse, as far as the share counts are known.
    @Serializable
    data class Halter(
        val name: String,
        val art: String,
        val kapital: Double? = null,
        val stimmen: Double? = null,
        val gattung: String? = null,
        val klasse: Double? = null,
        // Percent per share class (ID to percent), when the table names several classes
        val klassen: Map<String, Double> = emptyMap(),
        val notiz: Text? = null,
        val aktivist: Boolean = false,
        val beleg: Int = -1,
    )

    // Intentions of an activist (keyword rules on Item 4 of Schedule 13D, see StrukturRegeln.absicht)
    object Absicht {
        const val BOARD = "BOARD"
        const val VERKAUF = "VERKAUF"
        const val ABSPALTUNG = "ABSPALTUNG"
        const val RUECKKAUF = "RUECKKAUF"
        const val STRATEGIE = "STRATEGIE"
        const val BETEILIGUNG = "BETEILIGUNG"
    }

    // One filing (13D or 13D/A) of an activist: date of the event, share of the class, intentions, source (index in belege)
    @Serializable
    data class Verlauf(val tag: String, val prozent: Double? = null, val absicht: List<String> = emptyList(), val beleg: Int = -1)

    // Activist: latest filing on top, changes as history (newest first)
    @Serializable
    data class Aktivist(val name: String, val aktuell: Verlauf, val verlauf: List<Verlauf> = emptyList())

    object BArt {
        const val WAHL = "WAHL"
        const val VERGUETUNG = "VERGUETUNG"
        const val PRUEFER = "PRUEFER"
        const val ANTRAG = "ANTRAG"
        const val SONST = "SONST"
    }

    // A resolution of the annual general meeting (8-K Item 5.07): votes in units. Approval = for divided by for plus against.
    @Serializable
    data class Beschluss(val titel: String, val art: String, val fuer: Double, val gegen: Double, val enthaltung: Double = 0.0, val broker: Double = 0.0) {
        val zustimmung: Double? get() = (fuer + gegen).takeIf { it > 0 }?.let { fuer * 100.0 / it }
    }

    @Serializable
    data class Versammlung(val tag: String, val beschluesse: List<Beschluss>, val beleg: Int = -1)

    // stimmen: votes per share (0 = none, null = not checked). gewicht: economic value per share relative to the
    // main class (Berkshire B: 1/1500). wirtschaftlich false: no claim to earnings (founder classes, certificates, ADS).
    // stimmenAnteil and kapitalAnteil are set only by the maintained bundle (fixed quotas); otherwise the display calculates.
    // ads: shares per ADS for depositary receipts, basis: ID of the underlying share class.
    @Serializable
    data class Gattung(
        val id: String,
        val titel: String,
        val kuerzel: String = "",
        val symbole: List<String> = emptyList(),
        val isin: String = "",
        val art: String = GArt.STAMM,
        val stimmen: Double? = null,
        val aktien: Double? = null,
        val gewicht: Double = 1.0,
        val wirtschaftlich: Boolean = true,
        val boerse: Boolean = true,
        val stimmenAnteil: Double? = null,
        val kapitalAnteil: Double? = null,
        val ads: Double? = null,
        val basis: String? = null,
        val dividende: Text? = null,
        val board: Text? = null,
        val notizen: List<Text> = emptyList(),
        val beleg: Int = -1,
    )

    @Serializable
    data class Ergebnis(
        val firma: String = "",
        val gattungen: List<Gattung> = emptyList(),
        val halter: List<Halter> = emptyList(),
        val belege: List<Beleg> = emptyList(),
        val flags: List<String> = emptyList(),
        // Name of the group parent according to GLEIF, empty without one
        val mutter: String = "",
        val notizen: List<Text> = emptyList(),
        // Stand of the information (YYYY-MM-DD), empty if unknown
        val stand: String = "",
        // Maintained entry whose expiry has passed
        val veraltet: Boolean = false,
        val gepflegt: Boolean = false,
        val versammlungen: List<Versammlung> = emptyList(),
        val aktivisten: List<Aktivist> = emptyList(),
        // Sources that were checked for this share (keys, shown as a coverage line)
        val geprueft: List<String> = emptyList(),
    ) {
        val leer: Boolean get() = gattungen.isEmpty() && halter.isEmpty() && mutter.isBlank() && notizen.isEmpty() && versammlungen.isEmpty() && aktivisten.isEmpty()
    }

    // Maintained entry for cases without a free machine-readable source (assets/struktur/sonderfaelle.json)
    @Serializable
    data class Sonderfall(
        val id: String,
        val symbole: List<String> = emptyList(),
        val isins: List<String> = emptyList(),
        val ciks: List<String> = emptyList(),
        val stand: String = "",
        val ablauf: String = "",
        val eintrag: Ergebnis = Ergebnis(),
    )

    @Serializable
    data class Buendel(val version: Int = 1, val eintraege: List<Sonderfall> = emptyList())

    // Stored state per security on the device
    @Serializable
    data class Eintrag(val abgerufen: Long = 0L, val cik: String = "", val ergebnis: Ergebnis? = null)

    @Serializable
    data class Datei(val werte: Map<String, Eintrag> = emptyMap())

    internal val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    fun parseStructureBundle(text: String): Buendel? = runCatching { json.decodeFromString(Buendel.serializer(), text) }.getOrNull()

    fun parseDataFile(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun serializeStructureFile(d: Datei): String = json.encodeToString(Datei.serializer(), d)
}
