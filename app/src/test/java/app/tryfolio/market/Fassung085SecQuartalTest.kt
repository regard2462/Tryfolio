package app.tryfolio.market

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Quarterly datasets of the SEC (TSV in a ZIP file): addresses from the page, selection of the quarters, reading the files with
// shortened sample rows, same trades as from the XML filing, related private persons, filling in the days.
class Fassung085SecQuartalTest {

    @Before fun hashSalt() { Nahestehend.setSalt("testsalz") }

    private val kopfTrans = ("ACCESSION_NUMBER\tNONDERIV_TRANS_SK\tSECURITY_TITLE\tSECURITY_TITLE_FN\tTRANS_DATE\tTRANS_DATE_FN\tDEEMED_EXECUTION_DATE\t" +
        "DEEMED_EXECUTION_DATE_FN\tTRANS_FORM_TYPE\tTRANS_CODE\tEQUITY_SWAP_INVOLVED\tEQUITY_SWAP_TRANS_CD_FN\tTRANS_TIMELINESS\tTRANS_TIMELINESS_FN\t" +
        "TRANS_SHARES\tTRANS_SHARES_FN\tTRANS_PRICEPERSHARE\tTRANS_PRICEPERSHARE_FN\tTRANS_ACQUIRED_DISP_CD\tTRANS_ACQUIRED_DISP_CD_FN\t" +
        "SHRS_OWND_FOLWNG_TRANS\tSHRS_OWND_FOLWNG_TRANS_FN\tVALU_OWND_FOLWNG_TRANS\tVALU_OWND_FOLWNG_TRANS_FN\tDIRECT_INDIRECT_OWNERSHIP\t" +
        "DIRECT_INDIRECT_OWNERSHIP_FN\tNATURE_OF_OWNERSHIP\tNATURE_OF_OWNERSHIP_FN").split('\t')
    private val kopfSub = ("ACCESSION_NUMBER\tFILING_DATE\tPERIOD_OF_REPORT\tDATE_OF_ORIG_SUB\tNO_SECURITIES_OWNED\tNOT_SUBJECT_SEC16\tFORM3_HOLDINGS_REPORTED\t" +
        "FORM4_TRANS_REPORTED\tDOCUMENT_TYPE\tISSUERCIK\tISSUERNAME\tISSUERTRADINGSYMBOL\tREMARKS\tAFF10B5ONE").split('\t')
    private val kopfEigner = ("ACCESSION_NUMBER\tRPTOWNERCIK\tRPTOWNERNAME\tRPTOWNER_RELATIONSHIP\tRPTOWNER_TITLE\tRPTOWNER_TXT\tRPTOWNER_STREET1\t" +
        "RPTOWNER_STREET2\tRPTOWNER_CITY\tRPTOWNER_STATE\tRPTOWNER_ZIPCODE\tRPTOWNER_STATE_DESC\tFILE_NUMBER").split('\t')

    private fun zeile(kopf: List<String>, vararg w: Pair<String, String>): String {
        val m = w.toMap()
        return kopf.joinToString("\t") { m[it].orEmpty() }
    }

    private fun transactionStub(acc: String, sk: Int, tag: String, code: String, stueck: String, preis: String, nach: String, di: String = "D") = zeile(
        kopfTrans, "ACCESSION_NUMBER" to acc, "NONDERIV_TRANS_SK" to "$sk", "SECURITY_TITLE" to "Common Stock", "TRANS_DATE" to tag, "TRANS_FORM_TYPE" to "4",
        "TRANS_CODE" to code, "EQUITY_SWAP_INVOLVED" to "false", "TRANS_SHARES" to stueck, "TRANS_PRICEPERSHARE" to preis, "TRANS_ACQUIRED_DISP_CD" to "D",
        "SHRS_OWND_FOLWNG_TRANS" to nach, "DIRECT_INDIRECT_OWNERSHIP" to di,
    )

    private fun sub(acc: String, eingang: String, typ: String = "4", cik: String = "0001234567", name: String = "Beispiel Corp", symbol: String = "BSP", plan: String = "0") = zeile(
        kopfSub, "ACCESSION_NUMBER" to acc, "FILING_DATE" to eingang, "PERIOD_OF_REPORT" to eingang, "DOCUMENT_TYPE" to typ, "ISSUERCIK" to cik, "ISSUERNAME" to name,
        "ISSUERTRADINGSYMBOL" to symbol, "AFF10B5ONE" to plan,
    )

    private fun ownersTable(acc: String, name: String, rel: String, titel: String = "", txt: String = "") = zeile(
        kopfEigner, "ACCESSION_NUMBER" to acc, "RPTOWNERCIK" to "0009999999", "RPTOWNERNAME" to name, "RPTOWNER_RELATIONSHIP" to rel,
        "RPTOWNER_TITLE" to titel, "RPTOWNER_TXT" to txt, "RPTOWNER_CITY" to "Ort",
    )

    private fun fileOf(kopf: List<String>, vararg z: String) = (listOf(kopf.joinToString("\t")) + z).joinToString("\n").encodeToByteArray()

    private fun readFrom(trans: ByteArray, sub: ByteArray, eigner: ByteArray) = SecQuartal.readFrom(trans, { sub }, { eigner })!!

    // ------------------------------------------------------------ Page and quarters

    @Test fun urlsComeFromThePageBothWays() {
        val html = """
            <a href="/files/datastandardsinnovation/data/insider-transactions-data-sets/2026q3_form345.zip">2026 Q3</a>
            <a href="/files/structureddata/data/insider-transactions-data-sets/2026q1_form345.zip">2026 Q1</a>
            <a href="https://www.sec.gov/files/structureddata/data/insider-transactions-data-sets/2025q4_form345.zip">2025 Q4</a>
            <a href="/files/other/2026q3_form345.zip">doppelt</a>
            <a href="/files/structureddata/data/insider-transactions-data-sets/2026q2_form345_readme.htm">kein ZIP</a>
        """.trimIndent()
        val d = SecQuartal.listedFiles(html)
        assertEquals(3, d.size)
        assertEquals(
            "https://www.sec.gov/files/datastandardsinnovation/data/insider-transactions-data-sets/2026q3_form345.zip",
            d[SecQuartal.Quartal(2026, 3)],
        )
        assertEquals(
            "https://www.sec.gov/files/structureddata/data/insider-transactions-data-sets/2026q1_form345.zip",
            d[SecQuartal.Quartal(2026, 1)],
        )
        assertTrue(d.getValue(SecQuartal.Quartal(2025, 4)).startsWith("https://www.sec.gov/files/structureddata/"))
    }

    @Test fun computeAndSortQuarters() {
        val q = SecQuartal.Quartal(2026, 1)
        assertEquals("2026q1", q.name)
        assertEquals(LocalDate.of(2026, 1, 1), q.beginn)
        assertEquals(LocalDate.of(2026, 3, 31), q.ende)
        assertEquals(SecQuartal.Quartal(2025, 4), q.previousQuarter())
        assertTrue(SecQuartal.Quartal(2026, 3) > SecQuartal.Quartal(2026, 2))
        assertEquals(SecQuartal.Quartal(2026, 3), SecQuartal.lastCompletedQuarter(LocalDate.of(2026, 11, 29)))
        assertEquals(LocalDate.of(2026, 4, 1), SecQuartal.earliestQuarterStart(LocalDate.of(2026, 11, 29)))
        assertEquals(SecQuartal.Quartal(2026, 2), SecQuartal.Quartal.readFrom("2026q2"))
        assertNull(SecQuartal.Quartal.readFrom("2026q5"))
    }

    @Test fun firstLoadTakesNewestTwoLaterOnlyNew() {
        val seite = (1..4).associate { SecQuartal.Quartal(2025, it) to "u$it" } + (1..3).associate { SecQuartal.Quartal(2026, it) to "v$it" }
        val erst = SecQuartal.dueOnes(emptyList(), seite)
        assertEquals(listOf("2026q3", "2026q2"), erst.map { it.first.name })
        assertEquals(emptyList<Any>(), SecQuartal.dueOnes(listOf("2026q3", "2026q2"), seite))
        val spaeter = seite + (SecQuartal.Quartal(2026, 4) to "v4")
        assertEquals(listOf("2026q4"), SecQuartal.dueOnes(listOf("2026q3", "2026q2"), spaeter).map { it.first.name })
    }

    @Test fun listReadOnlyWhenAQuarterMayBeMissing() {
        val h = LocalDate.of(2026, 11, 29)
        assertTrue(SecQuartal.isCheckDue(emptyList(), System.currentTimeMillis(), System.currentTimeMillis(), h))
        assertFalse(SecQuartal.isCheckDue(listOf("2026q3", "2026q2"), 0L, 10L * SecQuartal.PRUEF_ABSTAND_MS, h))
        val jan = LocalDate.of(2027, 1, 5)
        assertFalse(SecQuartal.isCheckDue(listOf("2026q3"), 100L, 100L + 1_000L, jan))
        assertTrue(SecQuartal.isCheckDue(listOf("2026q3"), 100L, 100L + SecQuartal.PRUEF_ABSTAND_MS, jan))
    }

    // ------------------------------------------------------------ TSV

    @Test fun quotedFieldsAreUnquoted() {
        assertEquals(listOf("a", "See \"Explanation of Responses\"", "c"), SecQuartal.safeDivide("a\t\"See \"\"Explanation of Responses\"\"\"\tc"))
        assertEquals(listOf("a", "7\" pipe", "c"), SecQuartal.safeDivide("a\t7\" pipe\tc"))
        assertEquals(listOf("a", "", ""), SecQuartal.safeDivide("a\t\t"))
    }

    @Test fun dateIsReordered() {
        assertEquals("2026-09-30", SecQuartal.dateOf("30-SEP-2026"))
        assertEquals("2026-01-02", SecQuartal.dateOf("2-Jan-2026"))
        assertEquals("2026-07-29", SecQuartal.dateOf("2026-07-29"))
        assertEquals("", SecQuartal.dateOf("29.07.2026"))
        assertEquals("", SecQuartal.dateOf(""))
    }

    @Test fun rowsWithWrongFieldCountAreDropped() {
        val kopf = "A\tB\tC"
        val gelesen = ArrayList<String>()
        SecQuartal.readTsv("$kopf\n1\t2\t3\n1\t2\n4\t5\t6".encodeToByteArray()) { gelesen += it["A"] + it["C"] }
        assertEquals(listOf("13", "46"), gelesen)
    }

    @Test fun quarterReadOnlyForm4MarketTrades() {
        val t = fileOf(
            kopfTrans,
            transactionStub("0001-26-000001", 1, "29-JUL-2026", "S", "100", "10.5", "900"),
            transactionStub("0001-26-000001", 2, "29-JUL-2026", "S", "50", "10.7", "850"),
            transactionStub("0001-26-000002", 3, "30-JUL-2026", "P", "1000", "2.5", "5000"),
            // Grant (A) and tax withholding (F) do not count
            transactionStub("0001-26-000003", 4, "30-JUL-2026", "A", "1000", "0", "9000"),
            transactionStub("0001-26-000003", 5, "30-JUL-2026", "F", "300", "11", "8700"),
            // Amendment (4/A), without ticker and ticker NONE are dropped
            transactionStub("0001-26-000004", 6, "30-JUL-2026", "P", "10", "1", "10"),
            transactionStub("0001-26-000005", 7, "30-JUL-2026", "P", "10", "1", "10"),
            transactionStub("0001-26-000006", 8, "30-JUL-2026", "P", "10", "1", "10"),
        )
        val s = fileOf(
            kopfSub,
            sub("0001-26-000001", "31-JUL-2026", plan = "1"), sub("0001-26-000002", "31-JUL-2026", symbol = "xyz", name = "Zweite Corp", cik = "0000000042"),
            sub("0001-26-000003", "31-JUL-2026"), sub("0001-26-000004", "31-JUL-2026", typ = "4/A"), sub("0001-26-000005", "31-JUL-2026", symbol = ""),
            sub("0001-26-000006", "31-JUL-2026", symbol = "NONE"),
        )
        val e = fileOf(
            kopfEigner,
            ownersTable("0001-26-000001", "Muster Anna", "Officer", "Chief Financial Officer"), ownersTable("0001-26-000002", "Beispiel Bernd", "Director"),
            ownersTable("0001-26-000003", "Test Tom", "Officer", "VP"), ownersTable("0001-26-000004", "Test Tom", "Officer"),
            ownersTable("0001-26-000005", "Test Tom", "Officer"), ownersTable("0001-26-000006", "Test Tom", "Officer"),
        )
        val l = readFrom(t, s, e)
        assertEquals(2, l.size)
        val v = l.single { !it.kauf }
        assertEquals("0001-26-000001", v.a)
        assertEquals("BSP", v.k)
        assertEquals("Beispiel Corp", v.e)
        assertEquals("1234567", v.c)
        assertEquals("Anna Muster", v.p)
        assertEquals("S", v.r)
        assertEquals("Chief Financial Officer", v.t)
        assertEquals("2026-07-29", v.d)
        assertEquals("2026-07-31", v.f)
        assertEquals(150.0, v.n, 1e-9)
        assertEquals((100 * 10.5 + 50 * 10.7) / 150, v.preis, 1e-9)
        assertEquals(100 * 10.5 + 50 * 10.7, v.wert, 1e-9)
        assertEquals(850.0, v.nach!!, 1e-9)
        assertTrue(v.plan)
        val k = l.single { it.kauf }
        assertEquals("XYZ", k.k)
        assertEquals("42", k.c)
        assertEquals("A", k.r)
        assertFalse(k.plan)
    }

    // The same filing as XML and as TSV rows yields the same trades
    @Test fun tsvAndXmlYieldSameTrades() {
        fun tr(code: String, tag: String, n: String, p: String, nach: String, di: String) =
            "<nonDerivativeTransaction><transactionDate><value>$tag</value></transactionDate><transactionCoding><transactionCode>$code</transactionCode></transactionCoding>" +
                "<transactionAmounts><transactionShares><value>$n</value></transactionShares><transactionPricePerShare><value>$p</value></transactionPricePerShare></transactionAmounts>" +
                "<postTransactionAmounts><sharesOwnedFollowingTransaction><value>$nach</value></sharesOwnedFollowingTransaction></postTransactionAmounts>" +
                "<ownershipNature><directOrIndirectOwnership><value>$di</value></directOrIndirectOwnership></ownershipNature></nonDerivativeTransaction>"
        fun owner(n: String, dir: Int, off: Int, titel: String) =
            "<reportingOwner><reportingOwnerId><rptOwnerName>$n</rptOwnerName></reportingOwnerId><reportingOwnerRelationship><isDirector>$dir</isDirector>" +
                "<isOfficer>$off</isOfficer><officerTitle>$titel</officerTitle></reportingOwnerRelationship></reportingOwner>"
        val xml = "<ownershipDocument><issuer><issuerCik>0001234567</issuerCik><issuerName>Beispiel Corp</issuerName><issuerTradingSymbol>bsp</issuerTradingSymbol></issuer>" +
            owner("Large Peter", 1, 0, "") + owner("Muster Anna", 0, 1, "Chief Financial Officer") +
            "<nonDerivativeTable>" + tr("S", "2026-07-28", "100", "10.5", "900", "D") + tr("S", "2026-07-29", "50", "10.7", "850", "D") +
            tr("S", "2026-07-29", "20", "10.7", "5000", "I") + tr("P", "2026-07-30", "10", "9", "860", "D") + tr("A", "2026-07-30", "10", "0", "870", "D") +
            "</nonDerivativeTable><aff10b5One>1</aff10b5One></ownershipDocument>"
        val aus = SecInsider.parseForm4(xml, "0001-26-000001", "2026-07-31")
        val t = fileOf(
            kopfTrans,
            transactionStub("0001-26-000001", 11, "29-JUL-2026", "S", "20", "10.7", "5000", "I"), transactionStub("0001-26-000001", 10, "29-JUL-2026", "S", "50", "10.7", "850"),
            transactionStub("0001-26-000001", 9, "28-JUL-2026", "S", "100", "10.5", "900"), transactionStub("0001-26-000001", 12, "30-JUL-2026", "P", "10", "9", "860"),
            transactionStub("0001-26-000001", 13, "30-JUL-2026", "A", "10", "0", "870"),
        )
        val s = fileOf(kopfSub, sub("0001-26-000001", "31-JUL-2026", plan = "1"))
        val e = fileOf(kopfEigner, ownersTable("0001-26-000001", "LARGE PETER", "Director"), ownersTable("0001-26-000001", "Muster Anna", "Officer", "Chief Financial Officer"))
        val tsv = readFrom(t, s, e)
        assertEquals(2, aus.size)
        assertEquals(aus.sortedBy { it.kauf }, tsv.sortedBy { it.kauf })
    }

    @Test fun multipleFilersHighestRoleGivesName() {
        val t = fileOf(kopfTrans, transactionStub("0001-26-000001", 1, "29-JUL-2026", "P", "100", "10", "100"))
        val s = fileOf(kopfSub, sub("0001-26-000001", "31-JUL-2026"))
        val e = fileOf(kopfEigner, ownersTable("0001-26-000001", "Nur Aktionaer", "TenPercentOwner"), ownersTable("0001-26-000001", "Chef Carla", "Officer", "President and CEO"))
        val g = readFrom(t, s, e).single()
        assertEquals("S", g.r)
        assertEquals("Carla Chef", g.p)
    }

    // ------------------------------------------------------------ related private persons

    @Test fun relativesShownWithoutNameWithSaltedId() {
        val t = fileOf(kopfTrans, transactionStub("0001-26-000001", 1, "29-JUL-2026", "S", "100", "10", "100"), transactionStub("0001-26-000002", 2, "30-JUL-2026", "S", "100", "10", "100"))
        val s = fileOf(kopfSub, sub("0001-26-000001", "31-JUL-2026"), sub("0001-26-000002", "31-JUL-2026"))
        val e = fileOf(
            kopfEigner,
            ownersTable("0001-26-000001", "Muster Maria Anna", "Other", txt = "Spouse of CEO"), ownersTable("0001-26-000002", "Muster Maria Anna", "Other", txt = "wife of director"),
        )
        val l = readFrom(t, s, e)
        assertEquals(2, l.size)
        l.forEach {
            assertEquals(Nahestehend.PLATZHALTER, it.p)
            assertEquals("", it.t)
            assertEquals("N", it.r)
            assertTrue(it.pk.length == 32)
        }
        // the same person in the same company has the same ID, also across several filings
        assertEquals(l[0].pk, l[1].pk)
        assertEquals(l[0].person, l[1].person)
        // without the name in plain text
        assertFalse(l.toString().contains("Muster"))
        assertFalse(SecInsider.writeOut(SecInsider.Datei(geschaefte = l)).contains("Muster"))
        // another company gives a different ID
        val t2 = fileOf(kopfTrans, transactionStub("0001-26-000003", 1, "29-JUL-2026", "S", "100", "10", "100"))
        val s2 = fileOf(kopfSub, sub("0001-26-000003", "31-JUL-2026", cik = "0000000099", name = "Andere Corp", symbol = "AND"))
        val e2 = fileOf(kopfEigner, ownersTable("0001-26-000003", "Muster Maria Anna", "Other", txt = "Spouse of CEO"))
        assertNotEquals(l[0].pk, readFrom(t2, s2, e2).single().pk)
        // the display names the role, not the name
        assertEquals("Nahestehende Person", Nahestehend.displayOf(l[0].p, de = true))
    }

    @Test fun onlyRealRelativesAreAnonymized() {
        fun runOnce(rel: String, txt: String, name: String, titel: String = ""): SecInsider.Geschaeft {
            val t = fileOf(kopfTrans, transactionStub("0001-26-000001", 1, "29-JUL-2026", "S", "100", "10", "100"))
            val s = fileOf(kopfSub, sub("0001-26-000001", "31-JUL-2026"))
            val e = fileOf(kopfEigner, ownersTable("0001-26-000001", name, rel, titel, txt))
            return readFrom(t, s, e).single()
        }
        // Executives and supervisory board keep their name
        assertEquals("Anna Muster", runOnce("Officer", "", "Muster Anna", "CFO").p)
        assertEquals("Anna Muster", runOnce("Director", "", "Muster Anna").p)
        // Major shareholder, former ones and advisers under "Other" without kinship likewise
        assertEquals("Anna Muster", runOnce("TenPercentOwner", "", "Muster Anna").p)
        assertEquals("Anna Muster", runOnce("Other", "Former VP", "Muster Anna").p)
        assertEquals("Anna Muster", runOnce("Other", "Consultant", "Muster Anna").p)
        // whoever is Director or Officer stays visible, also with extra text
        assertEquals("Anna Muster", runOnce("Director,Other", "spouse", "Muster Anna").p)
        // Companies keep their name
        assertEquals("Muster Family Trust", runOnce("Other", "Spouse trust", "Muster Family Trust").p)
        // Kinship under "Other": without name
        assertEquals(Nahestehend.PLATZHALTER, runOnce("Other", "Son of Chairman", "Muster Paul").p)
    }

    @Test fun sameRuleForRelativesInXmlFiling() {
        val xml = "<ownershipDocument><issuer><issuerCik>0001234567</issuerCik><issuerName>Beispiel Corp</issuerName><issuerTradingSymbol>BSP</issuerTradingSymbol></issuer>" +
            "<reportingOwner><reportingOwnerId><rptOwnerName>Muster Maria Anna</rptOwnerName></reportingOwnerId><reportingOwnerRelationship><isDirector>0</isDirector>" +
            "<isOfficer>0</isOfficer><isOther>1</isOther><otherText>Spouse of CEO</otherText></reportingOwnerRelationship></reportingOwner><nonDerivativeTable>" +
            "<nonDerivativeTransaction><transactionDate><value>2026-07-29</value></transactionDate><transactionCoding><transactionCode>S</transactionCode></transactionCoding>" +
            "<transactionAmounts><transactionShares><value>100</value></transactionShares><transactionPricePerShare><value>10</value></transactionPricePerShare></transactionAmounts>" +
            "<ownershipNature><directOrIndirectOwnership><value>D</value></directOrIndirectOwnership></ownershipNature></nonDerivativeTransaction></nonDerivativeTable></ownershipDocument>"
        val x = SecInsider.parseForm4(xml, "0001-26-000001").single()
        assertEquals(Nahestehend.PLATZHALTER, x.p)
        val t = fileOf(kopfTrans, transactionStub("0001-26-000001", 1, "29-JUL-2026", "S", "100", "10", ""))
        val s = fileOf(kopfSub, sub("0001-26-000001", ""))
        val e = fileOf(kopfEigner, ownersTable("0001-26-000001", "Muster Maria Anna", "Other", txt = "Spouse of CEO"))
        // both paths form the same ID
        assertEquals(x.pk, readFrom(t, s, e).single().pk)
    }

    @Test fun peopleCountedByIdNotAsOnePerson() {
        val a = SecInsider.Geschaeft(a = "1", k = "BSP", e = "B", p = Nahestehend.PLATZHALTER, pk = "aaa", kauf = true, d = "2026-07-29", wert = 100.0)
        val b = a.copy(a = "2", pk = "bbb")
        assertNotEquals(a.person, b.person)
        assertEquals(2, SecInsider.holdingsByPerson(listOf(a.copy(nach = 10.0), b.copy(nach = 20.0))).size)
    }

    @Test fun zipWithThreeFilesIsRead() {
        val t = fileOf(kopfTrans, transactionStub("0001-26-000001", 1, "29-JUL-2026", "P", "100", "10", "100"))
        val s = fileOf(kopfSub, sub("0001-26-000001", "31-JUL-2026"))
        val e = fileOf(kopfEigner, ownersTable("0001-26-000001", "Muster Anna", "Director"))
        val aus = ByteArrayOutputStream()
        ZipOutputStream(aus).use { z ->
            listOf("FOOTNOTES.tsv" to "X\n1".encodeToByteArray(), "SUBMISSION.tsv" to s, "REPORTINGOWNER.tsv" to e, "NONDERIV_TRANS.tsv" to t).forEach { (n, b) ->
                z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry()
            }
        }
        val l = SecQuartal.readFrom(aus.toByteArray())!!
        assertEquals("Anna Muster", l.single().p)
        // without one of the files no result
        val ohne = ByteArrayOutputStream()
        ZipOutputStream(ohne).use { z -> z.putNextEntry(ZipEntry("SUBMISSION.tsv")); z.write(s); z.closeEntry() }
        assertNull(SecQuartal.readFrom(ohne.toByteArray()))
        assertNull(SecQuartal.readFrom("kein zip".encodeToByteArray()))
    }

    @Test fun recordStaysReadableWithNewFields() {
        val d = SecInsider.Datei(
            stand = "2026-09-30", abgerufen = 5L, quartale = listOf("2026q3", "2026q2"), quartalPruefung = 7L, tagCursor = "2026-10-01", tagPos = 12,
            geschaefte = listOf(SecInsider.Geschaeft(a = "1", k = "BSP", e = "B", p = Nahestehend.PLATZHALTER, pk = "abc", kauf = false, d = "2026-07-29", wert = 10.0)),
        )
        val bytes = SecInsider.encodeFileBytes(d)
        assertEquals(d, SecInsider.readFrom(bytes))
        assertEquals(d, SecInsider.readFrom(bytes.decodeToString()))
        // a stored state without the new fields stays readable
        val alt = SecInsider.readFrom("{\"geschaefte\":[],\"stand\":\"2026-01-01\",\"namen\":1}")!!
        assertTrue(alt.quartale.isEmpty())
        assertEquals("", alt.nachholVon)
    }

    // ------------------------------------------------------------ Filling in the days

    private fun idx(vararg a: Pair<String, String>) = a.joinToString("\n") { (acc, cik) -> "4  Beispiel Corp  4  $cik  20261123  edgar/data/$cik/$acc.txt" }

    private val xmlKauf = "<ownershipDocument><issuer><issuerCik>1</issuerCik><issuerName>B</issuerName><issuerTradingSymbol>BSP</issuerTradingSymbol></issuer>" +
        "<reportingOwner><reportingOwnerId><rptOwnerName>Muster Anna</rptOwnerName></reportingOwnerId><reportingOwnerRelationship><isOfficer>1</isOfficer>" +
        "<officerTitle>CEO</officerTitle></reportingOwnerRelationship></reportingOwner><nonDerivativeTable><nonDerivativeTransaction><transactionDate><value>2026-11-20</value></transactionDate>" +
        "<transactionCoding><transactionCode>P</transactionCode></transactionCoding><transactionAmounts><transactionShares><value>10</value></transactionShares>" +
        "<transactionPricePerShare><value>5</value></transactionPricePerShare></transactionAmounts></nonDerivativeTransaction></nonDerivativeTable></ownershipDocument>"

    private fun paddingStub(abrufe: MutableList<String>, antworten: (String) -> MarketApi.Antwort) = SecTagesFueller(holen = { u -> abrufe += u; antworten(u) })

    @Test fun dayReadInStagesAndRemembersPosition() = runBlocking {
        val tag = LocalDate.of(2026, 11, 23)
        val gestern = LocalDate.of(2026, 11, 24)
        val a = ArrayList<String>()
        val f = paddingStub(a) { u ->
            when {
                u.endsWith("form.20261123.idx") -> MarketApi.Antwort(200, idx("0000000001-26-000001" to "11", "0000000001-26-000002" to "12", "0000000001-26-000003" to "13"))
                u.endsWith("index.json") -> MarketApi.Antwort(200, "{\"name\":\"doc.xml\"}")
                u.endsWith("doc.xml") -> MarketApi.Antwort(200, xmlKauf)
                u.contains("20261124") -> MarketApi.Antwort(404, null)
                else -> MarketApi.Antwort(404, null)
            }
        }
        // second filing is already known: skipped without fetch
        val e1 = f.fillStage("2026-11-23", 0, gestern, setOf("0000000001-26-000002"), 1)
        assertEquals(SecTagesFueller.Lage.WEITER, e1.lage)
        assertEquals("2026-11-23", e1.tag)
        // first filing read, the known second one skipped, the third comes in the next stage
        assertEquals(2, e1.pos)
        assertEquals(1, e1.geschaefte.size)
        assertEquals("2026-11-23", e1.geschaefte.single().f)
        assertNull(e1.fertigBis)
        // two fetches per filing (index and XML) plus the daily index
        assertEquals(3, a.size)
        val e2 = f.fillStage(e1.tag, e1.pos, gestern, setOf("0000000001-26-000002"), 10)
        assertEquals(1, e2.geschaefte.size)
        assertEquals("2026-11-23", e2.fertigBis)
        // the day after is yesterday: its index is still missing, the app waits without error
        assertEquals(SecTagesFueller.Lage.FERTIG, e2.lage)
        assertEquals("2026-11-24", e2.tag)
        assertEquals(0, e2.pos)
    }

    @Test fun blockEndsStageAtOnce() = runBlocking {
        val a = ArrayList<String>()
        val f = paddingStub(a) { u ->
            when {
                u.endsWith(".idx") -> MarketApi.Antwort(200, idx("0000000001-26-000001" to "11", "0000000001-26-000002" to "12"))
                else -> MarketApi.Antwort(403, null)
            }
        }
        val e = f.fillStage("2026-11-23", 0, LocalDate.of(2026, 11, 24), emptySet(), 10)
        assertEquals(SecTagesFueller.Lage.GESPERRT, e.lage)
        assertEquals(0, e.pos)
        assertEquals(2, a.size)
        val a2 = ArrayList<String>()
        val g = paddingStub(a2) { MarketApi.Antwort(429, null) }
        assertEquals(SecTagesFueller.Lage.GESPERRT, g.fillStage("2026-11-23", 0, LocalDate.of(2026, 11, 24), emptySet(), 10).lage)
        assertEquals(1, a2.size)
    }

    @Test fun outageWithoutResponseDoesNotContinue() = runBlocking {
        val f = paddingStub(ArrayList()) { MarketApi.Antwort(0, null) }
        val e = f.fillStage("2026-11-23", 0, LocalDate.of(2026, 11, 24), emptySet(), 10)
        assertEquals(SecTagesFueller.Lage.FEHLER, e.lage)
        assertEquals("2026-11-23", e.tag)
        assertNull(e.fertigBis)
    }

    @Test fun olderDayWithoutIndexHadNoFilings() = runBlocking {
        val f = paddingStub(ArrayList()) { MarketApi.Antwort(404, null) }
        val e = f.fillStage("2026-11-20", 0, LocalDate.of(2026, 11, 24), emptySet(), 10)
        assertEquals(SecTagesFueller.Lage.FERTIG, e.lage)
        // 20.11. Friday, 23. Monday recorded, 24. (yesterday) still missing
        assertEquals("2026-11-23", e.fertigBis)
        assertEquals("2026-11-24", e.tag)
    }

    @Test fun startAfterStateIsNextTradingDay() {
        val f = paddingStub(ArrayList()) { MarketApi.Antwort(404, null) }
        assertEquals("2026-10-01", f.startDayAfter("2026-09-30"))
        // Friday: the Monday
        assertEquals("2026-11-23", f.startDayAfter("2026-11-20"))
        assertNotNull(f.startDayAfter("2026-12-24"))
        assertNull(f.startDayAfter(""))
    }
}
