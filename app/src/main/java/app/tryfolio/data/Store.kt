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

// Changes and writes run one after another, so that an older state never overwrites a newer trade.
// Next to the account, the company master data is kept in its own file.
// With app lock, the account is stored encrypted with AES-256-GCM in account.json. Until unlocking,
// the storage shows an empty account and writes nothing, so the encrypted file is never replaced by an empty one.
class Store(dir: File, scope: CoroutineScope) {
    val ordner: File = dir
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val _depotVerzeichnis = MutableStateFlow(DepotVerwaltung085.loadFrom(dir))
    val depotVerzeichnis: StateFlow<DepotVerwaltung085.Verzeichnis> = _depotVerzeichnis.asStateFlow()
    private val file: SichereDatei get() = SichereDatei(DepotVerwaltung085.portfolioFileFor(ordner, _depotVerzeichnis.value.aktiv))
    private val bakDatei = File(dir, "account.bak.json")
    private val zeitreiseDatei = File(dir, "timetravel.json")
    private val companiesFile = SichereDatei(File(dir, "companies.json"))
    private val mutationLock = Any()
    private val writes = Channel<Unit>(Channel.CONFLATED)
    private val schreibLock = Mutex()

    // Data key of the app lock while unlocked; null without a lock.
    @Volatile private var schluessel: ByteArray? = null
    private val _gesperrt = MutableStateFlow(false)

    // The account file is there but could not be read (locked by another program, storage medium briefly gone). Then the
    // storage counts as locked: an empty account, nothing is written, and the read is repeated (see init).
    @Volatile private var leseSperre = false

    // The file is encrypted and not yet unlocked.
    val gesperrt: StateFlow<Boolean> = _gesperrt.asStateFlow()

    val sperre = Sperre(dir)

    // Encrypted, but sperre.json and its copy are gone or damaged: without the data key, only a fresh start remains.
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
                rereadAccount()
            }
        }
        scope.launch(Dispatchers.IO) {
            for (signal in writes) schreibLock.withLock { writeNow() }
        }
        scope.launch(Dispatchers.IO) { runCatching { if (zeitreiseDatei.exists()) zeitreiseDatei.delete() } }
        scope.launch(Dispatchers.IO) {
            for (map in companyWrites) {
                runCatching {
                    // Still locked (encrypted file without key): overwrite nothing
                    if (!isLockedFor(runCatching { companiesFile.readFrom() }.getOrNull())) {
                        companiesFile.writeOut(wrapData(json.encodeToString(companySerializer, map).toByteArray(Charsets.UTF_8)))
                    }
                }
            }
        }
    }

    // Write the latest state (only under schreibLock); encrypted if the lock is set up.
    // false only if writing failed. A message from loading (LOAD_FAILED) stays, otherwise it would be gone after seconds.
    private fun writeNow(): Boolean {
        if (_gesperrt.value) return true
        return try {
            val klar = json.encodeToString(Account.serializer(), _account.value).toByteArray(Charsets.UTF_8)
            val k = schluessel
            file.writeOut(if (k == null) klar else KENNUNG + app.tryfolio.plattform.Krypto.encrypt(k, klar))
            if (_error.value == "SAVE_FAILED") _error.value = null
            true
        } catch (e: Exception) {
            _error.value = "SAVE_FAILED"
            false
        }
    }

    private fun isEncryptedData(b: ByteArray): Boolean = b.size >= KENNUNG.size && KENNUNG.indices.all { b[it] == KENNUNG[it] }

    // Further files in the data folder (reviews, companies), encrypted like account.json as soon as the lock exists.
    fun wrapData(klar: ByteArray): ByteArray {
        val k = schluessel ?: return klar
        return KENNUNG + app.tryfolio.plattform.Krypto.encrypt(k, klar)
    }

    // Counterpart to verpacken; null if the file is encrypted and the key is missing (still locked).
    fun unwrapData(roh: ByteArray): ByteArray? {
        if (!isEncryptedData(roh)) return roh
        val k = schluessel ?: return null
        return app.tryfolio.plattform.Krypto.decrypt(k, roh.copyOfRange(KENNUNG.size, roh.size))
    }

    // The file is encrypted and the key is still missing: then it must not be overwritten.
    fun isLockedFor(roh: ByteArray?): Boolean = roh != null && isEncryptedData(roh) && schluessel == null

    // Reads the file; a brief read error (virus scanner, sync service) gets two more attempts.
    private fun readPatiently(): Result<ByteArray> {
        var ergebnis = runCatching { file.readFrom() }
        for (pause in longArrayOf(80L, 220L)) {
            if (ergebnis.isSuccess) break
            runCatching { Thread.sleep(pause) }
            ergebnis = runCatching { file.readFrom() }
        }
        return ergebnis
    }

    private fun load(): Account {
        val verz = _depotVerzeichnis.value
        val haupt = verz.aktiv == DepotVerwaltung085.HAUPT_ID
        val vorhanden = DepotVerwaltung085.portfolioFileFor(ordner, verz.aktiv).exists()
        val roh = if (vorhanden) readPatiently().getOrNull() else null
        if (vorhanden && roh == null) {
            // Present but not readable: never overwrite with an empty account
            if (haupt) return unreadableAccount()
            _error.value = "LOAD_FAILED"
            _depotVerzeichnis.value = verz.copy(aktiv = DepotVerwaltung085.HAUPT_ID)
            return load()
        }
        if (roh != null && isEncryptedData(roh)) {
            // Encrypted: an empty account until unlocking, nothing is written
            leseSperre = false
            _gesperrt.value = true
            return Account()
        }
        var gelesen: Account? = null
        if (roh != null) {
            gelesen = runCatching { json.decodeFromString<Account>(roh.toString(Charsets.UTF_8)) }.getOrNull()
            if (gelesen == null) {
                // Unreadable (from a newer version or damaged): keep a copy and report it. If the copy fails (storage full),
                // the file stays in place instead of overwriting the only state with the new account.
                val kopiert = runCatching { File(ordner, "account.unlesbar-${System.currentTimeMillis()}.json").writeBytes(roh) }.isSuccess
                if (haupt && !kopiert) return unreadableAccount()
                _error.value = "LOAD_FAILED"
                if (!haupt) {
                    _depotVerzeichnis.value = verz.copy(aktiv = DepotVerwaltung085.HAUPT_ID)
                    return load()
                }
            }
        }
        // account.bak.json belongs only to the main portfolio; without all of it, this is a new installation: empty portfolio, empty watchlist
        val konto = gelesen
            ?: (if (haupt) runCatching { json.decodeFromString<Account>(bakDatei.readText()) }.getOrNull() else null)
            ?: Trading.fresh()
        leseSperre = false
        return konto
    }

    private fun unreadableAccount(): Account {
        _error.value = "LOAD_BLOCKED"
        leseSperre = true
        _gesperrt.value = true
        return Account()
    }

    // Read again as long as the file was locked. If it disappears completely, the storage stays locked.
    private suspend fun rereadAccount() = schreibLock.withLock {
        if (!leseSperre || !DepotVerwaltung085.portfolioFileFor(ordner, _depotVerzeichnis.value.aktiv).exists()) return@withLock
        synchronized(mutationLock) {
            val konto = load()
            if (leseSperre) return@withLock
            if (_error.value == "LOAD_BLOCKED") _error.value = null
            _account.value = konto
            // Encrypted: load() has set the lock, it ends only with unlocking
            _gesperrt.value = runCatching { isEncryptedData(file.readFrom()) }.getOrDefault(true)
        }
    }

    // Import or reset with an unreadable file: it is renamed and preserved, only then does the storage count as free.
    private fun setAsideUnreadable() = synchronized(mutationLock) {
        if (!leseSperre) return@synchronized
        val alt = DepotVerwaltung085.portfolioFileFor(ordner, _depotVerzeichnis.value.aktiv)
        if (alt.exists() && !alt.renameTo(File(ordner, "account.unlesbar-${System.currentTimeMillis()}.json"))) return@synchronized
        leseSperre = false
        _gesperrt.value = false
        if (_error.value == "LOAD_BLOCKED") _error.value = null
    }

    private fun loadCompanies(): Map<String, CompanyInfo> =
        runCatching { json.decodeFromString(companySerializer, unwrapData(companiesFile.readFrom())!!.toString(Charsets.UTF_8)) }.getOrDefault(emptyMap())

    fun update(block: (Account) -> Account) = synchronized(mutationLock) {
        if (_gesperrt.value) return@synchronized
        val current = _account.value
        val next = block(current)
        if (next != current) {
            _account.value = next
            check(writes.trySend(Unit).isSuccess) { "Persistence queue unavailable" }
        }
    }

    // Data key of the app lock (for rewrapping when the PIN changes); null without a lock or when locked.
    val datenschluessel: ByteArray? get() = schluessel

    // Decrypt and load with data key k; false if it does not fit.
    // A file that is still unencrypted gets encrypted.
    suspend fun unlockApp(k: ByteArray): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (!_gesperrt.value) return@withLock protectStoreInternal(k)
            val roh = runCatching { file.readFrom() }.getOrNull() ?: return@withLock false
            val klar = app.tryfolio.plattform.Krypto.decrypt(k, roh.copyOfRange(KENNUNG.size, roh.size)) ?: return@withLock false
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

    // All files that belong to portfolios other than the active one: account and reviews of every portfolio (including the main portfolio
    // if it is not active). Besides the entries of the directory, every depots/depot_<id>.json in the folder counts.
    private fun otherFiles(): List<File> {
        val verz = _depotVerzeichnis.value
        val aktivPfade = setOf(
            DepotVerwaltung085.portfolioFileFor(ordner, verz.aktiv).absolutePath,
            DepotVerwaltung085.reviewFile(ordner, verz.aktiv).absolutePath,
        )
        val aus = LinkedHashMap<String, File>()
        for (id in DepotVerwaltung085.allPortfolioIds(ordner, verz)) {
            for (f in listOf(DepotVerwaltung085.portfolioFileFor(ordner, id), DepotVerwaltung085.reviewFile(ordner, id))) {
                if (f.absolutePath !in aktivPfade && f.exists()) aus[f.absolutePath] = f
            }
        }
        return aus.values.toList()
    }

    // From now on save encrypted with k (lock set up); written immediately. The PIN applies to all portfolios: first all
    // other portfolio files are encrypted, then the active account. If a step fails, everything goes back to the old state
    // and the answer is false (nothing is left half encrypted).
    suspend fun protect(k: ByteArray): Boolean = withContext(Dispatchers.IO) { schreibLock.withLock { protectStoreInternal(k) } }

    // Like schuetzen, but call only under schreibLock.
    private fun protectStoreInternal(k: ByteArray): Boolean {
        val alt = schluessel
        val vorher = LinkedHashMap<File, ByteArray>()
        try {
            for (f in otherFiles()) {
                val roh = SichereDatei(f).readFrom()
                if (isEncryptedData(roh)) continue
                SichereDatei(f).writeOut(KENNUNG + app.tryfolio.plattform.Krypto.encrypt(k, roh))
                vorher[f] = roh
            }
            schluessel = k
            if (!writeNow()) throw java.io.IOException("SAVE_FAILED")
        } catch (e: Exception) {
            for ((f, roh) in vorher) runCatching { SichereDatei(f).writeOut(roh) }
            schluessel = alt
            return false
        }
        companyWrites.trySend(_companies.value)
        runCatching { if (bakDatei.exists()) bakDatei.delete() }
        return true
    }

    // From now on save unencrypted (lock switched off); written immediately, before the lock is deleted. All portfolios
    // are decrypted: first read and decrypt everything (an error aborts without writing anything), then write;
    // if that fails, everything goes back to the encrypted state.
    suspend fun removeProtection(): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            val alt = schluessel
            val klar = LinkedHashMap<File, Pair<ByteArray, ByteArray>>()
            try {
                for (f in otherFiles()) {
                    val roh = SichereDatei(f).readFrom()
                    if (!isEncryptedData(roh)) continue
                    val k = unwrapData(roh) ?: return@withLock false
                    klar[f] = roh to k
                }
            } catch (e: Exception) {
                return@withLock false
            }
            val geschrieben = ArrayList<File>()
            try {
                for ((f, p) in klar) {
                    SichereDatei(f).writeOut(p.second)
                    geschrieben += f
                }
                schluessel = null
                if (!writeNow()) throw java.io.IOException("SAVE_FAILED")
            } catch (e: Exception) {
                for (f in geschrieben) runCatching { SichereDatei(f).writeOut(klar.getValue(f).first) }
                schluessel = alt
                return@withLock false
            }
            companyWrites.trySend(_companies.value)
            true
        }
    }

    // PIN forgotten: discard the encrypted data and start over with a new practice portfolio. Secondary portfolios (and their reviews)
    // are encrypted with the lost key and are deliberately lost in the process: they are deleted, the directory
    // starts again with the main portfolio.
    suspend fun discardStore() = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            synchronized(mutationLock) {
                schluessel = null
                leseSperre = false
                runCatching { File(ordner, "depots").deleteRecursively() }
                runCatching { DepotVerwaltung085.reviewFile(ordner, DepotVerwaltung085.HAUPT_ID).delete() }
                runCatching { File(ordner, "companies.json").delete() }
                val standard = DepotVerwaltung085.defaultDirectory()
                DepotVerwaltung085.persist(ordner, standard)
                _depotVerzeichnis.value = standard
                _account.value = Trading.fresh()
                _gesperrt.value = false
            }
            writeNow()
        }
    }

    // Write pending changes immediately (desktop when closing).
    suspend fun backUp() = withContext(Dispatchers.IO) { schreibLock.withLock { writeNow() } }

    // Replaces the account completely (import).
    fun replace(account: Account) { setAsideUnreadable(); update { account } }

    // New portfolio with capital; the watchlist stays, as described in the note shown when resetting.
    fun reset(capital: Double = Trading.START_CASH) {
        setAsideUnreadable()
        update { Trading.fresh(capital = capital).copy(ersteListe = it.ersteListe, ersteListeName = it.ersteListeName, ersteListeGewichte = it.ersteListeGewichte, ersteListeHebel = it.ersteListeHebel, ersteListeId = it.ersteListeId, weitereListen = it.weitereListen, watchMeta = it.watchMeta) }
    }

    private fun wrapWithKey(konto: Account): ByteArray {
        val klar = json.encodeToString(Account.serializer(), konto).toByteArray(Charsets.UTF_8)
        val k = schluessel
        return if (k == null) klar else KENNUNG + app.tryfolio.plattform.Krypto.encrypt(k, klar)
    }

    // Reads the account of a portfolio file. null on a read error (never confuse it with an empty account), the result
    // Result.success(null) means: the file is missing.
    private fun readAccountFile(datei: File): Result<Account?> {
        if (!datei.exists()) return Result.success(null)
        return runCatching {
            val roh = SichereDatei(datei).readFrom()
            val klar = unwrapData(roh) ?: throw java.io.IOException("LOCKED")
            json.decodeFromString<Account>(klar.toString(Charsets.UTF_8))
        }
    }

    // The accounts of all portfolios for the backup: the active one from memory, the others from disk. A portfolio that
    // cannot be read is missing from the list.
    fun allAccounts(): List<Pair<DepotVerwaltung085.Eintrag, Account>> = allAccountsChecked().first

    // [3011] Like allAccounts, plus the names of the portfolios that could not be read (warning on export).
    fun allAccountsChecked(): Pair<List<Pair<DepotVerwaltung085.Eintrag, Account>>, List<String>> {
        val verz = _depotVerzeichnis.value
        val aus = ArrayList<Pair<DepotVerwaltung085.Eintrag, Account>>()
        val unlesbar = ArrayList<String>()
        for (e in verz.eintraege) {
            if (e.id == verz.aktiv) { aus += e to _account.value; continue }
            val k = readAccountFile(DepotVerwaltung085.portfolioFileFor(ordner, e.id)).getOrNull()
            if (k == null) { unlesbar += e.name; continue }
            aus += e to k
        }
        return aus.sortedByDescending { it.first.id == DepotVerwaltung085.HAUPT_ID } to unlesbar
    }

    // [3011] Writes block (e.g. execute savings plans) back into all non-active portfolios, one portfolio after another under
    // schreibLock (switching and deleting wait meanwhile). A portfolio that cannot be read stays untouched. Returns: the
    // symbols of the savings plans of these portfolios, so that their prices are fetched too.
    suspend fun updateOtherPortfolios(block: (Account) -> Account): Set<String> = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            val symbole = HashSet<String>()
            if (_gesperrt.value) return@withLock symbole
            val verz = _depotVerzeichnis.value
            for (e in verz.eintraege) {
                if (e.id == verz.aktiv) continue
                val ziel = DepotVerwaltung085.portfolioFileFor(ordner, e.id)
                val alt = readAccountFile(ziel).getOrNull() ?: continue
                val neu = runCatching { block(alt) }.getOrDefault(alt)
                symbole += neu.plans.map { it.symbol }
                if (neu != alt) runCatching { SichereDatei(ziel).writeOut(wrapWithKey(neu)) }
            }
            symbole
        }
    }

    enum class Fortgeschrieben { GEAENDERT, UNVERAENDERT, ABGELEHNT, FEHLER }

    // [0.88] Update a portfolio by its identifier (sync via a folder). block receives the state and returns the new one,
    // null declines. The active portfolio is changed atomically under mutationLock (a purchase in between is not lost), every other one
    // is read from disk and written back; a read error leaves it untouched.
    suspend fun updatePortfolio(id: String, block: (Account) -> Account?): Fortgeschrieben = withContext(Dispatchers.IO) {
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
                    if (!writeNow()) return@withLock Fortgeschrieben.FEHLER
                }
                return@withLock erg
            }
            val ziel = DepotVerwaltung085.portfolioFileFor(ordner, id)
            val alt = readAccountFile(ziel).getOrNull() ?: return@withLock Fortgeschrieben.FEHLER
            val neu = runCatching { block(alt) }.getOrElse { return@withLock Fortgeschrieben.FEHLER } ?: return@withLock Fortgeschrieben.ABGELEHNT
            if (neu == alt) return@withLock Fortgeschrieben.UNVERAENDERT
            if (runCatching { SichereDatei(ziel).writeOut(wrapWithKey(neu)) }.isFailure) return@withLock Fortgeschrieben.FEHLER
            Fortgeschrieben.GEAENDERT
        }
    }

    // [0.85] Several separate portfolios: create, switch, rename and delete under schreibLock.
    suspend fun createPortfolio(name: String, startgeld: Double = Trading.START_CASH, wechseln: Boolean = true): DepotVerwaltung085.Eintrag? = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (_gesperrt.value) return@withLock null
            val (neuVerz, eintrag) = DepotVerwaltung085.createEntry(_depotVerzeichnis.value, name) ?: return@withLock null
            val ziel = DepotVerwaltung085.portfolioFileFor(ordner, eintrag.id)
            ziel.parentFile?.mkdirs()
            val konto = Trading.fresh(capital = startgeld.coerceAtLeast(0.0))
            try {
                SichereDatei(ziel).writeOut(wrapWithKey(konto))
            } catch (e: Exception) {
                return@withLock null
            }
            val endVerz = if (wechseln) neuVerz.copy(aktiv = eintrag.id) else neuVerz
            synchronized(mutationLock) {
                // The state of the old portfolio is written in the same step in which the new one becomes active: a change
                // in between is not lost
                if (wechseln) {
                    if (!writeNow()) { runCatching { ziel.delete() }; return@withLock null }
                }
                if (!DepotVerwaltung085.persist(ordner, endVerz)) { runCatching { ziel.delete() }; return@withLock null }
                _depotVerzeichnis.value = endVerz
                if (wechseln) _account.value = konto
            }
            eintrag
        }
    }

    suspend fun switchPortfolio(id: String): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (_gesperrt.value) return@withLock false
            val verz = _depotVerzeichnis.value
            if (verz.aktiv == id || verz.eintraege.none { it.id == id }) return@withLock false
            // A missing file is a new portfolio, a read error aborts (never put an empty account in its place)
            val konto = readAccountFile(DepotVerwaltung085.portfolioFileFor(ordner, id)).getOrElse { return@withLock false } ?: Trading.fresh()
            val neuVerz = verz.copy(aktiv = id)
            synchronized(mutationLock) {
                if (!writeNow()) return@withLock false
                if (!DepotVerwaltung085.persist(ordner, neuVerz)) return@withLock false
                _depotVerzeichnis.value = neuVerz
                _account.value = konto
            }
            true
        }
    }

    suspend fun renamePortfolio(id: String, neuerName: String): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            val neu = DepotVerwaltung085.renameEntry(_depotVerzeichnis.value, id, neuerName) ?: return@withLock false
            if (!DepotVerwaltung085.persist(ordner, neu)) return@withLock false
            _depotVerzeichnis.value = neu
            true
        }
    }

    suspend fun deletePortfolio(id: String): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (_gesperrt.value) return@withLock false
            val alt = _depotVerzeichnis.value
            val neu = DepotVerwaltung085.deleteItem(alt, id) ?: return@withLock false
            // If the active portfolio is deleted, the main portfolio is read first: on a read error everything aborts
            val hauptKonto = if (alt.aktiv == id) {
                readAccountFile(DepotVerwaltung085.portfolioFileFor(ordner, DepotVerwaltung085.HAUPT_ID)).getOrElse { return@withLock false } ?: Trading.fresh()
            } else null
            if (!DepotVerwaltung085.persist(ordner, neu)) return@withLock false
            synchronized(mutationLock) {
                _depotVerzeichnis.value = neu
                if (hauptKonto != null) _account.value = hauptKonto
            }
            runCatching { DepotVerwaltung085.portfolioFileFor(ordner, id).delete() }
            runCatching { DepotVerwaltung085.reviewFile(ordner, id).delete() }
            true
        }
    }

    // [0.85] Set a portfolio from a backup: the account is written under identifier id (name name) and, if it is the active
    // portfolio, adopted. nurNeu: an existing portfolio stays untouched. false if storage is locked, the directory is full
    // or on a write error.
    suspend fun putPortfolio(id: String, name: String, konto: Account, nurNeu: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        schreibLock.withLock {
            if (id == _depotVerzeichnis.value.aktiv && !nurNeu) setAsideUnreadable()
            if (_gesperrt.value) return@withLock false
            val verz = _depotVerzeichnis.value
            val vorhanden = verz.eintraege.any { it.id == id }
            if (vorhanden && nurNeu) return@withLock true
            val neuVerz = DepotVerwaltung085.withRenamedEntry(verz, id, name) ?: return@withLock false
            if (id == verz.aktiv) {
                synchronized(mutationLock) { _account.value = konto }
                if (!writeNow()) return@withLock false
            } else {
                try {
                    val ziel = DepotVerwaltung085.portfolioFileFor(ordner, id)
                    ziel.parentFile?.mkdirs()
                    SichereDatei(ziel).writeOut(wrapWithKey(konto))
                } catch (e: Exception) {
                    return@withLock false
                }
            }
            if (!DepotVerwaltung085.persist(ordner, neuVerz)) return@withLock false
            _depotVerzeichnis.value = neuVerz
            true
        }
    }

    private companion object {
        // Start of an encrypted account.json; after it initialization value, ciphertext and checksum (AES-256-GCM).
        val KENNUNG = "TROETE-AES256GCM-1\n".toByteArray(Charsets.UTF_8)
    }

    fun putCompany(info: CompanyInfo) = synchronized(mutationLock) {
        val next = _companies.value + (info.symbol to info)
        _companies.value = next
        companyWrites.trySend(next)
    }
}
