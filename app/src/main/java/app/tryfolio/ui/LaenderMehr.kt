package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.AppState
import app.tryfolio.engine.Blattaufbau
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.LaenderPolitik
import app.tryfolio.engine.LaenderZusatz
import app.tryfolio.engine.LaenderZusatz.Einheit
import app.tryfolio.engine.LaenderZusatz.Gruppe
import app.tryfolio.i18n.HandelSpiegelTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi

// Text of a value without a year; the year is in the tile's extra line.
private fun economicValueText(z: LaenderZusatz.Zeile): String {
    val k = z.kennzahl
    val v = z.wert
    return when (k.einheit) {
        Einheit.PROZENT -> if (k.vorzeichen && v < 0) Fmt.signedPct(v, 1) else Fmt.pct(v, 1)
        Einheit.JAHRE -> S.lbYearsShort(Fmt.num(v, 1))
        Einheit.ZAHL -> Fmt.num(v, 2)
        Einheit.TONNEN -> Fmt.num(v, 1) + " t"
    }
}

// Country section: country data (Wikidata) and fact sheet (area, time zones, official languages) as fields.
@Composable
internal fun CountryProfile(state: AppState, land: GlobusLand, g: LaenderGeladen) {
    val deutsch = I18n.locale.language == "de"
    val daten = remember(land.a2, S) { state.globeCountryData(land.a2) }?.second
    var info by remember(land) { mutableStateOf<Pair<String, String>?>(null) }
    val steck = g.mehr?.steck
    // [Politics per country 0.80] Form of government and office holders are in the political system section as soon as it exists for the country
    var politik by remember { mutableStateOf(PolitikLader.storedValue()) }
    LaunchedEffect(Unit) { if (politik == null) politik = PolitikLader.loadFrom() }
    val imPolitikAbschnitt = politik?.let { LaenderPolitik.forItem(it, land) }?.let { isSystemVisible(it, daten) } == true
    val felder = ArrayList<FeldDaten>()
    if (daten != null) {
        daten.hauptstadt?.let { felder += FeldDaten(S.globusHauptstadt, it) }
        daten.waehrung?.let { felder += FeldDaten(S.globusWaehrung, app.tryfolio.engine.WaehrungsNamen.displayOf(land.a2, it, deutsch) ?: it) }
        if (!imPolitikAbschnitt) daten.form?.let { f -> val t = S.globusRegierungsform; felder += FeldDaten(t, S.globusFormName(f, daten.bundesstaat), onClick = { info = t to S.globusInfoRegierungsform }) }
    }
    val flaeche = steck?.flaeche?.takeIf { it > 0 }
    // While the fact sheet is loading, the three fields (area, time zones, official languages) are placeholders; otherwise the content below jumps
    val ladePlatz = !g.teilFertig
    if (ladePlatz) {
        felder += FeldDaten(S.globusMehrFlaeche, "…")
        felder += FeldDaten(S.globusMoreTimeZone(1), "…")
        felder += FeldDaten(S.globusMoreLanguages(2), "…")
    }
    if (flaeche != null) felder += FeldDaten(S.globusMehrFlaeche, Fmt.num(flaeche, if (flaeche < 100) 1 else 0) + " km²", onClick = { info = S.globusMehrFlaeche to S.globusMehrFlaecheInfo })
    if (daten != null && !imPolitikAbschnitt) {
        if (daten.oberhaupt != null && daten.oberhaupt == daten.regierungschef) {
            val t = S.globusOberhauptChef
            felder += FeldDaten(t, daten.oberhaupt, onClick = { info = t to S.globusInfoOberhauptChef })
        } else {
            daten.oberhaupt?.let { w -> val t = S.globusOberhaupt; felder += FeldDaten(t, w, onClick = { info = t to S.globusInfoOberhaupt }) }
            daten.regierungschef?.let { w -> val t = S.globusRegierungschef; felder += FeldDaten(t, w, onClick = { info = t to S.globusInfoRegierungschef }) }
        }
    }
    // [Jank] Recompute time zones and daylight saving time only when the fact sheet changes
    val versaetze = remember(steck) { steck?.let { LaenderZusatz.zoneOffsets(it.zonen, System.currentTimeMillis()) }.orEmpty() }
    if (versaetze.isNotEmpty()) {
        val text = if (versaetze.size <= 3) versaetze.joinToString(", ") { LaenderZusatz.utcText(it) }
        else LaenderZusatz.utcText(versaetze.first()) + " " + S.globusMehrBis + " " + LaenderZusatz.utcText(versaetze.last())
        val titel = S.globusMoreTimeZone(versaetze.size)
        felder += FeldDaten(titel, text, onClick = { info = titel to S.globusMehrZeitzoneInfo })
    }
    val sprachen = steck?.sprachen.orEmpty()
    if (sprachen.isNotEmpty() && steck != null) {
        val namen = sprachen.joinToString(", ") { if (deutsch) it.second else it.first } + if (steck.weitere > 0) " " + S.globusMoreOthers(steck.weitere) else ""
        val titel = S.globusMoreLanguages(sprachen.size + steck.weitere)
        felder += FeldDaten(titel, namen, onClick = { info = titel to S.globusMehrSprachenInfo })
    }
    if (daten != null && daten.mitglieder.isNotEmpty()) {
        val t = S.globusMitgliedschaften
        felder += FeldDaten(t, daten.mitglieder.joinToString(", ") { S.globusOrganizationName(it) }, onClick = { info = t to S.globusInfoMitgliedschaften })
    }
    if (felder.isEmpty()) return
    CountrySection(S.globusLandTitel, "land") {
        FieldGrid(felder)
        SourceBar(listOf(LaenderQuellen.wikidata()))
    }
    info?.let { (t, x) -> MarketInfoSheet(t, x) { info = null } }
}

// Trade section: export goods and buyers as bars (UN Comtrade, fetched by the device). The bars show
// the share on a scale of 0 to 100 %.
@Composable
internal fun CountryTrade(land: GlobusLand, g: LaenderGeladen) {
    val deutsch = I18n.locale.language == "de"
    val d = g.mehr ?: return
    val h = g.handel ?: return
    var info by remember(land) { mutableStateOf<Pair<String, String>?>(null) }
    val partner = h.partner.mapNotNull { (a3, p) -> d.karte?.landByA3(a3)?.let { it.name(deutsch) to p } }
    if (h.gueter.isEmpty() && partner.isEmpty()) return
    val spiegel = if (h.spiegel) " " + HandelSpiegelTexte.noteFor() else ""
    CountrySection(S.globusMehrHandel, "handel") {
        if (h.wert > 0) {
            val titel = S.globusMoreExports(h.jahr)
            LbRow(titel, Fmt.compactDollar(h.wert)) { info = titel to S.globusMehrExporteInfo }
        }
        if (h.gueter.isNotEmpty()) {
            LbSubHeader(S.globusMehrGueter)
            BalkenListe(h.gueter.mapIndexed { i, (gr, p) ->
                val titel = S.globusMoreGroup(gr)
                BalkenZeile(titel, Blattaufbau.barFraction(p / 10.0), Fmt.pct(p / 10.0, 1), AnteilsFarben.sequenceOf(i)) { info = titel to S.globusMoreGroupInfo(gr, h.jahr) + spiegel }
            })
        }
        if (partner.isNotEmpty()) {
            LbSubHeader(S.globusMehrPartner)
            BalkenListe(partner.mapIndexed { i, (name, p) ->
                BalkenZeile(name, Blattaufbau.barFraction(p / 10.0), Fmt.pct(p / 10.0, 1), AnteilsFarben.sequenceOf(i)) { info = name to S.globusMorePartnerInfo(name, h.jahr) + spiegel }
            })
        }
        if (h.spiegel) LbNote(HandelSpiegelTexte.noteFor())
        SourceBar(listOf(LaenderQuellen.comtrade()))
    }
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
}

// Sections society, state, energy and climate as tiles, plus holidays (expandable) and headlines.
@Composable
internal fun CountryMore(land: GlobusLand, g: LaenderGeladen) {
    val deutsch = I18n.locale.language == "de"
    var info by remember(land) { mutableStateOf<Pair<String, String>?>(null) }
    var artikel by remember(land) { mutableStateOf<MarketApi.NewsItem?>(null) }
    val jahr = remember { java.time.LocalDate.now().year }
    if (!g.teilFertig) {
        // Height of the later tiles is reserved, so the content below does not jump
        Box(Modifier.fillMaxWidth().heightIn(min = 320.dp)) {
            Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
        }
        return
    }
    val d = g.mehr ?: return
    val steck = d.steck
    // [0.90] Partial results are shown immediately; a slow or failed source is marked
    when (g.countryLoadState()) {
        app.tryfolio.engine.LaenderLaden090.Stand.LANGSAM ->
            LbNote(app.tryfolio.i18n.Fassung090RestTexte.t("lb.langsam", g.wbOffen.toString(), g.wbGesamt.toString()))
        app.tryfolio.engine.LaenderLaden090.Stand.AUSGEFALLEN ->
            LbNote(app.tryfolio.i18n.Fassung090RestTexte.t("lb.ausgefallen", g.wbAus.toString(), g.wbGesamt.toString()))
        else -> {}
    }
    fun linesFor(gr: Gruppe) = LaenderZusatz.linesFor(gr, land.a3, d.reihen, steck?.medianalter, jahr)
    fun tileFor(z: LaenderZusatz.Zeile): KachelDaten {
        val titel = S.globusMoreLabel(z.kennzahl)
        // Basis and year are on every number ("des BIP · 2023", of GDP)
        val einheit = app.tryfolio.i18n.Runde7dTexte.t("einheit." + z.kennzahl.name).ifEmpty { null }
        val zusatz = listOfNotNull(einheit, z.jahr.takeIf { it > 0 }?.toString()).joinToString(PUNKT).ifEmpty { null }
        // [0.83] Military spending: the World Bank passes on the SIPRI figure under the SIPRI terms, the note appears on tapping the number
        val sipri = if (z.kennzahl == LaenderZusatz.Kennzahl.MILITAER) "\n\n" + app.tryfolio.i18n.Laender083Texte.t("sipri.hinweis") else ""
        return KachelDaten(titel, economicValueText(z), zusatz) { info = titel to (S.globusMoreInfo(z.kennzahl) + sipri) }
    }
    val wb = LaenderQuellen.worldBankSeries(land.a2)

    val gesellschaft = remember(d, land.a3, jahr) { linesFor(Gruppe.GESELLSCHAFT) }
    if (gesellschaft.isNotEmpty()) CountrySection(S.globusMehrGesellschaft, "gesellschaft") {
        TileGrid(gesellschaft.map(::tileFor), 2)
        SourceBar(listOfNotNull(wb, LaenderQuellen.unWpp().takeIf { gesellschaft.any { it.kennzahl == LaenderZusatz.Kennzahl.MEDIANALTER } }))
    }
    val staat = remember(d, land.a3, jahr) { linesFor(Gruppe.STAAT) }
    if (staat.isNotEmpty()) CountrySection(S.globusMehrStaat, "staat") {
        TileGrid(staat.map(::tileFor), 2)
        SourceBar(listOfNotNull(wb, LaenderQuellen.sipri().takeIf { staat.any { it.kennzahl == LaenderZusatz.Kennzahl.MILITAER } }))
    }
    val energie = remember(d, land.a3, jahr) { linesFor(Gruppe.ENERGIE) }
    if (energie.isNotEmpty()) CountrySection(S.globusMehrEnergie, "energie") {
        val erneuerbar = energie.firstOrNull { it.kennzahl == LaenderZusatz.Kennzahl.ERNEUERBAR }
        if (erneuerbar != null && erneuerbar.wert in 0.0..100.0) {
            val titel = S.globusMoreLabel(erneuerbar.kennzahl)
            RingChart(
                listOf(
                    RingTeil(titel, erneuerbar.wert, Kategorie.colorFor(3), Fmt.pct(erneuerbar.wert, 1)) { info = titel to S.globusMoreInfo(erneuerbar.kennzahl) },
                    RingTeil(S.lbUebrige, 100.0 - erneuerbar.wert, MaterialTheme.colorScheme.outlineVariant, Fmt.pct(100.0 - erneuerbar.wert, 1)),
                ),
                mitte = Fmt.pct(erneuerbar.wert, 0),
            )
        }
        TileGrid(energie.filter { it !== erneuerbar }.map(::tileFor), 2)
        SourceBar(listOf(wb))
    }

    // Holidays
    if (d.feiertage.isNotEmpty()) CountrySection(S.globusMehrFeiertage, "feiertage", startOffen = false) {
        for (f in d.feiertage) {
            val titel = LaenderZusatz.holidayName(f, land.a2, deutsch)
            val ts = f.datum.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            LbRow(titel, Fmt.date(ts)) { info = titel to S.globusMehrFeiertagInfo }
        }
        if (d.feiertage.any { it.amtlich }) LbNote(app.tryfolio.i18n.Laender090BTexte.t("feiertage.amtlich." + land.a2))
        else if (d.feiertage.any { it.fest }) LbNote(app.tryfolio.i18n.Laender090BTexte.t("feiertage.fest"))
        else SourceBar(listOf(LaenderQuellen.nager()))
    }

    // Without consent to Google News (or with the source switched off) the note with a switch is shown instead of emptiness (0.89)
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahl.size
    if (d.meldungen.isEmpty() && app.tryfolio.engine.QuelleLeer.isGoogleNewsOff()) CountrySection(S.globusMehrSchlagzeilen, "schlagzeilen") {
        GoogleNewsOffNote(null, Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
    }

    // Headlines: tapping opens the article as in the news
    if (d.meldungen.isNotEmpty()) CountrySection(S.globusMehrSchlagzeilen, "schlagzeilen") {
        d.meldungen.forEachIndexed { i, m ->
            if (i > 0) SeparatorLine()
            NewsItemRow(
                m.titel, m.quelle, m.zeit.takeIf { it > 0 }?.let { Fmt.relative(it) }.orEmpty(),
                { artikel = MarketApi.NewsItem(title = m.titel, link = m.link, published = m.zeit, source = m.quelle) },
                innen = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            )
        }
        SourceBar(listOf(LaenderQuellen.news()))
    }

    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
    artikel?.let { NewsSheet(it, onDismiss = { artikel = null }) }
}
