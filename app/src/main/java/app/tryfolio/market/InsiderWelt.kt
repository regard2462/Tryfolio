package app.tryfolio.market

import app.tryfolio.market.EuInsider.Geschaeft
import app.tryfolio.market.InsiderQuellen.Netz
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparsam

// Insidergeschaefte ausserhalb Europas und der USA (seit 5.9). Die Schweiz (SIX Exchange Regulation) liefert alle
// Meldungen in einem Abruf und laeuft wie die europaeischen Register ueber EuInsider. Indien kommt aus der selbst
// geladenen Liste der BSE, Hongkong als Link (NUR_BROWSER); nichts davon liegt im Programm. Australien (ASX):
// Appendix 3Y liest die App aus selbst gespeicherten PDFs (RegisterImportWelt).
// Selbst heruntergeladene Listen (BSE, umgewandelte SEDI-Berichte) lassen sich importieren (RegisterImport).
object InsiderWelt {
    private fun JsonObject.s(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()

    // ------------------------------------------------------------ Schweiz (SIX Exchange Regulation)

    fun sixAdresse(von: String, bis: String, seite: Int) =
        "https://www.ser-ag.com/sheldon/management_transactions/v1/overview.json?pageSize=1000&pageNumber=$seite&sortAttribute=byDate" +
            "&fromDate=${von.replace("-", "")}&toDate=${bis.replace("-", "")}"

    const val SIX_SEITE = "https://www.ser-ag.com/en/resources/notifications-market-participants/management-transactions.html"

    // Doppelt kodiertes UTF-8 („AusÃ¼bung“) zurueckwandeln.
    private fun utf8(s: String): String =
        if (s.contains('Ã') || s.contains('Â')) runCatching { String(s.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) }.getOrDefault(s).takeIf { !it.contains(Char(0xFFFD)) } ?: s else s

    // Meldungen der SIX ohne Namen (Schweizer Meldungen sind anonym): Funktion, Kauf oder Verkauf, Menge, Betrag in CHF.
    // Korrigierte Meldungen fallen weg.
    fun sixLesen(text: String): Pair<Int, List<Geschaeft>> = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val liste = o["itemList"]?.jsonArray.orEmpty().map { it.jsonObject }
        val korrigiert = liste.map { it.s("correcteeId") }.filter { it.isNotEmpty() }.toSet()
        val aus = liste.filter { it.s("notificationId") !in korrigiert }.mapNotNull { m ->
            val isin = m.s("ISIN").ifBlank { return@mapNotNull null }
            val n = m.s("transactionSize").toDoubleOrNull() ?: return@mapNotNull null
            val bedingung = utf8(m.s("transactionConditions")).replace(Regex("\\s+"), " ").trim()
            val programm = Regex("(?i)ausübung|exercise|zuteilung|allocation|grant|vesting|plan|programm|programme|lohn|salary|compensation|vergütung|geschenk|gift|erbe|inherit|abschlag|discount|mitarbeiter|employee|rsu|psu|to cover|\\btax|steuer|net settlement|exersale|sperrfrist|restricted|bonus|tantieme|honorar").containsMatchIn(bedingung)
            val art = when (m.s("buySellIndicator")) { "1" -> if (programm) "S" else "K"; "2" -> if (programm) "S" else "V"; else -> "S" }
            val nahe = m.s("obligorRelatedPartyInd").isNotEmpty()
            val r = if (nahe) "N" else when (m.s("obligorFunctionCode")) { "1" -> "S"; "2" -> "A"; else -> "F" }
            val typ = m.s("securityTypeCode")
            val tag = m.s("transactionDate").let { if (it.length == 8) "${it.take(4)}-${it.substring(4, 6)}-${it.substring(6)}" else "" }
            Geschaeft(
                e = utf8(m.s("notificationSubmitter")), isin = isin, p = "", r = r, t = bedingung,
                i = if (typ == "6" || typ == "7") "Aktie" else utf8(m.s("securityDescription")).ifBlank { "Sonstiges" },
                art = art, d = tag, v = tag, n = n, preis = m.s("transactionAmountPerSecurityCHF").toDoubleOrNull() ?: 0.0,
                wert = m.s("transactionAmountCHF").toDoubleOrNull() ?: 0.0, w = "CHF", id = m.s("notificationId"), q = SIX_SEITE,
            )
        }
        (o["totalCount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0) to aus
    }.getOrDefault(0 to emptyList())

    suspend fun sixHolen(netz: Netz, von: String, bis: String): List<Geschaeft>? {
        val aus = mutableListOf<Geschaeft>()
        var seite = 0
        while (seite < 20) {
            val text = netz.text(sixAdresse(von, bis, seite), mapOf("Accept" to "application/json")) ?: return if (seite == 0) null else aus
            val (total, liste) = sixLesen(text)
            aus += liste
            seite++
            if (liste.isEmpty() || seite * 1000 >= total) break
        }
        return aus
    }

    // ------------------------------------------------------------ Indien (NSE)

    // Indien kommt aus der selbst geladenen Gesamtliste der BSE (RegisterImport); die Leser bleiben fuer
    // gespeicherte Meldungen.

    // Meldungen eines Symbols aus der Liste: Kennung und XBRL-Datei.
    fun nseListeLesen(text: String, symbol: String): List<Pair<String, String>> = runCatching {
        val e = Json.parseToJsonElement(text)
        val liste = runCatching { e.jsonArray }.getOrNull() ?: e.jsonObject["data"]?.jsonArray.orEmpty()
        liste.map { it.jsonObject }.filter { it.s("symbol").equals(symbol, true) }
            .mapNotNull { m -> m.s("xmlFileName").takeIf { it.startsWith("http") }?.let { m.s("appId").ifBlank { it } to it } }
    }.getOrDefault(emptyList())

    // Geschaefte einer XBRL-Meldung (Vorlage PIT der SEBI): je Abschnitt Person, Kategorie, Art, Menge, Wert, Datum.
    fun nseXmlLesen(xml: String, id: String): List<Geschaeft> {
        fun feld(name: String, ctx: String) = Regex("<[a-z-]+:$name contextRef=\"$ctx\"[^>]*>([^<]*)<").find(xml)?.groupValues?.get(1)?.let { InsiderQuellen.entitaeten(it).replace(Regex("\\s+"), " ").trim() }.orEmpty()
        val isin = feld("ISINCode", "MainI")
        val firma = feld("NameOfTheCompany", "MainI")
        val symbol = feld("Symbol", "MainI")
        val kontexte = Regex("contextRef=\"(Disclosure\\d+)\"").findAllSparsam(xml).map { it.groupValues[1] }.distinct().toList()
        return kontexte.mapNotNull { c ->
            val n = feld("SecuritiesAcquiredOrDisposedNumberOfSecurity", c).toDoubleOrNull() ?: return@mapNotNull null
            if (n <= 0) return@mapNotNull null
            val wert = feld("SecuritiesAcquiredOrDisposedValueOfSecurity", c).toDoubleOrNull() ?: 0.0
            val typ = feld("SecuritiesAcquiredOrDisposedTransactionType", c)
            val modus = feld("ModeOfAcquisitionOrDisposal", c)
            val markt = Regex("(?i)market (purchase|sale)|open market|on market").containsMatchIn(modus)
            val person = feld("NameOfThePerson", c)
            // Mitarbeiter- und Wohlfahrtstrusts kaufen fuer Mitarbeiterplaene, das ist keine Entscheidung der Fuehrung
            val planTrust = Regex("(?i)trust").containsMatchIn(person) && Regex("(?i)esop|esos|employee|welfare|benefit|stock option|incentive").containsMatchIn(person)
            val art = when {
                !markt || planTrust -> "S"
                typ.equals("Buy", true) || typ.equals("Acquisition", true) -> "K"
                typ.equals("Sell", true) || typ.equals("Disposal", true) -> "V"
                else -> "S"
            }
            val kategorie = feld("CategoryOfPerson", c)
            // Gruender mit Vorstandsamt („Promoter and Director“) und Schluesselpersonal zaehlen zur Spitze
            val r = when {
                Regex("(?i)\\bkmp\\b|key managerial|managing director|whole[- ]?time|\\bceo\\b|\\bcfo\\b").containsMatchIn(kategorie) -> "S"
                Regex("(?i)promoter").containsMatchIn(kategorie) && Regex("(?i)director").containsMatchIn(kategorie) -> "S"
                Regex("(?i)immediate relative|promoter").containsMatchIn(kategorie) -> "N"
                Regex("(?i)director").containsMatchIn(kategorie) -> "A"
                else -> "F"
            }
            val instrument = feld("TypeOfInstrument", c)
            Geschaeft(
                e = firma, isin = isin, p = person, r = r, t = kategorie,
                i = if (instrument.equals("Equity", true) || instrument.contains("Share", true)) "Aktie" else instrument,
                art = art, d = feld("DateOfAllotmentAdviceOrAcquisitionOfSharesOrSaleOfSharesSpecifyFromDate", c).take(10),
                v = feld("DateOfFiling", "MainI").take(10), n = n, preis = if (n > 0) wert / n else 0.0, wert = wert, w = "INR",
                o = feld("ExchangeOnWhichTheTradeWasExecuted", c), id = "$id/$c", q = "https://www.nseindia.com/get-quotes/equity?symbol=$symbol", c = symbol,
            )
        }
    }

    // ------------------------------------------------------------ Hongkong (HKEX, Disclosure of Interests)

    // Hongkong: die App verlinkt die Suche (NUR_BROWSER).

    private fun hkTag(iso: String) = iso.split('-').let { (j, m, t) -> "$t/$m/$j" }

    // Zeilen der Liste: Formularnummer, Name, Grundcode, Menge, Durchschnittspreis, Bestand, Anteil, Datum.
    fun hkListeLesen(html: String, isin: String, firma: String, code: String = ""): List<Geschaeft> {
        val aus = mutableListOf<Geschaeft>()
        for (zeile in Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAllSparsam(html)) {
            val zellen = Regex("<td[^>]*>(.*?)</td>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(zeile.groupValues[1])
                .map { InsiderQuellen.entitaeten(it.groupValues[1].replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim() }.toList()
            if (zellen.size < 8 || !Regex("^[A-Z]{2}\\d{8}[A-Z]\\d+").containsMatchIn(zellen[0])) continue
            val code = Regex("\\d{4}").find(zellen[2])?.value.orEmpty()
            val n = InsiderQuellen.zahl(zellen[3].substringBefore('(')) ?: continue
            val preis = InsiderQuellen.zahl(zellen[4].replace(Regex("[A-Za-z]"), "")) ?: 0.0
            // 1101 Kauf an der Boerse, 1201 Verkauf an der Boerse; alles andere (Zuteilung, Optionen, Schwellen) Sonstiges
            val art = when { code == "1101" && preis > 0 -> "K"; code == "1201" && preis > 0 -> "V"; else -> "S" }
            val waehrung = Regex("\\b(HKD|RMB|CNY|USD)\\b").find(zellen[4])?.value?.replace("RMB", "CNY") ?: "HKD"
            aus.add(Geschaeft(
                e = firma, isin = isin, p = zellen[1], r = if (zellen[0].startsWith("DA") || zellen[0].startsWith("CE")) "A" else "N",
                t = if (zellen[0].startsWith("DA") || zellen[0].startsWith("CE")) "Director" else "Substantial shareholder", i = "Aktie",
                art = art, d = InsiderQuellen.tag(zellen[7]), v = InsiderQuellen.tag(zellen[7]), n = n, preis = preis, wert = n * preis, w = waehrung,
                id = zellen[0], q = "https://di.hkex.com.hk/di/NSForm3A.aspx?fn=${zellen[0]}", c = code,
            ))
        }
        return aus
    }

    // ------------------------------------------------------------ Australien (ASX, Appendix 3Y)

    // Australien (ASX, Appendix 3Y): Lesen selbst gespeicherter PDFs (RegisterImportWelt)
    // Link zur Meldung (nur als Quellenangabe)
    fun asxPdf(schluessel: String) = "https://cdn-api.markitdigital.com/apiman-gateway/ASX/asx-research/1.0/file/$schluessel"

    data class AsxMeldung(val schluessel: String, val tag: String, val firma: String, val isin: String, val symbol: String = "")

    // Aktienzahl in einem Abschnitt: Zahl vor „Ordinary“, „Shares“, „Fully paid“ oder „FPO“, sonst die groesste Zahl
    // (Aufzaehlungen wie „1.“ sind kleiner als jede Menge).
    private fun aktien(text: String): Double {
        val mitEinheit = Regex("(\\d[\\d,]*)\\s*(?:fully paid\\s*)?(?:ordinary|shares|fpo\\b|ord\\b)", RegexOption.IGNORE_CASE).findAllSparsam(text)
            .mapNotNull { InsiderQuellen.zahl(it.groupValues[1]) }.toList()
        val zahlen = Regex("(?<![\\d.$])\\d{1,3}(?:,\\d{3})+(?![\\d.])|(?<![\\d.,$])\\d{2,}(?![\\d.,])").findAllSparsam(text)
            .mapNotNull { InsiderQuellen.zahl(it.value) }.toList()
        // Nummerierte Zeilen („1. 360,768 2. 13,267“, „(a) …“) sind mehrere Halter: zusammenzaehlen
        val nummeriert = Regex("(^|\\s)(\\d\\.|\\(?[a-hA-H]\\)|[A-H]\\.)\\s").findAllSparsam(text).count() >= 2
        return when {
            nummeriert && mitEinheit.size >= 2 -> mitEinheit.sum()
            nummeriert && zahlen.size >= 2 -> zahlen.sum()
            mitEinheit.isNotEmpty() -> mitEinheit.first()
            else -> zahlen.maxOrNull() ?: 0.0
        }
    }

    private val ZUSATZ = setOf("de", "van", "von", "der", "den", "da", "di", "du", "le", "la", "bin", "al", "dos", "del", "y", "and")

    // Zerfallene Namen zusammenfuegen („M r Pete Meyers“, „Christoph er“): ein kleingeschriebenes Stueck gehoert zum
    // Wort davor, ausser es ist ein Namenszusatz wie „de“ oder „van“.
    private fun ganz(name: String): String {
        val aus = mutableListOf<String>()
        for (w in name.split(' ').filter { it.isNotEmpty() }) {
            if (aus.isNotEmpty() && w.first().isLowerCase() && w.all { it.isLetter() } && w !in ZUSATZ && aus.last().last().isLetter()) aus[aus.lastIndex] = aus.last() + w
            else aus += w
        }
        return aus.joinToString(" ")
    }

    // Bezeichnung als Muster, das auch Woerter mit verirrten Leerzeichen trifft („Name o f Director“).
    private fun bezeichnung(text: String) = text.split('|').joinToString("|") { alt ->
        alt.trim().map { c -> if (c == ' ') "\\s*" else Regex.escape(c.toString()) + "\\s?" }.joinToString("")
    }

    // Geschaeft aus dem Formular Appendix 3Y. Der Text zerfaellt je nach Erzeuger in Woerter oder verrutschte Spalten;
    // gelesen wird deshalb der zusammengefuegte Text abschnittsweise zwischen den Bezeichnungen. Nur eindeutige Kaeufe
    // und Verkaeufe an der Boerse zaehlen, alles andere (Optionen, Zuteilungen, Plaene) ist Sonstiges.
    fun asxLesen(zeilen: List<String>, m: AsxMeldung): Geschaeft? {
        // Erst die Fusszeilen des Formulars entfernen („+ See chapter 19 …“, „For personal use only“, „Appendix 3Y … Page 2“,
        // Fassung 01/01/2011), auch mit zerfallenen Buchstaben; dann zerfallene Zahlen zusammenfuegen („8 0,000“, „202 6“)
        val fuss = listOf("for personal use only", "see chapter 19 for defined terms").joinToString("|") { bezeichnung(it) }
        // Typografische Bindestriche (‐ ‑ – —) wie normale behandeln
        val t = zeilen.joinToString(" ").replace(Char(0xA0), ' ').replace(Regex("[\u2010\u2011\u2012\u2013\u2014]"), "-").replace(Regex("\\s+"), " ")
            .replace(Regex("(?i)\\+?\\s*(?:$fuss)\\.?"), " ")
            .replace(Regex("(?i)" + bezeichnung("appendix 3y") + ".{0,70}?" + bezeichnung("page") + "\\s*\\d+"), " ")
            .replace(Regex("\\b0?1\\s?/\\s?0?1\\s?/\\s?(?:2\\s?0\\s?)?1\\s?1\\b"), " ")
            .replace(Regex("\\s+"), " ")
            // Registernummern nach dem Firmennamen („EMC Gold Corp. 625 522 250“, „ABN 86 620 283 561“) sind keine Mengen
            .replace(Regex("(?i)\\b(abn|acn|arbn|limited|ltd|corp\\.?|inc\\.?|plc)\\s*:?\\s*\\d{2,3} \\d{3} \\d{3}(?: \\d{3})?\\b"), "$1")
            // zerfallene Zahlen mit Nachkommastellen („$ 17 , 9 08.47“)
            .replace(Regex("(?<=\\d) (?=\\d+\\.\\d)"), "")
            .replace(Regex("(?<=\\d) (?=\\d+(?![./)\\d]))"), "").replace(Regex("(?<=\\d) ?, ?(?=\\d{3}(?!\\d))"), ",")
        fun stelle(muster: String, ab: Int = 0) = Regex(bezeichnung(muster), RegexOption.IGNORE_CASE).find(t, ab)?.range
        fun zwischen(von: String, bis: String): String {
            val a = stelle(von) ?: return ""
            val b = stelle(bis, a.last + 1)?.first ?: minOf(t.length, a.last + 400)
            return t.substring(a.last + 1, maxOf(a.last + 1, b)).trim()
        }
        val name = zwischen("name of director", "date of last notice|date of appointment|date of this notice|part 1|direct or indirect|date of change").take(80).trim()
            .let { ganz(it) }
        val datum = InsiderQuellen.tag(zwischen("date of change", "no. of securities held prior|no of securities held prior")).ifEmpty { m.tag }
        // „Class“ kann auch im Bestand stehen („Class B Perf Rights“); die Zeile kommt nach dem Bestand vor der Aenderung
        val klasse = run {
            val nach = stelle("no. of securities held prior|no of securities held prior")?.last ?: 0
            val a = Regex("(?i)\\bclass\\b").findAllSparsam(t, nach).lastOrNull { k -> stelle("number acquired", nach)?.let { k.range.first < it.first } ?: true }
            val b = stelle("number acquired", nach)?.first
            (if (a != null && b != null && b > a.range.last) t.substring(a.range.last + 1, b).trim() else zwischen("class", "number acquired"))
                .substringBefore("For personal use only").trim()
        }
        val wertText = zwischen("value/consideration|value / consideration", "no. of securities held after|no of securities held after")
        // Mengen; stehen die Spalten durcheinander, hilft der Satz unter Value/Consideration („750,000 … shares acquired at“)
        fun ausSatz(verb: String) = Regex("(\\d[\\d,]*)\\s*(?:fully paid\\s*)?(?:ordinary\\s*)?shares?\\s*(?:were\\s*)?(?:$verb)", RegexOption.IGNORE_CASE)
            .find(wertText)?.groupValues?.get(1)?.let { InsiderQuellen.zahl(it) } ?: 0.0
        val gekauft = aktien(zwischen("number acquired", "number disposed")).takeIf { it > 0 } ?: ausSatz("acquired|purchased|bought|issued")
        val verkauft = aktien(zwischen("number disposed", "value/consideration|value / consideration")).takeIf { it > 0 } ?: ausSatz("disposed|sold")
        // Betraege mit Einordnung: je Aktie („$0.0073 per share“, „average of $1.13“, „$3.99 per ordinary stapled security“),
        // Summe („Total consideration: $32,475“, „$37,500 in total“) oder offen
        class Betrag(val wert: Double, val je: Boolean, val gesamt: Boolean)
        val betraege = Regex("(?i)(total[^$\\d]{0,30}|average[^$\\d]{0,25}|avg\\.?[^$\\d]{0,15}|vwap[^$\\d]{0,15}|@\\s*)?(?:aud\\s*)?\\$\\s?(\\d[\\d,]*(?:\\.\\d+)?)\\s*" +
            "(per\\s+(?:[a-z]+\\s+){0,3}?(?:shares?|security|securities|units?|ord|fpo|rights?|options?)\\b|each|/\\s?share|average price|in total)?").findAll(wertText).mapNotNull { r ->
            // Komma vor drei Ziffern trennt Tausender („$76,500“), sonst ist es ein Dezimalkomma („$ 896,70“)
            val w = r.groupValues[2].replace(Regex(",(?=\\d{3}(?!\\d))"), "").replace(",", ".").toDoubleOrNull() ?: return@mapNotNull null
            val vor = r.groupValues[1].lowercase()
            val nach = r.groupValues[3].lowercase()
            val gesamt = vor.startsWith("total") || nach == "in total"
            Betrag(w, je = !gesamt && (vor.startsWith("average") || vor.startsWith("avg") || vor.startsWith("vwap") || vor.startsWith("@") || nach.isNotEmpty()), gesamt = gesamt)
        }.filter { it.wert > 0 }.toList()
        // Ohne Dollarzeichen („11,250“) die erste groessere Zahl als Summe
        val ohneZeichen = Regex("(?<![\\d.,])\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?(?![\\d,])|(?<![\\d.,])\\d{3,}(?:\\.\\d+)?(?![\\d,%])").find(wertText)?.value?.let { InsiderQuellen.zahl(it) } ?: 0.0
        // Gegenleistung aus Bezuegen oder Plaenen („funded from sacrificed directors' fees“, „issued as incentives“)
        val bezuege = Regex("(?i)sacrific|directors'?\\s*fees|in lieu of|nil cash consideration|as incentives?|incentive (plan|scheme)").containsMatchIn(wertText)
        val natur = zwischen("nature of change", "part 2").replace(Regex("(?i)example:.*?buy\\s*-\\s*back"), "")
        val markt = Regex("(?i)on\\s*-?\\s*market|off\\s*-?\\s*market trade|market purchase|market sale").containsMatchIn(natur) &&
            !Regex("(?i)exercise|vesting|issue of|dividend reinvestment|\\bdrp\\b|placement|entitlement|share plan|conversion|takeover").containsMatchIn(natur)
        val aktie = !Regex("(?i)option|right|warrant|convertible|note|unit").containsMatchIn(klasse) || Regex("(?i)ordinary|fully paid|\\bfpo\\b").containsMatchIn(klasse)
        // Ausdruecklicher Kauf oder Verkauf an der Boerse geht vor Planbegriffen weiter hinten in gemischten Meldungen
        val boerseKauf = Regex("(?i)on\\s*-?\\s*market\\s*(purchase|acquisition|buy)").containsMatchIn(natur + " " + wertText)
        val boerseVerkauf = Regex("(?i)on\\s*-?\\s*market\\s*(disposal|sale|sell)").containsMatchIn(natur + " " + wertText)
        val (art, n) = when {
            bezuege -> "S" to maxOf(gekauft, verkauft)
            aktie && boerseVerkauf && !boerseKauf && verkauft > 0 -> "V" to verkauft
            aktie && boerseKauf && !boerseVerkauf && gekauft > 0 -> "K" to gekauft
            markt && aktie && gekauft > 0 && verkauft == 0.0 -> "K" to gekauft
            markt && aktie && verkauft > 0 && gekauft == 0.0 -> "V" to verkauft
            else -> "S" to maxOf(gekauft, verkauft)
        }
        if (name.isBlank() || n <= 0) return null
        // Bei Sonstigem (Zuteilung, Plan, Platzierung) ist der Betrag meist ein Schaetzwert und wird nicht gezeigt
        // Betrag: die Summe, sonst Preis je Aktie mal Menge, sonst ein offener Betrag, der als Summe oder Preis je Aktie
        // gelesen wird, je nachdem, was einen glaubwuerdigen Kurs ergibt (ASX-Werte kosten zwischen 0,001 und einigen hundert Dollar)
        fun glaubhaft(p: Double) = p in 0.0009..600.0
        val gesamt = betraege.filter { it.gesamt }
        val je = betraege.filter { it.je }
        val roh = when {
            gesamt.isNotEmpty() -> gesamt.first().wert
            je.isNotEmpty() -> je.first().wert * n
            betraege.isNotEmpty() -> betraege.first().wert.let { b -> if (!glaubhaft(b / n) && glaubhaft(b)) b * n else b }
            else -> ohneZeichen
        }
        // Passt die Summe nicht zu den genannten Preisen je Aktie (mehrere Teilgeschaefte), zaehlt der mittlere Preis
        val geprueft = if (gesamt.isNotEmpty() && je.isNotEmpty() && n > 0 && (roh / n < je.minOf { it.wert } * 0.5 || roh / n > je.maxOf { it.wert } * 2))
            je.map { it.wert }.average() * n else roh
        // Mengen ueber zwei Milliarden und Betraege ueber 500 Mio. Dollar stammen aus verrutschten Spalten
        if (n > 2e9) return null
        val wert = if (art == "S" || n <= 0 || !glaubhaft(geprueft / n) || geprueft > 5e8) 0.0 else geprueft
        return Geschaeft(
            // Gesperrte Schrift („S i t e M i n d e r“) zusammenziehen
            e = m.firma.ifBlank { zwischen("name of entity", "abn|arbn|acn|a c n|we (the entity)").take(80).trim(' ', ':', '-') }
                .replace(app.tryfolio.engine.Muster.re("(?<!\\S)(?:\\p{L} ){3,}\\p{L}(?!\\S)")) { it.value.replace(" ", "") }, isin = m.isin, p = name, r = "A", t = "Director",
            i = if (aktie) "Aktie" else klasse.take(60), art = art, d = datum, v = m.tag,
            n = n, preis = if (n > 0 && wert > 0) wert / n else 0.0, wert = wert, w = "AUD", id = m.schluessel, q = asxPdf(m.schluessel), c = m.symbol,
        )
    }

    // ------------------------------------------------------------ Sri Lanka (CSE, seit 5.91)

    const val CSE = "https://www.cse.lk/api/"

    // Kennungen der Meldungen „Dealings by Directors“ aus dem Verlauf einer Aktie (getAnnouncementByCompany), mit Tag.
    fun cseVerlaufLesen(text: String): List<Pair<String, String>> = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val liste = o["reqCompanyAnnouncement"]?.jsonArray ?: o["approvedAnnouncements"]?.jsonArray ?: return emptyList()
        liste.map { it.jsonObject }.filter { it.s("announcementCategory").contains("DEALINGS BY DIRECTORS", true) }
            .mapNotNull { m -> m.s("announcementId").ifBlank { return@mapNotNull null } to InsiderQuellen.tag(m.s("dateOfAnnouncement")) }
    }.getOrDefault(emptyList())

    // Geschaefte einer Meldung (getAnnouncementById): Direktoren, Funktion, Konto (eigenes oder eines, an dem sie
    // beteiligt sind) und je Zeile Erwerb oder Verkauf mit Tag, Menge und Preis in Rupien.
    fun cseMeldungLesen(text: String, symbol: String): List<Geschaeft> = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val m = o["reqBaseAnnouncement"]?.jsonObject ?: return emptyList()
        val id = m.s("id")
        val namen = m.s("dircetorsName").ifBlank { m.s("directorsName") }.replace(Regex("\\s+"), " ").trim()
        val funktion = m.s("natureOfDir").replace(Regex("\\s+"), " ").trim()
        val konto = m.s("relInterestAccountName").replace(Regex("\\s+"), " ").trim()
        val fremd = m.s("accTypeRelInterest") == "true" && m.s("accTypeOwnAcc") != "true"
        val doc = o["reqAnnouncementDocs"]?.jsonArray?.firstOrNull()?.jsonObject
        val link = doc?.let { it.s("baseUrl") + it.s("fileUrl").replace(" ", "%20") }.orEmpty()
        // Vorsitz, Managing Director und CEO zur Spitze, Konten von Firmen der Direktoren als nahestehend
        val r = when {
            fremd -> "N"
            Regex("(?i)chairman|managing director|chief executive|\\bceo\\b").containsMatchIn(funktion) -> "S"
            else -> "A"
        }
        m["directorTransactions"]?.jsonArray.orEmpty().map { it.jsonObject }.mapNotNull { t ->
            val n = t.s("quantity").toDoubleOrNull() ?: return@mapNotNull null
            if (n <= 0) return@mapNotNull null
            val preis = t.s("price").toDoubleOrNull() ?: 0.0
            val art = when { t.s("transType").startsWith("Acqui", true) -> "K"; t.s("transType").startsWith("Dispos", true) -> "V"; else -> "S" }
            Geschaeft(
                e = m.s("companyName"), isin = "", p = if (fremd && konto.isNotBlank()) konto.substringBefore(" - ").take(120) else namen.take(160),
                fuer = if (fremd) namen.take(160) else "", r = r, t = funktion.take(200), i = "Aktie", art = art,
                d = InsiderQuellen.tag(t.s("transactionDate")), v = InsiderQuellen.tag(m.s("dateOfAnnouncement")), n = n, preis = preis, wert = n * preis,
                w = "LKR", id = "CSE-$id-${t.s("dirId")}", q = link, c = symbol,
            )
        }
    }.getOrDefault(emptyList())

    // Meldungen einer Aktie seit von (Symbol wie „CFLB.N0000“): Verlauf, dann hoechstens 12 Meldungen einzeln,
    // nacheinander mit Pause.
    suspend fun cseHolen(netz: Netz, symbol: String, von: String): List<Geschaeft>? {
        val verlauf = netz.formular(CSE + "getAnnouncementByCompany", listOf("symbol" to symbol))?.let { cseVerlaufLesen(it) } ?: return null
        return verlauf.filter { it.second >= von }.take(12).flatMap { (id, _) ->
            kotlinx.coroutines.delay(300)
            netz.formular(CSE + "getAnnouncementById", listOf("announcementId" to id))?.let { cseMeldungLesen(it, symbol) }.orEmpty()
        }
    }

    // ------------------------------------------------------------ Oman (Muscat Clearing & Depository, seit 5.91)

    const val MCD = "https://www.mcd.om/en/Default/Statistic/MajorInvestorsTradeActivities"

    // Geschaefte der Halter ab 5 % am letzten Handelstag aus der Tabelle der Seite (JSON im HTML): ISIN, Wert,
    // Investor, Stueck, Kauf oder Verkauf, Bestand danach und Anteil. Die Seite nennt keinen Tag, es zaehlt der Abruf.
    fun mcdLesen(html: String, isin: String, tag: String): List<Geschaeft> = runCatching {
        val roh = Regex("\"data\"\\s*:\\s*(\\[\\s*\\{\"ISIN\".*?\\}\\s*\\])", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1) ?: return emptyList()
        Json.parseToJsonElement(roh).jsonArray.map { it.jsonObject }.filter { isin.isBlank() || it.s("ISIN").equals(isin, true) }.mapNotNull { m ->
            val n = m.s("SharesSellOrBought").toDoubleOrNull() ?: return@mapNotNull null
            if (n <= 0) return@mapNotNull null
            val art = when { m.s("Side").equals("Buy", true) -> "K"; m.s("Side").equals("Sell", true) -> "V"; else -> "S" }
            val bestand = m.s("TotalSharesOwned")
            val anteil = m.s("OwnershipPerc")
            val d = InsiderQuellen.tag(m.s("TradeDate")).ifEmpty { tag }
            Geschaeft(
                e = m.s("InstrumentName").trim(), isin = m.s("ISIN"), p = m.s("InvestorName").replace(Regex("\\s+"), " ").trim(), r = "N",
                t = anteil, i = "Aktie", art = art, d = d, v = tag, n = n, w = "OMR", o = bestand,
                id = "MCD-${m.s("ISIN")}-${(m.s("InvestorName") + n + art + bestand).hashCode().toUInt().toString(16)}", q = MCD,
            )
        }
    }.getOrDefault(emptyList())

    @Volatile private var mcdCache: Pair<Long, String>? = null

    // Die Seite ist fuer alle Werte gleich: einmal holen und zwoelf Stunden fuer weitere Aktien behalten.
    suspend fun mcdHolen(netz: Netz, isin: String, heute: String): List<Geschaeft>? {
        val html = mcdCache?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
            ?: netz.text(MCD, mapOf("Accept" to "text/html"))?.also { mcdCache = System.currentTimeMillis() to it } ?: return null
        return mcdLesen(html, isin, heute)
    }

    // ------------------------------------------------------------ Kuwait (Boursa Kuwait, seit 5.92)

    // Gelesen wird der RSS-Dienst der Boerse. Der
    // Feed enthaelt nur die Meldungen des laufenden Tages; das Formular einer Meldung liegt als HTML auf ifsahdocs.
    const val KW_FEED = "https://rss.boursakuwait.com.kw/rss/FeedFull.aspx"
    const val KW_SEITE = "https://rss.boursakuwait.com.kw/"

    // Meldungsart 139: Formular eines Insiders nach einem Geschaeft in Aktien der Gesellschaft oder ihrer Mutter.
    const val KW_INSIDER = 139

    // Eine Meldung im Feed: Kuerzel (vor „ - “ im Titel), Art, Formular und Tag der Veroeffentlichung (JJJJ-MM-TT).
    data class KwMeldung(val kuerzel: String, val art: Int, val formular: String, val tag: String)

    fun kwFeedLesen(xml: String): List<KwMeldung> = runCatching {
        Regex("(?s)<item>(.*?)</item>").findAllSparsam(xml).mapNotNull { m ->
            val i = m.groupValues[1]
            fun feld(n: String) = Regex("(?s)<$n>(.*?)</$n>").find(i)?.groupValues?.get(1)?.trim().orEmpty()
            val titel = InsiderQuellen.entitaeten(feld("title"))
            val kuerzel = titel.substringBefore(" - ", "").trim().uppercase().takeIf { it.isNotEmpty() && it.length <= 12 } ?: return@mapNotNull null
            val formular = InsiderQuellen.entitaeten(feld("url")).takeIf { it.startsWith("https://ifsahdocs.boursakuwait.com.kw/") } ?: return@mapNotNull null
            val tag = runCatching {
                java.time.ZonedDateTime.parse(feld("pubDate"), java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toLocalDate().toString()
            }.getOrDefault("")
            KwMeldung(kuerzel, feld("type").toIntOrNull() ?: 0, formular, tag)
        }.toList()
    }.getOrDefault(emptyList())

    // Formular einer Insidermeldung: Person, Funktion, Art, Tag, Stueckzahl und Preis. Der Preis steht in Fils
    // (tausendstel Dinar), der Betrag in Dinar. Null, wenn Pflichtfelder fehlen.
    fun kwFormularLesen(html: String, m: KwMeldung): Geschaeft? = runCatching {
        val t = html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ").replace(Regex("<[^>]+>"), "|")
            .let { InsiderQuellen.entitaeten(it) }.replace(' ', ' ').replace(Regex("\\s+"), " ").replace(Regex("(\\| ?)+"), "|")
        fun feld(name: String) = Regex(Regex.escape(name) + "\\s*(?:\\|\\*\\|)?\\s*:\\s*\\|?\\s*([^|]+?)\\s*\\|", RegexOption.IGNORE_CASE).find(t)?.groupValues?.get(1).orEmpty()
        val person = feld("Name of disclosing person").ifBlank { return null }
        val n = feld("Number of shares").replace(",", "").toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        val fils = feld("Price").replace(",", "").toDoubleOrNull() ?: 0.0
        val roh = feld("Trading type").lowercase()
        val art = when {
            roh.startsWith("purchase") || roh.startsWith("buy") -> "K"
            roh.startsWith("sale") || roh.startsWith("sell") -> "V"
            else -> "S"
        }
        val d = Regex("(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})").find(feld("Transaction date"))?.destructured
            ?.let { (tag, monat, jahr) -> runCatching { java.time.LocalDate.of(jahr.toInt(), monat.toInt(), tag.toInt()).toString() }.getOrNull() }
            ?: m.tag
        val funktion = feld("Position")
        val r = when {
            Regex("(?i)chairman|ceo|chief executive|managing director|general manager").containsMatchIn(funktion) -> "S"
            Regex("(?i)board|director").containsMatchIn(funktion) -> "A"
            funktion.isBlank() -> "N"
            else -> "F"
        }
        val preis = fils / 1000
        Geschaeft(
            e = feld("Name of the security").ifBlank { m.kuerzel }, isin = "", p = person, r = r, t = funktion, i = "Aktie", art = art,
            d = d, v = m.tag, n = n, preis = preis, wert = if (preis > 0) n * preis else 0.0, w = "KWD",
            o = feld("Total shares balance after the current transaction"),
            id = "KW-" + m.formular.substringAfter("DiscAssets/").substringBefore('/'), q = m.formular, c = m.kuerzel,
        )
    }.getOrNull()

    @Volatile private var kwCache: Pair<Long, List<KwMeldung>>? = null

    // Insidermeldungen einer Aktie aus dem Feed des Tages (Feed eine Stunde fuer weitere Aktien behalten), je Aktie
    // hoechstens fuenf Formulare. Abrufe mit offener Kennung der App.
    suspend fun kwHolen(netz: Netz, kuerzel: String, kopf: Map<String, String>): List<Geschaeft>? {
        val liste = kwCache?.takeIf { System.currentTimeMillis() - it.first < 3_600_000L }?.second
            ?: netz.text(KW_FEED, kopf + ("Accept" to "application/rss+xml, application/xml"))?.let(::kwFeedLesen)?.also { kwCache = System.currentTimeMillis() to it }
            ?: return null
        return liste.filter { it.art == KW_INSIDER && it.kuerzel.equals(kuerzel, true) }.take(5).mapNotNull { m ->
            netz.text(m.formular, kopf + ("Accept" to "text/html"))?.let { kwFormularLesen(it, m) }
        }
    }

    // ------------------------------------------------------------ Brasilien (CVM, Dados Abertos)

    // Offene Daten der CVM (Lizenz ODbL, Quelle wird genannt): je Jahr eine ZIP-Datei mit den monatlichen Meldungen
    // „Valores Mobiliarios negociados e detidos“ der boersennotierten Firmen. Die Daten nennen keine Personen, nur das
    // Organ (Direktoren, Verwaltungsrat, Aufsichtsrat, Kontrolleur). Die App holt die Datei des laufenden Jahres einmal
    // und behaelt sie zwoelf Stunden.
    const val CVM_SEITE = "https://dados.cvm.gov.br/dataset/cia_aberta-doc-vlmo"

    fun cvmAdresse(jahr: Int) = "https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/VLMO/DADOS/vlmo_cia_aberta_$jahr.zip"

    // Eine Bewegung der Datei: Firma, Monat der Meldung (Datum des Monatsersten), Fassung, Organ, Bewegung, Wertpapier, Tag, Menge, Preis, Volumen.
    data class CvmZeile(
        val cnpj: String, val firma: String, val bezug: String, val fassung: Int, val organ: String, val bewegung: String,
        val papier: String, val tag: String, val menge: Double, val preis: Double, val volumen: Double,
    )

    // Datei mit den Meldungen der Firmen selbst („_con_“) aus der ZIP; die Texte sind ISO-8859-1.
    fun cvmEntpacken(zip: ByteArray): String? = runCatching {
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zip)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (e.name.contains("_con_")) return@runCatching String(z.readBytes(), Charsets.ISO_8859_1)
                e = z.nextEntry
            }
            null
        }
    }.getOrNull()

    private fun csvFelder(zeile: String): List<String> {
        if ('"' !in zeile) return zeile.split(';')
        val aus = ArrayList<String>()
        val s = StringBuilder()
        var offen = false
        for (c in zeile) when {
            c == '"' -> offen = !offen
            c == ';' && !offen -> { aus += s.toString(); s.setLength(0) }
            else -> s.append(c)
        }
        aus += s.toString()
        return aus
    }

    // Bewegungen in Aktien und Units der Firma selbst (Tipo_Empresa „Companhia“) mit Organ; nur die letzte Fassung je
    // Firma und Monat zaehlt, Bestaende ohne Tag und Eigengeschaefte der Firma (ohne Organ, Rueckkaeufe) fallen weg.
    fun cvmLesen(csv: String): List<CvmZeile> {
        val zeilen = csv.lineSequence().iterator()
        if (!zeilen.hasNext()) return emptyList()
        val kopf = csvFelder(zeilen.next().trimEnd('\r')).withIndex().associate { it.value.trim() to it.index }
        val spalten = listOf(
            "CNPJ_Companhia", "Nome_Companhia", "Data_Referencia", "Versao", "Tipo_Empresa", "Tipo_Cargo", "Tipo_Movimentacao", "Tipo_Ativo",
            "Data_Movimentacao", "Quantidade", "Preco_Unitario", "Volume",
        ).map { kopf[it] ?: return emptyList() }
        val iCnpj = spalten[0]; val iName = spalten[1]; val iBezug = spalten[2]; val iFassung = spalten[3]; val iTyp = spalten[4]; val iOrgan = spalten[5]
        val iBew = spalten[6]; val iPapier = spalten[7]; val iTag = spalten[8]; val iMenge = spalten[9]; val iPreis = spalten[10]; val iVol = spalten[11]
        val hoechste = HashMap<String, Int>()
        val aus = ArrayList<CvmZeile>()
        while (zeilen.hasNext()) {
            val f = csvFelder(zeilen.next().trimEnd('\r'))
            if (f.size <= maxOf(iVol, iPreis, iMenge)) continue
            val fassung = f[iFassung].trim().toIntOrNull() ?: 1
            val schluessel = f[iCnpj] + "|" + f[iBezug]
            if (fassung > (hoechste[schluessel] ?: 0)) hoechste[schluessel] = fassung
            if (f[iTyp] != "Companhia" || f[iOrgan].isBlank() || f[iTag].isBlank()) continue
            val papier = InsiderEuropa.ohneAkzente(f[iPapier]).lowercase().trim()
            if (papier != "acoes" && papier != "units") continue
            val menge = f[iMenge].trim().toDoubleOrNull()?.takeIf { it > 0 } ?: continue
            aus += CvmZeile(f[iCnpj], f[iName].trim(), f[iBezug], fassung, f[iOrgan].trim(), f[iBew].trim(), papier, f[iTag].trim(), menge,
                f[iPreis].trim().toDoubleOrNull() ?: 0.0, f[iVol].trim().toDoubleOrNull() ?: 0.0)
        }
        return aus.filter { it.fassung == hoechste[it.cnpj + "|" + it.bezug] }
    }

    // Geschaefte der Firma ab von: je Tag, Organ und Art zusammengezaehlt. Kauf und Verkauf nur fuer Geschaefte
    // „a vista“ (an der Boerse) oder ohne Zusatz; Termin, Zuteilung, Plaene, Leihe, Schenkung und Erbe sind Sonstiges.
    fun cvmGeschaefte(zeilen: List<CvmZeile>, firma: String, von: String): List<Geschaeft> {
        val namen = zeilen.map { it.firma }.distinct()
        val name = InsiderEuropa.besteFirma(namen.map { it to it }, firma) ?: return emptyList()
        return zeilen.filter { it.firma == name && it.tag >= von }.groupBy { listOf(it.cnpj, it.tag, it.organ, it.bewegung, it.papier) }.map { (_, g) ->
            val z = g.first()
            val b = InsiderEuropa.ohneAkzente(z.bewegung).lowercase()
            val art = when {
                "termo" in b || "emprestimo" in b -> "S"
                b.startsWith("compra") -> "K"
                b.startsWith("venda") -> "V"
                else -> "S"
            }
            val n = g.sumOf { it.menge }
            val wert = if (art == "S") 0.0 else g.sumOf { it.volumen }
            val o = InsiderEuropa.ohneAkzente(z.organ).lowercase()
            val r = when {
                "controlador" in o -> "N"
                "conselho de administracao" in o || "conselho fiscal" in o -> "A"
                else -> "F"
            }
            Geschaeft(
                e = z.firma, isin = "", p = "", r = r, i = "Aktie", art = art, d = z.tag, v = z.bezug, n = n,
                preis = if (n > 0 && wert > 0) wert / n else 0.0, wert = wert, w = "BRL",
                id = "CVM-" + z.cnpj.filter { it.isDigit() } + "-" + z.tag + "-" + (z.organ + z.bewegung + z.papier + n).hashCode().toUInt().toString(16), q = CVM_SEITE,
            )
        }.sortedByDescending { it.d }
    }

    private val cvmCache = java.util.concurrent.ConcurrentHashMap<Int, Pair<Long, List<CvmZeile>>>()

    // Meldungen einer Firma seit von aus den Dateien der betroffenen Jahre; null, wenn die Datei nicht kam.
    suspend fun cvmHolen(netz: Netz, firma: String, von: java.time.LocalDate, heute: java.time.LocalDate): List<Geschaeft>? {
        if (firma.isBlank()) return emptyList()
        val aus = ArrayList<Geschaeft>()
        for (jahr in maxOf(von.year, heute.year - 1)..heute.year) {
            val zeilen = cvmCache[jahr]?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
                ?: netz.bytes(cvmAdresse(jahr))?.let { cvmEntpacken(it) }?.let { cvmLesen(it) }?.also { cvmCache[jahr] = System.currentTimeMillis() to it }
                ?: if (jahr == heute.year) return null else continue
            aus += cvmGeschaefte(zeilen, firma, von.toString())
        }
        return aus
    }

    // ------------------------------------------------------------ Suedkorea (DART, mit eigenem Schluessel)

    // Offene Schnittstelle der Finanzaufsicht (OpenDART, „Bericht ueber den Besitz von Fuehrungskraeften und Hauptaktionaeren“,
    // elestock). Sie verlangt einen kostenlosen Schluessel der Person; ohne Schluessel bleibt es beim Link (NUR_BROWSER).
    // Die Meldung nennt die Veraenderung der Stueckzahl und den Bestand danach, keinen Preis und keinen Grund; das Vorzeichen
    // der Veraenderung gilt als Kauf oder Verkauf. Der Schluessel steht als Parameter in der Adresse, wie der Dienst es verlangt.
    const val DART = "https://opendart.fss.or.kr/api/"

    const val DART_SEITE = "https://dart.fss.or.kr/"

    // 40 Hexadezimalzeichen
    fun dartSchluesselGueltig(s: String) = Regex("^[0-9a-fA-F]{40}$").matches(s.trim())

    fun dartFirmenAdresse(schluessel: String) = "${DART}corpCode.xml?crtfc_key=$schluessel"

    fun dartMeldungen(firma: String, schluessel: String) = "${DART}elestock.json?crtfc_key=$schluessel&corp_code=$firma"

    fun dartAnsicht(nummer: String) = "${DART_SEITE}dsaf001/main.do?rcpNo=$nummer"

    // Erste Datei der ZIP als Text (UTF-8); null, wenn es keine ZIP ist (Fehlerantwort des Dienstes)
    fun dartEntpacken(zip: ByteArray): String? = runCatching {
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zip)).use { z -> if (z.nextEntry == null) null else String(z.readBytes(), Charsets.UTF_8) }
    }.getOrNull()

    // Boersenkuerzel (6 Ziffern) zur Kennung der Firma (8 Ziffern) aus corpCode.xml; Firmen ohne Notierung fallen weg
    fun dartFirmenLesen(xml: String): Map<String, String> =
        Regex("<list>(.*?)</list>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(xml).mapNotNull { m ->
            fun feld(n: String) = Regex("<$n>\\s*([^<]*?)\\s*</$n>").find(m.groupValues[1])?.groupValues?.get(1).orEmpty()
            val boerse = feld("stock_code").takeIf { it.length == 6 } ?: return@mapNotNull null
            val firma = feld("corp_code").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            boerse to firma
        }.toMap()

    // „000“ Daten, „013“ keine Daten; jeder andere Status (Schluessel, Grenze, Wartung) ist kein Ergebnis
    fun dartStatus(text: String): String = runCatching { Json.parseToJsonElement(text).jsonObject.s("status") }.getOrDefault("")

    private fun dartZahl(s: String) = s.replace(",", "").trim().toDoubleOrNull() ?: 0.0

    // Meldungen der Liste: je Zeile eine Veraenderung der Stueckzahl. Rolle: Vorstandschef (Spitze), Direktoren und
    // Aufsichtsrat (Aufsicht), Hauptaktionaer ohne Amt (nahestehend), sonstige Fuehrung.
    fun dartLesen(text: String, kuerzel: String, ab: String): List<Geschaeft> = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        o["list"]?.jsonArray.orEmpty().map { it.jsonObject }.mapIndexedNotNull { i, m ->
            val delta = dartZahl(m.s("sp_stock_lmp_irds_cnt"))
            val tag = m.s("rcept_dt").take(10)
            if (delta == 0.0 || tag < ab) return@mapIndexedNotNull null
            val amt = m.s("isu_exctv_ofcps").trim().takeIf { it != "-" }.orEmpty()
            val halter = m.s("isu_main_shrholdr").trim().takeIf { it != "-" }.orEmpty()
            val r = when {
                amt.contains("대표") -> "S"
                amt.contains("이사") || amt.contains("감사") -> "A"
                amt.isBlank() && halter.isNotBlank() -> "N"
                else -> "F"
            }
            val nummer = m.s("rcept_no")
            Geschaeft(
                e = m.s("corp_name"), isin = "", p = m.s("repror").trim(), r = r, t = amt.ifBlank { halter }, i = "Aktie",
                art = if (delta > 0) "K" else "V", d = tag, v = tag, n = kotlin.math.abs(delta), w = "KRW", o = m.s("sp_stock_lmp_cnt").trim(),
                id = "DART-$nummer-$i", q = dartAnsicht(nummer), c = kuerzel,
            )
        }
    }.getOrDefault(emptyList())

    @Volatile private var dartFirmen: Pair<Long, Map<String, String>>? = null

    // Meldungen einer Aktie (kuerzel: sechsstelliger Boersencode) seit ab; ohne Schluessel leer, null bei Fehlern des Dienstes.
    suspend fun dartHolen(netz: Netz, kuerzel: String, schluessel: String, ab: String): List<Geschaeft>? {
        if (!dartSchluesselGueltig(schluessel) || kuerzel.length != 6) return emptyList()
        val key = schluessel.trim()
        val firmen = dartFirmen?.takeIf { System.currentTimeMillis() - it.first < 7 * 24 * 3_600_000L }?.second
            ?: netz.bytes(dartFirmenAdresse(key))?.let { dartEntpacken(it) }?.let { dartFirmenLesen(it) }?.takeIf { it.isNotEmpty() }
                ?.also { dartFirmen = System.currentTimeMillis() to it } ?: return null
        val firma = firmen[kuerzel] ?: return emptyList()
        val antwort = netz.text(dartMeldungen(firma, key), mapOf("Accept" to "application/json")) ?: return null
        return when (dartStatus(antwort)) {
            "000" -> dartLesen(antwort, kuerzel, ab)
            "013" -> emptyList()
            else -> null
        }
    }

    // ------------------------------------------------------------ Taiwan (TWSE OpenAPI, Vorab-Anmeldungen)

    // Offene Schnittstelle der Taiwan Stock Exchange (Government Open Data License, Quelle wird genannt). Die Tagesliste
    // „Vorab-Anmeldung der Uebertragung von Aktien durch Insider“ (t187ap12_L) nennt Direktoren, Aufsichtsraete, Manager,
    // Grossaktionaere und Nahestehende, die Aktien verkaufen wollen, mit Stueckzahl und Bestand danach. Das sind angemeldete
    // Verkaeufe, keine ausgefuehrten Geschaefte; die Liste enthaelt nur die Anmeldungen des Tages.
    const val TWSE_SEITE = "https://openapi.twse.com.tw/"

    const val TWSE_VORAB = "https://openapi.twse.com.tw/v1/opendata/t187ap12_L"

    // Datum im Minguo-Kalender („1151113“ ist der 13.11.2026) als JJJJ-MM-TT; leer bei ungueltiger Eingabe.
    fun twDatum(s: String): String {
        val z = s.trim()
        if (z.length != 7 || !z.all { it.isDigit() }) return ""
        return "${z.take(3).toInt() + 1911}-${z.substring(3, 5)}-${z.substring(5, 7)}"
    }

    private fun twZahl(s: String) = s.replace(",", "").trim().toDoubleOrNull() ?: 0.0

    // Anmeldungen der Liste fuer eine Aktie (code: Boersencode wie „2330“). Rolle: Manager (Fuehrung), Direktoren und
    // Aufsichtsraete (Aufsicht), Ehepartner, Kinder und fremde Namen (nahestehend), Grossaktionaer (nahestehend).
    fun twLesen(text: String, code: String): List<Geschaeft> = runCatching {
        Json.parseToJsonElement(text).jsonArray.map { it.jsonObject }.mapIndexedNotNull { i, m ->
            if (m.s("公司代號").trim() != code) return@mapIndexedNotNull null
            val n = twZahl(m.s("預定轉讓總股數-自有持股")) + twZahl(m.s("預定轉讓總股數-保留運用決定權信託股數"))
            val tag = twDatum(m.s("出表日期"))
            if (n <= 0.0 || tag.isEmpty()) return@mapIndexedNotNull null
            val stand = m.s("申報人身分").trim()
            val r = when {
                "配偶" in stand || "子女" in stand || "他人名義" in stand || "大股東" in stand -> "N"
                "經理人" in stand -> "F"
                "董事" in stand || "監察人" in stand -> "A"
                else -> "F"
            }
            val danach = twZahl(m.s("預定轉讓後持股-自有持股")) + twZahl(m.s("預定轉讓後持股-保留運用決定權信託股數"))
            Geschaeft(
                e = m.s("公司名稱").trim(), isin = "", p = m.s("姓名").trim(), r = r, t = stand, i = "Aktie, angemeldeter Verkauf",
                art = "V", d = tag, v = tag, n = n, w = "TWD", o = danach.toLong().toString(),
                id = "TWSE-$code-$tag-$i", q = TWSE_SEITE, c = code,
            )
        }
    }.getOrDefault(emptyList())

    // Anmeldungen einer Aktie von heute; null, wenn der Dienst nicht antwortet.
    suspend fun twHolen(netz: Netz, code: String): List<Geschaeft>? {
        if (code.isBlank()) return emptyList()
        val antwort = netz.text(TWSE_VORAB, mapOf("Accept" to "application/json")) ?: return null
        return twLesen(antwort, code)
    }

    // ------------------------------------------------------------ Nur im Browser

    // Boersen, deren Insidermeldungen sich im Browser ansehen lassen.
    val NUR_BROWSER: Map<String, String> = mapOf(
        "IL" to "https://maya.tase.co.il/en/reports/companies",
        "ID" to "https://www.idx.co.id/id/berita/pengumuman/",
        "BH" to "https://bahrainbourse.com/en/NEWS%20AND%20EVENTS/COMPANYANNOUNCEMENTS",
        "JM" to "https://www.jamstockex.com/",
        "TT" to "https://www.stockex.co.tt/",
        "PK" to "https://dps.psx.com.pk/announcements/companies",
        "HK" to "https://di.hkex.com.hk/di/NSSrchCorpList.aspx?src=MAIN&lang=EN&g_lang=en",
        "KR" to DART_SEITE,
        "JP" to "https://disclosure2.edinet-fsa.go.jp/",
        // Ohne offene, anmeldefreie Schnittstelle: Meldeseite der Behoerde oder Boerse
        "AT" to "https://www.fma.gv.at/en/capital-markets/supervision-of-issuers/disclosure-requirements/directorsdealings/",
        "TW" to "https://mops.twse.com.tw/",
        "SG" to "https://www.sgx.com/securities/company-announcements",
        "ZA" to "https://www.jse.co.za/services/market-data/sens",
        "PL" to "https://www.gpw.pl/komunikaty",
        "PT" to "https://www.cmvm.pt/",
        "IE" to "https://live.euronext.com/en/markets/dublin",
        "GR" to "https://athens.euronext.com/en",
        "GB" to "https://data.fca.org.uk/#/nsm/nationalstoragemechanism",
    ) + listOf("DK", "FI", "IS", "EE", "LV", "LT").associateWith { "https://www.nasdaqomxnordic.com/news/companynews" }

    // Land einer Aktie mit Insidermeldungen nur im Browser: Heimatboerse (auch ueber ADR), Yahoo-Endung (.TA Tel Aviv,
    // .JK Jakarta, .KA Karachi, .L London) oder ISIN.
    fun nurBrowser(symbol: String, isin: String): String? {
        val s = symbol.uppercase()
        // Irische ISINs tragen auch US-Firmen (SEC): der Link gilt nur fuer Werte in Dublin
        fun ok(l: String) = l in NUR_BROWSER && (l != "IE" || s.endsWith(".IR"))
        InsiderBehoerde.sitzland(s, isin, Catalog.landVon(symbol), Gleif.land(isin))?.takeIf { ok(it) }?.let { return it }
        boerse(s, isin)?.first?.takeIf { ok(it) }?.let { return it }
        return when {
            s.endsWith(".TW") || s.endsWith(".TWO") -> "TW"
            s.endsWith(".SI") -> "SG"
            s.endsWith(".JO") -> "ZA"
            s.endsWith(".WA") -> "PL"
            s.endsWith(".LS") -> "PT"
            s.endsWith(".IR") -> "IE"
            s.endsWith(".AT") -> "GR"
            s.endsWith(".VI") -> "AT"
            s.endsWith(".L") || s.endsWith(".IL") -> "GB"
            s.endsWith(".TA") -> "IL"
            s.endsWith(".JK") -> "ID"
            s.endsWith(".KA") -> "PK"
            isin.length == 12 && ok(isin.take(2).uppercase()) -> isin.take(2).uppercase()
            else -> null
        }
    }

    // ------------------------------------------------------------ Kanada (SEDI, nur Link)

    const val SEDI = "https://www.sedi.ca/sedi/SVTItdController?locale=en_CA"

    // ------------------------------------------------------------ Zuordnung ueber das Yahoo-Symbol

    // Land und Kennung an der Heimatboerse fuer Aktien, die je Aktie geholt werden: IN (NSE-Symbol), HK (Code), AU (ASX-Code, nur Zuordnung, kein Abruf).
    // ADRs und OTC-Kuerzel grosser Werte, deren Insider an der Heimatboerse melden.
    private val ADR = mapOf(
        "TCEHY" to ("HK" to "700"), "TCTZF" to ("HK" to "700"), "BABA" to ("HK" to "9988"), "BABAF" to ("HK" to "9988"),
        "JD" to ("HK" to "9618"), "BIDU" to ("HK" to "9888"), "NTES" to ("HK" to "9999"), "BYDDY" to ("HK" to "1211"),
        "BYDDF" to ("HK" to "1211"), "XIACY" to ("HK" to "1810"), "XIACF" to ("HK" to "1810"), "MPNGY" to ("HK" to "3690"),
        "MPNGF" to ("HK" to "3690"), "LI" to ("HK" to "2015"), "NIO" to ("HK" to "9866"), "XPEV" to ("HK" to "9868"),
        "AAGIY" to ("HK" to "1299"), "LNVGY" to ("HK" to "992"), "GELYY" to ("HK" to "175"), "ANPDY" to ("HK" to "2020"),
        "INFY" to ("IN" to "INFY"), "WIT" to ("IN" to "WIPRO"), "HDB" to ("IN" to "HDFCBANK"), "IBN" to ("IN" to "ICICIBANK"),
        "RDY" to ("IN" to "DRREDDY"), "TTM" to ("IN" to "TATAMOTORS"),
        "BHP" to ("AU" to "BHP"), "WDS" to ("AU" to "WDS"), "JHX" to ("AU" to "JHX"),
    )

    // Seit 5.91 auch die europaeischen Laender aus InsiderEuropa (nach Boersenendung oder ISIN).
    fun boerse(symbol: String, isin: String = ""): Pair<String, String>? {
        val s = symbol.uppercase()
        ADR[s]?.let { return it }
        return when {
            s.endsWith(".NS") -> "IN" to s.removeSuffix(".NS")
            s.endsWith(".BO") -> "IN" to s.removeSuffix(".BO")
            s.endsWith(".HK") -> "HK" to s.removeSuffix(".HK").trimStart('0').ifEmpty { "0" }
            s.endsWith(".AX") -> "AU" to s.removeSuffix(".AX")
            s.endsWith(".SA") -> "BR" to s.removeSuffix(".SA")
            s.endsWith(".TW") -> "TW" to s.removeSuffix(".TW")
            s.endsWith(".KS") -> "KR" to s.removeSuffix(".KS")
            s.endsWith(".KQ") -> "KR" to s.removeSuffix(".KQ")
            s.endsWith(".TO") || s.endsWith(".V") || s.endsWith(".NE") || s.endsWith(".CN") -> "CA" to s.substringBefore('.')
            else -> InsiderEuropa.boerse(s, isin)
        }
    }

    // Laender seit 5.91: Sri Lanka und Oman holt die App je Aktie, Aegypten, Nigeria und Kuwait kommen aus
    // selbst importierten Dateien (RegisterImportWelt).
    val NEU = setOf("LK", "OM", "EG", "NG", "KW", "QA", "KR")

    // Wie boerse, zusaetzlich mit diesen Laendern: Yahoo-Endungen .CM (Colombo, „JKH-N0000.CM“ heisst an der CSE
    // „JKH.N0000“), .CA (Kairo), .KW, .QA, sonst die ISIN (Oman und Nigeria haben bei Yahoo keine Kurse).
    // Der Sitzstaat des Emittenten geht vor der Boerse (InsiderBehoerde): Zweitnotierungen bekommen die Meldungen der
    // Heimatbehoerde. Laender mit eigener Karte (US, DE) und die Landesstaende (SE, FR, NL, CH, GB) liefern null, ihre
    // Meldungen laufen ueber die ISIN. Bei einer Zweitnotierung ist die Kennung die ISIN.
    fun ort(symbol: String, isin: String, katalogLand: String = Catalog.landVon(symbol), gleifLand: String = Gleif.land(isin)): Pair<String, String>? {
        val nachBoerse = ortNachBoerse(symbol, isin)
        val sitz = InsiderBehoerde.sitzland(symbol, isin, katalogLand, gleifLand) ?: return nachBoerse
        // Hinterlegungsscheine mit US-ISIN (ADR) behalten die Heimatboerse
        if (sitz == "US" && ADR.containsKey(symbol.uppercase())) return nachBoerse
        if (sitz in InsiderBehoerde.EIGENE_KARTEN) return null
        if (sitz !in InsiderBehoerde.JE_AKTIE) return nachBoerse
        val kennung = nachBoerse?.takeIf { it.first == sitz }?.second
            ?: if (isin.length == 12) isin.uppercase() else symbol.uppercase().substringBefore('.')
        return sitz to kennung
    }

    // Kette der Behoerden einer Aktie: zuerst der Sitzstaat, dann die Behoerde der Boersenendung, wenn sie eine andere ist
    // (Frontline in Oslo mit Sitz in Zypern: CY, ohne Treffer NO). Leer, wenn die Aktie ueber ein Landesregister oder
    // die SEC laeuft.
    fun kandidaten(symbol: String, isin: String, katalogLand: String = Catalog.landVon(symbol), gleifLand: String = Gleif.land(isin)): List<Pair<String, String>> {
        val erste = ort(symbol, isin, katalogLand, gleifLand) ?: return emptyList()
        return listOfNotNull(erste, ortNachBoerse(symbol, isin)).distinctBy { it.first }
    }

    // Land und Kennung nach Heimatboerse, Yahoo-Endung oder ISIN (Ersatz, wenn der Sitzstaat keine Quelle hat)
    private fun ortNachBoerse(symbol: String, isin: String): Pair<String, String>? {
        boerse(symbol, isin)?.let { return it }
        val s = symbol.uppercase()
        return when {
            s.endsWith(".CM") -> "LK" to s.removeSuffix(".CM").replace('-', '.')
            s.endsWith(".CA") -> "EG" to s.removeSuffix(".CA")
            s.endsWith(".KW") -> "KW" to s.removeSuffix(".KW")
            s.endsWith(".QA") -> "QA" to s.removeSuffix(".QA")
            isin.length == 12 && isin.take(2).uppercase() in setOf("OM", "NG", "LK", "EG", "KW", "QA", "BR") -> isin.take(2).uppercase() to isin.uppercase()
            else -> null
        }
    }

    // Neue Meldungen einer Aktie seit ab (ohne Stand: die letzten 90 Tage, in Hongkong ein Jahr).
    // Ein BSE-Code (Symbol mit .BO) hat keinen Abruf; dafuer gibt es nur importierte Meldungen.
    suspend fun holen(netz: Netz, symbol: String, isin: String, firma: String, heute: java.time.LocalDate, ab: java.time.LocalDate? = null): Pair<String, List<Geschaeft>>? {
        val (land, code) = ort(symbol, isin) ?: return null
        return holenLand(netz, land, code, isin, firma, heute, ab)
    }

    // Wie holen, fuer ein bestimmtes Land der Kette (kandidaten)
    suspend fun holenLand(
        netz: Netz, land: String, code: String, isin: String, firma: String, heute: java.time.LocalDate, ab: java.time.LocalDate? = null, dartSchluessel: String = "",
    ): Pair<String, List<Geschaeft>>? {
        val bis = heute.toString()
        val liste = when (land) {
            // Indien nur aus dem Import der BSE, Hongkong nur als Link (5.94)
            "IN", "HK" -> emptyList()
            "AU" -> emptyList() // nur Import
            // Sri Lanka nur mit CSE-Symbol, Oman nur mit ISIN
            "LK" -> if (code.contains('.') && code.length < 12) cseHolen(netz, code, (ab ?: heute.minusDays(365)).toString()) else emptyList()
            "OM" -> if (isin.length == 12) mcdHolen(netz, isin.uppercase(), bis) else emptyList()
            // Kuwait (5.92) nur mit Boersenkuerzel, ueber den RSS-Dienst
            "KW" -> if (code.length < 12) kwHolen(netz, code, mapOf("User-Agent" to Ersatzabrufe.KENNUNG)) else emptyList()
            // Brasilien: offene Daten der CVM, Zuordnung ueber den Firmennamen
            "BR" -> cvmHolen(netz, firma, ab ?: heute.minusDays(365), heute)
            // Taiwan: Vorab-Anmeldungen von Verkaeufen (TWSE OpenAPI), nur Werte der Haupt-Boerse
            "TW" -> twHolen(netz, code)
            // Suedkorea nur mit dem Schluessel der Person
            "KR" -> dartHolen(netz, code, dartSchluessel, (ab ?: heute.minusDays(365)).toString())
            else -> emptyList()
        } ?: return null
        return land to liste.map { if (it.c.isBlank()) it.copy(c = code) else it }
    }

    // Firmennamen vergleichbar machen („Karur Vysya Bank Ltd“ und „Karur Vysya Bank Limited“).
    fun name(s: String): String = s.lowercase().replace("&", " and ").replace(Regex("[^a-z0-9 ]"), " ")
        .split(' ').filter { it.isNotBlank() && it !in setOf("ltd", "limited", "the", "co", "company", "corp", "corporation", "inc", "plc", "holdings", "holding", "group") }
        .joinToString(" ")

    // Gehoert ein Geschaeft aus dem Landesstand zu dieser Aktie: ueber die Kennung, die ISIN oder in Indien den Namen.
    fun passt(g: Geschaeft, land: String, code: String, isin: String, firma: String): Boolean = when {
        g.c.isNotBlank() && g.c.equals(code, true) -> true
        isin.length == 12 && g.isin == isin -> true
        // Importierte Appendix 3Y (seit 5.91) nennen kein ASX-Kuerzel, nur den Namen
        (land == "IN" || land == "CA" || land == "AU" || land == "BR" || land in NEU) && firma.isNotBlank() -> name(g.e).let { it.isNotEmpty() && it == name(firma) }
        else -> false
    }
}
