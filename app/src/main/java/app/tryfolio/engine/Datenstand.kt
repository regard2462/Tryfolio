package app.tryfolio.engine

// [0.81] Datenstand: welche gepflegten Daten wie alt sind und woher sie kommen, dazu der Takt, in dem die App das signierte
// Datenbuendel abfragt, und die Auswahl der Werte, deren Insider-Meldungen im Hintergrund nachgeholt werden. Reine Rechnung ohne Netz.
object Datenstand {

    enum class Gruppe(val schluessel: String) {
        INVESTOREN("investoren"), INSIDER("insider"), POLITIK("politik"), LAENDER("laender"), KATALOG("katalog"),
        INDIKATOREN("indikatoren"), WISSEN("wissen"), WELT("welt"), FIRMEN("firmen"), WEITERE("weitere"),
    }

    // mitgeliefert: Stand der App; aktualisiert: neuere Datei aus dem signierten Buendel; selbst: die App hat es bei der Quelle geholt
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

    // Gruppe einer gepflegten Datei nach ihrem Namen.
    fun gruppe(name: String): Gruppe = FEST[name] ?: when {
        name.startsWith("indikatoren/") -> Gruppe.INDIKATOREN
        name.startsWith("welt/") -> Gruppe.WELT
        name.startsWith("firmen/") || name.startsWith("netz/") -> Gruppe.FIRMEN
        name.startsWith("globus/") -> Gruppe.LAENDER
        else -> Gruppe.WEITERE
    }

    // stand: Tag der Lieferung (JJJJ-MM-TT), leer wenn unbekannt; vomBuendel: die Datei kam aus dem signierten Buendel
    data class Datei(val name: String, val stand: String, val vomBuendel: Boolean)

    // stand: Tag; geprueft: Zeitpunkt der letzten Pruefung (ms, 0 = nie)
    data class Zeile(val gruppe: Gruppe, val stand: String, val herkunft: Herkunft, val dateien: Int)

    // Eine Zeile je Gruppe mit Dateien oder Selbstabruf. Stand: der juengste der Gruppe. selbst: Stand, den die App selbst bei der Quelle
    // geholt hat (je Gruppe); er zaehlt nur, wenn er juenger ist als der aus dem Buendel (es gilt der juengere Stand).
    // zusatz: Stand weiterer Daten, die nicht im Buendel stehen.
    fun zeilen(dateien: List<Datei>, selbst: Map<Gruppe, String> = emptyMap(), zusatz: Map<Gruppe, String> = emptyMap()): List<Zeile> =
        Gruppe.values().mapNotNull { g ->
            val ds = dateien.filter { gruppe(it.name) == g }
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

    // ------------------------------------------------------------ Takt der Hintergrundlaeufe

    const val STUNDE_MS = 3_600_000L
    const val TAG_MS = 24 * STUNDE_MS

    // Erster Hintergrundlauf nach dem Start erst nach dieser Zeit, damit Kurs und Chart der ersten Seite Vorrang haben.
    const val START_VERZOEGERUNG_MS = 20_000L

    // ------------------------------------------------------------ Insider im Hintergrund

    // Werte (gefolgt oder gehalten), deren Insider-Meldungen im Hintergrund nachgeholt werden: nur die, die heute noch nicht
    // gelesen wurden (stand je Kuerzel, JJJJ-MM-TT), jedes Kuerzel einmal, hoechstens hoechstens.
    fun insiderWerte(kandidaten: List<String>, standJe: Map<String, String>, heute: String, hoechstens: Int = 8): List<String> =
        kandidaten.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct().filter { standJe[it] != heute }.take(hoechstens)
}
