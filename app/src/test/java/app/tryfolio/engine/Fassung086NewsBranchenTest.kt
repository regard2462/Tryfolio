package app.tryfolio.engine

import app.tryfolio.engine.NewsBranchen.Wert
import app.tryfolio.i18n.NewsBranchenTexte
import app.tryfolio.market.BrancheNachrichten
import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Fassung 0.86: Nachrichten nach Branche oder Thema. Alle Namen und Schlagzeilen sind erfunden.
class Fassung086NewsBranchenTest {

    private val werte = NewsBranchen.Werte(
        listOf(
            Wert("NRDL", "Nordlichtwerke", "OEL_GAS"),
            Wert("SEEB", "Seewind Kreditbank", "BANKEN"),
            Wert("KPFR", "Kupferberg Metalle", "BERGBAU"),
            Wert("FSLR", "Lichtstrom Systems", ""),
            Wert("TALF", "Talfahrt Reisen", "GASTGEWERBE"),
            Wert("TGT", "Target", "EINZELHANDEL"),
            Wert("TKX", "thyssenkrupp", "MASCHINEN"),
            Wert("NWR", "Nordwind-Reederei", "VERKEHR"),
            Wert("SHP", "Seehafen.com", "VERKEHR"),
            Wert("BKT", "Brand'sche Kreditbank", "BANKEN"),
            Wert("ELM", "Lindner & Söhne's Metall", "BERGBAU"),
        ),
    )

    private fun themen(titel: String, text: String = "") = NewsBranchen.themen(titel, text, werte)

    private fun eintrag(titel: String, link: String, zeit: Long = 1_000_000L, text: String = "") =
        Rss.Eintrag(titel = titel, link = link, zeit = zeit, zusammenfassung = text, quelle = "Test", kategorien = setOf(Rss.Kategorie.UNTERNEHMEN))

    // ---- Aufbau der Liste

    @Test fun kennungenSindEindeutigUndPassenZuDenTrends() {
        val ids = NewsBranchen.THEMEN.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        // Jede Zeile der Trends hat ein Thema, jedes Thema mit Zeile zeigt auf sie
        for (e in TrendListe.EINTRAEGE) assertNotNull("Thema fuer Zeile ${e.id}", NewsBranchen.thema(e.id))
        for (t in NewsBranchen.THEMEN) if (t.trend != null) assertNotNull(t.id, TrendListe.eintrag(t.trend))
        for (t in NewsBranchen.THEMEN) if (t.trend == null) assertTrue("Name ${t.id}", t.de.isNotBlank() && t.en.isNotBlank())
        // Koerbe und Suchbegriffe sind da
        val koerbe = Themenkoerbe.KOERBE.map { it.schluessel }.toSet()
        for (t in NewsBranchen.THEMEN) {
            if (t.korb != null) assertTrue("Korb ${t.korb}", t.korb in koerbe)
            assertTrue(t.id, t.sucheDe.isNotBlank() && t.sucheEn.isNotBlank())
        }
    }

    @Test fun jederKorbHatEinThema() {
        for (k in Themenkoerbe.KOERBE) assertTrue("Korb ${k.schluessel}", NewsBranchen.THEMEN.any { it.korb == k.schluessel })
    }

    // ---- Zuordnung ueber Werte

    @Test fun zuordnungUeberWerteDerBranche() {
        assertTrue("oel" in themen("Nordlichtwerke hebt die Prognose an"))
        assertTrue("banken" in themen("Seewind Kreditbank streicht Stellen"))
        assertTrue("metalle" in themen("Kupferberg Metalle erweitert die Mine"))
        assertTrue("reisen" in themen("Talfahrt Reisen meldet volle Buchungen"))
    }

    @Test fun zuordnungUeberDenAktienkorb() {
        assertTrue("solar" in themen("Lichtstrom Systems meldet Rekordauftrag"))
    }

    @Test fun einWertOhneThemaGibtNichts() {
        assertTrue(themen("Eine Meldung ohne bekannten Namen und ohne Stichwort").isEmpty())
    }

    @Test fun werteKommenAusKorbOderBranche() {
        assertEquals(listOf("oel"), NewsBranchen.themenVon(Wert("NRDL", "Nordlichtwerke", "OEL_GAS")))
        assertTrue("solar" in NewsBranchen.themenVon(Wert("FSLR", "Lichtstrom Systems")))
        assertTrue(NewsBranchen.themenVon(Wert("XXXX", "Unbekannt", "")).isEmpty())
    }

    // ---- Zuordnung ueber Stichwoerter

    private fun hat(titel: String, id: String) = assertTrue("$id in: $titel", id in themen(titel))

    @Test fun stichwoerterDeutsch() {
        hat("Ölpreis steigt nach Entscheidung der Opec", "oel")
        hat("Rohöl und Erdgas werden teurer", "oel")
        hat("Ölkonzerne melden Rekordgewinne", "oel")
        hat("Banken zahlen höhere Dividenden", "banken")
        hat("Rüstungskonzerne profitieren vom neuen Etat", "ruestung")
        hat("Neue Halbleiter-Fabrik geplant", "halbleiter")
        hat("Solarmodule werden billiger", "solar")
        hat("Goldpreis erreicht neues Hoch", "goldminen")
        hat("Bitcoin fällt unter eine wichtige Marke", "krypto")
        hat("KI-Firmen bauen neue Rechenzentren", "ki")
        hat("Kupferpreis legt kräftig zu", "metalle")
        hat("Versicherer erwarten hohe Schäden", "versicherungen")
        hat("Immobilienmarkt bleibt schwach", "immobilien")
        hat("Neuer Impfstoff erhält die Zulassung", "pharma")
        hat("Wasserstoff soll die Industrie dekarbonisieren", "wasserstoff")
        hat("Autobauer senken die Preise für Elektroautos", "autos")
        hat("Fluggesellschaften stocken das Angebot auf", "reisen")
        hat("Reedereien melden volle Containerschiffe", "verkehr")
        hat("Hackerangriff legt den Konzern lahm", "cyber")
        hat("Raumfahrt: Neue Satelliten gestartet", "raumfahrt")
        hat("Quantencomputer erreicht neuen Rekord", "quanten")
        hat("Abnehmspritze treibt den Absatz", "abnehmen")
        hat("Windkraft wächst schneller als geplant", "energie")
        hat("Uran wird knapp, Kernkraftwerke werden gebaut", "kernenergie")
        hat("Neue Batteriezellen senken die Kosten", "batterie")
    }

    @Test fun stichwoerterEnglisch() {
        hat("Oil prices jump as OPEC cuts output", "oel")
        hat("Crude slides on demand worries", "oel")
        hat("Banks report higher lending profits", "banken")
        hat("Defense stocks rally on new budget", "ruestung")
        hat("Chipmakers warn of weaker demand", "halbleiter")
        hat("Solar installations hit a record", "solar")
        hat("Gold hits a record as the dollar slips", "goldminen")
        hat("Ethereum upgrade lifts crypto markets", "krypto")
        hat("AI spending lifts cloud providers", "ki")
        hat("Copper climbs as mines cut output", "metalle")
        hat("Insurers brace for storm claims", "versicherungen")
        hat("Housing market cools as mortgage rates rise", "immobilien")
        hat("FDA approves new cancer drug", "pharma")
        hat("Hydrogen projects get new funding", "wasserstoff")
        hat("Carmakers cut prices on electric vehicles", "autos")
        hat("Airlines add flights for the summer", "reisen")
        hat("Container rates jump as shipping routes change", "verkehr")
        hat("Ransomware attack hits a hospital group", "cyber")
        hat("Rocket launch puts new satellites in orbit", "raumfahrt")
        hat("Quantum computing start-up raises funds", "quanten")
        hat("Retailers report weak holiday sales", "einzelhandel")
        hat("Nuclear power plants get new reactors", "kernenergie")
    }

    // ---- Falschtreffer

    private fun hatNicht(titel: String, vararg ids: String) {
        val t = themen(titel)
        for (id in ids) assertFalse("$id nicht in: $titel (war $t)", id in t)
    }

    @Test fun keineFalschtreffer() {
        hatNicht("Ölgemälde des Malers erzielt hohen Preis bei der Versteigerung", "oel")
        hatNicht("Oil painting of the harbor sells for a record sum", "oel")
        hatNicht("Olive oil prices drop after a good harvest", "oel")
        hatNicht("Cooking oil recall in three states", "oel")
        hatNicht("Coconut oil sales soar", "oel")
        hatNicht("Parkbank wird saniert", "banken")
        hatNicht("The river bank collapsed after heavy rain", "banken")
        hatNicht("Potato chips maker raises prices", "halbleiter")
        hatNicht("Solaris liefert neue Busse aus", "solar")
        hatNicht("The solar system gets a new probe name", "solar")
        hatNicht("Olympic gold for the relay team", "goldminen")
        hatNicht("Goldman Sachs raises its forecast", "goldminen")
        hatNicht("Der Hafenmeister wird ausgezeichnet, die Mieten steigen weiter im Umland", "immobilien")
        hatNicht("Said sagt zu, Dubai kommt am Samstag", "ki")
        hatNicht("Retail investors buy the dip", "einzelhandel")
        hatNicht("Bitcoin mining rigs sold out", "metalle")
        hatNicht("Kryptographie in der Schule", "krypto")
        hatNicht("Ein Roman über Pharaonen und Pharmakologie-Studenten", "banken")
    }

    @Test fun wortgrenzen() {
        // "oil" in "boil", "AI" in "RAIN", "bank" in "embankment" zaehlen nicht
        hatNicht("Boil water notice for the whole town", "oel")
        hatNicht("Heavy RAIN expected on Friday", "ki")
        hatNicht("Embankment repairs finish early", "banken")
        hatNicht("Said Ali traveled to Paris", "ki")
    }

    // ---- Gross- und Kleinschreibung, gewoehnliche Woerter als Firmennamen

    @Test fun kuerzelBleibenGrossgeschrieben() {
        hatNicht("Ban Ki-moon besucht die Hauptstadt", "ki")
        hatNicht("Der ev. Kirchenkreis lädt ein", "autos")
        hatNicht("Ai Weiwei zeigt neue Arbeiten", "ki")
        hat("Neue KI-Chips für Rechenzentren", "ki")
        hat("Why AI stocks keep rising", "ki")
        hat("EVs gain share in Europe", "autos")
        hat("BTC steigt über 100.000 Dollar", "krypto")
    }

    @Test fun gewoehnlicheWoerterAlsFirmennamen() {
        hatNicht("The price target was raised for the whole sector", "einzelhandel")
        hat("Target opens new stores, shares rise", "einzelhandel")
        hat("Target Corp raises guidance for the year", "einzelhandel")
        // Ohne Firmenbezug und ohne Themenwort zaehlt der Name nicht
        hatNicht("Target als Ziel der Gespräche genannt", "einzelhandel")
    }

    @Test fun trennzeichenInNamenGeltenGleich() {
        hat("Nordwind-Reederei meldet volle Schiffe", "verkehr")
        hat("Nordwind Reederei meldet volle Schiffe", "verkehr")
        hat("Seehafen.com steigert den Umsatz", "verkehr")
        hat("Seehafen com steigert den Umsatz", "verkehr")
        hat("Brand'sche Kreditbank zahlt Dividende", "banken")
        hat("Brand’sche Kreditbank zahlt Dividende", "banken")
        // Wortgrenzen: ein Teil des Namens in einem anderen Wort zaehlt nicht
        hatNicht("Die Nordwindreederei-Fans feiern", "verkehr")
        hatNicht("Seehafenmeister com", "verkehr")
    }

    @Test fun branchenphaseVerweistAufEinThema() {
        for (r in Branchenphase.REGIONEN) for (e in r.liste) {
            val id = NewsBranchen.themaFuerBranche(e.symbol)
            if (id != null) assertNotNull(e.symbol, NewsBranchen.thema(id))
        }
        // Alle US-Branchen haben ein Thema, die Oel-ETFs aller Regionen zeigen auf Oel
        for (e in Branchenphase.USA) assertNotNull(e.symbol, NewsBranchen.themaFuerBranche(e.symbol))
        for (s in listOf("XLE", "EXH1.DE", "IXC", "XEG.TO", "1618.T")) assertEquals(s, "oel", NewsBranchen.themaFuerBranche(s))
        assertNull(NewsBranchen.themaFuerBranche("GIBTESNICHT"))
    }

    @Test fun kleinGeschriebeneKatalogNamen() {
        hat("Thyssenkrupp baut Stellen ab", "industrie")
        hat("thyssenkrupp meldet Auftragseingang", "industrie")
    }

    @Test fun schuerferIstNichtGleichFalsch() {
        hat("Bitcoin miners expand their farms", "krypto")
        hatNicht("Bitcoin miners expand their farms", "metalle")
        hatNicht("Kryptographie und Zahlentheorie für Anfänger", "krypto")
        hatNicht("Olive oil prices drop after a good harvest", "oel")
        hat("Gold miners rally as copper climbs", "metalle")
    }

    @Test fun gemeinsamerAnfangDerNamenMachtKeinThema() {
        // Nordlichtwerke gehoert zum Oel, ein Titel mit "Nordlicht" allein (anderer Wortstamm) nicht
        hatNicht("Das Nordlicht ist in dieser Nacht gut zu sehen", "oel")
    }

    // ---- Anriss

    @Test fun anrissZaehltErstAbZweiVerschiedenenWoertern() {
        assertFalse("oel" in themen("Markt aktuell", "Ein Händler sprach über den Ölpreis."))
        assertTrue("oel" in themen("Markt aktuell", "Der Ölpreis und das Erdgas bestimmen die Stimmung."))
        // Dasselbe Wort zweimal ist ein Wort
        assertFalse("oel" in themen("Markt aktuell", "Ölpreis hier, Ölpreis dort."))
    }

    // ---- Liste, Zaehlung, Duplikate

    @Test fun zaehlungMitDuplikaten() {
        val jetzt = 10_000_000_000L
        val liste = listOf(
            eintrag("Ölpreis steigt kräftig nach Opec-Beschluss", "https://a.example/1", jetzt),
            // gleiche Meldung aus einem zweiten Feed
            eintrag("Ölpreis steigt kräftig nach Opec-Beschluss", "https://b.example/9", jetzt - 1000).copy(quelle = "Zweiter Feed"),
            eintrag("Banken streichen die Dividende nicht", "https://a.example/2", jetzt),
            eintrag("Wetter am Wochenende wechselhaft", "https://a.example/3", jetzt),
        )
        val z = NewsBranchenListe.zaehlen(liste, werte)
        assertEquals(1, z["oel"])
        assertEquals(1, z["banken"])
        assertNull(z["quanten"])
    }

    @Test fun briefeUndBlogsZaehlenNichtWieUnterAlle() {
        val brief = Rss.Eintrag(titel = "Ölpreis im Rückblick", link = "https://c.example/1", zeit = 5L, kategorien = setOf(Rss.Kategorie.BRIEFE))
        assertEquals(0, NewsBranchenListe.zaehlen(listOf(brief), werte)["oel"] ?: 0)
    }

    @Test fun leeresThemaGibtKeineMeldungen() {
        val liste = listOf(eintrag("Ölpreis steigt", "https://a.example/1"), eintrag("Banken im Plus", "https://a.example/2"))
        assertTrue(NewsBranchenListe.eintraege(liste, "quanten", werte).isEmpty())
        assertEquals(1, NewsBranchenListe.eintraege(liste, "oel", werte).size)
        assertEquals("Keine Nachrichten zu Quanten", NewsBranchenTexte.t(true, "bn.leer", "Quanten"))
        assertEquals("No news about Quantum", NewsBranchenTexte.t(false, "bn.leer", "Quantum"))
    }

    @Test fun deutscheUndEnglischeTexteHabenDieselbenSchluessel() {
        for (k in listOf("bn.pille", "bn.titel", "bn.alle", "bn.zeile", "bn.leer")) {
            assertTrue(k, NewsBranchenTexte.t(true, k, "x") != k)
            assertTrue(k, NewsBranchenTexte.t(false, k, "x") != k)
        }
    }

    // ---- Abruf

    @Test fun abrufRegeln() {
        val jetzt = 100_000_000L
        assertTrue(BrancheNachrichten.darfHolen(jetzt, null, 0L))
        assertFalse("nach Fehler Pause", BrancheNachrichten.darfHolen(jetzt, jetzt - 1_000L, 0L))
        assertTrue(BrancheNachrichten.darfHolen(jetzt, jetzt - BrancheNachrichten.FEHLER_PAUSE_MS - 1, 0L))
        assertFalse("nach 403 oder 429 gesperrt", BrancheNachrichten.darfHolen(jetzt, null, jetzt + BrancheNachrichten.SPERRE_MS))
    }

    @Test fun abrufAdresseTraegtNurDieSuchbegriffe() {
        val a = BrancheNachrichten.adresse("oel", true)!!
        assertTrue(a.startsWith("https://news.google.com/rss/search?q="))
        assertTrue(a.contains("when%3A30d") || a.contains("when:30d"))
        assertFalse(a.contains("@"))
        assertNull(BrancheNachrichten.adresse("gibtesnicht", true))
    }
}
