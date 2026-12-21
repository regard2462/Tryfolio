package app.tryfolio.engine

import java.time.LocalDate

// [0.86] where a value from the SEC companyfacts comes from: form, period, filing date and accession number, from these the
// link to the filing in the EDGAR archive. Pure calculation without network; texts are in Quelle086Texte.
class FaktQuelle(
    val form: String, val beginn: Long?, val ende: Long, val eingereicht: Long, val accn: String,
) {
    // type of period by its length in days: balance (reporting date), quarter, period since the start of the year (half year, nine months) or year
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

    // address of the filing in the EDGAR archive; null without accession number or company ID
    fun addressFrom(cik: String): String? {
        val k = cik.trim().trimStart('0')
        if (k.isEmpty() || accn.isBlank()) return null
        return "https://www.sec.gov/Archives/edgar/data/$k/${accn.replace("-", "")}/$accn-index.htm"
    }

    fun periodEndDate(): String = LocalDate.ofEpochDay(ende).toString()
    fun filedDate(): String = LocalDate.ofEpochDay(eingereicht).toString()

    companion object {
        // from the fields of a companyfacts entry (days since 1970); null if end or filing date is missing
        fun aus(form: String, beginn: Long?, ende: Long?, eingereicht: Long?, accn: String): FaktQuelle? =
            if (ende == null || eingereicht == null) null else FaktQuelle(form, beginn, ende, eingereicht, accn)
    }
}
