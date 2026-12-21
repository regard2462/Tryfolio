package app.tryfolio

import app.tryfolio.data.WidgetKarte
import app.tryfolio.data.WidgetKartenBau
import app.tryfolio.engine.Haeuserliste
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.market.Gesamt13f
import app.tryfolio.ui.CopyRouten
import app.tryfolio.ui.HaeuserBestand
import app.tryfolio.market.Politik
import app.tryfolio.ui.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Data of the widgets most bought and house ranking (0.77). Both only read shipped files (overall picture of the 13F filers,
// ranking of the analyst houses), there is no fetch. Without a readable file or without entries a card without rows
// with the hint is shown, so that the widget does not show "Laedt" permanently.

// Length up to which a name is in the row instead of the symbol (without spaces, so that nothing wraps).
private const val NAME_MAX = 9

// Name of the security if it is short and one word, otherwise the symbol; the name always replaces a purely numeric symbol.
internal fun widgetStockLabel(name: String, kuerzel: String): String {
    val n = name.trim()
    if (n.isNotEmpty() && HeatmapBeschriftung.isDigitsOnly(kuerzel)) return n
    return if (n.isNotEmpty() && n.length <= NAME_MAX && n.none { it.isWhitespace() }) n else kuerzel.trim().ifBlank { n }
}

// The five most bought securities of the file (net buyers with inflow, like the list Meistgekauft in the app).
internal fun widgetMostBoughtItems(d: Gesamt13f.Datei?): List<WidgetKartenBau.Gekauft> =
    d?.let { Gesamt13f.mostBoughtCard(it, 8) }.orEmpty().map { w ->
        WidgetKartenBau.Gekauft(widgetStockLabel(CopyRouten.name(w.kuerzel, w.name), w.kuerzel), w.netto, w.fluss)
    }

internal fun widgetMostBought(d: Gesamt13f.Datei?, jetzt: Long): WidgetKarte =
    WidgetKartenBau.mostBoughtCard(widgetMostBoughtItems(d), d?.stichtag?.let { Fmt.date(Politik.dayOf(it)) }.orEmpty(), jetzt)

// The three houses with the highest hit rate (the list is already ordered by it).
internal fun widgetFirms(l: Haeuserliste.Liste?): List<WidgetKartenBau.Haus> =
    l?.haeuser.orEmpty().take(6).map { WidgetKartenBau.Haus(it.name, it.quote, it.urteile) }

internal suspend fun mostBoughtCardSource(jetzt: Long): WidgetKarte =
    withContext(Dispatchers.Default) { widgetMostBought(runCatching { Gesamt13f.aktuell }.getOrNull(), jetzt) }

internal suspend fun firmsCardSource(jetzt: Long): WidgetKarte =
    withContext(Dispatchers.Default) { WidgetKartenBau.firmsCard(widgetFirms(runCatching { HaeuserBestand.fetchOrGet() }.getOrNull()), jetzt) }
