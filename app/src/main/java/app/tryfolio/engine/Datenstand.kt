package app.tryfolio.engine

// [0.81] Data status: which curated data are how old and where they come from, plus the cycle in which the app queries the signed
// data bundle, and the selection of the securities whose insider filings are fetched in the background. Pure computation without network.
object Datenstand {

    enum class Gruppe(val schluessel: String) {
        INVESTOREN("investoren"), INSIDER("insider"), POLITIK("politik"), LAENDER("laender"), KATALOG("katalog"),
        INDIKATOREN("indikatoren"), WISSEN("wissen"), WELT("welt"), FIRMEN("firmen"), WEITERE("weitere"),
    }

    // mitgeliefert: state of the app; aktualisiert: newer file from the signed bundle; selbst: the app fetched it from the source
    enum class Herkunft { MITGELIEFERT, AKTUALISIERT, SELBST }

    private val FEST = mapOf(
        "copytrading/investoren.json" to Gruppe.INVESTOREN, "copytrading/gesamt13f.json" to Gruppe.INVESTOREN,
        "copytrading/cluster.json" to Gruppe.INSIDER,
        "copytrading/personen.json" to Gruppe.POLITIK, "copytrading/amt.json" to Gruppe.POLITIK, "globus/politik.json" to Gruppe.POLITIK,
        "copytrading/senat.json" to Gruppe.POLITIK, "copytrading/haus.json" to Gruppe.POLITIK, "copytrading/regierung.json" to Gruppe.POLITIK,
        "copytrading/kongress.json" to Gruppe.POLITIK, "copytrading/vermoegen.json" to Gruppe.POLITIK,
        "globus/parteien.json" to Gruppe.POLITIK, "globus/institutionen.json" to Gruppe.POLITIK,
        "katalog.json" to Gruppe.KATALOG, "etf-abstand.json" to Gruppe.KATALOG,
        "globus/etf-laender.json" to Gruppe.KATALOG, "durchbrueche/inhalt.json" to Gruppe.KATALOG,
        "steuerwerte.json" to Gruppe.WISSEN, "steuerlaender.json" to Gruppe.WISSEN, "quellensteuer.json" to Gruppe.WISSEN,
        "globus/hauspreise.json" to Gruppe.WISSEN, "globus/bigmac.json" to Gruppe.WISSEN, "globus/langreihen.json" to Gruppe.WISSEN,
        "globus/leitzins.json" to Gruppe.WISSEN, "globus/waehrung.json" to Gruppe.WISSEN, "indikatoren/lebensrenditen.json" to Gruppe.WISSEN,
        "globus/firmen.json" to Gruppe.FIRMEN, "globus/firmen-privat.json" to Gruppe.FIRMEN, "globus/taetigkeit.json" to Gruppe.FIRMEN,
        "analysten/haeuser.json" to Gruppe.FIRMEN,
        "behoerden/entlassungen.json" to Gruppe.FIRMEN, "behoerden/lobbying.json" to Gruppe.FIRMEN,
    )

    // Group of a curated file by its name.
    fun groupFor(name: String): Gruppe = FEST[name] ?: when {
        name.startsWith("indikatoren/") -> Gruppe.INDIKATOREN
        name.startsWith("welt/") -> Gruppe.WELT
        name.startsWith("firmen/") || name.startsWith("netz/") -> Gruppe.FIRMEN
        name.startsWith("globus/") -> Gruppe.LAENDER
        else -> Gruppe.WEITERE
    }

    // stand: day of delivery (YYYY-MM-DD), empty if unknown; vomBuendel: the file came from the signed bundle
    data class Datei(val name: String, val stand: String, val vomBuendel: Boolean)

    // stand: day; geprueft: time of the last check (ms, 0 = never)
    data class Zeile(val gruppe: Gruppe, val stand: String, val herkunft: Herkunft, val dateien: Int)

    // One row per group with files or self-fetch. Stand: the latest of the group. selbst: date the app itself fetched from the source
    // (per group); it only counts if it is more recent than the one from the bundle (the more recent date applies).
    // zusatz: date of further data not contained in the bundle.
    fun linesFor(dateien: List<Datei>, selbst: Map<Gruppe, String> = emptyMap(), zusatz: Map<Gruppe, String> = emptyMap()): List<Zeile> =
        Gruppe.values().mapNotNull { g ->
            val ds = dateien.filter { groupFor(it.name) == g }
            val eigen = selbst[g].orEmpty()
            if (ds.isEmpty() && eigen.isEmpty() && zusatz[g].isNullOrEmpty()) return@mapNotNull null
            val juengst = maxOf(ds.maxOfOrNull { it.stand }.orEmpty(), zusatz[g].orEmpty())
            val vomBuendel = ds.any { it.vomBuendel && it.stand == juengst }
            when {
                eigen.isNotEmpty() && eigen > juengst -> Zeile(g, eigen, Herkunft.SELBST, ds.size)
                vomBuendel -> Zeile(g, juengst, Herkunft.AKTUALISIERT, ds.size)
                else -> Zeile(g, juengst, Herkunft.MITGELIEFERT, ds.size)
            }
        }

    // ------------------------------------------------------------ Cycle of the background runs

    const val STUNDE_MS = 3_600_000L
    const val TAG_MS = 24 * STUNDE_MS

    // First background run only this long after start, so that price and chart of the first page take priority.
    const val START_VERZOEGERUNG_MS = 20_000L

    // ------------------------------------------------------------ Insiders in the background

    // Securities (followed or held) whose insider filings are fetched in the background: only those not yet
    // read today (stand per ticker, YYYY-MM-DD), each ticker once, at most hoechstens.
    fun insiderStocks(kandidaten: List<String>, standJe: Map<String, String>, heute: String, hoechstens: Int = 8): List<String> =
        kandidaten.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct().filter { standJe[it] != heute }.take(hoechstens)
}
