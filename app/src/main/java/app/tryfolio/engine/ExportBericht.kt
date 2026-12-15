package app.tryfolio.engine

import app.tryfolio.i18n.BewertungsmodelleTexte
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.OffenlegungTexte
import app.tryfolio.i18n.Erwartung083Texte
import app.tryfolio.i18n.Qualitaet083Texte
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Export einer Aktie: Kurzuebersicht (eine Seite) und Bericht (mehrere Seiten). Alle Daten kommen fertig in ExportDaten
// (ui/ExportAktie.kt laedt und rechnet); hier entsteht nur der Seitenaufbau. Ein Kapitel erscheint nur, wenn es Daten hat.
// Keine Empfehlungssprache: Zahlen und neutrale Einordnung. Jede Seite traegt die Fussnote "Keine Anlageberatung".

// ------------------------------------------------------------ Daten

class ExportDaten(
    val symbol: String,
    val name: String,
    // Handelswaehrung des Kurses
    val waehrung: String = "",
    val kurs: Double? = null,
    // Veraenderung zum Vortag in Prozent
    val aenderung: Double? = null,
    // Datum und Uhrzeit der Erstellung, schon als Text
    val stand: String = "",
    // Schlusskurse eines Jahres, aelteste zuerst, mit Anfangs- und Enddatum als Text
    val kurve: List<Double> = emptyList(),
    val kurveVon: String = "",
    val kurveBis: String = "",
    val sektor: String = "",
    val branche: String = "",
    val land: String = "",
    val mitarbeiter: Int = 0,
    val beschreibung: String = "",
    // Beschreibung stammt aus Wikipedia (CC BY-SA, Quellenangabe)
    val beschreibungWikipedia: Boolean = false,
    val segmente: List<Konzern.Segment> = emptyList(),
    // Umsatz nach Segment, Region und Grosskunde aus dem Jahresbericht der SEC (null ohne Auswertung)
    val umsatzBericht: app.tryfolio.market.SecBericht.Auswertung? = null,
    // Ausblick des Managements im Wortlaut der Firma aus der juengsten Quartalsmeldung (null ohne)
    val ausblick: app.tryfolio.market.Ausblick.Fund? = null,
    // Jahresabschluesse, aelteste zuerst; jahreWaehrung ist die Berichtswaehrung
    val jahre: List<Qualitaet.Jahr> = emptyList(),
    val jahreWaehrung: String = "",
    // Bilanzsumme und Verbindlichkeiten aus dem Profil, wenn es keine Jahresabschluesse gibt
    val bilanzProfil: Pair<Double, Double>? = null,
    val piotroski: Qualitaet.Piotroski? = null,
    val altman: Qualitaet.Altman? = null,
    val multiplikatoren: Multiplikatoren? = null,
    val modelle: List<ModellZeile> = emptyList(),
    // Gesamturteil aus den Bewertungsmodellen (Anschluss q81b)
    val urteil: Urteil? = null,
    // [0.86] Eingepreistes und bisheriges Wachstum aus derselben Rechnung wie die Seite (null: Rechnung aus den Jahresabschluessen)
    val wachstum: Wachstum? = null,
    val analysten: Analysten? = null,
    // [0.83] Schaetzungsrevisionen der Analysten (laufendes und naechstes Jahr), leer ohne Daten
    val revisionen: List<Revisionen.Zeile> = emptyList(),
    val dividende: DividendenUeberblick.Werte? = null,
    val insider: List<InsiderZeile> = emptyList(),
    // Kennungen der Insiderquellen (Quellenbuendel: sec, bafin, europa, welt, nasdaq)
    val insiderQuellen: List<String> = emptyList(),
    val halter: List<Halter> = emptyList(),
    val historie: List<Historie> = emptyList(),
    val landRisiko: LandDaten? = null,
    val konzern: KonzernDaten? = null,
    val szenarien: SzenarienDaten? = null,
    val markt: MarktDaten? = null,
    val nachrichten: List<Nachricht> = emptyList(),
    // Kurszeit der Quelle als fertiger Text (leer, wenn unbekannt)
    val kursStand: String = "",
    // Zeitpunkte der Kurve in ms (gleich lang wie kurve, leer ohne Angabe), fuer Datum von Hoch und Tief
    val kurveZeit: List<Long> = emptyList(),
    // [0.83] Der letzte Punkt der Kurve ist der aktuelle Kurs, kein Schlusskurs (Handel laeuft oder Handelstag nicht abgeschlossen)
    val kurveAktuell: Boolean = false,
    // Grund, warum es keine Einstufung gibt (leer, wenn es eine gibt oder nichts zu sagen ist)
    val keineEinstufung: String = "",
    // Wert einer Einheit der Handelswaehrung in Euro (0 = unbekannt); die Dividenden werden damit in die Handelswaehrung gerechnet
    val eurJeEinheit: Double = 0.0,
    // Anzahl der Nachrichten vor dem Aussortieren
    val nachrichtenGesamt: Int = 0,
    // ETF und Kryptowerte: Kennzahlen als fertige Zeilen (Bezeichnung, Wert) und Listen mit Balken (groesste Positionen, Branchen, Laender)
    val kennzahlen: List<Pair<String, String>> = emptyList(),
    val kennzahlenTitel: String = "",
    val balkenListen: List<BalkenListe> = emptyList(),
    // ETF und Kryptowerte: Hinweise unter den Kennzahlen (Schwankung erklaert, Risiko)
    val kennzahlenHinweise: List<String> = emptyList(),
    // Waage (Fuer und Wider) der Wertpapierseite mit ihren Punkten und Gewichten
    val waage: WaageDaten? = null,
    // Ende des letzten Geschaeftsjahrs laut Anbieter (JJJJ-MM-TT), wenn es vom Monatsende der Jahrestabelle abweicht (Apple: letzter Samstag im September)
    val letztesJahrEnde: String = "",
    // Texte aus dem 10-K im Wortlaut der Firma (Geschaeftsmodell, Segmente, Wettbewerber, Risiken); null ohne
    val firmentext: app.tryfolio.market.BerichtText.Firmentext? = null,
    // [0.82] Umsatzanteil unter den groessten boersennotierten Firmen der Branche (Naeherung, kein Marktanteil); null ohne mindestens drei Firmen
    val umsatzAnteil: app.tryfolio.market.UmsatzAnteil.Ergebnis? = null,
    // Block "Was zuletzt passiert ist" (Quartal, Ausblick gegen Erwartung, Kursreaktion, wichtigste Nachrichten); null ohne
    val aktuell: Aktuell? = null,
    // Laender der groessten Umsatzregionen mit ihrer Laenderwertung (nur mit Regionsdaten aus dem Jahresbericht)
    val umsatzLaender: List<UmsatzLand> = emptyList(),
    // Rechenwege zu Modellen (etwa Ertragswert), fertige Saetze
    val modellNotizen: List<String> = emptyList(),
    // Schlagzeile, die einen Fuehrungswechsel meldet (leer ohne); der Bericht setzt dann den Hinweis, die Besetzung zu pruefen
    val fuehrungswechsel: String = "",
    // [0.83] Kapitalverwendung und Schuldenfaelligkeiten aus den SEC-Jahresberichten (US-Firmen in Dollar); null ohne
    val kapital: Kapitalverwendung.Ergebnis? = null,
    // [0.85] US-Bankqualitaet der FDIC (BankFind Suite, Public Domain); null ausserhalb US-Banken
    val fdic: app.tryfolio.market.FdicApi.Kennzahlen? = null,
    // [0.85] Yahoo Finance wurde fuer diesen Export aktiviert/genutzt (Quellenverzeichnis nennt Yahoo nur dann)
    val yahooGenutzt: Boolean = false,
    // [0.85] IANA-Zeitzone fuer Kurs- und Nachrichtendaten (leer = UTC)
    val zeitZone: String = "",
    // [0.84] Form 144 (angekuendigte Verkaeufe), Schedule 13D/13G (grosse Halter) und Form N-PX der SEC; leer ohne Daten
    val secVerkaeufe: List<app.tryfolio.market.SecFormen.Verkauf> = emptyList(),
    val secHalter: List<app.tryfolio.market.SecFormen.Halter> = emptyList(),
    val npx: app.tryfolio.market.SecFormen.NpxUebersicht? = null,
    // [0.84] Basisnetz (Branche, Index, Vergleichsfirmen, bekannte Halter), wenn es kein brauchbares Organigramm gibt: Rolle, Name, Wert
    val basisNetz: List<Triple<String, String, String>> = emptyList(),
    // [0.84] Volatilitaetskegel aus den Tagesschlusskursen (ohne Optionsdaten)
    val kegel: VolaKegel084.Ergebnis? = null,
    // [0.84] Bitcoin-On-Chain-Kennzahlen stehen in den Kennzahlen (mempool.space als Quelle)
    val onChainGenutzt: Boolean = false,
) {
    // Quellen mit Lizenz oder Bedingung (Name, Lizenz), aus der Quellenliste der App; ExportBauer setzt sie nach den Kapiteln
    var quellen: List<Pair<String, String>> = emptyList()

    // Kapitel ohne Daten mit dem Grund als fertigem Text (Schluessel ist der Name des Kapitels); ExportBauer setzt sie
    var luecken: List<Pair<String, String>> = emptyList()

    // Quellen zu Kennungen (Name, Lizenz); ExportBauer setzt sie, die Kurzuebersicht nennt nur die Quellen der gezeigten Karten
    var quellenAufloeser: ((List<String>) -> List<Pair<String, String>>)? = null

    // noetig: im Kurs steckendes Wachstum (Prozent pro Jahr), ziel: KGV am Ende der zehn Jahre, bisher: Gewinnwachstum pro Jahr aus den
    // Jahresgewinnen von von bis bis (Geschaeftsjahre), erwartet: Wachstum laut Gewinnschaetzung
    class Wachstum(val noetig: ReverseDcf.Ergebnis, val ziel: Double, val bisher: Double?, val von: String?, val bis: String?, val erwartet: Double?)

    class Multiplikatoren(
        val kgv: Double? = null, val kgvErwartet: Double? = null, val kbv: Double? = null, val kuv: Double? = null, val evEbitda: Double? = null,
        val boersenwert: Double? = null, val unternehmenswert: Double? = null, val gewinnJeAktie: Double? = null, val brancheKgv: Double? = null,
        // brancheKgv ist der US-Branchendurchschnitt (sonst der Median der Vergleichsaktien)
        val brancheDamodaran: Boolean = false,
        // Erwartetes KGV, das nicht gezeigt wird, weil die Gewinnschaetzung stark vom aktuellen Gewinn abweicht (Wert der Quelle)
        val kgvErwartetAus: Double? = null,
        // Das erwartete KGV nennt der Anbieter nicht, es ist die Schaetzung der App (wie auf der Wertpapierseite)
        val kgvErwartetGeschaetzt: Boolean = false,
    ) {
        val leer: Boolean get() = listOf(kgv, kgvErwartet, kbv, kuv, evEbitda, boersenwert, unternehmenswert).all { it == null }
    }

    // Anschluss fuer die Bewertungsmodelle (engine/Bewertungsmodelle.kt, Auftrag q81b): eine Zeile je Modell. wert und
    // annahmen sind fertige Texte in der Sprache der App.
    // abstand: Abstand des Werts zum Kurs als Text (leer ohne Angabe)
    // zahl: der Wert als Zahl (fuer die Auswahl niedrigster, mittlerer, hoechster), null ohne Angabe
    class ModellZeile(val modell: String, val wert: String, val annahmen: String, val abstand: String = "", val zahl: Double? = null)

    // Gesamturteil: einstufung (Unterbewertet, Fair bewertet, Überbewertet) und einordnung als fertige Texte, kursziel in Handelswaehrung,
    // sicherheitsmarge als Anteil, methode in einer Zeile (Verfahren und Annahmen)
    // spanne: Spanne der Modellwerte als Text (leer ohne Angabe)
    // stufe: Einstufung nach Marge und Waage (Farbe), herleitung: Rechenweg als Zeilen, grenzen: Grenzen der Methode als
    // Zeilen, grenzeKurz: was die Einordnung nicht bedeutet (alles fertige Texte)
    // spanneAlle: niedrigster bis hoechster Wert aller gelisteten Modelle als Text; grund: ein Satz, warum diese Einstufung
    // (Marge gegen die Schwellen); anzahl: Zahl der Modellwerte in der Spanne
    class Urteil(
        val einstufung: String, val kursziel: Double?, val sicherheitsmarge: Double?, val einordnung: String, val methode: String,
        val spanne: String = "", val waehrung: String = "",
        val stufe: Bewertungsmodelle.Einstufung? = null, val herleitung: List<String> = emptyList(), val grenzen: List<String> = emptyList(),
        val grenzeKurz: String = "", val spanneAlle: String = "", val grund: String = "", val anzahl: Int = 0,
        // Warnung zur Belastbarkeit (zu wenige Modelle, uneinige Modelle), leer ohne
        val warnung: String = "",
        // Was der Median der Modelle allein ergaeben haette (Einstufung/Einordnung), fuer das Urteil "Uneinheitlich"
        val medianAussage: String = "",
    )

    // note: Mittelwert der Analystenurteile (1 bis 5, 1 = beste Note); Ziele in Handelswaehrung
    // waehrung: Waehrung der Ziele, wenn sie von der Handelswaehrung abweicht und nicht umgerechnet werden konnte (sonst leer)
    class Analysten(val anzahl: Int, val note: Double?, val zielTief: Double?, val zielMittel: Double?, val zielHoch: Double?, val waehrung: String = "")

    // datum: JJJJ-MM-TT; wert null, wenn die Meldung keinen Betrag nennt; waehrung des Werts
    // pk: Personenkennung anonymisierter nahestehender Personen (leer bei benannten Personen), haelt Personen getrennt
    class InsiderZeile(val datum: String, val person: String, val rolle: String, val kauf: Boolean, val wert: Double?, val waehrung: String = "USD", val pk: String = "")

    // anteil in Prozent der Stimmrechte (Meldungen nach WpHG)
    // anzahl: Zahl der Meldungen mit demselben Anteil, die zu dieser Zeile zusammengefasst sind (Zurechnungen)
    // alt: die Meldung ist aelter als zwei Jahre
    class Halter(val name: String, val anteil: Double, val datum: String, val anzahl: Int = 1, val alt: Boolean = false)

    // Ein Punkt der Waage: Seite, Gewicht und Text in der Sprache des Exports
    // schluessel: Kennung der Aussage in der Waage (BullBear.Punkt.schluessel), leer ohne Angabe
    class WaagePunkt(val dafuer: Boolean, val gewicht: Double, val text: String, val schluessel: String = "")

    class WaageDaten(val wert: Int, val punkte: List<WaagePunkt>) {
        val dafuer: Double get() = punkte.filter { it.dafuer }.sumOf { it.gewicht }
        val dagegen: Double get() = punkte.filter { !it.dafuer }.sumOf { it.gewicht }
    }

    // Bewertung gegen die eigene Geschichte, dieselbe Rechnung wie die Karte der App (Historie078.bandAnsicht): ein Vielfaches
    // (art: KGV, KUV, KCV, EV_EBITDA, KBV) mit den Wochenwerten der ganzen Reihe, aelteste zuerst. von und bis: Jahre der ersten und letzten
    // Woche als Text. unten und oben: 10. und 90. Perzentil. rang: Anteil der Wochen mit gleich hohem oder niedrigerem Vielfachen als heute
    // (null ohne heutigen Wert). berichte: Zahl der Stichtage, aus denen die Reihe stammt. zeitraeume: die kuerzeren Zeitraeume (3, 5, 10 Jahre).
    // kapitelWert: das Vielfache im Kapitel Bewertung, wenn es von heute deutlich abweicht.
    class Historie(
        val art: String, val werte: List<Double>, val median: Double?, val heute: Double?, val von: String = "", val bis: String = "",
        val unten: Double? = null, val oben: Double? = null, val rang: Double? = null, val berichte: Int = 0,
        val zeitraeume: List<Zeitraum> = emptyList(), val kapitelWert: Double? = null,
    )

    // Spanne eines kuerzeren Zeitraums (jahre) desselben Vielfachen
    class Zeitraum(val jahre: Int, val median: Double, val unten: Double, val oben: Double, val rang: Double?)

    // Ereignis ohne Zahl (Taiwan, Hormus, Embargo): ob die Aktie im Einflussverzeichnis betroffen ist, mit Beleg
    class Ereignis(val name: String, val betroffen: Boolean, val detail: String)

    // bausteine: Schluessel aus LandRisikoBausteine (BASIS, SANKTIONEN_EU ...) mit Punkten; system: Zeilen zum politischen System
    class LandDaten(val name: String, val punkte: Double?, val bausteine: List<Pair<String, Double>> = emptyList(), val system: List<String> = emptyList())

    // ohneLand: Toechter ohne Landesangabe (zaehlen nicht in laender)
    // stand: Datum der Abfrage, auf der die Besetzung der Leitung beruht (Wikidata), als Text; leer ohne Angabe
    // quelle: Namen der Quellen, die Personen der Leitung liefern (Wikidata, SEC), leer ohne Angabe
    class KonzernDaten(val mutter: String, val leitung: List<Pair<String, String>>, val toechter: Int, val laender: Int, val modell: OrgGrafik.Modell?, val ohneLand: Int = 0, val stand: String = "", val quelle: String = "")

    // zeilen: Bezeichnung und Wert (Quartalszahlen), absaetze: fertige Saetze (Ausblick gegen Erwartung, Kursreaktion), nachrichten: die wichtigsten
    // der letzten 30 Tage, quellen: ein Satz zu Quelle und Stand
    class Aktuell(val zeilen: List<Pair<String, String>>, val absaetze: List<String>, val nachrichten: List<Nachricht>, val quellen: String)

    // Region des Umsatzes mit Land: anteil als Bruch, punkte die Laenderwertung (0 bis 100)
    class UmsatzLand(val name: String, val anteil: Double, val punkte: Double?, val jahr: Int)

    // von und bis: Aenderung der Aktie als Anteil bei dem genannten Schock; richtung nur bei Szenarien ohne Zahl (+1 mit, -1 gegen)
    class SzenarioZeile(val bezeichnung: String, val von: Double?, val bis: Double?, val richtung: Int = 0)

    // aktie und markt: Rueckgang vom Beginn bis zum Tief des Zeitraums als Anteil (negativ)
    class Krise(val name: String, val zeitraum: String, val aktie: Double?, val markt: Double?)

    class SzenarienDaten(val zeilen: List<SzenarioZeile>, val krisen: List<Krise>, val beta: Double?, val ereignisse: List<Ereignis> = emptyList())

    // Anteile als Bruch (0,12 = 12 %); verlauf: auf 100 bezogen, gleich lang
    class MarktDaten(
        val index: String, val indexRendite: Double?, val abstand200: Double?, val vix: Double?, val zins: Double?, val aktieRendite: Double?,
        val verlaufAktie: List<Double> = emptyList(), val verlaufIndex: List<Double> = emptyList(),
        // Datum des letzten Schlusskurses des Index als Text
        val stand: String = "",
        // Startdatum der Renditen als Text (erster Kurs der Reihe, die auch die Grafik zeigt)
        val aktieVon: String = "", val indexVon: String = "",
        // [0.83] Beta gegen Index, Zinsen, Dollar und Oel aus Tagesrenditen (null ohne Ergebnis)
        val kursfaktoren: Kursfaktoren.Ergebnis? = null,
    )

    class Nachricht(val titel: String, val quelle: String, val datum: String)

    // Liste mit Anteilen (als Bruch) zu Namen, etwa die groessten Positionen eines ETFs; hinweis: eine Zeile darunter (leer: keine)
    class BalkenListe(val titel: String, val zeilen: List<Pair<String, Double>>, val hinweis: String = "")
}

enum class ExportKapitel { GESCHAEFT, BILANZ, BEWERTUNG, MODELLE, DIVIDENDE, SZENARIEN, MARKT, LAND, KONZERN, INSIDER, NACHRICHTEN, QUELLEN }

// Farben (RGB), hell fuer Druck und Teilen
internal object ExportFarbe {
    const val HINTERGRUND = 0xFFFFFF
    const val TEXT = 0x1B1F24
    const val GRAU = 0x6B7280
    // Fussnoten, Quellen und Hinweise: dunkler als GRAU (Kontrast etwa 7,6 zu 1 statt 4,8 zu 1)
    const val NOTIZ = 0x4B5563
    const val LINIE = 0xD5DAE1
    const val KARTE = 0xF3F5F8
    const val GRUEN = 0x1E9E5A
    const val ROT = 0xD64545
    const val BLAU = 0x2F6FDE
    const val AMBER = 0xD99A1E
    const val GRUEN_HELL = 0xDDF3E6
    const val ROT_HELL = 0xF9E0E0
    const val BLAU_HELL = 0xDCE7FA
    const val GRAU_HELL = 0xE3E6EB
}

// ------------------------------------------------------------ Leinwand

internal class Leinwand {
    val befehle = ArrayList<SeitenBefehl>()

    fun rechteck(x: Float, y: Float, b: Float, h: Float, fuell: Int?, rand: Int? = null, radius: Float = 0f, randBreite: Float = 0.6f) {
        befehle += SeitenRechteck(x, y, b, h, fuell, rand, randBreite, radius)
    }

    fun linie(x1: Float, y1: Float, x2: Float, y2: Float, farbe: Int, breite: Float = 0.6f, gestrichelt: Boolean = false) {
        befehle += SeitenLinie(x1, y1, x2, y2, farbe, breite, gestrichelt)
    }

    // oben: Oberkante der Zeile; liefert die Breite
    fun text(x: Float, oben: Float, t: String, groesse: Float, farbe: Int = ExportFarbe.TEXT, fett: Boolean = false, aus: SeitenAusrichtung = SeitenAusrichtung.LINKS): Float {
        val s = ExportSchrift.bereinigen(t)
        befehle += SeitenText(x, oben + groesse * 0.82f, s, groesse, fett, farbe, aus)
        return ExportSchrift.breite(s, groesse, fett)
    }

    // Absatz mit Umbruch an Wortgrenzen; liefert die Hoehe
    fun absatz(x: Float, oben: Float, breite: Float, t: String, groesse: Float, farbe: Int = ExportFarbe.TEXT, fett: Boolean = false): Float {
        val zeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(t), groesse, fett, breite)
        val z = groesse * 1.3f
        zeilen.forEachIndexed { i, s -> text(x, oben + i * z, s, groesse, farbe, fett) }
        return zeilen.size * z
    }

    fun pfad(punkte: List<Float>, geschlossen: Boolean, fuell: Int?, rand: Int? = null, breite: Float = 0.9f, gestrichelt: Boolean = false) {
        befehle += SeitenPfad(punkte, geschlossen, fuell, rand, breite, gestrichelt)
    }

    fun kreis(cx: Float, cy: Float, r: Float, fuell: Int?, rand: Int? = null) {
        befehle += SeitenKreis(cx, cy, r, fuell, rand)
    }

    // Gezeichnetes Dreieck fuer die Richtung, Mitte (cx, cy)
    fun dreieck(cx: Float, cy: Float, g: Float, hoch: Boolean, farbe: Int) {
        val h = g * 0.5f
        befehle += if (hoch) SeitenPfad(listOf(cx - g / 2f, cy + h, cx + g / 2f, cy + h, cx, cy - h), true, farbe)
        else SeitenPfad(listOf(cx - g / 2f, cy - h, cx + g / 2f, cy - h, cx, cy + h), true, farbe)
    }

    fun uebernehmen(von: Leinwand, dx: Float, dy: Float) {
        for (b in von.befehle) befehle += b.verschoben(dx, dy)
    }
}

object ExportBericht {
    const val BREITE = 595f
    const val HOEHE = 842f
    internal const val RAND = 34f
    internal const val INNEN = BREITE - 2 * RAND
    // [3011] 66 statt 76: Der Offenlegungstext steht dichter unter der Fusszeile, damit die letzte Karte der Kurzuebersicht (Dividende) wieder auf die Seite passt
    private const val FUSS_OBEN = HOEHE - 66f

    private fun t(de: Boolean, key: String, vararg w: String): String = ExportTexte.text(de, key, w.toList())

    // ------------------------------------------------------------ Kapitel

    fun kapitel(d: ExportDaten): List<ExportKapitel> {
        val k = ArrayList<ExportKapitel>()
        if (d.beschreibung.isNotBlank() || d.segmente.isNotEmpty() || d.sektor.isNotBlank() || d.branche.isNotBlank() || d.land.isNotBlank() || d.mitarbeiter > 0 || d.aktuell != null || d.firmentext != null) k += ExportKapitel.GESCHAEFT
        if (d.jahre.isNotEmpty() || d.piotroski != null || d.altman != null || d.kapital != null || d.fdic != null) k += ExportKapitel.BILANZ
        if (d.multiplikatoren?.leer == false || d.historie.isNotEmpty()) k += ExportKapitel.BEWERTUNG
        if (d.modelle.isNotEmpty() || d.urteil != null) k += ExportKapitel.MODELLE
        if (d.dividende?.let { it.rendite != null || it.jeAktieEuro != null } == true) k += ExportKapitel.DIVIDENDE
        if (d.szenarien?.let { it.zeilen.isNotEmpty() || it.krisen.isNotEmpty() || it.beta != null || it.ereignisse.isNotEmpty() } == true) k += ExportKapitel.SZENARIEN
        if (d.markt != null || d.kegel != null) k += ExportKapitel.MARKT
        if (d.landRisiko != null || d.umsatzLaender.isNotEmpty()) k += ExportKapitel.LAND
        if (d.konzern?.let { it.modell != null || it.mutter.isNotBlank() || it.leitung.isNotEmpty() || it.toechter > 0 } == true || d.basisNetz.isNotEmpty()) k += ExportKapitel.KONZERN
        if (d.insider.isNotEmpty() || d.halter.isNotEmpty() || d.secVerkaeufe.isNotEmpty() || d.secHalter.isNotEmpty() || d.npx != null) k += ExportKapitel.INSIDER
        if (d.nachrichten.isNotEmpty()) k += ExportKapitel.NACHRICHTEN
        if (k.isNotEmpty() || d.kurve.size >= 2) k += ExportKapitel.QUELLEN
        return k
    }

    // Kennungen der Quellen der enthaltenen Kapitel. Normale Kennungen sind die der Quellenliste der App (Quellenbuendel.ARTEN);
    // "land:..." sind die Quellen des Laenderrisikos, "news" und "modelle" stehen fuer Nachrichten und eigene Rechnung.
    fun quellenIds(d: ExportDaten): List<String> {
        val k = kapitel(d).toSet()
        val ids = LinkedHashSet<String>()
        if (d.yahooGenutzt) ids += "yahoo"
        if (d.eurJeEinheit > 0.0 && d.eurJeEinheit.isFinite() && d.waehrung.isNotBlank() && d.waehrung != "EUR") ids += "ezb"
        if (ExportKapitel.MARKT in k && d.markt?.vix != null) ids += "cboe"
        if ((ExportKapitel.BEWERTUNG in k || ExportKapitel.MODELLE in k) && d.multiplikatoren?.brancheKgv != null && d.multiplikatoren.brancheDamodaran) ids += "damodaran"
        if (ExportKapitel.INSIDER in k) { ids += d.insiderQuellen; if (d.secVerkaeufe.isNotEmpty() || d.secHalter.isNotEmpty() || d.npx != null) ids += "sec" }
        if (d.onChainGenutzt) ids += "mempool"
        if (ExportKapitel.KONZERN in k) { ids += "gleif"; ids += "wikipedia"; ids += "sec" }
        if (ExportKapitel.LAND in k) {
            ids += listOf("land:worldbank", "land:ucdp", "land:opensanctions", "land:sanktionen", "land:reise")
            if (d.landRisiko?.system?.isNotEmpty() == true) ids += "land:factbook"
        }
        if (ExportKapitel.BILANZ in k && d.kapital != null) ids += "sec"
        if (ExportKapitel.BILANZ in k && d.fdic != null) ids += "fdic"
        if (ExportKapitel.NACHRICHTEN in k) ids += "news"
        if (ExportKapitel.MODELLE in k) ids += "modelle"
        if (d.beschreibungWikipedia && ExportKapitel.GESCHAEFT in k) ids += "wikipedia"
        // Texte aus dem 10-K und die Pressemitteilung kommen von der SEC, die Nachrichten des Blocks Aktuell aus den Meldungen
        if (ExportKapitel.GESCHAEFT in k && (d.firmentext != null || (d.aktuell != null && d.ausblick != null))) ids += "sec"
        if (ExportKapitel.GESCHAEFT in k && d.aktuell?.nachrichten?.isNotEmpty() == true) ids += "news"
        return ids.toList()
    }

    private fun quellenText(q: List<Pair<String, String>>): String = q.joinToString(", ") { if (it.second.isBlank()) it.first else it.first + " (" + it.second + ")" }

    // ------------------------------------------------------------ Seitenrahmen

    private fun fuss(l: Leinwand, nr: Int, von: Int, d: ExportDaten, de: Boolean) {
        l.linie(RAND, FUSS_OBEN, BREITE - RAND, FUSS_OBEN, ExportFarbe.LINIE, 0.7f)
        l.text(RAND, FUSS_OBEN + 6f, t(de, if (hatEinstufung(d)) "fuss.keine" else "fuss.keineNur"), 7.6f, ExportFarbe.NOTIZ)
        val stand = t(de, "fuss.stand", d.stand) + ", Tryfolio"
        l.text(RAND, FUSS_OBEN + 15f, stand, 7.6f, ExportFarbe.NOTIZ)
        if (von > 1) l.text(BREITE - RAND, FUSS_OBEN + 6f, t(de, "fuss.seite", nr.toString(), von.toString()), 7.6f, ExportFarbe.NOTIZ, false, SeitenAusrichtung.RECHTS)
        l.text(BREITE - RAND, FUSS_OBEN + 15f, d.symbol, 7.6f, ExportFarbe.NOTIZ, true, SeitenAusrichtung.RECHTS)
        // Offenlegung unter Modellwerten und Einstufungen: Ersteller, Fakt und Modellannahme, Kursstand und Berechnung, Interessenkonflikte
        // Der Zeilenabstand schrumpft nur so weit, dass der Text auf der Seite bleibt (Schrift unveraendert, mindestens 1,1 fach)
        if (hatOffenlegung(d)) {
            val g = 6.6f
            val zeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(OffenlegungTexte.ganz(de, d.kursStand, d.stand)), g, false, INNEN)
            val oben = FUSS_OBEN + 23f
            val z = if (zeilen.size > 1) ((HOEHE - 8f - g - g * 0.82f - oben) / (zeilen.size - 1)).coerceIn(g * 1.1f, g * 1.3f) else g * 1.3f
            zeilen.forEachIndexed { i, s -> l.text(RAND, oben + i * z, s, g, ExportFarbe.NOTIZ) }
        }
    }

    // Seiten mit Modellwert, Einstufung oder Punktzahl tragen die Offenlegung im Fuss
    internal fun hatOffenlegung(d: ExportDaten): Boolean = hatEinstufung(d) || d.modelle.isNotEmpty() || d.urteil != null

    private fun fertig(blaetter: List<Leinwand>, d: ExportDaten, de: Boolean): List<ExportSeite> =
        blaetter.mapIndexed { i, l ->
            val seite = Leinwand()
            seite.rechteck(0f, 0f, BREITE, HOEHE, ExportFarbe.HINTERGRUND)
            seite.befehle += l.befehle
            fuss(seite, i + 1, blaetter.size, d, de)
            ExportSeite(BREITE, HOEHE, seite.befehle)
        }

    // ------------------------------------------------------------ Bausteine zum Zeichnen

    // Datum aus dem Stand ("18.11.2026 19:14 (UTC+1)" oder "18 Nov 2026 19:14 (UTC+1)"): alles vor der Uhrzeit
    internal fun datumTeil(stand: String): String {
        val ohneZone = stand.substringBefore(" (").trim()
        val i = ohneZone.lastIndexOf(' ')
        return if (i > 0 && ohneZone.substring(i + 1).contains(':')) ohneZone.substring(0, i) else ohneZone
    }

    private fun anteilText(v: Double, de: Boolean, nk: Int = 1) = ExportFormat.anteil(v, nk, de, true)

    private fun farbeVorzeichen(v: Double) = if (v > 0) ExportFarbe.GRUEN else if (v < 0) ExportFarbe.ROT else ExportFarbe.GRAU

    // ------------------------------------------------------------ [Runde 26] Anzeigeregeln (Pruefer-Befunde), rein gerechnet

    // Streut die Modellspanne ueber diese Grenze (groesster durch kleinsten Wert), zeigt der Bericht das Urteil abgeschwaecht
    internal const val STREUUNG_UNEINHEITLICH = Bewertungsmodelle085.STREUUNG_UNEINHEITLICH

    // Kursrueckgang in 12 Monaten gegen das Hoch, ab dem er als Gegenargument steht
    internal const val RUECKGANG_STARK = -0.25

    // Rueckgang der letzten 30 Tage, ab dem Analystenziele als moeglicherweise veraltet gelten
    internal const val ZIELE_ALT_RUECKGANG = -0.15

    // Abstand zum 200-Tage-Schnitt unter 0,05 % (Anteil 0,0005): gerundet 0,0 %, kein Darueber oder Darunter
    internal fun amSchnitt(abstand: Double): Boolean = abs(abstand) < 0.0005

    internal fun streuung(d: ExportDaten): Double? = Runde17x.streuMass(d.modelle.mapNotNull { it.zahl })

    internal fun uneinheitlich(d: ExportDaten): Boolean = d.urteil?.einstufung?.isNotBlank() == true && (streuung(d) ?: 0.0) > Runde17x.schwelleUneinheitlich(d.modelle.count { it.zahl != null })

    // Einstufung, wie sie der Bericht zeigt: bei zu breiter Streuung "Uneinheitlich" statt der Einstufung der Regeln
    internal fun einstufungAnzeige(d: ExportDaten, de: Boolean): String {
        val u = d.urteil ?: return ""
        return if (uneinheitlich(d)) t(de, "urteil.uneinheitlich") else u.einstufung
    }

    internal fun einstufungFarbe(d: ExportDaten): Int = if (uneinheitlich(d)) ExportFarbe.TEXT else urteilFarbe(d.urteil?.stufe)

    // Begruendung dazu: bei Uneinheitlich der Halbsatz mit der Streuung, sonst der Satz der Regeln
    internal fun grundAnzeige(d: ExportDaten, de: Boolean): String {
        val u = d.urteil ?: return ""
        val f = streuung(d)
        return if (uneinheitlich(d) && f != null) {
            t(de, "urteil.uneinheitlichGrund", ExportFormat.zahl(f, 1, de)) + u.medianAussage.takeIf { it.isNotBlank() }?.let { " " + t(de, "urteil.medianErgaebe", it) }.orEmpty()
        } else u.grund
    }

    // Kursaenderung der letzten 30 Tage als Anteil (negativ = gefallen); null ohne genug Kurse
    internal fun monatsRueckgang(d: ExportDaten): Double? {
        val k = d.kurve
        if (k.size < 2) return null
        val z = d.kurveZeit
        val i = if (z.size == k.size) {
            val grenze = z.last() - 30L * 86_400_000L
            z.indexOfLast { it <= grenze }.takeIf { it >= 0 } ?: return null
        } else (k.size - 1 - 21).takeIf { it >= 0 } ?: return null
        val ref = k[i]
        val letzt = k.last()
        return if (ref > 0.0 && letzt > 0.0) letzt / ref - 1.0 else null
    }

    // Rueckgang gegen das Hoch der Kurve (ein Jahr) als Anteil (negativ); null ohne Kurse
    // [0.83] Bezug ist der hoechste Schlusskurs der Kurve (ohne den aktuellen Kurs), derselbe Wert wie "Hoechster Schlusskurs" im Chart
    internal fun rueckgangVomHoch(d: ExportDaten): Double? {
        if (d.kurve.size < 2) return null
        return ExportSchluss.abstandZumHoch(schlussKurve(d), d.kurve.last())
    }

    // Schlusskurse der Kurve: ohne den aktuellen Kurs am Ende, wenn er kein Schlusskurs ist
    internal fun schlussKurve(d: ExportDaten): List<Double> = if (d.kurveAktuell && d.kurve.size > 1) d.kurve.dropLast(1) else d.kurve

    // [0.85] Zeitzone der Seite (IANA-Kennung aus ExportDaten.zeitZone, leer = UTC)
    internal fun anzeigeZone(d: ExportDaten): java.time.ZoneId =
        d.zeitZone.takeIf { it.isNotBlank() }?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() } ?: java.time.ZoneOffset.UTC

    // Datum des letzten Schlusskurses als Text (der Tag des aktuellen Kurses zaehlt nicht mit)
    internal fun schlussBis(d: ExportDaten, de: Boolean): String =
        if (d.kurveAktuell && d.kurveZeit.size == d.kurve.size && d.kurve.size > 1) ExportFormat.datum(d.kurveZeit[d.kurve.size - 2], de, anzeigeZone(d)) else d.kurveBis

    // [0.83] Singular und Plural der Zahl von Modellen und Analysten ("Alle 3 Modelle", "Das einzige Modell")
    internal fun modelleAlleText(n: Int, de: Boolean): String = if (n == 1) t(de, "urteil.modellEins") else t(de, "urteil.modelleAlle", n.toString())

    // Text mit der Zahl {0} und weiteren Werten: bei genau einem steht der Schluessel mit Endung 1 (gleiche Platzhalter)
    internal fun einzahl(de: Boolean, key: String, n: Int, vararg w: String): String =
        t(de, if (n == 1) key + "1" else key, n.toString(), *w)

    // [0.83] Gibt es eine Einstufung nach festen Regeln auf den Seiten (Urteil der Modelle, Waage, Bilanzqualitaet, Laenderwertung)?
    // Ohne eine (Kryptowerte, ETFs) nennt die Fusszeile nur "Keine Anlageberatung."
    internal fun hatEinstufung(d: ExportDaten): Boolean =
        d.urteil?.einstufung?.isNotBlank() == true || d.waage?.punkte?.isNotEmpty() == true || d.piotroski != null || d.altman != null || d.landRisiko != null

    // Analystenziele koennen veraltet sein: der Kurs liegt unter dem niedrigsten Ziel oder fiel im letzten Monat um mehr als 15 %
    internal fun zieleVeraltet(d: ExportDaten): Boolean {
        val a = d.analysten ?: return false
        if ((a.zielMittel ?: 0.0) <= 0.0) return false
        val kurs = d.kurs?.takeIf { it > 0.0 && a.waehrung.isBlank() }
        val unterTief = kurs != null && a.zielTief != null && kurs < a.zielTief
        val fall = monatsRueckgang(d)?.let { it < ZIELE_ALT_RUECKGANG } == true
        return unterTief || fall
    }

    // Dividende aus einer Zahl: je Aktie der letzten 12 Monate in der Waehrung des Kurses; Rendite aus ihr und dem Kurs, Quote aus ihr und dem
    // Gewinn je Aktie (beide in derselben Waehrung), sonst die Werte der Quelle. laufend: Summe des laufenden Jahres bis heute.
    internal class DivAnzeige(
        val waehrung: String, val faktor: Double, val jeAktie: Double?, val rendite: Double?, val quote: Double?, val laufend: Pair<Int, Double>?, val sprung: Boolean,
    )

    internal fun divAnzeige(d: ExportDaten): DivAnzeige? {
        val v = d.dividende ?: return null
        val (dw, faktor) = divUmrechnung(d)
        val je = v.jeAktieEuro?.let { it * faktor }
        val kurs = d.kurs?.takeIf { it > 0.0 && d.waehrung == dw }
        val rendite = if (je != null && kurs != null) je / kurs * 100.0 else v.rendite
        val epsW = d.jahreWaehrung.ifBlank { d.waehrung }
        val eps = d.multiplikatoren?.gewinnJeAktie?.takeIf { it > 0.0 && epsW == dw }
        val quote = if (je != null && eps != null) je / eps * 100.0 else v.quote
        val letztes = v.jahre.lastOrNull()?.second?.times(faktor)
        val sprung = je != null && letztes != null && letztes > 0.0 && je > 2.5 * letztes
        return DivAnzeige(dw, faktor, je, rendite, quote, v.laufend, sprung)
    }

    // Nachkommastellen einer Dividende je Aktie: kleine Betraege mit drei
    internal fun divNk(v: Double): Int = if (kotlin.math.abs(v) < 0.1) 3 else 2

    // Euro-Wert und Wechselkurs: nur wenn die Handelswaehrung nicht der Euro ist und der Kurs der App einen Wechselkurs liefert
    internal fun eurAktiv(d: ExportDaten): Boolean = d.kurs != null && d.waehrung.isNotBlank() && d.waehrung != "EUR" && d.eurJeEinheit > 0.0 && d.eurJeEinheit.isFinite()

    internal fun eurWert(d: ExportDaten, v: Double, de: Boolean): String? =
        if (d.waehrung.isNotBlank() && d.waehrung != "EUR" && d.eurJeEinheit > 0.0 && d.eurJeEinheit.isFinite()) "≈ " + ExportFormat.preis(v * d.eurJeEinheit, de) + " EUR" else null

    internal fun fxText(d: ExportDaten, de: Boolean): String = t(de, "fx.kurs", d.waehrung, ExportFormat.zahl(d.eurJeEinheit, if (d.eurJeEinheit >= 10.0) 2 else 4, de))

    // Geschaeftsjahre, aus denen das bisherige Gewinnwachstum gerechnet ist (erstes und letztes mit Nettogewinn)
    internal fun bisherJahre(d: ExportDaten): Pair<String, String>? {
        d.wachstum?.let { w -> return if (w.von != null && w.bis != null) w.von to w.bis else null }
        val j = d.jahre.filter { it.nettogewinn != null }
        return if (j.size >= 2) j.first().ende.take(4) to j.last().ende.take(4) else null
    }

    // Margen eines Modells unter -100 % (Kurs mehr als doppelt so hoch wie der Modellwert) stehen als Klartext
    internal fun margeText(marge: Double, de: Boolean): String = if (marge < -100.0) t(de, "modelle.margeUeber100") else ExportFormat.prozentKlug(marge, de, true)

    // [0.84] Englische Namen von Weltregionen und Sammelposten (Deutsch, Englisch)
    private val REGIONEN = mapOf(
        "other countries" to ("Übrige Länder" to "Other countries"), "other" to ("Übrige" to "Other"), "rest of world" to ("Übrige Welt" to "Rest of world"),
        "all other countries" to ("Übrige Länder" to "Other countries"), "united states" to ("USA" to "United States"), "uk" to ("Vereinigtes Königreich" to "United Kingdom"),
        "americas" to ("Amerika" to "Americas"), "europe" to ("Europa" to "Europe"), "greater china" to ("Greater China" to "Greater China"), "japan" to ("Japan" to "Japan"),
        "rest of asia pacific" to ("Übriges Asien-Pazifik" to "Rest of Asia Pacific"), "asia pacific" to ("Asien-Pazifik" to "Asia Pacific"), "north america" to ("Nordamerika" to "North America"),
        "latin america" to ("Lateinamerika" to "Latin America"), "middle east" to ("Naher Osten" to "Middle East"), "africa" to ("Afrika" to "Africa"), "asia" to ("Asien" to "Asia"),
        "emea" to ("Europa, Naher Osten, Afrika" to "EMEA"), "international" to ("International" to "International"), "all other" to ("Übrige" to "All other"),
        "products" to ("Produkte" to "Products"), "services" to ("Dienstleistungen" to "Services"), "corporate and other" to ("Konzern und Übrige" to "Corporate and other"),
        "eliminations" to ("Konsolidierung" to "Eliminations"),
    )
    private val WELTREGIONEN = setOf("americas", "europe", "greater china", "japan", "rest of asia pacific", "asia pacific", "north america", "latin america", "middle east", "africa", "asia", "emea", "international", "rest of world", "other countries", "all other countries", "united states")

    // Sind die Segmente Weltregionen (Apple: Amerika, Europa, Greater China ...), passt "Geschaeftsbereich" nicht
    internal fun segmenteSindRegionen(namen: List<String>): Boolean =
        namen.size >= 2 && namen.count { it.trim().lowercase().removeSuffix(" segment").removeSuffix(" reportable segment").trim() in WELTREGIONEN } * 2 > namen.size

    // Regionsname ausgeschrieben: Laenderkuerzel (TW) und englische Sammelbegriffe
    internal fun regionName(roh: String, de: Boolean): String {
        val n = roh.trim()
        // [0.84] Bei Segmenten steht oft "Americas Segment": das Wort Segment faellt fuer den Abgleich weg
        val schluessel = n.lowercase().removeSuffix(" segment").removeSuffix(" reportable segment").trim()
        REGIONEN[schluessel]?.let { return if (de) it.first else it.second }
        if (n.length == 2 && n.all { it in 'A'..'Z' }) {
            val name = java.util.Locale("", n).getDisplayCountry(if (de) java.util.Locale.GERMAN else java.util.Locale.ENGLISH)
            if (name.isNotBlank() && name != n) return name
        }
        return n
    }

    // Insider: Personen und Meldungen getrennt gezaehlt, dazu die groesste Summe einer verkaufenden Person als Text (leer ohne Betrag)
    internal class InsiderZahlen(val meldungenKauf: Int, val meldungenVerkauf: Int, val personenKauf: Int, val personenVerkauf: Int, val groessterVerkauf: String)

    // Gruppierungsschluessel einer Insider-Zeile: bei anonymisierten nahestehenden Personen der Schluessel pk, sonst der bereinigte Name
    internal fun insiderPersonSchluessel(z: ExportDaten.InsiderZeile): String =
        if (z.pk.isNotBlank()) "~pk#" + z.pk else z.person.lowercase().filter { it.isLetter() }.ifBlank { z.person.lowercase() }

    internal fun insiderZahlen(d: ExportDaten, de: Boolean): InsiderZahlen {
        val k = d.insider.filter { it.kauf }
        val v = d.insider.filter { !it.kauf }
        val summen = v.filter { it.wert != null }.groupBy { insiderPersonSchluessel(it) + "|" + it.waehrung }.map { (_, g) -> g.first().waehrung to g.sumOf { it.wert ?: 0.0 } }
        val gross = summen.maxByOrNull { it.second }
        return InsiderZahlen(k.size, v.size, k.map { insiderPersonSchluessel(it) }.distinct().size, v.map { insiderPersonSchluessel(it) }.distinct().size, gross?.let { ExportFormat.kompakt(it.second, de) + " " + it.first }.orEmpty())
    }

    internal fun meldungenText(n: Int, de: Boolean): String = t(de, if (n == 1) "ins.meldung1" else "ins.meldungenN", n.toString())

    internal fun personenText(n: Int, de: Boolean): String = t(de, if (n == 1) "ins.person1" else "ins.personenN", n.toString())

    // Linie mit leicht gefuellter Flaeche; werte aelteste zuerst
    private fun linienchart(
        l: Leinwand, x: Float, y: Float, b: Float, h: Float, reihen: List<Pair<List<Double>, Int>>, mitFlaeche: Boolean,
        referenz: Double? = null, referenzText: String = "",
        achse: ((Double) -> String)? = null, zeiten: List<Long> = emptyList(), zone: java.time.ZoneId = java.time.ZoneOffset.UTC, de: Boolean = true,
    ): Pair<Double, Double>? {
        val alle = reihen.flatMap { it.first }.filter { it.isFinite() }
        if (alle.isEmpty()) return null
        var lo = alle.min()
        var hi = alle.max()
        if (hi - lo < 1e-9) { lo -= 1.0; hi += 1.0 }
        val pad = (hi - lo) * 0.06
        lo -= pad; hi += pad
        // [0.84] Drei Hilfslinien mit ihrem Wert links neben dem Chart (nie ueber den Daten)
        if (achse != null) for (f in listOf(0.25, 0.5, 0.75)) {
            val ly = y + h - (f * h).toFloat()
            l.linie(x, ly, x + b, ly, ExportFarbe.GRAU_HELL, 0.4f, true)
            l.text(x - 3f, ly - 3f, achse(lo + (hi - lo) * f), 6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
        }
        // [0.84] Monatsmarken unter dem Chart: ein Strich am Monatsanfang, der Monatsname dahinter, wenn Platz ist
        val ersteReihe = reihen.firstOrNull()?.first
        if (zeiten.size >= 2 && ersteReihe != null && zeiten.size == ersteReihe.size) {
            val monate = if (de) listOf("Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez") else listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
            var letzteBeschriftung = -100f
            for (i in 1 until zeiten.size) {
                val vor = java.time.Instant.ofEpochMilli(zeiten[i - 1]).atZone(zone).monthValue
                val jetzt = java.time.Instant.ofEpochMilli(zeiten[i]).atZone(zone).monthValue
                if (vor == jetzt) continue
                val px = x + b * i / (zeiten.size - 1).toFloat()
                l.linie(px, y + h, px, y + h + 2.5f, ExportFarbe.GRAU, 0.5f)
                if (px - letzteBeschriftung >= 26f && px + 16f <= x + b) {
                    l.text(px + 1.5f, y + h + 2f, monate[jetzt - 1], 6f, ExportFarbe.GRAU)
                    letzteBeschriftung = px
                }
            }
        }
        if (referenz != null && referenz > lo && referenz < hi) {
            val ry = y + h - (((referenz - lo) / (hi - lo)).toFloat() * h)
            l.linie(x, ry, x + b, ry, ExportFarbe.GRAU, 0.7f, true)
            if (referenzText.isNotEmpty()) l.text(x + 2f, ry - 7.5f, referenzText, 6f, ExportFarbe.GRAU)
        }
        for ((werte, farbe) in reihen) {
            val n = werte.size
            if (n < 2) continue
            val schritt = max(1, n / 150)
            val idx = ArrayList<Int>()
            var i = 0
            while (i < n) { idx += i; i += schritt }
            if (idx.last() != n - 1) idx += n - 1
            val pts = ArrayList<Float>()
            for (k in idx) {
                pts += x + b * k / (n - 1).toFloat()
                pts += y + h - (((werte[k] - lo) / (hi - lo)).toFloat() * h)
            }
            if (mitFlaeche) {
                val flaeche = ArrayList<Float>(pts)
                flaeche += x + b; flaeche += y + h; flaeche += x; flaeche += y + h
                l.pfad(flaeche, true, ExportFarbe.BLAU_HELL, null)
            }
            l.pfad(pts, false, null, farbe, 1.1f)
            l.kreis(pts[pts.size - 2], pts[pts.size - 1], 2.2f, farbe)
        }
        return lo to hi
    }

    private fun satz(l: Leinwand, x: Float, y: Float, b: Float, label: String, wert: String, wertFarbe: Int = ExportFarbe.TEXT, groesse: Float = 8.3f): Float {
        l.text(x, y, label, groesse, ExportFarbe.GRAU)
        l.text(x + b, y, wert, groesse, wertFarbe, true, SeitenAusrichtung.RECHTS)
        return groesse * 1.45f
    }

    private fun kartenTitel(l: Leinwand, b: Float, titel: String): Float {
        l.text(0f, 0f, titel, 9.5f, ExportFarbe.TEXT, true)
        return 16f
    }

    // ------------------------------------------------------------ Waage und Qualitaet

    internal class Waage(val summe: Double, val verbindlichkeiten: Double, val umlauf: Double?, val kurzfristig: Double?, val ende: String = "") {
        val fremd: Double get() = (verbindlichkeiten / summe).coerceIn(0.0, 1.0)
        val eigen: Double get() = 1.0 - fremd
    }

    internal fun waage(d: ExportDaten): Waage? {
        val j = d.jahre.lastOrNull { (it.bilanzsumme ?: 0.0) > 0.0 && (it.verbindlichkeiten ?: it.gesamtschulden) != null }
        if (j != null) {
            val schulden = (j.verbindlichkeiten ?: j.gesamtschulden ?: 0.0).coerceAtLeast(0.0)
            return Waage(j.bilanzsumme ?: 0.0, schulden, j.umlaufvermoegen, j.kurzfristSchulden, jahrEndeAnzeige(d.letztesJahrEnde, j.ende))
        }
        val p = d.bilanzProfil ?: return null
        return if (p.first > 0.0 && p.second >= 0.0) Waage(p.first, p.second, null, null) else null
    }

    // Zeile oben: die Bilanzsumme als 100 %; darunter die Schalen (links Vermoegen, rechts Kapital) und die Legende mit Anteilen an der Bilanzsumme
    private fun zeichneWaage(l: Leinwand, x: Float, y0: Float, w: Waage, b: Float, de: Boolean, waehrung: String = "", finanz: Boolean = false): Float {
        val summeText = ExportFormat.kompakt(w.summe, de) + (if (waehrung.isBlank()) "" else " $waehrung")
        // [0.83] Der Stichtag der Bilanz steht dabei (Ende des Geschaeftsjahrs der Jahrestabelle)
        l.text(x, y0, if (w.ende.length >= 10) t(de, "waage.summeStand", summeText, ExportFormat.iso(w.ende, de)) else t(de, "waage.summe", summeText), 7.6f, ExportFarbe.GRAU)
        val y = y0 + 13f
        val hoehe = 62f
        val breite = 34f
        val links = x + 6f
        val rechts = x + 6f + breite + 20f
        val grund = y + hoehe
        // linke Schale: Vermoegen, unten Umlaufvermoegen
        val umlaufAnteil = w.umlauf?.let { (it / w.summe).coerceIn(0.0, 1.0) }
        if (umlaufAnteil != null) {
            val hu = (hoehe * umlaufAnteil).toFloat()
            l.rechteck(links, y, breite, hoehe - hu, ExportFarbe.BLAU)
            l.rechteck(links, y + hoehe - hu, breite, hu, 0x8FB3F0)
        } else l.rechteck(links, y, breite, hoehe, ExportFarbe.BLAU)
        // rechte Schale: Eigenkapital unten, Verbindlichkeiten oben
        val hf = (hoehe * w.fremd).toFloat()
        // Banken und Versicherer: Verbindlichkeiten sind das Geschaeft (Versicherungsverträge), grau statt rot, ohne Aufteilung nach Fristen
        val kurzAnteil = if (finanz) null else w.kurzfristig?.let { (it / w.summe).coerceIn(0.0, w.fremd) }
        val fremdFarbe = if (finanz) ExportFarbe.GRAU else ExportFarbe.ROT
        if (kurzAnteil != null && kurzAnteil > 0.0) {
            val hk = (hoehe * kurzAnteil).toFloat()
            l.rechteck(rechts, y, breite, hf - hk, ExportFarbe.ROT)
            l.rechteck(rechts, y + hf - hk, breite, hk, ExportFarbe.AMBER)
        } else l.rechteck(rechts, y, breite, hf, fremdFarbe)
        l.rechteck(rechts, y + hf, breite, hoehe - hf, ExportFarbe.GRUEN)
        // Balken und Drehpunkt
        l.linie(x, grund + 1.5f, rechts + breite + 6f, grund + 1.5f, ExportFarbe.TEXT, 1.6f)
        val mitte = (x + rechts + breite + 6f) / 2f
        l.pfad(listOf(mitte - 6f, grund + 12f, mitte + 6f, grund + 12f, mitte, grund + 2f), true, ExportFarbe.TEXT)
        l.text(links + breite / 2f, grund + 14f, t(de, "waage.vermoegen"), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
        l.text(rechts + breite / 2f, grund + 14f, t(de, "waage.kapital"), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
        // Legende rechts neben der Waage: Kapital (Eigenkapital, Schulden) und Vermoegen, die Anteile ergeben je 100 %
        val lx = rechts + breite + 12f
        val textB = (x + b - (lx + 10f)).coerceAtLeast(60f)
        var ly = y + 1f
        fun zeile(farbe: Int, text: String) {
            l.rechteck(lx, ly + 1.5f, 6f, 6f, farbe)
            val zh = l.absatz(lx + 10f, ly, textB, text, 7.0f)
            ly += max(11.4f, zh + 2.2f)
        }
        val lang = (w.fremd - (kurzAnteil ?: 0.0)).coerceAtLeast(0.0)
        if (kurzAnteil != null && kurzAnteil > 0.0) {
            val p = ganzeProzente(listOf(w.eigen, kurzAnteil, lang))
            zeile(ExportFarbe.GRUEN, t(de, "waage.eigen", ExportFormat.prozent(p[0].toDouble(), 0, de)))
            zeile(ExportFarbe.AMBER, t(de, "waage.kurz", ExportFormat.prozent(p[1].toDouble(), 0, de)))
            zeile(ExportFarbe.ROT, t(de, "waage.lang", ExportFormat.prozent(p[2].toDouble(), 0, de)))
        } else {
            val p = ganzeProzente(listOf(w.eigen, w.fremd))
            zeile(ExportFarbe.GRUEN, t(de, "waage.eigen", ExportFormat.prozent(p[0].toDouble(), 0, de)))
            zeile(fremdFarbe, t(de, "waage.fremd", ExportFormat.prozent(p[1].toDouble(), 0, de)))
        }
        if (umlaufAnteil != null) {
            val p = ganzeProzente(listOf(umlaufAnteil, 1.0 - umlaufAnteil))
            zeile(0x8FB3F0, t(de, "waage.umlauf", ExportFormat.prozent(p[0].toDouble(), 0, de)))
            zeile(ExportFarbe.BLAU, t(de, "waage.uebrig", ExportFormat.prozent(p[1].toDouble(), 0, de)))
        }
        return max(13f + hoehe + 24f, ly - y0 + 2f)
    }

    private fun zoneText(z: Qualitaet.Zone, de: Boolean) = t(de, "altman." + z.name)

    private fun zoneFarbe(z: Qualitaet.Zone) = when (z) {
        Qualitaet.Zone.SICHER -> ExportFarbe.GRUEN
        Qualitaet.Zone.GRAU -> ExportFarbe.AMBER
        Qualitaet.Zone.GEFAEHRDET -> ExportFarbe.ROT
    }

    private fun pruefFarbe(e: Boolean?) = when (e) { true -> ExportFarbe.GRUEN; false -> ExportFarbe.ROT; null -> ExportFarbe.GRAU_HELL }
    // Farbe der Einstufung (nach Sicherheitsmarge und Waage)
    private fun urteilFarbe(stufe: Bewertungsmodelle.Einstufung?) = when (stufe) {
        Bewertungsmodelle.Einstufung.KAUFEN -> ExportFarbe.GRUEN
        Bewertungsmodelle.Einstufung.VERKAUFEN -> ExportFarbe.ROT
        else -> ExportFarbe.TEXT
    }

    // ------------------------------------------------------------ Karten der Kurzuebersicht

    // quellen: Kennungen der Quellen, die diese Karte nennt (siehe quellenIds); name: fuer den Hinweis, was nicht auf die Seite passte
    private class Karte(val name: String, val quellen: List<String>, val zeichne: (Leinwand, Float) -> Float)

    private fun hinweis(l: Leinwand, y: Float, b: Float, text: String, groesse: Float = 7.2f): Float =
        l.absatz(0f, y, b, text, groesse, ExportFarbe.NOTIZ) + 2f

    private val LAND_QUELLEN = listOf("land:worldbank", "land:ucdp", "land:opensanctions", "land:sanktionen", "land:reise")

    // Ganze Prozente, die sich zu 100 ergaenzen (groesster Rest zuerst)
    internal fun ganzeProzente(anteile: List<Double>): List<Int> {
        val roh = anteile.map { it.coerceIn(0.0, 1.0) * 100.0 }
        val unten = roh.map { kotlin.math.floor(it).toInt() }.toMutableList()
        var fehlt = (kotlin.math.round(roh.sum()).toInt() - unten.sum()).coerceAtLeast(0)
        for (i in roh.indices.sortedByDescending { roh[it] - unten[it] }) { if (fehlt <= 0) break; unten[i]++; fehlt-- }
        return unten
    }

    // Urteilskasten. kompakt (Kurzuebersicht): ohne Einstufung und Hinweis, beides steht oben im Kasten "Auf einen Blick"; sonst mit
    // Satz zur Begruendung und dem Hinweis direkt darunter. Liefert die Hoehe.
    private fun urteilZeichnen(l: Leinwand, x: Float, y0: Float, b: Float, u: ExportDaten.Urteil, d: ExportDaten, de: Boolean, kompakt: Boolean = false, knapp: Boolean = false): Float {
        var y = y0
        l.text(x, y, t(de, "urteil.titel"), 9.5f, ExportFarbe.TEXT, true)
        if (!kompakt && u.einstufung.isNotBlank()) l.text(x + b, y, einstufungAnzeige(d, de), 12f, einstufungFarbe(d), true, SeitenAusrichtung.RECHTS)
        y += 17f
        // knapp (Bericht, wenn die Kurzfassung den Kasten schon zeigt): keine Wiederholung der Zahlen von Seite 1
        if (!knapp) {
            if (u.spanne.isNotBlank()) y += satz(l, x, y, b, t(de, "urteil.spanne"), u.spanne)
            if (u.spanneAlle.isNotBlank()) y += satz(l, x, y, b, t(de, "urteil.alle", u.anzahl.toString()), u.spanneAlle)
            u.kursziel?.takeIf { it > 0 }?.let { y += satz(l, x, y, b, t(de, "urteil.kursziel"), ExportFormat.preis(it, de) + " " + u.waehrung.ifBlank { d.waehrung }) }
            u.sicherheitsmarge?.let {
                y += satz(l, x, y, b, t(de, "urteil.marge"), ExportFormat.anteilKlug(it, de, true), farbeVorzeichen(it))
                y += l.absatz(x, y, b, t(de, "urteil.margeHinweis"), 7.2f, ExportFarbe.NOTIZ) + 2f
            }
            // Bei Uneinheitlich steht auch hier Uneinheitlich, nicht die Einordnung des Medians
            val ordnung = if (uneinheitlich(d)) t(de, "urteil.uneinheitlich") else u.einordnung
            if (ordnung.isNotBlank()) y += satz(l, x, y, b, t(de, "urteil.einordnung"), ordnung)
        }
        if (u.warnung.isNotBlank() && !uneinheitlich(d)) y += l.absatz(x, y, b, u.warnung, 7.6f, ExportFarbe.AMBER, true) + 2f
        if (kompakt) return y - y0 + 2f
        grundAnzeige(d, de).takeIf { it.isNotBlank() }?.let { g -> y += l.absatz(x, y, b, g, 8.2f) + 2f }
        val grenze = if (uneinheitlich(d)) t(de, "urteil.grenzeUneinheitlich") else u.grenzeKurz
        if (grenze.isNotBlank()) y += l.absatz(x, y, b, grenze, 8.2f, ExportFarbe.TEXT, true) + 2f
        if (u.methode.isNotBlank() && !knapp) y += l.absatz(x, y, b, t(de, "urteil.methode", u.methode), 7.4f, ExportFarbe.NOTIZ) + 2f
        l.text(x, y, t(de, "urteil.hinweis"), 8.6f, ExportFarbe.ROT, true)
        return y + 12f - y0
    }

    // Niedrigster, mittlerer und hoechster Modellwert; ohne Zahlen die ersten drei
    private fun modellAuswahl(m: List<ExportDaten.ModellZeile>): List<ExportDaten.ModellZeile> {
        val mitZahl = m.filter { it.zahl != null }.sortedBy { it.zahl }
        if (mitZahl.size < m.size || mitZahl.size <= 3) return m.take(3)
        val median = mitZahl[mitZahl.size / 2].zahl ?: 0.0
        val mitte = mitZahl.drop(1).dropLast(1).minByOrNull { abs((it.zahl ?: 0.0) - median) }
        return listOfNotNull(mitZahl.first(), mitte, mitZahl.last()).distinct()
    }

    // Umrechnung der Dividende (in Euro gemeldet) in die Handelswaehrung der Aktie, wenn der Kurs bekannt ist: Waehrung und Faktor
    private fun divUmrechnung(d: ExportDaten): Pair<String, Double> =
        if (d.eurJeEinheit > 0.0 && d.waehrung.isNotBlank() && d.waehrung != "EUR") d.waehrung to (1.0 / d.eurJeEinheit) else "EUR" to 1.0

    // Wachstum der Dividende: sind beide Angaben gleich, steht nur die mit dem klaren Zeitraum
    private fun wachstumZeilen(v: DividendenUeberblick.Werte): List<Pair<String, Double>> {
        val a = v.wachstum
        val c = v.wachstum5
        return if (a != null && c != null && abs(a - c) < 0.05) listOf("div.wachstum5" to c)
        else listOfNotNull(a?.let { "div.wachstum" to it }, c?.let { "div.wachstum5" to it })
    }

    // Abzuege des Laenderrisikos je Gruppe; Gruppen ohne Abzug stehen mit 0, wenn mitNull gesetzt ist
    private val LAND_GRUPPEN = listOf(
        "GR_SANKTIONEN" to listOf("SANKTIONEN_EU", "SANKTIONEN_US", "REGISTER"), "GR_KONFLIKT" to listOf("KONFLIKT", "KRIEG"),
        "GR_REISE" to listOf("REISE"), "GR_STRUKTUR" to listOf("STRUKTUR"),
    )

    private fun landAbzuege(lr: ExportDaten.LandDaten, mitNull: Boolean): List<Pair<String, Double>> {
        val aus = ArrayList<Pair<String, Double>>()
        for ((gruppe, keys) in LAND_GRUPPEN) {
            val da = lr.bausteine.filter { it.first in keys }
            if (da.isEmpty()) { if (mitNull) aus += gruppe to 0.0 } else aus += da
        }
        aus += lr.bausteine.filter { it.first != "BASIS" && LAND_GRUPPEN.none { g -> it.first in g.second } }
        return aus
    }

    // Bewertungskennzahlen, die fehlen, obwohl andere da sind (Kurzbezeichnung, in beiden Sprachen gleich)
    private fun fehlendeKennzahlen(m: ExportDaten.Multiplikatoren, de: Boolean): List<String> {
        val aus = ArrayList<String>()
        if (m.kgv == null && (m.gewinnJeAktie ?: 0.0) >= 0.0) aus += "KGV"
        if (m.kgvErwartet == null && m.kgvErwartetAus == null) aus += if (de) "KGV erwartet" else "forward P/E"
        if (m.kbv == null) aus += if (de) "KBV" else "P/B"
        if (m.kuv == null) aus += if (de) "KUV" else "P/S"
        if (m.evEbitda == null) aus += "EV/EBITDA"
        return aus
    }

    // "38 in 18 Ländern"; bei Toechtern ohne Landesangabe mit ihrer Zahl, damit die Laender (und das Organigramm) nachzurechnen sind
    private fun toechterText(k: ExportDaten.KonzernDaten, t: (String, Array<String>) -> String): String = when {
        k.laender > 0 && k.ohneLand > 0 -> t(if (k.laender == 1) "konzern.ohneLand1" else "konzern.ohneLand", arrayOf(k.toechter.toString(), k.laender.toString(), k.ohneLand.toString()))
        k.laender > 0 -> t(if (k.laender == 1) "konzern.inLand1" else "konzern.inLaendern", arrayOf(k.toechter.toString(), k.laender.toString()))
        else -> k.toechter.toString()
    }

    private fun karten(d: ExportDaten, de: Boolean): List<Karte> {
        val aus = ArrayList<Karte>()
        val jw = d.jahreWaehrung.ifBlank { d.waehrung }
        if (d.kennzahlen.isNotEmpty()) aus += Karte(d.kennzahlenTitel, emptyList()) { l, b ->
            var y = kartenTitel(l, b, d.kennzahlenTitel)
            d.kennzahlen.forEach { (k, v) -> y += satz(l, 0f, y, b, k, v) }
            d.kennzahlenHinweise.forEach { y += hinweis(l, y, b, it) }
            y
        }
        for (liste in d.balkenListen.filter { it.zeilen.isNotEmpty() }) aus += Karte(liste.titel, emptyList()) { l, b ->
            var y = kartenTitel(l, b, liste.titel)
            val gross = liste.zeilen.maxOf { it.second }.coerceAtLeast(1e-9)
            for ((name, anteil) in liste.zeilen) {
                val wert = ExportFormat.anteil(anteil, 1, de)
                val zeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(name), 8.2f, false, b - ExportSchrift.breite(wert, 8.2f, true) - 10f)
                zeilen.forEachIndexed { i, s -> l.text(0f, y + i * 10.6f, s, 8.2f) }
                l.text(b, y, wert, 8.2f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                y += max(1, zeilen.size) * 10.6f + 1f
                l.rechteck(0f, y, b, 3.5f, ExportFarbe.GRAU_HELL, radius = 1.7f)
                l.rechteck(0f, y, max(2f, (anteil / gross * b).toFloat()), 3.5f, ExportFarbe.BLAU, radius = 1.7f)
                y += 7.5f
            }
            if (liste.hinweis.isNotBlank()) y += hinweis(l, y, b, liste.hinweis)
            y
        }
        d.urteil?.let { u -> aus += Karte(t(de, "urteil.titel"), listOf("modelle")) { l, b -> urteilZeichnen(l, 0f, 0f, b, u, d, de, true) } }
        waage(d)?.let { w ->
            aus += Karte(t(de, "card.waage"), emptyList()) { l, b ->
                var y = kartenTitel(l, b, t(de, "card.waage"))
                y += zeichneWaage(l, 0f, y + 4f, w, b, de, jw, Qualitaet.ausgenommen(d.sektor, d.branche)) + 4f
                if (d.waehrung.isNotBlank() && jw != d.waehrung) y += hinweis(l, y, b, t(de, "kurz.waehrungHinweis", jw, d.waehrung))
                y
            }
        }
        if (d.piotroski != null || d.altman != null) aus += Karte(t(de, "card.quali"), emptyList()) { l, b ->
            var y = kartenTitel(l, b, t(de, "card.quali"))
            d.piotroski?.let { p ->
                y += satz(l, 0f, y, b, t(de, "quali.piotroski"), t(de, "quali.von", p.score.toString(), p.pruefungen.size.toString()), ExportFarbe.TEXT)
                p.pruefungen.forEachIndexed { i, pr -> l.rechteck(i * 16.5f, y + 2f, 13f, 13f, pruefFarbe(pr.erfuellt), radius = 2f) }
                y += 22f
            }
            d.altman?.let { a ->
                l.text(0f, y, t(de, "quali.altman"), 8.3f, ExportFarbe.GRAU)
                l.text(b, y, ExportFormat.zahl(a.z, 2, de) + ", " + zoneText(a.zone, de), 8.3f, zoneFarbe(a.zone), true, SeitenAusrichtung.RECHTS)
                y += 13f
            }
            y
        }
        val mult = d.multiplikatoren?.takeIf { !it.leer }
        val auswahl = modellAuswahl(d.modelle)
        val bewQuellen = buildList {
            if (auswahl.isNotEmpty()) add("modelle")
            if (mult?.brancheKgv != null && mult.brancheDamodaran) add("damodaran")
        }
        if (mult != null || auswahl.isNotEmpty()) aus += Karte(t(de, "card.bew"), bewQuellen) { l, b ->
            var y = kartenTitel(l, b, t(de, "card.bew"))
            fun mal(v: Double?) = v?.takeIf { it.isFinite() }?.let { ExportFormat.zahl(it, 1, de) + "×" }
            if (mult != null) {
                mal(mult.kgv)?.let { y += satz(l, 0f, y, b, t(de, "bew.kgv"), it) }
                if (mult.kgv == null && (mult.gewinnJeAktie ?: 0.0) < 0.0) y += hinweis(l, y, b, t(de, "bew.keinKgv"))
                mal(mult.kgvErwartet)?.let { y += satz(l, 0f, y, b, t(de, if (mult.kgvErwartetGeschaetzt) "bew.kgvErwGeschaetzt" else "bew.kgvErw"), it) }
                mult.kgvErwartetAus?.let { y += hinweis(l, y, b, t(de, "bew.erwartetAus", ExportFormat.zahl(it, 1, de))) }
                mal(mult.kbv)?.let { y += satz(l, 0f, y, b, t(de, "bew.kbv"), it) }
                mal(mult.kuv)?.let { y += satz(l, 0f, y, b, t(de, "bew.kuv"), it) }
                mal(mult.evEbitda)?.let { y += satz(l, 0f, y, b, t(de, "bew.evEbitda"), it) }
                eingepreist(d)?.let { (e, _) ->
                    y += satz(l, 0f, y, b, t(de, "bew.dcf"), ExportFormat.prozent(e.wachstum, 1, de) + t(de, "bew.paSuffix"))
                    // Das eingepreiste Wachstum steht neben dem bisherigen, sonst sagt die Zahl allein nichts
                    bisherWert(d)?.let { g ->
                        // Der Zeitraum steht in der Bezeichnung (kurz genug fuer die Karte), sonst die Bezeichnung ohne Jahre
                        val wertText = ExportFormat.prozent(g, 1, de, true) + t(de, "bew.paSuffix")
                        val mitJahren = bisherJahre(d)?.let { (von, bis) -> t(de, "bew.bisherJahre", von, bis) }
                        val bez = if (mitJahren != null && ExportSchrift.breite(ExportSchrift.bereinigen(mitJahren), 8.3f) + ExportSchrift.breite(ExportSchrift.bereinigen(wertText), 8.3f, true) + 8f <= b) mitJahren else t(de, "bew.bisher")
                        y += satz(l, 0f, y, b, bez, wertText, if (g > 30.0) ExportFarbe.TEXT else farbeVorzeichen(g))
                    }
                }
            }
            if (mult != null) {
                val fehlen = fehlendeKennzahlen(mult, de)
                if (fehlen.isNotEmpty()) y += hinweis(l, y, b, t(de, "bew.nichtDa", fehlen.joinToString(", ")))
            }
            // [0.84] Modellwerte als eigener Abschnitt: Trennlinie, Ueberschrift, Werte, kurzer Hinweis darunter (Wunsch 29.11.)
            if (auswahl.isNotEmpty()) {
                if (mult != null) { y += 3f; l.linie(0f, y, b, y, ExportFarbe.LINIE); y += 7f }
                l.text(0f, y, t(de, "bew.modelleTitel"), 8.3f, ExportFarbe.TEXT, true)
                y += 8.3f * 1.45f
                auswahl.forEach { mz -> y += satz(l, 0f, y, b, mz.modell, mz.wert) }
                y += 2f
                y += hinweis(l, y, b, if (auswahl.size >= d.modelle.size) modelleAlleText(d.modelle.size, de) else t(de, "urteil.modelle3", auswahl.size.toString(), d.modelle.size.toString()))
            }
            y
        }
        d.analysten?.let { a ->
            aus += Karte(t(de, "card.analysten"), emptyList()) { l, b -> analystenKarte(l, b, a, d, de) }
        }
        d.dividende?.takeIf { it.rendite != null || it.jeAktieEuro != null }?.let { v ->
            aus += Karte(t(de, "card.div"), emptyList()) { l, b ->
                var y = kartenTitel(l, b, t(de, "card.div"))
                val a = divAnzeige(d)!!
                val dw = a.waehrung
                a.rendite?.let { y += satz(l, 0f, y, b, t(de, "div.rendite"), ExportFormat.prozent(it, 2, de)) }
                a.jeAktie?.let { y += satz(l, 0f, y, b, t(de, "div.jeAktie"), ExportFormat.zahl(it, divNk(it), de) + " " + dw) }
                a.quote?.let { y += satz(l, 0f, y, b, t(de, "div.quote"), ExportFormat.prozent(it, if (it < 10.0) 1 else 0, de)) }
                wachstumZeilen(v).forEach { (k, w) -> y += satz(l, 0f, y, b, t(de, k), ExportFormat.prozent(w, 1, de, true) + t(de, "bew.paSuffix"), farbeVorzeichen(w)) }
                if (v.jahre.size >= 2) {
                    y += 3f
                    y += hinweis(l, y, b, t(de, "div.jahre", dw) + (if (a.laufend != null) ", " + t(de, "div.laufendKurz") else ""))
                    y += jahresBalken(l, 0f, y, b, 38f, v.jahre.takeLast(if (a.laufend != null) 7 else 8), de, a.faktor, a.laufend)
                }
                y
            }
        }
        d.landRisiko?.let { lr ->
            aus += Karte(t(de, "card.land"), LAND_QUELLEN) { l, b -> landKarte(l, b, lr, de) }
        }
        if (d.insider.isNotEmpty() || d.halter.isNotEmpty()) aus += Karte(t(de, "card.insider"), d.insiderQuellen) { l, b -> insiderKarte(l, b, d, de) }
        d.konzern?.takeIf { it.mutter.isNotBlank() || it.leitung.isNotEmpty() || it.toechter > 0 }?.let { k ->
            aus += Karte(t(de, "card.konzern"), listOf("gleif", "wikipedia", "sec")) { l, b ->
                var y = kartenTitel(l, b, t(de, "card.konzern"))
                if (d.land.isNotBlank()) y += satz(l, 0f, y, b, t(de, "geschaeft.land"), d.land)
                if (k.mutter.isNotBlank()) y += kurzSatz(l, y, b, t(de, "konzern.mutter"), k.mutter)
                k.leitung.take(2).forEach { (n, r) -> y += kurzSatz(l, y, b, r, n) }
                if (d.fuehrungswechsel.isNotBlank()) y += hinweis(l, y, b, t(de, "konzern.wechselKurz"))
                if (d.mitarbeiter > 0) y += satz(l, 0f, y, b, t(de, "geschaeft.mitarbeiter"), ExportFormat.zahl(d.mitarbeiter.toDouble(), 0, de))
                if (k.toechter > 0) y += satz(l, 0f, y, b, t(de, "konzern.toechter"), toechterText(k) { key, w -> t(de, key, *w) })
                y
            }
        }
        return aus
    }

    // Bezeichnung links, Name rechts; lange Bezeichnungen (z. B. englische SEC-Titel) brechen links um, damit nichts in den Namen ragt
    internal fun kurzSatz(l: Leinwand, y: Float, b: Float, label: String, wert: String, groesse: Float = 8.3f): Float {
        val cleanLabel = ExportSchrift.bereinigen(label)
        val cleanWert = ExportSchrift.bereinigen(wert)
        val zeileH = groesse * 1.3f
        val lb = ExportSchrift.breite(cleanLabel, groesse)
        val platz = b - lb - 8f
        if (platz > 0f) {
            val wz = ExportSchrift.umbrechen(cleanWert, groesse, true, platz)
            if (wz.all { ExportSchrift.breite(it, groesse, true) <= platz }) {
                l.text(0f, y, label, groesse, ExportFarbe.GRAU)
                wz.forEachIndexed { i, s -> l.text(b, y + i * zeileH, s, groesse, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS) }
                return max(1, wz.size) * zeileH + groesse * 0.15f
            }
        }
        val wb = ExportSchrift.breite(cleanWert, groesse, true)
        val wertSpalte = min(wb, b * 0.48f).coerceAtLeast(40f)
        val labelSpalte = (b - wertSpalte - 8f).coerceAtLeast(40f)
        val lz = ExportSchrift.umbrechen(cleanLabel, groesse, false, labelSpalte)
        val wz = ExportSchrift.umbrechen(cleanWert, groesse, true, wertSpalte)
        val maxL = lz.maxOfOrNull { ExportSchrift.breite(it, groesse, false) } ?: 0f
        val maxW = wz.maxOfOrNull { ExportSchrift.breite(it, groesse, true) } ?: 0f
        if (maxL + 8f + maxW <= b) {
            lz.forEachIndexed { i, s -> l.text(0f, y + i * zeileH, s, groesse, ExportFarbe.GRAU) }
            wz.forEachIndexed { i, s -> l.text(b, y + i * zeileH, s, groesse, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS) }
            return max(1, max(lz.size, wz.size)) * zeileH + groesse * 0.15f
        }
        val lzVoll = ExportSchrift.umbrechen(cleanLabel, groesse, false, b)
        val wzVoll = ExportSchrift.umbrechen(cleanWert, groesse, true, b)
        lzVoll.forEachIndexed { i, s -> l.text(0f, y + i * zeileH, s, groesse, ExportFarbe.GRAU) }
        val wy = y + max(1, lzVoll.size) * zeileH
        wzVoll.forEachIndexed { i, s -> l.text(b, wy + i * zeileH, s, groesse, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS) }
        return (max(1, lzVoll.size) + max(1, wzVoll.size)) * zeileH + groesse * 0.15f
    }

    private fun analystenKarte(l: Leinwand, b: Float, a: ExportDaten.Analysten, d: ExportDaten, de: Boolean): Float {
        var y = kartenTitel(l, b, t(de, "card.analysten"))
        // Waehrung der Ziele: die Handelswaehrung, oder die genannte, wenn nicht umgerechnet werden konnte
        val w = a.waehrung.ifBlank { d.waehrung }
        if (a.anzahl > 0) y += satz(l, 0f, y, b, t(de, "an.anzahl"), a.anzahl.toString())
        a.note?.takeIf { it in 1.0..5.0 }?.let { n ->
            y += satz(l, 0f, y, b, t(de, "an.note"), t(de, "an.noteWert", ExportFormat.zahl(n, 1, de)) + ", " + t(de, "an.wort." + noteStufe(n)))
            // Skala 1 bis 5 mit Marke, die Enden sind beschriftet (1 steht rechts)
            l.rechteck(0f, y + 5f, b, 5f, ExportFarbe.GRAU_HELL, radius = 2.5f)
            val x = ((5.0 - n) / 4.0 * b).toFloat()
            l.dreieck(x, y + 2.5f, 6f, false, ExportFarbe.BLAU)
            y += 12f
            l.text(0f, y, t(de, "an.skalaLinks"), 6.5f, ExportFarbe.GRAU)
            l.text(b, y, t(de, "an.skalaRechts"), 6.5f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            y += 10f
        }
        val tief = a.zielTief; val hoch = a.zielHoch; val mittel = a.zielMittel
        val kurs = d.kurs.takeIf { a.waehrung.isBlank() }
        if (mittel != null && mittel > 0) {
            val abstand = kurs?.takeIf { it > 0 }?.let { (mittel / it - 1.0) }
            // Euro-Wert des Ziels in derselben Zeile (wenn er neben die Bezeichnung passt); der Wechselkurs steht oben auf der Seite, hier nur wenn dort kein Euro-Kurs steht
            val zielText = ExportFormat.preis(mittel, de) + " " + w
            val eur = if (a.waehrung.isBlank()) eurWert(d, mittel, de) else null
            val mitEuro = eur?.let { "$zielText ($it)" }
            val passt = mitEuro != null && ExportSchrift.breite(ExportSchrift.bereinigen(t(de, "an.ziel")), 8.3f) + ExportSchrift.breite(ExportSchrift.bereinigen(mitEuro), 8.3f, true) + 8f <= b
            y += satz(l, 0f, y, b, t(de, "an.ziel"), if (passt) mitEuro!! else zielText)
            if (eur != null && d.aenderung == null) y += hinweis(l, y, b, fxText(d, de))
            if (abstand != null) y += satz(l, 0f, y, b, t(de, "an.abstand"), ExportFormat.anteil(abstand, 1, de, true), farbeVorzeichen(abstand))
            if (zieleVeraltet(d)) y += hinweis(l, y, b, t(de, "an.veraltet"))
            if (tief != null && hoch != null && hoch > tief) {
                val lo = min(tief, kurs ?: tief) * 0.97
                val hi = max(hoch, kurs ?: hoch) * 1.03
                fun px(v: Double) = ((v - lo) / (hi - lo) * b).toFloat()
                l.rechteck(0f, y + 3f, b, 4f, ExportFarbe.GRAU_HELL, radius = 2f)
                l.rechteck(px(tief), y + 3f, px(hoch) - px(tief), 4f, ExportFarbe.BLAU_HELL, ExportFarbe.BLAU, 2f, 0.5f)
                l.linie(px(mittel), y + 0f, px(mittel), y + 10f, ExportFarbe.BLAU, 1.4f)
                if (kurs != null && kurs > 0) l.linie(px(kurs), y - 1f, px(kurs), y + 11f, ExportFarbe.TEXT, 1.2f)
                y += 13f
                // Spanne in einer Zeile, damit sich keine Beschriftungen ueberlagern
                y += satz(l, 0f, y, b, t(de, "an.spanne"), ExportFormat.preis(tief, de) + (if (de) " bis " else " to ") + ExportFormat.preis(hoch, de) + " " + w)
                l.text(0f, y, t(de, "an.legende", (kurs?.let { ExportFormat.preis(it, de) + " " + w } ?: "")), 6.8f, ExportFarbe.GRAU)
                y += 9f
            }
            if (kurs != null && kurs > 0 && tief != null && kurs < tief) y += hinweis(l, y, b, t(de, "an.unterTief"))
            if (kurs != null && kurs > 0 && hoch != null && kurs > hoch) y += hinweis(l, y, b, t(de, "an.ueberHoch"))
            if (a.anzahl in 1..4) y += hinweis(l, y, b, einzahl(de, "an.wenige", a.anzahl))
        }
        return y
    }

    // Stufe 1 bis 5 aus der Note (1 = beste): bis 1,5 Kaufen, bis 2,5 eher Kaufen, bis 3,5 Halten, bis 4,5 eher Verkaufen, sonst Verkaufen
    private fun noteStufe(n: Double): Int = if (n < 1.5) 1 else if (n < 2.5) 2 else if (n < 3.5) 3 else if (n < 4.5) 4 else 5

    private fun landKarte(l: Leinwand, b: Float, lr: ExportDaten.LandDaten, de: Boolean): Float {
        var y = kartenTitel(l, b, t(de, "card.land"))
        y += kurzSatz(l, y, b, t(de, "land.land"), lr.name)
        lr.punkte?.let { p ->
            y += satz(l, 0f, y, b, t(de, "land.punkte"), t(de, "land.punkteWert", ExportFormat.zahl(p, 0, de)), landFarbe(p))
            y += landSkala(l, 0f, y, b, p) + 3f
            lr.bausteine.firstOrNull { it.first == "BASIS" }?.let { (_, w) -> y += satz(l, 0f, y, b, t(de, "land.BASIS"), ExportFormat.zahl(w, 0, de), ExportFarbe.TEXT, 7.6f) }
            landAbzuege(lr, false).sortedBy { it.second }.take(3).forEach { (k, w) ->
                y += satz(l, 0f, y, b, t(de, "land.$k"), ExportFormat.zahl(w, 0, de), ExportFarbe.ROT, 7.6f)
            }
        }
        return y
    }

    private fun landFarbe(p: Double) = if (p >= 60.0) ExportFarbe.GRUEN else if (p >= 40.0) ExportFarbe.AMBER else ExportFarbe.ROT

    // Skala 0 bis 100 in drei Abschnitten mit Marke
    private fun landSkala(l: Leinwand, x: Float, y: Float, b: Float, p: Double): Float {
        val dritte = b / 5f
        l.rechteck(x, y + 4f, dritte * 2f, 5f, 0xF0B4B4)
        l.rechteck(x + dritte * 2f, y + 4f, dritte, 5f, 0xF3D9A4)
        l.rechteck(x + dritte * 3f, y + 4f, dritte * 2f, 5f, 0xA9DDBF)
        l.dreieck(x + (p.coerceIn(0.0, 100.0) / 100.0 * b).toFloat(), y + 1.5f, 6f, false, ExportFarbe.TEXT)
        return 12f
    }

    private class InsiderSumme(val nK: Int, val nV: Int, val tK: String, val tV: String, val aK: Double, val aV: Double)

    // Summen nur, wenn alle Betraege dieselbe Waehrung haben; sonst zaehlen die Meldungen (Balken) und der Betrag steht als Strich
    private fun insiderSumme(d: ExportDaten, de: Boolean): InsiderSumme {
        val k = d.insider.filter { it.kauf }
        val v = d.insider.filter { !it.kauf }
        val waehrungen = d.insider.filter { it.wert != null }.map { it.waehrung }.distinct()
        val einheitlich = waehrungen.size == 1
        val sk = k.sumOf { it.wert ?: 0.0 }
        val sv = v.sumOf { it.wert ?: 0.0 }
        fun text(summe: Double) = if (einheitlich) ExportFormat.kompakt(summe, de) + " " + waehrungen[0] else "–"
        val gross = max(sk, sv)
        val grossN = max(k.size, v.size).coerceAtLeast(1).toDouble()
        val aK = if (einheitlich && gross > 0.0) sk / gross else k.size / grossN
        val aV = if (einheitlich && gross > 0.0) sv / gross else v.size / grossN
        return InsiderSumme(k.size, v.size, text(sk), text(sv), aK, aV)
    }

    private fun insiderKarte(l: Leinwand, b: Float, d: ExportDaten, de: Boolean): Float {
        var y = kartenTitel(l, b, t(de, "card.insider"))
        if (d.insider.isNotEmpty()) {
            val s = insiderSumme(d, de)
            val iz = insiderZahlen(d, de)
            fun balken(label: String, anzahl: Int, personen: Int, text: String, anteil: Double, farbe: Int, hoch: Boolean) {
                l.dreieck(4f, y + 5f, 6f, hoch, farbe)
                l.text(12f, y, t(de, label, meldungenText(anzahl, de), personenText(personen, de)), 8.3f, ExportFarbe.GRAU)
                l.text(b, y, text, 8.3f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                y += 12f
                l.rechteck(0f, y, b, 4f, ExportFarbe.GRAU_HELL, radius = 2f)
                l.rechteck(0f, y, max(2f, (anteil * b).toFloat()), 4f, farbe, radius = 2f)
                y += 9f
            }
            balken("ins.kaeufe", s.nK, iz.personenKauf, s.tK, s.aK, ExportFarbe.GRUEN, true)
            balken("ins.verkaeufe", s.nV, iz.personenVerkauf, s.tV, s.aV, ExportFarbe.ROT, false)
            y += hinweis(l, y, b, t(de, "ins.zeitraum"))
        }
        d.halter.firstOrNull()?.let { h -> y += kurzSatz(l, y, b, t(de, "halter.groesster"), h.name + ", " + ExportFormat.prozent(h.anteil, 1, de)) }
        return y
    }

    // Balken je Kalenderjahr mit Wert darueber (wenn er ueber den Balken passt) und vierstelliger Jahreszahl darunter; faktor rechnet die Werte um
    // laufend: das laufende Jahr bis heute als letzter, hellerer Balken mit Stern
    private fun jahresBalken(l: Leinwand, x: Float, y: Float, b: Float, h: Float, jahre: List<Pair<Int, Double>>, de: Boolean, faktor: Double = 1.0, laufend: Pair<Int, Double>? = null): Float {
        val alle = if (laufend != null) jahre + laufend else jahre
        val gross = alle.maxOf { it.second }.coerceAtLeast(1e-9)
        // Eine Zahl Nachkommastellen fuer alle Balken: nach dem groessten Wert, kleine Betraege mit drei
        val nk = if (gross * faktor >= 100.0) 0 else if (gross * faktor >= 10.0) 1 else if (gross * faktor >= 1.0) 2 else 3
        val breite = b / alle.size
        val kopf = 8f
        alle.forEachIndexed { i, (jahr, w) ->
            val istLaufend = laufend != null && i == alle.size - 1
            val bh = (w / gross * (h - kopf)).toFloat().coerceAtLeast(1f)
            l.rechteck(x + i * breite + breite * 0.18f, y + h - bh, breite * 0.64f, bh, if (istLaufend) 0x8FB3F0 else ExportFarbe.BLAU)
            val wert = ExportFormat.zahl(w * faktor, nk, de)
            if (ExportSchrift.breite(wert, 5.8f, false) <= breite * 0.98f) l.text(x + i * breite + breite / 2f, y + h - bh - 7.5f, wert, 5.8f, ExportFarbe.TEXT, false, SeitenAusrichtung.MITTE)
            l.text(x + i * breite + breite / 2f, y + h + 2f, jahr.toString() + (if (istLaufend) "*" else ""), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
        }
        return h + 11f
    }

    // ------------------------------------------------------------ Eingepreistes Wachstum

    // Zinsaufwand durch Gesamtschulden (Prozent) nennt der Bericht nur als Zinssatz, wenn der Wert zu echten Krediten passt. Ein Wert unter
    // 0,5 % kommt von Nettozinsen (Zinsertraege abgezogen) oder Schulden einer Finanzsparte und waere als Satz irrefuehrend.
    internal const val ZINSSATZ_MIN = 0.5
    internal const val ZINSSATZ_MAX = 30.0

    internal fun zinssatzPlausibel(satz: Double): Boolean = satz.isFinite() && satz in ZINSSATZ_MIN..ZINSSATZ_MAX

    // Bisheriges Gewinnwachstum pro Jahr: dieselbe Rechnung wie die Seite (Jahresgewinne des Profils), ohne sie aus den Jahresabschluessen
    internal fun bisherWert(d: ExportDaten): Double? =
        if (d.wachstum != null) d.wachstum.bisher else ReverseDcf.bisher(d.jahre.mapNotNull { it.nettogewinn }.takeIf { it.size >= 3 } ?: emptyList())

    internal fun eingepreist(d: ExportDaten): Pair<ReverseDcf.Ergebnis, Double>? {
        d.wachstum?.let { w -> return if (w.noetig.ausserhalb) null else w.noetig to w.ziel }
        val m = d.multiplikatoren ?: return null
        val kgv = m.kgv?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val ziel = Bewertungsblick.zielKgv(m.brancheKgv)
        // [RM-5] Mit der Dividendenrendite wie die Wertpapierseite (die Dividenden der zehn Jahre zaehlen mit)
        val e = ReverseDcf.wachstum(kgv, 8.0, ziel, dividendenrendite = d.dividende?.rendite ?: 0.0)?.takeIf { !it.ausserhalb } ?: return null
        return e to ziel
    }

    // ------------------------------------------------------------ Kurzuebersicht

    // Zeile "Nicht auf dieser Seite: ...", an der Breite des Blatts umbrochen
    internal fun kurzFehlt(text: String): List<String> = ExportSchrift.umbrechen(ExportSchrift.bereinigen(text), 7.2f, false, INNEN)

    // Mindestabstand zwischen dem linken Hinweis und der rechten Kursspalte im Kopf
    internal const val KOPF_ABSTAND = 10f

    private fun kurzBlatt(d: ExportDaten, de: Boolean, imBericht: Boolean = false): Pair<Leinwand, Set<String>> {
        val l = Leinwand()
        // Kopf
        val nameH = l.absatz(RAND, RAND, 345f, d.name, 18f, ExportFarbe.TEXT, true)
        val untertitel = listOf(d.symbol, d.sektor.ifBlank { d.branche }).filter { it.isNotBlank() }.joinToString(", ")
        // [0.84] Der Untertitel bricht auf 345 pt um; die Kurzfassung-Marke folgt der letzten Zeile
        val utZeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(untertitel), 8.8f, false, 345f)
        var uw = 0f
        utZeilen.forEachIndexed { i, s -> uw = l.text(RAND, RAND + nameH + 2f + i * 11.5f, s, 8.8f, ExportFarbe.GRAU) }
        val utExtra = if (utZeilen.size > 1) (utZeilen.size - 1) * 11.5f else 0f
        var links = RAND + nameH + 16f + utExtra
        if (imBericht) {
            val kf = t(de, "kurz.kurzfassung")
            val trenner = if (untertitel.isBlank()) "" else "  "
            val tb = ExportSchrift.breite(trenner, 7.4f)
            if (uw + tb + ExportSchrift.breite(kf, 7.4f) <= 345f) {
                if (trenner.isNotEmpty()) l.text(RAND + uw, RAND + nameH + 3.2f + utExtra, trenner, 7.4f, ExportFarbe.GRAU)
                l.text(RAND + uw + tb, RAND + nameH + 3.2f + utExtra, kf, 7.4f, ExportFarbe.GRAU)
            } else {
                l.text(RAND, RAND + nameH + 14f + utExtra, kf, 7.4f, ExportFarbe.GRAU)
                links += 11f
            }
        }
        var ky = RAND
        // Zeilen der rechten Kursspalte: Grundlinie und linke Kante, damit kein Hinweis links in sie hineinlaeuft
        val rechts = ArrayList<Pair<Float, Float>>()
        d.kurs?.let { k ->
            val kt = ExportFormat.preis(k, de) + " " + d.waehrung
            l.text(BREITE - RAND, ky, kt, 18f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
            rechts += ky to (BREITE - RAND - ExportSchrift.breite(ExportSchrift.bereinigen(kt), 18f, true))
            ky += 24f
        }
        d.aenderung?.let { a ->
            val s = ExportFormat.prozent(a, 2, de, true)
            val bw = ExportSchrift.breite(ExportSchrift.bereinigen(s), 9.5f, true)
            l.text(BREITE - RAND, ky, s, 9.5f, farbeVorzeichen(a), true, SeitenAusrichtung.RECHTS)
            if (a != 0.0) l.dreieck(BREITE - RAND - bw - 8f, ky + 5.2f, 7f, a > 0, farbeVorzeichen(a))
            // Kurs in Euro auf derselben Zeile links der Veraenderung (ohne die Hoehe der Spalte zu aendern)
            val eur = d.kurs?.takeIf { d.waehrung.isNotBlank() && d.waehrung != "EUR" && d.eurJeEinheit > 0.0 && d.eurJeEinheit.isFinite() }
                ?.let { "≈ " + ExportFormat.preis(it * d.eurJeEinheit, de) + " EUR" }
            // Der Zeitraum der Aenderung steht dabei, links vom Pfeil; der Euro-Kurs rueckt nach links
            val vt = t(de, "kurz.aenderungVortag")
            val vtB = ExportSchrift.breite(ExportSchrift.bereinigen(vt), 6.8f)
            l.text(BREITE - RAND - bw - 18f, ky + 1.6f, vt, 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            if (eur != null) l.text(BREITE - RAND - bw - 18f - vtB - 8f, ky + 1f, eur, 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            rechts += ky to (BREITE - RAND - bw - 18f - vtB - (if (eur != null) 8f + ExportSchrift.breite(ExportSchrift.bereinigen(eur), 7.6f) else 0f))
            ky += 14f
        }
        if (d.kursStand.isNotBlank()) {
            l.text(BREITE - RAND, ky, d.kursStand, 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            rechts += ky to (BREITE - RAND - ExportSchrift.breite(ExportSchrift.bereinigen(d.kursStand), 7f))
            ky += 10f
        }
        val standText = t(de, "fuss.stand", d.stand)
        l.text(BREITE - RAND, ky, standText, 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
        rechts += ky to (BREITE - RAND - ExportSchrift.breite(ExportSchrift.bereinigen(standText), 7f))
        ky += 11f
        // Die Kurzuebersicht steht in der Handelswaehrung des Werts, nicht in der Anzeigewaehrung der App: eine Zeile
        // unter dem Namen sagt es, links neben der Kursspalte (kostet keine Hoehe, solange die Kursspalte hoeher ist)
        // Laeuft eine rechte Zeile (etwa der Kursstand mit langem Boersennamen) in die Hinweiszeile hinein, steht der Hinweis darunter
        fun hinweisKopf(text: String) {
            val w = ExportSchrift.breite(ExportSchrift.bereinigen(text), 7.2f)
            if (rechts.any { kotlin.math.abs(it.first - (links - 1f)) < 9f && RAND + w + KOPF_ABSTAND > it.second }) links = max(links, ky + 1f)
            l.text(RAND, links - 1f, text, 7.2f, ExportFarbe.NOTIZ)
            links += 9f
        }
        if (d.waehrung.isNotBlank()) {
            hinweisKopf(app.tryfolio.i18n.Runde19Texte.text(de, if (d.analysten?.let { it.zielTief != null || it.zielMittel != null || it.zielHoch != null } == true) "sb.waehrung" else "sb.waehrungOhneZiele", listOf(d.waehrung)))
            // Steht ein Euro-Wert da, nennt eine Zeile den Wechselkurs (einmal im Bericht)
            if (d.aenderung != null && eurAktiv(d)) {
                hinweisKopf(fxText(d, de))
            }
        }
        var y = max(links, ky + 4f)
        // Auf einen Blick: Einstufung der Modelle, Pro und Kontra
        y = schnellblick(l, y, d, de)
        // Kurschart ein Jahr, Hoch und Tief mit Datum und Waehrung
        if (d.kurve.size >= 2) {
            val h = 90f
            l.rechteck(RAND, y, INNEN, h, ExportFarbe.KARTE, null, 6f)
            l.text(RAND + 10f, y + 7f, t(de, "kurz.chartSchluss"), 8f, ExportFarbe.GRAU, true)
            // [0.83] Hoch und Tief zaehlen nur Schlusskurse: der aktuelle Kurs am Ende ist keiner, wenn der Handelstag nicht abgeschlossen ist
            val sp = ExportSchluss.spanne(schlussKurve(d)) ?: ExportSchluss.spanne(d.kurve)!!
            val hoch = sp.hoch; val tief = sp.tief
            val iHoch = sp.iHoch; val iTief = sp.iTief
            val wz = if (d.waehrung.isBlank()) "" else " " + d.waehrung
            val tagH = d.kurveZeit.getOrNull(iHoch)?.let { ExportFormat.datum(it, de, anzeigeZone(d)) }
            val tagT = d.kurveZeit.getOrNull(iTief)?.let { ExportFormat.datum(it, de, anzeigeZone(d)) }
            val ht = if (tagH != null && tagT != null) t(de, "kurz.hochTiefTag", ExportFormat.preis(hoch, de) + wz, tagH, ExportFormat.preis(tief, de) + wz, tagT)
            else t(de, "kurz.hochTief", ExportFormat.preis(hoch, de) + wz, ExportFormat.preis(tief, de) + wz)
            l.text(BREITE - RAND - 10f, y + 7f, ht, 7.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            val achseB = 32f
            val cx = RAND + 10f + achseB; val cy = y + 20f; val cb = INNEN - 20f - achseB; val ch = 40f
            val skala = linienchart(
                l, cx, cy, cb, ch, listOf(d.kurve to ExportFarbe.BLAU), true,
                achse = { v -> ExportFormat.preis(v, de) }, zeiten = d.kurveZeit, zone = anzeigeZone(d), de = de,
            )
            if (skala != null && d.kurve.size > 2) {
                val n = d.kurve.size
                fun punkt(i: Int, farbe: Int) {
                    val px = cx + cb * i / (n - 1).toFloat()
                    val py = cy + ch - (((d.kurve[i] - skala.first) / (skala.second - skala.first)).toFloat() * ch)
                    l.kreis(px, py, 2.6f, ExportFarbe.HINTERGRUND, farbe)
                }
                punkt(iHoch, ExportFarbe.GRUEN)
                punkt(iTief, ExportFarbe.ROT)
            }
            // Anfangs- und Endkurs stehen mit Datum an der Linie (eine Preisachse hat das Bild nicht)
            l.text(RAND + 10f, y + h - 11f, d.kurveVon + (if (d.kurveVon.isBlank()) "" else ": ") + ExportFormat.preis(d.kurve.first(), de) + wz, 6.8f, ExportFarbe.GRAU)
            // [0.83] Ist der letzte Punkt kein Schlusskurs, steht "aktuell" dabei ("23.11.2026, aktuell: 183,40 EUR")
            val bisKopf = if (d.kurveAktuell) listOf(d.kurveBis, t(de, "kurz.aktuell")).filter { it.isNotBlank() }.joinToString(", ") else d.kurveBis
            l.text(BREITE - RAND - 10f, y + h - 11f, bisKopf + (if (bisKopf.isBlank()) "" else ": ") + ExportFormat.preis(d.kurve.last(), de) + wz, 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            y += h + 10f
        }
        // Karten in zwei Spalten, die kuerzere zuerst; was nicht passt, wird am Ende genannt
        val basisQuellen = buildList {
            if (d.yahooGenutzt) add("yahoo")
            if (eurAktiv(d)) add("ezb")
        }
        val alleKarten = karten(d, de)
        val alleQuellen = d.quellenAufloeser?.invoke((basisQuellen + alleKarten.flatMap { it.quellen }).distinct()) ?: d.quellen
        val groesstQuellenH = ExportSchrift.umbrechen(ExportSchrift.bereinigen(if (alleQuellen.isEmpty()) "" else t(de, "fuss.quellen", quellenText(alleQuellen))), 7.2f, false, INNEN).size.coerceAtMost(4) * 9f + 4f
        val spaltenB = (INNEN - 12f) / 2f
        val pad = 9f
        val gemessen = alleKarten.map { k ->
            val inhalt = Leinwand()
            val h = k.zeichne(inhalt, spaltenB - 2 * pad) + 2 * pad
            Triple(k, h, inhalt)
        }
        fun fehltName(k: Karte) = if (k.name == t(de, "card.insider")) t(de, "kurz.insiderEinzel") else k.name
        // [0.85 L-2] Grenze dynamisch an die tatsaechliche Zeilenzahl von kurz.fehlt und den Quellenblock anpassen
        var reserviertFehlt = 0f
        var platziert: List<Pair<Int, Triple<Karte, Float, Leinwand>>> = emptyList()
        var fehlt = emptyList<String>()
        var qz = emptyList<String>()
        var quellenH = groesstQuellenH
        for (versuch in 0 until 6) {
            val grenze = FUSS_OBEN - quellenH - reserviertFehlt - 4f
            val spalten = floatArrayOf(y, y)
            val pList = ArrayList<Pair<Int, Triple<Karte, Float, Leinwand>>>()
            val fList = ArrayList<String>()
            for (item in gemessen) {
                val reihenfolge = if (spalten[0] <= spalten[1]) listOf(0, 1) else listOf(1, 0)
                val s = reihenfolge.firstOrNull { spalten[it] + item.second <= grenze }
                if (s == null) { fList += fehltName(item.first); continue }
                pList += s to item
                spalten[s] += item.second + 10f
            }
            val ids = (basisQuellen + pList.flatMap { it.second.first.quellen }).distinct()
            val quellen = d.quellenAufloeser?.invoke(ids) ?: d.quellen
            val quellenZeile = if (quellen.isEmpty()) "" else t(de, "fuss.quellen", quellenText(quellen))
            val qNeu = ExportSchrift.umbrechen(ExportSchrift.bereinigen(quellenZeile), 7.2f, false, INNEN).take(4)
            val qhNeu = qNeu.size * 9f + 4f
            val fzNeu = if (fList.isEmpty()) emptyList() else kurzFehlt(t(de, if (imBericht) "kurz.fehltBericht" else "kurz.fehlt", fList.joinToString(", ")))
            val noetigFehlt = if (fzNeu.isEmpty()) 0f else fzNeu.size * 9f + 4f
            val maxUnten = max(if (spalten[0] > y) spalten[0] - 10f else y, if (spalten[1] > y) spalten[1] - 10f else y)
            platziert = pList
            fehlt = fList
            qz = qNeu
            quellenH = qhNeu
            if (maxUnten <= FUSS_OBEN - qhNeu - noetigFehlt - 4f) break
            reserviertFehlt = max(reserviertFehlt + 9f, noetigFehlt)
        }
        val spaltenDraw = floatArrayOf(y, y)
        val gezeigt = ArrayList<Karte>()
        for ((s, item) in platziert) {
            val (k, h, inhalt) = item
            val x = RAND + s * (spaltenB + 12f)
            l.rechteck(x, spaltenDraw[s], spaltenB, h, ExportFarbe.KARTE, null, 6f)
            l.uebernehmen(inhalt, x + pad, spaltenDraw[s] + pad)
            spaltenDraw[s] += h + 10f
            gezeigt += k
        }
        // Quellen am Fuss: nur die der gezeigten Karten
        qz.forEachIndexed { i, s -> l.text(RAND, FUSS_OBEN - quellenH + i * 9f, s, 7.2f, ExportFarbe.NOTIZ) }
        if (fehlt.isNotEmpty()) {
            // Die Zeile bricht um, wenn viele Karten fehlen; die erste Zeile rueckt hoch, die letzte bleibt an ihrem Platz
            val fz = kurzFehlt(t(de, if (imBericht) "kurz.fehltBericht" else "kurz.fehlt", fehlt.joinToString(", ")))
            fz.forEachIndexed { i, s -> l.text(RAND, FUSS_OBEN - quellenH - 2f - 9f * (fz.size - i), s, 7.2f, ExportFarbe.NOTIZ) }
        }
        return l to gezeigt.map { it.name }.toSet()
    }

    // Kasten "Auf einen Blick" (engine/ExportSchnellblick.kt): oben die Einstufung der Bewertungsmodelle mit dem Hinweis direkt daneben
    // und einem Satz zur Begruendung, darunter links, was dafuer, rechts, was dagegen spricht. Liefert die neue Hoehe; ohne Inhalt bleibt y.
    private fun schnellblick(l: Leinwand, y0: Float, d: ExportDaten, de: Boolean): Float {
        val sb = ExportSchnellblick.berechnen(d, de)
        val u = d.urteil?.takeIf { it.einstufung.isNotBlank() }
        val keine = d.keineEinstufung.isNotBlank() && u == null
        if (sb.leer && u == null && !keine) return y0
        val pad = 9f
        val luecke = 14f
        val spalteB = (INNEN - 2 * pad - luecke) / 2f
        val groesse = 8.2f
        val zeile = groesse * 1.3f
        val einzug = 9f
        fun umbruch(punkte: List<String>) = punkte.map { ExportSchrift.umbrechen(ExportSchrift.bereinigen(it), groesse, false, spalteB - einzug) }
        val pro = umbruch(sb.pro)
        val kontra = umbruch(sb.kontra)
        fun hoehe(z: List<List<String>>) = if (z.isEmpty()) zeile * 1.6f else z.sumOf { it.size } * zeile + z.size * 3f
        // Satz unter der Kopfzeile: Begruendung der Einstufung oder, ohne Einstufung, der Grund
        val kopfText = if (u != null) grundAnzeige(d, de).ifBlank { t(de, "pk.einstufung") } else if (keine) t(de, "kurz.keineEinstufung", d.keineEinstufung) else ""
        val kopfBreite = if (u != null) INNEN - 2 * pad - 118f else INNEN - 2 * pad
        val kopfZeilen = if (kopfText.isBlank()) emptyList() else ExportSchrift.umbrechen(ExportSchrift.bereinigen(kopfText), 7.6f, false, kopfBreite)
        val kopf = if (kopfZeilen.isEmpty()) 16f else 17f + kopfZeilen.size * 10f + 3f
        val h = pad + kopf + 14f + max(hoehe(pro), hoehe(kontra)) + pad
        l.rechteck(RAND, y0, INNEN, h, ExportFarbe.KARTE, null, 6f)
        val x0 = RAND + pad
        l.text(x0, y0 + pad, t(de, "pk.titel"), 9.5f, ExportFarbe.TEXT, true)
        if (u != null) l.text(RAND + INNEN - pad, y0 + pad - 2f, einstufungAnzeige(d, de), 12f, einstufungFarbe(d), true, SeitenAusrichtung.RECHTS)
        kopfZeilen.forEachIndexed { i, s -> l.text(x0, y0 + pad + 15f + i * 10f, s, 7.6f, ExportFarbe.GRAU) }
        if (u != null) l.text(RAND + INNEN - pad, y0 + pad + 15f, t(de, "urteil.hinweis"), 8.2f, ExportFarbe.ROT, true, SeitenAusrichtung.RECHTS)
        val yk = y0 + pad + kopf
        fun spalte(x: Float, titel: String, farbe: Int, hoch: Boolean, z: List<List<String>>, leerText: String) {
            l.dreieck(x + 4f, yk + 5f, 6f, hoch, farbe)
            l.text(x + 12f, yk, titel, 8.6f, farbe, true)
            var y = yk + 14f
            if (z.isEmpty()) {
                ExportSchrift.umbrechen(ExportSchrift.bereinigen(leerText), groesse, false, spalteB).forEachIndexed { i, s -> l.text(x, y + i * zeile, s, groesse, ExportFarbe.GRAU) }
                return
            }
            for (punkt in z) {
                l.kreis(x + 2.5f, y + groesse * 0.5f, 1.8f, farbe)
                punkt.forEachIndexed { i, s -> l.text(x + einzug, y + i * zeile, s, groesse, ExportFarbe.TEXT) }
                y += punkt.size * zeile + 3f
            }
        }
        spalte(x0, t(de, "pk.pro"), ExportFarbe.GRUEN, true, pro, t(de, "pk.keinePro"))
        spalte(x0 + spalteB + luecke, t(de, "pk.kontra"), ExportFarbe.ROT, false, kontra, t(de, "pk.keine"))
        return y0 + h + 10f
    }

    fun kurzuebersicht(d: ExportDaten, de: Boolean): List<ExportSeite> = fertig(listOf(kurzBlatt(d, de).first), d, de)

    // ------------------------------------------------------------ Bericht

    private class Bau(val d: ExportDaten, val de: Boolean) {
        val blaetter = ArrayList<Leinwand>()
        var l = Leinwand()
        var y = RAND
        // Kapitel mit der Seite, auf der sie beginnen (Seite 1 ist die Kurzfassung)
        val inhalt = ArrayList<Pair<String, Int>>()
        // Karten, die die Kurzfassung auf Seite 1 schon zeigt (Namen); der Bericht wiederholt sie nicht
        var kurzGezeigt: Set<String> = emptySet()

        // Ueberschrift, unter der noch kein Inhalt steht: Beginn ihrer Befehle, ihre Lage und die Zahl der Eintraege des Verzeichnisses davor
        private var kopfBefehl = -1
        private var kopfY = 0f
        private var kopfInhalt = 0

        // Ueberschrift samt Einleitungsabsaetzen (Notizen), die vor einer Tabelle stehen: Beginn der Befehle, Lage, Verzeichnisstand.
        // Gilt, bis Tabellen- oder Zeileninhalt folgt; beginnt die Tabelle auf einer neuen Seite, zieht der Anker mit
        private var ankerBefehl = -1
        private var ankerY = 0f
        private var ankerInhalt = 0

        fun t(key: String, vararg w: String) = ExportBericht.t(de, key, *w)

        fun neu() { if (l.befehle.isNotEmpty()) blaetter += l; l = Leinwand(); y = RAND; kopfBefehl = -1; ankerBefehl = -1 }

        // Eine Ueberschrift ohne Inhalt darunter bleibt nie allein am Seitenende: sie zieht mit dem Inhalt auf die neue Seite
        // (auch das Verzeichnis nennt dann die Seite, auf der der Inhalt steht)
        private fun umziehen(von: Int = kopfBefehl, vonY: Float = kopfY, ab: Int = kopfInhalt) {
            val mit = l.befehle.subList(von, l.befehle.size).toList()
            repeat(mit.size) { l.befehle.removeAt(l.befehle.size - 1) }
            val dy = RAND - vonY
            val altY = y
            neu()
            for (c in mit) l.befehle += c.verschoben(0f, dy)
            y = altY + dy
            for (i in ab until inhalt.size) inhalt[i] = inhalt[i].first to (blaetter.size + 1)
        }

        // [0.82] Kopfzeile der laufenden Tabelle: steht oben auf jeder Folgeseite (null ausserhalb einer Tabelle)
        var tabKopf: Pair<Float, (Leinwand, Float) -> Unit>? = null

        fun platz(h: Float, ueberschrift: Boolean = false, tabelle: Boolean = false) {
            if (y + h > FUSS_OBEN - 6f) {
                if (kopfBefehl in 0 until l.befehle.size) umziehen() else neu()
                kopfBefehl = -1
                if (tabelle && !ueberschrift) tabKopf?.let { (kh, zeichne) -> zeichne(l, y); y += kh }
            }
            if (!ueberschrift) kopfBefehl = -1
        }

        // [0.82] Kopfzeile einer Tabelle: bleibt mit den ersten zwei Zeilen zusammen (eine kleine Tabelle ganz, zeilenGesamt = Hoehe aller Zeilen,
        // 0 = unbekannt); die folgenden block-Aufrufe wiederholen sie oben auf jeder Folgeseite, bis ende() aufgerufen wird
        fun kopf(h: Float, zeilenGesamt: Float = 0f, zeile: Float = 13.5f, zeichne: (Leinwand, Float) -> Unit) {
            tabKopf = null
            val noetig = SeitenRegeln.tabellenStart(h, zeilenGesamt, zeile)
            // Reicht der Platz nicht, zieht die Ueberschrift mit ihrer Einleitung auf die neue Seite (nur, wenn sie nicht schon oben steht und nicht zu hoch ist)
            if (y + noetig > FUSS_OBEN - 6f && SeitenRegeln.ankerZiehtMit(ankerBefehl in 0 until l.befehle.size, ankerY, y, RAND)) {
                umziehen(ankerBefehl, ankerY, ankerInhalt)
            }
            platz(noetig)
            ankerBefehl = -1
            zeichne(l, y)
            y += h
            tabKopf = h to zeichne
        }

        fun ende() { tabKopf = null }

        // [0.82] Liste aus Eintraegen mit bekannter Hoehe: eine kurze bleibt zusammen, eine lange bricht mit mindestens zwei Eintraegen je Seite
        fun liste(hs: List<Float>, zusammen: Float = SeitenRegeln.LISTE_ZUSAMMEN, zeichne: (Int) -> Unit) {
            // [0.84] Die Teilung gilt fuer jede Folgeseite: nach jedem Umbruch werden die restlichen Eintraege neu geteilt, so dass nie ein einzelner Punkt allein steht
            var i = 0
            var umgebrochen = false
            while (i < hs.size) {
                val rest = hs.subList(i, hs.size)
                val k = SeitenRegeln.listeTeilung(rest, FUSS_OBEN - 6f - y, zusammen)
                if (k >= rest.size || (k == 0 && umgebrochen)) { for (j in i until hs.size) zeichne(j); break }
                if (k == 0) { platz(100_000f, false, tabKopf != null); umgebrochen = true; continue }
                for (j in i until i + k) zeichne(j)
                platz(100_000f, false, tabKopf != null)
                umgebrochen = true
                i += k
            }
        }

        // Aufzaehlung aus Absaetzen (jeder mit "• " davor), als Liste gesetzt
        fun absatzListe(texte: List<String>, groesse: Float, farbe: Int = ExportFarbe.TEXT) {
            val hs = texte.map { ExportSchrift.umbrechen(ExportSchrift.bereinigen(it), groesse, false, INNEN).size * groesse * 1.35f + 5f }
            liste(hs) { i -> absatz(texte[i], groesse, farbe) }
        }

        private fun kopfMerken(abstandOben: Float = 0f) {
            if (kopfBefehl < 0) { kopfBefehl = l.befehle.size; kopfY = y - abstandOben; kopfInhalt = inhalt.size; ankerBefehl = kopfBefehl; ankerY = kopfY; ankerInhalt = kopfInhalt }
        }

        fun kapitel(titel: String) {
            tabKopf = null
            platz(110f, true)
            kopfMerken()
            inhalt += titel to (blaetter.size + 1)
            if (y > RAND + 1f) y += 10f
            l.text(RAND, y, titel, 14f, ExportFarbe.TEXT, true)
            l.linie(RAND, y + 20f, BREITE - RAND, y + 20f, ExportFarbe.BLAU, 1.3f)
            y += 28f
        }

        fun unter(titel: String) {
            tabKopf = null
            platz(60f, true)
            kopfMerken()
            y += 4f
            l.text(RAND, y, titel, 9.5f, ExportFarbe.TEXT, true)
            y += 15f
        }

        fun absatz(text: String, groesse: Float = 8.6f, farbe: Int = ExportFarbe.TEXT) {
            val zeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(text), groesse, false, INNEN)
            val z = groesse * 1.35f
            // [0.82] Kurze Absaetze bleiben ganz auf einer Seite, lange brechen mit mindestens zwei Zeilen je Seite (SeitenRegeln)
            var i = 0
            var erzwungen = false
            while (i < zeilen.size) {
                val rest = zeilen.subList(i, zeilen.size)
                val frei = ((FUSS_OBEN - 6f - y) / z).toInt().coerceAtLeast(0)
                var nimm = SeitenRegeln.absatzTeilung(rest, frei)
                if (nimm == 0 && !erzwungen) { platz(100_000f); erzwungen = true; continue }
                if (nimm == 0) nimm = min(frei, rest.size).coerceAtLeast(1)
                erzwungen = false
                platz(z * nimm)
                for (j in 0 until nimm) { l.text(RAND, y, rest[j], groesse, farbe); y += z }
                i += nimm
                if (i < zeilen.size) platz(100_000f)
            }
            y += 5f
        }

        fun notiz(text: String) = absatz(text, 7.8f, ExportFarbe.NOTIZ)

        fun zeile(label: String, wert: String, farbe: Int = ExportFarbe.TEXT) {
            ankerBefehl = -1
            platz(15f, false, tabKopf != null)
            l.text(RAND, y, label, 8.6f, ExportFarbe.GRAU)
            l.text(BREITE - RAND, y, wert, 8.6f, farbe, true, SeitenAusrichtung.RECHTS)
            y += 13.5f
            l.linie(RAND, y - 2.5f, BREITE - RAND, y - 2.5f, ExportFarbe.LINIE, 0.5f)
        }

        fun block(h: Float, zeichne: (Leinwand, Float) -> Unit) {
            ankerBefehl = -1
            platz(h, false, tabKopf != null)
            zeichne(l, y)
            y += h
        }
    }

    // Inhaltsverzeichnis oben auf Seite 2: Kurzfassung und die vorhandenen Kapitel mit ihrer Seite
    private fun inhaltZeichnen(b: Bau, toc: List<Pair<String, Int>>) {
        b.platz(30f + (toc.size + 1) * 12.5f)
        b.l.text(RAND, b.y, b.t("kap.inhalt"), 9.5f, ExportFarbe.TEXT, true)
        b.y += 15f
        fun zeile(titel: String, seite: Int) {
            b.l.text(RAND, b.y, titel, 8.6f, ExportFarbe.TEXT)
            b.l.text(BREITE - RAND, b.y, seite.toString(), 8.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            b.y += 12.5f
        }
        zeile(b.t("toc.kurz"), 1)
        toc.forEach { (titel, seite) -> zeile(titel, seite) }
        b.y += 6f
    }

    // Baut die Blaetter des Berichts; mit toc steht das Inhaltsverzeichnis auf Seite 2 (die Seitenzahlen kommen aus einem Durchlauf davor)
    private fun bauen(d: ExportDaten, de: Boolean, toc: List<Pair<String, Int>>?): Pair<List<Leinwand>, List<Pair<String, Int>>> {
        val b = Bau(d, de)
        // Erste Seite ist die Kurzuebersicht, danach die Kapitel mit Daten
        val kurz = kurzBlatt(d, de, true)
        b.blaetter += kurz.first
        b.kurzGezeigt = kurz.second
        if (toc != null) inhaltZeichnen(b, toc)
        for (k in kapitel(d)) {
            if (k == ExportKapitel.QUELLEN) { luecken(b); glossar(b) }
            when (k) {
                ExportKapitel.GESCHAEFT -> geschaeft(b)
                ExportKapitel.BILANZ -> bilanz(b)
                ExportKapitel.BEWERTUNG -> bewertung(b)
                ExportKapitel.MODELLE -> modelle(b)
                ExportKapitel.DIVIDENDE -> dividende(b)
                ExportKapitel.SZENARIEN -> szenarien(b)
                ExportKapitel.MARKT -> markt(b)
                ExportKapitel.LAND -> land(b)
                ExportKapitel.KONZERN -> konzern(b)
                ExportKapitel.INSIDER -> insider(b)
                ExportKapitel.NACHRICHTEN -> nachrichten(b)
                ExportKapitel.QUELLEN -> quellenKapitel(b)
            }
        }
        if (b.l.befehle.isNotEmpty()) b.blaetter += b.l
        return b.blaetter to b.inhalt
    }

    // Das Verzeichnis verschiebt die Seiten, darum zwei Durchlaeufe mit Verzeichnis: der zweite traegt die Seitenzahlen des ersten
    // (das Verzeichnis ist in beiden gleich hoch, die Seiten stimmen dann)
    fun bericht(d: ExportDaten, de: Boolean): List<ExportSeite> {
        val ohne = bauen(d, de, null)
        if (ohne.second.size < 2) return fertig(ohne.first, d, de)
        val erst = bauen(d, de, ohne.second)
        val zweit = bauen(d, de, erst.second)
        return fertig(zweit.first, d, de)
    }

    // ---- Geschaeft

    private val ENGLISCH = setOf("the", "and", "of", "through", "its", "which", "that", "with", "for", "operates", "company", "provides", "is", "in", "as", "an", "to")

    // Ob ein Beschreibungstext erkennbar englisch ist (in der deutschen Fassung kennzeichnen wir den Originaltext)
    internal fun istEnglisch(text: String): Boolean {
        val w = text.lowercase().split(Regex("[^a-zäöüß]+")).filter { it.length >= 2 }.take(60)
        if (w.size < 12) return false
        return w.count { it in ENGLISCH } * 100 / w.size >= 22
    }

    // Eine Nachricht mit Datum, Titel und Quelle
    // [0.82] Die Titel stehen ganz da (Umbruch, nie abgeschnitten); eine kurze Liste bleibt auf einer Seite, eine lange bricht mit mindestens zwei Meldungen je Seite
    private fun nachrichtHoehen(liste: List<ExportDaten.Nachricht>): List<Float> =
        liste.map { ExportSchrift.umbrechen(ExportSchrift.bereinigen(it.titel), 8.4f, true, INNEN - 78f).size * 11f + 12f }

    private fun nachrichtListe(b: Bau, liste: List<ExportDaten.Nachricht>) {
        b.liste(nachrichtHoehen(liste)) { i -> nachrichtBlock(b, liste[i]) }
    }

    private fun nachrichtBlock(b: Bau, n: ExportDaten.Nachricht) {
        val zeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(n.titel), 8.4f, true, INNEN - 78f)
        val h = zeilen.size * 11f + 12f
        b.block(h) { l, y ->
            l.text(RAND, y, n.datum, 7.6f, ExportFarbe.GRAU)
            zeilen.forEachIndexed { i, s -> l.text(RAND + 78f, y + i * 11f, s, 8.4f, ExportFarbe.TEXT, true) }
            l.text(RAND + 78f, y + zeilen.size * 11f, n.quelle, 7.4f, ExportFarbe.NOTIZ)
        }
    }

    // [0.83] Spalten Gewinn, Marge, Anteil am Konzerngewinn; Verlust rot. Die Zeile "nicht zugeordnet" steht immer da, wenn die Summe nicht aufgeht.
    private fun segmentGewinnZeilen(b: Bau, u: app.tryfolio.market.SecBericht.Auswertung, g: SegmentQualitaet.SegmentErgebnis) {
        val de = b.de
        fun tx(k: String, vararg w: String) = Qualitaet083Texte.text(de, k, *w)
        val ra = BREITE - RAND
        val rm = ra - 56f
        val rg = rm - 66f
        val nameBreite = rg - 70f - RAND
        fun betrag(v: Double) = ExportFormat.kompakt(v, de) + (if (u.gewinnWaehrung.isBlank()) "" else " " + u.gewinnWaehrung)
        fun farbe(v: Double?) = if (v != null && v < 0.0) ExportFarbe.ROT else ExportFarbe.TEXT
        fun pct(v: Double?, nk: Int) = if (v == null) "–" else ExportFormat.anteil(v, nk, de)
        b.unter(tx("seg.titel") + " " + u.jahr)
        b.block(12f) { l, y ->
            l.text(rg, y, tx("seg.kopfGewinn"), 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            l.text(rm, y, tx("seg.kopfMarge"), 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            l.text(ra, y, tx("seg.kopfAnteil"), 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
        }
        fun zeile(name: String, gewinn: Double, marge: Double?, anteil: Double?, fett: Boolean = false) {
            val z = ExportSchrift.umbrechen(ExportSchrift.bereinigen(name), 8.4f, false, nameBreite)
            val h = max(1, z.size) * 11f + 5f
            b.block(h) { l, y ->
                z.forEachIndexed { i, t -> l.text(RAND, y + i * 11f, t, 8.4f, ExportFarbe.TEXT, fett) }
                l.text(rg, y, betrag(gewinn), 8.4f, farbe(gewinn), fett, SeitenAusrichtung.RECHTS)
                l.text(rm, y, pct(marge, 1), 8.4f, farbe(marge), fett, SeitenAusrichtung.RECHTS)
                l.text(ra, y, pct(anteil, 0), 8.4f, farbe(anteil), fett, SeitenAusrichtung.RECHTS)
            }
        }
        for (z in g.zeilen) zeile(regionName(z.name, de), z.gewinn, z.marge, z.anteil)
        g.nichtZugeordnet?.let { zeile(tx("seg.nichtZugeordnet"), it, null, g.nichtZugeordnetAnteil) }
        zeile(tx("seg.konzern"), g.konzernGewinn, g.konzernMarge, if (g.konzernGewinn > 0.0) 1.0 else null, true)
        b.notiz(tx("seg.info"))
    }

    // [0.83] Cash-Conversion und Accruals-Verhaeltnis (nicht fuer Banken und Versicherer, der Aufrufer prueft)
    private fun ertragsqualitaetZeilen(b: Bau, e: SegmentQualitaet.Ertragsqualitaet) {
        val de = b.de
        fun tx(k: String, vararg w: String) = Qualitaet083Texte.text(de, k, *w)
        b.unter(tx("eq.titel"))
        e.conversion?.let { b.zeile(tx("eq.conv"), ExportFormat.anteil(it, 0, de) + "  (" + tx("eq.convHint", e.conversionJahre.toString(), e.conversionBis.take(4)) + ")") }
        e.accruals?.let { b.zeile(tx("eq.accr"), ExportFormat.anteil(it, 1, de, true) + "  (" + e.accrualsEnde.take(4) + ")") }
        for (j in e.jahre.reversed()) {
            if (j.conversion == null && j.accruals == null) continue
            b.zeile(j.ende.take(4), tx("eq.kopfConv") + " " + (j.conversion?.let { ExportFormat.anteil(it, 0, de) } ?: "–") + ", " + tx("eq.kopfAccr") + " " + (j.accruals?.let { ExportFormat.anteil(it, 1, de, true) } ?: "–"))
        }
        b.notiz(tx("eq.info"))
    }

    // [0.83] Deckung von Dividende und Rueckkaeufen durch den Free Cashflow
    private fun deckungZeilen(b: Bau, dk: SegmentQualitaet.Deckung) {
        val de = b.de
        fun tx(k: String, vararg w: String) = Qualitaet083Texte.text(de, k, *w)
        val w = b.d.jahreWaehrung.ifBlank { b.d.waehrung }
        fun betrag(v: Double) = ExportFormat.kompakt(v, de) + (if (w.isBlank()) "" else " $w")
        val farbe = when (dk.stufe) { SegmentQualitaet.Stufe.GUT -> ExportFarbe.GRUEN; SegmentQualitaet.Stufe.KNAPP -> ExportFarbe.AMBER; SegmentQualitaet.Stufe.NICHT -> ExportFarbe.ROT }
        val stufe = tx("dk.stufe." + dk.stufe.name)
        b.zeile(tx("dk.label"), dk.quote?.let { tx("dk.wert", ExportFormat.anteil(it, 0, de), stufe) } ?: tx("dk.fcfNegativ"), farbe)
        for (j in dk.jahre.reversed()) {
            val detail = if (j.rueckkauf > 0.0) tx("dk.detail", betrag(j.dividenden), betrag(j.rueckkauf), betrag(j.fcf)) else tx("dk.detailOhneRueckkauf", betrag(j.dividenden), betrag(j.fcf))
            b.zeile(j.ende.take(4) + "  " + detail, j.quote?.let { ExportFormat.anteil(it, 0, de) } ?: "–")
        }
        b.notiz(tx("dk.info"))
    }

    private fun geschaeft(b: Bau) {
        val d = b.d
        b.kapitel(b.t(if (d.segmente.isEmpty()) "kap.geschaeftOhne" else "kap.geschaeft"))
        // Was zuletzt passiert ist: Quartalszahlen, Ausblick gegen Erwartung, Kursreaktion, wichtigste Nachrichten (jeweils mit Quelle und Datum)
        d.aktuell?.let { a ->
            b.unter(b.t("akt.titel"))
            for ((k, v) in a.zeilen) b.zeile(k, v)
            for (s in a.absaetze) b.absatz(s, 8.4f)
            if (a.nachrichten.isNotEmpty()) {
                b.unter(b.t("akt.nachrichten"))
                nachrichtListe(b, a.nachrichten)
            }
            if (a.quellen.isNotBlank()) b.notiz(a.quellen)
        }
        // Die Tabelle steht bei jedem Wert gleich da, eine Luecke heisst "nicht verfuegbar"
        b.zeile(b.t("geschaeft.sektor"), d.sektor.ifBlank { b.t("nichtDa") }, if (d.sektor.isBlank()) ExportFarbe.GRAU else ExportFarbe.TEXT)
        b.zeile(b.t("geschaeft.branche"), d.branche.ifBlank { b.t("nichtDa") }, if (d.branche.isBlank()) ExportFarbe.GRAU else ExportFarbe.TEXT)
        b.zeile(b.t("geschaeft.land"), d.land.ifBlank { b.t("nichtDa") }, if (d.land.isBlank()) ExportFarbe.GRAU else ExportFarbe.TEXT)
        b.zeile(b.t("geschaeft.mitarbeiter"), if (d.mitarbeiter > 0) ExportFormat.zahl(d.mitarbeiter.toDouble(), 0, b.de) else b.t("nichtDa"), if (d.mitarbeiter > 0) ExportFarbe.TEXT else ExportFarbe.GRAU)
        d.multiplikatoren?.boersenwert?.let { b.zeile(b.t("geschaeft.boersenwert"), ExportFormat.kompakt(it, b.de) + " " + d.waehrung) }
        if (d.multiplikatoren?.boersenwert != null || d.mitarbeiter > 0) b.notiz(b.t("geschaeft.stand"))
        if (d.beschreibung.isNotBlank()) {
            b.y += 4f
            b.absatz(d.beschreibung)
            val abruf = datumTeil(d.stand)
            if (b.de && istEnglisch(d.beschreibung)) b.notiz(b.t("geschaeft.englisch"))
            if (d.beschreibungWikipedia) b.notiz(b.t("geschaeft.beschreibungQuelle", abruf))
        }
        // Geschaeftsmodell und Kunden aus dem Jahresbericht: die ersten Saetze von Item 1 im Wortlaut, die Kundenkonzentration als Satz
        val ft = d.firmentext
        val kundenSatz = d.umsatzBericht?.let { ExportAktuell.kundenSatz(it, b.de) }
        if ((ft != null && ft.geschaeft.isNotEmpty()) || kundenSatz != null) {
            b.unter(b.t("gm.titel"))
            if (ft != null && ft.geschaeft.isNotEmpty()) {
                b.absatz(ft.geschaeft.joinToString(" "), 8.4f)
                b.notiz(b.t("gm.quelle", ft.form, ExportFormat.iso(ft.eingang, b.de)))
            }
            kundenSatz?.let { b.absatz(it, 8.4f) }
        }
        // Zeigt der Jahresbericht die Segmente, steht der Block nicht noch einmal aus den Profildaten da
        if (d.segmente.isNotEmpty() && d.umsatzBericht?.segmente.isNullOrEmpty()) {
            b.unter(b.t("geschaeft.segmente"))
            for (s in d.segmente) {
                val z = ExportSchrift.umbrechen(ExportSchrift.bereinigen(regionName(s.name, b.de)), 8.4f, false, 215f)
                val h = max(1, z.size) * 11f + 5f
                b.block(h) { l, y ->
                    z.forEachIndexed { i, t -> l.text(RAND, y + i * 11f, t, 8.4f) }
                    val bx = RAND + 230f
                    val bb = INNEN - 230f - 48f
                    l.rechteck(bx, y + 1.5f, bb, 6f, ExportFarbe.GRAU_HELL, radius = 3f)
                    l.rechteck(bx, y + 1.5f, max(2f, (s.anteil * bb).toFloat()), 6f, ExportFarbe.BLAU, radius = 3f)
                    l.text(BREITE - RAND, y, ExportFormat.anteil(s.anteil, 0, b.de), 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
        }
        // Ausblick des Managements im Wortlaut der Firma (kurz, mit Datum der Meldung)
        d.ausblick?.takeIf { it.saetze.isNotEmpty() }?.let { a ->
            b.unter(b.t("ub.ausblick", ExportFormat.iso(a.datum, b.de)))
            for (s in a.saetze) b.absatz(s.replace("::", ":"), 8.2f)
            b.notiz(b.t("ub.ausblickHinweis"))
        }
        // Umsatz nach Segment, Region und Grosskunde aus dem Jahresbericht (Anteile an der Summe der Gruppe, Grosskunden am Umsatz)
        d.umsatzBericht?.let { u ->
            fun name(p: app.tryfolio.market.SecBericht.Posten): String = when (p.k) {
                1 -> b.t("ub.kunde", p.nr)
                2 -> b.t("ub.gruppe", p.nr)
                4 -> b.t("ub.sitz")
                5 -> b.t("ub.nichtUsa")
                else -> regionName(p.n, b.de)
            }
            fun gruppe(titelKey: String, posten: List<app.tryfolio.market.SecBericht.Posten>, status: Int, region: Boolean = false) {
                if (status != 0 && posten.isEmpty()) return
                if (posten.isEmpty()) return
                b.unter(b.t(titelKey, u.jahr.toString()))
                for (s in posten.take(8)) {
                    val z = ExportSchrift.umbrechen(ExportSchrift.bereinigen(if (region && s.k == 0) regionName(s.n, b.de) else name(s)), 8.4f, false, 215f)
                    val h = max(1, z.size) * 11f + 5f
                    b.block(h) { l, y ->
                        z.forEachIndexed { i, t -> l.text(RAND, y + i * 11f, t, 8.4f) }
                        val bx = RAND + 230f
                        val bb = INNEN - 230f - 48f
                        l.rechteck(bx, y + 1.5f, bb, 6f, ExportFarbe.GRAU_HELL, radius = 3f)
                        l.rechteck(bx, y + 1.5f, max(2f, (s.w * bb).toFloat()), 6f, ExportFarbe.BLAU, radius = 3f)
                        l.text(BREITE - RAND, y, ExportFormat.anteil(s.w, if (s.w < 0.1) 1 else 0, b.de), 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                    }
                }
            }
            gruppe(if (segmenteSindRegionen(u.segmente.map { it.n })) "ub.segmenteRegion" else "ub.segmente", u.segmente, u.segmenteStatus)
            // [0.83] Gewinn, Marge und Anteil je Segment, dazu die Differenz zum Konzerngewinn
            if (u.segmente.isNotEmpty()) SegmentQualitaet.segmente(u)?.let { g -> segmentGewinnZeilen(b, u, g) }
            // Was die Bereiche umfassen: der beschreibende Satz aus Item 1, im Wortlaut
            if (u.segmente.isNotEmpty() && ft != null && ft.segmente.isNotEmpty()) {
                b.unter(b.t("gm.segmente"))
                b.absatzListe(ft.segmente.map { (_, satz) -> "• " + satz }, 8.2f)
            }
            gruppe("ub.regionen", u.regionen, u.regionenStatus, true)
            // Die Grosskunden stehen als Satz im Geschaeftsmodell; die Balken nur ohne diesen Satz
            if (kundenSatz == null) gruppe("ub.kunden", u.kunden, if (u.kunden.isEmpty()) 2 else 0)
            if (u.segmente.isNotEmpty() || u.regionen.isNotEmpty() || u.kunden.isNotEmpty()) b.notiz(b.t(if (u.kunden.isNotEmpty()) "ub.quelle" else "ub.quelleOhneKunden"))
        }
        // Risiken der Firma: Ueberschriftsaetze der Risikofaktoren im Wortlaut, dazu die wichtigsten Wettbewerber
        if (ft != null && (ft.risiken.isNotEmpty() || ft.wettbewerber.isNotEmpty() || ft.wettbewerbSatz.isNotEmpty())) {
            b.unter(b.t("ri.titel"))
            b.absatzListe(ft.risiken.map { "• " + it }, 8.2f)
            if (ft.risiken.isNotEmpty()) b.notiz(b.t("ri.quelle", ft.form, ExportFormat.iso(ft.eingang, b.de), ft.risiken.size.toString()))
            if (ft.wettbewerber.isNotEmpty()) {
                b.absatz(b.t("ri.wettbewerber", ft.wettbewerber.joinToString(", ")), 8.4f)
                b.notiz(b.t("ri.wettbewerbQuelle"))
            } else if (ft.wettbewerbSatz.isNotEmpty()) {
                b.absatz(b.t("ri.wettbewerbSatz", ft.wettbewerbSatz), 8.2f)
                b.notiz(b.t("ri.wettbewerbQuelle"))
            }
        }
        // [0.82] Umsatzanteil unter boersennotierten Firmen der Branche: Balken je Firma (die Firma selbst blau), klar als Naeherung beschriftet
        d.umsatzAnteil?.let { u ->
            b.unter(b.t("ua.titel"))
            fun zeile(namen: String, anteil: Double, selbst: Boolean) {
                val z = ExportSchrift.umbrechen(ExportSchrift.bereinigen(namen), 8.4f, selbst, 215f)
                val h = max(1, z.size) * 11f + 5f
                b.block(h) { l, y ->
                    z.forEachIndexed { i, t -> l.text(RAND, y + i * 11f, t, 8.4f, ExportFarbe.TEXT, selbst) }
                    val bx = RAND + 230f
                    val bb = INNEN - 230f - 48f
                    l.rechteck(bx, y + 1.5f, bb, 6f, ExportFarbe.GRAU_HELL, radius = 3f)
                    l.rechteck(bx, y + 1.5f, max(2f, (anteil * bb).toFloat()), 6f, if (selbst) ExportFarbe.BLAU else ExportFarbe.GRAU, radius = 3f)
                    l.text(BREITE - RAND, y, ExportFormat.anteil(anteil, if (anteil < 0.1) 1 else 0, b.de), 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
            for (z in u.zeilen) zeile(if (z.selbst) z.name + " (" + b.t("ua.selbst") + ")" else z.name, z.anteil, z.selbst)
            if (u.uebrige > 0) zeile(b.t(if (u.uebrige == 1) "ua.uebrige1" else "ua.uebrige", u.uebrige.toString()), u.uebrigeAnteil, false)
            fun monat(m: String): String = if (b.de && m.length >= 7) m.drop(5) + "." + m.take(4) else m
            b.notiz(b.t(if (monat(u.von) == monat(u.bis)) "ua.hinweisGleich" else "ua.hinweis", u.firmen.toString(), u.waehrung, monat(u.von), monat(u.bis), datumTeil(d.stand)))
        }
    }

    // ---- Bilanz und Qualitaet

    private fun gruppenBalken(
        l: Leinwand, x: Float, y: Float, b: Float, h: Float, namen: List<String>, reihen: List<Pair<String, List<Double?>>>, farben: List<Int>, de: Boolean,
        format: (Double) -> String = { ExportFormat.kompakt(it, de) }, negativText: String = "",
    ): Float {
        val alle = reihen.flatMap { it.second }.filterNotNull()
        if (alle.isEmpty() || namen.isEmpty()) return 0f
        val hi = max(alle.max(), 0.0)
        val lo = min(alle.min(), 0.0)
        val span = (hi - lo).coerceAtLeast(1e-9)
        // Platz ueber den Balken fuer die Wertbeschriftung, getrennt von der Legende
        val oben = y + 22f
        val nullY = oben + (hi / span * h).toFloat()
        // Reihennamen am Element: farbig links oben
        var lx = x
        reihen.forEachIndexed { i, (name, _) ->
            l.rechteck(lx, y + 1.5f, 6f, 6f, farben[i])
            lx += 9f + l.text(lx + 9f, y, name, 7f, ExportFarbe.GRAU) + 10f
        }
        if (negativText.isNotBlank() && alle.any { it < 0 }) {
            l.rechteck(lx, y + 1.5f, 6f, 6f, ExportFarbe.ROT)
            l.text(lx + 9f, y, negativText, 7f, ExportFarbe.GRAU)
        }
        val gb = b / namen.size
        val sb = gb * 0.72f / reihen.size
        namen.forEachIndexed { gi, n ->
            reihen.forEachIndexed { ri, (_, werte) ->
                val v = werte.getOrNull(gi) ?: return@forEachIndexed
                val bh = (abs(v) / span * h).toFloat()
                val bx = x + gi * gb + gb * 0.14f + ri * sb
                val by = if (v >= 0) nullY - bh else nullY
                l.rechteck(bx, by, sb * 0.92f, max(bh, 0.8f), if (v >= 0) farben[ri] else ExportFarbe.ROT)
                val label = format(v)
                // Beschriftung nur, wenn sie ueber die Saeule passt, sonst stoessen Nachbarn aneinander; die Werte stehen in der Tabelle darueber
                if (ExportSchrift.breite(label, 5.8f, false) > sb * 0.92f) return@forEachIndexed
                if (v >= 0) l.text(bx + sb * 0.46f, by - 8f, label, 5.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
                else l.text(bx + sb * 0.46f, by + bh + 1.5f, label, 5.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
            }
            l.text(x + gi * gb + gb / 2f, oben + h + 12f, n, 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
        }
        l.linie(x, nullY, x + b, nullY, ExportFarbe.GRAU, 0.6f)
        return h + 44f
    }

    private fun jahr(ende: String): String = ende.take(4)

    // Einheit fuer alle Betraege einer Tabelle: Teiler und Name (Mrd., Mio., Tsd.), so stehen nie zwei Einheiten nebeneinander
    private fun einheit(maxBetrag: Double, de: Boolean): Pair<Double, String> = when {
        maxBetrag >= 1e12 -> 1e9 to (if (de) "Mrd." else "B")
        maxBetrag >= 1e9 -> 1e9 to (if (de) "Mrd." else "B")
        maxBetrag >= 1e6 -> 1e6 to (if (de) "Mio." else "M")
        maxBetrag >= 1e3 -> 1e3 to (if (de) "Tsd." else "K")
        else -> 1.0 to ""
    }

    private fun bilanz(b: Bau) {
        val d = b.d
        val de = b.de
        b.kapitel(b.t("kap.bilanz"))
        val finanz = Qualitaet.ausgenommen(d.sektor, d.branche)
        // Jahre ganz ohne Werte (z. B. ein leeres erstes Jahr) entfallen
        val jahre = d.jahre.filter { it.umsatz != null || it.nettogewinn != null || it.bilanzsumme != null || it.freierCashflow != null }.takeLast(5)
        if (jahre.isNotEmpty()) {
            val maxB = jahre.flatMap { listOf(it.umsatz, it.nettogewinn, it.cashflow, it.freierCashflow, it.bilanzsumme, it.verbindlichkeiten ?: it.gesamtschulden) }.filterNotNull().maxOfOrNull { abs(it) } ?: 0.0
            val (teiler, einheitName) = einheit(maxB, de)
            val nk = if (teiler >= 1e6) 2 else if (teiler >= 1e3) 1 else 0
            fun geld(v: Double) = ExportFormat.zahl(v / teiler, nk, de)
            val waehrung = d.jahreWaehrung.ifBlank { d.waehrung }
            b.notiz(b.t("bilanz.hinweis", (einheitName + " " + waehrung).trim()))
            // Die Jahrestabelle gilt fuer Geschaeftsjahre, die Kennzahlen im Kapitel Bewertung fuer die letzten 12 Monate
            jahre.lastOrNull()?.let { b.notiz(b.t("bilanz.zeitraum", ExportFormat.iso(jahrEndeAnzeige(d.letztesJahrEnde, it.ende), de))) }
            val namen = jahre.map { jahr(it.ende) }
            val spalte = (INNEN - 150f) / jahre.size
            // Kopfzeile
            // [0.82] Die Kopfzeile steht auf jeder Seite, auf die die Tabelle laeuft (meist neun bis dreizehn Zeilen)
            b.kopf(14f, 13.5f * 11f) { l, y -> namen.forEachIndexed { i, n -> l.text(RAND + 150f + (i + 1) * spalte, y, n, 8f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS) } }
            fun tabelle(key: String, wert: (Qualitaet.Jahr) -> Double?, prozent: Boolean = false) {
                val werte = jahre.map(wert)
                if (werte.all { it == null }) return
                b.block(13.5f) { l, y ->
                    l.text(RAND, y, b.t(key), 8.4f, ExportFarbe.GRAU)
                    werte.forEachIndexed { i, v ->
                        val s = if (v == null) "–" else if (prozent) ExportFormat.anteil(v, 0, de) else geld(v)
                        l.text(RAND + 150f + (i + 1) * spalte, y, s, 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                    }
                    l.linie(RAND, y + 11f, BREITE - RAND, y + 11f, ExportFarbe.LINIE, 0.5f)
                }
            }
            tabelle("bilanz.umsatz", { it.umsatz })
            tabelle("bilanz.gewinn", { it.nettogewinn })
            // Banken und Versicherer: Cashflow, Investitionen und Zinsaufwand sind dort keine Masse fuer Qualitaet oder Verschuldung
            if (finanz) b.zeile(b.t("bilanz.cashflowGruppe"), b.t("finanz.wenig"), ExportFarbe.GRAU)
            if (!finanz) tabelle("bilanz.cashflow", { it.cashflow })
            if (!finanz) tabelle("bilanz.fcf", { it.freierCashflow })
            // Wohin das Geld geht: Investitionen, Forschung, Aktienrueckkaeufe (Betraege positiv)
            if (!finanz) tabelle("bilanz.capex", { it.capex?.let { c -> kotlin.math.abs(c) } })
            tabelle("bilanz.forschung", { it.forschung })
            tabelle("bilanz.rueckkauf", { it.rueckkauf })
            tabelle("bilanz.summe", { it.bilanzsumme })
            tabelle("bilanz.schulden", { it.verbindlichkeiten ?: it.gesamtschulden })
            // Schuldenstruktur: was binnen eines Jahres faellig ist, was langfristig, was die Schulden kosten
            tabelle("bilanz.kurzSchulden", { it.kurzfristFinanzschulden })
            tabelle("bilanz.langSchulden", { it.langfristSchulden })
            if (!finanz) tabelle("bilanz.zinsen", { it.zinsaufwand?.let { z -> kotlin.math.abs(z) } })
            tabelle("bilanz.quote", { j -> val ta = j.bilanzsumme; val tl = j.verbindlichkeiten ?: j.gesamtschulden; if (ta != null && ta > 0 && tl != null) 1.0 - tl / ta else null }, true)
            // [0.84] Prozent vom Umsatz (Common-Size) und Veraenderung zum Vorjahr (YoY), Werte schon in Prozent
            val alleJahre = d.jahre.filter { it.umsatz != null || it.nettogewinn != null || it.bilanzsumme != null || it.freierCashflow != null }
            fun vorjahr(j: Qualitaet.Jahr): Qualitaet.Jahr? = alleJahre.indexOf(j).let { i -> if (i > 0) alleJahre[i - 1] else null }
            fun tabelleProzent(key: String, mitVorzeichen: Boolean, wert: (Qualitaet.Jahr) -> Double?) {
                val werte = jahre.map(wert)
                if (werte.all { it == null }) return
                b.block(13.5f) { l, y ->
                    l.text(RAND, y, b.t(key), 8.4f, ExportFarbe.GRAU)
                    werte.forEachIndexed { i, v ->
                        val s = if (v == null) "–" else ExportFormat.prozent(v, 1, de, mitVorzeichen)
                        l.text(RAND + 150f + (i + 1) * spalte, y, s, 8.4f, if (v == null || !mitVorzeichen) ExportFarbe.TEXT else farbeVorzeichen(v), false, SeitenAusrichtung.RECHTS)
                    }
                    l.linie(RAND, y + 11f, BREITE - RAND, y + 11f, ExportFarbe.LINIE, 0.5f)
                }
            }
            tabelleProzent("bilanz.gewinnAnteil", false) { j -> FinanzAnalyse084.commonSizeProzent(j.nettogewinn, j.umsatz) }
            if (!finanz) tabelleProzent("bilanz.fcfAnteil", false) { j -> FinanzAnalyse084.commonSizeProzent(j.freierCashflow, j.umsatz) }
            tabelleProzent("bilanz.umsatzYoy", true) { j -> FinanzAnalyse084.yoyProzent(j.umsatz, vorjahr(j)?.umsatz) }
            tabelleProzent("bilanz.gewinnYoy", true) { j -> FinanzAnalyse084.yoyProzent(j.nettogewinn, vorjahr(j)?.nettogewinn) }
            b.ende()
            if (!finanz) jahre.lastOrNull { j -> (j.zinsaufwand ?: 0.0) != 0.0 && (j.gesamtschulden ?: 0.0) > 0.0 }?.let { j ->
                val satz = kotlin.math.abs(j.zinsaufwand ?: 0.0) / (j.gesamtschulden ?: 1.0) * 100.0
                if (zinssatzPlausibel(satz)) {
                    // Meldet der Anbieter fuer das juengste Jahr keinen Zinsaufwand (Apple ab 2024), gilt der Satz fuer das Jahr, in dem er ihn meldet, und das steht dabei
                    jahre.lastOrNull()?.takeIf { it.ende != j.ende }?.let { neu -> b.notiz(b.t("bilanz.zinsAelter", jahr(neu.ende), jahr(j.ende))) }
                    b.notiz(b.t("bilanz.zinssatz", ExportFormat.zahl(satz, 1, de), jahr(j.ende)))
                    // Welche Schulden im Zins stehen: die Gesamtschulden laut Anbieter, mit Aufteilung, soweit sie aufgeht
                    val gesamt = j.gesamtschulden ?: 0.0
                    fun mitEinheit(v: Double) = geld(v) + " " + (einheitName + " " + waehrung).trim()
                    val kz = j.kurzfristFinanzschulden
                    val lg = j.langfristSchulden
                    if (kz != null && lg != null && kz + lg < gesamt * 0.98) b.notiz(b.t("bilanz.zinsPosten", mitEinheit(gesamt), mitEinheit(kz), mitEinheit(lg), mitEinheit(gesamt - kz - lg), jahr(j.ende)))
                    else b.notiz(b.t("bilanz.zinsPostenKurz", mitEinheit(gesamt), jahr(j.ende)))
                }
            }
            b.y += 6f
            if (jahre.any { it.umsatz != null || it.nettogewinn != null }) {
                // [0.84] Liegen Gewinn und Cashflow unter der Haelfte des Umsatzes, stehen sie in einem zweiten Diagramm mit eigener Skala
                val umsatzMax = jahre.mapNotNull { it.umsatz }.maxOfOrNull { abs(it) } ?: 0.0
                val andereMax = (jahre.mapNotNull { it.nettogewinn } + (if (finanz) emptyList() else jahre.mapNotNull { it.freierCashflow })).maxOfOrNull { abs(it) } ?: 0.0
                val getrennt = umsatzMax > 0.0 && andereMax > 0.0 && andereMax < 0.5 * umsatzMax
                val reihenAndere = listOf(b.t("bilanz.gewinn") to jahre.map { it.nettogewinn }) +
                    (if (finanz) emptyList() else listOf(b.t("bilanz.fcf") to jahre.map { it.freierCashflow }))
                if (getrennt) {
                    b.block(130f) { l, y ->
                        gruppenBalken(l, RAND, y, INNEN, 78f, namen, listOf(b.t("bilanz.umsatz") to jahre.map { it.umsatz }), listOf(ExportFarbe.BLAU), de, { geld(it) }, b.t("bilanz.negativ"))
                    }
                    b.block(130f) { l, y ->
                        gruppenBalken(l, RAND, y, INNEN, 78f, namen, reihenAndere, listOf(ExportFarbe.GRUEN, ExportFarbe.AMBER), de, { geld(it) }, b.t("bilanz.negativ"))
                    }
                } else b.block(130f) { l, y ->
                    gruppenBalken(
                        l, RAND, y, INNEN, 78f, namen,
                        listOf(b.t("bilanz.umsatz") to jahre.map { it.umsatz }) + reihenAndere,
                        listOf(ExportFarbe.BLAU, ExportFarbe.GRUEN, ExportFarbe.AMBER), de, { geld(it) }, b.t("bilanz.negativ"),
                    )
                }
            }
        }
        d.kapital?.let { kapitalBericht(b, it, finanz) }
        if (finanz && d.jahre.isNotEmpty()) b.zeile(b.t("bilanz.pioAltmanGruppe"), b.t("finanz.wenig"), ExportFarbe.GRAU)
        d.fdic?.let { fdicBericht(b, it) }
        d.piotroski?.let { p ->
            // Die neun Pruefungen stehen zusammen auf einer Seite
            b.platz(52f + 13f * p.pruefungen.size)
            b.unter(b.t("bilanz.piotroski", p.score.toString(), p.pruefungen.size.toString(), jahr(p.jahr)))
            b.notiz(b.t("pt.erklaerung"))
            for (pr in p.pruefungen) {
                b.block(13f) { l, y ->
                    l.rechteck(RAND, y + 0.5f, 9f, 9f, pruefFarbe(pr.erfuellt), radius = 2f)
                    l.text(RAND + 15f, y, b.t("pt." + pr.punkt.name), 8.4f)
                    l.text(BREITE - RAND, y, b.t(if (pr.erfuellt == true) "pt.ja" else if (pr.erfuellt == false) "pt.nein" else "pt.offen"), 8.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                }
            }
            b.y += 4f
        }
        d.altman?.let { a ->
            b.unter(b.t("bilanz.altman"))
            b.zeile(b.t("bilanz.altmanWert"), ExportFormat.zahl(a.z, 2, de) + ", " + zoneText(a.zone, de), zoneFarbe(a.zone))
            b.notiz(b.t("bilanz.altmanHinweis"))
            d.piotroski?.let { p ->
                if ((p.score >= 7 && a.zone == Qualitaet.Zone.GEFAEHRDET) || (p.score <= 3 && a.zone == Qualitaet.Zone.SICHER)) b.notiz(b.t("bilanz.pioAltman"))
            }
        }
        val dupont = FinanzAnalyse084.dupont(d.jahre)
        if (dupont.isNotEmpty()) dupontZeilen(b, dupont)
        if (!finanz) SegmentQualitaet.ertragsqualitaet(d.jahre)?.let { ertragsqualitaetZeilen(b, it) }
    }

    // [0.85 F-1] Kompakte DuPont-ROE-Zerlegung (Nettomarge x Kapitalumschlag x Finanzhebel = ROE), lokal aus d.jahre gerechnet
    private fun dupontZeilen(b: Bau, jahre: List<FinanzAnalyse084.DupontJahr>) {
        val de = b.de
        fun fx(key: String) = app.tryfolio.i18n.Finanz084Texte.text(de, key)
        b.unter(fx("dupont.titel"))
        val rRoe = BREITE - RAND
        val rHebel = rRoe - 90f
        val rUmschlag = rHebel - 90f
        val rMarge = rUmschlag - 90f
        b.kopf(13f, jahre.size * 13.5f, 13.5f) { l, y ->
            l.text(RAND, y, b.t("dupont.jahrSpalte"), 7.6f, ExportFarbe.GRAU, true)
            l.text(rMarge, y, fx("dupont.kopf.marge"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            l.text(rUmschlag, y, fx("dupont.kopf.umschlag"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            l.text(rHebel, y, fx("dupont.kopf.hebel"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            l.text(rRoe, y, fx("dupont.kopf.roe"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
        }
        for (j in jahre.reversed()) {
            val roeFarbe = when {
                j.roePct >= 15.0 -> ExportFarbe.GRUEN
                j.roePct < 0.0 -> ExportFarbe.ROT
                else -> ExportFarbe.TEXT
            }
            b.block(13.5f) { l, y ->
                l.text(RAND, y, j.jahr, 8.4f, ExportFarbe.GRAU)
                l.text(rMarge, y, ExportFormat.prozent(j.nettomargePct, 1, de), 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                l.text(rUmschlag, y, ExportFormat.zahl(j.kapitalumschlag, 2, de) + "×", 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                l.text(rHebel, y, ExportFormat.zahl(j.finanzhebel, 2, de) + "×", 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                l.text(rRoe, y, ExportFormat.prozent(j.roePct, 1, de), 8.4f, roeFarbe, true, SeitenAusrichtung.RECHTS)
                l.linie(RAND, y + 11f, BREITE - RAND, y + 11f, ExportFarbe.LINIE, 0.5f)
            }
        }
        b.ende()
        b.notiz(b.t("dupont.hinweis"))
    }

    // [0.85 F-1] Kompakte US-Bankqualitaet der FDIC im Banken-Abschnitt (wo Piotroski/Altman/Cashflow entfallen)
    private fun fdicBericht(b: Bau, k: app.tryfolio.market.FdicApi.Kennzahlen) {
        val de = b.de
        fun tx(key: String, vararg w: String) = app.tryfolio.i18n.BankFx084Texte.text(de, key, *w)
        b.unter(tx("fdic.titel"))
        val ortStaat = listOf(k.name, k.staat).filter { it.isNotBlank() }.joinToString(", ")
        val kopf = listOf(ortStaat, k.berichtQuartal).filter { it.isNotBlank() }.joinToString(", ")
        if (kopf.isNotBlank()) b.notiz(kopf)
        k.nimPct?.let { v ->
            val farbe = when { v >= 3.0 -> ExportFarbe.GRUEN; v < 1.5 -> ExportFarbe.ROT; else -> ExportFarbe.TEXT }
            b.zeile(tx("fdic.nim"), ExportFormat.prozent(v, 2, de), farbe)
        }
        k.nplPct?.let { v ->
            val farbe = when { v < 1.0 -> ExportFarbe.GRUEN; v >= 2.0 -> ExportFarbe.ROT; else -> ExportFarbe.TEXT }
            b.zeile(tx("fdic.npl"), ExportFormat.prozent(v, 2, de), farbe)
        }
        k.nettoAbschreibungenTsd?.let { tsd ->
            val betrag = ExportFormat.kompakt(tsd * 1_000.0, de) + " USD"
            val zusatz = k.abschreibungsQuotePct?.let { " (" + tx("fdic.abschreibungQuote", ExportFormat.prozent(it, 2, de)) + ")" }.orEmpty()
            b.zeile(tx("fdic.abschreibung"), betrag + zusatz)
        }
        k.tier1LeveragePct?.let { v ->
            val farbe = when { v >= 8.0 -> ExportFarbe.GRUEN; v < 5.0 -> ExportFarbe.ROT; else -> ExportFarbe.TEXT }
            b.zeile(tx("fdic.tier1"), ExportFormat.prozent(v, 2, de), farbe)
        }
        k.bilanzsummeTsd?.let { tsd ->
            b.zeile(tx("fdic.bilanzsumme"), ExportFormat.kompakt(tsd * 1_000.0, de) + " USD")
        }
        k.roaPct?.let { v ->
            val farbe = when { v >= 1.0 -> ExportFarbe.GRUEN; v < 0.5 -> ExportFarbe.ROT; else -> ExportFarbe.TEXT }
            b.zeile(tx("fdic.roa"), ExportFormat.prozent(v, 2, de), farbe)
        }
        b.notiz(tx("fdic.info"))
    }

    // [0.83] Kapitalverwendung und Schuldenfaelligkeiten als Zeilen im Kapitel Bilanz (SEC, US-Dollar). Der Free Cashflow der Jahrestabelle
    // gilt als Vergleich: weicht der der SEC um mehr als fuenf Prozent ab, entfallen die Zeilen mit Free Cashflow.
    private fun kapitalBericht(b: Bau, roh: Kapitalverwendung.Ergebnis, finanz: Boolean) {
        val de = b.de
        val w = b.d.jahreWaehrung.ifBlank { b.d.waehrung }
        if (w.isNotBlank() && w != "USD") return
        val k = Kapitalverwendung.anzeige(roh, finanz) { ende ->
            b.d.jahre.firstOrNull { Kapitalverwendung.gleichesJahr(it.ende, ende) }?.let { Runde18.freierCashflow(it.freierCashflow, it.cashflow, it.capex) }
        } ?: return
        fun tx(key: String, vararg a: String) = app.tryfolio.i18n.Kapital083Texte.text(de, key, *a)
        fun geld(v: Double) = ExportFormat.kompakt(v, de) + " USD"
        fun pct(v: Double) = ExportFormat.prozent(v, if (abs(v) >= 10.0) 0 else 1, de, true)
        if (k.jahre.isNotEmpty()) {
            b.unter(tx("p.titel"))
            k.satz?.let { s -> app.tryfolio.i18n.Kapital083Texte.satz(de, s, ::pct, ::geld)?.let { b.absatz(it, 8.6f) } }
            val jahre = k.jahre
            val spalte = (INNEN - 150f) / jahre.size
            val namen = jahre.map { jahr(it.ende) }
            b.kopf(14f, 13.5f * 5f) { l, y -> namen.forEachIndexed { i, n -> l.text(RAND + 150f + (i + 1) * spalte, y, n, 8f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS) } }
            fun zeile(key: String, wert: (Kapitalverwendung.Jahr) -> String?) {
                val werte = jahre.map(wert)
                if (werte.all { it == null }) return
                b.block(13.5f) { l, y ->
                    l.text(RAND, y, tx(key), 8.4f, ExportFarbe.GRAU)
                    werte.forEachIndexed { i, v -> l.text(RAND + 150f + (i + 1) * spalte, y, v ?: "–", 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS) }
                    l.linie(RAND, y + 11f, BREITE - RAND, y + 11f, ExportFarbe.LINIE, 0.5f)
                }
            }
            zeile("p.aktien") { j -> j.aktien?.let { ExportFormat.zahl(it / 1e9, 2, de) } }
            zeile("p.aktienPct") { j -> j.aktienPct?.let { ExportFormat.prozent(it, 1, de, true) } }
            zeile("p.verg") { j -> j.verguetungAnteil?.let { ExportFormat.prozent(it, 1, de) } }
            zeile("p.fcf") { j -> j.fcfNachVerguetung?.let { geld(it) } }
            b.ende()
            b.notiz(tx("p.quelle", ExportFormat.iso(jahre.last().ende, de)))
        }
        k.faelligkeit?.let { f ->
            b.unter(tx("p.faellig"))
            val basis = f.ende.take(4).toIntOrNull()
            f.jahre.forEachIndexed { i, v -> b.zeile((basis?.let { (it + 1 + i).toString() } ?: "+${i + 1}"), geld(v)) }
            b.zeile(tx("p.faellig.summe"), geld(f.summe))
            f.danach?.let { b.zeile(tx("p.faellig.danach"), geld(it)) }
            f.kasse?.let { b.zeile(tx("p.faellig.kasse"), geld(it)) }
            f.fcf?.let { b.zeile(tx("p.faellig.fcf"), geld(it)) }
            // Die beiden Zahlen der Deckung stehen davor, damit sie sich nachrechnen laesst (Mittel durch Faelligkeiten in zwei Jahren)
            f.mittel?.takeIf { f.faellig2 > 0.0 }?.let { m ->
                b.zeile(tx("p.faellig.mittel"), geld(m))
                b.zeile(tx("p.faellig.zwei"), geld(f.faellig2))
            }
            if (f.faellig2 <= 0.0) { if (f.mittel != null) b.zeile(tx("p.faellig.deckung"), tx("f.deckung.keine")) }
            else f.deckung?.let { b.zeile(tx("p.faellig.deckung"), ExportFormat.zahl(it, 1, de) + "×") }
            b.notiz(tx("p.faellig.quelle", ExportFormat.iso(f.ende, de)))
        }
    }

    // ---- Bewertung

    private fun bewertung(b: Bau) {
        bewertungZahlen(b)
        historie(b)
    }

    private fun bewertungZahlen(b: Bau) {
        val d = b.d
        val de = b.de
        val m = d.multiplikatoren ?: ExportDaten.Multiplikatoren()
        b.kapitel(b.t("kap.bewertung"))
        fun mal(v: Double?) = v?.takeIf { it.isFinite() }?.let { ExportFormat.zahl(it, 1, de) + "×" }
        if (m.kgv != null || m.kuv != null || m.evEbitda != null) b.notiz(b.t("bew.zeitraum", d.jahre.lastOrNull()?.ende?.let { ExportFormat.iso(jahrEndeAnzeige(d.letztesJahrEnde, it), de) } ?: b.t("nichtDa")))
        mal(m.kgv)?.let { b.zeile(b.t("bew.kgv"), it) }
        mal(m.kgvErwartet)?.let { b.zeile(b.t(if (m.kgvErwartetGeschaetzt) "bew.kgvErwGeschaetzt" else "bew.kgvErw"), it) }
        m.kgvErwartetAus?.let { b.notiz(b.t("bew.erwartetAus", ExportFormat.zahl(it, 1, de))) }
        mal(m.kbv)?.let { b.zeile(b.t("bew.kbv"), it) }
        mal(m.kuv)?.let { b.zeile(b.t("bew.kuv"), it) }
        mal(m.evEbitda)?.let { b.zeile(b.t("bew.evEbitda"), it) }
        m.gewinnJeAktie?.let { b.zeile(b.t("bew.eps"), ExportFormat.zahl(it, 2, de) + " " + d.jahreWaehrung.ifBlank { d.waehrung }) }
        val letzterGewinn = d.jahre.lastOrNull { it.nettogewinn != null }
        if ((m.gewinnJeAktie ?: 0.0) < 0.0 && (letzterGewinn?.nettogewinn ?: 0.0) > 0.0) {
            b.notiz(b.t("bew.epsKonflikt", ExportFormat.kompakt(letzterGewinn?.nettogewinn ?: 0.0, de) + " " + d.jahreWaehrung.ifBlank { d.waehrung }, jahr(letzterGewinn?.ende.orEmpty())))
        }
        if (m.kgv == null && (m.gewinnJeAktie ?: 0.0) < 0.0) b.notiz(b.t("bew.keinKgv"))
        m.unternehmenswert?.let {
            b.zeile(b.t("bew.ev"), ExportFormat.kompakt(it, de) + " " + d.waehrung)
            if (d.jahreWaehrung.isNotBlank() && d.jahreWaehrung != d.waehrung) b.notiz(b.t("bew.evStand"))
            // [RM-32] Einlagen und Kredite gehoeren bei Banken und Versicherern zum Geschaeft: der Unternehmenswert sagt dort wenig
            if (Qualitaet.ausgenommen(d.sektor, d.branche)) b.notiz(b.t("bew.evBank"))
        }
        // Der US-Branchendurchschnitt sagt bei Banken und Versicherern nichts: statt der Zahl der Hinweis
        m.brancheKgv?.let {
            val label = b.t(if (m.brancheDamodaran) "modelle.brancheDamodaran" else "bew.brancheQuelle")
            if (Qualitaet.ausgenommen(d.sektor, d.branche)) b.zeile(label, b.t("finanz.wenig"), ExportFarbe.GRAU) else b.zeile(label, ExportFormat.zahl(it, 1, de) + "×")
        }
        if (d.multiplikatoren != null) {
            val fehlen = fehlendeKennzahlen(m, de)
            if (fehlen.isNotEmpty()) b.notiz(b.t("bew.nichtDa", fehlen.joinToString(", ")))
        }
        eingepreist(d)?.let { (e, ziel) ->
            b.unter(b.t("bew.dcfTitel"))
            b.zeile(b.t("bew.dcf"), ExportFormat.prozent(e.wachstum, 1, de) + b.t("bew.paSuffix"))
            bisherWert(d)?.let { g ->
                // Ein Ausreisser nach oben (ueber 30 % pro Jahr) kommt oft von einem schwachen Basisjahr: ohne Farbe, mit Hinweis
                b.zeile(bisherJahre(d)?.let { (von, bis) -> b.t("bew.bisherZeit", von, bis) } ?: b.t("bew.bisher"), ExportFormat.prozent(g, 1, de, true) + b.t("bew.paSuffix"), if (g > 30.0) ExportFarbe.TEXT else farbeVorzeichen(g))
                if (g > 30.0) b.notiz(b.t("bew.bisherAusreisser"))
                bisherJahre(d)?.let { (von, bis) -> b.notiz(b.t("bew.bisherHinweis", von, bis)) }
            }
            b.notiz(b.t("bew.dcfAnnahmen", ExportFormat.zahl(ziel, 0, de)))
        }
        // Die Kurzfassung auf Seite 1 zeigt den Kasten Analysten mit allen Zahlen schon: keine Wiederholung
        d.analysten?.takeIf { b.t("card.analysten") !in b.kurzGezeigt }?.let { a ->
            b.unter(b.t("card.analysten"))
            if (a.anzahl > 0) b.zeile(b.t("an.anzahl"), a.anzahl.toString())
            a.note?.takeIf { it in 1.0..5.0 }?.let { b.zeile(b.t("an.note"), b.t("an.noteWert", ExportFormat.zahl(it, 1, de)) + ", " + b.t("an.wort." + noteStufe(it))) }
            val zw = a.waehrung.ifBlank { d.waehrung }
            a.zielMittel?.takeIf { it > 0 }?.let { z ->
                val eur = if (a.waehrung.isBlank()) eurWert(d, z, de) else null
                b.zeile(b.t("an.ziel"), ExportFormat.preis(z, de) + " " + zw + (eur?.let { " ($it)" } ?: ""))
                if (eur != null && d.aenderung == null) b.notiz(fxText(d, de))
                d.kurs?.takeIf { it > 0 && a.waehrung.isBlank() }?.let { k -> b.zeile(b.t("an.abstand"), ExportFormat.anteil(z / k - 1.0, 1, de, true), farbeVorzeichen(z / k - 1.0)) }
                if (zieleVeraltet(d)) b.notiz(b.t("an.veraltet"))
            }
            val tief = a.zielTief; val hoch = a.zielHoch
            if (tief != null && hoch != null && hoch > tief) b.zeile(b.t("an.spanne"), ExportFormat.preis(tief, de) + (if (de) " bis " else " to ") + ExportFormat.preis(hoch, de) + " " + zw)
            if (a.anzahl in 1..4) b.notiz(einzahl(b.de, "an.wenige", a.anzahl))
        }
        revisionenZeilen(b)
    }

    // [0.83] Schaetzungsrevisionen als Zeilen unter den Analysten (steht auch, wenn die Kurzfassung den Kasten Analysten zeigt)
    private fun revisionenZeilen(b: Bau) {
        val zeilen = b.d.revisionen
        if (zeilen.isEmpty()) return
        val de = b.de
        fun tx(k: String, vararg w: String) = Erwartung083Texte.text(de, k, *w)
        b.unter(tx("rev.titel"))
        for (z in zeilen) {
            val p = z.prozent90?.let { ExportFormat.anteil(it / 100.0, 1, de, true) }.orEmpty()
            val text = when (z.richtung) {
                Revisionen.Richtung.STEIGEND -> tx("rev.steigend", p).trim()
                Revisionen.Richtung.FALLEND -> tx("rev.fallend", p).trim()
                Revisionen.Richtung.UNVERAENDERT -> if (p.isBlank()) tx("rev.gleich") else tx("rev.gleichMit", p)
                null -> null
            }
            val farbe = when (z.richtung) { Revisionen.Richtung.STEIGEND -> ExportFarbe.GRUEN; Revisionen.Richtung.FALLEND -> ExportFarbe.ROT; else -> ExportFarbe.TEXT }
            val titel = tx(if (z.laufendesJahr) "rev.0y" else "rev.1y") + (z.jahr?.let { " (" + it + ")" } ?: "")
            if (text != null) b.zeile(titel, text, farbe)
            if (z.hoch7 != null && z.runter7 != null) b.zeile(titel + ", " + tx("rev.z7"), tx("rev.zahl", z.hoch7.toString(), z.runter7.toString()))
            if (z.hoch30 != null && z.runter30 != null) b.zeile(titel + ", " + tx("rev.z30"), tx("rev.zahl", z.hoch30.toString(), z.runter30.toString()))
        }
        b.notiz(tx("rev.berichtHinweis"))
    }

    // [0.83] Kursfaktoren im Kapitel Markt: je Faktor eine Zeile mit Beta und R²
    private fun kursfaktorZeilen(b: Bau, kf: Kursfaktoren.Ergebnis) {
        val de = b.de
        fun tx(k: String, vararg w: String) = Erwartung083Texte.text(de, k, *w)
        // Das Beta zum Index steht im Bericht schon bei den Szenarien, hier nur Zinsen, Dollar und Oel
        val rest = kf.betas.filter { it.faktor != Kursfaktoren.Faktor.INDEX }
        if (rest.isEmpty()) return
        b.unter(tx("kf.titel"))
        for (x in rest) {
            val titel = when (x.faktor) {
                Kursfaktoren.Faktor.INDEX -> tx("kf.index", kf.index)
                Kursfaktoren.Faktor.ZINS -> tx("kf.zins")
                Kursfaktoren.Faktor.DOLLAR -> tx("kf.dollar")
                Kursfaktoren.Faktor.OEL -> tx("kf.oel")
            }
            val wert = if (x.faktor == Kursfaktoren.Faktor.ZINS) tx("kf.zinsWert", ExportFormat.zahl(Kursfaktoren.wirkungProzent(x), 1, de)) else ExportFormat.zahl(x.beta, 2, de)
            b.zeile(titel, tx("kf.berichtZeile", wert, ExportFormat.zahl(x.r2, 2, de)))
        }
        b.notiz(tx("kf.berichtHinweis"))
    }

    private fun modelle(b: Bau) {
        b.kapitel(b.t("kap.modelle"))
        val d = b.d
        d.urteil?.let { u ->
            val knapp = b.t("urteil.titel") in b.kurzGezeigt
            val h = urteilZeichnen(Leinwand(), 0f, 0f, INNEN, u, d, b.de, knapp = knapp)
            b.block(h + 6f) { l, y -> urteilZeichnen(l, RAND, y, INNEN, u, d, b.de, knapp = knapp) }
        }
        waageAbschnitt(b)
        if (d.modelle.isEmpty()) return
        val c1 = 150f
        val c2 = 105f
        // Zeilen vorab umbrechen: die Tabelle bleibt zusammen auf einer Seite, wenn sie passt
        class Zeile(val z1: List<String>, val z2: List<String>, val zA: List<String>, val z3: List<String>, val h: Float)
        val zeilen = d.modelle.map { m ->
            val z1 = ExportSchrift.umbrechen(ExportSchrift.bereinigen(m.modell), 8.4f, true, c1 - 8f)
            val z2 = ExportSchrift.umbrechen(ExportSchrift.bereinigen(m.wert), 8.4f, true, c2 - 8f)
            val zA = if (m.abstand.isBlank()) emptyList() else ExportSchrift.umbrechen(ExportSchrift.bereinigen(m.abstand), 7.4f, false, c2 - 8f)
            val z3 = ExportSchrift.umbrechen(ExportSchrift.bereinigen(m.annahmen), 7.6f, false, INNEN - c1 - c2)
            Zeile(z1, z2, zA, z3, max(max(z1.size * 11f, z2.size * 11f + zA.size * 9.5f), z3.size * 10f) + 6f)
        }
        // [0.82] Eine kleine Tabelle bleibt ganz auf einer Seite, eine grosse beginnt mit Kopf und zwei Zeilen und wiederholt den Kopf auf der Folgeseite
        b.kopf(14f, zeilen.sumOf { it.h.toDouble() }.toFloat(), zeilen.firstOrNull()?.h ?: 30f) { l, y ->
            l.text(RAND, y, b.t("modelle.modell"), 8f, ExportFarbe.GRAU, true)
            l.text(RAND + c1, y, b.t("modelle.wert"), 8f, ExportFarbe.GRAU, true)
            l.text(RAND + c1 + c2, y, b.t("modelle.annahmen"), 8f, ExportFarbe.GRAU, true)
        }
        for (zl in zeilen) {
            b.block(zl.h) { l, y ->
                zl.z1.forEachIndexed { i, s -> l.text(RAND, y + i * 11f, s, 8.4f, ExportFarbe.TEXT, true) }
                zl.z2.forEachIndexed { i, s -> l.text(RAND + c1, y + i * 11f, s, 8.4f, ExportFarbe.TEXT, true) }
                zl.zA.forEachIndexed { i, s -> l.text(RAND + c1, y + zl.z2.size * 11f + i * 9.5f, s, 7.4f, ExportFarbe.GRAU) }
                zl.z3.forEachIndexed { i, s -> l.text(RAND + c1 + c2, y + i * 10f, s, 7.6f, ExportFarbe.GRAU) }
                l.linie(RAND, y + zl.h - 2.5f, BREITE - RAND, y + zl.h - 2.5f, ExportFarbe.LINIE, 0.5f)
            }
        }
        b.ende()
        if (d.modelle.any { it.abstand.isNotBlank() }) b.notiz(b.t("modelle.margeHinweis"))
        b.notiz(b.t("modelle.hinweis"))
        for (n in d.modellNotizen) b.notiz(n)
        val epsText = b.t("modelle.epsSchluessel")
        val epsWerte = d.modelle.mapNotNull { m -> val i = m.annahmen.indexOf(epsText); if (i < 0) null else m.annahmen.substring(i + epsText.length).trim().substringBefore(' ').trimEnd(',') }.toSet() +
            listOfNotNull(d.multiplikatoren?.gewinnJeAktie?.let { ExportFormat.zahl(it, 2, b.de) })
        if (epsWerte.size >= 2) b.notiz(b.t("modelle.epsHinweis"))
        // Rechenweg der Einstufung und Grenzen der Methode
        d.urteil?.let { u ->
            if (u.herleitung.isNotEmpty()) {
                b.unter(BewertungsmodelleTexte.text(b.de, "herl.titel"))
                b.absatzListe(u.herleitung.map { "• " + it }, 8f)
            }
            if (u.grenzen.isNotEmpty()) {
                b.unter(BewertungsmodelleTexte.text(b.de, "grenzen.titel"))
                b.absatzListe(u.grenzen.map { "• " + it }, 8f)
            }
        }
    }

    // ---- Waage mit ihren Punkten

    // Gewicht oder Summe mit einer Nachkommastelle, wenn die zweite null ist
    private fun gewicht(v: Double, de: Boolean): String = ExportFormat.zahl(v, if (Math.round(v * 100.0) % 10L == 0L) 1 else 2, de)

    // Die Waage, die die Schwellen der Einstufung verschiebt, mit jedem Punkt und seinem Gewicht, damit die Summe nachrechenbar ist
    private fun waageAbschnitt(b: Bau) {
        val w = b.d.waage ?: return
        if (w.punkte.isEmpty()) return
        val de = b.de
        // Titel, Erklaerung, Spaltenkopf und die ersten Punkte bleiben zusammen
        b.platz(110f)
        b.unter(b.t("waage.titel"))
        b.notiz(b.t("waage.erklaerung"))
        val sortiert = w.punkte.sortedWith(compareByDescending<ExportDaten.WaagePunkt> { it.dafuer }.thenByDescending { it.gewicht })
        fun zeilenVon(p: ExportDaten.WaagePunkt) = ExportSchrift.umbrechen(ExportSchrift.bereinigen(p.text), 8.2f, false, INNEN - 60f)
        // Kopfzeile "Gewicht" wiederholt sich auf jeder Seite, auf die die Tabelle laeuft
        b.kopf(13f, sortiert.sumOf { (max(1, zeilenVon(it).size) * 10.8f + 4f).toDouble() }.toFloat(), 14.8f) { l, y -> l.text(BREITE - RAND, y, b.t("waage.gewicht"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS) }
        for (p in sortiert) {
            val zeilen = zeilenVon(p)
            val h = max(1, zeilen.size) * 10.8f + 4f
            b.block(h) { l, y ->
                val farbe = if (p.dafuer) ExportFarbe.GRUEN else ExportFarbe.ROT
                l.dreieck(RAND + 4f, y + 4.8f, 6.5f, p.dafuer, farbe)
                zeilen.forEachIndexed { i, s -> l.text(RAND + 14f, y + i * 10.8f, s, 8.2f) }
                l.text(BREITE - RAND, y, gewicht(p.gewicht, de), 8.2f, farbe, true, SeitenAusrichtung.RECHTS)
            }
        }
        b.ende()
        b.zeile(b.t("waage.summeDafuer"), gewicht(w.dafuer, de), ExportFarbe.GRUEN)
        b.zeile(b.t("waage.summeDagegen"), gewicht(w.dagegen, de), ExportFarbe.ROT)
        b.absatz(b.t("waage.rechnung", gewicht(w.dafuer, de), gewicht(w.dagegen, de), ExportFormat.mitVorzeichen(w.wert.toDouble(), 0, de), w.punkte.size.toString()), 8.2f)
    }

    // ---- Dividende

    private fun dividende(b: Bau) {
        val v = b.d.dividende ?: return
        val a = divAnzeige(b.d) ?: return
        val de = b.de
        val dw = a.waehrung
        // Tabelle, Ueberschrift und Diagramm bleiben zusammen auf einer Seite (das Kapitel beginnt sonst auf der naechsten)
        if (v.jahre.size >= 2) {
            val zeilen = listOf(a.rendite, a.jeAktie, a.quote).count { it != null } + wachstumZeilen(v).size + (if (v.jahreErhoeht > 0) 1 else 0) + (if (v.naechsterExTag != null) 1 else 0)
            b.platz(30f + zeilen * 13.5f + 19f + 70f + 40f)
        }
        b.kapitel(b.t("kap.dividende"))
        a.rendite?.let { b.zeile(b.t("div.rendite"), ExportFormat.prozent(it, 2, de)) }
        a.jeAktie?.let { b.zeile(b.t("div.jeAktie"), ExportFormat.zahl(it, divNk(it), de) + " " + dw) }
        a.quote?.let { b.zeile(b.t("div.quote"), ExportFormat.prozent(it, if (it < 10.0) 1 else 0, de)) }
        if (!Qualitaet.ausgenommen(b.d.sektor, b.d.branche)) SegmentQualitaet.deckung(b.d.jahre)?.let { deckungZeilen(b, it) }
        wachstumZeilen(v).forEach { (k, w) -> b.zeile(b.t(k), ExportFormat.prozent(w, 1, de, true) + b.t("bew.paSuffix"), farbeVorzeichen(w)) }
        if (v.jahreErhoeht > 0) b.zeile(b.t("div.erhoeht"), v.jahreErhoeht.toString())
        v.naechsterExTag?.let { b.zeile(b.t("div.exTag"), ExportFormat.datum(it, de)) }
        if (v.jahre.size >= 2) {
            b.unter(b.t("div.jahre", dw))
            b.block(70f) { l, y -> jahresBalken(l, RAND, y, INNEN, 52f, DividendenUeberblick.mitNulljahren(v.jahre).takeLast(8), de, a.faktor, a.laufend) }
            if (a.laufend != null) b.notiz(b.t("div.laufend", a.laufend.first.toString()))
            if (a.sprung && a.jeAktie != null) {
                val letztes = (v.jahre.lastOrNull()?.second ?: 0.0) * a.faktor
                b.notiz(b.t("div.sprung", ExportFormat.zahl(a.jeAktie, divNk(a.jeAktie), de) + " " + dw, ExportFormat.zahl(letztes, divNk(letztes), de) + " " + dw))
            }
            b.notiz(b.t("div.zeitraum"))
            // Ein Jahr weit ueber den anderen (Sonderdividende?) wird genannt
            DividendenUeberblick.spitzenJahr(v.jahre.takeLast(8))?.let { b.notiz(b.t("div.ausreisser", it.toString())) }
        }
    }

    // ---- Szenarien

    private fun szenarien(b: Bau) {
        szenarienZahlen(b)
        ereignisse(b)
    }

    private fun szenarienZahlen(b: Bau) {
        val s = b.d.szenarien ?: return
        val de = b.de
        b.kapitel(b.t("kap.szenarien"))
        b.notiz(b.t("sz.hinweis"))
        s.beta?.let { b.zeile(b.t("sz.beta"), ExportFormat.zahl(it, 2, de)); b.notiz(b.t("sz.betaHinweis")) }
        val mitZahl = s.zeilen.filter { it.von != null && it.bis != null }
        if (mitZahl.isNotEmpty()) {
            b.unter(b.t("sz.stress"))
            val skala = mitZahl.maxOf { max(abs(it.von ?: 0.0), abs(it.bis ?: 0.0)) }.coerceAtLeast(0.01)
            val labelB = 150f
            val rechtsB = 92f
            val flaeche = INNEN - labelB - rechtsB
            for (z in mitZahl) {
                val von = z.von ?: 0.0; val bis = z.bis ?: 0.0
                b.block(15f) { l, y ->
                    l.text(RAND, y, z.bezeichnung, 8.4f)
                    val x0 = RAND + labelB
                    val mitte = x0 + flaeche / 2f
                    l.rechteck(x0, y + 2f, flaeche, 6f, ExportFarbe.KARTE, radius = 3f)
                    val a = (mitte + (von / skala) * flaeche / 2f).toFloat()
                    val e = (mitte + (bis / skala) * flaeche / 2f).toFloat()
                    val farbe = if (bis <= 0) ExportFarbe.ROT else if (von >= 0) ExportFarbe.GRUEN else ExportFarbe.AMBER
                    l.rechteck(min(a, e), y + 2f, max(2f, abs(e - a)), 6f, farbe, radius = 2f)
                    l.linie(mitte, y, mitte, y + 10f, ExportFarbe.GRAU, 0.7f)
                    val (lo, hi) = if (von <= bis) von to bis else bis to von
                    l.text(BREITE - RAND, y, ExportFormat.anteil(lo, 0, de, true) + (if (de) " bis " else " to ") + ExportFormat.anteil(hi, 0, de, true), 8.2f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
        }
        val ohneZahl = s.zeilen.filter { it.von == null || it.bis == null }
        if (ohneZahl.isNotEmpty()) {
            b.unter(b.t("sz.richtung"))
            for (z in ohneZahl) {
                b.block(14f) { l, y ->
                    l.text(RAND, y, z.bezeichnung, 8.4f)
                    if (z.richtung != 0) {
                        l.dreieck(BREITE - RAND - 4f, y + 5f, 7f, z.richtung > 0, if (z.richtung > 0) ExportFarbe.GRUEN else ExportFarbe.ROT)
                        l.text(BREITE - RAND - 12f, y, b.t(if (z.richtung > 0) "sz.mit" else "sz.gegen"), 8.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    } else l.text(BREITE - RAND, y, b.t("sz.keinBeleg"), 8.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                }
            }
        }
        val krisen = s.krisen.filter { it.aktie != null }
        if (krisen.isNotEmpty()) {
            b.unter(b.t("sz.krisen"))
            val skala = krisen.maxOf { max(abs(it.aktie ?: 0.0), abs(it.markt ?: 0.0)) }.coerceAtLeast(0.05)
            val labelB = 170f
            val spalteB = 52f
            val flaeche = INNEN - labelB - 2 * spalteB - 8f
            b.kopf(13f, krisen.size * 22f, 22f) { l, y ->
                l.text(BREITE - RAND - spalteB, y, b.t("sz.aktie"), 7.6f, ExportFarbe.BLAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND, y, b.t("sz.markt"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            }
            for (k in krisen) {
                b.block(22f) { l, y ->
                    l.text(RAND, y, k.name, 8.4f)
                    l.text(RAND, y + 10f, k.zeitraum, 7f, ExportFarbe.GRAU)
                    val x0 = RAND + labelB
                    fun balken(v: Double?, oy: Float, farbe: Int) {
                        if (v == null) return
                        val w = (abs(v) / skala * flaeche).toFloat().coerceAtLeast(1.5f)
                        l.rechteck(x0, y + oy, w, 5f, farbe, radius = 1.5f)
                    }
                    balken(k.aktie, 1.5f, ExportFarbe.BLAU)
                    balken(k.markt, 9f, ExportFarbe.GRAU)
                    l.text(BREITE - RAND - spalteB, y + 1f, k.aktie?.let { ExportFormat.anteil(it, 0, de, true) } ?: "–", 8.2f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                    l.text(BREITE - RAND, y + 1f, k.markt?.let { ExportFormat.anteil(it, 0, de, true) } ?: "–", 8.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                }
            }
            b.ende()
            b.notiz(b.t("sz.krisenHinweis"))
            if (krisen.size < ExportRechnung.KRISEN.size) b.notiz(b.t("sz.krisenFehlen"))
        }
    }

    // ---- Marktumfeld

    private fun markt(b: Bau) {
        val m = b.d.markt
        if (m == null && b.d.kegel == null) return
        if (m != null) marktKern(b, m) else b.kapitel(b.t("kap.markt"))
        kegel(b)
    }

    // [0.84] Volatilitaetskegel: je Fenster (Handelstage) Min bis Max als Strich, 25. bis 75. Perzentil als Kasten, Median als Querstrich, aktueller Wert als Punkt
    private fun kegel(b: Bau) {
        val k = b.d.kegel ?: return
        val de = b.de
        val baender = k.baender
        if (baender.size < 2) return
        b.platz(60f + 130f)
        b.unter(b.t("kegel.titel"))
        val ref = baender.firstOrNull { it.fenster == 20 } ?: baender.first()
        val lageKey = when (ref.lage(ref.aktuell)) { VolaKegel084.Lage.NIEDRIG -> "kegel.niedrig"; VolaKegel084.Lage.HOCH -> "kegel.hoch"; else -> "kegel.normal" }
        b.zeile(b.t("kegel.aktuell", ref.fenster.toString()), ExportFormat.anteil(ref.aktuell, 1, de))
        b.zeile(b.t("kegel.median", ref.fenster.toString()), ExportFormat.anteil(ref.median, 1, de))
        b.zeile(b.t("kegel.einordnung"), b.t(lageKey), if (ref.lage(ref.aktuell) == VolaKegel084.Lage.NORMAL) ExportFarbe.TEXT else ExportFarbe.AMBER)
        b.block(130f) { l, y ->
            l.rechteck(RAND, y, INNEN, 120f, ExportFarbe.KARTE, null, 6f)
            val hoechst = baender.maxOf { it.max } * 1.08
            val x0 = RAND + 44f
            val breite = INNEN - 44f - 12f
            val oben = y + 12f
            val hoehe = 80f
            fun py(v: Double) = oben + hoehe - ((v / hoechst).toFloat() * hoehe)
            for (f in listOf(0.0, 0.5, 1.0)) {
                val v = hoechst * f
                l.linie(x0, py(v), x0 + breite, py(v), ExportFarbe.GRAU_HELL, 0.4f, true)
                l.text(x0 - 3f, py(v) - 3f, ExportFormat.anteil(v, 0, de), 6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            }
            val slot = breite / baender.size
            baender.forEachIndexed { i, band ->
                val cx = x0 + slot * (i + 0.5f)
                l.linie(cx, py(band.max), cx, py(band.min), ExportFarbe.GRAU, 1f)
                l.rechteck(cx - 9f, py(band.p75), 18f, max(1f, py(band.p25) - py(band.p75)), ExportFarbe.BLAU_HELL, ExportFarbe.BLAU)
                l.linie(cx - 9f, py(band.median), cx + 9f, py(band.median), ExportFarbe.BLAU, 1.4f)
                l.kreis(cx, py(band.aktuell), 2.6f, ExportFarbe.AMBER)
                l.text(cx, oben + hoehe + 4f, band.fenster.toString(), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
            }
            l.text(x0 + breite / 2f, oben + hoehe + 14f, b.t("kegel.achse"), 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
        }
        b.notiz(b.t("kegel.hinweis", k.tageBasis.toString()))
    }

    private fun marktKern(b: Bau, m: ExportDaten.MarktDaten) {
        val de = b.de
        b.kapitel(b.t("kap.markt"))
        m.indexRendite?.let { b.zeile(b.t("markt.index", m.index, m.indexVon), ExportFormat.anteil(it, 1, de, true), farbeVorzeichen(it)) }
        m.aktieRendite?.let { b.zeile(b.t("markt.aktie", m.aktieVon), ExportFormat.anteil(it, 1, de, true), farbeVorzeichen(it)) }
        m.abstand200?.let {
            // Unter 0,05 % Abstand steht "am Schnitt" in neutraler Farbe, nicht "0,0 % darunter" in Rot
            if (amSchnitt(it)) b.zeile(b.t("markt.phase", m.index), b.t("markt.amSchnitt"), ExportFarbe.TEXT)
            else b.zeile(b.t("markt.phase", m.index), b.t(if (it >= 0) "markt.ueber" else "markt.unter", ExportFormat.anteil(abs(it), 1, de)), if (it >= 0) ExportFarbe.GRUEN else ExportFarbe.ROT)
        }
        m.vix?.let { b.zeile(b.t("markt.vix"), ExportFormat.zahl(it, 1, de)) }
        m.zins?.let { b.zeile(b.t("markt.zins"), ExportFormat.prozent(it, 2, de)) }
        m.kursfaktoren?.let { kf -> kursfaktorZeilen(b, kf) }
        b.notiz(b.t("markt.hinweis", m.stand.ifBlank { schlussBis(b.d, b.de) }))
        if (m.index != "S&P 500") b.notiz(b.t("markt.indexHinweis"))
        if (m.verlaufAktie.size >= 2 && m.verlaufIndex.size >= 2) {
            b.unter(b.t("markt.vergleich", m.index))
            // [0.84] Legende: jeder Eintrag bleibt ganz, passt der zweite nicht mehr in die Zeile, steht er darunter und der Chart rueckt nach unten
            val legende = listOf(ExportFarbe.BLAU to b.d.name, ExportFarbe.AMBER to m.index)
            val legendeMaxX = BREITE - RAND - 12f
            val legendeZeile = IntArray(legende.size)
            val legendeX = FloatArray(legende.size)
            run {
                var lx = RAND + 12f
                var zl = 0
                legende.forEachIndexed { i, (_, name) ->
                    val bw = 9f + ExportSchrift.breite(ExportSchrift.bereinigen(name), 7.2f, true)
                    if (lx > RAND + 12f && lx + bw > legendeMaxX) { zl++; lx = RAND + 12f }
                    legendeZeile[i] = zl
                    legendeX[i] = lx
                    lx += bw + 15f
                }
            }
            val legendeExtra = legendeZeile.last() * 10f
            b.block(112f + legendeExtra) { l, y ->
                l.rechteck(RAND, y, INNEN, 98f + legendeExtra, ExportFarbe.KARTE, null, 6f)
                linienchart(
                    l, RAND + 12f + 26f, y + 18f + legendeExtra, INNEN - 24f - 26f, 66f, listOf(m.verlaufIndex to ExportFarbe.AMBER, m.verlaufAktie to ExportFarbe.BLAU), false,
                    achse = { v -> ExportFormat.zahl(v, 0, de) },
                )
                // Namen am Element
                legende.forEachIndexed { i, (farbe, name) ->
                    val ly = y + 5f + legendeZeile[i] * 10f
                    l.rechteck(legendeX[i], ly + 1.5f, 6f, 6f, farbe)
                    l.text(legendeX[i] + 9f, ly, name, 7.2f, ExportFarbe.TEXT, true)
                }
                val yu = y + legendeExtra
                l.text(RAND + 12f, yu + 86f, b.d.kurveVon, 7f, ExportFarbe.GRAU)
                l.text(BREITE - RAND - 12f, yu + 86f, schlussBis(b.d, b.de), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                l.text(BREITE / 2f, yu + 86f, b.t("markt.basisEnde", ExportFormat.zahl(m.verlaufAktie.last(), 0, de), ExportFormat.zahl(m.verlaufIndex.last(), 0, de)), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
            }
        }
    }

    // ---- Land

    private fun land(b: Bau) {
        val lr = b.d.landRisiko
        val de = b.de
        b.kapitel(b.t("kap.land"))
        if (lr != null) {
            b.zeile(b.t("land.land"), lr.name)
            lr.punkte?.let { p ->
                b.zeile(b.t("land.punkte"), b.t("land.punkteWert", ExportFormat.zahl(p, 0, de)), landFarbe(p))
                b.block(18f) { l, y -> landSkala(l, RAND, y + 2f, INNEN, p) }
                lr.bausteine.firstOrNull { it.first == "BASIS" }?.let { (k, w) -> b.zeile(b.t("land.$k"), ExportFormat.zahl(w, 0, de), ExportFarbe.TEXT) }
                for ((k, w) in landAbzuege(lr, true)) b.zeile(b.t("land.$k"), ExportFormat.zahl(w, 0, de), if (w < 0.0) ExportFarbe.ROT else ExportFarbe.GRAU)
                b.notiz(b.t("land.hinweis"))
            }
            if (lr.system.isNotEmpty()) {
                b.unter(b.t("land.system"))
                for (s in lr.system) b.absatz(s, 8.6f)
            }
        }
        // Laender der groessten Umsatzregionen (Jahresbericht) mit ihrer Laenderwertung
        val ul = b.d.umsatzLaender
        if (ul.isNotEmpty()) {
            b.unter(b.t("land.umsatz"))
            for (u in ul) {
                val p = u.punkte
                b.zeile(
                    b.t("land.umsatzZeile", u.name, ExportFormat.anteil(u.anteil, if (u.anteil < 0.1) 1 else 0, de)),
                    p?.let { b.t("land.punkteWert", ExportFormat.zahl(it, 0, de)) } ?: b.t("nichtDa"), p?.let { landFarbe(it) } ?: ExportFarbe.GRAU,
                )
            }
            b.notiz(b.t("land.umsatzHinweis", ul.first().jahr.toString()))
        }
    }

    // ---- Konzern

    private fun konzern(b: Bau) {
        val k = b.d.konzern
        if (k == null && b.d.basisNetz.isEmpty()) return
        if (k != null) konzernKern(b, k) else b.kapitel(b.t("kap.konzern"))
        // [0.84] Ohne brauchbares Organigramm steht das Basisnetz da
        if (b.d.basisNetz.isNotEmpty() && k?.modell?.let { orgBrauchbar(it) } != true) {
            b.unter(b.t("konzern.basis"))
            b.notiz(b.t("konzern.basisHinweis"))
            for ((rolle, name, wert) in b.d.basisNetz) b.zeile(rolle, if (wert.isBlank()) name else "$name ($wert)")
        }
    }

    private fun konzernKern(b: Bau, k: ExportDaten.KonzernDaten) {
        val de = b.de
        b.kapitel(b.t("kap.konzern"))
        // Die Liste der Leitung bleibt zusammen auf einer Seite
        b.platz(minOf(13.5f * ((if (k.mutter.isNotBlank()) 1 else 0) + (if (k.toechter > 0) 1 else 0) + k.leitung.size) + 40f, 560f))
        if (k.mutter.isNotBlank()) b.zeile(b.t("konzern.mutter"), k.mutter)
        if (k.toechter > 0) b.zeile(b.t("konzern.toechter"), toechterText(k) { key, w -> b.t(key, *w) })
        if (k.toechter > 0) b.notiz(b.t("konzern.hinweisGleif"))
        k.leitung.forEach { (n, r) -> b.zeile(r, n) }
        // Stand der Besetzung (Datum der Quelle) und Hinweis bei einem Fuehrungswechsel in den Nachrichten
        if (k.stand.isNotBlank() && k.leitung.isNotEmpty()) b.notiz(b.t("konzern.leitungStand", k.stand, k.quelle.ifBlank { b.t("konzern.quelleNeutral") }))
        if (b.d.fuehrungswechsel.isNotBlank()) b.absatz(b.t("konzern.wechsel", b.d.fuehrungswechsel), 8.4f, ExportFarbe.ROT)
        k.modell?.takeIf { orgBrauchbar(it) }?.let { m -> orgZeichnen(b, m) }
    }

    // Ein Organigramm mit nur einem Kasten und einer Sammelzeile ("Niederlande, 19 Toechter") sagt nichts: erst ab drei Kaesten
    internal fun orgBrauchbar(m: OrgGrafik.Modell): Boolean {
        val k = m.knoten.distinctBy { it.id }
        // Mindestens zwei benannte Kaesten (Firma, Toechter, Segmente), die Sammelzeilen (GRUPPE, WEITERE) zaehlen nicht
        return k.count { it.art == OrgGrafik.KnotenArt.NORMAL || it.art == OrgGrafik.KnotenArt.HERVOR } >= 2
    }

    // Die Jahrestabelle des Anbieters endet am Monatsende; nennt er das genaue Ende (innerhalb einer Woche), steht dieses da
    internal fun jahrEndeAnzeige(laut: String, tabelle: String): String {
        val a = ExportAktuell.tagAusIso(laut) ?: return tabelle
        val b = ExportAktuell.tagAusIso(tabelle) ?: return tabelle
        return if (abs(a - b) <= 7L) laut else tabelle
    }

    // Kleinster Massstab, auf den das Organigramm schrumpfen darf, um noch auf die laufende Seite zu passen (1: nie, sonst beginnt eine neue Seite)
    private const val ORG_MIN = 1f

    private fun orgZeichnen(b: Bau, m: OrgGrafik.Modell) {
        val knoten = m.knoten.distinctBy { it.id }
        if (knoten.isEmpty()) return
        val maxInnen = 138f
        fun titelGroesse(k: OrgGrafik.Knoten) = if (k.art == OrgGrafik.KnotenArt.HERVOR) 8.6f else 7.6f
        class Text(val zeilen: List<String>, val groesse: Float, val fett: Boolean, val farbe: Int, val abstand: Float)
        class Inhalt(val b: Float, val h: Float, val texte: List<Text>)
        val inhalte = HashMap<String, Inhalt>()
        for (k in knoten) {
            val texte = ArrayList<Text>()
            fun add(s: String, g: Float, fett: Boolean, farbe: Int, abstand: Float) {
                val z = ExportSchrift.umbrechen(ExportSchrift.bereinigen(s), g, fett, maxInnen)
                if (z.isNotEmpty()) texte += Text(z, g, fett, farbe, abstand)
            }
            add(k.titel, titelGroesse(k), true, ExportFarbe.TEXT, 0f)
            k.unter?.takeIf { it.isNotBlank() }?.let { add(it, 6.3f, false, ExportFarbe.GRAU, 1f) }
            for (z in k.zeilen) add(z.text, 6.5f, false, ExportFarbe.TEXT, 3f)
            var h = 10f
            var br = 0f
            for (tx in texte) {
                h += tx.abstand + tx.zeilen.size * tx.groesse * 1.2f
                for (zeile in tx.zeilen) br = max(br, ExportSchrift.breite(zeile, tx.groesse, tx.fett))
            }
            inhalte[k.id] = Inhalt(max(60f, br + 14f), h, texte)
        }
        val groessen = HashMap<String, OrgGrafik.Groesse>()
        for ((id, i) in inhalte) groessen[id] = OrgGrafik.Groesse(i.b, i.h)
        val labels = HashMap<Int, OrgGrafik.Groesse>()
        m.kanten.forEachIndexed { i, kante ->
            val txt = kante.text?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
            labels[i] = OrgGrafik.Groesse(ExportSchrift.breite(ExportSchrift.bereinigen(txt), 5.8f) + 5f, 8f)
        }
        val a = OrgGrafik.anordnen(m, groessen, labels, OrgGrafik.Mass.fuer(0.8f))
        val gb = max(1f, a.rechts - a.links)
        val gh = max(1f, a.unten - a.oben)
        val skala0 = min(1f, min(INNEN / gb, 690f / gh))
        // Ueberschrift und Grafik gehoeren auf dieselbe Seite. Die Grafik rueckt in ihrer Groesse auf die laufende Seite, wenn sie dort ganz
        // Platz hat (sonst bliebe die Seite halb leer), sonst beginnt sie oben auf der naechsten.
        b.platz(gh * skala0 * ORG_MIN + 6f + 24f)
        b.unter(b.t("konzern.organigramm"))
        val frei = FUSS_OBEN - 6f - b.y - 6.5f
        val skala = min(skala0, max(0.05f, frei / gh))
        val hoehe = gh * skala + 6f
        b.block(hoehe) { l, y ->
            val ox = RAND + (INNEN - gb * skala) / 2f
            fun px(v: Float) = ox + (v - a.links) * skala
            fun py(v: Float) = y + 3f + (v - a.oben) * skala
            for (p in a.pfade) {
                val pts = ArrayList<Float>()
                for (pt in p.punkte) { pts += px(pt.x); pts += py(pt.y) }
                if (pts.size < 4) continue
                val farbe = if (p.kante.art == OrgGrafik.KantenArt.GEHOERT) ExportFarbe.GRAU else 0x4B5563
                l.pfad(pts, false, null, farbe, max(0.5f, 0.9f * skala), p.kante.art.gestrichelt)
                if (p.kante.art.pfeil) {
                    val n = pts.size
                    val x2 = pts[n - 2]; val y2 = pts[n - 1]; val x1 = pts[n - 4]; val y1 = pts[n - 3]
                    val dx = x2 - x1; val dy = y2 - y1
                    val len = kotlin.math.sqrt(dx * dx + dy * dy)
                    if (len > 0.01f) {
                        val ux = dx / len; val uy = dy / len
                        val g = max(3.5f, 6f * skala)
                        l.pfad(listOf(x2, y2, x2 - ux * g - uy * g * 0.5f, y2 - uy * g + ux * g * 0.5f, x2 - ux * g + uy * g * 0.5f, y2 - uy * g - ux * g * 0.5f), true, farbe)
                    }
                }
            }
            for (k in knoten) {
                val kasten = a.kaesten[k.id] ?: continue
                val i = inhalte[k.id] ?: continue
                val x = px(kasten.x); val yy = py(kasten.y)
                val fuell = if (k.art == OrgGrafik.KnotenArt.HERVOR) ExportFarbe.BLAU_HELL else if (k.art == OrgGrafik.KnotenArt.WEITERE) ExportFarbe.GRAU_HELL else ExportFarbe.KARTE
                l.rechteck(x, yy, kasten.b * skala, kasten.h * skala, fuell, if (k.warnung) ExportFarbe.ROT else 0x9CA3AF, 3f * skala, 0.7f)
                var ty = yy + 5f * skala
                for (tx in i.texte) {
                    ty += tx.abstand * skala
                    for (zeile in tx.zeilen) {
                        l.text(x + 7f * skala, ty, zeile, tx.groesse * skala, tx.farbe, tx.fett)
                        ty += tx.groesse * 1.2f * skala
                    }
                }
            }
            for (p in a.pfade) {
                if (!p.beschriftet) continue
                val txt = p.kante.text?.takeIf { it.isNotBlank() } ?: continue
                val w = p.lb * skala; val h = p.lh * skala
                l.rechteck(px(p.lx) - w / 2f, py(p.ly) - h / 2f, w, h, ExportFarbe.HINTERGRUND)
                l.text(px(p.lx), py(p.ly) - 2.9f * skala, txt, 5.8f * skala, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
            }
        }
    }

    // ---- Insider und grosse Halter

    private fun insider(b: Bau) {
        val d = b.d
        val de = b.de
        b.kapitel(b.t("kap.insider"))
        if (d.insider.isNotEmpty()) {
            val s = insiderSumme(d, de)
            val iz = insiderZahlen(d, de)
            b.zeile(b.t("ins.kaeufe", meldungenText(s.nK, de), personenText(iz.personenKauf, de)), s.tK, ExportFarbe.GRUEN)
            b.zeile(b.t("ins.verkaeufe", meldungenText(s.nV, de), personenText(iz.personenVerkauf, de)), s.tV, ExportFarbe.ROT)
            if (iz.groessterVerkauf.isNotBlank()) b.zeile(b.t("ins.groesster"), iz.groessterVerkauf, ExportFarbe.ROT)
            b.notiz(b.t("ins.zeitraum"))
            if (s.nV > 0) b.notiz(b.t("ins.einordnung"))
            b.unter(b.t("ins.liste"))
            // Mehrfachverkaeufe einer Person stehen als eine Zeile mit Zahl und Summe: so ist der Rest der Meldungen nicht verborgen
            class Gruppe(val datum: String, val person: String, val rolle: String, val kauf: Boolean, val anzahl: Int, val summe: Double?, val waehrung: String, val ab: String = "")
            val gruppen = d.insider.groupBy { insiderPersonSchluessel(it) + "|" + it.kauf }.values.map { g ->
                val neuste = g.maxByOrNull { it.datum }!!
                val werte = g.mapNotNull { it.wert }
                val einheitlich = g.map { it.waehrung }.distinct().size == 1
                // Liegen die Meldungen einer Zeile an verschiedenen Tagen, steht der ganze Zeitraum da (aeltestes bis neuestes Datum)
                val aeltestes = g.minByOrNull { it.datum }!!.datum
                Gruppe(neuste.datum, neuste.person, neuste.rolle, neuste.kauf, g.size, if (werte.size == g.size && einheitlich) werte.sum() else null, neuste.waehrung, aeltestes.takeIf { it != neuste.datum }.orEmpty())
            }.sortedByDescending { it.datum }
            b.notiz(b.t("ins.gruppiert", d.insider.size.toString(), d.insider.map { insiderPersonSchluessel(it) }.distinct().size.toString()))
            b.kopf(13f, 0f, 14.8f) { l, y ->
                l.text(RAND, y, b.t("ins.kopfDatum"), 7.6f, ExportFarbe.GRAU, true)
                l.text(RAND + 70f, y, b.t("ins.kopfPerson"), 7.6f, ExportFarbe.GRAU, true)
                l.text(RAND + 328f, y, b.t("ins.kopfArt"), 7.6f, ExportFarbe.GRAU, true)
                l.text(BREITE - RAND, y, b.t("ins.kopfBetrag"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            }
            for (z in gruppen.take(20)) {
                val personB = 230f
                val personKopf = if (z.rolle.isBlank()) z.person else z.person + ", " + z.rolle
                val zeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(personKopf), 8.2f, false, personB)
                val h = max(if (z.ab.isNotEmpty()) 2 else 1, zeilen.size) * 10.8f + 4f
                b.block(h) { l, y ->
                    if (z.ab.isNotEmpty()) {
                        l.text(RAND, y, ExportFormat.iso(z.ab, de), 8.2f, ExportFarbe.GRAU)
                        l.text(RAND, y + 10.8f, b.t("ins.bis", ExportFormat.iso(z.datum, de)), 8.2f, ExportFarbe.GRAU)
                    } else l.text(RAND, y, ExportFormat.iso(z.datum, de), 8.2f, ExportFarbe.GRAU)
                    zeilen.forEachIndexed { i, s -> l.text(RAND + 70f, y + i * 10.8f, s, 8.2f) }
                    val farbe = if (z.kauf) ExportFarbe.GRUEN else ExportFarbe.ROT
                    l.dreieck(RAND + 320f, y + 4.8f, 6.5f, z.kauf, farbe)
                    val art = b.t(if (z.kauf) "ins.kauf" else "ins.verkauf")
                    l.text(RAND + 328f, y, if (z.anzahl > 1) b.t("ins.art", art, z.anzahl.toString()) else art, 8.2f, farbe, true)
                    l.text(BREITE - RAND, y, z.summe?.let { ExportFormat.kompakt(it, de) + " " + z.waehrung } ?: "–", 8.2f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
            b.ende()
        }
        if (d.halter.isNotEmpty()) {
            b.unter(b.t("halter.liste"))
            b.kopf(13f, 0f, 15f) { l, y ->
                l.text(BREITE - RAND - 60f, y, b.t("halter.kopfDatum"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND, y, b.t("halter.kopfAnteil"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            }
            // eigene Aktien der Firma: der Name der Firma kommt im Halter vor
            val firma = d.name.lowercase().substringBefore(' ').trim()
            for (h in d.halter.take(10)) {
                val kl = h.name.lowercase()
                val eigene = firma.length >= 3 && kl.startsWith(firma) && !kl.contains("foundation") && !kl.contains("stiftung")
                val zeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(h.name + (if (eigene) b.t("halter.eigene") else "")), 8.4f, false, INNEN - 150f)
                val hoehe = max(1, zeilen.size) * 11f + 4f
                b.block(hoehe) { l, y ->
                    zeilen.forEachIndexed { i, s -> l.text(RAND, y + i * 11f, s, 8.4f) }
                    if (h.datum.isNotBlank()) l.text(BREITE - RAND - 60f, y, ExportFormat.iso(h.datum, de), 7.6f, if (h.alt) 0xB8BEC8 else ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    l.text(BREITE - RAND, y, ExportFormat.prozent(h.anteil, 1, de), 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
            b.ende()
            b.notiz(b.t("halter.hinweis"))
            if (d.halter.any { it.anzahl > 1 }) b.notiz(b.t("halter.gruppeHinweis"))
            if (d.halter.any { it.alt }) b.notiz(b.t("halter.alt"))
        }
        secFormenBlock(b)
    }

    // [0.84] SEC-Formulare: angekuendigte Verkaeufe (Form 144), grosse Halter (Schedule 13D/13G) und das Abstimmungsverhalten (Form N-PX)
    private fun secFormenBlock(b: Bau) {
        val d = b.d
        val de = b.de
        if (d.secVerkaeufe.isNotEmpty()) {
            b.unter(b.t("sf.titel144"))
            b.kopf(13f, 0f, 14.8f) { l, y ->
                l.text(BREITE - RAND - 175f, y, b.t("sf.kopfStueck"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND - 95f, y, b.t("sf.kopfGeplant"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND, y, b.t("sf.kopfWert"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            }
            for (v in d.secVerkaeufe) {
                val name = InsiderAnzeige.person(v.p) + (if (v.rolle.isBlank()) "" else ", " + InsiderAnzeige.titel(v.rolle, de))
                val zeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(name), 8.4f, false, INNEN - 270f)
                b.block(max(1, zeilen.size) * 11f + 4f) { l, y ->
                    zeilen.forEachIndexed { i, s -> l.text(RAND, y + i * 11f, s, 8.4f) }
                    l.text(BREITE - RAND - 175f, y, ExportFormat.kompakt(v.n, de), 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                    val tag = v.tag.ifBlank { v.gemeldet }
                    if (tag.isNotBlank()) l.text(BREITE - RAND - 95f, y, ExportFormat.iso(tag, de), 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    l.text(BREITE - RAND, y, if (v.wert > 0) ExportFormat.kompakt(v.wert, de) + " USD" else "–", 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
            b.ende()
            b.notiz(b.t("sf.hinweis144"))
        }
        if (d.secHalter.isNotEmpty()) {
            b.unter(b.t("sf.titel13"))
            b.kopf(13f, 0f, 14.8f) { l, y ->
                l.text(BREITE - RAND - 130f, y, b.t("sf.kopfDatum"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND - 60f, y, b.t("sf.kopfArt"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND, y, b.t("sf.kopfAnteil"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            }
            for (h in d.secHalter) {
                val zeilen = ExportSchrift.umbrechen(ExportSchrift.bereinigen(h.name), 8.4f, false, INNEN - 200f)
                b.block(max(1, zeilen.size) * 11f + 4f) { l, y ->
                    zeilen.forEachIndexed { i, s -> l.text(RAND, y + i * 11f, s, 8.4f) }
                    val tag = h.tag.ifBlank { h.gemeldet }
                    if (tag.isNotBlank()) l.text(BREITE - RAND - 130f, y, ExportFormat.iso(tag, de), 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    l.text(BREITE - RAND - 60f, y, if (h.aktiv) "13D" else "13G", 8.4f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    l.text(BREITE - RAND, y, ExportFormat.prozent(h.anteil, 1, de), 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
            b.ende()
            b.notiz(b.t("sf.hinweis13"))
        }
        d.npx?.takeIf { it.anzahl > 0 }?.let { n ->
            b.unter(b.t("sf.npx"))
            b.zeile(b.t("sf.npxZeile"), b.t(if (n.anzahl == 1) "sf.npxWert1" else "sf.npxWert", n.anzahl.toString(), if (n.letztesDatum.isBlank()) "–" else ExportFormat.iso(n.letztesDatum, de)))
            b.notiz(b.t("sf.npxHinweis"))
        }
    }

    // ---- Bewertung gegen die eigene Geschichte

    // Je Vielfaches eine Karte mit dem Wochenverlauf der ganzen Reihe (blau die mittleren 80 %, gestrichelt der Median) und darunter die
    // Zeitraeume 3, 5 und 10 Jahre, wo die Reihe lang genug ist. Die Zahlen kommen aus derselben Rechnung wie die Karte der App.
    private fun historie(b: Bau) {
        val liste = b.d.historie.filter { it.werte.size >= 2 }
        if (liste.isEmpty()) return
        val de = b.de
        // Ueberschrift, erste Kartenzeile und Grafik stehen auf einer Seite
        b.platz(60f + 128f)
        b.unter(b.t("hist.titel"))
        val lueck = 10f
        val breite = (INNEN - lueck) / 2f
        for (reihe in liste.chunked(2)) {
            b.block(128f) { l, y ->
                reihe.forEachIndexed { i, h ->
                    val nk = if (h.art == "KGV") 2 else 1
                    fun mal(v: Double) = ExportFormat.zahl(v, nk, de) + "×"
                    fun rangKurz(r: Double?): String? = r?.let {
                        val a = Historie078.rangAussage(it)
                        b.t(if (a.teurer) "hist.rang.teurer.kurz" else "hist.rang.guenstiger.kurz", ExportFormat.prozent(a.anteil, 0, de))
                    }
                    val x = RAND + i * (breite + lueck)
                    l.rechteck(x, y, breite, 120f, ExportFarbe.KARTE, null, 6f)
                    l.text(x + 8f, y + 6f, b.t("hist." + h.art), 8f, ExportFarbe.TEXT, true)
                    val heute = h.heute
                    if (heute != null) l.text(x + breite - 8f, y + 6f, b.t("hist.heute", mal(heute)), 7.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    else l.text(x + breite - 8f, y + 6f, b.t("hist.keine"), 7.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    h.median?.let { l.text(x + 8f, y + 16f, b.t("hist.median", mal(it)), 7f, ExportFarbe.GRAU) }
                    h.rang?.let { r ->
                        val a = Historie078.rangAussage(r)
                        l.text(x + breite - 8f, y + 16f, b.t(if (a.teurer) "hist.rang.teurer" else "hist.rang.guenstiger", ExportFormat.prozent(a.anteil, 0, de)), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    }
                    val unten = h.unten
                    val oben = h.oben
                    if (unten != null && oben != null) l.text(x + 8f, y + 25f, b.t("hist.meist", mal(unten), mal(oben)), 7f, ExportFarbe.GRAU)
                    if (h.berichte > 0 && h.von.isNotBlank()) l.text(x + breite - 8f, y + 25f, b.t("hist.seit", h.von, h.berichte.toString()), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    // Grafik: Wochenwerte, blau hinterlegt das 10. bis 90. Perzentil, gestrichelt der Median
                    val achse = 30f
                    val cx = x + 8f + achse
                    val cb = breite - 16f - achse
                    val cy = y + 41f
                    val ch = 40f
                    val lo0 = min(h.werte.min(), unten ?: Double.MAX_VALUE)
                    val hi0 = max(h.werte.max(), oben ?: -Double.MAX_VALUE)
                    val spanne = (hi0 - lo0).takeIf { it > 1e-9 } ?: 1.0
                    fun py(v: Double) = cy + ch - (((v - lo0) / spanne).toFloat() * ch)
                    if (unten != null && oben != null) l.rechteck(cx, py(oben), cb, max(1f, py(unten) - py(oben)), ExportFarbe.BLAU_HELL)
                    h.median?.let { l.linie(cx, py(it), cx + cb, py(it), ExportFarbe.GRAU, 0.7f, true) }
                    val schritt = max(1, h.werte.size / 150)
                    val idx = ArrayList<Int>()
                    var k = 0
                    while (k < h.werte.size) { idx += k; k += schritt }
                    if (idx.last() != h.werte.size - 1) idx += h.werte.size - 1
                    val pts = ArrayList<Float>()
                    for (j in idx) {
                        pts += cx + (j.toFloat() / (h.werte.size - 1).toFloat()) * cb
                        pts += py(h.werte[j])
                    }
                    l.pfad(pts, false, null, ExportFarbe.BLAU, 1.1f)
                    if (heute != null) l.kreis(pts[pts.size - 2], pts[pts.size - 1], 2.2f, ExportFarbe.AMBER)
                    l.text(cx - 3f, py(h.werte.max()) - 3f, mal(h.werte.max()), 6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    l.text(cx - 3f, py(h.werte.min()) - 5f, mal(h.werte.min()), 6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    if (h.von.isNotBlank()) l.text(x + 8f, y + 84f, h.von, 7f, ExportFarbe.GRAU)
                    if (h.bis.isNotBlank()) l.text(x + breite - 8f, y + 84f, h.bis, 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    // Kuerzere Zeitraeume als eine Zeile je Zeitraum
                    h.zeitraeume.forEachIndexed { n, z ->
                        val rang = rangKurz(z.rang)
                        val text = b.t(if (rang != null) "hist.fenster" else "hist.fenster.ohne", b.t("hist.jahre", z.jahre.toString()), mal(z.median), mal(z.unten), mal(z.oben), rang.orEmpty())
                        l.text(x + 8f, y + 95f + n * 8.6f, text, 7f, ExportFarbe.GRAU)
                    }
                }
            }
        }
        b.notiz(b.t("hist.hinweis"))
        for (h in liste) {
            val heute = h.heute
            val med = h.median
            val kapitel = h.kapitelWert
            if (heute != null && kapitel != null) b.notiz(b.t("hist.andere", b.t("hist." + h.art), ExportFormat.zahl(kapitel, if (h.art == "KGV") 2 else 1, de)))
            if (heute != null && med != null && med > 0.0 && (heute > 2.5 * med || heute < 0.4 * med)) {
                b.notiz(b.t("hist.abweichung", b.t("hist." + h.art), ExportFormat.zahl(heute, if (h.art == "KGV") 2 else 1, de), ExportFormat.zahl(med, if (h.art == "KGV") 2 else 1, de)))
            }
        }
    }

    // ---- Ereignisse ohne Zahl

    private fun ereignisse(b: Bau) {
        val liste = b.d.szenarien?.ereignisse.orEmpty()
        if (liste.isEmpty()) return
        b.unter(b.t("sz.ereignisse"))
        b.notiz(b.t("sz.ereignisHinweis"))
        for (e in liste) {
            val detail = ExportSchrift.umbrechen(ExportSchrift.bereinigen(e.detail), 7.4f, false, INNEN - 20f)
            val h = 13f + detail.size * 9.5f
            b.block(h) { l, y ->
                l.text(RAND, y, e.name, 8.4f)
                l.text(BREITE - RAND, y, b.t(if (e.betroffen) "sz.betroffen" else "sz.keinBezug"), 8.2f, if (e.betroffen) ExportFarbe.AMBER else ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                detail.forEachIndexed { i, s -> l.text(RAND, y + 12f + i * 9.5f, s, 7.4f, ExportFarbe.GRAU) }
            }
        }
    }

    // ---- Nachrichten

    private fun nachrichten(b: Bau) {
        val d = b.d
        // [0.82] Ueberschrift, Hinweise und die Meldungen stehen zusammen: eine kurze Liste ganz, eine lange mit den ersten zwei Meldungen
        val hs = nachrichtHoehen(d.nachrichten.take(12))
        b.platz(110f + (if (hs.sum() <= SeitenRegeln.LISTE_ZUSAMMEN) hs.sum() else hs.take(SeitenRegeln.MIN_ZEILEN).sum()))
        b.kapitel(b.t("kap.nachrichten"))
        b.notiz(b.t("news.hinweis"))
        if (d.nachrichten.isEmpty()) { b.absatz(b.t("news.keine")); return }
        if (d.nachrichtenGesamt > 0) b.notiz(b.t("news.gefiltert", d.nachrichten.size.toString(), d.nachrichtenGesamt.toString()))
        nachrichtListe(b, d.nachrichten.take(12))
    }

    // ---- Kapitel ohne Daten

    private fun luecken(b: Bau) {
        val liste = b.d.luecken
        if (liste.isEmpty()) return
        b.kapitel(b.t("kap.luecken"))
        b.notiz(b.t("lk.intro"))
        b.absatzListe(liste.map { (_, text) -> "• " + text }, 8.4f)
    }

    // ---- Begriffe

    // Die Erklaerung "nach Rueckkaeufen ist das Eigenkapital klein" nur, wenn es stimmt: Eigenkapitalquote unter 30 % und Rueckkaeufe im juengsten Jahr
    internal fun rueckkaufErklaerung(d: ExportDaten): Boolean {
        val quote = waage(d)?.eigen ?: return false
        val rueck = d.jahre.lastOrNull { it.rueckkauf != null }?.rueckkauf ?: return false
        return quote < 0.30 && rueck > 0.0
    }

    private fun glossar(b: Bau) {
        val d = b.d
        val m = d.multiplikatoren
        val namen = d.modelle.joinToString(" ") { it.modell }.lowercase()
        val ids = ArrayList<String>()
        if (m?.kgv != null || m?.kgvErwartet != null || d.historie.any { it.art == "KGV" }) ids += "KGV"
        if (m?.kbv != null || d.historie.any { it.art == "KBV" }) ids += "KBV"
        if (m?.kuv != null || d.historie.any { it.art == "KUV" }) ids += "KUV"
        if (m?.evEbitda != null || d.historie.any { it.art == "EV_EBITDA" }) ids += "EV_EBITDA"
        if (eingepreist(d) != null || namen.contains("dcf")) ids += "DCF"
        if (namen.contains("graham")) ids += "Graham"
        if (namen.contains("lynch")) { ids += "Lynch"; ids += "PEGY" }
        if (namen.contains("ev/ebit")) ids += "EV_EBIT"
        if (namen.contains("ertragswert") || namen.contains("earnings power")) ids += "Ertragswert"
        if (namen.contains("dcf")) { ids += "Diskontsatz"; ids += "Dauerwachstum" }
        if (namen.contains("residual")) ids += "Residual"
        if (namen.contains("gordon")) ids += "Gordon"
        if (d.urteil != null) { ids += "Sicherheitsmarge"; ids += "Waage" }
        // Begriffe der Waage und der Karten, die sonst unerklaert stehen
        val waageTexte = d.waage?.punkte.orEmpty().joinToString(" ") { it.text }.lowercase()
        if (waageTexte.contains("beneish")) ids += "Beneish"
        if (waageTexte.contains("eigenkapitalrendite") || waageTexte.contains("return on equity") || FinanzAnalyse084.dupont(d.jahre).isNotEmpty()) ids += "Eigenkapitalrendite"
        if (eingepreist(d) != null) ids += "Eingepreist"
        if (waageTexte.contains("insider-trend") || waageTexte.contains("insider trend")) ids += "InsiderTrend"
        if (waageTexte.contains("kongress") || waageTexte.contains("congress")) ids += "Kongress"
        if (d.piotroski != null) ids += "Piotroski"
        if (d.altman != null) ids += "Altman"
        if (waage(d) != null) ids += "Bilanz"
        if (d.szenarien?.beta != null) ids += "Beta"
        if (d.markt?.vix != null) ids += "VIX"
        if (d.dividende?.quote != null) ids += "Ausschuettung"
        if (d.dividende?.naechsterExTag != null) ids += "Ex"
        if (ids.isEmpty()) return
        b.kapitel(b.t("kap.glossar"))
        fun p(v: Double) = ExportFormat.prozent(v, 0, b.de)
        for (id in ids) b.absatz(
            when (id) {
                "Eigenkapitalrendite" -> b.t("gl.Eigenkapitalrendite") + (if (rueckkaufErklaerung(d)) " " + b.t("gl.EigenkapitalrenditeRueckkauf") else "")
                "Lynch" -> b.t("gl.Lynch", p(Bewertungsmodelle.LYNCH_WACHSTUM_MAX), p(Bewertungsmodelle.WACHSTUM_MAX))
                "Gordon" -> b.t("gl.Gordon", p(Bewertungsmodelle.GORDON_WACHSTUM_MAX))
                "Graham" -> b.t("gl.Graham", ExportFormat.zahl(Bewertungsmodelle.ANLEIHE_AUFSCHLAG, 0, b.de))
                else -> b.t("gl." + id)
            },
            8.2f,
        )
    }

    // ---- Quellenverzeichnis

    private fun quellenKapitel(b: Bau) {
        // Das Verzeichnis bleibt auf einer Seite, wenn es auf eine passt (sonst beginnt das Kapitel auf der naechsten)
        class Q(val z0: List<String>, val z: List<String>, val h: Float)
        val zeilenQ = b.d.quellen.map { (name0, lizenz0) ->
            val name = name0 + ExportHilfen.quelleKlartext(name0, b.de)
            val lizenz = ExportHilfen.lizenzKlartext(lizenz0, b.de)
            val z0 = ExportSchrift.umbrechen(ExportSchrift.bereinigen(name), 8.4f, true, 158f)
            val z = ExportSchrift.umbrechen(ExportSchrift.bereinigen(lizenz), 8f, false, INNEN - 170f)
            Q(z0, z, max(max(1, z.size) * 10.6f, z0.size * 10.8f) + 4f)
        }
        val gesamt = 40f + zeilenQ.sumOf { it.h.toDouble() }.toFloat() + 6f + 50f
        if (gesamt < FUSS_OBEN - 6f - RAND) b.platz(gesamt)
        b.kapitel(b.t("kap.quellen"))
        for (q in zeilenQ) {
            b.block(q.h) { l, y ->
                q.z0.forEachIndexed { i, s -> l.text(RAND, y + i * 10.8f, s, 8.4f, ExportFarbe.TEXT, true) }
                q.z.forEachIndexed { i, s -> l.text(RAND + 165f, y + i * 10.6f, s, 8f, ExportFarbe.NOTIZ) }
            }
        }
        b.y += 6f
        b.absatz(b.t("quellen.hinweis"), 7.8f, ExportFarbe.NOTIZ)
        b.absatz(b.t("quellen.abruf", datumTeil(b.d.stand)), 7.8f, ExportFarbe.NOTIZ)
    }
}
