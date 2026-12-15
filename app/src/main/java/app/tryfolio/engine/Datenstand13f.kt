package app.tryfolio.engine

import app.tryfolio.market.Investoren
import java.time.LocalDate

// [0.81] Pflege der Investoren-Bestaende (13F) auf dem Geraet, reine Rechnung ohne Netz: wann ein Anleger veraltet ist (Meldefrist des
// Quartals vorbei, Stand aelter), wen die App wann abfragt (gefolgte und geoeffnete sofort, die uebrigen gestaffelt, je Anleger
// hoechstens einmal je Tag) und welcher Stand gilt (der juengere; bei Gleichstand das signierte Buendel).
object Datenstand13f {

    // Meldefrist einer 13F: 45 Tage nach Quartalsende.
    const val MELDEFRIST_TAGE = 45L

    // Hoechstens zwei Abrufe je Sekunde bei der SEC.
    const val MIN_ABSTAND_MS = 500L

    // Pause zwischen zwei Anlegern im Hintergrund
    const val PAUSE_ANLEGER_MS = 2_000L

    // Je Anleger hoechstens so oft: gefolgte und geoeffnete einmal am Tag, die uebrigen alle drei Tage (wer nach der Frist nichts
    // eingereicht hat, wird nicht taeglich gefragt).
    const val ABSTAND_GEFOLGT_TAGE = 1L
    const val ABSTAND_SONST_TAGE = 3L

    // Juengster Quartalsstichtag, dessen Meldefrist vorbei ist (an dem Tag selbst zaehlt sie als vorbei, wie Runde10c.faelligeQuartale).
    fun faelligerStichtag(jetzt: Long): LocalDate {
        val heute = LocalDate.ofEpochDay(Math.floorDiv(jetzt, 86_400_000L))
        var ende = LocalDate.of(heute.year, 12, 31)
        while (ende.plusDays(MELDEFRIST_TAGE) > heute) ende = ende.minusMonths(3).let { LocalDate.of(it.year, it.monthValue, 1).plusMonths(1).minusDays(1) }
        return ende
    }

    // Ist der Stand eines Anlegers aelter als das faellige Quartal? Ohne Stand ja.
    fun veraltet(stichtag: String?, faellig: LocalDate): Boolean {
        val tag = runCatching { LocalDate.parse(stichtag!!.trim()) }.getOrNull() ?: return true
        return tag < faellig
    }

    data class Fonds(val id: String, val stichtag: String?)

    // sofort: geoeffneter Anleger und gefolgte; spaeter: die uebrigen, aeltester Stand zuerst (im Hintergrund gestaffelt)
    class Plan(val sofort: List<String>, val spaeter: List<String>) {
        val alle: List<String> get() = sofort + spaeter
    }

    // Wer jetzt abgefragt wird. geprueft: je Anleger der Tag (JJJJ-MM-TT) der letzten Abfrage. erzwingen (Knopf „Jetzt pruefen“):
    // die Wartezeit fuer nicht gefolgte Anleger entfaellt; ein Anleger wird an einem Tag trotzdem hoechstens einmal abgefragt.
    fun plan(
        fonds: List<Fonds>, gefolgt: Set<String>, geoeffnet: String?, geprueft: Map<String, String>, heute: LocalDate, faellig: LocalDate,
        erzwingen: Boolean = false,
    ): Plan {
        fun darf(f: Fonds): Boolean {
            if (f.id in app.tryfolio.market.Edgar13f.GESCHUETZT) return false
            if (!veraltet(f.stichtag, faellig)) return false
            val zuletzt = runCatching { LocalDate.parse(geprueft[f.id]!!) }.getOrNull() ?: return true
            val abstand = heute.toEpochDay() - zuletzt.toEpochDay()
            if (erzwingen) return abstand >= ABSTAND_GEFOLGT_TAGE
            return abstand >= if (f.id in gefolgt || f.id == geoeffnet) ABSTAND_GEFOLGT_TAGE else ABSTAND_SONST_TAGE
        }
        val kandidaten = fonds.filter { darf(it) }
        val vorn = kandidaten.filter { it.id == geoeffnet || it.id in gefolgt }
            .sortedWith(compareByDescending<Fonds> { it.id == geoeffnet }.thenBy { it.stichtag.orEmpty() }.thenBy { it.id })
        val rest = kandidaten.filter { it !in vorn }.sortedWith(compareBy<Fonds> { it.stichtag.orEmpty() }.thenBy { it.id })
        return Plan(vorn.map { it.id }, rest.map { it.id })
    }

    // Welcher Stand gilt: der mit dem juengeren Stichtag; bei Gleichstand das signierte Buendel. Namen, Firma, Stil und Kennungen
    // kommen immer aus dem Buendel.
    fun juengerer(buendel: Investoren.Investor, selbst: Investoren.Investor?): Investoren.Investor {
        if (selbst == null) return buendel
        val b = buendel.aktuell?.stichtag.orEmpty()
        val s = selbst.aktuell?.stichtag.orEmpty()
        return if (s > b) buendel.copy(quartale = selbst.quartale) else buendel
    }

    // Liste fuer die App: je Anleger des Buendels der juengere Stand.
    fun zusammen(buendel: List<Investoren.Investor>, selbst: Map<String, Investoren.Investor>): List<Investoren.Investor> =
        if (selbst.isEmpty()) buendel else buendel.map { juengerer(it, selbst[it.id]) }

    // Selbst geholte Staende, die das Buendel inzwischen eingeholt hat, fallen weg.
    fun bereinigen(buendel: List<Investoren.Investor>, selbst: Map<String, Investoren.Investor>): Map<String, Investoren.Investor> {
        val ids = buendel.associateBy { it.id }
        return selbst.filter { (id, s) ->
            val b = ids[id] ?: return@filter false
            s.aktuell?.stichtag.orEmpty() > b.aktuell?.stichtag.orEmpty()
        }
    }

    // Abstand zwischen Abrufen: naechster liefert, wie lange vor dem naechsten Abruf zu warten ist, und merkt ihn vor.
    class Takt(private val abstandMs: Long = MIN_ABSTAND_MS) {
        private var frei = 0L

        @Synchronized
        fun naechster(jetzt: Long): Long {
            val start = maxOf(jetzt, frei)
            frei = start + abstandMs
            return start - jetzt
        }
    }

    // Zeilen der Datei pflege13f.txt: Kopfzeile "lauf=<ms>", dann "<id>=<JJJJ-MM-TT>" je Anleger.
    data class Merk(val lauf: Long, val geprueft: Map<String, String>)

    fun merkLesen(text: String?): Merk {
        var lauf = 0L
        val je = LinkedHashMap<String, String>()
        text.orEmpty().lines().forEach { z ->
            val i = z.indexOf('=')
            if (i <= 0) return@forEach
            val k = z.substring(0, i).trim()
            val v = z.substring(i + 1).trim()
            if (k == "lauf") lauf = v.toLongOrNull() ?: 0L else if (v.length == 10) je[k] = v
        }
        return Merk(lauf, je)
    }

    fun merkText(m: Merk): String = "lauf=${m.lauf}\n" + m.geprueft.entries.joinToString("") { "${it.key}=${it.value}\n" }
}
