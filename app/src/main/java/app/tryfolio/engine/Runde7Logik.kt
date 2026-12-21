package app.tryfolio.engine

// Pure calculation for the corrections from round 7 of the user test (0.81): reference price after market close, remembered comparison in
// the extended chart, suggestion "Meintest du" (did you mean) in the search.
object Runde7Logik {
    private const val TAG_MS = 86_400_000L

    // Reference price for the daily change of a price response. Before the market opens (Yahoo: PRE and PREPRE) the last regular close
    // is the reference, because regularMarketPreviousClose there is still the close before it. But if the exchange has already traded today (regularMs
    // is on the same day as now, in the exchange's time with versatzMs), it is the evening after market close and Yahoo reports PREPRE
    // only because the next session is not yet running: then the previous close applies as usual. Without it the last price.
    // vorKurs: there is a pre-market price. Without it (funds and securities without trading before the open, e.g. on Xetra at night) the
    // reference would be the last close itself and the display would show 0,00 % until the open: then the last session counts.
    fun bezugskurs(vorHandel: Boolean, regular: Double, prevClose: Double?, regularMs: Long?, versatzMs: Long?, jetzt: Long, vorKurs: Boolean = true): Double {
        return if (vorHandel && vorKurs && !heuteGehandelt(regularMs, versatzMs, jetzt)) regular else (prevClose?.takeIf { it > 0.0 } ?: regular)
    }

    private fun heuteGehandelt(regularMs: Long?, versatzMs: Long?, jetzt: Long): Boolean =
        regularMs != null && versatzMs != null && regularMs > 0L &&
            (regularMs + versatzMs).floorDiv(TAG_MS) == (jetzt + versatzMs).floorDiv(TAG_MS)

    // Does the display before the open, without a pre-market price, show the change of the last session (close against the close before)?
    // It then does not count as today's movement (Quote.heutePct).
    fun letzteSitzungAlsBezug(vorHandel: Boolean, vorKurs: Boolean, prevClose: Double?, regularMs: Long?, versatzMs: Long?, jetzt: Long): Boolean =
        vorHandel && !vorKurs && (prevClose ?: 0.0) > 0.0 && !heuteGehandelt(regularMs, versatzMs, jetzt)

    private fun normal(s: String): List<String> =
        s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }

    // Is there an exact one among the hits (ticker, name)? Same ticker, same name or a name that starts with the words of the
    // input ("AECOM" matches "AECOM", "Tesla" matches "Tesla, Inc.").
    fun genauerTreffer(begriff: String, treffer: List<Pair<String, String>>): Boolean {
        val w = normal(begriff)
        if (w.isEmpty() || w.sumOf { it.length } < 3) return false
        return treffer.any { (symbol, name) ->
            symbol.equals(begriff.trim(), ignoreCase = true) || normal(name).let { n -> n.size >= w.size && n.take(w.size) == w }
        }
    }

    // "Meintest du" only appears if the catalog found nothing, the online search is finished and none of its hits matches exactly.
    // While the search is running the suggestion is not shown: it would disappear again with the first hit.
    fun vorschlagZeigen(begriff: String, katalogLeer: Boolean, netzTreffer: List<Pair<String, String>>, sucheLaeuft: Boolean): Boolean =
        katalogLeer && !sucheLaeuft && !genauerTreffer(begriff, netzTreffer)
}

// The comparison in the extended chart is remembered in the settings like the indicators, per security: "SYMBOL|a,b;SYMBOL2|c".
// Drawings stay visible in the comparison and are converted for that from euro prices to the percent axis since the start.
object ChartVergleich {
    private const val MAX_WERTE = 40

    private fun eintraege(text: String): LinkedHashMap<String, List<String>> {
        val aus = LinkedHashMap<String, List<String>>()
        for (teil in text.split(';')) {
            val i = teil.indexOf('|')
            if (i <= 0) continue
            val liste = teil.substring(i + 1).split(',').filter { it.isNotBlank() }
            if (liste.isNotEmpty()) aus[teil.substring(0, i)] = liste
        }
        return aus
    }

    // Remembered comparison securities for a security (without itself)
    fun lesen(text: String, symbol: String): List<String> = eintraege(text)[symbol].orEmpty().filter { it != symbol }

    // New text with the list for symbol; an empty list deletes the entry, the last changed one is at the end, at most 40 securities
    fun schreiben(text: String, symbol: String, liste: List<String>): String {
        val alle = eintraege(text)
        alle.remove(symbol)
        val gut = liste.filter { it.isNotBlank() && it != symbol }.distinct()
        if (gut.isNotEmpty()) alle[symbol] = gut
        return alle.entries.toList().takeLast(MAX_WERTE).joinToString(";") { it.key + "|" + it.value.joinToString(",") }
    }

    private fun prozent(kurs: Double, basis: Double): Double = (kurs / basis - 1.0) * 100.0

    // Drawings on the percent axis: prices in percent since basis (close of the first candle). Without a basis they stay as they are.
    fun inProzent(zeichnungen: List<Zeichnung>, basis: Double): List<Zeichnung> {
        if (!(basis > 0.0) || !basis.isFinite() || zeichnungen.isEmpty()) return zeichnungen
        return zeichnungen.map { z ->
            val zwei = z.art == ChartZeichnungen.LINIE || z.art == ChartZeichnungen.FIBONACCI
            z.copy(p1 = prozent(z.p1, basis), p2 = if (zwei) prozent(z.p2, basis) else z.p2, punkte = z.punkte.map { it.copy(p = prozent(it.p, basis)) })
        }
    }

    // Inverse of inProzent for a tapped point of the percent axis: the price that stands there. Without a basis the value stays.
    fun ausProzent(prozent: Double, basis: Double): Double =
        if (!(basis > 0.0) || !basis.isFinite()) prozent else basis * (1.0 + prozent / 100.0)

    // Swipe down only closes the page as long as no drawing tool is active, no first point is set and no note is open
    fun seiteDarfSchliessen(werkzeugAktiv: Boolean, entwurfOffen: Boolean, notizOffen: Boolean): Boolean =
        !werkzeugAktiv && !entwurfOffen && !notizOffen
}
