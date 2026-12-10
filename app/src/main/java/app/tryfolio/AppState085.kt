package app.tryfolio

import app.tryfolio.data.AssetType
import app.tryfolio.data.DepotVerwaltung085
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.DepotDurchschau085
import app.tryfolio.engine.EtfAnbieterBestand
import app.tryfolio.engine.EtfZwillinge
import app.tryfolio.engine.NportBestand
import app.tryfolio.engine.SpeicherVerwaltung085
import app.tryfolio.i18n.Ausbau085Texte
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.Plattform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.time.LocalDate

// Erweiterungen auf AppState fuer die 0.85-Ausbaufunktionen (eigene Datei zur sauberen Trennung).

fun AppState.grosserAbrufErlaubt(): Boolean =
    !settingsFlow.value.nurWlan || Plattform.istWlan()

// Laedt fuer alle ETFs im Depot (oder im uebergebenen Bestand) die vollstaendigen Bestaende
// (direkt beim Anbieter iShares/SPDR/Invesco/Amundi oder ueber den US-Zwilling bzw. N-PORT)
// und berechnet die echte Gesamt-Durchschau ueber ETFs und Einzelaktien hinweg.
suspend fun AppState.depotDurchschau085(
    positionen: List<ValuedPosition> = valuation.value.positions,
): DepotDurchschau085.Ergebnis = depotDurchschauMehrere085(listOf(positionen)).first()

// Mehrere Fassungen des Depots (etwa vor und nach einer Order) mit denselben geladenen ETF-Bestaenden: die Bestandslisten
// werden einmal fuer alle ETFs aller Fassungen geholt, gerechnet wird je Fassung.
suspend fun AppState.depotDurchschauMehrere085(
    varianten: List<List<ValuedPosition>>,
): List<DepotDurchschau085.Ergebnis> = withContext(Dispatchers.Default) {
    val positionen = if (varianten.size == 1) varianten[0] else varianten.flatten().distinctBy { it.position.key }
    val katalog = withContext(Dispatchers.IO) { runCatching { Catalog.get() }.getOrNull() }
    val stammNachSymbol = HashMap<String, DepotDurchschau085.Stamm>()
    val stammNachIsin = HashMap<String, DepotDurchschau085.Stamm>()
    val firmen = companies.value
    katalog?.aktien?.forEach { a ->
        val isin = isinFor(a.s).ifBlank { firmen[a.s]?.isin.orEmpty() }
        val st = DepotDurchschau085.Stamm(
            symbol = a.s,
            name = a.n,
            isin = isin,
            land = a.c,
            branche = a.i,
        )
        stammNachSymbol[a.s] = st
        isin.takeIf { EtfAnbieterBestand.istIsin(it) }?.let { stammNachIsin[it.uppercase()] = st }
    }
    katalog?.etfs?.forEach { e ->
        val st = DepotDurchschau085.Stamm(symbol = e.s, name = e.n, isin = e.isin)
        stammNachSymbol.putIfAbsent(e.s, st)
    }

    val etfs = positionen.filter { it.position.derivative == null && it.value > 0.0 && Symbols.typeOf(it.position.symbol) == AssetType.ETF }
    val erlaubterAbruf = grosserAbrufErlaubt()
    val etfBestaende = HashMap<String, List<NportBestand.Position>>()

    if (erlaubterAbruf && etfs.isNotEmpty()) {
        val geladen = coroutineScope {
            etfs.map { vp ->
                async(Dispatchers.IO) {
                    val sym = vp.position.symbol
                    val katEtf = katalog?.etfs?.firstOrNull { it.s == sym }
                    val isin = katEtf?.isin?.ifBlank { null } ?: firmen[sym]?.isin.orEmpty()
                    val name = katEtf?.n ?: vp.position.name
                    val katAnbieter = katEtf?.a.orEmpty()
                    val liste = try {
                        if (NportBestand.usKuerzel(sym)) {
                            market.nportBestand(sym, name)?.positionen
                        } else {
                            val vomAnbieter = if (EtfAnbieterBestand.istIsin(isin)) {
                                market.etfAnbieterBestand(isin, name, katAnbieter)?.positionen
                            } else null
                            vomAnbieter ?: EtfZwillinge.finde(isin, sym)?.let { z ->
                                market.nportBestand(z.ticker, "")?.positionen
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    sym to liste.orEmpty()
                }
            }.awaitAll()
        }
        for ((sym, pos) in geladen) {
            if (pos.isNotEmpty()) etfBestaende[sym] = pos
        }
    }

    val laenderPaar = runCatching { etfLaender(positionen) }.getOrNull()
    // Direktpositionen und ETF-Bestandteile sollen denselben Schluessel bekommen: die ISIN der Direktpositionen aus den Stammdaten
    // der App (nicht nur aus geoeffneten Firmen), die Bestandteile ohne bekannte ISIN ueber ihren Namen im Katalog (ohne Netzabruf)
    val isinNachSymbol = HashMap<String, String>()
    for (vp in positionen) {
        if (vp.position.derivative != null) continue
        val sym = vp.position.symbol
        isinFor(sym).takeIf { EtfAnbieterBestand.istIsin(it) }?.let { isinNachSymbol[sym] = it.uppercase() }
    }
    val namenNachSymbol = if (katalog == null || etfBestaende.isEmpty()) emptyMap() else {
        val namen = etfBestaende.values.flatMap { l -> l.map { it.name } }
        namenZuSymbolen(namen, katalog.aktien)
    }
    varianten.map { fassung ->
        DepotDurchschau085.berechnen(
            positionen = fassung,
            etfBestaende = etfBestaende,
            stammNachSymbol = stammNachSymbol,
            stammNachIsin = stammNachIsin,
            etfLaender = laenderPaar?.first.orEmpty(),
            namenNachSymbol = namenNachSymbol,
            isinNachSymbol = isinNachSymbol,
        )
    }
}

suspend fun AppState.speicherStand085(): List<SpeicherVerwaltung085.Stand> =
    withContext(Dispatchers.IO) { SpeicherVerwaltung085.messen(store.ordner) }

suspend fun AppState.speicherLeeren085(kategorie: SpeicherVerwaltung085.Kategorie? = null): Long =
    withContext(Dispatchers.IO) { SpeicherVerwaltung085.leeren(store.ordner, kategorie).also { app.tryfolio.market.Kursspur.neuLaden() } }

suspend fun AppState.depotAnlegen085(name: String, startgeld: Double): DepotVerwaltung085.Eintrag? {
    if (store.gesperrt.value) { showToast(Ausbau085Texte.t("depot.gesperrt")); return null }
    val neu = store.depotAnlegen(name, startgeld, wechseln = true)
    if (neu == null) { showToast(Ausbau085Texte.t("depot.fehler")); return null }
    depotGewechselt()
    showToast(Ausbau085Texte.t("depot.angelegt", neu.name))
    return neu
}

suspend fun AppState.depotWechseln085(id: String): Boolean {
    if (store.gesperrt.value) { showToast(Ausbau085Texte.t("depot.gesperrt")); return false }
    val name = store.depotVerzeichnis.value.eintraege.firstOrNull { it.id == id }?.name ?: return false
    val ok = store.depotWechseln(id)
    if (ok) {
        depotGewechselt()
        showToast(Ausbau085Texte.t("depot.gewechselt", name))
    } else showToast(Ausbau085Texte.t("depot.fehler"))
    return ok
}

suspend fun AppState.depotUmbenennen085(id: String, neuerName: String): Boolean =
    store.depotUmbenennen(id, neuerName)

suspend fun AppState.depotLoeschen085(id: String): Boolean {
    if (store.gesperrt.value) { showToast(Ausbau085Texte.t("depot.gesperrt")); return false }
    val warAktiv = store.depotVerzeichnis.value.aktiv == id
    val ok = store.depotLoeschen(id)
    if (ok) {
        if (warAktiv) depotGewechselt()
        showToast(Ausbau085Texte.t("depot.geloescht"))
    } else showToast(Ausbau085Texte.t("depot.fehler"))
    return ok
}
