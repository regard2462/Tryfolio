package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import java.time.Instant
import java.time.ZoneId
import kotlin.math.pow

// Kompakte Dividendenangaben fuer Finanzen (Aktien) und Kennzahlen (ETFs) (5.97)
object DividendenUeberblick {
    data class Werte(
        val rendite: Double?,            // Dividendenrendite in %
        val jeAktieEuro: Double?,        // Summe der Ex-Tage der letzten 12 Monate je Aktie in EUR
        val wachstum: Double?,           // Wachstum pro Jahr in % (aus Analysis.dividends(...).growth)
        val quote: Double?,              // Ausschuettungsquote in %
        val naechsterExTag: Long?,       // ms
        val naechsteZahlung: Long?,      // ms
        val jahre: List<Pair<Int, Double>>, // volle Kalenderjahre (ohne das laufende), hoechstens die letzten 8, aufsteigend, EUR je Aktie
        val jahreErhoeht: Int = 0,       // volle Jahre in Folge, in denen die Jahressumme gestiegen ist (0.76)
        val wachstum5: Double? = null,   // Wachstum pro Jahr ueber genau fuenf volle Jahre in % (0.76)
        val kauftag: Long? = null,       // letzter Handelstag vor dem naechsten Ex-Tag in ms (0.76)
        val letzterExTag: Long? = null,  // juengster Ex-Tag der Historie in ms, wenn kein kuenftiger bekannt ist (Runde 8b)
        val laufend: Pair<Int, Double>? = null, // Summe des laufenden Jahres bis heute (Jahr, EUR je Aktie), null ohne Zahlung in diesem Jahr (Runde 26)
    )

    // Volle Jahre in Folge mit hoeherer Jahressumme als im Jahr davor, vom juengsten volle Jahr rueckwaerts. Luecken
    // im Kalender oder gleiche Summen beenden die Folge. full: volle Jahre aufsteigend.
    fun jahreInFolge(full: List<Pair<Int, Double>>): Int {
        var n = 0
        for (i in full.indices.reversed()) {
            if (i == 0) break
            val (jahr, summe) = full[i]
            val (vorJahr, vorSumme) = full[i - 1]
            if (jahr == vorJahr + 1 && vorSumme > 0 && summe > vorSumme * 1.001) n++ else break
        }
        return n
    }

    // [0.90] Sonderdividenden: eine Zahlung, die mehr als doppelt so hoch ist wie der Mittelwert (Median) der uebrigen Zahlungen der zwei Jahre davor
    // und danach, bei mindestens drei solchen Nachbarn. Sie zaehlt nicht als Erhoehung oder Senkung der laufenden Dividende (Costco: 15 $ neben 1 $).
    // Bei einer einzigen Zahlung im Jahr (Jahresdividende) faellt nur eine Zahlung auf, die ueber das Doppelte des Medians der Nachbarjahre springt.
    fun ohneSonder(events: List<MarketApi.DividendEvent>): List<MarketApi.DividendEvent> {
        if (events.size < 4) return events
        val zwei = 2 * 365L * 86_400_000L
        return events.filter { e ->
            val nachbarn = events.filter { it !== e && kotlin.math.abs(it.exDate - e.exDate) <= zwei && it.amount > 0 }.map { it.amount }.sorted()
            if (nachbarn.size < 3) return@filter true
            val med = if (nachbarn.size % 2 == 1) nachbarn[nachbarn.size / 2] else (nachbarn[nachbarn.size / 2 - 1] + nachbarn[nachbarn.size / 2]) / 2
            !(med > 0 && e.amount > 2.0 * med)
        }
    }

    // Jahre ohne Zahlung zwischen dem ersten und dem letzten Jahr der Reihe stehen mit 0 da (Aussetzer wie 2020 und 2021 bleiben
    // auf der Zeitachse sichtbar). Aufsteigende volle Jahre rein, aufsteigende volle Jahre raus.
    fun mitNulljahren(jahre: List<Pair<Int, Double>>): List<Pair<Int, Double>> {
        if (jahre.size < 2) return jahre
        val je = jahre.associate { it.first to it.second }
        return (jahre.first().first..jahre.last().first).map { it to (je[it] ?: 0.0) }
    }

    // Jahr einer einmaligen Spitze (Sonderdividende): ein Jahr weit ueber dem Mittel der anderen (Median mal 2,5), aber nicht, wenn die
    // Reihe stetig und stark steigt (die letzten drei Schritte je um mindestens 25 %, etwa 0,10, 0,20, 0,40, 0,80, 1,60). Mindestens vier Jahre.
    fun spitzenJahr(jahre: List<Pair<Int, Double>>): Int? {
        if (jahre.size < 4) return null
        val spitze = jahre.maxByOrNull { it.second } ?: return null
        val rest = jahre.filter { it !== spitze }.map { it.second }.sorted()
        val median = rest[rest.size / 2]
        if (!(median > 0.0) || spitze.second <= 2.5 * median) return null
        val letzte = jahre.takeLast(4).map { it.second }
        val stetig = spitze === jahre.last() && letzte.zipWithNext().all { (a, b) -> a > 0.0 && b >= a * 1.25 }
        return if (stetig) null else spitze.first
    }

    // Erhoehung einer angekuendigten Dividende gegen die letzte davor in Prozent; null bei gleicher oder kleinerer
    // Zahlung (Schwelle 0,5 %) oder ohne frueheren Ex-Tag in der Historie.
    fun erhoehung(betrag: Double, exMs: Long, historie: List<MarketApi.DividendEvent>): Double? {
        val davor = historie.filter { it.exDate < exMs - 5 * 86_400_000L && it.amount > 0 }.maxByOrNull { it.exDate } ?: return null
        if (betrag <= davor.amount * 1.005) return null
        return (betrag / davor.amount - 1.0) * 100.0
    }

    // Wachstum pro Jahr der letzten fuenf Intervalle (sechs volle Jahre in Folge); sonst null
    fun wachstumFuenf(full: List<Pair<Int, Double>>): Double? {
        val w = full.takeLast(6)
        if (w.size < 6 || w.last().first - w.first().first != 5 || w.first().second <= 0 || w.last().second <= 0) return null
        return ((w.last().second / w.first().second).pow(1.0 / 5.0) - 1.0) * 100.0
    }

    fun werte(
        events: List<MarketApi.DividendEvent>, renditeProfil: Double, quoteProfil: Double, exTag: Long, zahltag: Long,
        kursEuro: Double, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(),
        jeAktieProfilEuro: Double = 0.0, land: String = "US",
    ): Werte? {
        val d = Analysis.dividends(events, now, zone)
        // Ohne Zahlungen in der Historie die jaehrliche Dividende laut Profil (in EUR umgerechnet)
        val jeAktieEuro = d.trailing.takeIf { it > 0 } ?: jeAktieProfilEuro.takeIf { it > 0 }
        // Stammt der Betrag aus der Historie, gehoert die Rendite zu diesem Betrag (nicht zur trailing-Rendite der Quelle, die einen
        // anderen Zeitraum meint, Runde 8b, 977)
        val rendite = when {
            d.trailing > 0 && kursEuro > 0 -> d.trailing / kursEuro * 100.0
            renditeProfil > 0 -> renditeProfil
            jeAktieEuro != null && kursEuro > 0 -> jeAktieEuro / kursEuro * 100.0
            else -> null
        }
        // Ohne Zahlung und ohne Rendite im Profil gibt es keinen Abschnitt
        if (jeAktieEuro == null && rendite == null) return null
        val laufendesJahr = Instant.ofEpochMilli(now).atZone(zone).year
        // [0.90] Erhoehungen und das Wachstum zaehlen ohne Sonderdividenden; die Balken und die Summe der zwoelf Monate zeigen alle Zahlungen
        val volle = Analysis.dividends(ohneSonder(events), now, zone).byYear.filter { it.first < laufendesJahr }
        val naechster = exTag.takeIf { it > now - 86_400_000L }
        return Werte(
            rendite = rendite,
            jeAktieEuro = jeAktieEuro,
            wachstum = d.growth,
            quote = quoteProfil.takeIf { it > 0 },
            naechsterExTag = exTag.takeIf { it > now - 86_400_000L },
            naechsteZahlung = zahltag.takeIf { it > now - 86_400_000L },
            jahre = d.byYear.filter { it.first < laufendesJahr && it.second > 0 }.takeLast(8),
            jahreErhoeht = jahreInFolge(volle),
            wachstum5 = wachstumFuenf(volle),
            kauftag = naechster?.let { Alarmarten.letzterKauftag(it / 86_400_000L, land) * 86_400_000L + 43_200_000L },
            letzterExTag = events.filter { it.amount > 0 && it.exDate <= now }.maxOfOrNull { it.exDate },
            laufend = d.byYear.firstOrNull { it.first == laufendesJahr && it.second > 0 },
        )
    }

    // Jaehrlicher Bruttoertrag eines Bestands in EUR, vor Steuer
    fun jahresErtrag(jeAktieEuro: Double, stueck: Double): Double = jeAktieEuro * stueck
}
