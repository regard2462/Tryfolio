package app.tryfolio.market

import app.tryfolio.i18n.Risiko0912Texte
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 09.12.2026 (Agent H): Risikofaktoren im Vergleich zum Vorjahr (10-K, Item 1A). Kleine Textproben und erfundene Abrufe.
class Fassung0912RisikoVergleichTest {

    private val fuell = "Widgets are sold through distributors and direct channels around the world. ".repeat(8)
    private fun p(text: String) = "<div>$text</div>"
    private fun fett(text: String) = "<div><span style=\"font-weight:700\">$text</span></div>"
    private fun risiko(titel: String) = "<div><span style=\"font-weight:700\">$titel</span><span> $fuell</span></div>"

    // Bericht mit Item 1A; mitEnde false: der Text bricht mitten im Abschnitt ab (abgeschnitten gelesen)
    private fun bericht(risiken: List<String>, mitEnde: Boolean = true): String = buildString {
        append("<html><body>")
        append(p("Table of Contents"))
        append("<table><tr><td>Item 1.</td><td>Business</td><td>4</td></tr><tr><td>Item 1A.</td><td>Risk Factors</td><td>12</td></tr>")
        append("<tr><td>Item 1B.</td><td>Unresolved Staff Comments</td><td>20</td></tr></table>")
        append(fett("Item 1. Business"))
        append(p(fuell))
        append(fett("Item 1A. Risk Factors"))
        append(fett("Risks Related to Our Business"))
        for (r in risiken) append(risiko(r))
        if (mitEnde) {
            append(fett("Item 1B. Unresolved Staff Comments"))
            append(p("None."))
        }
        append("</body></html>")
    }

    private val alt = listOf(
        "Export controls could limit our sales to China and other markets around the world.",
        "Our results depend on a small number of customers for most of our revenue.",
        "We rely on third parties for the supply and manufacturing of our products.",
        "Our operating results may fluctuate significantly from quarter to quarter.",
        "Cyberattacks and security incidents could disrupt our business and harm our reputation.",
        "We are subject to evolving privacy laws that could increase our costs of compliance.",
    )

    private val neu = listOf(
        // umformuliert
        "Export controls could significantly limit our sales to China and other markets.",
        "Our results depend on a small number of customers for most of our annual revenue.",
        "We rely on third parties for the supply and manufacturing of our products and components.",
        "Our operating results may fluctuate significantly from quarter to quarter.",
        "Cyberattacks and security incidents could disrupt our business and harm our reputation.",
        // neu (ersetzt die Datenschutzzeile)
        "Our use of artificial intelligence features exposes us to new legal and ethical risks.",
    )

    @Test fun umformulierteUeberschriftenGeltenAlsGleich() {
        val v = RisikoVergleich.vergleichen(neu, alt)
        assertEquals(5, v.gleich)
        assertEquals(listOf("Our use of artificial intelligence features exposes us to new legal and ethical risks."), v.neu)
        assertEquals(listOf("We are subject to evolving privacy laws that could increase our costs of compliance."), v.gestrichen)
    }

    @Test fun jahreszahlenUndFuellwoerterStoerenNicht() {
        val a = RisikoVergleich.woerter("We may be subject to tariffs in 2025.")
        val b = RisikoVergleich.woerter("We may be subject to tariffs in 2026.")
        assertEquals(a, b)
        assertTrue(RisikoVergleich.aehnlich(a, b) >= 1.0)
    }

    @Test fun verschiedeneRisikenWerdenNichtZugeordnet() {
        val v = RisikoVergleich.vergleichen(listOf("Natural disasters could damage our manufacturing facilities in Taiwan."), listOf("Changes in tax law could raise our effective tax rate significantly."))
        assertEquals(0, v.gleich)
        assertEquals(1, v.neu.size)
        assertEquals(1, v.gestrichen.size)
    }

    @Test fun jedeUeberschriftWirdNurEinmalZugeordnet() {
        val v = RisikoVergleich.vergleichen(
            listOf("Our supply chain could be disrupted by shortages of components.", "Our supply chain could be disrupted by shortages of components and labor."),
            listOf("Our supply chain could be disrupted by shortages of components."),
        )
        assertEquals(1, v.gleich)
        assertEquals(1, v.neu.size)
        assertTrue(v.gestrichen.isEmpty())
    }

    @Test fun risikolisteLiestUeberschriftenUndErkenntAbschnittsende() {
        val voll = BerichtText.risikoliste(bericht(alt))
        assertNotNull(voll)
        assertEquals(alt, voll!!.ueberschriften)
        assertTrue(voll.vollstaendig)
        // Ohne die folgende Ueberschrift (Item 1B) ist der Abschnitt abgeschnitten
        val gekappt = BerichtText.risikoliste(bericht(alt, mitEnde = false))
        assertNotNull(gekappt)
        assertFalse(gekappt!!.vollstaendig)
        assertNull(BerichtText.risikoliste("<html><body><div>Nothing here</div></body></html>"))
    }

    private fun liste(l: List<String>, voll: Boolean = true) = BerichtText.Risikoliste(l, voll)

    @Test fun auswertenMeldetNeuUndGestrichen() {
        val e = RisikoVergleich.auswerten(liste(neu), liste(alt), "2026-02-14", "2025-02-13", "0001-26-000001", 5L)
        assertEquals(RisikoVergleich.Status.OK, e.art)
        assertEquals(1, e.neu.size)
        assertEquals(1, e.gestrichen.size)
        assertEquals(5, e.gleich)
        assertEquals("2026-02-14", e.eingangNeu)
        assertEquals("2025-02-13", e.eingangAlt)
    }

    @Test fun keinVergleichOhneBelastbareGrundlage() {
        fun art(n: BerichtText.Risikoliste?, a: BerichtText.Risikoliste?) = RisikoVergleich.auswerten(n, a, "2026-02-14", "2025-02-13", "x", 0L).art
        // Abschnitt abgeschnitten: sonst stuenden Risiken als gestrichen da, die nur hinter der Schnittstelle liegen
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, art(liste(neu, voll = false), liste(alt)))
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, art(liste(neu), liste(alt, voll = false)))
        // Zu wenige Ueberschriften (die Firma setzt sie nicht mehr fett)
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, art(liste(neu.take(2)), liste(alt)))
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, art(null, liste(alt)))
        // Kaum Uebereinstimmung (neue Gliederung): nichts wird als neu oder gestrichen gemeldet
        val ganzAnders = (1..6).map { "Entirely different heading number $it about ${listOf("oil", "gas", "wind", "solar", "coal", "hydro")[it - 1]} exposure of the group." }
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, art(liste(ganzAnders), liste(alt)))
        // Anzahl um mehr als das Zweieinhalbfache verschieden
        val viele = alt + (1..20).map { "Another distinct risk statement number $it regarding ${listOf("fx", "rates", "labor", "fraud", "fire", "flood", "war", "audit", "debt", "ip", "tax", "law", "cost", "chips", "ships", "trucks", "rail", "air", "sea", "land")[it - 1]} matters." }
        assertEquals(RisikoVergleich.Status.NICHT_VERGLEICHBAR, art(liste(viele), liste(alt)))
    }

    private fun subs(vararg e: Triple<String, String, String>, dateien: List<String> = emptyList()): String {
        fun arr(f: (Triple<String, String, String>) -> String) = e.joinToString(",") { "\"${f(it)}\"" }
        return """{"filings":{"recent":{"form":[${arr { it.first }}],"accessionNumber":[${arr { it.second }}],"filingDate":[${arr { it.third }}],"primaryDocument":[${arr { "d-" + it.second + ".htm" }}]},
            "files":[${dateien.joinToString(",") { "{\"name\":\"$it\"}" }}]}}"""
    }

    @Test fun berichteNurDie10KOhneNachtraege() {
        val l = RisikoVergleich.berichte(subs(Triple("10-Q", "q1", "2026-05-01"), Triple("10-K/A", "a1", "2026-03-01"), Triple("10-K", "k26", "2026-02-14"), Triple("10-K", "k25", "2025-02-13")))
        assertEquals(listOf("k26", "k25"), l.map { it.acc })
        assertEquals("d-k26.htm", l[0].datei)
    }

    @Test fun vorjahrMussEtwaEinJahrZurueckLiegen() {
        val l = RisikoVergleich.berichte(subs(Triple("10-K", "k26", "2026-02-14"), Triple("10-K", "k25", "2025-02-13"), Triple("10-K", "k23", "2023-02-10")))
        assertEquals("k25", RisikoVergleich.vorjahr(l[0], l)?.acc)
        // Ein Jahr fehlt: der naechstaeltere Bericht ist drei Jahre alt und gilt nicht als Vorjahr
        val luecke = RisikoVergleich.berichte(subs(Triple("10-K", "k26", "2026-02-14"), Triple("10-K", "k23", "2023-02-10")))
        assertNull(RisikoVergleich.vorjahr(luecke[0], luecke))
    }

    @Test fun aeltereDateienUndSpaltenOhneUmschlag() {
        val s = subs(Triple("10-K", "k26", "2026-02-14"), dateien = listOf("CIK0000000001-submissions-001.json", "../../etc/passwd"))
        assertEquals(listOf("CIK0000000001-submissions-001.json"), RisikoVergleich.aeltereDateien(s))
        val alteDatei = """{"form":["10-K","8-K"],"accessionNumber":["k25","e1"],"filingDate":["2025-02-13","2025-01-01"],"primaryDocument":["a.htm","b.htm"]}"""
        assertEquals(listOf("k25"), RisikoVergleich.berichteAeltere(alteDatei).map { it.acc })
    }

    // ------------------------------------------------------------ Abruf mit erfundenem Netz

    private class Speicher : FirmenSpeicher {
        val d = HashMap<String, String>()
        override fun lesen(name: String) = d[name]
        override fun schreiben(name: String, text: String) { d[name] = text }
    }

    private class Netz(val antworten: Map<String, String?>) : RisikoAbruf {
        val aufrufe = ArrayList<String>()
        override suspend fun sec(url: String): String? { aufrufe += url; return antworten[url] }
        override suspend fun bericht(url: String): String? { aufrufe += url; return antworten[url] }
    }

    private val cik = "0000000042"
    private val subsUrl = SecBericht.submissionsAdresse(cik)
    private fun url(acc: String) = SecBericht.archivAdresse(cik, acc, "d-$acc.htm")
    private val zweiBerichte = subs(Triple("10-K", "k26", "2026-02-14"), Triple("10-K", "k25", "2025-02-13"))

    private fun abruf(netz: Netz, sp: Speicher = Speicher(), uhr: () -> Long = { 1_000L }) = RisikoVergleichAbruf(netz, sp, uhr) { }

    @Test fun abrufVergleichtUndMerktDenStand() = runBlocking {
        val netz = Netz(mapOf(subsUrl to zweiBerichte, url("k26") to bericht(neu), url("k25") to bericht(alt)))
        val sp = Speicher()
        val a = abruf(netz, sp)
        assertNull(a.gespeichert("ACME"))
        val e = a.laden("ACME", cik, true)
        assertEquals(RisikoVergleich.Status.OK, e.art)
        assertEquals(1, e.neu.size)
        assertEquals(3, netz.aufrufe.size)
        // Innerhalb einer Woche kein weiterer Abruf, auch nicht nach Neustart (aus der Datei)
        a.laden("ACME", cik, true)
        val b = abruf(netz, sp)
        assertEquals(1, b.gespeichert("ACME")!!.neu.size)
        b.laden("ACME", cik, true)
        assertEquals(3, netz.aufrufe.size)
    }

    @Test fun nachEinerWocheLiestNurDieListeNeuWennDerBerichtGleichBleibt() = runBlocking {
        val netz = Netz(mapOf(subsUrl to zweiBerichte, url("k26") to bericht(neu), url("k25") to bericht(alt)))
        val sp = Speicher()
        var t = 1_000L
        val a = abruf(netz, sp) { t }
        a.laden("ACME", cik, true)
        t += RisikoVergleichAbruf.WOCHE_MS + 1
        val e = a.laden("ACME", cik, true)
        assertEquals(RisikoVergleich.Status.OK, e.art)
        assertEquals(4, netz.aufrufe.size)
        assertEquals(subsUrl, netz.aufrufe.last())
        assertEquals(t, e.abgerufen)
    }

    @Test fun netzfehlerWirdNichtGespeichert() = runBlocking {
        val netz = Netz(mapOf(subsUrl to zweiBerichte, url("k26") to bericht(neu)))
        val sp = Speicher()
        val a = abruf(netz, sp)
        assertEquals(RisikoVergleich.Status.FEHLER, a.laden("ACME", cik, true).art)
        assertNull(a.gespeichert("ACME"))
        assertTrue(sp.d.isEmpty())
        // Antwortet die SEC nicht (403, 429), steht auch kein Stand da
        assertEquals(RisikoVergleich.Status.FEHLER, abruf(Netz(emptyMap())).laden("ACME", cik, true).art)
    }

    @Test fun ohneKontaktKeinAbrufUndOhneVorjahrKeinVergleich() = runBlocking {
        val netz = Netz(emptyMap())
        assertEquals(RisikoVergleich.Status.OHNE_KONTAKT, abruf(netz).laden("ACME", cik, false).art)
        assertTrue(netz.aufrufe.isEmpty())
        val einer = Netz(mapOf(subsUrl to subs(Triple("10-K", "k26", "2026-02-14"))))
        assertEquals(RisikoVergleich.Status.KEIN_VORJAHR, abruf(einer).laden("ACME", cik, true).art)
        val keiner = Netz(mapOf(subsUrl to subs(Triple("20-F", "f1", "2026-02-14"))))
        assertEquals(RisikoVergleich.Status.KEIN_10K, abruf(keiner).laden("ACME", cik, true).art)
    }

    @Test fun vorjahrAusDerDateiMitAelterenEinreichungen() = runBlocking {
        val mitDatei = subs(Triple("10-K", "k26", "2026-02-14"), dateien = listOf("CIK0000000042-submissions-001.json"))
        val alteDatei = """{"form":["10-K"],"accessionNumber":["k25"],"filingDate":["2025-02-13"],"primaryDocument":["d-k25.htm"]}"""
        val netz = Netz(mapOf(subsUrl to mitDatei, "https://data.sec.gov/submissions/CIK0000000042-submissions-001.json" to alteDatei, url("k26") to bericht(neu), url("k25") to bericht(alt)))
        assertEquals(RisikoVergleich.Status.OK, abruf(netz).laden("ACME", cik, true).art)
    }

    @Test fun textsindInBeidenSprachenGleich() {
        assertEquals(Risiko0912Texte.schluessel(true), Risiko0912Texte.schluessel(false))
        assertEquals("1 neu, 2 gestrichen", Risiko0912Texte.text(true, "rv.zahl", "1", "2"))
        assertEquals("1 new, 2 removed", Risiko0912Texte.text(false, "rv.zahl", "1", "2"))
    }
}
