package app.tryfolio.engine

// Remove the background of a company logo: logos with their own single-colour surface are cut out. Pure calculation on
// ARGB values (row by row), without UI and without platform calls.
object LogoFreistellen {

    // Pixels whose colour deviates from the edge colour by no more than TOLERANZ in any channel count as surface.
    const val TOLERANZ = 40

    // Minimum share of opaque edge pixels (rounded corners may be transparent) and share of those that must
    // equal the edge colour for the edge to count as uniform.
    private const val RAND_DECKEND = 0.6
    private const val RAND_EINHEITLICH = 0.92

    // Maximum share of the surface that may be removed; otherwise the image was almost single-coloured and stays as it is.
    private const val MAX_ENTFERNT = 0.97

    // Maximum share of an enclosed surface-colour area in the drawing area that becomes transparent as a letter hole.
    private const val LOCH_ANTEIL = 0.05
    private const val UMRISS_ANTEIL = 0.4

    private fun alpha(p: Int) = (p ushr 24) and 0xFF
    private fun redChannel(p: Int) = (p shr 16) and 0xFF
    private fun greenChannel(p: Int) = (p shr 8) and 0xFF
    private fun blueChannel(p: Int) = p and 0xFF

    private fun gapOf(p: Int, ref: Int): Int =
        maxOf(kotlin.math.abs(redChannel(p) - redChannel(ref)), kotlin.math.abs(greenChannel(p) - greenChannel(ref)), kotlin.math.abs(blueChannel(p) - blueChannel(ref)))

    // Edge length (pixels) at which logos are read for cutting out, decolouring and masking. Enough for twice the
    // display size of the largest logos at triple density without filling the memory.
    const val AUFLOESUNG = 384

    // Common number for all soft edges: distance of the mark from the surface colour that the majority of its
    // pixels (median) reaches. A pixel with this distance is fully mark, a pixel with half the distance half. This is the
    // linear unmixing (color-to-alpha): edge pixels of surface and mark keep their mixing share instead of
    // vanishing completely or staying completely at a hard threshold. Without mark pixels 255 applies.
    fun inkScale(px: IntArray, ref: Int, toleranz: Int = TOLERANZ): Int {
        val verteilung = IntArray(256)
        var n = 0
        for (p in px) {
            if (alpha(p) <= 200) continue
            val d = gapOf(p, ref)
            if (d > toleranz) { verteilung[d]++; n++ }
        }
        if (n == 0) return 255
        var summe = 0
        for (d in 0 until 256) { summe += verteilung[d]; if (summe * 2 >= n) return maxOf(d, toleranz * 2) }
        return 255
    }

    // Share of the mark (0 to 1) for a distance d: below a small noise band (JPEG flicker of the surface)
    // zero, above the scale one, in between linear.
    fun inkShare(d: Int, skala: Int): Double {
        val tot = maxOf(6.0, skala * 0.08)
        return ((d - tot) / (skala - tot)).coerceIn(0.0, 1.0)
    }

    // Edge colour if the edge is opaque and uniform, otherwise null (gradient, photo, free-standing mark).
    fun edgeColor(px: IntArray, breite: Int, hoehe: Int): Int? {
        if (breite < 4 || hoehe < 4 || px.size < breite * hoehe) return null
        val rand = ArrayList<Int>()
        for (x in 0 until breite) { rand += px[x]; rand += px[(hoehe - 1) * breite + x] }
        for (y in 1 until hoehe - 1) { rand += px[y * breite]; rand += px[y * breite + breite - 1] }
        val deckend = rand.filter { alpha(it) > 200 }
        if (deckend.size < rand.size * RAND_DECKEND) return null
        // Most frequent colour as reference (the mean would land in between with two colours)
        val bezug = deckend.groupingBy { (redChannel(it) shr 3 shl 10) or (greenChannel(it) shr 3 shl 5) or (blueChannel(it) shr 3) }.eachCount()
            .maxByOrNull { it.value }?.key ?: return null
        val kandidaten = deckend.filter { ((redChannel(it) shr 3 shl 10) or (greenChannel(it) shr 3 shl 5) or (blueChannel(it) shr 3)) == bezug }
        val r = kandidaten.sumOf { redChannel(it) } / kandidaten.size
        val g = kandidaten.sumOf { greenChannel(it) } / kandidaten.size
        val b = kandidaten.sumOf { blueChannel(it) } / kandidaten.size
        val ref = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        val gleich = deckend.count { gapOf(it, ref) <= TOLERANZ }
        if (gleich < deckend.size * RAND_EINHEITLICH) return null
        return ref
    }

    // Make the surface transparent from the image edge. Pixels within the mark that are not connected to the edge stay.
    // Pixels near the tolerance limit become partly transparent. Without a uniform edge the image comes back unchanged.
    fun cutOutBackground(px: IntArray, breite: Int, hoehe: Int, toleranz: Int = TOLERANZ, lochAnteil: Double = LOCH_ANTEIL): IntArray {
        val ref = edgeColor(px, breite, hoehe) ?: return px
        val n = breite * hoehe
        val flaeche = BooleanArray(n)
        val stapel = IntArray(n)
        var oben = 0
        fun isBackgroundPixel(i: Int): Boolean {
            val p = px[i]
            return alpha(p) <= 200 || gapOf(p, ref) <= toleranz
        }
        fun capture(i: Int) {
            if (!flaeche[i] && isBackgroundPixel(i)) { flaeche[i] = true; stapel[oben++] = i }
        }
        for (x in 0 until breite) { capture(x); capture((hoehe - 1) * breite + x) }
        for (y in 0 until hoehe) { capture(y * breite); capture(y * breite + breite - 1) }
        while (oben > 0) {
            val i = stapel[--oben]
            val x = i % breite; val y = i / breite
            if (x > 0) capture(i - 1)
            if (x < breite - 1) capture(i + 1)
            if (y > 0) capture(i - breite)
            if (y < hoehe - 1) capture(i + breite)
        }
        val entfernt = flaeche.count { it }
        if (entfernt > n * MAX_ENTFERNT) return px
        // Enclosed spots in the surface colour that only correspond to letter holes (each at most LOCH_ANTEIL of the
        // mark, such as the inside of o, p, a) also become transparent. Larger spots stay (white hole in the mark).
        val zeichenFlaeche = n - entfernt
        val grenze = (zeichenFlaeche * lochAnteil).toInt()
        val besucht = BooleanArray(n)
        val gebiet = ArrayList<Int>()
        val gebiete = ArrayList<IntArray>()
        val farbigZahl = (0 until n).count { !flaeche[it] && !isBackgroundPixel(it) }
        for (s in 0 until n) {
            if (flaeche[s] || besucht[s] || !isBackgroundPixel(s)) continue
            gebiet.clear()
            oben = 0; stapel[oben++] = s; besucht[s] = true
            while (oben > 0) {
                val i = stapel[--oben]; gebiet += i
                val x = i % breite; val y = i / breite
                if (x > 0 && !flaeche[i - 1] && !besucht[i - 1] && isBackgroundPixel(i - 1)) { besucht[i - 1] = true; stapel[oben++] = i - 1 }
                if (x < breite - 1 && !flaeche[i + 1] && !besucht[i + 1] && isBackgroundPixel(i + 1)) { besucht[i + 1] = true; stapel[oben++] = i + 1 }
                if (y > 0 && !flaeche[i - breite] && !besucht[i - breite] && isBackgroundPixel(i - breite)) { besucht[i - breite] = true; stapel[oben++] = i - breite }
                if (y < hoehe - 1 && !flaeche[i + breite] && !besucht[i + breite] && isBackgroundPixel(i + breite)) { besucht[i + breite] = true; stapel[oben++] = i + breite }
            }
            gebiete += gebiet.toIntArray()
        }
        // Large areas also only fill the frame of an outline mark (frame with stroke) if together they make up at least
        // 40 % of the area of everything coloured. A hole in a solid mark is smaller and stays.
        val umriss = gebiete.sumOf { it.size } >= farbigZahl * UMRISS_ANTEIL
        for (g in gebiete) if (umriss || g.size <= grenze) for (i in g) flaeche[i] = true
        // Soft edge: the surface and a fringe of two pixels around it are unmixed against the edge colour.
        // An edge pixel of surface and mark gets its mark share as opacity and the pure mark colour
        // (color-to-alpha). This keeps the anti-aliasing of the original, and no light or grey
        // rim from the surface colour remains. Everything further inside stays unchanged.
        val skala = inkScale(px, ref, toleranz)
        var nah = flaeche
        for (runde in 0 until 2) {
            val neu = nah.copyOf()
            for (i in 0 until n) {
                if (nah[i]) continue
                val x = i % breite; val y = i / breite
                if ((x > 0 && nah[i - 1]) || (x < breite - 1 && nah[i + 1]) || (y > 0 && nah[i - breite]) || (y < hoehe - 1 && nah[i + breite])) neu[i] = true
            }
            nah = neu
        }
        val aus = px.copyOf(n)
        val rr = redChannel(ref); val rg = greenChannel(ref); val rb = blueChannel(ref)
        for (i in 0 until n) {
            if (!nah[i]) continue
            val p = px[i]
            if (alpha(p) <= 200) {
                // Transparent spots of the original: gone completely in the surface, unchanged in the fringe
                if (flaeche[i]) aus[i] = p and 0xFFFFFF
                continue
            }
            val d = gapOf(p, ref)
            val t = inkShare(d, skala)
            if (t >= 1.0) continue
            if (t <= 0.0) { aus[i] = p and 0xFFFFFF; continue }
            // Colour unmixed with the true mixing share, opacity with the share without the noise band
            val c = d / skala.toDouble()
            val r = (rr + (redChannel(p) - rr) / c).toInt().coerceIn(0, 255)
            val g = (rg + (greenChannel(p) - rg) / c).toInt().coerceIn(0, 255)
            val b = (rb + (blueChannel(p) - rb) / c).toInt().coerceIn(0, 255)
            val a = (alpha(p) * t).toInt().coerceIn(0, 255)
            aus[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return aus
    }

    // For dark surfaces: dark parts of a multicoloured mark become light, light coloured parts stay (navy frame
    // with an orange cube). Colouring everything would make the coloured parts white. Null if there is no significant light coloured
    // share (from 4 % of the opaque pixels) or nothing dark, then colouring the whole mark is enough.
    fun brightenDarkPixels(px: IntArray): IntArray? {
        fun lightness(p: Int) = (0.2126 * redChannel(p) + 0.7152 * greenChannel(p) + 0.0722 * blueChannel(p)) / 255.0
        var deckend = 0; var bunt = 0; var dunkel = 0
        for (p in px) {
            if (alpha(p) <= 128) continue
            deckend++
            val l = lightness(p)
            val mx = maxOf(redChannel(p), greenChannel(p), blueChannel(p)); val mn = minOf(redChannel(p), greenChannel(p), blueChannel(p))
            if (l >= 0.35 && mx > 0 && (mx - mn).toDouble() / mx >= 0.35) bunt++
            if (l < 0.22) dunkel++
        }
        if (deckend == 0 || dunkel == 0 || bunt < deckend * 0.04) return null
        return IntArray(px.size) { i ->
            val p = px[i]
            val t = ((0.42 - lightness(p)) / 0.2).coerceIn(0.0, 1.0)
            if (t == 0.0) p else {
                fun k(v: Int) = (v + (255 - v) * t).toInt().coerceIn(0, 255)
                (alpha(p) shl 24) or (k(redChannel(p)) shl 16) or (k(greenChannel(p)) shl 8) or k(blueChannel(p))
            }
        }
    }

    // Cut off the transparent margin (with a little air) so that the cut-out mark fills the space.
    // Returns pixels, width and height; without visible content the image unchanged.
    fun trimCard(px: IntArray, breite: Int, hoehe: Int, luft: Double = 0.04): Triple<IntArray, Int, Int> {
        var x0 = breite; var y0 = hoehe; var x1 = -1; var y1 = -1
        for (y in 0 until hoehe) for (x in 0 until breite) {
            if (alpha(px[y * breite + x]) > 24) {
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
            }
        }
        if (x1 < 0) return Triple(px, breite, hoehe)
        val l = (maxOf(x1 - x0, y1 - y0) * luft).toInt()
        x0 = (x0 - l).coerceAtLeast(0); y0 = (y0 - l).coerceAtLeast(0)
        x1 = (x1 + l).coerceAtMost(breite - 1); y1 = (y1 + l).coerceAtMost(hoehe - 1)
        val nb = x1 - x0 + 1; val nh = y1 - y0 + 1
        if (nb == breite && nh == hoehe) return Triple(px, breite, hoehe)
        val aus = IntArray(nb * nh)
        for (y in 0 until nh) for (x in 0 until nb) aus[y * nb + x] = px[(y0 + y) * breite + x0 + x]
        return Triple(aus, nb, nh)
    }

    // Logos with their own single-colour surface on which the mark sits small in the middle (Apple: 100 pixels, apple just under
    // half): square crop around the mark so that it fills ZIEL_ANTEIL of the edge, missing spots in the
    // edge colour. Null if there is no uniform edge or the mark is already large enough.
    const val ZIEL_ANTEIL = 0.62
    private const val KLEIN_AB = 0.5

    fun plateFrame(px: IntArray, breite: Int, hoehe: Int): Triple<IntArray, Int, Int>? {
        val ref = edgeColor(px, breite, hoehe) ?: return null
        var x0 = breite; var y0 = hoehe; var x1 = -1; var y1 = -1
        for (y in 0 until hoehe) for (x in 0 until breite) {
            val p = px[y * breite + x]
            if (alpha(p) > 128 && gapOf(p, ref) > TOLERANZ) {
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
            }
        }
        if (x1 < 0) return null
        val inhalt = maxOf(x1 - x0 + 1, y1 - y0 + 1)
        val kante = minOf(breite, hoehe)
        if (inhalt >= kante * KLEIN_AB) return null
        val s = (inhalt / ZIEL_ANTEIL).toInt().coerceIn(inhalt + 2, kante)
        val mx = (x0 + x1) / 2; val my = (y0 + y1) / 2
        val sx = mx - s / 2; val sy = my - s / 2
        val aus = IntArray(s * s)
        for (y in 0 until s) for (x in 0 until s) {
            val qx = sx + x; val qy = sy + y
            aus[y * s + x] = if (qx in 0 until breite && qy in 0 until hoehe) px[qy * breite + qx] else ref
        }
        return Triple(aus, s, s)
    }

    // Simple icon instead of photo or flag (images from external sources such as prediction markets): almost square, no
    // stripes, and at most five colours cover almost all opaque pixels, either in the whole image with a transparent
    // or uniform edge (also coloured as with category tiles) or without a softly fading fringe of 12 %.
    // Measured on images from Polymarket and Kalshi: icons from 0.92 (without fringe from 0.95), photos at most 0.75.
    // Landscape flags drop out via the aspect ratio, striped flags via the stripes.
    fun isSimpleSymbol(px: IntArray, breite: Int, hoehe: Int): Boolean {
        if (breite < 8 || hoehe < 8 || px.size < breite * hoehe) return false
        if (maxOf(breite, hoehe) > minOf(breite, hoehe) * 1.25) return false
        if (drawStripe(px, breite, hoehe)) return false
        if (isFlagWithDisc(px, breite, hoehe)) return false
        val rand = ArrayList<Int>()
        for (x in 0 until breite) { rand += px[x]; rand += px[(hoehe - 1) * breite + x] }
        for (y in 1 until hoehe - 1) { rand += px[y * breite]; rand += px[y * breite + breite - 1] }
        val durchsichtig = rand.count { alpha(it) < 40 } >= rand.size * RAND_DECKEND
        if ((durchsichtig || edgeColor(px, breite, hoehe) != null) && colorShare(px.asList()) >= 0.9) return true
        val m = (minOf(breite, hoehe) * 0.12).toInt()
        val innen = ArrayList<Int>()
        for (y in m until hoehe - m) for (x in m until breite - m) innen += px[y * breite + x]
        // Without fringe with eight colours and a little more leeway, so that tiles with a gentle gradient count too
        return colorShare(innen, 8, 32) >= 0.93
    }

    // Flat flag with a single-colour field and a centred disc (Japan): the field reaches the edge, the disc
    // is round (frame square, area about pi/4 of the frame), sits in the middle and measures a good half of the side.
    // Icons on tiles have smaller marks or other shapes.
    fun isFlagWithDisc(px: IntArray, breite: Int, hoehe: Int): Boolean {
        val ref = edgeColor(px, breite, hoehe) ?: return false
        var x0 = breite; var y0 = hoehe; var x1 = -1; var y1 = -1; var zahl = 0
        for (y in 0 until hoehe) for (x in 0 until breite) {
            val p = px[y * breite + x]
            if (alpha(p) > 200 && gapOf(p, ref) > TOLERANZ) {
                zahl++
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
            }
        }
        if (zahl == 0) return false
        val bw = (x1 - x0 + 1).toDouble(); val bh = (y1 - y0 + 1).toDouble()
        if (kotlin.math.abs(bw - bh) > 0.06 * maxOf(bw, bh)) return false
        val seite = minOf(breite, hoehe).toDouble()
        if (bw < 0.5 * seite || bw > 0.7 * seite) return false
        val mx = (x0 + x1 + 1) / 2.0; val my = (y0 + y1 + 1) / 2.0
        if (kotlin.math.abs(mx - breite / 2.0) > 0.05 * breite || kotlin.math.abs(my - hoehe / 2.0) > 0.05 * hoehe) return false
        val fuellung = zahl / (bw * bh)
        return fuellung in 0.70..0.86
    }

    // Prepare an icon from an external source for recolouring. With a softly fading edge (neither uniform nor transparent)
    // a fringe of 12 % is dropped; the ground is then the edge of the inner part or its most frequent colour. With a transparent
    // edge the ground is null.
    class SymbolTeile(val px: IntArray, val breite: Int, val hoehe: Int, val grund: Int?)

    fun symbolParts(px: IntArray, breite: Int, hoehe: Int): SymbolTeile {
        edgeColor(px, breite, hoehe)?.let { return SymbolTeile(px, breite, hoehe, it) }
        var rand = 0; var durch = 0
        for (x in 0 until breite) { rand += 2; if (alpha(px[x]) < 40) durch++; if (alpha(px[(hoehe - 1) * breite + x]) < 40) durch++ }
        for (y in 1 until hoehe - 1) { rand += 2; if (alpha(px[y * breite]) < 40) durch++; if (alpha(px[y * breite + breite - 1]) < 40) durch++ }
        if (durch >= rand * RAND_DECKEND) return SymbolTeile(px, breite, hoehe, null)
        val m = (minOf(breite, hoehe) * 0.12).toInt()
        val ib = breite - 2 * m; val ih = hoehe - 2 * m
        if (ib < 4 || ih < 4) return SymbolTeile(px, breite, hoehe, null)
        val innen = IntArray(ib * ih) { px[(it / ib + m) * breite + it % ib + m] }
        val grund = edgeColor(innen, ib, ih) ?: run {
            val deckend = innen.filter { alpha(it) > 200 }
            if (deckend.isEmpty()) null
            else bucketColor(deckend.groupingBy { levelOf(it) }.eachCount().maxByOrNull { it.value }!!.key)
        }
        return SymbolTeile(innen, ib, ih, grund)
    }

    // Mark of a two-tone icon without a surface: the opaque pixels are split by brightness into two groups
    // (Otsu threshold), the smaller group is the mark (white mark on a coloured tile, also with a gradient).
    // Soft edge over a band between the groups. White with opacity = ink, like inkMask.
    fun glyphByLightness(px: IntArray): IntArray = lightnessGroups(px).first

    // Mask of the mark and whether it is the lighter group. With several hues (yellow surface, green angle, white
    // wreath) there is no single mark: then white is paper and everything coloured is ink, as in inkMatrix.
    private fun lightnessGroups(px: IntArray): Pair<IntArray, Boolean> {
        fun lightness(p: Int) = (299 * redChannel(p) + 587 * greenChannel(p) + 114 * blueChannel(p)) / 1000
        if (hasMultipleHues(px)) return IntArray(px.size) { i ->
            val p = px[i]
            val t = (8.0 * (0.97 - lightness(p) / 255.0)).coerceIn(0.0, 1.0)
            ((t * alpha(p)).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
        } to false
        val verteilung = IntArray(256)
        var n = 0
        for (p in px) if (alpha(p) > 200) { verteilung[lightness(p)]++; n++ }
        if (n == 0) return IntArray(px.size) to false
        val summe = (0 until 256).sumOf { it.toLong() * verteilung[it] }
        var unten = 0L; var nUnten = 0; var besteZwischen = -1.0; var schwelle = 128
        for (t in 0 until 256) {
            nUnten += verteilung[t]; unten += t.toLong() * verteilung[t]
            val nOben = n - nUnten
            if (nUnten == 0 || nOben == 0) continue
            val mu = unten.toDouble() / nUnten; val mo = (summe - unten).toDouble() / nOben
            val zwischen = nUnten.toDouble() * nOben * (mu - mo) * (mu - mo)
            if (zwischen > besteZwischen) { besteZwischen = zwischen; schwelle = t }
        }
        var nU = 0; var sU = 0L; var sO = 0L
        for (t in 0 until 256) if (t <= schwelle) { nU += verteilung[t]; sU += t.toLong() * verteilung[t] } else sO += t.toLong() * verteilung[t]
        val nO = n - nU
        val mittelU = if (nU > 0) sU / nU.toDouble() else 0.0
        val mittelO = if (nO > 0) sO / nO.toDouble() else 255.0
        val zeichenOben = nO <= nU
        val band = maxOf(12.0, (mittelO - mittelU) * 0.25)
        // Edge midway between the two groups (the Otsu threshold lies, with a gap, at the edge of the lower one)
        val mitte = (mittelU + mittelO) / 2
        return IntArray(px.size) { i ->
            val p = px[i]
            val l = lightness(p).toDouble()
            val t = ((if (zeichenOben) l - mitte else mitte - l) / band + 0.5).coerceIn(0.0, 1.0)
            ((t * alpha(p)).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
        } to zeichenOben
    }

    // Black and white for logos with their own surface without a uniform edge (gradient, two-colour edge): mark and ground
    // by brightness groups, the mark in the opposite tone to the ground. If the mark is lighter, the ground becomes black and the
    // mark white, otherwise the reverse. Opacity stays.
    fun monochromeByLightness(px: IntArray): IntArray {
        val (maske, zeichenHell) = lightnessGroups(px)
        return IntArray(px.size) { i ->
            val t = (maske[i] ushr 24) / 255.0
            val v = (if (zeichenHell) 255 * t else 255 * (1 - t)).toInt().coerceIn(0, 255)
            (alpha(px[i]) shl 24) or (v shl 16) or (v shl 8) or v
        }
    }

    // At least two clearly different hues with at least 10 % of the opaque pixels each (colour wheel in 30-degree
    // steps, neighbouring steps count together). Gradients in one hue and white or black do not count.
    fun hasMultipleHues(px: IntArray): Boolean {
        val stufen = IntArray(12)
        var n = 0
        for (p in px) {
            if (alpha(p) <= 200) continue
            n++
            val r = redChannel(p); val g = greenChannel(p); val b = blueChannel(p)
            val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
            if (mx < 40 || mx - mn < 0.25 * mx) continue
            val d = (mx - mn).toDouble()
            val ton = when (mx) {
                r -> ((g - b) / d).let { if (it < 0) it + 6 else it }
                g -> (b - r) / d + 2
                else -> (r - g) / d + 4
            } * 60
            stufen[(ton / 30).toInt().coerceIn(0, 11)]++
        }
        if (n == 0) return false
        val stark = BooleanArray(12) { stufen[it] >= n * 0.1 }
        // Count groups of neighbouring strong steps on the colour wheel
        if (stark.all { it }) return false
        var gruppen = 0
        for (i in 0 until 12) if (stark[i] && !stark[(i + 11) % 12]) gruppen++
        return gruppen >= 2
    }

    // Share of the opaque pixels close to one of the n most frequent colours (steps of 16 per channel).
    private fun colorShare(px: List<Int>, n: Int = 5, nah: Int = 24): Double {
        val deckend = px.filter { alpha(it) > 200 }
        if (deckend.size < px.size * 0.04) return 0.0
        val stufen = deckend.groupingBy { levelOf(it) }.eachCount()
        val palette = stufen.entries.sortedByDescending { it.value }.take(n).map { bucketColor(it.key) }
        return deckend.count { p -> palette.any { gapOf(p, it) <= nah } }.toDouble() / deckend.size
    }

    private fun levelOf(p: Int) = ((redChannel(p) shr 4) shl 8) or ((greenChannel(p) shr 4) shl 4) or (blueChannel(p) shr 4)
    private fun bucketColor(k: Int) =
        (0xFF shl 24) or ((((k shr 8) and 15) * 16 + 8) shl 16) or ((((k shr 4) and 15) * 16 + 8) shl 8) or ((k and 15) * 16 + 8)

    // Striped flag: at least three quarters of the rows (or columns) are single-coloured, in at least two colours.
    private fun drawStripe(px: IntArray, breite: Int, hoehe: Int): Boolean {
        fun singleColorOf(linie: List<Int>): Int? {
            val deckend = linie.filter { alpha(it) > 200 }
            if (deckend.size < linie.size * 0.9) return null
            val ref = bucketColor(deckend.groupingBy { levelOf(it) }.eachCount().maxByOrNull { it.value }!!.key)
            return if (deckend.count { gapOf(it, ref) <= TOLERANZ } >= deckend.size * RAND_EINHEITLICH) ref else null
        }
        val zeilen = (0 until hoehe).map { y -> (0 until breite).map { x -> px[y * breite + x] } }
        val spalten = (0 until breite).map { x -> (0 until hoehe).map { y -> px[y * breite + x] } }
        for (linien in listOf(zeilen, spalten)) {
            val farben = linien.mapNotNull { singleColorOf(it) }
            if (farben.size < linien.size * 0.75) continue
            val verschieden = ArrayList<Int>()
            for (f in farben) if (verschieden.all { gapOf(f, it) > 60 }) verschieden += f
            if (verschieden.size >= 2) return true
        }
        return false
    }

    // Is the surface light enough for a white ground (brightness from 0.6)? Otherwise black ground with a white mark.
    fun isLightBackground(ref: Int): Boolean = (0.299 * redChannel(ref) + 0.587 * greenChannel(ref) + 0.114 * blueChannel(ref)) / 255.0 >= 0.6

    // Black and white for logos with their own surface: what resembles the surface colour ref becomes ground, everything else mark
    // in the opposite tone. The share follows linearly the distance to the surface colour (inkScale), so that edges stay soft instead of
    // jagged. Opacity stays.
    fun blackAndWhite(px: IntArray, ref: Int, toleranz: Int = TOLERANZ): IntArray {
        val grund = if (isLightBackground(ref)) 255 else 0
        val zeichen = 255 - grund
        val skala = inkScale(px, ref, toleranz)
        return IntArray(px.size) { i ->
            val p = px[i]
            val t = inkShare(gapOf(p, ref), skala)
            val v = (grund + (zeichen - grund) * t).toInt().coerceIn(0, 255)
            (alpha(p) shl 24) or (v shl 16) or (v shl 8) or v
        }
    }

    // Black and white without background: mask of the mark (white, opacity = ink), coloured black or white
    // when drawing. With surface colour grund (logo with its own surface) everything resembling it is dropped, also
    // enclosed spots such as the inside of an o. Without grund a free-standing disc or plate is
    // recognised (plattenfarbe) and removed likewise. Otherwise white spots that are completely enclosed by the mark
    // become transparent; white parts on the outer edge belong to the mark (white a with an orange arc).
    fun inkMask(px: IntArray, breite: Int, hoehe: Int, grund: Int?, toleranz: Int = TOLERANZ, schaelenMitGrund: Boolean = false): IntArray {
        val n = breite * hoehe
        val tinte = IntArray(n) { alpha(px[it]) }
        fun shouldDeductSbc(ref: Int) {
            // Linear unmixing against the surface colour: edge pixels keep their mark share as opacity
            val skala = inkScale(px, ref, toleranz)
            for (i in 0 until n) tinte[i] = (tinte[i] * inkShare(gapOf(px[i], ref), skala)).toInt()
        }
        if (grund != null) shouldDeductSbc(grund)
        // Peel layers: as long as the remaining shape is a single-colour plate (disc, frame, oval), it is dropped.
        // Only without a known surface: if the surface (grund) has already been subtracted, the rest is the mark itself, even if it
        // looks like a frame (Deutsche Bank: frame with stroke), and must not be peeled away.
        var geschaelt = false
        for (runde in 0 until (if (grund == null || schaelenMitGrund) 3 else 0)) {
            val jetzt = IntArray(n) { (tinte[it].coerceIn(0, 255) shl 24) or (px[it] and 0xFFFFFF) }
            val platte = detectPlate(jetzt, breite, hoehe, toleranz) ?: break
            geschaelt = true
            if (!platte.second) {
                val vorher = tinte.copyOf()
                shouldDeductSbc(platte.first)
                // If a solid disc without a mark remains, the plate itself was the mark (ring around a white centre)
                if (hasSolidBlob(tinte, breite, hoehe)) {
                    for (i in 0 until n) tinte[i] = if (isNearlyWhite(px[i])) 0 else vorher[i]
                    break
                }
                continue
            }
            // The mark is cut out (white waves in a green square): holes become ink, the plate is dropped
            val aussen = outsideMask(jetzt, breite, hoehe)
            for (i in 0 until n) tinte[i] = if (aussen[i]) 0 else (255 - 2 * tinte[i].coerceIn(0, 255)).coerceAtLeast(0)
            break
        }
        if (grund == null && !geschaelt) {
            val jetzt = IntArray(n) { (tinte[it].coerceIn(0, 255) shl 24) or (px[it] and 0xFFFFFF) }
            val aussen = outsideMask(jetzt, breite, hoehe)
            val weiss = BooleanArray(n) { tinte[it] > 128 && isNearlyWhite(px[it]) }
            // Walk white areas one by one; if none of its pixels touches the exterior or the image edge, it is a hole
            val gesehen = BooleanArray(n)
            val stapel = IntArray(n)
            val gebiet = ArrayList<Int>()
            for (s in 0 until n) {
                if (!weiss[s] || gesehen[s]) continue
                gebiet.clear()
                var oben = 0; stapel[oben++] = s; gesehen[s] = true
                var offen = false
                while (oben > 0) {
                    val i = stapel[--oben]; gebiet += i
                    val x = i % breite; val y = i / breite
                    if (x == 0 || y == 0 || x == breite - 1 || y == hoehe - 1) offen = true
                    for (j in neighborsOf(i, x, y, breite, hoehe)) {
                        if (j < 0) continue
                        if (aussen[j]) offen = true
                        if (weiss[j] && !gesehen[j]) { gesehen[j] = true; stapel[oben++] = j }
                    }
                }
                if (!offen) for (i in gebiet) tinte[i] = 0
            }
            // If a solid, compact disc without holes remains (multicoloured coin with a white mark up to the edge),
            // the white is the mark and is cut out
            if (hasSolidBlob(tinte, breite, hoehe)) {
                val weissZahl = (0 until n).count { tinte[it] > 128 && isNearlyWhite(px[it]) }
                if (weissZahl >= (0 until n).count { tinte[it] > 128 } * 0.05) for (i in 0 until n) if (isNearlyWhite(px[i])) tinte[i] = 0
            }
        }
        if (geschaelt) removeSpecks(tinte, breite, hoehe)
        return IntArray(n) { (tinte[it].coerceIn(0, 255) shl 24) or 0xFFFFFF }
    }

    // Remove small ink remnants after peeling (light fringe, edge dots) below 0.4 % of the drawing area.

    // A shape in one piece, compact like a circle or square, without significant holes.
    private fun hasSolidBlob(tinte: IntArray, breite: Int, hoehe: Int): Boolean {
        val n = breite * hoehe
        val jetzt = IntArray(n) { tinte[it].coerceIn(0, 255) shl 24 }
        val aussen = outsideMask(jetzt, breite, hoehe)
        var innen = 0; var deckend = 0; var umfang = 0
        for (i in 0 until n) {
            if (aussen[i]) continue
            innen++
            if (tinte[i] > 128) deckend++
            if (neighborsOf(i, i % breite, i / breite, breite, hoehe).any { it < 0 || aussen[it] }) umfang++
        }
        if (innen == 0 || umfang == 0) return false
        return innen - deckend < innen * 0.02 && 4 * Math.PI * innen / (umfang.toDouble() * umfang) >= 0.9 &&
            partsOf(aussen, breite, hoehe, innen / 100) == 1
    }
    private fun removeSpecks(tinte: IntArray, breite: Int, hoehe: Int) {
        val n = breite * hoehe
        val voll = BooleanArray(n) { tinte[it] > 64 }
        val gesamt = voll.count { it }
        if (gesamt == 0) return
        val grenze = maxOf(3, gesamt / 250)
        val gesehen = BooleanArray(n)
        val stapel = IntArray(n)
        val gebiet = ArrayList<Int>()
        for (s in 0 until n) {
            if (!voll[s] || gesehen[s]) continue
            gebiet.clear()
            var oben = 0; stapel[oben++] = s; gesehen[s] = true
            while (oben > 0) {
                val i = stapel[--oben]; gebiet += i
                for (j in neighborsOf(i, i % breite, i / breite, breite, hoehe)) if (j >= 0 && voll[j] && !gesehen[j]) { gesehen[j] = true; stapel[oben++] = j }
            }
            if (gebiet.size < grenze) for (i in gebiet) {
                tinte[i] = 0
                for (j in neighborsOf(i, i % breite, i / breite, breite, hoehe)) if (j >= 0 && !voll[j]) tinte[j] = 0
            }
        }
    }

    // Number of connected pieces outside the exterior (without crumbs up to mindestens pixels).
    private fun partsOf(aussen: BooleanArray, breite: Int, hoehe: Int, mindestens: Int): Int {
        val n = breite * hoehe
        val gesehen = BooleanArray(n)
        val stapel = IntArray(n)
        var zahl = 0
        for (s in 0 until n) {
            if (aussen[s] || gesehen[s]) continue
            var oben = 0; stapel[oben++] = s; gesehen[s] = true
            var groesse = 0
            while (oben > 0) {
                val i = stapel[--oben]; groesse++
                for (j in neighborsOf(i, i % breite, i / breite, breite, hoehe)) if (j >= 0 && !aussen[j] && !gesehen[j]) { gesehen[j] = true; stapel[oben++] = j }
            }
            if (groesse > mindestens) zahl++
        }
        return zahl
    }

    private fun neighborsOf(i: Int, x: Int, y: Int, breite: Int, hoehe: Int) = intArrayOf(
        if (x > 0) i - 1 else -1, if (x < breite - 1) i + 1 else -1,
        if (y > 0) i - breite else -1, if (y < hoehe - 1) i + breite else -1,
    )

    private fun isNearlyWhite(p: Int): Boolean {
        val r = redChannel(p); val g = greenChannel(p); val b = blueChannel(p)
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        return (0.299 * r + 0.587 * g + 0.114 * b) / 255.0 >= 0.8 && (mx - mn) <= 0.25 * mx
    }

    // Transparent exterior: reachable from the image edge across all barely opaque pixels.
    private fun outsideMask(px: IntArray, breite: Int, hoehe: Int): BooleanArray {
        val n = breite * hoehe
        val aussen = BooleanArray(n)
        val stapel = IntArray(n)
        var oben = 0
        fun auf(i: Int) { if (!aussen[i] && alpha(px[i]) <= 128) { aussen[i] = true; stapel[oben++] = i } }
        for (x in 0 until breite) { auf(x); auf((hoehe - 1) * breite + x) }
        for (y in 0 until hoehe) { auf(y * breite); auf(y * breite + breite - 1) }
        while (oben > 0) {
            val i = stapel[--oben]
            for (j in neighborsOf(i, i % breite, i / breite, breite, hoehe)) if (j >= 0) auf(j)
        }
        return aussen
    }

    // Colour of a free-standing disc or plate: the shape fills its frame to a large extent (from 72 %, a
    // disc has 79 %), its outer edge is single-coloured, and enough mark in a different colour remains. Otherwise null
    // (the shape itself is the mark).
    fun plateColor(px: IntArray, breite: Int, hoehe: Int, toleranz: Int = TOLERANZ): Int? = detectPlate(px, breite, hoehe, toleranz)?.first

    // Plate colour and whether the mark consists only of holes in the plate (then invert instead of subtract).
    private fun detectPlate(px: IntArray, breite: Int, hoehe: Int, toleranz: Int): Pair<Int, Boolean>? {
        val n = breite * hoehe
        if (n == 0 || px.size < n) return null
        val aussen = outsideMask(px, breite, hoehe)
        var x0 = breite; var y0 = hoehe; var x1 = -1; var y1 = -1; var deckend = 0
        // Outermost ring is anti-aliased (mixed colour); the edge colour comes from the ring directly behind it
        val ring1 = BooleanArray(n)
        var innen = 0
        for (i in 0 until n) {
            if (aussen[i]) continue
            innen++
            val x = i % breite; val y = i / breite
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
            if (alpha(px[i]) <= 128) continue
            deckend++
            if (neighborsOf(i, x, y, breite, hoehe).any { it < 0 || aussen[it] }) ring1[i] = true
        }
        val rand = ArrayList<Int>()
        for (i in 0 until n) {
            if (aussen[i] || ring1[i] || alpha(px[i]) <= 128) continue
            if (neighborsOf(i, i % breite, i / breite, breite, hoehe).any { it >= 0 && ring1[it] }) rand += px[i]
        }
        if (deckend == 0 || rand.isEmpty()) return null
        val rahmen = (x1 - x0 + 1) * (y1 - y0 + 1)
        // Holes in the plate count towards the shape. A plate is large, in one piece and compact (circle, square),
        // lettering and glyphs are jagged or break into parts.
        if (innen < rahmen * 0.62 || innen < n * 0.25) return null
        val umfang = ring1.count { it }
        if (4 * Math.PI * innen / (umfang.toDouble() * umfang) < 0.7) return null
        if (partsOf(aussen, breite, hoehe, innen / 100) != 1) return null
        val bezug = rand.groupingBy { (redChannel(it) shr 3 shl 10) or (greenChannel(it) shr 3 shl 5) or (blueChannel(it) shr 3) }.eachCount()
            .maxByOrNull { it.value }?.key ?: return null
        val kandidaten = rand.filter { ((redChannel(it) shr 3 shl 10) or (greenChannel(it) shr 3 shl 5) or (blueChannel(it) shr 3)) == bezug }
        val ref = (0xFF shl 24) or ((kandidaten.sumOf { redChannel(it) } / kandidaten.size) shl 16) or
            ((kandidaten.sumOf { greenChannel(it) } / kandidaten.size) shl 8) or (kandidaten.sumOf { blueChannel(it) } / kandidaten.size)
        if (rand.count { gapOf(it, ref) <= toleranz } < rand.size * 0.8) return null
        var anders = 0; var loecher = 0
        for (i in 0 until n) {
            if (aussen[i]) continue
            if (alpha(px[i]) <= 128) loecher++ else if (gapOf(px[i], ref) > toleranz) anders++
        }
        // More holes than differently coloured: the mark is cut out (the fringe around the holes otherwise counts as different)
        if (loecher >= (deckend + loecher) * 0.02 && loecher >= anders) {
            // A single round hole is not a cut-out mark but the centre of a ring (the ring is the mark)
            val loch = IntArray(n) { if (!aussen[it] && alpha(px[it]) <= 128) 255 else 0 }
            if (hasSolidBlob(loch, breite, hoehe)) return null
            return ref to true
        }
        if (anders >= deckend * 0.04) return ref to false
        return null
    }

    // Shrunk to at most n by n (mean per block, aspect ratio stays), for the analysis and small displays.
    fun downscaleBitmap(px: IntArray, breite: Int, hoehe: Int, n: Int): Triple<IntArray, Int, Int> {
        if (breite <= n && hoehe <= n) return Triple(px, breite, hoehe)
        val f = maxOf(breite, hoehe).toDouble() / n
        val nb = (breite / f).toInt().coerceAtLeast(1)
        val nh = (hoehe / f).toInt().coerceAtLeast(1)
        val aus = IntArray(nb * nh)
        for (y in 0 until nh) for (x in 0 until nb) {
            val x0 = (x * f).toInt(); val x1 = ((x + 1) * f).toInt().coerceIn(x0 + 1, breite)
            val y0 = (y * f).toInt(); val y1 = ((y + 1) * f).toInt().coerceIn(y0 + 1, hoehe)
            var a = 0; var r = 0; var g = 0; var b = 0; var c = 0
            for (yy in y0 until y1) for (xx in x0 until x1) {
                val p = px[yy * breite + xx]
                val pa = alpha(p)
                // weighted by opacity so that transparent pixels do not distort the colour
                a += pa; r += redChannel(p) * pa; g += greenChannel(p) * pa; b += blueChannel(p) * pa; c++
            }
            aus[y * nb + x] = if (a == 0) 0 else ((a / c) shl 24) or ((r / a) shl 16) or ((g / a) shl 8) or (b / a)
        }
        return Triple(aus, nb, nh)
    }
}
