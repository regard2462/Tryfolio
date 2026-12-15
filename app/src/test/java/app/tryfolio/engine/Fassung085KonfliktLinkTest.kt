package app.tryfolio.engine

import app.tryfolio.engine.KonfliktArtikel.Stand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// [0.85] Reiner Offline-Test (kein Netz!) fuer die Zuordnung von Konflikten zu Wikipedia-Artikeln: Auswerten der API-Antworten
// (feste JSON-Beispiele nach dem Aufbau der MediaWiki-API, formatversion=2), Sprachwahl, Zuordnung neuer Konflikte, Adressen,
// Kuerzen der Einleitung und Zwischenspeicher.
class Fassung085KonfliktLinkTest {

    // Suche im englischen Wikipedia, Seiten in anderer Reihenfolge als der Rang (index)
    private val suche = """
        {"batchcomplete":true,"continue":{"gsroffset":5,"continue":"gsroffset||"},"query":{"pages":[
        {"pageid":448193,"ns":0,"title":"Cabo Delgado Province","index":4,"extract":"Cabo Delgado is the northernmost province of Mozambique.","fullurl":"https://en.wikipedia.org/wiki/Cabo_Delgado_Province","langlinks":[{"lang":"de","title":"Provinz Cabo Delgado"}]},
        {"pageid":3726172,"ns":0,"title":"Palma, Mozambique","index":5,"extract":"Palma is a town on the northeast coast of Mozambique.","fullurl":"https://en.wikipedia.org/wiki/Palma,_Mozambique","langlinks":[{"lang":"de","title":"Palma (Mosambik)"}]},
        {"pageid":56119804,"ns":0,"title":"Insurgency in Cabo Delgado","index":1,"extract":"The insurgency in Cabo Delgado is an ongoing Islamist insurgency in Cabo Delgado Province, Mozambique, by militants who pledged allegiance to the Islamic State.","fullurl":"https://en.wikipedia.org/wiki/Insurgency_in_Cabo_Delgado"}
        ]}}
    """.trimIndent()

    // Zwei deutsche Seiten: eine vorhanden, eine fehlt (missing, die API liefert trotzdem eine Adresse)
    private val deutsch = """
        {"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,"from":"Krieg_im_Sudan_(seit_2023)","to":"Krieg im Sudan (seit 2023)"}],"pages":[
        {"title":"Gibtesnicht Xyz","missing":true,"fullurl":"https://de.wikipedia.org/wiki/Gibtesnicht_Xyz"},
        {"pageid":1,"ns":0,"title":"Krieg im Sudan (seit 2023)","extract":"Seit Mitte April 2023 kämpfen im Sudan rivalisierende Fraktionen des Militärs.\nDie Kämpfe begannen in Khartum.","fullurl":"https://de.wikipedia.org/wiki/Krieg_im_Sudan_(seit_2023)"}
        ]}}
    """.trimIndent()

    private val fehlend = """{"batchcomplete":true,"query":{"pages":[{"title":"Insurgency in Cabo Delgado","missing":true,"fullurl":"https://de.wikipedia.org/wiki/Insurgency_in_Cabo_Delgado"}]}}"""

    private val mehrdeutig = """
        {"query":{"pages":[{"pageid":5,"ns":0,"title":"Kongokrieg","extract":"Kongokrieg steht für mehrere Kriege.","fullurl":"https://de.wikipedia.org/wiki/Kongokrieg","pageprops":{"disambiguation":""}}]}}
    """.trimIndent()

    private val umgeleitet = """
        {"query":{"redirects":[{"from":"Ukraine war","to":"Russo-Ukrainian war"}],"pages":[{"pageid":9,"ns":0,"title":"Russo-Ukrainian war","extract":"The Russo-Ukrainian war began in February 2014.","fullurl":"https://en.wikipedia.org/wiki/Russo-Ukrainian_war","langlinks":[{"lang":"de","title":"Russisch-Ukrainischer Krieg"}]}]}}
    """.trimIndent()

    // ------------------------------------------------------------ Auswerten der Antworten

    @Test
    fun suchtreffer_sortiert_nach_rang_mit_deutschem_sprachlink() {
        val seiten = requireNotNull(KonfliktArtikel.parseSeiten(suche))
        assertEquals(listOf("Insurgency in Cabo Delgado", "Cabo Delgado Province", "Palma, Mozambique"), seiten.map { it.titel })
        assertNull(seiten[0].deTitel)
        assertEquals("Provinz Cabo Delgado", seiten[1].deTitel)
        assertEquals("Palma (Mosambik)", seiten[2].deTitel)
        assertTrue(seiten.all { it.vorhanden && !it.mehrdeutig })
    }

    @Test
    fun fehlende_seite_wird_erkannt_und_vorhandene_liefert_einleitung() {
        val seiten = requireNotNull(KonfliktArtikel.parseSeiten(deutsch))
        val fehlt = seiten.first { it.titel == "Gibtesnicht Xyz" }
        assertFalse(fehlt.vorhanden)
        val da = seiten.first { it.titel.startsWith("Krieg im Sudan") }
        assertTrue(da.vorhanden)
        assertTrue(da.auszug.contains("\n"))
        val artikel = KonfliktArtikel.artikelAus("de", da)
        assertEquals("https://de.wikipedia.org/wiki/Krieg_im_Sudan_(seit_2023)", artikel.url)
        assertEquals(da.auszug.replace("\n", "\n\n"), artikel.auszug)
    }

    @Test
    fun ungueltige_antworten_sind_unbekannt_nie_fehlend() {
        assertNull(KonfliktArtikel.parseSeiten(""))
        assertNull(KonfliktArtikel.parseSeiten("<html>Fehler</html>"))
        assertNull(KonfliktArtikel.parseSeiten("""{"error":{"code":"ratelimited","info":"zu viele Abrufe"}}"""))
        assertEquals(Stand.UNBEKANNT, KonfliktArtikel.pruefung("de", null).stand)
        assertEquals(Stand.UNBEKANNT, KonfliktArtikel.pruefung("de", emptyList()).stand)
        assertEquals(Stand.UNBEKANNT, KonfliktArtikel.pruefung("de", KonfliktArtikel.parseSeiten("""{"query":{"pages":[]}}""")).stand)
    }

    @Test
    fun pruefung_unterscheidet_vorhanden_und_fehlend() {
        val fehlt = KonfliktArtikel.pruefung("de", KonfliktArtikel.parseSeiten(fehlend))
        assertEquals(Stand.FEHLT, fehlt.stand)
        assertNull(fehlt.artikel)
        val da = KonfliktArtikel.pruefung("en", KonfliktArtikel.parseSeiten(umgeleitet))
        assertEquals(Stand.DA, da.stand)
        // Titel nach der Umleitung, nicht der angefragte
        assertEquals("Russo-Ukrainian war", da.artikel?.titel)
        assertEquals("https://en.wikipedia.org/wiki/Russo-Ukrainian_war", da.artikel?.url)
    }

    @Test
    fun begriffsklaerung_liefert_keinen_text() {
        val s = requireNotNull(KonfliktArtikel.parseSeiten(mehrdeutig)).single()
        assertTrue(s.mehrdeutig)
        assertEquals("", KonfliktArtikel.artikelAus("de", s).auszug)
        // und gilt nie als Treffer fuer einen neuen Konflikt
        assertNull(KonfliktArtikel.besterTreffer("Government of DR Congo (Zaire)|M23", listOf(s)))
    }

    @Test
    fun adresse_ohne_fullurl_wird_aus_dem_titel_gebaut() {
        val s = KonfliktArtikel.Seite("Krieg im Sudan (seit 2023)", true, "Text", "", null, false, 1)
        assertEquals("https://de.wikipedia.org/wiki/Krieg_im_Sudan_%28seit_2023%29", KonfliktArtikel.artikelAus("de", s).url)
        // fremde Adresse in fullurl wird nicht uebernommen
        val f = KonfliktArtikel.Seite("Titel", true, "", "https://example.org/wiki/Titel", null, false, 1)
        assertEquals("https://en.wikipedia.org/wiki/Titel", KonfliktArtikel.artikelAus("en", f).url)
    }

    // ------------------------------------------------------------ Sprachwahl

    private fun da(sprache: String) = KonfliktArtikel.Pruefung(Stand.DA, KonfliktArtikel.Artikel(sprache, "T-$sprache", "https://$sprache.wikipedia.org/wiki/T", "Text $sprache"))
    private val fehlt = KonfliktArtikel.Pruefung(Stand.FEHLT)
    private val unbekannt = KonfliktArtikel.Pruefung(Stand.UNBEKANNT)

    @Test
    fun deutsch_zuerst_englisch_nur_ohne_deutschen_artikel() {
        assertEquals("de", KonfliktArtikel.waehle(true, da("de"), da("en")).artikel?.sprache)
        assertEquals("en", KonfliktArtikel.waehle(true, fehlt, da("en")).artikel?.sprache)
        assertTrue(KonfliktArtikel.waehle(true, fehlt, da("en")).endgueltig)
        // nicht abgefragt (null) wird nicht gebraucht, wenn der deutsche da ist
        assertEquals("de", KonfliktArtikel.waehle(true, da("de"), null).artikel?.sprache)
    }

    @Test
    fun systemsprache_englisch_gibt_englisch_deutsch_nur_ohne_englischen() {
        assertEquals("en", KonfliktArtikel.waehle(false, da("de"), da("en")).artikel?.sprache)
        assertEquals("en", KonfliktArtikel.waehle(false, null, da("en")).artikel?.sprache)
        assertEquals("de", KonfliktArtikel.waehle(false, da("de"), fehlt).artikel?.sprache)
    }

    @Test
    fun ohne_antwort_kein_rueckfall_und_nichts_speichern() {
        // deutscher Abruf ohne Antwort: nicht auf englisch ausweichen als waere "fehlt" bestaetigt
        val w = KonfliktArtikel.waehle(true, unbekannt, da("en"))
        assertFalse(w.endgueltig)
        val ohne = KonfliktArtikel.waehle(true, unbekannt, null)
        assertNull(ohne.artikel)
        assertFalse(ohne.endgueltig)
        // deutsch fehlt bestaetigt, englisch ohne Antwort
        val halb = KonfliktArtikel.waehle(true, fehlt, unbekannt)
        assertNull(halb.artikel)
        assertFalse(halb.endgueltig)
    }

    @Test
    fun beide_fehlen_ist_ein_endgueltiges_nichts() {
        val w = KonfliktArtikel.waehle(true, fehlt, fehlt)
        assertNull(w.artikel)
        assertTrue(w.endgueltig)
    }

    // ------------------------------------------------------------ Adressen und Titel

    @Test
    fun titel_aus_kuratierten_slugs_werden_entkodiert() {
        assertEquals("Bürgerkrieg in Myanmar seit 2021", KonfliktArtikel.titelAusSlug("B%C3%BCrgerkrieg_in_Myanmar_seit_2021"))
        assertEquals("CPP–NPA–NDF rebellion", KonfliktArtikel.titelAusSlug("CPP%E2%80%93NPA%E2%80%93NDF_rebellion"))
        assertEquals("Jama'at Nusrat al-Islam wal-Muslimin", KonfliktArtikel.titelAusSlug("Jama'at_Nusrat_al-Islam_wal-Muslimin"))
        assertEquals("Kashmir conflict", KonfliktArtikel.titelAusSlug("Kashmir_conflict"))
    }

    @Test
    fun alle_kuratierten_titel_sind_entkodiert_und_en_vorhanden() {
        val ucdp = ladeUcdpStand()
        val schluessel = ucdp.nachLand.values.flatten().map { it.seiteA + "|" + it.seiteB }.distinct().filter { KonfliktWiki.hatKuratiertenLink(it) }
        assertTrue("kuratierte Konflikte erwartet", schluessel.size >= 50)
        for (k in schluessel) {
            val en = KonfliktWiki.kuratiertEn(k)
            assertNotNull("en-Titel fehlt: $k", en)
            assertFalse("en-Titel nicht entkodiert: $en", en!!.contains('%') || en.contains('_'))
            val de = KonfliktWiki.kuratiertDe(k)
            if (de != null) assertFalse("de-Titel nicht entkodiert: $de", de.contains('%') || de.contains('_'))
        }
        // ohne deutschen Artikel steht null, nie ein geratener Titel
        assertNull(KonfliktWiki.kuratiertDe("Government of Nigeria|IPOB"))
        assertEquals("Insurgency in Southeastern Nigeria", KonfliktWiki.kuratiertEn("Government of Nigeria|IPOB"))
        assertNull(KonfliktWiki.kuratiertEn("Government of Fantasialand|Rebellen"))
    }

    @Test
    fun api_adressen_kodieren_den_titel_einmal() {
        val u = KonfliktArtikel.titelUrl("de", "Bürgerkrieg in Myanmar seit 2021")
        assertTrue(u.startsWith("https://de.wikipedia.org/w/api.php?action=query&format=json&formatversion=2"))
        assertTrue(u.contains("redirects=1"))
        assertTrue(u.contains("prop=extracts|info|pageprops|langlinks"))
        assertTrue(u.endsWith("&titles=B%C3%BCrgerkrieg+in+Myanmar+seit+2021"))
        val s = KonfliktArtikel.suchUrl("Mozambique Islamic State conflict")
        assertTrue(s.startsWith("https://en.wikipedia.org/w/api.php?"))
        assertTrue(s.contains("generator=search"))
        assertTrue(s.contains("gsrsearch=Mozambique+Islamic+State+conflict"))
        assertTrue(s.contains("gsrlimit=5"))
        // keine E-Mail, kein Name, kein Pfad in der Adresse
        assertFalse(u.contains("@") || s.contains("@"))
    }

    @Test
    fun titel_aus_adresse_der_liste() {
        assertEquals("Insurgency in Cabo Delgado", KonfliktArtikel.titelAusAdresse("https://en.wikipedia.org/wiki/Insurgency_in_Cabo_Delgado"))
        assertEquals("Bürgerkrieg in Myanmar", KonfliktArtikel.titelAusAdresse("https://de.wikipedia.org/wiki/B%C3%BCrgerkrieg_in_Myanmar#Verlauf"))
        assertNull(KonfliktArtikel.titelAusAdresse("https://en.wikipedia.org/wiki/Category:Wars"))
        assertNull(KonfliktArtikel.titelAusAdresse("https://example.org/"))
    }

    // ------------------------------------------------------------ Zuordnung neuer Konflikte

    @Test
    fun staat_gegen_gruppe_nimmt_den_konfliktartikel_mit_land_in_der_einleitung() {
        val seiten = requireNotNull(KonfliktArtikel.parseSeiten(suche))
        // Titel ohne Land, Einleitung nennt Mosambik und den Islamischen Staat: passt
        val b = KonfliktArtikel.besterTreffer("Government of Mozambique|IS", seiten)
        assertEquals("Insurgency in Cabo Delgado", b?.titel)
        // Provinz und Ort sind keine Konflikte
        assertNull(KonfliktArtikel.besterTreffer("Government of Mozambique|IS", seiten.filter { it.titel != "Insurgency in Cabo Delgado" }))
    }

    @Test
    fun gruppe_muss_genannt_sein_sonst_kein_link() {
        val seiten = requireNotNull(KonfliktArtikel.parseSeiten(suche))
        // Die Einleitung nennt keine Naparama: nichts bestaetigt, der feste Suchlink bleibt
        assertNull(KonfliktArtikel.besterTreffer("Government of Mozambique|Naparama", seiten))
        // Kuerzel mit zwei Buchstaben ohne bekannten Namen belegen nichts
        assertNull(KonfliktArtikel.besterTreffer("Government of Mozambique|XY", seiten))
    }

    @Test
    fun zwei_staaten_muessen_beide_im_titel_stehen() {
        val z = KonfliktArtikel.zerlege("Government of Cambodia (Kampuchea)|Government of Thailand")
        assertNotNull(KonfliktArtikel.bewerte(z, "Cambodian–Thai border dispute"))
        assertNull(KonfliktArtikel.bewerte(z, "Cambodian civil conflict"))
        // Der Staat in der Einleitung genuegt bei zwei Staaten nicht
        assertNull(KonfliktArtikel.bewerte(z, "Border dispute", "Cambodia and Thailand dispute a border."))
    }

    @Test
    fun titel_ohne_konfliktwort_und_listen_zaehlen_nicht() {
        val z = KonfliktArtikel.zerlege("Government of Haiti|Viv Ansanm")
        assertNull(KonfliktArtikel.bewerte(z, "Haiti", "Viv Ansanm is a coalition of gangs in Haiti."))
        assertNull(KonfliktArtikel.bewerte(z, "List of conflicts in Haiti", "Viv Ansanm"))
        assertNull(KonfliktArtikel.bewerte(z, "Timeline of the Haitian conflict", "Viv Ansanm"))
        assertNotNull(KonfliktArtikel.bewerte(z, "Haitian conflict", "Viv Ansanm fights the government of Haiti."))
    }

    @Test
    fun einzelereignisse_eines_jahres_sind_nicht_der_konfliktartikel() {
        val z = KonfliktArtikel.zerlege("Government of Mali|FLA")
        val text = "Mali conflict with the FLA."
        assertNull(KonfliktArtikel.bewerte(z, "2026 Mali offensives", text))
        assertNull(KonfliktArtikel.bewerte(z, "Battle of Anefis (2026) conflict", text))
        assertNotNull(KonfliktArtikel.bewerte(z, "Mali War", text))
    }

    @Test
    fun gleichstand_entscheidet_der_rang() {
        val a = KonfliktArtikel.Seite("Mali War", true, "Mali war with JNIM and the Islamic State.", "", null, false, 2)
        val b = KonfliktArtikel.Seite("Mali conflict", true, "Mali conflict with JNIM and the Islamic State.", "", null, false, 1)
        assertEquals("Mali conflict", KonfliktArtikel.besterTreffer("Government of Mali|JNIM", listOf(a, b))?.titel)
    }

    @Test
    fun suchbegriffe_hoechstens_zwei_ohne_namen_oder_pfade() {
        assertEquals(listOf("Nigeria IPOB conflict", "Nigeria conflict"), KonfliktArtikel.suchbegriffe("Government of Nigeria|IPOB"))
        assertEquals(listOf("Pakistan HGB IMP conflict", "Pakistan conflict"), KonfliktArtikel.suchbegriffe("Government of Pakistan|HGB, IMP, TTP"))
        assertEquals(listOf("Mozambique Islamic State conflict", "Mozambique conflict"), KonfliktArtikel.suchbegriffe("Government of Mozambique|IS"))
        assertEquals(listOf("Cambodia Thailand conflict"), KonfliktArtikel.suchbegriffe("Government of Cambodia (Kampuchea)|Government of Thailand"))
        assertEquals(listOf("United Kingdom Yemen conflict"), KonfliktArtikel.suchbegriffe("Government of United Kingdom, Government of United States of America|Government of Yemen (North Yemen)"))
    }

    @Test
    fun treffer_aus_der_liste_laufender_konflikte() {
        val liste = listOf(
            KonfliktWiki.Eintrag("Insurgency in Cabo Delgado", url = "https://en.wikipedia.org/wiki/Insurgency_in_Cabo_Delgado", sprache = "en"),
            KonfliktWiki.Eintrag("Haitian conflict", url = "https://en.wikipedia.org/wiki/Haitian_conflict", sprache = "en"),
        )
        // Die Gruppe steht im Listentitel nicht: kein Treffer ohne Einleitung
        assertNull(KonfliktArtikel.besterEintrag("Government of Mozambique|IS", liste))
        assertNull(KonfliktArtikel.besterEintrag("Government of Haiti|Viv Ansanm", liste))
        // Staat gegen Staat steht im Titel
        val staaten = listOf(KonfliktWiki.Eintrag("Cambodian–Thai border dispute", url = "https://en.wikipedia.org/wiki/Cambodian%E2%80%93Thai_border_dispute", sprache = "en"))
        assertEquals("Cambodian–Thai border dispute", KonfliktArtikel.besterEintrag("Government of Cambodia (Kampuchea)|Government of Thailand", staaten)?.name)
    }

    // ------------------------------------------------------------ Einleitung kuerzen

    @Test
    fun kurze_einleitung_bleibt_wie_geliefert() {
        assertEquals("Ein Satz.", KonfliktArtikel.kuerzeEinleitung("Ein Satz."))
        assertEquals("Erster Absatz.\n\nZweiter Absatz.", KonfliktArtikel.kuerzeEinleitung("Erster Absatz.\r\n\nZweiter Absatz.\n"))
        assertEquals("", KonfliktArtikel.kuerzeEinleitung("  \n "))
    }

    @Test
    fun lange_einleitung_endet_am_absatz_oder_satzende() {
        val satz = "Das ist ein Satz mit genug Worten, damit der Absatz lang wird. "
        val absatz1 = satz.repeat(8).trim()
        val absatz2 = satz.repeat(8).trim()
        val zwei = KonfliktArtikel.kuerzeEinleitung(absatz1 + "\n" + absatz2)
        // Der zweite Absatz passt nicht mehr: nur der erste bleibt, unveraendert
        assertEquals(absatz1, zwei)
        val lang = satz.repeat(30).trim()
        val gekuerzt = KonfliktArtikel.kuerzeEinleitung(lang)
        assertTrue(gekuerzt.length <= KonfliktArtikel.MAX_ZEICHEN)
        assertTrue(gekuerzt.endsWith("."))
        assertTrue(lang.startsWith(gekuerzt))
        assertFalse(gekuerzt.contains("…"))
    }

    @Test
    fun kuerzen_trennt_nicht_nach_einzelnem_grossbuchstaben() {
        // Satzende nach "Gen." zaehlt, nach dem einzelnen Buchstaben "J." nicht
        val k = KonfliktArtikel.kuerzeEinleitung("x".repeat(250) + " Gen. J. " + "z".repeat(900))
        assertTrue(k.endsWith("Gen."))
        assertFalse(k.endsWith("J."))
    }

    // ------------------------------------------------------------ Zwischenspeicher

    @Test
    fun speicher_haelt_24_stunden_auch_ohne_artikel() {
        val key = "Government of Testland|Testgruppe-" + System.nanoTime()
        val t0 = 1_700_000_000_000L
        assertNull(KonfliktArtikel.gemerkt(key, true, t0))
        val artikel = KonfliktArtikel.Artikel("de", "Titel", "https://de.wikipedia.org/wiki/Titel", "Text")
        KonfliktArtikel.merken(key, true, artikel, t0)
        KonfliktArtikel.merken(key, false, null, t0)
        assertEquals("Titel", KonfliktArtikel.gemerkt(key, true, t0 + 1_000L)?.artikel?.titel)
        // bestaetigtes Nichts ist ein Ergebnis, kein Fehlen im Speicher
        val leer = KonfliktArtikel.gemerkt(key, false, t0 + 1_000L)
        assertNotNull(leer)
        assertNull(leer?.artikel)
        // nach 24 Stunden verfallen beide
        assertNull(KonfliktArtikel.gemerkt(key, true, t0 + KonfliktArtikel.GUELTIG_MS))
        assertNull(KonfliktArtikel.gemerkt(key, false, t0 + KonfliktArtikel.GUELTIG_MS + 1))
        // Zeit vor dem Speichern (Uhr zurueckgestellt) zaehlt nicht
        assertNull(KonfliktArtikel.gemerkt(key, true, t0 - 1))
    }

    @Test
    fun speicher_wird_gesichert_und_wieder_eingelesen() {
        val key = "Government of Testland|Sicherung-" + System.nanoTime()
        val jetzt = System.currentTimeMillis()
        KonfliktArtikel.merken(key, true, KonfliktArtikel.Artikel("en", "T", "https://en.wikipedia.org/wiki/T", "A"), jetzt)
        assertEquals("https://en.wikipedia.org/wiki/T", KonfliktArtikel.gemerkteAdresse(key, true))
        val daten = KonfliktArtikel.momentaufnahme(jetzt)
        assertTrue(daten.containsKey("de|$key"))
        // Alte Eintraege kommen nicht in die Sicherung
        assertTrue(KonfliktArtikel.momentaufnahme(jetzt + KonfliktArtikel.GUELTIG_MS + 1).none { it.key == "de|$key" })
    }

    // ------------------------------------------------------------ Hilfen

    private fun ladeUcdpStand(): Konflikte.Stand {
        val kandidaten = listOf(
            File("src/main/assets/globus/konflikte.json"),
            File("app/src/main/assets/globus/konflikte.json"),
            File("../app/src/main/assets/globus/konflikte.json"),
        )
        val datei = kandidaten.firstOrNull { it.isFile }
            ?: error("assets/globus/konflikte.json nicht gefunden (cwd=${File(".").absolutePath})")
        return requireNotNull(Konflikte.lesen(datei.readText(Charsets.UTF_8)))
    }
}
