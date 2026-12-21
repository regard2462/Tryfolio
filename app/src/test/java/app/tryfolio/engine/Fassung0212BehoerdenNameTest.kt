package app.tryfolio.engine

import app.tryfolio.i18n.PolitikTexte
import org.junit.Assert.assertEquals
import org.junit.Test

// Core line of the authorities in the country sheet: if the name already begins with the designation, it stands alone (not "Zentralbank
// Zentralbank von Irland"). Applies to central bank and supervisor, German and English. Invented names.
class Fassung0212BehoerdenNameTest {
    private val de: (String, List<String>) -> String = { k, w -> PolitikTexte.text(true, k, w) }
    private val en: (String, List<String>) -> String = { k, w -> PolitikTexte.text(false, k, w) }

    @Test fun nameMitBezeichnungStehtAllein() {
        assertEquals("Zentralbank von Irland", LaenderPolitik.mitBezeichnung("zentralbank", "Zentralbank von Irland", de))
        assertEquals("Central Bank of Ireland", LaenderPolitik.mitBezeichnung("zentralbank", "Central Bank of Ireland", en))
        assertEquals("Central bank of Chile", LaenderPolitik.mitBezeichnung("zentralbank", "Central bank of Chile", en))
        assertEquals("Aufsicht der Finanzmärkte", LaenderPolitik.mitBezeichnung("aufsicht", "Aufsicht der Finanzmärkte", de))
        assertEquals("Supervisor of Markets", LaenderPolitik.mitBezeichnung("aufsicht", "Supervisor of Markets", en))
    }

    @Test fun kuerzelBekommtDieBezeichnung() {
        assertEquals("Zentralbank Fed", LaenderPolitik.mitBezeichnung("zentralbank", "Fed", de))
        assertEquals("Central bank ECB", LaenderPolitik.mitBezeichnung("zentralbank", "ECB", en))
        assertEquals("Aufsicht BaFin", LaenderPolitik.mitBezeichnung("aufsicht", "BaFin", de))
        assertEquals("Supervisor SEC", LaenderPolitik.mitBezeichnung("aufsicht", "SEC", en))
    }

    @Test fun nameMitAnderemAnfangBleibtMitBezeichnung() {
        assertEquals("Zentralbank Bank von England", LaenderPolitik.mitBezeichnung("zentralbank", "Bank von England", de))
    }
}
