package app.tryfolio.engine

import app.tryfolio.market.SecBericht

// [0.88, Nr. 18] Umsatz je Land aus dem Jahresbericht (SecBericht.Auswertung.regionen), damit Politik und Makro eine Firma nach ihrem
// Umsatz treffen und nicht nur nach dem Sitzland. Gezaehlt werden nur Angaben, die ein einzelnes Land eindeutig nennen: ein
// Laendercode der XBRL-Angabe, das Sitzland ("Domestic") oder ein Name, der genau ein Land bezeichnet. Sammelgebiete (Europa,
// Asien-Pazifik, Amerika, Rest der Welt) werden nie auf Laender verteilt. Reine Rechnung ohne Netz.
object UmsatzLaender0912 {

    // Namen, die in Berichten fuer ein Land stehen, aber nicht so im Laenderverzeichnis der App
    private val ALIAS = mapOf(
        "united states" to "US", "united states of america" to "US", "u.s." to "US", "usa" to "US", "u.s.a." to "US", "us" to "US",
        "greater china" to "CN", "mainland china" to "CN", "people's republic of china" to "CN", "prc" to "CN", "china" to "CN",
        "uk" to "GB", "u.k." to "GB", "united kingdom" to "GB", "great britain" to "GB", "britain" to "GB",
        "south korea" to "KR", "korea" to "KR", "republic of korea" to "KR", "russia" to "RU", "russian federation" to "RU",
        "taiwan" to "TW", "hong kong" to "HK", "vietnam" to "VN", "turkey" to "TR", "turkiye" to "TR", "czech republic" to "CZ", "czechia" to "CZ",
    )

    // Name (klein geschrieben, deutsch und englisch) zu Alpha-2, aus dem Laenderverzeichnis der App plus ALIAS
    fun namenZuA2(laender: Map<String, Pair<String, String>>): Map<String, String> {
        val m = HashMap<String, String>()
        for ((a2, n) in laender) { m[n.first.lowercase()] = a2; m[n.second.lowercase()] = a2 }
        m.putAll(ALIAS)
        return m
    }

    // Anteil des Umsatzes je Land (Alpha-2, 0 bis 1). Gleiche Laender in mehreren Zeilen addieren sich. status: 0 = vorhanden.
    // sitz: Sitzland der Firma fuer die Angabe "Domestic" (null: die Angabe zaehlt nicht).
    fun anteile(regionen: List<SecBericht.Posten>, status: Int, sitz: String?, namen: Map<String, String>): Map<String, Double> {
        if (status != 0) return emptyMap()
        val aus = LinkedHashMap<String, Double>()
        for (p in regionen) {
            if (p.w <= 0.0 || !p.w.isFinite()) continue
            val a2 = when (p.k) {
                3 -> p.l.takeIf { it.length == 2 }
                4 -> sitz
                5 -> null
                else -> namen[p.n.trim().lowercase()]
            } ?: continue
            aus[a2] = (aus[a2] ?: 0.0) + p.w
        }
        return aus
    }

    // Anteil des Umsatzes in den genannten Laendern
    fun anteilIn(anteile: Map<String, Double>, laender: Set<String>): Double = laender.sumOf { anteile[it] ?: 0.0 }.coerceIn(0.0, 1.0)
}
