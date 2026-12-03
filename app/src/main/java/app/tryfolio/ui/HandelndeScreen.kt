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

// Wer einen Wert handelt: Abgeordnete, Senatoren, Regierungsmitglieder und Investoren, und ob sie eher kaufen
// oder verkaufen. Die Wertpapierseite nutzt HandelndeAbschnitt, im Hintergrund und im Blatt hinter der Kongress-Zeile.

internal object HandelndeLader {

    data class Ergebnis(val eintraege: List<Handelnde.Eintrag>, val hausOffen: List<Kongress.Meldung>, val hausGesamt: Int) {
        val bild: Handelnde.Bild get() = Handelnde.bild(eintraege)
    }

    // Senat und Regierung aendern sich nur mit einer neuen Fassung der App, daher einmal aufbereitet.
    @Volatile private var fest: Pair<Any?, List<Handelnde.Person>>? = null

    private fun festePersonen(state: AppState): List<Handelnde.Person> {
        val schluessel = state.senat to state.regierung
        fest?.takeIf { it.first == schluessel }?.let { return it.second }
        val l = ArrayList<Handelnde.Person>()
        state.senat?.meldungen?.groupBy { it.person }?.forEach { (k, ml) ->
            val name = ml.maxBy { Politik.tag(it.eingang) }.name
            l += Handelnde.Person(Handelnde.Gruppe.SENAT, CopyRouten.senator(k), name,
                ml.filter { !it.papier }.flatMap { m -> m.geschaefte.map { Politik.geschaeft(it, Politik.tag(m.eingang)) } }, kennung = "n:$k")
        }
        state.regierung?.personen?.forEach { p ->
            if (p.meldungen.isNotEmpty()) l += Handelnde.Person(Handelnde.Gruppe.REGIERUNG, CopyRouten.regierung(p.id), p.name, Politik.daten(p).flatMap { it.second.orEmpty() }, kennung = "r:${p.id}")
        }
        fest = schluessel to l
        return l
    }

    // Kuerzel aus den Meldungen, die zu symbol gehoeren: der Wert selbst und seine anderen Notierungen.
    fun passt(symbol: String): (String) -> Boolean {
        val symbole = setOf(symbol) + Gleichwerte.familien.value[symbol].orEmpty()
        return { k -> CopyRouten.symbol(k) in symbole }
    }

    // Vom Repraesentantenhaus zaehlen die schon gelesenen Meldungen der letzten zwoelf Monate (auf dem Geraet
    // gemerkt); hausOffen sind die noch ungelesenen.
    suspend fun laden(state: AppState, symbol: String): Ergebnis = withContext(Dispatchers.Default) {
        val passt = passt(symbol)
        val jetzt = System.currentTimeMillis()
        val personen = ArrayList(festePersonen(state))
        // Weitere Regierungsmitglieder (seit 5.91): nur schon gelesene Meldungen vom Geraet, ohne Abruf
        (state.ogeRegierung.value ?: runCatching { state.ogeLaden(netz = false) }.getOrNull())?.personen?.forEach { p ->
            val g = app.tryfolio.market.RegierungOge.geschaefte(p)
            if (g.isNotEmpty()) personen += Handelnde.Person(Handelnde.Gruppe.REGIERUNG, ogeRoute(p.id), p.name, g, kennung = "o:${p.id}")
        }
        var offen = emptyList<Kongress.Meldung>()
        var gesamt = 0
        state.copy?.let { repo ->
            runCatching { repo.verzeichnis() }
            val ml = repo.stand.value.meldungen.filter { it.elektronisch && it.datum >= jetzt - 365L * 86_400_000L }
            gesamt = ml.size
            val gelesen = ml.map { it to repo.gemerkt(it) }
            offen = gelesen.filter { it.second == null }.map { it.first }
            gelesen.filter { it.second != null }.groupBy { it.first.person }.forEach { (k, l) ->
                personen += Handelnde.Person(Handelnde.Gruppe.HAUS, CopyRouten.person(k), l.first().first.name, l.flatMap { it.second.orEmpty() }, kennung = "k:$k")
            }
        }
        val handel = Handelnde.geschaefte(personen, passt, jetzt)
        // Bestand nur, wenn dieselbe Person den Wert nicht ohnehin in den zwoelf Monaten gehandelt hat
        val bestaende = state.regierung?.personen.orEmpty().filter { it.bestand != null }
            .mapNotNull { p -> Handelnde.bestand(Handelnde.Gruppe.REGIERUNG, CopyRouten.regierung(p.id), p.name, p.bestand, passt, kennung = "r:${p.id}") }
            .filter { b -> handel.none { it.kennung == b.kennung } }
        runCatching { state.splitsHolen(listOf(symbol)) }
        val e = handel + bestaende + Handelnde.investoren(state.investoren, passt)
        Ergebnis(e, offen, gesamt)
    }
}

/// Wer den Wert handelt, auf der Wertpapierseite: zugeklappt die Tendenz mit der Zahl der Kaeufer und Verkaeufer, aufgeklappt
// jede Person mit ihren Geschaeften. Ein Tipp auf eine Person oeffnet ihre Seite. Die Karte laedt und rechnet, die
// Zeilen kommen als Eintraege der Seite (handelndeAbschnitt).
@Composable
// usWert: Nur bei US-Werten koennen ungelesene Meldungen des Repraesentantenhauses noch Geschaefte enthalten.
// imBlatt: Der Abschnitt steht im Blatt „Wer handelt den Wert“ unter der 90-Tage-Zahl; die Ueberschrift nennt dann den Zeitraum.
internal fun HandelndeAbschnitt(state: AppState, symbol: String, oeffnen: (String) -> Unit, usWert: Boolean = true, merker: SeitenMerker? = null, imBlatt: Boolean = false) {
    var e by gemerkt<HandelndeLader.Ergebnis?>(merker, "handelnde/$symbol/e") { null }
    var neu by remember { mutableIntStateOf(0) }
    var liest by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // Einmal je Seite, auch ohne Ergebnis; neue Meldungen (neu > 0) rechnen wieder
    var geladen by gemerkt<Boolean>(merker, "handelnde/$symbol/geladen") { false }
    val scope = rememberCoroutineScope()
    LaunchedEffect(symbol, neu) {
        // Schon geladen (Merker der Seite): erst nach dem Lesen neuer Meldungen wieder rechnen
        if (neu == 0 && geladen) return@LaunchedEffect
        e = runCatching { HandelndeLader.laden(state, symbol) }.getOrNull() ?: e
        geladen = true
    }
    val r = e
    val modell = remember(r, usWert, imBlatt) {
        // Waehrend des Ladens nichts; ohne bekannte Geschaefte nur, wenn ungelesene Meldungen noch welche bringen koennen
        if (r == null || (r.eintraege.isEmpty() && (r.hausOffen.isEmpty() || !usWert))) null
        else handelndeModell(state, r, oeffnen, scope, { liest }, { liest = it }, { neu++ }, imBlatt)
    }
    ModellAusgabe(merker, "handelnde", modell)
}

internal fun LazyListScope.handelndeAbschnitt(merker: SeitenMerker) {
    listenAbschnitt(merker, "handelnde")
}

private fun handelndeModell(
    state: AppState,
    r: HandelndeLader.Ergebnis,
    oeffnen: (String) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
    liest: () -> Pair<Int, Int>?,
    setLiest: (Pair<Int, Int>?) -> Unit,
    neuRechnen: () -> Unit,
    imBlatt: Boolean = false,
): ListenModell {
    // Minister, Fed-Gouverneure und Spitzenbeamte mit Geschaeften in diesem Wert (seit 5.91)
    val oge = r.eintraege.count { it.kennung.startsWith("o:") }
    val sortiert = r.eintraege.sortedWith(compareBy<Handelnde.Eintrag> { it.gruppe.ordinal }.thenByDescending { it.letzte }.thenByDescending { it.anteil })
    val zeilen = ArrayList<ZeilenDaten>()
    if (oge > 0) zeilen.add(ZeilenDaten("oge") { CopyHinweis(S.ogeGehandelt(oge)) })
    var gruppe: Handelnde.Gruppe? = null
    sortiert.forEachIndexed { i, x ->
        if (x.gruppe != gruppe) {
            gruppe = x.gruppe
            val name = gruppenName(x.gruppe)
            zeilen.add(
                ZeilenDaten("g${x.gruppe.ordinal}") {
                    Text(
                        name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp),
                    )
                },
            )
        }
        // Trennlinie zwischen zwei Personen derselben Gruppe
        if (i > 0 && sortiert[i - 1].gruppe == x.gruppe) zeilen.add(ZeilenDaten("t$i-${x.kennung}") { Trennlinie() })
        zeilen.add(
            ZeilenDaten("p$i-${x.kennung}") {
                HandelndeEintrag(state, x) { oeffnen(if (x.gruppe == Handelnde.Gruppe.INVESTOR) CopyRouten.investor(x.schluessel) else x.schluessel) }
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
                    if (b.kaeufer > 0) Rest081Texte.t(if (b.kaeufer == 1) "wh.kauft1" else "wh.kauft", b.kaeufer.toString()) else S.kernKaufen(b.kaeufer),
                    if (b.kaeufer > 0) 1.0 else 0.0,
                ),
                KernTeil(S.kernVerkaufen(b.verkaeufer), if (b.verkaeufer > 0) -1.0 else 0.0),
                KernTeil(S.kernHalten(b.halten + b.gemischt)),
            ),
            // Tendenz und Quelle: die Gruppen, aus denen die Zahlen stammen (Kongress, Senat, Regierung, Investoren)
            KernTeil(
                listOfNotNull(tendenz?.first, Verstaendnis081Texte.t("wh.quelle", r.eintraege.map { it.gruppe }.distinct().sortedBy { it.ordinal }.joinToString(", ") { gruppenName(it) })).joinToString(PUNKT),
                tendenz?.second ?: 0.0,
            ),
        ),
        zeilen = zeilen,
        immerZu = !leer,
        kopf = if (leer) { { Column { if (!imBlatt) SectionHeader(S.copyWhoTitle); CopyHinweis(S.copyWhoNone) } } } else null,
        nachspann = if (r.hausOffen.isEmpty()) null else {
            {
                // Noch ungelesene Meldungen des Repraesentantenhauses: auf Tipp lesen, wie auf der eigenen Seite
                Column {
                    CopyHinweis(S.copyWhoHouseOpen(r.hausOffen.size, r.hausGesamt))
                    val l = liest()
                    if (l != null) CopyHinweis(S.copyWhoHouseReading(l.first, l.second))
                    else ActionLineWide(S.copyWhoHouseLoad) {
                        val repo = state.copy ?: return@ActionLineWide
                        val offen = r.hausOffen
                        scope.launch {
                            setLiest(0 to offen.size)
                            var fertig = 0
                            offen.chunked(12).forEach { teil ->
                                repo.geschaefte(teil)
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

private fun gruppenName(g: Handelnde.Gruppe): String = when (g) {
    Handelnde.Gruppe.HAUS -> S.copyCongress
    Handelnde.Gruppe.SENAT -> S.copySenate
    Handelnde.Gruppe.REGIERUNG -> S.copyGovernment
    Handelnde.Gruppe.INVESTOR -> S.copyInvestors
}

@Composable
private fun HandelndeEintrag(state: AppState, x: Handelnde.Eintrag, onClick: () -> Unit) {
    val signal = LocalSignal.current
    val firma = x.firma.takeIf { x.gruppe == Handelnde.Gruppe.INVESTOR && it.isNotBlank() }
    val unter = when {
        x.gruppe == Handelnde.Gruppe.INVESTOR -> listOfNotNull(
            wandelText(x.wandel),
            if (x.anteil > 0) S.copyWhoShare(Fmt.pct(x.anteil * 100)) else null,
            S.copyHoldingsAsOf(Fmt.date(Politik.tag(x.stichtag))),
        ).joinToString(" · ")
        x.wandel != null -> S.copyHoldingsAsOf(Fmt.date(Politik.tag(x.stichtag)))
        else -> listOf(
            S.copyWhoTrades(x.kaeufe, x.verkaeufe),
            S.copyLast(Fmt.date(x.letzte)),
        ).joinToString(" · ")
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PersonBild(Fotos.von(state, x.kennung), x.name, size = 38)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NamenText(x.name, style = MaterialTheme.typography.titleSmall)
            if (firma != null) Text(firma, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PunktText(unter)
        }
        Spacer(Modifier.width(12.dp))
        val (t, farbe) = when (x.richtung) {
            Handelnde.Richtung.KAUF -> S.vdKaeufe1 to signal.up
            Handelnde.Richtung.VERKAUF -> S.copySell to signal.down
            Handelnde.Richtung.GEMISCHT -> S.copyWhoMixed to MaterialTheme.colorScheme.onSurfaceVariant
            Handelnde.Richtung.HALTEN -> S.copyWhoHolds to MaterialTheme.colorScheme.onSurfaceVariant
        }
        // Tendenz-Kurzlabel rechts bleibt einzeilig
        Text(t, style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false)
    }
    // Jedes Geschaeft mit Datum und Spanne, bei Investoren die Stueck im Quartal
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    if (x.gruppe == Handelnde.Gruppe.INVESTOR && x.wandel != null) {
        val stichtag = Fmt.date(Politik.tag(x.stichtag))
        val vorher = x.stueckVorher
        val text = when {
            x.wandel == Investoren.Wandel.VERKAUFT && vorher != null -> S.copyWhoStueckWeg(stichtag, Fmt.num(vorher, 0))
            x.wandel == Investoren.Wandel.NEU || vorher == null -> S.copyWhoStueckNeu(stichtag, Fmt.num(x.stueck, 0), Fmt.dollarKompakt(x.wert))
            else -> S.copyWhoStueck(stichtag, (if (x.stueck >= vorher) "+" else "−") + Fmt.num(kotlin.math.abs(x.stueck - vorher), 0),
                Fmt.num(x.stueck, 0), Fmt.dollarKompakt(x.wert))
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(start = 52.dp, top = 6.dp))
    }
    if (x.geschaefte.isNotEmpty()) {
        var alle by remember(x.schluessel) { mutableStateOf(false) }
        val gezeigt = if (alle) x.geschaefte else x.geschaefte.take(GESCHAEFTE_KURZ)
        // Datumsspalte so breit wie das breiteste Datum in dieser Schrift, damit es bei grosser Systemschrift
        // nicht in die Spalte daneben ragt
        val datumStil = MaterialTheme.typography.bodySmall
        val messer = androidx.compose.ui.text.rememberTextMeasurer()
        val dichte = androidx.compose.ui.platform.LocalDensity.current
        val datumBreite = remember(datumStil, dichte) {
            // Breitestes Datum eines Jahres (im Englischen haben die Monate verschiedene Laengen)
            val breitestes = (0 until 12).maxOf { m -> messer.measure(Fmt.date(1_798_243_200_000L + m * 2_629_800_000L), datumStil).size.width }
            with(dichte) { breitestes.toDp() } + 10.dp
        }
        Column(Modifier.fillMaxWidth().padding(start = 52.dp, top = 6.dp)) {
            gezeigt.forEach { g ->
                // Eine Zeile je Geschaeft: Datum, Art, Spanne; bei Optionen darunter welche
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(Fmt.date(g.datum), style = datumStil, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.width(datumBreite))
                    VollText(
                        artText(g.art),
                        style = MaterialTheme.typography.labelMedium,
                        color = when { g.kauf -> signal.up; g.verkauf -> signal.down; else -> grau },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    // Spanne ist ein Betrag, er bleibt in einer Zeile
                    Text(spanne(g.von, g.bis), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
                }
                optionText(g)?.let { o ->
                    VollText(o, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = datumBreite, bottom = 2.dp))
                }
            }
            if (x.geschaefte.size > GESCHAEFTE_KURZ) {
                Text(
                    if (alle) S.copyWhoWeniger else S.copyWhoAlle(x.geschaefte.size),
                    style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                    modifier = Modifier.textKlick(0.dp) { alle = !alle }.padding(vertical = 6.dp),
                )
            }
        }
    }
    }
}

// So viele Geschaefte stehen unter einer Person, bevor „Alle zeigen“ kommt.
private const val GESCHAEFTE_KURZ = 5

private fun wandelText(w: Investoren.Wandel?): String? = when (w) {
    Investoren.Wandel.NEU -> S.copyWhoNewPos
    Investoren.Wandel.ERHOEHT -> S.copyWhoIncreased
    Investoren.Wandel.VERRINGERT -> S.copyWhoReduced
    Investoren.Wandel.VERKAUFT -> S.copyWhoSoldOut
    Investoren.Wandel.GLEICH -> S.copyWhoUnchanged
    null -> null
}
