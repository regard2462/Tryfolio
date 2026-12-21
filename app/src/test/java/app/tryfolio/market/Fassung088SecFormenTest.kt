package app.tryfolio.market

import app.tryfolio.engine.BullBear
import app.tryfolio.engine.Kapitalverwendung
import app.tryfolio.i18n.AchtK088Texte
import app.tryfolio.market.AchtK.Art
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Warning signs from the SEC forms [0.88]: NT 10-K and NT 10-Q, Form 15 and 25, shelf (S-3), 424B5, Item 3.02, S-8, further
// 8-K items (1.05, 2.05, 5.03), reverse split, correspondence (CORRESP, UPLOAD) and PX14A6G, plus the bear point on dilution.
// The lists are real excerpts from data.sec.gov/submissions (Apple, Super Micro Computer, Mullen Automotive and Bollinger Innovations
// under the same CIK, Dragonfly Energy, LogicMark), shortened to the columns and rows the parser reads (fetched 07.12.2026).
// Exception: section "synthetisch" (synthetic; Form 15 without takeover, Form 25 with and without listing filing) and the texts of the filings on
// the reverse split, because the documents at www.sec.gov could not be fetched with the plain user agent (403, nothing circumvented).
class Fassung088SecFormenTest {

    private val apple = """{"name":"Apple Inc.","filings":{"recent":{"accessionNumber":["0001354457-26-001062","0000320193-26-000026","0000320193-26-000020","0000320193-26-000013","0000320193-26-000006","0001096906-26-000136","0001354457-25-001138","0000320193-25-000079","0001140361-25-036313","0001140361-25-036310","0000320193-25-000073","0001354457-25-000451","0000320193-25-000057","0001096906-25-000152","0000320193-25-000008","0001096906-25-000100","0001140361-24-044880","0000320193-24-000123","0001140361-24-038403","0000320193-24-000081"],"filingDate":["2026-11-09","2026-11-03","2026-07-31","2026-05-01","2026-01-30","2026-01-22","2025-11-14","2025-10-31","2025-09-26","2025-09-26","2025-08-01","2025-05-22","2025-05-02","2025-02-13","2025-01-31","2025-01-29","2024-11-01","2024-11-01","2024-08-23","2024-08-02"],"form":["25-NSE","10-K","10-Q","10-Q","10-Q","PX14A6G","25-NSE","10-K","S-8","S-8","10-Q","25-NSE","10-Q","PX14A6G","10-Q","PX14A6G","S-3ASR","10-K","8-K","10-Q"],"items":["","","","","","","","","","","","","","","","","","","5.03,9.01",""],"primaryDocument":["xslF25X02/primary_doc.xml","aapl-20260926.htm","aapl-20260627.htm","aapl-20260328.htm","aapl-20251227.htm","nlpc_px14a6g.htm","xslF25X02/primary_doc.xml","aapl-20250927.htm","ef20049219_s8.htm","ef20049213_s8.htm","aapl-20250628.htm","xslF25X02/primary_doc.xml","aapl-20250329.htm","bowy_px14a6g.htm","aapl-20241228.htm","nlpc_px14a6g.htm","ny20033611x4_s3asr.htm","aapl-20240928.htm","ny20033611x2_8k.htm","aapl-20240629.htm"]}}}"""
    private val smci = """{"name":"Super Micro Computer, Inc.","filings":{"recent":{"accessionNumber":["0001375365-25-000007","0001375365-25-000006","0001375365-25-000005","0001375365-25-000004","0001375365-25-000003","0001375365-25-000002","0001375365-24-000045","0001375365-24-000042","0001375365-24-000039","0001375365-24-000035","0001375365-24-000033","0001375365-24-000031"],"filingDate":["2025-02-26","2025-02-25","2025-02-25","2025-02-25","2025-02-21","2025-02-11","2024-12-06","2024-11-20","2024-11-13","2024-09-30","2024-09-20","2024-08-30"],"form":["8-K","10-Q","10-Q","10-K","8-K","NT 10-Q","8-K","8-K","NT 10-Q","8-K","8-K","NT 10-K"],"items":["3.01,5.08,8.01,9.01","","","","1.01,2.03,3.02,9.01","","3.01,9.01","1.01,2.03,3.01,9.01","","1.01,2.03,3.03,5.03,9.01","3.01,9.01",""],"primaryDocument":["smci-20250221.htm","smci-20241231.htm","smci-20240930.htm","smci-20240630.htm","smci-20250220.htm","smci-form12bx25nt10xqx2024.htm","smci-20241206.htm","smci-20241114.htm","smci-form12bx25nt10xqx2024.htm","smci-20240927.htm","smci-20240917.htm","smci-form12bx25nt10xkx2024.htm"]}}}"""
    private val mullen = """{"name":"BOLLINGER INNOVATIONS, INC.","filings":{"recent":{"accessionNumber":["0000000000-25-007129","0001829126-25-004725","0000000000-25-006558","0001829126-25-004452","0001829126-25-004199","0001829126-25-004198","0001829126-25-004146","0001829126-25-003900","0001437749-25-017812","0001829126-25-003776","0001829126-25-003333","0001829126-25-002601","0001829126-25-002594","0001829126-25-002079","0000000000-25-002698","0001829126-25-001704","0001829126-25-001573","0001829126-25-001345","0001437749-25-004413","0001437749-25-004412","0001829126-25-001101","0001829126-25-001069","0001829126-25-001013","0001829126-25-000884","0001829126-25-000756","0001829126-25-000406","0001437749-25-001816","0001829126-25-000306","0001829126-25-000012","0001829126-24-008635","0001829126-24-008313","0001829126-24-008158","0001829126-24-007345","0001829126-24-007010","0000000000-24-011890","0001829126-24-006607","0001829126-24-006580","0001829126-24-006391","0001829126-24-006389","0001829126-24-006279","0001829126-24-006219","0000000000-24-010248","0001829126-24-006032","0001437749-24-026065","0001829126-24-005124","0000000000-24-008705","0001829126-24-004763","0001829126-24-004553","0000000000-24-007430","0001829126-24-003994","0001829126-24-003757","0001829126-24-003728","0000000000-24-006035","0001437749-24-016668","0001829126-24-003060"],"filingDate":["2025-07-07","2025-06-26","2025-06-23","2025-06-12","2025-06-04","2025-06-03","2025-06-02","2025-05-22","2025-05-20","2025-05-16","2025-05-02","2025-04-11","2025-04-11","2025-03-26","2025-03-12","2025-03-11","2025-03-07","2025-02-28","2025-02-19","2025-02-19","2025-02-19","2025-02-18","2025-02-14","2025-02-11","2025-02-06","2025-01-27","2025-01-24","2025-01-22","2025-01-02","2024-12-30","2024-12-13","2024-12-09","2024-11-07","2024-10-25","2024-10-24","2024-10-02","2024-10-01","2024-09-20","2024-09-20","2024-09-13","2024-09-11","2024-09-11","2024-08-30","2024-08-12","2024-07-31","2024-07-31","2024-07-12","2024-07-02","2024-07-01","2024-06-06","2024-05-24","2024-05-24","2024-05-24","2024-05-14","2024-05-06"],"form":["UPLOAD","CORRESP","UPLOAD","8-K","8-K","S-8","8-K","8-K","10-Q","NT 10-Q","8-K","S-8","8-K","S-8","UPLOAD","CORRESP","8-K","8-K","10-Q","10-Q","S-8","8-K","NT 10-Q","8-K","CORRESP","8-K","10-K","8-K","8-K","NT 10-K","8-K","8-K","CORRESP","8-K","UPLOAD","8-K","8-K","S-8","8-K","8-K","CORRESP","UPLOAD","8-K","10-Q","CORRESP","UPLOAD","8-K","CORRESP","UPLOAD","8-K","8-K","CORRESP","UPLOAD","10-Q","8-K"],"items":["","","","2.01,7.01,9.01","1.01,2.03,3.02,9.01","","3.03,5.03,7.01,8.01,9.01","1.01,2.03,3.02,5.02,5.07,8.01,9.01","","","1.01,3.03,8.01,9.01","","3.03,5.03,7.01,8.01,9.01","","","","1.01,2.03,3.02,8.01,9.01","3.01","","","","3.03,5.03,7.01,8.01,9.01","","1.01,2.03,3.02,3.03,9.01","","1.01,2.03,3.02,9.01","","3.01,7.01,9.01","1.01,2.03,3.02,8.01","","1.01,2.03,3.02","1.01,2.03,2.04,3.02","","3.02","","2.02,2.03,3.02,9.01","2.03,3.02","","3.01,3.03,5.03,7.01,8.01,9.01","3.02,5.02,5.07,8.01,9.01","","","3.02,8.01","","","","2.03,3.02,5.07","","","1.01,3.02,3.03,5.03,9.01","1.01,3.02,9.01","","","","1.01,3.03,5.03,9.01"],"primaryDocument":["filename1.pdf","filename1.htm","filename1.pdf","mullenautomotive_8k.htm","mullenautomotive_8k.htm","mullenautomotive_s8.htm","mullenautomotive_8k.htm","mullenautomotive_8k.htm","muln20250331_10q.htm","mullenautomotive_nt10q.htm","mullenautomotive_8k.htm","mullenautomotive_s8.htm","mullenautomotive_8k.htm","mullenautomotive_s8.htm","filename1.pdf","filename1.htm","mullenautomotive_8k.htm","mullenautomotive_8k.htm","muln20241231_10q.htm","muln20241231_10q.htm","mullenautomotive_s8.htm","mullenautomotive_8k.htm","mullenautomotive_nt10q.htm","mullenautomotive_8k.htm","filename1.htm","mullenautomotive_8k.htm","muln20240930_10k.htm","mullenautomotive_8k.htm","mullenautomotive_8k.htm","mullenautomotive_nt10k.htm","mullenautomotive_8k.htm","mullenautomotive_8k.htm","filename1.htm","mullenautomotive_8k.htm","filename1.pdf","mullenauto_8k.htm","mullenautomotive_8k.htm","mullenautomotive_s8.htm","mullenautomotive_8k.htm","mullenautomotive_8k.htm","filename1.htm","filename1.pdf","mullenautomotive_8k.htm","muln20240630c_10q.htm","filename1.htm","filename1.pdf","mullenautomotive_8k.htm","filename1.htm","filename1.pdf","mullenautomotive_8k.htm","mullenautomotive_8k.htm","filename1.htm","filename1.pdf","muln20240331_10q.htm","mullenautomotive_8k.htm"]}}}"""
    private val bollinger = """{"name":"BOLLINGER INNOVATIONS, INC.","filings":{"recent":{"accessionNumber":["0001829126-25-009442","0001829126-25-008053","0001829126-25-007611"],"filingDate":["2025-11-26","2025-10-10","2025-09-23"],"form":["8-K","8-K","8-K"],"items":["2.05,8.01","3.01,5.03,7.01,9.01","1.01,2.03,3.02,3.03,5.03,7.01,8.01,9.01"],"primaryDocument":["bollingerinnovations_8k.htm","bollingerinnovations_8k.htm","bollingerinnovations_8k.htm"]}}}"""
    private val dragon = """{"name":"Dragonfly Energy Holdings Corp.","filings":{"recent":{"accessionNumber":["0001493152-26-053516","0001493152-26-051865","0001493152-26-048247","0001493152-26-046260","0001493152-26-045583","0001493152-26-039715","0001493152-26-037994","0001493152-26-035543","0001493152-26-027716","0001493152-26-023103","0001493152-26-013635","0001493152-26-009146","0001493152-26-004480","0001493152-25-028282","0001493152-25-024088","0001493152-25-023502","0001493152-25-020907","0001493152-25-018691","0001493152-25-018315","0001493152-25-018224","0001493152-25-017098","0001493152-25-017002","0001493152-25-011982","0001641172-25-021577","0001641172-25-021358","0001641172-25-020360","0001641172-25-017928","0001641172-25-015095","0000000000-22-012841","0001104659-22-118546","0000000000-22-011798","0001104659-22-107212","0001354457-22-000562","0001104659-22-106961","0001104659-22-106365","0001104659-22-105104","0001104659-22-104209","0001104659-22-104081","0001104659-22-103152","0001104659-22-101259","0001104659-22-100311","0001104659-22-100026","0000000000-22-010030","0001104659-22-099734","0001104659-22-099334","0000000000-22-009836","0001104659-22-098612","0001104659-22-097910","0001104659-22-096918","0001104659-22-096694","0000000000-22-009243","0001104659-22-092218","0001410578-22-002579","0001104659-22-089575","0001104659-22-089572","0001104659-22-089140","0001104659-22-088679","0001104659-22-087385","0001104659-22-087039","0001104659-22-086794","0001104659-22-086782","0000000000-22-008171","0001104659-22-085195","0001104659-22-085086"],"filingDate":["2026-11-20","2026-11-13","2026-10-23","2026-10-08","2026-10-02","2026-08-21","2026-08-14","2026-07-31","2026-06-08","2026-05-14","2026-03-30","2026-03-06","2026-01-30","2025-12-18","2025-11-18","2025-11-14","2025-11-05","2025-10-20","2025-10-16","2025-10-16","2025-10-06","2025-10-06","2025-08-14","2025-07-30","2025-07-29","2025-07-21","2025-07-07","2025-06-13","2022-11-29","2022-11-14","2022-10-28","2022-10-11","2022-10-07","2022-10-07","2022-10-05","2022-10-03","2022-09-29","2022-09-29","2022-09-27","2022-09-20","2022-09-15","2022-09-14","2022-09-14","2022-09-13","2022-09-13","2022-09-09","2022-09-09","2022-09-06","2022-09-01","2022-08-31","2022-08-26","2022-08-17","2022-08-15","2022-08-12","2022-08-11","2022-08-11","2022-08-10","2022-08-08","2022-08-08","2022-08-08","2022-08-05","2022-08-03","2022-08-02","2022-08-02"],"form":["S-3","10-Q","8-K","8-K","8-K","8-K","10-Q","8-K","8-K","10-Q","10-K","S-8","424B5","8-K","S-8","10-Q","8-K","8-K","424B5","424B5","424B5","424B5","10-Q","424B5","424B5","8-K","8-K","8-K","UPLOAD","10-Q","UPLOAD","8-K","25-NSE","425","425","425","425","425","425","425","CORRESP","CORRESP","UPLOAD","CORRESP","425","UPLOAD","425","425","425","CORRESP","UPLOAD","425","10-Q","425","CORRESP","425","425","425","425","425","8-K","UPLOAD","425","425"],"items":["","","3.01","3.03,5.03,9.01","1.01,2.03,3.03,9.01","3.01","","1.01,2.03,3.02,7.01,9.01","5.03,9.01","","","","","3.03,5.03,9.01","","","1.01,3.02,5.03,9.01","1.01,3.02,9.01","","","","","","","","1.01,3.02,7.01,9.01","3.01","3.01","","","","1.01,2.01,3.02,3.03,4.01,5.01,5.02,5.03,5.05,5.06,9.01","","","","","","","","","","","","","","","","","","","","","","","","","","","","","1.01,5.03,5.07,9.01","","",""],"primaryDocument":["forms-3.htm","form10-q.htm","form8-k.htm","form8-k.htm","form8-k.htm","form8-k.htm","form10-q.htm","form8-k.htm","form8-k.htm","form10-q.htm","form10-k.htm","forms-8.htm","form424b5.htm","form8-k.htm","forms-8.htm","form10-q.htm","form8-k.htm","form8-k.htm","form424b5.htm","form424b5.htm","form424b5.htm","form424b5.htm","form10-q.htm","form424b5.htm","form424b5.htm","form8-k.htm","form8-k.htm","form8-k.htm","filename1.pdf","dfli-20220630x10q.htm","filename1.pdf","tm2222125d3_8k.htm","xslF25X02/primary_doc.xml","tm2227769d1_8k.htm","tm2227395d1_8k.htm","tm2227249d1_8k.htm","tm2226976d1_8k.htm","tm2226768d1_425.htm","tm2226695d1_425.htm","tm2226242d1_425.htm","filename1.htm","filename1.htm","filename1.pdf","filename1.htm","tm2225702d1_425.htm","filename1.pdf","tm2225510d1_425.htm","tm2225251d1_8k.htm","tm2224950d1_425.htm","filename1.htm","filename1.pdf","tm2223735d1_425.htm","cntq-20220630x10q.htm","tm2222927d1_8k.htm","filename1.htm","tm2223171d1_425.htm","tm2223065-2_425.htm","tm2222796d1_8k.htm","tm2222796d2_425.htm","tm2222706d1_425.htm","tm2222711d1_8k.htm","filename1.pdf","tm2222387-2_425.htm","tm2222387-1_425.htm"]}}}"""
    private val logic = """{"name":"LogicMark, Inc.","filings":{"recent":{"accessionNumber":["0001213900-26-109852","0001213900-26-109112","0001213900-26-092906","0001213900-26-091543","0001213900-26-090432","0001213900-26-089426","0001213900-26-084707"],"filingDate":["2026-10-15","2026-10-13","2026-08-24","2026-08-19","2026-08-17","2026-08-14","2026-08-03"],"form":["15-12G","8-K","DEFM14A","10-Q","NT 10-Q","SC 13E3","425"],"items":["","2.01,3.03,5.01,5.02,5.03,9.01","","","","",""],"primaryDocument":["ea0308102-1512g_logicmark.htm","ea0308260-8k_logic.htm","ea0302962-defm14a_logicmark.htm","ea0299619-10q_logic.htm","ea0302310-nt10k_logicmark.htm","ea0301878-sc13e3_logic.htm","ea0300342-8k425_logicmar.htm"]}}}"""

    // List up to the reference date, as it was available then (later rows of the excerpts are dropped)
    private fun listOfItems(json: String, heute: LocalDate) = AchtK.messagesOf(json).filter { it.eingang <= heute.toString() }

    private fun warningStrength(json: String, heute: LocalDate, details: Map<String, AchtK.Detail> = emptyMap()) =
        AchtK.warningFlagsCard(listOfItems(json, heute), heute, emptyMap(), details)

    private fun kindFor(w: List<AchtK.Warnzeichen>, a: Art) = w.filter { it.art == a }

    // ------------------------------------------------------------ Apple: no warning signs

    @Test
    fun appleHasNothingDespite25NseAndPx14a6g() {
        val heute = LocalDate.of(2026, 12, 7)
        val w = warningStrength(apple, heute)
        // 25-NSE (bonds) without accompanying listing filing: no warning sign
        assertTrue(w.toString(), w.isEmpty())
        assertEquals(0, AchtK.countOf(w))
        val z = AchtK.extrasOf(listOfItems(apple, heute), heute)
        assertEquals(1, z.px)
        assertEquals("2026-01-22", z.pxLetzte?.eingang)
        assertEquals(0, z.briefe)
    }

    @Test
    fun appleRoutineDoesNotCount() {
        // End of 2024: amendment of the articles (8-K 5.03) and S-3ASR are there but do not count
        val heute = LocalDate.of(2025, 1, 10)
        val w = warningStrength(apple, heute)
        assertEquals(setOf(Art.SATZUNG, Art.SHELF), w.map { it.art }.toSet())
        assertEquals(0, AchtK.countOf(w))
        assertEquals(0, AchtK.severeCount(w))
        assertTrue(kindFor(w, Art.SHELF).single().detail!!.routine)
    }

    // ------------------------------------------------------------ Super Micro: late reports

    @Test
    fun superMicroLateReports() {
        val heute = LocalDate.of(2025, 3, 1)
        val w = warningStrength(smci, heute)
        val nt = kindFor(w, Art.VERSPAETET)
        assertEquals(listOf("2025-02-11", "2024-11-13", "2024-08-30"), nt.map { it.tag })
        // NT 10-Q of 11.2.2025: the 10-Q came on 25.2. (within 35 days)
        assertTrue(nt[0].detail!!.nachgereicht)
        assertFalse(nt[0].detail!!.ernst)
        // NT 10-Q of 13.11.2024 and NT 10-K of 30.8.2024: the report only came on 25.2.2025
        assertFalse(nt[1].detail!!.nachgereicht)
        assertTrue(nt[1].detail!!.ernst)
        assertTrue(nt[2].detail!!.ernst)
        assertEquals("NT 10-K", nt[2].detail!!.form)
        assertTrue(AchtK.isSevere(nt[2]))
        assertFalse(AchtK.isSevere(nt[0]))
        // severe: four listing filings (3.01) and two missing reports
        assertEquals(6, AchtK.severeCount(w))
        // Private placement (8-K 3.02) is one row with number
        val p = kindFor(w, Art.PRIVATPLATZIERUNG).single()
        assertEquals(1, p.detail!!.anzahl)
        // Articles filing without read text: articles, does not count
        assertEquals(1, kindFor(w, Art.SATZUNG).size)
        assertFalse(AchtK.countsMetric(kindFor(w, Art.SATZUNG).single()))
    }

    @Test
    fun ntWithoutReportSeriousAfterDeadlineNotBefore() {
        // Mullen: NT 10-Q of 16.5.2025, the 10-Q came on 20.5.2025
        val heute = LocalDate.of(2025, 7, 10)
        val w = warningStrength(mullen, heute)
        val nt = kindFor(w, Art.VERSPAETET)
        assertEquals(listOf("2025-05-16", "2025-02-14", "2024-12-30"), nt.map { it.tag })
        assertTrue(nt.all { it.detail!!.nachgereicht && !it.detail!!.ernst })
        // Shortly after the NT without report: not serious yet (grace period running)
        val frueh = AchtK.formWarnings(listOfItems(mullen, LocalDate.of(2025, 5, 18)).filter { it.accession != "0001437749-25-017812" }, LocalDate.of(2025, 5, 18))
        val ntFrueh = frueh.single { it.art == Art.VERSPAETET && it.tag == "2025-05-16" }
        assertFalse(ntFrueh.detail!!.nachgereicht)
        assertFalse(ntFrueh.detail!!.ernst)
    }

    // ------------------------------------------------------------ Mullen: reverse split, private placement, employee shares

    @Test
    fun reverseSplitFromReadCharterFiling() {
        val heute = LocalDate.of(2025, 7, 10)
        val details = mapOf(
            AchtK.detailKey("0001829126-25-004146", Art.SATZUNG) to AchtK.Detail(reverse = true, umkehr = 10),
            AchtK.detailKey("0001829126-25-002594", Art.SATZUNG) to AchtK.Detail(),
        )
        val w = warningStrength(mullen, heute, details)
        val rs = kindFor(w, Art.REVERSE_SPLIT)
        assertEquals(listOf("2025-06-02"), rs.map { it.tag })
        assertTrue(AchtK.countsMetric(rs.single()))
        assertFalse(AchtK.isSevere(rs.single()))
        // the read filing without consolidation remains an amendment of the articles, unread ones too
        val satz = kindFor(w, Art.SATZUNG).map { it.tag }
        assertTrue("2025-04-11" in satz && "2025-02-18" in satz)
        assertFalse("2025-06-02" in satz)
    }

    @Test
    fun privatePlacementsAreOneRowWithCount() {
        val heute = LocalDate.of(2025, 7, 10)
        val w = warningStrength(mullen, heute)
        val p = kindFor(w, Art.PRIVATPLATZIERUNG).single()
        assertEquals(14, p.detail!!.anzahl)
        assertTrue(AchtK.countsMetric(p))
        // S-8: routine, does not count
        val s8 = kindFor(w, Art.MITARBEITERAKTIEN).single()
        assertEquals("2025-06-03", s8.tag)
        assertFalse(AchtK.countsMetric(s8))
    }

    @Test
    fun correspondenceAndLastLetter() {
        val heute = LocalDate.of(2025, 7, 10)
        val z = AchtK.extrasOf(listOfItems(mullen, heute), heute)
        assertEquals(8, z.corresp)
        assertEquals(8, z.upload)
        assertEquals(16, z.briefe)
        assertEquals("2025-07-07", z.brief?.eingang)
        assertEquals("UPLOAD", z.brief?.form)
    }

    @Test
    fun restructuringFromItem205() {
        val heute = LocalDate.of(2025, 12, 1)
        val w = warningStrength(bollinger, heute)
        val u = kindFor(w, Art.RESTRUKTURIERUNG)
        assertEquals(listOf("2025-11-26"), u.map { it.tag })
        assertTrue(AchtK.countsMetric(u.single()))
    }

    // ------------------------------------------------------------ Dragonfly: shelf, 424B5, delisting in the merger

    @Test
    fun end2022MergerDelistingDoesNotCount() {
        // 25-NSE of 7.10.2022 belongs to the completion of the merger (8-K 2.01 and 5.01 of 11.10.2022): no warning sign
        val w = warningStrength(dragon, LocalDate.of(2022, 12, 1))
        assertTrue(kindFor(w, Art.ABMELDUNG).isEmpty())
    }

    @Test
    fun dragonflyCapitalIncreases() {
        val heute = LocalDate.of(2026, 12, 7)
        val w = warningStrength(dragon, heute)
        val shelf = kindFor(w, Art.SHELF).single()
        assertEquals("2026-11-20", shelf.tag)
        assertEquals("S-3", shelf.detail!!.form)
        assertTrue(AchtK.countsMetric(shelf))
        val ang = kindFor(w, Art.AKTIENANGEBOT).single()
        assertEquals(1, ang.detail!!.anzahl)
        assertTrue(AchtK.countsMetric(ang))
        assertEquals(1, kindFor(w, Art.PRIVATPLATZIERUNG).single().detail!!.anzahl)
        assertEquals(3, AchtK.capitalFilingCount(w, heute))
        // S-8 of the last twelve months: routine
        assertFalse(AchtK.countsMetric(kindFor(w, Art.MITARBEITERAKTIEN).single()))
        // 8-K 3.01 remain delisting indications (severe)
        assertEquals(4, kindFor(w, Art.DELISTING).size)
    }

    // ------------------------------------------------------------ LogicMark: Form 15 after takeover

    @Test
    fun form15AfterAcquisitionDoesNotCount() {
        val heute = LocalDate.of(2026, 12, 7)
        val w = warningStrength(logic, heute)
        assertTrue(kindFor(w, Art.ABMELDUNG).isEmpty())
        // NT 10-Q of 17.8.2026, the 10-Q came on 19.8.
        val nt = kindFor(w, Art.VERSPAETET).single()
        assertTrue(nt.detail!!.nachgereicht)
    }

    // ------------------------------------------------------------ synthetic: Form 15 and 25

    private fun synthFiling(vararg zeilen: Triple<String, String, String>): List<AchtK.Meldung> =
        zeilen.mapIndexed { i, (tag, form, items) ->
            AchtK.Meldung("0000000000-26-%06d".format(i), form, tag, items.split(',').filter { it.isNotEmpty() }.toSet(), "x.htm")
        }

    @Test
    fun form15WithoutFurtherReportsIsSevereWarning() {
        val heute = LocalDate.of(2026, 12, 7)
        val liste = synthFiling(Triple("2026-09-01", "15-12G", ""), Triple("2026-05-01", "10-Q", ""))
        val w = AchtK.formWarnings(liste, heute)
        assertEquals(listOf(Art.ABMELDUNG), w.map { it.art })
        assertTrue(AchtK.isSevere(w.single()) && AchtK.countsMetric(w.single()))
        // If the company keeps reporting afterwards (10-K after more than 30 days), Form 15 concerned only one class of security
        val weiter = synthFiling(Triple("2026-11-01", "10-K", ""), Triple("2026-09-01", "15-12G", ""))
        assertTrue(AchtK.formWarnings(weiter, heute).isEmpty())
    }

    @Test
    fun form25CountsOnlyWithListingFiling() {
        val heute = LocalDate.of(2026, 12, 7)
        val ohne = synthFiling(Triple("2026-09-01", "25-NSE", ""))
        assertTrue(AchtK.formWarnings(ohne, heute).isEmpty())
        val mit = synthFiling(Triple("2026-09-01", "25-NSE", ""), Triple("2026-08-28", "8-K", "3.01,9.01"))
        assertEquals(listOf(Art.ABMELDUNG), AchtK.formWarnings(mit, heute).map { it.art })
        // 25-NSE and Form 25 within 45 days are one case
        val doppelt = synthFiling(Triple("2026-09-10", "25", ""), Triple("2026-09-01", "25-NSE", ""), Triple("2026-08-28", "8-K", "3.01"))
        assertEquals(1, AchtK.formWarnings(doppelt, heute).size)
    }

    @Test
    fun largeCompanyWithFewOfferingsDoesNotCount() {
        val heute = LocalDate.of(2026, 12, 7)
        val grosse = synthFiling(Triple("2026-03-01", "424B5", ""), Triple("2026-02-01", "424B5", ""), Triple("2025-12-20", "S-3ASR", ""))
        val a = AchtK.formWarnings(grosse, heute).single { it.art == Art.AKTIENANGEBOT }
        assertFalse(AchtK.countsMetric(a))
        val viele = synthFiling(Triple("2026-04-01", "424B5", ""), Triple("2026-03-01", "424B5", ""), Triple("2026-02-01", "424B5", ""), Triple("2025-12-20", "S-3ASR", ""))
        assertTrue(AchtK.countsMetric(AchtK.formWarnings(viele, heute).single { it.art == Art.AKTIENANGEBOT }))
    }

    @Test
    fun types8kWithNewItems() {
        val m = AchtK.Meldung("a", "8-K", "2026-01-01", setOf("1.05", "2.05", "5.03", "3.02", "9.01"), "x.htm")
        assertEquals(setOf(Art.CYBER, Art.RESTRUKTURIERUNG, Art.SATZUNG, Art.PRIVATPLATZIERUNG), AchtK.kindsOf(m).toSet())
        val c = AchtK.Meldung("b", "8-K", "2026-01-01", setOf("1.05"), "x.htm")
        val w = AchtK.warningFlagsCard(listOf(c), LocalDate.of(2026, 6, 1), emptyMap())
        assertEquals(listOf(Art.CYBER), w.map { it.art })
        assertTrue(AchtK.countsMetric(w.single()))
    }

    // ------------------------------------------------------------ Text of an articles filing (synthetic)

    private fun html(vararg absaetze: String) = "<html><body>" + absaetze.joinToString("") { "<p>$it</p>" } + "</body></html>"

    @Test
    fun reverseSplitFromText() {
        val d = AchtKDetail.parseBylawChange(html(
            "Item 3.03 Material Modification to Rights of Security Holders.",
            "Item 5.03 Amendments to Articles of Incorporation or Bylaws; Change in Fiscal Year.",
            "On June 2, 2025, the Company filed a Certificate of Amendment to effect a 1-for-10 reverse stock split of its issued and outstanding common stock.",
        ))
        assertTrue(d.reverse)
        assertEquals(10, d.umkehr)
        val w = AchtKDetail.parseBylawChange(html("Item 5.03 Amendments to Articles of Incorporation or Bylaws; Change in Fiscal Year.", "The Board approved a one-for-twenty-five reverse split of the common shares."))
        assertTrue(w.reverse)
        assertEquals(25, w.umkehr)
        val ohneZahl = AchtKDetail.parseBylawChange(html("Item 5.03 Amendments to Articles of Incorporation or Bylaws; Change in Fiscal Year.", "The Company effected a reverse stock split at a ratio to be set by the Board."))
        assertTrue(ohneZahl.reverse)
        assertEquals(0, ohneZahl.umkehr)
    }

    @Test
    fun charterWithoutConsolidationIsNoReverseSplit() {
        assertFalse(AchtKDetail.parseBylawChange(html("Item 5.03 Amendments to Articles of Incorporation or Bylaws; Change in Fiscal Year.", "The Board amended Section 2.2 of the Bylaws to change the number of directors.")).reverse)
        assertFalse(AchtKDetail.parseBylawChange(html("Item 5.03 Amendments to Articles of Incorporation or Bylaws; Change in Fiscal Year.", "The Company effected a 2-for-1 forward stock split.")).reverse)
    }

    // ------------------------------------------------------------ Dilution in the balance

    private fun pointsOf(f: BullBear.Fakten) = BullBear.evaluate(f, emptyList(), 0L)

    @Test
    fun sharpShareCountRiseIsBearPoint() {
        val p = pointsOf(BullBear.Fakten(aktienPlus = 6.2)).single { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG }
        assertEquals(BullBear.Seite.BEAR, p.seite)
        assertEquals(6.2, p.werte[0], 1e-9)
        assertTrue(pointsOf(BullBear.Fakten(aktienPlus = 4.0)).none { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG })
        // with a registered capital measure from as little as 3 %
        assertTrue(pointsOf(BullBear.Fakten(aktienPlus = 4.0, kapitalMeldungen = 2)).any { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG })
        assertTrue(pointsOf(BullBear.Fakten(aktienPlus = 2.9, kapitalMeldungen = 2)).none { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG })
        assertTrue(pointsOf(BullBear.Fakten(aktienPlus = -3.0, kapitalMeldungen = 2)).none { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG })
        assertTrue(pointsOf(BullBear.Fakten()).none { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG })
        // Banks build up capital, that is part of the business there
        assertTrue(pointsOf(BullBear.Fakten(aktienPlus = 9.0, branche = "Financial Services", industrie = "Banks - Regional")).none { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG })
    }

    @Test
    fun dilutionReplacesCapitalIncreaseHeadlines() {
        val f = BullBear.Fakten(aktienPlus = 8.0)
        assertTrue(BullBear.Thema.KAPITALERHOEHUNG in BullBear.duplicateTopics(setOf(BullBear.Kennzahl.VERWAESSERUNG), f))
        assertTrue(BullBear.Thema.KAPITALERHOEHUNG !in BullBear.duplicateTopics(emptySet(), f))
    }

    @Test
    fun warningTopicsKnowNewSevereTypes() {
        assertEquals(setOf(BullBear.Thema.BILANZ, BullBear.Thema.PLEITE), BullBear.warningTopics(listOf("VERSPAETET", "ABMELDUNG")))
    }

    @Test
    fun shareIncreaseFromCapitalUse() {
        val e = Kapitalverwendung.Ergebnis(
            listOf(Kapitalverwendung.Jahr("2024-12-31", aktienPct = 1.0), Kapitalverwendung.Jahr("2025-12-31", aktien = 120.0, aktienPct = 7.5)), null, null,
        )
        assertEquals(7.5, Kapitalverwendung.shareIncrease(e, LocalDate.of(2026, 6, 1))!!, 1e-9)
        // The fiscal year lies more than 18 months back
        assertNull(Kapitalverwendung.shareIncrease(e, LocalDate.of(2027, 8, 1)))
        assertNull(Kapitalverwendung.shareIncrease(Kapitalverwendung.Ergebnis(listOf(Kapitalverwendung.Jahr("2025-12-31", rueckkauf = 5.0)), null, null), LocalDate.of(2026, 6, 1)))
    }

    // ------------------------------------------------------------ Texts

    @Test
    fun everyNewTypeHasTitleAndExplanationBothLanguages() {
        for (a in Art.entries.filter { it.neu }) {
            for (de in listOf(true, false)) {
                assertNotNull("${a.name} Titel $de", AchtK088Texte.kindFor(de, a.name))
                assertNotNull("${a.name} Erklaerung $de", AchtK088Texte.eightKExplanation(de, a.name))
            }
        }
        assertEquals(AchtK088Texte.keyOf(true).size, AchtK088Texte.keyOf(false).size)
        assertTrue(AchtK088Texte.metricOf(true, "VERWAESSERUNG", listOf("+6,2 %", "0"))!!.contains("6,2"))
        assertTrue(AchtK088Texte.metricOf(false, "VERWAESSERUNG", listOf("+6.2%", "2"))!!.contains("2 filings"))
    }

    @Test
    fun secondLineNamesReportAndStatus() {
        assertEquals("Jahresbericht (10-K): bisher nicht eingereicht", AchtK088Texte.eightKDetail(true, "VERSPAETET", "NT 10-K", 0, false, true, 0))
        assertEquals("Quartalsbericht (10-Q): nachgereicht", AchtK088Texte.eightKDetail(true, "VERSPAETET", "NT 10-Q", 0, true, false, 0))
        assertEquals("Quarterly report (10-Q): grace period running", AchtK088Texte.eightKDetail(false, "VERSPAETET", "NT 10-Q", 0, false, false, 0))
        assertEquals("Zusammenlegung 1 zu 10", AchtK088Texte.eightKDetail(true, "REVERSE_SPLIT", "", 0, false, false, 10))
        assertNull(AchtK088Texte.eightKDetail(true, "REVERSE_SPLIT", "", 0, false, false, 0))
        assertEquals("14 Meldungen (Item 3.02) in 12 Monaten", AchtK088Texte.eightKDetail(true, "PRIVATPLATZIERUNG", "3.02", 14, false, false, 0))
    }
}
