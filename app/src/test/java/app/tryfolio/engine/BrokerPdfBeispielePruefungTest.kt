package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

// Local only: checks BrokerPdfImport.parseAllStatements (and parseText) against sample texts and expected values that lie outside the repo
// (folder importpruef in the build directory). If the folder is missing, the test is skipped. The repo contains no third-party content.
// The expectation file erwartung.json contains per example: id, quelle, broker, datei, erwartung (trades, keine, trade_unbekannt,
// unbekannt) and for trades the expected transactions. The result per broker is printed and written to ergebnis.txt.
class BrokerPdfBeispielePruefungTest {

    // Folder with the sample texts from the environment variable TRYFOLIO_IMPORTPRUEF; without it the check is skipped
    private val ordner = File(System.getenv("TRYFOLIO_IMPORTPRUEF") ?: "")

    // Directory name of the source to broker name in the enum (only for broker detection)
    private val brokerName: Map<String, Set<String>> = mapOf(
        "traderepublic" to setOf("TRADE_REPUBLIC"),
        "scalablecapital" to setOf("SCALABLE"),
        "ingdiba" to setOf("ING"), "ing" to setOf("ING"),
        "dkb" to setOf("DKB"),
        "comdirect" to setOf("COMDIRECT"),
        "consorsbank" to setOf("CONSORS"), "cortalconsors" to setOf("CONSORS"),
        "flatex" to setOf("FLATEX"), "fintechgroupbank" to setOf("FLATEX"),
        "onvista" to setOf("ONVISTA", "DAB"),
        "dab" to setOf("DAB", "SMARTBROKER", "ONVISTA"),
        "smartbroker" to setOf("SMARTBROKER", "DAB", "ONVISTA"),
        "sbroker" to setOf("SBROKER"), "sbroker27" to setOf("SBROKER"),
        "direkt1822bank" to setOf("DIREKT1822"), "1822direkt" to setOf("DIREKT1822"),
        "postbank" to setOf("POSTBANK"),
        "deutschebank" to setOf("DEUTSCHE_BANK"), "deutscheBank" to setOf("DEUTSCHE_BANK"),
        "baaderbank" to setOf("BAADER", "SCALABLE", "SMARTBROKER", "DAB"),
        "ebase" to setOf("EBASE"), "quirinbankag" to setOf("QUIRION"),
        "filfondbank" to setOf("FFB"), "ffb" to setOf("FFB"),
        "fondsdepotbank" to setOf("FONDSDEPOT"), "erstebank" to setOf("ERSTE"), "dadatbankenhaus" to setOf("DADAT"),
        "commerzbank" to setOf("COMMERZBANK"), "degiro" to setOf("DEGIRO"), "peaks" to setOf("PEAKS"),
        "dzbankgruppe" to setOf("VOLKSBANK"), "genobroker" to setOf("VOLKSBANK"), "weberbank" to setOf("VOLKSBANK"), "mlpbank" to setOf("VOLKSBANK"),
        "merkurprivatbank" to setOf("VOLKSBANK"), "umweltbankag" to setOf("VOLKSBANK"), "vanguardgroupeurope" to setOf("VANGUARD"), "apobank" to setOf("APOBANK"),
        "targobank" to setOf("TARGOBANK"), "sutorbankgmbh" to setOf("VOLKSBANK"), "tradegateag" to setOf("TRADEGATE"),
    )

    private data class Erw(
        val typ: String, val datum: String?, val isin: String?, val stueck: Double?,
        val brutto: Double?, val bruttoW: String?, val fremd: Double?, val fremdW: String?,
        val gebuehr: Double?, val gebuehrW: String?, val steuer: Double?, val steuerW: String?,
    )

    private fun JsonObject.d(k: String) = this[k]?.jsonPrimitive?.doubleOrNull
    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.contentOrNull

    private fun lies(datei: String): String {
        val bytes = File(datei).readBytes()
        // Some sample files are not UTF-8 (Windows-1252), then read them that way
        var roh = String(bytes, Charsets.UTF_8)
        if ('�' in roh) roh = String(bytes, charset("windows-1252"))
        roh = roh.removePrefix("﻿")
        // PP samples start with a header ("PDF Author", "PDFBox Version", dash line)
        val z = roh.lines()
        val strich = z.take(6).indexOfFirst { it.startsWith("-----") }
        return if (strich >= 0) z.drop(strich + 1).joinToString("\n") else roh
    }

    private fun expectedReceiptResults(o: JsonObject): List<Erw> {
        val quelle = o.s("quelle")
        val isins = (o["isins"] as? JsonArray)?.map { it.jsonPrimitive.content } ?: emptyList()
        return (o["trades"] as? JsonArray).orEmpty().map { t0 ->
            val t = t0.jsonObject
            if (quelle == "pp") {
                Erw(
                    typ = if (t.s("kind") == "purchase") "KAUF" else "VERKAUF", datum = t.s("date"),
                    isin = isins.singleOrNull(), stueck = t.d("shares"),
                    brutto = t.d("gross"), bruttoW = t.s("grossCur"), fremd = t.d("forex"), fremdW = t.s("forexCur"),
                    gebuehr = t.d("fees"), gebuehrW = t.s("feesCur"), steuer = t.d("taxes"), steuerW = t.s("taxesCur"),
                )
            } else {
                Erw(
                    typ = if (t.s("typ") == "Buy") "KAUF" else "VERKAUF", datum = t.s("date"),
                    isin = t.s("isin"), stueck = t.d("shares"),
                    brutto = t.d("amount"), bruttoW = "EUR", fremd = null, fremdW = null,
                    gebuehr = t.d("fee"), gebuehrW = "EUR", steuer = t.d("tax"), steuerW = "EUR",
                )
            }
        }
    }

    private fun closeTo(a: Double, b: Double, tol: Double) = kotlin.math.abs(a - b) <= tol

    // null = fits, otherwise the reason
    private fun comparisonPoints(a: BrokerPdfImport.Abrechnung, erw: List<Erw>, erwarteterBroker: Set<String>?, stueckzinsen: Boolean): String? {
        if (erwarteterBroker != null && a.broker.name !in erwarteterBroker) return "broker ${a.broker.name} statt $erwarteterBroker"
        val isins = erw.mapNotNull { it.isin }.toSet()
        val typen = erw.map { it.typ }.toSet()
        if (isins.size > 1 || typen.size > 1) return "mehrere Papiere oder Richtungen erwartet, ein Ergebnis geliefert"
        if (erw.first().isin != null && a.isin != erw.first().isin) return "isin ${a.isin} statt ${erw.first().isin}"
        if (a.richtung.name != erw.first().typ) return "richtung ${a.richtung} statt ${erw.first().typ}"
        val daten = erw.mapNotNull { it.datum }
        if (daten.isNotEmpty() && a.datum.toString() !in daten) return "datum ${a.datum} statt $daten"
        val st = erw.mapNotNull { it.stueck }.takeIf { it.size == erw.size }?.sumOf { kotlin.math.abs(it) }
        if (st != null && !closeTo(a.stueck, st, 1e-4 * maxOf(1.0, st)) && !closeTo(a.stueck, st * 100.0, 1e-4 * maxOf(1.0, st * 100.0))) return "stueck ${a.stueck} statt $st"
        // Gross amount
        val brutto = erw.map { it.brutto }.takeIf { l -> l.all { it != null } }?.sumOf { it!! }
        val bw = erw.first().bruttoW
        val fremd = erw.map { it.fremd }.takeIf { l -> l.all { it != null } }?.sumOf { it!! }
        val fw = erw.first().fremdW
        val mein = a.brutto ?: (a.stueck * a.kurs)
        val tol = 0.02 + 0.0006 * a.stueck
        if (a.waehrung == "EUR") {
            // Portfolio Performance includes accrued interest in the market value, we do not
            val zinsOk = stueckzinsen && brutto != null && brutto >= mein && brutto - mein <= 0.1 * brutto
            if (brutto != null && bw == "EUR" && !closeTo(mein, brutto, tol) && !zinsOk) return "brutto $mein statt $brutto"
        } else {
            if (fremd != null && fw == a.waehrung) {
                if (!closeTo(mein, fremd, tol)) return "brutto ${a.waehrung} $mein statt $fremd"
            } else if (brutto != null && bw == a.waehrung && !closeTo(mein, brutto, tol)) {
                return "brutto ${a.waehrung} $mein statt $brutto"
            }
        }
        val gb = erw.map { it.gebuehr }.takeIf { l -> l.all { it != null } }?.sumOf { it!! }
        if (gb != null && erw.first().gebuehrW == "EUR" && a.gebuehrFremd.isEmpty() && a.waehrung == "EUR" && !closeTo(a.gebuehr, gb, 0.015)) {
            return "gebuehr ${a.gebuehr} statt $gb"
        }
        // Taxes: only check if we report some (null means the layout does not read them)
        val stx = erw.map { it.steuer }.takeIf { l -> l.all { it != null } }?.sumOf { it!! }
        if (stx != null && erw.first().steuerW == "EUR" && a.steuer != 0.0 && !closeTo(a.steuer, stx, 0.015)) {
            return "steuer ${a.steuer} statt $stx"
        }
        return null
    }

    // Several statements expected or delivered: per (ISIN, direction) compare the sum of units and market value.
    // Returns: "ok" (everything found, nothing wrong), "teil" (partial: only correct, but not everything), "falsch" (wrong: at least one deviation),
    // "nichts" (nothing: no result); then the reason.
    private fun compareSeveralReceipts(res: BrokerPdfImport.Gelesen, erw: List<Erw>, erwarteterBroker: Set<String>?): Pair<String, String> {
        if (res.abrechnungen.isEmpty()) return "nichts" to ""
        if (erwarteterBroker != null) res.abrechnungen.firstOrNull { it.broker.name !in erwarteterBroker }?.let { return "falsch" to "broker ${it.broker.name}" }
        // Without ISIN per transaction (Portfolio Performance, several securities): group by direction only
        val ohneIsin = erw.any { it.isin == null }
        val erwG = erw.groupBy { (if (ohneIsin) "" else it.isin) to it.typ }
        var fehlt = false
        val meineG = res.abrechnungen.groupBy { (if (ohneIsin) "" else it.isin) to it.richtung.name }
        for ((k, l) in meineG) {
            val e = erwG[k] ?: return "falsch" to "unerwartetes Papier ${k.first} ${k.second}"
            val st = e.mapNotNull { it.stueck }.takeIf { it.size == e.size }?.sumOf { kotlin.math.abs(it) }
            val mein = l.sumOf { it.stueck }
            if (st != null && !closeTo(mein, st, 1e-4 * maxOf(1.0, st))) return "falsch" to "stueck ${k.first} $mein statt $st"
            val brutto = e.map { it.brutto }.takeIf { b -> b.all { it != null } }?.sumOf { it!! }
            val waehr = l.map { it.waehrung }.toSet()
            if (brutto != null && waehr == setOf("EUR") && e.first().bruttoW == "EUR") {
                val m = l.sumOf { it.brutto ?: (it.stueck * it.kurs) }
                // Accrued interest and rounding per receipt
                if (!closeTo(m, brutto, 0.02 * l.size + 0.0006 * mein) && !(brutto >= m && brutto - m <= 0.1 * brutto)) return "falsch" to "brutto ${k.first} $m statt $brutto"
            }
            if (l.size < e.size && l.size > 0 && (e.size == res.abrechnungen.size || res.nichtErkannt == 0)) { /* same securities in several parts: the sum counts */ }
        }
        for (k in erwG.keys) if (k !in meineG) fehlt = true
        if (res.nichtErkannt > 0) fehlt = true
        return (if (fehlt) "teil" else "ok") to ""
    }

    @Test
    fun checkSampleReceipts() {
        val erwDatei = File(ordner, "erwartung.json")
        assumeTrue("Beispielordner fehlt, Test uebersprungen", erwDatei.isFile)
        val eintraege = Json.parseToJsonElement(erwDatei.readText(Charsets.UTF_8)).jsonArray.map { it.jsonObject }

        class Zaehler { var mehrOk = 0; var mehrTeil = 0; var mehrFalsch = 0; var ok = 0; var falsch = 0; var nicht = 0; var mehrfachNull = 0; var unbekanntGelesen = 0; var unbekanntNull = 0; var keineOk = 0; var keineFalsch = 0 }
        val zaehler = LinkedHashMap<String, Zaehler>()
        val protokoll = StringBuilder()
        var abstuerze = 0
        var fremdGeschaefteGelesen = 0

        for (o in eintraege) {
            val id = o.s("id") ?: continue
            val brokerDir = o.s("broker") ?: ""
            val quelle = o.s("quelle") ?: ""
            val schluessel = "$quelle/$brokerDir"
            val z = zaehler.getOrPut(schluessel) { Zaehler() }
            val text = try { lies(o.s("datei")!!) } catch (e: Exception) { continue }
            val res = try {
                BrokerPdfImport.parseAllStatements(text)
            } catch (e: Throwable) {
                abstuerze++
                protokoll.appendLine("ABSTURZ $id ${e::class.simpleName} ${e.message}")
                continue
            }
            // Exactly one reliably read receipt and nothing open: as before; otherwise multiple evaluation
            val mehrfachErgebnis = res.abrechnungen.size > 1 || res.nichtErkannt > 0
            val a = if (mehrfachErgebnis) null else res.abrechnungen.firstOrNull()
            val erwarteterBroker = brokerName[brokerDir]
            when (o.s("erwartung")) {
                "trades" -> {
                    val erw = expectedReceiptResults(o)
                    if (erw.isEmpty()) continue
                    val mehrere = erw.mapNotNull { it.isin }.toSet().size > 1 || erw.map { it.typ }.toSet().size > 1
                    if (mehrfachErgebnis) {
                        val (st, grund) = compareSeveralReceipts(res, erw, erwarteterBroker)
                        when (st) {
                            "ok" -> z.mehrOk++
                            "teil" -> { z.mehrTeil++; protokoll.appendLine("TEIL $id ${res.abrechnungen.size} gelesen, ${res.nichtErkannt} nicht erkannt, ${erw.size} erwartet") }
                            "falsch" -> { z.mehrFalsch++; protokoll.appendLine("MEHRFALSCH $id $grund") }
                            else -> z.mehrfachNull++
                        }
                    } else if (a == null) {
                        if (mehrere) z.mehrfachNull++ else { z.nicht++; protokoll.appendLine("NICHT $id") }
                    } else {
                        val grund = comparisonPoints(a, erw, erwarteterBroker, Regex("St(?:ü|ue)ckzins|Zinsbetrag|Zinsen f", RegexOption.IGNORE_CASE).containsMatchIn(text))
                        if (grund == null) z.ok++ else { z.falsch++; protokoll.appendLine("FALSCH $id $grund") }
                    }
                }
                "keine" -> {
                    if (mehrfachErgebnis) { z.keineFalsch++; protokoll.appendLine("FALSCHPOSITIV $id ${res.abrechnungen.size} Belege") }
                    else if (a == null) z.keineOk++ else { z.keineFalsch++; protokoll.appendLine("FALSCHPOSITIV $id ${a.richtung} ${a.isin} ${a.stueck} x ${a.kurs}") }
                }
                "trade_unbekannt" -> {
                    if (mehrfachErgebnis) z.ok++
                    else if (a != null) {
                        if (erwarteterBroker != null && a.broker.name !in erwarteterBroker) {
                            z.falsch++; protokoll.appendLine("FALSCH $id broker ${a.broker.name} statt $erwarteterBroker")
                        } else z.ok++
                    } else { z.nicht++; protokoll.appendLine("NICHT $id (Werte unbekannt)") }
                }
                else -> if (mehrfachErgebnis) { z.unbekanntGelesen++; protokoll.appendLine("UNBEKANNT-GELESEN $id ${res.abrechnungen.size} Belege") } else if (a != null) { z.unbekanntGelesen++; protokoll.appendLine("UNBEKANNT-GELESEN $id ${a.richtung} ${a.isin} ${a.stueck} x ${a.kurs}") } else z.unbekanntNull++
            }
            if (a != null && erwarteterBroker == null) { fremdGeschaefteGelesen++; protokoll.appendLine("FREMD $id ${a.broker} ${a.richtung} ${a.isin} ${a.stueck} x ${a.kurs}") }
        }

        val bericht = StringBuilder()
        bericht.appendLine("quelle/broker: Geschaefte ok / falsch / nicht erkannt / mehrfach(null) | Nicht-Geschaefte ok / faelschlich gelesen | unbekannt gelesen / null | Mehrfach ok / teilweise / falsch")
        for ((k, z) in zaehler.toSortedMap()) {
            bericht.appendLine("$k: ${z.ok} / ${z.falsch} / ${z.nicht} / ${z.mehrfachNull} | ${z.keineOk} / ${z.keineFalsch} | ${z.unbekanntGelesen} / ${z.unbekanntNull} | ${z.mehrOk} / ${z.mehrTeil} / ${z.mehrFalsch}")
        }
        val fuenf = zaehler.filterKeys { it.substringAfter('/') in brokerName.keys }
        bericht.appendLine("SUMME bekannte Broker: Geschaefte ok ${fuenf.values.sumOf { it.ok }} falsch ${fuenf.values.sumOf { it.falsch }} nicht ${fuenf.values.sumOf { it.nicht }}; Nicht-Geschaefte ok ${fuenf.values.sumOf { it.keineOk }} faelschlich ${fuenf.values.sumOf { it.keineFalsch }}")
        val alle = zaehler.values
        bericht.appendLine("SUMME alle Quellen: Geschaefte ok ${alle.sumOf { it.ok }} falsch ${alle.sumOf { it.falsch }} nicht ${alle.sumOf { it.nicht }}; Nicht-Geschaefte ok ${alle.sumOf { it.keineOk }} faelschlich ${alle.sumOf { it.keineFalsch }}")
        bericht.appendLine("SUMME Mehrfach alle Quellen: ok ${alle.sumOf { it.mehrOk }} teilweise ${alle.sumOf { it.mehrTeil }} falsch ${alle.sumOf { it.mehrFalsch }} ungelesen ${alle.sumOf { it.mehrfachNull }}")
        bericht.appendLine("SUMME Mehrfach bekannte Broker: ok ${fuenf.values.sumOf { it.mehrOk }} teilweise ${fuenf.values.sumOf { it.mehrTeil }} falsch ${fuenf.values.sumOf { it.mehrFalsch }} ungelesen ${fuenf.values.sumOf { it.mehrfachNull }}")
        bericht.appendLine("Absturz: $abstuerze, Geschaefte bei fremden Brokern gelesen: $fremdGeschaefteGelesen")
        println(bericht)
        File(ordner, "ergebnis.txt").writeText(bericht.toString() + "\n" + protokoll.toString(), Charsets.UTF_8)
        assertEquals("Kein Beispiel darf eine Ausnahme ausloesen", 0, abstuerze)
    }
}
