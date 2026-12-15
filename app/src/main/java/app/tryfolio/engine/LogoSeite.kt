package app.tryfolio.engine

// Logos aus der eigenen Webseite des Unternehmens (0.86 Nachbesserung). Wikidata kennt nicht zu jeder Firma ein Logo, und
// Fonds haben dort gar keinen Eintrag. Dann hilft die Startseite: Sie nennt in ihrem Kopf die Symbole der Seite
// (apple-touch-icon, icon mit Groessenangabe). Rein rechnerisch, ohne Netz und Oberflaeche.
object LogoSeite {
    class Anbieter(val name: String, val seite: String, val praefixe: List<String>)

    // Fondsanbieter: Katalogname (Feld "a") oder Anfang des Fondsnamens. Seite ist die Startseite des Anbieters.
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

    // Anbieter nach Katalogeintrag (zuerst) oder Anfang des Fondsnamens; null bei allen anderen
    fun anbieter(fondsName: String, katalog: String = ""): Anbieter? {
        fun nach(t: String): Anbieter? {
            val s = t.trim().lowercase()
            if (s.isEmpty()) return null
            return ANBIETER.firstOrNull { a -> a.praefixe.any { s.startsWith(it) } }
        }
        return nach(katalog) ?: nach(fondsName)
    }

    class Ikone(val url: String, val kante: Int)

    // Kleinste Kante, ab der ein Symbol der Seite als Logo taugt (die Anzeige prueft ihre eigene Schwelle noch einmal)
    const val MIN_KANTE = 64

    // Hoechstens so viel Text der Seite wird gelesen (Kopf und Beginn des Rumpfes), nie ganze Seiten
    const val MAX_HTML = 150_000

    private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private fun attr(tag: String, name: String): String? =
        Regex("\\b" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag)
            ?.let { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } }

    // Logo im Kopf der Seite als Bild (<img> mit "logo" im Dateinamen oder in der Beschreibung), wenn kein Symbol taugt. Nur von der
    // eigenen Domain, nur https, erst das erste Bild; weisse, Fuss- und Partnerbilder zaehlen nicht. erwartet: Namensteile (Kleinschreibung),
    // von denen einer im Bild stehen muss, damit nicht das Logo eines Partners genommen wird (leer: jedes).
    fun kopfLogo(html: String, seite: String, erwartet: List<String> = emptyList()): Ikone? {
        val eigen = stammDomain(host(seite))
        val kopf = html.take(MAX_HTML)
        for (m in Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE).findAllSparsam(kopf)) {
            val tag = m.value
            val src = attr(tag, "src") ?: continue
            val alt = (attr(tag, "alt") ?: "").lowercase()
            val pfad = src.lowercase().substringBefore('?')
            val datei = pfad.substringAfterLast('/')
            if ("logo" !in datei && "logo" !in alt) continue
            if (listOf("white", "weiss", "footer", "partner", "client", "invert", "mono", "sprite").any { it in datei || it in alt }) continue
            if (erwartet.isNotEmpty() && erwartet.none { it in datei || it in alt }) continue
            if (!(pfad.endsWith(".svg") || pfad.endsWith(".png") || pfad.endsWith(".webp"))) continue
            val url = aufloesen(src, seite) ?: continue
            if (stammDomain(host(url)) != eigen) continue
            return Ikone(url, if (pfad.endsWith(".svg")) 256 else 128)
        }
        return null
    }

    // Haupt-Domain (die letzten zwei Namensteile, bei dreiteiligen Endungen wie co.uk drei)
    internal fun stammDomain(host: String): String {
        val teile = host.lowercase().removePrefix("www.").split('.')
        if (teile.size <= 2) return teile.joinToString(".")
        val zweiteEbene = setOf("co", "com", "org", "net", "gov", "ac")
        val n = if (teile[teile.size - 2] in zweiteEbene && teile.last().length == 2) 3 else 2
        return teile.takeLast(n).joinToString(".")
    }

    private fun host(url: String) = url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore(':')

    // Adresse eines href gegen die Seite aufgeloest; nur https
    internal fun aufloesen(href: String, seite: String): String? {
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

    // Symbole im Kopf der Seite, nur von der eigenen Domain, groesstes zuerst. Ohne Groessenangabe zaehlt ein apple-touch-icon
    // als 180 Pixel, ein anderes Symbol als zu klein. SVG und Bilder in Base64 bleiben aussen vor.
    fun ikonen(html: String, seite: String): List<Ikone> {
        val eigen = stammDomain(host(seite))
        val aus = ArrayList<Ikone>()
        for (m in LINK.findAllSparsam(html.take(MAX_HTML))) {
            val tag = m.value
            val rel = attr(tag, "rel")?.lowercase() ?: continue
            if ("mask-icon" in rel || !rel.split(Regex("\\s+")).any { it == "icon" || it == "apple-touch-icon" || it == "apple-touch-icon-precomposed" }) continue
            val url = aufloesen(attr(tag, "href") ?: continue, seite) ?: continue
            if (stammDomain(host(url)) != eigen) continue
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
