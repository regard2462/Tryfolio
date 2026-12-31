package app.tryfolio.engine

// Rejected article page in the built-in web view: status 0 stands for a load error of the main document
// (no network, timeout, certificate), from 400 for the page's response.
object SeitenFehler {
    enum class Art { ABGELEHNT, WEG, ZU_OFT, NICHT_ERREICHBAR, LADEFEHLER }

    fun kindFor(status: Int): Art? = when (status) {
        0 -> Art.LADEFEHLER
        404, 410 -> Art.WEG
        429 -> Art.ZU_OFT
        in 500..599 -> Art.NICHT_ERREICHBAR
        in 400..499 -> Art.ABGELEHNT
        else -> null
    }

    // An error of Google News's intermediate pages does not count as the newspaper's answer: only a load error reports there.
    fun reportIt(status: Int, adresse: String?): Boolean {
        if (kindFor(status) == null) return false
        return status == 0 || !Lesemodus.isInterstitial(adresse)
    }

    // Second line only for 403.
    fun showsVpnLine(status: Int): Boolean = status == 403
}
