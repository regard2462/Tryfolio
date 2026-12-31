package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Art
import app.tryfolio.engine.Einflussverzeichnis.Groesse
import app.tryfolio.engine.Einflussverzeichnis.Kante
import app.tryfolio.engine.Einflussverzeichnis.Typ
import app.tryfolio.engine.Einflussverzeichnis.Ziel
import app.tryfolio.engine.Einflussverzeichnis.ZielArt
import app.tryfolio.i18n.Politik0912Texte
import app.tryfolio.market.TruthNews

// [0.88, No. 18] Politics as an influencing factor in the effect network: tariffs and market-related posts of the President (Truth Social, archive)
// become two factors with links to countries, industries and single securities. Nothing is curated or guessed: whatever a
// post names (country, company, industry by keyword) is linked and the evidence names date and first sentence of the post. Companies
// are also hit by tariffs and posts according to their revenue in the named countries (UmsatzLaender0912), not only by their domicile.
// The factors expire 30 days after the last matching post. There is no direction (richtung 0: only affected).
// Pure calculation on days since 1970 without network.
object PolitikWirkung0912 {

    const val ZOLL = "politik:zoelle"
    const val TRUMP = "politik:trump"

    // Posts older than this many days do not count (the archive only delivers the newest anyway)
    const val TAGE = 60L

    // The factor applies this many days beyond the last matching post
    const val GUELTIG = 30L

    // Smallest revenue share in the named countries from which a company is hit
    const val MIN_UMSATZ = 0.05

    class Post(val tag: Long, val text: String, val link: String)

    class Eingabe(
        val posts: List<Post>,
        val heute: Long,
        // Country name (lowercase, German and English) to alpha-2
        val laenderNamen: Map<String, String>,
        // Display name of a country: alpha-2, German
        val landName: (String, Boolean) -> String,
        // Company name (like TruthNews.firmen) or ticker (uppercase) to the symbols in the holdings
        val firmen: Map<String, List<String>>,
        // Symbol in the holdings to (year of the report, revenue shares per country)
        val umsatz: Map<String, Pair<Int, Map<String, Double>>>,
        // Date of a day (days since 1970) in the language
        val datum: (Long, Boolean) -> String,
        val firmenListe: List<String> = emptyList(),
    )

    class Ergebnis(val groessen: List<Groesse>, val kanten: List<Kante>) {
        val leer: Boolean get() = groessen.isEmpty()
    }

    private val ZOLL_RX = Regex("(?i)\\btariffs?\\b|\\bduties\\b|\\bimport (tax|taxes)\\b")

    // Countries that are never read from a name: ambiguous in English (state, first name, food) or the President's country
    private val KEIN_LAND = setOf("georgia", "jordan", "chad", "turkey", "niger", "guinea", "island", "us", "usa", "u.s.", "u.s.a.", "united states", "united states of america")

    // Keywords of a post for industries (keys as in the catalog); like PotusReaktion.REGELN only an assignment by wording
    private val BRANCHEN: List<Pair<Regex, List<String>>> = listOf(
        Regex("(?i)\\b(steel|alumin(i)?um|metals?|copper)\\b") to listOf("ROHSTOFFE", "BERGBAU"),
        Regex("(?i)\\b(cars?|autos?|automakers?|vehicles?|trucks?)\\b") to listOf("FAHRZEUGE"),
        Regex("(?i)\\b(chips?|semiconductors?)\\b") to listOf("HALBLEITER"),
        Regex("(?i)\\b(pharma\\w*|drug prices?|medicines?|prescription)\\b") to listOf("PHARMA"),
        Regex("(?i)\\b(oil|natural gas|gasoline|lng|energy)\\b") to listOf("OEL_GAS"),
        Regex("(?i)\\b(lumber|timber|furniture|cabinets?)\\b") to listOf("FORST"),
        Regex("(?i)\\b(textiles?|clothing|apparel|shoes|footwear)\\b") to listOf("TEXTIL"),
        Regex("(?i)\\b(farmers?|agricultur\\w*|soybeans?|beef|corn|wheat)\\b") to listOf("NAHRUNG"),
        Regex("(?i)\\b(aircraft|aviation|airlines?|boeing)\\b") to listOf("LUFTFAHRT"),
    )

    fun isTariffText(text: String) = ZOLL_RX.containsMatchIn(text)

    // Countries the text names (alpha-2). EU and European Union name all member states.
    fun countriesIn(text: String, namen: Map<String, String>, regex: Regex = countryRegex(namen)): Set<String> {
        val aus = LinkedHashSet<String>()
        regex.findAll(text).forEach { m -> namen[m.value.lowercase()]?.let { aus += it } }
        if (Regex("\\bEuropean Union\\b|\\bthe EU\\b|\\bEU\\b").containsMatchIn(text)) aus += Einflussverzeichnis.EU
        aus -= "US"
        return aus
    }

    fun countryRegex(namen: Map<String, String>): Regex {
        val n = namen.keys.filter { it.length >= 4 && it !in KEIN_LAND }.sortedByDescending { it.length }
        if (n.isEmpty()) return Regex("(?!)")
        return Regex("(?i)(?<![\\p{L}])(" + n.joinToString("|") { Regex.escape(it) } + ")(?![\\p{L}])")
    }

    fun sectorsIn(text: String): List<String> = BRANCHEN.filter { it.first.containsMatchIn(text) }.flatMap { it.second }.distinct()

    // Construction of the two factors from the posts
    fun buildIndex(e: Eingabe): Ergebnis {
        val frisch = e.posts.filter { e.heute - it.tag <= TAGE && it.text.isNotBlank() }.sortedByDescending { it.tag }
        val zoll = frisch.filter { isTariffText(it.text) }
        val zollTage = zoll.map { it.link }.toSet()
        val trump = frisch.filter { it.link !in zollTage && TruthNews.topicsOf(it.text, e.firmenListe).isNotEmpty() }
        val gruppen = listOf(
            Triple(ZOLL, zoll, "zoll"),
            Triple(TRUMP, trump, "trump"),
        ).filter { it.second.isNotEmpty() }
        val groessen = ArrayList<Groesse>()
        val kanten = ArrayList<Kante>()
        val regex = countryRegex(e.laenderNamen)
        for ((id, posts, schluessel) in gruppen) {
            val letzter = posts.maxOf { it.tag }
            val ablauf = letzter + GUELTIG
            if (ablauf < e.heute) continue
            groessen += Groesse(
                id, Typ.PROGRAMM, Politik0912Texte.text(true, "$schluessel.name"), Politik0912Texte.text(false, "$schluessel.name"),
                Politik0912Texte.text(true, "$schluessel.kette"), Politik0912Texte.text(false, "$schluessel.kette"), letzter, ablauf,
            )
            // Per country, industry and company the newest post that names it
            val land = LinkedHashMap<String, Post>()
            val branche = LinkedHashMap<String, Post>()
            val firma = LinkedHashMap<String, Post>()
            for (p in posts) {
                countriesIn(p.text, e.laenderNamen, regex).forEach { land.putIfAbsent(it, p) }
                sectorsIn(p.text).forEach { branche.putIfAbsent(it, p) }
                TruthNews.topicsOf(p.text, e.firmenListe).filter { it.startsWith("firma:") }.map { it.removePrefix("firma:") }.forEach { firma.putIfAbsent(it, p) }
            }
            // Company: date and first sentence of the post. Country and industry: only the date, the post mentions them only in passing.
            fun evidenceOf(p: Post, deutsch: Boolean, firma: Boolean) =
                if (firma) Politik0912Texte.text(deutsch, "beleg.post", e.datum(p.tag, deutsch), TruthNews.deriveHeadline(p.text))
                else Politik0912Texte.text(deutsch, "beleg.branche", e.datum(p.tag, deutsch))
            fun edgeOf(ziel: Ziel, p: Post, firma: Boolean = false) = Kante(id, ziel, Art.ABGELEITET, 0, evidenceOf(p, true, firma), p.tag, ablauf, belegEn = evidenceOf(p, false, firma))
            land.forEach { (a2, p) -> kanten += edgeOf(Ziel(ZielArt.LAND, a2), p) }
            branche.forEach { (b, p) -> kanten += edgeOf(Ziel(ZielArt.BRANCHE, b), p) }
            val genannt = HashSet<String>()
            firma.forEach { (name, p) ->
                e.firmen[name].orEmpty().forEach { s -> if (genannt.add(s.uppercase())) kanten += edgeOf(Ziel(ZielArt.WERT, s), p, firma = true) }
            }
            // Companies with revenue in the named countries that are not already named
            if (land.isNotEmpty()) {
                val laender = land.keys
                for ((s, jahrUndAnteile) in e.umsatz) {
                    if (!genannt.add(s.uppercase())) continue
                    val (jahr, anteile) = jahrUndAnteile
                    val summe = UmsatzLaender0912.shareInCountries(anteile, laender)
                    if (summe < MIN_UMSATZ) { genannt.remove(s.uppercase()); continue }
                    val neuester = laender.filter { (anteile[it] ?: 0.0) > 0.0 }.mapNotNull { land[it] }.maxByOrNull { it.tag } ?: posts.first()
                    fun b(deutsch: Boolean): String {
                        val teile = laender.filter { (anteile[it] ?: 0.0) >= MIN_UMSATZ / 2 }.sortedByDescending { anteile[it] }.take(3)
                            .joinToString(", ") { e.landName(it, deutsch) + " " + percentOf(anteile.getValue(it)) + " %" }
                        return Politik0912Texte.text(deutsch, "beleg.umsatz", percentOf(summe), teile, jahr.toString())
                    }
                    kanten += Kante(id, Ziel(ZielArt.WERT, s), Art.ABGELEITET, 0, b(true), neuester.tag, ablauf, belegEn = b(false))
                }
            }
        }
        return Ergebnis(groessen, kanten)
    }

    fun percentOf(x: Double): String = Math.round(x * 100.0).toString()

    // The directory with the new factors and links
    fun expandGraph(i: Einflussverzeichnis.Index, e: Ergebnis): Einflussverzeichnis.Index =
        if (e.leer) i else Einflussverzeichnis.Index(
            groessen = i.groessen + e.groessen.associateBy { it.id }, kanten = i.kanten + e.kanten, rohstoffe = i.rohstoffe,
            branchenRohstoffe = i.branchenRohstoffe, rohstoffStand = i.rohstoffStand, rohstoffQuelle = i.rohstoffQuelle,
            rohstoffJahr = i.rohstoffJahr, stand = i.stand, firmenMengen = i.firmenMengen, anlagen = i.anlagen,
        )
}
