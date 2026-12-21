package app.tryfolio.engine

// Honest aging: every maintained content has a status (date of the data) and a profile with two thresholds in months.
// From the first threshold the app shows the status discreetly on the content, from the second it hides the content or
// marks it clearly as outdated, depending on whether it is then still useful. The building block only calculates; the clock comes from Uhr.
object Alter {

    enum class Zustand { FRISCH, ALT, VERALTET }

    // What happens after the second threshold: AUSBLENDEN (content is dropped) or KENNZEICHNEN (stays, with the note
    // "veraltet"). nie: second threshold 0 means that the content is never hidden or marked as outdated.
    enum class Danach { AUSBLENDEN, KENNZEICHNEN }

    class Profil(val name: String, val warnenMonate: Int, val ausblendenMonate: Int, val danach: Danach)

    // Profiles per content kind (thresholds in months). Rationale: the faster a statement changes, the earlier
    // the note; what still makes sense without being current (review, background) stays with its status.
    val LAGEBILD = Profil("lagebild", 9, 24, Danach.AUSBLENDEN)
    val REKORD = Profil("rekord", 36, 0, Danach.KENNZEICHNEN)
    val STRUKTUREN = Profil("strukturen", 12, 36, Danach.KENNZEICHNEN)
    val LAENDER_PERSONEN = Profil("personen", 6, 0, Danach.KENNZEICHNEN)
    val KATALOG = Profil("katalog", 12, 0, Danach.KENNZEICHNEN)
    val IPO_BEVORSTEHEND = Profil("ipo", 3, 6, Danach.AUSBLENDEN)
    val FINANZWISSEN = Profil("finanzwissen", 12, 0, Danach.KENNZEICHNEN)
    val SANKTIONEN = Profil("sanktionen", 6, 18, Danach.KENNZEICHNEN)
    val INVESTOREN = Profil("investoren", 6, 24, Danach.KENNZEICHNEN)
    val ETF_LAENDER = Profil("etfLaender", 6, 24, Danach.KENNZEICHNEN)
    val REGIERUNG = Profil("regierung", 6, 0, Danach.KENNZEICHNEN)
    val HANDEL = Profil("handel", 24, 0, Danach.KENNZEICHNEN)
    val KONFLIKTE = Profil("konflikte", 14, 38, Danach.KENNZEICHNEN)
    val STEUERWERTE = Profil("steuerwerte", 12, 0, Danach.KENNZEICHNEN)
    // Quarterly publication with a delay of three months (house prices Dallas Fed)
    val QUARTAL = Profil("quartal", 6, 18, Danach.KENNZEICHNEN)
    // Appears in January and in July (Big Mac Index)
    val HALBJAHR = Profil("halbjahr", 9, 24, Danach.KENNZEICHNEN)
    // Monthly publication (oil worldwide, EIA): after a year without a new file the section is dropped
    val MONATLICH = Profil("monatlich", 3, 12, Danach.AUSBLENDEN)
    val STANDARD = Profil("standard", 12, 36, Danach.KENNZEICHNEN)
    // Interconnections: contracts and holdings change often; the information stays visible with its status
    val NETZ = Profil("netz", 6, 24, Danach.KENNZEICHNEN)
    // Monthly index series (Geopolitical Risk, Economic Policy Uncertainty): after four months without a new file the note
    // about the status, the long series is never hidden
    val MONATSREIHE = Profil("monatsreihe", 4, 0, Danach.KENNZEICHNEN)
    // Annual data with a delay of about one year (emissions per company: EPA and EU emissions trading)
    val JAEHRLICH = Profil("jaehrlich", 24, 0, Danach.KENNZEICHNEN)

    // Profile per file of the data bundle (name as in assets/); unknown files get STANDARD.
    private val DATEIEN = mapOf(
        "durchbrueche/inhalt.json" to LAGEBILD,
        "globus/strukturen.json" to STRUKTUREN,
        "globus/laenderdaten.json" to LAENDER_PERSONEN,
        // Office holders, seat distributions and election dates change continually: from six months with status
        "globus/politik.json" to LAENDER_PERSONEN,
        // Heads of the institutions, governing parties and central bank values change: from six months with status
        "globus/institutionen.json" to LAENDER_PERSONEN,
        "globus/parteien.json" to LAENDER_PERSONEN,
        "globus/boersen.json" to STANDARD,
        "katalog.json" to KATALOG,
        "globus/etf-laender.json" to ETF_LAENDER,
        "globus/sanktionen.json" to SANKTIONEN,
        "globus/konflikte.json" to KONFLIKTE,
        "globus/firmen.json" to KATALOG,
        "globus/firmen-privat.json" to KATALOG,
        "globus/ersatz.json" to HANDEL,
        "globus/steckbrief.json" to HANDEL,
        "globus/taetigkeit.json" to KATALOG,
        "globus/wiki-wirtschaft.json" to KATALOG,
        "copytrading/investoren.json" to INVESTOREN,
        "copytrading/gesamt13f.json" to INVESTOREN,
        "copytrading/amt.json" to REGIERUNG,
        "firmen/emissionen.json" to JAEHRLICH,
        "firmen/emissionen-eu.json" to JAEHRLICH,
        "firmen/staatsgeld-eu.json" to JAEHRLICH,
        "copytrading/personen.json" to REGIERUNG,
        "steuerwerte.json" to STEUERWERTE,
        "steuerlaender.json" to STEUERWERTE,
        "quellensteuer.json" to STEUERWERTE,
        "welt/einfluss.json" to STRUKTUREN,
        "welt/rohstoffe.json" to HANDEL,
        "welt/anlagen.json" to HANDEL,
        "indikatoren/warnzeichen_rueckblick.json" to HANDEL,
        "copytrading/cluster.json" to HANDEL,
        "analysten/haeuser.json" to STANDARD,
        // Dallas Fed quarterly
        "globus/hauspreise.json" to QUARTAL,
        // Annual values of the World Bank and the UNDP, Big Mac Index twice a year
        "globus/waehrung.json" to STANDARD,
        "globus/bigmac.json" to HALBJAHR,
        "globus/ranglisten.json" to STANDARD,
        "globus/ranglisten-wipo.json" to STANDARD,
        // Damodaran updates in January and in July, the file still carried the status of February in November 2026
        "globus/laenderpraemie.json" to STANDARD,
        // ETRX brings a new status every month, the file in the package is enough once a year
        "globus/zoll-us.json" to STANDARD,
        // The FATF updates its lists three times a year
        "globus/fatf.json" to HALBJAHR,
        "indikatoren/rezession_nyfed.json" to STANDARD,
        // Archive of the CFTC: the new weeks are added on the user's side, the file itself is enough once a year
        "indikatoren/cot_archiv.json" to STANDARD,
        "indikatoren/krypto_fng.json" to STANDARD,
        // Averages over decades: one more year changes little
        "indikatoren/kursmuster.json" to REKORD,
        // Values at earlier highs and lows: new only with the next major high or bottom
        "indikatoren/zeichen_rueckblick.json" to REKORD,
        "welt/oel.json" to MONATLICH,
        // Annual values of the EIA per country and flaring estimates of the EOG: one more year is added once a year
        "welt/energie.json" to JAEHRLICH,
        // Monthly reports of the central banks to the IMF, delay of one to two months
        "welt/gold.json" to MONATLICH,
        // Annual values of the World Bank on government revenue, interest expenditure and reserves
        "globus/schulden.json" to STANDARD,
        // Monthly values since 1913: one more year changes the long view little
        "indikatoren/lange_reihen.json" to STANDARD,
        // Completed past (Bitcoin until 2014): changes only on corrections by the source
        "indikatoren/btc_frueh.json" to REKORD,
        // The source presents a table with one more year every spring
        "indikatoren/lebensrenditen.json" to STANDARD,
        // Century series of the central banks, rarely supplemented
        "globus/langreihen.json" to REKORD,
        // Annual reports of the funds (Form N-CEN): one more year is added in spring
        "etf-abstand.json" to STANDARD,
        // Fund list from Form N-CEN: one more year is added in spring, the app fetches costs and volume from Yahoo itself
        "etf-produkte.json" to STANDARD,
        // Monthly series of the BIS: the app fetches newer values per country itself
        "globus/leitzins.json" to STANDARD,
        // Projections of the Fed four times a year; the app fetches a new meeting itself
        "indikatoren/fed_punkte.json" to QUARTAL,
        "netz/kanten.json" to NETZ,
        // Annual reports appear once a year; the file is renewed with the new reports
        "netz/zulieferer.json" to NETZ,
        // Monthly series with a delay of one to three months; the source appears monthly, the series stays visible with its status
        "indikatoren/gpr.json" to MONATSREIHE,
        "indikatoren/epu.json" to MONATSREIHE,
        // Industry P/E and risk premium appear once a year, at the beginning of January
        "welt/damodaran.json" to JAEHRLICH,
        // Company list of the industries: appears with the industry values, at the beginning of January
        "welt/damodaran-firmen.json" to JAEHRLICH,
        // Annual series of the UCDP with a delay of three months, new version in spring
        "globus/konflikte-reihe.json" to KONFLIKTE,
        // Free copytrading and government data (B6): filings of Senate, House, government, Congress, wealth, WARN and lobbying
        "copytrading/senat.json" to REGIERUNG,
        "copytrading/haus.json" to REGIERUNG,
        "copytrading/regierung.json" to REGIERUNG,
        "copytrading/kongress.json" to REGIERUNG,
        "copytrading/vermoegen.json" to JAEHRLICH,
        "behoerden/entlassungen.json" to QUARTAL,
        "behoerden/lobbying.json" to QUARTAL,
        // Review of the top 20 (stock finder): one reference date per month, the lists of old reference dates are frozen, the performance to date is recalculated in advance with new prices
        "indikatoren/finder_top20.json" to MONATSREIHE,
    )

    fun ageProfileFor(datei: String): Profil = DATEIEN[datei] ?: STANDARD

    // All files with their own profile (the test requires that every maintained file is listed here).
    fun listedFiles(): Set<String> = DATEIEN.keys

    // Days since 1970 for JJJJ-MM-TT or JJJJ-MM (start of month); null if nothing matches.
    fun dayOf(stand: String): Long? {
        val m = Regex("^(\\d{4})-(\\d{2})(?:-(\\d{2}))?$").find(stand.trim()) ?: return null
        val j = m.groupValues[1].toInt()
        val mo = m.groupValues[2].toInt()
        val t = m.groupValues[3].ifEmpty { "1" }.toInt()
        if (mo !in 1..12 || t !in 1..31) return null
        // Valid date? (for example not February 31)
        return runCatching { java.time.LocalDate.of(j, mo, t).toEpochDay() }.getOrNull()
    }

    // Full months between stand and jetzt (milliseconds); 0 for an unreadable status or a status in the future.
    fun monthsOf(stand: String, jetzt: Long): Int {
        val tage = dayOf(stand) ?: return 0
        val s = java.time.LocalDate.ofEpochDay(tage)
        val h = java.time.LocalDate.ofEpochDay(Math.floorDiv(jetzt, 86_400_000L))
        val m = (h.year - s.year) * 12 + (h.monthValue - s.monthValue) - if (h.dayOfMonth < s.dayOfMonth) 1 else 0
        return m.coerceAtLeast(0)
    }

    // State of a content with status. Without a readable status the content counts as VERALTET, unless the profile is
    // KENNZEICHNEN without a second threshold: what does not reveal its age is not shown as current.
    fun zustand(stand: String, profil: Profil, jetzt: Long): Zustand {
        if (dayOf(stand) == null) return Zustand.ALT
        val m = monthsOf(stand, jetzt)
        return when {
            profil.ausblendenMonate > 0 && m >= profil.ausblendenMonate -> Zustand.VERALTET
            m >= profil.warnenMonate -> Zustand.ALT
            else -> Zustand.FRISCH
        }
    }

    // Should the content be dropped entirely (VERALTET and the profile hides it)?
    fun isHiddenByAge(stand: String, profil: Profil, jetzt: Long): Boolean =
        profil.danach == Danach.AUSBLENDEN && zustand(stand, profil, jetzt) == Zustand.VERALTET

    // Marker "11/2026" from a status (empty for an unreadable status)
    fun markOf(stand: String): String {
        val t = dayOf(stand) ?: return ""
        val d = java.time.LocalDate.ofEpochDay(t)
        return d.monthValue.toString().padStart(2, '0') + "/" + d.year
    }
}
