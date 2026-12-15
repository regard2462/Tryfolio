package app.tryfolio.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Vollstaendige Bestandslisten europaeischer ETFs direkt beim Anbieter (iShares, SPDR, Invesco, Amundi). Reine Rechnung ohne Netz:
// Zuordnung ISIN zur Kennung beim Anbieter lesen, Adressen bilden, Antworten in dieselbe Form bringen wie die N-PORT-Meldung
// (NportBestand.Ergebnis), damit Namen, Kuerzel und Kurse der Heatmap denselben Weg gehen. Der Abruf steht in
// market/EtfAnbieterAbruf.kt.
object EtfAnbieterBestand {

    // kennung: Schluessel fuer Ablage und Sperren; quelle: Name im Quellenanhang mit Urheber; seite: Startseite des Anbieters
    enum class Anbieter(val kennung: String, val anzeige: String, val quelle: String, val seite: String) {
        ISHARES("ishares", "iShares", "iShares (© BlackRock)", "https://www.ishares.com"),
        SPDR("spdr", "SPDR ETFs", "SPDR ETFs (© State Street Investment Management)", "https://www.ssga.com"),
        INVESCO("invesco", "Invesco", "Invesco (© Invesco)", "https://www.invesco.com"),
        AMUNDI("amundi", "Amundi ETF", "Amundi ETF (© Amundi)", "https://www.amundietf.de"),
    }

    // Woher die Positionen der Heatmap stammen: vom Anbieter selbst oder als Naeherung ueber den US-Zwilling (EtfZwillinge)
    class Herkunft(val anbieter: Anbieter?, val zwilling: EtfZwillinge.Zwilling?)

    // Bestand eines Anbieters; stand: Tag der Liste (JJJJ-MM-TT), positionen in Prozent des Fonds
    class Bestand(val anbieter: Anbieter, val fonds: String, val stand: String, val positionen: List<NportBestand.Position>) {
        fun ergebnis(): NportBestand.Ergebnis = NportBestand.Ergebnis(fonds, "", stand, positionen)
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ISIN = Regex("^[A-Z]{2}[A-Z0-9]{9}[0-9]$")

    fun istIsin(s: String?): Boolean = s != null && ISIN.matches(s)

    // Anbieter nach Katalogeintrag (anbieter) oder Anfang des Fondsnamens; null bei allen anderen
    fun erkennen(fondsName: String, anbieter: String = ""): Anbieter? {
        fun nach(t: String): Anbieter? {
            val s = t.trim().lowercase()
            return when {
                s.startsWith("ishares") -> Anbieter.ISHARES
                s.startsWith("spdr") || s.startsWith("state street") -> Anbieter.SPDR
                s.startsWith("invesco") -> Anbieter.INVESCO
                s.startsWith("amundi") || s.startsWith("lyxor") -> Anbieter.AMUNDI
                else -> null
            }
        }
        return nach(anbieter) ?: nach(fondsName)
    }

    // ---------------------------------------------------------------- Gemeinsames

    private class Roh(val name: String, val isin: String, val anteil: Double, val aktie: Boolean = true)

    private val KLASSE = Regex("(?i)[-\\s]+(?:class|cl)[-\\s.]*([A-Z0-9])$")
    private val KLASSE_NACH_FORM = Regex("(?i)^(.*\\b(?:inc\\.?|corp\\.?|ltd\\.?|plc|co\\.?))[-\\s]+([A-Z])$")
    private val NENNWERT = Regex("(?i)\\s+(?:(?:USD|EUR|GBP|CHF|JPY|CAD|AUD|HKD|SEK|NOK|DKK|SGD|CNY|PLN|ILS)\\s?\\d[\\d.,]*|(?:USD|EUR|GBP|CHF|JPY|CAD|AUD|HKD|SEK|NOK|DKK|SGD|CNY|PLN|ILS)\\s+NPV|NPV)$")

    // Name ohne Nennwert-Zusatz ("USD0.001", "NPV") und ohne Gattung am Ende; die Gattung steht im Titel ("Class A")
    internal fun namenZerlegen(roh: String): Pair<String, String> {
        var n = roh.trim().replace(Regex("\\s+"), " ")
        var vorher: String
        do { vorher = n; n = n.replace(NENNWERT, "").trim().trimEnd('-', ' ') } while (n != vorher)
        KLASSE.find(n)?.let { return n.substring(0, it.range.first).trim() to "Class " + it.groupValues[1].uppercase() }
        KLASSE_NACH_FORM.find(n)?.let { return it.groupValues[1].trim() to "Class " + it.groupValues[2].uppercase() }
        return n to ""
    }

    // Positionen mit gueltiger ISIN und Gewicht; ohne Aktienmehrheit (weniger als zwei Aktien, unter 50 Prozent des Fonds oder eine
    // Liste aus Anleihen) kein Bestand, damit der Aufrufer zum naechsten Weg wechselt.
    private fun bauen(anbieter: Anbieter, fonds: String, stand: String, roh: List<Roh>): Bestand? {
        val positionen = roh.filter { it.anteil.isFinite() && it.anteil > 0.0 && istIsin(it.isin) }.map { r ->
            val (name, titel) = namenZerlegen(r.name)
            NportBestand.Position(name.ifBlank { r.name.trim() }, titel, r.isin, "", r.anteil, if (r.aktie) "EC" else "X", 0.0)
        }
        val aktien = positionen.filter { it.art == "EC" }
        if (aktien.size < 2 || aktien.sumOf { it.anteil } < 50.0) return null
        if (NportBestand.anleihenListe(aktien.sortedByDescending { it.anteil }.take(40).map { it.name })) return null
        return Bestand(anbieter, fonds, stand, positionen)
    }

    private val MONATE = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    // Tag als JJJJ-MM-TT aus "20261127", "2026-11-27", "26-Nov-2026" oder "27/Nov/2026"; leer, wenn nicht lesbar
    fun standTag(roh: String?): String {
        val s = roh?.trim().orEmpty()
        Regex("^(\\d{4})-?(\\d{2})-?(\\d{2})").find(s)?.let { return "${it.groupValues[1]}-${it.groupValues[2]}-${it.groupValues[3]}" }
        Regex("^(\\d{1,2})[-/ .]([A-Za-z]{3})[A-Za-z]*[-/ .](\\d{4})$").find(s)?.let { m ->
            val monat = MONATE.indexOf(m.groupValues[2].lowercase()) + 1
            if (monat > 0) return "%s-%02d-%02d".format(m.groupValues[3], monat, m.groupValues[1].toInt())
        }
        return ""
    }

    private fun JsonObject.liste(k: String): JsonArray? = this[k]?.let { it as? JsonObject }?.get("value") as? JsonArray

    private fun JsonArray.text(i: Int): String? = (getOrNull(i) as? JsonPrimitive)?.contentOrNull
    private fun JsonArray.zahl(i: Int): Double? = (getOrNull(i) as? JsonPrimitive)?.doubleOrNull

    // ---------------------------------------------------------------- iShares

    // Seite des Produktfinders: "uk" (Fonds mit ISIN im britischen Angebot) oder "de" (auch deutsche Fonds)
    const val ISHARES_UK = "uk"
    const val ISHARES_DE = "de"

    fun isharesKarteAdresse(seite: String): String =
        if (seite == ISHARES_DE) "https://www.ishares.com/varnish-api/blk-product-screener-server/api/v1/product-screener/product-data?country=de&language=de&siteName=de-ishares-v2&userType=individual"
        else "https://www.ishares.com/varnish-api/blk-product-screener-server/api/v1/product-screener/product-data?country=gb&language=en&siteName=ishares-uk&userType=individual"

    // Antwort des Produktfinders: Objekt, dessen Schluessel die Kennung des Fonds sind, mit der ISIN im Eintrag. Rueckgabe ISIN zu Kennung.
    fun isharesKarte(antwort: String): Map<String, String> = runCatching {
        val aus = HashMap<String, String>()
        for ((id, v) in json.parseToJsonElement(antwort).jsonObject) {
            val isin = (v as? JsonObject)?.get("isin")?.jsonPrimitive?.contentOrNull
            if (istIsin(isin) && id.all { it.isDigit() }) aus.putIfAbsent(isin!!, id)
        }
        aus
    }.getOrDefault(emptyMap())

    fun isharesAdresse(id: String, seite: String): String {
        val teil = if (seite == ISHARES_DE) "locale=de_DE&portfolioId=$id&targetSite=de-ishares-v2" else "locale=en_GB&portfolioId=$id&targetSite=ishares-uk"
        return "https://www.ishares.com/varnish-api/uk-retail01-product-data/product-data/api/v2/get-product-data?appSubType=ISHARES&appType=PRODUCT_PAGE&component=holdings.all&$teil&userType=individual&excludeContent=true"
    }

    // Spaltenorientierte Antwort (dataPointsByNameMap): je Spalte eine Liste unter "value", Gewicht in Prozent. Anlageklassen sind
    // je nach Sprache benannt ("Equity", "Aktien"), darum zaehlt die Position mit ISIN und Gewicht; Geld, Terminkontrakte und
    // Devisen haben keine ISIN.
    fun isharesLesen(antwort: String): Bestand? = runCatching {
        val w = json.parseToJsonElement(antwort).jsonObject
        val dp = w["componentsByNameMap"]!!.jsonObject["holdings"]!!.jsonObject["containersByNameMap"]!!.jsonObject["all"]!!.jsonObject["dataPointsByNameMap"]!!.jsonObject
        val isin = dp.liste("isin") ?: return null
        val name = dp.liste("issueName") ?: return null
        val anteil = dp.liste("holdingPercent") ?: return null
        val klasse = dp.liste("assetClass")
        val stand = standTag((dp["asOfDate"] as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull)
        val roh = (0 until isin.size).mapNotNull { i ->
            val k = klasse?.text(i).orEmpty().lowercase()
            val anleihe = k.contains("fixed") || k.contains("bond") || k.contains("anleihe") || k.contains("festverz")
            Roh(name.text(i).orEmpty(), isin.text(i).orEmpty(), anteil.zahl(i) ?: return@mapNotNull null, !anleihe)
        }
        bauen(Anbieter.ISHARES, w["fundName"]?.jsonPrimitive?.contentOrNull.orEmpty(), stand, roh)
    }.getOrNull()

    // ---------------------------------------------------------------- SPDR

    const val SPDR_KARTE_ADRESSE = "https://www.ssga.com/bin/v1/ssmp/fund/fundfinder?country=de&language=de&role=intermediary&product=etfs&ui=fund-finder"

    private val SPDR_KUERZEL = Regex("^[a-z0-9]{2,8}-[a-z]{2}$")
    private val ISIN_IM_TEXT = Regex("\\b[A-Z]{2}[A-Z0-9]{9}[0-9]\\b")

    // Fondsfinder: Liste data.funds.etfs.datas, ISIN steht unter keywords, das Kuerzel mit Boersencode am Ende der Adresse des Fonds
    // ("...-sppw-gy"). Rueckgabe ISIN zu Kuerzel ("sppw-gy").
    fun spdrKarte(antwort: String): Map<String, String> = runCatching {
        val liste = json.parseToJsonElement(antwort).jsonObject["data"]!!.jsonObject["funds"]!!.jsonObject["etfs"]!!.jsonObject["datas"]!!.jsonArray
        val aus = HashMap<String, String>()
        for (f in liste) {
            val o = f as? JsonObject ?: continue
            val pfad = o["fundUri"]?.jsonPrimitive?.contentOrNull?.substringAfterLast('/')?.substringBefore('?').orEmpty()
            val teile = pfad.split('-')
            if (teile.size < 3) continue
            val kuerzel = teile.takeLast(2).joinToString("-")
            if (!SPDR_KUERZEL.matches(kuerzel)) continue
            val isin = ISIN_IM_TEXT.find(o["keywords"]?.jsonPrimitive?.contentOrNull.orEmpty())?.value ?: continue
            aus.putIfAbsent(isin, kuerzel)
        }
        aus
    }.getOrDefault(emptyMap())

    fun spdrAdresse(kuerzel: String): String =
        "https://www.ssga.com/library-content/products/fund-data/etfs/emea/holdings-daily-emea-en-$kuerzel.xlsx"

    private const val XML_MAX = 40_000_000

    private fun zipEintraege(daten: ByteArray, namen: Set<String>): Map<String, String> {
        val aus = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(daten)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name !in namen) continue
                val out = ByteArrayOutputStream()
                val buf = ByteArray(65_536)
                while (true) {
                    val n = z.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > XML_MAX) return emptyMap()
                }
                aus[e.name] = out.toByteArray().toString(Charsets.UTF_8)
                if (aus.size == namen.size) break
            }
        }
        return aus
    }

    // Excel-Datei des Anbieters: Kopf mit "Fund Name:" und "Holdings As Of:", dann die Kopfzeile mit ISIN, Security Name und
    // Percent of Fund, darunter die Positionen; Geldzeilen tragen kein ISIN, die letzte Zeile ist ein Hinweistext.
    fun spdrLesen(xlsx: ByteArray): Bestand? = runCatching {
        val teile = zipEintraege(xlsx, setOf("xl/sharedStrings.xml", "xl/worksheets/sheet1.xml"))
        val texte = GdpNowAtlanta.texte(teile["xl/sharedStrings.xml"] ?: return null)
        val zeilen = GdpNowAtlanta.zeilen(teile["xl/worksheets/sheet1.xml"] ?: return null, texte)
        var fonds = ""
        var stand = ""
        var kopf = -1
        for ((i, z) in zeilen.withIndex()) {
            when (z[0]) {
                "Fund Name:" -> fonds = z[1].orEmpty()
                "Holdings As Of:" -> stand = standTag(z[1])
                "ISIN" -> if (z.values.any { it == "Percent of Fund" }) { kopf = i; break }
            }
        }
        if (kopf < 0) return null
        val k = zeilen[kopf]
        val spIsin = k.entries.firstOrNull { it.value == "ISIN" }?.key ?: return null
        val spName = k.entries.firstOrNull { it.value == "Security Name" }?.key ?: return null
        val spAnteil = k.entries.firstOrNull { it.value == "Percent of Fund" }?.key ?: return null
        val roh = zeilen.drop(kopf + 1).mapNotNull { z ->
            val isin = z[spIsin] ?: return@mapNotNull null
            Roh(z[spName].orEmpty(), isin, z[spAnteil]?.toDoubleOrNull() ?: return@mapNotNull null)
        }
        bauen(Anbieter.SPDR, fonds, stand, roh)
    }.getOrNull()

    // ---------------------------------------------------------------- Invesco

    fun invescoAdresse(isin: String): String =
        "https://dng-api.invesco.com/cache/v1/accounts/en_GB/shareclasses/$isin/holdings/index?idType=isin&loadType=initial"

    // Invesco-Fonds, die ihren Index ueber einen Swap abbilden. Die Antwort der Schnittstelle hat kein Feld zur Replikation, darum
    // zaehlen der Fondsname ("Swap", "Synthetic") und diese Liste bekannter Swap-Fonds (ISIN).
    private val INVESCO_SWAP_ISIN = setOf("IE00B3YCGJ38")

    fun invescoSynthetisch(isin: String, fondsName: String): Boolean {
        val n = fondsName.lowercase()
        return isin in INVESCO_SWAP_ISIN || n.contains("swap") || n.contains("synthetic") || n.contains("synthetisch")
    }

    // [3011] Nachbildung des Index laut Anbieterdaten: true physisch, false Swap, null ohne belegte Angabe. Ein Swap zeigt sich im
    // Fondsnamen oder in der Swap-Liste von Invesco. Physisch gilt nur, wenn der Anbieter eine echte Bestandsliste des Fonds liefert (Swap-Fonds
    // nennen nur das Traegerportfolio oder die Indexliste, siehe invescoLesen und amundiPhysisch). Ohne Liste bleibt die Angabe leer.
    fun replikationPhysisch(fondsName: String, isin: String, anbieter: Anbieter?, listeVomAnbieter: Boolean): Boolean? {
        val n = fondsName.lowercase()
        if (n.contains("swap") || n.contains("synthetic") || n.contains("synthetisch")) return false
        if (anbieter == Anbieter.INVESCO && isin in INVESCO_SWAP_ISIN) return false
        return if (anbieter != null && listeVomAnbieter) true else null
    }

    // Ein physischer Fonds meldet seinen Bestand mit rund 100 Prozent Summe. Liegt die Summe klar darueber, ist es die Indexliste oder
    // das Traegerportfolio eines Swap-Fonds und kein Bestand.
    private const val INVESCO_SUMME_MAX = 101.0

    // Antwort: effectiveDate und holdings (name, isin, weight in Prozent); die Zeile fuer Geld und Derivate hat keine ISIN.
    fun invescoLesen(antwort: String): Bestand? = runCatching {
        val w = json.parseToJsonElement(antwort).jsonObject
        val roh = w["holdings"]!!.jsonArray.mapNotNull { h ->
            val o = h as? JsonObject ?: return@mapNotNull null
            Roh(o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["isin"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["weight"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null)
        }
        if (roh.sumOf { it.anteil } > INVESCO_SUMME_MAX) return null
        bauen(Anbieter.INVESCO, "", standTag(w["effectiveDate"]?.jsonPrimitive?.contentOrNull), roh)
    }.getOrNull()

    // ---------------------------------------------------------------- Amundi

    const val AMUNDI_ADRESSE = "https://www.amundietf.de/mapi/ProductAPI/getProductsData"

    fun amundiAnfrage(isin: String): String =
        "{\"productIds\":[\"$isin\"],\"characteristics\":[\"REPLICATION_METHODOLOGY\"]," +
            "\"composition\":{\"compositionFields\":[\"date\",\"type\",\"isin\",\"name\",\"weight\"]}," +
            "\"context\":{\"countryCode\":\"DEU\",\"languageCode\":\"de\",\"userProfileName\":\"RETAIL\",\"domainName\":\"www.amundietf.de\"}}"

    // Nur physisch replizierende Fonds: Bei Swap-ETFs nennt die Liste das Traegerportfolio und nicht den Index. Fehlt die Angabe
    // oder ist sie unklar, gilt der Fonds als nicht physisch.
    internal fun amundiPhysisch(methode: String?): Boolean {
        val m = methode?.lowercase().orEmpty()
        return m.isNotBlank() && (m.contains("direct") || m.contains("physical")) && !m.contains("swap") && !m.contains("indirect")
    }

    // Gewichte stehen als Bruchteil (0,0613 fuer 6,13 Prozent); Aktien sind EQUITY_*, PREFERENCE_SHARES und DEPOSITORY_RECEIPT
    fun amundiLesen(antwort: String): Bestand? = runCatching {
        val produkt = json.parseToJsonElement(antwort).jsonObject["products"]!!.jsonArray[0].jsonObject
        if (!amundiPhysisch(produkt["characteristics"]?.jsonObject?.get("REPLICATION_METHODOLOGY")?.jsonPrimitive?.contentOrNull)) return null
        val daten = produkt["composition"]!!.jsonObject["compositionData"]!!.jsonArray
        var stand = ""
        val roh = daten.mapNotNull { d ->
            val c = d.jsonObject["compositionCharacteristics"]?.jsonObject ?: return@mapNotNull null
            if (stand.isEmpty()) stand = standTag(c["date"]?.jsonPrimitive?.contentOrNull)
            val art = c["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val aktie = art.startsWith("EQUITY") || art == "PREFERENCE_SHARES" || art == "DEPOSITORY_RECEIPT"
            val gewicht = (c["weight"]?.jsonPrimitive?.doubleOrNull ?: d.jsonObject["weight"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null) * 100.0
            Roh(c["name"]?.jsonPrimitive?.contentOrNull.orEmpty(), c["isin"]?.jsonPrimitive?.contentOrNull.orEmpty(), gewicht, aktie)
        }
        bauen(Anbieter.AMUNDI, "", stand, roh)
    }.getOrNull()

    // ---------------------------------------------------------------- Zuordnungen in der Ablage

    // ISIN zu Kennung beim Anbieter als Text (eine Zeile je Fonds: ISIN, Tab, Kennung)
    fun karteZuText(karte: Map<String, String>): String = karte.entries.sortedBy { it.key }.joinToString("\n") { it.key + "\t" + it.value }

    fun karteAusText(text: String): Map<String, String> {
        val aus = HashMap<String, String>()
        for (z in text.lineSequence()) {
            val t = z.split('\t')
            if (t.size == 2 && istIsin(t[0]) && t[1].isNotBlank()) aus[t[0]] = t[1]
        }
        return aus
    }
}
