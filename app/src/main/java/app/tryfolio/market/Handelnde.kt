package app.tryfolio.market

// Who trades a security: members of the House, senators and the government with their reported transactions of the
// last twelve months, investors with the change in the last reported quarter (13F), combined per
// person. Whether a person rather buys or sells is decided by the estimated sum (middle of the ranges).
object Handelnde {

    enum class Gruppe { HAUS, SENAT, REGIERUNG, INVESTOR }

    enum class Richtung { KAUF, VERKAUF, GEMISCHT, HALTEN }

    // A person with all their transactions; schluessel is the route of their page.
    data class Person(val gruppe: Gruppe, val schluessel: String, val name: String, val geschaefte: List<Kongress.Geschaeft>, val kennung: String = "")

    data class Eintrag(
        val gruppe: Gruppe,
        val schluessel: String,
        val name: String,
        val kaeufe: Int = 0,
        val verkaeufe: Int = 0,
        val kaufSumme: Double = 0.0,
        val verkaufSumme: Double = 0.0,
        val letzte: Long = 0L,
        // Investors: change in the last quarter; holdings (financial disclosure): GLEICH.
        val wandel: Investoren.Wandel? = null,
        // Investors: share of the reported portfolio (0..1).
        val anteil: Double = 0.0,
        // Investors and holdings: reference date (ISO).
        val stichtag: String = "",
        val firma: String = "",
        // Key as with following (k:, n:, r: or i: with identifier), for the profile picture.
        val kennung: String = "",
        // Members of Congress, Senate, government: the individual transactions with the security, newest first.
        val geschaefte: List<Kongress.Geschaeft> = emptyList(),
        // Investors: shares and value (dollars) at the reference date, shares in the quarter before (null without a previous quarter).
        val stueck: Double = 0.0,
        val stueckVorher: Double? = null,
        val wert: Double = 0.0,
    ) {
        val richtung: Richtung get() = when (wandel) {
            Investoren.Wandel.NEU, Investoren.Wandel.ERHOEHT -> Richtung.KAUF
            Investoren.Wandel.VERRINGERT, Investoren.Wandel.VERKAUFT -> Richtung.VERKAUF
            Investoren.Wandel.GLEICH -> Richtung.HALTEN
            null -> when {
                kaufSumme > verkaufSumme * 1.5 -> Richtung.KAUF
                verkaufSumme > kaufSumme * 1.5 -> Richtung.VERKAUF
                else -> Richtung.GEMISCHT
            }
        }
    }

    // Types that count for the direction: stocks, funds and others with a ticker; options and bonds do not.
    private val ARTEN = setOf("ST", "EF", "OT")

    // Transactions of the last tage days with a matching ticker, per person.
    fun tradesOf(personen: List<Person>, passt: (String) -> Boolean, jetzt: Long, tage: Int = 365): List<Eintrag> {
        val grenze = jetzt - tage * 86_400_000L
        return personen.mapNotNull { p ->
            val l = p.geschaefte.filter { g ->
                g.datum >= grenze && g.typ in ARTEN && g.kuerzel?.let(passt) == true && (g.kauf || g.verkauf)
            }
            if (l.isEmpty()) return@mapNotNull null
            val k = l.filter { it.kauf }
            val v = l.filter { it.verkauf }
            Eintrag(
                p.gruppe, p.schluessel, p.name, k.size, v.size, k.sumOf { it.mitte }, v.sumOf { it.mitte }, l.maxOf { it.datum }, kennung = p.kennung,
                geschaefte = l.sortedByDescending { it.datum },
            )
        }
    }

    // Investors who held the security in the last or second-to-last quarter, with the change.
    // faktor (ticker, after, up to): splits between the reference dates; the share count of the previous quarter is then stated in the denomination
    // of the current quarter.
    fun investorEntries(liste: List<Investoren.Investor>, passt: (String) -> Boolean): List<Eintrag> =
        investorEntries(liste, app.tryfolio.engine.SplitFaktoren::factorBetween, passt)

    fun investorEntries(
        liste: List<Investoren.Investor>, faktor: (String, Long, Long) -> Double, passt: (String) -> Boolean,
    ): List<Eintrag> = liste.mapNotNull { inv ->
        val q = inv.aktuell ?: return@mapNotNull null
        fun piecesOf(qu: Investoren.Quartal?) = qu?.positionen.orEmpty().filter { it.art == "aktie" && it.kuerzel?.let(passt) == true }
        val jetzt = piecesOf(q)
        val vorher = piecesOf(inv.vorher)
        if (jetzt.isEmpty() && vorher.isEmpty()) return@mapNotNull null
        val n = jetzt.sumOf { it.stueck }
        fun dayOf(iso: String?) = runCatching { java.time.LocalDate.parse(iso!!.trim()).toEpochDay() * 86_400_000L }.getOrDefault(0L)
        val von = dayOf(inv.vorher?.stichtag)
        val bis = dayOf(q.stichtag)
        val a = if (jetzt.isEmpty()) vorher.sumOf { it.stueck }
        else vorher.sumOf { it.stueck * (faktor(it.kuerzel.orEmpty(), von, bis).takeIf { f -> f > 0 && f.isFinite() } ?: 1.0) }
        val wandel = when {
            jetzt.isEmpty() -> Investoren.Wandel.VERKAUFT
            inv.vorher == null -> Investoren.Wandel.GLEICH
            vorher.isEmpty() -> Investoren.Wandel.NEU
            n > a * 1.005 -> Investoren.Wandel.ERHOEHT
            n < a * 0.995 -> Investoren.Wandel.VERRINGERT
            else -> Investoren.Wandel.GLEICH
        }
        val summe = q.summe.takeIf { it > 0 } ?: q.positionen.sumOf { it.wert }
        Eintrag(
            Gruppe.INVESTOR, inv.id, inv.name, wandel = wandel, firma = inv.firma, stichtag = q.stichtag, kennung = "i:${inv.id}",
            anteil = if (summe > 0) jetzt.sumOf { it.wert } / summe else 0.0,
            stueck = n, stueckVorher = if (inv.vorher != null) a else null, wert = jetzt.sumOf { it.wert },
        )
    }

    // Holding according to the financial disclosure (for instance of the Vice President): holds the security at the reference date.
    fun holdingOf(gruppe: Gruppe, schluessel: String, name: String, b: Politik.Bestand?, passt: (String) -> Boolean, kennung: String = ""): Eintrag? {
        if (b == null || b.positionen.none { p -> Politik.tickerOf(p.k)?.let(passt) == true }) return null
        return Eintrag(gruppe, schluessel, name, wandel = Investoren.Wandel.GLEICH, stichtag = b.stichtag, kennung = kennung)
    }

    // Summary: how many persons buy, sell, hold; a tendency only with a clear majority.
    data class Bild(val kaeufer: Int, val verkaeufer: Int, val halten: Int, val gemischt: Int) {
        val tendenz: Richtung? get() = when {
            kaeufer + verkaeufer == 0 -> null
            kaeufer >= verkaeufer * 1.5 && kaeufer > verkaeufer -> Richtung.KAUF
            verkaeufer >= kaeufer * 1.5 && verkaeufer > kaeufer -> Richtung.VERKAUF
            else -> Richtung.GEMISCHT
        }
    }

    fun pictureOf(e: List<Eintrag>) = Bild(
        e.count { it.richtung == Richtung.KAUF },
        e.count { it.richtung == Richtung.VERKAUF },
        e.count { it.richtung == Richtung.HALTEN },
        e.count { it.richtung == Richtung.GEMISCHT },
    )
}
