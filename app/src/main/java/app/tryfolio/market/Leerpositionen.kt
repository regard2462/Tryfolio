package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import app.tryfolio.engine.findAllSparingly

// Net short positions (since 5.8). France: the list of the Autorite des marches financiers (AMF) on
// data.gouv.fr (Licence Ouverte 2.0); under the EU Short Selling Regulation every position from 0.5 % of the share capital
// is published with its holder. A snapshot ships with the app (tools/amf/holen.py, assets/copytrading/leerpositionen_fr.json);
// it computes newer data from the file with the same evaluation.
// Since 5.9 also Sweden (Blankningsregister of Finansinspektionen, open data; snapshot with yearly history from
// tools/fi_blankning/holen.py, the app fetches the current positions afterwards) and the United Kingdom (FCA, since July 2026 only
// the total per stock without holders; only at runtime from fca.org.uk, nothing shipped).
object Leerpositionen {
    const val ADRESSE = "https://www.data.gouv.fr/api/1/datasets/r/c2539d1c-8531-4937-9cba-3bd8e9786cc5"
    const val FI_AKTUELL = "https://www.fi.se/BlankningsRegister/GetAktuellFile"
    // FCA (loaded by the user): page with both lists
    const val FCA_SEITE = "https://www.fca.org.uk/markets/short-selling/notification-disclosure-net-short-positions"
    const val WOCHEN = 52

    // Countries with their own list: FR (AMF), SE (FI), GB (FCA, imported by the user), IT (Consob, only imported
    // by the user: PncPubbl.xlsx), DE (Bundesanzeiger, imported by the user),
    // NO (Finanstilsynet, Short Sale Register, the app fetches the list at most once a day).
    val LAENDER = listOf("FR", "SE", "GB", "IT", "DE", "NO")

    // Countries whose list could carry a stock with this ISIN (for loading before it is known).
    fun countryForIsin(isin: String): String? = when (isin.take(2)) {
        "FR" -> "FR"
        "SE" -> "SE"
        "GB", "JE", "GG", "IM" -> "GB"
        "IT" -> "IT"
        "DE" -> "DE"
        "NO" -> "NO"
        else -> null
    }

    // Holder, share of the share capital in percent, start of the position (YYYY-MM-DD).
    @Serializable
    data class Position(val h: String, val r: Double, val d: String)

    // Total of the published positions on day t.
    @Serializable
    data class Punkt(val t: String, val s: Double)

    // gesamt: published total if the list names no holders (FCA).
    @Serializable
    data class Titel(val e: String, val positionen: List<Position> = emptyList(), val verlauf: List<Punkt> = emptyList(), val gesamt: Double? = null) {
        val summe: Double get() = gesamt ?: positionen.sumOf { it.r }
    }

    @Serializable
    data class Datei(val stand: String = "", val titel: Map<String, Titel> = emptyMap(), val abgerufen: Long = 0L, val land: String = "FR")

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // Open positions per stock and the weekly totals of the last year up to heute (YYYY-MM-DD).
    fun evaluate(text: String, heute: java.time.LocalDate): Map<String, Titel> {
        val zeilen = app.tryfolio.engine.TradeRepublicImport.csv(text.trimStart('\uFEFF'), ';')
        val kopf = zeilen.firstOrNull()?.map { it.trim() } ?: return emptyMap()
        val iH = kopf.indexOf("Detenteur de la position courte nette")
        val iE = kopf.indexOf("Emetteur / issuer")
        val iR = kopf.indexOf("Ratio")
        val iIsin = kopf.indexOf("code ISIN")
        val iBeginn = kopf.indexOf("Date de debut position")
        val iEnde = kopf.indexOf("Date de fin de publication position")
        val indizes = listOf(iH, iE, iR, iIsin, iBeginn, iEnde)
        if (indizes.any { it < 0 }) return emptyMap()
        val grenze = heute.minusDays(7L * WOCHEN + 7).toString()
        data class Meldung(val beginn: String, val r: Double, val ende: String)
        val reihen = HashMap<Pair<String, String>, MutableList<Meldung>>()
        val namen = HashMap<String, String>()
        for (z in zeilen.drop(1)) {
            if (z.size <= indizes.max()) continue
            val ende = z[iEnde].trim()
            if (ende.isNotEmpty() && ende < grenze) continue
            val r = z[iR].trim().replace(',', '.').toDoubleOrNull() ?: continue
            val isin = z[iIsin].trim()
            namen[isin] = z[iE].trim()
            reihen.getOrPut(isin to z[iH].trim()) { mutableListOf() }.add(Meldung(z[iBeginn].trim().take(10), r, ende))
        }
        val tage = (WOCHEN downTo 0).map { heute.minusDays(7L * it).toString() }
        val positionen = HashMap<String, MutableList<Position>>()
        val summen = HashMap<String, DoubleArray>()
        for ((schluessel, liste) in reihen) {
            val (isin, halter) = schluessel
            liste.sortWith(compareBy<Meldung> { it.beginn }.thenBy { it.r }.thenBy { it.ende })
            val s = summen.getOrPut(isin) { DoubleArray(tage.size) }
            tage.forEachIndexed { j, tag ->
                val m = liste.lastOrNull { it.beginn <= tag } ?: return@forEachIndexed
                if (m.ende.isEmpty() || m.ende > tag) s[j] += m.r
            }
            val letzte = liste.last()
            if (letzte.ende.isEmpty()) positionen.getOrPut(isin) { mutableListOf() }.add(Position(halter, letzte.r, letzte.beginn))
        }
        return summen.mapNotNull { (isin, s) ->
            val offen = positionen[isin].orEmpty().sortedByDescending { it.r }
            if (offen.isEmpty() && s.all { it == 0.0 }) return@mapNotNull null
            isin to Titel(namen[isin].orEmpty(), offen, tage.mapIndexed { j, t -> Punkt(t, Math.round(s[j] * 100) / 100.0) })
        }.toMap()
    }

    private fun weekdaysFrom(heute: java.time.LocalDate) = (WOCHEN downTo 0).map { heute.minusDays(7L * it).toString() }

    private fun roundToCents(v: Double) = Math.round(v * 100) / 100.0

    // ------------------------------------------------------------ Norway (Finanstilsynet, Short Sale Register)

    // Whole list as JSON (about 2.5 MB): per stock the events with day, total and open positions, the latest first
    const val NO_AKTUELL = "https://ssr.finanstilsynet.no/api/v2/instruments/export-json"

    private class NoEreignis(val tag: String, val summe: Double, val positionen: List<Position>)

    // Positions are those of the latest event. The total per week of the last year is that of the last event up to
    // that day (before it and after the last position is closed 0). Stocks without a position in the whole year are missing.
    fun parseNorwayShorts(text: String, heute: java.time.LocalDate): Map<String, Titel> {
        val liste = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyMap()
        val tage = weekdaysFrom(heute)
        val ergebnis = HashMap<String, Titel>()
        for (el in liste) {
            val o = el as? JsonObject ?: continue
            val isin = (o["isin"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (isin.length != 12) continue
            val ereignisse = (o["events"] as? JsonArray).orEmpty().mapNotNull { e ->
                val eo = e as? JsonObject ?: return@mapNotNull null
                val tag = (eo["date"] as? JsonPrimitive)?.content?.take(10)?.takeIf { it.length == 10 } ?: return@mapNotNull null
                val summe = (eo["shortPercent"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val pos = (eo["activePositions"] as? JsonArray).orEmpty().mapNotNull { p ->
                    val po = p as? JsonObject ?: return@mapNotNull null
                    val halter = (po["positionHolder"] as? JsonPrimitive)?.content?.trim().orEmpty()
                    val r = (po["shortPercent"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                    if (halter.isEmpty()) null else Position(halter, r, (po["date"] as? JsonPrimitive)?.content?.take(10).orEmpty())
                }
                NoEreignis(tag, summe, pos)
            }.sortedBy { it.tag }
            val letztes = ereignisse.lastOrNull() ?: continue
            val offen = letztes.positionen.sortedByDescending { it.r }
            val verlauf = tage.map { t -> Punkt(t, roundToCents(ereignisse.lastOrNull { it.tag <= t }?.summe ?: 0.0)) }
            if (offen.isEmpty() && verlauf.all { it.s == 0.0 }) continue
            ergebnis[isin] = Titel((o["issuerName"] as? JsonPrimitive)?.content?.trim().orEmpty(), offen, verlauf)
        }
        return ergebnis
    }

    // ------------------------------------------------------------ United Kingdom (FCA)

    private fun fcaDate(s: String): String = s.trim().split('/').takeIf { it.size == 3 }?.let { (t, m, j) -> "$j-${m.padStart(2, '0')}-${t.padStart(2, '0')}" }.orEmpty()

    // Total per stock from the current and the former list of the FCA: current value and weekly values of the last year.
    fun evaluateFca(aktuell: String, historisch: String?, heute: java.time.LocalDate): Map<String, Titel> {
        data class Stand(val von: String, val bis: String, val r: Double)
        val reihen = HashMap<String, MutableList<Stand>>()
        val namen = HashMap<String, String>()
        val jetzt = HashMap<String, Double>()
        for (z in app.tryfolio.engine.TradeRepublicImport.csv(aktuell.trimStart(Char(0xFEFF)), ',').drop(1)) {
            if (z.size < 4) continue
            val isin = z[1].trim()
            val r = z[2].trim().toDoubleOrNull() ?: continue
            val von = fcaDate(z[3])
            if (von.isEmpty()) continue
            namen[isin] = z[0].trim()
            jetzt[isin] = r
            reihen.getOrPut(isin) { mutableListOf() }.add(Stand(von, "9999-12-31", r))
        }
        if (historisch != null) {
            for (z in app.tryfolio.engine.TradeRepublicImport.csv(historisch.trimStart(Char(0xFEFF)), ',').drop(1)) {
                if (z.size < 5) continue
                val isin = z[1].trim()
                val r = z[2].trim().toDoubleOrNull() ?: continue
                val von = fcaDate(z[3])
                if (von.isEmpty()) continue
                val bis = fcaDate(z[4])
                if (bis.isEmpty()) continue
                namen.putIfAbsent(isin, z[0].trim())
                reihen.getOrPut(isin) { mutableListOf() }.add(Stand(von, bis, r))
            }
        }
        val tage = weekdaysFrom(heute)
        return reihen.mapNotNull { (isin, liste) ->
            val werte = tage.map { tag -> liste.filter { it.von <= tag && it.bis > tag }.maxByOrNull { it.von }?.r ?: 0.0 }
            val g = jetzt[isin]
            if (g == null && werte.all { it == 0.0 }) return@mapNotNull null
            isin to Titel(namen[isin].orEmpty(), verlauf = tage.mapIndexed { j, t -> Punkt(t, roundToCents(if (j == tage.lastIndex) g ?: 0.0 else werte[j])) }, gesamt = g ?: 0.0)
        }.toMap()
    }

    // ------------------------------------------------------------ Sweden (FI)

    // Rows of the first table of an OpenDocument spreadsheet as texts; number cells with their numeric value.
    fun odsRows(ods: ByteArray): List<List<String>> {
        val xml = java.util.zip.ZipInputStream(ods.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.firstOrNull { it.name == "content.xml" } ?: return emptyList()
            zip.readBytes().decodeToString().trimStart(Char(0xFEFF))
        }
        val zeile = Regex("<table:table-row[^>]*?(?:/>|>(.*?)</table:table-row>)", RegexOption.DOT_MATCHES_ALL)
        val zelle = Regex("<table:(?:covered-)?table-cell([^>]*?)(?:/>|>(.*?)</table:(?:covered-)?table-cell>)", RegexOption.DOT_MATCHES_ALL)
        val absatz = Regex("<text:p[^>]*>(.*?)</text:p>", RegexOption.DOT_MATCHES_ALL)
        val marke = Regex("<[^>]+>")
        fun attr(a: String, name: String) = Regex("$name=\"([^\"]*)\"").find(a)?.groupValues?.get(1)
        return zeile.findAllSparingly(xml).map { z ->
            val aus = mutableListOf<String>()
            for (c in zelle.findAll(z.groupValues[1])) {
                val a = c.groupValues[1]
                val n = (attr(a, "table:number-columns-repeated")?.toIntOrNull() ?: 1).coerceAtMost(20)
                val wert = attr(a, "office:value") ?: attr(a, "office:date-value")
                    ?: absatz.findAll(c.groupValues[2]).joinToString(" ") { unescapeOdsText(it.groupValues[1].replace(marke, "")) }
                repeat(n) { aus.add(wert) }
            }
            aus
        }.toList()
    }

    private fun unescapeOdsText(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    private fun parseFinnishPercent(s: String): Double? {
        val t = s.replace(Char(0xA0), ' ').trim()
        if (t.startsWith("<")) return 0.0
        return t.replace(',', '.').toDoubleOrNull()
    }

    // Open positions from 0.5 % from the FI's current file, per ISIN.
    fun currentFinnishShorts(ods: ByteArray): Map<String, Pair<String, List<Position>>> {
        val zeilen = odsRows(ods)
        val k = zeilen.indexOfFirst { z -> z.any { it.trim() == "ISIN" } }
        if (k < 0) return emptyMap()
        val aus = LinkedHashMap<String, Pair<String, MutableList<Position>>>()
        for (z in zeilen.drop(k + 1)) {
            if (z.size < 5) continue
            val isin = z[2].trim()
            val r = parseFinnishPercent(z[3]) ?: continue
            if (isin.isEmpty() || r <= 0) continue
            val e = z[1].replace(Char(0xA0), ' ').trim()
            aus.getOrPut(isin) { e to mutableListOf() }.second.add(Position(z[0].replace(Char(0xA0), ' ').trim(), r, z[4].trim().take(10)))
        }
        return aus.mapValues { (_, v) -> v.first to v.second.sortedByDescending { it.r } }
    }

    // CSV of the Bundesanzeiger (button „Als CSV herunterladen“): position holder, issuer, ISIN, position with
    // decimal comma, date of publication. The standard list only contains current positions from 0.5 %; with
    // „historische Daten“ earlier reports are added, a report below 0.5 % closes the position. Per pair of
    // stock and holder the latest report applies. Returns the snapshot with weekly totals and, if the file only contains current
    // positions, these separately for updating an already existing history; null without rows.
    fun parseBundesanzeiger(text: String, heute: java.time.LocalDate): Pair<Datei, Map<String, Pair<String, List<Position>>>?>? {
        val zeilen = app.tryfolio.engine.TradeRepublicImport.csv(text.trimStart('\uFEFF'), ',')
        val kopf = zeilen.firstOrNull()?.map { it.trim() } ?: return null
        val iH = kopf.indexOf("Positionsinhaber")
        val iE = kopf.indexOf("Emittent")
        val iIsin = kopf.indexOf("ISIN")
        val iR = kopf.indexOf("Position")
        val iD = kopf.indexOf("Datum")
        val indizes = listOf(iH, iE, iIsin, iR, iD)
        if (indizes.any { it < 0 }) return null
        data class Z(val h: String, val isin: String, val r: Double, val d: String)
        val namen = HashMap<String, String>()
        val alle = zeilen.drop(1).mapNotNull { z ->
            if (z.size <= indizes.max()) return@mapNotNull null
            val isin = z[iIsin].trim().uppercase()
            // Decimal comma (0,52) as on the page; if there is no comma, the dot is the decimal mark (0.52)
            val roh = z[iR].trim().removeSuffix("%").trim()
            val r = (if (',' in roh) roh.replace(".", "").replace(',', '.') else roh).toDoubleOrNull() ?: return@mapNotNull null
            val d = z[iD].trim().take(10)
            if (isin.length != 12 || !Regex("\\d{4}-\\d{2}-\\d{2}").matches(d)) return@mapNotNull null
            namen[isin] = z[iE].trim()
            Z(z[iH].trim(), isin, r, d)
        }
        if (alle.isEmpty()) return null
        val nurAktuelle = alle.none { it.r < 0.5 }
        val reihen = alle.groupBy { it.isin to it.h.lowercase() }.mapValues { (_, l) -> l.sortedBy { it.d } }
        val tage = (WOCHEN downTo 0).map { heute.minusDays(7L * it).toString() }
        val summen = HashMap<String, DoubleArray>()
        val offen = HashMap<String, MutableList<Position>>()
        for ((paar, liste) in reihen) {
            val s = summen.getOrPut(paar.first) { DoubleArray(tage.size) }
            // Reports below 0.5 % are unpublished positions, they count as 0
            tage.forEachIndexed { j, t -> liste.lastOrNull { it.d <= t }?.let { if (it.r >= 0.5) s[j] += it.r } }
            val letzte = liste.last()
            if (letzte.r >= 0.5) offen.getOrPut(paar.first) { mutableListOf() }.add(Position(letzte.h, letzte.r, letzte.d))
        }
        val titel = summen.mapNotNull { (isin, s) ->
            val pos = offen[isin].orEmpty().sortedByDescending { it.r }
            s[s.lastIndex] = pos.sumOf { it.r }
            if (pos.isEmpty() && s.all { it == 0.0 }) null
            else isin to Titel(namen[isin].orEmpty(), pos, tage.indices.map { Punkt(tage[it], roundToCents(s[it])) })
        }.toMap()
        val stand = alle.maxOf { it.d }
        val aktuell = if (nurAktuelle) offen.mapValues { (isin, l) -> namen[isin].orEmpty() to l.sortedByDescending { it.r } } else null
        return Datei(stand = stand, titel = titel, land = "DE") to aktuell
    }

    // Merge new open positions into a snapshot: replace positions, append the day's total to the history.
    fun rollForward(alt: Map<String, Titel>, neu: Map<String, Pair<String, List<Position>>>, heute: java.time.LocalDate): Map<String, Titel> {
        val tag = heute.toString()
        val ab = heute.minusDays(7L * WOCHEN).toString()
        return (alt.keys + neu.keys).mapNotNull { isin ->
            val a = alt[isin]
            val n = neu[isin]
            val pos = n?.second.orEmpty()
            val verlauf = a?.verlauf.orEmpty().filter { it.t >= ab && it.t < tag } + Punkt(tag, roundToCents(pos.sumOf { it.r }))
            if (pos.isEmpty() && verlauf.all { it.s == 0.0 }) return@mapNotNull null
            isin to Titel(n?.first ?: a?.e.orEmpty(), pos, verlauf)
        }.toMap()
    }
}
