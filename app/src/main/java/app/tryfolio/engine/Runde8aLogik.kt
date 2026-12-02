package app.tryfolio.engine

// Kleine reine Rechnungen der Korrekturen aus Runde 8, Teil a (Handeln, Orders, Profil, Zugänge, Erscheinungsbild).
object Runde8aLogik {

    // Katalogtext eines Börsengangs ohne den Satzteil zum Termin, wenn der Kalender schon einen Termin kennt (874):
    // "Anthropic hat ...; laut Zeitung vom 18. September ist der Börsengang für November geplant, ..." wird zum Satz vor dem Semikolon.
    fun ohneTerminsatz(text: String): String {
        val i = text.indexOf("; ")
        if (i < 0) return text
        val rest = text.substring(i + 2).lowercase()
        val quelle = rest.startsWith("laut ") || rest.startsWith("according to") || rest.startsWith("nach ")
        val termin = listOf("geplant", "termin", "planned", "date", "erwartet", "expected").any { rest.contains(it) }
        return if (quelle && termin) text.substring(0, i).trimEnd(' ', '.', ',') + "." else text
    }

    // Zahl aus dem Text der Quelle ("0.5%", "-0.4%", "3.6%"); null ohne Zahl
    fun zahlAusText(s: String?): Double? {
        if (s.isNullOrBlank()) return null
        val t = s.filter { it.isDigit() || it == '.' || it == '-' || it == '−' }.replace('−', '-')
        return t.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    // Zwei Preiskennzahlen mit gleichem Namen, Land und gleicher Uhrzeit am selben Tag (Verbraucherpreise zur Vorperiode und zum
    // Vorjahr, 877): die kleinere Zahl gilt als Monatswert, die größere als Jahreswert. Je Eintrag "MONAT", "JAHR" oder null.
    fun periodenZusatz(namen: List<String>, laender: List<String>, minuten: List<Int?>, werte: List<Double?>): List<String?> {
        val preis = Regex("(?i)\\b(cpi|ppi|prices?|inflation|preise)\\b|verbraucherpreise|erzeugerpreise")
        val aus = arrayOfNulls<String>(namen.size)
        val gruppen = namen.indices.groupBy { Triple(namen[it], laender[it], minuten[it]) }
        for ((k, idx) in gruppen) {
            if (idx.size != 2 || !preis.containsMatchIn(k.first)) continue
            val a = werte[idx[0]]?.let { kotlin.math.abs(it) } ?: continue
            val b = werte[idx[1]]?.let { kotlin.math.abs(it) } ?: continue
            if (a == b) continue
            val kleiner = if (a < b) idx[0] else idx[1]
            val groesser = if (a < b) idx[1] else idx[0]
            aus[kleiner] = "MONAT"
            aus[groesser] = "JAHR"
        }
        return aus.toList()
    }

    // Einzahlungen eines Sparplans im Jahr (882)
    fun einzahlungenJeJahr(i: app.tryfolio.data.PlanInterval): Int = when (i) {
        app.tryfolio.data.PlanInterval.WEEKLY -> 52
        app.tryfolio.data.PlanInterval.BIWEEKLY -> 26
        app.tryfolio.data.PlanInterval.MONTHLY -> 12
        app.tryfolio.data.PlanInterval.QUARTERLY -> 4
    }

    // Eingabefeld mit Vorgabe: ganze Zahl ohne Nachkommastellen, sonst bis zu zwei Stellen mit Komma (883, 894, 914)
    fun eingabeVorgabe(v: Double): String {
        if (!v.isFinite() || v <= 0.0) return ""
        val ganz = Math.round(v * 100.0) / 100.0
        if (ganz == Math.floor(ganz)) return ganz.toLong().toString()
        return String.format(java.util.Locale.ROOT, "%.2f", ganz).trimEnd('0').trimEnd('.').replace('.', ',')
    }

    // Namen der Listen, zu denen ein Wert kam (dazu) oder von denen er ging (weg), je in der Reihenfolge der Listen (885)
    fun listenAenderung(namen: List<String>, vorher: Set<Int>, nachher: Set<Int>): Pair<List<String>, List<String>> =
        namen.indices.filter { it in nachher && it !in vorher }.map { namen[it] } to namen.indices.filter { it in vorher && it !in nachher }.map { namen[it] }

    // Meldung zur Änderung; null, wenn sich nichts geändert hat. Texte: Runde8aTexte wl.dazu und wl.weg.
    fun watchMeldung(dazu: List<String>, weg: List<String>): String? {
        val teile = ArrayList<String>()
        if (dazu.isNotEmpty()) teile += app.tryfolio.i18n.Runde8aTexte.t("wl.dazu", dazu.joinToString(", "))
        if (weg.isNotEmpty()) teile += app.tryfolio.i18n.Runde8aTexte.t("wl.weg", weg.joinToString(", "))
        return teile.takeIf { it.isNotEmpty() }?.joinToString(". ")
    }

    // Beliebte Werte für das Land: in den USA keine Xetra-Werte (886)
    fun beliebtFuerLand(symbol: String, land: String): Boolean = !(land == "US" && symbol.endsWith(".DE"))

    // "Konjunkturdaten: Konjunkturdaten schwächer als erwartet" wird "Konjunkturdaten schwächer als erwartet" (903)
    fun ohneDoppelAnfang(s: String): String {
        val i = s.indexOf(": ")
        if (i <= 0) return s
        val kopf = s.substring(0, i)
        val rest = s.substring(i + 2)
        return if (rest.startsWith(kopf)) rest else s
    }

    // Name einer Anleihe ohne internen Schlüssel für Zeilen: Kennung "BOND:..." ist keine Unterzeile (860, 893).
    fun lesbareKennung(kennung: String): String? = if (kennung.startsWith("BOND:")) null else kennung
}
