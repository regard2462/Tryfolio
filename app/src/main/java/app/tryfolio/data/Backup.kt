package app.tryfolio.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Export and import of the portfolio as JSON. Thanks to the format number later versions can upgrade older files.
// Unknown fields are ignored, missing ones are filled with defaults.
object Backup {
    // Identifier of the backup files; files with the earlier identifier stay readable
    const val KENNUNG = "tryfolio"
    private const val KENNUNG_ALT = "troetenrepublik"


    const val FORMAT_VERSION = 2

    // Settings that move with the portfolio, without PIN and device reference.
    @Serializable
    data class PortableSettings(
        @SerialName("ownerName") val ownerName: String = "",
        @SerialName("iban") val iban: String = "",
        @SerialName("interestBps") val interestBps: Int = 200,
        @SerialName("interestAuto") val interestAuto: Boolean = true,
        @SerialName("spreadStockBps") val spreadStockBps: Int = 20,
        @SerialName("spreadDerivativeBps") val spreadDerivativeBps: Int = 50,
        @SerialName("allowance") val allowance: Double = 0.0,
        // Tax ID: no longer exported, but still read from older files
        @SerialName("taxId") val taxId: String = "",
        @SerialName("metric") val metric: String = Metric.TODAY_PCT.name,
        // Language of the UI; empty in older files (then the current language stays).
        @SerialName("language") val language: String = "",
        // Country of setup; empty in older files.
        @SerialName("land") val land: String = "",
        // Own tax rate in percent, negative = default of the country; missing in older files.
        @SerialName("steuerSatz") val steuerSatz: Double = -1.0,
        // Categories and target weights in rebalancing (JSON, 0.76); empty in older files.
        @SerialName("kategorien") val kategorien: String = "",
        // Drawings in the advanced chart per security (JSON, 0.81); empty in older files.
        @SerialName("chartZeichnungen") val chartZeichnungen: String = "",
        // Cost basis of the profit calculation (name of the method), display currency and automatic reinvestment of dividends;
        // empty or null in older files (then the current setting stays).
        @SerialName("kostenbasis") val kostenbasis: String = "",
        @SerialName("waehrung") val waehrung: String = "",
        @SerialName("divWiederanlage") val divWiederanlage: Boolean? = null,
        // Own news feeds (storage text of EigenerFeed, 0.86); empty in older files. On reading every
        // address is checked again.
        @SerialName("newsFeeds") val newsFeeds: String = "",
    )

    // A further portfolio in the backup (0.85, several portfolios): identifier, name and account.
    @Serializable
    data class DepotSicherung(
        @SerialName("id") val id: String,
        @SerialName("name") val name: String,
        @SerialName("account") val account: Account,
    )

    // Own import (0.88, sync): fundamentals, ETF holdings, bonds and options that someone read in themselves.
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

    // User content besides the account (0.88): alerts of the stock finder, followed persons with bells and own imports.
    // Missing in older backups (then empty).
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
        // Reading aid for humans (ignored on reading): time of the backup readable (UTC) and what the fields mean
        @SerialName("exportedAtText") val exportedAtText: String = "",
        @SerialName("info") val info: Map<String, String> = emptyMap(),
        // The main portfolio (for backups before 0.85 the only portfolio)
        @SerialName("account") val account: Account,
        @SerialName("settings") val settings: PortableSettings = PortableSettings(),
        @SerialName("companies") val companies: Map<String, CompanyInfo> = emptyMap(),
        // Name of the main portfolio and all further portfolios; missing in backups before 0.85 (then only the main portfolio)
        @SerialName("hauptName") val hauptName: String = "",
        @SerialName("weitereDepots") val weitereDepots: List<DepotSicherung> = emptyList(),
        // Since 0.88: user content besides the account, identifier and name of the device (only set when syncing via a folder)
        @SerialName("nutzerdaten") val nutzerdaten: Nutzerdaten = Nutzerdaten(),
        @SerialName("geraetId") val geraetId: String = "",
        @SerialName("geraetName") val geraetName: String = "",
        // Only in sync: time of the last change of the settings on the device (0: unknown)
        @SerialName("einstellungenAm") val einstellungenAm: Long = 0L,
    )

    // What the fields mean, in German and English (part of the file, so that it is readable without the app)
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

    // account: the main portfolio. weitere: all other portfolios (empty with only one portfolio).
    fun export(
        account: Account, settings: Settings, now: Long = System.currentTimeMillis(), companies: Map<String, CompanyInfo> = emptyMap(),
        weitere: List<DepotSicherung> = emptyList(), hauptName: String = "",
        nutzerdaten: Nutzerdaten = Nutzerdaten(), geraetId: String = "", geraetName: String = "",
    ): String = json.encodeToString(
        Payload.serializer(),
        buildBackup(account, settings, now, companies, weitere, hauptName, nutzerdaten, geraetId, geraetName),
    )

    // The content of a backup as an object (export and sync via a folder)
    fun buildBackup(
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
                settings = portableSettingsOf(settings),
                companies = companies,
            )

    // The settings that move with the portfolio (without tax ID, PIN and device reference)
    fun portableSettingsOf(settings: Settings): PortableSettings = PortableSettings(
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

    // Compact text for sync (without indentation) and a checksum of the content without timestamps
    private val kompakt = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    fun payloadToText(p: Payload): String = kompakt.encodeToString(Payload.serializer(), p)

    fun hashWithoutTime(p: Payload): Int = payloadToText(p.copy(exportedAt = 0L, exportedAtText = "")).hashCode()

    sealed class Outcome {
        data class Ok(val payload: Payload) : Outcome()
        // Error code: NOT_READABLE, FOREIGN, NEWER (extra = format), INVALID_CASH, INVALID_POSITION.
        data class Error(val code: String, val extra: Int = 0) : Outcome()
    }

    // Also checks whether the file contains a portfolio of this app.
    fun parse(text: String): Outcome = parseRaw(text).also {
        // Error log: only the error code, never the content of the file
        if (it is Outcome.Error) app.tryfolio.engine.Fehlerprotokoll.reportIt("import", "backup " + it.code)
    }

    private fun parseRaw(text: String): Outcome {
        // Some editors write a byte order mark at the start
        val payload = runCatching { json.decodeFromString(Payload.serializer(), text.trimStart(Char(0xFEFF))) }.getOrNull()
            ?: return Outcome.Error("NOT_READABLE")
        if (payload.app != KENNUNG && payload.app != KENNUNG_ALT) return Outcome.Error("FOREIGN")
        if (payload.format > FORMAT_VERSION) return Outcome.Error("NEWER", payload.format)
        val gepruefte = ArrayList<DepotSicherung>()
        for (w in payload.weitereDepots) {
            val konto = validateAccount(w.account) ?: return Outcome.Error("INVALID_POSITION")
            if (w.id.isBlank() || w.id == app.tryfolio.data.DepotVerwaltung085.HAUPT_ID) continue
            gepruefte += w.copy(account = konto)
        }
        val konto = validateAccount(payload.account)
            ?: return Outcome.Error(if (!payload.account.cash.isFinite() || payload.account.cash < -0.005) "INVALID_CASH" else "INVALID_POSITION")
        return Outcome.Ok(upgrade(payload.copy(account = konto, weitereDepots = gepruefte)))
    }

    // Checks an account of the backup and rounds rounding residues just below zero; null on invalid values.
    private fun validateAccount(acc: Account): Account? {
        // Rounding residues just below zero (e.g. -1e-12 after buying with the whole balance) are not an error. A real
        // shortfall only arises if the settlement of a sold option at expiry exceeds the balance (0.77).
        val fehlbetrag = acc.transactions.any { it.verkaufteOption }
        if (!acc.cash.isFinite() || (acc.cash < -0.005 && !fehlbetrag)) return null
        // Sold options are in the portfolio with a negative share count, everything else with a positive one
        if (acc.positions.any { !it.qty.isFinite() || (if (it.verkauft) it.qty >= 0 else it.qty <= 0) || !it.avgPrice.isFinite() || it.avgPrice < 0 })
            return null
        // CFDs (0.80): quantity, prices and margin must be valid numbers
        if (acc.cfds.any { !it.qty.isFinite() || it.qty <= 0 || !it.openNative.isFinite() || it.openNative <= 0 || !it.sicherheit.isFinite() || it.sicherheit < 0 || !it.finanzierung.isFinite() })
            return null
        return if (acc.cash < 0 && acc.cash >= -0.005) acc.copy(cash = 0.0) else acc
    }

    // Format 1 needs no conversion, missing fields have defaults.
    private fun upgrade(p: Payload): Payload = when (p.format) {
        FORMAT_VERSION -> p
        else -> p.copy(format = FORMAT_VERSION)
    }

    fun fileName(now: Long = System.currentTimeMillis()): String {
        val d = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault())
        return "tryfolio-depot-%04d-%02d-%02d.json".format(d.year, d.monthValue, d.dayOfMonth)
    }
}
