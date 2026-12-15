package app.tryfolio.ui

import app.tryfolio.DauerregelnHilfe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

// [0.82 Blatt-Wisch] Alle Blaetter laufen ueber den gemeinsamen Rahmen BlattRahmen.kt, der oben einen Rand unter der
// Statusleiste frei haelt. Rechnung und Quelltext werden hier geprueft, die Wischgeste selbst am Emulator.
class Fassung082BlattWischTest {

    // Dateien, die ein anderer Auftrag gerade umbaut. Dort steht noch die Einfuhr von Material, sobald der Auftrag
    // durch ist, die Einfuhr streichen und die Datei aus der Liste nehmen.
    private val nochOffen = emptySet<String>()

    private fun uiDateien(): List<File> {
        val ui = File(DauerregelnHilfe.quellen(), "ui")
        return ui.listFiles { f -> f.extension == "kt" }!!.sortedBy { it.name }
    }

    @Test
    fun griffleisteLiegtNachDemRahmenUnterDerStatusleiste() {
        // Oberkante der Griffleiste = Innenabstand oben + Griffrand, nie unter der Mindesthoehe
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
        // Mindestens die Blaetter, die den Rahmen heute schon nutzen: Analytics, Transaktion, Quellen
        for (n in listOf("AnalyticsSheet.kt", "ActivityScreen.kt", "Quellen595.kt")) {
            val q = File(File(DauerregelnHilfe.quellen(), "ui"), n).readText()
            assertTrue("$n ruft ModalBottomSheet", q.contains("ModalBottomSheet("))
            assertTrue("$n ohne Material-Einfuhr", !q.contains("import androidx.compose.material3.ModalBottomSheet\n") && !q.contains("import androidx.compose.material3.ModalBottomSheet\r\n"))
        }
    }

    @Test
    fun werkzeugBlaetterOeffnenInVollerHoehe() {
        // Ein fester Anteil unter 1 laesst oben die Seite durchscheinen (Hebel-Simulator mit halber Kopfzeile darueber)
        val q = File(File(DauerregelnHilfe.quellen(), "ui"), "Wiederkehr.kt").readText()
        val z = q.lines().first { it.contains("fun Modifier.ladeBlatt()") }
        assertTrue("ladeBlatt fuellt die volle Hoehe: $z", z.contains("fillMaxHeight(1f)"))
    }
}
