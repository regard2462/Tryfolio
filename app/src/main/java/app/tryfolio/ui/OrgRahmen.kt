package app.tryfolio.ui

import app.tryfolio.engine.OrgGrafik
import app.tryfolio.engine.OrgGrafik.KantenArt
import app.tryfolio.engine.OrgGrafik.KnotenArt
import app.tryfolio.i18n.GrafikRahmenTexte

// Frame of the SVG org charts: title (what and for whom), date, source, legend only with what occurs in the image, notes on the numbers.

// stand: date of the data (empty if unknown), erstellt: day of the export
internal class OrgRahmenAngaben(
    val titel: String, val untertitel: String?, val stand: String, val erstellt: String, val quelle: String?, val hinweise: List<String> = emptyList(),
)

internal fun asOfLine(deutsch: Boolean, stand: String, erstellt: String): String {
    fun g(k: String, vararg w: String) = GrafikRahmenTexte.text(deutsch, k, w.toList())
    return if (stand.isNotBlank() && stand != erstellt) g("datenstand", stand) + "  " + g("erstellt", erstellt) else g("stand", stand.ifBlank { erstellt })
}

internal fun orgLegend(m: OrgGrafik.Modell, f: ZFarben, deutsch: Boolean): List<SvgLegende> {
    fun g(k: String) = GrafikRahmenTexte.text(deutsch, k)
    val ids = m.knoten.map { it.id }.toSet()
    val arten = m.kanten.filter { it.von in ids && it.nach in ids && it.von != it.nach }.map { it.art }.toSet()
    val aus = ArrayList<SvgLegende>()
    fun edgeOf(art: KantenArt, zeichen: SvgLegende.Art, key: String) {
        if (art in arten) aus += SvgLegende(zeichen, orgEdgeColor(art, f), g(key))
    }
    edgeOf(KantenArt.FUEHRT, SvgLegende.Art.PFEIL, "leg.fuehrt")
    edgeOf(KantenArt.WAEHLT, SvgLegende.Art.PFEIL_STRICH, "leg.waehlt")
    edgeOf(KantenArt.KONTROLLIERT, SvgLegende.Art.PFEIL_STRICH, "leg.kontrolliert")
    edgeOf(KantenArt.GEHOERT, SvgLegende.Art.LINIE, "leg.gehoert")
    edgeOf(KantenArt.ANTEIL, SvgLegende.Art.PFEIL, "leg.anteil")
    if (m.knoten.any { it.art == KnotenArt.HERVOR }) aus += SvgLegende(SvgLegende.Art.KASTEN_HERVOR, f.start, g("leg.hervor"))
    if (m.knoten.any { it.art == KnotenArt.GRUPPE }) aus += SvgLegende(SvgLegende.Art.KASTEN_STRICH, f.rand, g("leg.gruppe"))
    if (m.knoten.any { it.art == KnotenArt.WEITERE }) aus += SvgLegende(SvgLegende.Art.KASTEN_STRICH, f.rand, g("leg.weitere"))
    if (m.knoten.any { it.warnung }) aus += SvgLegende(SvgLegende.Art.KASTEN_RAND, f.gutB, g("leg.aktivist"))
    return aus
}

internal fun orgFrame(a: OrgRahmenAngaben, m: OrgGrafik.Modell, f: ZFarben, deutsch: Boolean): SvgRahmen = SvgRahmen(
    titel = a.titel, untertitel = a.untertitel, stand = asOfLine(deutsch, a.stand, a.erstellt), quelle = a.quelle,
    legende = orgLegend(m, f, deutsch), hinweise = a.hinweise, marke = GrafikRahmenTexte.text(deutsch, "marke"),
    farbText = f.text, farbGrau = f.grau, farbKante = f.rand, farbKasten = f.knoten, farbRand = f.rand.copy(alpha = 0.7f), farbStart = f.start,
)
