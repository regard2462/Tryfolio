package app.tryfolio.engine

// [0.86] Names that were turned into initial capitals from lowercase or from a web path carry "Iii" instead of "III".
// Only the spelling with a capital first and lowercase further letters is turned into capitals ("Partners Iii Fund" becomes
// "Partners III Fund"). Applies to every name that passes through NameText (funds, companies, senders).
object RoemischeZiffern {
    private val WORT = Regex("(?<![\\p{L}\\d])(Ii|Iii|Iv|Vii|Viii)(?![\\p{L}\\d])")

    fun fixRomanNumerals(name: String): String = if (name.length < 2) name else WORT.replace(name) { it.value.uppercase() }
}
