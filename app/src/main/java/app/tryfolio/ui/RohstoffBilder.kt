package app.tryfolio.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.RohstoffSymbol.Art

// Drawn symbols of the commodities (0.89), self-drawn in a 24 dp grid: lines 2 dp with round ends, areas only as
// accent, same image area (2 to 22). The color comes from the caller (tint), they are black only as a placeholder.
// Which ticker has which kind is in engine/RohstoffSymbol.kt.
internal object RohstoffBilder {

    private val Schwarz = SolidColor(Color.Black)

    private fun symbolFor(name: String, bau: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(bau).build()

    private fun ImageVector.Builder.areaOf(d: String, evenOdd: Boolean = false) {
        addPath(addPathNodes(d), pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero, fill = Schwarz)
    }

    private fun ImageVector.Builder.lineFor(d: String, breite: Float = 2f) {
        addPath(addPathNodes(d), stroke = Schwarz, strokeLineWidth = breite, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }

    // Image of the kind. Bar kinds (without copper) carry their element symbol as text above (InstrumentAvatar, RohstoffSymbol.element).
    fun pictureOf(art: Art): ImageVector = when (art) {
        Art.GOLD, Art.SILBER, Art.PLATIN, Art.PALLADIUM, Art.ALUMINIUM -> Barren
        Art.KUPFER -> Kupferkachel
        Art.URAN -> Strahlung
        Art.OEL -> Fass
        Art.HEIZOEL -> Heizhaus
        Art.BENZIN -> Zapfsaeule
        Art.ERDGAS -> Flamme
        Art.WEIZEN -> Aehre
        Art.HAFER -> Rispe
        Art.MAIS -> Kolben
        Art.SOJA -> Schote
        Art.SOJAOEL -> Tropfen
        Art.REIS -> Reisschale
        Art.KAFFEE -> Bohne
        Art.KAKAO -> Kakaofrucht
        Art.ZUCKER -> Zuckerwuerfel
        Art.BAUMWOLLE -> Baumwollkapsel
        Art.ORANGE -> Orange
        Art.RIND -> Rinderkopf
        Art.SCHWEIN -> Schweinekopf
        Art.KORB -> Korb
        Art.MINEN -> Spitzhacke
        Art.INDEXTERMIN -> Kursverlauf
    }

    // Bar with a set-off top. The base is large enough for the element symbol.
    val Barren: ImageVector by lazy {
        symbolFor("Barren") {
            areaOf("M2.5,20.5L4.6,9.5H19.4L21.5,20.5Z")
            areaOf("M5.4,7.6L6.6,3.8H17.4L18.6,7.6Z")
        }
    }

    // Radiation warning sign: three sectors and core
    val Strahlung: ImageVector by lazy {
        symbolFor("Strahlung") {
            areaOf("M17,3.34A10,10 0 0 0 7,3.34L9.8,8.19A4.4,4.4 0 0 1 14.2,8.19Z")
            areaOf("M2,12A10,10 0 0 0 7,20.66L9.8,15.81A4.4,4.4 0 0 1 7.6,12Z")
            areaOf("M17,20.66A10,10 0 0 0 22,12L16.4,12A4.4,4.4 0 0 1 14.2,15.81Z")
            areaOf("M12,10.2A1.8,1.8 0 1 0 12,13.8A1.8,1.8 0 1 0 12,10.2Z")
        }
    }

    // Oil barrel: standing steel drum as a silhouette, strictly mirror-symmetric about the center (x = 12, y = 12), everything on a whole or half grid.
    // 15 x 20 units: at top and bottom a narrow rim protruding 0.5 on each side, in between three fields of equal height (5 each),
    // separated by two ribs of equal thickness (1 each) as cutouts. Only the small bung (2 x 1) at the top at x = 14 to 16 is off center.
    val Fass: ImageVector by lazy {
        symbolFor("Fass") {
            areaOf("M5.5,2H18.5A1,1 0 0 1 19.5,3V3.5H19V8.5H5V3.5H4.5V3A1,1 0 0 1 5.5,2Z")
            areaOf("M5,9.5H19V14.5H5Z")
            // Bung: small rectangle on the top rim at 70 % of the width, the only exception to the symmetry
            areaOf("M14,1H16V2H14Z")
            areaOf("M5,15.5H19V20.5H19.5V21A1,1 0 0 1 18.5,22H5.5A1,1 0 0 1 4.5,21V20.5H5Z")
        }
    }

    // Copper: square element tile with frame, small atomic number 29 top left and large Cu, all as paths
    val Kupferkachel: ImageVector by lazy {
        symbolFor("Kupferkachel") {
            lineFor("M3.8,3.8H20.2V20.2H3.8Z", 1.6f)
            lineFor("M5.6,6.1A1.2,1.2 0 0 1 8,6.1C8,7.1 5.6,7.4 5.6,8.5H8.1M10.6,5.2A1.1,1.1 0 1 0 10.6,7.4A1.1,1.1 0 1 0 10.6,5.2M11.7,6.3V6.6C11.7,7.8 11.3,8.4 10.5,8.6", 0.9f)
            lineFor("M11.3,12A3.6,3.6 0 1 0 11.3,17.6", 1.7f)
            lineFor("M13.8,13.4V16.2A2.1,2.1 0 0 0 18,16.2V13.4", 1.7f)
        }
    }

    // Heating oil: house with a drop
    val Heizhaus: ImageVector by lazy {
        symbolFor("Heizhaus") {
            lineFor("M2.8,11L12,3.2L21.2,11")
            lineFor("M5.5,9.5V20.5H18.5V9.5")
            areaOf("M12,12.2C12,12.2 9.2,15 9.2,16.9A2.8,2.8 0 0 0 14.8,16.9C14.8,15 12,12.2 12,12.2Z")
        }
    }

    // Gasoline: fuel pump with hose
    val Zapfsaeule: ImageVector by lazy {
        symbolFor("Zapfsaeule") {
            lineFor("M4.5,21V5A2,2 0 0 1 6.5,3H12.5A2,2 0 0 1 14.5,5V21")
            lineFor("M3,21H16")
            lineFor("M7,6.8H12V10.5H7Z", 1.6f)
            lineFor("M14.5,10H16.6A1.8,1.8 0 0 1 18.4,11.8V17A1.7,1.7 0 0 0 21.8,17V8.4L19.4,6")
        }
    }

    // Natural gas: flame with a small inner flame (cutout)
    val Flamme: ImageVector by lazy {
        symbolFor("Flamme") {
            areaOf(
                "M12,2.5C13,6.2 18.5,8.6 18.5,14.6A6.5,6.5 0 0 1 5.5,14.6C5.5,11.8 6.8,10.2 8,8.6C8.6,10.2 9.6,10.9 10.6,10.9C10.6,7.6 11,5 12,2.5Z" +
                    "M12,20C10,20 8.8,18.7 8.8,17.1C8.8,15.2 10.5,14.2 12,12.2C13.5,14.2 15.2,15.2 15.2,17.1C15.2,18.7 14,20 12,20Z",
                evenOdd = true,
            )
        }
    }

    // Wheat: ear with three pairs of kernels
    val Aehre: ImageVector by lazy {
        symbolFor("Aehre") {
            lineFor("M12,22V8")
            areaOf("M12,2.2C13.3,3.6 13.3,6 12,7.6C10.7,6 10.7,3.6 12,2.2Z")
            for (b in listOf(10f, 14.5f, 19f)) {
                areaOf("M12,$b C14.4,$b 16.2,${b - 1.6} 16.2,${b - 4.2} C13.8,${b - 4.2} 12,${b - 2.6} 12,$b Z")
                areaOf("M12,$b C9.6,$b 7.8,${b - 1.6} 7.8,${b - 4.2} C10.2,${b - 4.2} 12,${b - 2.6} 12,$b Z")
            }
        }
    }

    // Oats: fine panicle, four branches with slender, hanging kernels
    val Rispe: ImageVector by lazy {
        symbolFor("Rispe") {
            lineFor("M12,22V7.6", 1.6f)
            lineFor("M12,8.4C9,8.4 7.4,9.6 7,12M12,8.4C15,8.4 16.6,9.6 17,12", 1.4f)
            lineFor("M12,13.6C10.6,13.6 9.9,14.6 9.8,16.4M12,13.6C13.4,13.6 14.1,14.6 14.2,16.4", 1.4f)
            areaOf("M12,2.4C13,3.6 13,5.8 12,7.8C11,5.8 11,3.6 12,2.4Z")
            areaOf("M7,11.4C8,12.6 8,15 7,16.8C6,15 6,12.6 7,11.4Z")
            areaOf("M17,11.4C18,12.6 18,15 17,16.8C16,15 16,12.6 17,11.4Z")
            areaOf("M9.8,15.8C10.8,17 10.8,19.2 9.8,20.8C8.8,19.2 8.8,17 9.8,15.8Z")
            areaOf("M14.2,15.8C15.2,17 15.2,19.2 14.2,20.8C13.2,19.2 13.2,17 14.2,15.8Z")
        }
    }

    // Corn: cob with kernel rows and two husk leaves
    val Kolben: ImageVector by lazy {
        symbolFor("Kolben") {
            lineFor("M12,2.5C15.6,2.5 16.6,8 16.6,12C16.6,16 15,18.4 12,18.4C9,18.4 7.4,16 7.4,12C7.4,8 8.4,2.5 12,2.5Z")
            lineFor("M12,4V17M9.6,7.4H14.4M9,11H15M9.4,14.6H14.6", 1.5f)
            areaOf("M12,21.8C6,21.4 3.2,16.6 4,10.4C7,12 9.6,15 10.6,19.2C11,20.2 11.6,21 12,21.8Z")
            areaOf("M12,21.8C18,21.4 20.8,16.6 20,10.4C17,12 14.4,15 13.4,19.2C13,20.2 12.4,21 12,21.8Z")
        }
    }

    // Soybeans: pod with three beans
    val Schote: ImageVector by lazy {
        symbolFor("Schote") {
            lineFor("M3.6,17.2C3.6,9.4 10.6,3.2 20.4,3.8C20.8,13.6 14.4,20.6 6.4,20.4C4.8,20.4 3.6,19 3.6,17.2Z")
            areaOf("M9.4,12.6A2,2 0 1 0 9.4,16.6A2,2 0 1 0 9.4,12.6Z")
            areaOf("M13,9.2A2,2 0 1 0 13,13.2A2,2 0 1 0 13,9.2Z")
            areaOf("M16.4,6A1.9,1.9 0 1 0 16.4,9.8A1.9,1.9 0 1 0 16.4,6Z")
        }
    }

    // Soybean oil: drop with a light edge
    val Tropfen: ImageVector by lazy {
        symbolFor("Tropfen") {
            lineFor("M12,3C12,3 5.5,10.2 5.5,14.8A6.5,6.5 0 0 0 18.5,14.8C18.5,10.2 12,3 12,3Z")
            lineFor("M8.8,15A3.4,3.4 0 0 0 11.6,18.2", 1.6f)
        }
    }

    // Rice: bowl with three grains
    val Reisschale: ImageVector by lazy {
        symbolFor("Reisschale") {
            lineFor("M3,12.5H21C21,17.5 17,21 12,21C7,21 3,17.5 3,12.5Z")
            lineFor("M7.6,9.6L9,6.8M12,8.8V5.6M16.4,9.6L15,6.8", 2.8f)
        }
    }

    // Coffee: bean with center seam, rotated 35 degrees
    val Bohne: ImageVector by lazy {
        symbolFor("Bohne") {
            addGroup(rotate = 35f, pivotX = 12f, pivotY = 12f)
            lineFor("M12,2.8C16.6,2.8 18.8,7.2 18.8,12C18.8,16.8 16.4,21.2 12,21.2C7.6,21.2 5.2,16.8 5.2,12C5.2,7.2 7.4,2.8 12,2.8Z")
            lineFor("M12,4C9.2,8.2 14.8,10 12,13.4C9.6,16.2 14,17.6 12,20")
            clearGroup()
        }
    }

    // Cocoa: pod lying at an angle, oval with tip, center line and ribs
    val Kakaofrucht: ImageVector by lazy {
        symbolFor("Kakaofrucht") {
            addGroup(rotate = 35f, pivotX = 12f, pivotY = 12f, scaleX = 0.92f, scaleY = 0.92f)
            lineFor("M12,2.6C16,5 17.8,9 17.8,13C17.8,17.6 15.2,20.8 12,21.6C8.8,20.8 6.2,17.6 6.2,13C6.2,9 8,5 12,2.6Z", 1.8f)
            lineFor("M12,6V20", 1.5f)
            lineFor("M12,7.4C9.8,10 9.6,14.6 10.8,18.4M12,7.4C14.2,10 14.4,14.6 13.2,18.4", 1.5f)
            clearGroup()
        }
    }

    // Sugar: cube
    val Zuckerwuerfel: ImageVector by lazy {
        symbolFor("Zuckerwuerfel") {
            lineFor("M12,2.8L20.4,7.5V16.5L12,21.2L3.6,16.5V7.5Z")
            lineFor("M3.6,7.5L12,12.2L20.4,7.5M12,12.2V21.2")
        }
    }

    // Cotton: burst boll, three tufts on the calyx
    val Baumwollkapsel: ImageVector by lazy {
        symbolFor("Baumwollkapsel") {
            areaOf("M8.2,6.4A4.2,4.2 0 1 0 8.2,14.8A4.2,4.2 0 1 0 8.2,6.4Z")
            areaOf("M15.8,6.4A4.2,4.2 0 1 0 15.8,14.8A4.2,4.2 0 1 0 15.8,6.4Z")
            areaOf("M12,2.6A4.2,4.2 0 1 0 12,11A4.2,4.2 0 1 0 12,2.6Z")
            areaOf("M12,9A4.2,4.2 0 1 0 12,17.4A4.2,4.2 0 1 0 12,9Z")
            lineFor("M6.4,16.6L12,21.4L17.6,16.6")
        }
    }

    // Orange: fruit with leaf and light edge
    val Orange: ImageVector by lazy {
        symbolFor("Orange") {
            lineFor("M12,6.2A7.8,7.8 0 1 0 12,21.8A7.8,7.8 0 1 0 12,6.2Z")
            lineFor("M7.6,15A4.4,4.4 0 0 1 10.4,11", 1.6f)
            areaOf("M12.4,6C12.4,3.8 14.4,2.4 17.6,2.8C17.6,5.2 15.4,6.6 12.4,6Z")
            lineFor("M12,6.4V4.6", 1.6f)
        }
    }

    // Cattle: head from the front with horns and ears
    val Rinderkopf: ImageVector by lazy {
        symbolFor("Rinderkopf") {
            lineFor("M8,6.4H16C17.4,6.4 18,8.4 17.4,11.4L16,18.4C15.6,20.4 14,21.6 12,21.6C10,21.6 8.4,20.4 8,18.4L6.6,11.4C6,8.4 6.6,6.4 8,6.4Z")
            lineFor("M8.2,6.6C6.4,6.2 4.8,4.6 4.2,2.6M15.8,6.6C17.6,6.2 19.2,4.6 19.8,2.6")
            lineFor("M7,9.2L2.8,9.8L3.6,12.6L7.2,11.8M17,9.2L21.2,9.8L20.4,12.6L16.8,11.8", 1.8f)
            lineFor("M9,17.2H15", 1.6f)
            areaOf("M10.2,10.4A0.9,0.9 0 1 0 10.2,12.2A0.9,0.9 0 1 0 10.2,10.4Z")
            areaOf("M13.8,10.4A0.9,0.9 0 1 0 13.8,12.2A0.9,0.9 0 1 0 13.8,10.4Z")
        }
    }

    // Pig: round head with ears and snout
    val Schweinekopf: ImageVector by lazy {
        symbolFor("Schweinekopf") {
            lineFor("M12,5.2A8,8 0 1 0 12,21.2A8,8 0 1 0 12,5.2Z")
            lineFor("M5.4,9C3.6,7.6 3.4,4.6 3.8,2.8C6.2,3 8.6,4.2 10,5.6M18.6,9C20.4,7.6 20.6,4.6 20.2,2.8C17.8,3 15.4,4.2 14,5.6", 1.8f)
            lineFor("M8.8,14.4H15.2A1,1 0 0 1 16.2,15.4V16.8A1,1 0 0 1 15.2,17.8H8.8A1,1 0 0 1 7.8,16.8V15.4A1,1 0 0 1 8.8,14.4Z", 1.6f)
            areaOf("M10.2,15.2A0.8,0.8 0 1 0 10.2,16.8A0.8,0.8 0 1 0 10.2,15.2Z")
            areaOf("M13.8,15.2A0.8,0.8 0 1 0 13.8,16.8A0.8,0.8 0 1 0 13.8,15.2Z")
            areaOf("M8.6,9.6A1,1 0 1 0 8.6,11.6A1,1 0 1 0 8.6,9.6Z")
            areaOf("M15.4,9.6A1,1 0 1 0 15.4,11.6A1,1 0 1 0 15.4,9.6Z")
        }
    }

    // Commodity basket: basket with handle
    val Korb: ImageVector by lazy {
        symbolFor("Korb") {
            lineFor("M3,10.5H21L19,20.5H5Z")
            lineFor("M7.6,10.5C7.6,3.8 16.4,3.8 16.4,10.5")
            lineFor("M9,13.5V17.5M12,13.5V17.5M15,13.5V17.5", 1.5f)
        }
    }

    // Mining: pickaxe
    val Spitzhacke: ImageVector by lazy {
        symbolFor("SpitzhackeRohstoff") {
            addGroup(rotate = 45f, pivotX = 12f, pivotY = 12f, scaleX = 0.92f, scaleY = 0.92f)
            areaOf("M2.5,11C4,6 8,3.5 12,3.5C16,3.5 20,6 21.5,11C19,8.5 15.5,7 12,7C8.5,7 5,8.5 2.5,11Z")
            lineFor("M12,6V21", 2.2f)
            clearGroup()
        }
    }

    // Index futures: price line with axes
    val Kursverlauf: ImageVector by lazy {
        symbolFor("Kursverlauf") {
            lineFor("M3.6,3.4V20.4H21")
            lineFor("M7.4,16L11.4,11L14.8,14L20,6.8")
        }
    }
}
