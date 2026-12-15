package app.tryfolio.market

import app.tryfolio.engine.Liveblog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Zuordnung Konflikt zu Quellen je Fassung (0.89)
class LiveblogFassungTest {
    private fun ids(kennung: String): List<String> = Liveblog.thema(kennung)?.let { t -> LiveblogFassung.quellen(t).map { it.id } }.orEmpty()

    @Test
    fun ukraineQuellenDerOffenenFassung() {
        assertEquals(listOf("zdf-ukraine", "guardian-ukraine", "nzz-ukraine", "aljazeera-ukraine"), ids("konflikt-Government of Russia (Soviet Union)|Government of Ukraine"))
    }

    @Test
    fun nahostQuellenDerOffenenFassungFuerIsraelGazaLibanonIranJemen() {
        val erwartet = listOf("zdf-nahost", "guardian-nahost", "aljazeera-nahost")
        for (k in listOf("konflikt-Government of Israel|Hamas, Palestinian Mujahideen Movement, PIJ, PRC", "konflikt-Government of Israel|Hezbollah",
            "konflikt-Government of Iran|Government of Israel", "konflikt-Government of Israel|Government of Yemen (North Yemen)", "wiki-Gaza war")) {
            assertEquals(k, erwartet, ids(k))
        }
    }

    @Test
    fun andereKriegeHabenKeineZeile() {
        for (k in listOf("konflikt-Government of Sudan|RSF, SFA, SPLM/A-North", "konflikt-Government of DR Congo (Zaire)|AFC, CRP", "konflikt-Government of Myanmar (Burma)|NUG, PSLF",
            "konflikt-Government of Haiti|Viv Ansanm", "konflikt-Government of Mali|JNIM", "konflikt-Government of India|Government of Pakistan",
            "konflikt-Government of Cambodia (Kampuchea)|Government of Thailand", "lage-GEOPOLITIK")) assertTrue(k, ids(k).isEmpty())
    }

    @Test
    fun offeneFassungLiestNurErlaubtes() {
        val alle = listOf(Liveblog.Thema.UKRAINE, Liveblog.Thema.NAHOST).flatMap { LiveblogFassung.quellen(it) }
        // Kein Anriss, kein n-tv, keine FAZ; Al Jazeera und NZZ nur als fester Verweis ohne Abruf
        assertFalse(LiveblogFassung.ANRISS)
        assertTrue(alle.none { it.art == "ntv" || it.art == "faz" })
        assertTrue(alle.filter { it.name == "Al Jazeera" || it.name == "NZZ" }.all { it.art == Liveblog.ART_LINK })
        // ZDFheute steht zuerst und laedt sofort, alles andere erst auf Antippen
        for (t in listOf(Liveblog.Thema.UKRAINE, Liveblog.Thema.NAHOST)) {
            val q = LiveblogFassung.quellen(t)
            assertEquals("ZDFheute", q.first().name)
            assertTrue(q.first().sofort)
            assertTrue(q.drop(1).none { it.sofort })
        }
    }

    @Test
    fun boerseQuellenDerOffenenFassungOhneSeitenabrufBeimGuardian() {
        for ((k, t) in listOf("boerse-bewegungen" to "guardian-boerse", "lage-ZINSEN" to "guardian-boerse", "lage-KONJUNKTUR" to "guardian-boerse", "boerse-kalender" to "guardian-zinstag")) {
            assertEquals(k, listOf(t, "ntv-boerse", "cnbc-boerse"), ids(k))
        }
        val q = LiveblogFassung.quellen(Liveblog.Thema.BOERSE)
        // Guardian und n-tv nur ueber den Feed, CNBC nur als Verweis
        assertTrue(q.first { it.name == "The Guardian" }.adresse.endsWith("/rss"))
        assertEquals(Liveblog.ART_LINK, q.first { it.name == "CNBC" }.art)
        assertEquals(Liveblog.ART_NTV_BOERSE, q.first { it.name == "n-tv" }.art)
    }
}
