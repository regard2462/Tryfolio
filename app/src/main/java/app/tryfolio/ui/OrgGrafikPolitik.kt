package app.tryfolio.ui

import androidx.compose.runtime.Composable
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.LaenderPolitik
import app.tryfolio.i18n.GrafikRahmenTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.PolitikTexte

// Organigramm-Grafik der Laenderseite (0.80): Politisches System und Behoerden. Der Einstieg sitzt im Kopf der Abschnitte
// (LaenderPolitik.kt); hier stehen nur das Blatt und seine Daten. Tipps auf Kaesten oeffnen das Infoblatt (OrgInfoBlatt) im Blatt selbst.

private fun landName(land: GlobusLand, deutsch: Boolean): String = if (deutsch) land.de else land.en

// form: Anzeigename der Staatsform, formCode: Grundform der Landesdatei (steuert Beziehung und Kontrolle)
@Composable
internal fun LaenderSystemGrafik(
    state: AppState, land: GlobusLand, l: LaenderPolitik.Land, form: String?, formCode: String?,
    ohName: String?, ohAmt: LaenderPolitik.Amt?, chName: String?, chAmt: LaenderPolitik.Amt?, onZu: () -> Unit,
    datei: LaenderPolitik.Datei? = null,
) {
    val deutsch = I18n.lang == Lang.DE
    val titel = PolitikTexte.text(deutsch, "system.titel")
    OrgGrafikBlatt(
        state, titel, titel + " " + landName(land, deutsch), listOf(Ident(l), form, formCode, ohName, chName),
        modell = {
            val relation = formCode?.let { f -> PolitikTexte.text(deutsch, "rel.$f").ifEmpty { null } }
            systemOrg(deutsch, form, relation, ohName, ohAmt, chName, chAmt, l.parlament, l.gericht?.je(deutsch), l.wahl, formCode, land.de, land.en, land.a2)
        },
        onZiel = {},
        onZu = onZu,
        rahmen = { _ -> politikRahmen(deutsch, "org.system", landName(land, deutsch), datei, false) },
    )
}

// Rahmen der Laenderbilder: der Landesname steht im Titel; Stand und Quelle aus der Landesdatei
private fun politikRahmen(deutsch: Boolean, key: String, land: String, datei: LaenderPolitik.Datei?, behoerden: Boolean): OrgRahmenAngaben {
    fun g(k: String, vararg w: String) = GrafikRahmenTexte.text(deutsch, k, w.toList())
    val quellen = if (datei == null) emptyList() else if (behoerden) datei.listen.map { it.name } + listOfNotNull(if (datei.mitWikidata) g("q.wikidata") else null)
    else listOfNotNull(g("q.factbook"), if (datei.mitWikidata) g("q.wikidata") else null)
    return OrgRahmenAngaben(
        titel = g(key, land), untertitel = g("$key.unter"),
        stand = datei?.stand?.takeIf { it.isNotBlank() }?.let { NetzAnzeige.datum(it) }.orEmpty(), erstellt = Fmt.date(System.currentTimeMillis()),
        quelle = quellen.distinct().joinToString(", ").takeIf { it.isNotEmpty() }?.let { g("quellen", it) },
    )
}

// leitzins: Leitzins der Zentralbank in Prozent, null ohne Wert
@Composable
internal fun LaenderBehoerdenGrafik(state: AppState, land: GlobusLand, l: LaenderPolitik.Land, leitzins: Double?, onZu: () -> Unit, datei: LaenderPolitik.Datei? = null) {
    val deutsch = I18n.lang == Lang.DE
    val titel = PolitikTexte.text(deutsch, "behoerden.titel")
    OrgGrafikBlatt(
        state, titel, titel + " " + landName(land, deutsch), listOf(Ident(l), leitzins),
        modell = { behoerdenOrg(deutsch, l, leitzins, land.de, land.en, land.a2) },
        onZiel = {},
        onZu = onZu,
        rahmen = { _ -> politikRahmen(deutsch, "org.behoerden", landName(land, deutsch), datei, true) },
    )
}
