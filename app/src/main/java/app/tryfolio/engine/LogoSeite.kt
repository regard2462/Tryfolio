package app.tryfolio.engine

// Logos from the company's own website (0.86 rework). Wikidata does not know a logo for every company, and
// funds have no entry there at all. Then the home page helps: its head names the page's icons
// (apple-touch-icon, icon with size). Purely computational, without network and UI.
object LogoSeite {
    class Anbieter(val name: String, val seite: String, val praefixe: List<String>)

    // Fund providers: catalogue name (field "a") or beginning of the fund name. Seite is the provider's home page.
    private val ANBIETER = listOf(
        Anbieter("iShares", "https://www.ishares.com/", listOf("ishares")),
        Anbieter("Vanguard", "https://www.vanguard.com/", listOf("vanguard")),
        Anbieter("Xtrackers", "https://www.dws.com/", listOf("xtrackers", "dws")),
        Anbieter("Amundi", "https://www.amundi.com/", listOf("amundi", "lyxor", "comstage")),
        Anbieter("SPDR", "https://www.ssga.com/", listOf("spdr", "state street")),
        Anbieter("Invesco", "https://www.invesco.com/", listOf("invesco")),
        Anbieter("VanEck", "https://www.vaneck.com/", listOf("vaneck", "van eck")),
        Anbieter("Deka", "https://www.deka.de/", listOf("deka")),
        Anbieter("WisdomTree", "https://www.wisdomtree.com/", listOf("wisdomtree")),
        Anbieter("L&G", "https://www.lgim.com/", listOf("l&g", "legal & general")),
        Anbieter("Franklin Templeton", "https://www.franklintempleton.com/", listOf("franklin")),
        Anbieter("HANetf", "https://hanetf.com/", listOf("hanetf")),
        Anbieter("UBS", "https://www.ubs.com/", listOf("ubs")),
        Anbieter("Sprott", "https://sprott.com/", listOf("sprott")),
        Anbieter("Global X", "https://www.globalxetfs.com/", listOf("global x")),
        Anbieter("ARK", "https://www.ark-funds.com/", listOf("ark ", "ark invest")),
        Anbieter("ProShares", "https://www.proshares.com/", listOf("proshares")),
        Anbieter("First Trust", "https://www.ftportfolios.com/", listOf("first trust")),
        Anbieter("JPMorgan", "https://am.jpmorgan.com/", listOf("jpmorgan", "jp morgan")),
        Anbieter("HSBC", "https://www.assetmanagement.hsbc.com/", listOf("hsbc")),
        Anbieter("Fidelity", "https://www.fidelity.com/", listOf("fidelity")),
        Anbieter("BNP Paribas", "https://easy.bnpparibas-am.com/", listOf("bnp paribas", "bnpp")),
        Anbieter("Schwab", "https://www.schwabassetmanagement.com/", listOf("schwab")),
        Anbieter("PIMCO", "https://www.pimco.com/", listOf("pimco")),
        Anbieter("Tabula", "https://www.tabulaim.com/", listOf("tabula")),
        Anbieter("Ossiam", "https://www.ossiam.com/", listOf("ossiam")),
        Anbieter("Leverage Shares", "https://www.leverageshares.com/", listOf("leverage shares")),
        Anbieter("GraniteShares", "https://graniteshares.com/", listOf("graniteshares")),
        Anbieter("Roundhill", "https://www.roundhillinvestments.com/", listOf("roundhill")),
        Anbieter("Direxion", "https://www.direxion.com/", listOf("direxion")),
        Anbieter("KraneShares", "https://kraneshares.com/", listOf("kraneshares")),
        Anbieter("21Shares", "https://21shares.com/", listOf("21shares")),
        Anbieter("Goldman Sachs", "https://am.gs.com/", listOf("goldman sachs")),
        Anbieter("Candriam", "https://www.candriam.com/", listOf("candriam")),
        Anbieter("abrdn", "https://www.abrdn.com/", listOf("abrdn", "aberdeen")),
        Anbieter("Vontobel", "https://www.vontobel.com/", listOf("vontobel")),
    )

    // Provider by catalogue entry (first) or beginning of the fund name; null for all others
    fun fundProvider(fondsName: String, katalog: String = ""): Anbieter? {
        fun nach(t: String): Anbieter? {
            val s = t.trim().lowercase()
            if (s.isEmpty()) return null
            return ANBIETER.firstOrNull { a -> a.praefixe.any { s.startsWith(it) } }
        }
        return nach(katalog) ?: nach(fondsName)
    }

    class Ikone(val url: String, val kante: Int)

    // Smallest edge from which a page icon is usable as a logo (the display checks its own threshold once more)
    const val MIN_KANTE = 64

    // At most this much text of the page is read (head and start of the body), never whole pages
    const val MAX_HTML = 150_000

    private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private fun attr(tag: String, name: String): String? =
        Regex("\\b" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag)
            ?.let { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } }

    // Logo in the page header as an image (<img> with "logo" in the file name or in the description) if no icon is usable. Only from the
    // own domain, only https, only the first image; white, footer and partner images do not count. erwartet: name parts (lowercase),
    // one of which must be in the image, so that a partner's logo is not taken (empty: any).
    fun headerLogo(html: String, seite: String, erwartet: List<String> = emptyList()): Ikone? {
        val eigen = rootDomain(host(seite))
        val kopf = html.take(MAX_HTML)
        for (m in Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE).findAllSparingly(kopf)) {
            val tag = m.value
            val src = attr(tag, "src") ?: continue
            val alt = (attr(tag, "alt") ?: "").lowercase()
            val pfad = src.lowercase().substringBefore('?')
            val datei = pfad.substringAfterLast('/')
            if ("logo" !in datei && "logo" !in alt) continue
            if (listOf("white", "weiss", "footer", "partner", "client", "invert", "mono", "sprite").any { it in datei || it in alt }) continue
            if (erwartet.isNotEmpty() && erwartet.none { it in datei || it in alt }) continue
            if (!(pfad.endsWith(".svg") || pfad.endsWith(".png") || pfad.endsWith(".webp"))) continue
            val url = resolveUrl(src, seite) ?: continue
            if (rootDomain(host(url)) != eigen) continue
            return Ikone(url, if (pfad.endsWith(".svg")) 256 else 128)
        }
        return null
    }

    // Main domain (the last two name parts, three for three-part endings like co.uk)
    internal fun rootDomain(host: String): String {
        val teile = host.lowercase().removePrefix("www.").split('.')
        if (teile.size <= 2) return teile.joinToString(".")
        val zweiteEbene = setOf("co", "com", "org", "net", "gov", "ac")
        val n = if (teile[teile.size - 2] in zweiteEbene && teile.last().length == 2) 3 else 2
        return teile.takeLast(n).joinToString(".")
    }

    private fun host(url: String) = url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore(':')

    // Address of an href resolved against the page; https only
    internal fun resolveUrl(href: String, seite: String): String? {
        val h = href.trim().replace("&amp;", "&")
        val url = when {
            h.startsWith("https://") -> h
            h.startsWith("//") -> "https:$h"
            h.startsWith("http://") || h.contains("://") || h.startsWith("data:") -> return null
            h.startsWith("/") -> "https://" + host(seite) + h
            else -> {
                val ordner = seite.substringBefore('?').substringBeforeLast('/', "https://" + host(seite))
                (if (ordner.length <= "https://".length) "https://" + host(seite) else ordner) + "/" + h
            }
        }
        return url.takeIf { host(it).isNotEmpty() }
    }

    // Icons in the page head, only from the own domain, largest first. Without a size an apple-touch-icon
    // counts as 180 pixels, another icon as too small. SVG and images in Base64 are left out.
    fun pageIcons(html: String, seite: String): List<Ikone> {
        val eigen = rootDomain(host(seite))
        val aus = ArrayList<Ikone>()
        for (m in LINK.findAllSparingly(html.take(MAX_HTML))) {
            val tag = m.value
            val rel = attr(tag, "rel")?.lowercase() ?: continue
            if ("mask-icon" in rel || !rel.split(Regex("\\s+")).any { it == "icon" || it == "apple-touch-icon" || it == "apple-touch-icon-precomposed" }) continue
            val url = resolveUrl(attr(tag, "href") ?: continue, seite) ?: continue
            if (rootDomain(host(url)) != eigen) continue
            val pfad = url.substringBefore('?').lowercase()
            if (pfad.endsWith(".svg") || (attr(tag, "type") ?: "").contains("svg", true)) continue
            val apple = "apple-touch-icon" in rel
            val groesse = attr(tag, "sizes")?.lowercase()?.split(Regex("\\s+"))?.mapNotNull { it.substringBefore('x').toIntOrNull() }?.maxOrNull()
            val kante = groesse ?: if (apple) 180 else 0
            if (kante >= MIN_KANTE) aus += Ikone(url, kante)
        }
        return aus.distinctBy { it.url }.sortedByDescending { it.kante }
    }
}
