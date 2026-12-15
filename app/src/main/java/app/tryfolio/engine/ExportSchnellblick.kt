package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte

// "Auf einen Blick" oben in der Kurzuebersicht des Exports: was dafuer und was dagegen spricht, aus den Zahlen, die der Export ohnehin
// zeigt (Bilanzqualitaet, Bewertung, Analysten, Insider, Dividende, Modelle, Bilanz, Land, Krisen). Je Seite hoechstens vier Punkte,
// jeder mit seiner Zahl; fehlt die Grundlage, entfaellt der Punkt. Es ist keine Empfehlung: die Einstufung kommt aus den
// Bewertungsmodellen (ExportDaten.urteil), die Fusszeile "Keine Anlageberatung" steht daneben.
object ExportSchnellblick {
    const val MAX_PUNKTE = 4

    class Ergebnis(val pro: List<String>, val kontra: List<String>) {
        val leer: Boolean get() = pro.isEmpty() && kontra.isEmpty()
    }

    // Ein Punkt mit Gewicht (staerker zuerst) und fertigem Text
    private class Punkt(val gewicht: Double, val text: String)

    // Punkte der Waage nach Gewicht, je Seite hoechstens MAX_PUNKTE. Der Kursrueckgang (ueber 25 % gegen das Hoch der letzten 12 Monate) kommt
    // als Gegenpunkt dazu, wenn die Waage ihn nicht schon nennt; Analystenziele tragen den Hinweis, wenn sie veraltet sein koennen.
    internal fun ausWaage(d: ExportDaten, de: Boolean, w: ExportDaten.WaageDaten): Ergebnis {
        fun t(key: String, vararg x: String) = ExportTexte.text(de, key, x.toList())
        val veraltet = ExportBericht.zieleVeraltet(d)
        fun text(p: ExportDaten.WaagePunkt) =
            if (veraltet && p.schluessel.startsWith("ANALYSTEN_POSITIV")) p.text + " (" + t("pk.veraltetZusatz") + ")" else p.text
        // Der Hauptgrund des Urteils (Kurs gegen den Median der Modelle) steht zuerst in Dafuer oder Dagegen
        val median = medianPunkt(d, de)
        val pro = (listOfNotNull(median?.takeIf { it.first }?.second) + w.punkte.filter { it.dafuer }.sortedByDescending { it.gewicht }.map { text(it) }).take(MAX_PUNKTE)
        val kontra = ArrayList<String>((listOfNotNull(median?.takeIf { !it.first }?.second) + w.punkte.filter { !it.dafuer }.sortedByDescending { it.gewicht }.map { text(it) }).take(MAX_PUNKTE))
        val rueck = ExportBericht.rueckgangVomHoch(d)?.takeIf { it <= ExportBericht.RUECKGANG_STARK }
        val schonDa = w.punkte.any { !it.dafuer && it.schluessel == "WEIT_UNTER_HOCH" }
        if (rueck != null && !schonDa) {
            val extra = t("pk.kursrueckgang", ExportFormat.anteil(-rueck, 0, de))
            if (kontra.size >= MAX_PUNKTE) kontra[MAX_PUNKTE - 1] = extra else kontra += extra
        }
        return Ergebnis(pro, kontra)
    }

    // Abstand des Kurses zum Median der Modelle ab 10 %: (Dafuer ja/nein, Text); null ohne tragfaehiges Urteil oder bei kleinem Abstand
    internal fun medianPunkt(d: ExportDaten, de: Boolean): Pair<Boolean, String>? {
        val u = d.urteil?.takeIf { it.einstufung.isNotBlank() } ?: return null
        val s = u.sicherheitsmarge?.takeIf { it.isFinite() } ?: return null
        return if (s >= 0.10) true to ExportTexte.text(de, "pk.modellePro", listOf(ExportFormat.anteilKlug(s, de)))
        else if (s <= -0.10) false to ExportTexte.text(de, "pk.modelleKontra", listOf(ExportFormat.anteilKlug(-s, de)))
        else null
    }

    fun berechnen(d: ExportDaten, de: Boolean): Ergebnis {
        fun t(key: String, vararg w: String) = ExportTexte.text(de, key, w.toList())
        fun zahl(v: Double, nk: Int = 1) = ExportFormat.zahl(v, nk, de)
        fun prozent(v: Double, nk: Int = 0) = ExportFormat.prozent(v, nk, de)
        // Die Liste folgt der Waage: die hoechstgewichteten Punkte je Seite; ein laufender starker Kursrueckgang steht dabei
        val waage = d.waage?.takeIf { it.punkte.isNotEmpty() }
        if (waage != null) return ausWaage(d, de, waage)
        val pro = ArrayList<Punkt>()
        val kontra = ArrayList<Punkt>()

        // Bilanzqualitaet: Piotroski (0 bis 9) und Altman Z
        d.piotroski?.takeIf { it.geprueft >= 6 }?.let { p ->
            val von = p.geprueft.toString()
            if (p.score >= 7) pro += Punkt(p.score / 9.0, t("pk.piotroskiPro", p.score.toString(), von))
            else if (p.score <= 3) kontra += Punkt((9 - p.score) / 9.0, t("pk.piotroskiKontra", p.score.toString(), von))
        }
        d.altman?.let { a ->
            when (a.zone) {
                Qualitaet.Zone.SICHER -> pro += Punkt(0.8, t("pk.altmanPro", zahl(a.z, 2)))
                Qualitaet.Zone.GEFAEHRDET -> kontra += Punkt(1.0, t("pk.altmanKontra", zahl(a.z, 2)))
                Qualitaet.Zone.GRAU -> {}
            }
        }
        // Bewertung gegen die Branche
        val m = d.multiplikatoren
        val kgv = m?.kgv?.takeIf { it > 0.0 && it.isFinite() }
        val branche = m?.brancheKgv?.takeIf { it > 0.0 && it.isFinite() && !Qualitaet.ausgenommen(d.sektor, d.branche) && Damodaran.ohneUrteil(it, d.land) == null }
        if (kgv != null && branche != null) {
            // Dieselbe Schwelle wie die Karte der Seite (Damodaran.vergleich): ab 10 Prozent Abstand guenstiger oder teurer
            when (Damodaran.vergleich(kgv, branche)?.lage) {
                Damodaran.Lage.GUENSTIGER -> pro += Punkt(1.0 - kgv / branche, t("pk.kgvPro", zahl(kgv), zahl(branche)))
                Damodaran.Lage.TEURER -> kontra += Punkt(kgv / branche - 1.0, t("pk.kgvKontra", zahl(kgv), zahl(branche)))
                else -> {}
            }
        }
        // Modelle: Sicherheitsmarge
        d.urteil?.sicherheitsmarge?.let { s ->
            // Dieselbe Zahl wie die Sicherheitsmarge im Urteilskasten: Abstand des Kurses zum Median der Modelle, in Prozent des Medians
            if (s >= 0.10) pro += Punkt(s, t("pk.modellePro", ExportFormat.anteilKlug(s, de)))
            else if (s <= -0.10) kontra += Punkt(-s, t("pk.modelleKontra", ExportFormat.anteilKlug(-s, de)))
        }
        // Analysten: Note und mittleres Ziel gegen den Kurs
        d.analysten?.takeIf { it.anzahl >= 5 }?.let { a ->
            val note = a.note?.takeIf { it in 1.0..5.0 }
            val abstand = if (a.zielMittel != null && d.kurs != null && d.kurs > 0.0) a.zielMittel / d.kurs - 1.0 else null
            if (note != null && note <= 2.2 && (abstand == null || abstand > 0.0)) pro += Punkt(0.7, t("pk.analystenPro", zahl(note), a.anzahl.toString()))
            else if (note != null && note >= 3.5) kontra += Punkt(0.7, t("pk.analystenKontra", zahl(note), a.anzahl.toString()))
            if (abstand != null && abstand >= 0.15) pro += Punkt(abstand, t(if (ExportBericht.zieleVeraltet(d)) "pk.zielProAlt" else "pk.zielPro", ExportFormat.anteil(abstand, 0, de)))
            else if (abstand != null && abstand <= -0.05) kontra += Punkt(-abstand, t("pk.zielKontra", ExportFormat.anteil(-abstand, 0, de)))
        }
        // Insider: Kaeufe gegen Verkaeufe
        if (d.insider.isNotEmpty()) {
            val k = d.insider.count { it.kauf }
            val v = d.insider.size - k
            if (k > v) pro += Punkt(0.6, t("pk.insiderPro", k.toString(), v.toString()))
            else if (v >= 3 && v >= 2 * k) {
                val z = ExportBericht.insiderZahlen(d, de)
                val meld = ExportBericht.meldungenText(v, de)
                val pers = ExportBericht.personenText(z.personenVerkauf, de)
                kontra += Punkt(0.5, if (z.groessterVerkauf.isBlank()) t("pk.insiderKontraOhne", k.toString(), meld, pers) else t("pk.insiderKontra", k.toString(), meld, pers, z.groessterVerkauf))
            }
        }
        // Dividende
        // Eine Dividende ist nur dann ein Pluspunkt, wenn Gewinn und freier Cashflow sie tragen: bei einer Ausschuettung ueber
        // 100 % des Gewinns steht sie als Gegenpunkt, bei negativem freiem Cashflow entfaellt der Pluspunkt
        ExportBericht.divAnzeige(d)?.let { dv ->
            val quote = dv.quote
            val fcf = d.jahre.lastOrNull { it.freierCashflow != null }?.freierCashflow
            if (quote != null && quote > 100.0) kontra += Punkt(0.8, t("pk.dividendeKontra", prozent(quote, 0)))
            else if (fcf == null || fcf >= 0.0) dv.rendite?.takeIf { it >= 3.0 }?.let { pro += Punkt(it / 10.0, t("pk.dividendePro", prozent(it, 1))) }
        }
        // Bilanz: Eigenkapitalquote aus Bilanzsumme und Verbindlichkeiten
        ExportBericht.waage(d)?.takeIf { !Qualitaet.ausgenommen(d.sektor, d.branche) }?.let { w ->
            if (w.summe > 0.0) {
                val quote = 1.0 - w.verbindlichkeiten / w.summe
                if (quote >= 0.40) pro += Punkt(quote, t("pk.eigenkapitalPro", prozent(quote * 100.0)))
                else if (quote in 0.0..0.15) kontra += Punkt(1.0 - quote, t("pk.eigenkapitalKontra", prozent(quote * 100.0)))
            }
        }
        // Umsatz im letzten Jahr
        val ums = d.jahre.mapNotNull { it.umsatz }.takeIf { it.size >= 2 }
        if (ums != null && ums[ums.size - 2] > 0.0) {
            val g = ums.last() / ums[ums.size - 2] - 1.0
            if (g >= 0.08) pro += Punkt(g, t("pk.umsatzPro", prozent(g * 100.0)))
            else if (g <= -0.05) kontra += Punkt(-g, t("pk.umsatzKontra", prozent(-g * 100.0)))
        }
        // Land und fruehere Krisen
        d.landRisiko?.punkte?.let { p ->
            if (p >= 60.0) pro += Punkt(0.3, t("pk.landPro", zahl(p, 0)))
            else if (p < 40.0) kontra += Punkt(0.6, t("pk.landKontra", zahl(p, 0)))
        }
        d.szenarien?.krisen?.mapNotNull { it.aktie }?.minOrNull()?.takeIf { it <= -0.40 }?.let {
            kontra += Punkt(-it, t("pk.krisenKontra", ExportFormat.anteil(-it, 0, de)))
        }
        // Bewertung ohne Branchenvergleich: sehr hohes KGV
        if (kgv != null && branche == null && kgv >= 40.0) kontra += Punkt(0.4, t("pk.kgvHoch", zahl(kgv)))

        fun auswahl(l: List<Punkt>) = l.sortedByDescending { it.gewicht }.take(MAX_PUNKTE).map { it.text }
        return Ergebnis(auswahl(pro), auswahl(kontra))
    }
}
