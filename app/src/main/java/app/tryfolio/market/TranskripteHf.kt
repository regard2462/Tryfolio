package app.tryfolio.market

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Transkripte der Telefonkonferenzen aus dem Datensatz defeatbeta/yahoo-finance-data (Hugging Face, Lizenz ODC-By, Texte von Yahoo
// Finance, laut Yahoo nur zum persoenlichen Gebrauch). Sie liegen nicht in der App: der Nutzer importiert die Datei
// (TranskriptPaket), die App legt je Wert eine Datei im App-Speicher ab: transkripte/<KUERZEL>.json.gz, ohne Satzzeichen im Kuerzel
// (BRK-B und BRK.B lesen beide BRKB.json.gz). Die App schreibt sie beim Import der Datei des Nutzers (engine/ImportTranskriptHf.kt; Bezugsstueck tools/transkripte/hf_bauen.py).
// Gelesen wird nur die Datei des gefragten Werts. Inhalt: {"s":Kuerzel,"t":[{"d":Tag der Konferenz,"j":Geschaeftsjahr,"q":Quartal,
// "p":[[Sprecher,Text,Rolle (nur falls vorhanden)],...]}]}, das juengste Quartal zuerst. Die Datei transkripte/stand.txt nennt den
// Tag des juengsten Eintrags im Datensatz, juengere Protokolle kommen weiter von der SEC (Transkripte.waehlen). Ohne Paket liefert
// die Quelle nichts und die SEC-Anlage gilt wie bisher.
object TranskripteHf {
    const val QUELLE = "hf"
    private const val ORDNER = "transkripte/"

    class Eintrag(val datum: String, val jahr: Int, val quartal: Int, val absaetze: List<Transkripte.Absatz>) {
        fun protokoll() = Transkripte.Protokoll(datum, absaetze, QUELLE)
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val OPERATOR_FRAGEN = Regex("(?i)(question-and-answer|question and answer|q\\s?&\\s?a|first question|take (your|our) questions|open (up )?the (line|call)|for questions|questions? from)")

    // Name der Datei zum Kuerzel: Grossbuchstaben und Ziffern, alles andere entfaellt
    internal fun schluessel(symbol: String): String = symbol.uppercase().filter { it.isLetterOrDigit() }

    internal fun entpacken(bytes: ByteArray): String = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }.decodeToString()

    // Abschnitt je Absatz: Fragerunde ab dem Absatz nach der Ankuendigung des Operators, sobald schon jemand anderes gesprochen hat
    internal class Zeile(val sprecher: String, val text: String, val rolle: String = "")

    internal fun absaetze(roh: List<Zeile>): List<Transkripte.Absatz> {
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

    // Eintraege aus dem Inhalt einer Wertdatei (entpackter Text); ungueltige Eintraege entfallen
    fun lesen(text: String): List<Eintrag> = runCatching {
        json.parseToJsonElement(text).jsonObject["t"]!!.jsonArray.mapNotNull { e ->
            runCatching {
                val o = e.jsonObject
                val roh = o["p"]!!.jsonArray.map { p -> Zeile(p.jsonArray[0].jsonPrimitive.content, p.jsonArray[1].jsonPrimitive.content, p.jsonArray.getOrNull(2)?.jsonPrimitive?.content.orEmpty()) }
                Eintrag(o["d"]!!.jsonPrimitive.content, o["j"]?.jsonPrimitive?.int ?: 0, o["q"]?.jsonPrimitive?.int ?: 0, absaetze(roh))
                    .takeIf { it.absaetze.isNotEmpty() }
            }.getOrNull()
        }.sortedByDescending { it.datum }
    }.getOrDefault(emptyList())

    class Quelle(private val leser: (String) -> ByteArray?) : Transkripte.TranskriptQuelle {
        fun alle(symbol: String): List<Eintrag> {
            val k = schluessel(symbol)
            if (k.isEmpty()) return emptyList()
            val bytes = runCatching { leser(ORDNER + k + ".json.gz") }.getOrNull() ?: return emptyList()
            return runCatching { TranskripteHf.lesen(entpacken(bytes)) }.getOrDefault(emptyList())
        }

        override suspend fun lesen(symbol: String): Transkripte.Protokoll? = alle(symbol).firstOrNull()?.protokoll()

        // Tag des juengsten Eintrags im Datensatz (JJJJ-MM-TT), leer ohne Paket
        fun stand(): String = runCatching { leser(ORDNER + "stand.txt")?.decodeToString()?.trim().orEmpty() }.getOrDefault("")
    }

    val quelle: Quelle by lazy { Quelle { name -> TranskriptPaket.datei(name.removePrefix(ORDNER)) } }

    // Meldet die Quelle bei den weiteren Quellen an (mehrfacher Aufruf schadet nicht)
    fun anmelden() {
        if (Transkripte.weitereQuellen.none { it === quelle }) Transkripte.weitereQuellen.add(quelle)
    }

    // Stand fuer die Quellenangabe im Blatt, leer ohne Paket
    fun stand(): String = quelle.stand()
}
