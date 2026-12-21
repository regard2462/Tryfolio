package app.tryfolio.engine

import java.time.LocalDate

// Inventories of COMEX (CME Group). The exchange provides an Excel file per metal in the old format (.xls), which the
// person downloads in the browser and opens with the app. Here it is only read and computed (table comes from
// XlsTabelle), storage is in market/ComexLagerAbruf.kt.
object ComexLager {

    // Page of the reports; file addresses are nowhere in the code
    const val BERICHT = "https://www.cmegroup.com/clearing/operations-and-deliveries/registrar-reports.html"

    // This many report days per metal stay stored
    const val TAGE_MAX = 400

    // Fixed keys and display order
    val REIHENFOLGE = listOf("GOLD", "SILBER", "KUPFER", "PLATIN", "PALLADIUM", "ALUMINIUM", "ZINK", "BLEI")

    // Units as fixed keys: OZ (troy ounces), SHT (short tons), MT (metric tons)
    const val OZ = "OZ"
    const val SHT = "SHT"
    const val MT = "MT"

    // One report day of one metal: stock reported deliverable (Registered), stored (Eligible), pledged (Pledged,
    // gold only), total (TOTAL TODAY) and change of the total on the day (NET CHANGE).
    data class Eintrag(
        val metall: String, val einheit: String, val tag: Long,
        val registered: Double?, val eligible: Double?, val pledged: Double?, val gesamt: Double, val aenderung: Double?,
    )

    // ------------------------------------------------------------ Reading the table

    private fun metalKey(name: String): String? {
        val n = name.trim().uppercase()
        return when {
            n.startsWith("GOLD") -> "GOLD"
            n.startsWith("SILVER") -> "SILBER"
            n.startsWith("COPPER") -> "KUPFER"
            n.startsWith("ZINC") -> "ZINK"
            n.startsWith("LEAD") -> "BLEI"
            n.startsWith("ALUMINUM") || n.startsWith("ALUMINIUM") -> "ALUMINIUM"
            n.startsWith("PLATINUM") -> "PLATIN"
            n.startsWith("PALLADIUM") -> "PALLADIUM"
            else -> null
        }
    }

    private fun unitKey(text: String): String? {
        val t = text.trim().lowercase()
        return when {
            t.startsWith("troy") -> OZ
            t.startsWith("short ton") -> SHT
            t.startsWith("metric ton") -> MT
            else -> null
        }
    }

    private fun standardUnit(metall: String) = when (metall) {
        "GOLD", "SILBER", "PLATIN", "PALLADIUM" -> OZ
        "KUPFER" -> SHT
        else -> MT
    }

    private const val BERICHTSTAG = "report date:"

    // Date after "Report Date:" in MM/DD/YYYY format as day since 1970-01-01
    private fun reportDay(zelle: String): Long? {
        val i = zelle.lowercase().indexOf(BERICHTSTAG)
        if (i < 0) return null
        val f = zelle.substring(i + BERICHTSTAG.length).trim().split("/")
        if (f.size != 3) return null
        val m = f[0].trim().toIntOrNull() ?: return null
        val t = f[1].trim().toIntOrNull() ?: return null
        val j = f[2].trim().take(4).toIntOrNull() ?: return null
        return runCatching { LocalDate.of(j, m, t).toEpochDay() }.getOrNull()
    }

    private fun text(z: List<List<Any?>>, r: Int, c: Int): String? = (z.getOrNull(r)?.getOrNull(c) as? String)?.trim()?.takeIf { it.isNotEmpty() }
    private fun numberFrom(z: List<List<Any?>>, r: Int, c: Int): Double? = (z.getOrNull(r)?.getOrNull(c) as? Double)?.takeIf { it.isFinite() }

    private fun smallForm(s: String): String = s.trim().lowercase().split(" ").filter { it.isNotEmpty() }.joinToString(" ")

    // Metal sections of the table. A section begins in the row with "Report Date:" (metal name on the left), then
    // unit, header row (DEPOSITORY or DELIVERY POINT) and total rows. The columns are found via the
    // header row. Unknown metals and incomplete sections are skipped.
    fun comexSections(z: List<List<Any?>>): List<Eintrag> {
        val starts = ArrayList<Pair<Int, Long>>()
        for (r in z.indices) {
            val tag = z[r].firstNotNullOfOrNull { (it as? String)?.let { s -> reportDay(s) } } ?: continue
            starts += r to tag
        }
        val liste = ArrayList<Eintrag>()
        for ((k, st) in starts.withIndex()) {
            val von = st.first
            val bis = if (k + 1 < starts.size) starts[k + 1].first else z.size
            val metall = z[von].indices.firstNotNullOfOrNull { c -> text(z, von, c)?.takeIf { reportDay(it) == null } }?.let { metalKey(it) } ?: continue
            val einheit = (von + 1..minOf(von + 4, bis - 1)).firstNotNullOfOrNull { r -> text(z, r, 0)?.let { unitKey(it) } } ?: standardUnit(metall)
            val kopf = (von + 1 until bis).firstOrNull { r -> text(z, r, 0)?.uppercase().let { it == "DEPOSITORY" || it == "DELIVERY POINT" } } ?: continue
            val heute = z[kopf].indices.firstOrNull { c -> text(z, kopf, c)?.uppercase() == "TOTAL TODAY" } ?: continue
            val netto = z[kopf].indices.firstOrNull { c -> text(z, kopf, c)?.uppercase() == "NET CHANGE" }
            var registered: Double? = null
            var eligible: Double? = null
            var pledged: Double? = null
            var gesamt: Double? = null
            var gesamtZeile = -1
            for (r in kopf + 1 until bis) {
                val name = text(z, r, 0)?.let { smallForm(it) } ?: continue
                val wert = numberFrom(z, r, heute) ?: continue
                when {
                    name.startsWith("total registered") -> if (registered == null) registered = wert
                    name.startsWith("total pledged") -> if (pledged == null) pledged = wert
                    name.startsWith("total eligible") -> if (eligible == null) eligible = wert
                    name.startsWith("combined total") || name.startsWith("total ") -> if (gesamt == null) { gesamt = wert; gesamtZeile = r }
                }
            }
            val reg = registered
            val eli = eligible
            val summe = gesamt ?: if (reg != null && eli != null) reg + eli else null
            if (summe == null || summe < 0) continue
            val aenderung = if (gesamtZeile >= 0 && netto != null) numberFrom(z, gesamtZeile, netto) else null
            liste += Eintrag(metall, einheit, st.second, registered, eligible, pledged, summe, aenderung)
        }
        return liste.distinctBy { it.metall }
    }

    // Entries of an .xls file; empty if it is not a COMEX file.
    fun readFrom(xls: ByteArray): List<Eintrag> = comexSections(XlsTabelle.readFrom(xls))

    // ------------------------------------------------------------ Stored form

    // One line per report day: Tag;Registered;Eligible;Pledged;Gesamt;Aenderung;Einheit, missing values empty.
    private fun fieldOf(v: Double?) = v?.toString().orEmpty()

    fun zeile(e: Eintrag): String = listOf(e.tag.toString(), fieldOf(e.registered), fieldOf(e.eligible), fieldOf(e.pledged), e.gesamt.toString(), fieldOf(e.aenderung), e.einheit).joinToString(";")

    fun persist(eintraege: List<Eintrag>): String = eintraege.joinToString(10.toChar().toString()) { zeile(it) }

    fun loadFrom(metall: String, text: String): List<Eintrag> = text.lineSequence().mapNotNull { l ->
        val f = l.split(";")
        if (f.size < 7) return@mapNotNull null
        val tag = f[0].trim().toLongOrNull() ?: return@mapNotNull null
        val gesamt = f[4].toDoubleOrNull() ?: return@mapNotNull null
        Eintrag(metall, f[6].trim(), tag, f[1].toDoubleOrNull(), f[2].toDoubleOrNull(), f[3].toDoubleOrNull(), gesamt, f[5].toDoubleOrNull())
    }.toList()

    // Existing days with a new entry: the same day is overwritten, the last TAGE_MAX remain.
    fun mergeEntries(bestehend: List<Eintrag>, neu: Eintrag): List<Eintrag> =
        (bestehend.filter { it.tag != neu.tag } + neu).sortedBy { it.tag }.takeLast(TAGE_MAX)

    // ------------------------------------------------------------ Evaluation

    // One metal: last report day, change of the total against the previous imported day in percent (null without
    // comparison) and the history of the total over all imported days.
    class Metall(val schluessel: String, val letzter: Eintrag, val aenderung: Double?, val verlauf: List<Pair<Long, Double>>)

    class Stand(val tag: Long, val metalle: List<Metall>)

    fun rankOf(schluessel: String): Int = REIHENFOLGE.indexOf(schluessel).let { if (it < 0) REIHENFOLGE.size else it }

    fun evaluate(tage: Map<String, List<Eintrag>>): Stand? {
        val liste = ArrayList<Metall>()
        for ((k, e) in tage) {
            val t = e.sortedBy { it.tag }.distinctBy { it.tag }
            val letzter = t.lastOrNull() ?: continue
            val vorher = t.getOrNull(t.size - 2)?.gesamt?.takeIf { it > 0 }
            val aenderung = vorher?.let { (letzter.gesamt / it - 1.0) * 100.0 }
            liste += Metall(k, letzter, aenderung, t.map { it.tag to it.gesamt })
        }
        if (liste.isEmpty()) return null
        val sortiert = liste.sortedWith(compareBy({ rankOf(it.schluessel) }, { it.schluessel }))
        return Stand(sortiert.maxOf { it.letzter.tag }, sortiert)
    }
}
