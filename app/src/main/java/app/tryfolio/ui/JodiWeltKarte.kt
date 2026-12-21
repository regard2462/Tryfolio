package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Alter
import app.tryfolio.engine.JodiWelt
import app.tryfolio.engine.OelWelt
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.JodiWeltTexte
import app.tryfolio.market.rethrowCancellation

// Inventories and production per country and month on the Oil and Gas pages (JODI World Database): core line with the sum of
// inventories and the change versus the same month a year earlier, bars of the ten largest inventories and producing countries, all other
// countries collapsed. The device fetches the data from JODI and stores it (AppState.jodi, engine/JodiWelt.kt); without data the
// section stays empty and invisible. thema: "OEL" or "GAS".

private const val SPITZE = 10

@Composable
internal fun JodiWorldLoader(state: AppState, merker: SeitenMerker, thema: String) {
    // First the stored state, then the freshly fetched one
    var geladen by remember { mutableStateOf<JodiWelt.Datei?>(null) }
    LaunchedEffect(Unit) {
        for (netz in listOf(false, true)) rethrowCancellation { state.jodi.loadFrom(netz) }.getOrNull()?.let { geladen = it }
    }
    val d = geladen
    val offen by merker.zustand("jodiwelt/$thema/offen") { emptySet<String>() }
    val sprache = I18n.lang
    val farbe = MaterialTheme.colorScheme.primary
    val farbeNeben = MaterialTheme.colorScheme.tertiary
    val modell = remember(d, offen, sprache, thema, farbe, farbeNeben) { if (d == null) null else jodiModel(merker, d, thema, offen, farbe, farbeNeben) }
    if (modell != null) ReportSources(QuelleLink(JodiWeltTexte.text(sprache == Lang.DE, "quelle.$thema"), if (thema == "OEL") JodiWelt.OEL_SEITE else JodiWelt.GAS_SEITE))
    ReportModel(merker, "jodiwelt-$thema", modell)
}

internal fun LazyListScope.jodiWorldSection(merker: SeitenMerker, thema: String) {
    listSection(merker, "jodiwelt-$thema")
}

// Oil: production in million barrels per day and inventories in million barrels (source in thousands); gas: billion cubic metres
private fun numberFrom(thema: String, v: Double, lager: Boolean): String =
    if (thema == "OEL") Fmt.num(v / 1000, if (lager && v >= 100_000) 0 else if (lager) 1 else 2) else Fmt.num(v, if (v >= 100) 0 else if (v >= 10) 1 else 2)

private fun jodiModel(merker: SeitenMerker, d: JodiWelt.Datei, thema: String, offen: Set<String>, farbe: Color, farbeNeben: Color): ListenModell? {
    val deutsch = I18n.lang == Lang.DE
    fun t(k: String, vararg w: String) = JodiWeltTexte.text(deutsch, k, w.toList())
    val zustand = merker.zustand("jodiwelt/$thema/offen") { emptySet<String>() }
    fun toggleIt(k: String) { zustand.value = if (k in zustand.value) zustand.value - k else zustand.value + k }
    val block = (if (thema == "OEL") d.oel else d.gas) ?: return null
    val zeilen = ArrayList<ZeilenDaten>()
    fun yearMonthLabel(m: Int): String = java.time.LocalDate.ofEpochDay(OelWelt.ms(m) / 86_400_000L).let { Fmt.monthYear(java.time.YearMonth.of(it.year, it.monthValue)) }

    fun listOfItems(kennung: String, kopf: String, rang: JodiWelt.Rang, lager: Boolean, f: Color, alleTitel: String) {
        zeilen.add(ZeilenDaten("k-$kennung") { IntermediateHeading(kopf) })
        val groesst = rang.eintraege.firstOrNull()?.wert ?: return
        fun zeile(e: JodiWelt.Eintrag) = ZeilenDaten("$kennung-${e.land.c}") {
            JodiRow(e.land.name(deutsch), numberFrom(thema, e.wert, lager), Fmt.pct(e.anteil, if (e.anteil < 1) 1 else 0), e.aenderung, e.wert / groesst, f)
        }
        rang.eintraege.take(SPITZE).forEach { zeilen.add(zeile(it)) }
        val rest = rang.remainingEntries(SPITZE)
        if (rest.isEmpty()) return
        val auf = kennung in offen
        zeilen.add(ZeilenDaten("alle-$kennung") { ExpandRow(alleTitel, t("laender", rest.size.toString()), auf) { toggleIt(kennung) } })
        if (auf) rest.forEach { zeilen.add(zeile(it)) }
    }

    val lager = if (JodiWelt.hasEntry(block, true)) JodiWelt.rankOf(d, block, lager = true) else null
    if (lager != null) {
        // Core line: sum of the reporting countries and change versus the same month a year earlier
        val summe = JodiWelt.sumVersusPreviousYear(d, block, true, lager.monat)
        zeilen.add(ZeilenDaten("kern") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t("kern.$thema", lager.eintraege.size.toString()), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(numberFrom(thema, lager.summe, true), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
                    if (summe != null) ChangeValue(summe.aenderung, Fmt.pct(kotlin.math.abs(summe.aenderung), 1), style = MaterialTheme.typography.bodySmall, colored = false)
                }
                DotSeparatedText(t("kern.zum", yearMonthLabel(lager.monat)))
            }
        })
        listOfItems("l", t("l.$thema", yearMonthLabel(lager.monat)), lager, true, farbeNeben, t("alleL"))
    }
    if (JodiWelt.hasEntry(block, false)) {
        JodiWelt.rankOf(d, block, lager = false)?.let { f -> listOfItems("f", t("f.$thema", yearMonthLabel(f.monat)), f, false, farbe, t("alleF")) }
    }
    if (zeilen.isEmpty()) return null
    val stand = Alter.dayOf(d.stand)?.let { Fmt.date(it * 86_400_000L + 43_200_000L) } ?: d.stand
    return ListenModell(titel = t("titel.$thema"), gross = true, kern = null, zeilen = zeilen, immerOffen = true, info = t("info.$thema", stand))
}

// Row with name, value and share on the right, change versus the same month a year earlier with a drawn triangle in a fixed column, bar below
@Composable
private fun JodiRow(name: String, wert: String, prozent: String, aenderung: Double?, anteil: Double, farbe: Color) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Text(wert, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
            PercentColumn(prozent)
            Box(Modifier.widthIn(min = 70.dp), contentAlignment = Alignment.CenterEnd) {
                if (aenderung != null) ChangeValue(aenderung, Fmt.pct(kotlin.math.abs(aenderung), 1), style = MaterialTheme.typography.bodySmall, colored = false)
            }
        }
        SituationBar(anteil, farbe, Modifier.padding(top = 4.dp))
    }
}
