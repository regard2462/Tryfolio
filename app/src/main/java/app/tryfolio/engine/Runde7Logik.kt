package app.tryfolio.engine

// Reine Rechnung zu den Korrekturen aus Runde 7 des Nutzertests (0.81): Bezugskurs nach Handelsschluss, gemerkter Vergleich im
// Erweiterten Chart, Vorschlag "Meintest du" in der Suche.
object Runde7Logik {
    private const val TAG_MS = 86_400_000L

    // Bezugskurs fuer die Tagesaenderung einer Kursantwort. Vor Handelsbeginn (Yahoo: PRE und PREPRE) ist der letzte regulaere Schluss
    // der Bezug, weil regularMarketPreviousClose dort noch der Schluss davor ist. Hat die Boerse aber heute schon gehandelt (regularMs
    // liegt am selben Tag wie jetzt, in der Zeit der Boerse mit versatzMs), ist es der Abend nach Handelsschluss und Yahoo meldet PREPRE
    // nur, weil die naechste Sitzung noch nicht laeuft: dann gilt wie sonst der Schluss davor. Ohne ihn der letzte Kurs.
    // vorKurs: Es gibt einen vorboerslichen Kurs. Ohne ihn (Fonds und Werte ohne Handel vor der Eroeffnung, etwa an der Xetra nachts) waere
    // der Bezug der letzte Schluss selbst und die Anzeige stuende bis zur Eroeffnung auf 0,00 %: dann zaehlt die letzte Sitzung.
    fun bezugskurs(vorHandel: Boolean, regular: Double, prevClose: Double?, regularMs: Long?, versatzMs: Long?, jetzt: Long, vorKurs: Boolean = true): Double {
        return if (vorHandel && vorKurs && !heuteGehandelt(regularMs, versatzMs, jetzt)) regular else (prevClose?.takeIf { it > 0.0 } ?: regular)
    }

    private fun heuteGehandelt(regularMs: Long?, versatzMs: Long?, jetzt: Long): Boolean =
        regularMs != null && versatzMs != null && regularMs > 0L &&
            (regularMs + versatzMs).floorDiv(TAG_MS) == (jetzt + versatzMs).floorDiv(TAG_MS)

    // Zeigt die Anzeige vor der Eroeffnung ohne vorboerslichen Kurs die Aenderung der letzten Sitzung (Schluss gegen den Schluss davor)?
    // Sie gilt dann nicht als Bewegung von heute (Quote.heutePct).
    fun letzteSitzungAlsBezug(vorHandel: Boolean, vorKurs: Boolean, prevClose: Double?, regularMs: Long?, versatzMs: Long?, jetzt: Long): Boolean =
        vorHandel && !vorKurs && (prevClose ?: 0.0) > 0.0 && !heuteGehandelt(regularMs, versatzMs, jetzt)

    private fun normal(s: String): List<String> =
        s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }

    // Gibt es unter den Treffern (Kuerzel, Name) einen genauen? Gleiches Kuerzel, gleicher Name oder ein Name, der mit den Woertern der
    // Eingabe beginnt ("AECOM" trifft "AECOM", "Tesla" trifft "Tesla, Inc.").
    fun genauerTreffer(begriff: String, treffer: List<Pair<String, String>>): Boolean {
        val w = normal(begriff)
        if (w.isEmpty() || w.sumOf { it.length } < 3) return false
        return treffer.any { (symbol, name) ->
            symbol.equals(begriff.trim(), ignoreCase = true) || normal(name).let { n -> n.size >= w.size && n.take(w.size) == w }
        }
    }

    // "Meintest du" erscheint nur, wenn der Katalog nichts gefunden hat, die Suche im Netz fertig ist und keiner ihrer Treffer genau passt.
    // Waehrend die Suche laeuft, steht der Vorschlag nicht da: er wuerde mit dem ersten Treffer wieder verschwinden.
    fun vorschlagZeigen(begriff: String, katalogLeer: Boolean, netzTreffer: List<Pair<String, String>>, sucheLaeuft: Boolean): Boolean =
        katalogLeer && !sucheLaeuft && !genauerTreffer(begriff, netzTreffer)
}

// Der Vergleich im Erweiterten Chart wird wie die Indikatoren in den Einstellungen gemerkt, je Wert: "SYMBOL|a,b;SYMBOL2|c".
// Zeichnungen bleiben im Vergleich sichtbar und werden dafuer von Euro-Kursen auf die Prozentachse seit Beginn umgerechnet.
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

    // Gemerkte Vergleichswerte zu einem Wert (ohne ihn selbst)
    fun lesen(text: String, symbol: String): List<String> = eintraege(text)[symbol].orEmpty().filter { it != symbol }

    // Neuer Text mit der Liste fuer symbol; eine leere Liste loescht den Eintrag, der zuletzt geaenderte steht hinten, hoechstens 40 Werte
    fun schreiben(text: String, symbol: String, liste: List<String>): String {
        val alle = eintraege(text)
        alle.remove(symbol)
        val gut = liste.filter { it.isNotBlank() && it != symbol }.distinct()
        if (gut.isNotEmpty()) alle[symbol] = gut
        return alle.entries.toList().takeLast(MAX_WERTE).joinToString(";") { it.key + "|" + it.value.joinToString(",") }
    }

    private fun prozent(kurs: Double, basis: Double): Double = (kurs / basis - 1.0) * 100.0

    // Zeichnungen auf der Prozentachse: Kurse in Prozent seit basis (Schluss der ersten Kerze). Ohne Basis bleiben sie, wie sie sind.
    fun inProzent(zeichnungen: List<Zeichnung>, basis: Double): List<Zeichnung> {
        if (!(basis > 0.0) || !basis.isFinite() || zeichnungen.isEmpty()) return zeichnungen
        return zeichnungen.map { z ->
            val zwei = z.art == ChartZeichnungen.LINIE || z.art == ChartZeichnungen.FIBONACCI
            z.copy(p1 = prozent(z.p1, basis), p2 = if (zwei) prozent(z.p2, basis) else z.p2, punkte = z.punkte.map { it.copy(p = prozent(it.p, basis)) })
        }
    }

    // Umkehrung von inProzent fuer einen angetippten Punkt der Prozentachse: der Kurs, der dort steht. Ohne Basis bleibt der Wert.
    fun ausProzent(prozent: Double, basis: Double): Double =
        if (!(basis > 0.0) || !basis.isFinite()) prozent else basis * (1.0 + prozent / 100.0)

    // Wisch nach unten schliesst die Seite nur, solange kein Zeichenwerkzeug aktiv, kein erster Punkt gesetzt und keine Notiz offen ist
    fun seiteDarfSchliessen(werkzeugAktiv: Boolean, entwurfOffen: Boolean, notizOffen: Boolean): Boolean =
        !werkzeugAktiv && !entwurfOffen && !notizOffen
}
