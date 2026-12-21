package app.tryfolio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Alter
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.LaenderPolitik
import app.tryfolio.engine.LaenderParteien
import app.tryfolio.engine.LaenderPolitik.Art
import app.tryfolio.engine.OrgGrafik
import app.tryfolio.engine.Leitzins
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.PolitikTexte
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [Politics per country 0.80] Two sections in the country sheet: political system (form of government, head of state, parliament with
// seat distribution, supreme court, next election) and authorities that matter to investors (central bank, ministries, supervision,
// exchange, competition and tax authority, statistics office, court of audit). Collapsed there is a core line, expanded the
// org chart in the look of the ownership structure (StrukturKarte). Data: engine/LaenderPolitik.kt, globus/politik.json.

private fun pt(key: String, vararg w: String): String = PolitikTexte.text(I18n.lang == Lang.DE, key, w.toList())

// The file read once, applies to all countries
internal object PolitikLader {
    @Volatile private var stand: LaenderPolitik.Datei? = null
    @Volatile private var versucht = false

    fun gespeichert(): LaenderPolitik.Datei? = stand

    suspend fun laden(): LaenderPolitik.Datei? {
        if (versucht) return stand
        val d = withContext(Dispatchers.Default) {
            runCatching { LaenderPolitik.lesen(app.tryfolio.market.Daten.text(LaenderPolitik.DATEI)) }.getOrNull()
        }
        stand = d
        versucht = true
        return d
    }
}

private fun standMarke(stand: String): String = Alter.marke(stand).ifEmpty { stand }

// Day, month or only year (the Factbook's election dates often give only the month)
private fun tag(iso: String): String = runCatching {
    when (iso.length) {
        4 -> iso
        7 -> Fmt.monthYear(java.time.YearMonth.parse(iso))
        else -> Fmt.date(java.time.LocalDate.parse(iso.take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
    }
}.getOrDefault(iso)

// Source and as-of date collected at the end of the sheet (QuellenAnhang); identical names appear once
@Composable
private fun QuelleMelden(d: LaenderPolitik.Datei, behoerden: Boolean = false) {
    val sammler = LocalQuellenSammler.current ?: return
    val marke = standMarke(d.stand)
    val deutsch = I18n.lang == Lang.DE
    val neu = if (behoerden) {
        // Authorities: per list the source's name and terms
        d.listen.map { q ->
            val bed = PolitikTexte.text(deutsch, "bed." + q.name)
            QuelleLink(if (bed.isEmpty()) q.name else pt("quelle.liste", q.name, bed), q.url)
        } + listOfNotNull(if (d.mitWikidata) QuelleLink(pt("quelle", marke), "https://www.wikidata.org/") else null)
    } else listOfNotNull(
        QuelleLink(pt("quelle.factbook", marke), "https://www.cia.gov/the-world-factbook/"),
        if (d.mitWikidata) QuelleLink(pt("quelle", marke), "https://www.wikidata.org/") else null,
    )
    SideEffect { for (q in neu) if (sammler.none { it.name == q.name }) sammler.add(q) }
}

// State of the file for a country: null while it is not loaded or the country has nothing
@Composable
private fun politikLand(land: GlobusLand): Pair<LaenderPolitik.Datei, LaenderPolitik.Land>? {
    var datei by remember { mutableStateOf(PolitikLader.gespeichert()) }
    LaunchedEffect(Unit) { if (datei == null) datei = PolitikLader.laden() }
    val d = datei ?: return null
    // [Government and agenda 0.81] Governing parties from parteien.json set the seat distribution: government full, opposition paler
    var parteien by remember { mutableStateOf(ParteienLader.gespeichert()) }
    LaunchedEffect(Unit) { if (parteien == null) parteien = ParteienLader.laden() }
    val l = remember(d, land, parteien) {
        LaenderPolitik.fuer(d, land)?.let { x -> LaenderParteien.markieren(x, parteien?.let { p -> LaenderParteien.fuer(p, land.a3) }) }
    } ?: return null
    return d to l
}

// ------------------------------------------------------------ Political system

// Does the section show anything (then form of government and office holders are dropped in the country section)? ld: the app's country file
internal fun systemSichtbar(l: LaenderPolitik.Land, ld: app.tryfolio.engine.LaenderDaten.Eintrag?): Boolean =
    l.form != null || l.oberhaupt != null || l.chef != null || l.parlament != null || l.gericht != null ||
        ld?.form != null || ld?.oberhaupt != null || ld?.regierungschef != null

@Composable
internal fun LaenderPolitikSystem(state: AppState, land: GlobusLand) {
    val (d, l) = politikLand(land) ?: return
    val deutsch = I18n.lang == Lang.DE
    val ld = remember(land.a2, S) { state.globusLandesdaten(land.a2) }?.second
    val form = ld?.let { e -> e.form?.let { f -> S.globusFormName(f, e.bundesstaat) } } ?: l.form?.je(deutsch)
    val (ohName, ohAmt) = remember(l, ld, deutsch) { LaenderPolitik.person(ld?.oberhaupt, l.oberhaupt, deutsch) }
    val (chName, chAmt) = remember(l, ld, deutsch) { LaenderPolitik.person(ld?.regierungschef, l.chef, deutsch) }
    val gleich = ohName != null && ohName == chName
    if (form == null && ohName == null && chName == null && l.parlament == null && l.gericht == null) return
    var offen by rememberSaveable("politik-system") { mutableStateOf(false) }
    var info by rememberBlattOffen("LaenderPolitik:info#1")
    var grafik by remember { mutableStateOf(false) }
    // Info sheet for a box (Wikipedia and references), as in the graphic
    var infoBlatt by remember { mutableStateOf<OrgGrafik.Ziel.Info?>(null) }
    val stelle: (String, OrgGrafik.InfoArt, String?) -> Unit = { n, a, u -> infoBlatt = OrgGrafik.Ziel.Info(n, a, land.de, land.en, unter = u, landA2 = land.a2) }
    QuelleMelden(d)

    val chefAmt = chAmt?.amt?.je(deutsch) ?: if (gleich) pt("oberhauptChef") else pt("chef")
    val kern = remember(l, form, chefAmt, chName, deutsch) {
        LaenderPolitik.kernSystem(form, chefAmt, chName, l, deutsch) { k, w -> PolitikTexte.text(deutsch, k, w) }
    }
    HistorieKopf(pt("system.titel"), offen, onGrafik = { grafik = true }) { offen = !offen }
    KernZeileText(kern) { info = true }
    app.tryfolio.i18n.Fassung090RestTexte.geteiltNotiz(land.a3)?.let { LbHinweis(it) }
    if (offen) {
        OrgBaum {
            val relation = ld?.form?.let { f -> pt("rel.$f").ifEmpty { null } }
            OrgEbene {
                OrgKasten(form ?: pt("staatsform"), if (form != null) pt("staatsform") else null, hervor = true) {
                    relation?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
            if (ohName != null || chName != null) {
                OrgGruppe(pt("gr.staatsspitze"))
                if (gleich) OrgEbene { PersonKasten(chName, chAmt, pt("oberhauptChef"), deutsch, stelle) }
                else {
                    if (ohName != null) OrgEbene { PersonKasten(ohName, ohAmt, pt("oberhaupt"), deutsch, stelle) }
                    if (chName != null) OrgEbene { PersonKasten(chName, chAmt, pt("chef"), deutsch, stelle) }
                }
            }
            if (l.parlament != null || l.gericht != null) {
                OrgGruppe(pt("gr.gewalten"))
                l.parlament?.let { p -> OrgEbene { ParlamentKasten(p, deutsch, l.wahl, stelle) } }
                l.gericht?.let { g -> OrgEbene { OrgKasten(g.je(deutsch), pt("gericht"), onClick = { stelle(g.je(deutsch), OrgGrafik.InfoArt.INSTITUTION, null) }) } }
            }
            l.wahl?.let { w -> OrgEbene { OrgKasten(w.name.je(deutsch), (if (w.vorbei) app.tryfolio.i18n.Runde7dTexte.t("wahl.letzte") else pt("wahl")) + PUNKT + tag(w.tag)) } }
        }
    }
    if (info) MarktInfoBlatt(pt("system.titel"), pt("info.system", standMarke(d.stand))) { info = false }
    if (grafik) LaenderSystemGrafik(state, land, l, form, ld?.form, ohName, ohAmt, chName, chAmt, { grafik = false }, d)
    infoBlatt?.let { z -> OrgInfoBlatt(state, z) { infoBlatt = null } }
}

@Composable
private fun PersonKasten(name: String?, amt: LaenderPolitik.Amt?, standard: String, deutsch: Boolean, stelle: (String, OrgGrafik.InfoArt, String?) -> Unit) {
    val unter = listOfNotNull(
        amt?.amt?.je(deutsch) ?: standard,
        amt?.seit?.let { pt("seit", tag(it)) },
    ).joinToString(PUNKT)
    val n = name ?: amt?.name?.je(deutsch).orEmpty()
    OrgKasten(n, unter, onClick = if (n.isNotBlank()) ({ stelle(n, OrgGrafik.InfoArt.PERSON, unter) }) else null)
}

@Composable
private fun ParlamentKasten(p: LaenderPolitik.Parlament, deutsch: Boolean, wahl: LaenderPolitik.Wahl?, stelle: (String, OrgGrafik.InfoArt, String?) -> Unit) {
    val verteilung = remember(p) { LaenderPolitik.verteilung(p) }
    val einzeln = p.kammern.size == 1 || p.name == null
    val titel = if (einzeln) LaenderPolitik.hauptkammer(p).name.je(deutsch) else p.name!!.je(deutsch)
    OrgKasten(titel, pt("parlament"), onClick = { stelle(titel, OrgGrafik.InfoArt.INSTITUTION, null) }) {
        if (einzeln) {
            Text(pt("sitze", LaenderPolitik.hauptkammer(p).sitze.toString()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else for (k in p.kammern) {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { stelle(k.name.je(deutsch), OrgGrafik.InfoArt.INSTITUTION, null) }.padding(top = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(k.name.je(deutsch), style = MaterialTheme.typography.bodyMedium)
                    when (k.art) {
                        LaenderPolitik.KammerArt.UNTER -> PunktText(pt("kammer.u"))
                        LaenderPolitik.KammerArt.OBER -> PunktText(pt("kammer.o"))
                        else -> {}
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(pt("sitze", k.sitze.toString()), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
            }
        }
        if (verteilung != null) Sitzverteilung(verteilung, deutsch, p.parteiStand, app.tryfolio.engine.NamenDe.neuereWahl(wahl, p.parteiStand)) { n -> stelle(n, OrgGrafik.InfoArt.INSTITUTION, null) }
    }
}

// Semicircle with one arc per party (seat share), governing parties in full colour, the others muted; below it the list
@Composable
private fun Sitzverteilung(v: LaenderPolitik.Verteilung, deutsch: Boolean, stand: String?, neuere: String?, onPartei: (String) -> Unit) {
    val n = v.parteien.size
    val farben = (0 until n).map { AnteilsFarben.folge(it) }
    val rest = MaterialTheme.colorScheme.surfaceContainerHighest
    val mitRegierung = v.parteien.any { it.regierung }
    val anteile = remember(v) { LaenderPolitik.winkelAnteile(v) }
    var alle by rememberSaveable("politik-parteien") { mutableStateOf(false) }
    val gezeigt = if (alle) n else minOf(n, GEZEIGT)
    Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.widthIn(max = 280.dp).fillMaxWidth()) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(2f)) {
                val strich = 24.dp.toPx()
                val durchmesser = size.width - strich
                val luecke = if (anteile.size > 1) 1f else 0f
                var winkel = 180f
                anteile.forEachIndexed { i, a ->
                    val bogen = a * 180f
                    val farbe = if (i < n) farben[i].let { c -> if (mitRegierung && !v.parteien[i].regierung) c.copy(alpha = 0.45f) else c } else rest
                    drawArc(
                        farbe, winkel + luecke / 2, (bogen - luecke).coerceAtLeast(0.3f), false, Offset(strich / 2, strich / 2),
                        Size(durchmesser, durchmesser), style = Stroke(strich),
                    )
                    winkel += bogen
                }
            }
            Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(v.gesamt.toString(), style = MaterialTheme.typography.headlineSmall, maxLines = 1, softWrap = false)
                Text(pt("sitzeEinheit"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    for (i in 0 until gezeigt) {
        val p = v.parteien[i]
        ParteiZeile(p.name.je(deutsch), p.sitze, farben[i], p.regierung) { onPartei(p.name.je(deutsch)) }
    }
    if (gezeigt == n && v.sonstige > 0) ParteiZeile(pt("sonstige"), v.sonstige, rest, false)
    stand?.let { Text(pt("wahlStand", tag(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
    // There has been an election since: the source's seats are then not yet updated
    neuere?.let { Text(app.tryfolio.i18n.Runde7dTexte.t("wahl.seitdem", tag(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
    if (n > GEZEIGT) WeitereZeile(alle, n - GEZEIGT) { alle = !alle }
}

private const val GEZEIGT = 6

// "n weitere" (n more) with expand arrow, expanded "Weniger" (less)
@Composable
private fun WeitereZeile(alle: Boolean, rest: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (alle) S.less else pt("weitere", rest.toString()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        AufklappPfeil(alle)
    }
}

@Composable
private fun ParteiZeile(name: String, sitze: Int, farbe: Color, regierung: Boolean, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(vertical = 3.dp)) {
        Box(Modifier.padding(top = 6.dp).size(10.dp).background(farbe, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (regierung) {
            Spacer(Modifier.width(8.dp))
            Text(pt("regierung"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 3.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(sitze.toString(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
    }
}

// ------------------------------------------------------------ Authorities

@Composable
internal fun LaenderBehoerden(state: AppState, land: GlobusLand) {
    val (d, l) = politikLand(land) ?: return
    if (l.behoerden.isEmpty()) return
    val deutsch = I18n.lang == Lang.DE
    var offen by rememberSaveable("politik-behoerden") { mutableStateOf(false) }
    var alleBoersen by rememberSaveable("politik-boersen") { mutableStateOf(false) }
    var info by rememberBlattOffen("LaenderPolitik:info#2")
    var grafik by remember { mutableStateOf(false) }
    // Info sheet for an authority (Wikipedia, website, association), as in the graphic
    var infoBlatt by remember { mutableStateOf<OrgGrafik.Ziel.Info?>(null) }
    QuelleMelden(d, behoerden = true)
    // Central bank policy rate from the BIS data (policy rate section), without a fetch of its own
    var zins by remember { mutableStateOf(LeitzinsLader.gespeichert()) }
    LaunchedEffect(Unit) { if (zins == null) zins = LeitzinsLader.laden() }
    val satz = remember(zins, land) { zins?.let { z -> Leitzins.fuer(z, land.a2)?.let { Leitzins.kern(it) }?.satz } }

    val kern = remember(l, deutsch) { LaenderPolitik.kernBehoerden(l, deutsch) { k, w -> PolitikTexte.text(deutsch, k, w) } }
    HistorieKopf(pt("behoerden.titel"), offen, onGrafik = { grafik = true }) { offen = !offen }
    KernZeileText(kern) { info = true }
    if (offen) {
        val oeffne: (OrgGrafik.Ziel.Info) -> Unit = { z -> infoBlatt = z }
        OrgBaum {
            OrgEbene { OrgKasten(pt("regierung"), l.chef?.name?.je(deutsch), hervor = true) }
            val gruppen = listOf(
                "gr.exekutive" to listOf(Art.FINANZMINISTERIUM, Art.WIRTSCHAFTSMINISTERIUM, Art.STEUER, Art.STATISTIK, Art.WETTBEWERB),
                "gr.markt" to listOf(Art.FINANZAUFSICHT, Art.WERTPAPIERAUFSICHT, Art.BOERSE),
                "gr.unabhaengig" to listOf(Art.ZENTRALBANK, Art.RECHNUNGSHOF),
            )
            for ((titel, arten) in gruppen) {
                val liste = l.behoerden.filter { it.art in arten }.sortedBy { arten.indexOf(it.art) }
                if (liste.isEmpty()) continue
                OrgGruppe(pt(titel))
                // Several exchanges: the first two are shown, the rest behind "n weitere"
                var boersen = 0
                for (b in liste) {
                    if (b.art == Art.BOERSE && ++boersen > BOERSEN_OFFEN && !alleBoersen) continue
                    OrgEbene { BehoerdeKasten(b, deutsch, satz, land, oeffne) }
                }
                val zahlBoersen = liste.count { it.art == Art.BOERSE }
                if (zahlBoersen > BOERSEN_OFFEN) OrgEbene { WeitereZeile(alleBoersen, zahlBoersen - BOERSEN_OFFEN) { alleBoersen = !alleBoersen } }
            }
        }
    }
    if (info) MarktInfoBlatt(pt("behoerden.titel"), pt("info.behoerden", standMarke(d.stand))) { info = false }
    if (grafik) LaenderBehoerdenGrafik(state, land, l, satz, { grafik = false }, d)
    infoBlatt?.let { z -> OrgInfoBlatt(state, z) { infoBlatt = null } }
}

private const val BOERSEN_OFFEN = 2

@Composable
private fun BehoerdeKasten(b: LaenderPolitik.Behoerde, deutsch: Boolean, leitzins: Double?, land: GlobusLand, oeffne: (OrgGrafik.Ziel.Info) -> Unit) {
    val name = b.name.je(deutsch)
    val englisch = b.name.en.takeIf { deutsch && it.isNotBlank() && it != name }
    val landessprache = b.landessprache?.takeIf { it != name && it != b.name.en && it != b.name.de }
    val unter = listOfNotNull(pt("art.${b.art.kuerzel}"), b.kuerzel?.takeIf { it != name }, landessprache, englisch).joinToString(PUNKT)
    OrgKasten(name, unter, onClick = { oeffne(OrgGrafik.Ziel.Info(name, OrgGrafik.InfoArt.INSTITUTION, land.de, land.en, url = b.url, unter = unter, verband = verbandFuer(b.art), landA2 = land.a2)) }) {
        b.leitung?.let { Text(pt("leitung", it.je(deutsch)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
        if (b.art == Art.ZENTRALBANK) {
            leitzins?.let { Text(pt("leitzins", Fmt.pct(it, 2)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
            b.unabhaengig?.let { Text(if (it) pt("unabhaengig") else pt("abhaengig"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
        }
        b.url?.let { u -> Text(u.removePrefix("https://").removePrefix("www.").trimEnd('/'), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link, modifier = Modifier.padding(top = 2.dp)) }
    }
}

// ------------------------------------------------------------ Building blocks of the org chart (look as StrukturKarte)

// Core line below a section's header: a tap opens the explanation
@Composable
private fun KernZeileText(teile: List<String>, onClick: () -> Unit) {
    if (teile.isEmpty()) return
    PunktZeile(
        teile, Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
    )
}

// Vertical line on the left; the levels hang on it with a short stroke
@Composable
private fun OrgBaum(inhalt: @Composable ColumnScope.() -> Unit) {
    val linie = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    Box(
        Modifier.fillMaxWidth().padding(top = 8.dp).drawBehind {
            val x = 30.dp.toPx()
            drawLine(linie, Offset(x, 6.dp.toPx()), Offset(x, size.height - 6.dp.toPx()), 1.5.dp.toPx())
        },
    ) { Column(Modifier.fillMaxWidth(), content = inhalt) }
}

@Composable
private fun OrgEbene(inhalt: @Composable () -> Unit) {
    val linie = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    Row(
        Modifier.fillMaxWidth().drawBehind {
            val y = size.height / 2
            drawLine(linie, Offset(30.dp.toPx(), y), Offset(44.dp.toPx(), y), 1.5.dp.toPx())
        }.padding(start = 46.dp, end = 20.dp, top = 3.dp, bottom = 3.dp),
    ) { inhalt() }
}

// Group name on the line, without a box of its own
@Composable
private fun OrgGruppe(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = 46.dp, end = 20.dp, top = 10.dp, bottom = 2.dp),
    )
}

// Box: name wraps, below it a line with type and additions; whatever else is in it comes via inhalt
@Composable
private fun OrgKasten(
    titel: String, unter: String?, hervor: Boolean = false, onClick: (() -> Unit)? = null, inhalt: @Composable ColumnScope.() -> Unit = {},
) {
    val flaeche = if (hervor) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer
    val form = RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxWidth().clip(form).background(flaeche).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)), form)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Top,
    ) {
        Text(titel, style = if (hervor) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
        if (!unter.isNullOrBlank()) PunktText(unter)
        inhalt()
    }
}
