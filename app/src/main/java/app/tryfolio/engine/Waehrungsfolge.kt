package app.tryfolio.engine

// Currencies between which a tap on an amount or price switches (since 5.92). The sequence is a list
// of currency codes and ORIGINAL (the original currency: home exchange of a security, currency of a foreign report).
// It is stored as text with commas; empty means default: chosen currency, US dollar, euro, original currency.
object Waehrungsfolge {

    const val ORIGINAL = "ORIG"

    // At most this many entries, so that tapping through stays short.
    const val MAX = 6

    fun vorgabe(basis: String): List<String> = listOf(basis, "USD", "EUR", ORIGINAL).distinct()

    // Read stored text: unknown and duplicate entries are dropped.
    fun lesen(text: String): List<String> =
        text.split(',').map { it.trim().uppercase() }.filter { it == ORIGINAL || it in Regionen.WAEHRUNGEN }.distinct().take(MAX)

    fun schreiben(folge: List<String>): String = folge.distinct().joinToString(",")

    // Effective sequence: the own one, without a real currency in it or empty the default.
    fun wirksam(folge: List<String>, basis: String): List<String> =
        if (folge.none { it != ORIGINAL }) vorgabe(basis) else folge.distinct()

    // Real currencies in the order of the sequence (the steps of the display).
    fun stufen(folge: List<String>, basis: String): List<String> = wirksam(folge, basis).filter { it != ORIGINAL }

    // Position of the original currency between the steps: number of real currencies before it. Without original: after all.
    fun originalNach(folge: List<String>, basis: String): Int {
        val w = wirksam(folge, basis)
        val i = w.indexOf(ORIGINAL)
        return if (i < 0) w.count { it != ORIGINAL } else w.take(i).count { it != ORIGINAL }
    }

    fun mitOriginal(folge: List<String>, basis: String): Boolean = ORIGINAL in wirksam(folge, basis)

    // Move the entry at position i by schritt (-1 up, +1 down); outside the list everything stays.
    fun verschieben(folge: List<String>, i: Int, schritt: Int): List<String> {
        val j = i + schritt
        if (i !in folge.indices || j !in folge.indices) return folge
        return folge.toMutableList().apply { val x = this[i]; this[i] = this[j]; this[j] = x }
    }

    // Select or deselect an entry. The last real currency stays, appending is at the end.
    fun umschalten(folge: List<String>, eintrag: String): List<String> = when {
        eintrag in folge -> {
            val ohne = folge - eintrag
            if (eintrag != ORIGINAL && ohne.none { it != ORIGINAL }) folge else ohne
        }
        folge.size >= MAX -> folge
        else -> folge + eintrag
    }

    // New chosen currency: if it is missing in an own sequence, it goes to the front. The default stays empty.
    fun mitBasis(folge: List<String>, basis: String): List<String> =
        if (folge.isEmpty() || basis in folge) folge else (listOf(basis) + folge).take(MAX)
}
