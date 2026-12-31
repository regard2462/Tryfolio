package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// If the House of Representatives does not answer, the copy trading page shows the bundled filings instead of nothing.
class CopyRepositoryBundledTest {

    private val now = LocalDate.of(2026, 12, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun filing(id: String, year: Int) =
        Kongress.Meldung(id, "Muster", "Max", "", "CA01", LocalDate.of(year, 5, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), year)

    private val bundle = listOf(filing("20000003", 2026), filing("20000002", 2025), filing("20000001", 2024))

    // Annual index with one transaction report, packed as on the server
    private fun index(id: String, year: Int): ByteArray {
        val xml = "<FinancialDisclosure><Member><Prefix/><Last>Muster</Last><First>Max</First><Suffix/><FilingType>P</FilingType><StateDst>CA01</StateDst>" +
            "<Year>$year</Year><FilingDate>6/1/$year</FilingDate><DocID>$id</DocID></Member></FinancialDisclosure>"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { it.putNextEntry(ZipEntry("${year}FD.xml")); it.write(xml.toByteArray()); it.closeEntry() }
        return out.toByteArray()
    }

    private fun withRepository(answers: (String) -> ByteArray?, test: suspend (CopyRepository) -> Unit) {
        val dir = kotlin.io.path.createTempDirectory("copy").toFile()
        val api = MarketApi(Interceptor { chain ->
            val body = answers(chain.request().url.toString())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (body == null) 404 else 200).message("x")
                .body((body ?: ByteArray(0)).toResponseBody("application/zip".toMediaType())).build()
        })
        try { runBlocking { test(CopyRepository(api, File(dir, "c").apply { mkdirs() }).also { it.bundledFilings = { bundle } }) } } finally { dir.deleteRecursively() }
    }

    @Test fun withoutAnswerTheBundledFilingsAreShown() = withRepository({ null }) { r ->
        r.investorDirectory(jetzt = now)
        val s = r.stand.value
        // this and the previous year as with the network, not the year before
        assertEquals(listOf("20000003", "20000002"), s.meldungen.map { it.docId })
        assertTrue(s.bundled && s.fehler && !s.laedt)
        // not counted as loaded, so the next call asks again
        assertEquals(0L, s.geladenAm)
    }

    @Test fun onlyTheMissingYearComesFromTheBundle() = withRepository({ u -> if ("2025FD" in u) index("20000009", 2025) else null }) { r ->
        r.investorDirectory(jetzt = now)
        assertEquals(listOf("20000003", "20000009"), r.stand.value.meldungen.map { it.docId })
        assertTrue(r.stand.value.bundled)
    }

    @Test fun afterTheOutageTheNetworkCounts() {
        var online = false
        withRepository({ u -> if (!online) null else if ("2026FD" in u) index("20000010", 2026) else index("20000009", 2025) }) { r ->
            r.investorDirectory(jetzt = now)
            assertTrue(r.stand.value.bundled)
            online = true
            r.investorDirectory(neu = true, jetzt = now)
            assertFalse(r.stand.value.bundled)
            assertEquals(listOf("20000010", "20000009"), r.stand.value.meldungen.map { it.docId })
            // a later outage keeps what is in memory
            online = false
            r.investorDirectory(neu = true, jetzt = now)
            assertEquals(2, r.stand.value.meldungen.size)
            assertFalse(r.stand.value.bundled)
        }
    }
}
