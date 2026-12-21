package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Typ

// [Grosses Ganzes 0.73] Impact network "Was heisst das fuer mich?": from an influencing factor to countries, industries and one's
// own securities in portfolio and watchlist. The display names a direction only if it is documented (edge with direction
// or measured price sensitivity); otherwise it only says "affected". There is no numeric value for the effect.
object Wirkungsnetz {
    // gemessen: +1 or -1 if the security's price sensitivity to this factor is documented, otherwise null
    class Wirkung(val bestand: Bestand, val kante: Einflussverzeichnis.Kante, val gemessen: Int?) {
        // Direction of the display: measured before documented edge; 0 = only affected
        val richtung: Int get() = gemessen ?: kante.richtung
        val art: Einflussverzeichnis.Art get() = if (gemessen != null) Einflussverzeichnis.Art.GEMESSEN else kante.art
    }

    class Eintrag(
        val groesse: Einflussverzeichnis.Groesse, val laender: List<String>, val branchen: List<String>,
        val depot: List<Wirkung>, val watchlist: List<Wirkung>, val belege: List<String>,
    ) {
        // Sum of the portfolio shares of the affected securities
        val depotAnteil: Double get() = depot.sumOf { it.bestand.gewicht }

        // [0.88 Welle 2] Of which the part held via ETFs in the portfolio (look-through)
        val etfAnteil: Double get() = depot.sumOf { it.bestand.ueberEtf }
        val treffer: Int get() = depot.size + watchlist.size
    }

    // Which factor of price sensitivity matches an influencing factor; null if none matches
    fun factorFor(groesse: String): Empfindlichkeit.Faktor? = when (groesse) {
        "zins" -> Empfindlichkeit.Faktor.ZINS10J
        "oel" -> Empfindlichkeit.Faktor.OEL
        "dollar" -> Empfindlichkeit.Faktor.DOLLAR
        "china" -> Empfindlichkeit.Faktor.CHINA
        "halbleiter" -> Empfindlichkeit.Faktor.HALBLEITER
        "rohstoff:KUPFER" -> Empfindlichkeit.Faktor.KUPFER
        "rohstoff:GOLD" -> Empfindlichkeit.Faktor.GOLD
        else -> null
    }

    // Measured direction of a security against a factor: only with a documented relationship
    fun measuredDirection(e: Empfindlichkeit.Ergebnis?, groesse: String): Int? {
        val f = factorFor(groesse) ?: return null
        val k = e?.koeffizienten?.firstOrNull { it.faktor == f && it.urteil == Empfindlichkeit.Urteil.BELEGT } ?: return null
        return if (k.wert > 0) 1 else -1
    }

    // Entry of a factor; null if it is unknown or expired. depot: positions with share, watchlist: without.
    fun entryFor(
        i: Einflussverzeichnis.Index, id: String, depot: List<Bestand>, watchlist: List<Bestand>,
        messungen: Map<String, Empfindlichkeit.Ergebnis>, heute: Long,
        // [0.88, Nr. 18] Revenue per country from the annual report (symbol to year and shares): a country also affects companies that
        // make at least PolitikWirkung0912.MIN_UMSATZ of their revenue there, not only those based there. landName: display name (alpha-2, German).
        umsatz: Map<String, Pair<Int, Map<String, Double>>> = emptyMap(), landName: (String, Boolean) -> String = { a, _ -> a },
    ): Eintrag? {
        // A country as a factor: the securities based or doing business there (country sheet, structural problems)
        if (id.startsWith("land:")) {
            val a2 = id.removePrefix("land:")
            val land = Einflussverzeichnis.Groesse(id, Typ.LAND, "", "", "", "", 0L, 0L)
            val kante = Einflussverzeichnis.Kante(id, Einflussverzeichnis.Ziel(Einflussverzeichnis.ZielArt.LAND, a2), Einflussverzeichnis.Art.ABGELEITET, 0, "Sitz oder Taetigkeitsland des Werts", 0L, 0L)
            fun holdingsThere(b: List<Bestand>) = b.mapNotNull { x ->
                val u = umsatz[x.wert.symbol]?.let { (jahr, m) -> (m[a2] ?: 0.0).takeIf { it >= PolitikWirkung0912.MIN_UMSATZ }?.let { jahr to it } }
                when {
                    u != null -> {
                        fun evidenceOf(de: Boolean) = app.tryfolio.i18n.Politik0912Texte.text(de, "beleg.land", landName(a2, de), PolitikWirkung0912.percentOf(u.second), u.first.toString())
                        Wirkung(x, Einflussverzeichnis.Kante(id, kante.ziel, Einflussverzeichnis.Art.ABGELEITET, 0, evidenceOf(true), 0L, 0L, belegEn = evidenceOf(false)), null)
                    }
                    x.wert.land == a2 || x.wert.sitz == a2 -> Wirkung(x, kante, null)
                    else -> null
                }
            }.sortedByDescending { it.bestand.gewicht }
            return Eintrag(land, listOf(a2), emptyList(), holdingsThere(depot), holdingsThere(watchlist), emptyList())
        }
        val g = i.groessen[id] ?: return null
        if (g.ablauf != 0L && g.ablauf < heute) return null
        val kanten = Einflussverzeichnis.edgesFrom(i, id, heute)
        fun effects(b: List<Bestand>) = Einflussverzeichnis.affectsPortfolio(i, id, b, heute).map {
            Wirkung(it.bestand, it.kante, measuredDirection(messungen[it.bestand.wert.symbol], id))
        }
        return Eintrag(
            g, Einflussverzeichnis.countriesOf(i, id, heute), Einflussverzeichnis.sectorsOf(i, id, heute),
            effects(depot), effects(watchlist),
            kanten.map { it.beleg }.filter { it.isNotBlank() }.distinct(),
        )
    }

    // Order of the overview: factors with hits in the portfolio first (by portfolio share), then watchlist, then by type
    fun overviewOf(
        i: Einflussverzeichnis.Index, depot: List<Bestand>, watchlist: List<Bestand>, messungen: Map<String, Empfindlichkeit.Ergebnis>, heute: Long,
    ): List<Eintrag> =
        i.groessen.keys.mapNotNull { entryFor(i, it, depot, watchlist, messungen, heute) }
            .filter { it.groesse.typ != Typ.ROHSTOFF || it.treffer > 0 }
            .sortedWith(compareByDescending<Eintrag> { it.depotAnteil }.thenByDescending { it.watchlist.size }.thenBy { it.groesse.typ.ordinal }.thenBy { it.groesse.id })

    // [0.75] Expired factors (without a new einfluss.json): the overview hides them and names count and expiry.
    fun isHiddenByAge(i: Einflussverzeichnis.Index, heute: Long): Pair<Int, Long>? = Einflussverzeichnis.expiredDrivers(i, heute)

    // [0.75] Expiry (days since 1970) of a single factor if it has passed; otherwise null
    fun isExpired(i: Einflussverzeichnis.Index, id: String, heute: Long): Long? =
        i.groessen[id]?.ablauf?.takeIf { it != 0L && it < heute }

    // Factors that hit at least one position
    fun withHits(e: List<Eintrag>): List<Eintrag> = e.filter { it.treffer > 0 }
}
