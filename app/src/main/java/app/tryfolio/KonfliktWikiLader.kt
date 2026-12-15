package app.tryfolio

import app.tryfolio.data.Lang
import app.tryfolio.engine.KonfliktArtikel
import app.tryfolio.engine.KonfliktWiki
import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.Browserkennung
import app.tryfolio.market.MarketApi
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// Live-Abruf laufender Konflikte direkt von den erlaubten Wikipedia-HTML-Seiten (/wiki/...):
// Chrome-User-Agent, 2 s Pause zwischen Requests, 24 h Zwischenspeicher auf dem Geraet, vollstaendig fehlertolerant
// (bei Offline/Fehler bleibt die bestehende UCDP-Ansicht unberuehrt).

private val konfliktWikiJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val konfliktWikiSperre = Mutex()
private val konfliktWikiStand = ConcurrentHashMap<String, KonfliktWiki.Stand>()
private val konfliktWikiFehlerAm = ConcurrentHashMap<String, Long>()
private var konfliktWikiLetzterAbruf = 0L
private const val KONFLIKT_WIKI_FEHLER_PAUSE_MS = 3_600_000L

private fun AppState.konfliktWikiDatei(sprache: String): SichereDatei =
    SichereDatei(File(File(store.ordner, "risiken").apply { mkdirs() }, "konflikte-wiki-$sprache.json"))

// Sofort bekannter Speicherstand ohne I/O (fuer ruckelfreien Erstaufbau)
internal fun AppState.konfliktWikiBekannt(deutsch: Boolean = settingsFlow.value.sprache == Lang.DE): KonfliktWiki.Stand? =
    konfliktWikiStand[if (deutsch) "de" else "en"] ?: konfliktWikiStand["en"]

private suspend fun abrufMitPause(api: MarketApi, url: String): String? {
    val jetzt = System.currentTimeMillis()
    val warte = konfliktWikiLetzterAbruf + KonfliktWiki.PAUSE_MS - jetzt
    if (warte > 0) delay(warte)
    konfliktWikiLetzterAbruf = System.currentTimeMillis()
    val kopf = mapOf(
        "User-Agent" to Browserkennung.windows(),
        "Accept" to "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8",
    )
    return runCatching { api.anfrage(url, kopf, max = 4_000_000).takeIf { it.ok }?.text }
        .onFailure { if (it is CancellationException) throw it }
        .getOrNull()
}

// Laedt die laufenden Konflikte von Wikipedia (24 h Zwischenspeicher). Bei Offline/Fehler kommt der letzte gespeicherte
// Stand oder null zurueck; die bestehende UCDP-Ansicht bleibt immer unberuehrt.
internal suspend fun AppState.konfliktWikiLive(deutsch: Boolean = settingsFlow.value.sprache == Lang.DE): KonfliktWiki.Stand? {
    val sprache = if (deutsch) "de" else "en"
    val jetzt = System.currentTimeMillis()
    return konfliktWikiSperre.withLock {
        val speicher = konfliktWikiStand[sprache]
        if (speicher != null && jetzt >= speicher.abgerufen && jetzt - speicher.abgerufen < KonfliktWiki.GUELTIG_MS) {
            return@withLock speicher
        }
        val datei = konfliktWikiDatei(sprache)
        val alt = speicher ?: withContext(Dispatchers.IO) {
            runCatching { datei.lesen().toString(Charsets.UTF_8) }.getOrNull()
        }?.let { text ->
            runCatching { konfliktWikiJson.decodeFromString(KonfliktWiki.Stand.serializer(), text) }.getOrNull()
        }
        if (alt != null) {
            konfliktWikiStand[sprache] = alt
            if (jetzt >= alt.abgerufen && jetzt - alt.abgerufen < KonfliktWiki.GUELTIG_MS) {
                return@withLock alt
            }
        }
        if (jetzt - (konfliktWikiFehlerAm[sprache] ?: 0L) < KONFLIKT_WIKI_FEHLER_PAUSE_MS) {
            return@withLock alt
        }

        val api = MarketApi()
        // Englisch ist die umfassendste strukturierte Liste; bei Deutsch zunaechst de-Liste, bei Luecken/Fehler en-Liste (mit 2 s Pause)
        var neu: KonfliktWiki.Stand? = null
        if (deutsch) {
            val deHtml = abrufMitPause(api, KonfliktWiki.DE_LISTE_URL)
            neu = deHtml?.let { withContext(Dispatchers.Default) { KonfliktWiki.parseSeite(it, "de", jetzt) } }
        }
        if (neu == null || neu.eintraege.isEmpty()) {
            val enHtml = abrufMitPause(api, KonfliktWiki.EN_LISTE_URL)
            neu = enHtml?.let { withContext(Dispatchers.Default) { KonfliktWiki.parseSeite(it, "en", jetzt) } }
        }

        if (neu == null || neu.eintraege.isEmpty()) {
            konfliktWikiFehlerAm[sprache] = jetzt
            return@withLock alt
        }
        konfliktWikiStand[sprache] = neu
        withContext(Dispatchers.IO) {
            runCatching { datei.schreiben(konfliktWikiJson.encodeToString(KonfliktWiki.Stand.serializer(), neu).toByteArray(Charsets.UTF_8)) }
        }
        neu
    }
}

// ------------------------------------------------------------ [0.85] Artikel und Einleitung zu einem Konflikt
// Nur ueber die MediaWiki-API (action=query): ein Link entsteht erst, wenn die API den Artikel bestaetigt. Deutsch zuerst, englisch
// wenn die API den deutschen als fehlend meldet. Neue Konflikte: Treffer in der Liste laufender Konflikte, sonst hoechstens zwei
// Suchen. Abruf erst beim Oeffnen des Konfliktblatts, gleicher Abstand (2 s) und gleiche Sperre wie der Listenabruf, Ergebnis
// 24 Stunden auf dem Geraet. Ohne Antwort (kein Netz, Sperre) wird nichts gespeichert und es gilt der feste Link.

private val konfliktArtikelListe = MapSerializer(serializer<String>(), KonfliktArtikel.Ergebnis.serializer())
private val konfliktArtikelFehlerAm = ConcurrentHashMap<String, Long>()
private const val KONFLIKT_ARTIKEL_FEHLER_PAUSE_MS = 600_000L
@Volatile private var konfliktArtikelGelesen = false
private var konfliktArtikelSuchen = 0

private fun AppState.konfliktArtikelDatei(): SichereDatei =
    SichereDatei(File(File(store.ordner, "risiken").apply { mkdirs() }, "konflikte-artikel.json"))

private suspend fun abstandHalten() {
    val warte = konfliktWikiLetzterAbruf + KonfliktWiki.PAUSE_MS - System.currentTimeMillis()
    if (warte > 0) delay(warte)
    konfliktWikiLetzterAbruf = System.currentTimeMillis()
}

private suspend fun artikelPruefen(hole: suspend (String) -> String?, sprache: String, titel: String): KonfliktArtikel.Pruefung =
    KonfliktArtikel.pruefung(sprache, hole(KonfliktArtikel.titelUrl(sprache, titel))?.let { KonfliktArtikel.parseSeiten(it) })

// Kuratierte Konflikte: die gepflegten Titel zur Laufzeit pruefen, englisch nur wenn der deutsche fehlt
private suspend fun kuratiertWaehlen(hole: suspend (String) -> String?, schluessel: String, deutsch: Boolean): KonfliktArtikel.Wahl {
    val deTitel = KonfliktWiki.kuratiertDe(schluessel)
    val enTitel = KonfliktWiki.kuratiertEn(schluessel)
    suspend fun de() = if (deTitel == null) KonfliktArtikel.Pruefung(KonfliktArtikel.Stand.FEHLT) else artikelPruefen(hole, "de", deTitel)
    suspend fun en() = if (enTitel == null) KonfliktArtikel.Pruefung(KonfliktArtikel.Stand.FEHLT) else artikelPruefen(hole, "en", enTitel)
    val erste = if (deutsch) de() else en()
    val zweite = if (erste.stand == KonfliktArtikel.Stand.FEHLT) (if (deutsch) en() else de()) else null
    return if (deutsch) KonfliktArtikel.waehle(true, erste, zweite) else KonfliktArtikel.waehle(false, zweite, erste)
}

// Neue Konflikte: Treffer der Liste (ohne Suche) oder Suche im englischen Wikipedia; der deutsche Artikel kommt ueber den Sprachlink
private suspend fun neuWaehlen(
    hole: suspend (String) -> String?, schluessel: String, deutsch: Boolean, liste: List<KonfliktWiki.Eintrag>,
): KonfliktArtikel.Wahl {
    val zerlegt = KonfliktArtikel.zerlege(schluessel)
    var sprache = ""
    var seite: KonfliktArtikel.Seite? = null
    val eintrag = KonfliktArtikel.besterEintrag(schluessel, liste)
    val eintragTitel = eintrag?.let { KonfliktArtikel.titelAusAdresse(it.url) }
    if (eintrag != null && eintragTitel != null) {
        val antwort = hole(KonfliktArtikel.titelUrl(eintrag.sprache, eintragTitel)) ?: return KonfliktArtikel.Wahl(null, false)
        val s = KonfliktArtikel.parseSeiten(antwort)?.firstOrNull() ?: return KonfliktArtikel.Wahl(null, false)
        if (s.vorhanden && !s.mehrdeutig && KonfliktArtikel.bewerte(zerlegt, s.titel, s.auszug) != null) { sprache = eintrag.sprache; seite = s }
    }
    if (seite == null) {
        for (q in KonfliktArtikel.suchbegriffe(schluessel)) {
            if (konfliktArtikelSuchen >= KonfliktArtikel.MAX_SUCHEN) return KonfliktArtikel.Wahl(null, false)
            konfliktArtikelSuchen++
            val antwort = hole(KonfliktArtikel.suchUrl(q)) ?: return KonfliktArtikel.Wahl(null, false)
            val treffer = KonfliktArtikel.parseSeiten(antwort) ?: return KonfliktArtikel.Wahl(null, false)
            val b = KonfliktArtikel.besterTreffer(schluessel, treffer)
            if (b != null) { sprache = "en"; seite = b; break }
        }
    }
    val gefunden = seite ?: return KonfliktArtikel.Wahl(null, true)
    val eigener = KonfliktArtikel.Pruefung(KonfliktArtikel.Stand.DA, KonfliktArtikel.artikelAus(sprache, gefunden))
    if (sprache == "de") return KonfliktArtikel.waehle(deutsch, eigener, null)
    val deP = if (!deutsch) null
    else gefunden.deTitel?.let { artikelPruefen(hole, "de", it) } ?: KonfliktArtikel.Pruefung(KonfliktArtikel.Stand.FEHLT)
    return KonfliktArtikel.waehle(deutsch, deP, eigener)
}

// Bestaetigter Artikel mit Einleitung zu einem UCDP-Konflikt ("SeiteA|SeiteB"); null ohne Bestaetigung oder Antwort
internal suspend fun AppState.konfliktArtikel(schluessel: String, deutsch: Boolean = settingsFlow.value.sprache == Lang.DE): KonfliktArtikel.Artikel? {
    KonfliktArtikel.gemerkt(schluessel, deutsch)?.let { return it.artikel }
    return konfliktWikiSperre.withLock {
        KonfliktArtikel.gemerkt(schluessel, deutsch)?.let { return@withLock it.artikel }
        if (!konfliktArtikelGelesen) {
            val text = withContext(Dispatchers.IO) { runCatching { konfliktArtikelDatei().lesen().toString(Charsets.UTF_8) }.getOrNull() }
            text?.let { runCatching { konfliktWikiJson.decodeFromString(konfliktArtikelListe, it) }.getOrNull() }?.let { KonfliktArtikel.einlesen(it) }
            konfliktArtikelGelesen = true
            KonfliktArtikel.gemerkt(schluessel, deutsch)?.let { return@withLock it.artikel }
        }
        val fehlerSchluessel = (if (deutsch) "de|" else "en|") + schluessel
        if (System.currentTimeMillis() - (konfliktArtikelFehlerAm[fehlerSchluessel] ?: 0L) < KONFLIKT_ARTIKEL_FEHLER_PAUSE_MS) return@withLock null
        if (AbrufAblage.gesperrt(MarketApi.WIKI_SPERRE)) return@withLock null
        val api = MarketApi()
        var gedrosselt = false
        val hole: suspend (String) -> String? = { url ->
            if (gedrosselt || AbrufAblage.gesperrt(MarketApi.WIKI_SPERRE)) null
            else {
                abstandHalten()
                api.wikiHolen(url) { gedrosselt = true }
            }
        }
        val liste = konfliktWikiBekannt(deutsch)?.eintraege.orEmpty()
        val wahl = runCatching {
            if (KonfliktWiki.hatKuratiertenLink(schluessel)) kuratiertWaehlen(hole, schluessel, deutsch)
            else neuWaehlen(hole, schluessel, deutsch, liste)
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        if (wahl == null || !wahl.endgueltig) {
            konfliktArtikelFehlerAm[fehlerSchluessel] = System.currentTimeMillis()
            return@withLock wahl?.artikel
        }
        KonfliktArtikel.merken(schluessel, deutsch, wahl.artikel)
        val bytes = konfliktWikiJson.encodeToString(konfliktArtikelListe, KonfliktArtikel.momentaufnahme()).toByteArray(Charsets.UTF_8)
        withContext(Dispatchers.IO) { runCatching { konfliktArtikelDatei().schreiben(bytes) } }
        wahl.artikel
    }
}

// Adresse fuer den Tipp auf "Artikel auf Wikipedia" ausserhalb des Konfliktblatts: bestaetigter Artikel, sonst der feste Link.
// Kuratierte Konflikte oeffnen sofort; fuer neue wird hoechstens 8 Sekunden gesucht.
internal suspend fun AppState.konfliktLink(schluessel: String, deutsch: Boolean): String {
    val fest = KonfliktWiki.wikiLink(schluessel, deutsch)
    KonfliktArtikel.gemerkt(schluessel, deutsch)?.let { return it.artikel?.url ?: fest }
    if (KonfliktWiki.hatKuratiertenLink(schluessel)) return fest
    return withTimeoutOrNull(8_000L) { konfliktArtikel(schluessel, deutsch) }?.url ?: fest
}

// [0.88] Tipp auf eine Zeile der Liste "Weitere Konflikte". Eine Zeile der deutschen Liste ohne deutschen Artikel (Rotlink oder Text
// ohne Link) bekommt den englischen Artikel, den die Suche im englischen Wikipedia bestaetigt (Titel nennt einen Konflikt und alle
// unterscheidenden Woerter der Zeile); sonst die englische Suchseite. Alles andere oeffnet die Adresse der Zeile. Ergebnis 24 Stunden
// auf dem Geraet, ohne Antwort (kein Netz, Sperre) gilt die Adresse der Zeile und nichts wird gemerkt.
internal suspend fun AppState.konfliktEintragLink(e: KonfliktWiki.Eintrag, listeUrl: String): String {
    val fest = e.url.ifBlank { listeUrl }
    if (!KonfliktWiki.ohneArtikelLink(e)) return fest
    val schluessel = "liste|" + e.name
    val suche = KonfliktWiki.englischeSuche(e.name)
    KonfliktArtikel.gemerkt(schluessel, true)?.let { return it.artikel?.url ?: suche }
    return withTimeoutOrNull(15_000L) {
        konfliktWikiSperre.withLock {
            KonfliktArtikel.gemerkt(schluessel, true)?.let { return@withLock it.artikel?.url ?: suche }
            if (!konfliktArtikelGelesen) {
                val text = withContext(Dispatchers.IO) { runCatching { konfliktArtikelDatei().lesen().toString(Charsets.UTF_8) }.getOrNull() }
                text?.let { runCatching { konfliktWikiJson.decodeFromString(konfliktArtikelListe, it) }.getOrNull() }?.let { KonfliktArtikel.einlesen(it) }
                konfliktArtikelGelesen = true
                KonfliktArtikel.gemerkt(schluessel, true)?.let { return@withLock it.artikel?.url ?: suche }
            }
            if (AbrufAblage.gesperrt(MarketApi.WIKI_SPERRE)) return@withLock fest
            val api = MarketApi()
            var gedrosselt = false
            val hole: suspend (String) -> String? = { url ->
                if (gedrosselt || AbrufAblage.gesperrt(MarketApi.WIKI_SPERRE)) null
                else {
                    abstandHalten()
                    api.wikiHolen(url) { gedrosselt = true }
                }
            }
            val wahl = runCatching {
                app.tryfolio.market.WikiRueckfall.waehle(app.tryfolio.market.WikiRueckfall.reihe(true)) { l ->
                    if (l == "de") {
                        val p = artikelPruefen(hole, "de", KonfliktArtikel.titelAusAdresse(e.url) ?: e.name)
                        when (p.stand) {
                            KonfliktArtikel.Stand.DA -> p.artikel?.let { app.tryfolio.market.WikiRueckfall.Versuch.da(it) } ?: app.tryfolio.market.WikiRueckfall.Versuch.fehlt
                            KonfliktArtikel.Stand.FEHLT -> app.tryfolio.market.WikiRueckfall.Versuch.fehlt
                            KonfliktArtikel.Stand.UNBEKANNT -> app.tryfolio.market.WikiRueckfall.Versuch.unbekannt
                        }
                    } else {
                        // Ohne unterscheidendes Wort (nur "Konflikt") ist keine Suche sinnvoll
                        val seiten = if (KonfliktArtikel.kernListe(e.name).isEmpty()) emptyList()
                        else hole(KonfliktArtikel.suchUrl(KonfliktArtikel.listenSuchbegriff(e.name)))?.let { KonfliktArtikel.parseSeiten(it) }
                        if (seiten == null) app.tryfolio.market.WikiRueckfall.Versuch.unbekannt
                        else KonfliktArtikel.besterListenTreffer(e.name, seiten)
                            ?.let { app.tryfolio.market.WikiRueckfall.Versuch.da(KonfliktArtikel.artikelAus("en", it)) }
                            ?: app.tryfolio.market.WikiRueckfall.Versuch.fehlt
                    }
                }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            when (wahl) {
                is app.tryfolio.market.WikiRueckfall.Wahl.Gefunden -> {
                    KonfliktArtikel.merken(schluessel, true, wahl.wert)
                    konfliktArtikelSichern()
                    wahl.wert.url
                }
                is app.tryfolio.market.WikiRueckfall.Wahl.Nichts -> {
                    KonfliktArtikel.merken(schluessel, true, null)
                    konfliktArtikelSichern()
                    suche
                }
                else -> fest
            }
        }
    } ?: fest
}

private suspend fun AppState.konfliktArtikelSichern() {
    val bytes = konfliktWikiJson.encodeToString(konfliktArtikelListe, KonfliktArtikel.momentaufnahme()).toByteArray(Charsets.UTF_8)
    withContext(Dispatchers.IO) { runCatching { konfliktArtikelDatei().schreiben(bytes) } }
}
