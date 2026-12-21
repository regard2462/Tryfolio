package app.tryfolio.desktop

import app.tryfolio.market.HausDaten
import app.tryfolio.market.Kongress
import app.tryfolio.market.MarketApi
import app.tryfolio.market.PdfText
import app.tryfolio.market.Vermoegen
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

// Builds copytrading/haus.json and copytrading/vermoegen.json: all transaction filings of the House of Representatives since
// 2024 and the newest annual disclosures. Runs only with TRYFOLIO_HAUS=<working folder>; the PDFs stay there,
// a second run loads only new ones. Afterwards copy haus.json and vermoegen.json to app/src/main/assets/copytrading.
class HausSammlung {

    private val api = MarketApi()
    private val gleichzeitig = Semaphore(3)

    private suspend fun pdf(ordner: File, url: String, name: String): ByteArray? {
        val f = File(ordner, name)
        if (f.exists() && f.length() > 0) return f.readBytes()
        val b = gleichzeitig.withPermit { api.datei(url, 20_000_000) } ?: return null
        f.writeBytes(b)
        return b
    }

    private fun feld(b: String, n: String) = Regex("<$n>(.*?)</$n>", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1)?.trim().orEmpty()

    @Test
    fun sammeln() = runBlocking {
        val wurzel = System.getenv("TRYFOLIO_HAUS")
        assumeTrue("nur mit TRYFOLIO_HAUS", !wurzel.isNullOrBlank())
        val ordner = File(wurzel).apply { mkdirs() }
        val ptr = File(ordner, "ptr").apply { mkdirs() }
        val jahrOrdner = File(ordner, "jahr").apply { mkdirs() }
        val heute = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val xmls = (2024..heute.year).associateWith { j ->
            val f = File(ordner, "${j}FD.xml")
            val x = api.datei(Kongress.indexAdresse(j), 64_000_000)?.let { Kongress.xmlAusZip(it) }
            x?.also { f.writeText(it) } ?: f.takeIf { it.exists() }?.readText()
        }
        // TROETE_NUR_VERMOEGEN=1 builds only vermoegen.json
        if (System.getenv("TROETE_NUR_VERMOEGEN").isNullOrBlank()) {
            val meldungen = xmls.values.filterNotNull().flatMap { Kongress.verzeichnis(it) }.distinctBy { it.docId }
            println("Meldungen: ${meldungen.size}, elektronisch ${meldungen.count { it.elektronisch }}")
            val liste = meldungen.map { m ->
                async {
                    val g = if (!m.elektronisch) null
                    else pdf(ptr, Kongress.meldungAdresse(m.jahr, m.docId), "${m.docId}.pdf")?.let { Kongress.geschaefte(PdfText.zeilen(it)) }
                    HausDaten.M(
                        m.docId, m.nachname, m.vorname, m.wahlkreis, HausDaten.iso(m.datum), m.jahr,
                        p = !m.elektronisch, g = g.orEmpty().map { HausDaten.g(it) },
                    )
                }
            }.awaitAll()
            val ohne = liste.count { !it.p && it.g.isEmpty() }
            println("ohne Geschaefte: $ohne, Geschaefte: ${liste.sumOf { it.g.size }}")
            File(ordner, "haus.json").writeText(HausDaten.schreiben(HausDaten.Datei(1, heute.toString(), liste.sortedByDescending { it.d })))
        }

        // Annual disclosures: per person the newest electronic one (type O, number range 1)
        val jahres = xmls.flatMap { (j, x) ->
            if (x == null) emptyList() else Regex("<Member>(.*?)</Member>", RegexOption.DOT_MATCHES_ALL).findAll(x).mapNotNull { mm ->
                val b = mm.groupValues[1]
                if (feld(b, "FilingType") != "O") return@mapNotNull null
                val doc = feld(b, "DocID").takeIf { it.matches(Regex("^1\\d{7}$")) } ?: return@mapNotNull null
                Vermoegen.Kopf(doc, feld(b, "Last"), feld(b, "First"), feld(b, "StateDst"), feld(b, "Year").toIntOrNull() ?: j, feld(b, "FilingDate"))
            }.toList()
        }
        val neueste = jahres.groupBy { "${it.nachname}|${it.vorname}|${it.wahlkreis.take(2)}" }.values.map { l -> l.maxBy { it.jahr * 100_000_000L + it.docId.toLong() } }
        println("Jahresmeldungen: ${neueste.size}")
        val vermoegen = neueste.map { k ->
            async {
                val b = pdf(jahrOrdner, "https://disclosures-clerk.house.gov/public_disc/financial-pdfs/${k.jahr}/${k.docId}.pdf", "${k.docId}.pdf")
                b?.let { Vermoegen.auswerten(k, PdfText.zeilen(it)) }
            }
        }.awaitAll().filterNotNull()
        println("Vermoegen ausgewertet: ${vermoegen.size}")
        File(ordner, "vermoegen.json").writeText(Vermoegen.schreiben(Vermoegen.Datei(1, heute.toString(), vermoegen)))
    }
}
