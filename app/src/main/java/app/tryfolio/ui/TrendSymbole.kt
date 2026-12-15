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

// Symbole der Zeilen in „Branchen und Themen“ (Reiter Trends), je Kennung aus TrendListe.EINTRAEGE. Sie stehen weiss auf
// dem schwarzen Kreis (im hellen Modus umgekehrt), wie die Buchstaben davor. Flaechensymbole aus Material Icons
// (Apache-2.0, schon als Bibliothek eingebunden) im Linienstil der Lage-Ansicht (KI, Quanten, Raumfahrt dieselben Symbole wie dort) im 24-dp-Raster; was es dort nicht gibt (Biotechnologie,
// Wasserstoff, Kernenergie, Metalle, Goldminen), ist hier im selben Raster gezeichnet. Ohne Eintrag bleibt der
// Buchstabenkreis.
internal fun trendSymbol(id: String): ImageVector? = when (id) {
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

private fun symbol(name: String, bau: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(bau).build()

// Gefuellte Form
private fun ImageVector.Builder.flaeche(d: String, evenOdd: Boolean = false) {
    addPath(addPathNodes(d), pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero, fill = Schwarz)
}

// Linie mit runden Enden
private fun ImageVector.Builder.linie(d: String, breite: Float = 2f) {
    addPath(
        addPathNodes(d), stroke = Schwarz, strokeLineWidth = breite,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    )
}

// Kreis als Pfad
private fun kreis(x: Float, y: Float, r: Float): String = "M${x - r},${y}a$r,$r 0 1 0 ${2 * r},0a$r,$r 0 1 0 ${-2 * r},0Z"

// Biotechnologie: Doppelhelix der DNA mit drei Sprossen
internal val DnaSymbol: ImageVector by lazy {
    symbol("Dna") {
        linie("M8,3C8,8 16,7 16,12C16,17 8,16 8,21")
        linie("M16,3C16,8 8,7 8,12C8,17 16,16 16,21")
        linie("M8.6,12H15.4M10,5.6H14M10,18.4H14", 1.6f)
    }
}

// Kernenergie und Fusion: Atom mit Kern und drei Bahnen
internal val AtomSymbol: ImageVector by lazy {
    symbol("Atom") {
        val bahn = "M2,12a10,4 0 1 0 20,0a10,4 0 1 0 -20,0Z"
        for (w in listOf(0f, 60f, 120f)) {
            addGroup(rotate = w, pivotX = 12f, pivotY = 12f)
            linie(bahn, 1.5f)
            clearGroup()
        }
        flaeche(kreis(12f, 12f, 2f))
    }
}

// Wasserstoff: chemische Formel H2
internal val WasserstoffH2: ImageVector by lazy {
    symbol("WasserstoffH2") {
        linie("M3,5V19M11,5V19M3,12H11", 2.2f)
        linie("M14,13.5C14,11.5 19,11.5 19,14C19,16 14,18 14,20H19.5", 1.8f)
    }
}

// Metalle und Bergbau: Spitzhacke
internal val Spitzhacke: ImageVector by lazy {
    symbol("Spitzhacke") {
        addGroup(rotate = 45f, pivotX = 12f, pivotY = 12f, scaleX = 0.92f, scaleY = 0.92f)
        flaeche("M2.5,11C4,6 8,3.5 12,3.5C16,3.5 20,6 21.5,11C19,8.5 15.5,7 12,7C8.5,7 5,8.5 2.5,11Z")
        linie("M12,6V21", 2.2f)
        clearGroup()
    }
}

// Goldminen: drei gestapelte Goldbarren
internal val Goldbarren: ImageVector by lazy {
    symbol("Goldbarren") {
        flaeche("M1.5,19.5L3.7,13.8H8.8L11,19.5Z")
        flaeche("M13,19.5L15.2,13.8H20.3L22.5,19.5Z")
        flaeche("M7.2,12.2L9.4,6.5H14.6L16.8,12.2Z")
    }
}

// Solar: Sonne mit acht Strahlen
internal val Sonne: ImageVector by lazy {
    symbol("Sonne") {
        flaeche(kreis(12f, 12f, 4.6f))
        linie("M12,2V5M12,19V22M2,12H5M19,12H22M5,5L7.1,7.1M16.9,16.9L19,19M5,19L7.1,16.9M16.9,7.1L19,5")
    }
}

// Pharma: Kapsel, eine Haelfte gefuellt
internal val Kapsel: ImageVector by lazy {
    symbol("Kapsel") {
        addGroup(rotate = -45f, pivotX = 12f, pivotY = 12f)
        linie("M7,8H17a4,4 0 0 1 0,8H7a4,4 0 0 1 0,-8Z")
        flaeche("M12,8H7a4,4 0 0 0 0,8H12Z")
        clearGroup()
    }
}

// Abnehmen: Personenwaage mit Anzeige
internal val Personenwaage: ImageVector by lazy {
    symbol("Personenwaage") {
        linie("M5,3H19a2,2 0 0 1 2,2V19a2,2 0 0 1 -2,2H5a2,2 0 0 1 -2,-2V5a2,2 0 0 1 2,-2Z")
        linie("M7,11A5.5,5 0 0 1 17,11")
        linie("M12,12.5L14.4,8.6")
    }
}

// Versicherungen: Regenschirm
internal val Regenschirm: ImageVector by lazy {
    symbol("Regenschirm") {
        flaeche("M2,12C2,6.5 6.5,2.5 12,2.5C17.5,2.5 22,6.5 22,12Q18.67,9.5 15.33,12Q12,9.5 8.67,12Q5.33,9.5 2,12Z")
        linie("M12,12V19.5a2.2,2.2 0 0 1 -4.4,0")
    }
}

// Oel und Gas: dasselbe Fass wie bei den Rohstoffen
internal val Oelfass: ImageVector get() = RohstoffBilder.Fass
