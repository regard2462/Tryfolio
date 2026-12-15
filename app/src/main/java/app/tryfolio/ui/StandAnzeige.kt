package app.tryfolio.ui

import app.tryfolio.i18n.S
import app.tryfolio.market.StandRegel

// Zeitangabe eines gespeicherten Stands: „Stand 14:05“ am selben Tag, sonst „Stand 09.11. 14:05“.
fun standText(abgerufen: Long, jetzt: Long = System.currentTimeMillis()): String =
    S.widgetStand(StandRegel.beschriftung(abgerufen, jetzt, { Fmt.time(it) }, { Fmt.dayMonthNum(it) + " " + Fmt.time(it) }, { Fmt.date(it) }))
