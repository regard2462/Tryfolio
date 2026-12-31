package app.tryfolio.market

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

// Macro liquidity and US government bonds (F9-1):
// 1. U.S. Treasury Fiscal Data API (public domain, without a key): TGA balance. Auctions from TreasuryDirect
//    (U.S. Treasury, public domain), Fiscal Data only as a fallback: its auction file ended in October 2026.
// 2. Federal Reserve Bank of New York Markets Data API (free use with source credit, without a key): SOFR and ON RRP.
// 3. U.S. Treasury TIC Major Foreign Holders (public domain, without a key): top foreign creditors of US government bonds.
object UsLiquiditaetApi {

    const val TGA_ADRESSE =
        "https://api.fiscaldata.treasury.gov/services/api/fiscal_service/v1/accounting/dts/operating_cash_balance?sort=-record_date&page[size]=50"
    const val AUKTIONEN_ADRESSE =
        "https://www.treasurydirect.gov/TA_WS/securities/auctioned?format=json&days=60"
    const val AUKTIONEN_RUECKFALL =
        "https://api.fiscaldata.treasury.gov/services/api/fiscal_service/v1/accounting/od/auctions_query?sort=-issue_date&page[size]=30"
    const val SOFR_ADRESSE =
        "https://markets.newyorkfed.org/api/rates/secured/sofr/last/1.json"
    const val RRP_ADRESSE =
        "https://markets.newyorkfed.org/api/rp/reverserepo/propositions/search.json"
    const val TIC_ADRESSE =
        "https://ticdata.treasury.gov/resource-center/data-chart-center/tic/Documents/slt_table5.txt"

    const val FISCAL_DATA_SEITE = "https://fiscaldata.treasury.gov/"
    const val NY_FED_SEITE = "https://www.newyorkfed.org/markets/reference-rates/sofr"
    const val TIC_SEITE = "https://home.treasury.gov/data/treasury-international-capital-tic-system"

    private const val CACHE_MS = 60 * 60_000L
    private const val FEHLER_PAUSE_MS = 10 * 60_000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val lock = Mutex()
    @Volatile private var cache: Pair<Long, Stand>? = null
    @Volatile private var pauseBis = 0L

    // Treasury General Account (TGA): balance of the US Treasury at the Fed in billion USD.
    data class TgaStand(
        val datum: String,
        val bestandMrd: Double,
        val aenderungMrd: Double?,
    )

    // Secured Overnight Financing Rate (SOFR) of the NY Fed in percent, volume in billion USD.
    data class SofrStand(
        val datum: String,
        val satzProzent: Double,
        val volumenMrd: Double?,
    )

    // Overnight Reverse Repo (ON RRP) of the NY Fed: accepted volume in billion USD.
    data class RrpStand(
        val datum: String,
        val volumenMrd: Double,
        val aenderungMrd: Double?,
    )

    // Completed US government bond auction (Note, Bond, Bill, TIPS).
    data class Auktion(
        val ausgabeDatum: String,
        val typ: String,
        val laufzeit: String,
        val bidToCover: Double,
        val renditeProzent: Double,
        val volumenMrd: Double?,
    )

    // A foreign creditor from the TIC table (holdings and monthly change in billion USD).
    data class AuslandsGlaeubiger(
        val land: String,
        val bestandMrd: Double,
        val aenderungMonatMrd: Double?,
        val aenderungJahrMrd: Double?,
    )

    data class TicStand(
        val standLabel: String,
        val top: List<AuslandsGlaeubiger>,
    )

    enum class LiquiditaetsLage { ENTSPANNEND, NEUTRAL, ENTZIEHEND }

    // Summary of all US liquidity and government bond data.
    data class Stand(
        val tga: TgaStand? = null,
        val rrp: RrpStand? = null,
        val sofr: SofrStand? = null,
        val auktionen: List<Auktion> = emptyList(),
        val tic: TicStand? = null,
        // Money market funds (Form N-MFP via the OFR's monthly series), since 0.88
        val mmf: Geldmarktfonds.Stand? = null,
    ) {
        val hatDaten: Boolean
            get() = tga != null || rrp != null || sofr != null || auktionen.isNotEmpty() || tic != null

        // Combined dollar liquidity tied up outside bank reserves (TGA + ON RRP in billion USD).
        val gebundeneLiquiditaetMrd: Double?
            get() = if (tga != null && rrp != null) tga.bestandMrd + rrp.volumenMrd else null

        // Combined change of TGA + RRP in billion USD (negative = liquidity flows into the market).
        val gebundeneAenderungMrd: Double?
            get() {
                val dt = tga?.aenderungMrd
                val dr = rrp?.aenderungMrd
                return when {
                    dt != null && dr != null -> dt + dr
                    dt != null -> dt
                    dr != null -> dr
                    else -> null
                }
            }

        // Classification of the latest liquidity direction from TGA + RRP.
        val lage: LiquiditaetsLage?
            get() {
                val d = gebundeneAenderungMrd ?: return null
                return when {
                    d <= -10.0 -> LiquiditaetsLage.ENTSPANNEND
                    d >= 10.0 -> LiquiditaetsLage.ENTZIEHEND
                    else -> LiquiditaetsLage.NEUTRAL
                }
            }
    }

    // ------------------------------------------------------------ JSON helpers

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    private fun JsonElement?.text(): String? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

    private fun JsonElement?.numberFrom(): Double? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { p ->
            p.doubleOrNull ?: p.content.trim().takeIf { !it.equals("null", ignoreCase = true) }?.replace(",", "")?.toDoubleOrNull()
        }?.takeIf { it.isFinite() }

    // ------------------------------------------------------------ 1A. Fiscal Data TGA

    // Reads the latest TGA Closing Balance (in million USD -> billion USD) and the change from the previous trading day.
    fun parseTga(text: String): TgaStand? = runCatching {
        val daten = json.parseToJsonElement(text).jsonObject["data"].arr() ?: return null
        val schlusse = ArrayList<Pair<String, Double>>()
        for (e in daten) {
            val o = e.obj() ?: continue
            val art = o["account_type"].text().orEmpty()
            val istSchluss = art.contains("Closing Balance", ignoreCase = true) &&
                (art.contains("Treasury General Account", ignoreCase = true) || art.contains("TGA", ignoreCase = true))
            if (!istSchluss) continue
            val datum = o["record_date"].text() ?: continue
            // Fiscal Data delivers the daily value partly in close_today_bal, partly in open_today_bal (in million USD).
            val mio = o["close_today_bal"].numberFrom() ?: o["open_today_bal"].numberFrom() ?: continue
            schlusse += datum to (mio / 1000.0)
        }
        val sortiert = schlusse.distinctBy { it.first }.sortedByDescending { it.first }
        val aktuell = sortiert.firstOrNull() ?: return null
        val vorher = sortiert.getOrNull(1)
        TgaStand(
            datum = aktuell.first,
            bestandMrd = aktuell.second,
            aenderungMrd = vorher?.let { aktuell.second - it.second },
        )
    }.getOrNull()

    // ------------------------------------------------------------ 1B. Fiscal Data US government bond auctions

    // Reads completed US government bond auctions with a valid bid-to-cover ratio and yield.
    // Prefers Notes and Bonds (2Y to 30Y); if there are none in the response, Bills/TIPS are used as well.
    // Two formats: TreasuryDirect (list with securityType, bidToCoverRatio, highYield) and Fiscal Data ({"data": [...]}).
    fun parseAuctions(text: String, limit: Int = 5): List<Auktion> = runCatching {
        val wurzel = json.parseToJsonElement(text)
        if (wurzel is JsonArray) return parseTreasuryDirect(wurzel, limit)
        val daten = wurzel.jsonObject["data"].arr() ?: return emptyList()
        val alle = daten.mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val btc = o["bid_to_cover_ratio"].numberFrom()?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val rendite = o["high_yield"].numberFrom() ?: o["high_investment_rate"].numberFrom() ?: return@mapNotNull null
            val typ = o["security_type"].text() ?: return@mapNotNull null
            // Inflation-protected bonds (TIPS) report a real yield, so mark them visibly
            val tips = o["inflation_index_security"].text().equals("Yes", ignoreCase = true)
            val laufzeit = (o["security_term"].text() ?: return@mapNotNull null) + if (tips) " TIPS" else ""
            val datum = o["issue_date"].text() ?: o["auction_date"].text() ?: return@mapNotNull null
            val volumen = o["offering_amt"].numberFrom()?.takeIf { it > 0.0 }?.let { it / 1_000_000_000.0 }
            Auktion(
                ausgabeDatum = datum,
                typ = typ,
                laufzeit = laufzeit,
                bidToCover = btc,
                renditeProzent = rendite,
                volumenMrd = volumen,
            )
        }
        val lang = alle.filter {
            it.typ.equals("Note", ignoreCase = true) || it.typ.equals("Bond", ignoreCase = true) || it.typ.equals("TIPS", ignoreCase = true)
        }
        val auswahl = if (lang.isNotEmpty()) lang else alle
        auswahl.sortedByDescending { it.ausgabeDatum }.take(limit)
    }.getOrDefault(emptyList())

    private fun parseTreasuryDirect(daten: JsonArray, limit: Int): List<Auktion> {
        val alle = daten.mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val btc = o["bidToCoverRatio"].numberFrom()?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val rendite = o["highYield"].numberFrom() ?: o["highInvestmentRate"].numberFrom() ?: return@mapNotNull null
            val typ = o["securityType"].text() ?: return@mapNotNull null
            val tips = o["inflationProtected"].text().equals("Yes", ignoreCase = true) ||
                o["type"].text().equals("TIPS", ignoreCase = true) ||
                typ.equals("TIPS", ignoreCase = true)
            val laufzeit = (o["securityTerm"].text() ?: return@mapNotNull null) + if (tips) " TIPS" else ""
            val datum = (o["issueDate"].text() ?: o["auctionDate"].text() ?: return@mapNotNull null).take(10)
            val volumen = o["offeringAmount"].numberFrom()?.takeIf { it > 0.0 }?.let { it / 1_000_000_000.0 }
            Auktion(ausgabeDatum = datum, typ = typ, laufzeit = laufzeit, bidToCover = btc, renditeProzent = rendite, volumenMrd = volumen)
        }
        val lang = alle.filter {
            it.typ.equals("Note", ignoreCase = true) || it.typ.equals("Bond", ignoreCase = true) || it.typ.equals("TIPS", ignoreCase = true)
        }
        return (if (lang.isNotEmpty()) lang else alle).sortedByDescending { it.ausgabeDatum }.take(limit)
    }

    // ------------------------------------------------------------ 2A. NY Fed SOFR

    fun parseSofr(text: String): SofrStand? = runCatching {
        val erster = json.parseToJsonElement(text).jsonObject["refRates"].arr()?.firstOrNull().obj() ?: return null
        val datum = erster["effectiveDate"].text() ?: return null
        val satz = erster["percentRate"].numberFrom() ?: return null
        val volumen = erster["volumeInBillions"].numberFrom()?.takeIf { it > 0.0 }
        SofrStand(datum = datum, satzProzent = satz, volumenMrd = volumen)
    }.getOrNull()

    // ------------------------------------------------------------ 2B. NY Fed Overnight Reverse Repo (RRP)

    fun parseRrp(text: String): RrpStand? = runCatching {
        val ops = json.parseToJsonElement(text).jsonObject["repo"].obj()?.get("operations").arr() ?: return null
        // Only overnight reverse repo operations, as far as the fields are there. If nothing remains (different spelling),
        // all operations count. Per day the largest operation applies, not the first of the response (a zero operation before the
        // ON RRP operation would otherwise have shown 0 bn).
        class Op(val datum: String, val mrd: Double, val passt: Boolean)
        val alle = ops.mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val datum = o["operationDate"].text() ?: return@mapNotNull null
            val betragUsd = o["totalAmtAccepted"].numberFrom()?.takeIf { it >= 0.0 } ?: return@mapNotNull null
            val art = o["operationType"].text()
            val laufzeit = o["term"].text()
            val tage = o["termCalenderDays"].numberFrom()
            val passt = (art == null || art.contains("reverse", ignoreCase = true)) &&
                (laufzeit?.contains("overnight", ignoreCase = true) ?: (tage == null || tage <= 4.0))
            Op(datum, betragUsd / 1_000_000_000.0, passt)
        }
        val gewaehlt = alle.filter { it.passt }.ifEmpty { alle }
        val liste = gewaehlt.groupBy { it.datum }.map { (d, l) -> d to l.maxOf { it.mrd } }.sortedByDescending { it.first }
        val aktuell = liste.firstOrNull() ?: return null
        val vorher = liste.getOrNull(1)
        RrpStand(
            datum = aktuell.first,
            volumenMrd = aktuell.second,
            aenderungMrd = vorher?.let { aktuell.second - it.second },
        )
    }.getOrNull()

    // ------------------------------------------------------------ 3. U.S. Treasury TIC Major Foreign Holders

    private val TIC_TRENNER = Regex("""-{4,}""")
    private val TIC_ENDE = setOf("all other", "grand total", "of which", "foreign official", "treasury bills")
    private val TIC_ZAHL = Regex("""^-?\d+(?:\.\d+)?$""")

    private val TIC_PERIODE = Regex("""^(\d{4})-(\d{2})$""")
    private val MONATE_KURZ = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    // Parses Table 5 (slt_table5.txt, tab-separated, header "Country<TAB>2026-09<TAB>...") or the old
    // column-formatted mfh.txt (holdings in billion USD, newest month on the left).
    fun parseTic(text: String, limit: Int = 6): TicStand? {
        val zeilen = text.lineSequence().map { it.trimEnd('\r') }.toList()
        val tabKopf = zeilen.indexOfFirst { it.startsWith("Country\t") }
        if (tabKopf >= 0) return parseTicTable(zeilen, tabKopf, limit)
        val trennerIdx = zeilen.indexOfFirst { TIC_TRENNER.containsMatchIn(it) }
        if (trennerIdx < 0) return null

        // State label from the two header lines above the separator (e.g. "Jan 2023")
        val monatKopf = zeilen.getOrNull(trennerIdx - 2).orEmpty().trim().split(Regex("""\s+""")).firstOrNull().orEmpty()
        val jahrKopf = zeilen.getOrNull(trennerIdx - 1).orEmpty().trim().removePrefix("Country").trim().split(Regex("""\s+""")).firstOrNull().orEmpty()
        val standLabel = listOf(monatKopf, jahrKopf).filter { it.isNotEmpty() }.joinToString(" ")

        val eintraege = ArrayList<AuslandsGlaeubiger>()
        for (z in zeilen.drop(trennerIdx + 1)) {
            val getrimmt = z.trim()
            if (getrimmt.isEmpty()) continue
            val klein = getrimmt.lowercase()
            if (TIC_ENDE.any { klein.startsWith(it) }) break
            val teile = getrimmt.split(Regex("""\s+"""))
            val ersteZahl = teile.indexOfFirst { TIC_ZAHL.matches(it) }
            if (ersteZahl <= 0) continue
            val land = teile.subList(0, ersteZahl).joinToString(" ").trim()
            if (land.isEmpty() || land.lowercase().startsWith("all other") || land.lowercase().startsWith("grand total")) continue
            val zahlen = teile.subList(ersteZahl, teile.size).mapNotNull { it.toDoubleOrNull() }
            if (zahlen.isEmpty()) continue
            val aktuell = zahlen[0]
            val vorMonat = zahlen.getOrNull(1)
            val vorJahr = zahlen.getOrNull(12)
            eintraege += AuslandsGlaeubiger(
                land = land,
                bestandMrd = aktuell,
                aenderungMonatMrd = vorMonat?.let { aktuell - it },
                aenderungJahrMrd = vorJahr?.let { aktuell - it },
            )
        }
        if (eintraege.isEmpty()) return null
        return TicStand(
            standLabel = standLabel,
            top = eintraege.sortedByDescending { it.bestandMrd }.take(limit),
        )
    }

    private fun parseTicTable(zeilen: List<String>, kopfIdx: Int, limit: Int): TicStand? {
        val erste = zeilen[kopfIdx].split('\t').getOrNull(1)?.trim().orEmpty()
        val standLabel = TIC_PERIODE.matchEntire(erste)?.let { m ->
            val monat = m.groupValues[2].toInt()
            if (monat in 1..12) "${MONATE_KURZ[monat - 1]} ${m.groupValues[1]}" else null
        } ?: erste
        val eintraege = ArrayList<AuslandsGlaeubiger>()
        for (z in zeilen.drop(kopfIdx + 1)) {
            val teile = z.split('\t').map { it.trim() }
            val land = teile.firstOrNull().orEmpty()
            if (land.isEmpty()) continue
            if (TIC_ENDE.any { land.lowercase().startsWith(it) }) break
            // Empty cells keep their position, so that previous month (index 1) and previous year (index 12) do not slip to the left
            val zahlen = teile.drop(1).map { it.toDoubleOrNull() }
            val aktuell = zahlen.firstOrNull() ?: continue
            val vorMonat = zahlen.getOrNull(1)
            val vorJahr = zahlen.getOrNull(12)
            eintraege += AuslandsGlaeubiger(
                land = land,
                bestandMrd = aktuell,
                aenderungMonatMrd = vorMonat?.let { aktuell - it },
                aenderungJahrMrd = vorJahr?.let { aktuell - it },
            )
        }
        if (eintraege.isEmpty()) return null
        return TicStand(standLabel = standLabel, top = eintraege.sortedByDescending { it.bestandMrd }.take(limit))
    }

    // ------------------------------------------------------------ Parallel, error-tolerant fetch with cache

    suspend fun loadFrom(
        api: MarketApi,
        neu: Boolean = false,
        uhr: () -> Long = System::currentTimeMillis,
    ): Stand? = lock.withLock {
        val jetzt = uhr()
        cache?.takeIf { !neu && jetzt - it.first < CACHE_MS }?.let { return@withLock it.second }
        if (!neu && jetzt < pauseBis) return@withLock cache?.second

        val ergebnis = coroutineScope {
            val tgaD = async {
                runCatching { api.buildRequest(TGA_ADRESSE, mapOf("Accept" to "application/json")) }
                    .getOrNull()?.takeIf { it.ok }?.text?.let(::parseTga)
            }
            val auktionD = async {
                runCatching { api.buildRequest(AUKTIONEN_ADRESSE, mapOf("Accept" to "application/json")) }
                    .getOrNull()?.takeIf { it.ok }?.text?.let { parseAuctions(it) }.orEmpty()
                    .ifEmpty {
                        runCatching { api.buildRequest(AUKTIONEN_RUECKFALL, mapOf("Accept" to "application/json")) }
                            .getOrNull()?.takeIf { it.ok }?.text?.let { parseAuctions(it) }.orEmpty()
                    }
            }
            val sofrD = async {
                runCatching { api.buildRequest(SOFR_ADRESSE, mapOf("Accept" to "application/json")) }
                    .getOrNull()?.takeIf { it.ok }?.text?.let(::parseSofr)
            }
            val rrpD = async {
                runCatching { api.buildRequest(RRP_ADRESSE, mapOf("Accept" to "application/json")) }
                    .getOrNull()?.takeIf { it.ok }?.text?.let(::parseRrp)
            }
            val ticD = async {
                runCatching { api.buildRequest(TIC_ADRESSE, mapOf("Accept" to "text/plain")) }
                    .getOrNull()?.takeIf { it.ok }?.text?.let { parseTic(it) }
            }
            val mmfD = async {
                val ab = java.time.Instant.ofEpochMilli(jetzt).atZone(java.time.ZoneOffset.UTC).toLocalDate().minusMonths(4).toString()
                runCatching { api.buildRequest(Geldmarktfonds.addressFrom(ab), mapOf("Accept" to "application/json")) }
                    .getOrNull()?.takeIf { it.ok }?.text?.let(Geldmarktfonds::readFrom)
            }
            Stand(
                tga = tgaD.await(),
                rrp = rrpD.await(),
                sofr = sofrD.await(),
                auktionen = auktionD.await(),
                tic = ticD.await(),
                mmf = mmfD.await(),
            )
        }

        val alt = cache?.second
        val zusammen = Stand(
            tga = ergebnis.tga ?: alt?.tga,
            rrp = ergebnis.rrp ?: alt?.rrp,
            sofr = ergebnis.sofr ?: alt?.sofr,
            auktionen = ergebnis.auktionen.ifEmpty { alt?.auktionen.orEmpty() },
            tic = ergebnis.tic ?: alt?.tic,
            mmf = ergebnis.mmf ?: alt?.mmf,
        )
        if (ergebnis.hatDaten) {
            cache = jetzt to zusammen
            zusammen
        } else {
            pauseBis = jetzt + FEHLER_PAUSE_MS
            alt
        }
    }
}
