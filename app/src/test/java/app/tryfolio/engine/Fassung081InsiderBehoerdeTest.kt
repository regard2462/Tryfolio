package app.tryfolio.engine

import app.tryfolio.market.EuInsider
import app.tryfolio.market.InsiderBehoerde
import app.tryfolio.market.InsiderEuropa
import app.tryfolio.market.InsiderQuellen
import app.tryfolio.market.InsiderWelt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Version 0.81: insider filings at the authority of the home state (MAR Art. 19) and new readers for Norway (Newsweb),
// Belgium (FSMA) and Brazil (CVM). The responses are shortened; structure and values come from real fetches of 14.11.2026.
class Fassung081InsiderBehoerdeTest {

    // ------------------------------------------------------------ home state

    @Test fun domicileFromIsinGleifCatalog() {
        assertEquals("DK", InsiderBehoerde.domicileCountry("NOVC.F", "DK0062498333"))
        assertEquals("GB", InsiderBehoerde.domicileCountry("X", "JE00B4T3BW64"))
        // registry locations count only after GLEIF and catalog
        assertEquals("CN", InsiderBehoerde.domicileCountry("X", "KYG0000000A1", gleifLand = "CN"))
        assertEquals("CY", InsiderBehoerde.domicileCountry("FRO.OL", "BMG3682E1921", katalogLand = "CY"))
        assertEquals("BM", InsiderBehoerde.domicileCountry("X", "BMG3682E1921"))
        // depositary receipt with US ISIN: the country of the catalog applies
        assertEquals("CN", InsiderBehoerde.domicileCountry("BABA", "US01609W1027", katalogLand = "CN"))
        assertEquals("US", InsiderBehoerde.domicileCountry("AAPL.DE", "US0378331005", katalogLand = "US"))
        // GLEIF before catalog
        assertEquals("IE", InsiderBehoerde.domicileCountry("X", "", katalogLand = "US", gleifLand = "ie"))
        assertNull(InsiderBehoerde.domicileCountry("X", "XS1234567890"))
        assertNull(InsiderBehoerde.domicileCountry("X", ""))
    }

    @Test fun secondaryListingsGetHomeAuthority() {
        // Danish company in Frankfurt and Dutch one in Paris
        assertEquals("DK", InsiderWelt.placeOffset("NOVC.F", "DK0062498333", "", "")?.first)
        assertNull(InsiderWelt.placeOffset("ASML.PA", "NL0010273215", "", ""))
        // Swedish company in Helsinki: Swedish register, no Finnish card
        assertNull(InsiderWelt.placeOffset("ABC.HE", "SE0000108656", "", ""))
        // Finnish company in Stockholm (Nordea): Finnish authority
        assertEquals("FI", InsiderWelt.placeOffset("NDA-SE.ST", "FI4000297767", "", "")?.first)
        // US stocks with .DE belong to the SEC, not to a European card
        assertNull(InsiderWelt.placeOffset("AAPL.DE", "US0378331005", "US", ""))
        assertNull(InsiderWelt.placeOffset("SAP.DE", "DE0007164600", "DE", ""))
        // Luxembourg ISIN in Amsterdam
        assertEquals("LU", InsiderWelt.placeOffset("MT.AS", "LU1598757687", "", "")?.first)
        // catalog country without ISIN
        assertEquals("DK", InsiderWelt.placeOffset("NOVO-B.CO", "", "DK", "")?.first)
        // the identifier comes from the exchange suffix if it belongs to the home state
        assertEquals("DK" to "NOVO-B", InsiderWelt.placeOffset("NOVO-B.CO", "DK0062498333", "", ""))
        assertEquals("DK" to "NVO", InsiderWelt.placeOffset("NVO.F", "DK0062498333", "", ""))
    }

    @Test fun depositaryReceiptsKeepHomeExchange() {
        assertEquals("HK" to "9988", InsiderWelt.placeOffset("BABA", "US01609W1027", "CN", ""))
        assertEquals("IN" to "INFY", InsiderWelt.placeOffset("INFY", "US4567881085", "", ""))
        assertEquals("BR", InsiderWelt.placeOffset("ITUB", "US4655621062", "BR", "")?.first)
        // without home state the exchange suffix stays
        assertEquals("IN" to "RELIANCE", InsiderWelt.placeOffset("RELIANCE.NS", "", "", ""))
    }

    @Test fun newCountries() {
        assertEquals("NO" to "KOG", InsiderWelt.placeOffset("KOG.OL", "NO0003043309", "", ""))
        assertEquals("BE" to "ABI", InsiderWelt.placeOffset("ABI.BR", "BE0974293251", "", ""))
        assertEquals("BR" to "PETR4", InsiderWelt.placeOffset("PETR4.SA", "", "", ""))
        assertTrue("NO" in InsiderEuropa.LAENDER && "BE" in InsiderEuropa.LAENDER)
        assertEquals("NO", InsiderEuropa.exchangeOf("KOG.OL")?.first)
        // an Oslo stock based in Cyprus gets the authority of the home state
        assertEquals("CY", InsiderWelt.placeOffset("FRO.OL", "BMG3682E1921", "CY", "")?.first)
    }

    // chain of authorities: home state first, then the exchange suffix
    @Test fun authorityChain() {
        // Frontline: based in Cyprus, listed in Oslo
        assertEquals(listOf("CY", "NO"), InsiderWelt.candidatesFor("FRO.OL", "BMG3682E1921", "CY", "").map { it.first })
        // home and exchange identical: one entry
        assertEquals(listOf("NO" to "KOG"), InsiderWelt.candidatesFor("KOG.OL", "NO0003043309", "", ""))
        // home state without source: only the exchange
        assertEquals(listOf("NO"), InsiderWelt.candidatesFor("XYZ.OL", "", "CN", "").map { it.first })
        // national register and SEC: no chain
        assertEquals(emptyList<Pair<String, String>>(), InsiderWelt.candidatesFor("ASML.AS", "NL0010273215", "", ""))
        assertEquals(emptyList<Pair<String, String>>(), InsiderWelt.candidatesFor("AAPL", "US0378331005", "US", ""))
    }

    // SEC for US stocks with foreign suffix
    @Test fun usTickerWithForeignSuffix() {
        assertEquals("AAPL", InsiderBehoerde.usTicker("AAPL.DE", "US0378331005"))
        assertEquals("MSFT", InsiderBehoerde.usTicker("MSF.F", "US5949181045", notierung = "msft"))
        assertEquals("AAPL", InsiderBehoerde.usTicker("AAPL.MI", "", katalogLand = "US"))
        // without suffix, other domicile, depositary receipt, class share and unknown domicile
        assertNull(InsiderBehoerde.usTicker("AAPL", "US0378331005"))
        assertNull(InsiderBehoerde.usTicker("ENI.MI", "IT0003132476"))
        assertNull(InsiderBehoerde.usTicker("BABA.DE", "US01609W1027", katalogLand = "CN"))
        assertNull(InsiderBehoerde.usTicker("BRK-B.DE", "US0846707026"))
        assertNull(InsiderBehoerde.usTicker("ZAL.DE", ""))
    }

    // countries without an open interface: link to the filing page
    @Test fun linksForMoreCountries() {
        assertEquals("AT", InsiderWelt.browserOnlyLink("ANDR.VI", "AT0000730007"))
        assertEquals("TW", InsiderWelt.browserOnlyLink("2330.TW", ""))
        assertEquals("SG", InsiderWelt.browserOnlyLink("D05.SI", "SG1L01001701"))
        assertEquals("ZA", InsiderWelt.browserOnlyLink("NPN.JO", ""))
        assertEquals("PL", InsiderWelt.browserOnlyLink("PKO.WA", "PLPKO0000016"))
        assertEquals("PT", InsiderWelt.browserOnlyLink("EDP.LS", ""))
        assertEquals("GR", InsiderWelt.browserOnlyLink("OPAP.AT", ""))
        // Ireland only for stocks in Dublin; Irish ISIN of a US stock stays without link
        assertEquals("IE", InsiderWelt.browserOnlyLink("RYA.IR", "IE00BYTBXV33"))
        assertNull(InsiderWelt.browserOnlyLink("ACN", "IE00B4BNMY34"))
        assertTrue(InsiderWelt.NUR_BROWSER.values.all { it.startsWith("https://") })
    }

    // ------------------------------------------------------------ Norway

    private val obEmittenten = """{"header":{"result.val":0,"http.code":200,"result.text":"OK"},"data":{"issuers":[
        {"issuerId":12720,"id":"2020","symbol":"2020","issuerSign":"2020","name":"2020 Bulkers Ltd.","isActive":1},
        {"issuerId":8380,"id":"TFSO","symbol":"TFSO","issuerSign":"TFSO","name":"24Seven Technology Group ASA","isActive":0},
        {"issuerId":2331,"id":"KOG","symbol":"KOG","issuerSign":"KOG","name":"Kongsberg Gruppen ASA","isActive":1}]}}"""

    private val obListe = """{"header":{"result.val":0,"http.code":200,"result.text":"OK"},"data":{"messages":[
        {"id":686515,"messageId":686515,"newsId":639112,"title":"Mandatory notification of trade of primary insiders","category":[{"id":1102,"category_no":"MELDEPLIKTIG HANDEL FOR PRIMÆRINNSIDERE","category_en":"MANAGERS’ TRANSACTION"}],"markets":["XOSL"],"issuerId":2331,"correctionForMessageId":0,"correctedByMessageId":0,"issuerSign":"KOG","issuerName":"Kongsberg Gruppen ASA","publishedTime":"2026-11-13T16:00:00.000Z","test":false,"numbAttachments":1},
        {"id":686400,"messageId":686400,"title":"Alt","issuerId":2331,"correctionForMessageId":0,"correctedByMessageId":686516,"issuerSign":"KOG","issuerName":"Kongsberg Gruppen ASA","publishedTime":"2026-11-12T10:00:00.000Z"}]}}"""

    private val obMeldung = """{"header":{"result.val":0},"data":{"message":{"id":686515,"messageId":686515,"title":"Mandatory notification of trade of primary insiders",
        "body":"Espen Lühr, primary insider ... has on 13 November 2026 sold 30 shares in the company at a price of NOK 341.00 per share.",
        "issuerId":2331,"issuerSign":"KOG","issuerName":"Kongsberg Gruppen ASA","publishedTime":"2026-11-13T16:00:00.000Z","numbAttachments":1,
        "attachments":[{"id":336496,"name":"stock exchange announcement.pdf"},{"id":336497,"name":"bild.png"}]}}}"""

    @Test fun parsesNorway() {
        val firmen = InsiderEuropa.parseObIssuers(obEmittenten)
        assertEquals(listOf("12720", "2331"), firmen.map { it.first })
        assertEquals("KOG", firmen.last().second)
        val liste = InsiderEuropa.parseObList(obListe)
        assertEquals(1, liste.size)
        assertEquals("686515", liste[0].id)
        assertEquals("2026-11-13", liste[0].tag)
        assertEquals("Kongsberg Gruppen ASA", liste[0].firma)
        assertEquals(listOf("336496"), InsiderEuropa.parseObAttachments(obMeldung))
        assertEquals("https://api3.oslo.oslobors.no/v1/newsreader/list?category=1102&issuer=2331&fromDate=2026-01-01&toDate=2026-11-14", InsiderEuropa.obListUrl("2331", "2026-01-01", "2026-11-14"))
        assertEquals("https://api3.oslo.oslobors.no/v1/newsreader/attachment?messageId=686515&attachmentId=336496", InsiderEuropa.obPdfUrl("686515", "336496"))
    }

    // fetch: ticker found, filing without readable PDF is noted as read
    @Test fun norwayFetch() = runBlocking {
        val netz = object : InsiderQuellen.Netz {
            override suspend fun text(url: String, kopf: Map<String, String>, json: String?): String? = when {
                url.endsWith("/issuers") -> obEmittenten
                url.contains("/list?") && url.contains("issuer=2331") -> obListe
                url.contains("/message?messageId=686515") -> obMeldung
                else -> null
            }
            override suspend fun bytes(url: String): ByteArray? = "kein pdf".toByteArray()
        }
        val e = InsiderEuropa.fetchOrGet(netz, "NO", "KOG", "NO0003043309", "Kongsberg Gruppen ASA", java.time.LocalDate.of(2026, 11, 14), java.time.LocalDate.of(2026, 1, 1), emptySet())
        assertNotNull(e)
        assertTrue(e!!.all { it.id.startsWith("OB-") })
        assertTrue(e.any { it.id == "OB-686515" })
        // unknown issuer: empty list, no error
        val leer = InsiderEuropa.fetchOrGet(netz, "NO", "XXX", "NO0000000000", "Voellig Unbekannt ASA", java.time.LocalDate.of(2026, 11, 14), null, emptySet())
        assertEquals(emptyList<EuInsider.Geschaeft>(), leer)
    }

    // ------------------------------------------------------------ Belgium

    private val fsmaAuswahl = """<select data-drupal-selector="edit-issuer" id="edit-issuer" name="issuer" class="form-select"><option value="" selected="selected">- Any -</option>
        <option value="159025">2VALORISE</option><option value="158928">AALST</option><option value="158916">AB INBEV</option><option value="159034">ABLYNX</option></select>"""

    private val fsmaListe = """<table class="table"><thead><tr><th>Publication date</th></tr></thead><tbody>
        <tr><td headers="a" class="views-field">11/11/2026          </td><td headers="b"><a href="/en/manager-transaction/ab-inbev-323">AB INBEV</a>          </td><td>Almeida David          </td></tr>
        <tr><td headers="a" class="views-field">06/11/2026          </td><td headers="b"><a href="/en/manager-transaction/ab-inbev-324">AB INBEV</a>          </td><td>Almeida David          </td></tr></tbody></table>"""

    private fun fsmaDetail(art: String, spez: String, body: String) = """<article class="node"><div class="node__content">
        <div class="field field--name-field-ct-date-time field--label-inline"><div class="field__label">Date of publication</div><div class="field__item">06/11/2026</div></div>
        <div class="field"><div class="field__label">Notifying person</div><div class="field__item">Almeida David</div></div>
        <div class="field"><div class="field__label">Declarer Type</div><div class="field__item">Senior executive</div></div>
        <div class="field"><div class="field__label">Issuer</div><div class="field__item">AB INBEV</div></div>
        <div class="field"><div class="field__label">Instrument Type</div><div class="field__item">Share</div></div>
        <div class="field"><div class="field__label">Instrument ISIN Code</div><div class="field__item">BE0974293251</div></div>
        <div class="field"><div class="field__label">Transaction Type</div><div class="field__item">$art</div></div>
        <div class="field"><div class="field__label">Transaction Type Specifications</div><div class="field__item">$spez</div></div>
        <div class="field"><div class="field__label">Transaction Place</div><div class="field__item">Off exchange</div></div>
        <div class="field"><div class="field__label">Transaction Date</div><div class="field__item"><time datetime="2026-11-03T19:45:52Z" class="datetime">03/11/2026</time>
</div></div>
        <div class="field"><div class="field__label">Transaction Currency</div><div class="field__item">EUR</div></div>
        <div class="field"><div class="field__label">Transaction Quantity</div><div content="500000" class="field__item">500.000</div></div>
        <div class="field"><div class="field__label">Transaction Price</div><div content="40.400" class="field__item">40,40</div></div>
        <div class="field"><div class="field__label">Transaction Amount</div><div content="20200000.000" class="field__item">20.200.000,00</div></div>
        <div class="field"><div class="field__label">Body</div><div class="field__item"><p>$body</p>
</div></div></div></article>"""

    @Test fun parsesBelgium() {
        val firmen = InsiderEuropa.parseFsmaIssuers(fsmaAuswahl)
        assertEquals(listOf("159025", "158928", "158916", "159034"), firmen.map { it.first })
        assertEquals("AB INBEV", firmen[2].second)
        val liste = InsiderEuropa.parseFsmaList(fsmaListe)
        assertEquals(listOf("/en/manager-transaction/ab-inbev-323", "/en/manager-transaction/ab-inbev-324"), liste.map { it.pfad })
        assertEquals(listOf("2026-11-11", "2026-11-06"), liste.map { it.tag })
        assertEquals("https://www.fsma.be/en/transaction-search?issuer=158916&date%5Bmin%5D=2026-01-01&date%5Bmax%5D=2026-11-14", InsiderEuropa.fsmaListUrl("158916", "2026-01-01", "2026-11-14"))
    }

    @Test fun belgiumDetail() {
        // option exercised: compensation, other without amount
        val s = InsiderEuropa.parseFsmaDetail(
            fsmaDetail("Purchase / Acquisition", "Transaction linked to remuneration package: acceptance and exercise of options/warrants", "Exercise of options"),
            "/en/manager-transaction/ab-inbev-324", "ABI",
        )!!
        assertEquals("S", s.art)
        assertEquals(500000.0, s.n, 1e-9)
        assertEquals("BE0974293251", s.isin)
        assertEquals("2026-11-03", s.d)
        assertEquals("2026-11-06", s.v)
        assertEquals("EUR", s.w)
        assertEquals("F", s.r)
        assertEquals("BE-ab-inbev-324", s.id)
        assertEquals("https://www.fsma.be/en/manager-transaction/ab-inbev-324", s.q)
        // purchase on the exchange
        val k = InsiderEuropa.parseFsmaDetail(fsmaDetail("Purchase / Acquisition", "", ""), "/en/manager-transaction/x-1", "ABI")!!
        assertEquals("K", k.art)
        assertEquals(40.4, k.preis, 1e-9)
        assertEquals(20_200_000.0, k.wert, 1e-6)
        val v = InsiderEuropa.parseFsmaDetail(fsmaDetail("Sale / Disposal", "", ""), "/en/manager-transaction/x-2", "ABI")!!
        assertEquals("V", v.art)
        assertNull(InsiderEuropa.parseFsmaDetail("<html></html>", "/en/manager-transaction/x-3", "ABI"))
    }

    // fetch: „AB INBEV“ belongs to „Anheuser-Busch InBev“
    @Test fun belgiumFetch() = runBlocking {
        val netz = object : InsiderQuellen.Netz {
            override suspend fun text(url: String, kopf: Map<String, String>, json: String?): String? = when {
                url.endsWith("/en/transaction-search") -> fsmaAuswahl
                url.contains("issuer=158916") -> fsmaListe
                url.endsWith("ab-inbev-324") -> fsmaDetail("Sale / Disposal", "", "")
                url.endsWith("ab-inbev-323") -> fsmaDetail("Purchase / Acquisition", "", "")
                else -> null
            }
            override suspend fun bytes(url: String): ByteArray? = null
        }
        val e = InsiderEuropa.fetchOrGet(netz, "BE", "ABI", "BE0974293251", "Anheuser-Busch InBev SA/NV", java.time.LocalDate.of(2026, 11, 14), java.time.LocalDate.of(2026, 1, 1), emptySet())!!
        assertEquals(listOf("BE-ab-inbev-323", "BE-ab-inbev-324"), e.map { it.id })
        assertEquals(listOf("K", "V"), e.map { it.art })
        assertTrue(e.all { it.c == "ABI" })
    }

    // ------------------------------------------------------------ South Korea (DART)

    // the OpenDART docs (elestock, corpCode) name fields and formats but no sample response; the responses here
    // are built after the documented fields and formats (numbers as „9,999,999,999“, status codes 000 and 013).
    private val dartListe = """{"status":"000","message":"정상","list":[
        {"rcept_no":"20261110000123","rcept_dt":"2026-11-10","corp_code":"00126380","corp_name":"삼성전자","repror":"홍길동","isu_exctv_rgist_at":"등기임원","isu_exctv_ofcps":"사내이사","isu_main_shrholdr":"-","sp_stock_lmp_cnt":"1,200","sp_stock_lmp_irds_cnt":"-300","sp_stock_lmp_rate":"0.00","sp_stock_lmp_irds_rate":"0.00"},
        {"rcept_no":"20261105000456","rcept_dt":"2026-11-05","corp_code":"00126380","corp_name":"삼성전자","repror":"김철수","isu_exctv_rgist_at":"등기임원","isu_exctv_ofcps":"대표이사","isu_main_shrholdr":"-","sp_stock_lmp_cnt":"10,500","sp_stock_lmp_irds_cnt":"500","sp_stock_lmp_rate":"0.00","sp_stock_lmp_irds_rate":"0.00"},
        {"rcept_no":"20261101000789","rcept_dt":"2026-11-01","corp_code":"00126380","corp_name":"삼성전자","repror":"합자회사","isu_exctv_rgist_at":"-","isu_exctv_ofcps":"-","isu_main_shrholdr":"10%이상주주","sp_stock_lmp_cnt":"9,999,999","sp_stock_lmp_irds_cnt":"1,000","sp_stock_lmp_rate":"0.00","sp_stock_lmp_irds_rate":"0.00"},
        {"rcept_no":"20260101000001","rcept_dt":"2026-01-01","corp_code":"00126380","corp_name":"삼성전자","repror":"이전","isu_exctv_ofcps":"전무","sp_stock_lmp_cnt":"5","sp_stock_lmp_irds_cnt":"0"}]}"""

    private val dartFirmen = """<?xml version="1.0" encoding="UTF-8"?><result>
        <list><corp_code>00126380</corp_code><corp_name>삼성전자</corp_name><corp_eng_name>SAMSUNG ELECTRONICS CO,.LTD</corp_eng_name><stock_code>005930</stock_code><modify_date>20240101</modify_date></list>
        <list><corp_code>00999999</corp_code><corp_name>Ohne Notierung</corp_name><corp_eng_name>X</corp_eng_name><stock_code> </stock_code><modify_date>20240101</modify_date></list></result>"""

    @Test fun parsesSouthKorea() {
        assertTrue(InsiderWelt.isValidDartKey("0123456789abcdef0123456789ABCDEF01234567"))
        assertTrue(!InsiderWelt.isValidDartKey("zu kurz"))
        assertEquals(mapOf("005930" to "00126380"), InsiderWelt.parseDartCompanies(dartFirmen))
        assertEquals("000", InsiderWelt.parseDartStatus(dartListe))
        assertEquals("013", InsiderWelt.parseDartStatus("""{"status":"013","message":"조회된 데이타가 없습니다."}"""))
        val g = InsiderWelt.parseDartTrades(dartListe, "005930", "2026-01-02")
        // row without change and row before the reference date are dropped
        assertEquals(3, g.size)
        assertEquals(listOf("V", "K", "K"), g.map { it.art })
        assertEquals(listOf(300.0, 500.0, 1000.0), g.map { it.n })
        assertEquals(listOf("A", "S", "N"), g.map { it.r })
        assertEquals("2026-11-10", g[0].d)
        assertEquals("1,200", g[0].o)
        assertEquals("KRW", g[0].w)
        assertEquals("005930", g[0].c)
        assertEquals("https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20261110000123", g[0].q)
        assertEquals(3, g.map { it.id }.distinct().size)
        assertEquals("KR" to "005930", InsiderWelt.placeOffset("005930.KS", "KR7005930003", "KR", ""))
        assertEquals("KR", InsiderWelt.browserOnlyLink("005930.KS", "KR7005930003"))
        assertEquals("JP", InsiderWelt.browserOnlyLink("7203.T", "JP3633400001"))
    }

    @Test fun southKoreaFetch() = runBlocking {
        val buf = ByteArrayOutputStream()
        ZipOutputStream(buf).use { zip -> zip.putNextEntry(ZipEntry("CORPCODE.xml")); zip.write(dartFirmen.toByteArray(Charsets.UTF_8)); zip.closeEntry() }
        val schluessel = "0123456789abcdef0123456789abcdef01234567"
        val aufrufe = ArrayList<String>()
        val netz = object : InsiderQuellen.Netz {
            override suspend fun text(url: String, kopf: Map<String, String>, json: String?): String? { aufrufe += url; return if ("elestock" in url && "corp_code=00126380" in url) dartListe else null }
            override suspend fun bytes(url: String): ByteArray? { aufrufe += url; return if ("corpCode.xml" in url) buf.toByteArray() else null }
        }
        val e = InsiderWelt.fetchCountryTrades(netz, "KR", "005930", "KR7005930003", "Samsung Electronics", java.time.LocalDate.of(2026, 11, 14), null, schluessel)!!
        assertEquals("KR", e.first)
        assertEquals(3, e.second.size)
        // without key: no fetch, empty
        aufrufe.clear()
        val ohne = InsiderWelt.fetchCountryTrades(netz, "KR", "005930", "KR7005930003", "Samsung Electronics", java.time.LocalDate.of(2026, 11, 14), null, "")!!
        assertTrue(ohne.second.isEmpty())
        assertTrue(aufrufe.isEmpty())
        // service response with error status: no result
        val fehler = object : InsiderQuellen.Netz {
            override suspend fun text(url: String, kopf: Map<String, String>, json: String?): String? = """{"status":"020","message":"limit"}"""
            override suspend fun bytes(url: String): ByteArray? = buf.toByteArray()
        }
        assertNull(InsiderWelt.fetchCountryTrades(fehler, "KR", "005930", "KR7005930003", "Samsung Electronics", java.time.LocalDate.of(2026, 11, 14), null, schluessel))
    }

    @Test fun keyTextsBothLanguages() {
        assertEquals(app.tryfolio.i18n.InsiderSchluesselTexte.keyOf(true), app.tryfolio.i18n.InsiderSchluesselTexte.keyOf(false))
        assertTrue(app.tryfolio.i18n.InsiderSchluesselTexte.text(true, "dart.punkte").lines().size == 3)
    }

    // ------------------------------------------------------------ Brazil

    private val cvmKopf = "CNPJ_Companhia;Nome_Companhia;Data_Referencia;Versao;Tipo_Empresa;Empresa;Tipo_Cargo;Tipo_Movimentacao;Descricao_Movimentacao;Tipo_Operacao;Tipo_Ativo;Caracteristica_Valor_Mobiliario;Intermediario;Data_Movimentacao;Quantidade;Preco_Unitario;Volume"

    // rows 1 to 3 and 6 come from the 2026 file; rows with a director's purchase and version 2 are freely added.
    private val cvmCsv = listOf(
        cvmKopf,
        "01.896.779/0001-38;CSU DIGITAL S.A.;2026-02-01;1;Companhia;CSU DIGITAL S.A.;Conselho de Administração ou Vinculado;Venda à vista;;Débito;Ações;ON;Banco do Brasil;2026-02-18;5;19.1000000000;95.5000000000",
        "01.896.779/0001-38;CSU DIGITAL S.A.;2026-03-01;1;Companhia;CSU DIGITAL S.A.;Diretor ou Vinculado;Desligamento/saída;;Débito;Ações;ON;;2026-03-27;5659;0.0000000000;0.0000000000",
        "00.000.000/0001-91;BANCO DO BRASIL S.A.;2026-01-01;1;Companhia;BCO BRASIL S.A.;Controlador ou Vinculado;Saldo Inicial;;Crédito;Ações;ON;;;5730834168;;",
        "60.746.948/0001-12;BANCO BRADESCO S.A.;2026-03-01;1;Companhia;BCO BRADESCO S.A.;;Compra à vista;;Crédito;Ações;ON;;2026-03-03;5000;20.2200000000;101100.0000000000",
        "01.896.779/0001-38;CSU DIGITAL S.A.;2026-02-01;1;Companhia;CSU DIGITAL S.A.;Diretor ou Vinculado;Compra à vista;;Crédito;Ações;ON;;2026-02-19;100;18.0000000000;1800.0000000000",
        "01.896.779/0001-38;CSU DIGITAL S.A.;2026-02-01;1;Companhia;CSU DIGITAL S.A.;Diretor ou Vinculado;Compra à vista;;Crédito;Ações;ON;;2026-02-19;200;20.0000000000;4000.0000000000",
        "01.896.779/0001-38;CSU DIGITAL S.A.;2026-02-01;1;Companhia;CSU DIGITAL S.A.;Diretor ou Vinculado;Compra de opção;;Crédito;Opção de Compra;ON;;2026-02-20;900;1.0000000000;900.0000000000",
        "01.896.779/0001-38;CSU DIGITAL S.A.;2026-04-01;1;Companhia;CSU DIGITAL S.A.;Controlador ou Vinculado;Venda à vista;;Débito;Ações;ON;;2026-04-10;10;21.0000000000;210.0000000000",
        "01.896.779/0001-38;CSU DIGITAL S.A.;2026-04-01;2;Companhia;CSU DIGITAL S.A.;Controlador ou Vinculado;Venda à vista;;Débito;Ações;ON;;2026-04-10;20;21.0000000000;420.0000000000",
        "01.896.779/0001-38;CSU DIGITAL S.A.;2026-02-01;1;Companhia;CSU DIGITAL S.A.;Diretor ou Vinculado;Contratação de empréstimo (locador);;Débito;Ações;ON;;2026-02-21;50;0.0000000000;0.0000000000",
    ).joinToString("\r\n")

    @Test fun parsesBrazil() {
        val z = InsiderWelt.parseCvmRows(cvmCsv)
        // without day (holding), without body (company buyback) and options are dropped; of row version 1 and 2, version 2 remains
        assertEquals(6, z.size)
        assertTrue(z.none { it.firma.startsWith("BANCO") })
        assertTrue(z.none { it.menge == 10.0 })
        assertTrue(z.any { it.menge == 20.0 && it.fassung == 2 })
        val g = InsiderWelt.cvmTrades(z, "CSU Digital S.A.", "2026-01-01")
        // purchases of the same day added up: 300 shares for 5,800 reais
        val kauf = g.single { it.art == "K" }
        assertEquals(300.0, kauf.n, 1e-9)
        assertEquals(5800.0, kauf.wert, 1e-9)
        assertEquals(5800.0 / 300, kauf.preis, 1e-9)
        assertEquals("F", kauf.r)
        assertEquals("BRL", kauf.w)
        assertEquals("", kauf.p)
        assertEquals("2026-02-19", kauf.d)
        val verkauf = g.filter { it.art == "V" }.sortedBy { it.d }
        assertEquals(listOf("2026-02-18", "2026-04-10"), verkauf.map { it.d })
        assertEquals(listOf("A", "N"), verkauf.map { it.r })
        assertEquals(20.0, verkauf[1].n, 1e-9)
        // departure on leaving and lending are other without amount
        val sonst = g.filter { it.art == "S" }
        assertEquals(2, sonst.size)
        assertTrue(sonst.all { it.wert == 0.0 })
        // reference date: only transactions from von
        assertEquals(1, InsiderWelt.cvmTrades(z, "CSU Digital S.A.", "2026-04-01").size)
        assertEquals(emptyList<EuInsider.Geschaeft>(), InsiderWelt.cvmTrades(z, "Voellig Unbekannt S.A.", "2026-01-01"))
        assertEquals("https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/VLMO/DADOS/vlmo_cia_aberta_2026.zip", InsiderWelt.cvmUrl(2026))
    }

    @Test fun brazilZipAndFetch() = runBlocking {
        val buf = ByteArrayOutputStream()
        ZipOutputStream(buf).use { zip ->
            zip.putNextEntry(ZipEntry("vlmo_cia_aberta_2026.csv")); zip.write("x".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("vlmo_cia_aberta_con_2026.csv")); zip.write(cvmCsv.toByteArray(Charsets.ISO_8859_1)); zip.closeEntry()
        }
        val text = InsiderWelt.unzipCvm(buf.toByteArray())!!
        assertTrue(text.contains("Ações"))
        assertNull(InsiderWelt.unzipCvm("kein zip".toByteArray()))
        val netz = object : InsiderQuellen.Netz {
            override suspend fun text(url: String, kopf: Map<String, String>, json: String?): String? = null
            override suspend fun bytes(url: String): ByteArray? = if (url.endsWith("vlmo_cia_aberta_2026.zip")) buf.toByteArray() else null
        }
        val e = InsiderWelt.fetchOrGet(netz, "CSUD3.SA", "", "CSU Digital S.A.", java.time.LocalDate.of(2026, 11, 14), java.time.LocalDate.of(2026, 1, 1))!!
        assertEquals("BR", e.first)
        assertEquals(5, e.second.size)
        assertTrue(e.second.all { it.c == "CSUD3" })
        // file not reachable: null
        val ohne = object : InsiderQuellen.Netz {
            override suspend fun text(url: String, kopf: Map<String, String>, json: String?): String? = null
            override suspend fun bytes(url: String): ByteArray? = null
        }
        assertNull(InsiderWelt.fetchOrGet(ohne, "ITUB4.SA", "", "Itaú Unibanco Holding S.A.", java.time.LocalDate.of(2025, 11, 14), null))
    }
}
