package app.tryfolio.engine

// Drawn symbol instead of the letters for commodities (0.89): ticker of a futures contract (Yahoo, suffix =F) to a kind.
// The drawings are in ui/RohstoffBilder.kt. Commodity ETCs and ETFs (engine/Rohstoffe.kt) get the symbol of their
// key only where no logo is loaded. Stocks, crypto and everything else have none.
object RohstoffSymbol {
    enum class Art {
        GOLD, SILBER, PLATIN, PALLADIUM, KUPFER, ALUMINIUM, URAN,
        OEL, HEIZOEL, BENZIN, ERDGAS,
        WEIZEN, HAFER, MAIS, SOJA, SOJAOEL, REIS, KAFFEE, KAKAO, ZUCKER, BAUMWOLLE, ORANGE, RIND, SCHWEIN,
        KORB, MINEN,
        // Futures contracts on stock indices (ES, NQ, YM, RTY): not a commodity, a neutral curve sign
        INDEXTERMIN,
    }

    // Ticker without =F to kind
    private val TERMIN: Map<String, Art> = mapOf(
        "GC" to Art.GOLD, "MGC" to Art.GOLD, "SI" to Art.SILBER, "SIL" to Art.SILBER, "PL" to Art.PLATIN, "PA" to Art.PALLADIUM,
        "HG" to Art.KUPFER, "MHG" to Art.KUPFER, "ALI" to Art.ALUMINIUM, "UX" to Art.URAN,
        "CL" to Art.OEL, "MCL" to Art.OEL, "BZ" to Art.OEL, "HO" to Art.HEIZOEL, "RB" to Art.BENZIN,
        "NG" to Art.ERDGAS, "QG" to Art.ERDGAS, "TTF" to Art.ERDGAS,
        "ZW" to Art.WEIZEN, "KE" to Art.WEIZEN, "ZO" to Art.HAFER, "ZC" to Art.MAIS, "ZS" to Art.SOJA, "ZM" to Art.SOJA,
        "ZL" to Art.SOJAOEL, "ZR" to Art.REIS, "KC" to Art.KAFFEE, "CC" to Art.KAKAO, "SB" to Art.ZUCKER,
        "CT" to Art.BAUMWOLLE, "OJ" to Art.ORANGE, "LE" to Art.RIND, "GF" to Art.RIND, "HE" to Art.SCHWEIN,
        "ES" to Art.INDEXTERMIN, "NQ" to Art.INDEXTERMIN, "YM" to Art.INDEXTERMIN, "RTY" to Art.INDEXTERMIN,
        "MES" to Art.INDEXTERMIN, "MNQ" to Art.INDEXTERMIN,
    )

    // Key from Rohstoffe.schluessel (ETCs, ETFs) to kind
    private val SCHLUESSEL: Map<String, Art> = mapOf(
        "GOLD" to Art.GOLD, "SILBER" to Art.SILBER, "PLATIN" to Art.PLATIN, "PALLADIUM" to Art.PALLADIUM,
        "OEL" to Art.OEL, "GAS" to Art.ERDGAS, "KUPFER" to Art.KUPFER,
        "WEIZEN" to Art.WEIZEN, "MAIS" to Art.MAIS, "KAFFEE" to Art.KAFFEE, "KAKAO" to Art.KAKAO, "ZUCKER" to Art.ZUCKER,
        "KORB" to Art.KORB, "MINEN" to Art.MINEN,
    )

    // Physically backed precious metal ETFs and ETCs: only the symbol, without the commodity pages of Rohstoffe.ZUORDNUNG.
    // Mining stock ETFs (GDX, GDXJ, SIL, SILJ) and leveraged products are deliberately not listed here.
    private val PHYSISCH: Map<String, Art> = buildMap {
        for (s in listOf(
            "GLD", "IAU", "GLDM", "SGOL", "BAR", "AAAU", "OUNZ", "PHYS", "GLDW", "EWG2.DE", "4GLD.DE", "GLDA.DE",
            "IGLN.L", "SGLN.L", "SGLD.L", "XGLD.L", "PHAU.L", "IGLN.MI", "SGLN.MI", "IGLN.AS", "SGLD.MI", "EGLN.L", "GBS.L",
            "VZLD.DE", "VZLC.DE", "IGLN.SW", "SGLN.SW",
        )) put(s, Art.GOLD)
        for (s in listOf("SLV", "SIVR", "PSLV", "SSLN.L", "ISLN.L", "PHAG.L", "XSLR.L", "SLVR.L", "ISLN.MI", "SSLN.MI", "ISLN.SW")) put(s, Art.SILBER)
        for (s in listOf("PPLT", "PHPT.L", "SPPP.L")) put(s, Art.PLATIN)
        for (s in listOf("PALL", "PHPD.L", "SPPD.L")) put(s, Art.PALLADIUM)
    }

    // Kind of the symbol, null for everything without a commodity sign (stock, crypto, funds without commodity key)
    fun kindFor(symbol: String): Art? {
        val s = symbol.uppercase()
        if (s.endsWith("=F")) return TERMIN[s.removeSuffix("=F")]
        return Rohstoffe.keyOf(s)?.let { SCHLUESSEL[it] } ?: PHYSISCH[s]
    }

    // Element symbol on the bar, null for kinds without a bar (copper has its own tile with Cu in the picture)
    fun elementSymbol(art: Art): String? = when (art) {
        Art.GOLD -> "Au"
        Art.SILBER -> "Ag"
        Art.PLATIN -> "Pt"
        Art.PALLADIUM -> "Pd"
        Art.ALUMINIUM -> "Al"
        else -> null
    }

    // Background color (ARGB) in color mode, fitting the subject and subtle. Text and symbol follow via contentColorOn().
    // No pure traffic-light green or red: those stand for price direction.
    // dunkel: in the dark theme the almost black energy colors become medium slate gray, otherwise the circle disappears on the card.
    fun colorFor(art: Art, dunkel: Boolean = false): Long = if (dunkel) when (art) {
        Art.OEL -> 0xFF5A6474
        Art.HEIZOEL -> 0xFF667080
        Art.BENZIN -> 0xFF707A8A
        else -> colorFor(art, false)
    } else when (art) {
        Art.GOLD -> 0xFFC9A227
        Art.SILBER -> 0xFF9AA3AB
        Art.PLATIN -> 0xFFB4C0CE
        Art.PALLADIUM -> 0xFF7D858C
        Art.KUPFER -> 0xFFB5623F
        Art.ALUMINIUM -> 0xFFC6CBD0
        Art.URAN -> 0xFFE6D23A
        Art.OEL -> 0xFF383A40
        Art.HEIZOEL -> 0xFF4A4B52
        Art.BENZIN -> 0xFF565B66
        Art.ERDGAS -> 0xFF3B7DD8
        Art.WEIZEN -> 0xFFD9B44A
        Art.HAFER -> 0xFFD8C07A
        Art.MAIS -> 0xFFE3BB3C
        Art.SOJA -> 0xFF8A9A4B
        Art.SOJAOEL -> 0xFFB3A646
        Art.REIS -> 0xFFE6DCC0
        Art.KAFFEE -> 0xFF6F4E37
        Art.KAKAO -> 0xFF5A3A2A
        Art.ZUCKER -> 0xFFEFE6D8
        Art.BAUMWOLLE -> 0xFFE4E7EE
        Art.ORANGE -> 0xFFE8892B
        Art.RIND -> 0xFF8B4A3A
        Art.SCHWEIN -> 0xFFD99AA6
        Art.KORB -> 0xFF8A7A5A
        Art.MINEN -> 0xFF7A6A55
        Art.INDEXTERMIN -> 0xFF5A6B80
    }
}
