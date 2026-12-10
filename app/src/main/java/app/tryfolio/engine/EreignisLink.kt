package app.tryfolio.engine

// Links zu einem Ereignis einer Aktie (Quartalszahlen, Hauptversammlung, Kapitalmarkttag): die Investor-Relations-Seite der
// Firma, sonst ihre Webseite, bei US-Werten dazu die Meldungen bei der SEC. Es werden nur Adressen genutzt, die die Datenquelle
// der Firma nennt: keine geratenen Webcast-Adressen, keine Suchmaschinen.
object EreignisLink {

    enum class Art { IR, FIRMA, SEC }

    class Link(val art: Art, val adresse: String, val host: String)

    // Adresse aus einer Quelle: nur http und https, ohne Leerzeichen, mit einem Rechnernamen mit Punkt. Ohne Schema gilt https,
    // aus http wird https (Browser warnen sonst vor einer unsicheren Seite; die Quellen nennen oft noch alte http-Adressen).
    fun adresse(roh: String?): String? {
        val t = roh?.trim().orEmpty()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        val a = when {
            t.startsWith("https://", true) -> t
            t.startsWith("http://", true) -> "https://" + t.substring(7)
            t.contains("://") || t.contains(':') -> return null
            else -> "https://$t"
        }
        val h = host(a) ?: return null
        return if (h.contains('.') && h.all { it.isLetterOrDigit() || it == '.' || it == '-' }) a else null
    }

    // Rechnername einer Adresse ohne „www.“, klein geschrieben.
    fun host(adresse: String): String? =
        adresse.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
            .removePrefix("www.").lowercase().takeIf { it.isNotBlank() }

    // Firmenseite der SEC (alle Meldungen) zu einer CIK.
    fun secAdresse(cik: String): String =
        "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=" + cik.trimStart('0').padStart(10, '0') + "&type=&dateb=&owner=include&count=40"

    // Alte Investor-Relations-Rechner, die es nur noch ohne gueltiges Zertifikat gibt (zum Beispiel phx.corporate-ir.net bei
    // NVIDIA): sie laden nicht mehr, dann gilt die Firmenwebseite.
    fun veralteterIrHost(host: String): Boolean = host == "corporate-ir.net" || host.endsWith(".corporate-ir.net")

    // Adresse einer Investor-Relations-Seite: Rechnername mit investor, investors oder ir vorn, oder ein erster Pfadteil wie
    // /investors oder /investor-relations. Eine Startseite zaehlt nicht.
    fun istIrAdresse(adresse: String): Boolean {
        val h = host(adresse) ?: return false
        if (h.substringBefore('.') in setOf("investor", "investors", "ir")) return true
        val pfad = adresse.substringAfter("://", "").substringAfter('/', "").substringBefore('?').substringBefore('#').trim('/').substringBefore('/').lowercase()
        return pfad == "ir" || Regex("^investors?([-_]relations)?$").matches(pfad)
    }

    // Reihenfolge: Investor-Relations-Seite, sonst Firmenwebseite, sonst nichts; bei bekannter CIK zusaetzlich die SEC.
    // wikidata: Webseite aus dem Eintrag der Firma bei Wikidata (P856), nur wenn die Quelle der Firma keine nennt. Eine Webseite,
    // die eindeutig eine Investor-Relations-Seite ist, steht als solche da, jede andere als Firmenwebseite.
    fun links(irWebsite: String?, website: String?, cik: String?, wikidata: String? = null): List<Link> {
        val aus = ArrayList<Link>()
        fun brauchbar(a: String?) = adresse(a)?.takeIf { host(it)?.let(::veralteterIrHost) != true }
        val web = adresse(website)
        val wd = adresse(wikidata)
        val ir = brauchbar(irWebsite) ?: listOfNotNull(web, wd).firstOrNull { istIrAdresse(it) && brauchbar(it) != null }
        val firma = web ?: wd
        if (ir != null) aus += Link(Art.IR, ir, host(ir)!!)
        else if (firma != null) aus += Link(Art.FIRMA, firma, host(firma)!!)
        val c = cik?.trim()?.trimStart('0').orEmpty()
        if (c.isNotEmpty() && c.all { it.isDigit() } && c.length <= 10) aus += Link(Art.SEC, secAdresse(c), "sec.gov")
        return aus
    }
}
