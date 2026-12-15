package app.tryfolio.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Constraints
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import app.tryfolio.market.Symbols

// Text in voller Schriftgroesse, bricht um, wenn er nicht in eine Zeile passt. Lesbare Schrift wird nie kleiner.
@Composable
fun VollText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
) = Text(text, modifier = modifier, style = style, color = color, textAlign = textAlign)

// Schrift schrumpft hoechstens bis zur Haelfte, bis die Zeile passt. Nur fuer Zahlen in Grafiken und die grosse
// Summe auf der Startseite, nie fuer Lesetext. Gezeichnet wird erst die passende Groesse, damit nichts springt.
@Composable
fun SchrumpfText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
) {
    var skala by remember(text, style) { mutableFloatStateOf(1f) }
    var fertig by remember(text, style) { mutableStateOf(false) }
    val basis = if (style.fontSize.isSpecified) style.fontSize else 14.sp
    Text(
        text,
        modifier = modifier.drawWithContent { if (fertig) drawContent() },
        style = style.copy(fontSize = basis * skala, letterSpacing = if (style.letterSpacing.isSpecified) style.letterSpacing * skala else style.letterSpacing),
        color = color,
        textAlign = textAlign,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        onTextLayout = { r ->
            if (r.hasVisualOverflow && skala > 0.5f) skala = (skala - 0.05f).coerceAtLeast(0.5f) else fertig = true
        },
    )
}

private val FONDS = Regex("\\b(UCITS|ETF|ETC|ETN)\\b|\\((Acc|Dist|Inc)\\)", RegexOption.IGNORE_CASE)
private val FONDS_ZUSATZ = Regex(
    "\\b(UCITS|ETF|ETC|ETN|Accumulating|Accumulation|Distributing|Distribution|thesaurierend|ausschüttend|Acc|Dist|1C|1D|Shares)\\b\\.?|\\((Acc|Dist|Inc|[A-Z]{3}\\s*(Acc|Dist|Hedged)?)\\)|" +
        "\\b(USD|EUR|GBP|CHF|JPY)\\b(?=\\s*(\\(|Acc|Dist|Hedged|$))|\\bHedged\\b",
    RegexOption.IGNORE_CASE,
)

// „Sprott Junior Copper Miners UCITS ETF“ wird „Sprott Junior Copper Miners“. Firmennamen bleiben, wie sie sind.
fun kurzerFondsname(name: String): String {
    if (!FONDS.containsMatchIn(name)) return name
    val kurz = name.replace(FONDS_ZUSATZ, " ").replace(Regex("\\s*[-–]\\s*$"), "").replace(Regex("\\s+"), " ").trim().trimEnd('-', '–', ',').trim()
    return kurz.ifBlank { name }
}

private val RECHTSFORM = Regex(
    "[,\\s]+(Inc\\.?|Incorporated|Corp\\.?|Corporation|Co\\.?|Company|Ltd\\.?|Limited|plc|PLC|AG|SE|N\\.?V\\.?|S\\.?A\\.?|A/S|ASA|AB|Oyj|S\\.?p\\.?A\\.?|KGaA|GmbH|& Co\\.?|Holdings?|Group|Class [A-C]|Cl\\.? [A-C]|Reg\\.?|Registered Shares|Vz\\.?|St\\.?)\\s*$",
    RegexOption.IGNORE_CASE,
)

// Fassungen eines Namens, laengste zuerst: der ganze Name, ohne Fonds-Beiwerk, ohne Rechtsform am Ende, ohne "The".
// Jede Fassung ist ein vollstaendiger Name; es faellt kein Wort des Namens weg und kein Wort wird angeschnitten.
fun namensKuerzungen(name: String): List<String> {
    // [Rollen] Reine Funktion des Namens, aber mit mehreren Regex je Aufruf: gemerkt, damit eine Zeile, die beim Rollen
    // neu entsteht, nicht jedes Mal von vorn rechnet
    synchronized(KUERZUNGS_SPEICHER) { KUERZUNGS_SPEICHER[name] }?.let { return it }
    val neu = namensKuerzungenRechnen(name)
    // Voll: von vorn anfangen (einfacher Speicher ohne Rangfolge, laeuft auch in der iOS-Fassung)
    synchronized(KUERZUNGS_SPEICHER) { if (KUERZUNGS_SPEICHER.size >= 3000) KUERZUNGS_SPEICHER.clear(); KUERZUNGS_SPEICHER[name] = neu }
    return neu
}

private val KUERZUNGS_SPEICHER = HashMap<String, List<String>>()

// [Rollen] Breite eines einzeiligen Texts in Pixeln, je Text, Schrift und Dichte gemerkt. Eine Zeile, die beim schnellen
// Rollen wieder ins Bild kommt, misst ihren Text nicht noch einmal (Messen laeuft sonst bei jedem Neuaufbau der Zeile).
internal object TextBreiten {
    private data class Schluessel(val text: String, val stil: TextStyle, val dichte: Density)
    private val speicher = HashMap<Schluessel, Int>()

    fun breite(messer: TextMeasurer, text: String, stil: TextStyle, dichte: Density): Int {
        val k = Schluessel(text, stil, dichte)
        synchronized(speicher) { speicher[k] }?.let { return it }
        val b = messer.measure(text, stil, maxLines = 1, softWrap = false).size.width
        synchronized(speicher) { if (speicher.size >= 4000) speicher.clear(); speicher[k] = b }
        return b
    }
}

private fun namensKuerzungenRechnen(name: String): List<String> {
    val aus = LinkedHashSet<String>()
    var n = name.trim()
    aus += n
    n = kurzerFondsname(n); aus += n
    while (true) {
        val ohne = n.replace(RECHTSFORM, "").trim().trimEnd(',', '-', '–', '&').trim()
        if (ohne.isEmpty() || ohne == n) break
        n = ohne; aus += n
    }
    if (n.startsWith("The ", ignoreCase = true) && n.length > 4) { n = n.substring(4); aus += n }
    return aus.filter { it.isNotBlank() }
}

// Ohne Auslassungszeichen, ohne kleinere Schrift und ohne angeschnittene Namen: Es steht die laengste Fassung des Namens,
// die in eine Zeile passt (ganzer Name, ohne Fonds-Beiwerk, ohne Rechtsform). Passt keine, bricht die kuerzeste Fassung
// um und steht ganz da. zusatz bleibt immer stehen.
@Composable
fun NamenText(
    name: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    zusatz: String = "",
) {
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    BoxWithConstraints(modifier) {
        val breite = constraints.maxWidth
        val text = remember(name, zusatz, breite, style) {
            // Ein Datum im Namen ("04. Dez.") bricht nie zwischen Tag und Monat um
            val ganz = app.tryfolio.engine.RoemischeZiffern.korrigieren(app.tryfolio.engine.Runde14z.datumZusammen(name))
            val k = namensKuerzungen(ganz)
            if (breite == Constraints.Infinity) ganz + zusatz
            else (k.firstOrNull { TextBreiten.breite(messer, it + zusatz, style, dichte) <= breite } ?: k.lastOrNull() ?: ganz) + zusatz
        }
        Text(text, style = style, color = color)
    }
}

// Die erste Fassung, die in voller Schriftgroesse in eine Zeile passt. Passt keine, bricht die letzte um.
@Composable
fun PassenderText(
    kandidaten: List<String>,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
) {
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    BoxWithConstraints(modifier) {
        val breite = constraints.maxWidth
        val text = remember(kandidaten, breite, style) {
            if (breite == Constraints.Infinity) kandidaten.firstOrNull().orEmpty()
            else kandidaten.firstOrNull { TextBreiten.breite(messer, it, style, dichte) <= breite } ?: kandidaten.lastOrNull().orEmpty()
        }
        VollText(text, style = style, color = color)
    }
}

// Grosser Betrag beim Eintippen (Sparplan, Order, Ueberweisung, Wecker): einzeilig in voller Groesse, Zahl und
// Einheit haengen ueber das geschuetzte Leerzeichen zusammen (5.94).
@Composable
fun BetragText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
) {
    Text(text, modifier = modifier, style = style, color = color, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
}

// Katalogname wie auf der Seite des Werts, sonst der gekuerzte Name von der Boerse.
fun kurzName(symbol: String, name: String): String = Symbols.find(symbol)?.name ?: kurzerFondsname(name.ifBlank { symbol })
