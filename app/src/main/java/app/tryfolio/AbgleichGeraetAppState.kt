package app.tryfolio

import app.tryfolio.data.Backup
import app.tryfolio.data.DepotVerwaltung085
import app.tryfolio.data.Store
import app.tryfolio.engine.AbgleichGeraet
import app.tryfolio.engine.AbgleichKonto
import app.tryfolio.engine.Einarbeitung
import app.tryfolio.market.EigeneImporte
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

// User content next to the account for backup and sync (0.88): alerts of the stock finder, followed persons with bells and
// self-imported data (fundamental data, ETF holdings, bonds, options; transcripts and intraday series are too large).
// Not included: keys, PIN, tax ID, consents and everything that belongs to one device only (cache, window size).
private const val IMPORT_MAX_EINZELN = 1_500_000
private const val IMPORT_MAX_GESAMT = 8_000_000
private val IMPORT_ARTEN = listOf(EigeneImporte.Art.FUNDAMENTAL, EigeneImporte.Art.ETF, EigeneImporte.Art.ANLEIHEN, EigeneImporte.Art.OPTIONEN)

suspend fun AppState.nutzerdatenSammeln(): Backup.Nutzerdaten {
    val s = settings.flow.first()
    var gesamt = 0
    val importe = ArrayList<Backup.EigenerImport>()
    for (e in EigeneImporte.eintraege.value) {
        if (e.art !in IMPORT_ARTEN) continue
        val text = EigeneImporte.lesen(e.art, e.id) ?: continue
        if (text.length > IMPORT_MAX_EINZELN || gesamt + text.length > IMPORT_MAX_GESAMT) continue
        gesamt += text.length
        importe += Backup.EigenerImport(e.art, e.id, e.name, e.kennung, e.anzahl, e.zeitraum, text)
    }
    return Backup.Nutzerdaten(finderAlarme = finderAlarmeLesen(), finderFilter = finderFilterLesen(), copyGefolgt = s.copyGefolgt, copyGlocke = s.copyGlocke, eigeneImporte = importe)
}

// Time of the last change of the settings on this device. The app remembers checksum and time of the last seen
// settings in a small file; if the checksum differs now, something has been changed since then and the time is now.
// On the very first remembering it is 0 (unknown, counts as older than any foreign change).
@Serializable
private data class EinstellungsStempel(@SerialName("kennzahl") val kennzahl: Int = 0, @SerialName("am") val am: Long = 0L)

private val stempelSperre = Mutex()
private val stempelJson = Json { ignoreUnknownKeys = true }

private fun AppState.stempelDatei() = SichereDatei(File(store.ordner, "abgleich-einstellungen.json"))

private fun stempelLesen(d: SichereDatei): EinstellungsStempel? =
    runCatching { stempelJson.decodeFromString(EinstellungsStempel.serializer(), d.lesen().decodeToString()) }.getOrNull()

private fun stempelSchreiben(d: SichereDatei, s: EinstellungsStempel) {
    runCatching { d.schreiben(stempelJson.encodeToString(EinstellungsStempel.serializer(), s).encodeToByteArray()) }
}

// Language and tax ID belong to the device or never go into the sync and do not count
internal fun einstellungsKennzahlVon(ps: Backup.PortableSettings): Int =
    stempelJson.encodeToString(Backup.PortableSettings.serializer(), ps.copy(language = "", taxId = "")).hashCode()

internal suspend fun AppState.einstellungenGeaendertAm(jetzt: Long = System.currentTimeMillis()): Long = stempelSperre.withLock {
    withContext(Dispatchers.IO) {
        val k = einstellungsKennzahlVon(Backup.portabel(settings.flow.first()))
        val d = stempelDatei()
        val alt = stempelLesen(d)
        if (alt != null && alt.kennzahl == k) return@withContext alt.am
        val neu = EinstellungsStempel(k, if (alt == null) 0L else jetzt)
        stempelSchreiben(d, neu)
        neu.am
    }
}

// After taking over foreign settings: the state counts as coming from there (time of the change there)
internal suspend fun AppState.einstellungenStempelSetzen(am: Long) = stempelSperre.withLock {
    withContext(Dispatchers.IO) {
        stempelSchreiben(stempelDatei(), EinstellungsStempel(einstellungsKennzahlVon(Backup.portabel(settings.flow.first())), am))
    }
}

private fun zeilenVereinigen(a: String, b: String): String =
    (a.lines() + b.lines()).map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted().joinToString("\n")

// Add, never replace: what is already here stays. true if something has changed.
suspend fun AppState.nutzerdatenUebernehmen(n: Backup.Nutzerdaten): Boolean {
    var geaendert = finderFilterDazu(n.finderFilter) > 0
    if (finderAlarmeDazu(n.finderAlarme) > 0) geaendert = true
    for (i in n.eigeneImporte) {
        if (i.art !in IMPORT_ARTEN || i.id.isBlank() || i.nutzlast.isEmpty() || i.nutzlast.length > IMPORT_MAX_EINZELN) continue
        if (EigeneImporte.eintraegeDer(i.art).any { it.id == i.id }) continue
        if (EigeneImporte.speichern(i.art, i.id, i.name, i.kennung, i.anzahl, i.zeitraum, i.nutzlast)) geaendert = true
    }
    if (n.copyGefolgt.isNotBlank() || n.copyGlocke.isNotBlank()) {
        val alt = settings.flow.first()
        val gef = zeilenVereinigen(alt.copyGefolgt, n.copyGefolgt)
        val glo = zeilenVereinigen(alt.copyGlocke, n.copyGlocke)
        // Comparison with the sorted, cleaned version of the stock of data (the union sorts), otherwise every unordered list counts as changed
        if (gef != zeilenVereinigen(alt.copyGefolgt, "") || glo != zeilenVereinigen(alt.copyGlocke, "")) {
            settings.update { it.copy(copyGefolgt = zeilenVereinigen(it.copyGefolgt, n.copyGefolgt), copyGlocke = zeilenVereinigen(it.copyGlocke, n.copyGlocke)) }
            geaendert = true
        }
    }
    return geaendert
}

// The device in the sense of the sync: reads and writes portfolios, settings and user content of this app.
internal class AbgleichGeraetAppState(private val state: AppState) : AbgleichGeraet {
    override val gesperrt: Boolean get() = state.store.gesperrt.value

    override suspend fun stand(geraetId: String, geraetName: String): Backup.Payload {
        val (alle, _) = state.store.alleKontenGeprueft()
        val haupt = alle.firstOrNull { it.first.id == DepotVerwaltung085.HAUPT_ID } ?: throw IllegalStateException("main depot unreadable")
        val weitere = alle.filter { it.first.id != DepotVerwaltung085.HAUPT_ID }.map { (e, k) -> Backup.DepotSicherung(e.id, e.name, k) }
        val p = Backup.baue(
            haupt.second, state.settingsFlow.value, companies = state.companies.value, weitere = weitere, hauptName = haupt.first.name,
            nutzerdaten = state.nutzerdatenSammeln(), geraetId = geraetId, geraetName = geraetName,
        )
        // Language belongs to the device, the sync does not need the reading aid
        // Language belongs to the device, the tax ID never goes into the sync; the time of the last change of the settings travels along
        return p.copy(info = emptyMap(), settings = p.settings.copy(language = "", taxId = ""), einstellungenAm = state.einstellungenGeaendertAm())
    }

    override fun einstellungsKennzahl(p: Backup.Payload): Int = einstellungsKennzahlVon(p.settings)

    override suspend fun einarbeiten(fremd: Backup.Payload, einstellungen: Boolean, erstmals: Boolean): Einarbeitung {
        val store = state.store
        val vorherUnberuehrt = alleUnberuehrt()
        var geaendert = 0
        val konflikte = ArrayList<String>()
        val depots = listOf(Triple(DepotVerwaltung085.HAUPT_ID, fremd.hauptName, fremd.account)) +
            fremd.weitereDepots.map { Triple(DepotVerwaltung085.sichereId(it.id), it.name, it.account) }
        for ((id, name, konto) in depots) {
            val verz = store.depotVerzeichnis.value
            val bezeichnung = verz.eintraege.firstOrNull { it.id == id }?.name ?: name.ifBlank { id }
            if (verz.eintraege.none { it.id == id }) {
                // New portfolio from the other device
                if (store.depotSetzen(id, name.ifBlank { id }, konto, nurNeu = true)) geaendert++
                continue
            }
            when (store.depotFortschreiben(id) { alt -> AbgleichKonto.abgleichen(alt, konto) }) {
                Store.Fortgeschrieben.GEAENDERT -> geaendert++
                Store.Fortgeschrieben.ABGELEHNT -> konflikte += bezeichnung
                Store.Fortgeschrieben.FEHLER -> throw IllegalStateException("depot write failed")
                Store.Fortgeschrieben.UNVERAENDERT -> {}
            }
        }
        var firmen = false
        for (c in fremd.companies.values) if (state.companies.value[c.symbol] == null) { state.store.putCompany(state.firmaBereinigt(c)); firmen = true }
        if (state.nutzerdatenUebernehmen(fremd.nutzerdaten)) geaendert++
        // Settings: only if they were changed there; on the first meeting only as long as nothing has been set up here
        // and only if the change there is newer than the last one here; otherwise the local ones stay (they go back with the next
        // file and then apply there). The sync never reconciles the tax ID.
        if (einstellungen && (!erstmals || vorherUnberuehrt)) {
            val hier = state.einstellungenGeaendertAm()
            if (erstmals || fremd.einstellungenAm > hier) {
                state.portableEinstellungenUebernehmen(fremd.settings.copy(language = ""), mitSteuerId = false)
                state.einstellungenStempelSetzen(fremd.einstellungenAm)
            }
        }
        if (geaendert > 0 || firmen) state.depotGewechselt()
        return Einarbeitung(geaendert, konflikte)
    }

    private fun alleUnberuehrt(): Boolean = state.store.alleKonten().all { AbgleichKonto.unberuehrt(it.second) }
}
