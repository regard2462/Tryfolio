package app.tryfolio.engine

import kotlin.math.abs

// Country sheet 0.83: eleven further World Bank metrics (WDI, CC BY 4.0) as rows in existing sections.
// Only what is read and calculated without network is here. Fetch: AppState.worldBankMany (one fetch per ID for all
// countries, stored for a week), display: ui/LaenderWirtschaft.kt (structure) and ui/LaenderSchulden.kt.
// Market capitalisation in percent of GDP (CM.MKT.LCAP.GD.ZS) and direct investment (BX.KLT.DINV.WD.GD.ZS) already exist in
// LaenderMarkt.Kennzahl and therefore do not appear again.
object Laender083 {
    // Section in which the row appears: STRUKTUR (under "Weitere Kennzahlen" of the economic structure) or SCHULDEN
    enum class Gruppe { STRUKTUR, SCHULDEN }

    // DOLLAR: amount in US dollars, not converted into the display currency. DOLLAR_VZ: the same, a negative value means outflow.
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

    // Values older than this many years are dropped (the World Bank delivers the most recent year per country, for some countries 1989 or 2000).
    const val HOECHSTALTER = 10

    // World Bank aggregates (euro area, world, income groups and so on): like countries they carry a
    // three-letter code, but are not countries and never appear as a row.
    val AGGREGATE: Set<String> = setOf(
        "AFE", "AFR", "AFW", "ARB", "BEA", "BEC", "BHI", "BLA", "BMN", "BSS", "CAA", "CEA", "CEB", "CEU", "CLA", "CME", "CSA", "CSS",
        "DEA", "DEC", "DLA", "DMN", "DNS", "DSA", "DSF", "DSS", "EAP", "EAR", "EAS", "ECA", "ECS", "EMU", "EUU", "FCV", "FXS", "HIC",
        "HPC", "IBB", "IBD", "IBT", "IDA", "IDB", "IDX", "INX", "LAC", "LCN", "LDC", "LIC", "LMC", "LMY", "LTE", "MDE", "MEA", "MIC",
        "MNA", "NAC", "NAF", "NRS", "NXS", "OED", "OSS", "PRE", "PSS", "PST", "RRS", "SAS", "SSA", "SSF", "SST", "SXZ", "TEA", "TEC",
        "TLA", "TMN", "TSA", "TSS", "UMC", "WLD", "XZN",
    )

    class Zeile(val kennzahl: Kennzahl, val wert: Double, val jahr: Int)

    fun countryIds(gruppe: Gruppe): List<String> = Kennzahl.entries.filter { it.gruppe == gruppe }.map { it.kennung }

    // Rows of a group in a fixed order for one country (ISO alpha-3). Metrics without a value, with a non-finite value
    // or with a value older than HOECHSTALTER are dropped. There are never rows for aggregates.
    fun linesFor(gruppe: Gruppe, a3: String, reihen: Map<String, Weltbank.Reihe?>, jetztJahr: Int): List<Zeile> {
        if (a3 in AGGREGATE) return emptyList()
        return Kennzahl.entries.filter { it.gruppe == gruppe }.mapNotNull { k ->
            val w = reihen[k.kennung]?.werte?.get(a3) ?: return@mapNotNull null
            if (!w.wert.isFinite() || jetztJahr - w.jahr > HOECHSTALTER) return@mapNotNull null
            Zeile(k, w.wert, w.jahr)
        }
    }

    // Dollar amount in short form, left in US dollars (the title of the metric says "Dollar"): "68,94 Bio. $" / "$68.94 tn".
    // An amount that rounds to zero gets no sign.
    fun dollarText(v: Double, deutsch: Boolean, kompakt: (Double) -> String): String {
        val k = kompakt(abs(v))
        val vz = if (v < 0 && k.any { it in '1'..'9' }) "−" else ""
        return if (deutsch) "$vz$k \$" else "$vz\$$k"
    }
}
