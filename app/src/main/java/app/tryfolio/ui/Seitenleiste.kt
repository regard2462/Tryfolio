package app.tryfolio.ui

import androidx.compose.runtime.staticCompositionLocalOf

// Wahr, solange der Desktop die feste Seitenleiste zeigt (Breitbild). Dann entfallen Bedienelemente der Seiten, die schon in der
// Seitenleiste stehen (zum Beispiel der Depot-Wechsler der Startseite).
val LocalSeitenleiste = staticCompositionLocalOf { false }
