package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

// Fester Zeitpunkt (ms) fuer sichtbare Zeiten, die sonst die aktuelle Uhr zeigen; 0 = die aktuelle Zeit.
// Nur die Bildtests setzen einen Wert, damit Bilder nicht vom Tag abhaengen.
val LokaleJetzt = compositionLocalOf { 0L }

// Aktuelle Zeit in ms, im Bildtest der feste Wert aus LokaleJetzt
@Composable
internal fun jetztMs(): Long = LokaleJetzt.current.takeIf { it > 0L } ?: System.currentTimeMillis()
