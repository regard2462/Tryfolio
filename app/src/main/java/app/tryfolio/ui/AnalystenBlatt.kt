package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import app.tryfolio.engine.AnalystenKarteText
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AnalystenDaten
import app.tryfolio.AppState
import app.tryfolio.analystenDaten
import app.tryfolio.hausGegenlauf
import app.tryfolio.hausGegenlaufGemerkt
import app.tryfolio.data.Quote
import app.tryfolio.engine.AnalystenHalter
import app.tryfolio.engine.Analystenbilanz
import app.tryfolio.engine.Haeuserliste
import app.tryfolio.engine.KurszielLage
import app.tryfolio.market.Halter
import app.tryfolio.engine.AnalystenAnzeige
import app.tryfolio.i18n.Korrektur081Texte
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import kotlin.math.abs

// Analysten auf der Wertpapierseite (5.92): oben unter „Chancen und Risiken“ die Empfehlung mit Kursziel, ein Tipp
// oeffnet das Blatt mit Verteilung, einzelnen Haeusern, ihrer Trefferbilanz und der bereinigten Einschaetzung.

// Karte mit Empfehlung, Zahl der Einschaetzungen und Kursziel. Das Kursziel steht in der Waehrung der Seite (wie Kurs und
// Bewertungsmodelle), die Originalwaehrung zeigt das Blatt. Ein Tipp auf die Karte oeffnet das Blatt.
@Composable
internal fun AnalystenKarte(p: MarketApi.Profile, quote: Quote?, seite: SeitenWaehrung, onClick: () -> Unit) {
    val zielWaehrung = quote?.nativeCurrency ?: ""
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick).padding(16.dp),
    ) {
        Text(S.analysts, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        // Unter drei Einschaetzungen keine „klare“ Empfehlung: die Stufe wird einfach genannt
        val stufeRichtung = AnalystenAnzeige.richtung(p.recommendation)
        val wenige = AnalystenAnzeige.form(p.analystCount) == AnalystenAnzeige.Form.WENIGE && stufeRichtung != null
        Text(
            if (wenige) Korrektur081Texte.t(when (stufeRichtung) { 1 -> "an.kaufen"; 0 -> "an.halten"; else -> "an.verkaufen" })
            else S.recommendation(p.recommendation),
            style = MaterialTheme.typography.titleMedium,
            lineHeight = 26.sp,
        )
        // Zeile 2: Zahl der Einschaetzungen und Kursziel, normal und grau; passt sie nicht, bricht sie an der Trennstelle um
        // Zahl und kurze Einheit (Prozent, Waehrung) bleiben zusammen (geschuetzte Leerzeichen); Woerter duerfen umbrechen
        val zahl = if (p.analystCount > 0) Runde2Texte.t(if (p.analystCount == 1) "an.zahl1" else "an.zahl", p.analystCount.toString()) else null
        val zielText = if (p.targetPrice > 0) AnalystenKarteText.zusammenhalten(Runde2Texte.t("an.zielkurz", seite.preis(p.targetPrice, zielWaehrung))) else null
        val teile = listOfNotNull(zahl, zielText)
        if (teile.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            PunktGetrennt(teile, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal), MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val nativePrice = quote?.nativePrice ?: 0.0
        if (p.targetPrice > 0 && nativePrice > 0) {
            Spacer(Modifier.height(4.dp))
            // Immer dieselbe Basis wie im Vergleich und im Bericht: Abstand des Ziels zum Kurs, beide in der Handelswaehrung,
            // in Prozent des Kurses
            val potential = AnalystenKarteText.abstandProzent(p.targetPrice, nativePrice)
            val richtung = if (abs(potential) < 0.05) 0 else if (potential > 0) 1 else -1
            AbstandZeile(if (richtung == 0) 0.0 else potential, AnalystenKarteText.zusammenhalten(S.toTargetLage(Fmt.pct(abs(potential), 1), richtung)))
        }
        // Datenanbieter, Zahl der Analysten und Stand stehen im Analystenblatt, nicht noch einmal auf der Karte
    }
}

// Abstand zum Kursziel: Dreieck und Text wie ChangeValue, der Text darf aber umbrechen („bis zum Kursziel“ in die naechste Zeile),
// statt abgeschnitten zu werden. Die Zahl mit Einheit bleibt zusammen.
@Composable
private fun AbstandZeile(change: Double, text: String) {
    val tint = LocalSignal.current.forChange(change)
    val zeile = 20.sp
    val zeileDp = with(androidx.compose.ui.platform.LocalDensity.current) { zeile.toDp() }
    Row(verticalAlignment = Alignment.Top) {
        if (change != 0.0) {
            Box(Modifier.height(zeileDp), contentAlignment = Alignment.Center) { DirectionTriangle(change, width = 9.dp, color = tint) }
            Spacer(Modifier.width(5.4.dp))
        }
        Text(text, style = MaterialTheme.typography.titleSmall, color = tint, lineHeight = zeile)
    }
}

// Teile einer Zeile mit „·“ dazwischen. Passt die Zeile nicht, steht jeder Teil ganz in einer eigenen Zeile und das „·“ entfaellt,
// damit weder ein Wert zerrissen wird noch ein „·“ am Zeilenende oder -anfang steht.
@Composable
private fun PunktGetrennt(teile: List<String>, style: androidx.compose.ui.text.TextStyle, color: Color) {
    if (teile.size < 2) { Text(teile.first(), style = style, color = color, lineHeight = 26.sp); return }
    Layout(content = {
        Text(teile[0], style = style, color = color, lineHeight = 26.sp)
        Text(" ", style = style, color = color, lineHeight = 26.sp)
        Text(teile[1], style = style, color = color, lineHeight = 26.sp)
    }) { m, c ->
        val breite = c.maxWidth
        val luecke = 6.dp.roundToPx()
        val lose = Constraints(maxWidth = breite)
        val a = m[0].measure(lose)
        val punkt = m[1].measure(Constraints())
        val b = m[2].measure(lose)
        if (a.width + punkt.width + b.width + 2 * luecke <= breite) {
            layout(breite, maxOf(a.height, b.height)) {
                a.placeRelative(0, 0)
                punkt.placeRelative(a.width + luecke, 0)
                b.placeRelative(a.width + 2 * luecke + punkt.width, 0)
            }
        } else {
            layout(breite, a.height + b.height) {
                a.placeRelative(0, 0)
                b.placeRelative(0, a.height)
            }
        }
    }
}

// Zeile mit Datenanbieter, Zahl und Stand zu Analystenwerten Dritter.
private fun analystenQuelle(anzahl: Int, haeuser: Boolean, stand: Long): String =
    app.tryfolio.engine.AnalystenNennung.zeile(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, anzahl, haeuser, stand) { Fmt.date(it) }

// Farben der fuenf Stufen von stark kaufen (+2) bis stark verkaufen (-2).
@Composable
private fun stufenFarbe(s: Int): Color {
    val signal = LocalSignal.current
    return when (s) {
        // Klarere Farben: kraeftiges Gruen und helleres Gruen, Halten in Gelb (nicht Grau), helleres Rot und kraeftiges Rot
        2 -> signal.up
        1 -> androidx.compose.ui.graphics.lerp(signal.up, Color.White, 0.4f)
        0 -> signal.warn
        -1 -> androidx.compose.ui.graphics.lerp(signal.down, Color.White, 0.4f)
        else -> signal.down
    }
}

// Blatt mit allen Einzelheiten zu den Analysten.
@Composable
internal fun AnalystenBlatt(
    state: AppState, symbol: String, name: String, profile: MarketApi.Profile?, seite: SeitenWaehrung,
    // Routen fuer den Uebungsvorschlag unter „Im Preis?“ (5.92), ohne keiner
    oeffnen: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var daten by remember(symbol) { mutableStateOf<AnalystenDaten?>(null) }
    var geladen by remember(symbol) { mutableStateOf(false) }
    LaunchedEffect(symbol) { daten = runCatching { state.analystenDaten(symbol, profile?.country) }.getOrNull(); geladen = true }
    // Groesste Halter und Kurs am Meldestichtag (5.94): halten die Haeuser die Aktie selbst?
    var halter by remember(symbol) { mutableStateOf<Halter.Daten?>(null) }
    var seitStichtag by remember(symbol) { mutableStateOf<Map<Long, Double>>(emptyMap()) }
    LaunchedEffect(symbol) {
        val h = state.halterFor(symbol) ?: return@LaunchedEffect
        halter = h
        val kurse = state.dailyCloses(symbol)
        val jetzt = kurse.lastOrNull()?.close ?: return@LaunchedEffect
        seitStichtag = h.halter.map { it.stichtag }.distinct().mapNotNull { t ->
            app.tryfolio.engine.PortfolioTools.closeAt(kurse, t)?.takeIf { it > 0 }?.let { t to (jetzt / it - 1) * 100 }
        }.toMap()
    }
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val rangliste = haeuserliste().second
    // [0.88] Haeuser, die gegen ihre eigene Empfehlung gehandelt haben (13F): eine Zeile unter dem Haus
    var gegenlauf by remember(symbol) { mutableStateOf(hausGegenlaufGemerkt(symbol)) }
    LaunchedEffect(symbol) { gegenlauf = runCatching { state.hausGegenlauf(symbol, profile?.country) }.getOrDefault(gegenlauf) }
    DetailBlatt(S.analysts, name, onDismiss) {
        val d = daten
        if (d == null) {
            RevisionenAbschnitt(profile)
            ToolNote(if (geladen) S.anKeineDaten else S.anLaedt)
            return@DetailBlatt
        }
        val zielWaehrung = quotes[d.quelle]?.nativeCurrency ?: quotes[symbol]?.nativeCurrency.orEmpty()
        d.verlauf.verteilung.firstOrNull { it.periode == "0m" }?.takeIf { it.summe > 0 }?.let { v ->
            SectionHeader(S.anVerteilung)
            Verteilungsbalken(v)
            PunktText(analystenQuelle(v.summe, false, d.stand), Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            val vorher = d.verlauf.verteilung.firstOrNull { it.periode == "-3m" }?.mittel
            val jetzt = v.mittel
            if (vorher != null && jetzt != null) {
                Text(
                    S.anVergleich(jetzt - vorher), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
        }
        // Spanne der Kursziele: tiefstes, Median und hoechstes Ziel gegen den Kurs, dazu Hoch- und Abstufungen
        val kursNativ = quotes[symbol]?.nativePrice ?: 0.0
        val zWaehrung = quotes[symbol]?.nativeCurrency.orEmpty()
        val spanne = profile?.let { KurszielLage.lage(kursNativ, it.targetLow, it.targetHigh, it.mehr.kurszielMedian.takeIf { m -> m > 0 } ?: it.targetPrice.takeIf { m -> m > 0 }) }
        // Zuerst die Zahl der Signale-Zeile (30 Tage), darunter die laengere Sicht (90 Tage), beide mit derselben Zaehlung
        val jetzt = System.currentTimeMillis()
        val kurz = app.tryfolio.engine.Signale.stufungen(d.verlauf.urteile, jetzt)
        val lang = app.tryfolio.engine.Signale.stufungen(d.verlauf.urteile, jetzt, 90)?.takeIf { it != kurz }
        if (spanne != null || kurz != null || lang != null) SectionHeader(S.vbKursziele)
        if (spanne != null) {
            KurszielSpanne(
                spanne, seite.preis(spanne.tief, zWaehrung), spanne.median?.let { seite.preis(it, zWaehrung) },
                seite.preis(spanne.hoch, zWaehrung), seite.preis(spanne.kurs, zWaehrung),
            )
            PunktText(analystenQuelle(profile?.analystCount ?: 0, false, profile?.analystenStand ?: 0L), Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        listOfNotNull(kurz?.let { app.tryfolio.engine.Signale.STUFUNG_TAGE to it }, lang?.let { 90 to it }).forEach { (tage, st) ->
            Text(
                S.vbStufen(tage, st.hoch, st.ab), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        // [0812] Mittleres Kursziel der Haeuser heute und vor 3, 6 und 12 Monaten (Haeuser mit Schreibvarianten zusammengefasst)
        KurszielVerlaufZeilen(remember(d) { app.tryfolio.engine.KurszielVerlauf.staende(d.verlauf.urteile, java.time.LocalDate.now()) }) { seite.preis(it, zWaehrung) }
        // [0912] Mittleres Kursziel von vor etwa einem Monat aus der lokalen Ablage (wächst mit der Nutzung)
        // Dasselbe Mittel wie die Zeile "heute" darueber (Haeuser), ohne Urteile das mittlere Ziel von Yahoo
        val hausMittel = remember(d) { app.tryfolio.engine.KurszielVerlauf.staende(d.verlauf.urteile, java.time.LocalDate.now()).firstOrNull { it.monateZurueck == 0 }?.mittel }
        versionsRueck(state, if (hausMittel != null) "kzh:$symbol" else "kz:$symbol", hausMittel ?: profile?.targetPrice?.takeIf { it > 0 }) { seite.preis(it, zWaehrung) }?.let { r ->
            VersionsText(app.tryfolio.i18n.Versionen0912Texte.t("kursziel", app.tryfolio.i18n.Versionen0912Texte.vor(r.tage, r.text)))
        }
        // [0.83] Schaetzungsrevisionen (kommen aus dem Profil, auch ohne Urteile der Haeuser)
        RevisionenAbschnitt(profile)
        // Im Preis? (5.92): Lauf seit der juengsten Hoch- oder Abstufung
        AnalystenImPreis(state, d, profile?.country, oeffnen)
        val b = d.bilanz
        if (b == null) {
            if (d.verlauf.urteile.isEmpty()) ToolNote(S.anNurUs)
            return@DetailBlatt
        }
        // Bereinigte Einschaetzung: Haeuser nach Trefferquote, Alter und Herde gewichtet
        SectionHeader(S.anBereinigt)
        // Alle Haeuser gegen gewichtet in zwei Spalten, die Werte stehen je Zeile in festen Spalten
        val roh = b.roh
        val ber = b.bereinigt
        if (roh != null || ber != null) {
            // Kaufen gruen, Halten gelb, Verkaufen rot (0.84)
            val zeilen = buildList {
                add(Triple(S.anStufeZeile, listOf(roh, ber).map { w -> if (w == null) "–" else S.anStufe(Analystenbilanz.stufeAus(w)) },
                    listOf(roh, ber).map { w -> w?.let { stufenFarbe(Analystenbilanz.stufeAus(it)) } }))
                add(Triple(S.anMittelwert, listOf(roh, ber).map { w -> if (w == null) "–" else Fmt.num(w, 1) }, emptyList<Color?>()))
                if (b.zielRoh != null && b.zielBereinigt != null) {
                    add(Triple(S.anZiel, listOf(seite.preis(b.zielRoh, zielWaehrung), seite.preis(b.zielBereinigt, zielWaehrung)), emptyList<Color?>()))
                }
            }
            SpaltenTabelle(listOf(S.anAlleHaeuser(b.aktive), S.anSpalteGewichtet), zeilen)
            PunktText(analystenQuelle(b.aktive, true, d.stand), Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            // Die Aktienseite nennt das Mittel aller Schaetzungen, diese Tabelle das der letzten Urteile der Haeuser
            if (b.zielRoh != null && b.zielZahl > 0) {
                val seiteZiel = profile?.takeIf { it.targetPrice > 0 && it.analystCount > 0 }
                Text(
                    if (seiteZiel != null) Runde2Texte.t(
                        "an.zielQuelle", seite.preis(seiteZiel.targetPrice, zielWaehrung), seiteZiel.analystCount.toString(), b.zielZahl.toString(),
                    ) else Runde2Texte.t("an.zielHaeuser", b.zielZahl.toString()),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }
        b.gesamt.getOrNull(b.horizont)?.let { (t, n) ->
            val signal = LocalSignal.current
            val quoten = b.gesamt.map { (tt, nn) -> if (nn > 0) tt * 100.0 / nn else null }
            SpaltenTabelle(
                listOf(S.rangeLabel(app.tryfolio.data.Range.M3), S.rangeLabel(app.tryfolio.data.Range.M6), S.rangeLabel(app.tryfolio.data.Range.Y1)),
                listOf(Triple(S.anTrefferZeile, quoten.map { q -> if (q == null) "–" else Fmt.pct(q, 0) }, quoten.map { q -> if (q == null) null else if (q >= 55) signal.up else if (q <= 45) signal.down else null })),
                spalte = 64.dp, zentriert = true,
            )
            Text(
                S.anTrefferSatz(Fmt.pct(t * 100.0 / n, 0), n, Analystenbilanz.HORIZONTE[b.horizont] / 21, d.indexName, b.wenigAussagekraft),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        HinweisInfo(S.anHinweis(Fmt.pct(b.herdenAnteil * 100, 0)))

        // Haeuser: aktuelle Haltung, Kursziel und Trefferbilanz
        SectionHeader(S.anHaeuser)
        var alle by remember(symbol) { mutableStateOf(false) }
        val liste = if (alle) b.haeuser else b.haeuser.take(12)
        val bestaende = halter?.halter.orEmpty()
        // [0812] Urteile je Haus (Schreibvarianten zusammengefasst), ein Tipp auf das Haus zeigt die fruehren
        val nachHaus = remember(d) { app.tryfolio.engine.KurszielVerlauf.nachHaus(d.verlauf.urteile).associate { app.tryfolio.engine.KurszielVerlauf.hausSchluessel(it.first) to it.second } }
        liste.forEachIndexed { zi, h ->
            val e = AnalystenHalter.passend(h.name, bestaende)
            MitTrenner(zi > 0) { HausZeile(h, seite, zielWaehrung, e?.let { it to seitStichtag[it.stichtag] }, rangliste?.finden(h.name), gegenlauf.firstOrNull { f -> app.tryfolio.engine.HausListe.gleich(h.name, f.haus) }, nachHaus[app.tryfolio.engine.KurszielVerlauf.hausSchluessel(h.name)].orEmpty()) }
        }
        if (b.haeuser.size > 12) {
            Text(
                if (alle) S.less else S.bbAlle(b.haeuser.size), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
                modifier = Modifier.textKlick(20.dp) { alle = !alle }.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
        if (bestaende.isNotEmpty()) {
            val treffer = b.haeuser.count { AnalystenHalter.passend(it.name, bestaende) != null }
            if (treffer > 0) HinweisInfo(S.anHalterHinweis) else ToolNote(S.anHalterKeiner(bestaende.size))
        }
        rangliste?.let { HaeuserRanglisteAbschnitt(it) }
        OffenlegungZeile(0L)
    }
}

// Kleine Tabelle: Kopf mit je einer Spalte, davor die Bezeichnung der Zeile. Werte stehen einzeilig rechts in festen
// Spalten, die Bezeichnung bricht um. Die optionalen Farben gehoeren je Zeile zu den Werten.
@Composable
private fun SpaltenTabelle(kopf: List<String>, zeilen: List<Triple<String, List<String>, List<Color?>>>, spalte: androidx.compose.ui.unit.Dp = 112.dp, zentriert: Boolean = false) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Zentriert (Trefferquote): Kopf und Wert stehen mittig uebereinander (0.84)
    val ausrichtung = if (zentriert) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.End
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Spacer(Modifier.weight(1f))
            kopf.forEach { k ->
                Text(k, style = MaterialTheme.typography.bodySmall, color = grau, textAlign = ausrichtung, modifier = Modifier.width(spalte))
            }
        }
        zeilen.forEach { (name, werte, farben) ->
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                Text(name, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.weight(1f))
                werte.forEachIndexed { i, w ->
                    Text(
                        w, style = MaterialTheme.typography.bodyMedium, color = farben.getOrNull(i) ?: MaterialTheme.colorScheme.onSurface,
                        textAlign = ausrichtung, maxLines = 1, softWrap = false, modifier = Modifier.width(spalte),
                    )
                }
            }
        }
    }
}

// Verteilung als ein Balken aus fuenf Teilen, darunter die Zahlen je Stufe.
@Composable
private fun Verteilungsbalken(v: Analystenbilanz.Verteilung) {
    val teile = listOf(2 to v.starkKaufen, 1 to v.kaufen, 0 to v.halten, -1 to v.verkaufen, -2 to v.starkVerkaufen)
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).height(10.dp).clip(RoundedCornerShape(5.dp))) {
        teile.filter { it.second > 0 }.forEach { (s, n) -> Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(stufenFarbe(s))) }
    }
    teile.forEach { (s, n) ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(stufenFarbe(s)))
            Spacer(Modifier.width(8.dp))
            Text(S.anStufe(s), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(n.toString(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
        }
    }
}

// Ein Haus: Name, aktuelle Einstufung, Datum mit Hoch- oder Abstufung und Kursziel, Trefferbilanz.
@Composable
private fun HausZeile(h: Analystenbilanz.Haus, seite: SeitenWaehrung, zielWaehrung: String, halt: Pair<Halter.Eintrag, Double?>? = null, rang: Haeuserliste.Haus? = null, fall: app.tryfolio.engine.HausGegenlauf.Fall? = null, frueher: List<Analystenbilanz.Urteil> = emptyList()) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val u = h.letztes
    var frueherOffen by remember(h.name) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().then(if (frueher.size > 1) Modifier.clickable { frueherOffen = !frueherOffen } else Modifier).padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(h.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            val s = h.stufe ?: Analystenbilanz.stufe(u.nach)
            Text(
                s?.let { S.anStufe(it) } ?: u.nach.ifBlank { "–" }, style = MaterialTheme.typography.titleSmall,
                color = if (h.stufe == null) grau else s?.let { stufenFarbe(it) } ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 1, softWrap = false,
            )
        }
        // Hoch- oder Abstufung beim letzten Urteil in Worten.
        val zeile = buildList {
            add(Fmt.date(u.zeit))
            when (u.aktion) {
                "up" -> add(S.anHochgestuft)
                "down" -> add(S.anAbgestuft)
            }
            if (u.ziel > 0) add(S.anKursziel(seite.preis(u.ziel, zielWaehrung)))
            if (h.stufe == null) add(S.anVeraltet)
        }.joinToString("  ")
        PunktText(zeile, color = grau)
        // Trefferanteil des Hauses ueber alle Aktien der Rangliste
        rang?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(S.hrHausLabel, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                val signal = LocalSignal.current
                Text(
                    Fmt.pct(it.quote * 100, 0), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false,
                    color = if (it.quote >= 0.55) signal.up else if (it.quote <= 0.45) signal.down else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.width(8.dp))
                Text(S.hrUrteile(Fmt.num(it.urteile.toDouble(), 0)), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
            }
        }
        PunktText(
            if (h.bewertet < Analystenbilanz.MIN_URTEILE) S.anZuWenige(h.bewertet)
            else S.anTreffer(h.treffer.map { (t, n) -> if (n > 0) "$t/$n" else "–" }, Fmt.pct(h.geschrumpft * 100, 0)),
            color = grau,
        )
        if (h.widerspruch) Text(S.anWiderspruch, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn)
        // [0.88] Das Haus hat im selben oder folgenden Quartal gegen seine Empfehlung gehandelt (13F)
        fall?.let { f ->
            Text(
                app.tryfolio.i18n.Gegenlauf0712Texte.t(
                    when { f.kauft && f.ausgestiegen -> "zeile.aus"; f.kauft -> "zeile.minus"; f.prozent == null -> "zeile.neu"; else -> "zeile.plus" },
                    app.tryfolio.engine.HausGegenlauf.quartalName(f.stichtag).orEmpty(), f.prozent?.let { Fmt.pct(kotlin.math.abs(it), 0) }.orEmpty(),
                ),
                style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
            )
        }
        // [0812] Fruehere Urteile des Hauses (neueste zuerst, ohne das letzte)
        if (frueherOffen) {
            Text(app.tryfolio.i18n.MarktDaten0812Texte.t("haus.frueher"), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(top = 6.dp))
            frueher.drop(1).take(6).forEach { f ->
                PunktText(listOfNotNull(Fmt.date(f.zeit), Analystenbilanz.stufe(f.nach)?.let { S.anStufe(it) } ?: f.nach.ifBlank { null }, if (f.ziel > 0) S.anKursziel(seite.preis(f.ziel, zielWaehrung)) else null).joinToString("  "), color = grau)
            }
        }
        // Eigener Bestand des Hauses laut letzter Meldung, mit Kursaenderung seit dem Stichtag (5.94)
        halt?.let { (e, seit) ->
            Text(
                S.anHaelt(Fmt.pct(e.anteil, 2), "", Fmt.date(e.stichtag), seit?.let { Fmt.signedPct(it, 0) }),
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    seit == null -> grau
                    seit >= 0 -> LocalSignal.current.up
                    else -> LocalSignal.current.down
                },
            )
        }
    }
}
