package app.tryfolio.market

import app.tryfolio.market.EuInsider.Geschaeft
import app.tryfolio.engine.findAllSparingly

// Register data that the user downloads themselves and imports into the app. None of it is in the program, the data
// stays on the device. Recognized are the full list of the BSE (India, CSV), the table of Consob (Italy,
// XLSX), register files in the app's format (JSON, e.g. converted from SEDI weekly reports) and since 5.91 filings
// under Art. 19 MAR as PDF.
object RegisterImport {
    sealed class Ergebnis {
        data class Insider(val land: String, val geschaefte: List<Geschaeft>, val stand: String) : Ergebnis()
        // offen: only the current positions of a complete list (Bundesanzeiger), to extend the history
        data class Leer(val datei: Leerpositionen.Datei, val offen: Map<String, Pair<String, List<Leerpositionen.Position>>>? = null) : Ergebnis()
        data class Unbekannt(val pdf: Boolean) : Ergebnis()
        // Aggregate list of the FCA (5.94), current or earlier
        data class Fca(val text: String, val historisch: Boolean) : Ergebnis()
    }

    fun recognize(daten: ByteArray, heute: java.time.LocalDate): Ergebnis {
        // Egypt, Nigeria, Kuwait and Appendix 3Y (since 5.91, separate file)
        RegisterImportWelt.recognize(daten, heute)?.let { return it }
        if (daten.size > 4 && String(daten, 0, 4, Charsets.ISO_8859_1) == "%PDF") return parseMarPdf(daten) ?: Ergebnis.Unbekannt(pdf = true)
        if (daten.size > 2 && daten[0] == 'P'.code.toByte() && daten[1] == 'K'.code.toByte()) {
            val b = xlsx(daten)
            if (b.keys.any { it.contains("Current", true) } && b.keys.any { it.contains("Historic", true) }) {
                return Ergebnis.Leer(parseConsob(b, heute))
            }
            return Ergebnis.Unbekannt(pdf = false)
        }
        val text = daten.toString(Charsets.UTF_8).trimStart(Char(0xFEFF))
        if (text.trimStart().startsWith("{")) {
            EuInsider.readFrom(text)?.takeIf { it.geschaefte.isNotEmpty() }?.let { return Ergebnis.Insider(it.land, it.geschaefte, it.stand) }
            Leerpositionen.readFrom(text)?.takeIf { it.titel.isNotEmpty() }?.let { return Ergebnis.Leer(it) }
        }
        // FCA, aggregated net short positions (self-downloaded)
        if (text.startsWith("Name of Company,International Securities Identification Number")) {
            return Ergebnis.Fca(text, historisch = text.lineSequence().first().contains("became historical", true))
        }
        // Bundesanzeiger, net short positions
        if (text.startsWith("\"Positionsinhaber\"")) {
            Leerpositionen.parseBundesanzeiger(text, heute)?.let { (d, offen) -> return Ergebnis.Leer(d, offen) }
        }
        if (text.startsWith("Security Code")) {
            val g = parseBseDeals(text, heute.minusDays(365).toString())
            return Ergebnis.Insider("IN", g, g.maxOfOrNull { it.v.ifBlank { it.d } }.orEmpty())
        }
        return Ergebnis.Unbekannt(pdf = false)
    }

    // ------------------------------------------------------------ Filings under Art. 19 MAR as PDF (since 5.91)

    // Forms of a self-downloaded PDF (e.g. from Poland, Liechtenstein, Malta or Croatia), also several
    // in one file. The country follows the ISIN; the state stays unchanged.
    fun parseMarPdf(daten: ByteArray): Ergebnis.Insider? {
        val zeilen = MarFormular.pdfLines(daten)
        if (!MarFormular.isMarForm(zeilen)) return null
        val id = "PDF-" + java.security.MessageDigest.getInstance("SHA-1").digest(daten).take(8).joinToString("") { "%02x".format(it) }
        val g = MarFormular.readFrom(zeilen, MarFormular.Meldung(id)).filter { it.isin.length == 12 }
        if (g.isEmpty()) return null
        val isin = g.groupingBy { it.isin.take(2) }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        val land = EuInsider.countryForIsin(isin + "0000000000").takeIf { it != null && it != "CH" } ?: isin
        return Ergebnis.Insider(land, g, "")
    }

    // ------------------------------------------------------------ BSE (India)

    private val MONATE = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    private fun dayOf(s: String): String {
        val m = Regex("^(\\d{1,2})[ -]([A-Za-z]{3})[ -](\\d{4})$").find(s.trim()) ?: return ""
        val mon = MONATE.indexOf(m.groupValues[2].lowercase()) + 1
        if (mon == 0) return ""
        return "%s-%02d-%02d".format(m.groupValues[3], mon, m.groupValues[1].toInt())
    }

    private fun roleOf(kategorie: String): String {
        val k = kategorie.lowercase()
        return when {
            "relative" in k -> "N"
            "kmp" in k || "key managerial" in k -> "S"
            "promoter" in k && "director" in k -> "S"
            "director" in k -> "A"
            "promoter" in k || "trust" in k || "connected" in k -> "N"
            else -> "F"
        }
    }

    // Full list „Download All Records“ (SEBI PIT): purchase or sale only on the exchange, pledges are dropped.
    fun parseBseDeals(text: String, ab: String): List<Geschaeft> {
        val zeilen = app.tryfolio.engine.TradeRepublicImport.csv(text, ',')
        val kopf = zeilen.firstOrNull()?.map { it.trim() } ?: return emptyList()
        fun i(teil: String) = kopf.indexOfFirst { it.startsWith(teil, true) }
        val iCode = i("Security Code"); val iName = i("Security Name"); val iPerson = i("Name of Person"); val iKat = i("Category of person")
        val iTyp = i("Type of Securities Acquired"); val iMenge = i("Number of Securities Acquired"); val iWert = i("Value")
        val iArt = i("Transaction Type"); val iVon = i("Date of acquisition of shares/sale of shares/Date of Allotment(From")
        val iMeldung = i("Date of Intimation"); val iModus = i("Mode of Acquisition"); val iOrt = i("Exchange on which")
        if (listOf(iCode, iName, iPerson, iMenge, iWert, iArt, iVon).any { it < 0 }) return emptyList()
        val aus = LinkedHashMap<String, Geschaeft>()
        for (z in zeilen.drop(1)) {
            fun f(k: Int) = z.getOrNull(k)?.trim().orEmpty()
            val artRoh = f(iArt).lowercase()
            if (artRoh !in setOf("acquisition", "disposal", "buy", "sell", "sale")) continue
            val d = dayOf(f(iVon)).ifEmpty { dayOf(f(iMeldung)) }
            if (d.isEmpty() || d < ab) continue
            val n = f(iMenge).replace(",", "").toDoubleOrNull() ?: continue
            if (n <= 0) continue
            val wert = f(iWert).replace(",", "").toDoubleOrNull() ?: 0.0
            val modus = f(iModus).lowercase()
            val person = f(iPerson).replace(Regex("\\s+"), " ")
            val markt = modus in setOf("market purchase", "market sale", "market", "block deal")
            val plan = "trust" in person.lowercase() && Regex("esop|esos|employee|welfare|benefit|stock option|incentive").containsMatchIn(person.lowercase())
            val art = when {
                !markt || plan || wert <= 0 -> "S"
                artRoh == "acquisition" || artRoh == "buy" -> "K"
                else -> "V"
            }
            val typ = f(iTyp)
            val code = f(iCode)
            val g = Geschaeft(
                e = f(iName).replace(Regex("\\s+"), " "), isin = "", p = person, r = roleOf(f(iKat)), t = f(iKat),
                i = if (typ.equals("Equity", true) || typ.equals("Equity Shares", true)) "Aktie" else typ, art = art, d = d, v = dayOf(f(iMeldung)),
                n = n, preis = if (art != "S") wert / n else 0.0, wert = if (art != "S") wert else 0.0, w = "INR", o = f(iOrt),
                id = "BSE-$code-${(person + d + n + artRoh + wert).hashCode().toUInt().toString(16)}",
                q = "https://www.bseindia.com/corporates/Insider_Trading_new.aspx", c = code,
            )
            aus[g.id] = g
        }
        return aus.values.toList()
    }

    // ------------------------------------------------------------ Consob (Italy)

    // Sheets of an XLSX file as rows of texts (shared strings resolved).
    fun xlsx(daten: ByteArray): Map<String, List<List<String>>> {
        val teile = HashMap<String, String>()
        java.util.zip.ZipInputStream(daten.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name.endsWith(".xml") || e.name.endsWith(".rels")) teile[e.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        fun decodeHtmlEntities(s: String) = InsiderQuellen.entitiesOf(s)
        val texte = Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(teile["xl/sharedStrings.xml"].orEmpty())
            .map { si -> Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(si.groupValues[1]).joinToString("") { decodeHtmlEntities(it.groupValues[1]) } }.toList()
        val rels = Regex("<Relationship [^>]*Id=\"([^\"]+)\"[^>]*Target=\"([^\"]+)\"").findAll(teile["xl/_rels/workbook.xml.rels"].orEmpty())
            .associate { it.groupValues[1] to it.groupValues[2].removePrefix("/").let { t -> if (t.startsWith("xl/")) t else "xl/$t" } }
        val aus = LinkedHashMap<String, List<List<String>>>()
        for (b in Regex("<sheet [^>]*name=\"([^\"]+)\"[^>]*r:id=\"([^\"]+)\"").findAll(teile["xl/workbook.xml"].orEmpty())) {
            val xml = teile[rels[b.groupValues[2]]] ?: continue
            val zeilen = Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(xml).map { row ->
                val zeile = ArrayList<String>()
                for (c in Regex("<c r=\"([A-Z]+)\\d+\"([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1])) {
                    val spalte = c.groupValues[1].fold(0) { a, ch -> a * 26 + (ch - 'A' + 1) } - 1
                    while (zeile.size < spalte) zeile.add("")
                    val innen = c.groupValues[3]
                    val v = Regex("<v>(.*?)</v>").find(innen)?.groupValues?.get(1).orEmpty()
                    zeile.add(when {
                        "t=\"s\"" in c.groupValues[2] -> texte.getOrElse(v.toIntOrNull() ?: -1) { "" }
                        "t=\"inlineStr\"" in c.groupValues[2] -> Regex("<t[^>]*>(.*?)</t>").findAll(innen).joinToString("") { decodeHtmlEntities(it.groupValues[1]) }
                        else -> decodeHtmlEntities(v)
                    })
                }
                zeile
            }.toList()
            aus[decodeHtmlEntities(b.groupValues[1])] = zeilen
        }
        return aus
    }

    private fun excelDay(v: String): String =
        v.toDoubleOrNull()?.let { java.time.LocalDate.of(1899, 12, 30).plusDays(it.toLong()).toString() }
            ?: Regex("^(\\d{2})/(\\d{2})/(\\d{4})").find(v.trim())?.let { "${it.groupValues[3]}-${it.groupValues[2]}-${it.groupValues[1]}" }.orEmpty()

    // Open positions and weekly totals of the last year as for Sweden (Leerpositionen.fortschreiben).
    fun parseConsob(b: Map<String, List<List<String>>>, heute: java.time.LocalDate): Leerpositionen.Datei {
        data class Z(val h: String, val e: String, val isin: String, val r: Double, val d: String)
        fun readFrom(blatt: List<List<String>>) = blatt.mapNotNull { z ->
            if (z.size < 7 || z[4].trim().length != 12) return@mapNotNull null
            val r = z[5].replace(',', '.').toDoubleOrNull() ?: return@mapNotNull null
            val d = excelDay(z[6]).ifEmpty { return@mapNotNull null }
            Z(z[0].trim(), z[2].trim(), z[4].trim().uppercase(), r, d)
        }
        val aktuell = readFrom(b.entries.firstOrNull { it.key.contains("Current", true) }?.value.orEmpty())
        val historisch = readFrom(b.entries.firstOrNull { it.key.contains("Historic", true) }?.value.orEmpty())
        val stand = b.entries.firstOrNull { it.key.contains("Pubb", true) }?.value.orEmpty().firstNotNullOfOrNull { z -> z.firstOrNull()?.let { excelDay(it) }?.takeIf { it.isNotEmpty() } }
            ?: heute.toString()
        val bis = java.time.LocalDate.parse(stand)
        val tage = (Leerpositionen.WOCHEN downTo 0).map { bis.minusDays(7L * it).toString() }
        val namen = HashMap<String, String>()
        val reihen = HashMap<Pair<String, String>, MutableList<Pair<String, Double>>>()
        for (z in historisch + aktuell) {
            namen[z.isin] = z.e
            reihen.getOrPut(z.isin to z.h.lowercase()) { mutableListOf() }.add(z.d to z.r)
        }
        val offenePaare = aktuell.filter { it.r > 0 }.map { it.isin to it.h.lowercase() }.toSet()
        val summen = HashMap<String, DoubleArray>()
        for ((paar, liste) in reihen) {
            liste.sortBy { it.first }
            // Positions no longer open without a closing report end after their last report
            if (paar !in offenePaare && liste.last().second > 0) liste.add(java.time.LocalDate.parse(liste.last().first).plusDays(1).toString() to 0.0)
            val s = summen.getOrPut(paar.first) { DoubleArray(tage.size) }
            tage.forEachIndexed { j, t -> liste.lastOrNull { it.first <= t }?.let { s[j] += it.second } }
        }
        val offen = aktuell.filter { it.r > 0 }.groupBy { it.isin }
        val titel = summen.mapNotNull { (isin, s) ->
            val pos = offen[isin].orEmpty().sortedByDescending { it.r }.map { Leerpositionen.Position(it.h, it.r, it.d) }
            s[s.lastIndex] = pos.sumOf { it.r }
            if (pos.isEmpty() && s.all { it == 0.0 }) null
            else isin to Leerpositionen.Titel(namen[isin].orEmpty(), pos, tage.indices.map { Leerpositionen.Punkt(tage[it], Math.round(s[it] * 100) / 100.0) })
        }.toMap()
        return Leerpositionen.Datei(stand = stand, titel = titel, land = "IT")
    }
}
