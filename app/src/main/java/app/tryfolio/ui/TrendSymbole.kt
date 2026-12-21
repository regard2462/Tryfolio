package app.tryfolio.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Paid
import androidx.compose.material.icons.outlined.CurrencyBitcoin
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Factory
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.PrecisionManufacturing
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// Icons of the rows in „Branchen und Themen“ (Trends tab), per identifier from TrendListe.EINTRAEGE. They are white on
// the black circle (reversed in light mode), like the letters before. Filled icons from Material Icons
// (Apache-2.0, already included as a library) in the line style of the situation view (AI, quantum, space the same icons as there) on the 24 dp grid; what does not exist there (biotechnology,
// hydrogen, nuclear energy, metals, gold mines) is drawn here on the same grid. Without an entry the
// letter circle stays.
internal fun trendIcon(id: String): ImageVector? = when (id) {
    "technologie" -> Icons.Outlined.Devices
    "finanzen" -> Icons.Outlined.Paid
    "gesundheit" -> Icons.Outlined.LocalHospital
    "halbleiter" -> Icons.Outlined.Memory
    "ki" -> Icons.Outlined.Psychology
    "software" -> Icons.Outlined.Code
    "cyber" -> Icons.Outlined.Security
    "quanten" -> Icons.Outlined.Hub
    "kommunikation" -> Icons.Outlined.CellTower
    "spiele" -> Icons.Outlined.SportsEsports
    "robotik" -> Icons.Outlined.PrecisionManufacturing
    "konsum" -> Icons.Outlined.ShoppingBag
    "basiskonsum" -> Icons.Outlined.LocalGroceryStore
    "pharma" -> Kapsel
    "abnehmen" -> Personenwaage
    "biotech" -> DnaSymbol
    "medizintechnik" -> Icons.Outlined.MonitorHeart
    "banken" -> Icons.Outlined.AccountBalance
    "versicherungen" -> Regenschirm
    "krypto" -> Icons.Outlined.CurrencyBitcoin
    "oel" -> RohstoffBilder.Fass
    "energie" -> Icons.Outlined.Bolt
    "solar" -> Sonne
    "wasserstoff" -> WasserstoffH2
    "kernenergie" -> AtomSymbol
    "batterie" -> Icons.Outlined.BatteryChargingFull
    "versorger" -> Icons.Outlined.Power
    "industrie" -> Icons.Outlined.Factory
    "ruestung" -> Icons.Outlined.Flight
    "raumfahrt" -> Icons.Outlined.RocketLaunch
    "metalle" -> Spitzhacke
    "goldminen" -> Goldbarren
    "materialien" -> Icons.Outlined.Layers
    "klima" -> Icons.Outlined.Eco
    "immobilien" -> Icons.Outlined.Apartment
    else -> null
}

private val Schwarz = SolidColor(Color.Black)

private fun symbolFor(name: String, bau: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(bau).build()

// Filled shape
private fun ImageVector.Builder.areaOf(d: String, evenOdd: Boolean = false) {
    addPath(addPathNodes(d), pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero, fill = Schwarz)
}

// Line with round ends
private fun ImageVector.Builder.lineFor(d: String, breite: Float = 2f) {
    addPath(
        addPathNodes(d), stroke = Schwarz, strokeLineWidth = breite,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    )
}

// Circle as a path
private fun drawDisc(x: Float, y: Float, r: Float): String = "M${x - r},${y}a$r,$r 0 1 0 ${2 * r},0a$r,$r 0 1 0 ${-2 * r},0Z"

// Biotechnology: DNA double helix with three rungs
internal val DnaSymbol: ImageVector by lazy {
    symbolFor("Dna") {
        lineFor("M8,3C8,8 16,7 16,12C16,17 8,16 8,21")
        lineFor("M16,3C16,8 8,7 8,12C8,17 16,16 16,21")
        lineFor("M8.6,12H15.4M10,5.6H14M10,18.4H14", 1.6f)
    }
}

// Nuclear energy and fusion: atom with nucleus and three orbits
internal val AtomSymbol: ImageVector by lazy {
    symbolFor("Atom") {
        val bahn = "M2,12a10,4 0 1 0 20,0a10,4 0 1 0 -20,0Z"
        for (w in listOf(0f, 60f, 120f)) {
            addGroup(rotate = w, pivotX = 12f, pivotY = 12f)
            lineFor(bahn, 1.5f)
            clearGroup()
        }
        areaOf(drawDisc(12f, 12f, 2f))
    }
}

// Hydrogen: chemical formula H2
internal val WasserstoffH2: ImageVector by lazy {
    symbolFor("WasserstoffH2") {
        lineFor("M3,5V19M11,5V19M3,12H11", 2.2f)
        lineFor("M14,13.5C14,11.5 19,11.5 19,14C19,16 14,18 14,20H19.5", 1.8f)
    }
}

// Metals and mining: pickaxe
internal val Spitzhacke: ImageVector by lazy {
    symbolFor("Spitzhacke") {
        addGroup(rotate = 45f, pivotX = 12f, pivotY = 12f, scaleX = 0.92f, scaleY = 0.92f)
        areaOf("M2.5,11C4,6 8,3.5 12,3.5C16,3.5 20,6 21.5,11C19,8.5 15.5,7 12,7C8.5,7 5,8.5 2.5,11Z")
        lineFor("M12,6V21", 2.2f)
        clearGroup()
    }
}

// Gold mines: three stacked gold bars
internal val Goldbarren: ImageVector by lazy {
    symbolFor("Goldbarren") {
        areaOf("M1.5,19.5L3.7,13.8H8.8L11,19.5Z")
        areaOf("M13,19.5L15.2,13.8H20.3L22.5,19.5Z")
        areaOf("M7.2,12.2L9.4,6.5H14.6L16.8,12.2Z")
    }
}

// Solar: sun with eight rays
internal val Sonne: ImageVector by lazy {
    symbolFor("Sonne") {
        areaOf(drawDisc(12f, 12f, 4.6f))
        lineFor("M12,2V5M12,19V22M2,12H5M19,12H22M5,5L7.1,7.1M16.9,16.9L19,19M5,19L7.1,16.9M16.9,7.1L19,5")
    }
}

// Pharma: capsule, one half filled
internal val Kapsel: ImageVector by lazy {
    symbolFor("Kapsel") {
        addGroup(rotate = -45f, pivotX = 12f, pivotY = 12f)
        lineFor("M7,8H17a4,4 0 0 1 0,8H7a4,4 0 0 1 0,-8Z")
        areaOf("M12,8H7a4,4 0 0 0 0,8H12Z")
        clearGroup()
    }
}

// Weight loss: bathroom scales with display
internal val Personenwaage: ImageVector by lazy {
    symbolFor("Personenwaage") {
        lineFor("M5,3H19a2,2 0 0 1 2,2V19a2,2 0 0 1 -2,2H5a2,2 0 0 1 -2,-2V5a2,2 0 0 1 2,-2Z")
        lineFor("M7,11A5.5,5 0 0 1 17,11")
        lineFor("M12,12.5L14.4,8.6")
    }
}

// Insurance: umbrella
internal val Regenschirm: ImageVector by lazy {
    symbolFor("Regenschirm") {
        areaOf("M2,12C2,6.5 6.5,2.5 12,2.5C17.5,2.5 22,6.5 22,12Q18.67,9.5 15.33,12Q12,9.5 8.67,12Q5.33,9.5 2,12Z")
        lineFor("M12,12V19.5a2.2,2.2 0 0 1 -4.4,0")
    }
}

// Oil and gas: the same barrel as for commodities
internal val Oelfass: ImageVector get() = RohstoffBilder.Fass
