package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.Institutionen
import app.tryfolio.engine.LaenderBoersen
import app.tryfolio.engine.LaenderBoersen.Stufe
import app.tryfolio.engine.LaenderParteien
import app.tryfolio.i18n.I18n

// [Exchange and institutions 0.81] Two sections in the country sheet. "Boerse und Institutionen": market class, exchange system
// (main exchange, hours, settlement, supervision, short selling, access for foreigners) and independence as scales (rule of law,
// freedom from corruption, liberal democracy, freedom of expression, central bank) with a mark of the middle of all countries; plus the
// institutions the country is a member of. "Regierung und Agenda": governing parties with position on economic issues
// from expert surveys, opposition expandable. Data: engine/LaenderBoersen.kt (boersen.json, parteien.json).

private const val WIKI_REGIERUNG = "https://en.wikipedia.org/wiki/List_of_ruling_political_parties_by_country"

private fun Stufe.colorFor(signal: Signal): Color = when (this) {
    Stufe.HOCH -> signal.up
    Stufe.MITTEL -> Kategorie.ocker
    Stufe.NIEDRIG -> signal.down
}

@Composable
private fun ReportCountrySources(vararg quellen: QuelleLink) {
    val sammler = LocalQuellenSammler.current ?: return
    SideEffect { for (q in quellen) if (sammler.none { it.name == q.name }) sammler.add(q) }
}

@Composable
internal fun CountryExchangeInstitutions(land: GlobusLand) {
    var datei by remember { mutableStateOf(BoersenLader.storedValue()) }
    LaunchedEffect(Unit) { if (datei == null) datei = BoersenLader.loadFrom() }
    var inst by remember { mutableStateOf(InstitutionenLader.storedValue()) }
    LaunchedEffect(Unit) { if (inst == null) inst = InstitutionenLader.loadFrom() }
    val d = datei ?: return
    val l = LaenderBoersen.forItem(d, land.a3) ?: return
    val deutsch = I18n.lang == Lang.DE
    val signal = LocalSignal.current
    var offen by rememberSaveable("boerse-offen") { mutableStateOf(false) }
    var teile by rememberSaveable("boerse-zb-teile") { mutableStateOf(false) }
    var info by rememberSheetOpen("LaenderBoersen:info#1")
    val kern = remember(l, deutsch) { LaenderBoersen.coreOf(l) { k, w -> InstitutionenTexte(deutsch, k, w) } }
    val mitten = remember(d) {
        listOf(
            LaenderBoersen.median(d) { x -> x.vdem?.rechtsstaat },
            LaenderBoersen.median(d) { x -> x.vdem?.let { v -> LaenderBoersen.corruptionFreeScore(v) } },
            LaenderBoersen.median(d) { x -> x.vdem?.demokratie },
            LaenderBoersen.median(d) { x -> x.vdem?.meinung },
            LaenderBoersen.median(d) { x -> x.zentralbank?.index },
        )
    }
    if (kern.isEmpty() && l.boerse == null && l.vdem == null && l.zentralbank == null && l.markt == null && l.klasseFtse == null) return
    if (l.vdem != null) ReportCountrySources(QuelleLink("V-Dem v16 (CC BY-SA 4.0)", "https://v-dem.net/"))
    // Sources of this country's fields (keys in the data); Wikipedia and World Bank with fixed name and licence, V-Dem is already at the top
    for (q in remember(d, l) { LaenderBoersen.sourcesFor(d, l).filter { it.schluessel != "vdem" } }) {
        val url = q.url
        if (url != null && requiredSource(q.name, url) != null) SourceBar(listOf(q.name to url)) else ReportCountrySources(QuelleLink(q.name, url))
    }

    CountryHistoryHeader(ix("boerse.titel"), offen) { offen = !offen }
    DotSeparatedRow(
        kern, Modifier.fillMaxWidth().clickable { info = true }.padding(horizontal = 20.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
    )
    if (offen) {
        if (l.klasse != null || l.klasseFtse != null || l.boerse != null || l.markt != null || l.ohneBoerse) {
            IntermediateHeading(ix("boerse.system"), oben = 4.dp)
            l.klasse?.let { k -> KeyValueRow(ix("boerse.klasse"), ix("klasse.$k")) }
            l.klasseFtse?.let { k -> KeyValueRow(ix("boerse.klasseFtse"), ix("klasse.ftse.$k")) }
            if (l.ohneBoerse) KeyValueRow(ix("boerse.haupt"), ix("kern.ohneBoerse"))
            l.boerse?.let { b ->
                KeyValueRow(ix("boerse.haupt"), b.name, hint = b.betreiber ?: if (b.regional) ix("boerse.regional") else null)
                if (b.zeiten != null) KeyValueRow(ix("boerse.zeiten"), b.zeiten + (b.zeitzone?.let { z -> " ($z)" } ?: ""))
                else b.zeitzone?.let { z -> KeyValueRow(ix("boerse.zeitzone"), z) }
                b.abwicklung?.let { a -> KeyValueRow(ix("boerse.abwicklung"), ix("boerse.abwicklungWert", a.toString())) }
                b.aufsicht?.let { a ->
                    val stufe = b.aufsichtStufe
                    val farbe = when (stufe) { 'u' -> signal.up; 't' -> Kategorie.ocker; 'g' -> signal.down; else -> null }
                    KeyValueRow(ix("boerse.aufsicht"), a, farbe, hint = stufe?.let { s -> ix("stufe.$s") })
                }
                b.leerverkauf?.let { t -> KeyValueRow(ix("boerse.leerverkauf"), t.je(deutsch)) }
                val zugang = b.zugangText?.je(deutsch) ?: b.zugang?.let { z -> ix("zugang.$z") }
                if (zugang != null) {
                    val farbe = when (b.zugang) { 'o' -> signal.up; 'b' -> Kategorie.ocker; 'k' -> signal.down; else -> null }
                    KeyValueRow(ix("boerse.zugang"), zugang, farbe)
                }
            }
            l.markt?.let { m ->
                m.boersenwert?.let { w -> KeyValueRow(ix("boerse.wert"), Fmt.pct(w, if (w < 10.0) 1 else 0), hint = m.boersenwertJahr.takeIf { it > 0 }?.toString()) }
                m.firmen?.let { n -> KeyValueRow(ix("boerse.firmen"), Fmt.num(n.toDouble(), 0), hint = m.firmenJahr.takeIf { it > 0 }?.toString()) }
            }
        }
        if (l.vdem != null || l.zentralbank != null) {
            IntermediateHeading(ix("boerse.unabhaengig"))
            l.vdem?.let { v ->
                val jahr = if (v.jahr > 0) " " + v.jahr else ""
                v.rechtsstaat?.let { w -> ScaleLine(ix("skala.rechtsstaat") + jahr, w, LaenderBoersen.levelOf(w).colorFor(signal), mitten[0]) }
                LaenderBoersen.corruptionFreeScore(v)?.let { w -> ScaleLine(ix("skala.korruption") + jahr, w, LaenderBoersen.levelOf(w).colorFor(signal), mitten[1]) }
                v.demokratie?.let { w -> ScaleLine(ix("skala.demokratie") + jahr, w, LaenderBoersen.levelOf(w).colorFor(signal), mitten[2]) }
                v.meinung?.let { w -> ScaleLine(ix("skala.meinung") + jahr, w, LaenderBoersen.levelOf(w).colorFor(signal), mitten[3]) }
            }
            l.zentralbank?.let { z ->
                val jahr = if (z.jahr > 0) " " + z.jahr else ""
                ScaleLine(ix("skala.zentralbank") + jahr, z.index, LaenderBoersen.centralBankLevel(z.index).colorFor(signal), mitten[4])
                if (z.teile.any { t -> t != null }) {
                    ExpandRow(ix("zb.teile"), "", teile) { teile = !teile }
                    if (teile) z.teile.forEachIndexed { i, t ->
                        if (t != null) ScaleLine(ix("zb.$i"), t, LaenderBoersen.centralBankLevel(t).colorFor(signal), null)
                    }
                }
            }
        }
        inst?.let { id ->
            val liste = Institutionen.cardsOfCountry(id, land.a3)
            if (liste.isNotEmpty()) {
                IntermediateHeading(ix("boerse.mitglied"))
                DotSeparatedText(
                    liste.joinToString(PUNKT) { k -> k.kurz }, Modifier.padding(horizontal = 20.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
    if (info) {
        val ks = d.klassenStand.ifEmpty { "2025" }
        val jahrV = l.vdem?.jahr?.takeIf { it > 0 }?.toString() ?: "2025"
        val jahrC = l.zentralbank?.jahr?.takeIf { it > 0 }?.toString() ?: "2017"
        val fs = d.ftseStand.ifEmpty { "2025" }
        MarketInfoSheet(ix("boerse.titel"), ix("boerse.info", jahrV, jahrC) + " " + ix("boerse.info2", ks, fs)) { info = false }
    }
}

// Scale from 0 to 1 as a bar with value and mark of the middle of all countries
@Composable
private fun ScaleLine(name: String, wert: Double, farbe: Color, mitte: Double?) {
    Box(Modifier.padding(horizontal = 20.dp)) {
        SituationBarRow(name, Fmt.num(wert, 2), wert, farbe, null, marke = mitte)
    }
}

private fun InstitutionenTexte(deutsch: Boolean, key: String, w: List<String>): String =
    app.tryfolio.i18n.InstitutionenTexte.text(deutsch, key, w)

// ------------------------------------------------------------ Government and agenda

@Composable
internal fun CountryGovernment(land: GlobusLand) {
    var datei by remember { mutableStateOf(ParteienLader.storedValue()) }
    LaunchedEffect(Unit) { if (datei == null) datei = ParteienLader.loadFrom() }
    val d = datei ?: return
    val l = LaenderParteien.forItem(d, land.a3) ?: return
    if (l.regierung.isEmpty()) return
    val deutsch = I18n.lang == Lang.DE
    var offen by rememberSaveable("regierung-offen") { mutableStateOf(false) }
    var oppOffen by rememberSaveable("regierung-opposition") { mutableStateOf(false) }
    var info by rememberSheetOpen("LaenderBoersen:info#2")
    val opposition = remember(l) {
        val reg = l.regierung.flatMap { r -> r.parteien }.toHashSet()
        l.positionen.filter { p -> p.name !in reg }
    }
    val kern = remember(l, deutsch) {
        val lagen = l.regierung.mapNotNull { r -> LaenderParteien.position(l, r)?.wirtschaft }
        listOfNotNull(
            ix("kern.regierung", l.regierung.joinToString(", ") { r -> allianceShortName(r.name, land.a3, deutsch) }),
            if (lagen.isEmpty()) null else ix("lage." + LaenderParteien.situationOf(lagen.average())),
        )
    }
    val quellen = remember(l) { l.positionen.map { p -> p.quelle }.toSet() }
    if ("c24" in quellen || "cla" in quellen) ReportCountrySources(QuelleLink("Chapel Hill Expert Survey", "https://www.chesdata.eu/"))
    if ("gps" in quellen) ReportCountrySources(QuelleLink("Global Party Survey 2019 (CC0)", "https://www.globalpartysurvey.org/"))
    // Governing parties: Wikipedia (CC BY-SA 4.0), article and licence in the SourcesAppendix
    SourceBar(listOf("Wikipedia" to WIKI_REGIERUNG))

    CountryHistoryHeader(ix("regierung.titel"), offen) { offen = !offen }
    DotSeparatedRow(
        kern, Modifier.fillMaxWidth().clickable { info = true }.padding(horizontal = 20.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
    )
    if (offen) {
        l.regierung.forEachIndexed { i, r -> PartyCard(partyName(r.name, land.a3, deutsch), LaenderParteien.position(l, r), deutsch, l.einpartei && i == 0) }
        if (opposition.isNotEmpty()) {
            ExpandRow(ix("regierung.opposition"), app.tryfolio.i18n.Runde7dTexte.t(if (opposition.size == 1) "opp.eine" else "opp.viele", opposition.size.toString()), oppOffen) { oppOffen = !oppOffen }
            if (oppOffen) for (p in opposition) PartyCard(partyName(p.name, land.a3, deutsch), p, deutsch, false)
        }
    }
    if (info) {
        MarketInfoSheet(ix("regierung.titel"), ix("regierung.info", dataAsOfText(d.regierungStand.ifEmpty { d.stand }), dataAsOfText(d.abruf.ifEmpty { d.stand }))) { info = false }
    }
}

// Core line: an alliance with many parties is shown in short ("NDA (BJP und 15 weitere)"), the whole list in the card below
private fun allianceShortName(name: String, a3: String, deutsch: Boolean): String {
    val m = Regex("^(.+?)\\s*\\((.+)\\)$").find(name) ?: return partyName(name, a3, deutsch)
    val teile = m.groupValues[2].split(", ")
    val kopf = if (deutsch && a3 == "IND" && m.groupValues[1] == "NDA") "Nationale Demokratische Allianz" else m.groupValues[1]
    return if (teile.size <= 3) partyName(name, a3, deutsch) else ix("kern.buendnis", kopf, teile.first(), (teile.size - 1).toString())
}

// German name of the party where known; otherwise the name from the source
private fun partyName(name: String, a3: String, deutsch: Boolean): String = if (deutsch) app.tryfolio.engine.NamenDe.germanPartyName(name, a3) ?: name else name

@Composable
private fun PartyCard(name: String, p: LaenderParteien.Position?, deutsch: Boolean, einpartei: Boolean) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            p?.wirtschaft?.let { w ->
                Text(ix("lage." + LaenderParteien.situationOf(w)), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false)
            }
        }
        if (p == null) {
            Text(ix(if (einpartei) "regierung.einpartei" else "regierung.keinePosition"), style = MaterialTheme.typography.bodySmall, color = grau)
        } else {
            val wirtschaft = p.wirtschaft
            if (wirtschaft != null) PositionScale(wirtschaft, ix("skala.staat"), ix("skala.markt"))
            else p.links?.let { w -> PositionScale(w, ix("skala.links"), ix("skala.rechts")) }
            val aussagen = remember(p) { LaenderParteien.statementsOf(p) }
            if (aussagen.isNotEmpty()) {
                DotSeparatedText(
                    aussagen.joinToString(PUNKT) { k -> ix("ag.$k") }, Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(ix("q." + p.quelle), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

// Scale from 0 to 10 with a dot at the party's position and the ends below it
@Composable
private fun PositionScale(wert: Double, links: String, rechts: String) {
    val bahn = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val punkt = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val r = 6.dp.toPx()
            val y = size.height / 2
            drawLine(bahn, Offset(r, y), Offset(size.width - r, y), 2.dp.toPx())
            val x = r + (size.width - 2 * r) * (wert / 10.0).coerceIn(0.0, 1.0).toFloat()
            drawCircle(punkt, r, Offset(x, y))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(links, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(app.tryfolio.i18n.Runde7dTexte.t("skala.wert", Fmt.num(wert, 1)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            Text(rechts, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
