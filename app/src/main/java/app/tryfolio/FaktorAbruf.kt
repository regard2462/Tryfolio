package app.tryfolio

import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.Faktornoten
import app.tryfolio.market.Catalog
import app.tryfolio.market.ohneAbbruch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

// Faktornoten und Dividendennoten einer Aktie (Faktornoten.kt): Laden der Vergleichswerte. Als Vergleich dient der ganze Katalog
// (Sammelabruf wie im Aktienfinder, 30 Minuten gemerkt). Fuer die Branche der Aktie kommen dazu die Profile, Jahresabschluesse und
// Dividendenreihen von bis zu FAKTOR_VERGLEICHER Werten, mit den gewohnten gedrosselten Abrufen (Profil und Abschluesse stehen danach
// auf dem Geraet). Alles ausser dem Sammelabruf laeuft im Hintergrund; die Seite zeigt nach jeder Stufe, was schon gerechnet ist.

internal const val FAKTOR_VERGLEICHER = 24

// So viele Dividendenzahler mit Verlauf braucht die Gruppe der Dividendennoten (Faktornoten.MIN_GRUPPE) mit Reserve fuer Werte
// ohne zwei volle Zahlungsjahre
internal const val FAKTOR_MIN_ZAHLER = 16

internal object FaktorSpeicher {
    private const val GUELTIG_MS = 30 * 60_000L
    private const val DIVIDENDE_MS = 12 * 3_600_000L
    @Volatile var zeit = 0L
    @Volatile var universum: List<Aktienfinder.Daten> = emptyList()
    val dividenden = ConcurrentHashMap<String, Pair<Long, Faktornoten.Statistik?>>()
    val stand = ConcurrentHashMap<String, Pair<Long, FaktorStand>>()

    fun frisch(jetzt: Long): Boolean = universum.isNotEmpty() && jetzt - zeit < GUELTIG_MS

    fun dividendeFrisch(symbol: String, jetzt: Long): Boolean = dividenden[symbol]?.let { jetzt - it.first < DIVIDENDE_MS } == true

    fun standFrisch(symbol: String, jetzt: Long): FaktorStand? = stand[symbol]?.takeIf { jetzt - it.first < GUELTIG_MS && it.second.fertig }?.second
}

// ziel: die Daten der Aktie mit allem, was geladen ist; gesamt: die Noten; vergleich: Zahl der Werte der Liste; fertig: alle Stufen geladen.
// stufe: 1 Katalog geladen, 2 Branche geladen (die Dividendenverlaeufe fehlen noch), 3 fertig.
internal class FaktorStand(val ziel: Aktienfinder.Daten, val gesamt: Faktornoten.Gesamt, val vergleich: Int, val fertig: Boolean, val stufe: Int = if (fertig) 3 else 1)

// Noten der Aktie ziel gegen die Liste. stat: Dividendenstatistik je Wert (nur fuer die geladenen).
internal fun faktorRechnen(ziel: Aktienfinder.Daten, liste: List<Aktienfinder.Daten>, stat: Map<String, Faktornoten.Statistik?>): Faktornoten.Gesamt {
    fun z(d: Aktienfinder.Daten) = Faktornoten.zeile(d, d.faktorWerte + stat[d.symbol]?.werte().orEmpty())
    val zeilen = liste.filter { it.symbol != ziel.symbol }.map { z(it) } + z(ziel)
    return Faktornoten.alle(z(ziel), zeilen)
}

// Peers der Aktie: Werte derselben Branche des Katalogs, groesste zuerst; sind es weniger als zwoelf, kommen Werte desselben Sektors dazu.
internal fun faktorVergleicher(ziel: Aktienfinder.Daten, liste: List<Aktienfinder.Daten>, hoechstens: Int = FAKTOR_VERGLEICHER): List<Aktienfinder.Daten> {
    val andere = liste.filter { it.symbol != ziel.symbol }
    val branche = if (ziel.branche.isBlank()) emptyList() else andere.filter { it.branche == ziel.branche }
    val sektor = Faktornoten.sektorVon(ziel.branche, ziel.sektor)
    val erg = if (branche.size >= 12 || sektor.isBlank()) branche
    else branche + andere.filter { it.branche != ziel.branche && Faktornoten.sektorVon(it.branche, it.sektor) == sektor }
    return erg.sortedByDescending { it.boersenwert ?: 0.0 }.take(hoechstens)
}

// Holt Vergleichswerte und rechnet die Noten. zwischen meldet nach jeder Stufe den Stand (fertig = false), fortschritt 0 bis 1.
// null, wenn zur Aktie keine Kennzahlen kommen.
internal suspend fun AppState.faktorNotenHolen(symbol: String, name: String, fortschritt: (Float) -> Unit, zwischen: (FaktorStand) -> Unit): FaktorStand? {
    val jetzt0 = System.currentTimeMillis()
    FaktorSpeicher.standFrisch(symbol, jetzt0)?.let { return it }
    val katalog = Catalog.loaded()
    val stock = katalog?.aktien?.firstOrNull { it.s == symbol } ?: Catalog.Stock(symbol, name)

    // Stufe 1: der Katalog als Vergleich, Momentum, Bewertung nach Kurszahlen
    var basis = FaktorSpeicher.universum.takeIf { FaktorSpeicher.frisch(jetzt0) }
    if (basis == null && katalog != null) {
        basis = try {
            aktienfinderLaden("ALLE", finderAktienIm("ALLE", katalog), speichern = false) { fortschritt(it * 0.5f) }
        } catch (e: FinderOhneAntwort) { e.daten } catch (e: CancellationException) { throw e }
        if (basis.isNotEmpty()) { FaktorSpeicher.universum = basis; FaktorSpeicher.zeit = System.currentTimeMillis() }
    }
    val roh = basis.orEmpty()
    val ziel = ohneAbbruch { finderEinzel(stock, mitBewertung = false) }.getOrNull() ?: return null
    fortschritt(0.55f)
    var liste = withContext(Dispatchers.Default) { aktienfinderAuffrischen(roh.filter { it.symbol != symbol }, speichern = false) + ziel }
    val statistik = HashMap<String, Faktornoten.Statistik?>()
    suspend fun berechne(fertig: Boolean, stufe: Int = if (fertig) 3 else 1): FaktorStand {
        val zd = liste.first { it.symbol == symbol }
        val g = withContext(Dispatchers.Default) { faktorRechnen(zd, liste, statistik) }
        return FaktorStand(zd, g, liste.size, fertig, stufe)
    }
    zwischen(berechne(false))

    // Stufe 2: Profile und Jahresabschluesse der Vergleichswerte aus der Branche
    val vergleicher = faktorVergleicher(ziel, liste)
    val ohneProfil = vergleicher.filter { !it.mitDetails }.map { it.symbol }
    if (ohneProfil.isNotEmpty()) aktienfinderDetails(ohneProfil, emptyMap()) { fortschritt(0.55f + 0.25f * it) }
    val ohneAbschluss = vergleicher.filter { Aktienfinder.mitBilanz(it.branche) && !FinderBilanzSpeicher.vorhanden(it.symbol) }.map { it.symbol }
    if (ohneAbschluss.isNotEmpty()) finderBilanzHolen(ohneAbschluss) { }
    fortschritt(0.85f)
    liste = withContext(Dispatchers.Default) { aktienfinderAuffrischen(liste, speichern = false) }
    zwischen(berechne(false, 2))

    // Stufe 3: Dividendenreihen von Aktie und zahlenden Vergleichswerten. Zahlen in der Branche zu wenige Werte (die Noten brauchen
    // MIN_GRUPPE Werte mit Dividendenverlauf), kommen die groessten Zahler des Sektors und dann des ganzen Katalogs dazu.
    val branchenZahler = (listOf(symbol) + vergleicher.filter { (it.dividende ?: 0.0) > 0.0 }.map { it.symbol }).distinct()
    val zielSektor = Faktornoten.sektorVon(ziel.branche, ziel.sektor)
    val mehrZahler = if (branchenZahler.size >= FAKTOR_MIN_ZAHLER) emptyList() else liste
        .filter { it.symbol != symbol && it.symbol !in branchenZahler && (it.dividende ?: 0.0) > 0.0 }
        .sortedWith(compareByDescending<Aktienfinder.Daten> { zielSektor.isNotBlank() && Faktornoten.sektorVon(it.branche, it.sektor) == zielSektor }
            .thenByDescending { it.boersenwert ?: 0.0 })
        .take(FAKTOR_MIN_ZAHLER - branchenZahler.size).map { it.symbol }
    val zahler = branchenZahler + mehrZahler
    if ((liste.first { it.symbol == symbol }.dividende ?: 0.0) > 0.0) {
        val jetzt = System.currentTimeMillis()
        val platz = Semaphore(3)
        coroutineScope {
            zahler.filter { !FaktorSpeicher.dividendeFrisch(it, jetzt) }.map { s ->
                async {
                    platz.withPermit {
                        val z = ohneAbbruch { faktorZahlungen(s) }.getOrNull()
                        if (z != null) FaktorSpeicher.dividenden[s] = jetzt to Faktornoten.statistik(z, jetzt)
                    }
                }
            }.awaitAll()
        }
    }
    zahler.forEach { s -> FaktorSpeicher.dividenden[s]?.let { statistik[s] = it.second } }
    val ende = berechne(true)
    FaktorSpeicher.stand[symbol] = System.currentTimeMillis() to ende
    fortschritt(1f)
    return ende
}
