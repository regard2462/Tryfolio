package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.Lang
import app.tryfolio.data.PlanInterval
import app.tryfolio.engine.Entnahmeplan
import app.tryfolio.engine.HistorieRechner
import app.tryfolio.engine.Lebensdauer
import app.tryfolio.engine.PortfolioTools
import app.tryfolio.engine.Regionen
import app.tryfolio.engine.Steuerland
import app.tryfolio.engine.Steuerwerte
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.EntnahmeTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

// Withdrawal plan tool: saving up to the target wealth and withdrawal over historical return sequences,
// block bootstrap or parametric normal distribution. Calculation in engine/Entnahmeplan.kt and engine/Lebensdauer.kt.

internal fun withdrawalText(schluessel: String, vararg w: String): String = EntnahmeTexte.text(I18n.lang == Lang.DE, schluessel, w.toList())

private fun t(schluessel: String, vararg w: String) = withdrawalText(schluessel, *w)

// Limits of the fluctuating rules as a share of the need; 0 = none
private val UNTERGRENZEN = listOf(0f, 0.5f, 0.75f, 0.9f)
private val OBERGRENZEN = listOf(0f, 1.0f, 1.25f, 1.5f)
private val KIRCHENSAETZE = listOf(0f, 0.08f, 0.09f)

// Result of a calculation; finished even if nothing came out
private class Fertig<T>(val wert: T?)

private class EntnahmeStand(
    val ergebnis: Entnahmeplan.Ergebnis,
    val ziehung: Entnahmeplan.Ziehung?,
    val alle: Double?,
    val teil: Double?,
    val starrFlex: Entnahmeplan.StarrGegenFlexibel?,
    val vergleich: List<Entnahmeplan.StrategieEintrag>,
    val verfahrenVergleich: Entnahmeplan.VerfahrenVergleich?,
    val vor: DoubleArray,
    val rueck: DoubleArray,
)

private fun rounded(v: Double, schritt: Double): Float = ((v / schritt).roundToInt() * schritt).toFloat()

@Composable
internal fun WithdrawalPlanTool(state: AppState) {
    val valuation = portfolioValuation(state)
    val account = portfolioAccount(state)
    val signal = LocalSignal.current
    val deutsch = I18n.lang == Lang.DE
    var stand by remember { mutableStateOf(HistorieLader.storedValue()) }
    LaunchedEffect(Unit) { HistorieLader.levelsOf { stand = it } }
    val geladen = stand ?: run { ToolNote(t("laden")); return }
    val d = geladen.jst
    val kennungen = remember(d) { d?.let { Entnahmeplan.countryIds(it) }.orEmpty() }
    val hatHistorie = d != null && kennungen.isNotEmpty()

    var teil by rememberSaveable { mutableIntStateOf(0) }
    var land by rememberSaveable { mutableStateOf(kennungen.firstOrNull() ?: "USA") }
    if (hatHistorie && land !in kennungen) land = kennungen.first()
    val reihe = remember(d, land) { d?.let { Entnahmeplan.seriesOf(it, land) } }

    // Simulation method: until the historical series are loaded, the normal distribution calculates; after that the historical method applies
    var verfahrenName by rememberSaveable {
        mutableStateOf(if (hatHistorie) Entnahmeplan.Verfahren.HISTORISCH.name else Entnahmeplan.Verfahren.NORMALVERTEILUNG.name)
    }
    var historieGesehen by rememberSaveable { mutableStateOf(hatHistorie) }
    LaunchedEffect(hatHistorie) {
        if (hatHistorie && !historieGesehen) {
            verfahrenName = Entnahmeplan.Verfahren.HISTORISCH.name
            historieGesehen = true
        }
    }
    val verfahren = if (hatHistorie) Entnahmeplan.Verfahren.valueOf(verfahrenName) else Entnahmeplan.Verfahren.NORMALVERTEILUNG
    var bootstrapBlock by rememberSaveable { mutableIntStateOf(Entnahmeplan.BLOCK_JAHRE) }
    var normAktien by rememberSaveable { mutableFloatStateOf(5.5f) }
    var normStreuung by rememberSaveable { mutableFloatStateOf(17f) }
    var normSicher by rememberSaveable { mutableFloatStateOf(1.0f) }
    var normKorr by rememberSaveable { mutableFloatStateOf(0.1f) }
    val normalParam = Entnahmeplan.NormalParameter(
        aktienRendite = normAktien / 100.0,
        aktienStreuung = normStreuung / 100.0,
        sicherRendite = normSicher / 100.0,
        korrelation = normKorr.toDouble(),
    )

    // Without an own choice (-1) equity share and price gain follow the portfolio
    var aktienWahl by rememberSaveable { mutableFloatStateOf(-1f) }
    val aktien = if (aktienWahl >= 0f) aktienWahl else if (valuation.total > 0.0 && valuation.securities / valuation.total >= Entnahmeplan.MIN_DEPOTANTEIL) rounded(valuation.securities / valuation.total * 100.0, 5.0).coerceIn(0f, 100f) else Entnahmeplan.START_AKTIENANTEIL
    var gewinnWahl by rememberSaveable { mutableFloatStateOf(-1f) }
    val gewinn = if (gewinnWahl >= 0f) gewinnWahl
    else if (valuation.securities > 0.0) rounded((1.0 - valuation.invested / valuation.securities) * 100.0, 5.0).coerceIn(0f, 100f) else 0f
    var kosten by rememberSaveable { mutableFloatStateOf(0.2f) }
    var renditeAbschlag by rememberSaveable { mutableFloatStateOf(0f) }
    var ausgabenRueckgang by rememberSaveable { mutableFloatStateOf(0f) }

    // Age and lifespan (wave 2)
    var startAlter by rememberSaveable { mutableIntStateOf(65) }
    var zielAlter by rememberSaveable { mutableIntStateOf(95) }
    if (zielAlter <= startAlter) zielAlter = (startAlter + 5).coerceAtMost(110)
    if (zielAlter - startAlter > Entnahmeplan.MAX_JAHRE) zielAlter = startAlter + Entnahmeplan.MAX_JAHRE
    val jahre = (zielAlter - startAlter).coerceIn(1, Entnahmeplan.MAX_JAHRE)
    var geschlechtName by rememberSaveable { mutableStateOf(Lebensdauer.Geschlecht.GEMISCHT.name) }
    val geschlecht = Lebensdauer.Geschlecht.valueOf(geschlechtName)

    // Target ratio (wave 1)
    var zielQuote by rememberSaveable { mutableFloatStateOf(Entnahmeplan.ZIEL_ANTEIL.toFloat()) }
    val zielQuoteText = Fmt.pct(zielQuote * 100.0, 0)

    // Tax including advance lump-sum tax (Vorabpauschale) and church tax (wave 3)
    val stRegel = Steuerland.activeOnes()
    val steuerName = Regionen.countryOf(stRegel.code).name(deutsch)
    var steuerAn by rememberSaveable { mutableStateOf(deutsch || !stRegel.istDe) }
    var vorabAn by rememberSaveable { mutableStateOf(false) }
    var kirchenSatz by rememberSaveable { mutableFloatStateOf(0f) }
    var bedarf by rememberSaveable { mutableFloatStateOf(moneySliderStart(24_000.0)) }
    var annahmenOffen by rememberSaveable { mutableStateOf(false) }

    // Income in retirement (wave 2)
    var einkuenfteOffen by rememberSaveable { mutableStateOf(false) }
    var einkunftAktiv by rememberSaveable { mutableStateOf(false) }
    var einkunftBetrag by rememberSaveable { mutableFloatStateOf(moneySliderStart(12_000.0)) }
    var einkunftAbAlter by rememberSaveable { mutableIntStateOf(67) }
    var einkunftInflation by rememberSaveable { mutableStateOf(true) }
    val einkuenfte = remember(einkunftAktiv, einkunftBetrag, einkunftAbAlter, einkunftInflation) {
        if (einkunftAktiv && einkunftBetrag > 0f) {
            listOf(Entnahmeplan.Einkunft("", einkunftBetrag.toDouble(), einkunftAbAlter, einkunftInflation))
        } else {
            emptyList()
        }
    }

    val werte = remember { Steuerwerte.nowValue() }
    val basiszins = (werte.basiszins ?: 3.20) / 100.0
    val teilfrei = remember(stRegel.code) { Trading.partialExemption("", "", AssetType.ETF) }
    val satz = if (stRegel.istDe) werte.satz else stRegel.kursSatzLang
    val frei = if (stRegel.istDe) werte.pauschbetrag else Steuerland.taxAllowanceFor(stRegel, Steuerland.Art.KURS)
    val steuer = if (steuerAn) {
        Entnahmeplan.Steuer(
            satz = satz,
            teilfreistellung = teilfrei,
            pauschbetrag = frei,
            gewinnanteil = gewinn / 100.0,
            kirchensteuer = if (stRegel.istDe) kirchenSatz.toDouble() else 0.0,
            vorabpauschale = stRegel.istDe && vorabAn,
            basiszins = if (stRegel.istDe) basiszins else 0.0,
        )
    } else null

    val zins = remember(reihe, aktien, kosten, renditeAbschlag, verfahren, normalParam) {
        if (reihe != null && verfahren != Entnahmeplan.Verfahren.NORMALVERTEILUNG) {
            Entnahmeplan.meanReturn(reihe, aktien / 100.0, kosten / 100.0, renditeAbschlag / 100.0)
        } else {
            val mix = aktien / 100.0 * (normalParam.aktienRendite - renditeAbschlag / 100.0) + (1.0 - aktien / 100.0) * normalParam.sicherRendite
            mix - kosten / 100.0
        }
    }
    val a2 = remember { HistorieRechner.A3.entries.associate { it.value to it.key } }
    fun countryNameOf(k: String): String =
        if (k == Entnahmeplan.WELT) S.hrWeltName else a2[k]?.let { c -> Regionen.LAENDER.firstOrNull { it.code == c }?.name(deutsch) } ?: k

    // Part 1: starting value and savings rate
    val plaene = remember(account.plans) {
        account.plans.filter { !it.paused }.sumOf { p ->
            p.amount * when (p.interval) {
                PlanInterval.WEEKLY -> 52.0 / 12.0; PlanInterval.BIWEEKLY -> 2.0; PlanInterval.MONTHLY -> 1.0; PlanInterval.QUARTERLY -> 1.0 / 3.0
            }
        }
    }
    var startWahl by rememberSaveable { mutableIntStateOf(-1) }
    val startMode = PortfolioTools.withdrawalStart(startWahl, valuation.securities)
    var eigenerStart by rememberSaveable { mutableFloatStateOf(moneySliderFromEuro(valuation.securities, 1_000.0, 2_000_000.0)) }
    val start = when (startMode) { 0 -> valuation.securities; 1 -> valuation.total; else -> eigenerStart.toDouble() }
    var sparrate by rememberSaveable { mutableFloatStateOf(if (plaene > 0) moneySliderFromEuro(plaene, 25.0, 5_000.0) else moneySliderStart(500.0)) }

    val zielPlan = Entnahmeplan.Plan(
        vermoegen = 0.0,
        entnahme = bedarf.toDouble(),
        jahre = jahre,
        aktienanteil = aktien / 100.0,
        kosten = kosten / 100.0,
        steuer = steuer,
        einkuenfte = einkuenfte,
        renditeAbschlag = renditeAbschlag / 100.0,
        ausgabenRueckgang = ausgabenRueckgang / 100.0,
        startAlter = startAlter,
    )
    val startRund = rounded(start, 100.0).toDouble()
    var freiheit by remember { mutableStateOf<Fertig<Entnahmeplan.Freiheit>?>(null) }
    LaunchedEffect(reihe, zielPlan, startRund, sparrate, zielQuote) {
        freiheit = Fertig(withContext(Dispatchers.Default) {
            val rAktiv = reihe ?: return@withContext null
            Entnahmeplan.financialFreedom(
                rAktiv, startRund, startRund * (1.0 - (steuer?.gewinnanteil ?: 0.0)),
                sparrate.toDouble(), zielPlan, anteil = zielQuote.toDouble(),
            ) { ensureActive() }
        })
    }
    val ziel = freiheit?.wert?.ziel

    // Part 2: wealth, rule and limits
    var vermWahl by rememberSaveable { mutableIntStateOf(-1) }
    val vermMode = if (vermWahl == 2 && ziel == null) -1 else vermWahl
    val vermEff = PortfolioTools.withdrawalWealth(vermMode, valuation.securities, ziel)
    var eigenesVermoegen by rememberSaveable { mutableFloatStateOf(moneySliderFromEuro(valuation.securities, 5_000.0, 5_000_000.0)) }
    val vermoegen = when (vermEff) { 0 -> valuation.securities; 1 -> valuation.total; 2 -> ziel ?: 0.0; else -> eigenesVermoegen.toDouble() }
    var regelName by rememberSaveable { mutableStateOf(Entnahmeplan.Regel.FEST.name) }
    val regel = Entnahmeplan.Regel.valueOf(regelName)
    var untergrenze by rememberSaveable { mutableFloatStateOf(0f) }
    var obergrenze by rememberSaveable { mutableFloatStateOf(0f) }
    val schwankend = regel == Entnahmeplan.Regel.PROZENT || regel == Entnahmeplan.Regel.RESTLAUFZEIT

    if (!hatHistorie) {
        ToolNote(t("verfahren.ohneHistorie"))
    }
    if (hatHistorie) {
        ToolChoice(null, listOf(t("teil.ansparen") to 0, t("teil.entnahme") to 1), teil) { teil = it }
    } else {
        teil = 1
    }

    val annahmen: @Composable () -> Unit = {
        // Age and target age (wave 2)
        val zielMin = (startAlter + 5).coerceAtMost(105)
        val zielMax = (startAlter + Entnahmeplan.MAX_JAHRE).coerceAtMost(110)
        SliderRow(t("alter.start"), startAlter.toString(), startAlter.toFloat(), 30f..85f, 1f) {
            startAlter = it.roundToInt()
            if (zielAlter < startAlter + 5) zielAlter = (startAlter + 5).coerceAtMost(110)
            if (zielAlter > startAlter + Entnahmeplan.MAX_JAHRE) zielAlter = startAlter + Entnahmeplan.MAX_JAHRE
        }
        SliderRow(t("alter.ziel"), zielAlter.toString(), zielAlter.toFloat().coerceIn(zielMin.toFloat(), zielMax.toFloat()), zielMin.toFloat()..zielMax.toFloat(), 1f) {
            zielAlter = it.roundToInt()
        }
        Text(
            t("alter.dauer", S.toolYears(jahre)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
        )
        ToolChoice(
            t("zielquote"),
            Entnahmeplan.ZIELQUOTEN.map { Fmt.pct(it * 100.0, 0) to it.toFloat() },
            zielQuote,
        ) { zielQuote = it }

        // Income in retirement (wave 2)
        ExpandRow(
            t("einkuenfte.titel"),
            if (einkunftAktiv && einkunftBetrag > 0f) t("einkuenfte.zusammen", Fmt.compactEuro(einkunftBetrag.toDouble()), einkunftAbAlter.toString())
            else t("einkuenfte.keine"),
            einkuenfteOffen,
        ) { einkuenfteOffen = !einkuenfteOffen }
        if (einkuenfteOffen) {
            ToggleRow(t("einkuenfte.aktiv"), einkunftAktiv, hint = t("einkuenfte.hint")) { einkunftAktiv = it }
            if (einkunftAktiv) {
                MoneySliderRow(t("einkuenfte.betrag"), einkunftBetrag, 0f..60_000f, 500f) { einkunftBetrag = it }
                SliderRow(t("einkuenfte.abAlter"), einkunftAbAlter.toString(), einkunftAbAlter.toFloat(), 50f..85f, 1f) { einkunftAbAlter = it.roundToInt() }
                ToggleRow(t("einkuenfte.inflation"), einkunftInflation) { einkunftInflation = it }
            }
        }

        ExpandRow(
            t("annahmen"),
            listOfNotNull(
                if (verfahren == Entnahmeplan.Verfahren.NORMALVERTEILUNG) t("verfahren.NORMALVERTEILUNG") else countryNameOf(land),
                t("annahmen.aktien", Fmt.pct(aktien.toDouble(), 0)),
                t("annahmen.kosten", Fmt.pct(kosten.toDouble(), 2)),
                (if (stRegel.istDe) t("annahmen.steuer") else t("annahmen.steuerLand", steuerName)).takeIf { steuerAn },
            ).joinToString("  "),
            annahmenOffen,
        ) { annahmenOffen = !annahmenOffen }
        if (annahmenOffen) {
            if (hatHistorie) {
                ToolChoice(
                    t("verfahren.titel"),
                    Entnahmeplan.Verfahren.entries.map { t("verfahren." + it.name) to it },
                    verfahren,
                ) { verfahrenName = it.name }
            }
            if (verfahren == Entnahmeplan.Verfahren.BOOTSTRAP) {
                ToolChoice(
                    t("verfahren.block"),
                    Entnahmeplan.BOOTSTRAP_BLOECKE.map { S.toolYearsShort(it) to it },
                    bootstrapBlock,
                ) { bootstrapBlock = it }
            }
            if (verfahren == Entnahmeplan.Verfahren.NORMALVERTEILUNG) {
                SliderRow(t("verfahren.normAktien"), Fmt.pct(normAktien.toDouble(), 1), normAktien, 0f..10f, 0.5f) { normAktien = it }
                SliderRow(t("verfahren.normStreuung"), Fmt.pct(normStreuung.toDouble(), 0), normStreuung, 5f..30f, 1f) { normStreuung = it }
                SliderRow(t("verfahren.normSicher"), Fmt.pct(normSicher.toDouble(), 1), normSicher, -1f..5f, 0.5f) { normSicher = it }
                SliderRow(t("verfahren.normKorr"), Fmt.num(normKorr.toDouble(), 2), normKorr, -0.5f..0.8f, 0.1f) { normKorr = it }
                if (reihe != null) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                        Chip(t("verfahren.ausReihe", countryNameOf(land)), false) {
                            val np = Entnahmeplan.normalParametersFromSeries(reihe)
                            normAktien = rounded(np.aktienRendite * 100.0, 0.5).coerceIn(0f, 10f)
                            normStreuung = rounded(np.aktienStreuung * 100.0, 1.0).coerceIn(5f, 30f)
                            normSicher = rounded(np.sicherRendite * 100.0, 0.5).coerceIn(-1f, 5f)
                            normKorr = rounded(np.korrelation, 0.1).coerceIn(-0.5f, 0.8f)
                        }
                    }
                }
            }
            if (hatHistorie && verfahren != Entnahmeplan.Verfahren.NORMALVERTEILUNG) {
                ToolChoice(t("land"), kennungen.map { countryNameOf(it) to it }, land) { land = it }
                if (land == "USA") {
                    val vergleich = remember(d) {
                        val usa = Entnahmeplan.seriesOf(d, "USA")
                        val welt = Entnahmeplan.seriesOf(d, Entnahmeplan.WELT)
                        if (usa == null || welt == null) null
                        else Triple(Entnahmeplan.meanReturn(usa, 1.0, 0.0) * 100.0, welt.laender, Entnahmeplan.meanReturn(welt, 1.0, 0.0) * 100.0)
                    }
                    if (vergleich != null && vergleich.first > vergleich.third) {
                        Text(
                            t("land.usa", Fmt.pct(vergleich.first, 1), vergleich.second.toString(), Fmt.pct(vergleich.third, 1)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
                        )
                    }
                }
            }
            ToolChoice(
                t("alter.geschlecht"),
                Lebensdauer.Geschlecht.entries.map { t("alter." + it.name) to it },
                geschlecht,
            ) { geschlechtName = it.name }
            SliderRow(t("aktien"), Fmt.pct(aktien.toDouble(), 0), aktien, 0f..100f, 5f) { aktienWahl = it }
            SliderRow(t("abschlag"), Fmt.pct(renditeAbschlag.toDouble(), 2), renditeAbschlag, 0f..2f, 0.25f) { renditeAbschlag = it }
            SliderRow(t("ausgaben.rueckgang"), Fmt.pct(ausgabenRueckgang.toDouble(), 2), ausgabenRueckgang, 0f..2f, 0.25f) { ausgabenRueckgang = it }
            SliderRow(t("kosten"), Fmt.pct(kosten.toDouble(), 2), kosten, 0f..2f, 0.05f) { kosten = it }
            ToggleRow(
                if (stRegel.istDe) t("steuer") else t("steuer.land", steuerName), steuerAn,
                hint = if (stRegel.istDe) t("steuer.hint", Fmt.pct(werte.satz * 100.0, 3), Fmt.pct(teilfrei * 100.0, 0), Fmt.fixedEuro(werte.pauschbetrag, 0))
                else if (stRegel.e.fbKurs <= 0.0) app.tryfolio.i18n.Runde6Texte.t(if (stRegel.code == "US") "steuer.ohneFreiUS" else "steuer.ohneFrei", Fmt.pct(satz * 100.0, 2))
                else t("steuer.hintLand", Fmt.pct(satz * 100.0, 2), Fmt.moneyIn(stRegel.e.fbKurs, app.tryfolio.engine.Derivatives.currencySymbol(stRegel.e.fbW), 0)),
            ) { steuerAn = it }
            if (steuerAn) {
                SliderRow(t("gewinn"), Fmt.pct(gewinn.toDouble(), 0), gewinn, 0f..100f, 5f) { gewinnWahl = it }
                if (stRegel.istDe) {
                    ToggleRow(t("steuer.vorab"), vorabAn, hint = t("steuer.vorabHint", Fmt.pct(basiszins * 100.0, 2))) { vorabAn = it }
                    ToolChoice(
                        t("steuer.kirche"),
                        KIRCHENSAETZE.map { (if (it == 0f) t("steuer.kircheKeine") else Fmt.pct(it * 100.0, 0)) to it },
                        kirchenSatz,
                    ) { kirchenSatz = it }
                }
            }
        }
    }

    val zuKurz = remember(reihe, jahre) { reihe == null || Entnahmeplan.starts(reihe, jahre).size < HistorieRechner.MIN_FAELLE }
    if (teil == 0 && reihe != null) {
        val eingaben: @Composable () -> Unit = {
            EpChoice(S.ptStartValue, listOf(
                Triple(t("start.wertpapiere"), Fmt.compactEuro(valuation.securities), 0),
                Triple(t("start.gesamt"), Fmt.compactEuro(valuation.total), 1),
                Triple(t("start.eigen"), null, 3),
            ), startMode) { startWahl = it }
            if (startMode == 3) MoneySliderRow(S.ptStartValue, eigenerStart, 0f..2_000_000f, 1_000f) { eigenerStart = it }
            MoneySliderRow(t("sparrate"), sparrate, 0f..5_000f, 25f) { sparrate = it }
            MoneySliderRow(t("bedarf"), bedarf, 0f..120_000f, 1_000f) { bedarf = it }
            annahmen()
        }
        val fertig = freiheit ?: run { eingaben(); ToolNote(t("laden")); return }
        val f = fertig.wert ?: run {
            eingaben()
            ToolNote(if (zuKurz) t("zuKurz", S.toolYears(jahre), countryNameOf(land)) else t("ziel.unerreichbar", zielQuoteText))
            return
        }
        val a = f.ansparen
        val minJ = a.min?.let { Entnahmeplan.fullYears(it) }
        val maxJ = a.max?.let { Entnahmeplan.fullYears(it) }
        val kern = when {
            minJ == null || maxJ == null -> t("ziel.nie", a.horizont.toString())
            maxJ == 0 -> t("ziel.heute")
            minJ == maxJ -> S.toolYears(minJ)
            else -> t("ziel.spanne", minJ.toString(), maxJ.toString())
        }
        val mitte = when {
            maxJ == 0 -> null
            a.median != null -> t("ziel.mitte", S.toolYears(Entnahmeplan.fullYears(a.median)))
            else -> t("ziel.mitteNie", a.horizont.toString())
        }
        val offen = if (a.erreicht in 1 until a.faelle) t("ziel.offen", (a.faelle - a.erreicht).toString(), a.faelle.toString(), a.horizont.toString()) else null
        EpHeader(
            t("ziel.kopf"), kern, listOfNotNull(mitte, offen).joinToString("  ").ifEmpty { null },
            when { minJ == null -> signal.down; maxJ == 0 -> signal.up; else -> null },
        )
        KeyValueRow(
            t("ziel.betrag"), Fmt.parseEuroAmount(Entnahmeplan.targetDisplay(f.ziel), 0),
            hint = if (f.ziel > 0.0) t("ziel.betragHint", Fmt.pct(bedarf / f.ziel * 100.0, 1), S.toolYears(jahre), zielQuoteText) else null,
        )
        eingaben()
        if (maxJ != 0) {
            val ende = if (a.erreicht == a.faelle && maxJ != null) min(a.horizont, maxJ + 1).coerceAtLeast(2) else a.horizont
            val linie = remember(a, ende) { DoubleArray(ende + 1) { f.ziel } }
            val farbe = MaterialTheme.colorScheme.onSurface
            FanChart(
                median = remember(a, ende) { a.p50.copyOf(ende + 1) },
                outer = remember(a, ende) { a.p10.copyOf(ende + 1) to a.p90.copyOf(ende + 1) }, inner = null, reference = linie, color = farbe,
                startLabel = S.today, endLabel = S.ptInYears(ende),
                modifier = Modifier.fillMaxWidth().height(200.dp).padding(horizontal = 20.dp, vertical = 10.dp),
            )
            ChartLegend(listOf(S.ptMedian to farbe, S.ptBandLabel to farbe.copy(alpha = 0.35f), t("ziel.linie") to MaterialTheme.colorScheme.onSurfaceVariant))
            if (a.schnellStart != null && minJ != null) KeyValueRow(t("ziel.schnell", a.schnellStart.toString()), S.toolYears(minJ), signal.up)
            if (a.median != null) KeyValueRow(t("ziel.mittel"), S.toolYears(Entnahmeplan.fullYears(a.median)))
            if (a.langsamStart != null && maxJ != null) KeyValueRow(t("ziel.langsam", a.langsamStart.toString()), S.toolYears(maxJ), signal.down)
            if (steuerAn && a.gewinnanteil != null) KeyValueRow(t("ziel.gewinn"), Fmt.pct(a.gewinnanteil * 100.0, 0), hint = t("ziel.gewinnHint"))
        }
        KeyValueRow(t("startjahre"), Fmt.num(a.faelle.toDouble(), 0), hint = S.histPeriod(a.ersterStart, a.letzterStart))
    } else {
        val eingaben: @Composable () -> Unit = {
            EpChoice(t("vermoegen"), listOfNotNull(
                Triple(t("start.wertpapiere"), Fmt.compactEuro(valuation.securities), 0),
                Triple(t("start.gesamt"), Fmt.compactEuro(valuation.total), 1),
                ziel?.takeIf { it > 0.0 }?.let { Triple(t("start.ziel"), Fmt.parseEuroAmount(Entnahmeplan.targetDisplay(it), 0), 2) },
                Triple(t("start.eigen"), null, 3),
            ), vermEff) { vermWahl = it }
            if (vermEff == 3) MoneySliderRow(t("vermoegen"), eigenesVermoegen, 0f..5_000_000f, 5_000f) { eigenesVermoegen = it }
            MoneySliderRow(t("bedarf"), bedarf, 0f..120_000f, 1_000f) { bedarf = it }
            Entnahmeplan.Regel.entries.let { regeln ->
                ToolGrid(t("regel"), regeln.map { t("regel." + it.name) to it }, regel, if (regeln.size == 3) 3 else 2) { regelName = it.name }
            }
            // Quick selection Flexibel (75 to 100 %)
            val istFlexibel = regel == Entnahmeplan.Regel.PROZENT && untergrenze == 0.75f && obergrenze == 1.0f
            Row(Modifier.padding(horizontal = 20.dp).padding(top = 8.dp)) {
                Chip(t("flexibel.schnell"), istFlexibel) {
                    regelName = Entnahmeplan.Regel.PROZENT.name
                    untergrenze = 0.75f
                    obergrenze = 1.0f
                }
            }
            if (schwankend) {
                ToolChoice(t("untergrenze"), UNTERGRENZEN.map { (if (it == 0f) t("grenze.keine") else Fmt.pct(it * 100.0, 0)) to it }, untergrenze) { untergrenze = it }
                ToolChoice(t("obergrenze"), OBERGRENZEN.map { (if (it == 0f) t("grenze.keine") else Fmt.pct(it * 100.0, 0)) to it }, obergrenze) { obergrenze = it }
            }
            annahmen()
        }
        if (vermoegen < 1.0) { eingaben(); ToolNote(S.ptNoStart); return }
        val plan = Entnahmeplan.Plan(
            vermoegen = rounded(vermoegen, 100.0).toDouble(),
            entnahme = bedarf.toDouble(),
            jahre = jahre,
            aktienanteil = aktien / 100.0,
            kosten = kosten / 100.0,
            regel = regel,
            untergrenze = if (schwankend) untergrenze.toDouble() else 0.0,
            obergrenze = if (schwankend && obergrenze > 0f) obergrenze.toDouble() else Double.POSITIVE_INFINITY,
            steuer = steuer,
            zins = zins,
            einkuenfte = einkuenfte,
            renditeAbschlag = renditeAbschlag / 100.0,
            ausgabenRueckgang = ausgabenRueckgang / 100.0,
            startAlter = startAlter,
        )
        var rechnung by remember { mutableStateOf<Fertig<EntnahmeStand>?>(null) }
        LaunchedEffect(reihe, plan, verfahren, bootstrapBlock, normalParam, zielQuote) {
            rechnung = Fertig(withContext(Dispatchers.Default) {
                val folgen = Entnahmeplan.sequencesFor(verfahren, reihe, plan.jahre, bootstrapBlock, normalParam)
                val e = when (verfahren) {
                    Entnahmeplan.Verfahren.HISTORISCH -> reihe?.let { Entnahmeplan.historicalSimulation(it, plan) { ensureActive() } }
                    Entnahmeplan.Verfahren.BOOTSTRAP -> reihe?.let { Entnahmeplan.bootstrap(it, plan, block = bootstrapBlock) { ensureActive() } }
                    Entnahmeplan.Verfahren.NORMALVERTEILUNG -> Entnahmeplan.normalDistribution(plan, normalParam) { ensureActive() }
                } ?: return@withContext null
                val folgeSchlecht = when (verfahren) {
                    Entnahmeplan.Verfahren.HISTORISCH -> reihe?.let { Entnahmeplan.sequenceOf(it, e.schlechtPlatz, plan.jahre) }
                    else -> folgen.getOrNull(e.schlechtPlatz)
                }
                val vor = folgeSchlecht?.let { Entnahmeplan.runOnce(plan, it).vermoegen } ?: DoubleArray(0)
                val rueck = folgeSchlecht?.let { Entnahmeplan.runOnce(plan, it.reversedSequence()).vermoegen } ?: DoubleArray(0)
                val qZiel = zielQuote.toDouble()
                EntnahmeStand(
                    ergebnis = e,
                    ziehung = if (verfahren == Entnahmeplan.Verfahren.HISTORISCH && reihe != null) Entnahmeplan.sampledRun(reihe, plan, block = bootstrapBlock) { ensureActive() } else null,
                    alle = Entnahmeplan.maxWithdrawal(folgen, plan, 1.0) { ensureActive() },
                    teil = Entnahmeplan.maxWithdrawal(folgen, plan, qZiel) { ensureActive() },
                    starrFlex = Entnahmeplan.fixedVsFlexible(folgen, plan, qZiel) { ensureActive() },
                    vergleich = Entnahmeplan.compareStrategies(folgen, plan, qZiel) { ensureActive() },
                    verfahrenVergleich = Entnahmeplan.compareMethods(reihe, plan, bootstrapBlock, normalParam) { ensureActive() },
                    vor = vor,
                    rueck = rueck,
                )
            })
        }
        val fertig = rechnung ?: run { eingaben(); ToolNote(t("laden")); return }
        val r = fertig.wert ?: run { eingaben(); ToolNote(t("zuKurz", S.toolYears(jahre), countryNameOf(land))); return }
        val e = r.ergebnis
        val rotSchwelle = (zielQuote.toDouble() - 0.15).coerceAtLeast(0.5)
        EpHeader(
            t("alter.reichtBis", zielAlter.toString()),
            t("reicht.wert", Fmt.pct(e.anteil * 100.0, 0)),
            if (verfahren == Entnahmeplan.Verfahren.HISTORISCH) {
                t("reicht.sub", Fmt.num(e.reicht.toDouble(), 0), Fmt.num(e.faelle.toDouble(), 0), S.histPeriod(e.ersterStart, e.letzterStart))
            } else {
                "${t("verfahren." + verfahren.name)}  ${Fmt.num(e.reicht.toDouble(), 0)} / ${Fmt.num(e.faelle.toDouble(), 0)}"
            },
            when { e.anteil >= zielQuote.toDouble() -> signal.up; e.anteil < rotSchwelle -> signal.down; else -> null },
        )
        eingaben()
        val farbe = MaterialTheme.colorScheme.onSurface
        FanChart(
            median = e.p50, outer = e.p10 to e.p90, inner = e.p25 to e.p75, reference = null, color = farbe,
            startLabel = startAlter.toString(), endLabel = zielAlter.toString(),
            modifier = Modifier.fillMaxWidth().height(200.dp).padding(horizontal = 20.dp, vertical = 10.dp),
            yMax = PortfolioTools.withdrawalAxisMax(e.p50, e.p90),
        )
        ChartLegend(listOf(S.ptMedian to farbe, S.ptBandLabel to farbe.copy(alpha = 0.35f)))

        // Mortality-weighted ratio (wave 2)
        val gewichtet = remember(e, startAlter, geschlecht) {
            Lebensdauer.mortalityWeightedRate(e.reichtJeJahr, startAlter, geschlecht)
        }
        val ueberlebenZiel = remember(startAlter, zielAlter, geschlecht) {
            Lebensdauer.survivalProbability(startAlter, zielAlter, geschlecht)
        }
        KeyValueRow(
            t("alter.gewichtet"),
            Fmt.pct(gewichtet * 100.0, 1),
            valueColor = when { gewichtet >= zielQuote.toDouble() -> signal.up; gewichtet < rotSchwelle -> signal.down; else -> null },
            hint = t("alter.gewichtetHint", zielAlter.toString(), Fmt.pct(ueberlebenZiel * 100.0, 0)),
        )

        if (verfahren == Entnahmeplan.Verfahren.HISTORISCH) {
            KeyValueRow(
                S.hrWorstStart(e.schlechtStart),
                e.schlechtLeerIm?.let { S.hrEmptyAfter(it.coerceAtLeast(1)) } ?: t("schlecht.rest", Fmt.parseEuroAmount(e.schlechtEnde, 0)),
                valueColor = signal.down.takeIf { e.schlechtLeerIm != null },
            )
        }
        r.ziehung?.let { z ->
            KeyValueRow(t("ziehung"), Fmt.pct(z.anteil * 100.0, 0), hint = t("ziehung.hint", Fmt.num(z.verlaeufe.toDouble(), 0), z.block.toString()))
        }
        r.alle?.let { KeyValueRow(t("hoechste.alle"), Fmt.parseEuroAmount(it, 0), hint = t("hoechste.hint", Fmt.pct(it / plan.vermoegen * 100.0, 1))) }
        r.teil?.let { KeyValueRow(t("hoechste.teil", zielQuoteText), Fmt.parseEuroAmount(it, 0), hint = t("hoechste.hint", Fmt.pct(it / plan.vermoegen * 100.0, 1))) }

        // Final wealth percentiles 25 / 50 / 75 as a compact colored row (wave 1)
        EpPercentileRow(
            label = t("rest.perzentile"),
            p25 = e.p25[e.jahre],
            p50 = e.p50[e.jahre],
            p75 = e.p75[e.jahre],
            rot = signal.down,
            gruen = signal.up,
        )
        if (steuerAn) KeyValueRow(t("steuer.summe"), Fmt.parseEuroAmount(e.steuerMitte, 0))

        // Comparison rigid versus flexible (wave 1)
        r.starrFlex?.let { sf ->
            SectionHeader(t("flexibel.titel"))
            KeyValueRow(
                t("flexibel.starr"), Fmt.parseEuroAmount(sf.starr, 0),
                hint = t("hoechste.hint", Fmt.pct(sf.starr / plan.vermoegen * 100.0, 1)),
            )
            val diffText = (if (sf.unterschiedAnteil >= 0.0) "+" else "") + Fmt.pct(sf.unterschiedAnteil * 100.0, 0)
            KeyValueRow(
                t("flexibel.flex"), Fmt.parseEuroAmount(sf.flexibel, 0),
                valueColor = if (sf.unterschiedAnteil > 0.01) signal.up else null,
                hint = t("flexibel.diff", diffText, zielQuoteText, Fmt.compactEuro(sf.flexibelMin)),
            )
        }

        // Strategy comparison side by side (wave 2)
        if (r.vergleich.isNotEmpty()) {
            SectionHeader(t("vergleich.titel"))
            Text(
                t("vergleich.hint", zielQuoteText),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
            )
            EpStrategyComparison(
                eintraege = r.vergleich,
                aktiveRegel = regel,
                aktiveUntergrenze = untergrenze,
                aktiveObergrenze = obergrenze,
                gruen = signal.up,
                blau = Kategorie.blau,
            ) { eintrag ->
                regelName = eintrag.regel.name
                untergrenze = eintrag.untergrenze.toFloat()
                obergrenze = if (eintrag.obergrenze.isFinite()) eintrag.obergrenze.toFloat() else 0f
            }
        }

        // Methods compared (wave 3)
        r.verfahrenVergleich?.let { vv ->
            EpMethodComparisonRow(
                label = t("verfahren.vergleich"),
                vv = vv,
                zielQuote = zielQuote.toDouble(),
                rotSchwelle = rotSchwelle,
                gruen = signal.up,
                rot = signal.down,
            )
        }

        if (regel != Entnahmeplan.Regel.FEST) {
            SectionHeader(t("ent.titel"))
            val blass = farbe.copy(alpha = 0.4f)
            EpLines(listOf(e.entTief to blass, e.entMitte to farbe), bezug = plan.entnahme)
            ChartLegend(listOf(t("ent.linieMitte") to farbe, t("ent.linieTief") to blass, t("ent.linieBedarf") to MaterialTheme.colorScheme.onSurfaceVariant))
            if (regel == Entnahmeplan.Regel.RESTLAUFZEIT) KeyValueRow(t("ent.erste"), Fmt.parseEuroAmount(e.entMitte.first(), 0))
            KeyValueRow(t("ent.mitte"), Fmt.parseEuroAmount(e.entMedian, 0))
            KeyValueRow(
                t("ent.tief"), Fmt.parseEuroAmount(e.entMin, 0), signal.down.takeIf { e.entMin < plan.entnahme },
                hint = if (verfahren == Entnahmeplan.Verfahren.HISTORISCH) t("ent.tiefHint", e.entMinStart.toString(), e.entMinJahr.toString()) else null,
            )
        } else if (plan.entnahme > 0.0 && r.vor.size >= 2 && r.rueck.size >= 2) {
            // Sequence of returns: the worst start and the same years backwards
            SectionHeader(t("folge.titel"))
            Text(
                t("folge.satz"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            EpLines(listOf(r.rueck to Kategorie.blau, r.vor to signal.down), bezug = null)
            ChartLegend(listOf(t("folge.vor", e.schlechtStart.toString()) to signal.down, t("folge.rueck") to Kategorie.blau))
            KeyValueRow(t("folge.vor", e.schlechtStart.toString()), Fmt.parseEuroAmount(r.vor.last(), 0), signal.down)
            KeyValueRow(t("folge.rueck"), Fmt.parseEuroAmount(r.rueck.last(), 0), Kategorie.blau)
        }
    }

    val hinweis = remember(reihe, steuerAn, zins, I18n.lang, stRegel.code, zielQuoteText) {
        buildString {
            if (reihe != null) {
                append(t("hinweis", reihe.erstes.toString(), reihe.letztes.toString(), zielQuoteText))
                if (reihe.kennung == Entnahmeplan.WELT) append("\n" + t("hinweis.welt", reihe.laender.toString()))
                append("\n\n")
            }
            append(t(
                "hinweis.regeln", Fmt.pct(Entnahmeplan.SCHRITT * 100.0, 0), Fmt.pct(Entnahmeplan.BAND * 100.0, 0),
                Entnahmeplan.OHNE_KUERZUNG.toString(), Fmt.pct(zins * 100.0, 1),
            ))
            if (steuerAn) append("\n\n" + t(if (stRegel.istDe) "hinweis.steuer" else "hinweis.steuerLand"))
            append("\n\n" + t("hinweis.grenzen"))
            if (d != null) append("\n\n" + sourcesText(d))
        }
    }
    NoteInfo(hinweis)
    SourcesAppendix(listOfNotNull(if (d != null) histSource() else null) + Entnahmeplan.QUELLEN.map { QuelleLink(it.name, it.url) })
}

// Compact colored number row for the 25th, 50th and 75th percentile of final wealth (without wrapping/cutting off)
@Composable
private fun EpPercentileRow(label: String, p25: Double, p50: Double, p75: Double, rot: Color, gruen: Color) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                Fmt.compactEuro(p25),
                style = MaterialTheme.typography.titleSmall,
                color = if (p25 <= 0.0) rot else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, softWrap = false,
            )
            Text(
                Fmt.compactEuro(p50),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, softWrap = false,
            )
            Text(
                Fmt.compactEuro(p75),
                style = MaterialTheme.typography.titleSmall,
                color = if (p75 > 0.0) gruen else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, softWrap = false,
            )
        }
    }
}

// Strategy comparison with colored bars; tapping a row selects the rule
@Composable
private fun EpStrategyComparison(
    eintraege: List<Entnahmeplan.StrategieEintrag>,
    aktiveRegel: Entnahmeplan.Regel,
    aktiveUntergrenze: Float,
    aktiveObergrenze: Float,
    gruen: Color,
    blau: Color,
    onSelect: (Entnahmeplan.StrategieEintrag) -> Unit,
) {
    val maxEnt = eintraege.maxOfOrNull { it.hoechsteEntnahme }?.takeIf { it > 0.0 } ?: 1.0
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        eintraege.forEach { ein ->
            val aktiv = ein.regel == aktiveRegel &&
                kotlin.math.abs(ein.untergrenze - aktiveUntergrenze) < 0.01 &&
                ((!ein.obergrenze.isFinite() && aktiveObergrenze == 0f) || (ein.obergrenze.isFinite() && kotlin.math.abs(ein.obergrenze - aktiveObergrenze) < 0.01))
            val balkenAnteil = (ein.hoechsteEntnahme / maxEnt).toFloat().coerceIn(0.05f, 1f)
            val balkenFarbe = when {
                aktiv -> gruen
                ein.kennung == "FLEXIBEL" -> blau
                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (aktiv) gruen.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable { onSelect(ein) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(t("vergleich." + ein.kennung), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(Fmt.compactEuro(ein.hoechsteEntnahme), style = MaterialTheme.typography.titleSmall, color = if (aktiv) gruen else MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    Box(Modifier.fillMaxWidth(balkenAnteil).fillMaxHeight().background(balkenFarbe, RoundedCornerShape(3.dp)))
                }
                Text(
                    t("vergleich.zeile", Fmt.compactEuro(ein.niedrigsteEntnahme), Fmt.compactEuro(ein.restMitte)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

// Compact comparison row of the three simulation methods
@Composable
private fun EpMethodComparisonRow(
    label: String,
    vv: Entnahmeplan.VerfahrenVergleich,
    zielQuote: Double,
    rotSchwelle: Double,
    gruen: Color,
    rot: Color,
) {
    fun successRateColor(v: Double?): Color = when {
        v == null -> Color.Unspecified
        v >= zielQuote -> gruen
        v < rotSchwelle -> rot
        else -> Color.Unspecified
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf(
                t("verfahren.HISTORISCH") to vv.historisch,
                t("verfahren.BOOTSTRAP") to vv.bootstrap,
                t("verfahren.NORMALVERTEILUNG") to vv.normalverteilung,
            ).forEach { (name, wert) ->
                Column(horizontalAlignment = Alignment.Start) {
                    Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    val c = successRateColor(wert)
                    Text(
                        wert?.let { Fmt.pct(it * 100.0, 0) } ?: "–",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (c == Color.Unspecified) MaterialTheme.colorScheme.onSurface else c,
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}

// Core statement: label, large value on one line, below it the assessment
@Composable
private fun EpHeader(bezeichnung: String, wert: String, unter: String?, farbe: Color? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp)) {
        Text(bezeichnung, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(wert, style = MaterialTheme.typography.headlineMedium, color = farbe ?: MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
        if (unter != null) Text(unter, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Selection in equally wide fields, two per row: label at the top (wraps), amount below on one line.
@Composable
private fun <T> EpChoice(label: String, optionen: List<Triple<String, String?, T>>, gewaehlt: T, onSelect: (T) -> Unit) {
    Text(
        label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 6.dp),
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        optionen.chunked(2).forEach { zeile ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                zeile.forEach { (name, betrag, wert) ->
                    val aktiv = wert == gewaehlt
                    Box(
                        Modifier.weight(1f).fillMaxHeight().selectionChip(aktiv, horizontal = 14.dp) { onSelect(wert) },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Column {
                            Text(name, style = MaterialTheme.typography.bodySmall, color = selectionChipTextColor(aktiv))
                            if (betrag != null) Text(betrag, style = MaterialTheme.typography.titleSmall, color = selectionChipTextColor(aktiv), maxLines = 1, softWrap = false)
                        }
                    }
                }
                if (zeile.size < 2) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// Lines over the years on a scale from zero, each with an end point; bezug as a dashed horizontal.
@Composable
private fun EpLines(linien: List<Pair<DoubleArray, Color>>, bezug: Double?) {
    val n = linien.minOfOrNull { it.first.size } ?: return
    if (n < 2) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val zahlStil = MaterialTheme.typography.labelSmall.copy(color = grau)
    Canvas(Modifier.fillMaxWidth().height(110.dp).padding(horizontal = 20.dp, vertical = 8.dp)) {
        val rand = 4.dp.toPx()
        val max = maxOf(linien.maxOf { it.first.max() }, bezug ?: 0.0).takeIf { it > 0 } ?: return@Canvas
        val m = messer.measure(Fmt.compactEuro(max), zahlStil)
        val kopf = m.size.height + 2.dp.toPx()
        val breite = size.width - 2 * rand
        val hoehe = size.height - 2 * rand - kopf
        fun pointOf(i: Int, v: Double) = Offset(rand + breite * i / (n - 1), rand + kopf + hoehe * (1f - (v / max).toFloat()))
        drawLine(grau.copy(alpha = 0.6f), Offset(rand, size.height - rand), Offset(size.width - rand, size.height - rand), strokeWidth = 1.dp.toPx())
        if (bezug != null && bezug > 0.0) {
            val y = pointOf(0, bezug).y
            drawLine(
                grau, Offset(rand, y), Offset(size.width - rand, y), strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
        }
        val strich = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        linien.forEach { (werte, farbe) ->
            val pfad = Path().apply { for (i in 0 until n) pointOf(i, werte[i]).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
            drawPath(pfad, farbe, style = strich)
            drawCircle(farbe, 3.dp.toPx(), pointOf(n - 1, werte[n - 1]))
        }
        drawText(m, topLeft = Offset(rand, 0f))
    }
    EdgeLabelRow(
        app.tryfolio.i18n.DiagrammTexte.t("ep.start"), app.tryfolio.i18n.DiagrammTexte.t("ep.jahr", (n - 1).toString()),
        Modifier.padding(horizontal = 20.dp),
    )
}
