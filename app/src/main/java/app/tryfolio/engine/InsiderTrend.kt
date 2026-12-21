package app.tryfolio.engine

// Insider trend of a stock (since 5.6): whether a company's leadership is buying or selling more in a period.
// Every person counts once, with the direction of their net transaction in the period, weighted by their relationship to the
// company. Sales from pre-arranged selling plans (US 10b5-1) count half. If the holding after the
// transaction is known (US, Form 4), the size counts too: someone who buys or sells a large part of their holding
// counts more than someone who only adds or gives up a few percent. Only buys and sells on the exchange, no
// grants, exercises or gifts.
object InsiderTrend {
    // Relationship to the company with weight.
    enum class Rolle(val gewicht: Double) {
        // Executive board, CEO, CFO, chair
        SPITZE(3.0),
        // other executives
        FUEHRUNG(2.0),
        // Supervisory board, directors
        AUFSICHT(1.5),
        // Major shareholders above 10 %, persons closely associated
        NAHE(1.0),
    }

    enum class Stufe { KLAR_VERKAUFEND, EHER_VERKAUFEND, GEMISCHT, EHER_KAUFEND, KLAR_KAUFEND }

    data class Geschaeft(
        val person: String,
        val rolle: Rolle,
        val kauf: Boolean,
        val betrag: Double,
        // JJJJ-MM-TT
        val tag: String,
        // Sale from a pre-arranged plan
        val plan: Boolean = false,
        // Share of one's own holding: for buys the amount bought relative to the holding afterwards, for sales the amount sold relative to the holding
        // before. null if the holding is not reported.
        val anteil: Double? = null,
    )

    data class Ergebnis(
        // -100 (only sales by the leadership) to +100 (only buys)
        val wert: Int,
        val stufe: Stufe,
        val kaeufer: Int,
        val verkaeufer: Int,
        val kaufBetrag: Double,
        val verkaufBetrag: Double,
        // Persons per role: buyers and sellers
        val nachRolle: Map<Rolle, Pair<Int, Int>>,
        // At least three different persons have bought within 30 days.
        val cluster: Boolean,
    )

    fun levelOf(wert: Int): Stufe = when {
        wert <= -50 -> Stufe.KLAR_VERKAUFEND
        wert < -15 -> Stufe.EHER_VERKAUFEND
        wert <= 15 -> Stufe.GEMISCHT
        wert < 50 -> Stufe.EHER_KAUFEND
        else -> Stufe.KLAR_KAUFEND
    }

    // Evaluation from abTag (JJJJ-MM-TT); null without buys or sales.
    fun evaluate(liste: List<Geschaeft>, abTag: String): Ergebnis? {
        val im = liste.filter { it.tag >= abTag && it.betrag > 0 }
        if (im.isEmpty()) return null
        // Per person: direction of the net transaction, highest role, sale only from plans
        data class Person(val kauf: Boolean, val rolle: Rolle, val nurPlan: Boolean, val kaufBetrag: Double, val verkaufBetrag: Double, val anteil: Double?)
        val personen = im.groupBy { it.person.trim().lowercase() }.mapNotNull { (_, g) ->
            val k = g.filter { it.kauf }.sumOf { it.betrag }
            val v = g.filter { !it.kauf }.sumOf { it.betrag }
            if (k == v) return@mapNotNull null
            val anteil = g.filter { it.kauf == (k > v) }.mapNotNull { it.anteil }.maxOrNull()
            Person(k > v, g.minByOrNull { it.rolle.ordinal }!!.rolle, g.filter { !it.kauf }.all { it.plan }, k, v, anteil)
        }
        if (personen.isEmpty()) return null
        fun weightOf(p: Person) = p.rolle.gewicht * (if (!p.kauf && p.nurPlan) 0.5 else 1.0) * scopeOf(p.kauf, p.anteil)
        val plus = personen.filter { it.kauf }.sumOf { weightOf(it) }
        val minus = personen.filter { !it.kauf }.sumOf { weightOf(it) }
        val wert = Math.round((plus - minus) / (plus + minus) * 100).toInt()
        val nachRolle = Rolle.entries.associateWith { r -> personen.count { it.rolle == r && it.kauf } to personen.count { it.rolle == r && !it.kauf } }
            .filterValues { it.first + it.second > 0 }
        return Ergebnis(
            wert, levelOf(wert), personen.count { it.kauf }, personen.count { !it.kauf },
            personen.sumOf { it.kaufBetrag }, personen.sumOf { it.verkaufBetrag }, nachRolle, cluster(im),
        )
    }

    // Weight by size: a buy from 20 % of the holding (or the first buy) and a sale from half count
    // one and a half times; small additional buys under 2 % and sales under 10 % of the holding count half, because they are often
    // routine (selling grants, paying tax). Without information the transaction counts once.
    fun scopeOf(kauf: Boolean, anteil: Double?): Double = when {
        anteil == null || !anteil.isFinite() -> 1.0
        kauf && anteil >= 0.2 -> 1.5
        kauf && anteil < 0.02 -> 0.5
        !kauf && anteil >= 0.5 -> 1.5
        !kauf && anteil < 0.1 -> 0.5
        else -> 1.0
    }

    // Three different buyers within 30 days.
    fun cluster(liste: List<Geschaeft>): Boolean {
        val kaeufe = liste.filter { it.kauf }.sortedBy { it.tag }
        for (i in kaeufe.indices) {
            val bis = java.time.LocalDate.parse(kaeufe[i].tag).plusDays(30).toString()
            if (kaeufe.filter { it.tag >= kaeufe[i].tag && it.tag <= bis }.map { it.person.trim().lowercase() }.toSet().size >= 3) return true
        }
        return false
    }

    // Role from BaFin's information (Position/Status).
    fun bafinRole(r: String): Rolle = when (r.trim().lowercase()) {
        "vorstand", "geschäftsführer", "geschäftsführung" -> Rolle.SPITZE
        "sonstige führungsperson" -> Rolle.FUEHRUNG
        "aufsichtsrat", "verwaltungsrat" -> Rolle.AUFSICHT
        else -> Rolle.NAHE
    }
}
