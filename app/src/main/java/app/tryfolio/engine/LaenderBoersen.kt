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

// [Boerse und Institutionen 0.81] Boersensystem und Unabhaengigkeit je Land, gebuendelt in assets/globus/boersen.json
// (Schluessel ISO alpha-3, tools/politik/institutionen.py). Felder je Land:
//   k Marktklasse d|e|f|s|x (MSCI), kf Marktklasse FTSE Russell d Developed|a Advanced Emerging|s Secondary Emerging|f Frontier,
//   b Boersensystem {n, o Betreiber, z Handelszeiten, tz Zeitzone der Hauptstadt (UTC+x), a Abwicklung in Tagen, s Aufsicht,
//   si Unabhaengigkeit der Aufsicht u|t|g, ls Leerverkauf, az Zugang fuer Auslaender o|b|k, at Text dazu, rg 1 bei regionaler
//   Boerse mehrerer Laender, q Quelle je Feld als Schluessel der Quellenliste},
//   m Markt {c Boersenwert zum BIP in Prozent, cj Jahr, f Zahl gelisteter Firmen, fj Jahr (Weltbank)}, x 1 ohne eigene Boerse,
//   u V-Dem {rl Rechtsstaat, ko politische Korruption (hoch = korrupt), ld liberale Demokratie, fe Meinungsfreiheit, j Jahr},
//   c Zentralbankunabhaengigkeit CBIE {i Index von 0 bis 1, j Jahr, t sechs Teilwerte}.
object LaenderBoersen {
    const val DATEI = "globus/boersen.json"

    class Boerse(
        val name: String, val betreiber: String?, val zeiten: String?, val abwicklung: Int?, val aufsicht: String?,
        // u unabhaengig, t formal unabhaengig mit Regierungseinfluss, g Teil der Regierung
        val aufsichtStufe: Char?, val leerverkauf: Text?,
        // o offen, b mit Beschraenkungen, k Kapitalverkehrskontrollen
        val zugang: Char?, val zugangText: Text?,
        // Zeitzone der Hauptstadt (z. B. "UTC+1"), regionale Boerse mehrerer Laender, Quellenschluessel der Felder
        val zeitzone: String? = null, val regional: Boolean = false, val quellen: Set<String> = emptySet(),
    )

    // Boersenwert zum BIP (Prozent) und Zahl gelisteter Firmen mit Jahr der Weltbank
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

    private fun JsonElement?.txt(): Text? = when (this) {
        is JsonPrimitive -> contentOrNull?.takeIf { it.isNotBlank() }?.let { Text(it, it) }
        is JsonObject -> {
            val d = (this["de"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val e = (this["en"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (d.isBlank() && e.isBlank()) null else Text(d.ifBlank { e }, e.ifBlank { d })
        }
        else -> null
    }

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonElement?.zahl(): Double? = (this as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }

    // Werte ausserhalb von 0 bis 1 sind keine Skalenwerte und entfallen
    private fun JsonElement?.skala(): Double? = zahl()?.takeIf { it in 0.0..1.0 }

    private fun adresse(s: String?): String? = s?.takeIf { it.startsWith("https://") && it.length > 12 && !it.contains(' ') }

    private fun stufe(e: JsonElement?, erlaubt: String): Char? = e.str()?.firstOrNull()?.takeIf { it in erlaubt }

    fun lesen(text: String): Datei? = runCatching {
        val w = json.parseToJsonElement(text).jsonObject
        val aus = LinkedHashMap<String, Land>()
        for ((a3, v) in (w["l"] as? JsonObject).orEmpty()) {
            val o = v as? JsonObject ?: continue
            if (a3.length != 3) continue
            val b = (o["b"] as? JsonObject)?.let { bo ->
                val n = bo["n"].str() ?: return@let null
                Boerse(
                    n, bo["o"].str(), bo["z"].str(), (bo["a"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..5 }, bo["s"].str(),
                    stufe(bo["si"], "utg"), bo["ls"].txt(), stufe(bo["az"], "obk"), bo["at"].txt(),
                    bo["tz"].str()?.takeIf { it.startsWith("UTC") && it.length <= 9 },
                    (bo["rg"] as? JsonPrimitive)?.intOrNull == 1,
                    (bo["q"] as? JsonObject).orEmpty().values.mapNotNull { it.str() }.toSet(),
                )
            }
            val u = (o["u"] as? JsonObject)?.let { uo ->
                val x = Vdem(uo["rl"].skala(), uo["ko"].skala(), uo["ld"].skala(), uo["fe"].skala(), (uo["j"] as? JsonPrimitive)?.intOrNull ?: 0)
                if (x.rechtsstaat == null && x.korruption == null && x.demokratie == null && x.meinung == null) null else x
            }
            val c = (o["c"] as? JsonObject)?.let { co ->
                val i = co["i"].skala() ?: return@let null
                Zentralbank(i, (co["j"] as? JsonPrimitive)?.intOrNull ?: 0, (co["t"] as? JsonArray).orEmpty().map { it.skala() })
            }
            val mo = o["m"] as? JsonObject
            val markt = mo?.let {
                val m = Markt(
                    it["c"].zahl()?.takeIf { w -> w >= 0.0 }, (it["cj"] as? JsonPrimitive)?.intOrNull ?: 0,
                    (it["f"] as? JsonPrimitive)?.intOrNull?.takeIf { n -> n >= 0 }, (it["fj"] as? JsonPrimitive)?.intOrNull ?: 0,
                )
                if (m.boersenwert == null && m.firmen == null) null else m
            }
            val ohne = (o["x"] as? JsonPrimitive)?.intOrNull == 1
            val land = Land(stufe(o["k"], "defsx"), b, u, c, stufe(o["kf"], "dasf"), markt, ohne)
            if (land.klasse != null || land.klasseFtse != null || b != null || u != null || c != null || markt != null || ohne) aus[a3] = land
        }
        val quellen = (w["q"] as? JsonArray).orEmpty().mapNotNull { q ->
            val qo = q as? JsonObject ?: return@mapNotNull null
            Quelle(qo["n"].str() ?: return@mapNotNull null, adresse(qo["u"].str()), qo["k"].str())
        }
        if (aus.isEmpty()) null else Datei(w["stand"].str().orEmpty(), w["ks"].str().orEmpty(), quellen, aus, w["fs"].str().orEmpty())
    }.getOrNull()

    fun fuer(d: Datei, a3: String): Land? = d.laender[a3]

    // Quellen, die ein Land belegen: Felder der Boerse, Weltbank, Marktklassen, V-Dem, Zentralbankindex, Liste ohne Boerse
    fun quellenVon(d: Datei, l: Land): List<Quelle> {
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

    // Einordnung eines Skalenwerts von 0 bis 1 (hoch ab 0,7, mittel ab 0,4)
    fun stufe(wert: Double): Stufe = if (wert >= 0.7) Stufe.HOCH else if (wert >= 0.4) Stufe.MITTEL else Stufe.NIEDRIG

    // Zentralbankindex: etwas strenger, weil der Index im Mittel um 0,5 liegt (hoch ab 0,6)
    fun stufeZentralbank(wert: Double): Stufe = if (wert >= 0.6) Stufe.HOCH else if (wert >= 0.4) Stufe.MITTEL else Stufe.NIEDRIG

    // Freiheit von Korruption: Gegenstueck der politischen Korruption (V-Dem: hoch = korrupt)
    fun korruptionsfrei(v: Vdem): Double? = v.korruption?.let { 1.0 - it }

    // Median einer Skala ueber alle Laender der Datei (Marke "Weltmitte"); null ohne Werte
    fun median(d: Datei, wahl: (Land) -> Double?): Double? {
        val w = d.laender.values.mapNotNull(wahl).sorted()
        if (w.isEmpty()) return null
        return if (w.size % 2 == 1) w[w.size / 2] else (w[w.size / 2 - 1] + w[w.size / 2]) / 2.0
    }

    // Kernzeile: Marktklasse, Aufsicht mit Stufe, Rechtsstaat, Zentralbank. t liefert Texte nach Schluessel und Werten.
    fun kern(l: Land, t: (String, List<String>) -> String): List<String> {
        val teile = ArrayList<String>()
        if (l.ohneBoerse) teile += t("kern.ohneBoerse", emptyList())
        l.klasse?.let { teile += t("klasse.$it", emptyList()) }
        val b = l.boerse
        val aufsicht = b?.aufsicht
        if (b != null && aufsicht != null) teile += t("kern.aufsicht." + (b.aufsichtStufe ?: 'x'), listOf(aufsicht))
        l.vdem?.rechtsstaat?.let { teile += t("kern.rechtsstaat." + stufe(it).name.lowercase(), emptyList()) }
        l.zentralbank?.let { teile += t("kern.zentralbank." + stufeZentralbank(it.index).name.lowercase(), emptyList()) }
        return teile
    }
}

// [Regierung und Agenda 0.81] Regierungsparteien und Parteipositionen je Land, gebuendelt in assets/globus/parteien.json.
// Felder je Land: r Regierungsparteien aus der Wikipedia-Liste [{n Anzeigename, m Name oder Namen der Partei in politik.json}], p Positionen [{n Name wie in
// politik.json (m: Name oder Liste von Namen), y Jahr der Erhebung, q c24 | cla | pg | gps, lr links-rechts, ec Wirtschaft (0 Staat bis 10 Markt), sv Steuern
// (0 Staatsleistungen ausbauen bis 10 Steuern senken), dr Regulierung (0 gegen bis 10 fuer Deregulierung), rd Umverteilung
// (0 dafuer bis 10 dagegen), pt Handel (0 Freihandel bis 10 Schutz), eu EU (1 dagegen bis 7 dafuer)}]. Datei-Feld rs: Stand
// der Wikipedia-Liste, ra: Tag des Abrufs. Je Land s = "ein" bei Einparteiensystem.
object LaenderParteien {
    const val DATEI = "globus/parteien.json"

    // parteien: Namen der Parteien in politik.json (Sitzverteilung), auf die der Eintrag der Liste zeigt; leer ohne Zuordnung
    class Regierung(val name: String, val parteien: List<String>)

    class Position(
        val name: String, val jahr: Int, val quelle: String, val links: Double?, val wirtschaft: Double?, val steuern: Double?,
        val regulierung: Double?, val umverteilung: Double?, val handel: Double?, val eu: Double?,
    )

    // einpartei: Einparteiensystem laut Spalte "Parteiensystem" der Liste (Feld s = "ein")
    class Land(val regierung: List<Regierung>, val positionen: List<Position>, val einpartei: Boolean = false)

    class Quelle(val name: String, val url: String?)

    // regierungStand: Seitenstand der Wikipedia-Liste, abruf: Tag des Abrufs
    class Datei(val stand: String, val regierungStand: String, val abruf: String, val quellen: List<Quelle>, val laender: Map<String, Land>)

    // [0.90] Laender, in denen keine Partei oder Parteiengruppe allein regiert: Jemen hat seit 2022 den Praesidialrat (acht Maenner aus
    // mehreren Lagern) und eine zweite Macht der Huthi in Sanaa. Die Liste nannte den Allgemeinen Volkskongress, der Abschnitt zeigte
    // dazu dessen Erhebung von 2019 ("Wirtschaft Mitte-rechts"); beides ist fuer die heutige Regierung falsch oder unvollstaendig.
    val OHNE_PARTEIREGIERUNG: Set<String> = setOf("YEM", "SDN")

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    // Skalen von 0 bis 10 (die der EU von 1 bis 7); alles Andere entfaellt
    private fun JsonElement?.wert(): Double? = (this as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it in 0.0..10.0 }

    private fun adresse(s: String?): String? = s?.takeIf { it.startsWith("https://") && it.length > 12 && !it.contains(' ') }

    fun lesen(text: String): Datei? = runCatching {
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
                    n, (po["y"] as? JsonPrimitive)?.intOrNull ?: 0, q, po["lr"].wert(), po["ec"].wert(), po["sv"].wert(), po["dr"].wert(),
                    po["rd"].wert(), po["pt"].wert(), po["eu"].wert(),
                )
                // Eine Position ohne einen einzigen Wert sagt nichts
                if (listOf(x.links, x.wirtschaft, x.steuern, x.regulierung, x.umverteilung, x.handel, x.eu).all { it == null }) null else x
            }
            val ein = o["s"].str() == "ein"
            if (reg.isNotEmpty() || pos.isNotEmpty()) aus[a3] = Land(reg, pos, ein)
        }
        val quellen = (w["q"] as? JsonArray).orEmpty().mapNotNull { q ->
            val qo = q as? JsonObject ?: return@mapNotNull null
            Quelle(qo["n"].str() ?: return@mapNotNull null, adresse(qo["u"].str()))
        }
        if (aus.isEmpty()) null else Datei(w["stand"].str().orEmpty(), w["rs"].str().orEmpty(), w["ra"].str().orEmpty(), quellen, aus)
    }.getOrNull()

    fun fuer(d: Datei, a3: String): Land? = d.laender[a3]

    // Position der Regierungspartei: die erste Partei in politik.json, auf die der Eintrag zeigt und die eine Position hat
    fun position(l: Land, r: Regierung): Position? = r.parteien.firstNotNullOfOrNull { m -> l.positionen.firstOrNull { it.name == m } }

    // Wirtschaftslage der Partei von 0 (Staat) bis 10 (Markt) in fuenf Stufen: links, mitteLinks, mitte, mitteRechts, rechts
    fun lage(wirtschaft: Double): String = when {
        wirtschaft < 3.0 -> "links"
        wirtschaft < 4.5 -> "mitteLinks"
        wirtschaft <= 5.5 -> "mitte"
        wirtschaft <= 7.0 -> "mitteRechts"
        else -> "rechts"
    }

    // Schluessel der Agenda-Zeilen einer Partei, nur wo die Quelle eine klare Richtung zeigt (unter 3,5 oder ueber 6,5)
    fun aussagen(p: Position): List<String> {
        val aus = ArrayList<String>()
        p.steuern?.let { if (it >= 6.5) aus += "steuernSenken" else if (it <= 3.5) aus += "staatAusbauen" }
        p.regulierung?.let { if (it >= 6.5) aus += "deregulieren" else if (it <= 3.5) aus += "regulieren" }
        p.umverteilung?.let { if (it >= 6.5) aus += "umverteilungGegen" else if (it <= 3.5) aus += "umverteilungFuer" }
        p.handel?.let { if (it >= 6.5) aus += "schutz" else if (it <= 3.5) aus += "freihandel" }
        p.eu?.let { if (it >= 5.5) aus += "euPro" else if (it <= 3.0) aus += "euKontra" }
        return aus
    }

    // Parlament mit gesetzten Regierungsparteien: die Sitzverteilung zeigt Regierung voll, Opposition blasser
    fun markieren(l: LaenderPolitik.Land, pl: Land?): LaenderPolitik.Land {
        val p = l.parlament ?: return l
        val namen = pl?.regierung?.flatMap { it.parteien }?.toHashSet().orEmpty()
        val regierungen = pl?.regierung?.map { it.name }.orEmpty()
        if (namen.isEmpty() && regierungen.isEmpty()) return l
        // Auch ohne eigene Zuordnung: gleicher Name, gleiches Kuerzel oder der Regierungsname steckt im Parteinamen
        val neu = p.parteien.map { x ->
            val gleich = x.regierung || x.name.de in namen || x.name.en in namen || regierungen.any { NamenDe.regiert(x.name.en, it) }
            LaenderPolitik.Partei(x.name, x.sitze, gleich)
        }
        if (neu.none { it.regierung }) return l
        val parlament = LaenderPolitik.Parlament(p.name, p.kammern, p.parteiKammer, neu, p.parteiStand)
        return LaenderPolitik.Land(l.form, l.oberhaupt, l.chef, parlament, l.gericht, l.wahl, l.behoerden)
    }
}
