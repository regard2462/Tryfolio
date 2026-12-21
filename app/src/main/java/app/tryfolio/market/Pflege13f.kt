package app.tryfolio.market

// [0.81] Fetch holdings (13F) from the SEC: one computation rule for the search for funds (new) and the maintenance of the shipped
// funds (update). The evaluation of the filing is in Edgar13f (tabelle, cappedQuarter, kappung); tools/sec/investoren_holen.py
// computes the same way (test with a sample filing). All fetches go through holen (AppState: SEC identifier, source management,
// pauses after 429), at intervals of at least Datenstand13f.MIN_ABSTAND_MS. Without network or on a refusal (403, 429) the
// run aborts.
class Pflege13f(
    private val holen: suspend (url: String, max: Int) -> Daten.Abruf,
    private val kuerzel: (String) -> String?,
    private val warten: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val jetzt: () -> Long = { System.currentTimeMillis() },
    // Shared pacing of all fetches of this kind (search and maintenance never run faster than two fetches per second)
    private val takt: app.tryfolio.engine.Datenstand13f.Takt = app.tryfolio.engine.Datenstand13f.Takt(),
) {
    enum class Lage { OK, KEIN_NETZ, GESPERRT, FEHLER }

    sealed class Ergebnis {
        // New state of the investor
        class Neu(val investor: Investoren.Investor) : Ergebnis()
        // Nothing newer at the SEC (or no readable table): state stays
        object Aktuell : Ergebnis()
        // Fetch failed; for KEIN_NETZ and GESPERRT the run should end
        class Misslungen(val lage: Lage) : Ergebnis()
    }

    @Volatile var abrufe = 0
        private set

    // Situation after the last fetch (GESPERRT stays until a new run begins)
    @Volatile var lage = Lage.OK
        private set

    private suspend fun text(url: String, max: Int): String? {
        takt.nextOne(jetzt()).let { if (it > 0) warten(it) }
        abrufe++
        val a = runCatching { holen(url, max) }.getOrNull() ?: Daten.Abruf(0, null)
        when {
            a.code == 403 || a.code == 429 -> lage = Lage.GESPERRT
            a.code == 0 -> lage = Lage.KEIN_NETZ
            a.code !in 200..299 -> if (lage == Lage.OK) lage = Lage.FEHLER
        }
        return if (a.code in 200..299) a.text else null
    }

    private fun failedResult(): Ergebnis = Ergebnis.Misslungen(if (lage == Lage.OK) Lage.FEHLER else lage)

    // Table of a filing; null on fetch error, empty list without positions (placeholder row).
    private suspend fun tableOf(cik: String, m: Edgar13f.Meldung, referenz: List<Investoren.Position>): List<Investoren.Position>? {
        val index = text(SecInsider.filingDirectoryUrl(cik, m.accession), 1_000_000) ?: return null
        val datei = Edgar13f.tableFileName(index) ?: return null
        val xml = text(SecInsider.filingArchiveUrl(cik, m.accession, datei), 16_000_000) ?: return null
        return Edgar13f.tableOf(xml, m.stichtag, kuerzel, referenz)
    }

    // [0.88 Welle 1] Amendments 13F-HR/A for the same reference date, filed after the first filing (at most three, oldest first):
    // each is read briefly once (main document, one request), for NEW HOLDINGS also the table. Result: the positions including those
    // reported later and the day of the last processed amendment (otherwise the day of the first filing). On an error reading ends,
    // the day then stays that of the first filing and the amendment is tried again on the next run.
    private suspend fun withAmendments(
        cik: String, m: Edgar13f.Meldung, alle: List<Edgar13f.Meldung>, voll: List<Investoren.Position>,
    ): Pair<List<Investoren.Position>, String> {
        var positionen = voll
        var tag = m.eingang
        for (n in alle.filter { it.stichtag == m.stichtag && it.eingang >= m.eingang }.take(3)) {
            val kopf = text(SecInsider.filingArchiveUrl(cik, n.accession, "primary_doc.xml"), 400_000) ?: break
            if (Edgar13f.amendmentType(kopf) == "NEW HOLDINGS") {
                val zusatz = tableOf(cik, n, positionen) ?: break
                positionen = Edgar13f.withAmendment(positionen, zusatz)
            }
            tag = maxOf(tag, n.eingang)
        }
        return positionen to tag
    }

    // Renews an investor: the latest SEC filing, if it is newer than the stored state (reference date or filed
    // later). Two quarters remain (new and previously latest); for truncated investors the previous quarter additionally carries the
    // positions that are among the largest in the new quarter.
    suspend fun refreshIt(bisher: Investoren.Investor): Ergebnis {
        if (bisher.id in Edgar13f.GESCHUETZT) return Ergebnis.Aktuell
        lage = Lage.OK
        val subs = text(Investoren.secUrl(bisher.cik), 4_000_000) ?: return failedResult()
        val liste = Edgar13f.messagesOf(subs)
        val neu = liste.firstOrNull() ?: return Ergebnis.Aktuell
        val berichtigungen = Edgar13f.amendments(subs)
        // An amendment after the first filing counts like a newer filing (the state remembers the day of the last one read)
        val spaetester = berichtigungen.filter { it.stichtag == neu.stichtag && it.eingang >= neu.eingang }.maxOfOrNull { it.eingang } ?: neu.eingang
        val alt = bisher.quartale
        val a0 = alt.firstOrNull()
        if (a0 != null) {
            if (neu.stichtag < a0.stichtag) return Ergebnis.Aktuell
            if (neu.stichtag == a0.stichtag && maxOf(neu.eingang, spaetester) <= a0.eingereicht) return Ergebnis.Aktuell
        }
        val grenze = Edgar13f.positionCap(bisher.id)
        val gleich = a0 != null && neu.stichtag == a0.stichtag
        val bezug = if (a0 == null) emptyList() else if (gleich && alt.size > 1) alt[1].positionen else a0.positionen
        val erste = tableOf(bisher.cik, neu, bezug) ?: return failedResult()
        if (erste.isEmpty()) return Ergebnis.Aktuell
        val (voll, eingegangen) = withAmendments(bisher.cik, neu, berichtigungen, erste)
        val quartal = Edgar13f.cappedQuarter(neu.stichtag, eingegangen, voll, grenze)
        val rest: List<Investoren.Quartal> = when {
            a0 == null -> emptyList()
            gleich -> alt.drop(1).take(1)
            else -> listOf(previousQuarterFor(bisher, a0, alt.getOrNull(1), quartal, voll.size > grenze, liste, grenze))
        }
        return Ergebnis.Neu(bisher.copy(quartale = listOf(quartal) + rest))
    }

    // Previous quarter of a truncated investor: the stored list plus the positions from the previous quarter's filing that are
    // among the largest in the new quarter (otherwise each would appear as new).
    private suspend fun previousQuarterFor(
        inv: Investoren.Investor, a0: Investoren.Quartal, a1: Investoren.Quartal?, neu: Investoren.Quartal, gekappt: Boolean,
        liste: List<Edgar13f.Meldung>, grenze: Int,
    ): Investoren.Quartal {
        if (!gekappt) return a0
        val gesucht = neu.positionen.mapTo(HashSet()) { it.cusip + it.art }
        val da = a0.positionen.mapTo(HashSet()) { it.cusip + it.art }
        if (gesucht.all { it in da } || a0.positionen.size < grenze) return a0
        val m = liste.firstOrNull { it.stichtag == a0.stichtag } ?: return a0
        val vv = tableOf(inv.cik, m, (a1 ?: a0).positionen) ?: return a0
        val extra = vv.drop(grenze).filter { it.cusip + it.art in gesucht }
        return a0.copy(positionen = vv.take(grenze) + extra)
    }

    // Search for a filer without a stored state: the two latest filings, read oldest first (its list is the
    // reference for detecting thousand-dollar values of the newer one). null on fetch error or without a readable table.
    suspend fun createNew(cik: String, nameVorgabe: String): Investoren.Investor? {
        lage = Lage.OK
        val subs = text(Investoren.secUrl(cik), 4_000_000) ?: return null
        val liste = Edgar13f.messagesOf(subs).take(2)
        if (liste.isEmpty()) return null
        val berichtigungen = Edgar13f.amendments(subs)
        val grenze = Edgar13f.positionCap(Edgar13f.id(cik))
        var bezug: List<Investoren.Position> = emptyList()
        val quartale = ArrayList<Investoren.Quartal>()
        for ((i, m) in liste.withIndex().reversed()) {
            val erste = tableOf(cik, m, bezug)
            if (erste.isNullOrEmpty()) { if (i == 0) return null else continue }
            val (voll, eingegangen) = withAmendments(cik, m, berichtigungen, erste)
            val q = Edgar13f.cappedQuarter(m.stichtag, eingegangen, voll, grenze)
            quartale.add(0, q)
            bezug = q.positionen
        }
        if (quartale.isEmpty()) return null
        return Edgar13f.investor(Edgar13f.isReadable(Edgar13f.name(subs) ?: nameVorgabe), cik, quartale)
    }
}
