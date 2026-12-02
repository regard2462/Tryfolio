package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.OptionsVola
import app.tryfolio.engine.VolaKegel084
import app.tryfolio.i18n.EtfVola084Texte

// Options-Volatilitaetskegel (Volatility Cone, 0.84): kompakte Canvas-Grafik der realisierten Volatilitaetsbaender
// (Min bis Max, 25 bis 75 Prozent, Median) ueber 10 bis 126 Handelstage mit aktuellen RV- und ATM-IV-Punkten
// sowie kurzer Einordnungstabelle. Plattformneutral fuer Android und Desktop.
@Composable
internal fun VolaKegelKarte(
    dailyCloses: List<Double>,
    atmIv30: Double?,
    ivStruktur: List<OptionsVola.Punkt> = emptyList(),
) {
    val strukturPaare = remember(ivStruktur) { ivStruktur.map { it.tage to it.iv } }
    val kegel = remember(dailyCloses, atmIv30, strukturPaare) {
        VolaKegel084.berechnen(dailyCloses, atmIv30, strukturPaare)
    } ?: return

    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    val dunkel = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bandFarbe = if (dunkel) Color(0xFF5DA3FA) else Kategorie.blau
    val spanneAlpha = if (dunkel) 0.28f else 0.16f
    val kernAlpha = if (dunkel) 0.52f else 0.34f
    val spanneLegAlpha = if (dunkel) 0.45f else 0.32f
    val kernLegAlpha = if (dunkel) 0.75f else 0.60f
    // Klare Trennung zwischen realisierter Volatilitaet (Tuerkis) und ATM-IV (Orange-Rot) im Hell- wie Dunkelmodus
    val rvFarbe = if (dunkel) Color(0xFF2DD4BF) else Color(0xFF0E8A8A)
    val ivFarbe = if (dunkel) Color(0xFFFB923C) else Color(0xFFD9480F)
    val hatIv = kegel.baender.any { it.iv != null }

    // Kopfzeile mit optionaler Einordnung der ATM-IV
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(EtfVola084Texte.t("vk.titel"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        kegel.einstufung?.let { lage ->
            val farbe = when (lage) {
                VolaKegel084.Lage.NIEDRIG -> signal.up
                VolaKegel084.Lage.NORMAL -> grau
                VolaKegel084.Lage.HOCH -> signal.warn
            }
            Text(
                EtfVola084Texte.t("vk.lage." + lage.name),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = farbe,
                maxLines = 1,
                softWrap = false,
            )
        }
    }

    // Exakte Extremwerte aus der Tabelle fuer die Kopfzeile, Y-Skala mit leichtem Rand fuer das Diagramm
    val tabMin = remember(kegel) { kegel.baender.minOf { it.min } }
    val tabMax = remember(kegel) { kegel.baender.maxOf { it.max } }
    val yMin = remember(kegel) {
        val lo = kegel.baender.minOf { b -> listOfNotNull(b.min, b.aktuell, b.iv).min() }
        (lo * 0.85).coerceAtLeast(0.0)
    }
    val yMax = remember(kegel) {
        val hi = kegel.baender.maxOf { b -> listOfNotNull(b.max, b.aktuell, b.iv).max() }
        (hi * 1.08).coerceAtLeast(yMin + 0.05)
    }

    // Extremwerte aus denselben Daten wie die Tabelle ueber dem Diagramm
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            EtfVola084Texte.t("vk.spalteMax") + " " + Fmt.pct(tabMax * 100.0, 0),
            style = MaterialTheme.typography.labelSmall,
            color = grau,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            EtfVola084Texte.t("vk.spalteMin") + " " + Fmt.pct(tabMin * 100.0, 0),
            style = MaterialTheme.typography.labelSmall,
            color = grau,
            maxLines = 1,
            softWrap = false,
        )
    }

    // Kompakte Canvas-Grafik: Min-Max-Band, P25-P75-Band, Median-Linie, RV-Kurve und ATM-IV-Punkte
    val raster = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val grund = MaterialTheme.colorScheme.background
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(148.dp)
            .padding(horizontal = 20.dp, vertical = 6.dp),
    ) {
        val n = kegel.baender.size
        if (n < 2) return@Canvas
        val randX = 10.dp.toPx()
        val randY = 8.dp.toPx()
        val nutzW = (size.width - 2f * randX).coerceAtLeast(1f)
        val nutzH = (size.height - 2f * randY).coerceAtLeast(1f)
        val spanne = (yMax - yMin).coerceAtLeast(1e-6)

        fun xPos(i: Int): Float = randX + nutzW * i.toFloat() / (n - 1).toFloat()
        fun yPos(v: Double): Float {
            val norm = ((v - yMin) / spanne).coerceIn(0.0, 1.0).toFloat()
            return randY + nutzH * (1f - norm)
        }

        // Dezente horizontale Hilfslinien
        for (k in 0..2) {
            val y = randY + nutzH * k / 2f
            drawLine(raster, Offset(randX, y), Offset(size.width - randX, y), strokeWidth = 1.dp.toPx())
        }

        // Band-Polygon zwischen oberer und unterer Reihe
        fun bandPfad(oben: (VolaKegel084.Band) -> Double, unten: (VolaKegel084.Band) -> Double): Path = Path().apply {
            kegel.baender.forEachIndexed { i, b ->
                val x = xPos(i)
                val y = yPos(oben(b))
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            for (i in n - 1 downTo 0) {
                lineTo(xPos(i), yPos(unten(kegel.baender[i])))
            }
            close()
        }

        drawPath(bandPfad({ it.max }, { it.min }), color = bandFarbe.copy(alpha = spanneAlpha))
        drawPath(bandPfad({ it.p75 }, { it.p25 }), color = bandFarbe.copy(alpha = kernAlpha))

        // Median-Linie
        val medPfad = Path().apply {
            kegel.baender.forEachIndexed { i, b ->
                val x = xPos(i)
                val y = yPos(b.median)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(medPfad, color = bandFarbe, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))

        // Aktuelle realisierte Volatilitaet (Linie + Punkte)
        val rvPfad = Path().apply {
            kegel.baender.forEachIndexed { i, b ->
                val x = xPos(i)
                val y = yPos(b.aktuell)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(rvPfad, color = rvFarbe, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        val rvRadius = 3.5.dp.toPx()
        kegel.baender.forEachIndexed { i, b ->
            drawCircle(rvFarbe, radius = rvRadius, center = Offset(xPos(i), yPos(b.aktuell)))
        }

        // Aktuelle ATM-IV (Verbindungslinie + hervorgehobene Punkte mit hellem Kern)
        val ivPunkte = kegel.baender.mapIndexedNotNull { i, b -> b.iv?.let { Offset(xPos(i), yPos(it)) } }
        if (ivPunkte.size >= 2) {
            val ivPfad = Path().apply {
                ivPunkte.forEachIndexed { idx, pt -> if (idx == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y) }
            }
            drawPath(ivPfad, color = ivFarbe, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        }
        val ivAussen = 4.5.dp.toPx()
        val ivInnen = 2.dp.toPx()
        ivPunkte.forEach { pt ->
            drawCircle(ivFarbe, radius = ivAussen, center = pt)
            drawCircle(grund, radius = ivInnen, center = pt)
        }
    }

    // X-Achsen-Beschriftung (Fenster in Handelstagen)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        kegel.baender.forEach { b ->
            Text(
                EtfVola084Texte.t("vk.tage", b.fenster.toString()),
                style = MaterialTheme.typography.labelSmall,
                color = grau,
                maxLines = 1,
                softWrap = false,
            )
        }
    }

    // Kompakte Legende in zwei sauberen Zeilen
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendePunkt(bandFarbe.copy(alpha = spanneLegAlpha), EtfVola084Texte.t("vk.legendeSpanne"))
        LegendePunkt(bandFarbe.copy(alpha = kernLegAlpha), EtfVola084Texte.t("vk.legendeKern"))
        LegendePunkt(bandFarbe, EtfVola084Texte.t("vk.legendeMedian"))
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 2.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendePunkt(rvFarbe, EtfVola084Texte.t("vk.legendeRv"))
        if (hatIv) LegendePunkt(ivFarbe, EtfVola084Texte.t("vk.legendeIv"))
    }

    // Kurze Einordnungstabelle je Fenster
    val kopf = buildList {
        add(EtfVola084Texte.t("vk.spalteFenster"))
        add(EtfVola084Texte.t("vk.spalteMin"))
        add(EtfVola084Texte.t("vk.spalteMedian"))
        add(EtfVola084Texte.t("vk.spalteMax"))
        add(EtfVola084Texte.t("vk.spalteRv"))
        if (hatIv) add(EtfVola084Texte.t("vk.spalteIv"))
    }
    val zeilen = kegel.baender.map { b ->
        buildList {
            add(EtfVola084Texte.t("vk.tage", b.fenster.toString()))
            add(Fmt.pct(b.min * 100.0, 0))
            add(Fmt.pct(b.median * 100.0, 0))
            add(Fmt.pct(b.max * 100.0, 0))
            add(Fmt.pct(b.aktuell * 100.0, 0))
            if (hatIv) add(b.iv?.let { Fmt.pct(it * 100.0, 0) }.orEmpty())
        }
    }
    FesteTabelle(kopf, zeilen, Modifier.padding(top = 2.dp))
    Text(
        EtfVola084Texte.t("vk.hinweis", kegel.tageBasis.toString()),
        style = MaterialTheme.typography.labelSmall,
        color = grau,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
}

@Composable
private fun LegendePunkt(farbe: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(farbe))
        Spacer(Modifier.width(4.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}
