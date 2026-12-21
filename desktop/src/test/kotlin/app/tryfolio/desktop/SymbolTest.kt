package app.tryfolio.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.loadXmlImageVector
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.InputSource
import java.io.File

// The program icon for Windows, Linux and macOS is created from the Android icon (monogram T with candles):
// white square with rounded corners, with the foreground of the adaptive icon inside. The images go to
// build/symbol; desktop/icons and src/main/resources/tryfolio.png are copies of them (ICO via Pillow).
class SymbolTest {
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun symbolAusAndroidVektor() {
        val xml = File("../app/src/main/res/drawable/ic_launcher_foreground.xml")
        val vektor = xml.inputStream().use { loadXmlImageVector(InputSource(it), Density(1f)) }
        val ziel = File("build/symbol").apply { mkdirs() }
        for (groesse in listOf(512, 256)) {
            ImageComposeScene(groesse, groesse, Density(1f)) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(22)).background(Color.White)) {
                    // As on the phone, only the visible central 72 of 108 units of the adaptive icon
                    Image(rememberVectorPainter(vektor), null, Modifier.fillMaxSize().scale(108f / 72f))
                }
            }.use { scene ->
                val png = scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
                File(ziel, "tryfolio-$groesse.png").writeBytes(png)
                assertTrue(png.size > 1000)
            }
        }
    }
}
