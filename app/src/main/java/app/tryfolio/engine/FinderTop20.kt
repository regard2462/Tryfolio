package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.pow

// Rueckblick Top 20 je Monat (Phase 1, ohne Oberflaeche): Format der eingefrorenen Datei
// assets/indikatoren/finder_top20.json, Zusammenfuehren alter und neuer Stichtage, Leistung bis zum Datenende (vorab gerechnet),
// Fortschreiben eines Depots mit Kursen und Zusammenfassung. Erzeugt wird die Datei vom Werkzeug :desktop:finderTop20. Je
// Stichtag sind Liste, Punktzahlen, Phase und Abdeckung eingefroren (nur anhaengen); Rendite und Reihen bis zum Datenende
// rechnet das Werkzeug bei jedem Lauf neu. Die Datei enthaelt keine Kurse (ohneKurse): Endwerte und Indexwerte am Kauftag rechnet
// die App bei Bedarf aus ihren eigenen Kursabrufen (FinderTop20Ansicht.laufzeit).
object FinderTop20 {

    const val SCHEMA = 1
    const val TOP = 20

    // Phase nach Abdeckung der Mitglieder durch Analystenurteile (Anteil mit Urteil in den letzten 365 Tagen)
    const val PHASE_B_AB = 0.70
    const val PHASE_C_AB = 0.85

    fun phase(analysten: Double): String = if (analysten >= PHASE_C_AB) "C" else if (analysten >= PHASE_B_AB) "B" else "A"

    // Endwert eines Werts am Datenende: Gesamtrenditeindex (Kurs mit wieder angelegten Dividenden), Schlusskurs, Tag
    @Serializable
    data class Ende(val ix: Double, val kurs: Double, val tag: String)

    // Ein Stichtag. Eingefroren: t bis dat, k, p, b. Neu gerechnet: alles ab ik.
    @Serializable
    data class Stichtag(
        val t: String,
        // Kauftag (erster Handelstag nach dem Stichtag)
        val kauf: String,
        // Phase A, B oder C (siehe phase)
        val ph: String,
        // Mitglieder laut Liste, davon mit Kursreihe (gemessen), davon am Stichtag bewertet
        val soll: Int,
        val gem: Int,
        val bew: Int,
        // Anteil der bewerteten Werte mit Analystenurteil im letzten Jahr, Prozent
        val ana: Int,
        // Anteil der bewerteten Werte mit Daten je Bereich (Bewertung, Qualitaet, Analysten, Kurstrend), Prozent
        val dat: List<Int>,
        // Kennungen der 20 Werte, Punktzahl mal 10 (Ganzzahl), Bereichspunkte (vier je Wert, -1 ohne Daten) flach
        val k: List<String>,
        val p: List<Int>,
        val b: List<Int>,
        // Gewicht je Wert beim Kauf (gleich)
        val g: Double = 1.0 / TOP,
        // Gesamtrenditeindex je Wert am Kauftag, in der Reihenfolge von k (null: kein Kurs am Kauftag, Wert zaehlt nicht)
        val ik: List<Double?> = emptyList(),
        // Index S&P 500 TR und MSCI World (URTH) am Kauftag
        val ks: Double? = null,
        val km: Double? = null,
        // Rendite bis zum Datenende (Bruchteil): Depot nach Kosten, S&P 500 TR, MSCI World, Schnitt der gemessenen Werte
        val r: List<Double?> = emptyList(),
        // Werte mit Kurs am Kauftag, davon vor dem Datenende nicht mehr gehandelt, Zahl im Schnitt, Zahl ueber dem S&P 500
        val nr: Int = 0,
        val ne: Int = 0,
        val nd: Int = 0,
        val ue: Int = 0,
        // Bester und schlechtester Wert: Kennung und Rendite bis zum Datenende
        val best: List<String> = emptyList(),
        val schlecht: List<String> = emptyList(),
        // Reihen, Wert 100 am Kauftag mal 10 (Ganzzahl): Depot nach Kosten, S&P 500 TR, MSCI World, Schnitt. Punkte
        // je drei Monate nach dem Kauf, der letzte Punkt liegt am Datenende.
        val qp: List<Int> = emptyList(),
        val qs: List<Int> = emptyList(),
        val qm: List<Int> = emptyList(),
        val qd: List<Int> = emptyList(),
    ) {
        val tag: Long get() = LocalDate.parse(t).toEpochDay()
        val kaufTag: Long get() = LocalDate.parse(kauf).toEpochDay()
    }

    @Serializable
    data class Kopf(
        val schema: Int = SCHEMA,
        // Tag der Erzeugung, Datenende (letzter Kurstag), Stand der Mitgliederliste
        val stand: String,
        val bis: String,
        val mitgliederStand: String,
        val universum: String = "sp500",
        // Gewichte der vier Bereiche im Test
        val gewichte: Map<String, Double>,
        val bereiche: List<String>,
        // Vergleichsreihen: Kennung der Kursquelle je Linie (spx, msci) und ihr Endwert (nur im Speicher, nicht in der Datei)
        val vergleich: Map<String, String>,
        val vergleichEnde: Map<String, Ende> = emptyMap(),
        // Halber Spread beim Kauf in Basispunkten (Spread 20 Basispunkte)
        val kostenKauf: Double,
        val phasen: Map<String, Double>,
        // Endwerte aller Werte, die je in einer Liste standen (nur im Speicher, nicht in der Datei)
        val werte: Map<String, Ende> = emptyMap(),
    )

    @Serializable
    data class Datei(val kopf: Kopf, val stichtage: List<Stichtag>)

    // Kopf und Stichtage flach in einem Objekt (Kopf-Felder oben, dann "stichtage")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    // Leere Kurs-Felder (ohne Kurse) stehen nicht in der Datei
    private val OHNE_LEER = setOf("ik", "werte", "vergleichEnde", "qs", "qm")

    private fun schlank(o: kotlinx.serialization.json.JsonElement): String {
        val obj = o as kotlinx.serialization.json.JsonObject
        return kotlinx.serialization.json.JsonObject(obj.filterNot { (k, v) ->
            k in OHNE_LEER && ((v as? kotlinx.serialization.json.JsonArray)?.isEmpty() == true || (v as? kotlinx.serialization.json.JsonObject)?.isEmpty() == true)
        }).toString()
    }

    private fun kopfText(k: Kopf): String = schlank(json.encodeToJsonElement(Kopf.serializer(), k))

    // Ohne einzelne Kurse: keine Endwerte, keine Werte der Vergleichsindizes (am Kauftag, Rendite, Reihe). Depot, Schnitt,
    // Differenzen und Listen bleiben. Die Indexwerte ergaenzt die App mit indizesErgaenzen aus ihren Kursabrufen.
    fun ohneKurse(d: Datei): Datei = Datei(
        d.kopf.copy(vergleichEnde = emptyMap(), werte = emptyMap()),
        d.stichtage.map { s ->
            s.copy(ik = emptyList(), ks = null, km = null, qs = emptyList(), qm = emptyList(),
                r = s.r.mapIndexed { i, v -> if (i == 1 || i == 2) null else v })
        },
    )

    // Rendite und Reihe von S&P 500 TR (spx) und MSCI World (msci) je Stichtag aus Gesamtrenditereihen (Zeit in ms, Wert),
    // gerechnet wie in leistung. Felder, die schon gefuellt sind, bleiben; ohne Reihe bleibt die Linie leer.
    fun indizesErgaenzen(d: Datei, spx: List<Pair<Long, Double>>?, msci: List<Pair<Long, Double>>?): Datei {
        fun kerzen(r: List<Pair<Long, Double>>?) = r?.takeIf { it.size >= 2 }?.map { (t, v) -> Candle(t, v, v, v, v) }
        val sk = kerzen(spx)
        val mk = kerzen(msci)
        if (sk == null && mk == null) return d
        val bis = LocalDate.parse(d.kopf.bis).toEpochDay()
        return d.copy(stichtage = d.stichtage.map { s ->
            val gi = gitter(s.kaufTag, bis)
            fun index(r: List<Candle>?): List<Double>? {
                val a = r?.let { kaufWert(it, s.kaufTag) } ?: return null
                return gi.map { (wertAm(r, it) ?: a) / a }
            }
            val sx = if (s.r.getOrNull(1) == null || s.qs.isEmpty()) index(sk) else null
            val mx = if (s.r.getOrNull(2) == null || s.qm.isEmpty()) index(mk) else null
            if (sx == null && mx == null) return@map s
            val r = (0 until maxOf(4, s.r.size)).map { s.r.getOrNull(it) }.toMutableList()
            fun rund(v: Double) = Math.round(v * 10_000.0) / 10_000.0
            if (sx != null && r[1] == null) r[1] = rund(sx.last() - 1.0)
            if (mx != null && r[2] == null) r[2] = rund(mx.last() - 1.0)
            s.copy(
                r = r,
                qs = s.qs.ifEmpty { sx?.map { zehntel(it) } ?: emptyList() },
                qm = s.qm.ifEmpty { mx?.map { zehntel(it) } ?: emptyList() },
            )
        })
    }

    // Eine Zeile je Stichtag, damit Aenderungen im Verlauf lesbar bleiben.
    fun schreiben(d: Datei): String {
        val kopf = kopfText(d.kopf).removeSuffix("}")
        return kopf + ",\"stichtage\":[\n" + d.stichtage.joinToString(",\n") { schlank(json.encodeToJsonElement(Stichtag.serializer(), it)) } + "\n]}\n"
    }

    fun lesen(text: String): Datei? = runCatching {
        val o = json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject
        val st = o["stichtage"] ?: return null
        val k = json.decodeFromJsonElement(Kopf.serializer(), kotlinx.serialization.json.JsonObject(o.filterKeys { it != "stichtage" }))
        Datei(k, json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(Stichtag.serializer()), st))
    }.getOrNull()

    // Alt (eingefroren) und neu: Stichtage, die schon in alt stehen, bleiben ausser den neu gerechneten Feldern (ab ik)
    // unveraendert, auch wenn neu eine andere Liste hat. Neue Stichtage kommen dazu. Sortiert nach Tag.
    fun zusammenfuehren(alt: List<Stichtag>, neu: List<Stichtag>): List<Stichtag> {
        val neuJe = neu.associateBy { it.t }
        val altJe = alt.associateBy { it.t }
        return (altJe.keys + neuJe.keys).sorted().map { t ->
            val a = altJe[t]
            val n = neuJe[t]
            when {
                a == null -> n!!
                n == null -> a
                else -> a.mitLeistung(n)
            }
        }
    }

    // Eingefrorener Teil dieses Stichtags, Leistung (ab ik) von l
    fun Stichtag.mitLeistung(l: Stichtag): Stichtag = copy(
        ik = l.ik, ks = l.ks, km = l.km, r = l.r, nr = l.nr, ne = l.ne, nd = l.nd, ue = l.ue, best = l.best, schlecht = l.schlecht,
        qp = l.qp, qs = l.qs, qm = l.qm, qd = l.qd,
    )

    // ------------------------------------------------------------ Rechnung bis heute

    // Wert der Reihe am Tag (letzte Kerze am Tag oder davor, ohne Altersgrenze), null vor der ersten Kerze.
    fun wertAm(reihe: List<Candle>, tag: Long): Double? {
        val i = FinderRueckblick.bisTag(reihe, tag)
        return if (i < 0) null else reihe[i].close.takeIf { it > 0 && it.isFinite() }
    }

    // Kaufkurs: wie wertAm, aber die Kerze darf hoechstens KURS_ALTER_TAGE alt sein (sonst ist der Wert nicht mehr gehandelt)
    fun kaufWert(reihe: List<Candle>, kauf: Long): Double? = FinderRueckblick.kursZum(reihe, kauf)

    // Datum je drei Monate nach dem Kauf bis zum Datenende, dazu das Datenende selbst
    fun gitter(kauf: Long, bis: Long): List<Long> {
        val aus = ArrayList<Long>()
        var m = 3L
        while (true) {
            val d = LocalDate.ofEpochDay(kauf).plusMonths(m).toEpochDay()
            if (d >= bis) break
            aus += d
            m += 3
        }
        aus += bis
        return aus
    }

    private fun zehntel(x: Double): Int = Math.round(x * 1000.0).toInt()

    // Auf n gueltige Stellen gerundet (Absichtlich grob: Indexwerte und der Kurs am Datenende tragen so keine genauen
    // Rohkurse. Der Fehler im Verhaeltnis bleibt unter 0,05 Prozent bei vier Stellen.)
    fun sig(x: Double, n: Int = 4): Double {
        if (x == 0.0 || !x.isFinite()) return x
        val d = n - Math.ceil(Math.log10(Math.abs(x))).toInt()
        val f = 10.0.pow(d)
        return Math.round(x * f) / f
    }

    // Leistung eines Stichtags: Reihen sind Gesamtrenditereihen (Kurs mit wieder angelegten Dividenden), korb die der
    // Top 20 in der Reihenfolge von s.k (null: keine Daten), schnitt die aller bewerteten Werte. Gleichgewichtet, kaufen
    // und halten ab dem Kauftag, Kosten (Bruchteil) nur beim Depot.
    fun leistung(s: Stichtag, bis: Long, korb: List<List<Candle>?>, spx: List<Candle>, msci: List<Candle>, schnitt: List<List<Candle>>, kosten: Double): Stichtag {
        val kauf = s.kaufTag
        val gi = gitter(kauf, bis)
        fun lauf(reihen: List<List<Candle>>): Pair<List<Double>, List<Boolean>>? {
            val start = reihen.map { kaufWert(it, kauf) }
            val nutz = reihen.indices.filter { start[it] != null }
            if (nutz.isEmpty()) return null
            val werte = gi.map { g -> nutz.sumOf { i -> (wertAm(reihen[i], g) ?: start[i]!!) / start[i]!! } / nutz.size }
            val ende = nutz.map { i -> FinderRueckblick.tag(reihen[i].last().t) < bis - FinderRueckblick.KURS_ALTER_TAGE }
            return werte to ende
        }
        val ik = korb.map { r -> r?.let { kaufWert(it, kauf) } }
        val depot = lauf(korb.filterNotNull())
        val dur = lauf(schnitt)
        fun index(r: List<Candle>): Pair<Double, List<Double>>? {
            val a = kaufWert(r, kauf) ?: return null
            return a to gi.map { (wertAm(r, it) ?: a) / a }
        }
        val sx = index(spx)
        val mx = index(msci)
        val netto = 1.0 - kosten
        val rp = depot?.first?.map { it * netto }
        val rendite = listOf(rp?.last()?.minus(1.0), sx?.second?.last()?.minus(1.0), mx?.second?.last()?.minus(1.0), dur?.first?.last()?.minus(1.0))
        // Einzelrenditen fuer bester/schlechtester/ueber S&P
        val einzel = s.k.indices.mapNotNull { i ->
            val r = korb.getOrNull(i) ?: return@mapNotNull null
            val a = ik[i] ?: return@mapNotNull null
            s.k[i] to ((wertAm(r, bis) ?: a) / a - 1.0)
        }
        val bester = einzel.maxByOrNull { it.second }
        val schlechtester = einzel.minByOrNull { it.second }
        val spxR = rendite[1]
        return s.copy(
            ik = ik.map { it?.let { v -> sig(v) } },
            ks = sx?.first?.let { sig(it) }, km = mx?.first?.let { sig(it) },
            r = rendite.map { it?.let { v -> Math.round(v * 10_000.0) / 10_000.0 } },
            nr = einzel.size, ne = depot?.second?.count { it } ?: 0, nd = dur?.first?.let { schnitt.count { r -> kaufWert(r, kauf) != null } } ?: 0,
            ue = if (spxR == null) 0 else einzel.count { it.second > spxR },
            best = bester?.let { listOf(it.first, (Math.round(it.second * 10_000.0) / 10_000.0).toString()) } ?: emptyList(),
            schlecht = schlechtester?.let { listOf(it.first, (Math.round(it.second * 10_000.0) / 10_000.0).toString()) } ?: emptyList(),
            qp = rp?.map { zehntel(it) } ?: emptyList(), qs = sx?.second?.map { zehntel(it) } ?: emptyList(),
            qm = mx?.second?.map { zehntel(it) } ?: emptyList(), qd = dur?.first?.map { zehntel(it) } ?: emptyList(),
        )
    }

    // ------------------------------------------------------------ Fortschreiben mit aktuellen Kursen

    // Wert eines Depots (1,0 am Kauftag, nach Kosten) mit aktuellen Kursen: Summe Gewicht mal Index am Datenende mal
    // (Kurs heute durch Schlusskurs am Datenende), je Wert geteilt durch den Index am Kauftag. Werte ohne Kurs am Kauftag
    // fallen weg (die Gewichte der uebrigen werden angehoben). Fehlt der Kurs heute oder ist der Wert vor dem Datenende
    // ausgeschieden (Tag des Endwerts vor bis minus Toleranz), bleibt der Endwert. Dividenden seit dem Datenende fehlen.
    fun depotHeute(s: Stichtag, werte: Map<String, Ende>, bis: String, kursHeute: Map<String, Double>, kosten: Double): Double? {
        val ber = s.k.indices.mapNotNull { i ->
            val a = s.ik.getOrNull(i) ?: return@mapNotNull null
            val e = werte[s.k[i]] ?: return@mapNotNull null
            if (a <= 0 || e.kurs <= 0) return@mapNotNull null
            val handelbar = LocalDate.parse(e.tag).toEpochDay() >= LocalDate.parse(bis).toEpochDay() - FinderRueckblick.KURS_ALTER_TAGE
            val faktor = kursHeute[s.k[i]]?.takeIf { handelbar && it > 0 && it.isFinite() }?.let { it / e.kurs } ?: 1.0
            e.ix * faktor / a
        }
        if (ber.isEmpty()) return null
        return ber.sum() / ber.size * (1.0 - kosten)
    }

    // Eine Vergleichslinie (S&P 500 TR, MSCI World) fortgeschrieben: Index am Datenende mal Kurs heute durch Schlusskurs
    // am Datenende, geteilt durch den Index am Kauftag.
    fun vergleichHeute(kaufIndex: Double?, ende: Ende?, kursHeute: Double?): Double? {
        if (kaufIndex == null || kaufIndex <= 0 || ende == null) return null
        val f = kursHeute?.takeIf { it > 0 && it.isFinite() && ende.kurs > 0 }?.let { it / ende.kurs } ?: 1.0
        return ende.ix * f / kaufIndex
    }

    // ------------------------------------------------------------ Kennzahlen

    // Jahre zwischen Kauftag und Datenende
    fun jahre(s: Stichtag, bis: String): Double = (LocalDate.parse(bis).toEpochDay() - s.kaufTag) / 365.25

    // Rendite pro Jahr, erst ab einem Jahr Haltedauer (sonst null)
    fun proJahr(rendite: Double?, jahre: Double): Double? =
        if (rendite == null || jahre < 1.0 || rendite <= -1.0) null else (1.0 + rendite).pow(1.0 / jahre) - 1.0

    // Differenz Depot gegen S&P 500 TR in Bruchteilen (null ohne beide)
    fun differenz(s: Stichtag): Double? {
        val a = s.r.getOrNull(0) ?: return null
        val b = s.r.getOrNull(1) ?: return null
        return a - b
    }

    data class Zusammen(
        val anzahl: Int, val schlagen: Int, val mittel: Double?, val median: Double?, val mittelProJahr: Double?, val anzahlProJahr: Int,
        val schlagenProJahr: Int,
    )

    // Zusammenfassung ueber die Stichtage (alle, oder nur einer Phase)
    fun zusammenfassen(st: List<Stichtag>, bis: String, phase: String? = null): Zusammen {
        val l = st.filter { phase == null || it.ph == phase }
        val d = l.mapNotNull { differenz(it) }
        val pa = l.mapNotNull { s ->
            val j = jahre(s, bis)
            val a = proJahr(s.r.getOrNull(0), j) ?: return@mapNotNull null
            val b = proJahr(s.r.getOrNull(1), j) ?: return@mapNotNull null
            a - b
        }
        val sortiert = d.sorted()
        val median = if (sortiert.isEmpty()) null else if (sortiert.size % 2 == 1) sortiert[sortiert.size / 2] else (sortiert[sortiert.size / 2 - 1] + sortiert[sortiert.size / 2]) / 2.0
        return Zusammen(d.size, d.count { it > 0 }, d.takeIf { it.isNotEmpty() }?.average(), median, pa.takeIf { it.isNotEmpty() }?.average(), pa.size, pa.count { it > 0 })
    }
}
