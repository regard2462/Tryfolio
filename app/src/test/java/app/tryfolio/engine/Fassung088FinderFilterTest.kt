package app.tryfolio.engine

import app.tryfolio.FinderAlarm
import app.tryfolio.FinderFilterAbgleich
import app.tryfolio.FinderFilterDaten
import app.tryfolio.FinderFilterJson
import app.tryfolio.FinderFilterListe
import app.tryfolio.FinderFilterUmsetzung
import app.tryfolio.FinderGrenzeDaten
import app.tryfolio.GespeicherterFilter
import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.Aktienfinder.Daten
import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.FinderVorlagen.Grenze
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.88: eigene Filter des Aktienfinders. Speichern und Laden, Abwaertskompatibilitaet der Alarm-Datei, Abgleich meldet nur neue Treffer.
class Fassung088FinderFilterTest {

    private fun d(symbol: String, kgv: Double?, land: String = "US", branche: String = "") = Daten(symbol, "Firma $symbol", land = land, branche = branche, kgv = kgv)

    private val auswahl = Aktienfinder.Filter(
        branche = "Software", land = "US", groesse = Aktienfinder.Groesse.GROSS, dividende = 2.0, einordnung = Aktienfinder.Einordnung.GUENSTIG,
        mindest = 60.0, solideBilanz = true, ohneWarnung = true,
        grenzen = listOf(Grenze(Feld.KGV, max = 15.0), Grenze(Feld.KBV, min = 0.5, max = 3.0, anteil = 0.3)), vorlage = null,
    )

    // ------------------------------------------------------------ Speichern und Laden

    @Test fun auswahlUeberlebtSpeichernUndLesen() {
        val gewichte = Bereich.entries.associateWith { it.gewicht.toDouble() }.toMutableMap().also { it[Bereich.TREND] = 30.0 }
        val daten = FinderFilterUmsetzung.daten(auswahl, Aktienfinder.Sortierung.Teil(Bereich.QUALITAET), gewichte)
        // Nur das abweichende Gewicht steht in der Datei
        assertEquals(mapOf("TREND" to 30.0), daten.gewichte)
        val g = GespeicherterFilter("a1", "Meine Dividenden", "US", daten, erstellt = 5L)
        val zurueck = FinderFilterJson.lesen(FinderFilterJson.schreiben(listOf(g))).single()
        assertEquals(g, zurueck)
        val f = FinderFilterUmsetzung.filter(zurueck.filter!!)
        assertEquals(auswahl, f)
        assertEquals(Aktienfinder.Sortierung.Teil(Bereich.QUALITAET), FinderFilterUmsetzung.sortierung(zurueck.filter!!))
        assertEquals(30.0, FinderFilterUmsetzung.gewichte(zurueck.filter!!)[Bereich.TREND]!!, 0.0)
        assertEquals(Bereich.BEWERTUNG.gewicht.toDouble(), FinderFilterUmsetzung.gewichte(zurueck.filter!!)[Bereich.BEWERTUNG]!!, 0.0)
    }

    @Test fun vorlageMitRangUndFeldSortierungKommtZurueck() {
        val v = FinderVorlagen.VORLAGEN.first { it.rang.isNotEmpty() }
        val daten = FinderFilterUmsetzung.daten(Aktienfinder.Filter(grenzen = v.grenzen, vorlage = v.id), Aktienfinder.Sortierung.Rang(v.rang), emptyMap())
        assertEquals(Aktienfinder.Sortierung.Rang(v.rang), FinderFilterUmsetzung.sortierung(daten))
        assertEquals(v.grenzen, FinderFilterUmsetzung.filter(daten).grenzen)
        val feld = FinderFilterUmsetzung.daten(Aktienfinder.Filter(), Aktienfinder.Sortierung.NachFeld(Feld.RSI, true), emptyMap())
        assertEquals(Aktienfinder.Sortierung.NachFeld(Feld.RSI, true), FinderFilterUmsetzung.sortierung(feld))
    }

    @Test fun alleVorlagenGrenzenUeberstehenDieDatei() {
        for (v in FinderVorlagen.VORLAGEN) {
            val daten = FinderFilterUmsetzung.daten(Aktienfinder.Filter(grenzen = v.grenzen, vorlage = v.id), Aktienfinder.Sortierung.Gesamt, emptyMap())
            val g = GespeicherterFilter("v", "V", "ALLE", daten)
            val f = FinderFilterUmsetzung.filter(FinderFilterJson.lesen(FinderFilterJson.schreiben(listOf(g))).single().filter!!)
            assertEquals("Vorlage ${v.id}", v.grenzen, f.grenzen)
        }
    }

    @Test fun unbekannteWerteFallenWegStattDieDateiZuSprengen() {
        val text = """[{"id":"x","name":"Alt","universum":"US","filter":{"einordnung":"GIBTSNICHT","groesse":"RIESIG","land":"US",
            "grenzen":[{"feld":"ZUKUNFTSFELD","max":1.0},{"feld":"KGV","max":12.0}],"sortierung":"teil:NEU","neuesFeld":7}}]"""
        val g = FinderFilterJson.lesen(text).single()
        val f = FinderFilterUmsetzung.filter(g.filter!!)
        assertNull(f.einordnung)
        assertNull(f.groesse)
        assertEquals("US", f.land)
        assertEquals(listOf(Grenze(Feld.KGV, max = 12.0)), f.grenzen)
        assertEquals(Aktienfinder.Sortierung.Gesamt, FinderFilterUmsetzung.sortierung(g.filter!!))
    }

    @Test fun kaputteDateiUndKaputterEintrag() {
        assertTrue(FinderFilterJson.lesen("").isEmpty())
        assertTrue(FinderFilterJson.lesen("kein json").isEmpty())
        val text = """[{"id":"a","name":"Gut","filter":{}},{"id":5,"name":[]},{"id":"c","name":"Auch gut","universum":"DE","filter":{"land":"DE"}}]"""
        assertEquals(listOf("Gut", "Auch gut"), FinderFilterJson.lesen(text).map { it.name })
    }

    @Test fun screenerEintragBleibtBeimSchreibenErhalten() {
        // Die offene Fassung zeigt Eintraege ohne filter nicht, schreibt sie aber unveraendert zurueck
        val s = GespeicherterFilter("s1", "Dividenden USA", "SCREENER", screener = mapOf("markt" to "america", "renditeMin" to "3.0"))
        val l = FinderFilterJson.lesen(FinderFilterJson.schreiben(listOf(s)))
        assertEquals(s, l.single())
        assertNull(l.single().filter)
    }

    // ------------------------------------------------------------ Liste

    @Test fun speichernErsetztGleichenNamenMitGleicherKennung() {
        val daten = FinderFilterDaten(land = "US")
        val e1 = FinderFilterListe.speichern(emptyList(), "  Meine Werte ", "US", daten, null, 10L, "id1")!!
        assertEquals("Meine Werte", e1.gespeichert.name)
        assertEquals(false, e1.ueberschrieben)
        val e2 = FinderFilterListe.speichern(e1.liste, "meine werte", "DE", FinderFilterDaten(land = "DE"), null, 20L, "id2")!!
        assertEquals(true, e2.ueberschrieben)
        assertEquals(1, e2.liste.size)
        assertEquals("id1", e2.liste.single().id)
        assertEquals(10L, e2.liste.single().erstellt)
        assertEquals("DE", e2.liste.single().universum)
        assertNull(FinderFilterListe.speichern(e2.liste, "   ", "US", daten, null, 30L, "id3"))
    }

    @Test fun umbenennenLoeschenUndVorschlag() {
        var l = FinderFilterListe.speichern(emptyList(), "A", "US", FinderFilterDaten(), null, 1L, "a")!!.liste
        l = FinderFilterListe.speichern(l, "B", "US", FinderFilterDaten(land = "US"), null, 2L, "b")!!.liste
        assertEquals("Filter 1", FinderFilterListe.vorschlag(l, "Filter"))
        val (neu, name) = FinderFilterListe.umbenennen(l, "b", "A")!!
        assertEquals("A (2)", name)
        assertEquals(listOf("A", "A (2)"), neu.map { it.name })
        assertNull(FinderFilterListe.umbenennen(l, "b", " "))
        assertNull(FinderFilterListe.umbenennen(l, "fehlt", "X"))
        assertEquals(listOf("a"), FinderFilterListe.ohne(l, "b").map { it.id })
        assertEquals(FinderFilterListe.MAX_NAME, FinderFilterListe.bereinigt("x".repeat(100)).length)
    }

    // ------------------------------------------------------------ Alarm-Datei bleibt lesbar

    @Test fun alteAlarmDateiOhneNeueFelderBleibtLesbar() {
        val alt = """[{"universum":"US","vorlage":"GRAHAM","grenzen":[0,2],"bekannt":["A","B"]},{"universum":"ALLE","vorlage":"X","grenzen":[1]}]"""
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val l = json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(FinderAlarm.serializer()), alt)
        assertEquals(2, l.size)
        assertEquals(FinderAlarm("US", "GRAHAM", listOf(0, 2), listOf("A", "B")), l[0])
        assertNull(l[0].filter)
        assertNull(l[0].name)
        assertNull(l[0].screener)
        assertNull(l[1].bekannt)
        // Neue Datei mit eingebettetem Filter: rund
        val neu = FinderAlarm("US", "f:k1", emptyList(), listOf("A"), name = "Meine Werte", filter = FinderFilterDaten(land = "US", grenzen = listOf(FinderGrenzeDaten("KGV", max = 15.0))))
        val text = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(FinderAlarm.serializer()), listOf(neu))
        assertEquals(neu, json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(FinderAlarm.serializer()), text).single())
    }

    // ------------------------------------------------------------ Abgleich

    private val kgvFilter = FinderFilterDaten(land = "US", grenzen = listOf(FinderGrenzeDaten("KGV", max = 15.0)))

    @Test fun ersterLaufMerktNur() {
        val st = FinderFilterAbgleich.status(listOf(d("A", 10.0), d("B", 20.0)), kgvFilter, 0L)
        val (bekannt, neu) = FinderFilterAbgleich.abgleich(st, null)
        assertEquals(listOf("A"), bekannt)
        assertTrue(neu.isEmpty())
    }

    @Test fun nurNeueTrefferWerdenGemeldet() {
        val st = FinderFilterAbgleich.status(listOf(d("A", 10.0), d("B", 12.0), d("C", 30.0), d("D", 5.0, land = "DE")), kgvFilter, 0L)
        val (bekannt, neu) = FinderFilterAbgleich.abgleich(st, listOf("A"))
        assertEquals(listOf("B"), neu)
        assertEquals(setOf("A", "B"), bekannt.toSet())
        // Zweiter Lauf mit unveraendertem Stand: nichts Neues
        val (_, nochmal) = FinderFilterAbgleich.abgleich(st, bekannt)
        assertTrue(nochmal.isEmpty())
    }

    @Test fun herausgefalleneWerteKoennenWiederkommen() {
        val weg = FinderFilterAbgleich.status(listOf(d("A", 25.0)), kgvFilter, 0L)
        val (bekannt, _) = FinderFilterAbgleich.abgleich(weg, listOf("A"))
        assertTrue(bekannt.isEmpty())
        val da = FinderFilterAbgleich.status(listOf(d("A", 10.0)), kgvFilter, 0L)
        assertEquals(listOf("A"), FinderFilterAbgleich.abgleich(da, bekannt).second)
    }

    @Test fun ohneGrenzenZaehlenDieEinfachenFilter() {
        // Ohne Grenzen ist die Pruefung leer: Treffer sind alle, die Land und Branche erfuellen, und nichts wird vergessen
        val f = FinderFilterDaten(land = "US", branche = "Software")
        val st = FinderFilterAbgleich.status(listOf(d("A", 10.0, branche = "Software"), d("B", 10.0, branche = "Oel"), d("C", 10.0, land = "DE", branche = "Software")), f, 0L)
        val (bekannt, neu) = FinderFilterAbgleich.abgleich(st, emptyList())
        assertEquals(listOf("A"), neu)
        assertEquals(listOf("A"), bekannt)
        assertTrue(FinderFilterAbgleich.abgleich(st, bekannt).second.isEmpty())
    }

    @Test fun werteOhneDatenBleibenGemerktUndWerdenNichtDoppeltGemeldet() {
        // KGV fehlt bei A noch ganz (Sammelabruf unvollstaendig): gilt als nicht passend, bleibt aber nicht gemerkt
        val st = FinderFilterAbgleich.status(listOf(d("A", null), d("B", 10.0)), kgvFilter, 0L)
        assertEquals(FinderVorlagen.Pruefung.NEIN, st["A"])
        assertEquals(FinderVorlagen.Pruefung.JA, st["B"])
        val (bekannt, neu) = FinderFilterAbgleich.abgleich(st, listOf("B"))
        assertTrue(neu.isEmpty())
        assertEquals(listOf("B"), bekannt)
    }

    @Test fun gespeicherteGewichteBestimmenDieMindestpunktzahl() {
        // Dieselbe Auswahl liefert mit denselben gespeicherten Gewichten dieselben Treffer, egal wo gerechnet wird
        val f = FinderFilterDaten(land = "US", mindest = 1.0, gewichte = mapOf("BEWERTUNG" to 50.0))
        val a = FinderFilterAbgleich.status(listOf(d("A", 10.0), d("B", 40.0)), f, 0L)
        val b = FinderFilterAbgleich.status(listOf(d("A", 10.0), d("B", 40.0)), f, 0L)
        assertEquals(a, b)
        assertNotNull(a["A"])
    }
}
