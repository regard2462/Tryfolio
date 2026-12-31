package app.tryfolio.engine

import app.tryfolio.engine.LaenderPolitik.Text
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// [Exchange and institutions 0.81] Exchange system and independence per country, bundled in assets/globus/boersen.json
// (key ISO alpha-3, tools/politik/institutionen.py). Fields per country:
//   k market class d|e|f|s|x (MSCI), kf market class FTSE Russell d Developed|a Advanced Emerging|s Secondary Emerging|f Frontier,
//   b exchange system {n, o operator, z trading hours, tz time zone of the capital (UTC+x), a settlement in days, s supervision,
//   si independence of the supervision u|t|g, ls short selling, az access for foreigners o|b|k, at text on it, rg 1 for a regional
//   exchange of several countries, q source per field as key of the source list},
//   m market {c market capitalisation to GDP in percent, cj year, f number of listed companies, fj year (World Bank)}, x 1 without an own exchange,
//   u V-Dem {rl rule of law, ko political corruption (high = corrupt), ld liberal democracy, fe freedom of expression, j year},
//   c central bank independence CBIE {i index from 0 to 1, j year, t six sub-values}.
object LaenderBoersen {
    const val DATEI = "globus/boersen.json"

    class Boerse(
        val name: String, val betreiber: String?, val zeiten: String?, val abwicklung: Int?, val aufsicht: String?,
        // u independent, t formally independent with government influence, g part of the government
        val aufsichtStufe: Char?, val leerverkauf: Text?,
        // o open, b with restrictions, k capital controls
        val zugang: Char?, val zugangText: Text?,
        // Time zone of the capital (e.g. "UTC+1"), regional exchange of several countries, source keys of the fields
        val zeitzone: String? = null, val regional: Boolean = false, val quellen: Set<String> = emptySet(),
    )

    // Market capitalisation to GDP (percent) and number of listed companies with the World Bank year
    class Markt(val boersenwert: Double?, val boersenwertJahr: Int, val firmen: Int?, val firmenJahr: Int)

    class Vdem(val rechtsstaat: Double?, val korruption: Double?, val demokratie: Double?, val meinung: Double?, val jahr: Int)

    class Zentralbank(val index: Double, val jahr: Int, val teile: List<Double?>)

    class Land(
        val klasse: Char?, val boerse: Boerse?, val vdem: Vdem?, val zentralbank: Zentralbank?,
        // FTSE Russell: d Developed, a Advanced Emerging, s Secondary Emerging, f Frontier
        val klasseFtse: Char? = null, val markt: Markt? = null, val ohneBoerse: Boolean = false,
    )

    class Quelle(val name: String, val url: String?, val schluessel: String? = null)

    class Datei(
        val stand: String, val klassenStand: String, val quellen: List<Quelle>, val laender: Map<String, Land>,
        val ftseStand: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonElement?.localizedText(): Text? = when (this) {
        is JsonPrimitive -> contentOrNull?.takeIf { it.isNotBlank() }?.let { Text(it, it) }
        is JsonObject -> {
            val d = (this["de"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val e = (this["en"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (d.isBlank() && e.isBlank()) null else Text(d.ifBlank { e }, e.ifBlank { d })
        }
        else -> null
    }

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonElement?.numberFrom(): Double? = (this as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }

    // Values outside 0 to 1 are not scale values and are dropped
    private fun JsonElement?.scaleFor(): Double? = numberFrom()?.takeIf { it in 0.0..1.0 }

    private fun addressFrom(s: String?): String? = s?.takeIf { it.startsWith("https://") && it.length > 12 && !it.contains(' ') }

    private fun levelOf(e: JsonElement?, erlaubt: String): Char? = e.str()?.firstOrNull()?.takeIf { it in erlaubt }

    fun readFrom(text: String): Datei? = runCatching {
        val w = json.parseToJsonElement(text).jsonObject
        val aus = LinkedHashMap<String, Land>()
        for ((a3, v) in (w["l"] as? JsonObject).orEmpty()) {
            val o = v as? JsonObject ?: continue
            if (a3.length != 3) continue
            val b = (o["b"] as? JsonObject)?.let { bo ->
                val n = bo["n"].str() ?: return@let null
                Boerse(
                    n, bo["o"].str(), bo["z"].str(), (bo["a"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..5 }, bo["s"].str(),
                    levelOf(bo["si"], "utg"), bo["ls"].localizedText(), levelOf(bo["az"], "obk"), bo["at"].localizedText(),
                    bo["tz"].str()?.takeIf { it.startsWith("UTC") && it.length <= 9 },
                    (bo["rg"] as? JsonPrimitive)?.intOrNull == 1,
                    (bo["q"] as? JsonObject).orEmpty().values.mapNotNull { it.str() }.toSet(),
                )
            }
            val u = (o["u"] as? JsonObject)?.let { uo ->
                val x = Vdem(uo["rl"].scaleFor(), uo["ko"].scaleFor(), uo["ld"].scaleFor(), uo["fe"].scaleFor(), (uo["j"] as? JsonPrimitive)?.intOrNull ?: 0)
                if (x.rechtsstaat == null && x.korruption == null && x.demokratie == null && x.meinung == null) null else x
            }
            val c = (o["c"] as? JsonObject)?.let { co ->
                val i = co["i"].scaleFor() ?: return@let null
                Zentralbank(i, (co["j"] as? JsonPrimitive)?.intOrNull ?: 0, (co["t"] as? JsonArray).orEmpty().map { it.scaleFor() })
            }
            val mo = o["m"] as? JsonObject
            val markt = mo?.let {
                val m = Markt(
                    it["c"].numberFrom()?.takeIf { w -> w >= 0.0 }, (it["cj"] as? JsonPrimitive)?.intOrNull ?: 0,
                    (it["f"] as? JsonPrimitive)?.intOrNull?.takeIf { n -> n >= 0 }, (it["fj"] as? JsonPrimitive)?.intOrNull ?: 0,
                )
                if (m.boersenwert == null && m.firmen == null) null else m
            }
            val ohne = (o["x"] as? JsonPrimitive)?.intOrNull == 1
            val land = Land(levelOf(o["k"], "defsx"), b, u, c, levelOf(o["kf"], "dasf"), markt, ohne)
            if (land.klasse != null || land.klasseFtse != null || b != null || u != null || c != null || markt != null || ohne) aus[a3] = land
        }
        val quellen = (w["q"] as? JsonArray).orEmpty().mapNotNull { q ->
            val qo = q as? JsonObject ?: return@mapNotNull null
            Quelle(qo["n"].str() ?: return@mapNotNull null, addressFrom(qo["u"].str()), qo["k"].str())
        }
        if (aus.isEmpty()) null else Datei(w["stand"].str().orEmpty(), w["ks"].str().orEmpty(), quellen, aus, w["fs"].str().orEmpty())
    }.getOrNull()

    fun forItem(d: Datei, a3: String): Land? = d.laender[a3]

    // Sources that document a country: fields of the exchange, World Bank, market classes, V-Dem, central bank index, list without an exchange
    fun sourcesFor(d: Datei, l: Land): List<Quelle> {
        val k = LinkedHashSet<String>()
        l.boerse?.let { k += it.quellen }
        if (l.markt != null) k += "wb"
        if (l.klasse != null) k += "msci"
        if (l.klasseFtse != null) k += "ftse"
        if (l.vdem != null) k += "vdem"
        if (l.zentralbank != null) k += "cbie"
        if (l.ohneBoerse) k += "wp"
        return k.mapNotNull { s -> d.quellen.firstOrNull { it.schluessel == s } }
    }

    enum class Stufe { HOCH, MITTEL, NIEDRIG }

    // Classification of a scale value from 0 to 1 (high from 0.7, medium from 0.4)
    fun levelOf(wert: Double): Stufe = if (wert >= 0.7) Stufe.HOCH else if (wert >= 0.4) Stufe.MITTEL else Stufe.NIEDRIG

    // Central bank index: somewhat stricter, because the index is around 0.5 on average (high from 0.6)
    fun centralBankLevel(wert: Double): Stufe = if (wert >= 0.6) Stufe.HOCH else if (wert >= 0.4) Stufe.MITTEL else Stufe.NIEDRIG

    // Freedom from corruption: counterpart of political corruption (V-Dem: high = corrupt)
    fun corruptionFreeScore(v: Vdem): Double? = v.korruption?.let { 1.0 - it }

    // Median of a scale across all countries of the file (mark "Weltmitte"); null without values
    fun median(d: Datei, wahl: (Land) -> Double?): Double? {
        val w = d.laender.values.mapNotNull(wahl).sorted()
        if (w.isEmpty()) return null
        return if (w.size % 2 == 1) w[w.size / 2] else (w[w.size / 2 - 1] + w[w.size / 2]) / 2.0
    }

    // Core line: market class, supervision with level, rule of law, central bank. t delivers texts by key and values.
    fun coreOf(l: Land, t: (String, List<String>) -> String): List<String> {
        val teile = ArrayList<String>()
        if (l.ohneBoerse) teile += t("kern.ohneBoerse", emptyList())
        l.klasse?.let { teile += t("klasse.$it", emptyList()) }
        val b = l.boerse
        val aufsicht = b?.aufsicht
        if (b != null && aufsicht != null) teile += t("kern.aufsicht." + (b.aufsichtStufe ?: 'x'), listOf(aufsicht))
        l.vdem?.rechtsstaat?.let { teile += t("kern.rechtsstaat." + levelOf(it).name.lowercase(), emptyList()) }
        l.zentralbank?.let { teile += t("kern.zentralbank." + centralBankLevel(it.index).name.lowercase(), emptyList()) }
        return teile
    }
}

// [Government and agenda 0.81] Governing parties and party positions per country, bundled in assets/globus/parteien.json.
// Fields per country: r governing parties from the Wikipedia list [{n display name, m name or names of the party in politik.json}], p positions [{n name as in
// politik.json (m: name or list of names), y year of the survey, q c24 | cla | pg | gps, lr left-right, ec economy (0 state to 10 market), sv taxes
// (0 expand public services to 10 cut taxes), dr regulation (0 against to 10 for deregulation), rd redistribution
// (0 in favour to 10 against), pt trade (0 free trade to 10 protection), eu EU (1 against to 7 in favour)}]. File field rs: state
// of the Wikipedia list, ra: day of the fetch. Per country s = "ein" for a one-party system.
object LaenderParteien {
    const val DATEI = "globus/parteien.json"

    // parteien: names of the parties in politik.json (seat distribution) that the list entry points to; empty without a mapping
    class Regierung(val name: String, val parteien: List<String>)

    class Position(
        val name: String, val jahr: Int, val quelle: String, val links: Double?, val wirtschaft: Double?, val steuern: Double?,
        val regulierung: Double?, val umverteilung: Double?, val handel: Double?, val eu: Double?,
    )

    // einpartei: one-party system according to the column "Parteiensystem" of the list (field s = "ein")
    class Land(val regierung: List<Regierung>, val positionen: List<Position>, val einpartei: Boolean = false)

    class Quelle(val name: String, val url: String?)

    // regierungStand: page state of the Wikipedia list, abruf: day of the fetch
    class Datei(val stand: String, val regierungStand: String, val abruf: String, val quellen: List<Quelle>, val laender: Map<String, Land>)

    // [0.90] Countries in which no party or party group governs alone: since 2022 Yemen has had the Presidential Council (eight men from
    // several camps) and a second power of the Houthis in Sanaa. The list named the General People's Congress, and the section showed
    // its survey of 2019 with it ("Wirtschaft Mitte-rechts"); both are wrong or incomplete for today's government.
    val OHNE_PARTEIREGIERUNG: Set<String> = setOf("YEM", "SDN")

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    // Scales from 0 to 10 (that of the EU from 1 to 7); everything else is dropped
    private fun JsonElement?.valueFor(): Double? = (this as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it in 0.0..10.0 }

    private fun addressFrom(s: String?): String? = s?.takeIf { it.startsWith("https://") && it.length > 12 && !it.contains(' ') }

    fun readFrom(text: String): Datei? = runCatching {
        val w = json.parseToJsonElement(text).jsonObject
        val aus = LinkedHashMap<String, Land>()
        for ((a3, v) in (w["l"] as? JsonObject).orEmpty()) {
            val o = v as? JsonObject ?: continue
            if (a3.length != 3) continue
            if (a3 in OHNE_PARTEIREGIERUNG) continue
            val reg = (o["r"] as? JsonArray).orEmpty().mapNotNull { r ->
                val ro = r as? JsonObject ?: return@mapNotNull null
                val m = ro["m"]
                val namen = if (m is JsonArray) m.mapNotNull { it.str() } else listOfNotNull(m.str())
                Regierung(ro["n"].str() ?: return@mapNotNull null, namen)
            }
            val pos = (o["p"] as? JsonArray).orEmpty().mapNotNull { p ->
                val po = p as? JsonObject ?: return@mapNotNull null
                val n = po["n"].str() ?: return@mapNotNull null
                val q = po["q"].str() ?: return@mapNotNull null
                val x = Position(
                    n, (po["y"] as? JsonPrimitive)?.intOrNull ?: 0, q, po["lr"].valueFor(), po["ec"].valueFor(), po["sv"].valueFor(), po["dr"].valueFor(),
                    po["rd"].valueFor(), po["pt"].valueFor(), po["eu"].valueFor(),
                )
                // A position without a single value says nothing
                if (listOf(x.links, x.wirtschaft, x.steuern, x.regulierung, x.umverteilung, x.handel, x.eu).all { it == null }) null else x
            }
            val ein = o["s"].str() == "ein"
            if (reg.isNotEmpty() || pos.isNotEmpty()) aus[a3] = Land(reg, pos, ein)
        }
        val quellen = (w["q"] as? JsonArray).orEmpty().mapNotNull { q ->
            val qo = q as? JsonObject ?: return@mapNotNull null
            Quelle(qo["n"].str() ?: return@mapNotNull null, addressFrom(qo["u"].str()))
        }
        if (aus.isEmpty()) null else Datei(w["stand"].str().orEmpty(), w["rs"].str().orEmpty(), w["ra"].str().orEmpty(), quellen, aus)
    }.getOrNull()

    fun forItem(d: Datei, a3: String): Land? = d.laender[a3]

    // Position of the governing party: the first party in politik.json that the entry points to and that has a position
    fun position(l: Land, r: Regierung): Position? = r.parteien.firstNotNullOfOrNull { m -> l.positionen.firstOrNull { it.name == m } }

    // Economic position of the party from 0 (state) to 10 (market) in five levels: links, mitteLinks, mitte, mitteRechts, rechts
    fun situationOf(wirtschaft: Double): String = when {
        wirtschaft < 3.0 -> "links"
        wirtschaft < 4.5 -> "mitteLinks"
        wirtschaft <= 5.5 -> "mitte"
        wirtschaft <= 7.0 -> "mitteRechts"
        else -> "rechts"
    }

    // Keys of the agenda rows of a party, only where the source shows a clear direction (below 3.5 or above 6.5)
    fun statementsOf(p: Position): List<String> {
        val aus = ArrayList<String>()
        p.steuern?.let { if (it >= 6.5) aus += "steuernSenken" else if (it <= 3.5) aus += "staatAusbauen" }
        p.regulierung?.let { if (it >= 6.5) aus += "deregulieren" else if (it <= 3.5) aus += "regulieren" }
        p.umverteilung?.let { if (it >= 6.5) aus += "umverteilungGegen" else if (it <= 3.5) aus += "umverteilungFuer" }
        p.handel?.let { if (it >= 6.5) aus += "schutz" else if (it <= 3.5) aus += "freihandel" }
        p.eu?.let { if (it >= 5.5) aus += "euPro" else if (it <= 3.0) aus += "euKontra" }
        return aus
    }

    // Parliament with governing parties set: the seat distribution shows the government solid, the opposition paler
    fun markCountry(l: LaenderPolitik.Land, pl: Land?): LaenderPolitik.Land {
        val p = l.parlament ?: return l
        val namen = pl?.regierung?.flatMap { it.parteien }?.toHashSet().orEmpty()
        val regierungen = pl?.regierung?.map { it.name }.orEmpty()
        if (namen.isEmpty() && regierungen.isEmpty()) return l
        // Even without an own mapping: same name, same abbreviation or the government name is contained in the party name
        val neu = p.parteien.map { x ->
            val gleich = x.regierung || x.name.de in namen || x.name.en in namen || regierungen.any { NamenDe.isInGovernment(x.name.en, it) }
            LaenderPolitik.Partei(x.name, x.sitze, gleich)
        }
        if (neu.none { it.regierung }) return l
        val parlament = LaenderPolitik.Parlament(p.name, p.kammern, p.parteiKammer, neu, p.parteiStand)
        return LaenderPolitik.Land(l.form, l.oberhaupt, l.chef, parlament, l.gericht, l.wahl, l.behoerden)
    }
}
