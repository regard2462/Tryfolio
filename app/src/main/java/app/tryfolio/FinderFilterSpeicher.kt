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

// Eigene Filter des Aktienfinders (0.88): die Auswahl unter einem Namen speichern, abrufen, umbenennen, loeschen und auf
// neue Treffer alarmieren. Datei finder-filter.json neben finder-alarme.json (beide gehoeren ins Backup). Die Datei traegt
// nur Namen als Text (Enum-Namen, Feldnamen), damit ein unbekannter Wert aus einer anderen Version den Rest nicht unlesbar
// macht: er faellt beim Lesen weg. Der Screener der unzensierten Fassung legt seine Filter in dieselbe Datei (screener).

// Eine Grenze einer Vorlage mit allen Werten (die Vorlage selbst kann sich in einer spaeteren Version aendern).
@Serializable
data class FinderGrenzeDaten(
    @SerialName("feld") val feld: String, @SerialName("min") val min: Double? = null, @SerialName("max") val max: Double? = null,
    @SerialName("anteil") val anteil: Double? = null, @SerialName("spitze") val spitze: Int = 0, @SerialName("oben") val oben: Boolean = false, @SerialName("wahl") val wahl: Boolean = false,
)

// Die ganze Auswahl im Finder: einfache Filter, Vorlage mit eingeschalteten Grenzen, Sortierung (nur fuer die
// Mindestpunktzahl wichtig) und die Gewichte, die von der Vorgabe abweichen (leer: Vorgabe).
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

// Ein gespeicherter Filter. filter: Aktienfinder; screener: Wahl des Screeners (nur unzensierte Fassung, Schluessel und
// Werte als Text). Die offene Fassung zeigt Eintraege ohne filter nicht, behaelt sie aber beim Schreiben.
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

    // Grenze mit unbekanntem Feld (aus einer anderen Version) faellt weg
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

    // Nur Gewichte, die von der Vorgabe abweichen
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

    // Alle Bereiche, Vorgabe wo nichts gespeichert ist
    fun gewichte(d: FinderFilterDaten): Map<Bereich, Double> =
        Bereich.entries.associateWith { b -> d.gewichte[b.name] ?: b.gewicht.toDouble() }
}

// ------------------------------------------------------------ Liste (reine Rechnung)

object FinderFilterListe {
    const val MAX_NAME = 40

    fun bereinigt(name: String): String = name.replace('\n', ' ').trim().take(MAX_NAME).trim()

    // Name, der in der Liste noch nicht vorkommt (ohne den Filter ausser); sonst mit " (2)", " (3)" ...
    fun eindeutig(liste: List<GespeicherterFilter>, name: String, ausser: String? = null): String {
        val belegt = liste.filter { it.id != ausser }.map { it.name.lowercase() }.toSet()
        if (name.lowercase() !in belegt) return name
        var n = 2
        while ((name + " ($n)").lowercase() in belegt) n++
        return name + " ($n)"
    }

    // Vorschlag fuer den Namen: "Filter 1", "Filter 2" ...
    fun vorschlag(liste: List<GespeicherterFilter>, vorsilbe: String): String {
        var n = 1
        while (liste.any { it.name.equals("$vorsilbe $n", ignoreCase = true) }) n++
        return "$vorsilbe $n"
    }

    // Speichert unter einem Namen: gleicher Name (ohne Gross/Klein) und gleiche Art ersetzt den bisherigen Filter und behaelt seine
    // Kennung (so bleibt ein Alarm dran). Rueckgabe: neue Liste und der gespeicherte Eintrag; ueberschrieben: Kennung des ersetzten.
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

    // Neuer Name; leerer Name aendert nichts (null). Ein schon vergebener Name bekommt " (2)".
    fun umbenennen(liste: List<GespeicherterFilter>, id: String, name: String): Pair<List<GespeicherterFilter>, String>? {
        val n = bereinigt(name)
        if (n.isEmpty() || liste.none { it.id == id }) return null
        val frei = eindeutig(liste, n, ausser = id)
        return liste.map { if (it.id == id) it.copy(name = frei) else it } to frei
    }

    fun ohne(liste: List<GespeicherterFilter>, id: String): List<GespeicherterFilter> = liste.filterNot { it.id == id }
}

// Datei lesen und schreiben als Text: unlesbarer Inhalt ergibt eine leere Liste, einzelne unlesbare Eintraege fallen weg.
object FinderFilterJson {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val liste = kotlinx.serialization.builtins.ListSerializer(GespeicherterFilter.serializer())

    fun lesen(text: String): List<GespeicherterFilter> {
        val ganz = runCatching { json.decodeFromString(liste, text) }.getOrNull()
        if (ganz != null) return ganz.filter { it.id.isNotBlank() && it.name.isNotBlank() }
        // Einzeln versuchen, damit ein beschaedigter Eintrag nicht alle mitnimmt
        val roh = runCatching { json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonArray }.getOrNull() ?: return emptyList()
        return roh.mapNotNull { e -> runCatching { json.decodeFromJsonElement(GespeicherterFilter.serializer(), e) }.getOrNull() }
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }
    }

    // Wie lesen, aber null, wenn der Text kein lesbares Feld ist (beschaedigte Datei): so ueberschreibt ein Schreiber sie nicht mit
    // einer leeren Liste. Eine leere Datei ist eine leere Liste.
    fun lesenGeprueft(text: String): List<GespeicherterFilter>? {
        if (text.isBlank()) return emptyList()
        runCatching { json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonArray }.getOrNull() ?: return null
        return lesen(text)
    }

    fun schreiben(l: List<GespeicherterFilter>): String = json.encodeToString(liste, l)
}

// ------------------------------------------------------------ Treffer und Abgleich (reine Rechnung)

object FinderFilterAbgleich {
    // Pruefung je Wert des Markts mit der ganzen gespeicherten Auswahl: erst die einfachen Filter, dann Grenzen und Regeln
    // der Vorlage (wie die Liste im Finder). Die Reihenfolge der Treffer folgt der Sortierung. JA: passt sicher, OFFEN: wartet
    // noch auf Profil oder Tageskurse, NEIN: passt nicht. Gerechnet mit den gespeicherten Gewichten, nicht mit denen des Geraets.
    fun status(daten: List<Aktienfinder.Daten>, f: FinderFilterDaten, jetzt: Long): Map<String, FinderVorlagen.Pruefung> {
        val ergebnisse = Aktienfinder.bewerten(daten, FinderFilterUmsetzung.gewichte(f))
        val a = Aktienfinder.auswahlGeprueft(
            ergebnisse, FinderFilterUmsetzung.filter(f), FinderFilterUmsetzung.sortierung(f), jetzt, regionVon = { Region.ofCountry(it) },
        )
        val aus = LinkedHashMap<String, FinderVorlagen.Pruefung>()
        // Ohne Grenzen ist die Pruefung leer: alles in der Liste gilt als Treffer
        for (e in a.liste) aus[e.symbol] = a.pruefung[e.symbol] ?: FinderVorlagen.Pruefung.JA
        for (d in daten) if (d.symbol !in aus) aus[d.symbol] = FinderVorlagen.Pruefung.NEIN
        return aus
    }

    // Wie finderAlarmAbgleich: bekannt bleibt, was noch passt oder auf Daten wartet; neu sind sichere Treffer, die vorher
    // nicht gemerkt waren. Vor der ersten Pruefung (bekannt null) wird nur gemerkt.
    fun abgleich(status: Map<String, FinderVorlagen.Pruefung>, bekanntVorher: List<String>?): Pair<List<String>, List<String>> {
        val treffer = status.filterValues { it == FinderVorlagen.Pruefung.JA }.keys
        val vorher = bekanntVorher.orEmpty().toSet()
        val neu = if (bekanntVorher == null) emptyList() else treffer.filter { it !in vorher }
        val bekannt = (vorher + treffer).filter { status[it] != null && status[it] != FinderVorlagen.Pruefung.NEIN }
        return bekannt to neu
    }
}

// ------------------------------------------------------------ Datei und Alarme

// Schluessel der Alarme gespeicherter Filter in FinderAlarm.vorlage; die Vorlagen des Finders haben nie einen Doppelpunkt
fun finderFilterAlarmSchluessel(id: String) = "f:$id"
fun finderScreenerAlarmSchluessel(id: String) = "s:$id"

const val FINDER_SCREENER_UNIVERSUM = "SCREENER"

private val filterSperre = Mutex()

suspend fun AppState.finderFilterLesen(): List<GespeicherterFilter> = withContext(Dispatchers.IO) {
    runCatching { FinderFilterJson.lesen(SichereDatei(File(store.ordner, "finder-filter.json")).lesen().toString(Charsets.UTF_8)) }.getOrDefault(emptyList())
}

// Zum Aendern der Datei: null, wenn sie da ist, sich aber nicht lesen laesst (dann nichts schreiben, die Datei bleibt fuer eine Rettung
// liegen). Fehlt die Datei, ist die Liste leer.
private suspend fun AppState.finderFilterLesenGeprueft(): List<GespeicherterFilter>? = withContext(Dispatchers.IO) {
    val d = File(store.ordner, "finder-filter.json")
    if (!d.exists()) return@withContext emptyList()
    runCatching { FinderFilterJson.lesenGeprueft(SichereDatei(d).lesen().toString(Charsets.UTF_8)) }.getOrNull()
}

private suspend fun AppState.finderFilterSchreiben(l: List<GespeicherterFilter>) {
    withContext(Dispatchers.IO) { runCatching { SichereDatei(File(store.ordner, "finder-filter.json")).schreiben(FinderFilterJson.schreiben(l).toByteArray()) } }
}

private fun neueFilterId(): String = java.util.UUID.randomUUID().toString().take(8)

// Speichert die Auswahl; trägt der ersetzte Filter einen Alarm, bekommt der die neue Auswahl (und merkt den Stand neu).
// Reihenfolge der Sperren: erst Filter, dann Alarm.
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

// [0.88] Filter aus einer Sicherung oder dem Abgleich dazunehmen (gleiche Kennung nur einmal, vorhandene bleiben); Zahl der neuen.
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

// Loescht den Filter und seinen Alarm; liefert die verbleibende Liste.
suspend fun AppState.finderFilterLoeschen(id: String): List<GespeicherterFilter> = filterSperre.withLock {
    // Unlesbare Datei: nichts loeschen oder schreiben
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

// Alarm auf einen gespeicherten Filter an- oder ausschalten; true, wenn er danach an ist. Der Alarm tragt eine Kopie der
// Auswahl, damit die Pruefung im Hintergrund nichts aus der Oberflaeche braucht.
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
