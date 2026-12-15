package app.tryfolio.ui

import app.tryfolio.engine.Runde8cLogik
import app.tryfolio.i18n.Runde8cTexte

// Bausteine der Korrekturen aus Runde 8c.

// Text mit festen Euro-Betraegen (Start 10.000 Euro, 1 Euro je Order) in der Anzeigewaehrung: Bei Dollar steht der
// Startbetrag mit dem Dollarwert, mit dem auch die Diagramme beginnen.
internal fun euroAnzeigeText(t: String): String =
    if (Fmt.anzeigeWaehrung == "EUR") t else Runde8cLogik.euroBetraege(t, Fmt.euro(10_000.0, 0), Fmt.euro(1.0, 2))

// Erklaerung zu Lern- und Pruefzeit mit Betraegen in der Anzeigewaehrung und dem Hinweis, warum beide Teile zusammen nicht
// genau die Gesamtrendite ergeben.
internal fun lernZeitText(basis: String): String = euroAnzeigeText(basis) + " " + Runde8cTexte.t("lern.zusatz")
