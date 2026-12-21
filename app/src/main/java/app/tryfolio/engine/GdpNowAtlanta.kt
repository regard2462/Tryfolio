package app.tryfolio.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream

// GDPNow directly from the Federal Reserve Bank of Atlanta: the source's page links an Excel file without a key
// (a good ten megabytes). Only two sheets are read: CurrentQtrEvolution (date, occasion, estimate for the
// current quarter) and TrackRecord (last estimate per completed quarter). The file stays only in memory.
object GdpNowAtlanta {

    const val SEITE = "https://www.atlantafed.org/research-and-data/data/gdpnow"
    const val DATEI = "https://www.atlantafed.org/-/media/Project/Atlanta/FRBA/Documents/research-and-data/data/gdpnow/GDPTrackingModelDataAndForecasts.xlsx"
    const val MAX_BYTES = 20_000_000
    const val BLATT_VERLAUF = "CurrentQtrEvolution"
    const val BLATT_BILANZ = "TrackRecord"

    private const val XML_MAX = 40_000_000
    private const val EXCEL_ZU_EPOCHE = 25_569L

    internal fun listEntries(xlsx: ByteArray, namen: Set<String>): Map<String, String> {
        val aus = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(xlsx)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name !in namen) continue
                val out = ByteArrayOutputStream()
                val buf = ByteArray(65_536)
                while (true) {
                    val n = z.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > XML_MAX) return emptyMap()
                }
                aus[e.name] = out.toByteArray().toString(Charsets.UTF_8)
                if (aus.size == namen.size) break
            }
        }
        return aus
    }

    private val BLATT = Regex("<sheet\\b[^>]*?name=\"([^\"]+)\"[^>]*?r:id=\"([^\"]+)\"")
    private val BEZIEHUNG = Regex("<Relationship\\b[^>]*>")
    private val ID = Regex("\\bId=\"([^\"]+)\"")
    private val ZIEL = Regex("\\bTarget=\"([^\"]+)\"")
    private val ZEILE = Regex("<row\\b[^>]*?(?:/>|>(.*?)</row>)", RegexOption.DOT_MATCHES_ALL)
    private val ZELLE = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
    private val BEZUG = Regex("\\br=\"([A-Z]+)\\d*\"")
    private val ART = Regex("\\bt=\"([A-Za-z]+)\"")
    private val WERT = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)
    private val TEXT = Regex("<t\\b[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL)
    private val EINTRAG = Regex("<si\\b[^>]*?(?:/>|>(.*?)</si>)", RegexOption.DOT_MATCHES_ALL)
    private val QUARTAL = Regex("(\\d{2}):Q([1-4])")

    private fun columnOf(b: String): Int = b.fold(0) { a, c -> a * 26 + (c - 'A' + 1) } - 1

    private fun decrypt(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")

    // path of the sheet in the file per name, from workbook.xml and the relationships
    internal fun sheetPaths(arbeitsmappe: String, beziehungen: String): Map<String, String> {
        val ziele = HashMap<String, String>()
        for (b in BEZIEHUNG.findAll(beziehungen)) {
            val id = ID.find(b.value)?.groupValues?.get(1) ?: continue
            val ziel = ZIEL.find(b.value)?.groupValues?.get(1) ?: continue
            ziele[id] = if (ziel.startsWith("/")) ziel.removePrefix("/") else "xl/$ziel"
        }
        return BLATT.findAll(arbeitsmappe).mapNotNull { m -> ziele[m.groupValues[2]]?.let { decrypt(m.groupValues[1]) to it } }.toMap()
    }

    internal fun textsOf(xml: String): List<String> =
        EINTRAG.findAllSparingly(xml).map { e -> TEXT.findAllSparingly(e.groupValues[1]).joinToString("") { decrypt(it.groupValues[1]) } }.toList()

    // per row: column -> text or number as text
    internal fun linesFor(xml: String, texte: List<String>): List<Map<Int, String>> {
        val aus = ArrayList<Map<Int, String>>()
        for (r in ZEILE.findAllSparingly(xml)) {
            val m = HashMap<Int, String>()
            for (z in ZELLE.findAll(r.groupValues[1])) {
                val kopf = z.groupValues[1]
                val sp = BEZUG.find(kopf)?.groupValues?.get(1)?.let(::columnOf) ?: continue
                val roh = WERT.find(z.groupValues[2])?.groupValues?.get(1) ?: continue
                val wert = if (ART.find(kopf)?.groupValues?.get(1) == "s") roh.toIntOrNull()?.let { texte.getOrNull(it) } else roh
                if (!wert.isNullOrBlank()) m[sp] = wert.trim()
            }
            aus += m
        }
        return aus
    }

    private fun dayOf(s: String?): Long? = s?.toDoubleOrNull()?.takeIf { it > EXCEL_ZU_EPOCHE }?.toLong()?.minus(EXCEL_ZU_EPOCHE)

    private fun percentOf(s: String?): Double? = s?.toDoubleOrNull()?.takeIf { it.isFinite() && it > -100 && it < 100 }

    // the state from the two sheets; null if the file does not have the expected structure.
    fun readFrom(xlsx: ByteArray): GdpNow.Stand? = runCatching {
        val kopf = listEntries(xlsx, setOf("xl/workbook.xml", "xl/_rels/workbook.xml.rels"))
        val pfade = sheetPaths(kopf["xl/workbook.xml"] ?: return null, kopf["xl/_rels/workbook.xml.rels"] ?: return null)
        val verlaufPfad = pfade[BLATT_VERLAUF] ?: return null
        val bilanzPfad = pfade[BLATT_BILANZ]
        val teile = listEntries(xlsx, setOfNotNull("xl/sharedStrings.xml", verlaufPfad, bilanzPfad))
        val texte = teile["xl/sharedStrings.xml"]?.let(::textsOf).orEmpty()
        evaluate(linesFor(teile[verlaufPfad] ?: return null, texte), bilanzPfad?.let { teile[it] }?.let { linesFor(it, texte) }.orEmpty())
    }.getOrNull()

    // verlauf: rows of CurrentQtrEvolution (column A date, B occasion, C estimate), the first row is the header row;
    // bilanz: rows of TrackRecord (column A quarter end, B last estimate before the first BEA release).
    internal fun evaluate(verlauf: List<Map<Int, String>>, bilanz: List<Map<Int, String>>): GdpNow.Stand? {
        val reihe = LinkedHashMap<Long, Double>()
        var quartalStart: Long? = null
        for (z in verlauf.drop(1)) {
            val t = dayOf(z[0]) ?: continue
            val w = percentOf(z[2]) ?: continue
            if (quartalStart == null) {
                // the quarter is in the occasion of the first row („Initial GDPNow 26:Q4 forecast“)
                QUARTAL.find(z[1].orEmpty())?.let { m ->
                    quartalStart = LocalDate.of(2000 + m.groupValues[1].toInt(), (m.groupValues[2].toInt() - 1) * 3 + 1, 1).toEpochDay()
                }
            }
            reihe[t] = w
        }
        val start = quartalStart ?: return null
        if (reihe.isEmpty()) return null
        val liste = reihe.toList().sortedBy { it.first }
        val wert = liste.last().second
        val stand = liste.asReversed().takeWhile { it.second == wert }.last().first
        val vor = bilanz.drop(1).mapNotNull { z -> dayOf(z[0])?.takeIf { it < start }?.let { t -> percentOf(z[1])?.let { t to it } } }
            .maxByOrNull { it.first }?.second
        return GdpNow.Stand(start, wert, stand, liste, vor, GdpNow.Quelle.ATLANTA)
    }
}
