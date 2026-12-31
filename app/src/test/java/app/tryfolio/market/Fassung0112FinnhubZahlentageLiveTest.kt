package app.tryfolio.market

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

// Live check: does Finnhub's calendar deliver real past reporting days for securities outside the USA via the US ticker?
// Only with the environment variable FINNHUB_TEST set (test key), otherwise skipped. The key is never printed.
// Call: FINNHUB_TEST=... gradlew :desktop:test --tests '*FinnhubZahlentageLiveTest' -Dtryfolio.live=kalender
class Fassung0112FinnhubZahlentageLiveTest {

    private fun fetchRun(adresse: String, schluessel: String): String? {
        val c = URL(adresse).openConnection() as HttpURLConnection
        c.setRequestProperty(FinnhubKurse.KOPF, schluessel)
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36")
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        val code = c.responseCode
        if (code == 403 || code == 429) { println("FINNHUBLIVE|abbruch|http $code"); return null }
        return (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText()
    }

    @Test fun reportDaysViaUsTickers() {
        val k = System.getenv("FINNHUB_TEST")?.trim().orEmpty()
        assumeTrue(k.isNotEmpty())
        val heute = LocalDate.now()
        val faelle = listOf("SIE.DE" to "SIEGY", "7203.T" to "TM", "SAP.DE" to "SAP", "SAP.DE" to "SAPGF")
        for ((heimat, us) in faelle) {
            Thread.sleep(2_100)
            val text = fetchRun(Quartalszahlen.finnhubSymbolCalendarUrl(us, heute.minusDays(130), heute), k) ?: return
            val tage = Quartalszahlen.parseFinnhubDays(text, heimat)
            println("FINNHUBLIVE|$heimat|$us|" + (tage?.map { LocalDate.ofEpochDay(it).toString() } ?: "nicht lesbar: " + text.take(80).replace(k, "***")))
        }
    }
}
