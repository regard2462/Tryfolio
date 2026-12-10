package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 7 (Maerkte, Globus, Laenderseiten). Ein Schluessel je Text, Platzhalter {0}, {1};
// der Test vergleicht beide Sprachen.
internal object Runde7dTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Globus-Gesamtbild
        "gl.gesamt" to "Punkte von 0 (schwach) bis 100 (stark): Wohlstand, Wachstum, Stabilität, Regierungsführung und Sicherheit eines Landes zusammen.",
        "gg.hinweis" to "Gesamtpunkte: 0 ist der schwächste, 100 der stärkste Wert. Jeder Bereich rechnet seine Zahlen auf diese Skala um (Maßstab beim Aufklappen).",
        "gg.mass.BIP_KOPF" to "Maßstab: 0 Punkte bei 1.500 $, 100 bei 100.000 $ (logarithmisch)",
        "gg.mass.LEBENSERWARTUNG" to "Maßstab: 0 Punkte bei 55 Jahren, 100 bei 85 Jahren",
        "gg.mass.WACHSTUM" to "Maßstab: 0 Punkte bei −2 %, 100 bei +7 %",
        "gg.mass.INFLATION" to "Maßstab: 100 Punkte bei 2 %, 0 bei 13 Punkten Abstand davon",
        "gg.mass.SCHULDEN" to "Maßstab: 100 Punkte bei 30 % des BIP, 0 bei 150 %",
        "gg.mass.HAUSHALT" to "Maßstab: 100 Punkte bei ausgeglichenem Haushalt, 0 bei −8 % des BIP",
        "gg.mass.ARBEITSLOS" to "Maßstab: 100 Punkte bei 3 %, 0 bei 18 %",
        "gg.mass.LEISTUNG" to "Maßstab: 100 Punkte bei ausgeglichener Bilanz, 0 bei −10 % des BIP",
        "gg.mass.KEINE_ABZUEGE" to "Abzüge gibt es nur für Krieg oder Konflikt im eigenen Land, Sanktionen und Reisehinweise. Beteiligung an einem Konflikt anderswo zählt nicht.",
        "ws.ohneAnteile" to "Keine Branchenanteile der Weltbank für dieses Land. Die Branchen der Börsenfirmen stehen weiter unten.",
        "opp.eine" to "{0} Partei mit Position",
        "opp.viele" to "{0} Parteien mit Position",
        "skala.wert" to "{0} von 10",
        "wahl.letzte" to "Letzte Wahl",
        "wahl.seitdem" to "Seitdem gab es eine Wahl ({0}), die Sitze sind noch nicht nachgetragen",
        "inst.einLand" to "1 Land",
        "inst.markiertEins" to "{0}: 1 Land markiert",
        "rez.farbe" to "Zinskurve: Grün normal, Gelb unter null (invertiert), Rot wieder über null nach einer Inversion in den letzten 18 Monaten. So begann oft eine Rezession. Sahm-Regel: Gelb ab 0,3, Rot ab 0,5 Punkten.",
        "bm.euro" to "in Euro, zum Kurs des Stichtags",
        "sp.leer" to "Die Quelle GDELT antwortet gerade nicht oder zu langsam. Die Gebiete werden beim nächsten Öffnen erneut geladen.",
        "news.zustimmung" to "Google zeigt hier eine Zustimmungsseite statt des Artikels. Im Browser öffnen.",
        "rot.pkt" to "({0} Pkt.)",
        "rot.info" to "Die Zahl hinter einer Branche ist ihre Stärke im letzten Monat gegen den Schnitt aller Branchen in Prozentpunkten. Hinein steht nur, was über dem Schnitt liegt und sich gegenüber den zwei Monaten davor verbessert hat. Heraus nur, was darunter liegt und sich verschlechtert hat.",
        "db.trend" to "Aus einer Trendlinie durch alle Punkte der Reihe, nicht nur aus Anfang und Ende.",
        "trend.geraet" to "(deine Zeit)",
        "einheit.STEUER" to "des BIP",
        "einheit.MILITAER" to "des BIP",
        "einheit.FORSCHUNG" to "des BIP",
        "einheit.UEBERWEISUNG" to "des BIP",
        "einheit.GESUNDHEIT" to "des BIP",
        "einheit.BILDUNG" to "des BIP",
        "einheit.ERNEUERBAR" to "des Energiebedarfs",
        "einheit.ENERGIEIMPORT" to "des Energiebedarfs",
        "einheit.STADT" to "der Einwohner",
        "einheit.ALTER65" to "der Einwohner",
        "einheit.INTERNET" to "der Einwohner",
        "einheit.ARMUT" to "der Einwohner",
        "lb.arbeitslos" to "Arbeitslosigkeit je Jahr",
        // @@DE
    )

    private val EN = mapOf(
        "gl.gesamt" to "Points from 0 (weak) to 100 (strong): a country's prosperity, growth, stability, governance and security combined.",
        "gg.hinweis" to "Total points: 0 is the weakest, 100 the strongest value. Each area converts its figures to this scale (scale shown when expanded).",
        "gg.mass.BIP_KOPF" to "Scale: 0 points at $1,500, 100 at $100,000 (logarithmic)",
        "gg.mass.LEBENSERWARTUNG" to "Scale: 0 points at 55 years, 100 at 85 years",
        "gg.mass.WACHSTUM" to "Scale: 0 points at −2%, 100 at +7%",
        "gg.mass.INFLATION" to "Scale: 100 points at 2%, 0 at 13 points away from it",
        "gg.mass.SCHULDEN" to "Scale: 100 points at 30% of GDP, 0 at 150%",
        "gg.mass.HAUSHALT" to "Scale: 100 points at a balanced budget, 0 at −8% of GDP",
        "gg.mass.ARBEITSLOS" to "Scale: 100 points at 3%, 0 at 18%",
        "gg.mass.LEISTUNG" to "Scale: 100 points at a balanced account, 0 at −10% of GDP",
        "gg.mass.KEINE_ABZUEGE" to "Deductions only apply to war or conflict inside the country, sanctions and travel advisories. Taking part in a conflict elsewhere does not count.",
        "ws.ohneAnteile" to "No sector shares from the World Bank for this country. Sectors of listed companies are further down.",
        "opp.eine" to "{0} party with a position",
        "opp.viele" to "{0} parties with a position",
        "skala.wert" to "{0} of 10",
        "wahl.letzte" to "Last election",
        "wahl.seitdem" to "An election has taken place since ({0}). The seats are not updated yet",
        "inst.einLand" to "1 country",
        "inst.markiertEins" to "{0}: 1 country marked",
        "rez.farbe" to "Yield curve: green normal, yellow below zero (inverted), red back above zero after an inversion in the last 18 months. This is how recessions often began. Sahm rule: yellow from 0.3, red from 0.5 points.",
        "bm.euro" to "in euros, at the exchange rate of the reference date",
        "sp.leer" to "The source GDELT is not answering right now or too slowly. The areas are loaded again the next time you open this.",
        "news.zustimmung" to "Google shows a consent page here instead of the article. Open in browser.",
        "rot.pkt" to "({0} pts)",
        "rot.info" to "The figure behind a sector is its strength over the last month against the average of all sectors, in percentage points. Into lists only sectors above the average that improved against the two months before. Out only sectors below it that got worse.",
        "db.trend" to "From a trend line through all points of the series, not only from start and end.",
        "trend.geraet" to "(your time)",
        "einheit.STEUER" to "of GDP",
        "einheit.MILITAER" to "of GDP",
        "einheit.FORSCHUNG" to "of GDP",
        "einheit.UEBERWEISUNG" to "of GDP",
        "einheit.GESUNDHEIT" to "of GDP",
        "einheit.BILDUNG" to "of GDP",
        "einheit.ERNEUERBAR" to "of energy use",
        "einheit.ENERGIEIMPORT" to "of energy use",
        "einheit.STADT" to "of population",
        "einheit.ALTER65" to "of population",
        "einheit.INTERNET" to "of population",
        "einheit.ARMUT" to "of population",
        "lb.arbeitslos" to "Unemployment by year",
        // @@EN
    )
}
