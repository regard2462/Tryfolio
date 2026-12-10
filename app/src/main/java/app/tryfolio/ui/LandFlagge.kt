package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Regionen

// Flache, ruhige Flagge eines Landes als kleine Vektorgrafik (kein Emoji), gedaempft und mit feinem Rand.
// Sie ist bewusst einfach gezeichnet: Streifen, Kreuze und wenige Formen, ohne Wappen und Sterne im Detail.

private val ROT = Color(0xFFC8102E)
private val BLAU = Color(0xFF1F3F8F)
private val GRUEN = Color(0xFF1E8449)
private val GELB = Color(0xFFF2C230)
private val WEISS = Color(0xFFF4F4F2)
private val SCHWARZ = Color(0xFF1B1B1B)
private val ORANGE = Color(0xFFE8782A)
private val HELLBLAU = Color(0xFF4FA3D8)

// Laendername (englisch, wie in der Wirkungskette) oder Kuerzel zum Flaggenkuerzel
private val ZUSATZ = setOf("BG", "CY", "EE", "GR", "HR", "LT", "LV", "MT", "SK", "SI", "RO", "UA", "TR", "AR", "CL", "CO", "ID", "TH", "MY", "VN", "PH", "SA", "AE", "QA", "KW", "EG", "NG", "KE", "MA", "IS", "RS", "RU", "JO", "OM")

internal fun flaggenCode(land: String): String? = when {
    land == "Euro Zone" || land == "EU" -> "EU"
    else -> Regionen.LAENDER.firstOrNull { it.en == land || it.code == land }?.code
        ?: land.uppercase().takeIf { it in ZUSATZ }
}

@Composable
internal fun LandFlagge(land: String, modifier: Modifier = Modifier) {
    val code = flaggenCode(land) ?: return
    val rand = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val form = RoundedCornerShape(2.dp)
    Canvas(modifier.width(20.dp).height(14.dp).alpha(0.9f).clip(form).border(0.5.dp, rand, form)) { zeichneFlagge(code); glanz() }
}

// Runde Flagge fuer Avatare und Filter: die Flagge fuellt die Hoehe, die Seiten werden aus der Mitte beschnitten
@Composable
internal fun LandFlaggeRund(land: String, groesse: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val code = flaggenCode(land) ?: return
    val rand = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    Canvas(modifier.androidx_size(groesse).clip(androidx.compose.foundation.shape.CircleShape).border(0.5.dp, rand, androidx.compose.foundation.shape.CircleShape)) {
        // Quadratische oder in der Mitte breite Flaggen (Schweiz, Kanada) nicht seitlich beschneiden, sonst fehlen Kreuz oder Seitenbalken
        val breite = if (code in RUND_QUADRATISCH) size.height else size.height * 1.5f
        val seite = (size.width - breite) / 2f
        inset(left = seite, top = 0f, right = seite, bottom = 0f) { zeichneFlagge(code); glanz() }
    }
}

private fun Modifier.androidx_size(d: androidx.compose.ui.unit.Dp): Modifier = this.then(Modifier.width(d).height(d))

// Dezenter Glanz von oben nach unten, damit die Flaeche nicht flach wirkt
private fun DrawScope.glanz() {
    drawRect(
        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), Color.Transparent, Color.Black.copy(alpha = 0.12f))),
        Offset.Zero, size,
    )
}

private fun DrawScope.streifenH(farben: List<Color>, anteile: FloatArray? = null) {
    val summe = anteile?.sum() ?: farben.size.toFloat()
    var y = 0f
    farben.forEachIndexed { i, f ->
        val h = size.height * ((anteile?.get(i) ?: 1f) / summe)
        drawRect(f, Offset(0f, y), Size(size.width, h + 0.5f))
        y += h
    }
}

private fun DrawScope.streifenV(farben: List<Color>, anteile: FloatArray? = null) {
    val summe = anteile?.sum() ?: farben.size.toFloat()
    var x = 0f
    farben.forEachIndexed { i, f ->
        val b = size.width * ((anteile?.get(i) ?: 1f) / summe)
        drawRect(f, Offset(x, 0f), Size(b + 0.5f, size.height))
        x += b
    }
}

private fun DrawScope.punkt(farbe: Color, mx: Float, my: Float, r: Float) = drawCircle(farbe, r, Offset(mx, my))

// Kreuz mit Mittelpunkt bei (kx, ky) in Anteilen der Breite und Hoehe, Balkenstaerke in Anteilen der Hoehe
private fun DrawScope.kreuz(farbe: Color, kx: Float, staerke: Float) {
    val d = size.height * staerke
    drawRect(farbe, Offset(0f, size.height / 2 - d / 2), Size(size.width, d))
    drawRect(farbe, Offset(size.width * kx - d / 2, 0f), Size(d, size.height))
}

// In der runden Flagge quadratisch gezeichnet, damit das Wesentliche sichtbar bleibt
private val RUND_QUADRATISCH = setOf("CH", "CA")

// Schweizer Kreuz nach Vorgabe: Arme 6/32 breit, Gesamtlaenge 20/32 der Seite, freistehend
private fun DrawScope.schweizerKreuz(farbe: Color, mx: Float, my: Float, seite: Float) {
    val lang = seite * 20f / 32f
    val dick = seite * 6f / 32f
    drawRect(farbe, Offset(mx - lang / 2, my - dick / 2), Size(lang, dick))
    drawRect(farbe, Offset(mx - dick / 2, my - lang / 2), Size(dick, lang))
}

// Vereinfachtes Ahornblatt, Mittelpunkt (mx, my), r = halbe Hoehe
private val AHORN = floatArrayOf(
    0f, -1f, 0.18f, -0.62f, 0.38f, -0.72f, 0.32f, -0.22f, 0.62f, -0.5f, 0.7f, -0.32f, 0.95f, -0.38f, 0.82f, -0.08f,
    0.92f, 0f, 0.5f, 0.32f, 0.58f, 0.5f, 0.06f, 0.44f, 0.06f, 0.9f,
)

private fun DrawScope.ahornblatt(farbe: Color, mx: Float, my: Float, r: Float) {
    val p = Path()
    val n = AHORN.size / 2
    for (i in 0 until n) {
        val x = mx + AHORN[2 * i] * r; val y = my + AHORN[2 * i + 1] * r
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    for (i in n - 1 downTo 1) p.lineTo(mx - AHORN[2 * i] * r, my + AHORN[2 * i + 1] * r)
    p.close()
    drawPath(p, farbe)
}

private fun DrawScope.nordisch(grund: Color, aussen: Color, innen: Color?) {
    drawRect(grund, Offset.Zero, size)
    kreuz(aussen, 0.36f, 0.30f)
    if (innen != null) kreuz(innen, 0.36f, 0.14f)
}

private fun DrawScope.diagonalen(farbe: Color, staerke: Float) {
    val w = size.width
    val h = size.height
    val s = Stroke(width = h * staerke)
    drawLine(farbe, Offset(0f, 0f), Offset(w, h), strokeWidth = s.width)
    drawLine(farbe, Offset(w, 0f), Offset(0f, h), strokeWidth = s.width)
}

private fun DrawScope.unionJack() {
    drawRect(BLAU, Offset.Zero, size)
    diagonalen(WEISS, 0.26f)
    diagonalen(ROT, 0.11f)
    kreuz(WEISS, 0.5f, 0.38f)
    kreuz(ROT, 0.5f, 0.22f)
}

private fun DrawScope.ring(farbe: Color, mx: Float, my: Float, radius: Float, anzahl: Int, r: Float) {
    for (i in 0 until anzahl) {
        val w = 2.0 * Math.PI * i / anzahl
        punkt(farbe, mx + (radius * Math.cos(w)).toFloat(), my + (radius * Math.sin(w)).toFloat(), r)
    }
}

private fun DrawScope.dreieckLinks(farbe: Color, tiefe: Float) {
    val p = Path().apply {
        moveTo(0f, 0f); lineTo(size.width * tiefe, size.height / 2); lineTo(0f, size.height); close()
    }
    drawPath(p, farbe)
}

private fun DrawScope.zeichneFlagge(code: String) {
    val w = size.width
    val h = size.height
    when (code) {
        "DE" -> streifenH(listOf(SCHWARZ, ROT, GELB))
        "AT" -> streifenH(listOf(ROT, WEISS, ROT))
        "CH" -> { drawRect(ROT, Offset.Zero, size); schweizerKreuz(WEISS, w / 2, h / 2, h) }
        "US" -> {
            streifenH(listOf(ROT, WEISS, ROT, WEISS, ROT, WEISS, ROT))
            drawRect(BLAU, Offset.Zero, Size(w * 0.45f, h * 4f / 7f))
            for (i in 0 until 3) for (j in 0 until 4) punkt(WEISS, w * (0.07f + j * 0.1f), h * (0.1f + i * 0.14f), h * 0.04f)
        }
        "GB" -> unionJack()
        "FR" -> streifenV(listOf(BLAU, WEISS, ROT))
        "NL" -> streifenH(listOf(ROT, WEISS, BLAU))
        "BE" -> streifenV(listOf(SCHWARZ, GELB, ROT))
        "LU" -> streifenH(listOf(ROT, WEISS, HELLBLAU))
        "IT" -> streifenV(listOf(GRUEN, WEISS, ROT))
        "ES" -> streifenH(listOf(ROT, GELB, ROT), floatArrayOf(1f, 2f, 1f))
        "PT" -> { streifenV(listOf(GRUEN, ROT), floatArrayOf(2f, 3f)); punkt(GELB, w * 0.4f, h / 2, h * 0.2f) }
        "IE" -> streifenV(listOf(GRUEN, WEISS, ORANGE))
        "SE" -> nordisch(BLAU, GELB, null)
        "DK" -> nordisch(ROT, WEISS, null)
        "NO" -> { nordisch(ROT, WEISS, null); kreuz(BLAU, 0.36f, 0.14f) }
        "FI" -> nordisch(WEISS, BLAU, null)
        "PL" -> streifenH(listOf(WEISS, ROT))
        "CZ" -> { streifenH(listOf(WEISS, ROT)); dreieckLinks(BLAU, 0.5f) }
        "HU" -> streifenH(listOf(ROT, WEISS, GRUEN))
        "CA" -> { streifenV(listOf(ROT, WEISS, ROT), floatArrayOf(1f, 2f, 1f)); ahornblatt(ROT, w / 2, h / 2, h * 0.36f) }
        "MX" -> { streifenV(listOf(GRUEN, WEISS, ROT)); punkt(Color(0xFF8D6E4A), w / 2, h / 2, h * 0.14f) }
        "BR" -> {
            drawRect(GRUEN, Offset.Zero, size)
            val p = Path().apply { moveTo(w / 2, h * 0.14f); lineTo(w * 0.86f, h / 2); lineTo(w / 2, h * 0.86f); lineTo(w * 0.14f, h / 2); close() }
            drawPath(p, GELB); punkt(BLAU, w / 2, h / 2, h * 0.24f)
        }
        "JP" -> { drawRect(WEISS, Offset.Zero, size); punkt(ROT, w / 2, h / 2, h * 0.3f) }
        "CN" -> { drawRect(ROT, Offset.Zero, size); punkt(GELB, w * 0.22f, h * 0.3f, h * 0.15f); for (i in 0 until 4) punkt(GELB, w * 0.4f, h * (0.12f + i * 0.14f), h * 0.04f) }
        "HK" -> { drawRect(ROT, Offset.Zero, size); punkt(WEISS, w / 2, h / 2, h * 0.22f) }
        "TW" -> { drawRect(ROT, Offset.Zero, size); drawRect(BLAU, Offset.Zero, Size(w * 0.5f, h * 0.5f)); punkt(WEISS, w * 0.25f, h * 0.25f, h * 0.12f) }
        "KR" -> {
            drawRect(WEISS, Offset.Zero, size)
            punkt(BLAU, w / 2, h / 2, h * 0.26f)
            drawArc(ROT, 180f, 180f, true, Offset(w / 2 - h * 0.26f, h / 2 - h * 0.26f), Size(h * 0.52f, h * 0.52f))
        }
        "IN" -> { streifenH(listOf(ORANGE, WEISS, GRUEN)); drawCircle(BLAU, h * 0.13f, Offset(w / 2, h / 2), style = Stroke(h * 0.05f)) }
        "SG" -> { streifenH(listOf(ROT, WEISS)); punkt(WEISS, w * 0.2f, h * 0.25f, h * 0.17f); punkt(ROT, w * 0.24f, h * 0.25f, h * 0.15f) }
        "IL" -> {
            drawRect(WEISS, Offset.Zero, size)
            drawRect(BLAU, Offset(0f, h * 0.12f), Size(w, h * 0.12f)); drawRect(BLAU, Offset(0f, h * 0.76f), Size(w, h * 0.12f))
            punkt(BLAU, w / 2, h / 2, h * 0.14f); punkt(WEISS, w / 2, h / 2, h * 0.07f)
        }
        "ZA" -> {
            streifenH(listOf(ROT, BLAU))
            val p = Path().apply { moveTo(0f, 0f); lineTo(w * 0.4f, h / 2); lineTo(0f, h); close() }
            drawPath(p, WEISS)
            val g = Path().apply { moveTo(0f, h * 0.14f); lineTo(w * 0.3f, h / 2); lineTo(0f, h * 0.86f); close() }
            drawPath(g, GRUEN); drawRect(GRUEN, Offset(w * 0.3f, h * 0.4f), Size(w * 0.7f, h * 0.2f))
        }
        "AU", "NZ" -> {
            drawRect(Color(0xFF14286E), Offset.Zero, size)
            drawRect(Color(0xFF14286E), Offset.Zero, Size(w * 0.5f, h * 0.5f))
            diagonalen(WEISS, 0.14f); kreuz(WEISS, 0.25f, 0.12f)
            val sterne = if (code == "AU") WEISS else ROT
            for (p in listOf(0.7f to 0.3f, 0.82f to 0.52f, 0.62f to 0.62f, 0.78f to 0.82f)) punkt(sterne, w * p.first, h * p.second, h * 0.045f)
        }
        "EU" -> {
            drawRect(Color(0xFF1F3F8F), Offset.Zero, size)
            ring(GELB, w / 2, h / 2, h * 0.32f, 12, h * 0.045f)
        }
        "BG" -> streifenH(listOf(WEISS, GRUEN, ROT))
        "CY" -> { drawRect(WEISS, Offset.Zero, size); drawOval(Color(0xFFD08B3D), Offset(w * 0.3f, h * 0.28f), Size(w * 0.4f, h * 0.26f)); drawRect(GRUEN, Offset(w * 0.34f, h * 0.66f), Size(w * 0.32f, h * 0.05f)) }
        "EE" -> streifenH(listOf(BLAU, SCHWARZ, WEISS))
        "GR" -> {
            val cols = (0 until 9).map { if (it % 2 == 0) BLAU else WEISS }
            streifenH(cols)
            drawRect(BLAU, Offset.Zero, Size(w * 0.38f, h * 5f / 9f))
            kreuz(WEISS, 0.19f, 0.12f)
            drawRect(WEISS, Offset(0f, h * 5f / 18f - h * 0.06f), Size(w * 0.38f, h * 0.12f))
        }
        "HR" -> { streifenH(listOf(ROT, WEISS, BLAU)); drawRect(ROT, Offset(w * 0.43f, h * 0.3f), Size(w * 0.14f, h * 0.4f)); drawRect(WEISS, Offset(w * 0.47f, h * 0.42f), Size(w * 0.06f, h * 0.12f)) }
        "LT" -> streifenH(listOf(GELB, GRUEN, ROT))
        "LV" -> streifenH(listOf(Color(0xFF9E1B32), WEISS, Color(0xFF9E1B32)), floatArrayOf(2f, 1f, 2f))
        "MT" -> { streifenV(listOf(WEISS, ROT)); drawRect(Color(0xFF9A9A9A), Offset(w * 0.1f, h * 0.1f), Size(w * 0.12f, h * 0.2f)) }
        "SK" -> { streifenH(listOf(WEISS, BLAU, ROT)); drawRect(ROT, Offset(w * 0.22f, h * 0.18f), Size(w * 0.2f, h * 0.64f)); drawRect(WEISS, Offset(w * 0.3f, h * 0.3f), Size(w * 0.04f, h * 0.3f)) }
        "SI" -> { streifenH(listOf(WEISS, BLAU, ROT)); drawRect(BLAU, Offset(w * 0.12f, h * 0.1f), Size(w * 0.2f, h * 0.36f)) }
        "RO" -> streifenV(listOf(BLAU, GELB, ROT))
        "UA" -> streifenH(listOf(Color(0xFF2F63B5), GELB))
        "RU" -> streifenH(listOf(WEISS, Color(0xFF2F4FA0), ROT))
        "RS" -> streifenH(listOf(ROT, Color(0xFF2F4FA0), WEISS))
        "IS" -> { drawRect(BLAU, Offset.Zero, size); kreuz(WEISS, 0.36f, 0.34f); kreuz(ROT, 0.36f, 0.18f) }
        "TR" -> { drawRect(ROT, Offset.Zero, size); punkt(WEISS, w * 0.38f, h / 2, h * 0.26f); punkt(ROT, w * 0.43f, h / 2, h * 0.21f) }
        "AR" -> { streifenH(listOf(HELLBLAU, WEISS, HELLBLAU)); punkt(GELB, w / 2, h / 2, h * 0.1f) }
        "CL" -> { streifenH(listOf(WEISS, ROT)); drawRect(BLAU, Offset.Zero, Size(w * 0.33f, h * 0.5f)) }
        "CO" -> streifenH(listOf(GELB, BLAU, ROT), floatArrayOf(2f, 1f, 1f))
        "ID" -> streifenH(listOf(ROT, WEISS))
        "TH" -> streifenH(listOf(ROT, WEISS, BLAU, WEISS, ROT), floatArrayOf(1f, 1f, 2f, 1f, 1f))
        "MY" -> { streifenH(listOf(ROT, WEISS, ROT, WEISS, ROT, WEISS, ROT)); drawRect(BLAU, Offset.Zero, Size(w * 0.5f, h * 4f / 7f)); punkt(GELB, w * 0.25f, h * 0.28f, h * 0.12f) }
        "VN" -> { drawRect(ROT, Offset.Zero, size); punkt(GELB, w / 2, h / 2, h * 0.22f) }
        "QA" -> streifenV(listOf(WEISS, ROT.copy(red = 0.54f, green = 0.08f, blue = 0.22f)), floatArrayOf(0.3f, 0.7f))
        "KW" -> {
            streifenH(listOf(GRUEN, WEISS, ROT))
            val p = Path().apply { moveTo(0f, 0f); lineTo(w * 0.28f, h / 3f); lineTo(w * 0.28f, h * 2f / 3f); lineTo(0f, h); close() }
            drawPath(p, SCHWARZ)
        }
        "PH" -> { streifenH(listOf(BLAU, ROT)); dreieckLinks(WEISS, 0.45f); punkt(GELB, w * 0.14f, h / 2, h * 0.09f) }
        "SA" -> { drawRect(Color(0xFF1E7A4A), Offset.Zero, size); drawRect(WEISS, Offset(w * 0.25f, h * 0.4f), Size(w * 0.5f, h * 0.05f)); drawRect(WEISS, Offset(w * 0.3f, h * 0.6f), Size(w * 0.4f, h * 0.04f)) }
        "AE" -> { streifenH(listOf(GRUEN, WEISS, SCHWARZ)); drawRect(ROT, Offset.Zero, Size(w * 0.25f, h)) }
        "EG" -> { streifenH(listOf(ROT, WEISS, SCHWARZ)); punkt(GELB, w / 2, h / 2, h * 0.09f) }
        "NG" -> streifenV(listOf(GRUEN, WEISS, GRUEN))
        "KE" -> { streifenH(listOf(SCHWARZ, ROT, GRUEN), floatArrayOf(2f, 2f, 2f)); punkt(WEISS, w / 2, h / 2, h * 0.2f) }
        "MA" -> { drawRect(ROT, Offset.Zero, size); drawCircle(Color(0xFF1E7A4A), h * 0.2f, Offset(w / 2, h / 2), style = Stroke(h * 0.06f)) }
        "JO" -> {
            streifenH(listOf(SCHWARZ, WEISS, GRUEN))
            drawPath(Path().apply { moveTo(0f, 0f); lineTo(w * 0.42f, h / 2f); lineTo(0f, h); close() }, ROT)
        }
        "OM" -> { streifenH(listOf(WEISS, ROT, GRUEN)); drawRect(ROT, Offset.Zero, Size(w * 0.28f, h)) }
        else -> drawRect(Color(0xFF888888), Offset.Zero, size)
    }
}
