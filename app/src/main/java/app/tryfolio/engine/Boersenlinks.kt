package app.tryfolio.engine

// Exchanges whose prices the app does not fetch itself (instead a link to the exchange's page):
// The country sheet shows a line "Kurse an der ..." (prices at the ...) there, which opens the exchange's page for humans in the built-in browser.
// Source of the addresses: own check of 06.11.2026 (home page or price or market page of the exchange).
object Boersenlinks {
    // selbst: the person opens the page in the app's browser (the page does its check there themselves), the app then reads the displayed values
    // (SeitenLeser) and stores them for a week; waehrung = currency of the page if it names none
    data class Link(val name: String, val adresse: String, val waehrung: String = "", val selbst: Boolean = false)

    const val SELBST_GUELTIG_MS = 7 * 24 * 3_600_000L

    val NACH_LAND: Map<String, Link> = mapOf(
        "NG" to Link("Nigerian Exchange", "https://ngxgroup.com/exchange/data/equities-price-list/"),
        "KE" to Link("Nairobi Securities Exchange", "https://www.nse.co.ke/dataservices/market-statistics/"),
        "TZ" to Link("Dar es Salaam Stock Exchange", "https://dse.co.tz/"),
        "RO" to Link("Bukarester Börse", "https://www.bvb.ro/FinancialInstruments/Markets/Shares"),
        "LU" to Link("Luxemburger Börse", "https://www.luxse.com/market-overview/market-statistics"),
        "OM" to Link("Muscat Stock Exchange", "https://www.msx.om/"),
        "BW" to Link("Botswana Stock Exchange", "https://www.bse.co.bw/"),
        "GH" to Link("Ghana Stock Exchange", "https://gse.com.gh/", "GHS", selbst = true),
        "MU" to Link("Stock Exchange of Mauritius", "https://www.stockexchangeofmauritius.com/products-market-data/equities-board/market-watch/official"),
        "JO" to Link("Amman Stock Exchange", "https://www.ase.com.jo/en/daily_summary"),
        "PH" to Link("Philippine Stock Exchange", "https://edge.pse.com.ph/"),
        "BG" to Link("Bulgarische Börse Sofia", "https://www.bse-sofia.bg/"),
        "GE" to Link("Georgische Börse", "https://www.gse.ge/en/capitalizations", "GEL", selbst = true),
        "KZ" to Link("Astana International Exchange", "https://market.aixkz.com/", "USD", selbst = true),
        "AR" to Link("Bolsas y Mercados Argentinos", "https://open.bymadata.com.ar/"),
        "BH" to Link("Bahrain Bourse", "https://bahrainbourse.com/en/Quotes%20and%20Market/Stocks/daily-trading-summary", "BHD", selbst = true),
        "TN" to Link("Börse Tunis", "https://tunis-stockexchange.com/marche-principal", "TND", selbst = true),
        "MN" to Link("Mongolische Börse", "https://open.mse.mn/securities", "MNT", selbst = true),
        "SK" to Link("Börse Bratislava", "https://www.bsse.sk/bcpb/en/market-data/statistics/monthly/", "EUR", selbst = true),
        "RW" to Link("Rwanda Stock Exchange", "https://rse.rw/equities-market", "RWF", selbst = true),
        "UZ" to Link("Börse Taschkent", "https://uzse.uz/isu_infos/STK?locale=en", "UZS", selbst = true),
        // Pages with bot check or block (text only on tap, see Rss.isAutoReadable)
        "IS" to Link("Nasdaq Island", "https://www.nasdaq.com/european-market-activity/shares"),
        "CL" to Link("Bolsa de Santiago", "https://www.bolsadesantiago.com/"),
        "KW" to Link("Boursa Kuwait", "https://www.boursakuwait.com.kw/"),
        "CO" to Link("Bolsa de Valores de Colombia", "https://www.bvc.com.co/"),
        "JM" to Link("Jamaica Stock Exchange", "https://www.jamstockex.com/"),
        "ZM" to Link("Lusaka Securities Exchange", "https://www.luse.co.zm/"),
        "ZW" to Link("Zimbabwe Stock Exchange", "https://www.zse.co.zw/", "ZWG", selbst = true),
        "AM" to Link("Armenische Börse", "https://amx.am/en", "AMD", selbst = true),
        "AZ" to Link("Baku Stock Exchange", "https://www.bfb.az/en/market-watch"),
        // Countries without index and without price fetch: the exchange's page for humans
        "LA" to Link("Lao Securities Exchange", "https://www.lsx.com.la/"),
        "NA" to Link("Namibian Stock Exchange", "https://www.nsx.com.na/"),
        "KH" to Link("Cambodia Securities Exchange", "https://csx.com.kh/"),
        "MT" to Link("Börse Malta", "https://www.borzamalta.com.mt/"),
        "UG" to Link("Uganda Securities Exchange", "https://www.use.or.ug/"),
        "MW" to Link("Malawi Stock Exchange", "https://mse.co.mw/"),
        // not reachable
        "EG" to Link("Egyptian Exchange", "https://www.egx.com.eg/en/homepage.aspx", "EGP", selbst = true),
        "LB" to Link("Börse Beirut", "https://www.bse.com.lb/", "USD", selbst = true),
        "RS" to Link("Belgrader Börse", "https://www.belex.rs/", "RSD", selbst = true),
        "UA" to Link("PFTS Ukraine", "https://www.pfts.ua/", "UAH", selbst = true),
    )

    // Exchanges with self-fetch: blocked, with a check or without a free interface (BYMA and Bahrain only with a key: Bahrain also self-fetch,
    // Argentina link only). On desktop and iOS there is no built-in browser, there the link opens externally.
    fun scrapeLinkFor(a2: String): Link? = NACH_LAND[a2]?.takeIf { it.selbst }

    // Fetched exchanges need no link (exception Kazakhstan: KASE is fetched, AIX is not)
    fun forItem(a2: String): Link? = NACH_LAND[a2]
}
