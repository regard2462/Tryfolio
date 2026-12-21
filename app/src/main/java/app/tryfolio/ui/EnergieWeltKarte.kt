package app.tryfolio.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.Alter
import app.tryfolio.engine.EnergieWelt
import app.tryfolio.i18n.EnergieWeltTexte
import app.tryfolio.i18n.I18n

// Oil and natural gas per country on the oil and gas pages: core sentence on the largest producer, bars of the ten largest
// producers and consumers, exports and imports, gas flaring as an estimate from satellite images. Data from the data bundle
// (engine/EnergieWelt.kt), without a fetch. thema: "OEL" or "GAS". Every row is an entry of the page list, lists of all
// countries are collapsed.

private const val SPITZE = 10

@Composable
internal fun EnergieWeltLader(merker: SeitenMerker, thema: String) {
    val d = EnergieWelt.datei
    val offen by merker.zustand("energiewelt/$thema/offen") { emptySet<String>() }
    val sprache = I18n.lang
    val farbe = MaterialTheme.colorScheme.primary
    val farbeNeben = MaterialTheme.colorScheme.tertiary
    val modell = remember(d, offen, sprache, thema, farbe, farbeNeben) { if (d == null) null else energieModell(merker, d, thema, offen, farbe, farbeNeben) }
    if (modell != null) {
        QuellenMelden(EIA_QUELLE)
        if (EnergieWelt.hat(d?.fackel)) QuellenMelden(QuelleLink(EnergieWeltTexte.text(sprache == Lang.DE, "quelle.eog"), EnergieWelt.EOG_SEITE))
    }
    ModellMelden(merker, "energiewelt-$thema", modell)
}

internal fun LazyListScope.energieWeltAbschnitt(merker: SeitenMerker, thema: String) {
    listenAbschnitt(merker, "energiewelt-$thema")
}

// Number per topic: oil in million barrels per day (source in thousands), gas in billion cubic meters
private fun zahl(thema: String, v: Double): String =
    if (thema == "OEL") Fmt.num(v / 1000, 2) else Fmt.num(v, if (v >= 100) 0 else 1)

private fun energieModell(merker: SeitenMerker, d: EnergieWelt.Datei, thema: String, offen: Set<String>, farbe: Color, farbeNeben: Color): ListenModell? {
    val deutsch = I18n.lang == Lang.DE
    fun t(k: String, vararg w: String) = EnergieWeltTexte.text(deutsch, k, w.toList())
    val zustand = merker.zustand("energiewelt/$thema/offen") { emptySet<String>() }
    // The loader is at the top of the list and is often already discarded when tapping further down: therefore set the model again
    // here, otherwise the row would stay closed until the card's header comes back into view
    fun umschalten(k: String) {
        zustand.value = if (k in zustand.value) zustand.value - k else zustand.value + k
        merker.zustand<ListenModell?>("modell/energiewelt-$thema") { null }.value = energieModell(merker, d, thema, zustand.value, farbe, farbeNeben)
    }
    val zeilen = ArrayList<ZeilenDaten>()
    val block = if (thema == "OEL") d.oel else d.gas

    // Ranking as bars: the first ten are shown, all others behind a collapsed row
    fun liste(kennung: String, kopf: String, rang: EnergieWelt.Rang, einheit: (Double) -> String, f: Color, alleTitel: String, unter: String? = null) {
        zeilen.add(ZeilenDaten("k-$kennung") { Zwischenkopf(kopf) })
        unter?.let { u -> zeilen.add(ZeilenDaten("u-$kennung") { PunktText(u, Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp)) }) }
        val groesst = rang.eintraege.firstOrNull()?.wert ?: return
        fun zeile(e: EnergieWelt.Eintrag) = ZeilenDaten("$kennung-${e.land.c}") {
            androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 20.dp)) {
                LageBalkenZeile(
                    e.land.name(deutsch), einheit(e.wert), e.wert / groesst, f, null,
                    prozent = Fmt.pct(e.anteil, if (e.anteil < 1) 1 else 0),
                )
            }
        }
        rang.eintraege.take(SPITZE).forEach { zeilen.add(zeile(it)) }
        val rest = rang.eintraege.drop(SPITZE)
        if (rest.isEmpty()) return
        val auf = kennung in offen
        zeilen.add(ZeilenDaten("alle-$kennung") { AufklappZeile(alleTitel, t("laender", rest.size.toString()), auf) { umschalten(kennung) } })
        if (auf) rest.forEach { zeilen.add(zeile(it)) }
    }

    if (EnergieWelt.hat(block)) {
        val b = block!!
        val f = EnergieWelt.rang(b)
        if (f != null) {
            val erster = f.eintraege.first()
            zeilen.add(ZeilenDaten("kern") {
                Text(
                    t("kern.$thema", erster.land.name(deutsch), zahl(thema, erster.wert), Fmt.pct(erster.anteil, 0), Fmt.pct(f.spitze(SPITZE), 0)),
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 4.dp), style = MaterialTheme.typography.bodyLarge,
                )
            })
            liste("f", t("f.$thema", f.jahr.toString()), f, { zahl(thema, it) }, farbe, t("alleF"))
        }
        val vr = EnergieWelt.rang(b, verbrauch = true)
        vr?.let { v ->
            liste("v", t("v.$thema", v.jahr.toString()), v, { zahl(thema, it) }, farbe, t("alleV"))
        }
        // Exports and imports in the last year with full production and full consumption, collapsed
        if (f != null) {
            val nj = minOf(f.jahr, vr?.jahr ?: f.jahr)
            val netto = EnergieWelt.netto(b, nj)
            val aus = EnergieWelt.ausfuhr(netto, 5)
            val ein = EnergieWelt.einfuhr(netto, 5)
            if (aus.isNotEmpty() || ein.isNotEmpty()) {
                val auf = "n" in offen
                zeilen.add(ZeilenDaten("kopf-n") { AufklappZeile(t("netto.titel", nj.toString()), t("netto.unter"), auf) { umschalten("n") } })
                if (auf) {
                    val groesst = (aus + ein).maxOf { kotlin.math.abs(it.saldo) }
                    fun gruppe(kennung: String, kopf: String, l: List<EnergieWelt.Netto>, fb: Color) {
                        if (l.isEmpty()) return
                        zeilen.add(ZeilenDaten("n-kopf-$kennung") { Zwischenkopf(kopf) })
                        l.forEach { n ->
                            zeilen.add(ZeilenDaten("n-$kennung-${n.land.c}") {
                                androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 20.dp)) {
                                    LageBalkenZeile(n.land.name(deutsch), zahl(thema, kotlin.math.abs(n.saldo)), kotlin.math.abs(n.saldo) / groesst, fb, null)
                                }
                            })
                        }
                    }
                    gruppe("a", t("netto.aus"), aus, farbe)
                    gruppe("e", t("netto.ein"), ein, farbeNeben)
                }
            }
        }
    }

    // Gas flaring: estimate from satellite images, marked as such
    if (EnergieWelt.hat(d.fackel)) {
        EnergieWelt.rang(d.fackel!!, mindestens = 5)?.let { x ->
            liste("x", t("fackel.titel", x.jahr.toString()), x, { Fmt.num(it, if (it >= 10) 1 else 2) }, farbeNeben, t("alleX"), unter = t("fackel.unter"))
        }
    }
    if (zeilen.isEmpty()) return null
    val stand = Alter.tag(d.stand)?.let { Fmt.date(it * 86_400_000L + 43_200_000L) } ?: d.stand
    return ListenModell(titel = t("titel.$thema"), gross = true, kern = null, zeilen = zeilen, immerOffen = true, info = t("info.$thema", stand),
        // The country lists collapse themselves; capping the whole card would cut off the flaring in the middle of the list
        kappe = Int.MAX_VALUE)
}
