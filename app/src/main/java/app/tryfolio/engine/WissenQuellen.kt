package app.tryfolio.engine

// Sources from the lessons of the finance knowledge section (0.68), reported by the page.
object WissenQuellen {

    // Only valid web addresses (http or https with host name), otherwise null.
    fun addressFrom(link: String?): String? {
        val t = link?.trim() ?: return null
        if (t.length > 2000 || t.any { it.isWhitespace() }) return null
        val klein = t.lowercase()
        if (!klein.startsWith("http://") && !klein.startsWith("https://")) return null
        val host = t.substring(t.indexOf("://") + 3).takeWhile { it != '/' && it != '?' && it != '#' }
        if (!host.contains('.') || host.startsWith(".") || host.endsWith(".")) return null
        return t
    }

    // Host name in lower case without www. and port, empty without a host name.
    fun fundProvider(link: String): String {
        val i = link.indexOf("://")
        if (i < 0) return ""
        val rest = link.substring(i + 3)
        return rest.takeWhile { it != '/' && it != '?' && it != '#' && it != ':' }.lowercase().removePrefix("www.")
    }

    // Title on one line and at most 300 characters, cut at a word boundary.
    fun titleOf(t: String?): String {
        val s = (t ?: "").replace(Regex("\\s+"), " ").trim()
        if (s.length <= 300) return s
        val ende = if (s[300] == ' ') 300 else s.substring(0, 300).lastIndexOf(' ').let { if (it > 0) it else 300 }
        return s.substring(0, ende).trimEnd()
    }
}
