package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

// Fixed point in time (ms) for visible times that otherwise show the current clock; 0 = the current time.
// Only the image tests set a value, so images do not depend on the day.
val LokaleJetzt = compositionLocalOf { 0L }

// Current time in ms, in the image test the fixed value from LokaleJetzt
@Composable
internal fun nowMillis(): Long = LokaleJetzt.current.takeIf { it > 0L } ?: System.currentTimeMillis()
