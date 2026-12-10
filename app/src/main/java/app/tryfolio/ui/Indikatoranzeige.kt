package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.engine.Gesamtrichtung
import app.tryfolio.engine.IndikatorTreffer
import app.tryfolio.engine.Indikatoren
import app.tryfolio.engine.Kerzenmuster
import app.tryfolio.i18n.S
import java.util.TreeMap

// Farben der Indikatorlinien im Kurschart: gedeckte Toene, getrennt von Gruen und Rot. Die Texte darunter bleiben grau.
// Das dunkle Design nimmt sie so, im hellen und im Sepia-Design werden sie mit indFarbe nachgedunkelt.
internal val SMA50_FARBE = Color(0xFF6F9BE8)
internal val SMA200_FARBE = Color(0xFFD9A55B)
internal val BOLLINGER_FARBE = Color(0xFFA48FD6)
internal val MACD_FARBE = Color(0xFF5FB3BF)
internal val MACD_SIGNAL_FARBE = Color(0xFFD9927A)
internal val STOCH_FARBE = Color(0xFFC98DB5)
internal val ATR_FARBE = Color(0xFF9FB0BA)
internal val OBV_FARBE = Color(0xFFB59F8C)
internal val ICHIMOKU_FARBE = Color(0xFF7FB8A8)
internal val SAR_FARBE = Color(0xFFC9C28A)
internal val KREUZ_FARBE = Color(0xFFC49A9A)

// Alle Indikatoren in der Reihenfolge der Auswahl; Schluessel wie in Indikatoren.Deutung.art.
// Das Kerzenmuster (5.94) zeichnet keine Linie, es steht nur in der Deutung. Golden/Death Cross (0.76) nutzt die beiden
// Durchschnittslinien und markiert das Kreuzen im Chart.
internal val INDIKATOREN = listOf("sma50", "sma200", "kreuz", "bb", "ichimoku", "sar", "rsi", "stoch", "macd", "atr", "obv", "kerzen")

// Schaltet den Indikator k (Schluessel aus INDIKATOREN) in den Einstellungen um; unbekannte Schluessel aendern nichts.
// Jeder Indikator hat seinen eigenen Schalter, sonst schaltete ein Tipp auf ihn einen anderen um.
internal fun indikatorSchalten(it: app.tryfolio.data.Settings, k: String): app.tryfolio.data.Settings = when (k) {
    "sma50" -> it.copy(indSma50 = !it.indSma50)
    "sma200" -> it.copy(indSma200 = !it.indSma200)
    "kreuz" -> it.copy(indKreuz = !it.indKreuz)
    "bb" -> it.copy(indBollinger = !it.indBollinger)
    "rsi" -> it.copy(indRsi = !it.indRsi)
    "stoch" -> it.copy(indStoch = !it.indStoch)
    "atr" -> it.copy(indAtr = !it.indAtr)
    "obv" -> it.copy(indObv = !it.indObv)
    "ichimoku" -> it.copy(indIchimoku = !it.indIchimoku)
    "sar" -> it.copy(indSar = !it.indSar)
    "kerzen" -> it.copy(indKerzen = !it.indKerzen)
    "macd" -> it.copy(indMacd = !it.indMacd)
    else -> it
}

// Indikatoren aus der Tagesreihe eines Werts, je Tag (Tagesnummer) ein Wert; dazu der letzte Kurs zum Angleichen.
internal class IndikatorReihen(
    val sma50: TreeMap<Long, Double>,
    val sma200: TreeMap<Long, Double>,
    val bbOben: TreeMap<Long, Double>,
    val bbUnten: TreeMap<Long, Double>,
    val rsi: TreeMap<Long, Double>,
    val macd: TreeMap<Long, Double>,
    val macdSignal: TreeMap<Long, Double>,
    val macdHist: TreeMap<Long, Double>,
    val stochK: TreeMap<Long, Double>,
    val stochD: TreeMap<Long, Double>,
    // ATR in Prozent des Kurses.
    val atr: TreeMap<Long, Double>,
    // On-Balance-Volume, leer ohne Umsaetze.
    val obv: TreeMap<Long, Double>,
    val ichimokuKijun: TreeMap<Long, Double>,
    val ichimokuA: TreeMap<Long, Double>,
    val ichimokuB: TreeMap<Long, Double>,
    // Parabolic SAR getrennt nach Seite, damit die Linie beim Wechsel abbricht.
    val sarUnten: TreeMap<Long, Double>,
    val sarOben: TreeMap<Long, Double>,
    val letzterKurs: Double,
    // Was die Indikatoren zum letzten Kurs sagen.
    val deutungen: List<Indikatoren.Deutung>,
    // Alle Kreuzungen der 50- und der 200-Tage-Linie: Tagesnummer und Richtung (true = Golden Cross).
    val kreuzungen: List<Pair<Long, Boolean>>,
    // Juengstes Kerzenmuster der letzten Tage fuer den Sprung in den erweiterten Chart.
    val kerzenMarke: Kerzenmuster.Marke?,
    // Gesamtrichtung aus allen Indikatoren der Seite und den zusaetzlichen des erweiterten Charts.
    val gesamt: Gesamtrichtung.Ergebnis?,
    // [0812] Trendregime aus Kurs, 20-, 50- und 200-Tage-Durchschnitt; null unter 200 Tageskerzen
    val regime: app.tryfolio.engine.Trendregime.Regime? = null,
) {
    companion object {
        fun aus(kerzen: List<Candle>): IndikatorReihen {
            val l = kerzen.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
            val tage = l.map { Math.floorDiv(it.t, 86_400_000L) }
            val werte = l.map { it.close }
            // Fehlen Hoch und Tief (manche Reihen haben nur Schlusskurse), zaehlt der Schlusskurs
            val hoch = l.map { if (it.high > 0 && it.high.isFinite()) maxOf(it.high, it.close) else it.close }
            val tief = l.map { if (it.low > 0 && it.low.isFinite()) minOf(it.low, it.close) else it.close }
            val umsatz = l.map { if (it.volume.isFinite() && it.volume > 0) it.volume else 0.0 }
            fun karte(r: List<Double?>) = TreeMap<Long, Double>().apply { r.forEachIndexed { i, v -> if (v != null) put(tage[i], v) } }
            val bb = Indikatoren.bollinger(werte)
            val m = Indikatoren.macd(werte)
            val s = Indikatoren.stochastik(hoch, tief, werte)
            val a = Indikatoren.atr(hoch, tief, werte)
            val mitUmsatz = umsatz.takeLast(60).count { it > 0 } >= 40
            val ich = Indikatoren.ichimoku(hoch, tief)
            val sar = Indikatoren.sar(hoch, tief)
            val eroeffnung = l.map { if (it.open > 0 && it.open.isFinite()) it.open else Double.NaN }
            val s50 = Indikatoren.sma(werte, 50)
            val deutungen = Indikatoren.deuten(tage, werte, hoch, tief, umsatz) + listOfNotNull(Kerzenmuster.deutung(tage, eroeffnung, hoch, tief, werte)) +
                listOfNotNull(app.tryfolio.engine.Chartformationen.deutung(tage, hoch, tief, werte))
            return IndikatorReihen(
                karte(Indikatoren.sma(werte, 50)),
                karte(Indikatoren.sma(werte, 200)),
                karte(bb.oben),
                karte(bb.unten),
                karte(Indikatoren.rsi(werte, 14)),
                karte(m.linie),
                karte(m.signal),
                karte(m.histogramm),
                karte(s.k),
                karte(s.d),
                karte(werte.indices.map { i -> a[i]?.let { it / werte[i] * 100 } }),
                if (mitUmsatz) karte(Indikatoren.obv(werte, umsatz)) else TreeMap(),
                karte(ich.kijun),
                karte(ich.spanA),
                karte(ich.spanB),
                karte(sar.wert.mapIndexed { i, v -> v.takeIf { sar.aufwaerts[i] } }),
                karte(sar.wert.mapIndexed { i, v -> v.takeIf { !sar.aufwaerts[i] } }),
                werte.lastOrNull() ?: 0.0,
                deutungen,
                Indikatoren.alleKreuzungen(s50, Indikatoren.sma(werte, 200)).map { tage[it.first] to it.second },
                Kerzenmuster.marke(tage, eroeffnung, hoch, tief, werte),
                Gesamtrichtung.berechnen(deutungen + Gesamtrichtung.zusatz(werte, hoch, tief, umsatz) + listOfNotNull(Gesamtrichtung.trend(hoch, tief, werte))),
                app.tryfolio.engine.Trendregime.aus(werte),
            )
        }
    }
}

// Linienfarbe fuer das Design: dunkel unveraendert, hell und Sepia ein Stueck Richtung Schwarz, damit sie auf hellem Grund
// mindestens etwa 3:1 erreichen.
internal fun indFarbe(c: Color, dunkel: Boolean): Color = if (dunkel) c else androidx.compose.ui.graphics.lerp(c, Color.Black, 0.38f)

internal fun indikatorFarbe(art: String, standard: Color, dunkel: Boolean = true): Color = indikatorFarbeDunkel(art)?.let { indFarbe(it, dunkel) } ?: standard

private fun indikatorFarbeDunkel(art: String): Color? = when (art) {
    "sma50" -> SMA50_FARBE
    "sma200" -> SMA200_FARBE
    "bb" -> BOLLINGER_FARBE
    "macd" -> MACD_FARBE
    "stoch" -> STOCH_FARBE
    "atr" -> ATR_FARBE
    "obv" -> OBV_FARBE
    "ichimoku" -> ICHIMOKU_FARBE
    "sar" -> SAR_FARBE
    "kreuz" -> KREUZ_FARBE
    else -> null
}


// Trefferbilanzen je Wert (5.92), solange die App laeuft: die Rechnung ueber zehn Jahre Tageskurse dauert einen
// Moment und aendert sich ueber den Tag kaum.
// Allgemeine Trefferbilanz ueber viele Aktien und Indizes (mitgeliefert), einmal gelesen.
internal val ALLGEMEIN: app.tryfolio.engine.IndikatorAllgemein.Datei? by lazy {
    runCatching {
        app.tryfolio.engine.IndikatorAllgemein.lesen(app.tryfolio.plattform.Plattform.asset("indikatoren/allgemein.json").decodeToString())
    }.getOrNull()
}

internal object TrefferSpeicher {
    private val speicher = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Map<String, IndikatorTreffer.Bilanz>>>()

    fun lesen(symbol: String): Map<String, IndikatorTreffer.Bilanz>? =
        speicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second

    // Rechnet im aufrufenden Thread (aus einem Hintergrund-Kontext aufrufen) und merkt sich das Ergebnis.
    fun rechnen(symbol: String, kerzen: List<Candle>): Map<String, IndikatorTreffer.Bilanz> =
        IndikatorTreffer.alle(kerzen, INDIKATOREN).also { speicher[symbol] = System.currentTimeMillis() to it }
}

// Grauer Knopf „Indikatoren“ unter dem Chart; aufgeklappt folgen darunter die Namen (IndikatorNamen). Die
// Tippflaeche ist mindestens 48 dp hoch.
@Composable
internal fun IndikatorKnopf(offen: Boolean, aufZu: () -> Unit, modifier: Modifier = Modifier) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.textKlick(0.dp, 12.dp, onClick = aufZu).heightIn(min = 48.dp).padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Offen = hell und kraeftig, damit der Knopf seinen Zustand zeigt (Runde 8b, 968)
        Text(S.indButton, style = MaterialTheme.typography.labelSmall, color = if (offen) MaterialTheme.colorScheme.onSurface else grau, fontWeight = if (offen) androidx.compose.ui.text.font.FontWeight.SemiBold else null)
    }
}

// Namen aller Indikatoren in einer umbrechenden Reihe ueber die ganze Breite; jeder schaltet seinen Indikator ein
// oder aus. Eingeschaltete stehen hell mit Strich in ihrer Linienfarbe. Jede Tippflaeche ist mindestens 48 dp gross.
// imChart = false (1T, 1W, kurzer eigener Zeitraum): Der Chart zeigt keine Linien, die Namen stehen gedaempft und ein
// Hinweis sagt, ab wann. Die Deutung darunter gilt trotzdem.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IndikatorNamen(aktiv: Set<String>, umschalten: (String) -> Unit, modifier: Modifier = Modifier, imChart: Boolean = true) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val hell = MaterialTheme.colorScheme.onSurface
    val daempfung = if (imChart) 1f else 0.5f
    FlowRow(modifier, verticalArrangement = Arrangement.Center) {
        INDIKATOREN.forEach { k ->
            val an = k in aktiv
            val strich = indikatorFarbe(k, hell, LocalSignal.current.dark).copy(alpha = daempfung)
            val form = androidx.compose.foundation.shape.RoundedCornerShape(Radius.chip)
            // An und aus unterscheiden sich auf einen Blick: an = Fläche und Rand in der Linienfarbe, kräftige Schrift;
            // aus = nur ein feiner Rand, normale Schrift in der Textfarbe (nicht ausgegraut)
            Box(
                Modifier.sizeIn(minHeight = 48.dp).padding(horizontal = 3.dp).clip(form)
                    .clickable(role = androidx.compose.ui.semantics.Role.Switch) { umschalten(k) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    S.indName(k), style = MaterialTheme.typography.labelMedium,
                    color = hell.copy(alpha = if (an) daempfung else 0.8f * daempfung),
                    fontWeight = if (an) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, softWrap = false,
                    modifier = Modifier
                        .background(if (an) strich.copy(alpha = 0.22f * daempfung) else Color.Transparent, form)
                        .border(1.dp, if (an) strich else grau.copy(alpha = 0.45f * daempfung), form)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        if (!imChart) {
            Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
                Text(S.auIndikatorenAbMonat, style = MaterialTheme.typography.labelSmall, color = grau)
            }
        }
    }
}

// Was die eingeschalteten Indikatoren zum letzten Kurs sagen: je Indikator eine Zeile mit Einordnung und darunter,
// was das heisst, ohne Farben. Die Zusammenschau steht in der Gesamtrichtung darunter. Seit 5.92 steht je Indikator eine Zeile zur Aussagekraft
// seiner Signale bei diesem Wert dabei (bilanzen; null = wird noch gerechnet). Grund, Erklaerung und die Zahlen
// hinter der Bilanz stehen erst nach einem Tipp auf die Zeile.
@Composable
internal fun IndikatorDeutung(
    deutungen: List<Indikatoren.Deutung>,
    aktiv: Set<String>,
    modifier: Modifier = Modifier,
    bilanzen: Map<String, IndikatorTreffer.Bilanz>? = null,
    // Route in den erweiterten Chart auf das Kerzenmuster (ChartSprung.route), null ohne Muster.
    kerzenRoute: String? = null,
    // Beschriftung des Sprungs: Name und Tag des juengsten Musters
    kerzenText: String = "",
    onRoute: (String) -> Unit = {},
) {
    val gezeigt = deutungen.filter { it.art in aktiv }.sortedBy { INDIKATOREN.indexOf(it.art) }
    // Chartformationen stehen bei den Kerzenmustern und folgen deren Schalter
    val formation = if ("kerzen" in aktiv) deutungen.firstOrNull { it.art == app.tryfolio.engine.Chartformationen.ART } else null
    if (gezeigt.isEmpty() && formation == null) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var erklaert by remember { mutableStateOf<Set<String>>(emptySet()) }
    Column(modifier) {
        gezeigt.forEach { d ->
            val offen = d.art in erklaert
            val b = bilanzen?.get(d.art)
            Column(Modifier.fillMaxWidth().zeilenKlick { erklaert = if (offen) erklaert - d.art else erklaert + d.art }.padding(vertical = 5.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // Name in der Linienfarbe des Indikators wie sein Knopf oben (0.84)
                    Text(S.indName(d.art), style = MaterialTheme.typography.labelLarge, color = indikatorFarbe(d.art, MaterialTheme.colorScheme.onSurface, LocalSignal.current.dark))
                    Spacer(Modifier.weight(1f))
                    // Einordnung rechts, damit sie beim Ueberfliegen untereinander steht
                    TendenzText(Indikatoren.tendenz(d).name, style = MaterialTheme.typography.labelLarge)
                }
                Text(S.indLage(d.art, d.lage), style = MaterialTheme.typography.bodySmall, color = grau)
                // Eine Zeile Trefferbilanz; ohne genug Kurse (junge Werte) bleibt sie weg
                val bilanzText = when {
                    bilanzen == null -> S.p1BilanzLaedt
                    b == null -> null
                    b.treffer == null || b.vergleich == null -> S.p1BilanzWenig
                    else -> S.p1BilanzZeile(b.stufe.name, Fmt.pct(b.treffer * 100, 0), Fmt.pct(b.vergleich * 100, 0), d.art == "atr") +
                        S.p1BilanzGemessen(d.art) + S.p1BilanzSeit(java.time.LocalDate.ofEpochDay(b.ab).year, b.signale)
                }?.let { t ->
                    // Darunter die allgemeine Bilanz ueber viele Werte, damit man den Einzelwert einordnen kann
                    val a = ALLGEMEIN?.let { f -> f.arten[d.art]?.let { e -> f to e } }
                    if (a == null) t else t + S.p1BilanzAllgemein(Fmt.pct(a.second.treffer * 100, 0), Fmt.pct(a.second.vergleich * 100, 0), a.first.werte, a.first.ab)
                } ?: ALLGEMEIN?.let { f -> f.arten[d.art]?.let { e -> S.p1BilanzAllgemein(Fmt.pct(e.treffer * 100, 0), Fmt.pct(e.vergleich * 100, 0), f.werte, f.ab).trimStart('\n') } }
                // Sprung zum juengsten Muster gleich unter den Kurzzeilen, auch eingeklappt
                if (d.art == "kerzen" && kerzenRoute != null) {
                    Box(Modifier.heightIn(min = 48.dp).textKlick(0.dp) { onRoute(kerzenRoute) }, contentAlignment = Alignment.CenterStart) {
                        Text(kerzenText, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link)
                    }
                }
                if (offen) {
                    // Die Trefferbilanz (Zahlen und Zeitraum) steht erst nach dem Tipp auf die Zeile
                    if (bilanzText != null) Text(bilanzText.trimStart('\n'), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
                    val kreuz = d.kreuzTag?.let { Fmt.date(it * 86_400_000L) }
                    val grund = S.indGrund(d.art, d.lage, Fmt.pct(kotlin.math.abs(d.wert), 1), Fmt.num(d.wert, 0), kreuz, d.kreuzAuf, d.eng)
                    if (grund.isNotBlank()) Text(grund, style = MaterialTheme.typography.bodySmall, color = grau)
                    StichpunktText(S.indErklaerung(d.art), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
                    if (b != null) Text(
                        S.p1BilanzDetail(
                            d.art, java.time.LocalDate.ofEpochDay(b.ab).year, b.signale, b.richtig,
                            b.treffer?.let { Fmt.pct(it * 100, 0) }, b.vergleich?.let { Fmt.pct(it * 100, 0) }, IndikatorTreffer.TAGE,
                        ),
                        style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp),
                    )
                    S.indForschung(d.art).takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        formation?.let { FormationZeile(it) }
        var lesart by rememberBlattOffen("Indikatoranzeige:lesart#1")
        Row(
            Modifier.heightIn(min = 40.dp).textKlick(0.dp) { lesart = true }.padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(S.indFussTitel, style = MaterialTheme.typography.labelSmall, color = grau)
        }
        if (lesart) MarktInfoBlatt(S.indFussTitel, S.indFuss + "\n\n" + S.indForschungAllgemein) { lesart = false }
    }
}

// Gesamtrichtung ueber allen Indikatoren: ein Wort, die Zaehlung und ein geteilter Balken (fallend links, neutral in der
// Mitte, steigend rechts). Ein Tipp zeigt, was je Indikator dahintersteckt. Es ist eine Zaehlung von Signalen.
@Composable
internal fun GesamtRichtung(ergebnis: Gesamtrichtung.Ergebnis, modifier: Modifier = Modifier) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    var offen by remember { mutableStateOf(false) }
    // Zeilen der Liste, deren Erklaerung gerade offen steht (ein Tipp auf die Zeile)
    var erklaert by remember { mutableStateOf(setOf<String>()) }
    val gesamt = ergebnis.einheiten.size
    Column(modifier.fillMaxWidth().zeilenKlick { offen = !offen }.padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(S.gsrTitel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            Text(S.gsrWort(ergebnis.wort.name), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
        Text(S.gsrZaehlung(ergebnis.steigend, ergebnis.fallend, ergebnis.neutral), style = MaterialTheme.typography.bodySmall, color = grau)
        // Die Zaehlung nennt Signale (Familien zaehlen einmal); sind es weniger als Zeilen, steht die Zahl der Indikatoren dabei
        val indikatoren = ergebnis.einheiten.sumOf { it.mitglieder.size }
        if (indikatoren > gesamt) Text(app.tryfolio.i18n.Runde20Texte.t("gsr.indikatoren", indikatoren.toString()), style = MaterialTheme.typography.bodySmall, color = grau)
        // Rund wie die uebrigen Balken der App (halbe Hoehe als Eckenradius)
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(8.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(50))) {
            listOf(ergebnis.fallend to signal.down, ergebnis.neutral to grau.copy(alpha = 0.45f), ergebnis.steigend to signal.up).forEach { (zahl, farbe) ->
                if (zahl > 0) Box(Modifier.weight(zahl.toFloat() / gesamt).fillMaxHeight().fillMaxWidth().drawBehind { drawRect(farbe) })
            }
        }
        if (offen) {
            Text(S.gsrHinweis, style = MaterialTheme.typography.bodySmall, color = grau)
            Spacer(Modifier.heightIn(min = 6.dp))
            // Rechts eine eigene Spalte nur fuer die Einordnung, alle Woerter an derselben linken Kante; Name und Erklaertext links daneben
            val spalte = tendenzBreite(MaterialTheme.typography.bodySmall)
            ergebnis.einheiten.forEach { e ->
                val mehrere = e.mitglieder.size > 1
                val infos = e.mitglieder.mapNotNull { m -> gesamtInfo(m.art).takeIf { it.isNotBlank() }?.let { gesamtName(m.art) to it } }
                Row(
                    Modifier.fillMaxWidth().then(
                        if (infos.isEmpty()) Modifier else Modifier.zeilenKlick { erklaert = if (e.schluessel in erklaert) erklaert - e.schluessel else erklaert + e.schluessel },
                    ).padding(top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    androidx.compose.foundation.layout.Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            if (mehrere) S.gsrFamilie(e.schluessel) else gesamtName(e.mitglieder.first().art),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (mehrere) Text(
                            S.gsrEinSignal + ": " + e.mitglieder.joinToString(", ") { gesamtName(it.art) + " " + S.indTendenz(Indikatoren.tendenz(it).name) },
                            style = MaterialTheme.typography.bodySmall, color = grau,
                        )
                        // Ein Tipp auf die Zeile erklaert den Indikator in einem Satz (bei einer Familie jeden Indikator)
                        if (e.schluessel in erklaert) infos.forEach { (n, t) ->
                            Text(
                                if (mehrere || t.isBlank()) "$n: $t" else t,
                                style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    androidx.compose.foundation.layout.Box(Modifier.width(spalte)) {
                        TendenzText(e.tendenz.name, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

// Name eines Indikators der Gesamtrichtung: die Seite nennt ihre zehn selbst, die zusaetzlichen kommen aus dem erweiterten Chart.
private fun gesamtName(art: String): String = if (art == app.tryfolio.engine.Chartformationen.ART) S.fmTitel else if (art == Gesamtrichtung.TREND) S.gsrTrend else if (art in Gesamtrichtung.ZUSATZ) S.chartIndikatorName(art) else S.indName(art)

// Erklaerung eines Indikators der Gesamtrichtung in ein bis zwei Saetzen; leer, wenn es keine gibt
private fun gesamtInfo(art: String): String = when {
    art == app.tryfolio.engine.Chartformationen.ART || art == "kerzen" || art == "kreuz" -> S.indErklaerung(if (art == "kreuz") "kreuz" else "kerzen").substringBefore("\n\n")
    else -> S.chartIndikatorInfo(art)
}

// Breite der Spalte fuer die Einordnung: laengstes der drei Woerter in dieser Sprache und Schrift, dazu Platz fuer das Dreieck.
@Composable
private fun tendenzBreite(style: TextStyle): androidx.compose.ui.unit.Dp {
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    val breit = listOf("POSITIV", "NEGATIV", "NEUTRAL").maxOf { messer.measure(S.indTendenz(it), style, softWrap = false).size.width }
    return with(dichte) { breit.toDp() + style.fontSize.toDp() * 1.6f }
}

// Einordnung eines Indikators: bei positiv und negativ steht das gezeichnete Richtungsdreieck vor dem Wort, sonst nur das Wort.
@Composable
internal fun TendenzText(tendenz: String, style: TextStyle) {
    val richtung = when (tendenz) { "POSITIV" -> 1.0; "NEGATIV" -> -1.0; else -> 0.0 }
    // Positiv gruen, negativ rot, neutral in der Textfarbe (0.84)
    ChangeValue(richtung, S.indTendenz(tendenz), style = style, colored = true, nullAusText = false)
}
