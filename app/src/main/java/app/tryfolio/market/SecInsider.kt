package app.tryfolio.market

import app.tryfolio.engine.InsiderTrend
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import app.tryfolio.engine.findAllSparsam

// Insidergeschaefte an US-Boersen (seit 5.6): Meldungen nach Form 4 bei der SEC. Officers, Directors und Aktionaere
// ueber 10 % melden Kaeufe und Verkaeufe von Aktien ihres Unternehmens. Gezaehlt werden nur Kaeufe (P) und Verkaeufe (S)
// an der Boerse; je Meldung und Richtung zusammengefasst.
// Die App holt die Meldungen auf dem Geraet (Tagesverzeichnisse und die Liste je Emittent) und speichert sie nur dort. Das
// geht nur, wenn unter Zugaenge eine Kontaktadresse fuer die SEC eingetragen ist: die SEC liefert ihr Archiv nur an Abrufe
// mit Kontaktangabe in der Kennung.
object SecInsider {
    const val QUELLE = "U.S. Securities and Exchange Commission (EDGAR, Form 4)"

    @Serializable
    data class Geschaeft(
        // Kennung der Meldung (Accession Number).
        val a: String,
        // Boersenkuerzel und Name des Emittenten, CIK.
        val k: String,
        val e: String,
        val c: String = "",
        // Meldende Person, Rolle (S Spitze, F Fuehrung, A Aufsicht/Director, N 10 %-Aktionaer oder anderes), Titel.
        val p: String,
        val r: String = "N",
        val t: String = "",
        // Kauf (true) oder Verkauf.
        val kauf: Boolean,
        // Tag des Geschaefts und der Meldung, JJJJ-MM-TT.
        val d: String,
        val f: String = "",
        // Stueck, Durchschnittspreis und Wert in US-Dollar, Bestand danach.
        val n: Double = 0.0,
        val preis: Double = 0.0,
        val wert: Double = 0.0,
        val nach: Double? = null,
        // Verkauf aus einem vorab festgelegten Plan (Rule 10b5-1).
        val plan: Boolean = false,
        // Stueck nur aus direkt gehaltenen Zeilen (seit 5.94); null bei aelteren Staenden ohne diese Angabe.
        val nd: Double? = null,
        // Ausuebungspreis je Aktie einer Option, die am selben Tag ausgeuebt (Code M) und verkauft wurde (seit 0.79); null ohne
        // Ausuebung am Tag des Verkaufs oder bei Zuteilungen ohne Preis. Nur bei Verkaeufen.
        val ap: Double? = null,
        // Kennung einer nahestehenden Privatperson (gesalzen, siehe Nahestehend); dann steht in p der Platzhalter.
        val pk: String = "",
    ) {
        // Schluessel der Person fuer Zaehlung und Gruppierung: der Name, bei Nahestehenden Platzhalter mit Kennung.
        val person: String get() = Nahestehend.person(p, pk)

        // Name fuer die Anzeige, bei Nahestehenden die Rolle ohne Namen.
        val anzeigeName: String get() = Nahestehend.anzeige(p, e)

        private val nDirekt: Double get() = nd ?: n

        // Betrag jenseits von SecInsider.BETRAG_MAX
        val unplausibel: Boolean get() = wert > BETRAG_MAX

        // Anteil am eigenen direkten Bestand (siehe InsiderTrend.Geschaeft.anteil); null ohne Bestandsangabe.
        val anteil: Double?
            get() {
                val b = nach ?: return null
                val m = nDirekt
                if (m <= 0) return null
                return if (kauf) (if (b > 0) (m / b).coerceAtMost(1.0) else null) else m / (b + m)
            }

        // Bestand vor dem Geschaeft, aus Bestand danach und Stueckzahl.
        val vor: Double? get() = nach?.let { if (kauf) (it - nDirekt).coerceAtLeast(0.0) else it + nDirekt }

        val rolle: InsiderTrend.Rolle
            get() = when (r) {
                "S" -> InsiderTrend.Rolle.SPITZE
                "F" -> InsiderTrend.Rolle.FUEHRUNG
                "A" -> InsiderTrend.Rolle.AUFSICHT
                else -> InsiderTrend.Rolle.NAHE
            }
    }

    @Serializable
    data class Datei(
        val stand: String = "",
        val quelle: String = QUELLE,
        val geschaefte: List<Geschaeft> = emptyList(),
        val abgerufen: Long = 0L,
        // Spanne ohne Daten zwischen mitgeliefertem Stand und nachgeholtem Zeitraum (JJJJ-MM-TT), leer ohne Luecke.
        val lueckeVon: String = "",
        val lueckeBis: String = "",
        // Je Kuerzel der Stand der Meldungen dieses Werts (seit 0.79), wenn die App sie einzeln geholt hat (SEC-Liste des Emittenten oder Nasdaq).
        val standJe: Map<String, Nq> = emptyMap(),
        // Geladene Quartalsdatensaetze der SEC ("2026q3"), je Quartal nur einmal.
        val quartale: List<String> = emptyList(),
        // Zeitpunkt (ms), zu dem die Liste der Quartalsdateien zuletzt gelesen wurde.
        val quartalPruefung: Long = 0L,
        // Tag der Tagesverzeichnisse, an dem das Auffuellen nach dem Quartalsende steht (JJJJ-MM-TT), und wie viele seiner Meldungen
        // schon gelesen sind; leer ohne offenen Tag.
        val tagCursor: String = "",
        val tagPos: Int = 0,
        // Beginn des Zeitraums, den die erste Ladung der Quartale noch holt (JJJJ-MM-TT); leer, wenn nichts offen ist. Nur im Speicher.
        val nachholVon: String = "",
    ) {
        fun luecke(): app.tryfolio.engine.Luecke.Spanne? = app.tryfolio.engine.Luecke.Spanne(lueckeVon, lueckeBis).takeIf { !it.leer }

        // Stand und Luecke, die fuer ein Kuerzel gelten: Hat die App die Meldungen dieses Werts einzeln geholt, reichen die Daten dieses
        // Werts bis zu deren Stand, und die Luecke des Gesamtstands ist fuer ihn geschlossen (ausser die Antwort war gekuerzt).
        fun standFuer(symbol: String): Pair<String, app.tryfolio.engine.Luecke.Spanne?> {
            val q = standJe[symbol.trim().uppercase()] ?: return stand to luecke()
            if (q.stand <= stand) return stand to luecke()
            val l = app.tryfolio.engine.Luecke.Spanne(q.lueckeVon, q.lueckeBis).takeIf { !it.leer }
            return q.stand to l
        }
    }

    // Einzelabruf fuer ein Kuerzel: Tag (JJJJ-MM-TT) und, wenn die Antwort nicht bis zum Stand zurueckreichte, die Luecke.
    @Serializable
    data class Nq(val stand: String = "", val lueckeVon: String = "", val lueckeBis: String = "")

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    // Staende ohne Kennzeichen "namen" (aeltere gespeicherte) tragen die Namen noch wie die SEC
    // ("Musk Elon"): beim Lesen einmal in die Anzeigeform. Geschriebene Staende tragen das Kennzeichen.
    private const val NAMEN = "namen"

    // Ohne Zwischenbaum lesen und schreiben: Ein gespeicherter Stand hat zehntausende Meldungen (mehrere MB). Als JsonElement-Baum
    // belegt sie ein Mehrfaches davon im Speicher und sprengte auf Geraeten mit 192 MB Heap den Speicher; typisiert gelesen
    // bleiben nur die Meldungen selbst. Das Kennzeichen steht als letztes Feld (schreiben haengt es an).
    private fun gekennzeichnet(text: String): Boolean = text.takeLast(64).contains("\"$NAMEN\":1")

    fun lesen(text: String): Datei? = runCatching {
        val d = json.decodeFromString(Datei.serializer(), text)
        if (gekennzeichnet(text)) d else d.copy(geschaefte = d.geschaefte.map { it.copy(p = anzeigeName(it.p)) })
    }.getOrNull()

    // Wie lesen(text), aber ohne die ganze Datei als Text zu halten: Die Meldungen werden einzeln aus den Bytes geschnitten und
    // je fuer sich gelesen; der Rest der Datei (Stand, Luecke ...) steht in einem kleinen Text ohne die Liste. Spitzenbedarf an
    // Speicher: die Bytes und die gelesenen Meldungen. Dasselbe Ergebnis wie lesen(bytes.decodeToString()).
    fun lesen(bytes: ByteArray): Datei? = runCatching {
        val marke = "\"geschaefte\":[".encodeToByteArray()
        var von = -1
        for (k in 0..bytes.size - marke.size) {
            if (marke.indices.all { bytes[k + it] == marke[it] }) { von = k; break }
        }
        if (von < 0) return@runCatching lesen(bytes.decodeToString())
        val liste = ArrayList<Geschaeft>()
        var i = von + marke.size
        var tiefe = 0
        var start = 0
        var imText = false
        var maskiert = false
        while (i < bytes.size) {
            val b = bytes[i].toInt().toChar()
            if (imText) {
                if (maskiert) maskiert = false else if (b == '\\') maskiert = true else if (b == '"') imText = false
            } else when (b) {
                '"' -> imText = true
                '{' -> { if (tiefe == 0) start = i; tiefe++ }
                '}' -> { tiefe--; if (tiefe == 0) liste += json.decodeFromString(Geschaeft.serializer(), bytes.decodeToString(start, i + 1)) }
                ']' -> if (tiefe == 0) break
            }
            i++
        }
        val rest = bytes.decodeToString(0, von + marke.size) + "]" + bytes.decodeToString(minOf(i + 1, bytes.size), bytes.size)
        val d = json.decodeFromString(Datei.serializer(), rest).copy(geschaefte = liste)
        if (gekennzeichnet(bytes.decodeToString(maxOf(0, bytes.size - 64), bytes.size))) d else d.copy(geschaefte = d.geschaefte.map { it.copy(p = anzeigeName(it.p)) })
    }.getOrNull()

    fun schreiben(d: Datei): String = schreibenBytes(d).decodeToString()

    // Wie schreiben(d), aber ohne einen Text der ganzen Datei: Jede Meldung wird einzeln kodiert und in ein Feld genau passender
    // Groesse kopiert. Spitzenbedarf: die kodierten Meldungen und die fertigen Bytes, statt eines Textpuffers vom Mehrfachen der Datei.
    fun schreibenBytes(d: Datei): ByteArray {
        val kopf = json.encodeToString(Datei.serializer(), d.copy(geschaefte = emptyList())).trim().removePrefix("{").removeSuffix("}")
        val anfang = "{\"geschaefte\":[".encodeToByteArray()
        val ende = ("]" + (if (kopf.isEmpty()) "" else ",$kopf") + ",\"$NAMEN\":1}").encodeToByteArray()
        val teile = ArrayList<ByteArray>(d.geschaefte.size)
        var groesse = anfang.size + ende.size + maxOf(0, d.geschaefte.size - 1)
        for (g in d.geschaefte) json.encodeToString(Geschaeft.serializer(), g).encodeToByteArray().also { teile += it; groesse += it.size }
        val aus = ByteArray(groesse)
        anfang.copyInto(aus, 0)
        var o = anfang.size
        for ((i, t) in teile.withIndex()) {
            if (i > 0) aus[o++] = ','.code.toByte()
            t.copyInto(aus, o)
            o += t.size
        }
        ende.copyInto(aus, o)
        return aus
    }

    // Rolle aus den Angaben der Meldung: CEO, CFO, President, Chair zur Spitze, andere Officers, Directors, sonst nahe.
    // Vizepraesidenten und Stellvertreter zaehlen nicht zur Spitze (17 CFR 240.16a-1(f) trennt sie vom President).
    private val CEO_CFO = Regex("chief executive|\\bceo\\b|chief financial|\\bcfo\\b|principal executive|principal financial")
    private val VIZE = Regex("\\bvice\\b|\\bvp\\b|\\bsvp\\b|\\bevp\\b|deputy|assistant|co-president")
    private val PRAESIDENT = Regex("\\bpresident\\b|\\bchair(man|woman|person)?\\b")

    fun rolle(director: Boolean, officer: Boolean, titel: String): String {
        val t = titel.lowercase()
        val spitze = CEO_CFO.containsMatchIn(t) || (!VIZE.containsMatchIn(t) && PRAESIDENT.containsMatchIn(t))
        return when {
            (officer || director) && spitze -> "S"
            officer -> "F"
            director -> "A"
            else -> "N"
        }
    }

    // ------------------------------------------------------------ Form 4 (XML) lesen

    private fun wert(xml: String, tag: String): String =
        Regex("<$tag>\\s*(?:<value>)?\\s*([^<]*?)\\s*(?:</value>)?\\s*(?:<footnoteId[^>]*/>\\s*)*</$tag>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim().orEmpty()

    private fun ja(s: String) = s == "1" || s.equals("true", true)

    // [0.88 Welle 1] Meldungen vor April 2023 haben das Kaestchen "aff10b5One" nicht; dort nennen die Fussnoten den Plan ("pursuant to a Rule
    // 10b5-1 trading plan"). Der Rueckfall gilt nur, wenn das Element fehlt: ein ausdruecklich leeres Kaestchen (0, false) bleibt massgeblich.
    // Eine Fussnote, die den Plan verneint ("not pursuant to ... 10b5-1"), zaehlt nicht.
    private val PLAN_TEXT = Regex("(?i)\\b10b5-1\\b")
    private val PLAN_NEIN = Regex("(?i)\\b(?:not|no|without)\\b[^.]{0,60}\\b10b5-1\\b")

    internal fun planInFussnote(xml: String): Boolean {
        if (Regex("<aff10b5One>").containsMatchIn(xml)) return false
        return Regex("<footnote\\b[^>]*>(.*?)</footnote>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(xml).any { f ->
            val t = f.groupValues[1]
            PLAN_TEXT.containsMatchIn(t) && !PLAN_NEIN.containsMatchIn(t)
        }
    }

    private val FIRMA = Regex(
        "\\b(INC|LLC|L\\.?L\\.?C|L\\.?P|LTD|LIMITED|CORP|CORPORATION|CO|COMPANY|TRUST|FUND|PARTNERS|PARTNERSHIP|HOLDINGS?|CAPITAL|GROUP|" +
            "MANAGEMENT|ADVISORS?|ADVISERS?|BANK|PLC|S\\.?A|AG|N\\.?V|GMBH|FOUNDATION|ASSOCIATES|INVESTMENTS?|ESTATE|VENTURES|SECURITIES|FAMILY)\\b\\.?",
        RegexOption.IGNORE_CASE,
    )
    private val ZUSATZ = setOf("JR", "JR.", "SR", "SR.", "II", "III", "IV")

    // Form 4 nennt Personen "Nachname Vorname Mitte" ("Musk Elon"): angezeigt wird "Vorname Mitte Nachname", Zusaetze wie Jr.
    // bleiben am Ende; Grossschreibung wird zu grossen Anfangsbuchstaben. Firmen und einzelne Woerter bleiben, wie sie sind.
    fun anzeigeName(roh: String): String {
        val t = roh.trim()
        if (t.isEmpty() || FIRMA.containsMatchIn(t) || t.any { it.isDigit() || it == '&' || it == '/' }) return t
        val teile = (if (',' in t) t.split(',', limit = 2).let { (n, v) -> listOf(n.trim()) + v.trim().split(' ') } else t.split(' '))
            .filter { it.isNotBlank() }
        if (teile.size < 2) return t
        val zusatz = teile.drop(1).filter { it.uppercase() in ZUSATZ }
        val vor = teile.drop(1).filter { it.uppercase() !in ZUSATZ }
        if (vor.isEmpty()) return t
        return app.tryfolio.engine.Runde8bLogik.personName((vor + teile.first() + zusatz).joinToString(" "))
    }

    private fun text(s: String) = s.replace("&amp;", "&").replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").trim()

    internal data class Zeile(val kauf: Boolean, val tag: String, val stueck: Double, val preis: Double, val nach: Double?, val direkt: Boolean)

    // Angaben eines Meldenden: Beziehungen zum Emittenten, Titel, Text zu "Other" und Name in der Anzeigeform.
    internal class Melder(
        val director: Boolean, val officer: Boolean, val zehnProzent: Boolean, val andere: Boolean,
        val titel: String, val andererText: String, val name: String,
    )

    private val VERWANDT = Regex(
        "\\b(spouse|wife|husband|son|daughter|father|mother|brother|sister|sibling|child|children|parent|relative|in-law|family member|immediate family|" +
            "grandson|granddaughter|grandfather|grandmother|stepson|stepdaughter|stepfather|stepmother)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Nahestehende Privatperson: meldet nur unter "Other" (weder Director noch Officer noch 10 %-Aktionaer), hat einen Namen
    // einer natuerlichen Person (keine Gesellschaft), und der Text zur Beziehung nennt eine Verwandtschaft.
    internal fun nahestehend(m: Melder): Boolean =
        m.andere && !m.director && !m.officer && !m.zehnProzent && Nahestehend.natuerlichName(m.name) && VERWANDT.containsMatchIn(m.andererText)

    // Kaeufe und Verkaeufe einer Meldung, je Richtung zusammengefasst. Bei mehreren Meldenden zaehlt die Person mit der hoechsten
    // Rolle, Name und Titel kommen von ihr; eine nahestehende Privatperson steht nur mit Platzhalter und gesalzener Kennung da.
    // ausuebung: je Tag Stueck und Summe aus Stueck mal Ausuebungspreis der Optionen (Code M); leer ohne Angabe.
    internal fun gruppieren(
        accession: String, eingang: String, symbol: String, name: String, cik: String, melder: List<Melder>, plan: Boolean,
        zeilen: List<Zeile>, ausuebung: Map<String, Pair<Double, Double>> = emptyMap(),
    ): List<Geschaeft> {
        if (melder.isEmpty() || zeilen.isEmpty()) return emptyList()
        val rollen = melder.map { rolle(it.director, it.officer, it.titel) }
        val r = listOf("S", "F", "A", "N").first { it in rollen }
        val erster = melder[rollen.indexOf(r)]
        val nahe = r == "N" && nahestehend(erster)
        val person = if (nahe) Nahestehend.PLATZHALTER else erster.name
        val pk = if (nahe) Nahestehend.schluessel(erster.name, cik.ifBlank { name }) else ""
        val titel = if (nahe) "" else erster.titel
        return zeilen.groupBy { it.kauf }.map { (kauf, g) ->
            val n = g.sumOf { it.stueck }
            val w = g.sumOf { it.stueck * it.preis }
            val direkt = g.filter { it.direkt }
            Geschaeft(
                a = accession, k = symbol, e = name, c = cik, p = person, r = r, t = titel, kauf = kauf,
                d = g.maxOf { it.tag }, f = eingang, n = n, preis = if (n > 0) w / n else 0.0, wert = w,
                nach = direkt.lastOrNull { it.nach != null }?.nach, plan = plan && !kauf, nd = direkt.sumOf { it.stueck },
                ap = if (kauf) null else ausuebung[g.maxOf { it.tag }]?.let { (st, sum) -> if (st > 0) sum / st else null },
                pk = pk,
            )
        }
    }

    // Kaeufe und Verkaeufe einer Form-4-Meldung, je Richtung zusammengefasst; leer bei anderen Geschaeften.
    fun form4(xml: String, accession: String, eingang: String = ""): List<Geschaeft> {
        if (!xml.contains("<ownershipDocument")) return emptyList()
        val symbol = text(wert(xml, "issuerTradingSymbol")).uppercase()
        if (symbol.isBlank() || symbol == "NONE") return emptyList()
        val name = text(wert(xml, "issuerName"))
        val cik = wert(xml, "issuerCik").trimStart('0')
        val eigner = Regex("<reportingOwner>.*?</reportingOwner>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(xml).map { it.value }.toList()
        if (eigner.isEmpty()) return emptyList()
        val melder = eigner.map {
            Melder(
                ja(wert(it, "isDirector")), ja(wert(it, "isOfficer")), ja(wert(it, "isTenPercentOwner")), ja(wert(it, "isOther")),
                text(wert(it, "officerTitle")), text(wert(it, "otherText")), anzeigeName(text(wert(it, "rptOwnerName"))),
            )
        }
        val plan = ja(wert(xml, "aff10b5One")) || planInFussnote(xml)
        val zeilen = Regex("<nonDerivativeTransaction>.*?</nonDerivativeTransaction>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(xml).mapNotNull { m ->
            val g = m.value
            val code = wert(g, "transactionCode")
            if (code != "P" && code != "S") return@mapNotNull null
            val stueck = wert(g, "transactionShares").toDoubleOrNull() ?: return@mapNotNull null
            val preis = wert(g, "transactionPricePerShare").toDoubleOrNull() ?: 0.0
            // D direkt, I indirekt (etwa ueber einen Trust); jede Zeile hat ihren eigenen Bestand danach
            val direkt = wert(g, "directOrIndirectOwnership") != "I"
            Zeile(code == "P", wert(g, "transactionDate").take(10), stueck, preis, wert(g, "sharesOwnedFollowingTransaction").toDoubleOrNull(), direkt)
        }.toList()
        // Ausuebungen von Optionen (Code M) je Tag mit dem Ausuebungspreis, gewichtet nach Stueck
        val ausuebung = HashMap<String, Pair<Double, Double>>()
        Regex("<derivativeTransaction>.*?</derivativeTransaction>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(xml).forEach { m ->
            val g = m.value
            if (wert(g, "transactionCode") != "M") return@forEach
            val stueck = wert(g, "transactionShares").toDoubleOrNull() ?: return@forEach
            val preis = wert(g, "conversionOrExercisePrice").toDoubleOrNull()?.takeIf { it > 0 } ?: return@forEach
            val tag = wert(g, "transactionDate").take(10)
            val alt = ausuebung[tag] ?: (0.0 to 0.0)
            ausuebung[tag] = (alt.first + stueck) to (alt.second + stueck * preis)
        }
        return gruppieren(accession, eingang, symbol, name, cik, melder, plan, zeilen, ausuebung)
    }

    // ------------------------------------------------------------ Auswertung

    // Neue und bekannte Meldungen vereinen (je Meldung und Richtung eine Zeile), nur ab abTag, neueste zuerst.
    fun vereinen(alt: List<Geschaeft>, neu: List<Geschaeft>, abTag: String): List<Geschaeft> {
        val m = LinkedHashMap<String, Geschaeft>()
        (alt + neu).forEach { m[it.a + "|" + it.kauf] = it }
        return bereinigen(m.values.filter { it.d >= abTag }.sortedWith(compareByDescending<Geschaeft> { it.d }.thenByDescending { it.f }.thenByDescending { it.a }))
    }

    // Zwei Fehler der Meldungen selbst ausgleichen:
    // 1. Im Feld fuer den Preis je Aktie steht der Gesamterloes (Preis ueber 10.000 Dollar, geteilt durch die Stueckzahl
    //    ein ueblicher Kurs): der Wert ist dann der gemeldete Betrag, nicht Stueck mal Betrag.
    // 2. Dasselbe Geschaeft von mehreren gemeinsam Meldenden (gleicher Wert, Tag, Richtung, Stueck, Preis, Bestand danach):
    //    es zaehlt einmal; es bleibt die Meldung der Person mit Amt, sonst die erste.
    internal fun bereinigen(liste: List<Geschaeft>): List<Geschaeft> {
        // Zeilen der Nasdaq (Kennung nq-) weichen einer Meldung der SEC zu derselben Person, demselben Tag und derselben Richtung
        fun person(g: Geschaeft) = Triple(g.k + "|" + NasdaqInsider.personSchluessel(g.p), g.d, g.kauf)
        val sec = liste.filter { !it.a.startsWith(NasdaqInsider.KENNUNG) }.mapTo(HashSet()) { person(it) }
        val ohneDoppelte = liste.filter { !it.a.startsWith(NasdaqInsider.KENNUNG) || person(it) !in sec }
        val gerade = ohneDoppelte.map { g ->
            if (g.preis > 10_000.0 && g.n > 0.0 && g.preis / g.n < 1_000.0 && !g.k.startsWith("BRK")) g.copy(wert = g.preis, preis = g.preis / g.n) else g
        }
        fun schluessel(g: Geschaeft) = listOf(g.k, g.d, g.kauf, g.n, g.preis, g.nach).joinToString("|")
        val gruppen = gerade.filter { it.wert > 0 && it.nach != null }.groupBy(::schluessel).filterValues { v -> v.size > 1 && v.map { it.person.trim().lowercase() }.distinct().size > 1 }
        if (gruppen.isEmpty()) return gerade
        val bleibt = gruppen.mapValues { (_, v) -> v.firstOrNull { it.r != "N" } ?: v.first() }
        return gerade.filter { g -> if (g.wert > 0 && g.nach != null) bleibt[schluessel(g)]?.let { it === g } ?: true else true }
    }

    // [0.81] Betrag einer einzelnen Meldung, ab dem er nicht mehr glaubhaft ist (Stueckzahl oder Preis falsch eingetragen, etwa Stueck mal
    // Gesamtbetrag): Eine Meldung mit mehr als diesem Wert oder mit mehr als dem Marktwert der Firma zaehlt in keiner Summe, keiner Rangliste
    // und keinem Trend und steht als Angabe der Meldung ohne Summe da. Verkaeufe und Kaeufe gleich behandelt.
    const val BETRAG_MAX = 5_000_000_000.0

    // Rollen der Leitung: Spitze, Fuehrung, Aufsicht
    val LEITUNG: Set<String> = setOf("S", "F", "A")

    fun unplausibel(wert: Double, marktwert: Double?): Boolean =
        wert > BETRAG_MAX || (marktwert != null && marktwert > 0 && wert > marktwert)

    fun trend(liste: List<Geschaeft>, abTag: String): InsiderTrend.Ergebnis? =
        InsiderTrend.auswerten(liste.filter { it.wert > 0 && !it.unplausibel }.map { InsiderTrend.Geschaeft(it.person, it.rolle, it.kauf, it.wert, it.d, it.plan, it.anteil) }, abTag)

    // Bestand einer Person nach ihrer letzten Meldung: Stueck (nur direkt gehalten) und Wert zum Kurs kurs.
    data class Bestand(val person: String, val rolle: String, val titel: String, val stueck: Double, val tag: String)

    // Je Person der Bestand nach dem juengsten Geschaeft mit Bestandsangabe, groesste zuerst.
    fun bestaende(liste: List<Geschaeft>): List<Bestand> =
        liste.filter { it.nach != null }.groupBy { it.person.trim().lowercase() }.mapNotNull { (_, g) ->
            val j = g.maxWithOrNull(compareBy<Geschaeft> { it.d }.thenBy { it.f }.thenBy { it.a }) ?: return@mapNotNull null
            Bestand(j.anzeigeName, j.r, j.t, j.nach ?: 0.0, j.d)
        }.filter { it.stueck > 0 }.sortedByDescending { it.stueck }

    data class Firma(val kuerzel: String, val name: String, val kaeufe: Double, val verkaeufe: Double, val anzahlKaeufe: Int, val anzahlVerkaeufe: Int) {
        val netto: Double get() = kaeufe - verkaeufe
    }

    // Je Firma ab abTag, staerkste Nettokaeufe zuerst.
    // nurLeitung: nur Vorstand, Fuehrungskraefte und Aufsicht (Rolle S, F, A). Grossaktionaere und Fonds (Rolle N, etwa ein
    // Konzern, der ueber Wochen Millionen Aktien zukauft) gehoeren nicht in eine Rangliste der Fuehrung: ihre Summen sind
    // keine Kaeufe von Insidern im Sinne der Liste.
    fun firmen(liste: List<Geschaeft>, abTag: String, nurLeitung: Boolean = false): List<Firma> =
        liste.filter { it.d >= abTag && it.wert > 0 && !it.unplausibel && (!nurLeitung || it.r in LEITUNG) }.groupBy { it.k }.map { (k, g) ->
            Firma(k, g.first().e, g.filter { it.kauf }.sumOf { it.wert }, g.filter { !it.kauf }.sumOf { it.wert }, g.count { it.kauf }, g.count { !it.kauf })
        }.sortedByDescending { it.netto }

    // Ist die Adresse die von der App erzeugte Zufallsadresse (zwoelf Zeichen an example.org)? Dann hat die Person keine eigene eingetragen.
    fun istZufallsKontakt(kontakt: String): Boolean = Regex("^[a-z0-9]{12}@example\\.org$").matches(kontakt.trim())

    // Ersatzweg, wenn die SEC das Tagesverzeichnis nicht liefert (403): die Liste der Meldungen je Emittent bei data.sec.gov
    // (submissions/CIK<cik>.json). Gelesen werden hoechstens ERSATZ_CIKS Emittenten, der geoeffnete Wert zuerst, dann Depot und
    // Merkliste, dann die uebrigen mit Kaeufen.
    const val ERSATZ_CIKS = 40

    fun ersatzReihenfolge(symbolCik: String?, eigene: Set<String>, gesucht: Set<String>, max: Int = ERSATZ_CIKS): List<String> =
        (listOfNotNull(symbolCik?.trimStart('0')) + eigene.map { it.trimStart('0') }.sorted() + gesucht.map { it.trimStart('0') }.sorted())
            .filter { it.isNotBlank() }.distinct().take(max)

    // Form-4-Meldungen (nur Formular "4", keine 4/A) aus der Liste eines Emittenten (submissions): Accession Numbers mit Eingangstag
    // ab ab (JJJJ-MM-TT), in der Reihenfolge der Liste (neueste zuerst), hoechstens max.
    fun form4Nummern(submissions: String, ab: String, max: Int = 10): List<String> {
        val r = runCatching {
            val filings = (Json.parseToJsonElement(submissions) as? kotlinx.serialization.json.JsonObject)?.get("filings") as? kotlinx.serialization.json.JsonObject
            filings?.get("recent") as? kotlinx.serialization.json.JsonObject
        }.getOrNull() ?: return emptyList()
        fun spalte(n: String) = (r[n] as? kotlinx.serialization.json.JsonArray)?.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty() }.orEmpty()
        val formen = spalte("form")
        val nummern = spalte("accessionNumber")
        val tage = spalte("filingDate")
        return formen.indices.filter { formen[it] == "4" && (tage.getOrNull(it) ?: "") >= ab }.mapNotNull { nummern.getOrNull(it)?.takeIf { n -> n.isNotBlank() } }.take(max)
    }

    // Kontaktangabe ohne Bezug zu einer Person: zwoelf Zufallszeichen an einer fuer Beispiele reservierten Domain. Wird
    // einmal je Installation erzeugt und vorbelegt, wenn der Nutzer keine eigene Adresse eintraegt.
    fun zufallsKontakt(): String = buildString { repeat(12) { append("abcdefghijklmnopqrstuvwxyz0123456789".random()) } } + "@example.org"

    // Kennung fuer die SEC: App, Fassung und die eingetragene Kontaktadresse. Ohne Adresse null (dann kein Abruf).
    fun kennung(kontakt: String): String? = Browserkennung.secKennung(kontakt)

    // Tagesverzeichnis der SEC mit allen Meldungen eines Tages nach Formular (form.JJJJMMTT.idx im Quartalsordner).
    // Die robots.txt der SEC erlaubt /Archives, sperrt aber /cgi-bin.
    fun tagesIndex(tag: java.time.LocalDate): String =
        "https://www.sec.gov/Archives/edgar/daily-index/${tag.year}/QTR${(tag.monthValue - 1) / 3 + 1}/form." +
            tag.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + ".idx"

    // Die letzten n Handelstage bis heute, neueste zuerst; Wochenenden und Feiertage der US-Boersen fallen weg.
    fun letzteHandelstage(heute: java.time.LocalDate, n: Int = 3): List<java.time.LocalDate> =
        generateSequence(heute) { it.minusDays(1) }.take(maxOf(15, n * 2 + 7)).filter { app.tryfolio.engine.WeitereQuellen.usHandelstag(it) }.take(n).toList()

    // Form-4-Eintraege eines Tagesverzeichnisses: Accession Number und CIK aus dem Dateinamen, ohne 4/A und andere
    // Formulare. Jede Meldung steht je Beteiligtem einmal im Verzeichnis, sie zaehlt nur einmal.
    fun tagesIndexLesen(idx: String): List<Pair<String, String>> {
        val datei = Regex("edgar/data/(\\d+)/(\\d{10}-\\d{2}-\\d{6})\\.txt")
        return idx.lineSequence().filter { it.startsWith("4 ") }
            .mapNotNull { z -> datei.find(z)?.let { it.groupValues[2] to it.groupValues[1] } }
            .distinctBy { it.first }.toList()
    }

    // Hoechstens so viele Meldungen laedt ein Abruf nach (je Meldung zwei Abrufe mit Pause).
    const val ABRUF_BUDGET = 150

    // Emittenten (CIK), deren neue Meldungen ein Tagesabruf liest: wer in den letzten 180 Tagen einen Kauf an der Boerse
    // hatte (Grundlage der Kaeufer-Listen und Cluster), dazu der geoeffnete Wert. Ein Tagesverzeichnis fuehrt rund 1.700
    // Form-4-Zeilen; alle zu lesen waere weder noetig noch moeglich.
    fun gesuchteCiks(liste: List<Geschaeft>, symbol: String?, heute: String): Set<String> {
        val ab = runCatching { java.time.LocalDate.parse(heute).minusDays(180).toString() }.getOrDefault("")
        return liste.filter { it.c.isNotBlank() && ((it.kauf && it.d >= ab) || (symbol != null && it.k.equals(symbol, true))) }.mapTo(HashSet()) { it.c.trimStart('0') }
    }

    // Tageweises Vorruecken: Tage von alt nach neu, je Tag die Meldungen der gesuchten Emittenten, die noch fehlen. Ein Tag
    // zaehlt als erfasst, wenn alle seine gesuchten Meldungen in dieses Abrufbudget passen (der erste Tag immer, damit der Stand
    // vorrueckt). Danach endet das Vorruecken; der naechste Abruf macht dort weiter.
    class Vorlauf(private val budget: Int = ABRUF_BUDGET) {
        val abrufen = LinkedHashMap<String, String>()
        // Erster und letzter erfasster Tag (JJJJ-MM-TT), null ohne erfassten Tag
        var ab: String? = null
            private set
        var bis: String? = null
            private set

        // false, wenn der Tag nicht mehr ins Budget passt (Abruf endet davor)
        fun tag(tag: String, eintraege: List<Pair<String, String>>, gesucht: Set<String>, bekannt: Set<String>): Boolean {
            val noetig = eintraege.filter { (a, cik) -> cik.trimStart('0') in gesucht && a !in bekannt && a !in abrufen }
            if (abrufen.isNotEmpty() && abrufen.size + noetig.size > budget) return false
            noetig.forEach { (a, cik) -> abrufen[a] = cik }
            if (ab == null) ab = tag
            bis = tag
            return true
        }
    }

    // Archivadresse einer Meldung.
    fun archivAdresse(cik: String, accession: String, datei: String): String =
        "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${accession.replace("-", "")}/$datei"

    fun verzeichnisAdresse(cik: String, accession: String): String =
        "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${accession.replace("-", "")}/index.json"

    // Accession Number und CIK aus Links auf Meldungsseiten im Archiv.
    fun neuesteLesen(atom: String): List<Pair<String, String>> =
        Regex("/Archives/edgar/data/(\\d+)/\\d+/(\\d{10}-\\d{2}-\\d{6})-index\\.htm").findAllSparsam(atom)
            .map { it.groupValues[2] to it.groupValues[1] }.distinct().toList()

    // XML-Datei der Meldung im Verzeichnis (index.json): die erste .xml ausser der Gliederung.
    fun xmlDatei(indexJson: String): String? =
        Regex("\"name\"\\s*:\\s*\"([^\"]+\\.xml)\"").findAllSparsam(indexJson).map { it.groupValues[1] }.firstOrNull { !it.contains("index", true) }
}
