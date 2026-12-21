package app.tryfolio.ui

import androidx.compose.ui.graphics.Color
import app.tryfolio.engine.Netz
import app.tryfolio.i18n.GrafikRahmenTexte

// Frame of the SVG export of the interconnections: title with the starting company, extent of the section, as-of date and sources of the shown
// links and a legend only with what occurs in the picture (line colours, quality A/B/C, dashed, plus).

internal fun netFrame(z: ZNetz, f: ZFarben, startName: String, erstellt: String, deutsch: Boolean): SvgRahmen {
    fun g(k: String, vararg w: String) = GrafikRahmenTexte.text(deutsch, k, w.toList())
    val kanten = z.kanten.map { it.kante }
    // Latest as-of date of the shown links
    val stand = kanten.map { it.stand }.filter { it.length >= 10 }.maxOrNull()?.let { NetzAnzeige.dateOf(it) }.orEmpty()
    val namen = kanten.map { it.quelle.displayOf(deutsch) }.filter { it.isNotBlank() }.distinct()
    val quelle = if (namen.isEmpty()) null else {
        val liste = namen.take(5).joinToString("  ") + if (namen.size > 5) "  " + g("q.weitere", (namen.size - 5).toString()) else ""
        g("quellen", liste)
    }
    val legende = ArrayList<SvgLegende>()
    legende += SvgLegende(SvgLegende.Art.KASTEN_HERVOR, f.start, g("netz.start"))
    for (gr in Netz.Gruppe.entries) {
        if (kanten.any { it.art.gruppe == gr }) legende += SvgLegende(SvgLegende.Art.PFEIL, NetzAnzeige.colorFor(gr), NetzAnzeige.groupDisplayName(gr))
    }
    if (kanten.any { it.status == Netz.Status.ABSICHT }) legende += SvgLegende(SvgLegende.Art.STRICH, Color(0xFFE5883A), g("netz.strich"))
    if (z.kanten.any { it.hervor }) legende += SvgLegende(SvgLegende.Art.FLAECHE, Color(0xFFF5C33B).copy(alpha = 0.38f), g("netz.kreis"))
    if (z.knoten.any { it.mehr }) legende += SvgLegende(SvgLegende.Art.ZEICHEN, f.start, g("netz.plus"), zeichen = "+")
    val mitGuete = z.kanten.filter { it.gut != null }.map { it.kante.guete }.toSet()
    if (Netz.Guete.A in mitGuete) legende += SvgLegende(SvgLegende.Art.ZEICHEN, f.gutA, g("netz.guete.a"), zeichen = "A")
    if (Netz.Guete.B in mitGuete) legende += SvgLegende(SvgLegende.Art.ZEICHEN, f.gutB, g("netz.guete.b"), zeichen = "B")
    if (Netz.Guete.C in mitGuete) legende += SvgLegende(SvgLegende.Art.ZEICHEN, f.gutC, g("netz.guete.c"), zeichen = "C")
    return SvgRahmen(
        titel = g("netz.titel", startName), untertitel = g("netz.unter", z.knoten.size.toString(), z.kanten.size.toString()),
        stand = asOfLine(deutsch, stand, NetzAnzeige.dateOf(erstellt)), quelle = quelle, legende = legende, hinweise = emptyList(), marke = g("marke"),
        farbText = f.text, farbGrau = f.grau, farbKante = f.rand, farbKasten = f.knoten, farbRand = f.rand.copy(alpha = 0.7f), farbStart = f.start,
    )
}
