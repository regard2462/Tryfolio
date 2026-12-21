package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState

// Does the setting "Betraege verbergen" (hide amounts) apply in a view? Home page and tax page read it themselves; the views
// below (tools, history, evaluation, statistics, activity) get it via ProvideHiddenAmounts.
internal val LocalBetraegeVerdeckt = compositionLocalOf { false }

@Composable
internal fun ProvideHiddenAmounts(state: AppState, inhalt: @Composable () -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalBetraegeVerdeckt provides settings.hideBalances, content = inhalt)
}

// Placeholder for a hidden amount, as on the home page
internal fun hiddenAmountPlaceholder(): String = "•••• " + Fmt.symbol

@Composable
internal fun maskedMoney(v: Double, digits: Int = 2): String = if (LocalBetraegeVerdeckt.current) hiddenAmountPlaceholder() else Fmt.money(v, digits)

@Composable
internal fun maskedEuro(v: Double, digits: Int = 2): String = if (LocalBetraegeVerdeckt.current) hiddenAmountPlaceholder() else Fmt.parseEuroAmount(v, digits)

// Row with an amount (receipt, booking detail): values with currency symbol and digits are masked, share counts and numbers remain
internal fun maskAmountString(wert: String): String {
    val symbol = Fmt.symbol
    val betrag = wert.any { it.isDigit() } && (wert.contains(symbol) || wert.any { it in "€$£¥₹₩₽" })
    return if (betrag) hiddenAmountPlaceholder() else wert
}

// Subtitle of a booking without the parts containing amounts (separated by " · ")
internal fun subtitleWithoutAmounts(text: String): String =
    text.split("  ").filter { maskAmountString(it) == it }.joinToString("  ")

@Composable
internal fun maskedSignedEuro(v: Double, digits: Int = 2): String = if (LocalBetraegeVerdeckt.current) hiddenAmountPlaceholder() else Fmt.signedEuro(v, digits)

@Composable
internal fun maskedSignedMoney(v: Double): String = if (LocalBetraegeVerdeckt.current) hiddenAmountPlaceholder() else Fmt.signedMoney(v)

@Composable
internal fun maskedCompactEuro(v: Double): String = if (LocalBetraegeVerdeckt.current) hiddenAmountPlaceholder() else Fmt.compactEuro(v)

// Formatter for amounts in chart axes and labels (cannot be called composably)
@Composable
internal fun maskedEuroFormatter(digits: Int = 2): (Double) -> String {
    val verdeckt = LocalBetraegeVerdeckt.current
    return { v -> if (verdeckt) hiddenAmountPlaceholder() else Fmt.parseEuroAmount(v, digits) }
}
