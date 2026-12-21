package app.tryfolio.engine

import kotlin.math.abs

// Colouring of the globe without UI. Colours as ARGB numbers so that Compose and the widget image share them.
enum class GlobusModus {
    // Since 0.73 (overall picture): points from 0 to 100 per country from prosperity, growth, stability, governance and security
    GESAMT,
    BOERSE, WACHSTUM, AUSBLICK, INFLATION,
    // Since 0.69 (globe trend and layers): more IMF layers, business cycle phase, exchange hours and portfolio share per country
    ARBEITSLOS, SCHULDEN, LEISTUNG, PHASE, BOERSENZEIT, DEPOT,
    // Since 0.69 (chokepoints): points at the maritime trade chokepoints, countries dimmed
    ENGPAESSE,
    // Since 0.78 (country history): price to income against its own average since 1975, real stock return per year since 1870 and since 1950
    HAUSPREISE, AKTIEN1870, AKTIEN1950,
    // Since 0.78 (currency and purchasing power): price level against the user's country, exchange rate against purchasing power parity to the
    // dollar, Human Development Index and income inequality (Gini)
    PREISNIVEAU, KKP, HDI, GINI;

    // Layers with a time slider (IMF annual values)
    val mitJahr: Boolean get() = this == GESAMT || this == WACHSTUM || this == AUSBLICK || this == INFLATION || this == ARBEITSLOS || this == SCHULDEN || this == LEISTUNG ||
        this == PREISNIVEAU || this == KKP
}

// Globe colours per appearance theme (ARGB). Dark is the previous version; Light and Sepia have a light ocean and
// background, visible borders and dark labels with a light outline.
class GlobusPalette(
    val hintergrund: Int, val kugel: Int, val ohneDaten: Int, val grenze: Int, val nullwert: Int, val gedimmt: Int,
    val punktOhne: Int, val rand: Int, val nacht: Int, val schrift: Int, val schriftRand: Int, val ladeSchrift: Int,
) {
    companion object {
        val DUNKEL = GlobusPalette(
            GlobusFarbe.HINTERGRUND, GlobusFarbe.KUGEL, GlobusFarbe.OHNE_DATEN, GlobusFarbe.GRENZE, 0xFF3A3A3E.toInt(), GlobusFarbe.GEDIMMT,
            GlobusFarbe.PUNKT_OHNE, 0xFF2C2C30.toInt(), 0x8C000000.toInt(), 0xFFFFFFFF.toInt(), 0xE6101014.toInt(), 0xFF9A9AA0.toInt(),
        )
        val HELL = GlobusPalette(
            0xFFFFFFFF.toInt(), 0xFFC9D9E8.toInt(), 0xFFE2E5E8.toInt(), 0xFF7D838B.toInt(), 0xFFBFC5CC.toInt(), 0xFFE4E8EC.toInt(),
            0xFF6B7078.toInt(), 0xFFB4C2CF.toInt(), 0x3D1B2B45.toInt(), 0xFF101014.toInt(), 0xE6FFFFFF.toInt(), 0xFF5F6368.toInt(),
        )
        val SEPIA = GlobusPalette(
            Erscheinung.SEPIA_GRUND, 0xFFDCCFAE.toInt(), 0xFFEDE2C6.toInt(), 0xFF8A7557.toInt(), 0xFFC9B994.toInt(), 0xFFE8DCBE.toInt(),
            0xFF7A6A52.toInt(), 0xFFC2B28E.toInt(), 0x403A2A14.toInt(), Erscheinung.SEPIA_TEXT, 0xE6F4ECD8.toInt(), Erscheinung.SEPIA_TEXT2,
        )

        fun von(dunkel: Boolean, sepia: Boolean): GlobusPalette = if (dunkel) DUNKEL else if (sepia) SEPIA else HELL
    }
}

object GlobusFarbe {
    const val HINTERGRUND = 0xFF000000.toInt()
    // Country without data and sphere
    // Lighter than before and the ocean dark blue: countries without data stand out from the sea
    const val OHNE_DATEN = 0xFF34343A.toInt()
    const val KUGEL = 0xFF0A1424.toInt()
    const val GRENZE = 0xFF6A6A70.toInt()
    // Equally small values should stand out from „keine Daten“ (no data): minimum share of the colour
    private const val SOCKEL = 0.28f

    // Value at which the colour covers fully.
    fun fullValue(m: GlobusModus): Double = when (m) {
        // Overall points from 0 to 100: distance from the middle (50) to the full colour
        GlobusModus.GESAMT -> 50.0
        GlobusModus.BOERSE -> 3.0
        GlobusModus.WACHSTUM -> 6.0
        GlobusModus.AUSBLICK -> 2.0
        GlobusModus.INFLATION -> 15.0
        // Distance from the middle to the full colour
        GlobusModus.ARBEITSLOS -> 10.0
        GlobusModus.SCHULDEN -> 60.0
        GlobusModus.LEISTUNG -> 8.0
        GlobusModus.PHASE, GlobusModus.BOERSENZEIT, GlobusModus.DEPOT -> 1.0
        // Change in transits against the previous year in percent
        GlobusModus.ENGPAESSE -> Engpaesse.VOLL_PROZENT
        // Deviation in percent from its own average; real return per year in percent
        GlobusModus.HAUSPREISE -> 40.0
        GlobusModus.AKTIEN1870, GlobusModus.AKTIEN1950 -> 8.0
        // Percent around 100 (price level) and around 0 (purchasing power parity); index points around 0.7; Gini points around 38
        GlobusModus.PREISNIVEAU, GlobusModus.KKP -> 60.0
        GlobusModus.HDI -> 0.3
        GlobusModus.GINI -> 15.0
    }

    // Grey point of the scale: for unemployment the threshold of the EU macroeconomic imbalance procedure (10 %), for
    // government debt the Maastricht reference value (60 %), for the overall picture 50 points.
    fun middleOf(m: GlobusModus): Double = when (m) {
        GlobusModus.GESAMT -> 50.0
        GlobusModus.ARBEITSLOS -> 10.0
        GlobusModus.SCHULDEN -> 60.0
        GlobusModus.PREISNIVEAU -> 100.0
        GlobusModus.HDI -> 0.7
        GlobusModus.GINI -> 38.0
        else -> 0.0
    }

    // For unemployment and debt a low value is the good one.
    fun isLowGood(m: GlobusModus): Boolean = m == GlobusModus.ARBEITSLOS || m == GlobusModus.SCHULDEN

    // Layers without judgement: neutral above, blue below
    fun noVerdictReason(m: GlobusModus): Boolean =
        m == GlobusModus.HAUSPREISE || m == GlobusModus.PREISNIVEAU || m == GlobusModus.KKP || m == GlobusModus.GINI

    // Strength from -1 to 1; for INFLATION from 0 to 1 (values below 0 count as 0).
    fun strengthOf(m: GlobusModus, wert: Double): Float {
        val roh = ((wert - middleOf(m)) / fullValue(m)).coerceIn(-1.0, 1.0)
        val s = if (isLowGood(m)) -roh else roh
        return (if (m == GlobusModus.INFLATION) maxOf(s, 0.0) else s).toFloat()
    }

    // Colour of a country: dark grey without a value, otherwise from grey to high (up) or low (down) by magnitude. For INFLATION
    // from grey to `neutral` (no gain or loss meaning).
    fun colorFor(m: GlobusModus, wert: Double?, up: Int, down: Int, neutral: Int, p: GlobusPalette = GlobusPalette.DUNKEL): Int {
        if (wert == null || !wert.isFinite()) return p.ohneDaten
        val s = strengthOf(m, wert)
        // House prices: no judgement, neutral above, blue below
        val ziel = if (m == GlobusModus.INFLATION) neutral else if (noVerdictReason(m)) (if (s >= 0f) neutral else ERHOLUNG) else if (s >= 0f) up else down
        return blendColors(neutralGray(p), ziel, SOCKEL + (1f - SOCKEL) * abs(s))
    }

    // [0.84] Middle of the gradients in the dark theme: medium grey instead of almost black. Just above the middle the dark grey
    // turned into a dark wine red that looked stronger than the bright red far above it (debt 64 % versus
    // 116 %). Starting from medium grey, the colour only gets more saturated with distance, never darker.
    const val MITTE_DUNKEL = 0xFF6C6C74.toInt()

    fun neutralGray(p: GlobusPalette): Int = if (p === GlobusPalette.DUNKEL) MITTE_DUNKEL else p.nullwert

    // Colours of the business cycle phases: upswing up, slowdown neutral, downswing down, recovery blue.
    const val ERHOLUNG = 0xFF4C8DD6.toInt()

    fun phase(p: Fruehindikator.Phase?, up: Int, down: Int, neutral: Int, pal: GlobusPalette = GlobusPalette.DUNKEL): Int = when (p) {
        null -> pal.ohneDaten
        Fruehindikator.Phase.AUFSCHWUNG -> up
        Fruehindikator.Phase.ABSCHWAECHUNG -> neutral
        Fruehindikator.Phase.ABSCHWUNG -> down
        Fruehindikator.Phase.ERHOLUNG -> ERHOLUNG
    }

    // Exchange open in the colour up, closed dark grey, without an exchange no data.
    fun tradeOf(offen: Boolean?, up: Int, p: GlobusPalette = GlobusPalette.DUNKEL): Int = when (offen) {
        null -> p.ohneDaten
        true -> up
        false -> p.nullwert
    }

    // Portfolio share of a country (0 to 1): from this share on the colour covers fully.
    const val ANTEIL_VOLL = 0.5

    fun shareOf(a: Double?, farbe: Int, p: GlobusPalette = GlobusPalette.DUNKEL): Int {
        if (a == null || !a.isFinite() || a <= 0.0) return p.ohneDaten
        return blendColors(p.nullwert, farbe, SOCKEL + (1f - SOCKEL) * (a / ANTEIL_VOLL).coerceIn(0.0, 1.0).toFloat())
    }

    // Countries of the chokepoints layer: dimmed so that the points are in front
    const val GEDIMMT = 0xFF17171A.toInt()
    // Point without a comparison value
    const val PUNKT_OHNE = 0xFFB4B4BC.toInt()

    // Colour of a chokepoint by the change in transits in percent: grey at 0, red (down) for a decline,
    // green (up) for an increase, full at +-40 %; light grey without a comparison value.
    fun bottleneckColor(abw: Double?, up: Int, down: Int, p: GlobusPalette = GlobusPalette.DUNKEL): Int {
        if (abw == null || !abw.isFinite()) return p.punktOhne
        val s = (abw / Engpaesse.VOLL_PROZENT).coerceIn(-1.0, 1.0).toFloat()
        return blendColors(p.punktOhne, if (s >= 0f) up else down, 0.15f + 0.85f * abs(s))
    }

    fun blendColors(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun bandVote(sh: Int): Int {
            val x = (a ushr sh) and 0xFF; val y = (b ushr sh) and 0xFF
            return (x + (y - x) * k + 0.5f).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (bandVote(16) shl 16) or (bandVote(8) shl 8) or bandVote(0)
    }
}
