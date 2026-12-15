package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte vom 07.12.2026 (0.88): Kreditspreads nach Ratingklasse, Konvexitaet und G-Spread im Anleihenblatt, Zinskurven von
// Schweden und Brasilien, DVOL im Krypto-Hintergrund. Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Ideen0712Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Fruehwarnung: Aufschlag je Ratingklasse im aufgeklappten Hochzins-Spread
        "kr.aaa" to "Anleihen AAA",
        "kr.bbb" to "Anleihen BBB",
        "kr.hy" to "Hochzins gesamt",
        "kr.ccc" to "Anleihen CCC",
        "kr.info.aaa" to "Zinsaufschlag, den US-Unternehmen bester Bonität (AAA) gegenüber Staatsanleihen zahlen. Er schwankt wenig und steigt erst in echten Krisen deutlich. Die Reihe zeigt den optionsbereinigten Aufschlag des ICE-BofA-Index.",
        "kr.info.bbb" to "Zinsaufschlag für Unternehmen der untersten Anlagestufe (BBB, Investment Grade). Steigt er, zweifeln Geldgeber auch an soliden Firmen. Fällt eine Anleihe unter BBB, zählt sie zum Hochzins.",
        "kr.info.hy" to "Zinsaufschlag für Unternehmen mit Rating BB und tiefer. Das ist der Wert, nach dem die Ampel des Hochzins-Spreads steht.",
        "kr.info.ccc" to "Zinsaufschlag für Unternehmen mit Rating CCC und tiefer, kurz vor dem Zahlungsausfall. Er reagiert am stärksten und zeigt zuerst, wenn Geldgeber Risiko meiden.",
        // Anleihenblatt: Antippen der Kennzahl
        "an.konvex" to "Konvexität",
        "an.konvexEinheit" to "{0} Jahre²",
        "an.konvexInfo" to "Zeigt, wie sich die Duration ändert, wenn die Rendite sich ändert. Je höher der Wert, desto besser ist der Kurs gestellt: Fällt die Rendite, steigt der Kurs stärker, steigt sie, fällt er weniger, als die Duration allein erwarten lässt.\n\nNäherung: Kursänderung in Prozent gleich minus Duration mal Renditeänderung plus die Hälfte der Konvexität mal Renditeänderung im Quadrat. Die Renditeänderung steht als Dezimalzahl (1 Prozentpunkt gleich 0,01).",
        "an.gspread" to "G-Spread",
        "an.gspreadWert" to "{0} Bp.",
        "an.gspreadHint" to "gegen {0}",
        "an.gspreadInfo" to "Rendite der Anleihe minus Rendite einer Staatsanleihe mit gleicher Restlaufzeit. Die Staatsrendite rechnet die App linear zwischen den Punkten der Zinskurve. Ein Basispunkt (Bp.) sind 0,01 Prozentpunkte.\n\nJe höher der G-Spread, desto mehr Zins verlangt der Markt für das Risiko dieser Anleihe. Die Kurve steht in der Währung der Anleihe, ohne passende Kurve fehlt die Zeile.",
        "an.kurve.US" to "US-Staatsanleihen",
        "an.kurve.DE" to "Bundesanleihen",
        "an.kurve.GB" to "Gilts",
        "an.kurve.CH" to "Schweizer Staatsanleihen",
        "an.kurve.CA" to "kanadische Staatsanleihen",
        "an.kurve.JP" to "japanische Staatsanleihen",
        "an.kurve.NO" to "norwegische Staatsanleihen",
        // Marktkurven: Schweden und Brasilien
        "mk.schweden" to "Schweden",
        "mk.brasilien" to "Brasilien",
        "mk.brasilienHinweis" to "Kaufsätze der Prefixado-Titel des Tesouro Direto, zwischen den Fälligkeiten linear auf volle Jahre gerechnet.",
        "mk.quelleRiksbank" to "Sveriges Riksbank",
        "mk.quelleTesouro" to "Tesouro Nacional",
        // Krypto: DVOL
        "dv.label" to "Erwartete Schwankung (DVOL)",
        "dv.wert" to "{0} p. a.",
        "dv.hint" to "Realisiert, 30 Tage: {0}",
        "dv.info" to "Der DVOL ist der Volatilitätsindex der Börse Deribit für {0}. Er zeigt die Schwankung der nächsten 30 Tage, die Optionspreise erwarten, aufs Jahr gerechnet.\n\nDie realisierte Schwankung rechnet die App aus den Tagesschlusskursen der letzten 30 Tage, ebenfalls aufs Jahr. Liegt der DVOL darüber, bezahlen Optionskäufer mehr Schwankung, als der Kurs zuletzt gezeigt hat. Die Daten ruft das Gerät bei Deribit ab und speichert sie nicht.",
        "dv.quelle" to "Deribit",
    )

    private val EN = mapOf(
        "kr.aaa" to "AAA bonds",
        "kr.bbb" to "BBB bonds",
        "kr.hy" to "High yield overall",
        "kr.ccc" to "CCC bonds",
        "kr.info.aaa" to "Extra yield that US companies with the best credit (AAA) pay over Treasuries. It moves little and rises clearly only in real crises. The series is the option-adjusted spread of the ICE BofA index.",
        "kr.info.bbb" to "Extra yield for companies on the lowest investment grade rung (BBB). When it rises, lenders doubt even solid firms. A bond that falls below BBB counts as high yield.",
        "kr.info.hy" to "Extra yield for companies rated BB and lower. This is the value the high-yield spread light is based on.",
        "kr.info.ccc" to "Extra yield for companies rated CCC and lower, close to default. It reacts the most and shows first when lenders avoid risk.",
        "an.konvex" to "Convexity",
        "an.konvexEinheit" to "{0} years²",
        "an.konvexInfo" to "Shows how the duration changes when the yield changes. The higher the value, the better off the price is: when the yield falls, the price rises more, and when it rises, the price falls less than duration alone suggests.\n\nApproximation: price change in percent equals minus duration times yield change plus half the convexity times the yield change squared. The yield change is a decimal number (1 percentage point equals 0.01).",
        "an.gspread" to "G-spread",
        "an.gspreadWert" to "{0} bp",
        "an.gspreadHint" to "vs {0}",
        "an.gspreadInfo" to "Yield of the bond minus the yield of a government bond with the same remaining maturity. The app interpolates the government yield linearly between the points of the yield curve. One basis point (bp) is 0.01 percentage points.\n\nThe higher the G-spread, the more yield the market demands for the risk of this bond. The curve is in the currency of the bond, without a matching curve the row is left out.",
        "an.kurve.US" to "US Treasuries",
        "an.kurve.DE" to "German Bunds",
        "an.kurve.GB" to "UK gilts",
        "an.kurve.CH" to "Swiss government bonds",
        "an.kurve.CA" to "Canadian government bonds",
        "an.kurve.JP" to "Japanese government bonds",
        "an.kurve.NO" to "Norwegian government bonds",
        "mk.schweden" to "Sweden",
        "mk.brasilien" to "Brazil",
        "mk.brasilienHinweis" to "Buy rates of the Tesouro Direto Prefixado bonds, interpolated linearly to whole years between maturities.",
        "mk.quelleRiksbank" to "Sveriges Riksbank",
        "mk.quelleTesouro" to "Tesouro Nacional",
        "dv.label" to "Expected volatility (DVOL)",
        "dv.wert" to "{0} p.a.",
        "dv.hint" to "Realized, 30 days: {0}",
        "dv.info" to "DVOL is the volatility index of the Deribit exchange for {0}. It shows the volatility of the next 30 days that option prices expect, annualized.\n\nThe app calculates realized volatility from the daily closing prices of the last 30 days, also annualized. When DVOL is above it, option buyers pay for more volatility than the price showed recently. The device fetches the data from Deribit and does not store it.",
        "dv.quelle" to "Deribit",
    )
}
