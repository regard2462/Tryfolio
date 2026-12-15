package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Art
import app.tryfolio.engine.Einflussverzeichnis.Groesse
import app.tryfolio.engine.Einflussverzeichnis.Kante
import app.tryfolio.engine.Einflussverzeichnis.Typ
import app.tryfolio.engine.Einflussverzeichnis.Ziel
import app.tryfolio.engine.Einflussverzeichnis.ZielArt
import app.tryfolio.i18n.Politik0912Texte
import app.tryfolio.market.TruthNews

// [0.88, Nr. 18] Politik als Einflussgroesse im Wirkungsnetz: Zoelle und marktbezogene Beitraege des Praesidenten (Truth Social, Archiv)
// werden zu zwei Groessen mit Verbindungen zu Laendern, Branchen und einzelnen Werten. Nichts ist gepflegt oder geraten: Was ein
// Beitrag nennt (Land, Firma, Branche per Stichwort), wird verbunden und der Beleg nennt Datum und ersten Satz des Beitrags. Firmen
// treffen Zoelle und Beitraege ausserdem nach ihrem Umsatz in den genannten Laendern (UmsatzLaender0912), nicht nur nach dem Sitz.
// Die Groessen laufen 30 Tage nach dem letzten passenden Beitrag ab. Eine Richtung gibt es nicht (richtung 0: nur betroffen).
// Reine Rechnung auf Tagen seit 1970 ohne Netz.
object PolitikWirkung0912 {

    const val ZOLL = "politik:zoelle"
    const val TRUMP = "politik:trump"

    // Beitraege aelter als diese Tage zaehlen nicht (das Archiv liefert ohnehin nur die neuesten)
    const val TAGE = 60L

    // Die Groesse gilt so viele Tage ueber den letzten passenden Beitrag hinaus
    const val GUELTIG = 30L

    // Kleinster Umsatzanteil in den genannten Laendern, ab dem eine Firma getroffen wird
    const val MIN_UMSATZ = 0.05

    class Post(val tag: Long, val text: String, val link: String)

    class Eingabe(
        val posts: List<Post>,
        val heute: Long,
        // Laendername (klein geschrieben, deutsch und englisch) zu Alpha-2
        val laenderNamen: Map<String, String>,
        // Anzeigename eines Landes: Alpha-2, deutsch
        val landName: (String, Boolean) -> String,
        // Firmenname (wie TruthNews.firmen) oder Kuerzel (gross) zu den Symbolen im Bestand
        val firmen: Map<String, List<String>>,
        // Symbol im Bestand zu (Jahr des Berichts, Umsatzanteile je Land)
        val umsatz: Map<String, Pair<Int, Map<String, Double>>>,
        // Datum eines Tages (Tage seit 1970) in der Sprache
        val datum: (Long, Boolean) -> String,
        val firmenListe: List<String> = emptyList(),
    )

    class Ergebnis(val groessen: List<Groesse>, val kanten: List<Kante>) {
        val leer: Boolean get() = groessen.isEmpty()
    }

    private val ZOLL_RX = Regex("(?i)\\btariffs?\\b|\\bduties\\b|\\bimport (tax|taxes)\\b")

    // Laender, die nie aus einem Namen gelesen werden: mehrdeutig im Englischen (Staat, Vorname, Speise) oder das Land des Praesidenten
    private val KEIN_LAND = setOf("georgia", "jordan", "chad", "turkey", "niger", "guinea", "island", "us", "usa", "u.s.", "u.s.a.", "united states", "united states of america")

    // Stichworte eines Beitrags zu Branchen (Schluessel wie im Katalog); wie PotusReaktion.REGELN nur eine Zuordnung nach Wortlaut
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

    fun istZoll(text: String) = ZOLL_RX.containsMatchIn(text)

    // Laender, die der Text nennt (Alpha-2). EU und Europaeische Union nennen alle Mitgliedsstaaten.
    fun laenderIn(text: String, namen: Map<String, String>, regex: Regex = laenderRegex(namen)): Set<String> {
        val aus = LinkedHashSet<String>()
        regex.findAll(text).forEach { m -> namen[m.value.lowercase()]?.let { aus += it } }
        if (Regex("\\bEuropean Union\\b|\\bthe EU\\b|\\bEU\\b").containsMatchIn(text)) aus += Einflussverzeichnis.EU
        aus -= "US"
        return aus
    }

    fun laenderRegex(namen: Map<String, String>): Regex {
        val n = namen.keys.filter { it.length >= 4 && it !in KEIN_LAND }.sortedByDescending { it.length }
        if (n.isEmpty()) return Regex("(?!)")
        return Regex("(?i)(?<![\\p{L}])(" + n.joinToString("|") { Regex.escape(it) } + ")(?![\\p{L}])")
    }

    fun branchenIn(text: String): List<String> = BRANCHEN.filter { it.first.containsMatchIn(text) }.flatMap { it.second }.distinct()

    // Aufbau der beiden Groessen aus den Beitraegen
    fun aufbauen(e: Eingabe): Ergebnis {
        val frisch = e.posts.filter { e.heute - it.tag <= TAGE && it.text.isNotBlank() }.sortedByDescending { it.tag }
        val zoll = frisch.filter { istZoll(it.text) }
        val zollTage = zoll.map { it.link }.toSet()
        val trump = frisch.filter { it.link !in zollTage && TruthNews.themen(it.text, e.firmenListe).isNotEmpty() }
        val gruppen = listOf(
            Triple(ZOLL, zoll, "zoll"),
            Triple(TRUMP, trump, "trump"),
        ).filter { it.second.isNotEmpty() }
        val groessen = ArrayList<Groesse>()
        val kanten = ArrayList<Kante>()
        val regex = laenderRegex(e.laenderNamen)
        for ((id, posts, schluessel) in gruppen) {
            val letzter = posts.maxOf { it.tag }
            val ablauf = letzter + GUELTIG
            if (ablauf < e.heute) continue
            groessen += Groesse(
                id, Typ.PROGRAMM, Politik0912Texte.text(true, "$schluessel.name"), Politik0912Texte.text(false, "$schluessel.name"),
                Politik0912Texte.text(true, "$schluessel.kette"), Politik0912Texte.text(false, "$schluessel.kette"), letzter, ablauf,
            )
            // Je Land, Branche und Firma der neueste Beitrag, der sie nennt
            val land = LinkedHashMap<String, Post>()
            val branche = LinkedHashMap<String, Post>()
            val firma = LinkedHashMap<String, Post>()
            for (p in posts) {
                laenderIn(p.text, e.laenderNamen, regex).forEach { land.putIfAbsent(it, p) }
                branchenIn(p.text).forEach { branche.putIfAbsent(it, p) }
                TruthNews.themen(p.text, e.firmenListe).filter { it.startsWith("firma:") }.map { it.removePrefix("firma:") }.forEach { firma.putIfAbsent(it, p) }
            }
            // Firma: Datum und erster Satz des Beitrags. Land und Branche: nur das Datum, der Beitrag nennt sie nur nebenbei.
            fun beleg(p: Post, deutsch: Boolean, firma: Boolean) =
                if (firma) Politik0912Texte.text(deutsch, "beleg.post", e.datum(p.tag, deutsch), TruthNews.ueberschrift(p.text))
                else Politik0912Texte.text(deutsch, "beleg.branche", e.datum(p.tag, deutsch))
            fun kante(ziel: Ziel, p: Post, firma: Boolean = false) = Kante(id, ziel, Art.ABGELEITET, 0, beleg(p, true, firma), p.tag, ablauf, belegEn = beleg(p, false, firma))
            land.forEach { (a2, p) -> kanten += kante(Ziel(ZielArt.LAND, a2), p) }
            branche.forEach { (b, p) -> kanten += kante(Ziel(ZielArt.BRANCHE, b), p) }
            val genannt = HashSet<String>()
            firma.forEach { (name, p) ->
                e.firmen[name].orEmpty().forEach { s -> if (genannt.add(s.uppercase())) kanten += kante(Ziel(ZielArt.WERT, s), p, firma = true) }
            }
            // Firmen mit Umsatz in den genannten Laendern, die nicht schon genannt sind
            if (land.isNotEmpty()) {
                val laender = land.keys
                for ((s, jahrUndAnteile) in e.umsatz) {
                    if (!genannt.add(s.uppercase())) continue
                    val (jahr, anteile) = jahrUndAnteile
                    val summe = UmsatzLaender0912.anteilIn(anteile, laender)
                    if (summe < MIN_UMSATZ) { genannt.remove(s.uppercase()); continue }
                    val neuester = laender.filter { (anteile[it] ?: 0.0) > 0.0 }.mapNotNull { land[it] }.maxByOrNull { it.tag } ?: posts.first()
                    fun b(deutsch: Boolean): String {
                        val teile = laender.filter { (anteile[it] ?: 0.0) >= MIN_UMSATZ / 2 }.sortedByDescending { anteile[it] }.take(3)
                            .joinToString(", ") { e.landName(it, deutsch) + " " + prozent(anteile.getValue(it)) + " %" }
                        return Politik0912Texte.text(deutsch, "beleg.umsatz", prozent(summe), teile, jahr.toString())
                    }
                    kanten += Kante(id, Ziel(ZielArt.WERT, s), Art.ABGELEITET, 0, b(true), neuester.tag, ablauf, belegEn = b(false))
                }
            }
        }
        return Ergebnis(groessen, kanten)
    }

    fun prozent(x: Double): String = Math.round(x * 100.0).toString()

    // Das Verzeichnis mit den neuen Groessen und Verbindungen
    fun erweitern(i: Einflussverzeichnis.Index, e: Ergebnis): Einflussverzeichnis.Index =
        if (e.leer) i else Einflussverzeichnis.Index(
            groessen = i.groessen + e.groessen.associateBy { it.id }, kanten = i.kanten + e.kanten, rohstoffe = i.rohstoffe,
            branchenRohstoffe = i.branchenRohstoffe, rohstoffStand = i.rohstoffStand, rohstoffQuelle = i.rohstoffQuelle,
            rohstoffJahr = i.rohstoffJahr, stand = i.stand, firmenMengen = i.firmenMengen, anlagen = i.anlagen,
        )
}
