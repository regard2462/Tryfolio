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

// Grafikmodelle der vier Organigramme (0.80): je eine reine Funktion, die aus dem vorhandenen Modell der Liste Knoten und Kanten
// baut. offen: Schluessel der aufgeklappten Gruppen und Listen ("land-DE", "alle:land-DE", "alle:laender", "personen:vorstand").
// Viele Kinder stehen gruppiert: je Land ein Kasten mit Zahl, aufgeklappt hoechstens ORG_MAX_TOECHTER Kaesten plus "Weitere n".

internal const val ORG_MAX_PERSONEN = 5
internal const val ORG_MAX_LAENDER = 8
internal const val ORG_MAX_TOECHTER = 6
internal const val ORG_MAX_HALTER = 5

private fun weitere(deutsch: Boolean, n: Int, alle: Boolean): String =
    if (alle) OrgGrafikTexte.text(deutsch, "weniger") else OrgGrafikTexte.text(deutsch, "weitere", listOf(n.toString()))

private fun umschalten(offen: Set<String>, schluessel: String): Boolean = schluessel in offen

// ------------------------------------------------------------ Konzern und Leitung

internal fun konzernOrg(
    d: Konzern.Daten, firma: String, segmente: List<Konzern.Segment>, kuerzel: Map<String, String>, landName: (String) -> String,
    deutsch: Boolean, offen: Set<String>,
): OrgGrafik.Modell {
    fun k(key: String, vararg w: String) = KonzernTexte.text(deutsch, key, w.toList())
    fun o(key: String) = OrgGrafikTexte.text(deutsch, key)
    val kn = ArrayList<Knoten>()
    val ka = ArrayList<Kante>()
    fun ziel(name: String): Ziel = kuerzel[name]?.let { Ziel.Wert(it) } ?: Ziel.Firma(name)

    // Kette von oben nach unten: Mutter, Hauptversammlung, Organe, Firma
    var kette: String? = null
    if (d.mutter.isNotBlank()) {
        kn += Knoten("mutter", d.mutter, k("org.mutter"), ziel = ziel(d.mutter))
        kette = "mutter"
    }
    if (d.leitung.isNotEmpty()) {
        kn += Knoten("hv", k("org.hv"))
        kette?.let { ka += Kante(it, "hv", KantenArt.ANTEIL, o("kante.eigner")) }
        kette = "hv"
        var erstes = true
        for (organ in Konzern.organe(d.leitung, Konzern.organe(d.land).modell)) {
            if (organ.art == Konzern.OrgArt.HAUPTVERSAMMLUNG) continue
            val s = organ.art.name.lowercase()
            val schluessel = "personen:$s"
            val alle = umschalten(offen, schluessel)
            val sichtbar = if (alle) organ.personen else organ.personen.take(ORG_MAX_PERSONEN)
            val zeilen = ArrayList<Zeile>()
            if (organ.personen.isEmpty()) zeilen += Zeile(GrafikRahmenTexte.text(deutsch, "hin.keine"))
            for (p in sichtbar) {
                // Mit Kennung das Personenblatt, sonst das Infoblatt (Suche ueber Name und Firma)
                val rolle = rollenText(p, organ.art).ifBlank { null }
                zeilen += Zeile(p.name, rolle, if (p.qid.isNotBlank()) Ziel.Person(p.name, p.qid) else Ziel.Info(p.name, InfoArt.PERSON, unter = rolle, firma = firma))
            }
            if (organ.personen.size > ORG_MAX_PERSONEN) zeilen += Zeile(weitere(deutsch, organ.personen.size - ORG_MAX_PERSONEN, alle), null, Ziel.Umschalten(schluessel))
            val id = "organ-$s"
            kn += Knoten(id, k("org.$s"), zeilen = zeilen)
            ka += Kante(kette!!, id, if (erstes) KantenArt.WAEHLT else KantenArt.FUEHRT, o(if (erstes) "kante.waehlt" else "kante.bestellt"))
            kette = id
            erstes = false
        }
    }
    kn += Knoten("firma", firma, k("org.firma"), art = KnotenArt.HERVOR)
    kette?.let { ka += Kante(it, "firma", if (it == "mutter") KantenArt.ANTEIL else KantenArt.FUEHRT, o(if (it == "mutter") "kante.eigner" else "kante.fuehrt")) }

    // Segmente mit Umsatzanteil
    // Segmente unter einem halben Prozent ("All Other 0 %") sagen nichts und stehen nicht im Bild
    segmente.filter { it.anteil * 100.0 >= 0.5 }.forEachIndexed { i, s ->
        kn += Knoten("seg-$i", app.tryfolio.engine.ExportBericht.regionName(s.name, deutsch), GrafikRahmenTexte.text(deutsch, "seg.unter"))
        ka += Kante("firma", "seg-$i", KantenArt.ANTEIL, GrafikRahmenTexte.text(deutsch, "seg.kante", listOf(Fmt.pct(s.anteil * 100.0, 0))))
    }

    // Toechter je Land: Kasten mit Zahl, aufklappbar
    val gruppen = Konzern.nachLand(d.toechter)
    val alleLaender = umschalten(offen, "alle:laender")
    for (g in if (alleLaender) gruppen else gruppen.take(ORG_MAX_LAENDER)) {
        val s = g.a2.ifEmpty { "_" }
        val id = "land-$s"
        val auf = umschalten(offen, id)
        val n = g.toechter.size
        kn += Knoten(
            id, landName(g.a2), if (n == 1) k("kern.toechter1") else k("kern.toechterOhneLand", n.toString()),
            art = KnotenArt.GRUPPE, ziel = Ziel.Umschalten(id), offen = auf,
        )
        ka += Kante("firma", id, KantenArt.GEHOERT)
        if (!auf) continue
        val alle = umschalten(offen, "alle:$id")
        g.toechter.take(if (alle) n else ORG_MAX_TOECHTER).forEachIndexed { i, tc ->
            val tid = "t-$s-$i"
            val kz = kuerzel[tc.name]
            // Boersennotierte Tochter: ihre Seite; sonst das Infoblatt (Wikipedia ueber Kennung oder Name, GLEIF)
            kn += Knoten(tid, tc.name, kz, ziel = kz?.let { Ziel.Wert(it) } ?: Ziel.Info(tc.name, InfoArt.FIRMA, lei = tc.lei, qid = tc.qid))
            val anteil = tc.anteil?.let { Fmt.pct(it, if (it >= 10.0) 1 else 2) }
            ka += Kante(id, tid, if (anteil != null) KantenArt.ANTEIL else KantenArt.GEHOERT, anteil)
        }
        if (n > ORG_MAX_TOECHTER) {
            val wid = "w-$id"
            kn += Knoten(wid, weitere(deutsch, n - ORG_MAX_TOECHTER, alle), if (alle) null else GrafikRahmenTexte.text(deutsch, "weitere.toechter"), art = KnotenArt.WEITERE, ziel = Ziel.Umschalten("alle:$id"))
            ka += Kante(id, wid, KantenArt.GEHOERT)
        }
    }
    if (gruppen.size > ORG_MAX_LAENDER) {
        kn += Knoten("w-laender", weitere(deutsch, gruppen.size - ORG_MAX_LAENDER, alleLaender), if (alleLaender) null else GrafikRahmenTexte.text(deutsch, "weitere.laender"), art = KnotenArt.WEITERE, ziel = Ziel.Umschalten("alle:laender"))
        ka += Kante("firma", "w-laender", KantenArt.GEHOERT)
    }
    return OrgGrafik.Modell(kn, ka)
}

// ------------------------------------------------------------ Eigentuemer und Rechte

private fun pctO(v: Double): String = Fmt.pct(v, if (abs(v) >= 10.0) 1 else 2)

// Klasse, unter der ein Halter in der Grafik steht. Streubesitz ohne eigene Gattung, dessen Anteil ein Stimmenanteil ist, gehoert zur
// einzigen Gattung mit Stimmrecht (VW: die Stammaktie traegt alle Stimmen, die Vorzugsaktie keine): so stehen alle Stimmeneigner in
// einer Zerlegung und die Summe der Stimmen ist vollstaendig. Gibt es mehrere stimmberechtigte Gattungen, bleibt es bei der Angabe.
internal fun halterKlasse(h: Struktur.Halter, echte: List<Struktur.Gattung>, v: StrukturRegeln.Verteilung): Struktur.Gattung? {
    echte.firstOrNull { it.id == h.gattung }?.let { return it }
    if (h.art != Struktur.Art.STREUBESITZ || h.kapital != null || h.stimmen == null) return null
    val mitStimme = echte.filter { (it.stimmen ?: 1.0) > 0.0 && (v.stimmen[it.id] ?: 1.0) > 0.0 }
    return mitStimme.singleOrNull()
}

// Eigentuemer oben, Gattungen in der Mitte, die Firma unten: Die Pfeile laufen von den Haltern ueber die Gattungen zur Firma,
// an den Kanten stehen die Anteile.
internal fun strukturOrg(
    e: Struktur.Ergebnis, halter: List<Struktur.Halter>, v: StrukturRegeln.Verteilung, deutsch: Boolean, offen: Set<String>,
): OrgGrafik.Modell {
    fun s(key: String, vararg w: String) = StrukturTexte.text(deutsch, key, w.toList())
    // Kapitalanteil, die Stimmen nur, wo sie davon abweichen (wie in der Liste)
    fun anteil(kapital: Double?, stimmen: Double?): String? {
        val st = if (StrukturRegeln.weichtAb(kapital, stimmen) || kapital == null) stimmen else null
        return listOfNotNull(kapital?.let { s("org.kapital") + " " + pctO(it) }, st?.let { s("org.stimmen") + " " + pctO(it) }).joinToString(PUNKT).ifEmpty { null }
    }
    val echte = e.gattungen.filter { it.art != Struktur.GArt.ADS }
    val kn = ArrayList<Knoten>()
    val ka = ArrayList<Kante>()
    kn += Knoten("firma", e.firma.ifBlank { s("org.firma") }, s("org.firma"), art = KnotenArt.HERVOR)
    // Zwei Zerlegungen derselben Firma stehen nie auf einer Ebene durcheinander: nach Aktienklasse und nach Eigentuemer, je mit Summe
    val getrennt = echte.size >= 2 && halter.any { h -> halterKlasse(h, echte, v) == null }
    val summen = strukturSummen(e, halter, v)
    fun summeText(k: Double?, st: Double?): String {
        val teile = listOfNotNull(k?.let { s("org.kapital") + " " + pctO(it) }, st?.let { s("org.stimmen") + " " + pctO(it) })
        if (teile.isEmpty()) return ""
        val voll = listOfNotNull(k, st).all { it >= 99.5 }
        return GrafikRahmenTexte.text(deutsch, if (voll) "grp.summe" else "grp.bekannt", listOf(teile.joinToString(PUNKT)))
    }
    if (getrennt) {
        kn += Knoten("z-klasse", GrafikRahmenTexte.text(deutsch, "grp.klasse"), summeText(summen.klasseKapital, summen.klasseStimmen).ifEmpty { null })
        kn += Knoten("z-eigner", GrafikRahmenTexte.text(deutsch, "grp.eigner"), summeText(summen.eignerKapital, summen.eignerStimmen).ifEmpty { null })
        ka += Kante("z-klasse", "firma", KantenArt.GEHOERT)
        ka += Kante("z-eigner", "firma", KantenArt.GEHOERT)
    }
    val klasseZiel = if (getrennt) "z-klasse" else "firma"
    val eignerZiel = if (getrennt) "z-eigner" else "firma"
    for (g in echte) {
        val id = "g-${g.id}"
        val je = g.stimmen?.takeIf { it > 0.0 && it != 1.0 }?.let { GrafikRahmenTexte.text(deutsch, "hin.stimmenJe", listOf(Fmt.num(it, if (it % 1.0 == 0.0) 0 else 2))) }
        kn += Knoten(id, g.titel.ifBlank { g.id }, listOfNotNull(g.kuerzel.ifBlank { null }, s("gart.${g.art}"), je).joinToString(PUNKT))
        ka += Kante(id, klasseZiel, KantenArt.ANTEIL, anteil(v.kapital[g.id], v.stimmen[g.id]))
    }
    if (e.mutter.isNotBlank()) {
        kn += Knoten("mutter", e.mutter, s("org.mutter"), ziel = Ziel.Firma(e.mutter))
        ka += Kante("mutter", "firma", KantenArt.ANTEIL)
    }
    val alle = umschalten(offen, "alle:halter")
    if (halter.size > ORG_MAX_HALTER) {
        kn += Knoten("w-halter", weitere(deutsch, halter.size - ORG_MAX_HALTER, alle), art = KnotenArt.WEITERE, ziel = Ziel.Umschalten("alle:halter"))
        ka += Kante("w-halter", eignerZiel, KantenArt.GEHOERT)
    }
    (if (alle) halter else halter.take(ORG_MAX_HALTER)).forEachIndexed { i, h ->
        val id = "h-$i"
        val gattung = halterKlasse(h, echte, v) ?: echte.singleOrNull()
        val unter = listOfNotNull(
            s("art.${h.art}"),
            h.gattung?.let { gid -> echte.firstOrNull { it.id == gid }?.let { g -> g.titel.ifBlank { g.kuerzel.ifBlank { g.id } } } },
            if (h.aktivist) s("org.aktivist") else null,
        ).joinToString(PUNKT)
        kn += Knoten(id, halterName(h), unter, ziel = if (antippbar(h)) Ziel.Firma(h.name) else if (personBlatt(h)) Ziel.Info(h.name, InfoArt.PERSON) else null, warnung = h.aktivist)
        val (kap, sti) = eignerAnteile(h, halter, v)
        ka += Kante(id, gattung?.let { "g-${it.id}" } ?: eignerZiel, KantenArt.ANTEIL, anteil(kap, sti))
    }
    return OrgGrafik.Modell(kn, ka, wurzelUnten = true)
}

// Anteile eines Halters in der Grafik. Die Gruppe "Vorstand und Aufsichtsrat" enthaelt ihre Personen (etwa die beiden Gruender): die
// Uebrigen sind darum der Rest nach der Gruppe und den Haltern ausserhalb von ihr, nicht nach den Personen in ihr. So addieren sich
// die Eigentuemer nie ueber 100 Prozent.
internal fun eignerAnteile(h: Struktur.Halter, halter: List<Struktur.Halter>, v: StrukturRegeln.Verteilung): Pair<Double?, Double?> {
    val basis = StrukturRegeln.halterAnteile(h, v)
    if (h.art != Struktur.Art.STREUBESITZ) return basis
    val gruppe = halter.firstOrNull { it.art == Struktur.Art.GRUPPE } ?: return basis
    val ausserhalb = halter.filter {
        it !== h && it !== gruppe && it.art != Struktur.Art.PERSON && it.art != Struktur.Art.FAMILIE && it.art != Struktur.Art.STREUBESITZ
    }
    fun rest(wert: (Pair<Double?, Double?>) -> Double?, alt: Double?): Double? {
        val g = wert(StrukturRegeln.halterAnteile(gruppe, v)) ?: return alt
        val a = ausserhalb.map { wert(StrukturRegeln.halterAnteile(it, v)) }
        if (a.any { it == null }) return alt
        return (100.0 - g - a.sumOf { it ?: 0.0 }).takeIf { it >= 0.05 } ?: alt
    }
    return rest({ it.first }, basis.first) to rest({ it.second }, basis.second)
}

// Summen der beiden Zerlegungen: Klassen (aus der Verteilung) und Eigentuemer ausserhalb der Klassen; null, wenn nichts bekannt ist.
// Ein Teil ist nur eine Summe, wenn alle Posten der Gruppe den Wert haben; sonst steht die Summe des Bekannten da.
internal class StrukturSummen(val klasseKapital: Double?, val klasseStimmen: Double?, val eignerKapital: Double?, val eignerStimmen: Double?)

internal fun strukturSummen(e: Struktur.Ergebnis, halter: List<Struktur.Halter>, v: StrukturRegeln.Verteilung): StrukturSummen {
    val echte = e.gattungen.filter { it.art != Struktur.GArt.ADS }
    fun summe(l: List<Double?>): Double? = l.filterNotNull().takeIf { it.isNotEmpty() }?.sum()
    val direkt = halter.filter { h -> halterKlasse(h, echte, v) == null }.map { eignerAnteile(it, halter, v) }
    return StrukturSummen(
        summe(echte.map { v.kapital[it.id] }), summe(echte.map { v.stimmen[it.id] }),
        summe(direkt.map { it.first }), summe(direkt.map { it.second }),
    )
}

// Hinweise unter dem Bild zu den Zahlen an den Kanten: was Kapital und Stimmen heissen, Gattungen ohne Stimmrecht, fehlendes Kapital
internal fun strukturHinweise(e: Struktur.Ergebnis, halter: List<Struktur.Halter>, v: StrukturRegeln.Verteilung, deutsch: Boolean): List<String> {
    fun g(key: String, vararg w: String) = GrafikRahmenTexte.text(deutsch, key, w.toList())
    val echte = e.gattungen.filter { it.art != Struktur.GArt.ADS }
    val aus = ArrayList<String>()
    aus += g("hin.kapitalStimmen")
    val ohne = echte.filter { it.stimmen == 0.0 || v.stimmen[it.id] == 0.0 }
    if (ohne.isNotEmpty()) aus += g("hin.ohneStimme", ohne.joinToString(", ") { it.titel.ifBlank { it.id } })
    val gattungOhneKapital = echte.any { v.kapital[it.id] == null && v.stimmen[it.id] != null }
    val halterOhneKapital = halter.any { h -> StrukturRegeln.halterAnteile(h, v).let { it.first == null && it.second != null } }
    if (gattungOhneKapital || halterOhneKapital) aus += g("hin.nurStimmen")
    return aus
}

// ------------------------------------------------------------ Politisches System

// Tag, Monat oder nur Jahr (Wahltermine nennen oft nur den Monat)
private fun politikTag(iso: String): String = runCatching {
    when (iso.length) {
        4 -> iso
        7 -> Fmt.monthShortYear(java.time.YearMonth.parse(iso))
        else -> Fmt.date(java.time.LocalDate.parse(iso.take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
    }
}.getOrDefault(iso)

// Eigene Namen von Parlamenten, die in den Daten nur „Parliament“ heissen (Schluessel: ISO-2-Code des Landes)
private val PARLAMENT_NAMEN = mapOf(
    "DK" to "Folketing", "FI" to "Eduskunta", "IS" to "Althing", "IL" to "Knesset", "LT" to "Seimas", "LV" to "Saeima", "NO" to "Storting",
    "SE" to "Riksdag", "UA" to "Werchowna Rada", "ME" to "Skupština",
)

// Formen, in denen die Regierung dem Parlament verantwortlich ist (wie die Erklaerung "rel." im Abschnitt)
internal val REGIERUNG_VOR_PARLAMENT = setOf("PARL_REP", "VERF_MON", "HALBPRAES")

// Die Zeile unter dem Namen entfaellt, wenn sie nur wiederholt, was der Name schon sagt ("Parlament" unter "Parlament",
// "Oberstes Gericht" unter "Oberster Gerichtshof"): gleicher Anfang von mindestens sechs Buchstaben
internal fun unterOhneDoppelung(titel: String, unter: String): String? {
    val a = titel.trim().lowercase()
    val b = unter.trim().lowercase()
    if (b.isEmpty() || a == b || a.contains(b) || b.contains(a)) return null
    val gemeinsam = a.zip(b).takeWhile { (x, y) -> x == y }.size
    return if (gemeinsam >= 6) null else unter
}

internal fun systemOrg(
    deutsch: Boolean, form: String?, relation: String?, ohName: String?, ohAmt: LaenderPolitik.Amt?, chName: String?, chAmt: LaenderPolitik.Amt?,
    parlament: LaenderPolitik.Parlament?, gericht: String?, wahl: LaenderPolitik.Wahl?, formCode: String?,
    landDe: String = "", landEn: String = "", landA2: String = "",
): OrgGrafik.Modell {
    fun p(key: String, vararg w: String) = PolitikTexte.text(deutsch, key, w.toList())
    fun o(key: String) = OrgGrafikTexte.text(deutsch, key)
    val gleich = ohName != null && ohName == chName
    fun stelle(name: String, art: InfoArt, unter: String? = null) = Ziel.Info(name, art, landDe, landEn, unter = unter, landA2 = landA2)
    fun person(name: String?, amt: LaenderPolitik.Amt?, standard: String): Knoten {
        val unter = listOfNotNull(amt?.amt?.je(deutsch) ?: standard, amt?.seit?.let { p("seit", politikTag(it)).replace(' ', '\u00A0') }).joinToString(PUNKT)
        val n = name ?: amt?.name?.je(deutsch).orEmpty()
        return Knoten("", n, unter, ziel = n.takeIf { it.isNotBlank() }?.let { stelle(it, InfoArt.PERSON, unter) })
    }
    fun mitId(id: String, k: Knoten) = Knoten(id, k.titel, k.unter, k.zeilen, k.art, k.ziel)
    val kn = ArrayList<Knoten>()
    val ka = ArrayList<Kante>()
    kn += Knoten("form", form ?: p("staatsform"), if (form != null) p("staatsform") else null, relation?.let { listOf(Zeile(it)) }.orEmpty(), KnotenArt.HERVOR)
    var chefId: String? = null
    if (ohName != null || chName != null) {
        if (gleich) {
            kn += mitId("spitze", person(chName, chAmt, p("oberhauptChef")))
            ka += Kante("form", "spitze", KantenArt.GEHOERT)
            chefId = "spitze"
        } else {
            if (ohName != null) {
                kn += mitId("oberhaupt", person(ohName, ohAmt, p("oberhaupt")))
                ka += Kante("form", "oberhaupt", KantenArt.GEHOERT)
            }
            if (chName != null) {
                kn += mitId("chef", person(chName, chAmt, p("chef")))
                ka += Kante(if (ohName != null) "oberhaupt" else "form", "chef", KantenArt.GEHOERT)
                chefId = "chef"
            }
        }
    }
    if (parlament != null) {
        val einzeln = parlament.kammern.size == 1 || parlament.name == null
        val titelRoh = if (einzeln) LaenderPolitik.hauptkammer(parlament).name.je(deutsch) else parlament.name!!.je(deutsch)
        // Heisst die Kammer in den Daten nur „Parliament“, steht der eigene Name des Parlaments davor (Folketing, Storting, Riksdag)
        val titel = if (einzeln && titelRoh.lowercase() in setOf("parliament", "parlament")) PARLAMENT_NAMEN[landA2.uppercase()]?.let { "$it ($titelRoh)" } ?: titelRoh else titelRoh
        val zeilen = if (einzeln) listOf(Zeile(p("sitze", LaenderPolitik.hauptkammer(parlament).sitze.toString())))
        else parlament.kammern.map { kam ->
            Zeile(kam.name.je(deutsch), listOfNotNull(p("sitze", kam.sitze.toString()), when (kam.art) {
                LaenderPolitik.KammerArt.UNTER -> p("kammer.u")
                LaenderPolitik.KammerArt.OBER -> p("kammer.o")
                else -> null
            }).joinToString(PUNKT), stelle(kam.name.je(deutsch), InfoArt.INSTITUTION))
        }
        kn += Knoten("parlament", titel, unterOhneDoppelung(titel, p("parlament")), zeilen, ziel = stelle(if (titel != titelRoh) titel.substringBefore(" (") else titelRoh, InfoArt.INSTITUTION))
        ka += Kante("form", "parlament", KantenArt.GEHOERT)
        // Die Regierung ist dem Parlament verantwortlich: gestrichelter Pfeil zur Regierung
        if (chefId != null && formCode != null && formCode in REGIERUNG_VOR_PARLAMENT) ka += Kante("parlament", chefId, KantenArt.KONTROLLIERT, o("kante.kontrolliert"), haupt = false)
    }
    if (gericht != null) {
        kn += Knoten("gericht", gericht, unterOhneDoppelung(gericht, p("gericht")), ziel = stelle(gericht, InfoArt.INSTITUTION))
        ka += Kante("form", "gericht", KantenArt.GEHOERT)
    }
    if (wahl != null) {
        kn += Knoten("wahl", wahl.name.je(deutsch), (if (wahl.vorbei) app.tryfolio.i18n.Runde7dTexte.text(deutsch, "wahl.letzte") else p("wahl")) + PUNKT + politikTag(wahl.tag))
        ka += Kante("form", "wahl", KantenArt.GEHOERT)
    }
    return OrgGrafik.Modell(kn, ka)
}

// ------------------------------------------------------------ Behoerden

internal val BEHOERDEN_GRUPPEN = listOf(
    "gr.exekutive" to listOf(
        LaenderPolitik.Art.FINANZMINISTERIUM, LaenderPolitik.Art.WIRTSCHAFTSMINISTERIUM, LaenderPolitik.Art.STEUER, LaenderPolitik.Art.STATISTIK,
        LaenderPolitik.Art.WETTBEWERB,
    ),
    "gr.markt" to listOf(LaenderPolitik.Art.FINANZAUFSICHT, LaenderPolitik.Art.WERTPAPIERAUFSICHT, LaenderPolitik.Art.BOERSE),
    "gr.unabhaengig" to listOf(LaenderPolitik.Art.ZENTRALBANK, LaenderPolitik.Art.RECHNUNGSHOF),
)

// Verband der Behoerden einer Art (Mitgliederlisten, aus denen die Daten stammen): Name und Startseite
internal fun verbandFuer(art: LaenderPolitik.Art): Pair<String, String>? = when (art) {
    LaenderPolitik.Art.ZENTRALBANK -> "BIS" to "https://www.bis.org/"
    LaenderPolitik.Art.WERTPAPIERAUFSICHT -> "IOSCO" to "https://www.iosco.org/"
    LaenderPolitik.Art.STEUER -> "CIAT" to "https://www.ciat.org/"
    LaenderPolitik.Art.STATISTIK -> "UNSD" to "https://unstats.un.org/"
    LaenderPolitik.Art.RECHNUNGSHOF -> "INTOSAI" to "https://www.intosai.org/"
    else -> null
}

// Regierung oben, die Gruppen darunter, darunter die Behoerden; die Aufsicht zeigt gestrichelt auf die Boerse.
// Eine leere Liste ergibt nur die Regierung.
internal fun behoerdenOrg(deutsch: Boolean, l: LaenderPolitik.Land, leitzins: Double?, landDe: String = "", landEn: String = "", landA2: String = ""): OrgGrafik.Modell {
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
            kn += Knoten(bid(b), name, unter, zeilen, ziel = Ziel.Info(name, InfoArt.INSTITUTION, landDe, landEn, url = b.url, unter = unter, verband = verbandFuer(b.art), landA2 = landA2))
            ka += Kante(titel, bid(b), KantenArt.GEHOERT)
        }
    }
    val aufsicht = l.behoerde(LaenderPolitik.Art.WERTPAPIERAUFSICHT) ?: l.behoerde(LaenderPolitik.Art.FINANZAUFSICHT)
    val boerse = l.behoerde(LaenderPolitik.Art.BOERSE)
    if (aufsicht != null && boerse != null) {
        ka += Kante(bid(aufsicht), bid(boerse), KantenArt.KONTROLLIERT, OrgGrafikTexte.text(deutsch, "kante.beaufsichtigt"), haupt = false)
    }
    return OrgGrafik.Modell(kn, ka)
}
