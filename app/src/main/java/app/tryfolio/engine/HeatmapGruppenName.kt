package app.tryfolio.engine

// Name form of a heatmap group (sector or region): full designation, short form, two lines; if none fits,
// the name is only shown once zoomed in.
object HeatmapGruppenName {
    enum class Form { VOLL, KURZ, ZWEIZEILIG }

    // A set text in pixels; inhalt is the layout of the UI.
    class Kandidat<T>(val form: Form, val schrift: Float, val breite: Float, val hoehe: Float, val zeilen: Int, val inhalt: T)

    // The first candidate of the sequence (preferred first) that fits into a group of gruppeB x gruppeH, otherwise null.
    // rand is the margin per axis combined, kopf the height of a header line: with one line the group needs three, with two lines
    // five header line heights so that tiles remain below the name; narrower than two header lines gets no name.
    fun <T> pickFrom(kandidaten: Sequence<Kandidat<T>>, gruppeB: Float, gruppeH: Float, rand: Float, kopf: Float): Kandidat<T>? {
        val platz = gruppeB - rand
        if (gruppeB < kopf * 2 || platz <= 0f) return null
        return kandidaten.firstOrNull { k ->
            k.breite <= platz && gruppeH >= kopf * (if (k.zeilen <= 1) 3 else 5)
        }
    }

    // The short form only if it differs from the full name.
    fun needsShortName(voll: String, kurz: String): Boolean = kurz.isNotBlank() && kurz != voll
}
