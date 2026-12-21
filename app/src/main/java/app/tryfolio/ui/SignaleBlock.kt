package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.engine.AnalystenAnzeige
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.InsiderTrend
import app.tryfolio.engine.Levermann
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.SignalUeberblick
import app.tryfolio.engine.SignalUeberblick.Lage
import app.tryfolio.engine.SignalUeberblick.Quelle
import app.tryfolio.engine.Widerspruch
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde7bTexte
import app.tryfolio.i18n.Runde12Texte
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.i18n.Widerspruch081Texte
import app.tryfolio.market.MarketApi

// Block „Einschätzungen im Überblick“ oben auf der Wertpapierseite einer Aktie (0.81): je Quelle eine Zeile mit Absender und Einstufung in
// einer Farbskala (gruen, gelb, rot). Die Zahlen kommen aus denselben Rechnungen wie die Abschnitte weiter unten
// (rememberModellStand, rememberLevermann, Waage im Merker, Insider der Marker-Zeile), hier wird nichts neu gerechnet.
// Ein Gesamturteil gibt es nicht: Gehen die Zeilen auseinander, steht nur der Satz, dass sie sich widersprechen. Ein Tipp
// auf eine Zeile fuehrt zu ihrem Abschnitt oder Blatt.
private fun sbText(key: String, vararg w: String): String = Verstaendnis081Texte.t(key, *w)

private fun wText(key: String, vararg w: String): String = Widerspruch081Texte.t(key, *w)

private val MIT_HINWEIS = setOf(Quelle.MODELLE, Quelle.INSIDER, Quelle.LEVERMANN)

internal class SignalDaten(
    val quelle: Quelle, val lage: Lage, val titel: String, val hint: String?, val pille: String, val onClick: () -> Unit,
)

// Saetze zu Erholung, Ausreisser, Verlustfirma und duenner Datenbasis, untereinander; null, wenn keiner zutrifft
private fun hinweisSaetze(h: Widerspruch.Hinweise): String? {
    fun r(key: String, vararg w: String) = Runde7bTexte.t(key, *w)
    val z = ArrayList<String>()
    when (h.zusatz) {
        Widerspruch.Zusatz.ERHOLUNG -> z.add(r("a.hinweis.erholung", h.jahr.toString()))
        Widerspruch.Zusatz.AUSREISSER -> z.add(r("a.hinweis.ausreisser", h.jahr.toString()))
        null -> {}
    }
    if (h.keineModelleVerlust) z.add(r("a.hinweis.ohneModelle"))
    val analysten = h.duennAnalysten?.let { if (it == 1) r("a.duenn.analyst1") else r("a.duenn.analysten", it.toString()) }
    val modelle = h.duennModelle?.let { r("a.duenn.modelle", it.toString()) }
    val teile = when {
        analysten != null && modelle != null -> r("a.duenn.und", analysten, modelle)
        else -> analysten ?: modelle
    }
    if (teile != null) z.add(r("a.hinweis.duenn", teile))
    return z.joinToString("\n").ifEmpty { null }
}

@Composable
private fun lageFarbe(lage: Lage): Color {
    val signal = LocalSignal.current
    return when (lage) {
        Lage.POSITIV -> signal.up
        Lage.GEMISCHT -> signal.warn
        Lage.NEGATIV -> signal.down
    }
}

@Composable
internal fun SignaleBlock(
    state: AppState, symbol: String, name: String, quote: Quote?, profile: MarketApi.Profile?, seite: SeitenWaehrung,
    merker: SeitenMerker, insider: InsiderTrend.Ergebnis?,
    // Tipp auf die Zeile der Modelle oder der Waage: zum Eintrag der Seite rollen (Schluessel des Eintrags)
    zuAbschnitt: (String) -> Unit,
    // false: vorab bekannt, dass es für den Wert keine Insiderquelle gibt; die Zeile fehlt dann von Anfang an
    insiderMoeglich: Boolean = true,
    // [0.90] false, solange der Netzstand der Insider aussteht (hoechstens INSIDER_FRIST_MS): Insider- und Waagenzeile bleiben Platzhalter, statt mit dem Zwischenstand zu springen
    insiderBereit: Boolean = true,
) {
    // Gerüst von Anfang an: Überschrift und Zeilen mit Beschriftung stehen sofort da, nur die Einstufungen kommen nach.
    // Quellen ohne Ergebnis werden erst nach der Ladefrist entfernt.
    val fertig = rememberFristAbgelaufen("signale" to symbol, 6_000L)
    val p = profile
    if (p == null) {
        if (!fertig) SignaleAnzeige(emptyList(), null, null, Quelle.values().filter { it != Quelle.INSIDER || insiderMoeglich })
        return
    }
    val modelle = rememberModellStand(state, symbol, quote, profile, seite, merker)
    // Levermann mit denselben Abschluessen und demselben Gewinnschnitt wie die Zeile unter „Bewertung und Kennzahlen“
    var jahre by gemerkt<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
    LaunchedEffect(symbol) { if (jahre == null) jahre = state.jahresabschluesse(symbol) }
    val schnitt = rememberGewinnSchnitt(state, symbol, quote, p, seite, jahre)
    val lev = rememberLevermann(state, symbol, quote, p, jahre, schnitt, merker)
    val waage = merker.zustand<BullBear.Waage?>(WAAGE_SCHLUESSEL) { null }.value
    val detail = merker.zustand<Detail?>("chancen/detail") { null }
    var levBlatt by remember(symbol) { mutableStateOf(false) }

    val zeilen = ArrayList<SignalDaten>()
    modelle?.let { m ->
        val gesamt = m.gesamt ?: return@let
        SignalUeberblick.modelle(gesamt.einordnung)?.let { lageRegel ->
            val lage = if (m.uneinheitlich) SignalUeberblick.Lage.GEMISCHT else lageRegel
            val e = gesamt.einordnung ?: return@let
            zeilen.add(
                SignalDaten(
                    Quelle.MODELLE, lage, wText("w.modelle"),
                    if (gesamt.anzahl < Widerspruch.MIN_MODELLE_URTEIL) Runde7bTexte.t("a.modelle.n.duenn", gesamt.anzahl.toString(), seite.preis(gesamt.median, m.lage.bericht))
                    else wText("w.modelle.n", gesamt.anzahl.toString(), seite.preis(gesamt.median, m.lage.bericht)) +
                        (if (m.vorlaeufig) PUNKT + bm090Text("vorlaeufig.kurz") else ""),
                    if (m.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("ein.uneinheitlich") else bmText("ein." + e.name), { zuAbschnitt("bewertung-modelle") },
                ),
            )
        }
    }
    val richtung = AnalystenAnzeige.richtung(p.recommendation)
    SignalUeberblick.analysten(richtung, p.analystCount)?.let { lage ->
        zeilen.add(
            SignalDaten(
                Quelle.ANALYSTEN, lage, wText("w.analysten"),
                if (p.analystCount == 1) wText("w.an.n1") else wText("w.an.n", p.analystCount.toString()),
                sbText(when (richtung) { 1 -> "sb.an.kaufen"; 0 -> "sb.an.halten"; else -> "sb.an.verkaufen" }),
            ) { detail.value = Detail.ANALYSTEN },
        )
    }
    lev?.let { l ->
        val ampel = Levermann.ampel(l)
        val lage = SignalUeberblick.levermann(ampel)
        // Nur die Kaufschwelle; die Punkte stehen im Levermann-Blatt
        val hint = l.kaufAb?.let { S.levKaufAbKurz(it) }.orEmpty()
        if (lage != null) {
            zeilen.add(
                SignalDaten(
                    Quelle.LEVERMANN, lage, sbText("sb.lev"), hint,
                    sbText(when (lage) { Lage.POSITIV -> "sb.lev.ja"; Lage.GEMISCHT -> "sb.lev.mittel"; Lage.NEGATIV -> "sb.lev.nein" }),
                ) { levBlatt = true },
            )
        } else if (l.bewertet > 0) {
            // Kein festes Urteil, weil Kriterien fehlen: die Zeile bleibt, mit dem Vermerk statt einer Einstufung
            zeilen.add(
                SignalDaten(
                    Quelle.LEVERMANN, Lage.GEMISCHT, sbText("sb.lev"), levUnvollstaendigText(l).orEmpty(),
                    app.tryfolio.i18n.Runde12Texte.t("lev.pille"),
                ) { levBlatt = true },
            )
        }
    }
    insider?.let { i ->
        val stufe = SignalUeberblick.insiderStufe(i.stufe, i.kaeufer + i.verkaeufer)
        zeilen.add(
            SignalDaten(
                Quelle.INSIDER, SignalUeberblick.insider(stufe), S.sgInsider, S.sgInsiderWert(i.kaeufer, i.verkaeufer),
                S.itStufe(stufe.ordinal).replaceFirstChar { it.uppercase() },
            ) { detail.value = Detail.INSIDER },
        )
    }
    waage?.let { w ->
        zeilen.add(
            SignalDaten(
                Quelle.WAAGE, SignalUeberblick.waage(w.stufe), sbText("sb.waage"), (if (w.duenn) app.tryfolio.i18n.Runde12Texte.t(if (w.anzahl == 1) "waage.duenn1" else "waage.duennN", w.anzahl.toString()) else ""),
                S.bbStufe(w.stufe.ordinal),
            ) { zuAbschnitt("chancen-waage") },
        )
    }

    val reihen = zeilen.map { SignalUeberblick.Zeile(it.quelle, it.lage) }
    val erwartet = Quelle.values().filter { q -> zeilen.none { it.quelle == q } && (q != Quelle.INSIDER || insiderMoeglich) && (q != Quelle.ANALYSTEN || p.analystCount > 0) }
    val waageBereit = merker.zustand<Boolean>(WAAGE_BEREIT_SCHLUESSEL) { false }.value
    // [0.90] Die Modelle zeigen sich erst mit dem stabilen Stand (Baender der Geschichte da oder Frist abgelaufen), sonst sprang die Zeile von 6 auf 10 Modelle
    val modelleStabil = rememberModelleStabil(merker, symbol)
    val wartetAufInsider = { q: Quelle -> (q == Quelle.INSIDER && !insiderBereit) || (q == Quelle.WAAGE && !(insiderBereit && waageBereit)) || (q == Quelle.MODELLE && !modelleStabil) }
    val offen = if (fertig && insiderBereit && modelleStabil) emptyList() else erwartet.filter { !fertig || wartetAufInsider(it) }
    // Nach der Ladefrist steht für jede erwartete Quelle ohne Ergebnis eine fertige Aussage statt des Platzhalters (Insider und Waage erst nach dem Netzstand)
    val keine = if (fertig && SignalUeberblick.zeigen(reihen)) erwartet.filter { !wartetAufInsider(it) } else emptyList()
    if (SignalUeberblick.zeigen(reihen) || offen.isNotEmpty()) {
        // Sondersituation des letzten Jahres: der Satz sagt, warum Kennzahlen, Modelle und Analysten auseinanderlaufen
        val sonder = remember(jahre) { jahre?.let { Widerspruch.sondersituation(it) } }
        // Erholung nach Verlust, Ausreisserjahr, Verlustfirma ohne Modelle, duenne Datenbasis: ein Satz nur dort, wo er etwas sagt
        val lesarten = remember(jahre) { jahre?.let { Widerspruch.lesarten(it) } }
        val modelleZahl = modelle?.gesamt?.anzahl
        val analystenZahl = if (reihen.any { it.quelle == Quelle.ANALYSTEN }) p.analystCount else 0
        val verlust = p.eps < 0 || (jahre?.lastOrNull()?.nettogewinn ?: 0.0) < 0
        val hinweise = Widerspruch.hinweise(sonder, lesarten, jahre, modelleZahl, analystenZahl, verlust)
        // [0.90] Modelle mit Wert, aber zu wenige fuer ein Urteil (unter vier): die Zeile sagt "Keine Einordnung" statt "Keine Daten"
        SignaleAnzeige(zeilen, sonder, hinweisSaetze(hinweise), offen, keine, modelleKeineEinordnung = modelle != null && modelle.gesamt == null)
    }
    if (levBlatt && lev != null) LevermannBlatt(name, lev, p.analystCount) { levBlatt = false }
}

// Darstellung des Blocks aus fertigen Zeilen: Ueberschrift, Sondersatz, Hinweissaetze, je Quelle eine Zeile und darunter
// „Keine Anlageberatung“. Getrennt vom Laden der Zahlen, damit die Bildtests sie ohne AppState mit festen Daten zeigen.
@Composable
internal fun SignaleAnzeige(
    zeilen: List<SignalDaten>, sonder: Widerspruch.Sonder?, hinweisSatz: String?, offen: List<Quelle> = emptyList(), keine: List<Quelle> = emptyList(),
    modelleKeineEinordnung: Boolean = false,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    run {
        SectionHeader(sbText("sb.titel"))
        // Feste Reihenfolge der Quellen: eine noch ladende Zeile steht mit Beschriftung und Platzhalter an ihrem Platz. Entfällt sie
        // nach der Ladefrist, schrumpft sie sanft, statt die Zeilen darunter springen zu lassen.
        val daten = zeilen.associateBy { it.quelle }
        var davor = false
        Quelle.values().forEach { quelle ->
            val z = daten[quelle]
            val trenner = davor
            if (z != null || quelle in offen || quelle in keine) davor = true
            @Composable
            fun zeile() {
                if (trenner) Trennlinie()
                // Der Titel steht in einer Zeile; passt er nicht neben die Einstufung, steht diese darunter (nie ein Wort mitten getrennt)
                val hinweis = if (z == null) null else z.hint?.takeIf { it.isNotBlank() && quelle in MIT_HINWEIS }
                val leer = z == null && quelle in keine && quelle !in offen
                val platzhalterZusatz = z == null && !leer && quelle in MIT_HINWEIS
                TitelMitPille(
                    Modifier.fillMaxWidth().then(if (z != null) Modifier.zeilenKlick(onClick = z.onClick) else Modifier).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                    titelEinzeilig = true, mitte = true, hatZusatz = hinweis != null || platzhalterZusatz,
                    titel = { Text(z?.titel ?: platzhalterTitel(quelle), style = MaterialTheme.typography.titleSmall) },
                    zusatz = {
                        if (hinweis != null) PunktText(hinweis, style = MaterialTheme.typography.bodySmall, color = grau)
                        else if (platzhalterZusatz) Text("–", style = MaterialTheme.typography.bodySmall, color = grau)
                    },
                    pille = { if (z != null) EinstufungsPille(z.pille, lageFarbe(z.lage)) else if (leer) EinstufungsPille(sbText(if (quelle == Quelle.MODELLE && modelleKeineEinordnung) "sb.keineEinordnung" else "sb.keineDaten"), grau) else PlatzhalterPille(platzhalterPille(quelle)) },
                )
            }
            if (z != null) Column { zeile() }
            else androidx.compose.animation.AnimatedVisibility(
                visible = quelle in offen || quelle in keine,
                exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(250)) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250)),
            ) { Column { zeile() } }
        }
        // Sondersatz und Hinweise hängen von später geladenen Abschlüssen ab: sie stehen unter den Zeilen und verschieben sie nicht
        sonder?.let { s ->
            StichpunktText(
                Widerspruch081Texte.sondersatz(I18n.lang == Lang.DE, s, Fmt.pct(s.unterMedian * 100.0, 0)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
            )
        }
        hinweisSatz?.let { satz ->
            Text(
                satz, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
            )
        }
        // Die Einstufungen sind Urteile: der Hinweis steht als eigene Zeile unter der letzten Einstufung
        Text(
            sbText("sb.keine"), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 8.dp),
        )
    }
}

private fun platzhalterTitel(q: Quelle): String = when (q) {
    Quelle.MODELLE -> wText("w.modelle")
    Quelle.ANALYSTEN -> wText("w.analysten")
    Quelle.LEVERMANN -> sbText("sb.lev")
    Quelle.INSIDER -> S.sgInsider
    Quelle.WAAGE -> sbText("sb.waage")
}

// Grauer Chip in der Breite einer mittellangen Einstufung: die Zeile hat vor und nach dem Laden dieselbe Höhe
@Composable
private fun PlatzhalterPille(text: String) {
    // Die Pille selbst ist unsichtbar (gleiche Maße wie die echte), der graue Grund zeigt den Platz
    Box(
        Modifier.clearAndSetSemantics { }
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f)),
    ) { EinstufungsPille(text, Color.Transparent) }
}


private fun platzhalterPille(q: Quelle): String {
    val kandidaten: List<String> = runCatching {
        when (q) {
            Quelle.MODELLE -> app.tryfolio.engine.Bewertungsmodelle.Einordnung.values().map { bmText("ein." + it.name) }
            Quelle.ANALYSTEN -> listOf("sb.an.kaufen", "sb.an.halten", "sb.an.verkaufen").map { sbText(it) }
            Quelle.LEVERMANN -> listOf("sb.lev.ja", "sb.lev.mittel", "sb.lev.nein").map { sbText(it) } + Runde12Texte.t("lev.pille")
            Quelle.INSIDER -> (0..6).mapNotNull { runCatching { S.itStufe(it) }.getOrNull() }
            Quelle.WAAGE -> (0..6).mapNotNull { runCatching { S.bbStufe(it) }.getOrNull() }
        }
    }.getOrDefault(emptyList())
    return kandidaten.sortedBy { it.length }.let { it.getOrNull(it.size / 2) } ?: "–"
}
