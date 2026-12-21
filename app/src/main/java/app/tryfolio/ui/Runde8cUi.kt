package app.tryfolio.ui

import app.tryfolio.engine.Runde8cLogik
import app.tryfolio.i18n.Runde8cTexte

// Components of the corrections from round 8c.

// Text with fixed euro amounts (start 10.000 euros, 1 euro per order) in the display currency: with dollars the
// starting amount stands with the dollar value the charts also start with.
internal fun euroDisplayText(t: String): String =
    if (Fmt.anzeigeWaehrung == "EUR") t else Runde8cLogik.fillEuroAmounts(t, Fmt.parseEuroAmount(10_000.0, 0), Fmt.parseEuroAmount(1.0, 2))

// Explanation of training and test period with amounts in the display currency and the note why both parts together do not
// exactly give the total return.
internal fun learnTimeText(basis: String): String = euroDisplayText(basis) + " " + Runde8cTexte.t("lern.zusatz")
