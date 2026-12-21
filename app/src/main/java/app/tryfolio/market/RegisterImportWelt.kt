package app.tryfolio.market

import app.tryfolio.market.EuInsider.Geschaeft

// Self-downloaded insider filings of further countries: Egypt (EGX, daily report as PDF), Kuwait (Boursa
// Kuwait, form saved as HTML) and Australia (ASX,
// Appendix 3Y as PDF). The app reads only what the user has saved themselves. Australia (ASX) only via this
// import. Called from RegisterImport.erkennen; null means: no format of this part.
// The app opens the page itself and takes over the file (Android: own browser, desktop: Downloads folder).
// The import reads saved NGX filings. Saving as MHTML (phone) is unpacked. Consob directly via the file address, the
// Bundesanzeiger via the CSV button of the page; the user downloads both themselves.
object RegisterImportWelt {

    // Sources for self-retrieval for the overview in the profile: ID (for the texts), country and page (empty: the app
    // opens no page, the texts describe the way). endungen and
    // muster determine on desktop which new file in the Downloads folder matches the source.
    data class Quelle(
        val id: String, val land: String, val url: String,
        val endungen: List<String> = listOf("pdf", "csv", "xlsx", "html", "htm", "json"), val muster: String = "",
    )

    val QUELLEN = listOf(
        Quelle("sedi", "CA", InsiderWelt.SEDI, endungen = listOf("pdf", "json")),
        Quelle("consob", "IT", CONSOB_DATEI, endungen = listOf("xlsx"), muster = "pncpubbl"),
        Quelle("bund", "DE", BUNDESANZEIGER, endungen = listOf("csv"), muster = "leerverkaeufe"),
        Quelle("fca", "GB", Leerpositionen.FCA_SEITE, endungen = listOf("csv"), muster = "net-short-positions"),
        Quelle("bse", "IN", "https://www.bseindia.com/corporates/Insider_Trading_new.aspx", endungen = listOf("csv")),
        Quelle("egx", "EG", "https://www.egx.com.eg/en/homepage.aspx", endungen = listOf("pdf")),
        Quelle("kw", "KW", "https://www.boursakuwait.com.kw/en/", endungen = listOf("html", "htm")),
        Quelle("pl", "PL", "https://www.gpw.pl", endungen = listOf("pdf")),
        Quelle("li", "LI", "https://www.fma-li.li", endungen = listOf("pdf")),
        Quelle("mt", "MT", "https://www.borzamalta.com.mt", endungen = listOf("pdf")),
        Quelle("asx", "AU", "https://www.asx.com.au/markets/trade-our-cash-market/announcements", endungen = listOf("pdf")),
    )

    // Consob list of net short positions as a file (the page links exactly there)
    const val CONSOB_DATEI = "https://www.consob.it/documents/11973/395154/PncPubbl.xlsx"

    // Bundesanzeiger, net short positions; the CSV is available only via the button of the page (session)
    const val BUNDESANZEIGER = "https://www.bundesanzeiger.de/pub/de/nlp"

    fun recognize(daten: ByteArray, heute: java.time.LocalDate): RegisterImport.Ergebnis? {
        if (daten.size > 4 && String(daten, 0, 4, Charsets.ISO_8859_1) == "%PDF") {
            val zeilen = PdfText.linesFor(daten)
            if (zeilen.isEmpty()) return null
            val text = zeilen.joinToString(" ")
            val dicht = text.lowercase().replace(Regex("\\s+"), "")
            val id = "imp-" + daten.contentHashCode().toUInt().toString(16)
            return when {
                dicht.contains("tradingofinsiders") -> resultOf("EG", parseEgx(zeilen, heute.toString()))
                dicht.contains("sharedealing") && dicht.contains("insider") -> resultOf("NG", listOfNotNull(ngx(text, id)))
                dicht.contains("appendix3y") -> resultOf("AU", listOfNotNull(InsiderWelt.parseAsxFiling(zeilen, InsiderWelt.AsxMeldung(id, heute.toString(), "", ""))
                    ?.copy(q = "")))
                else -> null
            }
        }
        val html = decodeMhtml(daten.toString(Charsets.UTF_8))
        if (!Regex("(?i)<html|<table|<tr").containsMatchIn(html.take(400_000))) return null
        return when {
            html.contains("boursakuwait", true) || html.contains("Boursa Kuwait", true) -> resultOf("KW", parseKuwait(html, "imp-" + daten.contentHashCode().toUInt().toString(16)))
            else -> null
        }
    }

    // Without recognized transactions it stays at the notice that the file is unknown.
    private fun resultOf(land: String, g: List<Geschaeft>): RegisterImport.Ergebnis? =
        if (g.isEmpty()) null else RegisterImport.Ergebnis.Insider(land, g, g.maxOf { it.v.ifBlank { it.d } })

    // Join fragmented numbers from PDF text („16 8 . 9 0“, „2 5 ,000“, „23 / 0 9 /202 6“).
    private fun numbersIn(t: String) = t.replace(Regex("(?<=\\d) (?=\\d)"), "").replace(Regex("(?<=\\d) ?\\. ?(?=\\d)"), ".")
        .replace(Regex("(?<=\\d) ?, ?(?=\\d{3}(?!\\d))"), ",").replace(Regex("(?<=\\d) ?/ ?(?=\\d)"), "/")

    // ------------------------------------------------------------ Nigeria (NGX)

    // Form modeled on the EU Market Abuse Regulation: name, position, issuer, ISIN, type, volume, price,
    // day. The fields are read between the labels; fragmented words („Purcha s e“) count when joined together.
    fun ngx(text: String, id: String): Geschaeft? {
        val t = numbersIn(text.replace(Char(0xA0), ' ').replace(Regex("[‐-—]"), "-").replace(Regex("\\s+"), " "))
        fun fieldOf(von: String, bis: String) = Regex("(?i)$von\\s*(.+?)\\s*(?:$bis)").find(t)?.groupValues?.get(1)?.trim(' ', ':', '-').orEmpty()
        val name = fieldOf("details of the director\\s*/\\s*insider\\s*(?:\\d\\.|[a-f]\\)?)?\\s*name", "\\b2\\.|reason for the notification").take(80)
        if (name.isBlank()) return null
        val position = fieldOf("position\\s*/\\s*status", "\\bb\\)|initial notification").take(120)
        val firma = fieldOf("details of the issuer\\s*(?:[a-f]\\))?\\s*name", "\\bb\\)|legal entity").take(100)
        val isin = Regex("ISIN\\s*:?\\s*(NG[A-Z0-9]{10})").find(t)?.groupValues?.get(1).orEmpty()
        val natur = fieldOf("nature of the transaction", "\\bc\\)|price\\s*\\(s\\)").lowercase().replace(" ", "")
        val art = when {
            Regex("purchase|buy|acqui").containsMatchIn(natur) -> "K"
            Regex("sale|sell|dispos").containsMatchIn(natur) -> "V"
            else -> "S"
        }
        val menge = Regex("(?i)aggregated volume\\s*:?\\s*([\\d,]+)").find(t)?.groupValues?.get(1)?.let { InsiderQuellen.numberFrom(it) }
            ?: Regex("(?i)([\\d,]{2,})\\s*(?:units|shares|ordinary)").findAll(fieldOf("price\\s*\\(s\\)\\s*and\\s*volume\\s*\\(s\\)", "aggregate")).mapNotNull { InsiderQuellen.numberFrom(it.groupValues[1]) }.sum().takeIf { it > 0 }
            ?: return null
        val nachMenge = t.substringAfter("ggregated volume", t.substringAfter("ggregate", ""))
        val preis = Regex("(?:\\bN|NGN|₦)\\s?(\\d[\\d,]*(?:\\.\\d+)?)").find(nachMenge)?.groupValues?.get(1)?.let { InsiderQuellen.numberFrom(it) }
            ?: Regex("(?:@|at)\\s*(?:\\bN|NGN|₦)\\s?(\\d[\\d,]*(?:\\.\\d+)?)").find(t)?.groupValues?.get(1)?.let { InsiderQuellen.numberFrom(it) } ?: 0.0
        // „Date (s) of Transact i on“, „2 October , 2026“
        val datum = InsiderQuellen.dayOf(fieldOf("date\\s*\\(?\\s*s?\\s*\\)?\\s*of\\s*transact\\s*i\\s*on", "\\bf\\)|place of transaction").replace(Regex("\\s+,"), ","))
            .ifEmpty { InsiderQuellen.dayOf(t) }
        val r = when {
            Regex("(?i)chairman|managing director|chief executive|\\bceo\\b|\\bcfo\\b|chief financial").containsMatchIn(position) -> "S"
            Regex("(?i)non[- ]?executive|director").containsMatchIn(position) -> "A"
            else -> "F"
        }
        return Geschaeft(
            e = firma, isin = isin, p = InsiderQuellen.wholeNumber(name), r = r, t = position, i = "Aktie", art = art, d = datum, v = datum,
            n = menge, preis = if (art != "S") preis else 0.0, wert = if (art != "S") preis * menge else 0.0, w = "NGN", id = "NGX-$id",
        )
    }

    // ------------------------------------------------------------ Egypt (EGX)

    // Daily report „Trading of Insiders, Major Shareholders & Their Related Parties“: per transaction company, person,
    // relationship, type (Buy/Sell), volume and price. A row is recognized by its type; the texts before are company,
    // person and relationship, the numbers after are volume and price.
    fun parseEgx(zeilen: List<String>, heute: String): List<Geschaeft> {
        val z = zeilen.map { numbersIn(it.replace(Regex("\\s+"), " ").trim()) }.filter { it.isNotEmpty() }
        val stand = z.take(30).firstNotNullOfOrNull { InsiderQuellen.dayOf(it).ifEmpty { null } } ?: heute
        val arten = z.indices.filter { Regex("(?i)^(buy|sell|purchase|sale)$").matches(z[it]) }
        val aus = mutableListOf<Geschaeft>()
        for ((k, i) in arten.withIndex()) {
            val start = if (k == 0) maxOf(0, i - 4) else maxOf(arten[k - 1] + 1, i - 4)
            val texte = z.subList(start, i).filter { s -> s.any { it.isLetter() } && InsiderQuellen.dayOf(s).isEmpty() }.takeLast(3)
            val ende = arten.getOrNull(k + 1)?.let { minOf(it, i + 6) } ?: minOf(z.size, i + 6)
            val danach = z.subList(i + 1, ende)
            val zahlen = danach.filter { Regex("^[\\d,]+(\\.\\d+)?$").matches(it) }.mapNotNull { InsiderQuellen.numberFrom(it) }
            val n = zahlen.firstOrNull { it >= 1 && it % 1.0 == 0.0 } ?: continue
            val preis = zahlen.drop(1).firstOrNull() ?: 0.0
            val tag = danach.firstNotNullOfOrNull { InsiderQuellen.dayOf(it).ifEmpty { null } } ?: stand
            val art = if (Regex("(?i)buy|purchase").matches(z[i])) "K" else "V"
            val firma = texte.getOrNull(0).orEmpty()
            val person = texte.getOrNull(1) ?: continue
            val beziehung = texte.getOrNull(2).orEmpty()
            aus += Geschaeft(
                e = firma, isin = Regex("EG[A-Z0-9]{10}").find(firma)?.value.orEmpty(), p = person,
                r = if (Regex("(?i)board|chairman|director|ceo|managing").containsMatchIn(beziehung)) "A" else "N", t = beziehung,
                i = "Aktie", art = art, d = tag, v = stand, n = n, preis = preis, wert = n * preis, w = "EGP",
                id = "EGX-" + (firma + person + tag + n + art).hashCode().toUInt().toString(16),
            )
        }
        return aus
    }

    // Page saved as MHTML (browser on the phone): decode quoted-printable, otherwise unchanged.
    fun decodeMhtml(text: String): String {
        if (!text.contains("Content-Transfer-Encoding: quoted-printable", true)) return text
        val roh = text.replace(Regex("=\r?\n"), "")
        val aus = java.io.ByteArrayOutputStream(roh.length)
        var i = 0
        while (i < roh.length) {
            val c = roh[i]
            val hex = if (c == '=' && i + 2 < roh.length) roh.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) { aus.write(hex); i += 3 } else { aus.write(c.toString().toByteArray(Charsets.UTF_8)); i++ }
        }
        return aus.toString("UTF-8")
    }

    // ------------------------------------------------------------ Kuwait (Boursa Kuwait)

    // Label and value of a form: table rows and fields become lines, a known label
    // takes the text after it (in the same line after the colon or the next line).
    fun formOf(html: String): Map<String, String> {
        val muster = listOf(
            "firma" to "company name|issuer|listed company|company",
            "symbol" to "symbol|ticker|stock code|security code",
            "name" to "insider name|name of (?:the )?insider|insider'?s name|name",
            "position" to "position|title|relationship|capacity",
            "art" to "transaction type|type of (?:the )?transaction|nature of (?:the )?transaction|buy\\s*/\\s*sell",
            "tag" to "transaction date|date of (?:the )?transaction|trade date|date",
            "menge" to "number of shares|no\\. of shares|quantity|volume",
            "preis" to "average price|price per share|price",
            "wert" to "total value|value|amount",
        )
        val zeilen = InsiderQuellen.htmlToLines(html)
        val aus = LinkedHashMap<String, String>()
        for ((i, z) in zeilen.withIndex()) {
            for ((k, m) in muster) {
                if (aus.containsKey(k)) continue
                val r = Regex("(?i)^(?:$m)\\s*:?\\s*(.*)$").find(z) ?: continue
                val rest = r.groupValues[1].trim()
                val wert = if (rest.isNotEmpty()) rest else zeilen.getOrNull(i + 1)?.takeIf { n -> muster.none { Regex("(?i)^(?:${it.second})\\s*:?$").matches(n) } }.orEmpty()
                if (wert.isNotBlank()) { aus[k] = wert; break }
            }
        }
        return aus
    }

    // Single form „Insider Disclosures“, saved in the browser as HTML. Prices in Kuwait are often in fils
    // (1/1000 dinar): a price over 20 counts as fils.
    fun parseKuwait(html: String, id: String): List<Geschaeft> {
        val f = formOf(html)
        val name = f["name"]?.takeIf { it.isNotBlank() } ?: return emptyList()
        val n = f["menge"]?.let { InsiderQuellen.numberFrom(it) } ?: return emptyList()
        if (n <= 0) return emptyList()
        val art = f["art"].orEmpty().lowercase().let { a -> when { Regex("buy|purchase|acqui").containsMatchIn(a) -> "K"; Regex("sell|sale|dispos").containsMatchIn(a) -> "V"; else -> "S" } }
        val roh = f["preis"]?.let { InsiderQuellen.numberFrom(it) } ?: 0.0
        val preis = if (roh > 20) roh / 1000 else roh
        val wert = f["wert"]?.let { InsiderQuellen.numberFrom(it) }?.takeIf { it > 0 } ?: (preis * n)
        val tag = InsiderQuellen.dayOf(f["tag"].orEmpty())
        val position = f["position"].orEmpty()
        return listOf(
            Geschaeft(
                e = f["firma"].orEmpty(), isin = "", p = name, r = if (Regex("(?i)chairman|ceo|chief executive|managing").containsMatchIn(position)) "S" else if (Regex("(?i)board|director").containsMatchIn(position)) "A" else "F",
                t = position, i = "Aktie", art = art, d = tag, v = tag, n = n, preis = if (art != "S") preis else 0.0, wert = if (art != "S") wert else 0.0, w = "KWD",
                id = "KW-$id", c = f["symbol"].orEmpty().uppercase(),
            ),
        ).filter { it.d.isNotEmpty() }
    }
}
