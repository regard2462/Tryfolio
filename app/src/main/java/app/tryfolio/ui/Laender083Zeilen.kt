package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.Laender083
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Laender083Texte
import app.tryfolio.market.rethrowCancellation

// [0.83] World Bank rows in the country sheet (engine/Laender083.kt): load only when the section appears in the sheet (the
// sections are entries of a LazyColumn), only the ids of this section, one fetch per id for all countries.

// Rows of the group for the country; empty while loading and if the country has no value.
@Composable
internal fun rememberCountryRows083(state: AppState, land: GlobusLand, gruppe: Laender083.Gruppe): List<Laender083.Zeile> {
    // [Jank] Kept in the sheet: when scrolling back the rows are there right away, without a new fetch
    var zeilen by rememberSheetState("083.$gruppe") { emptyList<Laender083.Zeile>() }
    var geholt by rememberSheetState("083.geholt.$gruppe") { false }
    val jahr = remember { java.time.LocalDate.now(java.time.ZoneOffset.UTC).year }
    LaunchedEffect(land, gruppe) {
        if (geholt) return@LaunchedEffect
        val reihen = rethrowCancellation { state.worldBankMany(Laender083.countryIds(gruppe)) }.getOrDefault(emptyMap())
        // [Jank] Compute in the background, not on the main thread
        zeilen = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Laender083.linesFor(gruppe, land.a3, reihen, jahr) }
        geholt = true
    }
    return zeilen
}

// Value with unit and year: "3,9 % (2025)", "68,94 Bio. $ (2025)". The year is always included, the World Bank delivers the latest per country.
internal fun countryValue083(z: Laender083.Zeile): String {
    val t = when (z.kennzahl.einheit) {
        Laender083.Einheit.PROZENT -> if (z.wert < 0) Fmt.signedPct(z.wert, 1) else Fmt.pct(z.wert, 1)
        Laender083.Einheit.DOLLAR, Laender083.Einheit.DOLLAR_VZ ->
            Laender083.dollarText(z.wert, I18n.locale.language == "de") { Fmt.compact(it) }
    }
    return "$t (${z.jahr})"
}

internal fun countryLabel083(z: Laender083.Zeile): String = Laender083Texte.label(z.kennzahl)

internal fun countryInfo083(z: Laender083.Zeile): String = Laender083Texte.info(z.kennzahl)
