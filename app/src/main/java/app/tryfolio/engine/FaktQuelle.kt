package app.tryfolio.engine

import java.time.LocalDate

// [0.86] Woher ein Wert aus den companyfacts der SEC stammt: Formular, Periode, Einreichungstag und Einreichungsnummer, daraus der
// Link auf die Einreichung im EDGAR-Archiv. Reine Rechnung ohne Netz; Texte stehen in Quelle086Texte.
class FaktQuelle(
    val form: String, val beginn: Long?, val ende: Long, val eingereicht: Long, val accn: String,
) {
    // Art der Periode nach ihrer Dauer in Tagen: Bestand (Stichtag), Quartal, Zeitraum seit Jahresbeginn (Halbjahr, neun Monate) oder Jahr
    enum class Periode { STICHTAG, QUARTAL, HALBJAHR, NEUN_MONATE, JAHR, ANDERE }

    val periode: Periode get() {
        val b = beginn ?: return Periode.STICHTAG
        return when (ende - b) {
            in 80L..100L -> Periode.QUARTAL
            in 170L..195L -> Periode.HALBJAHR
            in 260L..285L -> Periode.NEUN_MONATE
            in 340L..380L -> Periode.JAHR
            else -> Periode.ANDERE
        }
    }

    // Adresse der Einreichung im EDGAR-Archiv; null ohne Einreichungsnummer oder Kennung der Firma
    fun adresse(cik: String): String? {
        val k = cik.trim().trimStart('0')
        if (k.isEmpty() || accn.isBlank()) return null
        return "https://www.sec.gov/Archives/edgar/data/$k/${accn.replace("-", "")}/$accn-index.htm"
    }

    fun endeDatum(): String = LocalDate.ofEpochDay(ende).toString()
    fun eingereichtDatum(): String = LocalDate.ofEpochDay(eingereicht).toString()

    companion object {
        // Aus den Feldern eines companyfacts-Eintrags (Tage seit 1970); null, wenn Ende oder Einreichung fehlen
        fun aus(form: String, beginn: Long?, ende: Long?, eingereicht: Long?, accn: String): FaktQuelle? =
            if (ende == null || eingereicht == null) null else FaktQuelle(form, beginn, ende, eingereicht, accn)
    }
}
