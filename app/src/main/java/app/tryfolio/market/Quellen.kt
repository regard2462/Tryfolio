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

// Antwort einer Quelle in unerwarteter Form (Feld fehlt, JSON kaputt). Leser werfen sie statt still leer zu bleiben;
// gezaehlt wird sie als DRIFT der Quelle.
class UnerwarteteAntwort(val quelle: String, val was: String) : IOException("unexpected response from $quelle: $was")

// Selbstreparatur der Datenquellen (seit 5.92), Laufzeitteil. Alle Abrufe ueber MarketApi laufen durch abfang: Abschalter,
// Umzug von Hosts und Pfaden, Kopfzeilen aus dem Buendel, Ersatzhosts bei Fehlern, Pause nach 403/429 und die
// Gesundheitszaehler je Quelle. Es gilt das eingebaute Buendel (Quellenbuendel.EINGEBAUT); die App holt kein Buendel aus dem Netz.
object Quellen {
    // Oeffentlicher Ed25519-Schluessel des Buendels. Der private liegt nur beim Herausgeber (tools/quellen/signieren.py).
    const val SCHLUESSEL = "d343f2ac7b8b0cf943d15731ac429516317f6c83a48d478bcbe99a8111206582"

    // Ersatz-Hauptschluessel: ein Buendel gilt mit dem Hauptschluessel oder mit diesem. Der private Teil liegt getrennt vom
    // Hauptschluessel (tools/quellen/signieren.py neu ersatz), damit der Verlust einer Schluesseldatei die Fernkorrektur
    // nicht beendet.
    const val ERSATZ_SCHLUESSEL = "36223a27ec3195c31a0734f69aa196034c30a9e76cc996d315db769ab4234f02"

    @Volatile var aktiv: Quellenbuendel.Buendel = Quellenbuendel.EINGEBAUT
        private set

    private val _gesundheit = MutableStateFlow<Map<String, Gesundheit>>(emptyMap())
    val gesundheit: StateFlow<Map<String, Gesundheit>> = _gesundheit

    // Zuletzt gueltig gelesene Inhalte (Seite Datenquellen: "zuletzt gueltig geholt vor N Tagen")
    private val _inhalte = MutableStateFlow<Map<String, Quellenbuendel.InhaltStand>>(emptyMap())
    val inhalte: StateFlow<Map<String, Quellenbuendel.InhaltStand>> = _inhalte

    private val _gesehen = MutableStateFlow<Set<String>>(emptySet())
    val gesehen: StateFlow<Set<String>> = _gesehen

    private val gestartet = AtomicBoolean(false)

    // Inhalte, die die App nicht mehr aus dem Netz holt (alte Staende auf dem Geraet werden nicht mehr angezeigt)
    private val VERALTETE_INHALTE = setOf("datenbuendel", "senat", "kongress")
    @Volatile private var ordner: File? = null
    @Volatile private var geaendert = false
    private val naechsterAbruf = ConcurrentHashMap<String, Long>()

    // Beide Hauptschluessel; ein Buendel gilt mit einem von beiden (nur noch fuer die Pruefung im Test und die Werkzeuge).
    val schluessel: List<ByteArray> by lazy { listOf(Quellenbuendel.hex(SCHLUESSEL), Quellenbuendel.hex(ERSATZ_SCHLUESSEL)) }

    // ------------------------------------------------------------ Start und Laden

    // Einmal je Prozess: Zaehler laden und regelmaessig sichern. Ein frueher gespeichertes Buendel aus dem Netz wird entfernt.
    fun starten(datenOrdner: File, scope: CoroutineScope) {
        if (!gestartet.compareAndSet(false, true)) return
        val o = File(datenOrdner, "quellen")
        ordner = o
        AbrufAblage.starten(o)
        runCatching { for (n in listOf("quellen.json", "quellen.json.sig", "geprueft.txt")) File(o, n).delete() }
        runCatching { _gesundheit.value = Quellenbuendel.gesundheitLesen(File(o, "gesundheit.json").readText()) }
        runCatching { _inhalte.value = Quellenbuendel.inhalteLesen(File(o, "inhalte.txt").readText()).filterKeys { it !in VERALTETE_INHALTE } }
        runCatching { _gesehen.value = File(o, "gesehen.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() }
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(60_000)
                if (geaendert) runCatching { gesundheitSichern() }
            }
        }
    }

    // ------------------------------------------------------------ Werte fuer Leser

    // Feldname fuer einen Leser; standard, wenn das Buendel keinen nennt.
    fun feld(quelle: String, name: String, standard: String): String =
        aktiv.quelle(quelle).felder[name]?.takeIf { it.isNotBlank() } ?: standard

    // Kommagetrennte Feldliste fuer einen Leser.
    fun felder(quelle: String, name: String, standard: List<String>): List<String> =
        aktiv.quelle(quelle).felder[name]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() } ?: standard

    // Einstellrad aus dem Buendel (tuning).
    fun einstellung(name: String, standard: Double): Double = aktiv.einstellungen[name] ?: standard

    // Eigene Projektadresse nach Namen (repo, releases, releasesApi, issues, spenden, lizenz).
    fun link(name: String, standard: String): String = aktiv.links[name] ?: standard

    // Hinweise des Buendels, die noch nicht weggeklickt sind.
    fun hinweise(): List<Quellenbuendel.Hinweis> = aktiv.hinweise.filter { it.gilt(Aktualisierung.FASSUNG) && it.id !in _gesehen.value }

    fun hinweisGesehen(id: String) {
        _gesehen.update { it + id }
        ordner?.let { o -> runCatching { o.mkdirs(); File(o, "gesehen.txt").writeText(_gesehen.value.joinToString("\n")) } }
    }

    // Nur fuer Tests: ein Buendel ohne Signatur setzen (null: eingebaut) und alle Zaehler leeren.
    internal fun fuerTest(b: Quellenbuendel.Buendel?) {
        aktiv = b ?: Quellenbuendel.EINGEBAUT
        _gesundheit.value = emptyMap()
        _inhalte.value = emptyMap()
        AbrufAblage.zuruecksetzen()
        naechsterAbruf.clear()
    }

    fun zaehlerZuruecksetzen() {
        _gesundheit.value = emptyMap()
        AbrufAblage.zuruecksetzen()
        geaendert = true
        runCatching { gesundheitSichern() }
    }

    // Ein Inhalt kam lesbar (ok) oder unlesbar an; die Seite Datenquellen zeigt, wann er zuletzt gueltig war.
    fun inhaltGelesen(inhalt: String, ok: Boolean) {
        _inhalte.update { m -> m + (inhalt to Quellenbuendel.inhaltGelesen(m[inhalt], ok, app.tryfolio.engine.Uhr.jetzt())) }
        geaendert = true
    }

    // Lesen mit Zaehler: liefert der Leser nichts oder nur eine leere Liste, obwohl eine Antwort kam, zaehlt das als DRIFT der
    // Quelle und der Inhalt gilt nicht als gueltig geholt; sonst wird der Zeitpunkt gemerkt.
    fun <T> lesen(quelle: String, inhalt: String, leser: () -> T?): T? {
        val r = runCatching(leser).getOrNull()
        val leer = r == null || (r is Collection<*> && r.isEmpty()) || (r is Map<*, *> && r.isEmpty())
        if (leer) drift(quelle)
        inhaltGelesen(inhalt, !leer)
        return r
    }

    // Unerwartete Form zaehlen (DRIFT), etwa wenn ein Leser die Antwort nicht versteht.
    fun drift(quelle: String) = zaehlen(quelle) { Quellenbuendel.fehler(it, System.currentTimeMillis(), Fehler.FORM) }

    // Zaehlen und werfen: fuer Leser, die eine unlesbare Antwort melden sollen.
    fun unerwartet(quelle: String, was: String): Nothing {
        drift(quelle)
        throw UnerwarteteAntwort(quelle, was)
    }

    private fun zaehlen(quelle: String, ausnahme: Throwable? = null, f: (Gesundheit) -> Gesundheit) {
        var vorher = 0
        var neu = Gesundheit()
        _gesundheit.update { m -> vorher = m[quelle]?.fehler ?: 0; neu = f(m[quelle] ?: Gesundheit()); m + (quelle to neu) }
        geaendert = true
        // Fehlerprotokoll (Fehlerbericht): nur Quelle, Art, Status und Klasse der Ausnahme, nie Adresse oder Antwort
        if (neu.fehler > vorher && neu.art != Fehler.AUS) {
            app.tryfolio.engine.Fehlerprotokoll.melden(
                "fetch",
                quelle + " " + app.tryfolio.engine.Fehlerbericht.art(neu.art?.name) + (if (neu.code > 0) " " + neu.code else "") + (ausnahme?.let { " " + (it::class.simpleName ?: "IOException") } ?: ""),
            )
        }
    }

    // Zaehler eines Hosts innerhalb einer Gruppe mit mehreren Betreibern (Schluessel gruppe@host); ohne Eintrag im Fehlerprotokoll
    private fun zaehlenHost(zaehler: String?, f: (Gesundheit) -> Gesundheit) {
        if (zaehler == null) return
        _gesundheit.update { m -> m + (zaehler to f(m[zaehler] ?: Gesundheit())) }
        geaendert = true
    }

    private fun gesundheitSichern() {
        val o = ordner ?: return
        geaendert = false
        o.mkdirs()
        app.tryfolio.plattform.SichereDatei(File(o, "gesundheit.json")).schreiben(Quellenbuendel.gesundheitText(_gesundheit.value).toByteArray())
        app.tryfolio.plattform.SichereDatei(File(o, "inhalte.txt")).schreiben(Quellenbuendel.inhalteText(_inhalte.value).toByteArray())
    }

    // ------------------------------------------------------------ Abfang fuer OkHttp

    // Mindestabstand je Quelle: wartet hoechstens zehn Sekunden.
    private fun abstandHalten(id: String, ms: Int) {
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

    // Host fuer das Fehlerprotokoll: nur oeffentliche Namen, keine Adresse und kein Rechner im eigenen Netz (eigene Server der Person)
    internal fun hostFuerProtokoll(host: String): String {
        val h = host.lowercase().trimEnd('.')
        val privat = !h.contains('.') || h.contains(':') || h.all { it.isDigit() || it == '.' } || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".internal")
        return if (privat) "[host]" else h
    }

    // Hosts ohne Quelle im Buendel (Nachrichtenfeeds, Seiten der Behoerden und Boersen): 429 sperrt den Host, 403 und 503 mit
    // Retry-After die Adresse ohne Abfrageteil. Die Sperre steht auf dem Geraet; ein Erfolg hebt sie auf. Nur GET.
    val abfangSonstige = Interceptor { chain ->
        val anfrage = chain.request()
        val host = anfrage.url.host
        if (anfrage.method != "GET" || Quellenbuendel.quelleZu(host) != null) return@Interceptor chain.proceed(anfrage)
        val hostSchluessel = "h:$host"
        val adressSchluessel = "u:$host${anfrage.url.encodedPath}"
        val jetzt = System.currentTimeMillis()
        if (AbrufAblage.gesperrtBis(hostSchluessel) > jetzt || AbrufAblage.gesperrtBis(adressSchluessel) > jetzt) throw IOException("host $host paused")
        val antwort = try {
            chain.proceed(anfrage)
        } catch (e: IOException) {
            if (!chain.call().isCanceled()) app.tryfolio.engine.Fehlerprotokoll.melden("fetch", "host " + hostFuerProtokoll(host) + " " + (e::class.simpleName ?: "IOException"))
            throw e
        }
        if (antwort.code == 429 || antwort.code == 403 || antwort.code >= 500) {
            app.tryfolio.engine.Fehlerprotokoll.melden("fetch", "host " + hostFuerProtokoll(host) + " " + antwort.code)
        }
        val warten = antwort.header("Retry-After")
        when {
            antwort.code == 429 -> AbrufAblage.ablehnung(hostSchluessel, 429, warten)
            antwort.code == 403 -> AbrufAblage.ablehnung(adressSchluessel, 403, warten)
            antwort.code == 503 && warten != null -> AbrufAblage.ablehnung(adressSchluessel, 503, warten)
            antwort.isSuccessful -> { AbrufAblage.erfolg(hostSchluessel); AbrufAblage.erfolg(adressSchluessel) }
        }
        antwort
    }

    // Hosts, bei denen 403 nur „nicht im Tarif“ heisst (Sperren kommen dort als 429). Die Quelle merkt sich das selbst,
    // eine Pause der ganzen Gruppe wuerde die freien Abrufe mit anhalten.
    private val TARIF_403 = listOf("finnhub.io")

    internal fun nurTarif403(host: String): Boolean = TARIF_403.any { host == it || host.endsWith(".$it") }

    // Die SEC antwortet auf eine Adresse ohne Datei (Tagesverzeichnis eines Tages ohne Veroeffentlichung, noch nicht abgelegter Bericht) mit
    // 403 und einer Fehlerseite des Dateispeichers (AccessDenied). Das ist keine Drosselung: Es ruht nur die Adresse (Staffel), nicht die
    // ganze Quelle. Die Sperrseiten der SEC (Rate Threshold, Undeclared Automated Tool) und 403 ohne lesbaren Text bleiben eine Sperre.
    internal fun fehlendeSecDatei(host: String, antwort: Response): Boolean {
        if (!Browserkennung.istSec(host)) return false
        val text = runCatching { antwort.peekBody(2048).string() }.getOrNull() ?: return false
        return fehlendeSecDatei(text)
    }

    internal fun fehlendeSecDatei(text: String): Boolean =
        text.contains("<Code>AccessDenied</Code>") && !text.contains("Request Rate", ignoreCase = true) && !text.contains("Automated", ignoreCase = true)

    // Anwendungs-Interceptor in MarketApi. Hosts ohne Quelle (DeepL, Feeds) laufen unveraendert durch.
    val abfang = Interceptor { chain ->
        val anfrage = chain.request()
        // [0.81] Quelle vom Nutzer abgeschaltet (Seite Datenquellen): Abruf endet sofort, ohne als Fehler der Quelle zu zaehlen
        app.tryfolio.engine.Quellenwahl.quelleZuHost(anfrage.url.host)?.let { k ->
            if (app.tryfolio.engine.Quellenwahl.nutzerAus(k)) throw IOException("source $k switched off by user")
        }
        val id = Quellenbuendel.quelleZu(anfrage.url.host) ?: return@Interceptor chain.proceed(anfrage)
        val q = aktiv.quelle(id)
        val jetzt = System.currentTimeMillis()
        if (q.aus) {
            zaehlen(id) { Quellenbuendel.fehler(it, jetzt, Fehler.AUS) }
            throw IOException("source $id switched off")
        }
        // Nach 403/429 bleibt die Quelle eine Weile still.
        // Die Sperre steht auf dem Geraet (AbrufAblage) und gilt auch nach einem Neustart der App.
        // In Gruppen mit mehreren Betreibern gilt die Pause je Host: die Ablehnung eines Hosts haelt die anderen nicht an.
        val sperre = Quellenbuendel.sperrSchluessel(id, anfrage.url.host)
        val hostZaehler = Quellenbuendel.hostZaehler(id, anfrage.url.host)
        if (AbrufAblage.gesperrtBis(sperre) > jetzt) throw IOException("source $id paused")
        // Fehlende Datei bei der SEC (403 mit Fehlerseite des Dateispeichers): nur diese Adresse ruht, nicht die Quelle
        val dateiSchluessel = "u:${anfrage.url.host}${anfrage.url.encodedPath}"
        if (Browserkennung.istSec(anfrage.url.host) && AbrufAblage.gesperrtBis(dateiSchluessel) > jetzt) throw IOException("source $id path paused")
        abstandHalten(id, q.abstandMs)

        val (host, pfad) = Quellenbuendel.umschreiben(q, anfrage.url.host, anfrage.url.encodedPath)
        val basis = anfrage.newBuilder()
        q.kopf.forEach { (k, v) -> if (anfrage.header(k) == null) basis.header(k, v) }
        val vorlage = basis.build()
        val kette = if (q.zeitlimitMs > 0) chain.withReadTimeout(q.zeitlimitMs, TimeUnit.MILLISECONDS).withConnectTimeout(minOf(q.zeitlimitMs, 15_000), TimeUnit.MILLISECONDS) else chain
        // Ersatzhosts nur fuer Abrufe ohne Koerper, damit nichts doppelt gesendet wird
        val hosts = if (anfrage.method == "GET" || anfrage.method == "HEAD") {
            Quellenbuendel.versuche(q, host, Quellenbuendel.umwegAktiv(_gesundheit.value[id], jetzt))
        } else listOf(host)

        var letzterFehler: IOException? = null
        for ((i, h) in hosts.withIndex()) {
            val url = anfrage.url.newBuilder().host(h).encodedPath(pfad).build()
            val antwort: Response = try {
                kette.proceed(vorlage.newBuilder().url(url).build())
            } catch (e: IOException) {
                // Abgebrochene Abrufe (Seite verlassen) zaehlen nicht
                if (chain.call().isCanceled()) throw e
                val netzFehler = if (e is SocketTimeoutException || e is InterruptedIOException) Fehler.ZEIT else Fehler.NETZ
                zaehlen(id, e) { Quellenbuendel.fehler(it, System.currentTimeMillis(), netzFehler) }
                zaehlenHost(hostZaehler) { Quellenbuendel.fehler(it, System.currentTimeMillis(), netzFehler) }
                letzterFehler = e
                continue
            }
            val leer = antwort.body?.contentLength() == 0L
            val dateiFehlt = antwort.code == 403 && fehlendeSecDatei(h, antwort)
            if (dateiFehlt) AbrufAblage.ablehnung(dateiSchluessel, 403, null, 0L)
            val ausgang = if (antwort.code == 403 && (nurTarif403(h) || dateiFehlt)) Ausgang.NEUTRAL else Quellenbuendel.einordnen(antwort.code, leer)
            when (ausgang) {
                Ausgang.OK -> {
                    AbrufAblage.erfolg(sperre)
                    if (Browserkennung.istSec(h)) AbrufAblage.erfolg(dateiSchluessel)
                    zaehlen(id) { Quellenbuendel.erfolg(it, System.currentTimeMillis(), if (h != anfrage.url.host) h else "") }
                    zaehlenHost(hostZaehler) { Quellenbuendel.erfolg(it, System.currentTimeMillis(), if (h != anfrage.url.host) h else "") }
                    return@Interceptor antwort
                }
                Ausgang.NEUTRAL -> return@Interceptor antwort
                Ausgang.GESPERRT -> {
                    zaehlen(id) { Quellenbuendel.fehler(it, System.currentTimeMillis(), Fehler.GESPERRT, antwort.code) }
                    zaehlenHost(hostZaehler) { Quellenbuendel.fehler(it, System.currentTimeMillis(), Fehler.GESPERRT, antwort.code) }
                    // Retry-After, sonst gestaffelt (5 Minuten bis 12 Stunden); die Pause des Buendels gilt als Mindestwert
                    AbrufAblage.ablehnung(sperre, antwort.code, antwort.header("Retry-After"), q.pauseMs.toLong())
                    return@Interceptor antwort
                }
                Ausgang.LEER, Ausgang.SERVER -> {
                    zaehlen(id) { Quellenbuendel.fehler(it, System.currentTimeMillis(), if (antwort.code >= 500) Fehler.SERVER else Fehler.LEER, antwort.code) }
                    zaehlenHost(hostZaehler) { Quellenbuendel.fehler(it, System.currentTimeMillis(), if (antwort.code >= 500) Fehler.SERVER else Fehler.LEER, antwort.code) }
                    // 503 mit Retry-After heisst: spaeter wiederkommen, auch ueber einen Neustart hinweg
                    if (antwort.code == 503 && antwort.header("Retry-After") != null) AbrufAblage.ablehnung(sperre, 503, antwort.header("Retry-After"), 0L)
                    if (i == hosts.lastIndex) return@Interceptor antwort
                    antwort.close()
                }
            }
        }
        throw letzterFehler ?: IOException("no answer from $id")
    }
}
