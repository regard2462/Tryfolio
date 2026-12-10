package app.tryfolio.ui

import app.tryfolio.AppState
import app.tryfolio.engine.ChartEreignisse.Art
import app.tryfolio.engine.ChartEreignisse.Ereignis
import app.tryfolio.engine.ChartEreignisseZusatz
import app.tryfolio.engine.MarketHours
import app.tryfolio.i18n.ChartEreignisTexte

import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.AchtK
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Rss
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Symbols
import app.tryfolio.market.TruthArchiv
import app.tryfolio.market.TruthNews
import app.tryfolio.market.Wichtig
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// [0.88, Nr. 13] Die weiteren Marker im Chart: wichtige Schlagzeilen, Beitraege des Praesidenten, die die Firma nennen, und Termine
// (Quartalszahlen, Ex-Dividendentag, Dividendenzahlung, Hauptversammlung). Jeder Teil hat seine eigene Zeitgrenze und faellt
// still weg, wenn er scheitert; die Auswahl selbst steht in engine/ChartEreignisseZusatz.kt. Gerufen wird nur vom Chart
// (rememberChartEreignisse), nie vom Sprung-Erklaerer der Seite.

private const val NEWS_FRIST_MS = 10_000L
private const val TRUMP_FRIST_MS = 14_000L
private const val HV_FRIST_MS = 10_000L
private const val TRUMP_SEITEN = 4

// Schlagzeilen zaehlen als Marker ab dieser Zahl Punkte unter der Schwelle fuer wichtige Meldungen: Gewoehnliche Meldungen zu einer Aktie erreichen
// die Schwelle selten, ohne Marker bliebe die Spur leer. Je Tag steht hoechstens eine.
private const val NEWS_ABSTAND_SCHWELLE = 2

private fun tagMsZ(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(MarketHours.zone).toLocalDate().toEpochDay()

internal suspend fun zusatzEreignisse(
    state: AppState, symbol: String, usWert: Boolean, profile: MarketApi.Profile?, cik: String?, kennung: String?,
): List<Ereignis> {
    val aus = ArrayList<Ereignis>()
    aus += runCatching { schlagzeilenMarker(state, symbol) }.getOrDefault(emptyList())
    aus += runCatching { trumpMarker(state, symbol) }.getOrDefault(emptyList())
    aus += runCatching { terminMarker(profile) }.getOrDefault(emptyList())
    if (usWert && cik != null && kennung != null) aus += runCatching { hauptversammlungen(cik, kennung) }.getOrDefault(emptyList())
    return aus
}

// Schlagzeilen der Seite (dieselben wie die Nachrichten, im Speicher der App) ab der Schwelle fuer wichtige Meldungen
private suspend fun schlagzeilenMarker(state: AppState, symbol: String): List<Ereignis> {
    val news = withTimeoutOrNull(NEWS_FRIST_MS) { state.newsFor(symbol, state.newsName(symbol)) }.orEmpty()
    // Der Name der Firma zaehlt wie ein Wert im Depot: eine Meldung, die sie nennt, kommt auf die Punkte der Meldungen zu eigenen Werten
    val eigene = Wichtig.depotBegriffe(listOf(state.newsName(symbol, symbol)), listOf(symbol))
    val meldungen = news.filter { it.published > 0L }.map { n ->
        val punkte = Wichtig.bewerten(Rss.Eintrag(titel = n.title, link = n.link, zeit = n.published, zusammenfassung = n.summary, quelle = n.source), eigene).punkte
        ChartEreignisseZusatz.Meldung(nyTagVon(n.published), nyStundeVon(n.published), n.title, n.source, n.link.takeIf { it.isNotBlank() }, punkte)
    }
    return ChartEreignisseZusatz.nachrichten(meldungen, Wichtig.SCHWELLE - NEWS_ABSTAND_SCHWELLE, ChartEreignisTexte.t("news"))
}

// Beitraege des Praesidenten aus dem Archiv (die neuesten Seiten, die TruthScreen auch laedt), die die Firma nennen
private suspend fun trumpMarker(state: AppState, symbol: String): List<Ereignis> {
    val beitraege = truthBeitraege(state)
    if (beitraege.isEmpty()) return emptyList()
    val name = Symbols.find(symbol)?.name
    val kuerzel = ChartEreignisseZusatz.kuerzelFuerBeitraege(symbol)
    val firmen = TruthNews.firmen()
    return ChartEreignisseZusatz.trump(
        beitraege.map { ChartEreignisseZusatz.Beitrag(nyTagVon(it.zeit), nyStundeVon(it.zeit), it.text, it.link) },
        ChartEreignisTexte.t("trump"), ChartEreignisTexte.t("quelleTruth"),
        nennt = { text -> ChartEreignisseZusatz.nenntFirma(text, name, kuerzel, firmen) },
    )
}

// Die neuesten Beitraege des Archivs (bis zu TRUMP_SEITEN Seiten zu 100, mit Pause), ohne geloeschte. Leer ohne Antwort. Gleiche Quelle
// wie TruthScreen; die Seiten liegen fuenf Minuten im Speicher des CopyRepository.
internal suspend fun truthBeitraege(state: AppState): List<TruthArchiv.Beitrag> {
    val repo = state.copy ?: return emptyList()
    return withTimeoutOrNull(TRUMP_FRIST_MS) {
        var alle = repo.truth() ?: return@withTimeoutOrNull emptyList()
        for (i in 1 until TRUMP_SEITEN) {
            val tag = Math.floorDiv(alle.minOf { it.zeit }, 86_400_000L)
            delay(400)
            val mehr = repo.truth(LocalDate.ofEpochDay(tag).toString()) ?: break
            val neu = TruthArchiv.zusammen(alle, mehr)
            if (neu.size == alle.size) break
            alle = neu
        }
        alle
    }.orEmpty().filter { !it.geloescht }
}

// Termine aus dem Profil: naechste Quartalszahlen, naechster Ex-Dividendentag (Yahoo liefert nur kuenftige) und der Tag der Zahlung
private fun terminMarker(profile: MarketApi.Profile?): List<Ereignis> {
    profile ?: return emptyList()
    val jetzt = System.currentTimeMillis()
    val aus = ArrayList<Ereignis>()
    if (profile.earningsDate > jetzt) {
        val schaetzung = profile.quartal?.geschaetzt == true
        aus += Ereignis(tagMsZ(profile.earningsDate), Art.TERMIN, ChartEreignisTexte.t(if (schaetzung) "terminZahlenSchaetzung" else "terminZahlen"), "", "Yahoo Finance")
    }
    if (profile.exDividendDate > jetzt) aus += Ereignis(tagMsZ(profile.exDividendDate), Art.TERMIN, ChartEreignisTexte.t("terminEx"), "", "Yahoo Finance")
    if (profile.dividendDate > 0L) aus += Ereignis(tagMsZ(profile.dividendDate), Art.TERMIN, ChartEreignisTexte.t("terminZahlung"), "", "Yahoo Finance")
    return aus
}

// Hauptversammlungen: 8-K mit Item 5.07 (Ergebnis der Abstimmungen), der Eingangstag der Meldung. Die Liste der SEC wird zwoelf Stunden
// gemerkt; bei Ablehnung der SEC (403, 429) gibt es keinen Abruf.
private val hvStand = ConcurrentHashMap<String, Pair<Long, List<AchtK.Meldung>>>()
private val hvApi by lazy { MarketApi() }

private suspend fun hauptversammlungen(cik: String, kennung: String): List<Ereignis> {
    val schluessel = cik.trimStart('0')
    val jetzt = System.currentTimeMillis()
    val liste = hvStand[schluessel]?.takeIf { jetzt - it.first < 12 * 3_600_000L }?.second ?: run {
        if (AbrufAblage.gesperrt("q:sec")) return emptyList()
        val a = withTimeoutOrNull(HV_FRIST_MS) { runCatching { hvApi.anfrage(AchtK.submissionsAdresse(schluessel), mapOf("User-Agent" to kennung, "Accept" to "*/*"), max = 3_000_000) }.getOrNull() }
        val l = if (a != null && a.ok) AchtK.meldungen(a.text.orEmpty()) else return emptyList()
        hvStand[schluessel] = jetzt to l
        l
    }
    return liste.filter { it.form == "8-K" && "5.07" in it.items }.mapNotNull { m ->
        val t = runCatching { LocalDate.parse(m.eingang.take(10)).toEpochDay() }.getOrNull() ?: return@mapNotNull null
        Ereignis(t, Art.TERMIN, ChartEreignisTexte.t("terminHv"), "", "SEC", if (m.datei.isBlank()) null else SecInsider.archivAdresse(schluessel, m.accession, m.datei))
    }
}
