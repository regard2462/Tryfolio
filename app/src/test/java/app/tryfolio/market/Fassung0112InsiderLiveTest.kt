package app.tryfolio.market

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// Insider- und Stimmrechtsquellen der Laender (Hauptabruf je Quelle, soweit die App mehrere Wege hat jeder einzeln). Ablauf und Schalter:
// KettenLiveBasis (tryfolio.live=insider). Aufgerufen wird der Code der App mit erfundenem Bezug: bekannte Grossunternehmen als Beispiel.
class Fassung0112InsiderLiveTest : KettenLiveBasis() {

    private val netz by lazy { InsiderQuellen.netz(api) }
    private val heute: LocalDate = LocalDate.now()

    private fun liste(n: Int, z: String, l: List<Any?>?): String {
        if (l.isNullOrEmpty()) throw Unplausibel("keine Zeilen")
        return "${l.size} $z"
    }

    @Test fun insider() {
        assumeTrue(aktiv("insider"))
        Browserkennung.secKontakt = ""
        // ---- USA: Nasdaq (zweiter Weg zu US-Insidern)
        probe("insider", "Nasdaq insider-trades AAPL (api.nasdaq.com)") {
            val a = api.anfrage(NasdaqInsider.adresse("AAPL"), mapOf("Accept" to "application/json, text/plain, */*"), max = 2_000_000)
            if (!a.ok) return@probe null
            val r = NasdaqInsider.lesen(a.text.orEmpty()) ?: throw Unplausibel("Antwort unlesbar")
            "${r.zeilen.size} Zeilen von ${r.gelesen}, gesamt ${r.gesamt}, aeltester ${r.aeltester}"
        }

        // ---- Deutschland: BaFin
        var personen: List<String> = emptyList()
        probe("insider", "BaFin Directors' Dealings Suche (Seite 1, letzter Monat)") {
            val html = api.anfrage(Bafin.suchAdresse(1, Bafin.ZEITRAUM_MONAT), mapOf("Accept" to "text/html"), max = 3_000_000).takeIf { it.ok }?.text ?: return@probe null
            personen = Bafin.personen(html)
            if (personen.isEmpty()) throw Unplausibel("keine Personen")
            "${personen.size} Personen, ${Bafin.letzteSeite(html, 50)} Seiten"
        }
        probe("insider", "BaFin Meldungen einer Person") {
            val p = personen.firstOrNull() ?: throw Unplausibel("ohne Personenliste")
            val html = api.anfrage(Bafin.personAdresse(p), mapOf("Accept" to "text/html"), max = 3_000_000).takeIf { it.ok }?.text ?: return@probe null
            val m = Bafin.meldungen(html, p)
            if (m.isEmpty()) throw Unplausibel("keine Meldungen")
            "${m.size} Meldungen, erste ${m.first().second.d}"
        }
        probe("insider", "BaFin Stimmrechte Gesamtexport (CSV)") {
            val b = api.datei(Bafin.STIMMRECHTE_ADRESSE, 12_000_000) ?: return@probe null
            val l = Bafin.stimmrechteLesen(b)
            if (l.isEmpty()) throw Unplausibel("keine Zeilen")
            "${l.size} Anteile, erster ${l.first().e}"
        }

        // ---- Frankreich, Niederlande, Schweiz, Schweden
        val von = heute.minusDays(14).toString()
        val bis = heute.toString()
        probe("insider", "FR AMF BDIF (Suche, Meldungen, PDF)", 240) {
            val l = InsiderQuellen.amfHolen(netz, von, bis, emptySet(), max = 4, pause = 400)
            liste(0, "Geschaefte", l).let { "$it, erste ${l.first().d}" }
        }
        probe("insider", "NL AFM Register", 240) {
            val l = InsiderQuellen.afmHolen(netz, heute.minusDays(14).toString(), emptySet(), max = 4, pause = 400)
            liste(0, "Geschaefte", l).let { "$it, erste ${l.first().d}" }
        }
        probe("insider", "CH SIX Management Transactions") {
            val l = InsiderWelt.sixHolen(netz, heute.minusDays(30).toString(), bis)
            liste(0, "Geschaefte", l).let { "$it, erste ${l!!.first().d}" }
        }
        probe("insider", "SE Finansinspektionen Export (UTF-16)") {
            val roh = api.datei(EuInsider.exportAdresse(heute.minusDays(7).toString(), bis), 12_000_000) ?: return@probe null
            val l = EuInsider.schwedenLesen(EuInsider.text(roh))
            liste(0, "Geschaefte", l).let { "$it, erste ${l.first().d}" }
        }

        // ---- Europa je Aktie (InsiderEuropa.holen)
        val ab = heute.minusDays(120)
        fun eu(land: String, code: String, isin: String, firma: String, tage: Long = 120) =
            probe("insider", "$land ${firma} (InsiderEuropa)", 200) {
                val l = InsiderEuropa.holen(netz, land, code, isin, firma, heute, heute.minusDays(tage), emptySet()) ?: return@probe null
                liste(0, "Geschaefte", l).let { "$it, erste ${l.first().d}" }
            }
        eu("DK", "NOVO-B", "DK0062498333", "Novo Nordisk", 400)
        eu("CZ", "CEZ", "CZ0005112300", "CEZ", 400)
        eu("CZ", "MONET", "CZ0008040318", "Moneta Money Bank", 400)
        eu("CZ", "KOMB", "CZ0008019106", "Komercni banka", 400)
        eu("LU", "MT", "LU1598757687", "ArcelorMittal", 400)
        eu("IT", "ENI", "IT0003132476", "Eni", 400)
        eu("CY", "BOCH", "CY0000100912", "Bank of Cyprus", 400)
        eu("NO", "EQNR", "NO0010096985", "Equinor", 400)
        eu("BE", "KBC", "BE0003565737", "KBC Group", 400)
        probe("insider", "HU MNB Trefferliste OTP (Links)") {
            val l = InsiderEuropa.mnbMeldungen(netz, "OTP Bank", heute.minusDays(400).toString())
            if (l.isNullOrEmpty()) throw Unplausibel("keine Treffer")
            "${l.size} Treffer"
        }

        // ---- Welt je Aktie (InsiderWelt.holenLand)
        fun welt(land: String, code: String, isin: String, firma: String, tage: Long = 365) =
            probe("insider", "$land $firma (InsiderWelt)", 200) {
                val r = InsiderWelt.holenLand(netz, land, code, isin, firma, heute, heute.minusDays(tage)) ?: return@probe null
                liste(0, "Geschaefte", r.second).let { "$it, erste ${r.second.first().d}" }
            }
        welt("LK", "JKH.N0000", "LK0074N00003", "John Keells Holdings")
        // Oman: Die Seite nennt nur die Halter ab 5 % mit Geschaeften des letzten Handelstags (ohne ISIN-Filter lesen); ein einzelner Wert hat oft keine Zeile.
        // Seit 0.86 vertraut die App dem fehlenden Zwischenzertifikat von mcd.om (ZusatzVertrauen), sonst scheitert schon die Verbindung.
        probe("insider", "OM Muscat Clearing (mcd.om, Tabelle der Halter ab 5 %)", 200) {
            val r = InsiderWelt.mcdHolen(netz, "", heute.toString()) ?: return@probe null
            if (r.isEmpty()) throw Unplausibel("Tabelle ohne lesbare Zeilen")
            "${r.size} Geschaefte, erste ${r.first().e} ${r.first().art}"
        }
        probe("insider", "KW Boursa Kuwait Feed (Parser, Meldungen des Tages)") {
            val xml = netz.text(InsiderWelt.KW_FEED, mapOf("User-Agent" to Ersatzabrufe.KENNUNG, "Accept" to "application/rss+xml, application/xml")) ?: return@probe null
            val l = InsiderWelt.kwFeedLesen(xml)
            if (l.isEmpty()) throw Unplausibel("Feed ohne lesbare Meldungen")
            val ins = l.filter { it.art == InsiderWelt.KW_INSIDER }
            "${l.size} Meldungen des Tages, davon ${ins.size} Insiderformulare" + (ins.firstOrNull()?.let { m ->
                val g = netz.text(m.formular, mapOf("User-Agent" to Ersatzabrufe.KENNUNG, "Accept" to "text/html"))?.let { InsiderWelt.kwFormularLesen(it, m) }
                ", Formular lesbar: ${g != null}"
            } ?: "")
        }
        welt("BR", "PETR4", "BRPETRACNPR6", "PETROLEO BRASILEIRO S.A. PETROBRAS")
        probe("insider", "TW TWSE Vorab-Anmeldungen (Parser an einem Code der Liste)") {
            val t = netz.text(InsiderWelt.TWSE_VORAB, mapOf("Accept" to "application/json")) ?: return@probe null
            val code = Regex("公司代號\\W+(\\d+)").find(t)?.groupValues?.get(1) ?: throw Unplausibel("Liste ohne Code")
            val l = InsiderWelt.twLesen(t, code)
            if (l.isEmpty()) throw Unplausibel("Code $code ohne lesbare Anmeldung")
            "${l.size} Anmeldungen fuer $code, ${l.first().e} ${l.first().d}"
        }
        nichtPruefbar("insider", "KR DART (opendart.fss.or.kr)", "braucht den eigenen Schluessel der Person")
        nichtPruefbar("insider", "IN NSE/BSE, HK, AU, CA SEDI", "kein Abruf im Code: nur Import von Dateien oder Link (InsiderWelt.holenLand), Dateiquellen siehe Marktdaten-Hinweise")
    }

    // SEC (Zufallsadresse @example.org wie in der App); eigene Kette, weil die SEC das Tagesverzeichnis mit 403 abgelehnt hat
    @Test fun sec() {
        assumeTrue(aktiv("insidersec"))
        val kennung = SecInsider.kennung(Browserkennung.secKontakt) ?: throw IllegalStateException("keine SEC-Kennung")
        val sek = mapOf("User-Agent" to kennung, "Accept" to "*/*")

        // ---- USA: SEC
        // Ersatzweg zuerst (0.86): die Liste der Meldungen je Emittent, falls das Tagesverzeichnis unten mit 403 antwortet und die Domain danach ruht
        probe("insidersec", "SEC Ersatzweg: Form-4-Nummern aus submissions (Apple, letzte 120 Tage)") {
            val j = api.anfrage("https://data.sec.gov/submissions/CIK0000320193.json", sek, max = 4_000_000).takeIf { it.ok }?.text ?: return@probe null
            val ab = LocalDate.now().minusDays(120).toString()
            val n = SecInsider.form4Nummern(j, ab, 50)
            if (n.isEmpty()) throw Unplausibel("keine Form 4 seit $ab in der Liste")
            "${n.size} Form-4-Nummern, erste ${n.first()}"
        }
        var accession: List<Pair<String, String>> = emptyList()
        probe("insidersec", "SEC Tagesverzeichnis form.JJJJMMTT.idx (letzte Handelstage) und Form-4-Zeilen") {
            val tage = SecInsider.letzteHandelstage(LocalDate.now(ZoneId.of("America/New_York")), 4)
            var aus: String? = null
            for (t in tage) {
                val a = api.anfrage(SecInsider.tagesIndex(t), sek, max = 8_000_000)
                if (a.ok) { accession = SecInsider.tagesIndexLesen(a.text.orEmpty()); if (accession.isNotEmpty()) { aus = "$t: ${accession.size} Form-4-Meldungen"; break } }
            }
            aus
        }
        probe("insidersec", "SEC Form 4: Verzeichnis index.json, XML, Leser (bis zu 8 Meldungen)") {
            var n = 0
            var bestehen: String? = null
            for ((a, cik) in accession.take(8)) {
                val index = api.anfrage(SecInsider.verzeichnisAdresse(cik, a), sek).takeIf { it.ok }?.text ?: continue
                val datei = SecInsider.xmlDatei(index) ?: continue
                val xml = api.anfrage(SecInsider.archivAdresse(cik, a, datei), sek).takeIf { it.ok }?.text ?: continue
                n++
                val g = SecInsider.form4(xml, a)
                if (g.isNotEmpty()) { bestehen = "$a: ${g.size} Geschaefte, ${g.first().k} ${g.first().d}"; break }
            }
            bestehen ?: if (n > 0) throw Unplausibel("$n Meldungen gelesen, Leser lieferte nichts") else null
        }
        probe("insidersec", "SEC data.sec.gov submissions (Apple, CIK 320193)") {
            val j = api.anfrage("https://data.sec.gov/submissions/CIK0000320193.json", sek, max = 4_000_000).takeIf { it.ok }?.text ?: return@probe null
            val n = Regex("\"form\":\\[(.*?)]").find(j)?.groupValues?.get(1)?.split(',')?.count { it.trim('"', ' ') == "4" } ?: 0
            if (n == 0) throw Unplausibel("keine Form 4 in der Liste")
            "$n Form-4-Eintraege"
        }
        probe("insidersec", "SEC Kuerzelliste company_tickers (Apple)") {
            val f = SecRueckfall.firmen(api.anfrage(SecRueckfall.TICKER_ADRESSE, sek, max = 4_000_000).takeIf { it.ok }?.text.orEmpty())
            if (f.size < 1000) throw Unplausibel("${f.size} Firmen")
            "${f.size} Firmen, AAPL: ${SecRueckfall.firmaZu(f, "AAPL")?.cik}"
        }

    }
}
