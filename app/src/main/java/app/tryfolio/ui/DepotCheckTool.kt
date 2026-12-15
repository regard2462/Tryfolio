package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.TxType
import app.tryfolio.engine.Anlegerprofil
import app.tryfolio.engine.DepotCheck
import app.tryfolio.i18n.Runde7bTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols


// Depot-Check: die Regeln aus DepotCheck mit Ampel, Kennzahl und Begruendung. Gezaehlt wird das Depot
// ohne Wetten; Gebuehren und Ordervolumen aus den Kaeufen und Verkaeufen der letzten zwoelf Monate.
// onSeite wechselt auf eine andere Seite des Depot-Checks, onOpen oeffnet eine Seite der App.
@Composable
internal fun DepotCheckTool(state: AppState, onOpen: (String) -> Unit = {}, onSeite: (PortfolioTool) -> Unit = {}) {
    val valuation = depotBewertung(state)
    val account = depotKonto(state)
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val fremd = LocalFremdesDepot.current
    // Laufende Kosten der ETFs (5.94) aus der Durchschau, je Fonds einmal am Tag abgefragt
    val etfs = valuation.positions.filter { !it.position.isDerivative && it.value > 0 && Symbols.typeOf(it.position.symbol) == AssetType.ETF }
        .map { it.position.symbol }.distinct()
    val ter by produceState(emptyMap<String, Double>(), etfs) { value = etfKosten(state, etfs) }
    // Laender der Fonds fuer die Fremdwaehrung, wie die Waehrungen auf der Seite Streuung
    val etfLaender by produceState<Map<String, Map<String, Double>>>(emptyMap(), etfs) {
        value = app.tryfolio.market.ohneAbbruch { state.etfLaender(valuation.positions) }.getOrNull()?.first ?: emptyMap()
    }
    // Laenderverteilung (0.81) erst, wenn die Laender der Fonds da sind, sonst stuende kurz eine falsche Ampel da
    val laenderBereit = etfs.isEmpty() || etfLaender.isNotEmpty()
    val laenderSchluessel = valuation.positions.joinToString("|") { "${it.key}:${it.qty}" }
    val laender by produceState<app.tryfolio.engine.DepotStreuung.Bilanz?>(null, laenderBereit, laenderSchluessel, etfLaender) {
        value = if (!laenderBereit) null else DepotProfilLader.laenderBilanz(state, valuation.positions.filter { it.value > 0 && !it.position.isDerivative }, etfLaender)
    }
    val landName by produceState("", laender?.groesstes?.first) {
        val a2 = laender?.groesstes?.first
        val deutsch = app.tryfolio.i18n.I18n.locale.language == "de"
        value = if (a2 == null) "" else app.tryfolio.market.ohneAbbruch { state.globusKarte() }.getOrNull()?.nachA2(a2)?.name(deutsch) ?: a2
    }
    // Verkaufte Optionen zaehlen mit dem Betrag ihrer Verbindlichkeit zu den Hebelprodukten
    val werte = valuation.positions.filter { it.value > 0 || it.position.verkauft }.flatMap { vp ->
        val s = vp.position.symbol
        val typ = Symbols.typeOf(s)
        val w = DepotCheck.Wert(
            name = positionsName(vp.position),
            wert = kotlin.math.abs(vp.value),
            art = when {
                vp.position.isDerivative -> DepotCheck.Art.DERIVAT
                typ == AssetType.ETF -> DepotCheck.Art.ETF
                typ == AssetType.CRYPTO -> DepotCheck.Art.KRYPTO
                typ == AssetType.STOCK -> DepotCheck.Art.AKTIE
                else -> DepotCheck.Art.SONST
            },
            waehrung = quotes[s]?.nativeCurrency?.takeIf { it.isNotBlank() } ?: Symbols.find(s)?.currency ?: "EUR",
            branche = Catalog.industryOf(s)?.let { S.industryName(it) } ?: Symbols.find(s)?.sector?.takeIf { it.isNotBlank() }?.let { S.sectorName(it) },
            ergebnisProzent = vp.profitPct,
            ter = if (vp.position.isDerivative) null else ter[s],
            terVorher = if (vp.position.isDerivative || ter[s] == null) null else state.terVorher(s),
            symbol = if (vp.position.isDerivative) "" else s,
            verkauft = vp.position.verkauft,
        )
        // Bei Personen: Optionen auf einen Wert als eigenes Hebelprodukt
        val opt = fremd?.optionen?.get(vp.position.symbol) ?: 0.0
        if (opt <= 0 || opt >= w.wert) listOf(w)
        else listOf(w.copy(wert = w.wert - opt), w.copy(wert = opt, art = DepotCheck.Art.DERIVAT))
    }
    // Eigene Regeln und Auswertung der Thesen (seit 5.91) auch bei leerem Depot
    if (werte.isEmpty()) {
        ToolNote(S.ptNoPositions)
        if (fremd == null) { EigeneRegeln(state); AnlegerprofilTeil(account.transactions, onOpen); Selbstcheck() }
        return
    }
    val seit = System.currentTimeMillis() - 365L * 86_400_000L
    // Uebernommene Positionen sind keine Orders der App und kosten nichts
    val orders = account.transactions.filter { (it.type == TxType.BUY || it.type == TxType.SELL) && it.ts >= seit && !it.via.startsWith("IMPORT") }
    val befunde = DepotCheck.pruefen(
        // Reserve ist nur das Guthaben, das verkaufte Optionen nicht binden
        werte, account.cash - account.gebunden, orders.sumOf { it.fee }, orders.sumOf { it.qty * it.price }, orders.size, account.plans.size,
        heim = fremd?.heim ?: app.tryfolio.engine.Regionen.heimWaehrung(), mitKonto = fremd == null, etf = { s -> etfLaender[s] }, laender = laender,
    )
    // Punkte mit Ampel zaehlen in der Summe, graue Hinweise stehen dahinter: Zeilen = bewertet + Hinweise
    val zaehlung = DepotCheck.zaehlung(befunde)
    // [7b] Die Kopfzeile nennt alle Ampeln: grün von bewertet, dazu kritisch, Achtung und Hinweise (jede Zahl aus den Zeilen)
    val kopf = S.dcSummary(zaehlung.gut, zaehlung.bewertet) + listOfNotNull(
        zaehlung.kritisch.takeIf { it > 0 }?.let { Runde7bTexte.t("d.dcKritisch", it.toString()) },
        zaehlung.achtung.takeIf { it > 0 }?.let { Runde7bTexte.t("d.dcAchtung", it.toString()) },
        when (zaehlung.hinweise) {
            0 -> null
            1 -> Runde7bTexte.t("d.dcHinweis1")
            else -> Runde7bTexte.t("d.dcHinweise", zaehlung.hinweise.toString())
        },
    ).let { if (it.isEmpty()) "" else Runde7bTexte.t("d.dcDazu", it.joinToString(", ")) }
    Text(
        kopf, style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 4.dp),
    )
    // Verteilung der Ampeln als ein Balken
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 6.dp).height(6.dp).clip(RoundedCornerShape(3.dp))) {
        listOf(
            DepotCheck.Stufe.GUT to signal.up, DepotCheck.Stufe.ACHTUNG to signal.warn,
            DepotCheck.Stufe.KRITISCH to signal.down, DepotCheck.Stufe.HINWEIS to MaterialTheme.colorScheme.surfaceContainerHighest,
        ).forEach { (stufe, f) ->
            val n = befunde.count { it.stufe == stufe }
            if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(f))
        }
    }
    befunde.forEach { b ->
        val farbe = ampelFarbe(b.stufe, signal, MaterialTheme.colorScheme.onSurfaceVariant)
        // Die groesste Einzelposition steht mit allen Anteilen auf der Seite Streuung
        val zurStreuung = b.regel == DepotCheck.Regel.GROESSTE
        val prozent = Fmt.pct(b.anteil * 100, if (b.regel == DepotCheck.Regel.KOSTEN || b.regel == DepotCheck.Regel.FONDSKOSTEN || b.regel == DepotCheck.Regel.TER_GESTIEGEN) 2 else 0)
        // Position, Branche: Kurzname und Zahl rechts in der Kopfzeile, wie bei den anderen Kennzahlzeilen
        val imKopf = b.regel == DepotCheck.Regel.GROESSTE || b.regel == DepotCheck.Regel.BRANCHE
        val land = b.regel == DepotCheck.Regel.LAND
        CheckZeile(
            b.stufe, farbe, if (land) tA("land.titel") else S.dcTitle(b.regel.name), if (land) tA("land.info") else S.dcExplain(b.regel.name),
            kopfNamen = if (imKopf) namenKandidaten(b.name) else emptyList(), kopfWert = if (imKopf) prozent else null,
            weiter = if (zurStreuung) ({ onSeite(PortfolioTool.DIVERSIFICATION) }) else null,
        ) {
            if (land) Text(tA("land.wert", prozent, landName.ifBlank { b.name }, Fmt.num(laender?.effektiv ?: 0.0, 1)), style = MaterialTheme.typography.bodyMedium, color = farbe)
            else if (!imKopf) Text(S.dcValue(b.regel.name, prozent, if (b.regel == DepotCheck.Regel.FONDSKOSTEN) Fmt.euro(b.anzahl.toDouble(), 0) else b.name, b.anzahl), style = MaterialTheme.typography.bodyMedium, color = farbe)
            grenzeText(b.regel)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (b.regel == DepotCheck.Regel.GROESSTE && b.anzahl > 1) Text(S.dcEinzelwerte(b.anzahl), style = MaterialTheme.typography.bodySmall, color = farbe)
            if (b.regel == DepotCheck.Regel.FONDSKOSTEN && b.name.isNotBlank()) NamenZusatz(S.dcTeuersten, namenKandidaten(b.name))
            // Mehrere betroffene Positionen: Namen in einem Satz, bricht an den Wortgrenzen um
            if (b.namenListe.isNotEmpty()) Text(b.namenListe.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    ToolNote(S.dcNote)
    if (fremd == null) { EigeneRegeln(state); AnlegerprofilTeil(account.transactions, onOpen); Selbstcheck() }
}

private fun tA(k: String, vararg w: String): String =
    app.tryfolio.i18n.AuswertungTexte.text(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, k, w.toList())

// Grenze der Regel neben dem Messwert, aus denselben Konstanten wie die Rechnung (DepotCheck). Ohne Zeile: Regeln ohne Zahlengrenze.
private fun grenzeText(r: DepotCheck.Regel): String? {
    fun p(a: Double, stellen: Int = 0) = Fmt.pct(a * 100, stellen)
    return when (r) {
        DepotCheck.Regel.GROESSTE -> tA("g.GROESSTE", p(DepotCheck.POSITION_HINWEIS), p(DepotCheck.POSITION_DEUTLICH), p(DepotCheck.POSITION_KRITISCH))
        DepotCheck.Regel.ANZAHL -> tA("g.ANZAHL", DepotCheck.ANZAHL_HINWEIS.toString(), p(DepotCheck.ETF_GESTREUT))
        DepotCheck.Regel.BRANCHE -> tA("g.BRANCHE", p(DepotCheck.BRANCHE_ACHTUNG), p(DepotCheck.BRANCHE_KRITISCH))
        DepotCheck.Regel.WAEHRUNG -> tA("g.WAEHRUNG", p(DepotCheck.FREMD_ACHTUNG))
        DepotCheck.Regel.HEBEL -> tA("g.HEBEL", p(DepotCheck.HEBEL_ACHTUNG), p(DepotCheck.HEBEL_KRITISCH))
        DepotCheck.Regel.KRYPTO -> tA("g.KRYPTO", p(DepotCheck.KRYPTO_ACHTUNG), p(DepotCheck.KRYPTO_KRITISCH))
        DepotCheck.Regel.KOSTEN -> tA("g.KOSTEN", p(DepotCheck.KOSTEN_ACHTUNG, 1), p(DepotCheck.KOSTEN_KRITISCH, 1))
        DepotCheck.Regel.FONDSKOSTEN -> tA("g.FONDSKOSTEN", Fmt.pct(DepotCheck.TER_ACHTUNG, 1), Fmt.pct(DepotCheck.TER_KRITISCH, 1))
        DepotCheck.Regel.RESERVE -> tA("g.RESERVE", p(DepotCheck.RESERVE_MIN), p(DepotCheck.RESERVE_MAX))
        DepotCheck.Regel.LAND -> tA("g.LAND", Fmt.num(DepotCheck.LAENDER_ACHTUNG, 1), Fmt.num(DepotCheck.LAENDER_KRITISCH, 1))
        DepotCheck.Regel.VERLUSTE -> tA("g.VERLUSTE", Fmt.pct(DepotCheck.VERLUST_TIEF, 0))
        DepotCheck.Regel.TER_GESTIEGEN, DepotCheck.Regel.SPARPLAN -> null
    }
}

private fun ampelFarbe(s: DepotCheck.Stufe, signal: Signal, grau: Color): Color = when (s) {
    DepotCheck.Stufe.GUT -> signal.up
    DepotCheck.Stufe.ACHTUNG -> signal.warn
    DepotCheck.Stufe.KRITISCH -> signal.down
    DepotCheck.Stufe.HINWEIS -> grau
}

// Fassungen eines Anzeigenamens, laengste zuerst, ohne Fonds- und Rechtsformzusaetze
private fun namenKandidaten(name: String): List<String> = namensKuerzungen(name).sortedByDescending { it.length }

private fun ampelZeichen(s: DepotCheck.Stufe): String = when (s) {
    DepotCheck.Stufe.GUT -> AmpelZeichen.GUT
    DepotCheck.Stufe.ACHTUNG -> AmpelZeichen.ACHTUNG
    DepotCheck.Stufe.KRITISCH -> AmpelZeichen.KRITISCH
    DepotCheck.Stufe.HINWEIS -> AmpelZeichen.HINWEIS
}

// Zeile des Checks: Ampel, Titel (mit Kurzname und Zahl rechts, wenn kopfWert gesetzt ist), darunter der Befund. Die
// Erklaerung steht hinter dem Info-Symbol und oeffnet auch per Tipp auf die Zeile; weiter fuehrt zu einer Seite der App.
@Composable
private fun CheckZeile(
    stufe: DepotCheck.Stufe, farbe: Color, titel: String, erklaerung: String,
    kopfNamen: List<String>, kopfWert: String?, weiter: (() -> Unit)?,
    inhalt: @Composable () -> Unit,
) {
    var offen by rememberBlattOffen("DepotCheckTool:offen#1")
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable { offen = true }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        AmpelPunkt(ampelZeichen(stufe), farbe, Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (kopfWert != null) KopfNamenWert(titel, kopfNamen, kopfWert, farbe)
            else Text(titel, style = MaterialTheme.typography.titleSmall)
            inhalt()
        }
        if (weiter != null) ChevronRight(Modifier.padding(start = 8.dp, top = 4.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = weiter).beschreibung(titel))
    }
    if (offen) MarktInfoBlatt(titel, erklaerung) { offen = false }
}

// Titel links (darf umbrechen), rechts in einer Zeile der laengste Name, der neben den Titel passt, und die Zahl
@Composable
private fun KopfNamenWert(titel: String, namen: List<String>, wert: String, farbe: Color) {
    val titelStil = MaterialTheme.typography.titleSmall
    val stil = MaterialTheme.typography.bodyMedium
    val messer = rememberTextMeasurer()
    val abstand = with(LocalDensity.current) { 12.dp.roundToPx() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val breite = constraints.maxWidth
        // Der Titel behaelt mindestens sein laengstes Wort neben dem Wert. Reicht der Platz dafuer nicht (grosse Systemschrift),
        // steht Name und Zahl rechtsbuendig unter dem Titel, nie ein Wort mitten getrennt.
        val (rechts, darunter) = remember(titel, namen, wert, breite, stil, titelStil) {
            fun w(t: String, s: androidx.compose.ui.text.TextStyle) = messer.measure(t, s, softWrap = false).size.width
            val titelB = w(titel, titelStil)
            val wortB = titel.split(' ').maxOf { w(it, titelStil) }
            val wertB = w(wert, stil)
            fun rb(n: String) = w("$n  $wert", stil)
            val neben = breite - abstand - wortB
            val frei = breite - abstand - maxOf(wortB, minOf(titelB, (breite * 0.4f).toInt()))
            var darunter = false
            var name = namen.firstOrNull { rb(it) <= frei }
            if (name == null) {
                val kurz = namen.lastOrNull()
                if (kurz != null && rb(kurz) <= neben) name = kurz
                else if (wertB <= neben) name = ""
                else { darunter = true; name = namen.firstOrNull { rb(it) <= breite }.orEmpty() }
            }
            (if (name.isEmpty()) wert else "$name  $wert") to darunter
        }
        val text = buildAnnotatedString {
            append(rechts.substring(0, rechts.length - wert.length))
            withStyle(SpanStyle(color = farbe)) { append(wert) }
        }
        if (darunter) {
            Column(Modifier.fillMaxWidth()) {
                Text(titel, style = titelStil)
                Text(text, style = stil, color = MaterialTheme.colorScheme.onSurface, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
            }
        } else Row(verticalAlignment = Alignment.Top) {
            Text(titel, style = titelStil, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(text, style = stil, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        }
    }
}

// Zeile unter dem Titel: Bezeichnung links, rechts der Kurzname in einer Zeile
@Composable
private fun NamenZusatz(label: String, namen: List<String>) {
    val stil = MaterialTheme.typography.bodySmall
    val messer = rememberTextMeasurer()
    val abstand = with(LocalDensity.current) { 12.dp.roundToPx() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val breite = constraints.maxWidth
        val name = remember(label, namen, breite, stil) {
            val frei = breite - abstand - messer.measure(label, stil, maxLines = 1, softWrap = false).size.width
            namen.firstOrNull { messer.measure(it, stil, maxLines = 1, softWrap = false).size.width <= frei } ?: namen.lastOrNull().orEmpty()
        }
        Row {
            Text(label, style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            Text(name, style = stil, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        }
    }
}

// Anlegerprofil aus den eigenen Trades (5.94), mit Ampel wie die Regeln oben.
@Composable
private fun AnlegerprofilTeil(txs: List<app.tryfolio.data.Transaction>, onOpen: (String) -> Unit) {
    val signal = LocalSignal.current
    val befunde = androidx.compose.runtime.remember(txs, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { Anlegerprofil.auswerten(txs) }
    SectionHeader(S.apUeberschrift)
    if (befunde.none { it.merkmal == Anlegerprofil.Merkmal.TREFFER }) ToolNote(S.apZuWenig)
    befunde.forEach { b ->
        val farbe = ampelFarbe(b.stufe, signal, MaterialTheme.colorScheme.onSurfaceVariant)
        val (a, z) = when (b.merkmal) {
            Anlegerprofil.Merkmal.HALTEDAUER -> Fmt.num(b.wert, 0) to ""
            Anlegerprofil.Merkmal.TREFFER, Anlegerprofil.Merkmal.HEBEL -> Fmt.pct(b.wert * 100, 0) to ""
            Anlegerprofil.Merkmal.CHANCE_RISIKO -> Fmt.num(b.wert, 1) to Fmt.signedPct(b.wert2, 1)
            Anlegerprofil.Merkmal.DISPOSITION -> Fmt.num(b.wert, 0) to Fmt.num(b.wert2, 0)
            Anlegerprofil.Merkmal.HAEUFIGKEIT -> Fmt.num(b.wert, 1) to ""
            Anlegerprofil.Merkmal.NACHKAUF -> "" to ""
        }
        CheckZeile(b.stufe, farbe, S.apTitel(b.merkmal.name), S.apErklaerung(b.merkmal.name), emptyList(), null, null) {
            // Unter einem Monat Verlauf steht die Zahl der Orders seit dem ersten Geschaeft statt einer Rate pro Monat
            val kurz = b.merkmal == Anlegerprofil.Merkmal.HAEUFIGKEIT && b.wert2 < 1.0
            val haltKurz = b.merkmal == Anlegerprofil.Merkmal.HALTEDAUER && app.tryfolio.engine.Runde9bLogik.unterEinemTag(b.wert)
            Text(
                when {
                    kurz -> app.tryfolio.i18n.Runde9bTexte.t("ap.haeufigKurz", b.zahl.toString())
                    haltKurz -> app.tryfolio.i18n.Runde9bTexte.t("ap.haltKurz", b.zahl.toString())
                    else -> S.apWert(b.merkmal.name, a, z, b.zahl)
                },
                style = MaterialTheme.typography.bodyMedium, color = farbe,
            )
        }
        // Gewinnfaktor und Schnitt derselben Verkaeufe stehen im Depotverlauf
        if (b.merkmal == Anlegerprofil.Merkmal.TREFFER) NavRow(S.ptClosedSales, S.dp("ap.zuVerkaeufenUnter")) { onOpen(SEITEN_PRAEFIX + DEPOTVERLAUF_VERKAEUFE) }
    }
    HinweisInfo(S.apHinweis)
}

// Selbstcheck (5.94): Aussagen zum Abhaken, die keine Zahl der App pruefen kann. Nur fuer diese Seite gemerkt.
@Composable
private fun Selbstcheck() {
    val fragen = S.scFragen
    val an = rememberSaveable(saver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<Int>, Int>(save = { it.toList() }, restore = { mutableStateListOf(*it.toTypedArray()) })) {
        mutableStateListOf<Int>()
    }
    SectionHeader(S.scTitel)
    Text(S.scStand(an.size, fragen.size), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp))
    fragen.forEachIndexed { i, f ->
        val gesetzt = i in an
        Row(
            Modifier.fillMaxWidth().clickable { if (gesetzt) an.remove(i) else an.add(i) }.padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = gesetzt, onCheckedChange = { if (gesetzt) an.remove(i) else an.add(i) }, modifier = Modifier.beschreibung(f))
            Text(f, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}
