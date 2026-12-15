package app.tryfolio.plattform

import androidx.compose.runtime.Composable

// Fehlerbericht auf iOS: kein eigener Teilen-Dialog, die Seite bietet dann Speichern ueber den Dateidialog und Kopieren an.
// Das Protokoll schreibt nur Abfragefehler mit (der Absturzfang gehoert zu Android und Desktop).
@Composable
fun rememberBerichtTeilen(fertig: (ok: Boolean) -> Unit): ((dateiname: String, text: String) -> Unit)? = null
