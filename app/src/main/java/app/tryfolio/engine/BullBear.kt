package app.tryfolio.engine

// Bull and bear case of a stock (since 5.7): what speaks for and against the security, compiled automatically from headlines
// and metrics. Headlines are recognized by topics (lawsuits, investigations, allegations about the
// accounts, profit warnings, downgrades versus upgrades, record figures, orders etc.); metrics by
// fixed thresholds. Each statement names its reason, headlines stay attached as evidence. Since 5.91 each statement has
// a weight; the balance shows which side weighs more. Not a rating in the sense of a recommendation.
object BullBear {
    enum class Seite { BULL, BEAR }

    // Topics of the headlines; order = weight in the display (most important first per side).
    // gewicht: how heavily the statement counts in the balance (1 normal, 3 very heavy).
    enum class Thema(val seite: Seite, val gewicht: Double) {
        PLEITE(Seite.BEAR, 3.0), BILANZ(Seite.BEAR, 3.0), ERMITTLUNG(Seite.BEAR, 2.0), KLAGE(Seite.BEAR, 1.0),
        // [0.86] Planned laws, bans and requirements against the company or its industry (half: often a draft, outcome open)
        REGULIERUNG(Seite.BEAR, 0.5),
        // [0.86] Hearing before parliament, only with clearly negative wording (grilled, probe, allegations); without it no point
        ANHOERUNG(Seite.BEAR, 1.0), WARNUNG(Seite.BEAR, 2.0),
        ABSTUFUNG(Seite.BEAR, 1.0), RUECKRUF(Seite.BEAR, 1.0), PERSONAL(Seite.BEAR, 1.0), STELLENABBAU(Seite.BEAR, 0.5),
        // [0.84 precision] New topics from the sample: new shares, write-downs, failed studies, strikes (single weight each)
        KAPITALERHOEHUNG(Seite.BEAR, 1.0), ABSCHREIBUNG(Seite.BEAR, 1.0), STUDIE_NEGATIV(Seite.BEAR, 1.0), STREIK(Seite.BEAR, 1.0),
        UEBERNAHME(Seite.BULL, 1.0), PROGNOSE(Seite.BULL, 2.0), ZAHLEN(Seite.BULL, 1.5), AUFSTUFUNG(Seite.BULL, 1.0), ZULASSUNG(Seite.BULL, 1.5),
        STUDIE_POSITIV(Seite.BULL, 1.0),
        AUFTRAG(Seite.BULL, 1.0), AUSBAU(Seite.BULL, 1.0), RUECKKAUF(Seite.BULL, 1.0), KI(Seite.BULL, 1.0),
    }

    // Metric statements.
    enum class Kennzahl(val seite: Seite, val gewicht: Double) {
        ANALYSTEN_POSITIV(Seite.BULL, 1.0), WACHSTUM(Seite.BULL, 1.5), GEWINNWACHSTUM(Seite.BULL, 1.5), MARGE_HOCH(Seite.BULL, 1.0),
        NETTOKASSE(Seite.BULL, 1.0), CASHFLOW_POSITIV(Seite.BULL, 1.5), UEBERTROFFEN(Seite.BULL, 1.0), INSIDER_KAUFEN(Seite.BULL, 1.5),
        GEWINNE_STEIGEN(Seite.BULL, 1.0), FDA_ZULASSUNG(Seite.BULL, 1.0),
        NAHE_HOCH(Seite.BULL, 1.0), DIVIDENDE_SOLIDE(Seite.BULL, 1.0), RENDITE_HOCH(Seite.BULL, 1.0), BEWERTUNG_NIEDRIG(Seite.BULL, 1.0),
        ANALYSTEN_SKEPTISCH(Seite.BEAR, 1.0), ANALYSTEN_VERHALTEN(Seite.BEAR, 1.0), SCHRUMPFT(Seite.BEAR, 1.5), GEWINN_FAELLT(Seite.BEAR, 1.5), VERLUST(Seite.BEAR, 2.0),
        // Insider sales half: mostly planned sales under a plan (10b5-1) or for taxes on stock compensation, almost always present
        // for large values. Purchases out of one's own pocket say considerably more (Jeng et al. 2003, Lakonishok and Lee 2001)
        SCHULDEN(Seite.BEAR, 1.5), CASHFLOW_NEGATIV(Seite.BEAR, 1.5), VERFEHLT(Seite.BEAR, 1.0), INSIDER_VERKAUFEN(Seite.BEAR, 0.5),
        BEWERTUNG_HOCH(Seite.BEAR, 1.0), SCHWANKUNG(Seite.BEAR, 0.5), ZYKLISCH(Seite.BEAR, 0.5), DIVIDENDE_UNGEDECKT(Seite.BEAR, 1.0),
        LEERVERKAUF_HOCH(Seite.BEAR, 1.5), FDA_RUECKRUF(Seite.BEAR, 1.5), WEIT_UNTER_HOCH(Seite.BEAR, 1.0),
        // [0.77] Congress (90 days) and upgrades versus downgrades (30 days) as in the signals box of the security page.
        // [0.80] Both half: Congress trades are often portfolio reallocations by managers, a single rating change the opinion
        // of one firm. From a lead of two rating changes, the rating changes count in full (factor 2)
        KONGRESS_KAUFT(Seite.BULL, 0.5), STUFEN_HOCH(Seite.BULL, 0.5), KONGRESS_VERKAUFT(Seite.BEAR, 0.5), STUFEN_AB(Seite.BEAR, 0.5),
        // [0.77] Serious warning signs from the 8-K filings (restatement of financial statements, delisting notice, insolvency), 24 months
        WARNZEICHEN(Seite.BEAR, 2.0),
        // Balance sheet signs as counterpoints: Altman score in the distress zone, Beneish score above the threshold
        BILANZ_GEFAEHRDET(Seite.BEAR, 1.5), BILANZ_AUFFAELLIG(Seite.BEAR, 1.0),
        // Piotroski score of 0 to 3 from nine checks as a counterpoint (not for banks and insurers)
        PIOTROSKI_SCHWACH(Seite.BEAR, 1.0),
        // [0.88] Research firm versus its own 13F holdings: recommends buy and reduced in the same or following quarter (against),
        // recommends sell and increased (for). Moderate: one firm 0.75, two 1.0, three and more 1.25 (HausGegenlauf.faktor).
        HAUS_GEGENLAUF_KAUFEN(Seite.BEAR, 1.0), HAUS_GEGENLAUF_VERKAUFEN(Seite.BULL, 1.0),
        // [0.88] Share count (diluted) rose considerably year on year: new shares shrink the stake of existing shareholders
        VERWAESSERUNG(Seite.BEAR, 1.0),
        // [0912] Gaps of the balance (IDEEN-088 23 to 27), computation in BullBearLuecken: own volatility without beta, valuation light red,
        // balance sheet light yellow or red, price below the 200-day line with falling indicators, thin margin with profit falling over several years
        SCHWANKUNG_EIGEN(Seite.BEAR, 0.5), BEWERTUNG_ROT(Seite.BEAR, 1.0), BILANZ_AMPEL(Seite.BEAR, 1.0), TREND_ABWAERTS(Seite.BEAR, 1.0),
        MARGE_SCHRUMPFT(Seite.BEAR, 1.0),
        // [0912] New shares possible via contracts: ATM program, variable conversion price, authorized shares almost issued (VerwaesserungText)
        VERWAESSERUNG_VERTRAG(Seite.BEAR, 1.0),
    }

    data class Schlagzeile(val titel: String, val zeit: Long, val id: String)

    // One statement: topic of a headline (with evidence) or a metric (with values for the text).
    data class Punkt(val seite: Seite, val thema: Thema? = null, val kennzahl: Kennzahl? = null, val werte: List<Double> = emptyList(), val belege: List<Schlagzeile> = emptyList(), val faktor: Double = 1.0, val staerke: Double = 1.0, val faelle: List<HausGegenlauf.Fall> = emptyList()) {
        // Headline topics with several pieces of evidence count somewhat more (at most one and a half times)
        val gewicht: Double
            get() = thema?.let { it.gewicht * (1.0 + 0.25 * (belege.size - 1).coerceIn(0, 2)) * staerke } ?: kennzahl?.let { it.gewicht * faktor } ?: 1.0

        // Key for text and explanation
        val schluessel: String get() = thema?.name ?: kennzahl?.name.orEmpty()
    }

    enum class Stufe { KLAR_DAGEGEN, EHER_DAGEGEN, AUSGEWOGEN, EHER_DAFUER, KLAR_DAFUER }

    // Balance: share of the weights in favor among all weights, -100 (only against) to +100 (only for).
    // anzahl: number of points the balance arose from (0 = unknown, for instance for the balance of commodities).
    // eingeschraenkt: balance of the stock finder without headlines, Congress, upgrades and downgrades, warning signs and Beneish (RM-19)
    data class Waage(val wert: Int, val stufe: Stufe, val dafuer: Double, val dagegen: Double, val anzahl: Int = 0, val punkte: List<Punkt> = emptyList(), val eingeschraenkt: Boolean = false) {
        // From fewer than three points: a note is attached so that missing data do not look like a verdict
        val duenn: Boolean get() = anzahl in 1 until MIN_PUNKTE
    }

    const val MIN_PUNKTE = 3

    // [RM-13 to RM-15] Metrics that measure the same property together count at most as much as the cap:
    //  - Earnings and growth: revenue growth, earnings growth and rising earnings (for), shrinking revenue, falling earnings and loss (against)
    //  - Debt and balance sheet: high debt, distressed Altman score and weak Piotroski score (against)
    //  - Analysts: price target and rating versus upgrades and downgrades of the same firms (per side)
    // A cluster above the cap is cut to it proportionally (factor of the points); headline topics count individually.
    const val CLUSTER_GEWINN_MAX = 3.0
    const val CLUSTER_BILANZ_MAX = 2.5
    const val CLUSTER_ANALYSTEN_MAX = 1.5
    const val CLUSTER_TREND_MAX = 1.5

    private val CLUSTER: List<Pair<Double, Set<Kennzahl>>> = listOf(
        CLUSTER_GEWINN_MAX to setOf(Kennzahl.WACHSTUM, Kennzahl.GEWINNWACHSTUM, Kennzahl.GEWINNE_STEIGEN),
        CLUSTER_GEWINN_MAX to setOf(Kennzahl.SCHRUMPFT, Kennzahl.GEWINN_FAELLT, Kennzahl.VERLUST, Kennzahl.MARGE_SCHRUMPFT),
        CLUSTER_BILANZ_MAX to setOf(Kennzahl.SCHULDEN, Kennzahl.BILANZ_GEFAEHRDET, Kennzahl.PIOTROSKI_SCHWACH, Kennzahl.BILANZ_AMPEL),
        // [0912] Price decline from the high and downtrend below the 200-day line describe the same trend
        CLUSTER_TREND_MAX to setOf(Kennzahl.WEIT_UNTER_HOCH, Kennzahl.TREND_ABWAERTS),
        CLUSTER_ANALYSTEN_MAX to setOf(Kennzahl.ANALYSTEN_POSITIV, Kennzahl.STUFEN_HOCH),
        CLUSTER_ANALYSTEN_MAX to setOf(Kennzahl.ANALYSTEN_SKEPTISCH, Kennzahl.ANALYSTEN_VERHALTEN, Kennzahl.STUFEN_AB),
    )

    // Points with the caps of the clusters; the order stays, only the factor drops where a cluster is above its cap.
    fun cappedPoints(punkte: List<Punkt>): List<Punkt> {
        var aus = punkte
        for ((grenze, mitglieder) in CLUSTER) {
            val summe = aus.filter { it.kennzahl in mitglieder }.sumOf { it.gewicht }
            if (summe > grenze + 1e-9) {
                val teil = grenze / summe
                aus = aus.map { if (it.kennzahl in mitglieder) it.copy(faktor = it.faktor * teil) else it }
            }
        }
        return aus
    }

    fun balanceScale(roh: List<Punkt>, eingeschraenkt: Boolean = false): Waage? {
        val punkte = cappedPoints(roh)
        val plus = punkte.filter { it.seite == Seite.BULL }.sumOf { it.gewicht }
        val minus = punkte.filter { it.seite == Seite.BEAR }.sumOf { it.gewicht }
        if (plus + minus <= 0.0) return null
        val wert = Math.round((plus - minus) / (plus + minus) * 100).toInt()
        val stufe = when {
            wert <= -50 -> Stufe.KLAR_DAGEGEN
            wert < -15 -> Stufe.EHER_DAGEGEN
            wert <= 15 -> Stufe.AUSGEWOGEN
            wert < 50 -> Stufe.EHER_DAFUER
            else -> Stufe.KLAR_DAFUER
        }
        return Waage(wert, stufe, plus, minus, punkte.size, punkte, eingeschraenkt)
    }

    // [0.72] Balance from the numbers of the stock finder: the same evaluation and the same inputs as on the
    // security page (net margin, cash, debt, free cash flow, sector, number of analysts, quarterly results),
    // but without headlines, insider trend from the finder and FDA data. Only for values with a loaded profile: without a
    // profile, margin, growth and balance sheet are missing, the balance would be a different one.
    fun scaleFromFinderData(d: Aktienfinder.Daten, jetzt: Long): Waage? {
        if (!d.mitDetails) return null
        fun w(f: FinderVorlagen.Feld) = d.werte[f]
        val hatZahlen = d.kgv != null || d.kgvErwartet != null || d.kursziel != null || d.dividende != null || w(FinderVorlagen.Feld.UMSATZ_QUARTAL) != null
        if (!hatZahlen) return null
        val f = Fakten(
            // The finder knows the price target only as upside in percent, the facts compute with price and target; only
            // the ratio counts, so a price of 100 is enough
            kurs = 100.0,
            kursziel = d.kursziel?.let { pz -> 100.0 * (1.0 + pz / 100.0) } ?: 0.0,
            empfehlung = d.note ?: 0.0,
            analysten = d.analysten,
            umsatzWachstum = (w(FinderVorlagen.Feld.UMSATZ_QUARTAL) ?: 0.0) / 100.0,
            gewinnWachstum = (w(FinderVorlagen.Feld.GEWINN_QUARTAL) ?: 0.0) / 100.0,
            gewinnMarge = (d.marge ?: 0.0) / 100.0,
            kasse = d.kasse ?: 0.0,
            schulden = d.schulden ?: 0.0,
            freierCashflow = d.freierCashflow ?: 0.0,
            marktwert = d.boersenwert ?: 0.0,
            kgv = d.kgv ?: 0.0,
            kgvErwartet = d.kgvErwartet ?: 0.0,
            zumHoch = w(FinderVorlagen.Feld.HOCH52)?.let { 1.0 + it / 100.0 } ?: 0.0,
            dividendenRendite = (d.dividende ?: 0.0) / 100.0,
            eigenkapitalRendite = ((w(FinderVorlagen.Feld.ROE) ?: d.eigenkapitalRendite) ?: 0.0) / 100.0,
            beta = w(FinderVorlagen.Feld.BETA) ?: 0.0,
            ausschuettung = (w(FinderVorlagen.Feld.AUSSCHUETTUNG) ?: 0.0) / 100.0,
            branche = d.sektor,
            industrie = d.industrie,
            ergebnisse = d.ergebnisse,
            insider = d.insider,
            leerverkauf = d.leer,
            leerUs = d.leerUs,
            // [RM-19] Piotroski and Altman zone from the finder's balance sheet, as on the security page (Altman only in the distress zone;
            // the value itself is not available in the finder and appears nowhere there)
            rueckkaufRendite = (w(FinderVorlagen.Feld.RUECKKAUF_RENDITE) ?: 0.0).coerceAtLeast(0.0) / 100.0,
            roa = (w(FinderVorlagen.Feld.ROA) ?: 0.0) / 100.0,
            piotroski = d.fScore?.takeIf { it in 0.0..9.0 }?.let { Math.round(it).toInt() },
            altman = if (d.zone == Qualitaet.Zone.GEFAEHRDET) Double.NaN else null,
        )
        return balanceScale(evaluate(f, emptyList(), jetzt), eingeschraenkt = true)
    }

    data class Fakten(
        // Altman score (only in the distress zone) and Beneish score (only above the threshold); null otherwise
        val altman: Double? = null,
        val beneish: Double? = null,
        // Piotroski point score (0 to 9), only with at least six checkable points; null otherwise
        val piotroski: Int? = null,
        val kurs: Double = 0.0,
        val kursziel: Double = 0.0,
        // Mean of the recommendations: 1 buy to 5 sell; 0 unknown.
        val empfehlung: Double = 0.0,
        val analysten: Int = 0,
        // Fractions as decimal numbers (0,12 = 12 %), as Yahoo delivers them.
        val umsatzWachstum: Double = 0.0,
        val gewinnWachstum: Double = 0.0,
        val gewinnMarge: Double = 0.0,
        val kasse: Double = 0.0,
        val schulden: Double = 0.0,
        val freierCashflow: Double = 0.0,
        val marktwert: Double = 0.0,
        val kgv: Double = 0.0,
        val kgvErwartet: Double = 0.0,
        // Price relative to the 52-week high (0,9 = 10 % below); 0 unknown.
        val zumHoch: Double = 0.0,
        // Dividend yield and return on equity as fractions (0,03 = 3 %).
        val dividendenRendite: Double = 0.0,
        val eigenkapitalRendite: Double = 0.0,
        val beta: Double = 0.0,
        val ausschuettung: Double = 0.0,
        // [RM-16] Buybacks of the last fiscal year relative to market cap (0,02 = 2 %); 0 without a figure. Together with the dividend yield
        // this is the shareholder return (shareholder yield, Bewertungsmodelle085.shareholderYield).
        val rueckkaufRendite: Double = 0.0,
        // [RM-18] Return on total assets (net income divided by total assets of the last annual report, 0,07 = 7 %); 0 without a figure
        val roa: Double = 0.0,
        val branche: String = "",
        val industrie: String = "",
        // EPS of the last quarters: actual and expected.
        val ergebnisse: List<Pair<Double, Double>> = emptyList(),
        // Insider trend -100 to +100, null without data.
        val insider: Int? = null,
        // Sum of insider purchases in the window (USD or EUR); null without a figure. Small sums count less (insiderBuyFactor)
        val insiderKauf: Double? = null,
        // Short sales in percent, null without data. leerUs: share of the free float (US values); otherwise sum of the
        // published short positions relative to share capital.
        val leerverkauf: Double? = null,
        val leerUs: Boolean = false,
        // FDA over twelve months: first approvals and class I recalls (serious hazard); null without data.
        val fdaZulassungen: Int? = null,
        val fdaRueckrufe: Int? = null,
        // [0.77] Congress: purchases and sales of the last 90 days; upgrades and downgrades of the last 30 days; null without data.
        val kongress: Pair<Int, Int>? = null,
        val stufen: Pair<Int, Int>? = null,
        // [0.77] Number of serious warning signs of the last 24 months; null without loaded filings.
        val warnzeichen: Int? = null,
        // Headline topics that these warning signs already cover (warnThemen).
        val warnThemen: Set<Thema> = emptySet(),
        // [0.88] Increase of the diluted share count in the last fiscal year in percent (Kapitalverwendung.aktienPlus), null without a figure;
        // kapitalMeldungen: filings on new securities (shelf, 424B5, Item 3.02) of the last twelve months (AchtK.kapitalMeldungen)
        val aktienPlus: Double? = null,
        val kapitalMeldungen: Int = 0,
        // [0.84 precision] Name stem of the company (Gleichwerte.stamm): with it the balance recognizes whether the company is plaintiff,
        // buyer, analyst or target in a news item. Empty: the topics apply without looking at the role.
        val stamm: List<String> = emptyList(),
        // [0.86] Currency, country and legal form of the company (NewsZuordnung): news of a company with the same name elsewhere do not count. Null: no check.
        val zuordnung: NewsZuordnung.Kontext? = null,
        // [0.88] Firms that traded against their own recommendation (HausGegenlauf.faelle); empty without a finding or without data.
        val hausGegenlauf: List<HausGegenlauf.Fall> = emptyList(),
        // [0912] Inputs of points 23 to 27 (BullBearLuecken); null: none of these points
        val luecken: BullBearLuecken.Eingabe? = null,
    )

    // Topics whose occasion a serious warning sign from the 8-K already reports: restatement of financial statements covers the
    // accounting headlines, delisting notice and insolvency the bankruptcy headlines. arten: names of the types (AchtK.Art).
    fun warningTopics(arten: Collection<String>): Set<Thema> = buildSet {
        if ("KORREKTUR" in arten || "VERSPAETET" in arten) add(Thema.BILANZ)
        if ("DELISTING" in arten || "INSOLVENZ" in arten || "ABMELDUNG" in arten) add(Thema.PLEITE)
    }

    // [0.84] Building blocks for AUSBAU (expansion). WERK: word ending in "werk" (Recyclingwerk, Kraftwerk), but not Netzwerk, Handwerk, Regelwerk etc.
    private const val WERK = "\\w*(?<!netz)(?<!hand)(?<!kunst)(?<!regel)(?<!bau)(?<!schrift)(?<!spiel)(?<!uhr)(?<!gesamt)(?<!tag)(?<!lebens)(?<!meister)(?<!fort)(?<!ur)werk"
    private const val ANLAGE_DE = "(?:$WERK|\\w*fabrik\\w*|produktionsstätten?|produktionsstandorte?|produktionskapazität\\w*|kapazitäten|kapazität|rechenzentr\\w+|gigafactor\\w+)"
    private const val ANLAGE_EN = "(?:plants?\\b(?!-)|factor(?:y|ies)\\b(?! (?:outlet|store|orders?|activity|output|data|index|growth|sector|gate|reset|floor|worker))|" +
        "(?<!credit )(?<!loan )(?<!revolving )(?<!bridge )(?<!lending )facilit(?:y|ies)\\b|capacit(?:y|ies)\\b|refiner(?:y|ies)\\b|smelters?\\b|" +
        "data cent(?:er|re)s?\\b|manufacturing (?:site|base|footprint|operations)\\b|production (?:site|base|lines?)\\b)"
    private const val KEIN_ANLEGER_DE = "(?<!anleger )(?<!anlegern )(?<!investoren )(?<!fonds )(?<!sparer )"
    private const val KEINE_ANLAGEWERTE = "(?!.*\\b(?:aktien?|anleihen?|etfs?|krypto\\w*|bitcoin|immobilien\\w*|stocks?|shares|bonds?|startups?|treasur\\w+)\\b)"

    // Keyword rules for the headlines, German and English. Each rule needs word boundaries and a context that can carry the
    // statement: "betrug" as a verb ("Der Umsatz betrug 5 Mrd.", revenue amounted to 5 billion) is not fraud, "beats" as a brand is not a
    // result above expectations, "probe" and "outage" without qualification often mean space probes and power cuts.
    // THEMEN_MUSTER ignores upper and lower case, THEMEN_GENAU does not (the noun Betrug (fraud) is capitalized,
    // the verb is lowercase).
    private val THEMEN_MUSTER: Map<Thema, List<String>> = mapOf(
        Thema.PLEITE to listOf(
            "\\bbankrupt",
            "\\bchapter 11\\b",
            "\\bgoing concern\\b",
            "\\bdelist(s|ed|ing)?\\b",
            "\\binsolven",
            "\\bzahlungsunfähig",
        ),
        Thema.BILANZ to listOf(
            "\\baccounting (fraud|irregularit\\w*|scandal|probe|errors?|problems?|issues?|concerns?|restatement|manipulation|improprieties)\\b",
            "\\b(irregularit\\w*|concerns?|questions?|doubts?) (in|about|over|with|around) (its |the |their )?accounting\\b",
            "\\brestate(s|d|ment|ments)?\\b",
            // [0.84 precision] "fraud" alone also hits fraud against banks and fraud prevention: see THEMEN_ZUSATZ
            "\\bshort[- ]sellers? (report|attack|alleg\\w*|claims?|firm)\\b",
            "\\bshort report\\b",
            "\\bhindenburg research\\b",
            "\\bauditor (resign\\w*|quits|walks)\\b",
            "\\blate (annual |quarterly )?fil(ing|ings)\\b",
            "\\bdelays? (its )?(annual|quarterly)? ?(report|filing|results)\\b",
            "\\bbilanz(skandal|fälschung|manipulation|betrug)",
            "\\bwirtschaftsprüfer (legt|legen|tritt|treten|verweigert|verweigern|kündigt|kündigen|entzieht)",
            "\\btestat (verweigert|verwehrt|eingeschränkt)",
            "\\bgeschönt",
            "\\w+betrugs?\\b",
            "\\bbetrugs\\w*",
        ),
        Thema.ERMITTLUNG to listOf(
            "\\binvestigation\\b",
            "\\binvestigat(es|ed|ing)\\b",
            "\\bsubpoena",
            "\\bprobe (into|of)\\b",
            "\\b(internal|criminal|federal|regulatory|official|formal|fresh|widening|expanding) probe\\b",
            "\\bamid (an? |the )?(\\w+ )?probe\\b",
            "\\bprobes\\b(?! (mars|jupiter|the moon|venus|saturn|deep|space))",
            "\\b(?!(?:space|mars|lunar|moon|solar|nasa|deep|venus|jupiter|saturn|alien|robotic|atmospheric|soil|temperature|medical|ultrasound|depth|a|the|this|that|each|one|every|such|new) )\\w+ probe\\b",
            "\\b(sec|doj|ftc|eu|antitrust|criminal|federal|regulatory|government|congressional|regulators?) probe\\b",
            "\\b(sec|doj|ftc)\\b ?(investigat\\w*|subpoena\\w*|sues?|charges?|fines?|inquiry|lawsuit|complaint|settle\\w*|enforcement|scrutiny)",
            "\\b(charged|sued|fined|probed|investigated|subpoenaed) by (the )?(sec|doj|ftc|justice department)\\b",
            "\\bjustice department (probe|investigat\\w*|sues?|lawsuit|charges?|subpoena\\w*|antitrust)",
            "\\bantitrust (probe|case|lawsuit|suit|investigation|fine|charges?|scrutiny|trial|complaint|violation|regulators?|authorities)\\b",
            "\\bermittlung",
            "\\bermittler\\b",
            "\\buntersuchung(en)? (gegen|wegen)\\b",
            "\\bermittelt (\\S+ ){0,2}(gegen|wegen)\\b",
            "\\bermittelt (gegen|wegen)\\b",
            "\\bermitteln (gegen|wegen)\\b",
            "\\bkartellamt (prüft|ermittelt|verhängt|durchsucht|eröffnet|leitet)\\b",
            "\\bkartellstrafe",
            "\\bkartellverfahren",
            "\\bdurchsuchung",
            "\\bdurchsucht(e|en)? (die |das |mehrere )?(büro|zentrale|geschäftsräume|räume|firmenzentrale|filiale|standorte)",
            "\\brazzia\\b",
            "\\bstaatsanwalt",
            "\\bbafin prüft\\b",
        ),
        Thema.KLAGE to listOf(
            "\\blawsuits?\\b",
            "\\bclass action\\b",
            "\\bsues\\b",
            "\\bsued\\b",
            "\\blitigation\\b",
            "\\bverklagt",
            "\\bsammelklage",
            "\\bklage[nr]?\\b(?! (über|um))",
            "\\bklagt (gegen|auf)\\b",
        ),
        Thema.WARNUNG to listOf(
            "\\b(cuts?|lowers?|slashes|trims|reduces|withdraws|suspends) (its |their )?([\\w\$%.-]+ ){0,4}(guidance|outlook|forecasts?)\\b",
            "\\bprofit warning\\b",
            "\\b(falls?|fell|comes?|came) (up )?(short|shy)( of)? (\\w+ )?(estimates?|expectations?|forecasts?|consensus)\\b",
            "\\bearnings missed\\b",
            "\\bmiss(es|ed)? (by|analysts)\\b",
            "\\bmiss(es|ed)? (on )?(\\w+[’\\' ]?s? ){0,3}(estimates?|expectations?|forecasts?|earnings|revenue|sales|targets?|consensus|analysts|views)\\b",
            "\\bmiss(es|ed)? the mark\\b",
            "\\bgewinnwarnung",
            "\\bsenkt (die |seine |ihre )?(umsatz|gewinn)?prognose\\b",
            "\\bverfehlt (die |den |das )?(erwartungen|prognose|ziele?|schätzungen|analystenerwartungen|umsatzziel|gewinnziel|konsens)",
            "\\bkappt (die |seine |ihre )?prognose\\b",
        ),
        Thema.ABSTUFUNG to listOf(
            "\\bdowngrad(e|es|ed|ing)\\b",
            "\\bcuts price target\\b",
            "\\blowers price target\\b",
            "\\babgestuft\\b",
            "\\bsenkt (das )?kursziel",
            // [0.84 borderline cases] Only analyst and rating downgrades, not "Abstufungen beim Mieterschutz" (gradations in tenant protection): the title needs an analyst, rating or bank reference
            "^(?=.*(?:analyst|rating|moody|fitch|s&p|standard (?:and|&) poor|bonität|kreditwürdigkeit|kursziel|aktie|anleihe|empfehlung|bank\\b|banken|investmenthaus|underweight|sell\\b|kepler|berenberg|jefferies|barclays|\\bubs\\b|goldman|jpmorgan|morgan stanley|citigroup|\\bciti\\b|hsbc|warburg|baader|metzler|bernstein|bofa|exane|oddo|equinet|hauck)).*\\b(?:her)?abstufung",
        ),
        Thema.RUECKRUF to listOf(
            "\\brecall(s|ed)?\\b(?! election)",
            "\\brückruf",
            "\\bdata breach",
            "\\b(hacked|gehackt\\w*|hacker-?angriff\\w*|hacker-?attacke\\w*)\\b",
            "\\bhackers? (steal|stole|stolen|breach\\w*|attack\\w*|target\\w*|greifen|erbeuten|stehlen|legen|attackieren)\\b",
            "\\b(by|from|von) hackers?\\b",
            "\\bhackern\\b",
            "\\b(?!(?:life|tax|money|travel|growth|productivity|kitchen|content|marketing) )\\w+ hack\\b(?! (?:to|for|your|that|you|yourself))",
            "\\bcyber-?(angriff|attack)",
            "\\b(cloud|service|network|system|global|major|widespread|aws|azure|server|data center|it)[- ]outage\\b",
            "\\boutage (hits|affects|disrupts|knocks)\\b",
            "\\b(system|it|server|netz|service)-?ausfall",
        ),
        Thema.PERSONAL to listOf(
            "\\b(ceo|cfo|chief executive|vorstandschef|vorstandsvorsitzende[rn]?|finanzvorstand|konzernchef|firmenchef)\\b[\\w\\s.\\'’-]{0,30}?\\b(resigns|steps down|to step down|exits|departs|ousted|retires|tritt zurück|geht)\\b",
            // Departure or firing of the top management also without a title before the name ("Rauswurf von Jensen Huang",
            // "Board rules out return of founder", "interim CEO"), previously a leadership crisis stayed without a minus point.
            "\\b(resigns|resigned|steps? down|stepped down|quits|retires) as (ceo|chief executive|chairman|chair)\\b",
            "\\b(ousts?|ousted|fires?|fired|removes?|removed|dismisses|dismissed|sacks?|sacked) (its |the |long-?time )?(ceo|chief executive|founder|chairman|co-?founder)\\b(?!['’]s)(?! of\\b)",
            "\\b(ceo|chief executive|founder|co-?founder)( [\\w.'’-]+){0,2} (was|is|has been|been|gets|got) (ousted|fired|removed|dismissed|forced out|pushed out)\\b",
            "\\b(ceo|chief executive|founder|co-?founder) (ousted|fired|removed|dismissed|forced out|pushed out)\\b(?! up\\b)",
            "\\bboard (rules out|rejects|refuses|blocks|denies)\\b[\\w\\s.'’,-]{0,40}\\b(return|comeback|reinstat\\w*)( of| for)?( (the|its|former|ousted|long-?time))* (ceo|founder|chief executive|co-?founder|chairman)\\b",
            "\\b(interim|acting) (ceo|chief executive)\\b",
            "\\b(rauswurf|entlassung|abberufung|absetzung|rücktritt) (von |des |der |bei )?(\\S+ ){0,3}(ceo|konzernchef|vorstandschef|firmengründer|gründer|chef)\\b",
            "\\b(rauswurf|rücktritt|entlassung) (von |des |der )(?-i:\\p{Lu}\\p{L}+ \\p{Lu}\\p{L}+)",
            "\\b(verwaltungsrat|aufsichtsrat|vorstand)\\b[\\w\\s.\\'’,-]{0,40}\\b(schließt|schliesst|lehnt|verweigert|verwehrt)\\b[\\w\\s.\\'’,-]{0,30}\\brückkehr\\b",
            "\\b(übergangs|interims)-?(ceo|chef|vorstandschef)\\b",
            "\\bentlässt (\\S+ ){0,2}(ceo|cfo|konzernchef|vorstandschef|firmenchef|finanzvorstand|chef|chefin|gründer|firmengründer)\\b",
            "\\brücktritt (des|von) (ceo|cfo|vorstandschefs|konzernchefs|finanzvorstands)",
        ),
        // [0.84] Job cuts separated from departure at the top: half weight, because they lower costs and are often a restructuring
        Thema.STELLENABBAU to listOf(
            "\\blay(s|ing)? off\\b",
            "\\blayoffs?\\b",
            "\\bjob cuts\\b",
            "\\bjob losses\\b",
            "\\bredundanc(y|ies)\\b",
            "\\bcuts? jobs\\b",
            "\\bcuts? (about |around |some |more than |over )?[\\d,%.]+ ?(jobs|positions)\\b",
            "\\bcuts? [\\d.]+% of [\\w\\s]{0,30}(workers|employees|workforce|staff)\\b",
            "\\b(eliminates?|sheds?|axes|slashes) (about |around |some |more than |over |up to )?[\\d,]+ (\\w+ )?(jobs|positions|roles)\\b",
            "\\bstellenabbau\\b",
            "\\b(personal|arbeitsplatz)abbau\\b",
            "\\babbau von [\\d.]+ stellen",
            "\\bstreicht (\\S+ ){0,3}(stellen?|arbeitsplätze)\\b",
            "\\bstellen ab\\b",
            "\\bstellenstreichung",
            "\\bstellen (streichen|abbauen)\\b",
            "\\bentlässt (\\S+ ){0,3}(\\d[\\d.]*|hunderte|tausende|dutzende|mitarbeiter\\w*|beschäftigte\\w*|angestellte\\w*|arbeitnehmer|stellen)\\b",
            "\\b(massen)?entlassungen\\b",
        ),
        Thema.UEBERNAHME to listOf(
            "\\btakeover",
            "\\bto acquire\\b",
            "\\bacquisition offer\\b",
            "\\bbuyout\\b",
            "\\bübernahme(angebot|offerte|gespräche|kampf|pläne|plänen)\\b",
            "\\bübernahme (von|durch|soll|wird|ist|steht|scheitert)\\b",
            "-übernahme\\b",
            "\\bübernahme (ab|abgelehnt)\\b",
            "\\bübernimmt (den |die |das )?(konkurrent|rivale|wettbewerber|hersteller|anbieter|spezialist)",
        ),
        Thema.PROGNOSE to listOf(
            "\\b(raises?|raised|lifts?|lifted|boosts?|boosted|hikes?|hiked|ups) (its |their )?(?!(?:mortgage|rate|rates|inflation|gdp|growth|economic|global|price) )([\\w\$%.-]+ ){0,4}(guidance|outlook)\\b",
            "\\b(raises?|raised|lifts?|lifted|boosts?|boosted|hikes?|hiked|ups) (its |their )?(?!(?:mortgage|rate|rates|inflation|gdp|growth|economic|global|price) )([\\w\$%.-]+ ){0,3}(earnings|profit|revenue|sales) forecasts?\\b",
            "\\bhebt (die |seine |ihre )?(umsatz|gewinn)?prognose\\b",
            "\\berhöht (die |seine |ihre )?(umsatz|gewinn)?prognose\\b",
        ),
        Thema.ZAHLEN to listOf(
            "\\bbeats (estimates|expectations|forecasts|consensus|analysts?|views|the street|earnings|revenue|profit expectations|on (earnings|revenue|sales))\\b",
            "\\btops (\\w+ ){0,3}(estimates|expectations|forecasts|consensus)\\b",
            "\\b(topped|beat) (\\w+ )?(estimates|expectations|forecasts|consensus)\\b",
            "\\bearnings (beat|topped)\\b",
            "\\bbeat (analysts|wall street)\\b",
            "\\brecord (revenue|quarter|sales|profit|earnings)\\b",
            "\\brekord(umsatz|gewinn|quartal|ergebnis|absatz|zahlen)",
            "\\brekord (bei|beim) (umsatz|gewinn|absatz|ergebnis)",
            "\\bübertrifft (die |den )?\\w*(erwartungen|prognosen?|schätzungen|konsens)",
        ),
        Thema.AUFSTUFUNG to listOf(
            "\\bupgrades? [a-z.&\\' ]{0,40}? to (buy|overweight|outperform|neutral|equal.weight|market perform|sector perform|hold|positive|strong buy|accumulate)\\b",
            "\\bupgraded (to|by|at)\\b",
            "\\banalyst upgrades?\\b",
            "\\braises price target\\b",
            "\\bhochgestuft\\b",
            "\\bhebt (das )?kursziel",
            "\\bkaufempfehlung",
        ),
        Thema.ZULASSUNG to listOf(
            "\\bfda (approval|approves)\\b",
            "\\bwins approval\\b",
            "\\bzulassung (für|von|durch|erteilt)\\b",
            "\\berhält (die |eine )?zulassung\\b",
            "\\b(fda|ema)-zulassung",
        ),
        Thema.AUFTRAG to listOf(
            "\\b(wins|win|awarded|secures|lands|signs|inks|bags) (a |an |the )?([\$€£]?[\\d.,]+ ?(million|billion|m|b|bn)? )?(\\w+ ){0,3}contracts?\\b",
            "\\bcontract (win|award)s?\\b",
            "\\bpartnership (with|between)\\b",
            "\\bpartners with\\b",
            "\\b(signs|inks|strikes|wins|lands|secures|announces) (a |an )?(\\w+ ){0,2}deal (with|worth)\\b",
            "\\b(wins|receives|secures|lands) (an? )?(\\w+ )?orders? (from|worth)\\b",
            "\\bgroßauftrag",
            "\\b(milliarden|rekord)auftrag",
            "\\bauftrag (von|für|über|im wert)\\b",
            "\\berhält (einen |den )?aufträge?\\b",
            "\\bgewinnt (den )?auftrag\\b",
            "\\bauftragsgewinn",
            "\\b(sprung|plus|anstieg) beim [\\w-]*auftragseingang",
            "\\bpartnerschaft (mit|zwischen)\\b",
            "\\bkooperation (mit|zwischen)\\b",
            "\\bkooperiert mit\\b",
        ),
        // [0.84] Expansion, new construction and large investments in plants, factories, capacities. Not meant: a country's grid expansion,
        // reduction of debt, extending a lead or leadership, housing construction, financial investment (stocks, bonds), money loans ("credit facility").
        Thema.AUSBAU to listOf(
            "\\b(baut|erweitert|vergrößert|verdoppelt|errichtet|eröffnet|weiht|bauen|erweitern|errichten|eröffnen) (\\S+ ){0,4}$ANLAGE_DE\\b(?!(?: \\S+){0,2} (ab|zurück)\\b)",
            "\\bneue[sn]? (\\S+ )?(?:$WERK|\\w*fabrik\\w*|produktionsstätte\\w*|produktionsstandort\\w*|rechenzentr\\w+|gigafactor\\w+)\\b",
            "\\b$ANLAGE_DE(?: \\S+){0,3} (ausgebaut|erweitert|vergrößert|verdoppelt)\\b",
            "\\b(kapazitäts|werks|produktions)ausbau\\b",
            "\\bausbau (des |der |von |seines |ihres |am |im )?(\\S+ ){0,2}(?:$WERK|\\w*fabrik\\w*|produktion\\w*|kapazität\\w*|rechenzentr\\w+)\\b",
            "\\bkapazitäten? (\\S+ ){0,2}(aus(zu)?bauen|erweitern|erweitert|ausgebaut|vergrößern)\\b",
            "\\b$KEIN_ANLEGER_DE(investiert|investieren) $KEINE_ANLAGEWERTE(\\S+ ){0,4}(milliarden|millionen|mrd|mio)\\b\\.?(?: \\S+){0,3} (in|am|im|für|bis) " +
                "(\\S+ ){0,4}(?:$WERK|\\w*fabrik\\w*|produktion\\w*|kapazit\\w*|rechenzentr\\w*|standort\\w*|gigafactor\\w*|chip\\w*|batterie\\w*|ki|künstliche intelligenz)\\b",
            "\\b(milliarden|millionen)-?investitionen?\\b$KEINE_ANLAGEWERTE",
            "\\b(expands?|expanding|expanded|expansion of|doubles|triples|boosts|increases|adds|ramps up|scales up|enlarges) (its |their |the |a |an |new |additional |more )*(\\S+ ){0,3}$ANLAGE_EN",
            "\\b(to build|builds|will build|plans to build|breaks ground on|starts construction (?:of|on)|begins construction (?:of|on)) (an? |the |its |their |another |two |three |four |five |new |first |second )*(\\S+ ){0,3}$ANLAGE_EN",
            "\\b(opens?|opened|opening|unveils|inaugurates) (an? |the |its |their |another |two |three |four |five )*(new |first |second |additional )(\\S+ ){0,2}$ANLAGE_EN",
            "\\bnew (\\S+ ){0,2}(?:plants?\\b(?!-)|factor(?:y|ies)\\b(?! (?:outlet|store|orders?|activity|output|data|index|growth|sector|gate|reset|floor|worker))|gigafactor(?:y|ies)|refiner(?:y|ies)|data cent(?:er|re)s?)\\b",
            "\\b(invests?|investing|commits?|pledges?|earmarks?) $KEINE_ANLAGEWERTE(\\S+ ){0,3}[\\\$€£]?[\\d.,]+ ?(million|billion|mln|bn|m|b)\\b(?: \\S+){0,2} (in|into|to expand|to build|to boost|for) " +
                "(\\S+ ){0,5}(?:$ANLAGE_EN|expansion\\b|ai infrastructure\\b)",
        ),
        Thema.RUECKKAUF to listOf(
            "\\bbuybacks?\\b",
            "\\brepurchase",
            "\\b(raises|hikes|boosts) (its )?dividend\\b",
            "\\brückkauf",
            "\\beigene aktien zurück\\b",
            "\\berhöht (die |seine |ihre )?dividende\\b",
        ),
        Thema.KI to listOf(
            "\\bai (demand|server|chip|boom|orders|growth)",
            "\\bki[- ](nachfrage|boom|server|chip|rechenzentren)",
        ),
    )

    private val THEMEN_GENAU: Map<Thema, List<String>> = mapOf(
        Thema.BILANZ to listOf(
            "\\bBetrugs?\\b(?!\\s+(der|die|das|den|im|in|rund|etwa|knapp|nur|insgesamt|\\d))",
        ),
    )

    // [0.84 precision] Further patterns from the sample of the balance (WaageStichprobeWerkzeug, 196 values). A separate list so that the
    // original patterns above stay. Each pattern is bounded (no open repetitions), the tests run with a 5 s time limit.
    private val THEMEN_ZUSATZ: Map<Thema, List<String>> = mapOf(
        // Fraud only with reference to the company as the accused or to accounting and securities, not "Betrug an Banken" (fraud against banks) or fraud prevention
        Thema.BILANZ to listOf(
            "\\b(accounting|securities|financial|corporate|tax|investor|earnings|revenue|wire|insurance|mortgage) fraud\\b",
            "\\b(accused of|charged with|alleged|allegations? of|admits?|pleads? guilty to|probe into|investigation into|faces?|committed) (\\S+ ){0,2}fraud\\b",
            "\\bfraud (allegations?|charges?|scandal|probe|investigation|lawsuit|claims?|trial|conviction)\\b",
        ),
        Thema.ERMITTLUNG to listOf(
            "\\bfined\\b",
            "\\bfines? (of )?[\$€£]?[\\d.,]+",
            "\\b(hits?|slaps?|slapped|hit) (\\S+ ){0,4}with (a |an )?[\$€£]?[\\d.,]+ ?(million|billion|m|bn|b)? ?(fine|penalty)\\b",
            "\\bpenalty of [\$€£]?[\\d.,]+",
            "\\b(geldbuße|geldbusse|bußgeld|bussgeld|strafzahlung)\\w*",
            "\\bprobe (finds|found|reveals|shows|concludes)\\b",
            "\\b(asks?|urges?|calls? on|orders?|demands?|launches?) (\\S+ ){0,4}to investigate\\b",
            "\\b(fda|behörde|behörden|aufsicht|bafin|eu-kommission) untersucht\\b",
            // [0.84 borderline cases] Official measure without a keyword: exclusion from programs, markets and tenders, revocation of licenses
            "\\b(suspend\\w*|bans?|banned|bars?|barred|debar\\w*|blacklist\\w*|expel\\w*|exclud\\w*|disqualif\\w*) (\\S+ ){0,4}from (\\S+ ){0,3}(program(me)?s?|schemes?|contracts?|bidding|tenders?|procurement|federal|government|public|markets?|exports?|imports?|trading|sales|lists?|registry|visa|funding|medicare|medicaid|network|lending|listing|exchange|operating|operations|sector|industry|participat\\w*|doing business|selling)\\b",
            "\\b(revokes?|revoked|suspends?|suspended|strips?|stripped|withdraws?|withdrew|pulls?) (\\S+ ){0,3}(licen[cs]es?|authori[sz]ations?)\\b",
            "\\b(suspendiert|sperrt|schließt|schliesst) (\\S+ ){0,3}(von|aus) (\\S+ ){0,3}(programm\\w*|ausschreibung\\w*|auftragsvergabe|handel|vergabe\\w*)\\b",
        ),
        Thema.KLAGE to listOf(
            "\\b(shareholders|investors|users|customers|consumers|states|employees|parents|authors|publishers|artists|families|groups?|residents|victims|workers) sue\\b",
            "\\bto sue\\b",
            "\\bsuing\\b",
            "\\bsuit (alleges|claims|accuses|against|filed)\\b",
        ),
        Thema.WARNUNG to listOf(
            "\\bverfehlen (die |den |das )?(erwartungen|prognose|ziele?|schätzungen|analystenerwartungen|konsens)",
            "\\benttäusch\\w* (\\S+ ){0,3}(zahlen|quartal\\w*|ergebnis\\w*|erwartungen|ausblick|umsatz|gewinn)\\b",
            "\\benttäuscht (in|bei|mit|beim|im|auf)\\b",
            "\\b(kappt|senkt|dämpft|reduziert|streicht) ((?!und |bestätigt|trotz|auf |[^\\s,]*,)\\S+ ){0,3}(\\w+-)?(?:(?:jahres|gewinn|umsatz|ergebnis|mittelfrist|margen|absatz|ebit|ebitda)(?:ziele?|prognose)|ziele|prognose|ausblick)\\b(?! bestätigt)",
            "\\bprognose(n)?(senkung|kürzung|anpassung)\\b",
            "\\b(guidance|outlook|forecast)s? (cut|reduction|lowered|slashed|trimmed)\\b",
            "\\b(lags?|lagged|trail(s|ed)?) (\\S+ ){0,2}estimates\\b",
            "\\b(swings?|swung|slips?|slipped|falls?|fell) (back )?(in)?to (a |an )?(net |quarterly )?loss\\b",
            "\\b(rutscht|rutschen|fällt|gerät) (\\S+ ){0,2}in die (roten zahlen|verlustzone)\\b",
            "\\brote zahlen\\b",
        ),
        // dpa-AFX analyses ("senkt X auf 'Sell'", "hebt Ziel fuer X", "stuft X ab") and price targets in euro and dollar
        Thema.ABSTUFUNG to listOf(
            "\\bsenkt (\\S+ ){0,4}auf '?(sell|underweight|reduce|underperform|neutral|hold|halten|verkaufen|market-?perform|sector-?perform|equal-?weight|marktperformer|negative|negativ)\\b",
            "\\bsenkt (das |den |die |seine |ihre )?(\\S+ ){0,3}(ziel|kursziel|fairen wert)\\b",
            "\\bstuft (\\S+ ){0,4}(herab|ab)\\b",
            "\\bstreicht (\\S+ ){0,3}(kaufempfehlung|empfehlungsliste)\\b",
            "\\b(cuts?|lowers?|slashes|reduces|trims|slashed|lowered) (\\S+ ){0,3}price targets?\\b",
            "\\b(cuts?|lowers?|slashes|reduces|trims|slashed|lowered) (\\S+ ){0,3}target price\\b",
            "\\bprice target (cut|lowered|slashed|reduced)\\b",
            "\\btarget cut\\b",
            "\\brät (?!(?:nicht|niemandem|keinesfalls|davon|von)\\b)(\\S+ ){0,3}zum verkauf\\b",
        ),
        Thema.AUFSTUFUNG to listOf(
            "\\bhebt (\\S+ ){0,4}auf '?(buy|overweight|outperform|kaufen|kauf|add|accumulate|strong buy|übergewichten|positiv)\\b",
            "\\bhebt (das |den |die |seine |ihre )?(\\S+ ){0,3}(ziel|kursziel|fairen wert)\\b",
            "\\bstuft (\\S+ ){0,4}hoch\\b",
            "\\b(raises?|lifts?|boosts?|hikes?|increases) (\\S+ ){0,3}(price targets?|target price)\\b",
            "\\bprice target (raised|lifted|hiked|boosted)\\b",
            "\\brät (?!(?:nicht|niemandem|keinesfalls|davon|von)\\b)(\\S+ ){0,3}zum kauf\\b",
        ),
        Thema.RUECKRUF to listOf(
            "\\bdatenleck\\w*|\\bdatenpanne\\b|\\bdatendiebstahl\\b",
            "\\b(data|security|cyber|customer data|privacy) (breach|incident|leak|exposure)s?\\b",
            "\\bbreach(es|ed)? (of|exposing|affecting|compromising) [\\d,. ]+(million |thousand )?(records|accounts|customers|users|people)\\b",
            "\\b(tech|technical|technology|multi-?day|days-long|three-day|major|massive|historic|huge|widespread|nationwide|systems?|app|website|online|payment|banking|computer) outages?\\b",
            "\\boutage (enters|leaves|continues|persists|stretches|lasts|locks|strands)\\b",
        ),
        Thema.PERSONAL to listOf(
            "\\b(co-?chef|co-?ceo|mitgründer|firmengründer|konzernchef\\w*|vorstandschef\\w*|chefin|chef)\\b[\\w\\s.'’-]{0,45}?\\b(geht zum|tritt (\\S+ ){0,2}ab|verlässt (das |den |die |seinen |ihren )?(unternehmen|konzern|firma|posten|spitze|vorstand|haus|bank)|hört auf|steht vor dem aus)\\b",
            "\\b(chefwechsel|führungswechsel|vorstandswechsel|ceo-wechsel)\\b",
            // [0.84 borderline cases] Leadership change without names ("SEC Form 8-K: Leadership")
            "\\b8-k\\b[^.]{0,40}\\b(leadership|departures?|resignations?|executive (changes?|officers?)|change in (management|control))\\b",
            "\\bleadership (changes?|transitions?|shake-?ups?|departures?|exits?|turmoil|reshuffle)\\b",
            "\\b(executive|management|c-suite) (departures?|exits?|shake-?ups?|turnover|reshuffle|changes?)\\b",
            "\\bwechsel (an|in) der (konzern|firmen|unternehmens)?spitze\\b",
        ),
        Thema.STELLENABBAU to listOf(
            "\\bworkforce (cuts?|reductions?)\\b",
            "\\bstaff cuts\\b",
            "\\bheadcount (cuts?|reductions?)\\b",
            "\\bcuts? (its |the )?workforce\\b",
            "\\bstreicht (\\S+ ){0,5}(stellen?|arbeitsplätze|jobs)\\b",
            "\\babbau\\b[^.]{0,45}\\bstellen\\b",
            "\\bwerks?schließung\\w*|\\bwerks?schliessung\\w*|\\bstandortschließung\\w*",
            "\\b(schließt|schließen|schliesst|stilllegung|stillegung|schließung|schliessung)\\b[^.]{0,30}\\b(werk\\w*|standort\\w*|fabrik\\w*|produktionsstätte\\w*)\\b",
            "\\blegt (\\S+ ){0,6}werke? (\\S+ ){0,3}still\\b",
            "\\b(closes|closing|to close|shutters?|shuttering|idles|idling|shuts down) (\\S+ ){0,3}(plants?|factor(y|ies)|mills?|refiner(y|ies)|smelters?)\\b",
        ),
        Thema.KAPITALERHOEHUNG to listOf(
            "\\bkapitalerhöhung\\w*|\\bbezugsrechtsemission\\w*|\\bcapital increase\\b|\\brights (issue|offering)\\b",
            "\\b(announces|launches|prices|priced|pricing|files|filed|plans|proposes|proposed|upsizes) (an? |its |a proposed )?([\$€£]?[\\d.,]+ ?(million|billion|m|bn|b)?( of)? )?((underwritten|public|secondary|follow-on|registered direct|at-the-market|common stock|common share|equity|stock|share|ordinary share) )+(offering|sale|issuance|raise)\\b(?! of (\\S+ ){0,2}(notes|bonds|debentures|debt))",
            "\\b(equity|common stock|share|stock) offering\\b",
            "\\bat-the-market\\b|\\bstock atm\\b|\\batm (program|offering)\\b|\\bequity units?\\b|\\bequity raise\\b",
            "\\bdilution\\b|\\bdilutive\\b|\\bverwässer\\w*",
            "\\bregisters? [\\d,. ]+(million |billion )?shares for resale\\b",
            "\\b(prices|announces|launches|proposes|plans|files|upsizes) (\\S+ ){0,4}convertible (senior )?(notes|bonds)\\b",
        ),
        Thema.ABSCHREIBUNG to listOf(
            "\\b(write-?downs?|write-?offs?)\\b",
            "\\b(writes?|wrote|writing) (off|down) (\\S+ ){0,3}([\$€£]|\\d|billion|million|bn|goodwill|assets?|value|investments?|stake|unit|loans?|inventory|inventories)",
            "(?<!hearing )(?<!visual )(?<!cognitive )(?<!mobility )(?<!speech )\\bimpairments?\\b",
            "\\b(takes?|taking|books?|booking|posts?|flags?|braces for|warns of|signals?) (a |an )?(\\S+ ){0,3}(hit|charge|writedown|impairment) (of )?(up to |about |around |roughly )?[\$€£]?[\\d.,]+",
            "abschreibung\\w*|wertberichtigung\\w*|\\bwertminderung\\w*|\\bsonderbelastung\\w*",
        ),
        Thema.STUDIE_NEGATIV to listOf(
            "\\b(fails?|failed|misses|missed|flops?|flopped) (to )?(meet |hit |show |reach )?(its |the |primary |main )?(primary |main )?(end ?points?|trial|study|test)\\b",
            "\\b(trial|study|phase [123][ab]?) (fails|failed|flops|miss(es|ed)|halted|stopped|discontinued|terminated)\\b",
            "\\b(halts?|discontinues?|terminates?|scraps?|axes|abandons?) (the |its )?(\\S+ ){0,2}(trial|study|phase [123][ab]?)\\b",
            "\\bcomplete response letter\\b|\\bclinical hold\\b",
            "\\bfda (rejects?|rejected|declines?|refuses?|delays?|delayed|pushes back|issues? (a )?(rejection|warning letter))\\b",
            "\\bfda (\\S+ ){0,3}(extends?|extended|delays?|delayed) (\\S+ ){0,3}(review|decision|timeline|date)\\b",
            "\\bextends? (the )?(pdufa|review)\\b|\\bpdufa (date )?(extension|delay)\\b",
            "\\bfda (decision|review|approval|action) (extended|delayed|postponed|pushed)\\b",
            "\\bgescheiterte[rnms]? (schlüssel|phase|studie|zulassungsstudie)\\w*",
            "\\bstudie (scheitert|gescheitert|verfehlt)\\b|\\bzulassung (verzögert|abgelehnt|verweigert)\\b",
        ),
        Thema.STUDIE_POSITIV to listOf(
            "\\b(meets?|met|hits?|achieves?|achieved|reaches|reached) (its |the |both |all )?((primary|main|key|co-?primary) (end ?points?|goal|objective)|(\\S+ )?end ?points?)\\b",
            "\\b(positive|encouraging|strong|promising|successful|impressive) (phase [123]|topline|top-line|trial|study|interim|clinical|pivotal|late-stage)\\b",
            "\\b(positive|encouraging|promising|successful|impressive) (topline |top-line |trial |clinical |interim |pivotal |phase [123][ab]? )(data|results)\\b",
            "\\b(extends|prolongs|improves) (overall )?survival\\b",
            "\\b(cuts|reduces|lowers) (the )?risk of (death|progression|disease progression|heart attacks?|relapse)\\b",
            "\\b(trial|study|overall survival) (win|success|victory|benefit)\\b(?! rate)",
            "\\b(shows?|showed|demonstrates?|demonstrating) (promise|efficacy)\\b",
            "\\boutshines\\b[^.]{0,30}\\bstud(y|ies)\\b",
            // [0.84 borderline cases] "Presents Phase 1b Data ... Demonstrating Reductions" and "Cut Sleep Apnea Severity by Up to 60%" (clinical reference in the title required)
            "^(?=.*\\b(?:phase [123][ab]?|trials?|clinical|patients|topline|top-line|apnea|endpoints?|biomarkers?|placebo)\\b).*\\b(?:demonstrat(?:es|ing|ed)|showing|shows?|showed|achiev(?:es|ing|ed)|deliver(?:s|ing|ed)) (?:\\w+ ){0,3}(?:reductions?|improvements?|decreases?|statistically significant|clinically meaningful|durable|sustained)\\b",
            "\\b(?:cuts?|reduces?|lowers?|improves?|slashes|decreases?) (?:\\S+ ){0,4}?(?:severity|symptoms?|events|episodes|tumou?r (?:size|burden)|ahi|hba1c|a1c|blood pressure|viral load|relapse rates?|seizures?|exacerbations?|body weight|hot flashes|migraine days) (?:\\S+ ){0,2}by (?:up to |about |nearly |over |more than |as much as )?\\d+ ?%",
            "\\bstudie (erfolgreich|positiv)\\w*|\\bprimären endpunkt (erreicht|erfüllt)|\\bzeigt (anhaltende )?wirkung\\b",
        ),
        Thema.STREIK to listOf(
            "\\bwarnstreik\\w*|\\bstreik\\w*|\\blegen? (\\S+ ){0,8}die arbeit nieder\\b",
            "\\b(workers|union|unions|employees|pilots|machinists|autoworkers|dockworkers|teamsters|staff|nurses|drivers|miners|crews?) (\\S+ ){0,3}strike\\b",
            "\\bstrike (action|ballot|vote|threat|looms?|begins?|began|continues|escalates?|deepens?|enters)\\b",
            "\\bwalk-?outs?\\b(?! (of|from) (the )?(talks|meeting|meetings|negotiations))|\\bwork stoppages?\\b",
        ),
        Thema.PROGNOSE to listOf(
            "\\bhebt ((?!und |bestätigt|trotz|auf |[^\\s,]*,)\\S+ ){0,5}(\\w*prognose|jahresziele?|gewinnziele?|umsatzziele?|ergebnisziele?|ausblick|mittelfristziele?)\\b(?! bestätigt)",
            "\\berhöht ((?!und |bestätigt|trotz|auf |[^\\s,]*,)\\S+ ){0,3}(\\w+-)?(umsatz|gewinn|ergebnis|jahres|ebit|ebitda)?-?(prognose|ziele?|ausblick)\\b(?! bestätigt)",
            "\\b(prognose|gewinnziel|ausblick|jahresziele?) (erhöht|angehoben|hochgesetzt|nach oben)\\b",
            "\\bprognose(n)?(erhöhung|anhebung)\\b|\\bprognose steigt\\b",
            "\\b(wird|ist|zeigt sich|zeigen sich) (etwas |deutlich |wieder )?optimistischer\\b",
            "\\b(raises?|raised|lifts?|lifted|hikes?|hiked|boosts?) (its |their )?(\\d{4}|full-year|annual|fiscal|profit|earnings|revenue|sales)( \\S+){0,2} (forecasts?|targets?)\\b",
        ),
        Thema.ZAHLEN to listOf(
            "\\b(beats?|beating|topped|tops|top|surpass(es|ed)?|exceed(s|ed)?|smash(es|ed)?) (\\S+ ){0,2}(estimates|expectations|forecasts|consensus|earnings)\\b",
            "\\b(sales|revenue|earnings|profit|eps) beat\\b",
            "\\b(profits?|earnings|revenues?|sales)( \\S+){0,2} (surge|jump|soar|climb|hit|reach)s? (to )?(a )?(record|all-time high)\\b",
            "\\brecord[- ]breaking (quarter|results|revenue|sales|profit|earnings|3q|q[1-4])",
            "\\brecord (net |total |quarterly |annual |full-year |adjusted )+(revenue|sales|profit|earnings)",
            "\\b(revenue|sales|profit|earnings)s? records?\\b",
            "\\büber (den )?erwartungen\\b|\\bschlägt (die )?erwartungen\\b|\\büberrascht (positiv|mit (gewinnplus|gewinnsprung|zahlen|rekord\\w*))",
            "\\b(verdient|setzt|steigert|wächst|liefert|erzielt|legt zu|steigt)( \\S+){0,4} (mehr|besser|stärker|höher)( um)? als erwartet\\b",
        ),
        Thema.ZULASSUNG to listOf(
            "\\b(fda|ema|chmp|nmpa|mhra|pmda|health canada)\\b( [\\w-]+){0,4} (approval|approves|approved|clearance|clears|cleared|nod|backing|backs|recommends|recommendation|positive opinion)\\b",
            "\\bapproved by (the )?(fda|ema|health canada|mhra|nmpa|pmda|european commission|chmp)\\b",
            "\\b(wins|gets|secures|receives|earns|obtains) (\\w+ ){0,3}(fda|ema|regulatory|eu|european) (approval|clearance|nod)\\b",
        ),
        Thema.AUFTRAG to listOf(
            "\\b(wins|won|lands|landed|secures|secured|books|booked|bags|bagged|clinches|clinched|captures|receives|received|snags|nabs|finalizes?|finalis(e|es)|seals|sealed|signs|signed|inks|inked)\\b (a |an |the |its |new |first |another |landmark |record |major |big |huge )*([\$€£]?[\\d.,]+[- ]?(million|billion|mln|bln|bn|m|b|mrd|mio)?[- ]?)?([\\w'’-]+ ){0,4}(orders?|deals?|contracts?)\\b",
            "\\bawards? ([\\w'’.-]+ ){0,5}([\$€£]?[\\d.,]+ ?(m|b|bn|million|billion)? ?)?([\\w'’-]+ ){0,4}contracts?\\b",
            "\\bpartnered with\\b|\\bteams? up with\\b|\\bjoins forces with\\b",
            "\\b(milliarden|rekord|groß|riesen)aufträg",
        ),
        Thema.RUECKKAUF to listOf(
            "\\bbuy[- ]?backs?\\b|\\b(buys|buying|bought) back\\b",
            "rückk(a|ä)uf",
        ),
        Thema.KI to listOf(
            "\\b(ai|ki)[- ](nachfrage|boom|server|chips?|rechenzentren|demand)\\b",
        ),
    )

    // Additional conditions of the topics (title only)
    private val RECALLS_ERINNERN = Regex(
        "\\brecalls? (how|when|that|the (day|time|moment|first|last)|being|seeing|watching|her|his|their|growing|going)\\b" +
            "|\\b(woman|man|veteran|survivor|fan|coach|player|official|mother|father|teacher|neighbou?r)s? recalls?\\b",
        RegexOption.IGNORE_CASE,
    )
    private val ERMITTLUNG_ENDE = Regex(
        "\\b(closes|closed|closure|ends|ended|drops|dropped|concludes|concluded|clears|cleared|wraps up|abandons)\\b[^.]{0,30}\\b(probe|investigation|inquiry|antitrust)\\b" +
            "|\\b(probe|investigation|inquiry) (closed|closure|ended|dropped|concluded|wraps)\\b|\\bno charges\\b|\\bohne anklage\\b" +
            "|\\b(ermittlungen?|verfahren) (eingestellt|beendet|abgeschlossen)\\b|\\bstellt (die )?ermittlungen ein\\b",
        RegexOption.IGNORE_CASE,
    )
    private val VERGLEICH = Regex("\\b(settle(s|d|ment|ments)?|vergleich)\\b", RegexOption.IGNORE_CASE)
    private val ZAHLT = Regex("\\b(pay|pays|paying|to pay|agrees to pay|zahlt|zahlen|must pay|fined|bußgeld|strafe)\\b", RegexOption.IGNORE_CASE)
    private val FRAGE_OHNE_TAT = Regex("\\b(files?|filed|beantragt|stellt antrag|declares|declared|enters|entered)\\b", RegexOption.IGNORE_CASE)
    private val UEBERNAHME_GESCHEITERT = Regex(
        "\\b(blocks?|blocked|blockiert|untersagt|scheitert|gescheitert|platzt|geplatzt|verbietet|calls? off|called off|abandons?|abandoned|" +
            "withdraws?|withdrew|aufgegeben|beendet|ends? (bid|takeover|pursuit))\\b|\\b(sagt|sagen|gibt|geben) (\\S+ ){0,3}(ab|auf)\\b|\\bende (der |von )?(übernahme|übernahme-)",
        RegexOption.IGNORE_CASE,
    )
    private val STELLEN_GEMISCHT = Regex(
        "\\b(\\d[\\d.,]*|neue|tausende|hunderte|zusätzliche\\w*) (neue )?(jobs|stellen|arbeitsplätze|arbeitsplätzen)( \\S+){0,2} (zu )?(schaffen|schafft|aufbauen|aufbaut|entstehen)\\b" +
            "|\\b(schafft|schaffen|schuf|baut auf|bauen auf)\\b( \\S+){0,2} (\\d[\\d.,]*|neue|tausende|hunderte|zusätzliche\\w*) (neue )?(jobs|stellen|arbeitsplätze|mitarbeiter)\\b" +
            "|\\bcreat(es|e|ing|ed)\\b( \\S+){0,2} [\\d,.]+ (new )?(jobs|positions|roles)\\b|\\b(adds?|hires?|hiring) [\\d,.]+( new)? (jobs|workers|employees|staff|people)\\b|\\bnew jobs\\b",
        RegexOption.IGNORE_CASE,
    )
    private val STELLEN_ABWEHR = Regex(
        "\\b(keine|kein|keinen|ohne|verhindert?|verhindern|abgewendet|abwenden|ausgeschlossen|garantier\\w*|verzicht\\w* auf)\\b( \\S+){0,3} (werks?schließung\\w*|werks?schliessung\\w*|standortschließung\\w*|stellenabbau|stellenstreichung\\w*|entlassungen|massenentlassungen|schließungen)" +
            "|\\b(abkommen|vereinbarung|pakt|einigung|zusage|garantie|tarifvertrag|beschäftigungssicherung|schutz)\\b[^.]{0,40}\\b(gegen|vor|zur verhinderung von|ohne)\\b[^.]{0,20}(werks?schließung|werks?schliessung|stellenabbau|standortschließung|entlassungen|schließungen)" +
            "|\\b(no|avert\\w*|prevent\\w*|avoids?|avoiding|rules? out|ruled out|without|spar(?:es|ed|ing)|saves?|saved|pledges? (?:no|not to)|vows? (?:no|not to)|moratorium on)\\b( \\S+){0,3} (layoffs?|job cuts|plant closures?|factory closures?|closures?|redundanc\\w+|firings?|plant shutdowns?|closing plants?|clos(?:e|ing) (?:its |any |the )?plants?)\\b" +
            "|\\b(agreement|deal|pact) (against|to avoid|to prevent)\\b( \\S+){0,3} (layoffs?|job cuts|closures?|plant closures?)",
        RegexOption.IGNORE_CASE,
    )
    private val FAIR_VALUE = Regex("\\bfair value\\b", RegexOption.IGNORE_CASE)
    private val STREIK_ENDE = Regex(
        "\\bstrikes? (ends?|ended|over|averted|called off|settled)\\b|\\b(ends?|ended|averts?|averted|calls? off|called off|settles?|settled|suspends?) (\\S+ ){0,3}strike\\b" +
            "|\\bstreik\\w* (beendet|endet|abgewendet|ausgesetzt)\\b|\\bbeendet (\\S+ ){0,2}streik",
        RegexOption.IGNORE_CASE,
    )
    private val ANALYSE_SAMMEL = Regex("\\bupgrades? (&|and) downgrades?\\b", RegexOption.IGNORE_CASE)
    private val PLEITE_FREMD = Regex("\\b(?i:bankrupt|insolvent|insolventen?|insolventer|pleite)\\s+([\\p{Lu}][\\w&.'’-]*(?:\\s+[\\p{Lu}][\\w&.'’-]*){0,3})")


    // ---- [0.86] Guides, regulation, significance and duplicates

    // Guides and explainer articles: say how to do something or what you need to know, and report no event
    private val RATGEBER = Regex(
        "\\bso (?:finden|erkennen|prüfen|schützen|sparen|nutzen|bekommen|beantragen|kündigen|melden|reagieren|machen|wehren|sichern|holen|sehen|lesen|verstehen|schalten|aktivieren|löschen|ändern|richten|gelingt|klappt|können) (?:sie|man|du|ihr|dich|sich|anleger)\\b|\\bso (?:geht'?s|geht es|funktioniert)\\b" +
            "|\\bwie (?:sie|man|du|ihr)\\b|\\btipps?\\b|\\bratgeber\\b|\\bchecklisten?\\b|\\banleitung\\b|\\bschritt[- ]für[- ]schritt\\b|\\bfaq\\b|\\bfragen und antworten\\b|\\bq ?(?:&|and) ?a\\b" +
            "|\\bwas (?:sie|anleger|verbraucher|kunden|sparer|aktionäre|nutzer|eltern|mieter|investoren) (?:\\S+ ){0,6}?(?:wissen|beachten)\\b" +
            "|\\b(?:das|dies) (?:müssen|sollten) (?:sie|anleger|verbraucher|kunden|sparer|aktionäre|investoren) (?:jetzt |nun )?(?:wissen|beachten)\\b" +
            "|\\b(?:darauf|worauf) (?:müssen |sollten |sollte )?(?:sie|anleger|verbraucher|kunden|sparer|investoren) (?:jetzt )?(?:müssen |sollten )?achten\\b" +
            "|\\bhow to\\b|\\bhow (?:you|investors|shoppers|customers|consumers) can\\b|\\bwhat (?:you|investors|shoppers|customers|consumers|to|shareholders) (?:need to |should |must |have to )?(?:know|expect)\\b" +
            "|\\bexplainer\\b|\\bexplained\\s*${'$'}|\\bexplained:|\\b\\d+ (?:tips|ways|things|steps|reasons|questions)\\b" +
            "|\\bguide to\\b|\\bchecklist\\b|\\bstep-by-step\\b|\\bthings to know\\b|\\bwhat happens (?:if|when)\\b|\\bshould you (?:buy|sell|invest|hold)\\b" +
            "|\\b\\d+ (?:dinge|gründe|wege|punkte|fehler|aktien|aspekte)\\b|^prediction\\b|\\bprediction:",
        RegexOption.IGNORE_CASE,
    )

    // Valuation articles ("Stock Looks Reasonably Priced After ...", "Could Be 7% Undervalued After ..."): opinion on the price, not an event of the company
    private val BEWERTUNGSTEXT = Regex(
        "\\b(?:under|over)valued\\b|\\bfair value\\b|\\b(?:looks?|look) (?:reasonabl\\w+|expensive|cheap|attractive|pricey)\\b|\\breasonably priced\\b|\\bstock (?:may|could|might) (?:look|be)\\b|\\bstock looks\\b",
        RegexOption.IGNORE_CASE,
    )

    // Question title: ends with a question mark and begins with a decision or why question word ("Did You Already Miss X Stock?")
    private val FRAGEWORT_ANFANG = Regex(
        "^\\s*(?:is|are|can|could|should|will|would|did|does|do|warum|wieso|weshalb|why|ist|sind|kann|soll|wird|steht)\\b",
        RegexOption.IGNORE_CASE,
    )

    private fun isQuestionTitle(titel: String): Boolean {
        val t = titel.trim()
        return t.endsWith("?") && FRAGEWORT_ANFANG.containsMatchIn(t)
    }

    // Collective news ("Disney's Beat Expectations, Home Depot's New CEO, ..." and price roundups with several percentage values) say nothing about a single company
    private fun isRoundupHeadline(titel: String): Boolean =
        (Regex("[’']s\\b").findAll(titel).count() >= 2 && titel.count { it == ',' } >= 2) || (titel.contains(';') && Regex("\\d\\s?%").findAll(titel).count() >= 2)

    // Forecasts or estimates on commodities and the economy ("UBS cuts gold price forecasts") are not a company forecast
    private val FREMDE_PROGNOSE = Regex(
        "\\b(?:gold|silver|oil|brent|crude|copper|bitcoin|commodity|commodities|price|prices|inflation|gdp|economic|economy|growth|rate|rates|goldpreis|ölpreis|zins|konjunktur|wachstums)(?:\\s+price)?\\s+(?:forecasts?|outlook|estimates?|prognose\\w*|erwartung\\w*)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Company appears only as the source at the end ("... : Deutsche Bank", "... - Reuters")
    private fun isOnlySourceAtEnd(ft: String, firma: List<Regex>): Boolean {
        val treffer = firma.flatMap { it.findAll(ft).toList() }
        if (treffer.isEmpty()) return false
        return treffer.all { m -> Regex("[:|\\-–]\\s*$").containsMatchIn(ft.substring(0, m.range.first)) && ft.substring(m.range.last + 1).trim().isEmpty() }
    }

    // Consumer warning lists and guides on product recalls in general (the company is only the marketplace)
    private val VERBRAUCHER_RUECKRUF = Regex(
        "\\bproduktwarnung\\w*|\\bwarnungen? (?:zu|vor|für) (?:\\S+ ){0,2}produkt\\w*|\\b(?:gefährliche|unsichere)[nrms]? produkte?\\b|\\b(?:dangerous|unsafe) products?\\b|\\bproduct safety\\b" +
            "|\\bconsumer (?:alerts?|warnings?)\\b|\\bverbraucherschutz\\w*|\\bverbraucherzentrale\\w*|\\brückrufe? (?:aktuell|im überblick|der woche|diese woche|liste)\\b|\\brückruflisten?\\b" +
            "|\\brecalls? (?:this week|roundup|list|tracker)\\b|\\b(?:gekauft|verkauft|angeboten|bestellt|sold|bought) (?:bei|auf|über|on|at|via)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Fraud in the name of the company (phishing, forged emails): the company is not the victim of a data breach
    private val MARKENMISSBRAUCH = Regex(
        "\\b(?:phishing|betrugsmasche\\w*|fake-?(?:mails?|shops?|anrufe?|nachrichten|sms)|scams?|scammers?|betrüger\\w*|im namen von|impersonat\\w+|spoof\\w+|smishing|vishing)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val AUSBAU_GEGENWIND = Regex(
        "\\bläuft sturm\\b|\\bgesetz\\w*|\\bverbot\\w*|\\bklagen?\\b|\\bklage\\w*|\\bgegen (?:den |die |das |einen |eine |geplante[nrm]? )?(?:bau|ausbau|neubau|werk)\\w*" +
            "|\\b(?:lawsuits?|sues|sued|bills?|lawmakers?|regulators?|moratorium|opposition|protests?|bans?|banned|blocks?|blocked|crackdown)\\b|\\bbürgerinitiative\\w*|\\bwiderstand\\b|\\bproteste?\\b",
        RegexOption.IGNORE_CASE,
    )

    private val REG_ENTLASTUNG = Regex(
        "\\b(?:subvention\\w*|förder\\w*|steuervorteil\\w*|steuergutschrift\\w*|entlastung\\w*|lockert|lockerung|abschaffung|abgeschafft|aufgehoben|aufhebung|subsid\\w+|incentives?|tax credits?|grants?|relief|exemptions?|rollback|repeal\\w*|eases|loosens?|scraps|waives?|lifts? (?:the )?ban)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val STREIK_ABWEHR = Regex(
        "\\b(?:gegen|ohne|verhindern|vermeiden|abwenden) (?:\\S+ ){0,2}streiks?\\b|\\bstreiks? (?:ausgeschlossen|vermieden)\\b|\\bstrike (?:threat )?(?:averted|avoided)\\b" +
            "|\\b(?:against|avoid(?:s|ing)?|prevent\\w*|deter\\w*|without|no) (?:\\S+ ){0,2}strikes?\\b",
        RegexOption.IGNORE_CASE,
    )

    // New topic patterns: regulation as a further point in the same list
    private val THEMEN_086: Map<Thema, List<String>> = mapOf(
        Thema.STREIK to listOf(
            "\\bbestreik\\w*",
            "\\b(?:go|goes|went|going|gone) on strike\\b|\\bon strike\\b|\\bwalk(?:s|ed)? off the job\\b|\\bstrikes? (?:at|in) (?-i:[A-Z])",
        ),
        Thema.RUECKRUF to listOf(
            "\\bcyber-?security (?:incident|breach|attack|event)s?\\b|\\bsicherheitsvorfall\\w*",
            "\\bruft (?:\\S+ ){0,5}?(?:fahrzeuge|autos|wagen|modelle|produkte|geräte|chargen|akkus|ladegeräte|artikel|fahrräder|scooter|waschmaschinen|maschinen)\\w* (?:\\S+ ){0,3}zurück\\b",
            "\\bruft (?:\\S+ ){0,3}?(?:\\d[\\d.]*|alle|tausende|hunderttausende|mehrere) (?:\\S+ ){0,3}zurück\\b",
        ),
        Thema.ANHOERUNG to listOf(
            "^(?=.*\\b(?:hearing|anhörung|testif\\w+|grilled|vorgeladen|befragt|befragen|capitol hill)\\b)(?=.*\\b(?:grill\\w*|probe|vorwürfe|vorwurf|accus\\w+|scrutiny|tough questions|spion\\w*|espionage|smuggl\\w*|kritik|criticis\\w+|harsch\\w*)\\b).*",
        ),
        Thema.PROGNOSE to listOf(
            "\\bhöher(?:e|en|er)? (?:\\S+ )?(?:prognose|ziele?|ausblick|jahresziele?)\\b",
            "\\bguidance (?:upgrade|raised|hike)\\b|\\bupgraded guidance\\b",
        ),
        Thema.WARNUNG to listOf(
            "\\b(?:vorsichtig|schwach|enttäuschend|gesenkt|niedrig|trüb)\\w* (?:\\S+ )?\\w*(?:prognose|ausblick)\\b",
            "\\b(?:cuts?|slash\\w*|suspends?|scraps?|halves) (?:its |the |their )?(?:quarterly |annual |interim )?dividend\\b|\\bdividend cut\\b|\\bkürzt (?:die |seine |ihre )?dividende\\b|\\bstreicht (?:die |seine |ihre )?dividende\\b|\\bdividendenkürzung\\w*",
        ),
        Thema.RUECKKAUF to listOf(
            "\\b(?:raises?|raised|hikes?|hiked|boosts?|boosted|increases?|increased|lifts?|lifted) (?:its |the |their )?(?:quarterly |annual |interim )?dividend\\b|\\bdividend (?:increase|hike)\\b|\\berhöht (?:die |seine |ihre )?dividende\\b|\\bdividendenerhöhung\\w*",
        ),
        Thema.KLAGE to listOf(
            "\\bverklag\\w*",
        ),
        Thema.UEBERNAHME to listOf(
            "\\bübernimmt (?:\\S+ ){0,4}(?:mehrheit|kontrolle)\\b|\\b(?:mehrheit|kontrolle) (?:an|bei)\\b|\\btakes? (?:majority|control)\\b|\\bmajority stake\\b",
        ),
        Thema.ZAHLEN to listOf(
            "\\bübertroffene[nr]? (?:gewinn|umsatz|analysten|ergebnis|quartals|markt)\\w*erwartungen\\b|\\bübertrifft (?:die )?(?:gewinn|umsatz|analysten|ergebnis|quartals|markt)\\w*erwartungen\\b",
        ),
        Thema.AUFSTUFUNG to listOf(
            "\\b(?:upgrades?|raises|hebt|hochgestuft)\\b[^.]{0,40}\\b(?:to|auf) ['‘’\"]?(?-i:AAA|AA[+-]?|A[+-]?|BBB[+-]?|BB[+-]?|B[+-]?)['’\"]?(?![\\w])",
        ),
        Thema.REGULIERUNG to listOf(
            "\\b(?:plant|planen|beschließt|beschließen|verabschiedet|verabschieden|fordert|fordern|droht mit|drohen mit|erwägt|erwägen|diskutiert|verschärft|verschärfen|erlässt|bereitet) (?:\\S+ ){0,4}?(?:\\S*-)?(?:gesetz\\w*|verbote?s?|regulierung\\w*|vorschrift\\w*|auflagen?|sondersteuer\\w*|abgabe\\w*|strafzölle?|beschränkung\\w*)\\b",
            "\\b(?:gesetzentwurf|gesetzesentwurf|gesetzesinitiative|gesetzespläne|regulierungspläne|verbotspläne|strengere (?:regeln|auflagen|vorgaben|vorschriften|gesetze)|neue (?:regeln|auflagen|vorschriften|vorgaben|regulierung)\\w*)\\b",
            "\\b(?:läuft sturm|wehrt sich|protestiert|kämpft) gegen (?:\\S+ ){0,3}?(?:gesetz\\w*|verbot\\w*|regeln|auflagen|vorschriften|pläne|regulierung)\\b",
            "\\b\\w*verbot\\w*\\b|\\bverboten\\b|\\buntersagt\\b",
            "\\b(?:city|state|eu|council|commission|government|parliament|senate|congress|legislature|ministry|authorities|mayor|governor|new york|california|brussels|beijing)\\b(?: \\S+){0,3} (?:proposes?|plans?|drafts?|introduces?|unveils?|weighs?|considers?|pushes?|advances?|approves?|passes|votes? (?:for|on)|threatens?|moves? to)\\b(?: \\S+){0,4} (?:laws?|bills?|legislation|regulations?|rules|bans?|taxes|levy|levies|restrictions?|curbs?|tariffs?)\\b",
            "\\b(?:bill|law|legislation|rules|ban) (?:would|could|aims? to|seeks? to|targets?|threatens?|to (?:ban|curb|limit|restrict|tax|force|require))\\b",
            "\\b(?:lawmakers?|regulators?|legislators?) (?:target|propose|want|seek|move|eye|push|weigh|consider|unveil|draft|plan)\\b",
            "\\bcrackdown on\\b",
            "\\bnew (?:rules|laws?|regulations?|restrictions?) (?:for|on|target(?:ing|s)?|aimed at)\\b",
            "\\b(?:fights?|opposes?|lobbies against|slams|blasts|pushes back (?:on|against)) (?:\\S+ ){0,3}(?:proposed |new |planned )?(?:laws?|bills?|rules|regulations?|bans?)\\b",
        ),
    )

    // Weakening signals: a match lowers the strength of the news item without dropping it entirely
    private val SCHWACH_STARK = Regex(
        "\\bkaum\\b|\\bgering(?:e|er|en|es|fügig\\w*)?\\b|\\bvereinzelt\\w*|\\bminimal\\w*|\\bnur wenige\\b|\\bgerücht\\w*|\\brumou?rs?\\b|\\bspekulation\\w*|\\bspeculat\\w+|\\bangeblich\\b|\\bunbestätigt\\w*|\\bunconfirmed\\b" +
            "|\\b(?:barely|hardly|scant|little|limited|low turnout|small number)\\b|\\breports? transactions (?:under|in)\\b|\\bprogress of (?:the |its )?share buy-?back\\b|\\bdirectors?'? dealings?\\b|\\bstimmrechtsmitteilung\\w*",
        RegexOption.IGNORE_CASE,
    )
    private val SCHWACH_UNSICHER = Regex(
        "\\b(?:könnte|könnten|dürfte|dürften|möglicherweise|eventuell|vielleicht|mögliche[rnms]?|might|could|possibly|potentially|potential|perhaps)\\b|\\bmay\\b(?! \\d)",
        RegexOption.IGNORE_CASE,
    )
    private val KAUM = Regex("\\bkaum\\b", RegexOption.IGNORE_CASE)

    // Minimum strength from which a piece of evidence counts, and highest number of pieces of evidence per point
    const val STAERKE_MIN = 0.5
    const val MAX_BELEGE = 2

    // Strength of a news item for a topic: 1 normal, weakened by rumors, conditional and "barely". For takeovers, rumors are the topic itself.
    fun strengthOf(titel: String, t: Thema): Double {
        var s = 1.0
        if (SCHWACH_STARK.containsMatchIn(titel) && (t != Thema.UEBERNAHME || KAUM.containsMatchIn(titel))) s *= 0.4
        if (t != Thema.UEBERNAHME && SCHWACH_UNSICHER.containsMatchIn(titel)) s *= 0.7
        // Questions in the title ("... Can It Escape the Aluminum Bears?") are commentary, the news item counts less for that
        if (titel.contains('?')) s *= 0.7
        return s
    }

    private val TITEL_PRAEFIX = Regex(
        "^\\s*(?:\\[[^\\]]{1,20}\\]\\s*|(?:analyse-flash|round-?up|update|korrektur|wdh|eilmeldung|exklusiv|exclusive|breaking|just in|developing|dpa-afx|dpa|reuters|afp|aktie im fokus|aktien im fokus|aktien frankfurt|aktien europa|aktien schweiz|pressemitteilung|press release|ots|analyse|video|live|ticker|newsblog|kommentar|nachrichten)(?:\\s*\\d{0,2})(?:/[\\p{L}-]+)*\\s*[:|\\-–]\\s*)+",
        RegexOption.IGNORE_CASE,
    )

    // Title for display without prefixes such as "ROUNDUP:", "dpa-AFX:" or "UPDATE 2-"
    fun displayHeadline(titel: String): String = titel.replace(TITEL_PRAEFIX, "").trim().ifEmpty { titel }

    // Old and new price value in price target news ("to $108 from $107", "von 470 auf 475", "auf 150 Kronen (145)"): below 3 % change is meaningless
    private val ZIEL_EN = Regex("\\b(?:to|at)\\s+[$€£]?\\s?(\\d[\\d.,]*)\\s*(?:\\w+\\s+)?(?:from|vs\\.?)\\s+[$€£]?\\s?(\\d[\\d.,]*)", RegexOption.IGNORE_CASE)
    private val ZIEL_DE_VON = Regex("\\bvon\\s+(\\d[\\d.,]*)\\s*(?:\\p{L}+\\s+)?auf\\s+(\\d[\\d.,]*)", RegexOption.IGNORE_CASE)
    private val ZIEL_DE_KLAMMER = Regex("\\bauf\\s+(\\d[\\d.,]*)\\s*(?:\\p{L}+\\s+)?\\(\\s*(\\d[\\d.,]*)\\s*\\)", RegexOption.IGNORE_CASE)

    private fun parsePriceValue(s: String): Double? {
        val t = s.trimEnd('.', ',')
        val p = t.lastIndexOf('.')
        val k = t.lastIndexOf(',')
        val z = when {
            p >= 0 && k >= 0 -> if (p > k) t.replace(",", "") else t.replace(".", "").replace(',', '.')
            k >= 0 -> if (t.length - k - 1 == 3) t.replace(",", "") else t.replace(',', '.')
            p >= 0 -> if (t.length - p - 1 == 3) t.replace(".", "") else t
            else -> t
        }
        return z.toDoubleOrNull()
    }

    internal fun isTrivialPriceTarget(titel: String): Boolean {
        fun smallForm(alt: String, neu: String): Boolean {
            val a = parsePriceValue(alt) ?: return false
            val n = parsePriceValue(neu) ?: return false
            return a > 0.0 && kotlin.math.abs(n - a) / a < 0.03
        }
        ZIEL_EN.find(titel)?.let { m -> return smallForm(m.groupValues[2], m.groupValues[1]) }
        ZIEL_DE_VON.find(titel)?.let { m -> return smallForm(m.groupValues[1], m.groupValues[2]) }
        ZIEL_DE_KLAMMER.find(titel)?.let { m -> return smallForm(m.groupValues[2], m.groupValues[1]) }
        return false
    }

    // Set of words of a title without prefixes such as "ROUNDUP:" or "dpa-AFX:" for the comparison
    internal fun titleWords(titel: String): Set<String> =
        titel.replace(TITEL_PRAEFIX, "").lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()

    internal fun isSimilar(a: Set<String>, b: Set<String>): Boolean {
        val klein = minOf(a.size, b.size)
        if (klein == 0) return false
        val gemeinsam = a.count { it in b }
        if (klein < 4) return a == b
        // at least three common long words (same stem up to seven letters), at least half of the shorter news item
        val sa = a.filter { it.length >= 6 }.map { it.take(7) }.toSet()
        val sb = b.filter { it.length >= 6 }.map { it.take(7) }.toSet()
        val lang = sa.count { it in sb }
        if (lang >= 3 && lang.toDouble() / minOf(sa.size, sb.size) >= 0.5) return true
        // same beginning of at least five words ("Visa schliesst Geschaeftsjahr mit Rekordumsatz ab - Aktie ..."): the same news item
        if (klein >= 6 && a.take(5) == b.take(5)) return true
        return gemeinsam.toDouble() / klein >= 0.85 || gemeinsam.toDouble() / (a.size + b.size - gemeinsam) >= 0.7
    }

    // Same or almost same news items (title with prefix or addition): only the first in the list remains (list: newest first)
    internal fun deduplicateHeatmap(liste: List<Schlagzeile>): List<Schlagzeile> {
        val behalten = ArrayList<Pair<Schlagzeile, Set<String>>>()
        for (s in liste) {
            val w = titleWords(s.titel)
            if (behalten.none { isSimilar(it.second, w) }) behalten += s to w
        }
        return behalten.map { it.first }
    }

    private val THEMEN: Map<Thema, List<Regex>> = Thema.entries.associateWith { t -> (THEMEN_MUSTER[t].orEmpty() + THEMEN_ZUSATZ[t].orEmpty() + THEMEN_086[t].orEmpty()).map { Regex(it, RegexOption.IGNORE_CASE) } }
    private val THEMEN_EXAKT: Map<Thema, List<Regex>> = THEMEN_GENAU.mapValues { (_, l) -> l.map { Regex(it) } }

    // Topics of a headline (without looking at the company).
    fun topicsOf(titel: String): List<Thema> = topicsOf(titel, null)

    // Topics of a headline with a view of the company (name stem, Gleichwerte.stamm): plaintiff, analyst, buyer or target of a
    // takeover and bankruptcies of other companies then do not count against or for it.
    fun topicsOf(titel: String, stamm: List<String>): List<Thema> = topicsOf(titel, companyNamePatterns(stamm).takeIf { it.isNotEmpty() }, nameCollisions(stamm))

    internal fun topicsOf(titel: String, firma: List<Regex>?, koll: List<Kollision> = emptyList()): List<Thema> {
        // [0.86] Guides and explainer articles ("So finden Sie", "How to") report no event of the company
        if (RATGEBER.containsMatchIn(titel) || BEWERTUNGSTEXT.containsMatchIn(titel) || isQuestionTitle(titel) || isRoundupHeadline(titel)) return emptyList()
        // Symbols in parentheses ("Volkswagen (XTRA:VOW3) Sues ...") do not disturb the role check
        val ft = if (firma == null) "" else fold(titel.replace(Regex("\\s*\\([A-Za-z]+:[A-Za-z0-9.]+\\)"), ""))
        if (firma != null && isOnlySourceAtEnd(ft, firma)) return emptyList()
        // [0.84 borderline cases] If the title names the company only as a collision ("Visa Filings", "RTX 5090") or as a gas station/dealer, it does not belong to it
        if (firma != null && isOnlyForeign(ft, firma, koll)) return emptyList()
        val fa = firma?.joinToString("|") { "(?:" + it.pattern + ")" }.orEmpty()
        val roh0 = Thema.entries.filter { t ->
            // [0.84 borderline cases] Mixed news (new jobs and cuts) and defense ("Abkommen gegen Werksschliessungen", agreement against plant closures) are not pure job cuts
            !(t == Thema.STELLENABBAU && (STELLEN_GEMISCHT.containsMatchIn(titel) || STELLEN_ABWEHR.containsMatchIn(titel))) &&
            // A warning of attacks (the company warns, nothing happened to it) is not a data breach or outage (round 8b, 980)
            !(t == Thema.RUECKRUF && WARNUNG.containsMatchIn(titel)) &&
                // [0.84 precision] "recalls" as remembering ("woman recalls venomous sting") is not a product recall
                !(t == Thema.RUECKRUF && RECALLS_ERINNERN.containsMatchIn(titel)) &&
                // A news item that chips are no longer being delivered is not demand from AI (round 8b, 991)
                !(t == Thema.KI && KI_VERBOT.containsMatchIn(titel)) &&
                // [0.84] A cancelled, stopped or postponed construction is not an expansion
                !(t == Thema.AUSBAU && AUSBAU_VERBOT.containsMatchIn(titel)) &&
                // [0.86] Legislative plans, lawsuits and resistance ("Amazon laeuft Sturm, New York plant Gesetz") are headwind, not an expansion
                !(t == Thema.AUSBAU && AUSBAU_GEGENWIND.containsMatchIn(titel)) &&
                // [0.86] A consumer guide on recalls or phishing in the name of the company is not a recall by the company
                !(t == Thema.RUECKRUF && (VERBRAUCHER_RUECKRUF.containsMatchIn(titel) || MARKENMISSBRAUCH.containsMatchIn(titel))) &&
                // [0.86] Relaxed, lifted or subsidized rules are not a burden
                !(t == Thema.REGULIERUNG && REG_ENTLASTUNG.containsMatchIn(titel)) &&
                // [0.86] "Anreiz gegen Streiks" (incentive against strikes), "ohne Streik" (without a strike) is not a strike
                !(t == Thema.STREIK && STREIK_ABWEHR.containsMatchIn(titel)) &&
                // [0.86] Third-party forecasts (commodity price, economy) and takeover questions are not events of the company
                !((t == Thema.WARNUNG || t == Thema.PROGNOSE) && FREMDE_PROGNOSE.containsMatchIn(titel)) &&
                // [0.86] A price target change below 3 % is meaningless
                !((t == Thema.ABSTUFUNG || t == Thema.AUFSTUFUNG) && isTrivialPriceTarget(titel)) &&
                !(t == Thema.UEBERNAHME && titel.contains('?')) &&
                // A won or dismissed lawsuit ("Verbraucherzentralen scheitern mit Klage gegen ...") does not burden the company
                !(t == Thema.KLAGE && isFavorableLawsuit(titel)) &&
                // [0.84 precision] A won dispute also exonerates in the case of recall and investigation ("Philips gewinnt Rechtsstreit um Rueckruf")
                !((t == Thema.RUECKRUF || t == Thema.ERMITTLUNG) && isFavorableLawsuit(titel)) &&
                // Settlement without payment by the company ("American Tower bestaetigt Vergleich ueber 525 Mio.", the company receives the money) is not a burden
                !(t == Thema.KLAGE && VERGLEICH.containsMatchIn(titel) && !ZAHLT.containsMatchIn(titel)) &&
                // Closed investigations ("DOJ closes probe") no longer burden
                !(t == Thema.ERMITTLUNG && ERMITTLUNG_ENDE.containsMatchIn(titel)) &&
                // A question line ("Is there a chance Oracle goes bankrupt?") is not a fact
                !((t == Thema.PLEITE || t == Thema.BILANZ) && titel.contains('?') && !FRAGE_OHNE_TAT.containsMatchIn(titel)) &&
                // A blocked or cancelled takeover is not a premium
                !(t == Thema.UEBERNAHME && UEBERNAHME_GESCHEITERT.containsMatchIn(titel)) &&
                // Valuation articles ("Fair Value Lift As Analysts Split On Outlook") are not a forecast of the company
                !((t == Thema.PROGNOSE || t == Thema.WARNUNG) && FAIR_VALUE.containsMatchIn(titel)) &&
                // An ended strike is not a strike
                !(t == Thema.STREIK && STREIK_ENDE.containsMatchIn(titel)) &&
                // Collective news "Upgrades & Downgrades: A, B, C" says nothing about the individual company
                !((t == Thema.ABSTUFUNG || t == Thema.AUFSTUFUNG) && ANALYSE_SAMMEL.containsMatchIn(titel)) &&
                (THEMEN[t].orEmpty().any { it.containsMatchIn(titel) } || THEMEN_EXAKT[t].orEmpty().any { it.containsMatchIn(titel) })
        }
        // "Misses margin, beats sales": contradictory results news counts neither as a warning nor as figures
        val roh = if (Thema.WARNUNG in roh0 && Thema.ZAHLEN in roh0) roh0 - Thema.WARNUNG - Thema.ZAHLEN else roh0
        if (firma == null) return roh
        // If the company is the target of an investment ("ANTA erwirbt 29 % an PUMA", "Grand City kauft 20 Prozent an LEG"), that counts as a takeover, even without a keyword
        val mitZiel = if (Thema.UEBERNAHME !in roh && !UEBERNAHME_GESCHEITERT.containsMatchIn(titel) && !titel.contains('?') && isTargetStrict(ft, fa)) roh + Thema.UEBERNAHME else roh
        return mitZiel.filter { t ->
            when (t) {
                // The company is the plaintiff ("UnitedHealth sues CMS"): no burden
                Thema.KLAGE -> !Regex("(?:$fa)[^.,;:]{0,25}\\b(sues|files (a )?(lawsuit|suit|complaint)|klagt|verklagt|reicht klage)\\b").containsMatchIn(ft)
                // The company is the analyst ("Barclays downgrades Partners Group"): the rating change concerns another company
                Thema.ABSTUFUNG, Thema.AUFSTUFUNG ->
                    !Regex("^\\W*(?:[^:]{0,25}:\\s*)?(?:$fa)\\s+(?:(?:also|just|now|again|further|erneut|jetzt)\\s+)?(upgrades?|downgrades?|raises?|cuts?|lowers?|hebt|senkt|stuft|belasst|rat|initiates|reiterates|maintains|sees|streicht)\\b").containsMatchIn(ft) &&
                        // [0.84 borderline cases] Collective news ("Micron downgraded, GameStop initiated"): the rating change belongs to the company in the same clause
                        !isRatingAboutOthers(titel, firma, t)
                // Takeover counts only if the company is the target; as the buyer it says nothing about a premium
                Thema.UEBERNAHME -> isTarget(ft, fa)
                // "Bankrupt Dish Wireless strikes deal with American Tower": the bankruptcy concerns another company
                Thema.PLEITE -> !isForeignBankruptcy(titel, firma)
                else -> true
            }
        }
    }

    private val ANALYSTEN_AKTION = Regex(
        "\\b(initiat\\w*|reiterat\\w*|maintain\\w*|resum\\w*|assum\\w*|launch\\w*|start\\w*|rated|rates|reaffirm\\w*|affirm\\w*|keeps|stays|upgraded?|downgraded?|hebt|senkt|stuft|belasst|nimmt auf)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Collective news with several companies in clauses: if the company is in a clause with its own analyst action without this topic and
    // the topic hits another clause without the company, the rating change belongs to the other company.
    private fun isRatingAboutOthers(titel: String, firma: List<Regex>, t: Thema): Boolean {
        val teile = titel.split(Regex("\\s*[,;]\\s*|\\s+(?:and|&|und)\\s+")).filter { it.isNotBlank() }
        if (teile.size < 2) return false
        val eigene = teile.filter { teil -> fold(teil).let { ft -> firma.any { it.containsMatchIn(ft) } } }
        if (eigene.isEmpty()) return false
        if (eigene.any { t in topicsOf(it, null) }) return false
        if (eigene.none { ANALYSTEN_AKTION.containsMatchIn(it) }) return false
        return teile.any { it !in eigene && t in topicsOf(it, null) }
    }

    private fun isTarget(ft: String, fa: String): Boolean =
        Regex("(ubernahme\\w*|takeover|buyout|bid|offer|angebot\\w*) (der|des|von|bei|um|fur|an|for|of|on|at) (\\S+ ){0,2}(?:$fa)").containsMatchIn(ft) ||
            Regex("(kauft|kaufen|erwirbt|ubernimmt|schluckt|acquires?|to acquire|buys|bought|to buy|takes over|to take over) (\\S+ ){0,4}(?:$fa)").containsMatchIn(ft) ||
            Regex("(erwerb|einstieg|beteiligung\\w*|anteil\\w*|stake)( \\S+){0,6} (an|bei|in) (\\S+ ){0,2}(?:$fa)").containsMatchIn(ft) ||
            Regex("(?:$fa)(?:'s)? (wird|soll|steht vor|is to be|to be|agrees to be|receives|gets|accepts|rejects) (\\S+ ){0,3}(ubernommen|acquired|taken over|ubernahme|takeover|buyout|bid|offer|angebot)").containsMatchIn(ft)

    // Only unambiguous phrasings: stake or takeover "der/von/an <Firma>" and "<Firma> wird uebernommen"
    private fun isTargetStrict(ft: String, fa: String): Boolean =
        Regex("(ubernahme\\w*|erwerb|einstieg) (der|des|von|bei|um|fur|an) (\\S+ ){0,2}(?:$fa)").containsMatchIn(ft) ||
            Regex("(kauft|erwirbt|ubernimmt|schluckt|acquires?|buys) (\\S+ ){0,3}(\\d+[.,]?\\d* ?(%|prozent)|stake|anteil\\w*|beteiligung\\w*|funftel|drittel|halfte|mehrheit)( \\S+){0,3} (an|in|of) (\\S+ ){0,2}(?:$fa)").containsMatchIn(ft) ||
            Regex("(beteiligung|anteil\\w*|stake)( \\S+){0,5} (an|bei|in|of) (\\S+ ){0,2}(?:$fa)").containsMatchIn(ft) && Regex("(erwerb|erwirbt|kauft|ubernimmt|acquires?|buys|acquisition|ubernahme)").containsMatchIn(ft)

    private fun isForeignBankruptcy(titel: String, firma: List<Regex>): Boolean {
        val m = PLEITE_FREMD.find(titel) ?: return false
        val name = fold(m.groupValues[1])
        return firma.none { it.containsMatchIn(name) }
    }

    // ---- Company reference of the headlines

    private val FUELLWORT = setOf("and", "of", "the", "de", "du", "la", "von", "van", "der", "des")
    private val TITELWOERTER = setOf("dr", "ing", "prof", "hc", "dipl", "mag", "med", "jur")

    // Second name words that only say the kind of company: then the first word suffices ("Hyundai" for Hyundai Motor)
    private val GENERISCH2 = setOf(
        "motor", "motors", "electronics", "electric", "pharma", "pharmaceutical", "pharmaceuticals", "airlines", "airways", "energy", "technologies",
        "technology", "systems", "industries", "semiconductor", "semiconductors", "communications", "chemical", "chemicals", "foods", "brewing",
        "therapeutics", "sciences", "biosciences", "laboratories", "resources", "minerals", "mining", "platforms",
    )

    // If such a word follows the company name ("ASML-Zulieferer", "Walmart-owned"), the company is only a reference and not the subject of the news item
    private val BEZUG_NACH = Regex(
        "^(?:-(zulieferer|lieferant\\w*|abf[uü]ller|bottler|kunden?|einstieg|rivale\\w*|konkurrent\\w*|wettbewerber|partner\\w*|tochter\\w*|owned|backed|controlled|partnered)|[- ](supplier|rival|competitor|peer))\\b",
    )

    // Lowercase without accents, & as "and": "Nestle" and "Nestlé", "Procter & Gamble" and "procter and gamble" are equal
    internal fun fold(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace("&", " and ").lowercase()

    // Pattern for the company name (on fold text): both first words, also with "of"/"and" between them, plus the first word alone for
    // names such as "Hyundai Motor" and the second for names such as "Eli Lilly"
    internal fun companyNamePatterns(stamm: List<String>): List<Regex> {
        // Titles and initials at the start of a name ("Dr. Ing. h.c. F. Porsche") do not count as a name word
        val w = stamm.map { fold(it) }.filter { it.isNotBlank() && it !in FUELLWORT }.let { l -> l.dropWhile { it in TITELWOERTER }.ifEmpty { l } }
        if (w.isEmpty()) return emptyList()
        val liste = ArrayList<Regex>()
        liste += Regex(w.take(2).joinToString("(?:[\\s-]*(?:(?:and|of|de|du|la|the)[\\s-]+)?)") { Regex.escape(it) })
        if (w.size >= 2 && w[1] in GENERISCH2 && w[0].length >= 4) liste += Regex("\\b" + Regex.escape(w[0]) + "\\b")
        if (w.size >= 2 && w[0].length <= 3 && w[1].length >= 5) liste += Regex("\\b" + Regex.escape(w[1]) + "\\b")
        // [0.84 borderline cases] Short forms and common name forms that the stem does not know ("Citi", "BofA", "TSMC", "FMC")
        ALIASE.forEach { (schluessel, kurz) ->
            if (w.take(schluessel.size) == schluessel) kurz.forEach { liste += Regex("(?<![a-z0-9])" + Regex.escape(it) + "(?![a-z0-9])") }
        }
        return liste
    }

    // Short forms per company: keys are the first words of the name stem (without accents, lowercase), values the short forms (fold text, "&" as " and ").
    private val ALIASE: List<Pair<List<String>, List<String>>> = listOf(
        listOf("citigroup") to listOf("citi"),
        listOf("bank", "america") to listOf("bofa", "bofa securities"),
        listOf("jpmorgan") to listOf("jpmorgan"),
        listOf("goldman", "sachs") to listOf("goldman"),
        listOf("taiwan", "semiconductor") to listOf("tsmc"),
        listOf("fresenius", "medical") to listOf("fmc"),
        listOf("exxon", "mobil") to listOf("exxon"),
        listOf("exxonmobil") to listOf("exxon"),
        listOf("suss", "microtec") to listOf("suss"),
        listOf("siemens", "healthineers") to listOf("healthineers"),
        listOf("alphabet") to listOf("google"),
        listOf("meta", "platforms") to listOf("facebook"),
        listOf("advanced", "micro") to listOf("amd"),
        listOf("international", "business") to listOf("ibm"),
        listOf("berkshire", "hathaway") to listOf("berkshire"),
        listOf("deutsche", "telekom") to listOf("telekom"),
        listOf("deutsche", "post") to listOf("dhl"),
        listOf("volkswagen") to listOf("vw"),
        listOf("bayerische", "motoren") to listOf("bmw"),
        listOf("lockheed", "martin") to listOf("lockheed"),
        listOf("johnson", "johnson") to listOf("j and j", "jnj"),
        listOf("walt", "disney") to listOf("disney"),
        listOf("general", "motors") to listOf("gm"),
        listOf("novo", "nordisk") to listOf("novo"),
    )

    // Name collisions: phrasings that carry the company name but mean something else (visa applications, graphics cards, football players).
    // phrase: the phrasing (fold text); kontext: if set, the collision only applies when this pattern also appears somewhere in the title.
    internal class Kollision(val phrase: Regex, val kontext: Regex? = null)

    private val KOLLISIONEN: Map<String, List<Kollision>> = mapOf(
        "visa" to listOf(
            Kollision(Regex("(?<![a-z0-9])(?:h-?1b|h-?2[ab]|j-?1|f-?1|b-?[12]|l-?1|o-?1|e-?2|tourist|student|work|travel|entry|exit|transit|golden|schengen|digital nomad|investor|spouse|family|employment|immigrant|nonimmigrant|green card|expired) visa(?![a-z0-9])")),
            Kollision(Regex("(?<![a-z0-9])visas?\\s+(?:filings?|applications?|applicants?|holders?|programs?|programmes?|processing|fees?|bans?|waivers?|appointments?|denials?|requirements?|restrictions?|policy|policies|extensions?|renewals?|interviews?|status|sponsorships?|lotter(?:y|ies)|overstays?|stamps?|rules?|crackdown|freeze|revocations?|officers?|caps?|petitions?|delays?|backlog|quota|scheme|route)(?![a-z0-9])")),
        ),
        "rtx" to listOf(
            Kollision(Regex("(?<![a-z0-9])(?:nvidia |geforce |nvidia geforce |amd |intel )?rtx ?-?(?:\\d{3,4}\\w*|ti|super|titan|pro|gpus?|graphics|laptops?|cards?|series|a\\d{3,4}|blackwell|ada)(?![a-z0-9])")),
            Kollision(Regex("(?<![a-z0-9])rtx(?![a-z0-9])"), Regex("geforce|graphics card|\\bgpus?\\b|ray.tracing|dlss|gaming laptop|\\bfps\\b")),
        ),
        "chubb" to listOf(
            Kollision(Regex("(?<![a-z0-9])(?:bradley|nick) chubb(?![a-z0-9])")),
            Kollision(Regex("(?<![a-z0-9])chubb(?![a-z0-9])"), Regex("\\bnfl\\b|football|broncos|dolphins|browns|linebacker|defensive end|pass rusher|quarterback|touchdown|super bowl|\\bsacks?\\b")),
        ),
    )

    internal fun nameCollisions(stamm: List<String>, symbol: String = ""): List<Kollision> {
        val w = stamm.map { fold(it) }.filter { it.isNotBlank() && it !in FUELLWORT }
        val schluessel = listOfNotNull(w.firstOrNull(), symbol.substringBefore('.').lowercase().takeIf { it.isNotBlank() })
        return schluessel.flatMap { KOLLISIONEN[it].orEmpty() }
    }

    // If a gas station, branch or dealer follows the name ("BP station", "BP-Tankstelle", "Toyota-Haendler"), the group is not meant
    private val STANDORT_NACH = Regex(
        "^[- ]?(?:gas |petrol |filling |service |fuel )?stations?\\b|^-?tankstellen?\\b|^[- ](?:franchise\\w*|dealerships?|dealers?|handler\\w*|vertragshandler\\w*|autohaus\\w*|autohauser)\\b",
    )

    // The company occurs in the (folded) title, but only as a collision or as a location/dealer: then the news item does not concern it
    private fun isOnlyForeign(ft: String, firma: List<Regex>, koll: List<Kollision>): Boolean {
        val treffer = firma.flatMap { it.findAll(ft).toList() }
        if (treffer.isEmpty()) return false
        val sperren = excludedRanges(ft, koll)
        return treffer.all { m -> isInvalidHit(ft, m.range, sperren) }
    }

    private fun excludedRanges(ft: String, koll: List<Kollision>): List<IntRange> =
        koll.filter { it.kontext == null || it.kontext.containsMatchIn(ft) }.flatMap { k -> k.phrase.findAll(ft).map { it.range }.toList() }

    private fun isInvalidHit(ft: String, treffer: IntRange, sperren: List<IntRange>): Boolean =
        sperren.any { r -> treffer.first <= r.last && r.first <= treffer.last } || STANDORT_NACH.containsMatchIn(ft.substring(treffer.last + 1)) ||
            BEZUG_NACH.containsMatchIn(ft.substring(treffer.last + 1))

    private val KI_VERBOT = Regex(
        "\\b(keine|kein|keinen|stoppt|stopp|verbot|verbietet|sperrt|blockiert|no longer|halts?|bans?|banned|blocks?|restricts?|curbs?|" +
            "slides?|sliding|sinks?|plunges?|selloff|sell-off|slumps?|tumbles?|crash(es)?|falls?|fell|drops?|dropped|down|declines?|fears|worries|bubble|" +
            "belasten|belastet|fallen|fällt|rutscht|bad news|deferring|delays?|absturz|börsenabsturz|skepsis|einbruch|sorgen|ängste|angst|gefährd\\w*|abschwung|schwäche|blase)\\b|bricht ein",
        RegexOption.IGNORE_CASE,
    )

    private val AUSBAU_VERBOT = Regex(
        "\\b(scraps?|scrapped|cancel\\w*|halts?|halted|pauses?|paused|shelv\\w+|abandons?|abandoned|delays?|delayed|postpones?|postponed|axes|axed|" +
            "stoppt|stoppen|gestoppt|verschiebt|verschoben|verzögert\\w*|sagt ab|abgesagt|auf eis|streicht (?:den |die |das |seine |ihre |geplanten? )*(?:ausbau|bau|neubau|werk\\w*|investitionen?|pläne))\\b",
        RegexOption.IGNORE_CASE,
    )

    private val WARNUNG = Regex("\\b(warnt|warnen|warnung|warns?|warned|warning)\\b", RegexOption.IGNORE_CASE)

    // Outcome of a lawsuit in the company's favor or without consequences for it: dismissed, failed, won, acquittal
    private val KLAGE_ENTLASTUNG = Regex(
        "\\b(scheitert|scheitern|scheiterte|scheiterten) (\\w+ ){0,2}(sammel)?klage" +
            "|\\b(sammel)?klagen? (\\w+ ){0,4}(abgewiesen|zurückgewiesen|abgelehnt|zurückgezogen|fallen gelassen)" +
            "|\\b(abweisung|zurückweisung) (der |von |einer )?(sammel)?klage" +
            "|\\b(gewinnt|gewinnen|gewann|gewannen) (\\w+ ){0,2}(vor gericht|prozess|rechtsstreit|klage|verfahren)" +
            "|\\bfreispruch\\b|\\bfreigesprochen\\b" +
            "|\\b(lawsuits?|suits?|cases?|class actions?|complaints?)( \\w+){0,5} (is |are |was |were |gets |get |has been |have been )?(dismissed|thrown out|tossed|struck down)\\b" +
            "|\\b(dismisses|dismissed|tosses|tossed|throws? out|threw out) (\\w+ ){0,3}(lawsuits?|suits?|class actions?|cases?|complaints?)\\b" +
            "|\\b(wins?|won|winning) (the )?(\\w+ )?(lawsuit|case|dismissal|in court|court (case|battle|fight))\\b" +
            "|\\bcleared of\\b" +
            "|\\b(?:litigation|legal|lawsuit|klage\\w*|rechts\\w*)[ -]?risks? (?:ease\\w*|fad\\w+|reced\\w+|diminish\\w*|declin\\w*|sink\\w*|nachlass\\w*|schwind\\w*|entspann\\w*|sinken)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Counter-indications: the lawsuit is revived, goes to appeal or was just not dismissed
    private val KLAGE_WEITER = Regex(
        "\\b(revives?|revived|reinstat\\w+|reopens?|reopened|appeals?|appealed|appeals court|berufung\\w*|wiederaufgenommen|neu aufgerollt|aufgerollt)\\b" +
            "|\\b(not|never|n't|nicht|kein\\w*) (\\w+ ){0,2}(dismissed|abgewiesen|thrown out|tossed|zurückgewiesen)\\b" +
            "|\\bmotion to dismiss\\b|\\bantrag auf abweisung\\b",
        RegexOption.IGNORE_CASE,
    )

    internal fun isFavorableLawsuit(titel: String): Boolean = KLAGE_ENTLASTUNG.containsMatchIn(titel) && !KLAGE_WEITER.containsMatchIn(titel)

    // Headlines that name the company: symbol as a word or the first two words of the name stem (with or without
    // space, „Super Micro“ and „Supermicro“). Yahoo also assigns news about other companies to a security.
    // If nothing remains, all headlines count.
    fun aboutCompany(schlagzeilen: List<Schlagzeile>, symbol: String, stamm: List<String>): List<Schlagzeile> {
        val kuerzel = symbol.substringBefore('.').lowercase()
        val muster = listOfNotNull(Regex("\\b" + Regex.escape(kuerzel) + "\\b").takeIf { kuerzel.length >= 2 }) + companyNamePatterns(stamm)
        val koll = nameCollisions(stamm, symbol)
        val passend = schlagzeilen.filter { s ->
            val t = fold(s.titel)
            val treffer = muster.flatMap { m -> m.findAll(t).toList() }
            val sperren = excludedRanges(t, koll)
            // If the news item names the company only as a reference ("ASML-Zulieferer Jenoptik", "Walmart-owned Flipkart"), as a collision ("Visa Filings")
            // or as a gas station and dealer ("BP station"), it concerns another one
            treffer.isNotEmpty() && treffer.any { m -> !BEZUG_NACH.containsMatchIn(t.substring(m.range.last + 1)) && !isInvalidHit(t, m.range, sperren) }
        }
        return passend.ifEmpty { schlagzeilen }
    }

    // Industries whose earnings fluctuate strongly with the economy (Yahoo sectors, plus semiconductors and cars).
    // [0.84 precision] Real estate not across the board: radio tower, storage and residential landlords hardly
    // depend on the economy, developers, hotels and office do
    private val ZYKLISCHE = setOf("industrials", "basic materials", "energy", "consumer cyclical")
    private val ZYKLISCHE_INDUSTRIE = listOf(
        "semiconductor", "auto", "airline", "steel", "chemical", "oil", "mining", "construction", "travel",
        "real estate - development", "reit - hotel", "reit - office",
    )

    fun isCyclical(branche: String, industrie: String): Boolean =
        branche.lowercase() in ZYKLISCHE || ZYKLISCHE_INDUSTRIE.any { industrie.lowercase().contains(it) }

    // Piotroski up to this point score counts as weak
    const val PIOTROSKI_SCHWACH_BIS = 3

    // [0.88] Dilution: increase of the share count from 5 % a year, with registered capital measures (shelf, 424B5, Item 3.02) from 3 %
    const val AKTIEN_PLUS_AB = 5.0
    const val AKTIEN_PLUS_MIT_MELDUNG_AB = 3.0

    // [RM-18] Return on total assets from which a high return on equity counts as a plus point despite high debt (fraction)
    const val ROA_OHNE_HEBEL_AB = 0.07

    // Insider purchases below this total (USD or EUR) count at most with the weight INSIDER_KLEIN_GEWICHT
    const val INSIDER_KAUF_MIN = 100_000.0
    const val INSIDER_KLEIN_GEWICHT = 0.5

    // Factor on the weight of INSIDER_KAUFEN: small sums (mostly shares from compensation) count half as much as a large purchase
    fun insiderBuyFactor(summe: Double?): Double =
        if (summe != null && summe.isFinite() && summe > 0.0 && summe < INSIDER_KAUF_MIN) INSIDER_KLEIN_GEWICHT / Kennzahl.INSIDER_KAUFEN.gewicht else 1.0

    // Payout ratio as a fraction: dividend per share divided by EPS (both in the same currency), otherwise the provider's
    // number. This way balance and report stand on the same number (ASR: 3,53 divided by 2,72 = 130 % instead of 66 % of the provider).
    fun payoutQuote(anbieter: Double, dividendeJeAktie: Double, gewinnJeAktie: Double): Double =
        if (dividendeJeAktie > 0.0 && gewinnJeAktie > 0.0 && dividendeJeAktie.isFinite() && gewinnJeAktie.isFinite()) dividendeJeAktie / gewinnJeAktie else anbieter

    // All statements: headline topics of the last tage days (per topic up to three pieces of evidence), then metrics.
    fun evaluate(f: Fakten, schlagzeilen: List<Schlagzeile>, jetzt: Long, tage: Int = 60): List<Punkt> {
        val ab = jetzt - tage * 86_400_000L
        val aus = ArrayList<Punkt>()
        val jeThema = LinkedHashMap<Thema, MutableList<Schlagzeile>>()
        val firma = companyNamePatterns(f.stamm).takeIf { it.isNotEmpty() }
        val koll = nameCollisions(f.stamm)
        // [0.86] Duplicates (also with prefix such as ROUNDUP) are dropped, the newest remains; evidence by strength and age, at most MAX_BELEGE,
        // and a point only if at least one news item reaches the minimum strength
        val einmalig = deduplicateHeatmap(schlagzeilen.filter { it.zeit == 0L || it.zeit >= ab }.filter { f.zuordnung == null || NewsZuordnung.fitsTo(it.titel, "", f.zuordnung) }.sortedByDescending { it.zeit })
        einmalig.forEach { s ->
            topicsOf(s.titel, firma, koll).forEach { t -> jeThema.getOrPut(t) { mutableListOf() }.add(s) }
        }
        Thema.entries.forEach { t ->
            val stark = jeThema[t].orEmpty().map { it to strengthOf(it.titel, t) }.filter { it.second >= STAERKE_MIN }
            if (stark.isEmpty()) return@forEach
            val beste = stark.sortedWith(compareByDescending<Pair<Schlagzeile, Double>> { it.second }.thenByDescending { it.first.zeit }).take(MAX_BELEGE)
            aus += Punkt(t.seite, thema = t, belege = beste.map { it.first.copy(titel = displayHeadline(it.first.titel)) }, staerke = beste.maxOf { it.second })
        }

        // Banks, insurers and financials: cash versus debt, cash flow and the balance sheet values of industry say nothing there
        val bilanzgeschaeft = Qualitaet.isExcludedByTemplate(f.branche, f.industrie)
        fun k(kz: Kennzahl, vararg w: Double) { aus += Punkt(kz.seite, kennzahl = kz, werte = w.toList()) }
        if (f.kurs > 0 && f.kursziel > 0 && f.analysten >= 3) {
            val potenzial = (f.kursziel / f.kurs - 1) * 100
            if (potenzial >= 15 && (f.empfehlung == 0.0 || f.empfehlung <= 2.5)) k(Kennzahl.ANALYSTEN_POSITIV, f.kursziel, potenzial, f.analysten.toDouble())
            // Price target below the price: skeptical. Price target above, but rating weak: only restrained, the text names both
            else if (potenzial <= -5) k(Kennzahl.ANALYSTEN_SKEPTISCH, f.kursziel, potenzial, f.analysten.toDouble())
            else if (f.empfehlung >= 3.0) k(Kennzahl.ANALYSTEN_VERHALTEN, f.kursziel, potenzial, f.analysten.toDouble(), f.empfehlung)
        }
        if (f.umsatzWachstum >= 0.10) k(Kennzahl.WACHSTUM, f.umsatzWachstum * 100) else if (f.umsatzWachstum <= -0.05) k(Kennzahl.SCHRUMPFT, f.umsatzWachstum * 100)
        if (f.gewinnWachstum >= 0.15) k(Kennzahl.GEWINNWACHSTUM, f.gewinnWachstum * 100) else if (f.gewinnWachstum <= -0.15) k(Kennzahl.GEWINN_FAELLT, f.gewinnWachstum * 100)
        // [0.84 precision] Industries with their own balance sheet logic: banks and insurers (net margin says nothing, every bank has 20 to 40 %),
        // real estate,
        // utilities and telephone companies (debt measured against market cap is normal there), car makers with a financing arm (customer loans in
        // debt and cash flow)
        val br = f.branche.lowercase()
        val ind = f.industrie.lowercase()
        val bankVersicherer = ind.contains("bank") || ind.contains("insurance") || ind.contains("mortgage")
        val reit = ind.contains("reit") || br == "real estate"
        val versorger = br == "utilities"
        val telekom = ind.contains("telecom")
        val autobauer = ind.contains("auto manufacturers")
        val schuldenGrenze = when { reit -> 2.0; versorger || telekom -> 1.5; else -> 0.5 }
        // A profit margin without profit (one-off gain, forward P/E negative) or a small loss (up to 5 %) with a positive P/E contradicts itself: then no point
        if (f.gewinnMarge >= 0.20 && !bankVersicherer && f.kgvErwartet >= 0.0) k(Kennzahl.MARGE_HOCH, f.gewinnMarge * 100)
        else if (f.gewinnMarge < 0 && !(f.kgv > 0.0 && f.gewinnMarge > -0.05)) k(Kennzahl.VERLUST, f.gewinnMarge * 100)
        if (!bilanzgeschaeft) {
            if (f.kasse > 0 && f.kasse > f.schulden) k(Kennzahl.NETTOKASSE, f.kasse - f.schulden)
            else if (!autobauer && f.schulden > 0 && f.marktwert > 0 && f.schulden - f.kasse > f.marktwert * schuldenGrenze) k(Kennzahl.SCHULDEN, f.schulden - f.kasse, (f.schulden - f.kasse) / f.marktwert * 100)
            if (f.freierCashflow > 0 && f.marktwert > 0 && f.freierCashflow / f.marktwert >= 0.03) k(Kennzahl.CASHFLOW_POSITIV, f.freierCashflow, f.freierCashflow / f.marktwert * 100)
            // Consumption only counts if cash covers less than three years of it; utilities build out grids and power plants, profitable car makers book customer loans
            else if (f.freierCashflow < 0 && f.kasse < 3 * -f.freierCashflow && !versorger && !(autobauer && f.gewinnMarge > 0)) k(Kennzahl.CASHFLOW_NEGATIV, f.freierCashflow)
        }
        // Beaten and missed only beyond the threshold that the traffic light of the business figures also uses
        val letzte = Gewinnueberraschung.balanceOf(f.ergebnisse)
        if (letzte.gezaehlt >= 3) {
            if (letzte.uebertroffen >= 3) k(Kennzahl.UEBERTROFFEN, letzte.uebertroffen.toDouble(), letzte.gezaehlt.toDouble())
            else if (letzte.verfehlt >= 2) k(Kennzahl.VERFEHLT, letzte.verfehlt.toDouble(), letzte.gezaehlt.toDouble())
        }
        // Forward P/E and expected earnings growth are the same future quantity: one point (GEWINNE_STEIGEN), the low forward P/E then does not count in addition
        val gewinneSteigen = f.kgv > 0 && f.kgvErwartet > 0 && f.kgvErwartet <= f.kgv * 0.8 + 1e-9
        if (gewinneSteigen) k(Kennzahl.GEWINNE_STEIGEN, f.kgv, f.kgvErwartet, (f.kgv / f.kgvErwartet - 1) * 100)
        if (!bilanzgeschaeft) {
            f.altman?.let { k(Kennzahl.BILANZ_GEFAEHRDET, it) }
            f.beneish?.let { k(Kennzahl.BILANZ_AUFFAELLIG, it) }
            f.piotroski?.let { if (it <= PIOTROSKI_SCHWACH_BIS) k(Kennzahl.PIOTROSKI_SCHWACH, it.toDouble()) }
        }
        // High P/E today with a clearly lower forward P/E (GEWINNE_STEIGEN) is an earnings trough and not an expensive stock: then the forward P/E counts
        val kgvHoch = if (gewinneSteigen) f.kgvErwartet.takeIf { it >= 50 } else f.kgv.takeIf { it >= 50 }
        if (kgvHoch != null) k(Kennzahl.BEWERTUNG_HOCH, kgvHoch, if (gewinneSteigen) 1.0 else 0.0)
        if (f.beta >= 1.5) k(Kennzahl.SCHWANKUNG, f.beta)
        // [RM-17] The penalty applies only if revenue or earnings are currently falling; semiconductors (secular growth) are excepted
        // Value: 1 = only revenue falls, 2 = only earnings fall, 3 = both (the text names what fell)
        if (isCyclical(f.branche, f.industrie) && !ind.contains("semiconductor") && (f.gewinnWachstum < 0.0 || f.umsatzWachstum < 0.0))
            k(Kennzahl.ZYKLISCH, if (f.gewinnWachstum < 0.0 && f.umsatzWachstum < 0.0) 3.0 else if (f.gewinnWachstum < 0.0) 2.0 else 1.0)
        // REITs pay from operating cash flow (FFO), the ratio to EPS says nothing there
        if (f.ausschuettung > 1.0 && !reit) k(Kennzahl.DIVIDENDE_UNGEDECKT, f.ausschuettung * 100)
        f.insider?.let {
            if (it >= 50) aus += Punkt(Seite.BULL, kennzahl = Kennzahl.INSIDER_KAUFEN, werte = listOf(it.toDouble()), faktor = insiderBuyFactor(f.insiderKauf))
            else if (it <= -50) k(Kennzahl.INSIDER_VERKAUFEN, it.toDouble())
        }
        // From the level „viele“ (many) of the short sale row: US values from 10 % of the free float, otherwise from 3 % of share capital
        f.leerverkauf?.let { if (Bewertungsblick.shortInterestLevel(it, f.leerUs) >= 2) k(Kennzahl.LEERVERKAUF_HOCH, it, if (f.leerUs) 1.0 else 0.0) }
        f.fdaZulassungen?.let { if (it >= 1) k(Kennzahl.FDA_ZULASSUNG, it.toDouble()) }
        f.fdaRueckrufe?.let { if (it >= 1) k(Kennzahl.FDA_RUECKRUF, it.toDouble()) }
        // As in the signals box, the larger side counts; a tie says nothing about the direction
        f.kongress?.let { (kauf, verkauf) ->
            if (kauf > verkauf) k(Kennzahl.KONGRESS_KAUFT, kauf.toDouble(), verkauf.toDouble()) else if (verkauf > kauf) k(Kennzahl.KONGRESS_VERKAUFT, kauf.toDouble(), verkauf.toDouble())
        }
        f.stufen?.let { (hoch, ab) ->
            val faktor = if (kotlin.math.abs(hoch - ab) >= 2) 2.0 else 1.0
            if (hoch > ab) aus += Punkt(Seite.BULL, kennzahl = Kennzahl.STUFEN_HOCH, werte = listOf(hoch.toDouble(), ab.toDouble()), faktor = faktor)
            else if (ab > hoch) aus += Punkt(Seite.BEAR, kennzahl = Kennzahl.STUFEN_AB, werte = listOf(hoch.toDouble(), ab.toDouble()), faktor = faktor)
        }
        // [0.88] One point per side with the most important case; the weight grows with the number of firms
        f.hausGegenlauf.filter { it.kauft }.takeIf { it.isNotEmpty() }?.let { l ->
            aus += Punkt(Seite.BEAR, kennzahl = Kennzahl.HAUS_GEGENLAUF_KAUFEN, werte = listOf(l.size.toDouble()), faktor = HausGegenlauf.factorOf(l.size), faelle = l)
        }
        f.hausGegenlauf.filter { !it.kauft }.takeIf { it.isNotEmpty() }?.let { l ->
            aus += Punkt(Seite.BULL, kennzahl = Kennzahl.HAUS_GEGENLAUF_VERKAUFEN, werte = listOf(l.size.toDouble()), faktor = HausGegenlauf.factorOf(l.size), faelle = l)
        }
        f.warnzeichen?.let { if (it >= 1) k(Kennzahl.WARNZEICHEN, it.toDouble()) }
        // [0.88] Share count rose considerably year on year (diluted), not for banks (building capital is part of their business there)
        f.aktienPlus?.let { p ->
            if (!bilanzgeschaeft && (p >= AKTIEN_PLUS_AB || (p >= AKTIEN_PLUS_MIT_MELDUNG_AB && f.kapitalMeldungen >= 1))) k(Kennzahl.VERWAESSERUNG, p, f.kapitalMeldungen.toDouble())
        }
        // Price relative to the year high: close to it speaks for an intact trend, far below for an ongoing downturn
        if (f.zumHoch in 0.95..1.2) k(Kennzahl.NAHE_HOCH, (1 - f.zumHoch).coerceAtLeast(0.0) * 100)
        else if (f.zumHoch in 0.05..0.6) k(Kennzahl.WEIT_UNTER_HOCH, (1 - f.zumHoch) * 100)
        // [RM-16] Dividend and buybacks together (shareholder return): the dividend alone counts as before with a covered ratio.
        // If it is missing or small, dividend plus buybacks count from 3 % if free cash flow covers them (not for banks, it says nothing there).
        val rueck = f.rueckkaufRendite.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val aktionaersRendite = f.dividendenRendite + rueck
        val ausKasse = !bilanzgeschaeft && rueck > 0.0 && f.ausschuettung <= 0.8 && f.freierCashflow > 0 && f.marktwert > 0 &&
            aktionaersRendite * f.marktwert <= f.freierCashflow
        if ((f.dividendenRendite >= 0.03 && f.ausschuettung in 0.01..0.8) || (aktionaersRendite >= 0.03 && ausKasse)) {
            // The buyback share is only stated if free cash flow covers dividend and buybacks
            k(Kennzahl.DIVIDENDE_SOLIDE, f.dividendenRendite * 100, f.ausschuettung * 100, if (ausKasse) rueck * 100 else 0.0)
        }
        // [RM-18] A high return on equity from extreme debt (net debt above the limit from which SCHULDEN also counts) is not a plus point
        val hebelExtrem = !bilanzgeschaeft && !autobauer && f.schulden > 0 && f.marktwert > 0 && f.schulden - f.kasse > f.marktwert * schuldenGrenze
        // With a return on total assets from 7 % the return on equity does not come from leverage alone
        if (f.eigenkapitalRendite >= 0.2 && f.gewinnMarge > 0 && (!hebelExtrem || f.roa >= ROA_OHNE_HEBEL_AB)) k(Kennzahl.RENDITE_HOCH, f.eigenkapitalRendite * 100)
        // Banks, insurers, car makers, oil and steel permanently trade at a low P/E: "low" begins there at 8 instead of 12
        val niedrigGrenze = if (bankVersicherer || autobauer || ind.contains("oil & gas") || ind.contains("steel")) 8.0 else 12.0
        if (!gewinneSteigen && f.kgvErwartet in 1.0..niedrigGrenze && f.gewinnMarge > 0) k(Kennzahl.BEWERTUNG_NIEDRIG, f.kgvErwartet)
        // [0912] Gaps of the balance: own volatility, valuation and balance sheet light, trend, thin margin with falling earnings
        aus += BullBearLuecken.pointsOf(f, aus.mapNotNull { it.kennzahl }.toSet(), bilanzgeschaeft)
        val kennzahlen = aus.mapNotNull { it.kennzahl }.toSet()
        val doppelt = duplicateTopics(kennzahlen, f)
        val hatFdaRueckruf = Kennzahl.FDA_RUECKRUF in kennzahlen
        return aus.mapNotNull { p ->
            when {
                p.thema != null && p.thema in doppelt -> null
                // FDA recalls remove only FDA/drug recall headlines, not other recalls, cyberattacks or IT outages
                hatFdaRueckruf && p.thema == Thema.RUECKRUF -> {
                    val rest = p.belege.filterNot { isFdaRecallHeadline(it.titel) }
                    if (rest.isEmpty()) null else p.copy(belege = rest)
                }
                else -> p
            }
        }
    }

    private val RUECKRUF_WORT = Regex("\\b(recall(s|ed)?|rückruf\\w*)\\b", RegexOption.IGNORE_CASE)
    private val FDA_KONTEXT = Regex(
        "\\b(fda|food and drug|class i\\b|drugs?|medicines?|medications?|pharma\\w*|vaccines?|medical devices?|arzneimittel\\w*|medikament\\w*|medizinprodukt\\w*|impfstoff\\w*|chargen?|batches?|contaminated|contamination|verunreinig\\w*)\\b",
        RegexOption.IGNORE_CASE,
    )

    internal fun isFdaRecallHeadline(titel: String): Boolean =
        RUECKRUF_WORT.containsMatchIn(titel) && FDA_KONTEXT.containsMatchIn(titel)

    // One occasion counts once in the balance: if the metric for it is in the list, the headline topic is dropped.
    // Upgrades and downgrades (counted, 30 days) replace the headlines on rating changes, FDA approvals the approval headlines,
    // serious warning signs the headlines on accounting and bankruptcy (depending on type), beaten quarters good figures and missed
    // quarters the topic WARNUNG. FDA recalls filter only matching recall headlines (not cyberattacks/IT outages).
    fun duplicateTopics(kennzahlen: Set<Kennzahl>, f: Fakten): Set<Thema> = buildSet {
        if (f.stufen != null) { add(Thema.AUFSTUFUNG); add(Thema.ABSTUFUNG) }
        if (Kennzahl.FDA_ZULASSUNG in kennzahlen) add(Thema.ZULASSUNG)
        if (Kennzahl.WARNZEICHEN in kennzahlen) addAll(f.warnThemen)
        if (Kennzahl.VERWAESSERUNG in kennzahlen) add(Thema.KAPITALERHOEHUNG)
        if (Kennzahl.UEBERTROFFEN in kennzahlen) add(Thema.ZAHLEN)
        if (Kennzahl.VERFEHLT in kennzahlen) add(Thema.WARNUNG)
    }
}
