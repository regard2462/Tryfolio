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

// Block „Einschätzungen im Überblick“ at the top of a stock's security page (0.81): per source one row with sender and rating on
// a color scale (green, yellow, red). The numbers come from the same computations as the sections further down
// (rememberModelState, rememberLevermann, Waage in the Merker, Insider of the marker row), nothing is recomputed here.
// There is no overall verdict: if the rows diverge, there is only the sentence that they contradict each other. A tap
// on a row leads to its section or sheet.
private fun sbText(key: String, vararg w: String): String = Verstaendnis081Texte.t(key, *w)

private fun wText(key: String, vararg w: String): String = Widerspruch081Texte.t(key, *w)

private val MIT_HINWEIS = setOf(Quelle.MODELLE, Quelle.INSIDER, Quelle.LEVERMANN)

internal class SignalDaten(
    val quelle: Quelle, val lage: Lage, val titel: String, val hint: String?, val pille: String, val onClick: () -> Unit,
)

// Sentences on recovery, outlier, loss-making company and thin data basis, one below another; null if none applies
private fun noteSentences(h: Widerspruch.Hinweise): String? {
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
private fun situationColor(lage: Lage): Color {
    val signal = LocalSignal.current
    return when (lage) {
        Lage.POSITIV -> signal.up
        Lage.GEMISCHT -> signal.warn
        Lage.NEGATIV -> signal.down
    }
}

@Composable
internal fun SignalsBlock(
    state: AppState, symbol: String, name: String, quote: Quote?, profile: MarketApi.Profile?, seite: SeitenWaehrung,
    merker: SeitenMerker, insider: InsiderTrend.Ergebnis?,
    // Tap on the models' or the balance's (Waage) row: scroll to the page's entry (key of the entry)
    zuAbschnitt: (String) -> Unit,
    // false: known in advance that there is no insider source for the security; the row is then missing from the start
    insiderMoeglich: Boolean = true,
    // [0.90] false as long as the insiders' network data is pending (at most INSIDER_FRIST_MS): insider and balance rows stay placeholders instead of jumping with the interim state
    insiderBereit: Boolean = true,
) {
    // Scaffold from the start: heading and labelled rows are there immediately, only the ratings arrive later.
    // Sources without a result are removed only after the load deadline.
    val fertig = rememberDeadlineExpired("signale" to symbol, 6_000L)
    val p = profile
    if (p == null) {
        if (!fertig) SignalsDisplay(emptyList(), null, null, Quelle.values().filter { it != Quelle.INSIDER || insiderMoeglich })
        return
    }
    val modelle = rememberModelState(state, symbol, quote, profile, seite, merker)
    // Levermann with the same financial statements and the same earnings average as the row under „Bewertung und Kennzahlen“
    var jahre by remembered<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
    LaunchedEffect(symbol) { if (jahre == null) jahre = state.annualStatements(symbol) }
    val schnitt = rememberAverageEarnings(state, symbol, quote, p, seite, jahre)
    val lev = rememberLevermann(state, symbol, quote, p, jahre, schnitt, merker)
    val waage = merker.zustand<BullBear.Waage?>(WAAGE_SCHLUESSEL) { null }.value
    val detail = merker.zustand<Detail?>("chancen/detail") { null }
    var levBlatt by remember(symbol) { mutableStateOf(false) }

    val zeilen = ArrayList<SignalDaten>()
    modelle?.let { m ->
        val gesamt = m.gesamt ?: return@let
        SignalUeberblick.modelsOf(gesamt.einordnung)?.let { lageRegel ->
            val lage = if (m.uneinheitlich) SignalUeberblick.Lage.GEMISCHT else lageRegel
            val e = gesamt.einordnung ?: return@let
            zeilen.add(
                SignalDaten(
                    Quelle.MODELLE, lage, wText("w.modelle"),
                    if (gesamt.anzahl < Widerspruch.MIN_MODELLE_URTEIL) Runde7bTexte.t("a.modelle.n.duenn", gesamt.anzahl.toString(), seite.priceFor(gesamt.median, m.lage.bericht))
                    else wText("w.modelle.n", gesamt.anzahl.toString(), seite.priceFor(gesamt.median, m.lage.bericht)) +
                        (if (m.vorlaeufig) PUNKT + bm090Text("vorlaeufig.kurz") else ""),
                    if (m.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("ein.uneinheitlich") else bmText("ein." + e.name), { zuAbschnitt("bewertung-modelle") },
                ),
            )
        }
    }
    val richtung = AnalystenAnzeige.directionOf(p.recommendation)
    SignalUeberblick.analystSituation(richtung, p.analystCount)?.let { lage ->
        zeilen.add(
            SignalDaten(
                Quelle.ANALYSTEN, lage, wText("w.analysten"),
                if (p.analystCount == 1) wText("w.an.n1") else wText("w.an.n", p.analystCount.toString()),
                sbText(when (richtung) { 1 -> "sb.an.kaufen"; 0 -> "sb.an.halten"; else -> "sb.an.verkaufen" }),
            ) { detail.value = Detail.ANALYSTEN },
        )
    }
    lev?.let { l ->
        val ampel = Levermann.trafficLightOf(l)
        val lage = SignalUeberblick.levermannSituation(ampel)
        // Only the buy threshold; the points are in the Levermann sheet
        val hint = l.kaufAb?.let { S.levBuyFromShort(it) }.orEmpty()
        if (lage != null) {
            zeilen.add(
                SignalDaten(
                    Quelle.LEVERMANN, lage, sbText("sb.lev"), hint,
                    sbText(when (lage) { Lage.POSITIV -> "sb.lev.ja"; Lage.GEMISCHT -> "sb.lev.mittel"; Lage.NEGATIV -> "sb.lev.nein" }),
                ) { levBlatt = true },
            )
        } else if (l.bewertet > 0) {
            // No fixed verdict because criteria are missing: the row stays, with the note instead of a rating
            zeilen.add(
                SignalDaten(
                    Quelle.LEVERMANN, Lage.GEMISCHT, sbText("sb.lev"), levermannIncompleteText(l).orEmpty(),
                    app.tryfolio.i18n.Runde12Texte.t("lev.pille"),
                ) { levBlatt = true },
            )
        }
    }
    insider?.let { i ->
        val stufe = SignalUeberblick.insiderLevel(i.stufe, i.kaeufer + i.verkaeufer)
        zeilen.add(
            SignalDaten(
                Quelle.INSIDER, SignalUeberblick.insider(stufe), S.sgInsider, S.sgInsiderValue(i.kaeufer, i.verkaeufer),
                S.itLevel(stufe.ordinal).replaceFirstChar { it.uppercase() },
            ) { detail.value = Detail.INSIDER },
        )
    }
    waage?.let { w ->
        zeilen.add(
            SignalDaten(
                Quelle.WAAGE, SignalUeberblick.balanceScale(w.stufe), sbText("sb.waage"), (if (w.duenn) app.tryfolio.i18n.Runde12Texte.t(if (w.anzahl == 1) "waage.duenn1" else "waage.duennN", w.anzahl.toString()) else ""),
                S.bbLevel(w.stufe.ordinal),
            ) { zuAbschnitt("chancen-waage") },
        )
    }

    val reihen = zeilen.map { SignalUeberblick.Zeile(it.quelle, it.lage) }
    val erwartet = Quelle.values().filter { q -> zeilen.none { it.quelle == q } && (q != Quelle.INSIDER || insiderMoeglich) && (q != Quelle.ANALYSTEN || p.analystCount > 0) }
    val waageBereit = merker.zustand<Boolean>(WAAGE_BEREIT_SCHLUESSEL) { false }.value
    // [0.90] The models only show with the stable state (history bands present or deadline expired), otherwise the row jumped from 6 to 10 models
    val modelleStabil = rememberModelsStable(merker, symbol)
    val wartetAufInsider = { q: Quelle -> (q == Quelle.INSIDER && !insiderBereit) || (q == Quelle.WAAGE && !(insiderBereit && waageBereit)) || (q == Quelle.MODELLE && !modelleStabil) }
    val offen = if (fertig && insiderBereit && modelleStabil) emptyList() else erwartet.filter { !fertig || wartetAufInsider(it) }
    // After the load deadline, every expected source without a result shows a finished statement instead of the placeholder (insider and balance only after the network data)
    val keine = if (fertig && SignalUeberblick.showIt(reihen)) erwartet.filter { !wartetAufInsider(it) } else emptyList()
    if (SignalUeberblick.showIt(reihen) || offen.isNotEmpty()) {
        // Special situation of the last year: the sentence says why metrics, models and analysts diverge
        val sonder = remember(jahre) { jahre?.let { Widerspruch.specialSituation(it) } }
        // Recovery after a loss, outlier year, loss-making company without models, thin data basis: a sentence only where it says something
        val lesarten = remember(jahre) { jahre?.let { Widerspruch.earningsReadings(it) } }
        val modelleZahl = modelle?.gesamt?.anzahl
        val analystenZahl = if (reihen.any { it.quelle == Quelle.ANALYSTEN }) p.analystCount else 0
        val verlust = p.eps < 0 || (jahre?.lastOrNull()?.nettogewinn ?: 0.0) < 0
        val hinweise = Widerspruch.structureClues(sonder, lesarten, jahre, modelleZahl, analystenZahl, verlust)
        // [0.90] Models with a value, but too few for a verdict (under four): the row says "Keine Einordnung" instead of "Keine Daten"
        SignalsDisplay(zeilen, sonder, noteSentences(hinweise), offen, keine, modelleKeineEinordnung = modelle != null && modelle.gesamt == null)
    }
    if (levBlatt && lev != null) LevermannSheet(name, lev, p.analystCount) { levBlatt = false }
}

// Rendering of the block from finished rows: heading, special sentence, note sentences, one row per source and below them
// „Keine Anlageberatung“. Separated from loading the numbers so that the screenshot tests show it without AppState with fixed data.
@Composable
internal fun SignalsDisplay(
    zeilen: List<SignalDaten>, sonder: Widerspruch.Sonder?, hinweisSatz: String?, offen: List<Quelle> = emptyList(), keine: List<Quelle> = emptyList(),
    modelleKeineEinordnung: Boolean = false,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    run {
        SectionHeader(sbText("sb.titel"))
        // Fixed order of sources: a row still loading sits in its place with label and placeholder. If it is dropped
        // after the load deadline, it shrinks smoothly instead of making the rows below jump.
        val daten = zeilen.associateBy { it.quelle }
        var davor = false
        Quelle.values().forEach { quelle ->
            val z = daten[quelle]
            val trenner = davor
            if (z != null || quelle in offen || quelle in keine) davor = true
            @Composable
            fun zeile() {
                if (trenner) SeparatorLine()
                // The title is on one line; if it does not fit next to the rating, the rating goes below it (a word is never split in the middle)
                val hinweis = if (z == null) null else z.hint?.takeIf { it.isNotBlank() && quelle in MIT_HINWEIS }
                val leer = z == null && quelle in keine && quelle !in offen
                val platzhalterZusatz = z == null && !leer && quelle in MIT_HINWEIS
                TitleWithPill(
                    Modifier.fillMaxWidth().then(if (z != null) Modifier.rowClick(onClick = z.onClick) else Modifier).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                    titelEinzeilig = true, mitte = true, hatZusatz = hinweis != null || platzhalterZusatz,
                    titel = { Text(z?.titel ?: placeholderTitle(quelle), style = MaterialTheme.typography.titleSmall) },
                    zusatz = {
                        if (hinweis != null) DotSeparatedText(hinweis, style = MaterialTheme.typography.bodySmall, color = grau)
                        else if (platzhalterZusatz) Text("–", style = MaterialTheme.typography.bodySmall, color = grau)
                    },
                    pille = { if (z != null) RatingPill(z.pille, situationColor(z.lage)) else if (leer) RatingPill(sbText(if (quelle == Quelle.MODELLE && modelleKeineEinordnung) "sb.keineEinordnung" else "sb.keineDaten"), grau) else PlaceholderPill(placeholderPillText(quelle)) },
                )
            }
            if (z != null) Column { zeile() }
            else androidx.compose.animation.AnimatedVisibility(
                visible = quelle in offen || quelle in keine,
                exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(250)) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250)),
            ) { Column { zeile() } }
        }
        // Special sentence and notes depend on financial statements loaded later: they sit below the rows and do not shift them
        sonder?.let { s ->
            BulletText(
                Widerspruch081Texte.specialSentence(I18n.lang == Lang.DE, s, Fmt.pct(s.unterMedian * 100.0, 0)),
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
        // The ratings are judgments: the disclaimer is its own row below the last rating
        Text(
            sbText("sb.keine"), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 8.dp),
        )
    }
}

private fun placeholderTitle(q: Quelle): String = when (q) {
    Quelle.MODELLE -> wText("w.modelle")
    Quelle.ANALYSTEN -> wText("w.analysten")
    Quelle.LEVERMANN -> sbText("sb.lev")
    Quelle.INSIDER -> S.sgInsider
    Quelle.WAAGE -> sbText("sb.waage")
}

// Gray chip with the width of a medium-length rating: the row has the same height before and after loading
@Composable
private fun PlaceholderPill(text: String) {
    // The pill itself is invisible (same dimensions as the real one), the gray background shows the space
    Box(
        Modifier.clearAndSetSemantics { }
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f)),
    ) { RatingPill(text, Color.Transparent) }
}


private fun placeholderPillText(q: Quelle): String {
    val kandidaten: List<String> = runCatching {
        when (q) {
            Quelle.MODELLE -> app.tryfolio.engine.Bewertungsmodelle.Einordnung.values().map { bmText("ein." + it.name) }
            Quelle.ANALYSTEN -> listOf("sb.an.kaufen", "sb.an.halten", "sb.an.verkaufen").map { sbText(it) }
            Quelle.LEVERMANN -> listOf("sb.lev.ja", "sb.lev.mittel", "sb.lev.nein").map { sbText(it) } + Runde12Texte.t("lev.pille")
            Quelle.INSIDER -> (0..6).mapNotNull { runCatching { S.itLevel(it) }.getOrNull() }
            Quelle.WAAGE -> (0..6).mapNotNull { runCatching { S.bbLevel(it) }.getOrNull() }
        }
    }.getOrDefault(emptyList())
    return kandidaten.sortedBy { it.length }.let { it.getOrNull(it.size / 2) } ?: "–"
}
