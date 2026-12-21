package app.tryfolio.ui

import app.tryfolio.DauerregelnHilfe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.86 Blatt-Schliessen] All sheets use rememberModalBottomSheetState from ui/BlattRahmen.kt with short thresholds.
// Material's version requires 56 dp travel or 125 dp/s speed, so a calm drag does not close the sheet.
// The drag itself is checked by BlattSchliessenBildTest (Robolectric), on the emulator a swipe by hand.
class Fassung086BlattSchliessenTest {

    @Test
    fun keineDateiNutztDieZustandFunktionVonMaterial() {
        val funde = DauerregelnHilfe.uiDateien().filter { it != "ui/BlattRahmen.kt" }.flatMap { d ->
            val q = DauerregelnHilfe.quelle(d)
            Regex("""androidx\.compose\.material3\.rememberModalBottomSheetState""").findAll(q.inhalt).map { d to q.lex.zeilenNr[it.range.first] }.toList()
        }
        DauerregelnHilfe.pruefe(
            "blatt-material-zustand",
            "Blaetter holen ihren Zustand ueber rememberModalBottomSheetState aus ui/BlattRahmen.kt (ohne Einfuhr aus Material), sonst gelten 56 dp und 125 dp/s und ein ruhiger Zug schliesst nicht",
            funde,
        )
    }

    @Test
    fun schwellenSindKleinerAlsBeiMaterial() {
        assertTrue("Weg unter 56 dp", BlattWisch.WEG.value < 56f)
        assertTrue("Tempo unter 125 dp/s", BlattWisch.TEMPO.value < 125f)
        assertEquals(16f, BlattWisch.WEG.value, 0.001f)
        assertEquals(80f, BlattWisch.TEMPO.value, 0.001f)
    }

    @Test
    fun wiederkehrendeBlaetterNutzenDieselbenSchwellen() {
        val q = DauerregelnHilfe.quelle("ui/Wiederkehr.kt").lex.code
        assertTrue(q.contains("BlattWisch.WEG.toPx()") && q.contains("BlattWisch.TEMPO.toPx()"))
        assertTrue(!q.contains("Dp(56f)") && !q.contains("Dp(125f)"))
    }
}
