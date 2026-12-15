package app.tryfolio.engine

// [0812, Punkt 17 der Zusatzliste] Entdeckungsgruppen in der leeren Suche: acht eigene Zusammenstellungen bekannter Werte
// aus dem mitgelieferten Katalog. Es sind Listen zum Stoebern, keine Empfehlung. Die Kuerzel stehen alle in katalog.json (Test).
object EntdeckenGruppen {

    // schluessel: Teil des Textschluessels ent.<schluessel>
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
