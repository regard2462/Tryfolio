package app.tryfolio.engine

import app.tryfolio.i18n.KonzernTexte
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Konzern und Leitung (0.80): Organe nach Rechtsform und Sitz, Personen der Leitung, Toechter ohne Dubletten, Segmente.
// Reine Rechenschicht ohne Netz und Oberflaeche. Gelesen werden die Quellen in market/KonzernQuellen.kt, der Abruf steht in
// KonzernLader.kt, die Anzeige in ui/KonzernKarte.kt.
object Konzern {

    // ------------------------------------------------------------ Rechtsform

    enum class Modell { ZWEISTUFIG, EINSTUFIG }

    // ueblich false: In diesem Land kommen beide Formen vor, die gezeigte ist die haeufigere
    class Organe(val modell: Modell, val ueblich: Boolean)

    // Zweistufig (Aufsichtsrat und Vorstand): Pflicht der Aktiengesellschaft in DE, AT und PL
    private val ZWEISTUFIG_FEST = setOf("DE", "AT", "PL")

    // Beides moeglich, zweistufig haeufiger
    private val ZWEISTUFIG_TEILS = setOf("NL", "CZ", "SK", "HU")

    // Beides moeglich, einstufig haeufiger (FR waehlt je Gesellschaft, ohne Sitz ist die Rechtsform nicht bekannt)
    private val EINSTUFIG_TEILS = setOf("FR")

    // Sitzland als Alpha-2; ohne Angabe gilt einstufig mit "meist"
    fun organe(land: String?): Organe {
        val l = land?.trim()?.uppercase().orEmpty()
        return when {
            l in ZWEISTUFIG_FEST -> Organe(Modell.ZWEISTUFIG, true)
            l in ZWEISTUFIG_TEILS -> Organe(Modell.ZWEISTUFIG, false)
            l.isEmpty() || l in EINSTUFIG_TEILS -> Organe(Modell.EINSTUFIG, false)
            else -> Organe(Modell.EINSTUFIG, true)
        }
    }

    // ------------------------------------------------------------ Personen

    object Rolle {
        const val CEO = "CEO"
        const val CFO = "CFO"
        const val VORSITZ = "VORSITZ"
        const val MITGLIED = "MITGLIED"
        // Direktor oder Geschaeftsfuehrer (Wikidata P1037)
        const val LEITUNG = "LEITUNG"
        // Weiteres Mitglied der Fuehrung mit Titel (Form 4 der SEC)
        const val OFFICER = "OFFICER"
    }

    // seit: Jahr des Amtsantritts, leer unbekannt. titel: Amtsbezeichnung der SEC bei Rolle OFFICER.
    @Serializable
    class Person(val name: String, val qid: String = "", val rollen: List<String> = emptyList(), val titel: String = "", val seit: String = "")

    private val NAMENSZUSATZ = setOf("jr", "sr", "ii", "iii", "iv", "md", "phd")

    private fun woerter(name: String): List<String> =
        name.lowercase().replace(".", " ").split(' ', ',', '-').map { w -> w.filter { it.isLetter() } }.filter { it.isNotEmpty() }

    // Dieselbe Person: gleicher Nachname und ein Vorname, der mit dem anderen beginnt ("Tim" und "Timothy"). Einzelne
    // Buchstaben (zweite Vornamen) und Namenszusaetze zaehlen nicht.
    fun gleichePerson(a: String, b: String): Boolean {
        // "Nachname, Vorname" in die uebliche Reihenfolge
        fun kern(n: String) = woerter(n.split(",", limit = 2).let { if (it.size == 2) it[1] + " " + it[0] else n })
            .filter { it.length > 1 && it !in NAMENSZUSATZ }
        val x = kern(a)
        val y = kern(b)
        if (x.size < 2 || y.size < 2) return x.isNotEmpty() && x == y
        if (x.last() != y.last()) return false
        val v = x.first()
        val w = y.first()
        return v == w || (minOf(v.length, w.length) >= 3 && (v.startsWith(w) || w.startsWith(v)))
    }

    // Meldungen der SEC schreiben "Nachname Vorname Mittelname"; die Anzeige braucht "Vorname Mittelname Nachname"
    fun secName(roh: String): String {
        val t = roh.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (t.size < 2) return roh.trim()
        val zusatz = t.last().lowercase().trimEnd('.') in NAMENSZUSATZ
        val basis = if (zusatz) t.dropLast(1) else t
        if (basis.size < 2) return t.joinToString(" ")
        return (basis.drop(1) + basis.first() + (if (zusatz) listOf(t.last()) else emptyList())).joinToString(" ")
    }

    // Personen aus mehreren Quellen: gleiche Personen werden eine, die Rollen vereinen sich, die Kennung bleibt.
    fun personenZusammen(vararg quellen: List<Person>): List<Person> {
        val aus = ArrayList<Person>()
        for (liste in quellen) for (p in liste) {
            val i = aus.indexOfFirst { gleichePerson(it.name, p.name) }
            if (i < 0) { aus += p; continue }
            val alt = aus[i]
            aus[i] = Person(
                alt.name, alt.qid.ifBlank { p.qid }, (alt.rollen + p.rollen).distinct(),
                // Das Jahr gehoert zur Rolle der ersten Quelle: bringt die zweite die Rolle CEO neu mit (Mitglied des Boards seit
                // 2022, CEO seit 2025), bleibt das Jahr leer statt falsch
                alt.titel.ifBlank { p.titel }, if (Rolle.CEO in p.rollen && Rolle.CEO !in alt.rollen) "" else alt.seit.ifBlank { p.seit },
            )
        }
        return aus
    }

    // Rollen aus der Amtsbezeichnung einer Meldung (Form 4); Mehrfachrollen moeglich ("Chairman and CEO"). direktor: die
    // Meldung fuehrt die Person als Director (Rolle A in SecInsider).
    fun rollenAusTitel(titel: String, direktor: Boolean): List<String> {
        val t = titel.lowercase()
        val r = ArrayList<String>()
        if (Regex("chief executive|\\bceo\\b|principal executive").containsMatchIn(t)) r += Rolle.CEO
        if (Regex("chief financial|\\bcfo\\b|principal financial").containsMatchIn(t)) r += Rolle.CFO
        if (Regex("\\bchair(man|woman|person)?\\b").containsMatchIn(t) && !Regex("vice[ -]chair").containsMatchIn(t)) r += Rolle.VORSITZ
        if (direktor) r += Rolle.MITGLIED
        if (r.isEmpty() && titel.isNotBlank()) r += Rolle.OFFICER
        return r.distinct()
    }

    enum class OrgArt { HAUPTVERSAMMLUNG, AUFSICHTSRAT, VORSTAND, BOARD, OFFICERS }

    class Organ(val art: OrgArt, val personen: List<Person>)

    private val FUEHRUNG = setOf(Rolle.CEO, Rolle.CFO, Rolle.OFFICER, Rolle.LEITUNG)

    private fun rang(p: Person, reihenfolge: List<String>): Int = reihenfolge.indexOfFirst { it in p.rollen }.let { if (it < 0) reihenfolge.size else it }

    // Organe von oben nach unten mit ihren Personen. Zweistufig: Aufsichtsrat (Vorsitz zuerst, ohne Personen der Fuehrung) und
    // Vorstand (CEO, CFO, weitere). Einstufig: Board (Vorsitz zuerst) und Executive Officers (CEO, CFO, weitere). Die
    // Hauptversammlung hat keine Personen.
    fun organe(leitung: List<Person>, modell: Modell): List<Organ> {
        val fuehrung = leitung.filter { p -> p.rollen.any { it in FUEHRUNG } }
            .sortedBy { rang(it, listOf(Rolle.CEO, Rolle.CFO, Rolle.OFFICER, Rolle.LEITUNG)) }
        return if (modell == Modell.ZWEISTUFIG) {
            val aufsicht = leitung.filter { p -> p.rollen.any { it == Rolle.VORSITZ || it == Rolle.MITGLIED } && p.rollen.none { it in FUEHRUNG } }
                .sortedBy { rang(it, listOf(Rolle.VORSITZ, Rolle.MITGLIED)) }
            listOf(Organ(OrgArt.HAUPTVERSAMMLUNG, emptyList()), Organ(OrgArt.AUFSICHTSRAT, aufsicht), Organ(OrgArt.VORSTAND, fuehrung))
        } else {
            val board = leitung.filter { p -> p.rollen.any { it == Rolle.VORSITZ || it == Rolle.MITGLIED } }
                .sortedBy { rang(it, listOf(Rolle.VORSITZ, Rolle.MITGLIED)) }
            listOf(Organ(OrgArt.HAUPTVERSAMMLUNG, emptyList()), Organ(OrgArt.BOARD, board), Organ(OrgArt.OFFICERS, fuehrung))
        }
    }

    // Wer die Geschaefte fuehrt: CEO, sonst die erste Person der Fuehrung; null ohne Angabe
    fun ceo(leitung: List<Person>): Person? = leitung.firstOrNull { Rolle.CEO in it.rollen }

    // ------------------------------------------------------------ Toechter

    // a2: Land der Rechtsordnung (Alpha-2), leer unbekannt. anteil in Prozent, null unbekannt. kuerzel: Wertpapierkuerzel der
    // boersennotierten Tochter, leer ohne.
    @Serializable
    class Tochter(
        val name: String, val a2: String = "", val anteil: Double? = null, val kuerzel: String = "", val lei: String = "", val qid: String = "",
    )

    private val RECHTSFORMEN = setOf(
        "inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited", "llc", "llp", "lp", "plc", "gmbh", "ag", "se", "sa", "sas",
        "sarl", "srl", "spa", "bv", "nv", "oy", "ab", "as", "asa", "kk", "pte", "pty", "uab", "sl", "sro", "kft", "ooo", "ulc", "holding", "holdings",
    )

    // Vergleichsschluessel eines Namens: Kleinbuchstaben, Punkte weg ("S.R.L." wird "srl"), Satzzeichen als Trenner, Rechtsform am
    // Ende weg. Leer, wenn nichts Unterscheidendes bleibt.
    fun schluessel(name: String): String {
        val w = name.lowercase().replace("&", " and ").replace(".", "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().split(' ').filter { it.isNotEmpty() }.toMutableList()
        if (w.size > 1 && w.first() == "the") w.removeAt(0)
        while (w.size > 1 && w.last() in RECHTSFORMEN) w.removeAt(w.size - 1)
        return w.joinToString(" ")
    }

    private fun gleichFirma(a: String, b: String): Boolean {
        val x = schluessel(a)
        return x.isNotEmpty() && x == schluessel(b)
    }

    // Toechter aus mehreren Quellen (in der Reihenfolge ihrer Verlaesslichkeit): gleicher Name (nach Schluessel oder nach
    // Netz.nameVoll) und gleiches oder unbekanntes Land ist dieselbe Firma. Name und erster Wert bleiben, Luecken fuellt die
    // naechste Quelle. Die Firma selbst und ihre Mutter zaehlen nicht. hoechstens: Obergrenze der Liste.
    fun toechterZusammen(quellen: List<List<Tochter>>, firma: String, mutter: String, hoechstens: Int = 2000): List<Tochter> {
        val aus = ArrayList<Tochter>()
        val nachSchluessel = HashMap<String, MutableList<Int>>()
        val nachVoll = HashMap<String, MutableList<Int>>()
        for (liste in quellen) for (t in liste) {
            if (t.name.isBlank() || gleichFirma(t.name, firma) || (mutter.isNotBlank() && gleichFirma(t.name, mutter))) continue
            val k = schluessel(t.name).ifEmpty { t.name.lowercase() }
            val v = Netz.nameVoll(t.name)
            val kandidaten = (nachSchluessel[k].orEmpty() + (if (v.isNotEmpty()) nachVoll[v].orEmpty() else emptyList())).distinct()
            val i = kandidaten.firstOrNull { c -> aus[c].a2.isBlank() || t.a2.isBlank() || aus[c].a2 == t.a2 }
            if (i == null) {
                if (aus.size >= hoechstens) continue
                aus += t
                nachSchluessel.getOrPut(k) { ArrayList() } += aus.size - 1
                if (v.isNotEmpty()) nachVoll.getOrPut(v) { ArrayList() } += aus.size - 1
                continue
            }
            val alt = aus[i]
            aus[i] = Tochter(
                alt.name, alt.a2.ifBlank { t.a2 }, alt.anteil ?: t.anteil, alt.kuerzel.ifBlank { t.kuerzel }, alt.lei.ifBlank { t.lei }, alt.qid.ifBlank { t.qid },
            )
        }
        return aus
    }

    // Toechter je Land, das groesste zuerst (dann nach Kuerzel); Toechter ohne Land stehen als letzte Gruppe mit leerem Kuerzel
    class Gruppe(val a2: String, val toechter: List<Tochter>)

    fun nachLand(toechter: List<Tochter>): List<Gruppe> {
        val je = toechter.groupBy { it.a2.uppercase() }
        return je.entries.map { (a2, l) -> Gruppe(a2, l.sortedBy { it.name.lowercase() }) }
            .sortedWith(compareBy<Gruppe> { it.a2.isEmpty() }.thenByDescending { it.toechter.size }.thenBy { it.a2 })
    }

    fun laender(toechter: List<Tochter>): Int = toechter.map { it.a2.uppercase() }.filter { it.isNotEmpty() }.distinct().size

    // ------------------------------------------------------------ Segmente

    // anteil: Bruchteil des Umsatzes (0 bis 1)
    class Segment(val name: String, val anteil: Double)

    // Segmente aus dem Jahresbericht (Name und Anteil an der Summe der Segmente): nur Posten mit Anteil, der groesste zuerst
    fun segmente(posten: List<Pair<String, Double>>, hoechstens: Int = 8): List<Segment> =
        posten.filter { it.first.isNotBlank() && it.second > 0.0 }.sortedByDescending { it.second }.take(hoechstens)
            .map { Segment(it.first.trim(), it.second.coerceAtMost(1.0)) }

    // ------------------------------------------------------------ Ergebnis

    // quellen: Quellen, deren Angaben in den Daten stehen (GLEIF, WIKIDATA, SEC); geprueft: alle abgefragten Quellen
    @Serializable
    class Daten(
        val abgerufen: Long = 0L,
        // Sitzland (Alpha-2), leer unbekannt
        val land: String = "",
        val mutter: String = "",
        val leitung: List<Person> = emptyList(),
        val toechter: List<Tochter> = emptyList(),
        val quellen: List<String> = emptyList(),
        val geprueft: List<String> = emptyList(),
    ) {
        val leer: Boolean get() = leitung.isEmpty() && toechter.isEmpty() && mutter.isBlank()
    }

    // Kernzeile zugeklappt, Teile in der Sprache: Rechtsform, Toechter mit Laendern, CEO
    fun kern(d: Daten, deutsch: Boolean): List<String> {
        val o = organe(d.land)
        val teile = ArrayList<String>()
        val form = (if (o.modell == Modell.ZWEISTUFIG) "zwei" else "ein") + (if (o.ueblich) "" else "Meist")
        teile += KonzernTexte.text(deutsch, "kern.$form")
        if (d.toechter.isNotEmpty()) {
            val n = d.toechter.size.toString()
            val l = laender(d.toechter)
            teile += when {
                d.toechter.size == 1 -> KonzernTexte.text(deutsch, "kern.toechter1")
                l == 0 -> KonzernTexte.text(deutsch, "kern.toechterOhneLand", listOf(n))
                l == 1 -> KonzernTexte.text(deutsch, "kern.toechterLand1", listOf(n))
                else -> KonzernTexte.text(deutsch, "kern.toechterLaender", listOf(n, l.toString()))
            }
        }
        val chef = ceo(d.leitung)
        val vorsitz = d.leitung.firstOrNull { Rolle.VORSITZ in it.rollen }
        if (chef != null) teile += KonzernTexte.text(deutsch, "kern.ceo", listOf(chef.name))
        else if (vorsitz != null) teile += KonzernTexte.text(deutsch, "kern.vorsitz", listOf(vorsitz.name))
        return teile
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    fun schreiben(d: Daten): String = json.encodeToString(Daten.serializer(), d)

    fun lesen(text: String): Daten? = runCatching { json.decodeFromString(Daten.serializer(), text) }.getOrNull()
}
