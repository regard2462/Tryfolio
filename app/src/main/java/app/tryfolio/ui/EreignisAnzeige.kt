package app.tryfolio.ui

import app.tryfolio.engine.Gewinnueberraschung
import app.tryfolio.i18n.Ereignis0112Texte
import app.tryfolio.i18n.S
import kotlin.math.abs

// Texte der Ereigniszeilen aus Zahlen: Dividende je Aktie und Gewinn je Aktie gegen die Erwartung.
internal object EreignisAnzeige {

    // Die Dividenden aus dem Marktdienst stehen schon in Euro je Stueck (zum heutigen Kurs umgerechnet). Sie werden deshalb als Euro
    // in die Waehrung der Seite gebracht und nie noch einmal aus der Handelswaehrung des Werts.
    const val DIVIDENDE_WAEHRUNG = "EUR"

    // Betrag mit so wenigen Nachkommastellen wie noetig, mindestens zwei: 0,9800 wird 0,98, 0,1317 bleibt (vier Stellen tragen Information).
    fun kurz(text: String, deutsch: Boolean): String {
        val sep = if (deutsch) "," else "."
        return Regex("(?<=[0-9])" + Regex.escape(sep) + "([0-9]{3,})").replace(text) { m -> sep + m.groupValues[1].trimEnd('0').padEnd(2, '0') }
    }

    fun preis(umr: SeitenWaehrung, wert: Double, waehrung: String): String =
        kurz(umr.preis(wert, waehrung), app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE)

    // Zusatz vor dem Text einer vergangenen Zeile: das Jahr, wenn es nicht das laufende ist (Tag und Monat stehen im Datumsfeld); sonst null.
    fun jahrZusatz(ts: Long, jetzt: Long): String? {
        val zone = java.time.ZoneId.systemDefault()
        val j = java.time.Instant.ofEpochMilli(ts).atZone(zone).year
        return if (j == java.time.Instant.ofEpochMilli(jetzt).atZone(zone).year) null else j.toString()
    }

    fun dividendeText(betragEuro: Double, umr: SeitenWaehrung): String = preis(umr, betragEuro, DIVIDENDE_WAEHRUNG)

    // Vergangene Ex-Tage des Blatts: Zeitpunkt und Text je Dividende, deren Ex-Tag nicht nach jetzt liegt.
    class DividendenZeile(val ts: Long, val text: String)

    fun vergangeneDividenden(dividenden: List<app.tryfolio.market.MarketApi.DividendEvent>, jetzt: Long, umr: SeitenWaehrung): List<DividendenZeile> =
        dividenden.filter { it.exDate <= jetzt }.map { DividendenZeile(it.exDate, Ereignis0112Texte.t("div.jeAktie", dividendeText(it.amount, umr))) }

    // Gewinn je Aktie mit Erwartung. Stehen beide in verschiedenen Einheiten (Faktor ueber drei bei mehr als einer Einheit
    // Unterschied), steht nur das Ergebnis da, mit dem Hinweis, dass die Erwartung nicht vergleichbar ist.
    fun epsText(ist: Double, erwartet: Double, waehrung: String, umr: SeitenWaehrung): String =
        if (Gewinnueberraschung.vergleichbar(ist, erwartet)) S.epsStatt(preis(umr, ist, waehrung), preis(umr, erwartet, waehrung))
        else Ereignis0112Texte.t("eps.nichtVergleichbar", preis(umr, ist, waehrung))

    // Statt einer Prozentzahl, die nichts sagt (Erwartung nahe null, Vorzeichenwechsel): der Unterschied in der Waehrung mit
    // Vorzeichen. null, wenn die Prozentzahl etwas sagt oder sich nichts vergleichen laesst.
    fun unterschiedText(ist: Double, erwartet: Double, waehrung: String, umr: SeitenWaehrung): String? {
        if (!Gewinnueberraschung.vergleichbar(ist, erwartet) || Gewinnueberraschung.abweichung(ist, erwartet) == null) return null
        if (Gewinnueberraschung.prozentSinnvoll(ist, erwartet)) return null
        return vorzeichen(ist - erwartet) + preis(umr, abs(ist - erwartet), waehrung)
    }

    // Unterschied von Ergebnis und Erwartung in einer Waehrung, die schon in Anzeigeform vorliegt (Zahl in Seitenwaehrung).
    fun unterschiedAusText(ist: Double, erwartet: Double, zahl: (Double) -> String): String? {
        if (!Gewinnueberraschung.vergleichbar(ist, erwartet) || Gewinnueberraschung.abweichung(ist, erwartet) == null) return null
        if (Gewinnueberraschung.prozentSinnvoll(ist, erwartet)) return null
        return vorzeichen(ist - erwartet) + zahl(abs(ist - erwartet))
    }

    private fun vorzeichen(d: Double): String = if (d < 0) "−" else "+"
}
