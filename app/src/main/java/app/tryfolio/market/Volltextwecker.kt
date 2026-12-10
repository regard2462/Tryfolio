package app.tryfolio.market

import app.tryfolio.data.PriceAlert
import app.tryfolio.engine.Alarmarten
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Sec0712Texte
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

// Volltext-Wecker [0.88]: Zu einem Wert legt der Nutzer Stichwoerter fest (etwa "going concern" oder "restatement"). Die App fragt die
// Volltextsuche der SEC (efts.sec.gov, dieselbe wie bei den Primaerquellen) nach neuen Einreichungen dieses Emittenten mit dem
// Stichwort und meldet sie ueber die Glocke des Werts. Jedes Stichwort ist ein Alarm der Art "FT:Stichwort" (wie bei den Regeln des
// Strategietests); merk haelt die juengste gemeldete Einreichung (Tag und Kennung), gemeldetAm den Handelstag der letzten Pruefung:
// je Stichwort hoechstens eine Anfrage am Tag, auch wenn sie scheiterte. Die Meldung erscheint mit dem Kennzeichen der Schlagzeilen
// (ALERT_NEWS), ihr Text steht in der Buchung.
object Volltextwecker {
    const val VORSATZ = "FT:"
    const val TAG = "ALERT_NEWS"

    // Obergrenzen: Stichwoerter je Wert, Laenge eines Stichworts
    const val MAX_JE_WERT = 5
    const val MIN_LAENGE = 3
    const val MAX_LAENGE = 40

    // Formulare, die der Wecker nicht meldet: Meldungen von Insidern und Anteilseignern nennen Stichwoerter nur nebenbei.
    private val AUSGENOMMEN = setOf(
        "3", "3/A", "4", "4/A", "5", "5/A", "144", "SC 13G", "SC 13G/A", "SC 13D", "SC 13D/A",
        "SCHEDULE 13G", "SCHEDULE 13G/A", "SCHEDULE 13D", "SCHEDULE 13D/A",
    )

    private val json = Json { ignoreUnknownKeys = true }

    // Stichwort ohne Steuer- und Anfuehrungszeichen, einzeln mit Leerzeichen; null, wenn zu kurz oder zu lang.
    fun bereinigt(roh: String): String? {
        val t = roh.replace(Regex("[\\p{Cntrl}\"“”„«»]"), " ").replace(Regex("\\s+"), " ").trim()
        return t.takeIf { it.length in MIN_LAENGE..MAX_LAENGE }
    }

    fun art(wort: String): String? = bereinigt(wort)?.let { VORSATZ + it.lowercase() }

    fun istArt(art: String): Boolean = art.startsWith(VORSATZ) && art.length >= VORSATZ.length + MIN_LAENGE

    fun wort(art: String): String? = if (istArt(art)) art.removePrefix(VORSATZ) else null

    // Stichwoerter eines Werts aus seinen Alarmen
    fun worte(alarme: List<PriceAlert>, symbol: String): List<String> =
        alarme.filter { it.symbol == symbol }.mapNotNull { wort(it.art) }.distinct().sorted()

    // ------------------------------------------------------------ Anfrage und Antwort

    private fun kodiert(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    // Suche nach der ganzen Wortfolge in den Einreichungen des Emittenten (cik) zwischen ab und bis (JJJJ-MM-TT).
    fun adresse(cik: String, wort: String, ab: String, bis: String): String =
        "https://efts.sec.gov/LATEST/search-index?q=" + kodiert("\"" + wort.replace("\"", "") + "\"") +
            "&ciks=" + cik.trimStart('0').padStart(10, '0') + "&dateRange=custom&startdt=$ab&enddt=$bis"

    // adsh: Kennung der Einreichung; die Suche liefert je Dokument einen Treffer (Hauptdokument und Anlagen), hier je Einreichung einer.
    data class Treffer(val adsh: String, val tag: String, val form: String, val datei: String) {
        val schluessel: String get() = "$tag|$adsh"
    }

    // Treffer der Antwort, je Einreichung der erste, neueste zuerst; ohne die Formulare von Insidern und Anteilseignern.
    fun treffer(text: String): List<Treffer> = runCatching {
        val hits = json.parseToJsonElement(text).jsonObject["hits"]?.jsonObject?.get("hits")?.jsonArray ?: return emptyList()
        hits.mapNotNull { h ->
            val o = h.jsonObject
            val q = o["_source"]?.jsonObject ?: return@mapNotNull null
            val id = o["_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val adsh = q["adsh"]?.jsonPrimitive?.contentOrNull ?: id.substringBefore(':')
            val tag = q["file_date"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val form = (q["root_forms"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull ?: q["form"]?.jsonPrimitive?.contentOrNull).orEmpty()
            if (adsh.isBlank() || tag.length != 10 || form.uppercase() in AUSGENOMMEN) return@mapNotNull null
            Treffer(adsh, tag, form, id.substringAfter(':', "").substringAfterLast('/'))
        }.distinctBy { it.adsh }.sortedByDescending { it.schluessel }
    }.getOrDefault(emptyList())

    // Beginn der Suche: der Tag der juengsten gemeldeten Einreichung, sonst der Tag, an dem der Alarm gesetzt wurde.
    fun abTag(a: PriceAlert): String =
        a.merk.substringBefore('|').takeIf { it.length == 10 } ?: LocalDate.ofEpochDay(a.createdAt / 86_400_000L).toString()

    // ------------------------------------------------------------ Pruefen

    // Treffer des Alarms, die neu sind: nicht vor dem Tag, an dem der Alarm gesetzt wurde, und nach dem zuletzt gemeldeten.
    fun neue(a: PriceAlert, treffer: List<Treffer>): List<Treffer> {
        val seit = LocalDate.ofEpochDay(a.createdAt / 86_400_000L).toString()
        return treffer.filter { it.tag >= seit && it.schluessel > a.merk }
    }

    // treffer: null = heute nicht abgefragt (nichts tun); leer = abgefragt ohne neuen Treffer. Jede Abfrage setzt den Handelstag der
    // Pruefung, damit sie am selben Tag nicht noch einmal laeuft.
    fun pruefen(a: PriceAlert, treffer: List<Treffer>?, heute: Long): Alarmarten.Ergebnis {
        if (treffer == null) return Alarmarten.Ergebnis(a, false)
        val geprueft = a.copy(gemeldetAm = heute)
        val neu = neue(a, treffer)
        if (neu.isEmpty()) return Alarmarten.Ergebnis(geprueft, false)
        val letzte = neu.maxBy { it.schluessel }
        val text = Sec0712Texte.t(if (neu.size == 1) "ft.meldung" else "ft.meldung.n", wort(a.art).orEmpty(), formAnzeige(letzte.form), tagText(letzte.tag), neu.size.toString())
        return Alarmarten.Ergebnis(geprueft.copy(merk = letzte.schluessel), true, neu.size.toDouble(), TAG, text)
    }

    private fun formAnzeige(form: String): String = form.trim().ifEmpty { "SEC" }

    private fun tagText(iso: String): String {
        val d = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
        val deutsch = I18n.lang == app.tryfolio.data.Lang.DE
        return d.format(java.time.format.DateTimeFormatter.ofPattern(if (deutsch) "dd.MM.yyyy" else "d MMM yyyy", if (deutsch) java.util.Locale.GERMAN else java.util.Locale.ENGLISH))
    }
}
