package app.tryfolio

import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.FinderScores
import app.tryfolio.engine.FinderVorlagen
import app.tryfolio.market.Region
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File

// Own filters of the stock finder (0.88): save the selection under a name, recall, rename, delete and alert on
// new hits. File finder-filter.json next to finder-alarme.json (both belong in the backup). The file carries
// only names as text (enum names, field names), so that an unknown value from another version does not make the rest
// unreadable: it drops out on reading. The screener of the uncensored edition puts its filters in the same file (screener).

// One limit of a template with all values (the template itself can change in a later version).
@Serializable
data class FinderGrenzeDaten(
    @SerialName("feld") val feld: String, @SerialName("min") val min: Double? = null, @SerialName("max") val max: Double? = null,
    @SerialName("anteil") val anteil: Double? = null, @SerialName("spitze") val spitze: Int = 0, @SerialName("oben") val oben: Boolean = false, @SerialName("wahl") val wahl: Boolean = false,
)

// The whole selection in the finder: simple filters, template with switched-on limits, sorting (only important for the
// minimum score) and the weights that differ from the default (empty: default).
@Serializable
data class FinderFilterDaten(
    @SerialName("branche") val branche: String? = null,
    @SerialName("land") val land: String? = null,
    @SerialName("region") val region: String? = null,
    @SerialName("groesse") val groesse: String? = null,
    @SerialName("dividende") val dividende: Double? = null,
    @SerialName("einordnung") val einordnung: String? = null,
    @SerialName("mindest") val mindest: Double = 0.0,
    @SerialName("solideBilanz") val solideBilanz: Boolean = false,
    @SerialName("ohneWarnung") val ohneWarnung: Boolean = false,
    @SerialName("vorlage") val vorlage: String? = null,
    @SerialName("grenzen") val grenzen: List<FinderGrenzeDaten> = emptyList(),
    @SerialName("sortierung") val sortierung: String? = null,
    @SerialName("gewichte") val gewichte: Map<String, Double> = emptyMap(),
)

// One saved filter. filter: stock finder; screener: choice of the screener (uncensored edition only, keys and
// values as text). The open edition does not show entries without filter, but keeps them when writing.
@Serializable
data class GespeicherterFilter(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("universum") val universum: String = "ALLE",
    @SerialName("filter") val filter: FinderFilterDaten? = null,
    @SerialName("screener") val screener: Map<String, String>? = null,
    @SerialName("erstellt") val erstellt: Long = 0L,
)

object FinderFilterUmsetzung {
    private inline fun <reified E : Enum<E>> lesen(name: String?): E? = if (name == null) null else enumValues<E>().firstOrNull { it.name == name }

    fun grenze(g: FinderVorlagen.Grenze) = FinderGrenzeDaten(g.feld.name, g.min, g.max, g.anteil, g.spitze, g.oben, g.wahl)

    // A limit with an unknown field (from another version) drops out
    fun grenze(d: FinderGrenzeDaten): FinderVorlagen.Grenze? =
        lesen<FinderVorlagen.Feld>(d.feld)?.let { FinderVorlagen.Grenze(it, d.min, d.max, d.anteil, d.spitze, d.oben, d.wahl) }

    fun sortierungText(s: Aktienfinder.Sortierung): String = when (s) {
        Aktienfinder.Sortierung.Gesamt, Aktienfinder.Sortierung.EtfAnteil -> "gesamt"
        is Aktienfinder.Sortierung.Teil -> "teil:" + s.bereich.name
        Aktienfinder.Sortierung.Dividende -> "dividende"
        Aktienfinder.Sortierung.Boersenwert -> "boersenwert"
        is Aktienfinder.Sortierung.NachFeld -> "feld:" + s.feld.name + ":" + (if (s.aufsteigend) "auf" else "ab")
        is Aktienfinder.Sortierung.Rang -> "rang"
        is Aktienfinder.Sortierung.Score -> "score:" + s.art.name
    }

    fun sortierung(d: FinderFilterDaten): Aktienfinder.Sortierung {
        val t = d.sortierung ?: return Aktienfinder.Sortierung.Gesamt
        val teile = t.split(':')
        return when (teile[0]) {
            "teil" -> lesen<Bereich>(teile.getOrNull(1))?.let { Aktienfinder.Sortierung.Teil(it) }
            "dividende" -> Aktienfinder.Sortierung.Dividende
            "boersenwert" -> Aktienfinder.Sortierung.Boersenwert
            "feld" -> lesen<FinderVorlagen.Feld>(teile.getOrNull(1))?.let { Aktienfinder.Sortierung.NachFeld(it, teile.getOrNull(2) == "auf") }
            "rang" -> FinderVorlagen.vorlage(d.vorlage)?.rang?.takeIf { it.isNotEmpty() }?.let { Aktienfinder.Sortierung.Rang(it) }
            "score" -> lesen<FinderScores.Art>(teile.getOrNull(1))?.let { Aktienfinder.Sortierung.Score(it) }
            else -> null
        } ?: Aktienfinder.Sortierung.Gesamt
    }

    // Only weights that differ from the default
    fun daten(f: Aktienfinder.Filter, s: Aktienfinder.Sortierung, gewichte: Map<Bereich, Double>): FinderFilterDaten = FinderFilterDaten(
        branche = f.branche, land = f.land, region = f.region, groesse = f.groesse?.name, dividende = f.dividende,
        einordnung = f.einordnung?.name, mindest = f.mindest, solideBilanz = f.solideBilanz, ohneWarnung = f.ohneWarnung,
        vorlage = f.vorlage, grenzen = f.grenzen.map { grenze(it) }, sortierung = sortierungText(s),
        gewichte = gewichte.filter { (b, w) -> w != b.gewicht.toDouble() }.mapKeys { it.key.name },
    )

    fun filter(d: FinderFilterDaten): Aktienfinder.Filter = Aktienfinder.Filter(
        branche = d.branche, land = d.land, region = d.region, groesse = lesen<Aktienfinder.Groesse>(d.groesse), dividende = d.dividende,
        einordnung = lesen<Aktienfinder.Einordnung>(d.einordnung), mindest = d.mindest, solideBilanz = d.solideBilanz,
        ohneWarnung = d.ohneWarnung, grenzen = d.grenzen.mapNotNull { grenze(it) }, vorlage = d.vorlage,
    )

    // All areas, default where nothing is stored
    fun gewichte(d: FinderFilterDaten): Map<Bereich, Double> =
        Bereich.entries.associateWith { b -> d.gewichte[b.name] ?: b.gewicht.toDouble() }
}

// ------------------------------------------------------------ List (pure calculation)

object FinderFilterListe {
    const val MAX_NAME = 40

    fun bereinigt(name: String): String = name.replace('\n', ' ').trim().take(MAX_NAME).trim()

    // A name that does not yet occur in the list (without the filter ausser); otherwise with " (2)", " (3)" ...
    fun eindeutig(liste: List<GespeicherterFilter>, name: String, ausser: String? = null): String {
        val belegt = liste.filter { it.id != ausser }.map { it.name.lowercase() }.toSet()
        if (name.lowercase() !in belegt) return name
        var n = 2
        while ((name + " ($n)").lowercase() in belegt) n++
        return name + " ($n)"
    }

    // Suggestion for the name: "Filter 1", "Filter 2" ...
    fun vorschlag(liste: List<GespeicherterFilter>, vorsilbe: String): String {
        var n = 1
        while (liste.any { it.name.equals("$vorsilbe $n", ignoreCase = true) }) n++
        return "$vorsilbe $n"
    }

    // Saves under a name: same name (ignoring case) and same kind replaces the previous filter and keeps its
    // identifier (so an alert stays attached). Returns: new list and the saved entry; ueberschrieben: identifier of the replaced one.
    class Ergebnis(val liste: List<GespeicherterFilter>, val gespeichert: GespeicherterFilter, val ueberschrieben: Boolean)

    fun speichern(
        liste: List<GespeicherterFilter>, name: String, universum: String, filter: FinderFilterDaten?, screener: Map<String, String>?,
        jetzt: Long, neueId: String,
    ): Ergebnis? {
        val n = bereinigt(name)
        if (n.isEmpty()) return null
        val gleich = liste.firstOrNull { it.name.equals(n, ignoreCase = true) && (it.screener != null) == (screener != null) }
        val neu = GespeicherterFilter(gleich?.id ?: neueId, n, universum, filter, screener, gleich?.erstellt ?: jetzt)
        val l = if (gleich == null) liste + neu else liste.map { if (it.id == gleich.id) neu else it }
        return Ergebnis(l, neu, gleich != null)
    }

    // New name; an empty name changes nothing (null). An already taken name gets " (2)".
    fun umbenennen(liste: List<GespeicherterFilter>, id: String, name: String): Pair<List<GespeicherterFilter>, String>? {
        val n = bereinigt(name)
        if (n.isEmpty() || liste.none { it.id == id }) return null
        val frei = eindeutig(liste, n, ausser = id)
        return liste.map { if (it.id == id) it.copy(name = frei) else it } to frei
    }

    fun ohne(liste: List<GespeicherterFilter>, id: String): List<GespeicherterFilter> = liste.filterNot { it.id == id }
}

// Read and write the file as text: unreadable content yields an empty list, individual unreadable entries drop out.
object FinderFilterJson {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val liste = kotlinx.serialization.builtins.ListSerializer(GespeicherterFilter.serializer())

    fun lesen(text: String): List<GespeicherterFilter> {
        val ganz = runCatching { json.decodeFromString(liste, text) }.getOrNull()
        if (ganz != null) return ganz.filter { it.id.isNotBlank() && it.name.isNotBlank() }
        // Try individually, so that one damaged entry does not take all with it
        val roh = runCatching { json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonArray }.getOrNull() ?: return emptyList()
        return roh.mapNotNull { e -> runCatching { json.decodeFromJsonElement(GespeicherterFilter.serializer(), e) }.getOrNull() }
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }
    }

    // Like lesen, but null if the text is not a readable array (damaged file): this way a writer does not overwrite it with
    // an empty list. An empty file is an empty list.
    fun lesenGeprueft(text: String): List<GespeicherterFilter>? {
        if (text.isBlank()) return emptyList()
        runCatching { json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonArray }.getOrNull() ?: return null
        return lesen(text)
    }

    fun schreiben(l: List<GespeicherterFilter>): String = json.encodeToString(liste, l)
}

// ------------------------------------------------------------ Hits and reconciliation (pure calculation)

object FinderFilterAbgleich {
    // Check per security of the market with the whole saved selection: first the simple filters, then limits and rules
    // of the template (like the list in the finder). The order of the hits follows the sorting. JA: matches for sure, OFFEN: still
    // waiting for profile or daily prices, NEIN: does not match. Computed with the saved weights, not with those of the device.
    fun status(daten: List<Aktienfinder.Daten>, f: FinderFilterDaten, jetzt: Long): Map<String, FinderVorlagen.Pruefung> {
        val ergebnisse = Aktienfinder.bewerten(daten, FinderFilterUmsetzung.gewichte(f))
        val a = Aktienfinder.auswahlGeprueft(
            ergebnisse, FinderFilterUmsetzung.filter(f), FinderFilterUmsetzung.sortierung(f), jetzt, regionVon = { Region.ofCountry(it) },
        )
        val aus = LinkedHashMap<String, FinderVorlagen.Pruefung>()
        // Without limits the check is empty: everything in the list counts as a hit
        for (e in a.liste) aus[e.symbol] = a.pruefung[e.symbol] ?: FinderVorlagen.Pruefung.JA
        for (d in daten) if (d.symbol !in aus) aus[d.symbol] = FinderVorlagen.Pruefung.NEIN
        return aus
    }

    // Like finderAlarmAbgleich: known stays what still matches or waits for data; new are certain hits that were not
    // remembered before. Before the first check (bekannt null) it is only remembered.
    fun abgleich(status: Map<String, FinderVorlagen.Pruefung>, bekanntVorher: List<String>?): Pair<List<String>, List<String>> {
        val treffer = status.filterValues { it == FinderVorlagen.Pruefung.JA }.keys
        val vorher = bekanntVorher.orEmpty().toSet()
        val neu = if (bekanntVorher == null) emptyList() else treffer.filter { it !in vorher }
        val bekannt = (vorher + treffer).filter { status[it] != null && status[it] != FinderVorlagen.Pruefung.NEIN }
        return bekannt to neu
    }
}

// ------------------------------------------------------------ File and alerts

// Keys of the alerts of saved filters in FinderAlarm.vorlage; the finder's templates never have a colon
fun finderFilterAlarmSchluessel(id: String) = "f:$id"
fun finderScreenerAlarmSchluessel(id: String) = "s:$id"

const val FINDER_SCREENER_UNIVERSUM = "SCREENER"

private val filterSperre = Mutex()

suspend fun AppState.finderFilterLesen(): List<GespeicherterFilter> = withContext(Dispatchers.IO) {
    runCatching { FinderFilterJson.lesen(SichereDatei(File(store.ordner, "finder-filter.json")).lesen().toString(Charsets.UTF_8)) }.getOrDefault(emptyList())
}

// For changing the file: null if it is there but cannot be read (then write nothing, the file stays for a
// rescue). If the file is missing, the list is empty.
private suspend fun AppState.finderFilterLesenGeprueft(): List<GespeicherterFilter>? = withContext(Dispatchers.IO) {
    val d = File(store.ordner, "finder-filter.json")
    if (!d.exists()) return@withContext emptyList()
    runCatching { FinderFilterJson.lesenGeprueft(SichereDatei(d).lesen().toString(Charsets.UTF_8)) }.getOrNull()
}

private suspend fun AppState.finderFilterSchreiben(l: List<GespeicherterFilter>) {
    withContext(Dispatchers.IO) { runCatching { SichereDatei(File(store.ordner, "finder-filter.json")).schreiben(FinderFilterJson.schreiben(l).toByteArray()) } }
}

private fun neueFilterId(): String = java.util.UUID.randomUUID().toString().take(8)

// Saves the selection; if the replaced filter carries an alert, it gets the new selection (and remembers the state anew).
// Lock order: first filter, then alert.
suspend fun AppState.finderFilterSpeichern(
    name: String, universum: String, filter: FinderFilterDaten?, screener: Map<String, String>? = null,
): GespeicherterFilter? = filterSperre.withLock {
    val bisher = finderFilterLesenGeprueft() ?: return@withLock null
    val e = FinderFilterListe.speichern(bisher, name, universum, filter, screener, System.currentTimeMillis(), neueFilterId()) ?: return@withLock null
    finderFilterSchreiben(e.liste)
    if (e.ueberschrieben) alarmSperre.withLock {
        val schluessel = if (screener != null) finderScreenerAlarmSchluessel(e.gespeichert.id) else finderFilterAlarmSchluessel(e.gespeichert.id)
        val alle = finderAlarmeLesenGeprueft() ?: return@withLock
        if (alle.any { it.vorlage == schluessel }) finderAlarmeSchreiben(alle.map {
            if (it.vorlage != schluessel) it
            else it.copy(universum = universum, name = e.gespeichert.name, filter = filter, screener = screener, bekannt = null)
        })
    }
    e.gespeichert
}

// [0.88] Add filters from a backup or the sync (same identifier only once, existing ones stay); number of new ones.
suspend fun AppState.finderFilterDazu(neu: List<GespeicherterFilter>): Int = filterSperre.withLock {
    val alt = finderFilterLesenGeprueft() ?: return@withLock 0
    val ids = alt.mapTo(HashSet()) { it.id }
    val dazu = neu.filter { it.id.isNotBlank() && it.name.isNotBlank() && it.id !in ids }.distinctBy { it.id }
    if (dazu.isNotEmpty()) finderFilterSchreiben(alt + dazu)
    dazu.size
}

suspend fun AppState.finderFilterUmbenennen(id: String, name: String): String? = filterSperre.withLock {
    val l = finderFilterLesenGeprueft() ?: return@withLock null
    val (neu, frei) = FinderFilterListe.umbenennen(l, id, name) ?: return@withLock null
    finderFilterSchreiben(neu)
    alarmSperre.withLock {
        val alle = finderAlarmeLesenGeprueft() ?: return@withLock
        val gesucht = setOf(finderFilterAlarmSchluessel(id), finderScreenerAlarmSchluessel(id))
        if (alle.any { it.vorlage in gesucht }) finderAlarmeSchreiben(alle.map { if (it.vorlage in gesucht) it.copy(name = frei) else it })
    }
    frei
}

// Deletes the filter and its alert; returns the remaining list.
suspend fun AppState.finderFilterLoeschen(id: String): List<GespeicherterFilter> = filterSperre.withLock {
    // Unreadable file: delete or write nothing
    val bisher = finderFilterLesenGeprueft() ?: return@withLock emptyList()
    val neu = FinderFilterListe.ohne(bisher, id)
    finderFilterSchreiben(neu)
    alarmSperre.withLock {
        val alle = finderAlarmeLesenGeprueft() ?: return@withLock
        val gesucht = setOf(finderFilterAlarmSchluessel(id), finderScreenerAlarmSchluessel(id))
        if (alle.any { it.vorlage in gesucht }) finderAlarmeSchreiben(alle.filterNot { it.vorlage in gesucht })
    }
    neu
}

// Switch an alert on a saved filter on or off; true if it is on afterwards. The alert carries a copy of the
// selection, so that the check in the background needs nothing from the UI.
suspend fun AppState.finderFilterAlarmUmschalten(g: GespeicherterFilter): Boolean = alarmSperre.withLock {
    val schluessel = if (g.screener != null) finderScreenerAlarmSchluessel(g.id) else finderFilterAlarmSchluessel(g.id)
    val alt = finderAlarmeLesenGeprueft() ?: return@withLock finderAlarmeLesen().any { it.universum == g.universum && it.vorlage == schluessel }
    val da = alt.any { it.universum == g.universum && it.vorlage == schluessel }
    finderAlarmeSchreiben(
        if (da) finderAlarmeOhne(alt, g.universum, schluessel)
        else alt + FinderAlarm(g.universum, schluessel, emptyList(), name = g.name, filter = g.filter, screener = g.screener),
    )
    !da
}

suspend fun AppState.finderFilterAlarmAn(g: GespeicherterFilter): Boolean {
    val schluessel = if (g.screener != null) finderScreenerAlarmSchluessel(g.id) else finderFilterAlarmSchluessel(g.id)
    return finderAlarmeLesen().any { it.universum == g.universum && it.vorlage == schluessel }
}
