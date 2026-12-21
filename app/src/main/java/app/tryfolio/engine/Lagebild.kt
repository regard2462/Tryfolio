package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.abs

// [Big picture 0.73] Situation report: a few statements on the world situation (economy and inflation, interest rates, geopolitics, commodities and
// energy, climate, technology), each built from data the app fetches anyway. There are no fixed judgement texts, only
// numbers with direction against the comparison value, no overall grade and no probability for any event.
// The state at the last opening is remembered so that the page shows what has changed since then.
object Lagebild {
    enum class Thema { KONJUNKTUR, ZINSEN, GEOPOLITIK, ROHSTOFFE, KLIMA, TECHNIK }

    // Number type: PROZENT (value in percent), ANZAHL (whole number), PUNKTE (number with decimal places, such as an index),
    // SCHRITTE (rate steps of 0.25 points), KATEGORIE (ordinal number of a state, such as ENSO)
    enum class Einheit { PROZENT, ANZAHL, PUNKTE, SCHRITTE, KATEGORIE }

    // vorher: comparison value (previous year, previous state) or null; von: number of sources/series the value comes from
    // (shown as "n Signale" in the display); schluessel points to the text and the page of the metric
    // posten: the most important single values behind the number (countries, areas, chokepoints), for the overview when expanding
    @Serializable
    class Kennzahl(
        val schluessel: String, val einheit: Einheit, val wert: Double, val vorher: Double? = null,
        val stand: Long? = null, val auffaellig: Boolean = false, val zusatz: String? = null,
        val posten: List<Posten> = emptyList(),
    )

    // name: code of the country (alpha-3), ID of the area or chokepoint, for interest rates the months; zusatz depending on the metric
    @Serializable
    class Posten(val name: String, val wert: Double, val zusatz: String? = null)

    // [0.78] Row of a table below the card: id depending on the table (country alpha-3, area, chokepoint, conflict "A|B", topic,
    // month JJJJ-MM); wert and vorher the numbers of the row; zahl a second number (of which red, battle level, transits,
    // articles); teile further details (countries of a conflict, types of disasters, headline and source); zeit in ms
    @Serializable
    class Zeile(
        val id: String, val wert: Double? = null, val vorher: Double? = null, val zahl: Int = 0,
        val teile: List<String> = emptyList(), val zeit: Long? = null,
    )

    // Table to expand below the card; schluessel names content and text, jahr for annual values, stand: day since 1970
    @Serializable
    class Tabelle(val schluessel: String, val zeilen: List<Zeile>, val jahr: Int = 0, val stand: Long? = null)

    // ziel: route of the page on which the data is; tabellen: everything to look up below the card
    @Serializable
    class Aussage(val thema: Thema, val kennzahlen: List<Kennzahl>, val ziel: String, val tabellen: List<Tabelle> = emptyList()) {
        val signale: Int get() = kennzahlen.size
        val auffaellig: Int get() = kennzahlen.count { it.auffaellig }
        val stand: Long? get() = kennzahlen.mapNotNull { it.stand }.maxOrNull()
    }

    class Eingabe(
        val jetzt: Long,
        val imf: Imf.Datensatz? = null, val jahr: Int = 0,
        val zins: Zinserwartung.Erwartung? = null,
        val konflikte: Konflikte.Stand? = null,
        val spannungen: Map<String, Spannungen.Wert> = emptyMap(),
        val engpaesse: Engpaesse.Uebersicht? = null,
        val ensoStatus: Enso.Status? = null, val ensoIndex: Enso.Index? = null,
        val katastrophen: Katastrophen.Stand? = null,
        // [0.84] further climate series by key (Klima084.QUELLEN)
        val klima: Map<String, Klima084.Reihe> = emptyMap(),
        val durchbrueche: List<Durchbrueche.Meldung>? = null,
    )

    const val SPANNUNG_HOCH = 1.5
    const val TAGE_DURCHBRUCH = 7
    private val KLIMA_TYPEN = setOf("TC", "FL", "WF", "DR")

    private fun heute(jetzt: Long): Long = jetzt / 86_400_000L

    private fun economyStatement(e: Eingabe): Aussage? {
        val d = e.imf ?: return null
        val l = ArrayList<Kennzahl>()
        // last year with a world value: growth and inflation, comparison with the year before
        val jahr = (e.jahr downTo e.jahr - 3).firstOrNull { Imf.valueFor(d, Imf.WACHSTUM, Imf.WELT, it) != null }
        if (jahr != null) {
            Imf.valueFor(d, Imf.WACHSTUM, Imf.WELT, jahr)?.let { l += Kennzahl("WACHSTUM", Einheit.PROZENT, it, Imf.valueFor(d, Imf.WACHSTUM, Imf.WELT, jahr - 1), stand = d.abgerufen / 86_400_000L, zusatz = jahr.toString(), posten = largestEconomies(d, Imf.WACHSTUM, jahr)) }
            Imf.valueFor(d, Imf.INFLATION, Imf.WELT, jahr)?.let { l += Kennzahl("INFLATION", Einheit.PROZENT, it, Imf.valueFor(d, Imf.INFLATION, Imf.WELT, jahr - 1), stand = d.abgerufen / 86_400_000L, zusatz = jahr.toString(), posten = largestEconomies(d, Imf.INFLATION, jahr)) }
        }
        val tab = if (jahr == null) emptyList() else listOf(
            Tabelle("WACHSTUM_LAND", rowsPerCountry(d, Imf.WACHSTUM, jahr), jahr), Tabelle("INFLATION_LAND", rowsPerCountry(d, Imf.INFLATION, jahr), jahr),
        ).filter { it.zeilen.isNotEmpty() }
        return l.takeIf { it.isNotEmpty() }?.let { Aussage(Thema.KONJUNKTUR, it, "globus", tab) }
    }

    private fun ratesStatement(e: Eingabe): Aussage? {
        val z = e.zins ?: return null
        val l = ArrayList<Kennzahl>()
        l += Kennzahl("ZINS_HEUTE", Einheit.PROZENT, z.heute.zins, stand = heute(e.jetzt))
        val pfad = listOfNotNull(
            Posten("0", z.heute.zins), z.in3?.let { Posten("3", it.zins) }, z.in6?.let { Posten("6", it.zins) }, z.in12?.let { Posten("12", it.zins) },
        )
        z.schritte?.let { l += Kennzahl("ZINS_SCHRITTE", Einheit.SCHRITTE, it, auffaellig = abs(it) >= 2.0, stand = heute(e.jetzt), posten = pfad) }
        // The interest rate card in the outlook shows the rate per month (path at the end of the card)
        return Aussage(Thema.ZINSEN, l, "maerkte/ausblick")
    }

    private fun geopoliticsStatement(e: Eingabe): Aussage? {
        val l = ArrayList<Kennzahl>()
        e.konflikte?.let { k ->
            val kriege = k.nachLand.values.flatten().filter { it.stufe >= 2 }.map { it.seiteA + "|" + it.seiteB }.distinct().size
            l += Kennzahl("KRIEGE", Einheit.ANZAHL, kriege.toDouble(), stand = null, zusatz = k.jahr.toString(), posten = warCountries(k))
        }
        if (e.spannungen.isNotEmpty()) {
            val hoch = e.spannungen.values.count { it.faktor >= SPANNUNG_HOCH }
            val bis = e.spannungen.values.maxOf { it.bis }.toLong()
            l += Kennzahl("SPANNUNG", Einheit.ANZAHL, hoch.toDouble(), stand = bis, auffaellig = hoch > 0, zusatz = e.spannungen.size.toString(), posten = tensionAreas(e.spannungen))
        }
        val tab = ArrayList<Tabelle>()
        e.konflikte?.let { k ->
            tab += Tabelle("KRIEGE", conflictRows(k, 2), k.jahr)
            tab += Tabelle("KONFLIKTE", conflictRows(k, 1), k.jahr)
        }
        if (e.spannungen.isNotEmpty()) {
            val zeilen = e.spannungen.values.filter { it.faktor.isFinite() }
                .sortedWith(compareByDescending<Spannungen.Wert> { it.faktor }.thenBy { it.id }).map { Zeile(it.id, it.faktor, zahl = it.artikel) }
            tab += Tabelle("SPANNUNG", zeilen, stand = e.spannungen.values.maxOf { it.bis }.toLong())
        }
        return l.takeIf { it.isNotEmpty() }?.let { Aussage(Thema.GEOPOLITIK, it, "globus/engpaesse", tab.filter { t -> t.zeilen.isNotEmpty() }) }
    }

    private fun commodityStatement(e: Eingabe): Aussage? {
        val u = e.engpaesse ?: return null
        val gestoert = Engpaesse.disruptedChokepoints(u)
        val l = ArrayList<Kennzahl>()
        l += Kennzahl("ENGPASS_GESTOERT", Einheit.ANZAHL, gestoert.size.toDouble(), stand = u.tag.toLong(), auffaellig = gestoert.isNotEmpty(), zusatz = Engpaesse.STELLEN.count { u.lage[it.id] != null }.toString(),
            posten = gestoert.take(MAX_POSTEN).map { (s, lage) -> Posten(s.id, lage.abw ?: 0.0) })
        Engpaesse.worstChokepoint(u)?.let { (s, lage) -> l += Kennzahl("ENGPASS_SCHLECHTESTER", Einheit.PROZENT, lage.abw ?: 0.0, stand = u.tag.toLong(), zusatz = s.id, posten = Engpaesse.notableChokepoints(u, MAX_POSTEN).map { (x, y) -> Posten(x.id, y.abw ?: 0.0) }) }
        // All chokepoints, largest decline first, without a previous-year value at the end; zahl: transits per day
        val alle = Engpaesse.sortiert(u).map { (st, lage) ->
            Zeile(st.id, lage.abw?.takeIf { it.isFinite() }, lage.vn?.takeIf { it.isFinite() }, zahl = if (lage.n.isFinite()) kotlin.math.round(lage.n).toInt() else 0)
        }
        val tab = if (alle.isEmpty()) emptyList() else listOf(Tabelle("ENGPAESSE", alle, stand = u.tag.toLong()))
        return Aussage(Thema.ROHSTOFFE, l, "globus/engpaesse", tab)
    }

    private fun climateStatement(e: Eingabe): Aussage? {
        val l = ArrayList<Kennzahl>()
        e.ensoStatus?.let { s ->
            val z = Enso.Zustand.entries.firstOrNull { it.name == s.zustand } ?: Enso.Zustand.UNBEKANNT
            if (z != Enso.Zustand.UNBEKANNT) l += Kennzahl("ENSO_ZUSTAND", Einheit.KATEGORIE, z.ordinal.toDouble(), stand = s.abgerufen / 86_400_000L, auffaellig = z == Enso.Zustand.EL_NINO_ADVISORY || z == Enso.Zustand.LA_NINA_ADVISORY, zusatz = z.name)
        }
        e.ensoIndex?.let { idx ->
            idx.punkte.lastOrNull()?.let { p ->
                // History: the last three-month values, oldest first; name: season and year
                val verlauf = idx.punkte.takeLast(MAX_VERLAUF).map { Posten(it.saison + " " + it.jahr, it.wert) }
                l += Kennzahl("ENSO_INDEX", Einheit.PUNKTE, p.wert, idx.punkte.dropLast(1).lastOrNull()?.wert, stand = idx.abgerufen / 86_400_000L, posten = verlauf)
            }
        }
        val tab = ArrayList<Tabelle>()
        e.katastrophen?.let { k ->
            val grenze = LocalDate.ofEpochDay(heute(e.jetzt)).minusDays(Katastrophen.TAGE.toLong()).toString()
            val aktuell = k.ereignisse.filter { it.typ in KLIMA_TYPEN && it.bis >= grenze }
            l += Kennzahl("KATASTROPHEN", Einheit.ANZAHL, aktuell.size.toDouble(), stand = k.abgerufen / 86_400_000L, auffaellig = aktuell.any { it.rot }, zusatz = aktuell.count { it.rot }.toString(), posten = disasterCountries(aktuell))
            tab += Tabelle("KATASTROPHEN_LAND", disastersByCountry(aktuell), stand = k.abgerufen / 86_400_000L)
        }
        val neu = Klima084.metricsFor(e.klima)
        l += neu
        if (neu.isNotEmpty()) tab += Tabelle("KLIMA_WERTE", neu.map { Zeile(it.schluessel, it.wert, it.vorher) }, stand = neu.mapNotNull { it.stand }.maxOrNull())
        return l.takeIf { it.isNotEmpty() }?.let { Aussage(Thema.KLIMA, it, "globus/engpaesse", tab.filter { t -> t.zeilen.isNotEmpty() }) }
    }

    private fun technologyStatement(e: Eingabe): Aussage? {
        val m = e.durchbrueche ?: return null
        // Same window as the table in the sheet (14 days); every report is counted, only the newest per topic are listed
        val grenze = e.jetzt - Durchbrueche.TAGE * 86_400_000L
        val neu = m.filter { it.zeit >= grenze }
        val l = ArrayList<Kennzahl>()
        l += Kennzahl("DURCHBRUCH_NEU", Einheit.ANZAHL, neu.size.toDouble(), stand = heute(e.jetzt))
        l += Kennzahl("DURCHBRUCH_THEMEN", Einheit.ANZAHL, neu.map { it.thema }.distinct().size.toDouble(), stand = heute(e.jetzt), posten = breakthroughTopics(neu))
        val themen = breakthroughsByTopic(m, grenze)
        return Aussage(Thema.TECHNIK, l, "maerkte/trends", if (themen.isEmpty()) emptyList() else listOf(Tabelle("DURCHBRUCH_THEMA", themen, stand = heute(e.jetzt))))
    }

    // [0.78] Path from the card to the detailed page (last row of the table): exactly the level or section
    fun pathOf(t: Thema): String = when (t) {
        Thema.KONJUNKTUR -> "globus/wachstum"
        Thema.ZINSEN -> "maerkte/ausblick/zins"
        Thema.GEOPOLITIK -> "globus/engpaesse/weltlage"
        Thema.ROHSTOFFE -> "globus/engpaesse"
        Thema.KLIMA -> "globus/engpaesse/weltlage"
        Thema.TECHNIK -> "maerkte/trends/durchbrueche"
    }

    // All countries with a value of the series in the year, highest first; vorher: value in the previous year
    fun rowsPerCountry(d: Imf.Datensatz, kennung: String, jahr: Int): List<Zeile> =
        Imf.countryCodes(d).mapNotNull { c ->
            val w = Imf.valueFor(d, kennung, c, jahr)?.takeIf { it.isFinite() } ?: return@mapNotNull null
            Zeile(c, w, Imf.valueFor(d, kennung, c, jahr - 1)?.takeIf { it.isFinite() })
        }.sortedWith(compareByDescending<Zeile> { it.wert }.thenBy { it.id })

    // Key of a conflict: both sides as the data name them
    fun conflictKey(k: Konflikte.Konflikt): String = k.seiteA + "|" + k.seiteB

    // Conflicts of one level (2 war, 1 armed conflict), each once; teile: countries under which the data list it
    fun conflictRows(k: Konflikte.Stand, stufe: Int): List<Zeile> {
        // A war appears only under the wars, even if a country lists it lower
        val kriege = k.nachLand.values.flatten().filter { it.stufe >= 2 }.map { conflictKey(it) }.toSet()
        val je = LinkedHashMap<String, MutableList<String>>()
        for ((land, liste) in k.nachLand.entries.sortedBy { it.key }) for (x in liste) {
            if ((conflictKey(x) in kriege) != (stufe >= 2)) continue
            val l = je.getOrPut(conflictKey(x)) { ArrayList() }
            if (land !in l) l += land
        }
        return je.entries.sortedWith(compareByDescending<Map.Entry<String, MutableList<String>>> { it.value.size }.thenBy { it.key })
            .map { Zeile(it.key, zahl = stufe, teile = it.value) }
    }

    // Countries with weather disasters: wert number, zahl of which red, teile the types (storm, flood, fire, drought)
    fun disastersByCountry(ereignisse: List<Katastrophen.Ereignis>): List<Zeile> {
        val je = HashMap<String, MutableList<Katastrophen.Ereignis>>()
        for (e in ereignisse) for (c in e.laender.distinct()) je.getOrPut(c) { ArrayList() } += e
        val ordnung = listOf("TC", "FL", "WF", "DR")
        return je.entries.map { (c, l) -> Zeile(c, l.size.toDouble(), zahl = l.count { it.rot }, teile = l.map { it.typ }.distinct().sortedBy { ordnung.indexOf(it) }) }
            .sortedWith(compareByDescending<Zeile> { it.zahl }.thenByDescending { it.wert }.thenBy { it.id })
    }

    // Per topic with a report: wert new reports since `grenze`, teile the latest headline and its source, zeit its time
    fun breakthroughsByTopic(m: List<Durchbrueche.Meldung>, grenze: Long): List<Zeile> =
        m.groupBy { it.thema }.map { (thema, l) ->
            val j = l.maxBy { it.zeit }
            Zeile(thema, l.count { it.zeit >= grenze }.toDouble(), teile = listOf(j.titel, j.quelle), zeit = j.zeit)
        }.sortedWith(compareByDescending<Zeile> { it.wert }.thenByDescending { it.zeit }.thenBy { it.id })

    // A card shows at most this many single values
    const val MAX_POSTEN = 5

    // The history shows this many three-month values of the ENSO index
    const val MAX_VERLAUF = 12

    // Topics with the most new reports; name: ID of the topic, wert: number of reports
    fun breakthroughTopics(neu: List<Durchbrueche.Meldung>, n: Int = MAX_POSTEN): List<Posten> =
        neu.groupingBy { it.thema }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(n).map { Posten(it.key, it.value.toDouble()) }

    // Level of a metric: 0 calm, 1 notable, 2 critical (growth below zero, weather disasters with red warning level)
    fun levelOf(k: Kennzahl): Int = when (k.schluessel) {
        "WACHSTUM" -> if (k.wert < 0.0) 2 else 0
        "INFLATION" -> if (k.wert >= Imf.SCHWELLE_INFLATION_ERHOEHT) 1 else 0
        "ENGPASS_SCHLECHTESTER" -> if (k.wert <= Engpaesse.STOERUNG_PROZENT) 1 else 0
        "KATASTROPHEN" -> if ((k.zusatz?.toIntOrNull() ?: 0) > 0) 2 else if (k.auffaellig) 1 else 0
        // [UI-29] Every war counts, the row is already red in the card
        "KRIEGE" -> if (k.wert > 0.0) 2 else 0
        "K_KAUB" -> if (k.wert <= Klima084.KAUB_VIERTEL) 2 else if (k.auffaellig) 1 else 0
        else -> if (k.auffaellig) 1 else 0
    }

    fun levelOf(a: Aussage): Int = a.kennzahlen.maxOfOrNull { levelOf(it) } ?: 0

    // Number of metrics with level from 1 and number of all metrics
    fun notableChokepoints(a: List<Aussage>): Pair<Int, Int> =
        a.sumOf { x -> x.kennzahlen.count { levelOf(it) > 0 } } to a.sumOf { it.kennzahlen.size }

    // The largest economies (gross domestic product in dollars per year) with their value of the series `kennung`
    fun largestEconomies(d: Imf.Datensatz, kennung: String, jahr: Int, n: Int = MAX_POSTEN): List<Posten> =
        Imf.countryCodes(d).mapNotNull { c ->
            val wert = Imf.valueFor(d, kennung, c, jahr)?.takeIf { it.isFinite() } ?: return@mapNotNull null
            val bip = Imf.valueFor(d, Imf.BIP, c, jahr)?.takeIf { it.isFinite() && it > 0 } ?: return@mapNotNull null
            Triple(c, bip, wert)
        }.sortedWith(compareByDescending<Triple<String, Double, Double>> { it.second }.thenBy { it.first }).take(n).map { Posten(it.first, it.third) }

    // Countries with the most wars (at least 1000 battle deaths in the year); wert: number of wars in the country
    fun warCountries(k: Konflikte.Stand, n: Int = MAX_POSTEN): List<Posten> =
        k.nachLand.mapNotNull { (land, liste) ->
            val z = liste.filter { it.stufe >= 2 }.map { it.seiteA + "|" + it.seiteB }.distinct().size
            if (z > 0) land to z else null
        }.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first }).take(n).map { Posten(it.first, it.second.toDouble()) }

    // Areas with the strongest increase of reports (factor against before); on a tie by ID
    fun tensionAreas(m: Map<String, Spannungen.Wert>, n: Int = MAX_POSTEN): List<Posten> =
        m.entries.filter { it.value.faktor.isFinite() }
            .sortedWith(compareByDescending<Map.Entry<String, Spannungen.Wert>> { it.value.faktor }.thenBy { it.key })
            .take(n).map { Posten(it.key, it.value.faktor) }

    // Countries with the most events; wert: number, zusatz: of which red
    fun disasterCountries(ereignisse: List<Katastrophen.Ereignis>, n: Int = MAX_POSTEN): List<Posten> {
        val je = HashMap<String, IntArray>()
        for (e in ereignisse) for (c in e.laender.distinct()) {
            val a = je.getOrPut(c) { IntArray(2) }
            a[0]++
            if (e.rot) a[1]++
        }
        return je.entries.sortedWith(compareByDescending<Map.Entry<String, IntArray>> { it.value[1] }.thenByDescending { it.value[0] }.thenBy { it.key })
            .take(n).map { Posten(it.key, it.value[0].toDouble(), it.value[1].toString()) }
    }

    // The statements in a fixed order; a topic without data is missing (the display names it as open)
    fun statementsOf(e: Eingabe): List<Aussage> =
        listOfNotNull(economyStatement(e), ratesStatement(e), geopoliticsStatement(e), commodityStatement(e), climateStatement(e), technologyStatement(e))

    // Last known state of the page: shown immediately on opening while the fetches run
    @Serializable
    class Stand(val zeit: Long = 0L, val aussagen: List<Aussage> = emptyList())

    fun serializeSituation(s: Stand): String = json.encodeToString(Stand.serializer(), s)
    fun parseSituation(text: String): Stand? = runCatching { json.decodeFromString(Stand.serializer(), text) }.getOrNull()?.takeIf { it.aussagen.isNotEmpty() }

    // Lay new statements over the last state: what a fetch did not deliver (no network, time limit) remains from the
    // last state instead of appearing empty. Per topic and metric the new value applies, otherwise the old one.
    fun mergeEntries(alt: List<Aussage>?, neu: List<Aussage>): List<Aussage> {
        if (alt.isNullOrEmpty()) return neu
        return Thema.entries.mapNotNull { t ->
            val n = neu.firstOrNull { it.thema == t }
            val a = alt.firstOrNull { it.thema == t }
            when {
                n == null -> a
                a == null -> n
                else -> {
                    val neuJe = n.kennzahlen.associateBy { it.schluessel }
                    val reihe = a.kennzahlen.map { neuJe[it.schluessel] ?: it } + n.kennzahlen.filter { k -> a.kennzahlen.none { it.schluessel == k.schluessel } }
                    // Tables likewise: the new one applies, a missing one remains from the last state
                    val neuTab = n.tabellen.associateBy { it.schluessel }
                    val tabellen = a.tabellen.map { neuTab[it.schluessel] ?: it } + n.tabellen.filter { x -> a.tabellen.none { it.schluessel == x.schluessel } }
                    Aussage(t, reihe, n.ziel, tabellen)
                }
            }
        }
    }

    // Summary to remember: key (topic and metric) to value
    fun rememberIt(a: List<Aussage>): Map<String, Double> =
        a.flatMap { x -> x.kennzahlen.map { (x.thema.name + "." + it.schluessel) to it.wert } }.toMap()

    @Serializable
    class Gemerkt(val zeit: Long = 0L, val werte: Map<String, Double> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }
    fun writeOut(g: Gemerkt): String = json.encodeToString(Gemerkt.serializer(), g)
    fun readFrom(text: String): Gemerkt? = runCatching { json.decodeFromString(Gemerkt.serializer(), text) }.getOrNull()

    class Aenderung(val thema: Thema, val schluessel: String, val von: Double, val nach: Double, val einheit: Einheit)

    // smallest change that counts as a change
    private fun quantileThreshold(k: Kennzahl): Double = when (k.einheit) {
        Einheit.PROZENT -> 0.1
        Einheit.ANZAHL -> 1.0
        Einheit.PUNKTE -> 0.3
        Einheit.SCHRITTE -> 0.5
        Einheit.KATEGORIE -> 1.0
    }

    const val MAX_AENDERUNGEN = 5
    private val OHNE_VERGLEICH = setOf("ENGPASS_SCHLECHTESTER", "DURCHBRUCH_NEU", "DURCHBRUCH_THEMEN")

    // What has changed against the remembered state; without a remembered state nothing (first opening)
    fun changesOf(alt: Gemerkt?, a: List<Aussage>): List<Aenderung> {
        if (alt == null || alt.werte.isEmpty()) return emptyList()
        val aus = ArrayList<Aenderung>()
        for (x in a) for (k in x.kennzahlen) {
            val v = alt.werte[x.thema.name + "." + k.schluessel] ?: continue
            // The chokepoint with the strongest decline can change; then the percentage values are not comparable.
            // Counts over the last days (breakthrough reports) change daily and say nothing as a change.
            if (k.schluessel in OHNE_VERGLEICH || k.schluessel.startsWith("K_")) continue
            if (abs(k.wert - v) >= quantileThreshold(k) - 1e-9) aus += Aenderung(x.thema, k.schluessel, v, k.wert, k.einheit)
        }
        return aus.take(MAX_AENDERUNGEN)
    }
}
