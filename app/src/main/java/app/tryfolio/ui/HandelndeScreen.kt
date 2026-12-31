package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.i18n.Rest081Texte
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.Handelnde
import app.tryfolio.market.Investoren
import app.tryfolio.market.Kongress
import app.tryfolio.market.Politik
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Who trades a security: representatives, senators, government members and investors, and whether they tend to buy
// or sell. The security page uses ActorsSection, in the background and in the sheet behind the Congress line.

internal object HandelndeLader {

    data class Ergebnis(val eintraege: List<Handelnde.Eintrag>, val hausOffen: List<Kongress.Meldung>, val hausGesamt: Int) {
        val bild: Handelnde.Bild get() = Handelnde.pictureOf(eintraege)
    }

    // Senate and government only change with a new version of the app, therefore prepared once.
    @Volatile private var fest: Pair<Any?, List<Handelnde.Person>>? = null

    private fun fixedPersons(state: AppState): List<Handelnde.Person> {
        val schluessel = state.senat to state.regierung
        fest?.takeIf { it.first == schluessel }?.let { return it.second }
        val l = ArrayList<Handelnde.Person>()
        state.senat?.meldungen?.groupBy { it.person }?.forEach { (k, ml) ->
            val name = ml.maxBy { Politik.dayOf(it.eingang) }.name
            l += Handelnde.Person(Handelnde.Gruppe.SENAT, CopyRouten.senator(k), name,
                ml.filter { !it.papier }.flatMap { m -> m.geschaefte.map { Politik.businessOf(it, Politik.dayOf(m.eingang)) } }, kennung = "n:$k")
        }
        state.regierung?.personen?.forEach { p ->
            if (p.meldungen.isNotEmpty()) l += Handelnde.Person(Handelnde.Gruppe.REGIERUNG, CopyRouten.parseGovernment(p.id), p.name, Politik.daten(p).flatMap { it.second.orEmpty() }, kennung = "r:${p.id}")
        }
        fest = schluessel to l
        return l
    }

    // Tickers from the filings that belong to symbol: the security itself and its other listings.
    fun fitsTo(symbol: String): (String) -> Boolean {
        val symbole = setOf(symbol) + Gleichwerte.familien.value[symbol].orEmpty()
        return { k -> CopyRouten.symbolFor(k) in symbole }
    }

    // For the House of Representatives the already read filings of the last twelve months count (remembered on the
    // device); hausOffen are the still unread ones.
    suspend fun loadFrom(state: AppState, symbol: String): Ergebnis = withContext(Dispatchers.Default) {
        val passt = fitsTo(symbol)
        val jetzt = System.currentTimeMillis()
        val personen = ArrayList(fixedPersons(state))
        // Further government members (since 5.91): only already read filings from the device, without fetch
        (state.ogeRegierung.value ?: runCatching { state.loadOge(netz = false) }.getOrNull())?.personen?.forEach { p ->
            val g = app.tryfolio.market.RegierungOge.tradesOf(p)
            if (g.isNotEmpty()) personen += Handelnde.Person(Handelnde.Gruppe.REGIERUNG, ogeRoute(p.id), p.name, g, kennung = "o:${p.id}")
        }
        var offen = emptyList<Kongress.Meldung>()
        var gesamt = 0
        state.copy?.let { repo ->
            runCatching { repo.investorDirectory() }
            val ml = repo.stand.value.meldungen.filter { it.elektronisch && it.datum >= jetzt - 365L * 86_400_000L }
            gesamt = ml.size
            val gelesen = ml.map { it to repo.remembered(it) }
            offen = gelesen.filter { it.second == null }.map { it.first }
            gelesen.filter { it.second != null }.groupBy { it.first.person }.forEach { (k, l) ->
                personen += Handelnde.Person(Handelnde.Gruppe.HAUS, CopyRouten.personOf(k), l.first().first.name, l.flatMap { it.second.orEmpty() }, kennung = "k:$k")
            }
        }
        val handel = Handelnde.tradesOf(personen, passt, jetzt)
        // Holdings only if the same person has not traded the security in the twelve months anyway
        val bestaende = state.regierung?.personen.orEmpty().filter { it.bestand != null }
            .mapNotNull { p -> Handelnde.holdingOf(Handelnde.Gruppe.REGIERUNG, CopyRouten.parseGovernment(p.id), p.name, p.bestand, passt, kennung = "r:${p.id}") }
            .filter { b -> handel.none { it.kennung == b.kennung } }
        runCatching { state.fetchSplits(listOf(symbol)) }
        val e = handel + bestaende + Handelnde.investorEntries(state.investoren, passt)
        Ergebnis(e, offen, gesamt)
    }
}

/// Who trades the security, on the security page: collapsed the tendency with the number of buyers and sellers, expanded
// each person with their transactions. A tap on a person opens their page. The card loads and computes, the
// lines come as items of the page (actorsListSection).
@Composable
// usWert: only for US securities can unread filings of the House of Representatives still contain transactions.
// imBlatt: the section is in the sheet „Wer handelt den Wert“ (Who trades the security) below the 90-day number; the heading then names the period.
internal fun ActorsSection(state: AppState, symbol: String, oeffnen: (String) -> Unit, usWert: Boolean = true, merker: SeitenMerker? = null, imBlatt: Boolean = false) {
    var e by remembered<HandelndeLader.Ergebnis?>(merker, "handelnde/$symbol/e") { null }
    var neu by remember { mutableIntStateOf(0) }
    var liest by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // Once per page, even without a result; new filings (neu > 0) recompute
    var geladen by remembered<Boolean>(merker, "handelnde/$symbol/geladen") { false }
    val scope = rememberCoroutineScope()
    LaunchedEffect(symbol, neu) {
        // Already loaded (page memo): recompute only after reading new filings
        if (neu == 0 && geladen) return@LaunchedEffect
        e = runCatching { HandelndeLader.loadFrom(state, symbol) }.getOrNull() ?: e
        geladen = true
    }
    val r = e
    val modell = remember(r, usWert, imBlatt) {
        // Nothing while loading; without known transactions only if unread filings can still bring some
        if (r == null || (r.eintraege.isEmpty() && (r.hausOffen.isEmpty() || !usWert))) null
        else actorsModel(state, r, oeffnen, scope, { liest }, { liest = it }, { neu++ }, imBlatt)
    }
    ModelOutput(merker, "handelnde", modell)
}

internal fun LazyListScope.actorsListSection(merker: SeitenMerker) {
    listSection(merker, "handelnde")
}

private fun actorsModel(
    state: AppState,
    r: HandelndeLader.Ergebnis,
    oeffnen: (String) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
    liest: () -> Pair<Int, Int>?,
    setLiest: (Pair<Int, Int>?) -> Unit,
    neuRechnen: () -> Unit,
    imBlatt: Boolean = false,
): ListenModell {
    // Cabinet secretaries, Fed governors and top officials with transactions in this security (since 5.91)
    val oge = r.eintraege.count { it.kennung.startsWith("o:") }
    val sortiert = r.eintraege.sortedWith(compareBy<Handelnde.Eintrag> { it.gruppe.ordinal }.thenByDescending { it.letzte }.thenByDescending { it.anteil })
    val zeilen = ArrayList<ZeilenDaten>()
    if (oge > 0) zeilen.add(ZeilenDaten("oge") { CopyNote(S.ogeTraded(oge)) })
    var gruppe: Handelnde.Gruppe? = null
    sortiert.forEachIndexed { i, x ->
        if (x.gruppe != gruppe) {
            gruppe = x.gruppe
            val name = overviewGroupName(x.gruppe)
            zeilen.add(
                ZeilenDaten("g${x.gruppe.ordinal}") {
                    Text(
                        name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp),
                    )
                },
            )
        }
        // Divider between two persons of the same group
        if (i > 0 && sortiert[i - 1].gruppe == x.gruppe) zeilen.add(ZeilenDaten("t$i-${x.kennung}") { SeparatorLine() })
        zeilen.add(
            ZeilenDaten("p$i-${x.kennung}") {
                ActorEntry(state, x) { oeffnen(if (x.gruppe == Handelnde.Gruppe.INVESTOR) CopyRouten.investor(x.schluessel) else x.schluessel) }
            },
        )
    }
    val b = r.bild
    val tendenz = when (b.tendenz) {
        Handelnde.Richtung.KAUF -> S.copyTendBuy to 1.0
        Handelnde.Richtung.VERKAUF -> S.copyTendSell to -1.0
        Handelnde.Richtung.GEMISCHT -> S.copyTendMixed to 0.0
        else -> null
    }
    val leer = r.eintraege.isEmpty()
    return ListenModell(
        titel = if (leer) "" else if (imBlatt) S.whZwoelfMonate else S.copyWhoTitle,
        gross = !imBlatt,
        kern = if (leer) null else KernZeile(
            listOf(
                KernTeil(
                    if (b.kaeufer > 0) Rest081Texte.t(if (b.kaeufer == 1) "wh.kauft1" else "wh.kauft", b.kaeufer.toString()) else S.coreBuyRatings(b.kaeufer),
                    if (b.kaeufer > 0) 1.0 else 0.0,
                ),
                KernTeil(S.coreSellRatings(b.verkaeufer), if (b.verkaeufer > 0) -1.0 else 0.0),
                KernTeil(S.coreHoldRatings(b.halten + b.gemischt)),
            ),
            // Tendency and source: the groups the numbers come from (Congress, Senate, government, investors)
            KernTeil(
                listOfNotNull(tendenz?.first, Verstaendnis081Texte.t("wh.quelle", r.eintraege.map { it.gruppe }.distinct().sortedBy { it.ordinal }.joinToString(", ") { overviewGroupName(it) })).joinToString(PUNKT),
                tendenz?.second ?: 0.0,
            ),
        ),
        zeilen = zeilen,
        immerZu = !leer,
        kopf = if (leer) { { Column { if (!imBlatt) SectionHeader(S.copyWhoTitle); CopyNote(S.copyWhoNone) } } } else null,
        nachspann = if (r.hausOffen.isEmpty()) null else {
            {
                // Still unread filings of the House of Representatives: read on tap, as on the own page
                Column {
                    CopyNote(S.copyWhoHouseOpen(r.hausOffen.size, r.hausGesamt))
                    val l = liest()
                    if (l != null) CopyNote(S.copyWhoHouseReading(l.first, l.second))
                    else ActionLineWide(S.copyWhoHouseLoad) {
                        val repo = state.copy ?: return@ActionLineWide
                        val offen = r.hausOffen
                        scope.launch {
                            setLiest(0 to offen.size)
                            var fertig = 0
                            offen.chunked(12).forEach { teil ->
                                repo.tradesOf(teil)
                                fertig += teil.size
                                setLiest(fertig to offen.size)
                            }
                            setLiest(null)
                            neuRechnen()
                        }
                    }
                }
            }
        },
    )
}

private fun overviewGroupName(g: Handelnde.Gruppe): String = when (g) {
    Handelnde.Gruppe.HAUS -> S.copyCongress
    Handelnde.Gruppe.SENAT -> S.copySenate
    Handelnde.Gruppe.REGIERUNG -> S.copyGovernment
    Handelnde.Gruppe.INVESTOR -> S.copyInvestors
}

@Composable
private fun ActorEntry(state: AppState, x: Handelnde.Eintrag, onClick: () -> Unit) {
    val signal = LocalSignal.current
    val firma = x.firma.takeIf { x.gruppe == Handelnde.Gruppe.INVESTOR && it.isNotBlank() }
    val unter = when {
        x.gruppe == Handelnde.Gruppe.INVESTOR -> listOfNotNull(
            investorChangeLabel(x.wandel),
            if (x.anteil > 0) S.copyWhoShare(Fmt.pct(x.anteil * 100)) else null,
            S.copyHoldingsAsOf(Fmt.date(Politik.dayOf(x.stichtag))),
        ).joinToString("  ")
        x.wandel != null -> S.copyHoldingsAsOf(Fmt.date(Politik.dayOf(x.stichtag)))
        else -> listOf(
            S.copyWhoTrades(x.kaeufe, x.verkaeufe),
            S.copyLast(Fmt.date(x.letzte)),
        ).joinToString("  ")
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PersonPicture(Fotos.von(state, x.kennung), x.name, size = 38)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NameText(x.name, style = MaterialTheme.typography.titleSmall)
            if (firma != null) Text(firma, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            DotSeparatedText(unter)
        }
        Spacer(Modifier.width(12.dp))
        val (t, farbe) = when (x.richtung) {
            Handelnde.Richtung.KAUF -> S.vdKaeufe1 to signal.up
            Handelnde.Richtung.VERKAUF -> S.copySell to signal.down
            Handelnde.Richtung.GEMISCHT -> S.copyWhoMixed to MaterialTheme.colorScheme.onSurfaceVariant
            Handelnde.Richtung.HALTEN -> S.copyWhoHolds to MaterialTheme.colorScheme.onSurfaceVariant
        }
        // Short tendency label on the right stays on one line
        Text(t, style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false)
    }
    // Each transaction with date and range, for investors the shares in the quarter
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    if (x.gruppe == Handelnde.Gruppe.INVESTOR && x.wandel != null) {
        val stichtag = Fmt.date(Politik.dayOf(x.stichtag))
        val vorher = x.stueckVorher
        val text = when {
            x.wandel == Investoren.Wandel.VERKAUFT && vorher != null -> S.copyWhoSharesGone(stichtag, Fmt.num(vorher, 0))
            x.wandel == Investoren.Wandel.NEU || vorher == null -> S.copyWhoSharesNew(stichtag, Fmt.num(x.stueck, 0), Fmt.compactDollar(x.wert))
            else -> S.copyWhoShares(stichtag, (if (x.stueck >= vorher) "+" else "−") + Fmt.num(kotlin.math.abs(x.stueck - vorher), 0),
                Fmt.num(x.stueck, 0), Fmt.compactDollar(x.wert))
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(start = 52.dp, top = 6.dp))
    }
    if (x.geschaefte.isNotEmpty()) {
        var alle by remember(x.schluessel) { mutableStateOf(false) }
        val gezeigt = if (alle) x.geschaefte else x.geschaefte.take(GESCHAEFTE_KURZ)
        // Date column as wide as the widest date in this font, so that with large system font it does not
        // stick into the column next to it
        val datumStil = MaterialTheme.typography.bodySmall
        val messer = androidx.compose.ui.text.rememberTextMeasurer()
        val dichte = androidx.compose.ui.platform.LocalDensity.current
        val datumBreite = remember(datumStil, dichte) {
            // Widest date of a year (in English the months have different lengths)
            val breitestes = (0 until 12).maxOf { m -> messer.measure(Fmt.date(1_798_243_200_000L + m * 2_629_800_000L), datumStil).size.width }
            with(dichte) { breitestes.toDp() } + 10.dp
        }
        Column(Modifier.fillMaxWidth().padding(start = 52.dp, top = 6.dp)) {
            gezeigt.forEach { g ->
                // One line per transaction: date, type, range; for options which one below it
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(Fmt.date(g.datum), style = datumStil, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.width(datumBreite))
                    FullText(
                        kindText(g.art),
                        style = MaterialTheme.typography.labelMedium,
                        color = when { g.kauf -> signal.up; g.verkauf -> signal.down; else -> grau },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    // The range is one amount, it stays on one line
                    Text(spreadOf(g.von, g.bis), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
                }
                optionDetailsText(g)?.let { o ->
                    FullText(o, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = datumBreite, bottom = 2.dp))
                }
            }
            if (x.geschaefte.size > GESCHAEFTE_KURZ) {
                Text(
                    if (alle) S.copyWhoWeniger else S.copyWhoAll(x.geschaefte.size),
                    style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                    modifier = Modifier.textClick(0.dp) { alle = !alle }.padding(vertical = 6.dp),
                )
            }
        }
    }
    }
}

// This many transactions are under a person before „Alle zeigen“ (Show all) comes.
private const val GESCHAEFTE_KURZ = 5

private fun investorChangeLabel(w: Investoren.Wandel?): String? = when (w) {
    Investoren.Wandel.NEU -> S.copyWhoNewPos
    Investoren.Wandel.ERHOEHT -> S.copyWhoIncreased
    Investoren.Wandel.VERRINGERT -> S.copyWhoReduced
    Investoren.Wandel.VERKAUFT -> S.copyWhoSoldOut
    Investoren.Wandel.GLEICH -> S.copyWhoUnchanged
    null -> null
}
