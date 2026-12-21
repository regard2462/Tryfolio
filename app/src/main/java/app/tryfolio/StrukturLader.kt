package app.tryfolio

import app.tryfolio.data.Lang
import app.tryfolio.engine.Struktur
import app.tryfolio.engine.StrukturRegeln
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Daten
import app.tryfolio.market.FirmenSpeicher
import app.tryfolio.market.Investegate
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecInsider
import app.tryfolio.market.StrukturAbruf
import app.tryfolio.market.StrukturNetz
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

// Owners and rights: connection of the fetches (SEC, Wikidata), the maintained bundle, the parent company (GLEIF), the
// British voting rights notifications (Investegate) to network, settings and storage of the app.

private class StrukturNetzAbruf(private val api: MarketApi, private val kennung: () -> String?) : StrukturNetz {
    override suspend fun sec(url: String): String? {
        val k = kennung() ?: return null
        return runCatching { api.anfrage(url, mapOf("User-Agent" to k, "Accept" to "application/json, application/xml, text/xml, */*")).takeIf { it.ok }?.text }.getOrNull()
    }

    override suspend fun secBis(url: String, max: Long, genug: (String) -> Boolean): String? {
        val k = kennung() ?: return null
        return runCatching { api.strom(url, mapOf("User-Agent" to k, "Accept" to "text/html, */*")) { lesenBis(it, max, genug) } }.getOrNull()
    }

    override suspend fun wiki(url: String): String? =
        runCatching { api.anfrage(url, mapOf("Accept" to "application/json")).takeIf { it.ok }?.text }.getOrNull()

    // Reads until genug is true (checked in steps) or max unpacked bytes are reached; the rest is not taken
    private fun lesenBis(ein: InputStream, max: Long, genug: (String) -> Boolean): String {
        val aus = ByteArrayOutputStream()
        val puffer = ByteArray(16_384)
        var naechste = SCHRITT
        while (aus.size() < max) {
            val n = ein.read(puffer, 0, minOf(puffer.size.toLong(), max - aus.size()).toInt())
            if (n < 0) break
            aus.write(puffer, 0, n)
            if (aus.size() >= naechste) {
                naechste = aus.size() + SCHRITT
                if (genug(aus.toByteArray().decodeToString())) break
            }
        }
        return aus.toByteArray().decodeToString()
    }

    private companion object {
        const val SCHRITT = 192 * 1024
    }
}

private class StrukturDatei(private val ordner: File) : FirmenSpeicher {
    override fun lesen(name: String): String? = runCatching { SichereDatei(File(ordner, name)).lesen().toString(Charsets.UTF_8) }.getOrNull()

    override fun schreiben(name: String, text: String) {
        SichereDatei(File(ordner, name)).schreiben(text.toByteArray(Charsets.UTF_8))
    }
}

private object StrukturDienst {
    @Volatile private var abruf: StrukturAbruf? = null

    fun holen(state: AppState): StrukturAbruf = abruf ?: synchronized(this) {
        abruf ?: StrukturAbruf(
            StrukturNetzAbruf(MarketApi()) { SecInsider.kennung(state.settingsFlow.value.secKontakt) },
            StrukturDatei(state.store.ordner),
            { System.currentTimeMillis() },
        ).also { abruf = it }
    }

    // Maintained cases from the assets, read once
    val buendel: Struktur.Buendel? by lazy { runCatching { Struktur.buendelLesen(Daten.text("struktur/sonderfaelle.json")) }.getOrNull() }
}

// Maintained case for the security, without network; null without an entry
internal fun gepflegteStruktur(symbol: String, isin: String): Struktur.Sonderfall? = StrukturRegeln.gepflegt(StrukturDienst.buendel, symbol, isin, "")

// Owners and rights of a security: maintained case, fetches (SEC, Wikidata), parent company, institutions and British
// voting rights notifications. Each source is silently missing if it delivers nothing; null if there is nothing to show.
internal suspend fun AppState.eigentuemerStruktur(symbol: String, name: String): Struktur.Ergebnis? = withContext(Dispatchers.IO) {
    val isin = isinFor(symbol)
    val mitSec = SecInsider.kennung(settingsFlow.value.secKontakt) != null
    val sprache = if (I18n.lang == Lang.DE) "de" else "en"
    val auto = runCatching { StrukturDienst.holen(this@eigentuemerStruktur).laden(symbol, name, isin, mitSec, sprache) }.getOrNull()
    val heute = java.time.LocalDate.now().toString()
    var e: Struktur.Ergebnis? = StrukturRegeln.zusammen(gepflegteStruktur(symbol, isin), auto, heute)

    val belege = ArrayList(e?.belege.orEmpty())
    val halter = ArrayList(e?.halter.orEmpty())
    fun beleg(n: String, url: String?): Int { belege += Struktur.Beleg(n, url, ""); return belege.size - 1 }
    val einzeln = (e?.gattungen?.count { it.art != Struktur.GArt.ADS } ?: 1) <= 1

    // British companies: voting rights notifications (TR-1) via Investegate, only with the confirmation under Zugaenge
    val kuerzel = Investegate.ticker(symbol)
    if (kuerzel != null && settingsFlow.value.okInvestegate && halter.none { it.art != Struktur.Art.STREUBESITZ }) {
        val liste = runCatching { investegateStimmrechte(kuerzel) }.getOrNull().orEmpty().take(8)
        for (eintrag in liste) {
            val m = runCatching { investegateTr1(eintrag.link) }.getOrNull() ?: continue
            val p = m.nachher.gesamt ?: continue
            if (m.halter.isBlank() || halter.any { it.name.equals(m.halter, true) } || p <= 0.0) continue
            val b = beleg("Investegate, Stimmrechtsmeldung ${m.halter}", eintrag.link)
            halter += Struktur.Halter(m.halter, StrukturRegeln.halterArt(m.halter, true), stimmen = p, kapital = if (einzeln) p else null, beleg = b)
            if (halter.size >= 8) break
        }
    }
    // Parent company according to GLEIF
    val geprueft = LinkedHashSet<String>(e?.geprueft.orEmpty())
    if (kuerzel != null && settingsFlow.value.okInvestegate) geprueft += "INVESTEGATE"
    var mutter = e?.mutter.orEmpty()
    if (mutter.isBlank() && isin.length == 12) {
        geprueft += "GLEIF"
        runCatching { konzernmutter(symbol) }.getOrNull()?.let { m ->
            mutter = m.name
            beleg("GLEIF (CC0)", "https://www.gleif.org/en/meta/lei-data-terms-of-use")
        }
    }
    if (e == null && halter.isEmpty() && mutter.isBlank() && geprueft.isEmpty()) return@withContext null
    val basis = e ?: Struktur.Ergebnis(firma = name)
    e = basis.copy(halter = halter, belege = belege, mutter = mutter, geprueft = geprueft.toList())
    e
}

// Holders of a stock for other parts of the app (for example the network of interconnections): one call, one cache,
// one set of fetches. Stakes are fully computed (percent of all shares and all votes, as far as derivable), plus type, share class,
// whether the holder is an activist, and the source with link and date of the document.
class StrukturHalter(
    val name: String,
    val art: String,
    val kapital: Double?,
    val stimmen: Double?,
    // Percent of the share class, if reported that way (Schedule 13G and 13D state the share of the class)
    val gattung: String?,
    val klasse: Double?,
    val aktivist: Boolean,
    val quelle: Struktur.Beleg?,
)

internal suspend fun AppState.halterEinerAktie(symbol: String, name: String): List<StrukturHalter> {
    val e = eigentuemerStruktur(symbol, name) ?: return emptyList()
    return halterAusErgebnis(e)
}

// Pure part of halterEinerAktie: holders with computed stakes (without the summary line of the free float)
fun halterAusErgebnis(roh: Struktur.Ergebnis): List<StrukturHalter> {
    // Duplicate holders are merged, impossible stakes are dropped
    val e = StrukturRegeln.bereinigt(roh)
    val v = StrukturRegeln.verteilung(e.gattungen)
    return e.halter.filter { it.art != Struktur.Art.STREUBESITZ }.map { h ->
        val (k, s) = StrukturRegeln.halterAnteile(h, v)
        StrukturHalter(h.name, h.art, k, s, h.gattung, h.klasse, h.aktivist, e.belege.getOrNull(h.beleg))
    }
}

// [0.81] Large holders from the filings under 13D and 13G if Yahoo delivers no holders. Uses the same result, loaded once,
// as the section "Eigentuemer und Rechte" (nothing is fetched twice). Only US symbols and only with the contact address at the SEC.
internal suspend fun AppState.halterAusMeldungen(symbol: String): app.tryfolio.market.Halter.Daten? {
    if (!app.tryfolio.market.SecRueckfall.US_KUERZEL.matches(symbol)) return null
    if (SecInsider.kennung(settingsFlow.value.secKontakt) == null) return null
    val name = quotes.value[symbol]?.name.orEmpty().ifBlank { app.tryfolio.market.Symbols.name(symbol) }
    val e = eigentuemerStruktur(symbol, name) ?: return null
    return app.tryfolio.market.Halter.ausMeldungen(e)
}

// [0.81] Level below a holder of the organization chart (owners, holdings, subsidiaries from Wikidata), loaded when expanding
internal suspend fun AppState.halterEbene(name: String, qid: String): app.tryfolio.market.HalterEbene? = withContext(Dispatchers.IO) {
    val sprache = if (I18n.lang == Lang.DE) "de" else "en"
    runCatching { StrukturDienst.holen(this@halterEbene).ebene(name, qid, sprache) }.getOrNull()
}
