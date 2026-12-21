package app.tryfolio.plattform

import androidx.compose.runtime.Composable

// Error report on iOS: no share dialog of its own, the page then offers saving via the file dialog and copying.
// The log only records query errors (crash capture belongs to Android and desktop).
@Composable
fun rememberBerichtTeilen(fertig: (ok: Boolean) -> Unit): ((dateiname: String, text: String) -> Unit)? = null
