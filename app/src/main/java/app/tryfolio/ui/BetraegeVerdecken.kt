package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState

// Gilt in einer Ansicht die Einstellung "Betraege verbergen"? Startseite und Steuerseite lesen sie selbst; die Ansichten
// darunter (Werkzeuge, Verlauf, Auswertung, Statistik, Aktivitaet) bekommen sie ueber ProvideBetraegeVerdeckt.
internal val LocalBetraegeVerdeckt = compositionLocalOf { false }

@Composable
internal fun ProvideBetraegeVerdeckt(state: AppState, inhalt: @Composable () -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalBetraegeVerdeckt provides settings.hideBalances, content = inhalt)
}

// Platzhalter fuer einen verborgenen Betrag, wie auf der Startseite
internal fun verdeckterBetrag(): String = "•••• " + Fmt.symbol

@Composable
internal fun verdecktMoney(v: Double, digits: Int = 2): String = if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.money(v, digits)

@Composable
internal fun verdecktEuro(v: Double, digits: Int = 2): String = if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.euro(v, digits)

// Zeile mit Betrag (Beleg, Buchungsdetail): Werte mit Waehrungszeichen und Ziffern werden verdeckt, Stueckzahlen und Nummern bleiben
internal fun betragVerdeckt(wert: String): String {
    val symbol = Fmt.symbol
    val betrag = wert.any { it.isDigit() } && (wert.contains(symbol) || wert.any { it in "€$£¥₹₩₽" })
    return if (betrag) verdeckterBetrag() else wert
}

// Untertitel einer Buchung ohne die Teile mit Betraegen (getrennt durch " · ")
internal fun unterzeileOhneBetraege(text: String): String =
    text.split(" · ").filter { betragVerdeckt(it) == it }.joinToString(" · ")

@Composable
internal fun verdecktSignedEuro(v: Double, digits: Int = 2): String = if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.signedEuro(v, digits)

@Composable
internal fun verdecktSignedMoney(v: Double): String = if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.signedMoney(v)

@Composable
internal fun verdecktCompactEuro(v: Double): String = if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.compactEuro(v)

// Formatierer fuer Betraege in Diagrammachsen und Beschriftungen (nicht zusammensetzbar aufrufbar)
@Composable
internal fun verdecktEuroFormat(digits: Int = 2): (Double) -> String {
    val verdeckt = LocalBetraegeVerdeckt.current
    return { v -> if (verdeckt) verdeckterBetrag() else Fmt.euro(v, digits) }
}
