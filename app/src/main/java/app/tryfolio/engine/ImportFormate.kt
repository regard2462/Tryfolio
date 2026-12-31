package app.tryfolio.engine

import app.tryfolio.i18n.ImportTexte

// Common form of all import formats: a session holds the read file, provides the model for the preview
// (detected provider, column mapping, parameters, first rows, errors per line) and saves at the end. The UI
// (ui/ImportBereich.kt) only knows this form, every format sits behind its session.
object ImportFormate {
    const val ETF = "etf"
    const val ANLEIHEN = "anleihen"
    const val TRANSKRIPT = "transkript"
    const val FUNDAMENTAL = "fundamental"
    const val OPTIONEN = "optionen"
    const val INTRADAY = "intraday"
    val ALLE = listOf(ETF, ANLEIHEN, TRANSKRIPT, FUNDAMENTAL, OPTIONEN, INTRADAY)

    // Maximum file size of an import
    const val MAX_BYTES = 200L * 1024 * 1024

    // spalte: index in the table, -1 without a mapping
    class FeldZeile(val id: String, val pflicht: Boolean, val spalte: Int)

    class Param(val id: String, val wert: String, val pflicht: Boolean)

    class Modell(
        val format: String,
        // Name of the detected preset (iShares, Databento ...), empty without
        val erkannt: String,
        // Header names of the table for the selection per field; empty for formats without a table
        val spalten: List<String>,
        val felder: List<FeldZeile>,
        val parameter: List<Param>,
        // Preview: header and first rows of the mapped columns (or first text lines)
        val kopf: List<String>,
        val zeilen: List<List<String>>,
        // Short statements about the result (number of positions, period), already in the app's language
        val summe: List<String>,
        val fehler: List<ImportKern.Fehler>,
        val fehlerGesamt: Int,
        val bereit: Boolean,
    )

    interface Sitzung {
        val format: String
        fun modelOf(): Modell
        fun columnOf(feld: String, spalte: Int?)
        fun parameter(id: String, wert: String)

        // Number of saved rows or entries, 0 if nothing was saved
        fun persist(): Int
    }

    // Reason why the last file was not opened (key of the texts and detail), for the message; null without
    @Volatile var fehlerGrund: Pair<String, String>? = null

    // Opens a file for a format; format null: detect the format from name and content. null if nothing fits.
    fun openResource(format: String?, name: String, daten: ByteArray): Sitzung? {
        fehlerGrund = null
        if (daten.isEmpty() || daten.size > MAX_BYTES) return null
        val f = format ?: recognize(name, daten) ?: return null
        return when (f) {
            ETF -> ImportEtf.sessionOf(name, daten)
            else -> ImportWeitere.sessionOf(f, name, daten)
        }
    }

    // Detects the format: extension and markers (PAR1, %PDF), otherwise the header line of a CSV matches a schema
    fun recognize(name: String, daten: ByteArray): String? {
        val ende = name.substringAfterLast('.', "").lowercase()
        if (ende == "parquet" || (daten.size > 8 && String(daten, 0, 4, Charsets.ISO_8859_1) == "PAR1")) return OPTIONEN
        if (ende == "pdf" || (daten.size > 5 && String(daten, 0, 5, Charsets.ISO_8859_1) == "%PDF-")) return TRANSKRIPT
        if (ende == "md" || ende == "markdown") return TRANSKRIPT
        val kopf = String(daten, 0, minOf(daten.size, 4096), Charsets.ISO_8859_1).trimStart('\uFEFF', 'ï', '»', '¿', ' ', '\n', '\r', '\t')
        if (ende == "json" || kopf.startsWith("{") || kopf.startsWith("[")) return FUNDAMENTAL
        if (ende == "txt" && !kopf.contains(',') && !kopf.contains(';') && !kopf.contains('\t')) return TRANSKRIPT
        val t = runCatching { ImportKern.tableOf(daten) }.getOrNull() ?: return if (ende == "txt") TRANSKRIPT else null
        // Order: the most specific schema first
        for (f in listOf(OPTIONEN, ANLEIHEN, ETF, FUNDAMENTAL)) {
            if (runCatching { ImportKern.assignSymbols(t, ImportKern.importSchema(f)) }.getOrNull() != null) return f
        }
        // Intraday also without a header line (FirstRate)
        if (runCatching { ImportIntraday.previewOf(t) }.getOrNull() != null) return INTRADAY
        return if (ende == "txt") TRANSKRIPT else null
    }

    // Helpers for the sessions

    // Name without path
    fun fileNameFor(n: String): String = n.substringAfterLast('/').substringAfterLast('\\')

    fun modelWithTable(
        format: String, z: ImportKern.Zuordnung, t: ImportKern.Tabelle, schema: ImportKern.Schema, parameter: List<Param>, summe: List<String>,
        fehler: List<ImportKern.Fehler>, bereit: Boolean, vorschauFelder: List<String> = z.spalten.keys.toList(), ausblenden: Set<String> = emptySet(),
    ): Modell {
        val zeilen = ImportKern.dataRows(t, z).take(5).map { r -> vorschauFelder.map { z.valueFor(r, it) } }
        return Modell(
            format, z.voreinstellung?.name.orEmpty(), z.kopfNamen,
            schema.felder.filter { it.id !in ausblenden || z.hasEntry(it.id) }.map { FeldZeile(it.id, it.pflicht, z.spalten[it.id] ?: -1) },
            parameter, vorschauFelder.map { ImportTexte.t("feld." + it) }, zeilen, summe, fehler.take(MAX_FEHLER_ANZEIGE), fehler.size, bereit,
        )
    }

    const val MAX_FEHLER_ANZEIGE = 8
}
