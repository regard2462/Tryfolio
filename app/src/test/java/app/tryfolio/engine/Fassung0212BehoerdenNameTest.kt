package app.tryfolio.engine

import app.tryfolio.i18n.PolitikTexte
import org.junit.Assert.assertEquals
import org.junit.Test

// Core line of the authorities in the country sheet: if the name already begins with the designation, it stands alone (not "Zentralbank
// Zentralbank von Irland"). Applies to central bank and supervisor, German and English. Invented names.
class Fassung0212BehoerdenNameTest {
    private val de: (String, List<String>) -> String = { k, w -> PolitikTexte.text(true, k, w) }
    private val en: (String, List<String>) -> String = { k, w -> PolitikTexte.text(false, k, w) }

    @Test fun nameWithDesignationStandsAlone() {
        assertEquals("Zentralbank von Irland", LaenderPolitik.withDesignation("zentralbank", "Zentralbank von Irland", de))
        assertEquals("Central Bank of Ireland", LaenderPolitik.withDesignation("zentralbank", "Central Bank of Ireland", en))
        assertEquals("Central bank of Chile", LaenderPolitik.withDesignation("zentralbank", "Central bank of Chile", en))
        assertEquals("Aufsicht der Finanzmärkte", LaenderPolitik.withDesignation("aufsicht", "Aufsicht der Finanzmärkte", de))
        assertEquals("Supervisor of Markets", LaenderPolitik.withDesignation("aufsicht", "Supervisor of Markets", en))
    }

    @Test fun abbreviationGetsDesignation() {
        assertEquals("Zentralbank Fed", LaenderPolitik.withDesignation("zentralbank", "Fed", de))
        assertEquals("Central bank ECB", LaenderPolitik.withDesignation("zentralbank", "ECB", en))
        assertEquals("Aufsicht BaFin", LaenderPolitik.withDesignation("aufsicht", "BaFin", de))
        assertEquals("Supervisor SEC", LaenderPolitik.withDesignation("aufsicht", "SEC", en))
    }

    @Test fun nameWithOtherBeginningKeepsDesignation() {
        assertEquals("Zentralbank Bank von England", LaenderPolitik.withDesignation("zentralbank", "Bank von England", de))
    }
}
