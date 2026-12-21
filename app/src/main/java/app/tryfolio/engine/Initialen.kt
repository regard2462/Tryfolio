package app.tryfolio.engine

// Initial letters on the placeholders for logos and photos.
object Initialen {

    // Two letters from the name; without a name from the symbol. A person in parentheses („Gotham (Joel Greenblatt)“)
    // yields no letters: otherwise GAMCO, Gotham and GMO would all be „GG“.
    fun von(symbol: String, name: String): String {
        val clean = name.substringBefore('(').trim().ifEmpty { name.trim() }
        if (clean.isNotEmpty()) {
            val words = clean.split(" ", "-").filter { it.isNotBlank() && it[0].isLetterOrDigit() }
            if (words.size >= 2) return (words[0].take(1) + words[1].take(1)).uppercase()
            return clean.take(2).uppercase()
        }
        return symbol.filter { it.isLetterOrDigit() }.take(2).uppercase()
    }

    // Letters of a list of names without duplicates: where two names get the same letters, both take three
    // (Citadel and Carl Icahn: CIT, CAI). The key is the name.
    fun makeUnique(namen: List<String>): Map<String, String> {
        val basis = namen.associateWith { von(it, it) }
        val doppelt = basis.values.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val dritte = basis.mapValues { (n, k) ->
            if (k !in doppelt) k else {
                val c = n.substringBefore('(').trim().ifEmpty { n.trim() }
                val w = c.split(" ", "-").filter { it.isNotBlank() && it[0].isLetterOrDigit() }
                (if (w.size >= 2) w[0].take(2) + w[1].take(1) else c.take(3)).uppercase()
            }
        }
        // If three letters are also the same (Versorger, Versicherungen: VER), the first letter in which the names
        // differ decides: two initial letters and this one (VEO, VEI)
        val noch = dritte.values.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        if (noch.isEmpty()) return dritte
        return dritte.mapValues { (n, k) ->
            if (k !in noch) k else {
                val gruppe = dritte.filter { it.value == k }.keys.map { it.substringBefore('(').trim().lowercase() }
                val c = n.substringBefore('(').trim()
                val i = (3 until c.length).firstOrNull { idx -> gruppe.mapNotNull { it.getOrNull(idx) }.let { l -> l.size == gruppe.size && l.distinct().size == l.size } }
                if (i == null) k else (c.take(2) + c[i]).uppercase()
            }
        }
    }
}
