package app.tryfolio.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.Konzern
import app.tryfolio.engine.Netz
import app.tryfolio.engine.OrgGrafik
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.GrafikRahmenTexte
import app.tryfolio.i18n.KonzernTexte
import app.tryfolio.i18n.S
import app.tryfolio.konzernGespeichert
import app.tryfolio.konzernKuerzel
import app.tryfolio.konzernLaden
import app.tryfolio.konzernSegmente
import app.tryfolio.market.SecInsider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Konzern und Leitung (Hintergrund, unter "Eigentuemer und Rechte"): Organigramm in derselben Optik wie dort. Oben die
// Konzernmutter, dann die Organe der Firma (Hauptversammlung, Aufsichtsrat und Vorstand oder Board und Executive Officers) mit
// ihren Personen, die Firma, ihre Segmente mit Umsatzanteil und die Toechter nach Land. Zugeklappt steht eine Kernzeile. Die
// Karte laedt und rechnet, die Zeilen kommen als einzelne Eintraege der Seite (konzernAbschnitt).

private fun t(key: String, vararg w: String): String = KonzernTexte.t(key, *w)

private const val OFFEN_LAENDER = 5
private const val OFFEN_PERSONEN = 5
private const val OFFEN_TOECHTER = 10

// ------------------------------------------------------------ Lader

@Composable
internal fun KonzernKarte(state: AppState, symbol: String, name: String, onOpenRoute: (String) -> Unit, merker: SeitenMerker?) {
    var daten by gemerkt<Konzern.Daten?>(merker, "konzern/$symbol") { null }
    var geladen by gemerkt(merker, "konzern/$symbol/geladen") { false }
    var segmente by gemerkt<List<Konzern.Segment>>(merker, "konzern/$symbol/segmente") { emptyList() }
    var karte by gemerkt<GlobusKarte?>(merker, "konzern/karte") { null }
    var firmaBlatt by gemerkt<String?>(merker, "konzern/firmablatt") { null }
    var personBlatt by gemerkt<Konzern.Person?>(merker, "konzern/personblatt") { null }
    var grafik by gemerkt(merker, "konzern/grafik") { false }
    var infoBlatt by gemerkt<OrgGrafik.Ziel.Info?>(merker, "konzern/info") { null }
    val offen = merker?.zustand<Boolean>("kern/konzern") { false }?.value ?: false
    // Die Abrufe (GLEIF, Wikidata, SEC) laufen erst, wenn der Abschnitt aufgeklappt wird, und zwar im Bereich der Seite: Diese
    // Karte steckt im Ladeeintrag direkt vor dem Abschnitt, der beim Scrollen aus dem Bild faellt und verworfen wird.
    val abrufen: suspend () -> Unit = {
        daten = runCatching { state.konzernLaden(symbol, name) }.getOrNull() ?: daten
        segmente = runCatching { state.konzernSegmente(symbol) }.getOrDefault(emptyList())
        if (karte == null) karte = runCatching { state.globusKarte() }.getOrNull()
        geladen = true
    }
    val abruf: () -> Unit = { merker?.starte("konzern/$symbol/abruf") { abrufen() } }
    LaunchedEffect(symbol, offen) {
        if (daten == null) daten = withContext(Dispatchers.IO) { state.konzernGespeichert(symbol) }
        if (!offen || geladen) return@LaunchedEffect
        if (merker != null) abruf() else abrufen()
    }
    // Die Grafik braucht die Laendernamen: ohne geladene Karte stuenden Kuerzel wie "DE" im Bild
    LaunchedEffect(grafik) { if (grafik && karte == null) karte = runCatching { state.globusKarte() }.getOrNull() }
    val d = daten
    if (offen && d != null) QuellenMelden(*quellenListe(d, segmente.isNotEmpty()).toTypedArray())
    val einstellungen by state.settingsFlow.collectAsState()
    val ohneSec = SecInsider.kennung(einstellungen.secKontakt) == null
    // Kuerzel boersennotierter Toechter: einmal je Stand der Daten gerechnet, nicht bei jedem Aufbau
    val kuerzel: Map<String, String> = if (d == null) emptyMap()
    else merker?.gerechnet("konzern/$symbol/kuerzel", listOf(Ident(d))) { konzernKuerzel(d.toechter + Konzern.Tochter(d.mutter), symbol) }
        ?: konzernKuerzel(d.toechter + Konzern.Tochter(d.mutter), symbol)
    val modell = if (d == null || (d.leer && segmente.isEmpty())) leeresModell(geladen, ohneSec, d, abruf)
    else konzernModell(
        d, name, segmente, karte, kuerzel, merker, abruf,
        oeffneFirma = { n -> firmaBlatt = n },
        oeffnePerson = { p -> if (p.qid.isBlank()) infoBlatt = OrgGrafik.Ziel.Info(p.name, OrgGrafik.InfoArt.PERSON, firma = name) else personBlatt = p },
        oeffneWert = { s -> onOpenRoute("instrument/$s") },
        oeffneInfo = { z -> infoBlatt = z },
        beiGrafik = { grafik = true },
    )
    ModellAusgabe(merker, "konzern", modell)
    if (grafik && d != null) {
        val deutsch = I18n.lang == Lang.DE
        OrgGrafikBlatt(
            state, t("titel"), t("titel") + " " + name, listOf(Ident(d), Ident(segmente), deutsch, Ident(karte)),
            modell = { offen ->
                konzernOrg(d, name, segmente, kuerzel, { a2 -> if (a2.isEmpty()) t("land.unbekannt") else landAnzeige(karte, a2, deutsch) }, deutsch, offen)
            },
            rahmen = { _ ->
                val gruppen = Konzern.nachLand(d.toechter)
                val n = d.toechter.size
                val zahl = if (n == 0) "" else GrafikRahmenTexte.text(deutsch, if (n == 1 && gruppen.size == 1) "org.konzern.zahl1" else "org.konzern.zahl", listOf(n.toString(), gruppen.size.toString()))
                OrgRahmenAngaben(
                    // Ohne Organe und Leitung (die Quellen nennen keine) verspricht der Titel nur, was das Bild zeigt: die Toechter nach Laendern
                    titel = GrafikRahmenTexte.text(deutsch, if (d.leitung.isEmpty()) "org.konzernOhne" else "org.konzern", listOf(name)),
                    untertitel = listOf(GrafikRahmenTexte.text(deutsch, if (d.leitung.isEmpty()) "org.konzern.unterOhne" else "org.konzern.unter"), zahl).filter { it.isNotEmpty() }.joinToString(" · "),
                    stand = Fmt.date(d.abgerufen), erstellt = Fmt.date(System.currentTimeMillis()),
                    quelle = d.quellen.mapNotNull { q -> GrafikRahmenTexte.text(deutsch, "q." + q.lowercase()).ifEmpty { null } }.distinct().joinToString(" · ")
                        .takeIf { it.isNotEmpty() }?.let { GrafikRahmenTexte.text(deutsch, "quellen", listOf(it)) },
                )
            },
            onZiel = { z ->
                when (z) {
                    is OrgGrafik.Ziel.Person -> personBlatt = Konzern.Person(z.name, z.qid)
                    is OrgGrafik.Ziel.Wert -> { grafik = false; onOpenRoute("instrument/${z.symbol}") }
                    is OrgGrafik.Ziel.Firma -> firmaBlatt = z.name
                    is OrgGrafik.Ziel.Web, is OrgGrafik.Ziel.Umschalten, is OrgGrafik.Ziel.Info -> {}
                }
            },
            onZu = { grafik = false },
        )
    }
    infoBlatt?.let { z -> OrgInfoBlatt(state, z) { infoBlatt = null } }
    firmaBlatt?.let { n -> FirmaBlatt(state, FirmaDaten(n, "", "", false, null, null, null, "")) { firmaBlatt = null } }
    personBlatt?.let { p ->
        val k = remember(p.name, p.qid) { Netz.Knoten("wd:${p.qid}", Netz.Typ.PERSON, p.name, wikidata = p.qid.ifBlank { null }) }
        val g = remember(k) { Netz.Graph(mapOf(k.id to k), emptyList()) }
        NetzPersonBlatt(state, k, g) { personBlatt = null }
    }
}

// Landesname fuer ein Alpha-2-Kuerzel: Karte der App, sonst die eingebaute Liste, zuletzt das Kuerzel selbst
internal fun landAnzeige(karte: GlobusKarte?, a2: String, deutsch: Boolean): String =
    karte?.nachA2(a2)?.name(deutsch)?.let { landKurz(it) }
        ?: app.tryfolio.engine.Regionen.LAENDER.firstOrNull { it.code.equals(a2, true) }?.let { if (deutsch) it.de else it.en }
        ?: a2

private fun quellenListe(d: Konzern.Daten, mitSegmenten: Boolean): List<QuelleLink> = buildList {
    val q = d.quellen.toSet()
    if ("GLEIF" in q) add(QuelleLink(t("quelle.gleif"), "https://www.gleif.org/en/about/open-data"))
    if ("WIKIDATA" in q) add(QuelleLink(t("quelle.wikidata"), "https://www.wikidata.org/wiki/Wikidata:Licensing"))
    if ("BAFIN" in q) add(QuelleLink(t("quelle.bafin"), "https://www.bafin.de/DE/Aufsicht/BoersenMaerkte/Directors_Dealings/directors_dealings_node.html"))
    if ("SEC" in q || mitSegmenten) add(QuelleLink(t("quelle.sec"), "https://www.sec.gov/edgar/search/"))
}

// Ohne Daten: nur der Kopf zum Aufklappen. Aufgeklappt steht, ob noch geladen wird oder nichts gefunden wurde, und was geprueft ist.
private fun leeresModell(geladen: Boolean, ohneSec: Boolean, d: Konzern.Daten?, beimOeffnen: () -> Unit): ListenModell {
    val zeilen = listOf(
        ZeilenDaten("leer") {
            if (!geladen) EmptyHint(S.trLaedt)
            else Column {
                Hinweis(t("leer"))
                if (ohneSec) Hinweis(t("leerOhneSec"))
            }
        },
    )
    return ListenModell(
        titel = t("titel"), gross = true, kern = null, zeilen = zeilen, immerZu = true, kappe = Int.MAX_VALUE, beimOeffnen = beimOeffnen,
        nachspann = { Abdeckung(d?.geprueft.orEmpty()) },
    )
}

@Composable
private fun Abdeckung(geprueft: List<String>) {
    if (geprueft.isEmpty()) return
    Hinweis(t("geprueft", geprueft.joinToString(", ") { t("q.$it") }))
}

@Composable
private fun Hinweis(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
}

internal fun LazyListScope.konzernAbschnitt(merker: SeitenMerker) {
    listenAbschnitt(merker, "konzern")
}

// ------------------------------------------------------------ Modell

// Aufbau einer Zeile des Organigramms: KASTEN mit Anschluss an die Linie, KIND eingerueckt ohne Anschluss (Toechter eines Landes),
// FREI volle Breite (Ueberschriften, "Weitere n")
private enum class KonzernArt { KASTEN, KIND, FREI }

private class KonzernZeile(val key: String, val art: KonzernArt, val inhalt: @Composable () -> Unit)

private fun konzernModell(
    d: Konzern.Daten, firma: String, segmente: List<Konzern.Segment>, karte: GlobusKarte?, kuerzel: Map<String, String>, merker: SeitenMerker?,
    beimOeffnen: () -> Unit, oeffneFirma: (String) -> Unit, oeffnePerson: (Konzern.Person) -> Unit, oeffneWert: (String) -> Unit,
    oeffneInfo: (OrgGrafik.Ziel.Info) -> Unit, beiGrafik: () -> Unit,
): ListenModell {
    val deutsch = I18n.lang == Lang.DE
    val organe = Konzern.organe(d.land)
    val zwei = organe.modell == Konzern.Modell.ZWEISTUFIG
    val z = ArrayList<KonzernZeile>()
    fun oeffne(name: String) { val k = kuerzel[name]; if (k != null) oeffneWert(k) else oeffneFirma(name) }

    // Konzernmutter oben
    if (d.mutter.isNotBlank()) z += KonzernZeile("mutter", KonzernArt.KASTEN) { ZahlKnoten(d.mutter, t("org.mutter"), null, tippbar = true, onClick = { oeffne(d.mutter) }) }

    // Leitung
    if (d.leitung.isNotEmpty()) {
        z += KonzernZeile("hv", KonzernArt.KASTEN) { ZahlKnoten(t("org.hv"), t(if (zwei) "org.hv.zwei" else "org.hv.ein"), null, tippbar = false) }
        for (o in Konzern.organe(d.leitung, organe.modell)) {
            if (o.art == Konzern.OrgArt.HAUPTVERSAMMLUNG) continue
            val schluessel = o.art.name.lowercase()
            val alle = merker?.zustand<Boolean>("konzern/personen/$schluessel") { false }
            val sichtbar = if (alle?.value == true) o.personen else o.personen.take(OFFEN_PERSONEN)
            z += KonzernZeile("organ-$schluessel", KonzernArt.KASTEN) {
                OrganKasten(o, sichtbar, o.personen.size, alle?.value == true, oeffnePerson) { alle?.let { it.value = !it.value } }
            }
        }
    }

    // Firma, Segmente
    z += KonzernZeile("firma", KonzernArt.KASTEN) { ZahlKnoten(firma, t("org.firma"), null, tippbar = false, hervor = true) }
    if (segmente.isNotEmpty()) {
        z += KonzernZeile("seg-kopf", KonzernArt.FREI) { Zwischenkopf(t("seg.kopf")) }
        segmente.forEachIndexed { i, s ->
            z += KonzernZeile("seg-$i", KonzernArt.KASTEN) {
                ZahlKnoten(s.name, null, Fmt.pct(s.anteil * 100.0, 0), tippbar = false) {
                    LageBalken(s.anteil, AnteilsFarben.folge(i), Modifier.padding(top = 6.dp))
                }
            }
        }
    }

    // Toechter nach Land
    val gruppen = Konzern.nachLand(d.toechter)
    if (gruppen.isNotEmpty()) {
        z += KonzernZeile("t-kopf", KonzernArt.FREI) { Zwischenkopf(t("tochter.kopf")) }
        val alleLaender = merker?.zustand<Boolean>("konzern/laender") { false }
        val sichtbar = if (alleLaender?.value == true) gruppen else gruppen.take(OFFEN_LAENDER)
        for (g in sichtbar) {
            val schluessel = g.a2.ifEmpty { "_" }
            val auf = merker?.zustand<Boolean>("konzern/land/$schluessel") { false }
            val offenesLand = auf?.value == true
            val landName = if (g.a2.isEmpty()) t("land.unbekannt") else landAnzeige(karte, g.a2, deutsch)
            z += KonzernZeile("land-$schluessel", KonzernArt.KASTEN) { LandKnoten(landName, g.toechter.size, offenesLand) { auf?.let { it.value = !it.value } } }
            if (!offenesLand) continue
            val alle = merker?.zustand<Boolean>("konzern/land/$schluessel/alle") { false }
            val gezeigt = if (alle?.value == true) g.toechter else g.toechter.take(OFFEN_TOECHTER)
            gezeigt.forEachIndexed { i, tc ->
                z += KonzernZeile("t-$schluessel-$i", KonzernArt.KIND) {
                    val k = kuerzel[tc.name]
                    val unter = listOfNotNull(k, tc.anteil?.let { t("tochter.anteil", Fmt.pct(it, if (it >= 10.0) 1 else 2)) }).joinToString(PUNKT)
                    // Boersennotiert: ihre Seite; sonst das Infoblatt (wie in der Grafik)
                    ZahlKnoten(
                        tc.name, unter.ifBlank { null }, null, tippbar = true,
                        onClick = { if (k != null) oeffneWert(k) else oeffneInfo(OrgGrafik.Ziel.Info(tc.name, OrgGrafik.InfoArt.FIRMA, lei = tc.lei, qid = tc.qid)) },
                    )
                }
            }
            if (g.toechter.size > OFFEN_TOECHTER) z += KonzernZeile("t-$schluessel-weitere", KonzernArt.FREI) {
                ListenPfeil(alle?.value == true, label = if (alle?.value == true) S.less else t("org.weitere", (g.toechter.size - OFFEN_TOECHTER).toString())) { alle?.let { it.value = !it.value } }
            }
        }
        if (gruppen.size > OFFEN_LAENDER) z += KonzernZeile("laender-weitere", KonzernArt.FREI) {
            ListenPfeil(alleLaender?.value == true, label = if (alleLaender?.value == true) S.less else t("org.weitere", (gruppen.size - OFFEN_LAENDER).toString())) { alleLaender?.let { it.value = !it.value } }
        }
    }

    val zeilen = z.mapIndexed { i, e -> ZeilenDaten(e.key) { OrgZeile(i == 0, i == z.lastIndex, e.art, e.inhalt) } }
    return ListenModell(
        titel = t("titel"), gross = true, kern = KernZeile(Konzern.kern(d, deutsch).map { KernTeil(it) }),
        info = t("info"), zeilen = zeilen, immerZu = true, kappe = Int.MAX_VALUE, beimOeffnen = beimOeffnen,
        nachspann = { Abdeckung(d.geprueft) }, grafik = beiGrafik,
    )
}

// ------------------------------------------------------------ Organigramm

// Eine Zeile mit ihrem Stueck der senkrechten Linie: Die Eintraege der Seite stehen lueckenlos untereinander, so ergeben die
// Stuecke dieselbe Linie wie im Organigramm der Halter (1,5 dp, 30 dp vom Rand, oben und unten 6 dp frei).
@Composable
private fun OrgZeile(erste: Boolean, letzte: Boolean, art: KonzernArt, inhalt: @Composable () -> Unit) {
    val linie = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    Box(
        Modifier.fillMaxWidth().drawBehind {
            val x = 30.dp.toPx()
            drawLine(linie, Offset(x, if (erste) 14.dp.toPx() else 0f), Offset(x, if (letzte) size.height - 6.dp.toPx() else size.height), 1.5.dp.toPx())
        }.padding(top = if (erste) 8.dp else 0.dp),
    ) {
        when (art) {
            KonzernArt.KASTEN -> Ebene(inhalt)
            KonzernArt.KIND -> Row(Modifier.fillMaxWidth().padding(start = 62.dp, end = 20.dp, top = 3.dp, bottom = 3.dp)) { Box(Modifier.weight(1f)) { inhalt() } }
            KonzernArt.FREI -> inhalt()
        }
    }
}

// Kasten wie im Organigramm der Halter: Name (bricht um), darunter Art; rechts ein Wert in einer Zeile. inhalt steht unter dem Kopf.
@Composable
private fun ZahlKnoten(
    name: String, unter: String?, wert: String?, tippbar: Boolean, hervor: Boolean = false, onClick: () -> Unit = {}, inhalt: (@Composable ColumnScope.() -> Unit)? = null,
) {
    KnotenRahmen(false, hervor, tippbar, onClick) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(name, style = if (hervor) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
                if (!unter.isNullOrBlank()) PunktText(unter)
            }
            if (wert != null) {
                Spacer(Modifier.width(12.dp))
                Text(wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
            }
        }
        inhalt?.invoke(this)
    }
}

@Composable
private fun LandKnoten(name: String, anzahl: Int, offen: Boolean, onClick: () -> Unit) {
    KnotenRahmen(false, false, true, onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(anzahl.toString(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
            AufklappPfeil(offen)
        }
    }
}

// Kasten eines Organs mit seinen Personen; ein Tipp auf eine Person mit Wikidata-Eintrag oeffnet ihr Blatt
@Composable
private fun OrganKasten(
    o: Konzern.Organ, sichtbar: List<Konzern.Person>, gesamt: Int, alle: Boolean, oeffnePerson: (Konzern.Person) -> Unit, umschalten: () -> Unit,
) {
    val schluessel = o.art.name.lowercase()
    ZahlKnoten(t("org.$schluessel"), t("org.$schluessel.unter"), null, tippbar = false) {
        if (o.personen.isEmpty()) {
            Text(t("org.keine"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
        for (p in sichtbar) LeitungsPerson(p, o.art) { oeffnePerson(p) }
        // Aufsichtsrat oder Board mit nur einer Person (meist der Vorsitz): die Quellen nennen sonst niemanden
        if (o.personen.size == 1 && (o.art == Konzern.OrgArt.AUFSICHTSRAT || o.art == Konzern.OrgArt.BOARD)) {
            Text(t("org.nurEiner"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
        if (gesamt > OFFEN_PERSONEN) {
            Row(Modifier.fillMaxWidth().zeilenKlick(ueber = 12.dp, onClick = umschalten).padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (alle) S.less else t("org.weitere", (gesamt - OFFEN_PERSONEN).toString()),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
                )
                Spacer(Modifier.width(6.dp))
                AufklappPfeil(alle)
            }
        }
    }
}

@Composable
private fun LeitungsPerson(p: Konzern.Person, art: Konzern.OrgArt, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().zeilenKlick(ueber = 12.dp, onClick = onClick).padding(top = 8.dp)) {
        Text(p.name, style = MaterialTheme.typography.bodyMedium)
        val unter = rollenText(p, art)
        if (unter.isNotBlank()) PunktText(unter)
    }
}

private val FUEHRUNGSROLLEN = setOf(Konzern.Rolle.CEO, Konzern.Rolle.CFO, Konzern.Rolle.OFFICER, Konzern.Rolle.LEITUNG)

// Rollen und Amtsantritt einer Person im Kasten ihres Organs. Das Jahr stammt aus Wikidata und gilt der ersten Rolle der Person:
// Im Kasten der Fuehrung zaehlt es nur bei CEO oder Leitung, im Kasten von Aufsichtsrat oder Board nur ohne Rolle in der Fuehrung.
internal fun rollenText(p: Konzern.Person, art: Konzern.OrgArt): String {
    val fuehrung = art == Konzern.OrgArt.VORSTAND || art == Konzern.OrgArt.OFFICERS
    val teile = ArrayList<String>()
    if (fuehrung) {
        if (Konzern.Rolle.CEO in p.rollen) teile += t("rolle.CEO")
        if (Konzern.Rolle.CFO in p.rollen) teile += t(if (art == Konzern.OrgArt.VORSTAND) "rolle.CFO.vorstand" else "rolle.CFO")
        if (Konzern.Rolle.OFFICER in p.rollen && p.titel.isNotBlank()) teile += if (app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) app.tryfolio.engine.RollenTitel.deutsch(p.titel) else p.titel
        if (Konzern.Rolle.LEITUNG in p.rollen) teile += t("rolle.LEITUNG")
        if (p.seit.isNotBlank() && (Konzern.Rolle.CEO in p.rollen || Konzern.Rolle.LEITUNG in p.rollen)) teile += t("rolle.seit", p.seit)
    } else {
        if (Konzern.Rolle.VORSITZ in p.rollen) teile += t("rolle.VORSITZ")
        if (p.seit.isNotBlank() && p.rollen.none { it in FUEHRUNGSROLLEN }) teile += t("rolle.seit", p.seit)
    }
    return teile.joinToString(PUNKT)
}
