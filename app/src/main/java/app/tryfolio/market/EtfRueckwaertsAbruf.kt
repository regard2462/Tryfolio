package app.tryfolio.market

import app.tryfolio.engine.EtfRueckwaerts
import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.engine.Uhr
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

// Rueckwaertssuche "In welchen ETFs": Die Positionen der ETFs liefert die App nicht mit, sie holt sie selbst. Ist Yahoo Finance
// eingeschaltet, laedt sie im Hintergrund je ETF des Katalogs die groessten Positionen (Modul topHoldings, ueber den vorhandenen
// Abruf der App), mit zwei Sekunden Pause zwischen den Abrufen, und legt sie im App-Ordner ab. Ein ETF wird hoechstens einmal je
// Woche neu geholt. Antwortet Yahoo mit 403 oder 429, bricht der Lauf ab; der naechste folgt erst nach der Sperrzeit (ueber einen
// Neustart hinaus gemerkt).
object EtfRueckwaertsAbruf {
    const val DATEI = "etf-positionen.json"
    const val PAUSE_MS = 2_000L
    const val ERNEUERUNG_TAGE = 7L

    // Nach 403 oder 429 gibt es einen Tag lang keinen Abruf.
    const val SPERRE_MS = 24 * 3_600_000L

    // Nach so vielen Abrufen ohne brauchbare Antwort in Folge (kein Netz, kein crumb, Serverfehler) endet der Lauf ebenfalls.
    private const val MAX_OHNE_ANTWORT = 3
    private const val SPEICHERN_ALLE = 10

    @Serializable
    class Position(val s: String, val g: Double)

    // t: Tag des Abrufs (Tage seit 1970), n: Name des ETFs, p: die groessten Positionen (leer, wenn Yahoo keine nennt)
    @Serializable
    class Eintrag(val t: Long, val n: String, val p: List<Position> = emptyList())

    // gesperrtBis: Zeitpunkt (ms), vor dem nach einer Sperre durch Yahoo nichts abgerufen wird
    @Serializable
    class Datei(val v: Int = 1, val etfs: Map<String, Eintrag> = emptyMap(), val gesperrtBis: Long = 0L)

    // fertig: Zahl der ETFs mit aktuellem Stand, gesamt: Zahl der ETFs des Katalogs
    data class Zustand(val laeuft: Boolean = false, val fertig: Int = 0, val gesamt: Int = 0, val gesperrt: Boolean = false)

    private val json = Json { ignoreUnknownKeys = true }
    private val _zustand = MutableStateFlow(Zustand())
    val zustand: StateFlow<Zustand> get() = _zustand.asStateFlow()

    // Zaehlt jede Aenderung der Daten (die Karte liest neu)
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> get() = _version.asStateFlow()

    @Volatile private var eintraege: Map<String, Eintrag> = emptyMap()
    @Volatile private var gesperrtBis = 0L
    @Volatile private var ablage: SichereDatei? = null
    @Volatile private var gemerkt: Pair<Int, EtfRueckwaerts.Daten?>? = null
    private val laeuft = AtomicBoolean(false)
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Einmal je Prozess: den gespeicherten Stand lesen und sofort im Zustand spiegeln (auch nach Neustart bei aktiver Sperre).
    fun starten(ordner: File, jetzt: () -> Long = Uhr::jetzt) {
        val d = SichereDatei(File(ordner, DATEI))
        ablage = d
        val gelesen = runCatching { json.decodeFromString(Datei.serializer(), d.lesen().decodeToString()) }.getOrNull()
        if (gelesen != null) {
            eintraege = gelesen.etfs
            gesperrtBis = gelesen.gesperrtBis
            val etfs = runCatching { katalogEtfs() }.getOrDefault(emptyList())
            val t = jetzt()
            val fertig = if (etfs.isNotEmpty()) etfs.size - faellig(etfs, eintraege, t).size else eintraege.size
            val gesamt = if (etfs.isNotEmpty()) etfs.size else eintraege.size
            _zustand.value = Zustand(laeuft = false, fertig = fertig, gesamt = gesamt, gesperrt = t < gesperrtBis)
            _version.update { it + 1 }
        }
    }

    // Die ETFs des Katalogs mit Namen wie in der Karte (Anbieter und Name).
    internal fun katalogEtfs(): List<Pair<String, String>> =
        Catalog.get().etfs.map { it.s to (it.a + " " + it.n).trim() }

    // Daten aus dem Speicher; null, solange nichts geladen ist.
    fun daten(): EtfRueckwaerts.Daten? {
        val v = _version.value
        gemerkt?.takeIf { it.first == v }?.let { return it.second }
        val l = eintraege.filterValues { it.p.isNotEmpty() }
        val d = EtfRueckwaerts.aus(
            l.map { (s, e) -> EtfRueckwaerts.Bestand(s, e.n, e.p.map { it.s to it.g }) },
            l.values.maxOfOrNull { it.t }?.let { java.time.LocalDate.ofEpochDay(it).toString() }.orEmpty(),
        )
        gemerkt = v to d
        return d
    }

    // Tage seit 1970 nach der App-Uhr
    private fun tag(jetzt: Long): Long = Math.floorDiv(jetzt, 86_400_000L)

    // ETFs, deren Stand fehlt oder aelter als ERNEUERUNG_TAGE ist.
    internal fun faellig(etfs: List<Pair<String, String>>, vorhanden: Map<String, Eintrag>, jetzt: Long): List<Pair<String, String>> =
        etfs.filter { (s, _) -> vorhanden[s]?.let { tag(jetzt) - it.t >= ERNEUERUNG_TAGE } ?: true }

    // Stoesst einen Lauf im Hintergrund an, wenn Yahoo eingeschaltet ist und ETFs fehlen oder veraltet sind.
    fun anstossen(market: MarketRepository) {
        if (!Quellenwahl.erlaubt(Q.YAHOO)) return
        bereich.launch { laden({ market.etfTop(it) }) }
    }

    // Der Lauf selbst; abruf holt die Positionen eines ETFs. Gibt die Zahl neu geholter ETFs zurueck. Nur ein Lauf zugleich.
    suspend fun laden(
        abruf: suspend (String) -> MarketApi.EtfTop,
        etfs: List<Pair<String, String>> = katalogEtfs(),
        erlaubt: () -> Boolean = { Quellenwahl.erlaubt(Q.YAHOO) },
        pause: Long = PAUSE_MS,
        jetzt: () -> Long = Uhr::jetzt,
    ): Int {
        if (!erlaubt() || etfs.isEmpty()) return 0
        val tJetzt = jetzt()
        if (tJetzt < gesperrtBis) {
            _zustand.value = Zustand(
                laeuft = false,
                fertig = etfs.size - faellig(etfs, eintraege, tJetzt).size,
                gesamt = etfs.size,
                gesperrt = true,
            )
            return 0
        }
        if (!laeuft.compareAndSet(false, true)) return 0
        var neu = 0
        try {
            val offen = faellig(etfs, eintraege, jetzt())
            fun aktuell() = etfs.size - faellig(etfs, eintraege, jetzt()).size
            _zustand.value = Zustand(laeuft = offen.isNotEmpty(), fertig = aktuell(), gesamt = etfs.size)
            var ohneAntwort = 0
            for ((symbol, name) in offen) {
                currentCoroutineContext().ensureActive()
                if (!erlaubt()) break
                val a = abruf(symbol)
                if (a.code == 403 || a.code == 429) {
                    gesperrtBis = jetzt() + SPERRE_MS
                    _zustand.update { it.copy(gesperrt = true) }
                    speichern()
                    break
                }
                // Endgueltige Antworten (Positionen oder: Yahoo kennt keine) stehen mit dem Tag da, damit der ETF nicht bei jedem
                // Lauf neu gefragt wird; alles andere (kein Netz, abgelaufener crumb, Serverfehler) wird beim naechsten Lauf wiederholt
                if (a.code == 200 || a.code == 404) {
                    ohneAntwort = 0
                    eintraege = eintraege + (symbol to Eintrag(tag(jetzt()), name, a.positionen.map { Position(it.first, it.second) }))
                    neu++
                    _version.update { it + 1 }
                    _zustand.update { it.copy(fertig = aktuell()) }
                    if (neu % SPEICHERN_ALLE == 0) speichern()
                } else if (++ohneAntwort >= MAX_OHNE_ANTWORT) break
                delay(pause)
            }
            if (neu > 0) speichern()
        } finally {
            _zustand.update { it.copy(laeuft = false, fertig = etfs.size - faellig(etfs, eintraege, jetzt()).size) }
            laeuft.set(false)
        }
        return neu
    }

    private fun speichern() {
        val d = ablage ?: return
        runCatching { d.schreiben(json.encodeToString(Datei.serializer(), Datei(1, eintraege, gesperrtBis)).toByteArray(Charsets.UTF_8)) }
    }

    // Nur fuer Tests: Speicher leeren, Datei neu lesen
    internal fun zuruecksetzen() {
        eintraege = emptyMap()
        gesperrtBis = 0L
        ablage = null
        gemerkt = null
        _zustand.value = Zustand()
        _version.update { it + 1 }
        laeuft.set(false)
    }

    // Wird der Lauf noch gebraucht? Karte zeigt den Ladezustand, solange er laeuft oder noch ETFs fehlen und Yahoo an ist.
    fun laedt(z: Zustand = _zustand.value): Boolean = z.laeuft
}
