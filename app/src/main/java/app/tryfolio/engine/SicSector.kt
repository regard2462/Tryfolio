package app.tryfolio.engine

// Sector and industry in the wording of Yahoo from the SIC code of the SEC, for the look back at the valuation models (ValuationBacktest): the models choose by
// sector and industry (Bewertungsrouter, BullBear.isCyclical), and the SEC knows the code also for companies that were taken over. SIC is older and coarser than
// Yahoo's own classification, so single companies are treated differently from today's page (Visa: business services instead of credit services).
object SicSector {

    class Entry(val sector: String, val industry: String)

    private class Range(val from: Int, val to: Int, val sector: String, val industry: String)

    // The first matching range counts, so exceptions stand before the range that contains them
    private val RANGES = listOf(
        Range(100, 999, "Consumer Defensive", "Farm Products"),
        Range(1200, 1299, "Energy", "Thermal Coal"),
        Range(1300, 1399, "Energy", "Oil & Gas E&P"),
        Range(1000, 1499, "Basic Materials", "Other Industrial Metals & Mining"),
        Range(1520, 1531, "Consumer Cyclical", "Residential Construction"),
        Range(1500, 1799, "Industrials", "Engineering & Construction"),
        Range(2080, 2089, "Consumer Defensive", "Beverages"),
        Range(2000, 2099, "Consumer Defensive", "Packaged Foods"),
        Range(2100, 2199, "Consumer Defensive", "Tobacco"),
        Range(2200, 2399, "Consumer Cyclical", "Apparel Manufacturing"),
        Range(2400, 2499, "Basic Materials", "Lumber & Wood Production"),
        Range(2500, 2599, "Consumer Cyclical", "Furnishings, Fixtures & Appliances"),
        Range(2600, 2699, "Consumer Cyclical", "Packaging & Containers"),
        Range(2700, 2799, "Communication Services", "Publishing"),
        Range(2835, 2836, "Healthcare", "Biotechnology"),
        Range(2830, 2839, "Healthcare", "Drug Manufacturers - General"),
        Range(2840, 2844, "Consumer Defensive", "Household & Personal Products"),
        Range(2800, 2899, "Basic Materials", "Chemicals"),
        Range(2900, 2999, "Energy", "Oil & Gas Integrated"),
        Range(3000, 3199, "Consumer Cyclical", "Footwear & Accessories"),
        Range(3200, 3299, "Basic Materials", "Building Materials"),
        Range(3300, 3399, "Basic Materials", "Steel"),
        Range(3400, 3499, "Industrials", "Metal Fabrication"),
        Range(3570, 3579, "Technology", "Computer Hardware"),
        Range(3500, 3599, "Industrials", "Specialty Industrial Machinery"),
        Range(3630, 3659, "Consumer Cyclical", "Furnishings, Fixtures & Appliances"),
        Range(3660, 3669, "Technology", "Communication Equipment"),
        Range(3670, 3679, "Technology", "Semiconductors"),
        Range(3600, 3699, "Industrials", "Electrical Equipment & Parts"),
        Range(3711, 3713, "Consumer Cyclical", "Auto Manufacturers"),
        Range(3714, 3719, "Consumer Cyclical", "Auto Parts"),
        Range(3720, 3729, "Industrials", "Aerospace & Defense"),
        Range(3760, 3769, "Industrials", "Aerospace & Defense"),
        Range(3700, 3799, "Industrials", "Farm & Heavy Construction Machinery"),
        Range(3826, 3826, "Healthcare", "Diagnostics & Research"),
        Range(3840, 3859, "Healthcare", "Medical Devices"),
        Range(3800, 3899, "Technology", "Scientific & Technical Instruments"),
        Range(3900, 3999, "Consumer Cyclical", "Leisure"),
        Range(4000, 4099, "Industrials", "Railroads"),
        Range(4400, 4499, "Consumer Cyclical", "Travel Services"),
        Range(4500, 4599, "Industrials", "Airlines"),
        Range(4600, 4699, "Energy", "Oil & Gas Midstream"),
        Range(4100, 4799, "Industrials", "Integrated Freight & Logistics"),
        Range(4800, 4899, "Communication Services", "Telecom Services"),
        Range(4950, 4959, "Industrials", "Waste Management"),
        Range(4900, 4999, "Utilities", "Utilities - Regulated Electric"),
        Range(5122, 5122, "Healthcare", "Medical Distribution"),
        Range(5140, 5149, "Consumer Defensive", "Food Distribution"),
        Range(5000, 5199, "Industrials", "Industrial Distribution"),
        Range(5330, 5339, "Consumer Defensive", "Discount Stores"),
        Range(5400, 5499, "Consumer Defensive", "Grocery Stores"),
        Range(5810, 5819, "Consumer Cyclical", "Restaurants"),
        Range(5912, 5912, "Healthcare", "Pharmaceutical Retailers"),
        Range(5200, 5999, "Consumer Cyclical", "Specialty Retail"),
        Range(6000, 6099, "Financial Services", "Banks - Regional"),
        Range(6100, 6199, "Financial Services", "Credit Services"),
        Range(6200, 6299, "Financial Services", "Capital Markets"),
        Range(6324, 6324, "Healthcare", "Healthcare Plans"),
        Range(6300, 6411, "Financial Services", "Insurance - Diversified"),
        Range(6500, 6599, "Real Estate", "Real Estate Services"),
        Range(6798, 6798, "Real Estate", "REIT - Diversified"),
        Range(6700, 6799, "Financial Services", "Financial Conglomerates"),
        Range(7000, 7099, "Consumer Cyclical", "Lodging"),
        Range(7310, 7319, "Communication Services", "Advertising Agencies"),
        Range(7370, 7370, "Communication Services", "Internet Content & Information"),
        Range(7372, 7372, "Technology", "Software - Application"),
        Range(7371, 7379, "Technology", "Information Technology Services"),
        Range(7200, 7699, "Industrials", "Specialty Business Services"),
        Range(7800, 7999, "Communication Services", "Entertainment"),
        Range(8000, 8099, "Healthcare", "Medical Care Facilities"),
        Range(8200, 8299, "Consumer Defensive", "Education & Training Services"),
        Range(8700, 8799, "Industrials", "Consulting Services"),
    )

    fun entryFor(sic: String): Entry? {
        val n = sic.trim().toIntOrNull() ?: return null
        return RANGES.firstOrNull { n in it.from..it.to }?.let { Entry(it.sector, it.industry) }
    }
}
