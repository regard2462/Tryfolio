package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.i18n.S
import app.tryfolio.i18n.WikiArtikelTexte
import app.tryfolio.market.WikiArtikel
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.ui.umbruch.Text

// Beschreibung im Abschnitt "Informationen" der Wertpapierseite in drei Stufen:
// 1. zugeklappt: gekuerzter Auszug mit kleinem Pfeil, kein Link.
// 2. aufgeklappt: der ganze Auszug, darunter klein in Quellenzeilen-Stil "Ganzen Artikel lesen" und der Link "Wikipedia".
// 3. nach Tipp auf "Ganzen Artikel lesen": der ganze Wikipedia-Artikel an dieser Stelle in der Seite (Text aus der
//    Schnittstelle der Wikipedia, market/WikiArtikel.kt), am Ende der Link "Wikipedia" und ein Pfeil zurueck zu Stufe 2.
// Waehrend des Ladens steht der ganze Auszug mit einem dezenten Hinweis da; scheitert das Laden, bleibt der ganze Auszug
// ohne Fehlerblock und "Ganzen Artikel lesen" versucht es erneut. Den Browser oeffnet nur der Link "Wikipedia".

internal sealed class ArtikelBlock {
    class Kopf(val ebene: Int, val titel: String) : ArtikelBlock()
    class Absatz(val text: String) : ArtikelBlock()
}

internal fun artikelBloecke(a: WikiArtikel.Artikel): List<ArtikelBlock> = buildList {
    for (s in a.abschnitte) {
        if (s.ebene > 0 && s.titel.isNotBlank()) add(ArtikelBlock.Kopf(s.ebene, s.titel))
        for (p in s.absaetze) add(ArtikelBlock.Absatz(p.replace(Char(0x00AD).toString(), "")))
    }
}

// Was der Abschnitt zeigt: gekuerzter Auszug (Stufe 1), ganzer Auszug mit den Zeilen darunter (Stufe 2, auch nach Ladefehler
// oder bei uebersetztem Auszug), ganzer Auszug mit Ladehinweis oder der ganze Artikel (Stufe 3)
internal enum class BeschreibungAnsicht { AUSZUG_KURZ, AUSZUG_GANZ, LAEDT, ARTIKEL }

internal fun beschreibungAnsicht(offen: Boolean, ganz: Boolean, artikelMoeglich: Boolean, ergebnis: WikiArtikel.Ergebnis?): BeschreibungAnsicht = when {
    !offen -> BeschreibungAnsicht.AUSZUG_KURZ
    !ganz || !artikelMoeglich -> BeschreibungAnsicht.AUSZUG_GANZ
    ergebnis == null -> BeschreibungAnsicht.LAEDT
    ergebnis.artikel == null -> BeschreibungAnsicht.AUSZUG_GANZ
    else -> BeschreibungAnsicht.ARTIKEL
}

// artikelUrl: Adresse des Wikipedia-Artikels (leer: kein Artikel). artikelZeigen false: der Auszug bleibt, etwa wenn er
// uebersetzt gezeigt wird. offen: Stufe 2 oder 3. ganz: Stufe 3. laden: Abruf des Artikels (sprache, titel).
// onUmschalten: Stufe 1 und 2 wechseln (von 3 zurueck auf 1). onGanz(true): Stufe 3, onGanz(false): zurueck auf Stufe 2.
@Composable
internal fun BeschreibungInline(
    auszug: String,
    offen: Boolean,
    ganz: Boolean,
    artikelUrl: String,
    // Zeitpunkt der letzten Bearbeitung des Artikels (Millisekunden), 0 ohne Angabe, -1: kein Wikipedia-Text
    artikelStand: Long = -1L,
    artikelZeigen: Boolean,
    laden: suspend (String, String) -> WikiArtikel.Ergebnis,
    onUmschalten: () -> Unit,
    onGanz: (Boolean) -> Unit,
) {
    val sprache = remember(artikelUrl) { WikiArtikel.sprache(artikelUrl) }
    val titel = remember(artikelUrl) { WikiQuellen.titelAusAdresse(artikelUrl) }
    val moeglich = sprache != null && titel != null
    val artikelMoeglich = moeglich && artikelZeigen
    var versuch by remember(artikelUrl) { mutableStateOf(0) }
    var ergebnis by remember(artikelUrl) {
        mutableStateOf(if (sprache != null && titel != null) WikiArtikel.imSpeicher(sprache, titel)?.let { WikiArtikel.Ergebnis(it, WikiArtikel.Fehler.KEINER) } else null)
    }
    LaunchedEffect(artikelUrl, offen, ganz, versuch) {
        if (!offen || !ganz || sprache == null || titel == null || ergebnis?.artikel != null) return@LaunchedEffect
        ergebnis = null
        ergebnis = ohneAbbruch { laden(sprache, titel) }.getOrNull() ?: WikiArtikel.Ergebnis(null, WikiArtikel.Fehler.NETZ)
    }
    val ansicht = beschreibungAnsicht(offen, ganz, artikelMoeglich, ergebnis)
    val links = externeLinks()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val browser: () -> Unit = { runCatching { links.openUri(artikelUrl) } }
    Column(Modifier.fillMaxWidth()) {
        if (ansicht == BeschreibungAnsicht.ARTIKEL) {
            val bloecke = remember(ergebnis) { ergebnis?.artikel?.let { artikelBloecke(it) }.orEmpty() }
            Column(Modifier.fillMaxWidth().clickable { onGanz(false) }) {
                for (b in bloecke) when (b) {
                    is ArtikelBlock.Kopf -> Text(
                        b.titel,
                        style = if (b.ebene == 1) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp),
                    )
                    is ArtikelBlock.Absatz -> Text(
                        b.text, style = MaterialTheme.typography.bodyLarge, lineHeight = 24.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 5.dp),
                    )
                }
            }
            // Ende des Artikels: Link Wikipedia, Pfeil zurueck zu Stufe 2
            ZeilenUnten(onZu = { onGanz(false) }) {
                BrowserZeile(browser)
            }
        } else {
            GekuerzterText(auszug, ansicht != BeschreibungAnsicht.AUSZUG_KURZ, immerAufklappbar = artikelMoeglich, onClick = onUmschalten)
            if (ansicht == BeschreibungAnsicht.LAEDT) {
                Text(
                    WikiArtikelTexte.t("laedt"), style = MaterialTheme.typography.labelSmall, color = grau,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            // Stufe 2: zwei kleine Zeilen im Stil der Quellenzeilen
            if (ansicht != BeschreibungAnsicht.AUSZUG_KURZ && moeglich) {
                ZeilenUnten(onZu = onUmschalten) {
                    // Zahlen im Auszug stammen aus dem Artikel und koennen aelter sein als die Kennzahlen der Seite
                    if (artikelStand >= 0L) Text(
                        if (artikelStand > 0L) WikiArtikelTexte.t("stand", Fmt.date(artikelStand)) else WikiArtikelTexte.t("stand.leer"),
                        style = MaterialTheme.typography.labelMedium, color = grau,
                        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
                    )
                    if (artikelMoeglich && ansicht == BeschreibungAnsicht.AUSZUG_GANZ) {
                        // Wie "Text anzeigen" im Blatt der Nachrichten
                        Text(
                            WikiArtikelTexte.t("ganz"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                            modifier = Modifier.padding(horizontal = 20.dp).textKlick(0.dp) { versuch++; onGanz(true) }.padding(vertical = 8.dp),
                        )
                    }
                    BrowserZeile(browser)
                }
            }
        }
    }
}

// "Wikipedia · Im Browser öffnen" im Aufbau der Zeile "Im Browser öffnen" im Blatt der Nachrichten (labelMedium, graue Schrift,
// Tippflaeche mit 8 dp oben und unten); die Adresse ist die des Artikels, aus dem der Text stammt
@Composable
private fun BrowserZeile(onClick: () -> Unit) {
    Text(
        WikiArtikelTexte.t("link") + " \u00B7 " + S.openInBrowser, style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).textKlick(0.dp, onClick = onClick).padding(vertical = 8.dp),
    )
}

// Zeilen am Ende der Beschreibung links, rechts ein kleiner Pfeil nach oben zum Zuklappen
@Composable
private fun ZeilenUnten(onZu: () -> Unit, zeilen: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.padding(top = 2.dp)) { zeilen() }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.clickable(onClick = onZu).heightIn(min = 44.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChevronDown(Modifier.rotate(180f), width = 11.dp)
        }
    }
}
