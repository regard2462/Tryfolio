package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.engine.WaehrungsStaerke084
import app.tryfolio.engine.WaehrungsStaerke084.Zeitraum
import app.tryfolio.i18n.BankFx084Texte
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs

// Currency strength of the 8 major currencies (1W, 1M, 3M, 1J) from daily FX rates as well as 2Y rate differential
// from existing government bond yield curves against the 3M FX spot movement (0.84).
@Composable
internal fun CurrencyStrengthCard(state: AppState) {
    var reihen by remember { mutableStateOf<Map<String, List<Candle>>?>(null) }
    var zeitraumName by rememberSaveable { mutableStateOf(Zeitraum.MONAT_1.name) }
    val zinskurven by state.anleihenZinsen.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        coroutineScope {
            val zinsJob = async { if (state.anleihenZinsen.value == null) runCatching { state.yieldCurves() } }
            val batch = runCatching { state.market.closingPrices(WaehrungsStaerke084.SYMBOLE, "1y", "1d") }.getOrDefault(emptyMap())
            val voll = if (batch.size >= WaehrungsStaerke084.SYMBOLE.size) {
                batch
            } else {
                val fehlend = WaehrungsStaerke084.SYMBOLE.filter { batch[it].isNullOrEmpty() }
                val nach = fehlend.map { sym ->
                    async { sym to runCatching { state.market.dailyNative(sym) }.getOrDefault(emptyList()) }
                }.awaitAll().toMap()
                batch + nach.filterValues { it.isNotEmpty() }
            }
            reihen = voll
            zinsJob.await()
        }
    }

    val daten = reihen ?: return
    val zeitraum = Zeitraum.entries.firstOrNull { it.name == zeitraumName } ?: Zeitraum.MONAT_1
    val staerken = remember(daten, zeitraum) { WaehrungsStaerke084.computeStrength(daten, zeitraum) }
    val zinsDiff = remember(zinskurven, daten) { WaehrungsStaerke084.computeRateDifferentials(zinskurven, daten) }
    if (staerken.isEmpty() && zinsDiff.isEmpty()) return

    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val maxAbs = remember(staerken) { (staerken.maxOfOrNull { abs(it.prozent) } ?: 1.0).coerceAtLeast(0.5) }

    SectionHeader(BankFx084Texte.t("fx.titel"))
    Text(
        BankFx084Texte.t("fx.unter"),
        style = MaterialTheme.typography.bodySmall,
        color = grau,
        modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
    )

    if (staerken.isNotEmpty()) {
        ToolChoice(
            null,
            Zeitraum.entries.map { BankFx084Texte.t("fx.z." + it.name) to it.name },
            zeitraum.name,
        ) { zeitraumName = it }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(Radius.card))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            staerken.forEach { s ->
                val neutral = roundsDownToZero(s.prozent, 2)
                val farbe = when {
                    neutral -> grau
                    s.prozent > 0.0 -> signal.up
                    else -> signal.down
                }
                val anteil = if (neutral) 0f else (abs(s.prozent) / maxAbs).toFloat().coerceIn(0f, 1f)
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            s.waehrung,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            softWrap = false,
                        )
                        NameText(
                            BankFx084Texte.t("fx.w." + s.waehrung),
                            style = MaterialTheme.typography.bodySmall,
                            color = grau,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            Fmt.signedPct(s.prozent, 2),
                            style = MaterialTheme.typography.bodyMedium,
                            color = farbe,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                        val mitte = size.width / 2f
                        val h = size.height
                        val r = CornerRadius(h / 2f, h / 2f)
                        drawRoundRect(
                            color = grau.copy(alpha = 0.16f),
                            topLeft = Offset.Zero,
                            size = Size(size.width, h),
                            cornerRadius = r,
                        )
                        val balkenBreite = (mitte * anteil).coerceAtLeast(2.dp.toPx())
                        val startX = if (s.prozent >= 0.0) mitte else (mitte - balkenBreite)
                        drawRoundRect(
                            color = farbe,
                            topLeft = Offset(startX, 0f),
                            size = Size(balkenBreite, h),
                            cornerRadius = r,
                        )
                        // [0.84] Without a gray zero line: the start of the bar shows the middle
                    }
                }
            }
        }
    }

    if (zinsDiff.isNotEmpty()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(Radius.card))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(BankFx084Texte.t("fx.zinsTitel"), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(BankFx084Texte.t("fx.zinsKopfPaar"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f))
                Text(
                    BankFx084Texte.t("fx.zinsKopfDiff"),
                    style = MaterialTheme.typography.labelSmall,
                    color = grau,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.width(88.dp),
                )
                Text(
                    BankFx084Texte.t("fx.zinsKopfSpot"),
                    style = MaterialTheme.typography.labelSmall,
                    color = grau,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.width(78.dp),
                )
            }
            zinsDiff.forEach { z ->
                val diffNull = roundsDownToZero(z.differenzPp, 2)
                val diffVorzeichen = (if (diffNull) "" else if (z.differenzPp > 0.0) "+" else "\u2212") + Fmt.num(abs(z.differenzPp), 2)
                val diffText = BankFx084Texte.t("fx.zinsPp", diffVorzeichen)
                val diffFarbe = when {
                    diffNull -> grau
                    z.differenzPp > 0.0 -> signal.up
                    else -> signal.down
                }
                val spotText = z.fx3mPct?.let { Fmt.signedPct(it, 1) } ?: "-"
                val spotFarbe = z.fx3mPct?.let {
                    when {
                        roundsDownToZero(it, 1) -> grau
                        it > 0.0 -> signal.up
                        else -> signal.down
                    }
                } ?: grau
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(z.paarLabel, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                        val laufzeitHinweis = if (z.laufzeitJahre != 2) "  " + BankFx084Texte.t("fx.zinsLaufzeit", z.laufzeitJahre.toString()) else ""
                        Text(
                            "${Fmt.pct(z.zinsBasis, 2)} / ${Fmt.pct(z.zinsGegen, 2)}$laufzeitHinweis",
                            style = MaterialTheme.typography.labelSmall,
                            color = grau,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Text(
                        diffText,
                        style = MaterialTheme.typography.bodySmall,
                        color = diffFarbe,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.width(88.dp),
                    )
                    Text(
                        spotText,
                        style = MaterialTheme.typography.bodySmall,
                        color = spotFarbe,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.width(78.dp),
                    )
                }
            }
        }
    }

    ExpandableExplanation(BankFx084Texte.t("fx.info"), Modifier.padding(top = 2.dp))
}

private fun roundsDownToZero(wert: Double, stellen: Int): Boolean {
    var faktor = 1.0
    repeat(stellen) { faktor *= 10.0 }
    return Math.round(abs(wert) * faktor) == 0L
}
