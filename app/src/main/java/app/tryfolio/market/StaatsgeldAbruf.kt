package app.tryfolio.market

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.time.LocalDate

// Fetches for a company's government money (calculation and readers in Staatsgeld): USAspending, TED, Contracts Finder, plus the
// bundled EU budget. Each source runs on its own; if one fails, the others still count. Without the response of an
// online source null (the page tries again later), otherwise a result, even without items.
object StaatsgeldAbruf {

    // unvollstaendig: true if at least one online source did not respond
    class Ergebnis(
        val posten: List<Staatsgeld.Posten>,
        // Totals of the last twelve months in dollars (USA)
        val usaAuftraggeber: List<Pair<String, Double>>,
        val usaProgramme: List<Pair<String, Double>>,
        // Programmes of the EU budget in euros, year of the file
        val euProgramme: List<Pair<String, Double>>,
        val groesste: List<Behoerden.Auftrag>,
        val unvollstaendig: Boolean,
    )

    private val TED_SEITEN = 6

    suspend fun laden(api: MarketApi, symbol: String, namen: List<String>, heute: LocalDate): Ergebnis? = coroutineScope {
        val schluessel = FirmaName.schluessel(namen)
        if (schluessel.isEmpty()) return@coroutineScope null
        val suchworte = namen.map { Staatsgeld.suchwort(it) }.filter { it.length >= 3 }.distinct()
        if (suchworte.isEmpty()) return@coroutineScope null
        val von = LocalDate.of(heute.year - 5, 1, 1)
        var fehler = false
        var antworten = 0

        val usaD = async { usa(api, suchworte, schluessel, von, heute) }
        val tedD = async { ted(api, suchworte.first(), schluessel, von) }
        val ukD = async { uk(api, suchworte.first(), schluessel, von) }
        val euD = async { eu(symbol, namen) }

        val u = usaD.await(); val t = tedD.await(); val k = ukD.await(); val e = euD.await()
        for (r in listOf(u?.ok, t?.ok, k?.ok)) { if (r == null) fehler = true else antworten++ }
        val posten = (u?.posten.orEmpty() + t?.posten.orEmpty() + k?.posten.orEmpty() + e.first)
        if (antworten == 0) return@coroutineScope null
        Ergebnis(posten, u?.agenturen.orEmpty(), u?.programme.orEmpty(), e.second, u?.groesste.orEmpty(), fehler)
    }

    private class Teil(val ok: Boolean, val posten: List<Staatsgeld.Posten>, val agenturen: List<Pair<String, Double>> = emptyList(), val programme: List<Pair<String, Double>> = emptyList(), val groesste: List<Behoerden.Auftrag> = emptyList())

    // USA: search for the recipient of the parent company (each name of the company until one matches), then history, agencies,
    // programmes and the largest contracts of the last twelve months
    private suspend fun usa(api: MarketApi, suchworte: List<String>, schluessel: List<String>, von: LocalDate, heute: LocalDate): Teil? {
        // Search all names of the company (Alphabet, Google ...): together the recipients that match the company
        val alle = ArrayList<Staatsgeld.Empfaenger>()
        var gesehen = false
        for (w in suchworte.take(4)) {
            val a = api.anfrage("${Staatsgeld.USA}/recipient/", mapOf("Accept" to "application/json"), methode = "POST", json = Staatsgeld.usaEmpfaengerKoerper(w))
            if (!a.ok) continue
            gesehen = true
            alle += Staatsgeld.usaEmpfaengerLesen(a.text.orEmpty())
        }
        if (!gesehen) return null
        val kandidaten = Staatsgeld.usaKandidaten(alle.distinctBy { it.id }, schluessel)
        if (kandidaten.isEmpty()) return Teil(true, emptyList())
        val kopf = mapOf("Accept" to "application/json")
        // Parent companies of the candidates (individual query of the subsidiary level), so that a subsidiary does not count in addition to
        // the parent that is already in the list. Without a response the candidate counts as having no known parent.
        val eltern = HashMap<String, List<String>>()
        if (kandidaten.size > 1) for (k in kandidaten) {
            if (k.ebene == "R") continue
            val d = runCatching { api.anfrage("${Staatsgeld.USA}/recipient/${Staatsgeld.usaStamm(k.id)}-C/", kopf) }.getOrNull()
            if (d != null && d.ok) eltern[k.id] = Staatsgeld.usaElternLesen(d.text.orEmpty())
        }
        val gewaehlt = Staatsgeld.usaEmpfaengerZusammen(kandidaten, eltern)
        val bis = heute.toString()
        val vor12 = heute.minusYears(1).toString()
        return coroutineScope {
            class Einzel(val verlauf: String?, val agenturen: List<Pair<String, Double>>, val programme: List<Pair<String, Double>>, val auftraege: List<Behoerden.Auftrag>)
            val teile = gewaehlt.map { g ->
                async {
                    val verlauf = async { api.anfrage("${Staatsgeld.USA}/search/spending_over_time/", kopf, methode = "POST", json = Staatsgeld.usaVerlaufKoerper(g.id, von.toString(), bis)) }
                    val agenturen = async { api.anfrage("${Staatsgeld.USA}/search/spending_by_category/awarding_agency/", kopf, methode = "POST", json = Staatsgeld.usaAuftraggeberKoerper(g.id, vor12, bis)) }
                    val programme = async { api.anfrage("${Staatsgeld.USA}/search/spending_by_category/cfda/", kopf, methode = "POST", json = Staatsgeld.usaProgrammeKoerper(g.id, vor12, bis)) }
                    val liste = async { api.anfrage("${Behoerden.USA}/search/spending_by_award/", kopf, methode = "POST", json = Behoerden.auftraegeListeKoerper(g.name, vor12, bis)) }
                    val v = verlauf.await()
                    val stamm = Behoerden.stamm(g.name)
                    Einzel(
                        v.takeIf { it.ok }?.text,
                        agenturen.await().takeIf { it.ok }?.text?.let { Staatsgeld.usaKategorieLesen(it) }.orEmpty(),
                        programme.await().takeIf { it.ok }?.text?.let { Staatsgeld.usaKategorieLesen(it) }.orEmpty(),
                        liste.await().takeIf { it.ok }?.text?.let { Behoerden.auftraegeListeLesen(it) }.orEmpty()
                            .filter { Behoerden.passtEmpfaenger(it.empfaenger, stamm) },
                    )
                }
            }.map { it.await() }
            // If the history of one recipient is missing, the total would be incomplete: try again later
            if (teile.any { it.verlauf == null }) return@coroutineScope null
            Teil(
                true, teile.flatMap { Staatsgeld.usaVerlaufLesen(it.verlauf.orEmpty()) },
                Staatsgeld.usaKategorienZusammen(teile.map { it.agenturen }),
                Staatsgeld.usaKategorienZusammen(teile.map { it.programme }),
                Staatsgeld.usaAuftraegeZusammen(teile.map { it.auftraege }),
            )
        }
    }

    // TED: up to six pages (newest first). If the list is truncated, only years that lie entirely within it count.
    private suspend fun ted(api: MarketApi, suchwort: String, schluessel: List<String>, von: LocalDate): Teil? {
        val alle = ArrayList<Staatsgeld.Zuschlag>()
        var gesamt = 0
        var ok = false
        for (seite in 1..TED_SEITEN) {
            val a = api.anfrage(Staatsgeld.TED, mapOf("Accept" to "application/json"), methode = "POST", json = Staatsgeld.tedKoerper(suchwort, von, seite))
            val s = a.takeIf { it.ok }?.text?.let { Staatsgeld.tedLesen(it) }
            if (s == null) { if (!ok) return null else break }
            ok = true
            gesamt = s.gesamt
            alle += s.zuschlaege
            if (s.zuschlaege.size < Staatsgeld.TED_SEITE || alle.size >= gesamt) break
        }
        val abgeschnitten = alle.size < gesamt
        val aeltestes = alle.minOfOrNull { it.datum.take(4).toIntOrNull() ?: Int.MAX_VALUE } ?: 0
        val ab = if (abgeschnitten) aeltestes + 1 else 0
        return Teil(true, Staatsgeld.tedPosten(alle, schluessel, ab))
    }

    private suspend fun uk(api: MarketApi, suchwort: String, schluessel: List<String>, von: LocalDate): Teil? {
        val a = api.anfrage(Staatsgeld.UK, mapOf("Accept" to "application/json"), methode = "POST", json = Staatsgeld.ukKoerper(suchwort, von), max = 12_000_000)
        if (!a.ok) return null
        return Teil(true, Staatsgeld.ukPosten(Staatsgeld.ukLesen(a.text.orEmpty()), schluessel))
    }

    // EU budget from the bundled file: items and the programmes of the last year
    private suspend fun eu(symbol: String, namen: List<String>): Pair<List<Staatsgeld.Posten>, List<Pair<String, Double>>> = withContext(Dispatchers.Default) {
        val d = Staatsgeld.europa
        val f = Staatsgeld.euFuer(d, namen, symbol)
        if (d == null || f == null) emptyList<Staatsgeld.Posten>() to emptyList<Pair<String, Double>>()
        else Staatsgeld.euPosten(d, f) to f.programme
    }
}
