package app.tryfolio.engine

// Bullet point lines („• “) in notifications and UI texts. Pure functions without Compose so that they can be
// tested easily.
object Stichpunkte {

    // Does the line belong to a bulleted list?
    fun isBulletLine(zeile: String): Boolean = zeile.trimStart().startsWith("• ")

    // Text in lines, for each line whether it is a bullet line and its content without bullet and margin.
    fun linesFor(text: String): List<Pair<Boolean, String>> =
        text.split('\n').map { zeile -> if (isBulletLine(zeile)) true to zeile.substringAfter("• ").trim() else false to zeile }

    // Text for system notifications: the bullet is at the margin, U+00A0 keeps the distance to the text. Android sets the hanging
    // indent of the continuation lines via bulletRanges; without it they start at the margin like the bullet.
    fun textForNotification(text: String): String =
        linesFor(text).joinToString("\n") { (punkt, rest) -> if (punkt) "•\u00A0" + rest else rest }

    // Ranges of the bullet paragraphs in a text from textForNotification (start to before the line break), for
    // the hanging indent.
    fun bulletRanges(text: String): List<IntRange> {
        val bereiche = mutableListOf<IntRange>()
        var anfang = 0
        for (zeile in text.split('\n')) {
            if (zeile.startsWith("•")) bereiche += anfang until anfang + zeile.length
            anfang += zeile.length + 1
        }
        return bereiche
    }
}
