package app.tryfolio.engine

import app.tryfolio.engine.Treemap.Rechteck

// Position of groups, tiles and header lines of the heatmap during zooming. The layout is at the scale of zoom level s (header line
// and margin there in real pixels); at any zoom z, k = z / s >= 1 holds. The group area grows with k, margin and
// header line keep their pixel size, the tiles fill the rest. So the header line always lies directly above its
// own tiles, and the text is never scaled.
object HeatmapZoomLage {
    // Group area from the layout on screen
    fun areaOf(g: Rechteck, k: Float, vx: Float, vy: Float) = Rechteck(g.x * k + vx, g.y * k + vy, g.w * k, g.h * k)

    // Tile t of a group g (both in the layout) on screen. rand is the margin per side, oben the distance from the
    // start of the group to the tiles (header line included), both in pixels.
    fun tileFor(t: Rechteck, g: Rechteck, rand: Float, oben: Float, k: Float, vx: Float, vy: Float): Rechteck {
        val gz = areaOf(g, k, vx, vy)
        val iw = (g.w - 2 * rand).coerceAtLeast(0f)
        val ih = (g.h - oben - rand).coerceAtLeast(0f)
        val zw = (gz.w - 2 * rand).coerceAtLeast(0f)
        val zh = (gz.h - oben - rand).coerceAtLeast(0f)
        val fx = if (iw > 0f) zw / iw else 1f
        val fy = if (ih > 0f) zh / ih else 1f
        return Rechteck(gz.x + rand + (t.x - g.x - rand) * fx, gz.y + oben + (t.y - g.y - oben) * fy, t.w * fx, t.h * fy)
    }

    // [0.78] Section of a zoomable map: screen = area times zoom plus offset (vx, vy).
    data class Ausschnitt(val zoom: Float = 1f, val vx: Float = 0f, val vy: Float = 0f) {
        val vergroessert: Boolean get() = zoom > 1.01f
    }

    // Limit the offset so that the area w x h always fills the frame completely.
    fun limited(a: Ausschnitt, w: Float, h: Float): Ausschnitt =
        a.copy(vx = a.vx.coerceIn(minOf(w - w * a.zoom, 0f), 0f), vy = a.vy.coerceIn(minOf(h - h * a.zoom, 0f), 0f))

    // Zoom around the point (mx, my) by faktor and at the same time shift by (px, py); the point under the fingers stays
    // under the fingers. Zoom between 1 and max. Invalid input (NaN on release) changes nothing.
    fun zoomViewport(a: Ausschnitt, mx: Float, my: Float, faktor: Float, px: Float, py: Float, w: Float, h: Float, max: Float): Ausschnitt {
        if (!(mx.isFinite() && my.isFinite() && faktor.isFinite() && px.isFinite() && py.isFinite()) || faktor <= 0f) return a
        val neu = (a.zoom * faktor).coerceIn(1f, max)
        val k = neu / a.zoom
        return limited(Ausschnitt(neu, mx - (mx - a.vx) * k + px, my - (my - a.vy) * k + py), w, h)
    }

    // Mouse wheel with Ctrl: one notch up (delta < 0) zooms in by RAD_SCHRITT, down zooms out.
    const val RAD_SCHRITT = 1.2f

    fun wheelZoom(a: Ausschnitt, mx: Float, my: Float, delta: Float, w: Float, h: Float, max: Float): Ausschnitt {
        if (!delta.isFinite() || delta == 0f) return a
        val f = if (delta < 0f) RAD_SCHRITT else 1f / RAD_SCHRITT
        return zoomViewport(a, mx, my, f, 0f, 0f, w, h, max)
    }

    // Zoom level for which the labelling is set: the largest level up to the zoom.
    fun levelOf(zoom: Float, stufen: List<Float>): Float = stufen.lastOrNull { it <= zoom + 1e-3f } ?: 1f

    // A gesture belongs to the map if two fingers are down or it is already zoomed in; otherwise to the page scrolling.
    fun belongsToMap(finger: Int, a: Ausschnitt): Boolean = finger >= 2 || a.vergroessert

    // Top left of a group's header line (gz on screen) in pixels, or null if the text does not lie completely within the
    // visible section sichtB x sichtH and within the group. At the left or right edge it moves into the visible
    // part of the group; nothing is shifted at top and bottom, because otherwise tiles would lie underneath.
    fun positionOfHeader(gz: Rechteck, textB: Float, textH: Float, rand: Float, padX: Float, sichtB: Float, sichtH: Float): Pair<Float, Float>? {
        val y = gz.y + rand
        if (y < 0f || y + textH > sichtH || y + textH > gz.y + gz.h) return null
        val xMin = maxOf(gz.x, 0f) + padX
        val xMax = minOf(gz.x + gz.w, sichtB) - padX - textB
        if (xMin > xMax) return null
        return xMin to y
    }
}
