package app.tryfolio.engine

import app.tryfolio.data.Candle

// [0912, Punkte 23 bis 27 aus IDEEN-088] Bear-Punkte, die in der Waage bisher fehlten, weil sie nur auf einer einzigen Zahl beruhten
// (Beta, KGV ab 50, letztes Quartal). Beispiel Umicore: 5 Punkte dafuer, 0 dagegen, obwohl Bewertung rot, Bilanz gelb und der Kurs
// unter der 200-Tage-Linie lagen. Die Eingaben kommen aus denselben Rechnungen wie die Zeilen der Wertpapierseite (die Ampeln sind
// dort dieselben Funktionen), diese Datei entscheidet nur, ob daraus ein Punkt wird. Reine Rechnung ohne Netz; fehlt eine Eingabe,
// gibt es keinen Punkt.
object BullBearLuecken {

    // Schwankung ab diesem Wert in Prozent im Jahr (Standardabweichung der Tagesrenditen, hochgerechnet). Markt etwa 15 bis 20 %,
    // Umicore 46 %. Gilt nur, wenn die Waage keinen Beta-Punkt (ab 1,5) hat.
    const val VOLA_AB = 40.0

    // Marge und Gewinnschwund
    const val MARGE_DUENN_BIS = 5.0
    const val GEWINN_SCHWUND_AB = 5.0
    const val SCHWUND_SCHRITTE = 2

    // Bilanzampel: gelb zaehlt halb, rot voll
    const val BILANZ_GELB_FAKTOR = 0.5

    // Bewertungsampel rot neben einem niedrigen erwarteten KGV zaehlt halb: beide Aussagen betreffen den Preis
    const val BEWERTUNG_NIEDRIG_FAKTOR = 0.5

    // Gruende der Bilanzampel als Bitmaske fuer den Text
    const val G_PIOTROSKI_MITTEL = 1
    const val G_ALTMAN_GRAU = 2
    const val G_SCHULDEN = 4
    const val G_BANK = 8
    const val G_PIOTROSKI_SCHWACH = 16
    const val G_ALTMAN_GEFAEHRDET = 32

    // Kurs unter der 200-Tage-Linie (Prozent, positiv) und ob die Gesamtrichtung der Indikatoren eher fallend oder fallend ist
    data class Trend(val unter200: Double, val fallend: Boolean)

    // Im Kurs steckendes Wachstum pro Jahr (Reverse DCF, Prozent) und das Vergleichswachstum: bisher oder erwartet (Prozent, null
    // ohne). ausserhalb: Loesung am Rand des Suchbereichs (mehr als 150 % pro Jahr). Nur gesetzt, wenn die Ampel der Zeile Bewertung rot ist.
    data class Bewertung(val steckt: Double, val ausserhalb: Boolean, val vergleich: Double?, val vergleichIstBisher: Boolean)

    // Bilanzampel der Seite gelb (rot = false) oder rot, dazu die Gruende (Bitmaske G_...)
    data class Bilanz(val rot: Boolean, val gruende: Int)

    // Nettomarge des letzten Jahres und durchschnittliche Gewinnveraenderung pro Jahr ueber die Jahre der Seite (beide Prozent),
    // schritte: Zahl der Jahresschritte, in denen der Gewinn sank; spanne: Jahre vom ersten bis zum letzten Jahr der Reihe
    data class Marge(val marge: Double, val gewinnProJahr: Double, val schritte: Int, val spanne: Int)

    // Alle Eingaben, null = unbekannt
    data class Eingabe(
        val vola: Double? = null,
        val bewertung: Bewertung? = null,
        val bilanz: Bilanz? = null,
        val trend: Trend? = null,
        val marge: Marge? = null,
        // [0912, Punkt 1] ATM-Programm, variable Wandlung, genehmigte Aktien (aus Meldungen und Berichten bei der SEC)
        val vertraege: VerwaesserungText.Vertraege? = null,
    )

    // ------------------------------------------------------------ Eingaben aus Kursen und Jahreszahlen

    // Schwankung aus den letzten gut 250 Tageskursen, wie im Export einer Aktie (ExportRechnung.schwankungProzent); null mit zu wenigen Kursen
    fun vola(kerzen: List<Candle>): Double? =
        ExportRechnung.schwankungProzent(kerzen.filter { it.close > 0.0 && it.close.isFinite() }.takeLast(253), krypto = false)?.takeIf { it.isFinite() }

    // Abstand des letzten Kurses unter dem 200-Tage-Schnitt (Prozent) und Richtung der Indikatoren. unter200 null, wenn der Kurs ueber der
    // Linie liegt oder die Reihe zu kurz ist.
    fun trend(unter200Abstand: Double?, wort: Gesamtrichtung.Wort?): Trend? {
        val a = unter200Abstand?.takeIf { it.isFinite() && it < 0.0 } ?: return null
        val w = wort ?: return null
        return Trend(-a, w == Gesamtrichtung.Wort.EHER_FALLEND || w == Gesamtrichtung.Wort.FALLEND)
    }

    // Marge und Gewinnentwicklung aus den Jahren der Seite (aelteste zuerst, Paare Umsatz und Nettogewinn). Wie die Zeile Bewertung zaehlt
    // das Wachstum vom ersten zum letzten Jahr (ReverseDcf.bisher); null ohne positiven Anfangs- und Endgewinn oder ohne Umsatz.
    fun marge(jahre: List<Pair<Double, Double>>): Marge? {
        if (jahre.size < SCHWUND_SCHRITTE + 1) return null
        val wachstum = ReverseDcf.bisher(jahre.map { it.second }) ?: return null
        val letzt = jahre.last()
        if (!(letzt.first > 0.0) || !letzt.first.isFinite() || !letzt.second.isFinite()) return null
        val gesunken = jahre.map { it.second }.zipWithNext().count { (a, b) -> b < a }
        return Marge(letzt.second / letzt.first * 100.0, wachstum, gesunken, jahre.size - 1)
    }

    // ------------------------------------------------------------ Punkte

    // Neue Punkte zu den schon vorhandenen Kennzahlen: Dopplungen mit bestehenden Punkten entfallen oder zaehlen weniger.
    fun punkte(f: BullBear.Fakten, vorhanden: Set<BullBear.Kennzahl>, bilanzgeschaeft: Boolean): List<BullBear.Punkt> {
        val e = f.luecken ?: return emptyList()
        val aus = ArrayList<BullBear.Punkt>()
        fun k(kz: BullBear.Kennzahl, faktor: Double, vararg w: Double) {
            aus += BullBear.Punkt(kz.seite, kennzahl = kz, werte = w.toList(), faktor = faktor)
        }
        // 23: eigene Schwankung, wenn der Beta-Punkt fehlt (oft kein Beta bei europaeischen Werten)
        e.vola?.takeIf { it >= VOLA_AB && BullBear.Kennzahl.SCHWANKUNG !in vorhanden }?.let { k(BullBear.Kennzahl.SCHWANKUNG_EIGEN, 1.0, it) }
        // 24: Bewertungsampel rot; ein KGV ab 50 meldet dieselbe Teuerung schon, ein niedriges erwartetes KGV widerspricht halb
        e.bewertung?.takeIf { !bilanzgeschaeft && BullBear.Kennzahl.BEWERTUNG_HOCH !in vorhanden }?.let { b ->
            val faktor = if (BullBear.Kennzahl.BEWERTUNG_NIEDRIG in vorhanden) BEWERTUNG_NIEDRIG_FAKTOR else 1.0
            val art = if (b.vergleich == null) 0.0 else if (b.vergleichIstBisher) 1.0 else 2.0
            k(BullBear.Kennzahl.BEWERTUNG_ROT, faktor, b.steckt, if (b.ausserhalb) 1.0 else 0.0, b.vergleich ?: 0.0, art)
        }
        // 25: Bilanzampel gelb oder rot, wenn kein einzelner Bilanzpunkt (Altman, Beneish, Piotroski) schon da ist
        e.bilanz?.takeIf {
            BullBear.Kennzahl.BILANZ_GEFAEHRDET !in vorhanden && BullBear.Kennzahl.BILANZ_AUFFAELLIG !in vorhanden &&
                BullBear.Kennzahl.PIOTROSKI_SCHWACH !in vorhanden
        }?.let { b -> k(BullBear.Kennzahl.BILANZ_AMPEL, if (b.rot) 1.0 else BILANZ_GELB_FAKTOR, if (b.rot) 1.0 else 0.0, b.gruende.toDouble()) }
        // 26: Kurs unter der 200-Tage-Linie und Indikatoren zusammen eher fallend
        e.trend?.takeIf { it.fallend && it.unter200 > 0.0 }?.let { k(BullBear.Kennzahl.TREND_ABWAERTS, 1.0, it.unter200) }
        // 27: duenne Marge und mehrjaehrig sinkender Gewinn; ein Verlust hat seinen eigenen Punkt, Banken haben keine Nettomarge
        e.marge?.takeIf { !bilanzgeschaeft && BullBear.Kennzahl.VERLUST !in vorhanden }?.let { m ->
            if (m.marge > 0.0 && m.marge <= MARGE_DUENN_BIS && m.gewinnProJahr <= -GEWINN_SCHWUND_AB && m.schritte >= SCHWUND_SCHRITTE)
                k(BullBear.Kennzahl.MARGE_SCHRUMPFT, 1.0, m.marge, m.gewinnProJahr, m.spanne.toDouble())
        }
        // 1: Verwaesserung durch Vertraege (ATM, variabler Wandlungspreis, genehmigte Aktien fast ausgegeben); zaehlt halb, wenn die Aktienzahl schon
        // gestiegen ist (VERWAESSERUNG), und nicht bei Banken
        e.vertraege?.takeIf { !it.leer && !bilanzgeschaeft }?.let { v ->
            k(BullBear.Kennzahl.VERWAESSERUNG_VERTRAG, if (BullBear.Kennzahl.VERWAESSERUNG in vorhanden) 0.5 else 1.0, v.maske.toDouble(), v.atmBetrag, v.genehmigtAnteil)
        }
        return aus
    }
}
