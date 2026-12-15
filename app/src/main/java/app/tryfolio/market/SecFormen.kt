package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparsam

// Weitere Meldungen bei der SEC (seit 5.91): Form 144 kuendigt den Verkauf von Aktien aus Beteiligungen der Fuehrung
// oder grosser Aktionaere an (meist kurz vor dem Verkauf), Schedule 13D und 13G melden Anteile ab 5 %. 13D heisst:
// der Halter will Einfluss nehmen (Aktivist), 13G: er haelt die Aktien nur als Anlage. Beide gibt es seit dem
// 18.12.2024 als XML. Abgerufen wird wie bei Form 4 nur mit Kontaktadresse unter Zugaenge, je geoeffneter Aktie.
object SecFormen {
    @Serializable
    data class Verkauf(
        // Kennung der Meldung, Person, Beziehung zum Emittenten.
        val a: String,
        val p: String,
        val rolle: String = "",
        // Stueck, geschaetzter Marktwert in Dollar, geplanter Tag und Tag der Meldung (JJJJ-MM-TT).
        val n: Double = 0.0,
        val wert: Double = 0.0,
        val tag: String = "",
        val gemeldet: String = "",
        val klasse: String = "",
    )

    @Serializable
    data class Halter(
        val a: String,
        val name: String,
        // Anteil in Prozent und Stueck laut Meldung.
        val anteil: Double = 0.0,
        val n: Double = 0.0,
        // 13D (aktiv) oder 13G (passiv), Aenderungsmeldung, Tag des Ereignisses und der Meldung.
        val aktiv: Boolean = false,
        val aenderung: Boolean = false,
        val tag: String = "",
        val gemeldet: String = "",
        // Seit 0.88: Firma, an der die Meldung die Anteile ausweist (Name und CIK des Emittenten laut Meldung). Bei der Meldung einer
        // Firma ueber eine andere ist das die Beteiligung (Nvidia an CoreWeave).
        val emittent: String = "",
        val emittentCik: String = "",
        // Seit 0.88 (Welle 1): Absicht des Halters laut Item 4 einer Schedule 13D (AKTIVISTISCH, UEBERNAHME, PASSIV; "-" ohne lesbare Aussage,
        // leer bei 13G und bei Staenden vor Welle 1) und ein kurzer Satz daraus.
        val absicht: String = "",
        val absichtText: String = "",
    )

    // Erstmeldung eines Insiders nach Form 3 (seit 0.88): wer wann als Director, Officer oder Eigner ueber 10 % neu gemeldet wurde.
    // rolle: S Spitze, F Fuehrung, A Aufsicht, N 10-Prozent-Eigner oder anderes (wie SecInsider.Geschaeft.r); firma: Melder ist eine
    // Gesellschaft; n: Stueck laut Meldung (direkt gehalten), 0 ohne Wertpapiere.
    @Serializable
    data class Erst(
        val a: String,
        val p: String,
        val cik: String = "",
        val rolle: String = "N",
        val titel: String = "",
        val tag: String = "",
        val n: Double = 0.0,
        val firma: Boolean = false,
    )

    @Serializable
    data class NpxEintrag(
        val accession: String,
        val form: String,
        val eingang: String,
        val berichtsDatum: String = "",
        val datei: String = "",
        val link: String = "",
    )

    @Serializable
    data class NpxUebersicht(
        val cik: String = "",
        val anzahl: Int = 0,
        val letztesDatum: String = "",
        val letzterLink: String = "",
        val eintraege: List<NpxEintrag> = emptyList(),
    )

    @Serializable
    data class Stand(
        val abgerufen: Long = 0L,
        val verkaeufe: List<Verkauf> = emptyList(),
        val halter: List<Halter> = emptyList(),
        val gelesen: List<String> = emptyList(),
        val npx: NpxUebersicht? = null,
        val erst: List<Erst> = emptyList(),
    )

    @Serializable
    data class Datei(val werte: Map<String, Stand> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    fun lesen(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun schreiben(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // ------------------------------------------------------------ Liste der Meldungen eines Emittenten

    fun submissionsAdresse(cik: String) = "https://data.sec.gov/submissions/CIK" + cik.trimStart('0').padStart(10, '0') + ".json"

    // Zuordnung Kuerzel zu CIK fuer Werte ohne Form-4-Meldung im Stand.
    const val KUERZEL = "https://www.sec.gov/files/company_tickers.json"

    // [0.90] Kuerzel, deren Firma bei der SEC eine neue Holding hat: das Kuerzel fuehrt dort zur Holding mit kurzer Geschichte, die Zahlen davor stehen unter der
    // Vorgaengerin. Exxon: XOM gehoert in der Kuerzelliste seit 2026 zu ExxonMobil Holdings Corp (CIK 2115436, nur die jungen Berichte), Exxon Mobil Corp (CIK 34088)
    // hat die Berichte seit 2007. Ohne die Vorgaengerin gab es fuer Exxon keine SEC-Reihe, und die Baender nahmen die vier Jahre aus Yahoo ("seit 2023").
    // Weitere Faelle (Holding-Gruendungen nach Paragraph 251(g)) tragen sich hier ein, wenn die Kuerzelliste ihre Holding fuehrt.
    val VORGAENGER: Map<String, List<String>> = mapOf("XOM" to listOf("34088"))

    fun cikAusKuerzeln(text: String, symbol: String): String? =
        Regex("\"cik_str\":\\s*(\\d+),\\s*\"ticker\":\\s*\"${Regex.escape(symbol.uppercase().replace('-', '.'))}\"").find(text)?.groupValues?.get(1)
            ?: Regex("\"cik_str\":\\s*(\\d+),\\s*\"ticker\":\\s*\"${Regex.escape(symbol.uppercase())}\"").find(text)?.groupValues?.get(1)

    data class Eintrag(val accession: String, val form: String, val eingang: String, val datei: String)

    // Form 144 und Schedule 13D/13G im XML-Format aus der Liste data.sec.gov/submissions; die Hauptdatei steht dort
    // mit Darstellungsordner („xslF144X01/primary_doc.xml“), das XML selbst ohne.
    fun eintraege(text: String): List<Eintrag> = runCatching {
        val r = json.parseToJsonElement(text).jsonObject["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return emptyList()
        fun spalte(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = spalte("form"); val nummern = spalte("accessionNumber"); val tage = spalte("filingDate"); val dateien = spalte("primaryDocument")
        formen.indices.mapNotNull { i ->
            val f = formen[i]
            if (f != "144" && f != "144/A" && f != "3" && !f.startsWith("SCHEDULE 13D") && !f.startsWith("SCHEDULE 13G")) return@mapNotNull null
            val d = dateien.getOrNull(i).orEmpty().substringAfterLast('/')
            if (!d.endsWith(".xml", true)) return@mapNotNull null
            Eintrag(nummern.getOrNull(i) ?: return@mapNotNull null, f, tage.getOrNull(i).orEmpty(), d)
        }
    }.getOrDefault(emptyList())

    // Prueft, ob eine SEC-Formularbezeichnung ein Form N-PX (Fonds-Abstimmungsverhalten / Proxy Voting) ist.
    fun istNpxForm(form: String): Boolean {
        val f = form.trim().uppercase()
        return f == "N-PX" || f.startsWith("N-PX/") || f.startsWith("N-PX-")
    }

    // Direkter SEC-EDGAR-Archivlink zu einem N-PX-Filing.
    fun npxLink(cik: String, accession: String, datei: String = ""): String {
        val cikKurz = cik.trim().trimStart('0').ifEmpty { return "" }
        val accClean = accession.trim()
        val accOhne = accClean.replace("-", "")
        if (accOhne.isEmpty()) return ""
        val sauber = datei.trim().substringAfterLast('/')
        return if (sauber.isNotEmpty()) {
            "https://www.sec.gov/Archives/edgar/data/$cikKurz/$accOhne/$sauber"
        } else {
            "https://www.sec.gov/Archives/edgar/data/$cikKurz/$accOhne/$accClean-index.htm"
        }
    }

    // Wertet Form N-PX (Proxy Voting Filings von Fonds, ETFs und Gesellschaften) aus data.sec.gov/submissions JSON aus.
    fun npxAusSubmissions(text: String, cik: String = ""): NpxUebersicht? = runCatching {
        val root = json.parseToJsonElement(text).jsonObject
        val effCik = cik.trim().ifEmpty { root["cik"]?.jsonPrimitive?.contentOrNull.orEmpty().trim() }
        val r = root["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return null
        fun spalte(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = spalte("form")
        val nummern = spalte("accessionNumber")
        val tage = spalte("filingDate")
        val berichte = spalte("reportDate")
        val dateien = spalte("primaryDocument")

        val treffer = formen.indices.mapNotNull { i ->
            val f = formen[i].trim()
            if (!istNpxForm(f)) return@mapNotNull null
            val acc = nummern.getOrNull(i)?.trim().orEmpty()
            if (acc.isEmpty()) return@mapNotNull null
            val datum = tage.getOrNull(i)?.trim().orEmpty()
            val bericht = berichte.getOrNull(i)?.trim().orEmpty()
            val datei = dateien.getOrNull(i)?.trim().orEmpty().substringAfterLast('/')
            NpxEintrag(
                accession = acc,
                form = f,
                eingang = datum,
                berichtsDatum = bericht,
                datei = datei,
                link = npxLink(effCik, acc, datei),
            )
        }.sortedWith(compareByDescending<NpxEintrag> { it.eingang }.thenByDescending { it.accession })

        if (treffer.isEmpty()) return null
        val neueste = treffer.first()
        NpxUebersicht(
            cik = effCik.trimStart('0'),
            anzahl = treffer.size,
            letztesDatum = neueste.eingang,
            letzterLink = neueste.link,
            eintraege = treffer.take(10),
        )
    }.getOrNull()

    // ------------------------------------------------------------ XML lesen

    // Inhalt des ersten Elements mit diesem Namen, auch mit Namensraum-Vorsatz („ns1:issuerName“).
    private fun feld(xml: String, name: String): String =
        Regex("<(?:[A-Za-z0-9]+:)?$name(?:\\s[^>]*)?>\\s*([^<]*?)\\s*</(?:[A-Za-z0-9]+:)?$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)
            ?.let { InsiderQuellen.entitaeten(it).replace(Regex("\\s+"), " ").trim() }.orEmpty()

    private fun bloecke(xml: String, name: String): List<String> =
        Regex("<(?:[A-Za-z0-9]+:)?$name(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9]+:)?$name>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(xml).map { it.groupValues[1] }.toList()

    // Datum MM/TT/JJJJ oder JJJJ-MM-TT als JJJJ-MM-TT.
    fun tag(s: String): String {
        Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(s)?.let { return it.value }
        return Regex("(\\d{1,2})/(\\d{1,2})/(\\d{4})").find(s)?.destructured?.let { (m, d, j) -> "$j-${m.padStart(2, '0')}-${d.padStart(2, '0')}" }.orEmpty()
    }

    private fun zahl(s: String) = s.replace(",", "").replace("$", "").trim().toDoubleOrNull() ?: 0.0

    // Form 144: Person, fuer deren Konto verkauft wird, Beziehung, je Wertpapierklasse Stueck, Marktwert und
    // ungefaehrer Verkaufstag.
    fun form144(xml: String, accession: String, eingang: String = ""): List<Verkauf> {
        val person = feld(xml, "nameOfPersonForWhoseAccountTheSecuritiesAreToBeSold")
        if (person.isBlank()) return emptyList()
        val rolle = bloecke(xml, "relationshipToIssuer").map { InsiderQuellen.entitaeten(it).trim() }.filter { it.isNotBlank() }.distinct().joinToString(", ")
            .ifBlank { feld(xml, "relationshipsToIssuer") }
        val gemeldet = tag(feld(xml, "noticeDate")).ifBlank { eingang }
        return bloecke(xml, "securitiesInformation").mapNotNull { b ->
            val n = zahl(feld(b, "noOfUnitsSold"))
            if (n <= 0) return@mapNotNull null
            Verkauf(accession, person, rolle, n, zahl(feld(b, "aggregateMarketValue")), tag(feld(b, "approxSaleDate")), gemeldet, feld(b, "securitiesClassTitle"))
        }
    }

    // Schedule 13D/13G: je meldender Person Name, Anteil in Prozent und Stueck. Die Bloecke heissen je nach Formular
    // verschieden, deshalb wird ab jedem Namen bis zum naechsten gelesen.
    fun schedule13(xml: String, form: String, accession: String, eingang: String = ""): List<Halter> {
        val aktiv = form.contains("13D", true) || Regex("<(?:[A-Za-z0-9]+:)?submissionType>\\s*SCHEDULE 13D").containsMatchIn(xml)
        val aenderung = form.endsWith("/A") || Regex("<(?:[A-Za-z0-9]+:)?submissionType>[^<]*/A").containsMatchIn(xml) || feld(xml, "amendmentNo").isNotBlank()
        val tag = tag(feld(xml, "dateOfEvent").ifBlank { feld(xml, "eventDateRequiresFilingThisStatement") })
        // "-": Meldung ohne lesbare Angabe des Emittenten (unterscheidet sie von Staenden, die vor 0.88 gelesen wurden)
        val emittentCik = feld(xml, "issuerCik").ifBlank { feld(xml, "issuerCIK") }.trimStart('0').ifBlank { "-" }
        val emittent = feld(xml, "issuerName")
        val namen = Regex("<(?:[A-Za-z0-9]+:)?reportingPersonName>\\s*([^<]+?)\\s*</").findAllSparsam(xml).toList()
        val ab = if (aktiv) absicht(item4(xml)) else ("" to "")
        return namen.mapIndexedNotNull { i, m ->
            val ende = namen.getOrNull(i + 1)?.range?.first ?: xml.length
            val teil = xml.substring(m.range.first, ende)
            val anteil = listOf("classPercent", "percentOfClass", "percentOwned").firstNotNullOfOrNull { feld(teil, it).replace("%", "").trim().toDoubleOrNull() } ?: return@mapIndexedNotNull null
            val n = listOf("aggregateAmountOwned", "reportingPersonBeneficiallyOwnedAggregateNumberOfShares", "aggregateAmount").firstNotNullOfOrNull { feld(teil, it).takeIf { s -> s.isNotBlank() } }?.let { zahl(it) } ?: 0.0
            Halter(accession, InsiderQuellen.entitaeten(m.groupValues[1]).trim(), anteil, n, aktiv, aenderung, tag, eingang, emittent, emittentCik, ab.first, ab.second)
        }
    }

    // ------------------------------------------------------------ [0.88 Welle 1] Item 4 der Schedule 13D (Absicht des Halters)

    // Text des Items 4 aus dem XML der Meldung ("item4", darin "transactionPurpose"); der Elementname ist nach der Beschreibung der SEC gewaehlt
    // und nicht an einer echten Datei geprueft, deshalb wird nur nach dem Namen des Elements gesucht und sein ganzer Text genommen.
    // Leer, wenn es das Element nicht gibt.
    fun item4(xml: String): String {
        val block = Regex("<(?:[A-Za-z0-9]+:)?item4(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9]+:)?item4>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)
            ?: Regex("<(?:[A-Za-z0-9]+:)?transactionPurpose(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9]+:)?transactionPurpose>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)
            ?: return ""
        return InsiderQuellen.entitaeten(block.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()
    }

    // Vorbehalte, die eine Aussage nur als Moeglichkeit zeigen (fast jede 13D enthaelt sie als Standardsatz)
    private val VORBEHALT = Regex("(?i)\\b(?:may|might|could|would|should|reserves?|reserved|from time to time|in the future|depending on|depends on|whether|potentially|possibly|possible)\\b")
    private val UEBERNAHME_MUSTER = Regex(
        "(?i)\\b(?:going|take)[- ]private\\b|\\bmerger agreement\\b|\\btender offer\\b|" +
            "\\b(?:proposal|offer|letter)\\b[^.]{0,120}\\b(?:acquire|acquisition|purchase|buy|merge|merger)\\b[^.]{0,80}\\b(?:all|remaining|outstanding|entire)\\b|" +
            "\\b(?:submitted|made|delivered|sent|proposed|received)\\b[^.]{0,100}\\b(?:proposal|offer)\\b[^.]{0,100}\\b(?:acquire|acquisition|merger|merge|purchase)\\b",
    )
    private val AKTIVISTISCH_MUSTER = Regex(
        "(?i)\\b(?:engaged|held|met|spoke|sent|delivered|submitted|nominat\\w+|requested|urged|demand\\w*|called (?:for|on|upon)|calls (?:for|on|upon)|" +
            "intends? to (?:nominate|propose|seek|engage|communicate|call|solicit)|plans? to (?:nominate|propose|seek|engage|communicate|call|solicit)|" +
            "will (?:nominate|propose|seek|engage|solicit))\\b[^.]{0,140}\\b(?:board|directors?|management|special meeting|proxy|proxies|strategic alternatives|nominees?|slate|" +
            "sale of the company|spin-?off|buybacks?|repurchases?|capital allocation|shareholders|stockholders)\\b|" +
            "\\b(?:cooperation|settlement|support|standstill) agreement\\b|\\bdissident\\b|\\bproxy (?:contest|fight|solicitation)\\b",
    )
    private val PASSIV_MUSTER = Regex("(?i)\\b(?:solely )?for investment purposes?\\b|\\bas an investment\\b|\\bno (?:present )?plans? or proposals?\\b")

    // Einstufung der Absicht aus dem Text von Item 4 und ein kurzer Satz daraus: AKTIVISTISCH, UEBERNAHME oder PASSIV nur aus festen
    // Aussagen (Saetze ohne Vorbehalt wie "may" oder "reserves the right"); Uebernahme vor aktivistisch vor passiv. Ohne Treffer ("-", "").
    // Der Satz ist ein ganzer Satz bis 240 Zeichen, ohne Kuerzung.
    fun absicht(item4: String): Pair<String, String> {
        if (item4.isBlank()) return "-" to ""
        val saetze = AchtK.saetze(item4, beiSemikolon = true).filter { it.length >= 20 }
        val fest = saetze.filter { !VORBEHALT.containsMatchIn(it) }
        fun satz(muster: Regex): String? = fest.filter { muster.containsMatchIn(it) }.let { l -> l.firstOrNull { it.length <= 240 } }
        val kein = fest.none { UEBERNAHME_MUSTER.containsMatchIn(it) || AKTIVISTISCH_MUSTER.containsMatchIn(it) }
        return when {
            fest.any { UEBERNAHME_MUSTER.containsMatchIn(it) } -> "UEBERNAHME" to satz(UEBERNAHME_MUSTER).orEmpty()
            fest.any { AKTIVISTISCH_MUSTER.containsMatchIn(it) } -> "AKTIVISTISCH" to satz(AKTIVISTISCH_MUSTER).orEmpty()
            kein && saetze.any { PASSIV_MUSTER.containsMatchIn(it) } -> "PASSIV" to (saetze.firstOrNull { PASSIV_MUSTER.containsMatchIn(it) && it.length <= 240 }.orEmpty())
            else -> "-" to ""
        }
    }

    // ------------------------------------------------------------ Auswertung

    // Angekuendigte Verkaeufe der letzten tage Tage, neueste zuerst.
    fun angekuendigt(s: Stand, abTag: String): List<Verkauf> =
        s.verkaeufe.filter { it.gemeldet >= abTag || it.tag >= abTag }.distinctBy { "${it.a}|${it.klasse}|${it.n}" }
            .sortedWith(compareByDescending<Verkauf> { it.gemeldet }.thenByDescending { it.tag })

    // Je Halter die juengste Meldung; Halter unter 5 % (nach einem Verkauf) bleiben mit ihrem letzten Stand drin,
    // groesste zuerst. Eine juengste Meldung mit 0 % (13G/A nach dem Ausstieg unter die Schwelle) zeigt keinen Halter mehr:
    // der Melder steht dann nicht in der Liste, auch nicht mit seiner aelteren Meldung.
    fun grossaktionaere(s: Stand): List<Halter> =
        s.halter.groupBy { it.name.lowercase().replace(Regex("[^a-z0-9]"), "") }
            .mapNotNull { (_, l) -> l.maxWithOrNull(compareBy<Halter> { it.gemeldet }.thenBy { it.tag }.thenBy { it.a }) }
            .filter { it.anteil > 0.0 }
            .sortedByDescending { it.anteil }
}
