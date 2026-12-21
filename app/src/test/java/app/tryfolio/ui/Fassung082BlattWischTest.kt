package app.tryfolio.ui

import app.tryfolio.DauerregelnHilfe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

// [0.82 Blatt-Wisch] All sheets run over the common frame BlattRahmen.kt, which keeps a margin at the top below the
// status bar free. Calculation and source code are checked here, the swipe gesture itself on the emulator.
class Fassung082BlattWischTest {

    // Files that another task is currently reworking. They still contain the Material import; once the task
    // is through, delete the import and remove the file from the list.
    private val nochOffen = emptySet<String>()

    private fun uiDateien(): List<File> {
        val ui = File(DauerregelnHilfe.quellen(), "ui")
        return ui.listFiles { f -> f.extension == "kt" }!!.sortedBy { it.name }
    }

    @Test
    fun griffleisteLiegtNachDemRahmenUnterDerStatusleiste() {
        // Top edge of the drag handle = top inner padding + handle margin, never below the minimum height
        assertEquals(BlattRahmen.GRIFF_OBEN_MIN, BlattRahmen.OBEN_MIN + BlattRahmen.GRIFF_RAND)
        assertEquals(28f, BlattRahmen.OBEN_MIN.value, 0.001f)
    }

    @Test
    fun blaetterNutzenDenRahmenNichtDieMaterialFunktion() {
        val fehler = ArrayList<String>()
        for (f in uiDateien()) {
            if (f.name == "BlattRahmen.kt" || f.name in nochOffen) continue
            val q = f.readText()
            if (Regex("""(?m)^import\s+androidx\.compose\.material3\.ModalBottomSheet\s*$""").containsMatchIn(q)) fehler += "${f.name}: Einfuhr von Material"
            if (q.contains("androidx.compose.material3.ModalBottomSheet(")) fehler += "${f.name}: Aufruf von Material"
        }
        if (fehler.isNotEmpty()) fail("Blaetter ueber ModalBottomSheet aus ui/BlattRahmen.kt rufen:\n" + fehler.joinToString("\n"))
    }

    @Test
    fun blattDateienMitRahmenRufenIhnAuf() {
        // At least the sheets that already use the frame today: Analytics, transaction, sources
        for (n in listOf("AnalyticsSheet.kt", "ActivityScreen.kt", "Quellen595.kt")) {
            val q = File(File(DauerregelnHilfe.quellen(), "ui"), n).readText()
            assertTrue("$n ruft ModalBottomSheet", q.contains("ModalBottomSheet("))
            assertTrue("$n ohne Material-Einfuhr", !q.contains("import androidx.compose.material3.ModalBottomSheet\n") && !q.contains("import androidx.compose.material3.ModalBottomSheet\r\n"))
        }
    }

    @Test
    fun werkzeugBlaetterOeffnenInVollerHoehe() {
        // A fixed fraction below 1 lets the page show through at the top (leverage simulator with half a header above it)
        val q = File(File(DauerregelnHilfe.quellen(), "ui"), "Wiederkehr.kt").readText()
        val z = q.lines().first { it.contains("fun Modifier.ladeBlatt()") }
        assertTrue("ladeBlatt fuellt die volle Hoehe: $z", z.contains("fillMaxHeight(1f)"))
    }
}
