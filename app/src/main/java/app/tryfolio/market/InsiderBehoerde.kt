package app.tryfolio.market

// Zuordnung einer Aktie zur Behoerde, die ihre Insidermeldungen fuehrt. Nach Art. 19 MAR meldet die Fuehrungskraft an
// die Behoerde des Sitzstaats des Emittenten, nicht des Handelsplatzes. Zuerst zaehlt deshalb der Sitzstaat (Land der
// ISIN, sonst Sitzland laut GLEIF, sonst Land im Katalog); die Endung der Boerse ist nur Ersatz. Zweitnotierungen
// (niederlaendische Firma in Paris, daenische in Frankfurt, US-Werte mit .DE) bekommen so die Meldungen der Heimatbehoerde.
object InsiderBehoerde {
    // Laender, deren ISIN nur den Ort der Registrierung nennt, nicht den Sitz der Verwaltung
    private val DOMIZIL = setOf("KY", "BM", "VG", "BS", "PA", "MH", "CW", "GI", "LR", "MU", "BB", "AN")

    // ISIN-Vorsilben ohne Land (internationale Wertpapiere)
    private val OHNE_LAND = setOf("XS", "EU", "XA", "XB", "XC", "XD", "XF")

    // Kanalinseln und Isle of Man melden an die britische Aufsicht
    private fun land(code: String) = when (code) { "JE", "GG", "IM" -> "GB"; else -> code }

    // Land der ISIN; null bei ungueltiger oder internationaler Vorsilbe
    fun isinLand(isin: String): String? {
        if (isin.length != 12) return null
        val p = isin.take(2).uppercase()
        if (!p.all { it in 'A'..'Z' } || p in OHNE_LAND) return null
        return land(p)
    }

    private fun zweistellig(s: String) = s.trim().uppercase().takeIf { it.length == 2 && it.all { c -> c in 'A'..'Z' } }?.let { land(it) }

    // Sitzstaat des Emittenten. Reihenfolge: Land der ISIN, GLEIF-Land (wenn schon geladen), Katalogland. ISINs von
    // Registerorten (Kaimaninseln, Bermuda ...) und US-ISINs von Hinterlegungsscheinen auslaendischer Firmen zaehlen
    // erst, wenn nichts anderes vorliegt. null, wenn nichts bekannt ist.
    fun sitzland(symbol: String, isin: String, katalogLand: String = "", gleifLand: String = ""): String? {
        val k = zweistellig(katalogLand)
        val g = zweistellig(gleifLand)
        val i = isinLand(isin)
        val hinterlegung = i == "US" && ((k != null && k != "US") || (g != null && g != "US"))
        return when {
            i != null && i !in DOMIZIL && !hinterlegung -> i
            g != null && g !in DOMIZIL -> g
            k != null && k !in DOMIZIL -> k
            g != null -> g
            k != null -> k
            i != null && !hinterlegung -> i
            else -> null
        }
    }

    private val US_KUERZEL = Regex("^[A-Z]{1,5}$")

    // US-Kuerzel eines US-Werts, der unter einer Auslandsendung notiert (.DE, .F, .MI ...): die SEC fuehrt ihn unter dem
    // Kuerzel der US-Notierung. notierung: gemerkte US-Notierung (optionsNotierung), sonst der Symbolstamm. null bei
    // Symbolen ohne Endung und bei Werten, deren Sitzstaat nicht die USA sind.
    fun usKuerzel(symbol: String, isin: String, notierung: String? = null, katalogLand: String = "", gleifLand: String = ""): String? {
        val s = symbol.uppercase()
        if ('.' !in s) return null
        if (sitzland(s, isin, katalogLand, gleifLand) != "US") return null
        notierung?.uppercase()?.takeIf { US_KUERZEL.matches(it) }?.let { return it }
        return s.substringBefore('.').takeIf { US_KUERZEL.matches(it) }
    }

    // Laender mit eigener Karte oder eigenem Register: US (SEC), DE (BaFin), SE, FR, NL, CH und GB (Landesstaende).
    val EIGENE_KARTEN = setOf("US", "DE", "SE", "FR", "NL", "CH", "GB")

    // Laender, deren Meldungen die App je Aktie holt oder aus eigenen Dateien liest (Ort mit Kennung).
    val JE_AKTIE: Set<String> = InsiderEuropa.LAENDER.toSet() + setOf("IN", "HK", "AU", "CA", "LK", "OM", "EG", "NG", "KW", "QA", "BR", "KR", "TW")
}
