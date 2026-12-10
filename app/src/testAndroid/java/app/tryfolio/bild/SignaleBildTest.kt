package app.tryfolio.bild

import app.tryfolio.engine.Widerspruch
import app.tryfolio.i18n.Runde7bTexte
import org.junit.Test

/*
 * Block „Einschaetzungen im Ueberblick“ auf der Wertpapierseite (SignaleBlock.kt): je Quelle eine Zeile mit Einstufung und
 * darunter „Keine Anlageberatung“. Die Zeilen sind fest vorgegeben (SignaleAnzeige statt SignaleBlock, ohne AppState).
 */
class SignaleBildTest : BildTestBasis() {

    @Test
    fun einschaetzungenImUeberblick() {
        aufnehmen("signale") { Szenen.Signale() }
    }

    // Mit Sondersatz (Verlustjahr) und Hinweissatz darueber
    @Test
    fun einschaetzungenMitSondersatz() {
        val sonder = Widerspruch.Sonder(
            arten = setOf(Widerspruch.Art.VERLUSTJAHR), jahr = 2024, letzter = -120.0, median = 300.0, unterMedian = 1.4,
            abschreibungen = true, betriebsgewinn = true, vorjahre = 5,
        )
        aufnehmen("signale_sondersatz") { Szenen.Signale(sonder, Runde7bTexte.t("a.hinweis.ohneModelle")) }
    }
}
