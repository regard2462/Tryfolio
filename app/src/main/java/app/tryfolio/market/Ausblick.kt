package app.tryfolio.market

import app.tryfolio.engine.Investorenbriefe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparsam

// Ausblick des Managements (Guidance): Viele US-Firmen nennen ihn in der Pressemitteilung zu den Quartalszahlen
// (Form 8-K, Punkt 2.02, Anlage 99.1) in einem Abschnitt "Outlook". Gelesen werden nur die Sätze mit der Prognose, im Wortlaut
// der Firma, mit Datum der Meldung. Ohne solchen Abschnitt bleibt das Ergebnis leer.
object Ausblick {
    // webcast: Adresse der Uebertragung, die die Firma in ihrer Quartalsmeldung nennt (null ohne)
    class Fund(val datum: String, val saetze: List<String>, val webcast: String? = null)

    private val json = Json { ignoreUnknownKeys = true }

    // Jüngste 8-K mit Punkt 2.02 aus der Liste der letzten Einreichungen: Archivnummer und Datum; null ohne
    internal fun juengsteErgebnismeldung(submissions: String): Pair<String, String>? = runCatching {
        val r = json.parseToJsonElement(submissions).jsonObject["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return null
        fun spalte(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = spalte("form"); val nummern = spalte("accessionNumber"); val tage = spalte("filingDate"); val punkte = spalte("items")
        formen.indices.filter { formen[it] == "8-K" && punkte.getOrNull(it).orEmpty().split(',').any { p -> p.trim() == "2.02" } }
            .maxByOrNull { tage.getOrNull(it).orEmpty() }
            ?.let { i -> (nummern.getOrNull(i) ?: return null) to tage.getOrNull(i).orEmpty() }
    }.getOrNull()

    // Dateiname der Pressemitteilung (Anlage 99.1) aus dem Verzeichnis der Einreichung; null ohne
    internal fun pressemitteilung(verzeichnis: String): String? = runCatching {
        val namen = json.parseToJsonElement(verzeichnis).jsonObject["directory"]?.jsonObject?.get("item")?.jsonArray
            ?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }.orEmpty()
            .filter { it.endsWith(".htm", true) || it.endsWith(".html", true) }
        // Ohne Verzeichnisseiten, Berichtsdateien (R1.htm) und die 8-K selbst (Kuerzel-Datum.htm); danach die Pressemitteilung nach dem Namen
        val kandidaten = namen.filter { n -> !Regex("(?i)(index|^R\\d+\\.htm|^[a-z]+-\\d{8}\\.htm$)").containsMatchIn(n) }
        kandidaten.firstOrNull { Regex("(?i)ex-?99[-_.]?1").containsMatchIn(it) }
            ?: kandidaten.firstOrNull { Regex("(?i)(press|release|earnings|results|pr\\.htm$)").containsMatchIn(it) && !Regex("(?i)(commentary|presentation|slides)").containsMatchIn(it) }
            ?: kandidaten.firstOrNull { !Regex("(?i)(commentary|presentation|slides)").containsMatchIn(it) }
    }.getOrNull()

    private val PROGNOSE = Regex("(?i)\\b(expected to be|expects|expected to|is guiding|guidance|outlook (is|for))\\b")
    private val GELD = Regex("\\$\\s?[\\d.,]+|\\d+(\\.\\d+)?\\s?%")
    private val SATZENDE = Regex("(?<=[.!?])\\s+(?=[\\p{Lu}\\d(\"])")

    // Prognosesätze aus dem Text der Pressemitteilung: Sätze im Abschnitt hinter "Outlook", die eine Erwartung und eine Zahl nennen
    internal fun saetze(text: String): List<String> {
        for (m in Regex("(?i)\\boutlook\\b").findAllSparsam(text)) {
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

    // Adresse der Uebertragung: ein Link, der selbst oder in seinem Umfeld "webcast" nennt, nie die SEC; sonst eine Adresse im
    // Klartext hinter dem Wort Webcast. Nur Adressen, die in der Meldung stehen, keine geratenen.
    internal fun webcast(html: String): String? {
        for (m in LINK.findAllSparsam(html)) {
            val umfeld = html.substring(maxOf(0, m.range.first - 250), minOf(html.length, m.range.last + 250)).replace(Regex("<[^>]+>"), " ")
            if (!umfeld.contains("webcast", ignoreCase = true) && !m.groupValues[2].contains("webcast", ignoreCase = true)) continue
            val roh = m.groupValues[1].trim().replace("&amp;", "&")
            // Nur vollstaendige Adressen aus der Meldung, keine relativen Dateinamen, und keine Adressen mit Ereignisnummer (die galten fuer das vorige Gespraech)
            if (!roh.startsWith("http", ignoreCase = true) || Regex("/\\d{5,}").containsMatchIn(roh)) continue
            val a = app.tryfolio.engine.EreignisLink.adresse(roh) ?: continue
            if (app.tryfolio.engine.EreignisLink.host(a)?.endsWith("sec.gov") == true) continue
            return a
        }
        val klar = KLARTEXT_ADRESSE.find(Investorenbriefe.htmlText(html))?.groupValues?.get(1)?.trimEnd('.', ',', ';', ')')
        return app.tryfolio.engine.EreignisLink.adresse(klar)?.takeIf { app.tryfolio.engine.EreignisLink.host(it)?.endsWith("sec.gov") != true }
    }

    fun lesen(text: String, datum: String): Fund? {
        val s = saetze(Investorenbriefe.htmlText(text))
        val w = webcast(text)
        return if (s.isEmpty() && w == null) null else Fund(datum, s, w)
    }
}
