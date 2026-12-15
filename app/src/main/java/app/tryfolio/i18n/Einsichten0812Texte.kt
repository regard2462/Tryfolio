package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte vom 08.12.2026 (0.88): Einsichten als Saetze auf der Wertpapierseite (engine/Einsichten.kt). Schluessel "<art>.<fall>" fuer den
// Satz, "<art>.rechnung" und "<art>.titel" fuer das Blatt beim Antippen. Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Einsichten0812Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "kopf" to "Einsichten",
        // Lage im 52-Wochen-Bereich
        "lage.titel" to "Lage im 52-Wochen-Bereich",
        "lage.amHoch" to "Der Kurs steht auf dem 52-Wochen-Hoch.",
        "lage.hoch" to "Der Kurs liegt {0} unter dem 52-Wochen-Hoch.",
        "lage.amTief" to "Der Kurs steht auf dem 52-Wochen-Tief.",
        "lage.tief" to "Der Kurs liegt {0} über dem 52-Wochen-Tief.",
        "lage.mitteO" to "Der Kurs liegt {0} unter dem 52-Wochen-Hoch, im oberen Drittel der Spanne.",
        "lage.mitteM" to "Der Kurs liegt {0} unter dem 52-Wochen-Hoch, im mittleren Drittel der Spanne.",
        "lage.mitteU" to "Der Kurs liegt {0} unter dem 52-Wochen-Hoch, im unteren Drittel der Spanne.",
        "lage.rechnung" to "Kurs {0}, 52-Wochen-Hoch {1}, 52-Wochen-Tief {2}.\n\nAbstand zum Hoch: Kurs geteilt durch Hoch minus 1 ergibt {3}.\nAbstand zum Tief: Kurs geteilt durch Tief minus 1 ergibt {4}.\nLage in der Spanne: (Kurs minus Tief) geteilt durch (Hoch minus Tief) ergibt {5}.\n\nBis 2 % unter dem Hoch gilt der Kurs als nahe am Hoch, bis 5 % über dem Tief als nahe am Tief. Dazwischen zählt die Lage in der Spanne: ab 67 % oberes Drittel, bis 33 % unteres Drittel.",
        // KGV gegen den eigenen Median
        "kgv.titel" to "KGV gegen den eigenen Median",
        "kgv.ueber" to "Das KGV von {0} liegt {1} über dem eigenen Median von {2} seit {3}.",
        "kgv.unter" to "Das KGV von {0} liegt {1} unter dem eigenen Median von {2} seit {3}.",
        "kgv.gleich" to "Das KGV von {0} liegt nahe am eigenen Median von {2} seit {3}.",
        "kgv.rechnung" to "KGV heute {0}. Median der Stichtage seit {3}: {2} aus {4} Stichtagen.\n\nAbstand: KGV heute geteilt durch Median minus 1 ergibt {1}.\n\nAb 10 % Abstand gilt das KGV als über oder unter dem eigenen Median, darunter als nahe daran. Das Verhältnis zum eigenen Schnitt sagt nichts darüber, ob der Schnitt angemessen war.",
        // Operativer Hebel
        "hebel.titel" to "Operativer Hebel",
        "hebel.hoch" to "Der Umsatz stieg um {0}, der operative Gewinn um {1}. Der operative Hebel liegt bei {2}.",
        "hebel.gleich" to "Der Umsatz stieg um {0}, der operative Gewinn um {1}, also im Gleichschritt.",
        "hebel.schwachPlus" to "Der Umsatz stieg um {0}, der operative Gewinn nur um {1}.",
        "hebel.schwachMinus" to "Der Umsatz stieg um {0}, der operative Gewinn sank um {1}.",
        "hebel.abwaerts" to "Der Umsatz sank um {0}, der operative Gewinn um {1}. Der Hebel verstärkt den Rückgang ({2}).",
        "hebel.abwaertsMild" to "Der Umsatz sank um {0}, der operative Gewinn um {1}.",
        "hebel.abwaertsPlus" to "Der Umsatz sank um {0}, der operative Gewinn stieg um {1}.",
        "hebel.rechnung" to "Geschäftsjahr {0} gegen {1}.\nUmsatz {2} gegen {3}, operativer Gewinn {4} gegen {5}.\n\nWachstum: neuer Wert geteilt durch alten Wert minus 1. Umsatz {6}, operativer Gewinn {7}.\nOperativer Hebel: Gewinnwachstum geteilt durch Umsatzwachstum ergibt {8}.\n\nIst der Hebel größer als 1, wächst der Gewinn schneller als der Umsatz, weil ein Teil der Kosten fest bleibt. Bei sinkendem Umsatz wirkt dasselbe nach unten. Unter 2 % Umsatzänderung sagt der Quotient nichts, dann steht kein Satz da.",
        // Bilanz der Gewinnueberraschungen
        "bilanz.titel" to "Gewinn gegen Erwartung",
        "bilanz.alle" to "Der Gewinn je Aktie übertraf in den letzten {0} Quartalen jedes Mal die Erwartung.",
        "bilanz.keine" to "Der Gewinn je Aktie verfehlte in den letzten {0} Quartalen jedes Mal die Erwartung.",
        "bilanz.rahmen" to "Der Gewinn je Aktie lag in den letzten {0} Quartalen jedes Mal im Rahmen der Erwartung.",
        "bilanz.gemischt" to "In den letzten {0} Quartalen übertraf der Gewinn je Aktie die Erwartung {1} Mal und verfehlte sie {2} Mal.",
        "bilanz.rechnung" to "Je Quartal: gemeldeter Gewinn je Aktie gegen die Erwartung der Analysten. Abweichung: (gemeldet minus erwartet) geteilt durch den Betrag der Erwartung.\n\nMehr als {0} über der Erwartung zählt als übertroffen, mehr als {0} darunter als verfehlt, dazwischen als im Rahmen.\n\nGewertet werden die letzten {1} Quartale mit Erwartung: {2} übertroffen, {3} verfehlt, {4} im Rahmen.",
        // Groesstes Segment
        "segment.titel" to "Umsatz nach Segment",
        "segment.vorn" to "Das größte Segment, {0}, macht {1} des Umsatzes aus.",
        "segment.stark" to "Das größte Segment, {0}, macht {1} des Umsatzes aus. Der Umsatz konzentriert sich auf dieses Geschäft.",
        "segment.rechnung" to "Anteil laut Jahresbericht {0}: Umsatz des Segments geteilt durch den Konzernumsatz.\n\nDahinter folgt {1} mit {2}.\n\nAb {3} Anteil gilt der Umsatz als auf ein Segment konzentriert.",
    )

    private val EN = mapOf(
        "kopf" to "Insights",
        "lage.titel" to "Position in the 52-week range",
        "lage.amHoch" to "The price is at its 52-week high.",
        "lage.hoch" to "The price is {0} below its 52-week high.",
        "lage.amTief" to "The price is at its 52-week low.",
        "lage.tief" to "The price is {0} above its 52-week low.",
        "lage.mitteO" to "The price is {0} below its 52-week high, in the upper third of the range.",
        "lage.mitteM" to "The price is {0} below its 52-week high, in the middle third of the range.",
        "lage.mitteU" to "The price is {0} below its 52-week high, in the lower third of the range.",
        "lage.rechnung" to "Price {0}, 52-week high {1}, 52-week low {2}.\n\nDistance to the high: price divided by high minus 1 gives {3}.\nDistance to the low: price divided by low minus 1 gives {4}.\nPosition in the range: (price minus low) divided by (high minus low) gives {5}.\n\nWithin 2% of the high the price counts as near the high, within 5% of the low as near the low. In between the position in the range decides: from 67% upper third, up to 33% lower third.",
        "kgv.titel" to "P/E against its own median",
        "kgv.ueber" to "The P/E of {0} is {1} above its own median of {2} since {3}.",
        "kgv.unter" to "The P/E of {0} is {1} below its own median of {2} since {3}.",
        "kgv.gleich" to "The P/E of {0} is close to its own median of {2} since {3}.",
        "kgv.rechnung" to "P/E today {0}. Median of the reporting dates since {3}: {2} from {4} dates.\n\nDistance: P/E today divided by the median minus 1 gives {1}.\n\nFrom 10% apart the P/E counts as above or below its own median, closer than that as near it. Being close to its own average does not say whether that average was reasonable.",
        "hebel.titel" to "Operating leverage",
        "hebel.hoch" to "Revenue rose {0}, operating profit rose {1}. Operating leverage is {2}.",
        "hebel.gleich" to "Revenue rose {0}, operating profit rose {1}, in step.",
        "hebel.schwachPlus" to "Revenue rose {0}, operating profit rose only {1}.",
        "hebel.schwachMinus" to "Revenue rose {0}, operating profit fell {1}.",
        "hebel.abwaerts" to "Revenue fell {0}, operating profit fell {1}. Leverage amplifies the decline ({2}).",
        "hebel.abwaertsMild" to "Revenue fell {0}, operating profit fell {1}.",
        "hebel.abwaertsPlus" to "Revenue fell {0}, operating profit rose {1}.",
        "hebel.rechnung" to "Fiscal year {0} against {1}.\nRevenue {2} against {3}, operating profit {4} against {5}.\n\nGrowth: new value divided by old value minus 1. Revenue {6}, operating profit {7}.\nOperating leverage: profit growth divided by revenue growth gives {8}.\n\nAbove 1 profit grows faster than revenue because part of the costs stay fixed. When revenue falls the same effect works downward. Below 2% revenue change the quotient says nothing, so no sentence appears.",
        "bilanz.titel" to "Earnings against expectations",
        "bilanz.alle" to "Earnings per share beat expectations in each of the last {0} quarters.",
        "bilanz.keine" to "Earnings per share missed expectations in each of the last {0} quarters.",
        "bilanz.rahmen" to "Earnings per share came in line with expectations in each of the last {0} quarters.",
        "bilanz.gemischt" to "In the last {0} quarters earnings per share beat expectations {1} times and missed them {2} times.",
        "bilanz.rechnung" to "Per quarter: reported earnings per share against the analysts' expectation. Deviation: (reported minus expected) divided by the absolute expectation.\n\nMore than {0} above the expectation counts as a beat, more than {0} below as a miss, in between as in line.\n\nCounted are the last {1} quarters with an expectation: {2} beats, {3} misses, {4} in line.",
        "segment.titel" to "Revenue by segment",
        "segment.vorn" to "The largest segment, {0}, makes up {1} of revenue.",
        "segment.stark" to "The largest segment, {0}, makes up {1} of revenue. Revenue is concentrated in this business.",
        "segment.rechnung" to "Share according to the annual report {0}: segment revenue divided by group revenue.\n\nNext comes {1} with {2}.\n\nFrom a share of {3} revenue counts as concentrated in one segment.",
    )
}
