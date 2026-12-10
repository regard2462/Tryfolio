package app.tryfolio.engine

// Schwaerzung fuer den Fehlerbericht: nimmt aus einem Text alles heraus, was eine Person, einen Zugang oder ein Geraet
// erkennbar machen koennte. Sie laeuft beim Schreiben eines Protokolleintrags (nur Muster) und noch einmal beim Aufbau des
// Berichts (zusaetzlich die gespeicherten Zugaenge, Namen und Kontaktangaben der Einstellungen). Reine Funktionen, keine Ablage.
object Schwaerzung {
    const val ENTFERNT = "[removed]"
    const val GEHEIM = "[secret]"
    private const val MAIL = "[email]"
    private const val NUTZER = "[user]"
    private const val IP = "[ip]"
    private const val BETRAG = "[amount]"
    private const val TEXT = "[text]"

    // Einstellungsfelder, deren Inhalt nie in einen Bericht darf: Zugaenge (key...), Tokens, Passwoerter, Adressen, Kontakt, Namen
    private val GEHEIME_FELDNAMEN = Regex("""^(key.*|.*Token|.*Passwort|.*Secret|.*Adresse|.*Kontakt|.*Handle|.*Abfrage|.*Name|taxId)$""")

    // Namen aller Felder der Einstellungen, die Schwaerzung braucht (fuer Test und Aufbau)
    fun geheimeFelder(namen: Collection<String>): List<String> = namen.filter { GEHEIME_FELDNAMEN.matches(it) }.sorted()

    // Werte bereinigen, die als geheim gelten (Tresorfelder, Namen, Kontakt): zu kurze und allgemeine Vorgaben fallen weg,
    // sonst wuerde jedes Vorkommen im Text zerstoert. Die Liste der Felder steht je Fassung in FehlerberichtFassung.
    fun geheimnisse(werte: Collection<String>): List<String> {
        val roh = werte.map { it.trim() }
        // Eigene Adressen (Server der Person): auch ihr Rechnername soll herausfallen
        val rechner = roh.filter { "://" in it }.map { it.substringAfter("://").substringBefore('/').substringBefore('?').substringAfter('@').substringBefore(':') }
        return (roh + rechner).filter { it.length >= 3 && it !in ALLGEMEIN }.distinct()
    }

    private val ALLGEMEIN = setOf("Depot", "depot", "anthropic", "land", "EUR")

    private val SCHEMA_ZUGANG = Regex("""(?i)(https?://)[^/\s@"'<>]+@""")
    private val ADRESSE_ABFRAGE = Regex("""(?i)(https?://[^\s?#"'<>]+)\?[^\s"'<>]*""")
    private val PARAMETER = Regex("""(?i)\b(api[-_]?key|apikey|access[-_]?token|token|key|secret|client[-_]?secret|password|passwd|auth|sig|signature|appid)=[^&\s"'<>]*""")
    private val KOPFZEILE = Regex("""(?i)\b(authorization|x-api-key|api[-_]?key|token|secret|password|passwd)\s*[:=]\s*\S+""")
    private val TRAEGER = Regex("""(?i)\b(bearer|basic)\s+[A-Za-z0-9._~+/=\-]{8,}""")
    private val JWT = Regex("""\beyJ[A-Za-z0-9_\-]{6,}\.[A-Za-z0-9_\-]{6,}(?:\.[A-Za-z0-9_\-]*)?""")
    private val MAILADRESSE = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9\-]+(?:\.[A-Za-z0-9\-]+)*\.[A-Za-z]{2,}""")
    private val PFAD_WINDOWS = Regex("""(?i)([A-Za-z]:[\\/]+Users[\\/]+)[^\\/\s"'<>:*?|]+""")
    private val PFAD_UNIX = Regex("""(/Users/|/home/)[^/\s"'<>:]+""")
    private val IPV4 = Regex("""(?<![\w.])(?:(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(?![\w])""")
    private val IPV6_VOLL = Regex("""(?i)(?<![\w:])(?:[0-9a-f]{1,4}:){4,7}[0-9a-f]{1,4}(?![\w:])""")
    private val IPV6_KURZ = Regex("""(?i)(?<![\w:])(?:[0-9a-f]{1,4}:){1,7}:(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?(?![\w:])|(?<![\w:])::(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?(?![\w:])""")
    private val HEX_LANG = Regex("""\b[0-9a-fA-F]{32,}\b""")
    private val TOKEN_LANG = Regex("""[A-Za-z0-9+/_\-]{32,}={0,2}""")
    private val BETRAG_VOR = Regex("""[€£¥]\s?\d[\d.,' ]*\d|[€£¥]\s?\d""")
    private val BETRAG_NACH = Regex("""(?i)\b\d[\d.,']*\s?(?:EUR|USD|CHF|GBP|JPY)\b|\b\d[\d.,']*\s?[€£¥]""")
    private val ZITAT = Regex(""""[^"\n]{2,}"|'[^'\n]{2,}'""")

    // Alle Muster anwenden. geheimnisse: gespeicherte Zugaenge und Namen (genaue Treffer, laengste zuerst).
    fun anwenden(text: String, geheimnisse: Collection<String> = emptyList()): String {
        var t = text
        // Lange Werte als Teilstring, kurze (Vornamen) nur als ganzes Wort, damit "Max" nicht in "maximal" zuschlaegt
        for (g in geheimnisse.filter { it.length >= 3 }.sortedByDescending { it.length }) {
            t = if (g.length >= 6) t.replace(g, GEHEIM, ignoreCase = true)
            else Regex("(?i)(?<![\\p{L}\\p{N}])" + Regex.escape(g) + "(?![\\p{L}\\p{N}])").replace(t, GEHEIM)
        }
        t = SCHEMA_ZUGANG.replace(t) { it.groupValues[1] }
        t = ADRESSE_ABFRAGE.replace(t) { it.groupValues[1] + "?" + ENTFERNT }
        t = PARAMETER.replace(t) { it.groupValues[1] + "=" + ENTFERNT }
        t = TRAEGER.replace(t) { it.groupValues[1] + " " + ENTFERNT }
        t = KOPFZEILE.replace(t) { it.groupValues[1] + "=" + ENTFERNT }
        t = JWT.replace(t, ENTFERNT)
        t = MAILADRESSE.replace(t, MAIL)
        t = PFAD_WINDOWS.replace(t) { it.groupValues[1] + NUTZER }
        t = PFAD_UNIX.replace(t) { it.groupValues[1] + NUTZER }
        t = IPV4.replace(t, IP)
        t = IPV6_VOLL.replace(t, IP)
        t = IPV6_KURZ.replace(t, IP)
        t = HEX_LANG.replace(t, ENTFERNT)
        t = TOKEN_LANG.replace(t) { m -> if (m.value.any { it.isDigit() } && m.value.any { it.isLetter() }) ENTFERNT else m.value }
        t = BETRAG_VOR.replace(t, BETRAG)
        t = BETRAG_NACH.replace(t, BETRAG)
        return t
    }

    // Meldung einer Ausnahme: zusaetzlich zu den Mustern fliegt jeder Text in Anfuehrungszeichen heraus (dort stehen
    // Eingaben, Namen und Werte, etwa bei einem Zahlenfehler), und die Laenge ist begrenzt.
    fun ausnahmeMeldung(meldung: String?, geheimnisse: Collection<String> = emptyList(), hoechstens: Int = 160): String {
        val m = meldung?.replace('\n', ' ')?.replace('\r', ' ').orEmpty()
        return anwenden(ZITAT.replace(m) { "\"$TEXT\"" }, geheimnisse).take(hoechstens)
    }
}
