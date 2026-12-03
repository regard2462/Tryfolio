package app.tryfolio.engine

import kotlin.math.abs

// Laenderblatt 0.83: elf weitere Weltbank-Kennzahlen (WDI, CC BY 4.0) als Zeilen in bestehenden Abschnitten.
// Hier steht nur, was ohne Netz gelesen und gerechnet wird. Abruf: AppState.weltbankViele (je Kennung ein Abruf fuer alle
// Laender, eine Woche gespeichert), Anzeige: ui/LaenderWirtschaft.kt (Struktur) und ui/LaenderSchulden.kt.
// Boersenwert in Prozent des BIP (CM.MKT.LCAP.GD.ZS) und Direktinvestitionen (BX.KLT.DINV.WD.GD.ZS) gibt es schon in
// LaenderMarkt.Kennzahl und kommen deshalb nicht noch einmal vor.
object Laender083 {
    // Abschnitt, in dem die Zeile steht: STRUKTUR (unter "Weitere Kennzahlen" der Wirtschaftsstruktur) oder SCHULDEN
    enum class Gruppe { STRUKTUR, SCHULDEN }

    // DOLLAR: Betrag in US-Dollar, nicht in die Anzeigewaehrung umgerechnet. DOLLAR_VZ: dasselbe, ein negativer Wert heisst Abfluss.
    enum class Einheit { PROZENT, DOLLAR, DOLLAR_VZ }

    enum class Kennzahl(val kennung: String, val gruppe: Gruppe, val einheit: Einheit) {
        BOERSENWERT_USD("CM.MKT.LCAP.CD", Gruppe.STRUKTUR, Einheit.DOLLAR),
        AKTIENHANDEL("CM.MKT.TRAD.GD.ZS", Gruppe.STRUKTUR, Einheit.PROZENT),
        AKTIENZUFLUSS("BX.PEF.TOTL.CD.WD", Gruppe.STRUKTUR, Einheit.DOLLAR_VZ),
        HANDELSOFFENHEIT("NE.TRD.GNFS.ZS", Gruppe.STRUKTUR, Einheit.PROZENT),
        SPARQUOTE("NY.GNS.ICTR.ZS", Gruppe.STRUKTUR, Einheit.PROZENT),
        INVESTITIONSQUOTE("NE.GDI.TOTL.ZS", Gruppe.STRUKTUR, Einheit.PROZENT),
        FAULE_KREDITE("FB.AST.NPER.ZS", Gruppe.SCHULDEN, Einheit.PROZENT),
        BANKEIGENKAPITAL("FB.BNK.CAPA.ZS", Gruppe.SCHULDEN, Einheit.PROZENT),
        PRIVATKREDITE("FS.AST.PRVT.GD.ZS", Gruppe.SCHULDEN, Einheit.PROZENT),
        AUSLANDSSCHULDEN("DT.DOD.DECT.CD", Gruppe.SCHULDEN, Einheit.DOLLAR),
        AUSLANDSSCHULDENDIENST("DT.TDS.DECT.EX.ZS", Gruppe.SCHULDEN, Einheit.PROZENT),
    }

    // Werte, die aelter sind als so viele Jahre, fallen weg (die Weltbank liefert je Land das juengste Jahr, bei manchen Laendern 1989 oder 2000).
    const val HOECHSTALTER = 10

    // Zusammenfassungen der Weltbank (Euroraum, Welt, Einkommensgruppen und so weiter): tragen wie Laender einen
    // dreistelligen Code, sind aber keine Laender und erscheinen nie als Zeile.
    val AGGREGATE: Set<String> = setOf(
        "AFE", "AFR", "AFW", "ARB", "BEA", "BEC", "BHI", "BLA", "BMN", "BSS", "CAA", "CEA", "CEB", "CEU", "CLA", "CME", "CSA", "CSS",
        "DEA", "DEC", "DLA", "DMN", "DNS", "DSA", "DSF", "DSS", "EAP", "EAR", "EAS", "ECA", "ECS", "EMU", "EUU", "FCV", "FXS", "HIC",
        "HPC", "IBB", "IBD", "IBT", "IDA", "IDB", "IDX", "INX", "LAC", "LCN", "LDC", "LIC", "LMC", "LMY", "LTE", "MDE", "MEA", "MIC",
        "MNA", "NAC", "NAF", "NRS", "NXS", "OED", "OSS", "PRE", "PSS", "PST", "RRS", "SAS", "SSA", "SSF", "SST", "SXZ", "TEA", "TEC",
        "TLA", "TMN", "TSA", "TSS", "UMC", "WLD", "XZN",
    )

    class Zeile(val kennzahl: Kennzahl, val wert: Double, val jahr: Int)

    fun kennungen(gruppe: Gruppe): List<String> = Kennzahl.entries.filter { it.gruppe == gruppe }.map { it.kennung }

    // Zeilen einer Gruppe in fester Reihenfolge fuer ein Land (ISO alpha-3). Kennzahlen ohne Wert, mit nicht endlichem Wert
    // oder mit einem Wert, der aelter als HOECHSTALTER ist, fallen weg. Fuer Zusammenfassungen gibt es nie Zeilen.
    fun zeilen(gruppe: Gruppe, a3: String, reihen: Map<String, Weltbank.Reihe?>, jetztJahr: Int): List<Zeile> {
        if (a3 in AGGREGATE) return emptyList()
        return Kennzahl.entries.filter { it.gruppe == gruppe }.mapNotNull { k ->
            val w = reihen[k.kennung]?.werte?.get(a3) ?: return@mapNotNull null
            if (!w.wert.isFinite() || jetztJahr - w.jahr > HOECHSTALTER) return@mapNotNull null
            Zeile(k, w.wert, w.jahr)
        }
    }

    // Dollarbetrag in Kurzform, in US-Dollar belassen (der Titel der Kennzahl sagt "Dollar"): "68,94 Bio. $" / "$68.94 tn".
    // Ein Betrag, der auf null rundet, bekommt kein Vorzeichen.
    fun dollarText(v: Double, deutsch: Boolean, kompakt: (Double) -> String): String {
        val k = kompakt(abs(v))
        val vz = if (v < 0 && k.any { it in '1'..'9' }) "−" else ""
        return if (deutsch) "$vz$k \$" else "$vz\$$k"
    }
}
