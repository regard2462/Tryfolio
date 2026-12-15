package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.min

// Auslaendische Quellensteuer auf Dividenden fuer Anleger mit Wohnsitz in Deutschland. quellensteuer.json uebernimmt aus der
// Uebersicht des Bundeszentralamts fuer Steuern (Stand 1. Januar 2026) je Staat den Satz nach nationalem Recht (gesetzlich), den
// nach DBA hoechstens anrechenbaren Satz (dba) und das Ergebnis, bis zu dem auf die Abgeltungsteuer angerechnet wird (anrechenbar).
// Rueckforderbar ist der Teil des gesetzlichen Satzes, der ueber dem anrechenbaren liegt: Ihn holt man beim Quellenstaat zurueck,
// sonst bleibt er ungenutzt. Alle Betraege sind eine Obergrenze, die annimmt, dass der volle gesetzliche Satz einbehalten wurde.
object Quellensteuer {

    const val DATEI = "quellensteuer.json"

    @Serializable
    data class Land(
        val de: String = "",
        val en: String = "",
        val gesetzlich: Double = 0.0,
        val gesetzlichRoh: String = "",
        val dba: Double = 0.0,
        val anrechenbar: Double = 0.0,
        val anrechenbarRoh: String = "",
        val seite: Int = 0,
        // BZSt nennt eine Befreiung oder Erstattung im Quellenstaat, die ganz oder teilweise greift
        val teilweise: Boolean = false,
        val hinweis: String = "",
        val hinweisEn: String = "",
        // Quelle des Hinweises (Dokument, Seite, Spalte) und Adresse
        val hinweisQuelle: String = "",
        val hinweisAdresse: String = "",
        // Der Staat behaelt mit einer Ansaessigkeitsbescheinigung (USA: Formular W-8BEN) nur den Abkommenssatz ein; Quelle dazu
        val w8ben: Boolean = false,
        val w8benQuelle: String = "",
        val w8benAdresse: String = "",
    ) {
        // Satz, den der Auszahlende einbehaelt: mit Formular (nur wo es das gibt) der Abkommenssatz, sonst der gesetzliche
        fun einbehalt(mitFormular: Boolean): Double = if (w8ben && mitFormular) min(gesetzlich, dba) else gesetzlich
        fun rueckforderbar(mitFormular: Boolean): Double = max(0.0, einbehalt(mitFormular) - anrechenbar)
        fun angerechnet(mitFormular: Boolean): Double = min(einbehalt(mitFormular), anrechenbar)
        // Teil des gesetzlichen Satzes in Prozentpunkten, den der Quellenstaat zurueckgibt oder der nicht angerechnet wird
        val rueckforderbar: Double get() = rueckforderbar(false)
        // Satz, der auf die deutsche Steuer angerechnet wird, wenn der volle gesetzliche Satz einbehalten wurde
        val angerechnet: Double get() = angerechnet(false)
        fun name(deutsch: Boolean): String = (if (deutsch) de else en).ifBlank { de }
        fun hinweis(deutsch: Boolean): String = if (deutsch) hinweis else hinweisEn.ifBlank { hinweis }
    }

    @Serializable
    data class Quelle(
        val titel: String = "", val adresse: String = "", val bmf: String = "", val lizenz: String = "", val spalten: String = "",
    )

    @Serializable
    data class Datei(val v: Int = 1, val stand: String = "", val quelle: Quelle = Quelle(), val laender: Map<String, Land> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }

    private fun gueltig(l: Land): Boolean = listOf(l.gesetzlich, l.dba, l.anrechenbar).all { it.isFinite() && it in 0.0..100.0 }

    fun lesen(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { d -> d.laender.isNotEmpty() && d.laender.all { (c, l) -> c.length == 2 && gueltig(l) } }

    @Volatile private var datei: Datei? = null
    private val geladen: Datei by lazy {
        runCatching { lesen(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() ?: Datei()
    }
    val daten: Datei get() = datei ?: geladen

    // Nur fuer Tests: Datei setzen (null: die gebuendelte)
    internal fun setzen(d: Datei?) { datei = d }

    fun land(code: String, d: Datei = daten): Land? = d.laender[code.uppercase()]

    // Rechnung fuer eine erwartete Dividende (brutto, Euro) eines Staates
    data class Rechnung(
        val code: String,
        val land: Land?,
        val brutto: Double,
        // Betrag, der bei vollem gesetzlichem Satz einbehalten wird
        val einbehalten: Double,
        // Davon wird auf die Abgeltungsteuer angerechnet
        val angerechnet: Double,
        // Davon beim Quellenstaat zurueckzuholen
        val rueckforderbar: Double,
    )

    // mitFormular: die Person hat die Ansaessigkeitsbescheinigung abgegeben (USA: W-8BEN); dann gilt dort der Abkommenssatz
    fun rechnen(code: String, brutto: Double, d: Datei = daten, mitFormular: Boolean = false): Rechnung {
        val l = land(code, d)
        val b = max(0.0, brutto)
        if (l == null) return Rechnung(code, null, b, 0.0, 0.0, 0.0)
        return Rechnung(code, l, b, b * l.einbehalt(mitFormular) / 100.0, b * l.angerechnet(mitFormular) / 100.0, b * l.rueckforderbar(mitFormular) / 100.0)
    }

    // Staat eines Werts: Sitzland aus dem Katalog, sonst die ersten zwei Zeichen der ISIN (kein Eintrag fuer Deutschland).
    fun staat(katalogLand: String, isin: String): String {
        val k = katalogLand.trim().uppercase()
        if (k.length == 2) return k
        val i = isin.trim().uppercase()
        return if (i.length >= 2 && i[0].isLetter() && i[1].isLetter()) i.take(2) else ""
    }
}
