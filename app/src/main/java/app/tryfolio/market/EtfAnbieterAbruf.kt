package app.tryfolio.market

import app.tryfolio.engine.EtfAnbieterBestand
import app.tryfolio.engine.EtfAnbieterBestand.Anbieter
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

// Fetch of the complete holdings list of a European ETF from the provider (computation part in engine/EtfAnbieterBestand.kt). Only the
// displayed fund is loaded, with the app's browser identifier. The mapping of ISIN to the identifier at the provider (iShares, SPDR) is loaded
// once, stored on the device and renewed after 30 days. Holdings stay in working memory for a day, a failure for 30 minutes.
// Rejected fetches (403, 429) pause the host via AbrufAblage and are never repeated.
class EtfAnbieterAbruf(private val api: MarketApi, private val uhr: () -> Long = System::currentTimeMillis) {
    companion object {
        const val TAG_MS = 86_400_000L
        const val KARTE_MS = 30 * TAG_MS
        private const val NEUVERSUCH_MS = 1_800_000L
        private const val MAX_KARTE = 8_000_000
        private const val MAX_LISTE = 14_000_000

        // Folder of the mappings on the device; without a folder (tests, before start) they stay in working memory
        @Volatile var ordner: File? = null

        private const val AMUNDI_SPERRE = "h:www.amundietf.de"
    }

    private val sperre = Mutex()
    private val bestaende = HashMap<String, Pair<Long, EtfAnbieterBestand.Bestand?>>()
    private val karten = HashMap<String, Pair<Long, Map<String, String>>>()
    private val versuche = HashMap<String, Long>()

    private fun datei(name: String): SichereDatei? = ordner?.let { SichereDatei(File(it, "$name.txt")) }

    // Mapping from memory, storage or fetch: the first line of the storage file is the time of the fetch. If the renewal fails, the
    // old state remains valid; a new attempt comes after 30 minutes at the earliest.
    private suspend fun karte(name: String, laden: suspend () -> Map<String, String>): Map<String, String> {
        val jetzt = uhr()
        karten[name]?.takeIf { jetzt - it.first < KARTE_MS }?.let { return it.second }
        if (karten[name] == null) {
            runCatching {
                val roh = datei(name)?.lesen()?.toString(Charsets.UTF_8)
                val z = roh?.substringBefore('\n')?.toLongOrNull()
                if (z != null) EtfAnbieterBestand.karteAusText(roh.substringAfter('\n', "")).takeIf { it.isNotEmpty() }?.let { karten[name] = z to it }
            }
            karten[name]?.takeIf { jetzt - it.first < KARTE_MS }?.let { return it.second }
        }
        if (jetzt - (versuche[name] ?: 0L) < NEUVERSUCH_MS) return karten[name]?.second.orEmpty()
        versuche[name] = jetzt
        val neu = laden()
        if (neu.isNotEmpty()) {
            karten[name] = jetzt to neu
            runCatching { datei(name)?.schreiben((jetzt.toString() + "\n" + EtfAnbieterBestand.karteZuText(neu)).toByteArray(Charsets.UTF_8)) }
            return neu
        }
        return karten[name]?.second.orEmpty()
    }

    private suspend fun text(adresse: String, max: Int): String? =
        runCatching { api.anfrage(adresse, max = max) }.getOrElse { if (it is CancellationException) throw it else null }?.takeIf { it.ok }?.text

    // ---------------------------------------------------------------- iShares

    private suspend fun isharesKennung(isin: String): Pair<String, String>? {
        val uk = karte("ishares-uk") { EtfAnbieterBestand.isharesKarte(text(EtfAnbieterBestand.isharesKarteAdresse(EtfAnbieterBestand.ISHARES_UK), MAX_KARTE).orEmpty()) }
        uk[isin]?.let { return it to EtfAnbieterBestand.ISHARES_UK }
        val de = karte("ishares-de") { EtfAnbieterBestand.isharesKarte(text(EtfAnbieterBestand.isharesKarteAdresse(EtfAnbieterBestand.ISHARES_DE), MAX_KARTE).orEmpty()) }
        return de[isin]?.let { it to EtfAnbieterBestand.ISHARES_DE }
    }

    private suspend fun ishares(isin: String): EtfAnbieterBestand.Bestand? {
        val (id, seite) = isharesKennung(isin) ?: return null
        return text(EtfAnbieterBestand.isharesAdresse(id, seite), MAX_LISTE)?.let(EtfAnbieterBestand::isharesLesen)
    }

    // ---------------------------------------------------------------- SPDR

    private suspend fun spdr(isin: String): EtfAnbieterBestand.Bestand? {
        val kuerzel = karte("spdr") { EtfAnbieterBestand.spdrKarte(text(EtfAnbieterBestand.SPDR_KARTE_ADRESSE, MAX_KARTE).orEmpty()) }[isin] ?: return null
        val daten = runCatching { api.datei(EtfAnbieterBestand.spdrAdresse(kuerzel), MAX_LISTE) }.getOrElse { if (it is CancellationException) throw it else null } ?: return null
        return EtfAnbieterBestand.spdrLesen(daten)
    }

    // ---------------------------------------------------------------- Invesco

    // Swap funds show no carrier portfolio as holdings: null, so that the caller switches to the US twin or to the ten largest positions
    private suspend fun invesco(isin: String, fondsName: String): EtfAnbieterBestand.Bestand? =
        if (EtfAnbieterBestand.invescoSynthetisch(isin, fondsName)) null else text(EtfAnbieterBestand.invescoAdresse(isin), MAX_LISTE)?.let(EtfAnbieterBestand::invescoLesen)

    // ---------------------------------------------------------------- Amundi

    // Request as POST: the pause after 403 and 429 is remembered by the host key, which the line only keeps for GET
    private suspend fun amundi(isin: String): EtfAnbieterBestand.Bestand? {
        if (AbrufAblage.gesperrt(AMUNDI_SPERRE)) return null
        val a = runCatching {
            api.anfrage(EtfAnbieterBestand.AMUNDI_ADRESSE, max = MAX_LISTE, methode = "POST", json = EtfAnbieterBestand.amundiAnfrage(isin))
        }.getOrElse { if (it is CancellationException) throw it else null } ?: return null
        when {
            a.code == 403 || a.code == 429 -> AbrufAblage.ablehnung(AMUNDI_SPERRE, a.code, a.kopf["retry-after"])
            a.ok -> AbrufAblage.erfolg(AMUNDI_SPERRE)
        }
        return a.takeIf { it.ok }?.text?.let(EtfAnbieterBestand::amundiLesen)
    }

    // ---------------------------------------------------------------- Entry point

    // Holdings of the fund with the ISIN at the provider named by name or catalog entry; null for other providers, without a valid ISIN,
    // without a list or for swap ETFs (Amundi, Invesco).
    suspend fun bestand(isin: String, fondsName: String, katalogAnbieter: String = ""): EtfAnbieterBestand.Bestand? = withContext(Dispatchers.Default) {
        val anbieter = EtfAnbieterBestand.erkennen(fondsName, katalogAnbieter) ?: return@withContext null
        if (!EtfAnbieterBestand.istIsin(isin)) return@withContext null
        sperre.withLock {
            val jetzt = uhr()
            bestaende[isin]?.takeIf { jetzt - it.first < if (it.second == null) NEUVERSUCH_MS else TAG_MS }?.let { return@withLock it.second }
            val b = when (anbieter) {
                Anbieter.ISHARES -> ishares(isin)
                Anbieter.SPDR -> spdr(isin)
                Anbieter.INVESCO -> invesco(isin, fondsName)
                Anbieter.AMUNDI -> amundi(isin)
            }
            bestaende[isin] = jetzt to b
            b
        }
    }
}
