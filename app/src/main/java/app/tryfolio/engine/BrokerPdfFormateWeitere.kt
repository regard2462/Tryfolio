package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfFormate.Doc
import app.tryfolio.engine.BrokerPdfFormate.NUM
import app.tryfolio.engine.BrokerPdfFormate.Roh
import app.tryfolio.engine.BrokerPdfFormate.WAEHR
import app.tryfolio.engine.BrokerPdfFormate.datum
import app.tryfolio.engine.BrokerPdfFormate.datumNach
import app.tryfolio.engine.BrokerPdfFormate.fertig
import app.tryfolio.engine.BrokerPdfFormate.sauber
import app.tryfolio.engine.BrokerPdfFormate.storno
import app.tryfolio.engine.BrokerPdfFormate.zahl
import app.tryfolio.engine.BrokerPdfImport.Abrechnung
import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import java.time.LocalDate

// Weitere feste Layouts (0.84): Fondsplattformen und Banken im deutschsprachigen Raum. Wie in BrokerPdfFormate gilt: Kauf und
// Verkauf (Sparplaene als Kauf), nur Belege, deren Betraege aufgehen (Kurswert, Entgelte, Steuern, Zahlungsbetrag). Alles andere
// liefert null. Die Layouts von ebase, Quirion, FFB, Fondsdepot Bank, Erste Bank, Union Investment, Commerzbank, Degiro und
// Peaks folgen Beobachtungen aus tresor-import (AGPL-3.0, https://github.com/tresorone/tresor-import); die Logik ist neu in
// Kotlin geschrieben und liest die Belege ueber Beschriftungen statt ueber Zeilennummern.
internal object BrokerPdfFormateWeitere {

    val NEUE: Set<Broker> = setOf(Broker.EBASE, Broker.QUIRION, Broker.FFB, Broker.FONDSDEPOT, Broker.ERSTE, Broker.DADAT, Broker.COMMERZBANK, Broker.DEGIRO, Broker.PEAKS,
        Broker.VOLKSBANK, Broker.VANGUARD, Broker.APOBANK, Broker.TARGOBANK, Broker.TRADEGATE)

    private const val ISINRE = """[A-Z]{2}[A-Z0-9]{9}\d"""

    // Gemeinsamer Abgleich: Kurswert, Entgelte, Steuern und Betrag der Buchung muessen aufgehen.
    // Kauf: Kurswert + Entgelte + Steuern = Betrag; Verkauf: Kurswert - Entgelte - Steuern = Betrag.
    internal fun geht(richtung: Richtung, brutto: Double, gebuehr: Double, steuer: Double, betrag: Double): Boolean {
        val erwartet = if (richtung == Richtung.KAUF) brutto + gebuehr + steuer else brutto - gebuehr - steuer
        return kotlin.math.abs(erwartet - betrag) <= 0.02
    }

    fun lies(broker: Broker, d: Doc): Abrechnung? = when (broker) {
        Broker.EBASE -> ebase(d)
        Broker.QUIRION -> quirion(d)
        Broker.FFB -> ffb(d)
        Broker.FONDSDEPOT -> fondsdepot(d)
        Broker.ERSTE -> erste(d)
        Broker.DADAT -> dadat(d)
        Broker.COMMERZBANK -> commerz(d)
        Broker.DEGIRO -> degiro(d)
        Broker.PEAKS -> peaks(d)
        Broker.VOLKSBANK -> volksbank(d)
        Broker.VANGUARD -> vanguard(d)
        Broker.APOBANK -> apobank(d)
        Broker.TARGOBANK -> targobank(d)
        Broker.TRADEGATE -> tradegate(d)
        else -> null
    }

    // Zerlegt den Text in die einzelnen Belege, falls der Broker mehrere je Datei liefert. Null: hoechstens ein Beleg.
    fun teile(broker: Broker, d: Doc): List<String>? = when (broker) {
        Broker.EBASE -> ebaseHandel(d).map { it.titel + " " + it.text }.takeIf { it.size >= 2 }
        Broker.QUIRION -> teileAn(d, QU_START, BrokerPdfFormate.ISIN)
        Broker.FONDSDEPOT -> fondsdepotTeile(d)
        Broker.VOLKSBANK -> teileAn(d, Regex("""^Wertpapier\s*Abrechnung\s+(?:Kauf|Verkauf|Ausgabe Investmentfonds|Rücknahme Investmentfonds)"""), BrokerPdfFormate.ISIN)
        Broker.PEAKS -> peaksZeilen(d).map { (if (it.first) "Kosten " else "") + it.second }.takeIf { it.size >= 2 }
        Broker.DEGIRO -> degiroZeilen(d).map { it }.takeIf { it.size >= 2 }
        Broker.COMMERZBANK -> teileAn(d, { kompakt(it).let { k -> k == "Wertpapierkauf" || k == "Wertpapierverkauf" } }, { kompakt(it).contains("Geschäftstag:") })
        Broker.ERSTE -> teileAn(d, Regex("^WERTPAPIERBESTÄTIGUNG"), BrokerPdfFormate.ISIN)
        Broker.FFB -> ffbHandel(d).map { it.text }.takeIf { it.size >= 2 }
        else -> null
    }

    // ------------------------------------------------------------------ ebase (European Bank for Financial Services, finvesto)

    // Jeder Umsatz beginnt mit der Art (Kauf, Verkauf, Ansparplan, Wiederanlage Fondsertrag, ...), einem Betrag in Euro oder einer
    // Anteilszahl, "mit Kursdatum <Datum> in Depotposition <Nummer>". Gelesen wird auf dem zusammenhaengenden Text; die Art steht
    // vor dem Betrag.
    private val EB_START = Regex("""(?:$NUM (?:$WAEHR|Anteile) )?(?:mit|zum) (?:Kursdatum|Bestandsdatum|Stichtag) \d{2}\.\d{2}\.\d{4} (?:in|aus) Depotposition""")
    private val EB_TITEL = listOf("Wiederanlage Fondsertrag", "Entgelt Verkauf", "Ansparplan", "Sparplan", "Verkauf", "Kauf")

    private class EbBlock(val titel: String, val text: String)

    // Alle Umsaetze des Textes (auch Fondsertraege, Vorabpauschalen), je mit Art ("" bei unbekannter Art) und Text bis zum naechsten
    private fun ebaseBloecke(d: Doc): List<EbBlock> {
        val f = d.flach
        val treffer = EB_START.findAllSparsam(f).toList()
        return treffer.mapIndexed { i, m ->
            val davor = f.substring(maxOf(0, m.range.first - 40), m.range.first).trimEnd()
            val titel = EB_TITEL.firstOrNull { davor == it || davor.endsWith(" $it") } ?: ""
            EbBlock(titel, f.substring(m.range.first, if (i + 1 < treffer.size) treffer[i + 1].range.first else f.length))
        }
    }

    private fun ebaseHandel(d: Doc) = ebaseBloecke(d).filter { it.titel.isNotEmpty() }

    private fun ebase(d: Doc): Abrechnung? {
        val handel = ebaseHandel(d)
        // Mehrere Umsaetze in einem Text: nicht eindeutig, die Zerlegung liest jeden Beleg einzeln
        if (handel.size != 1) return null
        val titel = handel[0].titel
        val f = handel[0].text
        val richtung = if (titel.endsWith("Verkauf")) Richtung.VERKAUF else Richtung.KAUF
        val start = EB_START.find(f)!!
        val kopf = Regex("""ISIN Anteile Abrechnungskurs(?: Devisenkurs)? Betrag ($ISINRE) (-?$NUM) ($NUM) ($WAEHR)(?: ($NUM))? ($NUM) ($WAEHR)""").find(f) ?: return null
        val isin = kopf.groupValues[1]
        val anteile = kopf.groupValues[2]
        // Vorzeichen der Anteile muss zur Richtung passen
        if (anteile.startsWith("-") != (richtung == Richtung.VERKAUF)) return null
        val stueck = zahl(anteile.removePrefix("-")) ?: return null
        val kurs = zahl(kopf.groupValues[3])
        val kursW = kopf.groupValues[4]
        val brutto = zahl(kopf.groupValues[6]) ?: return null
        // Fremdwaehrung nur bei der Wiederanlage eines Ertrags in der Waehrung des Fonds (ohne Devisenkurs, ohne Entgelte)
        val bW = kopf.groupValues[7]
        if (bW != "EUR" && (titel != "Wiederanlage Fondsertrag" || kopf.groupValues[5].isNotEmpty() || kursW != bW)) return null
        val name = sauber(f.substringAfter("Depotposition ").substringAfter(' ').substringBefore(" Ref. Nr."))
        val datumText = Regex("""Buchungsdatum\s+(\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1)
            ?: Regex("""mit Kursdatum\s+(\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null
        val tag = datum(datumText) ?: return null
        // Entgelte: Summe der belasteten Entgelte, sonst die Posten hinter "zzgl./abzgl. Entgelte" bis zum Betrag der Buchung
        var gebuehr = Regex("""Summe der belasteten Entgelte ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) }
            ?: Regex("""Belastete Entgelte (?:zzgl|abzgl)\. Entgelte Summe ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) }
        if (gebuehr == null) {
            val m = Regex("""(?:zzgl|abzgl)\. Entgelte ((?:(?!Zahlungsbetrag|Summe|Abwicklung).)*)""").find(f)
            gebuehr = if (m != null) Regex("""($NUM) EUR""").findAll(m.groupValues[1]).sumOf { zahl(it.groupValues[1]) ?: return null } else 0.0
        }
        // Steuern beim Verkauf: letzte Zahl unter "Kapitalertragsteuer Solidaritaetszuschlag Kirchensteuer abzgl. Steuern"
        var steuer = 0.0
        val st = Regex("""Kapitalertragsteuer Solidaritätszuschlag Kirchensteuer abzgl\. Steuern ($NUM) EUR ($NUM) EUR ($NUM) EUR ($NUM) EUR""").find(f)
        if (st != null) {
            steuer = zahl(st.groupValues[4]) ?: return null
            val einzeln = (1..3).sumOf { zahl(st.groupValues[it]) ?: return null }
            if (kotlin.math.abs(einzeln - steuer) > 0.02) return null
        }
        // Betrag der Buchung: Zahlungsbetrag aus Ueberweisung, Zahlungsbetrag der Abwicklung oder der Auftragsbetrag in Euro
        val zahlung = Regex("""Zahlungsbetrag aus Überweisung ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) }
            ?: Regex("""(?:^| )Zahlungsbetrag ($NUM) $bW""").find(f)?.let { zahl(it.groupValues[1]) }
            ?: Regex("""Institut Zahlungsbetrag \S+ (.+?) ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[2]) }
            ?: (if (richtung == Richtung.KAUF && bW == "EUR" && start.value.contains(" EUR ")) zahl(Regex("""^($NUM) EUR mit""").find(start.value)?.groupValues?.get(1) ?: return null) else null)
            ?: return null
        if (!geht(richtung, brutto, gebuehr, steuer, zahlung)) return null
        return fertig(Broker.EBASE, Roh(richtung, isin, name, stueck, kurs, kursW, brutto, bW, tag, gebuehr, emptyMap(), steuer))
    }

    // Zerlegt einen Text an den Zeilen, die einen Beleg beginnen. Ein Teil ohne Kern (ISIN o. ae.) wiederholt nur den Kopf einer
    // Folgeseite und gehoert zum vorigen Beleg (vorwaerts: zum naechsten). Null, wenn hoechstens ein Beleg uebrig bleibt.
    internal fun teileAn(d: Doc, start: Regex, kern: Regex, vorwaerts: Boolean = false): List<String>? =
        teileAn(d, { start.containsMatchIn(it) }, { kern.containsMatchIn(it) }, vorwaerts)

    internal fun teileAn(d: Doc, start: (String) -> Boolean, kern: (String) -> Boolean, vorwaerts: Boolean = false): List<String>? {
        val starts = d.zeilen.indices.filter { start(d.zeilen[it]) }
        if (starts.size < 2) return null
        val roh = starts.mapIndexed { i, s ->
            d.zeilen.subList(s, if (i + 1 < starts.size) starts[i + 1] else d.zeilen.size).joinToString("\n")
        }
        val teile = ArrayList<String>()
        var offen = ""
        for (t in roh) {
            when {
                kern(t) -> { teile += if (offen.isEmpty()) t else offen + "\n" + t; offen = "" }
                vorwaerts -> offen = if (offen.isEmpty()) t else offen + "\n" + t
                teile.isNotEmpty() -> teile[teile.size - 1] = teile.last() + "\n" + t
                else -> offen = t
            }
        }
        if (offen.isNotEmpty()) { if (teile.isEmpty()) teile += offen else teile[teile.size - 1] = teile.last() + "\n" + offen }
        return if (teile.size < 2) null else teile
    }

    // ------------------------------------------------------------------ FFB (FIL Fondsbank)

    // Layout A "Fondsabrechnung": je Umsatz zwei Kopfzeilen (Art, Fonds, Betrag, Preis, Anteile / Auftragsnummer, WKN und ISIN, Wechselkurs,
    // Preisdatum), dann Verwahrart mit Ruecknahmepreis, Abrechnungs- oder Auszahlungsbetrag und Posten. Layout B "Steuerliche
    // Informationen (Einzeltransaktion)": Titelzeile mit Datum und Art, danach Beschriftungen mit Werten. Gelesen wird auf dem
    // zusammenhaengenden Text, damit es nicht auf die Zeilenumbrueche der Textgewinnung ankommt. Die Anteile stehen nur mit drei
    // Nachkommastellen im Beleg, daher wird der Preis gegen die Anteile mit passender Toleranz geprueft.
    private val FFB_A = Regex("""(Kauf|Splitkauf|Splittkauf|Verkauf|Wiederanlage|Entgeltbelastung)(?: Betrag)? (.+?) ($NUM) ($WAEHR) ($NUM) ($WAEHR) ([-+]?$NUM) \d{6,12} (?:[A-Z0-9]{6} / ($ISINRE)|($ISINRE) / [A-Z0-9]{6})(?: ($NUM) ($WAEHR))? (\d{2}\.\d{2}\.\d{4})""")
    private val FFB_B = Regex("""(\d{2}\.\d{2}\.\d{4}): (Kauf aus VL-Sparplan|Kauf|Gesamtverkauf|Teilverkauf|Verkauf)(?= Fondsname)""")
    private val FFB_TITEL_A = setOf("Kauf", "Splitkauf", "Splittkauf", "Verkauf", "Wiederanlage", "Entgeltbelastung")

    // Umsaetze des Textes: Art, Layout ("A" oder "B"), Treffer und Text des Umsatzes bis zum naechsten
    private class FfbBlock(val titel: String, val art: String, val treffer: MatchResult, val text: String)

    private fun ffbBloecke(d: Doc): List<FfbBlock> {
        val f = d.flach
        val a = FFB_A.findAllSparsam(f).toList()
        val treffer = a.ifEmpty { FFB_B.findAllSparsam(f).toList() }
        val art = if (a.isNotEmpty()) "A" else "B"
        return treffer.mapIndexed { i, m ->
            FfbBlock(if (art == "A") m.groupValues[1] else m.groupValues[2], art, m, f.substring(m.range.first, if (i + 1 < treffer.size) treffer[i + 1].range.first else f.length))
        }
    }

    private fun ffbHandel(d: Doc) = ffbBloecke(d).filter { b -> if (b.art == "A") b.titel in FFB_TITEL_A else true }

    // Kurswert gegen Anteile mal Preis (in Euro) pruefen; Anteile sind auf drei Stellen gerundet
    private fun ffbPasst(gross: Double, anteile: Double, preis: Double, preisW: String, fx: Double?): Boolean {
        val euro = if (preisW == "EUR") preis else (if (fx != null && fx > 0.0) preis / fx else return false)
        return kotlin.math.abs(anteile * euro - gross) <= 0.03 + gross * (0.0005 / anteile + 0.0002)
    }

    private fun ffb(d: Doc): Abrechnung? {
        val handel = ffbHandel(d)
        if (handel.size != 1 || storno(d)) return null
        val b = handel[0]
        return if (b.art == "A") ffbA(b) else ffbB(b)
    }

    private fun ffbA(b: FfbBlock): Abrechnung? {
        val z = b.treffer
        val f = b.text
        val richtung = if (b.titel == "Verkauf" || b.titel == "Entgeltbelastung") Richtung.VERKAUF else Richtung.KAUF
        val anteileText = z.groupValues[7]
        if (anteileText.startsWith("-") != (richtung == Richtung.VERKAUF)) return null
        val stueck = zahl(anteileText.removePrefix("-").removePrefix("+")) ?: return null
        // Fremdwaehrung nur bei der Wiederanlage eines Ertrags: Betrag und Preis in derselben Waehrung, ohne Entgelte
        val bW = z.groupValues[4]
        if (bW != "EUR" && (b.titel != "Wiederanlage" || z.groupValues[6] != bW)) return null
        val betrag = zahl(z.groupValues[3]) ?: return null
        val isin = z.groupValues[8].ifBlank { z.groupValues[9] }
        val tag = datum(z.groupValues[12]) ?: return null
        val fx = z.groupValues[10].takeIf { it.isNotBlank() }?.let { zahl(it) }
        val rp = Regex("""(?:Girosammelverwahrung|Wertpapierrechnung|Sammelverwahrung|Sonderverwahrung)\b[^0-9]*? ($NUM) ($WAEHR)""").find(f) ?: return null
        val preis = zahl(rp.groupValues[1]) ?: return null
        val gesamt = Regex("""(?:Abrechnungsbetrag|Auszahlungsbetrag) ($NUM) $bW""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        var gebuehr = 0.0
        for (m in Regex("""(?:Ausgabeaufschlag / Provision \(\s*[^)]*\)|ETF Transaktionskosten FFB|Additional Trading Costs|Transaktionskosten|Depotführungsentgelt(?: \d{4})?|Verwahrentgelt[\p{L} ]*?(?: \d{4})?) ($NUM) EUR""").findAllSparsam(f)) gebuehr += zahl(m.groupValues[1]) ?: return null
        var steuer = 0.0
        for (m in Regex("""abgeführte[rn]? (?:Kapitalertragsteuer|Solidaritätszuschlag|Kirchensteuer) ($NUM) EUR""").findAllSparsam(f)) steuer += zahl(m.groupValues[1]) ?: return null
        val brutto = if (richtung == Richtung.KAUF) gesamt - gebuehr else betrag
        if (!geht(richtung, brutto, gebuehr, steuer, gesamt)) return null
        if (!ffbPasst(brutto, stueck, preis, rp.groupValues[2], if (bW == "EUR") fx else 1.0)) return null
        if (bW != "EUR" && rp.groupValues[2] != bW) return null
        return fertig(Broker.FFB, Roh(richtung, isin, sauber(z.groupValues[2]), stueck, null, null, brutto, bW, tag, gebuehr, emptyMap(), steuer))
    }

    private fun ffbB(b: FfbBlock): Abrechnung? {
        val f = b.text
        val richtung = if (b.titel.contains("verkauf", ignoreCase = true)) Richtung.VERKAUF else Richtung.KAUF
        val tag = datum(b.treffer.groupValues[1]) ?: return null
        val fn = Regex("""Fondsname \(WKN / ISIN\) (.+?) \(([A-Z0-9]{6}) / ($ISINRE)\)""").find(f) ?: return null
        val stueck = Regex("""(?:^| )Anteile ($NUM)(?= |$)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val pm = Regex("""Abrechnungspreis ($NUM) ($WAEHR)""").find(f) ?: return null
        val preis = zahl(pm.groupValues[1]) ?: return null
        val bm = Regex("""Abrechnungsbetrag ($NUM) EUR \((inkl|exkl)\. Kosten\)""").find(f) ?: return null
        val betrag = zahl(bm.groupValues[1]) ?: return null
        val fx = Regex("""Devisenkurs ($NUM)""").find(f)?.let { zahl(it.groupValues[1]) }
        val entgelt = Regex("""(?:^| )Entgelt ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) } ?: 0.0
        val aufschlag = Regex("""Ausgabeaufschlag in EUR ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) } ?: 0.0
        val steuer = Regex("""Abgeführte Steuern gesamt ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) } ?: 0.0
        val gebuehr = entgelt + aufschlag
        val brutto = if (richtung == Richtung.KAUF) {
            if (bm.groupValues[2] != "inkl") return null
            betrag - gebuehr
        } else betrag + steuer
        if (richtung == Richtung.KAUF && steuer != 0.0) return null
        if (!ffbPasst(brutto, stueck, preis, pm.groupValues[2], fx)) return null
        return fertig(Broker.FFB, Roh(richtung, fn.groupValues[3], sauber(fn.groupValues[1]), stueck, null, null, brutto, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ Fondsdepot Bank

    // Depotabrechnung je Fonds mit den Angaben "Fondsbezeichnung:" und "ISIN/WKN:" und je Umsatz einer Zeile mit Art, Anlage- oder
    // Abrechnungsbetrag, Wertermittlungstag, Preis und Anteilen, gefolgt von Entgelt, Ausgabeaufschlag und Einzahlbetrag. Beim Verkauf
    // folgen Abrechnungsbetrag, Steuern, Entgelt und "Verbleibende Gutschrift". Ein Tausch gilt als Verkauf und Kauf. Gelesen wird auf
    // dem zusammenhaengenden Text.
    private val FD_ZEILE = Regex("""(Kauf|Verkauf|Wiederanlage|Gebührenverkauf) ($NUM) EUR (\d{2}\.\d{2}\.\d{4}) ($NUM) ($WAEHR) ([+-]$NUM) """)
    private val FD_FREMD = "(?-i:(?!EUR)[A-Z]{3})"

    private class FdBlock(val titel: String, val isin: String?, val name: String, val treffer: MatchResult, val text: String)

    private fun fdBloecke(d: Doc): List<FdBlock> {
        val f = d.flach
        val treffer = FD_ZEILE.findAllSparsam(f).toList()
        return treffer.mapIndexed { i, m ->
            val davor = f.substring(0, m.range.first)
            val isin = Regex("""ISIN/WKN: ($ISINRE)/""").findAllSparsam(davor).lastOrNull()?.groupValues?.get(1)
            val name = Regex("""Fondsbezeichnung: (.+?) ISIN/WKN:""").findAllSparsam(davor).lastOrNull()?.groupValues?.get(1)?.let { sauber(it) } ?: ""
            // Text des Umsatzes bis zum naechsten, hoechstens bis zur Kopfzeile des naechsten Fonds
            val ende = if (i + 1 < treffer.size) treffer[i + 1].range.first else f.length
            val text = f.substring(m.range.last + 1, ende).substringBefore("Fondsbezeichnung:").substringBefore("ISIN/WKN:")
            FdBlock(m.groupValues[1], isin, name, m, text)
        }
    }

    private fun fondsdepotTeile(d: Doc): List<String>? =
        fdBloecke(d).map { "Fondsbezeichnung: ${it.name} ISIN/WKN: ${it.isin ?: ""}/XXXXXX ${it.treffer.value}${it.text}" }.takeIf { it.size >= 2 }

    private fun fondsdepot(d: Doc): Abrechnung? {
        val bloecke = fdBloecke(d)
        if (bloecke.size != 1 || storno(d)) return null
        val b = bloecke[0]
        val isin = b.isin ?: return null
        val z = b.treffer
        val richtung = if (b.titel == "Verkauf" || b.titel == "Gebührenverkauf") Richtung.VERKAUF else Richtung.KAUF
        val anteileText = z.groupValues[6]
        if (anteileText.startsWith("-") != (richtung == Richtung.VERKAUF)) return null
        val stueck = zahl(anteileText.drop(1)) ?: return null
        val anlage = zahl(z.groupValues[2]) ?: return null
        val tag = datum(z.groupValues[3]) ?: return null
        val preis = zahl(z.groupValues[4]) ?: return null
        val preisW = z.groupValues[5]
        val rest = b.text
        val gebuehr: Double
        val steuer: Double
        val brutto: Double
        val betrag: Double
        val fx: Double?
        if (richtung == Richtung.KAUF) {
            // Entgelt [Waehrungsbetrag] Ausgabeaufschlag Bestand alt, dann Einzahlbetrag [Devisenkurs] [Rabatt] Bestand neu
            val m = Regex("""^(?:[\p{L}]+(?: [\p{L}]+)* )?(-?$NUM) EUR (?:($NUM) ($WAEHR) )?($NUM) EUR $NUM ($NUM) EUR(?: ($NUM) ($FD_FREMD))?(?: \d+ ?%)? $NUM""").find(rest) ?: return null
            val entgelt = zahl(m.groupValues[1])?.let { kotlin.math.abs(it) } ?: return null
            val aufschlag = zahl(m.groupValues[4]) ?: return null
            betrag = zahl(m.groupValues[5]) ?: return null
            fx = m.groupValues[6].takeIf { it.isNotBlank() }?.let { zahl(it) }
            brutto = anlage - aufschlag
            gebuehr = entgelt + aufschlag
            steuer = 0.0
        } else {
            val i0 = rest.indexOf("Abrechnungsbetrag")
            val i1 = rest.indexOf("Verbleibende Gutschrift")
            if (i0 < 0 || i1 <= i0) return null
            fun euro(s: String): Double? = Regex("""-?($NUM) EUR\s*$""").find(s)?.let { zahl(it.groupValues[1]) }
            brutto = euro(rest.substring(i0, rest.indexOf(" EUR", i0) + 4)) ?: return null
            if (kotlin.math.abs(brutto - anlage) > 0.02) return null
            betrag = euro(rest.substring(i1).trimEnd().let { it.substring(0, (Regex("""EUR""").find(it)?.range?.last ?: return null) + 1) }) ?: return null
            // Posten dazwischen: Steuern mit Namen, alles Uebrige (Entgelte) als Gebuehr
            var s = 0.0
            var restBetraege = 0.0
            val mitte = rest.substring(rest.indexOf(" EUR", i0) + 4, i1)
            // Bei Fremdwaehrung steht je Posten "<Betrag> USD <Betrag> EUR": zaehlt der Betrag in Euro
            val posten = Regex("""(.*?)(?: -?$NUM $FD_FREMD)? -?($NUM) EUR""")
            var gesamtPosten = 0.0
            for (p in posten.findAll(mitte)) {
                val v = zahl(p.groupValues[2]) ?: return null
                gesamtPosten += v
                if (Regex("""steuer|Solidarit""", RegexOption.IGNORE_CASE).containsMatchIn(p.groupValues[1])) s += v else restBetraege += v
            }
            if (restBetraege > 0.0 && !Regex("""entgelt|gebühr|provision""", RegexOption.IGNORE_CASE).containsMatchIn(mitte)) return null
            gebuehr = restBetraege
            steuer = s
            fx = Regex("""($NUM) $FD_FREMD""").findAll(rest.substring(0, i0)).lastOrNull()?.let { zahl(it.groupValues[1]) }
        }
        if (preisW != "EUR" && fx == null) return null
        if (!ffbPasst(anlage, stueck, preis, preisW, fx)) return null
        if (!geht(richtung, brutto, gebuehr, steuer, betrag)) return null
        return fertig(Broker.FONDSDEPOT, Roh(richtung, isin, b.name, stueck, null, null, brutto, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ Erste Bank und Sparkassen (Oesterreich)

    private val MONATE = listOf("januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember")

    // Datum als "21.07.2009", "17.2.2021" oder "21. Juli 2009"
    internal fun datumFlex(s: String): java.time.LocalDate? {
        Regex("""(\d{1,2})\.\s*(\d{1,2})\.\s*(\d{4})""").find(s)?.let {
            return runCatching { java.time.LocalDate.of(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt()) }.getOrNull()
        }
        val m = Regex("""(\d{1,2})\.\s*([A-Za-zäÄ]+)\s+(\d{4})""").find(s) ?: return null
        val monat = MONATE.indexOf(m.groupValues[2].lowercase()) + 1
        if (monat == 0) return null
        return runCatching { java.time.LocalDate.of(m.groupValues[3].toInt(), monat, m.groupValues[1].toInt()) }.getOrNull()
    }

    private const val AT_NUM = """(?:$NUM|\d{1,3}(?:\.\d{3})*,--|\d+,--)"""
    private fun atZahl(s: String): Double? = zahl(s.replace(",--", ",00").removePrefix("-"))

    private val ERSTE_FEE = "Tradinggebühren|WP-Kommission|Kommission|Provision|Fremdspesen|Spesen|Börsegebühr|Handelsgebühr|Gebühr"
    private val ERSTE_TAX = "KESt(?: II)?|Kapitalertragsteuer|Steuer"

    private fun erste(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d)) return null
        if (Regex("""WERTPAPIERBESTÄTIGUNG""").containsMatchIn(f)) return if (Regex("""WERTPAPIERBESTÄTIGUNG""").findAllSparsam(f).count() == 1) ersteBestaetigung(f) else null
        // Mehrere Auftraege in einem Text sind nicht eindeutig
        return if (Regex("""Schlusstag:""").findAllSparsam(f).count() == 1) ersteSparkasse(f) else null
    }

    // "WERTPAPIERBESTÄTIGUNG / IHR KAUF" (ecetra, Erste Bank Gruppe): Beschriftungen mit Doppelpunkt, Vorzeichen hinter dem Betrag
    private fun ersteBestaetigung(f: String): Abrechnung? {
        val richtung = if (Regex("""IHR (KAUF|VERKAUF)""").find(f)?.groupValues?.get(1) == "VERKAUF") Richtung.VERKAUF
            else if (Regex("""IHR KAUF""").containsMatchIn(f)) Richtung.KAUF else return null
        val isin = Regex("""WP-Kenn-Nr\.\s*:\s*($ISINRE)""").find(f)?.groupValues?.get(1) ?: return null
        val stueck = Regex("""Stück:\s*($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val kw = Regex("""Kurswert:\s*EUR\s*($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val gesamt = Regex("""Gesamtbetrag:\s*EUR\s*($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val preis = Regex("""Preis:\s*EUR\s*($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val nav = Regex("""NAV:\s*EUR\s*($NUM)""").find(f)?.let { zahl(it.groupValues[1]) }
        // Der Kurswert folgt dem Preis (mit Ausgabeaufschlag) oder dem NAV (Aufschlag steht dann bei den Posten)
        val tol = maxOf(0.06, 0.004 * kw)
        val nachPreis = kotlin.math.abs(stueck * preis - kw) <= tol
        val nachNav = nav != null && kotlin.math.abs(stueck * nav - kw) <= tol
        if (!nachPreis && !nachNav) return null
        val tag = datumFlex(Regex("""Ausführungsdatum:\s*(\d{1,2}\.\s*(?:\d{1,2}\.|[A-Za-zäÄ]+)\s*\d{4})""").find(f)?.groupValues?.get(1) ?: Regex("""Handelstag:\s*(.{6,20}?\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        var gebuehr = 0.0
        var steuer = 0.0
        val gesehen = HashSet<String>()
        for (m in Regex("""(?<![\p{L}])($ERSTE_FEE|$ERSTE_TAX):?\s*EUR\s*($NUM)(-?)""").findAllSparsam(f)) {
            if (!gesehen.add(m.groupValues[1])) continue
            val v = zahl(m.groupValues[2]) ?: return null
            val kosten = if ((m.groupValues[3] == "-") == (richtung == Richtung.VERKAUF)) v else -v
            if (Regex("""^(?:$ERSTE_TAX)$""").matches(m.groupValues[1])) steuer += kosten else gebuehr += kosten
        }
        // Steuern bei einem Kauf sind nicht eindeutig zu deuten: nicht lesen
        if (gebuehr < -0.005 || (richtung == Richtung.KAUF && steuer != 0.0)) return null
        var brutto = kw
        if (nav != null && !nachNav && richtung == Richtung.KAUF && nav < preis) {
            val aufschlag = kotlin.math.round(stueck * (preis - nav) * 100.0) / 100.0
            if (aufschlag > 0.005 && aufschlag <= 0.08 * kw) { brutto = kw - aufschlag; gebuehr += aufschlag }
        }
        if (!geht(richtung, kw, gebuehr - (kw - brutto), steuer, gesamt)) return null
        val name = Regex("""Wertpapier:\s*(.+?)(?:\s+(?:$ERSTE_FEE|$ERSTE_TAX|WP-Kenn|Gesamtbetrag|Kurswert)\b|$)""").find(f)?.groupValues?.get(1)?.let { sauber(it) } ?: isin
        return fertig(Broker.ERSTE, Roh(richtung, isin, name, stueck, null, null, brutto, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // Sparkassen-Layout: "Kauf Marktplatz", "Ihr Auftrag vom ...", Zeile "<Anzahl> STK <Kurs> EUR <Kurswert> EUR", "Einmalige Kosten", "Zu Lasten ... Betrag EUR"
    private fun ersteSparkasse(f: String): Abrechnung? {
        val t = Regex("""\b(Kauf|Verkauf)\s+(?:Marktplatz|börslich|außerbörslich|Kapitalmaßnahme)""").find(f) ?: return null
        val richtung = if (t.groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val ik = Regex("""Auftragsnummer\s+\S+\s+($ISINRE)\s+(.+?)\s+(?:Kupon|Limit|Börse|Marktplatz|Nominale|Währung|Ausführungszeit)""").find(f) ?: return null
        val isin = ik.groupValues[1]
        val tag = datum(Regex("""Schlusstag:\s*(\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        val stueck: Double
        val kurswert: Double
        val kursW: String
        val kurs: Double
        val q1 = Regex("""($NUM) STK ($NUM) ($WAEHR) ($NUM) ($WAEHR)""").find(f)
        val q2 = Regex("""\bSTK\s+($NUM)\s+($WAEHR)\s+($NUM)(?:\s+[A-Za-z]+(?: [A-Za-z]+)?)?\s+($NUM)\s+($WAEHR)""").find(f)
        if (q1 != null) {
            stueck = zahl(q1.groupValues[1]) ?: return null; kurs = zahl(q1.groupValues[2]) ?: return null
            kursW = q1.groupValues[3]; kurswert = zahl(q1.groupValues[4]) ?: return null
            if (q1.groupValues[5] != kursW) return null
        } else if (q2 != null) {
            stueck = zahl(q2.groupValues[1]) ?: return null; kursW = q2.groupValues[2]; kurs = zahl(q2.groupValues[3]) ?: return null
            kurswert = zahl(q2.groupValues[4]) ?: return null
            if (q2.groupValues[5] != kursW) return null
        } else return null
        if (kotlin.math.abs(stueck * kurs - kurswert) > maxOf(0.06, 0.004 * kurswert)) return null
        // Fremdwaehrung: umgerechneter Kurswert in Euro
        val euro = if (kursW == "EUR") kurswert else Regex("""Umgerechneter Kurswert\s+($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val kosten = Regex("""Einmalige Kosten\s+($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) }
        var gebuehr = kosten ?: 0.0
        var steuer = 0.0
        if (kosten == null) {
            // Posten der Form "<Beschriftung> <Betrag>- EUR" (Minus oder Plus hinter dem Betrag), etwa Spesen, KESt auf Kursgewinne, Gesamtkosten
            val fen = f.substring(t.range.last)
            val gesehen = HashSet<String>()
            for (m in Regex("""(Inl\. WP - Spesen|Gesamtkosten und -gebühren|KESt auf Kursgewinne|KESt)\s+($NUM)([+-]?)\s+EUR""").findAll(fen)) {
                if (!gesehen.add(m.groupValues[1])) continue
                val v = zahl(m.groupValues[2]) ?: return null
                if (m.groupValues[1].startsWith("KESt")) steuer += v else gebuehr += v
            }
        }
        val summe = Regex("""Zu (Lasten|Gunsten)\s+\S+\s+\d{2}\.\d{2}\.\d{4}\s+($NUM)\s+EUR""").find(f) ?: return null
        if ((summe.groupValues[1] == "Lasten") != (richtung == Richtung.KAUF)) return null
        val gesamt = zahl(summe.groupValues[2]) ?: return null
        if (!geht(richtung, euro, gebuehr, steuer, gesamt)) return null
        return fertig(Broker.ERSTE, Roh(richtung, isin, sauber(ik.groupValues[2]), stueck, kurs, kursW, euro, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ DADAT Bank (Bankhaus Schelhammer & Schattera, Schelhammer Capital Bank)

    private fun dadat(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d)) return null
        return if (Regex("""Geschäftsart:\s*(?:Kauf|Verkauf)""").containsMatchIn(f)) dadatAuskunft(f) else dadatBuchung(f)
    }

    // "Abrechnungsauskunft": Geschaeftsart, Zugang/Abgang in Stueck, Titel mit ISIN, Kurs, Kurswert und Zu Lasten/Gunsten
    private fun dadatAuskunft(f: String): Abrechnung? {
        val richtung = if (Regex("""Geschäftsart:\s*Kauf""").containsMatchIn(f)) Richtung.KAUF else Richtung.VERKAUF
        val stueck = Regex("""(?:Zugang|Abgang):\s*($NUM)\s*Stk""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val tm = Regex("""Titel:\s*($ISINRE)\s+(.+?)\s+(?:Kurs:|Handelsplatz:)""").find(f) ?: return null
        val kurs = Regex("""\bKurs:\s*($NUM)\s*EUR""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val kw = Regex("""Kurswert:\s*-?\s*($AT_NUM)\s*EUR""").find(f)?.let { atZahl(it.groupValues[1]) } ?: return null
        val tag = datumFlex(Regex("""Schlusstag:\s*(\d{1,2}\.\d{1,2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        val summe = Regex("""Zu (Lasten|Gunsten)\s+.+?\s-?($AT_NUM)\s*EUR""").find(f) ?: return null
        if ((summe.groupValues[1] == "Lasten") != (richtung == Richtung.KAUF)) return null
        val gesamt = atZahl(summe.groupValues[2]) ?: return null
        if (kotlin.math.abs(stueck * kurs - kw) > maxOf(0.06, 0.004 * kw)) return null
        // Ohne ausgewiesene Posten muss der Kurswert dem Betrag entsprechen
        if (!geht(richtung, kw, 0.0, 0.0, gesamt)) return null
        return fertig(Broker.DADAT, Roh(richtung, tm.groupValues[1], sauber(tm.groupValues[2]), stueck, kurs, "EUR", kw, "EUR", tag))
    }

    // "Buchungsbestaetigung": "Kauf Depot <Nummer> ISIN <ISIN> <Name> <Anzahl> STK Kurs <Kurs> Kurswert -<Betrag> EUR", danach Handelsspesen
    private fun dadatBuchung(f: String): Abrechnung? {
        val bm = Regex("""(Kauf|Verkauf)\s+Depot\s+\S+\s+ISIN\s+($ISINRE)\s+(.+?)\s+($NUM)\s+STK\s+Kurs\s+($NUM)\s+Kurswert\s+-?($NUM)\s+EUR""").find(f) ?: return null
        val richtung = if (bm.groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val stueck = zahl(bm.groupValues[4]) ?: return null
        val kurs = zahl(bm.groupValues[5]) ?: return null
        val kw = zahl(bm.groupValues[6]) ?: return null
        val gesamt = Regex("""Betrag in EUR\s+-?($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val tag = datum(Regex("""Buchungsdatum:\s*(\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        if (kotlin.math.abs(stueck * kurs - kw) > maxOf(0.06, 0.004 * kw)) return null
        var gebuehr = 0.0
        var steuer = 0.0
        val rest = f.substring(bm.range.last)
        val gesehen = HashSet<String>()
        for (m in Regex("""(DADAT Handelsspesen|Handelsspesen|Clearing Gebühr|Spesen|KEST)\s+-?($NUM)\s+EUR""").findAllSparsam(rest)) {
            if (!gesehen.add(m.groupValues[1])) continue
            val v = zahl(m.groupValues[2]) ?: return null
            if (m.groupValues[1] == "KEST") steuer += v else gebuehr += v
        }
        if (!geht(richtung, kw, gebuehr, steuer, gesamt)) return null
        return fertig(Broker.DADAT, Roh(richtung, bm.groupValues[2], sauber(bm.groupValues[3]), stueck, kurs, "EUR", kw, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ Commerzbank

    // Die Belege setzen Woerter mit Leerzeichen zwischen den Buchstaben (Wortgrenzen gehen dabei verloren), andere Fassungen liefern jedes
    // Wort einzeln. Gelesen wird deshalb auf dem Text ohne jedes Leerzeichen; nur die WKN wird ueber die Woerter des Textes gefunden.
    // Der Beleg nennt nur die WKN, keine ISIN: ohne ISIN im Text gilt die WKN als Kennung (die App sucht Wertpapiere auch ueber die
    // WKN). Der Betrag der Buchung steht vor Steuern.
    internal fun kompakt(s: String) = s.filter { !it.isWhitespace() }

    private val CB_POSTEN = Regex("""(?:\d+(?:,\d+)?%)?([A-Za-zäöüÄÖÜß\-.]+):($WAEHR)($NUM)(-?)""")
    private val CB_ENTGELT = setOf("Provision", "Gesamtprovision", "Minimumprovision", "Sockelbetrag")

    private fun commerz(d: Doc): Abrechnung? {
        val k = kompakt(d.flach)
        if (k.contains("Storno", ignoreCase = true)) return null
        val titel = Regex("""Wertpapier(ver)?kauf""").findAllSparsam(k).toList()
        if (titel.size != 1) return null
        val richtung = if (titel[0].groupValues[1].isEmpty()) Richtung.KAUF else Richtung.VERKAUF
        val tag = datum(Regex("""Geschäftstag:(\d{2}\.\d{2}\.\d{4})""").find(k)?.groupValues?.get(1) ?: return null) ?: return null
        // Name und WKN: Bereich unter "Wertpapier-Bezeichnung Wertpapierkennnummer"; die WKN ist das erste Wort mit sechs Zeichen und
        // einer Ziffer, das in diesem Bereich steht
        val kopf = Regex("""Wertpapier-BezeichnungWertpapierkennnummer(.+?)(?:Nennwert|IhreOrder|Handelszeit)""").find(k) ?: return null
        val bereich = kopf.groupValues[1]
        // Steht die WKN am Ende der Namenszeile (auch bei Buchstaben mit Leerzeichen), sind das die letzten sechs Zeichen der Zeile
        val wknForm = Regex("""(?=[A-Z0-9]*\d)[A-Z0-9]{6}""")
        val kz = d.zeilen.map { kompakt(it) }
        val hi = kz.indexOfFirst { it.startsWith("Wertpapier-Bezeichnung") && it.endsWith("Wertpapierkennnummer") }
        val zeileWkn = if (hi >= 0) kz.getOrNull(hi + 1)?.takeIf { it.length > 6 && wknForm.matches(it.takeLast(6)) } else null
        val wkn = zeileWkn?.takeLast(6) ?: d.flach.split(' ').firstOrNull { wknForm.matches(it) && bereich.contains(it) } ?: return null
        val isinImText = Regex("""ISIN[:\s]*($ISINRE)""").find(d.flach)?.groupValues?.get(1)
        val kennung = isinImText ?: wkn
        // Ist der gesperrte Satz schon beim Lesen entsperrt ("SAP SE 716460"), traegt die Zeile die Wortgrenzen selbst
        val nameZeile = if (zeileWkn != null) d.zeilen.getOrNull(hi + 1)?.takeIf { it.endsWith(" $wkn") }
            ?.substringBeforeLast(" $wkn")?.trim()?.takeIf { it.contains(' ') } else null
        val name = nameZeile ?:(zeileWkn?.dropLast(6) ?: bereich.substringBefore(wkn)).replace(Regex("""(?<=[a-zäöü])(?=[A-Z])"""), " ").ifBlank { kennung }
        // Stueck, Kurs und Kurswert: "St.<Anzahl><Waehrung><Kurs>" oder bei Teilausfuehrungen die Summenzeile
        val summe = Regex("""SummeSt\.($NUM)($WAEHR)($NUM)($WAEHR)($NUM)""").find(k)
        val stueck: Double
        val waehrung: String
        val kurs: Double?
        val kw: Double
        if (summe != null) {
            if (summe.groupValues[2] != summe.groupValues[4]) return null
            stueck = zahl(summe.groupValues[1]) ?: return null
            waehrung = summe.groupValues[2]
            kurs = null
            kw = zahl(summe.groupValues[5]) ?: return null
        } else {
            val einzel = Regex("""St\.($NUM)($WAEHR)($NUM)(?:Netto)?(?=Kurswert:|Eigene|Fremde|IBAN|Nennwert)""").findAllSparsam(k).toList()
            val kwm = Regex("""Kurswert:($WAEHR)($NUM)""").find(k) ?: return null
            if (einzel.size != 1) return null
            if (kwm.groupValues[1] != einzel[0].groupValues[2]) return null
            stueck = zahl(einzel[0].groupValues[1]) ?: return null
            waehrung = einzel[0].groupValues[2]
            kurs = zahl(einzel[0].groupValues[3]) ?: return null
            kw = zahl(kwm.groupValues[2]) ?: return null
        }
        // Buchungsbetrag steht hinter "Zu Ihren Lasten/Gunsten vor Steuern": Waehrung, Valuta, Waehrung, Betrag
        val buchung = Regex("""ZuIhren(Lasten|Gunsten)vorSteuern.*?($WAEHR)\d{2}\.\d{2}\.\d{4}($WAEHR)($NUM)""").find(k) ?: return null
        if ((buchung.groupValues[1] == "Lasten") != (richtung == Richtung.KAUF) || buchung.groupValues[3] != waehrung) return null
        val betrag = zahl(buchung.groupValues[4]) ?: return null
        // Posten zwischen Kurswert und Buchungszeile; "Summe Entgelte" und "Summe Kosten" ersetzen ihre Einzelposten
        val postenStart = summe?.range?.last?.plus(1) ?: k.indexOf("Kurswert:").takeIf { it >= 0 } ?: 0
        if (postenStart > buchung.range.first) return null
        val postenText = k.substring(postenStart, buchung.range.first).replace("EigeneEntgelte", "|").replace("FremdeKosten", "|")
        var summeEntgelte: Double? = null
        var summeKosten: Double? = null
        var entgelte = 0.0
        var kosten = 0.0
        for (m in CB_POSTEN.findAllSparsam(postenText)) {
            val label = m.groupValues[1]
            if (label == "Kurswert") continue
            if (m.groupValues[2] != waehrung) return null
            val v = zahl(m.groupValues[3]) ?: return null
            when {
                label == "SummeEntgelte" -> summeEntgelte = v
                label == "SummeKosten" -> summeKosten = v
                label in CB_ENTGELT -> entgelte += v
                else -> kosten += v
            }
        }
        val gebuehr = (summeEntgelte ?: entgelte) + (summeKosten ?: kosten)
        if (!geht(richtung, kw, gebuehr, 0.0, betrag)) return null
        // Ausgabeaufschlag im Kurswert (Fonds): Satz in Prozent des Kurswerts samt Aufschlag
        var brutto = kw
        var davon = 0.0
        if (richtung == Richtung.KAUF) {
            val p = Regex("""Kurswertsind($NUM)%Ausgabeaufschlag""").find(k)?.let { zahl(it.groupValues[1]) }
            if (p != null && p > 0.0 && p < 10.0) {
                davon = kotlin.math.round(kw * p / (100.0 + p) * 100.0) / 100.0
                brutto = kw - davon
            }
        }
        val fee = gebuehr + davon
        return fertig(
            Broker.COMMERZBANK,
            Roh(richtung, kennung, name, stueck, null, null, brutto, waehrung, tag, if (waehrung == "EUR") fee else 0.0, if (waehrung == "EUR") emptyMap() else mapOf(waehrung to fee), 0.0),
        )
    }

    // ------------------------------------------------------------------ Degiro (Transaktionsuebersicht)

    // Die Transaktionsuebersicht listet je Geschaeft eine Zeile: "TT-MM-JJJJ HH:MM PRODUKT ISIN Boerse Anzahl Kurs Wert in
    // Lokalwaehrung Wert [Wechselkurs] Gebuehr Gesamt". Die Waehrung steht je nach Sprache vor oder hinter dem Betrag. Gelesen wird
    // nur, wenn Kurs mal Anzahl, Wechselkurs und Summe aufgehen; die Spaltentitel in den vielen Sprachen sind dafuer ohne Belang.
    // Kontoauszuege (Beschreibung statt Boerse und Anzahl) haben ein anderes Muster und werden nicht gelesen.
    private val DG_ZEILE = Regex("""^(\d{2}-\d{2}-\d{4})\s+\d{2}:\d{2}\s+(.+?)\s+($ISINRE)\s+((?:[A-Z][A-Z0-9]{1,4}\s+){1,3}-?\d+(?:[.,]\d+)?\s+.*)$""")
    private val DG_ZAHL = Regex("-?$NUM")
    private val DG_WAEHR = Regex(WAEHR)

    private val DG_START = Regex("""(?=\b\d{2}-\d{2}-\d{4} \d{2}:\d{2} )""")

    // Zeilen aus dem zusammenhaengenden Text, damit es nicht auf die Zeilenumbrueche der Textgewinnung ankommt
    internal fun degiroZeilen(d: Doc): List<String> = d.flach.split(DG_START).map { it.trim() }.filter { DG_ZEILE.containsMatchIn(it) }

    private fun degiro(d: Doc): Abrechnung? {
        val zeilen = degiroZeilen(d)
        if (zeilen.size != 1) return null
        // Englische und Schweizer Schreibweise (1,082.50 und 1'275.15) in die deutsche bringen
        val zeile = BrokerPdfFormate.englischNachDeutsch(zeilen[0].replace(Regex("""(?<=\d)'(?=\d)"""), ""))
        val m = DG_ZEILE.find(zeile) ?: return null
        val tag = runCatching { LocalDate.parse(m.groupValues[1].split('-').reversed().joinToString("-")) }.getOrNull() ?: return null
        val tokens = m.groupValues[4].split(" ").filter { it.isNotEmpty() }
        // Boersenkuerzel (Grossbuchstaben), dann die Anzahl
        var i = 0
        while (i < tokens.size && !DG_ZAHL.matches(tokens[i])) i++
        if (i >= tokens.size) return null
        val menge = zahlMitVorzeichen(tokens[i]) ?: return null
        val rest = tokens.drop(i + 1)
        if (rest.isEmpty()) return null
        val vorn = DG_WAEHR.matches(rest[0])
        val betraege = ArrayList<Pair<String, Double>>()
        val lose = ArrayList<Double>()
        var k = 0
        while (k < rest.size) {
            val t = rest[k]
            val n = rest.getOrNull(k + 1)
            if (vorn && DG_WAEHR.matches(t) && n != null && DG_ZAHL.matches(n)) { betraege += t to (zahlMitVorzeichen(n) ?: return null); k += 2 }
            else if (!vorn && DG_ZAHL.matches(t) && n != null && DG_WAEHR.matches(n)) { betraege += n to (zahlMitVorzeichen(t) ?: return null); k += 2 }
            else if (DG_ZAHL.matches(t)) { lose += zahlMitVorzeichen(t) ?: return null; k++ }
            else break
        }
        if (menge == 0.0 || betraege.size < 2) return null
        // Kurs, Wert in Lokalwaehrung, Wert, Gebuehr, Gesamt. Ohne Gebuehrenspalte (vier Betraege) ist Gesamt gleich Wert.
        // Neuere Uebersichten nennen die Waehrung nur bei Kurs und Lokalwert; Wert, Gebuehren und Gesamt stehen dann als blosse
        // Zahlen. Das gilt nur ohne Wechselkurs (Wert gleich Lokalwert), weil die Kontowaehrung sonst nicht im Beleg steht.
        val kursW = betraege[0].first
        val kurs = betraege[0].second
        val lokalW = betraege[1].first
        val lokal = betraege[1].second
        val wertW: String
        val wert: Double
        val gebuehr: Double
        val gesamt: Double
        var fx = lose.firstOrNull()
        if (betraege.size == 2) {
            if (lose.size < 2 || kursW != lokalW) return null
            wertW = lokalW
            wert = lose[0]
            gesamt = lose.last()
            gebuehr = lose.subList(1, lose.size - 1).sum()
            if (kotlin.math.abs(kotlin.math.abs(lokal) - kotlin.math.abs(wert)) > 0.02) return null
            fx = null
        } else {
            if ((betraege.size != 5 && betraege.size != 4) || lose.size > 1) return null
            wertW = betraege[2].first
            wert = betraege[2].second
            gebuehr = if (betraege.size == 5) betraege[3].second else 0.0
            if (betraege.size == 5 && betraege[3].first != wertW) return null
            gesamt = betraege.last().second
            if (betraege.last().first != wertW || kursW != lokalW) return null
        }
        // Kauf: Wert negativ, Verkauf: Wert positiv; Kosten sind negativ
        if ((menge > 0) != (wert < 0) || (menge > 0) != (lokal < 0) || gebuehr > 0.0) return null
        if (kotlin.math.abs(kotlin.math.abs(menge) * kurs - kotlin.math.abs(lokal)) > 0.02 + 0.002 * kotlin.math.abs(lokal)) return null
        if (kotlin.math.abs(wert + gebuehr - gesamt) > 0.02) return null
        if (lokalW == wertW) {
            if (kotlin.math.abs(kotlin.math.abs(lokal) - kotlin.math.abs(wert)) > 0.02) return null
        } else {
            if (fx == null || fx <= 0.0) return null
            if (kotlin.math.abs(kotlin.math.abs(lokal) / fx - kotlin.math.abs(wert)) > 0.02 + 0.005 * kotlin.math.abs(wert)) return null
        }
        val richtung = if (menge > 0) Richtung.KAUF else Richtung.VERKAUF
        val kosten = kotlin.math.abs(gebuehr)
        return fertig(
            Broker.DEGIRO,
            Roh(richtung, m.groupValues[3], sauber(m.groupValues[2]), kotlin.math.abs(menge), kurs, kursW, kotlin.math.abs(wert), wertW, tag,
                if (wertW == "EUR") kosten else 0.0, if (wertW == "EUR") emptyMap() else mapOf(wertW to kosten)),
        )
    }

    private fun zahlMitVorzeichen(s: String): Double? = zahl(s.removePrefix("-"))?.let { if (s.startsWith("-")) -it else it }

    // ------------------------------------------------------------------ Peaks

    // Uebersicht "Deine Transaktionen in dieser Periode": je Zeile Datum, Zeit, Typ, Fonds, ISIN, Boerse, Prozent, Anzahl, Kurs und
    // Betrag in Euro. Ueber der Tabelle steht die Art (Kosten, Auszahlung Dividenden, Wechselgeld). Bei Kosten verkauft Peaks Anteile
    // und behaelt den Erloes als Gebuehr. Zeilen vom Typ "Unbekannt" werden nicht gelesen.
    private val PK_ZEILE = Regex("""(\d{2}-\d{2}-\d{4}) (\d{2}:\d{2}) (Kauf|Verkauf|Unbekannt) (.+?) ($ISINRE) (.+?) -?\d+(?:[.,]\d+)? (-?[\d.,]+) (-?[\d.,]+) (-?[\d.,]+)(?= |$)""")

    // Zeilen des Textes, je mit Kennzeichen "steht unter der Art Kosten"
    internal fun peaksZeilen(d: Doc): List<Pair<Boolean, String>> {
        val f = d.flach
        var ab = 0
        var kosten = false
        val erg = ArrayList<Pair<Boolean, String>>()
        for (m in PK_ZEILE.findAllSparsam(f)) {
            val kopf = f.substring(ab, m.range.first)
            // Eine neue Tabellenueberschrift ("Datum Zeit Typ ...") beginnt eine neue Art; ohne Ueberschrift gilt die vorige weiter
            if (Regex("""\bDatum\b""").containsMatchIn(kopf)) kosten = Regex("""\bKosten\b""").containsMatchIn(kopf)
            erg += kosten to m.value
            ab = m.range.last + 1
        }
        return erg
    }

    private val PK_TAUSENDER = Regex("""^-?[1-9]\d{0,2}(?:\.\d{3})+$""")

    // Zahl in englischer ("1.50") oder deutscher Schreibweise ("1,50", "1.000")
    private fun peaksZahl(s: String): Double? = when {
        PK_TAUSENDER.matches(s) -> s.replace(".", "").toDoubleOrNull()
        Regex("""\.\d+$""").containsMatchIn(s) && !s.contains(',') -> s.toDoubleOrNull()
        else -> zahlMitVorzeichen(s)
    }

    private fun peaks(d: Doc): Abrechnung? {
        val zeilen = peaksZeilen(Doc(d.zeilen.joinToString("\n").removePrefix("Kosten ")))
        // Das Kennzeichen kommt aus dem Teil (Vorsatz "Kosten ") oder aus dem Kopf des Dokuments
        val kosten = d.zeilen.firstOrNull()?.startsWith("Kosten ") == true || peaksZeilen(d).singleOrNull()?.first == true
        if (zeilen.size != 1) return null
        val m = PK_ZEILE.find(zeilen[0].second) ?: return null
        val richtung = when (m.groupValues[3]) { "Kauf" -> Richtung.KAUF; "Verkauf" -> Richtung.VERKAUF; else -> return null }
        val tag = runCatching { LocalDate.parse(m.groupValues[1].split('-').reversed().joinToString("-")) }.getOrNull() ?: return null
        val stueck = peaksZahl(m.groupValues[7]) ?: return null
        val kurs = peaksZahl(m.groupValues[8]) ?: return null
        val betrag = peaksZahl(m.groupValues[9])?.let { kotlin.math.abs(it) } ?: return null
        if (stueck <= 0.0 || kurs <= 0.0 || betrag <= 0.0) return null
        // Der Betrag ist auf Cent gerundet, die Anzahl hat acht Stellen
        if (kotlin.math.abs(stueck * kurs - betrag) > 0.006 + 0.002 * betrag) return null
        val gebuehr = if (kosten && richtung == Richtung.VERKAUF) betrag else 0.0
        return fertig(Broker.PEAKS, Roh(richtung, m.groupValues[5], sauber(m.groupValues[4]), stueck, null, null, betrag, "EUR", tag, gebuehr))
    }

    // Betrag mit Vorzeichen davor, auch mit Leerzeichen dahinter ("- 1.000,00"); Rueckgabe ohne Vorzeichen
    private const val SN = """-?\s?$NUM"""
    private fun sn(s: String): Double? = zahl(s.replace(" ", "").removePrefix("-"))

    // ------------------------------------------------------------------ Volksbanken, GLS, MLP, Weberbank, Merkur, UmweltBank (Layout "Wertpapier Abrechnung")

    // Diese Banken drucken das Layout der DKB ("Wertpapier Abrechnung Kauf", "Nominale Wertpapierbezeichnung ISIN (WKN)"). Anders als bei
    // der DKB gilt hier die strenge Pruefung: Kurswert, Posten und Ausmachender Betrag muessen aufgehen, sonst wird der Beleg nicht
    // gelesen (die Luecken-Fuellung des DKB-Layouts wuerde Boni und unbekannte Posten verschlucken). Eine Bonifikation mindert den Kurswert.
    private fun volksbank(d: Doc): Abrechnung? {
        val a = BrokerPdfFormate.dkb(d, Broker.VOLKSBANK) ?: return null
        val f = d.flach
        val endb = Regex("""Ausmachender Betrag\s+(?:($NUM)-?\s*($WAEHR)|($WAEHR)\s+($NUM)-?)""").find(f)?.let { zahl(it.groupValues[1].ifBlank { it.groupValues[4] }) } ?: return null
        if (a.waehrung != "EUR" || a.gebuehrFremd.isNotEmpty() || a.brutto == null) return null
        val bonus = if (a.richtung == Richtung.KAUF) Regex("""(?:Kundenbonifikation|Bonifikation|Rabatt)(?: [\d,]+ ?%(?: vom Kurswert)?)? ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) } ?: 0.0 else 0.0
        val brutto = a.brutto - bonus
        if (brutto <= 0.0) return null
        // Die Posten muessen aus dem Text selbst stammen: der Abgleich des DKB-Layouts kuerzt sonst bei Bonus die Gebuehr
        // oder ergaenzt Fehlendes aus dem Endbetrag. Pruefung direkt gegen die im Text genannten Posten.
        val fen = BrokerPdfFormate.fenster(f, Regex("""Kurswert\s+$NUM-?\s*$WAEHR"""), Regex("""Ausmachender Betrag"""))
        val roh = BrokerPdfFormate.posten(fen)
        if (roh.fremd.isNotEmpty()) return null
        if (!geht(a.richtung, brutto, roh.gebuehr, roh.steuer, endb)) return null
        return a.copy(
            brutto = brutto,
            kurs = if (bonus == 0.0) a.kurs else brutto / a.stueck,
            gebuehr = roh.gebuehr,
            steuer = roh.steuer,
        )
    }

    // ------------------------------------------------------------------ Vanguard (Vanguard Group Europe)

    // "Wertpapierabrechnung: Kauf/Verkauf" mit Beschriftungen und Werten; beim Verkauf folgen Steuern, zuletzt steht der Betrag in Euro.
    private fun vanguard(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d)) return null
        val t = Regex("""Wertpapierabrechnung: (Kauf|Verkauf)""").findAllSparsam(f).toList()
        if (t.size != 1) return null
        val richtung = if (t[0].groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val isin = Regex("""ISIN ($ISINRE)""").find(f)?.groupValues?.get(1) ?: return null
        val name = Regex("""Wertpapierbezeichnung (.+?) ISIN""").find(f)?.groupValues?.get(1)?.let { sauber(it) } ?: isin
        val stueck = Regex("""Nominal / Stück ($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val kurs = Regex("""Kurs \(Stückpreis\) EUR ($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val kwm = Regex("""Kurswert EUR ($NUM)""").find(f) ?: return null
        val kw = zahl(kwm.groupValues[1]) ?: return null
        val tag = datum(Regex("""Ausführungstag / -zeit (\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        if (kotlin.math.abs(stueck * kurs - kw) > maxOf(0.06, 0.004 * kw)) return null
        val fenster = f.substring(kwm.range.last + 1).substringBefore("Abrechnungskonto")
        var steuer = 0.0
        for (m in Regex("""(?:Kapitalertragsteuer|Solidaritätszuschlag|Kirchensteuer) EUR ($NUM)""").findAll(fenster)) steuer += zahl(m.groupValues[1]) ?: return null
        val summen = Regex("""EUR ($NUM)""").findAll(fenster).toList()
        val gesamt = summen.lastOrNull()?.let { zahl(it.groupValues[1]) } ?: return null
        if (!geht(richtung, kw, 0.0, steuer, gesamt)) return null
        return fertig(Broker.VANGUARD, Roh(richtung, isin, name, stueck, kurs, "EUR", kw, "EUR", tag, 0.0, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ apoBank

    // "Wertpapierabrechnung / Transaktion: Kauf" mit Beschriftungen und Doppelpunkt; Betraege in der Waehrung des Geschaefts, Gutschrift
    // oder Belastung in Euro (bei Fremdwaehrung mit Devisenkurs).
    private fun apobank(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d)) return null
        val t = Regex("""Transaktion: (Kauf|Verkauf)""").findAllSparsam(f).toList()
        if (t.size != 1) return null
        val richtung = if (t[0].groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val tag = datum(Regex("""Schlusstag: (\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        val wp = Regex("""Wertpapierbezeichnung: (.+?) ISIN: ($ISINRE)""").find(f) ?: return null
        val stueck = Regex("""Nominal / Stück: ($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val kurs = Regex("""Ausführungspreis: ($WAEHR) ($NUM)""").find(f) ?: return null
        val kw = Regex("""Kurswert: ($WAEHR) -?($NUM)""").find(f) ?: return null
        val w = kw.groupValues[1]
        if (kw.groupValues[1] != kurs.groupValues[1]) return null
        val kwBetrag = zahl(kw.groupValues[2]) ?: return null
        if (kotlin.math.abs(stueck * (zahl(kurs.groupValues[2]) ?: return null) - kwBetrag) > maxOf(0.06, 0.004 * kwBetrag)) return null
        val ausm = Regex("""Ausmachender Betrag: ($WAEHR) -?($NUM)""").find(f) ?: return null
        if (ausm.groupValues[1] != w) return null
        val ausmBetrag = zahl(ausm.groupValues[2]) ?: return null
        // Ohne ausgewiesene Posten muss der Kurswert dem Betrag entsprechen
        if (!geht(richtung, kwBetrag, 0.0, 0.0, ausmBetrag)) return null
        val euro = Regex("""(?:Gutschrift|Belastung) - EUR .*? EUR -?($NUM)""").find(f)?.let { zahl(it.groupValues[1]) }
        val brutto: Double
        if (w == "EUR") brutto = kwBetrag else {
            val fx = Regex("""Devisenkurs: EUR/$w ($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
            if (euro == null || kotlin.math.abs(kwBetrag / fx - euro) > 0.02 + 0.002 * euro) return null
            brutto = euro
        }
        return fertig(Broker.APOBANK, Roh(richtung, wp.groupValues[2], sauber(wp.groupValues[1]), stueck, null, null, brutto, "EUR", tag))
    }

    // ------------------------------------------------------------------ Targobank

    // "Effektenabrechnung" mit "Transaktionstyp Kauf/Verkauf", WKN / ISIN, Kurs oder Preis, Kurswert, Provision und der Buchung auf dem Konto
    private fun targobank(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d)) return null
        val t = Regex("""Transaktionstyp (Kauf|Verkauf)""").findAllSparsam(f).toList()
        if (t.size != 1) return null
        val richtung = if (t[0].groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val stueck = Regex("""Stück ($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val wp = Regex("""Wertpapier (.+?) WKN / ISIN [A-Z0-9]{6} / ($ISINRE)""").find(f) ?: return null
        val tag = datum(Regex("""Schlusstag(?: / Handelszeit)? (\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        val kw = Regex("""Kurswert ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val kurs = Regex("""(?:\bKurs|Preis vom \d{1,2}\. \p{L}+ \d{4}) ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        if (kotlin.math.abs(stueck * kurs - kw) > maxOf(0.06, 0.004 * kw)) return null
        val buchung = Regex("""(Belastung|Gutschrift) (?:Ihres|auf Ihrem) Kontos? mit Wertstellung zum \d{1,2}\. \p{L}+ \d{4} Konto-Nr\. \S+ ($NUM) EUR""").find(f) ?: return null
        if ((buchung.groupValues[1] == "Belastung") != (richtung == Richtung.KAUF)) return null
        val betrag = zahl(buchung.groupValues[2]) ?: return null
        val kwStart = f.indexOf("Kurswert")
        if (kwStart < 0 || kwStart > buchung.range.first) return null
        val fen = f.substring(kwStart, buchung.range.first)
        var gebuehr = 0.0
        val gesehen = HashSet<String>()
        for (m in Regex("""(Provision|Fremde Spesen|Fremde Gebühren|Courtage|Entgelt|Gebühr|Spesen) ($NUM) EUR""").findAll(fen)) {
            if (gesehen.add(m.groupValues[1])) gebuehr += zahl(m.groupValues[2]) ?: return null
        }
        if (!geht(richtung, kw, gebuehr, 0.0, betrag)) return null
        return fertig(Broker.TARGOBANK, Roh(richtung, wp.groupValues[2], sauber(wp.groupValues[1]), stueck, kurs, "EUR", kw, "EUR", tag, gebuehr))
    }

    // ------------------------------------------------------------------ Tradegate AG

    // "Wertpapierabrechnung" mit "Orderart Kauf/Verkauf", Stueck ausgefuehrt, Kurswert, Posten, Steuern und Ausmachender Betrag
    private fun tradegate(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d)) return null
        val t = Regex("""Orderart (Kauf|Verkauf)""").findAllSparsam(f).toList()
        if (t.size != 1) return null
        val richtung = if (t[0].groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val isin = Regex("""ISIN ($ISINRE)""").find(f)?.groupValues?.get(1) ?: return null
        val name = Regex("""Wertpapier (.+?) Verwahrart""").find(f)?.groupValues?.get(1)?.let { sauber(it) } ?: isin
        val stueck = Regex("""Stück ausgeführt ($NUM)""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val kurs = Regex("""Ausführungskurs ($NUM) EUR""").find(f)?.let { zahl(it.groupValues[1]) } ?: return null
        val tag = datum(Regex("""Handelstag/-zeit (\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        val kwm = Regex("""Kurswert ($NUM) EUR""").find(f) ?: return null
        val kw = zahl(kwm.groupValues[1]) ?: return null
        if (kotlin.math.abs(stueck * kurs - kw) > maxOf(0.06, 0.004 * kw)) return null
        val ausm = Regex("""Ausmachender Betrag ($NUM) EUR""").find(f) ?: return null
        val betrag = zahl(ausm.groupValues[1]) ?: return null
        val fenStart = kwm.range.last + 1
        if (fenStart > ausm.range.first) return null
        val fen = f.substring(fenStart, ausm.range.first)
        var gebuehr = 0.0
        var steuer = 0.0
        for (m in Regex("""(Orderprovision|Provision|Fremde Gebühren und Spesen|Handelsplatzgebühr|Entgelt) ($NUM) EUR""").findAll(fen)) gebuehr += zahl(m.groupValues[2]) ?: return null
        for (m in Regex("""Abgeführte[rn]? (?:Kapitalertragsteuer|Solidaritätszuschlag|Kirchensteuer) -?($NUM) EUR""").findAll(fen)) steuer += zahl(m.groupValues[1]) ?: return null
        if (!geht(richtung, kw, gebuehr, steuer, betrag)) return null
        return fertig(Broker.TRADEGATE, Roh(richtung, isin, name, stueck, kurs, "EUR", kw, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ Quirin Bank

    private val QU_START = Regex("""^(?:Kauf|Verkauf)$""")

    // Zwei Layouts: neu (Waehrung vor dem Betrag, Vorzeichen mit Leerzeichen) und alt (Tabelle, Waehrung hinter dem Betrag).
    // Fremdwaehrung: Kurswert und Posten nennen den Euro-Gegenwert dahinter; geprueft wird in Euro.
    private fun quirion(d: Doc): Abrechnung? {
        val f = d.flach
        if (storno(d) || Regex("""Kurswert""").findAllSparsam(f).count() != 1) return null
        val t = Regex("""\b(Kauf|Verkauf)\s+(?:Referenz|ISIN)""").find(f) ?: return null
        val richtung = if (t.groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val isin = Regex("""ISIN\s+($ISINRE)""").find(f)?.groupValues?.get(1) ?: return null
        val stueck = (Regex("""Nominal\s*/\s*Stück\s+($NUM)\s+ST\b""").find(f) ?: Regex("""\bST\s+($NUM)\s+ISIN""").find(f))
            ?.let { zahl(it.groupValues[1]) } ?: return null
        val name = (Regex("""Wertpapierbezeichnung\s+(.+?)\s+ISIN""").find(f) ?: Regex("""Nominal/Stück\s+(.+?)\s+ST\s+$NUM\s+ISIN""").find(f))
            ?.groupValues?.get(1)?.let { sauber(it) } ?: isin
        val tag = datumNach(f, Regex("""Handelstag\s*/\s*-?\s*[Zz]eit\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val km = Regex("""\bKurs\s+(?:($WAEHR)\s+($NUM)|($NUM)\s+($WAEHR))""").find(f) ?: return null
        val kursW = km.groupValues[1].ifBlank { km.groupValues[4] }
        val kurs = zahl(km.groupValues[2].ifBlank { km.groupValues[3] }) ?: return null
        val kw = Regex("""Kurswert\s+(?:($WAEHR)\s+($SN)|($SN)\s*($WAEHR)(?:\s+($SN)\s*EUR)?)""").find(f) ?: return null
        val kwW = kw.groupValues[1].ifBlank { kw.groupValues[4] }
        val kwBetrag = sn(kw.groupValues[2].ifBlank { kw.groupValues[3] }) ?: return null
        if (kwW != kursW) return null
        val kwEuro = if (kwW == "EUR") kwBetrag else sn(kw.groupValues[5]) ?: return null
        if (kwW != "EUR" && kotlin.math.abs(stueck * kurs - kwBetrag) > maxOf(0.06, 0.004 * kwBetrag)) return null
        // Posten zwischen Kurswert und Ausmachendem Betrag, je Beschriftung einmal
        val fen = f.substring(kw.range.last).substringBefore("Ausmachender Betrag")
        var gebuehr = 0.0
        val gesehen = HashSet<String>()
        val posten = Regex("""(?<![\p{L}])(Courtage|Bank-Provision|Spesen|Mehrwertsteuer(?:\s*\(\d+\s*%\))?|Abwickl(?:ungsgebühren|\.\s?Gebühr)|Kapitalertragsteuer|Solidaritätszuschlag|Kirchensteuer)\s*\*?\s*(?:($WAEHR)\s+($SN)|($SN)\s*($WAEHR)(?:\s+($SN)\s*EUR)?)""")
        var steuer = 0.0
        for (m in posten.findAll(fen)) {
            if (!gesehen.add(m.groupValues[1])) continue
            val w = m.groupValues[2].ifBlank { m.groupValues[5] }
            val v = sn(m.groupValues[3].ifBlank { m.groupValues[4] }) ?: return null
            val euro = if (w == "EUR") v else if (v == 0.0) 0.0 else sn(m.groupValues[6]) ?: return null
            // Steuern stehen im neuen Layout vor dem Ausmachenden Betrag (nach Steuern), im alten werden sie getrennt gebucht
            if (m.groupValues[1] in setOf("Kapitalertragsteuer", "Solidaritätszuschlag", "Kirchensteuer")) steuer += euro else gebuehr += euro
        }
        val ausm = Regex("""Ausmachender Betrag\s+(?:vor Steuer(?:n|\(n\))?\s+)?(?:EUR\s+($SN)|($SN)\s*EUR)""").find(f)
            ?.let { sn(it.groupValues[1].ifBlank { it.groupValues[2] }) } ?: return null
        if (!geht(richtung, kwEuro, gebuehr, steuer, ausm)) return null
        return fertig(Broker.QUIRION, Roh(richtung, isin, name, stueck, kurs, kursW, kwEuro, "EUR", tag, gebuehr, emptyMap(), steuer))
    }
}
