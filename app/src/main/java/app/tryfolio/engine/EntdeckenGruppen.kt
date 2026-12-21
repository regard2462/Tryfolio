package app.tryfolio.engine

// [0812, item 17 of the additional list] Discovery groups in the empty search: eight own compilations of well-known securities
// from the shipped catalog. They are lists for browsing, not a recommendation. The tickers are all in katalog.json (test).
object EntdeckenGruppen {

    // schluessel: part of the text key ent.<schluessel>
    class Gruppe(val schluessel: String, val symbole: List<String>)

    val GRUPPEN: List<Gruppe> = listOf(
        Gruppe("chips", listOf("NVDA", "AMD", "TSM", "AVGO", "MU", "QCOM")),
        Gruppe("dividende", listOf("KO", "PEP", "JNJ", "PG", "MCD", "VZ")),
        Gruppe("rohstoffe", listOf("XOM", "CVX", "FCX", "NEM")),
        Gruppe("europa", listOf("SAP.DE", "SIE.DE", "ALV.DE", "MC.PA", "ASML.AS", "NESN.SW")),
        Gruppe("auto", listOf("TSLA", "F", "GM", "RIVN", "LCID")),
        Gruppe("ruestung", listOf("LMT", "RTX", "NOC", "GD", "BA")),
        Gruppe("finanz", listOf("JPM", "BAC", "GS", "MS", "V", "MA")),
        Gruppe("pharma", listOf("LLY", "UNH", "PFE", "MRK", "ABBV", "JNJ")),
    )
}
