package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Art
import app.tryfolio.engine.Einflussverzeichnis.Typ
import app.tryfolio.engine.Einflussverzeichnis.Wertbild

// [Grosses Ganzes 0.73] Rows of the card "Abhaengigkeiten und Risiken" on the security page. The calculation puts together the
// rows from the influence directory, country data, live readings of the chokepoints and areas of tension and the price sensitivity;
// the display formats them. What does not exist is shown as a gap, not as silence.
object Abhaengigkeiten {
    enum class Abschnitt { HERKUNFT, ROHSTOFFE, EINFLUESSE, POLITIK, EMPFINDLICHKEIT, LUECKEN }

    enum class Zeilentyp {
        SITZ, TAETIGKEIT, MUTTER, GESAMTBILD, LANDRISIKO, KATASTROPHEN,
        ROHSTOFF, GROESSE,
        EMPF_MARKT, EMPF_FAKTOR, EMPF_OHNE, EMPF_ZU_KURZ,
        LUECKE_SEGMENTE,
        // [0.75] Assessments whose expiry has passed: ganz = count, zahl = latest expiry (days since 1970)
        LUECKE_ABGELAUFEN,
    }

    // art null: no marking (gaps); stand in days since 1970; grau: status older than 18 months.
    // schluessel: country (alpha-2), quantity, commodity or factor; zahl, zahl2, ganz: depending on the type (see below);
    // liste: countries, factors or titles; ziel: route a tap leads to (null: none)
    class Zeile(
        val abschnitt: Abschnitt, val typ: Zeilentyp, val art: Art?, val stand: Long?,
        val schluessel: String = "", val zahl: Double? = null, val zahl2: Double? = null, val ganz: Int? = null,
        val aussage: Empfindlichkeit.Aussage? = null, val liste: List<String> = emptyList(), val ziel: String? = null,
        val grau: Boolean = false, val richtung: Int = 0,
        // [0.76] auffaellig: reading at the chokepoint or area of tension is currently notable; messung: relationship measured on the price
        // with the same quantity (interest rate, oil, dollar, China, semiconductors, copper, gold); fakten: building blocks of the country risk
        val auffaellig: Boolean = false, val messung: Messung? = null, val fakten: LandRisiko.Fakten? = null,
        // [0.76] Commodity row: use, path and source of the assignment to the company
        val rohstoff: Rohstoffprofil.Treffer? = null,
        // [0.77] Connection that names the path of the effect on this company (evidence, industry, area); null: only a list
        val weg: Einflussverzeichnis.Kante? = null,
        // [0.76] Production volume of the company for this commodity, where a free source names it
        val firmaMenge: Einflussverzeichnis.FirmaMenge? = null,
        // [0.76] Capacity of the company's mines for this commodity (USGS Minerals Yearbook)
        val anlage: Einflussverzeichnis.Anlage? = null,
        // [0.84] Price sensitivity: slope in the first and second half of the time span (for the explanation of "wechselt")
        val haelften: Pair<Double, Double>? = null,
    )

    // [0.76] Measured relationship of the price with a quantity (wert: slope as in Empfindlichkeit.Koeffizient)
    class Messung(val faktor: Empfindlichkeit.Faktor, val aussage: Empfindlichkeit.Aussage, val wert: Double)

    // Everything the card knows about the security. What is not loaded stays null; the calculation can therefore be repeated
    // at any time as soon as more is there.
    // gesamtbild: score of the country 0 to 100 (year in gesamtbildJahr); landPunkte: country risk 0 to 100;
    // katastrophen: current events in the country;
    // engpaesse: situation per chokepoint (key without prefix); spannungen: value per area
    // Parent company from the directory of legal entities (name, land alpha-2, stand in days since 1970)
    class Konzernmutter(val name: String, val land: String, val stand: Long)

    data class Eingabe(
        val wert: Wertbild,
        val taetigkeit: String? = null,
        val gesamtbild: Double? = null, val gesamtbildJahr: Int = 0,
        val landPunkte: Double? = null,
        val katastrophen: Int? = null, val katastrophenRot: Int = 0,
        val engpaesse: Map<String, Engpaesse.Lage> = emptyMap(),
        val spannungen: Map<String, Spannungen.Wert> = emptyMap(),
        val empfindlichkeit: Empfindlichkeit.Ergebnis? = null,
        val empfindlichkeitZuKurz: Boolean = false,
        val usWert: Boolean = false,
        val landStand: Long? = null,
        val konzernmutter: Konzernmutter? = null,
        // [0.76] Facts behind the country risk, so that the card can show the building blocks
        val landFakten: LandRisiko.Fakten? = null,
        // [0.76] Information from filings with the SEC (Form SD, commodities section of the annual report)
        val sec: Rohstoffprofil.SecAngaben? = null,
    )

    // Chokepoints with a decline from this deviation (percent) and areas with at least this factor count as notable
    const val AUFFAELLIG_ENGPASS = Engpaesse.STOERUNG_PROZENT
    const val AUFFAELLIG_SPANNUNG = 1.5

    private fun isNotable(g: Einflussverzeichnis.Groesse, e: Eingabe): Boolean = when (g.typ) {
        Typ.ENGPASS -> e.engpaesse[g.kurz]?.let { (it.abw ?: 0.0) <= AUFFAELLIG_ENGPASS && (it.vn ?: 0.0) >= Engpaesse.MIND_VORJAHR } ?: false
        Typ.SPANNUNG -> (e.spannungen[g.kurz]?.faktor ?: 0.0) >= AUFFAELLIG_SPANNUNG
        else -> false
    }

    // [0.76] Which price series of the sensitivity matches an influence quantity (null: none)
    private fun factorFor(groesseId: String): Empfindlichkeit.Faktor? = when (groesseId) {
        "zins" -> Empfindlichkeit.Faktor.ZINS10J
        "oel" -> Empfindlichkeit.Faktor.OEL
        "dollar" -> Empfindlichkeit.Faktor.DOLLAR
        "china" -> Empfindlichkeit.Faktor.CHINA
        "halbleiter" -> Empfindlichkeit.Faktor.HALBLEITER
        else -> null
    }

    private fun measurementOf(e: Eingabe, f: Empfindlichkeit.Faktor?): Messung? {
        if (f == null) return null
        val k = e.empfindlichkeit?.koeffizienten?.firstOrNull { it.faktor == f } ?: return null
        return Messung(f, Empfindlichkeit.statementOf(k), k.wert)
    }

    private fun sectionOf(t: Typ) = if (t == Typ.PROGRAMM) Abschnitt.POLITIK else Abschnitt.EINFLUESSE

    // Direction of the effect on the security, if it is evidenced: measured on the price (+1 moves with it, -1 moves against it), otherwise that of the
    // connection; 0 = none
    internal fun edgeDirection(messung: Messung?, kante: Einflussverzeichnis.Kante?, weg: Einflussverzeichnis.Kante?): Int = when (messung?.aussage) {
        Empfindlichkeit.Aussage.LAEUFT_MIT -> 1
        Empfindlichkeit.Aussage.LAEUFT_GEGEN -> -1
        else -> weg?.richtung?.takeIf { it != 0 } ?: kante?.richtung ?: 0
    }

    // Row of a quantity with live reading (zahl: deviation from the previous year in percent or factor against the previous week)
    private fun driverRow(i: Einflussverzeichnis.Index, v: Einflussverzeichnis.Verweis, e: Eingabe, heute: Long): Zeile {
        val g = v.groesse
        val weg = Einflussverzeichnis.pathEdge(i, e.wert, g.id, heute)
        val messung = measurementOf(e, factorFor(g.id))
        val live = when (g.typ) {
            Typ.ENGPASS -> e.engpaesse[g.kurz]?.abw
            Typ.SPANNUNG -> e.spannungen[g.kurz]?.faktor
            else -> null
        }
        val ziel = when (g.typ) {
            Typ.ENGPASS, Typ.SPANNUNG -> "globus/engpaesse"
            else -> "wirkung/" + g.id
        }
        return Zeile(
            sectionOf(g.typ), Zeilentyp.GROESSE, v.kante.art, v.kante.stand, g.id, zahl = live, ziel = ziel,
            grau = Einflussverzeichnis.ageMonthsSince(v.kante.stand, heute) >= Einflussverzeichnis.GRAU_AB_MONATE,
            richtung = edgeDirection(messung, v.kante, weg), auffaellig = isNotable(g, e), messung = messung, weg = weg,
        )
    }

    // The card of a security (stock). Order of the sections: origin, commodities, influences, politics, price sensitivity,
    // gaps.
    fun cardOf(i: Einflussverzeichnis.Index, e: Eingabe, heute: Long): List<Zeile> {
        val aus = ArrayList<Zeile>()
        val w = e.wert
        val land = w.land
        val ls = e.landStand

        // Origin: headquarters (reported), country of activity (derived from the description), country with overall picture and risk
        w.sitz?.let { aus += Zeile(Abschnitt.HERKUNFT, Zeilentyp.SITZ, Art.GEMELDET, null, it, ziel = "land/$it") }
        e.taetigkeit?.takeIf { it != w.sitz }?.let { aus += Zeile(Abschnitt.HERKUNFT, Zeilentyp.TAETIGKEIT, Art.ABGELEITET, null, it, ziel = "land/$it") }
        e.konzernmutter?.let { aus += Zeile(Abschnitt.HERKUNFT, Zeilentyp.MUTTER, Art.GEMELDET, it.stand, it.land, liste = listOf(it.name)) }
        if (land != null) {
            e.gesamtbild?.let { aus += Zeile(Abschnitt.HERKUNFT, Zeilentyp.GESAMTBILD, Art.ABGELEITET, ls, land, zahl = it, ganz = e.gesamtbildJahr, ziel = "land/$land") }
            e.landPunkte?.let { aus += Zeile(Abschnitt.HERKUNFT, Zeilentyp.LANDRISIKO, Art.ABGELEITET, ls, land, zahl = it, ziel = "land/$land", fakten = e.landFakten) }
            e.katastrophen?.takeIf { it > 0 }?.let { aus += Zeile(Abschnitt.HERKUNFT, Zeilentyp.KATASTROPHEN, Art.ABGELEITET, ls, land, ganz = it, zahl = e.katastrophenRot.toDouble(), ziel = "land/$land") }
        }

        // [0.76] Commodities of the company (otherwise of the industry or sector) with producing countries and concentration (USGS), the
        // strongest concentration first
        val roh = Rohstoffprofil.forItem(i, w, e.sec).treffer.mapNotNull { t -> i.rohstoffe[t.id]?.let { it to t } }
        val alter = Einflussverzeichnis.ageMonthsSince(i.rohstoffStand, heute)
        if (alter < Einflussverzeichnis.AUSBLENDEN_AB_MONATE) {
            roh.sortedWith(compareByDescending<Pair<Einflussverzeichnis.Rohstoff, Rohstoffprofil.Treffer>> { it.first.konzentration ?: -1 }.thenBy { it.first.id }).forEach { (r, t) ->
                aus += Zeile(
                    Abschnitt.ROHSTOFFE, Zeilentyp.ROHSTOFF, if (t.quelle == Rohstoffprofil.Quelle.SEC) Art.GEMELDET else Art.ABGELEITET, i.rohstoffStand, r.id,
                    rohstoff = t, firmaMenge = i.firmenMengen[w.symbol.uppercase()]?.get(r.id), anlage = i.anlagen[w.symbol.uppercase()]?.get(r.id),
                    zahl = r.konzentration?.toDouble(), ganz = if (r.kritisch) 1 else 0,
                    liste = r.laender.take(3).map { it.land + ":" + it.prozent },
                    ziel = r.kurs?.let { k -> "instrument/$k" }, grau = alter >= Einflussverzeichnis.GRAU_AB_MONATE,
                    messung = measurementOf(e, Empfindlichkeit.Faktor.entries.firstOrNull { it.symbol == r.kurs }),
                )
            }
        }

        // Influences and politics: quantities that affect the security; notable readings first
        val verweise = Einflussverzeichnis.referencesFor(i, w, heute).filter { it.groesse.typ != Typ.ROHSTOFF }
            .filter { Einflussverzeichnis.ageMonthsSince(it.kante.stand, heute) < Einflussverzeichnis.AUSBLENDEN_AB_MONATE }
        val sortiert = verweise.sortedWith(compareBy({ !isNotable(it.groesse, e) }, { it.groesse.typ.ordinal }, { it.groesse.id }))
        // [0.77] A row that has neither a path nor a direction, a reading or a measurement says nothing about this company
        for (v in sortiert) aus += driverRow(i, v, e, heute).takeIf { it.weg != null || it.richtung != 0 || it.zahl != null || it.messung != null } ?: continue

        // Price sensitivity: evidenced and changing quantities one row each (evidenced first), all without evidence together in one
        // row. R^2 and time span are in zahl2 and ganz of every row; the display names them once.
        val emp = e.empfindlichkeit
        if (emp != null) {
            val stand = emp.bis
            val jahre = Math.round(emp.jahre).toInt()
            val mitAussage = emp.koeffizienten.filter { it.urteil != Empfindlichkeit.Urteil.NICHT_BELEGT }
                .sortedWith(compareBy({ if (it.urteil == Empfindlichkeit.Urteil.BELEGT) 0 else 1 }, { if (it.faktor == Empfindlichkeit.Faktor.MARKT) 0 else 1 }))
            for (k in mitAussage) {
                val typ = if (k.faktor == Empfindlichkeit.Faktor.MARKT) Zeilentyp.EMPF_MARKT else Zeilentyp.EMPF_FAKTOR
                aus += Zeile(Abschnitt.EMPFINDLICHKEIT, typ, Art.GEMESSEN, stand, k.faktor.name, zahl = k.wert, zahl2 = emp.r2, ganz = jahre, aussage = Empfindlichkeit.statementOf(k), haelften = k.haelften)
            }
            val ohne = emp.koeffizienten.filter { it.urteil == Empfindlichkeit.Urteil.NICHT_BELEGT }.map { it.faktor } + emp.ohneBeleg
            if (ohne.isNotEmpty()) aus += Zeile(Abschnitt.EMPFINDLICHKEIT, Zeilentyp.EMPF_OHNE, Art.GEMESSEN, stand, liste = ohne.map { it.name }.distinct(), zahl2 = emp.r2, ganz = jahre)
        } else if (e.empfindlichkeitZuKurz) {
            aus += Zeile(Abschnitt.EMPFINDLICHKEIT, Zeilentyp.EMPF_ZU_KURZ, null, null)
        }

        expiredRow(i, listOf(w), heute)?.let { aus += it }
        return aus
    }

    // [0.75] Expired assessments as a gap (see Einflussverzeichnis.abgelaufen)
    private fun expiredRow(i: Einflussverzeichnis.Index, werte: List<Wertbild>, heute: Long): Zeile? =
        Einflussverzeichnis.isExpired(i, werte, heute)?.let { (n, bis) ->
            Zeile(Abschnitt.LUECKEN, Zeilentyp.LUECKE_ABGELAUFEN, null, null, ganz = n, zahl = bis.toDouble())
        }

    // Short form for commodities on the futures market (copper, gold, oil ...): producing countries and the quantities that affect
    // the contract (chokepoints, areas of tension, ENSO)
    fun commodityDependencyCard(i: Einflussverzeichnis.Index, e: Eingabe, heute: Long): List<Zeile> {
        val aus = ArrayList<Zeile>()
        val r = Einflussverzeichnis.commodityForPrice(i, e.wert.symbol)
        if (r != null && Einflussverzeichnis.ageMonthsSince(i.rohstoffStand, heute) < Einflussverzeichnis.AUSBLENDEN_AB_MONATE) {
            aus += Zeile(
                Abschnitt.ROHSTOFFE, Zeilentyp.ROHSTOFF, Art.ABGELEITET, i.rohstoffStand, r.id,
                zahl = r.konzentration?.toDouble(), ganz = if (r.kritisch) 1 else 0,
                liste = r.laender.take(5).map { it.land + ":" + it.prozent },
                grau = Einflussverzeichnis.ageMonthsSince(i.rohstoffStand, heute) >= Einflussverzeichnis.GRAU_AB_MONATE,
            )
        }
        val verweise = Einflussverzeichnis.referencesFor(i, e.wert, heute).filter { it.groesse.typ != Typ.ROHSTOFF }
        for (v in verweise.sortedWith(compareBy({ !isNotable(it.groesse, e) }, { it.groesse.typ.ordinal }, { it.groesse.id }))) aus += driverRow(i, v, e, heute)
        expiredRow(i, listOf(e.wert), heute)?.let { aus += it }
        return aus
    }

    // Card of an ETF via its largest positions: quantities that affect at least two positions, by the share
    // of the affected positions in the ETF. positionen: security picture and share (0.05 = 5 %) of the captured positions.
    // Only the captured positions count; the gap is named as a row.
    fun etfDependencyCard(i: Einflussverzeichnis.Index, positionen: List<Pair<Wertbild, Double>>, erfasst: Double, heute: Long): List<Zeile> {
        val je = LinkedHashMap<String, Pair<Einflussverzeichnis.Verweis, Double>>()
        val zahl = HashMap<String, Int>()
        for ((w, anteil) in positionen) {
            for (v in Einflussverzeichnis.referencesFor(i, w, heute)) {
                if (v.groesse.typ == Typ.ROHSTOFF) continue
                if (Einflussverzeichnis.ageMonthsSince(v.kante.stand, heute) >= Einflussverzeichnis.AUSBLENDEN_AB_MONATE) continue
                val alt = je[v.groesse.id]
                je[v.groesse.id] = (alt?.first ?: v) to ((alt?.second ?: 0.0) + anteil)
                zahl[v.groesse.id] = (zahl[v.groesse.id] ?: 0) + 1
            }
        }
        val aus = ArrayList<Zeile>()
        for ((id, p) in je.entries.filter { (zahl[it.key] ?: 0) >= 2 }.sortedByDescending { it.value.second }.take(8)) {
            val g = p.first.groesse
            aus += Zeile(
                sectionOf(g.typ), Zeilentyp.GROESSE, p.first.kante.art, p.first.kante.stand, id,
                zahl = null, zahl2 = p.second, ganz = zahl[id],
                ziel = if (g.typ == Typ.ENGPASS || g.typ == Typ.SPANNUNG) "globus/engpaesse" else "wirkung/$id",
                grau = Einflussverzeichnis.ageMonthsSince(p.first.kante.stand, heute) >= Einflussverzeichnis.GRAU_AB_MONATE,
            )
        }
        aus += Zeile(Abschnitt.LUECKEN, Zeilentyp.LUECKE_SEGMENTE, null, null, zahl = erfasst, ganz = 2)
        expiredRow(i, positionen.map { it.first }, heute)?.let { aus += it }
        return aus
    }

    // How many rows per section and type, for the summary below the heading
    fun countThem(z: List<Zeile>, a: Abschnitt): Int = z.count { it.abschnitt == a }
}
