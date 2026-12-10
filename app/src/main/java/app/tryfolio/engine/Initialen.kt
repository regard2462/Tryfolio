package app.tryfolio.engine

// Anfangsbuchstaben auf den Platzhaltern fuer Logos und Fotos.
object Initialen {

    // Zwei Buchstaben aus dem Namen; ohne Namen aus dem Kuerzel. Eine Person in Klammern („Gotham (Joel Greenblatt)“)
    // gibt keine Buchstaben her: GAMCO, Gotham und GMO waeren sonst alle „GG“.
    fun von(symbol: String, name: String): String {
        val clean = name.substringBefore('(').trim().ifEmpty { name.trim() }
        if (clean.isNotEmpty()) {
            val words = clean.split(" ", "-").filter { it.isNotBlank() && it[0].isLetterOrDigit() }
            if (words.size >= 2) return (words[0].take(1) + words[1].take(1)).uppercase()
            return clean.take(2).uppercase()
        }
        return symbol.filter { it.isLetterOrDigit() }.take(2).uppercase()
    }

    // Buchstaben einer Namensliste ohne Doppelte: wo zwei Namen dieselben Buchstaben bekommen, nehmen beide drei
    // (Citadel und Carl Icahn: CIT, CAI). Schluessel ist der Name.
    fun eindeutig(namen: List<String>): Map<String, String> {
        val basis = namen.associateWith { von(it, it) }
        val doppelt = basis.values.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val dritte = basis.mapValues { (n, k) ->
            if (k !in doppelt) k else {
                val c = n.substringBefore('(').trim().ifEmpty { n.trim() }
                val w = c.split(" ", "-").filter { it.isNotBlank() && it[0].isLetterOrDigit() }
                (if (w.size >= 2) w[0].take(2) + w[1].take(1) else c.take(3)).uppercase()
            }
        }
        // Gleichen auch drei Buchstaben (Versorger, Versicherungen: VER), entscheidet der erste Buchstabe, in dem sich die Namen
        // unterscheiden: zwei Anfangsbuchstaben und dieser (VEO, VEI)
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
