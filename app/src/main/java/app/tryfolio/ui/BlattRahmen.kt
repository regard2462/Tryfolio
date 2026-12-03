package app.tryfolio.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// [0.82 Blatt-Wisch] Gemeinsamer Rahmen aller Blaetter. Jedes Blatt der App ruft diese Funktion statt der von Material:
// Sie steht im selben Paket, die Einfuhr der Material-Fassung fehlt in den Blattdateien (Test Fassung082BlattWischTest).
//
// Material zeichnet ein hochgezogenes Blatt bis an den oberen Bildrand, unter die Statusleiste, und rueckt den Inhalt
// nur um die Hoehe, die das Fenster als Statusleiste meldet, nach unten. Meldet ein Geraet weniger, als die Leiste hoch
// ist, sitzt die Griffleiste in der Statusleiste: Ein Finger dort zieht die Benachrichtigungsleiste auf, das System
// bricht den Zug des Blatts nach wenigen Pixeln ab und das Blatt springt zurueck (Video Finanzen ASR Nederland).
// Der Rahmen haelt deshalb den Innenabstand oben mindestens OBEN_MIN, die Oberkante der Griffleiste liegt dann mindestens
// GRIFF_OBEN_MIN vom oberen Bildrand. Unten gilt mindestens die Hoehe der Navigationsleiste, wie die Seite sie meldet,
// auch wenn das Fenster des Blatts sie nicht meldet. Beides ist Innenabstand im Blatt selbst: Das Blatt bleibt ein
// einziger Koerper, der beim Ziehen als Ganzes gleitet, ohne verschobene oder gekuerzte Hoehe. Das Wischen selbst
// (Griffleiste, Titel, Inhalt am Anfang) bleibt Sache von Material und schliesst das Blatt wie bisher.
internal object BlattRahmen {
    // Abstand der Oberkante der Griffleiste vom oberen Bildrand: hoechste Statusleiste (etwa 36 dp) plus 14 dp
    val GRIFF_OBEN_MIN = 50.dp

    // Abstand, den Material zwischen oberem Inhaltsrand und Griffleiste legt (DragHandle)
    val GRIFF_RAND = 22.dp

    // Mindest-Innenabstand oben, damit die Griffleiste GRIFF_OBEN_MIN vom Bildrand entfernt liegt
    val OBEN_MIN = GRIFF_OBEN_MIN - GRIFF_RAND

    // Innenabstaende eines Blatts: Material-Vorgabe (oben und unten, mit Tastatur) mindestens so gross wie oben und unten angegeben
    @Composable
    fun einsaetze(untenMin: Dp): WindowInsets =
        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom)
            .union(WindowInsets(top = OBEN_MIN, bottom = untenMin))

    // Innenabstaende eines Blatts mit eigenem Rollbereich: unten nur die Tastatur. Der Rollbereich reicht dann bis an den
    // unteren Bildschirmrand, unter die Gestenleiste, und bringt den Abstand zur Navigationsleiste als Innenabstand selbst
    // mit (BlattScroll.kt). Ein Rand unter dem Rollbereich schnitte die letzte Zeile in einem schwarzen Streifen ab.
    @Composable
    fun einsaetzeRollend(): WindowInsets =
        WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
            .union(WindowInsets(top = OBEN_MIN))
            .union(WindowInsets.ime.only(WindowInsetsSides.Bottom))

    // Luft unter der letzten Zeile zusaetzlich zur Navigationsleiste
    val LUFT_UNTEN = 8.dp

    // Hoehe der Navigationsleiste, gelesen im Fenster der Seite
    @Composable
    fun navigationsleiste(): Dp {
        // Bildtests setzen eine Hoehe, weil die Robolectric-Seite keine Leiste meldet
        LocalNavigationsleisteVorgabe.current?.let { return it }
        val dichte = LocalDensity.current
        return with(dichte) { WindowInsets.navigationBars.getBottom(dichte).toDp() }
    }
}

// Meldet ein Blatt, ob es einen eigenen Rollbereich hat (verticalScroll oder LazyColumn aus BlattScroll.kt). Dann gilt
// einsaetzeRollend, sonst bleibt der Rand der Navigationsleiste um den Inhalt.
@Stable
internal class BlattSpur {
    var rollt by mutableStateOf(false)
}

// Nur fuer Bildtests: feste Hoehe der Navigationsleiste statt der gemeldeten
internal val LocalNavigationsleisteVorgabe = compositionLocalOf<Dp?> { null }

internal val LocalBlattSpur = compositionLocalOf<BlattSpur?> { null }

// Abstand, den ein Rollbereich im Blatt unten als Innenabstand haelt: Navigationsleiste plus Luft, ohne Tastatur.
internal val LocalBlattUnten = compositionLocalOf { 0.dp }

// Wie BlattRahmen-Inhalt eines Blatts: Spur und Abstand fuer die Rollbereiche darin bereitstellen.
@Composable
internal fun BlattInhaltRahmen(spur: BlattSpur, inhalt: @Composable () -> Unit) {
    val dichte = LocalDensity.current
    val tastatur = with(dichte) { WindowInsets.ime.getBottom(dichte) } > 0
    val unten = if (tastatur) 0.dp else BlattRahmen.navigationsleiste() + BlattRahmen.LUFT_UNTEN
    CompositionLocalProvider(LocalBlattSpur provides spur, LocalBlattUnten provides unten) { inhalt() }
}

// [0.86 Blatt-Schliessen] Wann ein losgelassenes Blatt schliesst. Material verlangt 56 dp Abstand oder 125 dp/s Tempo.
// Das Blatt folgt dem Finger beim ruhigen Ziehen nur zum Teil: Nach 200 Pixeln Fingerweg stand es erst bei etwa 65 Pixeln
// (Emulator, 420 dpi). Ein ruhiger Zug nach unten erreicht die 56 dp deshalb erst nach sehr langem Weg, das Blatt rutscht
// ein Stueck und springt zurueck. Mit WEG und TEMPO genuegt ein ruhiger Zug von etwa 40 dp oder ein leichtes Wischen.
// Gilt fuer alle Blaetter ueber die rememberModalBottomSheetState dieser Datei (statt der von Material).
internal object BlattWisch {
    // Abstand des Blatts von seiner Ruhelage, ab dem es beim Loslassen schliesst
    val WEG = 16.dp

    // Tempo nach unten, ab dem es beim Loslassen immer schliesst (dp je Sekunde)
    val TEMPO = 80.dp
}

// Zustand eines Blatts mit den Schwellen aus BlattWisch. Gleiche Parameter und Vorgaben wie bei Material.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberModalBottomSheetState(
    skipPartiallyExpanded: Boolean = false,
    confirmValueChange: (SheetValue) -> Boolean = { true },
): SheetState {
    val dichte = LocalDensity.current
    return remember(skipPartiallyExpanded) {
        SheetState(
            skipPartiallyExpanded = skipPartiallyExpanded,
            positionalThreshold = { with(dichte) { BlattWisch.WEG.toPx() } },
            velocityThreshold = { with(dichte) { BlattWisch.TEMPO.toPx() } },
            initialValue = SheetValue.Hidden,
            confirmValueChange = confirmValueChange,
        )
    }
}

// Dieselben Parameter wie bei Material, soweit die App sie nutzt.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    val unten = BlattRahmen.navigationsleiste()
    val spur = remember { BlattSpur() }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = containerColor,
        shape = shape,
        dragHandle = dragHandle,
        contentWindowInsets = { if (spur.rollt) BlattRahmen.einsaetzeRollend() else BlattRahmen.einsaetze(unten) },
        content = { BlattInhaltRahmen(spur) { content() } },
    )
}
