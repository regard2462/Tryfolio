package app.tryfolio.market

import app.tryfolio.engine.LaenderAdjektive
import app.tryfolio.engine.OrgGrafik.InfoArt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// [0.81] Wikipedia-Kurzfassung zu einem Kasten eines Organigramms (Tochterfirma, Person ohne Eintrag, Organ, Partei, Parlament,
// Gericht, Behoerde). Abruf erst beim Antippen. Zuordnung:
//  1. Mit Wikidata-Kennung (Tochterfirma aus GLEIF/Wikidata): Sitelink des Eintrags, die Kurzfassung muss denselben Eintrag nennen.
//  2. Sonst Volltextsuche der Wikipedia (REST search/page) ueber den Namen; bei Institutionen mit dem Land. Ein Treffer zaehlt nur,
//     wenn er eindeutig ist (Firma: gleicher Name ohne Rechtsform, Person: gleicher Name, Institution: Titel gleich Name plus Land
//     oder nur das Land als Zusatz, sonst gleicher Titel mit Landesbezug in der Kurzbeschreibung) und die Kurzfassung ein Artikel ist
//     (keine Begriffsklaerung). Personen und Institutionen mit Land muessen das Land in Beschreibung oder Anfang des Textes nennen.
//  Lieber "kein Artikel gefunden" mit Suchlink als ein falscher Artikel.
// Text unter CC BY-SA 4.0 (Autorenhinweis im Blatt), Bilder nur mit gepruefter freier Lizenz (NetzWiki.bildPruefen).
object OrgInfo {
    // landA2: ISO alpha-2 des Landes (Landesadjektive aus LaenderAdjektive); firma: Firma einer Person ohne Kennung (Konzern)
    class Anfrage(
        val name: String, val art: InfoArt, val landDe: String = "", val landEn: String = "", val qid: String = "",
        val landA2: String = "", val firma: String = "",
        // Halter aus SEC-Meldungen (Fonds, Verwalter, Tochter eines Konzerns): findet sich kein Artikel zum genauen Namen, zaehlt der
        // Artikel der Marke dahinter ("Vanguard Capital Management" gleich "The Vanguard Group")
        val halter: Boolean = false,
    ) {
        fun land(sprache: String): String = if (sprache == "de") landDe.ifBlank { landEn } else landEn.ifBlank { landDe }

        // Eintrag im Speicher des Geraets
        fun schluessel(sprache: String): String = listOf(sprache, art.name, name, landDe, qid, landA2, firma).joinToString("|") + (if (halter) "|halter3" else "")
    }

    class Treffer(val titel: String, val schluessel: String, val beschreibung: String)

    // Abruf misslungen (kein Netz, Wikipedia drosselt): wird nicht gespeichert
    class Fehlschlag : Exception("Wikipedia nicht erreichbar")

    private val json = Json { ignoreUnknownKeys = true }

    // ------------------------------------------------------------ Adressen

    fun suchAdresse(sprache: String, suche: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/w/rest.php/v1/search/page?q=${enc(suche)}&limit=5"

    // Suche in der Wikipedia fuer den Fall ohne eindeutigen Artikel
    fun suchLink(sprache: String, suche: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/w/index.php?search=${enc(suche)}"

    // [0.90] Parteinamen kommen mit Kuerzel in Klammern ("Christlich Demokratische Union (CDU)"): der Artikel traegt den Namen ohne Kuerzel
    internal fun ohneKuerzel(name: String): String {
        val k = name.replace(Regex("\\s*\\([^()]{1,12}\\)\\s*$"), "").trim()
        return if (k.length >= 4 && ' ' in k) k else name
    }

    // Suchtext fuer den Link: bei Institutionen mit Land
    fun suchtext(a: Anfrage, sprache: String): String {
        val land = a.land(sprache)
        return if (a.art == InfoArt.INSTITUTION && land.isNotBlank() && !enthaeltLand(a.name, land)) "${a.name} $land" else a.name
    }

    // Suchanfragen in der Reihenfolge des Versuchs: Institutionen zuerst mit Land ("Supreme Court Japan"), dann nur der Name
    fun suchbegriffe(a: Anfrage, sprache: String): List<String> {
        val land = a.land(sprache)
        // Person eines Konzerns ohne Kennung: zuerst Name und Firma, dann der Name
        if (a.art == InfoArt.PERSON && a.firma.isNotBlank()) return listOf(a.name, "${a.name} ${a.firma}").distinct()
        // Person: auch ohne einzelnen Buchstaben in der Mitte ("Donald J. Trump" gleich "Donald Trump")
        if (a.art == InfoArt.PERSON) return listOf(a.name, a.name.split(' ').filter { !(it.length <= 2 && it.endsWith('.')) }.joinToString(" ")).filter { it.isNotBlank() }.distinct()
        if (a.art == InfoArt.FIRMA && a.halter) return firmenVarianten(a.name)
        val kurz = if (a.art == InfoArt.INSTITUTION) ohneKuerzel(a.name) else a.name
        if (a.art != InfoArt.INSTITUTION || land.isBlank() || enthaeltLand(a.name, land)) return listOf(kurz, a.name).distinct()
        return listOf("$kurz $land", kurz, a.name).distinct()
    }

    // Zusaetze, die bei Fonds und Verwaltern nur die Gesellschaft innerhalb der Marke benennen ("Capital Management", "Fund Advisors", "Trust Co")
    private val BESCHREIBER = setOf(
        "capital", "management", "managers", "manager", "advisors", "advisers", "advisor", "adviser", "fund", "funds", "trust", "trustees", "global",
        "investors", "investor", "investment", "investments", "asset", "assets", "partners", "holdings", "holding", "group", "services",
        "financial", "securities", "associates", "institutional", "international", "company", "fiduciary", "wealth", "research", "counsel", "na",
    )

    // Suchbegriffe fuer einen Halter: der Name, dann schrittweise ohne Rechtsform und ohne diese Zusaetze am Ende (hoechstens vier).
    // Reine Zusaetze ("Global", "Capital") sind kein Begriff.
    internal fun firmenVarianten(name: String): List<String> {
        val voll = name.trim()
        val t = voll.split(Regex("\\s+")).filter { it.isNotBlank() }.toMutableList()
        val aus = linkedSetOf(voll)
        while (t.size > 1) {
            val k = woerter(t.last()).joinToString("")
            if (k.isNotEmpty() && k !in RECHTSFORM && k !in BESCHREIBER) break
            t.removeAt(t.size - 1)
            val v = t.joinToString(" ").trimEnd(',', ' ')
            if (v.isNotBlank() && !woerter(v).all { it in BESCHREIBER || it in RECHTSFORM }) aus += v
        }
        return aus.filter { it.isNotBlank() }.take(4)
    }

    // Beschreibt der Kurztext eines Treffers einen Vermoegensverwalter, eine Bank oder eine Finanzgesellschaft? (Wikipedia, Wikidata)
    internal fun finanzBeschreibung(beschreibung: String): Boolean {
        val t = woerter(beschreibung).joinToString(" ")
        return listOf(
            "invest", "asset", "fund", "financ", "bank", "manag", "hedge", "wealth", "pension", "insur", "broker", "vermogen", "anlage", "finanz",
            "kapital", "versicher", "holding", "trust",
        ).any { it in t }
    }

    // Marke hinter dem Namen: erster Treffer der Suche, dessen Titel mit demselben Wort beginnt und der eine Finanzgesellschaft ist
    // (Begriffsklaerungen und Klammertitel nie). So gilt der Artikel zu "BlackRock" fuer "BlackRock Fund Advisors", aber nie "Geode" (Mineral).
    fun markenTreffer(treffer: List<Treffer>, a: Anfrage): Treffer? {
        val erst = woerter(a.name).firstOrNull { it != "the" } ?: return null
        return treffer.firstOrNull { x -> '(' !in x.titel && woerter(x.titel).firstOrNull { it != "the" } == erst && finanzBeschreibung(x.beschreibung) }
    }

    // Beschreibt der Artikel eine andere Gesellschaft als der Name (die Marke oder der Konzern dahinter)? Dann steht ein Hinweis im Blatt.
    fun andererName(name: String, titel: String): Boolean = titel.isNotBlank() && firmenKern(name) != firmenKern(titel)

    private fun enthaeltLand(name: String, land: String): Boolean {
        val lw = woerter(land).filter { it !in STOPP }
        val nw = woerter(name)
        return lw.isNotEmpty() && lw.all { it in nw }
    }

    // ------------------------------------------------------------ Woerter

    private val STOPP = setOf("of", "the", "de", "der", "die", "das", "des", "du", "la", "le", "les", "el", "von", "van", "y", "and", "und", "for", "fur", "a", "an", "in", "im")

    // Bestandteile von Laendernamen, die allein nichts belegen
    private val GENERISCH = setOf(
        "republic", "republik", "federal", "bundes", "kingdom", "konigreich", "konigreichs", "united", "states", "state", "staaten", "vereinigte",
        "vereinigten", "vereinigtes", "islands", "island", "inseln", "democratic", "demokratische", "people", "peoples", "volks", "north", "south",
        "nord", "sud", "new", "neu", "great", "grosse", "arab", "emirates", "federation", "foderation",
    )

    // Kurzformen, wenn der Name nur aus allgemeinen Teilen besteht
    private val ALIAS = mapOf(
        "united states" to listOf("us", "u s", "usa", "american", "america"),
        "vereinigte staaten" to listOf("us", "u s", "usa", "american", "america", "amerikanisch", "amerikanische"),
        "united kingdom" to listOf("uk", "u k", "british", "britain", "english", "scottish", "welsh"),
        "vereinigtes konigreich" to listOf("uk", "u k", "british", "britain", "britisch", "britische", "englisch", "englische"),
    )

    private val NICHT_WORT = Regex("[^\\p{L}\\p{N}]+")
    private val MARKEN = Regex("\\p{M}+")

    // Kleinbuchstaben ohne Akzente, nur Buchstaben und Ziffern
    internal fun woerter(s: String): List<String> =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(MARKEN, "").lowercase().replace("&", " and ")
            .split(NICHT_WORT).filter { it.isNotEmpty() }

    private val RECHTSFORM = setOf(
        "inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "nv", "se", "ag", "sa", "llc", "lp", "gmbh", "kg", "kgaa",
        "ab", "as", "a", "s", "p", "oyj", "oy", "asa", "spa", "srl", "bv", "pty", "ltda", "sas", "sarl", "aps", "and",
    )

    // Name der Firma ohne Rechtsform am Ende und ohne "The" davor ("Novo Nordisk A/S" gleich "Novo Nordisk"); mindestens ein Wort bleibt
    internal fun firmenKern(name: String): String {
        val w = woerter(name).toMutableList()
        while (w.size > 1 && w.last() in RECHTSFORM) w.removeAt(w.size - 1)
        if (w.size > 1 && w.first() == "the") w.removeAt(0)
        return w.joinToString(" ")
    }

    // Nennt der Text das Land? Name in einer der beiden Sprachen, Landesadjektive und Bewohnernamen (LaenderAdjektive, "French",
    // "deutsch", "Dutch") und die Kurzform "US"/"UK".
    internal fun erwaehnt(text: String, land: String, a2: String = "", landAnders: String = ""): Boolean {
        if (a2.isNotBlank()) {
            val tw = woerter(text)
            if (tw.any { LaenderAdjektive.passt(it, a2) }) return true
        }
        return listOf(land, landAnders).filter { it.isNotBlank() }.any { erwaehntName(text, it) }
    }

    // Name des Firma im Text (Kern ohne Rechtsform als zusammenhaengende Wortfolge)
    internal fun firmaErwaehnt(text: String, firma: String): Boolean {
        val kern = firmenKern(firma)
        if (kern.isBlank()) return false
        return " $kern " in " " + woerter(text).joinToString(" ") + " "
    }

    // Name des Landes im Text (auch als Wortanfang mit den ersten vier Buchstaben, kurze Namen ganz)
    private fun erwaehntName(text: String, land: String): Boolean {
        val lw = woerter(land).filter { it !in STOPP }
        if (lw.isEmpty()) return false
        val tw = woerter(text)
        val kern = lw.filter { it !in GENERISCH && it.length >= 3 }
        if (kern.isNotEmpty()) return kern.any { k -> val st = if (k.length >= 5) k.take(4) else k; tw.any { it.startsWith(st) } }
        val flach = " " + tw.joinToString(" ") + " "
        val phrase = lw.joinToString(" ")
        return " $phrase " in flach || ALIAS[phrase]?.any { " $it " in flach } == true
    }

    // ------------------------------------------------------------ Lesen und Auswahl

    // Treffer der Suche; null bei unlesbarer Antwort
    fun treffer(antwort: String): List<Treffer>? = runCatching {
        json.parseToJsonElement(antwort).jsonObject["pages"]!!.jsonArray.mapNotNull { p ->
            val o = p as? JsonObject ?: return@mapNotNull null
            val titel = o["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Treffer(titel, o["key"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: titel.replace(' ', '_'), o["description"]?.jsonPrimitive?.contentOrNull.orEmpty())
        }
    }.getOrNull()

    // Eindeutiger Treffer oder null
    fun waehle(treffer: List<Treffer>, a: Anfrage, sprache: String): Treffer? {
        val name = if (a.art == InfoArt.INSTITUTION) ohneKuerzel(a.name) else a.name
        val art = a.art
        val land = a.land(sprache)
        val n = woerter(name)
        if (n.isEmpty()) return null
        return when (art) {
            InfoArt.FIRMA -> {
                val v = firmenKern(name)
                if (v.isEmpty()) return null
                val gleich = treffer.filter { firmenKern(it.titel) == v }
                // Mehrere Titel mit gleichem Kern ("Apple", "Apple Inc."): nur wenn der Name selbst die Rechtsform nennt, zaehlt der genaue Titel
                gleich.singleOrNull() ?: if (n.size > v.split(' ').size) gleich.firstOrNull { woerter(it.titel) == n } else null
            }
            InfoArt.PERSON -> treffer.filter { '(' !in it.titel && NetzWiki.personPasst(name, it.titel) }.singleOrNull()
            InfoArt.INSTITUTION -> {
                val lw = woerter(land).filter { it !in STOPP }
                // Landeswort: Name des Landes oder sein Adjektiv ("Deutscher Bundestag", "French Senate")
                // Zweiter Fall: "Deutschlands" zum Land "Deutschland"
                fun istLand(w: String) = w in lw || (w.endsWith("s") && w.dropLast(1) in lw) || LaenderAdjektive.passt(w, a.landA2)
                val kern = n.filter { it !in STOPP && !istLand(it) }
                // Titel = Name mit dem Land als Zusatz ("Supreme Court of Japan")
                if (lw.isNotEmpty() || a.landA2.isNotBlank()) {
                    val gleich = treffer.filter { x ->
                        val w = woerter(x.titel)
                        w.any { istLand(it) } && w.filter { it !in STOPP && !istLand(it) } == kern
                    }
                    gleich.singleOrNull()?.let { return it }
                }
                treffer.filter { woerter(it.titel) == n }.singleOrNull()?.let { return it }
                if (lw.isEmpty() && a.landA2.isBlank()) return null
                // Titel enthaelt alle Woerter des Namens (anderer Zusatz), die Kurzbeschreibung nennt das Land
                val rest = n.filter { it !in STOPP }
                treffer.filter { x -> val w = woerter(x.titel); rest.all { it in w } && erwaehnt(x.beschreibung, land, a.landA2, a.landDe.ifBlank { a.landEn }) }.singleOrNull()
            }
        }
    }

    // Kurzfassung eines Artikels; null bei Begriffsklaerung, zu kurzem Text oder unlesbarer Antwort
    class Lesung(val qid: String, val beschreibung: String, val z: NetzWiki.Zusammenfassung)

    fun lesen(antwort: String, sprache: String): Lesung? = runCatching {
        val o = json.parseToJsonElement(antwort).jsonObject
        val q = o["wikibase_item"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val z = NetzWiki.zusammenfassung(antwort, sprache, q) ?: return null
        Lesung(q, o["description"]?.jsonPrimitive?.contentOrNull.orEmpty(), z)
    }.getOrNull()

    // Passt der Artikel zum Kasten? Firmen und Kasten ohne Land: ja. Sonst nennt der Titel das Land, oder Beschreibung oder Anfang
    // des Textes tun es.
    fun bestaetigt(a: Anfrage, sprache: String, titel: String, beschreibung: String, auszug: String): Boolean {
        val text = beschreibung + " " + auszug.take(1000)
        // Person eines Konzerns ohne Kennung: die Kurzfassung muss die Firma nennen
        if (a.art == InfoArt.PERSON && a.firma.isNotBlank()) return firmaErwaehnt(text, a.firma)
        val land = a.land(sprache)
        if (a.art == InfoArt.FIRMA || (land.isBlank() && a.landA2.isBlank())) return true
        val lw = woerter(land).filter { it !in STOPP }
        if (woerter(titel).any { it in lw || LaenderAdjektive.passt(it, a.landA2) }) return true
        return erwaehnt(text.take(700), land, a.landA2, if (sprache == "de") a.landEn else a.landDe)
    }

    // ------------------------------------------------------------ Profil

    fun profil(l: Lesung, bild: NetzWiki.BildErgebnis): NetzWiki.Profil = NetzWiki.Profil(
        qid = l.qid, label = l.z.titel, beschreibung = l.beschreibung, sprache = l.z.sprache, titel = l.z.titel, artikel = l.z.seite,
        auszug = l.z.auszug, bild = bild.bild, bildSeite = bild.bildSeite, bildUrheber = bild.lizenz?.urheber.orEmpty(),
        bildLizenz = bild.lizenz?.lizenz.orEmpty(), bildLizenzUrl = bild.lizenz?.lizenzUrl.orEmpty(),
    )

    // Ganzer Weg. null: kein eindeutiger Artikel. Ein Fehlschlag (kein Netz, Wikipedia gesperrt) wirft Fehlschlag.
    // sperre: Wikipedia drosselt (kein weiterer Abruf).
    suspend fun laden(
        a: Anfrage, sprache: String, enc: (String) -> String, sperre: () -> Boolean, holen: suspend (String) -> String?,
    ): NetzWiki.Profil? {
        val reihe = WikiRueckfall.reihe(sprache == "de", gegenrichtung = true)
        suspend fun hole(url: String): String? {
            if (sperre()) throw Fehlschlag()
            val t = holen(url)
            if (t == null && sperre()) throw Fehlschlag()
            return t
        }
        suspend fun fertig(l: Lesung): NetzWiki.Profil =
            profil(l, NetzWiki.bildPruefen(l.z.bild, l.z.bildSeite, sperre, holen))

        // [0.84] Treffer nur in der zweiten Sprache (die deutsche Suche nach "Vanguard" findet "The Vanguard Group" nicht): ueber die
        // Wikidata-Kennung des Treffers der Artikel in der Sprache der App, wenn es ihn gibt
        suspend fun inAppSprache(l: Lesung, gefunden: String): Lesung {
            if (gefunden == reihe.first() || l.qid.isBlank()) return l
            val text = runCatching { hole(NetzWiki.eintragAdresse(listOf(l.qid), "sitelinks")) }.getOrNull() ?: return l
            val titel = NetzWiki.eintrag(text, l.qid)?.seiten?.get(reihe.first() + "wiki") ?: return l
            val erst = runCatching { hole(NetzWiki.zusammenfassungAdresse(reihe.first(), titel, enc))?.let { lesen(it, reihe.first()) } }.getOrNull()
            return erst?.takeIf { it.qid == l.qid } ?: l
        }

        // 1. Wikidata-Kennung bekannt: Sitelinks des Eintrags
        if (a.qid.isNotBlank()) {
            val text = hole(NetzWiki.eintragAdresse(listOf(a.qid), "sitelinks")) ?: throw Fehlschlag()
            val seiten = NetzWiki.eintrag(text, a.qid)?.seiten.orEmpty()
            for (l in reihe) {
                val titel = seiten[l + "wiki"] ?: continue
                val lesung = hole(NetzWiki.zusammenfassungAdresse(l, titel, enc))?.let { lesen(it, l) } ?: continue
                if (lesung.qid == a.qid) return fertig(lesung)
            }
            return null
        }

        // 2. Suche ueber den Namen
        for (l in reihe) {
            val gesehen = LinkedHashMap<String, List<Treffer>>()
            // Keine Antwort ist ein Fehlschlag (wird nicht gespeichert), kein "kein eindeutiger Artikel" fuer sieben Tage
            suspend fun lies(t: Treffer): Lesung? {
                val lesung = lesen(hole(NetzWiki.zusammenfassungAdresse(l, t.schluessel, enc)) ?: throw Fehlschlag(), l) ?: return null
                return lesung.takeIf { bestaetigt(a, l, it.z.titel, it.beschreibung, it.z.auszug) }
            }
            for (begriff in suchbegriffe(a, l)) {
                val antwort = hole(suchAdresse(l, begriff, enc)) ?: throw Fehlschlag()
                val liste = treffer(antwort) ?: throw Fehlschlag()
                gesehen[begriff] = liste
                val t = waehle(liste, a, l) ?: continue
                lies(t)?.let { return fertig(inAppSprache(it, l)) }
            }
            // Halter ohne eigenen Artikel (Fonds, Verwalter): der Artikel der Marke, wenn es eine Finanzgesellschaft ist
            if (a.art == InfoArt.FIRMA && a.halter) {
                for (liste in gesehen.values) {
                    val t = markenTreffer(liste, a) ?: continue
                    lies(t)?.let { return fertig(inAppSprache(it, l)) }
                }
            }
        }
        return null
    }
}
