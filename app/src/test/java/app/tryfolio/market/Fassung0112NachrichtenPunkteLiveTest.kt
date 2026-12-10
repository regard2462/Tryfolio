package app.tryfolio.market

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

// Holt Schlagzeilen echter Aktien ueber die Nachrichtenwege der Wertpapierseite (Yahoo-RSS und Google News, danach derselbe Firmenbezug
// wie in der App) und legt sie in eine lokale Datei. Nur mit -Dtryfolio.live=punkte und der Umgebungsvariable TRYFOLIO_PUNKTE_DATEI
// (Zieldatei), sonst uebersprungen. Pause und Sperre je Domain wie in KettenLiveBasis (403 oder 429: Domain bleibt in diesem Lauf stumm).
// Die Datei enthaelt echte Schlagzeilen und gehoert nie ins Repo.
class Fassung0112NachrichtenPunkteLiveTest : KettenLiveBasis() {

    // Kuerzel, Name im Katalog, voller Firmenname (wie ihn die Kursquelle liefert)
    private val werte = listOf(
        Triple("AMZN", "Amazon", "Amazon.com, Inc."), Triple("AAPL", "Apple", "Apple Inc."), Triple("TSLA", "Tesla", "Tesla, Inc."),
        Triple("NVDA", "Nvidia", "NVIDIA Corporation"), Triple("SAP.DE", "SAP", "SAP SE"), Triple("SIE.DE", "Siemens", "Siemens Aktiengesellschaft"),
        Triple("BAS.DE", "BASF", "BASF SE"), Triple("ALV.DE", "Allianz", "Allianz SE"), Triple("DBK.DE", "Deutsche Bank", "Deutsche Bank Aktiengesellschaft"),
        Triple("VOW3.DE", "Volkswagen", "Volkswagen AG"), Triple("MBG.DE", "Mercedes-Benz", "Mercedes-Benz Group AG"), Triple("BAYN.DE", "Bayer", "Bayer Aktiengesellschaft"),
        Triple("NOVO-B.CO", "Novo Nordisk", "Novo Nordisk A/S"), Triple("ASML", "ASML", "ASML Holding N.V."), Triple("MC.PA", "LVMH", "LVMH Moët Hennessy Louis Vuitton, Société Européenne"),
        Triple("NESN.SW", "Nestlé", "Nestlé S.A."), Triple("SHEL", "Shell", "Shell plc"), Triple("TTE.PA", "TotalEnergies", "TotalEnergies SE"),
        Triple("7203.T", "Toyota", "Toyota Motor Corporation"), Triple("6758.T", "Sony", "Sony Group Corporation"), Triple("005930.KS", "Samsung Electronics", "Samsung Electronics Co., Ltd."),
        Triple("TSM", "TSMC", "Taiwan Semiconductor Manufacturing Company Limited"), Triple("BABA", "Alibaba", "Alibaba Group Holding Limited"),
        Triple("JPM", "JPMorgan Chase", "JPMorgan Chase & Co."), Triple("BA", "Boeing", "The Boeing Company"), Triple("PFE", "Pfizer", "Pfizer Inc."),
        Triple("META", "Meta Platforms", "Meta Platforms, Inc."), Triple("NFLX", "Netflix", "Netflix, Inc."), Triple("DIS", "Disney", "The Walt Disney Company"),
        Triple("KO", "Coca-Cola", "The Coca-Cola Company"), Triple("WMT", "Walmart", "Walmart Inc."), Triple("LHA.DE", "Lufthansa", "Deutsche Lufthansa Aktiengesellschaft"),
        Triple("ADS.DE", "Adidas", "adidas AG"), Triple("PUM.DE", "Puma", "PUMA SE"), Triple("ZAL.DE", "Zalando", "Zalando SE"),
        Triple("RHM.DE", "Rheinmetall", "Rheinmetall Aktiengesellschaft"), Triple("AIR.PA", "Airbus", "Airbus SE"), Triple("IFX.DE", "Infineon", "Infineon Technologies AG"),
        Triple("P911.DE", "Porsche", "Dr. Ing. h.c. F. Porsche AG"), Triple("BMW.DE", "BMW", "Bayerische Motoren Werke Aktiengesellschaft"), Triple("DHL.DE", "Deutsche Post", "Deutsche Post AG"),
        Triple("DTE.DE", "Deutsche Telekom", "Deutsche Telekom AG"), Triple("VNA.DE", "Vonovia", "Vonovia SE"), Triple("ULVR.L", "Unilever", "Unilever PLC"),
        Triple("ROG.SW", "Roche", "Roche Holding AG"), Triple("NOVN.SW", "Novartis", "Novartis AG"), Triple("UBSG.SW", "UBS", "UBS Group AG"),
        Triple("INTC", "Intel", "Intel Corporation"), Triple("AMD", "AMD", "Advanced Micro Devices, Inc."), Triple("PLTR", "Palantir", "Palantir Technologies Inc."),
        Triple("MSFT", "Microsoft", "Microsoft Corporation"), Triple("GOOGL", "Alphabet", "Alphabet Inc."), Triple("HLAG.DE", "Hapag-Lloyd", "Hapag-Lloyd Aktiengesellschaft"),
        Triple("HEN3.DE", "Henkel", "Henkel AG & Co. KGaA"), Triple("SY1.DE", "Symrise", "Symrise AG"), Triple("CON.DE", "Continental", "Continental Aktiengesellschaft"),
        // Mehrdeutige Namen (Alltagswort, Vorname, Ort, Werk)
        Triple("9064.T", "Yamato Holdings", "Yamato Holdings Co., Ltd."), Triple("TGT", "Target", "Target Corporation"), Triple("ORCL", "Oracle", "Oracle Corporation"),
        Triple("F", "Ford Motor", "Ford Motor Company"), Triple("MRK", "Merck & Co", "Merck & Co., Inc."), Triple("LIN", "Linde", "Linde plc"),
        Triple("FRE.DE", "Fresenius", "Fresenius SE & Co. KGaA"), Triple("BOSS.DE", "Hugo Boss", "HUGO BOSS AG"), Triple("GIS", "General Mills", "General Mills, Inc."),
        Triple("MNST", "Monster Beverage", "Monster Beverage Corporation"), Triple("SNAP", "Snap", "Snap Inc."), Triple("XYZ", "Block", "Block, Inc."),
        Triple("U", "Unity Software", "Unity Software Inc."), Triple("MTCH", "Match Group", "Match Group, Inc."), Triple("GAP", "Gap", "The Gap, Inc."),
        Triple("V", "Visa", "Visa Inc."), Triple("SHOP", "Shopify", "Shopify Inc."), Triple("DAL", "Delta Air Lines", "Delta Air Lines, Inc."),
        Triple("MRCY", "Mercury Systems", "Mercury Systems, Inc."), Triple("ZM", "Zoom", "Zoom Communications Inc."), Triple("W", "Wayfair", "Wayfair Inc."),
    )

    @Test fun schlagzeilenSammeln() {
        assumeTrue(aktiv("punkte"))
        val ziel = System.getenv("TRYFOLIO_PUNKTE_DATEI") ?: return
        val zeilen = ArrayList<String>()
        for ((symbol, name, lang) in werte) {
            for (sprache in listOf("de", "en")) {
                val deutsch = sprache == "de"
                val yahoo = runCatching { kotlinx.coroutines.runBlocking { api.news(symbol, sprache) } }.getOrDefault(emptyList())
                fun google(anfrage: String): List<MarketApi.NewsItem> = runCatching {
                    kotlinx.coroutines.runBlocking {
                        val b = api.feedBytes(Rss.googleSuche(anfrage, deutsch))
                        if (b == null) emptyList() else Rss.lesen(Rss.text(b), "Google News", Rss.Kategorie.UNTERNEHMEN, google = true).take(10)
                            .map { MarketApi.NewsItem(it.titel, it.link, it.zeit, "", it.herausgeber) }
                    }
                }.getOrDefault(emptyList())
                val begriffe = Wichtig.depotBegriffe(listOf(name), listOf(symbol))
                val bez = app.tryfolio.engine.WertNachrichten
                // VORHER: Kurzname als Suchbegriff, Filter nur bei Alltagsnamen
                val gAlt = google("\"" + Zweitnotiz.suchbegriff(name) + "\"")
                val yAltB = yahoo.filter { bez.bezogen(it.title, it.summary, begriffe) }
                val gAltB = if (begriffe.any { Wichtig.istAlltagsname(it) }) gAlt.filter { bez.bezogen(it.title, it.summary, begriffe) } else gAlt
                val alt = bez.zusammen(yAltB, gAltB, { it.title }, { it.published })
                // NACHHER: Anfrage mit vollem Namen oder Firmenwoertern, Firmenbezug je Meldung
                val gNeu = google(bez.googleAnfrage(name, deutsch))
                val yNeuB = yahoo.filter { bez.bezogen(it.title, it.summary, begriffe) && bez.firmenmeldung(it.title, it.summary, name, symbol, false) }
                val gNeuB = (if (begriffe.any { Wichtig.istAlltagsname(it) }) gNeu.filter { bez.bezogen(it.title, it.summary, begriffe) && bez.firmenmeldung(it.title, it.summary, name, symbol, true) }
                    else gNeu.filter { bez.firmenmeldung(it.title, it.summary, name, symbol, true) })
                val neu = bez.zusammen(yNeuB, gNeuB, { it.title }, { it.published })
                println("PUNKTE|$symbol|$sprache|yahoo=${yahoo.size}|googleAlt=${gAlt.size}|googleNeu=${gNeu.size}|alt=${alt.size}|neu=${neu.size}")
                for ((weg, liste) in listOf("V" to alt, "N" to neu)) for (m in liste)
                    zeilen += listOf(symbol, sprache, name, lang, weg, m.published.toString(), m.title.replace('\t', ' ').replace('\n', ' ')).joinToString("\t")
            }
        }
        File(ziel).writeText(zeilen.joinToString("\n"), Charsets.UTF_8)
        println("PUNKTE|geschrieben|${zeilen.size}")
    }
}
