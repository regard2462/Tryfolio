package app.tryfolio.engine

// Daten der Steckbriefe von Analysesystemen (0.83): Entwickler mit freiem Portrait (nur wo die Lizenz es erlaubt), Jahr,
// Stufe der Aussagekraft und Quellen. Die Texte stehen in i18n/Steckbrief083Texte. Grundlage ist die Recherche vom 23.11.2026,
// nichts davon ist aus Wikipedia kopiert.
internal object Steckbriefe {

    // Aussagekraft in drei Stufen
    enum class Stufe { GUT, TEILWEISE, KAUM }

    enum class Rolle { ORIGINAL, WIKI_DE, WIKI_EN, PRUEFUNG }

    // Freies Portrait von Wikimedia Commons mit Urheber und Lizenz. lokal: mitgelieferte Fassung im Paket (nur Buffett).
    class Portrait(val datei: String, val urheber: String, val lizenz: String, val lizenzUrl: String, val lokal: String = "") {
        val seite: String get() = "https://commons.wikimedia.org/wiki/File:$datei"
        val adresse: String get() = "https://commons.wikimedia.org/wiki/Special:FilePath/$datei?width=240"
    }

    class Person(val name: String, val portrait: Portrait? = null) {
        // Anfangsbuchstaben von Vor- und Nachname fuer den Farbkreis ohne Foto
        val initialen: String get() {
            val t = name.split(' ').filter { it.isNotBlank() }
            return (t.firstOrNull()?.take(1).orEmpty() + (if (t.size > 1) t.last().take(1) else "")).uppercase()
        }
    }

    class Quelle(val rolle: Rolle, val titel: String, val url: String)

    class Eintrag(
        val id: String, val personen: List<Person>, val jahr: Int?, val stufe: Stufe, val hatKernzahl: Boolean, val grenzen: Int,
        val quellen: List<Quelle>,
    )

    private val P_SUSAN_LEVERMANN = Person("Susan Levermann")
    private val P_JOSEPH_D__PIOTROSKI = Person("Joseph D. Piotroski")
    private val P_EDWARD_I__ALTMAN = Person("Edward I. Altman")
    private val P_MESSOD_D__BENEISH = Person("Messod D. Beneish")
    private val P_JOHN_BURR_WILLIAMS = Person("John Burr Williams")
    private val P_IRVING_FISHER = Person("Irving Fisher")
    private val P_BENJAMIN_GRAHAM = Person("Benjamin Graham", Portrait("Benjamin_Graham_(1894-1976)_portrait_on_23_March_1950.jpg", "Anonymous", "Public domain", ""))
    private val P_BRUCE_GREENWALD = Person("Bruce Greenwald")
    private val P_MYRON_J__GORDON = Person("Myron J. Gordon")
    private val P_ELI_SHAPIRO = Person("Eli Shapiro")
    private val P_E__O__EDWARDS = Person("E. O. Edwards")
    private val P_P__W__BELL = Person("P. W. Bell")
    private val P_J__A__OHLSON = Person("J. A. Ohlson")
    private val P_PETER_LYNCH = Person("Peter Lynch")
    private val P_JOHN_ROTHCHILD = Person("John Rothchild")
    private val P_MARIO_FARINA = Person("Mario Farina")
    private val P_ASWATH_DAMODARAN = Person("Aswath Damodaran")
    private val P_JOEL_GREENBLATT = Person("Joel Greenblatt")
    private val P_RICHARD_G__SLOAN = Person("Richard G. Sloan")
    private val P_WILLIAM_F__SHARPE = Person("William F. Sharpe", Portrait("William_sharpe_2007.jpg", "Larry D. Moore", "CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/"))
    private val P_FRANK_A__SORTINO = Person("Frank A. Sortino")
    private val P_JOHN_B__NEFF = Person("John B. Neff", Portrait("John_neff_mutual_fund_manager.jpg", "Bill Cramer", "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/"))
    private val P_KENNETH_L__FISHER = Person("Kenneth L. Fisher")
    private val P_DAVID_DREMAN = Person("David Dreman")
    private val P_JAMES_P__O_SHAUGHNESSY = Person("James P. O'Shaughnessy", Portrait("Oshaughnessy_headshot_1.jpg", "Matthew Ryan", "CC BY-SA 2.0", "https://creativecommons.org/licenses/by-sa/2.0/"))
    private val P_WILLIAM_J__O_NEIL = Person("William J. O'Neil")
    private val P_ANTHONY_GALLEA = Person("Anthony Gallea")
    private val P_BRAD_FELD = Person("Brad Feld")
    private val P_WARREN_BUFFETT = Person("Warren Buffett", Portrait("Warren_Buffett_at_the_2015_SelectUSA_Investment_Summit_(cropped).jpg", "USA International Trade Administration", "Public domain", "", lokal = "copytrading/bilder/buffett.jpg"))
    private val P_CAROL_LOOMIS = Person("Carol Loomis")
    private val P_JOHN_Y__CAMPBELL = Person("John Y. Campbell", Portrait("ASSA_2026_-_John_Campbell_01_(cropped).jpg", "Xuthoria", "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/"))
    private val P_ROBERT_J__SHILLER = Person("Robert J. Shiller", Portrait("Robert_J._Shiller_2017.jpg", "Presidential Office, Republic of China (Taiwan)", "CC BY 2.0", "https://creativecommons.org/licenses/by/2.0/"))
    private val P_CLAUDIA_SAHM = Person("Claudia Sahm", Portrait("Claudia_Sahm.jpg", "Claudia Sahm", "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/"))
    private val P_ARTURO_ESTRELLA = Person("Arturo Estrella")
    private val P_FREDERIC_S__MISHKIN = Person("Frederic S. Mishkin", Portrait("Frederic_Mishkin,_Federal_Reserve_photo_portrait.jpg", "Federal Reserve", "Public domain", ""))
    private val P_CAMPBELL_R__HARVEY = Person("Campbell R. Harvey")

    val alle: List<Eintrag> = listOf(
        Eintrag(
            "levermann", listOf(P_SUSAN_LEVERMANN), 2010, Stufe.KAUM, false, 3,
            listOf(
            Quelle(Rolle.PRUEFUNG, "Haubenwaller (2015)", "https://unipub.uni-graz.at/obvugrhs/download/pdf/408866?originalFilename=true"),
            Quelle(Rolle.ORIGINAL, "Levermann, Buch (dtv)", "https://www.dtv.de/product/b6d1deccdee44370835e3ed4c22b12c1/pdf-download"),
            Quelle(Rolle.WIKI_DE, "Susan Levermann", "https://de.wikipedia.org/wiki/Susan_Levermann"),
            Quelle(Rolle.PRUEFUNG, "Der Aktionär (2018)", "https://www.deraktionaer.de/artikel/aktien/3-monats-revearsal-was-susan-levermann-aktuell-an-basf-bayer-und-wirecard-gut-findet-408940.html"),
            ),
        ),
        Eintrag(
            "piotroski", listOf(P_JOSEPH_D__PIOTROSKI), 2000, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Piotroski (2000)", "https://www.chicagobooth.edu/~/media/FE874EE65F624AAEBD0166B1974FD74D.pdf"),
            Quelle(Rolle.WIKI_DE, "Piotroski F-Score", "https://de.wikipedia.org/wiki/Piotroski_F-Score"),
            Quelle(Rolle.WIKI_EN, "Piotroski F-score", "https://en.wikipedia.org/wiki/Piotroski_F-score"),
            Quelle(Rolle.PRUEFUNG, "Walkshäusl (2020)", "https://link.springer.com/article/10.1057/s41260-020-00157-2"),
            ),
        ),
        Eintrag(
            "altman", listOf(P_EDWARD_I__ALTMAN), 1968, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Altman (2000)", "http://lemeunier.gilbert.free.fr/Investissement/DOCS/PDF/Zscores.pdf"),
            Quelle(Rolle.ORIGINAL, "Altman (1968)", "https://doi.org/10.1111/j.1540-6261.1968.tb00843.x"),
            Quelle(Rolle.WIKI_DE, "Altmanscher Z-Faktor", "https://de.wikipedia.org/wiki/Altmanscher_Z-Faktor"),
            Quelle(Rolle.WIKI_EN, "Altman Z-score", "https://en.wikipedia.org/wiki/Altman_Z-score"),
            Quelle(Rolle.PRUEFUNG, "Shumway (2001)", "https://ideas.repec.org/a/ucp/jnlbus/v74y2001i1p101-24.html"),
            ),
        ),
        Eintrag(
            "beneish", listOf(P_MESSOD_D__BENEISH), 1999, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Beneish (1999)", "https://www.academia.edu/72912351/The_Detection_of_Earnings_Manipulation"),
            Quelle(Rolle.WIKI_DE, "Beneish M-score", "https://de.wikipedia.org/wiki/Beneish_M-score"),
            Quelle(Rolle.WIKI_EN, "Beneish M-score", "https://en.wikipedia.org/wiki/Beneish_M-score"),
            Quelle(Rolle.PRUEFUNG, "Jain und Bose (2023)", "https://www.abacademies.org/articles/are-returns-conditional-upon-the-beneish-m-score.pdf"),
            ),
        ),
        Eintrag(
            "dcf", listOf(P_JOHN_BURR_WILLIAMS, P_IRVING_FISHER), 1938, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.WIKI_DE, "Discounted Cash-Flow", "https://de.wikipedia.org/wiki/Discounted_Cash-Flow"),
            Quelle(Rolle.WIKI_EN, "Discounted cash flow", "https://en.wikipedia.org/wiki/Discounted_cash_flow"),
            Quelle(Rolle.WIKI_EN, "John Burr Williams", "https://en.wikipedia.org/wiki/John_Burr_Williams"),
            Quelle(Rolle.PRUEFUNG, "Kaplan und Ruback (1995)", "https://doi.org/10.1111/j.1540-6261.1995.tb04050.x"),
            ),
        ),
        Eintrag(
            "graham_zahl", listOf(P_BENJAMIN_GRAHAM), 1949, Stufe.KAUM, false, 3,
            listOf(
            Quelle(Rolle.WIKI_DE, "Benjamin Graham", "https://de.wikipedia.org/wiki/Benjamin_Graham"),
            Quelle(Rolle.WIKI_EN, "Graham number", "https://en.wikipedia.org/wiki/Graham_number"),
            Quelle(Rolle.WIKI_EN, "The Intelligent Investor", "https://en.wikipedia.org/wiki/The_Intelligent_Investor"),
            Quelle(Rolle.PRUEFUNG, "Oppenheimer und Schlarbaum (1981)", "https://doi.org/10.2307/2330242"),
            ),
        ),
        Eintrag(
            "graham_formel", listOf(P_BENJAMIN_GRAHAM), 1962, Stufe.KAUM, false, 3,
            listOf(
            Quelle(Rolle.WIKI_EN, "Benjamin Graham formula", "https://en.wikipedia.org/wiki/Benjamin_Graham_formula"),
            Quelle(Rolle.WIKI_EN, "Benjamin Graham", "https://en.wikipedia.org/wiki/Benjamin_Graham"),
            Quelle(Rolle.WIKI_DE, "Benjamin Graham", "https://de.wikipedia.org/wiki/Benjamin_Graham"),
            ),
        ),
        Eintrag(
            "netnet", listOf(P_BENJAMIN_GRAHAM), 1934, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.WIKI_EN, "Net current asset value", "https://en.wikipedia.org/wiki/Net_current_asset_value"),
            Quelle(Rolle.WIKI_EN, "Benjamin Graham", "https://en.wikipedia.org/wiki/Benjamin_Graham"),
            Quelle(Rolle.PRUEFUNG, "Dudzinski und Kunkel (2014)", "https://doi.org/10.3905/joi.2014.23.1.017"),
            Quelle(Rolle.PRUEFUNG, "Oppenheimer (1986)", "https://doi.org/10.2469/faj.v42.n6.40"),
            ),
        ),
        Eintrag(
            "epv", listOf(P_BRUCE_GREENWALD), 2001, Stufe.KAUM, false, 3,
            listOf(
            Quelle(Rolle.WIKI_EN, "Bruce Greenwald", "https://en.wikipedia.org/wiki/Bruce_Greenwald"),
            ),
        ),
        Eintrag(
            "gordon", listOf(P_MYRON_J__GORDON, P_ELI_SHAPIRO), 1956, Stufe.KAUM, false, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Gordon und Shapiro (1956)", "https://doi.org/10.1287/mnsc.3.1.102"),
            Quelle(Rolle.ORIGINAL, "Gordon (1959)", "https://doi.org/10.2307/1927792"),
            Quelle(Rolle.WIKI_EN, "Dividend discount model", "https://en.wikipedia.org/wiki/Dividend_discount_model"),
            Quelle(Rolle.WIKI_EN, "Myron J. Gordon", "https://en.wikipedia.org/wiki/Myron_J._Gordon"),
            ),
        ),
        Eintrag(
            "residual", listOf(P_E__O__EDWARDS, P_P__W__BELL, P_J__A__OHLSON), 1961, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.WIKI_EN, "Residual income valuation", "https://en.wikipedia.org/wiki/Residual_income_valuation"),
            Quelle(Rolle.ORIGINAL, "Ohlson (1995)", "https://doi.org/10.1111/j.1911-3846.1995.tb00461.x"),
            Quelle(Rolle.PRUEFUNG, "Dechow, Hutton und Sloan (1999)", "https://doi.org/10.1016/s0165-4101(98)00049-4"),
            Quelle(Rolle.PRUEFUNG, "Frankel und Lee (1998)", "https://doi.org/10.1016/s0165-4101(98)00026-3"),
            ),
        ),
        Eintrag(
            "lynch", listOf(P_PETER_LYNCH, P_JOHN_ROTHCHILD, P_MARIO_FARINA), 1989, Stufe.KAUM, false, 3,
            listOf(
            Quelle(Rolle.WIKI_DE, "Peter Lynch", "https://de.wikipedia.org/wiki/Peter_Lynch"),
            Quelle(Rolle.WIKI_EN, "One Up on Wall Street", "https://en.wikipedia.org/wiki/One_Up_on_Wall_Street"),
            Quelle(Rolle.WIKI_EN, "PEG ratio", "https://en.wikipedia.org/wiki/PEG_ratio"),
            Quelle(Rolle.PRUEFUNG, "Easton (2004)", "https://doi.org/10.2308/accr.2004.79.1.73"),
            ),
        ),
        Eintrag(
            "bewertung_eigen", listOf(P_ASWATH_DAMODARAN), null, Stufe.KAUM, false, 3,
            listOf(
            Quelle(Rolle.WIKI_EN, "Aswath Damodaran", "https://en.wikipedia.org/wiki/Aswath_Damodaran"),
            Quelle(Rolle.PRUEFUNG, "Liu, Nissim und Thomas (2002)", "https://doi.org/10.1111/1475-679x.00042"),
            ),
        ),
        Eintrag(
            "magicformula", listOf(P_JOEL_GREENBLATT), 2005, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.WIKI_DE, "Magic Formula Investing", "https://de.wikipedia.org/wiki/Magic_Formula_Investing"),
            Quelle(Rolle.WIKI_EN, "Magic formula investing", "https://en.wikipedia.org/wiki/Magic_formula_investing"),
            Quelle(Rolle.PRUEFUNG, "Persson und Selander", "https://arc.hhs.se/download.aspx?MediumId=769"),
            Quelle(Rolle.PRUEFUNG, "Carlisle (2013)", "https://greenbackd.com/2013/03/12/how-to-beat-the-little-book-that-beats-the-market-redux-part-3/"),
            ),
        ),
        Eintrag(
            "finder_graham", listOf(P_BENJAMIN_GRAHAM), 1949, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.WIKI_DE, "The Intelligent Investor", "https://de.wikipedia.org/wiki/The_Intelligent_Investor"),
            Quelle(Rolle.WIKI_EN, "The Intelligent Investor", "https://en.wikipedia.org/wiki/The_Intelligent_Investor"),
            Quelle(Rolle.PRUEFUNG, "Oppenheimer (1984)", "https://rpc.cfainstitute.org/research/financial-analysts-journal/1984/a-test-of-ben-grahams-stock-selection-criteria"),
            ),
        ),
        Eintrag(
            "accruals", listOf(P_RICHARD_G__SLOAN), 1996, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Sloan (1996)", "https://doi.org/10.2308/tar-9608042309"),
            Quelle(Rolle.PRUEFUNG, "Green, Hand und Soliman (2011)", "https://doi.org/10.1287/mnsc.1110.1320"),
            Quelle(Rolle.PRUEFUNG, "Mashruwala, Rajgopal und Shevlin (2006)", "https://doi.org/10.1016/j.jacceco.2006.04.004"),
            ),
        ),
        Eintrag(
            "sharpe_sortino", listOf(P_WILLIAM_F__SHARPE, P_FRANK_A__SORTINO), 1966, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Sharpe (1966)", "https://doi.org/10.1086/294846"),
            Quelle(Rolle.ORIGINAL, "Sharpe (1994)", "https://web.stanford.edu/~wfsharpe/art/sr/sr.htm"),
            Quelle(Rolle.WIKI_DE, "Sharpe-Quotient", "https://de.wikipedia.org/wiki/Sharpe-Quotient"),
            Quelle(Rolle.WIKI_EN, "Sharpe ratio", "https://en.wikipedia.org/wiki/Sharpe_ratio"),
            Quelle(Rolle.PRUEFUNG, "Lo (2002)", "https://doi.org/10.2469/faj.v58.n4.2453"),
            ),
        ),
        Eintrag(
            "finder_neff", listOf(P_JOHN_B__NEFF), 1999, Stufe.KAUM, false, 2,
            listOf(
            Quelle(Rolle.WIKI_EN, "John Neff (investor)", "https://en.wikipedia.org/wiki/John_Neff_(investor)"),
            Quelle(Rolle.PRUEFUNG, "Basu (1977)", "https://doi.org/10.2307/2326304"),
            ),
        ),
        Eintrag(
            "finder_fisher", listOf(P_KENNETH_L__FISHER), 1984, Stufe.KAUM, false, 2,
            listOf(
            Quelle(Rolle.WIKI_EN, "Kenneth Fisher", "https://en.wikipedia.org/wiki/Kenneth_Fisher"),
            Quelle(Rolle.WIKI_DE, "Ken Fisher", "https://de.wikipedia.org/wiki/Ken_Fisher"),
            Quelle(Rolle.PRUEFUNG, "Senchack und Martin (1987)", "https://doi.org/10.2469/faj.v43.n2.46"),
            ),
        ),
        Eintrag(
            "finder_dreman", listOf(P_DAVID_DREMAN), 1980, Stufe.TEILWEISE, false, 2,
            listOf(
            Quelle(Rolle.WIKI_EN, "David Dreman", "https://en.wikipedia.org/wiki/David_Dreman"),
            Quelle(Rolle.ORIGINAL, "Dreman und Berry (1995)", "https://rpc.cfainstitute.org/research/financial-analysts-journal/1995/overreaction-underreaction-and-the-low-pe-effect"),
            Quelle(Rolle.PRUEFUNG, "Lakonishok, Shleifer und Vishny (1993)", "https://doi.org/10.3386/w4360"),
            ),
        ),
        Eintrag(
            "finder_oshaughnessy", listOf(P_JAMES_P__O_SHAUGHNESSY), 1997, Stufe.TEILWEISE, true, 2,
            listOf(
            Quelle(Rolle.WIKI_EN, "James O'Shaughnessy", "https://en.wikipedia.org/wiki/James_O%27Shaughnessy_(investor)"),
            Quelle(Rolle.PRUEFUNG, "Senchack und Martin (1987)", "https://doi.org/10.2469/faj.v43.n2.46"),
            ),
        ),
        Eintrag(
            "finder_canslim", listOf(P_WILLIAM_J__O_NEIL), null, Stufe.KAUM, false, 2,
            listOf(
            Quelle(Rolle.WIKI_DE, "CAN SLIM", "https://de.wikipedia.org/wiki/CAN_SLIM"),
            Quelle(Rolle.WIKI_EN, "CAN SLIM", "https://en.wikipedia.org/wiki/CAN_SLIM"),
            Quelle(Rolle.PRUEFUNG, "Carlson (2014)", "https://awealthofcommonsense.com/2014/08/closer-look-can-slim-performance-numbers/"),
            ),
        ),
        Eintrag(
            "finder_gallea", listOf(P_ANTHONY_GALLEA), 1998, Stufe.KAUM, false, 2,
            listOf(
            Quelle(Rolle.PRUEFUNG, "Lakonishok und Lee (2001)", "https://doi.org/10.1093/rfs/14.1.79"),
            Quelle(Rolle.PRUEFUNG, "NBER (1998)", "https://www.nber.org/papers/w6656"),
            ),
        ),
        Eintrag(
            "rule40", listOf(P_BRAD_FELD), 2015, Stufe.KAUM, false, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Feld (2015)", "https://feld.com/archives/2015/02/rule-40-healthy-saas-company/"),
            Quelle(Rolle.WIKI_DE, "Rule of 40", "https://de.wikipedia.org/wiki/Rule_of_40"),
            Quelle(Rolle.WIKI_EN, "Rule of 40", "https://en.wikipedia.org/wiki/Rule_of_40"),
            Quelle(Rolle.PRUEFUNG, "Tunguz (2015)", "https://tomtunguz.com/rule-of-40/"),
            ),
        ),
        Eintrag(
            "blasen_buffett", listOf(P_WARREN_BUFFETT, P_CAROL_LOOMIS), 2001, Stufe.KAUM, false, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Buffett, Fortune (2001)", "https://fortune.com/2001/12/10/warren-buffett-stock-market/"),
            Quelle(Rolle.WIKI_EN, "Buffett indicator", "https://en.wikipedia.org/wiki/Buffett_indicator"),
            Quelle(Rolle.PRUEFUNG, "Advisor Perspectives (2021)", "https://www.advisorperspectives.com/dshort/updates/2021/02/04/market-cap-to-gdp-an-updated-look-at-the-buffett-valuation-indicator"),
            ),
        ),
        Eintrag(
            "blasen_cape", listOf(P_JOHN_Y__CAMPBELL, P_ROBERT_J__SHILLER), 1988, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Campbell und Shiller (2001)", "https://www.nber.org/papers/w8221"),
            Quelle(Rolle.WIKI_DE, "Kurs-Gewinn-Verhältnis", "https://de.wikipedia.org/wiki/Kurs-Gewinn-Verh%C3%A4ltnis"),
            Quelle(Rolle.WIKI_EN, "Cyclically adjusted price-to-earnings ratio", "https://en.wikipedia.org/wiki/Cyclically_adjusted_price-to-earnings_ratio"),
            Quelle(Rolle.PRUEFUNG, "AQR, Asness (2012)", "https://www.aqr.com/Insights/Research/White-Papers/An-Old-Friend-The-Stock-Markets-Shiller-PE"),
            ),
        ),
        Eintrag(
            "sahm", listOf(P_CLAUDIA_SAHM), 2019, Stufe.TEILWEISE, true, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Sahm (2019)", "https://www.hamiltonproject.org/assets/files/Sahm_web_20190506.pdf"),
            Quelle(Rolle.WIKI_EN, "Sahm rule", "https://en.wikipedia.org/wiki/Sahm_rule"),
            ),
        ),
        Eintrag(
            "zinskurve", listOf(P_ARTURO_ESTRELLA, P_FREDERIC_S__MISHKIN, P_CAMPBELL_R__HARVEY), 1996, Stufe.GUT, true, 3,
            listOf(
            Quelle(Rolle.ORIGINAL, "Estrella und Mishkin (1996)", "https://www.newyorkfed.org/research/current_issues/ci2-7.html"),
            Quelle(Rolle.PRUEFUNG, "Estrella und Trubin (2006)", "https://msuweb.montclair.edu/~lebelp/EstrellaYieldCurveIndicatorFRBNY200608.pdf"),
            Quelle(Rolle.PRUEFUNG, "NY Fed, Fragen und Antworten", "https://www.newyorkfed.org/medialibrary/media/research/capital_markets/ycfaq.pdf"),
            Quelle(Rolle.WIKI_DE, "Zinsstrukturkurve", "https://de.wikipedia.org/wiki/Zinsstrukturkurve"),
            Quelle(Rolle.WIKI_EN, "Yield curve", "https://en.wikipedia.org/wiki/Yield_curve"),
            ),
        ),
        Eintrag(
            "bullbear", listOf(), null, Stufe.KAUM, false, 3,
            listOf(
            Quelle(Rolle.PRUEFUNG, "Cohen, Malloy und Pomorski (2012)", "https://www.nber.org/papers/w16454"),
            Quelle(Rolle.PRUEFUNG, "Desai und Kollegen (2002)", "https://www.cis.upenn.edu/~mkearns/finread/ShortInterest.pdf"),
            Quelle(Rolle.PRUEFUNG, "Katz, McCubbins und McMullin", "https://jkatz.caltech.edu/documents/28622/peads.pdf"),
            ),
        ),
    )

    fun von(id: String): Eintrag? = alle.firstOrNull { it.id == id }
}
