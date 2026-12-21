package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lot
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min

// Vorabpauschale nach § 18 InvStG fuer das eigene Depot (reine Rechnung, alle Eingaben werden uebergeben).
// Je Anteil eines Fonds: Basisertrag = Kurs am Jahresanfang mal Basiszins mal 0,7. Er ist hoechstens der Mehrbetrag aus Kurs am
// Jahresende minus Kurs am Jahresanfang plus Ausschuettungen des Jahres. Die Vorabpauschale ist der Basisertrag minus die
// Ausschuettungen, nie unter null. Wer erst im Jahr kauft, bekommt fuer jeden vollen Kalendermonat vor dem Kaufmonat ein Zwoelftel
// weniger (§ 18 Abs. 2). Davon bleiben nach der Teilfreistellung (§ 20 InvStG) die Besteuerungsgrundlage, die als sonstiger Ertrag
// zuerst den Verlusttopf und den Sparer-Pauschbetrag des Folgejahres aufbraucht (Zufluss am ersten Werktag des Folgejahres, § 18 Abs. 3).
object Vorabpauschale {

    const val FAKTOR = 0.70

    val ZONE: ZoneId = ZoneId.of("Europe/Berlin")

    // Kaufposten einer Position, die noch im Depot liegen. Ohne Posten zaehlt die ganze Position als ein Kauf zum Zeitpunkt openedAt.
    // Summe der Posten ueber dem Bestand (nach Verkaeufen): auf den Bestand heruntergerechnet.
    fun posten(lots: List<Lot>, stueck: Double, openedAt: Long, jahr: Int, zone: ZoneId = ZONE): List<Posten> {
        if (stueck <= 0.0) return emptyList()
        val roh = if (lots.isEmpty()) listOf(Lot(stueck, 0.0, openedAt)) else lots.filter { it.qty > 0.0 }
        val summe = roh.sumOf { it.qty }
        if (summe <= 0.0) return emptyList()
        val f = if (summe > stueck) stueck / summe else 1.0
        return roh.map { l ->
            val tag = Instant.ofEpochMilli(l.ts).atZone(zone).toLocalDate()
            Posten(l.qty * f, if (tag.year == jahr) tag.monthValue else 0)
        }
    }

    // Verhaeltnis Kurs am Jahresanfang zum letzten Kurs der Reihe (gleiche Waehrung, so kuerzt sich Fremdwaehrung heraus).
    // Jahresanfang: Eroeffnung der ersten Kerze ab dem Jahresbeginn, gibt es noch keine, der letzte Schluss davor. null ohne Daten.
    fun verhaeltnisAnfang(kerzen: List<Candle>, jahrBeginn: Long): Double? {
        val k = kerzen.filter { it.close > 0.0 }.sortedBy { it.t }
        val letzt = k.lastOrNull()?.close ?: return null
        val start = k.firstOrNull { it.t >= jahrBeginn }?.let { if (it.open > 0.0) it.open else it.close }
            ?: k.lastOrNull { it.t < jahrBeginn }?.close ?: return null
        return start / letzt
    }

    fun jahrBeginn(jahr: Int, zone: ZoneId = ZONE): Long = LocalDate.of(jahr, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()

    // Ausschuettungen des Jahres einer Position je Stueck (brutto: Betrag plus einbehaltene Steuer)
    fun ausschuettungJeStueck(buchungen: List<Transaction>, schluessel: String, stueck: Double, jahr: Int, zone: ZoneId = ZONE): Double {
        if (stueck <= 0.0) return 0.0
        // Durch die Stueckzahl der Ausschuettung selbst: danach verkaufte oder gekaufte Stuecke aendern den Betrag je Stueck nicht
        val summe = buchungen.filter {
            it.type == TxType.DIVIDEND && it.posKey == schluessel && Instant.ofEpochMilli(it.ts).atZone(zone).year == jahr
        }.sumOf { (it.amount + it.tax) / (if (it.qty > 0.0) it.qty else stueck) }
        return max(0.0, summe)
    }

    // Ein Kaufposten, der noch im Depot liegt. monat: Kaufmonat 1 bis 12, wenn der Kauf im Jahr der Berechnung liegt, sonst 0.
    class Posten(val stueck: Double, val monat: Int = 0)

    // Anteil der Vorabpauschale, der fuer einen Posten gilt: zwoelf minus volle Monate vor dem Kaufmonat, durch zwoelf.
    fun monatsAnteil(monat: Int): Double = if (monat !in 1..12) 1.0 else (13 - monat) / 12.0

    // Ein Fonds. Alle Betraege in Euro; je Stueck sind die Werte je Anteil bei vollem Jahr.
    data class Fonds(
        val schluessel: String,
        val name: String,
        val stueck: Double,
        val kursAnfang: Double,
        val kursJetzt: Double,
        val wertAnfang: Double,
        val ausschuettung: Double,
        val basisertragJeStueck: Double,
        val deckelJeStueck: Double,
        val vorabJeStueck: Double,
        // Summe ueber alle Posten mit Zeitanteil, vor Teilfreistellung
        val vorab: Double,
        val teilfreistellung: Double,
        val gedeckelt: Boolean,
        val unterjaehrig: Boolean,
    ) {
        val steuerpflichtig: Double get() = vorab * (1.0 - teilfreistellung)
    }

    // Rechnet einen Fonds. kursAnfang: Rueckgabepreis am Jahresanfang, kursJetzt: heutiger Kurs (naeherungsweise Jahresende),
    // ausschuettung: Ausschuettungen des Jahres je Stueck, basiszins in Prozent.
    fun fonds(
        schluessel: String, name: String, posten: List<Posten>, kursAnfang: Double, kursJetzt: Double, ausschuettung: Double,
        basiszins: Double, teilfreistellung: Double,
    ): Fonds {
        val stueck = posten.sumOf { max(0.0, it.stueck) }
        val a = max(0.0, ausschuettung)
        val basis = max(0.0, kursAnfang) * max(0.0, basiszins) / 100.0 * FAKTOR
        val deckel = kursJetzt - kursAnfang + a
        val basisertrag = max(0.0, min(basis, deckel))
        val je = max(0.0, basisertrag - a)
        val summe = posten.sumOf { max(0.0, it.stueck) * je * monatsAnteil(it.monat) }
        return Fonds(
            schluessel, name, stueck, kursAnfang, kursJetzt, stueck * kursAnfang, a, basisertrag, deckel, je, summe, teilfreistellung.coerceIn(0.0, 1.0),
            gedeckelt = deckel < basis, unterjaehrig = posten.any { it.monat in 1..12 },
        )
    }

    data class Ergebnis(
        val fonds: List<Fonds>,
        val vorab: Double,
        val steuerpflichtig: Double,
        val verlusttopf: Double,
        val freibetrag: Double,
        val nachAbzug: Double,
        val steuer: Double,
        val kasse: Double,
    ) {
        val reicht: Boolean get() = kasse + 1e-9 >= steuer
    }

    // Summe ueber alle Fonds. satz: Abgeltungsteuer samt Soli als Anteil (0,26375). verlusttopf: Verlustvortrag der sonstigen
    // Ertraege, freibetrag: Sparer-Pauschbetrag des Folgejahres (ungenutzt).
    fun gesamt(fonds: List<Fonds>, satz: Double, verlusttopf: Double, freibetrag: Double, kasse: Double): Ergebnis {
        val vorab = fonds.sumOf { it.vorab }
        val pflicht = fonds.sumOf { it.steuerpflichtig }
        val nachTopf = max(0.0, pflicht - max(0.0, verlusttopf))
        val nach = max(0.0, nachTopf - max(0.0, freibetrag))
        return Ergebnis(fonds, vorab, pflicht, verlusttopf, freibetrag, nach, nach * satz, kasse)
    }
}
