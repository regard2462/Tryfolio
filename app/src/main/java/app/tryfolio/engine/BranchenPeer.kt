package app.tryfolio.engine

import app.tryfolio.engine.Historie078.Art
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import kotlin.math.abs

// Branchenvergleich aus den XBRL-frames der SEC (0.87): Eine Kennzahl aller US-Firmen fuer ein Jahr, dazu die SIC-Branche der Firma.
// Daraus entstehen je Branche der Median und die Perzentile der Bewertungsvielfachen (Band neben dem eigenen Verlauf) und der Rangplatz
// der Firma bei einigen Kernkennzahlen. Alles ohne Netz pruefbar. Quelle: SEC EDGAR (US-Behoerde, gemeinfrei).
object BranchenPeer {

    // Mindestzahl Vergleichsfirmen mit gueltigem Wert, ab der Median, Band und Rang gezeigt werden.
    const val MINDEST_PEERS = 8

    // Hoechstens so viele Firmen je Branche (nach Marktwert geordnet laut Kuerzelliste der SEC). Kurse holt die App nur fuer die ersten
    // PREIS_PEERS, die uebrigen haben Rendite und Wachstum aus den frames, aber keine Vielfachen.
    const val MAX_PEERS = 1500
    const val PREIS_PEERS = 300

    // Genug Vergleichsfirmen mit Kuerzel: darunter wird die Branche auf die SIC-Gruppe (drei Stellen), dann auf die Hauptgruppe (zwei
    // Stellen) erweitert. Kleine Branchen wie 3571 (Computer, neun Firmen mit Kuerzel) haben sonst kein Band.
    const val PEER_ZIEL = 20

    // Eintraege je Seite der Branchenliste und hoechstens so viele Seiten.
    const val SEITE = 100
    const val MAX_SEITEN = 30

    // Reihenfolge fest: Speicherformat und Texte zaehlen nach der Stelle (neue nur hinten anhaengen).
    enum class Kennzahl(val art: Art?, val hoeherBesser: Boolean) {
        KGV(Art.KGV, false), KUV(Art.KUV, false), KCV(Art.KCV, false), KBV(Art.KBV, false), ROE(null, true), WACHSTUM(null, true),
    }

    // Kernkennzahlen des Rangplatzes (je Zeile ein Platz): Bewertung, Eigenkapitalrendite, Umsatzwachstum.
    val RANG_KENNZAHLEN = listOf(Kennzahl.KGV, Kennzahl.KBV, Kennzahl.ROE, Kennzahl.WACHSTUM)

    fun kennzahlFuer(art: Art): Kennzahl? = Kennzahl.entries.firstOrNull { it.art == art }

    // ------------------------------------------------------------ Median, Perzentile, Rang

    // Median der Werte; null ohne Werte. Fehlende und nicht endliche Werte zaehlen nicht.
    fun median(werte: List<Double?>, mindest: Int = 1): Double? {
        val l = werte.filterNotNull().filter { it.isFinite() }.sorted()
        if (l.size < mindest.coerceAtLeast(1)) return null
        return Historie078.perzentil(l, 0.5)
    }

    // Perzentil p (0 bis 1) der Werte, linear interpoliert; null ohne Werte.
    fun perzentil(werte: List<Double?>, p: Double): Double? {
        val l = werte.filterNotNull().filter { it.isFinite() }.sorted()
        if (l.isEmpty()) return null
        return Historie078.perzentil(l, p)
    }

    class Verteilung(val n: Int, val p25: Double, val median: Double, val p75: Double, val min: Double, val max: Double)

    // Verteilung der Werte; null, wenn weniger als mindest gueltige Werte vorliegen.
    fun verteilung(werte: List<Double?>, mindest: Int = MINDEST_PEERS): Verteilung? {
        val l = werte.filterNotNull().filter { it.isFinite() }.sorted()
        if (l.size < mindest.coerceAtLeast(1)) return null
        return Verteilung(
            l.size, Historie078.perzentil(l, 0.25), Historie078.perzentil(l, 0.5), Historie078.perzentil(l, 0.75), l.first(), l.last(),
        )
    }

    // Abstand der Aktie zum Branchenmedian in Prozent: ab dieser Grenze steht "weit darueber" oder "weit darunter" statt einer Zahl.
    const val WEIT_ABSTAND = 300.0

    enum class Lage { GLEICH, UEBER, UNTER, WEIT_UEBER, WEIT_UNTER }

    fun lage(abstand: Double): Lage = when {
        abs(abstand) < 0.5 -> Lage.GLEICH
        abstand > WEIT_ABSTAND -> Lage.WEIT_UEBER
        abstand < -WEIT_ABSTAND -> Lage.WEIT_UNTER
        abstand > 0 -> Lage.UEBER
        else -> Lage.UNTER
    }

    // Wert der Aktie fuer den Vergleich mit dem Branchenmedian: das Vielfache, das die Karte darueber zeigt (angezeigt), damit Satz und
    // Zahl dieselbe Aktie meinen; ohne gueltigen angezeigten Wert der Wert der Tabelle auf den Jahreszahlen der Branche.
    fun eigenerWert(angezeigt: Double?, tabelle: Double?): Double? = angezeigt?.takeIf { it.isFinite() && it > 0 } ?: tabelle?.takeIf { it.isFinite() && it > 0 }

    // Abstand zum Median in Prozent (100 heisst doppelt so hoch); null ohne Wert oder ohne positiven Median.
    fun abstandProzent(eigen: Double?, median: Double): Double? =
        if (eigen == null || !eigen.isFinite() || !median.isFinite() || median <= 0) null else (eigen / median - 1.0) * 100.0

    // Platz der Firma unter den Vergleichsfirmen (ohne sie selbst): 1 ist der beste Wert, von zaehlt die Firma mit. Gleiche Werte
    // teilen sich den besseren Platz.
    class Rang(val platz: Int, val von: Int) {
        // Anteil der Vergleichsfirmen, die schlechter oder gleich stehen, in Prozent
        val anteilDahinter: Double get() = if (von <= 1) 0.0 else (von - platz) * 100.0 / (von - 1)
    }

    fun rang(vergleich: List<Double?>, eigener: Double, hoeherBesser: Boolean, mindest: Int = MINDEST_PEERS): Rang? {
        if (!eigener.isFinite()) return null
        val l = vergleich.filterNotNull().filter { it.isFinite() }
        if (l.size < mindest.coerceAtLeast(1)) return null
        val besser = l.count { if (hoeherBesser) it > eigener else it < eigener }
        return Rang(besser + 1, l.size + 1)
    }

    // Gueltiger Wert einer Kennzahl: Vielfache positiv und unter der Plausibilitaetsgrenze, Renditen und Wachstum endlich und
    // nicht ueber 10.000 Prozent (winziger Nenner).
    fun gueltig(k: Kennzahl, w: Double?): Boolean {
        if (w == null || !w.isFinite()) return false
        val art = k.art
        return if (art != null) Historie078.aussagekraeftig(art, w) else abs(w) <= 10_000.0
    }

    // ------------------------------------------------------------ frames lesen

    // Ein Wert aus frames: Kennung der Firma, Zahl, Ende der Periode (Tage seit 1970).
    class FrameWert(val cik: Long, val wert: Double, val ende: Long)

    fun framesAdresse(taxonomie: String, begriff: String, einheit: String, periode: String) =
        "https://data.sec.gov/api/xbrl/frames/$taxonomie/$begriff/$einheit/$periode.json"

    // Letztes abgeschlossenes Kalenderjahr zum Tag heute; frames fasst Berichte nach Kalenderjahren zusammen (CY2025).
    fun frameJahr(heute: LocalDate): Int = heute.year - 1

    fun periodeJahr(jahr: Int) = "CY$jahr"

    fun periodeBestand(jahr: Int) = "CY${jahr}Q4I"

    // Jahre, die in Frage kommen: das letzte abgeschlossene Kalenderjahr, danach das davor. Von Januar bis Maerz haben erst wenige Firmen ihren
    // Jahresbericht eingereicht, dann traegt die Liste nur Firmen mit frueherem Geschaeftsjahr.
    fun jahrKandidaten(heute: LocalDate): List<Int> = listOf(frameJahr(heute), frameJahr(heute) - 1)

    // Reicht die Deckung eines Jahres: mindestens die Haelfte der Vergleichsfirmen (und mindestens MINDEST_PEERS) hat einen Wert.
    fun deckungGenuegt(treffer: Int, vergleichsfirmen: Int): Boolean = treffer >= MINDEST_PEERS && treffer * 2 >= vergleichsfirmen

    // Liest eine frames-Antwort; je Firma zaehlt der Eintrag mit dem juengsten Ende. Unlesbar oder leer: leere Liste.
    fun framesLesen(text: String): List<FrameWert> {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        val daten = wurzel["data"] as? JsonArray ?: return emptyList()
        val je = LinkedHashMap<Long, FrameWert>()
        for (e in daten) {
            val o = e as? JsonObject ?: continue
            val cik = (o["cik"] as? JsonPrimitive)?.content?.toLongOrNull() ?: continue
            val wert = (o["val"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            val ende = (o["end"] as? JsonPrimitive)?.content?.let { Historie078.datum(it) } ?: 0L
            val alt = je[cik]
            if (alt == null || ende > alt.ende) je[cik] = FrameWert(cik, wert, ende)
        }
        return je.values.toList()
    }

    fun karte(l: List<FrameWert>): Map<Long, Double> = l.associate { it.cik to it.wert }

    // ------------------------------------------------------------ Kuerzelliste und Branche

    private val KUERZEL_MUSTER = Regex("\"cik_str\"\\s*:\\s*(\\d+)\\s*,\\s*\"ticker\"\\s*:\\s*\"([^\"]+)\"")

    private val NEBENKUERZEL = Regex("-(P|PR|W|WS|WT|U|R|RT)[A-Z]?$")

    // Kuerzel von Vorzugsaktien, Optionsscheinen, Einheiten und Bezugsrechten (Nasdaq: fuenf Buchstaben mit W, P, U, R oder Z am Ende, NYSE: -PA, -WS):
    // ihr Kurs ist nicht der der Stammaktie und taugt nicht fuer ein Vielfaches.
    fun nebenKuerzel(t: String): Boolean {
        val k = t.trim().uppercase()
        return NEBENKUERZEL.containsMatchIn(k) || (k.length == 5 && k.all { it.isLetter() } && k.last() in "WPURZ")
    }

    // Eintraege (Kennung, Kuerzel) der Kuerzelliste der SEC in ihrer Reihenfolge (nach Marktwert). Mit nurStamm je Kennung das erste Kuerzel
    // einer Stammaktie (Firmen nur mit Nebenkuerzeln fehlen), sonst alle Eintraege fuer die Suche nach einem Kuerzel.
    fun kuerzelListe(text: String, nurStamm: Boolean = true): List<Pair<Long, String>> {
        val gesehen = HashSet<Long>()
        return KUERZEL_MUSTER.findAllSparsam(text).mapNotNull { m ->
            val cik = m.groupValues[1].toLongOrNull() ?: return@mapNotNull null
            val k = m.groupValues[2]
            when {
                !nurStamm -> cik to k
                nebenKuerzel(k) || !gesehen.add(cik) -> null
                else -> cik to k
            }
        }.toList()
    }

    fun cikZuKuerzel(liste: List<Pair<Long, String>>, symbol: String): Long? {
        val s = symbol.trim().uppercase()
        val alt = s.replace('.', '-')
        return liste.firstOrNull { it.second.uppercase() == s }?.first ?: liste.firstOrNull { it.second.uppercase() == alt }?.first
    }

    class Branche(val sic: String, val beschreibung: String)

    // SIC-Code und Name der Branche aus der Liste der Meldungen einer Firma (data.sec.gov/submissions); null ohne Code.
    fun brancheLesen(text: String): Branche? {
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val sic = (o["sic"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (sic.isEmpty() || sic == "null" || !sic.all { it.isDigit() }) return null
        val name = (o["sicDescription"] as? JsonPrimitive)?.content?.trim().orEmpty().takeIf { it != "null" }.orEmpty()
        return Branche(sic, name)
    }

    // Mitgelieferte Zuordnung Kennung zu SIC-Code der boersennotierten US-Firmen (assets/sec-sic.csv, erzeugt mit tools/sec/sic_zuordnung.py aus
    // SEC EDGAR data.sec.gov, gemeinfrei). Mit ihr entfaellt der seitenweise Abruf der Branchenliste bei der SEC. Nur eine als vollstaendig
    // gekennzeichnete Datei zaehlt, sonst fehlten Vergleichsfirmen still.
    const val SIC_DATEI = "sec-sic.csv"

    class SicZuordnung(val sic: Map<Long, String>)

    // Zeilen "kennung,sic"; Kommentarzeilen beginnen mit #. null, wenn die Datei nicht als vollstaendig gekennzeichnet oder leer ist.
    fun sicZuordnungLesen(text: String): SicZuordnung? {
        var vollstaendig = false
        val karte = HashMap<Long, String>()
        for (z in text.lineSequence()) {
            val t = z.trim()
            if (t.isEmpty()) continue
            if (t.startsWith("#")) {
                if (t.replace(" ", "").lowercase() == "#vollstaendig:ja") vollstaendig = true
                continue
            }
            val f = t.split(',')
            if (f.size != 2) continue
            val cik = f[0].trim().toLongOrNull() ?: continue
            val sic = f[1].trim()
            if (sic.length == 4 && sic.all { it.isDigit() }) karte[cik] = sic
        }
        return if (vollstaendig && karte.isNotEmpty()) SicZuordnung(karte) else null
    }

    // Kennungen der Firmen, deren SIC-Code mit dem Anfang beginnt ("3571", "357" oder "35"), nach Kennung geordnet.
    fun ciksAusZuordnung(z: SicZuordnung, anfang: String): List<Long> {
        val a = anfang.trim()
        if (a.isEmpty() || !a.all { it.isDigit() }) return emptyList()
        return z.sic.filter { it.value.startsWith(a) }.keys.sorted()
    }

    // Die vierstelligen SIC-Codes zu einem Anfang: "3571" ist er selbst, "357" sind 3570 bis 3579, "35" sind 3500 bis 3599.
    fun sicCodes(anfang: String): List<String> {
        val a = anfang.trim()
        if (a.isEmpty() || a.length > 4 || !a.all { it.isDigit() }) return emptyList()
        val rest = 4 - a.length
        if (rest == 0) return listOf(a)
        var n = 1
        repeat(rest) { n *= 10 }
        return (0 until n).map { a + it.toString().padStart(rest, '0') }
    }

    // Stufen der Erweiterung: ganzer Code, Gruppe, Hauptgruppe.
    fun sicStufen(sic: String): List<String> = listOf(4, 3, 2).filter { sic.length >= it }.map { sic.take(it) }

    // Anzeige: Anfang mit x aufgefuellt ("357x"), damit die Stufe zu sehen ist.
    fun sicAnzeige(anfang: String): String = anfang.padEnd(4, 'x')

    fun branchenListeAdresse(sic: String, start: Int) =
        "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&SIC=$sic&owner=include&count=$SEITE&start=$start&output=atom"

    private val CIK_MUSTER = Regex("<cik>\\s*(\\d+)\\s*</cik>")

    // Kennungen einer Seite der Branchenliste (Atom); bei SEITE Eintraegen folgt eventuell eine weitere Seite.
    fun branchenSeiteLesen(text: String): List<Long> = CIK_MUSTER.findAllSparsam(text).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()

    // Vergleichsfirmen: Kennungen der Branchenliste, die ein heutiges Kuerzel haben, in der Reihenfolge der Kuerzelliste, hoechstens
    // MAX_PEERS. Die Firma selbst steht immer dabei (zuerst).
    fun peerListe(branche: Collection<Long>, kuerzel: List<Pair<Long, String>>, eigene: Long): List<Pair<Long, String>> {
        val menge = branche.toHashSet()
        val eigenesKuerzel = kuerzel.firstOrNull { it.first == eigene }
        val rest = kuerzel.filter { it.first in menge && it.first != eigene }.take(MAX_PEERS)
        return listOfNotNull(eigenesKuerzel) + rest
    }

    // ------------------------------------------------------------ Tabelle der Vergleichsfirmen

    // Eine Firma: Wert je Kennzahl in der Reihenfolge der Kennzahl (null: fehlt oder unbrauchbar).
    class Zeile(val cik: Long, val werte: List<Double?>) {
        fun wert(k: Kennzahl): Double? = werte.getOrNull(k.ordinal)
    }

    class Tabelle(val sic: String, val beschreibung: String, val jahr: Int, val zeilen: List<Zeile>)

    // Eingaben je Firma (Kennung auf Wert): Reingewinn, operativer Cashflow, Eigenkapital zum Jahresende, Umsatz im Jahr und im Vorjahr; dazu
    // der Marktwert aus der Kursabfrage (Dollar, alle Aktiengattungen). Der Marktwert gegen den Reingewinn gibt das KGV: Gewinn je Aktie aus
    // frames ist nicht um spaetere Aktienteilungen bereinigt.
    class Eingabe(
        val gewinn: Map<Long, Double>, val cashflow: Map<Long, Double>, val eigenkapital: Map<Long, Double>,
        val umsatz: Map<Long, Double>, val umsatzVorjahr: Map<Long, Double>, val marktwert: Map<Long, Double>,
    )

    // Vielfache und Renditen je Firma: Marktwert durch Reingewinn (KGV), Umsatz, Cashflow und Eigenkapital. Nur positive Nenner zaehlen (ein
    // Verlust gibt kein Vielfaches).
    fun zeilen(e: Eingabe, ciks: Collection<Long>): List<Zeile> = ciks.map { c ->
        val mw = e.marktwert[c]?.takeIf { it > 0 }
        val u = e.umsatz[c]
        val uv = e.umsatzVorjahr[c]
        val cf = e.cashflow[c]
        val ek = e.eigenkapital[c]
        val gw = e.gewinn[c]
        fun teilen(z: Double?, n: Double?): Double? = if (z != null && n != null && n > 0) z / n else null
        val werte = listOf(
            teilen(mw, gw), teilen(mw, u), teilen(mw, cf), teilen(mw, ek),
            if (gw != null && ek != null && ek > 0) gw / ek * 100.0 else null,
            if (u != null && uv != null && u > 0 && uv > 0) (u / uv - 1.0) * 100.0 else null,
        ).mapIndexed { i, w -> w?.takeIf { gueltig(Kennzahl.entries[i], it) } }
        Zeile(c, werte)
    }

    // Einzeiliger Text der Tabelle fuer den Speicher: Kopf (Fassung, Branche, Jahr), dann je Firma Kennung und Werte.
    fun tabelleText(t: Tabelle): String {
        val kopf = "v1|" + t.sic + "|" + t.jahr + "|" + t.beschreibung.replace('|', ' ').replace(';', ' ').replace('\n', ' ')
        val zeilen = t.zeilen.joinToString(";") { z -> z.cik.toString() + "," + z.werte.joinToString(",") { w -> w?.let { (kotlin.math.round(it * 1e4) / 1e4).toString() }.orEmpty() } }
        return "$kopf|$zeilen"
    }

    fun tabelleLesen(text: String): Tabelle? {
        val teile = text.split('|', limit = 5)
        if (teile.size < 5 || teile[0] != "v1") return null
        val jahr = teile[2].toIntOrNull() ?: return null
        val zeilen = teile[4].split(';').mapNotNull { z ->
            if (z.isBlank()) return@mapNotNull null
            val f = z.split(',')
            if (f.size != Kennzahl.entries.size + 1) return@mapNotNull null
            Zeile(f[0].toLongOrNull() ?: return@mapNotNull null, f.drop(1).map { it.toDoubleOrNull() })
        }
        return Tabelle(teile[1], teile[3], jahr, zeilen)
    }

    // ------------------------------------------------------------ Auswertung fuer eine Firma

    // verteilungen: Branche ohne die Firma, je Kennzahl mit mindestens MINDEST_PEERS Werten; eigene: Werte der Firma auf derselben
    // Rechnung (Jahreszahlen); raenge: Platz bei den Kernkennzahlen; anzahl: Firmen der Tabelle ohne die Firma.
    class Ergebnis(
        val sic: String, val branche: String, val jahr: Int, val anzahl: Int,
        val verteilungen: Map<Kennzahl, Verteilung>, val eigene: Map<Kennzahl, Double>, val raenge: Map<Kennzahl, Rang>,
    )

    fun auswerten(t: Tabelle, eigeneCik: Long): Ergebnis? {
        val andere = t.zeilen.filter { it.cik != eigeneCik }
        val eigen = t.zeilen.firstOrNull { it.cik == eigeneCik }
        val vert = LinkedHashMap<Kennzahl, Verteilung>()
        for (k in Kennzahl.entries) verteilung(andere.map { it.wert(k) })?.let { vert[k] = it }
        if (vert.isEmpty()) return null
        val eigene = LinkedHashMap<Kennzahl, Double>()
        val raenge = LinkedHashMap<Kennzahl, Rang>()
        if (eigen != null) for (k in Kennzahl.entries) {
            val w = eigen.wert(k) ?: continue
            eigene[k] = w
            if (k in RANG_KENNZAHLEN) rang(andere.map { it.wert(k) }, w, k.hoeherBesser)?.let { raenge[k] = it }
        }
        return Ergebnis(t.sic, t.beschreibung, t.jahr, andere.size, vert, eigene, raenge)
    }
}
