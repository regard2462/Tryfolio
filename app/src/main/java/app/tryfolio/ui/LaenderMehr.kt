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

// Text eines Werts ohne Jahr; das Jahr steht in der Zusatzzeile der Kachel.
private fun wertText(z: LaenderZusatz.Zeile): String {
    val k = z.kennzahl
    val v = z.wert
    return when (k.einheit) {
        Einheit.PROZENT -> if (k.vorzeichen && v < 0) Fmt.signedPct(v, 1) else Fmt.pct(v, 1)
        Einheit.JAHRE -> S.lbJahreKurz(Fmt.num(v, 1))
        Einheit.ZAHL -> Fmt.num(v, 2)
        Einheit.TONNEN -> Fmt.num(v, 1) + " t"
    }
}

// Abschnitt Land: Landesdaten (Wikidata) und Steckbrief (Flaeche, Zeitzonen, Amtssprachen) als Felder.
@Composable
internal fun LaenderSteckbrief(state: AppState, land: GlobusLand, g: LaenderGeladen) {
    val deutsch = I18n.locale.language == "de"
    val daten = remember(land.a2, S) { state.globusLandesdaten(land.a2) }?.second
    var info by remember(land) { mutableStateOf<Pair<String, String>?>(null) }
    val steck = g.mehr?.steck
    // [Politik je Land 0.80] Staatsform und Amtsinhaber stehen im Abschnitt Politisches System, sobald es fuer das Land da ist
    var politik by remember { mutableStateOf(PolitikLader.gespeichert()) }
    LaunchedEffect(Unit) { if (politik == null) politik = PolitikLader.laden() }
    val imPolitikAbschnitt = politik?.let { LaenderPolitik.fuer(it, land) }?.let { systemSichtbar(it, daten) } == true
    val felder = ArrayList<FeldDaten>()
    if (daten != null) {
        daten.hauptstadt?.let { felder += FeldDaten(S.globusHauptstadt, it) }
        daten.waehrung?.let { felder += FeldDaten(S.globusWaehrung, app.tryfolio.engine.WaehrungsNamen.anzeige(land.a2, it, deutsch) ?: it) }
        if (!imPolitikAbschnitt) daten.form?.let { f -> val t = S.globusRegierungsform; felder += FeldDaten(t, S.globusFormName(f, daten.bundesstaat), onClick = { info = t to S.globusInfoRegierungsform }) }
    }
    val flaeche = steck?.flaeche?.takeIf { it > 0 }
    // Solange der Steckbrief laedt, stehen die drei Felder (Flaeche, Zeitzonen, Amtssprachen) als Platzhalter da; sonst springt der Inhalt darunter
    val ladePlatz = !g.teilFertig
    if (ladePlatz) {
        felder += FeldDaten(S.globusMehrFlaeche, "…")
        felder += FeldDaten(S.globusMehrZeitzone(1), "…")
        felder += FeldDaten(S.globusMehrSprachen(2), "…")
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
    // [Ruckeln] Zeitzonen und Sommerzeit nur neu rechnen, wenn sich der Steckbrief aendert
    val versaetze = remember(steck) { steck?.let { LaenderZusatz.versaetze(it.zonen, System.currentTimeMillis()) }.orEmpty() }
    if (versaetze.isNotEmpty()) {
        val text = if (versaetze.size <= 3) versaetze.joinToString(", ") { LaenderZusatz.utcText(it) }
        else LaenderZusatz.utcText(versaetze.first()) + " " + S.globusMehrBis + " " + LaenderZusatz.utcText(versaetze.last())
        val titel = S.globusMehrZeitzone(versaetze.size)
        felder += FeldDaten(titel, text, onClick = { info = titel to S.globusMehrZeitzoneInfo })
    }
    val sprachen = steck?.sprachen.orEmpty()
    if (sprachen.isNotEmpty() && steck != null) {
        val namen = sprachen.joinToString(", ") { if (deutsch) it.second else it.first } + if (steck.weitere > 0) " " + S.globusMehrWeitere(steck.weitere) else ""
        val titel = S.globusMehrSprachen(sprachen.size + steck.weitere)
        felder += FeldDaten(titel, namen, onClick = { info = titel to S.globusMehrSprachenInfo })
    }
    if (daten != null && daten.mitglieder.isNotEmpty()) {
        val t = S.globusMitgliedschaften
        felder += FeldDaten(t, daten.mitglieder.joinToString(", ") { S.globusOrgName(it) }, onClick = { info = t to S.globusInfoMitgliedschaften })
    }
    if (felder.isEmpty()) return
    LaenderAbschnitt(S.globusLandTitel, "land") {
        FeldRaster(felder)
        QuellenLeiste(listOf(LaenderQuellen.wikidata()))
    }
    info?.let { (t, x) -> MarktInfoBlatt(t, x) { info = null } }
}

// Abschnitt Handel: Exportgueter und Abnehmer als Balken (UN Comtrade, vom Geraet geholt). Die Balken zeigen
// den Anteil im Massstab 0 bis 100 %.
@Composable
internal fun LaenderHandel(land: GlobusLand, g: LaenderGeladen) {
    val deutsch = I18n.locale.language == "de"
    val d = g.mehr ?: return
    val h = g.handel ?: return
    var info by remember(land) { mutableStateOf<Pair<String, String>?>(null) }
    val partner = h.partner.mapNotNull { (a3, p) -> d.karte?.nachA3(a3)?.let { it.name(deutsch) to p } }
    if (h.gueter.isEmpty() && partner.isEmpty()) return
    val spiegel = if (h.spiegel) " " + HandelSpiegelTexte.hinweis() else ""
    LaenderAbschnitt(S.globusMehrHandel, "handel") {
        if (h.wert > 0) {
            val titel = S.globusMehrExporte(h.jahr)
            LbZeile(titel, Fmt.dollarKompakt(h.wert)) { info = titel to S.globusMehrExporteInfo }
        }
        if (h.gueter.isNotEmpty()) {
            LbUnterkopf(S.globusMehrGueter)
            BalkenListe(h.gueter.mapIndexed { i, (gr, p) ->
                val titel = S.globusMehrGruppe(gr)
                BalkenZeile(titel, Blattaufbau.balkenAnteil(p / 10.0), Fmt.pct(p / 10.0, 1), AnteilsFarben.folge(i)) { info = titel to S.globusMehrGruppeInfo(gr, h.jahr) + spiegel }
            })
        }
        if (partner.isNotEmpty()) {
            LbUnterkopf(S.globusMehrPartner)
            BalkenListe(partner.mapIndexed { i, (name, p) ->
                BalkenZeile(name, Blattaufbau.balkenAnteil(p / 10.0), Fmt.pct(p / 10.0, 1), AnteilsFarben.folge(i)) { info = name to S.globusMehrPartnerInfo(name, h.jahr) + spiegel }
            })
        }
        if (h.spiegel) LbHinweis(HandelSpiegelTexte.hinweis())
        QuellenLeiste(listOf(LaenderQuellen.comtrade()))
    }
    info?.let { (titel, text) -> MarktInfoBlatt(titel, text) { info = null } }
}

// Abschnitte Gesellschaft, Staat, Energie und Klima als Kacheln, dazu Feiertage (aufklappbar) und Schlagzeilen.
@Composable
internal fun LaenderMehr(land: GlobusLand, g: LaenderGeladen) {
    val deutsch = I18n.locale.language == "de"
    var info by remember(land) { mutableStateOf<Pair<String, String>?>(null) }
    var artikel by remember(land) { mutableStateOf<MarketApi.NewsItem?>(null) }
    val jahr = remember { java.time.LocalDate.now().year }
    if (!g.teilFertig) {
        // Hoehe der spaeteren Kacheln wird freigehalten, damit der Inhalt darunter nicht springt
        Box(Modifier.fillMaxWidth().heightIn(min = 320.dp)) {
            Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
        }
        return
    }
    val d = g.mehr ?: return
    val steck = d.steck
    // [0.90] Teilergebnisse stehen sofort da; eine langsame oder ausgefallene Quelle ist gekennzeichnet
    when (g.ladeStand()) {
        app.tryfolio.engine.LaenderLaden090.Stand.LANGSAM ->
            LbHinweis(app.tryfolio.i18n.Fassung090RestTexte.t("lb.langsam", g.wbOffen.toString(), g.wbGesamt.toString()))
        app.tryfolio.engine.LaenderLaden090.Stand.AUSGEFALLEN ->
            LbHinweis(app.tryfolio.i18n.Fassung090RestTexte.t("lb.ausgefallen", g.wbAus.toString(), g.wbGesamt.toString()))
        else -> {}
    }
    fun zeilen(gr: Gruppe) = LaenderZusatz.zeilen(gr, land.a3, d.reihen, steck?.medianalter, jahr)
    fun kachel(z: LaenderZusatz.Zeile): KachelDaten {
        val titel = S.globusMehrLabel(z.kennzahl)
        // Bezug und Jahr stehen an jeder Zahl ("des BIP · 2023")
        val einheit = app.tryfolio.i18n.Runde7dTexte.t("einheit." + z.kennzahl.name).ifEmpty { null }
        val zusatz = listOfNotNull(einheit, z.jahr.takeIf { it > 0 }?.toString()).joinToString(PUNKT).ifEmpty { null }
        // [0.83] Militaerausgaben: Die Weltbank gibt die SIPRI-Zahl unter den SIPRI-Bedingungen weiter, der Hinweis steht beim Tipp auf die Zahl
        val sipri = if (z.kennzahl == LaenderZusatz.Kennzahl.MILITAER) "\n\n" + app.tryfolio.i18n.Laender083Texte.t("sipri.hinweis") else ""
        return KachelDaten(titel, wertText(z), zusatz) { info = titel to (S.globusMehrInfo(z.kennzahl) + sipri) }
    }
    val wb = LaenderQuellen.weltbank(land.a2)

    val gesellschaft = remember(d, land.a3, jahr) { zeilen(Gruppe.GESELLSCHAFT) }
    if (gesellschaft.isNotEmpty()) LaenderAbschnitt(S.globusMehrGesellschaft, "gesellschaft") {
        KachelRaster(gesellschaft.map(::kachel), 2)
        QuellenLeiste(listOfNotNull(wb, LaenderQuellen.unWpp().takeIf { gesellschaft.any { it.kennzahl == LaenderZusatz.Kennzahl.MEDIANALTER } }))
    }
    val staat = remember(d, land.a3, jahr) { zeilen(Gruppe.STAAT) }
    if (staat.isNotEmpty()) LaenderAbschnitt(S.globusMehrStaat, "staat") {
        KachelRaster(staat.map(::kachel), 2)
        QuellenLeiste(listOfNotNull(wb, LaenderQuellen.sipri().takeIf { staat.any { it.kennzahl == LaenderZusatz.Kennzahl.MILITAER } }))
    }
    val energie = remember(d, land.a3, jahr) { zeilen(Gruppe.ENERGIE) }
    if (energie.isNotEmpty()) LaenderAbschnitt(S.globusMehrEnergie, "energie") {
        val erneuerbar = energie.firstOrNull { it.kennzahl == LaenderZusatz.Kennzahl.ERNEUERBAR }
        if (erneuerbar != null && erneuerbar.wert in 0.0..100.0) {
            val titel = S.globusMehrLabel(erneuerbar.kennzahl)
            RingDiagramm(
                listOf(
                    RingTeil(titel, erneuerbar.wert, Kategorie.farbe(3), Fmt.pct(erneuerbar.wert, 1)) { info = titel to S.globusMehrInfo(erneuerbar.kennzahl) },
                    RingTeil(S.lbUebrige, 100.0 - erneuerbar.wert, MaterialTheme.colorScheme.outlineVariant, Fmt.pct(100.0 - erneuerbar.wert, 1)),
                ),
                mitte = Fmt.pct(erneuerbar.wert, 0),
            )
        }
        KachelRaster(energie.filter { it !== erneuerbar }.map(::kachel), 2)
        QuellenLeiste(listOf(wb))
    }

    // Feiertage
    if (d.feiertage.isNotEmpty()) LaenderAbschnitt(S.globusMehrFeiertage, "feiertage", startOffen = false) {
        for (f in d.feiertage) {
            val titel = LaenderZusatz.feiertagName(f, land.a2, deutsch)
            val ts = f.datum.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            LbZeile(titel, Fmt.date(ts)) { info = titel to S.globusMehrFeiertagInfo }
        }
        if (d.feiertage.any { it.amtlich }) LbHinweis(app.tryfolio.i18n.Laender090BTexte.t("feiertage.amtlich." + land.a2))
        else if (d.feiertage.any { it.fest }) LbHinweis(app.tryfolio.i18n.Laender090BTexte.t("feiertage.fest"))
        else QuellenLeiste(listOf(LaenderQuellen.nager()))
    }

    // Ohne Zustimmung zu Google News (oder bei abgeschalteter Quelle) steht der Hinweis mit Schalter statt der Leere (0.89)
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahl.size
    if (d.meldungen.isEmpty() && app.tryfolio.engine.QuelleLeer.googleNewsAus()) LaenderAbschnitt(S.globusMehrSchlagzeilen, "schlagzeilen") {
        GoogleNewsAusHinweis(null, Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
    }

    // Schlagzeilen: antippen oeffnet den Artikel wie in den News
    if (d.meldungen.isNotEmpty()) LaenderAbschnitt(S.globusMehrSchlagzeilen, "schlagzeilen") {
        d.meldungen.forEachIndexed { i, m ->
            if (i > 0) Trennlinie()
            MeldungsZeile(
                m.titel, m.quelle, m.zeit.takeIf { it > 0 }?.let { Fmt.relative(it) }.orEmpty(),
                { artikel = MarketApi.NewsItem(title = m.titel, link = m.link, published = m.zeit, source = m.quelle) },
                innen = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            )
        }
        QuellenLeiste(listOf(LaenderQuellen.news()))
    }

    info?.let { (titel, text) -> MarktInfoBlatt(titel, text) { info = null } }
    artikel?.let { NewsSheet(it, onDismiss = { artikel = null }) }
}
