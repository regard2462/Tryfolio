package app.tryfolio.engine

// Links to an event of a stock (quarterly figures, annual general meeting, capital markets day): the company's investor relations page,
// otherwise its website, for US securities additionally the filings at the SEC. Only addresses the company's data source
// names are used: no guessed webcast addresses, no search engines.
object EreignisLink {

    enum class Art { IR, FIRMA, SEC }

    class Link(val art: Art, val adresse: String, val host: String)

    // Address from a source: only http and https, without spaces, with a host name containing a dot. Without scheme https applies,
    // http becomes https (browsers otherwise warn of an insecure page; the sources often still name old http addresses).
    fun addressFrom(roh: String?): String? {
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

    // Host name of an address without „www.“, lowercase.
    fun host(adresse: String): String? =
        adresse.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
            .removePrefix("www.").lowercase().takeIf { it.isNotBlank() }

    // SEC company page (all filings) for a CIK.
    fun secUrl(cik: String): String =
        "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=" + cik.trimStart('0').padStart(10, '0') + "&type=&dateb=&owner=include&count=40"

    // Old investor relations hosts that now only exist without a valid certificate (for example phx.corporate-ir.net at
    // NVIDIA): they no longer load, then the company website applies.
    fun isOutdatedIrHost(host: String): Boolean = host == "corporate-ir.net" || host.endsWith(".corporate-ir.net")

    // Address of an investor relations page: host name with investor, investors or ir in front, or a first path part like
    // /investors or /investor-relations. A home page does not count.
    fun isIrAddress(adresse: String): Boolean {
        val h = host(adresse) ?: return false
        if (h.substringBefore('.') in setOf("investor", "investors", "ir")) return true
        val pfad = adresse.substringAfter("://", "").substringAfter('/', "").substringBefore('?').substringBefore('#').trim('/').substringBefore('/').lowercase()
        return pfad == "ir" || Regex("^investors?([-_]relations)?$").matches(pfad)
    }

    // Order: investor relations page, otherwise company website, otherwise nothing; with a known CIK additionally the SEC.
    // wikidata: website from the company's entry at Wikidata (P856), only if the company's source names none. A website
    // that is clearly an investor relations page is listed as such, every other one as company website.
    fun links(irWebsite: String?, website: String?, cik: String?, wikidata: String? = null): List<Link> {
        val aus = ArrayList<Link>()
        fun usableUrl(a: String?) = addressFrom(a)?.takeIf { host(it)?.let(::isOutdatedIrHost) != true }
        val web = addressFrom(website)
        val wd = addressFrom(wikidata)
        val ir = usableUrl(irWebsite) ?: listOfNotNull(web, wd).firstOrNull { isIrAddress(it) && usableUrl(it) != null }
        val firma = web ?: wd
        if (ir != null) aus += Link(Art.IR, ir, host(ir)!!)
        else if (firma != null) aus += Link(Art.FIRMA, firma, host(firma)!!)
        val c = cik?.trim()?.trimStart('0').orEmpty()
        if (c.isNotEmpty() && c.all { it.isDigit() } && c.length <= 10) aus += Link(Art.SEC, secUrl(c), "sec.gov")
        return aus
    }
}
