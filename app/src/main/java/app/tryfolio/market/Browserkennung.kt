package app.tryfolio.market

import app.tryfolio.engine.Uhr

// Browser-Kennung der App: eine gewoehnliche Chrome-Kennung, deren Hauptfassung mit der Zeit mitlaeuft, damit sie auch
// nach Jahren ohne neue Fassung nicht auffaellig alt ist. Ein gewoehnlicher Chrome erhoeht seine Hauptfassung etwa alle
// vier Wochen. Ausgangspunkt ist die eingebaute Fassung am Baudatum; ein signiertes Quellen-Buendel kann einen neueren
// Ausgangspunkt nennen (browser.chrome ab browser.ab). Es gilt die hoehere der beiden Rechnungen.
object Browserkennung {
    const val CHROME_BASIS = 154
    const val CHROME_AB = "2026-11-09"
    const val TAGE_JE_FASSUNG = 28

    // Hoechstens so viele Fassungen weiterzaehlen (rund fuenf Jahre), danach bleibt die Zahl stehen.
    const val MAX_ZUWACHS = 65

    // Zahl, die ab dem Tag ab (JJJJ-MM-TT) gilt, weitergezaehlt bis jetzt; 0 bei unlesbarem Tag.
    fun hauptAb(basis: Int, ab: String, jetzt: Long): Int {
        val teile = ab.split('-').map { it.toIntOrNull() ?: return 0 }
        if (teile.size != 3 || basis !in 1..999) return 0
        val tag0 = runCatching { java.time.LocalDate.of(teile[0], teile[1], teile[2]).toEpochDay() }.getOrNull() ?: return 0
        val tage = Math.floorDiv(jetzt, 86_400_000L) - tag0
        if (tage <= 0) return basis
        return basis + (tage / TAGE_JE_FASSUNG).toInt().coerceAtMost(MAX_ZUWACHS)
    }

    // Hauptfassung zum Zeitpunkt jetzt: die hoehere aus eingebautem und Buendel-Ausgangspunkt.
    fun chromeHaupt(jetzt: Long = Uhr.jetzt()): Int {
        val eingebaut = hauptAb(CHROME_BASIS, CHROME_AB, jetzt)
        val b = Quellen.aktiv
        val ausBuendel = if (b.browserChrome > 0 && b.browserAb.isNotEmpty()) hauptAb(b.browserChrome, b.browserAb, jetzt) else 0
        return maxOf(eingebaut, ausBuendel)
    }

    fun windows(jetzt: Long = Uhr.jetzt()): String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${chromeHaupt(jetzt)}.0.0.0 Safari/537.36"

    fun android(jetzt: Long = Uhr.jetzt()): String =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${chromeHaupt(jetzt)}.0.0.0 Mobile Safari/537.36"

    // Safari auf dem iPhone: Hauptfassung des Systems, jaehrlich im September eine mehr (26 im September 2025).
    fun ios(jetzt: Long = Uhr.jetzt()): String {
        val tag = Math.floorDiv(jetzt, 86_400_000L)
        val d = java.time.LocalDate.ofEpochDay(tag)
        val major = (26 + (d.year - 2025) - if (d.monthValue < 9) 1 else 0).coerceIn(26, 60)
        return "Mozilla/5.0 (iPhone; CPU iPhone OS ${major}_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/$major.0 Mobile/15E148 Safari/604.1"
    }

    // Kontaktadresse fuer die SEC (settings.secKontakt), von AppState bei jeder Aenderung der Einstellungen gesetzt.
    @Volatile var secKontakt: String = ""

    private fun endetAuf(host: String, domain: String): Boolean = host == domain || host.endsWith(".$domain")

    fun istWikimedia(host: String): Boolean = listOf("wikipedia.org", "wikimedia.org", "wikidata.org", "mediawiki.org").any { endetAuf(host, it) }

    fun istSec(host: String): Boolean = endetAuf(host, "sec.gov")

    // filings.xbrl.org bittet um eine erkennbare Kennung mit Link: App, Fassung und die Projektseite, keine Adresse einer Person.
    fun istEsef(host: String): Boolean = endetAuf(host, "filings.xbrl.org")

    const val PROJEKTSEITE = "https://github.com/regard2462/Tryfolio"

    fun esefKennung(): String = appKennung() + " (+$PROJEKTSEITE)"

    // [0.90] Wikimedia-Richtlinie (User-Agent policy): beschreibende Kennung mit URL als Kontaktweg; wie bei filings.xbrl.org die oeffentliche Projektseite
    fun wikimediaKennung(): String = appKennung() + " (+$PROJEKTSEITE)"

    // Reddit verlangt in seinen API-Bedingungen eine eigene Kennung, keine Browser-Kennung.
    fun istReddit(host: String): Boolean = endetAuf(host, "reddit.com")

    // Rechnername einer Adresse in Kleinbuchstaben; leer, wenn keine Adresse mit Schema.
    fun hostVon(adresse: String): String =
        adresse.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').lowercase()

    // App-Kennung nach der Wikimedia-Richtlinie: App und Fassung, ohne Adresse und ohne Person.
    fun appKennung(): String = "Tryfolio/" + Aktualisierung.FASSUNG

    // [0.90] Kennung fuer die SEC: neutral, ohne App- oder Projektnamen, nur die eingetragene Kontaktadresse (vorgegeben eine Zufallsadresse
    // @example.org, SecInsider.zufallsKontakt). Ohne gueltige Adresse null (dann kein Abruf).
    const val SEC_VORSATZ = "Mozilla/5.0 "

    fun secKennung(kontakt: String): String? {
        val k = kontakt.trim()
        if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(k)) return null
        return SEC_VORSATZ + k
    }

    private fun istSecKennung(k: String): Boolean = k.startsWith(SEC_VORSATZ) && secKennung(k.substringAfter(SEC_VORSATZ, "")) == k

    // Die eine Stelle fuer die Kennung eines Abrufs: Wikimedia bekommt die App-Kennung, die SEC App und Kontakt (null ohne
    // Kontakt, dann wird nicht abgerufen), alle anderen Hosts standard (Chrome-Kennung oder vom Aufrufer gewaehlte).
    // gesetzt: vom Aufrufer schon gebaute SEC-Kennung, gilt nur wenn sie gueltig ist.
    fun kennungFuer(host: String, standard: String, gesetzt: String? = null, kontakt: String = secKontakt): String? = when {
        // Wikimedia lehnt Browser-Kennungen ohne Browser als Bot ab (429) und verlangt in seiner Richtlinie eine beschreibende Kennung mit Kontaktweg: App, Fassung
        // und die oeffentliche Projektseite, keine Adresse und keine Person
        istWikimedia(host) -> wikimediaKennung()
        istReddit(host) -> appKennung()
        istEsef(host) -> esefKennung()
        istSec(host) -> gesetzt?.takeIf { istSecKennung(it) } ?: secKennung(kontakt)
        else -> standard
    }

    // Wie kennungFuer, mit der Adresse statt des Rechnernamens.
    fun kennungFuerAdresse(adresse: String, standard: String): String? = kennungFuer(hostVon(adresse), standard)
}
