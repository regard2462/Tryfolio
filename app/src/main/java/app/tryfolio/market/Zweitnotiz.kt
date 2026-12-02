package app.tryfolio.market

import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Ticks
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

// Zweitnotiz an einem deutschen Handelsplatz fuer auslaendische Aktien. Gehandelt wird von 7:30 bis 23:00 Uhr, Yahoo
// liefert Kurse aber vom Heimatplatz: Kopenhagen, Bruessel oder Paris oeffnen um 9:00 Uhr, New York um 15:30 Uhr
// (vorboerslich ab 10:00 Uhr). Die meisten dieser Aktien werden auch in Frankfurt, Muenchen oder Stuttgart gehandelt,
// dort von 8:00 bis 22:00 Uhr. Ausserhalb der Handelszeit des Heimatplatzes gilt deshalb der juengere Kurs der
// deutschen Notierung, und der Tageschart ergaenzt aus ihr die Zeit vor der Eroeffnung und nach dem Schluss.
// Waehrend der Heimatplatz handelt, zaehlt allein er (mehr Umsatz, dichtere Kurse).
object Zweitnotiz {

    // Deutsche Handelsplaetze in der Reihenfolge, in der sie genommen werden (Yahoo-Kuerzel der Boerse).
    val PLAETZE = listOf("FRA", "STU", "MUN", "BER", "DUS", "HAM", "HAN")

    // Groesste Abweichung zwischen deutscher Notierung und Heimatkurs (in EUR), damit eine Notierung als dieselbe Aktie gilt.
    const val GLEICH = 0.03

    // Hoechstens so weit darf ein deutscher Kurs vom letzten Heimatkurs abweichen, sonst gilt er als Fehlkurs.
    const val AUSREISSER = 0.15

    // Nur Aktien, die nicht ohnehin in Deutschland notieren, brauchen eine Zweitnotiz.
    fun braucht(symbol: String, type: AssetType): Boolean =
        type == AssetType.STOCK && !KursQuellen.istExtern(symbol) && !symbol.endsWith(".DE") && !symbol.endsWith(".F") &&
            !symbol.startsWith("^") && !symbol.contains('=') && !symbol.endsWith("-EUR") && !symbol.endsWith("-USD")

    // Suchbegriff aus dem Namen: wie Firmenname.bereinigt (Gattung, Notierungszusatz, Nennwert und Rechtsform
    // weg); gilt ueberall, wo die App nach einem Namen sucht.
    fun suchbegriff(name: String): String = Firmenname.bereinigt(name)

    // Suchbegriffe fuer die Suche nach der US-Notierung: der bereinigte Name und, falls er ein Komma enthaelt,
    // zusaetzlich der Teil davor (Yahoo-Kurznamen wie "Ericsson, Telefonab. L M ser. B" -> "Ericsson").
    fun usSuchbegriffe(name: String): List<String> = Firmenname.suchbegriffe(name)

    // Treffer der Yahoo-Suche: Symbol, Kuerzel der Boerse, letzter Kurs (an deutschen Plaetzen in EUR).
    data class Kandidat(val symbol: String, val boerse: String, val preis: Double, val name: String = "")

    // US-Boersen, an denen Yahoo Optionen fuehrt (fuer Hinterlegungsscheine auslaendischer Aktien). Yahoo liefert
    // die Suche teils mit den Kuerzeln NYSE, NAS, NASDAQ, AMEX, ARCA und BATS.
    val US_BOERSEN = setOf("NYQ", "NMS", "NGM", "NCM", "ASE", "PCX", "BTS", "NYSE", "NAS", "NASDAQ", "AMEX", "ARCA", "BATS")

    // Woerter, die der US-Name zusaetzlich tragen darf (Toyota Motor, Sony Group, Banco Santander, Koninklijke Philips).
    private val ZUSATZ = setOf("group", "motor", "motors", "company", "banco", "koninklijke")

    // Woerter, die nur der Heimatname traegt, etwa "Telefonaktiebolaget LM Ericsson" gegen "Ericsson".
    private val HEIM_ZUSATZ = setOf("telefonaktiebolaget", "aktiebolaget", "lm", "koninklijke", "group", "holding", "motor")

    // US-Notierung derselben Firma unter den Treffern: ein Kuerzel ohne Boersenzusatz an einer US-Boerse, dessen
    // Name die Woerter des Suchbegriffs in Folge enthaelt und sonst hoechstens Woerter aus ZUSATZ, oder umgekehrt
    // der Heimatname die Woerter des US-Namens in Folge und sonst hoechstens Woerter aus HEIM_ZUSATZ. Ein blosser
    // Namensanfang reicht nicht: „Puma Biotechnology“ ist nicht PUMA SE, „Mitsubishi UFJ Financial Group“ nicht
    // die Mitsubishi Corporation.
    fun usNotierung(begriff: String, kandidaten: List<Kandidat>): String? {
        val b = Firmenname.worte(begriff)
        if (b.isEmpty()) return null
        fun passt(name: String): Boolean {
            val n = Firmenname.worte(name)
            if (n == b) return true
            if (Firmenname.endetAufInc(name)) return false
            if (n.size > b.size) return (0..n.size - b.size).any { i ->
                n.subList(i, i + b.size) == b && (n.subList(0, i) + n.subList(i + b.size, n.size)).all { it in ZUSATZ }
            }
            // Umkehrung: der Heimatname traegt die Woerter des US-Namens und sonst nur Woerter aus HEIM_ZUSATZ;
            // ein US-Name aus blossen Einzelbuchstaben reicht nicht
            if (n.size < b.size && n.any { it.length >= 2 }) return (0..b.size - n.size).any { i ->
                b.subList(i, i + n.size) == n && (b.subList(0, i) + b.subList(i + n.size, b.size)).all { it in HEIM_ZUSATZ }
            }
            return false
        }
        return kandidaten.firstOrNull {
            it.boerse in US_BOERSEN && Regex("^[A-Z]{1,5}$").matches(it.symbol) && passt(it.name)
        }?.symbol
    }

    // US-Suche ueber alle Suchbegriffe: das Kuerzel der ersten passenden Notierung, "", wenn alle Begriffe
    // beantwortet wurden und keiner passt, null, wenn eine Suche ohne Antwort blieb (Netzfehler). Der zweite
    // Begriff wird nur gefragt, wenn der erste nichts Passendes ergab; eine leere Trefferliste fuehrt zum
    // naechsten Begriff.
    suspend fun usSuchen(name: String, suche: suspend (String) -> List<Kandidat>?): String? {
        for (begriff in usSuchbegriffe(name)) {
            val treffer = suche(begriff) ?: return null
            usNotierung(begriff, treffer)?.let { return it }
        }
        return ""
    }

    // Passende deutsche Notierung zu einem Heimatkurs heimatEur (in EUR): der erste Handelsplatz der
    // Reihenfolge PLAETZE, an dem eine Notierung hoechstens GLEICH vom Heimatkurs abweicht; gibt es dort
    // mehrere (etwa Stamm- und Vorzugsaktie), die naechstliegende. Hinterlegungsscheine mit anderem
    // Bezugsverhaeltnis fallen so heraus (Umicore in Frankfurt: 5,10 EUR gegen 21,10 EUR in Bruessel).
    fun waehleNotierung(kandidaten: List<Kandidat>, heimatEur: Double): String? {
        if (!(heimatEur > 0)) return null
        for (platz in PLAETZE) {
            val passend = kandidaten
                .filter { it.boerse == platz && it.preis > 0 && abs(it.preis / heimatEur - 1.0) <= GLEICH }
                .minByOrNull { abs(it.preis / heimatEur - 1.0) }
            if (passend != null) return passend.symbol
        }
        return null
    }

    // So lange gilt eine gemerkte Zuordnung. Frankfurt (.F) ist der Platz mit den meisten Umsaetzen und gilt 30 Tage. Jeder
    // andere Platz (oder keiner) wird nach einem Tag neu gesucht: die Zuordnung entstand an einem Tag, an dem Frankfurt
    // wegen eines veralteten letzten Kurses nicht passte, und ein Platz mit vier Umsaetzen am Tag (Hannover, Hamburg)
    // ergibt im Tageschart eine Stufe und einen Kurs von heute Morgen.
    const val BEVORZUGT = ".F"
    const val FRIST_BEVORZUGT = 30L * 86_400_000L
    const val FRIST_SONST = 86_400_000L

    fun fristFuer(zweit: String): Long = if (zweit.endsWith(BEVORZUGT)) FRIST_BEVORZUGT else FRIST_SONST

    // Eine Neusuche ohne Treffer nimmt eine gemerkte Zuordnung nicht zurueck: der schlechtere Platz bleibt besser als keiner.
    fun beibehalten(alt: String, gefunden: String): String = gefunden.ifEmpty { alt }

    // Kurs fuer die Anzeige aus Heimatkurs heimat und Kurs der Zweitnotiz zweit (beide in EUR). Handelt
    // der Heimatplatz, zaehlt er. Sonst gilt die Zweitnotiz, wenn ihr Kurs juenger ist; die Bezugsgroesse der
    // Tagesveraenderung (Vortagesschluss am Heimatplatz) bleibt.
    fun waehle(heimat: Quote, zweit: Quote?): Quote {
        if (zweit == null || heimat.isOpen) return heimat
        if (!zweit.price.isFinite() || zweit.price <= 0) return heimat
        if (zweit.marketTime <= heimat.marketTime + 60_000L) return heimat
        if (heimat.price > 0 && abs(zweit.price / heimat.price - 1.0) > AUSREISSER) return heimat
        val fx = heimat.fx
        return heimat.copy(
            price = zweit.price,
            nativePrice = if (fx > 0) zweit.price / fx else heimat.nativePrice,
            marketState = if (zweit.isOpen) "REGULAR" else heimat.marketState,
            marketTime = zweit.marketTime,
            secondaryExchange = zweit.exchange.ifBlank { zweit.symbol },
        ).mitBezugDesNeuenTags(heimat)
    }

    // [0.83] Vor der Eroeffnung ohne vorboerslichen Kurs zeigt die Anzeige die Aenderung der letzten Sitzung (Schluss gegen den Schluss
    // davor). Ersetzt ein juengerer Kurs von einem anderen Platz den Kurs, beginnt der neue Handelstag: Bezug ist der letzte regulaere
    // Schluss (Freitag), nicht der Schluss davor (Donnerstag).
    fun Quote.mitBezugDesNeuenTags(vorher: Quote): Quote =
        if (vorher.letzteSitzung && vorher.regularPrice > 0.0) copy(prevClose = vorher.regularPrice * vorher.fx, letzteSitzung = false) else this

    // Frankfurter Notierung eines Xetra-Werts: Umsatz und Tagesspanne kommen vom Hauptplatz (Xetra), denn Frankfurt handelt
    // nur einen Bruchteil (SAP: 2.500 gegen 2 Mio. Stueck am Tag). Preis, Zeit und Bezug bleiben die der Frankfurter
    // Notierung; Tageswerte, die dort fehlen, ergaenzt Xetra.
    fun mitHauptplatz(frankfurt: Quote, xetra: Quote?): Quote {
        if (xetra == null || xetra.nativeCurrency != frankfurt.nativeCurrency) return frankfurt
        return frankfurt.copy(
            volume = if (xetra.volume > 0) xetra.volume else frankfurt.volume,
            avgVolume10 = if (xetra.avgVolume10 > 0) xetra.avgVolume10 else frankfurt.avgVolume10,
            open = if (frankfurt.open > 0) frankfurt.open else xetra.open,
            dayHigh = if (frankfurt.dayHigh > 0) frankfurt.dayHigh else xetra.dayHigh,
            dayLow = if (frankfurt.dayLow > 0) frankfurt.dayLow else xetra.dayLow,
        )
    }

    // So viel juenger muss ein Kurs einer gleichen Notierung sein, damit er den eigenen ersetzt (fuenf Minuten).
    const val VERZUG = 5 * 60_000L

    // Deutsche Plaetze, deren Kurse Yahoo verzoegert liefert (Xetra und Regionalboersen).
    fun verzoegert(symbol: String): Boolean =
        listOf(".DE", ".F", ".SG", ".MU", ".BE", ".DU", ".HM", ".HA").any { symbol.endsWith(it) }

    // Juengster Kurs aus gleichen Notierungen derselben Aktie. Yahoo liefert Xetra und die deutschen Regionalboersen
    // 15 bis 30 Minuten verzoegert, Kopenhagen oder New York dagegen in Echtzeit. Ein anderer Kurs gilt nur, wenn er
    // mindestens VERZUG juenger ist und hoechstens AUSREISSER abweicht; die Bezugsgroesse der Tagesveraenderung
    // (Vortagesschluss dieser Notierung) bleibt.
    fun frischer(eigen: Quote, andere: List<Quote>): Quote {
        val bester = andere.filter {
            it.price.isFinite() && it.price > 0 && it.marketTime > eigen.marketTime + VERZUG &&
                (eigen.price <= 0 || abs(it.price / eigen.price - 1.0) <= AUSREISSER)
        }.maxByOrNull { it.marketTime } ?: return eigen
        val fx = eigen.fx
        return eigen.copy(
            price = bester.price,
            nativePrice = if (fx > 0) bester.price / fx else eigen.nativePrice,
            marketState = if (bester.isOpen) "REGULAR" else eigen.marketState,
            marketTime = bester.marketTime,
            secondaryExchange = bester.exchange.ifBlank { bester.symbol },
        ).mitBezugDesNeuenTags(eigen)
    }

    // Tageskurse von Heimatplatz heimat und Zweitnotiz zweit (beide in EUR) zusammenfuehren. Die
    // Zweitnotiz fuellt die Zeit vor dem ersten und nach dem letzten Heimatkurs desselben Handelstags.
    // Liegt der Handelstag der Zweitnotiz nach dem des Heimatplatzes (morgens vor dessen Eroeffnung, Yahoo
    // liefert dann noch den Vortag), zeigt der Tageschart allein die Zweitnotiz.
    fun mische(heimat: Series, zweit: Series, zone: ZoneId): Series {
        val h = heimat.candles
        val z = zweit.candles
        if (z.isEmpty()) return heimat
        if (h.isEmpty()) return zweit
        fun tag(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        val tagHeimat = tag(h.first().t)
        val tagZweit = tag(z.last().t)
        // Morgens vor der Eroeffnung des Heimatplatzes der heutige deutsche Verlauf, sobald er eine Linie ergibt.
        // Ein einzelner Umsatz (etwa um 8:05 Uhr) ersetzt den Vortag nicht, sonst gaebe es keinen Verlauf.
        if (tagZweit.isAfter(tagHeimat)) return if (z.size >= 2) zweit else heimat
        if (tagZweit.isBefore(tagHeimat)) return heimat
        // [30.11.] Dasselbe Niveau: Liegen beide Reihen zeitgleich (Kurse hoechstens fuenf Minuten auseinander) im Mittel mehr als NIVEAU
        // auseinander, ist es keine gleiche Notierung oder ein falscher Umrechnungskurs; dann zeigt der Tag nur die Heimatreihe, statt
        // zwei Niveaus abwechselnd zu zeichnen.
        val (verhaeltnis, paare) = niveau(h, z)
        if (paare >= 3 && abs(verhaeltnis - 1.0) > NIVEAU) return heimat
        // Dichtere Reihe fuehrt: Kurse im Abstand von zwei Minuten und daneben ein Platz mit wenigen Umsaetzen am Tag ergaeben Dichte und
        // Plateaus im Wechsel (Novo Nordisk, 30.11.2026: Frankfurt als Hauptreihe, Kopenhagen fuellte nur die erste Luecke und das Ende).
        return if (dichter(z, h)) fuelle(zweit, heimat, zone, heimat, zweit) else fuelle(heimat, zweit, zone, heimat, zweit)
    }

    // Abstand zweier Kurse in der Mitte der Reihe (Long.MAX_VALUE bei weniger als drei Kursen).
    private fun mittlererAbstand(k: List<Candle>): Long {
        if (k.size < 3) return Long.MAX_VALUE
        val a = (1 until k.size).map { k[it].t - k[it - 1].t }.sorted()
        return a[a.size / 2]
    }

    // Die Reihe z ist deutlich dichter als h: mindestens zehn Kurse, nicht weniger als h und im mittleren Abstand hoechstens die Haelfte.
    fun dichter(z: List<Candle>, h: List<Candle>): Boolean =
        z.size >= 10 && z.size >= h.size && mittlererAbstand(z) <= mittlererAbstand(h) / 2

    // Hoechste mittlere Abweichung zweier zeitgleicher Reihen (1 %), damit sie als dasselbe Niveau gelten. Gemessen (Novo Nordisk, 30.11.2026):
    // Kopenhagen in Euro gegen Frankfurt 0,10 %, New York in Euro gegen Frankfurt 0,02 %.
    const val NIVEAU = 0.01

    // Abweichung am Rand einer Luecke (Kurs der Fuellreihe gegen den Nachbarn der Hauptreihe), wenn es keine zeitgleichen Kurse gibt: dort
    // darf sich der Kurs auch bewegt haben.
    const val NIVEAU_RAND = 0.03

    // Abweichung der Vorkurse (Zeit vor dem ersten Kurs der fuehrenden Reihe) zu deren erstem Kurs: hoechstens 1 %.
    const val NIVEAU_VORKURS = 0.01

    // Mittleres Verhaeltnis z/h ueber alle Kurse von z, zu denen h einen Kurs im Abstand von hoechstens fuenf Minuten hat, und deren Zahl.
    fun niveau(h: List<Candle>, z: List<Candle>): Pair<Double, Int> {
        if (h.isEmpty() || z.isEmpty()) return 1.0 to 0
        val verhaeltnisse = ArrayList<Double>()
        for (c in z) {
            var lo = 0
            var hi = h.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (h[m].t < c.t) lo = m + 1 else hi = m }
            val nah = listOfNotNull(h.getOrNull(lo - 1), h.getOrNull(lo)).minByOrNull { abs(it.t - c.t) } ?: continue
            if (abs(nah.t - c.t) <= NIVEAU_NAH_MS && nah.close > 0 && c.close > 0) verhaeltnisse += c.close / nah.close
        }
        return (if (verhaeltnisse.isEmpty()) 1.0 else mittel(verhaeltnisse)) to verhaeltnisse.size
    }

    private const val NIVEAU_NAH_MS = 5 * 60_000L

    // Fuellt die Luecken der fuehrenden Reihe lead mit den Kursen der Reihe fuell: Zeit vor dem ersten und nach dem letzten Kurs von lead
    // und Handelsluecken mittendrin (Ticks.grenze). Ein Fuellkurs, dessen Niveau am Rand der Luecke mehr als NIVEAU_RAND vom Nachbarn
    // abweicht, bleibt weg. Beide Handelsfenster (heimat und zweit) rahmen die Achse.
    private fun fuelle(lead: Series, fuell: Series, zone: ZoneId, heimat: Series, zweit: Series): Series {
        val h = lead.candles
        val z = fuell.candles
        fun tag(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        fun nah(a: Double, b: Double) = a > 0 && b > 0 && abs(a / b - 1.0) <= NIVEAU_RAND
        val erster = h.first().t
        val letzter = h.last().t
        val tagLead = tag(erster)
        var davor = z.filter { it.t < erster - RAND_MS && tag(it.t) == tagLead }
        // [01.12.] Vorkurse nur bis 1 % vom ersten Kurs der fuehrenden Reihe: sonst beginnt der Chart mit einem Sockel und springt beim Start
        // der Heimatboerse senkrecht (Novo Nordisk: Frankfurt 36,8 gegen Kopenhagen 37,69). Dann beginnt der Tag mit der fuehrenden Reihe.
        if (davor.isNotEmpty() && abs(davor.last().close / h.first().close - 1.0) > NIVEAU_VORKURS) davor = emptyList()
        var danach = z.filter { it.t > letzter + RAND_MS }
        if (danach.isNotEmpty() && !nah(danach.first().close, h.last().close)) danach = emptyList()
        // Handelsluecken mitten in der Heimatreihe (Nachboerse des Heimatplatzes: Schluss um 18:02, naechster Umsatz um 20:58 Uhr UTC, dazwischen
        // handeln die deutschen Plaetze weiter) fuellen die deutschen Kurse; waehrend der Heimatplatz dicht handelt, zaehlt er allein.
        // Ohne das zog die Linie eine Gerade ueber drei Stunden (Badger Meter, 28.11.2026).
        val innen = ArrayList<Candle>()
        val luecke = Ticks.grenze(h.map { it.t })
        for (i in 1 until h.size) {
            val a = h[i - 1].t
            val b = h[i].t
            if (b - a > luecke) {
                val stueck = z.filter { it.t > a + RAND_MS && it.t < b - RAND_MS }
                if (stueck.isNotEmpty() && nah(stueck.first().close, h[i - 1].close) && nah(stueck.last().close, h[i].close)) innen += stueck
            }
        }
        if (davor.isEmpty() && danach.isEmpty() && innen.isEmpty()) return lead
        val kerzen: List<Candle> = davor + (if (innen.isEmpty()) h else (h + innen).sortedBy { it.t }) + danach
        // Handelsfenster: nur solche, die zu ihren Kursen passen (nachts meldet Yahoo fuer den Heimatplatz oft
        // schon den naechsten Tag); die Kurse selbst liegen immer im Fenster. Passt keines: gleichmaessig verteilt.
        val fenster = listOf(heimat, zweit).filter { it.fensterPasst }
        if (fenster.isEmpty()) return Series(kerzen)
        val start = minOf(fenster.minOf { it.dayStart }, kerzen.first().t)
        val ende = maxOf(fenster.maxOf { it.dayEnd }, kerzen.last().t)
        return Series(kerzen, start, ende)
    }

    // Endungen der deutschen Handelsplaetze bei Yahoo: Xetra, Stuttgart, Frankfurt, Muenchen, Duesseldorf, Hamburg,
    // Hannover, Berlin. Das Kuerzel davor ist an allen Plaetzen dasselbe.
    private val ENDUNGEN = listOf(".DE", ".SG", ".F", ".MU", ".DU", ".HM", ".HA", ".BE")

    // Dieselbe Aktie an den anderen deutschen Handelsplaetzen (0.77). An einem einzelnen Platz gibt es morgens oft nur
    // zwei, drei Umsaetze; zusammen ergeben die Plaetze einen dichten Verlauf aus echten Kursen.
    fun schwestern(symbol: String): List<String> {
        val endung = ENDUNGEN.firstOrNull { symbol.endsWith(it) } ?: return emptyList()
        val stamm = symbol.removeSuffix(endung)
        if (stamm.isEmpty()) return emptyList()
        return ENDUNGEN.filter { it != endung }.map { stamm + it }
    }

    // Weicht der mittlere Kurs eines Platzes weiter vom Hauptplatz ab, ist es nicht dieselbe Aktie.
    const val PLATZ_GLEICH = 0.02

    // Einzelne Kurse eines Platzes, die gegen beide Nachbarn der vereinten Reihe um mehr als 0,5 % ausscheren und sofort zurueckkehren, sind
    // Geld-Brief-Sprung zwischen Plaetzen (Frankfurt 156,2 zwischen Stuttgart 154,9), kein Kurs: sie ergaben Zacken im Tageschart.
    const val PLATZ_SPITZE = 0.005

    // ... und nur, wenn Vorgaenger und Nachfolger hoechstens 20 Minuten auseinanderliegen.
    const val PLATZ_SPITZE_ABSTAND = 20 * 60_000L

    private fun mittel(werte: List<Double>): Double {
        val s = werte.sorted()
        return if (s.isEmpty()) Double.NaN else if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    // [01.12.] Ein Kurs eines Platzes, der mehr als 1 % neben dem mittleren Kurs der anderen Plaetze im selben Zeitfenster (zehn Minuten
    // davor und danach, mindestens drei Kurse) liegt, faellt weg. Vor der Eroeffnung des Heimatplatzes handeln die deutschen Plaetze mit
    // einzelnen Umsaetzen: ein Platz meldet noch den Schlusskurs von gestern (Muenchen 37,42 gegen Frankfurt 36,80), ein anderer einen
    // Fehlkurs (Stuttgart 36,28). Der Mittelwert je Zeitschritt in vereine machte daraus die ersten Kurse des Tages weit neben dem Verlauf
    // (Novo Nordisk, 01.12.2026). Verglichen wird mit allen Kursen der anderen Plaetze, auch mit solchen, die selbst wegfallen.
    const val PLATZ_ABWEICHUNG = 0.01
    const val PLATZ_FENSTER_MS = 10 * 60_000L
    const val PLATZ_MIN_VERGLEICH = 3

    fun ohnePlatzAusreisser(plaetze: List<List<Candle>>): List<List<Candle>> {
        if (plaetze.size < 2) return plaetze
        return plaetze.mapIndexed { i, kurse ->
            val behalten = kurse.filter { c ->
                val vergleich = ArrayList<Double>()
                for ((j, andere) in plaetze.withIndex()) {
                    if (j == i) continue
                    for (x in andere) if (abs(x.t - c.t) <= PLATZ_FENSTER_MS) vergleich += x.close
                }
                vergleich.size < PLATZ_MIN_VERGLEICH || abs(c.close / mittel(vergleich) - 1.0) <= PLATZ_ABWEICHUNG
            }
            if (behalten.size == kurse.size) kurse else behalten
        }
    }

    // Ab diesem Abstand im Verlauf des Hauptplatzes fuellt ein anderer Platz die Luecke (30 Minuten).
    const val PLATZ_LUECKE_MS = 30 * 60_000L

    // Kurse mehrerer Handelsplaetze derselben Aktie zu einer Reihe. [01.12.] Nicht mehr gemittelt: je Zeitraum zaehlt genau ein Platz, sonst
    // entstehen Spruenge durch wechselnde Plaetze mit verschiedenem Niveau. Hauptplatz der Reihe ist haupt (die Zweitnotiz, bevorzugt Frankfurt),
    // solange er mindestens 60 % der Kurse des dichtesten Platzes hat, sonst der Platz mit den meisten Kursen. Andere Plaetze fuellen nur
    // Luecken des Hauptplatzes (vor dem ersten Kurs, nach dem letzten, ueber PLATZ_LUECKE_MS), je Luecke der Platz mit den meisten Kursen darin und
    // nur, wenn sein Niveau am Rand der Luecke bis auf PLATZ_ABWEICHUNG zum Nachbarn passt. Ein Platz, dessen mittlerer Kurs um mehr als
    // PLATZ_GLEICH von haupt abweicht, bleibt weg (ohne Kurse am Hauptplatz gilt der Platz mit den meisten Kursen als Bezug).
    fun vereine(haupt: List<Candle>, weitere: List<List<Candle>>): List<Candle> {
        fun gut(l: List<Candle>) = l.filter { it.close.isFinite() && it.close > 0 }
        val h = gut(haupt)
        val w = weitere.map { gut(it) }.filter { it.isNotEmpty() }
        if (w.isEmpty()) return h
        val bezug = mittel((if (h.isNotEmpty()) h else w.maxByOrNull { it.size }!!).map { it.close })
        val passend = w.filter { abs(mittel(it.map { c -> c.close }) / bezug - 1.0) <= PLATZ_GLEICH }
        if (passend.isEmpty()) return h
        val alle = ohnePlatzAusreisser(listOf(h) + passend).map { l -> l.sortedBy { it.t } }
        val meiste = alle.maxOf { it.size }
        if (meiste == 0) return emptyList()
        val primaer = alle[0].takeIf { it.isNotEmpty() && it.size * 10 >= meiste * 6 } ?: alle.maxByOrNull { it.size }!!
        val rest = alle.filter { it !== primaer && it.isNotEmpty() }
        if (rest.isEmpty()) return primaer
        val luecken = ArrayList<Pair<Long, Long>>()
        luecken += Long.MIN_VALUE to primaer.first().t
        for (i in 1 until primaer.size) if (primaer[i].t - primaer[i - 1].t > PLATZ_LUECKE_MS) luecken += primaer[i - 1].t to primaer[i].t
        luecken += primaer.last().t to Long.MAX_VALUE
        val dazu = ArrayList<Candle>()
        for ((von, bis) in luecken) {
            val stueck = rest.map { l -> l.filter { it.t > von && it.t < bis } }.maxByOrNull { it.size } ?: continue
            if (stueck.isEmpty()) continue
            val davor = primaer.lastOrNull { it.t <= von }
            val danach = primaer.firstOrNull { it.t >= bis }
            fun passt(a: Double, b: Candle?) = b == null || abs(a / b.close - 1.0) <= PLATZ_ABWEICHUNG
            if (passt(stueck.first().close, davor) && passt(stueck.last().close, danach)) dazu += stueck
        }
        return (primaer + dazu).sortedBy { it.t }.distinctBy { it.t }
    }

    // Abstand zu den Heimatkursen, ab dem ein Kurs der Zweitnotiz als eigene Zeit gilt (eine Minute).
    private const val RAND_MS = 60_000L
}
