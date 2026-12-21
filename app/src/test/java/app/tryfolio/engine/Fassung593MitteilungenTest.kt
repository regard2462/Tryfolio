// Version 5.93: fewer notifications by default. Before the marker bells drop out that are also followed
// (key k: or i:); the notification on the review is always off before the first save, after that
// the own choice applies.
package app.tryfolio.engine

import app.tryfolio.data.MITTEILUNG_WICHTIGE
import app.tryfolio.data.Settings
import app.tryfolio.data.glockenLesen
import app.tryfolio.data.rueckblickMitteilungLesen
import org.junit.Assert.assertEquals
import org.junit.Test

class Fassung593MitteilungenTest {

    @Test fun glockenGefolgtKUndIWerdenEntfernt() {
        assertEquals("n:x\nr:y", glockenLesen("k:a|b\ni:12\nn:x\nr:y\nk:z", "k:a|b\ni:12\nk:z", false))
    }

    @Test fun nichtGefolgteGlockeBleibt() {
        assertEquals("k:q\nn:x", glockenLesen("k:q\nn:x", "k:a|b", false))
    }

    @Test fun mitMarkerBleibtAlles() {
        assertEquals("k:a|b\nn:x", glockenLesen("k:a|b\nn:x", "k:a|b", true))
    }

    @Test fun leereEingabe() {
        assertEquals("", glockenLesen("", "k:a|b", false))
    }

    @Test fun rueckblickVorMarkerImmerAus() {
        assertEquals(false, rueckblickMitteilungLesen(true, false))
    }

    @Test fun rueckblickOhneGespeicherteWahlAus() {
        assertEquals(false, rueckblickMitteilungLesen(null, true))
    }

    @Test fun rueckblickGespeicherteWahlGilt() {
        assertEquals(true, rueckblickMitteilungLesen(true, true))
        assertEquals(false, rueckblickMitteilungLesen(false, true))
    }

    @Test fun vorgabenAbWerk() {
        assertEquals(false, Settings().rueckblickMitteilung)
        assertEquals(MITTEILUNG_WICHTIGE, Settings().newsMitteilung)
    }
}
