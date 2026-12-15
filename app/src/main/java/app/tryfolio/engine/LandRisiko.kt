package app.tryfolio.engine

// [0.73] Politisches und strukturelles Risiko eines Landes als Punktzahl von 0 bis 100 fuer den Aktienfinder
// (50 = unauffaellig, mehr = besser). Grundlage ist der Durchschnitt der sechs Weltbank-Indikatoren fuer
// Regierungsfuehrung (Stimmrechte, Politische Stabilitaet, Wirksamkeit, Regulierungsqualitaet, Rechtsstaat,
// Korruptionsbekaempfung) als Perzentil aller Laender; Abzuege (politische zusammen hoechstens 30) geben Sanktionen, bewaffnete Konflikte,
// Reisehinweise des US-Aussenministeriums und strukturelle Probleme aus der Weltkarte. Alles Zahlen, die die
// App fuer die Laenderblaetter ohnehin laedt; eine Bewertung, keine Anlageberatung.
object LandRisiko {

    // Was ueber das Land bekannt ist; null oder 0 heisst keine Angabe.
    data class Fakten(
        // Durchschnitt der sechs WGI-Perzentile 0 bis 100
        val wgi: Double? = null,
        // Perzentil „Politische Stabilitaet“ allein. Es misst Gewalt und Konflikte schon mit; mit Konfliktabzug zaehlt der
        // Durchschnitt ohne diesen Indikator, damit ein Konflikt nicht doppelt wirkt.
        val stabilitaet: Double? = null,
        // Anzahl der Sanktionsregime der EU und der Programme der USA gegen das Land
        val sanktionenEu: Int = 0,
        val sanktionenUs: Int = 0,
        // Treffer im OpenSanctions-Register mit Sitz im Land
        val openSanctions: Int? = null,
        // Schwerster bewaffneter Konflikt, der im Land stattfindet oder das Land angreift (UCDP: 1 bewaffnet, 2 und mehr
        // Krieg); siehe konfliktStufe
        val konflikt: Int? = null,
        // Reisehinweis des US-Aussenministeriums 1 bis 4 (4 = nicht einreisen)
        val reise: Int? = null,
        // Zahl der strukturellen Probleme aus strukturen.json
        val strukturen: Int = 0,
    )

    // Hoechste Stufe der Konflikte, die das Land selbst betreffen: sie finden im Land statt oder das Land wird angegriffen.
    // Steht die Regierung des Landes nur als eine von mehreren in einer Koalition auf einer Seite (die USA und das
    // Vereinigte Koenigreich gegen den Jemen), ist das Beteiligung an einem fremden Konflikt und zaehlt nicht.
    // namen: die Schreibweisen des Landes in Laenderrisiken.norm (Laenderrisiken.schluessel); null ohne Konflikte.
    fun konfliktStufe(konflikte: List<Konflikte.Konflikt>, namen: List<String>): Int? {
        fun regierungen(seite: String): List<String> = seite.split("Government of ").map { it.trim(' ', ',') }.filter { it.isNotEmpty() }
        fun gemeint(r: String) = Laenderrisiken.norm(r) in namen || Laenderrisiken.norm(r.substringBefore('(').trim()) in namen
        return konflikte.filter { k ->
            val seiten = listOf(regierungen(k.seiteA), regierungen(k.seiteB))
            val eigene = seiten.firstOrNull { s -> s.any { gemeint(it) } }
            eigene == null || eigene.size == 1
        }.maxOfOrNull { it.stufe }
    }

    // [RM-25] Abzug fuer Treffer im OpenSanctions-Register mit Sitz im Land: nur fuer Laender, gegen die ein Sanktionsregime der EU
    // oder ein Programm der USA laeuft. Ohne Regime sitzen dort Mittler und Tochterfirmen (Schweiz, Vereinigtes Koenigreich, Zypern,
    // USA), das sagt nichts ueber das Risiko des Landes. 5 ab 50 Treffern, 3 ab 5 Treffern.
    fun registerAbzug(f: Fakten): Double {
        if (f.sanktionenEu + f.sanktionenUs == 0) return 0.0
        val os = f.openSanctions ?: 0
        return if (os >= 50) 5.0 else if (os >= 5) 3.0 else 0.0
    }

    // [RM-28] Obergrenze aller politischen Abzuege zusammen (Sanktionen, Register, Konflikt, Reisehinweis). Sie beschreiben
    // zu grossen Teilen dasselbe Risiko: ein Krieg loest Sanktionen und die hoechste Reisewarnung aus.
    const val POLITIK_DECKEL = 30.0

    // Politische Abzuege als positive Punkte in Anzeigereihenfolge (SANKTIONEN_EU, SANKTIONEN_US, REGISTER, KONFLIKT oder KRIEG,
    // REISE), schon auf POLITIK_DECKEL gekappt. Je Baustein: 6 je Sanktionsliste (EU, USA), 5 oder 3 fuer das Register,
    // 8 fuer bewaffnete Konflikte und 15 fuer Krieg, 8 fuer den Reisehinweis der hoechsten Stufe und 4 fuer die darunter.
    // Wird der Deckel erreicht, entfallen zuerst Reisehinweis, dann Register und Sanktionen, zuletzt der Konflikt;
    // der Baustein, der den Deckel trifft, zaehlt nur teilweise.
    fun politischeAbzuege(f: Fakten): List<Pair<String, Double>> {
        val konfliktKey = if ((f.konflikt ?: 0) >= 2) "KRIEG" else "KONFLIKT"
        val roh = linkedMapOf(
            "SANKTIONEN_EU" to (if (f.sanktionenEu > 0) 6.0 else 0.0),
            "SANKTIONEN_US" to (if (f.sanktionenUs > 0) 6.0 else 0.0),
            "REGISTER" to registerAbzug(f),
            konfliktKey to when (f.konflikt ?: 0) { 0 -> 0.0; 1 -> 8.0; else -> 15.0 },
            "REISE" to when (f.reise) { 4 -> 8.0; 3 -> 4.0; else -> 0.0 },
        )
        var rest = POLITIK_DECKEL
        val erlaubt = HashMap<String, Double>()
        for (key in listOf(konfliktKey, "SANKTIONEN_EU", "SANKTIONEN_US", "REGISTER", "REISE")) {
            val w = minOf(roh.getValue(key), rest)
            erlaubt[key] = w
            rest -= w
        }
        return roh.keys.mapNotNull { k -> erlaubt.getValue(k).takeIf { it > 0.0 }?.let { k to it } }
    }

    // Punkte aus den Fakten; null, wenn ueber nichts bekannt ist. Die Abzuege: politische (politischeAbzuege, zusammen hoechstens 30)
    // und 3 je strukturellem Problem bis zu drei.
    fun punkte(f: Fakten): Double? {
        if (f.wgi == null && f.sanktionenEu == 0 && f.sanktionenUs == 0 && f.openSanctions == null &&
            f.konflikt == null && f.reise == null && f.strukturen == 0
        ) return null
        var p = f.wgi ?: 50.0
        if ((f.konflikt ?: 0) > 0 && f.wgi != null && f.stabilitaet != null) p = (f.wgi * 6.0 - f.stabilitaet) / 5.0
        p -= politischeAbzuege(f).sumOf { it.second }
        p -= 3.0 * f.strukturen.coerceIn(0, 3)
        return p.coerceIn(0.0, 100.0)
    }

    // [Standorte] Klar riskantes Land: nur harte Befunde, nicht die Punktzahl. Die Punktzahl ist durch Abzuege, die viele
    // Laender treffen (Register-Treffer, strukturelle Probleme), eng zusammengedrueckt und trennt Schwellenlaender wie
    // Indien, Brasilien oder Mexiko nicht von Sanktions- und Kriegslaendern. Hoch ist ein Land, wenn
    // - die Regierungsfuehrung (WGI-Durchschnitt) unter 25 liegt, also im untersten Viertel der Welt,
    // - Krieg im Land herrscht (Konflikt der Stufe 2) und die Regierungsfuehrung unter dem Weltmedian liegt,
    // - der Reisehinweis der USA die hoechste Stufe 4 hat oder
    // - mindestens drei Sanktionsregime der EU und Programme der USA gegen das Land laufen.
    // Ohne jede Angabe zum Land null.
    const val HOCH_WGI_UNTER = 25.0
    const val HOCH_KRIEG_WGI_UNTER = 50.0
    const val HOCH_SANKTIONEN_AB = 3

    fun hoch(f: Fakten): Boolean? {
        if (punkte(f) == null) return null
        val w = f.wgi
        return (w != null && w < HOCH_WGI_UNTER) ||
            ((f.konflikt ?: 0) >= 2 && (w == null || w < HOCH_KRIEG_WGI_UNTER)) ||
            f.reise == 4 ||
            f.sanktionenEu + f.sanktionenUs >= HOCH_SANKTIONEN_AB
    }
}
