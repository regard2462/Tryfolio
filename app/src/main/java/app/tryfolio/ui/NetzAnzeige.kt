package app.tryfolio.ui

import androidx.compose.ui.graphics.Color
import app.tryfolio.engine.Netz
import app.tryfolio.engine.NetzAussagen
import app.tryfolio.engine.NetzBasis
import app.tryfolio.i18n.NetzTexte
import java.time.LocalDate

// Display of the interconnections: names, amounts, kind and colour, texts of the core statements. Shared by the card on the
// security page and the full-screen view of the network.
internal object NetzAnzeige {

    fun inGerman(): Boolean = isGermanUi()

    fun name(g: Netz.Graph, id: String): String = g.knoten[id]?.displayOf(inGerman()) ?: id

    fun heute(): String = LocalDate.now().toString()

    // Date YYYY-MM-DD in the app's format
    fun dateOf(s: String): String = runCatching { Fmt.date(LocalDate.parse(s.take(10)).toEpochDay() * 86_400_000L) }.getOrDefault(s)

    fun relationKindName(a: Netz.Art): String = NetzTexte.t("art." + a.schluessel)

    // Index and industry of the base network are called affiliation, not holding
    fun relationKindName(k: Netz.Kante): String = if (NetzBasis.isMembership(k)) NetzTexte.t("zugehoerig") else relationKindName(k.art)

    fun groupDisplayName(g: Netz.Gruppe): String = NetzTexte.t("gruppe." + g.name)

    fun statusName(k: Netz.Kante): String = NetzTexte.t("status." + k.status.schluessel)

    // Role of the edge from a node's point of view (holding or holder, subsidiary or parent ...)
    fun roleOf(k: Netz.Kante, aus: String): String = if (NetzBasis.isMembership(k)) NetzTexte.t("zugehoerig") else NetzTexte.t("r." + k.art.schluessel + (if (k.von == aus) ".aus" else ".ein"))

    // Colours per group: distinguishable and subtle
    fun colorFor(g: Netz.Gruppe): Color = when (g) {
        Netz.Gruppe.LIEFERUNG -> Color(0xFF5B95FF)
        Netz.Gruppe.BETEILIGUNG -> Color(0xFF3FB68B)
        Netz.Gruppe.FINANZIERUNG -> Color(0xFFE5A53A)
        Netz.Gruppe.WETTBEWERB -> Color(0xFFD9648A)
        Netz.Gruppe.MANDAT -> Color(0xFF9C7BE0)
        Netz.Gruppe.STAATSGELD -> Color(0xFF3EB6C9)
    }

    fun colorFor(a: Netz.Art): Color = colorFor(a.gruppe)

    // Amounts without unnecessary decimal places: "30 Mrd. $", "2,5 Mrd. $" instead of "30,00" and "2,50"
    private val NULLEN_ENDE = Regex("(?<=\\d)[.,]00(?!\\d)")
    private val NULL_ENDE = Regex("(?<=\\d[.,]\\d)0(?!\\d)")
    internal fun shortForm(s: String): String = s.replace(NULLEN_ENDE, "").replace(NULL_ENDE, "")
    private fun usd(v: Double): String = shortForm(Fmt.compactDollar(v))
    private fun eur(v: Double): String = shortForm(Fmt.compactEuro(v))

    private fun numberFrom(w: Double): String = Fmt.num(w, if (w % 1.0 == 0.0) 0 else if (w < 10) 2 else 1)

    // Short amount of an edge ("30 Mrd. USD", "10 GW", "27,4 % der Stimmen" (of votes)); null without a size. "bis" (up to) for maximum commitments.
    fun scopeText(u: Netz.Umfang?): String? {
        u ?: return null
        val roh = when (u.einheit) {
            Netz.Einheit.USD -> usd(u.wert)
            Netz.Einheit.EUR -> eur(u.wert)
            Netz.Einheit.GW -> NetzTexte.t("u.gw", numberFrom(u.wert))
            Netz.Einheit.AKTIEN -> NetzTexte.t("u.aktien", Fmt.compact(u.wert))
            Netz.Einheit.PCT -> {
                val p = Fmt.pct(u.wert, if (u.wert >= 10 && u.wert % 1.0 == 0.0) 0 else 1)
                if (u.bezug != null) NetzTexte.t("bezug." + u.bezug.name, p) else p
            }
        }
        return if (u.hoechstens) NetzTexte.t("bis", roh) else roh
    }

    // Subsidiary lines carry no label in the network (colour shows the kind, kind and level are in the edge's sheet)
    fun isLabeled(k: Netz.Kante): Boolean = k.art != Netz.Art.TOCHTER

    // Text of an edge in the network: kind and amount
    fun edgeText(k: Netz.Kante): String = listOfNotNull(relationKindName(k.art), scopeText(k.umfang)).joinToString(" ")

    fun noteFor(k: Netz.Kante): String? = (if (inGerman()) k.hinweis else k.hinweisEn ?: k.hinweis)

    fun programName(k: Netz.Kante): String? = (if (inGerman()) k.programm else k.programmEn ?: k.programm)

    fun partOf(key: String): String = NetzTexte.t("teil.$key").ifEmpty { key }

    // Enumeration: up to three names, otherwise "N Firmen" (N companies)
    fun namesOf(g: Netz.Graph, ids: List<String>): String {
        val n = ids.map { name(g, it) }
        return when {
            n.size <= 1 -> n.joinToString("")
            n.size <= 3 -> NetzTexte.t("liste.und", n.dropLast(1).joinToString(", "), n.last())
            else -> NetzTexte.numberFrom("firmen", n.size)
        }
    }

    private fun andWord(): String = if (inGerman()) "und" else "and"

    private fun amountFor(usd: Double, eur: Double): String = listOfNotNull(
        if (usd > 0) usd(usd) else null, if (eur > 0) eur(eur) else null,
    ).joinToString(" " + andWord() + " ")

    // Short core statement for the collapsed row: cycles only with the names, all other sentences are already short
    fun shortStatement(g: Netz.Graph, a: NetzAussagen.Aussage): String =
        if (a.typ == NetzAussagen.Typ.KREISLAUF) NetzTexte.t(if (a.bedingt) "kreis.kurz.bedingt" else "kreis.name", a.knoten.joinToString(", ") { name(g, it) })
        else statementOf(g, a)

    // Sentence for a key statement in the app language
    fun statementOf(g: Netz.Graph, a: NetzAussagen.Aussage): String {
        return when (a.typ) {
            NetzAussagen.Typ.KREISLAUF -> {
                val k = a.kreis
                val kapital = k?.kapitalSchritte?.firstOrNull()
                val arten = kapital?.map { relationKindName(it.art) }?.distinct()?.joinToString(" " + andWord() + " ").orEmpty()
                val an = kapital?.firstOrNull()?.recipient()?.let { name(g, it) }.orEmpty()
                val betragKapital = if (a.zahl > 0) " (" + usd(a.zahl) + ")" else ""
                val betragUmsatz = when {
                    a.zahl2 > 0 -> " (" + usd(a.zahl2) + ")"
                    a.zahl3 > 0 -> " (" + NetzTexte.t("u.gw", numberFrom(a.zahl3)) + ")"
                    else -> ""
                }
                val namenKreis = a.knoten.joinToString(", ") { name(g, it) }
                if (a.bedingt) NetzTexte.t("a.kreis.bedingt", namenKreis, arten, betragKapital, an, betragUmsatz)
                else NetzTexte.t(
                    "a.kreis", namenKreis, arten, betragKapital, an, betragUmsatz,
                    if (a.zahl4 > 0) NetzTexte.t("a.kreis.bedingtanteil", usd(a.zahl4)) else "",
                )
            }
            NetzAussagen.Typ.KONZENTRATION ->
                if (a.n <= 1 || a.zahl2 <= a.zahl) NetzTexte.t("a.konz1", name(g, a.knoten[0]), Fmt.pct(a.zahl, 0), name(g, a.knoten.getOrElse(1) { "" }))
                else NetzTexte.t("a.konz", name(g, a.knoten[0]), Fmt.pct(a.zahl, 0), name(g, a.knoten.getOrElse(1) { "" }), Fmt.pct(a.zahl2, 0))
            NetzAussagen.Typ.LIEFERANT -> NetzTexte.t("a.lief", name(g, a.knoten[0]), partOf(a.teil.orEmpty()), namesOf(g, a.knoten.drop(1)))
            NetzAussagen.Typ.GEGENSEITIG -> NetzTexte.t(if (a.zahl == 0.0) "a.gegen.handel" else "a.gegen.anteil", name(g, a.knoten[0]), name(g, a.knoten[1]))
            NetzAussagen.Typ.WETTBEWERB -> NetzTexte.t("a.wett", a.zahl.toInt().toString(), a.zahl2.toInt().toString())
            NetzAussagen.Typ.MANDATE -> NetzTexte.t("a.mandat", a.n.toString(), a.zahl.toInt().toString())
            NetzAussagen.Typ.STAATSGELD -> NetzTexte.t(
                "a.staat", amountFor(a.zahl, a.zahl3), amountFor(a.zahl2, a.zahl4).ifEmpty { NetzTexte.t("nichts") },
            )
            NetzAussagen.Typ.BEDINGT ->
                if (a.zahl2 <= 0.0) NetzTexte.t("a.bedingt.nur.opt", a.n.toString())
                else if (a.n > 0) NetzTexte.t("a.bedingt.opt", a.zahl.toInt().toString(), a.zahl2.toInt().toString(), a.n.toString())
                else NetzTexte.t("a.bedingt", a.zahl.toInt().toString(), a.zahl2.toInt().toString())
            NetzAussagen.Typ.KLUMPEN -> NetzTexte.t("a.klumpen", name(g, a.knoten[0]), a.n.toString(), a.zahl.toInt().toString())
            NetzAussagen.Typ.KONTROLLE -> NetzTexte.t("a.kontrolle.mehrheit", name(g, a.knoten[0]), Fmt.pct(a.zahl, 1), name(g, a.knoten[1]))
        }
    }
}
