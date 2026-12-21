package app.tryfolio.engine

// Vault names that are deleted once at start (AppState.tresorBereinigen): which entries per kind can be in the
// platform's vault.
object TresorBereinigung {
    // Kind to the fields that can be in the vault per kind (for IBKR including zertifikat).
    val ARTEN: Map<String, List<String>> = mapOf(
        "ALPACA" to listOf("schluessel", "geheim"),
        "TRADIER" to listOf("token"),
        "TRADING212" to listOf("schluessel", "geheim"),
        "KRAKEN" to listOf("schluessel", "geheim"),
        "ROBINHOOD" to listOf("schluessel", "privat"),
        "COMDIRECT" to listOf("clientId", "clientSecret", "zugang", "pin"),
        "IBKR" to listOf("adresse", "zertifikat"),
    )

    // Vault names of a kind in the scheme broker_<art>_<feld>; unknown kind: empty list.
    fun tresorNamen(art: String): List<String> =
        ARTEN[art]?.map { feld -> "broker_${art.lowercase()}_$feld" } ?: emptyList()

    // All vault names of all kinds; this way the app deletes them even without an entry in the settings.
    fun alleTresorNamen(): List<String> = ARTEN.keys.flatMap { tresorNamen(it) }
}
