package app.tryfolio.engine

import java.util.Locale

// Deutsche Namen für Segmente, Regionen und Betriebskennzahlen aus dem 10-Q (08.12.2026). Die Namen stammen aus den englischen XBRL-Gliedern
// ("UnitedStatesMember", "OtherInternationalMember"). Länder und Regionen laufen über die Länderbezeichnungen der App, häufige Geschäftsbereiche
// über eine kleine Tabelle; Unbekanntes bleibt im Original. Englisch bleibt unverändert.
object QuartalsNamen {

    // Kurze Namen wie in der übrigen App („USA“, „Großbritannien“)
    private val LAND_KURZ = mapOf(
        "united states" to "USA", "united states of america" to "USA", "u.s." to "USA", "us" to "USA", "united kingdom" to "Großbritannien",
        "uk" to "Großbritannien", "south korea" to "Südkorea", "korea" to "Südkorea", "hong kong" to "Hongkong", "russia" to "Russland",
        "china, mainland" to "China", "mainland china" to "China", "czech republic" to "Tschechien", "turkey" to "Türkei",
    )

    private val REGION = mapOf(
        "other international" to "Übriges Ausland", "international" to "Ausland", "foreign" to "Ausland", "domestic" to "Inland",
        "other foreign" to "Übriges Ausland", "other countries" to "Übrige Länder", "all other countries" to "Übrige Länder",
        "americas" to "Amerika", "north america" to "Nordamerika", "latin america" to "Lateinamerika", "south america" to "Südamerika",
        "europe" to "Europa", "rest of europe" to "Übriges Europa", "asia" to "Asien", "asia pacific" to "Asien-Pazifik",
        "rest of asia pacific" to "Übriges Asien-Pazifik", "other asia pacific" to "Übriges Asien-Pazifik", "apac" to "Asien-Pazifik",
        "middle east and africa" to "Naher Osten und Afrika", "europe, middle east and africa" to "Europa, Naher Osten und Afrika",
        "emea" to "Europa, Naher Osten und Afrika", "africa" to "Afrika", "middle east" to "Naher Osten", "oceania" to "Ozeanien",
        "rest of world" to "Übrige Welt", "rest of the world" to "Übrige Welt", "other regions" to "Übrige Regionen", "other" to "Sonstige",
        "other segments" to "Übrige Segmente", "all other" to "Übrige", "all other segments" to "Übrige Segmente", "other countries and regions" to "Übrige Länder",
    )

    private val BEREICH = mapOf(
        "products" to "Produkte", "product" to "Produkte", "services" to "Dienstleistungen", "service" to "Dienstleistungen",
        "software" to "Software", "hardware" to "Hardware", "advertising" to "Werbung", "subscription" to "Abonnements",
        "subscriptions" to "Abonnements", "subscription and services" to "Abonnements und Dienste", "automotive" to "Automobil",
        "energy generation and storage" to "Energieerzeugung und Speicher", "data center" to "Rechenzentren", "gaming" to "Gaming",
        "consumer" to "Konsumenten", "commercial" to "Gewerbe", "industrial" to "Industrie", "healthcare" to "Gesundheit",
        "retail" to "Einzelhandel", "wholesale" to "Großhandel", "wireless" to "Mobilfunk", "wireline" to "Festnetz", "media" to "Medien",
        "corporate" to "Konzern", "corporate and other" to "Konzern und Sonstiges", "corporate and eliminations" to "Konzern und Konsolidierung",
        "licensing" to "Lizenzen", "royalties" to "Lizenzgebühren", "cloud" to "Cloud", "streaming" to "Streaming",
        "united states and canada" to "USA und Kanada", "us and canada" to "USA und Kanada", "u.s. and canada" to "USA und Kanada",
    )

    private val LAENDER_EN: Map<String, String> by lazy {
        Locale.getISOCountries().associateBy { Locale("", it).getDisplayCountry(Locale.ENGLISH).lowercase() }
    }

    private val LAENDER_CODES: Set<String> by lazy { Locale.getISOCountries().toSet() }

    // Name eines Segments oder einer Region; englisch und Unbekanntes unverändert.
    fun segment(n: String, deutsch: Boolean): String {
        if (!deutsch) return n
        val k = n.trim().lowercase()
        LAND_KURZ[k]?.let { return it }
        REGION[k]?.let { return it }
        BEREICH[k]?.let { return it }
        // Zweibuchstabiger Ländercode eines Glieds („country:CN“)
        val code = n.trim().takeIf { it.length == 2 && it.all { c -> c in 'A'..'Z' } }?.takeIf { it in LAENDER_CODES }
        val iso = code ?: LAENDER_EN[k] ?: return n
        return Locale("", iso).getDisplayCountry(Locale.GERMAN).ifBlank { n }
    }
}
