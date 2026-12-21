package app.tryfolio.engine

import app.tryfolio.market.Firmenname
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

// Suppliers backwards: companies that name a major customer in their annual report (XBRL items of the SEC, file
// netz/zulieferer.json, generator tools/daten/zulieferer.py). For a company X the file delivers all suppliers that report X as a
// customer, with share of the supplier's revenue, reference date and filing. Matching of the customer name is strict: full
// normalized name, no partial words, ambiguous ones are dropped. Pure calculation, without network.
object NetzZulieferer {
    const val DATEI = "netz/zulieferer.json"

    // One report: zulieferer (cik, name, symbol) names kunde with prozent of its revenue as of stichtag (annual report jahr, form,
    // filing adsh)
    class Zeile(
        val cik: String, val name: String, val symbol: String, val kunde: String, val prozent: Double, val stichtag: String,
        val adsh: String, val form: String, val jahr: Int,
    )

    class Daten(val stand: String, val zeilen: List<Zeile>) {
        // Rows per key of the customer name
        val nachKunde: Map<String, List<Zeile>> by lazy { zeilen.groupBy { keyOf(it.kunde) }.filterKeys { it.isNotEmpty() } }
        val nachCik: Map<String, List<Zeile>> by lazy { zeilen.groupBy { it.cik } }
    }

    // Same company under different names (brand, former or group name). The first entry of a group applies.
    private val ALIAS: List<List<String>> = listOf(
        listOf("alphabet", "google"),
        listOf("meta platforms", "facebook"),
        listOf("walmart", "wal mart", "walmart stores", "wal mart stores"),
        listOf("foxconn", "hon hai precision industry", "hon hai", "foxconn technology group", "foxconn technology"),
        listOf("samsung electronics", "samsung"),
        listOf("taiwan semiconductor manufacturing", "tsmc", "taiwan semiconductor manufacturing company"),
        listOf("at and t", "att"),
        listOf("amazon com", "amazon", "amazon web services"),
    ).map { g -> g.map { compactName(it) } }

    private val NACH_ALIAS: Map<String, String> = ALIAS.flatMap { g -> g.map { it to g.first() } }.toMap()

    private fun compactName(s: String): String = s.replace(" ", "")

    // Key of a company name: full normalized name without spaces, name groups mapped to the first name; empty if
    // only a general word remains
    fun keyOf(name: String): String {
        val k = compactName(Netz.fullCompanyName(name))
        if (k.isEmpty()) return ""
        return NACH_ALIAS[k] ?: k
    }

    // Keys of a company of the network: full name and the name without share class, additions and legal form
    fun nodeKeyOf(name: String): Set<String> = setOf(keyOf(name), keyOf(Firmenname.cleaned(name))).filter { it.isNotEmpty() }.toSet()

    private val json = Json { ignoreUnknownKeys = true }
    private val CIK = Regex("^[0-9]{1,10}$")
    private val TAG = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    private val ADSH = Regex("^[0-9]{10}-[0-9]{2}-[0-9]{6}$")

    private fun JsonArray.text(i: Int): String? = (getOrNull(i) as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonArray.numberFrom(i: Int): Double? = (getOrNull(i) as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
    private fun JsonArray.wholeNumber(i: Int): Int? = (getOrNull(i) as? JsonPrimitive)?.let { p -> if (p.isString) p.contentOrNull?.toIntOrNull() else p.intOrNull }

    // Row: [cik, name, symbol, kunde, prozent, stichtag, adsh, form, jahr]. Faulty rows are dropped; null for broken JSON
    // or without any usable row.
    fun readFrom(text: String): Daten? = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return null
        val zeilen = (o["zeilen"] as? JsonArray).orEmpty().mapNotNull { e ->
            val a = e as? JsonArray ?: return@mapNotNull null
            val cik = a.text(0)?.takeIf { CIK.matches(it) }?.trimStart('0')?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = a.text(1)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            // Customers whose name is empty after normalizing (only general words) cannot be assigned to any company
            val kunde = a.text(3)?.takeIf { it.isNotBlank() && keyOf(it).isNotEmpty() } ?: return@mapNotNull null
            val prozent = a.numberFrom(4)?.takeIf { it > 0.0 && it <= 100.0 } ?: return@mapNotNull null
            val tag = a.text(5)?.takeIf { TAG.matches(it) } ?: return@mapNotNull null
            val adsh = a.text(6)?.takeIf { ADSH.matches(it) } ?: return@mapNotNull null
            val form = a.text(7)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val jahr = a.wholeNumber(8) ?: tag.take(4).toInt()
            Zeile(cik, name, a.text(2).orEmpty(), kunde, prozent, tag, adsh, form, jahr)
        }
        val ohneVertrieb = withoutDistributionChannels(zeilen)
        if (ohneVertrieb.isEmpty()) return null
        Daten(o["stand"].let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(), ohneVertrieb)
    }.getOrNull()

    // App stores and payment services are distribution channels for app providers, not customers: subscriptions run via Apple, Google or
    // Stripe, the SEC data still lists them as major customers. If a report names a payment service or both app stores,
    // Apple, Google and the payment services are dropped there. A report with only Apple (chip maker) stays.
    private val ZAHLUNGSDIENST = Regex("(?i)^(stripe|paypal|adyen|braintree|square|block|worldpay|klarna|app ?store|google ?play)\\b")
    private val APPLE = Regex("(?i)^apple\\b")
    private val GOOGLE = Regex("(?i)^(google|alphabet)\\b")
    internal fun withoutDistributionChannels(zeilen: List<Zeile>): List<Zeile> {
        val vertrieb = zeilen.groupBy { it.cik to it.adsh }.filterValues { g ->
            g.any { ZAHLUNGSDIENST.containsMatchIn(it.kunde) } ||
                (g.any { APPLE.containsMatchIn(it.kunde) } && g.any { GOOGLE.containsMatchIn(it.kunde) })
        }.keys
        if (vertrieb.isEmpty()) return zeilen
        return zeilen.filterNot { z ->
            (z.cik to z.adsh) in vertrieb && listOf(ZAHLUNGSDIENST, APPLE, GOOGLE).any { it.containsMatchIn(z.kunde) }
        }
    }

    // Built-in or verified reloaded file, read once per process
    val eingebaut: Daten? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }
}
