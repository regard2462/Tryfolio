package app.tryfolio.ui

import app.tryfolio.i18n.S
import app.tryfolio.market.StandRegel

// Time of a stored state: „Stand 14:05“ on the same day, otherwise „Stand 09.11. 14:05“.
fun dataStateText(abgerufen: Long, jetzt: Long = System.currentTimeMillis()): String =
    S.widgetAsOf(StandRegel.captionFor(abgerufen, jetzt, { Fmt.time(it) }, { Fmt.dayMonthNum(it) + " " + Fmt.time(it) }, { Fmt.date(it) }))
