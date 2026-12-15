package app.tryfolio.market

import app.tryfolio.engine.Runde9a
import app.tryfolio.engine.findAllSparsam

// Erstmeldungen neuer Insider (Form 3), Beteiligungen einer Firma an anderen Firmen (Schedule 13D und 13G, in denen die Firma selbst
// meldet) und die juengsten Kaeufer einer Aktie [0.88]. Reines Lesen und Ordnen; geholt wird in AppState.secFormenLaden mit den
// uebrigen Meldungen des Emittenten.
// Form 3 meldet, wer neu Director, Officer oder Eigner ueber 10 % ist: das Dokument steht in der Liste data.sec.gov/submissions des
// Emittenten, je Meldung ein XML mit den Wertpapieren, die der Insider beim Eintritt haelt.
object SecErst {
    // Erstmeldungen, die als neu gelten (Tage seit der Meldung).
    const val NEU_TAGE = 180

    // Hoechstens so viele Form-3-Dokumente je Abruf (neueste zuerst, Zeitraum ein Jahr).
    const val DOKUMENTE_JE_ABRUF = 12

    // Zeitfenster der Zusammenfassung der Kaeufer.
    const val KAEUFER_TAGE = 90

    private fun feld(xml: String, name: String): String =
        Regex("<$name>\\s*(?:<value>)?\\s*([^<]*?)\\s*(?:</value>)?\\s*(?:<footnoteId[^>]*/>\\s*)*</$name>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim().orEmpty()

    private fun ja(s: String) = s == "1" || s.equals("true", true)

    private fun zahl(s: String) = s.replace(",", "").trim().toDoubleOrNull() ?: 0.0

    // Je meldender Person ein Eintrag. eingang: Tag der Meldung (JJJJ-MM-TT), sonst der Tag des Ereignisses im Dokument.
    // Das Dokument nennt die Wertpapiere im Block nonDerivativeHolding; gezaehlt werden nur direkt gehaltene Stuecke (Kennzeichen D).
    fun form3(xml: String, accession: String, eingang: String): List<SecFormen.Erst> {
        if (feld(xml, "documentType") != "3") return emptyList()
        val tag = eingang.ifBlank { feld(xml, "periodOfReport") }
        val stueck = Regex("<nonDerivativeHolding>(.*?)</nonDerivativeHolding>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(xml).sumOf { m ->
            val b = m.groupValues[1]
            if (feld(b, "directOrIndirectOwnership") == "I") 0.0 else zahl(feld(b, "sharesOwnedFollowingTransaction"))
        }
        return Regex("<reportingOwner>(.*?)</reportingOwner>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(xml).mapNotNull { m ->
            val b = m.groupValues[1]
            val roh = InsiderQuellen.entitaeten(feld(b, "rptOwnerName")).trim()
            if (roh.isBlank()) return@mapNotNull null
            val titel = InsiderQuellen.entitaeten(feld(b, "officerTitle")).trim()
            // Eigner ueber 10 % ohne Amt und "Other" (etwa Gruppenmitglied) bleiben N
            val rolle = SecInsider.rolle(ja(feld(b, "isDirector")), ja(feld(b, "isOfficer")), titel)
            val firma = Runde9a.istGesellschaft(roh)
            SecFormen.Erst(accession, if (firma) roh else SecInsider.anzeigeName(roh), feld(b, "rptOwnerCik").trimStart('0'), rolle, titel, tag, stueck, firma)
        }.toList()
    }

    // Schluessel einer Person fuer den Vergleich zwischen Form 3 und Form 4: Woerter in Kleinbuchstaben, sortiert, ohne Zusaetze und
    // Satzzeichen (die beiden Formulare nennen Namen in verschiedener Schreibweise und Reihenfolge).
    fun personSchluessel(name: String): String =
        name.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").split(' ').filter { it.isNotEmpty() && it !in ZUSAETZE }.sorted().joinToString(" ")

    private val ZUSAETZE = setOf("jr", "sr", "ii", "iii", "iv", "md", "phd")

    // Erstmeldungen seit dem Tag ab (JJJJ-MM-TT), je Person die juengste, neueste zuerst.
    fun neue(stand: SecFormen.Stand?, ab: String): List<SecFormen.Erst> =
        stand?.erst.orEmpty().filter { it.tag >= ab }.sortedByDescending { it.tag }.distinctBy { personSchluessel(it.p) }

    // Tag, ab dem eine Erstmeldung als neu gilt.
    fun neuAb(heute: java.time.LocalDate): String = heute.minusDays(NEU_TAGE.toLong()).toString()

    // Die Erstmeldung einer Person zu einem Geschaeft aus Form 4; null ohne Erstmeldung im Zeitraum. Die Meldung des Geschaefts liegt
    // nicht vor dem Tag der Erstmeldung (ein Insider kauft nach seinem Eintritt).
    fun zuPerson(stand: SecFormen.Stand?, person: String, ab: String): SecFormen.Erst? {
        val s = personSchluessel(person)
        if (s.isEmpty()) return null
        return stand?.erst.orEmpty().filter { it.tag >= ab && !it.firma && personSchluessel(it.p) == s }.maxByOrNull { it.tag }
    }

    // ------------------------------------------------------------ Beteiligungen einer Firma

    // Beteiligung der Firma an einem anderen Emittenten laut ihrer eigenen Meldung (13D aktiv, 13G passiv).
    data class Beteiligung(
        val emittent: String, val emittentCik: String, val anteil: Double, val stueck: Double, val aktiv: Boolean, val gemeldet: String, val accession: String,
    )

    // Meldungen, in denen die Firma selbst als Melderin steht (der Name des Melders ist der Firmenname) und ein anderer Emittent genannt
    // ist; je Emittent die juengste, mit Anteil ueber 0, groesste Beteiligung zuerst.
    fun beteiligungen(stand: SecFormen.Stand?, firma: String, eigeneCik: String): List<Beteiligung> {
        val eigen = eigeneCik.trimStart('0')
        return stand?.halter.orEmpty()
            .filter { it.emittentCik.isNotBlank() && it.emittentCik != "-" && it.emittentCik != eigen && Runde9a.istEigeneFirma(it.name, firma) }
            .groupBy { it.emittentCik }
            .mapNotNull { (_, l) -> l.maxWithOrNull(compareBy<SecFormen.Halter> { it.gemeldet }.thenBy { it.tag }.thenBy { it.a }) }
            .filter { it.anteil > 0.0 }
            .map { Beteiligung(it.emittent, it.emittentCik, it.anteil, it.n, it.aktiv, it.gemeldet.ifBlank { it.tag }, it.a) }
            .sortedByDescending { it.anteil }
    }

    // ------------------------------------------------------------ Wer kauft gerade

    class Kaeufer(val name: String, val wert: Double)

    class Aktiv(val name: String, val anteil: Double, val tag: String)

    // insider: Personen mit Kauf an der Boerse in den letzten Tagen (groesster Betrag zuerst); aktiv: Melder einer Schedule 13D in
    // denselben Tagen (ein Aktivist, der einsteigt oder aufstockt); beide neueste zuerst nach Betrag oder Anteil.
    class Zusammenfassung(val insider: List<Kaeufer>, val aktiv: List<Aktiv>, val summe: Double) {
        val leer: Boolean get() = insider.isEmpty() && aktiv.isEmpty()
    }

    // Kaeufe nach Meldetag (sonst Tag des Geschaefts) ab dem Tag ab (JJJJ-MM-TT). Verkaeufe und Kaeufe ohne Betrag zaehlen nicht;
    // Nahestehende Privatpersonen stehen ohne Namen (anzeigeName). Die Firma selbst meldet in Form 4 nicht als Kaeufer ihrer Aktien,
    // 13D-Melder, die die Firma selbst sind, fallen weg.
    fun kaeufer(geschaefte: List<SecInsider.Geschaeft>, halter: List<SecFormen.Halter>, firma: String, ab: String): Zusammenfassung {
        val insider = geschaefte.filter { it.kauf && it.wert > 0.0 && it.f.ifBlank { it.d } >= ab }
            .groupBy { it.p.trim().lowercase() }
            .map { (_, g) -> Kaeufer(g.first().p, g.sumOf { it.wert }) }
            .sortedByDescending { it.wert }
        val aktiv = halter.filter { it.aktiv && it.anteil > 0.0 && it.gemeldet.ifBlank { it.tag } >= ab && (firma.isBlank() || !Runde9a.istEigeneFirma(it.name, firma)) }
            .groupBy { it.name.lowercase().replace(Regex("[^a-z0-9]"), "") }
            .mapNotNull { (_, l) -> l.maxWithOrNull(compareBy<SecFormen.Halter> { it.gemeldet }.thenBy { it.a }) }
            .map { Aktiv(it.name, it.anteil, it.gemeldet.ifBlank { it.tag }) }
            .sortedByDescending { it.anteil }
        return Zusammenfassung(insider, aktiv, insider.sumOf { it.wert })
    }
}
