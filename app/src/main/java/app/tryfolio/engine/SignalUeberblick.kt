package app.tryfolio.engine

// Block „Signale“ oben auf der Wertpapierseite (0.81): je Quelle eine Zeile mit ihrer Einstufung in einer gemeinsamen
// Farbskala. Gerechnet wird hier nichts neu: Jede Quelle liefert ihr vorhandenes Ergebnis, diese Datei ordnet es nur
// einer von drei Lagen zu (gruen, gelb, rot). Ein Gesamturteil gibt es nicht; gehen die Lagen auseinander, steht nur
// der Satz, dass sich die Signale widersprechen.
object SignalUeberblick {
    enum class Quelle { MODELLE, ANALYSTEN, LEVERMANN, INSIDER, WAAGE }

    // POSITIV gruen, GEMISCHT gelb (ausgewogen, mittel), NEGATIV rot
    enum class Lage { POSITIV, GEMISCHT, NEGATIV }

    class Zeile(val quelle: Quelle, val lage: Lage)

    // Mindestens zwei Quellen: eine einzelne Zeile wiederholte nur den Abschnitt, auf den sie fuehrt.
    const val MIN_ZEILEN = 2

    fun zeigen(zeilen: List<Zeile>): Boolean = zeilen.size >= MIN_ZEILEN

    // Widerspruch: mindestens eine Quelle positiv und mindestens eine negativ. Gelbe Zeilen widersprechen nichts.
    fun widerspruch(zeilen: List<Zeile>): Boolean =
        zeilen.any { it.lage == Lage.POSITIV } && zeilen.any { it.lage == Lage.NEGATIV }

    fun modelle(einordnung: Bewertungsmodelle.Einordnung?): Lage? = when (einordnung) {
        Bewertungsmodelle.Einordnung.UNTERBEWERTET -> Lage.POSITIV
        Bewertungsmodelle.Einordnung.FAIR -> Lage.GEMISCHT
        Bewertungsmodelle.Einordnung.UEBERBEWERTET -> Lage.NEGATIV
        null -> null
    }

    // Richtung der Empfehlung (1 kaufen, 0 halten, -1 verkaufen, siehe AnalystenAnzeige.richtung); ohne Zahl der
    // Einschaetzungen oder ohne Stufe keine Zeile.
    fun analysten(richtung: Int?, anzahl: Int): Lage? = when {
        anzahl <= 0 || richtung == null -> null
        richtung > 0 -> Lage.POSITIV
        richtung < 0 -> Lage.NEGATIV
        else -> Lage.GEMISCHT
    }

    fun levermann(ampel: Bewertungsblick.Ampel?): Lage? = when (ampel) {
        Bewertungsblick.Ampel.GRUEN -> Lage.POSITIV
        Bewertungsblick.Ampel.GELB -> Lage.GEMISCHT
        Bewertungsblick.Ampel.ROT -> Lage.NEGATIV
        null -> null
    }

    fun insider(stufe: InsiderTrend.Stufe): Lage = when (stufe) {
        InsiderTrend.Stufe.KLAR_KAUFEND, InsiderTrend.Stufe.EHER_KAUFEND -> Lage.POSITIV
        InsiderTrend.Stufe.GEMISCHT -> Lage.GEMISCHT
        InsiderTrend.Stufe.KLAR_VERKAUFEND, InsiderTrend.Stufe.EHER_VERKAUFEND -> Lage.NEGATIV
    }

    // Eine einzelne Person ist kein „klares“ Bild: bei nur einem Kaeufer oder Verkaeufer bleibt die Stufe im Ueberblick bei „eher“.
    fun insiderStufe(stufe: InsiderTrend.Stufe, personen: Int): InsiderTrend.Stufe =
        if (personen >= 2) stufe else when (stufe) {
            InsiderTrend.Stufe.KLAR_VERKAUFEND -> InsiderTrend.Stufe.EHER_VERKAUFEND
            InsiderTrend.Stufe.KLAR_KAUFEND -> InsiderTrend.Stufe.EHER_KAUFEND
            else -> stufe
        }

    fun waage(stufe: BullBear.Stufe): Lage = when (stufe) {
        BullBear.Stufe.KLAR_DAFUER, BullBear.Stufe.EHER_DAFUER -> Lage.POSITIV
        BullBear.Stufe.AUSGEWOGEN -> Lage.GEMISCHT
        BullBear.Stufe.EHER_DAGEGEN, BullBear.Stufe.KLAR_DAGEGEN -> Lage.NEGATIV
    }
}
