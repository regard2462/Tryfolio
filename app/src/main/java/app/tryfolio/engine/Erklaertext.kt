package app.tryfolio.engine

// Light markup of the explanation texts (0.78). It is in the text itself, callers do not change:
// - blank line: new paragraph with spacing
// - line with „• “: bullet point with hanging indent; „Begriff: Erklaerung“ highlights the term
// - short line with a colon at the end, followed by more text: subheading
// - line „[skala] A | B | C ; grenze=B ; links=… ; rechts=…“: horizontal step scale with a marked limit
object Erklaertext {
    const val PUNKT = "• "
    const val SKALA = "[skala]"

    // Longest subheading and longest highlighted term, in characters
    const val KOPF_MAX = 40
    const val BEGRIFF_MAX = 32
    private const val BEGRIFF_WOERTER = 4

    sealed interface Block
    data class Absatz(val text: String) : Block
    // begriff without colon; text is the rest of the line without the bullet and without the term
    data class Punkt(val begriff: String?, val text: String) : Block
    data class Kopf(val text: String) : Block
    // grenze: index of the last step left of the limit, -1 without a limit
    data class Skala(val stufen: List<String>, val grenze: Int, val links: String?, val rechts: String?) : Block
    object Luecke : Block

    data class Zahl(val absaetze: Int, val punkte: Int, val koepfe: Int, val skalen: Int, val luecken: Int)

    // Whether a text carries any markup at all; without it, it stays a plain text.
    fun isMarkedUp(text: String): Boolean = text.contains('\n') || text.startsWith(PUNKT) || text.startsWith(SKALA)

    fun splitApart(text: String): List<Block> {
        val zeilen = text.split('\n')
        val aus = ArrayList<Block>(zeilen.size)
        for ((i, roh) in zeilen.withIndex()) {
            val zeile = roh.trimEnd()
            when {
                zeile.isBlank() -> if (aus.isNotEmpty() && aus.last() !is Luecke) aus.add(Luecke)
                zeile.startsWith(SKALA) -> aus.add(scaleFor(zeile) ?: Absatz(zeile))
                zeile.startsWith(PUNKT) -> aus.add(pointOf(zeile.substring(PUNKT.length)))
                isHeadingLine(zeile) && zeilen.drop(i + 1).any { it.isNotBlank() } -> aus.add(Kopf(zeile))
                else -> aus.add(Absatz(zeile))
            }
        }
        while (aus.isNotEmpty() && aus.last() is Luecke) aus.removeAt(aus.size - 1)
        return aus
    }

    fun countThem(text: String): Zahl {
        val b = splitApart(text)
        return Zahl(
            absaetze = b.count { it is Absatz }, punkte = b.count { it is Punkt }, koepfe = b.count { it is Kopf },
            skalen = b.count { it is Skala }, luecken = b.count { it is Luecke },
        )
    }

    private fun isHeadingLine(zeile: String): Boolean =
        zeile.length in 2..KOPF_MAX && zeile.endsWith(":") && zeile.indexOf(". ") < 0

    private fun pointOf(inhalt: String): Punkt {
        val p = inhalt.indexOf(": ")
        if (p in 1..BEGRIFF_MAX && p + 2 < inhalt.length) {
            val begriff = inhalt.substring(0, p)
            val ruhig = begriff.none { it == '.' || it == '!' || it == '?' || it == ',' || it == ';' }
            if (ruhig && begriff.trim().split(' ').size <= BEGRIFF_WOERTER) return Punkt(begriff, inhalt.substring(p + 2))
        }
        return Punkt(null, inhalt)
    }

    private fun scaleFor(zeile: String): Skala? {
        val teile = zeile.substring(SKALA.length).split(';').map { it.trim() }
        val stufen = teile.first().split('|').map { it.trim() }.filter { it.isNotEmpty() }
        if (stufen.size < 2) return null
        var grenze = -1
        var links: String? = null
        var rechts: String? = null
        for (t in teile.drop(1)) {
            val wert = t.substringAfter('=', "").trim()
            if (wert.isEmpty()) continue
            when (t.substringBefore('=').trim()) {
                "grenze" -> grenze = stufen.indexOf(wert)
                "links" -> links = wert
                "rechts" -> rechts = wert
            }
        }
        // A limit after the last step separates nothing
        if (grenze >= stufen.size - 1) grenze = -1
        return Skala(stufen, grenze, links, rechts)
    }
}
