package app.tryfolio.engine

// Helper functions for the self-fetch of the sources (since 5.93): check whether a file fits the source, determine the
// file name from Content-Disposition or URL, decode data: addresses and read the downloads folder from
// the XDG configuration. Pure functions, shared by Android and desktop.

object SelbstabrufDatei {

    // Suffixes of partial files that the browser is still writing
    private val TEILDATEI = listOf(".crdownload", ".part", ".tmp", ".download")

    // Does the name fit the source? Lowercased extension in endungen, muster (if set) must be contained in the name.
    // The browser's partial files and hidden files never count.
    fun fitsTo(name: String, endungen: List<String>, muster: String): Boolean {
        if (name.isEmpty() || name.startsWith(".")) return false
        val klein = name.lowercase()
        if (TEILDATEI.any { klein.endsWith(it) }) return false
        val endung = klein.substringAfterLast('.', "")
        if (endung.isEmpty() || endung !in endungen) return false
        return muster.isEmpty() || Regex(muster, RegexOption.IGNORE_CASE).containsMatchIn(name)
    }

    // A file is only read once its size was equal and not zero in two rounds.
    fun isStableSize(vorher: Long?, jetzt: Long): Boolean = vorher != null && vorher == jetzt && jetzt > 0

    // File name from Content-Disposition (first filename*=UTF-8''.., otherwise filename=..) or the last
    // path segment of the URL. data: and blob: have no path, then the file is called download.
    fun fileNameFor(inhalt: String?, url: String): String {
        var name = ""
        if (inhalt != null) {
            val dekodiert = Regex("(?i)filename\\*=\\s*[^;]*?UTF-8''([^;]+)").find(inhalt)?.groupValues?.get(1)
            if (dekodiert != null) name = decodeIt(dekodiert)
            else name = Regex("(?i)filename\\s*=\\s*\"?([^\";]+)\"?").find(inhalt)?.groupValues?.get(1).orEmpty().trim()
        }
        if (name.isBlank()) {
            val klein = url.lowercase()
            if (!klein.startsWith("data:") && !klein.startsWith("blob:")) {
                name = decodeIt(url.substringBefore('?').substringBefore('#').substringAfterLast('/'))
            }
        }
        val sauber = name.trim().ifBlank { "download" }
        return if (sauber.length <= 120) sauber else sauber.take(120)
    }

    // Bytes of a data: address. Base64 only if the header says so; otherwise percent decoding byte by byte (ISO-8859-1
    // stays 1:1). null for a wrong address or empty data.
    fun dataUrl(url: String): ByteArray? {
        if (!url.startsWith("data:", true)) return null
        val komma = url.indexOf(',')
        if (komma < 0) return null
        val kopf = url.substring(5, komma).lowercase()
        val rest = url.substring(komma + 1)
        val bytes = if (kopf.contains(";base64")) {
            runCatching { java.util.Base64.getMimeDecoder().decode(rest) }.getOrNull()
        } else {
            runCatching { java.net.URLDecoder.decode(rest.replace("+", "%2B"), "ISO-8859-1").toByteArray(Charsets.ISO_8859_1) }.getOrNull()
        }
        return bytes?.takeIf { it.isNotEmpty() }
    }

    // Value of XDG_DOWNLOAD_DIR from user-dirs.dirs, $HOME replaced; null without the line or without a value.
    fun downloadFolderFromXdg(inhalt: String, heim: String): String? {
        val zeile = Regex("(?m)^\\s*XDG_DOWNLOAD_DIR\\s*=\\s*\"?([^\"\\n]+)\"?\\s*$").find(inhalt) ?: return null
        val wert = zeile.groupValues[1].trim().replace("\$HOME", heim).trim()
        return wert.ifEmpty { null }
    }

    // Percent-decode; a plus stays a plus (first make %2B of it, otherwise URLDecoder turns it into a space).
    private fun decodeIt(text: String): String =
        runCatching { java.net.URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)
}
