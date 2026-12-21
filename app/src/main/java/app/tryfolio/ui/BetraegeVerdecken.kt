package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState

// Does the setting "Betraege verbergen" (hide amounts) apply in a view? Home page and tax page read it themselves; the views
// below (tools, history, evaluation, statistics, activity) get it via ProvideBetraegeVerdeckt.
internal val LocalBetraegeVerdeckt = compositionLocalOf { false }

@Composable
internal fun ProvideBetraegeVerdeckt(state: AppState, inhalt: @Composable () -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalBetraegeVerdeckt provides settings.hideBalances, content = inhalt)
}

// Placeholder for a hidden amount, as on the home page
internal fun verdeckterBetrag(): String = "•••• " + Fmt.symbol

@Composable
internal fun verdecktMoney(v: Double, digits: Int = 2): String = if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.money(v, digits)

@Composable
internal fun verdecktEuro(v: Double, digits: Int = 2): String = if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.euro(v, digits)

// Row with an amount (receipt, booking detail): values with currency symbol and digits are masked, share counts and numbers remain
internal fun betragVerdeckt(wert: String): String {
    val symbol = Fmt.symbol
    val betrag = wert.any { it.isDigit() } && (wert.contains(symbol) || wert.any { it in "€$£¥₹₩₽" })
    return if (betrag) verdeckterBetrag() else wert
}

// Subtitle of a booking without the parts containing amounts (separated by " · ")
internal fun unterzeileOhneBetraege(text: String): String =
    text.split("  ").filter { betragVerdeckt(it) == it }.joinToString("  ")

@Composable
internal fun verdecktSignedEuro(v: Double, digits: Int = 2): String = if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.signedEuro(v, digits)

@Composable
internal fun verdecktSignedMoney(v: Double): String = if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.signedMoney(v)

@Composable
internal fun verdecktCompactEuro(v: Double): String = if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.compactEuro(v)

// Formatter for amounts in chart axes and labels (cannot be called composably)
@Composable
internal fun verdecktEuroFormat(digits: Int = 2): (Double) -> String {
    val verdeckt = LocalBetraegeVerdeckt.current
    return { v -> if (verdeckt) verdeckterBetrag() else Fmt.euro(v, digits) }
}
