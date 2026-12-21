package app.tryfolio.market

import app.tryfolio.engine.InsiderTrend
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Insider transactions of further European countries (since 5.8), first Sweden: the public Insynsregister of
// Finansinspektionen (filings under Art. 19 MAR), as CSV without registration. The app fetches the filings on the device from the
// authorities and stores them only there: the first time a period of several months (in stages), afterwards continuously.
object EuInsider {
    const val QUELLE_SE = "Finansinspektionen, Insynshandel (fi.se)"

    // Countries with a register of their own.
    val LAENDER = listOf("SE", "FR", "NL", "CH")

    // Country whose register probably carries a stock with this ISIN (for loading more before it is known).
    fun countryForIsin(isin: String): String? = when (isin.take(2)) {
        "SE" -> "SE"
        "FR" -> "FR"
        "NL" -> "NL"
        "GB", "JE", "GG", "IM" -> "GB"
        "CH" -> "CH"
        else -> null
    }

    @Serializable
    data class Geschaeft(
        // Issuer, ISIN, reporting person and (for closely associated persons) the manager on whose behalf they report.
        val e: String,
        val isin: String,
        val p: String,
        val fuer: String = "",
        // Role (S top, F management, A supervision, N closely associated) and function verbatim.
        val r: String = "N",
        val t: String = "",
        // Type of instrument; type of transaction K buy, V sale, S other (subscription, allotment, gift ...).
        val i: String = "",
        val art: String = "S",
        // Day of the transaction and of publication, YYYY-MM-DD.
        val d: String,
        val v: String = "",
        val n: Double = 0.0,
        val preis: Double = 0.0,
        val wert: Double = 0.0,
        val w: String = "",
        val o: String = "",
        // Identifier of the filing and link to the original (since 5.9, France, Netherlands, United Kingdom and others).
        val id: String = "",
        val q: String = "",
        // Identifier on the home exchange (NSE symbol or BSE code, HKEX code, ASX ticker) for countries without an ISIN in the source.
        val c: String = "",
        // Key of the person when the name is replaced by the placeholder (closely associated natural persons, see Nahestehend),
        // and identifier of the manager on whose behalf they report (fuer then stays empty).
        val pk: String = "",
        val fk: String = "",
    ) {
        // Name or, for closely associated persons, placeholder with key: for grouping, counting and merging.
        val person: String get() = Nahestehend.personOf(p, pk)

        // Identifier of the decision: the manager and their relatives count as one person. Never for display.
        val fuehrung: String
            get() = when {
                fk.isNotEmpty() -> fk
                fuer.isNotBlank() -> Nahestehend.managerPseudonym(fuer)
                p.isBlank() -> id
                Nahestehend.isWarHeadline(p) -> person
                else -> Nahestehend.managerPseudonym(p)
            }

        // Name for display, for closely associated persons with the issuer of the manager.
        val anzeigeName: String get() = Nahestehend.displayOf(p, e)
        val kauf: Boolean get() = art == "K"
        val verkauf: Boolean get() = art == "V"
        val schluessel: String get() = if (id.isNotEmpty()) "$id|$isin|$d|$art|$n" else "$person|$isin|$d|$art"
        val rolle: InsiderTrend.Rolle
            get() = when (r) {
                "S" -> InsiderTrend.Rolle.SPITZE
                "F" -> InsiderTrend.Rolle.FUEHRUNG
                "A" -> InsiderTrend.Rolle.AUFSICHT
                else -> InsiderTrend.Rolle.NAHE
            }
    }

    @Serializable
    data class Datei(
        val stand: String = "",
        val quelle: String = QUELLE_SE,
        val geschaefte: List<Geschaeft> = emptyList(),
        val abgerufen: Long = 0L,
        // Country of the source (since 5.9) and identifiers of filings already read, also of those without a transaction.
        val land: String = "SE",
        val gelesen: List<String> = emptyList(),
        // Day of the last fetch per stock (symbol), for countries that are fetched per stock (since 5.91).
        val je: Map<String, String> = emptyMap(),
        // Span without data between the stored state and the backfilled period (YYYY-MM-DD), empty without a gap.
        val lueckeVon: String = "",
        val lueckeBis: String = "",
        // Start of the period still to be backfilled in stages (YYYY-MM-DD); empty if there is nothing left to backfill.
        val nachholVon: String = "",
    ) {
        fun gapIn(): app.tryfolio.engine.Luecke.Spanne? = app.tryfolio.engine.Luecke.Spanne(lueckeVon, lueckeBis).takeIf { !it.leer }
    }

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    // States without the flag "namen" or with an older stage carry names of closely associated persons or their identifier without
    // salt: convert once on reading (Sweden, France, Netherlands). Written states carry the flag.
    fun readFrom(text: String): Datei? = runCatching {
        val d = json.decodeFromString(Datei.serializer(), text)
        if (Nahestehend.isFlaggedRelated(text)) d else d.copy(geschaefte = d.geschaefte.map { Nahestehend.anonymizeOldEu(d.land, it) })
    }.getOrNull()

    fun writeOut(d: Datei): String = Nahestehend.markAnonymized(json.encodeToString(Datei.serializer(), d))

    // ------------------------------------------------------------ Sweden: export of the FI

    fun exportUrl(von: String, bis: String): String =
        "https://marknadssok.fi.se/Publiceringsklient/sv-SE/Search/Search?SearchFunctionType=Insyn&Publiceringsdatum.From=$von" +
            "&Publiceringsdatum.To=$bis&button=export"

    // The export is UTF-16, partly without a byte order mark.
    fun text(roh: ByteArray): String = when {
        roh.size >= 2 && roh[0] == 0xFF.toByte() && roh[1] == 0xFE.toByte() -> String(roh, 2, roh.size - 2, Charsets.UTF_16LE)
        roh.size >= 2 && roh[0] == 0xFE.toByte() && roh[1] == 0xFF.toByte() -> String(roh, 2, roh.size - 2, Charsets.UTF_16BE)
        roh.take(200).any { it == 0.toByte() } -> String(roh, Charsets.UTF_16LE)
        else -> String(roh, Charsets.UTF_8)
    }

    fun swedishRole(befattning: String, naerstaende: String): String {
        if (naerstaende.trim().equals("ja", true)) return "N"
        val b = befattning.lowercase().replace('\u00A0', ' ')
        return when {
            ("verkställande direktör" in b && "vice" !in b) || "finanschef" in b || "ekonomichef" in b -> "S"
            "styrelse" in b || "arbetstagarrepresentant" in b || "revisor" in b -> "A"
            else -> "F"
        }
    }

    private fun numberFrom(s: String): Double? = s.replace('\u00A0', ' ').replace(" ", "").replace(",", ".").toDoubleOrNull()

    // Current filings of the export, combined per person, ISIN, day and type.
    fun parseSwedishTrades(text: String): List<Geschaeft> {
        val zeilen = app.tryfolio.engine.TradeRepublicImport.csv(text.trimStart('\uFEFF'), ';')
        val kopf = zeilen.firstOrNull()?.map { it.trim() } ?: return emptyList()
        fun idx(name: String) = kopf.indexOf(name)
        val iStatus = idx("Status"); val iIsin = idx("ISIN"); val iVol = idx("Volym"); val iPris = idx("Pris")
        val iArt = idx("Karaktär"); val iTag = idx("Transaktionsdatum"); val iPerson = idx("Person i ledande ställning")
        val iMeldet = idx("Anmälningsskyldig"); val iEmittent = idx("Emittent"); val iBef = idx("Befattning"); val iNah = idx("Närstående")
        val iTyp = idx("Instrumenttyp"); val iPubl = idx("Publiceringsdatum"); val iWaehrung = idx("Valuta"); val iOrt = idx("Handelsplats")
        if (listOf(iStatus, iIsin, iVol, iArt, iTag, iMeldet, iEmittent).any { it < 0 }) return emptyList()
        val aus = LinkedHashMap<String, Geschaeft>()
        for (z in zeilen.drop(1)) {
            fun f(i: Int) = z.getOrNull(i)?.trim().orEmpty()
            if (f(iStatus) != "Aktuell") continue
            val isin = f(iIsin)
            val n = numberFrom(f(iVol)) ?: continue
            if (isin.isBlank() || n <= 0) continue
            val p = numberFrom(f(iPris)) ?: 0.0
            val art = when (f(iArt).lowercase()) { "förvärv" -> "K"; "avyttring" -> "V"; else -> "S" }
            val meldet = f(iMeldet)
            val person = f(iPerson)
            val g = Nahestehend.eu("SE", Geschaeft(
                e = f(iEmittent), isin = isin, p = meldet, fuer = person.takeIf { it.isNotBlank() && it != meldet }.orEmpty(),
                r = swedishRole(f(iBef), f(iNah)), t = f(iBef).replace('\u00A0', ' '), i = f(iTyp), art = art,
                d = f(iTag).take(10), v = f(iPubl).take(10), n = n, wert = n * p, w = f(iWaehrung), o = f(iOrt),
            ))
            val alt = aus[g.schluessel]
            aus[g.schluessel] = if (alt == null) g else alt.copy(n = alt.n + g.n, wert = alt.wert + g.wert)
        }
        return aus.values.map { it.copy(preis = if (it.n > 0) it.wert / it.n else 0.0) }
    }

    // ------------------------------------------------------------ Evaluation

    fun mergeTrades(alt: List<Geschaeft>, neu: List<Geschaeft>, abTag: String): List<Geschaeft> {
        val m = LinkedHashMap<String, Geschaeft>()
        (alt + neu).forEach { m[it.schluessel] = it }
        // Typos in the year (for instance 2926) are dropped
        val morgen = java.time.LocalDate.now().plusDays(1).toString()
        return m.values.filter { it.d >= abTag && it.d <= morgen }.sortedWith(compareByDescending<Geschaeft> { it.d }.thenByDescending { it.v })
    }

    // Rough conversion into euros, only for the threshold of the insider trend.
    private val KURS = mapOf("EUR" to 1.0, "USD" to 0.9, "GBP" to 1.15, "CHF" to 1.05, "SEK" to 0.09, "NOK" to 0.085, "DKK" to 0.134,
        "HKD" to 0.115, "CNY" to 0.125, "INR" to 0.011, "AUD" to 0.6, "CAD" to 0.66, "JPY" to 0.006,
        "CZK" to 0.04, "HUF" to 0.0025, "ISK" to 0.0066, "PLN" to 0.23, "RON" to 0.2, "BGN" to 0.51)

    // Currencies of the countries since 5.91 (Sri Lanka, Oman, Egypt, Nigeria, Kuwait, Qatar).
    private val KURS_WELT = mapOf("LKR" to 0.0029, "OMR" to 2.25, "EGP" to 0.018, "NGN" to 0.00056, "KWD" to 2.8, "QAR" to 0.24)

    fun amountInEuro(betrag: Double, waehrung: String): Double = betrag * (KURS[waehrung.uppercase()] ?: KURS_WELT[waehrung.uppercase()] ?: 1.0)

    fun trend(liste: List<Geschaeft>, abTag: String): InsiderTrend.Ergebnis? =
        InsiderTrend.evaluate(
            // Tiny amounts (monthly employee plans, fractions) do not count as a decision of a person
            liste.filter { (it.kauf || it.verkauf) && it.i.equals("Aktie", true) && it.wert > 0 && it.n >= 10 && amountInEuro(it.wert, it.w) >= 2_000 }
                .map { InsiderTrend.Geschaeft(it.fuehrung, it.rolle, it.kauf, it.wert, it.d) },
            abTag,
        )
}
