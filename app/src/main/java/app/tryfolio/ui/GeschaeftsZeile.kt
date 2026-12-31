package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.CopyUebersicht
import app.tryfolio.engine.GeschaeftsBilanz
import app.tryfolio.i18n.GeschaeftTexte
import kotlin.math.abs

// Building blocks of the lines on purchases and sales by persons (insiders, Congress, investors, copytrading): on the right the
// price since the transaction, below it amount, share as a bar, remainder held and profit. All from the filings,
// without estimation; what they do not provide is missing.

private fun moneyText(v: Double, zeichen: String): String = undivided(Fmt.textWithSymbol(Fmt.compact(v), zeichen))

// On the right next to the name: „seit Verkauf“ (since sale), drawn triangle and 23 %. Triangle and color follow the price as throughout the
// app: fallen is downwards and red, risen upwards and green, after purchase as after sale.
@Composable
internal fun SinceTrade(abstand: Double, verkauf: Boolean) {
    val farbe = LocalSignal.current.forChange(abstand)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            GeschaeftTexte.t(if (verkauf) "seit.verkauf" else "seit.kauf"), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
        )
        Spacer(Modifier.width(6.dp))
        DirectionTriangle(abstand, color = farbe)
        Spacer(Modifier.width(4.dp))
        Text(undivided(Fmt.pct(abs(abstand) * 100, 1)), style = MaterialTheme.typography.titleSmall, color = farbe, maxLines = 1, softWrap = false)
    }
}

// Line below the name: label on the left (wraps), value on the right in one piece.
@Composable
internal fun CongressTradeRow(links: String, rechts: String, rechtsFarbe: Color? = null) {
    val klein = MaterialTheme.typography.bodySmall
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.Top) {
        Text(links, style = klein, color = grau, modifier = Modifier.weight(1f))
        if (rechts.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            Text(undivided(rechts), style = klein, color = rechtsFarbe ?: grau, maxLines = 1, softWrap = false)
        }
    }
}

// Share of the transaction in the holdings as a small bar (sold versus held), label on the right. Blue instead of green and
// red: the signal colors belong to the price.
@Composable
internal fun FractionBar(anteil: Double, text: String) {
    val fuell = Kategorie.blau
    val spur = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.weight(1f).height(6.dp)) {
            val r = CornerRadius(size.height / 2f)
            drawRoundRect(spur, cornerRadius = r)
            val b = size.width * anteil.coerceIn(0.0, 1.0).toFloat()
            if (b > 0f) drawRoundRect(fuell, size = Size(maxOf(b, size.height), size.height), cornerRadius = r)
        }
        Spacer(Modifier.width(10.dp))
        Text(undivided(text), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}

// Profit or loss on the sale: triangle, amount and percent; only with a documented cost price.
@Composable
internal fun GainRow(g: GeschaeftsBilanz.Gewinn, zeichen: String) {
    val klein = MaterialTheme.typography.bodySmall
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.Top) {
        Text(
            GeschaeftTexte.t(if (g.betrag >= 0) "gewinn" else "verlust"), style = klein, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        ChangeValue(g.betrag, undivided(moneyText(abs(g.betrag), zeichen) + PUNKT + Fmt.pct(abs(g.prozent) * 100, 0)), style = klein)
    }
}

// Remainder held with value at today's price: „Rest 15,99 Mio. Stück“ (Remaining 15.99 million shares) on the left, value on the right.
@Composable
internal fun RemainderRow(stueck: Double, kurs: Double?, zeichen: String) {
    val wert = GeschaeftsBilanz.remainingValue(stueck, kurs)
    CongressTradeRow(
        GeschaeftTexte.t("rest", app.tryfolio.i18n.S.usShares(Fmt.compact(stueck))),
        wert?.let { moneyText(it, zeichen) }.orEmpty(),
    )
}

// A person's sale: name and price since the sale, day and price, proceeds, share sold, remainder, profit.
@Composable
internal fun SaleRow(
    name: String, zusatz: String, v: CopyUebersicht.Verkauf, erloes: String, zeichen: String, onClick: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) { NameText(name, zusatz = zusatz, style = MaterialTheme.typography.titleSmall) }
            v.abstand?.let { Spacer(Modifier.width(12.dp)); SinceTrade(it, verkauf = true) }
        }
        val tag = Fmt.date(v.verkauftAm)
        CongressTradeRow(
            v.verkaufskurs?.let { GeschaeftTexte.t("verkauf.am", tag, Fmt.price(it, zeichen)) } ?: tag,
            GeschaeftTexte.t("erloes", erloes),
        )
        v.reduziert?.takeIf { it >= 0.005 }?.let { FractionBar(it, GeschaeftTexte.t("anteil.verkauft", Fmt.pct(it * 100, 0))) }
        v.restStueck?.takeIf { it > 0 }?.let { RemainderRow(it, v.aktuell, zeichen) }
        v.gewinn?.let { GainRow(it, zeichen) }
    }
}

// Position sold completely after a purchase: price since the sale (without a sale price the price since the purchase), day and
// sale price, entry, profit against the entry.
@Composable
internal fun ExitedRow(name: String, zusatz: String, z: CopyUebersicht.Einstand, zeichen: String, onClick: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) { NameText(name, zusatz = zusatz, style = MaterialTheme.typography.titleSmall) }
            Spacer(Modifier.width(12.dp))
            val vk = z.verkaufskurs
            if (vk != null && vk > 0) SinceTrade(z.aktuell / vk - 1, verkauf = true) else SinceTrade(z.abstand, verkauf = false)
        }
        val tag = Fmt.date(z.verkauftAm)
        CongressTradeRow(
            z.verkaufskurs?.let { GeschaeftTexte.t("verkauf.am", tag, Fmt.price(it, zeichen)) } ?: tag,
            app.tryfolio.i18n.S.ieEntry(Fmt.price(z.einstieg, zeichen)),
        )
        GeschaeftsBilanz.gainFromPurchase(z.betrag, z.einstieg, z.verkaufskurs)?.let { GainRow(it, zeichen) }
    }
}

// A person's held purchase: price since the purchase, note (day, entry), purchase amount and value today, on a partial sale the
// share sold as a bar. hint without the purchase amount, which is in the line below.
@Composable
internal fun BuyerRow(name: String, zusatz: String, hint: String, z: CopyUebersicht.Einstand, zeichen: String, onClick: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) { NameText(name, zusatz = zusatz, style = MaterialTheme.typography.titleSmall) }
            Spacer(Modifier.width(12.dp))
            SinceTrade(z.abstand, verkauf = false)
        }
        val farbe = LocalSignal.current.forChange(z.abstand)
        val heute = remember(z.betrag, z.abstand) { GeschaeftsBilanz.purchaseValueToday(z.betrag, z.abstand) }
        CongressTradeRow(hint, "")
        CongressTradeRow(GeschaeftTexte.t("kaufbetrag", moneyText(z.betrag, zeichen)), GeschaeftTexte.t("wert.heute", moneyText(heute, zeichen)), farbe)
        z.reduziert.takeIf { it >= 0.005 && it < 1.0 }?.let { FractionBar(it, GeschaeftTexte.t("anteil.verkauft", Fmt.pct(it * 100, 0))) }
    }
}
