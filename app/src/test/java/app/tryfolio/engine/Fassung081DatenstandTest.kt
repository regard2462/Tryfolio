package app.tryfolio.engine

import app.tryfolio.i18n.DatenstandTexte
import app.tryfolio.market.Daten
import app.tryfolio.market.Edgar13f
import app.tryfolio.market.Investoren
import app.tryfolio.market.Pflege13f
import app.tryfolio.market.SecInsider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Datenstand und Pflege der Bestaende: Faelligkeit nach der Meldefrist, juengerer Stand gewinnt, ohne Kontakt kein SEC-Abruf,
// Staffelung und Tagesgrenze, gleiche Zahlen auf beiden Wegen (Suche und Pflege, App und Skript tools/sec/investoren_holen.py).
class Fassung081DatenstandTest {

    @After fun zurueck() { Daten.fuerTest() }

    private fun ms(iso: String) = LocalDate.parse(iso).toEpochDay() * 86_400_000L
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream("sec13f/$name")!!.readBytes().decodeToString()

    private fun pos(cusip: String, wert: Double, stueck: Double, art: String = "aktie") = Investoren.Position("X $cusip", null, cusip, wert, stueck, art)
    private fun quartal(stichtag: String, eingang: String, vararg p: Investoren.Position) = Investoren.Quartal(stichtag, eingang, p.sumOf { it.wert }, p.toList())
    private fun fonds(id: String, vararg q: Investoren.Quartal) = Investoren.Investor(id, "Name $id", "Firma $id", "0000000" + id.hashCode().toString().takeLast(3).padStart(3, '0'), "s", "s", q.toList())

    // ---------------------------------------------------------------- Faelligkeit nach der Meldefrist

    @Test fun faelligkeitNachDerMeldefrist() {
        // 30.09. plus 45 Tage ist der 14.11.: davor gilt Q2, ab dem Tag Q3
        assertEquals(LocalDate.parse("2026-06-30"), Datenstand13f.faelligerStichtag(ms("2026-11-13")))
        assertEquals(LocalDate.parse("2026-09-30"), Datenstand13f.faelligerStichtag(ms("2026-11-14")))
        assertEquals(LocalDate.parse("2026-09-30"), Datenstand13f.faelligerStichtag(ms("2027-02-13")))
        assertEquals(LocalDate.parse("2026-12-31"), Datenstand13f.faelligerStichtag(ms("2027-02-14")))
        // Jahreswechsel
        assertEquals(LocalDate.parse("2025-09-30"), Datenstand13f.faelligerStichtag(ms("2026-02-13")))
        // dieselbe Regel wie der Hinweis auf der Liste
        assertEquals("Q3 2026" to 1, Runde10c.faelligeQuartale(listOf("2026-06-30", "2026-09-30"), ms("2026-11-18")))
        val faellig = LocalDate.parse("2026-09-30")
        assertTrue(Datenstand13f.veraltet("2026-06-30", faellig))
        assertFalse(Datenstand13f.veraltet("2026-09-30", faellig))
        assertFalse(Datenstand13f.veraltet("2026-12-31", faellig))
        assertTrue(Datenstand13f.veraltet(null, faellig))
        assertTrue(Datenstand13f.veraltet("kaputt", faellig))
    }

    @Test fun vorDerFristIstNichtsFaellig() {
        val liste = listOf(Datenstand13f.Fonds("a", "2026-06-30"), Datenstand13f.Fonds("b", "2026-06-30"))
        val heute = LocalDate.parse("2026-11-13")
        val p = Datenstand13f.plan(liste, emptySet(), null, emptyMap(), heute, Datenstand13f.faelligerStichtag(ms(heute.toString())))
        assertTrue(p.alle.isEmpty())
        val nach = LocalDate.parse("2026-11-14")
        val p2 = Datenstand13f.plan(liste, emptySet(), null, emptyMap(), nach, Datenstand13f.faelligerStichtag(ms(nach.toString())))
        assertEquals(listOf("a", "b"), p2.alle)
    }

    // ---------------------------------------------------------------- juengerer Stand gewinnt

    @Test fun juengererStandGewinnt() {
        val q2 = quartal("2026-06-30", "2026-08-10", pos("111111111", 10.0, 1.0))
        val q3 = quartal("2026-09-30", "2026-11-10", pos("111111111", 20.0, 2.0))
        val buendel = fonds("a", q2)
        val selbst = fonds("a", q3).copy(name = "Anderer Name")
        // Selbst geholt ist juenger: Zahlen von dort, Name und Texte aus dem Buendel
        val j = Datenstand13f.juengerer(buendel, selbst)
        assertEquals("2026-09-30", j.aktuell?.stichtag)
        assertEquals("Name a", j.name)
        // Buendel neuer oder gleich: das signierte Buendel gilt
        assertEquals(buendel.copy(), Datenstand13f.juengerer(buendel, fonds("a", q2.copy(eingereicht = "2026-08-20"))))
        val neuesBuendel = fonds("a", q3)
        assertEquals(neuesBuendel, Datenstand13f.juengerer(neuesBuendel, selbst.copy(name = neuesBuendel.name)))
        assertEquals(neuesBuendel, Datenstand13f.juengerer(neuesBuendel, fonds("a", q2)))
        assertEquals(buendel, Datenstand13f.juengerer(buendel, null))
    }

    @Test fun listeUndBereinigung() {
        val q2 = quartal("2026-06-30", "2026-08-10", pos("111111111", 10.0, 1.0))
        val q3 = quartal("2026-09-30", "2026-11-10", pos("111111111", 20.0, 2.0))
        val buendel = listOf(fonds("a", q2), fonds("b", q3))
        val selbst = mapOf("a" to fonds("a", q3), "b" to fonds("b", q3), "c" to fonds("c", q3))
        val liste = Datenstand13f.zusammen(buendel, selbst)
        assertEquals(listOf("2026-09-30", "2026-09-30"), liste.map { it.aktuell?.stichtag })
        // b ist im Buendel schon so jung, c steht nicht im Buendel: beide fallen weg
        assertEquals(setOf("a"), Datenstand13f.bereinigen(buendel, selbst).keys)
    }

    // ---------------------------------------------------------------- ohne Kontakt kein SEC-Abruf

    @Test fun ohneKontaktKeineKennung() {
        assertNull(SecInsider.kennung(""))
        assertNull(SecInsider.kennung("keine adresse"))
        assertNotNull(SecInsider.kennung("name@beispiel.de"))
    }

    // ---------------------------------------------------------------- Staffelung und Tagesgrenze

    @Test fun staffelungGefolgteUndGeoeffnetZuerst() {
        val faellig = LocalDate.parse("2026-09-30")
        val heute = LocalDate.parse("2026-11-18")
        val liste = listOf(
            Datenstand13f.Fonds("neu", "2026-09-30"), Datenstand13f.Fonds("alt", "2026-03-31"), Datenstand13f.Fonds("mitte", "2026-06-30"),
            Datenstand13f.Fonds("folge", "2026-06-30"), Datenstand13f.Fonds("offen", "2026-06-30"), Datenstand13f.Fonds("scion", "2025-09-30"),
        )
        val p = Datenstand13f.plan(liste, setOf("folge"), "offen", emptyMap(), heute, faellig)
        assertEquals(listOf("offen", "folge"), p.sofort)
        // die uebrigen im Hintergrund, aeltester Stand zuerst; aktuelle und geschuetzte Anleger gar nicht
        assertEquals(listOf("alt", "mitte"), p.spaeter)
    }

    @Test fun tagesgrenzeJeAnleger() {
        val faellig = LocalDate.parse("2026-09-30")
        val heute = LocalDate.parse("2026-11-18")
        val liste = listOf(Datenstand13f.Fonds("a", "2026-06-30"), Datenstand13f.Fonds("b", "2026-06-30"), Datenstand13f.Fonds("c", "2026-06-30"))
        val geprueft = mapOf("a" to "2026-11-18", "b" to "2026-11-16", "c" to "2026-11-15")
        // heute schon gefragt: nie noch einmal; gefolgt: ab dem Folgetag; sonst erst nach drei Tagen
        val p = Datenstand13f.plan(liste, setOf("b"), null, geprueft, heute, faellig)
        assertEquals(listOf("b"), p.sofort)
        assertEquals(listOf("c"), p.spaeter)
        val p2 = Datenstand13f.plan(liste, emptySet(), null, geprueft, heute, faellig)
        assertEquals(listOf("c"), p2.alle)
        // Knopf Jetzt pruefen: Wartezeit der nicht gefolgten entfaellt, die Tagesgrenze bleibt
        val p3 = Datenstand13f.plan(liste, emptySet(), null, geprueft, heute, faellig, erzwingen = true)
        assertEquals(listOf("b", "c"), p3.alle)
        // am selben Tag zweimal: nie
        val p4 = Datenstand13f.plan(liste, emptySet(), "a", geprueft, heute, faellig, erzwingen = true)
        assertFalse("a" in p4.alle)
    }

    @Test fun hoechstensZweiAbrufeJeSekunde() {
        val takt = Datenstand13f.Takt()
        val waits = (1..5).map { takt.naechster(1_000L) }
        assertEquals(listOf(0L, 500L, 1000L, 1500L, 2000L), waits)
        // wer spaeter kommt, wartet nur den Rest
        assertEquals(0L, takt.naechster(10_000L))
        assertEquals(250L, takt.naechster(10_250L))
    }

    @Test fun merkdateiRundlauf() {
        val m = Datenstand13f.Merk(123L, mapOf("a" to "2026-11-18", "b" to "2026-11-17"))
        assertEquals(m, Datenstand13f.merkLesen(Datenstand13f.merkText(m)))
        assertEquals(Datenstand13f.Merk(0L, emptyMap()), Datenstand13f.merkLesen(null))
        assertEquals(Datenstand13f.Merk(0L, emptyMap()), Datenstand13f.merkLesen("muell\nohne gleich\n"))
    }

    // ---------------------------------------------------------------- Abruf bei der SEC mit nachgebildeten Antworten

    private val kennungstest = "0000123456"

    private fun subs(vararg m: Triple<String, String, String>): String {
        fun l(f: (Triple<String, String, String>) -> String) = m.joinToString(",") { "\"" + f(it) + "\"" }
        return "{\"name\":\"EXAMPLE FUND LP\",\"filings\":{\"recent\":{\"form\":[${m.joinToString(",") { "\"13F-HR\"" }}]," +
            "\"accessionNumber\":[${l { it.first }}],\"reportDate\":[${l { it.second }}],\"filingDate\":[${l { it.third }}]}}}"
    }

    private class Netz(val antworten: MutableMap<String, Pair<Int, String?>>) {
        val urls = ArrayList<String>()
        val wartezeiten = ArrayList<Long>()
        suspend fun holen(url: String, @Suppress("UNUSED_PARAMETER") max: Int): Daten.Abruf {
            urls += url
            val a = antworten[url] ?: return Daten.Abruf(404, null)
            return Daten.Abruf(a.first, a.second)
        }
    }

    private fun netzMit(vararg meldungen: Triple<String, String, String>, xml: String = res("probe_infotable.xml")): Netz {
        val n = Netz(mutableMapOf())
        n.antworten[Investoren.secAdresse(kennungstest)] = 200 to subs(*meldungen)
        for (m in meldungen) {
            n.antworten[SecInsider.verzeichnisAdresse(kennungstest, m.first)] = 200 to "{\"directory\":{\"item\":[{\"name\":\"primary_doc.xml\"},{\"name\":\"infotable.xml\"}]}}"
            n.antworten[SecInsider.archivAdresse(kennungstest, m.first, "infotable.xml")] = 200 to xml
        }
        return n
    }

    private fun pflege(n: Netz) = Pflege13f(
        holen = n::holen, kuerzel = { mapOf("111111111" to "EXA", "222222222" to "BSI")[it] },
        warten = { n.wartezeiten += it }, jetzt = { 5_000L },
    )

    private val q3 = Triple("0000123456-26-000003", "2026-09-30", "2026-11-10")
    private val q2 = Triple("0000123456-26-000002", "2026-06-30", "2026-08-10")

    @Test fun pflegeHolztNurWasNeuerIst() = runBlocking {
        val bisher = fonds("a", quartal("2026-06-30", "2026-08-10", pos("111111111", 5_800_000.0, 58_000.0)), quartal("2026-03-31", "2026-05-10", pos("111111111", 1.0, 1.0)))
            .copy(cik = kennungstest)
        val n = netzMit(q3, q2)
        val r = pflege(n).aktualisieren(bisher)
        assertTrue(r is Pflege13f.Ergebnis.Neu)
        val neu = (r as Pflege13f.Ergebnis.Neu).investor
        // zwei Quartale: das neue und das bisher juengste; Texte und Kennungen bleiben
        assertEquals(listOf("2026-09-30", "2026-06-30"), neu.quartale.map { it.stichtag })
        assertEquals("Name a", neu.name)
        assertEquals(9_400_000.0, neu.aktuell!!.summe, 0.0)
        assertEquals(3, n.urls.size)
        // Takt: hoechstens zwei Abrufe je Sekunde
        assertEquals(listOf(500L, 1000L), n.wartezeiten)
        // Nichts Neueres: ein Abruf, Stand bleibt
        val n2 = netzMit(q2)
        val r2 = pflege(n2).aktualisieren(bisher)
        assertTrue(r2 is Pflege13f.Ergebnis.Aktuell)
        assertEquals(1, n2.urls.size)
    }

    @Test fun geschuetzterAnlegerBleibt() = runBlocking {
        val n = netzMit(q3, q2)
        val scion = fonds("scion", quartal("2025-09-30", "2025-11-10", pos("111111111", 1.0, 1.0))).copy(cik = kennungstest)
        assertTrue(pflege(n).aktualisieren(scion) is Pflege13f.Ergebnis.Aktuell)
        assertEquals(0, n.urls.size)
    }

    @Test fun sperreUndKeinNetzBrechenAb() = runBlocking {
        val bisher = fonds("a", quartal("2026-06-30", "2026-08-10", pos("111111111", 1.0, 1.0))).copy(cik = kennungstest)
        val n429 = Netz(mutableMapOf(Investoren.secAdresse(kennungstest) to (429 to null)))
        val r = pflege(n429).aktualisieren(bisher)
        assertEquals(Pflege13f.Lage.GESPERRT, (r as Pflege13f.Ergebnis.Misslungen).lage)
        val n403 = Netz(mutableMapOf(Investoren.secAdresse(kennungstest) to (403 to null)))
        assertEquals(Pflege13f.Lage.GESPERRT, ((pflege(n403).aktualisieren(bisher)) as Pflege13f.Ergebnis.Misslungen).lage)
        val n0 = Netz(mutableMapOf(Investoren.secAdresse(kennungstest) to (0 to null)))
        assertEquals(Pflege13f.Lage.KEIN_NETZ, ((pflege(n0).aktualisieren(bisher)) as Pflege13f.Ergebnis.Misslungen).lage)
        // Es bleibt bei einem Abruf: nichts wird wiederholt oder umgangen
        assertEquals(1, n429.urls.size)
        assertEquals(1, n0.urls.size)
    }

    @Test fun sucheUndPflegeLiefernDieselbenZahlen() = runBlocking {
        // Weg 1: Suche (neu) liest beide Meldungen
        val suche = pflege(netzMit(q3, q2)).neu(kennungstest, "Vorgabe")!!
        // Weg 2: erst nur Q2 (wie ein mitgelieferter Stand), dann Pflege mit der neuen Meldung
        val nurQ2 = pflege(netzMit(q2)).neu(kennungstest, "Vorgabe")!!
        val pflegeErgebnis = pflege(netzMit(q3, q2)).aktualisieren(nurQ2) as Pflege13f.Ergebnis.Neu
        assertEquals(suche.quartale, pflegeErgebnis.investor.quartale)
        assertEquals(suche.cik, pflegeErgebnis.investor.cik)
    }

    // ---------------------------------------------------------------- gleiche Zahlen wie das Skript

    @Test fun probeMeldungGibtDieselbenZahlenWieDasSkript() {
        val faelle = Json.parseToJsonElement(res("probe_faelle.json")).jsonObject
        val karte = faelle["kuerzel"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        val erwartet = Json.parseToJsonElement(res("probe_erwartet.json")) as JsonArray
        val json = Json { ignoreUnknownKeys = true }
        val faelleListe = faelle["faelle"]!!.jsonArray
        assertEquals(faelleListe.size, erwartet.size)
        for ((i, f) in faelleListe.withIndex()) {
            val o = f.jsonObject
            val referenz = json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Investoren.Position.serializer()), o["referenz"].toString())
            val stichtag = o["stichtag"]!!.jsonPrimitive.content
            val voll = Edgar13f.tabelle(res(o["xml"]!!.jsonPrimitive.content), stichtag, { karte[it] }, referenz)
            val q = Edgar13f.quartalGekappt(stichtag, o["eingang"]!!.jsonPrimitive.content, voll, o["grenze"]!!.jsonPrimitive.content.toInt())
            val soll = json.decodeFromString(Investoren.Quartal.serializer(), erwartet[i].jsonObject["quartal"].toString())
            assertEquals(o["name"]!!.jsonPrimitive.content, erwartet[i].jsonObject["name"]!!.jsonPrimitive.content)
            assertEquals("Fall " + o["name"], soll, q)
        }
    }

    @Test fun kappungJeAnleger() {
        assertEquals(50, Edgar13f.kappung("dalio"))
        assertEquals(300, Edgar13f.kappung("buffett"))
        assertEquals(300, Edgar13f.kappung("x12345"))
    }

    // ---------------------------------------------------------------- Gruppen

    @Test fun hintergrundlaeufeWartenNachDemStart() {
        // Kurs und Chart haben beim Start Vorrang
        assertTrue(Datenstand.START_VERZOEGERUNG_MS >= 10_000L)
    }

    @Test fun juengerStandUeberDemBuendelNurWennJuenger() {
        val dateien = listOf(
            Datenstand.Datei("copytrading/investoren.json", "2026-11-18", true), Datenstand.Datei("copytrading/gesamt13f.json", "2026-11-10", false),
            Datenstand.Datei("katalog.json", "2026-10-01", false), Datenstand.Datei("globus/laenderdaten.json", "2026-09-01", false),
        )
        val z = Datenstand.zeilen(dateien).associateBy { it.gruppe }
        assertEquals("2026-11-18", z.getValue(Datenstand.Gruppe.INVESTOREN).stand)
        assertEquals(Datenstand.Herkunft.AKTUALISIERT, z.getValue(Datenstand.Gruppe.INVESTOREN).herkunft)
        assertEquals(Datenstand.Herkunft.MITGELIEFERT, z.getValue(Datenstand.Gruppe.KATALOG).herkunft)
        assertEquals(2, z.getValue(Datenstand.Gruppe.INVESTOREN).dateien)
        // selbst geholt, aber aelter als das Buendel: es gilt das Buendel
        val aelter = Datenstand.zeilen(dateien, mapOf(Datenstand.Gruppe.INVESTOREN to "2026-11-12")).associateBy { it.gruppe }
        assertEquals(Datenstand.Herkunft.AKTUALISIERT, aelter.getValue(Datenstand.Gruppe.INVESTOREN).herkunft)
        // selbst geholt und juenger: selbst
        val juenger = Datenstand.zeilen(dateien, mapOf(Datenstand.Gruppe.INVESTOREN to "2026-11-20")).associateBy { it.gruppe }
        assertEquals(Datenstand.Herkunft.SELBST, juenger.getValue(Datenstand.Gruppe.INVESTOREN).herkunft)
        assertEquals("2026-11-20", juenger.getValue(Datenstand.Gruppe.INVESTOREN).stand)
        // Insider ohne Datei im Buendel: mitgelieferte Grundlage als Zusatz, selbst geholt nur wenn juenger
        val ins = Datenstand.zeilen(dateien, mapOf(Datenstand.Gruppe.INSIDER to "2026-11-20"), mapOf(Datenstand.Gruppe.INSIDER to "2026-11-17")).associateBy { it.gruppe }
        assertEquals(Datenstand.Herkunft.SELBST, ins.getValue(Datenstand.Gruppe.INSIDER).herkunft)
        val ins2 = Datenstand.zeilen(dateien, emptyMap(), mapOf(Datenstand.Gruppe.INSIDER to "2026-11-17")).associateBy { it.gruppe }
        assertEquals(Datenstand.Herkunft.MITGELIEFERT, ins2.getValue(Datenstand.Gruppe.INSIDER).herkunft)
        assertEquals("2026-11-17", ins2.getValue(Datenstand.Gruppe.INSIDER).stand)
    }

    @Test fun jedeGepflegteDateiHatEineGruppe() {
        val wurzel = listOf(File("src/main/assets"), File("../app/src/main/assets")).first { it.exists() }
        val m = Json.parseToJsonElement(File(wurzel, "daten/manifest.json").readText()).jsonObject["dateien"]!!.jsonObject.keys
        assertTrue(m.size > 40)
        for (name in m) assertTrue("Gruppe fehlt: $name", Datenstand.gruppe(name) != Datenstand.Gruppe.WEITERE)
    }

    // ---------------------------------------------------------------- Insider im Hintergrund

    @Test fun insiderWerteNurWasHeuteNochNichtGelesenWurde() {
        val kandidaten = listOf("aapl", "MSFT", "AAPL", " nvda ", "", "TSLA")
        val stand = mapOf("MSFT" to "2026-11-18", "TSLA" to "2026-11-10")
        assertEquals(listOf("AAPL", "NVDA", "TSLA"), Datenstand.insiderWerte(kandidaten, stand, "2026-11-18"))
        assertEquals(listOf("AAPL"), Datenstand.insiderWerte(kandidaten, stand, "2026-11-18", hoechstens = 1))
    }

    // ---------------------------------------------------------------- Texte

    @Test fun texteInBeidenSprachen() {
        assertEquals(DatenstandTexte.schluessel(true), DatenstandTexte.schluessel(false))
        for (de in listOf(true, false)) for (k in DatenstandTexte.schluessel(de)) {
            val t = DatenstandTexte.text(de, k, "a", "b", "c")
            assertTrue("leer: $k", t.isNotBlank())
            assertFalse("Gedankenstrich: $k", t.contains('—') || t.contains('–'))
        }
        for (g in Datenstand.Gruppe.values()) assertTrue(DatenstandTexte.schluessel(true).contains("g." + g.schluessel))
        for (h in Datenstand.Herkunft.values()) assertTrue(DatenstandTexte.schluessel(true).contains("h." + h.name))
    }
}
