package app.tryfolio.ui

import androidx.compose.runtime.Composable
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.LaenderPolitik
import app.tryfolio.i18n.GrafikRahmenTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.PolitikTexte

// Org chart graphic of the country page (0.80): political system and authorities. The entry is in the header of the sections
// (LaenderPolitik.kt); here are only the sheet and its data. Taps on boxes open the info sheet (OrgInfoSheet) within the sheet.

private fun countryNameOf(land: GlobusLand, deutsch: Boolean): String = if (deutsch) land.de else land.en

// form: display name of the form of government, formCode: basic form of the country file (controls relationship and control)
@Composable
internal fun CountrySystemChart(
    state: AppState, land: GlobusLand, l: LaenderPolitik.Land, form: String?, formCode: String?,
    ohName: String?, ohAmt: LaenderPolitik.Amt?, chName: String?, chAmt: LaenderPolitik.Amt?, onZu: () -> Unit,
    datei: LaenderPolitik.Datei? = null,
) {
    val deutsch = I18n.lang == Lang.DE
    val titel = PolitikTexte.text(deutsch, "system.titel")
    OrgChartSheet(
        state, titel, titel + " " + countryNameOf(land, deutsch), listOf(Ident(l), form, formCode, ohName, chName),
        modell = {
            val relation = formCode?.let { f -> PolitikTexte.text(deutsch, "rel.$f").ifEmpty { null } }
            politicalSystemOrg(deutsch, form, relation, ohName, ohAmt, chName, chAmt, l.parlament, l.gericht?.je(deutsch), l.wahl, formCode, land.de, land.en, land.a2)
        },
        onZiel = {},
        onZu = onZu,
        rahmen = { _ -> politicsFrame(deutsch, "org.system", countryNameOf(land, deutsch), datei, false) },
    )
}

// Frame of the country images: the country name is in the title; date and source from the country file
private fun politicsFrame(deutsch: Boolean, key: String, land: String, datei: LaenderPolitik.Datei?, behoerden: Boolean): OrgRahmenAngaben {
    fun g(k: String, vararg w: String) = GrafikRahmenTexte.text(deutsch, k, w.toList())
    val quellen = if (datei == null) emptyList() else if (behoerden) datei.listen.map { it.name } + listOfNotNull(if (datei.mitWikidata) g("q.wikidata") else null)
    else listOfNotNull(g("q.factbook"), if (datei.mitWikidata) g("q.wikidata") else null)
    return OrgRahmenAngaben(
        titel = g(key, land), untertitel = g("$key.unter"),
        stand = datei?.stand?.takeIf { it.isNotBlank() }?.let { NetzAnzeige.dateOf(it) }.orEmpty(), erstellt = Fmt.date(System.currentTimeMillis()),
        quelle = quellen.distinct().joinToString(", ").takeIf { it.isNotEmpty() }?.let { g("quellen", it) },
    )
}

// leitzins: policy rate of the central bank in percent, null without a value
@Composable
internal fun CountryAuthoritiesChart(state: AppState, land: GlobusLand, l: LaenderPolitik.Land, leitzins: Double?, onZu: () -> Unit, datei: LaenderPolitik.Datei? = null) {
    val deutsch = I18n.lang == Lang.DE
    val titel = PolitikTexte.text(deutsch, "behoerden.titel")
    OrgChartSheet(
        state, titel, titel + " " + countryNameOf(land, deutsch), listOf(Ident(l), leitzins),
        modell = { authoritiesOrg(deutsch, l, leitzins, land.de, land.en, land.a2) },
        onZiel = {},
        onZu = onZu,
        rahmen = { _ -> politicsFrame(deutsch, "org.behoerden", countryNameOf(land, deutsch), datei, true) },
    )
}
