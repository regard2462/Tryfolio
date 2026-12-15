package app.tryfolio.engine

// Gezeichnetes Symbol statt der Buchstaben fuer Rohstoffe (0.89): Kuerzel eines Terminkontrakts (Yahoo, Endung =F) zu einer Art.
// Die Zeichnungen liegen in ui/RohstoffBilder.kt. Rohstoff-ETCs und -ETFs (engine/Rohstoffe.kt) bekommen das Symbol ihres
// Schluessels nur dort, wo kein Logo geladen wird. Aktien, Krypto und alles Uebrige haben keins.
object RohstoffSymbol {
    enum class Art {
        GOLD, SILBER, PLATIN, PALLADIUM, KUPFER, ALUMINIUM, URAN,
        OEL, HEIZOEL, BENZIN, ERDGAS,
        WEIZEN, HAFER, MAIS, SOJA, SOJAOEL, REIS, KAFFEE, KAKAO, ZUCKER, BAUMWOLLE, ORANGE, RIND, SCHWEIN,
        KORB, MINEN,
        // Terminkontrakte auf Aktienindizes (ES, NQ, YM, RTY): kein Rohstoff, ein neutrales Kurvenzeichen
        INDEXTERMIN,
    }

    // Kuerzel ohne =F zur Art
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

    // Schluessel aus Rohstoffe.schluessel (ETCs, ETFs) zur Art
    private val SCHLUESSEL: Map<String, Art> = mapOf(
        "GOLD" to Art.GOLD, "SILBER" to Art.SILBER, "PLATIN" to Art.PLATIN, "PALLADIUM" to Art.PALLADIUM,
        "OEL" to Art.OEL, "GAS" to Art.ERDGAS, "KUPFER" to Art.KUPFER,
        "WEIZEN" to Art.WEIZEN, "MAIS" to Art.MAIS, "KAFFEE" to Art.KAFFEE, "KAKAO" to Art.KAKAO, "ZUCKER" to Art.ZUCKER,
        "KORB" to Art.KORB, "MINEN" to Art.MINEN,
    )

    // Physisch besicherte Edelmetall-ETFs und -ETCs: nur das Symbol, ohne die Rohstoff-Seiten von Rohstoffe.ZUORDNUNG.
    // Minenaktien-ETFs (GDX, GDXJ, SIL, SILJ) und gehebelte Produkte stehen bewusst nicht hier.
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

    // Art des Symbols, null bei allem ohne Rohstoffzeichen (Aktie, Krypto, Fonds ohne Rohstoffschluessel)
    fun art(symbol: String): Art? {
        val s = symbol.uppercase()
        if (s.endsWith("=F")) return TERMIN[s.removeSuffix("=F")]
        return Rohstoffe.schluessel(s)?.let { SCHLUESSEL[it] } ?: PHYSISCH[s]
    }

    // Elementkuerzel auf dem Barren, null bei Arten ohne Barren (Kupfer hat eine eigene Kachel mit Cu im Bild)
    fun element(art: Art): String? = when (art) {
        Art.GOLD -> "Au"
        Art.SILBER -> "Ag"
        Art.PLATIN -> "Pt"
        Art.PALLADIUM -> "Pd"
        Art.ALUMINIUM -> "Al"
        else -> null
    }

    // Hintergrundfarbe (ARGB) im farbigen Modus, passend zur Sache und dezent. Schrift und Symbol folgen per aufFarbe().
    // Kein reines Ampelgruen oder -rot: die stehen fuer die Kursrichtung.
    // dunkel: im dunklen Erscheinungsbild werden die fast schwarzen Energiefarben zu mittlerem Schiefergrau, sonst verschwindet der Kreis auf der Karte.
    fun farbe(art: Art, dunkel: Boolean = false): Long = if (dunkel) when (art) {
        Art.OEL -> 0xFF5A6474
        Art.HEIZOEL -> 0xFF667080
        Art.BENZIN -> 0xFF707A8A
        else -> farbe(art, false)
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
