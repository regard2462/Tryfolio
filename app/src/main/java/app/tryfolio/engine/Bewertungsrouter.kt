package app.tryfolio.engine

// [0.90] Sektor-Routing der Bewertungsmodelle: EINE Zuordnung von Gattung und Modell zu einer Rolle. Jede Stelle, die fragt, ob ein Modell zu einer Aktie
// passt (Basismodelle, Zusatzmodelle, Zeilen unter den Modellen, Finanzwerte), ruft rolle() oder passt() auf; nirgends sonst steht eine Gattungsregel.
//
// Rollen: ZAEHLT = der Wert geht in Median und Spanne ein, NEBENWERT = der Wert steht da und zaehlt nicht (Untergrenze, Konvention ohne Studie, Doppelung),
// AUS = das Modell passt nicht zur Gattung und wird nicht gerechnet. Der Median bleibt ungewichtet: es gibt keine Gewichte (Gewichte waeren ungepruefte Parameter).
//
// Gattungen: Bank und Versicherer (Yahoo-Branche mit Bank, Versicherung, Hypothek, Kreditdienst; die Tabelle trennt sie vorsorglich), REIT (Sektor Real Estate,
// Branche REIT), Software (Wachstum: Branche Software, SaaS, Cloud, IT-Dienste, Internet), Zykliker (Lynch-Typ Zykliker, LynchTyp.kt) und Reife (alle anderen).
// Die Reihenfolge der Pruefung: Bank, REIT, Software, Zykliker, Reife.
//
//   Modell                    Bank Vers. REIT Soft. Zykl. Reife
//   DCF (FCF der Aktionaere)   -    -    Z    Z     Z     Z     bei REIT ersetzt vom AFFO-Modell, sobald es einen Wert hat
//   Graham-Zahl                -    -    -    Z     Z     Z
//   Graham-Formel              -    -    -    N     N     N     Graham riet 1974 selbst von ihr ab
//   Ertragswert (EPV)          -    -    -    Z     Z     Z
//   Gordon                     Z    Z    Z    Z     Z     Z     ersetzt vom Total-Payout-Modell, wenn die Rueckkaeufe die Dividende uebersteigen
//   Residualeinkommen          Z    Z    Z    Z     Z     Z     bei Bank und Versicherer ersetzt vom Excess Return, sobald er einen Wert hat
//   Lynch                      Z    Z    -    Z     Z     Z     bei Zyklikern meldet das Modell selbst den Grund Zykliker
//   KGV Historie               Z    Z    -    Z     Z     Z
//   EV/EBIT Historie           -    -    -    Z     Z     Z
//   KUV Historie               -    -    -    Z     Z     Z
//   KGV Branche                -    -    -    Z     Z     Z
//   Net-Net                    -    -    -    N     N     N     Untergrenze
//   EV/FCF Historie            -    -    -    Z     Z     Z
//   FCF-Rendite (Entity-FCF)   -    -    -    Z     Z     Z
//   EVA                        -    -    -    Z     Z     Z
//   REIT P/FFO, AFFO           -    -    Z    -     -     -
//   H-Modell                   Z    Z    Z    Z     Z     Z     Nebenwert, wenn Gordon oder Total Payout in der Spanne steht (selbe Dividende)
//   Rule of 40                 -    -    -    N     -     -
//   Excess Return              Z    Z    -    -     -     -
//   Gerechtfertigtes KBV       N    N    -    -     -     -
//   Buchwert ohne AOCI         N    N    -    -     -     -
//   Bazin                      N    N    N    N     N     N
//   Rankia                     N    N    -    N     N     N
//   EV/EBITDA Historie         -    -    -    Z     Z     Z
//   Forward-KGV                Z    Z    -    Z     Z     Z
//   Total Payout               Z    Z    Z    Z     Z     Z     Nebenwert, solange die Rueckkaeufe die Dividende nicht uebersteigen
//   Weiss                      N    N    -    N     N     N     REIT: Ausschuettung liegt immer ueber der Grenze von 80 %
//   Strenger Net-Net (NNWC)    -    -    -    N     N     N
//   Normalisierter Gewinn      -    -    -    -     N     -     nur Zykliker
//   10-Cap, Payback, Lao Tang  -    -    -    N     N     N     brauchen Owner Earnings oder freien Cashflow
//   Sticker Price              N    N    -    N     N     N
//   PR-Ratio                   N    N    -    -     -     N     nach Ding Ning nicht fuer Zykliker und Tech
//   Zeile Erwartete Rendite    N    N    -    N     N     N     Zeile unter den Modellen, kein Spannenwert
//   Zeile Rule of X            -    -    -    N     -     -
//   Zeile Franchise Value      -    -    -    N     N     N     nur, wo der EPV gerechnet wird
//
// Historienmodelle (KGV, KUV, EV/EBIT, EV/EBITDA, EV/FCF, P/FFO, Forward-KGV) zaehlen nur, wenn ihr Median aus mindestens HISTORIE_JAHRE_MIN Jahren stammt;
// aus weniger Jahren steht der Wert als Nebenwert da (SAP: 58,2 mal aus vier Berichten, Modellwert 432 $ bei einem Kurs weit darunter).
//
// Z zaehlt, N Nebenwert (oder Zeile ohne Spannenwert), - aus. Ersetzungen zur Laufzeit (zwei Modelle derselben Familie, nur eines zaehlt) stehen in
// Bewertungsmodelle085.ersetzt: die ersetzte Zeile bleibt als Nebenwert sichtbar. Graham-Zahl, EV-Modelle und Net-Net gibt es bei Banken nie.
object Bewertungsrouter {

    enum class Typ { BANK, VERSICHERER, REIT, SOFTWARE, ZYKLIKER, REIFE }

    enum class Rolle { ZAEHLT, NEBENWERT, AUS }

    // [0.90] Ein Median der eigenen Geschichte braucht so viele Jahre (Berichte, bei Baendern Jahre zwischen erster und letzter Woche), um zu zaehlen: ein
    // einzelner Konjunkturzyklus oder drei Jahre Hochstimmung sind kein Mass fuer "normal". Das gilt fuer alle Modelle in HISTORIE_MODELLE.
    const val HISTORIE_JAHRE_MIN = 6.0

    // Namen (Enum-Namen beider Modellmengen) der Modelle, die ihren Wert aus der eigenen Geschichte holen
    val HISTORIE_MODELLE: Set<String> = setOf("KGV_HISTORIE", "KUV_HISTORIE", "EV_EBIT_HISTORIE", "EV_EBITDA_HISTORIE", "EV_FCF_HISTORIE", "REIT_P_FFO", "FORWARD_KGV")

    // Ein Band von sechs Jahren hat 5,996 Jahre zu 365 Tagen: die Rundung der Tage zaehlt nicht gegen es
    private const val HISTORIE_TOLERANZ = 0.1

    fun historieZuKurz(jahre: Double?): Boolean = jahre != null && jahre < HISTORIE_JAHRE_MIN - HISTORIE_TOLERANZ

    // Spalten in der Reihenfolge von Typ: Bank, Versicherer, REIT, Software, Zykliker, Reife
    private val TABELLE: Map<String, String> = mapOf(
        "DCF" to "--ZZZZ",
        "GRAHAM_ZAHL" to "---ZZZ",
        "GRAHAM_FORMEL" to "---NNN",
        "EPV" to "---ZZZ",
        "GORDON" to "ZZZZZZ",
        "RESIDUAL" to "ZZZZZZ",
        "LYNCH" to "ZZ-ZZZ",
        "KGV_HISTORIE" to "ZZ-ZZZ",
        "EV_EBIT_HISTORIE" to "---ZZZ",
        "KUV_HISTORIE" to "---ZZZ",
        "KGV_BRANCHE" to "---ZZZ",
        "NETNET" to "---NNN",
        "EV_FCF_HISTORIE" to "---ZZZ",
        "FCF_YIELD" to "---ZZZ",
        "EVA" to "---ZZZ",
        "REIT_P_FFO" to "--Z---",
        "REIT_AFFO" to "--Z---",
        "DIVIDEND_H_MODEL" to "ZZZZZZ",
        "RULE_OF_40_EV_UMSATZ" to "---N--",
        "EXCESS_RETURN" to "ZZ----",
        "JUSTIFIED_PB" to "NN----",
        "BV_OHNE_AOCI" to "NN----",
        "BAZIN" to "NNNNNN",
        "RANKIA" to "NN-NNN",
        "EV_EBITDA_HISTORIE" to "---ZZZ",
        "FORWARD_KGV" to "ZZ-ZZZ",
        "TOTAL_PAYOUT" to "ZZZZZZ",
        "WEISS" to "NN-NNN",
        "NNWC" to "---NNN",
        "NORMALISIERTER_GEWINN" to "----N-",
        "ZEHN_CAP" to "---NNN",
        "PAYBACK_ZEIT" to "---NNN",
        "LAO_TANG" to "---NNN",
        "STICKER_PREIS" to "NN-NNN",
        "PR_RATIO" to "NN---N",
        "ZEILE_ERWARTETE_RENDITE" to "NN-NNN",
        "ZEILE_RULE_OF_X" to "---N--",
        "ZEILE_FRANCHISE" to "---NNN",
    )

    // Gattung ohne Branche: Bank, REIT oder Reife (fuer Aufrufe, die nur die Gattung der Eingabe kennen)
    fun typVon(g: Bewertungsmodelle.Gattung): Typ = when (g) {
        Bewertungsmodelle.Gattung.BANK -> Typ.BANK
        Bewertungsmodelle.Gattung.REIT -> Typ.REIT
        Bewertungsmodelle.Gattung.NORMAL -> Typ.REIFE
    }

    fun typ(e: Bewertungsmodelle.Eingabe): Typ = when {
        e.gattung == Bewertungsmodelle.Gattung.BANK -> if (e.branche.lowercase().contains("insurance")) Typ.VERSICHERER else Typ.BANK
        e.gattung == Bewertungsmodelle.Gattung.REIT -> Typ.REIT
        Bewertungsmodelle085.istSaas(e.sektor, e.branche) -> Typ.SOFTWARE
        e.lynch?.typ == LynchTyp.Typ.ZYKLIKER -> Typ.ZYKLIKER
        // [0.90] Eine zyklische Branche (Ford: Autohersteller) ist fuer die Modellwahl ein Zykliker, auch wenn Verlustjahr (Turnaround) oder Kurs unter Buchwert (Substanz) den Lynch-Typ bestimmen
        (e.lynch?.typ == LynchTyp.Typ.TURNAROUND || e.lynch?.typ == LynchTyp.Typ.SUBSTANZ) && BullBear.zyklisch(e.sektor, e.branche) -> Typ.ZYKLIKER
        else -> Typ.REIFE
    }

    // DIE Zuordnung: Rolle eines Modells (Name des Enums oder einer Zeile, siehe Tabelle) bei einem Typ. Ein unbekannter Name ist AUS.
    fun rolle(typ: Typ, modell: String): Rolle = when (TABELLE[modell]?.get(typ.ordinal)) {
        'Z' -> Rolle.ZAEHLT
        'N' -> Rolle.NEBENWERT
        else -> Rolle.AUS
    }

    // [0.90] Modelle, die den Unternehmenswert (Boersenwert plus Schulden minus Kasse) brauchen: bei Herstellern mit Finanzsparte zaehlen die Kundenkredite im
    // Schuldenstand als Industrieschulden und drueckten die Werte (Toyota: EV/EBIT 8,5 $, EV/EBITDA 11,5 $ bei 21 $ Kurs). Dort Nebenwert statt zaehlend.
    private val EV_MODELLE = setOf("EV_EBIT_HISTORIE", "EV_EBITDA_HISTORIE", "EV_FCF_HISTORIE", "FCF_YIELD", "EVA")

    fun finanzsparte(e: Bewertungsmodelle.Eingabe): Boolean = Qualitaet.finanzsparte(e.branche, e.jahre)

    private fun mitFinanzsparte(e: Bewertungsmodelle.Eingabe, name: String, r: Rolle): Rolle =
        if (r == Rolle.ZAEHLT && name in EV_MODELLE && finanzsparte(e)) Rolle.NEBENWERT else r

    fun rolle(e: Bewertungsmodelle.Eingabe, m: Bewertungsmodelle085.Modell): Rolle = mitFinanzsparte(e, m.name, rolle(typ(e), m.name))

    fun passt(e: Bewertungsmodelle.Eingabe, m: Bewertungsmodelle085.Modell): Boolean = rolle(e, m) != Rolle.AUS

    fun passt(e: Bewertungsmodelle.Eingabe, m: Bewertungsmodelle.Modell): Boolean = rolle(typ(e), m.name) != Rolle.AUS

    // Nur die Gattung bekannt (Bewertungsmodelle.passt)
    fun passt(g: Bewertungsmodelle.Gattung, m: Bewertungsmodelle.Modell): Boolean = rolle(typVon(g), m.name) != Rolle.AUS

    fun zeigtRendite(e: Bewertungsmodelle.Eingabe): Boolean = rolle(typ(e), "ZEILE_ERWARTETE_RENDITE") != Rolle.AUS
    fun zeigtRuleOfX(e: Bewertungsmodelle.Eingabe): Boolean = rolle(typ(e), "ZEILE_RULE_OF_X") != Rolle.AUS
    fun zeigtFranchise(e: Bewertungsmodelle.Eingabe): Boolean = rolle(typ(e), "ZEILE_FRANCHISE") != Rolle.AUS

    // Alle Namen der Tabelle (fuer den Test, der jedes Modell der beiden Enums darin sucht)
    internal val NAMEN: Set<String> get() = TABELLE.keys
}
