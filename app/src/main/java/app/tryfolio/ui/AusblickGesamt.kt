package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Ausblickgesamt
import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.engine.Ausblickgesamt.Beitrag
import app.tryfolio.engine.Ausblickgesamt.Markt
import app.tryfolio.engine.Ausblickgesamt.Horizont
import app.tryfolio.engine.Ausblickgesamt.Urteil
import app.tryfolio.engine.Ersatzquellen
import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.Tendenz
import app.tryfolio.engine.WeitereQuellen
import app.tryfolio.engine.Zinserwartung
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.market.Markterwartung

// [Outlook 0.70] Overall statement at the top of the Ausblick tab: direction for stocks over weeks and months, further
// markets, below it the balance of the signals with the strongest reasons for and against, per horizon. The calculation
// is in engine/Ausblickgesamt.kt, here only the collecting of the entries and the presentation.

// All entries of the tab with their tendency. Elections have no market direction and are missing. alter: days since the date.
internal fun outlookContributions(
    zins: Zinserwartung.Erwartung?,
    erwartet: List<AppState.Erwartet>?,
    fruehe: Map<String, Fruehindikatoren.Signal>?,
    ersatz: Map<String, Ersatzquellen.Signal>?,
    weitere: AppState.WeitereSignale?,
    heute: Long,
    nyFed: app.tryfolio.engine.RezessionNyFed.Reihe? = app.tryfolio.knownNyFedRecession(),
): List<Beitrag> {
    val l = ArrayList<Beitrag>()
    // wert: measured value for display in the strongest reasons; the state in words comes from the direction.
    fun add(k: String, name: String, t: Tendenz.Lage, stand: Long? = null, wert: String = "") {
        val zustand = if (t.richtung == Tendenz.Richtung.NEUTRAL) "" else S.agState(k, t.richtung == Tendenz.Richtung.BULLISH)
        l += Beitrag(k, name, t.ziel, t.richtung, if (stand == null) 0L else heute - stand, zustand, wert)
    }
    zins?.let { add("zins", S.zeTitel, Tendenz.stanceFromRates(app.tryfolio.engine.Ausblickdeutung.rateDirection(it.schritte)), wert = Fmt.num((it.in12 ?: it.heute).zins, 2) + " %") }
    erwartet?.forEach { x ->
        val k = x.thema.schluessel
        if (k == "wahlen") return@forEach
        val ausgaenge = Markterwartung.topOutcomes(x.ereignis, 50)
        val ja = ausgaenge.singleOrNull()?.second ?: ausgaenge.maxByOrNull { it.second }?.second
        add(k, S.meTopic(k), Tendenz.expectationOf(k, ausgaenge, zins?.schritte), wert = ja?.let { Fmt.num(it * 100, 0) + " %" }.orEmpty())
    }
    // Recession probability of the New York Fed; the date is the end of the month of the last yield curve
    nyFed?.let { r ->
        app.tryfolio.engine.RezessionNyFed.currentOne(r)?.let { (_, p) ->
            val k = app.tryfolio.engine.NyFedMessung.SCHLUESSEL
            add(k, S.nyName, app.tryfolio.engine.NyFedMessung.situationOf(p), app.tryfolio.engine.RezessionNyFed.ms(r.stand + 1) / 86_400_000L, Fmt.num(p, 0) + " %")
        }
    }
    fruehe?.values?.forEach { x -> if (x.schluessel in Fruehindikatoren.AUSBLICK) add(x.schluessel, S.fiName(x.schluessel), Tendenz.earlySignalStance(x), x.stand, indicatorValueText(x)) }
    ersatz?.values?.forEach { x ->
        val wert = if (x.schluessel == Ersatzquellen.LIEFERKETTEN) fallbackSignedNumber(x.wert, 2) else x.jahr?.let { Fmt.signedPct(it, 1) }.orEmpty()
        add(x.schluessel, S.ersName(x.schluessel), Tendenz.fallbackFor(x.schluessel, x.ampel), x.stand, wert)
    }
    weitere?.wci?.let { add("wci", S.wqName("wci"), Tendenz.containerFreightStance(it.woche), it.tag, Fmt.signedPct(it.woche, 1)) }
    weitere?.bahn?.let { add("aar", S.wqName("aar"), Tendenz.fallbackFor("aar", WeitereQuellen.yearOverYearLight(it.gesamt)), it.ende, Fmt.signedPct(it.gesamt, 1)) }
    weitere?.halbleiter?.let { add("wsts", S.wqName("wsts"), Tendenz.fallbackFor("wsts", WeitereQuellen.yearOverYearLight(it.vorjahr)), it.stand, Fmt.signedPct(it.vorjahr, 1)) }
    return l
}

@Composable
private fun verdictColor(u: Urteil): Color = when (u) {
    Urteil.AUFWAERTS -> LocalSignal.current.up
    Urteil.ABWAERTS -> LocalSignal.current.down
    else -> MaterialTheme.colorScheme.onSurface
}

// Sources with weight and frequency as rows for the info text (the weights are set by us, see S.agInfo).
internal fun outlookInfoText(): String {
    fun name(k: String): String = when {
        k == "zins" -> S.zeTitel
        k == app.tryfolio.engine.NyFedMessung.SCHLUESSEL -> S.nyName
        k in Fruehindikatoren.AUSBLICK -> S.fiName(k)
        k == "wci" || k == "aar" || k == "wsts" -> S.wqName(k)
        k in setOf(Ersatzquellen.LIEFERKETTEN, Ersatzquellen.FRACHT, Ersatzquellen.BAHN, Ersatzquellen.HALBLEITER) -> S.ersName(k)
        else -> S.meTopic(k)
    }
    val zeilen = Ausblickgesamt.tableOf().joinToString("\n") { (k, q) -> S.agSourceLine(name(k), Fmt.num(q.basis, 1), q.takt <= 7) }
    return S.agInfo + "\n" + zeilen + "\n" + S.agInfoRest(Fmt.num(Ausblickgesamt.quelle("").basis, 1)) + "\n\n" + S.agStaerkeInfo
}

// Card with the statement: stocks over weeks and months, below it the further markets in a table.
// blasenLage: bubble signs as their own risk note, without influence on the direction. zumDetektor: jump to the bubble detector.
@Composable
internal fun OverallOutlookCard(beitraege: List<Beitrag>, blasenLage: AppState.BlasenLage?, zumDetektor: () -> Unit) {
    val blasen = blasenLage?.indikatoren.orEmpty()
    val blasenRot = blasen.count { it.ampel == Fruehwarnung.Ampel.ROT }
    val einheiten = remember(beitraege) { Ausblickgesamt.groupUnits(beitraege) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    fun resultFor(m: Markt, h: Horizont?) = Ausblickgesamt.evaluate(einheiten, m, h)
    val monate = resultFor(Markt.AKTIEN, Horizont.MITTEL)
    val wochen = resultFor(Markt.AKTIEN, Horizont.KURZ)
    val weitere = listOf(Markt.OEL, Markt.GAS, Markt.ANLEIHEN, Markt.GOLD, Markt.GETREIDE).filter { m -> einheiten.any { it.markt == m } }
    // Markets without a verdict in both periods do not get a row full of dashes: their names are in a grey line below
    val mitUrteil = weitere.filter { m -> resultFor(m, Horizont.KURZ).urteil != Urteil.ZU_WENIG || resultFor(m, Horizont.MITTEL).urteil != Urteil.ZU_WENIG }
    val ohneUrteil = weitere - mitUrteil.toSet()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Text(S.agMarket(Markt.AKTIEN.ordinal), style = MaterialTheme.typography.titleSmall)
        HorizonBlock(false, wochen, Modifier.padding(top = 4.dp))
        HorizonBlock(true, monate, Modifier)
        if (blasenLage != null && blasen.isNotEmpty()) BubbleNote(blasenRot, blasen.size, zumDetektor)
        if (weitere.isNotEmpty()) {
            Text(S.agWeitere, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 18.dp))
            if (mitUrteil.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Text(S.agWochen, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.width(WORT_BREITE), textAlign = TextAlign.End)
                Text(S.agMonate, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.width(WORT_BREITE), textAlign = TextAlign.End)
            }
            for (m in mitUrteil) OutlookMarketRow(m, resultFor(m, Horizont.KURZ), resultFor(m, Horizont.MITTEL))
            if (ohneUrteil.isNotEmpty()) {
                Text(
                    Verstaendnis081Texte.t("ag.ohne", ohneUrteil.joinToString(", ") { S.agMarket(it.ordinal) }),
                    style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 6.dp),
                )
            } else if (weitere.any { m -> resultFor(m, Horizont.KURZ).urteil == Urteil.ZU_WENIG || resultFor(m, Horizont.MITTEL).urteil == Urteil.ZU_WENIG }) {
                Text(S.agZuWenig, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 6.dp))
            }
        }
        Text(S.agHinweis, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 14.dp))
    }
}

private val WORT_BREITE = 84.dp

// Risk note on the bubble signs: only the number of red signs. A tap jumps on to the bubble detector further down,
// which shows the signs individually.
@Composable
private fun BubbleNote(rot: Int, gesamt: Int, zumDetektor: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = zumDetektor).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(S.agBlasenTitel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(
            S.agBubbleCount(rot, gesamt), style = MaterialTheme.typography.labelLarge,
            color = if (rot > 0) LocalSignal.current.warn else grau, maxLines = 1, softWrap = false,
        )
        Spacer(Modifier.width(8.dp))
        ChevronRight()
    }
}

// One period: label on the left (strength small below), direction on the right in the colour of the verdict. The shares
// are in the balance below.
@Composable
private fun HorizonBlock(monate: Boolean, e: Ausblickgesamt.Ergebnis, modifier: Modifier) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val staerke = if (e.urteil == Urteil.AUFWAERTS || e.urteil == Urteil.ABWAERTS) e.staerke.ordinal else null
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(S.agLine(monate), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (staerke != null) Text(S.agStrength(staerke), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Text(S.agDirection(e.urteil.ordinal), style = MaterialTheme.typography.titleMedium, color = verdictColor(e.urteil), maxLines = 1, softWrap = false)
    }
}

// One market: name on the left, word for weeks and months on the right, one line each.
@Composable
private fun OutlookMarketRow(m: Markt, kurz: Ausblickgesamt.Ergebnis, mittel: Ausblickgesamt.Ergebnis) {
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(S.agMarket(m.ordinal), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1)
        // Without enough signals there is a grey dash, the line below the table states the reason
        for (e in listOf(kurz, mittel)) Text(
            if (e.urteil == Urteil.ZU_WENIG) "–" else S.agWord(e.urteil.ordinal), style = MaterialTheme.typography.labelLarge,
            color = if (e.urteil == Urteil.ZU_WENIG) MaterialTheme.colorScheme.onSurfaceVariant else verdictColor(e.urteil),
            modifier = Modifier.width(WORT_BREITE), textAlign = TextAlign.End, maxLines = 1, softWrap = false,
        )
    }
}

// Balance: bar of the weights of positive, neutral and negative with the shares below and the strongest reasons
// per side, for weeks or months like the statement above. A tap on a reason jumps to its entry.
@Composable
internal fun BalanceScaleCard(beitraege: List<Beitrag>, zumEintrag: (String) -> Unit) {
    var monate by remember { mutableStateOf(true) }
    val e = remember(beitraege, monate) { Ausblickgesamt.calculate(beitraege, Markt.AKTIEN, if (monate) Horizont.MITTEL else Horizont.KURZ) }
    val sonstige = remember(beitraege) { Ausblickgesamt.calculate(beitraege, Markt.AKTIEN).anzahl }
    if (sonstige == 0) return
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val neutral = grau.copy(alpha = 0.4f)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Text(S.agWaageTitel, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(S.agWochen, active = !monate) { monate = false }
            Chip(S.agMonate, active = monate) { monate = true }
        }
        if (e.anzahl == 0) return@Column
        val gesamt = e.gewichtPositiv + e.gewichtNeutral + e.gewichtNegativ
        Canvas(Modifier.fillMaxWidth().padding(top = 10.dp).height(12.dp)) {
            val luecke = 2.dp.toPx()
            val teile = listOf(e.gewichtPositiv to signal.up, e.gewichtNeutral to neutral, e.gewichtNegativ to signal.down).filter { it.first > 0 }
            val nutz = size.width - luecke * (teile.size - 1)
            var x = 0f
            for ((g, f) in teile) {
                val w = (nutz * (g / gesamt)).toFloat()
                drawRoundRect(f, Offset(x, 0f), Size(w, size.height), CornerRadius(size.height / 2))
                x += w + luecke
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(S.agPositive(e.prozentPositiv), style = MaterialTheme.typography.labelMedium, color = signal.up, maxLines = 1, softWrap = false)
            Text(S.agNeutral(e.prozentNeutral), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false)
            Text(S.agNegative(e.prozentNegativ), style = MaterialTheme.typography.labelMedium, color = signal.down, maxLines = 1, softWrap = false)
        }
        if (e.treiberPositiv.isNotEmpty()) DriverList(S.agDafuer, e.treiberPositiv, zumEintrag)
        if (e.treiberNegativ.isNotEmpty()) DriverList(S.agDagegen, e.treiberNegativ, zumEintrag)
    }
}

@Composable
private fun DriverList(titel: String, liste: List<Ausblickgesamt.Einheit>, zumEintrag: (String) -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    RowTitle(titel, Modifier.padding(top = 14.dp))
    for (x in liste) Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { zumEintrag(x.abschnitt) }.heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(x.zustand.ifEmpty { x.name }, style = MaterialTheme.typography.bodyMedium)
            StrengthBar(outlookStrength(x.schluessel), Modifier.padding(top = 3.dp))
        }
        if (x.wertText.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(x.wertText, style = MaterialTheme.typography.labelLarge, color = grau, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.width(8.dp))
        ChevronRight()
    }
}
