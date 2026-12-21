package app.tryfolio.data

import app.tryfolio.engine.Trading
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

// Aenderungen und Schreibvorgaenge laufen nacheinander, damit ein aelterer Stand keinen neueren Trade ueberschreibt.
// Neben dem Konto liegen die Unternehmensstammdaten in einer eigenen Datei.
// Mit App-Sperre liegt das Konto mit AES-256-GCM verschluesselt in account.json. Bis zum Entsperren zeigt der
// Speicher ein leeres Konto und schreibt nichts, damit die verschluesselte Datei nie durch ein leeres ersetzt wird.
class Store(dir: File, scope: CoroutineScope) {
    val ordner: File = dir
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val _depotVerzeichnis = MutableStateFlow(DepotVerwaltung085.laden(dir))
    val depotVerzeichnis: StateFlow<DepotVerwaltung085.Verzeichnis> = _depotVerzeichnis.asStateFlow()
    private val file: SichereDatei get() = SichereDatei(DepotVerwaltung085.dateiFuer(ordner, _depotVerzeichnis.value.aktiv))
    private val bakDatei = File(dir, "account.bak.json")
    private val zeitreiseDatei = File(dir, "timetravel.json")
    private val companiesFile = SichereDatei(File(dir, "companies.json"))
    private val mutationLock = Any()
    private val writes = Channel<Unit>(Channel.CONFLATED)
    private val schreibLock = Mutex()

    // Datenschluessel der App-Sperre, solange entsperrt; null ohne Sperre.
    @Volatile private var schluessel: ByteArray? = null
    private val _gesperrt = MutableStateFlow(false)

    // Die Kontodatei ist da, liess sich aber nicht lesen (von einem anderen Programm gesperrt, Datentraeger kurz weg). Dann gilt der
    // Speicher als gesperrt: ein leeres Konto, geschrieben wird nichts, und der Lesevorgang wird wiederholt (siehe init).
    @Volatile private var leseSperre = false

    // Die Datei ist verschluesselt und noch nicht entsperrt.
    val gesperrt: StateFlow<Boolean> = _gesperrt.asStateFlow()

    val sperre = Sperre(dir)

    // Verschluesselt, aber sperre.json und ihre Kopie sind weg oder beschaedigt: ohne den Datenschluessel bleibt nur ein Neubeginn.
    val schluesselVerloren: Boolean get() = _gesperrt.value && !leseSperre && !sperre.aktiv
    private val companyWrites = Channel<Map<String, CompanyInfo>>(Channel.UNLIMITED)
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _account = MutableStateFlow(load())
    val account: StateFlow<Account> = _account.asStateFlow()
    private val _companies = MutableStateFlow(loadCompanies())
    val companies: StateFlow<Map<String, CompanyInfo>> = _companies.asStateFlow()

    private val companySerializer = MapSerializer(String.serializer(), CompanyInfo.serializer())

    init {
        if (leseSperre) scope.launch(Dispatchers.IO) {
            var versuch = 0
            while (leseSperre) {
                delay(if (versuch++ < 10) 1_000L else 15_000L)
                erneutLesen()
            }
        }
        scope.launch(Dispatchers.IO) {
            for (signal in writes) schreibLock.withLock { schreibenJetzt() }
        }
        scope.launch(Dispatchers.IO) { runCatching { if (zeitreiseDatei.exists()) zeitreiseDatei.delete() } }
        scope.launch(Dispatchers.IO) {
            for (map in companyWrites) {
                runCatching {
                    // Noch gesperrt (verschluesselte Datei ohne Schluessel): nichts ueberschreiben
                    if (!gesperrtFuer(runCatching { companiesFile.lesen() }.getOrNull())) {
                        companiesFile.schreiben(verpacken(json.encodeToString(companySerializer, map).toByteArray(Charsets.UTF_8)))
                    }
                }
            }
        }
    }

    // Den neuesten Stand schreiben (nur unter schreibLock); verschluesselt, wenn die Sperre eingerichtet ist.
    // false nur, wenn das Schreiben misslang. Eine Meldung vom Laden (LOAD_FAILED) bleibt stehen, sonst waere sie nach Sekunden weg.
    private fun schreibenJetzt(): Boolean {
        if (_gesperrt.value) return true
        return try {
            val klar = json.encodeToString(Account.serializer(), _account.value).toByteArray(Charsets.UTF_8)
            val k = schluessel
            file.schreiben(if (k == null) klar else KENNUNG + app.tryfolio.plattform.Krypto.verschluesseln(k, klar))
            if (_error.value == "SAVE_FAILED") _error.value = null
            true
        } catch (e: Exception) {
            _error.value = "SAVE_FAILED"
            false
        }
    }

    private fun verschluesselt(b: ByteArray): Boolean = b.size >= KENNUNG.size && KENNUNG.indices.all { b[it] == KENNUNG[it] }

    // Weitere Dateien im Datenordner (Rueckblicke, Firmen), verschluesselt wie account.json, sobald die Sperre besteht.
    fun verpacken(klar: ByteArray): ByteArray {
        val k = schluessel ?: return klar
        return KENNUNG + app.tryfolio.plattform.Krypto.verschluesseln(k, klar)
    }

    // Gegenstueck zu verpacken; null, wenn die Datei verschluesselt ist und der Schluessel fehlt (noch gesperrt).
    fun entpacken(roh: ByteArray): ByteArray? {
        if (!verschluesselt(roh)) return roh
        val k = schluessel ?: return null
        return app.tryfolio.plattform.Krypto.entschluesseln(k, roh.copyOfRange(KENNUNG.size, roh.size))
    }

    // Die Datei ist verschluesselt und der Schluessel fehlt noch: dann darf sie nicht ueberschrieben werden.
    fun gesperrtFuer(roh: ByteArray?): Boolean = roh != null && verschluesselt(roh) && schluessel == null

    // Liest die Datei; ein kurzer Lesefehler (Virenscanner, Abgleichdienst) bekommt zwei weitere Versuche.
    private fun geduldigLesen(): Result<ByteArray> {
        var ergebnis = runCatching { file.lesen() }
        for (pause in longArrayOf(80L, 220L)) {
            if (ergebnis.isSuccess) break
            runCatching { Thread.sleep(pause) }
            ergebnis = runCatching { file.lesen() }
        }
        return ergebnis
    }

    private fun load(): Account {
        val verz = _depotVerzeichnis.value
        val haupt = verz.aktiv == DepotVerwaltung085.HAUPT_ID
        val vorhanden = DepotVerwaltung085.dateiFuer(ordner, verz.aktiv).exists()
        val roh = if (vorhanden) geduldigLesen().getOrNull() else null
        if (vorhanden && roh == null) {
            // Vorhanden, aber nicht lesbar: nie mit einem leeren Konto ueberschreiben
            if (haupt) return nichtLesbar()
            _error.value = "LOAD_FAILED"
            _depotVerzeichnis.value = verz.copy(aktiv = DepotVerwaltung085.HAUPT_ID)
            return load()
        }
        if (roh != null && verschluesselt(roh)) {
            // Verschluesselt: bis zum Entsperren ein leeres Konto, geschrieben wird nichts
            leseSperre = false
            _gesperrt.value = true
            return Account()
        }
        var gelesen: Account? = null
        if (roh != null) {
            gelesen = runCatching { json.decodeFromString<Account>(roh.toString(Charsets.UTF_8)) }.getOrNull()
            if (gelesen == null) {
                // Unlesbar (aus einer neueren Fassung oder beschaedigt): Kopie behalten und melden. Gelingt die Kopie nicht (Speicher voll),
                // bleibt die Datei stehen, statt mit dem neuen Konto den einzigen Stand zu ueberschreiben.
                val kopiert = runCatching { File(ordner, "account.unlesbar-${System.currentTimeMillis()}.json").writeBytes(roh) }.isSuccess
                if (haupt && !kopiert) return nichtLesbar()
                _error.value = "LOAD_FAILED"
                if (!haupt) {
                    _depotVerzeichnis.value = verz.copy(aktiv = DepotVerwaltung085.HAUPT_ID)
                    return load()
                }
            }
        }
        // account.bak.json gehoert nur zum Hauptdepot; ohne alles ist es eine neue Installation: leeres Depot, leere Watchlist
        val konto = gelesen
            ?: (if (haupt) runCatching { json.decodeFromString<Account>(bakDatei.readText()) }.getOrNull() else null)
            ?: Trading.fresh()
        leseSperre = false
        return konto
    }

    private fun nichtLesbar(): Account {
        _error.value = "LOAD_BLOCKED"
        leseSperre = true
        _gesperrt.value = true
        return Account()
    }

    // Noch einmal lesen, solange die Datei gesperrt war. Verschwindet sie ganz, bleibt der Speicher gesperrt.
    private suspend fun erneutLesen() = schreibLock.withLock {
        if (!leseSperre || !DepotVerwaltung085.dateiFuer(ordner, _depotVerzeichnis.value.aktiv).exists()) return@withLock
        synchronized(mutationLock) {
            val konto = load()
            if (leseSperre) return@withLock
            if (_error.value == "LOAD_BLOCKED") _error.value = null
            _account.value = konto
            // Verschluesselt: load() hat die Sperre gesetzt, sie endet erst mit dem Entsperren
            _gesperrt.value = runCatching { verschluesselt(file.lesen()) }.getOrDefault(true)
        }
    }

    // Import oder Zuruecksetzen bei nicht lesbarer Datei: sie wird umbenannt und bleibt erhalten, erst dann gilt der Speicher als frei.
    private fun unlesbareBeiseite() = synchronized(mutationLock) {
        if (!leseSperre) return@synchronized
        val alt = DepotVerwaltung085.dateiFuer(ordner, _depotVerzeichnis.value.aktiv)
        if (alt.exists() && !alt.renameTo(File(ordner, "account.unlesbar-${System.currentTimeMillis()}.json"))) return@synchronized
        leseSperre = false
        _gesperrt.value = false
        if (_error.value == "LOAD_BLOCKED") _error.value = null
    }

    private fun loadCompanies(): Map<String, CompanyInfo> =
        runCatching { json.decodeFromString(companySerializer, entpacken(companiesFile.lesen())!!.toString(Charsets.UTF_8)) }.getOrDefault(emptyMap())

    fun update(block: (Account) -> Account) = synchronized(mutationLock) {
        if (_gesperrt.value) return@synchronized
        val current = _account.value
        val next = block(current)
        if (next != current) {
            _account.value = next
            check(writes.trySend(Unit).isSuccess) { "Persistence queue unavailable" }
        }
    }

    // Datenschluessel der App-Sperre (zum Neuverpacken bei geaenderter PIN); null ohne Sperre oder gesperrt.
    val datenschluessel: ByteArray? get() = schluessel

    // Mit dem Datenschluessel k entschluesseln und laden; false, wenn er nicht passt.
    // Eine noch unverschluesselte Datei wird verschluesselt.
    suspend fun entsperren(k: ByteArray): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (!_gesperrt.value) return@withLock schuetzenIntern(k)
            val roh = runCatching { file.lesen() }.getOrNull() ?: return@withLock false
            val klar = app.tryfolio.plattform.Krypto.entschluesseln(k, roh.copyOfRange(KENNUNG.size, roh.size)) ?: return@withLock false
            val konto = runCatching { json.decodeFromString<Account>(klar.toString(Charsets.UTF_8)) }.getOrNull() ?: return@withLock false
            synchronized(mutationLock) {
                schluessel = k
                _account.value = konto
                _gesperrt.value = false
            }
            _companies.value = loadCompanies()
            true
        }
    }

    // Alle Dateien, die zu anderen Depots als dem aktiven gehoeren: Konto und Rueckblicke jedes Depots (das Hauptdepot eingeschlossen,
    // wenn es nicht aktiv ist). Ausser den Eintraegen des Verzeichnisses zaehlt jede depots/depot_<id>.json im Ordner.
    private fun andereDateien(): List<File> {
        val verz = _depotVerzeichnis.value
        val aktivPfade = setOf(
            DepotVerwaltung085.dateiFuer(ordner, verz.aktiv).absolutePath,
            DepotVerwaltung085.rueckblickDatei(ordner, verz.aktiv).absolutePath,
        )
        val aus = LinkedHashMap<String, File>()
        for (id in DepotVerwaltung085.alleIds(ordner, verz)) {
            for (f in listOf(DepotVerwaltung085.dateiFuer(ordner, id), DepotVerwaltung085.rueckblickDatei(ordner, id))) {
                if (f.absolutePath !in aktivPfade && f.exists()) aus[f.absolutePath] = f
            }
        }
        return aus.values.toList()
    }

    // Ab jetzt mit k verschluesselt speichern (Sperre eingerichtet); sofort geschrieben. Die PIN gilt fuer alle Depots: erst werden
    // alle anderen Depotdateien verschluesselt, dann das aktive Konto. Misslingt ein Schritt, kommt alles auf den alten Stand
    // zurueck und die Antwort ist false (nichts liegt halb verschluesselt).
    suspend fun schuetzen(k: ByteArray): Boolean = withContext(Dispatchers.IO) { schreibLock.withLock { schuetzenIntern(k) } }

    // Wie schuetzen, aber nur unter schreibLock aufrufen.
    private fun schuetzenIntern(k: ByteArray): Boolean {
        val alt = schluessel
        val vorher = LinkedHashMap<File, ByteArray>()
        try {
            for (f in andereDateien()) {
                val roh = SichereDatei(f).lesen()
                if (verschluesselt(roh)) continue
                SichereDatei(f).schreiben(KENNUNG + app.tryfolio.plattform.Krypto.verschluesseln(k, roh))
                vorher[f] = roh
            }
            schluessel = k
            if (!schreibenJetzt()) throw java.io.IOException("SAVE_FAILED")
        } catch (e: Exception) {
            for ((f, roh) in vorher) runCatching { SichereDatei(f).schreiben(roh) }
            schluessel = alt
            return false
        }
        companyWrites.trySend(_companies.value)
        runCatching { if (bakDatei.exists()) bakDatei.delete() }
        return true
    }

    // Ab jetzt unverschluesselt speichern (Sperre ausgeschaltet); sofort geschrieben, bevor die Sperre geloescht wird. Alle Depots
    // werden entschluesselt: erst alles lesen und entschluesseln (ein Fehler bricht ab, ohne etwas zu schreiben), dann schreiben;
    // misslingt das, kommt alles auf den verschluesselten Stand zurueck.
    suspend fun freigeben(): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            val alt = schluessel
            val klar = LinkedHashMap<File, Pair<ByteArray, ByteArray>>()
            try {
                for (f in andereDateien()) {
                    val roh = SichereDatei(f).lesen()
                    if (!verschluesselt(roh)) continue
                    val k = entpacken(roh) ?: return@withLock false
                    klar[f] = roh to k
                }
            } catch (e: Exception) {
                return@withLock false
            }
            val geschrieben = ArrayList<File>()
            try {
                for ((f, p) in klar) {
                    SichereDatei(f).schreiben(p.second)
                    geschrieben += f
                }
                schluessel = null
                if (!schreibenJetzt()) throw java.io.IOException("SAVE_FAILED")
            } catch (e: Exception) {
                for (f in geschrieben) runCatching { SichereDatei(f).schreiben(klar.getValue(f).first) }
                schluessel = alt
                return@withLock false
            }
            companyWrites.trySend(_companies.value)
            true
        }
    }

    // PIN vergessen: die verschluesselten Daten verwerfen und mit einem neuen Uebungsdepot beginnen. Zweitdepots (und ihre Rueckblicke)
    // sind mit dem verlorenen Schluessel verschluesselt und gehen dabei bewusst verloren: sie werden geloescht, das Verzeichnis
    // beginnt wieder mit dem Hauptdepot.
    suspend fun verwerfen() = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            synchronized(mutationLock) {
                schluessel = null
                leseSperre = false
                runCatching { File(ordner, "depots").deleteRecursively() }
                runCatching { DepotVerwaltung085.rueckblickDatei(ordner, DepotVerwaltung085.HAUPT_ID).delete() }
                runCatching { File(ordner, "companies.json").delete() }
                val standard = DepotVerwaltung085.standardVerzeichnis()
                DepotVerwaltung085.speichern(ordner, standard)
                _depotVerzeichnis.value = standard
                _account.value = Trading.fresh()
                _gesperrt.value = false
            }
            schreibenJetzt()
        }
    }

    // Ausstehende Aenderungen sofort schreiben (Desktop beim Schliessen).
    suspend fun sichern() = withContext(Dispatchers.IO) { schreibLock.withLock { schreibenJetzt() } }

    // Ersetzt das Konto komplett (Import).
    fun replace(account: Account) { unlesbareBeiseite(); update { account } }

    // Neues Depot mit capital; die Watchlist bleibt, wie im Hinweis beim Zuruecksetzen beschrieben.
    fun reset(capital: Double = Trading.START_CASH) {
        unlesbareBeiseite()
        update { Trading.fresh(capital = capital).copy(ersteListe = it.ersteListe, ersteListeName = it.ersteListeName, ersteListeGewichte = it.ersteListeGewichte, ersteListeHebel = it.ersteListeHebel, ersteListeId = it.ersteListeId, weitereListen = it.weitereListen, watchMeta = it.watchMeta) }
    }

    private fun verpackenMitSchluessel(konto: Account): ByteArray {
        val klar = json.encodeToString(Account.serializer(), konto).toByteArray(Charsets.UTF_8)
        val k = schluessel
        return if (k == null) klar else KENNUNG + app.tryfolio.plattform.Krypto.verschluesseln(k, klar)
    }

    // Liest das Konto einer Depotdatei. null bei einem Lesefehler (nie mit einem leeren Konto verwechseln), das Ergebnis
    // Result.success(null) heisst: die Datei fehlt.
    private fun kontoLesen(datei: File): Result<Account?> {
        if (!datei.exists()) return Result.success(null)
        return runCatching {
            val roh = SichereDatei(datei).lesen()
            val klar = entpacken(roh) ?: throw java.io.IOException("LOCKED")
            json.decodeFromString<Account>(klar.toString(Charsets.UTF_8))
        }
    }

    // Die Konten aller Depots fuer die Sicherung: das aktive aus dem Speicher, die anderen von der Platte. Ein Depot, das sich
    // nicht lesen laesst, fehlt in der Liste.
    fun alleKonten(): List<Pair<DepotVerwaltung085.Eintrag, Account>> = alleKontenGeprueft().first

    // [3011] Wie alleKonten, dazu die Namen der Depots, die sich nicht lesen liessen (Warnung beim Export).
    fun alleKontenGeprueft(): Pair<List<Pair<DepotVerwaltung085.Eintrag, Account>>, List<String>> {
        val verz = _depotVerzeichnis.value
        val aus = ArrayList<Pair<DepotVerwaltung085.Eintrag, Account>>()
        val unlesbar = ArrayList<String>()
        for (e in verz.eintraege) {
            if (e.id == verz.aktiv) { aus += e to _account.value; continue }
            val k = kontoLesen(DepotVerwaltung085.dateiFuer(ordner, e.id)).getOrNull()
            if (k == null) { unlesbar += e.name; continue }
            aus += e to k
        }
        return aus.sortedByDescending { it.first.id == DepotVerwaltung085.HAUPT_ID } to unlesbar
    }

    // [3011] Schreibt block (z. B. Sparplaene ausfuehren) in alle nicht aktiven Depots zurueck, ein Depot nach dem anderen unter
    // schreibLock (Wechseln und Loeschen warten solange). Ein Depot, das sich nicht lesen laesst, bleibt unberuehrt. Rueckgabe: die
    // Symbole der Sparplaene dieser Depots, damit ihre Kurse mitlaufen.
    suspend fun andereDepotsFortschreiben(block: (Account) -> Account): Set<String> = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            val symbole = HashSet<String>()
            if (_gesperrt.value) return@withLock symbole
            val verz = _depotVerzeichnis.value
            for (e in verz.eintraege) {
                if (e.id == verz.aktiv) continue
                val ziel = DepotVerwaltung085.dateiFuer(ordner, e.id)
                val alt = kontoLesen(ziel).getOrNull() ?: continue
                val neu = runCatching { block(alt) }.getOrDefault(alt)
                symbole += neu.plans.map { it.symbol }
                if (neu != alt) runCatching { SichereDatei(ziel).schreiben(verpackenMitSchluessel(neu)) }
            }
            symbole
        }
    }

    enum class Fortgeschrieben { GEAENDERT, UNVERAENDERT, ABGELEHNT, FEHLER }

    // [0.88] Ein Depot nach seiner Kennung fortschreiben (Abgleich ueber einen Ordner). block bekommt den Stand und liefert den neuen,
    // null lehnt ab. Das aktive Depot wird atomar unter mutationLock geaendert (ein Kauf dazwischen geht nicht verloren), jedes andere
    // von der Platte gelesen und zurueckgeschrieben; ein Lesefehler laesst es unberuehrt.
    suspend fun depotFortschreiben(id: String, block: (Account) -> Account?): Fortgeschrieben = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (_gesperrt.value) return@withLock Fortgeschrieben.FEHLER
            val verz = _depotVerzeichnis.value
            if (verz.eintraege.none { it.id == id }) return@withLock Fortgeschrieben.FEHLER
            if (id == verz.aktiv) {
                var erg = Fortgeschrieben.UNVERAENDERT
                synchronized(mutationLock) {
                    val alt = _account.value
                    val neu = runCatching { block(alt) }.getOrElse { erg = Fortgeschrieben.FEHLER; return@synchronized }
                    if (neu == null) erg = Fortgeschrieben.ABGELEHNT
                    else if (neu != alt) { _account.value = neu; erg = Fortgeschrieben.GEAENDERT }
                }
                if (erg == Fortgeschrieben.GEAENDERT) {
                    if (!schreibenJetzt()) return@withLock Fortgeschrieben.FEHLER
                }
                return@withLock erg
            }
            val ziel = DepotVerwaltung085.dateiFuer(ordner, id)
            val alt = kontoLesen(ziel).getOrNull() ?: return@withLock Fortgeschrieben.FEHLER
            val neu = runCatching { block(alt) }.getOrElse { return@withLock Fortgeschrieben.FEHLER } ?: return@withLock Fortgeschrieben.ABGELEHNT
            if (neu == alt) return@withLock Fortgeschrieben.UNVERAENDERT
            if (runCatching { SichereDatei(ziel).schreiben(verpackenMitSchluessel(neu)) }.isFailure) return@withLock Fortgeschrieben.FEHLER
            Fortgeschrieben.GEAENDERT
        }
    }

    // [0.85] Mehrere getrennte Depots: anlegen, wechseln, umbenennen und loeschen unter schreibLock.
    suspend fun depotAnlegen(name: String, startgeld: Double = Trading.START_CASH, wechseln: Boolean = true): DepotVerwaltung085.Eintrag? = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (_gesperrt.value) return@withLock null
            val (neuVerz, eintrag) = DepotVerwaltung085.anlegen(_depotVerzeichnis.value, name) ?: return@withLock null
            val ziel = DepotVerwaltung085.dateiFuer(ordner, eintrag.id)
            ziel.parentFile?.mkdirs()
            val konto = Trading.fresh(capital = startgeld.coerceAtLeast(0.0))
            try {
                SichereDatei(ziel).schreiben(verpackenMitSchluessel(konto))
            } catch (e: Exception) {
                return@withLock null
            }
            val endVerz = if (wechseln) neuVerz.copy(aktiv = eintrag.id) else neuVerz
            synchronized(mutationLock) {
                // Der Stand des alten Depots wird im selben Schritt geschrieben, in dem das neue aktiv wird: eine Aenderung
                // dazwischen geht nicht verloren
                if (wechseln) {
                    if (!schreibenJetzt()) { runCatching { ziel.delete() }; return@withLock null }
                }
                if (!DepotVerwaltung085.speichern(ordner, endVerz)) { runCatching { ziel.delete() }; return@withLock null }
                _depotVerzeichnis.value = endVerz
                if (wechseln) _account.value = konto
            }
            eintrag
        }
    }

    suspend fun depotWechseln(id: String): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (_gesperrt.value) return@withLock false
            val verz = _depotVerzeichnis.value
            if (verz.aktiv == id || verz.eintraege.none { it.id == id }) return@withLock false
            // Eine fehlende Datei ist ein neues Depot, ein Lesefehler bricht ab (nie ein leeres Konto an die Stelle setzen)
            val konto = kontoLesen(DepotVerwaltung085.dateiFuer(ordner, id)).getOrElse { return@withLock false } ?: Trading.fresh()
            val neuVerz = verz.copy(aktiv = id)
            synchronized(mutationLock) {
                if (!schreibenJetzt()) return@withLock false
                if (!DepotVerwaltung085.speichern(ordner, neuVerz)) return@withLock false
                _depotVerzeichnis.value = neuVerz
                _account.value = konto
            }
            true
        }
    }

    suspend fun depotUmbenennen(id: String, neuerName: String): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            val neu = DepotVerwaltung085.umbenennen(_depotVerzeichnis.value, id, neuerName) ?: return@withLock false
            if (!DepotVerwaltung085.speichern(ordner, neu)) return@withLock false
            _depotVerzeichnis.value = neu
            true
        }
    }

    suspend fun depotLoeschen(id: String): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (_gesperrt.value) return@withLock false
            val alt = _depotVerzeichnis.value
            val neu = DepotVerwaltung085.loeschen(alt, id) ?: return@withLock false
            // Wird das aktive Depot geloescht, wird vorher das Hauptdepot gelesen: bei einem Lesefehler bricht alles ab
            val hauptKonto = if (alt.aktiv == id) {
                kontoLesen(DepotVerwaltung085.dateiFuer(ordner, DepotVerwaltung085.HAUPT_ID)).getOrElse { return@withLock false } ?: Trading.fresh()
            } else null
            if (!DepotVerwaltung085.speichern(ordner, neu)) return@withLock false
            synchronized(mutationLock) {
                _depotVerzeichnis.value = neu
                if (hauptKonto != null) _account.value = hauptKonto
            }
            runCatching { DepotVerwaltung085.dateiFuer(ordner, id).delete() }
            runCatching { DepotVerwaltung085.rueckblickDatei(ordner, id).delete() }
            true
        }
    }

    // [0.85] Depot aus einer Sicherung setzen: unter der Kennung id (Name name) wird das Konto geschrieben und, wenn es das aktive
    // Depot ist, uebernommen. nurNeu: ein vorhandenes Depot bleibt unberuehrt. false bei gesperrtem Speicher, vollem Verzeichnis
    // oder Schreibfehler.
    suspend fun depotSetzen(id: String, name: String, konto: Account, nurNeu: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (id == _depotVerzeichnis.value.aktiv && !nurNeu) unlesbareBeiseite()
            if (_gesperrt.value) return@withLock false
            val verz = _depotVerzeichnis.value
            val vorhanden = verz.eintraege.any { it.id == id }
            if (vorhanden && nurNeu) return@withLock true
            val neuVerz = DepotVerwaltung085.mitEintrag(verz, id, name) ?: return@withLock false
            if (id == verz.aktiv) {
                synchronized(mutationLock) { _account.value = konto }
                if (!schreibenJetzt()) return@withLock false
            } else {
                try {
                    val ziel = DepotVerwaltung085.dateiFuer(ordner, id)
                    ziel.parentFile?.mkdirs()
                    SichereDatei(ziel).schreiben(verpackenMitSchluessel(konto))
                } catch (e: Exception) {
                    return@withLock false
                }
            }
            if (!DepotVerwaltung085.speichern(ordner, neuVerz)) return@withLock false
            _depotVerzeichnis.value = neuVerz
            true
        }
    }

    private companion object {
        // Anfang einer verschluesselten account.json; dahinter Startwert, Chiffrat und Pruefsumme (AES-256-GCM).
        val KENNUNG = "TROETE-AES256GCM-1\n".toByteArray(Charsets.UTF_8)
    }

    fun putCompany(info: CompanyInfo) = synchronized(mutationLock) {
        val next = _companies.value + (info.symbol to info)
        _companies.value = next
        companyWrites.trySend(next)
    }
}
