package app.tryfolio.market

import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.time.LocalDate
import app.tryfolio.engine.findAllSparsam

// Vierteljaehrliche "Insider Transactions Data Sets" der SEC: je Quartal eine ZIP-Datei mit TSV-Dateien zu allen Meldungen nach
// Form 3, 4 und 5. Die App liest daraus SUBMISSION (Emittent, Meldetag, Plan), REPORTINGOWNER (Melder, Beziehung, Titel) und
// NONDERIV_TRANS (Geschaefte) und bildet dieselben Geschaefte wie aus einer einzelnen Form-4-Meldung (SecInsider.gruppieren):
// Kaeufe (P) und Verkaeufe (S) an der Boerse, je Meldung und Richtung zusammengefasst.
object SecQuartal {
    const val SEITE = "https://www.sec.gov/data-research/sec-markets-data/insider-transactions-data-sets"
    private const val HOST = "https://www.sec.gov"

    // So viele Quartale holt die erste Ladung: das letzte und das vorletzte.
    const val ANZAHL_START = 2

    // Obergrenzen beim Lesen: die ZIP-Datei eines Quartals hat rund 9 MB, die gelesenen TSV-Dateien je unter 10 MB.
    const val MAX_ZIP = 24_000_000
    const val MAX_TSV = 40_000_000

    // Die Liste der Dateien wird hoechstens alle zwoelf Stunden gelesen, solange ein Quartal fehlen koennte.
    const val PRUEF_ABSTAND_MS = 12 * 3_600_000L

    data class Quartal(val jahr: Int, val nr: Int) : Comparable<Quartal> {
        val name: String get() = "${jahr}q$nr"
        val beginn: LocalDate get() = LocalDate.of(jahr, (nr - 1) * 3 + 1, 1)
        val ende: LocalDate get() = beginn.plusMonths(3).minusDays(1)
        fun davor(): Quartal = if (nr == 1) Quartal(jahr - 1, 4) else Quartal(jahr, nr - 1)
        override fun compareTo(other: Quartal): Int = compareValuesBy(this, other, { it.jahr }, { it.nr })

        companion object {
            fun lesen(name: String): Quartal? = Regex("^(\\d{4})q([1-4])$").find(name.trim())?.let { Quartal(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
            fun von(tag: LocalDate): Quartal = Quartal(tag.year, (tag.monthValue - 1) / 3 + 1)
        }
    }

    // Das juengste Quartal, das am Stichtag zu Ende ist.
    fun letztesAbgeschlossenes(heute: LocalDate): Quartal = Quartal.von(heute).davor()

    // Beginn des Zeitraums, den die erste Ladung abdeckt (Beginn des vorletzten abgeschlossenen Quartals).
    fun erstBeginn(heute: LocalDate): LocalDate = letztesAbgeschlossenes(heute).davor().beginn

    // Dateien der Seite: Quartal und vollstaendige Adresse. Der Pfad wechselt zwischen den Quartalen, deshalb steht die Adresse
    // nur aus der Seite fest; die erste Nennung je Quartal zaehlt.
    fun dateien(html: String): Map<Quartal, String> {
        val aus = LinkedHashMap<Quartal, String>()
        Regex("href=\"([^\"]*?(\\d{4})q([1-4])_form345\\.zip)\"", RegexOption.IGNORE_CASE).findAllSparsam(html).forEach { m ->
            val q = Quartal(m.groupValues[2].toInt(), m.groupValues[3].toInt())
            if (q !in aus) aus[q] = adresse(m.groupValues[1])
        }
        return aus
    }

    private fun adresse(href: String): String = when {
        href.startsWith("http://") || href.startsWith("https://") -> href
        href.startsWith("/") -> HOST + href
        else -> "$HOST/$href"
    }

    // Ob die Liste der Dateien zu lesen ist: ohne geladenes Quartal immer; sonst nur, wenn das letzte abgeschlossene Quartal fehlt
    // und die letzte Pruefung lange genug her ist.
    fun pruefenNoetig(vorhanden: List<String>, pruefung: Long, jetzt: Long, heute: LocalDate): Boolean {
        val neueste = vorhanden.mapNotNull { Quartal.lesen(it) }.maxOrNull() ?: return true
        if (neueste >= letztesAbgeschlossenes(heute)) return false
        return jetzt - pruefung >= PRUEF_ABSTAND_MS
    }

    // Quartale, die noch zu laden sind, neuestes zuerst: ohne geladenes Quartal die neuesten ANZAHL_START der Seite, sonst die
    // neueren als das neueste geladene (hoechstens ANZAHL_START).
    fun faellig(vorhanden: List<String>, liste: Map<Quartal, String>): List<Pair<Quartal, String>> {
        val da = vorhanden.mapNotNull { Quartal.lesen(it) }.toSet()
        val neueste = da.maxOrNull()
        return liste.entries.map { it.key to it.value }.filter { (q, _) -> q !in da && (neueste == null || q > neueste) }
            .sortedByDescending { it.first }.take(ANZAHL_START)
    }

    // ------------------------------------------------------------ TSV lesen

    // Eine Zeile mit Spalten nach Namen der Kopfzeile.
    class Spalten(private val kopf: Map<String, Int>, private val felder: List<String>) {
        operator fun get(name: String): String = kopf[name]?.let { felder.getOrNull(it) }.orEmpty()
    }

    // Felder einer Zeile; ein Feld in Anfuehrungszeichen darf Tabulatoren und doppelte Anfuehrungszeichen ("") enthalten.
    internal fun teilen(zeile: String): List<String> {
        if ('"' !in zeile) return zeile.split('\t')
        val aus = ArrayList<String>()
        val b = StringBuilder()
        var inAnf = false
        var anfang = true
        var i = 0
        while (i < zeile.length) {
            val c = zeile[i]
            if (inAnf) {
                if (c == '"') {
                    if (i + 1 < zeile.length && zeile[i + 1] == '"') { b.append('"'); i++ } else inAnf = false
                } else b.append(c)
            } else if (c == '\t') {
                aus += b.toString(); b.setLength(0); anfang = true; i++; continue
            } else if (c == '"' && anfang) {
                inAnf = true; anfang = false
            } else {
                b.append(c); anfang = false
            }
            i++
        }
        aus += b.toString()
        return aus
    }

    // Zeilen einer TSV-Datei; Zeilen mit anderer Feldzahl als die Kopfzeile fallen weg.
    internal fun tsv(bytes: ByteArray, aktion: (Spalten) -> Unit) {
        BufferedReader(InputStreamReader(ByteArrayInputStream(bytes), Charsets.UTF_8)).use { r ->
            val kopfZeile = r.readLine()?.removePrefix("\uFEFF") ?: return
            val kopf = teilen(kopfZeile).mapIndexed { i, n -> n.trim() to i }.toMap()
            val n = kopf.size
            while (true) {
                val z = r.readLine() ?: break
                if (z.isEmpty()) continue
                val f = teilen(z)
                if (f.size == n) aktion(Spalten(kopf, f))
            }
        }
    }

    private val MONATE = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

    // "30-SEP-2026" als JJJJ-MM-TT, leer bei anderer Schreibweise (ein Datum in ISO-Form bleibt).
    internal fun datum(s: String): String {
        val t = s.trim()
        if (Regex("\\d{4}-\\d{2}-\\d{2}.*").matches(t)) return t.take(10)
        val m = Regex("^(\\d{1,2})-([A-Za-z]{3})-(\\d{4})$").find(t) ?: return ""
        val mon = MONATE.indexOf(m.groupValues[2].uppercase()) + 1
        if (mon == 0) return ""
        return "%s-%02d-%02d".format(m.groupValues[3], mon, m.groupValues[1].toInt())
    }

    private class Sub(val eingang: String, val cik: String, val name: String, val symbol: String, val plan: Boolean)

    private fun ja(s: String) = s == "1" || s.equals("true", true)

    // Geschaefte aus den drei TSV-Dateien eines Quartals. Nur Form 4 (ohne Berichtigungen) mit Boersenkuerzel, nur Kaeufe und
    // Verkaeufe an der Boerse (Code P und S). Gleiche Zusammenfassung wie bei einer einzelnen Meldung.
    fun lesen(nonderivTrans: ByteArray, submission: () -> ByteArray?, reportingOwner: () -> ByteArray?): List<SecInsider.Geschaeft>? {
        val zeilen = HashMap<String, MutableList<Pair<Long, SecInsider.Zeile>>>()
        tsv(nonderivTrans) { z ->
            val code = z["TRANS_CODE"]
            if (code != "P" && code != "S") return@tsv
            val stueck = z["TRANS_SHARES"].trim().toDoubleOrNull() ?: return@tsv
            val tag = datum(z["TRANS_DATE"]).ifEmpty { return@tsv }
            val sk = z["NONDERIV_TRANS_SK"].trim().toLongOrNull() ?: Long.MAX_VALUE
            zeilen.getOrPut(z["ACCESSION_NUMBER"].trim()) { ArrayList() } +=
                sk to SecInsider.Zeile(
                    code == "P", tag, stueck, z["TRANS_PRICEPERSHARE"].trim().toDoubleOrNull() ?: 0.0,
                    z["SHRS_OWND_FOLWNG_TRANS"].trim().toDoubleOrNull(), z["DIRECT_INDIRECT_OWNERSHIP"].trim() != "I",
                )
        }
        if (zeilen.isEmpty()) return emptyList()
        val subs = HashMap<String, Sub>()
        tsv(submission() ?: return null) { z ->
            val a = z["ACCESSION_NUMBER"].trim()
            if (a !in zeilen || z["DOCUMENT_TYPE"].trim() != "4") return@tsv
            val symbol = z["ISSUERTRADINGSYMBOL"].trim().uppercase()
            if (symbol.isBlank() || symbol == "NONE") return@tsv
            subs[a] = Sub(datum(z["FILING_DATE"]), z["ISSUERCIK"].trim().trimStart('0'), z["ISSUERNAME"].trim(), symbol, ja(z["AFF10B5ONE"].trim()))
        }
        if (subs.isEmpty()) return emptyList()
        val melder = HashMap<String, MutableList<SecInsider.Melder>>()
        tsv(reportingOwner() ?: return null) { z ->
            val a = z["ACCESSION_NUMBER"].trim()
            if (a !in subs) return@tsv
            val rel = z["RPTOWNER_RELATIONSHIP"].split(',').map { it.trim() }
            melder.getOrPut(a) { ArrayList() } += SecInsider.Melder(
                "Director" in rel, "Officer" in rel, "TenPercentOwner" in rel, "Other" in rel,
                z["RPTOWNER_TITLE"].trim(), z["RPTOWNER_TXT"].trim(), SecInsider.anzeigeName(z["RPTOWNERNAME"].trim()),
            )
        }
        val aus = ArrayList<SecInsider.Geschaeft>()
        for ((a, s) in subs) {
            val m = melder[a] ?: continue
            aus += SecInsider.gruppieren(a, s.eingang, s.symbol, s.name, s.cik, m, s.plan, zeilen.getValue(a).sortedBy { it.first }.map { it.second })
        }
        return aus
    }

    // Geschaefte aus der ZIP-Datei eines Quartals (SUBMISSION.tsv, REPORTINGOWNER.tsv, NONDERIV_TRANS.tsv); null, wenn sie nicht
    // lesbar ist oder eine der drei Dateien fehlt. Jede Datei wird einzeln gelesen, damit nie mehr als eine im Speicher liegt.
    fun lesen(zip: ByteArray): List<SecInsider.Geschaeft>? {
        fun datei(name: String): ByteArray? =
            ZipLeser.lesen(zip, MAX_TSV) { it.substringAfterLast('/').equals(name, ignoreCase = true) }?.values?.firstOrNull()
        val trans = datei("NONDERIV_TRANS.tsv") ?: return null
        return lesen(trans, { datei("SUBMISSION.tsv") }, { datei("REPORTINGOWNER.tsv") })
    }
}
