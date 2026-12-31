package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.engine.IpoUebersicht
import app.tryfolio.engine.LaenderZusatz
import app.tryfolio.i18n.S
import app.tryfolio.market.IpoKalender
import kotlin.math.abs

// Shared building blocks of the IPOs (0.77): row with logo, name, status as a coloured badge and the most important value
// and the header with the three numbers. Used by the IPO page and
// by the section under Märkte, Bewegungen (Markets, Movers).

private const val IPO_LOGO = 36

// Logo with a fixed place: with a ticker the app's logo component (without a logo its letter field), without a ticker the
// first letter of the name in a circle.
@Composable
internal fun IpoLogo(a: IpoKalender.Angebot, groesse: Int = IPO_LOGO) {
    val symbol = a.symbol
    if (symbol != null) {
        InstrumentLogo(symbol, a.name, groesse)
        return
    }
    val buchstabe = a.name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "–"
    Box(
        Modifier.size(groesse.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Text(buchstabe, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = (groesse * 0.4).sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

// Small badge: text in the colour on a background of the same colour, faint.
@Composable
internal fun IpoBadge(text: String, farbe: Color) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = farbe, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(Radius.chip)).background(farbe.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

// Colour of the status: upcoming and filed each an accent of the category colours, started in green or red according to
// performance, withdrawn muted.
@Composable
internal fun ipoBadgeColor(status: IpoKalender.Status, entwicklung: Double?): Color = when (status) {
    IpoKalender.Status.ANGEKUENDIGT -> Kategorie.colorFor(0)
    IpoKalender.Status.EINGEREICHT -> Kategorie.colorFor(2)
    IpoKalender.Status.PREIS -> if (entwicklung != null && entwicklung != 0.0) LocalSignal.current.forChange(entwicklung) else Kategorie.colorFor(3)
    IpoKalender.Status.ZURUECK -> MaterialTheme.colorScheme.onSurfaceVariant
}

// One row: logo, name on one line, below it status with date as a badge and ticker, exchange; on the right the most important value
// (performance since issue, otherwise price or range, otherwise volume), below it small the volume. The amount in the
// prospectus of a filed offering without a price is a placeholder and is shown as „laut Prospekt“ (per prospectus).
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun IpoRow(a: IpoKalender.Angebot, seit: Double?, ersterTag: Double?, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val entwicklung = seit ?: ersterTag
    val datum = a.tag?.let { Fmt.dayMonthNum(it * IPO_TAG_MS + 12 * 3_600_000L) }.orEmpty()
    val stand = S.ipoStatusTag(a.status.ordinal, datum).trim()
    val preis = a.preis?.let(::ipoPriceText)
    val platzhalter = IpoUebersicht.placeholderFiling(a)
    val volumen = a.volumen?.let(::ipoDollarText)
    val unten = when {
        // Placeholder amount: the value is at the top, the addition small below it
        platzhalter -> if (volumen != null) S.ipoLautProspektKurz else null
        // The number is shown with its label (volume of the offering), not as a bare amount
        seit != null || preis != null -> volumen?.let { S.ipoVolumen + " " + it }
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IpoLogo(a)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NameText(a.name, style = MaterialTheme.typography.titleSmall)
            // Label, ticker and SPAC badge are each one piece and move to the next line as a whole, never character by character.
            FlowRow(
                Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IpoBadge(stand, ipoBadgeColor(a.status, entwicklung))
                val kennung = listOfNotNull(a.symbol, a.boerse?.let(::exchangeShortName)).joinToString("  ")
                if (kennung.isNotBlank()) Text(kennung, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
                if (a.spac) IpoBadge("SPAC", LocalSignal.current.warn)
                ersterTag?.let { Text(S.ipoFirstDay(Fmt.signedPct(it, 1)), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false) }
                // The addition (volume of the offering) is on the left with the badges and wraps as a whole: otherwise so little space would be left on the right
                // that with large fonts „Gestartet 04.12.“ and „Erster Tag“ were cut off (08.12.2026)
                if (unten != null) Text(unten, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            when {
                seit != null -> MetricValue(seit, Fmt.pct(abs(seit), 1))
                preis != null -> Text(preis, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                volumen != null -> Text(volumen, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            }
        }
    }
}

// Header of the overview: upcoming, filed and started in the last 30 days, each number in the colour of the badge.
@Composable
internal fun IpoHeader(k: IpoUebersicht.Kopf, onWahl: (Int) -> Unit) {
    val zahlen = listOf(k.anstehend, k.eingereicht, k.gestartet)
    val farben = listOf(Kategorie.colorFor(0), Kategorie.colorFor(2), Kategorie.colorFor(3))
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        for (i in 0..2) {
            Column(Modifier.weight(1f).clickable { onWahl(i) }.padding(end = 8.dp)) {
                Box(Modifier.width(24.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(farben[i]))
                Text(zahlen[i].toString(), style = MaterialTheme.typography.headlineSmall, color = farben[i], maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 6.dp))
                Text(S.ipoHeaderLabel(i), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
                if (i == 2) Text(S.ipoKopfTage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
    }
}
