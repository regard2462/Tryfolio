package app.tryfolio.engine

import app.tryfolio.engine.FinderVorlagen.Feld

// CSV of the hits in the stock finder [0.76]: one row per security with the metrics of the list and the fields of the
// chosen limits. German with semicolon and decimal comma, otherwise comma and dot like the other exports (0.77),
// quotes per RFC 4180.
// Header rows with unit, implausible values stay empty (the same limits as for the finder's industry averages),
// columns that are hardly ever filled are omitted if no limit requires them; optionally a column with the data date.
object FinderExport {

    // always included, in this order; the fields of the limits come after them.
    val GRUNDFELDER = listOf(Feld.BOERSENWERT, Feld.KGV, Feld.KGV_ERWARTET, Feld.KBV, Feld.DIVIDENDE, Feld.ROE, Feld.VERSCHULDUNG, Feld.LEER)

    // upper limits from which a value counts as an outlier or unit error and stays empty (as for the medians in Aktienfinder.bewerten);
    // values below or equal to zero also do not count for the multiples
    private val OBERGRENZE = mapOf(Feld.KGV to 150.0, Feld.KGV_ERWARTET to 150.0, Feld.KBV to 50.0)

    // from what share of filled rows a column stays if no limit requires it
    const val MIN_ABDECKUNG = 0.10

    fun fieldsOf(grenzen: List<FinderVorlagen.Grenze>): List<Feld> = (GRUNDFELDER + grenzen.map { it.feld }).distinct()

    // only securities that certainly meet all limits; without limits all.
    fun matchFor(liste: List<Aktienfinder.Ergebnis>, grenzen: List<FinderVorlagen.Grenze>, jetzt: Long): List<Aktienfinder.Ergebnis> =
        if (grenzen.isEmpty()) liste else liste.filter { FinderVorlagen.verify(it.daten, grenzen, jetzt) == FinderVorlagen.Pruefung.JA }

    // [0.78] as above with the check result of the selection: rules over the whole market (FinderRaster) cannot be
    // rechecked on a single security. Without a check result all.
    fun matchFor(liste: List<Aktienfinder.Ergebnis>, pruefung: Map<String, FinderVorlagen.Pruefung>): List<Aktienfinder.Ergebnis> =
        if (pruefung.isEmpty()) liste else liste.filter { pruefung[it.symbol] == FinderVorlagen.Pruefung.JA }

    private fun cellOf(t: String, trenner: Char): String =
        if (t.any { it == trenner || it == '"' || it == '\n' || it == '\r' }) "\"" + t.replace("\"", "\"\"") + "\"" else t

    private fun numberFrom(v: Double?, deutsch: Boolean): String {
        if (v == null || !v.isFinite()) return ""
        val t = if (kotlin.math.abs(v) >= 1000) kotlin.math.round(v).toLong().toString() else (kotlin.math.round(v * 100) / 100.0).toString()
        return t.removeSuffix(".0").let { if (deutsch) it.replace('.', ',') else it }
    }

    // value of a field for the file: multiples outside 0 to the upper limit stay empty
    internal fun valueFor(d: Aktienfinder.Daten, f: Feld, jetzt: Long): Double? {
        // if the dividend is missing in the source, the cell stays empty (the search counts it as 0, the file must not)
        if (f == Feld.DIVIDENDE) return d.dividende?.takeIf { it.isFinite() && it >= 0.0 }
        val v = FinderVorlagen.valueFor(d, f, jetzt)?.takeIf { it.isFinite() } ?: return null
        if (f == Feld.BOERSENWERT) return v.takeIf { it > 0.0 }
        val grenze = OBERGRENZE[f] ?: return v
        if (!(v > 0.0 && v <= grenze)) return null
        // lower limits as the app knows them: a P/E below 1 and a forward P/E below 2 or below 15 % of the P/E are
        // unit or data errors (currency, depositary receipt) and stay empty
        if (f == Feld.KGV && v < MIN_KGV) return null
        if (f == Feld.KGV_ERWARTET) {
            if (v < MIN_KGV_ERWARTET) return null
            // compared with the P/E that itself satisfies the limits (an outlier does not serve as yardstick)
            val kgv = d.kgv?.takeIf { it in MIN_KGV..(OBERGRENZE[Feld.KGV] ?: Double.MAX_VALUE) }
            if (kgv != null && v < kgv * MIN_ANTEIL_ERWARTET) return null
        }
        return v
    }

    const val MIN_KGV = 1.0
    const val MIN_KGV_ERWARTET = 2.0
    const val MIN_ANTEIL_ERWARTET = 0.15

    // fields that stay: the mandatory fields (fields of the limits) always, the others only with enough filled rows
    internal fun retainedFields(liste: List<Aktienfinder.Ergebnis>, felder: List<Feld>, pflicht: Set<Feld>, jetzt: Long): List<Feld> {
        if (liste.isEmpty()) return felder
        return felder.filter { f ->
            f in pflicht || liste.count { valueFor(it.daten, f, jetzt) != null }.toDouble() / liste.size >= MIN_ABDECKUNG
        }
    }

    // kopf: column names of the fixed columns (symbol, name, country, industry, score) and per field its label.
    // branche: display name of the industry for the key. einheit: addition to a field's label (unit, currency), empty without.
    // pflicht: fields that stay even with hardly filled rows (null: all stay). stand/standKopf: last column with the data date
    // of the file (empty: none). bom: UTF-8 marker at the start of the file (German spreadsheet programs otherwise show umlauts wrong).
    fun csv(
        liste: List<Aktienfinder.Ergebnis>, felder: List<Feld>, kopf: List<String>, jetzt: Long = System.currentTimeMillis(),
        deutsch: Boolean = false, branche: (String) -> String = { it }, einheit: (Feld) -> String = { "" },
        pflicht: Set<Feld>? = null, stand: String = "", standKopf: String = "", bom: Boolean = false, feldName: (Feld) -> String,
    ): String {
        val t = if (deutsch) ';' else ','
        val bleiben = if (pflicht == null) felder else retainedFields(liste, felder, pflicht, jetzt)
        val b = StringBuilder()
        if (bom) b.append('\uFEFF')
        val kopfzeile = kopf + bleiben.map { f -> feldName(f) + einheit(f).let { if (it.isBlank()) "" else " ($it)" } } + (if (standKopf.isBlank()) emptyList() else listOf(standKopf))
        b.append(kopfzeile.joinToString(t.toString()) { cellOf(it, t) }).append("\r\n")
        for (e in liste) {
            val d = e.daten
            val zeile = listOf(d.symbol, d.name, d.land, branche(d.branche), numberFrom(e.gesamt, deutsch)) + bleiben.map { numberFrom(valueFor(d, it, jetzt), deutsch) } +
                (if (standKopf.isBlank()) emptyList() else listOf(stand))
            b.append(zeile.joinToString(t.toString()) { cellOf(it, t) }).append("\r\n")
        }
        return b.toString()
    }
}
