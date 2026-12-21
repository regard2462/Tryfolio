package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// ETF products as the base set in the stock finder (0.88): search by expense ratio, fund volume, reference index, leverage, provider and
// distribution. Pure computation without network and UI. Three stages: (1) file etf-produkte.json (SEC Form N-CEN: ticker, name,
// administrator, net assets, index fund, multiple or inverse of an index) and the catalog (expense ratio, provider, index,
// distribution type of the UCITS ETFs), (2) the profile at Yahoo (quoteSummary fundProfile and summaryDetail: expense ratio, family,
// category, volume, yield), which the app collects in the background and stores locally (EtfProdukteLauf), (3) an additional source
// if the version has one (market/EtfListeZusatz.kt). Later stages only overwrite what they actually deliver.
object EtfProdukte {

    const val DATEI = "etf-produkte.json"
    const val ADRESSE = "https://www.sec.gov/data-research/sec-markets-data/form-n-cen-data-sets"

    enum class Art { NORMAL, GEHEBELT, INVERS }

    enum class Ausschuettung { AUSSCHUETTEND, THESAURIEREND }

    enum class Herkunft { SEC, KATALOG, ZUSATZ }

    // volumenMio: fund volume in millions of the fund currency (US dollars for the SEC data), kosten and rendite in percent per year.
    // faktor: leverage from the name (3, 2, -1 ...), null if the name names none. indexfonds: null if unknown.
    data class Produkt(
        val symbol: String, val name: String, val anbieter: String = "", val volumenMio: Double? = null, val kosten: Double? = null,
        val index: String? = null, val indexfonds: Boolean? = null, val art: Art = Art.NORMAL, val faktor: Double? = null,
        val rendite: Double? = null, val ausschuettung: Ausschuettung? = null, val kategorie: String? = null, val herkunft: Herkunft = Herkunft.SEC,
        // The volume covers the whole fund with all share classes (Yahoo for Vanguard), not only this class
        val volumenGanz: Boolean = false,
    )

    // Vanguard reports the volume per fund, the ETF class is only part of it
    fun isWholeFundVolume(anbieter: String): Boolean = anbieter.contains("vanguard", ignoreCase = true)

    // ---- File of the SEC data

    class Datei(val stand: String, val produkte: List<Produkt>)

    // p: [Ticker, name, administrator, net assets in millions, index fund 0/1, multiple or inverse 0/1]
    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content ?: return null
        val liste = (w["p"] as? JsonArray) ?: return null
        val p = liste.mapNotNull { e ->
            val a = e as? JsonArray ?: return@mapNotNull null
            val s = (a.getOrNull(0) as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val n = (a.getOrNull(1) as? JsonPrimitive)?.content.orEmpty()
            val verwalter = (a.getOrNull(2) as? JsonPrimitive)?.content.orEmpty()
            val mio = (a.getOrNull(3) as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 }
            val index = (a.getOrNull(4) as? JsonPrimitive)?.intOrNull == 1
            val mehrfach = (a.getOrNull(5) as? JsonPrimitive)?.intOrNull == 1
            val name = displayNameOf(n)
            val art = if (mehrfach) kindFromName(name) else Art.NORMAL
            Produkt(
                s, name, verwalter, mio, null, indexByName(name), index, art, if (mehrfach) factorFromName(name) else null,
                herkunft = Herkunft.SEC,
            )
        }
        Datei(stand, p)
    }.getOrNull()

    // Names of the SEC filings are often in capitals (VANGUARD 500 INDEX FUND); mixed case stays.
    fun displayNameOf(name: String): String = FinderEtf.displayNameOf(name.replace("(R)", "").replace("  ", " ").trim())

    // ---- Leverage

    private val FAKTOR = Regex("""(?i)(?<![\w.])(-?\d(?:[.,]\d)?)\s?x(?![a-z])""")

    // Leverage from the name: "Bull 3X" 3, "Ultra" 2, "UltraPro" 3, "Bear 1X", "Inverse", "Short" -1; null if not stated.
    fun factorFromName(name: String): Double? {
        val n = name.lowercase()
        val z = FAKTOR.find(name)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
        // Bond funds with short maturity are neither leveraged nor inverse
        if (z == null && listOf("short-term", "short term", "ultra-short", "ultra short", "short duration", "short maturity", "shortterm").any { n.contains(it) }) return null
        val invers = n.contains("bear") || n.contains("inverse") || n.contains("short") || n.contains("ultrashort")
        if (z != null && z > 0) return if (invers) -z else z
        val stufe = when {
            n.contains("ultrapro") -> 3.0
            n.contains("ultra") -> 2.0
            else -> null
        }
        return when {
            invers -> -(stufe ?: 1.0)
            else -> stufe
        }
    }

    // Type of a fund that according to the filing tracks a multiple or the inverse of an index
    fun kindFromName(name: String): Art {
        val f = factorFromName(name)
        return if (f != null && f < 0) Art.INVERS else Art.GEHEBELT
    }

    // Type by the category at Yahoo ("Trading--Leveraged Equity", "Trading--Inverse Equity", "Trading--Leveraged Debt")
    fun kindFromCategory(kategorie: String?, vorher: Art, name: String): Art {
        val k = kategorie?.lowercase() ?: return vorher
        return when {
            k.contains("inverse") -> Art.INVERS
            k.contains("leveraged") -> if (factorFromName(name)?.let { it < 0 } == true) Art.INVERS else Art.GEHEBELT
            else -> vorher
        }
    }

    fun kindText(art: Art, faktor: Double?, deutsch: Boolean): String = when (art) {
        Art.NORMAL -> if (deutsch) "Ohne Hebel" else "Not leveraged"
        else -> {
            val f = faktor?.let { (if (it == Math.rint(it)) it.toInt().toString() else it.toString()).replace('-', '−') + "×" }
            (if (art == Art.INVERS) (if (deutsch) "Invers" else "Inverse") else (if (deutsch) "Gehebelt" else "Leveraged")) + (f?.let { " $it" } ?: "")
        }
    }

    // ---- Reference index from the name (only unambiguous mentions)

    private val INDEXE = listOf(
        Regex("""(?i)s&p\s?500""") to "S&P 500",
        Regex("""(?i)s&p\s?(?:mid\s?cap|midcap)\s?400""") to "S&P MidCap 400",
        Regex("""(?i)s&p\s?(?:small\s?cap|smallcap)\s?600""") to "S&P SmallCap 600",
        Regex("""(?i)nasdaq[\s-]?100|\bqqq\b""") to "Nasdaq-100",
        Regex("""(?i)russell\s?2000""") to "Russell 2000",
        Regex("""(?i)russell\s?1000""") to "Russell 1000",
        Regex("""(?i)russell\s?3000""") to "Russell 3000",
        Regex("""(?i)dow\s?jones\s?industrial""") to "Dow Jones Industrial Average",
        Regex("""(?i)msci\s?acwi""") to "MSCI ACWI",
        Regex("""(?i)msci\s?world""") to "MSCI World",
        Regex("""(?i)msci\s?emerging""") to "MSCI Emerging Markets",
        Regex("""(?i)msci\s?eafe""") to "MSCI EAFE",
        Regex("""(?i)ftse\s?all[\s-]?world""") to "FTSE All-World",
        Regex("""(?i)stoxx\s?europe\s?600""") to "STOXX Europe 600",
        Regex("""(?i)euro\s?stoxx\s?50""") to "Euro STOXX 50",
        Regex("""(?i)\bdax\b""") to "DAX",
        Regex("""(?i)bloomberg\s(?:u\.?s\.?\s)?aggregate|\bagg\b""") to "Bloomberg US Aggregate",
    )

    fun indexByName(name: String): String? = INDEXE.firstOrNull { it.first.containsMatchIn(name) }?.second

    // ---- Merging the stages

    // Catalog entries (UCITS ETFs): costs, provider, index and distribution type are in the catalog; there is no leverage there.
    class KatalogEtf(val symbol: String, val name: String, val anbieter: String, val kosten: Double?, val index: String?, val acc: Boolean?)

    fun fromCatalog(k: List<KatalogEtf>): List<Produkt> = k.map {
        Produkt(
            it.symbol, it.name, it.anbieter, null, it.kosten, it.index ?: indexByName(it.name), true, Art.NORMAL, null,
            ausschuettung = it.acc?.let { a -> if (a) Ausschuettung.THESAURIEREND else Ausschuettung.AUSSCHUETTEND }, herkunft = Herkunft.KATALOG,
        )
    }

    // Profile at Yahoo; rendite in percent, volumen in the fund currency (not in millions)
    data class Profil(
        val familie: String?, val kategorie: String?, val rechtsform: String?, val kosten: Double?, val volumen: Double?, val waehrung: String?, val rendite: Double?,
    )

    private fun raw(e: JsonElement?): Double? = when (e) {
        is JsonObject -> (e["raw"] as? JsonPrimitive)?.doubleOrNull
        is JsonPrimitive -> if (e is JsonNull) null else e.doubleOrNull
        else -> null
    }

    private fun text(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }

    // Response of quoteSummary (modules fundProfile and summaryDetail); null without a readable result. The expense ratio comes as a fraction
    // (0,000945), so does the yield; values outside 0 to 5 percent costs count as an error of the source.
    fun parseEtfProfile(json: String): Profil? = runCatching {
        val r = Json.parseToJsonElement(json).jsonObject["quoteSummary"]?.jsonObject?.get("result")?.let { it as? JsonArray }?.firstOrNull()?.jsonObject
            ?: return null
        val fp = r["fundProfile"] as? JsonObject
        val sd = r["summaryDetail"] as? JsonObject
        val kosten = raw((fp?.get("feesExpensesInvestment") as? JsonObject)?.get("annualReportExpenseRatio"))?.takeIf { it > 0 && it < 0.05 }?.times(100)
        val rendite = (raw(sd?.get("yield")) ?: raw(sd?.get("trailingAnnualDividendYield")))?.takeIf { it >= 0 && it < 1.0 }?.times(100)
        val volumen = raw(sd?.get("totalAssets"))?.takeIf { it > 0 }
        val p = Profil(text(fp?.get("family")), text(fp?.get("categoryName")), text(fp?.get("legalType")), kosten, volumen, text(sd?.get("currency")), rendite)
        if (p.familie == null && p.kategorie == null && p.kosten == null && p.volumen == null && p.rendite == null) null else p
    }.getOrNull()

    // Local storage of the profiles: one line per fund, fields with tabs, missing values empty
    class Gespeichert(val symbol: String, val zeit: Long, val profil: Profil)

    fun persist(liste: Collection<Gespeichert>): String = liste.joinToString("\n") { g ->
        val p = g.profil
        listOf(
            g.symbol, g.zeit.toString(), p.familie.orEmpty(), p.kategorie.orEmpty(), p.rechtsform.orEmpty(), p.kosten?.toString().orEmpty(),
            p.volumen?.toString().orEmpty(), p.waehrung.orEmpty(), p.rendite?.toString().orEmpty(),
        ).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
    }

    fun loadFrom(text: String): List<Gespeichert> = text.lineSequence().mapNotNull { z ->
        val f = z.split('\t')
        if (f.size < 9) return@mapNotNull null
        val zeit = f[1].toLongOrNull() ?: return@mapNotNull null
        fun s(i: Int) = f[i].takeIf { it.isNotEmpty() }
        Gespeichert(f[0], zeit, Profil(s(2), s(3), s(4), s(5)?.toDoubleOrNull(), s(6)?.toDoubleOrNull(), s(7), s(8)?.toDoubleOrNull()))
    }.toList()

    // Put a profile onto a product: what Yahoo delivers applies; category "Leveraged" or "Inverse" determines the type
    fun withProfile(p: Produkt, pr: Profil?): Produkt {
        if (pr == null) return p
        val rendite = pr.rendite ?: p.rendite
        val art = kindFromCategory(pr.kategorie, p.art, p.name)
        return p.copy(
            anbieter = pr.familie ?: p.anbieter,
            kosten = pr.kosten ?: p.kosten,
            volumenMio = pr.volumen?.div(1_000_000.0) ?: p.volumenMio,
            volumenGanz = if (pr.volumen != null) isWholeFundVolume(pr.familie ?: p.anbieter) else p.volumenGanz,
            rendite = rendite,
            kategorie = pr.kategorie ?: p.kategorie,
            art = art,
            faktor = if (art == p.art) p.faktor else factorFromName(p.name),
            // Without a type statement in the catalog: yield above zero means distributing, zero means accumulating
            ausschuettung = p.ausschuettung ?: rendite?.let { if (it > 0.0) Ausschuettung.AUSSCHUETTEND else Ausschuettung.THESAURIEREND },
        )
    }

    // All stages into one list per symbol: SEC file, then catalog (adds or replaces data), then additional source, then the profiles.
    fun joinTogether(sec: List<Produkt>, katalog: List<Produkt>, zusatz: List<Produkt>, profile: Map<String, Profil>): List<Produkt> {
        val aus = LinkedHashMap<String, Produkt>()
        for (p in sec) aus.putIfAbsent(p.symbol, p)
        for (k in katalog) {
            val alt = aus[k.symbol]
            aus[k.symbol] = if (alt == null) k else alt.copy(
                kosten = k.kosten ?: alt.kosten, anbieter = k.anbieter.ifBlank { alt.anbieter }, index = k.index ?: alt.index, ausschuettung = k.ausschuettung ?: alt.ausschuettung,
            )
        }
        for (z in zusatz) {
            val alt = aus[z.symbol]
            aus[z.symbol] = if (alt == null) z else alt.copy(
                volumenMio = alt.volumenMio ?: z.volumenMio, kosten = alt.kosten ?: z.kosten, anbieter = alt.anbieter.ifBlank { z.anbieter },
                kategorie = alt.kategorie ?: z.kategorie,
            )
        }
        return aus.values.map { withProfile(it, profile[it.symbol]) }
    }

    // ---- Filter and sorting

    enum class HebelWahl { ALLE, OHNE, GEHEBELT, INVERS }
    enum class AusWahl { ALLE, AUSSCHUETTEND, THESAURIEREND }
    enum class Sortierung { KOSTEN, VOLUMEN, NAME }

    // anbieter: empty = all. A product without a known value for a set criterion drops out; the UI states how many
    // products are still without an expense ratio.
    data class Filter(
        val kostenMax: Double? = null, val volumenMinMio: Double? = null, val hebel: HebelWahl = HebelWahl.ALLE, val anbieter: Set<String> = emptySet(),
        val ausschuettung: AusWahl = AusWahl.ALLE, val suche: String = "",
    )

    fun filterItems(liste: List<Produkt>, f: Filter, sortierung: Sortierung = Sortierung.KOSTEN): List<Produkt> {
        val q = f.suche.trim().lowercase()
        val treffer = liste.filter { p ->
            (f.kostenMax == null || (p.kosten != null && p.kosten <= f.kostenMax + 1e-9)) &&
                (f.volumenMinMio == null || (p.volumenMio != null && p.volumenMio >= f.volumenMinMio)) &&
                when (f.hebel) {
                    HebelWahl.ALLE -> true
                    HebelWahl.OHNE -> p.art == Art.NORMAL
                    HebelWahl.GEHEBELT -> p.art == Art.GEHEBELT
                    HebelWahl.INVERS -> p.art == Art.INVERS
                } &&
                (f.anbieter.isEmpty() || providerKey(p.anbieter) in f.anbieter) &&
                when (f.ausschuettung) {
                    AusWahl.ALLE -> true
                    AusWahl.AUSSCHUETTEND -> p.ausschuettung == Ausschuettung.AUSSCHUETTEND
                    AusWahl.THESAURIEREND -> p.ausschuettung == Ausschuettung.THESAURIEREND
                } &&
                (q.isEmpty() || p.symbol.lowercase().contains(q) || p.name.lowercase().contains(q) || (p.index?.lowercase()?.contains(q) == true) ||
                    p.anbieter.lowercase().contains(q))
        }
        return when (sortierung) {
            // Ascending, unknown costs last, on a tie the larger volume first
            Sortierung.KOSTEN -> treffer.sortedWith(compareBy<Produkt> { it.kosten == null }.thenBy { it.kosten ?: 0.0 }.thenByDescending { it.volumenMio ?: 0.0 })
            Sortierung.VOLUMEN -> treffer.sortedWith(compareBy<Produkt> { it.volumenMio == null }.thenByDescending { it.volumenMio ?: 0.0 })
            Sortierung.NAME -> treffer.sortedBy { it.name.lowercase() }
        }
    }

    // Provider for comparison: legal forms and articles removed, ignoring case ("The Vanguard Group" and "Vanguard" the same)
    fun providerKey(a: String): String {
        var s = a.trim().lowercase().removePrefix("the ").trim()
        val ende = listOf(" group", " inc.", " inc", " llc", " ltd", " ltd.", " lp", " corp.", " corp", " advisors", " fund advisors", " investment management", " management", " asset management", " global")
        var geaendert = true
        while (geaendert) { geaendert = false; for (e in ende) if (s.endsWith(e)) { s = s.removeSuffix(e).trim().trimEnd(','); geaendert = true } }
        // Known brands behind an administrator: BlackRock Fund Advisors administers iShares
        return when {
            s.startsWith("blackrock") -> "ishares"
            s.startsWith("state street") -> "spdr"
            else -> s
        }
    }

    // Providers with key and display name, the most products first
    fun providerList(liste: List<Produkt>, max: Int = 12): List<Pair<String, String>> =
        liste.filter { it.anbieter.isNotBlank() }.groupBy { providerKey(it.anbieter) }
            .filter { it.key.isNotEmpty() }.entries.sortedByDescending { it.value.size }.take(max)
            .map { (k, v) -> k to brandName(k, v.first().anbieter) }

    private fun brandName(schluessel: String, roh: String): String = when (schluessel) {
        "ishares" -> "iShares"
        "spdr" -> "SPDR"
        else -> roh.trim().removePrefix("The ").trim().let { n -> if (n.any { it.isLowerCase() }) n else FinderEtf.displayNameOf(n) }
    }
}
