package app.tryfolio.ui

import androidx.compose.runtime.staticCompositionLocalOf

// True while the desktop shows the fixed sidebar (wide screen). Then page controls already in the
// sidebar are omitted (for example the portfolio switcher of the home page).
val LocalSeitenleiste = staticCompositionLocalOf { false }
