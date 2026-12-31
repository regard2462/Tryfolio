package app.tryfolio.engine

// How well a point of the balance (BullBear) is proven to say something about the later price. The balance itself does not know this: a point can be true and
// important for the company and still have been no help in choosing stocks. Two sources: published studies and the app's own look backs (stock finder and
// valuation models, assets/indikatoren). A level is only as high as the weaker of the two; published effects also shrank by more than half after publication
// (McLean and Pontiff 2016, Journal of Finance 71(1)).
object SignalEvidence {

    // SUPPORTED: several studies, nothing against it. WEAK: studied, but faded, short-lived or not confirmed by the own look back. NONE: studies or the own look
    // back found no advantage. UNTESTED: the app knows no check of this point, for instance headlines recognized by keywords.
    enum class Level { SUPPORTED, WEAK, NONE, UNTESTED }

    fun of(p: BullBear.Punkt): Level = p.kennzahl?.let(::of) ?: Level.UNTESTED

    fun of(k: BullBear.Kennzahl): Level = when (k) {
        // Purchases: Lakonishok and Lee 2001, Jeng, Metrick and Zeckhauser 2003
        BullBear.Kennzahl.INSIDER_KAUFEN,
        // Boehmer, Jones and Zhang 2008
        BullBear.Kennzahl.LEERVERKAUF_HOCH,
        // Pontiff and Woodgate 2008
        BullBear.Kennzahl.VERWAESSERUNG,
        // Campbell, Hilscher and Szilagyi 2008: distressed companies returned less, not more
        BullBear.Kennzahl.BILANZ_GEFAEHRDET,
        // Beneish, Lee and Nichols 2013
        BullBear.Kennzahl.BILANZ_AUFFAELLIG -> Level.SUPPORTED

        // Earnings surprises: Bernard and Thomas 1989, mostly gone since (Martineau 2022)
        BullBear.Kennzahl.UEBERTROFFEN, BullBear.Kennzahl.VERFEHLT,
        // Womack 1996: works for weeks
        BullBear.Kennzahl.STUFEN_HOCH, BullBear.Kennzahl.STUFEN_AB,
        // Piotroski 2000; quality in general Novy-Marx 2013. Own look back of the stock finder: right direction, not proven
        BullBear.Kennzahl.PIOTROSKI_SCHWACH, BullBear.Kennzahl.RENDITE_HOCH, BullBear.Kennzahl.CASHFLOW_POSITIV, BullBear.Kennzahl.CASHFLOW_NEGATIV,
        // George and Hwang 2004. Own look back: right direction, not proven
        BullBear.Kennzahl.NAHE_HOCH, BullBear.Kennzahl.WEIT_UNTER_HOCH, BullBear.Kennzahl.TREND_ABWAERTS,
        // Ang, Hodrick, Xing and Zhang 2006
        BullBear.Kennzahl.SCHWANKUNG_EIGEN -> Level.WEAK

        // Own look backs of the stock finder and the valuation models
        BullBear.Kennzahl.BEWERTUNG_NIEDRIG, BullBear.Kennzahl.BEWERTUNG_HOCH, BullBear.Kennzahl.BEWERTUNG_ROT,
        BullBear.Kennzahl.ANALYSTEN_POSITIV, BullBear.Kennzahl.ANALYSTEN_SKEPTISCH, BullBear.Kennzahl.ANALYSTEN_VERHALTEN,
        // Lakonishok and Lee 2001: sales of insiders say nothing
        BullBear.Kennzahl.INSIDER_VERKAUFEN,
        // Belmont, Sacerdote, Sehgal and Van Hoek 2022
        BullBear.Kennzahl.KONGRESS_KAUFT, BullBear.Kennzahl.KONGRESS_VERKAUFT,
        // Lakonishok, Shleifer and Vishny 1994: past growth was no advantage for the buyer
        BullBear.Kennzahl.WACHSTUM, BullBear.Kennzahl.GEWINNWACHSTUM -> Level.NONE

        else -> Level.UNTESTED
    }
}
