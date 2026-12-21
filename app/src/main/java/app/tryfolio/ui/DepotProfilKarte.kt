package app.tryfolio.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.Lang
import app.tryfolio.data.Valuation
import app.tryfolio.engine.DepotProfil
import app.tryfolio.i18n.DepotProfilTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Portfolio profile in analytics (assets page, directly below the ring): radar with six axes, core statement, one row per axis
// with six dots that expands into the individual checks, below it three tiles on diversification, risk and dividends.
// Calculation in engine/DepotProfil.kt, loading in DepotProfilLader.kt. The display recalculates nothing during composition: results
// come from produceState, texts are only assembled from finished numbers.

private fun t(k: String, vararg w: String): String = DepotProfilTexte.text(I18n.lang == Lang.DE, k, w.toList())

// Texts of the evaluations (0.81): reasons for „nicht geprueft“ (not checked) and the tiles
private fun tA(k: String, vararg w: String): String = app.tryfolio.i18n.AuswertungTexte.text(I18n.lang == Lang.DE, k, w.toList())

// Why an axis or check is not checked: how much of the portfolio has data and from when it is checked
private fun axisReason(a: DepotProfil.AchsenErgebnis): String {
    val g = a.pruefungen.maxOfOrNull { it.geprueft } ?: 0.0
    return if (g > 0.0) tA("np.achse", Fmt.pct(g * 100.0, 0), Fmt.pct(DepotProfil.MIN_GEPRUEFT * 100.0, 0))
    else if (a.achse == DepotProfil.Achse.BEWERTUNG || a.achse == DepotProfil.Achse.WACHSTUM || a.achse == DepotProfil.Achse.GESUNDHEIT) tA("np.aktien")
    else tA("np.achse.keine")
}


// Width from which radar and rows are side by side (tablet, desktop); narrower they are one below the other
private val BREIT_AB = 560.dp

// Width of the whole area from which the three tiles are side by side; below that they are one below the other so that no
// value wraps or is cut off
private val KACHELN_NEBEN_AB = 316.dp

@Composable
internal fun PortfolioProfileCard(state: AppState, valuation: Valuation, account: Account, onOpen: (String) -> Unit, onWerkzeug: (String?) -> Unit) {
    if (valuation.positions.isEmpty()) return
    val schluessel = valuation.positions.joinToString("|") { "${it.key}:${it.qty}" }
    val basisTeil by produceState(Teil<DepotProfilLader.Basis>(false, null), schluessel) { value = Teil(true, DepotProfilLader.basisOf(state, valuation)) }
    val basis = basisTeil.wert
    val profil by produceState<DepotProfil.Profil?>(null, schluessel, basis) {
        value = if (basis == null) null else DepotProfilLader.profileOf(state, valuation, basis)
    }
    val risiko by produceState(Teil<DepotProfil.RisikoKachel>(false, null), schluessel) { value = Teil(true, DepotProfilLader.riskOf(state)) }
    val dividende by produceState(Teil<DepotProfil.DivKachel>(false, null), schluessel) { value = Teil(true, DepotProfilLader.dividendsOf(state, valuation, account)) }
    // Without network or with Yahoo switched off, empty tiles are a lack of prices
    val leerGrund = app.tryfolio.engine.Runde12.groundFor(state.market.isOffline(), app.tryfolio.engine.Quellenwahl.isMainSourceOff())
    // Without a ratable position there is nothing to show
    if (basisTeil.fertig && basis == null) return

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
        ProfileCardBody(profil, onOpen, onWerkzeug)
        Spacer(Modifier.height(12.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val neben = maxWidth >= KACHELN_NEBEN_AB
            val streu = basis?.kachel
            if (neben) {
                // Plain row: each tile as tall as its content. Measuring twice (equal height) crashes in Compose (1800)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DiversificationTile(streu, Modifier.weight(1f)) { onWerkzeug(PortfolioTool.DIVERSIFICATION.name) }
                    RiskTileView(risiko, Modifier.weight(1f), leerGrund) { onWerkzeug(PortfolioTool.PERFORMANCE.name) }
                    DividendTileView(dividende, Modifier.weight(1f), leerGrund) { onWerkzeug(PortfolioTool.DIVIDENDS.name) }
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DiversificationTile(streu, Modifier.fillMaxWidth()) { onWerkzeug(PortfolioTool.DIVERSIFICATION.name) }
                    RiskTileView(risiko, Modifier.fillMaxWidth(), leerGrund) { onWerkzeug(PortfolioTool.PERFORMANCE.name) }
                    DividendTileView(dividende, Modifier.fillMaxWidth(), leerGrund) { onWerkzeug(PortfolioTool.DIVIDENDS.name) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ------------------------------------------------------------------------------------------------------ Card with radar

@Composable
private fun ProfileCardBody(profil: DepotProfil.Profil?, onOpen: (String) -> Unit, onWerkzeug: (String?) -> Unit) {
    var infoOffen by rememberSheetOpen("DepotProfilKarte:infoOffen#1")
    // Which axis is expanded is preserved when rotating the device
    var offen by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        ProfileHeaderRow(t("titel"), profil?.let { it.punkte to it.moeglich }) { infoOffen = true }
        if (profil == null) {
            Text(S.toolLoading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
        } else if (profil.geprueftZahl == 0) {
            Text(t("leer"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp))
        } else {
            val kern = remember(profil, I18n.lang) { keyStatementText(DepotProfil.coreOf(profil)) }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                if (maxWidth >= BREIT_AB) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Netz(profil, Modifier.width(280.dp).height(232.dp))
                        Spacer(Modifier.width(20.dp))
                        Column(Modifier.weight(1f)) { CoreAndRows(profil, kern, offen, { offen = if (offen == it) "" else it }, onOpen, onWerkzeug) }
                    }
                } else {
                    Column(Modifier.fillMaxWidth()) {
                        Netz(profil, Modifier.fillMaxWidth().height(232.dp))
                        CoreAndRows(profil, kern, offen, { offen = if (offen == it) "" else it }, onOpen, onWerkzeug)
                    }
                }
            }
        }
    }
    if (infoOffen) MarketInfoSheet(t("titel"), t("info")) { infoOffen = false }
}

@Composable
private fun CoreAndRows(
    profil: DepotProfil.Profil, kern: String, offen: String, umschalten: (String) -> Unit,
    onOpen: (String) -> Unit, onWerkzeug: (String?) -> Unit,
) {
    Text(kern, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
    profil.achsen.forEachIndexed { i, a ->
        if (i > 0) SeparatorLine(Modifier)
        AxisRow(a, offen == a.achse.name, { umschalten(a.achse.name) }, onOpen, onWerkzeug)
    }
}

// Title with info icon on the left, on the right the number of passed checks; if the long sentence does not fit next to the title,
// the short version is shown (never a smaller font)
@Composable
private fun ProfileHeaderRow(titel: String, zaehlt: Pair<Int, Int>?, onInfo: () -> Unit) {
    val titelStil = MaterialTheme.typography.titleMedium
    val stil = MaterialTheme.typography.bodySmall
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val breite = constraints.maxWidth
        val lang = zaehlt?.let { t("zaehlt", it.first.toString(), it.second.toString()) }
        val kurz = zaehlt?.let { t("zaehlt.kurz", it.first.toString(), it.second.toString()) }
        val text = remember(titel, lang, kurz, breite, titelStil, stil) {
            if (lang == null || kurz == null) return@remember null
            val frei = breite - messer.measure(titel, titelStil, maxLines = 1, softWrap = false).size.width - with(dichte) { 16.dp.roundToPx() }
            listOf(lang, kurz).firstOrNull { messer.measure(it, stil, maxLines = 1, softWrap = false).size.width <= frei } ?: kurz
        }
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onInfo).heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(titel, style = titelStil, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(16.dp))
            Spacer(Modifier.weight(1f))
            if (text != null) Text(text, style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        }
    }
}

// Core statement in one sentence: strengths, then weaknesses
private fun keyStatementText(k: DepotProfil.Kern): String {
    val st = k.stark.map { t("kern.stark.${it.name}") }
    val sw = k.schwach.map { t("kern.schwach.${it.name}") }
    fun listOfItems(l: List<String>) = l.joinToString(" " + t("kern.und") + " ")
    fun largeForm(s: String) = s.replaceFirstChar { it.uppercaseChar() }
    return when {
        st.isNotEmpty() && sw.isNotEmpty() -> largeForm(listOfItems(st)) + ", " + t("kern.aber") + " " + listOfItems(sw)
        st.isNotEmpty() -> largeForm(listOfItems(st))
        sw.isNotEmpty() -> largeForm(listOfItems(sw))
        else -> t("kern.mitte")
    }
}

// Hexagon with six rings (score 1 to 6) and the filled shape of the portfolio; appears with a gentle growth
@Composable
private fun Netz(profil: DepotProfil.Profil, modifier: Modifier) {
    val farbe = MaterialTheme.colorScheme.primary
    val gitter = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val leer = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val stil = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val messer = rememberTextMeasurer()
    // Every axis has a color from the palette of the asset classes (assets ring): sectors, dots and names
    val achsFarben = Kategorie.froh
    val etiketten = remember(I18n.lang, stil, achsFarben) {
        DepotProfil.Achse.entries.mapIndexed { i, a -> messer.measure(t("kurz.${a.name}"), stil.copy(color = achsFarben[i % achsFarben.size]), maxLines = 1, softWrap = false) }
    }
    val wachsen = remember { Animatable(0f) }
    LaunchedEffect(Unit) { wachsen.animateTo(1f, tween(800)) }
    Canvas(modifier) {
        val rand = 6.dp.toPx()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val seite = listOf(1, 2, 4, 5).maxOf { etiketten[it].size.width }
        val r = minOf((cx - rand - seite) / 0.866f, cy - etiketten[0].size.height - rand).coerceAtLeast(24.dp.toPx())
        fun pointOf(i: Int, rad: Float): Offset {
            val w = (-90.0 + 60.0 * i) * PI / 180.0
            return Offset(cx + rad * cos(w).toFloat(), cy + rad * sin(w).toFloat())
        }
        for (ring in 1..6) {
            val pfad = Path()
            for (i in 0 until 6) { val p = pointOf(i, r * ring / 6f); if (i == 0) pfad.moveTo(p.x, p.y) else pfad.lineTo(p.x, p.y) }
            pfad.close()
            drawPath(pfad, gitter, style = Stroke(if (ring == 6) 1.5.dp.toPx() else 1.dp.toPx(), join = StrokeJoin.Round))
        }
        for (i in 0 until 6) drawLine(gitter, Offset(cx, cy), pointOf(i, r), strokeWidth = 1.dp.toPx())
        val spitzen = profil.achsen.mapIndexed { i, a -> pointOf(i, r * (a.netz.toFloat() / 6f) * wachsen.value) }
        // Six sectors from the center to two tips, each in the mixed color of the two axes; the edge in a stronger color
        for (i in 0 until 6) {
            val j = (i + 1) % 6
            val misch = androidx.compose.ui.graphics.lerp(achsFarben[i % achsFarben.size], achsFarben[j % achsFarben.size], 0.5f)
            val sektor = Path()
            sektor.moveTo(cx, cy)
            sektor.lineTo(spitzen[i].x, spitzen[i].y)
            sektor.lineTo(spitzen[j].x, spitzen[j].y)
            sektor.close()
            drawPath(sektor, misch.copy(alpha = 0.40f))
            drawLine(misch, spitzen[i], spitzen[j], strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
        }
        spitzen.forEachIndexed { i, p -> drawCircle(if (profil.achsen[i].geprueftZahl == 0) leer else achsFarben[i % achsFarben.size], 4.5.dp.toPx(), p) }
        for (i in 0 until 6) {
            val e = etiketten[i]
            val v = pointOf(i, r)
            val ort = when (i) {
                0 -> Offset(v.x - e.size.width / 2f, v.y - e.size.height - 4.dp.toPx())
                3 -> Offset(v.x - e.size.width / 2f, v.y + 4.dp.toPx())
                1, 2 -> Offset(v.x + 6.dp.toPx(), v.y - e.size.height / 2f)
                else -> Offset(v.x - 6.dp.toPx() - e.size.width, v.y - e.size.height / 2f)
            }
            drawText(e, topLeft = ort)
        }
    }
}

// Six dots of an axis: filled passed, ring not passed, dash not checked
@Composable
private fun DotRow(status: List<Boolean?>, modifier: Modifier = Modifier) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    Canvas(modifier.size(width = 74.dp, height = 12.dp)) {
        val d = 9.dp.toPx()
        val abstand = 4.dp.toPx()
        status.forEachIndexed { i, s ->
            val x = i * (d + abstand)
            val c = Offset(x + d / 2f, size.height / 2f)
            when (s) {
                true -> drawCircle(signal.up, d / 2f, c)
                false -> drawCircle(signal.down, d / 2f - 0.75.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
                null -> drawLine(grau, Offset(x + 1.5.dp.toPx(), c.y), Offset(x + d - 1.5.dp.toPx(), c.y), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun AxisRow(a: DepotProfil.AchsenErgebnis, offen: Boolean, umschalten: () -> Unit, onOpen: (String) -> Unit, onWerkzeug: (String?) -> Unit) {
    val flaeche = MaterialTheme.colorScheme.surfaceContainer
    // Number and dots say it all; only an unchecked axis gets a line
    val unter = remember(a, I18n.lang) { if (a.geprueftZahl == 0) axisReason(a) else null }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = umschalten).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(t("ach.${a.achse.name}"), style = MaterialTheme.typography.titleSmall)
                if (unter != null) DotSeparatedText(unter, flaeche = flaeche)
            }
            Spacer(Modifier.width(8.dp))
            DotRow(a.pruefungen.map { it.bestanden })
            Spacer(Modifier.width(8.dp))
            Text(
                if (a.geprueftZahl == 0) "–" else "${a.punkte}/${a.geprueftZahl}", style = MaterialTheme.typography.titleSmall,
                maxLines = 1, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 30.dp),
            )
            Spacer(Modifier.width(6.dp))
            ExpandArrow(offen)
        }
        if (offen) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                a.pruefungen.forEachIndexed { i, pr ->
                    if (i > 0) SeparatorLine(Modifier)
                    CriterionRow(pr, flaeche, onOpen)
                }
                // Link to the existing detail page of the portfolio
                val ziel = when (a.achse) {
                    DepotProfil.Achse.ENTWICKLUNG -> PortfolioTool.PERFORMANCE
                    DepotProfil.Achse.EINKOMMEN -> PortfolioTool.DIVIDENDS
                    DepotProfil.Achse.STREUUNG -> PortfolioTool.DIVERSIFICATION
                    else -> null
                }
                if (ziel != null) {
                    SeparatorLine(Modifier)
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { onWerkzeug(ziel.name) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(t("nav.${a.achse.name}"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        ChevronRight()
                    }
                }
            }
        }
    }
}

// Sign of a check as in the dot row, somewhat larger
@Composable
private fun PassMark(bestanden: Boolean?, modifier: Modifier = Modifier) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    Canvas(modifier.size(14.dp)) {
        val d = size.width
        val c = Offset(d / 2f, d / 2f)
        when (bestanden) {
            true -> {
                drawCircle(signal.up, d / 2f, c)
                val haken = Path().apply { moveTo(d * 0.28f, d * 0.52f); lineTo(d * 0.44f, d * 0.68f); lineTo(d * 0.73f, d * 0.36f) }
                drawPath(haken, Color.White, style = Stroke(d * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            false -> drawCircle(signal.down, d / 2f - 1.dp.toPx(), c, style = Stroke(1.75.dp.toPx()))
            null -> drawLine(grau, Offset(d * 0.2f, c.y), Offset(d * 0.8f, c.y), strokeWidth = 1.75.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

// A check: sign, title, info icon, share of the checked portfolio that passes it. Below it the state of the
// check and the positions that drag it down; a tap on a name opens the security, a tap on the row the explanation.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CriterionRow(pr: DepotProfil.PruefErgebnis, flaeche: Color, onOpen: (String) -> Unit) {
    var info by remember { mutableStateOf(false) }
    val name = pr.pruefung.name
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val quote = pr.quote
    val unter = remember(pr, I18n.lang) {
        val d = pr.depot
        val messwert = if (d != null) diversificationText(pr.pruefung, d) else null
        listOfNotNull(
            messwert,
            if (d == null && pr.geprueft > 0 && pr.bestanden != null) t("geprueft", Fmt.pct(pr.geprueft * 100.0, 0)) else null,
            if (pr.bestanden == null) {
                if (pr.geprueft > 0) tA("np.pruef", Fmt.pct(pr.geprueft * 100.0, 0), Fmt.pct(DepotProfil.MIN_GEPRUEFT * 100.0, 0)) else tA("np.pruef.keine")
            } else null,
        ).joinToString(PUNKT)
    }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { info = true }.padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            PassMark(pr.bestanden, Modifier.padding(top = 3.dp))
            Spacer(Modifier.width(10.dp))
            Text(t("c.$name.t"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(
                quote?.takeIf { pr.bestanden != null }?.let { Fmt.pct(it * 100.0, 0) } ?: "–", style = MaterialTheme.typography.bodyMedium, color = grau,
                maxLines = 1, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 40.dp),
            )
        }
        Column(Modifier.padding(start = 24.dp)) {
            if (unter.isNotEmpty()) DotSeparatedText(unter, flaeche = flaeche)
            if (pr.schwach.isNotEmpty()) {
                Text(t("zieht"), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    pr.schwach.take(6).forEach { s ->
                        Text(
                            s.name + " " + Fmt.pct(s.gewicht * 100.0, 0), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = if (s.symbol.isNotBlank()) Modifier.clickable(role = Role.Button) { onOpen(s.symbol) }.padding(vertical = 4.dp) else Modifier.padding(vertical = 4.dp),
                        )
                    }
                    if (pr.schwach.size > 6) Text(t("weitere", (pr.schwach.size - 6).toString()), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
        }
    }
    if (info) {
        val text = buildString {
            append(t("c.$name.i"))
            append("\n\n")
            if (quote != null) append(t("sheet.erfuellt", Fmt.pct(quote * 100.0, 0))).append('\n')
            append(t("sheet.geprueft", Fmt.pct(pr.geprueft * 100.0, 0)))
            if (pr.pruefung.achse != DepotProfil.Achse.STREUUNG) append("\n\n").append(t("sheet.depot"))
        }
        MarketInfoSheet(t("c.$name.t"), text) { info = false }
    }
}

// Measured value of a whole-portfolio check for the line below
private fun diversificationText(p: DepotProfil.Pruefung, d: DepotProfil.Depotweit): String? {
    val w = d.wert ?: return null
    return when (p) {
        DepotProfil.Pruefung.GROESSTE, DepotProfil.Pruefung.BRANCHE -> if (d.name.isBlank()) null else t("w.${p.name}", Fmt.pct(w * 100.0, 0), d.name)
        DepotProfil.Pruefung.ANZAHL -> t("w.ANZAHL", Fmt.num(w, 0), Fmt.pct((d.wert2 ?: 0.0) * 100.0, 0))
        DepotProfil.Pruefung.LAENDER -> t("w.LAENDER", Fmt.num(w, 1))
        DepotProfil.Pruefung.WAEHRUNG, DepotProfil.Pruefung.RISIKOANTEIL -> t("w.${p.name}", Fmt.pct(w * 100.0, 0))
        else -> null
    }
}

// ------------------------------------------------------------------------------------------------------ Tiles

// Common frame: title with info icon at the top left, content centered. The tile is tappable and leads to the detail page.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Kachel(titel: String, info: String, modifier: Modifier, onClick: () -> Unit, inhalt: @Composable ColumnScope.() -> Unit) {
    var infoOffen by rememberSheetOpen("DepotProfilKarte:infoOffen#2")
    Column(
        modifier.heightIn(min = 168.dp).clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = { infoOffen = true }).padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // All titles are on one line and centered, no info sign anymore: a long press on the tile opens the explanation
        Text(titel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        inhalt()
    }
    if (infoOffen) MarketInfoSheet(titel, info) { infoOffen = false }
}

// Number that must fit the width: the first version that fits, otherwise the last (shortest)
@Composable
private fun FittingNumber(kandidaten: List<String>, breite: androidx.compose.ui.unit.Dp, stil: TextStyle, farbe: Color = MaterialTheme.colorScheme.onSurface) {
    val messer = rememberTextMeasurer()
    val px = with(LocalDensity.current) { breite.roundToPx() }
    val text = remember(kandidaten, px, stil) {
        kandidaten.firstOrNull { messer.measure(it, stil, maxLines = 1, softWrap = false).size.width <= px } ?: kandidaten.last()
    }
    Text(text, style = stil, color = farbe, maxLines = 1, softWrap = false)
}

@Composable
private fun HalfCircle(anteil: Float, farbe: Color, modifier: Modifier = Modifier) {
    val spur = MaterialTheme.colorScheme.surfaceContainerHighest
    val zeigerFarbe = MaterialTheme.colorScheme.onSurface
    val a = remember { Animatable(0f) }
    LaunchedEffect(anteil) { a.animateTo(anteil.coerceIn(0f, 1f), tween(700)) }
    Canvas(modifier) {
        val strich = 8.dp.toPx()
        val d = size.width - strich
        val ecke = Offset(strich / 2f, strich / 2f)
        drawArc(spur, 180f, 180f, false, ecke, Size(d, d), style = Stroke(strich, cap = StrokeCap.Round))
        if (a.value > 0.001f) drawArc(farbe, 180f, 180f * a.value, false, ecke, Size(d, d), style = Stroke(strich, cap = StrokeCap.Round))
        // Pointer as on a speedometer: from the center of the arc to the current value, with hub
        val mitte = Offset(size.width / 2f, size.width / 2f)
        val winkel = Math.toRadians((180.0 + 180.0 * a.value))
        val laenge = d / 2f - strich * 1.3f
        val spitze = Offset(mitte.x + (laenge * Math.cos(winkel)).toFloat(), mitte.y + (laenge * Math.sin(winkel)).toFloat())
        drawLine(zeigerFarbe, mitte, spitze, strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(zeigerFarbe, 4.dp.toPx(), mitte)
    }
}

// A single line that fits the width: the first version that fits, otherwise the last (shortest). Never wrap,
// never a smaller font. This way all tiles have the same number of lines and the same height.
@Composable
private fun FittingLine(kandidaten: List<String>, farbe: Color) {
    val stil = MaterialTheme.typography.bodySmall
    val messer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val px = constraints.maxWidth
        val text = remember(kandidaten, px, stil) {
            kandidaten.firstOrNull { messer.measure(it, stil, maxLines = 1, softWrap = false).size.width <= px } ?: kandidaten.last()
        }
        Text(text, style = stil, color = farbe, maxLines = 1, softWrap = false)
    }
}

// Same layout in all three tiles: title, image (same height), value, assessment (colored, one line), reference (grey,
// one line)
private val BILD_HOEHE = 76.dp

@Composable
private fun DiversificationTile(k: DepotProfil.StreuKachel?, modifier: Modifier, onClick: () -> Unit) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbe = when (k?.stufe) {
        DepotProfil.StreuStufe.BREIT -> signal.up
        DepotProfil.StreuStufe.AUSGEWOGEN -> MaterialTheme.colorScheme.primary
        DepotProfil.StreuStufe.KONZENTRIERT -> signal.warn
        DepotProfil.StreuStufe.SEHR_KONZENTRIERT -> signal.down
        null -> grau
    }
    Kachel(t("streu.titel"), t("streu.info"), modifier, onClick) {
        Box(Modifier.padding(top = 8.dp).height(BILD_HOEHE).fillMaxWidth(), contentAlignment = Alignment.Center) {
            HalfCircle((k?.punkte ?: 0) / 100f, farbe, Modifier.widthIn(max = 92.dp).fillMaxWidth().aspectRatio(1.8f))
        }
        if (k == null) {
            Text("–", style = MaterialTheme.typography.titleMedium)
            FittingLine(listOf(" "), grau)
            FittingLine(listOf(" "), grau)
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(k.punkte.toString(), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
                Text(t("streu.von"), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.padding(bottom = 2.dp))
            }
            FittingLine(listOf(t("streu.${k.stufe.name}"), tA("streu.kurz.${k.stufe.name}")), farbe)
            FittingLine(listOf(if (k.auffaellig == 0) tA("streu.auff.0") else tA("streu.auff.n", k.auffaellig.toString())), grau)
        }
    }
}

@Composable
private fun RiskTileView(r: Teil<DepotProfil.RisikoKachel>, modifier: Modifier, leerGrund: app.tryfolio.engine.Runde12.Grund, onClick: () -> Unit) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val k = r.wert
    val farbe = when (k?.stufe) {
        DepotProfil.RisikoStufe.NIEDRIG -> signal.up
        DepotProfil.RisikoStufe.MITTEL -> MaterialTheme.colorScheme.primary
        DepotProfil.RisikoStufe.HOCH -> signal.warn
        DepotProfil.RisikoStufe.SEHR_HOCH -> signal.down
        null -> grau
    }
    Kachel(t("risiko.titel"), t("risiko.info"), modifier, onClick) {
        // The arc reaches up to 40 percent volatility
        Box(Modifier.padding(top = 8.dp).height(BILD_HOEHE).fillMaxWidth(), contentAlignment = Alignment.Center) {
            HalfCircle(((k?.schwankung ?: 0.0) / 40.0).toFloat(), farbe, Modifier.widthIn(max = 92.dp).fillMaxWidth().aspectRatio(1.8f))
        }
        if (k == null) {
            Text("–", style = MaterialTheme.typography.titleMedium)
            FittingLine(listOf(if (r.fertig) emptyTileText(leerGrund, t("risiko.leer").replace('|', ' ')) else " "), grau)
            FittingLine(listOf(" "), grau)
        } else {
            FittingNumber(listOf(Fmt.pct(k.schwankung, 1), Fmt.pct(k.schwankung, 0)), 84.dp, MaterialTheme.typography.titleMedium)
            FittingLine(listOf(t("risiko.${k.stufe.name}"), tA("risiko.kurz.${k.stufe.name}")), farbe)
            FittingLine(listOf(tA("risiko.bezug"), tA("risiko.bezug.kurz")), grau)
        }
    }
}

@Composable
private fun DividendTileView(d: Teil<DepotProfil.DivKachel>, modifier: Modifier, leerGrund: app.tryfolio.engine.Runde12.Grund, onClick: () -> Unit) {
    val k = d.wert
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val spur = MaterialTheme.colorScheme.surfaceContainerHighest
    val farben = (0 until (k?.segmente?.size ?: 0)).map { i ->
        if (k!!.segmente[i].key.isEmpty()) grau.copy(alpha = 0.5f) else AnteilsFarben.sequenceOf(i)
    }
    val wachsen = remember { Animatable(0f) }
    LaunchedEffect(k) { if (k != null) wachsen.animateTo(1f, tween(700)) }
    Kachel(t("div.titel"), t("div.info"), modifier, onClick) {
        Box(Modifier.padding(top = 8.dp).height(BILD_HOEHE).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(BILD_HOEHE), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(BILD_HOEHE)) {
                    val strich = 8.dp.toPx()
                    val dm = size.width - strich
                    val ecke = Offset(strich / 2f, strich / 2f)
                    drawArc(spur, 0f, 360f, false, ecke, Size(dm, dm), style = Stroke(strich))
                    if (k != null) {
                        val summe = k.segmente.sumOf { it.betrag }
                        val luecke = if (k.segmente.size > 1) 3f else 0f
                        var start = -90f
                        k.segmente.forEachIndexed { i, s ->
                            val sweep = (s.betrag / summe * 360.0).toFloat()
                            drawArc(farben[i], start, ((sweep - luecke).coerceAtLeast(0.5f)) * wachsen.value, false, ecke, Size(dm, dm), style = Stroke(strich))
                            start += sweep
                        }
                    }
                }
            }
        }
        if (k == null) {
            Text("–", style = MaterialTheme.typography.titleMedium)
            FittingLine(listOf(if (d.fertig) emptyTileText(leerGrund, t("div.leer").replace('|', ' ')) else " "), grau)
            FittingLine(listOf(" "), grau)
        } else {
            FittingNumber(listOf(Fmt.parseEuroAmount(k.naechste, 0), Fmt.compactEuro(k.naechste)), 84.dp, MaterialTheme.typography.titleMedium)
            val a = k.aenderung
            if (a != null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ChangeValue(a, Fmt.signedPct(a, 0), Modifier, style = MaterialTheme.typography.bodySmall)
            } else FittingLine(listOf(tA("div.ohneVorjahr")), grau)
            FittingLine(listOf(tA("div.bezug"), tA("div.bezug.kurz")), grau)
        }
    }
}

// Empty tile: short reason instead of a wrong one ("Verlauf zu kurz", "keine erwartet") when prices are missing
private fun emptyTileText(g: app.tryfolio.engine.Runde12.Grund, standard: String): String = when (g) {
    app.tryfolio.engine.Runde12.Grund.NETZ -> app.tryfolio.i18n.Runde12Texte.t("kachel.netz")
    app.tryfolio.engine.Runde12.Grund.QUELLE_AUS -> app.tryfolio.i18n.Runde12Texte.t("kachel.aus")
    app.tryfolio.engine.Runde12.Grund.UNBEKANNT -> standard
}
