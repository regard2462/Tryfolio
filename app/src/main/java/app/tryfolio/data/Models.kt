package app.tryfolio.data

import app.tryfolio.engine.KaufTagKurs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Instrumente

enum class AssetType {
    STOCK, ETF, CRYPTO, INDEX,
    // Rohstoff (Future): nur als Basiswert fuer Derivate und CFDs. Waehrungspaar: seit 0.80 als Kassabestand handelbar
    // (devisenHandel), sonst Basiswert fuer Derivate und CFDs.
    COMMODITY, CURRENCY,
    // Staatsanleihe, von der App ausgegeben (engine/Anleihen.kt), Kennung beginnt mit BOND:
    BOND;

    val directlyTradable: Boolean get() = this == STOCK || this == ETF || this == CRYPTO

    // [0.80] Kaufen und Verkaufen ueber das Handeln-Blatt: Aktien, ETFs, Krypto und Devisen. Sparplan, Import und
    // Intraday-Rueckblick bleiben bei directlyTradable.
    val devisenHandel: Boolean get() = directlyTradable || this == CURRENCY
}

@Serializable
data class Instrument(
    @SerialName("symbol") val symbol: String,
    @SerialName("name") val name: String,
    @SerialName("type") val type: AssetType = AssetType.STOCK,
    @SerialName("currency") val currency: String = "EUR",
    @SerialName("isin") val isin: String = "",
    @SerialName("sector") val sector: String = "",
    // Unternehmensdomain, daraus wird notfalls das Seitensymbol geladen.
    @SerialName("domain") val domain: String = "",
)

// Live-Kurs eines Basiswerts. Alle Preise sind in EUR; der Originalkurs steht in nativePrice.
@Serializable
data class Quote(
    @SerialName("symbol") val symbol: String,
    @SerialName("name") val name: String = "",
    @SerialName("price") val price: Double = 0.0,
    @SerialName("prevClose") val prevClose: Double = 0.0,
    @SerialName("open") val open: Double = 0.0,
    @SerialName("dayHigh") val dayHigh: Double = 0.0,
    @SerialName("dayLow") val dayLow: Double = 0.0,
    @SerialName("weekHigh52") val weekHigh52: Double = 0.0,
    @SerialName("weekLow52") val weekLow52: Double = 0.0,
    @SerialName("marketCap") val marketCap: Double = 0.0,
    @SerialName("peRatio") val peRatio: Double = 0.0,
    @SerialName("volume") val volume: Double = 0.0,
    // Durchschnittliches Tagesvolumen der letzten zehn Handelstage (Stueck), wenn Yahoo es liefert.
    @SerialName("avgVolume10") val avgVolume10: Double = 0.0,
    @SerialName("currency") val currency: String = "EUR",
    // Handelswaehrung an der Boerse; die Preise oben sind schon in EUR.
    @SerialName("nativeCurrency") val nativeCurrency: String = "EUR",
    @SerialName("nativePrice") val nativePrice: Double = 0.0,
    @SerialName("exchange") val exchange: String = "",
    @SerialName("marketState") val marketState: String = "",
    @SerialName("updatedAt") val updatedAt: Long = 0L,
    // Letzter Kurs der regulaeren Sitzung, falls price aus dem vor- oder nachboerslichen Handel stammt.
    @SerialName("regularPrice") val regularPrice: Double = 0.0,
    // Schluss vor der letzten regulaeren Sitzung in Handelswaehrung, wie die Quelle ihn meldet; 0 = unbekannt.
    @SerialName("schlussDavor") val schlussDavor: Double = 0.0,
    // Boersenzeit des Kurses price in ms; 0 = unbekannt.
    @SerialName("marketTime") val marketTime: Long = 0L,
    // Handelsplatz der deutschen Zweitnotiz, wenn price von dort stammt (siehe Zweitnotiz); sonst leer.
    @SerialName("secondaryExchange") val secondaryExchange: String = "",
    // Kennzahlen aus der erweiterten Abfrage
    @SerialName("eps") val eps: Double = 0.0,
    @SerialName("dividendYield") val dividendYield: Double = 0.0,
    @SerialName("enterpriseValue") val enterpriseValue: Double = 0.0,
    @SerialName("targetPrice") val targetPrice: Double = 0.0,
    @SerialName("recommendation") val recommendation: String = "",
    @SerialName("analystCount") val analystCount: Int = 0,
    @SerialName("revenue") val revenue: Double = 0.0,
    @SerialName("ebitda") val ebitda: Double = 0.0,
    @SerialName("netIncome") val netIncome: Double = 0.0,
    @SerialName("revenueGrowth") val revenueGrowth: Double = 0.0,
    @SerialName("earningsDate") val earningsDate: Long = 0L,
    @SerialName("description") val description: String = "",
    // Vor der Eroeffnung ohne vorboerslichen Kurs: prevClose ist der Schluss davor, die Aenderung die der letzten Sitzung
    @SerialName("letzteSitzung") val letzteSitzung: Boolean = false,
    // Kurs der Nacht (Overnight) in Handelswaehrung und sein Zeitpunkt in ms, wenn die Quelle ihn liefert; sonst 0.
    @SerialName("overnightPrice") val overnightPrice: Double = 0.0,
    @SerialName("overnightTime") val overnightTime: Long = 0L,
    // Schluss der regulaeren Sitzung laut der Quelle des Nachtkurses (Nasdaq), 0 = den regulaeren Kurs des Abrufs nehmen
    @SerialName("overnightBezug") val overnightBezug: Double = 0.0,
    // Erwarteter Gewinn je Aktie laut Kursabruf (epsForward), 0 = unbekannt; Gegenprobe fuer unplausible Kennzahlen
    @SerialName("epsErwartet") val epsErwartet: Double = 0.0,
) {
    val change: Double get() = if (prevClose > 0) price - prevClose else 0.0
    val changePct: Double get() = if (prevClose > 0) (price / prevClose - 1.0) * 100.0 else 0.0
    // Aenderung fuer Marktuebersichten und Listen der groessten Bewegungen. Sie ist dieselbe wie in Merkliste und auf der
    // Wertpapierseite (changePct), auch vor Handelsbeginn mit vorboerslichem Kurs. Nur wenn der Kurs der letzte Schluss selbst ist
    // und die Tagesaenderung auf null steht, gilt der letzte Schluss gegen den Schluss davor.
    val sitzungPct: Double get() {
        val vor = marketState.equals("PRE", true) || marketState.equals("PREPRE", true)
        return if (vor && secondaryExchange.isEmpty() && schlussDavor > 0 && regularPrice > 0 && price == prevClose) (regularPrice / schlussDavor - 1.0) * 100.0 else changePct
    }
    // [0.77] Bewegung von heute, wie Startseite und Wertseite sie zeigen; null, wenn heute noch kein Kurs da ist (vor
    // Handelsbeginn ohne vorboerslichen Kurs, Wochenende, Feiertag, alter Kurs). Neben einer Meldung darf nicht die
    // Bewegung der letzten Sitzung stehen: Sie liest sich wie die Folge der Meldung, auch wenn der Wert heute steigt.
    fun heutePct(jetzt: Long): Double? {
        if (prevClose <= 0 || !price.isFinite()) return null
        val vor = marketState.equals("PRE", true) || marketState.equals("PREPRE", true)
        // Vor Handelsbeginn ist der Bezug der letzte Schluss: ohne vorboerslichen Kurs gibt es heute noch keine Bewegung
        if (vor && secondaryExchange.isEmpty() && (price == prevClose || letzteSitzung)) return null
        val zeit = marketTime.takeIf { it > 0 } ?: updatedAt
        if (zeit > 0 && jetzt - zeit > HEUTE_MS) return null
        return changePct
    }

    val isOpen: Boolean get() = marketState.equals("REGULAR", true)
    val isExtendedHours: Boolean get() = marketState.equals("PRE", true) || marketState.equals("POST", true)

    // EUR je Einheit der Handelswaehrung, um Basispreise in Handelswaehrung zu bewerten.
    val fx: Double get() = if (nativePrice > 0 && price > 0) price / nativePrice else 1.0
}

// Ein Kurs gilt hoechstens so lange als heutiger Kurs (Schluss in New York um 22 Uhr bis zum Morgen in Europa)
private const val HEUTE_MS = 10 * 3_600_000L

@Serializable
data class Candle(@SerialName("t") val t: Long, @SerialName("open") val open: Double, @SerialName("high") val high: Double, @SerialName("low") val low: Double, @SerialName("close") val close: Double, @SerialName("volume") val volume: Double = 0.0)

// Kursreihe mit dem Handelsfenster des Tages. dayStart und dayEnd spannen im Tageschart die Zeitachse auf
// (mit vor- und nachboerslichem Handel), damit die Linie dort endet, wo der Tag steht.
// platz: Kennung der Plaetze, aus denen ein Tageschart entstand (engine/ChartStart); leer bei anderen Zeitraeumen und alten Staenden.
// nurLokal: keine Quelle hat geantwortet, die Kerzen stammen allein aus der Aufzeichnung auf dem Geraet (nicht als ganze Reihe merken)
data class Series(val candles: List<Candle>, val dayStart: Long = 0L, val dayEnd: Long = 0L, val platz: String = "", val nurLokal: Boolean = false) {
    // true, wenn sich Handelsfenster und Kurse ueberschneiden. Nach Handelsschluss meldet Yahoo teils schon das
    // Fenster des naechsten Handelstags, waehrend die Kurse noch vom letzten stammen.
    val fensterPasst: Boolean
        get() = dayStart > 0L && dayEnd > dayStart && candles.isNotEmpty() && candles.last().t >= dayStart && candles.first().t <= dayEnd
}

// Zeitraeume des Charts. Bis zu einem Monat werden Intraday-Kurse geladen, damit alle Handelszeiten sichtbar sind.
enum class Range(val yahooRange: String, val yahooInterval: String, val intraday: Boolean) {
    D1("1d", "2m", true),
    W1("5d", "15m", true),
    M1("1mo", "30m", true),
    M3("3mo", "1d", false),
    M6("6mo", "1d", false),
    Y1("1y", "1d", false),
    // „max“ ruft die ganze Notierungsgeschichte ab (MarketApi.candles); Yahoo liefert bei range=max sonst nur Quartalswerte
    MAX("max", "1wk", false),
}

// Derivate

enum class DerivativeKind {
    KO_LONG, KO_SHORT,          // Knock-out-Zertifikate (Turbo)
    FACTOR_LONG, FACTOR_SHORT,  // Faktor-Zertifikate (taegliche Hebelwirkung)
    CALL, PUT,                  // Optionsscheine
}

val DerivativeKind.isLong: Boolean
    get() = this == DerivativeKind.KO_LONG || this == DerivativeKind.FACTOR_LONG || this == DerivativeKind.CALL

val DerivativeKind.isKnockout: Boolean
    get() = this == DerivativeKind.KO_LONG || this == DerivativeKind.KO_SHORT

val DerivativeKind.isFactor: Boolean
    get() = this == DerivativeKind.FACTOR_LONG || this == DerivativeKind.FACTOR_SHORT

val DerivativeKind.isOption: Boolean
    get() = this == DerivativeKind.CALL || this == DerivativeKind.PUT

// Hebelprodukt auf einen Basiswert. Pricing berechnet alle Preise aus dem Live-Kurs des Basiswerts, einen eigenen
// Markt gibt es nicht. Basispreis und Schwelle stehen wie bei echten Produkten in der Handelswaehrung (ccy).
@Serializable
data class Derivative(
    @SerialName("id") val id: String,
    @SerialName("underlying") val underlying: String,           // Symbol des Basiswerts
    @SerialName("underlyingName") val underlyingName: String,
    @SerialName("kind") val kind: DerivativeKind,
    @SerialName("strike") val strike: Double = 0.0,         // Basispreis (KO, Optionsschein) in ccy
    @SerialName("barrier") val barrier: Double = 0.0,        // Knock-out-Schwelle in ccy
    @SerialName("ratio") val ratio: Double = 1.0,          // Bezugsverhaeltnis: wie viele Zertifikate = 1 Basiswert
    @SerialName("factor") val factor: Double = 0.0,         // Faktor-Zertifikat: taeglicher Hebel (z. B. 3, -5)
    @SerialName("expiry") val expiry: Long = 0L,            // 0 = open end
    @SerialName("vol") val vol: Double = 0.30,           // implizite Volatilitaet fuer Optionsscheine
    @SerialName("createdAt") val createdAt: Long = 0L,
    // Faktor-Zertifikate sind pfadabhaengig: letzter Stand wird fortgeschrieben.
    @SerialName("factorPrice") val factorPrice: Double = 0.0,
    @SerialName("factorRef") val factorRef: Double = 0.0,
    // Tag (Tage seit 1970, UTC) der letzten Tagesfortschreibung des Faktor-Zertifikats; 0 = noch nicht gefuehrt.
    @SerialName("factorRefTag") val factorRefTag: Long = 0L,
    // Zeitpunkt des Knock-outs; das Produkt bleibt bis zur Rueckzahlung sichtbar im Depot.
    @SerialName("knockedOutAt") val knockedOutAt: Long = 0L,
    // Restwert je Stueck in EUR nach dem Knock-out (seit 5.94), 0 = Mindestwert Pricing.KO_RESIDUAL.
    @SerialName("restwert") val restwert: Double = 0.0,
    // Waehrung von Basispreis und Schwelle.
    @SerialName("ccy") val ccy: String = "EUR",
    // Emittent: bei Optionsscheinen eines der Haeuser aus der Liste, sonst der Hausemittent.
    @SerialName("issuer") val issuer: String = "",
    // Nennhebel bei Begebung, frei waehlbar, auch mit Nachkommastellen.
    @SerialName("nominalLeverage") val nominalLeverage: Double = 0.0,
    // [0.77] Verkaufte Option (Stillhalter): die Position steht mit negativer Stueckzahl im Depot, ihr Wert ist eine
    // Verbindlichkeit. Eigene Kennung, damit eine gekaufte Option derselben Ausstattung daneben bestehen kann.
    @SerialName("verkauft") val verkauft: Boolean = false,
    // [0.77] Gruppe der zusammen eroeffneten Beine aus dem Optionsrechner; leer = keine.
    @SerialName("gruppe") val gruppe: String = "",
    // [0.78] vol stammt aus dem Preis eines boersengehandelten Kontrakts (Optionsrechner), nicht aus der Schwankung
    // des Basiswerts.
    @SerialName("ivKontrakt") val ivKontrakt: Boolean = false,
    // [0.88] Echte ISIN des Emittenten bei einem selbst eingegebenen Produkt (Stammdaten aus dem Basisinformationsblatt), sonst leer.
    // Alte Staende kennen das Feld nicht und laden mit leerem Wert.
    @SerialName("eigeneIsin") val eigeneIsin: String = "",
) {
    val isKnockedOut: Boolean get() = knockedOutAt > 0L
}

// Depot

// Kaufposten fuer die Steuer nach FIFO (seit 5.94): Stueck, Kurs je Stueck in EUR, Kaufzeitpunkt, Kaufgebuehr.
@Serializable
data class Lot(@SerialName("qty") val qty: Double, @SerialName("price") val price: Double, @SerialName("ts") val ts: Long, @SerialName("fee") val fee: Double = 0.0)

// Ein Posten: entweder ein Basiswert (key = Symbol) oder ein Derivat (key = dessen id).
@Serializable
data class Position(
    @SerialName("key") val key: String,
    @SerialName("name") val name: String,
    @SerialName("symbol") val symbol: String,               // Basiswert-Symbol (bei Aktien identisch mit key)
    @SerialName("qty") val qty: Double,
    @SerialName("avgPrice") val avgPrice: Double,             // Einstand je Stueck in EUR
    @SerialName("openedAt") val openedAt: Long,
    @SerialName("derivative") val derivative: Derivative? = null,
    // Zeitpunkt der Uebernahme ins Depot beim Import; 0 = in der App gekauft. Dividenden zaehlen erst ab dann.
    @SerialName("importedAt") val importedAt: Long = 0L,
    // Kaufposten, aelteste zuerst; leer bei Positionen von vor 5.94 (dann zaehlt der Einstand als ein Posten).
    @SerialName("lots") val lots: List<Lot> = emptyList(),
    // Art des Wertpapiers (AssetType) beim Kauf bzw. der Uebernahme, wenn sie bekannt war; leer = unbekannt (aeltere Staende).
    @SerialName("art") val art: String = "",
) {
    val invested: Double get() = qty * avgPrice

    // Gespeicherte Art, sonst null.
    val artOderNull: AssetType? get() = AssetType.entries.firstOrNull { it.name == art }
    val isDerivative: Boolean get() = derivative != null
    val isKnockedOut: Boolean get() = derivative?.isKnockedOut == true
    // [0.77] Verkaufte Option: qty ist negativ, avgPrice die erhaltene Praemie je Stueck.
    val verkauft: Boolean get() = derivative?.verkauft == true
}

// [0.77] Deckung verkaufter Optionen einer Gruppe: gebundenes Guthaben (hoechste moegliche Zahlung bei Verfall in der
// Waehrung des Basispreises, umgerechnet mit fx) und gebundene Aktien des Basiswerts fuer verkaufte Calls.
@Serializable
data class Bindung(
    @SerialName("gruppe") val gruppe: String,
    @SerialName("symbol") val symbol: String,
    // Hoechste Zahlung bei Verfall in der Handelswaehrung des Basispreises.
    @SerialName("betrag") val betrag: Double = 0.0,
    // Euro je Einheit der Handelswaehrung, mit frischen Kursen nachgefuehrt.
    @SerialName("fx") val fx: Double = 1.0,
    // Gebundene Aktien des Basiswerts; mehr als bei der Eroeffnung bindet die Gruppe nie.
    @SerialName("stueck") val stueck: Double = 0.0,
    // Verfall der Gruppe (ms), fuer die Anzeige.
    @SerialName("bis") val bis: Long = 0L,
) {
    val cash: Double get() = betrag * fx
}

// Altlast: offene CFD-Position aus Staenden vor der Entfernung der CFDs. Wird beim ersten Lauf glattgestellt (engine/Cfd),
// die Klasse bleibt, damit alte Staende und Sicherungen lesbar sind.
@Serializable
data class CfdPosition(
    @SerialName("id") val id: String,
    @SerialName("symbol") val symbol: String,
    @SerialName("name") val name: String,
    // AssetType beim Eroeffnen (Name), bestimmt Sicherheitsleistung und Spanne
    @SerialName("art") val art: String = "",
    @SerialName("long") val long: Boolean = true,
    @SerialName("qty") val qty: Double,
    // Eroeffnungskurs inklusive halber Spanne in Handelswaehrung
    @SerialName("openNative") val openNative: Double,
    @SerialName("ccy") val ccy: String = "EUR",
    // Nominalwert bei Eroeffnung in EUR
    @SerialName("nominalOpen") val nominalOpen: Double = 0.0,
    // Gebundene Sicherheitsleistung in EUR und ihr Satz in Prozent
    @SerialName("sicherheit") val sicherheit: Double = 0.0,
    @SerialName("satz") val satz: Double = 0.0,
    @SerialName("openedAt") val openedAt: Long = 0L,
    // Bisher belastete Finanzierung in EUR; eine Gutschrift (Short mit hohem Zins) ist negativ
    @SerialName("finanzierung") val finanzierung: Double = 0.0,
    // Tag (Tage seit 1970), bis zu dem die Finanzierung gebucht ist
    @SerialName("finTag") val finTag: Long = 0L,
)

// Welche Kennzahl in der Depotliste rechts steht. Ein Tipp auf die Zahl schaltet in dieser
// Reihenfolge weiter: Tagestrend relativ, Tagestrend absolut, seit Kauf relativ, seit Kauf absolut.
enum class Metric {
    TODAY_PCT, TODAY_ABS, SINCE_BUY_PCT, SINCE_BUY_ABS;

    val next: Metric get() = entries[(ordinal + 1) % entries.size]
    val isSinceBuy: Boolean get() = this == SINCE_BUY_PCT || this == SINCE_BUY_ABS
    val isAbsolute: Boolean get() = this == TODAY_ABS || this == SINCE_BUY_ABS
}

// Kennzahl in der Watchlist: Tagestrend, Entwicklung seit dem Hinzufuegen oder seit dem ersten
// Hinzufuegen. Die letzte gibt es nur, wenn ein Wert von der Watchlist genommen und wieder aufgenommen wurde;
// sonst waere sie dieselbe Zahl wie „seit Hinzufuegen“.
enum class WatchMetric {
    TODAY_PCT, TODAY_ABS, SINCE_ADDED_PCT, SINCE_ADDED_ABS, SINCE_FIRST_PCT, SINCE_FIRST_ABS;

    val next: WatchMetric get() = next(true)

    // Naechste Kennzahl; ohne mitErstem werden die beiden „seit erstem Hinzufuegen“ uebersprungen.
    fun next(mitErstem: Boolean): WatchMetric {
        var n = entries[(ordinal + 1) % entries.size]
        if (!mitErstem && n.isSinceFirst) n = TODAY_PCT
        return n
    }

    val isSinceAdded: Boolean get() = this == SINCE_ADDED_PCT || this == SINCE_ADDED_ABS
    val isSinceFirst: Boolean get() = this == SINCE_FIRST_PCT || this == SINCE_FIRST_ABS
    val isAbsolute: Boolean get() = this == TODAY_ABS || this == SINCE_ADDED_ABS || this == SINCE_FIRST_ABS
}

// Kurs und Zeitpunkt, als ein Wert auf die Watchlist kam. Der Eintrag bleibt beim Entfernen erhalten. firstAddedAt
// und firstPrice gelten fuer das erste Hinzufuegen, addedAt und price fuer das letzte. Fehlen die ersten, gilt das
// letzte auch als erstes.
@Serializable
data class WatchMeta(@SerialName("addedAt") val addedAt: Long, @SerialName("price") val price: Double, @SerialName("firstAddedAt") val firstAddedAt: Long = 0L, @SerialName("firstPrice") val firstPrice: Double = 0.0) {
    val ersterZeitpunkt: Long get() = if (firstAddedAt > 0L) firstAddedAt else addedAt
    val ersterKurs: Double get() = if (firstPrice > 0.0) firstPrice else price

    val wiederAufgenommen: Boolean get() = firstAddedAt > 0L && firstAddedAt < addedAt
}

// Eine benannte Watchlist (seit 0.76).
@Serializable
// gewichte (seit 0.82, optional): Symbol zu Anteil in Prozent, etwa beim Import eines Portfolios. Leer = gleich gewichtet.
// hebel (seit 0.84): beobachtete Hebelprodukte dieser Liste mit ihrer vollen Ausstattung. Sie stehen bewusst nicht in symbole,
// denn alles, was Symbole liest (Kurse, Nachrichten, Heatmap, Analyse), soll nur echte Wertpapiere sehen.
data class Watchliste(
    @SerialName("name") val name: String,
    @SerialName("symbole") val symbole: List<String> = emptyList(),
    @SerialName("gewichte") val gewichte: Map<String, Double> = emptyMap(),
    @SerialName("hebel") val hebel: List<Derivative> = emptyList(),
    // Feste Kennung der Liste (seit 0.88), an der ihre Ansicht in den Einstellungen haengt; leer, bis sie vergeben ist.
    @SerialName("id") val id: String = "",
)

enum class Side { BUY, SELL }
enum class OrderType { MARKET, LIMIT, STOP, TRAILING_STOP }
enum class OrderStatus { OPEN, FILLED, CANCELLED, REJECTED, EXPIRED }

// Gueltigkeit einer Limit-/Stop-Order: bis Handelsschluss oder 360 Tage.
enum class Validity { DAY, GTC }

@Serializable
data class Order(
    @SerialName("id") val id: String,
    @SerialName("key") val key: String,
    @SerialName("name") val name: String,
    @SerialName("symbol") val symbol: String,
    @SerialName("side") val side: Side,
    @SerialName("type") val type: OrderType,
    @SerialName("qty") val qty: Double,
    // Limit- oder Stoppreis; bei Trailing-Stops der nachgezogene Stoppreis.
    @SerialName("limitPrice") val limitPrice: Double = 0.0,
    @SerialName("status") val status: OrderStatus = OrderStatus.OPEN,
    @SerialName("createdAt") val createdAt: Long = 0L,
    @SerialName("executedAt") val executedAt: Long = 0L,
    @SerialName("executedPrice") val executedPrice: Double = 0.0,
    @SerialName("note") val note: String = "",
    @SerialName("derivative") val derivative: Derivative? = null,
    @SerialName("validity") val validity: Validity = Validity.GTC,
    // Zeitpunkt, ab dem die Order verfaellt; 0 = wird aus validity abgeleitet.
    @SerialName("expiresAt") val expiresAt: Long = 0L,
    // Trailing-Stop: Abstand in Prozent zum Hoechst- (Verkauf) bzw. Tiefstkurs (Kauf).
    @SerialName("trailPct") val trailPct: Double = 0.0,
    // Trailing-Stop: Hoechst- bzw. Tiefstkurs seit Aufgabe der Order.
    @SerialName("trailRef") val trailRef: Double = 0.0,
    // Maschinenlesbarer Grund fuer Storno/Ablehnung, wird lokalisiert angezeigt.
    @SerialName("reason") val reason: String = "",
    // Seit 0.78: Kennung der verknuepften Gegenorder (Stopp mit Gewinnziel, siehe OrderPaar); leer = einzelne Order.
    @SerialName("paar") val paar: String = "",
    // Limit- oder Stoppreis so, wie er beim Aufgeben in der Anzeigewaehrung stand, und diese Waehrung (Kennung wie "USD"):
    // die Order zeigt dieselbe Zahl wie die Bestaetigung, auch wenn sich der Wechselkurs danach aendert. 0 = nicht gemerkt.
    @SerialName("limitAnzeige") val limitAnzeige: Double = 0.0,
    @SerialName("limitWaehrung") val limitWaehrung: String = "",
)

enum class PlanInterval { WEEKLY, BIWEEKLY, MONTHLY, QUARTERLY }

// Sparplan mit festem Betrag. dayOfMonth ist der Ausfuehrungstag (2 = Anfang, 16 = Mitte des Monats);
// zweiwoechentliche Plaene laufen am 2. und 16., woechentliche alle sieben Tage ab createdAt.
@Serializable
data class SavingsPlan(
    @SerialName("id") val id: String,
    @SerialName("symbol") val symbol: String,
    @SerialName("name") val name: String,
    @SerialName("amount") val amount: Double,
    @SerialName("dayOfMonth") val dayOfMonth: Int,
    @SerialName("lastRun") val lastRun: Long = 0L,
    @SerialName("createdAt") val createdAt: Long = 0L,
    @SerialName("interval") val interval: PlanInterval = PlanInterval.MONTHLY,
    @SerialName("paused") val paused: Boolean = false,
    // Summe aller Ausfuehrungen.
    @SerialName("invested") val invested: Double = 0.0,
    @SerialName("executions") val executions: Int = 0,
    // Letzter Fehlschlag (fehlende Deckung); 0 = keiner.
    @SerialName("lastFailed") val lastFailed: Long = 0L,
    // Uhrzeit der Ausfuehrung in Minuten nach Mitternacht (Ortszeit); -1 = am Ausfuehrungstag, sobald ein Kurs da ist.
    @SerialName("uhrzeit") val uhrzeit: Int = -1,
)

// Hoechstlaenge einer Notiz je Wertpapier (Zeichen).
const val NOTIZ_MAX = 2000

// Preisalarm: meldet, sobald der Kurs die Marke ueber- oder unterschreitet, und wird danach geloescht.
@Serializable
data class PriceAlert(
    @SerialName("id") val id: String,
    @SerialName("symbol") val symbol: String,
    @SerialName("name") val name: String,
    @SerialName("target") val target: Double,
    // true = Alarm, wenn der Kurs auf oder ueber die Marke steigt; false = auf oder unter.
    @SerialName("above") val above: Boolean,
    @SerialName("createdAt") val createdAt: Long = 0L,
    @SerialName("referencePrice") val referencePrice: Double = 0.0,
    // Seit 5.4: Alarm auf die Tagesbewegung. Ist der Wert groesser 0, meldet der Alarm, sobald sich der Kurs an einem
    // Handelstag um mindestens so viele Prozent bewegt (nach oben oder unten), hoechstens einmal je Tag, und bleibt
    // bestehen; target und above gelten dann nicht.
    @SerialName("tagesProzent") val tagesProzent: Double = 0.0,
    // Handelstag (Tage seit 1970 in der Boersenzeit) der letzten Meldung eines Tagesalarms.
    @SerialName("gemeldetAm") val gemeldetAm: Long = 0L,
    // Seit 0.76: weitere Arten (siehe Alarmarten): SMA50, VOL2, EXDIV, INSIDER; leer = Kursmarke oder Tagesbewegung.
    // target und above gelten dann nicht. zustand: Seite des Kurses zum Schnitt (1 darueber, -1 darunter, 0 unbekannt),
    // merk: zuletzt gemeldeter Ex-Tag oder zuletzt gemeldete Insider-Meldung.
    @SerialName("art") val art: String = "",
    @SerialName("zustand") val zustand: Int = 0,
    @SerialName("merk") val merk: String = "",
    // Seit 0.87: Tage vor dem Termin, an denen die Erinnerung zu Geschaeftszahlen oder Ex-Tag ausloest (0 = am Tag selbst).
    @SerialName("vorlaufTage") val vorlaufTage: Int = 1,
    // Seit 0.88: Ungewoehnliche Bewegung (art SIGMA) meldet ab tagesProzent Prozent und sigma mal der ueblichen Tagesschwankung.
    @SerialName("sigma") val sigma: Double = 0.0,
    // Wiederholung eines Tagesalarms (Bewegung, Sigma): 0 = einmal je Handelstag, sonst fruehestens nach so vielen Minuten
    // erneut, wenn die Bewegung seit der letzten Meldung weiter gewachsen ist. letzteMeldung in ms.
    @SerialName("abkuehlMin") val abkuehlMin: Int = 0,
    @SerialName("letzteMeldung") val letzteMeldung: Long = 0L,
    // Von der Mitteilung pausiert, bis der Nutzer ihn wieder scharf stellt.
    @SerialName("pausiert") val pausiert: Boolean = false,
    // Meldet auch in der Ruhezeit, ueber den Kanal „zeitkritisch“.
    @SerialName("zeitkritisch") val zeitkritisch: Boolean = false,
    // Seit 0.88: Zeitpunkt, zu dem eine Kursmarke gemeldet hat (0 = scharf). Sie bleibt als „ausgeloest“ stehen und laesst sich
    // wieder scharf stellen oder loeschen; geprueft wird sie bis dahin nicht mehr.
    @SerialName("ausgeloestAm") val ausgeloestAm: Long = 0L,
)

// CFD: nur noch in alten Buchungen (Tags CFD_OPEN, CFD_CLOSE, CFD_FIN, CFD_LIQ); der Wert muss bleiben, damit alte Staende lesbar sind.
enum class TxType { DEPOSIT, WITHDRAWAL, BUY, SELL, FEE, INTEREST, KNOCKOUT, EXPIRY, DIVIDEND, TAX, ALERT, PLAN, BET, SPLIT, CFD }

// Buchung. Die Anzeige erzeugt Titel und Zweitzeile aus tag, via und key in der gewaehlten Sprache.
// Aeltere Buchungen ohne diese Felder behalten ihre Texte in title und subtitle.
@Serializable
data class Transaction(
    @SerialName("id") val id: String,
    @SerialName("ts") val ts: Long,
    @SerialName("type") val type: TxType,
    @SerialName("title") val title: String,
    @SerialName("subtitle") val subtitle: String = "",
    // Wirkung auf das Verrechnungskonto: negativ = Abfluss.
    @SerialName("amount") val amount: Double = 0.0,
    @SerialName("qty") val qty: Double = 0.0,
    @SerialName("price") val price: Double = 0.0,
    @SerialName("symbol") val symbol: String = "",
    // Einbehaltene Steuer, bereits in amount beruecksichtigt.
    @SerialName("tax") val tax: Double = 0.0,
    // Realisiertes Ergebnis bei Verkaeufen (vor Steuern).
    @SerialName("realized") val realized: Double = 0.0,
    // Freitext des Nutzers (Handelstagebuch).
    @SerialName("note") val note: String = "",
    // Gebuehr, die zu dieser Buchung gehoert (nur informativ).
    @SerialName("fee") val fee: Double = 0.0,
    // Depotschluessel (bei Derivaten die Produktkennung), sonst wie symbol.
    @SerialName("key") val key: String = "",
    // Art der Buchung fuer die lokalisierte Anzeige: OPENING, DEPOSIT, WITHDRAWAL, FEE, INTEREST, KO_SETTLE, EXPIRY,
    // EXPIRY_WORTHLESS, DIVIDEND, ALERT_ABOVE, ALERT_BELOW, ALERT_MOVE, PLAN_FAILED, BUY, SELL, TRANSFER_IN (Import),
    // seit 0.77 SELL_OPEN, BUY_CLOSE, EXPIRY_SOLD, EXPIRY_SOLD_WORTHLESS (verkaufte Optionen).
    @SerialName("tag") val tag: String = "",
    // Ausloeser: "" (manuell), PLAN (Sparplan), IMPORT (uebernommene Position), ORDER (Limit/Stop).
    @SerialName("via") val via: String = "",
    // Zusatzwert je Art, etwa Zinssatz in Prozent oder Alarmmarke.
    @SerialName("extra") val extra: Double = 0.0,
    // Ende der Position, wenn es vor der Buchung liegt: Knock-out (Rueckzahlung zwei Tage spaeter) oder Verfall
    // eines Optionsscheins. 0 = wie ts.
    @SerialName("closedAt") val closedAt: Long = 0L,
    // Das Produkt bei Kauf, Verkauf, Knock-out und Verfall, damit es sich im Depotverlauf auch nach dem Verkauf
    // fuer die Haltezeit bewerten laesst.
    @SerialName("derivative") val derivative: Derivative? = null,
    // Uebernahme: Zeitpunkt, zu dem die Stuecke ins Depot kamen (ts traegt das Kaufdatum); 0 = keine Uebernahme oder unbekannt.
    @SerialName("importedAt") val importedAt: Long = 0L,
) {
    val posKey: String get() = key.ifBlank { symbol }

    // [0.77] Buchung zu einer verkauften Option: SELL eroeffnet (tag SELL_OPEN), BUY kauft zurueck (BUY_CLOSE),
    // EXPIRY rechnet bei Verfall ab. qty ist immer positiv.
    val verkaufteOption: Boolean get() = derivative?.verkauft == true

    // Wirkung auf den Bestand in Stueck: Kauf plus, Verkauf, Knock-out und Verfall minus. Verkaufte Optionen stehen mit
    // negativem Bestand im Depot, ihr Verfall bringt ihn zurueck auf null.
    val bestandsDelta: Double get() = when (type) {
        TxType.BUY -> qty
        TxType.SELL -> -qty
        TxType.KNOCKOUT, TxType.EXPIRY -> if (verkaufteOption) qty else -qty
        else -> 0.0
    }

    // Eroeffnet eine Position (Kauf, Verkauf einer Option zur Eroeffnung) bzw. schliesst sie (Verkauf, Rueckkauf,
    // Knock-out, Verfall). Das realisierte Ergebnis steht in den schliessenden Buchungen.
    val eroeffnet: Boolean get() = (type == TxType.BUY && !verkaufteOption) || (type == TxType.SELL && verkaufteOption)
    val schliesst: Boolean get() = (type == TxType.SELL && !verkaufteOption) || (type == TxType.BUY && verkaufteOption) ||
        type == TxType.KNOCKOUT || type == TxType.EXPIRY
}

// Steuerstand des laufenden Jahres: verbrauchter Freistellungsauftrag, Verlustverrechnungstoepfe
// und einbehaltene Steuern. Beim Jahreswechsel werden Freibetrag und Steuersumme zurueckgesetzt,
// die Toepfe wandern ins neue Jahr.
@Serializable
data class TaxState(
    @SerialName("year") val year: Int = 0,
    @SerialName("allowanceUsed") val allowanceUsed: Double = 0.0,
    @SerialName("lossPotStocks") val lossPotStocks: Double = 0.0,
    @SerialName("lossPotGeneral") val lossPotGeneral: Double = 0.0,
    @SerialName("taxPaid") val taxPaid: Double = 0.0,
    @SerialName("gainsStocks") val gainsStocks: Double = 0.0,
    @SerialName("gainsGeneral") val gainsGeneral: Double = 0.0,
    // Seit 5.94: versteuerte Ertraege und genutzter Freibetrag des Jahres je Topfart, fuer die Erstattung bei Verlusten.
    @SerialName("taxedStocks") val taxedStocks: Double = 0.0,
    @SerialName("taxedGeneral") val taxedGeneral: Double = 0.0,
    @SerialName("allowanceStocks") val allowanceStocks: Double = 0.0,
    @SerialName("allowanceGeneral") val allowanceGeneral: Double = 0.0,
    // Krypto-Ergebnis des Jahres aus Verkaeufen innerhalb eines Jahres (§ 23 EStG), ohne Steuerabzug.
    @SerialName("privateGains") val privateGains: Double = 0.0,
    // [0.80] Ergebnis des Jahres aus Verkaeufen von Fremdwaehrung innerhalb der Frist (§ 23 EStG), ohne Steuerabzug; in
    // Laendern mit Freigrenze oder Ausnahme je Geschaeft (Steuerland.Eintrag.devFreigrenze) die Summe aller Devisengewinne.
    @SerialName("devisenGains") val devisenGains: Double = 0.0,
)

@Serializable
data class Snapshot(
    @SerialName("ts") val ts: Long,
    @SerialName("value") val value: Double,
    // Nullable, weil alte Eintraege nur das Gesamtvermoegen enthalten.
    @SerialName("securities") val securities: Double? = null,
    @SerialName("profit") val profit: Double? = null,
)

@Serializable
data class Account(
    @SerialName("cash") val cash: Double = 0.0,
    @SerialName("deposited") val deposited: Double = 0.0,
    @SerialName("positions") val positions: List<Position> = emptyList(),
    @SerialName("orders") val orders: List<Order> = emptyList(),
    @SerialName("transactions") val transactions: List<Transaction> = emptyList(),
    @SerialName("history") val history: List<Snapshot> = emptyList(),
    // Seit 0.76 mehrere Listen: die erste behaelt den alten Namen „watchlist“ im Speicher, damit aeltere Staende und
    // Sicherungen ohne Umweg die erste Liste werden. Name leer = Standardname. Gelesen wird ueber watchlist (Vereinigung).
    @SerialName("watchlist") val ersteListe: List<String> = emptyList(),
    @SerialName("ersteListeName") val ersteListeName: String = "",
    @SerialName("weitereListen") val weitereListen: List<Watchliste> = emptyList(),
    // Seit 0.82: optionale Gewichte der ersten Liste (Prozent je Symbol). Alte Staende und Sicherungen haben keine.
    @SerialName("ersteListeGewichte") val ersteListeGewichte: Map<String, Double> = emptyMap(),
    // Seit 0.84: beobachtete Hebelprodukte der ersten Liste (siehe Watchliste.hebel). Alte Staende und Sicherungen haben keine.
    @SerialName("ersteListeHebel") val ersteListeHebel: List<Derivative> = emptyList(),
    // Seit 0.88: feste Kennung der ersten Liste (siehe Watchliste.id)
    @SerialName("ersteListeId") val ersteListeId: String = "",
    @SerialName("plans") val plans: List<SavingsPlan> = emptyList(),
    @SerialName("createdAt") val createdAt: Long = 0L,
    @SerialName("lastMaintainDay") val lastMaintainDay: Long = 0L,
    // Seit 0.78: Zeitpunkt (ms) des letzten Takts mit frischen Kursen; 0 = noch keiner. Nach einer laengeren Pause holt
    // engine/Nachholen von hier an Orders und Sparplaene nach.
    @SerialName("letzterLauf") val letzterLauf: Long = 0L,
    @SerialName("lastInterestDay") val lastInterestDay: Long = 0L,
    @SerialName("alerts") val alerts: List<PriceAlert> = emptyList(),
    @SerialName("tax") val tax: TaxState = TaxState(),
    // Seit der letzten Gutschrift aufgelaufene Zinsen (taeglich berechnet, monatlich gebucht).
    @SerialName("interestAccrued") val interestAccrued: Double = 0.0,
    @SerialName("withdrawn") val withdrawn: Double = 0.0,
    // Kurs und Zeitpunkt je Watchlist-Eintrag, fuer "seit Hinzufuegen".
    @SerialName("watchMeta") val watchMeta: Map<String, WatchMeta> = emptyMap(),
    // Einstandswert aller uebernommenen Positionen (Import ohne Geldfluss).
    @SerialName("transferredIn") val transferredIn: Double = 0.0,
    // Uebungswetten auf Prognosemaerkte, offene und abgeschlossene.
    @SerialName("wetten") val wetten: List<Wette> = emptyList(),
    // Eigene Notizen je Wertpapier (Symbol), seit 5.4.
    @SerialName("notizen") val notizen: Map<String, String> = emptyMap(),
    // Seit 5.91: Anlage-These je Wertpapier (Symbol), der Kaufgrund steht in notizen.
    @SerialName("thesen") val thesen: Map<String, These> = emptyMap(),
    // Seit 5.91: eigene Depotregeln, beim Kauf als Warnung geprueft.
    @SerialName("depotRegeln") val depotRegeln: DepotRegeln = DepotRegeln(),
    // Seit 5.91: Zaehler fuer die Auswertung von Thesen und Regeln.
    @SerialName("theseZaehler") val theseZaehler: TheseZaehler = TheseZaehler(),
    // Seit 5.91: monatliche virtuelle Einzahlung; null = keine.
    @SerialName("einzahlplan") val einzahlplan: Einzahlplan? = null,
    // Seit 5.92: eigene Wahl je Wertpapier (Symbol), ob Dividenden wiederangelegt werden; ohne Eintrag gilt die Einstellung.
    @SerialName("wiederanlage") val wiederanlage: Map<String, Boolean> = emptyMap(),
    // Seit 0.73: eigene Wahl des Landes je Aktie (Symbol, Laenderkuerzel alpha-2) fuer die Laenderstreuung des Depots; ohne
    // Eintrag gilt die automatische Zuordnung nach Taetigkeit.
    @SerialName("herkunftWahl") val herkunftWahl: Map<String, String> = emptyMap(),
    // Seit 0.77: Deckung verkaufter Optionen je Gruppe.
    @SerialName("bindungen") val bindungen: List<Bindung> = emptyList(),
    // Seit 0.80: offene CFDs. Alte Staende und Sicherungen haben keine.
    @SerialName("cfds") val cfds: List<CfdPosition> = emptyList(),
) {
    // Alle Listen in Reihenfolge; die erste traegt gegebenenfalls einen leeren Namen (Standardname).
    val watchlisten: List<Watchliste> get() = listOf(Watchliste(ersteListeName, ersteListe, ersteListeGewichte, ersteListeHebel, ersteListeId)) + weitereListen

    // Vereinigung aller Listen ohne Doppelte: was irgendwo beobachtet wird.
    val watchlist: List<String> get() = if (weitereListen.isEmpty()) ersteListe else (ersteListe + weitereListen.flatMap { it.symbole }).distinct()

    // Alle beobachteten Hebelprodukte ohne Doppelte (ein Produkt kann auf mehreren Listen stehen).
    val hebelAlle: List<Derivative> get() = watchlisten.flatMap { it.hebel }.distinctBy { it.id }

    // Kapital, an dem das Ergebnis gemessen wird: Einzahlungen plus Einstandswert importierter Positionen.
    val capitalBase: Double get() = deposited + transferredIn

    // Guthaben, das offene Kauforders bereits beanspruchen.
    val reserved: Double
        get() = orders.filter { it.status == OrderStatus.OPEN && it.side == Side.BUY }
            .sumOf { it.qty * it.limitPrice + 1.0 }

    // [0.77] Guthaben, das verkaufte Optionen binden; steht fuer Kaeufe und Auszahlungen nicht zur Verfuegung.
    val gebunden: Double get() = bindungen.sumOf { it.cash }

    // Fuer Kaeufe, Wetten und Auszahlungen frei: Guthaben ohne Reserve offener Kauforders und ohne Bindung.
    val frei: Double get() = cash - reserved - gebunden

    // Aktien von symbol, die verkaufte Calls decken.
    fun gebundeneStueck(symbol: String): Double = bindungen.filter { it.symbol == symbol }.sumOf { it.stueck }
}

// Anlage-These zu einem Wert (seit 5.91). Der Kaufgrund steht in der Notiz des Werts (Account.notizen), hier
// stehen Ausstiegsbedingung, Obergrenze und Prueftermin.
@Serializable
data class These(
    @SerialName("ausstieg") val ausstieg: String = "",
    // Hoechstanteil der Position am Depot in Prozent; 0 = keine Grenze.
    @SerialName("obergrenze") val obergrenze: Double = 0.0,
    // Naechster Prueftermin; 0 = keiner.
    @SerialName("pruefAm") val pruefAm: Long = 0L,
    @SerialName("seit") val seit: Long = 0L,
    // Zeitpunkt der letzten Erinnerung an den Prueftermin; 0 = noch keine.
    @SerialName("gemeldetAm") val gemeldetAm: Long = 0L,
    // Der Kaufgrund, den die These in die Notiz des Werts geschrieben hat; bei einer stornierten Order nimmt die App ihn wieder heraus.
    @SerialName("grund") val grund: String = "",
)

// Eigene Depotregeln (seit 5.91). 0 bzw. false = Regel aus. Anteile in Prozent des Depots (Wertpapiere und Guthaben).
@Serializable
data class DepotRegeln(
    @SerialName("maxPosition") val maxPosition: Double = 0.0,
    @SerialName("keineHebel") val keineHebel: Boolean = false,
    @SerialName("minBargeld") val minBargeld: Double = 0.0,
    // Seit 0.78 Risikoregeln (engine/Risikoregeln): Hoechstverlust je Geschaeft und je Tag in Prozent des Depots,
    // neue Geschaefte je Tag, Mindestverhaeltnis Chance zu Risiko.
    @SerialName("maxVerlustGeschaeft") val maxVerlustGeschaeft: Double = 0.0,
    @SerialName("maxVerlustTag") val maxVerlustTag: Double = 0.0,
    @SerialName("maxGeschaefteTag") val maxGeschaefteTag: Int = 0,
    @SerialName("minChanceRisiko") val minChanceRisiko: Double = 0.0,
) {
    val aktiv: Boolean get() = maxPosition > 0 || keineHebel || minBargeld > 0
    // Anzahl der eingeschalteten Regeln, fuer die Kernaussage im Depot-Check (0.80)
    val anzahlAktiv: Int get() = listOf(
        maxPosition > 0, keineHebel, minBargeld > 0, maxVerlustGeschaeft > 0, maxVerlustTag > 0, maxGeschaefteTag > 0, minChanceRisiko > 0,
    ).count { it }
    val risikoAktiv: Boolean get() = maxVerlustGeschaeft > 0 || maxVerlustTag > 0 || maxGeschaefteTag > 0 || minChanceRisiko > 0
}

// Zaehler fuer die Auswertung (seit 5.91): Kaeufe, davon mit These, bestaetigte Prueftermine, „Verkaufen erwaegen“
// und Kaeufe, die eine eigene Regel verletzt haben.
@Serializable
data class TheseZaehler(
    @SerialName("kaeufe") val kaeufe: Int = 0,
    @SerialName("mitThese") val mitThese: Int = 0,
    @SerialName("bestaetigt") val bestaetigt: Int = 0,
    @SerialName("erwogen") val erwogen: Int = 0,
    @SerialName("regelbrueche") val regelbrueche: Int = 0,
)

// Monatliche virtuelle Einzahlung (seit 5.91). tag ist der Tag im Monat (in kurzen Monaten der letzte),
// letzterMonat der zuletzt gebuchte Monat als Jahr x 12 + Monat.
@Serializable
data class Einzahlplan(
    @SerialName("betrag") val betrag: Double,
    @SerialName("tag") val tag: Int,
    @SerialName("pausiert") val pausiert: Boolean = false,
    @SerialName("letzterMonat") val letzterMonat: Int = 0,
    @SerialName("erstellt") val erstellt: Long = 0L,
    @SerialName("ausfuehrungen") val ausfuehrungen: Int = 0,
    @SerialName("summe") val summe: Double = 0.0,
)

// Stammdaten eines Unternehmens aus oeffentlichen Quellen (Wikidata/Wikipedia): ISIN, Logo,
// Website und die Beschreibung in beiden Sprachen. Wird je Symbol einmal geladen und gespeichert.
@Serializable
data class CompanyInfo(
    @SerialName("symbol") val symbol: String,
    @SerialName("isin") val isin: String = "",
    @SerialName("logoUrl") val logoUrl: String = "",
    @SerialName("website") val website: String = "",
    @SerialName("descriptionDe") val descriptionDe: String = "",
    @SerialName("descriptionEn") val descriptionEn: String = "",
    @SerialName("fetchedAt") val fetchedAt: Long = 0L,
    // true, wenn die Suche nichts fand; dann wird nicht staendig neu gefragt.
    @SerialName("missing") val missing: Boolean = false,
    // Adressen der Wikipedia-Artikel, aus denen die Beschreibungen stammen; leer, wenn es keinen gibt.
    @SerialName("articleDe") val articleDe: String = "",
    @SerialName("articleEn") val articleEn: String = "",
    // Zeitpunkt der letzten Bearbeitung der Artikel (Millisekunden), 0 ohne Angabe: Stand der Zahlen im Auszug
    @SerialName("standDe") val standDe: Long = 0L,
    @SerialName("standEn") val standEn: Long = 0L,
)

// Uebungswette auf einen Prognosemarkt: ein Markt bei Polymarket oder Kalshi, eine Seite (Ja oder Nein bzw.
// eine von zwei Mannschaften). Ein Anteil zahlt bei Eintreten 1 Euro, der Kurs ist die Wahrscheinlichkeit.
@Serializable
data class Wette(
    @SerialName("id") val id: String,
    // POLYMARKET oder KALSHI.
    @SerialName("quelle") val quelle: String,
    // Polymarket: Kennung des Marktes; Kalshi: Ticker des Marktes.
    @SerialName("markt") val markt: String,
    // Polymarket: Slug des Ereignisses; Kalshi: Ticker des Ereignisses.
    @SerialName("ereignis") val ereignis: String,
    @SerialName("titel") val titel: String,
    // Ausgang bzw. Frage des Marktes (bei Ereignissen mit einem Markt die Frage).
    @SerialName("frage") val frage: String,
    // 0 = erste Seite (Ja), 1 = zweite Seite (Nein).
    @SerialName("seite") val seite: Int,
    @SerialName("seitenName") val seitenName: String,
    @SerialName("anteile") val anteile: Double,
    // Durchschnittlicher Kaufkurs je Anteil in Euro (0 bis 1).
    @SerialName("einstand") val einstand: Double,
    // Zuletzt bekannter Kurs der Seite.
    @SerialName("kurs") val kurs: Double,
    @SerialName("kursAm") val kursAm: Long,
    @SerialName("eroeffnet") val eroeffnet: Long,
    @SerialName("ende") val ende: Long = 0L,
    // Polymarket: Token der Seite fuer den Verlauf.
    @SerialName("token") val token: String = "",
    // Kalshi: Serie fuer den Verlauf.
    @SerialName("serie") val serie: String = "",
    @SerialName("bild") val bild: String = "",
    @SerialName("status") val status: String = OFFEN,
    @SerialName("geschlossen") val geschlossen: Long = 0L,
    // Erloes beim Verkauf oder Auszahlung bei Aufloesung.
    @SerialName("erloes") val erloes: Double = 0.0,
) {
    val offen: Boolean get() = status == OFFEN
    val einsatz: Double get() = anteile * einstand
    val wert: Double get() = if (offen) anteile * kurs else 0.0

    companion object {
        const val OFFEN = "OFFEN"
        const val GEWONNEN = "GEWONNEN"
        const val VERLOREN = "VERLOREN"
        const val VERKAUFT = "VERKAUFT"
        // Aufgeloest mit einer Teilauszahlung (etwa 50/50).
        const val AUFGELOEST = "AUFGELOEST"
    }
}

// Bewertetes Depot, neu berechnet mit aktuellen Kursen.
data class Valuation(
    val positions: List<ValuedPosition> = emptyList(),
    val cash: Double = 0.0,
    val deposited: Double = 0.0,
    // Aktueller Wert der offenen Wetten; zaehlt zum Gesamtvermoegen, nicht zu den Wertpapieren.
    val wetten: Double = 0.0,
    // Summe aller Auszahlungen: Geld, das das Depot verlassen hat, mindert das Ergebnis nicht.
    val withdrawn: Double = 0.0,
    // Heute verkaufte Stuecke: ihre Bewegung seit dem Vortagesschluss und ihr Wert zu dessen Kurs.
    val verkauftHeute: Double = 0.0,
    val verkauftHeuteBasis: Double = 0.0,
    // [0.90] Buchungen des Kontos und eingezahlte Summe (ohne uebernommene Bestaende), damit Einzahlungen und Auszahlungen in einer
    // Fremdwaehrung mit dem Kurs vom Buchungstag zaehlen (engine/VerkaufTagKurs). Ohne Buchungen (fremde Depots, Tests) zaehlt der Euro-Wert.
    val buchungen: List<Transaction> = emptyList(),
    val eingezahlt: Double = 0.0,
) {
    val securities: Double get() = positions.sumOf { it.value }
    val total: Double get() = securities + cash + wetten
    val invested: Double get() = positions.sumOf { it.invested }
    // Ergebnis gegen das eingesetzte Kapital: Gesamtvermoegen plus Ausgezahltes minus Einzahlungen.
    // [0.90] Euro-Aequivalente zum Kurs von heute: in Euro-Anzeige gleich den gebuchten Summen, in einer Fremdwaehrung mit den Kursen der Buchungstage.
    private val zahlungen: app.tryfolio.engine.VerkaufTagKurs.Zahlungen? get() =
        if (buchungen.isEmpty()) null else app.tryfolio.engine.VerkaufTagKurs.zahlungen(buchungen, eingezahlt, deposited - eingezahlt, withdrawn)
    val depositedAnzeige: Double get() = zahlungen?.let { it.eingezahlt + it.uebernommen } ?: deposited
    val withdrawnAnzeige: Double get() = zahlungen?.ausgezahlt ?: withdrawn
    val profit: Double get() = total + withdrawnAnzeige - depositedAnzeige
    val profitPct: Double get() = depositedAnzeige.let { if (it > 0) profit / it * 100.0 else 0.0 }
    val dayChange: Double get() = positions.sumOf { it.dayChange } + verkauftHeute
    val dayChangePct: Double
        get() {
            val base = positions.sumOf { it.dayBase } + verkauftHeuteBasis
            return if (base > 0) dayChange / base * 100.0 else 0.0
        }
}

data class ValuedPosition(
    val position: Position,
    val price: Double,
    val prevPrice: Double,
    // Beginn des heutigen Handelstags; Stuecke, die danach gekauft wurden, zaehlen ab ihrem Kaufkurs. 0 = alles seit dem Vortag.
    val dayStart: Long = 0L,
) {
    val key: String get() = position.key
    val qty: Double get() = position.qty
    val value: Double get() = qty * price
    // [0.90] Kaufwert in Euro, in der Anzeigewaehrung mit dem Kurs vom Kauftag umgestellt (KaufTagKurs): mal Kurs von heute ergibt den
    // Kaufwert in der Anzeigewaehrung, das Ergebnis enthaelt so den Waehrungseffekt. Euro, fehlender Verlauf: unveraendert.
    val invested: Double get() = position.invested * KaufTagKurs.faktor(position)
    // Verkaufte Optionen: value und invested sind negativ (Verbindlichkeit und erhaltene Praemie), profit ist
    // Praemie minus Rueckkaufwert; Prozent beziehen sich auf die Praemie.
    val profit: Double get() = value - invested
    val profitPct: Double get() = if (invested != 0.0) profit / kotlin.math.abs(invested) * 100.0 else 0.0
    private val vorzeichen: Double get() = if (qty < 0) -1.0 else 1.0

    // Heute gekaufte bzw. bei verkauften Optionen heute verkaufte Posten (Stueck mal Kurs ergibt die Basis dieser Stuecke),
    // Stueck mit dem Vorzeichen der Position. Importierte Posten (Kaufzeit hoechstens die Zeit der Uebernahme) zaehlen nicht:
    // Ihr Kurs ist der angegebene Einstand und kein Kurs von heute, ihre Tagesbewegung misst vom Vortagesschluss. Sonst stuende
    // bei einem heute eingetragenen Kauf die ganze Bewegung seit dem Einstand unter "Heute".
    private val heuteGekauft: List<Lot>
        get() {
            if (dayStart <= 0L) return emptyList()
            val posten = position.lots.ifEmpty { listOf(Lot(position.qty, position.avgPrice, position.openedAt)) }
            var rest = kotlin.math.abs(qty)
            return posten.filter { it.ts >= dayStart && (position.importedAt <= 0L || it.ts > position.importedAt) }.mapNotNull { l ->
                val q = minOf(kotlin.math.abs(l.qty), rest)
                if (q <= 0.0) null else { rest -= q; Lot(q * vorzeichen, l.price, l.ts) }
            }
        }
    private val stueckHeute: Double get() = heuteGekauft.sumOf { it.qty }

    // Bewegung seit dem Vortagesschluss; heute gekaufte Stuecke zaehlen ab ihrem Kaufkurs.
    val dayChange: Double
        get() = if (prevPrice > 0) (qty - stueckHeute) * (price - prevPrice) + heuteGekauft.sumOf { it.qty * (price - it.price) } else 0.0

    // Wert zu Beginn des Tages, an dem die Tagesbewegung gemessen wird.
    val dayBase: Double
        get() = if (prevPrice > 0) (qty - stueckHeute) * prevPrice + heuteGekauft.sumOf { it.qty * it.price } else value
    // Aus Sicht des Inhabers: Steigt der Preis einer verkauften Option, verliert er. Gemessen wie dayChange: Heute gekaufte Stuecke
    // zaehlen ab ihrem Kaufkurs, damit Zeile und Depotkopf dieselbe Bewegung zeigen.
    val dayChangePct: Double
        get() {
            if (prevPrice <= 0) return 0.0
            val basis = kotlin.math.abs(dayBase)
            return if (basis > 0) dayChange / basis * 100.0 else vorzeichen * (price / prevPrice - 1.0) * 100.0
        }
}
