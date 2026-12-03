package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// [Politik je Land 0.80] Politisches System und Behoerden je Land, gebuendelt in assets/globus/politik.json (Schluessel ISO
// alpha-3), erzeugt von tools/politik/bauen.py aus CIA World Factbook (gemeinfrei) und den Mitgliederlisten von BIS, NGFS, IOSCO,
// ISO 10383, UN Statistics Division, IOTA und CIAT (tools/politik/behoerden.py), Wikidata (CC0) nur falls abgerufen. Texte stehen als einfacher Text (gleich in beiden
// Sprachen) oder als {"de":..,"en":..}. Felder je Land:
//   f Staatsform, o und r Staatsoberhaupt und Regierungschef {a Amt, n Name, s seit},
//   p Parlament {n Name, k [{n, s Sitze, t u|o}], pk Kammer der Sitzverteilung, m [{n, s, r 1 = Regierungspartei}]},
//   g oberstes Gericht, w naechste Wahl {n, d}, b Behoerden [{k Art, n, x Landessprache, c Kuerzel, u Webseite, l Leitung, i 1|0}].
object LaenderPolitik {
    const val DATEI = "globus/politik.json"

    class Text(val de: String, val en: String) {
        fun je(deutsch: Boolean): String = if (deutsch) de.ifBlank { en } else en.ifBlank { de }
    }

    class Amt(val amt: Text?, val name: Text?, val seit: String?)

    enum class KammerArt { UNTER, OBER, OHNE }

    class Kammer(val name: Text, val sitze: Int, val art: KammerArt)

    class Partei(val name: Text, val sitze: Int, val regierung: Boolean)

    // parteiStand: Tag der Wahl, zu der die Sitzverteilung gehoert, null = unbekannt
    class Parlament(val name: Text?, val kammern: List<Kammer>, val parteiKammer: Text?, val parteien: List<Partei>, val parteiStand: String?)

    // vorbei: der Termin liegt vor heute ("Letzte Wahl"); vorher: Tag der gerade vergangenen Wahl, wenn tag schon der naechste ist
    class Wahl(val name: Text, val tag: String, val vorbei: Boolean = false, val vorher: String? = null)

    enum class Art(val kuerzel: String) {
        ZENTRALBANK("zb"), FINANZMINISTERIUM("fm"), WIRTSCHAFTSMINISTERIUM("wm"), FINANZAUFSICHT("fa"), WERTPAPIERAUFSICHT("wa"),
        BOERSE("bo"), WETTBEWERB("wb"), STEUER("st"), STATISTIK("sa"), RECHNUNGSHOF("rh");

        companion object {
            fun von(k: String): Art? = values().firstOrNull { it.kuerzel == k }
        }
    }

    class Behoerde(
        val art: Art, val name: Text, val landessprache: String?, val kuerzel: String?, val url: String?, val leitung: Text?,
        // Zentralbank: von Hand gepflegt, null = unbekannt
        val unabhaengig: Boolean?,
    )

    class Land(
        val form: Text?, val oberhaupt: Amt?, val chef: Amt?, val parlament: Parlament?, val gericht: Text?, val wahl: Wahl?,
        val behoerden: List<Behoerde>,
    ) {
        fun behoerde(a: Art): Behoerde? = behoerden.firstOrNull { it.art == a }
    }

    // Quelle einer Behoerdenliste (Feld q der Datei): Name und Adresse der Liste
    class ListenQuelle(val name: String, val url: String?)

    // quelle: Namen der Quellen, wie die Datei sie nennt; listen: Mitgliederlisten, aus denen die Behoerden stammen
    class Datei(val stand: String, val quelle: String, val laender: Map<String, Land>, val listen: List<ListenQuelle> = emptyList()) {
        val mitWikidata: Boolean get() = quelle.contains("Wikidata")
    }

    private val json = Json { ignoreUnknownKeys = true }
    // Tag, Monat (Wahltermine) oder nur Jahr
    private val TAG = Regex("^\\d{4}(-\\d{2}(-\\d{2})?)?$")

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

    private fun amt(e: JsonElement?): Amt? {
        val o = e as? JsonObject ?: return null
        val a = Amt(o["a"].txt(), o["n"].txt(), o["s"].str()?.takeIf { TAG.matches(it) })
        return if (a.name == null && a.amt == null) null else a
    }

    // Nur Adressen mit https werden uebernommen: die App oeffnet nichts anderes
    private fun adresse(s: String?): String? = s?.takeIf { it.startsWith("https://") && it.length > 12 && !it.contains(' ') }

    // [0.81] Deutsche Namen fuer die englischen Bezeichnungen des Factbooks (Parlament und Kammern), nur wo die Datei keine
    // deutsche Fassung hat. Eigennamen (Tynwald, Knesset) bleiben, wie sie sind. Schweiz: Council of States ist der Staenderat.
    private val PARLAMENT_DE = mapOf(
        "Parliament" to "Parlament", "Houses of Parliament" to "Parlament", "Parlement" to "Parlament", "Parlement - Parliament" to "Parlament",
        "National Parliament" to "Nationalparlament", "National Diet" to "Nationalparlament", "Federal Parliament" to "Bundesparlament",
        "UK Parliament" to "Britisches Parlament", "Albanian Parliament" to "Albanisches Parlament", "The Estonian Parliament" to "Estnisches Parlament",
        "Faroese Parliament" to "Färöisches Parlament", "Parliament of Kenya" to "Parlament von Kenia", "Parliament of Romania" to "Parlament Rumäniens",
        "Parliament of Canada - Parlement du Canada" to "Parlament Kanadas", "Parlement de Barbade" to "Parlament von Barbados",
        "Parliament of Curacao" to "Parlament von Curaçao", "German Bundestag" to "Deutscher Bundestag",
        "National Assembly" to "Nationalversammlung", "National Congress" to "Nationalkongress", "National Congress of the Republic" to "Nationalkongress der Republik",
        "Congress" to "Kongress", "Congress of the Union" to "Kongress der Union", "Congress of the Republic" to "Kongress der Republik",
        "Congress of Deputies" to "Abgeordnetenkongress", "Federal Assembly" to "Bundesversammlung", "Parliamentary Assembly" to "Parlamentarische Versammlung",
        "Plurinational Legislative Assembly" to "Plurinationale Gesetzgebende Versammlung", "Legislative Assembly" to "Gesetzgebende Versammlung",
        "Legislature" to "Legislative", "Législature nationale" to "Nationale Legislative", "States General" to "Generalstaaten",
        "Supreme Council" to "Oberster Rat", "General Assembly" to "Generalversammlung", "Supreme Assembly" to "Oberste Versammlung",
        "The Cortes" to "Cortes Generales", "Majles" to "Madschles",
        "Senate" to "Senat", "Federal Senate" to "Bundessenat", "Chamber of Senators" to "Senatorenkammer",
        "House of Representatives" to "Repräsentantenhaus", "Chamber of Deputies" to "Abgeordnetenkammer", "House of Assembly" to "Abgeordnetenhaus",
        "National Council" to "Nationalrat", "Federal Council" to "Bundesrat", "Federal National Council" to "Föderaler Nationalrat",
        "Shura Council" to "Schura-Rat", "Territorial Council" to "Territorialrat", "Council of States" to "Staatenrat",
        "Assembly of the Republic" to "Versammlung der Republik", "Assembly" to "Versammlung", "Legislative Council" to "Legislativrat",
        "House of Commons" to "Unterhaus", "House of Lords" to "Oberhaus", "Transitional National Council" to "Nationaler Übergangsrat",
        "House of the People" to "Volkskammer", "House of Councillors" to "Rätehaus", "General Council" to "Generalrat",
        "Council of Representatives" to "Repräsentantenrat", "House of Peoples" to "Haus der Völker", "Council of the Republic" to "Rat der Republik",
        "National People's Congress" to "Nationaler Volkskongress", "Assembly of the Union" to "Unionsversammlung",
        "National Assembly of the People's Power" to "Nationalversammlung der Volksmacht", "National People's Assembly" to "Nationale Volksversammlung",
        "Council of the Nation" to "Rat der Nation", "House of Peoples' Representatives" to "Haus der Volksvertreter",
        "House of the Federation" to "Haus der Föderation",
    )

    internal fun parlamentDeutsch(t: Text, a3: String): Text {
        if (t.de != t.en) return t
        val de = when {
            a3 == "CHE" && t.en == "Council of States" -> "Ständerat"
            a3 == "IND" && t.en == "House of the People" -> "Lok Sabha"
            a3 == "IND" && t.en == "Council of States" -> "Rajya Sabha"
            a3 == "JPN" && t.en == "House of Councillors" -> "Sangiin"
            else -> PARLAMENT_DE[t.en] ?: return t
        }
        return Text(de, t.en)
    }

    private fun parlament(e: JsonElement?, a3: String = ""): Parlament? {
        val o = e as? JsonObject ?: return null
        val kammern = (o["k"] as? JsonArray).orEmpty().mapNotNull { k ->
            val ko = k as? JsonObject ?: return@mapNotNull null
            val n = ko["n"].txt()?.let { parlamentDeutsch(it, a3) } ?: return@mapNotNull null
            val s = (ko["s"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 } ?: return@mapNotNull null
            Kammer(n, s, when (ko["t"].str()) { "u" -> KammerArt.UNTER; "o" -> KammerArt.OBER; else -> KammerArt.OHNE })
        }
        if (kammern.isEmpty()) return null
        val parteien = (o["m"] as? JsonArray).orEmpty().mapNotNull { m ->
            val mo = m as? JsonObject ?: return@mapNotNull null
            val n = mo["n"].txt() ?: return@mapNotNull null
            val s = (mo["s"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 } ?: return@mapNotNull null
            Partei(n, s, (mo["r"] as? JsonPrimitive)?.intOrNull == 1)
        }
        return Parlament(o["n"].txt()?.let { parlamentDeutsch(it, a3) }, kammern, o["pk"].txt(), parteien, o["pd"].str()?.takeIf { TAG.matches(it) })
    }

    private fun behoerden(e: JsonElement?): List<Behoerde> = (e as? JsonArray).orEmpty().mapNotNull { b ->
        val o = b as? JsonObject ?: return@mapNotNull null
        val art = Art.von(o["k"].str() ?: return@mapNotNull null) ?: return@mapNotNull null
        val n = o["n"].txt() ?: return@mapNotNull null
        Behoerde(
            art, n, o["x"].str(), o["c"].str(), adresse(o["u"].str()), o["l"].txt(),
            (o["i"] as? JsonPrimitive)?.intOrNull?.let { it == 1 },
        )
    }

    // Eine Datei ohne Eintrag ist ungueltig (eine leere Antwort darf die eingebaute Datei nie ersetzen).
    fun lesen(text: String): Datei? = runCatching {
        val w = json.parseToJsonElement(text).jsonObject
        val aus = LinkedHashMap<String, Land>()
        for ((a3, v) in (w["l"] as? JsonObject).orEmpty()) {
            val o = v as? JsonObject ?: continue
            if (a3.length != 3) continue
            val wahl = (o["w"] as? JsonObject)?.let { wo ->
                val n = wo["n"].txt()
                val d = wo["d"].str()?.takeIf { TAG.matches(it) }
                if (n != null && d != null) Wahl(n, d) else null
            }
            val land = Land(o["f"].txt(), amt(o["o"]), amt(o["r"]), parlament(o["p"], a3), o["g"].txt(), wahl, behoerden(o["b"]))
            if (land.form != null || land.oberhaupt != null || land.chef != null || land.parlament != null || land.gericht != null || land.behoerden.isNotEmpty()) {
                aus[a3] = land
            }
        }
        val listen = (w["q"] as? JsonArray).orEmpty().mapNotNull { q ->
            val qo = q as? JsonObject ?: return@mapNotNull null
            val n = qo["n"].str() ?: return@mapNotNull null
            ListenQuelle(n, adresse(qo["u"].str()))
        }
        if (aus.isEmpty()) null else Datei(w["stand"].str().orEmpty(), w["quelle"].str().orEmpty(), aus, listen)
    }.getOrNull()

    fun fuer(d: Datei, land: GlobusLand): Land? {
        val l = d.laender[land.a3] ?: return null
        val deutsch = NamenDe.land(l, land.a3, land.a2, land.en, land.de)
        val wahl = l.wahl?.let { NamenDe.wahl(it, land.a3, Uhr.heute()) }
        return Land(deutsch.form, deutsch.oberhaupt, deutsch.chef, deutsch.parlament, deutsch.gericht, wahl, deutsch.behoerden)
    }

    // ------------------------------------------------------------ Ableitungen

    // Kammer fuer Kernzeile und Sitzverteilung: die mit der Sitzverteilung, sonst das Unterhaus, sonst die erste
    fun hauptkammer(p: Parlament): Kammer =
        p.parteiKammer?.let { k -> p.kammern.firstOrNull { it.name.de == k.de || it.name.en == k.en } }
            ?: p.kammern.firstOrNull { it.art == KammerArt.UNTER } ?: p.kammern.first()

    // Sitzverteilung der Hauptkammer: Parteien nach Sitzen, der Rest als "Sonstige". null ohne Parteidaten.
    class Verteilung(val kammer: Kammer, val parteien: List<Partei>, val sonstige: Int) {
        val gesamt: Int get() = kammer.sitze
        val regierung: Int get() = parteien.filter { it.regierung }.sumOf { it.sitze }
    }

    fun verteilung(p: Parlament): Verteilung? {
        if (p.parteien.isEmpty()) return null
        val k = hauptkammer(p)
        val liste = p.parteien.sortedByDescending { it.sitze }
        val summe = liste.sumOf { it.sitze }
        // Mehr Sitze als die Kammer hat: die Angabe passt nicht zusammen und wird nicht gezeigt
        if (summe > k.sitze) return null
        return Verteilung(k, liste, k.sitze - summe)
    }

    // Anteile der Teile am Halbkreis (Summe 1), Sonstige zuletzt
    fun winkelAnteile(v: Verteilung): List<Float> {
        val teile = v.parteien.map { it.sitze.toFloat() } + (if (v.sonstige > 0) listOf(v.sonstige.toFloat()) else emptyList())
        val s = teile.sum()
        return if (s <= 0f) emptyList() else teile.map { it / s }
    }

    // Namen aus der kuratierten Landesdatei (laenderdaten.json) haben Vorrang, damit ein Land im Blatt nur eine Person je Amt
    // nennt. Amt und Datum aus Wikidata gelten nur, wenn der Name zu dem der Landesdatei passt (gleicher Nachname).
    fun person(daten: String?, politik: Amt?, deutsch: Boolean): Pair<String?, Amt?> {
        val pn = politik?.name?.je(deutsch)
        if (daten.isNullOrBlank()) return pn to politik
        val rein = daten.substringBefore(" (").trim()
        val passt = pn != null && rein.split(' ').last().equals(pn.split(' ').last(), ignoreCase = true)
        return rein to (if (passt) politik else null)
    }

    // ------------------------------------------------------------ Kernzeilen

    // Texte der Kernzeilen kommen ueber t(schluessel, werte) aus PolitikTexte.
    // "Parlamentarische Republik · Kanzler Merz · Bundestag 630 Sitze"; fehlende Teile entfallen.
    fun kernSystem(
        form: String?, chefAmt: String?, chefName: String?, land: Land, deutsch: Boolean, t: (String, List<String>) -> String,
    ): List<String> {
        val teile = ArrayList<String>()
        form?.let { teile += it }
        if (!chefName.isNullOrBlank()) {
            teile += listOfNotNull(chefAmt?.takeIf { it.isNotBlank() }, chefName).joinToString(" ")
        }
        land.parlament?.let { p ->
            val k = hauptkammer(p)
            val name = if (p.kammern.size == 1 || p.name == null) k.name.je(deutsch) else p.name.je(deutsch)
            val sitze = if (p.kammern.size == 1 || p.name == null) k.sitze else p.kammern.sumOf { it.sitze }
            teile += name + " " + t("sitze", listOf(sitze.toString()))
        }
        return teile
    }

    // Bezeichnung vor dem Namen ("Zentralbank Fed"); beginnt der Name schon mit der Bezeichnung ("Zentralbank von Irland",
    // "Central Bank of Ireland"), steht er allein, ohne Doppelung. Gilt fuer jede Art und jede Sprache der Vorlage.
    fun mitBezeichnung(schluessel: String, name: String, t: (String, List<String>) -> String): String {
        val bezeichnung = t(schluessel, listOf("")).trim()
        return if (bezeichnung.isNotEmpty() && name.startsWith(bezeichnung, ignoreCase = true)) name else t(schluessel, listOf(name))
    }

    // "Zentralbank unabhaengig · Aufsicht BaFin": Zentralbank mit Unabhaengigkeit oder Name, Aufsicht mit Kuerzel oder Name
    fun kernBehoerden(land: Land, deutsch: Boolean, t: (String, List<String>) -> String): List<String> {
        val teile = ArrayList<String>()
        land.behoerde(Art.ZENTRALBANK)?.let { z ->
            teile += when (z.unabhaengig) {
                true -> t("zentralbankUnabhaengig", emptyList())
                false -> t("zentralbankAbhaengig", emptyList())
                null -> mitBezeichnung("zentralbank", z.kuerzel ?: z.name.je(deutsch), t)
            }
        }
        val aufsicht = land.behoerde(Art.FINANZAUFSICHT) ?: land.behoerde(Art.WERTPAPIERAUFSICHT)
        aufsicht?.let { teile += mitBezeichnung("aufsicht", it.kuerzel ?: it.name.je(deutsch), t) }
        if (teile.isEmpty()) land.behoerden.firstOrNull()?.let { teile += it.name.je(deutsch) }
        return teile
    }
}
