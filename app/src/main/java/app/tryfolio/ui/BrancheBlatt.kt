package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.i18n.Runde24Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.YahooBranche

// Blatt zur Branche einer Aktie: die gewichtigsten Werte des Sektors mit Anteil, die Unterbranchen (antippbar,
// dann dieselbe Ansicht fuer die Branche), die groessten ETFs und Fonds. Daten: Sektor- und Branchenseiten von Yahoo.
@Composable
internal fun BrancheBlatt(state: AppState, sektor: String, branche: String, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    var ziel by remember(sektor, branche) { mutableStateOf(YahooBranche.schluessel(sektor) to false) }
    var inhalt by remember(ziel) { mutableStateOf<YahooBranche.Blatt?>(null) }
    var fertig by remember(ziel) { mutableStateOf(false) }
    LaunchedEffect(ziel) {
        inhalt = runCatching { state.market.brancheRoh(ziel.first, ziel.second)?.let { YahooBranche.lesen(it) } }.getOrNull()
        fertig = true
    }
    // Yahoo kuerzt manche Fondsnamen ("State Street Technology Select"): die Suche nach dem Kuerzel liefert den ganzen Namen
    val vollNamen = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(inhalt) {
        inhalt?.let { bl -> bl.etfs.take(5).forEach { f ->
            if (f.symbol !in vollNamen) {
                val voll = VOLLNAMEN[f.symbol] ?: runCatching { state.market.search(f.symbol) }.getOrNull()
                    ?.firstOrNull { it.symbol.equals(f.symbol, ignoreCase = true) }?.name?.trim()
                    ?.takeIf { it.length > f.name.trim().length && it.startsWith(f.name.trim(), ignoreCase = true) }
                if (voll != null) { VOLLNAMEN[f.symbol] = voll; vollNamen[f.symbol] = voll }
            }
        } }
    }
    val titel = S.sectorName(inhalt?.name?.takeIf { it.isNotBlank() } ?: if (ziel.second) branche else sektor)
    DetailBlatt(titel, S.sectorName(if (ziel.second) sektor else branche), onDismiss) {
        val b = inhalt
        Column {
            if (b == null) {
                if (fertig) EmptyHint(Runde24Texte.t("br.leer"))
            } else {
                if (ziel.second) NavRow(S.sectorName(sektor)) { ziel = YahooBranche.schluessel(sektor) to false }
                if (b.firmen.isNotEmpty()) {
                    SectionHeader(Runde24Texte.t(if (ziel.second) "br.firmenBranche" else "br.firmen"))
                    b.firmen.take(10).forEachIndexed { i, f ->
                        AssetRow(f.symbol, f.name, rightPlain = f.gewicht?.let { Fmt.pct(it * 100, 1) }, trenner = i > 0, state = state) { onOpen(f.symbol) }
                    }
                }
                if (b.unter.isNotEmpty() && !ziel.second) {
                    SectionHeader(Runde24Texte.t("br.unter"))
                    b.unter.forEach { u ->
                        NavRow(S.sectorName(u.name), u.gewicht?.let { Fmt.pct(it * 100, 1) }.orEmpty()) { ziel = u.schluessel to true }
                    }
                }
                if (b.etfs.isNotEmpty()) {
                    SectionHeader(Runde24Texte.t("br.etfs"))
                    b.etfs.take(5).forEachIndexed { i, f -> AssetRow(f.symbol, vollNamen[f.symbol] ?: VOLLNAMEN[f.symbol] ?: f.name, trenner = i > 0, state = state) { onOpen(f.symbol) } }
                }
                if (b.fonds.isNotEmpty()) {
                    SectionHeader(Runde24Texte.t("br.fonds"))
                    YahooBranche.fondsDeduplizieren(b.fonds).take(5).forEachIndexed { i, f -> AssetRow(f.symbol, f.name, trenner = i > 0, state = state) { onOpen(f.symbol) } }
                }
            }
        }
    }
}

// Ganze Fondsnamen, einmal je Sitzung geholt
private val VOLLNAMEN = HashMap<String, String>()
