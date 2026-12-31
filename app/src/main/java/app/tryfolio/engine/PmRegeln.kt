package app.tryfolio.engine

// German version of the recurring questions and answers of the prediction markets (rate decision, recession, oil price,
// Strait of Hormuz, elections), without a translation service. Only whole patterns are translated, never single words,
// so that no mixed text arises; everything else stays unchanged (null). Pure functions without network.
object PmRegeln {

    private val MONATE = mapOf(
        "january" to "Januar", "february" to "Februar", "march" to "März", "april" to "April", "may" to "Mai", "june" to "Juni",
        "july" to "Juli", "august" to "August", "september" to "September", "october" to "Oktober", "november" to "November",
        "december" to "Dezember",
    )

    // Country with the phrase "in/im/auf ..." (whom or where someone attacks)
    private val ORTE = mapOf(
        "iran" to "im Iran", "venezuela" to "in Venezuela", "cuba" to "in Kuba", "mexico" to "in Mexiko", "greenland" to "auf Grönland",
        "taiwan" to "auf Taiwan", "china" to "in China", "russia" to "in Russland", "canada" to "in Kanada", "panama" to "in Panama",
        "ukraine" to "in der Ukraine", "syria" to "in Syrien", "north korea" to "in Nordkorea", "colombia" to "in Kolumbien",
        "nigeria" to "in Nigeria", "yemen" to "im Jemen", "iraq" to "im Irak", "israel" to "in Israel", "lebanon" to "im Libanon",
    )

    private fun re(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    private fun monthOf(m: String) = MONATE[m.lowercase()]

    // 4.5 becomes 4,5; 1,000 stays 1.000 (thousands)
    private fun numberFrom(s: String): String = when {
        Regex("^\\d{1,3}(,\\d{3})+(\\.\\d+)?$").matches(s) -> s.replace(",", "X").replace(".", ",").replace("X", ".")
        else -> s.replace('.', ',')
    }

    private fun dayAndMonth(s: String): String? {
        val m = re("^([A-Za-z]+)\\s+(\\d{1,2})(?:,\\s*(\\d{4}))?$").matchEntire(s.trim()) ?: return null
        val mo = monthOf(m.groupValues[1]) ?: return null
        return m.groupValues[2].toInt().toString() + ". " + mo + (m.groupValues[3].takeIf { it.isNotEmpty() }?.let { " $it" } ?: "")
    }

    // German version or null if no pattern fits.
    fun inGerman(text: String): String? {
        val s = text.trim()
        if (s.isEmpty()) return null
        // Fed decision
        re("^Fed decision in ([A-Za-z]+)\\??$").matchEntire(s)?.let { m -> monthOf(m.groupValues[1])?.let { return "Fed-Entscheidung im $it?" } }
        re("^ECB interest rates(?::| in| after) ([A-Za-z]+)(?: (\\d{4}))?\\??$").matchEntire(s)?.let { m ->
            monthOf(m.groupValues[1])?.let { return "EZB-Zinsentscheidung im $it" + (m.groupValues[2].takeIf { j -> j.isNotEmpty() }?.let { j -> " $j" } ?: "") + "?" }
        }
        re("^(\\d+)\\+? bps (increase|hike)$").matchEntire(s)?.let { m -> return "Erhöhung um " + m.groupValues[1] + (if (s.contains("+")) "+" else "") + " Basispunkte" }
        re("^(\\d+)\\+? bps (decrease|cut|reduction)$").matchEntire(s)?.let { m -> return "Senkung um " + m.groupValues[1] + (if (s.contains("+")) "+" else "") + " Basispunkte" }
        if (re("^No change$").matches(s)) return "Keine Änderung"
        re("^How many Fed rate cuts in (\\d{4})\\??$").matchEntire(s)?.let { return "Wie viele Zinssenkungen der Fed gibt es ${it.groupValues[1]}?" }
        re("^(\\d+) \\((\\d+) bps\\)$").matchEntire(s)?.let { m ->
            val n = m.groupValues[1].toInt()
            return "$n Senkung" + (if (n == 1) "" else "en") + " (" + m.groupValues[2] + " Basispunkte)"
        }
        re("^(\\d+)\\+? cuts?$").matchEntire(s)?.let { m ->
            val n = m.groupValues[1].toInt()
            return "$n" + (if (s.contains("+")) "+" else "") + " Senkung" + (if (n == 1) "" else "en")
        }
        re("^Largest company (?:at the )?end of ([A-Za-z]+)(?:\\s+(\\d{4}))?\\??$").matchEntire(s)?.let { m ->
            monthOf(m.groupValues[1])?.let { return "Größtes Unternehmen Ende $it" + (m.groupValues[2].takeIf { j -> j.isNotEmpty() }?.let { j -> " $j" } ?: "") + "?" }
        }
        re("^US recession by end of (\\d{4})\\??$").matchEntire(s)?.let { return "US-Rezession bis Ende ${it.groupValues[1]}?" }
        // Thresholds
        re("^(Above|Over|More than)\\s+([\\d.,]+)%$").matchEntire(s)?.let { return "Über " + numberFrom(it.groupValues[2]) + " %" }
        re("^(Below|Under|Less than)\\s+([\\d.,]+)%$").matchEntire(s)?.let { return "Unter " + numberFrom(it.groupValues[2]) + " %" }
        re("^([\\d.,]+)%\\+?$").matchEntire(s)?.let { return numberFrom(it.groupValues[1]) + " %" + (if (s.endsWith("+")) " und mehr" else "") }
        re("^([↑↓])\\s*\\$([\\d.,]+)$").matchEntire(s)?.let { return it.groupValues[1] + " " + numberFrom(it.groupValues[2]) + " $" }
        re("^How high will inflation get in (\\d{4})\\??$").matchEntire(s)?.let { return "Wie hoch steigt die Inflation ${it.groupValues[1]}?" }
        re("^What will WTI crude oil(?: \\(WTI\\))? hit in ([A-Za-z]+)(?:\\s+(\\d{4}))?\\??$").matchEntire(s)?.let { m ->
            monthOf(m.groupValues[1])?.let { return "Welchen Preis erreicht WTI-Rohöl im $it" + (m.groupValues[2].takeIf { j -> j.isNotEmpty() }?.let { j -> " $j" } ?: "") + "?" }
        }
        // Strait of Hormuz
        re("^Strait of Hormuz traffic returns to normal by (.+?)\\??$").matchEntire(s)?.let { m ->
            dayAndMonth(m.groupValues[1])?.let { return "Schiffsverkehr in der Straße von Hormus normalisiert sich bis zum $it?" }
        }
        // Invasion
        re("^Will the U\\.?S\\.? invade ([A-Za-z ]+?) before (\\d{4})\\??$").matchEntire(s)?.let { m ->
            ORTE[m.groupValues[1].lowercase()]?.let { return "US-Invasion $it vor ${m.groupValues[2]}?" }
        }
        // Wahlen: "AP calls the Alaska Senate race by...?"
        re("^AP calls the ([A-Za-z ]+?) (Senate|House|Governor) race by\\.*\\??$").matchEntire(s)?.let { m ->
            val amt = when (m.groupValues[2].lowercase()) { "senate" -> "Senatswahl"; "house" -> "Repräsentantenhauswahl"; else -> "Gouverneurswahl" }
            return "AP erklärt einen Sieger der $amt in ${m.groupValues[1]} bis ...?"
        }
        // Date alone ("November 22", "December 31, 2026")
        dayAndMonth(s)?.let { return it }
        return null
    }
}
