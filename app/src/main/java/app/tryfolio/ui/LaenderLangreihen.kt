package app.tryfolio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.Langreihen
import app.tryfolio.engine.Langreihen.Art
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [Long series 0.78] Country sheet: consumer prices, short-term interest rate and government bonds over centuries from the
// historical statistics of the central banks. Core line with inflation and average interest rates, expanded price level
// (logarithmic), interest rate history and inflation per century. Applies to every country in the file.

// File read once, applies to all countries
private object LangreihenLader {
    @Volatile private var stand: Langreihen.Datei? = null
    @Volatile private var versucht = false

    fun storedValue(): Langreihen.Datei? = stand

    suspend fun loadFrom(): Langreihen.Datei? {
        if (versucht) return stand
        val d = withContext(Dispatchers.Default) {
            runCatching { Langreihen.readFrom(app.tryfolio.market.Daten.text(Langreihen.DATEI)) }.getOrNull()
        }
        stand = d
        versucht = true
        return d
    }
}

@Composable
internal fun CountryLongSeries(land: GlobusLand) {
    var datei by remember { mutableStateOf(LangreihenLader.storedValue()) }
    LaunchedEffect(Unit) { if (datei == null) datei = LangreihenLader.loadFrom() }
    val d = datei ?: return
    val l = d.laender[land.a3] ?: return
    val preise = l.reihen[Art.PREISE]
    val zins = l.reihen[Art.ZINS]
    val anleihe = l.reihen[Art.ANLEIHE]
    val beginn = l.reihen.values.minOf { it.von }
    var offen by rememberSaveable("lang-reihen") { mutableStateOf(false) }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    val signal = LocalSignal.current

    // The source requires attribution: once in the sheet's appendix
    val sammler = LocalQuellenSammler.current
    SideEffect { if (sammler != null && sammler.none { it.name == l.quelle }) sammler.add(QuelleLink(l.quelle, l.adresse)) }
    val quelle = remember(l, d, I18n.locale) {
        val t = d.stand.split("-")
        val tag = if (t.size == 3 && I18n.locale.language == "de") t[2] + "." + t[1] + "." + t[0] else d.stand
        researchText("lr.info") + "\n\n" + researchText("lr.quelle", l.quelle) + "\n" + l.zitat.joinToString("\n\n") + "\n\n" +
            researchText("lr.gerundet") + " " + S.histFetched(tag)
    }

    val teuerung = remember(preise) { preise?.let { Langreihen.inflationStats(it) } }
    val zinsMittel = remember(zins) { zins?.let { Langreihen.meanOf(it) } }
    val anleiheMittel = remember(anleihe) { anleihe?.let { Langreihen.meanOf(it) } }
    val kacheln = listOfNotNull(
        teuerung?.let { t ->
            KachelDaten(researchText("lr.inflation"), Fmt.signedPct(t.proJahr, 1), researchText("lr.proJahrAb", t.erstes.toString())) {
                info = researchText("lr.inflation") to quelle
            }
        },
        zinsMittel?.let { m ->
            KachelDaten(researchText("lr.zins"), Fmt.pct(m.wert, 1), researchText("lr.mittelAb", m.erstes.toString())) { info = researchText("lr.zins") to quelle }
        },
        anleiheMittel?.let { m ->
            KachelDaten(researchText("lr.anleihe"), Fmt.pct(m.wert, 1), researchText("lr.mittelAb", m.erstes.toString())) { info = researchText("lr.anleihe") to quelle }
        },
    )
    if (kacheln.isEmpty()) return
    CountryHistoryHeader(researchText("lr.titel", beginn.toString()), offen) { offen = !offen }
    TileGrid(kacheln, 3)
    if (offen) {
        if (preise != null) {
            val verlauf = remember(preise) { Langreihen.priceLevelSeries(preise).map { it.first.toDouble() to it.second } }
            if (verlauf.size >= 3) {
                val titel = researchText("lr.preise", preise.von.toString())
                LbSubHeader(titel)
                HistChart(
                    listOf(HistLinie(researchText("lr.preisLinie"), verlauf, MaterialTheme.colorScheme.primary)),
                    verlauf.first().first, verlauf.last().first, log = true, marken = emptyList(),
                    achsenText = { "×" + Fmt.num(it, if (it < 1.0) 1 else 0) }, endeText = { "×" + Fmt.num(it, 0) }, beschreibung = titel,
                )
            }
        }
        val linien = listOfNotNull(
            zins?.let { r -> HistLinie(researchText("lr.kurz"), Langreihen.pointsOf(r).map { it.first.toDouble() to it.second }, MaterialTheme.colorScheme.primary) },
            anleihe?.let { r -> HistLinie(researchText("lr.lang"), Langreihen.pointsOf(r).map { it.first.toDouble() to it.second }, MaterialTheme.colorScheme.tertiary) },
        ).filter { it.punkte.size >= 3 }
        if (linien.isNotEmpty()) {
            val titel = researchText("lr.zinsen")
            LbSubHeader(titel)
            HistChart(
                linien, linien.minOf { it.punkte.first().first }, linien.maxOf { it.punkte.last().first }, log = false, marken = emptyList(),
                achsenText = { Fmt.num(it, 0) }, endeText = { Fmt.num(it, 1) }, beschreibung = titel,
            )
        }
        if (preise != null) {
            val abschnitte = remember(preise) { Langreihen.centuryInflation(preise) }
            if (abschnitte.isNotEmpty()) {
                LbSubHeader(researchText("lr.jahrhunderte"))
                for (t in abschnitte) LbRow(
                    researchText("lr.zeitraum", t.erstes.toString(), t.letztes.toString()), Fmt.signedPct(t.proJahr, 1),
                    if (t.proJahr > 0) signal.down else signal.up,
                )
            }
            remember(preise) { Langreihen.strongestYear(preise) }?.let { (jahr, wert) ->
                LbRow(researchText("lr.staerkstes", jahr.toString()), Fmt.signedPct(wert, 0), signal.down)
            }
        }
    }
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
}
