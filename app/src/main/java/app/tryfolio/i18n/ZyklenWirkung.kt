package app.tryfolio.i18n

// Wofür eine Phase eines Zyklus üblicherweise gut und wofür sie schlecht ist (Zeilen unter der Phase in Märkte, Zyklen).
// Schlüssel: "Zyklus-Kennung.Phase". Kurze feste Begriffe, 2 bis 4 je Seite.
internal object ZyklenWirkung {

    class Paar(val gut: String, val schlecht: String)

    fun paar(deutsch: Boolean, id: String, art: String): Paar? = (if (deutsch) DE else EN)["$id.$art"]

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "konjunktur.expansion" to Paar("Zykliker, Industrie, Konsum, Banken", "Staatsanleihen, Gold, Defensivwerte"),
        "konjunktur.rezession" to Paar("Staatsanleihen, Gold, Basiskonsum, Gesundheit", "Zykliker, Industrie, Banken, Rohstoffe"),
        "laender.AUFSCHWUNG" to Paar("Aktien des Landes, Zykliker, Industrie", "Staatsanleihen des Landes, Defensivwerte"),
        "laender.ABSCHWAECHUNG" to Paar("Staatsanleihen, Defensivwerte, Basiskonsum", "Zykliker, Industrie, Rohstoffe"),
        "laender.ABSCHWUNG" to Paar("Staatsanleihen, Gold, Gesundheit, Versorger", "Zykliker, Industrie, Banken, Rohstoffe"),
        "laender.ERHOLUNG" to Paar("Zykliker, Small Caps, Industrie, Banken", "Staatsanleihen, Defensivwerte"),
        "zins.senkung" to Paar("Wachstumsaktien, Anleihen, Immobilien, Gold", "Sparzinsen, Banken-Marge, Dollar"),
        "zins.erhoehung" to Paar("Sparzinsen, Banken-Marge, Dollar", "Wachstumsaktien, Anleihen, Immobilien, Gold"),
        "kredit.lockerung" to Paar("Immobilien, Bau, Konsum, Small Caps", "Staatsanleihen, Gold"),
        "kredit.verschaerfung" to Paar("Staatsanleihen, Gold, Basiskonsum", "Immobilien, Bau, Small Caps, Banken"),
        "rohstoffe.hausse" to Paar("Rohstoffproduzenten, Energie, Bergbau", "Industrie mit hohen Einsatzkosten, Fluggesellschaften, Konsum"),
        "rohstoffe.baisse" to Paar("Fluggesellschaften, Chemie, Konsum", "Rohstoffproduzenten, Energie, Bergbau"),
        "halbleiter.ausweitung" to Paar("Chipentwickler, Chipausrüster, Elektronikzulieferer", "Gerätehersteller mit Chipmangel"),
        "halbleiter.abschwung" to Paar("Gerätehersteller, Autobauer als Chip-Einkäufer", "Chipentwickler, Chipausrüster, Speicherhersteller"),
        "bau.ausweitung" to Paar("Baukonzerne, Baustoffe, Baumärkte, Immobilien", "Staatsanleihen, Defensivwerte"),
        "bau.abschwung" to Paar("Staatsanleihen, Defensivwerte", "Baukonzerne, Baustoffe, Baumärkte, Immobilienentwickler"),
        "lager.aufbau" to Paar("Logistik, Transport, Lagerimmobilien", "Hersteller, Einzelhandel"),
        "lager.abbau" to Paar("Hersteller, Einzelhandel", "Logistik, Transport"),
        "investition.ausweitung" to Paar("Maschinenbau, Elektro, Automatisierung", "Staatsanleihen, Defensivwerte"),
        "investition.abschwung" to Paar("Staatsanleihen, Defensivwerte", "Maschinenbau, Elektro, Automatisierung"),
        "ruestung.aufruestung" to Paar("Rüstungskonzerne, Werften, Luft- und Raumfahrt", "Staatshaushalte, Staatsanleihen"),
        "ruestung.rueckgang" to Paar("Staatshaushalte, Staatsanleihen", "Rüstungskonzerne, Werften, Luft- und Raumfahrt"),
    )

    private val EN = mapOf(
        "konjunktur.expansion" to Paar("cyclicals, industrials, consumer, banks", "government bonds, gold, defensives"),
        "konjunktur.rezession" to Paar("government bonds, gold, staples, health care", "cyclicals, industrials, banks, commodities"),
        "laender.AUFSCHWUNG" to Paar("the country's stocks, cyclicals, industrials", "the country's government bonds, defensives"),
        "laender.ABSCHWAECHUNG" to Paar("government bonds, defensives, staples", "cyclicals, industrials, commodities"),
        "laender.ABSCHWUNG" to Paar("government bonds, gold, health care, utilities", "cyclicals, industrials, banks, commodities"),
        "laender.ERHOLUNG" to Paar("cyclicals, small caps, industrials, banks", "government bonds, defensives"),
        "zins.senkung" to Paar("growth stocks, bonds, real estate, gold", "savings rates, bank margins, the dollar"),
        "zins.erhoehung" to Paar("savings rates, bank margins, the dollar", "growth stocks, bonds, real estate, gold"),
        "kredit.lockerung" to Paar("real estate, construction, consumer, small caps", "government bonds, gold"),
        "kredit.verschaerfung" to Paar("government bonds, gold, staples", "real estate, construction, small caps, banks"),
        "rohstoffe.hausse" to Paar("commodity producers, energy, mining", "industries with high input costs, airlines, consumer"),
        "rohstoffe.baisse" to Paar("airlines, chemicals, consumer", "commodity producers, energy, mining"),
        "halbleiter.ausweitung" to Paar("chip designers, chip equipment makers, electronics suppliers", "device makers short of chips"),
        "halbleiter.abschwung" to Paar("device makers and carmakers buying chips", "chip designers, chip equipment makers, memory makers"),
        "bau.ausweitung" to Paar("builders, building materials, home improvement, real estate", "government bonds, defensives"),
        "bau.abschwung" to Paar("government bonds, defensives", "builders, building materials, home improvement, developers"),
        "lager.aufbau" to Paar("logistics, transport, warehouse real estate", "manufacturers, retail"),
        "lager.abbau" to Paar("manufacturers, retail", "logistics, transport"),
        "investition.ausweitung" to Paar("machinery, electrical equipment, automation", "government bonds, defensives"),
        "investition.abschwung" to Paar("government bonds, defensives", "machinery, electrical equipment, automation"),
        "ruestung.aufruestung" to Paar("defense contractors, shipyards, aerospace", "government budgets, government bonds"),
        "ruestung.rueckgang" to Paar("government budgets, government bonds", "defense contractors, shipyards, aerospace"),
    )
}
