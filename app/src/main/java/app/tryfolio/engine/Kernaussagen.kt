package app.tryfolio.engine

import app.tryfolio.engine.Abhaengigkeiten.Abschnitt
import app.tryfolio.engine.Abhaengigkeiten.Zeile
import app.tryfolio.engine.Abhaengigkeiten.Zeilentyp
import app.tryfolio.market.SecBericht

// [0.76] Two to four key statements on a stock, derived from the rows of the card "Abhaengigkeiten und Risiken" (dependencies and risks) and
// the breakdown of revenue (segments, regions, major customers, same data shape from every source). The company's own
// statements and own measurements come before the derivations from sector and country. What is not substantiated is omitted; nothing is
// invented. The display sets the texts; here there are only type and numbers.
object Kernaussagen {
    enum class Typ { SEGMENT, KURS, REGION, FOERDERT, ROHSTOFFE, KRITISCH, LAND, AUFFAELLIG, EINFLUESSE, KUNDE }

    // Country risk in levels; the points run from 0 (bad) to 100 (good)
    enum class Stufe { NIEDRIG, MITTEL, HOCH }

    // schluessel: commodity, factor or influencing variable; zahl: share in percent or slope
    class Posten(val schluessel: String, val zahl: Double? = null)

    // posten: entry of the breakdown (segment, region, customer); liste: commodities, factors or variables; land: producing country
    // (alpha-2) or country of the stock; sitz: country of domicile (alpha-2) or empty; zahl: share (0 to 1) or count
    class Aussage(
        val typ: Typ,
        val posten: SecBericht.Posten? = null,
        val liste: List<Posten> = emptyList(),
        val land: String = "",
        val sitz: String = "",
        val stufe: Stufe? = null,
        val zahl: Double = 0.0,
        // [0.76] Commodity statements: true if they come from information on the company (not only from industry or sector)
        val firma: Boolean = false,
    )

    const val MAX_AUSSAGEN = 4

    // The statement names this many commodities that are sought or produced by the company itself
    const val MAX_EIGENE = 4

    // From this share of a country's production the sector has a dependency on that country (percent)
    const val ROHSTOFF_ANTEIL = 50

    // A region from this share of revenue is worth a statement, a major customer from 20 percent (shares 0 to 1)
    const val REGION_ANTEIL = 0.5
    const val KUNDE_ANTEIL = 0.2

    // From this many critical commodities of the sector the number is shown as a statement
    const val MIND_KRITISCH = 2

    fun levelOf(punkte: Double): Stufe = when {
        punkte >= 70.0 -> Stufe.NIEDRIG
        punkte >= 50.0 -> Stufe.MITTEL
        else -> Stufe.HOCH
    }

    fun deriveFrom(i: Einflussverzeichnis.Index, zeilen: List<Zeile>, gliederung: SecBericht.Auswertung?): List<Aussage> {
        val aus = ArrayList<Aussage>()

        // The company's own data: largest item of the breakdown
        val segment = gliederung?.takeIf { it.segmenteStatus == 0 }?.segmente?.maxByOrNull { it.w }
        if (segment != null) aus += Aussage(Typ.SEGMENT, posten = segment, zahl = segment.w)

        // Own measurement: substantiated relationships of the price other than the market, the strongest first
        val belegt = zeilen.filter {
            it.typ == Zeilentyp.EMPF_FAKTOR && (it.aussage == Empfindlichkeit.Aussage.LAEUFT_MIT || it.aussage == Empfindlichkeit.Aussage.LAEUFT_GEGEN)
        }.sortedByDescending { kotlin.math.abs(it.zahl ?: 0.0) }.take(2)
        if (belegt.isNotEmpty()) aus += Aussage(Typ.KURS, liste = belegt.map { Posten(it.schluessel, it.zahl) })

        val region = gliederung?.takeIf { it.regionenStatus == 0 }?.regionen?.maxByOrNull { it.w }
        if (region != null && region.w >= REGION_ANTEIL) aus += Aussage(Typ.REGION, posten = region, zahl = region.w)

        // Derivation from the sector: commodities dominated by a single country
        // [0.77] The company's own products are not a dependency on a producing country, nor are mere mentions in the
        // description. zahl = 1: the company seeks or produces all named ones itself (mining), 2: it only holds licences and offtake rights, otherwise 0.
        val alleRohstoffe = zeilen.filter { it.typ == Zeilentyp.ROHSTOFF }
        val eigene = alleRohstoffe.filter { it.rohstoff?.selbst == true }.take(MAX_EIGENE)
        if (eigene.isNotEmpty()) {
            val bergbau = eigene.all { it.rohstoff?.verwendung == Rohstoffprofil.FOERDERUNG || it.rohstoff?.verwendung == Rohstoffprofil.ERKUNDUNG }
            val lizenz = eigene.all { it.rohstoff?.verwendung == Rohstoffprofil.LIZENZ }
            aus += Aussage(Typ.FOERDERT, liste = eigene.map { Posten(it.schluessel) }, firma = true, zahl = if (lizenz) 2.0 else if (bergbau) 1.0 else 0.0)
        }
        val rohstoffe = alleRohstoffe.filter { it.rohstoff == null || it.rohstoff.einsatz }
        val firmenIds = rohstoffe.filter { it.rohstoff?.firmenbezogen == true }.map { it.schluessel }.toSet()
        val nachLand = LinkedHashMap<String, MutableList<Posten>>()
        for (r in rohstoffe) {
            val (land, prozent) = r.liste.firstOrNull()?.split(':')?.let { it[0] to (it.getOrNull(1)?.toIntOrNull() ?: 0) } ?: continue
            if (prozent >= ROHSTOFF_ANTEIL) nachLand.getOrPut(land) { ArrayList() } += Posten(r.schluessel, prozent.toDouble())
        }
        val fuehrend = nachLand.entries.maxWithOrNull(compareBy({ it.value.size }, { it.value.maxOf { p -> p.zahl ?: 0.0 } }))
        if (fuehrend != null) {
            val liste = fuehrend.value.sortedByDescending { it.zahl }.take(3)
            aus += Aussage(Typ.ROHSTOFFE, liste = liste, land = fuehrend.key, firma = liste.any { it.schluessel in firmenIds })
        } else {
            val kritisch = rohstoffe.count { it.ganz == 1 }
            if (kritisch >= MIND_KRITISCH) aus += Aussage(Typ.KRITISCH, zahl = kritisch.toDouble(), firma = rohstoffe.any { it.ganz == 1 && it.schluessel in firmenIds })
        }

        // Country: country risk in levels, with seat if known
        val risiko = zeilen.firstOrNull { it.typ == Zeilentyp.LANDRISIKO }
        if (risiko != null) {
            val sitz = zeilen.firstOrNull { it.typ == Zeilentyp.SITZ }?.schluessel.orEmpty()
            aus += Aussage(Typ.LAND, land = risiko.schluessel, sitz = sitz, stufe = levelOf(risiko.zahl ?: 0.0), zahl = risiko.zahl ?: 0.0)
        }

        // Influences: conspicuous levels, otherwise the first variables of the sector
        val einfluesse = zeilen.filter { it.typ == Zeilentyp.GROESSE && it.abschnitt == Abschnitt.EINFLUESSE && i.groessen.containsKey(it.schluessel) }
        val auffaellig = einfluesse.filter { it.auffaellig }.take(2)
        if (auffaellig.isNotEmpty()) aus += Aussage(Typ.AUFFAELLIG, liste = auffaellig.map { Posten(it.schluessel) })
        else if (einfluesse.isNotEmpty()) aus += Aussage(Typ.EINFLUESSE, liste = einfluesse.take(3).map { Posten(it.schluessel) })

        // Major customer only with a high share
        val kunde = gliederung?.kunden?.filter { it.k == 1 }?.maxByOrNull { it.w }
        if (kunde != null && kunde.w >= KUNDE_ANTEIL) aus += Aussage(Typ.KUNDE, posten = kunde, zahl = kunde.w)

        return aus.take(MAX_AUSSAGEN)
    }
}
