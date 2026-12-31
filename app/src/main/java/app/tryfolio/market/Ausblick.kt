package app.tryfolio.market

import app.tryfolio.engine.Investorenbriefe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparingly

// Management outlook (guidance): many US companies state it in the press release on the quarterly figures
// (Form 8-K, item 2.02, exhibit 99.1) in an "Outlook" section. Only the sentences with the forecast are read, in the company's
// own wording, with the date of the filing. Without such a section the result stays empty.
object Ausblick {
    // webcast: address of the broadcast that the company names in its quarterly filing (null without)
    class Fund(val datum: String, val saetze: List<String>, val webcast: String? = null)

    private val json = Json { ignoreUnknownKeys = true }

    // Latest 8-K with item 2.02 from the list of recent filings: archive number and date; null without
    internal fun latestEarningsFiling(submissions: String): Pair<String, String>? = runCatching {
        val r = json.parseToJsonElement(submissions).jsonObject["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return null
        fun columnOf(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = columnOf("form"); val nummern = columnOf("accessionNumber"); val tage = columnOf("filingDate"); val punkte = columnOf("items")
        formen.indices.filter { formen[it] == "8-K" && punkte.getOrNull(it).orEmpty().split(',').any { p -> p.trim() == "2.02" } }
            .maxByOrNull { tage.getOrNull(it).orEmpty() }
            ?.let { i -> (nummern.getOrNull(i) ?: return null) to tage.getOrNull(i).orEmpty() }
    }.getOrNull()

    // File name of the press release (exhibit 99.1) from the filing's directory; null without
    internal fun pressReleaseFile(verzeichnis: String): String? = runCatching {
        val namen = json.parseToJsonElement(verzeichnis).jsonObject["directory"]?.jsonObject?.get("item")?.jsonArray
            ?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }.orEmpty()
            .filter { it.endsWith(".htm", true) || it.endsWith(".html", true) }
        // Without index pages, report files (R1.htm) and the 8-K itself (ticker-date.htm); after that the press release by name
        val kandidaten = namen.filter { n -> !Regex("(?i)(index|^R\\d+\\.htm|^[a-z]+-\\d{8}\\.htm$)").containsMatchIn(n) }
        kandidaten.firstOrNull { Regex("(?i)ex-?99[-_.]?1").containsMatchIn(it) }
            ?: kandidaten.firstOrNull { Regex("(?i)(press|release|earnings|results|pr\\.htm$)").containsMatchIn(it) && !Regex("(?i)(commentary|presentation|slides)").containsMatchIn(it) }
            ?: kandidaten.firstOrNull { !Regex("(?i)(commentary|presentation|slides)").containsMatchIn(it) }
    }.getOrNull()

    private val PROGNOSE = Regex("(?i)\\b(expected to be|expects|expected to|is guiding|guidance|outlook (is|for))\\b")
    private val GELD = Regex("\\$\\s?[\\d.,]+|\\d+(\\.\\d+)?\\s?%")
    private val SATZENDE = Regex("(?<=[.!?])\\s+(?=[\\p{Lu}\\d(\"])")

    // Forecast sentences from the text of the press release: sentences in the section after "Outlook" that name an expectation and a number
    internal fun sentencesOf(text: String): List<String> {
        for (m in Regex("(?i)\\boutlook\\b").findAllSparingly(text)) {
            val abschnitt = text.substring(m.range.first, minOf(text.length, m.range.first + 2500)).replace(Regex("\\s+"), " ")
            val treffer = abschnitt.split(SATZENDE).map { it.trim() }
                .filter { it.length in 40..420 && PROGNOSE.containsMatchIn(it) && GELD.containsMatchIn(it) }
                .take(3)
            if (treffer.isNotEmpty()) return treffer.map { it.replace(Regex("^Outlook\\s+"), "").replace(Regex(":\\s*[\u2022\u00B7\u25AA\u25CF]\\s*"), ": ").replace(Regex("\\s*[\u2022\u00B7\u25AA\u25CF]\\s*"), ": ").trim() }
        }
        return emptyList()
    }

    private val LINK = Regex("(?is)<a\\s[^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>")
    private val KLARTEXT_ADRESSE = Regex("(?i)webcast[^.]{0,160}?(https?://[^\\s<>\"')]+)")

    // Address of the broadcast: a link that mentions "webcast" itself or in its surroundings, never the SEC; otherwise an address in
    // plain text after the word webcast. Only addresses that are in the filing, no guessed ones.
    internal fun webcastLink(html: String): String? {
        for (m in LINK.findAllSparingly(html)) {
            val umfeld = html.substring(maxOf(0, m.range.first - 250), minOf(html.length, m.range.last + 250)).replace(Regex("<[^>]+>"), " ")
            if (!umfeld.contains("webcast", ignoreCase = true) && !m.groupValues[2].contains("webcast", ignoreCase = true)) continue
            val roh = m.groupValues[1].trim().replace("&amp;", "&")
            // Only complete addresses from the filing, no relative file names, and no addresses with an event number (those applied to the previous call)
            if (!roh.startsWith("http", ignoreCase = true) || Regex("/\\d{5,}").containsMatchIn(roh)) continue
            val a = app.tryfolio.engine.EreignisLink.addressFrom(roh) ?: continue
            if (app.tryfolio.engine.EreignisLink.host(a)?.endsWith("sec.gov") == true) continue
            return a
        }
        val klar = KLARTEXT_ADRESSE.find(Investorenbriefe.textFromHtml(html))?.groupValues?.get(1)?.trimEnd('.', ',', ';', ')')
        return app.tryfolio.engine.EreignisLink.addressFrom(klar)?.takeIf { app.tryfolio.engine.EreignisLink.host(it)?.endsWith("sec.gov") != true }
    }

    fun readFrom(text: String, datum: String): Fund? {
        val s = sentencesOf(Investorenbriefe.textFromHtml(text))
        val w = webcastLink(text)
        return if (s.isEmpty() && w == null) null else Fund(datum, s, w)
    }
}
