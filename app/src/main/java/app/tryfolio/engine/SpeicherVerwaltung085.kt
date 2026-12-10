package app.tryfolio.engine

import java.io.File
import java.util.Locale

// Sichere lokale Speicher- und Cache-Verwaltung (0.85):
// Misst den Platzbedarf der lokalen Caches nach Kategorie und erlaubt gezieltes Leeren.
// Es zaehlt und loescht nur, was auf der Positivliste steht (Dateien und Ordner, die die App ohne Zutun des Nutzers wieder aus dem
// Netz holt und in denen sich nichts ansammelt, was sich nicht neu laden laesst). Alles Unbekannte bleibt unberuehrt. Nie angefasst
// werden unter anderem Depots (account*.json, depots/), Einstellungen, Sperre, Tresor, eigene Kursdateien und Importe (kursdateien/,
// importe/), Rueckblicke, Verlaeufe (trends.json, ter-verlauf.json), Alarm- und Melderlisten, Salz, gemeldete Nachrichten und die
// Pausen nach abgelehnten Abrufen.
object SpeicherVerwaltung085 {

    enum class Kategorie(val schluessel: String) {
        LOGOS("logos"),
        ETF("etf"),
        LAENDER("laender"),
        INSIDER("insider"),
        SONSTIGE("sonstige"),
        // [0.86] Selbst aufgezeichnete Tagesschlusskurse: nicht neu ladbar, darum nie in "alle leeren"
        AUFZEICHNUNG("aufzeichnung"),
    }

    data class Stand(
        val kategorie: Kategorie,
        val bytes: Long,
        val dateien: Int,
    )

    // Cache-Eintraege im Datenordner nach Name (klein geschrieben). Ordner werden samt Inhalt gezaehlt und geleert.
    private val EXAKT: Map<String, Kategorie> = mapOf(
        // Logos
        "logos" to Kategorie.LOGOS,
        // ETF-Bestaende der Anbieter und Positionen aus dem Rueckwaertsabruf
        "etf-anbieter" to Kategorie.ETF,
        "etf-positionen.json" to Kategorie.ETF,
        // Laender- und Weltdaten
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
        // Insider-, Register- und Firmendaten aus offenen Quellen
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
        // Aufzeichnung der Tagesschlusskurse (market/Kursspur.kt)
        "kursspur" to Kategorie.AUFZEICHNUNG,
        // Kurse, Nachrichten und Datenbuendel
        "stand" to Kategorie.SONSTIGE,
        "zweitnotiz.json" to Kategorie.SONSTIGE,
        "finder-bilanz.json" to Kategorie.SONSTIGE,
        "gesamtstimmung.txt" to Kategorie.SONSTIGE,
        "stimmung-aaii.txt" to Kategorie.SONSTIGE,
        "nyfed-rezession.txt" to Kategorie.SONSTIGE,
        "ipo-sperrfristen.txt" to Kategorie.SONSTIGE,
    )

    // Cache-Eintraege nach Namensanfang: Landesdateien der Register und je Wert abgelegte Firmendaten
    private val PRAEFIX: List<Pair<String, Kategorie>> = listOf(
        "insider_" to Kategorie.INSIDER,
        "leerpositionen_" to Kategorie.INSIDER,
        "firma-" to Kategorie.INSIDER,
    )

    // Dateien in Cache-Ordnern, die nie geloescht werden: vom Nutzer im Browser geholte Seiten (globus/selbst_<land>.txt)
    private fun istGeschuetztInnen(ordnerName: String, dateiName: String): Boolean =
        ordnerName.lowercase(Locale.ROOT) == "globus" && dateiName.lowercase(Locale.ROOT).startsWith("selbst_")

    // Kategorie eines Eintrags im Datenordner; null, wenn er nicht auf der Positivliste steht (dann bleibt er unberuehrt).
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

    // Loescht den Inhalt eines Cache-Ordners, ohne geschuetzte Dateien darin; leere Ordner bleiben (die App legt sie bei Bedarf neu an).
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

    // Loescht gezielt eine Kategorie oder alle Cache-Kategorien (kategorie == null); liefert freigegebene Bytes.
    fun leeren(ordner: File, kategorie: Kategorie? = null, zusatzCache: File? = null): Long {
        var frei = 0L
        val wurzeln = listOfNotNull(ordner, zusatzCache?.takeIf { it.absolutePath != ordner.absolutePath })
        for (w in wurzeln) {
            val kinder = w.listFiles() ?: continue
            for (k in kinder) {
                val kat = kategorieVon(k.name) ?: continue
                if (kategorie != null && kat != kategorie) continue
                // Die Aufzeichnung lässt sich nicht neu laden: nur auf ausdrücklichen Wunsch (kategorie = AUFZEICHNUNG)
                if (kategorie == null && kat == Kategorie.AUFZEICHNUNG) continue
                if (k.isDirectory) {
                    frei += ordnerLeeren(k)
                    // Der Ordner selbst nur, wenn nichts Geschuetztes darin blieb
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
