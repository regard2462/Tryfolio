package app.tryfolio.engine

import app.tryfolio.market.IpoKalender
import app.tryfolio.market.IpoKalender.Status

// Lock-up periods that end soon (0.78): past IPOs whose lock-up period for existing shareholders according to the prospectus
// expires within the next 90 days. The period always comes from the prospectus (IpoProspekt.sperrfrist); if it states no
// fixed number, there is no entry. Per IPO the prospectus is read once and the result remembered.
// Pure functions without network.
object IpoSperrfristen {

    // Ends up to this many days ahead
    const val VORAUS_TAGE = 90

    // IPOs of the last so many months (calendar months of the fetch) or days are checked
    const val MONATE = 7
    const val ZURUECK_TAGE = 200

    // Newly read at most this many prospectuses per load, the largest offerings first
    const val JE_LADEN = 12

    // At most this many IPOs in view (by volume)
    const val KANDIDATEN = 40

    // Without a result (no prospectus found, no fixed period) read again at the earliest after this many days
    const val ERNEUT_TAGE = 14

    // What was read from the prospectus of an IPO. tage null: no fixed period readable. anteil in percent,
    // nachAngebot as in IpoProspekt.Gesperrt. zeit: time of reading in milliseconds.
    data class Gelesen(val tage: Int?, val anteil: Double?, val nachAngebot: Boolean, val zeit: Long)

    // An entry of the list. ende: day since 1970, inTagen: distance to today.
    data class Eintrag(val angebot: IpoKalender.Angebot, val tage: Int, val ende: Long, val inTagen: Long, val anteil: Double?, val nachAngebot: Boolean)

    // Key of an IPO in storage: symbol and day of the pricing
    fun schluessel(a: IpoKalender.Angebot): String = a.symbol.orEmpty().uppercase() + ":" + (a.tag ?: 0L)

    // Started IPOs with a symbol of the last ZURUECK_TAGE, without shell companies, the largest first.
    fun kandidaten(liste: List<IpoKalender.Angebot>, heute: Long): List<IpoKalender.Angebot> =
        liste.filter { it.status == Status.PREIS && !it.spac && !it.symbol.isNullOrBlank() && it.tag != null && it.tag <= heute && it.tag >= heute - ZURUECK_TAGE }
            .distinctBy { schluessel(it) }
            .sortedWith(compareByDescending<IpoKalender.Angebot> { it.volumen ?: 0.0 }.thenBy { it.name })
            .take(KANDIDATEN)

    // Candidates whose prospectus should be read now: never read, or without a result and long ago.
    fun offen(kandidaten: List<IpoKalender.Angebot>, gelesen: Map<String, Gelesen>, jetzt: Long, max: Int = JE_LADEN): List<IpoKalender.Angebot> =
        kandidaten.filter { a ->
            val g = gelesen[schluessel(a)]
            g == null || (g.tage == null && (jetzt - g.zeit >= ERNEUT_TAGE * 86_400_000L || jetzt < g.zeit))
        }.take(max)

    // Entries ending from today to VORAUS_TAGE ahead, the next end first.
    fun eintraege(kandidaten: List<IpoKalender.Angebot>, gelesen: Map<String, Gelesen>, heute: Long): List<Eintrag> =
        kandidaten.mapNotNull { a ->
            val g = gelesen[schluessel(a)] ?: return@mapNotNull null
            val tage = g.tage ?: return@mapNotNull null
            val ende = (a.tag ?: return@mapNotNull null) + tage
            if (ende < heute || ende > heute + VORAUS_TAGE) null else Eintrag(a, tage, ende, ende - heute, g.anteil, g.nachAngebot)
        }.sortedWith(compareBy<Eintrag> { it.ende }.thenBy { it.angebot.name })

    // Read IPOs without a fixed period in the prospectus (staggered or price-dependent release), the largest first,
    // so that a big name is not missing without a notice.
    fun ohneFrist(kandidaten: List<IpoKalender.Angebot>, gelesen: Map<String, Gelesen>, n: Int = 8): List<String> =
        kandidaten.filter { a -> gelesen[schluessel(a)]?.let { it.tage == null } == true }.map { it.name }.distinct().take(n)

    fun ausAuszug(auszug: IpoProspekt.Auszug?, jetzt: Long): Gelesen =
        Gelesen(auszug?.sperrfristTage, auszug?.gesperrt?.anteil?.takeIf { auszug?.sperrfristTage != null }, auszug?.gesperrt?.nachAngebot == true, jetzt)

    // Storage as text: per line key, days (empty without a period), share (empty without a statement), 1 for nachAngebot, time.
    fun schreiben(gelesen: Map<String, Gelesen>): String = gelesen.entries.sortedBy { it.key }.joinToString("\n") { (k, g) ->
        listOf(k, g.tage?.toString().orEmpty(), g.anteil?.toString().orEmpty(), if (g.nachAngebot) "1" else "0", g.zeit.toString()).joinToString("\t")
    }

    fun lesen(text: String): Map<String, Gelesen> = text.lineSequence().mapNotNull { z ->
        val f = z.split('\t')
        if (f.size < 5 || f[0].isBlank()) return@mapNotNull null
        val zeit = f[4].trim().toLongOrNull() ?: return@mapNotNull null
        f[0] to Gelesen(f[1].toIntOrNull()?.takeIf { it in 30..540 }, f[2].toDoubleOrNull()?.takeIf { it > 0 && it <= 100 }, f[3] == "1", zeit)
    }.toMap()
}
