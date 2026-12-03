package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.tryfolio.AppState
import app.tryfolio.engine.OrgGrafik
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.OrgGrafikTexte
import app.tryfolio.i18n.S
import kotlin.math.max
import kotlin.math.min

// Vollbild-Blatt mit dem Organigramm als Grafik (0.80), geoeffnet ueber das Symbol im Kopf des Organigramms. Gleiche Gesten wie
// das Netz: Verschieben, Zoom mit zwei Fingern, Doppeltipp wechselt zwischen ganzer Zeichnung und lesbarer Groesse. Ein Tipp auf
// einen Kasten oder eine Zeile darin tut dasselbe wie in der Liste (onZiel, Infoblatt hier selbst); Gruppen und Listen klappen in der Grafik selbst auf.
// SVG-Export in der Kopfzeile.

private const val LESBAR = 0.8f

// modell: baut das Modell aus den Schluesseln der aufgeklappten Gruppen. schluessel: aendert sich mit den Daten, dann baut das
// Blatt neu. dateiBasis: Teil des Dateinamens beim Export.
@Composable
internal fun OrgGrafikBlatt(
    state: AppState, titel: String, dateiBasis: String, schluessel: Any?, modell: (Set<String>) -> OrgGrafik.Modell,
    onZiel: (OrgGrafik.Ziel) -> Unit, onZu: () -> Unit, rahmen: ((OrgGrafik.Modell) -> OrgRahmenAngaben)? = null,
) {
    Dialog(onDismissRequest = onZu, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            OrgGrafikInhalt(state, titel, dateiBasis, schluessel, modell, onZiel, onZu, rahmen)
        }
    }
}

@Composable
private fun OrgGrafikInhalt(
    state: AppState, titel: String, dateiBasis: String, schluessel: Any?, modell: (Set<String>) -> OrgGrafik.Modell,
    onZiel: (OrgGrafik.Ziel) -> Unit, onZu: () -> Unit, rahmen: ((OrgGrafik.Modell) -> OrgRahmenAngaben)?,
) {
    var offen by remember { mutableStateOf(emptySet<String>()) }
    val sprache = I18n.lang
    val modellJetzt = rememberUpdatedState(modell)
    val m = remember(offen, schluessel, sprache) { modellJetzt.value(offen) }

    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current.density
    val typo = MaterialTheme.typography
    val schrift = remember(messer, dichte, typo) {
        OrgSchrift(messer, typo.labelLarge, typo.titleSmall, typo.labelSmall, typo.labelMedium, typo.labelSmall, dichte)
    }
    // Gleiche Farben bleiben dasselbe Objekt, damit Verschieben und Zoomen die Formen nicht neu bauen
    val farben = netzFarben().let { c -> remember(c.text, c.flaeche, c.rand, c.grau, c.gutA, c.gutB, c.gutC, c.start, c.knoten, c.aufStart, c.ring) { c } }
    val inhalt = remember(m, schrift) { m.knoten.distinctBy { it.id }.associate { it.id to messeOrgKasten(schrift, it) } }
    val labels = remember(m, schrift) {
        m.kanten.withIndex().filter { !it.value.text.isNullOrBlank() }.associate { it.index to messeOrgLabel(schrift, it.value.text.orEmpty()) }
    }
    val an = remember(m, inhalt, labels) {
        OrgGrafik.anordnen(
            m, inhalt.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, labels.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) },
            OrgGrafik.Mass.fuer(dichte),
        )
    }
    val formen = remember(m, an, inhalt, labels, farben) { orgFormen(m, an, inhalt, labels, farben, dichte) }

    var skala by remember { mutableStateOf(1f) }
    var versatz by remember { mutableStateOf(Offset.Zero) }
    var flaeche by remember { mutableStateOf(IntSize.Zero) }
    var eingepasst by remember { mutableStateOf(false) }

    // Erste Anordnung: gesamte Grafik vollstaendig einpassen, ohne links oder rechts abzuschneiden; Doppeltipp zoomt auf lesbare Groesse
    LaunchedEffect(an, flaeche) {
        if (eingepasst || flaeche.width == 0 || an.kaesten.isEmpty()) return@LaunchedEffect
        val rand = 24f * dichte
        val ganz = min(1f, min(flaeche.width / (an.rechts - an.links + 2 * rand), flaeche.height / (an.unten - an.oben + 2 * rand)))
        skala = ganz
        versatz = Offset(
            (flaeche.width - (an.rechts + an.links) * ganz) / 2f,
            (flaeche.height - (an.unten + an.oben) * ganz) / 2f,
        )
        eingepasst = true
    }

    val anJetzt = rememberUpdatedState(an)
    val mJetzt = rememberUpdatedState(m)
    val inhaltJetzt = rememberUpdatedState(inhalt)
    val labelsJetzt = rememberUpdatedState(labels)
    val skalaJetzt = rememberUpdatedState(skala)
    val versatzJetzt = rememberUpdatedState(versatz)
    val flaecheJetzt = rememberUpdatedState(flaeche)
    val formenJetzt = rememberUpdatedState(formen)
    val farbenJetzt = rememberUpdatedState(farben)

    fun doppeltipp(p: Offset) {
        val a = anJetzt.value
        val fl = flaecheJetzt.value
        if (a.kaesten.isEmpty() || fl.width == 0) return
        val rand = 24f * dichte
        val ganz = min(1f, min(fl.width / (a.rechts - a.links + 2 * rand), fl.height / (a.unten - a.oben + 2 * rand)))
        val s = skalaJetzt.value
        if (s >= LESBAR - 0.01f && ganz < LESBAR - 0.01f) {
            skala = ganz
            versatz = Offset((fl.width - (a.rechts + a.links) * ganz) / 2f, (fl.height - (a.unten + a.oben) * ganz) / 2f)
        } else {
            val ziel = max(1f, s * 1.5f).coerceAtMost(3f)
            versatz = (versatzJetzt.value - p) * (ziel / s) + p
            skala = ziel
        }
    }

    // Infoblatt (Wikipedia und Verweise) zu einem Kasten ohne eigenes Blatt: gleicher Weg wie in der Liste
    var info by remember { mutableStateOf<OrgGrafik.Ziel.Info?>(null) }
    info?.let { z -> OrgInfoBlatt(state, z) { info = null } }

    fun tippe(z: OrgGrafik.Ziel) {
        if (z is OrgGrafik.Ziel.Umschalten) offen = if (z.schluessel in offen) offen - z.schluessel else offen + z.schluessel
        else if (z is OrgGrafik.Ziel.Info) info = z
        else onZiel(z)
    }

    // Export: Dateiname, solange die Ablage (Herunterladen, danach Teilen) offen ist; die Grafik dahinter ist die Vorschau
    var svgAblage by remember { mutableStateOf<String?>(null) }
    val rahmenJetzt = rememberUpdatedState(rahmen)
    svgAblage?.let { n ->
        GrafikAblage({
            // Der Export ist hell wie die anderen Bilder, die Zeichnung am Bildschirm folgt dem Thema der App
            val hell = helleExportFarben()
            val r = rahmenJetzt.value?.let { orgRahmen(it(mJetzt.value), mJetzt.value, hell, sprache == app.tryfolio.data.Lang.DE) }
            val hf = orgFormen(mJetzt.value, anJetzt.value, inhaltJetzt.value, labelsJetzt.value, hell, dichte)
            orgSvg(hf, anJetzt.value, hell, dichte, r).encodeToByteArray()
        }, n, "image/svg+xml") { svgAblage = null }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onZu) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
            Text(titel, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
            IconButton(enabled = an.kaesten.isNotEmpty(), onClick = { svgAblage = svgDateiname("tryfolio-organigramm", dateiBasis, NetzAnzeige.heute(), "organigramm") }) {
                Icon(Icons.Outlined.FileDownload, OrgGrafikTexte.t("export"), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { flaeche = it }) {
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { p ->
                                val w = (p - versatzJetzt.value) / skalaJetzt.value
                                orgZielAn(mJetzt.value, anJetzt.value, inhaltJetzt.value, w.x, w.y)?.let { tippe(it) }
                            },
                            onDoubleTap = { p -> doppeltipp(p) },
                        )
                    }
                    .pointerInput(Unit) {
                        // Mausrad (Windows, Linux): zur Mausposition hin zoomen, nach unten heraus
                        awaitPointerEventScope {
                            while (true) {
                                val ev = awaitPointerEvent()
                                if (ev.type != androidx.compose.ui.input.pointer.PointerEventType.Scroll) continue
                                val c = ev.changes.firstOrNull() ?: continue
                                val d = c.scrollDelta.y
                                if (d == 0f) continue
                                val alt = skalaJetzt.value
                                val neu = (alt * kotlin.math.exp(-d * 0.15f)).coerceIn(0.1f, 3f)
                                versatz = (versatzJetzt.value - c.position) * (neu / alt) + c.position
                                skala = neu
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { mitte, pan, zoom, _ ->
                            val alt = skalaJetzt.value
                            val neu = (alt * zoom).coerceIn(0.1f, 3f)
                            val faktor = neu / alt
                            versatz = (versatzJetzt.value - mitte) * faktor + mitte + pan
                            skala = neu
                        }
                    },
            ) {
                withTransform({
                    translate(versatz.x, versatz.y)
                    scale(skala, skala, pivot = Offset.Zero)
                }) { zeichneOrg(formen) }
            }
        }
    }
}
