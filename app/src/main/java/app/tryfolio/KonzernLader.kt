package app.tryfolio

import app.tryfolio.data.Lang
import app.tryfolio.engine.Konzern
import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.FirmaGeschichte
import app.tryfolio.market.FirmaStandorte
import app.tryfolio.market.FirmaWikidata
import app.tryfolio.market.Gleif
import app.tryfolio.market.KonzernQuellen
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecBericht
import app.tryfolio.market.SecInsider
import app.tryfolio.market.WikidataAnspruch
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

// Anbindung von "Konzern und Leitung" an Netz, Einstellungen und Speicher. Je Wert liegt eine kleine Datei auf dem Geraet
// (14 Tage gueltig). Abgerufen wird erst, wenn der Abschnitt aufgeklappt ist: GLEIF (Sitz, direkte Toechter, Mutter) und
// Wikidata (Leitung, Toechter) ohne Schluessel, SEC (Anlage 21, Form 4) nur mit Kontaktadresse unter Zugaenge, hoechstens
// zwei Abrufe je Sekunde.

private val konzernApi by lazy { MarketApi() }
private val konzernSperre = Mutex()
private const val KONZERN_GUELTIG_MS = 14 * 86_400_000L
private const val KONZERN_SEC_PAUSE_MS = 500L

private fun AppState.konzernDatei(symbol: String): SichereDatei {
    val ordner = File(store.ordner, "firma-konzern").apply { mkdirs() }
    val sprache = if (settingsFlow.value.sprache == Lang.DE) ".de" else ".en"
    // v3: Verstorbene, Ausgeschiedene und doppelte Einzelaemter (genau ein CEO) sind aus der Leitung entfernt; aeltere Staende gelten nicht mehr
    return SichereDatei(File(ordner, symbol.replace(Regex("[^A-Za-z0-9]"), "_") + sprache + ".v3.json"))
}

// Was ohne Abruf bekannt ist (auch abgelaufen); null ohne gespeicherten Stand
fun AppState.konzernGespeichert(symbol: String): Konzern.Daten? =
    runCatching { Konzern.lesen(konzernDatei(symbol).lesen().toString(Charsets.UTF_8)) }.getOrNull()

fun konzernFrisch(d: Konzern.Daten?): Boolean = d != null && System.currentTimeMillis() - d.abgerufen < KONZERN_GUELTIG_MS

// Segmente aus dem schon gespeicherten Jahresbericht (der Abschnitt Umsatzquellen laedt ihn); ohne Abruf, leer ohne Stand
suspend fun AppState.konzernSegmente(symbol: String): List<Konzern.Segment> = withContext(Dispatchers.IO) {
    val e = runCatching { firmenberichte.gespeichert(symbol) }.getOrNull() ?: return@withContext emptyList()
    val b = e.bericht?.takeIf { e.status == SecBericht.Status.OK && it.segmenteStatus == 0 } ?: return@withContext emptyList()
    Konzern.segmente(b.segmente.map { it.n to it.w })
}

// Konzern und Leitung laden: frischer Stand von der Platte, sonst Abruf. Ohne Netz bleibt der alte Stand; null ohne beides.
suspend fun AppState.konzernLaden(symbol: String, name: String): Konzern.Daten? = withContext(Dispatchers.IO) {
    val alt = konzernGespeichert(symbol)
    if (konzernFrisch(alt)) return@withContext alt
    konzernSperre.withLock {
        konzernGespeichert(symbol)?.takeIf { konzernFrisch(it) }?.let { return@withLock it }
        val neu = runCatching { konzernAbrufen(symbol, name) }.getOrNull() ?: return@withLock alt
        runCatching { konzernDatei(symbol).schreiben(Konzern.schreiben(neu).toByteArray(Charsets.UTF_8)) }
        neu
    }
}

// Aussagen, die "Konzern und Leitung" aus dem Wikidata-Eintrag der Firma liest: CEO, Vorsitz, Board, Direktor, Sitz, Land, Toechter
private val KONZERN_EIGENSCHAFTEN = listOf("P169", "P488", "P3320", "P1037", "P159", "P17", "P355")

// Wer laut Wikidata gestorben ist, fuehrt die Firma nicht mehr (fruehere Konzernchefs stehen oft ohne Enddatum im Board). Je Person
// ein kleiner Abruf (Sterbedatum P570), nacheinander. Laesst sich eine Person nicht pruefen, bleibt sie nur mit Amtsbeginn stehen.
// Bis zu vier Abrufe zugleich statt nacheinander (VW: mehr als 40 Sekunden bei vielen Personen im Board); die Reihenfolge bleibt.
private suspend fun lebende(personen: List<Konzern.Person>): List<Konzern.Person> = kotlinx.coroutines.coroutineScope {
    val gleichzeitig = kotlinx.coroutines.sync.Semaphore(4)
    personen.map { p ->
        async {
            if (p.qid.isBlank()) return@async p
            val antwort = gleichzeitig.withPermit {
                runCatching { konzernApi.anfrage(WikidataAnspruch.adresse(p.qid, "P570"), max = WikidataAnspruch.MAX_BYTES).takeIf { it.ok }?.text }.getOrNull()
                    .also { delay(60) }
            }
            val tot = WikidataAnspruch.hatAussage(antwort, "P570")
            if (tot == true || (tot == null && p.seit.isBlank())) null else p
        }
    }.awaitAll().filterNotNull()
}

// Beschriftungen zu Wikidata-Kennungen in der Sprache der App, sonst Englisch
private suspend fun wikidataNamen(ids: List<String>, sprache: String): Map<String, String> {
    val aus = HashMap<String, String>()
    for (teil in ids.chunked(50)) {
        val t = runCatching { konzernApi.anfrage(FirmaWikidata.eintraegeAdresse(teil, "labels", "$sprache|en")).takeIf { it.ok }?.text }.getOrNull() ?: continue
        aus.putAll(FirmaWikidata.beschriftungen(t, sprache))
        delay(100)
    }
    return aus
}

// null, wenn keine Quelle erreichbar war (dann wird nichts gespeichert); sonst die Daten, auch wenn nichts gefunden wurde
private suspend fun AppState.konzernAbrufen(symbol: String, name: String): Konzern.Daten? {
    val sprache = if (settingsFlow.value.sprache == Lang.DE) "de" else "en"
    val isin = isinFor(symbol)
    val kennung = SecInsider.kennung(settingsFlow.value.secKontakt)
    val geprueft = LinkedHashSet<String>()
    val quellen = LinkedHashSet<String>()
    var netz = false
    var land = ""
    var mutter = ""

    // GLEIF: Sitz der Firma, direkte Toechter und Konzernmutter
    var gleif = emptyList<Konzern.Tochter>()
    if (isin.length == 12) {
        geprueft += "GLEIF"
        val gk = mapOf("Accept" to "application/vnd.api+json")
        val satz = runCatching { konzernApi.anfrage(Gleif.leiSuche(isin), gk).takeIf { it.ok }?.text }.getOrNull()?.let { Gleif.satzLesen(it) }
        if (satz != null) {
            netz = true
            land = satz.land.uppercase().takeIf { it.length == 2 }.orEmpty()
            Gleif.landMerken(isin, land)
            val liste = ArrayList<Konzern.Tochter>()
            var seite = 1
            var letzte = 1
            while (seite <= minOf(letzte, KonzernQuellen.GLEIF_SEITEN)) {
                val k = runCatching { konzernApi.anfrage(KonzernQuellen.kinderAdresse(satz.lei, seite), gk, max = 6_000_000).takeIf { it.ok }?.text }.getOrNull()
                    ?.let { KonzernQuellen.kinderLesen(it, name) } ?: break
                liste += KonzernQuellen.kinder(k)
                letzte = k.letzteSeite
                seite++
                delay(150)
            }
            gleif = liste
            if (liste.isNotEmpty()) quellen += "GLEIF"
        }
        runCatching { konzernmutter(symbol) }.getOrNull()?.let { m -> mutter = m.name; quellen += "GLEIF" }
    }

    // Wikidata: Leitung (P169, P488, P3320, P1037) und Toechter (P355) mit Land
    var wdLeitung = emptyList<Konzern.Person>()
    var wdToechter = emptyList<Konzern.Tochter>()
    geprueft += "WIKIDATA"
    val qid = runCatching { firmaWikidata(name) }.getOrNull()?.kennung?.takeIf { it.isNotBlank() }
    if (qid != null) {
        // Nur die gebrauchten Aussagen, einzeln und nacheinander (der ganze Eintrag einer grossen Firma hat viele Megabyte und
        // fuellte mit den anderen Abrufen den Speicher)
        val claims = runCatching { WikidataAnspruch.laden(qid, KONZERN_EIGENSCHAFTEN) { u -> konzernApi.anfrage(u, max = WikidataAnspruch.MAX_BYTES).takeIf { it.ok }?.text } }.getOrNull()
        if (claims != null) {
            netz = true
            val leitung = KonzernQuellen.leitungLesen(claims)
            val toechter = KonzernQuellen.toechterLesen(claims)
            val namen = wikidataNamen((leitung.map { it.id } + toechter.map { it.id }).distinct(), sprache)
            wdLeitung = lebende(KonzernQuellen.personen(leitung, namen))
            val hq = FirmaGeschichte.aussagen(claims, "P159").filter { it.ende == null }.firstNotNullOfOrNull { it.id }
            val eigenLand = FirmaGeschichte.aussagen(claims, "P17").firstNotNullOfOrNull { it.id }
            val laender = wikidataLaender(listOfNotNull(hq, eigenLand) + toechter.map { it.id }, listOfNotNull(hq, eigenLand))
            wdToechter = KonzernQuellen.toechter(toechter, namen, laender)
            if (land.isBlank()) land = hq?.let { laender[it] } ?: eigenLand?.let { laender[it] }.orEmpty()
            if (wdLeitung.isNotEmpty() || wdToechter.isNotEmpty()) quellen += "WIKIDATA"
        }
    }
    if (land.isBlank() && isin.length >= 2 && isin.take(2).all { it in 'A'..'Z' }) land = isin.take(2).takeIf { it != "XS" && it != "EU" }.orEmpty()

    // SEC: Anlage 21 des Jahresberichts (Toechter mit Rechtsordnung) und Fuehrung aus den Meldungen von Insidern
    var ex21 = emptyList<Konzern.Tochter>()
    var secPersonen = emptyList<Konzern.Person>()
    var ausgeschieden = emptyList<String>()
    if (kennung != null) {
        geprueft += "SEC"
        secPersonen = app.tryfolio.engine.Runde9a.sekCeoBereinigt(KonzernQuellen.fuehrungAusMeldungen(sec.value?.geschaefte.orEmpty(), symbol))
        // Abgaenge aus Meldungen 8-K Item 5.02 (nur, was schon gelesen ist): Person und Tag
        val abgaenge = app.tryfolio.market.AchtKAbruf.gemerkt(symbol)?.warnzeichen.orEmpty()
            .filter { it.art == app.tryfolio.market.AchtK.Art.FUEHRUNG && it.detail?.ereignis != null && !it.detail?.person.isNullOrBlank() }
            .map { it.detail!!.person to it.tag }
        ausgeschieden = KonzernQuellen.ausgeschiedene(sec.value?.geschaefte.orEmpty(), symbol, abgaenge)
        if (secPersonen.isNotEmpty()) quellen += "SEC"
        val aufloeser = firmaAufloeser()
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        suspend fun sek(url: String): String? {
            if (AbrufAblage.gesperrt("q:sec")) return null
            delay(KONZERN_SEC_PAUSE_MS)
            return runCatching { konzernApi.anfrage(url, kopf, max = 3_000_000).takeIf { it.ok }?.text }.getOrNull()
        }
        val cik = firmaCik(symbol, name) { sek(it) }
        val subs = cik?.let { sek(SecBericht.submissionsAdresse(it)) }
        val jb = subs?.let { SecBericht.juengsterJahresbericht(it) }
        if (cik != null && jb != null) {
            val index = sek(SecBericht.verzeichnisAdresse(cik, jb.acc))
            val datei = index?.let { FirmaStandorte.listenDatei(it, jb.form) }
            val dok = if (datei != null) sek(SecBericht.archivAdresse(cik, jb.acc, datei)) else null
            if (dok != null) {
                netz = true
                ex21 = FirmaStandorte.tochterListe(dok, aufloeser).map { Konzern.Tochter(it.name, it.a2) }
                if (ex21.isNotEmpty()) quellen += "SEC"
            }
        }
    }

    // Deutsche Emittenten reichen kein Form 4 ein: Vorstand und Aufsichtsrat aus den Eigengeschaeften bei der BaFin (lokaler Stand)
    if (isin.isNotBlank() && !isin.startsWith("US")) {
        val aus = KonzernQuellen.fuehrungAusBafin(runCatching { bafinLaden(netz = false) }.getOrNull()?.eigengeschaefte.orEmpty(), isin)
        if (aus.isNotEmpty()) {
            geprueft += "BAFIN"
            quellen += "BAFIN"
            secPersonen = secPersonen + aus.filter { p -> secPersonen.none { Konzern.gleichePerson(it.name, p.name) } }
        }
    }
    if (!netz && secPersonen.isEmpty()) return null
    val toechter = Konzern.toechterZusammen(listOf(ex21, gleif, wdToechter), name, mutter)
    return Konzern.Daten(
        abgerufen = System.currentTimeMillis(), land = land, mutter = mutter,
        leitung = app.tryfolio.engine.Runde9a.genauEinCeo(
            Konzern.personenZusammen(app.tryfolio.engine.Runde9a.leitungAbgleich(wdLeitung, secPersonen, ausgeschieden), secPersonen),
        ), toechter = toechter,
        quellen = quellen.toList(), geprueft = geprueft.toList(),
    )
}

// Wertpapierkuerzel boersennotierter Toechter und der Mutter: Katalogwert mit demselben Namen (ohne Rechtsform), sonst das
// Kuerzel der Wikidata-Aussage, soweit der Katalog es kennt. Nur eindeutige Treffer.
fun konzernKuerzel(toechter: List<Konzern.Tochter>, eigenes: String): Map<String, String> {
    val katalog = app.tryfolio.market.Symbols.alle().filter { it.type == app.tryfolio.data.AssetType.STOCK }
    val nachName = katalog.groupBy { Konzern.schluessel(it.name) }.filterKeys { it.isNotEmpty() }
    val aus = HashMap<String, String>()
    for (t in toechter) {
        val treffer = nachName[Konzern.schluessel(t.name)]?.map { it.symbol }?.distinct().orEmpty()
        val k = treffer.singleOrNull() ?: t.kuerzel.takeIf { it.isNotBlank() && katalog.any { c -> c.symbol.equals(it, true) } }
        if (k != null && !k.equals(eigenes, true)) aus[t.name] = k
    }
    return aus
}
