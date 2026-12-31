package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.PriceAlert
import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig

// Bell per security (0.77): which notification types exist for a security, which of them are on and the
// summary for the list of bells. Each type is a PriceAlert with art; price marks and daily movement
// remain what they were.
object Wertglocke {
    enum class Gruppe { KURS, NACHRICHTEN, INSIDER, SIGNALE, TERMINE, WARNZEICHEN }

    const val MARKE = "MARKE"
    const val BEWEGUNG = "MOVE"

    // Default of the daily movement when switching it on, choice of thresholds.
    const val BEWEGUNG_STANDARD = 5.0
    val BEWEGUNG_STUFEN = listOf(2.0, 3.0, 5.0, 10.0)

    class Eintrag(val gruppe: Gruppe, val arten: List<String>)

    // Type of an alert in the sense of the bell.
    fun kindOf(a: PriceAlert): String = when {
        a.art.isNotEmpty() -> a.art
        a.tagesProzent > 0 -> BEWEGUNG
        else -> MARKE
    }

    // Types possible for the security, in display order; empty groups are missing.
    // dividende: whether the security pays a dividend (null = unknown, then without ex-date). us: US stock.
    fun isRulePossible(typ: AssetType, us: Boolean, dividende: Boolean?): List<Eintrag> {
        val aktie = typ == AssetType.STOCK
        val handelbar = typ == AssetType.STOCK || typ == AssetType.ETF || typ == AssetType.CRYPTO
        val kurs = buildList {
            add(MARKE)
            add(BEWEGUNG)
            if (handelbar || typ == AssetType.INDEX) add(Alarmarten.SIGMA)
            add(Alarmarten.SCHNITT)
            if (handelbar) add(Alarmarten.VOLUMEN)
            if (handelbar || typ == AssetType.INDEX) add(Alarmarten.WOCHEN52)
        }
        val liste = ArrayList<Eintrag>()
        liste += Eintrag(Gruppe.KURS, kurs)
        if (handelbar) liste += Eintrag(Gruppe.NACHRICHTEN, listOf(Alarmarten.NEWS))
        if (aktie && us) liste += Eintrag(Gruppe.INSIDER, listOf(Alarmarten.INSIDER, Alarmarten.INSIDER_VK))
        if (aktie) liste += Eintrag(Gruppe.SIGNALE, listOf(Alarmarten.ANALYST))
        if (aktie) liste += Eintrag(Gruppe.TERMINE, listOf(Alarmarten.QUARTAL) + if (dividende == true) listOf(Alarmarten.EXDIV) else emptyList())
        if (aktie && us) liste += Eintrag(Gruppe.WARNZEICHEN, listOf(Alarmarten.ACHTK))
        return liste
    }

    // Possible types supplemented with types the user has already set (an existing alert stays visible and
    // can be switched off, even if the type no longer seems possible in the meantime).
    fun isShown(moeglich: List<Eintrag>, vorhanden: Set<String>): List<Eintrag> {
        val bekannt = moeglich.flatMap { it.arten }.toSet()
        val fehlend = (Alarmarten.ALLE + BEWEGUNG).filter { it in vorhanden && it !in bekannt } + ruleKinds(vorhanden)
        if (fehlend.isEmpty()) return moeglich
        val gruppen = (moeglich.map { it.gruppe } + fehlend.map { moodGroupOf(it) }).distinct().sortedBy { it.ordinal }
        return gruppen.map { g ->
            Eintrag(g, moeglich.firstOrNull { it.gruppe == g }?.arten.orEmpty() + fehlend.filter { moodGroupOf(it) == g })
        }
    }

    // Bells on rules of the strategy test (RegelGlocke) are created there and appear here only if they are set.
    // In addition the keyword alerts of the full-text waker (group Warnzeichen).
    fun ruleKinds(vorhanden: Collection<String>): List<String> =
        vorhanden.filter { RegelGlocke.isKindAlert(it) || app.tryfolio.market.Volltextwecker.isKindAlert(it) }.distinct().sorted()

    fun moodGroupOf(art: String): Gruppe = if (RegelGlocke.isKindAlert(art)) Gruppe.SIGNALE else when (art) {
        MARKE, BEWEGUNG, Alarmarten.SIGMA, Alarmarten.SCHNITT, Alarmarten.VOLUMEN, Alarmarten.WOCHEN52 -> Gruppe.KURS
        Alarmarten.NEWS -> Gruppe.NACHRICHTEN
        Alarmarten.INSIDER, Alarmarten.INSIDER_VK -> Gruppe.INSIDER
        Alarmarten.ANALYST -> Gruppe.SIGNALE
        Alarmarten.QUARTAL, Alarmarten.EXDIV -> Gruppe.TERMINE
        else -> Gruppe.WARNZEICHEN
    }

    // Types affected by the "Alle" switch: all possible ones except the price marks.
    // Keyword alerts of the full-text waker are left out: the switch neither sets nor deletes them.
    fun kindsForAll(moeglich: List<Eintrag>): List<String> = moeglich.flatMap { it.arten }.filter { it != MARKE && !app.tryfolio.market.Volltextwecker.isKindAlert(it) }

    // Whether "Alle" is on: each of these types is set.
    fun areAllOn(moeglich: List<Eintrag>, vorhanden: Set<String>): Boolean {
        val arten = kindsForAll(moeglich)
        return arten.isNotEmpty() && arten.all { it in vorhanden }
    }

    // Alerts of a security after flipping switches. an: switch types on (missing ones are added, existing ones
    // stay with their marker), otherwise delete all alerts of these types; price marks only with MARKE in arten.
    // neu supplies the alert for a missing type (the caller assigns ID and time).
    fun toggleBellAlerts(alarme: List<PriceAlert>, symbol: String, arten: Collection<String>, an: Boolean, neu: (String) -> PriceAlert): List<PriceAlert> {
        if (!an) return alarme.filterNot { it.symbol == symbol && kindOf(it) in arten }
        val da = alarme.filter { it.symbol == symbol }.map { kindOf(it) }.toSet()
        return alarme + arten.filter { it != MARKE && it !in da }.map(neu)
    }

    // Set a movement alert to a threshold: an existing one keeps ID and notification day, further ones are removed.
    fun setMoveAlert(alarme: List<PriceAlert>, symbol: String, prozent: Double, neu: () -> PriceAlert): List<PriceAlert> {
        val vorhanden = alarme.firstOrNull { it.symbol == symbol && kindOf(it) == BEWEGUNG }
        val rest = alarme.filterNot { it.symbol == symbol && kindOf(it) == BEWEGUNG }
        return rest + (vorhanden?.copy(tagesProzent = prozent) ?: neu().copy(tagesProzent = prozent))
    }

    // Important headlines on a security: classified as important by the news page, naming the security, at most
    // twelve hours old (like the notifications for headlines). The alert decides which ones have already been notified.
    fun newsHits(eintraege: List<Rss.Eintrag>, wichtige: Set<String>, begriffe: List<String>, jetzt: Long): List<Alarmarten.NewsTreffer> {
        if (begriffe.isEmpty()) return emptyList()
        return eintraege.filter {
            it.id in wichtige && it.zeit > jetzt - 12 * 3_600_000L && it.zeit <= jetzt + 5 * 60_000L &&
                begriffe.any { b -> Wichtig.isWordMatch(it.titel, b) }
        }.map { Alarmarten.NewsTreffer(it.zeit, it.titel) }
    }

    // Headlines for the news channel without those that a „wichtige Meldungen“ bell reports in the same round (same
    // title or the same story in different wording): a news item thus triggers only one notification.
    fun withoutBellNews(melden: List<Rss.Eintrag>, glockenTitel: Collection<String>): List<Rss.Eintrag> =
        if (glockenTitel.isEmpty()) melden
        else melden.filterNot { e -> glockenTitel.any { it == e.titel || Wichtig.isSameStory(it, e.titel) } }

    // Line for the list of bells: active types in fixed order, separated by middle dots.
    fun summaryOf(
        alarme: List<PriceAlert>, artName: (String) -> String, marken: (List<Double>) -> String, bewegung: (Double) -> String,
        weitere: ((Int) -> String)? = null, ausgeloest: ((Int) -> String)? = null,
    ): String {
        val teile = ArrayList<String>()
        val kursmarken = alarme.filter { kindOf(it) == MARKE && it.ausgeloestAm == 0L }.map { it.target }
        if (kursmarken.isNotEmpty()) teile += marken(kursmarken)
        val verbraucht = alarme.count { kindOf(it) == MARKE && it.ausgeloestAm > 0L }
        if (verbraucht > 0 && ausgeloest != null) teile += ausgeloest(verbraucht)
        alarme.firstOrNull { kindOf(it) == BEWEGUNG }?.let { teile += bewegung(it.tagesProzent) }
        val vorhanden = alarme.map { it.art }.toSet()
        for (art in Alarmarten.ALLE + ruleKinds(vorhanden)) if (art in vorhanden) teile += artName(art)
        // More than three types: the first two and the number of the others, so that the line is never cut off
        val gezeigt = if (teile.size > 3 && weitere != null) teile.take(2) + weitere(teile.size - 2) else teile
        return gezeigt.joinToString("  ")
    }

    // Securities with at least one alert, in the order of the first alert.
    fun valuesOf(alarme: List<PriceAlert>): List<Pair<String, String>> =
        alarme.filter { it.symbol.isNotBlank() }.distinctBy { it.symbol }.map { it.symbol to it.name }
}
