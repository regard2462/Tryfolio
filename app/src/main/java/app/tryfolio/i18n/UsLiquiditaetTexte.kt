package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte fuer die US-Dollar-Liquiditaets- und Staatsanleihe-Karte (F9-1).
// Ein Schluessel je Text, Platzhalter {0}, {1} ... fuer Werte.
internal object UsLiquiditaetTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    // Auktionsbezeichnung aus Laufzeit ("9-Year 10-Month", Zusatz " TIPS") und Typ ("Note") der Fiscal-Data-API.
    // Deutsch: "TIPS-Note 9 Jahre 10 Monate", "T-Bill 13 Wochen". Englisch bleibt die Schreibweise des Treasury.
    fun auktionName(laufzeit: String, typ: String, deutsch: Boolean): String {
        if (!deutsch) return "$laufzeit $typ".trim()
        val tips = laufzeit.contains("TIPS")
        val einheiten = listOf("Year" to ("Jahr" to "Jahre"), "Month" to ("Monat" to "Monate"), "Week" to ("Woche" to "Wochen"), "Day" to ("Tag" to "Tage"))
        val teile = Regex("(\\d+)-(Year|Month|Week|Day)").findAll(laufzeit).map { m ->
            val n = m.groupValues[1].toInt()
            val (eins, viele) = einheiten.first { it.first == m.groupValues[2] }.second
            "$n " + if (n == 1) eins else viele
        }.toList()
        val art = when (typ.trim()) {
            "Bill" -> "T-Bill"; "Note" -> "T-Note"; "Bond" -> "T-Bond"; "CMB" -> "Cash Management Bill"; "FRN" -> "Floater"
            "TIPS" -> "TIPS"; else -> typ.trim()
        }
        val name = if (tips && art != "TIPS") "TIPS-" + art.removePrefix("T-") else art
        return if (teile.isEmpty()) "$laufzeit $typ".trim() else name + " " + teile.joinToString(" ")
    }

    // Ländername aus der TIC-Tabelle ("China, Mainland", "United Kingdom") in der Sprache der App.
    // Unbekannte Namen (Sammelzeilen) bleiben, wie die Quelle sie schreibt.
    fun glaeubigerLand(name: String, deutsch: Boolean): String {
        val n = name.trim()
        val iso = TIC_ISO[n.lowercase()] ?: ENGLISCH_ISO[n.lowercase()] ?: return n
        if (deutsch) DE_LAND[iso]?.let { return it }
        if (!deutsch) EN_LAND[iso]?.let { return it }
        return java.util.Locale("", iso).getDisplayCountry(if (deutsch) java.util.Locale.GERMAN else java.util.Locale.ENGLISH).ifBlank { n }
    }

    private val TIC_ISO = mapOf(
        "china, mainland" to "CN", "korea, south" to "KR", "korea" to "KR", "south korea" to "KR", "taiwan" to "TW",
        "hong kong" to "HK", "macau" to "MO", "macao" to "MO", "united kingdom" to "GB", "turkey" to "TR", "türkiye" to "TR",
        "czech republic" to "CZ", "russia" to "RU", "vietnam" to "VN", "bahamas" to "BS", "netherlands" to "NL",
        "british virgin islands" to "VG", "cayman islands" to "KY", "united arab emirates" to "AE", "ireland" to "IE",
    )
    private val ENGLISCH_ISO: Map<String, String> by lazy {
        java.util.Locale.getISOCountries().associateBy { java.util.Locale("", it).getDisplayCountry(java.util.Locale.ENGLISH).lowercase() }
    }
    private val DE_LAND = mapOf(
        "CN" to "China (Festland)", "KR" to "Südkorea", "TW" to "Taiwan", "HK" to "Hongkong", "MO" to "Macau",
        "GB" to "Großbritannien", "US" to "USA", "KY" to "Kaimaninseln", "VG" to "Britische Jungferninseln",
        "AE" to "Vereinigte Arabische Emirate", "TR" to "Türkei", "CZ" to "Tschechien",
    )
    private val EN_LAND = mapOf(
        "CN" to "China (mainland)", "KR" to "South Korea", "TW" to "Taiwan", "HK" to "Hong Kong", "MO" to "Macao",
        "GB" to "United Kingdom", "US" to "United States", "TR" to "Türkiye",
    )

    private val DE = mapOf(
        "titel" to "US-Dollar-Liquidität und Staatsanleihen",
        "unter" to "TGA, Reverse Repo, SOFR, Auktionen und Auslandsgläubiger",
        "gebunden" to "Gebundene Liquidität (TGA und RRP)",
        "tga" to "TGA-Kontostand (US-Finanzministerium)",
        "rrp" to "Overnight Reverse Repo (NY Fed)",
        "sofr" to "SOFR-Tagesgeldsatz",
        "sofrVol" to "Volumen {0} Mrd. USD",
        "schuld" to "US-Bundesschuld (brutto)",
        "schuldSeit" to "{0} Mrd. USD seit {1}",
        "mrdUsd" to "{0} Mrd. USD",
        "lage.ENTSPANNEND" to "Zufluss in den Markt",
        "lage.NEUTRAL" to "Stabil",
        "lage.ENTZIEHEND" to "Abfluss aus dem Markt",
        "auktionenTitel" to "Jüngste US-Staatsanleihe-Auktionen",
        "btc" to "Nachfrage {0}x",
        "ticTitel" to "Top-Auslandsgläubiger (US-Staatsanleihen)",
        "ticStand" to "Stand {0}",
        "stand" to "Stand {0}",
        "mehr" to "Details anzeigen",
        "weniger" to "Weniger anzeigen",
        "quellen" to "Quellen: U.S. Treasury Fiscal Data und TreasuryDirect, Federal Reserve Bank of New York, U.S. Treasury TIC",
        "info" to "Das Treasury General Account (TGA) ist das Girokonto der US-Regierung bei der Federal Reserve. Die Overnight Reverse Repo Facility (ON RRP) parkt überschüssige Geldmarktmittel bei der NY Fed. Steigen TGA und RRP gemeinsam, wird dem Bankensystem Dollar-Liquidität entzogen. Sinken sie, fließt Liquidität in den Markt zurück. Der SOFR misst den besicherten Übernacht-Geldmarktzins. Die Bid-to-Cover-Quote zeigt, wie stark US-Staatsanleihe-Auktionen überzeichnet waren. Die TIC-Daten nennen die größten ausländischen Halter von US-Staatsanleihen.",
    )

    private val EN = mapOf(
        "titel" to "US dollar liquidity and Treasuries",
        "unter" to "TGA, Reverse Repo, SOFR, auctions and foreign holders",
        "gebunden" to "Drained liquidity (TGA and RRP)",
        "tga" to "TGA cash balance (US Treasury)",
        "rrp" to "Overnight Reverse Repo (NY Fed)",
        "sofr" to "SOFR overnight rate",
        "sofrVol" to "Volume {0} bn USD",
        "schuld" to "US federal debt (gross)",
        "schuldSeit" to "{0} bn USD since {1}",
        "mrdUsd" to "{0} bn USD",
        "lage.ENTSPANNEND" to "Adding liquidity",
        "lage.NEUTRAL" to "Steady",
        "lage.ENTZIEHEND" to "Draining liquidity",
        "auktionenTitel" to "Recent US Treasury auctions",
        "btc" to "Bid to cover {0}x",
        "ticTitel" to "Major foreign holders (US Treasuries)",
        "ticStand" to "As of {0}",
        "stand" to "As of {0}",
        "mehr" to "Show details",
        "weniger" to "Show less",
        "quellen" to "Sources: U.S. Treasury Fiscal Data and TreasuryDirect, Federal Reserve Bank of New York, U.S. Treasury TIC",
        "info" to "The Treasury General Account (TGA) is the US government checking account at the Federal Reserve. The Overnight Reverse Repo Facility (ON RRP) absorbs money market cash at the NY Fed. When TGA and RRP rise together, dollar liquidity is drained from bank reserves. When they fall, liquidity returns to markets. SOFR measures the secured overnight financing rate. The bid to cover ratio shows auction demand for US Treasuries. TIC data lists the largest foreign holders of US government debt.",
    )
}
