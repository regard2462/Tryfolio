package app.tryfolio.engine

import app.tryfolio.i18n.ImportTexte

// Gemeinsame Form aller Importformate: Eine Sitzung haelt die eingelesene Datei, liefert das Modell fuer die Vorschau
// (erkannter Anbieter, Spaltenzuordnung, Parameter, erste Zeilen, Fehler je Zeile) und speichert am Ende. Die Oberflaeche
// (ui/ImportBereich.kt) kennt nur diese Form, jedes Format steckt hinter seiner Sitzung.
object ImportFormate {
    const val ETF = "etf"
    const val ANLEIHEN = "anleihen"
    const val TRANSKRIPT = "transkript"
    const val FUNDAMENTAL = "fundamental"
    const val OPTIONEN = "optionen"
    const val INTRADAY = "intraday"
    val ALLE = listOf(ETF, ANLEIHEN, TRANSKRIPT, FUNDAMENTAL, OPTIONEN, INTRADAY)

    // Hoechste Dateigroesse eines Imports
    const val MAX_BYTES = 200L * 1024 * 1024

    // spalte: Index in der Tabelle, -1 ohne Zuordnung
    class FeldZeile(val id: String, val pflicht: Boolean, val spalte: Int)

    class Param(val id: String, val wert: String, val pflicht: Boolean)

    class Modell(
        val format: String,
        // Name der erkannten Voreinstellung (iShares, Databento ...), leer ohne
        val erkannt: String,
        // Kopfnamen der Tabelle fuer die Auswahl je Feld; leer bei Formaten ohne Tabelle
        val spalten: List<String>,
        val felder: List<FeldZeile>,
        val parameter: List<Param>,
        // Vorschau: Kopf und erste Zeilen der zugeordneten Spalten (oder erste Textzeilen)
        val kopf: List<String>,
        val zeilen: List<List<String>>,
        // Kurze Aussagen ueber das Ergebnis (Zahl der Positionen, Zeitraum), schon in der Sprache der App
        val summe: List<String>,
        val fehler: List<ImportKern.Fehler>,
        val fehlerGesamt: Int,
        val bereit: Boolean,
    )

    interface Sitzung {
        val format: String
        fun modell(): Modell
        fun spalte(feld: String, spalte: Int?)
        fun parameter(id: String, wert: String)

        // Zahl der gespeicherten Zeilen oder Eintraege, 0 wenn nichts gespeichert wurde
        fun speichern(): Int
    }

    // Grund, warum die letzte Datei nicht geoeffnet wurde (Schluessel der Texte und Einzelheit), fuer die Meldung; null ohne
    @Volatile var fehlerGrund: Pair<String, String>? = null

    // Oeffnet eine Datei fuer ein Format; format null: Format am Namen und Inhalt erkennen. null, wenn nichts passt.
    fun oeffnen(format: String?, name: String, daten: ByteArray): Sitzung? {
        fehlerGrund = null
        if (daten.isEmpty() || daten.size > MAX_BYTES) return null
        val f = format ?: erkennen(name, daten) ?: return null
        return when (f) {
            ETF -> ImportEtf.sitzung(name, daten)
            else -> ImportWeitere.sitzung(f, name, daten)
        }
    }

    // Erkennt das Format: Endung und Kennzeichen (PAR1, %PDF), sonst passt die Kopfzeile einer CSV auf ein Schema
    fun erkennen(name: String, daten: ByteArray): String? {
        val ende = name.substringAfterLast('.', "").lowercase()
        if (ende == "parquet" || (daten.size > 8 && String(daten, 0, 4, Charsets.ISO_8859_1) == "PAR1")) return OPTIONEN
        if (ende == "pdf" || (daten.size > 5 && String(daten, 0, 5, Charsets.ISO_8859_1) == "%PDF-")) return TRANSKRIPT
        if (ende == "md" || ende == "markdown") return TRANSKRIPT
        val kopf = String(daten, 0, minOf(daten.size, 4096), Charsets.ISO_8859_1).trimStart('\uFEFF', 'ï', '»', '¿', ' ', '\n', '\r', '\t')
        if (ende == "json" || kopf.startsWith("{") || kopf.startsWith("[")) return FUNDAMENTAL
        if (ende == "txt" && !kopf.contains(',') && !kopf.contains(';') && !kopf.contains('\t')) return TRANSKRIPT
        val t = runCatching { ImportKern.tabelle(daten) }.getOrNull() ?: return if (ende == "txt") TRANSKRIPT else null
        // Reihenfolge: das spezifischste Schema zuerst
        for (f in listOf(OPTIONEN, ANLEIHEN, ETF, FUNDAMENTAL)) {
            if (runCatching { ImportKern.zuordnen(t, ImportKern.schema(f)) }.getOrNull() != null) return f
        }
        // Intraday auch ohne Kopfzeile (FirstRate)
        if (runCatching { ImportIntraday.vorschau(t) }.getOrNull() != null) return INTRADAY
        return if (ende == "txt") TRANSKRIPT else null
    }

    // Hilfen fuer die Sitzungen

    // Name ohne Pfad
    fun dateiname(n: String): String = n.substringAfterLast('/').substringAfterLast('\\')

    fun modellMitTabelle(
        format: String, z: ImportKern.Zuordnung, t: ImportKern.Tabelle, schema: ImportKern.Schema, parameter: List<Param>, summe: List<String>,
        fehler: List<ImportKern.Fehler>, bereit: Boolean, vorschauFelder: List<String> = z.spalten.keys.toList(), ausblenden: Set<String> = emptySet(),
    ): Modell {
        val zeilen = ImportKern.datenzeilen(t, z).take(5).map { r -> vorschauFelder.map { z.wert(r, it) } }
        return Modell(
            format, z.voreinstellung?.name.orEmpty(), z.kopfNamen,
            schema.felder.filter { it.id !in ausblenden || z.hat(it.id) }.map { FeldZeile(it.id, it.pflicht, z.spalten[it.id] ?: -1) },
            parameter, vorschauFelder.map { ImportTexte.t("feld." + it) }, zeilen, summe, fehler.take(MAX_FEHLER_ANZEIGE), fehler.size, bereit,
        )
    }

    const val MAX_FEHLER_ANZEIGE = 8
}
