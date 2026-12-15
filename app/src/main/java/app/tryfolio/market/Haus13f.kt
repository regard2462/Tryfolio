package app.tryfolio.market

import app.tryfolio.engine.Datenstand13f
import app.tryfolio.engine.HausListe
import java.io.InputStream
import java.time.LocalDate
import app.tryfolio.engine.findAllSparsam

// [0.88] Bestaende grosser Analysehaeuser (Form 13F) fuer den Abgleich Empfehlung gegen eigenes Handeln (HausGegenlauf). Je Haus und Quartal
// wird die Bestandstabelle der Meldung einmal gelesen und nur die Stueckzahl der gesuchten Wertpapiere (CUSIP aus Gesamt13f) abgelegt.
// Jede weitere Aktie kostet dann keinen Abruf mehr. Alle Abrufe gehen an *.sec.gov mit der SEC-Kennung der App (SecInsider.kennung), in
// Abstaenden von mindestens Datenstand13f.MIN_ABSTAND_MS. Bei 403 oder 429 oder ohne Netz endet der Lauf und nichts wird umgangen.
// Die Tabellen grosser Banken sind gross (Morgan Stanley rund 46 000 Zeilen): Sie werden als Strom gelesen und nie ganz im Speicher gehalten.
class Haus13f(
    private val holen: suspend (url: String, max: Int) -> Daten.Abruf,
    private val strom: suspend (url: String, lesen: (InputStream) -> Haus13f.Tabelle) -> Haus13f.Tabelle?,
    private val ablage: Haus13f.Ablage,
    private val takt: Datenstand13f.Takt = Datenstand13f.Takt(),
    private val warten: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val jetzt: () -> Long = { System.currentTimeMillis() },
) {
    // Ablage kleiner Textdateien nach Schluessel (auf dem Geraet eine Datei je Schluessel, im Test eine Map).
    interface Ablage {
        fun lesen(schluessel: String): String?
        fun schreiben(schluessel: String, text: String)
    }

    // Gelesene Tabelle: Zahl aller Zeilen (zur Plausibilitaet), ob das Ende der Datei erreicht wurde und je CUSIP die Summe der Aktien (SH,
    // ohne Optionen). satz: Zahl der gesuchten CUSIP beim Lesen.
    class Tabelle(val zeilen: Int, val vollstaendig: Boolean, val positionen: Map<String, Double>, val satz: Int = 0)

    // Ein Quartal eines Hauses
    class Quartal(val stichtag: String, val zeilen: Int, val positionen: Map<String, Double>)

    enum class Lage { OK, KEIN_NETZ, GESPERRT, FEHLER }

    @Volatile var lage = Lage.OK
        private set

    @Volatile var abrufe = 0
        private set

    // Zahl der neu gelesenen Tabellen seit dem Anlegen (Obergrenze je Aufruf der Wertpapierseite)
    @Volatile var neuGeholt = 0
        private set

    // Die groesste Tabelle, die gelesen wird (Bytes laut Verzeichnis der Meldung). Groesser wird uebersprungen.
    var maxBytes = 45_000_000L

    private suspend fun text(url: String, max: Int): String? {
        takt.naechster(jetzt()).let { if (it > 0) warten(it) }
        abrufe++
        val a = runCatching { holen(url, max) }.getOrNull() ?: Daten.Abruf(0, null)
        when {
            a.code == 403 || a.code == 429 -> lage = Lage.GESPERRT
            a.code == 0 -> lage = Lage.KEIN_NETZ
            a.code !in 200..299 -> if (lage == Lage.OK) lage = Lage.FEHLER
        }
        return if (a.code in 200..299) a.text else null
    }

    // Meldungen (13F-HR) eines Melders: aus der Ablage, solange das faellige Quartal schon drin steht oder heute schon geprueft wurde.
    suspend fun meldungen(cik: String): List<Edgar13f.Meldung>? {
        val schluessel = "meldungen-" + cik.trimStart('0')
        val heute = LocalDate.ofEpochDay(Math.floorDiv(jetzt(), 86_400_000L))
        val alt = ablage.lesen(schluessel)?.let { lesenMeldungen(it) }
        val faellig = Datenstand13f.faelligerStichtag(jetzt())
        if (alt != null) {
            val neuester = alt.second.firstOrNull()?.stichtag
            if (alt.first == heute.toString() || (neuester != null && !Datenstand13f.veraltet(neuester, faellig))) return alt.second
        }
        val subs = text(Investoren.secAdresse(cik), 4_000_000) ?: return alt?.second.takeIf { lage != Lage.GESPERRT }
        val liste = Edgar13f.meldungen(subs)
        if (liste.isEmpty()) return alt?.second
        ablage.schreiben(schluessel, "geprueft=$heute\n" + liste.take(8).joinToString("") { "${it.stichtag}\t${it.accession}\t${it.eingang}\n" })
        return liste
    }

    private fun lesenMeldungen(t: String): Pair<String, List<Edgar13f.Meldung>>? {
        val z = t.lines().filter { it.isNotBlank() }
        val tag = z.firstOrNull()?.takeIf { it.startsWith("geprueft=") }?.removePrefix("geprueft=") ?: return null
        val liste = z.drop(1).mapNotNull { l -> l.split('\t').takeIf { it.size == 3 }?.let { Edgar13f.Meldung(it[1], it[0], it[2]) } }
        return tag to liste.sortedWith(compareByDescending<Edgar13f.Meldung> { it.stichtag }.thenByDescending { it.eingang })
    }

    // Quartale eines Hauses fuer die Stichtage (Quartalsenden). Fehlt eine Meldung zu einem Stichtag, fehlt das Quartal. Abrufe fuer hoechstens
    // maxNeu noch nicht abgelegte Tabellen. Null, wenn die Meldungen nicht erreichbar waren.
    suspend fun quartale(haus: HausListe.Haus, stichtage: Set<String>, gesuchte: Set<String>, maxNeu: Int = 3): List<Quartal>? {
        lage = Lage.OK
        val liste = meldungen(haus.cik) ?: return null
        // je Stichtag die juengste Meldung
        val je = liste.groupBy { it.stichtag }.mapValues { (_, l) -> l.maxByOrNull { it.eingang }!! }
        val aus = ArrayList<Quartal>()
        var neu = 0
        for (s in stichtage.sortedDescending()) {
            val m = je[s] ?: continue
            val schluessel = "q-" + haus.cik.trimStart('0') + "-" + m.accession
            val fertig = ablage.lesen(schluessel)?.let { lesenQuartal(it, s) }
            if (fertig != null && fertig.second == gesuchte.size) { aus += fertig.first; continue }
            if (neu >= maxNeu || lage == Lage.GESPERRT || lage == Lage.KEIN_NETZ) continue
            neu++
            neuGeholt++
            val t = tabelle(haus.cik, m, gesuchte) ?: continue
            if (!t.vollstaendig) continue
            ablage.schreiben(schluessel, schreibenQuartal(s, t, gesuchte.size))
            aus += Quartal(s, t.zeilen, t.positionen)
        }
        return aus.sortedBy { it.stichtag }
    }

    private suspend fun tabelle(cik: String, m: Edgar13f.Meldung, gesuchte: Set<String>): Tabelle? {
        val index = text(SecInsider.verzeichnisAdresse(cik, m.accession), 1_000_000) ?: return null
        val datei = Edgar13f.tabellenDatei(index) ?: return null
        val groesse = Regex("\"name\"\\s*:\\s*\"" + Regex.escape(datei) + "\"[^}]*?\"size\"\\s*:\\s*\"?(\\d+)\"?").find(index)?.groupValues?.get(1)?.toLongOrNull()
        if (groesse != null && groesse > maxBytes) return null
        takt.naechster(jetzt()).let { if (it > 0) warten(it) }
        abrufe++
        val t = runCatching { strom(SecInsider.archivAdresse(cik, m.accession, datei)) { ein -> lesen(ein, gesuchte) } }.getOrNull()
        if (t == null && lage == Lage.OK) lage = Lage.FEHLER
        return t
    }

    private fun schreibenQuartal(stichtag: String, t: Tabelle, satz: Int): String =
        "stichtag=$stichtag\nzeilen=${t.zeilen}\nsatz=$satz\n" + t.positionen.entries.joinToString("") { "${it.key}\t${it.value.toLong()}\n" }

    private fun lesenQuartal(text: String, stichtag: String): Pair<Quartal, Int>? {
        var st = ""; var zeilen = -1; var satz = -1
        val pos = HashMap<String, Double>()
        for (z in text.lineSequence()) {
            when {
                z.startsWith("stichtag=") -> st = z.removePrefix("stichtag=")
                z.startsWith("zeilen=") -> zeilen = z.removePrefix("zeilen=").toIntOrNull() ?: -1
                z.startsWith("satz=") -> satz = z.removePrefix("satz=").toIntOrNull() ?: -1
                z.contains('\t') -> { val p = z.split('\t'); p.getOrNull(1)?.toDoubleOrNull()?.let { pos[p[0]] = it } }
            }
        }
        if (st != stichtag || zeilen < 0 || satz < 0) return null
        return Quartal(st, zeilen, pos) to satz
    }

    companion object {
        // CUSIP eines Wertpapiers aus der Zuordnung CUSIP zu Kuerzel (Gesamt13f.cusip). Aktienklassen heissen dort BRK-B, in der App BRK.B oder BRK/B.
        fun cusips(zuordnung: Map<String, String>, symbol: String): Set<String> {
            val s = symbol.trim()
            if (s.isEmpty()) return emptySet()
            val klasse = s.replace(Regex("^([A-Z0-9]+)[./]([A-KM-Z])$"), "$1-$2")
            return zuordnung.filterValues { it == s || it == klasse }.keys
        }

        private val BLOCK = Regex("<(?:\\w+:)?infoTable>(.*?)</(?:\\w+:)?infoTable>", RegexOption.DOT_MATCHES_ALL)
        private val ENDE = Regex("</(?:\\w+:)?informationTable>\\s*$")

        private fun feld(x: String, tag: String): String =
            Regex("<(?:\\w+:)?$tag>\\s*(?:<!\\[CDATA\\[)?\\s*([^<]*?)\\s*(?:\\]\\]>)?\\s*</(?:\\w+:)?$tag>").find(x)?.groupValues?.get(1)?.trim().orEmpty()

        // Liest die Bestandstabelle (infotable.xml) als Strom: je Block <infoTable> die CUSIP, bei Aktien (SH, ohne Put und Call) die Stueckzahl.
        // Nur die gesuchten CUSIP werden gezaehlt, alle Bloecke fuer die Zahl der Zeilen. vollstaendig: das Ende der Datei wurde erreicht.
        fun lesen(ein: InputStream, gesuchte: Set<String>): Tabelle {
            val r = ein.bufferedReader(Charsets.UTF_8)
            val puffer = StringBuilder()
            val chunk = CharArray(64 * 1024)
            val aus = HashMap<String, Double>()
            var zeilen = 0
            var schwanz = ""
            while (true) {
                val n = r.read(chunk)
                if (n < 0) break
                puffer.appendRange(chunk, 0, n)
                var letzte = 0
                for (m in BLOCK.findAllSparsam(puffer)) {
                    zeilen++
                    letzte = m.range.last + 1
                    val z = m.groupValues[1]
                    val cusip = feld(z, "cusip").uppercase()
                    if (cusip !in gesuchte) continue
                    if (feld(z, "putCall").isNotEmpty()) continue
                    val art = feld(z, "sshPrnamtType")
                    if (art.isNotEmpty() && !art.equals("SH", true)) continue
                    val stueck = feld(z, "sshPrnamt").toDoubleOrNull() ?: continue
                    aus[cusip] = (aus[cusip] ?: 0.0) + stueck
                }
                if (letzte > 0) puffer.deleteRange(0, letzte)
                // Kopf und Fuss ohne Bloecke bleiben nicht liegen
                if (puffer.length > 2_000_000) puffer.deleteRange(0, puffer.length - 200_000)
                schwanz = (schwanz + String(chunk, 0, n)).takeLast(400)
            }
            return Tabelle(zeilen, ENDE.containsMatchIn(schwanz) && zeilen > 0, aus, gesuchte.size)
        }
    }
}
