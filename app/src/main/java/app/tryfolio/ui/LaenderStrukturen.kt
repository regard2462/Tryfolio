package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.LaenderStrukturen
import app.tryfolio.engine.Laenderrisiken
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.plattform.Plattform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [Countries structures 0.70]
// Read once, applies to all countries
private var strukturStand: LaenderStrukturen.Stand? = null

private suspend fun loadCountryStructures(): LaenderStrukturen.Stand? {
    strukturStand?.let { return it }
    val s = withContext(Dispatchers.Default) {
        runCatching { app.tryfolio.market.Daten.countryStructures() }.getOrNull()
    }
    if (s != null) strukturStand = s
    return s
}

// "Strukturelle Probleme" (structural problems) section in the country sheet: first the World Bank's structural metrics (reserves, commodities,
// youth, age, external debt; a tap explains them), then one row per problem with heading, expandable with
// figure, counter-programmes and sources.
// [0.78] Reading flow: problem text in normal type, "Gegenmassnahmen" (countermeasures) as a muted interim line, each measure on
// a light surface with a highlighted title and muted text.
@Composable
internal fun LaenderStrukturen(state: app.tryfolio.AppState, land: GlobusLand) {
    var stand by remember { mutableStateOf(strukturStand) }
    LaunchedEffect(Unit) { if (stand == null) stand = loadCountryStructures() }
    var hinweise by rememberSheetState("strukturen.hinweise") { emptyList<Laenderrisiken.Hinweis>() }
    var hinweiseGeholt by rememberSheetState("strukturen.geholt") { false }
    var info by remember(land) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(land) {
        // [Jank] When scrolling back the held state stays
        if (hinweiseGeholt) return@LaunchedEffect
        hinweise = app.tryfolio.market.rethrowCancellation {
            val r = state.worldBankMany(listOf(Laenderrisiken.KENN_RESERVEN, Laenderrisiken.KENN_BRENNSTOFF, Laenderrisiken.KENN_ERZE,
                Laenderrisiken.KENN_JUGEND, Laenderrisiken.KENN_ALTER, Laenderrisiken.KENN_AUSLAND))
            Laenderrisiken.structureData(
                land.a3,
                r[Laenderrisiken.KENN_RESERVEN], r[Laenderrisiken.KENN_BRENNSTOFF], r[Laenderrisiken.KENN_ERZE],
                r[Laenderrisiken.KENN_JUGEND], r[Laenderrisiken.KENN_ALTER], r[Laenderrisiken.KENN_AUSLAND],
            )
        }.getOrNull().orEmpty()
        hinweiseGeholt = true
    }
    val probleme = remember(stand, land) { stand?.let { LaenderStrukturen.forItem(it, land) }.orEmpty() }
    // [Countries structures 0.70] report sources requiring attribution to the sheet's source appendix
    val sammler = LocalQuellenSammler.current
    val meldeQuellen = sammler != null && probleme.isNotEmpty()
    if (meldeQuellen) androidx.compose.runtime.SideEffect {
        for (q in structureSources(land)) if (sammler.none { it.name == q.name }) sammler.add(q)
    }
    if (probleme.isEmpty() && hinweise.isEmpty()) return
    val deutsch = I18n.locale.language == "de"
    var offen by rememberSheetState("strukturen.offen") { setOf<Int>() }

    Text(
        S.lsTitel, style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp),
    )
    if (hinweise.isNotEmpty()) SourceBar(listOf(LaenderQuellen.worldBankSeries(land.a2)))
    for (h in hinweise) {
        val zahl = Fmt.num(h.wert, if (h.art == Laenderrisiken.Art.ROHSTOFF) 0 else 1)
        val extra = when (h.art) {
            Laenderrisiken.Art.ROHSTOFF -> S.rkCommoditySplit(Fmt.num(h.a ?: 0.0, 0), Fmt.num(h.b ?: 0.0, 0))
            Laenderrisiken.Art.JUGEND -> h.b?.let { Fmt.pct(it, 1) }
            else -> null
        }
        val label = S.rkStructureLabel(h.art)
        val wert = S.rkStructureValue(h.art, zahl)
        LbRow(label, if (h.jahr == null) wert else "$wert (${h.jahr})") { info = label to S.rkStructureInfo(h.art, extra) }
    }
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
    probleme.forEachIndexed { i, p ->
        val auf = i in offen
        if (i > 0) SeparatorLine()
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { offen = if (auf) offen - i else offen + i }
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(p.t.je(deutsch), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            ExpandArrow(auf)
        }
        if (auf) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(p.d.je(deutsch), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 20.dp))
            RowTitle(S.lsProgramme, Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp))
            if (p.p.isEmpty()) {
                Text(S.lsKeinProgramm, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            }
            for (g in p.p) Column(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.tile)).background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(S.lsProgramName(g.n.je(deutsch), g.j), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(g.t.je(deutsch), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

// Sources of a country's entries for the source appendix at the end of the sheet (only filled after loading). The same
// rule applies as for all sources of the sheet (requiredSource): only sources whose terms require attribution; identical
// names (World Bank) appear once, Wikipedia articles individually.
fun structureSources(land: GlobusLand): List<QuelleLink> {
    val stand = strukturStand ?: return emptyList()
    val deutsch = I18n.locale.language == "de"
    return LaenderStrukturen.forItem(stand, land).flatMap { it.q }
        .mapNotNull { q -> requiredSource(q.n.je(deutsch), q.u) }
        .distinctBy { it.name }
}
