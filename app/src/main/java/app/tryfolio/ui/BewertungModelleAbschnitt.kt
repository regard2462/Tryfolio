package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.async
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.Bewertungsmodelle.Art
import app.tryfolio.engine.Bewertungsmodelle.Einheit
import app.tryfolio.engine.Bewertungsmodelle085
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.GewinnSchnitt
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.LaenderPraemie
import app.tryfolio.engine.LynchTyp
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Splits
import app.tryfolio.i18n.Bewertungsmodelle085Texte
import app.tryfolio.i18n.BewertungsmodelleTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.i18n.Widerspruch081Texte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ohneAbbruch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Bewertung nach Modellen auf der Aktienseite (0.81): eingeklappt eine Kernzeile (Einordnung, Einstufung nach festen Regeln,
// Kursziel, darunter "Keine Anlageberatung"), aufgeklappt der Balken der Spanne mit Kursmarke und je Modell eine Zeile mit Wert, Abstand und
// den Annahmen. Ein Tipp auf ein Modell zeigt die Erklaerung, die Rechnung und die Quelle. Die Rechnung steht in
// engine/Bewertungsmodelle.kt, hier das Zusammentragen der Angaben (modellEingabe) und die Anzeige.

internal fun bmText(key: String, vararg w: String): String = BewertungsmodelleTexte.text(I18n.lang == Lang.DE, key, w.toList())
internal fun bm085Text(key: String, vararg w: String): String = Bewertungsmodelle085Texte.text(I18n.lang == Lang.DE, key, w.toList())

// Schluessel der Waage im Merker der Wertpapierseite (ChancenUndRisiken schreibt, Bewertung und Export lesen)
internal const val WAAGE_SCHLUESSEL = "chancen/waage"

// Was die Modelle ausser dem Profil und den Abschluessen brauchen: Rendite zehnjaehriger US-Staatsanleihen in Prozent, Tageskurse
// in der Handelswaehrung und die Splits (nur bei Verdacht auf einen Split geholt).
internal class ModellDaten(val anleihezins: Double?, val kurse: List<Candle>, val splits: List<Splits.Split>)

internal class ModellLage(val eingabe: Bewertungsmodelle.Eingabe, val bericht: String)

// Die Kennzahlen der Seite fehlen (Gewinn je Aktie, Boersenwert, KGV): ein Median weit vom Kurs ist dann kein Urteil
internal fun kennzahlenFehlen(p: MarketApi.Profile, quote: Quote?): Boolean =
    app.tryfolio.engine.Runde20.kennzahlenFehlen(p.eps, quote?.marketCap, app.tryfolio.engine.Bewertungsblick.kgv(p.trailingPe, quote?.peRatio), p.jeAktieGesperrt)

// [RM-12] Die Kennzahlen der Quelle (Umsatz, operative Marge) stehen in der Waehrung der Abschluesse oder sind unbezeichnet
private fun ttmWaehrungOk(p: MarketApi.Profile, jahre: List<Qualitaet.Jahr>): Boolean {
    val j = jahre.lastOrNull()?.waehrung.orEmpty()
    return p.financialCurrency.isBlank() || j.isBlank() || p.financialCurrency == j
}

// Eingabe der Modelle aus Profil, Kurs und Abschluessen, alles in der Berichtswaehrung der Abschluesse. risikofrei in Prozent
// (bei der Seite der Einlagesatz der Einstellungen). Auch der Bericht ruft sie auf.
internal fun modellEingabe(
    p: MarketApi.Profile, quote: Quote?, jahre: List<Qualitaet.Jahr>, seite: SeitenWaehrung, risikofrei: Double,
    daten: ModellDaten?, brancheKgv: Double?, laenderPraemie: Double = 0.0,
): ModellLage {
    val handel = quote?.nativeCurrency.orEmpty()
    val bericht = jahre.lastOrNull()?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { handel }
    val kurs = berichtsKurs(quote?.nativePrice ?: 0.0, handel, bericht, seite)
    // Kursverlauf nur, wenn Handels- und Berichtswaehrung dieselbe Waehrung meinen: ein heutiger Wechselkurs verzerrte die Stichtage
    val faktor = Historie078.waehrungsFaktor(handel, bericht)
    val kurse = if (faktor == null || daten == null) emptyList() else daten.kurse.map { if (faktor == 1.0) it else it.copy(close = it.close * faktor) }
    val aktien = p.mehr.aktien.takeIf { it > 0 } ?: jahre.lastOrNull()?.aktien
    val eingabe = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.gattung(p.sector, p.industry),
        kurs = kurs,
        kgv = app.tryfolio.engine.Bewertungsblick.kgv(p.trailingPe, quote?.peRatio),
        verlust = p.eps < 0,
        jahre = jahre,
        aktien = aktien,
        kasse = p.totalCash.takeIf { it > 0 },
        schulden = p.totalDebt.takeIf { it > 0 },
        ekRendite = p.returnOnEquity.takeIf { it != 0.0 },
        // Ein Buchwert je Aktie, der nicht zum Eigenkapital passt (Faktor 2), taugt nicht fuer das Modell
        buchwertJeAktie = p.mehr.buchwertJeAktie.takeIf {
            it > 0 && (handel == bericht || handel.isBlank()) &&
                app.tryfolio.engine.Runde17x.buchwertOk(it, aktien, app.tryfolio.engine.Runde17x.eigenkapital(jahre))
        },
        dividendenrendite = p.dividendYield,
        ausschuettung = p.payoutRatio,
        dividendenrendite5J = p.mehr.dividendeFuenfJahre,
        beta = p.beta.takeIf { it != 0.0 },
        risikofrei = risikofrei,
        anleihezins = daten?.anleihezins,
        lynch = LynchTyp.berechne(lynchEingabe(p)),
        kursHistorie = kurse,
        splits = daten?.splits.orEmpty(),
        // Ein Branchen-KGV ausserhalb von 3 bis 60 (verzerrter Durchschnitt) zaehlt nicht
        brancheKgv = app.tryfolio.engine.Runde17x.brancheKgvOk(brancheKgv),
        jeAktieGesperrt = p.jeAktieGesperrt,
        // [Gemini-Pruefung] Dividende je Aktie der Quelle in der Berichtswaehrung (Umrechnung ueber das Verhaeltnis der Kurse), nur wenn sie zur Rendite passt
        dividendeJeAktie = run {
            val np = quote?.nativePrice ?: 0.0
            val rate = p.dividendRate
            val passt = rate > 0 && np > 0 && (p.dividendYield <= 0 || kotlin.math.abs(rate / np * 100.0 / p.dividendYield - 1.0) < 0.5)
            if (passt && kurs != null && kurs > 0) rate * kurs / np else null
        },
        sektor = p.sector,
        branche = p.industry,
        laenderPraemie = laenderPraemie,
        // [RM-12] Umsatz und EBIT der letzten zwoelf Monate (Quelle: Kennzahlen der Seite), nur in derselben Waehrung wie die Abschluesse
        umsatzTtm = p.revenue.takeIf { it > 0 && ttmWaehrungOk(p, jahre) },
        ebitTtm = if (p.revenue > 0 && p.operatingMargin != 0.0 && ttmWaehrungOk(p, jahre)) p.revenue * p.operatingMargin / 100.0 else null,
    )
    return ModellLage(eingabe, bericht)
}

private fun annahmeWert085(a: Bewertungsmodelle085.Annahme, bericht: String, seite: SeitenWaehrung): String = when (a.art.einheit) {
    Einheit.PROZENT -> Fmt.pct(a.wert, 1)
    Einheit.GELD -> seite.preis(a.wert, bericht)
    Einheit.FAKTOR -> Fmt.num(a.wert, 1) + "×"
    Einheit.ZAHL -> if (a.art == Bewertungsmodelle085.Art.JAHRE || a.art == Bewertungsmodelle085.Art.HALBWERTSZEIT) {
        bmText("jahre", Fmt.num(a.wert, 0))
    } else Fmt.num(a.wert, 2)
}

private fun modellInfo085(e: Bewertungsmodelle085.Ergebnis, bericht: String, seite: SeitenWaehrung, kurs: Double?): String = buildString {
    val n = e.modell.name
    append(bm085Text("e.$n")).append("\n\n")
    append(bmText("rechnung")).append(": ").append(bm085Text("r.$n"))
    if (!e.modell.gesamt) append("\n\n").append(bm085Text("orientierungInfo"))
    else e.wertJeAktie?.let { v -> Bewertungsmodelle.margeJeModell(v, kurs) }?.let { m ->
        append("\n\n").append(bmText("marge", Fmt.signedPct(m, 0), Fmt.signedPct(Bewertungsmodelle.KAUFEN_AB, 0), Fmt.signedPct(Bewertungsmodelle.VERKAUFEN_UNTER, 0)))
    }
    if (e.annahmen.isNotEmpty()) {
        append("\n\n").append(bmText("annahmen"))
        e.annahmen.forEach { append("\n• ").append(bm085Text("a." + it.art.name)).append(": ").append(annahmeWert085(it, bericht, seite)) }
    }
    bm085Text("q.$n").takeIf { it.isNotBlank() }?.let { append("\n\n").append(bmText("quelle", it)) }
}

// Wert einer Annahme mit Einheit.
private fun annahmeWert(a: Bewertungsmodelle.Annahme, bericht: String, seite: SeitenWaehrung): String = when (a.art.einheit) {
    Einheit.PROZENT -> Fmt.pct(a.wert, 1)
    Einheit.GELD -> seite.preis(a.wert, bericht)
    Einheit.FAKTOR -> Fmt.num(a.wert, 1) + "×"
    Einheit.ZAHL -> if (a.art == Art.JAHRE) bmText("jahre", Fmt.num(a.wert, 0)) else if (a.art == Art.ABSCHLUSS_STATT_TTM) app.tryfolio.i18n.Offene3011Texte.t("bm.abschlussStatt") else Fmt.num(a.wert, 2)
}

// Steckbrief (engine/Steckbriefe) zu einem Modell: die Historien- und Branchenzeilen teilen sich den der eigenen Bewertung.
internal fun modellSteckbrief(m: Bewertungsmodelle.Modell): String = when (m) {
    Bewertungsmodelle.Modell.DCF -> "dcf"
    Bewertungsmodelle.Modell.GRAHAM_ZAHL -> "graham_zahl"
    Bewertungsmodelle.Modell.GRAHAM_FORMEL -> "graham_formel"
    Bewertungsmodelle.Modell.NETNET -> "netnet"
    Bewertungsmodelle.Modell.EPV -> "epv"
    Bewertungsmodelle.Modell.GORDON -> "gordon"
    Bewertungsmodelle.Modell.RESIDUAL -> "residual"
    Bewertungsmodelle.Modell.LYNCH -> "lynch"
    Bewertungsmodelle.Modell.KGV_HISTORIE, Bewertungsmodelle.Modell.EV_EBIT_HISTORIE, Bewertungsmodelle.Modell.KUV_HISTORIE,
    Bewertungsmodelle.Modell.KGV_BRANCHE -> "bewertung_eigen"
}

// Erklaerung, Rechnung, Annahmen und Quelle eines Modells fuer das Blatt.
private fun modellInfo(e: Bewertungsmodelle.Ergebnis, bericht: String, seite: SeitenWaehrung, kurs: Double?): String = buildString {
    val n = e.modell.name
    // [0.83] Der Zweck steht im Steckbrief des Modells, nur die Zeilen zur eigenen Historie und Branche behalten ihren Satz
    if (modellSteckbrief(e.modell) == "bewertung_eigen") append(bmText("e.$n")).append("\n\n")
    append(bmText("rechnung")).append(": ").append(bmText("r.$n"))
    // Einstufung dieses Modells: Marge und Schwellen; Net-Net nennt nur eine Untergrenze
    if (!e.modell.gesamt) append("\n\n").append(bmText(if (e.modell == Bewertungsmodelle.Modell.NETNET) "untergrenzeInfo" else "nebenwertInfo"))
    else e.wertJeAktie?.let { v -> Bewertungsmodelle.margeJeModell(v, kurs) }?.let { m ->
        append("\n\n").append(bmText("marge", Fmt.signedPct(m, 0), Fmt.signedPct(Bewertungsmodelle.KAUFEN_AB, 0), Fmt.signedPct(Bewertungsmodelle.VERKAUFEN_UNTER, 0)))
    }
    if (e.annahmen.isNotEmpty()) {
        append("\n\n").append(bmText("annahmen"))
        e.annahmen.forEach { append("\n• ").append(bmText("a." + it.art.name)).append(": ").append(annahmeWert(it, bericht, seite)) }
    }
    bmText("q.$n").takeIf { it.isNotBlank() }?.let { append("\n\n").append(bmText("quelle", it)) }
}

/// Zeile eines Modells (0.81): Name und farbige Einstufung (Pille in den Signalfarben), darunter der Balken (gefuellt bis zum
// Wert, Strich beim Kurs) und Wert mit Abstand und Kurs in einer Zeile. Die Annahmen stehen erst im Blatt nach dem Tipp.
// Ohne Kurs bleibt die einfache Zeile mit Name und Wert. Die Einstufung gilt je Modell nach den Grundschwellen und ist
// keine Anlageberatung (der Hinweis steht am Kopf der Liste).
@Composable
private fun ModellZeile(
    name: String, wert: String, v: Double, kurs: Double?, kursText: String?, abstand: Double?, stufe: Bewertungsmodelle.Einordnung?,
    untergrenze: Boolean, pilleOverride: String? = null, onClick: () -> Unit,
) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbe = when (stufe) {
        Bewertungsmodelle.Einordnung.UNTERBEWERTET -> signal.up
        Bewertungsmodelle.Einordnung.UEBERBEWERTET -> signal.down
        Bewertungsmodelle.Einordnung.FAIR -> signal.warn
        null -> grau
    }
    val pille = when {
        stufe != null -> bmText("ein." + stufe.name)
        pilleOverride != null -> pilleOverride
        untergrenze -> bmText("untergrenze")
        else -> null
    }
    Column(Modifier.fillMaxWidth().zeilenKlick(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 10.dp)) {
        // Passt der Name samt Pille nicht in eine Zeile, ohne dass ein Wort mitten getrennt wird, steht die Pille unter dem Namen
        if (pille != null) {
            TitelMitPille(
                Modifier.fillMaxWidth(), titelEinzeilig = false, mitte = false, hatZusatz = false,
                titel = { Text(name, style = MaterialTheme.typography.bodyMedium) }, zusatz = {},
                pille = { EinstufungsPille(pille, farbe) },
                titelText = name, titelStil = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text(name, style = MaterialTheme.typography.bodyMedium)
        }
        if (kurs != null && kursText != null) {
            Spacer(Modifier.height(6.dp))
            ModellBalken(v, kurs, farbe)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(bmText("wert", wert), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                    if (abstand != null && abs(abstand) >= 0.5) {
                        Spacer(Modifier.width(8.dp))
                        DirectionTriangle(abstand, width = 8.dp, color = farbe)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (abstand <= -100.0 && kurs != null && v > 0) app.tryfolio.i18n.Bewertung086Texte.t("zeile.mal", Fmt.num(kurs / v, 1)) else Fmt.pct(abs(abstand), 0),
                            style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false,
                        )
                    }
                }
                Text(bmText("kursZeile", kursText), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false)
            }
        } else {
            Text(wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// Einstufung als Pille: Schrift in der Signalfarbe auf einem leichten Grund derselben Farbe, einzeilig.
@Composable
internal fun EinstufungsPille(text: String, farbe: androidx.compose.ui.graphics.Color) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(farbe.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

// Balken eines Modells: gefuellt bis zum Wert, ein Strich beim Kurs; die Skala reicht bis zum groesseren von beiden. Liegt der
// Strich vor dem Ende des Balkens, ist der Wert hoeher als der Kurs.
@Composable
private fun ModellBalken(wert: Double, kurs: Double, farbe: androidx.compose.ui.graphics.Color) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val tinte = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val h = 8.dp.toPx()
        val oben = (size.height - h) / 2f
        val hoechste = max(max(wert, kurs), 1e-9)
        balkenRect(bahn, Offset(0f, oben), Size(size.width, h))
        val w = (size.width * (max(wert, 0.0) / hoechste)).toFloat()
        if (w > 0f) balkenRect(farbe, Offset(0f, oben), Size(max(w, h), h))
        val mx = (size.width * (kurs / hoechste)).toFloat().coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
        drawLine(tinte, Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 2.dp.toPx())
    }
}

// Balken der Spanne: Linie vom kleinsten bis zum groessten Modellwert, darauf die mittlere Hälfte als Band, der Median als Strich
// (Name darueber) und der Kurs als Strich (Name darunter).
@Composable
private fun SpannenBalken(g: Bewertungsmodelle.Gesamt, kurs: Double?, werte: List<Double>, kursText: String?) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val primaer = MaterialTheme.colorScheme.primary
    val band = primaer.copy(alpha = 0.35f)
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val tinte = MaterialTheme.colorScheme.onSurface
    val messer = rememberTextMeasurer()
    val klein = MaterialTheme.typography.labelSmall
    val textMedian = bmText("balken.median")
    val textKurs = bmText("balken.kurs") + (kursText?.let { " $it" } ?: "")
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(56.dp)) {
        val klo = werte.min()
        val khi = werte.max()
        val lo0 = if (kurs != null) min(klo, kurs) else klo
        val hi0 = if (kurs != null) max(khi, kurs) else khi
        val rand = (hi0 - lo0).takeIf { it > 0 }?.let { it * 0.04 } ?: 1.0
        val von = lo0 - rand
        val bis = hi0 + rand
        fun x(v: Double): Float = (((v - von) / (bis - von)).toFloat() * size.width).coerceIn(0f, size.width)
        val mitte = size.height / 2f
        val h = 8.dp.toPx()
        drawRoundRect(bahn, Offset(0f, mitte - h / 2), Size(size.width, h), CornerRadius(h / 2))
        drawLine(grau.copy(alpha = 0.7f), Offset(x(klo), mitte), Offset(x(khi), mitte), strokeWidth = 1.dp.toPx())
        val bx = x(g.unten)
        drawRoundRect(band, Offset(bx, mitte - h / 2), Size(max(x(g.oben) - bx, h), h), CornerRadius(h / 2))
        drawLine(primaer, Offset(x(g.median), mitte - 9.dp.toPx()), Offset(x(g.median), mitte + 9.dp.toPx()), strokeWidth = 2.dp.toPx())
        fun beschriften(t: String, mx: Float, oben: Float, farbe: androidx.compose.ui.graphics.Color) {
            val l = messer.measure(t, klein.copy(color = farbe))
            drawText(l, topLeft = Offset((mx - l.size.width / 2).coerceIn(0f, size.width - l.size.width), oben))
        }
        beschriften(textMedian, x(g.median), 0f, primaer)
        if (kurs != null) {
            drawLine(tinte, Offset(x(kurs), mitte - 12.dp.toPx()), Offset(x(kurs), mitte + 12.dp.toPx()), strokeWidth = 2.5.dp.toPx())
            beschriften(textKurs, x(kurs), mitte + 14.dp.toPx(), tinte)
        }
    }
}

// Kernzeile, Satz zur Lage des Kurses gegen den Median.
private fun medianSatz(g: Bewertungsmodelle.Gesamt, bericht: String, seite: SeitenWaehrung): String? {
    val a = g.abstandMedian ?: return null
    val med = seite.preis(g.median, bericht)
    return when {
        abs(a) < 0.5 -> bmText("median.gleich", med)
        a < 0 -> bmText("median.unter", Fmt.pct(abs(a), 0), med)
        else -> bmText("median.ueber", Fmt.pct(abs(a), 0), med)
    }
}

// Ergebnis der Modelle samt Waage: laedt die Abschluesse und Kurse (Merker der Seite, einmal je Wert) und rechnet.
// Der Abschnitt und der Block „Signale“ oben auf der Seite rufen dieselbe Funktion auf und zeigen darum dasselbe.
internal class ModellStand(
    val lage: ModellLage, val ergebnisse: List<Bewertungsmodelle.Ergebnis>, val gesamt: Bewertungsmodelle.Gesamt?,
    val waage: BullBear.Waage?, val abschluesse: List<Qualitaet.Jahr>,
    val erweitert: Bewertungsmodelle085.Stand,
) {
    // Streuung und "Uneinheitlich" aus denselben Werten wie Median und Spanne (Bewertungsmodelle085.auswerten), auch im Bericht
    val streuFaktor: Double? by lazy {
        app.tryfolio.engine.Runde17x.streuung(Bewertungsmodelle085.kombinierteWerte(ergebnisse, erweitert, lage.eingabe.gattung))
    }
    val uneinheitlich: Boolean get() = Bewertungsmodelle085.uneinheitlich(gesamt, streuFaktor)
}

private val laenderPraemieDatei: LaenderPraemie.Datei? by lazy {
    runCatching { LaenderPraemie.lesen(app.tryfolio.market.Daten.text(LaenderPraemie.DATEI)) }.getOrNull()
}

internal fun laenderPraemieFuer(land: String): Double {
    val iso3 = Bewertungsmodelle085.landZuIso3(land) ?: return 0.0
    return laenderPraemieDatei?.let { LaenderPraemie.fuer(it, iso3)?.laenderPraemie } ?: 0.0
}

@Composable
internal fun rememberModellStand(
    state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, seite: SeitenWaehrung, merker: SeitenMerker?,
): ModellStand? {
    val p = profile ?: return null
    var jahre by gemerkt<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
    LaunchedEffect(symbol) { if (jahre == null) jahre = state.jahresabschluesse(symbol) }
    var daten by gemerkt<ModellDaten?>(merker, "mod/daten") { null }
    val j = jahre
    LaunchedEffect(symbol, j) {
        if (j == null || daten != null) return@LaunchedEffect
        // [0.81] Signale oben und Abschnitt unten rufen diese Funktion beide auf: geladen wird einmal je Seite (im Bereich der Seite),
        // die Zinsen und die Kurse gleichzeitig statt nacheinander
        val laden: suspend () -> Unit = {
            val (tnx, kurse) = kotlinx.coroutines.coroutineScope {
                // Hängt eine der beiden Quellen, rechnen die Modelle nach zwanzig Sekunden ohne sie (ohne Zins, ohne Kursverlauf)
                val z = async { kotlinx.coroutines.withTimeoutOrNull(20_000L) { ohneAbbruch { state.market.kurseRoh(listOf("^TNX"))["^TNX"]?.price }.getOrNull()?.takeIf { it > 0 && it < 30 } } }
                val k = async { kotlinx.coroutines.withTimeoutOrNull(20_000L) { ohneAbbruch { state.kurseNativ(symbol) }.getOrNull().orEmpty() }.orEmpty() }
                z.await() to k.await()
            }
            val aktien = p.mehr.aktien.takeIf { it > 0 } ?: j.lastOrNull()?.aktien
            val splits = if (GewinnSchnitt.splitVerdacht(j, aktien)) ohneAbbruch { state.market.splits(symbol) }.getOrNull().orEmpty() else emptyList()
            daten = ModellDaten(tnx, kurse, splits)
        }
        if (merker != null) merker.starte("mod/daten/laden/$symbol") { laden() } else laden()
    }
    val damodaran = LangeLageDaten.damodaran.rememberDatei()
    val brancheKgv = remember(damodaran, p.industry) { damodaran?.let { d -> Damodaran.branche(d, p.industry)?.werte?.lastOrNull() } }
    val abschluesse = j?.takeIf { it.isNotEmpty() } ?: return null
    val d = daten ?: return null
    val risikofrei = state.riskFree * 100.0
    // Waage aus dem Fuer und Wider derselben Seite (ChancenUndRisiken legt sie im Merker ab); ohne Waage die Grundschwellen
    val waage = merker?.zustand<BullBear.Waage?>(WAAGE_SCHLUESSEL) { null }?.value
    // [0.81] Signale oben und Abschnitt unten brauchen dieselben Modelle: gerechnet wird einmal je Eingabe (im Merker der Seite), nicht
    // bei jedem der beiden Aufrufe und nicht bei jedem Aufbau der Seite
    val laenderPraemie = remember(p.country) { laenderPraemieFuer(p.country) }
    val eingaben = listOf(p, quote?.nativePrice, quote?.peRatio, quote?.nativeCurrency, abschluesse, d, seite, risikofrei, brancheKgv, waage?.wert, laenderPraemie)
    val rechne = {
        val l = modellEingabe(p, quote, abschluesse, seite, risikofrei, d, brancheKgv, laenderPraemie)
        // Eine Quelle fuer Modellmenge, Median und Urteil: dieselbe Funktion wie im Bericht und im Finder
        val aus = Bewertungsmodelle085.auswerten(l.eingabe, waage?.wert, kennzahlenFehlen(p, quote))
        ModellStand(l, aus.basis, aus.gesamt, waage, abschluesse, aus.erweitert)
    }
    val stand = if (merker != null) merker.gerechnet("mod/stand", eingaben, rechne) else remember(*eingaben.toTypedArray()) { rechne() }
    val gesamt = stand.gesamt
    // [0.81] Ohne Gesamtwert (weniger als drei Modelle) bleibt der Abschnitt weg, ausser Modelle sind als unplausibel ausgeschieden: dann steht der Grund da
    if (gesamt == null && stand.ergebnisse.none { it.grund == Bewertungsmodelle.Grund.UNPLAUSIBEL } &&
        stand.erweitert.modelle.none { it.grund == Bewertungsmodelle085.Grund.UNPLAUSIBEL }
    ) return null
    return stand
}

@Composable
internal fun BewertungModelleAbschnitt(
    state: AppState, symbol: String, name: String, quote: Quote?, profile: MarketApi.Profile?, seite: SeitenWaehrung, merker: SeitenMerker?,
) {
    val p = profile ?: return
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    val stand = rememberModellStand(state, symbol, quote, profile, seite, merker) ?: return
    BewertungModelleAnzeige(stand, symbol, quote, p, seite, merker, fx) { zu -> BilanzBlatt(state, symbol, name, quote, profile, zu) }
}

// Darstellung des Abschnitts aus dem fertigen Stand der Modelle. Getrennt vom Laden der Zahlen, damit die Bildtests sie ohne
// AppState mit festen Daten zeigen; bilanzBlatt ist das Blatt der Bilanzpruefung (braucht den AppState).
@Composable
internal fun BewertungModelleAnzeige(
    stand: ModellStand, symbol: String, quote: Quote?, p: MarketApi.Profile, seite: SeitenWaehrung, merker: SeitenMerker?,
    fx: Map<String, Double>, jetzt: Long = 0L, bilanzBlatt: @Composable (zu: () -> Unit) -> Unit,
) {
    val abschluesse = stand.abschluesse
    val lage = stand.lage
    val ergebnisse = stand.ergebnisse
    val waage = stand.waage
    val gesamt = stand.gesamt
    val bericht = lage.bericht
    if (gesamt == null) {
        // Kein Modell mit brauchbarem Wert: keine Zahl, keine Einstufung, dafuer der Grund je Modell
        FirmaAbschnitt(
            bmText("titel"), KernZeile(listOf(KernTeil(bmText("ohneGesamt.kern"))), KernTeil(bmText("keineBeratung"))), bmText("info"), firmaOffen(merker, "modelle"), titelGross = true,
        ) {
            Text(bmText("ohneGesamt.satz"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp))
            ergebnisse.filter { !it.anwendbar && it.grund != Bewertungsmodelle.Grund.BANK && it.grund != Bewertungsmodelle.Grund.REIT }.forEachIndexed { i, e ->
                if (i > 0) Trennlinie()
                KeyValueRow(bmText("m." + e.modell.name), "–", hint = e.grund?.let { bmText("g." + it.name) }, titel = true)
            }
        }
        return
    }
    val kurs = lage.eingabe.kurs
    val erweitert = stand.erweitert
    val werte = remember(ergebnisse, erweitert, lage.eingabe.gattung) {
        Bewertungsmodelle085.kombinierteWerte(ergebnisse, erweitert, lage.eingabe.gattung)
    }
    val pruefung = remember(abschluesse, p, quote?.marketCap, fx, bericht) {
        Bewertungsmodelle.pruefung(abschluesse, boersenwertBericht(bericht, p, quote, fx), p.sector, p.industry)
    }

    // Kernaussage: Einordnung, Einstufung nach den festen Regeln und Kursziel, darunter gut sichtbar der Hinweis
    // Eigene Rechnung und Analystenkonsens stehen getrennt und mit Quelle da: „Fair bewertet“ ist das Urteil der Modelle,
    // „Raten zum Kauf“ die Meinung der Analysten. Die Einstufung nach Regeln und Waage steht in der Zeile darunter.
    val analystenRichtung = app.tryfolio.engine.AnalystenAnzeige.richtung(p.recommendation)
    val analystenLage = app.tryfolio.engine.SignalUeberblick.analysten(analystenRichtung, p.analystCount)
    val kern = KernZeile(
        listOfNotNull(
            gesamt.einordnung?.let { KernTeil(Widerspruch081Texte.t("w.kern.modelle", if (stand.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("ein.uneinheitlich") else bmText("ein." + it.name))) },
            if (analystenLage != null) KernTeil(
                Widerspruch081Texte.t(
                    "w.kern.analysten",
                    Verstaendnis081Texte.t(when (analystenRichtung) { 1 -> "sb.an.kaufen"; 0 -> "sb.an.halten"; else -> "sb.an.verkaufen" }),
                ),
            ) else null,
            KernTeil(bmText("kursziel", seite.preis(gesamt.kursziel, bericht))),
        ),
        KernTeil(bmText("keineBeratung")),
    )
    var infoBlatt by remember(symbol) { mutableStateOf<Bewertungsmodelle.Ergebnis?>(null) }
    var infoBlatt085 by remember(symbol) { mutableStateOf<Bewertungsmodelle085.Ergebnis?>(null) }
    var bilanz by remember(symbol) { mutableStateOf(false) }
    var herleitungBlatt by remember(symbol) { mutableStateOf(false) }
    var grenzenBlatt by remember(symbol) { mutableStateOf(false) }
    val de = I18n.lang == Lang.DE
    FirmaAbschnitt(bmText("titel"), kern, bmText("info"), firmaOffen(merker, "modelle"), titelGross = true) {
        // Einstufung: ein Tipp erklaert die Regeln mit ihren Schwellen und der Waage
        gesamt.einstufung?.let { st ->
            InfoWertZeile(
                Widerspruch081Texte.t("w.stufe"), if (stand.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("ein.uneinheitlich") else bmText("stufe." + st.name), bmText("stufeZeile"),
                bmText(
                    "regel", Fmt.signedPct(Bewertungsmodelle.KAUFEN_AB, 0), Fmt.signedPct(Bewertungsmodelle.VERKAUFEN_UNTER, 0),
                    Fmt.num(Bewertungsmodelle.WAAGE_SCHIEBT, 0), BewertungsmodelleTexte.waageZahl(Bewertungsmodelle.WAAGE_FALLE),
                ) + "\n\n" + app.tryfolio.i18n.Bewertung086Texte.t("regel.spanne", Fmt.pct(Bewertungsmodelle.SPANNE_MARGE_MIN, 0)) +
                    "\n\n" + app.tryfolio.i18n.Bewertung086Texte.t("regel.uneinheitlich", Fmt.num(Bewertungsmodelle085.STREUUNG_UNEINHEITLICH, 0)),
            )
            // Wenige Modelle tragen keine Einstufung ohne Vorbehalt: der Hinweis steht gleich darunter
            if (gesamt.anzahl < app.tryfolio.engine.Widerspruch.MIN_MODELLE_URTEIL) {
                Text(
                    app.tryfolio.i18n.Runde7bTexte.t("a.stufe.duenn", gesamt.anzahl.toString()), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
                )
            }
        }
        Text(
            bmText("keineBeratung"), style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
        )
        // Rechenweg mit den Zahlen dieser Aktie und die Grenzen der Methode, beide als Blatt
        if (gesamt.herleitung != null) {
            AmpelZeile(bmText("herl.titel"), null, BewertungsmodelleTexte.herleitungKurz(de, gesamt) { Fmt.signedPct(it, 0) }.orEmpty()) { herleitungBlatt = true }
        }
        AmpelZeile(bmText("grenzen.titel"), null, if (stand.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("grenze.uneinheitlich") else BewertungsmodelleTexte.grenzeKurz(de, gesamt.einordnung)) { grenzenBlatt = true }
        medianSatz(gesamt, bericht, seite)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp)) }
        SpannenBalken(gesamt, kurs, werte, kurs?.let { seite.preis(it, bericht) })
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(app.tryfolio.i18n.Bewertung086Texte.t("bal.tief", seite.preis(werte.first(), bericht)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            Text(app.tryfolio.i18n.Bewertung086Texte.t("bal.hoch", seite.preis(werte.last(), bericht)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        val unter = listOfNotNull(
            gesamt.ueberKurs?.let { bmText("kern.ueber", it.toString(), gesamt.anzahl.toString()) } ?: bmText("kern.ohneKurs", gesamt.anzahl.toString()),
            if (gesamt.anzahl >= Bewertungsmodelle.VIERTEL_AB) app.tryfolio.i18n.Bewertung086Texte.t("kern.haelfte", seite.preis(gesamt.unten, bericht), seite.preis(gesamt.oben, bericht))
                else bmText("kern.spanne", seite.preis(gesamt.unten, bericht), seite.preis(gesamt.oben, bericht)),
            gesamt.lage?.let { if (gesamt.anzahl >= Bewertungsmodelle.VIERTEL_AB) app.tryfolio.i18n.Bewertung086Texte.t("lage." + it.name) else bmText("lage." + it.name) },
            bmText("streuung", Fmt.pct(gesamt.streuung, 0)),
            bmText("gattung." + lage.eingabe.gattung.name).takeIf { lage.eingabe.gattung != Bewertungsmodelle.Gattung.NORMAL },
        ).joinToString(PUNKT)
        PunktText(unter, Modifier.padding(horizontal = 20.dp).padding(top = 6.dp))

        val mitWert = ergebnisse.filter { it.anwendbar && it.wertJeAktie != null }
        val fehlt = ergebnisse.filter { !it.anwendbar && it.grund != Bewertungsmodelle.Grund.BANK && it.grund != Bewertungsmodelle.Grund.REIT }
        // Die Einstufungen der Zeilen sind Urteile: der Hinweis steht gleich daneben
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) { Zwischenkopf(bmText("kopf.modelle")) }
            Text(
                bmText("keineBeratung"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 20.dp, bottom = 4.dp),
            )
        }
        val kursText = kurs?.let { seite.preis(it, bericht) }
        mitWert.forEachIndexed { i, e ->
            if (i > 0) Trennlinie()
            val v = e.wertJeAktie ?: return@forEachIndexed
            ModellZeile(
                // Der Prozentwert neben dem Pfeil ist dieselbe Sicherheitsmarge wie im Blatt und in der Einstufung (Runde 8b, 972)
                bmText("m." + e.modell.name), seite.preis(v, bericht), v, kurs, kursText, Bewertungsmodelle.margeJeModell(v, kurs),
                Bewertungsmodelle.ordnungJeModell(e.modell, v, kurs), !e.modell.gesamt,
                if (e.modell == Bewertungsmodelle.Modell.GRAHAM_FORMEL) bmText("nebenwert") else null,
            ) { infoBlatt = e }
        }
        val mitWert085 = erweitert.modelle.filter { it.anwendbar && it.wertJeAktie != null }
        val fehlt085 = erweitert.modelle.filter { !it.anwendbar && it.grund != Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG && it.grund != Bewertungsmodelle085.Grund.KEIN_SAAS }
        if (mitWert085.isNotEmpty()) {
            Zwischenkopf(bm085Text("kopf.neu"))
            mitWert085.forEachIndexed { i, e ->
                if (i > 0) Trennlinie()
                val v = e.wertJeAktie ?: return@forEachIndexed
                val stufe = if (!e.modell.gesamt) null else Bewertungsmodelle.margeJeModell(v, kurs)?.let { Bewertungsmodelle.ordnungFuer(Bewertungsmodelle.stufeFuer(it)) }
                ModellZeile(
                    bm085Text("m." + e.modell.name), seite.preis(v, bericht), v, kurs, kursText, Bewertungsmodelle.margeJeModell(v, kurs),
                    stufe, !e.modell.gesamt, if (!e.modell.gesamt) bm085Text("orientierung") else null,
                ) { infoBlatt085 = e }
            }
        }
        val hatVertiefung = erweitert.fcfReverseDcf != null || erweitert.evaAnalyse != null || erweitert.shareholderYield != null || erweitert.ruleOf40 != null
        if (hatVertiefung) {
            Zwischenkopf(bm085Text("kopf.kennzahlen"))
            var zIdx = 0
            erweitert.fcfReverseDcf?.let { f ->
                if (zIdx++ > 0) Trennlinie()
                KeyValueRow(
                    bm085Text("d.fcfRev.titel"),
                    bm085Text("d.fcfRev.wert", Fmt.signedPct(f.implizitesWachstum, 1)),
                    hint = bm085Text("d.fcfRev.hint", Fmt.pct(f.fcfYieldEv, 1), Fmt.num(f.evFcf, 1) + "×", Fmt.pct(f.wacc, 1)),
                    titel = true,
                )
            }
            erweitert.evaAnalyse?.let { ev ->
                if (zIdx++ > 0) Trennlinie()
                val lageText = bm085Text(if (ev.wertschaffend) "d.eva.wertschaffend" else "d.eva.vernichtend")
                KeyValueRow(
                    bm085Text("d.eva.titel"),
                    bm085Text("d.eva.wert", Fmt.signedPct(ev.spread, 1)),
                    hint = bm085Text("d.eva.hint", Fmt.pct(ev.roic, 1), Fmt.pct(ev.wacc, 1)) + PUNKT + lageText,
                    titel = true,
                )
            }
            erweitert.shareholderYield?.let { sy ->
                if (zIdx++ > 0) Trennlinie()
                val chowder = sy.chowder?.let { PUNKT + bm085Text("d.tsy.chowder", Fmt.pct(it, 1)) }.orEmpty()
                KeyValueRow(
                    bm085Text("d.tsy.titel"),
                    bm085Text("d.tsy.wert", Fmt.pct(sy.gesamtRendite, 1)),
                    hint = bm085Text("d.tsy.hint", Fmt.pct(sy.dividendenRendite, 1), Fmt.pct(sy.rueckkaufRendite, 1)) + chowder,
                    titel = true,
                )
            }
            erweitert.ruleOf40?.let { r40 ->
                if (zIdx++ > 0) Trennlinie()
                KeyValueRow(
                    bm085Text("d.r40.titel"),
                    bm085Text("d.r40.wert", Fmt.pct(r40.punktzahl, 0)),
                    hint = bm085Text("d.r40.hint", Fmt.signedPct(r40.umsatzWachstum, 0), Fmt.pct(r40.marge, 0)) + PUNKT + bm085Text("d.r40." + r40.stufe.name),
                    titel = true,
                )
            }
        }
        if (fehlt.isNotEmpty() || fehlt085.isNotEmpty()) {
            Zwischenkopf(bmText("kopf.fehlt"))
            var fIdx = 0
            fehlt.forEach { e ->
                if (fIdx++ > 0) Trennlinie()
                KeyValueRow(bmText("m." + e.modell.name), "–", hint = e.grund?.let { bmText("g." + it.name) }, titel = true)
            }
            fehlt085.forEach { e ->
                if (fIdx++ > 0) Trennlinie()
                KeyValueRow(bm085Text("m." + e.modell.name), "–", hint = e.grund?.let { bm085Text("g." + it.name) }, titel = true)
            }
        }
        // Qualitaetspruefung neben den Werten: Piotroski, Altman, Beneish, Ohlson O-Score; ein Tipp oeffnet das Blatt der Bilanz
        val teile = bilanzMessungen(pruefung.piotroski, pruefung.altman, false) +
            listOfNotNull(
                pruefung.beneish?.let { bmText(if (it.auffaellig) "q.m.auffaellig" else "q.m.unauffaellig") },
                pruefung.ohlson?.let { bm085Text("d.ohlson." + it.zone.name, Fmt.pct(it.wahrscheinlichkeit * 100.0, 0)) },
            )
        if (teile.isNotEmpty()) {
            AmpelZeile(bmText("q.titel"), null, teile.first(), teile.drop(1).joinToString(PUNKT).ifEmpty { null }) { bilanz = true }
        }
        OffenlegungZeile(
            quote?.let { it.marketTime.takeIf { m -> m > 0L } ?: it.updatedAt } ?: 0L,
            app.tryfolio.ui.ExportBauer.anzeigeZone(symbol, quote), jetzt,
        )
    }
    infoBlatt?.let { e ->
        val sb = modellSteckbrief(e.modell)
        MarktInfoBlatt(bmText("m." + e.modell.name), modellInfo(e, bericht, seite, kurs), sb, steckbriefName = sb == "bewertung_eigen") { infoBlatt = null }
    }
    infoBlatt085?.let { e ->
        MarktInfoBlatt(bm085Text("m." + e.modell.name), modellInfo085(e, bericht, seite, kurs)) { infoBlatt085 = null }
    }
    if (herleitungBlatt) {
        val zeilen = BewertungsmodelleTexte.herleitung(
            de, gesamt, seite.preis(gesamt.median, bericht), kurs?.let { seite.preis(it, bericht) } ?: "–", waage?.let { S.bbStufe(it.stufe.ordinal) },
            { Fmt.pct(it, 0) }, { Fmt.signedPct(it, 0) }, { Fmt.num(it, 1) },
            uneinheitlich = if (stand.uneinheitlich) (stand.streuFaktor ?: 0.0) to (gesamt.einstufung?.let { s -> bmText("stufe." + s.name) }.orEmpty()) else null,
        )
        MarktInfoBlatt(bmText("herl.titel"), zeilen.joinToString("\n") { "• $it" } + "\n\n" + bmText("keineBeratung")) { herleitungBlatt = false }
    }
    if (grenzenBlatt) {
        MarktInfoBlatt(bmText("grenzen.titel"), BewertungsmodelleTexte.grenzen(de) { Fmt.pct(it, 0) }.joinToString("\n") { "• $it" }) { grenzenBlatt = false }
    }
    if (bilanz) bilanzBlatt { bilanz = false }
    if (ergebnisse.any { it.modell == Bewertungsmodelle.Modell.KGV_BRANCHE && it.anwendbar }) {
        QuellenMelden(QuelleLink("Aswath Damodaran, NYU Stern", Damodaran.SEITE))
    }
}
