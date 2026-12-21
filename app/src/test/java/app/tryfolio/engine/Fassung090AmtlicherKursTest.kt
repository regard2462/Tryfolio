package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.90] Note "Amtlicher Kurs" (official rate) for Sudan, Yemen, Libya and Myanmar on the country page.
class Fassung090AmtlicherKursTest {
    @After fun navigateBack() { I18n.lang = Lang.DE }

    @Test fun fourCountriesByIsoCode() {
        assertEquals(listOf("SDN", "YEM", "LBY", "MMR"), AmtlicherKurs.laender)
        listOf("SDN", "YEM", "LBY", "MMR", "sdn").forEach { assertTrue(it, AmtlicherKurs.appliesTo(it)) }
        listOf("DEU", "USA", "IRN", "", null).forEach { assertFalse(it.toString(), AmtlicherKurs.appliesTo(it)) }
    }

    @Test fun textGermanAndEnglish() {
        I18n.lang = Lang.DE
        assertEquals("Amtlicher Kurs, Marktkurs deutlich höher.", S.ml("vw.amtlich"))
        I18n.lang = Lang.EN
        assertEquals("Official rate, market rate much higher.", S.ml("vw.amtlich"))
    }
}
