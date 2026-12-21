package app.tryfolio.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Export und Import des Depots als JSON. Dank der Formatnummer koennen spaetere Fassungen aeltere Dateien anheben.
// Unbekannte Felder werden ignoriert, fehlende mit Vorgaben belegt.
object Backup {
    // Kennung der Sicherungsdateien; Dateien mit der frueheren Kennung bleiben lesbar
    const val KENNUNG = "tryfolio"
    private const val KENNUNG_ALT = "troetenrepublik"


    const val FORMAT_VERSION = 2

    // Einstellungen, die mit dem Depot umziehen, ohne PIN und Geraetebezug.
    @Serializable
    data class PortableSettings(
        @SerialName("ownerName") val ownerName: String = "",
        @SerialName("iban") val iban: String = "",
        @SerialName("interestBps") val interestBps: Int = 200,
        @SerialName("interestAuto") val interestAuto: Boolean = true,
        @SerialName("spreadStockBps") val spreadStockBps: Int = 20,
        @SerialName("spreadDerivativeBps") val spreadDerivativeBps: Int = 50,
        @SerialName("allowance") val allowance: Double = 0.0,
        // Steuer-ID: wird nicht mehr exportiert, aber aus aelteren Dateien weiter gelesen
        @SerialName("taxId") val taxId: String = "",
        @SerialName("metric") val metric: String = Metric.TODAY_PCT.name,
        // Sprache der Oberflaeche; leer in aelteren Dateien (dann bleibt die aktuelle Sprache).
        @SerialName("language") val language: String = "",
        // Land der Einrichtung; leer in aelteren Dateien.
        @SerialName("land") val land: String = "",
        // Eigener Steuersatz in Prozent, negativ = Standard des Landes; fehlt in aelteren Dateien.
        @SerialName("steuerSatz") val steuerSatz: Double = -1.0,
        // Kategorien und Zielgewichte im Umschichten (JSON, 0.76); leer in aelteren Dateien.
        @SerialName("kategorien") val kategorien: String = "",
        // Zeichnungen im erweiterten Chart je Wert (JSON, 0.81); leer in aelteren Dateien.
        @SerialName("chartZeichnungen") val chartZeichnungen: String = "",
        // Kostenbasis der Gewinnberechnung (Name der Methode), Anzeigewaehrung und automatische Wiederanlage der Dividenden;
        // leer bzw. null in aelteren Dateien (dann bleibt die aktuelle Einstellung).
        @SerialName("kostenbasis") val kostenbasis: String = "",
        @SerialName("waehrung") val waehrung: String = "",
        @SerialName("divWiederanlage") val divWiederanlage: Boolean? = null,
        // Eigene Feeds der Nachrichten (Speichertext von EigenerFeed, 0.86); leer in aelteren Dateien. Beim Einlesen wird jede
        // Adresse neu geprueft.
        @SerialName("newsFeeds") val newsFeeds: String = "",
    )

    // Ein weiteres Depot in der Sicherung (0.85, mehrere Depots): Kennung, Name und Konto.
    @Serializable
    data class DepotSicherung(
        @SerialName("id") val id: String,
        @SerialName("name") val name: String,
        @SerialName("account") val account: Account,
    )

    // Eigener Import (0.88, Abgleich): Fundamentaldaten, ETF-Bestaende, Anleihen und Optionen, die jemand selbst eingelesen hat.
    @Serializable
    data class EigenerImport(
        @SerialName("art") val art: String,
        @SerialName("id") val id: String,
        @SerialName("name") val name: String = "",
        @SerialName("kennung") val kennung: String = "",
        @SerialName("anzahl") val anzahl: Int = 0,
        @SerialName("zeitraum") val zeitraum: String = "",
        @SerialName("nutzlast") val nutzlast: String = "",
    )

    // Nutzerinhalt neben dem Konto (0.88): Alarme des Aktienfinders, gefolgte Personen mit Glocken und eigene Importe.
    // Fehlt in aelteren Sicherungen (dann leer).
    @Serializable
    data class Nutzerdaten(
        @SerialName("finderAlarme") val finderAlarme: List<app.tryfolio.FinderAlarm> = emptyList(),
        @SerialName("finderFilter") val finderFilter: List<app.tryfolio.GespeicherterFilter> = emptyList(),
        @SerialName("copyGefolgt") val copyGefolgt: String = "",
        @SerialName("copyGlocke") val copyGlocke: String = "",
        @SerialName("eigeneImporte") val eigeneImporte: List<EigenerImport> = emptyList(),
    )

    @Serializable
    data class Payload(
        @SerialName("app") val app: String = KENNUNG,
        @SerialName("format") val format: Int = FORMAT_VERSION,
        @SerialName("exportedAt") val exportedAt: Long = 0L,
        // Lesehilfe fuer Menschen (beim Einlesen ignoriert): Zeitpunkt der Sicherung lesbar (UTC) und was die Felder bedeuten
        @SerialName("exportedAtText") val exportedAtText: String = "",
        @SerialName("info") val info: Map<String, String> = emptyMap(),
        // Das Hauptdepot (bei Sicherungen vor 0.85 das einzige Depot)
        @SerialName("account") val account: Account,
        @SerialName("settings") val settings: PortableSettings = PortableSettings(),
        @SerialName("companies") val companies: Map<String, CompanyInfo> = emptyMap(),
        // Name des Hauptdepots und alle weiteren Depots; fehlt in Sicherungen vor 0.85 (dann nur das Hauptdepot)
        @SerialName("hauptName") val hauptName: String = "",
        @SerialName("weitereDepots") val weitereDepots: List<DepotSicherung> = emptyList(),
        // Seit 0.88: Nutzerinhalt neben dem Konto, Kennung und Name des Geraets (nur beim Abgleich ueber einen Ordner gesetzt)
        @SerialName("nutzerdaten") val nutzerdaten: Nutzerdaten = Nutzerdaten(),
        @SerialName("geraetId") val geraetId: String = "",
        @SerialName("geraetName") val geraetName: String = "",
        // Nur im Abgleich: Zeitpunkt der letzten Aenderung der Einstellungen auf dem Geraet (0: unbekannt)
        @SerialName("einstellungenAm") val einstellungenAm: Long = 0L,
    )

    // Was die Felder bedeuten, auf Deutsch und Englisch (Teil der Datei, damit sie ohne die App lesbar ist)
    private val LESEHILFE = mapOf(
        "zeit" to "Alle Zeitangaben (exportedAt, ts, createdAt, executedAt, openedAt ...) sind Unix-Millisekunden in UTC. exportedAtText zeigt den Zeitpunkt der Sicherung lesbar. / All times are Unix milliseconds in UTC, exportedAtText shows the time of this backup in readable form.",
        "betraege" to "Kontostand, Einzahlungen und Kaufkurse (avgPrice, lots.price) stehen in EUR. Kurse von Aufträgen (limitPrice, executedPrice) stehen bei Aktien, ETFs und Kryptowerten (derivative ist null) in EUR, bei Hebelprodukten und Derivaten in der Währung des Produkts (derivative.ccy). / Cash, deposits and cost prices (avgPrice, lots.price) are in EUR. Order prices (limitPrice, executedPrice) are in EUR for stocks, ETFs and crypto assets (derivative is null), for leveraged products and derivatives in the product currency (derivative.ccy).",
        "einheiten" to "Einheiten und Platzhalter: lastMaintainDay und lastInterestDay sind Tageszähler seit 1970-01-01. interestBps, spreadStockBps und spreadDerivativeBps sind Basispunkte (200 = 2,00 %). steuerSatz ist ein Prozentsatz, -1 bedeutet Standard des Landes. land ist das Länderkürzel nach ISO. importedAt, closedAt, expiry und executedAt mit Wert 0 bedeuten nicht gesetzt. vol ist die angenommene Schwankung für Optionsscheine als Anteil pro Jahr (0,3 = 30 %). / Units and placeholders: lastMaintainDay and lastInterestDay are day counters since 1970-01-01. interestBps, spreadStockBps and spreadDerivativeBps are basis points (200 = 2.00%). steuerSatz is a percentage, -1 means the default of the country. land is the ISO country code. importedAt, closedAt, expiry and executedAt with value 0 mean not set. vol is the assumed volatility for warrants as a fraction per year (0.3 = 30%).",
        "wert" to "history.value ist der Kontostand plus die Wertpapiere (history.securities). Offene Wetten stehen nicht darin: ihr Einsatz ist vom Kontostand abgezogen, ihr Wert kommt erst mit dem Ausgang zurück (wetten.erloes). / history.value is cash plus securities (history.securities). Open bets are not in it: the stake is deducted from cash and the value returns only with the outcome (wetten.erloes).",
        "hilfsfelder" to "Schlüssel wie key bei Derivaten (Art|Basiswert|Kennung|Hebel|Laufzeit) sind das Importformat der App und nicht für Menschen gedacht. wetten.token ist die öffentliche Kennung der Marktseite beim Anbieter, wetten.bild ein Bild des Anbieters (kann zu einem verwandten Ereignis gehören). / Keys such as key for derivatives are the import format of the app and not meant for reading. wetten.token is the public id of the market side at the provider, wetten.bild an image of the provider (may belong to a related event).",
        "felder" to "qty = Stückzahl, avgPrice = durchschnittlicher Kaufkurs je Stück, key = Schlüssel der Position (bei Derivaten die Produktkennung), wetten = Wetten auf Vorhersagemärkten (einstand, kurs, anteile, erloes), orders = Aufträge. Die Schlüsselnamen mischen Englisch und Deutsch aus der Entwicklung der App. / qty = quantity, avgPrice = average cost per unit, key = position key (the product id for derivatives), wetten = prediction market bets (einstand = cost, kurs = price, anteile = shares, erloes = proceeds), orders = orders. Field names mix English and German for historical reasons.",
        "orders" to "Bei Aufträgen mit Status CANCELLED, REJECTED oder EXPIRED ist executedAt der Zeitpunkt der Stornierung oder Ablehnung und executedPrice 0, es wurde nichts ausgeführt. / For orders with status CANCELLED, REJECTED or EXPIRED, executedAt is the time of cancellation or rejection and executedPrice is 0, nothing was executed.",
        "nutzerdaten" to "Weiterer Nutzerinhalt: finderAlarme und finderFilter (Alarme und gespeicherte Filter des Aktienfinders), copyGefolgt und copyGlocke (gefolgte Personen und Glocken), eigeneImporte (selbst eingelesene Fundamentaldaten, ETF-Bestände, Anleihen, Optionen). / More user content: finderAlarme and finderFilter (stock finder alerts and saved filters), copyGefolgt and copyGlocke (followed people and bells), eigeneImporte (fundamentals, ETF holdings, bonds and options imported by the user).",
        "companies" to "Firmenstammdaten (Name, Beschreibung, Logo) zu den Werten der App, auch zu Werten ohne Position. Es sind nur die Werte, zu denen die App Stammdaten gespeichert hat, nicht jede Position hat einen Eintrag. Sie gehören nicht zum Depot. / Company master data (name, description, logo) for stocks shown in the app, also for stocks without a position. Only stocks with stored master data are listed, not every position has an entry. It is not part of the depot.",
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        coerceInputValues = true
    }

    // account: das Hauptdepot. weitere: alle anderen Depots (leer bei nur einem Depot).
    fun export(
        account: Account, settings: Settings, now: Long = System.currentTimeMillis(), companies: Map<String, CompanyInfo> = emptyMap(),
        weitere: List<DepotSicherung> = emptyList(), hauptName: String = "",
        nutzerdaten: Nutzerdaten = Nutzerdaten(), geraetId: String = "", geraetName: String = "",
    ): String = json.encodeToString(
        Payload.serializer(),
        baue(account, settings, now, companies, weitere, hauptName, nutzerdaten, geraetId, geraetName),
    )

    // Der Inhalt einer Sicherung als Objekt (Export und Abgleich ueber einen Ordner)
    fun baue(
        account: Account, settings: Settings, now: Long = System.currentTimeMillis(), companies: Map<String, CompanyInfo> = emptyMap(),
        weitere: List<DepotSicherung> = emptyList(), hauptName: String = "",
        nutzerdaten: Nutzerdaten = Nutzerdaten(), geraetId: String = "", geraetName: String = "",
    ): Payload =
            Payload(
                hauptName = hauptName,
                weitereDepots = weitere,
                nutzerdaten = nutzerdaten,
                geraetId = geraetId,
                geraetName = geraetName,
                exportedAt = now,
                exportedAtText = java.time.Instant.ofEpochMilli(now).toString(),
                info = LESEHILFE,
                account = account,
                settings = portabel(settings),
                companies = companies,
            )

    // Die Einstellungen, die mit dem Depot umziehen (ohne Steuer-ID, PIN und Geraetebezug)
    fun portabel(settings: Settings): PortableSettings = PortableSettings(
        ownerName = settings.ownerName,
        interestBps = settings.interestBps,
        interestAuto = settings.interestAuto,
        spreadStockBps = settings.spreadStockBps,
        spreadDerivativeBps = settings.spreadDerivativeBps,
        allowance = settings.allowance,
        metric = settings.metric.name,
        language = settings.language.name,
        land = settings.land,
        steuerSatz = settings.steuerSatz,
        kategorien = settings.kategorien,
        chartZeichnungen = settings.chartZeichnungen,
        kostenbasis = settings.kostenbasis,
        waehrung = settings.waehrung,
        divWiederanlage = settings.divWiederanlage,
        newsFeeds = settings.newsFeedKategorien,
    )

    // Kompakter Text fuer den Abgleich (ohne Einrueckung) und eine Kennzahl des Inhalts ohne Zeitstempel
    private val kompakt = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    fun alsText(p: Payload): String = kompakt.encodeToString(Payload.serializer(), p)

    fun hashOhneZeit(p: Payload): Int = alsText(p.copy(exportedAt = 0L, exportedAtText = "")).hashCode()

    sealed class Outcome {
        data class Ok(val payload: Payload) : Outcome()
        // Fehlercode: NOT_READABLE, FOREIGN, NEWER (extra = Format), INVALID_CASH, INVALID_POSITION.
        data class Error(val code: String, val extra: Int = 0) : Outcome()
    }

    // Prueft auch, ob die Datei ein Depot dieser App enthaelt.
    fun parse(text: String): Outcome = parseRoh(text).also {
        // Fehlerprotokoll: nur der Fehlercode, nie der Inhalt der Datei
        if (it is Outcome.Error) app.tryfolio.engine.Fehlerprotokoll.melden("import", "backup " + it.code)
    }

    private fun parseRoh(text: String): Outcome {
        // Manche Editoren schreiben eine Byte-Order-Mark an den Anfang
        val payload = runCatching { json.decodeFromString(Payload.serializer(), text.trimStart(Char(0xFEFF))) }.getOrNull()
            ?: return Outcome.Error("NOT_READABLE")
        if (payload.app != KENNUNG && payload.app != KENNUNG_ALT) return Outcome.Error("FOREIGN")
        if (payload.format > FORMAT_VERSION) return Outcome.Error("NEWER", payload.format)
        val gepruefte = ArrayList<DepotSicherung>()
        for (w in payload.weitereDepots) {
            val konto = pruefeKonto(w.account) ?: return Outcome.Error("INVALID_POSITION")
            if (w.id.isBlank() || w.id == app.tryfolio.data.DepotVerwaltung085.HAUPT_ID) continue
            gepruefte += w.copy(account = konto)
        }
        val konto = pruefeKonto(payload.account)
            ?: return Outcome.Error(if (!payload.account.cash.isFinite() || payload.account.cash < -0.005) "INVALID_CASH" else "INVALID_POSITION")
        return Outcome.Ok(upgrade(payload.copy(account = konto, weitereDepots = gepruefte)))
    }

    // Prueft ein Konto der Sicherung und rundet Rundungsreste knapp unter null; null bei ungueltigen Werten.
    private fun pruefeKonto(acc: Account): Account? {
        // Rundungsreste knapp unter null (etwa -1e-12 nach einem Kauf des ganzen Guthabens) sind kein Fehler. Ein echter
        // Fehlbetrag entsteht nur, wenn der Ausgleich einer verkauften Option bei Verfall das Guthaben uebersteigt (0.77).
        val fehlbetrag = acc.transactions.any { it.verkaufteOption }
        if (!acc.cash.isFinite() || (acc.cash < -0.005 && !fehlbetrag)) return null
        // Verkaufte Optionen stehen mit negativer Stueckzahl im Depot, alles andere mit positiver
        if (acc.positions.any { !it.qty.isFinite() || (if (it.verkauft) it.qty >= 0 else it.qty <= 0) || !it.avgPrice.isFinite() || it.avgPrice < 0 })
            return null
        // CFDs (0.80): Menge, Kurse und Sicherheitsleistung muessen gueltige Zahlen sein
        if (acc.cfds.any { !it.qty.isFinite() || it.qty <= 0 || !it.openNative.isFinite() || it.openNative <= 0 || !it.sicherheit.isFinite() || it.sicherheit < 0 || !it.finanzierung.isFinite() })
            return null
        return if (acc.cash < 0 && acc.cash >= -0.005) acc.copy(cash = 0.0) else acc
    }

    // Format 1 braucht keine Umrechnung, fehlende Felder haben Vorgaben.
    private fun upgrade(p: Payload): Payload = when (p.format) {
        FORMAT_VERSION -> p
        else -> p.copy(format = FORMAT_VERSION)
    }

    fun fileName(now: Long = System.currentTimeMillis()): String {
        val d = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault())
        return "tryfolio-depot-%04d-%02d-%02d.json".format(d.year, d.monthValue, d.dayOfMonth)
    }
}
