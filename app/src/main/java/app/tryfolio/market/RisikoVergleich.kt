package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Risikofaktoren des juengsten 10-K gegen den des Vorjahres (Item 1A, 0.88): welche Risiken neu hinzukamen und welche entfallen
// sind. Verglichen werden die Ueberschriftsaetze der Risiken (fett am Anfang jedes Risikos, BerichtText.risikoliste) im Wortlaut
// der Firma. Eine umformulierte Ueberschrift zaehlt als dasselbe Risiko, wenn genug Woerter gleich sind. Gibt die Gliederung beider
// Berichte keinen belastbaren Vergleich her (zu wenige Ueberschriften, ein Abschnitt abgeschnitten, kaum Uebereinstimmung), steht
// kein Vergleich da und nichts wird als neu oder gestrichen gemeldet. Quelle: SEC EDGAR, oeffentliche Einreichungen.
object RisikoVergleich {
    const val QUELLE = "U.S. Securities and Exchange Commission (EDGAR)"

    enum class Status { OK, NICHT_VERGLEICHBAR, KEIN_VORJAHR, KEIN_10K, FEHLER, OHNE_KONTAKT }

    // Auswertung je Wert; eingangNeu und eingangAlt sind die Einreichungsdaten (JJJJ-MM-TT) beider Berichte, accNeu der juengste
    // Bericht (ohne Aenderung des Berichts muss nichts neu gelesen werden), abgerufen die letzte Nachfrage bei der SEC (ms)
    @Serializable
    class Ergebnis(
        val status: Int = Status.OK.ordinal,
        val neu: List<String> = emptyList(),
        val gestrichen: List<String> = emptyList(),
        val gleich: Int = 0,
        val eingangNeu: String = "",
        val eingangAlt: String = "",
        val accNeu: String = "",
        val abgerufen: Long = 0L,
    ) {
        val art: Status get() = Status.entries.getOrElse(status) { Status.FEHLER }
    }

    @Serializable
    class Datei(val werte: Map<String, Ergebnis> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    fun lesen(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun schreiben(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // ------------------------------------------------------------ Vergleich der Ueberschriften

    // Woerter ohne Fuellwoerter, Jahreszahlen und Mehrzahl-s, damit „We may be subject to ... in 2025“ und „We may be subject to ... in
    // 2026“ gleich lesen
    private val FUELLER = setOf(
        "the", "and", "our", "for", "from", "that", "with", "this", "these", "those", "may", "might", "could", "would", "will", "can", "its", "their", "have", "has",
        "are", "was", "were", "been", "not", "any", "such", "also", "than", "into", "over", "under", "which", "who", "other", "some", "all", "more", "most", "being",
    )

    internal fun woerter(s: String): Set<String> =
        s.lowercase().replace(Regex("[^a-z ]"), " ").split(' ').filter { it.length > 2 && it !in FUELLER }
            .map { if (it.length > 4 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }.toSet()

    // Aehnlichkeit zweier Ueberschriften (0 bis 1): Dice-Mass der Wortmengen; ist die kuerzere fast ganz in der laengeren enthalten
    // (ab fuenf Woertern), gilt mindestens 0,7
    internal fun aehnlich(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val gemeinsam = a.count { it in b }
        val dice = 2.0 * gemeinsam / (a.size + b.size)
        val kurz = minOf(a.size, b.size)
        val enthalten = if (kurz >= 5 && gemeinsam.toDouble() / kurz >= 0.9) 0.7 else 0.0
        return maxOf(dice, enthalten)
    }

    const val SCHWELLE = 0.45

    class Vergleich(val neu: List<String>, val gestrichen: List<String>, val gleich: Int)

    // Zuordnung eins zu eins, die aehnlichsten Paare zuerst; was keinen Partner hat, ist neu (im neuen Bericht) oder gestrichen
    // (nur im alten). Die Reihenfolge der Listen ist die des jeweiligen Berichts.
    fun vergleichen(neu: List<String>, alt: List<String>): Vergleich {
        val wn = neu.map { woerter(it) }
        val wa = alt.map { woerter(it) }
        val paare = ArrayList<Triple<Int, Int, Double>>()
        for (i in neu.indices) for (j in alt.indices) {
            val w = aehnlich(wn[i], wa[j])
            if (w >= SCHWELLE) paare += Triple(i, j, w)
        }
        paare.sortWith(compareByDescending<Triple<Int, Int, Double>> { it.third }.thenBy { it.first }.thenBy { it.second })
        val neuBelegt = BooleanArray(neu.size)
        val altBelegt = BooleanArray(alt.size)
        var gleich = 0
        for ((i, j, _) in paare) {
            if (neuBelegt[i] || altBelegt[j]) continue
            neuBelegt[i] = true; altBelegt[j] = true; gleich++
        }
        return Vergleich(neu.filterIndexed { i, _ -> !neuBelegt[i] }, alt.filterIndexed { j, _ -> !altBelegt[j] }, gleich)
    }

    // Mindestzahl erkannter Ueberschriften je Bericht, Grenze fuer das Verhaeltnis der Anzahlen und Anteil der zugeordneten
    const val MIN_UEBERSCHRIFTEN = 5
    private const val MAX_VERHAELTNIS = 2.5
    private const val MIN_ANTEIL_GLEICH = 0.4
    const val MAX_LISTE = 40

    // Ergebnis aus den Listen beider Berichte; ohne belastbare Grundlage NICHT_VERGLEICHBAR
    fun auswerten(neu: BerichtText.Risikoliste?, alt: BerichtText.Risikoliste?, eingangNeu: String, eingangAlt: String, acc: String, t: Long): Ergebnis {
        fun nein() = Ergebnis(Status.NICHT_VERGLEICHBAR.ordinal, eingangNeu = eingangNeu, eingangAlt = eingangAlt, accNeu = acc, abgerufen = t)
        if (neu == null || alt == null || !neu.vollstaendig || !alt.vollstaendig) return nein()
        val n = neu.ueberschriften; val a = alt.ueberschriften
        if (n.size < MIN_UEBERSCHRIFTEN || a.size < MIN_UEBERSCHRIFTEN) return nein()
        if (maxOf(n.size, a.size).toDouble() / minOf(n.size, a.size) > MAX_VERHAELTNIS) return nein()
        val v = vergleichen(n, a)
        if (v.gleich < MIN_ANTEIL_GLEICH * minOf(n.size, a.size)) return nein()
        return Ergebnis(
            Status.OK.ordinal, v.neu.take(MAX_LISTE), v.gestrichen.take(MAX_LISTE), v.gleich, eingangNeu, eingangAlt, acc, t,
        )
    }

    // ------------------------------------------------------------ Einreichungen (10-K)

    class Bericht(val acc: String, val eingang: String, val datei: String)

    // 10-K aus Spalten einer Einreichungsliste (nur die Form 10-K, keine Nachtraege), neueste zuerst
    private fun berichteAusSpalten(o: JsonObject): List<Bericht> {
        fun spalte(k: String) = o[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = spalte("form"); val nummern = spalte("accessionNumber"); val tage = spalte("filingDate"); val dateien = spalte("primaryDocument")
        return formen.indices.filter { formen[it] == "10-K" }.mapNotNull { i ->
            val acc = nummern.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val datei = dateien.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Bericht(acc, tage.getOrNull(i).orEmpty(), datei)
        }.sortedByDescending { it.eingang }
    }

    // 10-K der letzten Einreichungen (Antwort von data.sec.gov/submissions)
    fun berichte(subs: String): List<Bericht> = runCatching {
        berichteAusSpalten(json.parseToJsonElement(subs).jsonObject["filings"]!!.jsonObject["recent"]!!.jsonObject)
    }.getOrDefault(emptyList())

    // 10-K einer Datei mit aelteren Einreichungen (die Spalten stehen dort ohne Umschlag)
    fun berichteAeltere(text: String): List<Bericht> = runCatching { berichteAusSpalten(json.parseToJsonElement(text).jsonObject) }.getOrDefault(emptyList())

    // Namen der Dateien mit aelteren Einreichungen, die submissions nennt (neueste zuerst)
    fun aeltereDateien(subs: String): List<String> = runCatching {
        json.parseToJsonElement(subs).jsonObject["filings"]!!.jsonObject["files"]!!.jsonArray
            .mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }.filter { Regex("^[A-Za-z0-9._-]+\\.json$").matches(it) }
    }.getOrDefault(emptyList())

    // Der Bericht des Vorjahres: der naechstaeltere 10-K, wenn er etwa ein Jahr vor dem neuen eingereicht wurde (250 bis 500 Tage);
    // sonst fehlt ein Jahr oder es ist ein anderer Zeitraum und es gibt keinen Vergleich
    fun vorjahr(neu: Bericht, liste: List<Bericht>): Bericht? {
        val tag = runCatching { java.time.LocalDate.parse(neu.eingang).toEpochDay() }.getOrNull() ?: return null
        return liste.filter { it.eingang < neu.eingang }.maxByOrNull { it.eingang }?.takeIf {
            val d = runCatching { java.time.LocalDate.parse(it.eingang).toEpochDay() }.getOrNull() ?: return@takeIf false
            tag - d in 250..500
        }
    }
}

// Netz fuer den Vergleich: Antworttext der SEC (Kennung mit Kontakt gehoert in die Umsetzung) und das Hauptdokument eines 10-K
// (HTML) bis weit hinter den Beginn der Risikofaktoren; null bei Fehler
interface RisikoAbruf {
    suspend fun sec(url: String): String?
    suspend fun bericht(url: String): String?
}

// Abruf und Speicher des Vergleichs. Gelesen wird erst, wenn die Person die Zeile aufklappt; die SEC wird je Wert hoechstens einmal
// pro Woche gefragt, die beiden Berichte nur, wenn ein neuer 10-K vorliegt. Ein Netzfehler wird nicht gespeichert.
class RisikoVergleichAbruf(
    private val abruf: RisikoAbruf,
    private val speicher: FirmenSpeicher,
    private val jetzt: () -> Long,
    private val warte: suspend (Long) -> Unit = { delay(it) },
) {
    companion object {
        const val DATEI = "risiko_vergleich.json"
        const val WOCHE_MS = 7 * 86_400_000L
        const val PAUSE_MS = 1_000L
        private const val MAX_WERTE = 200
    }

    private val sperre = Mutex()
    private var stand: MutableMap<String, RisikoVergleich.Ergebnis>? = null

    private fun werte(): MutableMap<String, RisikoVergleich.Ergebnis> =
        stand ?: (speicher.lesen(DATEI)?.let { RisikoVergleich.lesen(it) }?.werte?.toMutableMap() ?: HashMap()).also { stand = it }

    private fun ablegen(symbol: String, e: RisikoVergleich.Ergebnis): RisikoVergleich.Ergebnis {
        val m = werte()
        m[symbol] = e
        if (m.size > MAX_WERTE) m.entries.sortedBy { it.value.abgerufen }.take(m.size - MAX_WERTE).forEach { m.remove(it.key) }
        runCatching { speicher.schreiben(DATEI, RisikoVergleich.schreiben(RisikoVergleich.Datei(m))) }
        return e
    }

    // Gespeicherter Stand ohne Abruf; null ohne Stand
    suspend fun gespeichert(symbol: String): RisikoVergleich.Ergebnis? = sperre.withLock { werte()[symbol] }

    private fun fehler(alt: RisikoVergleich.Ergebnis?) = alt ?: RisikoVergleich.Ergebnis(RisikoVergleich.Status.FEHLER.ordinal)

    suspend fun laden(symbol: String, cik: String, mitSec: Boolean): RisikoVergleich.Ergebnis = sperre.withLock {
        val alt = werte()[symbol]
        val t = jetzt()
        if (alt != null && alt.art != RisikoVergleich.Status.FEHLER && t - alt.abgerufen < WOCHE_MS) return@withLock alt
        if (!mitSec) return@withLock alt ?: RisikoVergleich.Ergebnis(RisikoVergleich.Status.OHNE_KONTAKT.ordinal)
        val subs = abruf.sec(SecBericht.submissionsAdresse(cik)) ?: return@withLock fehler(alt)
        var liste = RisikoVergleich.berichte(subs)
        val neu = liste.maxByOrNull { it.eingang }
            ?: return@withLock ablegen(symbol, RisikoVergleich.Ergebnis(RisikoVergleich.Status.KEIN_10K.ordinal, abgerufen = t))
        // Derselbe Bericht wie beim letzten Mal: nur die Nachfrage vermerken
        if (alt != null && alt.accNeu == neu.acc && alt.art in setOf(RisikoVergleich.Status.OK, RisikoVergleich.Status.NICHT_VERGLEICHBAR, RisikoVergleich.Status.KEIN_VORJAHR)) {
            return@withLock ablegen(symbol, RisikoVergleich.Ergebnis(alt.status, alt.neu, alt.gestrichen, alt.gleich, alt.eingangNeu, alt.eingangAlt, alt.accNeu, t))
        }
        var vor = RisikoVergleich.vorjahr(neu, liste)
        // Steht der Vorjahresbericht nicht in den letzten Einreichungen (viele Meldungen), hilft die erste Datei mit aelteren
        if (vor == null) {
            val datei = RisikoVergleich.aeltereDateien(subs).firstOrNull()
            if (datei != null) {
                warte(PAUSE_MS)
                val text = abruf.sec("https://data.sec.gov/submissions/$datei") ?: return@withLock fehler(alt)
                liste = liste + RisikoVergleich.berichteAeltere(text)
                vor = RisikoVergleich.vorjahr(neu, liste)
            }
        }
        if (vor == null) return@withLock ablegen(symbol, RisikoVergleich.Ergebnis(RisikoVergleich.Status.KEIN_VORJAHR.ordinal, eingangNeu = neu.eingang, accNeu = neu.acc, abgerufen = t))
        warte(PAUSE_MS)
        val htmlNeu = abruf.bericht(SecBericht.archivAdresse(cik, neu.acc, neu.datei)) ?: return@withLock fehler(alt)
        warte(PAUSE_MS)
        val htmlAlt = abruf.bericht(SecBericht.archivAdresse(cik, vor.acc, vor.datei)) ?: return@withLock fehler(alt)
        val e = runCatching {
            RisikoVergleich.auswerten(BerichtText.risikoliste(htmlNeu), BerichtText.risikoliste(htmlAlt), neu.eingang, vor.eingang, neu.acc, t)
        }.getOrNull() ?: return@withLock fehler(alt)
        ablegen(symbol, e)
    }
}
