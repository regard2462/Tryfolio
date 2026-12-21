package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.Imf
import app.tryfolio.engine.LaenderMarkt
import app.tryfolio.engine.LaenderMarkt.Kennzahl
import app.tryfolio.engine.LaenderZusatz
import app.tryfolio.engine.Weltbank
import app.tryfolio.i18n.S
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

private fun p1(v: Double?) = if (v == null) null else Fmt.pct(v, 1)
private fun sp1(v: Double?) = if (v == null) null else Fmt.signedPct(v, 1)

// [0.78] Dollar amount of the source (IMF) in the display currency, without decimal places; without an exchange rate it stays in dollars.
private fun ausDollar(v: Double): String = Fmt.ausDollar(v).let { (x, zeichen) -> Fmt.moneyIn(x, zeichen, 0) }

// Addition to the explanation of a converted dollar amount; null as long as it is shown in dollars.
private fun umgerechnetHinweis(): String? =
    if (Fmt.anzeigeWaehrung != "USD" && Fmt.usdJeEuro > 0) S.lbUmgerechnet(S.waehrungName(Fmt.anzeigeWaehrung)) else null

// Texts of the currency details for the comparison currency (the user's home currency); for the euro the previous texts
private fun waehrungZu(code: String, gegen: String): String = if (gegen == "EUR") S.lbKopfZumEuro(code) else S.ml("vw.zu", listOf(code, gegen))

private fun waehrungJahrLabel(code: String, gegen: String): String =
    if (gegen == "EUR") S.globusWaehrungJahrLabel(code) else S.ml("vw.zu.jahr", listOf(code, gegen))

private fun waehrungKurs(code: String, gegen: String, kurs: Double): String {
    val k = Fmt.num(kurs, if (kurs >= 100) 2 else 4)
    return if (gegen == "EUR") S.globusKurs(code, k) else S.ml("vw.kurs", listOf(gegen, k, code))
}

private fun waehrungKursInfo(gegen: String, a3: String? = null): String =
    (if (gegen == "EUR") S.globusWirtInfo(Kennzahl.WAEHRUNG) else S.ml("vw.info.kurs", listOf(gegen))) + amtlichHinweis(a3)

// [0.90] Addition to the explanation of the rate for countries with an official rate far below the market rate
private fun amtlichHinweis(a3: String?): String = if (app.tryfolio.engine.AmtlicherKurs.gilt(a3)) "\n\n" + S.ml("vw.amtlich", emptyList()) else ""

private fun waehrungJahrInfo(gegen: String): String = if (gegen == "EUR") S.globusWirtInfo(Kennzahl.WAEHRUNG_JAHR) else S.ml("vw.info.jahr", listOf(gegen))

// [Country sheet 0.70] Header of the sheet: the most important metrics as tiles (IMF, market, World Bank), without wrapping.
// Each tile opens the explanation including the previous year when tapped.
@Composable
internal fun LaenderKopf(land: GlobusLand, z: Imf.Land?, imf: Imf.Datensatz?, jahr: Int, g: LaenderGeladen) {
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    // The currency tile comes with the market fetch: until then it is there with a dash, so the header does not grow
    var wartefrist by remember(land.a2) { mutableStateOf(true) }
    LaunchedEffect(land.a2) { kotlinx.coroutines.delay(6_000L); wartefrist = false }
    val signal = LocalSignal.current
    val vorher = remember(land, imf) { imf?.let { Imf.land(it, land.a3, jahr - 1) } }
    fun zeigen(k: Kennzahl, titel: String = S.globusWirtLabel(k), vorjahr: String? = null, davor: String? = null) {
        info = titel to ((davor?.let { "$it\n\n" } ?: "") + S.globusWirtInfo(k) + (vorjahr?.let { "\n\n$it" } ?: ""))
    }
    // Year below the value: the chosen year, for a substitute value (World Bank, UN, Factbook) the value's year
    fun jz(kennung: String): String = (imf?.let { Imf.herkunft(it, kennung, land.a3, jahr)?.jahr } ?: jahr).toString()
    val kacheln = ArrayList<KachelDaten>()
    if (z != null && !z.leer) {
        z.wachstum?.let { v ->
            kacheln += KachelDaten(S.globusWachstum, Fmt.signedPct(v, 1), jz(Imf.WACHSTUM), if (v >= 0) signal.up else signal.down) {
                zeigen(Kennzahl.WACHSTUM, S.globusWachstumJahr(jahr), sp1(vorher?.wachstum)?.let { S.globusVorjahr(jahr - 1, it) })
            }
        }
        z.inflation?.let { v ->
            kacheln += KachelDaten(S.globusInflation, Fmt.pct(v, 1), jz(Imf.INFLATION)) {
                zeigen(Kennzahl.INFLATION, S.globusInflationJahr(jahr), p1(vorher?.inflation)?.let { S.globusVorjahr(jahr - 1, it) })
            }
        }
        z.arbeitslosigkeit?.let { v ->
            kacheln += KachelDaten(S.lbKopfArbeitslos, Fmt.pct(v, 1), jz(Imf.ARBEITSLOS)) {
                zeigen(Kennzahl.ARBEITSLOS, vorjahr = p1(vorher?.arbeitslosigkeit)?.let { S.globusVorjahr(jahr - 1, it) })
            }
        }
        z.schulden?.let { v ->
            kacheln += KachelDaten(S.lbKopfSchulden, Fmt.pct(v, 0), jz(Imf.SCHULDEN)) {
                zeigen(Kennzahl.SCHULDEN, vorjahr = p1(vorher?.schulden)?.let { S.globusVorjahr(jahr - 1, it) })
            }
        }
        z.bipKopf?.let { v ->
            kacheln += KachelDaten(S.lbKopfBipKopf, ausDollar(v), jz(Imf.BIP_KOPF)) {
                val vorjahr = vorher?.bipKopf?.let { S.globusVorjahr(jahr - 1, ausDollar(it)) }
                zeigen(Kennzahl.BIP_KOPF, vorjahr = listOfNotNull(umgerechnetHinweis(), vorjahr).joinToString("\n\n").takeIf { it.isNotEmpty() })
            }
        }
        z.bevoelkerung?.let { v ->
            val text = if (v >= 1000) S.lbMrd(Fmt.num(v / 1000, 2)) else S.globusMio(Fmt.num(v, 1))
            kacheln += KachelDaten(S.lbKopfEinwohner, text, jz(Imf.BEVOELKERUNG)) {
                zeigen(Kennzahl.BEVOELKERUNG, vorjahr = vorher?.bevoelkerung?.let { S.globusVorjahr(jahr - 1, S.globusMio(Fmt.num(it, 1))) })
            }
        }
    }
    // Currency against the user's home currency, as in the "Wert der Waehrung" (value of the currency) section; for the home currency itself only the name
    val code = LaenderMarkt.waehrungsCode(land.a2)
    val gegen = LaenderMarkt.vergleichsCode(code, LaenderMarkt.waehrungsCode(app.tryfolio.engine.Regionen.aktuell))
    val m = g.markt
    // [0.90] If the World Bank's annual averages (table under currency and purchasing power) are more than a year old, the header shows the same number:
    // Yahoo's market rate and the table would otherwise say contradictory things (Sudan: +8,7 % vs -23,8 %), because they refer to different periods and
    // sources. Otherwise the rate of the last twelve months remains.
    var wstand by remember { mutableStateOf(WaehrungLader.gespeichert()) }
    LaunchedEffect(Unit) { if (wstand == null) wstand = WaehrungLader.laden() }
    val tabelle = remember(wstand, land.a3, code, gegen) {
        val g3 = when (gegen) { "EUR" -> app.tryfolio.engine.Preisniveau.DEUTSCHLAND; "USD" -> app.tryfolio.engine.Preisniveau.USA; else -> null }
        val d = wstand?.waehrung
        if (code == null || gegen == null || g3 == null || d == null) null
        else app.tryfolio.engine.Waehrungsstaerke.letztesJahr(d, land.a3, g3)?.takeIf { it < LocalDate.now().year - 1 }?.let { bis ->
            app.tryfolio.engine.Waehrungsstaerke.zeilen(d, null, land.a3, g3).firstOrNull { it.jahre == 1 }?.let { it.nominal to bis }
        }
    }
    if (code != null && gegen != null && tabelle != null) {
        val (v, bis) = tabelle
        kacheln += KachelDaten(S.lbKopfWaehrung, Fmt.signedPct(v, 1), waehrungZu(code, gegen) + PUNKT + S.globusEinJahr + PUNKT + bis, if (v >= 0) signal.up else signal.down) {
            info = waehrungJahrLabel(code, gegen) to (app.tryfolio.i18n.Laender090BTexte.t("waehrung.jahr.tabelle", gegen, bis.toString()) + amtlichHinweis(land.a3))
        }
    } else if (code != null && gegen == null) {
        if (code == "EUR") kacheln += KachelDaten(S.lbKopfWaehrung, "Euro", null) { zeigen(Kennzahl.WAEHRUNG_EURO) }
        else kacheln += KachelDaten(S.lbKopfWaehrung, code, null)
    } else if (code != null && gegen != null && m?.kurs != null && m.kursJahr != null && m.gegen == gegen) {
        val v = m.kursJahr
        // The period is on the number (rate versus a year earlier)
        kacheln += KachelDaten(S.lbKopfWaehrung, Fmt.signedPct(v, 1), waehrungZu(code, gegen) + PUNKT + S.globusEinJahr, if (v >= 0) signal.up else signal.down) {
            info = waehrungJahrLabel(code, gegen) to (waehrungKurs(code, gegen, m.kurs) + "\n\n" + waehrungJahrInfo(gegen) + amtlichHinweis(land.a3))
        }
    } else if (code != null && gegen != null && wartefrist) {
        kacheln += KachelDaten(S.lbKopfWaehrung, "–", waehrungZu(code, gegen) + PUNKT + S.globusEinJahr)
    }
    m?.zins?.let { zi ->
        val alt = java.time.temporal.ChronoUnit.DAYS.between(zi.datum, LocalDate.now()) > LaenderMarkt.ZINS_ALT_TAGE
        val datum = if (alt) Fmt.date(zi.datum.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()) else null
        kacheln += KachelDaten(S.lbKopfLeitzins, Fmt.pct(zi.wert, 2), datum) { zeigen(Kennzahl.LEITZINS) }
    }
    g.mehr?.let { md ->
        md.reihen[LaenderZusatz.Kennzahl.LEBENSERWARTUNG.kennung]?.werte?.get(land.a3)?.let { w ->
            val titel = S.globusMehrLabel(LaenderZusatz.Kennzahl.LEBENSERWARTUNG)
            kacheln += KachelDaten(S.lbKopfLeben, S.lbJahreKurz(Fmt.num(w.wert, 1)), "${w.jahr}") { info = titel to S.globusMehrInfo(LaenderZusatz.Kennzahl.LEBENSERWARTUNG) }
        }
    }
    KachelRaster(kacheln, 3)
    info?.let { (titel, text) -> MarktInfoBlatt(titel, text) { info = null } }
}

// Economy section: history of growth and inflation as bars, plus the other IMF figures and the assessment.
@Composable
internal fun LaenderWirtschaft(land: GlobusLand, z: Imf.Land?, imf: Imf.Datensatz?, jahr: Int) {
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    val signal = LocalSignal.current
    val vorher = remember(land, imf) { imf?.let { Imf.land(it, land.a3, jahr - 1) } }
    fun zeigen(k: Kennzahl, titel: String = S.globusWirtLabel(k), vorjahr: String? = null) {
        info = titel to (S.globusWirtInfo(k) + (vorjahr?.let { "\n\n$it" } ?: ""))
    }
    fun reihe(kennung: String) = imf?.werte?.get(kennung)?.get(land.a3)?.toSortedMap()?.entries?.map { it.key to it.value }.orEmpty()
    val wachstum = remember(imf, land) { reihe(Imf.WACHSTUM) }
    val inflation = remember(imf, land) { reihe(Imf.INFLATION) }
    val arbeitslos = remember(imf, land) { reihe(Imf.ARBEITSLOS) }
    val imfZeigen = z != null && !z.leer
    if (!imfZeigen && wachstum.size < 3 && inflation.size < 3) return
    LaenderAbschnitt(S.globusWirtschaft, "wirtschaft") {
        JahresBalken(
            S.lbVerlaufWachstum, wachstum, jahr, { if (it >= 0) signal.up else signal.down }, { Fmt.signedPct(it, 1) },
            onClick = { zeigen(Kennzahl.WACHSTUM) },
        )
        JahresBalken(S.lbVerlaufInflation, inflation, jahr, { Kategorie.ocker }, { Fmt.pct(it, 1) }, onClick = { zeigen(Kennzahl.INFLATION) })
        // Unemployment per year like growth and inflation
        JahresBalken(app.tryfolio.i18n.Runde7dTexte.t("lb.arbeitslos"), arbeitslos, jahr, { Kategorie.blau }, { Fmt.pct(it, 1) }, onClick = { zeigen(Kennzahl.ARBEITSLOS) })
        if (z != null && imfZeigen) {
            sp1(z.haushalt)?.let { v ->
                LbZeile(S.globusWirtLabel(Kennzahl.HAUSHALT), v) { zeigen(Kennzahl.HAUSHALT, vorjahr = sp1(vorher?.haushalt)?.let { S.globusVorjahr(jahr - 1, it) }) }
            }
            sp1(z.leistungsbilanz)?.let { v ->
                LbZeile(S.globusLeistung, v) { zeigen(Kennzahl.LEISTUNG, vorjahr = sp1(vorher?.leistungsbilanz)?.let { S.globusVorjahr(jahr - 1, it) }) }
            }
            z.bipKopfKkp?.let { v ->
                LbZeile(S.globusWirtLabel(Kennzahl.BIP_KOPF_KKP), Fmt.moneyIn(v, S.kkpDollar, 0)) {
                    zeigen(Kennzahl.BIP_KOPF_KKP, vorjahr = vorher?.bipKopfKkp?.let { S.globusVorjahr(jahr - 1, Fmt.moneyIn(it, S.kkpDollar, 0)) })
                }
            }
            z.weltAnteil?.let { v ->
                LbZeile(S.globusWirtLabel(Kennzahl.WELT_ANTEIL), Fmt.pct(v, 2)) {
                    zeigen(Kennzahl.WELT_ANTEIL, vorjahr = vorher?.weltAnteil?.let { S.globusVorjahr(jahr - 1, Fmt.pct(it, 2)) })
                }
            }
            for (h in Imf.einordnen(z)) LbStichpunkt(S.globusHinweis(h.art, hinweisZahl(h.art, h.a), hinweisZahl(h.art, h.b)))
        }
        QuellenLeiste(listOf(LaenderQuellen.iwf(land.a3)))
    }
    info?.let { (titel, text) -> MarktInfoBlatt(titel, text) { info = null } }
}

// Economic structure section (World Bank): ring of the three sectors, below it rarer items expandable.
@Composable
internal fun LaenderStruktur(state: app.tryfolio.AppState, land: GlobusLand, jahr: Int, g: LaenderGeladen) {
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    // [0.83] further World Bank rows (market capitalisation in dollars, stock trading, trade openness, saving and investment ratio ...)
    val z083 = rememberLaender083(state, land, app.tryfolio.engine.Laender083.Gruppe.STRUKTUR)
    val s = g.struktur ?: LaenderMarkt.Struktur(emptyMap(), emptyMap())
    if (!g.struktGeladen) {
        LaenderAbschnitt(S.globusStruktur, "struktur") {
            Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        return
    }
    if (s.werte.isEmpty() && z083.isEmpty()) return
    fun text(k: Kennzahl, w: Weltbank.Wert, mitJahr: Boolean = true, fmt: (Double) -> String): String {
        val t = fmt(w.wert)
        return if (mitJahr && LaenderMarkt.jahrZeigen(w, s.ueblich[k], jahr)) "$t (${w.jahr})" else t
    }
    fun zeigen(k: Kennzahl) { info = S.globusWirtLabel(k) to S.globusWirtInfo(k) }
    val zweige = listOf(Kennzahl.AGRAR, Kennzahl.INDUSTRIE, Kennzahl.DIENSTE).filter { it in s.werte }
    // The Gini index is in the rankings section; only without room there does it stay here
    var rang by remember { mutableStateOf(WaehrungLader.gespeichert()?.rang) }
    LaunchedEffect(Unit) {
        if (WaehrungLader.gespeichert() == null) rang = WaehrungLader.laden().rang
        WaehrungLader.auffrischen()?.let { rang = it.rang }
    }
    val giniInRangliste = remember(rang, land) { rang?.let { app.tryfolio.engine.Ranglisten.platz(it, app.tryfolio.engine.Ranglisten.Index.GINI, land.a3) } != null }
    val weitere = listOf(Kennzahl.EXPORTE, Kennzahl.TREIBSTOFF, Kennzahl.ROHSTOFF, Kennzahl.HIGHTECH, Kennzahl.DIREKTINVEST, Kennzahl.BOERSENWERT, Kennzahl.FIRMEN, Kennzahl.GINI)
        .filter { it in s.werte && !(it == Kennzahl.GINI && giniInRangliste) }
    LaenderAbschnitt(S.globusStruktur, "struktur") {
        if (zweige.isNotEmpty()) {
            // If the same year applies to all rows of the ring, it is stated once below instead of in every row
            val imRing = zweige + listOfNotNull(Kennzahl.VERARBEITUNG.takeIf { it in s.werte })
            val gemeinsam = app.tryfolio.engine.Blattaufbau.gemeinsamesJahr(
                imRing.map { k -> s.werte[k]!!.let { w -> w.jahr.takeIf { LaenderMarkt.jahrZeigen(w, s.ueblich[k], jahr) } } },
            )
            val jeZeile = gemeinsam == null
            val teile = ArrayList<RingTeil>()
            zweige.forEachIndexed { i, k ->
                val w = s.werte[k]!!
                teile += RingTeil(S.globusWirtLabel(k), w.wert, Kategorie.farbe(i), text(k, w, jeZeile) { Fmt.pct(it, 1) }) { zeigen(k) }
            }
            val rest = 100.0 - teile.sumOf { it.wert }
            if (rest >= 2.0) teile += RingTeil(S.lbUebrige, rest, MaterialTheme.colorScheme.outlineVariant, Fmt.pct(rest, 1))
            RingDiagramm(teile)
            s.werte[Kennzahl.VERARBEITUNG]?.let { w -> LbZeile(S.globusWirtLabel(Kennzahl.VERARBEITUNG), text(Kennzahl.VERARBEITUNG, w, jeZeile) { Fmt.pct(it, 1) }) { zeigen(Kennzahl.VERARBEITUNG) } }
            gemeinsam?.let { LbHinweis(S.lbStandJahr(it)) }
        }
        // Without industry shares the metrics are directly in the section (no empty header with a collapsed subsection)
        val weitereZeilen: @Composable () -> Unit = {
            for (k in weitere) {
                val w = s.werte[k] ?: continue
                val t = if (k == Kennzahl.FIRMEN) text(k, w) { Fmt.num(it, 0) } else if (k == Kennzahl.GINI) text(k, w) { Fmt.num(it, 1) } else text(k, w) { Fmt.pct(it, 1) }
                LbZeile(S.globusWirtLabel(k), t) { zeigen(k) }
            }
            for (z in z083) LbZeile(laender083Bezeichnung(z), laender083Wert(z)) { info = laender083Bezeichnung(z) to laender083Info(z) }
        }
        if (weitere.isNotEmpty() || z083.isNotEmpty()) {
            if (zweige.isEmpty()) {
                weitereZeilen()
                LbHinweis(app.tryfolio.i18n.Runde7dTexte.t("ws.ohneAnteile"))
            } else LaenderAbschnitt(S.lbWirtWeitere, "struktur-weitere", startOffen = false, tief = true) { weitereZeilen() }
        }
        QuellenLeiste(listOf(LaenderQuellen.weltbank(land.a2)))
    }
    info?.let { (titel, text) -> MarktInfoBlatt(titel, text) { info = null } }
}

// Market section: interest rates, yield, exchange rate and country ETF. Policy rate and currency over a year are only tiles in the header.
@Composable
internal fun LaenderMarktAbschnitt(land: GlobusLand, jahr: Int, onOpen: (String) -> Unit, g: LaenderGeladen) {
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    val signal = LocalSignal.current
    val s = g.struktur
    val m = g.markt
    val code = LaenderMarkt.waehrungsCode(land.a2)
    val gegen = LaenderMarkt.vergleichsCode(code, LaenderMarkt.waehrungsCode(app.tryfolio.engine.Regionen.aktuell))
    val zinsWb = LaenderMarkt.ZINS_WELTBANK.filter { s?.werte?.containsKey(it) == true }
    fun zeigen(k: Kennzahl, titel: String = S.globusWirtLabel(k)) { info = titel to S.globusWirtInfo(k) }
    if (!g.marktGeladen) {
        LaenderAbschnitt(S.globusMarkt, "markt") {
            Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        return
    }
    val kurs = m?.kurs?.takeIf { gegen != null && m.gegen == gegen }
    val etwas = zinsWb.isNotEmpty() || (m != null && (m.rendite != null || kurs != null || m.etfs.isNotEmpty())) || (code == "EUR" && gegen == null)
    if (!etwas) {
        // The policy rate is then only a tile; its source stays in the appendix
        if (m?.zins != null) QuellenLeiste(listOf(LaenderQuellen.bis()))
        return
    }
    LaenderAbschnitt(S.globusMarkt, "markt") {
        for (k in zinsWb) {
            val w = s?.werte?.get(k) ?: continue
            val t = if (k == Kennzahl.REALZINS) Fmt.signedPct(w.wert, 2) else Fmt.pct(w.wert, 2)
            LbZeile(S.globusWirtLabel(k), if (LaenderMarkt.jahrZeigen(w, s?.ueblich?.get(k), jahr)) "$t (${w.jahr})" else t) { zeigen(k) }
        }
        m?.rendite?.let { (k, r) ->
            val text = Fmt.pct(r.wert, 2) + (r.monat?.let { " (${Fmt.monthShortYear(it)})" } ?: "")
            LbZeile(S.globusWirtLabel(k), text) { zeigen(k) }
        }
        if (code == "EUR" && gegen == null) {
            LbZeile(S.globusWirtLabel(Kennzahl.WAEHRUNG_EURO), "Euro") { zeigen(Kennzahl.WAEHRUNG_EURO) }
        } else if (code != null && gegen != null && kurs != null) {
            LbZeile(S.globusWirtLabel(Kennzahl.WAEHRUNG), waehrungKurs(code, gegen, kurs)) { info = S.globusWirtLabel(Kennzahl.WAEHRUNG) to waehrungKursInfo(gegen, land.a3) }
        }
        if (m != null && m.etfs.isNotEmpty()) {
            LbUnterkopf(S.globusEtf)
            m.etfs.forEachIndexed { zi, e -> MitTrenner(zi > 0) { EtfZeile(e, signal.up, signal.down) { onOpen(e.etf.symbol) } } }
            LbHinweis(S.globusEtfHinweis)
        }
        val quellen = ArrayList<Pair<String, String>>()
        if (m?.zins != null) quellen += LaenderQuellen.bis()
        if (zinsWb.isNotEmpty()) quellen += LaenderQuellen.weltbank(land.a2)
        when (m?.rendite?.first) {
            Kennzahl.RENDITE_EZB -> quellen += LaenderQuellen.ezb()
            Kennzahl.RENDITE_FRED -> quellen += fredQuelle("IRLTLT01${land.a2}M156N").let { it.name to it.url.orEmpty() }
            Kennzahl.RENDITE_USA -> quellen += LaenderQuellen.yahoo("^TNX")
            else -> {}
        }
        if (kurs != null || m?.etfs?.isNotEmpty() == true) quellen += LaenderQuellen.yahoo(m?.etfs?.firstOrNull()?.etf?.symbol)
        QuellenLeiste(quellen.distinctBy { it.first })
    }
    info?.let { (titel, text) -> MarktInfoBlatt(titel, text) { info = null } }
}

// Row of a country ETF: name and ticker on the left (the name is shown in full and wraps if space is short), change today
// and over a year on the right at the height of the first line.
@Composable
private fun EtfZeile(e: LaenderMarkt.EtfStand, up: Color, down: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(e.etf.name, style = MaterialTheme.typography.bodyMedium)
            Text(e.etf.symbol, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            e.tag?.let { Aenderung(S.globusHeute, it, up, down, 2) }
            e.jahr?.let { Aenderung(S.globusEinJahr, it, up, down, 1) }
        }
    }
}

@Composable
private fun Aenderung(label: String, v: Double, up: Color, down: Color, stellen: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        Text(
            Fmt.signedPct(v, stellen), style = MaterialTheme.typography.bodyMedium,
            // No change (0,00 %) is grey, not green
            color = if (abs(v) < 0.5 / Math.pow(10.0, stellen.toDouble())) MaterialTheme.colorScheme.onSurfaceVariant else if (v >= 0) up else down,
            maxLines = 1, softWrap = false,
        )
    }
}

// Number in the assessment sentence: balances without sign (the sentence says surplus or deficit), otherwise as computed.
private fun hinweisZahl(art: Imf.Art, v: Double): String =
    if (art == Imf.Art.UEBERSCHUSS || art == Imf.Art.DEFIZIT) Fmt.pct(abs(v), 1) else Fmt.pct(v, 1)
