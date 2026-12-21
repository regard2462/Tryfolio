package app.tryfolio.ui

import app.tryfolio.engine.RezessionNyFed

// Attribution per the terms of the New York Fed (year of the data)
internal fun nyFedQuelle(): QuelleLink = QuelleLink(
    "© " + (RezessionNyFed.datei?.let { RezessionNyFed.jahr(it.stand) } ?: java.time.LocalDate.now().year) + " Federal Reserve Bank of New York",
    RezessionNyFed.SEITE,
)
