package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

// [0.85] Wikipedia-Artikel zu einem Konflikt der Lage: Artikel nur mit Bestaetigung der MediaWiki-API (action=query), Sprache
// deutsch zuerst, englisch nur ohne deutschen Artikel, dazu die Einleitung des Artikels (CC BY-SA 4.0, nur gekuerzt).
// Reine Logik ohne Netz: URLs, Auswerten der Antworten, Sprachwahl, Zuordnung neuer Konflikte zu Treffern, Zwischenspeicher.
object KonfliktArtikel {
    const val GUELTIG_MS = KonfliktWiki.GUELTIG_MS
    // Suchen nach Artikeln neuer Konflikte je Sitzung (je Suche hoechstens zwei Abrufe, 2 s Abstand)
    const val MAX_SUCHEN = 8
    const val MAX_ZEICHEN = 900
    const val MAX_EINTRAEGE = 300

    @Serializable
    data class Artikel(val sprache: String, val titel: String, val url: String, val auszug: String = "")

    // artikel null: bestaetigt, dass es keinen Artikel gibt (auch das gilt 24 Stunden)
    @Serializable
    data class Ergebnis(val z: Long = 0L, val artikel: Artikel? = null)

    // Antwort der API zu einer Sprache: DA (Artikel vorhanden), FEHLT (API meldet missing), UNBEKANNT (keine brauchbare Antwort)
    enum class Stand { DA, FEHLT, UNBEKANNT }

    class Pruefung(val stand: Stand, val artikel: Artikel? = null)

    // endgueltig: darf gespeichert werden (alle noetigen Antworten lagen vor)
    class Wahl(val artikel: Artikel?, val endgueltig: Boolean)

    class Seite(
        val titel: String,
        val vorhanden: Boolean,
        val auszug: String,
        val url: String,
        val deTitel: String?,
        val mehrdeutig: Boolean,
        val rang: Int,
    )

    private val json = Json { ignoreUnknownKeys = true }

    // ------------------------------------------------------------ Adressen

    private const val ABFRAGE = "/w/api.php?action=query&format=json&formatversion=2"
    private const val FELDER = "&prop=extracts|info|pageprops|langlinks&exintro=1&explaintext=1&exlimit=max&inprop=url" +
        "&ppprop=disambiguation&lllang=de&lllimit=max"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // Titel aus einem Adressanhang der kuratierten Tabelle ("B%C3%BCrgerkrieg_in_Myanmar" -> "Bürgerkrieg in Myanmar")
    internal fun titelAusSlug(slug: String): String =
        URLDecoder.decode(slug.replace("+", "%2B"), "UTF-8").replace('_', ' ').trim()

    // Ein Artikel mit Umleitungen: bestaetigt Vorhandensein (missing), liefert Einleitung, Adresse und den deutschen Titel
    fun titelUrl(sprache: String, titel: String): String =
        "https://$sprache.wikipedia.org$ABFRAGE&redirects=1$FELDER&titles=" + enc(titel)

    // Suche im englischen Wikipedia, fuenf Treffer mit Einleitung und deutschem Sprachlink in einer Antwort
    fun suchUrl(begriff: String): String =
        "https://en.wikipedia.org$ABFRAGE$FELDER&generator=search&gsrsearch=" + enc(begriff) + "&gsrnamespace=0&gsrlimit=5"

    fun adresse(sprache: String, titel: String): String =
        "https://$sprache.wikipedia.org/wiki/" + enc(titel.replace(' ', '_'))

    // ------------------------------------------------------------ Antworten auswerten

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    // Seiten der Antwort, nach Rang der Suche sortiert; null ohne brauchbare Antwort (kein JSON, Fehlerobjekt)
    fun parseSeiten(antwort: String): List<Seite>? {
        val wurzel = runCatching { json.parseToJsonElement(antwort).jsonObject }.getOrNull() ?: return null
        val seiten = (wurzel["query"] as? JsonObject)?.get("pages") as? JsonArray ?: return null
        return seiten.mapNotNull { p ->
            val o = p as? JsonObject ?: return@mapNotNull null
            val titel = o.text("title") ?: return@mapNotNull null
            val de = (o["langlinks"] as? JsonArray)?.firstNotNullOfOrNull { l ->
                (l as? JsonObject)?.takeIf { it.text("lang") == "de" }?.text("title")?.takeIf { it.isNotBlank() }
            }
            Seite(
                titel = titel,
                vorhanden = !o.containsKey("missing") && !o.containsKey("invalid"),
                auszug = o.text("extract").orEmpty(),
                url = o.text("fullurl").orEmpty(),
                deTitel = de,
                mehrdeutig = (o["pageprops"] as? JsonObject)?.containsKey("disambiguation") == true,
                rang = (o["index"] as? JsonPrimitive)?.intOrNull ?: Int.MAX_VALUE,
            )
        }.sortedBy { it.rang }
    }

    // Einleitung auf hoechstens MAX_ZEICHEN: ganze Absaetze, ein zu langer erster Absatz endet am letzten Satzende davor.
    // Sonst bleibt der Text, wie Wikipedia ihn liefert.
    fun kuerzeEinleitung(text: String): String {
        val absaetze = text.replace("\r", "").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (absaetze.isEmpty()) return ""
        val erster = absaetze[0]
        if (erster.length > MAX_ZEICHEN) {
            val schnitt = (MAX_ZEICHEN downTo 200).firstOrNull { i ->
                erster[i - 1] in ".!?" && (i == erster.length || erster[i] == ' ') && !(i >= 2 && erster[i - 2].isUpperCase() && (i == 2 || erster[i - 3] == ' '))
            }
            return if (schnitt != null) erster.substring(0, schnitt) else erster
        }
        val aus = StringBuilder(erster)
        for (a in absaetze.drop(1)) {
            if (aus.length + 2 + a.length > MAX_ZEICHEN) break
            aus.append("\n\n").append(a)
        }
        return aus.toString()
    }

    fun artikelAus(sprache: String, s: Seite): Artikel = Artikel(
        sprache, s.titel,
        s.url.takeIf { it.startsWith("https://$sprache.wikipedia.org/wiki/") } ?: adresse(sprache, s.titel),
        if (s.mehrdeutig) "" else kuerzeEinleitung(s.auszug),
    )

    // Antwort zu einem einzelnen Titel: keine Seite oder keine Antwort heisst UNBEKANNT, nie FEHLT
    fun pruefung(sprache: String, seiten: List<Seite>?): Pruefung {
        val s = seiten?.firstOrNull() ?: return Pruefung(Stand.UNBEKANNT)
        // Begriffsklaerungen zaehlen wie ein fehlender Artikel, dann greift die andere Sprache oder die Suche
        return if (s.vorhanden && !s.mehrdeutig) Pruefung(Stand.DA, artikelAus(sprache, s)) else Pruefung(Stand.FEHLT)
    }

    // ------------------------------------------------------------ Sprachwahl

    // Deutsch zuerst, englisch nur wenn der deutsche Artikel fehlt (die API meldet missing); Systemsprache Englisch: englisch.
    // Ohne Antwort zur bevorzugten Sprache wird nicht auf die andere zurueckgefallen und nichts gespeichert.
    fun waehle(deutsch: Boolean, de: Pruefung?, en: Pruefung?): Wahl {
        val erste = (if (deutsch) de else en) ?: Pruefung(Stand.UNBEKANNT)
        val zweite = (if (deutsch) en else de) ?: Pruefung(Stand.UNBEKANNT)
        return when (erste.stand) {
            Stand.DA -> Wahl(erste.artikel, true)
            Stand.FEHLT -> when (zweite.stand) {
                Stand.DA -> Wahl(zweite.artikel, true)
                Stand.FEHLT -> Wahl(null, true)
                Stand.UNBEKANNT -> Wahl(null, false)
            }
            Stand.UNBEKANNT -> Wahl(zweite.artikel?.takeIf { zweite.stand == Stand.DA }, false)
        }
    }

    // ------------------------------------------------------------ Zuordnung neuer Konflikte

    private val REGIERUNG = Regex("""Government of ([^,(|]+)""")
    private val ALIAS = mapOf("is" to "Islamic State")
    // Allgemeine Woerter in Gruppennamen, die allein nichts belegen
    private val ALLGEMEIN = setOf(
        "movement", "front", "forces", "force", "army", "liberation", "party", "national", "people", "armed", "group",
        "militia", "council", "union", "alliance", "revolutionary", "democratic", "united", "popular", "organization",
    )
    // Listen, Zeitleisten und Einzelereignisse (Schlacht, Anschlag, Offensive eines Jahres) sind nicht der Artikel zum Konflikt
    private val TITEL_AUS = listOf("list of", "timeline", "liste ", "chronik", "category", "kategorie", "outline of", "battle of", "siege of", "attack", "massacre", "schlacht")
    private val JAHR_ANFANG = Regex("""^\d{4}""")
    private val KONFLIKT_GENAU = setOf("war", "wars", "crisis", "clashes", "skirmishes", "uprising", "dispute", "intifada")
    private val KONFLIKT_ANFANG = listOf(
        "conflict", "insurg", "rebel", "campaign", "interven", "invasion", "krieg", "konflikt", "aufstand", "krise", "kaempf", "unruhen",
    )

    // Seiten eines Schluessels "SeiteA|SeiteB": Laender je Seite mit Regierung, alle anderen Namen als Gruppen
    class Zerlegt(val laender: List<List<String>>, val gruppen: List<String>) {
        val laenderTokens: List<Set<String>> = laender.map { l -> l.flatMap { KonfliktWiki.kernwoerter(it) }.toSet() }
        val gruppenTokens: List<Set<String>> = gruppen.map { g -> KonfliktWiki.kernwoerter(g).filter { it !in ALLGEMEIN }.toSet() }
    }

    fun zerlege(schluessel: String): Zerlegt {
        val laender = ArrayList<List<String>>()
        val gruppen = ArrayList<String>()
        for (seite in schluessel.split("|").take(2)) {
            val regierungen = REGIERUNG.findAllSparsam(seite).map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.toList()
            if (regierungen.isNotEmpty()) laender += regierungen
            else seite.split(',').map { it.trim() }.filter { it.isNotBlank() }.forEach { gruppen += ALIAS[it.lowercase()] ?: it }
        }
        return Zerlegt(laender, gruppen)
    }

    // Suchbegriffe fuer einen neuen Konflikt, hoechstens zwei: Laender und erste Gruppen, dann nur die Laender
    fun suchbegriffe(schluessel: String): List<String> {
        val z = zerlege(schluessel)
        val laender = z.laender.map { it.first() }
        val voll = (laender + z.gruppen.take(2)).joinToString(" ") + " conflict"
        val nurLaender = laender.joinToString(" ") + " conflict"
        return if (z.gruppen.isEmpty() || laender.isEmpty()) listOf(voll.trim()) else listOf(voll, nurLaender)
    }

    private fun trifft(a: String, b: String): Boolean =
        a == b || (a.length >= 4 && b.length >= 4 && (a.startsWith(b) || b.startsWith(a)))

    private fun hatKonfliktWort(titel: String): Boolean =
        KonfliktWiki.norm(titel).split(' ').any { w ->
            w in KONFLIKT_GENAU || KONFLIKT_ANFANG.any { w.startsWith(it) } || (w.length > 6 && w.contains("krieg"))
        }

    // Punktzahl, mit der ein Titel (und die Einleitung) zum Konflikt passt; null: nicht passend. Regeln: der Titel nennt einen
    // Konflikt (Krieg, Konflikt, Aufstand ...); jedes Land mit Regierung kommt vor (zwei Staaten: im Titel; Staat gegen Gruppe:
    // im Titel oder in der Einleitung); jede Gruppe wird in Titel oder Einleitung genannt. Listen und Zeitleisten zaehlen nicht.
    fun bewerte(z: Zerlegt, titel: String, auszug: String = ""): Int? {
        val t = titel.lowercase()
        if (TITEL_AUS.any { t.startsWith(it) } || JAHR_ANFANG.containsMatchIn(titel)) return null
        if (!hatKonfliktWort(titel)) return null
        if (z.laender.isEmpty() && z.gruppen.isEmpty()) return null
        val titelWoerter = KonfliktWiki.kernwoerter(titel)
        val textWoerter = KonfliktWiki.kernwoerter(titel + " " + auszug.take(400))
        val mitGruppen = z.gruppen.isNotEmpty()
        val imTitel = z.laenderTokens.count { seite -> seite.any { w -> titelWoerter.any { trifft(it, w) } } }
        val imText = if (mitGruppen) z.laenderTokens.count { seite -> seite.any { w -> textWoerter.any { trifft(it, w) } } } else imTitel
        if (imText < z.laenderTokens.size) return null
        var gruppenTreffer = 0
        if (mitGruppen) {
            gruppenTreffer = z.gruppenTokens.count { g ->
                g.isNotEmpty() && g.count { w -> textWoerter.any { trifft(it, w) } } >= minOf(g.size, 2)
            }
            if (gruppenTreffer == 0) return null
        }
        return imTitel * 2 + (imText - imTitel) + gruppenTreffer * 3 + 1
    }

    // Bester Treffer einer Suche: nur vorhandene Seiten ohne Begriffsklaerung, hoechste Punktzahl, bei Gleichstand der bessere Rang
    fun besterTreffer(schluessel: String, seiten: List<Seite>): Seite? {
        val z = zerlege(schluessel)
        return seiten.filter { it.vorhanden && !it.mehrdeutig }
            .mapNotNull { s -> bewerte(z, s.titel, s.auszug)?.let { s to it } }
            .sortedWith(compareByDescending<Pair<Seite, Int>> { it.second }.thenBy { it.first.rang })
            .firstOrNull()?.first
    }

    // [0.88] Zeile der deutschen Liste ohne deutschen Artikel: der englische Artikel ueber die Suche im englischen Wikipedia.
    // Name ohne Klammerzusatz und Bindestriche
    fun listenName(name: String): String =
        name.replace(Regex("""\s*\([^)]*\)"""), " ").replace('-', ' ').replace(Regex("""\s+"""), " ").trim()

    // Suchbegriff: nur die unterscheidenden Woerter der Zeile (Ort, Gruppe) mit "conflict"; deutsche Konfliktwoerter wie "Aufstand"
    // fuehren im englischen Wikipedia zu keinem Treffer
    fun listenSuchbegriff(name: String): String {
        val kern = kernListe(name)
        val teile = listenName(name).split(' ').filter { t -> KonfliktWiki.kernwoerter(t).any { it in kern } }
        return (teile + "conflict").joinToString(" ")
    }

    // Woerter der Zeile, die sie von anderen Konflikten unterscheiden (Ort, Gruppe): ohne allgemeine Konfliktwoerter in beiden Sprachen
    private val ALLGEMEIN_LISTE = setOf(
        "konflikt", "aufstand", "unruhen", "krise", "kampfe", "kaempfe", "rebellion", "revolte", "bewaffnete", "bewaffneter",
        "war", "wars", "conflict", "insurgency", "uprising", "crisis", "clashes", "civil", "armed", "unrest",
        // Stammformen, wie kernwoerter sie bildet (Endung s faellt weg)
        "crisi", "clashe", "insurgencie", "unruhe",
    )

    fun kernListe(name: String): Set<String> =
        KonfliktWiki.kernwoerter(listenName(name)).filter { it !in ALLGEMEIN_LISTE && !it.contains("krieg") }.toSet()

    // Bester englischer Treffer fuer eine Zeile: vorhandene Seite ohne Begriffsklaerung, Titel nennt einen Konflikt (kein Listen- oder
    // Einzelereignistitel), und jedes unterscheidende Wort der Zeile steht im Titel. Sonst null (dann die Suchseite).
    fun besterListenTreffer(name: String, seiten: List<Seite>): Seite? {
        val kern = kernListe(name)
        if (kern.isEmpty()) return null
        return seiten.filter { it.vorhanden && !it.mehrdeutig }.sortedBy { it.rang }.firstOrNull { s ->
            val t = s.titel.lowercase()
            if (TITEL_AUS.any { t.startsWith(it) } || JAHR_ANFANG.containsMatchIn(s.titel) || !hatKonfliktWort(s.titel)) return@firstOrNull false
            val titelWoerter = KonfliktWiki.kernwoerter(s.titel)
            kern.all { w -> titelWoerter.any { trifft(it, w) } }
        }
    }

    // Bester Eintrag der Wikipedia-Liste laufender Konflikte (ohne Netz): Titel des Eintrags gegen den Schluessel
    fun besterEintrag(schluessel: String, eintraege: List<KonfliktWiki.Eintrag>): KonfliktWiki.Eintrag? {
        val z = zerlege(schluessel)
        return eintraege.mapNotNull { e -> bewerte(z, e.name)?.let { e to it } }.maxByOrNull { it.second }?.first
    }

    // Titel eines Artikels aus seiner Adresse (.../wiki/Nvidia_Corporation -> "Nvidia Corporation"); null ohne Titel
    fun titelAusAdresse(url: String): String? {
        val roh = url.substringAfter("/wiki/", "").substringBefore('#').substringBefore('?')
        return runCatching { titelAusSlug(roh) }.getOrNull()?.takeIf { it.isNotBlank() && ':' !in it }
    }

    // ------------------------------------------------------------ Zwischenspeicher (Arbeitsspeicher, vom Lader auf dem Geraet gesichert)

    private val speicher = ConcurrentHashMap<String, Ergebnis>()

    private fun slot(schluessel: String, deutsch: Boolean) = (if (deutsch) "de|" else "en|") + schluessel

    fun gemerkt(schluessel: String, deutsch: Boolean, jetzt: Long = System.currentTimeMillis()): Ergebnis? =
        speicher[slot(schluessel, deutsch)]?.takeIf { jetzt >= it.z && jetzt - it.z < GUELTIG_MS }

    fun merken(schluessel: String, deutsch: Boolean, artikel: Artikel?, jetzt: Long = System.currentTimeMillis()) {
        speicher[slot(schluessel, deutsch)] = Ergebnis(jetzt, artikel)
        if (speicher.size > MAX_EINTRAEGE) {
            speicher.entries.sortedBy { it.value.z }.take(speicher.size - MAX_EINTRAEGE).forEach { speicher.remove(it.key) }
        }
    }

    fun momentaufnahme(jetzt: Long = System.currentTimeMillis()): Map<String, Ergebnis> =
        speicher.filterValues { jetzt >= it.z && jetzt - it.z < GUELTIG_MS }

    fun einlesen(daten: Map<String, Ergebnis>) { for ((k, v) in daten) speicher.putIfAbsent(k, v) }

    // Adresse fuer den Link: bestaetigter Artikel aus dem Zwischenspeicher, sonst null (dann gilt der feste Link)
    fun gemerkteAdresse(schluessel: String, deutsch: Boolean): String? = gemerkt(schluessel, deutsch)?.artikel?.url
}
