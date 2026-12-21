package app.tryfolio.market

import app.tryfolio.plattform.Plattform
import app.tryfolio.data.AssetType
import app.tryfolio.data.Instrument
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Catalog for the discover pages of the search: stocks of large indices, ETFs, underlyings for derivatives and IPOs.
// Ships as assets/katalog.json, date in the field Data.stand. Prices come live from Yahoo.
// On loading, the securities are registered with Symbols, so that search, names and category are right.
object Catalog {

    @Serializable
    data class Stock(
        val s: String,
        val n: String,
        val c: String = "",
        val i: String = "",
        val x: List<String> = emptyList(),
        val w: String = "",
    )

    @Serializable
    data class Etf(
        val s: String,
        val n: String,
        val a: String = "",
        val isin: String = "",
        val i: String = "",
        val r: String = "",
        val x: String? = null,
        val ter: Double? = null,
        val d: String = "",
    )

    // Underlying for derivatives that is not a stock.
    @Serializable
    data class Underlying(
        val s: String,
        @SerialName("n_de") val nameDe: String,
        @SerialName("n_en") val nameEn: String,
        val k: String,
        val r: String = "",
        val c: String = "",
        val w: String = "",
    )

    @Serializable
    data class IpoUpcoming(
        val name: String,
        @SerialName("text_de") val textDe: String = "",
        @SerialName("text_en") val textEn: String = "",
        @SerialName("zeitraum_de") val periodDe: String = "",
        @SerialName("zeitraum_en") val periodEn: String = "",
        val quelle: String = "",
    )

    @Serializable
    data class IpoDone(
        val s: String,
        val name: String,
        val boerse: String = "",
        val datum: String = "",
        val preis: Double? = null,
        val waehrung: String = "",
        @SerialName("text_de") val textDe: String = "",
        @SerialName("text_en") val textEn: String = "",
        val i: String = "",
        val c: String = "",
        val quelle: String = "",
    )

    @Serializable
    data class Ipos(
        val stand: String = "",
        val bevorstehend: List<IpoUpcoming> = emptyList(),
        val abgeschlossen: List<IpoDone> = emptyList(),
    )

    @Serializable
    data class Data(
        val stand: String = "",
        val aktien: List<Stock> = emptyList(),
        val etfs: List<Etf> = emptyList(),
        val basiswerte: List<Underlying> = emptyList(),
        val ipos: Ipos = Ipos(),
    )

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile private var data: Data? = null

    // Loaded on first call, then kept in memory.
    fun get(): Data = data ?: synchronized(this) {
        data ?: runCatching {
            json.decodeFromString<Data>(Daten.text("katalog.json")).let { d ->
                // Upcoming IPOs are dropped according to the age of the catalog (Alter.IPO_BEVORSTEHEND)
                val stand = d.ipos.stand.ifEmpty { d.stand }
                if (app.tryfolio.engine.Alter.isHiddenByAge(stand, app.tryfolio.engine.Alter.IPO_BEVORSTEHEND, app.tryfolio.engine.Uhr.nowValue())) d.copy(ipos = d.ipos.copy(bevorstehend = emptyList())) else d
            }
        }.getOrDefault(Data()).also { d ->
            data = d
            register(d)
        }
    }

    // For tests.
    internal fun set(d: Data) {
        data = d
        register(d)
    }

    fun loaded(): Data? = data

    // Country of domicile of a stock according to the catalog (empty if the catalog does not carry it or names no country)
    @Volatile private var landIndex: Pair<Data, Map<String, String>>? = null

    fun countryOfSymbol(symbol: String): String {
        val d = get()
        val i = landIndex?.takeIf { it.first === d } ?: (d to d.aktien.filter { it.c.isNotBlank() }.associate { it.s to it.c }).also { landIndex = it }
        return i.second[symbol].orEmpty()
    }

    private fun register(d: Data) {
        val list = ArrayList<Instrument>(d.aktien.size + d.etfs.size + d.basiswerte.size)
        d.aktien.forEach { list += Instrument(it.s, it.n, AssetType.STOCK, currencyOf(it.w), app.tryfolio.engine.IsinKatalog.forItem(it.s)) }
        d.etfs.forEach { list += Instrument(it.s, it.n, AssetType.ETF, "EUR", it.isin) }
        // Further indices, commodities and currency pairs of the search; the catalog takes precedence
        val sg = app.tryfolio.engine.Suchgruppen
        sg.INDIZES.forEach { list += Instrument(it.symbol, it.de, AssetType.INDEX, it.waehrung) }
        sg.ROHSTOFFE.forEach { list += Instrument(it.symbol, it.de, AssetType.COMMODITY, it.waehrung) }
        sg.WAEHRUNGEN.forEach { list += Instrument(it.symbol, it.de, AssetType.CURRENCY, it.waehrung) }
        d.basiswerte.forEach { u -> list += Instrument(u.s, u.nameDe, typeOf(u.k), currencyOf(u.w)) }
        d.ipos.abgeschlossen.forEach { list += Instrument(it.s, it.name, AssetType.STOCK, currencyOf(it.waehrung), app.tryfolio.engine.IsinKatalog.forItem(it.s)) }
        // English names: catalog underlyings before the search groups (as with the German names, the catalog takes precedence)
        val englisch = HashMap<String, String>()
        (sg.INDIZES + sg.ROHSTOFFE + sg.WAEHRUNGEN).forEach { englisch[it.symbol] = it.en }
        d.basiswerte.forEach { englisch[it.s] = it.nameEn }
        Symbols.register(list, englisch)
    }

    private fun currencyOf(w: String): String = when (w) {
        "" -> "EUR"
        "GBp", "GBX" -> "GBP"
        else -> w
    }

    fun typeOf(k: String): AssetType = when (k) {
        "INDEX" -> AssetType.INDEX
        "ROHSTOFF" -> AssetType.COMMODITY
        "WAEHRUNG" -> AssetType.CURRENCY
        "KRYPTO" -> AssetType.CRYPTO
        else -> AssetType.STOCK
    }

    // Key as in Industry, otherwise null.
    fun industryOf(symbol: String): String? {
        val d = data ?: return null
        return d.aktien.firstOrNull { it.s == symbol }?.i ?: d.etfs.firstOrNull { it.s == symbol }?.i
    }

    fun indexName(code: String): String = INDEX_NAMES[code] ?: code

    private val INDEX_NAMES = mapOf(
        "SP500" to "S&P 500", "NDX" to "Nasdaq 100", "DJIA" to "Dow Jones", "RUSSELL2000" to "Russell 2000",
        "DAX" to "DAX", "MDAX" to "MDAX", "SDAX" to "SDAX", "TECDAX" to "TecDAX", "ESTX50" to "Euro Stoxx 50",
        "STOXX600" to "Stoxx Europe 600", "FTSE100" to "FTSE 100", "CAC40" to "CAC 40", "SMI" to "SMI", "AEX" to "AEX",
        "IBEX35" to "IBEX 35", "FTSEMIB" to "FTSE MIB", "ATX" to "ATX", "OMXS30" to "OMX Stockholm 30",
        "OMXC25" to "OMX Copenhagen 25", "OBX" to "OBX", "OMXH25" to "OMX Helsinki 25", "NIKKEI225" to "Nikkei 225",
        "MSCIWORLD" to "MSCI World", "FTSEALLWORLD" to "FTSE All-World", "MSCIACWI" to "MSCI ACWI",
        "MSCIEM" to "MSCI Emerging Markets", "MSCIEUROPE" to "MSCI Europe",
    )

    // For the flag symbol in the filter, empty stands for world.
    fun indexCountry(code: String): String = when (code) {
        "SP500", "NDX", "DJIA", "RUSSELL2000" -> "US"
        "DAX", "MDAX", "SDAX", "TECDAX" -> "DE"
        "ESTX50", "STOXX600", "MSCIEUROPE" -> "EU"
        "FTSE100" -> "GB"; "CAC40" -> "FR"; "SMI" -> "CH"; "AEX" -> "NL"; "IBEX35" -> "ES"; "FTSEMIB" -> "IT"; "ATX" -> "AT"
        "OMXS30" -> "SE"; "OMXC25" -> "DK"; "OBX" -> "NO"; "OMXH25" -> "FI"; "NIKKEI225" -> "JP"
        else -> ""
    }
}

// Sectors as fixed keys, the texts are in the language layer.
object Industry {
    val STOCK_KEYS = listOf(
        "ALKOHOL_TABAK", "BANKEN", "BAU", "BERGBAU", "HOLDINGS", "BIOTECH", "CHEMIE", "COMPUTER", "DIENSTLEISTUNGEN",
        "ELEKTRO", "HALBLEITER", "VERSORGER", "FAHRZEUGE", "LUFTFAHRT", "FORST", "GASTGEWERBE", "GESUNDHEIT", "HANDEL",
        "IMMOBILIEN", "SOFTWARE", "EINZELHANDEL", "KONSUM", "MASCHINEN", "NAHRUNG", "PHARMA", "MEDIEN", "ROHSTOFFE",
        "TELEKOM", "TEXTIL", "UMWELT", "VERKEHR", "VERSICHERUNG", "OEL_GAS",
    )
    val ETF_KEYS = listOf("SEKTORUEBERGREIFEND", "LARGE_CAPS", "MID_CAPS", "SMALL_CAPS", "UNTERNEHMENSANLEIHEN", "STAATSANLEIHEN", "GELDMARKT")
    val ALL = STOCK_KEYS + ETF_KEYS
}

object Region {
    val ALL = listOf("ASIEN_PAZIFIK", "DEUTSCHLAND", "EUROPA", "GLOBAL", "NORDAMERIKA", "SCHWELLENLAENDER")

    fun ofCountry(c: String): String = when (c) {
        "DE" -> "DEUTSCHLAND"
        "US", "CA", "BM", "KY" -> "NORDAMERIKA"
        "JP", "AU", "NZ", "HK", "SG", "KR", "TW" -> "ASIEN_PAZIFIK"
        "CN", "IN", "BR", "MX", "ZA", "SA", "AE", "TR", "ID", "TH", "MY", "PH", "CL", "PE", "CO", "AR", "UY", "IL", "EG", "QA", "KW", "VN", "KE", "NG", "MA", "PK", "BD" -> "SCHWELLENLAENDER"
        "AT", "BE", "CH", "CZ", "DK", "ES", "FI", "FR", "GB", "GR", "HU", "IE", "IS", "IT", "LI", "LU", "MC", "NL", "NO", "PL", "PT", "SE", "RO", "BG", "HR", "SK", "SI", "EE", "LV", "LT", "CY", "MT", "JE", "GG", "IM", "GI" -> "EUROPA"
        else -> "GLOBAL"
    }
}
