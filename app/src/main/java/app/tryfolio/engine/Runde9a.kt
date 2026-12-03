package app.tryfolio.engine

import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

// Reine Rechnung der Korrekturen aus Runde 9, Teil a (Wertpapierseite: Derivate und Hintergrund, Copytrading).
// Ohne Oberflaeche, damit sie ohne Netz und Geraet testbar ist.
object Runde9a {

    // ------------------------------------------------------------ Zahlen

    // Zahl mit echtem Minuszeichen (U+2212); was auf null rundet, steht ohne Vorzeichen (nicht „-0,00“).
    fun zahlMitMinus(v: Double, stellen: Int, loc: Locale): String {
        val f = 10.0.pow(stellen)
        val r = round(abs(v) * f) / f
        val text = String.format(loc, "%.${stellen}f", r)
        return if (v < 0 && r != 0.0) "−$text" else text
    }

    // Rangplaetze nach Vorsprung und Trefferquote nur ab dieser Zahl an Kaeufen (drei bis fuenf Kaeufe sagen nichts aus)
    const val MIN_KAEUFE_RANG = 10

    // ------------------------------------------------------------ Optionsscheine, Knock-outs, Faktoren

    // „Delta ab“: Die Liste zeigt das Delta auf zwei Stellen gerundet, die Schwelle gilt fuer genau diese Anzeige
    // (ein Schein mit 0,996 steht als „1,00“ da und gehoert zu „Delta ab 1,00“). Praktisch wertlose Scheine bleiben draussen.
    fun deltaPasst(delta: Double, ab: Double): Boolean {
        val a = abs(delta)
        return a >= 0.005 && round(a * 100.0) / 100.0 >= ab - 1e-9
    }

    // Spalten, nach denen die Kopfzeile der Derivateliste sortiert.
    enum class Spalte { HAUPT, ZWEIT, SCHWELLE, PREIS }

    // Sortierung nach einer der Zusatzspalten (Abstand oder Verfall, Basispreis oder Knock-out, Preis); Gleiches behaelt die
    // bisherige Reihenfolge.
    fun <T> sortiere(
        liste: List<Pair<T, Double>>, spalte: Spalte, aufsteigend: Boolean,
        zweit: (T) -> Double, schwelle: (T) -> Double, preis: (T) -> Double,
    ): List<Pair<T, Double>> {
        val s = when (spalte) {
            Spalte.HAUPT -> liste.sortedBy { it.second }
            Spalte.ZWEIT -> liste.sortedBy { zweit(it.first) }
            Spalte.SCHWELLE -> liste.sortedBy { schwelle(it.first) }
            Spalte.PREIS -> liste.sortedBy { preis(it.first) }
        }
        return if (aufsteigend) s else s.reversed()
    }

    // Fenster der Faelligkeit: Das Ende liegt nie vor dem Start. Wer den Start hinter das Ende setzt oder das Ende vor den
    // Start, schiebt die andere Grenze mit (0 = ohne Grenze).
    fun datumsGrenzen(lo: Long, hi: Long, startGesetzt: Boolean, neu: Long): Pair<Long, Long> =
        if (startGesetzt) (if (hi > 0 && neu > hi) neu to neu else neu to hi)
        else (if (lo > 0 && neu < lo) neu to neu else lo to neu)

    // Plus der Faktorleiste: von „alle“ geht es auf den kleinsten Faktor der Liste (ein Schritt auf 1 haette keine Wirkung).
    fun faktorPlus(aktuell: Int, kleinster: Int, groesster: Int): Int =
        if (aktuell < kleinster) kleinster else (aktuell + 1).coerceAtMost(groesster)

    // Gamma der Rechnung gilt je Euro des Basiswerts; die Seite zeigt Kurs und Basispreis in der Handelswaehrung.
    // fx = Euro je Einheit der Handelswaehrung.
    fun gammaJeBasiswert(gamma: Double, fx: Double): Double = if (fx > 0.0) gamma * fx else gamma

    // Eine offene Klammer am Ende eines abgeschnittenen Namens („Levoxyl (levothyroxine sodium“) wird geschlossen.
    fun klammerZu(s: String): String {
        val offen = s.count { it == '(' } - s.count { it == ')' }
        return if (offen > 0) s + ")".repeat(offen) else s
    }

    // ------------------------------------------------------------ Namen

    private val RECHTSFORM_GROSS = setOf("AG", "SA", "NV", "SE", "LP", "LLC", "LLP", "PLC", "ADR", "ETF", "AB", "ASA", "BV", "KG", "GMBH", "OYJ")
    private val RECHTSFORM_ENDE = setOf("INC", "CORP", "CO", "LTD", "LLC", "PLC", "LP", "AG", "SA", "NV", "SE", "ADR")
    private val ROEMISCH = Regex("^[IVXivx]{2,5}$")

    // Rechtsformen und roemische Zahlen in Namen aus den Meldungen („Novartis Ag ADR“, „Reof Xxv, LLC“) in Grossschrift.
    fun rechtsformGross(name: String): String {
        val worte = name.split(' ')
        return worte.mapIndexed { i, w ->
            val kern = w.trimEnd(',', '.')
            val rest = w.substring(kern.length)
            val u = kern.uppercase()
            val roemisch = ROEMISCH.matches(kern) &&
                (i == worte.lastIndex || rest.isNotEmpty() || worte.getOrNull(i + 1)?.trimEnd(',', '.')?.uppercase() in RECHTSFORM_ENDE)
            if (u in RECHTSFORM_GROSS || (roemisch && i > 0)) u + rest else w
        }.joinToString(" ")
    }

    private val FIRMA_ZUSATZ = setOf(
        "corp", "corporation", "inc", "incorporated", "co", "company", "ltd", "limited", "plc", "llc", "lp", "holdings", "holding",
        "sa", "se", "ag", "nv", "the", "de", "new",
    )

    private fun firmenKern(n: String): String =
        n.lowercase().replace(Regex("[^a-z0-9 ]"), " ").split(' ').filter { it.isNotBlank() && it !in FIRMA_ZUSATZ }.joinToString("")

    // Die Firma selbst steht nicht unter ihren Grossaktionaeren: Die Liste der SEC fuehrt auch Meldungen, die die Firma als
    // Melderin ueber Beteiligungen an anderen Firmen abgegeben hat („INTEL CORP“ auf der Seite von Intel).
    fun istEigeneFirma(halter: String, firma: String): Boolean {
        val h = firmenKern(halter)
        val f = firmenKern(firma)
        if (h.isEmpty() || f.isEmpty()) return false
        return h == f || (minOf(h.length, f.length) >= 4 && (h.startsWith(f) || f.startsWith(h)))
    }

    private val SPITZNAMEN = mapOf(
        "william" to listOf("bill", "will", "billy"), "robert" to listOf("bob", "rob", "bobby"), "richard" to listOf("dick", "rick", "rich"),
        "james" to listOf("jim", "jimmy"), "michael" to listOf("mike"), "joseph" to listOf("joe"), "christopher" to listOf("chris"),
        "patrick" to listOf("pat"), "edward" to listOf("ed", "ted"), "charles" to listOf("chuck", "charlie"), "margaret" to listOf("maggie", "peggy"),
        "elizabeth" to listOf("liz", "beth", "betty"), "katherine" to listOf("kate", "kathy"), "kathleen" to listOf("kathy"),
        "steven" to listOf("steve"), "stephen" to listOf("steve"), "matthew" to listOf("matt"), "anthony" to listOf("tony"), "andrew" to listOf("andy"),
        "benjamin" to listOf("ben"), "nicholas" to listOf("nick"), "jonathan" to listOf("jon"), "timothy" to listOf("tim"), "gregory" to listOf("greg"),
        "kenneth" to listOf("ken"), "donald" to listOf("don"), "ronald" to listOf("ron"), "lawrence" to listOf("larry"), "raymond" to listOf("ray"),
        "theodore" to listOf("ted"), "frederick" to listOf("fred"), "alexander" to listOf("alex"), "samuel" to listOf("sam"),
        "jacqueline" to listOf("jackie"), "deborah" to listOf("debbie"), "susan" to listOf("sue"), "cynthia" to listOf("cindy"),
        "thomas" to listOf("tom", "tommy"), "daniel" to listOf("dan", "danny"), "rafael" to listOf("ted"), "john" to listOf("jack", "johnny"),
    )

    // Bekannte Rufnamen einzelner Personen, deren amtlicher Vorname abweicht (Nachname, Vorname).
    private val RUFNAMEN = mapOf(
        ("cruz" to "rafael") to "ted", ("tuberville" to "thomas") to "tommy", ("sullivan" to "daniel") to "dan", ("ricketts" to "john") to "pete",
    )

    // Suche nach Namen: Teilstueck des amtlichen Namens oder des gebraeuchlichen Rufnamens („Ted Cruz“ findet „Rafael Cruz“).
    fun namePasst(name: String, suche: String): Boolean {
        val q = suche.trim().lowercase()
        if (q.isEmpty()) return true
        val n = name.lowercase().replace(Regex("\\s+"), " ").trim()
        if (n.contains(q)) return true
        val worte = n.split(' ')
        if (worte.size < 2) return false
        val vor = worte.first()
        val nach = worte.last()
        val alias = listOfNotNull(RUFNAMEN[nach to vor]) + SPITZNAMEN[vor].orEmpty()
        return alias.any { a -> q == a || (a + " " + worte.drop(1).joinToString(" ")).contains(q) }
    }

    // Trefferliste der Namenssuche: Treffer im Staat oder Wahlkreis zuerst („CA“ zeigt die Kalifornier vor McCaul), sonst
    // die bisherige Reihenfolge.
    fun <T> ortZuerst(treffer: List<T>, suche: String, ort: (T) -> String): List<T> {
        val q = suche.trim()
        if (q.isEmpty()) return treffer
        return treffer.sortedByDescending { ort(it).startsWith(q, ignoreCase = true) }
    }

    // Eine Person mit zwei Schreibweisen im Schluessel (Gross- und Kleinschreibung) ist eine Person.
    fun personenSchluessel(k: String): String = k.lowercase().replace(Regex("\\s+"), " ").trim()

    // Name in ueblicher Schreibweise: komplett in Grossbuchstaben wird zu Anfangsbuchstaben gross.
    fun namenSchreibweise(name: String): String =
        if (name.any { it.isLowerCase() } || name.none { it.isLetter() }) name
        else name.split(' ').joinToString(" ") { w -> w.lowercase().split('-').joinToString("-") { it.replaceFirstChar { c -> c.titlecase() } } }

    // Wahl zwischen zwei Schreibweisen derselben Person: die mit Kleinbuchstaben.
    fun besserName(a: String, b: String): String = if (a.any { it.isLowerCase() } || b.none { it.isLowerCase() }) a else b

    // Ausschuss-Namen des Kongresses auf Deutsch (nur die Hauptausschuesse; alles andere bleibt im Original).
    private val AUSSCHUESSE = mapOf(
        "agriculture" to "Landwirtschaft", "agriculture, nutrition, and forestry" to "Landwirtschaft, Ernährung und Forsten",
        "appropriations" to "Mittelbewilligung", "armed services" to "Streitkräfte", "banking, housing, and urban affairs" to "Banken, Wohnungswesen und Stadtentwicklung",
        "budget" to "Haushalt", "commerce, science, and transportation" to "Handel, Wissenschaft und Verkehr",
        "education and workforce" to "Bildung und Arbeitswelt", "energy and commerce" to "Energie und Handel",
        "energy and natural resources" to "Energie und natürliche Ressourcen", "environment and public works" to "Umwelt und öffentliche Arbeiten",
        "ethics" to "Ethik", "finance" to "Finanzen", "financial services" to "Finanzdienstleistungen", "foreign affairs" to "Auswärtige Angelegenheiten",
        "foreign relations" to "Auswärtige Beziehungen", "health, education, labor, and pensions" to "Gesundheit, Bildung, Arbeit und Renten",
        "homeland security" to "Heimatschutz", "homeland security and governmental affairs" to "Heimatschutz und Regierungsangelegenheiten",
        "house administration" to "Verwaltung des Repräsentantenhauses", "indian affairs" to "Angelegenheiten der Indigenen", "intelligence" to "Geheimdienste",
        "judiciary" to "Justiz", "natural resources" to "Natürliche Ressourcen", "oversight and accountability" to "Aufsicht und Rechenschaft",
        "oversight and government reform" to "Aufsicht und Regierungsreform", "rules" to "Geschäftsordnung", "rules and administration" to "Geschäftsordnung und Verwaltung",
        "science, space, and technology" to "Wissenschaft, Raumfahrt und Technologie", "small business" to "Kleinunternehmen",
        "small business and entrepreneurship" to "Kleinunternehmen und Unternehmertum", "transportation and infrastructure" to "Verkehr und Infrastruktur",
        "veterans' affairs" to "Veteranenangelegenheiten", "ways and means" to "Steuern und Finanzen (Ways and Means)", "aging" to "Alterung",
        "special committee on aging" to "Alterung", "joint economic committee" to "Gemeinsamer Wirtschaftsausschuss",
    )

    private val AUSSCHUSS_VORSATZ = Regex("^(united states )?(senate |house )?(select |special |joint )?committee on (the )?", RegexOption.IGNORE_CASE)

    fun ausschussName(name: String, deutsch: Boolean): String {
        if (!deutsch) return name
        val kern = name.trim().replace(AUSSCHUSS_VORSATZ, "").lowercase()
        return AUSSCHUESSE[kern] ?: AUSSCHUESSE[name.trim().lowercase()] ?: name
    }

    // Gremien, die keine Ausschuesse sind (Caucus, Kommission, Gruppe): die Ueberschrift sagt dann „Ausschüsse und Gremien“.
    fun nurAusschuesse(namen: List<String>): Boolean =
        namen.none { n -> Regex("caucus|commission|conference|group|task force", RegexOption.IGNORE_CASE).containsMatchIn(n) }

    // Kuerzel der Meldedienste bei den Meldungen britischer Firmen, soweit sicher bekannt; sonst bleibt das Kuerzel.
    fun meldeDienst(kuerzel: String): String = when (kuerzel.trim().uppercase()) {
        "RNS" -> "Regulatory News Service"
        "PRN" -> "PR Newswire"
        else -> kuerzel
    }

    private val GESELLSCHAFT = Regex(
        "\\b(AG|GmbH|B\\.?V\\.?|N\\.?V\\.?|S\\.?A\\.?|SE|Inc\\.?|Corp\\.?|Corporation|LLC|L\\.?P\\.?|Ltd\\.?|plc|Holdings?|Trust|Fund|Partners|Company|Co\\.?|Group)(\\b|$)",
        RegexOption.IGNORE_CASE,
    )

    fun istGesellschaft(name: String): Boolean = GESELLSCHAFT.containsMatchIn(name)

    // Meldungen von Gesellschaften, die dieselben Aktien ueber eine Beteiligungskette halten, werden je Aktie nicht addiert:
    // Personen zaehlen alle, von den Gesellschaften nur die mit dem groessten Wert.
    fun <T> ketteBereinigt(liste: List<T>, symbol: (T) -> String, name: (T) -> String, wert: (T) -> Double): List<T> =
        liste.groupBy(symbol).flatMap { (_, l) ->
            val (ges, pers) = l.partition { istGesellschaft(name(it)) }
            pers + listOfNotNull(ges.maxByOrNull(wert))
        }

    // ------------------------------------------------------------ Fusstexte und Linke

    // Fusstext aus Hinweis und Notiz: Hat der Hinweis Aufzaehlungspunkte, werden die Saetze der Notiz eigene Punkte.
    fun fussText(hinweis: String, notiz: String): String {
        if (notiz.isBlank()) return hinweis
        if (!hinweis.contains('•')) return "$hinweis $notiz"
        val punkte = notiz.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n") { "• $it" }
        return hinweis + "\n" + punkte
    }

    // Adressen mit Leerzeichen nach „www.“ („https://www. youtube.com/...“) zusammenziehen.
    fun linkRepariert(text: String): String = text.replace(Regex("(https?://www\\.)\\s+"), "$1")

    // ------------------------------------------------------------ Studien

    // Laufende Studien je hoechster Phase (1 bis 4, 0 = ohne Phase); Phasen ohne Studie fehlen. Die Summe ist die Gesamtzahl.
    fun phasenVerteilung(phasen: List<Int>): List<Pair<Int, Int>> =
        listOf(1, 2, 3, 4, 0).map { p -> p to phasen.count { it == p } }.filter { it.second > 0 }

    // ------------------------------------------------------------ Konzern

    // Der aktuelle CEO aus den Meldungen der SEC gilt: Andere Personen verlieren die Rolle CEO (Wikidata nennt auch fruehere).
    // Ist die Amtsbezeichnung die des Konzernchefs selbst und nicht die einer Teilfirma, eines Bereichs oder einer Interimsrolle
    // ("CEO, Intel Products", "Interim Co-CEO")? (Runde 13, 2019)
    private val TEIL_CEO = Regex("interim|\\bco-|co chief|division|products|\\bgroup\\b|business|\\bunit\\b|foundry|segment|region|america|international", RegexOption.IGNORE_CASE)
    fun reinerCeo(titel: String): Boolean = Regex("chief executive|\\bceo\\b", RegexOption.IGNORE_CASE).containsMatchIn(titel) && !TEIL_CEO.containsMatchIn(titel)

    // Der Chef aus den Meldungen: unter den Personen mit der Rolle CEO zuerst eine mit reiner CEO-Bezeichnung, die juengste zuerst.
    fun sekChef(sec: List<Konzern.Person>): Konzern.Person? {
        val ceos = sec.filter { Konzern.Rolle.CEO in it.rollen }
        return ceos.firstOrNull { reinerCeo(it.titel) } ?: ceos.firstOrNull()
    }

    // Hat die SEC einen Chef mit reiner Bezeichnung, verlieren die anderen Personen der Meldungen die Rolle CEO (Bereichschefs,
    // Interimschefs, fruehere CEOs mit alter Meldung).
    fun sekCeoBereinigt(sec: List<Konzern.Person>): List<Konzern.Person> {
        val chef = sekChef(sec) ?: return sec
        if (!reinerCeo(chef.titel)) return sec
        return sec.map { p ->
            if (p !== chef && Konzern.Rolle.CEO in p.rollen) {
                val rest = (p.rollen - Konzern.Rolle.CEO).ifEmpty { listOf(Konzern.Rolle.OFFICER) }
                Konzern.Person(p.name, p.qid, rest, p.titel, p.seit)
            } else p
        }
    }

    // Nur ein Chef mit reiner Bezeichnung entscheidet ueber die Rolle CEO der Wikidata-Personen; ein Bereichs- oder Interimschef
    // der Meldungen (Intel: "CEO, Intel Products") nimmt dem Konzernchef die Rolle nicht.
    fun ceoAbgleich(wikidata: List<Konzern.Person>, sec: List<Konzern.Person>): List<Konzern.Person> {
        val chef = sekChef(sec)?.takeIf { it.titel.isBlank() || reinerCeo(it.titel) } ?: return wikidata
        return wikidata.mapNotNull { p ->
            if (Konzern.Rolle.CEO in p.rollen && !Konzern.gleichePerson(p.name, chef.name)) {
                val rest = p.rollen - Konzern.Rolle.CEO
                if (rest.isEmpty()) null else Konzern.Person(p.name, p.qid, rest, p.titel, p.seit)
            } else p
        }
    }

    // Hat die SEC mindestens sechs aktuelle Direktoren gemeldet, behalten Wikidata-Personen nur dann die Rolle Mitglied des Boards,
    // wenn sie dort ebenfalls vorkommen (Wikidata fuehrt auch Ehemalige ohne Enddatum). Andere Rollen bleiben.
    fun boardAbgleich(wikidata: List<Konzern.Person>, sec: List<Konzern.Person>): List<Konzern.Person> {
        val direktoren = sec.filter { Konzern.Rolle.MITGLIED in it.rollen }
        if (direktoren.size < 6) return wikidata
        return wikidata.mapNotNull { p ->
            if (Konzern.Rolle.MITGLIED in p.rollen && direktoren.none { Konzern.gleichePerson(it.name, p.name) }) {
                val rest = p.rollen - Konzern.Rolle.MITGLIED
                if (rest.isEmpty()) null else Konzern.Person(p.name, p.qid, rest, p.titel, p.seit)
            } else p
        }
    }

    // ausgeschieden: Personen, die die Leitung verlassen haben (KonzernQuellen.ausgeschiedene); sie fallen aus der Wikidata-Liste weg.
    fun leitungAbgleich(wikidata: List<Konzern.Person>, sec: List<Konzern.Person>, ausgeschieden: List<String> = emptyList()): List<Konzern.Person> =
        boardAbgleich(ceoAbgleich(wikidata.filter { p -> ausgeschieden.none { Konzern.gleichePerson(it, p.name) } }, sec), sec)

    // Genau ein CEO: Gibt es mehrere Personen mit der Rolle, behaelt die mit reiner Amtsbezeichnung aus den Meldungen (sonst die
    // ohne Bezeichnung aus Wikidata mit dem juengsten Amtsbeginn) die Rolle, die anderen verlieren sie. Haben alle nur Teilbezeichnungen
    // (Co-CEOs, Interim), bleibt alles, wie es ist.
    fun genauEinCeo(leitung: List<Konzern.Person>): List<Konzern.Person> {
        val ceos = leitung.filter { Konzern.Rolle.CEO in it.rollen }
        if (ceos.size < 2) return leitung
        val echte = ceos.filter { it.titel.isBlank() || reinerCeo(it.titel) }
        if (echte.isEmpty()) return leitung
        val bester = echte.sortedWith(compareByDescending<Konzern.Person> { it.titel.isNotBlank() }.thenByDescending { it.seit }).first()
        return leitung.mapNotNull { p ->
            if (p === bester || Konzern.Rolle.CEO !in p.rollen) p
            else {
                val rest = p.rollen - Konzern.Rolle.CEO
                when {
                    rest.isNotEmpty() -> Konzern.Person(p.name, p.qid, rest, p.titel, p.seit)
                    p.titel.isNotBlank() -> Konzern.Person(p.name, p.qid, listOf(Konzern.Rolle.OFFICER), p.titel, p.seit)
                    else -> null
                }
            }
        }
    }

    // Amt bei der Notenbank: dort gilt keine Parteizugehoerigkeit.
    fun parteiunabhaengig(amt: String): Boolean = Regex("federal reserve|federal open market", RegexOption.IGNORE_CASE).containsMatchIn(amt)

    // Name eines Meldenden der SEC („Siebel Thomas M“) als „Thomas M Siebel“; Gesellschaften bleiben, wie sie sind.
    fun personAnzeige(p: String): String =
        if (app.tryfolio.market.Nahestehend.ist(p)) app.tryfolio.market.Nahestehend.anzeige(p)
        else if (p.isBlank() || istGesellschaft(p) || p.trim().split(Regex("\\s+")).size > 4) p else Konzern.secName(p)

    // ------------------------------------------------------------ Meldungszahlen

    // Meldungen einer Person in den letzten zwoelf Monaten (Tage der Meldungen in ms).
    fun meldungen12(tage: List<Long>, jetzt: Long): Int = tage.count { it >= jetzt - 365L * 86_400_000L }
}
