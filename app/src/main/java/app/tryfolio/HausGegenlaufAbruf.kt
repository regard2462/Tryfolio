package app.tryfolio

import app.tryfolio.engine.HausGegenlauf
import app.tryfolio.engine.HausListe
import app.tryfolio.engine.PortfolioTools
import app.tryfolio.market.Gesamt13f
import app.tryfolio.market.Haus13f
import kotlinx.coroutines.async
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// [0.88] Analysehaeuser gegen den eigenen Bestand: Urteile der Haeuser (Yahoo), Bestaende zuerst aus den Halterlisten (Yahoo, Gesamtbild der
// 13F), sonst aus der 13F-Meldung des Hauses bei der SEC (Haus13f, je Haus und Quartal einmal gelesen und abgelegt). Die Rechnung steht in
// HausGegenlauf. Ergebnis zwoelf Stunden gemerkt, nach einem unvollstaendigen Lauf nur eine.
private val gegenlaufSpeicher = ConcurrentHashMap<String, Pair<Long, List<HausGegenlauf.Fall>>>()

// Mehr als so viele neue Tabellen lesen die Wertpapierseite und das Analystenblatt je Aufruf nicht (die Tabellen grosser Banken sind gross).
private const val MAX_NEUE_TABELLEN = 4

// Schon berechnete Faelle ohne neuen Abruf; leer, solange keine da sind.
fun hausGegenlaufGemerkt(symbol: String): List<HausGegenlauf.Fall> = gegenlaufSpeicher[symbol]?.second.orEmpty()

private fun endeMs(stichtag: String): Long = (runCatching { LocalDate.parse(stichtag).toEpochDay() }.getOrDefault(0L) + 1) * 86_400_000L - 1

suspend fun AppState.hausGegenlauf(symbol: String, land: String?): List<HausGegenlauf.Fall> {
    val jetzt = System.currentTimeMillis()
    gegenlaufSpeicher[symbol]?.takeIf { jetzt - it.first < 12 * 3_600_000L }?.let { return it.second }
    // Nur der Urteilsverlauf wird abgewartet, nicht die Trefferbilanz der Analystenseite (Kurse, Vergleichsindex, Rechnung): sie war der Grund,
    // dass der Punkt erst nach 45 bis 60 s kam. Derselbe Verlauf (ein Abruf je Aktie) speist spaeter die Analystenseite.
    val (quelle, verlauf) = runCatching { analystenVerlauf(symbol) }.getOrNull() ?: return emptyList()
    val urteile = verlauf.urteile
    val haltungen = HausGegenlauf.haltungen(urteile, jetzt)
    if (haltungen.isEmpty()) { gegenlaufSpeicher[symbol] = jetzt to emptyList(); return emptyList() }

    val bestaende = ArrayList<HausGegenlauf.Bestand>()
    // Halterliste von Yahoo und Tageskurse der Notierung gleichzeitig holen (beide hat die Seite ohnehin im Speicher oder braucht sie)
    val (halterDaten, kurse) = kotlinx.coroutines.coroutineScope {
        val h = async { runCatching { halterFor(symbol) }.getOrNull() }
        val k = async { runCatching { dailyCloses(quelle) }.getOrDefault(emptyList()) }
        h.await() to k.await()
    }
    // Halterliste von Yahoo: Aenderung gegenueber dem Vorquartal liegt bei
    halterDaten?.halter.orEmpty().forEach { e ->
        HausGegenlauf.ausHalter(e.name, e.stichtag, e.stueck, e.wert, e.aenderung, HausGegenlauf.Quelle.YAHOO)?.let { bestaende += it }
    }
    // Gesamtbild der 13F: die fuenf groessten Halter mit Aenderung
    val g = Gesamt13f.aktuell
    val stichtagG = runCatching { LocalDate.parse(g?.stichtag.orEmpty()).toEpochDay() * 86_400_000L }.getOrDefault(0L)
    Gesamt13f.fuer(g, symbol)?.top.orEmpty().forEach { h ->
        HausGegenlauf.ausHalter(h.name, stichtagG, h.stueck, h.wert, h.aenderung, HausGegenlauf.Quelle.GESAMT13F)?.let { bestaende += it }
    }

    // Die 13F der Haeuser bei der SEC: nur fuer Haeuser mit Eintrag in der Liste und nur bei US-Wertpapieren in Dollar
    var luecke = false
    val cusips = Haus13f.cusips(g?.cusip.orEmpty(), symbol)
    val usd = quotes.value[quelle]?.nativeCurrency == "USD" || quotes.value[symbol]?.nativeCurrency == "USD"
    val abrufer = if (cusips.isNotEmpty() && usd) haus13fAbrufer() else null
    if (abrufer != null) {
        val kurs = { stichtag: String -> PortfolioTools.closeAt(kurse, endeMs(stichtag)) ?: 0.0 }
        val heute = LocalDate.ofEpochDay(Math.floorDiv(jetzt, 86_400_000L))
        val jeHaus = haltungen.mapNotNull { h -> HausListe.finde(h.haus)?.let { it to h } }.groupBy({ it.first }, { it.second })
        for ((haus, hl) in jeHaus) {
            val stichtage = hl.flatMap { it.einstufungen }.flatMap { u ->
                val q = HausGegenlauf.quartalsende(u.zeit)
                listOf(HausGegenlauf.quartalsende(q.minusMonths(3)), q, HausGegenlauf.folgendes(q))
            }.filter { it <= heute }.map { it.toString() }.toSet()
            val rest = MAX_NEUE_TABELLEN - abrufer.neuGeholt
            val quartale = abrufer.quartale(haus, stichtage, cusips, maxNeu = rest.coerceAtLeast(0))
            if (quartale == null || quartale.size < stichtage.size) luecke = true
            if (quartale != null) {
                val summen = quartale.map { q -> HausGegenlauf.QuartalSumme(q.stichtag, q.zeilen, cusips.sumOf { q.positionen[it] ?: 0.0 }) }
                val aenderungen = HausGegenlauf.aenderungen(summen, kurs)
                if (aenderungen.isNotEmpty()) bestaende += HausGegenlauf.Bestand(haus.name, aenderungen)
            }
            if (abrufer.lage == Haus13f.Lage.GESPERRT || abrufer.lage == Haus13f.Lage.KEIN_NETZ) { luecke = true; break }
        }
    }
    val splits = runCatching { market.splits(symbol) }.getOrNull().orEmpty().map { it.t }
    val faelle = HausGegenlauf.faelle(urteile, bestaende, jetzt, splits)
    // Nach einem Lauf mit Luecken (Meldung fehlt, Obergrenze, Sperre) gilt das Ergebnis nur eine Stunde
    gegenlaufSpeicher[symbol] = (if (luecke) jetzt - 11 * 3_600_000L else jetzt) to faelle
    return faelle
}
