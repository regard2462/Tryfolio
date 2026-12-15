package app.tryfolio.engine

import kotlin.math.abs

// [0.83] Gewinn je Segment, Ertragsqualitaet und Deckung der Ausschuettung. Reine Rechnung ohne Netz und ohne java.*.
// Nichts wird geschaetzt: fehlt eine Angabe, fehlt der Wert. Banken und Versicherer rechnet der Aufrufer nicht
// (Qualitaet.ausgenommen), der Cashflow sagt dort nichts.
object SegmentQualitaet {

    // ------------------------------------------------------------ Gewinn je Segment

    class SegmentGewinn(val name: String, val umsatz: Double, val gewinn: Double)

    // marge: Gewinn durch Umsatz des Segments (null ohne Umsatz). anteil: Gewinn durch operativen Gewinn des Konzerns
    // (null, wenn der nicht positiv ist). Ein Verlust ergibt eine negative Marge und einen negativen Anteil.
    class SegmentZeile(val name: String, val umsatz: Double, val gewinn: Double, val marge: Double?, val anteil: Double?)

    // zeilen: nach Gewinn absteigend. nichtZugeordnet: Konzerngewinn minus Summe der Segmente (Konzernkosten, Eliminierungen),
    // null, wenn die Summe aufgeht. Mit den Anteilen der Zeilen ergibt der Anteil von nichtZugeordnet 100 %.
    class SegmentErgebnis(
        val zeilen: List<SegmentZeile>, val konzernGewinn: Double, val konzernMarge: Double?,
        val nichtZugeordnet: Double?, val nichtZugeordnetAnteil: Double?,
    )

    // Unterschied bis zu 0,1 % des Konzerngewinns gilt als aufgegangen (Rundung der Berichtszahlen)
    const val TOLERANZ = 0.001

    // Mindestens zwei Segmente: mit einem einzigen steht nur die Konzernmarge doppelt da. konzernUmsatz: Umsatz des Konzerns.
    fun segmente(segmente: List<SegmentGewinn>, konzernGewinn: Double?, konzernUmsatz: Double?): SegmentErgebnis? {
        if (konzernGewinn == null || !konzernGewinn.isFinite()) return null
        val gueltig = segmente.filter { it.gewinn.isFinite() && it.umsatz.isFinite() }
        if (gueltig.size < 2 || gueltig.size != segmente.size) return null
        fun anteil(g: Double): Double? = if (konzernGewinn > 0.0) g / konzernGewinn else null
        val zeilen = gueltig.sortedByDescending { it.gewinn }.map {
            SegmentZeile(it.name, it.umsatz, it.gewinn, if (it.umsatz > 0.0) it.gewinn / it.umsatz else null, anteil(it.gewinn))
        }
        val diff = konzernGewinn - zeilen.sumOf { it.gewinn }
        val offen = abs(diff) > TOLERANZ * abs(konzernGewinn)
        return SegmentErgebnis(
            zeilen, konzernGewinn, konzernUmsatz?.takeIf { it > 0.0 }?.let { konzernGewinn / it },
            if (offen) diff else null, if (offen) anteil(diff) else null,
        )
    }

    // Aus der Auswertung des Jahresberichts (leer ohne Segmentgewinne)
    fun segmente(b: app.tryfolio.market.SecBericht.Auswertung): SegmentErgebnis? =
        if (b.segGewinne.isEmpty()) null else segmente(b.segGewinne.map { SegmentGewinn(it.n, it.u, it.g) }, b.gewinnGesamt, b.gesamt)

    // ------------------------------------------------------------ Ertragsqualitaet

    // conversion: operativer Cashflow durch Nettogewinn (nur bei positivem Gewinn). accruals: (Nettogewinn minus operativer
    // Cashflow) durch durchschnittliche Bilanzsumme aus Jahresende und Vorjahresende (nur mit unmittelbarem Vorjahr).
    class EqJahr(val ende: String, val conversion: Double?, val accruals: Double?)

    // conversion: Summe operativer Cashflow durch Summe Nettogewinn der Jahre mit beiden Angaben (null bei Summe bis null).
    // accruals: Wert des juengsten Jahres, fuer das er sich rechnen laesst, mit seinem Jahresende (accrualsEnde).
    class Ertragsqualitaet(
        val jahre: List<EqJahr>, val conversion: Double?, val conversionJahre: Int, val conversionVon: String, val conversionBis: String,
        val accruals: Double?, val accrualsEnde: String,
    )

    const val MAX_JAHRE = 5
    const val CONVERSION_MAX = 10.0

    // Monate seit Jahr 0 aus "JJJJ-MM-TT"; -1 bei unlesbarer Angabe
    private fun monate(ende: String): Int {
        val j = ende.take(4).toIntOrNull() ?: return -1
        val m = ende.drop(5).take(2).toIntOrNull() ?: return -1
        return j * 12 + m
    }

    // Ist b das Geschaeftsjahr unmittelbar nach a (zehn bis vierzehn Monate Abstand)?
    private fun folgt(a: String, b: String): Boolean {
        val x = monate(a); val y = monate(b)
        return x >= 0 && y >= 0 && (y - x) in 10..14
    }

    fun ertragsqualitaet(alle: List<Qualitaet.Jahr>): Ertragsqualitaet? {
        val sortiert = alle.sortedBy { it.ende }
        val fenster = sortiert.takeLast(MAX_JAHRE)
        val jahre = fenster.map { j ->
            val i = sortiert.indexOf(j)
            val vor = if (i > 0 && folgt(sortiert[i - 1].ende, j.ende)) sortiert[i - 1] else null
            val ni = j.nettogewinn; val cf = j.cashflow
            val conv = if (ni != null && cf != null && ni > 0.0) cf / ni else null
            val a0 = vor?.bilanzsumme; val a1 = j.bilanzsumme
            val schnitt = if (a0 != null && a1 != null && a0 > 0.0 && a1 > 0.0) (a0 + a1) / 2.0 else null
            val acc = if (ni != null && cf != null && schnitt != null) (ni - cf) / schnitt else null
            EqJahr(j.ende, conv, acc)
        }
        val paare = fenster.filter { it.nettogewinn != null && it.cashflow != null }
        val sumNi = paare.sumOf { it.nettogewinn!! }
        val sumCf = paare.sumOf { it.cashflow!! }
        // [0.90] Eine Gewinnsumme nahe null (BASF: 2,5 Mrd. gegen 28,4 Mrd. Cashflow, 1.128 %) sagt nichts ueber die Umwandlung: ab dem Zehnfachen keine Zahl
        val conv = if (paare.isNotEmpty() && sumNi > 0.0 && sumCf / sumNi <= CONVERSION_MAX) sumCf / sumNi else null
        val acc = jahre.lastOrNull { it.accruals != null }
        if (conv == null && acc == null) return null
        return Ertragsqualitaet(
            jahre, conv, paare.size, paare.firstOrNull()?.ende.orEmpty(), paare.lastOrNull()?.ende.orEmpty(),
            acc?.accruals, acc?.ende.orEmpty(),
        )
    }

    // ------------------------------------------------------------ Deckung der Ausschuettung

    enum class Stufe { GUT, KNAPP, NICHT }

    // Grenzen der Quote (Ausschuettung durch Free Cashflow): bis GUT_BIS gut gedeckt, bis KNAPP_BIS knapp, darueber nicht gedeckt
    const val GUT_BIS = 0.60
    const val KNAPP_BIS = 1.00

    fun stufe(ausschuettung: Double, fcf: Double): Stufe {
        if (fcf <= 0.0) return Stufe.NICHT
        val q = ausschuettung / fcf
        return if (q <= GUT_BIS + 1e-12) Stufe.GUT else if (q <= KNAPP_BIS + 1e-12) Stufe.KNAPP else Stufe.NICHT
    }

    // quote: null bei Free Cashflow bis null
    class DeckungJahr(val ende: String, val dividenden: Double, val rueckkauf: Double, val fcf: Double, val quote: Double?, val stufe: Stufe) {
        val ausschuettung: Double get() = dividenden + rueckkauf
    }

    // jahre: Jahre mit Ausschuettung und Free Cashflow, aelteste zuerst (hoechstens fuenf). quote und stufe: Summe der Ausschuettung
    // durch Summe des Free Cashflow dieser Jahre.
    class Deckung(val jahre: List<DeckungJahr>, val quote: Double?, val stufe: Stufe, val mitRueckkauf: Boolean)

    // Ein Jahr zaehlt, wenn Free Cashflow (Wert der Quelle, sonst operativer Cashflow minus Investitionen) und mindestens eine
    // Ausschuettungsangabe vorliegen und die Ausschuettung positiv ist. Fehlt eine der beiden Angaben, zaehlt sie als null.
    fun deckung(alle: List<Qualitaet.Jahr>): Deckung? {
        val jahre = alle.sortedBy { it.ende }.takeLast(MAX_JAHRE).mapNotNull { j ->
            if (j.dividenden == null && j.rueckkauf == null) return@mapNotNull null
            val fcf = Runde18.freierCashflow(j.freierCashflow, j.cashflow, j.capex) ?: return@mapNotNull null
            val d = j.dividenden ?: 0.0
            val r = j.rueckkauf ?: 0.0
            if (d + r <= 0.0) return@mapNotNull null
            DeckungJahr(j.ende, d, r, fcf, if (fcf > 0.0) (d + r) / fcf else null, stufe(d + r, fcf))
        }
        if (jahre.isEmpty()) return null
        val aus = jahre.sumOf { it.ausschuettung }
        val fcf = jahre.sumOf { it.fcf }
        return Deckung(jahre, if (fcf > 0.0) aus / fcf else null, stufe(aus, fcf), jahre.any { it.rueckkauf > 0.0 })
    }
}
