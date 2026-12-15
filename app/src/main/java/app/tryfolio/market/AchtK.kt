package app.tryfolio.market

import app.tryfolio.data.Candle
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import app.tryfolio.engine.findAllSparsam

// Warnzeichen und Uebernahmen aus den Meldungen eines Emittenten bei der SEC [0.77]: Die Liste data.sec.gov/submissions
// nennt je 8-K die Items (4.01 Pruefer, 4.02 Korrektur, 5.02 Fuehrung, 3.01 Notierung, 1.03 Insolvenz, 2.06
// Abschreibung, 2.04 vorzeitig faellige Schuld, 1.01 Vereinbarung, 2.01 Vollzug). Dazu kommen die Formulare zu
// Fusionen und Angeboten (425, DEFM14A, SC TO-T, SC 14D9). Hier steht nur Lesen und Erkennen als reine Funktionen;
// der Abruf steht in AchtKAbruf.
object AchtK {
    const val MONATE = 24
    const val VORLAUF_TAGE = 60

    // Arten der Warnzeichen mit dem Item der 8-K; schwer: Korrektur, Delisting und Insolvenz.
    // [0.88] Dazu (neu) weitere Items (1.05 Cybervorfall, 2.05 Umbau, 5.03 Satzung, 3.02 Privatplatzierung) und Formulare der
    // Liste ohne eigenen Abruf (formen): verspaetete Berichte (NT), Abmeldung und Delisting (Form 15 und 25), Shelf (S-3),
    // Angebot (424B5), Mitarbeiteraktien (S-8). REVERSE_SPLIT entsteht aus einer Satzungsmeldung (5.03), deren Text eine
    // Aktienzusammenlegung nennt. schwer ist hier nur der Grundwert; schwer(w) berücksichtigt auch einen fehlenden Bericht.
    enum class Art(val item: String, val schwer: Boolean, val formen: Set<String> = emptySet(), val neu: Boolean = false) {
        PRUEFER("4.01", false), KORREKTUR("4.02", true), FUEHRUNG("5.02", false), DELISTING("3.01", true),
        INSOLVENZ("1.03", true), ABSCHREIBUNG("2.06", false), VERBINDLICHKEIT("2.04", false),
        CYBER("1.05", false, neu = true), RESTRUKTURIERUNG("2.05", false, neu = true), SATZUNG("5.03", false, neu = true),
        PRIVATPLATZIERUNG("3.02", false, neu = true), REVERSE_SPLIT("", false, neu = true),
        VERSPAETET("", false, setOf("NT 10-K", "NT 10-Q", "NT 20-F"), true),
        ABMELDUNG("", true, setOf("15", "15-12B", "15-12G", "15-15D", "15F-12B", "15F-12G", "15F-15D", "25", "25-NSE"), true),
        SHELF("", false, setOf("S-3", "S-3ASR", "F-3", "F-3ASR"), true),
        AKTIENANGEBOT("", false, setOf("424B5"), true), MITARBEITERAKTIEN("", false, setOf("S-8"), true),
        // [0.88 Welle 1] Kuendigung eines wesentlichen Vertrags (1.02) und neue Finanzverbindlichkeit (2.03)
        KUENDIGUNG("1.02", false, neu = true), NEUE_SCHULD("2.03", false, neu = true),
        // [0912] Deckblatt eines 10-K mit gesetztem Haken "Fehlerkorrektur" (dei:DocumentFinStmtErrorCorrectionFlag); ernst mit dem
        // zweiten Haken (Neufassung mit Rueckforderungsanalyse). Entsteht nur aus gelesenen Berichten (berichtKorrekturen).
        BERICHT_KORREKTUR("", false, neu = true),
    }

    // CEO oder CFO im Abgang; KEINE: gelesen, aber weder CEO noch CFO betroffen; UNBEKANNT: Dokument nicht lesbar
    // oder Rolle nicht sicher zu bestimmen.
    enum class Rolle { KEINE, CEO, CFO, CEO_CFO, UNBEKANNT }

    data class Meldung(val accession: String, val form: String, val eingang: String, val items: Set<String>, val datei: String)

    // Einordnung eines Items 3.01 (Notierung).
    enum class Unterart { ANGEDROHT, REGEL, BESCHLOSSEN, WECHSEL, ENTWARNUNG }

    // Grund einer Notierungsmeldung.
    enum class Grund { BERICHT, KURS, EIGENKAPITAL, AUSSCHUSS, VERSAMMLUNG }

    // Was in der Meldung steht: Abgang (5.02), Pruefer (4.01).
    enum class Ereignis { RUECKTRITT, ENTLASSUNG, ABGANG, PRUEFER_RUECKTRITT, PRUEFER_ENTLASSUNG, PRUEFER_NEU }

    // Aus dem Text der Meldung gelesene Angaben, je nach Art nur ein Teil davon. berichte: "10-K;2024", "10-Q;09/2024".
    // frist: ISO-Datum oder "180d". wirksam: ISO-Datum.
    @Serializable
    data class Detail(
        val unterart: Unterart? = null,
        val grund: Grund? = null,
        val berichte: List<String> = emptyList(),
        val frist: String = "",
        val person: String = "",
        val ereignis: Ereignis? = null,
        val sofort: Boolean = false,
        val wirksam: String = "",
        val nachfolge: Boolean? = null,
        val pruefer: String = "",
        val neuerPruefer: String = "",
        val streit: Boolean = false,
        val maengel: Boolean = false,
        val jahrVon: Int = 0,
        val jahrBis: Int = 0,
        val kapitel: Int = 0,
        val betrag: Double = 0.0,
        // [0.88] form: Formular (Formulare der Liste) oder Item; anzahl: Meldungen in zwoelf Monaten (zusammengefasste Zeilen);
        // nachgereicht und ernst: NT-Meldung, Bericht kam binnen 35 Tagen / fehlt nach 35 Tagen; routine: zaehlt nicht mit;
        // reverse und umkehr: Satzungsmeldung nennt eine Aktienzusammenlegung (1 zu umkehr, 0 ohne genannte Zahl)
        val form: String = "",
        val anzahl: Int = 0,
        val nachgereicht: Boolean = false,
        val ernst: Boolean = false,
        val routine: Boolean = false,
        val reverse: Boolean = false,
        val umkehr: Int = 0,
    )

    data class Warnzeichen(val art: Art, val tag: String, val rolle: Rolle, val accession: String, val datei: String, val detail: Detail? = null)

    enum class VorgangsArt { ANGEKUENDIGT, ANGEBOT, ABGESCHLOSSEN }

    // gruppe: laufende Nummer des Vorgangs (Ankuendigung, Angebot und Vollzug eines Geschaefts haben dieselbe).
    data class Vorgang(
        val art: VorgangsArt, val tag: String, val gegenseite: String?, val preis: Double?,
        val accession: String, val datei: String, val gruppe: Int,
    )

    // Gelesene Angaben eines Dokuments zu einer Vereinbarung oder einem Vollzug.
    @Serializable
    data class DealDoc(val vereinbarung: Boolean, val abschluss: Boolean, val gegenseite: String?, val preis: Double?)

    private val json = Json { ignoreUnknownKeys = true }

    // ------------------------------------------------------------ Liste der Meldungen

    fun submissionsAdresse(cik: String) = SecFormen.submissionsAdresse(cik)

    fun name(text: String): String? = runCatching { json.parseToJsonElement(text).jsonObject["name"]?.jsonPrimitive?.contentOrNull }.getOrNull()

    // Alle Meldungen der Liste „recent“ mit Formular, Items, Eingangstag und Hauptdokument.
    fun meldungen(text: String): List<Meldung> = runCatching {
        val r = json.parseToJsonElement(text).jsonObject["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return emptyList()
        fun spalte(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = spalte("form"); val nummern = spalte("accessionNumber"); val tage = spalte("filingDate")
        val items = spalte("items"); val dateien = spalte("primaryDocument")
        formen.indices.mapNotNull { i ->
            val nr = nummern.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Meldung(
                nr, formen[i], tage.getOrNull(i).orEmpty(),
                items.getOrNull(i).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                dateien.getOrNull(i).orEmpty().substringAfterLast('/'),
            )
        }
    }.getOrDefault(emptyList())

    fun grenze(heute: LocalDate): String = heute.minusMonths(MONATE.toLong()).toString()

    // ------------------------------------------------------------ Warnzeichen

    // Arten, die eine 8-K meldet. Beim Vollzug einer Uebernahme (2.01 mit Kontrollwechsel oder Notierungsende) sind
    // Delisting-Hinweis und Abgang der Fuehrung die Folge des Geschaefts und kein Warnzeichen.
    fun arten(m: Meldung): List<Art> {
        if (m.form != "8-K") return emptyList()
        val vollzug = "2.01" in m.items && ("5.01" in m.items || "3.01" in m.items)
        return Art.entries.filter { it.item in m.items }.filter { !(vollzug && (it == Art.DELISTING || it == Art.FUEHRUNG || it == Art.KUENDIGUNG)) }
    }

    // 8-K mit Item 5.02 der letzten 24 Monate, deren Dokument noch nicht gelesen ist, neueste zuerst.
    fun fuehrungsKandidaten(liste: List<Meldung>, heute: LocalDate, schon: Set<String>, hoechstens: Int): List<Meldung> {
        val ab = grenze(heute)
        return liste.filter { it.eingang >= ab && Art.FUEHRUNG in arten(it) && it.accession !in schon }
            .sortedByDescending { it.eingang }.take(hoechstens)
    }

    // Warnzeichen der letzten 24 Monate, neueste zuerst. 5.02 zaehlt nur mit gelesener Rolle (CEO oder CFO) oder, wenn
    // das Dokument nicht lesbar war (UNBEKANNT), als Wechsel in der Fuehrung ohne Rolle; ungelesene und nicht
    // betroffene Meldungen fehlen.
    fun warnzeichen(liste: List<Meldung>, heute: LocalDate, rollen: Map<String, Rolle>, details: Map<String, Detail> = emptyMap()): List<Warnzeichen> {
        val ab = grenze(heute)
        val alle = liste.filter { it.eingang >= ab }.sortedByDescending { it.eingang }.flatMap { m ->
            arten(m).mapNotNull { art ->
                if (art != Art.FUEHRUNG) {
                    // [0.88 Welle 1] Kuendigung zusammen mit einer neuen Vereinbarung (1.01) in derselben Meldung ist ein Ersatz: Routine
                    val d = details[detailKey(m.accession, art)] ?: if (art == Art.KUENDIGUNG && "1.01" in m.items) Detail(form = "1.02", routine = true) else null
                    // [0.88] Eine Satzungsmeldung, die eine Aktienzusammenlegung nennt, ist ein eigenes Warnzeichen
                    return@mapNotNull Warnzeichen(if (art == Art.SATZUNG && d?.reverse == true) Art.REVERSE_SPLIT else art, m.eingang, Rolle.KEINE, m.accession, m.datei, d)
                }
                val r = rollen[m.accession] ?: return@mapNotNull null
                if (r == Rolle.KEINE) null else Warnzeichen(art, m.eingang, r, m.accession, m.datei, details[detailKey(m.accession, art)])
            }
        }
        return (ohneFolgemeldungen(zusammengefasst(alle, heute, grosseFirma(liste, heute))) + formWarnzeichen(liste, heute) + berichtKorrekturen(liste, heute, details)).sortedByDescending { it.tag }
    }

    // [0.88] Item 3.02 (Privatplatzierung) steht bei kleinen Firmen oft dutzendfach: eine Zeile mit der juengsten Meldung der
    // letzten zwoelf Monate und der Zahl der Meldungen.
    // [0.88 Welle 1] Item 2.03 (neue Finanzverbindlichkeit) wird ebenso zusammengefasst; bei grossen Firmen (Shelf S-3ASR) ist es Routine.
    private fun zusammengefasst(alle: List<Warnzeichen>, heute: LocalDate, grosse: Boolean = false): List<Warnzeichen> {
        val ab12 = heute.minusMonths(12).toString()
        val privat = alle.filter { it.art == Art.PRIVATPLATZIERUNG && it.tag >= ab12 }
        val rest = alle.filter { it.art != Art.PRIVATPLATZIERUNG && it.art != Art.NEUE_SCHULD }
        val schuld = alle.filter { it.art == Art.NEUE_SCHULD && it.tag >= ab12 }
        val schuldZeile = schuld.firstOrNull()?.copy(detail = Detail(form = "2.03", anzahl = schuld.size, routine = grosse))
        if (privat.isEmpty()) return (rest + listOfNotNull(schuldZeile)).sortedByDescending { it.tag }
        return (rest + listOfNotNull(schuldZeile) + privat.first().copy(detail = Detail(form = "3.02", anzahl = privat.size))).sortedByDescending { it.tag }
    }

    // ------------------------------------------------------------ [0.88] Formulare der Liste

    // [0912] Jahresberichte (10-K und Aenderungen) der letzten 24 Monate, deren Deckblatt noch nicht gelesen ist, neueste zuerst.
    fun berichtKandidaten(liste: List<Meldung>, heute: LocalDate, schon: Set<String>, hoechstens: Int): List<Meldung> {
        val ab = grenze(heute)
        return liste.filter { it.eingang >= ab && it.form.uppercase() in app.tryfolio.engine.BerichtKorrektur.FORMEN && detailKey(it.accession, Art.BERICHT_KORREKTUR) !in schon }
            .sortedByDescending { it.eingang }.take(hoechstens)
    }

    // [0912] Warnzeichen aus gelesenen Deckblaettern: nur Berichte mit gesetztem Haken (ein gelesener Bericht ohne Haken steht als routine).
    // Eine Neufassung laesst den Haken oft auf mehreren Berichten (10-K und 10-K/A) stehen: eine Zeile mit dem juengsten Bericht und der
    // Zahl der Berichte, ernst, wenn einer die Rueckforderungsanalyse traegt.
    fun berichtKorrekturen(liste: List<Meldung>, heute: LocalDate, details: Map<String, Detail>): List<Warnzeichen> {
        val ab = grenze(heute)
        val treffer = liste.filter { it.eingang >= ab && it.form.uppercase() in app.tryfolio.engine.BerichtKorrektur.FORMEN }.mapNotNull { m ->
            details[detailKey(m.accession, Art.BERICHT_KORREKTUR)]?.takeIf { !it.routine }?.let { m to it }
        }.sortedByDescending { it.first.eingang }
        val neu = treffer.firstOrNull() ?: return emptyList()
        val m = neu.first
        // Hat die Firma die Neufassung schon mit einer 8-K Item 4.02 angekuendigt (binnen 150 Tagen davor), steht der Bericht als Zeile da, zaehlt aber nicht doppelt
        val tagBericht = runCatching { LocalDate.parse(m.eingang).toEpochDay() }.getOrNull()
        val angekuendigt = tagBericht != null && liste.any { x ->
            x.form == "8-K" && "4.02" in x.items && runCatching { tagBericht - LocalDate.parse(x.eingang).toEpochDay() }.getOrNull()?.let { it in 0L..150L } == true
        }
        val d = neu.second.copy(anzahl = treffer.size, ernst = treffer.any { it.second.ernst }, routine = angekuendigt)
        return listOf(Warnzeichen(Art.BERICHT_KORREKTUR, m.eingang, Rolle.KEINE, m.accession, m.datei, d))
    }

    // Arten, deren Dokument gelesen wird; die Formulare der Liste brauchen keinen Abruf
    val LESBAR: Set<Art> = setOf(Art.DELISTING, Art.PRUEFER, Art.KORREKTUR, Art.INSOLVENZ, Art.ABSCHREIBUNG, Art.SATZUNG)

    private val NT_ZIEL = mapOf("NT 10-K" to "10-K", "NT 10-Q" to "10-Q", "NT 20-F" to "20-F")
    private val PERIODISCH = setOf("10-K", "10-Q", "20-F", "40-F", "10-KT")
    private val SHELF_FORMEN = Art.SHELF.formen

    private fun tagPlus(iso: String, tage: Long): String? = runCatching { LocalDate.parse(iso).plusDays(tage).toString() }.getOrNull()

    private fun tageZwischen(von: String, bis: LocalDate): Long? = runCatching { bis.toEpochDay() - LocalDate.parse(von).toEpochDay() }.getOrNull()

    // Uebernahme um den Tag d: Fusions- oder Angebotsformular binnen eines Jahres davor und 30 Tagen danach, oder ein Vollzug (8-K 2.01 mit
    // Kontrollwechsel oder Notierungsende) binnen 60 Tagen. Dann ist das Ende der Notierung die Folge des Geschaefts.
    private fun uebernahmeUm(liste: List<Meldung>, d: LocalDate): Boolean = liste.any { m ->
        val t = runCatching { LocalDate.parse(m.eingang) }.getOrNull() ?: return@any false
        val diff = d.toEpochDay() - t.toEpochDay()
        val form = m.form.uppercase()
        ((mergerForm(form) || angebotsForm(form) || form.startsWith("SC14D9C")) && diff in -30L..365L) ||
            (form == "8-K" && "2.01" in m.items && ("5.01" in m.items || "3.01" in m.items) && kotlin.math.abs(diff) <= 60L)
    }

    // Warnzeichen allein aus den Formularen der Liste (kein Abruf eines Dokuments): verspaetete Berichte (NT), Abmeldung und Delisting
    // (Form 15 und 25, nur belegt und ohne Uebernahme), Shelf (S-3), Angebote (424B5) und Mitarbeiteraktien (S-8) der letzten zwoelf Monate.
    // Bericht: kam der passende Bericht binnen 35 Tagen, gilt er als nachgereicht; fehlt er nach 35 Tagen, ist die Meldung ernst.
    // Form 15 zaehlt nur, wenn die Firma danach nicht weiter berichtet. Form 25 und 25-NSE (auch fuer einzelne Anleihen) zaehlen nur mit einer
    // Notierungsmeldung (8-K Item 3.01) binnen 45 Tagen oder einer Form 15 binnen 120 Tagen danach. Mehrere Meldungen binnen 45 Tagen sind ein Fall.
    // 424B5 dient auch Anleihen: bei einer Firma, deren juengster Shelf ein S-3ASR ist (grosse Firma), zaehlen bis zu zwei Angebote nicht mit.
    fun formWarnzeichen(liste: List<Meldung>, heute: LocalDate): List<Warnzeichen> {
        val ab = grenze(heute)
        val ab12 = heute.minusMonths(12).toString()
        val bis = heute.toString()
        val im = liste.filter { it.eingang in ab..bis }.sortedByDescending { it.eingang }
        val aus = ArrayList<Warnzeichen>()
        fun w(art: Art, m: Meldung, d: Detail) = Warnzeichen(art, m.eingang, Rolle.KEINE, m.accession, m.datei, d)
        // Verspaetete Berichte
        for (m in im) {
            val f = m.form.uppercase()
            val ziel = NT_ZIEL[f] ?: continue
            val frist = tagPlus(m.eingang, 35) ?: continue
            val nach = liste.any { it.form.uppercase() == ziel && it.eingang > m.eingang && it.eingang <= frist }
            val alt = (tageZwischen(m.eingang, heute) ?: 0L) > 35L
            aus += w(Art.VERSPAETET, m, Detail(form = f, nachgereicht = nach, ernst = !nach && alt))
        }
        // Abmeldung und Delisting
        var letzte: LocalDate? = null
        for (m in im.filter { it.form.uppercase() in Art.ABMELDUNG.formen }.sortedBy { it.eingang }) {
            val d = runCatching { LocalDate.parse(m.eingang) }.getOrNull() ?: continue
            if (letzte != null && d.toEpochDay() - letzte.toEpochDay() <= 45L) continue
            if (uebernahmeUm(liste, d)) continue
            val f = m.form.uppercase()
            val belegt = if (f.startsWith("15")) {
                val grenze30 = tagPlus(m.eingang, 30) ?: continue
                liste.none { it.form.uppercase() in PERIODISCH && it.eingang > grenze30 }
            } else {
                val grenze120 = tagPlus(m.eingang, 120) ?: continue
                liste.any { x ->
                    val t = runCatching { LocalDate.parse(x.eingang) }.getOrNull() ?: return@any false
                    val diff = t.toEpochDay() - d.toEpochDay()
                    (x.form == "8-K" && "3.01" in x.items && kotlin.math.abs(diff) <= 45L) ||
                        (x.form.uppercase().startsWith("15") && x.eingang >= m.eingang && x.eingang <= grenze120)
                }
            }
            if (!belegt) continue
            letzte = d
            aus += w(Art.ABMELDUNG, m, Detail(form = f))
        }
        // Shelf: ein S-3 zaehlt, ein S-3ASR (grosse Firma, automatisch wirksam) ist Routine
        val shelfs = im.filter { it.form.uppercase() in SHELF_FORMEN }
        val shelf = shelfs.firstOrNull { !it.form.uppercase().endsWith("ASR") }
        if (shelf != null) aus += w(Art.SHELF, shelf, Detail(form = shelf.form.uppercase(), anzahl = shelfs.size))
        else shelfs.firstOrNull()?.let { aus += w(Art.SHELF, it, Detail(form = it.form.uppercase(), anzahl = shelfs.size, routine = true)) }
        // Angebote (424B5) und Mitarbeiteraktien (S-8) der letzten zwoelf Monate
        val angebote = im.filter { it.eingang >= ab12 && it.form.uppercase() == "424B5" }
        if (angebote.isNotEmpty()) {
            val grosse = liste.filter { it.form.uppercase() in SHELF_FORMEN }.maxByOrNull { it.eingang }?.form?.uppercase()?.endsWith("ASR") == true
            aus += w(Art.AKTIENANGEBOT, angebote.first(), Detail(form = "424B5", anzahl = angebote.size, routine = grosse && angebote.size <= 2))
        }
        val s8 = im.filter { it.eingang >= ab12 && it.form.uppercase() == "S-8" }
        if (s8.isNotEmpty()) aus += w(Art.MITARBEITERAKTIEN, s8.first(), Detail(form = "S-8", anzahl = s8.size, routine = true))
        return aus
    }

    // Zahl der Meldungen zu neuen Wertpapieren (Shelf, 424B5, Item 3.02) der letzten zwoelf Monate, ohne Routine: fuer die Waage
    fun kapitalMeldungen(liste: List<Warnzeichen>, heute: LocalDate): Int {
        val ab12 = heute.minusMonths(12).toString()
        return liste.filter { it.art in KAPITAL && zaehlt(it) && it.tag >= ab12 }
            .sumOf { if (it.art == Art.SHELF) 1 else maxOf(it.detail?.anzahl ?: 1, 1) }
    }

    private val KAPITAL = setOf(Art.SHELF, Art.AKTIENANGEBOT, Art.PRIVATPLATZIERUNG)

    // [0.88 Welle 1] Grosse Firma: ein automatisch wirksamer Shelf (S-3ASR, F-3ASR) in den letzten drei Jahren
    internal fun grosseFirma(liste: List<Meldung>, heute: LocalDate): Boolean {
        val ab = heute.minusYears(3).toString()
        return liste.any { it.eingang >= ab && it.form.uppercase().let { f -> f == "S-3ASR" || f == "F-3ASR" } }
    }

    // [0.88 Welle 1] Ereigniszeilen aus den Formularen der Liste (ohne Abruf eines Dokuments): Anmeldung nach Form 10 (10-12B, 10-12G,
    // meist Abspaltung) und Registrierung von Aktien fuer eine Fusion oder ein Umtauschangebot (S-4, F-4). Das Formular nennt die
    // Firma, die es einreicht: Form 10 die neue Firma, S-4 und F-4 den Kaeufer. Aenderungen (/A) und Folgeeinreichungen binnen 150 Tagen
    // gelten als ein Ereignis (Tag der ersten Einreichung, Zahl der Einreichungen); Nachtraege zum automatischen Zusammenfuehren (MEF) zaehlen nicht.
    enum class EreignisArt { ABSPALTUNG, FUSIONSANMELDUNG }

    data class FormEreignis(val art: EreignisArt, val tag: String, val form: String, val anzahl: Int, val accession: String, val datei: String)

    private fun ereignisArt(form: String): EreignisArt? {
        val f = form.uppercase().removeSuffix("/A")
        return when {
            f == "10-12B" || f == "10-12G" -> EreignisArt.ABSPALTUNG
            f == "S-4" || f == "F-4" -> EreignisArt.FUSIONSANMELDUNG
            else -> null
        }
    }

    fun formEreignisse(liste: List<Meldung>, heute: LocalDate): List<FormEreignis> {
        val ab = grenze(heute)
        val bis = heute.toString()
        val aus = ArrayList<FormEreignis>()
        for (art in EreignisArt.entries) {
            val m = liste.filter { it.eingang in ab..bis && ereignisArt(it.form) == art }.sortedBy { it.eingang }
            var gruppe = ArrayList<Meldung>()
            var letzter: LocalDate? = null
            fun abschliessen() {
                if (gruppe.isEmpty()) return
                val erste = gruppe.first()
                aus += FormEreignis(art, erste.eingang, erste.form.uppercase().removeSuffix("/A"), gruppe.size, erste.accession, erste.datei)
                gruppe = ArrayList()
            }
            for (x in m) {
                val d = runCatching { LocalDate.parse(x.eingang) }.getOrNull() ?: continue
                if (letzter != null && d.toEpochDay() - letzter.toEpochDay() > 150L) abschliessen()
                gruppe.add(x)
                letzter = d
            }
            abschliessen()
        }
        return aus.sortedByDescending { it.tag }
    }

    // Schriftwechsel mit der SEC (CORRESP: Antwort der Firma, UPLOAD: Brief der SEC, 24 Monate) und Aufrufe an Aktionaere
    // (PX14A6G, zwoelf Monate) aus derselben Liste; keine Warnzeichen, nur Angaben fuer die Verfahrenszeile und die Aktionaersseite.
    data class Zusatz(val corresp: Int = 0, val upload: Int = 0, val brief: Meldung? = null, val px: Int = 0, val pxLetzte: Meldung? = null) {
        val briefe: Int get() = corresp + upload
    }

    fun zusatz(liste: List<Meldung>, heute: LocalDate): Zusatz {
        val ab = grenze(heute)
        val ab12 = heute.minusMonths(12).toString()
        val bis = heute.toString()
        val briefe = liste.filter { it.eingang in ab..bis && it.form.uppercase().let { f -> f == "CORRESP" || f == "UPLOAD" } }
        val px = liste.filter { it.eingang in ab12..bis && it.form.uppercase() == "PX14A6G" }
        return Zusatz(
            briefe.count { it.form.uppercase() == "CORRESP" }, briefe.count { it.form.uppercase() == "UPLOAD" },
            briefe.maxByOrNull { it.eingang }, px.size, px.maxByOrNull { it.eingang },
        )
    }

    // Ein Abgang, mehrere Meldungen (Ankuendigung, spaeter Nachfolge): gleiche Rolle und gleicher Tag der Wirkung
    // zaehlen einmal. Es bleibt die erste Meldung, Name und Nachfolge kommen aus den spaeteren dazu.
    internal fun ohneFolgemeldungen(liste: List<Warnzeichen>): List<Warnzeichen> {
        fun schluessel(w: Warnzeichen): String? =
            w.detail?.wirksam?.takeIf { w.art == Art.FUEHRUNG && it.isNotEmpty() }?.let { w.rolle.name + "|" + it }
        val gruppen = liste.filter { schluessel(it) != null }.groupBy { schluessel(it)!! }.filterValues { it.size > 1 }
        if (gruppen.isEmpty()) return liste
        return liste.mapNotNull { w ->
            val g = gruppen[schluessel(w)] ?: return@mapNotNull w
            val erste = g.minBy { it.tag }
            if (w !== erste) return@mapNotNull null
            val d = w.detail!!
            w.copy(detail = d.copy(
                person = d.person.ifEmpty { g.firstNotNullOfOrNull { it.detail?.person?.takeIf { p -> p.isNotEmpty() } }.orEmpty() },
                nachfolge = if (g.any { it.detail?.nachfolge == true }) true else d.nachfolge,
            ))
        }
    }

    fun detailKey(accession: String, art: Art): String = accession + "|" + art.name

    // Einordnung eines Warnzeichens fuer das Zaehlen im Kopf, die Waage und das Widget: Boersenwechsel und Entwarnung
    // zu Item 3.01 sind keine Warnzeichen. Ungelesene Meldungen zaehlen wie gemeldet.
    // [0.88] Routine zaehlt nicht mit: Satzungsaenderung ohne Zusammenlegung, S-8, S-3ASR, wenige 424B5 grosser Firmen.
    fun zaehlt(w: Warnzeichen): Boolean =
        !(w.art == Art.DELISTING && (w.detail?.unterart == Unterart.WECHSEL || w.detail?.unterart == Unterart.ENTWARNUNG)) &&
            w.art != Art.SATZUNG && w.art != Art.MITARBEITERAKTIEN && w.detail?.routine != true

    // Schwer: Korrektur, Delisting-Hinweis, Insolvenz, Abmeldung (Form 15 und 25) und ein verspaeteter Bericht, der nach 35 Tagen fehlt
    fun schwer(w: Warnzeichen): Boolean = w.art.schwer || w.detail?.ernst == true

    fun anzahl(liste: List<Warnzeichen>): Int = liste.count { zaehlt(it) }

    // Schwere Warnzeichen (Korrektur, Delisting-Hinweis, Insolvenz) ohne Boersenwechsel und Entwarnung.
    fun schwereAnzahl(liste: List<Warnzeichen>): Int = liste.count { schwer(it) && zaehlt(it) }

    // ------------------------------------------------------------ Text einer Meldung

    private val QUOTES = Regex("[\u201C\u201D\u201E\u00AB\u00BB\uFFFD]")
    private val APOSTROPH = Regex("[\u2018\u2019]")

    // Sichtbarer Text eines 8-K-Dokuments in einer Zeile: ohne die versteckten XBRL-Angaben, Entitaeten aufgeloest,
    // typografische Anfuehrungszeichen als gerade.
    fun klartext(html: String): String {
        val ohne = html.replace(Regex("(?is)<ix:header>.*?</ix:header>"), " ")
        return InsiderQuellen.htmlZeilen(ohne).joinToString(" ")
            .replace(QUOTES, "\"").replace(APOSTROPH, "'").replace(Char(0xA0), ' ').replace(Regex("\\s+"), " ").trim()
    }

    // Text eines Items bis zum naechsten Item oder zur Unterschrift. Die Ueberschrift steht vor einem Grossbuchstaben
    // ("Item 5.02 Departure of ..."), Verweise im Text sind klein weiter ("Item 5.02 of this Current Report"); ohne
    // Ueberschrift gilt der ganze Text.
    fun abschnitt(text: String, item: String): String {
        val kopf = Regex("(?i)\\bItem\\s+" + Regex.escape(item) + "\\.?(?:\\([a-z]\\))?\\s+(\\S)")
        val start = kopf.findAllSparsam(text).firstOrNull { it.groupValues[1][0].isUpperCase() }?.range?.first ?: return text
        val rest = text.substring(start + 5)
        val ende = Regex("(?i)\\bItem\\s+\\d\\.\\d\\d\\.?(?:\\([a-z]\\))?\\s+(\\S)|\\bSIGNATURES?\\b").findAllSparsam(rest)
            .firstOrNull { it.groupValues[1].isEmpty() || it.groupValues[1][0].isUpperCase() }?.range?.first ?: rest.length
        return text.substring(start, start + 5 + ende)
    }

    // Titel des Items 5.02 (in Varianten): enthaelt „Departure“ und gehoert nicht zum Inhalt.
    internal val TITEL_502 = Regex("(?i)item\\s+5\\.02\\.?\\s+departure of directors or certain officers;.*?compensatory arrangements of certain officers\\.?")

    // ------------------------------------------------------------ Fuehrung: CEO oder CFO

    internal val CEO = Regex("(?i)chief executive officer|chief executive|\\bceo\\b|principal executive officer")
    internal val CFO = Regex("(?i)chief financial officer|chief financial|\\bcfo\\b|principal financial officer")

    // Abgang: zurueckgetreten, abgetreten, in den Ruhestand, entlassen, ausgeschieden. Die Hauptwoerter stehen ohne
    // „termination“ als Hauptwort, damit Abfindungsklauseln nicht zaehlen.
    internal val ABGANG = Regex(
        "(?i)\\b(resign(s|ed|ing|ation)?|step(s|ped|ping)? down|retire(s|d|ment)?|depart(s|ed|ure)?|" +
            "(will|to|has|have|had) (leave|left)|terminated (his|her|\\w+'s) employment|employment (was|has been|had been) terminated|" +
            "(was|were|been|is|are) (terminated|removed|dismissed|fired|ousted|replaced)|ceas(e|ed|es|ing) (to serve|to be|serving)|" +
            "no longer (serve|serving|be|employed)|separat(ed|ion) from the company)\\b",
    )
    internal val RENTE = Regex("(?i)retirement (plan|savings|benefit|account|age)s?")

    // Formel zur Amtsdauer bei einer Berufung ("until his or her earlier death, resignation, retirement,
    // disqualification or removal"): nennt Abgangswoerter, meldet aber keinen Abgang.
    private val AMTSDAUER = Regex(
        "(?i)\\buntil\\s+(?:(?:his|her|their|his or her|such \\w+'s)\\s+)?(?:(?:earlier|prior)\\s+)?" +
            "(?:death|resignation|retirement|disqualification|removal|incapacity)" +
            "(?:\\s*,?\\s*(?:or\\s+)?(?:death|resignation|retirement|disqualification|removal|incapacity))*",
    )

    // Text des Items 5.02 ohne die Ueberschrift und ohne Formeln zur Amtsdauer.
    internal fun text502(klartext: String): String = abschnitt(klartext, "5.02").replace(TITEL_502, " ").replace(AMTSDAUER, " ")

    // Ruecktritt nur vom Sitz im Board ("resigned as a Class II director", "resigned from the Board"): kein Abgang aus
    // dem Amt, auch wenn der Satz die Person als CEO oder CFO vorstellt.
    private val NUR_BOARD = Regex(
        "(?i)^\\W*(?:(?:from\\s+)?(?:his|her|their)\\s+(?:position|role|seat)\\s+)?" +
            "(?:as\\s+(?:an?\\s+)?(?:Class\\s+[IV]+\\s+)?(?:director|member of the Board)|from\\s+the\\s+Board)\\b",
    )

    internal fun nurBoard(satz: String): Boolean {
        val m = ABGANG.findAll(satz).firstOrNull { RENTE.find(satz, it.range.first)?.range?.first != it.range.first } ?: return false
        val nach = satz.substring(m.range.last + 1)
        return NUR_BOARD.containsMatchIn(nach) && !CEO.containsMatchIn(nach) && !CFO.containsMatchIn(nach)
    }

    // Klauseln, die einen Abgang nur als Bedingung nennen (Abfindung, Vergütung bei Beendigung).
    internal val BEDINGUNG = Regex(
        "(?i)\\b(in the event (of|that)|if (he|she|the|his|her|such|a|any)\\b|should (he|she)\\b|in case of|" +
            "upon (his|her|a|any|the)( \\w+){0,2} (termination|resignation|retirement|departure|death)|following (a|any) (change|termination))",
    )

    private val ABKUERZUNGEN = listOf("Mr.", "Mrs.", "Ms.", "Dr.", "Inc.", "Corp.", "Co.", "Ltd.", "U.S.", "No.", "Jr.", "Sr.", "St.", "Messrs.", "M.D.", "Ph.D.", "L.L.C.", "L.P.")

    fun saetze(text: String, beiSemikolon: Boolean = true): List<String> {
        var s = text
        ABKUERZUNGEN.forEach { a -> s = s.replace(a, a.replace('.', '\u0001')) }
        val aus = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < s.length) {
            val c = s[i]
            // Ein einzelner Grossbuchstabe vor dem Punkt ist ein Namenskuerzel ("David L. Calhoun"), kein Satzende
            val kuerzel = c == '.' && i >= 1 && s[i - 1].isUpperCase() && (i == 1 || s[i - 2] == ' ')
            if ((c == '.' || (c == ';' && beiSemikolon)) && !kuerzel && (i + 1 == s.length || s[i + 1] == ' ')) {
                aus += s.substring(start, i + 1).replace('\u0001', '.').trim()
                start = i + 1
            }
            i++
        }
        if (start < s.length) aus += s.substring(start).replace('\u0001', '.').trim()
        return aus.filter { it.isNotEmpty() }
    }

    // Nach der Rolle steht oft die Einheit: "Chief Executive Officer of Boeing Defense, Space & Security" oder
    // "Chief Executive Officer, Boeing Commercial Airplanes" meint den Chef einer Sparte. Die Rolle gilt fuer die Firma,
    // wenn keine Einheit folgt oder die Einheit die Firma selbst ist ("of the Company", Name des Emittenten).
    private val ROLLE_FOLGE = Regex("^\\s*(?:of|at|,)\\s+(?!effective\\b|as of\\b|and\\b|who\\b|but\\b|which\\b|\\d)(?:the\\s+)?([A-Z][^,.;]{1,70})")
    private val FIRMA_WORTE = setOf("company", "corporation", "registrant", "issuer")
    private val NAMENSFUELL = setOf("the", "company", "corporation", "inc", "corp", "co", "ltd", "plc")

    private fun kern(name: String): List<String> = Firmenname.worte(name).filter { it !in NAMENSFUELL }

    internal fun rolleGiltFuerFirma(satz: String, muster: Regex, emittent: String): Boolean {
        val eigen = kern(emittent)
        return muster.findAll(satz).any { m ->
            val x = ROLLE_FOLGE.find(satz.substring(m.range.last + 1))?.groupValues?.get(1)?.trim() ?: return@any true
            x.lowercase() in FIRMA_WORTE || (eigen.isNotEmpty() && kern(x) == eigen)
        }
    }

    // Aemter, die ein Abgangssatz nennt, ohne dass sie enden: "bleibt Finanzchef" und ein Doppel-Chefposten auf Zeit
    // (Co-CEO). Das Ende eines Interims-Doppelpostens ist kein Abgang des CEO, die Person bleibt in ihrem Amt (Intel, 2025).
    private val BLEIBT_AMT = Regex(
        "(?i)\\b(?:continu\\w*|remain\\w*)\\b(?:\\s+to\\s+(?:serve|be|hold|act))?(?:\\s+as)?(?:\\s+(?:the|our|its|executive|senior|vice|president|and|evp|evp,))*\\s*" +
            "(?:chief executive officer|chief financial officer|ceo|cfo|principal (?:executive|financial) officer)",
    )
    private val DOPPELSPITZE = Regex("(?i)(?:\\b(?:interim|acting)\\s+)?co-?\\s*(?:chief executive officers?|ceos?)")

    // Satz ohne die Aemter, die nicht enden; der Abgang selbst bleibt stehen.
    internal fun ohneBleibendeAemter(satz: String): String = satz.replace(BLEIBT_AMT, " ").replace(DOPPELSPITZE, " ")

    // Antritt: ein Satz ueber eine Ernennung nennt die Rolle des Neuen, nicht eines Abgangs.
    internal val ANTRITT = Regex("(?i)\\b(appoint\\w*|elect\\w*|named|succe\\w+|replac\\w+|join\\w*|promot\\w*)\\b")

    // Rolle aus dem Text des Items 5.02: Ein Satz mit Abgang und CEO oder CFO der Firma nennt die Rolle sicher; die Chefs
    // von Sparten zaehlen nicht. Steht die Rolle nur in einem Nachbarsatz des Abgangs, ist es
    // nicht sicher (UNBEKANNT). Ohne Abgang oder ohne Rolle im Item ist weder CEO noch CFO betroffen.
    fun rolleLesen(html: String, emittent: String = ""): Rolle {
        val t = klartext(html)
        if (t.isBlank()) return Rolle.UNBEKANNT
        val s = text502(t)
        val liste = saetze(s).map { ohneBleibendeAemter(it) }
        var ceo = false
        var cfo = false
        var rolleImSatz = false
        var unsicher = false
        liste.forEachIndexed { i, satz ->
            val abgang = ABGANG.containsMatchIn(satz.replace(RENTE, " ")) && !BEDINGUNG.containsMatchIn(satz) && !nurBoard(satz)
            if (!abgang) return@forEachIndexed
            if (CEO.containsMatchIn(satz) || CFO.containsMatchIn(satz)) rolleImSatz = true
            if (rolleGiltFuerFirma(satz, CEO, emittent)) ceo = true
            if (rolleGiltFuerFirma(satz, CFO, emittent)) cfo = true
            // Die Rolle steht im Nachbarsatz (etwa "Mr. Smith has served as CFO since 2019"), nicht in einer Ernennung
            if (listOf(i - 1, i + 1).mapNotNull { liste.getOrNull(it) }.any { (CEO.containsMatchIn(it) || CFO.containsMatchIn(it)) && !ANTRITT.containsMatchIn(it) }) unsicher = true
        }
        return when {
            ceo && cfo -> Rolle.CEO_CFO
            ceo -> Rolle.CEO
            cfo -> Rolle.CFO
            unsicher && !rolleImSatz -> Rolle.UNBEKANNT
            else -> Rolle.KEINE
        }
    }

    // ------------------------------------------------------------ Uebernahmen

    private val MERGER_FORMEN = setOf("425", "DEFM14A", "DEFM14C")

    private fun angebotsForm(form: String): Boolean {
        val f = form.uppercase()
        if (f.endsWith("/A")) return false
        return f.startsWith("SC TO-T") || f.startsWith("SCHEDULE TO-T") || f == "SC 14D9" || f == "SCHEDULE 14D-9"
    }

    private fun mergerForm(form: String): Boolean = form.uppercase() in MERGER_FORMEN

    // 8-K, deren Dokument gelesen werden soll: Vollzug (2.01) zuerst, dann Vereinbarungen (1.01) nahe an Fusionsformularen,
    // dann 1.01 ohne Kredit-Items (2.03, 3.02). 1.01 mit 2.03 allein ist meist ein Kreditvertrag und bleibt ungelesen.
    fun dealKandidaten(liste: List<Meldung>, heute: LocalDate, schon: Set<String>, hoechstens: Int): List<Meldung> {
        val ab = grenze(heute)
        val formTage = liste.filter { it.eingang >= ab && (mergerForm(it.form) || angebotsForm(it.form) || it.form.uppercase().startsWith("SC14D9C")) }
            .mapNotNull { runCatching { LocalDate.parse(it.eingang) }.getOrNull() }
        fun nahe(tag: String): Boolean {
            val d = runCatching { LocalDate.parse(tag) }.getOrNull() ?: return false
            return formTage.any { kotlin.math.abs(it.toEpochDay() - d.toEpochDay()) <= 10 }
        }
        fun rang(m: Meldung): Int = when {
            "2.01" in m.items -> 0
            "1.01" in m.items && nahe(m.eingang) -> 1
            "1.01" in m.items && "2.03" !in m.items && "3.02" !in m.items -> 2
            else -> -1
        }
        return liste.filter { it.form == "8-K" && it.eingang >= ab && it.accession !in schon && rang(it) >= 0 }
            .sortedWith(compareBy<Meldung> { rang(it) }.thenByDescending { it.eingang }).take(hoechstens)
    }

    // Vereinbarung: der Text nennt einen Fusions-, Kauf- oder Angebotsvertrag. Kreditvertraege reden von „acquisitions“
    // nur als erlaubtem Zweck und haben diese Begriffe nicht.
    private val VEREINBARUNG = Regex(
        "(?i)agreement and plan of merger|merger agreement|plan of merger|agreement and plan of reorganization|business combination agreement|" +
            "\\b(stock|share|equity|asset|membership interest|unit)s? purchase agreement|transaction agreement|tender offer|offer to purchase|" +
            "to be acquired by|will merge with|merge with and into|\\bmerger sub\\b",
    )

    private val KERN = Regex(
        "(?i)\\b(merger|acquisition|acquire[sd]?|tender offer|the offer|offer consideration|business combination|transaction agreement|purchase agreement|purchaser)\\b",
    )

    // Preis je Aktie: nur ein einziger Dollarbetrag mit „per share“ oder „in cash“ nach Wendungen wie „right to receive“
    // oder „in exchange for“. Bei mehreren Betraegen oder bedingten Zusatzrechten (CVR) steht kein Preis.
    private val PREIS = Regex(
        "(?i)(?:right to receive|in exchange for|for|price of|consideration of|receive|payable)\\s+\\$\\s?(\\d{1,4}(?:,\\d{3})*(?:\\.\\d{1,4})?)\\s*(?:per\\s+(?:common\\s+|ordinary\\s+)?(?:share|ads)\\b|in cash)",
    )

    fun preisLesen(abschnitt: String): Double? {
        if (Regex("(?i)contingent value right|\\bCVRs?\\b").containsMatchIn(abschnitt)) return null
        val betraege = PREIS.findAllSparsam(abschnitt).mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }.filter { it > 0 }.toSet()
        return betraege.singleOrNull()
    }

    // Partei mit Beschreibung und Kurzname in Klammern: „Hewlett Packard Enterprise Company, a Delaware corporation
    // („HPE“ or „Parent“)“. Die Beschreibung darf eine Klammer enthalten („( Aktieselskab )“).
    private val PARTEI = Regex(
        "([A-Z][\\w&.'\\-/]*(?: (?:[A-Z0-9&][\\w&.'\\-/]*|of|and|de|van|von|the|for))*(?:,\\s+(?:Inc|LLC|L\\.L\\.C|Ltd|Corp|Co|LP|L\\.P|LLP)\\.?)?),\\s+(?:a|an)\\s+" +
            "((?:[^()]|\\([^()]{0,40}\\)){3,220}?)" +
            "\\(\\s*(?:the\\s+)?\"\\s*([A-Za-z][A-Za-z ]{1,30}?)\\s*\"\\s*(?:or\\s+(?:the\\s+)?\"\\s*([A-Za-z][A-Za-z ]{1,30}?)\\s*\"\\s*)?\\)",
    )
    private val HAUPT_ROLLEN = setOf("parent", "buyer", "acquirer", "acquiror", "acquiring company", "seller", "target")

    // Gegenseite des Geschaefts: die Partei mit der Rolle Parent, Buyer, Acquirer, Seller oder Target, die nicht der
    // Emittent selbst ist. Nur wenn es genau eine solche gibt; sonst null.
    fun gegenseiteLesen(abschnitt: String, emittent: String): String? {
        val eigen = Firmenname.worte(emittent)
        val namen = PARTEI.findAllSparsam(abschnitt).mapNotNull { m ->
            val roh = m.groupValues[1].trim().trimEnd(',', '.', ' ').let { if (it.endsWith(" Inc") || it.endsWith(" Corp") || it.endsWith(" Co")) "$it." else it }
            val rollen = listOf(m.groupValues[3], m.groupValues[4]).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            if (rollen.none { it in HAUPT_ROLLEN }) return@mapNotNull null
            if (roh.length < 3 || roh.length > 60 || roh.first().isLowerCase() || roh.startsWith("The ")) return@mapNotNull null
            val w = Firmenname.worte(roh)
            if (w.isEmpty() || (eigen.isNotEmpty() && (w == eigen || (w.size >= 2 && eigen.take(w.size) == w) || (eigen.size >= 2 && w.take(eigen.size) == eigen)))) return@mapNotNull null
            roh
        }.toSet()
        return namen.singleOrNull()
    }

    private val KOPFZEILE_201 = Regex("(?i)item\\s+2\\.01\\s+completion of acquisition or disposition of assets\\.?")

    // Angaben eines 8-K-Dokuments. item: 1.01 (Vereinbarung) oder 2.01 (Vollzug). Beim Vollzug zaehlt jeder Text mit
    // Begriffen eines Kaufs oder einer Fusion; die Kopfzeile des Items nennt „Acquisition“ immer und wird entfernt.
    fun dealLesen(html: String, item: String, emittent: String): DealDoc {
        val t = klartext(html)
        val s = abschnitt(t, item)
        val ohneKopf = s.replace(KOPFZEILE_201, " ")
        val vereinbarung = item == "1.01" && VEREINBARUNG.containsMatchIn(s)
        val abschluss = item == "2.01" && (KERN.containsMatchIn(ohneKopf) || VEREINBARUNG.containsMatchIn(ohneKopf))
        if (!vereinbarung && !abschluss) return DealDoc(false, false, null, null)
        return DealDoc(vereinbarung, abschluss, gegenseiteLesen(s, emittent), preisLesen(s))
    }

    // Vorgaenge der letzten 24 Monate, neueste zuerst. docs enthaelt die gelesenen 8-K (Accession zu Angaben). Formulare
    // und Meldungen eines Geschaefts liegen hoechstens 150 Tage auseinander und bilden einen Vorgang mit gemeinsamer
    // Gegenseite und gemeinsamem Preis, je Art hoechstens einmal (die erste).
    fun vorgaenge(liste: List<Meldung>, docs: Map<String, DealDoc>, heute: LocalDate): List<Vorgang> {
        val ab = grenze(heute)
        class Roh(val art: VorgangsArt, val ausDoc: Boolean, val m: Meldung, val doc: DealDoc?)
        val roh = ArrayList<Roh>()
        for (m in liste) {
            if (m.eingang < ab) continue
            when {
                m.form == "8-K" -> {
                    val d = docs[m.accession] ?: continue
                    if ("2.01" in m.items && d.abschluss) roh += Roh(VorgangsArt.ABGESCHLOSSEN, true, m, d)
                    else if ("1.01" in m.items && d.vereinbarung) roh += Roh(VorgangsArt.ANGEKUENDIGT, true, m, d)
                }
                mergerForm(m.form) -> roh += Roh(VorgangsArt.ANGEKUENDIGT, false, m, null)
                angebotsForm(m.form) -> roh += Roh(VorgangsArt.ANGEBOT, false, m, null)
            }
        }
        val sortiert = roh.sortedBy { it.m.eingang }
        val gruppen = ArrayList<MutableList<Roh>>()
        var letzter: LocalDate? = null
        for (r in sortiert) {
            val d = runCatching { LocalDate.parse(r.m.eingang) }.getOrNull() ?: continue
            if (letzter == null || d.toEpochDay() - letzter.toEpochDay() > 150) gruppen.add(ArrayList())
            gruppen.last().add(r)
            letzter = d
        }
        val aus = ArrayList<Vorgang>()
        gruppen.forEachIndexed { nr, g ->
            val info = g.firstOrNull { it.doc != null && (it.doc.gegenseite != null || it.doc.preis != null) }?.doc
            fun erste(art: VorgangsArt): Roh? =
                if (art == VorgangsArt.ANGEKUENDIGT) g.firstOrNull { it.art == art && it.ausDoc } ?: g.firstOrNull { it.art == art }
                else g.firstOrNull { it.art == art }
            for (art in VorgangsArt.entries) {
                val r = erste(art) ?: continue
                // Ein Fusionsformular nach dem Angebot ist keine Ankuendigung mehr
                if (art == VorgangsArt.ANGEKUENDIGT && !r.ausDoc && (erste(VorgangsArt.ANGEBOT)?.m?.eingang ?: "9999") < r.m.eingang) continue
                val d = r.doc?.takeIf { it.gegenseite != null || it.preis != null } ?: info
                aus += Vorgang(art, r.m.eingang, d?.gegenseite, d?.preis, r.m.accession, r.m.datei, nr)
            }
        }
        return aus.sortedWith(compareByDescending<Vorgang> { it.tag }.thenByDescending { it.art.ordinal })
    }

    // ------------------------------------------------------------ Insider und Kurs

    data class Davor(val verkaeufer: Int, val summe: Double)

    // Verkaeufe von Insidern in den 60 Tagen bis zum Meldetag: Zahl der Personen und Summe in Dollar; null ohne Verkauf.
    fun insiderDavor(geschaefte: List<SecInsider.Geschaeft>, symbol: String, tag: String): Davor? {
        val ende = runCatching { LocalDate.parse(tag) }.getOrNull() ?: return null
        val von = ende.minusDays(VORLAUF_TAGE.toLong()).toString()
        val v = geschaefte.filter { !it.kauf && it.wert > 0 && it.k.equals(symbol, true) && it.d >= von && it.d <= tag }
        if (v.isEmpty()) return null
        return Davor(v.map { it.person.trim().lowercase() }.distinct().size, v.sumOf { it.wert })
    }

    // Kursbewegung in Prozent zum Schluss des Vortags: am Meldetag (oder dem ersten Handelstag danach) und fuenf
    // Handelstage danach. Je Wert null ohne Kurs.
    data class Reaktion(val tag0: Double, val tag5: Double?)

    fun reaktion(kerzen: List<Candle>, tag: String): Reaktion? {
        val tagD = runCatching { LocalDate.parse(tag) }.getOrNull() ?: return null
        val soll = tagD.toEpochDay()
        val tage = kerzen.map { Math.floorDiv(it.t, 86_400_000L) }
        val i = tage.indexOfFirst { it >= soll }
        if (i < 1 || tage[i] - soll > 4) return null
        val vor = kerzen[i - 1].close
        if (vor <= 0) return null
        val t0 = (kerzen[i].close / vor - 1) * 100
        val t5 = kerzen.getOrNull(i + 5)?.let { (it.close / vor - 1) * 100 }
        return Reaktion(t0, t5)
    }
}
