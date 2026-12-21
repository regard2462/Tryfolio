package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.DamodaranFirmen

// [Long-term situation] Stock page: the stock's P/E against the P/E of the US industry (Damodaran). Collapsed the core statement with the distance
// in percent, expanded the history of the industry P/E since 2015 with the overall market and the stock's current P/E as a
// line. The data is bundled, there is no fetch. Without an industry assignment or without a positive P/E
// the component draws nothing.
@Composable
internal fun IndustryPeCard(industry: String, kgv: Double?, merker: SeitenMerker?, symbol: String = "", firmenName: String = "", onOpen: ((String) -> Unit)? = null, land: String = "") {
    val d = LangeLageDaten.damodaran.rememberFileData() ?: return
    if (kgv == null) return
    val b = remember(d, industry) { Damodaran.sectorOf(d, industry) } ?: return
    val aktuell = b.werte.lastOrNull() ?: return
    val v = remember(kgv, aktuell) { Damodaran.comparisonOf(kgv, aktuell) } ?: return
    val offen = companySectionOpenState(merker, "branche-kgv")
    val ohne = Damodaran.noVerdictReason(aktuell, land)
    val jahr = d.jahre.last()
    val richtung = when (v.lage) {
        Damodaran.Lage.VERGLEICHBAR -> 0.0
        Damodaran.Lage.TEURER -> 1.0
        Damodaran.Lage.GUENSTIGER -> -1.0
    }
    val abstand = Fmt.pct(kotlin.math.abs(v.abstand), 0) + " " + longViewText("b.lage." + v.lage.name)
    val kern = KernZeile(
        listOf(
            KernTeil(longViewText("b.kern", Fmt.num(aktuell, 2) + "×")),
            if (ohne != null) KernTeil(app.tryfolio.i18n.Bewertung086Texte.t(if (ohne == Damodaran.Ohne.AUSREISSER) "b.neutral.ausreisser" else "b.neutral.land"))
            else if (v.lage == Damodaran.Lage.VERGLEICHBAR) KernTeil(longViewText("b.lage.VERGLEICHBAR")) else KernTeil(abstand, richtung, umgekehrt = true),
        ),
        KernTeil(longViewText("b.unten", jahr.toString())),
    )
    ReportSources(QuelleLink("Aswath Damodaran, NYU Stern", Damodaran.SEITE))
    CompanySection(longViewText("b.titel"), kern, longViewText("b.info", dayToDateText(d.stand)), offen, titelGross = true) {
        val verlauf = remember(d, b) { d.jahre.mapIndexedNotNull { i, j -> b.werte[i]?.let { j.toDouble() to it } } }
        val markt = remember(d) { d.jahre.mapIndexedNotNull { i, j -> d.gesamt.werte[i]?.let { j.toDouble() to it } } }
        val aktie = remember(d, kgv) { d.jahre.map { it.toDouble() to kgv } }
        if (verlauf.size >= 3) {
            IntermediateHeading(longViewText("b.verlauf", d.jahre.first().toString()), oben = 4.dp)
            HistChart(
                listOf(
                    HistLinie(longViewText("b.n.branche"), verlauf, MaterialTheme.colorScheme.primary),
                    HistLinie(longViewText("b.n.markt"), markt, MaterialTheme.colorScheme.onSurfaceVariant),
                    HistLinie(longViewText("b.n.aktie"), aktie, Kategorie.ocker),
                ),
                d.jahre.first().toDouble(), d.jahre.last().toDouble(), log = false, marken = emptyList(),
                achsenText = { Fmt.num(it, 0) }, endeText = { Fmt.num(it, 1) + "×" }, beschreibung = longViewText("b.titel"), hoehe = 160.dp,
            )
        }
        Damodaran.historicalMean(b)?.let { m ->
            KeyValueRow(longViewText("b.mittel", d.jahre.first().toString(), (jahr - 1).toString()), Fmt.num(m, 1) + "×", hint = b.name)
        }
        if (b.firmen > 0) IndustryCompaniesRow(b, jahr, symbol, firmenName, onOpen)
    }
}

// Row „Firmen in der Branche (USA)“: tappable with Damodaran's company list (sheet with the list), otherwise only the number
@Composable
private fun IndustryCompaniesRow(b: Damodaran.Branche, jahr: Int, symbol: String, firmenName: String, onOpen: ((String) -> Unit)?) {
    val zahl = Fmt.num(b.firmen.toDouble(), 0)
    val datei = LangeLageDaten.damodaranFirmen.rememberFileData()
    val liste = remember(datei, b.name) { datei?.let { DamodaranFirmen.companiesOf(it, b.name) }.orEmpty() }
    if (datei == null || liste.isEmpty() || onOpen == null) {
        KeyValueRow(longViewText("b.firmen"), zahl)
        return
    }
    var blatt by rememberSaveable { mutableStateOf(false) }
    KeyValueRow(longViewText("b.firmen"), zahl, onClick = { blatt = true })
    if (blatt) {
        val abgleich = remember(b, jahr, liste, datei) { DamodaranFirmen.matchUp(b.firmen, jahr, liste, datei.jahr) }
        val aktuell = remember(liste, symbol, firmenName) { DamodaranFirmen.position(liste, symbol, firmenName) }
        ReturnableSheet("branche-firmen") { w ->
            IndustryCompaniesSheet(b.name, liste, aktuell, abgleich, onOpen = { s -> w.leave(); onOpen(s) }, onDismiss = { blatt = false })
        }
    }
}

// [Long-term situation] Outlook: implied equity risk premium (Damodaran) since 1961. The heading with info is in the same
// entry so that it only appears with data. Core statement: latest value and rank against all years, below it the history
// of premium and interest rate.
@Composable
internal fun RiskPremiumSection() {
    val d = LangeLageDaten.damodaran.rememberFileData() ?: return
    val p = d.praemie
    val (jahr, wert) = p.lastOne() ?: return
    val rang = Damodaran.premiumRank(p) ?: return
    ReportSources(QuelleLink("Aswath Damodaran, NYU Stern", Damodaran.SEITE))
    Column(Modifier.fillMaxWidth()) {
        MarketInfoHeader(longViewText("p.titel"), longViewText("p.info", dayToDateText(d.stand)))
        Text(
            longViewText("p.wert", Fmt.num(wert, 2)), style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 20.dp), maxLines = 1, softWrap = false,
        )
        Text(
            longViewText("p.unter", jahr.toString(), Fmt.num(rang, 0), p.von.toString()), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        val praemie = remember(p) { p.erp.mapIndexedNotNull { i, v -> v?.let { (p.von + i).toDouble() to it } } }
        val zins = remember(p) { p.rendite.mapIndexedNotNull { i, v -> v?.let { (p.von + i).toDouble() to it } } }
        if (praemie.size >= 3) {
            HistChart(
                listOfNotNull(
                    HistLinie(longViewText("p.n.praemie"), praemie, MaterialTheme.colorScheme.primary),
                    zins.takeIf { it.size >= 3 }?.let { HistLinie(longViewText("p.n.zins"), it, Kategorie.ocker) },
                ),
                p.von.toDouble(), p.bis.toDouble(), log = false, marken = emptyList(),
                achsenText = { Fmt.num(it, 0) + " %" }, endeText = { Fmt.num(it, 1) + " %" }, beschreibung = longViewText("p.verlauf"), hoehe = 160.dp,
            )
        }
    }
}
