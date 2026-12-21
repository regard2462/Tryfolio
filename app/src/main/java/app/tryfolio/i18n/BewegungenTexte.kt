package app.tryfolio.i18n

import app.tryfolio.data.Lang
import app.tryfolio.engine.BewegungenStand
import app.tryfolio.ui.Fmt

// Label of the as-of state of the lists „Größte Bewegungen“ (0.86): empty if the percentages refer to today's trading day.
internal object BewegungenTexte {

    fun text(deutsch: Boolean, stand: BewegungenStand.Stand, datum: String): String = when (stand.art) {
        BewegungenStand.Art.HEUTE -> ""
        BewegungenStand.Art.VORBOERSLICH -> if (deutsch) "Vorbörslich" else "Pre-market"
        BewegungenStand.Art.LETZTE_SITZUNG -> (if (deutsch) "Letzte Sitzung " else "Last session ") + datum
    }

    fun beschriftung(stand: BewegungenStand.Stand): String? =
        text(I18n.lang == Lang.DE, stand, if (stand.zeit > 0L) Fmt.dayMonthNum(stand.zeit) else "").trim().takeIf { it.isNotEmpty() }
}
