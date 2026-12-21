package app.tryfolio.bild

import app.tryfolio.engine.Widerspruch
import app.tryfolio.i18n.Runde7bTexte
import org.junit.Test

/*
 * Block „Einschaetzungen im Ueberblick“ on the security page (SignaleBlock.kt): one row per source with a rating and
 * below them „Keine Anlageberatung“. The rows are fixed (SignaleAnzeige instead of SignaleBlock, without AppState).
 */
class SignaleBildTest : BildTestBasis() {

    @Test
    fun einschaetzungenImUeberblick() {
        aufnehmen("signale") { Szenen.Signale() }
    }

    // With special sentence (loss year) and note sentence above
    @Test
    fun einschaetzungenMitSondersatz() {
        val sonder = Widerspruch.Sonder(
            arten = setOf(Widerspruch.Art.VERLUSTJAHR), jahr = 2024, letzter = -120.0, median = 300.0, unterMedian = 1.4,
            abschreibungen = true, betriebsgewinn = true, vorjahre = 5,
        )
        aufnehmen("signale_sondersatz") { Szenen.Signale(sonder, Runde7bTexte.t("a.hinweis.ohneModelle")) }
    }
}
