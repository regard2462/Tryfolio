package app.tryfolio.engine

import java.io.File
import java.util.Locale

// Safe local storage and cache management (0.85):
// measures the space used by the local caches per category and allows targeted clearing.
// It counts and deletes only what is on the allowlist (files and folders that the app fetches again from the network without
// the user's doing and in which nothing accumulates that cannot be reloaded). Everything unknown stays untouched. Never
// touched are among others portfolios (account*.json, depots/), settings, lock, vault, own price files and imports (kursdateien/,
// importe/), reviews, histories (trends.json, ter-verlauf.json), alert and detector lists, salt, reported news and the
// pauses after rejected fetches.
object SpeicherVerwaltung085 {

    enum class Kategorie(val schluessel: String) {
        LOGOS("logos"),
        ETF("etf"),
        LAENDER("laender"),
        INSIDER("insider"),
        SONSTIGE("sonstige"),
        // [0.86] Self-recorded daily closing prices: cannot be reloaded, hence never part of "alle leeren" (clear all)
        AUFZEICHNUNG("aufzeichnung"),
    }

    data class Stand(
        val kategorie: Kategorie,
        val bytes: Long,
        val dateien: Int,
    )

    // Cache entries in the data folder by name (lowercase). Folders are counted and emptied including their content.
    private val EXAKT: Map<String, Kategorie> = mapOf(
        // Logos
        "logos" to Kategorie.LOGOS,
        // ETF holdings of the providers and positions from the reverse fetch
        "etf-anbieter" to Kategorie.ETF,
        "etf-positionen.json" to Kategorie.ETF,
        // Country and world data
        "globus" to Kategorie.LAENDER,
        "globus-markt" to Kategorie.LAENDER,
        "globus-mehr" to Kategorie.LAENDER,
        "globus-rezession.json" to Kategorie.LAENDER,
        "globus-esi.json" to Kategorie.LAENDER,
        "globus-cli.json" to Kategorie.LAENDER,
        "weltbank" to Kategorie.LAENDER,
        "ndgain" to Kategorie.LAENDER,
        "ndgain.json" to Kategorie.LAENDER,
        "jodi" to Kategorie.LAENDER,
        "jodi.json" to Kategorie.LAENDER,
        "handel" to Kategorie.LAENDER,
        "risiken" to Kategorie.LAENDER,
        "strom" to Kategorie.LAENDER,
        "lme" to Kategorie.LAENDER,
        "comex" to Kategorie.LAENDER,
        "imf-weo.json" to Kategorie.LAENDER,
        "herkunft.json" to Kategorie.LAENDER,
        "netz_auto.json" to Kategorie.LAENDER,
        // Insider, register and company data from open sources
        "bafin.json" to Kategorie.INSIDER,
        "sec.json" to Kategorie.INSIDER,
        "sec_formen.json" to Kategorie.INSIDER,
        "sec_bericht.json" to Kategorie.INSIDER,
        "gleif.json" to Kategorie.INSIDER,
        "struktur2.json" to Kategorie.INSIDER,
        "regierung_oge.json" to Kategorie.INSIDER,
        "fca-aktuell.csv" to Kategorie.INSIDER,
        "fca-historisch.csv" to Kategorie.INSIDER,
        "copytrading" to Kategorie.INSIDER,
        // Recording of the daily closing prices (market/Kursspur.kt)
        "kursspur" to Kategorie.AUFZEICHNUNG,
        // Prices, news and data bundles
        "stand" to Kategorie.SONSTIGE,
        "zweitnotiz.json" to Kategorie.SONSTIGE,
        "finder-bilanz.json" to Kategorie.SONSTIGE,
        "gesamtstimmung.txt" to Kategorie.SONSTIGE,
        "stimmung-aaii.txt" to Kategorie.SONSTIGE,
        "nyfed-rezession.txt" to Kategorie.SONSTIGE,
        "ipo-sperrfristen.txt" to Kategorie.SONSTIGE,
    )

    // Cache entries by name prefix: country files of the registers and company data stored per security
    private val PRAEFIX: List<Pair<String, Kategorie>> = listOf(
        "insider_" to Kategorie.INSIDER,
        "leerpositionen_" to Kategorie.INSIDER,
        "firma-" to Kategorie.INSIDER,
    )

    // Files in cache folders that are never deleted: pages the user fetched in the browser (globus/selbst_<land>.txt)
    private fun istGeschuetztInnen(ordnerName: String, dateiName: String): Boolean =
        ordnerName.lowercase(Locale.ROOT) == "globus" && dateiName.lowercase(Locale.ROOT).startsWith("selbst_")

    // Category of an entry in the data folder; null if it is not on the allowlist (then it stays untouched).
    internal fun kategorieVon(name: String): Kategorie? {
        val n = name.lowercase(Locale.ROOT)
        EXAKT[n]?.let { return it }
        for ((p, k) in PRAEFIX) if (n.startsWith(p)) return k
        return null
    }

    private fun groesseUndAnzahl(f: File, elternName: String? = null): Pair<Long, Int> {
        if (!f.exists()) return 0L to 0
        if (f.isFile) return f.length() to 1
        var bytes = 0L
        var count = 0
        val kinder = f.listFiles() ?: return 0L to 0
        for (k in kinder) {
            if (istGeschuetztInnen(f.name, k.name)) continue
            val (b, c) = groesseUndAnzahl(k, f.name)
            bytes += b
            count += c
        }
        return bytes to count
    }

    fun messen(ordner: File, zusatzCache: File? = null): List<Stand> {
        val summen = Kategorie.entries.associateWith { 0L to 0 }.toMutableMap()
        val wurzeln = listOfNotNull(ordner, zusatzCache?.takeIf { it.absolutePath != ordner.absolutePath })
        for (w in wurzeln) {
            val kinder = w.listFiles() ?: continue
            for (k in kinder) {
                val kat = kategorieVon(k.name) ?: continue
                val (b, c) = groesseUndAnzahl(k)
                val alt = summen.getValue(kat)
                summen[kat] = (alt.first + b) to (alt.second + c)
            }
        }
        return Kategorie.entries.map { kat ->
            val (b, c) = summen.getValue(kat)
            Stand(kat, b, c)
        }
    }

    // Deletes the content of a cache folder, without protected files in it; empty folders remain (the app recreates them when needed).
    private fun ordnerLeeren(ordner: File): Long {
        var frei = 0L
        val kinder = ordner.listFiles() ?: return 0L
        for (k in kinder) {
            if (istGeschuetztInnen(ordner.name, k.name)) continue
            if (k.isDirectory) {
                frei += ordnerLeeren(k)
                runCatching { k.delete() }
            } else {
                val b = k.length()
                if (k.delete()) frei += b
            }
        }
        return frei
    }

    // Deletes one category deliberately or all cache categories (kategorie == null); returns the bytes freed.
    fun leeren(ordner: File, kategorie: Kategorie? = null, zusatzCache: File? = null): Long {
        var frei = 0L
        val wurzeln = listOfNotNull(ordner, zusatzCache?.takeIf { it.absolutePath != ordner.absolutePath })
        for (w in wurzeln) {
            val kinder = w.listFiles() ?: continue
            for (k in kinder) {
                val kat = kategorieVon(k.name) ?: continue
                if (kategorie != null && kat != kategorie) continue
                // The recording cannot be reloaded: only on explicit request (kategorie = AUFZEICHNUNG)
                if (kategorie == null && kat == Kategorie.AUFZEICHNUNG) continue
                if (k.isDirectory) {
                    frei += ordnerLeeren(k)
                    // The folder itself only if nothing protected remained in it
                    runCatching { k.delete() }
                } else {
                    val b = k.length()
                    if (k.delete()) frei += b
                }
            }
        }
        return frei
    }

    fun formatGroesse(bytes: Long, deutsch: Boolean): String {
        val b = bytes.coerceAtLeast(0L)
        val loc = if (deutsch) Locale.GERMAN else Locale.US
        return when {
            b >= 1_073_741_824L -> String.format(loc, "%.2f GB", b / 1_073_741_824.0)
            b >= 1_048_576L -> String.format(loc, "%.1f MB", b / 1_048_576.0)
            b >= 1_024L -> String.format(loc, "%.0f KB", b / 1_024.0)
            else -> "$b B"
        }
    }
}
