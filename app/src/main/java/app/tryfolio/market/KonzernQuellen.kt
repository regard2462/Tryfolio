package app.tryfolio.market

import app.tryfolio.engine.Konzern
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Konzern und Leitung: reine Leser der Quellen. GLEIF (direkte Toechter, CC0), Wikidata (Leitung P169, P488, P3320, P1037 und
// Toechter P355, CC0) und die Meldungen der SEC (Form 4) fuer die Fuehrung von US-Werten. Die Abrufe stehen in KonzernLader.kt.
object KonzernQuellen {

    // ------------------------------------------------------------ GLEIF: direkte Toechter

    const val GLEIF_SEITE = 200

    // Hoechstens so viele Seiten je Abruf (200 Datensaetze je Seite)
    const val GLEIF_SEITEN = 8

    fun kinderAdresse(lei: String, seite: Int) = "${Gleif.BASIS}/lei-records/$lei/direct-children?page%5Bsize%5D=$GLEIF_SEITE&page%5Bnumber%5D=$seite"

    class Kind(val lei: String, val name: String, val a2: String)

    class Kinder(val liste: List<Kind>, val gesamt: Int, val letzteSeite: Int)

    private val json = Json { ignoreUnknownKeys = true }

    // Eine Seite der Liste direct-children: Kennung, lesbarer Name, Land der Rechtsordnung. Nur aktive Rechtstraeger. firma: Name
    // der Firma, dessen Schreibweise der Name uebernimmt ("RWE Investco" statt "Rwe Investco").
    fun kinderLesen(text: String, firma: String): Kinder? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val daten = o["data"] as? JsonArray ?: return null
        val liste = daten.mapNotNull { d ->
            val a = (d as? JsonObject)?.get("attributes")?.jsonObject ?: return@mapNotNull null
            val lei = a["lei"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val e = a["entity"]?.jsonObject ?: return@mapNotNull null
            val status = e["status"]?.jsonPrimitive?.contentOrNull
            if (status != null && status != "ACTIVE") return@mapNotNull null
            val roh = Gleif.anzeigeName(e) ?: return@mapNotNull null
            val land = e["legalAddress"]?.jsonObject?.get("country")?.jsonPrimitive?.contentOrNull?.uppercase()?.takeIf { it.length == 2 }.orEmpty()
            Kind(lei, NetzAuto.gleifName(roh, firma), land)
        }
        val p = o["meta"]?.jsonObject?.get("pagination")?.jsonObject
        Kinder(liste, p?.get("total")?.jsonPrimitive?.intOrNull ?: daten.size, p?.get("lastPage")?.jsonPrimitive?.intOrNull ?: 1)
    }.getOrNull()

    fun kinder(k: Kinder): List<Konzern.Tochter> = k.liste.map { Konzern.Tochter(it.name, it.a2, lei = it.lei) }

    // ------------------------------------------------------------ Wikidata

    class WdPerson(val id: String, val rolle: String, val seit: String)

    class WdTochter(val id: String, val anteil: Double?, val ticker: String?)

    private const val MAX_MITGLIEDER = 15
    private const val MAX_TOECHTER_WD = 80

    // Aktuelle Amtstraeger aus den Aussagen einer Firma: CEO (P169), Vorsitz (P488), Board-Mitglieder (P3320), Direktor (P1037).
    // Aussagen mit Endzeitpunkt gelten nicht mehr. seit ist das Jahr des Beginns, leer ohne Angabe.
    fun leitungLesen(claims: JsonObject?): List<WdPerson> {
        fun lies(prop: String, rolle: String): List<WdPerson> =
            app.tryfolio.market.FirmaGeschichte.aussagen(claims, prop).filter { it.ende == null && it.id != null }
                .distinctBy { it.id }.map { WdPerson(it.id!!, rolle, it.start?.take(4).orEmpty()) }
        return lies("P169", Konzern.Rolle.CEO) + lies("P488", Konzern.Rolle.VORSITZ) +
            lies("P3320", Konzern.Rolle.MITGLIED).take(MAX_MITGLIEDER) + lies("P1037", Konzern.Rolle.LEITUNG)
    }

    // Personen mit Namen: gleiche Kennung mit mehreren Rollen wird eine Person. namen: Beschriftungen (Kennung zu Name).
    fun personen(liste: List<WdPerson>, namen: Map<String, String>): List<Konzern.Person> =
        liste.groupBy { it.id }.mapNotNull { (id, l) ->
            val name = namen[id]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            // Das Jahr gehoert zur Rolle, die im Kasten steht: Vorsitz vor CEO vor Leitung vor Mitglied. Sonst stuende beim
            // Vorsitz das Jahr eines CEO-Amts, das die Pruefung gegen die SEC spaeter entfernt.
            val reihe = listOf(Konzern.Rolle.VORSITZ, Konzern.Rolle.CEO, Konzern.Rolle.LEITUNG, Konzern.Rolle.MITGLIED)
            val seit = l.minByOrNull { reihe.indexOf(it.rolle).let { i -> if (i < 0) reihe.size else i } }?.seit.orEmpty()
            Konzern.Person(name, id, l.map { it.rolle }.distinct(), seit = seit)
        }

    // Aktuelle Toechter (P355) mit Anteil (P1107, Bruchteil, hier in Prozent) und Kuerzel (P249 an der Aussage)
    fun toechterLesen(claims: JsonObject?): List<WdTochter> =
        app.tryfolio.market.FirmaGeschichte.aussagen(claims, "P355").filter { it.ende == null && it.id != null }.distinctBy { it.id }
            .take(MAX_TOECHTER_WD).map { a -> WdTochter(a.id!!, a.anteil?.takeIf { it > 0.0 && it <= 1.0 }?.let { it * 100.0 }, a.ticker?.takeIf { it.isNotBlank() }) }

    fun toechter(liste: List<WdTochter>, namen: Map<String, String>, land: Map<String, String>): List<Konzern.Tochter> =
        liste.mapNotNull { t ->
            val name = namen[t.id]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Konzern.Tochter(name, land[t.id].orEmpty(), t.anteil, t.ticker.orEmpty(), qid = t.id)
        }

    // ------------------------------------------------------------ SEC: Fuehrung aus den Meldungen (Form 4)

    // Fuehrung und Board eines US-Werts aus seinen Meldungen von Insidern: Name und Amtsbezeichnung der juengsten Meldung je Person.
    // Zeilen der Nasdaq tragen keine Amtsbezeichnung und zaehlen nicht. Rolle S (Spitze) und F (Fuehrung) sind Officers, A Directors.
    private val EINZELAMT = Regex("chief [a-z]+ officer")

    // Fuehrung deutscher Emittenten aus den Eigengeschaeften bei der BaFin: Personen der letzten 18 Monate vor der juengsten Meldung
    // des Werts (gleiche ISIN), Vorstand als Leitung, Aufsichtsrat als Mitglied, sonstige Fuehrungspersonen als Officer; nahestehende
    // Personen zaehlen nicht. Namen der BaFin (Nachname, Vorname) kommen mit Vorname zuerst.
    fun fuehrungAusBafin(geschaefte: List<Bafin.Geschaeft>, isin: String): List<Konzern.Person> {
        if (isin.isBlank()) return emptyList()
        fun tag(x: String) = runCatching { java.time.LocalDate.parse(x.take(10)) }.getOrNull()
        val eigene = geschaefte.filter { it.isin.equals(isin, true) && it.p.isNotBlank() }.sortedByDescending { it.d }
        val neuest = eigene.firstOrNull()?.d?.let { tag(it) } ?: return emptyList()
        val je = LinkedHashMap<String, Konzern.Person>()
        for (g in eigene) {
            val d = tag(g.d) ?: continue
            if (d.isBefore(neuest.minusMonths(18))) continue
            val rolle = when (app.tryfolio.engine.InsiderTrend.rolleBafin(g.r)) {
                app.tryfolio.engine.InsiderTrend.Rolle.SPITZE -> Konzern.Rolle.LEITUNG
                app.tryfolio.engine.InsiderTrend.Rolle.AUFSICHT -> Konzern.Rolle.MITGLIED
                app.tryfolio.engine.InsiderTrend.Rolle.FUEHRUNG -> Konzern.Rolle.OFFICER
                else -> continue
            }
            val roh = g.p.trim()
            val name = if (roh.count { it == ',' } == 1) roh.substringAfter(',').trim() + " " + roh.substringBefore(',').trim() else roh
            if (je.keys.any { Konzern.gleichePerson(it, name) }) continue
            je[name] = Konzern.Person(name, rollen = listOf(rolle), titel = g.r.take(80))
        }
        return je.values.toList()
    }

    fun fuehrungAusMeldungen(geschaefte: List<SecInsider.Geschaeft>, symbol: String): List<Konzern.Person> {
        val je = LinkedHashMap<String, Konzern.Person>()
        val aemter = HashSet<String>()
        val sortiert = geschaefte.sortedByDescending { it.d }
        // Wer seit mehr als 18 Monaten vor der juengsten Meldung des Werts nichts mehr gemeldet hat, ist meist ausgeschieden (Runde 13, 2019:
        // der fruehere CEO stand weiter im Board). Directors melden mindestens einmal im Jahr, wenn sie Aktien erhalten.
        val neuest = sortiert.firstOrNull { it.k.equals(symbol, true) && !it.a.startsWith(NasdaqInsider.KENNUNG) }?.d?.let { runCatching { java.time.LocalDate.parse(it.take(10)) }.getOrNull() }
        for (g in sortiert) {
            if (!g.k.equals(symbol, true) || g.a.startsWith(NasdaqInsider.KENNUNG) || g.p.isBlank()) continue
            if (neuest != null && runCatching { java.time.LocalDate.parse(g.d.take(10)).isBefore(neuest.minusMonths(18)) }.getOrDefault(false)) continue
            if (g.r != "S" && g.r != "F" && g.r != "A") continue
            val name = app.tryfolio.engine.InsiderAnzeige.person(g.p)
            val rollen = Konzern.rollenAusTitel(g.t, g.r == "A")
            if (rollen.isEmpty()) continue
            // Die juengste Meldung einer Person gilt, aeltere Aemter bleiben aussen vor
            if (je.keys.any { Konzern.gleichePerson(it, name) }) continue
            // Ein Amt mit einem Platz ("Chief Accounting Officer") hat einen Inhaber: die juengste Meldung gilt, der Vorgaenger entfaellt
            val einzelamt = EINZELAMT.find(g.t.lowercase())?.value?.takeIf { !g.t.lowercase().contains("co-") }
            if (einzelamt != null && !aemter.add(einzelamt)) continue
            je[name] = Konzern.Person(name, rollen = rollen, titel = g.t.take(80))
        }
        return je.values.toList()
    }

    // Wer nicht mehr zur Leitung gehoert: Personen mit Meldungen, deren juengste mehr als 18 Monate vor der juengsten Meldung des
    // Werts liegt (und die keine juengere Rolle haben), sowie Personen, deren Abgang eine Meldung 8-K Item 5.02 nennt und nach deren Tag
    // sie nichts mehr gemeldet haben. abgaenge: Name (Vorname zuerst) und Tag (JJJJ-MM-TT) aus den Abgangsmeldungen. Namen wie in fuehrungAusMeldungen
    // (Vorname zuerst); Wikidata fuehrt solche Personen oft ohne Enddatum weiter (Intel: Gelsinger stand weiter im Board).
    fun ausgeschiedene(geschaefte: List<SecInsider.Geschaeft>, symbol: String, abgaenge: List<Pair<String, String>> = emptyList()): List<String> {
        fun tag(x: String) = runCatching { java.time.LocalDate.parse(x.take(10)) }.getOrNull()
        val eigene = geschaefte.filter { it.k.equals(symbol, true) && !it.a.startsWith(NasdaqInsider.KENNUNG) && it.p.isNotBlank() }
        val neuest = eigene.maxOfOrNull { it.d }?.let { tag(it) }
        val aktiv = fuehrungAusMeldungen(geschaefte, symbol).map { it.name }
        // Letzte Meldung je Person (Vorname zuerst)
        val letzte = LinkedHashMap<String, java.time.LocalDate>()
        for (g in eigene) {
            if (g.r != "S" && g.r != "F" && g.r != "A") continue
            val d = tag(g.d) ?: continue
            val n = app.tryfolio.engine.InsiderAnzeige.person(g.p)
            val vorhanden = letzte.keys.firstOrNull { Konzern.gleichePerson(it, n) } ?: n
            if (letzte[vorhanden]?.isBefore(d) != false) letzte[vorhanden] = d
        }
        val aus = LinkedHashSet<String>()
        if (neuest != null) for ((n, d) in letzte) {
            if (d.isBefore(neuest.minusMonths(18)) && aktiv.none { Konzern.gleichePerson(it, n) }) aus += n
        }
        for ((n, t) in abgaenge) {
            val d = tag(t) ?: continue
            if (n.isBlank()) continue
            val zuletzt = letzte.entries.firstOrNull { Konzern.gleichePerson(it.key, n) }?.value
            if (zuletzt == null || !zuletzt.isAfter(d)) aus += n
        }
        return aus.toList()
    }
}
