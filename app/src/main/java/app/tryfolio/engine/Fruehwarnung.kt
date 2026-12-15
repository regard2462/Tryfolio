package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Fruehwarnzeichen fuer den Aktienmarkt, je mit einer Ampel. Keines sagt einen Crash zuverlaessig voraus;
// zusammen zeigen sie, ob sich Risiken haeufen.
// Zinskurve (10 Jahre minus 3 Monate, US-Staatsanleihen, Quelle US-Finanzministerium): Eine Inversion ging allen
// US-Rezessionen seit 1968 voraus, mit 6 bis 18 Monaten Abstand. Gefaehrlich wird es oft, wenn sie wieder steiler wird.
// Sahm-Regel (US-Arbeitslosenquote, Bureau of Labor Statistics): Steigt der Dreimonatsschnitt um 0,5 Punkte ueber
// sein Tief der letzten zwoelf Monate, hatte eine Rezession meist schon begonnen.
// VIX ueber 30 gilt als Panik. Liegt der VIX ueber dem VIX3M, ist der Stress akut.
// Trend: Die grossen Baerenmaerkte verliefen unter der 200-Tage-Linie.
// Finanzstress (seit 5.94): St. Louis Fed Financial Stress Index (STLFSI4) aus 18 Wochenreihen, darunter sechs
// Renditeabstaende. Null ist der Durchschnitt seit 1993, eins eine Standardabweichung darueber.
// Hochzins-Spread (seit 5.94): ICE BofA US High Yield Index Option-Adjusted Spread (BAMLH0A0HYM2) ueber FRED. Der
// Nutzer ruft ihn selbst ab; FRED zeigt bei ICE-Reihen nur die letzten drei Jahre.
object Fruehwarnung {

    enum class Ampel { GRUEN, GELB, ROT }

    // Ein Zeichen: Schluessel, Ampel, aktueller Wert, Verlauf (Zeit in Millisekunden, aelteste zuerst) und Zeitpunkt
    // des Abrufs, wo die Quelle ihn verlangt (BLS).
    data class Zeichen(
        val schluessel: String, val ampel: Ampel, val wert: Double, val verlauf: List<Pair<Long, Double>> = emptyList(), val abgerufen: Long = 0L,
        // Zeilen im aufgeklappten Zeichen (Hochzins: Aufschlag je Ratingklasse, KreditSpreads), nur im Arbeitsspeicher
        val zeilen: List<Pair<String, Double>> = emptyList(),
    )

    const val ZINSKURVE = "zinskurve"
    const val SAHM = "sahm"
    const val VIX = "vix"
    const val VIX_STRUKTUR = "vix_struktur"
    const val VIX_ABSTAND = "vix_abstand"
    const val TREND_SP500 = "trend_sp500"
    const val TREND_DAX = "trend_dax"
    const val STRESS = "stress"
    const val HOCHZINS = "hochzins"

    // Reihenfolge der Anzeige
    val ALLE = listOf(ZINSKURVE, SAHM, VIX, VIX_STRUKTUR, VIX_ABSTAND, STRESS, HOCHZINS, TREND_SP500, TREND_DAX)

    // Wochenwerte des STLFSI4 bei FRED (CSV ohne Schluessel), Quellenangabe Pflicht
    fun stressAdresse(von: java.time.LocalDate) = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=STLFSI4&cosd=$von"
    const val STRESS_SEITE = "https://fred.stlouisfed.org/series/STLFSI4"

    // Finanzstress: ab 1 Rot (deutlich mehr Stress als im Schnitt), ab 0 Gelb, darunter Gruen. Verlauf zwei Jahre.
    fun stress(reihe: List<Pair<Long, Double>>): Zeichen? {
        val (t, w) = reihe.lastOrNull() ?: return null
        val ampel = if (w >= 1.0) Ampel.ROT else if (w >= 0.0) Ampel.GELB else Ampel.GRUEN
        return Zeichen(STRESS, ampel, w, reihe.filter { it.first >= t - 730 * TAG })
    }

    // Tageswerte des Hochzins-Spreads in Prozentpunkten (CSV ohne Schluessel), Quellenangabe Pflicht
    fun hochzinsAdresse(von: java.time.LocalDate) = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=BAMLH0A0HYM2&cosd=$von"

    // Hochzins-Spread: Rot ab 6 Punkten oder 2 Punkte ueber dem Tief der letzten 52 Wochen (Geldgeber ziehen sich
    // schnell zurueck), Gelb ab 4,5 oder 1 Punkt ueber dem Tief, sonst Gruen. Verlauf zwei Jahre.
    fun hochzins(reihe: List<Pair<Long, Double>>): Zeichen? {
        val (t, w) = reihe.lastOrNull() ?: return null
        val tief = reihe.filter { it.first >= t - 364 * TAG }.minOf { it.second }
        val ampel = when {
            w >= 6.0 || w - tief >= 2.0 -> Ampel.ROT
            w >= 4.5 || w - tief >= 1.0 -> Ampel.GELB
            else -> Ampel.GRUEN
        }
        return Zeichen(HOCHZINS, ampel, w, reihe.filter { it.first >= t - 730 * TAG })
    }

    fun treasuryAdresse(jahr: Int) =
        "https://home.treasury.gov/resource-center/data-chart-center/interest-rates/daily-treasury-rates.csv/$jahr/all" +
            "?type=daily_treasury_yield_curve&field_tdr_date_value=$jahr&page&_format=csv"

    const val BLS = "https://api.bls.gov/publicAPI/v1/timeseries/data/LNS14000000"

    private const val TAG = 86_400_000L

    // Zinsabstand 10 Jahre minus 3 Monate aus der CSV des US-Finanzministeriums (Datum MM/TT/JJJJ), aelteste zuerst.
    fun treasuryLesen(csv: String): List<Pair<Long, Double>> {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (zeilen.isEmpty()) return emptyList()
        val kopf = zeilen[0].split(',').map { it.trim().trim('"').lowercase() }
        val i3 = kopf.indexOf("3 mo"); val i10 = kopf.indexOf("10 yr")
        if (i3 < 0 || i10 < 0) return emptyList()
        // [Speicher] Nur die drei gebrauchten Felder je Zeile herausschneiden (statt alle vierzehn zu zerlegen) und das Datum ohne Muster lesen
        return zeilen.drop(1).mapNotNull { z ->
            val t = treasuryZeit(feld(z, 0)?.trim()?.trim('"').orEmpty()) ?: return@mapNotNull null
            val a = feld(z, i3)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
            val b = feld(z, i10)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
            t to (b - a)
        }.sortedBy { it.first }
    }

    // Feld Nummer spalte einer Zeile (wie split(',')[spalte]); null, wenn die Zeile kuerzer ist
    private fun feld(z: String, spalte: Int): String? {
        var von = 0
        for (k in 0 until spalte) {
            val c = z.indexOf(',', von)
            if (c < 0) return null
            von = c + 1
        }
        val bis = z.indexOf(',', von).let { if (it < 0) z.length else it }
        return z.substring(von, bis)
    }

    // MM/TT/JJJJ als Zeitpunkt (12 Uhr UTC) wie BrokerExport.zeit; null, wenn die Schreibweise nicht passt
    private fun treasuryZeit(s: String): Long? {
        if (s.length != 10 || s[2] != '/' || s[5] != '/') return null
        for (k in 0 until 10) if (k != 2 && k != 5 && s[k] !in '0'..'9') return null
        val mo = (s[0] - '0') * 10 + (s[1] - '0')
        val ta = (s[3] - '0') * 10 + (s[4] - '0')
        val ja = s.substring(6, 10).toInt()
        if (mo !in 1..12 || ta !in 1..31) return 0L
        return try {
            java.time.LocalDate.of(ja, mo, ta).toEpochDay() * TAG + 12 * 3_600_000L
        } catch (_: java.time.DateTimeException) {
            BrokerExport.zeit(s.substring(6, 10) + "-" + s.substring(0, 2) + "-" + s.substring(3, 5))
        }
    }

    // Zinskurve: Gelb, solange sie invertiert ist (unter null); Rot, wenn sie nach einer Inversion in den letzten
    // 18 Monaten wieder ueber null steht; sonst Gruen.
    fun zinskurve(reihe: List<Pair<Long, Double>>): Zeichen? {
        val (t, w) = reihe.lastOrNull() ?: return null
        val invertiertKuerzlich = reihe.any { it.first >= t - 548 * TAG && it.second < 0 }
        val ampel = when {
            w < 0 -> Ampel.GELB
            invertiertKuerzlich -> Ampel.ROT
            else -> Ampel.GRUEN
        }
        return Zeichen(ZINSKURVE, ampel, w, reihe.filter { it.first >= t - 730 * TAG })
    }

    // Monatliche Arbeitslosenquote aus der Antwort der BLS (Monat als Monatsmitte), aelteste zuerst.
    fun blsLesen(text: String): List<Pair<Long, Double>> = runCatching {
        val w = Json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        val serie = ((w["Results"] as? JsonObject)?.get("series") as? JsonArray)?.firstOrNull() as? JsonObject ?: return emptyList()
        (serie["data"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val jahr = (o["year"] as? JsonPrimitive)?.content?.toIntOrNull() ?: return@mapNotNull null
            val monat = (o["period"] as? JsonPrimitive)?.content?.removePrefix("M")?.toIntOrNull()?.takeIf { it in 1..12 } ?: return@mapNotNull null
            val wert = (o["value"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
            BrokerExport.zeit("$jahr-${monat.toString().padStart(2, '0')}-15") to wert
        }.sortedBy { it.first }
    }.getOrDefault(emptyList())

    // Sahm-Regel: Dreimonatsschnitt der Arbeitslosenquote minus sein Tief der vorangegangenen zwoelf Monate. Ab 0,5
    // Rot, ab 0,3 Gelb. Braucht mindestens 15 Monate.
    // Nach Kalendermonaten: Fehlt ein Monat (Oktober 2025, Haushaltssperre), zaehlt der Schnitt die vorhandenen
    // zwei Monate, und das Fenster der vorangegangenen zwoelf Monate bleibt zwoelf Kalendermonate lang.
    fun sahm(quote: List<Pair<Long, Double>>): Zeichen? {
        val jeMonat = quote.associate { (t, q) -> jahrMonat(t).let { (j, m) -> j * 12 + m - 1 } to (t to q) }
        if (jeMonat.size < 15) return null
        val schnitt = jeMonat.keys.sorted().mapNotNull { k ->
            val drei = (k - 2..k).mapNotNull { jeMonat[it]?.second }
            if (drei.size < 2) null else k to (jeMonat.getValue(k).first to drei.average())
        }.toMap()
        val reihe = schnitt.keys.sorted().mapNotNull { k ->
            val vorher = (k - 12 until k).mapNotNull { schnitt[it]?.second }
            if (vorher.size < 10) null else schnitt.getValue(k).let { (t, s) -> t to s - vorher.min() }
        }
        val w = reihe.lastOrNull()?.second ?: return null
        return Zeichen(SAHM, sahmAmpel(w), w, reihe)
    }

    // Ampel der Sahm-Regel: ab 0,5 Rot, ab 0,3 Gelb
    fun sahmAmpel(w: Double): Ampel = when {
        w >= 0.5 - 1e-9 -> Ampel.ROT
        w >= 0.3 - 1e-9 -> Ampel.GELB
        else -> Ampel.GRUEN
    }

    // VIX: ab 30 Rot, ab 20 Gelb.
    fun vix(kurse: List<Pair<Long, Double>>): Zeichen? {
        val w = kurse.lastOrNull()?.second ?: return null
        return Zeichen(VIX, if (w >= 30) Ampel.ROT else if (w >= 20) Ampel.GELB else Ampel.GRUEN, w, kurse.takeLast(260))
    }

    // VIX zu VIX3M an gemeinsamen Tagen: ueber 1 Rot (kurzfristig mehr Angst als auf drei Monate), ab 0,95 Gelb.
    fun vixStruktur(vix: List<Pair<Long, Double>>, vix3m: List<Pair<Long, Double>>): Zeichen? {
        val drei = vix3m.associate { it.first / TAG to it.second }
        val reihe = vix.mapNotNull { (t, v) -> drei[t / TAG]?.takeIf { it > 0 }?.let { t to v / it } }
        val w = reihe.lastOrNull()?.second ?: return null
        return Zeichen(VIX_STRUKTUR, if (w > 1.0) Ampel.ROT else if (w >= 0.95) Ampel.GELB else Ampel.GRUEN, w, reihe.takeLast(260))
    }

    // VIX-Abstand (0.78): Schluss des VIX gegen seinen Schnitt der letzten zwoelf Handelstage in Prozent. Gelb als
    // Ruecksetzer-Zeichen, wenn er mehr als 10 % darueber liegt, der Index ueber seiner 200-Tage-Linie steht und unter
    // seinem Schnitt der letzten fuenf Handelstage schliesst; sonst Gruen. Verlauf: der Abstand je Tag.
    const val ABSTAND_TAGE = 12
    const val ABSTAND_SCHWELLE = 10.0

    fun vixAbstand(vix: List<Pair<Long, Double>>, index: List<Pair<Long, Double>>): Zeichen? {
        if (vix.size < ABSTAND_TAGE || index.size < 200) return null
        val reihe = (ABSTAND_TAGE - 1 until vix.size).mapNotNull { i ->
            val schnitt = vix.subList(i - ABSTAND_TAGE + 1, i + 1).sumOf { it.second } / ABSTAND_TAGE
            if (schnitt > 0) vix[i].first to (vix[i].second / schnitt - 1) * 100 else null
        }
        val w = reihe.lastOrNull()?.takeIf { it.first == vix.last().first }?.second ?: return null
        val letzter = index.last().second
        val lang = index.takeLast(200).sumOf { it.second } / 200
        val kurz = index.takeLast(5).sumOf { it.second } / 5
        val ruecksetzer = w > ABSTAND_SCHWELLE && letzter > lang && letzter < kurz
        return Zeichen(VIX_ABSTAND, if (ruecksetzer) Ampel.GELB else Ampel.GRUEN, w, reihe.takeLast(260))
    }

    // Abstand des Index zu seiner 200-Tage-Linie in Prozent: darunter Rot, bis 3 Prozent darueber Gelb, sonst Gruen.
    // Verlauf: der Abstand je Tag.
    fun trend(schluessel: String, kurse: List<Pair<Long, Double>>): Zeichen? {
        if (kurse.size < 200) return null
        val reihe = (199 until kurse.size).map { i ->
            val linie = kurse.subList(i - 199, i + 1).sumOf { it.second } / 200
            kurse[i].first to (kurse[i].second / linie - 1) * 100
        }
        val w = reihe.last().second
        return Zeichen(schluessel, if (w < 0) Ampel.ROT else if (w < 3) Ampel.GELB else Ampel.GRUEN, w, reihe.takeLast(260))
    }

    // AAII-Umfrage

    const val AAII = "https://www.aaii.com/sentimentsurvey/sent_results"
    const val AAII_SEITE = "https://www.aaii.com/sentimentsurvey"

    // Eine Woche der AAII-Umfrage: Anteile in Prozent.
    data class Umfrage(val zeit: Long, val bullisch: Double, val neutral: Double, val baerisch: Double)

    private val MONATE = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    // Jahr und Monat (1 bis 12) eines Zeitpunkts in UTC.
    fun jahrMonat(ms: Long): Pair<Int, Int> {
        val z = Math.floorDiv(ms, TAG) + 719_468L
        val era = Math.floorDiv(z, 146_097L)
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val y = (yoe + era * 400 + if (m <= 2) 1 else 0).toInt()
        return y to m
    }

    // Wochen der AAII-Umfrage aus der Ergebnisseite (Tabelle mit Datum ohne Jahr, Bullish, Neutral, Bearish), neueste
    // zuerst. Das Jahr ergibt sich rueckwaerts ab jetzt.
    fun aaiiLesen(html: String, jetzt: Long): List<Umfrage> {
        val zelle = Regex("""<td[^>]*class="tableTxt"[^>]*>\s*([^<]*?)\s*</td>""", RegexOption.IGNORE_CASE)
        val werte = zelle.findAllSparsam(html).map { it.groupValues[1].trim() }.toList()
        val (heuteJahr, heuteMonat) = jahrMonat(jetzt)
        var jahr = heuteJahr
        var letzterMonat = 13
        val aus = ArrayList<Umfrage>()
        var i = 0
        while (i + 3 < werte.size) {
            val m = Regex("""^([A-Za-z]{3})[a-z]*\.?\s+(\d{1,2})$""").matchEntire(werte[i])
            val b = werte[i + 1].removeSuffix("%").trim().toDoubleOrNull()
            val n = werte[i + 2].removeSuffix("%").trim().toDoubleOrNull()
            val s = werte[i + 3].removeSuffix("%").trim().toDoubleOrNull()
            if (m == null || b == null || n == null || s == null) { i++; continue }
            val monat = MONATE.indexOf(m.groupValues[1].lowercase()) + 1
            if (monat == 0) { i++; continue }
            // Die Tabelle laeuft rueckwaerts; springt der Monat nach oben, beginnt das Vorjahr
            if (monat > letzterMonat || (aus.isEmpty() && monat > heuteMonat)) jahr--
            letzterMonat = monat
            val tag = m.groupValues[2].padStart(2, '0')
            aus += Umfrage(BrokerExport.zeit("$jahr-${monat.toString().padStart(2, '0')}-$tag"), b, n, s)
            i += 4
        }
        return aus
    }
}
