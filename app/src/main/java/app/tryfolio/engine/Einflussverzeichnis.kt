package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

// [Grosses Ganzes 0.73] Influence directory: connects influencing factors (rates, oil, chokepoints, programs, commodities ...)
// with countries, industries and individual securities. Each connection carries its type (reported, measured, derived), a
// source, a date and an expiry date; expired connections drop out. The basis are the files in
// assets/welt (read via WeltDaten) and the existing ticker lists of the chokepoints, areas of tension and of ENSO.
// Industries affect all catalog securities of the industry (derived), individual securities only if they are named.
object Einflussverzeichnis {
    enum class Art { GEMESSEN, GEMELDET, ABGELEITET }

    enum class Typ { ZINS, ENERGIE, WAEHRUNG, NACHFRAGE, ZYKLUS, ROHSTOFF, ENGPASS, SPANNUNG, KLIMA, PROGRAMM, DURCHBRUCH, LAND }

    // PROFIL: commodities that concern a company by its profile (Rohstoffprofil), not by industry
    enum class ZielArt { WERT, BRANCHE, LAND, PROFIL }

    data class Ziel(val art: ZielArt, val schluessel: String)

    // richtung: +1 rises with the factor, -1 falls, 0 only affected; im: the industry connection only applies to companies in these
    // countries (null: everywhere); stand and ablauf in days since 1970, ablauf 0 = none
    class Kante(
        val groesse: String, val ziel: Ziel, val art: Art, val richtung: Int, val beleg: String,
        val stand: Long, val ablauf: Long, val im: Set<String>? = null,
        // [0.77] Source text in English (empty: only German exists)
        val belegEn: String = "",
    ) {
        fun evidenceOf(deutsch: Boolean) = if (deutsch || belegEn.isBlank()) beleg else belegEn
    }

    // de and en empty: the name comes from the texts of the respective page (chokepoint, area of tension)
    class Groesse(
        val id: String, val typ: Typ, val de: String, val en: String, val kurzDe: String, val kurzEn: String,
        val stand: Long, val ablauf: Long,
    ) {
        // Identifier without prefix (engpass:chokepoint6 -> chokepoint6)
        val kurz: String get() = id.substringAfter(':')
        fun name(deutsch: Boolean) = if (deutsch) de else en
        fun chainOf(deutsch: Boolean) = if (deutsch) kurzDe else kurzEn
    }

    // prozent: share of world production (0 = not published)
    class Anteil(val land: String, val prozent: Int)

    class Rohstoff(
        val id: String, val de: String, val en: String, val kapitel: String, val laender: List<Anteil>,
        val kritisch: Boolean, val strategisch: Boolean, val kurs: String?,
        // [0.76] own source and year of the production shares where they do not come from the USGS Summaries (uranium: World Nuclear Association)
        val quelle: String? = null, val quelleUrl: String? = null, val jahr: Int = 0,
        // [0.76] embargo: an embargo against Russia and Kazakhstan hits the supply chain even if the three largest producer countries
        // stay below HOHE_KONZENTRATION (uranium: Kazakhstan, Russia and Uzbekistan together 51 percent of production)
        val embargo: Boolean = false,
        // [0.76] World production of the year mengenJahr in einheit (t, kg or m3), the production volumes per country (laender are the shares),
        // the rest without country information and the price of the year preisJahr in US dollars per unit (preisQuelle: code of the price source)
        val mengen: Mengen? = null,
    ) {
        fun name(deutsch: Boolean) = if (deutsch) de else en

        // Share of the three largest producer countries in percent; null without published shares
        val konzentration: Int? get() =
            laender.map { it.prozent }.filter { it > 0 }.sortedDescending().take(3).sum().takeIf { it > 0 }
    }

    // Production volumes of a commodity: per country the quantity in einheit, rest without country information; preis in US dollars per unit (null: no price)
    class Mengen(
        val einheit: String, val jahr: Int, val laender: List<LandMenge>, val rest: Double,
        val preis: Double?, val preisJahr: Int, val preisQuelle: String?,
        // Code of the source of the quantities (myb: USGS Minerals Yearbook, mcs: USGS Mineral Commodity Summaries); null in older states
        val mengenQuelle: String? = null,
    )

    class LandMenge(val land: String, val menge: Double)

    // Production volume of a company (report of the company or of a statistic), with year
    class FirmaMenge(val menge: Double, val jahr: Int)

    // Capacity of a company's mines for a commodity, proportional to ownership, per country (unit as for the quantities
    // of the commodity); verwertbar of gesamt facilities of the company have a capacity figure
    class Anlage(val menge: Double, val laender: List<LandMenge>, val jahr: Int, val verwertbar: Int, val gesamt: Int)

    class Index(
        val groessen: Map<String, Groesse>, val kanten: List<Kante>, val rohstoffe: Map<String, Rohstoff>,
        val branchenRohstoffe: Map<String, List<String>>, val rohstoffStand: Long, val rohstoffQuelle: String, val rohstoffJahr: Int,
        val stand: Long,
        // [0.76] Production volumes of companies: ticker (uppercase) -> commodity -> quantity
        val firmenMengen: Map<String, Map<String, FirmaMenge>> = emptyMap(),
        // Capacity of companies' mines: ticker (uppercase) -> commodity -> facility
        val anlagen: Map<String, Map<String, Anlage>> = emptyMap(),
    )

    // What is known about a security: ticker, industry (key as in Industry), country for diversification and headquarters (alpha-2)
    // [0.76] industrie: fine industry (Yahoo) and beschreibung: business description, if loaded; from these
    // Rohstoffprofil determines the commodities of the company
    class Wertbild(
        val symbol: String, val branche: String?, val land: String?, val sitz: String? = null,
        val industrie: String? = null, val beschreibung: String? = null,
        // Ticker of the main listing if the portfolio holds another one (NVD.DE instead of NVDA)
        val kanon: String? = null,
    )

    class Verweis(val groesse: Groesse, val kante: Kante)

    // A position in the portfolio or on the watchlist; gewicht: share of the portfolio (0 for watchlist)
    // [0.88 Welle 2] ueberEtf: part of the weight that is in the portfolio via ETFs (the look-through)
    class Bestand(val wert: Wertbild, val name: String, val gewicht: Double, val ueberEtf: Double = 0.0)

    class Treffer(val bestand: Bestand, val kante: Kante)

    val EU: Set<String> = setOf(
        "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IE", "IT", "LV", "LT", "LU", "MT", "NL",
        "PL", "PT", "RO", "SK", "SI", "ES", "SE",
    )

    // ISO alpha-3 to alpha-2 for the neighbors of the chokepoints and the countries of the areas of tension
    private val A3: Map<String, String> = mapOf(
        "IRN" to "IR", "OMN" to "OM", "ARE" to "AE", "YEM" to "YE", "DJI" to "DJ", "ERI" to "ER", "EGY" to "EG", "PAN" to "PA",
        "MYS" to "MY", "IDN" to "ID", "SGP" to "SG", "TWN" to "TW", "CHN" to "CN", "TUR" to "TR", "ESP" to "ES", "MAR" to "MA",
        "ZAF" to "ZA", "GBR" to "GB", "FRA" to "FR", "DNK" to "DK", "SWE" to "SE", "RUS" to "RU", "UKR" to "UA", "KOR" to "KR",
        "JPN" to "JP", "PHL" to "PH", "AUS" to "AU", "PNG" to "PG", "CUB" to "CU", "MEX" to "MX", "HTI" to "HT", "DOM" to "DO",
        "USA" to "US", "CHL" to "CL", "ARG" to "AR", "TLS" to "TL", "BLR" to "BY", "LBN" to "LB", "SYR" to "SY", "SAU" to "SA",
        "PRK" to "KP", "VNM" to "VN", "IND" to "IN", "PAK" to "PK", "POL" to "PL", "LTU" to "LT", "EST" to "EE", "LVA" to "LV",
        "VEN" to "VE", "GUY" to "GY", "SDN" to "SD", "SSD" to "SS", "MLI" to "ML", "BFA" to "BF", "NER" to "NE", "ISR" to "IL",
    )

    fun alpha2(a3: String): String? = A3[a3]

    @Serializable
    private class GruppeD(
        val art: String = "ABGELEITET", val r: Int = 0, val beleg: String = "",
        val branchen: List<String> = emptyList(), val laender: List<String> = emptyList(), val werte: List<String> = emptyList(),
        val im: List<String> = emptyList(), val stand: String = "", val ben: String = "",
    )

    @Serializable
    private class GroesseD(
        val id: String, val typ: String, val de: String = "", val en: String = "", val kd: String = "", val ke: String = "",
        val stand: String = "", val ablauf: String = "", val gruppen: List<GruppeD> = emptyList(),
    )

    @Serializable
    private class EinflussD(val v: Int = 1, val stand: String = "", val groessen: List<GroesseD> = emptyList())

    @Serializable
    private class AnteilD(val c: String, val p: Int = 0)

    @Serializable
    private class RohstoffD(
        val id: String, val de: String = "", val en: String = "", val u: String = "", val l: List<AnteilD> = emptyList(),
        val k: Int = 0, val s: Int = 0, val kurs: String? = null,
        val q: String? = null, val qu: String? = null, val j: Int = 0, val e: Int = 0,
        val me: String = "t", val mj: Int = 0, val lm: List<MengeD> = emptyList(), val ru: Double = 0.0,
        val pr: Double? = null, val pj: Int = 0, val pq: String? = null, val mq: String? = null,
    )

    @Serializable
    private class MengeD(val c: String, val m: Double = 0.0)

    @Serializable
    private class FirmaD(val r: String, val m: Double = 0.0, val j: Int = 0)

    @Serializable
    private class AnlageD(val m: Double = 0.0, val l: List<MengeD> = emptyList(), val n: Int = 0, val t: Int = 0)

    @Serializable
    private class AnlagenFirmaD(val s: List<String> = emptyList(), val r: Map<String, AnlageD> = emptyMap())

    @Serializable
    private class AnlagenD(val v: Int = 1, val jahr: Int = 0, val firmen: List<AnlagenFirmaD> = emptyList())

    @Serializable
    private class RohstoffeD(
        val v: Int = 1, val stand: String = "", val jahr: Int = 0, val quelle: String = "",
        val rohstoffe: List<RohstoffD> = emptyList(), val branchen: Map<String, List<String>> = emptyMap(),
        val firmen: Map<String, List<FirmaD>> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true }

    // Quantities from the fields of the file; null if the file does not have them (older states) or the world quantity is missing
    private fun quantitiesFrom(x: RohstoffD): Mengen? {
        if (x.lm.isEmpty() && x.ru <= 0.0) return null
        val laender = x.lm.filter { it.m > 0.0 }.map { LandMenge(it.c, it.m) }
        return Mengen(x.me, x.mj, laender, x.ru.coerceAtLeast(0.0), x.pr?.takeIf { it > 0.0 }, x.pj, x.pq, x.mq)
    }

    // "2026-11-10" or "2026-11" as day since 1970; 0 on errors
    fun dayOf(text: String): Long = runCatching {
        val t = text.trim()
        if (t.length == 7) LocalDate.parse("$t-01").toEpochDay() else LocalDate.parse(t).toEpochDay()
    }.getOrDefault(0L)

    // Order of the types: measured before reported before derived
    private fun kindOf(s: String): Art = Art.entries.firstOrNull { it.name == s } ?: Art.ABGELEITET

    private fun dependencyTargets(g: GruppeD): List<Ziel> =
        g.branchen.map { Ziel(ZielArt.BRANCHE, it) } + g.laender.map { Ziel(ZielArt.LAND, it) } + g.werte.map { Ziel(ZielArt.WERT, it) }

    private fun toSetOrNull(l: List<String>): Set<String>? =
        if (l.isEmpty()) null else l.flatMapTo(HashSet()) { if (it == "EU") EU else listOf(it) }

    // The index from the shipped files, built once
    val geladen: Index by lazy { buildIndex(WeltDaten.text(WeltDaten.EINFLUSS), WeltDaten.text(WeltDaten.ROHSTOFFE), anlagen = WeltDaten.text(WeltDaten.ANLAGEN)) }

    // Builds the index from the files (null: file missing) and the existing lists.
    fun buildIndex(
        einfluss: String?, rohstoffe: String?,
        engpaesse: List<Engpaesse.Stelle> = Engpaesse.STELLEN,
        spannungen: List<Spannungen.Gebiet> = Spannungen.GEBIETE,
        enso: List<String> = Enso.WERTE,
        durchbrueche: List<Durchbrueche.Thema> = Durchbrueche.THEMEN,
        anlagen: String? = null,
    ): Index {
        val e = einfluss?.let { runCatching { json.decodeFromString(EinflussD.serializer(), it) }.getOrNull() }
        val r = rohstoffe?.let { runCatching { json.decodeFromString(RohstoffeD.serializer(), it) }.getOrNull() }
        val listenStand = dayOf(e?.stand.orEmpty())
        val groessen = LinkedHashMap<String, Groesse>()
        val kanten = ArrayList<Kante>()

        fun sizeFor(id: String, typ: Typ, de: String = "", en: String = "", kd: String = "", ke: String = "", stand: Long = listenStand, ablauf: Long = 0L) {
            if (id !in groessen) groessen[id] = Groesse(id, typ, de, en, kd, ke, stand, ablauf)
        }

        // Existing ticker lists: per chokepoint, area and ENSO one factor with its securities and countries
        for (s in engpaesse) {
            val id = "engpass:" + s.id
            sizeFor(id, Typ.ENGPASS)
            val beleg = "Handliste der Route (IWF PortWatch)"
            s.werte.forEach { kanten += Kante(id, Ziel(ZielArt.WERT, it), Art.ABGELEITET, 0, beleg, listenStand, 0L) }
            s.anrainer.mapNotNull { alpha2(it) }.forEach { kanten += Kante(id, Ziel(ZielArt.LAND, it), Art.ABGELEITET, 0, "Anrainer der Route", listenStand, 0L) }
        }
        for (g in spannungen) {
            val id = "spannung:" + g.id
            sizeFor(id, Typ.SPANNUNG)
            val beleg = "Handliste der Region (GDELT)"
            g.werte.forEach { kanten += Kante(id, Ziel(ZielArt.WERT, it), Art.ABGELEITET, 0, beleg, listenStand, 0L) }
            g.laender.mapNotNull { alpha2(it) }.forEach { kanten += Kante(id, Ziel(ZielArt.LAND, it), Art.ABGELEITET, 0, "Beteiligte Staaten", listenStand, 0L) }
        }
        sizeFor("klima:enso", Typ.KLIMA)
        enso.forEach { kanten += Kante("klima:enso", Ziel(ZielArt.WERT, it), Art.ABGELEITET, 0, "Handliste Agrarwerte (NOAA ENSO)", listenStand, 0L) }
        for (t in durchbrueche) {
            val id = "durchbruch:" + t.id
            sizeFor(id, Typ.DURCHBRUCH, t.de, t.en)
            t.etfs.forEach { kanten += Kante(id, Ziel(ZielArt.WERT, it), Art.ABGELEITET, 0, "Fonds zum Thema", listenStand, 0L) }
        }

        // File: factors and connections (names from the file take precedence over empty ones)
        for (g in e?.groessen.orEmpty()) {
            val typ = Typ.entries.firstOrNull { it.name == g.typ } ?: continue
            val stand = dayOf(g.stand).takeIf { it > 0 } ?: listenStand
            val ablauf = dayOf(g.ablauf)
            val alt = groessen[g.id]
            if (alt == null || alt.de.isBlank()) {
                groessen[g.id] = Groesse(g.id, typ, g.de.ifBlank { alt?.de.orEmpty() }, g.en.ifBlank { alt?.en.orEmpty() }, g.kd, g.ke, stand, ablauf)
            }
            for (gr in g.gruppen) {
                val gs = dayOf(gr.stand).takeIf { it > 0 } ?: stand
                for (z in dependencyTargets(gr)) kanten += Kante(g.id, z, kindOf(gr.art), gr.r, gr.beleg, gs, ablauf, if (z.art == ZielArt.BRANCHE) toSetOrNull(gr.im) else null, gr.ben)
            }
        }

        // Commodities: factor per commodity, industries and producer countries as derived connections
        val rohstoffStand = dayOf(r?.stand.orEmpty())
        val roh = LinkedHashMap<String, Rohstoff>()
        for (x in r?.rohstoffe.orEmpty()) {
            roh[x.id] = Rohstoff(x.id, x.de, x.en, x.u, x.l.map { Anteil(it.c, it.p) }.sortedByDescending { it.prozent }, x.k == 1, x.s == 1, x.kurs, x.q, x.qu, x.j, x.e == 1, quantitiesFrom(x))
            val id = "rohstoff:" + x.id
            sizeFor(id, Typ.ROHSTOFF, x.de, x.en, "", "", rohstoffStand)
            val quelle = r?.quelle.orEmpty()
            x.l.forEach { kanten += Kante(id, Ziel(ZielArt.LAND, it.c), Art.ABGELEITET, 0, quelle, rohstoffStand, 0L) }
            x.kurs?.let { kanten += Kante(id, Ziel(ZielArt.WERT, it), Art.ABGELEITET, 0, quelle, rohstoffStand, 0L) }
            // [0.76] Which securities a commodity hits is decided by the company's profile (Rohstoffprofil)
            kanten += Kante(id, Ziel(ZielArt.PROFIL, x.id), Art.ABGELEITET, 0, "Geschaeftsmodell des Unternehmens, " + quelle, rohstoffStand, 0L)
        }
        for ((branche, liste) in r?.branchen.orEmpty()) {
            for (id in liste) if (id in roh) kanten += Kante("rohstoff:$id", Ziel(ZielArt.BRANCHE, branche), Art.ABGELEITET, 0, "Verwendung der Branche, " + r?.quelle.orEmpty(), rohstoffStand, 0L)
        }
        val firmen = r?.firmen.orEmpty().entries.associate { (s, l) -> s.uppercase() to l.associate { it.r to FirmaMenge(it.m, it.j) } }
        val an = anlagen?.let { runCatching { json.decodeFromString(AnlagenD.serializer(), it) }.getOrNull() }
        val kapazitaeten = HashMap<String, Map<String, Anlage>>()
        for (f in an?.firmen.orEmpty()) {
            val je = f.r.filterKeys { it in roh }.mapValues { (_, a) -> Anlage(a.m, a.l.filter { it.m > 0.0 }.map { LandMenge(it.c, it.m) }, an?.jahr ?: 0, a.n, a.t) }.filterValues { it.menge > 0.0 }
            if (je.isNotEmpty()) for (s in f.s) kapazitaeten[s.uppercase()] = je
        }
        return Index(groessen, kanten, roh, r?.branchen.orEmpty(), rohstoffStand, r?.quelle.orEmpty(), r?.jahr ?: 0, listenStand, firmen, kapazitaeten)
    }

    private fun validated(k: Kante, heute: Long) = k.ablauf == 0L || k.ablauf >= heute

    private fun fitsTo(i: Index, k: Kante, w: Wertbild): Boolean = when (k.ziel.art) {
        ZielArt.WERT -> k.ziel.schluessel.equals(w.symbol, ignoreCase = true) || (w.kanon != null && k.ziel.schluessel.equals(w.kanon, ignoreCase = true))
        // Commodities hang on the company's profile; the industry connection of the commodities only serves the display
        ZielArt.BRANCHE -> !k.groesse.startsWith("rohstoff:") && w.branche != null && k.ziel.schluessel == w.branche &&
            (k.im == null || (w.land != null && w.land in k.im) || (w.sitz != null && w.sitz in k.im))
        ZielArt.PROFIL -> Rohstoffprofil.isAffected(i, w, k.ziel.schluessel)
        ZielArt.LAND -> false
    }

    // Connections that hit a security; expired ones drop out. Per factor the strongest (security before industry).
    fun referencesFor(i: Index, w: Wertbild, heute: Long): List<Verweis> {
        val je = LinkedHashMap<String, Verweis>()
        for (k in i.kanten) {
            if (!validated(k, heute) || !fitsTo(i, k, w)) continue
            val g = i.groessen[k.groesse] ?: continue
            val alt = je[k.groesse]
            if (alt == null || (k.ziel.art == ZielArt.WERT && alt.kante.ziel.art != ZielArt.WERT)) je[k.groesse] = Verweis(g, k)
        }
        return je.values.sortedWith(compareBy({ it.groesse.typ.ordinal }, { it.kante.art.ordinal }, { it.groesse.id }))
    }

    // [0.77] Sources that only say that the security is on a list, without naming the channel of the effect
    fun isListReference(beleg: String) = beleg.startsWith("Handliste") || beleg == "Fonds zum Thema" || beleg == "Branche des Themas"

    // [0.77] The connection of a factor to this security that names a channel (security before industry, measured type before derived);
    // null if there are only list sources
    fun pathEdge(i: Index, w: Wertbild, groesseId: String, heute: Long): Kante? =
        i.kanten.filter { it.groesse == groesseId && validated(it, heute) && fitsTo(i, it, w) && !isListReference(it.beleg) && it.beleg.isNotBlank() }
            .minWithOrNull(compareBy({ if (it.ziel.art == ZielArt.WERT) 0 else 1 }, { it.art.ordinal }))

    // [0.75] Factors that hit securities only via expired connections (einfluss.json without a new version): count
    // and latest expiry in days since 1970. The card names them as a gap instead of silently becoming shorter; nothing
    // is invented. null if none. nimm: only these connections count (scenarios: factors of the event,
    // notification: chokepoints and areas of tension with a named security).
    fun isExpired(i: Index, werte: List<Wertbild>, heute: Long, nimm: (Kante) -> Boolean = { true }): Pair<Int, Long>? {
        val gueltige = HashSet<String>()
        val alte = HashMap<String, Long>()
        for (k in i.kanten) {
            if (i.groessen[k.groesse]?.typ == Typ.ROHSTOFF || !nimm(k) || werte.none { fitsTo(i, k, it) }) continue
            if (validated(k, heute)) gueltige += k.groesse else alte[k.groesse] = maxOf(alte[k.groesse] ?: 0L, k.ablauf)
        }
        val nur = alte.filterKeys { it !in gueltige }
        return if (nur.isEmpty()) null else nur.size to nur.values.max()
    }

    // [0.75] Factors that have expired completely (expiry passed, without a new einfluss.json): count and latest expiry
    // (days since 1970), independent of the portfolio. The effect network hides them and says so. null if none.
    fun expiredDrivers(i: Index, heute: Long): Pair<Int, Long>? {
        val alte = i.groessen.values.filter { it.typ != Typ.ROHSTOFF && it.typ != Typ.LAND && it.ablauf != 0L && it.ablauf < heute }
        return if (alte.isEmpty()) null else alte.size to alte.maxOf { it.ablauf }
    }

    // All valid connections of a factor
    fun edgesFrom(i: Index, id: String, heute: Long): List<Kante> = i.kanten.filter { it.groesse == id && validated(it, heute) }

    // Countries, industries and securities that a factor hits
    fun countriesOf(i: Index, id: String, heute: Long): List<String> =
        edgesFrom(i, id, heute).filter { it.ziel.art == ZielArt.LAND }.map { it.ziel.schluessel }.distinct()

    fun sectorsOf(i: Index, id: String, heute: Long): List<String> =
        edgesFrom(i, id, heute).filter { it.ziel.art == ZielArt.BRANCHE }.map { it.ziel.schluessel }.distinct()

    fun valuesOf(i: Index, id: String, heute: Long): List<String> =
        edgesFrom(i, id, heute).filter { it.ziel.art == ZielArt.WERT }.map { it.ziel.schluessel }.distinct()

    // Which factors hit a security (reverse query without sorting by type)
    fun driversForStock(i: Index, w: Wertbild, heute: Long): List<Groesse> = referencesFor(i, w, heute).map { it.groesse }

    // Positions that a factor hits, with the strongest connection; by portfolio share descending
    fun affectsPortfolio(i: Index, id: String, bestand: List<Bestand>, heute: Long): List<Treffer> {
        val kanten = edgesFrom(i, id, heute)
        val aus = ArrayList<Treffer>()
        for (b in bestand) {
            val treffer = kanten.filter { fitsTo(i, it, b.wert) }
            if (treffer.isEmpty()) continue
            val k = treffer.firstOrNull { it.ziel.art == ZielArt.WERT } ?: treffer.minWith(compareBy({ it.art.ordinal }, { it.stand }))
            aus += Treffer(b, k)
        }
        return aus.sortedByDescending { it.bestand.gewicht }
    }

    // Commodities that an industry needs, in file order
    fun commoditiesForSector(i: Index, branche: String): List<Rohstoff> =
        i.branchenRohstoffe[branche].orEmpty().mapNotNull { i.rohstoffe[it] }

    // [0.76] Commodities that a company needs (profile instead of industry); sec: data from filings, if loaded.
    // [0.77] Only inputs: own products and mere mentions are not a need.
    fun commoditiesForStock(i: Index, w: Wertbild, sec: Rohstoffprofil.SecAngaben? = null): List<Rohstoff> =
        Rohstoffprofil.forItem(i, w, sec).treffer.filter { it.einsatz }.mapNotNull { i.rohstoffe[it.id] }

    // Factor of a commodity by its ticker on the futures market (HG=F -> copper)
    fun commodityForPrice(i: Index, symbol: String): Rohstoff? = i.rohstoffe.values.firstOrNull { it.kurs.equals(symbol, ignoreCase = true) }

    // Commodity dependence of an industry, 0 to 100: 100 minus 12.5 per commodity of the industry whose three largest producer countries
    // together account for at least 80 % of world production (derived from USGS, not measured). null if no
    // commodities are recorded for the industry.
    const val HOHE_KONZENTRATION = 80
    fun sectorCommodityLink(i: Index, branche: String?): Double? {
        if (branche == null) return null
        return averageLink(commoditiesForSector(i, branche))
    }

    // [0.76] The same calculation for the company's commodities (Rohstoffprofil)
    fun sectorCommodityLink(i: Index, w: Wertbild, sec: Rohstoffprofil.SecAngaben? = null): Double? = averageLink(commoditiesForStock(i, w, sec))

    private fun averageLink(liste: List<Rohstoff>): Double? {
        if (liste.isEmpty()) return null
        return (100.0 - 12.5 * liste.count { (it.konzentration ?: 0) >= HOHE_KONZENTRATION }).coerceAtLeast(0.0)
    }

    // How old is the data: months since its date; from 18 grey, from 30 no longer shown
    fun ageMonthsSince(stand: Long, heute: Long): Int = if (stand <= 0L) 0 else ((heute - stand) / 30L).toInt().coerceAtLeast(0)

    const val GRAU_AB_MONATE = 18
    const val AUSBLENDEN_AB_MONATE = 30
}
