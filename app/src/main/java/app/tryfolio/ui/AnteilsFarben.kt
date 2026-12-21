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

    private fun gedaempft(c: Color, dunkel: Boolean): Color =
        lerp(c, if (dunkel) Color(0xFF8A8D91) else Color(0xFF7A7D82), 0.32f)

    // i-th colour of a calm, clearly distinguishable sequence, testable outside Compose too
    fun folgeFarbe(i: Int, dunkel: Boolean): Color =
        gedaempft(Kategorie.farbe(FOLGE[Math.floorMod(i, FOLGE.size)]), dunkel)

    // Ownership structure (institutions, insiders, others): blue, ochre, slate
    fun halterFarben(dunkel: Boolean): Triple<Color, Color, Color> =
        Triple(folgeFarbe(0, dunkel), folgeFarbe(1, dunkel), folgeFarbe(6, dunkel))

    // i-th colour of a calm sequence, by rank in the list
    @Composable
    fun folge(i: Int): Color = folgeFarbe(i, LocalSignal.current.dark)

    @Composable
    fun halter(): Triple<Color, Color, Color> = halterFarben(LocalSignal.current.dark)

    // A region has the same colour throughout the app
    @Composable
    fun region(r: DepotStreuung.Region): Color {
        val dunkel = LocalSignal.current.dark
        return when (r) {
            DepotStreuung.Region.NORDAMERIKA -> gedaempft(Kategorie.farbe(0), dunkel)
            DepotStreuung.Region.EUROPA -> gedaempft(Kategorie.farbe(3), dunkel)
            DepotStreuung.Region.ASIEN_PAZIFIK -> gedaempft(Kategorie.farbe(1), dunkel)
            DepotStreuung.Region.LATEINAMERIKA -> gedaempft(Kategorie.farbe(4), dunkel)
            DepotStreuung.Region.NAHOST_AFRIKA -> gedaempft(Kategorie.farbe(2), dunkel)
            DepotStreuung.Region.UEBRIGE -> gedaempft(Kategorie.farbe(6), dunkel)
        }
    }

    // Region from a label of the reports (EMEA, Asia-Pacific, Americas without USA) or a country code;
    // null if it cannot be assigned to any region
    fun regionVon(name: String, code: String = ""): DepotStreuung.Region? {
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
    fun herfindahl(hhi: Double): Color {
        val s = LocalSignal.current
        return when {
            hhi < 1500.0 -> s.up
            hhi <= 2500.0 -> MaterialTheme.colorScheme.onSurface
            else -> s.down
        }
    }
}
