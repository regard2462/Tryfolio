package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.i18n.PrimaerTexte
import app.tryfolio.i18n.QuellenGruppenTexte
import app.tryfolio.i18n.Risiko0912Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Politik
import app.tryfolio.market.Primaerquellen
import app.tryfolio.market.RisikoVergleich
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.primaerCik
import app.tryfolio.risikoVergleich
import app.tryfolio.risikoVergleichGespeichert
import app.tryfolio.secVolltext
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.launch
import java.time.LocalDate

// [0.86] CIK der Firma fuer die Stichwortsuche in den SEC-Meldungen; null bei Werten ohne CIK (dann entfallen die Zeilen)
@Composable
internal fun rememberPrimaerCik(state: AppState, symbol: String): String? {
    var cik by remember(symbol) { mutableStateOf<String?>(null) }
    LaunchedEffect(symbol) { cik = ohneAbbruch { state.primaerCik(symbol) }.getOrNull() }
    return cik
}

// Zeile unter dem Protokoll der Telefonkonferenz: oeffnet das Blatt mit der Suche
@Composable
internal fun PrimaerquellenZeile(onClick: () -> Unit) {
    NavRow(PrimaerTexte.t("pq.zeile"), PrimaerTexte.t("pq.unter"), onClick)
}

private fun trefferDatum(datum: String): String = Politik.tag(datum).takeIf { it > 0 }?.let { Fmt.date(it) } ?: datum

// Blatt mit der Stichwortsuche: Liste mit Formular, Datum, Titel und Link auf die Einreichung bei der SEC, darunter die Weboberflaeche
// der SEC-Volltextsuche. Bleibt die Antwort leer oder hat der Abruf eine andere Form, steht dort der Weg im Browser.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrimaerquellenBlatt(state: AppState, name: String, symbol: String, cik: String, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) { PrimaerquellenInhalt(state, name, symbol, cik) }
}

// Der Abruf der Suche; die Bildtests ersetzen ihn durch erfundene Antworten
internal var primaerSucher: suspend (AppState, String, String) -> Primaerquellen.Ergebnis = { s, c, w -> s.secVolltext(c, w) }

// [0.88] Vergleich der Risikofaktoren mit dem Vorjahr: gespeicherter Stand und Abruf; die Bildtests ersetzen beide
internal var risikoGespeichert: suspend (AppState, String) -> RisikoVergleich.Ergebnis? = { s, sym -> s.risikoVergleichGespeichert(sym) }
internal var risikoLader: suspend (AppState, String, String) -> RisikoVergleich.Ergebnis = { s, sym, c -> s.risikoVergleich(sym, c) }

@Composable
internal fun PrimaerquellenInhalt(state: AppState, name: String, symbol: String, cik: String) {
    var wort by rememberSaveable(symbol) { mutableStateOf("") }
    var laedt by remember(symbol) { mutableStateOf(false) }
    var ergebnis by remember(symbol) { mutableStateOf<Primaerquellen.Ergebnis?>(null) }
    var gesucht by remember(symbol) { mutableStateOf("") }
    var bis by remember(symbol) { mutableIntStateOf(Primaerquellen.SEITE_TREFFER) }
    var risiko by remember(symbol) { mutableStateOf<RisikoVergleich.Ergebnis?>(null) }
    var risikoOffen by rememberSaveable(symbol) { mutableStateOf(false) }
    var neuBis by remember(symbol) { mutableIntStateOf(RISIKO_ZEILEN) }
    var gestrichenBis by remember(symbol) { mutableIntStateOf(RISIKO_ZEILEN) }
    LaunchedEffect(symbol) { risiko = ohneAbbruch { risikoGespeichert(state, symbol) }.getOrNull() }
    // Beim Aufklappen (auch nach Drehen des Geraets) holt der Lader den gespeicherten Stand; die SEC wird hoechstens einmal pro Woche
    // gefragt und die Berichte nur gelesen, wenn ein neuer 10-K vorliegt. Ein Fehler wird beim naechsten Aufklappen erneut versucht.
    LaunchedEffect(symbol, risikoOffen) {
        if (risikoOffen) risiko = ohneAbbruch { risikoLader(state, symbol, cik) }.getOrNull() ?: RisikoVergleich.Ergebnis(RisikoVergleich.Status.FEHLER.ordinal)
    }
    val scope = rememberCoroutineScope()
    val uri = externeLinks()
    val risikoKlick: () -> Unit = { risikoOffen = !risikoOffen }
    val suchen: () -> Unit = {
        val s = Primaerquellen.stichwort(wort)
        if (s.isNotEmpty() && !laedt) {
            laedt = true
            gesucht = s
            bis = Primaerquellen.SEITE_TREFFER
            scope.launch {
                ergebnis = ohneAbbruch { primaerSucher(state, cik, s) }.getOrNull() ?: Primaerquellen.Ergebnis(Primaerquellen.Status.FEHLER)
                laedt = false
            }
        }
    }
    LazyColumn(Modifier.fillMaxWidth()) {
        item(key = "kopf", contentType = "kopf") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(PrimaerTexte.t("pq.zeile"), style = MaterialTheme.typography.headlineSmall)
                PunktText(listOf(name, symbol).filter { it.isNotBlank() }.distinct().joinToString(PUNKT), style = MaterialTheme.typography.bodyMedium)
            }
        }
        item(key = "risiko-kopf", contentType = "risiko") {
            val r = risiko?.takeIf { it.art == RisikoVergleich.Status.OK }
            AufklappZeile(
                Risiko0912Texte.t("rv.zeile"),
                if (r != null) Risiko0912Texte.t("rv.zahl", Fmt.num(r.neu.size.toDouble(), 0), Fmt.num(r.gestrichen.size.toDouble(), 0)) else Risiko0912Texte.t("rv.unter"),
                risikoOffen, risikoKlick,
            )
        }
        if (risikoOffen) risikoAbschnitt(
            risiko, neuBis, gestrichenBis, { neuBis += RISIKO_ZEILEN * 2 }, { gestrichenBis += RISIKO_ZEILEN * 2 },
        )
        item(key = "eingabe", contentType = "eingabe") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = wort, onValueChange = { wort = it.take(Primaerquellen.MAX_STICHWORT) }, label = { Text(PrimaerTexte.t("pq.feld")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { suchen() }),
                    shape = RoundedCornerShape(Radius.field), modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                FilterPill(PrimaerTexte.t("pq.suchen"), active = wort.isNotBlank(), onClick = suchen)
            }
        }
        val e = ergebnis
        if (laedt) item(key = "laedt", contentType = "hinweis") { EmptyHint(S.loading) }
        else if (e != null) {
            val seite = e.seite
            when (e.status) {
                Primaerquellen.Status.OHNE_KONTAKT -> item(key = "hinweis", contentType = "hinweis") { Hinweiszeile(PrimaerTexte.t("pq.ohneKontakt")) }
                Primaerquellen.Status.GESPERRT -> item(key = "hinweis", contentType = "hinweis") { Hinweiszeile(QuellenGruppenTexte.t("sec403")) }
                Primaerquellen.Status.ZU_VIELE -> item(key = "hinweis", contentType = "hinweis") { Hinweiszeile(PrimaerTexte.t("pq.zuViele")) }
                Primaerquellen.Status.FEHLER -> item(key = "hinweis", contentType = "hinweis") { Hinweiszeile(PrimaerTexte.t("pq.fehler")) }
                Primaerquellen.Status.OK -> {
                    val liste = seite?.treffer.orEmpty()
                    if (liste.isEmpty()) item(key = "keine", contentType = "hinweis") { EmptyHint(PrimaerTexte.t("pq.keine")) }
                    else {
                        val sichtbar = liste.take(bis)
                        if (seite != null && seite.gesamt > liste.size) item(key = "gesamt", contentType = "hinweis") {
                            Hinweiszeile(PrimaerTexte.t("pq.gesamt", Fmt.num(seite.gesamt.toDouble(), 0), Fmt.num(liste.size.toDouble(), 0)))
                        }
                        itemsIndexed(sichtbar, key = { i, t -> "treffer-$i-${t.adresse}" }, contentType = { _, _ -> "treffer" }) { i, t ->
                            MitTrenner(i > 0) {
                                Column {
                                    NavRow(t.titel, t.formular + PUNKT + trefferDatum(t.datum)) { uri.openUri(t.adresse) }
                                    if (t.ausschnitt.isNotBlank()) Text(
                                        t.ausschnitt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 20.dp, end = 56.dp, bottom = 8.dp),
                                    )
                                }
                            }
                        }
                        if (sichtbar.size < liste.size) item(key = "mehr", contentType = "mehr") {
                            NavRow(PrimaerTexte.t("pq.mehr")) { bis += Primaerquellen.SEITE_TREFFER }
                        }
                    }
                }
            }
            if (e.status != Primaerquellen.Status.OHNE_KONTAKT) item(key = "web", contentType = "web") {
                val heute = LocalDate.now()
                val adresse = Primaerquellen.webAdresse(cik, gesucht, heute.minusYears(Primaerquellen.ZEITRAUM_JAHRE.toLong()).toString(), heute.toString()) {
                    java.net.URLEncoder.encode(it, "UTF-8")
                }
                if (adresse != null) NavRow(PrimaerTexte.t("pq.web"), "sec.gov") { uri.openUri(adresse) }
            }
        }
        item(key = "quelle", contentType = "quelle") { QuellenZeile(PrimaerTexte.t("pq.quelle")) }
        if (risikoOffen && risiko?.art == RisikoVergleich.Status.OK) item(key = "risiko-quelle", contentType = "quelle") { QuellenZeile(Risiko0912Texte.t("rv.quelle")) }
        item(key = "ende", contentType = "ende") { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun Hinweiszeile(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
}

private const val RISIKO_ZEILEN = 5

// Aufgeklappter Vergleich: neue Risiken (rot), gestrichene (gruen), darunter Anzahl der gleichen und die Quelle
private fun androidx.compose.foundation.lazy.LazyListScope.risikoAbschnitt(
    r: RisikoVergleich.Ergebnis?, neuBis: Int, gestrichenBis: Int, mehrNeu: () -> Unit, mehrGestrichen: () -> Unit,
) {
    if (r == null) { item(key = "risiko-laedt", contentType = "hinweis") { EmptyHint(S.loading) }; return }
    when (r.art) {
        RisikoVergleich.Status.OK -> {
            if (r.neu.isEmpty() && r.gestrichen.isEmpty()) item(key = "risiko-keine", contentType = "hinweis") { Hinweiszeile(Risiko0912Texte.t("rv.keine")) }
            risikoGruppe("neu", Risiko0912Texte.t("rv.neu", Fmt.num(r.neu.size.toDouble(), 0)), r.neu, neuBis, true, mehrNeu)
            risikoGruppe("gestrichen", Risiko0912Texte.t("rv.gestrichen", Fmt.num(r.gestrichen.size.toDouble(), 0)), r.gestrichen, gestrichenBis, false, mehrGestrichen)
            if (r.gleich > 0) item(key = "risiko-gleich", contentType = "hinweis") { Hinweiszeile(Risiko0912Texte.t("rv.gleich", Fmt.num(r.gleich.toDouble(), 0))) }
            item(key = "risiko-stand", contentType = "hinweis") { Hinweiszeile(Risiko0912Texte.t("rv.stand", trefferDatum(r.eingangNeu), trefferDatum(r.eingangAlt))) }
        }
        RisikoVergleich.Status.NICHT_VERGLEICHBAR -> item(key = "risiko-hinweis", contentType = "hinweis") { Hinweiszeile(Risiko0912Texte.t("rv.nichtVergleichbar")) }
        RisikoVergleich.Status.KEIN_VORJAHR -> item(key = "risiko-hinweis", contentType = "hinweis") { Hinweiszeile(Risiko0912Texte.t("rv.keinVorjahr")) }
        RisikoVergleich.Status.KEIN_10K -> item(key = "risiko-hinweis", contentType = "hinweis") { Hinweiszeile(Risiko0912Texte.t("rv.kein10k")) }
        RisikoVergleich.Status.OHNE_KONTAKT -> item(key = "risiko-hinweis", contentType = "hinweis") { Hinweiszeile(Risiko0912Texte.t("rv.ohneKontakt")) }
        RisikoVergleich.Status.FEHLER -> item(key = "risiko-hinweis", contentType = "hinweis") { Hinweiszeile(Risiko0912Texte.t("rv.fehler")) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.risikoGruppe(
    schluessel: String, titel: String, liste: List<String>, bis: Int, neu: Boolean, mehr: () -> Unit,
) {
    if (liste.isEmpty()) return
    item(key = "risiko-$schluessel-kopf", contentType = "risiko-kopf") {
        val sig = LocalSignal.current
        Text(
            titel, style = kleineUeberschrift(), color = if (neu) sig.down else sig.up,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
        )
    }
    itemsIndexed(liste.take(bis), key = { i, _ -> "risiko-$schluessel-$i" }, contentType = { _, _ -> "risiko-zeile" }) { i, t ->
        MitTrenner(i > 0) {
            Text(
                t, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
    if (bis < liste.size) item(key = "risiko-$schluessel-mehr", contentType = "mehr") { NavRow(Risiko0912Texte.t("rv.mehr"), onClick = mehr) }
}
