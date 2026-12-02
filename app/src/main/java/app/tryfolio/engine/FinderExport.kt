package app.tryfolio.engine

import app.tryfolio.engine.FinderVorlagen.Feld

// CSV der Treffer im Aktienfinder [0.76]: eine Zeile je Wert mit den Kennzahlen der Liste und den Feldern der
// gewaehlten Grenzen. Deutsch mit Semikolon und Dezimalkomma, sonst Komma und Punkt wie die uebrigen Exporte (0.77),
// Anfuehrungszeichen nach RFC 4180.
// Kopfzeilen mit Einheit, unplausible Werte bleiben leer (dieselben Grenzen wie bei den Branchenmitteln des Finders),
// Spalten, die fast nie gefuellt sind, entfallen, wenn keine Grenze sie verlangt; optional eine Spalte mit dem Stand.
object FinderExport {

    // Immer dabei, in dieser Reihenfolge; die Felder der Grenzen kommen dahinter.
    val GRUNDFELDER = listOf(Feld.BOERSENWERT, Feld.KGV, Feld.KGV_ERWARTET, Feld.KBV, Feld.DIVIDENDE, Feld.ROE, Feld.VERSCHULDUNG, Feld.LEER)

    // Obergrenzen, ab denen ein Wert als Ausreisser oder Einheitenfehler gilt und leer bleibt (wie bei den Medianen in Aktienfinder.bewerten);
    // Werte unter oder gleich null zaehlen bei den Vielfachen ebenfalls nicht
    private val OBERGRENZE = mapOf(Feld.KGV to 150.0, Feld.KGV_ERWARTET to 150.0, Feld.KBV to 50.0)

    // Ab welchem Anteil gefuellter Zeilen eine Spalte bleibt, wenn keine Grenze sie verlangt
    const val MIN_ABDECKUNG = 0.10

    fun felder(grenzen: List<FinderVorlagen.Grenze>): List<Feld> = (GRUNDFELDER + grenzen.map { it.feld }).distinct()

    // Nur Werte, die alle Grenzen sicher erfuellen; ohne Grenzen alle.
    fun treffer(liste: List<Aktienfinder.Ergebnis>, grenzen: List<FinderVorlagen.Grenze>, jetzt: Long): List<Aktienfinder.Ergebnis> =
        if (grenzen.isEmpty()) liste else liste.filter { FinderVorlagen.pruefen(it.daten, grenzen, jetzt) == FinderVorlagen.Pruefung.JA }

    // [0.78] Wie oben mit dem Pruefergebnis der Auswahl: Regeln ueber den ganzen Markt (FinderRaster) lassen sich an
    // einem einzelnen Wert nicht nachpruefen. Ohne Pruefergebnis alle.
    fun treffer(liste: List<Aktienfinder.Ergebnis>, pruefung: Map<String, FinderVorlagen.Pruefung>): List<Aktienfinder.Ergebnis> =
        if (pruefung.isEmpty()) liste else liste.filter { pruefung[it.symbol] == FinderVorlagen.Pruefung.JA }

    private fun zelle(t: String, trenner: Char): String =
        if (t.any { it == trenner || it == '"' || it == '\n' || it == '\r' }) "\"" + t.replace("\"", "\"\"") + "\"" else t

    private fun zahl(v: Double?, deutsch: Boolean): String {
        if (v == null || !v.isFinite()) return ""
        val t = if (kotlin.math.abs(v) >= 1000) kotlin.math.round(v).toLong().toString() else (kotlin.math.round(v * 100) / 100.0).toString()
        return t.removeSuffix(".0").let { if (deutsch) it.replace('.', ',') else it }
    }

    // Wert eines Felds fuer die Datei: Vielfache ausserhalb von 0 bis zur Obergrenze bleiben leer
    internal fun wert(d: Aktienfinder.Daten, f: Feld, jetzt: Long): Double? {
        // Fehlt die Dividende in der Quelle, bleibt die Zelle leer (die Suche zaehlt sie als 0, die Datei darf das nicht)
        if (f == Feld.DIVIDENDE) return d.dividende?.takeIf { it.isFinite() && it >= 0.0 }
        val v = FinderVorlagen.wert(d, f, jetzt)?.takeIf { it.isFinite() } ?: return null
        if (f == Feld.BOERSENWERT) return v.takeIf { it > 0.0 }
        val grenze = OBERGRENZE[f] ?: return v
        if (!(v > 0.0 && v <= grenze)) return null
        // Untergrenzen wie die App sie kennt: ein KGV unter 1 und ein erwartetes KGV unter 2 oder unter 15 % des KGV sind
        // Einheiten- oder Datenfehler (Waehrung, Hinterlegungsschein) und bleiben leer
        if (f == Feld.KGV && v < MIN_KGV) return null
        if (f == Feld.KGV_ERWARTET) {
            if (v < MIN_KGV_ERWARTET) return null
            // Verglichen wird mit dem KGV, das selbst die Grenzen haelt (ein Ausreisser dient nicht als Massstab)
            val kgv = d.kgv?.takeIf { it in MIN_KGV..(OBERGRENZE[Feld.KGV] ?: Double.MAX_VALUE) }
            if (kgv != null && v < kgv * MIN_ANTEIL_ERWARTET) return null
        }
        return v
    }

    const val MIN_KGV = 1.0
    const val MIN_KGV_ERWARTET = 2.0
    const val MIN_ANTEIL_ERWARTET = 0.15

    // Felder, die bleiben: die Pflichtfelder (Felder der Grenzen) immer, die anderen nur mit genug gefuellten Zeilen
    internal fun behalteneFelder(liste: List<Aktienfinder.Ergebnis>, felder: List<Feld>, pflicht: Set<Feld>, jetzt: Long): List<Feld> {
        if (liste.isEmpty()) return felder
        return felder.filter { f ->
            f in pflicht || liste.count { wert(it.daten, f, jetzt) != null }.toDouble() / liste.size >= MIN_ABDECKUNG
        }
    }

    // kopf: Spaltennamen der festen Spalten (Symbol, Name, Land, Branche, Punktzahl) und je Feld seine Bezeichnung.
    // branche: Anzeigename der Branche zum Schluessel. einheit: Zusatz zur Bezeichnung eines Felds (Einheit, Waehrung), leer ohne.
    // pflicht: Felder, die auch bei kaum gefuellten Zeilen bleiben (null: alle bleiben). stand/standKopf: letzte Spalte mit dem Stand
    // der Datei (leer: keine). bom: Kennzeichnung UTF-8 am Dateianfang (deutsche Tabellenprogramme zeigen Umlaute sonst falsch).
    fun csv(
        liste: List<Aktienfinder.Ergebnis>, felder: List<Feld>, kopf: List<String>, jetzt: Long = System.currentTimeMillis(),
        deutsch: Boolean = false, branche: (String) -> String = { it }, einheit: (Feld) -> String = { "" },
        pflicht: Set<Feld>? = null, stand: String = "", standKopf: String = "", bom: Boolean = false, feldName: (Feld) -> String,
    ): String {
        val t = if (deutsch) ';' else ','
        val bleiben = if (pflicht == null) felder else behalteneFelder(liste, felder, pflicht, jetzt)
        val b = StringBuilder()
        if (bom) b.append('\uFEFF')
        val kopfzeile = kopf + bleiben.map { f -> feldName(f) + einheit(f).let { if (it.isBlank()) "" else " ($it)" } } + (if (standKopf.isBlank()) emptyList() else listOf(standKopf))
        b.append(kopfzeile.joinToString(t.toString()) { zelle(it, t) }).append("\r\n")
        for (e in liste) {
            val d = e.daten
            val zeile = listOf(d.symbol, d.name, d.land, branche(d.branche), zahl(e.gesamt, deutsch)) + bleiben.map { zahl(wert(d, it, jetzt), deutsch) } +
                (if (standKopf.isBlank()) emptyList() else listOf(stand))
            b.append(zeile.joinToString(t.toString()) { zelle(it, t) }).append("\r\n")
        }
        return b.toString()
    }
}
