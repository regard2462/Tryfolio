package app.tryfolio.engine

// [0.90] Countries whose official exchange rate deviates clearly from the market rate (parallel market). The country page shows a short
// note at the rate. Controlled by ISO code (alpha-3), the list can be extended.
object AmtlicherKurs {
    val laender: List<String> = listOf("SDN", "YEM", "LBY", "MMR")

    fun appliesTo(a3: String?): Boolean = a3 != null && a3.uppercase() in laender
}
