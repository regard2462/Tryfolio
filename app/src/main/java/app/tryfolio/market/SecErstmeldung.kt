package app.tryfolio.market

import app.tryfolio.engine.Runde9a
import app.tryfolio.engine.findAllSparingly

// Initial statements of new insiders (Form 3), holdings of a company in other companies (Schedule 13D and 13G in which the company
// itself reports) and the latest buyers of a stock [0.88]. Pure reading and ordering; fetched in AppState.loadSecForms with the
// other filings of the issuer.
// Form 3 reports who is newly a director, officer or owner of more than 10 %: the document is in the list data.sec.gov/submissions of the
// issuer, per filing one XML with the securities the insider holds on entry.
object SecErst {
    // Initial statements that count as new (days since the filing).
    const val NEU_TAGE = 180

    // At most this many Form 3 documents per fetch (newest first, period one year).
    const val DOKUMENTE_JE_ABRUF = 12

    // Time window of the summary of buyers.
    const val KAEUFER_TAGE = 90

    private fun fieldOf(xml: String, name: String): String =
        Regex("<$name>\\s*(?:<value>)?\\s*([^<]*?)\\s*(?:</value>)?\\s*(?:<footnoteId[^>]*/>\\s*)*</$name>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim().orEmpty()

    private fun ja(s: String) = s == "1" || s.equals("true", true)

    private fun numberFrom(s: String) = s.replace(",", "").trim().toDoubleOrNull() ?: 0.0

    // One entry per reporting person. eingang: day of the filing (YYYY-MM-DD), otherwise the day of the event in the document.
    // The document names the securities in the block nonDerivativeHolding; only directly held units are counted (marker D).
    fun parseForm3(xml: String, accession: String, eingang: String): List<SecFormen.Erst> {
        if (fieldOf(xml, "documentType") != "3") return emptyList()
        val tag = eingang.ifBlank { fieldOf(xml, "periodOfReport") }
        val stueck = Regex("<nonDerivativeHolding>(.*?)</nonDerivativeHolding>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(xml).sumOf { m ->
            val b = m.groupValues[1]
            if (fieldOf(b, "directOrIndirectOwnership") == "I") 0.0 else numberFrom(fieldOf(b, "sharesOwnedFollowingTransaction"))
        }
        return Regex("<reportingOwner>(.*?)</reportingOwner>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(xml).mapNotNull { m ->
            val b = m.groupValues[1]
            val roh = InsiderQuellen.entitiesOf(fieldOf(b, "rptOwnerName")).trim()
            if (roh.isBlank()) return@mapNotNull null
            val titel = InsiderQuellen.entitiesOf(fieldOf(b, "officerTitle")).trim()
            // Owners over 10 % without an office and "Other" (e.g. group member) remain N
            val rolle = SecInsider.roleOf(ja(fieldOf(b, "isDirector")), ja(fieldOf(b, "isOfficer")), titel)
            val firma = Runde9a.isCorporateEntity(roh)
            SecFormen.Erst(accession, if (firma) roh else SecInsider.displayNameOf(roh), fieldOf(b, "rptOwnerCik").trimStart('0'), rolle, titel, tag, stueck, firma)
        }.toList()
    }

    // Key of a person for comparing Form 3 and Form 4: words in lowercase, sorted, without additions and
    // punctuation (the two forms give names in different spelling and order).
    fun personKey(name: String): String =
        name.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").split(' ').filter { it.isNotEmpty() && it !in ZUSAETZE }.sorted().joinToString(" ")

    private val ZUSAETZE = setOf("jr", "sr", "ii", "iii", "iv", "md", "phd")

    // Initial statements since the day ab (YYYY-MM-DD), per person the latest, newest first.
    fun newEntries(stand: SecFormen.Stand?, ab: String): List<SecFormen.Erst> =
        stand?.erst.orEmpty().filter { it.tag >= ab }.sortedByDescending { it.tag }.distinctBy { personKey(it.p) }

    // Day from which an initial statement counts as new.
    fun newSinceDate(heute: java.time.LocalDate): String = heute.minusDays(NEU_TAGE.toLong()).toString()

    // The initial statement of a person for a transaction from Form 4; null without an initial statement in the period. The filing of the transaction
    // is not before the day of the initial statement (an insider buys after joining).
    fun firstFilingForPerson(stand: SecFormen.Stand?, person: String, ab: String): SecFormen.Erst? {
        val s = personKey(person)
        if (s.isEmpty()) return null
        return stand?.erst.orEmpty().filter { it.tag >= ab && !it.firma && personKey(it.p) == s }.maxByOrNull { it.tag }
    }

    // ------------------------------------------------------------ Holdings of a company

    // Holding of the company in another issuer according to its own filing (13D active, 13G passive).
    data class Beteiligung(
        val emittent: String, val emittentCik: String, val anteil: Double, val stueck: Double, val aktiv: Boolean, val gemeldet: String, val accession: String,
    )

    // Filings in which the company itself is the filer (the name of the filer is the company name) and another issuer is
    // named; per issuer the latest, with a share above 0, largest holding first.
    fun shareholdingLinks(stand: SecFormen.Stand?, firma: String, eigeneCik: String): List<Beteiligung> {
        val eigen = eigeneCik.trimStart('0')
        return stand?.halter.orEmpty()
            .filter { it.emittentCik.isNotBlank() && it.emittentCik != "-" && it.emittentCik != eigen && Runde9a.isOwnCompany(it.name, firma) }
            .groupBy { it.emittentCik }
            .mapNotNull { (_, l) -> l.maxWithOrNull(compareBy<SecFormen.Halter> { it.gemeldet }.thenBy { it.tag }.thenBy { it.a }) }
            .filter { it.anteil > 0.0 }
            .map { Beteiligung(it.emittent, it.emittentCik, it.anteil, it.n, it.aktiv, it.gemeldet.ifBlank { it.tag }, it.a) }
            .sortedByDescending { it.anteil }
    }

    // ------------------------------------------------------------ Who is buying right now

    class Kaeufer(val name: String, val wert: Double)

    class Aktiv(val name: String, val anteil: Double, val tag: String)

    // insider: persons with a purchase on the exchange in the last days (largest amount first); aktiv: filers of a Schedule 13D in
    // the same days (an activist getting in or adding); both newest first by amount or share.
    class Zusammenfassung(val insider: List<Kaeufer>, val aktiv: List<Aktiv>, val summe: Double) {
        val leer: Boolean get() = insider.isEmpty() && aktiv.isEmpty()
    }

    // Purchases by filing day (otherwise day of the transaction) from the day ab (YYYY-MM-DD). Sales and purchases without amount do not count;
    // closely associated private individuals appear without names (anzeigeName). The company itself does not report in Form 4 as a buyer of its shares,
    // 13D filers that are the company itself are dropped.
    fun topBuyers(geschaefte: List<SecInsider.Geschaeft>, halter: List<SecFormen.Halter>, firma: String, ab: String): Zusammenfassung {
        val insider = geschaefte.filter { it.kauf && it.wert > 0.0 && it.f.ifBlank { it.d } >= ab }
            .groupBy { it.p.trim().lowercase() }
            .map { (_, g) -> Kaeufer(g.first().p, g.sumOf { it.wert }) }
            .sortedByDescending { it.wert }
        val aktiv = halter.filter { it.aktiv && it.anteil > 0.0 && it.gemeldet.ifBlank { it.tag } >= ab && (firma.isBlank() || !Runde9a.isOwnCompany(it.name, firma)) }
            .groupBy { it.name.lowercase().replace(Regex("[^a-z0-9]"), "") }
            .mapNotNull { (_, l) -> l.maxWithOrNull(compareBy<SecFormen.Halter> { it.gemeldet }.thenBy { it.a }) }
            .map { Aktiv(it.name, it.anteil, it.gemeldet.ifBlank { it.tag }) }
            .sortedByDescending { it.anteil }
        return Zusammenfassung(insider, aktiv, insider.sumOf { it.wert })
    }
}
