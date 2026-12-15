package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.pow

// Faktornoten A+ bis F im Branchenvergleich (Bewertung, Wachstum, Rentabilitaet, Momentum, Schaetzungsaenderungen) und
// Dividendennoten (Sicherheit, Wachstum, Rendite, Bestaendigkeit). Reine Rechnung ohne Netz.
//
// Verfahren je Note:
//  1. Gruppe: die Branche der Aktie, wenn mindestens MIN_GRUPPE Werte der Gruppe die Kennzahlen liefern, sonst der Sektor,
//     sonst der ganze Markt (die Liste, die uebergeben wird). Eine Note hat genau eine Gruppe.
//  2. Je Kennzahl das Perzentil in der Gruppe, p = (Rang - 0,5) / n bei Mittelrang fuer gleiche Werte. Kennzahlen, bei
//     denen kleiner besser ist, zaehlen mit umgekehrtem Rang; Verhaeltnisse mit Verlust-Problemen (KGV, KUV, EV/EBITDA, PEG,
//     KBV) gehen als Kehrwert ein (Gewinnrendite statt KGV), ein Verlust ist damit von selbst schlecht.
//  3. Gruppennote: Mittel der vorhandenen Perzentile, mindestens die Haelfte der Kennzahlen der Gruppe, sonst keine Note.
//     Nie mit null oder Mittelwert aufgefuellt.
//  4. Das Mittel klumpt um 50. Deshalb steht es erneut als Perzentil unter allen Werten der Gruppe mit Mittel, und erst dieses
//     Endperzentil entscheidet ueber die Stufe.
// Die Formeln (Payout, Free-Cashflow-Payout, Deckung durch Cashflow, Aktionaersrendite, Schaetzwachstum) und die Rangnormierung stehen
// in den Abschnitten unten; die Lizenzhinweise zu den Vorbildern der Rechenwege stehen in NOTICE.
object Faktornoten {

    // Stufen nach Endperzentil. Ein Wert genau auf der Schwelle gehoert zur hoeheren Stufe.
    enum class Note(val text: String, val ab: Double) {
        A_PLUS("A+", 92.0), A("A", 84.0), A_MINUS("A-", 76.0),
        B_PLUS("B+", 68.0), B("B", 58.0), B_MINUS("B-", 48.0),
        C_PLUS("C+", 40.0), C("C", 32.0), C_MINUS("C-", 24.0),
        D_PLUS("D+", 17.0), D("D", 10.0), D_MINUS("D-", 5.0),
        F("F", Double.NEGATIVE_INFINITY),
    }

    fun note(p: Double): Note = Note.entries.first { p >= it.ab }

    // Mindestzahl an Werten einer Gruppe, damit sie als Vergleich gilt.
    const val MIN_GRUPPE = 10

    // Die Rendite zaehlt nur bis zu diesem Perzentil, damit extreme Renditen kein A+ bekommen.
    const val DECKEL_RENDITE = 90.0

    // Bei Verdacht auf eine Dividendenfalle steht die Renditenote hoechstens auf diesem Perzentil (C-).
    const val FALLE_PERZENTIL = 30.0

    // Rendite ueber dem Doppelten des Medians der Gruppe gilt als auffaellig.
    const val FALLE_FAKTOR = 2.0

    // Eine Dividende gilt als gekuerzt, wenn sie um mehr als diesen Anteil unter dem Vorjahr liegt (Waehrung, Rundung).
    const val KUERZUNG_TOLERANZ = 0.02

    // Ersatzwert fuer „schlechter als jeder echte Wert“ bei Kennzahlen, bei denen kleiner besser ist (Payout bei Verlust).
    const val SCHLECHTESTER_PAYOUT = 1000.0

    // Ersatzwert fuer eine Gewinnrendite bei Verlust (unter jedem echten Wert).
    const val VERLUST_RENDITE = -100.0

    enum class Ebene { BRANCHE, SEKTOR, MARKT }

    enum class Einheit { PROZENT, FAKTOR, PUNKTE, JAHRE, ANZAHL }

    // hoeherBesser: bei false zaehlt der kleinere Wert besser. kehrwert: der gespeicherte Wert ist der Kehrwert des
    // gezeigten Verhaeltnisses (Gewinnrendite je Kurs statt KGV), die Anzeige rechnet zurueck.
    enum class Kz(val hoeherBesser: Boolean, val einheit: Einheit, val kehrwert: Boolean = false) {
        GEWINNRENDITE(true, Einheit.PROZENT), GEWINNRENDITE_ERW(true, Einheit.PROZENT), FCF_RENDITE(true, Einheit.PROZENT),
        EBITDA_RENDITE(true, Einheit.FAKTOR, true), UMSATZ_RENDITE(true, Einheit.FAKTOR, true),
        PEG_RENDITE(true, Einheit.FAKTOR, true), BUCHWERT_RENDITE(true, Einheit.FAKTOR, true),
        UMSATZ_CAGR(true, Einheit.PROZENT), EPS_CAGR(true, Einheit.PROZENT), GEWINN_ERWARTET(true, Einheit.PROZENT),
        GEWINN_FOLGEJAHR(true, Einheit.PROZENT), UMSATZ_QUARTAL(true, Einheit.PROZENT),
        ROE(true, Einheit.PROZENT), ROA(true, Einheit.PROZENT), ROIC(true, Einheit.PROZENT), BRUTTOMARGE(true, Einheit.PROZENT),
        EBIT_MARGE(true, Einheit.PROZENT), NETTOMARGE(true, Einheit.PROZENT), FSCORE(true, Einheit.PUNKTE),
        // [0.90] Gross Profitability: Bruttogewinn je Bilanzsumme in Prozent (Novy-Marx 2013)
        GROSS_PROFIT(true, Einheit.PROZENT),
        RENDITE_12M(true, Einheit.PROZENT), LINIE200(true, Einheit.PROZENT), LINIE50(true, Einheit.PROZENT), HOCH52(true, Einheit.PROZENT),
        REV_90(true, Einheit.PROZENT), REV_30(true, Einheit.PROZENT), REV_BREITE(true, Einheit.PROZENT),
        FCF_PAYOUT(false, Einheit.PROZENT), GEWINN_PAYOUT(false, Einheit.PROZENT), DECKUNG(true, Einheit.FAKTOR),
        VERSCHULDUNG(false, Einheit.FAKTOR), ZINSDECKUNG(true, Einheit.FAKTOR),
        DPS_CAGR3(true, Einheit.PROZENT), DPS_CAGR5(true, Einheit.PROZENT),
        AKTIONAERSRENDITE(true, Einheit.PROZENT),
        JAHRE_OHNE_KUERZUNG(true, Einheit.JAHRE), KUERZUNGEN(false, Einheit.ANZAHL);

        // Wert so, wie ihn die Anzeige nennt (bei Kehrwerten das Verhaeltnis), null bei null.
        fun anzeige(v: Double): Double? = if (kehrwert) (if (v > 0) 1.0 / v else null) else v
    }

    // Eine Note: ihre Kennzahlen je Finanzwert und sonst, der Deckel fuer das Perzentil.
    enum class Baustein(val dividende: Boolean, val normal: List<Kz>, val finanz: List<Kz> = normal, val deckel: Double = 100.0) {
        BEWERTUNG(
            false,
            listOf(Kz.GEWINNRENDITE, Kz.GEWINNRENDITE_ERW, Kz.FCF_RENDITE, Kz.EBITDA_RENDITE, Kz.UMSATZ_RENDITE, Kz.PEG_RENDITE),
            listOf(Kz.GEWINNRENDITE, Kz.GEWINNRENDITE_ERW, Kz.BUCHWERT_RENDITE, Kz.PEG_RENDITE),
        ),
        WACHSTUM(false, listOf(Kz.UMSATZ_CAGR, Kz.EPS_CAGR, Kz.GEWINN_ERWARTET, Kz.GEWINN_FOLGEJAHR, Kz.UMSATZ_QUARTAL)),
        RENTABILITAET(
            false,
            listOf(Kz.ROE, Kz.ROIC, Kz.BRUTTOMARGE, Kz.EBIT_MARGE, Kz.NETTOMARGE, Kz.FSCORE, Kz.GROSS_PROFIT),
            listOf(Kz.ROE, Kz.ROA, Kz.NETTOMARGE),
        ),
        MOMENTUM(false, listOf(Kz.RENDITE_12M, Kz.LINIE200, Kz.LINIE50, Kz.HOCH52)),
        REVISIONEN(false, listOf(Kz.REV_90, Kz.REV_30, Kz.REV_BREITE)),
        DIV_SICHERHEIT(true, listOf(Kz.FCF_PAYOUT, Kz.GEWINN_PAYOUT, Kz.DECKUNG, Kz.VERSCHULDUNG, Kz.ZINSDECKUNG)),
        DIV_WACHSTUM(true, listOf(Kz.DPS_CAGR3, Kz.DPS_CAGR5)),
        DIV_RENDITE(true, listOf(Kz.AKTIONAERSRENDITE), deckel = DECKEL_RENDITE),
        DIV_BESTAENDIGKEIT(true, listOf(Kz.JAHRE_OHNE_KUERZUNG, Kz.KUERZUNGEN));

        fun kennzahlen(istFinanz: Boolean): List<Kz> = if (istFinanz) finanz else normal

        // Mindestzahl vorhandener Kennzahlen: die Haelfte, aufgerundet.
        // [0.90] Gross Profitability kam in 0.90 als siebte Kennzahl der Rentabilitaet dazu und hob die Mindestzahl von 3 auf 4: sie zaehlt nicht mit, damit keine Note verloren geht
        fun mindestens(istFinanz: Boolean): Int = (kennzahlen(istFinanz).count { it != Kz.GROSS_PROFIT } + 1) / 2
    }

    val FAKTOREN = listOf(Baustein.BEWERTUNG, Baustein.WACHSTUM, Baustein.RENTABILITAET, Baustein.MOMENTUM, Baustein.REVISIONEN)
    val DIVIDENDEN = listOf(Baustein.DIV_SICHERHEIT, Baustein.DIV_WACHSTUM, Baustein.DIV_RENDITE, Baustein.DIV_BESTAENDIGKEIT)

    // Sektoren aus den Branchen des Katalogs, fuer die zweite Ebene. Schluessel fuer die Anzeige (FaktornotenTexte).
    private val SEKTOR_VON_BRANCHE = mapOf(
        "SOFTWARE" to "TECHNOLOGIE", "COMPUTER" to "TECHNOLOGIE", "HALBLEITER" to "TECHNOLOGIE", "ELEKTRO" to "TECHNOLOGIE",
        "BANKEN" to "FINANZEN", "VERSICHERUNG" to "FINANZEN", "HOLDINGS" to "FINANZEN",
        "GESUNDHEIT" to "GESUNDHEIT", "PHARMA" to "GESUNDHEIT", "BIOTECH" to "GESUNDHEIT",
        "MASCHINEN" to "INDUSTRIE", "BAU" to "INDUSTRIE", "VERKEHR" to "INDUSTRIE", "LUFTFAHRT" to "INDUSTRIE", "DIENSTLEISTUNGEN" to "INDUSTRIE",
        "EINZELHANDEL" to "KONSUM_ZYKLISCH", "FAHRZEUGE" to "KONSUM_ZYKLISCH", "GASTGEWERBE" to "KONSUM_ZYKLISCH", "TEXTIL" to "KONSUM_ZYKLISCH",
        "NAHRUNG" to "KONSUM_BASIS", "ALKOHOL_TABAK" to "KONSUM_BASIS", "HANDEL" to "KONSUM_BASIS", "KONSUM" to "KONSUM_BASIS",
        "OEL_GAS" to "ENERGIE",
        "CHEMIE" to "GRUNDSTOFFE", "BERGBAU" to "GRUNDSTOFFE", "FORST" to "GRUNDSTOFFE",
        "VERSORGER" to "VERSORGER", "UMWELT" to "VERSORGER",
        "IMMOBILIEN" to "IMMOBILIEN",
        "TELEKOM" to "KOMMUNIKATION", "MEDIEN" to "KOMMUNIKATION",
    )

    // Sektornamen der Quelle (Yahoo) auf dieselben Schluessel, fuer Werte ausserhalb des Katalogs.
    private val SEKTOR_VON_QUELLE = mapOf(
        "technology" to "TECHNOLOGIE", "financial services" to "FINANZEN", "healthcare" to "GESUNDHEIT", "industrials" to "INDUSTRIE",
        "consumer cyclical" to "KONSUM_ZYKLISCH", "consumer defensive" to "KONSUM_BASIS", "energy" to "ENERGIE",
        "basic materials" to "GRUNDSTOFFE", "utilities" to "VERSORGER", "real estate" to "IMMOBILIEN", "communication services" to "KOMMUNIKATION",
    )

    // Sektor einer Aktie: erst aus der Branche des Katalogs, sonst aus dem Sektor der Quelle; leer, wenn beides fehlt.
    fun sektorVon(branche: String, quellSektor: String): String =
        SEKTOR_VON_BRANCHE[branche] ?: SEKTOR_VON_QUELLE[quellSektor.trim().lowercase()].orEmpty()

    // Eine Aktie mit ihren Werten (schon in der Richtung der Kennzahl, Kehrwerte gerechnet). Fehlende Werte fehlen in der Map.
    // finanz: Banken und Versicherer (andere Kennzahlen). zahlt: zahlt eine Dividende.
    class Zeile(
        val symbol: String, val branche: String, val sektor: String, val finanz: Boolean, val zahlt: Boolean, val werte: Map<Kz, Double>,
    )

    class KzWert(val kz: Kz, val wert: Double, val perzentil: Double, val n: Int)

    class Gruppe(val ebene: Ebene, val schluessel: String, val groesse: Int)

    enum class Grund { ZU_WENIG_KENNZAHLEN, ZU_WENIG_VERGLEICH }

    enum class Hinweis { DECKEL, FALLE }

    // note und perzentil fehlen, wenn grund gesetzt ist. verfuegbar: Kennzahlen der Aktie, moeglich: Kennzahlen der Note.
    class Ergebnis(
        val baustein: Baustein, val note: Note?, val perzentil: Double?, val gruppe: Gruppe?, val kennzahlen: List<KzWert>,
        val verfuegbar: Int, val moeglich: Int, val grund: Grund?, val hinweis: Hinweis? = null,
    )

    // Perzentil von wert unter den sortierten Werten der Gruppe (der Wert gehoert dazu). Mittelrang bei gleichen Werten;
    // bei hoeherBesser=false zaehlt der kleinere Wert besser. Ohne Streuung (alle gleich) ergibt es 50.
    fun perzentil(wert: Double, sortiert: DoubleArray, hoeherBesser: Boolean = true): Double {
        val n = sortiert.size
        if (n == 0) return 50.0
        val unter = untereGrenze(sortiert, wert)
        val bis = obereGrenze(sortiert, wert)
        val gleich = bis - unter
        val schlechter = if (hoeherBesser) unter else n - bis
        return (schlechter + gleich / 2.0) / n * 100.0
    }

    private fun untereGrenze(a: DoubleArray, x: Double): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (a[m] < x) lo = m + 1 else hi = m }
        return lo
    }

    private fun obereGrenze(a: DoubleArray, x: Double): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (a[m] <= x) lo = m + 1 else hi = m }
        return lo
    }

    // Mitglieder einer Ebene fuer die Aktie ziel; ziel gehoert immer dazu.
    internal fun mitglieder(ebene: Ebene, ziel: Zeile, alle: List<Zeile>): List<Zeile> {
        val l = when (ebene) {
            Ebene.BRANCHE -> if (ziel.branche.isBlank()) emptyList() else alle.filter { it.branche == ziel.branche }
            Ebene.SEKTOR -> if (ziel.sektor.isBlank()) emptyList() else alle.filter { it.sektor == ziel.sektor }
            Ebene.MARKT -> alle
        }
        return if (l.any { it.symbol == ziel.symbol }) l.map { if (it.symbol == ziel.symbol) ziel else it } else l + ziel
    }

    private fun schluessel(ebene: Ebene, ziel: Zeile): String = when (ebene) {
        Ebene.BRANCHE -> ziel.branche
        Ebene.SEKTOR -> ziel.sektor
        Ebene.MARKT -> ""
    }

    // Eine Note fuer die Aktie ziel gegen die Liste alle.
    fun bewerten(ziel: Zeile, alle: List<Zeile>, b: Baustein): Ergebnis {
        val liste = b.kennzahlen(ziel.finanz)
        val moeglich = liste.size
        val mind = b.mindestens(ziel.finanz)
        val vorhanden = liste.filter { ziel.werte.containsKey(it) }
        if (vorhanden.size < mind) return Ergebnis(b, null, null, null, emptyList(), vorhanden.size, moeglich, Grund.ZU_WENIG_KENNZAHLEN)
        for (ebene in Ebene.entries) {
            val gruppe = mitglieder(ebene, ziel, alle)
            if (gruppe.size < MIN_GRUPPE) continue
            // Sortierte Werte je Kennzahl; nur Kennzahlen mit genug Werten in dieser Gruppe zaehlen
            val sortiert = HashMap<Kz, DoubleArray>()
            for (kz in vorhanden) {
                val w = gruppe.mapNotNull { it.werte[kz] }.toDoubleArray()
                if (w.size >= MIN_GRUPPE) { w.sort(); sortiert[kz] = w }
            }
            val nutzbar = vorhanden.filter { it in sortiert }
            if (nutzbar.size < mind) continue
            fun mittel(z: Zeile): Double? {
                val ps = nutzbar.mapNotNull { kz -> z.werte[kz]?.let { perzentil(it, sortiert.getValue(kz), kz.hoeherBesser) } }
                return if (ps.size >= mind) ps.average() else null
            }
            val kz = nutzbar.map { k ->
                val v = ziel.werte.getValue(k)
                KzWert(k, v, perzentil(v, sortiert.getValue(k), k.hoeherBesser), sortiert.getValue(k).size)
            }
            val eigenes = ps(kz)
            val endperzentil: Double
            val n: Int
            if (nutzbar.size == 1) {
                // Ein einziges Mittel ist schon das Perzentil, ein zweiter Schritt aendert nichts
                endperzentil = kz.first().perzentil
                n = kz.first().n
            } else {
                val mittel = gruppe.mapNotNull { mittel(it) }
                if (mittel.size < MIN_GRUPPE) continue
                val eig = eigenes ?: continue
                endperzentil = perzentil(eig, mittel.sorted().toDoubleArray())
                n = mittel.size
            }
            val gedeckelt = endperzentil > b.deckel
            val p = minOf(endperzentil, b.deckel)
            return Ergebnis(
                b, note(p), p, Gruppe(ebene, schluessel(ebene, ziel), n), kz, vorhanden.size, moeglich, null,
                if (gedeckelt) Hinweis.DECKEL else null,
            )
        }
        return Ergebnis(b, null, null, null, emptyList(), vorhanden.size, moeglich, Grund.ZU_WENIG_VERGLEICH)
    }

    // Mittel der Perzentile einer Kennzahlenliste; null ohne Eintrag.
    private fun ps(kz: List<KzWert>): Double? = kz.takeIf { it.isNotEmpty() }?.map { it.perzentil }?.average()

    // Ergebnis der Dividendennoten: die vier Teilnoten und der Hinweis auf eine moegliche Dividendenfalle.
    class Dividende(val teile: List<Ergebnis>, val falle: Boolean)

    // Dividendennoten; null, wenn die Aktie keine Dividende zahlt. Als Vergleich dienen nur Werte, die Dividende zahlen.
    fun dividende(ziel: Zeile, alle: List<Zeile>): Dividende? {
        if (!ziel.zahlt) return null
        val zahler = alle.filter { it.zahlt || it.symbol == ziel.symbol }
        val teile = DIVIDENDEN.map { bewerten(ziel, zahler, it) }.toMutableList()
        val i = teile.indexOfFirst { it.baustein == Baustein.DIV_RENDITE }
        val r = teile[i]
        val rendite = ziel.werte[Kz.AKTIONAERSRENDITE]
        val gruppe = r.gruppe
        var falle = false
        if (rendite != null && gruppe != null && r.perzentil != null) {
            val m = mitglieder(gruppe.ebene, ziel, zahler).mapNotNull { it.werte[Kz.AKTIONAERSRENDITE] }.sorted()
            val median = if (m.isEmpty()) null else if (m.size % 2 == 1) m[m.size / 2] else (m[m.size / 2 - 1] + m[m.size / 2]) / 2.0
            val zuHoch = median != null && median > 0 && rendite > FALLE_FAKTOR * median
            val payout = (ziel.werte[Kz.GEWINN_PAYOUT] ?: 0.0) > 100.0 || (ziel.werte[Kz.FCF_PAYOUT] ?: 0.0) > 100.0
            falle = zuHoch && payout
            if (falle && r.perzentil > FALLE_PERZENTIL) {
                teile[i] = Ergebnis(r.baustein, note(FALLE_PERZENTIL), FALLE_PERZENTIL, r.gruppe, r.kennzahlen, r.verfuegbar, r.moeglich, null, Hinweis.FALLE)
            }
        }
        return Dividende(teile, falle)
    }

    // Mindestzahl an Faktoren mit Note, damit es eine Gesamtnote gibt.
    const val MIN_GESAMT = 3

    // Gesamtnote der fuenf Faktoren: Mittel der Perzentile (gleich gewichtet) auf derselben Skala wie die Einzelnoten.
    class Gesamtnote(val note: Note, val perzentil: Double, val anzahl: Int)

    // Die Dividendenteile zaehlen nicht mit. Weniger als MIN_GESAMT Faktoren mit Wert: keine Gesamtnote.
    fun gesamtnote(faktoren: List<Ergebnis>): Gesamtnote? {
        val ps = faktoren.mapNotNull { it.perzentil }
        if (ps.size < MIN_GESAMT) return null
        val mittel = ps.average()
        return Gesamtnote(note(mittel), mittel, ps.size)
    }

    class Gesamt(val faktoren: List<Ergebnis>, val dividende: Dividende?) {
        val gesamtnote: Gesamtnote? get() = gesamtnote(faktoren)
    }

    fun alle(ziel: Zeile, liste: List<Zeile>): Gesamt = Gesamt(FAKTOREN.map { bewerten(ziel, liste, it) }, dividende(ziel, liste))

    // ------------------------------------------------------------------ Zeilen aus den Daten der App

    private fun pos(v: Double?): Double? = v?.takeIf { it.isFinite() && it > 0 }

    // Zeile aus den Daten des Aktienfinders. extra: Werte, die aus Abschluessen, Schaetzungen und der Dividendenhistorie
    // schon gerechnet sind (Daten.faktorWerte, erweitert um die Dividendenstatistik).
    fun zeile(d: Aktienfinder.Daten, extra: Map<Kz, Double> = d.faktorWerte): Zeile {
        val w = HashMap<Kz, Double>()
        fun put(kz: Kz, v: Double?) { if (v != null && v.isFinite()) w[kz] = v }
        fun feld(f: FinderVorlagen.Feld) = d.werte[f]?.takeIf { it.isFinite() }
        val finanz = !Aktienfinder.mitUmsatzMultiples(d)

        // Bewertung. Verlust: Gewinnrendite unter jedem echten Wert statt fehlend
        put(Kz.GEWINNRENDITE, pos(d.kgv)?.let { 100.0 / it } ?: d.gewinn?.takeIf { it <= 0.0 }?.let { VERLUST_RENDITE })
        put(Kz.GEWINNRENDITE_ERW, pos(d.kgvErwartet)?.let { 100.0 / it } ?: d.gewinnErwartet?.takeIf { it <= 0.0 }?.let { VERLUST_RENDITE })
        put(Kz.FCF_RENDITE, FinderVorlagen.wert(d, FinderVorlagen.Feld.FCF_RENDITE) ?: pos(feld(FinderVorlagen.Feld.KFCF))?.let { 100.0 / it })
        put(Kz.EBITDA_RENDITE, pos(d.evEbitda)?.let { 1.0 / it })
        put(Kz.UMSATZ_RENDITE, pos(d.kuv ?: feld(FinderVorlagen.Feld.KUV))?.let { 1.0 / it })
        put(Kz.PEG_RENDITE, pos(d.peg)?.let { 1.0 / it })
        // Negatives Eigenkapital ist schlechter als jeder echte Wert
        put(Kz.BUCHWERT_RENDITE, if (d.kbv != null && d.kbv > 0) 1.0 / d.kbv else if (d.buchwert != null && d.buchwert <= 0.0) 0.0 else null)

        // Wachstum
        put(Kz.GEWINN_ERWARTET, Aktienfinder.wachstum(d.gewinn, d.gewinnErwartet))
        put(Kz.GEWINN_FOLGEJAHR, feld(FinderVorlagen.Feld.GEWINN_FOLGEJAHR))
        put(Kz.UMSATZ_QUARTAL, feld(FinderVorlagen.Feld.UMSATZ_QUARTAL))

        // Rentabilitaet. ROE bei negativem Eigenkapital fehlt
        put(Kz.ROE, d.eigenkapitalRendite?.takeIf { d.buchwert == null || d.buchwert > 0.0 })
        put(Kz.ROA, feld(FinderVorlagen.Feld.ROA))
        put(Kz.BRUTTOMARGE, feld(FinderVorlagen.Feld.BRUTTOMARGE))
        put(Kz.NETTOMARGE, d.marge)
        put(Kz.FSCORE, d.fScore?.takeIf { it in 0.0..9.0 })

        // Momentum: Rendite ueber zwoelf Monate, Abstand zu den Linien, Lage zum 52-Wochen-Hoch. Der letzte Monat zaehlt nicht gesondert.
        put(Kz.RENDITE_12M, d.jahr)
        put(Kz.LINIE200, d.linie200)
        put(Kz.LINIE50, feld(FinderVorlagen.Feld.LINIE50))
        put(Kz.HOCH52, feld(FinderVorlagen.Feld.HOCH52))

        // Dividende
        val rendite = d.dividende?.takeIf { it.isFinite() && it > 0 }
        val zahlt = rendite != null
        if (zahlt) {
            put(Kz.AKTIONAERSRENDITE, rendite!! + (feld(FinderVorlagen.Feld.RUECKKAUF_RENDITE)?.coerceAtLeast(0.0) ?: 0.0))
            val fcf = FinderVorlagen.wert(d, FinderVorlagen.Feld.FCF_RENDITE)
            put(Kz.FCF_PAYOUT, if (fcf == null) null else if (fcf <= 0.0) SCHLECHTESTER_PAYOUT else minOf(rendite / fcf * 100.0, SCHLECHTESTER_PAYOUT))
            val auszahlung = feld(FinderVorlagen.Feld.AUSSCHUETTUNG)?.takeIf { it > 0.0 }
            put(Kz.GEWINN_PAYOUT, if (d.gewinn != null && d.gewinn <= 0.0) SCHLECHTESTER_PAYOUT else auszahlung?.let { minOf(it, SCHLECHTESTER_PAYOUT) })
            put(Kz.VERSCHULDUNG, d.verschuldung?.takeIf { it >= 0.0 && it.isFinite() })
        }
        // Aus Abschluessen, Schaetzungen und Dividendenhistorie gerechnete Werte; sie gehen den Naeherungen oben vor
        for ((k, v) in extra) if (v.isFinite()) w[k] = v
        if (!zahlt) listOf(Kz.FCF_PAYOUT, Kz.GEWINN_PAYOUT, Kz.DECKUNG, Kz.VERSCHULDUNG, Kz.ZINSDECKUNG, Kz.DPS_CAGR3, Kz.DPS_CAGR5, Kz.AKTIONAERSRENDITE, Kz.JAHRE_OHNE_KUERZUNG, Kz.KUERZUNGEN).forEach { w.remove(it) }
        return Zeile(d.symbol, d.branche, sektorVon(d.branche, d.sektor), finanz, zahlt, w)
    }

    // ------------------------------------------------------------------ Werte aus Jahresabschluessen

    private fun wachstumJahre(a: Double?, b: Double?, jahre: Int): Double? {
        if (a == null || b == null || jahre <= 0 || !(a > 0.0) || !(b > 0.0)) return null
        return ((b / a).pow(1.0 / jahre) - 1.0) * 100.0
    }

    // Kennzahlen aus den letzten Geschaeftsjahren (aelteste zuerst, bis zu vier): Wachstum je Jahr ueber die Spanne (bis drei
    // Jahre), Marge und Rendite des letzten Jahres, Payouts, Deckung und Zinsdeckung. Alle Verhaeltnisse sind waehrungsfrei.
    fun ausJahren(jahre: List<Qualitaet.Jahr>): Map<Kz, Double> {
        val j = jahre.lastOrNull() ?: return emptyMap()
        val aus = HashMap<Kz, Double>()
        fun put(kz: Kz, v: Double?) { if (v != null && v.isFinite()) aus[kz] = v }
        val spanne = (jahre.size - 1).coerceAtMost(3)
        if (spanne >= 2) {
            val start = jahre[jahre.size - 1 - spanne]
            put(Kz.UMSATZ_CAGR, wachstumJahre(start.umsatz, j.umsatz, spanne))
            put(Kz.EPS_CAGR, wachstumJahre(start.gewinnJeAktie, j.gewinnJeAktie, spanne))
        }
        put(Kz.GROSS_PROFIT, Scores090.grossProfitability(j)?.times(100.0))
        val umsatz = j.umsatz?.takeIf { it > 0 }
        val ebit = j.ebit
        if (umsatz != null && ebit != null) put(Kz.EBIT_MARGE, ebit / umsatz * 100.0)
        val kapital = Kapitalkennzahlen.investiertesKapital(j)?.takeIf { it > 0 }
        val steuer = j.steuersatz?.takeIf { it in 0.0..0.6 }
        if (ebit != null && kapital != null && steuer != null) put(Kz.ROIC, ebit * (1.0 - steuer) / kapital * 100.0)
        val div = j.dividenden?.takeIf { it > 0 }
        if (div != null) {
            val gewinn = j.nettogewinn
            if (gewinn != null) put(Kz.GEWINN_PAYOUT, if (gewinn <= 0.0) SCHLECHTESTER_PAYOUT else minOf(div / gewinn * 100.0, SCHLECHTESTER_PAYOUT))
            val fcf = j.freierCashflowLaufend ?: j.freierCashflow
            if (fcf != null) put(Kz.FCF_PAYOUT, if (fcf <= 0.0) SCHLECHTESTER_PAYOUT else minOf(div / fcf * 100.0, SCHLECHTESTER_PAYOUT))
            val cf = j.cashflowLaufend ?: j.cashflow
            val capex = j.capex?.let { abs(it) }
            if (cf != null && capex != null && capex + div > 0) put(Kz.DECKUNG, cf / (capex + div))
            val zins = j.zinsaufwand?.let { abs(it) }?.takeIf { it > 0 }
            if (ebit != null && zins != null) put(Kz.ZINSDECKUNG, ebit / zins)
        }
        return aus
    }

    // ------------------------------------------------------------------ Schaetzungsaenderungen

    // Aenderung der Gewinnschaetzung (EPS) ueber 90 und 30 Tage und Breite der Revisionen der letzten 30 Tage, gemittelt ueber
    // das laufende und das naechste Geschaeftsjahr. Nenner ist der Betrag der alten Schaetzung (eine kleiner werdende Verlustschaetzung
    // gilt als Anstieg); bei einer alten Schaetzung nahe null fehlt der Wert. Breite: (Aufwaerts minus Abwaertsrevisionen) je Analyst.
    fun revisionen(eingaben: List<Revisionen.Eingabe>): Map<Kz, Double> {
        fun aenderung(heute: Double?, vorher: Double?): Double? {
            if (heute == null || vorher == null || !heute.isFinite() || !vorher.isFinite() || abs(vorher) < 0.01) return null
            return ((heute - vorher) / abs(vorher) * 100.0).coerceIn(-200.0, 200.0)
        }
        val perioden = eingaben.filter { it.periode == "0y" || it.periode == "+1y" }
        val r90 = perioden.mapNotNull { aenderung(it.heute, it.vor90) }
        val r30 = perioden.mapNotNull { aenderung(it.heute, it.vor30) }
        val breite = perioden.mapNotNull { e ->
            val an = e.analysten?.takeIf { it > 0 }
            val h = e.hoch30
            val r = e.runter30
            if (an == null || h == null || r == null) null else (h - r).toDouble() / an * 100.0
        }
        val aus = HashMap<Kz, Double>()
        if (r90.isNotEmpty()) aus[Kz.REV_90] = r90.average()
        if (r30.isNotEmpty()) aus[Kz.REV_30] = r30.average()
        if (breite.isNotEmpty()) aus[Kz.REV_BREITE] = breite.average()
        return aus
    }

    // ------------------------------------------------------------------ Dividendenhistorie

    // Statistik aus den Zahlungen: Wachstum je Jahr ueber 3 und 5 Jahre, Jahre in Folge ohne Kuerzung, Zahl der Kuerzungen in den
    // letzten zehn Jahren. jahresSummen: Dividende je Aktie je Zahlungsblock, aelteste zuerst.
    class Statistik(
        val cagr3: Double?, val cagr5: Double?, val jahreOhneKuerzung: Int, val kuerzungen: Int, val jahresSummen: List<Double>, val ausgesetzt: Boolean,
    ) {
        fun werte(): Map<Kz, Double> = buildMap {
            cagr3?.let { put(Kz.DPS_CAGR3, it) }
            cagr5?.let { put(Kz.DPS_CAGR5, it) }
            put(Kz.JAHRE_OHNE_KUERZUNG, jahreOhneKuerzung.toDouble())
            put(Kz.KUERZUNGEN, kuerzungen.toDouble())
        }
    }

    private const val TAG_MS = 86_400_000L

    // zahlungen: (Ex-Tag in Millisekunden, Betrag je Aktie in einer Waehrung). Ein Jahr ist ein Block aus so vielen aufeinanderfolgenden
    // Zahlungen, wie die Aktie im Jahr leistet (aus dem mittleren Abstand der Zahlungen). Ein Kalenderjahr mit fuenf statt vier
    // Zahlungen wegen verschobener Termine ergaebe sonst eine Scheinkuerzung. Aussetzen der Zahlung (Luecke von mehr als dem 1,6-fachen
    // des ueblichen Abstands) und Ausbleiben bis heute zaehlen als Kuerzung. Mindestens zwei Bloecke, sonst null.
    // Sonderdividenden lassen sich nicht herausrechnen; sie verzerren das Jahr, in dem sie fallen.
    fun statistik(zahlungen: List<Pair<Long, Double>>, jetzt: Long): Statistik? {
        val z = zahlungen.filter { it.second > 0.0 && it.second.isFinite() }.sortedBy { it.first }
        if (z.size < 2) return null
        val abstaende = z.zipWithNext { a, b -> (b.first - a.first).toDouble() / TAG_MS }.takeLast(12).sorted()
        val mittel = abstaende[abstaende.size / 2].coerceAtLeast(1.0)
        val n = Math.round(365.0 / mittel).toInt().coerceIn(1, 12)
        val bloecke = ArrayList<Double>()
        var ende = z.size
        while (ende - n >= 0) { bloecke.add(z.subList(ende - n, ende).sumOf { it.second }); ende -= n }
        if (bloecke.size < 2) return null
        // bloecke[0] ist der juengste Block
        val seit = (jetzt - z.last().first).toDouble() / TAG_MS
        val ausgesetzt = seit > maxOf(120.0, 1.6 * 365.0 / n)
        val gekuerzt = BooleanArray(bloecke.size - 1) { bloecke[it] < bloecke[it + 1] * (1.0 - KUERZUNG_TOLERANZ) }
        for (i in 0 until z.size - 1) {
            val luecke = (z[i + 1].first - z[i].first).toDouble() / TAG_MS
            if (luecke > 1.6 * mittel + 20.0) {
                val k = ((z.size - 1 - (i + 1)) / n).coerceAtMost(gekuerzt.size - 1)
                gekuerzt[k] = true
            }
        }
        if (ausgesetzt) gekuerzt[0] = true
        // Zusammenhaengende Kuerzungsfolgen zaehlen als eine Kuerzung (ein Schnitt mitten im Block faellt in zwei Vergleiche)
        val zehn = gekuerzt.take(10)
        var kuerzungen = 0
        for (i in zehn.indices) if (zehn[i] && (i == 0 || !zehn[i - 1])) kuerzungen++
        val erste = gekuerzt.indexOfFirst { it }
        val ohne = if (erste < 0) gekuerzt.size else {
            // Das Ende der juengsten Folge ist ihr aeltester Vergleich: dort lag der Schnitt
            var e = erste
            while (e + 1 < gekuerzt.size && gekuerzt[e + 1]) e++
            e
        }
        fun cagr(jahre: Int): Double? = if (bloecke.size > jahre) wachstumJahre(bloecke[jahre], bloecke[0], jahre) else null
        return Statistik(cagr(3), cagr(5), ohne, kuerzungen, bloecke.reversed(), ausgesetzt)
    }
}
