package app.tryfolio.ui

import app.tryfolio.engine.Konzern
import app.tryfolio.engine.LaenderPolitik
import app.tryfolio.engine.OrgGrafik
import app.tryfolio.engine.OrgGrafik.InfoArt
import app.tryfolio.engine.OrgGrafik.Kante
import app.tryfolio.engine.OrgGrafik.KantenArt
import app.tryfolio.engine.OrgGrafik.Knoten
import app.tryfolio.engine.OrgGrafik.KnotenArt
import app.tryfolio.engine.OrgGrafik.Zeile
import app.tryfolio.engine.OrgGrafik.Ziel
import app.tryfolio.engine.Struktur
import app.tryfolio.engine.StrukturRegeln
import app.tryfolio.i18n.GrafikRahmenTexte
import app.tryfolio.i18n.KonzernTexte
import app.tryfolio.i18n.OrgGrafikTexte
import app.tryfolio.i18n.PolitikTexte
import app.tryfolio.i18n.StrukturTexte
import kotlin.math.abs

// Graphic models of the four org charts (0.80): one pure function each that builds nodes and edges from the existing
// model of the list. offen: keys of the expanded groups and lists ("land-DE", "alle:land-DE", "alle:laender", "personen:vorstand").
// Many children are grouped: per country a box with a count, expanded at most ORG_MAX_TOECHTER boxes plus "Weitere n" (n more).

internal const val ORG_MAX_PERSONEN = 5
internal const val ORG_MAX_LAENDER = 8
internal const val ORG_MAX_TOECHTER = 6
internal const val ORG_MAX_HALTER = 5

private fun remainingEntries(deutsch: Boolean, n: Int, alle: Boolean): String =
    if (alle) OrgGrafikTexte.text(deutsch, "weniger") else OrgGrafikTexte.text(deutsch, "weitere", listOf(n.toString()))

private fun toggleIt(offen: Set<String>, schluessel: String): Boolean = schluessel in offen

// ------------------------------------------------------------ Group and management

internal fun corporateGroupOrg(
    d: Konzern.Daten, firma: String, segmente: List<Konzern.Segment>, kuerzel: Map<String, String>, landName: (String) -> String,
    deutsch: Boolean, offen: Set<String>,
): OrgGrafik.Modell {
    fun k(key: String, vararg w: String) = KonzernTexte.text(deutsch, key, w.toList())
    fun o(key: String) = OrgGrafikTexte.text(deutsch, key)
    val kn = ArrayList<Knoten>()
    val ka = ArrayList<Kante>()
    fun targetOf(name: String): Ziel = kuerzel[name]?.let { Ziel.Wert(it) } ?: Ziel.Firma(name)

    // Chain from top to bottom: parent, general meeting, boards, company
    var kette: String? = null
    if (d.mutter.isNotBlank()) {
        kn += Knoten("mutter", d.mutter, k("org.mutter"), ziel = targetOf(d.mutter))
        kette = "mutter"
    }
    if (d.leitung.isNotEmpty()) {
        kn += Knoten("hv", k("org.hv"))
        kette?.let { ka += Kante(it, "hv", KantenArt.ANTEIL, o("kante.eigner")) }
        kette = "hv"
        var erstes = true
        for (organ in Konzern.companyBodies(d.leitung, Konzern.companyBodies(d.land).modell)) {
            if (organ.art == Konzern.OrgArt.HAUPTVERSAMMLUNG) continue
            val s = organ.art.name.lowercase()
            val schluessel = "personen:$s"
            val alle = toggleIt(offen, schluessel)
            val sichtbar = if (alle) organ.personen else organ.personen.take(ORG_MAX_PERSONEN)
            val zeilen = ArrayList<Zeile>()
            if (organ.personen.isEmpty()) zeilen += Zeile(GrafikRahmenTexte.text(deutsch, "hin.keine"))
            for (p in sichtbar) {
                // With an ID the person sheet, otherwise the info sheet (search by name and company)
                val rolle = rolesText(p, organ.art).ifBlank { null }
                zeilen += Zeile(p.name, rolle, if (p.qid.isNotBlank()) Ziel.Person(p.name, p.qid) else Ziel.Info(p.name, InfoArt.PERSON, unter = rolle, firma = firma))
            }
            if (organ.personen.size > ORG_MAX_PERSONEN) zeilen += Zeile(remainingEntries(deutsch, organ.personen.size - ORG_MAX_PERSONEN, alle), null, Ziel.Umschalten(schluessel))
            val id = "organ-$s"
            kn += Knoten(id, k("org.$s"), zeilen = zeilen)
            ka += Kante(kette!!, id, if (erstes) KantenArt.WAEHLT else KantenArt.FUEHRT, o(if (erstes) "kante.waehlt" else "kante.bestellt"))
            kette = id
            erstes = false
        }
    }
    kn += Knoten("firma", firma, k("org.firma"), art = KnotenArt.HERVOR)
    kette?.let { ka += Kante(it, "firma", if (it == "mutter") KantenArt.ANTEIL else KantenArt.FUEHRT, o(if (it == "mutter") "kante.eigner" else "kante.fuehrt")) }

    // Segments with revenue share
    // Segments below half a percent ("All Other 0 %") say nothing and are not in the image
    segmente.filter { it.anteil * 100.0 >= 0.5 }.forEachIndexed { i, s ->
        kn += Knoten("seg-$i", app.tryfolio.engine.ExportBericht.regionName(s.name, deutsch), GrafikRahmenTexte.text(deutsch, "seg.unter"))
        ka += Kante("firma", "seg-$i", KantenArt.ANTEIL, GrafikRahmenTexte.text(deutsch, "seg.kante", listOf(Fmt.pct(s.anteil * 100.0, 0))))
    }

    // Subsidiaries per country: box with count, expandable
    val gruppen = Konzern.subsidiariesByCountry(d.toechter)
    val alleLaender = toggleIt(offen, "alle:laender")
    for (g in if (alleLaender) gruppen else gruppen.take(ORG_MAX_LAENDER)) {
        val s = g.a2.ifEmpty { "_" }
        val id = "land-$s"
        val auf = toggleIt(offen, id)
        val n = g.toechter.size
        kn += Knoten(
            id, landName(g.a2), if (n == 1) k("kern.toechter1") else k("kern.toechterOhneLand", n.toString()),
            art = KnotenArt.GRUPPE, ziel = Ziel.Umschalten(id), offen = auf,
        )
        ka += Kante("firma", id, KantenArt.GEHOERT)
        if (!auf) continue
        val alle = toggleIt(offen, "alle:$id")
        g.toechter.take(if (alle) n else ORG_MAX_TOECHTER).forEachIndexed { i, tc ->
            val tid = "t-$s-$i"
            val kz = kuerzel[tc.name]
            // Listed subsidiary: its page; otherwise the info sheet (Wikipedia by ID or name, GLEIF)
            kn += Knoten(tid, tc.name, kz, ziel = kz?.let { Ziel.Wert(it) } ?: Ziel.Info(tc.name, InfoArt.FIRMA, lei = tc.lei, qid = tc.qid))
            val anteil = tc.anteil?.let { Fmt.pct(it, if (it >= 10.0) 1 else 2) }
            ka += Kante(id, tid, if (anteil != null) KantenArt.ANTEIL else KantenArt.GEHOERT, anteil)
        }
        if (n > ORG_MAX_TOECHTER) {
            val wid = "w-$id"
            kn += Knoten(wid, remainingEntries(deutsch, n - ORG_MAX_TOECHTER, alle), if (alle) null else GrafikRahmenTexte.text(deutsch, "weitere.toechter"), art = KnotenArt.WEITERE, ziel = Ziel.Umschalten("alle:$id"))
            ka += Kante(id, wid, KantenArt.GEHOERT)
        }
    }
    if (gruppen.size > ORG_MAX_LAENDER) {
        kn += Knoten("w-laender", remainingEntries(deutsch, gruppen.size - ORG_MAX_LAENDER, alleLaender), if (alleLaender) null else GrafikRahmenTexte.text(deutsch, "weitere.laender"), art = KnotenArt.WEITERE, ziel = Ziel.Umschalten("alle:laender"))
        ka += Kante("firma", "w-laender", KantenArt.GEHOERT)
    }
    return OrgGrafik.Modell(kn, ka)
}

// ------------------------------------------------------------ Owners and rights

private fun pctOrgShare(v: Double): String = Fmt.pct(v, if (abs(v) >= 10.0) 1 else 2)

// Class under which a holder appears in the graphic. Free float without its own class, whose share is a voting share, belongs to the
// only class with voting rights (VW: the common share carries all votes, the preference share none): so all voting owners are in
// one breakdown and the sum of votes is complete. If there are several classes with voting rights, the figure stays as is.
internal fun holderClass(h: Struktur.Halter, echte: List<Struktur.Gattung>, v: StrukturRegeln.Verteilung): Struktur.Gattung? {
    echte.firstOrNull { it.id == h.gattung }?.let { return it }
    if (h.art != Struktur.Art.STREUBESITZ || h.kapital != null || h.stimmen == null) return null
    val mitStimme = echte.filter { (it.stimmen ?: 1.0) > 0.0 && (v.stimmen[it.id] ?: 1.0) > 0.0 }
    return mitStimme.singleOrNull()
}

// Owners at the top, classes in the middle, the company at the bottom: the arrows run from the holders via the classes to the company,
// the shares are on the edges.
internal fun structureOrg(
    e: Struktur.Ergebnis, halter: List<Struktur.Halter>, v: StrukturRegeln.Verteilung, deutsch: Boolean, offen: Set<String>,
): OrgGrafik.Modell {
    fun s(key: String, vararg w: String) = StrukturTexte.text(deutsch, key, w.toList())
    // Capital share, votes only where they differ from it (as in the list)
    fun shareOf(kapital: Double?, stimmen: Double?): String? {
        val st = if (StrukturRegeln.doesDeviate(kapital, stimmen) || kapital == null) stimmen else null
        return listOfNotNull(kapital?.let { s("org.kapital") + " " + pctOrgShare(it) }, st?.let { s("org.stimmen") + " " + pctOrgShare(it) }).joinToString(PUNKT).ifEmpty { null }
    }
    val echte = e.gattungen.filter { it.art != Struktur.GArt.ADS }
    val kn = ArrayList<Knoten>()
    val ka = ArrayList<Kante>()
    kn += Knoten("firma", e.firma.ifBlank { s("org.firma") }, s("org.firma"), art = KnotenArt.HERVOR)
    // Two breakdowns of the same company are never mixed on one level: by share class and by owner, each with a sum
    val getrennt = echte.size >= 2 && halter.any { h -> holderClass(h, echte, v) == null }
    val summen = structureTotals(e, halter, v)
    fun capitalAndVotesText(k: Double?, st: Double?): String {
        val teile = listOfNotNull(k?.let { s("org.kapital") + " " + pctOrgShare(it) }, st?.let { s("org.stimmen") + " " + pctOrgShare(it) })
        if (teile.isEmpty()) return ""
        val voll = listOfNotNull(k, st).all { it >= 99.5 }
        return GrafikRahmenTexte.text(deutsch, if (voll) "grp.summe" else "grp.bekannt", listOf(teile.joinToString(PUNKT)))
    }
    if (getrennt) {
        kn += Knoten("z-klasse", GrafikRahmenTexte.text(deutsch, "grp.klasse"), capitalAndVotesText(summen.klasseKapital, summen.klasseStimmen).ifEmpty { null })
        kn += Knoten("z-eigner", GrafikRahmenTexte.text(deutsch, "grp.eigner"), capitalAndVotesText(summen.eignerKapital, summen.eignerStimmen).ifEmpty { null })
        ka += Kante("z-klasse", "firma", KantenArt.GEHOERT)
        ka += Kante("z-eigner", "firma", KantenArt.GEHOERT)
    }
    val klasseZiel = if (getrennt) "z-klasse" else "firma"
    val eignerZiel = if (getrennt) "z-eigner" else "firma"
    for (g in echte) {
        val id = "g-${g.id}"
        val je = g.stimmen?.takeIf { it > 0.0 && it != 1.0 }?.let { GrafikRahmenTexte.text(deutsch, "hin.stimmenJe", listOf(Fmt.num(it, if (it % 1.0 == 0.0) 0 else 2))) }
        kn += Knoten(id, g.titel.ifBlank { g.id }, listOfNotNull(g.kuerzel.ifBlank { null }, s("gart.${g.art}"), je).joinToString(PUNKT))
        ka += Kante(id, klasseZiel, KantenArt.ANTEIL, shareOf(v.kapital[g.id], v.stimmen[g.id]))
    }
    if (e.mutter.isNotBlank()) {
        kn += Knoten("mutter", e.mutter, s("org.mutter"), ziel = Ziel.Firma(e.mutter))
        ka += Kante("mutter", "firma", KantenArt.ANTEIL)
    }
    val alle = toggleIt(offen, "alle:halter")
    if (halter.size > ORG_MAX_HALTER) {
        kn += Knoten("w-halter", remainingEntries(deutsch, halter.size - ORG_MAX_HALTER, alle), art = KnotenArt.WEITERE, ziel = Ziel.Umschalten("alle:halter"))
        ka += Kante("w-halter", eignerZiel, KantenArt.GEHOERT)
    }
    (if (alle) halter else halter.take(ORG_MAX_HALTER)).forEachIndexed { i, h ->
        val id = "h-$i"
        val gattung = holderClass(h, echte, v) ?: echte.singleOrNull()
        val unter = listOfNotNull(
            s("art.${h.art}"),
            h.gattung?.let { gid -> echte.firstOrNull { it.id == gid }?.let { g -> g.titel.ifBlank { g.kuerzel.ifBlank { g.id } } } },
            if (h.aktivist) s("org.aktivist") else null,
        ).joinToString(PUNKT)
        kn += Knoten(id, holderName(h), unter, ziel = if (isTappableHolder(h)) Ziel.Firma(h.name) else if (hasPersonSheet(h)) Ziel.Info(h.name, InfoArt.PERSON) else null, warnung = h.aktivist)
        val (kap, sti) = ownerStakes(h, halter, v)
        ka += Kante(id, gattung?.let { "g-${it.id}" } ?: eignerZiel, KantenArt.ANTEIL, shareOf(kap, sti))
    }
    return OrgGrafik.Modell(kn, ka, wurzelUnten = true)
}

// Shares of a holder in the graphic. The group "Vorstand und Aufsichtsrat" contains its people (e.g. the two founders): the
// others are therefore the rest after the group and the holders outside it, not after the people in it. So the owners never
// add up to more than 100 percent.
internal fun ownerStakes(h: Struktur.Halter, halter: List<Struktur.Halter>, v: StrukturRegeln.Verteilung): Pair<Double?, Double?> {
    val basis = StrukturRegeln.holderShares(h, v)
    if (h.art != Struktur.Art.STREUBESITZ) return basis
    val gruppe = halter.firstOrNull { it.art == Struktur.Art.GRUPPE } ?: return basis
    val ausserhalb = halter.filter {
        it !== h && it !== gruppe && it.art != Struktur.Art.PERSON && it.art != Struktur.Art.FAMILIE && it.art != Struktur.Art.STREUBESITZ
    }
    fun rest(wert: (Pair<Double?, Double?>) -> Double?, alt: Double?): Double? {
        val g = wert(StrukturRegeln.holderShares(gruppe, v)) ?: return alt
        val a = ausserhalb.map { wert(StrukturRegeln.holderShares(it, v)) }
        if (a.any { it == null }) return alt
        return (100.0 - g - a.sumOf { it ?: 0.0 }).takeIf { it >= 0.05 } ?: alt
    }
    return rest({ it.first }, basis.first) to rest({ it.second }, basis.second)
}

// Sums of the two breakdowns: classes (from the distribution) and owners outside the classes; null if nothing is known.
// A part is only a sum if all items of the group have the value; otherwise the sum of the known ones is shown.
internal class StrukturSummen(val klasseKapital: Double?, val klasseStimmen: Double?, val eignerKapital: Double?, val eignerStimmen: Double?)

internal fun structureTotals(e: Struktur.Ergebnis, halter: List<Struktur.Halter>, v: StrukturRegeln.Verteilung): StrukturSummen {
    val echte = e.gattungen.filter { it.art != Struktur.GArt.ADS }
    fun totalOf(l: List<Double?>): Double? = l.filterNotNull().takeIf { it.isNotEmpty() }?.sum()
    val direkt = halter.filter { h -> holderClass(h, echte, v) == null }.map { ownerStakes(it, halter, v) }
    return StrukturSummen(
        totalOf(echte.map { v.kapital[it.id] }), totalOf(echte.map { v.stimmen[it.id] }),
        totalOf(direkt.map { it.first }), totalOf(direkt.map { it.second }),
    )
}

// Notes below the image on the numbers on the edges: what capital and votes mean, classes without voting rights, missing capital
internal fun structureNotes(e: Struktur.Ergebnis, halter: List<Struktur.Halter>, v: StrukturRegeln.Verteilung, deutsch: Boolean): List<String> {
    fun g(key: String, vararg w: String) = GrafikRahmenTexte.text(deutsch, key, w.toList())
    val echte = e.gattungen.filter { it.art != Struktur.GArt.ADS }
    val aus = ArrayList<String>()
    aus += g("hin.kapitalStimmen")
    val ohne = echte.filter { it.stimmen == 0.0 || v.stimmen[it.id] == 0.0 }
    if (ohne.isNotEmpty()) aus += g("hin.ohneStimme", ohne.joinToString(", ") { it.titel.ifBlank { it.id } })
    val gattungOhneKapital = echte.any { v.kapital[it.id] == null && v.stimmen[it.id] != null }
    val halterOhneKapital = halter.any { h -> StrukturRegeln.holderShares(h, v).let { it.first == null && it.second != null } }
    if (gattungOhneKapital || halterOhneKapital) aus += g("hin.nurStimmen")
    return aus
}

// ------------------------------------------------------------ Political system

// Day, month or only year (election dates often name only the month)
private fun politicsDayText(iso: String): String = runCatching {
    when (iso.length) {
        4 -> iso
        7 -> Fmt.monthShortYear(java.time.YearMonth.parse(iso))
        else -> Fmt.date(java.time.LocalDate.parse(iso.take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
    }
}.getOrDefault(iso)

// Own names of parliaments that are only called „Parliament“ in the data (key: ISO-2 code of the country)
private val PARLAMENT_NAMEN = mapOf(
    "DK" to "Folketing", "FI" to "Eduskunta", "IS" to "Althing", "IL" to "Knesset", "LT" to "Seimas", "LV" to "Saeima", "NO" to "Storting",
    "SE" to "Riksdag", "UA" to "Werchowna Rada", "ME" to "Skupština",
)

// Forms in which the government is accountable to parliament (like the explanation "rel." in the section)
internal val REGIERUNG_VOR_PARLAMENT = setOf("PARL_REP", "VERF_MON", "HALBPRAES")

// The line below the name is dropped if it only repeats what the name already says ("Parlament" below "Parlament",
// "Oberstes Gericht" below "Oberster Gerichtshof"): same beginning of at least six letters
internal fun subtitleWithoutRepeat(titel: String, unter: String): String? {
    val a = titel.trim().lowercase()
    val b = unter.trim().lowercase()
    if (b.isEmpty() || a == b || a.contains(b) || b.contains(a)) return null
    val gemeinsam = a.zip(b).takeWhile { (x, y) -> x == y }.size
    return if (gemeinsam >= 6) null else unter
}

internal fun politicalSystemOrg(
    deutsch: Boolean, form: String?, relation: String?, ohName: String?, ohAmt: LaenderPolitik.Amt?, chName: String?, chAmt: LaenderPolitik.Amt?,
    parlament: LaenderPolitik.Parlament?, gericht: String?, wahl: LaenderPolitik.Wahl?, formCode: String?,
    landDe: String = "", landEn: String = "", landA2: String = "",
): OrgGrafik.Modell {
    fun p(key: String, vararg w: String) = PolitikTexte.text(deutsch, key, w.toList())
    fun o(key: String) = OrgGrafikTexte.text(deutsch, key)
    val gleich = ohName != null && ohName == chName
    fun placeOf(name: String, art: InfoArt, unter: String? = null) = Ziel.Info(name, art, landDe, landEn, unter = unter, landA2 = landA2)
    fun personOf(name: String?, amt: LaenderPolitik.Amt?, standard: String): Knoten {
        val unter = listOfNotNull(amt?.amt?.je(deutsch) ?: standard, amt?.seit?.let { p("seit", politicsDayText(it)).replace(' ', '\u00A0') }).joinToString(PUNKT)
        val n = name ?: amt?.name?.je(deutsch).orEmpty()
        return Knoten("", n, unter, ziel = n.takeIf { it.isNotBlank() }?.let { placeOf(it, InfoArt.PERSON, unter) })
    }
    fun nodeWithId(id: String, k: Knoten) = Knoten(id, k.titel, k.unter, k.zeilen, k.art, k.ziel)
    val kn = ArrayList<Knoten>()
    val ka = ArrayList<Kante>()
    kn += Knoten("form", form ?: p("staatsform"), if (form != null) p("staatsform") else null, relation?.let { listOf(Zeile(it)) }.orEmpty(), KnotenArt.HERVOR)
    var chefId: String? = null
    if (ohName != null || chName != null) {
        if (gleich) {
            kn += nodeWithId("spitze", personOf(chName, chAmt, p("oberhauptChef")))
            ka += Kante("form", "spitze", KantenArt.GEHOERT)
            chefId = "spitze"
        } else {
            if (ohName != null) {
                kn += nodeWithId("oberhaupt", personOf(ohName, ohAmt, p("oberhaupt")))
                ka += Kante("form", "oberhaupt", KantenArt.GEHOERT)
            }
            if (chName != null) {
                kn += nodeWithId("chef", personOf(chName, chAmt, p("chef")))
                ka += Kante(if (ohName != null) "oberhaupt" else "form", "chef", KantenArt.GEHOERT)
                chefId = "chef"
            }
        }
    }
    if (parlament != null) {
        val einzeln = parlament.kammern.size == 1 || parlament.name == null
        val titelRoh = if (einzeln) LaenderPolitik.mainChamber(parlament).name.je(deutsch) else parlament.name!!.je(deutsch)
        // If the chamber is only called „Parliament“ in the data, the parliament's own name is placed before it (Folketing, Storting, Riksdag)
        val titel = if (einzeln && titelRoh.lowercase() in setOf("parliament", "parlament")) PARLAMENT_NAMEN[landA2.uppercase()]?.let { "$it ($titelRoh)" } ?: titelRoh else titelRoh
        val zeilen = if (einzeln) listOf(Zeile(p("sitze", LaenderPolitik.mainChamber(parlament).sitze.toString())))
        else parlament.kammern.map { kam ->
            Zeile(kam.name.je(deutsch), listOfNotNull(p("sitze", kam.sitze.toString()), when (kam.art) {
                LaenderPolitik.KammerArt.UNTER -> p("kammer.u")
                LaenderPolitik.KammerArt.OBER -> p("kammer.o")
                else -> null
            }).joinToString(PUNKT), placeOf(kam.name.je(deutsch), InfoArt.INSTITUTION))
        }
        kn += Knoten("parlament", titel, subtitleWithoutRepeat(titel, p("parlament")), zeilen, ziel = placeOf(if (titel != titelRoh) titel.substringBefore(" (") else titelRoh, InfoArt.INSTITUTION))
        ka += Kante("form", "parlament", KantenArt.GEHOERT)
        // The government is accountable to parliament: dashed arrow to the government
        if (chefId != null && formCode != null && formCode in REGIERUNG_VOR_PARLAMENT) ka += Kante("parlament", chefId, KantenArt.KONTROLLIERT, o("kante.kontrolliert"), haupt = false)
    }
    if (gericht != null) {
        kn += Knoten("gericht", gericht, subtitleWithoutRepeat(gericht, p("gericht")), ziel = placeOf(gericht, InfoArt.INSTITUTION))
        ka += Kante("form", "gericht", KantenArt.GEHOERT)
    }
    if (wahl != null) {
        kn += Knoten("wahl", wahl.name.je(deutsch), (if (wahl.vorbei) app.tryfolio.i18n.Runde7dTexte.text(deutsch, "wahl.letzte") else p("wahl")) + PUNKT + politicsDayText(wahl.tag))
        ka += Kante("form", "wahl", KantenArt.GEHOERT)
    }
    return OrgGrafik.Modell(kn, ka)
}

// ------------------------------------------------------------ Authorities

internal val BEHOERDEN_GRUPPEN = listOf(
    "gr.exekutive" to listOf(
        LaenderPolitik.Art.FINANZMINISTERIUM, LaenderPolitik.Art.WIRTSCHAFTSMINISTERIUM, LaenderPolitik.Art.STEUER, LaenderPolitik.Art.STATISTIK,
        LaenderPolitik.Art.WETTBEWERB,
    ),
    "gr.markt" to listOf(LaenderPolitik.Art.FINANZAUFSICHT, LaenderPolitik.Art.WERTPAPIERAUFSICHT, LaenderPolitik.Art.BOERSE),
    "gr.unabhaengig" to listOf(LaenderPolitik.Art.ZENTRALBANK, LaenderPolitik.Art.RECHNUNGSHOF),
)

// Association of authorities of one kind (member lists the data comes from): name and home page
internal fun allianceFor(art: LaenderPolitik.Art): Pair<String, String>? = when (art) {
    LaenderPolitik.Art.ZENTRALBANK -> "BIS" to "https://www.bis.org/"
    LaenderPolitik.Art.WERTPAPIERAUFSICHT -> "IOSCO" to "https://www.iosco.org/"
    LaenderPolitik.Art.STEUER -> "CIAT" to "https://www.ciat.org/"
    LaenderPolitik.Art.STATISTIK -> "UNSD" to "https://unstats.un.org/"
    LaenderPolitik.Art.RECHNUNGSHOF -> "INTOSAI" to "https://www.intosai.org/"
    else -> null
}

// Government at the top, the groups below, below them the authorities; supervision points dashed to the exchange.
// An empty list yields only the government.
internal fun authoritiesOrg(deutsch: Boolean, l: LaenderPolitik.Land, leitzins: Double?, landDe: String = "", landEn: String = "", landA2: String = ""): OrgGrafik.Modell {
    fun p(key: String, vararg w: String) = PolitikTexte.text(deutsch, key, w.toList())
    val kn = ArrayList<Knoten>()
    val ka = ArrayList<Kante>()
    fun bid(b: LaenderPolitik.Behoerde) = "b-${l.behoerden.indexOf(b)}"
    kn += Knoten("regierung", p("regierung"), l.chef?.name?.je(deutsch), art = KnotenArt.HERVOR)
    for ((titel, arten) in BEHOERDEN_GRUPPEN) {
        val liste = l.behoerden.filter { it.art in arten }.sortedBy { arten.indexOf(it.art) }
        if (liste.isEmpty()) continue
        kn += Knoten(titel, p(titel))
        ka += Kante("regierung", titel, KantenArt.GEHOERT)
        for (b in liste) {
            val name = b.name.je(deutsch)
            val englisch = b.name.en.takeIf { deutsch && it.isNotBlank() && it != name }
            val landessprache = b.landessprache?.takeIf { it != name && it != b.name.en && it != b.name.de }
            val unter = listOfNotNull(p("art.${b.art.kuerzel}"), b.kuerzel?.takeIf { it != name }, landessprache, englisch).joinToString(PUNKT)
            val zeilen = ArrayList<Zeile>()
            b.leitung?.let { zeilen += Zeile(p("leitung", it.je(deutsch))) }
            if (b.art == LaenderPolitik.Art.ZENTRALBANK) {
                leitzins?.let { zeilen += Zeile(p("leitzins", Fmt.pct(it, 2))) }
                b.unabhaengig?.let { zeilen += Zeile(if (it) p("unabhaengig") else p("abhaengig")) }
            }
            kn += Knoten(bid(b), name, unter, zeilen, ziel = Ziel.Info(name, InfoArt.INSTITUTION, landDe, landEn, url = b.url, unter = unter, verband = allianceFor(b.art), landA2 = landA2))
            ka += Kante(titel, bid(b), KantenArt.GEHOERT)
        }
    }
    val aufsicht = l.authorityOf(LaenderPolitik.Art.WERTPAPIERAUFSICHT) ?: l.authorityOf(LaenderPolitik.Art.FINANZAUFSICHT)
    val boerse = l.authorityOf(LaenderPolitik.Art.BOERSE)
    if (aufsicht != null && boerse != null) {
        ka += Kante(bid(aufsicht), bid(boerse), KantenArt.KONTROLLIERT, OrgGrafikTexte.text(deutsch, "kante.beaufsichtigt"), haupt = false)
    }
    return OrgGrafik.Modell(kn, ka)
}
