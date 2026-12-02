package app.tryfolio.market

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n

// Angehoerige von Fuehrungskraeften sind Privatpersonen. Melden sie als nahestehende Person, speichert die App ihren Namen nicht:
// Das Feld p traegt den festen Platzhalter PLATZHALTER, das Feld pk eine Kennung, die dieselbe Person ueber mehrere Meldungen
// zusammenhaelt (Gruppierung, Zaehlung, Zusammenfuehren) und keinen Rueckschluss auf den Namen erlaubt: ein SHA-256 ueber ein
// zufaelliges Salz, das nur auf dem Geraet liegt, und den Schluessel aus Name und Emittent. Das Feld fuer bleibt leer, das Feld fk
// traegt die ebenso gesalzene Kennung der Fuehrungsperson (siehe fuehrungsKennung). Gesellschaften in enger Beziehung behalten
// ihren Namen.
object Nahestehend {
    const val PLATZHALTER = "~nahestehend"

    // Kennzeichen in der Datei: Staende ohne dieses Feld oder mit einer aelteren Stufe werden beim Lesen umgestellt. Die Stufe
    // steigt, wenn die Regel mehr erfasst: 4 seit dem Salz der Kennung und dem Feld fk.
    const val KENNZEICHEN = "namen"
    const val STUFE = 4

    private val STUFE_IM_TEXT = Regex("\"$KENNZEICHEN\":(\\d+)")

    // Stufe der Datei, 0 ohne Kennzeichen. Es steht als letztes Feld der Datei (schreiben haengt es an): ohne die Datei als Baum
    // zu lesen pruefen.
    fun stufe(text: String): Int = STUFE_IM_TEXT.find(text.takeLast(64))?.groupValues?.get(1)?.toIntOrNull() ?: 0

    fun gekennzeichnet(text: String): Boolean = stufe(text) >= STUFE

    // ------------------------------------------------------------ Salz

    // Zufaelliges Salz des Geraets; die App setzt es beim Start aus der gespeicherten Datei. Ohne gesetztes Salz (Werkzeuge,
    // Tests) gilt ein Salz, das nur fuer diesen Lauf besteht.
    @Volatile private var salz: String = ""

    fun salzSetzen(wert: String) { salz = wert }

    fun neuesSalz(): String = buildString { repeat(32) { append("0123456789abcdef".random()) } }

    private fun salzWert(): String {
        if (salz.isEmpty()) salz = neuesSalz()
        return salz
    }

    // 128 Bit (32 Hexzeichen) aus SHA-256 ueber Salz und Eingabe
    private fun gesalzen(eingabe: String): String {
        val h = java.security.MessageDigest.getInstance("SHA-256").digest((salzWert() + "|" + eingabe).toByteArray(Charsets.UTF_8))
        return h.take(16).joinToString("") { "%02x".format(it) }
    }

    // Text einer Datei mit angehaengtem Kennzeichen
    fun kennzeichnen(json: String): String = json.trimEnd().removeSuffix("}") + ",\"$KENNZEICHEN\":$STUFE}"

    private const val W = "[\\p{L}\\p{N}_]"

    // Rechtsformen und Woerter, an denen man eine Gesellschaft, einen Fonds, eine Stiftung oder ein Konto erkennt.
    private val FIRMA = Regex(
        "(?<!$W)(?:psc|sci|snc|sasu|eurl|u\\.a\\.?|s\\.\\s?c\\.\\s?a\\.?|co[öo]peratie[fv]?|gmbh|mbh|ag|se|kg|kgaa|ug|gbr|ohg|eg|sa|s\\.a\\.?|sas|sarl|" +
            "s\\.?\\s?[àa]\\.?\\s?r\\.?\\s?l\\.?|srl|s\\.r\\.l\\.?|spa|s\\.p\\.a\\.?|sl|nv|n\\.v\\.?|" +
            "bv|b\\.v\\.?|ltd|limited|llc|l\\.l\\.c\\.?|lp|l\\.p\\.?|llp|plc|inc|corp|co|oyj|oy|abp|ab|as|asa|aps|a/s|a/b|a\\.s\\.?|aktiebolag|aktieselskab|" +
            "aktieselskabet|aktiengesellschaft|handelsbolag|kommanditbolag|ek\\.?\\s?f[öo]r\\.?|ekonomisk|f[öo]rening|f[öo]rvaltning|f[öo]rvaltnings|" +
            "holding|holdings|invest|investment|investments|investor|investors|capital|kapital|partners|partner|group|fonds|fund|fond|trust|" +
            "foundation|stiftung|stiftelse|stichting|fastigheter|fastighets|f[öo]rs[äa]kring|f[öo]rs[äa]kringsaktiebolag|pensions?|" +
            "[öo]msesidig|[öo]msesidigt|bolag|bank|banken|sparbank|sicav|scs|sca|s\\.c\\.a\\.?|spf|pte|company|compagnie|cie|verwaltung|verwaltungs|" +
            "verm[öo]gensverwaltung|beteiligungs?|beteiligungen|management|ventures?|stiftung|family\\s+office|enterprises?|" +
            "industries|industri|international|interessenter|intressenter|konsult|consulting|consult|advisors?|asset|assets|equity|" +
            "real\\s+estate|estate|immobilien|properties|property|syndikat|kommanditgesellschaft|v[ée]rm[öo]gen|" +
            "spc|s[äa]llskap|gesellschaft|f[öo]retag|f[öo]retaget|entreprenad|f[öo]retagsgrupp|livf[öo]rs[äa]kring)(?!$W)",
        RegexOption.IGNORE_CASE,
    )

    // Teile von Woertern, die auch in Zusammensetzungen eine Gesellschaft, Stiftung oder Kasse zeigen.
    private val FIRMA_TEIL = Regex(
        "aktiebolag|aktieselskab|aktiengesellschaft|stiftelse|stiftung|f[öo]rvaltning|verwaltung|holding|invest|pension|fastighet|" +
            "f[öo]rs[äa]kring|kapital|capital|foundation|fonds|handelsbolag|konsult|management|beteilig|verm[öo]gen|vinstandel|" +
            "partners|ventures|[öo]msesidig|\\bo[üu]\\b|d\\.o\\.o|sicav",
        RegexOption.IGNORE_CASE,
    )

    fun firma(name: String): Boolean = FIRMA.containsMatchIn(name) || FIRMA_TEIL.containsMatchIn(name)

    private fun norm(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    // Stabile Zwischenkennung (FNV-1a, 64 Bit, 16 Hexzeichen) aus Name und Emittent; aeltere gespeicherte Staende tragen sie als pk.
    private fun rohSchluessel(name: String, emittent: String): String {
        val z = norm(name) + "|" + emittent.trim().lowercase()
        var h = 0xCBF29CE484222325UL.toLong()
        for (b in z.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xFF)
            h *= 0x100000001B3L
        }
        return h.toULong().toString(16).padStart(16, '0')
    }

    // Kennung einer nahestehenden Person: gesalzen, gleich fuer dieselbe Person und denselben Emittenten.
    fun schluessel(name: String, emittent: String): String = gesalzen(rohSchluessel(name, emittent))

    // Kennung einer Fuehrungsperson fuer Zaehlung und Gruppierung (Fuehrungsperson und ihre Angehoerigen sind eine Entscheidung).
    fun fuehrungsKennung(name: String): String = gesalzen("F|" + norm(name))

    // Aeltere gespeicherte Kennung (ohne Salz) einmal salzen.
    private fun umsalzen(pk: String): String = if (pk.isEmpty()) "" else gesalzen(pk)

    private val WORT = Regex("\\p{L}+")

    fun natuerlichKomma(name: String): Boolean = ',' in name && !firma(name)

    fun natuerlichName(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty() || firma(n) || n.any { it.isDigit() || it == '/' || it == '&' }) return false
        return WORT.findAll(n).count() >= 2
    }

    // ------------------------------------------------------------ Umstellen

    // BaFin: Position „in enger Beziehung“ und „Nachname, Vorname“ ohne Rechtsform.
    fun bafin(g: Bafin.Geschaeft): Bafin.Geschaeft =
        if (g.p != PLATZHALTER && g.r == "in enger Beziehung" && natuerlichKomma(g.p))
            g.copy(p = PLATZHALTER, pk = schluessel(g.p, g.isin.ifBlank { g.e }))
        else g

    // Meldung aus einem Stand einer aelteren Stufe: nahestehende Personen behalten ihre Kennung, jetzt gesalzen; alles andere
    // durchlaeuft die Regel.
    fun bafinAelter(g: Bafin.Geschaeft): Bafin.Geschaeft =
        if (g.p == PLATZHALTER) g.copy(pk = umsalzen(g.pk)) else bafin(g)

    // Frankreich: „NAME personne liee a FUEHRUNGSPERSON“ (nicht „personne morale liee“), sonst Name vor einem Bezug in der Funktion.
    private val FR_LIEE = Regex("^(.+?)\\s+personnes?\\s+(?:étroitement\\s+)?li[ée]e?s?\\s+[àa]\\s+", RegexOption.IGNORE_CASE)
    private val FR_T = Regex("^\\s*personne\\s+(?:physique\\s+)?(?:étroitement\\s+)?li[ée]e?\\s+[àa]\\s", RegexOption.IGNORE_CASE)
    private val LEER = Regex("\\s+")

    private fun frName(g: EuInsider.Geschaeft): String? =
        FR_LIEE.find(g.p)?.groupValues?.get(1)?.trim() ?: g.p.trim().takeIf { it.isNotEmpty() && FR_T.containsMatchIn(g.t) }

    // Person vor "personne liee a": auch wenn der Bezug eine Gesellschaft der Fuehrungsperson ist, bleibt sie eine Privatperson
    // (liee). Der Bezug nur in der Funktion gilt weiter nur bei einer Fuehrungsperson als Bezug.
    private fun frNatuerlich(name: String?, fuer: String, liee: Boolean): Boolean =
        name != null && !firma(name) && norm(name) != norm(fuer) && name.trim().split(LEER).size >= 2 && (liee || !firma(fuer))

    // Gesellschaften ohne erkennbare Rechtsform im Namen (Niederlande): Zweckgesellschaften einer Fuehrungsperson, keine Personen.
    private val NL_GESELLSCHAFTEN = setOf("yb6")
    private val NL_PARTIKEL = setOf("van", "von", "der", "den", "ter", "ten", "del", "dos", "das", "les", "des")
    private val NL_FUNKTION = Regex(
        "(?<!$W)(?:ceo|cfo|coo|cto|cio|vp|svp|evp|md|director|directoir|board|officer|member|chairman|chair|president|" +
            "manager|head|chief|vice|executive|supervisory|commissaris|bestuurder|lid|raad|advisor|adviseur|counsel|secretary|" +
            "partner|founder|owner|controller|treasurer|auditor|principal|general|independent)(?!$W)",
        RegexOption.IGNORE_CASE,
    )

    // Niederlande: wenn p und fuer gleich lauten (gleiche Initiale), t aber den Klarnamen eines Angehoerigen traegt.
    private fun nlNameInT(g: EuInsider.Geschaeft): Boolean {
        val t = g.t.trim()
        if (t.isEmpty() || g.fuer.isBlank() || !natuerlichName(t) || NL_FUNKTION.containsMatchIn(t)) return false
        val tw = WORT.findAll(t).map { it.value.lowercase() }.toList()
        if (tw.size !in 2..4) return false
        val fw = WORT.findAll(g.fuer).map { it.value.lowercase() }.filter { it.length >= 3 }.toSet() - NL_PARTIKEL
        return fw.any { it in tw } && tw.any { it !in fw && it.length >= 2 }
    }

    // Niederlande: fuer eine andere Fuehrungsperson gemeldet und ohne erkennbare Rechtsform (Namen mit Initialen, aber auch
    // Konten und Kuerzel ohne Rechtsform, in denen ein Angehoeriger stehen kann), ausser den bekannten Gesellschaften.
    private fun nlNatuerlich(g: EuInsider.Geschaeft): Boolean {
        val p = g.p.trim()
        if (p.isEmpty() || g.fuer.isBlank() || firma(p) || norm(p) in NL_GESELLSCHAFTEN) return false
        return norm(p) != norm(g.fuer) || nlNameInT(g)
    }

    // Leert t, wenn es Namenswoerter der nahestehenden Person enthaelt, die nicht zur Fuehrungsperson gehoeren.
    private fun namensteileEntfernen(text: String, name: String, fuer: String): String {
        val fw = WORT.findAll(fuer).map { it.value.lowercase() }.toSet()
        val nw = WORT.findAll(name).map { it.value.lowercase() }.filter { it.length >= 3 }.toSet() - fw
        val tw = WORT.findAll(text).map { it.value.lowercase() }.toSet()
        return if (nw.any { it in tw }) "" else text
    }

    // Wendet die Regel des Landes (SE, FR, NL) auf eine Meldung an; andere Laender bleiben unveraendert.
    fun eu(land: String, g: EuInsider.Geschaeft): EuInsider.Geschaeft {
        if (g.p == PLATZHALTER || g.p.isBlank()) return g
        val nlAusT = land == "NL" && nlNatuerlich(g) && norm(g.p) == norm(g.fuer) && nlNameInT(g)
        val name: String = when (land) {
            "SE" -> g.p.takeIf { g.r == "N" && natuerlichName(it) }
            "FR" -> frName(g)?.takeIf { frNatuerlich(it, g.fuer, FR_LIEE.containsMatchIn(g.p)) }
            "NL" -> if (nlAusT) g.t.trim() else g.p.takeIf { nlNatuerlich(g) }
            else -> null
        } ?: return g
        val t = if (nlAusT) "" else if (land == "SE" || g.t.isEmpty()) g.t else namensteileEntfernen(g.t, name, g.fuer)
        // Die Fuehrungsperson steht nur als Kennung da; die Anzeige nennt die Rolle und den Emittenten
        val fk = g.fuer.takeIf { it.isNotBlank() }?.let(::fuehrungsKennung).orEmpty()
        return g.copy(p = PLATZHALTER, pk = schluessel(name, g.isin.ifBlank { g.e }), fk = fk, fuer = "", t = t)
    }

    // Meldung aus einem Stand einer aelteren Stufe: nahestehende Personen behalten ihre Kennung, jetzt gesalzen, und verlieren den
    // Namen der Fuehrungsperson; alles andere durchlaeuft die Regel des Landes.
    fun euAelter(land: String, g: EuInsider.Geschaeft): EuInsider.Geschaeft =
        if (g.p == PLATZHALTER) g.copy(
            pk = umsalzen(g.pk),
            fk = g.fk.ifEmpty { g.fuer.takeIf { it.isNotBlank() }?.let(::fuehrungsKennung).orEmpty() },
            fuer = "",
        ) else eu(land, g)

    // ------------------------------------------------------------ Anzeige und Gruppierung

    fun ist(p: String): Boolean = p == PLATZHALTER

    // Schluessel fuer Gruppierung, Zaehlung und Zusammenfuehren: Name, bei Nahestehenden der Platzhalter mit Personenkennung.
    fun person(p: String, pk: String): String = if (p == PLATZHALTER) "$PLATZHALTER#$pk" else p

    // Anzeigename: der Name, sonst „Nahestehende Person“ (mit dem Emittenten der Fuehrungsperson, wenn bekannt).
    fun anzeige(p: String, emittent: String = "", de: Boolean = I18n.lang == Lang.DE): String {
        if (p != PLATZHALTER) return p
        val basis = if (de) "Nahestehende Person" else "Closely associated person"
        val firma = emittent.trim()
        return if (firma.isEmpty()) basis else basis + (if (de) " zu Führungskraft von " else " of a manager at ") + firma
    }
}
