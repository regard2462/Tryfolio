package app.tryfolio.plattform

import androidx.compose.runtime.Composable

// The setting „Screenshots“ exists only on Android.
val bildschutzMoeglich: Boolean = false

@Composable
fun ScreenshotProtection(aktiv: Boolean) {}

// On Android: no image in the app overview while active. No effect here.
@Composable
fun PreviewProtection(aktiv: Boolean) {}
