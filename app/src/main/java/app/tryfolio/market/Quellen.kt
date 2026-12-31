package app.tryfolio.market

import app.tryfolio.engine.Quellenbuendel
import app.tryfolio.engine.Quellenbuendel.Ausgang
import app.tryfolio.engine.Quellenbuendel.Fehler
import app.tryfolio.engine.Quellenbuendel.Gesundheit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Interceptor
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

// Response of a source in an unexpected form (field missing, JSON broken). Readers throw it instead of silently staying empty;
// it is counted as DRIFT of the source.
class UnerwarteteAntwort(val quelle: String, val was: String) : IOException("unexpected response from $quelle: $was")

// Self-repair of the data sources (since 5.92), runtime part. All fetches via MarketApi go through abfang: kill switches,
// relocation of hosts and paths, headers from the bundle, fallback hosts on errors, pause after 403/429 and the
// health counters per source. The built-in bundle applies (Quellenbuendel.EINGEBAUT); the app fetches no bundle from the network.
object Quellen {
    // Public Ed25519 key of the bundle. The private one is held only by the publisher (tools/quellen/signieren.py).
    const val SCHLUESSEL = "d343f2ac7b8b0cf943d15731ac429516317f6c83a48d478bcbe99a8111206582"

    // Fallback master key: a bundle is valid with the master key or with this one. The private part is kept separate from
    // the master key (tools/quellen/signieren.py neu ersatz), so that losing a key file does not end
    // remote correction.
    const val ERSATZ_SCHLUESSEL = "36223a27ec3195c31a0734f69aa196034c30a9e76cc996d315db769ab4234f02"

    @Volatile var aktiv: Quellenbuendel.Buendel = Quellenbuendel.EINGEBAUT
        private set

    private val _gesundheit = MutableStateFlow<Map<String, Gesundheit>>(emptyMap())
    val gesundheit: StateFlow<Map<String, Gesundheit>> = _gesundheit

    // Contents last read validly (page data sources: "zuletzt gueltig geholt vor N Tagen" (last validly fetched N days ago))
    private val _inhalte = MutableStateFlow<Map<String, Quellenbuendel.InhaltStand>>(emptyMap())
    val inhalte: StateFlow<Map<String, Quellenbuendel.InhaltStand>> = _inhalte

    private val _gesehen = MutableStateFlow<Set<String>>(emptySet())
    val gesehen: StateFlow<Set<String>> = _gesehen

    private val gestartet = AtomicBoolean(false)

    // Contents the app no longer fetches from the network (old states on the device are no longer displayed)
    private val VERALTETE_INHALTE = setOf("datenbuendel", "senat", "kongress")
    @Volatile private var ordner: File? = null
    @Volatile private var geaendert = false
    private val naechsterAbruf = ConcurrentHashMap<String, Long>()

    // Both master keys; a bundle is valid with either of the two (now only for verification in the test and the tools).
    val schluessel: List<ByteArray> by lazy { listOf(Quellenbuendel.hex(SCHLUESSEL), Quellenbuendel.hex(ERSATZ_SCHLUESSEL)) }

    // ------------------------------------------------------------ Start and loading

    // Once per process: load counters and save them regularly. A bundle from the network stored earlier is removed.
    fun startUp(datenOrdner: File, scope: CoroutineScope) {
        if (!gestartet.compareAndSet(false, true)) return
        val o = File(datenOrdner, "quellen")
        ordner = o
        AbrufAblage.startUp(o)
        runCatching { for (n in listOf("quellen.json", "quellen.json.sig", "geprueft.txt")) File(o, n).delete() }
        runCatching { _gesundheit.value = Quellenbuendel.parseHealth(File(o, "gesundheit.json").readText()) }
        runCatching { _inhalte.value = Quellenbuendel.parseContentStates(File(o, "inhalte.txt").readText()).filterKeys { it !in VERALTETE_INHALTE } }
        runCatching { _gesehen.value = File(o, "gesehen.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() }
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(60_000)
                if (geaendert) runCatching { persistSourceHealth() }
            }
        }
    }

    // ------------------------------------------------------------ Values for readers

    // Field name for a reader; standard if the bundle names none.
    fun fieldOf(quelle: String, name: String, standard: String): String =
        aktiv.quelle(quelle).felder[name]?.takeIf { it.isNotBlank() } ?: standard

    // Comma-separated field list for a reader.
    fun fieldsOf(quelle: String, name: String, standard: List<String>): List<String> =
        aktiv.quelle(quelle).felder[name]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() } ?: standard

    // Tuning knob from the bundle (tuning).
    fun sourceSetting(name: String, standard: Double): Double = aktiv.einstellungen[name] ?: standard

    // Own project address by name (repo, releases, releasesApi, issues, spenden, lizenz).
    fun link(name: String, standard: String): String = aktiv.links[name] ?: standard

    // Notices of the bundle that have not been dismissed yet.
    fun structureClues(): List<Quellenbuendel.Hinweis> = aktiv.hinweise.filter { it.appliesTo(Aktualisierung.FASSUNG) && it.id !in _gesehen.value }

    fun markNoteSeen(id: String) {
        _gesehen.update { it + id }
        ordner?.let { o -> runCatching { o.mkdirs(); File(o, "gesehen.txt").writeText(_gesehen.value.joinToString("\n")) } }
    }

    // For tests only: set a bundle without signature (null: built-in) and clear all counters.
    internal fun resetForTest(b: Quellenbuendel.Buendel?) {
        aktiv = b ?: Quellenbuendel.EINGEBAUT
        _gesundheit.value = emptyMap()
        _inhalte.value = emptyMap()
        AbrufAblage.resetState()
        naechsterAbruf.clear()
    }

    fun resetHealthCounters() {
        _gesundheit.value = emptyMap()
        AbrufAblage.resetState()
        geaendert = true
        runCatching { persistSourceHealth() }
    }

    // A content arrived readable (ok) or unreadable; the data sources page shows when it was last valid.
    fun contentParsed(inhalt: String, ok: Boolean) {
        _inhalte.update { m -> m + (inhalt to Quellenbuendel.contentParsed(m[inhalt], ok, app.tryfolio.engine.Uhr.nowValue())) }
        geaendert = true
    }

    // Reading with counter: if the reader delivers nothing or only an empty list although a response came, this counts as DRIFT of the
    // source and the content does not count as validly fetched; otherwise the time is remembered.
    fun <T> readFrom(quelle: String, inhalt: String, leser: () -> T?): T? {
        val r = runCatching(leser).getOrNull()
        val leer = r == null || (r is Collection<*> && r.isEmpty()) || (r is Map<*, *> && r.isEmpty())
        if (leer) recordSchemaDrift(quelle)
        contentParsed(inhalt, !leer)
        return r
    }

    // Count an unexpected form (DRIFT), e.g. when a reader does not understand the response.
    fun recordSchemaDrift(quelle: String) = countThem(quelle) { Quellenbuendel.fehler(it, System.currentTimeMillis(), Fehler.FORM) }

    // Count and throw: for readers that are to report an unreadable response.
    fun failUnexpected(quelle: String, was: String): Nothing {
        recordSchemaDrift(quelle)
        throw UnerwarteteAntwort(quelle, was)
    }

    private fun countThem(quelle: String, ausnahme: Throwable? = null, f: (Gesundheit) -> Gesundheit) {
        var vorher = 0
        var neu = Gesundheit()
        _gesundheit.update { m -> vorher = m[quelle]?.fehler ?: 0; neu = f(m[quelle] ?: Gesundheit()); m + (quelle to neu) }
        geaendert = true
        // Error log (error report): only source, type, status and class of the exception, never address or response
        if (neu.fehler > vorher && neu.art != Fehler.AUS) {
            app.tryfolio.engine.Fehlerprotokoll.reportIt(
                "fetch",
                quelle + " " + app.tryfolio.engine.Fehlerbericht.kindFor(neu.art?.name) + (if (neu.code > 0) " " + neu.code else "") + (ausnahme?.let { " " + (it::class.simpleName ?: "IOException") } ?: ""),
            )
        }
    }

    // Counter of a host within a group with several operators (key gruppe@host); without entry in the error log
    private fun countHostHealth(zaehler: String?, f: (Gesundheit) -> Gesundheit) {
        if (zaehler == null) return
        _gesundheit.update { m -> m + (zaehler to f(m[zaehler] ?: Gesundheit())) }
        geaendert = true
    }

    private fun persistSourceHealth() {
        val o = ordner ?: return
        geaendert = false
        o.mkdirs()
        app.tryfolio.plattform.SichereDatei(File(o, "gesundheit.json")).writeOut(Quellenbuendel.serializeHealth(_gesundheit.value).toByteArray())
        app.tryfolio.plattform.SichereDatei(File(o, "inhalte.txt")).writeOut(Quellenbuendel.serializeContentStates(_inhalte.value).toByteArray())
    }

    // ------------------------------------------------------------ Interceptor for OkHttp

    // Minimum interval per source: waits at most ten seconds.
    private fun keepRequestSpacing(id: String, ms: Int) {
        if (ms <= 0) return
        val jetzt = System.currentTimeMillis()
        var warten = 0L
        naechsterAbruf.compute(id) { _, n ->
            val start = maxOf(jetzt, n ?: 0L)
            warten = start - jetzt
            start + ms
        }
        if (warten > 0) Thread.sleep(minOf(warten, 10_000L))
    }

    // Host for the error log: only public names, no address and no host in the own network (the person's own servers)
    internal fun hostForLog(host: String): String {
        val h = host.lowercase().trimEnd('.')
        val privat = !h.contains('.') || h.contains(':') || h.all { it.isDigit() || it == '.' } || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".internal")
        return if (privat) "[host]" else h
    }

    // Hosts without a source in the bundle (news feeds, pages of agencies and exchanges): 429 blocks the host, 403 and 503 with
    // Retry-After the address without query part. The block is stored on the device; a success lifts it. GET only.
    val abfangSonstige = Interceptor { chain ->
        val anfrage = chain.request()
        val host = anfrage.url.host
        if (anfrage.method != "GET" || Quellenbuendel.sourceForHost(host) != null) return@Interceptor chain.proceed(anfrage)
        val hostSchluessel = "h:$host"
        val adressSchluessel = "u:$host${anfrage.url.encodedPath}"
        val jetzt = System.currentTimeMillis()
        if (AbrufAblage.blockedUntil(hostSchluessel) > jetzt || AbrufAblage.blockedUntil(adressSchluessel) > jetzt) throw IOException("host $host paused")
        val antwort = try {
            chain.proceed(anfrage)
        } catch (e: IOException) {
            if (!chain.call().isCanceled()) app.tryfolio.engine.Fehlerprotokoll.reportIt("fetch", "host " + hostForLog(host) + " " + (e::class.simpleName ?: "IOException"))
            throw e
        }
        if (antwort.code == 429 || antwort.code == 403 || antwort.code >= 500) {
            app.tryfolio.engine.Fehlerprotokoll.reportIt("fetch", "host " + hostForLog(host) + " " + antwort.code)
        }
        val warten = antwort.header("Retry-After")
        when {
            antwort.code == 429 -> AbrufAblage.rejectionOf(hostSchluessel, 429, warten)
            antwort.code == 403 -> AbrufAblage.rejectionOf(adressSchluessel, 403, warten)
            antwort.code == 503 && warten != null -> AbrufAblage.rejectionOf(adressSchluessel, 503, warten)
            antwort.isSuccessful -> { AbrufAblage.markSuccess(hostSchluessel); AbrufAblage.markSuccess(adressSchluessel) }
        }
        antwort
    }

    // Hosts where 403 only means „not in the plan“ (blocks come there as 429). The source remembers this itself,
    // a pause of the whole group would stop the free fetches too.
    private val TARIF_403 = listOf("finnhub.io")

    internal fun isPlanOnly403(host: String): Boolean = TARIF_403.any { host == it || host.endsWith(".$it") }

    // The SEC answers an address without a file (daily directory of a day without publication, report not yet filed) with
    // 403 and an error page of the file storage (AccessDenied). That is no throttling: only the address rests (backoff), not the
    // whole source. The SEC's block pages (Rate Threshold, Undeclared Automated Tool) and 403 without readable text remain a block.
    internal fun isMissingSecFile(host: String, antwort: Response): Boolean {
        if (!Browserkennung.isSecHost(host)) return false
        val text = runCatching { antwort.peekBody(2048).string() }.getOrNull() ?: return false
        return isMissingSecFile(text)
    }

    internal fun isMissingSecFile(text: String): Boolean =
        text.contains("<Code>AccessDenied</Code>") && !text.contains("Request Rate", ignoreCase = true) && !text.contains("Automated", ignoreCase = true)

    // Application interceptor in MarketApi. Hosts without a source (DeepL, feeds) pass through unchanged.
    val abfang = Interceptor { chain ->
        val anfrage = chain.request()
        // [0.81] Source switched off by the user (data sources page): the fetch ends immediately, without counting as an error of the source
        app.tryfolio.engine.Quellenwahl.sourceKeyForHost(anfrage.url.host)?.let { k ->
            if (app.tryfolio.engine.Quellenwahl.isDisabledByUser(k)) throw IOException("source $k switched off by user")
        }
        val id = Quellenbuendel.sourceForHost(anfrage.url.host) ?: return@Interceptor chain.proceed(anfrage)
        val q = aktiv.quelle(id)
        val jetzt = System.currentTimeMillis()
        if (q.aus) {
            countThem(id) { Quellenbuendel.fehler(it, jetzt, Fehler.AUS) }
            throw IOException("source $id switched off")
        }
        // After 403/429 the source stays silent for a while.
        // The block is stored on the device (AbrufAblage) and also applies after an app restart.
        // In groups with several operators the pause applies per host: the refusal of one host does not stop the others.
        val sperre = Quellenbuendel.blockKey(id, anfrage.url.host)
        val hostZaehler = Quellenbuendel.hostCounterKey(id, anfrage.url.host)
        if (AbrufAblage.blockedUntil(sperre) > jetzt) throw IOException("source $id paused")
        // Missing file at the SEC (403 with error page of the file storage): only this address rests, not the source
        val dateiSchluessel = "u:${anfrage.url.host}${anfrage.url.encodedPath}"
        if (Browserkennung.isSecHost(anfrage.url.host) && AbrufAblage.blockedUntil(dateiSchluessel) > jetzt) throw IOException("source $id path paused")
        keepRequestSpacing(id, q.abstandMs)

        val (host, pfad) = Quellenbuendel.rewriteRequest(q, anfrage.url.host, anfrage.url.encodedPath)
        val basis = anfrage.newBuilder()
        q.kopf.forEach { (k, v) -> if (anfrage.header(k) == null) basis.header(k, v) }
        val vorlage = basis.build()
        val kette = if (q.zeitlimitMs > 0) chain.withReadTimeout(q.zeitlimitMs, TimeUnit.MILLISECONDS).withConnectTimeout(minOf(q.zeitlimitMs, 15_000), TimeUnit.MILLISECONDS) else chain
        // Fallback hosts only for fetches without a body, so that nothing is sent twice
        val hosts = if (anfrage.method == "GET" || anfrage.method == "HEAD") {
            Quellenbuendel.hostAttempts(q, host, Quellenbuendel.activeDetour(_gesundheit.value[id], jetzt))
        } else listOf(host)

        var letzterFehler: IOException? = null
        for ((i, h) in hosts.withIndex()) {
            val url = anfrage.url.newBuilder().host(h).encodedPath(pfad).build()
            val antwort: Response = try {
                kette.proceed(vorlage.newBuilder().url(url).build())
            } catch (e: IOException) {
                // Cancelled fetches (page left) do not count
                if (chain.call().isCanceled()) throw e
                val netzFehler = if (e is SocketTimeoutException || e is InterruptedIOException) Fehler.ZEIT else Fehler.NETZ
                countThem(id, e) { Quellenbuendel.fehler(it, System.currentTimeMillis(), netzFehler) }
                countHostHealth(hostZaehler) { Quellenbuendel.fehler(it, System.currentTimeMillis(), netzFehler) }
                letzterFehler = e
                continue
            }
            val leer = antwort.body?.contentLength() == 0L
            val dateiFehlt = antwort.code == 403 && isMissingSecFile(h, antwort)
            if (dateiFehlt) AbrufAblage.rejectionOf(dateiSchluessel, 403, null, 0L)
            val ausgang = if (antwort.code == 403 && (isPlanOnly403(h) || dateiFehlt)) Ausgang.NEUTRAL else Quellenbuendel.classify(antwort.code, leer)
            when (ausgang) {
                Ausgang.OK -> {
                    AbrufAblage.markSuccess(sperre)
                    if (Browserkennung.isSecHost(h)) AbrufAblage.markSuccess(dateiSchluessel)
                    countThem(id) { Quellenbuendel.markSuccess(it, System.currentTimeMillis(), if (h != anfrage.url.host) h else "") }
                    countHostHealth(hostZaehler) { Quellenbuendel.markSuccess(it, System.currentTimeMillis(), if (h != anfrage.url.host) h else "") }
                    return@Interceptor antwort
                }
                Ausgang.NEUTRAL -> return@Interceptor antwort
                Ausgang.GESPERRT -> {
                    countThem(id) { Quellenbuendel.fehler(it, System.currentTimeMillis(), Fehler.GESPERRT, antwort.code) }
                    countHostHealth(hostZaehler) { Quellenbuendel.fehler(it, System.currentTimeMillis(), Fehler.GESPERRT, antwort.code) }
                    // Retry-After, otherwise staggered (5 minutes to 12 hours); the bundle's pause applies as a minimum
                    AbrufAblage.rejectionOf(sperre, antwort.code, antwort.header("Retry-After"), q.pauseMs.toLong())
                    return@Interceptor antwort
                }
                Ausgang.LEER, Ausgang.SERVER -> {
                    countThem(id) { Quellenbuendel.fehler(it, System.currentTimeMillis(), if (antwort.code >= 500) Fehler.SERVER else Fehler.LEER, antwort.code) }
                    countHostHealth(hostZaehler) { Quellenbuendel.fehler(it, System.currentTimeMillis(), if (antwort.code >= 500) Fehler.SERVER else Fehler.LEER, antwort.code) }
                    // 503 with Retry-After means: come back later, even across a restart
                    if (antwort.code == 503 && antwort.header("Retry-After") != null) AbrufAblage.rejectionOf(sperre, 503, antwort.header("Retry-After"), 0L)
                    if (i == hosts.lastIndex) return@Interceptor antwort
                    antwort.close()
                }
            }
        }
        throw letzterFehler ?: IOException("no answer from $id")
    }
}
