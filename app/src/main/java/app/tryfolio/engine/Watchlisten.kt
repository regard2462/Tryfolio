package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Derivative
import app.tryfolio.data.WatchMeta
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.data.isOption
import app.tryfolio.data.Watchliste

// Mehrere benannte Watchlists (seit 0.76). Die erste Liste liegt im Konto unter ersteListe (der alte Speicherplatz
// der einen Watchlist), alle weiteren unter weitereListen. Account.watchlist ist die Vereinigung aller Listen.
object Watchlisten {

    const val MAX_NAME = 30

    private fun gueltig(a: Account, i: Int): Boolean = i in 0 until 1 + a.weitereListen.size

    // Die Liste i mit neuen Symbolen.
    fun setze(a: Account, i: Int, symbole: List<String>): Account = when {
        !gueltig(a, i) -> a
        i == 0 -> a.copy(ersteListe = symbole)
        else -> a.copy(weitereListen = a.weitereListen.mapIndexed { k, l -> if (k == i - 1) l.copy(symbole = symbole) else l })
    }

    // Die Liste i mit neuen Gewichten (Prozent je Symbol); leer loescht sie.
    fun setzeGewichte(a: Account, i: Int, gewichte: Map<String, Double>): Account = when {
        !gueltig(a, i) -> a
        i == 0 -> a.copy(ersteListeGewichte = gewichte)
        else -> a.copy(weitereListen = a.weitereListen.mapIndexed { k, l -> if (k == i - 1) l.copy(gewichte = gewichte) else l })
    }

    // Gewichte fuer die Symbole einer Liste, auf 100 Prozent normiert. Nur Symbole der Liste mit Gewicht ueber null zaehlen,
    // ohne ein solches Gewicht bleibt die Karte leer (gleich gewichtet).
    fun normiere(symbole: List<String>, gewichte: Map<String, Double>): Map<String, Double> {
        val ok = symbole.distinct().filter { s -> gewichte[s]?.let { it > 0.0 && it.isFinite() } == true }
        val summe = ok.sumOf { gewichte.getValue(it) }
        if (ok.isEmpty() || !(summe > 0.0)) return emptyMap()
        return ok.associateWith { gewichte.getValue(it) / summe * 100.0 }
    }

    // Anteile (Summe 1) aller Symbole der Liste, leer = gleich gewichtet. Ein Wert ohne Gewicht (spaeter dazugekommen)
    // zaehlt mit dem Mittel der uebrigen.
    fun anteile(symbole: List<String>, gewichte: Map<String, Double>): Map<String, Double> {
        val liste = symbole.distinct()
        val n = normiere(liste, gewichte)
        if (n.isEmpty()) return emptyMap()
        val mittel = n.values.average()
        val roh = liste.associateWith { n[it] ?: mittel }
        val summe = roh.values.sum()
        return roh.mapValues { it.value / summe }
    }

    // Betrag je Symbol fuer die Analyse als Portfolio: gesamt n mal jeWert, nach Gewicht verteilt, ohne Gewichte gleich.
    fun betraege(symbole: List<String>, gewichte: Map<String, Double>, jeWert: Double = 1000.0): Map<String, Double> {
        val liste = symbole.distinct()
        if (liste.isEmpty()) return emptyMap()
        val a = anteile(liste, gewichte)
        return if (a.isEmpty()) liste.associateWith { jeWert } else a.mapValues { it.value * jeWert * liste.size }
    }

    // Positionen einer fremden Person (Symbol, Wert oder Anteil) als Liste mit Gewichten in Prozent: nur Positionen mit Symbol
    // und Wert ueber null, doppelte Symbole zusammen, groesste zuerst, hoechstens hoechstens, Summe 100.
    fun ausPositionen(positionen: List<Pair<String?, Double>>, hoechstens: Int = 20): List<Pair<String, Double>> {
        val summen = LinkedHashMap<String, Double>()
        positionen.forEach { (s, w) ->
            val sym = s?.trim().orEmpty()
            if (sym.isNotEmpty() && w > 0.0 && w.isFinite()) summen[sym] = (summen[sym] ?: 0.0) + w
        }
        val oben = summen.entries.sortedByDescending { it.value }.take(hoechstens.coerceAtLeast(1))
        val gesamt = oben.sumOf { it.value }
        if (oben.isEmpty() || !(gesamt > 0.0)) return emptyList()
        return oben.map { it.key to it.value / gesamt * 100.0 }
    }

    // Indizes der Listen, auf denen das Symbol steht.
    fun listenMit(a: Account, symbol: String): Set<Int> =
        a.watchlisten.mapIndexedNotNull { i, l -> if (symbol in l.symbole || l.hebel.any { it.id == symbol }) i else null }.toSet()

    // Neue leere Liste am Ende; ohne Namen keine.
    fun neu(a: Account, name: String): Account {
        val n = name.trim().take(MAX_NAME)
        if (n.isEmpty()) return a
        return a.copy(weitereListen = a.weitereListen + Watchliste(n, id = neueKennung()))
    }

    // Feste Kennung einer Liste: bleibt beim Umbenennen, Verschieben und Loeschen anderer Listen gleich
    fun neueKennung(): String = Trading.newId("wl", System.currentTimeMillis())

    // Jede Liste ohne Kennung bekommt eine; ohne fehlende Kennung bleibt das Konto, wie es ist
    fun kennungenVergeben(a: Account): Account {
        if (a.watchlisten.all { it.id.isNotBlank() }) return a
        return a.copy(
            ersteListeId = a.ersteListeId.ifBlank { neueKennung() },
            weitereListen = a.weitereListen.map { if (it.id.isBlank()) it.copy(id = neueKennung()) else it },
        )
    }

    fun umbenennen(a: Account, i: Int, name: String): Account {
        val n = name.trim().take(MAX_NAME)
        if (n.isEmpty() || !gueltig(a, i)) return a
        return if (i == 0) a.copy(ersteListeName = n)
        else a.copy(weitereListen = a.weitereListen.mapIndexed { k, l -> if (k == i - 1) l.copy(name = n) else l })
    }

    // Die letzte Liste bleibt immer. Wird die erste geloescht, rueckt die naechste an ihren Platz.
    fun loeschen(a: Account, i: Int): Account {
        if (a.weitereListen.isEmpty() || !gueltig(a, i)) return a
        if (i == 0) {
            val n = a.weitereListen.first()
            return a.copy(ersteListe = n.symbole, ersteListeName = n.name, ersteListeGewichte = n.gewichte, ersteListeHebel = n.hebel, ersteListeId = n.id, weitereListen = a.weitereListen.drop(1))
        }
        return a.copy(weitereListen = a.weitereListen.filterIndexed { k, _ -> k != i - 1 })
    }

    // Das Symbol steht danach genau auf den Listen aus wahl. Bezugskurs wie beim einfachen Hinzufuegen.
    fun waehlen(a: Account, symbol: String, price: Double, now: Long, wahl: Set<Int>): Account {
        var r = a
        for (i in a.watchlisten.indices) {
            val drin = symbol in r.watchlisten[i].symbole
            if (i in wahl && !drin) r = Trading.watch(r, symbol, price, now, i)
            else if (i !in wahl && drin) r = Trading.unwatch(r, symbol, i)
        }
        return r
    }

    // Zwei Staende zusammenfuehren: erste Listen vereinigt, weitere Listen gleichen Namens vereinigt, die uebrigen dazu.
    fun vereinigen(alt: Account, neu: Account): Account {
        val weitere = alt.weitereListen.toMutableList()
        neu.weitereListen.forEach { n ->
            val k = weitere.indexOfFirst { it.name.equals(n.name, ignoreCase = true) }
            if (k < 0) weitere += n
            else weitere[k] = weitere[k].copy(
                symbole = (weitere[k].symbole + n.symbole).distinct(),
                hebel = (weitere[k].hebel + n.hebel).distinctBy { it.id },
                gewichte = weitere[k].gewichte + n.gewichte.filterKeys { it !in weitere[k].gewichte },
            )
        }
        return alt.copy(
            ersteListe = (alt.ersteListe + neu.ersteListe).distinct(),
            ersteListeGewichte = alt.ersteListeGewichte + neu.ersteListeGewichte.filterKeys { it !in alt.ersteListeGewichte },
            ersteListeName = alt.ersteListeName.ifBlank { neu.ersteListeName },
            ersteListeHebel = (alt.ersteListeHebel + neu.ersteListeHebel).distinctBy { it.id },
            ersteListeId = alt.ersteListeId.ifBlank { neu.ersteListeId },
            weitereListen = weitere,
        )
    }

    // ------------------------------------------------------------ Hebelprodukte (0.84)
    // Calls, Puts und Knock-outs lassen sich beobachten. Faktor-Zertifikate nicht: ihr Preis haengt vom Weg ab (Tagesstand), und
    // der wird nur fuer Produkte im Depot fortgeschrieben.
    fun beobachtbar(d: Derivative): Boolean = !d.kind.isFactor

    private fun hebelSetze(a: Account, i: Int, hebel: List<Derivative>): Account = when {
        !gueltig(a, i) -> a
        i == 0 -> a.copy(ersteListeHebel = hebel)
        else -> a.copy(weitereListen = a.weitereListen.mapIndexed { k, l -> if (k == i - 1) l.copy(hebel = hebel) else l })
    }

    fun hebelBeobachtet(a: Account, id: String): Boolean = a.watchlisten.any { l -> l.hebel.any { it.id == id } }

    fun hebelFinden(a: Account, id: String): Derivative? = a.watchlisten.firstNotNullOfOrNull { l -> l.hebel.firstOrNull { it.id == id } }

    // Auf Liste liste setzen. Der Bezugskurs (Preis des Produkts in Euro) steht wie bei Aktien in watchMeta, unter der Kennung.
    fun hebelDazu(a: Account, d: Derivative, preis: Double, now: Long, liste: Int = 0): Account {
        if (!beobachtbar(d)) return a
        val l = liste.coerceIn(0, a.weitereListen.size)
        val ziel = a.watchlisten[l].hebel
        if (ziel.any { it.id == d.id }) return a
        val alt = a.watchMeta[d.id]
        val meta = if (hebelBeobachtet(a, d.id)) a.watchMeta else if (preis > 0) {
            a.watchMeta + (d.id to WatchMeta(now, preis, firstAddedAt = alt?.ersterZeitpunkt ?: now, firstPrice = alt?.ersterKurs ?: preis))
        } else a.watchMeta
        // Ein Produkt, das auf einer anderen Liste schon als ausgeknockt steht, behaelt diesen Stand
        val stand = hebelFinden(a, d.id) ?: d
        return hebelSetze(a, l, ziel + stand).copy(watchMeta = meta)
    }

    // Von Liste liste oder, ohne Angabe, von allen Listen entfernen. Der Eintrag in watchMeta bleibt wie bei Aktien.
    fun hebelWeg(a: Account, id: String, liste: Int? = null): Account {
        var r = a
        for (i in a.watchlisten.indices) {
            if (liste != null && liste != i) continue
            r = hebelSetze(r, i, r.watchlisten[i].hebel.filter { it.id != id })
        }
        return r
    }

    // Das Produkt steht danach genau auf den Listen aus wahl.
    fun hebelWaehlen(a: Account, d: Derivative, preis: Double, now: Long, wahl: Set<Int>): Account {
        var r = a
        for (i in a.watchlisten.indices) {
            val drin = r.watchlisten[i].hebel.any { it.id == d.id }
            if (i in wahl && !drin) r = hebelDazu(r, d, preis, now, i)
            else if (i !in wahl && drin) r = hebelWeg(r, d.id, i)
        }
        return r
    }

    // Knock-out beobachteter Produkte: beruehrt der aktuelle Kurs des Basiswerts die Schwelle, bleibt das Produkt ausgeknockt
    // (mit Restwert), auch wenn der Kurs sich erholt. Gibt dasselbe Konto zurueck, wenn sich nichts aendert. Tagesextreme
    // zaehlen hier nicht, nur der letzte frische Kurs.
    fun hebelPflegen(a: Account, quotes: Map<String, app.tryfolio.data.Quote>, now: Long): Account {
        fun neu(d: Derivative): Derivative {
            if (!d.kind.isKnockout || d.isKnockedOut) return d
            val q = quotes[d.underlying]?.takeIf { Trading.isQuoteFresh(it, now) } ?: return d
            return if (Pricing.isKnockedOut(d, q.price, q.fx)) d.copy(knockedOutAt = now, restwert = Pricing.restwert(d, q.price, q.fx)) else d
        }
        var geaendert = false
        val l0 = a.ersteListeHebel.map { d -> neu(d).also { if (it !== d) geaendert = true } }
        val weitere = a.weitereListen.map { l ->
            val h = l.hebel.map { d -> neu(d).also { if (it !== d) geaendert = true } }
            if (h == l.hebel) l else l.copy(hebel = h)
        }
        return if (!geaendert) a else a.copy(ersteListeHebel = l0, weitereListen = weitere)
    }

    // Aktiensplit des Basiswerts: Basispreis, Schwelle und Bezugsverhaeltnis laufen mit, wie bei Produkten im Depot. Gilt nur,
    // wenn das Produkt vor dem Split beobachtet wurde. Gibt dasselbe Konto zurueck, wenn nichts betroffen ist.
    fun hebelSplit(a: Account, symbol: String, r: Double, splitTag: Long): Account {
        fun neu(d: Derivative): Derivative =
            if (d.underlying != symbol || (a.watchMeta[d.id]?.addedAt ?: Long.MAX_VALUE) >= splitTag) d
            else d.copy(strike = d.strike / r, barrier = d.barrier / r, ratio = d.ratio / r)
        var geaendert = false
        val l0 = a.ersteListeHebel.map { d -> neu(d).also { if (it != d) geaendert = true } }
        val weitere = a.weitereListen.map { l ->
            val h = l.hebel.map { d -> neu(d).also { if (it != d) geaendert = true } }
            if (h == l.hebel) l else l.copy(hebel = h)
        }
        return if (!geaendert) a else a.copy(ersteListeHebel = l0, weitereListen = weitere)
    }

    // Kurs eines beobachteten Produkts wie ein Wertpapierkurs: Preis in Euro, Vortagspreis aus dem Vortagskurs des Basiswerts.
    // Ausgeknockt: Restwert ohne Tagesveraenderung. Ohne Kurs des Basiswerts null.
    fun hebelQuote(d: Derivative, quotes: Map<String, app.tryfolio.data.Quote>, now: Long, rate: Double, name: String): app.tryfolio.data.Quote? {
        val u = quotes[d.underlying]
        val spot = u?.price ?: 0.0
        if (!d.isKnockedOut && !(spot > 0.0 && spot.isFinite())) return null
        val preis = Trading.priceOf(d.id, d.underlying, d, quotes, now, rate)
        if (!(preis > 0.0)) return null
        val vor = if (d.isKnockedOut || u == null || !(u.prevClose > 0.0)) 0.0 else Pricing.price(d, u.prevClose, now, u.fx, rate)
        return app.tryfolio.data.Quote(symbol = d.id, name = name, price = preis, prevClose = vor, updatedAt = u?.updatedAt ?: 0L)
    }

    // Abgelaufener Optionsschein; er bleibt noch VERFALL_SITZUNGEN Handelstage auf der Liste (mit Hinweis) und wird dann entfernt.
    fun hebelAbgelaufen(d: Derivative, now: Long): Boolean = d.kind.isOption && d.expiry in 1..now

    const val VERFALL_SITZUNGEN = 3

    // Handelstage (Montag bis Freitag) nach dem Verfallstag bis einschliesslich heute, in der Zeit der Boerse
    fun sitzungenSeitVerfall(expiry: Long, now: Long): Int {
        val zone = app.tryfolio.engine.MarketHours.zone
        val von = java.time.Instant.ofEpochMilli(expiry).atZone(zone).toLocalDate()
        val bis = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        var n = 0
        var t = von.plusDays(1)
        while (!t.isAfter(bis)) {
            if (t.dayOfWeek != java.time.DayOfWeek.SATURDAY && t.dayOfWeek != java.time.DayOfWeek.SUNDAY) n++
            t = t.plusDays(1)
        }
        return n
    }

    // Wie viele Handelstage der abgelaufene Optionsschein noch auf der Liste bleibt; null, wenn er nicht abgelaufen ist
    fun verfallRest(d: Derivative, now: Long): Int? =
        if (!hebelAbgelaufen(d, now)) null else (VERFALL_SITZUNGEN - sitzungenSeitVerfall(d.expiry, now)).coerceAtLeast(0)

    // Entfernt abgelaufene Optionsscheine, deren Frist um ist, aus allen Listen. Gibt dasselbe Konto zurueck, wenn nichts zu tun ist.
    fun abgelaufeneEntfernen(a: Account, now: Long): Account {
        val weg = a.hebelAlle.filter { verfallRest(it, now) == 0 }.map { it.id }.distinct()
        return weg.fold(a) { acc, id -> hebelWeg(acc, id) }
    }
}
