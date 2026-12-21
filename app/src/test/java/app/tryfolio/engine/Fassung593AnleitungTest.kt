package app.tryfolio.engine

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.ui.GUIDE_FOTOS
import app.tryfolio.ui.UEBERBLICK_FOTOS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Quick start guide 5.93: every page and every section of the overview has an entry in the photo list (null: without
// photo), and every photo is included in both languages. Since 0.78 there are only the four picture pages with drawn
// controls, everything else is in the overview.
class Fassung593AnleitungTest {
    @Test fun pagesAndPhotos() {
        for (s in listOf(De, En)) {
            assertEquals(GUIDE_FOTOS.size, s.guidePages.size)
            assertEquals(GUIDE_FOTOS.size, s.guidePagesDesktop.size)
            assertEquals(UEBERBLICK_FOTOS.size, s.guideFeatures(false, false).size)
        }
        assertEquals(listOf("start_raster", "suche", "kaufen", "profil"), GUIDE_FOTOS)
        assertTrue(listOf("aktienfinder", "wissen").all { it in UEBERBLICK_FOTOS })
    }

    @Test fun photosAreIncluded() {
        for (sprache in listOf("de", "en")) for (name in (GUIDE_FOTOS + UEBERBLICK_FOTOS).filterNotNull().toSet()) {
            assertTrue("$sprache/$name", File(listOf(File("src/main/assets"), File("../app/src/main/assets")).first { it.exists() }, "anleitung/$sprache/$name.webp").isFile)
        }
    }
}
