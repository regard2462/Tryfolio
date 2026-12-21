package app.tryfolio.market

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n

// Family members of executives are private individuals. If they file as a closely associated person, the app does not store their name:
// the field p holds the fixed placeholder PLATZHALTER, the field pk an ID that ties the same person together across several filings
// (grouping, counting, merging) and allows no inference of the name: a SHA-256 over a
// random salt that exists only on the device, and the key made of name and issuer. The field fuer stays empty, the field fk
// holds the likewise salted ID of the executive (see managerPseudonym). Closely associated companies keep
// their name.
object Nahestehend {
    const val PLATZHALTER = "~nahestehend"

    // Marker in the file: states without this field or with an older level are converted on reading. The level
    // rises when the rule covers more: 4 since the salt of the ID and the field fk.
    const val KENNZEICHEN = "namen"
    const val STUFE = 4

    private val STUFE_IM_TEXT = Regex("\"$KENNZEICHEN\":(\\d+)")

    // Level of the file, 0 without marker. It is the last field of the file (schreiben appends it): check without reading the
    // file as a tree.
    fun levelOf(text: String): Int = STUFE_IM_TEXT.find(text.takeLast(64))?.groupValues?.get(1)?.toIntOrNull() ?: 0

    fun isFlaggedRelated(text: String): Boolean = levelOf(text) >= STUFE

    // ------------------------------------------------------------ Salt

    // Random salt of the device; the app sets it at startup from the stored file. Without a set salt (tools,
    // tests) a salt applies that lasts only for this run.
    @Volatile private var salz: String = ""

    fun setSalt(wert: String) { salz = wert }

    fun newSalt(): String = buildString { repeat(32) { append("0123456789abcdef".random()) } }

    private fun currentSalt(): String {
        if (salz.isEmpty()) salz = newSalt()
        return salz
    }

    // 128 bits (32 hex characters) from SHA-256 over salt and input
    private fun saltedHash(eingabe: String): String {
        val h = java.security.MessageDigest.getInstance("SHA-256").digest((currentSalt() + "|" + eingabe).toByteArray(Charsets.UTF_8))
        return h.take(16).joinToString("") { "%02x".format(it) }
    }

    // Text of a file with the marker appended
    fun markAnonymized(json: String): String = json.trimEnd().removeSuffix("}") + ",\"$KENNZEICHEN\":$STUFE}"

    private const val W = "[\\p{L}\\p{N}_]"

    // Legal forms and words by which a company, a fund, a foundation or an account is recognized.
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

    // Parts of words that indicate a company, foundation or fund even inside compounds.
    private val FIRMA_TEIL = Regex(
        "aktiebolag|aktieselskab|aktiengesellschaft|stiftelse|stiftung|f[öo]rvaltning|verwaltung|holding|invest|pension|fastighet|" +
            "f[öo]rs[äa]kring|kapital|capital|foundation|fonds|handelsbolag|konsult|management|beteilig|verm[öo]gen|vinstandel|" +
            "partners|ventures|[öo]msesidig|\\bo[üu]\\b|d\\.o\\.o|sicav",
        RegexOption.IGNORE_CASE,
    )

    fun companyFor(name: String): Boolean = FIRMA.containsMatchIn(name) || FIRMA_TEIL.containsMatchIn(name)

    private fun norm(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    // Stable intermediate ID (FNV-1a, 64 bits, 16 hex characters) from name and issuer; older stored states carry it as pk.
    private fun rawPersonKey(name: String, emittent: String): String {
        val z = norm(name) + "|" + emittent.trim().lowercase()
        var h = 0xCBF29CE484222325UL.toLong()
        for (b in z.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xFF)
            h *= 0x100000001B3L
        }
        return h.toULong().toString(16).padStart(16, '0')
    }

    // ID of a closely associated person: salted, the same for the same person and the same issuer.
    fun keyOf(name: String, emittent: String): String = saltedHash(rawPersonKey(name, emittent))

    // ID of an executive for counting and grouping (the executive and their family members count as one decision).
    fun managerPseudonym(name: String): String = saltedHash("F|" + norm(name))

    // Salt an older stored ID (without salt) once.
    private fun resaltKey(pk: String): String = if (pk.isEmpty()) "" else saltedHash(pk)

    private val WORT = Regex("\\p{L}+")

    fun isNaturalCommaName(name: String): Boolean = ',' in name && !companyFor(name)

    fun isNaturalName(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty() || companyFor(n) || n.any { it.isDigit() || it == '/' || it == '&' }) return false
        return WORT.findAll(n).count() >= 2
    }

    // ------------------------------------------------------------ Conversion

    // BaFin: position „in enger Beziehung“ (closely associated) and „Nachname, Vorname“ (last name, first name) without legal form.
    fun bafin(g: Bafin.Geschaeft): Bafin.Geschaeft =
        if (g.p != PLATZHALTER && g.r == "in enger Beziehung" && isNaturalCommaName(g.p))
            g.copy(p = PLATZHALTER, pk = keyOf(g.p, g.isin.ifBlank { g.e }))
        else g

    // Filing from a state of an older level: closely associated persons keep their ID, now salted; everything else
    // goes through the rule.
    fun anonymizeOldBafin(g: Bafin.Geschaeft): Bafin.Geschaeft =
        if (g.p == PLATZHALTER) g.copy(pk = resaltKey(g.pk)) else bafin(g)

    // France: „NAME personne liee a FUEHRUNGSPERSON“ (not „personne morale liee“), otherwise name before a reference in the function.
    private val FR_LIEE = Regex("^(.+?)\\s+personnes?\\s+(?:étroitement\\s+)?li[ée]e?s?\\s+[àa]\\s+", RegexOption.IGNORE_CASE)
    private val FR_T = Regex("^\\s*personne\\s+(?:physique\\s+)?(?:étroitement\\s+)?li[ée]e?\\s+[àa]\\s", RegexOption.IGNORE_CASE)
    private val LEER = Regex("\\s+")

    private fun frenchRelatedName(g: EuInsider.Geschaeft): String? =
        FR_LIEE.find(g.p)?.groupValues?.get(1)?.trim() ?: g.p.trim().takeIf { it.isNotEmpty() && FR_T.containsMatchIn(g.t) }

    // Person before "personne liee a": even if the reference is a company of the executive, they remain a private individual
    // (liee). A reference only in the function still applies only when an executive is the reference.
    private fun isNaturalFrench(name: String?, fuer: String, liee: Boolean): Boolean =
        name != null && !companyFor(name) && norm(name) != norm(fuer) && name.trim().split(LEER).size >= 2 && (liee || !companyFor(fuer))

    // Companies with no recognizable legal form in the name (Netherlands): special-purpose companies of an executive, not persons.
    private val NL_GESELLSCHAFTEN = setOf("yb6")
    private val NL_PARTIKEL = setOf("van", "von", "der", "den", "ter", "ten", "del", "dos", "das", "les", "des")
    private val NL_FUNKTION = Regex(
        "(?<!$W)(?:ceo|cfo|coo|cto|cio|vp|svp|evp|md|director|directoir|board|officer|member|chairman|chair|president|" +
            "manager|head|chief|vice|executive|supervisory|commissaris|bestuurder|lid|raad|advisor|adviseur|counsel|secretary|" +
            "partner|founder|owner|controller|treasurer|auditor|principal|general|independent)(?!$W)",
        RegexOption.IGNORE_CASE,
    )

    // Netherlands: when p and fuer read the same (same initial) but t carries the real name of a family member.
    private fun isDutchNameInText(g: EuInsider.Geschaeft): Boolean {
        val t = g.t.trim()
        if (t.isEmpty() || g.fuer.isBlank() || !isNaturalName(t) || NL_FUNKTION.containsMatchIn(t)) return false
        val tw = WORT.findAll(t).map { it.value.lowercase() }.toList()
        if (tw.size !in 2..4) return false
        val fw = WORT.findAll(g.fuer).map { it.value.lowercase() }.filter { it.length >= 3 }.toSet() - NL_PARTIKEL
        return fw.any { it in tw } && tw.any { it !in fw && it.length >= 2 }
    }

    // Netherlands: reported for a different executive and without a recognizable legal form (names with initials, but also
    // accounts and abbreviations without legal form, which may contain a family member), except for the known companies.
    private fun isNaturalDutch(g: EuInsider.Geschaeft): Boolean {
        val p = g.p.trim()
        if (p.isEmpty() || g.fuer.isBlank() || companyFor(p) || norm(p) in NL_GESELLSCHAFTEN) return false
        return norm(p) != norm(g.fuer) || isDutchNameInText(g)
    }

    // Empties t if it contains name words of the closely associated person that do not belong to the executive.
    private fun removeNameParts(text: String, name: String, fuer: String): String {
        val fw = WORT.findAll(fuer).map { it.value.lowercase() }.toSet()
        val nw = WORT.findAll(name).map { it.value.lowercase() }.filter { it.length >= 3 }.toSet() - fw
        val tw = WORT.findAll(text).map { it.value.lowercase() }.toSet()
        return if (nw.any { it in tw }) "" else text
    }

    // Applies the rule of the country (SE, FR, NL) to a filing; other countries remain unchanged.
    fun eu(land: String, g: EuInsider.Geschaeft): EuInsider.Geschaeft {
        if (g.p == PLATZHALTER || g.p.isBlank()) return g
        val nlAusT = land == "NL" && isNaturalDutch(g) && norm(g.p) == norm(g.fuer) && isDutchNameInText(g)
        val name: String = when (land) {
            "SE" -> g.p.takeIf { g.r == "N" && isNaturalName(it) }
            "FR" -> frenchRelatedName(g)?.takeIf { isNaturalFrench(it, g.fuer, FR_LIEE.containsMatchIn(g.p)) }
            "NL" -> if (nlAusT) g.t.trim() else g.p.takeIf { isNaturalDutch(g) }
            else -> null
        } ?: return g
        val t = if (nlAusT) "" else if (land == "SE" || g.t.isEmpty()) g.t else removeNameParts(g.t, name, g.fuer)
        // The executive is present only as an ID; the display names the role and the issuer
        val fk = g.fuer.takeIf { it.isNotBlank() }?.let(::managerPseudonym).orEmpty()
        return g.copy(p = PLATZHALTER, pk = keyOf(name, g.isin.ifBlank { g.e }), fk = fk, fuer = "", t = t)
    }

    // Filing from a state of an older level: closely associated persons keep their ID, now salted, and lose the
    // name of the executive; everything else goes through the rule of the country.
    fun anonymizeOldEu(land: String, g: EuInsider.Geschaeft): EuInsider.Geschaeft =
        if (g.p == PLATZHALTER) g.copy(
            pk = resaltKey(g.pk),
            fk = g.fk.ifEmpty { g.fuer.takeIf { it.isNotBlank() }?.let(::managerPseudonym).orEmpty() },
            fuer = "",
        ) else eu(land, g)

    // ------------------------------------------------------------ Display and grouping

    fun isWarHeadline(p: String): Boolean = p == PLATZHALTER

    // Key for grouping, counting and merging: name, for closely associated persons the placeholder with person ID.
    fun personOf(p: String, pk: String): String = if (p == PLATZHALTER) "$PLATZHALTER#$pk" else p

    // Display name: the name, otherwise „Nahestehende Person“ (closely associated person; with the executive's issuer, if known).
    fun displayOf(p: String, emittent: String = "", de: Boolean = I18n.lang == Lang.DE): String {
        if (p != PLATZHALTER) return p
        val basis = if (de) "Nahestehende Person" else "Closely associated person"
        val firma = emittent.trim()
        return if (firma.isEmpty()) basis else basis + (if (de) " zu Führungskraft von " else " of a manager at ") + firma
    }
}
