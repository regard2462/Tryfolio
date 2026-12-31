package app.tryfolio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.tryfolio.engine.DepotStreuung

// Shared, muted colours for share bars (diversification, what it lives on, producer countries, ETF shares). The basis is the
// category palette of the app without green and red; the saturation is toned down by mixing each colour a bit towards
// the grey of the surface. The track behind the bar stays dark grey (surfaceVariant).
object AnteilsFarben {
    // Order of the sequence: blue, ochre, lavender, turquoise, pink, olive, slate (maximum colour separation side by side)
    private val FOLGE = listOf(0, 1, 2, 3, 4, 5, 6)

    private fun muted(c: Color, dunkel: Boolean): Color =
        lerp(c, if (dunkel) Color(0xFF8A8D91) else Color(0xFF7A7D82), 0.32f)

    // i-th colour of a calm, clearly distinguishable sequence, testable outside Compose too
    fun sequenceColor(i: Int, dunkel: Boolean): Color =
        muted(Kategorie.colorFor(FOLGE[Math.floorMod(i, FOLGE.size)]), dunkel)

    // Ownership structure (institutions, insiders, others): blue, ochre, slate
    fun holderColors(dunkel: Boolean): Triple<Color, Color, Color> =
        Triple(sequenceColor(0, dunkel), sequenceColor(1, dunkel), sequenceColor(6, dunkel))

    // i-th colour of a calm sequence, by rank in the list
    @Composable
    fun sequenceOf(i: Int): Color = sequenceColor(i, LocalSignal.current.dark)

    @Composable
    fun holdersOf(): Triple<Color, Color, Color> = holderColors(LocalSignal.current.dark)

    // A region has the same colour throughout the app
    @Composable
    fun region(r: DepotStreuung.Region): Color {
        val dunkel = LocalSignal.current.dark
        return when (r) {
            DepotStreuung.Region.NORDAMERIKA -> muted(Kategorie.colorFor(0), dunkel)
            DepotStreuung.Region.EUROPA -> muted(Kategorie.colorFor(3), dunkel)
            DepotStreuung.Region.ASIEN_PAZIFIK -> muted(Kategorie.colorFor(1), dunkel)
            DepotStreuung.Region.LATEINAMERIKA -> muted(Kategorie.colorFor(4), dunkel)
            DepotStreuung.Region.NAHOST_AFRIKA -> muted(Kategorie.colorFor(2), dunkel)
            DepotStreuung.Region.UEBRIGE -> muted(Kategorie.colorFor(6), dunkel)
        }
    }

    // Region from a label of the reports (EMEA, Asia-Pacific, Americas without USA) or a country code;
    // null if it cannot be assigned to any region
    fun regionOfHolding(name: String, code: String = ""): DepotStreuung.Region? {
        if (code.length == 2) return DepotStreuung.region(code.uppercase())
        val n = name.lowercase()
        return when {
            ("ohne" in n || "ex-u" in n || "excl" in n) && ("usa" in n || "u.s" in n || "us" in n.split(" ", "-")) -> DepotStreuung.Region.LATEINAMERIKA
            "emea" in n || "europ" in n -> DepotStreuung.Region.EUROPA
            "asia" in n || "asien" in n || "pazific" in n || "pacific" in n || "pazifik" in n || "apac" in n || "china" in n || "japan" in n -> DepotStreuung.Region.ASIEN_PAZIFIK
            "latin" in n || "lateinamerika" in n -> DepotStreuung.Region.LATEINAMERIKA
            "united states" in n || "vereinigte staaten" in n || "usa" in n || "u.s." in n || "north america" in n || "nordamerika" in n || "canada" in n || "kanada" in n -> DepotStreuung.Region.NORDAMERIKA
            "middle east" in n || "nahost" in n || "africa" in n || "afrika" in n -> DepotStreuung.Region.NAHOST_AFRIKA
            else -> null
        }
    }

    // Colour for the Herfindahl diversification number: under 1.500 green, up to 2.500 neutral, above that red
    @Composable
    fun herfindahlColor(hhi: Double): Color {
        val s = LocalSignal.current
        return when {
            hhi < 1500.0 -> s.up
            hhi <= 2500.0 -> MaterialTheme.colorScheme.onSurface
            else -> s.down
        }
    }
}
