package app.tryfolio.engine

import app.tryfolio.engine.Zyklen.Anzeichen
import app.tryfolio.engine.Zyklen.Einheit

// Die Zyklen der App (0.88): je Zyklus die Reihe, die Regel, die Anzeichen und die betroffenen Branchen. Alle Reihen sind
// frei nutzbar (FRED mit Quellenangabe und ohne Speichern, Weltbank CC BY 4.0, NBER-Datierung als Tatsache mit Quelle). Die
// Schwellen sind Festlegungen der App und stehen im Erklaerblatt des Zyklus.
object ZyklenKatalog {

    enum class Quelle { NBER, FRED, WELTBANK, CLI }

    // Bedingung an einen Wert: ueber (groesser als grenze) oder unter (kleiner als grenze)
    class Bed(val ueber: Boolean, val grenze: Double) {
        fun gilt(w: Double) = if (ueber) w > grenze else w < grenze
    }

    private fun ueber(g: Double) = Bed(true, g)
    private fun unter(g: Double) = Bed(false, g)

    // Was von der Reihe gemessen wird: letzter Wert, Aenderung in Punkten oder Prozent ueber monate, oder die Jahresrate
    // eines Index (Anzeige) mit der Aenderung dieser Rate ueber monate (Pruefung)
    enum class Messung { LETZTER, AENDERUNG, PROZENT, RATE }

    // quelle: FRED-Kennung der Reihe oder ein Zeichen der Fruehwarnung (ZINSKURVE, SAHM, HOCHZINS, STRESS) oder NYFED.
    // beiSteigend und beiFallend: Bedingung, unter der die Regel auf einen Wechsel deutet, je nachdem ob die laufende Phase
    // eine steigende oder fallende Phase der Reihe ist; null: fuer diese Phase gibt es keine Regel.
    class AnzeichenDef(
        val id: String, val quelle: String, val messung: Messung = Messung.LETZTER, val monate: Int = 0,
        val beiSteigend: Bed? = null, val beiFallend: Bed? = null, val einheit: String = "pkt",
    )

    // Regel des Zyklus: schwelle (absolut oder als Anteil), relativ
    class Def(
        val id: String, val quelle: Quelle, val reihe: String, val schwelle: Double, val relativ: Boolean,
        val steigend: String, val fallend: String, val einheit: Einheit, val unit: String,
        val branchen: Set<String>, val beispiele: List<String>, val anzeichen: List<AnzeichenDef>,
        val ereignisse: List<String>, val treiber: String? = null, val land: String? = null,
        // Die Phasen schneidet die Regel aus der Jahresrate der Reihe (Prozent gegen den Monat des Vorjahres), nicht aus ihrem Stand
        val jahresrate: Boolean = false,
        val lizenz: String = "",
    )

    const val NBER_ID = "konjunktur"
    const val LAENDER_ID = "laender"

    // Schluessel der Fruehwarnung und der NY Fed fuer Anzeichen aus vorhandenen Zeichen der App
    const val NYFED = "NYFED"

    // Phasen des Fruehindikators, in der Reihenfolge eines Zyklus
    val CLI_PHASEN = listOf("AUFSCHWUNG", "ABSCHWAECHUNG", "ABSCHWUNG", "ERHOLUNG")

    // Laender mit OECD-Fruehindikator bei FRED (alpha-3) und ihr Katalogland (alpha-2)
    val LAENDER = listOf(
        "USA" to "US", "DEU" to "DE", "CHN" to "CN", "JPN" to "JP", "GBR" to "GB", "FRA" to "FR", "ITA" to "IT", "ESP" to "ES",
        "CAN" to "CA", "KOR" to "KR", "IND" to "IN", "BRA" to "BR", "MEX" to "MX", "AUS" to "AU", "TUR" to "TR", "IDN" to "ID", "ZAF" to "ZA",
    )

    fun cliReihe(land: String) = land + Fruehindikator.FRED_ENDUNG

    val ALLE: List<Def> = listOf(
        Def(
            NBER_ID, Quelle.NBER, "NBER", 0.0, false, Zyklen.EXPANSION, Zyklen.REZESSION, Einheit.MONATE, "monate",
            branchen = setOf("MASCHINEN", "FAHRZEUGE", "CHEMIE", "VERKEHR", "BAU", "BERGBAU", "GASTGEWERBE"),
            beispiele = listOf("CAT", "DE", "GM", "F", "UNP", "FDX", "DOW", "FCX", "DAL", "HD"),
            anzeichen = listOf(
                AnzeichenDef("zinskurve", "ZINSKURVE", beiSteigend = unter(0.0), beiFallend = ueber(0.0)),
                AnzeichenDef("sahm", "SAHM", beiSteigend = ueber(0.5 - 1e-9), beiFallend = unter(0.5 - 1e-9)),
                AnzeichenDef("nyfed", NYFED, einheit = "pct", beiSteigend = ueber(RezessionNyFed.SCHWELLE), beiFallend = unter(RezessionNyFed.SCHWELLE + 1e-9)),
                AnzeichenDef("hochzins", "HOCHZINS", beiSteigend = ueber(4.5 - 1e-9), beiFallend = unter(4.5 - 1e-9)),
            ),
            ereignisse = listOf("volcker", "opec1973", "golf1990", "dotcom", "lehman", "pandemie", "ukraine"),
            lizenz = "NBER, FRED",
        ),
        Def(
            LAENDER_ID, Quelle.CLI, "CLI", 0.0, false, "", "", Einheit.MONATE, "monate",
            branchen = setOf("MASCHINEN", "FAHRZEUGE", "CHEMIE", "VERKEHR", "BAU", "BERGBAU", "ELEKTRO"),
            beispiele = emptyList(),
            anzeichen = emptyList(),
            ereignisse = listOf("lehman", "pandemie", "ukraine", "wto2001"),
            lizenz = "OECD, FRED",
        ),
        Def(
            "zins", Quelle.FRED, "FEDFUNDS", 1.5, false, "erhoehung", "senkung", Einheit.MONATE, "monate",
            branchen = setOf("BANKEN", "IMMOBILIEN", "BAU", "VERSORGER"),
            beispiele = listOf("JPM", "BAC", "WFC", "GS", "PLD", "O", "DHI"),
            anzeichen = listOf(
                AnzeichenDef("kerninflation", "PCEPILFE", Messung.RATE, 6, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pct1"),
                AnzeichenDef("zinskurve", "ZINSKURVE", beiSteigend = unter(0.0)),
                AnzeichenDef("sahm", "SAHM", beiSteigend = ueber(0.5 - 1e-9), beiFallend = unter(0.3)),
            ),
            ereignisse = listOf("volcker", "lehman", "fedNull2020", "fed2022", "fed2024"),
            lizenz = "Board of Governors, FRED",
        ),
        Def(
            "kredit", Quelle.FRED, "DRTSCILM", 20.0, false, "verschaerfung", "lockerung", Einheit.MONATE, "monate",
            branchen = setOf("BANKEN", "HOLDINGS"),
            beispiele = listOf("JPM", "BAC", "C", "WFC", "GS", "MS"),
            anzeichen = listOf(
                AnzeichenDef("hochzins", "HOCHZINS", beiSteigend = unter(4.5), beiFallend = ueber(4.5 - 1e-9)),
                AnzeichenDef("stress", "STRESS", beiSteigend = unter(0.0), beiFallend = ueber(-1e-9)),
                AnzeichenDef("sloos", "DRTSCILM", einheit = "pct", beiSteigend = unter(0.0), beiFallend = ueber(0.0)),
            ),
            ereignisse = listOf("lehman", "pandemie", "svb"),
            lizenz = "Board of Governors, FRED",
        ),
        Def(
            "rohstoffe", Quelle.FRED, "PALLFNFINDEXM", 0.25, true, "hausse", "baisse", Einheit.MONATE, "monate",
            branchen = setOf("BERGBAU", "OEL_GAS", "CHEMIE", "FORST"),
            beispiele = listOf("XOM", "CVX", "SHEL.L", "FCX", "RIO.L", "NUE"),
            anzeichen = listOf(
                AnzeichenDef("dollar", "DTWEXBGS", Messung.PROZENT, 6, beiSteigend = ueber(0.0), beiFallend = unter(0.0), einheit = "pct1"),
                AnzeichenDef("china", "CHNLOLITOAASTSAM", Messung.AENDERUNG, 6, beiSteigend = unter(0.0), beiFallend = ueber(0.0)),
                AnzeichenDef("oel", "MCOILWTICO", Messung.PROZENT, 6, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pct1"),
            ),
            ereignisse = listOf("opec1973", "golf1990", "wto2001", "lehman", "opec2014", "opec2016", "pandemie", "oelpreiskrieg", "ukraine"),
            lizenz = "IWF, EIA, Board of Governors, OECD, FRED",
        ),
        Def(
            "halbleiter", Quelle.FRED, "IPG3344S", 10.0, false, "ausweitung", "abschwung", Einheit.MONATE, "monate",
            branchen = setOf("HALBLEITER"),
            beispiele = listOf("NVDA", "MU", "AMD", "INTC", "TSM", "ASML.AS", "AMAT", "LRCX", "TXN", "QCOM"),
            anzeichen = listOf(
                AnzeichenDef("produktion", "IPG3344S", Messung.PROZENT, 3, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pct1"),
                AnzeichenDef("auftraege", "NEWORDER", Messung.PROZENT, 6, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pct1"),
                AnzeichenDef("lager", "ISRATIO", Messung.AENDERUNG, 6, beiSteigend = ueber(0.0), beiFallend = unter(0.0), einheit = "zahl2"),
            ),
            ereignisse = listOf("dotcom", "lehman", "pandemie", "chips", "exportkontrolle", "chatgpt"),
            jahresrate = true,
            lizenz = "Board of Governors, Census Bureau, FRED",
        ),
        Def(
            "bau", Quelle.FRED, "HOUST", 0.35, true, "ausweitung", "abschwung", Einheit.MONATE, "monate",
            branchen = setOf("BAU", "IMMOBILIEN"),
            beispiele = listOf("DHI", "LEN", "PHM", "NVR", "HD", "LOW"),
            anzeichen = listOf(
                AnzeichenDef("genehmigungen", "PERMIT", Messung.PROZENT, 3, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pct1"),
                AnzeichenDef("zins10", "GS10", Messung.AENDERUNG, 12, beiSteigend = ueber(0.0), beiFallend = unter(0.0), einheit = "pkt"),
                AnzeichenDef("baubeginne", "HOUST", Messung.PROZENT, 3, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pct1"),
            ),
            ereignisse = listOf("lehman", "hera2008", "fed2022", "pandemie"),
            lizenz = "Census Bureau, Board of Governors, FRED",
        ),
        Def(
            "lager", Quelle.FRED, "ISRATIO", 0.04, true, "aufbau", "abbau", Einheit.MONATE, "monate",
            branchen = setOf("VERKEHR", "EINZELHANDEL", "HANDEL"),
            beispiele = listOf("UPS", "FDX", "WMT", "TGT", "HD"),
            anzeichen = listOf(
                AnzeichenDef("lagerumsatz", "ISRATIO", Messung.AENDERUNG, 3, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "zahl2"),
                AnzeichenDef("einzelhandel", "RETAILIRSA", Messung.AENDERUNG, 3, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "zahl2"),
                AnzeichenDef("auftraege", "NEWORDER", Messung.PROZENT, 6, beiSteigend = ueber(0.0), beiFallend = unter(0.0), einheit = "pct1"),
            ),
            ereignisse = listOf("lehman", "pandemie", "suez"),
            lizenz = "Census Bureau, FRED",
        ),
        Def(
            "investition", Quelle.FRED, "NEWORDER", 0.10, true, "ausweitung", "abschwung", Einheit.MONATE, "monate",
            branchen = setOf("MASCHINEN", "ELEKTRO"),
            beispiele = listOf("CAT", "DE", "HON", "ETN", "EMR", "ROK", "SIE.DE", "ABBN.SW", "PH"),
            anzeichen = listOf(
                AnzeichenDef("auftraege", "NEWORDER", Messung.PROZENT, 6, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pct1"),
                AnzeichenDef("auslastung", "TCU", Messung.AENDERUNG, 6, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pkt"),
                AnzeichenDef("sloos", "DRTSCILM", einheit = "pct", beiSteigend = ueber(0.0), beiFallend = unter(0.0)),
            ),
            ereignisse = listOf("dotcom", "wto2001", "lehman", "tcja", "pandemie", "ira"),
            lizenz = "Census Bureau, Board of Governors, FRED",
        ),
        Def(
            "ruestung", Quelle.WELTBANK, "WLD", 0.3, false, "aufruestung", "rueckgang", Einheit.JAHRE, "jahre",
            branchen = emptySet(),
            beispiele = listOf("RHM.DE", "HAG.DE", "R3NK.DE", "LMT", "NOC", "GD", "RTX", "LHX", "BA.L", "LDO.MI", "SAAB-B.ST", "HO.PA", "KOG.OL", "HII", "TKMS.DE"),
            anzeichen = listOf(
                AnzeichenDef("usa", "WB:USA", Messung.AENDERUNG, 36, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pkt2"),
                AnzeichenDef("europa", "WB:EUU", Messung.AENDERUNG, 36, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pkt2"),
                AnzeichenDef("deutschland", "WB:DEU", Messung.AENDERUNG, 36, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pkt2"),
                AnzeichenDef("ruestauftraege", "ADEFNO", Messung.PROZENT, 12, beiSteigend = unter(0.0), beiFallend = ueber(0.0), einheit = "pct1"),
            ),
            ereignisse = listOf("tonkin", "afghanistan1979", "udssr", "elf11", "bca2011", "krim", "ukraine", "zeitenwende", "hamas", "wales", "haag", "schuldenbremse"),
            treiber = "ukraine",
            lizenz = "SIPRI, Weltbank, Census Bureau, FRED",
        ),
    )

    fun def(id: String): Def? = ALLE.firstOrNull { it.id == id }

    // Zyklus fuer eine Aktie: Raenge der Zuordnung (1) Beispielliste eines Zyklus (Ruestung), (2) Branche des Katalogs,
    // (3) Branche oder Industrie von Yahoo als Text, (4) sonst die US-Konjunktur. branche: Schluessel des Katalogs (HALBLEITER)
    // oder null; industrie: Text der Industrie von Yahoo.
    fun zyklusFuer(symbol: String, branche: String?, industrie: String): Def {
        ALLE.firstOrNull { it.branchen.isEmpty() && symbol in it.beispiele }?.let { return it }
        val nachBranche = when (branche) {
            "HALBLEITER" -> "halbleiter"
            "BAU", "IMMOBILIEN" -> "bau"
            "BERGBAU", "OEL_GAS", "CHEMIE", "FORST" -> "rohstoffe"
            "MASCHINEN", "ELEKTRO" -> "investition"
            "BANKEN" -> "kredit"
            "VERKEHR", "EINZELHANDEL", "HANDEL" -> "lager"
            else -> null
        }
        if (nachBranche != null) return def(nachBranche)!!
        val i = industrie.lowercase()
        val nachText = when {
            i.contains("semiconductor") -> "halbleiter"
            i.contains("real estate") || i.contains("homebuild") || i.contains("construction") || i.contains("building") -> "bau"
            i.contains("oil") || i.contains("gas") || i.contains("mining") || i.contains("steel") || i.contains("gold") || i.contains("copper") || i.contains("chemical") -> "rohstoffe"
            i.contains("machinery") || i.contains("electrical equipment") || i.contains("industrial") -> "investition"
            i.contains("bank") || i.contains("credit") -> "kredit"
            i.contains("trucking") || i.contains("logistics") || i.contains("retail") || i.contains("distribution") -> "lager"
            else -> null
        }
        return def(nachText ?: NBER_ID)!!
    }

    // Reihen, die ein Zyklus bei FRED braucht (Kennungen), ohne Zeichen der Fruehwarnung und Weltbank
    val ZEICHEN = setOf("ZINSKURVE", "SAHM", "HOCHZINS", "STRESS", NYFED)

    fun fredReihen(d: Def): Set<String> =
        buildSet {
            if (d.quelle == Quelle.FRED) add(d.reihe)
            d.anzeichen.forEach { a -> if (a.quelle !in ZEICHEN && !a.quelle.startsWith("WB:")) add(a.quelle) }
        }

    fun weltbankReihen(d: Def): Set<String> =
        buildSet {
            if (d.quelle == Quelle.WELTBANK) add(d.reihe)
            d.anzeichen.forEach { a -> if (a.quelle.startsWith("WB:")) add(a.quelle.removePrefix("WB:")) }
        }

    // Alle Reihen der Anzeichen sind frei nutzbar: FRED-Kennungen mit Eigentuemer fuer die Quellenangabe
    class Daten(
        // Monatsreihen je Kennung (Monatszahl, Wert); Weltbank-Reihen unter "WB:<Land>" mit Januar als Monat des Jahres
        val reihen: Map<String, List<Pair<Int, Double>>>,
        // Werte der Fruehwarnung und der NY Fed: Schluessel zu Wert
        val zeichen: Map<String, Double>,
    )

    // Wert und Urteil eines Anzeichens fuer die laufende Phase. steigend: ob die laufende Phase die steigende des Zyklus ist.
    fun anzeichen(a: AnzeichenDef, d: Daten, steigend: Boolean): Anzeichen {
        val bed = if (steigend) a.beiSteigend else a.beiFallend
        val einzel = d.zeichen[a.quelle]
        if (einzel != null) return Anzeichen(a.id, einzel, bed?.gilt(einzel))
        val reihe = d.reihen[a.quelle].orEmpty()
        if (reihe.isEmpty()) return Anzeichen(a.id, null, null)
        val monat = reihe.last().first
        val (wert, pruef) = when (a.messung) {
            Messung.LETZTER -> reihe.last().second.let { it to it }
            Messung.AENDERUNG -> Zyklen.aenderung(reihe, a.monate).let { it to it }
            Messung.PROZENT -> Zyklen.aenderungProzent(reihe, a.monate).let { it to it }
            Messung.RATE -> {
                val jetzt = Zyklen.jahresrate(reihe, monat)
                val vor = Zyklen.jahresrate(reihe, monat - a.monate)
                jetzt to (if (jetzt != null && vor != null) jetzt - vor else null)
            }
        }
        return Anzeichen(a.id, wert, if (bed != null && pruef != null) bed.gilt(pruef) else null, monat)
    }

    // ------------------------------------------------------------ Ergebnis

    // laeufe: alle Phasen, a: laufende Phase mit Schnitt, jetzt: Monat des letzten Werts, reihe: die Reihe fuer die Grafik
    // (Monatszahl, Wert; beim NBER leer), land: gewaehltes Land beim Zyklus der Laender
    class Ergebnis(
        val def: Def, val laeufe: List<Zyklen.Lauf>, val a: Zyklen.Auswertung?, val jetzt: Int,
        val reihe: List<Pair<Int, Double>>, val anzeichen: List<Anzeichen>, val land: String? = null,
    ) {
        // true, wenn die laufende Phase die steigende des Zyklus ist
        val steigend: Boolean get() = a?.aktuell?.art == def.steigend
    }

    // Rezessionen des NBER: die mitgelieferte Liste (Weisheiten.NBER, Hoch und Tief) und, was die Datei der NY Fed danach kennt.
    // Die Datei nennt die Rezessionsmonate: vom Monat nach dem Hoch bis zum Tief. Eine Rezession, die in der Datei bis zu ihrem
    // letzten Monat reicht, laeuft noch (nur das Hoch zaehlt).
    fun nberListe(eingebaut: List<IntArray>, datei: RezessionNyFed.Reihe?): List<IntArray> {
        val letztes = eingebaut.maxOfOrNull { Zyklen.monat(it[0], it[1]) } ?: return eingebaut
        val neu = datei?.nber.orEmpty().filter { it.first - 1 > letztes }.map { (a, b) ->
            val hoch = a - 1
            if (b >= datei!!.bisNber) intArrayOf(RezessionNyFed.jahr(hoch), RezessionNyFed.monatImJahr(hoch))
            else intArrayOf(RezessionNyFed.jahr(hoch), RezessionNyFed.monatImJahr(hoch), RezessionNyFed.jahr(b), RezessionNyFed.monatImJahr(b))
        }
        return eingebaut + neu
    }

    // Rechnet einen Zyklus. hauptreihe: Monatsreihe des Zyklus (leer beim NBER), rezessionen: Liste fuer den NBER, jetzt: Monat
    // der Gegenwart (nur beim NBER, sonst zaehlt der letzte Monat der Reihe).
    fun rechne(d: Def, hauptreihe: List<Pair<Int, Double>>, daten: Daten, rezessionen: List<IntArray>, jetzt: Int, land: String? = null): Ergebnis? {
        val laeufe: List<Zyklen.Lauf>
        val bis: Int
        var gezeigt = hauptreihe
        when (d.quelle) {
            Quelle.NBER -> { laeufe = Zyklen.laeufeNber(rezessionen); bis = jetzt }
            Quelle.CLI -> { if (hauptreihe.size < 4) return null; laeufe = Zyklen.laeufeCli(hauptreihe); bis = hauptreihe.last().first }
            else -> {
                if (hauptreihe.size < 12) return null
                // Bei der Jahresrate schneidet die Regel die Rate, die Grafik zeigt sie
                val reihe = if (d.jahresrate) Zyklen.jahresreihe(hauptreihe) else hauptreihe
                if (reihe.size < 12) return null
                laeufe = Zyklen.laeufeZickzack(reihe, d.schwelle, d.relativ, d.steigend, d.fallend)
                bis = reihe.last().first
                gezeigt = reihe
            }
        }
        val a = Zyklen.auswerten(laeufe, bis)
        val steigend = a?.aktuell?.art == d.steigend
        val an = when {
            d.quelle == Quelle.CLI -> anzeichenCli(hauptreihe)
            else -> d.anzeichen.map { anzeichen(it, daten, steigend) }
        }
        return Ergebnis(d, laeufe, a, bis, gezeigt, an, land)
    }

    // Anzeichen fuer die Konjunkturphase eines Landes (Fruehindikator): alle drei Regeln pruefen die Naehe eines Wechsels der
    // vier Phasen. Wert gegen 100, Aenderung gegen den Vormonat, Aenderung ueber drei Monate. art: laufende Phase.
    fun anzeichenCli(reihe: List<Pair<Int, Double>>): List<Anzeichen> {
        if (reihe.size < 4) return emptyList()
        val w = reihe.last().second
        val monat = reihe.last().first
        val m1 = w - reihe[reihe.size - 2].second
        val m3 = w - reihe[reihe.size - 4].second
        return listOf(
            Anzeichen("abstand", w - 100.0, kotlin.math.abs(w - 100.0) < CLI_NAEHE, monat),
            Anzeichen("monat", m1, kotlin.math.abs(m1) < CLI_FLAU, monat),
            Anzeichen("quartal", m3, (m3 > 0) != (m1 > 0) && m3 != 0.0, monat),
        )
    }

    // Abstand zu 100 in Punkten, unter dem ein Wechsel ueber 100 naheliegt; Monatsaenderung, unter der die Richtung flau ist
    const val CLI_NAEHE = 0.5
    const val CLI_FLAU = 0.05
}
