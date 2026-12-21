package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfFormate.Doc
import app.tryfolio.engine.BrokerPdfFormate.NUM
import app.tryfolio.engine.BrokerPdfFormate.Roh
import app.tryfolio.engine.BrokerPdfFormate.WAEHR
import app.tryfolio.engine.BrokerPdfFormate.dateOf
import app.tryfolio.engine.BrokerPdfFormate.dateAfter
import app.tryfolio.engine.BrokerPdfFormate.finishedState
import app.tryfolio.engine.BrokerPdfFormate.sanitized
import app.tryfolio.engine.BrokerPdfFormate.isCancellation
import app.tryfolio.engine.BrokerPdfFormate.numberFrom
import app.tryfolio.engine.BrokerPdfImport.Abrechnung
import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import java.time.LocalDate

// Further fixed layouts (0.84): fund platforms and banks in the German-speaking area. As in BrokerPdfFormate: buy and
// sell (savings plans as buy), only documents whose amounts add up (market value, charges, taxes, payment amount). Everything else
// returns null. The layouts of ebase, Quirion, FFB, Fondsdepot Bank, Erste Bank, Union Investment, Commerzbank, Degiro and
// Peaks follow observations from tresor-import (AGPL-3.0, https://github.com/tresorone/tresor-import); the logic is newly
// written in Kotlin and reads the documents via labels instead of line numbers.
internal object BrokerPdfFormateWeitere {

    val NEUE: Set<Broker> = setOf(Broker.EBASE, Broker.QUIRION, Broker.FFB, Broker.FONDSDEPOT, Broker.ERSTE, Broker.DADAT, Broker.COMMERZBANK, Broker.DEGIRO, Broker.PEAKS,
        Broker.VOLKSBANK, Broker.VANGUARD, Broker.APOBANK, Broker.TARGOBANK, Broker.TRADEGATE)

    private const val ISINRE = """[A-Z]{2}[A-Z0-9]{9}\d"""

    // Shared reconciliation: market value, charges, taxes and amount of the booking must add up.
    // Buy: market value + charges + taxes = amount; sell: market value - charges - taxes = amount.
    internal fun addsUp(richtung: Richtung, brutto: Double, gebuehr: Double, steuer: Double, betrag: Double): Boolean {
        val erwartet = if (richtung == Richtung.KAUF) brutto + gebuehr + steuer else brutto - gebuehr - steuer
        return kotlin.math.abs(erwartet - betrag) <= 0.02
    }

    fun lies(broker: Broker, d: Doc): Abrechnung? = when (broker) {
        Broker.EBASE -> ebase(d)
        Broker.QUIRION -> quirion(d)
        Broker.FFB -> ffb(d)
        Broker.FONDSDEPOT -> fondsdepot(d)
        Broker.ERSTE -> firstOne(d)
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

    // Splits the text into the individual documents if the broker supplies several per file. Null: at most one document.
    fun partsOf(broker: Broker, d: Doc): List<String>? = when (broker) {
        Broker.EBASE -> ebaseTrades(d).map { it.titel + " " + it.text }.takeIf { it.size >= 2 }
        Broker.QUIRION -> splitAt(d, QU_START, BrokerPdfFormate.ISIN)
        Broker.FONDSDEPOT -> fondsdepotParts(d)
        Broker.VOLKSBANK -> splitAt(d, Regex("""^Wertpapier\s*Abrechnung\s+(?:Kauf|Verkauf|Ausgabe Investmentfonds|Rücknahme Investmentfonds)"""), BrokerPdfFormate.ISIN)
        Broker.PEAKS -> peaksLines(d).map { (if (it.first) "Kosten " else "") + it.second }.takeIf { it.size >= 2 }
        Broker.DEGIRO -> degiroLines(d).map { it }.takeIf { it.size >= 2 }
        Broker.COMMERZBANK -> splitAt(d, { compacted(it).let { k -> k == "Wertpapierkauf" || k == "Wertpapierverkauf" } }, { compacted(it).contains("Geschäftstag:") })
        Broker.ERSTE -> splitAt(d, Regex("^WERTPAPIERBESTÄTIGUNG"), BrokerPdfFormate.ISIN)
        Broker.FFB -> ffbTrades(d).map { it.text }.takeIf { it.size >= 2 }
        else -> null
    }

    // ------------------------------------------------------------------ ebase (European Bank for Financial Services, finvesto)

    // Each transaction begins with the type (Kauf, Verkauf, Ansparplan, Wiederanlage Fondsertrag, ...), an amount in euro or a
    // number of units, "mit Kursdatum <Datum> in Depotposition <Nummer>". Read on the continuous text; the type is
    // before the amount.
    private val EB_START = Regex("""(?:$NUM (?:$WAEHR|Anteile) )?(?:mit|zum) (?:Kursdatum|Bestandsdatum|Stichtag) \d{2}\.\d{2}\.\d{4} (?:in|aus) Depotposition""")
    private val EB_TITEL = listOf("Wiederanlage Fondsertrag", "Entgelt Verkauf", "Ansparplan", "Sparplan", "Verkauf", "Kauf")

    private class EbBlock(val titel: String, val text: String)

    // All transactions of the text (including fund distributions, advance lump-sum taxes), each with type ("" for unknown type) and text up to the next
    private fun ebaseBlocks(d: Doc): List<EbBlock> {
        val f = d.flach
        val treffer = EB_START.findAllSparingly(f).toList()
        return treffer.mapIndexed { i, m ->
            val davor = f.substring(maxOf(0, m.range.first - 40), m.range.first).trimEnd()
            val titel = EB_TITEL.firstOrNull { davor == it || davor.endsWith(" $it") } ?: ""
            EbBlock(titel, f.substring(m.range.first, if (i + 1 < treffer.size) treffer[i + 1].range.first else f.length))
        }
    }

    private fun ebaseTrades(d: Doc) = ebaseBlocks(d).filter { it.titel.isNotEmpty() }

    private fun ebase(d: Doc): Abrechnung? {
        val handel = ebaseTrades(d)
        // Several transactions in one text: ambiguous, the splitting reads each document individually
        if (handel.size != 1) return null
        val titel = handel[0].titel
        val f = handel[0].text
        val richtung = if (titel.endsWith("Verkauf")) Richtung.VERKAUF else Richtung.KAUF
        val start = EB_START.find(f)!!
        val kopf = Regex("""ISIN Anteile Abrechnungskurs(?: Devisenkurs)? Betrag ($ISINRE) (-?$NUM) ($NUM) ($WAEHR)(?: ($NUM))? ($NUM) ($WAEHR)""").find(f) ?: return null
        val isin = kopf.groupValues[1]
        val anteile = kopf.groupValues[2]
        // Sign of the units must match the direction
        if (anteile.startsWith("-") != (richtung == Richtung.VERKAUF)) return null
        val stueck = numberFrom(anteile.removePrefix("-")) ?: return null
        val kurs = numberFrom(kopf.groupValues[3])
        val kursW = kopf.groupValues[4]
        val brutto = numberFrom(kopf.groupValues[6]) ?: return null
        // Foreign currency only for the reinvestment of a distribution in the currency of the fund (without exchange rate, without charges)
        val bW = kopf.groupValues[7]
        if (bW != "EUR" && (titel != "Wiederanlage Fondsertrag" || kopf.groupValues[5].isNotEmpty() || kursW != bW)) return null
        val name = sanitized(f.substringAfter("Depotposition ").substringAfter(' ').substringBefore(" Ref. Nr."))
        val datumText = Regex("""Buchungsdatum\s+(\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1)
            ?: Regex("""mit Kursdatum\s+(\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null
        val tag = dateOf(datumText) ?: return null
        // Charges: sum of the debited charges, otherwise the items after "zzgl./abzgl. Entgelte" up to the amount of the booking
        var gebuehr = Regex("""Summe der belasteten Entgelte ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) }
            ?: Regex("""Belastete Entgelte (?:zzgl|abzgl)\. Entgelte Summe ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) }
        if (gebuehr == null) {
            val m = Regex("""(?:zzgl|abzgl)\. Entgelte ((?:(?!Zahlungsbetrag|Summe|Abwicklung).)*)""").find(f)
            gebuehr = if (m != null) Regex("""($NUM) EUR""").findAll(m.groupValues[1]).sumOf { numberFrom(it.groupValues[1]) ?: return null } else 0.0
        }
        // Taxes on a sell: last number under "Kapitalertragsteuer Solidaritaetszuschlag Kirchensteuer abzgl. Steuern"
        var steuer = 0.0
        val st = Regex("""Kapitalertragsteuer Solidaritätszuschlag Kirchensteuer abzgl\. Steuern ($NUM) EUR ($NUM) EUR ($NUM) EUR ($NUM) EUR""").find(f)
        if (st != null) {
            steuer = numberFrom(st.groupValues[4]) ?: return null
            val einzeln = (1..3).sumOf { numberFrom(st.groupValues[it]) ?: return null }
            if (kotlin.math.abs(einzeln - steuer) > 0.02) return null
        }
        // Amount of the booking: payment amount from transfer, payment amount of the settlement or the order amount in euro
        val zahlung = Regex("""Zahlungsbetrag aus Überweisung ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) }
            ?: Regex("""(?:^| )Zahlungsbetrag ($NUM) $bW""").find(f)?.let { numberFrom(it.groupValues[1]) }
            ?: Regex("""Institut Zahlungsbetrag \S+ (.+?) ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[2]) }
            ?: (if (richtung == Richtung.KAUF && bW == "EUR" && start.value.contains(" EUR ")) numberFrom(Regex("""^($NUM) EUR mit""").find(start.value)?.groupValues?.get(1) ?: return null) else null)
            ?: return null
        if (!addsUp(richtung, brutto, gebuehr, steuer, zahlung)) return null
        return finishedState(Broker.EBASE, Roh(richtung, isin, name, stueck, kurs, kursW, brutto, bW, tag, gebuehr, emptyMap(), steuer))
    }

    // Splits a text at the lines that begin a document. A part without core (ISIN or similar) only repeats the header of a
    // following page and belongs to the previous document (forward: to the next). Null if at most one document remains.
    internal fun splitAt(d: Doc, start: Regex, kern: Regex, vorwaerts: Boolean = false): List<String>? =
        splitAt(d, { start.containsMatchIn(it) }, { kern.containsMatchIn(it) }, vorwaerts)

    internal fun splitAt(d: Doc, start: (String) -> Boolean, kern: (String) -> Boolean, vorwaerts: Boolean = false): List<String>? {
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

    // Layout A "Fondsabrechnung": per transaction two header lines (type, fund, amount, price, units / order number, WKN and ISIN, exchange rate,
    // price date), then custody type with redemption price, settlement or payout amount and items. Layout B "Steuerliche
    // Informationen (Einzeltransaktion)": title line with date and type, then labels with values. Read on the
    // continuous text so that the line breaks of the text extraction do not matter. The document states the units with only three
    // decimal places, so the price is checked against the units with a suitable tolerance.
    private val FFB_A = Regex("""(Kauf|Splitkauf|Splittkauf|Verkauf|Wiederanlage|Entgeltbelastung)(?: Betrag)? (.+?) ($NUM) ($WAEHR) ($NUM) ($WAEHR) ([-+]?$NUM) \d{6,12} (?:[A-Z0-9]{6} / ($ISINRE)|($ISINRE) / [A-Z0-9]{6})(?: ($NUM) ($WAEHR))? (\d{2}\.\d{2}\.\d{4})""")
    private val FFB_B = Regex("""(\d{2}\.\d{2}\.\d{4}): (Kauf aus VL-Sparplan|Kauf|Gesamtverkauf|Teilverkauf|Verkauf)(?= Fondsname)""")
    private val FFB_TITEL_A = setOf("Kauf", "Splitkauf", "Splittkauf", "Verkauf", "Wiederanlage", "Entgeltbelastung")

    // Transactions of the text: type, layout ("A" or "B"), match and text of the transaction up to the next
    private class FfbBlock(val titel: String, val art: String, val treffer: MatchResult, val text: String)

    private fun ffbBlocks(d: Doc): List<FfbBlock> {
        val f = d.flach
        val a = FFB_A.findAllSparingly(f).toList()
        val treffer = a.ifEmpty { FFB_B.findAllSparingly(f).toList() }
        val art = if (a.isNotEmpty()) "A" else "B"
        return treffer.mapIndexed { i, m ->
            FfbBlock(if (art == "A") m.groupValues[1] else m.groupValues[2], art, m, f.substring(m.range.first, if (i + 1 < treffer.size) treffer[i + 1].range.first else f.length))
        }
    }

    private fun ffbTrades(d: Doc) = ffbBlocks(d).filter { b -> if (b.art == "A") b.titel in FFB_TITEL_A else true }

    // Check market value against units times price (in euro); units are rounded to three places
    private fun ffbAddsUp(gross: Double, anteile: Double, preis: Double, preisW: String, fx: Double?): Boolean {
        val euro = if (preisW == "EUR") preis else (if (fx != null && fx > 0.0) preis / fx else return false)
        return kotlin.math.abs(anteile * euro - gross) <= 0.03 + gross * (0.0005 / anteile + 0.0002)
    }

    private fun ffb(d: Doc): Abrechnung? {
        val handel = ffbTrades(d)
        if (handel.size != 1 || isCancellation(d)) return null
        val b = handel[0]
        return if (b.art == "A") ffbA(b) else ffbB(b)
    }

    private fun ffbA(b: FfbBlock): Abrechnung? {
        val z = b.treffer
        val f = b.text
        val richtung = if (b.titel == "Verkauf" || b.titel == "Entgeltbelastung") Richtung.VERKAUF else Richtung.KAUF
        val anteileText = z.groupValues[7]
        if (anteileText.startsWith("-") != (richtung == Richtung.VERKAUF)) return null
        val stueck = numberFrom(anteileText.removePrefix("-").removePrefix("+")) ?: return null
        // Foreign currency only for the reinvestment of a distribution: amount and price in the same currency, without charges
        val bW = z.groupValues[4]
        if (bW != "EUR" && (b.titel != "Wiederanlage" || z.groupValues[6] != bW)) return null
        val betrag = numberFrom(z.groupValues[3]) ?: return null
        val isin = z.groupValues[8].ifBlank { z.groupValues[9] }
        val tag = dateOf(z.groupValues[12]) ?: return null
        val fx = z.groupValues[10].takeIf { it.isNotBlank() }?.let { numberFrom(it) }
        val rp = Regex("""(?:Girosammelverwahrung|Wertpapierrechnung|Sammelverwahrung|Sonderverwahrung)\b[^0-9]*? ($NUM) ($WAEHR)""").find(f) ?: return null
        val preis = numberFrom(rp.groupValues[1]) ?: return null
        val gesamt = Regex("""(?:Abrechnungsbetrag|Auszahlungsbetrag) ($NUM) $bW""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        var gebuehr = 0.0
        for (m in Regex("""(?:Ausgabeaufschlag / Provision \(\s*[^)]*\)|ETF Transaktionskosten FFB|Additional Trading Costs|Transaktionskosten|Depotführungsentgelt(?: \d{4})?|Verwahrentgelt[\p{L} ]*?(?: \d{4})?) ($NUM) EUR""").findAllSparingly(f)) gebuehr += numberFrom(m.groupValues[1]) ?: return null
        var steuer = 0.0
        for (m in Regex("""abgeführte[rn]? (?:Kapitalertragsteuer|Solidaritätszuschlag|Kirchensteuer) ($NUM) EUR""").findAllSparingly(f)) steuer += numberFrom(m.groupValues[1]) ?: return null
        val brutto = if (richtung == Richtung.KAUF) gesamt - gebuehr else betrag
        if (!addsUp(richtung, brutto, gebuehr, steuer, gesamt)) return null
        if (!ffbAddsUp(brutto, stueck, preis, rp.groupValues[2], if (bW == "EUR") fx else 1.0)) return null
        if (bW != "EUR" && rp.groupValues[2] != bW) return null
        return finishedState(Broker.FFB, Roh(richtung, isin, sanitized(z.groupValues[2]), stueck, null, null, brutto, bW, tag, gebuehr, emptyMap(), steuer))
    }

    private fun ffbB(b: FfbBlock): Abrechnung? {
        val f = b.text
        val richtung = if (b.titel.contains("verkauf", ignoreCase = true)) Richtung.VERKAUF else Richtung.KAUF
        val tag = dateOf(b.treffer.groupValues[1]) ?: return null
        val fn = Regex("""Fondsname \(WKN / ISIN\) (.+?) \(([A-Z0-9]{6}) / ($ISINRE)\)""").find(f) ?: return null
        val stueck = Regex("""(?:^| )Anteile ($NUM)(?= |$)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val pm = Regex("""Abrechnungspreis ($NUM) ($WAEHR)""").find(f) ?: return null
        val preis = numberFrom(pm.groupValues[1]) ?: return null
        val bm = Regex("""Abrechnungsbetrag ($NUM) EUR \((inkl|exkl)\. Kosten\)""").find(f) ?: return null
        val betrag = numberFrom(bm.groupValues[1]) ?: return null
        val fx = Regex("""Devisenkurs ($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) }
        val entgelt = Regex("""(?:^| )Entgelt ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: 0.0
        val aufschlag = Regex("""Ausgabeaufschlag in EUR ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: 0.0
        val steuer = Regex("""Abgeführte Steuern gesamt ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: 0.0
        val gebuehr = entgelt + aufschlag
        val brutto = if (richtung == Richtung.KAUF) {
            if (bm.groupValues[2] != "inkl") return null
            betrag - gebuehr
        } else betrag + steuer
        if (richtung == Richtung.KAUF && steuer != 0.0) return null
        if (!ffbAddsUp(brutto, stueck, preis, pm.groupValues[2], fx)) return null
        return finishedState(Broker.FFB, Roh(richtung, fn.groupValues[3], sanitized(fn.groupValues[1]), stueck, null, null, brutto, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ Fondsdepot Bank

    // Depotabrechnung per fund with the fields "Fondsbezeichnung:" and "ISIN/WKN:" and per transaction one line with type, investment or
    // settlement amount, valuation date, price and units, followed by fee, front-end load and deposit amount. On a sell
    // follow settlement amount, taxes, fee and "Verbleibende Gutschrift". A switch counts as sell and buy. Read on
    // the continuous text.
    private val FD_ZEILE = Regex("""(Kauf|Verkauf|Wiederanlage|Gebührenverkauf) ($NUM) EUR (\d{2}\.\d{2}\.\d{4}) ($NUM) ($WAEHR) ([+-]$NUM) """)
    private val FD_FREMD = "(?-i:(?!EUR)[A-Z]{3})"

    private class FdBlock(val titel: String, val isin: String?, val name: String, val treffer: MatchResult, val text: String)

    private fun fdBlocks(d: Doc): List<FdBlock> {
        val f = d.flach
        val treffer = FD_ZEILE.findAllSparingly(f).toList()
        return treffer.mapIndexed { i, m ->
            val davor = f.substring(0, m.range.first)
            val isin = Regex("""ISIN/WKN: ($ISINRE)/""").findAllSparingly(davor).lastOrNull()?.groupValues?.get(1)
            val name = Regex("""Fondsbezeichnung: (.+?) ISIN/WKN:""").findAllSparingly(davor).lastOrNull()?.groupValues?.get(1)?.let { sanitized(it) } ?: ""
            // Text of the transaction up to the next, at most up to the header line of the next fund
            val ende = if (i + 1 < treffer.size) treffer[i + 1].range.first else f.length
            val text = f.substring(m.range.last + 1, ende).substringBefore("Fondsbezeichnung:").substringBefore("ISIN/WKN:")
            FdBlock(m.groupValues[1], isin, name, m, text)
        }
    }

    private fun fondsdepotParts(d: Doc): List<String>? =
        fdBlocks(d).map { "Fondsbezeichnung: ${it.name} ISIN/WKN: ${it.isin ?: ""}/XXXXXX ${it.treffer.value}${it.text}" }.takeIf { it.size >= 2 }

    private fun fondsdepot(d: Doc): Abrechnung? {
        val bloecke = fdBlocks(d)
        if (bloecke.size != 1 || isCancellation(d)) return null
        val b = bloecke[0]
        val isin = b.isin ?: return null
        val z = b.treffer
        val richtung = if (b.titel == "Verkauf" || b.titel == "Gebührenverkauf") Richtung.VERKAUF else Richtung.KAUF
        val anteileText = z.groupValues[6]
        if (anteileText.startsWith("-") != (richtung == Richtung.VERKAUF)) return null
        val stueck = numberFrom(anteileText.drop(1)) ?: return null
        val anlage = numberFrom(z.groupValues[2]) ?: return null
        val tag = dateOf(z.groupValues[3]) ?: return null
        val preis = numberFrom(z.groupValues[4]) ?: return null
        val preisW = z.groupValues[5]
        val rest = b.text
        val gebuehr: Double
        val steuer: Double
        val brutto: Double
        val betrag: Double
        val fx: Double?
        if (richtung == Richtung.KAUF) {
            // Fee [currency amount] front-end load old holding, then deposit amount [exchange rate] [rebate] new holding
            val m = Regex("""^(?:[\p{L}]+(?: [\p{L}]+)* )?(-?$NUM) EUR (?:($NUM) ($WAEHR) )?($NUM) EUR $NUM ($NUM) EUR(?: ($NUM) ($FD_FREMD))?(?: \d+ ?%)? $NUM""").find(rest) ?: return null
            val entgelt = numberFrom(m.groupValues[1])?.let { kotlin.math.abs(it) } ?: return null
            val aufschlag = numberFrom(m.groupValues[4]) ?: return null
            betrag = numberFrom(m.groupValues[5]) ?: return null
            fx = m.groupValues[6].takeIf { it.isNotBlank() }?.let { numberFrom(it) }
            brutto = anlage - aufschlag
            gebuehr = entgelt + aufschlag
            steuer = 0.0
        } else {
            val i0 = rest.indexOf("Abrechnungsbetrag")
            val i1 = rest.indexOf("Verbleibende Gutschrift")
            if (i0 < 0 || i1 <= i0) return null
            fun parseEuroAmount(s: String): Double? = Regex("""-?($NUM) EUR\s*$""").find(s)?.let { numberFrom(it.groupValues[1]) }
            brutto = parseEuroAmount(rest.substring(i0, rest.indexOf(" EUR", i0) + 4)) ?: return null
            if (kotlin.math.abs(brutto - anlage) > 0.02) return null
            betrag = parseEuroAmount(rest.substring(i1).trimEnd().let { it.substring(0, (Regex("""EUR""").find(it)?.range?.last ?: return null) + 1) }) ?: return null
            // Items in between: taxes by name, everything else (charges) as fee
            var s = 0.0
            var restBetraege = 0.0
            val mitte = rest.substring(rest.indexOf(" EUR", i0) + 4, i1)
            // With foreign currency each item is "<Betrag> USD <Betrag> EUR": the amount in euro counts
            val posten = Regex("""(.*?)(?: -?$NUM $FD_FREMD)? -?($NUM) EUR""")
            var gesamtPosten = 0.0
            for (p in posten.findAll(mitte)) {
                val v = numberFrom(p.groupValues[2]) ?: return null
                gesamtPosten += v
                if (Regex("""steuer|Solidarit""", RegexOption.IGNORE_CASE).containsMatchIn(p.groupValues[1])) s += v else restBetraege += v
            }
            if (restBetraege > 0.0 && !Regex("""entgelt|gebühr|provision""", RegexOption.IGNORE_CASE).containsMatchIn(mitte)) return null
            gebuehr = restBetraege
            steuer = s
            fx = Regex("""($NUM) $FD_FREMD""").findAll(rest.substring(0, i0)).lastOrNull()?.let { numberFrom(it.groupValues[1]) }
        }
        if (preisW != "EUR" && fx == null) return null
        if (!ffbAddsUp(anlage, stueck, preis, preisW, fx)) return null
        if (!addsUp(richtung, brutto, gebuehr, steuer, betrag)) return null
        return finishedState(Broker.FONDSDEPOT, Roh(richtung, isin, b.name, stueck, null, null, brutto, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ Erste Bank and Sparkassen (Austria)

    private val MONATE = listOf("januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember")

    // Date as "21.07.2009", "17.2.2021" or "21. Juli 2009"
    internal fun flexibleDate(s: String): java.time.LocalDate? {
        Regex("""(\d{1,2})\.\s*(\d{1,2})\.\s*(\d{4})""").find(s)?.let {
            return runCatching { java.time.LocalDate.of(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt()) }.getOrNull()
        }
        val m = Regex("""(\d{1,2})\.\s*([A-Za-zäÄ]+)\s+(\d{4})""").find(s) ?: return null
        val monat = MONATE.indexOf(m.groupValues[2].lowercase()) + 1
        if (monat == 0) return null
        return runCatching { java.time.LocalDate.of(m.groupValues[3].toInt(), monat, m.groupValues[1].toInt()) }.getOrNull()
    }

    private const val AT_NUM = """(?:$NUM|\d{1,3}(?:\.\d{3})*,--|\d+,--)"""
    private fun austrianNumber(s: String): Double? = numberFrom(s.replace(",--", ",00").removePrefix("-"))

    private val ERSTE_FEE = "Tradinggebühren|WP-Kommission|Kommission|Provision|Fremdspesen|Spesen|Börsegebühr|Handelsgebühr|Gebühr"
    private val ERSTE_TAX = "KESt(?: II)?|Kapitalertragsteuer|Steuer"

    private fun firstOne(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d)) return null
        if (Regex("""WERTPAPIERBESTÄTIGUNG""").containsMatchIn(f)) return if (Regex("""WERTPAPIERBESTÄTIGUNG""").findAllSparingly(f).count() == 1) ersteConfirmation(f) else null
        // Several orders in one text are ambiguous
        return if (Regex("""Schlusstag:""").findAllSparingly(f).count() == 1) ersteSparkasse(f) else null
    }

    // "WERTPAPIERBESTÄTIGUNG / IHR KAUF" (ecetra, Erste Bank group): labels with colon, sign after the amount
    private fun ersteConfirmation(f: String): Abrechnung? {
        val richtung = if (Regex("""IHR (KAUF|VERKAUF)""").find(f)?.groupValues?.get(1) == "VERKAUF") Richtung.VERKAUF
            else if (Regex("""IHR KAUF""").containsMatchIn(f)) Richtung.KAUF else return null
        val isin = Regex("""WP-Kenn-Nr\.\s*:\s*($ISINRE)""").find(f)?.groupValues?.get(1) ?: return null
        val stueck = Regex("""Stück:\s*($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val kw = Regex("""Kurswert:\s*EUR\s*($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val gesamt = Regex("""Gesamtbetrag:\s*EUR\s*($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val preis = Regex("""Preis:\s*EUR\s*($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val nav = Regex("""NAV:\s*EUR\s*($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) }
        // The market value follows the price (with front-end load) or the NAV (the load is then among the items)
        val tol = maxOf(0.06, 0.004 * kw)
        val nachPreis = kotlin.math.abs(stueck * preis - kw) <= tol
        val nachNav = nav != null && kotlin.math.abs(stueck * nav - kw) <= tol
        if (!nachPreis && !nachNav) return null
        val tag = flexibleDate(Regex("""Ausführungsdatum:\s*(\d{1,2}\.\s*(?:\d{1,2}\.|[A-Za-zäÄ]+)\s*\d{4})""").find(f)?.groupValues?.get(1) ?: Regex("""Handelstag:\s*(.{6,20}?\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        var gebuehr = 0.0
        var steuer = 0.0
        val gesehen = HashSet<String>()
        for (m in Regex("""(?<![\p{L}])($ERSTE_FEE|$ERSTE_TAX):?\s*EUR\s*($NUM)(-?)""").findAllSparingly(f)) {
            if (!gesehen.add(m.groupValues[1])) continue
            val v = numberFrom(m.groupValues[2]) ?: return null
            val kosten = if ((m.groupValues[3] == "-") == (richtung == Richtung.VERKAUF)) v else -v
            if (Regex("""^(?:$ERSTE_TAX)$""").matches(m.groupValues[1])) steuer += kosten else gebuehr += kosten
        }
        // Taxes on a buy cannot be interpreted unambiguously: do not read
        if (gebuehr < -0.005 || (richtung == Richtung.KAUF && steuer != 0.0)) return null
        var brutto = kw
        if (nav != null && !nachNav && richtung == Richtung.KAUF && nav < preis) {
            val aufschlag = kotlin.math.round(stueck * (preis - nav) * 100.0) / 100.0
            if (aufschlag > 0.005 && aufschlag <= 0.08 * kw) { brutto = kw - aufschlag; gebuehr += aufschlag }
        }
        if (!addsUp(richtung, kw, gebuehr - (kw - brutto), steuer, gesamt)) return null
        val name = Regex("""Wertpapier:\s*(.+?)(?:\s+(?:$ERSTE_FEE|$ERSTE_TAX|WP-Kenn|Gesamtbetrag|Kurswert)\b|$)""").find(f)?.groupValues?.get(1)?.let { sanitized(it) } ?: isin
        return finishedState(Broker.ERSTE, Roh(richtung, isin, name, stueck, null, null, brutto, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // Sparkasse layout: "Kauf Marktplatz", "Ihr Auftrag vom ...", line "<Anzahl> STK <Kurs> EUR <Kurswert> EUR", "Einmalige Kosten", "Zu Lasten ... Betrag EUR"
    private fun ersteSparkasse(f: String): Abrechnung? {
        val t = Regex("""\b(Kauf|Verkauf)\s+(?:Marktplatz|börslich|außerbörslich|Kapitalmaßnahme)""").find(f) ?: return null
        val richtung = if (t.groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val ik = Regex("""Auftragsnummer\s+\S+\s+($ISINRE)\s+(.+?)\s+(?:Kupon|Limit|Börse|Marktplatz|Nominale|Währung|Ausführungszeit)""").find(f) ?: return null
        val isin = ik.groupValues[1]
        val tag = dateOf(Regex("""Schlusstag:\s*(\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        val stueck: Double
        val kurswert: Double
        val kursW: String
        val kurs: Double
        val q1 = Regex("""($NUM) STK ($NUM) ($WAEHR) ($NUM) ($WAEHR)""").find(f)
        val q2 = Regex("""\bSTK\s+($NUM)\s+($WAEHR)\s+($NUM)(?:\s+[A-Za-z]+(?: [A-Za-z]+)?)?\s+($NUM)\s+($WAEHR)""").find(f)
        if (q1 != null) {
            stueck = numberFrom(q1.groupValues[1]) ?: return null; kurs = numberFrom(q1.groupValues[2]) ?: return null
            kursW = q1.groupValues[3]; kurswert = numberFrom(q1.groupValues[4]) ?: return null
            if (q1.groupValues[5] != kursW) return null
        } else if (q2 != null) {
            stueck = numberFrom(q2.groupValues[1]) ?: return null; kursW = q2.groupValues[2]; kurs = numberFrom(q2.groupValues[3]) ?: return null
            kurswert = numberFrom(q2.groupValues[4]) ?: return null
            if (q2.groupValues[5] != kursW) return null
        } else return null
        if (kotlin.math.abs(stueck * kurs - kurswert) > maxOf(0.06, 0.004 * kurswert)) return null
        // Foreign currency: converted market value in euro
        val euro = if (kursW == "EUR") kurswert else Regex("""Umgerechneter Kurswert\s+($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val kosten = Regex("""Einmalige Kosten\s+($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) }
        var gebuehr = kosten ?: 0.0
        var steuer = 0.0
        if (kosten == null) {
            // Items of the form "<Beschriftung> <Betrag>- EUR" (minus or plus after the amount), such as expenses, KESt on capital gains, total costs
            val fen = f.substring(t.range.last)
            val gesehen = HashSet<String>()
            for (m in Regex("""(Inl\. WP - Spesen|Gesamtkosten und -gebühren|KESt auf Kursgewinne|KESt)\s+($NUM)([+-]?)\s+EUR""").findAll(fen)) {
                if (!gesehen.add(m.groupValues[1])) continue
                val v = numberFrom(m.groupValues[2]) ?: return null
                if (m.groupValues[1].startsWith("KESt")) steuer += v else gebuehr += v
            }
        }
        val summe = Regex("""Zu (Lasten|Gunsten)\s+\S+\s+\d{2}\.\d{2}\.\d{4}\s+($NUM)\s+EUR""").find(f) ?: return null
        if ((summe.groupValues[1] == "Lasten") != (richtung == Richtung.KAUF)) return null
        val gesamt = numberFrom(summe.groupValues[2]) ?: return null
        if (!addsUp(richtung, euro, gebuehr, steuer, gesamt)) return null
        return finishedState(Broker.ERSTE, Roh(richtung, isin, sanitized(ik.groupValues[2]), stueck, kurs, kursW, euro, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ DADAT Bank (Bankhaus Schelhammer & Schattera, Schelhammer Capital Bank)

    private fun dadat(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d)) return null
        return if (Regex("""Geschäftsart:\s*(?:Kauf|Verkauf)""").containsMatchIn(f)) dadatStatement(f) else dadatBooking(f)
    }

    // "Abrechnungsauskunft": transaction type, addition/disposal in shares, title with ISIN, price, market value and Zu Lasten/Gunsten
    private fun dadatStatement(f: String): Abrechnung? {
        val richtung = if (Regex("""Geschäftsart:\s*Kauf""").containsMatchIn(f)) Richtung.KAUF else Richtung.VERKAUF
        val stueck = Regex("""(?:Zugang|Abgang):\s*($NUM)\s*Stk""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val tm = Regex("""Titel:\s*($ISINRE)\s+(.+?)\s+(?:Kurs:|Handelsplatz:)""").find(f) ?: return null
        val kurs = Regex("""\bKurs:\s*($NUM)\s*EUR""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val kw = Regex("""Kurswert:\s*-?\s*($AT_NUM)\s*EUR""").find(f)?.let { austrianNumber(it.groupValues[1]) } ?: return null
        val tag = flexibleDate(Regex("""Schlusstag:\s*(\d{1,2}\.\d{1,2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        val summe = Regex("""Zu (Lasten|Gunsten)\s+.+?\s-?($AT_NUM)\s*EUR""").find(f) ?: return null
        if ((summe.groupValues[1] == "Lasten") != (richtung == Richtung.KAUF)) return null
        val gesamt = austrianNumber(summe.groupValues[2]) ?: return null
        if (kotlin.math.abs(stueck * kurs - kw) > maxOf(0.06, 0.004 * kw)) return null
        // Without stated items the market value must equal the amount
        if (!addsUp(richtung, kw, 0.0, 0.0, gesamt)) return null
        return finishedState(Broker.DADAT, Roh(richtung, tm.groupValues[1], sanitized(tm.groupValues[2]), stueck, kurs, "EUR", kw, "EUR", tag))
    }

    // "Buchungsbestaetigung": "Kauf Depot <Nummer> ISIN <ISIN> <Name> <Anzahl> STK Kurs <Kurs> Kurswert -<Betrag> EUR", then trading expenses
    private fun dadatBooking(f: String): Abrechnung? {
        val bm = Regex("""(Kauf|Verkauf)\s+Depot\s+\S+\s+ISIN\s+($ISINRE)\s+(.+?)\s+($NUM)\s+STK\s+Kurs\s+($NUM)\s+Kurswert\s+-?($NUM)\s+EUR""").find(f) ?: return null
        val richtung = if (bm.groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val stueck = numberFrom(bm.groupValues[4]) ?: return null
        val kurs = numberFrom(bm.groupValues[5]) ?: return null
        val kw = numberFrom(bm.groupValues[6]) ?: return null
        val gesamt = Regex("""Betrag in EUR\s+-?($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val tag = dateOf(Regex("""Buchungsdatum:\s*(\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        if (kotlin.math.abs(stueck * kurs - kw) > maxOf(0.06, 0.004 * kw)) return null
        var gebuehr = 0.0
        var steuer = 0.0
        val rest = f.substring(bm.range.last)
        val gesehen = HashSet<String>()
        for (m in Regex("""(DADAT Handelsspesen|Handelsspesen|Clearing Gebühr|Spesen|KEST)\s+-?($NUM)\s+EUR""").findAllSparingly(rest)) {
            if (!gesehen.add(m.groupValues[1])) continue
            val v = numberFrom(m.groupValues[2]) ?: return null
            if (m.groupValues[1] == "KEST") steuer += v else gebuehr += v
        }
        if (!addsUp(richtung, kw, gebuehr, steuer, gesamt)) return null
        return finishedState(Broker.DADAT, Roh(richtung, bm.groupValues[2], sanitized(bm.groupValues[3]), stueck, kurs, "EUR", kw, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ Commerzbank

    // The documents set words with spaces between the letters (word boundaries are lost in the process), other versions deliver each
    // word separately. Therefore read on the text without any space; only the WKN is found via the words of the text.
    // The document states only the WKN, no ISIN: without an ISIN in the text, the WKN counts as the id (the app also searches securities via the
    // WKN). The amount of the booking is before taxes.
    internal fun compacted(s: String) = s.filter { !it.isWhitespace() }

    private val CB_POSTEN = Regex("""(?:\d+(?:,\d+)?%)?([A-Za-zäöüÄÖÜß\-.]+):($WAEHR)($NUM)(-?)""")
    private val CB_ENTGELT = setOf("Provision", "Gesamtprovision", "Minimumprovision", "Sockelbetrag")

    private fun commerz(d: Doc): Abrechnung? {
        val k = compacted(d.flach)
        if (k.contains("Storno", ignoreCase = true)) return null
        val titel = Regex("""Wertpapier(ver)?kauf""").findAllSparingly(k).toList()
        if (titel.size != 1) return null
        val richtung = if (titel[0].groupValues[1].isEmpty()) Richtung.KAUF else Richtung.VERKAUF
        val tag = dateOf(Regex("""Geschäftstag:(\d{2}\.\d{2}\.\d{4})""").find(k)?.groupValues?.get(1) ?: return null) ?: return null
        // Name and WKN: area below "Wertpapier-Bezeichnung Wertpapierkennnummer"; the WKN is the first word with six characters and
        // one digit in this area
        val kopf = Regex("""Wertpapier-BezeichnungWertpapierkennnummer(.+?)(?:Nennwert|IhreOrder|Handelszeit)""").find(k) ?: return null
        val bereich = kopf.groupValues[1]
        // If the WKN is at the end of the name line (also with letter-spaced text), it is the last six characters of the line
        val wknForm = Regex("""(?=[A-Z0-9]*\d)[A-Z0-9]{6}""")
        val kz = d.zeilen.map { compacted(it) }
        val hi = kz.indexOfFirst { it.startsWith("Wertpapier-Bezeichnung") && it.endsWith("Wertpapierkennnummer") }
        val zeileWkn = if (hi >= 0) kz.getOrNull(hi + 1)?.takeIf { it.length > 6 && wknForm.matches(it.takeLast(6)) } else null
        val wkn = zeileWkn?.takeLast(6) ?: d.flach.split(' ').firstOrNull { wknForm.matches(it) && bereich.contains(it) } ?: return null
        val isinImText = Regex("""ISIN[:\s]*($ISINRE)""").find(d.flach)?.groupValues?.get(1)
        val kennung = isinImText ?: wkn
        // If the letter-spaced text is already unspaced when read ("SAP SE 716460"), the line carries the word boundaries itself
        val nameZeile = if (zeileWkn != null) d.zeilen.getOrNull(hi + 1)?.takeIf { it.endsWith(" $wkn") }
            ?.substringBeforeLast(" $wkn")?.trim()?.takeIf { it.contains(' ') } else null
        val name = nameZeile ?:(zeileWkn?.dropLast(6) ?: bereich.substringBefore(wkn)).replace(Regex("""(?<=[a-zäöü])(?=[A-Z])"""), " ").ifBlank { kennung }
        // Shares, price and market value: "St.<Anzahl><Waehrung><Kurs>" or for partial executions the total line
        val summe = Regex("""SummeSt\.($NUM)($WAEHR)($NUM)($WAEHR)($NUM)""").find(k)
        val stueck: Double
        val waehrung: String
        val kurs: Double?
        val kw: Double
        if (summe != null) {
            if (summe.groupValues[2] != summe.groupValues[4]) return null
            stueck = numberFrom(summe.groupValues[1]) ?: return null
            waehrung = summe.groupValues[2]
            kurs = null
            kw = numberFrom(summe.groupValues[5]) ?: return null
        } else {
            val einzel = Regex("""St\.($NUM)($WAEHR)($NUM)(?:Netto)?(?=Kurswert:|Eigene|Fremde|IBAN|Nennwert)""").findAllSparingly(k).toList()
            val kwm = Regex("""Kurswert:($WAEHR)($NUM)""").find(k) ?: return null
            if (einzel.size != 1) return null
            if (kwm.groupValues[1] != einzel[0].groupValues[2]) return null
            stueck = numberFrom(einzel[0].groupValues[1]) ?: return null
            waehrung = einzel[0].groupValues[2]
            kurs = numberFrom(einzel[0].groupValues[3]) ?: return null
            kw = numberFrom(kwm.groupValues[2]) ?: return null
        }
        // The booking amount is after "Zu Ihren Lasten/Gunsten vor Steuern": currency, value date, currency, amount
        val buchung = Regex("""ZuIhren(Lasten|Gunsten)vorSteuern.*?($WAEHR)\d{2}\.\d{2}\.\d{4}($WAEHR)($NUM)""").find(k) ?: return null
        if ((buchung.groupValues[1] == "Lasten") != (richtung == Richtung.KAUF) || buchung.groupValues[3] != waehrung) return null
        val betrag = numberFrom(buchung.groupValues[4]) ?: return null
        // Items between market value and booking line; "Summe Entgelte" and "Summe Kosten" replace their individual items
        val postenStart = summe?.range?.last?.plus(1) ?: k.indexOf("Kurswert:").takeIf { it >= 0 } ?: 0
        if (postenStart > buchung.range.first) return null
        val postenText = k.substring(postenStart, buchung.range.first).replace("EigeneEntgelte", "|").replace("FremdeKosten", "|")
        var summeEntgelte: Double? = null
        var summeKosten: Double? = null
        var entgelte = 0.0
        var kosten = 0.0
        for (m in CB_POSTEN.findAllSparingly(postenText)) {
            val label = m.groupValues[1]
            if (label == "Kurswert") continue
            if (m.groupValues[2] != waehrung) return null
            val v = numberFrom(m.groupValues[3]) ?: return null
            when {
                label == "SummeEntgelte" -> summeEntgelte = v
                label == "SummeKosten" -> summeKosten = v
                label in CB_ENTGELT -> entgelte += v
                else -> kosten += v
            }
        }
        val gebuehr = (summeEntgelte ?: entgelte) + (summeKosten ?: kosten)
        if (!addsUp(richtung, kw, gebuehr, 0.0, betrag)) return null
        // Front-end load in the market value (funds): rate in percent of the market value including the load
        var brutto = kw
        var davon = 0.0
        if (richtung == Richtung.KAUF) {
            val p = Regex("""Kurswertsind($NUM)%Ausgabeaufschlag""").find(k)?.let { numberFrom(it.groupValues[1]) }
            if (p != null && p > 0.0 && p < 10.0) {
                davon = kotlin.math.round(kw * p / (100.0 + p) * 100.0) / 100.0
                brutto = kw - davon
            }
        }
        val fee = gebuehr + davon
        return finishedState(
            Broker.COMMERZBANK,
            Roh(richtung, kennung, name, stueck, null, null, brutto, waehrung, tag, if (waehrung == "EUR") fee else 0.0, if (waehrung == "EUR") emptyMap() else mapOf(waehrung to fee), 0.0),
        )
    }

    // ------------------------------------------------------------------ Degiro (transaction overview)

    // The transaction overview lists one line per trade: "TT-MM-JJJJ HH:MM PRODUKT ISIN Boerse Anzahl Kurs Wert in
    // Lokalwaehrung Wert [Wechselkurs] Gebuehr Gesamt". The currency is before or after the amount depending on the language. Read
    // only if price times quantity, exchange rate and total add up; the column titles in the many languages are irrelevant for that.
    // Account statements (description instead of exchange and quantity) have a different pattern and are not read.
    private val DG_ZEILE = Regex("""^(\d{2}-\d{2}-\d{4})\s+\d{2}:\d{2}\s+(.+?)\s+($ISINRE)\s+((?:[A-Z][A-Z0-9]{1,4}\s+){1,3}-?\d+(?:[.,]\d+)?\s+.*)$""")
    private val DG_ZAHL = Regex("-?$NUM")
    private val DG_WAEHR = Regex(WAEHR)

    private val DG_START = Regex("""(?=\b\d{2}-\d{2}-\d{4} \d{2}:\d{2} )""")

    // Lines from the continuous text so that the line breaks of the text extraction do not matter
    internal fun degiroLines(d: Doc): List<String> = d.flach.split(DG_START).map { it.trim() }.filter { DG_ZEILE.containsMatchIn(it) }

    private fun degiro(d: Doc): Abrechnung? {
        val zeilen = degiroLines(d)
        if (zeilen.size != 1) return null
        // Convert English and Swiss notation (1,082.50 and 1'275.15) into German
        val zeile = BrokerPdfFormate.englishToGerman(zeilen[0].replace(Regex("""(?<=\d)'(?=\d)"""), ""))
        val m = DG_ZEILE.find(zeile) ?: return null
        val tag = runCatching { LocalDate.parse(m.groupValues[1].split('-').reversed().joinToString("-")) }.getOrNull() ?: return null
        val tokens = m.groupValues[4].split(" ").filter { it.isNotEmpty() }
        // Exchange code (capital letters), then the quantity
        var i = 0
        while (i < tokens.size && !DG_ZAHL.matches(tokens[i])) i++
        if (i >= tokens.size) return null
        val menge = numberWithSign(tokens[i]) ?: return null
        val rest = tokens.drop(i + 1)
        if (rest.isEmpty()) return null
        val vorn = DG_WAEHR.matches(rest[0])
        val betraege = ArrayList<Pair<String, Double>>()
        val lose = ArrayList<Double>()
        var k = 0
        while (k < rest.size) {
            val t = rest[k]
            val n = rest.getOrNull(k + 1)
            if (vorn && DG_WAEHR.matches(t) && n != null && DG_ZAHL.matches(n)) { betraege += t to (numberWithSign(n) ?: return null); k += 2 }
            else if (!vorn && DG_ZAHL.matches(t) && n != null && DG_WAEHR.matches(n)) { betraege += n to (numberWithSign(t) ?: return null); k += 2 }
            else if (DG_ZAHL.matches(t)) { lose += numberWithSign(t) ?: return null; k++ }
            else break
        }
        if (menge == 0.0 || betraege.size < 2) return null
        // Price, value in local currency, value, fee, total. Without a fee column (four amounts), total equals value.
        // Newer overviews state the currency only for price and local value; value, fees and total then stand as bare
        // numbers. This applies only without an exchange rate (value equals local value), because otherwise the account currency is not in the document.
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
        // Buy: value negative, sell: value positive; costs are negative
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
        return finishedState(
            Broker.DEGIRO,
            Roh(richtung, m.groupValues[3], sanitized(m.groupValues[2]), kotlin.math.abs(menge), kurs, kursW, kotlin.math.abs(wert), wertW, tag,
                if (wertW == "EUR") kosten else 0.0, if (wertW == "EUR") emptyMap() else mapOf(wertW to kosten)),
        )
    }

    private fun numberWithSign(s: String): Double? = numberFrom(s.removePrefix("-"))?.let { if (s.startsWith("-")) -it else it }

    // ------------------------------------------------------------------ Peaks

    // Overview "Deine Transaktionen in dieser Periode": per line date, time, type, fund, ISIN, exchange, percent, quantity, price and
    // amount in euro. Above the table is the category (Kosten, Auszahlung Dividenden, Wechselgeld). For costs Peaks sells units
    // and keeps the proceeds as a fee. Lines of type "Unbekannt" are not read.
    private val PK_ZEILE = Regex("""(\d{2}-\d{2}-\d{4}) (\d{2}:\d{2}) (Kauf|Verkauf|Unbekannt) (.+?) ($ISINRE) (.+?) -?\d+(?:[.,]\d+)? (-?[\d.,]+) (-?[\d.,]+) (-?[\d.,]+)(?= |$)""")

    // Lines of the text, each with a flag "is under the category Kosten"
    internal fun peaksLines(d: Doc): List<Pair<Boolean, String>> {
        val f = d.flach
        var ab = 0
        var kosten = false
        val erg = ArrayList<Pair<Boolean, String>>()
        for (m in PK_ZEILE.findAllSparingly(f)) {
            val kopf = f.substring(ab, m.range.first)
            // A new table heading ("Datum Zeit Typ ...") begins a new category; without a heading the previous one continues to apply
            if (Regex("""\bDatum\b""").containsMatchIn(kopf)) kosten = Regex("""\bKosten\b""").containsMatchIn(kopf)
            erg += kosten to m.value
            ab = m.range.last + 1
        }
        return erg
    }

    private val PK_TAUSENDER = Regex("""^-?[1-9]\d{0,2}(?:\.\d{3})+$""")

    // Number in English ("1.50") or German notation ("1,50", "1.000")
    private fun peaksNumber(s: String): Double? = when {
        PK_TAUSENDER.matches(s) -> s.replace(".", "").toDoubleOrNull()
        Regex("""\.\d+$""").containsMatchIn(s) && !s.contains(',') -> s.toDoubleOrNull()
        else -> numberWithSign(s)
    }

    private fun peaks(d: Doc): Abrechnung? {
        val zeilen = peaksLines(Doc(d.zeilen.joinToString("\n").removePrefix("Kosten ")))
        // The flag comes from the part (prefix "Kosten ") or from the header of the document
        val kosten = d.zeilen.firstOrNull()?.startsWith("Kosten ") == true || peaksLines(d).singleOrNull()?.first == true
        if (zeilen.size != 1) return null
        val m = PK_ZEILE.find(zeilen[0].second) ?: return null
        val richtung = when (m.groupValues[3]) { "Kauf" -> Richtung.KAUF; "Verkauf" -> Richtung.VERKAUF; else -> return null }
        val tag = runCatching { LocalDate.parse(m.groupValues[1].split('-').reversed().joinToString("-")) }.getOrNull() ?: return null
        val stueck = peaksNumber(m.groupValues[7]) ?: return null
        val kurs = peaksNumber(m.groupValues[8]) ?: return null
        val betrag = peaksNumber(m.groupValues[9])?.let { kotlin.math.abs(it) } ?: return null
        if (stueck <= 0.0 || kurs <= 0.0 || betrag <= 0.0) return null
        // The amount is rounded to cents, the quantity has eight places
        if (kotlin.math.abs(stueck * kurs - betrag) > 0.006 + 0.002 * betrag) return null
        val gebuehr = if (kosten && richtung == Richtung.VERKAUF) betrag else 0.0
        return finishedState(Broker.PEAKS, Roh(richtung, m.groupValues[5], sanitized(m.groupValues[4]), stueck, null, null, betrag, "EUR", tag, gebuehr))
    }

    // Amount with sign in front, also with spaces after it ("- 1.000,00"); returned without sign
    private const val SN = """-?\s?$NUM"""
    private fun sn(s: String): Double? = numberFrom(s.replace(" ", "").removePrefix("-"))

    // ------------------------------------------------------------------ Volksbanken, GLS, MLP, Weberbank, Merkur, UmweltBank (layout "Wertpapier Abrechnung")

    // These banks print the layout of DKB ("Wertpapier Abrechnung Kauf", "Nominale Wertpapierbezeichnung ISIN (WKN)"). Unlike
    // for DKB, the strict check applies here: market value, items and Ausmachender Betrag (net amount) must add up, otherwise the document is not
    // read (the gap filling of the DKB layout would swallow bonuses and unknown items). A bonification lowers the market value.
    private fun volksbank(d: Doc): Abrechnung? {
        val a = BrokerPdfFormate.dkb(d, Broker.VOLKSBANK) ?: return null
        val f = d.flach
        val endb = Regex("""Ausmachender Betrag\s+(?:($NUM)-?\s*($WAEHR)|($WAEHR)\s+($NUM)-?)""").find(f)?.let { numberFrom(it.groupValues[1].ifBlank { it.groupValues[4] }) } ?: return null
        if (a.waehrung != "EUR" || a.gebuehrFremd.isNotEmpty() || a.brutto == null) return null
        val bonus = if (a.richtung == Richtung.KAUF) Regex("""(?:Kundenbonifikation|Bonifikation|Rabatt)(?: [\d,]+ ?%(?: vom Kurswert)?)? ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: 0.0 else 0.0
        val brutto = a.brutto - bonus
        if (brutto <= 0.0) return null
        // The items must come from the text itself: otherwise the reconciliation of the DKB layout cuts the fee in case of a bonus
        // or adds what is missing from the final amount. Check directly against the items stated in the text.
        val fen = BrokerPdfFormate.windowOf(f, Regex("""Kurswert\s+$NUM-?\s*$WAEHR"""), Regex("""Ausmachender Betrag"""))
        val roh = BrokerPdfFormate.itemOf(fen)
        if (roh.fremd.isNotEmpty()) return null
        if (!addsUp(a.richtung, brutto, roh.gebuehr, roh.steuer, endb)) return null
        return a.copy(
            brutto = brutto,
            kurs = if (bonus == 0.0) a.kurs else brutto / a.stueck,
            gebuehr = roh.gebuehr,
            steuer = roh.steuer,
        )
    }

    // ------------------------------------------------------------------ Vanguard (Vanguard Group Europe)

    // "Wertpapierabrechnung: Kauf/Verkauf" with labels and values; on a sell taxes follow, last is the amount in euro.
    private fun vanguard(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d)) return null
        val t = Regex("""Wertpapierabrechnung: (Kauf|Verkauf)""").findAllSparingly(f).toList()
        if (t.size != 1) return null
        val richtung = if (t[0].groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val isin = Regex("""ISIN ($ISINRE)""").find(f)?.groupValues?.get(1) ?: return null
        val name = Regex("""Wertpapierbezeichnung (.+?) ISIN""").find(f)?.groupValues?.get(1)?.let { sanitized(it) } ?: isin
        val stueck = Regex("""Nominal / Stück ($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val kurs = Regex("""Kurs \(Stückpreis\) EUR ($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val kwm = Regex("""Kurswert EUR ($NUM)""").find(f) ?: return null
        val kw = numberFrom(kwm.groupValues[1]) ?: return null
        val tag = dateOf(Regex("""Ausführungstag / -zeit (\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        if (kotlin.math.abs(stueck * kurs - kw) > maxOf(0.06, 0.004 * kw)) return null
        val fenster = f.substring(kwm.range.last + 1).substringBefore("Abrechnungskonto")
        var steuer = 0.0
        for (m in Regex("""(?:Kapitalertragsteuer|Solidaritätszuschlag|Kirchensteuer) EUR ($NUM)""").findAll(fenster)) steuer += numberFrom(m.groupValues[1]) ?: return null
        val summen = Regex("""EUR ($NUM)""").findAll(fenster).toList()
        val gesamt = summen.lastOrNull()?.let { numberFrom(it.groupValues[1]) } ?: return null
        if (!addsUp(richtung, kw, 0.0, steuer, gesamt)) return null
        return finishedState(Broker.VANGUARD, Roh(richtung, isin, name, stueck, kurs, "EUR", kw, "EUR", tag, 0.0, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ apoBank

    // "Wertpapierabrechnung / Transaktion: Kauf" with labels and colon; amounts in the currency of the trade, credit
    // or debit in euro (with exchange rate for foreign currency).
    private fun apobank(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d)) return null
        val t = Regex("""Transaktion: (Kauf|Verkauf)""").findAllSparingly(f).toList()
        if (t.size != 1) return null
        val richtung = if (t[0].groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val tag = dateOf(Regex("""Schlusstag: (\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        val wp = Regex("""Wertpapierbezeichnung: (.+?) ISIN: ($ISINRE)""").find(f) ?: return null
        val stueck = Regex("""Nominal / Stück: ($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val kurs = Regex("""Ausführungspreis: ($WAEHR) ($NUM)""").find(f) ?: return null
        val kw = Regex("""Kurswert: ($WAEHR) -?($NUM)""").find(f) ?: return null
        val w = kw.groupValues[1]
        if (kw.groupValues[1] != kurs.groupValues[1]) return null
        val kwBetrag = numberFrom(kw.groupValues[2]) ?: return null
        if (kotlin.math.abs(stueck * (numberFrom(kurs.groupValues[2]) ?: return null) - kwBetrag) > maxOf(0.06, 0.004 * kwBetrag)) return null
        val ausm = Regex("""Ausmachender Betrag: ($WAEHR) -?($NUM)""").find(f) ?: return null
        if (ausm.groupValues[1] != w) return null
        val ausmBetrag = numberFrom(ausm.groupValues[2]) ?: return null
        // Without stated items the market value must equal the amount
        if (!addsUp(richtung, kwBetrag, 0.0, 0.0, ausmBetrag)) return null
        val euro = Regex("""(?:Gutschrift|Belastung) - EUR .*? EUR -?($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) }
        val brutto: Double
        if (w == "EUR") brutto = kwBetrag else {
            val fx = Regex("""Devisenkurs: EUR/$w ($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
            if (euro == null || kotlin.math.abs(kwBetrag / fx - euro) > 0.02 + 0.002 * euro) return null
            brutto = euro
        }
        return finishedState(Broker.APOBANK, Roh(richtung, wp.groupValues[2], sanitized(wp.groupValues[1]), stueck, null, null, brutto, "EUR", tag))
    }

    // ------------------------------------------------------------------ Targobank

    // "Effektenabrechnung" with "Transaktionstyp Kauf/Verkauf", WKN / ISIN, Kurs or Preis, Kurswert, Provision and the booking on the account
    private fun targobank(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d)) return null
        val t = Regex("""Transaktionstyp (Kauf|Verkauf)""").findAllSparingly(f).toList()
        if (t.size != 1) return null
        val richtung = if (t[0].groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val stueck = Regex("""Stück ($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val wp = Regex("""Wertpapier (.+?) WKN / ISIN [A-Z0-9]{6} / ($ISINRE)""").find(f) ?: return null
        val tag = dateOf(Regex("""Schlusstag(?: / Handelszeit)? (\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        val kw = Regex("""Kurswert ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val kurs = Regex("""(?:\bKurs|Preis vom \d{1,2}\. \p{L}+ \d{4}) ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        if (kotlin.math.abs(stueck * kurs - kw) > maxOf(0.06, 0.004 * kw)) return null
        val buchung = Regex("""(Belastung|Gutschrift) (?:Ihres|auf Ihrem) Kontos? mit Wertstellung zum \d{1,2}\. \p{L}+ \d{4} Konto-Nr\. \S+ ($NUM) EUR""").find(f) ?: return null
        if ((buchung.groupValues[1] == "Belastung") != (richtung == Richtung.KAUF)) return null
        val betrag = numberFrom(buchung.groupValues[2]) ?: return null
        val kwStart = f.indexOf("Kurswert")
        if (kwStart < 0 || kwStart > buchung.range.first) return null
        val fen = f.substring(kwStart, buchung.range.first)
        var gebuehr = 0.0
        val gesehen = HashSet<String>()
        for (m in Regex("""(Provision|Fremde Spesen|Fremde Gebühren|Courtage|Entgelt|Gebühr|Spesen) ($NUM) EUR""").findAll(fen)) {
            if (gesehen.add(m.groupValues[1])) gebuehr += numberFrom(m.groupValues[2]) ?: return null
        }
        if (!addsUp(richtung, kw, gebuehr, 0.0, betrag)) return null
        return finishedState(Broker.TARGOBANK, Roh(richtung, wp.groupValues[2], sanitized(wp.groupValues[1]), stueck, kurs, "EUR", kw, "EUR", tag, gebuehr))
    }

    // ------------------------------------------------------------------ Tradegate AG

    // "Wertpapierabrechnung" with "Orderart Kauf/Verkauf", shares executed, market value, items, taxes and Ausmachender Betrag
    private fun tradegate(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d)) return null
        val t = Regex("""Orderart (Kauf|Verkauf)""").findAllSparingly(f).toList()
        if (t.size != 1) return null
        val richtung = if (t[0].groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val isin = Regex("""ISIN ($ISINRE)""").find(f)?.groupValues?.get(1) ?: return null
        val name = Regex("""Wertpapier (.+?) Verwahrart""").find(f)?.groupValues?.get(1)?.let { sanitized(it) } ?: isin
        val stueck = Regex("""Stück ausgeführt ($NUM)""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val kurs = Regex("""Ausführungskurs ($NUM) EUR""").find(f)?.let { numberFrom(it.groupValues[1]) } ?: return null
        val tag = dateOf(Regex("""Handelstag/-zeit (\d{2}\.\d{2}\.\d{4})""").find(f)?.groupValues?.get(1) ?: return null) ?: return null
        val kwm = Regex("""Kurswert ($NUM) EUR""").find(f) ?: return null
        val kw = numberFrom(kwm.groupValues[1]) ?: return null
        if (kotlin.math.abs(stueck * kurs - kw) > maxOf(0.06, 0.004 * kw)) return null
        val ausm = Regex("""Ausmachender Betrag ($NUM) EUR""").find(f) ?: return null
        val betrag = numberFrom(ausm.groupValues[1]) ?: return null
        val fenStart = kwm.range.last + 1
        if (fenStart > ausm.range.first) return null
        val fen = f.substring(fenStart, ausm.range.first)
        var gebuehr = 0.0
        var steuer = 0.0
        for (m in Regex("""(Orderprovision|Provision|Fremde Gebühren und Spesen|Handelsplatzgebühr|Entgelt) ($NUM) EUR""").findAll(fen)) gebuehr += numberFrom(m.groupValues[2]) ?: return null
        for (m in Regex("""Abgeführte[rn]? (?:Kapitalertragsteuer|Solidaritätszuschlag|Kirchensteuer) -?($NUM) EUR""").findAll(fen)) steuer += numberFrom(m.groupValues[1]) ?: return null
        if (!addsUp(richtung, kw, gebuehr, steuer, betrag)) return null
        return finishedState(Broker.TRADEGATE, Roh(richtung, isin, name, stueck, kurs, "EUR", kw, "EUR", tag, gebuehr, emptyMap(), steuer))
    }

    // ------------------------------------------------------------------ Quirin Bank

    private val QU_START = Regex("""^(?:Kauf|Verkauf)$""")

    // Two layouts: new (currency before the amount, sign with space) and old (table, currency after the amount).
    // Foreign currency: market value and items state the euro equivalent after them; checked in euro.
    private fun quirion(d: Doc): Abrechnung? {
        val f = d.flach
        if (isCancellation(d) || Regex("""Kurswert""").findAllSparingly(f).count() != 1) return null
        val t = Regex("""\b(Kauf|Verkauf)\s+(?:Referenz|ISIN)""").find(f) ?: return null
        val richtung = if (t.groupValues[1] == "Kauf") Richtung.KAUF else Richtung.VERKAUF
        val isin = Regex("""ISIN\s+($ISINRE)""").find(f)?.groupValues?.get(1) ?: return null
        val stueck = (Regex("""Nominal\s*/\s*Stück\s+($NUM)\s+ST\b""").find(f) ?: Regex("""\bST\s+($NUM)\s+ISIN""").find(f))
            ?.let { numberFrom(it.groupValues[1]) } ?: return null
        val name = (Regex("""Wertpapierbezeichnung\s+(.+?)\s+ISIN""").find(f) ?: Regex("""Nominal/Stück\s+(.+?)\s+ST\s+$NUM\s+ISIN""").find(f))
            ?.groupValues?.get(1)?.let { sanitized(it) } ?: isin
        val tag = dateAfter(f, Regex("""Handelstag\s*/\s*-?\s*[Zz]eit\s+(\d{2}\.\d{2}\.\d{4})""")) ?: return null
        val km = Regex("""\bKurs\s+(?:($WAEHR)\s+($NUM)|($NUM)\s+($WAEHR))""").find(f) ?: return null
        val kursW = km.groupValues[1].ifBlank { km.groupValues[4] }
        val kurs = numberFrom(km.groupValues[2].ifBlank { km.groupValues[3] }) ?: return null
        val kw = Regex("""Kurswert\s+(?:($WAEHR)\s+($SN)|($SN)\s*($WAEHR)(?:\s+($SN)\s*EUR)?)""").find(f) ?: return null
        val kwW = kw.groupValues[1].ifBlank { kw.groupValues[4] }
        val kwBetrag = sn(kw.groupValues[2].ifBlank { kw.groupValues[3] }) ?: return null
        if (kwW != kursW) return null
        val kwEuro = if (kwW == "EUR") kwBetrag else sn(kw.groupValues[5]) ?: return null
        if (kwW != "EUR" && kotlin.math.abs(stueck * kurs - kwBetrag) > maxOf(0.06, 0.004 * kwBetrag)) return null
        // Items between market value and Ausmachender Betrag, once per label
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
            // In the new layout taxes are before the Ausmachender Betrag (after taxes), in the old one they are booked separately
            if (m.groupValues[1] in setOf("Kapitalertragsteuer", "Solidaritätszuschlag", "Kirchensteuer")) steuer += euro else gebuehr += euro
        }
        val ausm = Regex("""Ausmachender Betrag\s+(?:vor Steuer(?:n|\(n\))?\s+)?(?:EUR\s+($SN)|($SN)\s*EUR)""").find(f)
            ?.let { sn(it.groupValues[1].ifBlank { it.groupValues[2] }) } ?: return null
        if (!addsUp(richtung, kwEuro, gebuehr, steuer, ausm)) return null
        return finishedState(Broker.QUIRION, Roh(richtung, isin, name, stueck, kurs, kursW, kwEuro, "EUR", tag, gebuehr, emptyMap(), steuer))
    }
}
