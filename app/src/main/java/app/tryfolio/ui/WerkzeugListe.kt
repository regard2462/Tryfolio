package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.i18n.S

// Werkzeugliste in Analytics: Gruppen mit Ueberschrift, je Buendel ein gezeichnetes Symbol (WerkzeugSymbole.kt),
// Bezeichnung und eine Unterzeile mit dem Inhalt; zwischen den Zeilen einer Gruppe eine Trennlinie.

// Schluessel fuer den Depotverlauf, der kein PortfolioTool ist.
internal const val WZ_VERLAUF = "VERLAUF"
// Optionen verkaufen, auffaellige Kontrakte und Optionsrechner
internal val OPTIONS_WERKZEUGE_NAMEN = listOf("STILLHALTER", "AUFFAELLIG", "OPTIONS")

// Ein onOpen mit diesem Praefix oeffnet eine Seite des Stapels statt eines Werts, etwa „seite:activity/handel“.
internal const val SEITEN_PRAEFIX = "seite:"
// Aktivitaet mit dem Filter Handel und Depotverlauf am Abschnitt der abgeschlossenen Verkaeufe.
internal const val AKTIVITAET_HANDEL = "activity/handel"
internal const val DEPOTVERLAUF_VERKAEUFE = "depotverlauf/verkaeufe"

// Ein Buendel ist eine Zeile der Liste: Antippen oeffnet ein Blatt mit den Werkzeugen als Seiten zum Wischen (Pillenreihe oben).
// Ein Buendel mit einem Werkzeug bleibt eine einfache Zeile. symbol ist der Schluessel in WerkzeugSymbole.kt.
internal class WerkzeugBuendel(val schluessel: String, val symbol: String, val werkzeuge: List<String>) {
    val verlauf: Boolean = werkzeuge == listOf(WZ_VERLAUF)
    val tools: List<PortfolioTool> = werkzeuge.filter { it != WZ_VERLAUF }.map { PortfolioTool.valueOf(it) }

    // Titel der Zeile und des Blatts; seiten sind die angebotenen Werkzeuge (bei Personen weniger als im eigenen Depot).
    fun titel(seiten: List<PortfolioTool> = tools): String = when {
        verlauf -> S.pvTitle
        seiten.size == 1 -> S.ptTitle(seiten[0].name)
        else -> S.dp("wb.$schluessel")
    }

    // Unterzeile: die Namen der Werkzeuge, bei einem einzelnen Werkzeug seine Kurzbeschreibung.
    fun unterzeile(seiten: List<PortfolioTool> = tools): String = when {
        verlauf -> S.dvSubtitle
        seiten.size == 1 -> werkzeugUnterzeile(seiten[0].name)
        else -> seiten.joinToString(" · ") { seitenTitel(it) }
    }
}

// Name einer Seite in der Pillenreihe; die erste Seite des Depot-Checks heisst Faustregeln.
internal fun seitenTitel(tool: PortfolioTool): String = if (tool == PortfolioTool.CHECK) S.ptCheckRules else S.ptTitle(tool.name)

// Gruppen und Reihenfolge: die einfachsten und meistgebrauchten zuerst. Zehn Zeilen fuer 24 Werkzeuge.
internal val WERKZEUG_GRUPPEN: List<Pair<() -> String, List<WerkzeugBuendel>>> = listOf(
    { S.wzGruppeDepot } to listOf(
        WerkzeugBuendel(WZ_VERLAUF, WZ_VERLAUF, listOf(WZ_VERLAUF)),
        WerkzeugBuendel("DEPOTCHECK", PortfolioTool.CHECK.name, CHECK_SEITEN.map { it.name }),
        WerkzeugBuendel("RENDITE", PortfolioTool.PERFORMANCE.name, listOf(PortfolioTool.PERFORMANCE.name, PortfolioTool.DIVIDENDS.name)),
        WerkzeugBuendel("GEWICHTUNG", PortfolioTool.GRENZE.name, listOf(PortfolioTool.GRENZE.name, PortfolioTool.FAKTOREN.name)),
    ),
    { S.wzGruppePlanen } to listOf(
        WerkzeugBuendel("SPAREN", PortfolioTool.WEALTH.name, listOf(PortfolioTool.WEALTH.name, PortfolioTool.SPARPLAN.name, PortfolioTool.WITHDRAWAL.name)),
        WerkzeugBuendel("STRATEGIEN", PortfolioTool.BACKTEST.name, listOf(PortfolioTool.BACKTEST.name, PortfolioTool.ROTATION.name, PortfolioTool.HEBEL.name)),
        WerkzeugBuendel("MAERKTE", PortfolioTool.LANGSICHT.name, listOf(PortfolioTool.LANGSICHT.name, PortfolioTool.MARKT.name, PortfolioTool.WEISHEITEN.name)),
    ),
    { S.wzGruppeFinden } to listOf(
        WerkzeugBuendel(PortfolioTool.FINDER.name, PortfolioTool.FINDER.name, listOf(PortfolioTool.FINDER.name)),
        WerkzeugBuendel("ANALYSTEN", PortfolioTool.STUFEN.name, listOf(PortfolioTool.STUFEN.name, PortfolioTool.HAEUSER.name)),
        WerkzeugBuendel("OPTIONEN", PortfolioTool.STILLHALTER.name, OPTIONS_WERKZEUGE_NAMEN),
    ),
)

// Alle Werkzeugschluessel der Liste (mit dem Depotverlauf), jeder genau einmal.
internal val WERKZEUG_SCHLUESSEL: List<String> = WERKZEUG_GRUPPEN.flatMap { g -> g.second.flatMap { it.werkzeuge } }

// Das Buendel, in dem ein Werkzeug steht.
internal fun buendelVon(tool: PortfolioTool): WerkzeugBuendel? =
    WERKZEUG_GRUPPEN.firstNotNullOfOrNull { g -> g.second.firstOrNull { tool.name in it.werkzeuge } }

// Zuletzt gewaehlte Seite je Buendel, damit ein Blatt nach einem geoeffneten Wert wieder auf derselben Seite steht.
internal val letzteBuendelSeite = HashMap<String, Int>()

// Ein neu geoeffnetes Werkzeug (Liste, Kachel, Widget) beginnt auf seiner eigenen Seite statt auf der zuletzt gemerkten.
internal fun buendelNeuOeffnen(werkzeug: String?) {
    val t = PortfolioTool.entries.firstOrNull { it.name == werkzeug } ?: return
    buendelVon(t)?.let { letzteBuendelSeite.remove(it.schluessel) }
}

// Zeilen fuer die Werkzeuge einer Person: Buendel mit den Seiten, die fuer Personen rechnen koennen (Titel, Unterzeile, erste Seite).
internal fun personenZeilen(): List<Triple<String, String, PortfolioTool>> =
    WERKZEUG_GRUPPEN.flatMap { it.second }.mapNotNull { b ->
        val seiten = b.tools.filter { it in PERSONEN_ERLAUBT }
        if (seiten.isEmpty() || b.tools.none { it in PERSONEN_WERKZEUGE }) null else Triple(b.titel(seiten), b.unterzeile(seiten), seiten.first())
    }

// Unterzeile eines einzelnen Werkzeugs in der Liste.
internal fun werkzeugUnterzeile(key: String): String = S.ptSubtitle(key)

// Langes Druecken auf ein Buendel mit mehreren Werkzeugen: kleines Menue mit den Werkzeugen, die ein Widget haben (nur Android).
// Einzelne Werkzeuge verhalten sich wie bisher.
@Composable
internal fun BuendelWidgetLangDruck(state: AppState?, buendel: WerkzeugBuendel, inhalt: @Composable () -> Unit) {
    val vorgaben = remember(buendel) { buendel.tools.mapNotNull { t -> WidgetVorgabe.werkzeug(t.name)?.let { t to it } } }
    if (state == null) { inhalt(); return }
    if (buendel.tools.size == 1) { WidgetLangDruck(state, vorgaben.firstOrNull()?.second) { inhalt() }; return }
    if (vorgaben.isEmpty() || !state.widgetAnheftbar) { Column { inhalt() }; return }
    var menue by remember { mutableStateOf(false) }
    val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
    // Das Menue steht an der gedrueckten Stelle, nicht am linken Rand der ganzen Zeile
    var druck by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var hoehe by remember { mutableStateOf(0) }
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    Box(
        Modifier.onSizeChanged { hoehe = it.height }.langDrueckenWidget { p ->
            haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            druck = p
            menue = true
        },
    ) {
        Column { inhalt() }
        DropdownMenu(
            expanded = menue, onDismissRequest = { menue = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            offset = with(dichte) { androidx.compose.ui.unit.DpOffset(druck.x.toDp(), (druck.y - hoehe).toDp()) },
        ) {
            Text(
                S.alsWidget, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            vorgaben.forEach { (t, v) ->
                DropdownMenuItem(text = { Text(seitenTitel(t)) }, onClick = { menue = false; state.alsKategorieWidget(v.art, v.einstellung) })
            }
        }
    }
}

// Zeile ohne Symbolfeld: Symbol in einem festen Platz, daneben Name und Unterzeile (beide brechen um), rechts der Pfeil.
@Composable
internal fun WerkzeugZeile(schluessel: String, titel: String, unterzeile: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) { WerkzeugSymbol(schluessel) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.titleSmall)
            Text(unterzeile, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        ChevronRight()
    }
}

// Kleine Gruppenueberschrift.
@Composable
internal fun WerkzeugGruppe(titel: String) {
    Text(
        titel, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 4.dp),
    )
}
