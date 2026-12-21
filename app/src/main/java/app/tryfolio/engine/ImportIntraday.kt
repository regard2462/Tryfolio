package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.i18n.ImportTexte
import app.tryfolio.market.EigeneImporte
import app.tryfolio.market.EigeneKurse
import java.time.LocalDateTime
import java.time.ZoneId

// Intraday candles and ticks from CSV (TradingView, FirstRate). The file is turned into candles of one interval (ticks and
// second candles into minute candles) and saved per symbol. In the chart of the security page it is in the ranges 1T, 1W and
// 1M as its own series, up to the last day of the file (not up to today). Daily values go into the own price files.
object ImportIntraday {
    const val FORMAT = "intraday"
    const val MAX_KERZEN = 1_500_000
    private const val MIN_MS = 60_000L

    // Series of a symbol: candles with the interval in seconds, time zone of the file and currency of the prices
    class Reihe(val symbol: String, val zone: String, val abstandS: Int, val waehrung: String, val kerzen: List<Candle>)

    class Info(val von: Long, val bis: Long, val anzahl: Int, val abstandS: Int, val zone: String, val waehrung: String)

    // ------------------------------------------------------------ Time

    private val ZEIT = Regex("""(\d{1,2}):(\d{2})(?::(\d{2})(?:[.,](\d{1,9}))?)?\s*(?:(Z)|([+-]\d{2}):?(\d{2}))?\s*$""")

    // Point in time in ms since 1970. Epoch in s or ms counts as UTC, so does a timestamp with an offset, otherwise the time zone of the file.
    internal fun parseTimeMillis(roh: String, zone: ZoneId, tagZuerst: Boolean): Long? {
        val s = roh.trim().trim('"')
        if (s.isEmpty()) return null
        if (s.all { it.isDigit() || it == '.' } && s.count { it == '.' } <= 1) {
            val d = s.toDoubleOrNull() ?: return null
            return when {
                s.substringBefore('.').length >= 12 -> d.toLong()
                s.substringBefore('.').length in 9..11 -> (d * 1000.0).toLong()
                else -> null
            }
        }
        val m = ZEIT.find(s) ?: return null
        val datumTeil = s.substring(0, m.range.first).trim().trimEnd('T', 't', ' ')
        val tag = KursDatei.epochDaysFromText(datumTeil, tagZuerst) ?: return null
        val (j, mo, d) = KursDatei.dateFromDays(tag)
        val h = m.groupValues[1].toInt()
        val mi = m.groupValues[2].toInt()
        val se = m.groupValues[3].ifEmpty { "0" }.toInt()
        val frac = m.groupValues[4].let { if (it.isEmpty()) 0L else (it + "00").take(3).toLong() }
        if (h > 23 || mi > 59 || se > 60) return null
        val sek = tag * 86_400L + h * 3600L + mi * 60L + se
        return when {
            m.groupValues[5] == "Z" -> sek * 1000L + frac
            m.groupValues[6].isNotEmpty() -> {
                val vs = m.groupValues[6]
                val off = (vs.substring(1).toInt() * 3600L + m.groupValues[7].toInt() * 60L) * (if (vs[0] == '-') -1L else 1L)
                (sek - off) * 1000L + frac
            }
            else -> LocalDateTime.of(j, mo, d, h, mi, se).atZone(zone).toInstant().toEpochMilli() + frac
        }
    }

    // ------------------------------------------------------------ Reading

    class Vorschau(val zuordnung: ImportKern.Zuordnung, val tabelle: ImportKern.Tabelle, val kopflos: Boolean)

    private val KOPFLOS = Regex("""^\d{4}-\d{2}-\d{2}[ T]\d{1,2}:\d{2}""")

    fun previewOf(t: ImportKern.Tabelle, z: ImportKern.Zuordnung? = null): Vorschau? {
        if (z != null) return Vorschau(z, t, z.kopf < 0)
        val zu = ImportKern.assignSymbols(t, ImportKern.importSchema(FORMAT))
        if (zu != null) {
            val hatZeit = zu.hasEntry("zeit") || zu.hasEntry("tag")
            if (hatZeit && (zu.hasEntry("close") || zu.hasEntry("preis"))) return Vorschau(zu, t, false)
        }
        // Without a header line (FirstRate): time, then candle or tick by number of columns
        val e = t.zeilen.firstOrNull() ?: return null
        if (!KOPFLOS.containsMatchIn(e.felder.firstOrNull().orEmpty())) return null
        val m = LinkedHashMap<String, Int>()
        m["zeit"] = 0
        when {
            e.felder.size >= 6 -> { m["open"] = 1; m["high"] = 2; m["low"] = 3; m["close"] = 4; m["volumen"] = 5 }
            e.felder.size == 3 -> { m["preis"] = 1; m["volumen"] = 2 }
            e.felder.size == 2 -> m["preis"] = 1
            else -> return null
        }
        val namen = e.felder.indices.map { ImportTexte.t("intra.spalte", (it + 1).toString()) }
        return Vorschau(ImportKern.Zuordnung(m, -1, ImportKern.Voreinstellung("firstrate", "FirstRate", emptySet(), emptyMap()), namen), t, true)
    }

    class Gelesen(val kerzen: List<Candle>, val abstandS: Int, val ticks: Boolean, val taeglich: Boolean)

    // zone: time zone for timestamps without an offset
    fun readFrom(v: Vorschau, zone: ZoneId): ImportKern.Ergebnis<Gelesen> {
        val z = v.zuordnung
        val dk = ImportKern.usesDecimalComma(v.tabelle, z, listOf("open", "high", "low", "close", "preis"))
        val zeilen = ImportKern.dataRows(v.tabelle, z)
        val tagZuerst = KursDatei.detectDayFirst(zeilen.mapNotNull { r -> (z.spalten["zeit"] ?: z.spalten["tag"])?.let { r.felder.getOrNull(it) } })
        val fehler = ArrayList<ImportKern.Fehler>()
        val ticks = !z.hasEntry("close") && z.hasEntry("preis")
        val roh = ArrayList<Candle>(zeilen.size)
        for (r in zeilen) {
            if (r.felder.count { it.isNotBlank() } < 2) continue
            val zeitText = z.valueFor(r, "zeit").let { zt ->
                // Time of day only: the date is in a column of its own
                if (z.hasEntry("tag") && z.hasEntry("zeit") && !zt.any { it == '-' || it == '/' || it == '.' } && zt.contains(':')) z.valueFor(r, "tag") + " " + zt
                else zt.ifEmpty { z.valueFor(r, "tag") }
            }
            val t = parseTimeMillis(zeitText, zone, tagZuerst)
            if (t == null) { fehler += ImportKern.Fehler(r.nr, "zeit", zeitText); continue }
            fun p(f: String): Double? = z.valueFor(r, f).takeIf { it.isNotBlank() }?.let { ImportKern.numberFrom(it, dk) }?.takeIf { it.isFinite() && it > 0 }
            val vol = z.valueFor(r, "volumen").takeIf { it.isNotBlank() }?.let { ImportKern.numberFrom(it, dk) }?.takeIf { it.isFinite() && it >= 0 } ?: 0.0
            if (ticks) {
                val x = p("preis")
                if (x == null) { fehler += ImportKern.Fehler(r.nr, "zahl", z.valueFor(r, "preis")); continue }
                roh += Candle(t, x, x, x, x, vol)
            } else {
                val c = p("close") ?: p("preis")
                if (c == null) { fehler += ImportKern.Fehler(r.nr, "zahl", z.valueFor(r, "close")); continue }
                val o = p("open") ?: c
                roh += Candle(t, o, maxOf(p("high") ?: c, o, c), minOf(p("low") ?: c, o, c), c, vol)
            }
        }
        val sortiert = roh.sortedBy { it.t }
        // Smallest spacing of two points in time (without ties): determines whether to condense to minutes
        var abstand = Long.MAX_VALUE
        for (i in 1 until sortiert.size) { val d = sortiert[i].t - sortiert[i - 1].t; if (d > 0 && d < abstand) abstand = d }
        val taeglich = sortiert.size >= 2 && abstand >= 20L * 3_600_000L
        val kerzen = when {
            sortiert.isEmpty() -> sortiert
            taeglich -> sortiert
            ticks || abstand < MIN_MS -> densify(sortiert, MIN_MS)
            else -> sortiert
        }
        val aS = if (taeglich) 86_400 else if (ticks || abstand < MIN_MS) 60 else if (abstand == Long.MAX_VALUE) 60 else (abstand / 1000L).toInt()
        return ImportKern.Ergebnis(Gelesen(kerzen.take(MAX_KERZEN), aS, ticks, taeglich), fehler, zeilen.size)
    }

    // Candles into candles of a larger interval in milliseconds (open of the first, high, low, close of the last, sum of the volumes)
    fun densify(k: List<Candle>, abstandMs: Long): List<Candle> {
        val aus = ArrayList<Candle>()
        var kb = Long.MIN_VALUE
        var o = 0.0; var h = 0.0; var l = 0.0; var c = 0.0; var v = 0.0
        for (x in k) {
            val b = Math.floorDiv(x.t, abstandMs)
            if (b != kb) {
                if (kb != Long.MIN_VALUE) aus += Candle(kb * abstandMs, o, h, l, c, v)
                kb = b; o = x.open; h = x.high; l = x.low; c = x.close; v = x.volume
            } else { h = maxOf(h, x.high); l = minOf(l, x.low); c = x.close; v += x.volume }
        }
        if (kb != Long.MIN_VALUE) aus += Candle(kb * abstandMs, o, h, l, c, v)
        return aus
    }

    // ------------------------------------------------------------ Storage form

    fun encodeText(r: Reihe): String {
        val b = StringBuilder("v1;").append(r.symbol).append(';').append(r.zone).append(';').append(r.abstandS).append(';').append(r.waehrung).append('\n')
        for (c in r.kerzen) b.append(c.t).append(';').append(c.open).append(';').append(c.high).append(';').append(c.low).append(';').append(c.close).append(';').append(c.volume).append('\n')
        return b.toString()
    }

    fun decodeText(text: String): Reihe? {
        val zl = text.split('\n')
        val k = zl.firstOrNull()?.split(';') ?: return null
        if (k.size < 5 || k[0] != "v1") return null
        val ks = ArrayList<Candle>(zl.size)
        for (i in 1 until zl.size) {
            val p = zl[i].split(';')
            if (p.size < 6) continue
            ks += Candle(p[0].toLongOrNull() ?: continue, p[1].toDoubleOrNull() ?: continue, p[2].toDoubleOrNull() ?: continue, p[3].toDoubleOrNull() ?: continue, p[4].toDoubleOrNull() ?: continue, p[5].toDoubleOrNull() ?: 0.0)
        }
        return Reihe(k[1], k[2], k[3].toIntOrNull() ?: 60, k[4], ks)
    }

    fun id(symbol: String) = "intra-$symbol"

    // Lay new candles over existing ones: per point in time the new one applies
    internal fun joinTogether(alt: Reihe?, neu: Reihe): Reihe {
        if (alt == null || alt.abstandS != neu.abstandS) return neu
        val m = LinkedHashMap<Long, Candle>()
        for (c in alt.kerzen) m[c.t] = c
        for (c in neu.kerzen) m[c.t] = c
        return Reihe(neu.symbol, neu.zone, neu.abstandS, neu.waehrung, m.values.sortedBy { it.t })
    }

    // ------------------------------------------------------------ Access for the chart

    @Volatile private var merk: Pair<Pair<Int, String>, Reihe?>? = null

    fun seriesOf(symbol: String): Reihe? {
        val s = symbol.uppercase()
        val st = EigeneImporte.stand.value
        merk?.takeIf { it.first == (st to s) }?.let { return it.second }
        val e = EigeneImporte.entriesOfKind(EigeneImporte.Art.INTRADAY).firstOrNull { it.kennung == s }
        val r = e?.let { EigeneImporte.readFrom(it.art, it.id) }?.let { decodeText(it) }
        merk = (st to s) to r
        return r
    }

    fun hasEntry(symbol: String): Boolean = EigeneImporte.entriesOfKind(EigeneImporte.Art.INTRADAY).any { it.kennung == symbol.uppercase() }

    fun info(symbol: String): Info? = seriesOf(symbol)?.takeIf { it.kerzen.isNotEmpty() }?.let { Info(it.kerzen.first().t, it.kerzen.last().t, it.kerzen.size, it.abstandS, it.zone, it.waehrung) }

    // Days (calendar day of the time zone) of the candles, ascending, with the index of the first candle per day
    private fun candleDays(k: List<Candle>, zone: ZoneId): List<Pair<Long, Int>> {
        val aus = ArrayList<Pair<Long, Int>>()
        var letzter = Long.MIN_VALUE
        for ((i, c) in k.withIndex()) {
            val tag = Math.floorDiv(c.t + zone.rules.getOffset(java.time.Instant.ofEpochMilli(c.t)).totalSeconds * 1000L, 86_400_000L)
            if (tag != letzter) { aus += tag to i; letzter = tag }
        }
        return aus
    }

    // Candles of the range, counted from the last day of the file: 1T the last day, 1W the last five, 1M the last 21 trading days,
    // condensed to the interval of the range (2, 15, 30 minutes) as far as the file is finer. In the currency of the file.
    fun seriesFor(symbol: String, range: Range): Pair<Series, String>? {
        if (!range.intraday) return null
        val r = seriesOf(symbol)?.takeIf { it.kerzen.isNotEmpty() } ?: return null
        val zone = runCatching { ZoneId.of(r.zone) }.getOrDefault(ZoneId.of("UTC"))
        val tage = candleDays(r.kerzen, zone)
        val anzahl = when (range) { Range.D1 -> 1; Range.W1 -> 5; else -> 21 }
        val ab = tage[maxOf(0, tage.size - anzahl)].second
        val fenster = r.kerzen.subList(ab, r.kerzen.size)
        val ziel = when (range) { Range.D1 -> 2; Range.W1 -> 15; else -> 30 } * MIN_MS
        val k = if (r.abstandS * 1000L < ziel && r.abstandS < 86_400) densify(fenster, ziel) else fenster
        return Series(k) to r.waehrung
    }

    // ------------------------------------------------------------ Session

    private val ZONEN = listOf("America/New_York", "UTC", "Europe/Berlin")

    fun sessionOf(dateiname: String, daten: ByteArray): ImportFormate.Sitzung? {
        val t = ImportKern.tableOf(daten)
        val schema = ImportKern.importSchema(FORMAT)
        val v0 = previewOf(t) ?: return null
        val vorgabe = ImportKern.tickerFromFileName(dateiname, ersatz = false, max = 16)
        return object : ImportFormate.Sitzung {
            override val format = ImportFormate.INTRADAY
            var v = v0
            var symbol = vorgabe
            // Timestamps without offset: FirstRate and most US exports run in New York time
            var zone = ZONEN[0]
            var waehrung = KursDatei.currencyOf(vorgabe).let { if (it == "GBp") "GBP" else it }
            override fun columnOf(feld: String, spalte: Int?) { v = previewOf(t, v.zuordnung.mit(feld, spalte)) ?: v }
            override fun parameter(id: String, wert: String) {
                when (id) {
                    "symbol" -> { symbol = ImportKern.identifierOf(wert, 16); waehrung = KursDatei.currencyOf(symbol).let { if (it == "GBp") "GBP" else it } }
                    "zone" -> zone = wert.trim()
                    else -> waehrung = wert.trim().uppercase().take(3)
                }
            }
            private fun isZoneOk() = runCatching { ZoneId.of(zone) }.getOrNull()
            override fun modelOf(): ImportFormate.Modell {
                val zi = isZoneOk()
                val e = readFrom(v, zi ?: ZoneId.of("UTC"))
                val g = e.daten
                val summe = ArrayList<String>()
                summe += ImportTexte.t(if (g.ticks) "intra.ticks" else "intra.kerzen", g.kerzen.size.toString())
                if (g.kerzen.isNotEmpty()) {
                    summe += ImportTexte.t("intra.zeitraum", ImportKern.dayText(Math.floorDiv(g.kerzen.first().t, 86_400_000L)), ImportKern.dayText(Math.floorDiv(g.kerzen.last().t, 86_400_000L)))
                    summe += if (g.taeglich) ImportTexte.t("intra.taeglich") else ImportTexte.t("intra.abstand", (g.abstandS / 60).coerceAtLeast(1).toString())
                }
                val fehler = if (zi == null) e.fehler + ImportKern.Fehler(0, "zone", zone) else e.fehler
                val felder = listOf("zeit", "tag", "open", "high", "low", "close", "preis", "volumen").filter { v.zuordnung.hasEntry(it) }
                return ImportFormate.modelWithTable(
                    FORMAT, v.zuordnung, t, schema,
                    listOf(ImportFormate.Param("symbol", symbol, true), ImportFormate.Param("zone", zone, false), ImportFormate.Param("waehrung", waehrung, false)),
                    summe, fehler, g.kerzen.isNotEmpty() && symbol.isNotEmpty() && zi != null, felder,
                )
            }
            override fun persist(): Int {
                val zi = isZoneOk() ?: return 0
                val g = readFrom(v, zi).daten
                if (g.kerzen.isEmpty() || symbol.isEmpty()) return 0
                if (g.taeglich) {
                    // Daily values belong to the own price files
                    return EigeneKurse.persist(listOf(KursDatei.Reihe(symbol, g.kerzen.map { it.copy(t = Math.floorDiv(it.t, 86_400_000L) * 86_400_000L) }, KursDatei.currencyOf(symbol))))
                        .let { if (it > 0) g.kerzen.size else 0 }
                }
                val neu = Reihe(symbol, zone, g.abstandS, waehrung.ifBlank { "USD" }, g.kerzen)
                val z = joinTogether(seriesOf(symbol), neu)
                val zeitraum = ImportKern.dayText(Math.floorDiv(z.kerzen.first().t, 86_400_000L)) + " " + ImportTexte.t("anl.bis") + " " + ImportKern.dayText(Math.floorDiv(z.kerzen.last().t, 86_400_000L))
                val ok = EigeneImporte.persist(EigeneImporte.Art.INTRADAY, id(symbol), symbol, symbol, z.kerzen.size, zeitraum, encodeText(z))
                return if (ok) g.kerzen.size else 0
            }
        }
    }
}
