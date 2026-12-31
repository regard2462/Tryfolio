package app.tryfolio.market

import app.tryfolio.engine.Datenstand13f
import app.tryfolio.engine.HausListe
import java.io.InputStream
import java.time.LocalDate
import app.tryfolio.engine.findAllSparingly

// [0.88] Holdings of large research houses (Form 13F) for comparing recommendation against own trading (HausGegenlauf). Per house and quarter
// the holdings table of the filing is read once and only the share count of the wanted securities (CUSIP from Gesamt13f) is stored.
// Every further stock then costs no fetch anymore. All fetches go to *.sec.gov with the app's SEC identifier (SecInsider.kennung), at
// intervals of at least Datenstand13f.MIN_ABSTAND_MS. With 403 or 429 or without network the run ends and nothing is circumvented.
// The tables of large banks are big (Morgan Stanley about 46 000 rows): they are read as a stream and never kept in memory entirely.
class Haus13f(
    private val holen: suspend (url: String, max: Int) -> Daten.Abruf,
    private val strom: suspend (url: String, lesen: (InputStream) -> Haus13f.Tabelle) -> Haus13f.Tabelle?,
    private val ablage: Haus13f.Ablage,
    private val takt: Datenstand13f.Takt = Datenstand13f.Takt(),
    private val warten: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val jetzt: () -> Long = { System.currentTimeMillis() },
) {
    // Storage of small text files by key (on the device one file per key, in the test a map).
    interface Ablage {
        fun readFrom(schluessel: String): String?
        fun writeOut(schluessel: String, text: String)
    }

    // Table read: number of all rows (for plausibility), whether the end of the file was reached and per CUSIP the sum of the shares (SH,
    // without options). satz: number of wanted CUSIPs at reading.
    class Tabelle(val zeilen: Int, val vollstaendig: Boolean, val positionen: Map<String, Double>, val satz: Int = 0)

    // One quarter of a house
    class Quartal(val stichtag: String, val zeilen: Int, val positionen: Map<String, Double>)

    enum class Lage { OK, KEIN_NETZ, GESPERRT, FEHLER }

    @Volatile var lage = Lage.OK
        private set

    @Volatile var abrufe = 0
        private set

    // Number of newly read tables since creation (upper limit per call of the security page)
    @Volatile var neuGeholt = 0
        private set

    // The largest table that is read (bytes according to the filing's directory). Larger ones are skipped.
    var maxBytes = 45_000_000L

    private suspend fun text(url: String, max: Int): String? {
        takt.nextOne(jetzt()).let { if (it > 0) warten(it) }
        abrufe++
        val a = runCatching { holen(url, max) }.getOrNull() ?: Daten.Abruf(0, null)
        when {
            a.code == 403 || a.code == 429 -> lage = Lage.GESPERRT
            a.code == 0 -> lage = Lage.KEIN_NETZ
            a.code !in 200..299 -> if (lage == Lage.OK) lage = Lage.FEHLER
        }
        return if (a.code in 200..299) a.text else null
    }

    // Filings (13F-HR) of a filer: from storage as long as the due quarter is already in it or it was already checked today.
    suspend fun messagesOf(cik: String): List<Edgar13f.Meldung>? {
        val schluessel = "meldungen-" + cik.trimStart('0')
        val heute = LocalDate.ofEpochDay(Math.floorDiv(jetzt(), 86_400_000L))
        val alt = ablage.readFrom(schluessel)?.let { parseFilingList(it) }
        val faellig = Datenstand13f.dueReferenceDate(jetzt())
        if (alt != null) {
            val neuester = alt.second.firstOrNull()?.stichtag
            if (alt.first == heute.toString() || (neuester != null && !Datenstand13f.isOutdated(neuester, faellig))) return alt.second
        }
        val subs = text(Investoren.secUrl(cik), 4_000_000) ?: return alt?.second.takeIf { lage != Lage.GESPERRT }
        val liste = Edgar13f.messagesOf(subs)
        if (liste.isEmpty()) return alt?.second
        ablage.writeOut(schluessel, "geprueft=$heute\n" + liste.take(8).joinToString("") { "${it.stichtag}\t${it.accession}\t${it.eingang}\n" })
        return liste
    }

    private fun parseFilingList(t: String): Pair<String, List<Edgar13f.Meldung>>? {
        val z = t.lines().filter { it.isNotBlank() }
        val tag = z.firstOrNull()?.takeIf { it.startsWith("geprueft=") }?.removePrefix("geprueft=") ?: return null
        val liste = z.drop(1).mapNotNull { l -> l.split('\t').takeIf { it.size == 3 }?.let { Edgar13f.Meldung(it[1], it[0], it[2]) } }
        return tag to liste.sortedWith(compareByDescending<Edgar13f.Meldung> { it.stichtag }.thenByDescending { it.eingang })
    }

    // Quarters of a house for the reference dates (quarter ends). If a filing for a reference date is missing, the quarter is missing. Fetches for at most
    // maxNeu tables not yet stored. Null if the filings could not be reached.
    suspend fun quartale(haus: HausListe.Haus, stichtage: Set<String>, gesuchte: Set<String>, maxNeu: Int = 3): List<Quartal>? {
        lage = Lage.OK
        val liste = messagesOf(haus.cik) ?: return null
        // the latest filing per reference date
        val je = liste.groupBy { it.stichtag }.mapValues { (_, l) -> l.maxByOrNull { it.eingang }!! }
        val aus = ArrayList<Quartal>()
        var neu = 0
        for (s in stichtage.sortedDescending()) {
            val m = je[s] ?: continue
            val schluessel = "q-" + haus.cik.trimStart('0') + "-" + m.accession
            val fertig = ablage.readFrom(schluessel)?.let { parseQuarter(it, s) }
            if (fertig != null && fertig.second == gesuchte.size) { aus += fertig.first; continue }
            if (neu >= maxNeu || lage == Lage.GESPERRT || lage == Lage.KEIN_NETZ) continue
            neu++
            neuGeholt++
            val t = tableOf(haus.cik, m, gesuchte) ?: continue
            if (!t.vollstaendig) continue
            ablage.writeOut(schluessel, serializeQuarter(s, t, gesuchte.size))
            aus += Quartal(s, t.zeilen, t.positionen)
        }
        return aus.sortedBy { it.stichtag }
    }

    private suspend fun tableOf(cik: String, m: Edgar13f.Meldung, gesuchte: Set<String>): Tabelle? {
        val index = text(SecInsider.filingDirectoryUrl(cik, m.accession), 1_000_000) ?: return null
        val datei = Edgar13f.tableFileName(index) ?: return null
        val groesse = Regex("\"name\"\\s*:\\s*\"" + Regex.escape(datei) + "\"[^}]*?\"size\"\\s*:\\s*\"?(\\d+)\"?").find(index)?.groupValues?.get(1)?.toLongOrNull()
        if (groesse != null && groesse > maxBytes) return null
        takt.nextOne(jetzt()).let { if (it > 0) warten(it) }
        abrufe++
        val t = runCatching { strom(SecInsider.filingArchiveUrl(cik, m.accession, datei)) { ein -> readFrom(ein, gesuchte) } }.getOrNull()
        if (t == null && lage == Lage.OK) lage = Lage.FEHLER
        return t
    }

    private fun serializeQuarter(stichtag: String, t: Tabelle, satz: Int): String =
        "stichtag=$stichtag\nzeilen=${t.zeilen}\nsatz=$satz\n" + t.positionen.entries.joinToString("") { "${it.key}\t${it.value.toLong()}\n" }

    private fun parseQuarter(text: String, stichtag: String): Pair<Quartal, Int>? {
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
        // CUSIP of a security from the mapping CUSIP to ticker (Gesamt13f.cusip). Share classes are called BRK-B there, BRK.B or BRK/B in the app.
        fun cusips(zuordnung: Map<String, String>, symbol: String): Set<String> {
            val s = symbol.trim()
            if (s.isEmpty()) return emptySet()
            val klasse = s.replace(Regex("^([A-Z0-9]+)[./]([A-KM-Z])$"), "$1-$2")
            return zuordnung.filterValues { it == s || it == klasse }.keys
        }

        private val BLOCK = Regex("<(?:\\w+:)?infoTable>(.*?)</(?:\\w+:)?infoTable>", RegexOption.DOT_MATCHES_ALL)
        private val ENDE = Regex("</(?:\\w+:)?informationTable>\\s*$")

        private fun fieldOf(x: String, tag: String): String =
            Regex("<(?:\\w+:)?$tag>\\s*(?:<!\\[CDATA\\[)?\\s*([^<]*?)\\s*(?:\\]\\]>)?\\s*</(?:\\w+:)?$tag>").find(x)?.groupValues?.get(1)?.trim().orEmpty()

        // Reads the holdings table (infotable.xml) as a stream: per block <infoTable> the CUSIP, for shares (SH, without put and call) the share count.
        // Only the wanted CUSIPs are counted, all blocks for the number of rows. vollstaendig: the end of the file was reached.
        fun readFrom(ein: InputStream, gesuchte: Set<String>): Tabelle {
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
                for (m in BLOCK.findAllSparingly(puffer)) {
                    zeilen++
                    letzte = m.range.last + 1
                    val z = m.groupValues[1]
                    val cusip = fieldOf(z, "cusip").uppercase()
                    if (cusip !in gesuchte) continue
                    if (fieldOf(z, "putCall").isNotEmpty()) continue
                    val art = fieldOf(z, "sshPrnamtType")
                    if (art.isNotEmpty() && !art.equals("SH", true)) continue
                    val stueck = fieldOf(z, "sshPrnamt").toDoubleOrNull() ?: continue
                    aus[cusip] = (aus[cusip] ?: 0.0) + stueck
                }
                if (letzte > 0) puffer.deleteRange(0, letzte)
                // Header and footer without blocks are not left lying around
                if (puffer.length > 2_000_000) puffer.deleteRange(0, puffer.length - 200_000)
                schwanz = (schwanz + String(chunk, 0, n)).takeLast(400)
            }
            return Tabelle(zeilen, ENDE.containsMatchIn(schwanz) && zeilen > 0, aus, gesuchte.size)
        }
    }
}
