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

// ETF-Produkte als Grundmenge im Aktienfinder (0.88): Suche nach Kostenquote, Fondsvolumen, Referenzindex, Hebel, Anbieter und
// Ausschuettung. Reine Rechnung ohne Netz und Oberflaeche. Drei Stufen: (1) Datei etf-produkte.json (SEC Form N-CEN: Ticker, Name,
// Verwalter, Nettovermoegen, Indexfonds, Vielfaches oder Gegenteil eines Index) und der Katalog (Kostenquote, Anbieter, Index,
// Ausschuettungsart der UCITS-ETFs), (2) das Profil bei Yahoo (quoteSummary fundProfile und summaryDetail: Kostenquote, Familie,
// Kategorie, Volumen, Rendite), das die App im Hintergrund sammelt und lokal ablegt (EtfProdukteLauf), (3) eine Zusatzquelle,
// wenn die Fassung eine hat (market/EtfListeZusatz.kt). Spaetere Stufen ueberschreiben nur, was sie wirklich liefern.
object EtfProdukte {

    const val DATEI = "etf-produkte.json"
    const val ADRESSE = "https://www.sec.gov/data-research/sec-markets-data/form-n-cen-data-sets"

    enum class Art { NORMAL, GEHEBELT, INVERS }

    enum class Ausschuettung { AUSSCHUETTEND, THESAURIEREND }

    enum class Herkunft { SEC, KATALOG, ZUSATZ }

    // volumenMio: Fondsvolumen in Millionen der Fondswaehrung (US-Dollar bei den SEC-Angaben), kosten und rendite in Prozent pro Jahr.
    // faktor: Hebel aus dem Namen (3, 2, -1 ...), null wenn der Name keinen nennt. indexfonds: null, wenn unbekannt.
    data class Produkt(
        val symbol: String, val name: String, val anbieter: String = "", val volumenMio: Double? = null, val kosten: Double? = null,
        val index: String? = null, val indexfonds: Boolean? = null, val art: Art = Art.NORMAL, val faktor: Double? = null,
        val rendite: Double? = null, val ausschuettung: Ausschuettung? = null, val kategorie: String? = null, val herkunft: Herkunft = Herkunft.SEC,
        // Das Volumen umfasst den ganzen Fonds mit allen Anteilsklassen (Yahoo bei Vanguard), nicht nur diese Klasse
        val volumenGanz: Boolean = false,
    )

    // Vanguard meldet das Volumen je Fonds, die ETF-Klasse ist nur ein Teil davon
    fun volumenIstGanzerFonds(anbieter: String): Boolean = anbieter.contains("vanguard", ignoreCase = true)

    // ---- Datei der SEC-Angaben

    class Datei(val stand: String, val produkte: List<Produkt>)

    // p: [Ticker, Name, Verwalter, Nettovermoegen in Mio., Indexfonds 0/1, Vielfaches oder Gegenteil 0/1]
    fun lesen(text: String): Datei? = runCatching {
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
            val name = anzeigeName(n)
            val art = if (mehrfach) artAusName(name) else Art.NORMAL
            Produkt(
                s, name, verwalter, mio, null, indexAusName(name), index, art, if (mehrfach) faktorAusName(name) else null,
                herkunft = Herkunft.SEC,
            )
        }
        Datei(stand, p)
    }.getOrNull()

    // Namen der SEC-Meldungen stehen oft in Grossbuchstaben (VANGUARD 500 INDEX FUND); Mischschreibung bleibt.
    fun anzeigeName(name: String): String = FinderEtf.anzeigeName(name.replace("(R)", "").replace("  ", " ").trim())

    // ---- Hebel

    private val FAKTOR = Regex("""(?i)(?<![\w.])(-?\d(?:[.,]\d)?)\s?x(?![a-z])""")

    // Hebel aus dem Namen: "Bull 3X" 3, "Ultra" 2, "UltraPro" 3, "Bear 1X", "Inverse", "Short" -1; null ohne Angabe.
    fun faktorAusName(name: String): Double? {
        val n = name.lowercase()
        val z = FAKTOR.find(name)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
        // Anleihenfonds mit kurzer Laufzeit sind weder gehebelt noch invers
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

    // Art eines Fonds, der laut Meldung ein Vielfaches oder das Gegenteil eines Index verfolgt
    fun artAusName(name: String): Art {
        val f = faktorAusName(name)
        return if (f != null && f < 0) Art.INVERS else Art.GEHEBELT
    }

    // Art nach der Kategorie bei Yahoo ("Trading--Leveraged Equity", "Trading--Inverse Equity", "Trading--Leveraged Debt")
    fun artAusKategorie(kategorie: String?, vorher: Art, name: String): Art {
        val k = kategorie?.lowercase() ?: return vorher
        return when {
            k.contains("inverse") -> Art.INVERS
            k.contains("leveraged") -> if (faktorAusName(name)?.let { it < 0 } == true) Art.INVERS else Art.GEHEBELT
            else -> vorher
        }
    }

    fun artText(art: Art, faktor: Double?, deutsch: Boolean): String = when (art) {
        Art.NORMAL -> if (deutsch) "Ohne Hebel" else "Not leveraged"
        else -> {
            val f = faktor?.let { (if (it == Math.rint(it)) it.toInt().toString() else it.toString()).replace('-', '−') + "×" }
            (if (art == Art.INVERS) (if (deutsch) "Invers" else "Inverse") else (if (deutsch) "Gehebelt" else "Leveraged")) + (f?.let { " $it" } ?: "")
        }
    }

    // ---- Referenzindex aus dem Namen (nur eindeutige Nennungen)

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

    fun indexAusName(name: String): String? = INDEXE.firstOrNull { it.first.containsMatchIn(name) }?.second

    // ---- Zusammenfuehren der Stufen

    // Katalogeintraege (UCITS-ETFs): Kosten, Anbieter, Index und Ausschuettungsart stehen im Katalog; Hebel gibt es dort nicht.
    class KatalogEtf(val symbol: String, val name: String, val anbieter: String, val kosten: Double?, val index: String?, val acc: Boolean?)

    fun ausKatalog(k: List<KatalogEtf>): List<Produkt> = k.map {
        Produkt(
            it.symbol, it.name, it.anbieter, null, it.kosten, it.index ?: indexAusName(it.name), true, Art.NORMAL, null,
            ausschuettung = it.acc?.let { a -> if (a) Ausschuettung.THESAURIEREND else Ausschuettung.AUSSCHUETTEND }, herkunft = Herkunft.KATALOG,
        )
    }

    // Profil bei Yahoo; rendite in Prozent, volumen in der Fondswaehrung (nicht in Millionen)
    data class Profil(
        val familie: String?, val kategorie: String?, val rechtsform: String?, val kosten: Double?, val volumen: Double?, val waehrung: String?, val rendite: Double?,
    )

    private fun raw(e: JsonElement?): Double? = when (e) {
        is JsonObject -> (e["raw"] as? JsonPrimitive)?.doubleOrNull
        is JsonPrimitive -> if (e is JsonNull) null else e.doubleOrNull
        else -> null
    }

    private fun text(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }

    // Antwort von quoteSummary (Module fundProfile und summaryDetail); null ohne lesbares Ergebnis. Die Kostenquote kommt als Anteil
    // (0,000945), die Rendite ebenso; Werte ausserhalb 0 bis 5 Prozent Kosten gelten als Fehler der Quelle.
    fun profilLesen(json: String): Profil? = runCatching {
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

    // Lokale Ablage der Profile: eine Zeile je Fonds, Felder mit Tabulator, fehlende Werte leer
    class Gespeichert(val symbol: String, val zeit: Long, val profil: Profil)

    fun speichern(liste: Collection<Gespeichert>): String = liste.joinToString("\n") { g ->
        val p = g.profil
        listOf(
            g.symbol, g.zeit.toString(), p.familie.orEmpty(), p.kategorie.orEmpty(), p.rechtsform.orEmpty(), p.kosten?.toString().orEmpty(),
            p.volumen?.toString().orEmpty(), p.waehrung.orEmpty(), p.rendite?.toString().orEmpty(),
        ).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
    }

    fun laden(text: String): List<Gespeichert> = text.lineSequence().mapNotNull { z ->
        val f = z.split('\t')
        if (f.size < 9) return@mapNotNull null
        val zeit = f[1].toLongOrNull() ?: return@mapNotNull null
        fun s(i: Int) = f[i].takeIf { it.isNotEmpty() }
        Gespeichert(f[0], zeit, Profil(s(2), s(3), s(4), s(5)?.toDoubleOrNull(), s(6)?.toDoubleOrNull(), s(7), s(8)?.toDoubleOrNull()))
    }.toList()

    // Profil auf ein Produkt legen: Was Yahoo liefert, gilt; Kategorie "Leveraged" oder "Inverse" bestimmt die Art
    fun mitProfil(p: Produkt, pr: Profil?): Produkt {
        if (pr == null) return p
        val rendite = pr.rendite ?: p.rendite
        val art = artAusKategorie(pr.kategorie, p.art, p.name)
        return p.copy(
            anbieter = pr.familie ?: p.anbieter,
            kosten = pr.kosten ?: p.kosten,
            volumenMio = pr.volumen?.div(1_000_000.0) ?: p.volumenMio,
            volumenGanz = if (pr.volumen != null) volumenIstGanzerFonds(pr.familie ?: p.anbieter) else p.volumenGanz,
            rendite = rendite,
            kategorie = pr.kategorie ?: p.kategorie,
            art = art,
            faktor = if (art == p.art) p.faktor else faktorAusName(p.name),
            // Ohne Angabe der Art im Katalog gilt: Rendite ueber null heisst ausschuettend, null heisst thesaurierend
            ausschuettung = p.ausschuettung ?: rendite?.let { if (it > 0.0) Ausschuettung.AUSSCHUETTEND else Ausschuettung.THESAURIEREND },
        )
    }

    // Alle Stufen zu einer Liste je Symbol: SEC-Datei, dann Katalog (ergaenzt oder ersetzt Angaben), dann Zusatz, dann die Profile.
    fun zusammen(sec: List<Produkt>, katalog: List<Produkt>, zusatz: List<Produkt>, profile: Map<String, Profil>): List<Produkt> {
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
        return aus.values.map { mitProfil(it, profile[it.symbol]) }
    }

    // ---- Filter und Sortierung

    enum class HebelWahl { ALLE, OHNE, GEHEBELT, INVERS }
    enum class AusWahl { ALLE, AUSSCHUETTEND, THESAURIEREND }
    enum class Sortierung { KOSTEN, VOLUMEN, NAME }

    // anbieter: leer = alle. Ein Produkt ohne bekannten Wert fuer ein gesetztes Kriterium faellt heraus; die Oberflaeche nennt, wie viele
    // Produkte noch ohne Kostenquote sind.
    data class Filter(
        val kostenMax: Double? = null, val volumenMinMio: Double? = null, val hebel: HebelWahl = HebelWahl.ALLE, val anbieter: Set<String> = emptySet(),
        val ausschuettung: AusWahl = AusWahl.ALLE, val suche: String = "",
    )

    fun filtern(liste: List<Produkt>, f: Filter, sortierung: Sortierung = Sortierung.KOSTEN): List<Produkt> {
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
                (f.anbieter.isEmpty() || anbieterSchluessel(p.anbieter) in f.anbieter) &&
                when (f.ausschuettung) {
                    AusWahl.ALLE -> true
                    AusWahl.AUSSCHUETTEND -> p.ausschuettung == Ausschuettung.AUSSCHUETTEND
                    AusWahl.THESAURIEREND -> p.ausschuettung == Ausschuettung.THESAURIEREND
                } &&
                (q.isEmpty() || p.symbol.lowercase().contains(q) || p.name.lowercase().contains(q) || (p.index?.lowercase()?.contains(q) == true) ||
                    p.anbieter.lowercase().contains(q))
        }
        return when (sortierung) {
            // Aufsteigend, unbekannte Kosten zuletzt, bei Gleichstand das groessere Volumen zuerst
            Sortierung.KOSTEN -> treffer.sortedWith(compareBy<Produkt> { it.kosten == null }.thenBy { it.kosten ?: 0.0 }.thenByDescending { it.volumenMio ?: 0.0 })
            Sortierung.VOLUMEN -> treffer.sortedWith(compareBy<Produkt> { it.volumenMio == null }.thenByDescending { it.volumenMio ?: 0.0 })
            Sortierung.NAME -> treffer.sortedBy { it.name.lowercase() }
        }
    }

    // Anbieter zum Vergleich: Rechtsformen und Artikel weg, ohne Gross- und Kleinschreibung ("The Vanguard Group" und "Vanguard" gleich)
    fun anbieterSchluessel(a: String): String {
        var s = a.trim().lowercase().removePrefix("the ").trim()
        val ende = listOf(" group", " inc.", " inc", " llc", " ltd", " ltd.", " lp", " corp.", " corp", " advisors", " fund advisors", " investment management", " management", " asset management", " global")
        var geaendert = true
        while (geaendert) { geaendert = false; for (e in ende) if (s.endsWith(e)) { s = s.removeSuffix(e).trim().trimEnd(','); geaendert = true } }
        // Bekannte Marken hinter einem Verwalter: BlackRock Fund Advisors verwaltet iShares
        return when {
            s.startsWith("blackrock") -> "ishares"
            s.startsWith("state street") -> "spdr"
            else -> s
        }
    }

    // Anbieter mit Schluessel und Anzeigename, die meisten Produkte zuerst
    fun anbieterListe(liste: List<Produkt>, max: Int = 12): List<Pair<String, String>> =
        liste.filter { it.anbieter.isNotBlank() }.groupBy { anbieterSchluessel(it.anbieter) }
            .filter { it.key.isNotEmpty() }.entries.sortedByDescending { it.value.size }.take(max)
            .map { (k, v) -> k to markenName(k, v.first().anbieter) }

    private fun markenName(schluessel: String, roh: String): String = when (schluessel) {
        "ishares" -> "iShares"
        "spdr" -> "SPDR"
        else -> roh.trim().removePrefix("The ").trim().let { n -> if (n.any { it.isLowerCase() }) n else FinderEtf.anzeigeName(n) }
    }
}
