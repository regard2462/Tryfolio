package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalScrollMaus
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.TxType
import app.tryfolio.engine.Vergleichsrechnung
import app.tryfolio.engine.Zeitraum
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.Investoren
import app.tryfolio.market.Kongress
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Reihe
import app.tryfolio.market.Portfolioverlauf.Waehrung
import app.tryfolio.market.Strategien
import app.tryfolio.market.Symbols
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

// Zeitraeume des Portfoliographen in Tagen; 0 = alles, YTD = Jahr bis heute.
enum class VerlaufZeitraum(val tage: Int) { M1(30), M3(91), M6(182), YTD(-1), J1(365), J3(1096), J5(1826), MAX(0) }

// Zeitraum in Tagen zum Datum heute; bei YTD die Tage seit dem Jahresanfang.
fun VerlaufZeitraum.tageAktuell(heute: java.time.LocalDate = java.time.LocalDate.now()): Int =
    if (this == VerlaufZeitraum.YTD) ytdTage(heute) else tage

// Vergangene Tage seit dem 1. Januar, mindestens 1, weil 0 „alles“ bedeutet.
internal fun ytdTage(heute: java.time.LocalDate): Int = heute.dayOfYear

// Laedt Portfolioverlaeufe fuer den Graphen und den Vergleich. Schluessel wie beim Folgen: „m:“ Massstab
// (Index oder Welt-ETF), „i:“ Investor, „s:“ Strategie, „k:“ Abgeordnete(r). Ergebnisse bleiben drei Stunden im
// Speicher; die Auswahl der Vergleiche gilt fuer alle Seiten, bis man sie aendert.
object VerlaufLader {

    private val cache = ConcurrentHashMap<String, Pair<Long, Pair<Reihe, Waehrung>>>()
    private val kongressCache = ConcurrentHashMap<String, Pair<Long, Portfolioverlauf.KongressVerlauf>>()
    private val gleichzeitig = Semaphore(4)
    private const val HALTBAR = 3 * 3_600_000L
    // Hoechstens so viele Werte mit Kursen im Verlauf einer Person.
    private const val MAX_WERTE = 80
    private val PRAESIDENT: String get() = "r:" + app.tryfolio.market.RegierungOge.amt.praesidentId

    // Praesident: vorberechneter Verlauf aus allen gemeldeten Geschaeften, vom Stichtag bis heute mit den
    // Kursen des Bestands fortgeschrieben (je 20 Werte eine Abfrage, die Werte mit 95 Prozent des Bestands).
    // Null ohne mitgelieferte Datei; dann rechnet die App wie bei den Abgeordneten.
    private suspend fun praesident(state: AppState): Portfolioverlauf.KongressVerlauf? {
        val d = state.praesident ?: return null
        val werte = app.tryfolio.market.Praesident.fortschreibWerte(d)
        val heute = Portfolioverlauf.tag(System.currentTimeMillis())
        val bereich = app.tryfolio.market.Praesident.zeitraum(d.tage.last(), heute)
        val intervall = app.tryfolio.market.Praesident.intervall(d.tage.last(), heute)
        val kurse = HashMap<String, List<Candle>>()
        coroutineScope {
            werte.chunked(20).map { teil -> async { gleichzeitig.withPermit { state.schlusskurse(teil, bereich, intervall) } } }.awaitAll()
        }.forEach { kurse.putAll(it) }
        val gehalten = d.copy(bestand = d.bestand.filter { it.k in werte })
        val reihe = app.tryfolio.market.Praesident.reihe(d) + app.tryfolio.market.Praesident.fortschreiben(gehalten, kurse)
        val z = d.zahlen
        fun n(x: Int) = Fmt.num(x.toDouble(), 0)
        fun wennDa(x: Int) = if (x > 0) n(x) else null
        val v = Portfolioverlauf.KongressVerlauf(
            reihe, app.tryfolio.market.Praesident.handel(d), z.ohneKurs, z.ohneBestand, d.bestand.map { it.k to it.g },
            hinweis = S.pvNotePresident(
                n(z.geschaefte), n(z.jahresmeldung), n(z.einzelmeldungen), n(z.eingerechnet), n(z.werte), n(z.anleihen),
                Fmt.pct(d.anleihen * 100, 0), wennDa(z.ohneKuerzel), wennDa(z.ohneKurs), wennDa(z.ohneBestand),
                Fmt.date(Portfolioverlauf.iso(d.stichtag)),
            ),
        )
        kongressCache[PRAESIDENT] = System.currentTimeMillis() to v
        cache["k:$PRAESIDENT"] = System.currentTimeMillis() to (v.reihe to Waehrung.USD)
        return v
    }

    // Zuletzt gewaehlte Vergleiche (fuer die naechste Seite).
    var zuletzt: List<String> = listOf("m:msci")

    data class Wahl(val schluessel: String, val name: String, val unter: String)

    // Was sich vergleichen laesst, in Gruppen: Massstaebe, Investoren, Strategien, gefolgte Abgeordnete.
    fun kandidaten(state: AppState, gefolgt: Set<String>): List<Pair<String, List<Wahl>>> {
        val de = I18n.lang == Lang.DE
        val personen = gefolgt.filter { it.startsWith("k:") || it.startsWith("n:") || it.startsWith("r:") }.map { Wahl(it, name(state, it), "") }
        val depot = if (state.account.value.positions.isNotEmpty() || state.account.value.transactions.any { it.type == TxType.BUY })
            S.ptYourDepot to listOf(Wahl(DEPOT, S.ptYourDepot, S.pvDepotSub)) else null
        return listOfNotNull(
            depot,
            S.pvGroupIndex to Portfolioverlauf.MASSSTAEBE.map { Wahl("m:" + it.id, S.ptBenchName(it.schluessel), it.symbol) },
            S.copyInvestors to state.investoren.filter { it.id in state.verlaeufe.investoren }.map { Wahl("i:" + it.id, it.name, it.firma) },
            S.copyStrategies to Strategien.alle.map { Wahl("s:" + it.id, if (de) it.nameDe else it.nameEn, "") },
            if (personen.isEmpty()) null else S.pvGroupMembers to personen,
        )
    }

    // Schluessel des eigenen Depots.
    const val DEPOT = "d:depot"

    fun name(state: AppState, schluessel: String): String {
        val id = schluessel.substringAfter(':')
        return when (schluessel.substringBefore(':')) {
            "d" -> S.ptYourDepot
            "m" -> Portfolioverlauf.MASSSTAEBE.firstOrNull { it.id == id }?.let { S.ptBenchName(it.schluessel) }
            "i" -> state.investoren.firstOrNull { it.id == id }?.name
            "s" -> Strategien.finde(id)?.let { if (I18n.lang == Lang.DE) it.nameDe else it.nameEn }
            "n" -> state.senat?.meldungen?.firstOrNull { it.person == id }?.name
            "r" -> state.regierung?.personen?.firstOrNull { it.id == id }?.name
            "k" -> state.copy?.stand?.value?.meldungen?.firstOrNull { it.person == id }?.name
                ?: id.split('|').let { "${it.getOrElse(1) { "" }.substringBefore(' ')} ${it[0]}".trim() }
            "a" -> VergleichZiele.namen[schluessel] ?: Symbols.name(id)
            "l" -> Vergleichsrechnung.laborRegel(id)?.let { regelName(it) }
            else -> null
        } ?: id
    }

    // Zahl der eingerechneten Geschaefte einer Person aus dem Verlaufscache (k-Schluessel ohne Praefix gespeichert).
    fun geschaefte(schluessel: String): Int? =
        kongressCache[if (schluessel.startsWith("k:")) schluessel.substringAfter(':') else schluessel]?.second?.handel?.size

    // Wie reihe, Massstaebe aber in der Aufloesung der Depotkurve: bei einem jungen Depot Kurse alle 30
    // Minuten statt einmal am Tag, damit der Vergleich so fein ist wie das Depot.
    suspend fun reiheWieDepot(state: AppState, schluessel: String): Pair<Reihe, Waehrung>? {
        if (!schluessel.startsWith("m:")) return reihe(state, schluessel)
        // Ab einem Jahr kaeme die Depotaufloesung als Wochenkerzen mit Sonntagsdatum, die auf der Handelszeit-Achse
        // wegfallen; dann die Tageskurse wie bei den anderen Vergleichen.
        val ersterKauf = app.tryfolio.engine.Trading.firstPurchase(state.account.value)
        if (ersterKauf <= 0L || System.currentTimeMillis() - ersterKauf > 370L * 86_400_000L) return reihe(state, schluessel)
        val k = "$schluessel#depot"
        val m = Portfolioverlauf.MASSSTAEBE.firstOrNull { it.id == schluessel.substringAfter(':') } ?: return null
        cache[k]?.takeIf { System.currentTimeMillis() - it.first < 15 * 60_000L }?.let { return mitLivePunkt(state, m.symbol, it.second) }
        val kerzen = state.benchmarkSeries(m.symbol, app.tryfolio.data.Range.MAX)
        // Feine Kerzen bleiben fein (kein Zusammenfassen je Tag), sonst hat ein junges Depot keine Vergleichslinie
        val r = Portfolioverlauf.ausKerzen(kerzen).takeIf { it.size >= 2 }?.let { it to Waehrung.EUR } ?: return reihe(state, schluessel)
        cache[k] = System.currentTimeMillis() to r
        return mitLivePunkt(state, m.symbol, r)
    }

    // Die Vergleichslinie reicht wie die Depotlinie bis zum laufenden Kurs (gemerkte Reihen sind bis zu 15 Minuten alt)
    private suspend fun mitLivePunkt(state: AppState, symbol: String, r: Pair<Reihe, Waehrung>): Pair<Reihe, Waehrung> {
        val q = state.quotes.value[symbol] ?: runCatching { state.market.refreshOne(symbol) }.getOrNull() ?: return r
        val jetzt = System.currentTimeMillis()
        val neu = app.tryfolio.engine.Runde9bLogik.reiheMitLivePunkt(
            r.first, q.price, q.marketTime.takeIf { it > 0 } ?: q.updatedAt, jetzt, state.marketOpen(symbol, null),
        )
        return if (neu === r.first) r else neu to r.second
    }

    suspend fun reihe(state: AppState, schluessel: String): Pair<Reihe, Waehrung>? {
        // das eigene Depot aendert sich mit jedem Kauf: nur fuenf Minuten merken
        val haltbar = if (schluessel == DEPOT) 5 * 60_000L else HALTBAR
        cache[schluessel]?.takeIf { System.currentTimeMillis() - it.first < haltbar }?.let { return it.second }
        val id = schluessel.substringAfter(':')
        val r: Pair<Reihe, Waehrung>? = when (schluessel.substringBefore(':')) {
            "m" -> Portfolioverlauf.MASSSTAEBE.firstOrNull { it.id == id }?.let { m ->
                // Euro-Kurse; die Tageskurse der Kursliste (zum heutigen Kurs umgerechnet) haben dieselben Veraenderungen
                val kurse = state.kurseNativ(m.symbol).ifEmpty { state.dailyCloses(m.symbol) }
                Portfolioverlauf.ausKursen(kurse).takeIf { it.size >= 2 }?.let { it to Waehrung.EUR }
            }
            "i" -> investor(state, id)?.let { it to Waehrung.USD }
            "s" -> strategie(state, id)?.let { it to Waehrung.EUR }
            "k" -> kongress(state, id)?.reihe?.takeIf { it.size >= 2 }?.let { it to Waehrung.USD }
            "n" -> state.senat?.meldungen?.filter { it.person == id }?.takeIf { it.isNotEmpty() }?.let { m ->
                kongress(state, schluessel, app.tryfolio.market.Politik.daten(m).flatMap { it.second.orEmpty() })?.reihe?.takeIf { it.size >= 2 }?.let { it to Waehrung.USD }
            }
            "r" -> state.regierung?.personen?.firstOrNull { it.id == id }?.let { p ->
                kongress(state, schluessel, app.tryfolio.market.Politik.daten(p).flatMap { it.second.orEmpty() })?.reihe?.takeIf { it.size >= 2 }?.let { it to Waehrung.USD }
            }
            "a" -> aktie(state, id)
            "d" -> depot(state)?.let { it to Waehrung.EUR }
            else -> null
        }
        if (r != null) cache[schluessel] = System.currentTimeMillis() to r
        return r
    }

    // Mitgelieferte Reihe in Dollar, danach mit den zehn groessten Aktien des letzten Quartals fortgeschrieben.
    suspend fun investor(state: AppState, id: String): Reihe? {
        val v = state.verlaeufe.investoren[id] ?: return null
        val reihe = v.usd.takeIf { it.size >= 2 } ?: return null
        if (System.currentTimeMillis() - reihe.last().first < 4 * 86_400_000L) return reihe
        val inv = state.investoren.firstOrNull { it.id == id } ?: return reihe
        val q = inv.aktuell ?: return reihe
        val gewichte = Investoren.gewichte(inv, 10).map { CopyRouten.symbol(it.first) to it.second }
        val kurse = coroutineScope { gewichte.map { (s, _) -> async { gleichzeitig.withPermit { s to state.kurseNativ(s) } } }.awaitAll() }.toMap()
        return Portfolioverlauf.fortschreiben(reihe, Portfolioverlauf.iso(q.stichtag), gewichte, kurse)
    }

    // Zeitgewichteter Verlauf des eigenen Depots ueber seine ganze Zeit: Wertpapiere zu echten Kursen,
    // Kaeufe und Verkaeufe veraendern den Verlauf nicht; in Euro, von 100 an.
    suspend fun depot(state: AppState): Reihe? {
        val parts = state.portfolioParts(app.tryfolio.data.Range.MAX) ?: return null
        val v = state.valuation.value
        val jetzt = System.currentTimeMillis()
        var werte = parts.raw.candles.map { it.t to it.close }
        if (v.positions.isNotEmpty() && v.securities > 0 && (werte.lastOrNull()?.first ?: 0L) < jetzt - 60_000L) werte = werte + (jetzt to v.securities)
        if (werte.size < 2) return null
        return app.tryfolio.engine.PortfolioTools.timeWeighted(werte, parts.flows).map { it.first to 100.0 + it.second }
            .takeIf { it.size >= 2 }
    }

    suspend fun strategie(state: AppState, id: String): Reihe? {
        val s = Strategien.finde(id) ?: return null
        val reihen = coroutineScope { s.anteile.map { (sym, _) -> async { sym to state.dailyGesamt(sym) } }.awaitAll() }.toMap()
        return Strategien.kennzahlen(reihen, s.anteile, System.currentTimeMillis())?.verlauf?.map { it.first to it.second * 100 }
    }

    // Aktie oder ETF als Vergleichsreihe: in Dollar aus den nativen Kursen, sonst aus den Euro-Tageskursen
    // zum heutigen Kurs, deren Veraenderungen denen der Handelswaehrung folgen.
    suspend fun aktie(state: AppState, symbol: String): Pair<Reihe, Waehrung>? {
        val waehrung = runCatching { state.market.refreshOne(symbol)?.nativeCurrency }.getOrNull()
        val (kerzen, w) = when (waehrung) {
            "USD" -> state.kurseNativGesamt(symbol) to Waehrung.USD
            "EUR" -> state.kurseNativGesamt(symbol) to Waehrung.EUR
            else -> state.dailyGesamt(symbol) to Waehrung.EUR
        }
        return Portfolioverlauf.ausKursen(kerzen).takeIf { it.size >= 2 }?.let { it to w }
    }

    // Verlauf aus allen gemeldeten Geschaeften einer Person (Verzeichnis des laufenden und des Vorjahres).
    suspend fun kongress(state: AppState, schluessel: String, geschaefte: List<Kongress.Geschaeft>? = null): Portfolioverlauf.KongressVerlauf? {
        kongressCache[schluessel]?.takeIf { System.currentTimeMillis() - it.first < HALTBAR }?.let { return it.second }
        if (schluessel == PRAESIDENT) praesident(state)?.let { return it }
        val meldungen: List<List<Kongress.Geschaeft>> = if (geschaefte != null) listOf(geschaefte) else run {
            val repo = state.copy ?: return null
            if (repo.stand.value.meldungen.isEmpty()) runCatching { repo.verzeichnis() }
            // Meldetag ist der Tag der Einreichung; das Notification Date der Zeile liegt meist beim Handelstag (Runde 13, 2514)
            // Das Verzeichnis des Netzes reicht nur auf das laufende und das Vorjahr zurueck: aeltere Meldungen im Fenster
            // (Jahr davor, Papiermeldungen von Wied aus dem Dezember 2024) kommen aus der mitgelieferten Datei.
            val imVerzeichnis = repo.meldungenVon(schluessel, tage = 800)
            val bekannt = imVerzeichnis.map { it.docId }.toSet()
            val schwelle = System.currentTimeMillis() - 800L * 86_400_000L
            val ausLieferung = state.haus?.meldungen.orEmpty().filter { it.person == schluessel && it.docId !in bekannt && it.datum >= schwelle }
            repo.geschaefte(imVerzeichnis + ausLieferung).map { (m, g) ->
                g.orEmpty().map { if (it.eingereicht > 0 || m.datum <= 0) it else it.copy(eingereicht = m.datum) }
            }
        }
        val roh = meldungen.map { m -> m.flatMap { Portfolioverlauf.handelAlle(it) } }
        val handel = Portfolioverlauf.ohneDoppelte(roh)
        // Gemeldete Geschaefte ohne doppelt eingereichte; die Option einer Ausuebung ist kein eigenes Geschaeft
        val gemeldet = meldungen.sumOf { it.size } - (roh.sumOf { m -> m.count { !it.ausuebung } } - handel.count { !it.ausuebung })
        if (handel.isEmpty()) return null
        // Bei sehr vielen Werten nur die meistgehandelten mit Kursen, der Rest zaehlt als ohne Kurs
        val werte = handel.groupBy { it.kuerzel }.map { (k, l) -> k to l.sumOf { it.betrag } }.sortedByDescending { it.second }.take(MAX_WERTE).map { it.first }
        val kurse = coroutineScope {
            werte.map { k -> async { gleichzeitig.withPermit { k to state.kurseNativ(CopyRouten.symbol(k)) } } }.awaitAll()
        }.toMap()
        val jetztMs = System.currentTimeMillis()
        val v0 = (Portfolioverlauf.kongress(handel, kurse, jetztMs) ?: return null).copy(gemeldet = gemeldet)
        // Dasselbe Depot, wenn man erst am Tag der Meldung kauft und verkauft
        val spaet = handel.map { h -> if (h.gemeldet > h.t) h.copy(t = h.gemeldet) else h }
        val v = if (spaet == handel) v0.copy(abMeldung = v0.reihe) else v0.copy(abMeldung = Portfolioverlauf.kongress(spaet, kurse, jetztMs)?.reihe.orEmpty())
        kongressCache[schluessel] = System.currentTimeMillis() to v
        cache["k:$schluessel"] = System.currentTimeMillis() to (v.reihe to Waehrung.USD)
        return v
    }
}

// Kauf- und Verkaufsmarken aus den Geschaeften eines Abgeordneten: je Tag und Richtung eine Marke, Teilverkaeufe
// (Meldungsart Partial Sale) getrennt von Verkaeufen. Beide zaehlen als Verkauf (Dreieck nach unten, rot).
fun kongressMarken(v: Portfolioverlauf.KongressVerlauf): List<Marke> =
    v.handel.groupBy { Triple(Portfolioverlauf.tag(it.t), it.kauf, !it.kauf && it.teil) }.map { (k, l) ->
        val (tag, kauf, teil) = k
        val werte = l.groupBy { it.kuerzel }.map { (s, h) -> s to h.sumOf { it.betrag } }.sortedByDescending { it.second }
            .joinToString(", ") { (s, b) -> "$s ≈ ${Fmt.dollarKompakt(b)}" }
        val datum = Fmt.date(Portfolioverlauf.ms(tag))
        Marke(Portfolioverlauf.ms(tag), if (kauf) S.pvMarkBuys(datum, werte) else if (teil) S.pvMarkPartial(datum, werte) else S.pvMarkSells(datum, werte), kauf, teil = teil)
    }.sortedWith(compareBy({ it.t }, { it.kauf }, { it.text }))

// Kurzform einer Quartalsbewegung: „AAPL neu“, „OXY +12 %“, „HPQ raus“.
private fun bewegungKurz(b: Portfolioverlauf.Bewegung): String = when (b.art) {
    "neu" -> "${b.kuerzel} ${S.copyNew}"
    "raus" -> "${b.kuerzel} ${S.pvMoveOut}"
    else -> "${b.kuerzel} ${Fmt.signedPct(b.prozent, 0)}"
}

fun quartalName(stichtag: Long): String {
    val d = java.time.Instant.ofEpochMilli(stichtag).atZone(java.time.ZoneOffset.UTC).toLocalDate()
    return S.pvQuarter((d.monthValue - 1) / 3 + 1, d.year)
}

// Marken je Quartal am Stichtag: Kaeufe und Verkaeufe gegenueber dem Vorquartal.
fun investorMarken(inv: Portfolioverlauf.Investor): List<Marke> =
    Portfolioverlauf.quartalsMarken(inv) { q, b, kauf ->
        val werte = b.joinToString(", ") { bewegungKurz(it) }
        if (kauf) S.pvMarkQBuys(quartalName(q.stichtag), werte) else S.pvMarkQSells(quartalName(q.stichtag), werte)
    }.map { (t, text, kauf) -> Marke(t, text, kauf) }

// Portfoliograph: Verlauf des Portfolios haupt mit Kauf- und Verkaufsmarken und Vergleichslinien.
// Alle Linien beginnen am Anfang des Zeitraums bei null Prozent; Waehrung wie die Anzeige der App (Euro oder
// US-Dollar), mit dem Kurs des jeweiligen Tages umgerechnet. Ohne haupt (Vergleichsseite) sind alle Linien
// Vergleiche. Darunter je Linie Gesamtrendite, Rendite pro Jahr, Schwankung und groesster Rueckgang.
@Composable
fun PortfolioKarte(
    state: AppState,
    titel: String?,
    haupt: Pair<Reihe, Waehrung>?,
    laedt: Boolean,
    hinweis: String,
    eigener: String? = null,
    marken: List<Marke> = emptyList(),
    standardZeitraum: VerlaufZeitraum = VerlaufZeitraum.J3,
    leerText: String = S.pvNone,
    vorauswahl: List<String>? = null,
    // Beginn des gewaehlten Zeitraums in ms.
    onZeitraum: ((Long) -> Unit)? = null,
    // Erklaerung zum Tag unter dem Fadenkreuz statt der Markentexte.
    erklaerung: (@Composable (Long) -> Unit)? = null,
    // Kalender statt des Graphen, umschaltbar neben den Zeitraeumen.
    kalender: (@Composable () -> Unit)? = null,
    // Eigener Zeitraum ueber die Zeitraumwahl neben den Zeitraeumen (seit 5.93).
    eigenerZeitraum: Boolean = false,
    // Ende des gewaehlten Zeitraums in ms, gesetzt bei eigener Auswahl.
    onEnde: ((Long) -> Unit)? = null,
    // Tipp auf die Zeile „Pro Jahr“ der Kennzahlen; die Zeile heisst dann „zeitgewichtet“ (Depotverlauf, 0.78).
    onJahr: (() -> Unit)? = null,
    // Die Hauptreihe steht schon in der Rechnung der Kennzahlen darueber (Musterdepot): kein zweites Mal mit dem Wechselkurs
    // der Tage umrechnen, sonst weichen Schwankung und groesster Rueckgang vom Kopf ab.
    hauptOhneFx: Boolean = false,
) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val ziel = if (Fmt.inUsd) Waehrung.USD else Waehrung.EUR
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var fx by remember { mutableStateOf<List<Candle>?>(null) }
    LaunchedEffect(Unit) { fx = state.kurseNativ(Portfolioverlauf.EURUSD) }
    var gewaehltText by rememberSaveable(eigener) {
        mutableStateOf((vorauswahl ?: VerlaufLader.zuletzt).filter { it != eigener }.joinToString("\n"))
    }
    val gewaehlt = gewaehltText.lines().filter { it.isNotBlank() }
    fun setzen(neu: List<String>) {
        gewaehltText = neu.joinToString("\n")
        if (vorauswahl == null) VerlaufLader.zuletzt = neu
    }
    val geladen = remember { mutableStateMapOf<String, Pair<Reihe, Waehrung>?>() }
    val inArbeit = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(gewaehltText) {
        gewaehlt.filter { it !in geladen && inArbeit[it] != true }.forEach { k ->
            inArbeit[k] = true
            scope.launch {
                // bis zu drei Versuche, falls ein Kursabruf ausfaellt (etwa bei vielen gleichzeitigen Abrufen)
                var r: Pair<Reihe, Waehrung>? = null
                for (versuch in 0..2) {
                    r = runCatching { if (eigener == VerlaufLader.DEPOT) VerlaufLader.reiheWieDepot(state, k) else VerlaufLader.reihe(state, k) }.getOrNull()
                    if (r != null) break
                    kotlinx.coroutines.delay(2_000L + versuch * 4_000L)
                }
                geladen[k] = r
                inArbeit[k] = false
            }
        }
    }
    var zeitraum by rememberSaveable(eigener) { mutableStateOf(standardZeitraum) }
    var mehr by rememberSaveable(eigener) { mutableStateOf(false) }
    var kalenderAn by rememberSaveable(eigener) { mutableStateOf(false) }
    var eigenAn by rememberSaveable(eigener) { mutableStateOf(false) }
    var eigenVon by rememberSaveable(eigener) { mutableLongStateOf(0L) }
    var eigenBis by rememberSaveable(eigener) { mutableLongStateOf(0L) }
    var dialog by remember { mutableStateOf(false) }
    var auswahl by remember { mutableStateOf(false) }
    val farbeHaupt = MaterialTheme.colorScheme.onSurface
    val fxStand = fx
    // Linien im Zeitraum, umgerechnet und auf 100 gesetzt
    val roh: List<Triple<String, Pair<Reihe, Waehrung>, Boolean>> =
        listOfNotNull(if (titel != null && haupt != null) Triple(titel, if (hauptOhneFx) haupt.first to ziel else haupt, true) else null) +
            gewaehlt.mapNotNull { k ->
                // Vergleichsseite: zu wenige eingerechnete Geschaefte ergeben keinen sinnvollen Verlauf
                if (titel == null && (VerlaufLader.geschaefte(k) ?: Vergleichsrechnung.MIN_GESCHAEFTE) < Vergleichsrechnung.MIN_GESCHAEFTE) null
                else geladen[k]?.let { Triple(VerlaufLader.name(state, k), if (k.startsWith("s:")) it.first to ziel else it, false) }
            }
    val spanneTage = (if (titel != null) haupt?.first else roh.firstOrNull()?.second?.first)
        ?.let { if (it.size < 2) 0L else (it.last().first - it.first().first) / 86_400_000L } ?: 0L
    val angeboten = VerlaufZeitraum.entries.filter { it == VerlaufZeitraum.MAX || it.tageAktuell() < spanneTage - 5 }
    val zr = if (zeitraum in angeboten) zeitraum else VerlaufZeitraum.MAX
    val hauptBeginn = haupt?.first?.firstOrNull()?.first ?: 0L
    // Ende des eigenen Zeitraums (Schluss des letzten gewaehlten Tages)
    val ende = if (eigenAn) eigenBis * Zeitraum.TAG + Zeitraum.TAG - 1 else Long.MAX_VALUE
    LaunchedEffect(zr, hauptBeginn, eigenAn, eigenVon, eigenBis) {
        val start = if (eigenAn) maxOf(hauptBeginn, eigenVon * Zeitraum.TAG)
            else if (zr.tageAktuell() == 0) hauptBeginn else maxOf(hauptBeginn, System.currentTimeMillis() - zr.tageAktuell() * 86_400_000L)
        onZeitraum?.invoke(start)
        onEnde?.invoke(ende)
    }
    val linien = remember(roh, fxStand, ziel, zr, eigenAn, eigenVon, eigenBis) {
        if (roh.isEmpty()) return@remember emptyList<Linie>()
        val umgerechnet = roh.map { (n, r, h) ->
            val (reihe, w) = r
            Triple(n, if (w != ziel && fxStand == null) emptyList() else Portfolioverlauf.umrechnen(reihe, w, ziel, fxStand.orEmpty()), h)
        }.filter { it.second.size >= 2 }
        if (umgerechnet.isEmpty()) return@remember emptyList<Linie>()
        val basis = if (titel != null) umgerechnet.firstOrNull { it.third }?.second?.first()?.first ?: return@remember emptyList<Linie>()
        else umgerechnet.maxOf { it.second.first().first }
        val jetzt = System.currentTimeMillis()
        val start = if (eigenAn) maxOf(basis, eigenVon * Zeitraum.TAG)
            else if (zr.tageAktuell() == 0) basis else maxOf(basis, jetzt - zr.tageAktuell() * 86_400_000L)
        var farbe = 0
        val l = umgerechnet.map { (n, r, h) ->
            Linie(n, Portfolioverlauf.fenster(r, start).filter { it.first <= ende }, if (h) farbeHaupt else VERGLEICHS_FARBEN[farbe++ % VERGLEICHS_FARBEN.size])
        }.filter { it.punkte.size >= 2 }
        l
    }

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val kal = kalenderAn && kalender != null
        // Zeitleiste wie beim Chart statt Pillen; der Kalender rechts daneben
        ZeitLeiste(
            angeboten.map { if (it == VerlaufZeitraum.YTD) S.pvYtd else S.pvRange(it.tageAktuell()) }, selected = if (kal || eigenAn) -1 else angeboten.indexOf(zr),
            onSelect = { i -> zeitraum = angeboten[i]; eigenAn = false; kalenderAn = false },
            modifier = Modifier.padding(horizontal = 12.dp),
            trailing = when {
                kalender != null -> { { CalendarToggle(active = kal) { kalenderAn = !kal } } }
                eigenerZeitraum -> { { ZeitraumKnopf(eigenAn) { dialog = true } } }
                else -> null
            },
        )
        if (kal) {
            kalender?.invoke()
        } else {
            val hauptDa = titel == null || linien.any { it.farbe == farbeHaupt }
            when {
                laedt && titel != null -> Text(S.pvLoading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp))
                !hauptDa -> Text(leerText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp))
                linien.isEmpty() -> Text(if (gewaehlt.any { inArbeit[it] == true }) S.pvLoading else leerText, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp))
                else -> VergleichsChart(
                    linien = linien,
                    format = { Fmt.signedPct(it - 100.0, 1) },
                    modifier = Modifier.padding(top = 6.dp),
                    hoehe = 210.dp,
                    marken = if (titel != null) marken else emptyList(),
                    nullLinie = 100.0,
                    handelszeit = true,
                    erklaerung = if (titel != null) erklaerung else null,
                )
            }
            // Vergleiche: gewaehlte zum Entfernen, dazu „Vergleichen“
            // Pillen rutschen als Ganzes in die naechste Zeile, jeder Name steht ganz da (Runde 13, 2522)
            ChipFluss(vertical = 10.dp) {
                gewaehlt.forEach { k ->
                    val l = linien.firstOrNull { it.name == VerlaufLader.name(state, k) }
                    val laeuft = inArbeit[k] == true
                    val fehlt = !laeuft && k in geladen && (geladen[k] == null || l == null)
                    Row(
                        Modifier.clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { setzen(gewaehlt - k) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(l?.farbe ?: MaterialTheme.colorScheme.outline))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            VerlaufLader.name(state, k) + when { laeuft -> " …"; fehlt -> " (–)"; else -> "" },
                            style = MaterialTheme.typography.labelMedium,
                        )
                        // Entfernen als gezeichnetes Kreuz
                        Spacer(Modifier.width(6.dp))
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.Filled.Close, S.delete, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Chip("+ " + S.pvCompare, active = false) { auswahl = true }
            }
            // Kennzahlen je Linie im Zeitraum als Tabelle
            KennzahlTabelle(linien, if (titel != null) linien.firstOrNull { it.farbe == farbeHaupt } else null,
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp), zins = state.riskFree, nurWertpapiere = eigener == VerlaufLader.DEPOT, onJahr = onJahr)
            // Vergleichsseite (5.96): gemeinsamer Zeitraum und Hinweise auf fehlende oder duenne Verlaeufe
            if (titel == null) {
                val vergleichsReihen = remember(roh, fxStand, ziel) {
                    roh.mapNotNull { (n, r, _) ->
                        val (reihe, w) = r
                        val u = if (w != ziel && fxStand == null) emptyList() else Portfolioverlauf.umrechnen(reihe, w, ziel, fxStand.orEmpty())
                        if (u.size < 2) null else n to u
                    }
                }
                val ohne = gewaehlt.filter { it in geladen && geladen[it] == null }.map { VerlaufLader.name(state, it) }
                val wenig = gewaehlt.filter { (VerlaufLader.geschaefte(it) ?: Vergleichsrechnung.MIN_GESCHAEFTE) < Vergleichsrechnung.MIN_GESCHAEFTE }
                    .map { VerlaufLader.name(state, it) }
                val teile = mutableListOf<String>()
                if (linien.isNotEmpty()) {
                    val erste = linien.first().punkte.first().first
                    val letzte = linien.maxOf { it.punkte.last().first }
                    teile += S.vgZeitraum(
                        Fmt.date(erste),
                        if (letzte > System.currentTimeMillis() - Vergleichsrechnung.AKTUELL_TAGE * Vergleichsrechnung.TAG) S.vgHeute else Fmt.date(letzte),
                    )
                    // kuerzer als gewaehlt, wenn die spaeteste Reihe erst nach dem gewuenschten Beginn einsetzt
                    if (eigenAn || zr != VerlaufZeitraum.MAX) {
                        val gewuenscht = if (eigenAn) eigenVon * Zeitraum.TAG else System.currentTimeMillis() - zr.tageAktuell() * 86_400_000L
                        Vergleichsrechnung.begrenzer(vergleichsReihen.map { it.second }, gewuenscht)?.let { b ->
                            teile += S.vgKuerzer(vergleichsReihen[b].first, Fmt.date(vergleichsReihen[b].second.first().first))
                        }
                    }
                }
                if (ohne.isNotEmpty()) teile += S.vgOhneDaten(ohne.joinToString(", "))
                if (wenig.isNotEmpty()) teile += S.vgWenigGeschaefte(wenig.joinToString(", "))
                if (teile.isNotEmpty()) Text(
                    teile.joinToString(" "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
                )
            }
            // Ein Satz unter dem Chart, der Rest hinter Mehr
            AufklappText(
                hinweis + " " + S.pvCurrencyNote(if (ziel == Waehrung.USD) "US-Dollar" else "Euro"),
                Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }

    if (auswahl) {
        VergleichAuswahl(state, gewaehlt, eigener, onDismiss = { auswahl = false }) { k ->
            setzen(if (k in gewaehlt) gewaehlt - k else if (gewaehlt.size >= 6) gewaehlt else gewaehlt + k)
        }
    }

    // Eigener Zeitraum ueber die Datumsauswahl
    if (dialog) ZeitraumDialog(eigenVon, eigenBis, onDismiss = { dialog = false }) { v, b ->
        eigenVon = minOf(v, b); eigenBis = maxOf(v, b); eigenAn = true; dialog = false
    }
}

// Auswahlblatt der Vergleiche, derselbe Baustein wie in „Was waere, wenn“ (5.96).
@Composable
private fun VergleichAuswahl(state: AppState, gewaehlt: List<String>, eigener: String?, onDismiss: () -> Unit, onToggle: (String) -> Unit) {
    VergleichZielBlatt(state, gewaehlt, setOfNotNull(eigener), max = 6, laborSymbol = null, onDismiss = onDismiss, onToggle = onToggle)
}

// Kaeufe und Verkaeufe eines Investors je Quartal (neueste zuerst), aus der Verlaufsdatei.
@Composable
fun QuartalsBewegungen(state: AppState, inv: Portfolioverlauf.Investor, onOpen: (String) -> Unit) {
    var alle by rememberSaveable { mutableStateOf(false) }
    val signal = LocalSignal.current
    val quartale = inv.quartale.drop(1).filter { it.bewegungen.isNotEmpty() }.reversed()
    if (quartale.isEmpty()) return
    SectionHeader(S.pvMoves)
    (if (alle) quartale else quartale.take(3)).forEachIndexed { qi, q ->
        if (qi > 0) Trennlinie()
        Text(
            S.pvQuarterHead(quartalName(q.stichtag), Fmt.date(q.eingereicht)),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 2.dp),
        )
        q.bewegungen.sortedByDescending { kotlin.math.abs(it.usd) }.take(if (alle) Int.MAX_VALUE else 8).forEachIndexed { bi, b ->
            if (bi > 0) Trennlinie()
            val sym = CopyRouten.symbol(b.kuerzel)
            val name = CopyRouten.name(b.kuerzel, b.name)
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(sym) }.padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InstrumentLogo(state, sym, name, size = 28)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("$name (${b.kuerzel})", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        when (b.art) {
                            "neu" -> S.copyNew
                            "mehr" -> S.copyIncreased(Fmt.pct(b.prozent, 0))
                            "weniger" -> S.copyReduced(Fmt.pct(-b.prozent, 0))
                            else -> S.copySold
                        },
                        style = MaterialTheme.typography.bodySmall, color = if (b.kauf) signal.up else signal.down,
                    )
                }
                ChangeValue(if (b.kauf) 1.0 else -1.0, Fmt.dollarKompakt(b.usd), style = MaterialTheme.typography.bodySmall, nullAusText = false)
            }
        }
    }
    if (quartale.size > 3 || quartale.any { it.bewegungen.size > 8 }) ActionLine(if (alle) S.pvFewerQuarters else if (quartale.size > 3) S.pvAllQuarters(quartale.size) else S.more) { alle = !alle }
}

// Vergleichsseite: mehrere Portfolios nebeneinander, ohne eigenes Hauptportfolio. vorauswahl „s“ fuer
// Strategien, „i“ fuer Investoren.
@Composable
fun PortfolioVergleichScreen(state: AppState, vorauswahl: String, onBack: () -> Unit) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    val start = remember(vorauswahl) {
        when (vorauswahl) {
            "i" -> listOf("i:buffett", "i:ackman", "i:wood", "m:msci")
            else -> listOf("s:welt", "s:klassisch", "s:dauer", "s:allwetter")
        }
    }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(S.pvCompareScreen, null, onBack) }
        item {
            PortfolioKarte(
                state, titel = null, haupt = null, laedt = false, hinweis = S.pvNoteCompare,
                eigener = "vergleich-$vorauswahl", standardZeitraum = VerlaufZeitraum.J5, vorauswahl = start,
            )
        }
    }
}
