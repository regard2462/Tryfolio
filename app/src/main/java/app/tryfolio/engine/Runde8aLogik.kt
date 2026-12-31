package app.tryfolio.engine

// Small pure calculations of the corrections from round 8, part a (trading, orders, profile, access, appearance).
object Runde8aLogik {

    // Catalog text of an IPO without the clause about the date when the calendar already knows a date (874):
    // "Anthropic hat ...; laut Zeitung vom 18. September ist der Börsengang für November geplant, ..." becomes the sentence before the semicolon.
    fun withoutDateSentence(text: String): String {
        val i = text.indexOf("; ")
        if (i < 0) return text
        val rest = text.substring(i + 2).lowercase()
        val quelle = rest.startsWith("laut ") || rest.startsWith("according to") || rest.startsWith("nach ")
        val termin = listOf("geplant", "termin", "planned", "date", "erwartet", "expected").any { rest.contains(it) }
        return if (quelle && termin) text.substring(0, i).trimEnd(' ', '.', ',') + "." else text
    }

    // Number from the source's text ("0.5%", "-0.4%", "3.6%"); null without a number
    fun numberFromText(s: String?): Double? {
        if (s.isNullOrBlank()) return null
        val t = s.filter { it.isDigit() || it == '.' || it == '-' || it == '−' }.replace('−', '-')
        return t.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    // Two price metrics with the same name, country and time on the same day (consumer prices against the previous period and against the
    // previous year, 877): the smaller number counts as monthly value, the larger as annual value. Per entry "MONAT", "JAHR" or null.
    fun periodSuffixes(namen: List<String>, laender: List<String>, minuten: List<Int?>, werte: List<Double?>): List<String?> {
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

    // Deposits of a savings plan per year (882)
    fun depositsPerYear(i: app.tryfolio.data.PlanInterval): Int = when (i) {
        app.tryfolio.data.PlanInterval.WEEKLY -> 52
        app.tryfolio.data.PlanInterval.BIWEEKLY -> 26
        app.tryfolio.data.PlanInterval.MONTHLY -> 12
        app.tryfolio.data.PlanInterval.QUARTERLY -> 4
    }

    // Input field with a default: whole number without decimals, otherwise up to two places with comma (883, 894, 914)
    fun inputDefault(v: Double): String {
        if (!v.isFinite() || v <= 0.0) return ""
        val ganz = Math.round(v * 100.0) / 100.0
        if (ganz == Math.floor(ganz)) return ganz.toLong().toString()
        return String.format(java.util.Locale.ROOT, "%.2f", ganz).trimEnd('0').trimEnd('.').replace('.', ',')
    }

    // Names of the lists a security was added to (dazu) or removed from (weg), each in the order of the lists (885)
    fun listMembershipChange(namen: List<String>, vorher: Set<Int>, nachher: Set<Int>): Pair<List<String>, List<String>> =
        namen.indices.filter { it in nachher && it !in vorher }.map { namen[it] } to namen.indices.filter { it in vorher && it !in nachher }.map { namen[it] }

    // Message about the change; null if nothing has changed. Texts: Runde8aTexte wl.dazu and wl.weg.
    fun watchChangeMessage(dazu: List<String>, weg: List<String>): String? {
        val teile = ArrayList<String>()
        if (dazu.isNotEmpty()) teile += app.tryfolio.i18n.Runde8aTexte.t("wl.dazu", dazu.joinToString(", "))
        if (weg.isNotEmpty()) teile += app.tryfolio.i18n.Runde8aTexte.t("wl.weg", weg.joinToString(", "))
        return teile.takeIf { it.isNotEmpty() }?.joinToString(". ")
    }

    // Popular securities for the country: no Xetra securities in the USA (886)
    fun isPopularForCountry(symbol: String, land: String): Boolean = !(land == "US" && symbol.endsWith(".DE"))

    // "Konjunkturdaten: Konjunkturdaten schwächer als erwartet" becomes "Konjunkturdaten schwächer als erwartet" (903)
    fun withoutDoubledStart(s: String): String {
        val i = s.indexOf(": ")
        if (i <= 0) return s
        val kopf = s.substring(0, i)
        val rest = s.substring(i + 2)
        return if (rest.startsWith(kopf)) rest else s
    }

    // Name of a bond without internal key for rows: an ID "BOND:..." is not a subline (860, 893).
    fun readableIdentifier(kennung: String): String? = if (kennung.startsWith("BOND:")) null else kennung
}
