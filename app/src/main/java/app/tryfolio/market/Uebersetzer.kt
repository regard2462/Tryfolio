package app.tryfolio.market

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

// Translates market content of the Prediction Markets into German with DeepL. Every translation is remembered permanently
// (at most MAX texts), so that the same text never costs characters twice. Before each fetch the fetch quota checks
// the characters of the last 31 days.
class Uebersetzer(
    private val anfrage: suspend (url: String, kopf: Map<String, String>, formular: List<Pair<String, String>>) -> MarketApi.Antwort,
    private val kontingent: Abrufkontingent,
    private val datei: File?,
) {
    constructor(api: MarketApi, kontingent: Abrufkontingent, datei: File?) :
        this({ url, kopf, formular -> api.anfrage(url, kopf, formular) }, kontingent, datei)


    companion object {
        const val MAX = 6_000
        // At most this many texts and characters per fetch.
        private const val JE_ABRUF = 40
        private const val ZEICHEN_JE_ABRUF = 6_000
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val karte = LinkedHashMap<String, String>()
    private val sperre = kotlinx.coroutines.sync.Mutex()

    // Last message (limit, wrong key); null if the last fetch succeeded.
    @Volatile var meldung: String? = null
        private set

    init {
        runCatching { if (datei != null && datei.exists()) karte.putAll(json.decodeFromString<Map<String, String>>(datei.readText())) }
    }

    fun bekannt(): Map<String, String> = synchronized(karte) { HashMap(karte) }

    // Fetch missing translations for texte; returns: the newly added ones. Without a key, without quota
    // or on errors, only the known ones remain.
    suspend fun deutsch(texte: Collection<String>, schluessel: String): Map<String, String> {
        if (schluessel.isBlank()) return emptyMap()
        return sperre.withLockSafe {
            val fehlt = synchronized(karte) { texte.map { it.trim() }.filter { it.isNotBlank() && it !in karte }.distinct() }
            val neu = HashMap<String, String>()
            var rest = fehlt
            while (rest.isNotEmpty()) {
                // Batch of up to 40 texts or 6,000 characters
                val paket = ArrayList<String>()
                var zeichen = 0
                for (t in rest) {
                    if (paket.size >= JE_ABRUF || (paket.isNotEmpty() && zeichen + t.length > ZEICHEN_JE_ABRUF)) break
                    paket += t
                    zeichen += t.length
                }
                rest = rest.drop(paket.size)
                if (!kontingent.erlaubt(Abrufkontingent.DEEPL, zeichen.toLong())) { meldung = NewsRepository.LIMIT; break }
                kontingent.buchen(Abrufkontingent.DEEPL, zeichen.toLong())
                val a = anfrage(NachrichtenApis.deeplAdresse(schluessel), NachrichtenApis.deeplKopf(schluessel), NachrichtenApis.deeplFormular(paket))
                when {
                    a.code == 456 -> { kontingent.erschoepft(Abrufkontingent.DEEPL); meldung = NewsRepository.LIMIT; break }
                    a.code == 401 || a.code == 403 -> { meldung = NewsRepository.SCHLUESSEL; break }
                    !a.ok -> break
                }
                val ergebnis = NachrichtenApis.deeplLesen(a.text!!) ?: break
                if (ergebnis.size != paket.size) break
                paket.zip(ergebnis).forEach { (en, de) -> if (de.isNotBlank()) neu[en] = de }
                meldung = null
            }
            if (neu.isNotEmpty()) {
                synchronized(karte) {
                    karte.putAll(neu)
                    while (karte.size > MAX) karte.remove(karte.keys.first())
                }
                speichern()
            }
            neu
        }
    }

    // Whole texts (descriptions) per target language, remembered for the session; separate from the titles of the Prediction Markets.
    private val ganze = LinkedHashMap<String, String>()

    // Already translated text or null.
    fun gemerkt(text: String, ziel: String): String? = synchronized(ganze) { ganze["$ziel|${text.trim()}"] }

    // Translate a longer text. ziel: "DE" (from English) or "EN-US" (from German). Null without
    // a key, without quota or on errors; the same text costs characters only once.
    suspend fun uebersetzen(text: String, ziel: String, schluessel: String): String? {
        val t = text.trim()
        if (schluessel.isBlank() || t.isBlank()) return null
        gemerkt(t, ziel)?.let { return it }
        return sperre.withLockSafe {
            if (!kontingent.erlaubt(Abrufkontingent.DEEPL, t.length.toLong())) { meldung = NewsRepository.LIMIT; return@withLockSafe null }
            kontingent.buchen(Abrufkontingent.DEEPL, t.length.toLong())
            val quelle = if (ziel == "DE") "EN" else "DE"
            val formular = listOf("text" to t, "source_lang" to quelle, "target_lang" to ziel)
            val a = anfrage(NachrichtenApis.deeplAdresse(schluessel), NachrichtenApis.deeplKopf(schluessel), formular)
            when {
                a.code == 456 -> { kontingent.erschoepft(Abrufkontingent.DEEPL); meldung = NewsRepository.LIMIT; return@withLockSafe null }
                a.code == 401 || a.code == 403 -> { meldung = NewsRepository.SCHLUESSEL; return@withLockSafe null }
                !a.ok -> return@withLockSafe null
            }
            val ergebnis = a.text?.let { NachrichtenApis.deeplLesen(it) }?.singleOrNull()?.takeIf { it.isNotBlank() } ?: return@withLockSafe null
            meldung = null
            synchronized(ganze) {
                ganze["$ziel|$t"] = ergebnis
                while (ganze.size > 200) ganze.remove(ganze.keys.first())
            }
            ergebnis
        }
    }

    private suspend fun <T> kotlinx.coroutines.sync.Mutex.withLockSafe(block: suspend () -> T): T {
        lock()
        try { return block() } finally { unlock() }
    }

    private fun speichern() {
        val d = datei ?: return
        val kopie = bekannt()
        runCatching {
            d.parentFile?.mkdirs()
            val tmp = File(d.parentFile, d.name + ".tmp")
            tmp.writeText(json.encodeToString(kopie))
            if (!tmp.renameTo(d)) { d.delete(); tmp.renameTo(d) }
        }
    }
}
