package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import app.tryfolio.engine.findAllSparsam

// Meldungen deutscher Emittenten aus den Datenbanken der BaFin (seit 5.5), ohne Anmeldung abrufbar:
// - Eigengeschaefte von Fuehrungskraeften nach Art. 19 MAR (Directors' Dealings): Vorstaende, Aufsichtsraete und
//   Personen in enger Beziehung zu ihnen melden Kaeufe und Verkaeufe von Aktien ihres Unternehmens. Die Datenbank
//   zeigt die Meldungen der letzten zwoelf Monate.
// - Bedeutende Stimmrechtsanteile nach §§ 33, 38, 39 WpHG: wer ab 3 % der Stimmrechte einer Gesellschaft haelt.
// Die App holt beides auf dem Geraet bei der BaFin und speichert es nur dort: beim ersten Mal die Eigengeschaefte der letzten
// zwoelf Monate in Etappen, danach die Meldungen des letzten Monats. Die Nutzungsbedingungen der BaFin verlangen die
// Quellenangabe QUELLE.
object Bafin {
    const val QUELLE = "© Bundesanstalt für Finanzdienstleistungsaufsicht / www.bafin.de"
    const val SEITE = "https://portal.mvp.bafin.de/database/DealingsInfo/"
    private const val BASIS = "https://portal.mvp.bafin.de/database/"

    // Eine Meldung. Felder kurz wie in der gespeicherten Datei.
    @Serializable
    data class Geschaeft(
        // Kennung der Meldung bei der BaFin und Kennung im Suchergebnis (die BaFin vergibt sie je Meldung).
        val id: String,
        val pid: String = "",
        val isin: String = "",
        // Emittent, meldepflichtige Person, Position/Status, Art des Instruments, Art des Geschaefts.
        val e: String,
        val p: String,
        val r: String = "",
        val i: String = "",
        val art: String = "",
        // Datum des Geschaefts und der Veroeffentlichung, JJJJ-MM-TT.
        val d: String,
        val o: String = "",
        val v: String = "",
        // Boersenkuerzel (Yahoo), wenn bekannt.
        val k: String? = null,
        // Durchschnittspreis und Volumen laut aggregierten Angaben, Waehrung.
        val preis: Double? = null,
        val vol: Double? = null,
        val w: String = "",
        // Schluessel der Person, wenn der Name durch den Platzhalter ersetzt ist (nahestehende natuerliche Personen, siehe Nahestehend).
        val pk: String = "",
    ) {
        // Name oder, bei nahestehenden Personen, Platzhalter mit Schluessel: fuer Gruppierung und Zaehlung.
        val person: String get() = Nahestehend.person(p, pk)

        // Name fuer die Anzeige.
        // [3011] BaFin schreibt "Nachname, Vorname": die Anzeige zeigt "Vorname Nachname" wie die SEC-Namen und der Export
        val anzeigeName: String get() = app.tryfolio.engine.ExportHilfen.nameNormal(Nahestehend.anzeige(p))
        val kauf: Boolean get() = art.equals("Kauf", true)
        val verkauf: Boolean get() = art.equals("Verkauf", true)
    }

    // Stimmrechtsanteil: Emittent mit Sitz, Meldepflichtiger mit Sitz und Land, Anteile in Prozent (Stimmrechte nach
    // §§ 33, 34, Instrumente nach §§ 38, 39, Summe) und Tag der Veroeffentlichung.
    @Serializable
    data class Anteil(
        val e: String,
        val es: String = "",
        val m: String,
        val ms: String = "",
        val ml: String = "",
        val s: Double? = null,
        val inst: Double? = null,
        val summe: Double? = null,
        val d: String = "",
    ) {
        // Gesamter Anteil: die Summe, sonst die Stimmrechte.
        val gesamt: Double get() = summe?.takeIf { it > 0 } ?: s ?: 0.0
    }

    @Serializable
    data class Datei(
        val stand: String = "",
        val quelle: String = QUELLE,
        val eigengeschaefte: List<Geschaeft> = emptyList(),
        val stimmrechte: List<Anteil> = emptyList(),
        // Zeitpunkt des letzten eigenen Abrufs.
        val abgerufen: Long = 0L,
        // Spanne ohne Daten zwischen gespeichertem Stand und nachgeholtem Zeitraum (JJJJ-MM-TT), leer ohne Luecke.
        val lueckeVon: String = "",
        val lueckeBis: String = "",
        // Erstes Nachholen der zwoelf Monate: offen sind die Kennungen der Personen, deren Meldungen noch fehlen (neueste zuerst);
        // nachholVon nennt den Beginn des Zeitraums und ist leer, wenn nichts mehr nachzuholen ist.
        val offen: List<String> = emptyList(),
        val nachholVon: String = "",
        // Zeitpunkt des letzten Abrufs der Stimmrechtsanteile.
        val stimmrechteAbgerufen: Long = 0L,
    ) {
        fun luecke(): app.tryfolio.engine.Luecke.Spanne? = app.tryfolio.engine.Luecke.Spanne(lueckeVon, lueckeBis).takeIf { !it.leer }
    }

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    // Staende ohne Kennzeichen "namen" oder mit einer aelteren Stufe tragen Namen nahestehender Personen oder deren Kennung ohne
    // Salz: beim Lesen einmal umstellen. Geschriebene Staende tragen das Kennzeichen.
    fun lesen(text: String): Datei? = runCatching {
        val d = json.decodeFromString(Datei.serializer(), text)
        if (Nahestehend.gekennzeichnet(text)) d else d.copy(eigengeschaefte = d.eigengeschaefte.map(Nahestehend::bafinAelter))
    }.getOrNull()

    fun schreiben(d: Datei): String = Nahestehend.kennzeichnen(json.encodeToString(Datei.serializer(), d))

    // ------------------------------------------------------------ Seiten der Datenbank

    // Zeitraum der Suche: der letzte Monat oder alle zwoelf Monate, die die Datenbank zeigt.
    const val ZEITRAUM_MONAT = 2
    const val ZEITRAUM_ALLE = 0

    // Suchergebnis, Seite seite (20 Meldungen je Seite), optional nur eines Emittenten.
    fun suchAdresse(seite: Int, zeitraum: Int = ZEITRAUM_MONAT, isin: String = ""): String = BASIS + "DealingsInfo/sucheForm.do?meldepflichtigerName=&zeitraum=$zeitraum&emittentName=&zeitraumVon=" +
        "&emittentIsin=" + URLEncoder.encode(isin, "UTF-8") + "&zeitraumBis=&d-5010980-p=$seite"

    // Gesamtexport der bedeutenden Stimmrechtsanteile (CSV, Semikolon).
    const val STIMMRECHTE_ADRESSE = BASIS + "AnteileInfo/aktiengesellschaft.do?d-3611442-e=1&cmd=zeigeGesamtExport&6578706f7274=1"

    // Zeilen des Exports: Emittent, Sitz, Meldepflichtiger mit Sitz und Land, Anteile in Prozent und Tag der Veroeffentlichung.
    // Der Export ist UTF-8, sonst Latin-1.
    fun stimmrechteLesen(roh: ByteArray): List<Anteil> {
        val utf8 = roh.decodeToString().trimStart('\uFEFF')
        val text = if ('�' in utf8) String(roh, Charsets.ISO_8859_1) else utf8
        fun x(s: String): Double? = zahl(s)?.first
        return text.lineSequence().mapNotNull { zeile ->
            val f = zeile.split(';').map { it.trim().trim('"') }
            if (f.size < 10 || f[0].isEmpty() || f[3].isEmpty()) return@mapNotNull null
            // Kopfzeile: kein Datum
            val tag = datum(f[9])
            if (tag.isEmpty() && f[9].isNotEmpty()) return@mapNotNull null
            Anteil(e = f[0], es = f[1], m = f[3], ms = f[4], ml = f[5], s = x(f[6]), inst = x(f[7]), summe = x(f[8]), d = tag)
        }.toList()
    }

    fun personAdresse(id: String): String = BASIS + "DealingsInfo/ergebnisListe.do?cmd=loadEmittentenAction&meldepflichtigerId=" +
        URLEncoder.encode(id, "UTF-8")

    fun detailAdresse(emittent: String, meldung: String): String = BASIS + "DealingsInfo/transaktionListe.do?cmd=loadTransaktionenAction" +
        "&emittentBafinId=" + URLEncoder.encode(emittent, "UTF-8") + "&meldungId=" + URLEncoder.encode(meldung, "UTF-8")

    private val ZAHL = Regex("^\\d{1,12}$")

    // Kennungen auf einer Suchseite (je Meldung eine, verweisen auf die Seite der meldepflichtigen Person).
    fun personen(html: String): List<String> =
        Regex("meldepflichtigerId=(\\d+)").findAllSparsam(html).map { it.groupValues[1] }.filter { ZAHL.matches(it) }.distinct().toList()

    // Hoechste Seitenzahl des Suchergebnisses.
    fun letzteSeite(html: String, hoechstens: Int = 50): Int =
        Regex("d-5010980-p=(\\d+)").findAllSparsam(html).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull()?.coerceAtMost(hoechstens) ?: 1

    private fun text(s: String): String =
        s.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim()

    private fun zellen(zeile: String): List<String> =
        Regex("<t[dh][^>]*>(.*?)</t[dh]>", RegexOption.DOT_MATCHES_ALL).findAll(zeile).map { text(it.groupValues[1]) }.toList()

    // TT.MM.JJJJ (auch mit Uhrzeit) als JJJJ-MM-TT; leer, wenn kein Datum.
    fun datum(s: String): String = Regex("(\\d{2})\\.(\\d{2})\\.(\\d{4})").find(s)?.let { "${it.groupValues[3]}-${it.groupValues[2]}-${it.groupValues[1]}" }.orEmpty()

    // „174.549,99 EUR“ als Zahl und Waehrung.
    fun zahl(s: String): Pair<Double, String>? {
        val m = Regex("(-?[\\d.]+(?:,\\d+)?)\\s*([A-Z]{3})?").find(s.trim()) ?: return null
        val x = m.groupValues[1].replace(".", "").replace(",", ".").toDoubleOrNull() ?: return null
        return x to m.groupValues[2]
    }

    private val MELDUNG = Regex("transaktionListe\\.do\\?cmd=loadTransaktionenAction&amp;emittentBafinId=(\\d+)&amp;meldungId=(\\d+)")

    // Meldungen auf der Seite zur Kennung pid, mit der Kennung des Emittenten bei der BaFin (fuer die Einzelheiten).
    fun meldungen(html: String, pid: String = ""): List<Pair<String, Geschaeft>> =
        Regex("<tr class=\"(?:odd|even)\">.*?</tr>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(html).mapNotNull { m ->
            val zeile = m.value
            val link = MELDUNG.find(zeile) ?: return@mapNotNull null
            val z = zellen(zeile)
            if (z.size < 10) return@mapNotNull null
            link.groupValues[1] to Nahestehend.bafin(Geschaeft(
                id = link.groupValues[2], pid = pid, isin = z[2], e = z[0], p = z[3], r = z[4], i = z[5], art = z[6],
                d = datum(z[7]), o = z[8], v = datum(z[9]),
            ))
        }.toList()

    // Preis und Volumen aus den aggregierten Angaben einer Meldung; mehrere Geschaefte werden addiert.
    fun einzelheiten(html: String, g: Geschaeft): Geschaeft {
        val preise = Regex("<td>Preis:</td>\\s*<td>([^<]*)</td>").findAllSparsam(html).mapNotNull { zahl(it.groupValues[1]) }.toList()
        val volumen = Regex("<td>Aggregiertes Volumen:</td>\\s*<td>([^<]*)</td>").findAllSparsam(html).mapNotNull { zahl(it.groupValues[1]) }.toList()
        val w = volumen.firstOrNull()?.second?.ifBlank { null } ?: preise.firstOrNull()?.second.orEmpty()
        return g.copy(preis = preise.firstOrNull()?.first, vol = volumen.takeIf { it.isNotEmpty() }?.sumOf { it.first }, w = w)
    }

    // ------------------------------------------------------------ Auswertung

    // Neue und bekannte Meldungen vereinen: je Kennung die neuere Fassung, nur ab abTag, neueste zuerst.
    fun vereinen(alt: List<Geschaeft>, neu: List<Geschaeft>, abTag: String): List<Geschaeft> {
        val m = LinkedHashMap<String, Geschaeft>()
        alt.forEach { m[it.id] = it }
        neu.forEach { g ->
            m[g.id] = m[g.id]?.let { a -> g.copy(pid = g.pid.ifBlank { a.pid }, pk = g.pk.ifBlank { a.pk }, k = g.k ?: a.k, preis = g.preis ?: a.preis, vol = g.vol ?: a.vol, w = g.w.ifBlank { a.w }) } ?: g
        }
        return m.values.filter { it.d >= abTag }.sortedWith(compareByDescending<Geschaeft> { it.d }.thenByDescending { it.v }.thenByDescending { it.id })
    }

    // Kaeufe und Verkaeufe der Fuehrung einer Firma.
    data class Firma(
        val isin: String, val name: String, val kuerzel: String?, val kaeufe: Double, val verkaeufe: Double,
        val anzahlKaeufe: Int, val anzahlVerkaeufe: Int, val letztes: String, val waehrung: String,
    ) {
        val netto: Double get() = kaeufe - verkaeufe
    }

    // Je Firma (ISIN) ab abTag, nur Aktien mit bekanntem Volumen in einer Waehrung; staerkste Nettokaeufe zuerst.
    fun firmen(liste: List<Geschaeft>, abTag: String): List<Firma> =
        liste.filter { it.d >= abTag && it.isin.isNotBlank() && it.vol != null && (it.kauf || it.verkauf) && it.i.equals("Aktie", true) }
            .groupBy { it.isin }
            .map { (isin, g) ->
                val w = g.groupBy { it.w }.maxByOrNull { it.value.size }?.key.orEmpty()
                val gleich = g.filter { it.w == w }
                Firma(
                    isin, g.first().e, g.firstNotNullOfOrNull { it.k },
                    gleich.filter { it.kauf }.sumOf { it.vol ?: 0.0 }, gleich.filter { it.verkauf }.sumOf { it.vol ?: 0.0 },
                    g.count { it.kauf }, g.count { it.verkauf }, g.maxOf { it.d }, w,
                )
            }
            .sortedByDescending { it.netto }

    // Insider-Trend aus den Aktiengeschaeften ab abTag (Kauf und Verkauf, Gewicht nach Position/Status).
    fun trend(liste: List<Geschaeft>, abTag: String): app.tryfolio.engine.InsiderTrend.Ergebnis? =
        app.tryfolio.engine.InsiderTrend.auswerten(
            liste.filter { (it.kauf || it.verkauf) && it.i.equals("Aktie", true) && (it.vol ?: 0.0) > 0 }.map {
                app.tryfolio.engine.InsiderTrend.Geschaeft(
                    it.person, app.tryfolio.engine.InsiderTrend.rolleBafin(it.r), it.kauf, it.vol ?: 0.0, it.d,
                )
            },
            abTag,
        )

    // Stimmrechtsanteile an einer Gesellschaft, erkannt am Namen (ohne Rechtsform); groesste zuerst.
    fun anteileAn(name: String, liste: List<Anteil>): List<Anteil> {
        if (name.isBlank()) return emptyList()
        // Gleicher Namensstamm (auch kurze Namen wie SAP) oder abgekuerzt gleich
        val stamm = Gleichwerte.stamm(name)
        val emittenten = liste.map { it.e }.distinct().filter { (stamm.isNotEmpty() && Gleichwerte.stamm(it) == stamm && !Gleichwerte.incSperre(it, name)) || Gleichwerte.namenGleich(it, name) }
        if (emittenten.size != 1) return emptyList()
        return zurechnungenZusammenfassen(liste.filter { it.e == emittenten[0] && it.gesamt > 0 }).sortedByDescending { it.gesamt }
    }

    // Eine Beteiligungskette meldet jeder Meldepflichtige der Kette einzeln, mit demselben Anteil am selben Tag (Familienmitglieder, die
    // eine Holding kontrollieren, die Gesellschaften darueber). Solche Meldungen sind ein Halter, nicht zwoelf: sie werden zu einer Zeile
    // zusammengefasst, benannt nach der obersten erkennbaren Gesellschaft, sonst nach dem haeufigsten Familiennamen.
    internal fun zurechnungenZusammenfassen(liste: List<Anteil>): List<Anteil> {
        val deutsch = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
        // Je Kette die zusammengefasste Zeile und die Namen ihrer Mitglieder
        val ketten = liste.groupBy { Triple(Math.round(it.gesamt * 100.0), it.d, it.inst ?: 0.0) }.values.map { g ->
            if (g.size < 2) return@map g[0] to g.map { it.m }
            val firmen = g.filter { !istPerson(it.m) }
            val spitze = firmen.firstOrNull { STAAT.containsMatchIn(it.m) } ?: firmen.firstOrNull { FONDS.containsMatchIn(it.m) } ?: firmen.firstOrNull()
            val name = if (spitze != null) spitze.m else {
                val familie = g.map { it.m.substringBefore(',').substringBefore('-').trim() }.filter { it.isNotEmpty() }
                    .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                if (familie == null) g[0].m else (if (deutsch) "Familie $familie" else "$familie family")
            }
            val zusatz = if (deutsch) " (${g.size} Meldende, zugerechnet)" else " (${g.size} filers, attributed)"
            (spitze ?: g[0]).copy(m = name + zusatz) to g.map { it.m }
        }
        // Eine frueher gemeldete Kette derselben Familie oder Holding (gemeinsames Namenswort) ist durch die neuere Meldung ersetzt
        fun woerter(namen: List<String>) = namen.flatMap { n -> n.lowercase().split(Regex("[^\\p{L}]+")) }.filter { it.length >= 5 && it !in NAMENSFUELLER }.toSet()
        val mitWoertern = ketten.map { (a, namen) -> Triple(a, namen, woerter(namen)) }
        return mitWoertern.filter { (a, _, w) ->
            mitWoertern.none { (b, _, wb) -> b.d > a.d && b.d.take(4).toIntOrNull()?.let { yb -> a.d.take(4).toIntOrNull()?.let { ya -> yb - ya >= 1 } } == true && w.any { it in wb } }
        }.map { it.first }
    }

    // Staat, Land und Fonds stehen vor den Gesellschaften unter ihnen („State of Qatar“ vor „Qatar Holding LLC“)
    private val STAAT = Regex("^(State of|Land |Free State|Freistaat|Republic|Bundesrepublik)", RegexOption.IGNORE_CASE)
    private val FONDS = Regex("Authority|Government|Regierung", RegexOption.IGNORE_CASE)

    // Wörter in Namen von Gesellschaften, die nichts über die Zugehörigkeit zu einer Kette sagen
    private val NAMENSFUELLER = setOf("gmbh", "holding", "gesellschaft", "aktiengesellschaft", "beschränkter", "haftung", "beteiligung", "beteiligungs", "verwaltung", "vermögensverwaltung", "group", "limited", "company", "investment", "investments", "capital", "management", "trust", "fonds", "stiftung")

    // „Nachname, Vorname“ ohne Rechtsform: eine Person
    private fun istPerson(m: String): Boolean =
        m.contains(',') && !Regex("\\b(GmbH|AG|SE|LLC|KG|B\\.V\\.|S\\.a|Ltd|Inc|Holding|Gesellschaft|Stiftung|Fonds|Authority)\\b", RegexOption.IGNORE_CASE).containsMatchIn(m)
}
