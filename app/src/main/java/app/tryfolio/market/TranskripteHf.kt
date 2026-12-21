package app.tryfolio.market

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Transcripts of earnings calls from the dataset defeatbeta/yahoo-finance-data (Hugging Face, licence ODC-By, texts from Yahoo
// Finance, according to Yahoo for personal use only). They are not in the app: the user imports the file
// (TranskriptPaket), the app stores one file per security in the app storage: transkripte/<KUERZEL>.json.gz, without punctuation in the ticker
// (BRK-B and BRK.B both read BRKB.json.gz). The app writes them when importing the user's file (engine/ImportTranskriptHf.kt; reference tools/transkripte/hf_bauen.py).
// Only the file of the requested security is read. Content: {"s":Kuerzel,"t":[{"d":Tag der Konferenz,"j":Geschaeftsjahr,"q":Quartal,
// "p":[[Sprecher,Text,Rolle (nur falls vorhanden)],...]}]}, the latest quarter first. The file transkripte/stand.txt names the
// day of the latest entry in the dataset, newer transcripts still come from the SEC (Transkripte.waehlen). Without a package the source
// delivers nothing and the SEC exhibit applies as before.
object TranskripteHf {
    const val QUELLE = "hf"
    private const val ORDNER = "transkripte/"

    class Eintrag(val datum: String, val jahr: Int, val quartal: Int, val absaetze: List<Transkripte.Absatz>) {
        fun toTranscript() = Transkripte.Protokoll(datum, absaetze, QUELLE)
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val OPERATOR_FRAGEN = Regex("(?i)(question-and-answer|question and answer|q\\s?&\\s?a|first question|take (your|our) questions|open (up )?the (line|call)|for questions|questions? from)")

    // Name of the file for the ticker: capital letters and digits, everything else is dropped
    internal fun keyOf(symbol: String): String = symbol.uppercase().filter { it.isLetterOrDigit() }

    internal fun unwrapData(bytes: ByteArray): String = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }.decodeToString()

    // Section per paragraph: Q&A from the paragraph after the operator's announcement, once someone else has already spoken
    internal class Zeile(val sprecher: String, val text: String, val rolle: String = "")

    internal fun paragraphsOf(roh: List<Zeile>): List<Transkripte.Absatz> {
        val aus = ArrayList<Transkripte.Absatz>(roh.size)
        var teil = Transkripte.Teil.VORBEREITET
        var jemand = false
        for (z in roh) {
            val t = z.text.trim()
            if (t.isEmpty()) continue
            val s = z.sprecher.trim()
            val operator = s.equals("Operator", true)
            aus += Transkripte.Absatz(s, z.rolle.trim(), t, teil)
            if (!operator && s.isNotEmpty()) jemand = true
            if (operator && teil == Transkripte.Teil.VORBEREITET && jemand && OPERATOR_FRAGEN.containsMatchIn(t)) teil = Transkripte.Teil.FRAGEN
        }
        return aus
    }

    // Entries from the content of a security file (decompressed text); invalid entries are dropped
    fun readFrom(text: String): List<Eintrag> = runCatching {
        json.parseToJsonElement(text).jsonObject["t"]!!.jsonArray.mapNotNull { e ->
            runCatching {
                val o = e.jsonObject
                val roh = o["p"]!!.jsonArray.map { p -> Zeile(p.jsonArray[0].jsonPrimitive.content, p.jsonArray[1].jsonPrimitive.content, p.jsonArray.getOrNull(2)?.jsonPrimitive?.content.orEmpty()) }
                Eintrag(o["d"]!!.jsonPrimitive.content, o["j"]?.jsonPrimitive?.int ?: 0, o["q"]?.jsonPrimitive?.int ?: 0, paragraphsOf(roh))
                    .takeIf { it.absaetze.isNotEmpty() }
            }.getOrNull()
        }.sortedByDescending { it.datum }
    }.getOrDefault(emptyList())

    class Quelle(private val leser: (String) -> ByteArray?) : Transkripte.TranskriptQuelle {
        fun allOf(symbol: String): List<Eintrag> {
            val k = keyOf(symbol)
            if (k.isEmpty()) return emptyList()
            val bytes = runCatching { leser(ORDNER + k + ".json.gz") }.getOrNull() ?: return emptyList()
            return runCatching { TranskripteHf.readFrom(unwrapData(bytes)) }.getOrDefault(emptyList())
        }

        override suspend fun readFrom(symbol: String): Transkripte.Protokoll? = allOf(symbol).firstOrNull()?.toTranscript()

        // Day of the latest entry in the dataset (JJJJ-MM-TT), empty without a package
        fun stateOf(): String = runCatching { leser(ORDNER + "stand.txt")?.decodeToString()?.trim().orEmpty() }.getOrDefault("")
    }

    val quelle: Quelle by lazy { Quelle { name -> TranskriptPaket.fileOf(name.removePrefix(ORDNER)) } }

    // Registers the source with the further sources (calling it several times does no harm)
    fun signIn() {
        if (Transkripte.weitereQuellen.none { it === quelle }) Transkripte.weitereQuellen.add(quelle)
    }

    // State for the source credit in the sheet, empty without a package
    fun stateOf(): String = quelle.stateOf()
}
