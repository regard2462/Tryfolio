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

// [0.85] Wikipedia article on a conflict of the situation: article only with confirmation by the MediaWiki API (action=query), language
// German first, English only without a German article, plus the article's introduction (CC BY-SA 4.0, only shortened).
// Pure logic without network: URLs, evaluating the responses, language choice, assigning new conflicts to hits, cache.
object KonfliktArtikel {
    const val GUELTIG_MS = KonfliktWiki.GUELTIG_MS
    // Searches for articles of new conflicts per session (at most two fetches per search, 2 s apart)
    const val MAX_SUCHEN = 8
    const val MAX_ZEICHEN = 900
    const val MAX_EINTRAEGE = 300

    @Serializable
    data class Artikel(val sprache: String, val titel: String, val url: String, val auszug: String = "")

    // artikel null: confirmed that there is no article (this too is valid for 24 hours)
    @Serializable
    data class Ergebnis(val z: Long = 0L, val artikel: Artikel? = null)

    // API response for one language: DA (article exists), FEHLT (API reports missing), UNBEKANNT (no usable response)
    enum class Stand { DA, FEHLT, UNBEKANNT }

    class Pruefung(val stand: Stand, val artikel: Artikel? = null)

    // endgueltig: may be stored (all necessary responses were available)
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

    // ------------------------------------------------------------ Addresses

    private const val ABFRAGE = "/w/api.php?action=query&format=json&formatversion=2"
    private const val FELDER = "&prop=extracts|info|pageprops|langlinks&exintro=1&explaintext=1&exlimit=max&inprop=url" +
        "&ppprop=disambiguation&lllang=de&lllimit=max"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // Title from an address suffix of the curated table ("B%C3%BCrgerkrieg_in_Myanmar" -> "Bürgerkrieg in Myanmar")
    internal fun titleFromSlug(slug: String): String =
        URLDecoder.decode(slug.replace("+", "%2B"), "UTF-8").replace('_', ' ').trim()

    // An article with redirects: confirms existence (missing), delivers introduction, address and the German title
    fun articleTitleUrl(sprache: String, titel: String): String =
        "https://$sprache.wikipedia.org$ABFRAGE&redirects=1$FELDER&titles=" + enc(titel)

    // Search in the English Wikipedia, five hits with introduction and German language link in one response
    fun urlForSearch(begriff: String): String =
        "https://en.wikipedia.org$ABFRAGE$FELDER&generator=search&gsrsearch=" + enc(begriff) + "&gsrnamespace=0&gsrlimit=5"

    fun addressFrom(sprache: String, titel: String): String =
        "https://$sprache.wikipedia.org/wiki/" + enc(titel.replace(' ', '_'))

    // ------------------------------------------------------------ Evaluating responses

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    // Pages of the response, sorted by search rank; null without a usable response (no JSON, error object)
    fun parsePages(antwort: String): List<Seite>? {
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

    // Introduction up to at most MAX_ZEICHEN: whole paragraphs, a too long first paragraph ends at the last sentence end before that.
    // Otherwise the text stays as Wikipedia delivers it.
    fun shortenIntro(text: String): String {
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

    fun articleFrom(sprache: String, s: Seite): Artikel = Artikel(
        sprache, s.titel,
        s.url.takeIf { it.startsWith("https://$sprache.wikipedia.org/wiki/") } ?: addressFrom(sprache, s.titel),
        if (s.mehrdeutig) "" else shortenIntro(s.auszug),
    )

    // Response for a single title: no page or no response means UNBEKANNT, never FEHLT
    fun qualityCheck(sprache: String, seiten: List<Seite>?): Pruefung {
        val s = seiten?.firstOrNull() ?: return Pruefung(Stand.UNBEKANNT)
        // Disambiguation pages count like a missing article, then the other language or the search takes over
        return if (s.vorhanden && !s.mehrdeutig) Pruefung(Stand.DA, articleFrom(sprache, s)) else Pruefung(Stand.FEHLT)
    }

    // ------------------------------------------------------------ Language choice

    // German first, English only if the German article is missing (the API reports missing); system language English: English.
    // Without a response for the preferred language there is no fallback to the other and nothing is stored.
    fun chooseValue(deutsch: Boolean, de: Pruefung?, en: Pruefung?): Wahl {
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

    // ------------------------------------------------------------ Assigning new conflicts

    private val REGIERUNG = Regex("""Government of ([^,(|]+)""")
    private val ALIAS = mapOf("is" to "Islamic State")
    // General words in group names that prove nothing on their own
    private val ALLGEMEIN = setOf(
        "movement", "front", "forces", "force", "army", "liberation", "party", "national", "people", "armed", "group",
        "militia", "council", "union", "alliance", "revolutionary", "democratic", "united", "popular", "organization",
    )
    // Lists, timelines and single events (battle, attack, offensive of a year) are not the article on the conflict
    private val TITEL_AUS = listOf("list of", "timeline", "liste ", "chronik", "category", "kategorie", "outline of", "battle of", "siege of", "attack", "massacre", "schlacht")
    private val JAHR_ANFANG = Regex("""^\d{4}""")
    private val KONFLIKT_GENAU = setOf("war", "wars", "crisis", "clashes", "skirmishes", "uprising", "dispute", "intifada")
    private val KONFLIKT_ANFANG = listOf(
        "conflict", "insurg", "rebel", "campaign", "interven", "invasion", "krieg", "konflikt", "aufstand", "krise", "kaempf", "unruhen",
    )

    // Sides of a key "SideA|SideB": countries per side with government, all other names as groups
    class Zerlegt(val laender: List<List<String>>, val gruppen: List<String>) {
        val laenderTokens: List<Set<String>> = laender.map { l -> l.flatMap { KonfliktWiki.coreKeywords(it) }.toSet() }
        val gruppenTokens: List<Set<String>> = gruppen.map { g -> KonfliktWiki.coreKeywords(g).filter { it !in ALLGEMEIN }.toSet() }
    }

    fun decomposeKey(schluessel: String): Zerlegt {
        val laender = ArrayList<List<String>>()
        val gruppen = ArrayList<String>()
        for (seite in schluessel.split("|").take(2)) {
            val regierungen = REGIERUNG.findAllSparingly(seite).map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.toList()
            if (regierungen.isNotEmpty()) laender += regierungen
            else seite.split(',').map { it.trim() }.filter { it.isNotBlank() }.forEach { gruppen += ALIAS[it.lowercase()] ?: it }
        }
        return Zerlegt(laender, gruppen)
    }

    // Search terms for a new conflict, at most two: countries and first groups, then only the countries
    fun searchTerms(schluessel: String): List<String> {
        val z = decomposeKey(schluessel)
        val laender = z.laender.map { it.first() }
        val voll = (laender + z.gruppen.take(2)).joinToString(" ") + " conflict"
        val nurLaender = laender.joinToString(" ") + " conflict"
        return if (z.gruppen.isEmpty() || laender.isEmpty()) listOf(voll.trim()) else listOf(voll, nurLaender)
    }

    private fun isWordMatch(a: String, b: String): Boolean =
        a == b || (a.length >= 4 && b.length >= 4 && (a.startsWith(b) || b.startsWith(a)))

    private fun hasConflictWord(titel: String): Boolean =
        KonfliktWiki.norm(titel).split(' ').any { w ->
            w in KONFLIKT_GENAU || KONFLIKT_ANFANG.any { w.startsWith(it) } || (w.length > 6 && w.contains("krieg"))
        }

    // Score with which a title (and the introduction) matches the conflict; null: not matching. Rules: the title names a
    // conflict (war, conflict, uprising ...); every country with a government occurs (two states: in the title; state against group:
    // in the title or the introduction); every group is named in title or introduction. Lists and timelines do not count.
    fun scoreArticleMatch(z: Zerlegt, titel: String, auszug: String = ""): Int? {
        val t = titel.lowercase()
        if (TITEL_AUS.any { t.startsWith(it) } || JAHR_ANFANG.containsMatchIn(titel)) return null
        if (!hasConflictWord(titel)) return null
        if (z.laender.isEmpty() && z.gruppen.isEmpty()) return null
        val titelWoerter = KonfliktWiki.coreKeywords(titel)
        val textWoerter = KonfliktWiki.coreKeywords(titel + " " + auszug.take(400))
        val mitGruppen = z.gruppen.isNotEmpty()
        val imTitel = z.laenderTokens.count { seite -> seite.any { w -> titelWoerter.any { isWordMatch(it, w) } } }
        val imText = if (mitGruppen) z.laenderTokens.count { seite -> seite.any { w -> textWoerter.any { isWordMatch(it, w) } } } else imTitel
        if (imText < z.laenderTokens.size) return null
        var gruppenTreffer = 0
        if (mitGruppen) {
            gruppenTreffer = z.gruppenTokens.count { g ->
                g.isNotEmpty() && g.count { w -> textWoerter.any { isWordMatch(it, w) } } >= minOf(g.size, 2)
            }
            if (gruppenTreffer == 0) return null
        }
        return imTitel * 2 + (imText - imTitel) + gruppenTreffer * 3 + 1
    }

    // Best hit of a search: only existing pages without disambiguation, highest score, on a tie the better rank
    fun bestPageMatch(schluessel: String, seiten: List<Seite>): Seite? {
        val z = decomposeKey(schluessel)
        return seiten.filter { it.vorhanden && !it.mehrdeutig }
            .mapNotNull { s -> scoreArticleMatch(z, s.titel, s.auszug)?.let { s to it } }
            .sortedWith(compareByDescending<Pair<Seite, Int>> { it.second }.thenBy { it.first.rang })
            .firstOrNull()?.first
    }

    // [0.88] Row of the German list without a German article: the English article via the search in the English Wikipedia.
    // Name without parenthetical addition and hyphens
    fun bondListName(name: String): String =
        name.replace(Regex("""\s*\([^)]*\)"""), " ").replace('-', ' ').replace(Regex("""\s+"""), " ").trim()

    // Search term: only the distinguishing words of the row (place, group) with "conflict"; German conflict words like "Aufstand"
    // lead to no hit in the English Wikipedia
    fun listSearchTerm(name: String): String {
        val kern = coreListWords(name)
        val teile = bondListName(name).split(' ').filter { t -> KonfliktWiki.coreKeywords(t).any { it in kern } }
        return (teile + "conflict").joinToString(" ")
    }

    // Words of the row that distinguish it from other conflicts (place, group): without general conflict words in both languages
    private val ALLGEMEIN_LISTE = setOf(
        "konflikt", "aufstand", "unruhen", "krise", "kampfe", "kaempfe", "rebellion", "revolte", "bewaffnete", "bewaffneter",
        "war", "wars", "conflict", "insurgency", "uprising", "crisis", "clashes", "civil", "armed", "unrest",
        // Stem forms as kernwoerter builds them (ending s is dropped)
        "crisi", "clashe", "insurgencie", "unruhe",
    )

    fun coreListWords(name: String): Set<String> =
        KonfliktWiki.coreKeywords(bondListName(name)).filter { it !in ALLGEMEIN_LISTE && !it.contains("krieg") }.toSet()

    // Best English hit for a row: existing page without disambiguation, title names a conflict (not a list or
    // single-event title), and every distinguishing word of the row is in the title. Otherwise null (then the search page).
    fun bestListMatch(name: String, seiten: List<Seite>): Seite? {
        val kern = coreListWords(name)
        if (kern.isEmpty()) return null
        return seiten.filter { it.vorhanden && !it.mehrdeutig }.sortedBy { it.rang }.firstOrNull { s ->
            val t = s.titel.lowercase()
            if (TITEL_AUS.any { t.startsWith(it) } || JAHR_ANFANG.containsMatchIn(s.titel) || !hasConflictWord(s.titel)) return@firstOrNull false
            val titelWoerter = KonfliktWiki.coreKeywords(s.titel)
            kern.all { w -> titelWoerter.any { isWordMatch(it, w) } }
        }
    }

    // Best entry of the Wikipedia list of ongoing conflicts (without network): title of the entry against the key
    fun bestConflictEntry(schluessel: String, eintraege: List<KonfliktWiki.Eintrag>): KonfliktWiki.Eintrag? {
        val z = decomposeKey(schluessel)
        return eintraege.mapNotNull { e -> scoreArticleMatch(z, e.name)?.let { e to it } }.maxByOrNull { it.second }?.first
    }

    // Title of an article from its address (.../wiki/Nvidia_Corporation -> "Nvidia Corporation"); null without a title
    fun titleFromUrl(url: String): String? {
        val roh = url.substringAfter("/wiki/", "").substringBefore('#').substringBefore('?')
        return runCatching { titleFromSlug(roh) }.getOrNull()?.takeIf { it.isNotBlank() && ':' !in it }
    }

    // ------------------------------------------------------------ Cache (memory, persisted on the device by the loader)

    private val speicher = ConcurrentHashMap<String, Ergebnis>()

    private fun cacheSlot(schluessel: String, deutsch: Boolean) = (if (deutsch) "de|" else "en|") + schluessel

    fun remembered(schluessel: String, deutsch: Boolean, jetzt: Long = System.currentTimeMillis()): Ergebnis? =
        speicher[cacheSlot(schluessel, deutsch)]?.takeIf { jetzt >= it.z && jetzt - it.z < GUELTIG_MS }

    fun rememberIt(schluessel: String, deutsch: Boolean, artikel: Artikel?, jetzt: Long = System.currentTimeMillis()) {
        speicher[cacheSlot(schluessel, deutsch)] = Ergebnis(jetzt, artikel)
        if (speicher.size > MAX_EINTRAEGE) {
            speicher.entries.sortedBy { it.value.z }.take(speicher.size - MAX_EINTRAEGE).forEach { speicher.remove(it.key) }
        }
    }

    fun cacheSnapshot(jetzt: Long = System.currentTimeMillis()): Map<String, Ergebnis> =
        speicher.filterValues { jetzt >= it.z && jetzt - it.z < GUELTIG_MS }

    fun readIn(daten: Map<String, Ergebnis>) { for ((k, v) in daten) speicher.putIfAbsent(k, v) }

    // Address for the link: confirmed article from the cache, else null (then the fixed link applies)
    fun cachedArticleUrl(schluessel: String, deutsch: Boolean): String? = remembered(schluessel, deutsch)?.artikel?.url
}
