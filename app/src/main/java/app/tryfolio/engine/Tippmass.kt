package app.tryfolio.engine

// Dimensions of the tap confirmation, separate from drawing. All values in pixels.
object Tippmass {
    // Area of a text button as left, top, right, bottom. innenLinks and innenRechts are the spacings that the
    // button itself already has between edge and text; the area extends sideways by rand beyond the text,
    // even beyond the bounds of the button. Single-line buttons (up to einzeiligBis high) get an area between
    // minHoehe and maxHoehe, centred; taller (multi-line) ones are covered in full height.
    fun textArea(
        breite: Float, hoehe: Float, innenLinks: Float, innenRechts: Float,
        rand: Float, minHoehe: Float, maxHoehe: Float, einzeiligBis: Float,
    ): FloatArray {
        var links = innenLinks - rand
        var rechts = breite - (innenRechts - rand)
        if (rechts - links < 2 * rand) { links = 0f; rechts = breite }
        if (hoehe > einzeiligBis) return floatArrayOf(links, 0f, rechts, hoehe)
        val h = hoehe.coerceIn(minHoehe, maxHoehe)
        return floatArrayOf(links, (hoehe - h) / 2f, rechts, (hoehe + h) / 2f)
    }

    // Circle around the centre of an icon button, never larger than the button.
    fun circleRadius(breite: Float, hoehe: Float, hoechstens: Float): Float = minOf(breite / 2f, hoehe / 2f, hoechstens)

    // Pressing takes precedence over focus and hover.
    fun pressOpacity(gedrueckt: Boolean, fokus: Boolean, schwebt: Boolean, beimDruecken: Float, beiFokus: Float, beimSchweben: Float): Float = when {
        gedrueckt -> beimDruecken
        fokus && schwebt -> maxOf(beiFokus, beimSchweben)
        fokus -> beiFokus
        schwebt -> beimSchweben
        else -> 0f
    }
}
