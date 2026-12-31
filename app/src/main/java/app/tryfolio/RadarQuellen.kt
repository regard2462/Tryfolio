package app.tryfolio

import app.tryfolio.engine.InsiderTrend
import app.tryfolio.engine.Optionsanalyse
import app.tryfolio.engine.Radar
import app.tryfolio.engine.Trendverlauf
import app.tryfolio.market.Catalog
import app.tryfolio.market.EuInsider
import app.tryfolio.market.Politik
import app.tryfolio.market.Prognose
import app.tryfolio.market.RegierungOge
import app.tryfolio.ui.CopyRouten
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

// What a signal source of the radar gets: the catalog stocks, the strongest candidates according to the other sources
// (only for sources with a single fetch per security) and today's day (days since 1970). The sources enter names of securities outside the
// catalog into namen.
class RadarKontext(
    val aktien: List<Catalog.Stock>,
    val kandidaten: List<String>,
    val heute: Long,
    val namen: MutableMap<String, String> = ConcurrentHashMap(),
)

// A signal source of the radar. Sources with jeWert = true fetch per candidate and therefore run after the others,
// only for the strongest candidates. schluessel names the source.
interface RadarQuelle {
    val schluessel: String
    val jeWert: Boolean get() = false
    suspend fun signalsOf(state: AppState, k: RadarKontext): List<Radar.Signal>
}

// Result of a pass: hits, names, sources with data and time.
data class RadarStand(val treffer: List<Radar.Treffer>, val namen: Map<String, String>, val quellen: List<String>, val am: Long)

// All sources of the radar in the order of the fetches. Connection point for further data:
// • Wikipedia views for many securities at once: append an own RadarQuelle with kind WIKIPEDIA
//   or replace WikipediaQuelle.aufrufe; today per candidate via AppState.wikiInterestFor.
// • Suspicious bets of successful Polymarket traders: replace PrognoseQuelle.wetten;
//   today the big bets of the week from PrognoseRepository.grosseWetten.
object RadarQuellen {
    val alle: MutableList<RadarQuelle> = mutableListOf(
        ErwaehnungenQuelle, InsiderQuelle, PolitikQuelle, VolumenQuelle, PrognoseQuelle,
        WikipediaQuelle, GrossaktionaerQuelle, OptionenQuelle,
    )

    // Candidates for the sources with a single fetch.
    const val KANDIDATEN = 10
}

// Last pass, so that the radar is there immediately when reopened; fresh for 30 minutes.
object RadarSpeicher {
    @Volatile var stand: RadarStand? = null
    const val FRISCH_MS = 30 * 60_000L
}

private fun dayFromIso(iso: String): Long? = runCatching { LocalDate.parse(iso.trim().take(10)).toEpochDay() }.getOrNull()

// Run the radar: first the sources without a single fetch, then the others for the strongest candidates.
suspend fun AppState.loadRadar(fortschritt: (Float) -> Unit): RadarStand {
    val katalog = Catalog.loaded() ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Catalog.get() }
    val heute = LocalDate.now(ZoneOffset.UTC).toEpochDay()
    val aktien = katalog.aktien.distinctBy { it.s }
    val namen = ConcurrentHashMap<String, String>()
    aktien.forEach { namen[it.s] = it.n }
    val signale = ArrayList<Radar.Signal>()
    val genutzt = ArrayList<String>()
    val quellen = RadarQuellen.alle.toList()
    val breit = quellen.filter { !it.jeWert }
    val einzeln = quellen.filter { it.jeWert }
    var schritt = 0
    fun advance() { schritt++; fortschritt(schritt.toFloat() / quellen.size) }
    for (q in breit) {
        val l = runCatching { q.signalsOf(this, RadarKontext(aktien, emptyList(), heute, namen)) }.getOrDefault(emptyList())
        if (l.isNotEmpty()) { signale += l; genutzt += q.schluessel }
        advance()
    }
    val bekannt = ErwaehnungenQuelle.bekannt
    val kandidaten = Radar.assess(signale, heute, bekannt).filter { !it.bekannt }.take(RadarQuellen.KANDIDATEN).map { it.symbol }
    for (q in einzeln) {
        val l = runCatching { q.signalsOf(this, RadarKontext(aktien, kandidaten, heute, namen)) }.getOrDefault(emptyList())
        if (l.isNotEmpty()) { signale += l; genutzt += q.schluessel }
        advance()
    }
    val stand = RadarStand(Radar.assess(signale, heute, bekannt), namen.toMap(), genutzt, System.currentTimeMillis())
    RadarSpeicher.stand = stand
    return stand
}

// Reddit mentions (ApeWisdom), with the history recorded by the app. The ten most mentioned securities count
// as already known.
object ErwaehnungenQuelle : RadarQuelle {
    override val schluessel = "REDDIT"
    @Volatile var bekannt: Set<String> = emptySet()

    override suspend fun signalsOf(state: AppState, k: RadarKontext): List<Radar.Signal> {
        val liste = state.redditTrends()
        if (liste.isEmpty()) return emptyList()
        val archiv = runCatching { state.trendArchive() }.getOrNull()
        bekannt = liste.filter { it.rang <= 10 }.map { Trendverlauf.normal(it.ticker) }.toSet()
        return liste.mapNotNull { e ->
            val s = Trendverlauf.normal(e.ticker)
            if (s.isEmpty() || s.length > 6) return@mapNotNull null
            val verlauf = archiv?.let { Trendverlauf.seriesOf(it, "all-stocks", s, 9, k.heute) }.orEmpty()
            val staerke = Radar.mentionScore(e.erwaehnungen, e.erwaehnungenVorher, verlauf) ?: return@mapNotNull null
            if (s !in k.namen && e.name.isNotBlank()) k.namen[s] = e.name
            Radar.Signal(s, Radar.Art.ERWAEHNUNGEN, k.heute, staerke, e.erwaehnungen.toDouble(), (e.erwaehnungenVorher ?: 0).toDouble())
        }
    }
}

// Insider purchases of the last 45 days from the filings on the device (last fetched on the insider
// pages): SEC (all US securities), BaFin and Europe (assigned via the name). Without a fetch, so that the radar is there quickly.
object InsiderQuelle : RadarQuelle {
    override val schluessel = "INSIDER"

    override suspend fun signalsOf(state: AppState, k: RadarKontext): List<Radar.Signal> {
        val ab = LocalDate.ofEpochDay(k.heute - 45).toString()
        val kaeufe = HashMap<String, MutableList<Radar.InsiderKauf>>()
        fun addToIt(s: String, kauf: Radar.InsiderKauf) { kaeufe.getOrPut(s) { ArrayList() } += kauf }
        val usdEuro = state.market.fxKurse.value["USD"]?.takeIf { it > 0 } ?: 1.1
        runCatching { state.secWithoutNetwork() }
        state.sec.value?.geschaefte?.filter { it.kauf && it.d >= ab && it.wert > 0 }?.forEach { g ->
            val s = g.k.uppercase().ifBlank { return@forEach }
            if (s !in k.namen && g.e.isNotBlank()) k.namen[s] = g.e
            addToIt(s, Radar.InsiderKauf(g.anzeigeName, g.rolle, g.wert / usdEuro, dayFromIso(g.d) ?: return@forEach))
        }
        runCatching { state.loadBafin(netz = false) }.getOrNull()?.let { d ->
            val l = d.eigengeschaefte.filter { it.kauf && it.d >= ab && it.i.equals("Aktie", true) && (it.vol ?: 0.0) > 0 }
            val namen = mapNamesToSymbols(l.filter { it.k.isNullOrBlank() }.map { it.e }, k.aktien.filter { it.c == "DE" })
            l.forEach { g ->
                val s = g.k?.takeIf { it.isNotBlank() } ?: namen[g.e] ?: return@forEach
                addToIt(s, Radar.InsiderKauf(g.person, InsiderTrend.bafinRole(g.r), EuInsider.amountInEuro(g.vol ?: 0.0, g.w.ifBlank { "EUR" }), dayFromIso(g.d) ?: return@forEach))
            }
        }
        for (land in EuInsider.LAENDER) {
            val d = runCatching { state.loadEuInsiders(land, netz = false) }.getOrNull() ?: continue
            val l = d.geschaefte.filter { it.kauf && it.d >= ab && it.i.equals("Aktie", true) && it.wert > 0 }
            if (l.isEmpty()) continue
            val namen = mapNamesToSymbols(l.map { it.e }, k.aktien.filter { it.c == land })
            l.forEach { g ->
                val s = namen[g.e] ?: return@forEach
                addToIt(s, Radar.InsiderKauf(g.fuehrung, g.rolle, EuInsider.amountInEuro(g.wert, g.w), dayFromIso(g.d) ?: return@forEach))
            }
        }
        return kaeufe.flatMap { (s, l) -> Radar.insider(s, l) }
    }
}

// Stock purchases by representatives, senators and government members, reported in the last 45 days. Uses the
// loaded evaluation „Kongress kauft“, otherwise the already read filings (without a fetch).
object PolitikQuelle : RadarQuelle {
    override val schluessel = "POLITIK"

    override suspend fun signalsOf(state: AppState, k: RadarKontext): List<Radar.Signal> {
        val ab = (k.heute - 45) * 86_400_000L
        val kongress = HashMap<String, MutableList<Triple<String, Double, Long>>>()
        val fertig = state.readyCongressData()
        if (fertig != null) {
            fertig.handel.filter { it.kauf && it.gemeldet >= ab }.forEach { h ->
                kongress.getOrPut(h.symbol) { ArrayList() } += Triple(h.name, h.betrag, Math.floorDiv(h.gemeldet, 86_400_000L))
            }
        } else {
            fun addToIt(person: String, gemeldet: Long, g: app.tryfolio.market.Kongress.Geschaeft) {
                val kz = g.kuerzel ?: return
                // From the submission of the filing, not from the Notification Date of the House
                val t = gemeldet.takeIf { it > 0 } ?: g.gemeldet
                if (g.typ != "ST" || !g.kauf || g.mitte <= 0 || t < ab) return
                kongress.getOrPut(CopyRouten.symbolFor(kz)) { ArrayList() } += Triple(person, g.mitte, Math.floorDiv(t, 86_400_000L))
            }
            state.haus?.let { h ->
                h.meldungen.filter { it.datum >= ab }.forEach { m ->
                    val g = h.geschaefte[m.docId] ?: state.copy?.papier?.tradesOf(m.docId) ?: return@forEach
                    g.forEach { addToIt(m.name, m.datum, it) }
                }
            }
            state.senat?.meldungen?.forEach { sm ->
                if (sm.papier) return@forEach
                val t = Politik.dayOf(sm.eingang)
                if (t < ab) return@forEach
                sm.geschaefte.forEach { addToIt(sm.name, t, Politik.businessOf(it, t)) }
            }
        }
        val regierung = HashMap<String, MutableList<Triple<String, Double, Long>>>()
        runCatching { state.loadOge(netz = false) }.getOrNull()?.personen?.forEach { p ->
            RegierungOge.tradesOf(p).forEach { g ->
                val kz = g.kuerzel ?: return@forEach
                if (g.typ != "ST" || !g.kauf || g.mitte <= 0 || g.gemeldet < ab) return@forEach
                regierung.getOrPut(CopyRouten.symbolFor(kz)) { ArrayList() } += Triple(RegierungOge.displayOf(p.name), g.mitte, Math.floorDiv(g.gemeldet, 86_400_000L))
            }
        }
        return kongress.mapNotNull { (s, l) -> Radar.politicsSignal(s, Radar.Art.KONGRESS, l) } +
            regierung.mapNotNull { (s, l) -> Radar.politicsSignal(s, Radar.Art.REGIERUNG, l) }
    }
}

// Unusual trading volume among the catalog stocks (batch price query, stored for five minutes): only
// securities with notable trading volume and a price from the last three days.
object VolumenQuelle : RadarQuelle {
    override val schluessel = "VOLUMEN"

    override suspend fun signalsOf(state: AppState, k: RadarKontext): List<Radar.Signal> {
        val kurse = state.market.snapshot(k.aktien.map { it.s })
        return kurse.mapNotNull { (s, q) ->
            if (q.marketTime <= 0 || q.price * q.volume < 2_000_000.0) return@mapNotNull null
            val tag = Math.floorDiv(q.marketTime, 86_400_000L)
            if (k.heute - tag > 3) return@mapNotNull null
            val staerke = Radar.volumeScore(q.volume, q.avgVolume10) ?: return@mapNotNull null
            Radar.Signal(s, Radar.Art.VOLUMEN, tag, staerke, app.tryfolio.engine.RelativesVolumen.valueFor(q.volume, q.avgVolume10) ?: 0.0, q.changePct)
        }
    }
}

// Big bets on prediction markets whose titles name a company of the catalog (topics finance, economy,
// technology). wetten delivers the bets of the last week; this is where the suspicious bets
// of successful traders plug in.
object PrognoseQuelle : RadarQuelle {
    override val schluessel = "PROGNOSE"
    // Conspicuous bets of successful traders (betting pros) first, plus the big bets of the week
    @Volatile var wetten: suspend (AppState) -> List<Prognose.GrosseWette> = { s ->
        (s.prognose.unusualBets(Prognose.WettZeit.WOCHE)?.map { it.wette }.orEmpty() + s.prognose.largeBets(Prognose.WettZeit.WOCHE).orEmpty())
            .distinctBy { Triple(it.titel, it.zeit, it.betrag) }
    }

    private val THEMEN = setOf("finance", "economy", "tech", "")

    override suspend fun signalsOf(state: AppState, k: RadarKontext): List<Radar.Signal> {
        val l = wetten(state).filter { it.kauf && it.thema in THEMEN }
        if (l.isEmpty()) return emptyList()
        // Only names that are not also a common word: at least four characters, larger securities first
        val namen = k.aktien.filter { it.c == "US" || it.c == "DE" }.map { it.s to it.n }
        return l.flatMap { w ->
            val titel = w.titel + " " + w.ausgang
            namen.filter { (_, n) -> titel.contains(n.substringBefore(' '), ignoreCase = true) && Radar.mentions(titel, n) }
                .mapNotNull { (s, _) -> Radar.forecastOf(s, Math.floorDiv(w.zeit, 86_400_000L), w.betrag, w.titel) }
        }
    }
}

// Wikipedia views of the candidates (article from the company data, otherwise searched once). aufrufe can be replaced by a
// source for many securities.
object WikipediaQuelle : RadarQuelle {
    override val schluessel = "WIKIPEDIA"
    override val jeWert = true
    @Volatile var aufrufe: suspend (AppState, String, String) -> Double? = { s, symbol, name ->
        if (s.companies.value[symbol] == null) runCatching { s.companyInfoFor(symbol, name) }
        s.wikiInterestFor(symbol)?.wert?.veraenderung
    }

    override suspend fun signalsOf(state: AppState, k: RadarKontext): List<Radar.Signal> = k.kandidaten.mapNotNull { s ->
        val v = runCatching { aufrufe(state, s, k.namen[s] ?: s) }.getOrNull() ?: return@mapNotNull null
        Radar.wikipediaOf(v)?.let { Radar.Signal(s, Radar.Art.WIKIPEDIA, k.heute, it, v) }
    }
}

// New holdings according to Schedule 13D (60 days) from the SEC forms stored on the device; for
// US candidates with a contact address under Zugaenge the app fetches them afterwards.
object GrossaktionaerQuelle : RadarQuelle {
    override val schluessel = "SEC13D"
    override val jeWert = true

    override suspend fun signalsOf(state: AppState, k: RadarKontext): List<Radar.Signal> {
        for (s in k.kandidaten.filter { '.' !in it }.take(6)) runCatching { state.loadSecForms(s) }
        val ab = LocalDate.ofEpochDay(k.heute - 60).toString()
        return state.secFormen.value.flatMap { (s, st) ->
            st.halter.filter { it.aktiv && it.gemeldet >= ab }.mapNotNull { h ->
                Radar.majorHolderSignal(s, dayFromIso(h.gemeldet) ?: return@mapNotNull null, h.anteil.takeIf { it > 0 }, h.name)
            }
        }
    }
}

// Conspicuous call purchases in the option chain of the US candidates (Yahoo, as of the last trading day).
object OptionenQuelle : RadarQuelle {
    override val schluessel = "OPTIONEN"
    override val jeWert = true

    override suspend fun signalsOf(state: AppState, k: RadarKontext): List<Radar.Signal> =
        k.kandidaten.filter { '.' !in it && !it.startsWith("^") }.take(6).mapNotNull { s ->
            val (kurs, kontrakte) = runCatching { state.market.optionChain(s) }.getOrNull() ?: return@mapNotNull null
            Radar.optionsOf(s, k.heute, Optionsanalyse.evaluate(kurs, kontrakte).auffaellig)
        }
}
