package app.tryfolio.engine

// Fetch of a Flex report via the Flex Web Service of Interactive Brokers (version 3) in two steps:
// SendRequest returns a reference number, GetStatement the report. While the report is being generated, the
// service answers with an error number (1019 and related); the fetch then waits and asks again.
// Limits of the service per token: one request per second, ten per minute. The pacing stays below that.
// Token and query number appear only in the address to the broker's host and in no message.
// holen: response text or null without response. uhr and warten are replaceable for tests.
class FlexAbruf(
    private val holen: suspend (String) -> String?,
    private val uhr: () -> Long,
    private val warten: suspend (Long) -> Unit,
) {
    sealed interface Ergebnis {
        data class Ok(val xml: String) : Ergebnis
        // code: error number of the service, 0 without.
        data class Fehler(val art: FlexBericht.Fehlerart, val code: Int) : Ergebnis
        // no response or an unreadable one.
        data object KeineAntwort : Ergebnis
        // token or query number do not have the expected form; nothing was sent out.
        data object Eingabe : Ergebnis
    }

    // times of the last requests, for pacing.
    private val gesendet = ArrayDeque<Long>()

    // milliseconds until the next permitted request.
    internal fun pause(jetzt: Long): Long {
        while (gesendet.isNotEmpty() && jetzt - gesendet.first() >= FENSTER_MS) gesendet.removeFirst()
        var p = 0L
        gesendet.lastOrNull()?.let { p = maxOf(p, it + ABSTAND_MS - jetzt) }
        if (gesendet.size >= JE_FENSTER) p = maxOf(p, gesendet.first() + FENSTER_MS - jetzt)
        return p.coerceAtLeast(0L)
    }

    private suspend fun buildRequest(url: String): String? {
        if (!allowed(url)) return null
        val p = pause(uhr())
        if (p > 0) warten(p)
        gesendet.addLast(uhr())
        return holen(url)
    }

    suspend fun reportOf(token: String, abfrage: String): Ergebnis {
        val t = token.trim()
        val q = abfrage.trim()
        if (!TOKEN.matches(t) || !NUMMER.matches(q)) return Ergebnis.Eingabe

        // step 1: request the report
        var auftrag: FlexBericht.Antwort? = null
        for (versuch in 0..SENDEN_WIEDERHOLEN.size) {
            val text = buildRequest("$BASIS/SendRequest?t=$t&q=$q&v=3") ?: return Ergebnis.KeineAntwort
            val a = FlexBericht.answerFor(text) ?: return Ergebnis.KeineAntwort
            if (a.ok) { auftrag = a; break }
            val art = FlexBericht.errorKind(a.fehler)
            if (art != FlexBericht.Fehlerart.WARTEN || versuch == SENDEN_WIEDERHOLEN.size) return Ergebnis.Fehler(art, a.fehler)
            warten(SENDEN_WIEDERHOLEN[versuch])
        }
        val erhalten = auftrag ?: return Ergebnis.KeineAntwort
        val referenz = erhalten.referenz.takeIf { NUMMER.matches(it) } ?: return Ergebnis.KeineAntwort
        // the service names the address for pickup; it is valid only if it is at the broker
        val abholen = erhalten.adresse.takeIf { allowed(it) && '?' !in it && it.endsWith("/GetStatement") } ?: "$BASIS/GetStatement"

        // step 2: pick up, with growing pauses while the report is being generated
        var letzter = 0
        for (pause in ABHOLEN_PAUSEN) {
            warten(pause)
            val text = buildRequest("$abholen?t=$t&q=$referenz&v=3") ?: return Ergebnis.KeineAntwort
            val a = FlexBericht.answerFor(text)
            if (a == null) return if ("<FlexQueryResponse" in text || "<FlexStatement " in text) Ergebnis.Ok(text) else Ergebnis.KeineAntwort
            val art = FlexBericht.errorKind(a.fehler)
            if (art != FlexBericht.Fehlerart.WARTEN) return Ergebnis.Fehler(art, a.fehler)
            letzter = a.fehler
        }
        return Ergebnis.Fehler(FlexBericht.Fehlerart.WARTEN, letzter)
    }

    companion object {
        const val RECHNER = "ndcdyn.interactivebrokers.com"
        private const val BASIS = "https://$RECHNER/AccountManagement/FlexWebService"
        private const val DOMAIN = "interactivebrokers.com"

        // below the limits of the service (1 per second, 10 per minute)
        private const val ABSTAND_MS = 1_500L
        private const val FENSTER_MS = 60_000L
        private const val JE_FENSTER = 8
        private val SENDEN_WIEDERHOLEN = listOf(6_000L, 12_000L)
        private val ABHOLEN_PAUSEN = listOf(3_000L, 5_000L, 8_000L, 12_000L, 15_000L)

        private val TOKEN = Regex("^[A-Za-z0-9]{6,120}$")
        private val NUMMER = Regex("^[A-Za-z0-9]{1,40}$")

        fun isTokenValid(s: String): Boolean = TOKEN.matches(s.trim())
        fun isQueryNumberValid(s: String): Boolean = NUMMER.matches(s.trim())

        // only https to a host of the broker, without user info part and without port.
        fun allowed(url: String): Boolean {
            if (!url.startsWith("https://")) return false
            val host = url.removePrefix("https://").substringBefore('/').substringBefore('?').substringBefore('#').lowercase()
            if (host.isEmpty() || '@' in host || ':' in host || '\\' in host || host.any { it.isWhitespace() }) return false
            return host == DOMAIN || host.endsWith(".$DOMAIN")
        }
    }
}
