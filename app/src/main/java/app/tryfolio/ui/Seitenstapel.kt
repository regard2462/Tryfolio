package app.tryfolio.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Pages above the home page as a stack. Unlike a NavHost, every page in the stack stays composed, also
// the home page, so that the page below is visible immediately on swiping away. Sheets come from below and
// glide out downward, the quick guide fades in and out.
class Seitenstapel internal constructor(private val scope: CoroutineScope, gespeichert: List<Pair<Long, String>>) {

    // Height of the area in pixels, the path of a page from the bottom to its place.
    var hoehe by mutableFloatStateOf(0f)

    // IDs stay the same across a recreation of the Activity, so that the saved state matches each page
    private var naechsteId = (gespeichert.maxOfOrNull { it.first } ?: 0L) + 1L

    // All pages, bottom first; also those currently leaving.
    val eintraege = mutableStateListOf<Eintrag>()

    // Images of home page sheets that come back after a page opened from them.
    val heimBilder = mutableStateMapOf<Any, @Composable () -> Unit>()

    // true if there is no page above level index (-1 = home page), not even a leaving one.
    fun freeOnes(index: Int): Boolean = eintraege.size <= index + 1

    // true if the page directly above level index is being swiped away or is leaving.
    fun isUncovered(index: Int): Boolean {
        val darueber = eintraege.getOrNull(index + 1) ?: return true
        return !darueber.eingang && (darueber.y > 0f || darueber.geht)
    }

    val heimEbene = Ebene(frei = { freeOnes(-1) }, aufgedeckt = { isUncovered(-1) }, bilder = heimBilder)

    // A page as the level for the sheets that open it.
    fun holderLevel(e: Eintrag): Ebene = Ebene(frei = { freeOnes(eintraege.indexOf(e)) }, aufgedeckt = { isUncovered(eintraege.indexOf(e)) }, bilder = e.bilder)

    init {
        gespeichert.forEach { (id, route) -> eintraege += Eintrag(id, route).also { e -> e.eingang = false } }
    }

    // A page in the stack. y: downward offset in pixels, alpha: opacity.
    inner class Eintrag(val id: Long, val route: String) {
        // Sheets glide in from below and can be swiped away; the quick guide only fades in.
        val blatt: Boolean = route != "guide"
        var y by mutableFloatStateOf(0f)
        var alpha by mutableFloatStateOf(1f)
        // true while the page is gliding in. The page below then stays visible unchanged.
        var eingang by mutableStateOf(true)
        // true as soon as the page leaves the stack, even if the animation is still running.
        var geht by mutableStateOf(false)
        // Images of its sheets that come back after a page opened from them.
        val bilder = mutableStateMapOf<Any, @Composable () -> Unit>()
        private var job: Job? = null

        val hoehe: Float get() = this@Seitenstapel.hoehe.coerceAtLeast(1f)

        // Stop a running movement, e.g. when the finger grabs the page.
        // A page on its way out (geht) stays open if the finger grabs it and brings it back to its place.
        fun buyAndHold() {
            job?.cancel()
            job = null
            eingang = false
            geht = false
        }

        internal fun animateShift(ziel: Float, spec: AnimationSpec<Float>, v0: Float = 0f, danach: () -> Unit = {}) {
            job?.cancel()
            job = scope.launch {
                animate(y, ziel, v0, spec) { wert, _ -> y = wert }
                y = ziel
                job = null
                danach()
            }
        }

        internal fun animateDim(ziel: Float, spec: AnimationSpec<Float>, danach: () -> Unit = {}) {
            job?.cancel()
            job = scope.launch {
                animate(alpha, ziel, 0f, spec) { wert, _ -> alpha = wert }
                alpha = ziel
                job = null
                danach()
            }
        }

        // After a swipe gesture all the way out: the page continues at finger speed and becomes at most
        // gently faster, then it leaves the stack.
        fun closeIt(v0: Float = 0f, fertig: () -> Unit = {}) {
            geht = true
            eingang = false
            val (ms, easing) = settleMotion(hoehe - y, v0)
            animateShift(hoehe, tween(ms, easing = easing)) { removeEntry(this); fertig() }
        }

        // After a swipe gesture back into place.
        fun navigateBack(v0: Float = 0f, fertig: () -> Unit = {}) {
            animateShift(0f, spring(dampingRatio = 1f, stiffness = 700f), v0) { fertig() }
        }
    }

    // Pages that are not currently leaving.
    val offen: List<Eintrag> get() = eintraege.filter { !it.geht }

    val leer: Boolean get() = eintraege.none { !it.geht }

    fun topEntry(): Eintrag? = eintraege.lastOrNull { !it.geht }

    // New page on top of the stack: sheets glide in from below, the quick guide fades in.
    fun openResource(route: String) {
        val e = Eintrag(naechsteId++, route)
        if (e.blatt) {
            e.y = e.hoehe
            e.animateShift(0f, tween(SHEET_IN_MS, easing = EASE_IN_PLACE)) { e.eingang = false }
        } else {
            e.alpha = 0f
            e.animateDim(1f, tween(FADE_MS)) { e.eingang = false }
        }
        eintraege += e
        TippRuecksetzer.trigger()
    }

    // Close a page without gesture (arrow, back button): start gently, then swiftly out.
    fun closeIt(e: Eintrag? = topEntry()) {
        val ziel = e ?: return
        if (ziel.geht) return
        TippRuecksetzer.trigger()
        ziel.geht = true
        ziel.eingang = false
        if (ziel.blatt) ziel.animateShift(ziel.hoehe, tween(SHEET_OUT_MS, easing = EASE_OUT_OF_VIEW)) { removeEntry(ziel) }
        else ziel.animateDim(0f, tween(FADE_MS)) { removeEntry(ziel) }
    }

    // System back gesture with preview: the top page follows the progress (0 to 1).
    fun previewOf(e: Eintrag, fortschritt: Float) {
        e.buyAndHold()
        val p = fortschritt.coerceIn(0f, 1f)
        if (e.blatt) e.y = EASE_OUT_OF_VIEW.transform(p) * e.hoehe else e.alpha = 1f - p
    }

    // System back gesture cancelled: page back to its place.
    fun cancelPreview(e: Eintrag) {
        if (e.blatt) e.animateShift(0f, tween(SHEET_OUT_MS, easing = EASE_IN_PLACE)) else e.animateDim(1f, tween(SHEET_OUT_MS))
    }

    private fun removeEntry(e: Eintrag) {
        eintraege.remove(e)
        TippRuecksetzer.trigger()
    }

    // Drawn are the top page and the one below, which becomes visible as soon as the top one moves.
    fun isShown(index: Int): Boolean {
        // Index -1 = home page. Leaving pages lie on top and are drawn until they are gone.
        return index >= eintraege.indexOfLast { !it.geht } - 1
    }

    companion object {
        // Run-out over weg pixels at v0 pixels per second: constant if the finger was fast enough, otherwise
        // uniformly accelerated so that the page is down after at most 320 ms. Result: duration in ms, progression.
        fun settleMotion(weg: Float, v0: Float): Pair<Int, Easing> {
            if (weg <= 1f) return 1 to LinearEasing
            val v = v0.coerceAtLeast(0f)
            val linear = if (v > 0f) weg / v else Float.MAX_VALUE
            val sek = linear.coerceIn(AUSLAUF_MIN_S, AUSLAUF_MAX_S)
            // Initial slope in the progression from 0 to 1: finger speed times duration divided by distance, 1 = uniform
            val s0 = (v * sek / weg).coerceIn(0f, 1f)
            return (sek * 1000f).toInt().coerceAtLeast(1) to Easing { t -> s0 * t + (1f - s0) * t * t }
        }

        private const val AUSLAUF_MIN_S = 0.12f
        private const val AUSLAUF_MAX_S = 0.32f

        fun saver(scope: CoroutineScope): Saver<Seitenstapel, Any> = Saver(
            save = { stapel -> ArrayList(stapel.eintraege.filter { !it.geht }.map { "${it.id}|${it.route}" }) },
            restore = { gespeichert ->
                val liste = (gespeichert as? List<*>).orEmpty().mapNotNull { zeile ->
                    val text = zeile as? String ?: return@mapNotNull null
                    val id = text.substringBefore('|').toLongOrNull() ?: return@mapNotNull null
                    id to text.substringAfter('|')
                }
                Seitenstapel(scope, liste)
            },
        )

        const val SHEET_IN_MS = 360
        const val SHEET_OUT_MS = 280
        const val FADE_MS = 700

        // Gliding in: start fast, come to rest gently.
        val EASE_IN_PLACE = CubicBezierEasing(0.2f, 0f, 0f, 1f)

        // Gliding out without gesture: start gently, then swiftly out.
        val EASE_OUT_OF_VIEW = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    }
}

@Composable
fun rememberPageStack(): Seitenstapel {
    val scope = rememberCoroutineScope()
    return rememberSaveable(saver = Seitenstapel.saver(scope)) { Seitenstapel(scope, emptyList()) }
}

// The page in which a content lies; null outside the stack (then without swipe gesture).
val LocalSeite = staticCompositionLocalOf<Seitenstapel.Eintrag?> { null }

// Position and opacity when drawing, opaque background, touches do not reach the pages below.
// Covered pages are not drawn. The background also covers the status bar, the content keeps the
// system bars free itself and consumes them, so that headers do not count them again.
@Composable
fun PageFrame(eintrag: Seitenstapel.Eintrag, ebene: Ebene, sichtbar: Boolean, oben: Boolean, grund: Color, content: @Composable () -> Unit) {
    val fokus = LocalFocusManager.current
    LaunchedEffect(oben) {
        if (!oben) fokus.clearFocus(force = true)
        TippRuecksetzer.trigger()
    }
    CompositionLocalProvider(LocalSeite provides eintrag, LocalEbene provides ebene) {
        Box(Modifier.fillMaxSize()) {
            // When swiping away the search the background stays in the app's color, the page below appears only at the end
            if (eintrag.route == "search") {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = eintrag.y / eintrag.hoehe
                            alpha = if (eintrag.eingang || eintrag.y <= 0f || !sichtbar) 0f else (1f - ((p - 0.8f) / 0.2f)).coerceIn(0f, 1f)
                        }
                        .background(grund),
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = eintrag.y
                        alpha = if (sichtbar) eintrag.alpha else 0f
                    }
                    .then(if (oben) Modifier else Modifier.clearAndSetSemantics {})
                    // Receiver over the whole area, so that finger taps do not go to the page below
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Final) } }
                    .background(grund)
                    .systemBarsPadding(),
            ) { content() }
            // Image of a sheet of this page while the page opened from it lies above: fully composed,
            // drawn only when swiping away, so that the page does not stutter when starting
            if (eintrag.bilder.isNotEmpty()) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = eintrag.y; alpha = if (sichtbar && ebene.aufgedeckt()) eintrag.alpha else 0f }) {
                    eintrag.bilder.forEach { (k, bild) -> key(k) { bild() } }
                }
            }
        }
    }
}
