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

// Abruf der vollstaendigen Bestandsliste eines europaeischen ETFs beim Anbieter (Rechenteil in engine/EtfAnbieterBestand.kt). Nur der
// angezeigte Fonds wird geladen, mit der Browser-Kennung der App. Die Zuordnung ISIN zur Kennung beim Anbieter (iShares, SPDR) wird einmal
// geladen, auf dem Geraet abgelegt und nach 30 Tagen erneuert. Bestaende bleiben einen Tag im Arbeitsspeicher, ein Fehlschlag 30 Minuten.
// Abgelehnte Abrufe (403, 429) pausieren den Host ueber AbrufAblage und werden nie wiederholt.
class EtfAnbieterAbruf(private val api: MarketApi, private val uhr: () -> Long = System::currentTimeMillis) {
    companion object {
        const val TAG_MS = 86_400_000L
        const val KARTE_MS = 30 * TAG_MS
        private const val NEUVERSUCH_MS = 1_800_000L
        private const val MAX_KARTE = 8_000_000
        private const val MAX_LISTE = 14_000_000

        // Ordner der Zuordnungen auf dem Geraet; ohne Ordner (Tests, vor dem Start) bleiben sie im Arbeitsspeicher
        @Volatile var ordner: File? = null

        private const val AMUNDI_SPERRE = "h:www.amundietf.de"
    }

    private val sperre = Mutex()
    private val bestaende = HashMap<String, Pair<Long, EtfAnbieterBestand.Bestand?>>()
    private val karten = HashMap<String, Pair<Long, Map<String, String>>>()
    private val versuche = HashMap<String, Long>()

    private fun datei(name: String): SichereDatei? = ordner?.let { SichereDatei(File(it, "$name.txt")) }

    // Zuordnung aus Speicher, Ablage oder Abruf: erste Zeile der Ablage ist der Zeitpunkt des Abrufs. Schlaegt die Erneuerung fehl, gilt
    // der alte Stand weiter; ein neuer Versuch kommt fruehestens nach 30 Minuten.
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

    // Swap-Fonds zeigen kein Traegerportfolio als Bestand: null, damit der Aufrufer zum US-Zwilling oder zu den zehn groessten Positionen wechselt
    private suspend fun invesco(isin: String, fondsName: String): EtfAnbieterBestand.Bestand? =
        if (EtfAnbieterBestand.invescoSynthetisch(isin, fondsName)) null else text(EtfAnbieterBestand.invescoAdresse(isin), MAX_LISTE)?.let(EtfAnbieterBestand::invescoLesen)

    // ---------------------------------------------------------------- Amundi

    // Anfrage als POST: die Pause nach 403 und 429 merkt der Host-Schluessel, den die Leitung nur fuer GET fuehrt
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

    // ---------------------------------------------------------------- Eingang

    // Bestand des Fonds mit der ISIN beim Anbieter, den Name oder Katalogeintrag nennen; null bei anderen Anbietern, ohne gueltige ISIN,
    // ohne Liste oder bei Swap-ETFs (Amundi, Invesco).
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
