package app.tryfolio.ui

import app.tryfolio.engine.RezessionNyFed

// Nennung nach den Bedingungen der New York Fed (Jahr des Datenstands)
internal fun nyFedQuelle(): QuelleLink = QuelleLink(
    "© " + (RezessionNyFed.datei?.let { RezessionNyFed.jahr(it.stand) } ?: java.time.LocalDate.now().year) + " Federal Reserve Bank of New York",
    RezessionNyFed.SEITE,
)
