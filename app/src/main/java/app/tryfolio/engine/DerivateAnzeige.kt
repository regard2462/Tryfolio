package app.tryfolio.engine

// What the derivatives card shows: bars when there is option volume, otherwise only the tappable row; while
// loading a placeholder only for securities with their own US option ticker (5.96).
object DerivateAnzeige {
    enum class Zeigen { NUR_ZEILE, PLATZHALTER, BALKEN }

    // geladen: result is available; mitDaten: option volume above zero; erwartet: the security directly has a US option ticker
    fun zeigen(geladen: Boolean, mitDaten: Boolean, erwartet: Boolean): Zeigen = when {
        mitDaten -> Zeigen.BALKEN
        geladen -> Zeigen.NUR_ZEILE
        erwartet -> Zeigen.PLATZHALTER
        else -> Zeigen.NUR_ZEILE
    }
}
