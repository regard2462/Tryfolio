package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// [0912, IDEEN-088 Punkt 1] Verwaesserung durch Vertraege, die neue Aktien nach sich ziehen koennen, aus Meldungen und Berichten bei der SEC:
//  - ATM-Programm ("at the market", Sales Agreement, Equity Distribution Agreement) in 424B5, 8-K und dem Bericht der Firma
//  - Wandelanleihen und Warrants mit variablem Wandlungspreis (Abschlag auf Kurse der letzten Tage) im Anhang von 10-Q und 10-K
//  - genehmigte gegen ausstehende Aktien (XBRL CommonStockSharesAuthorized und CommonStockSharesOutstanding aus den companyfacts)
//    und ein Antrag auf mehr genehmigte Aktien (DEF 14A)
// Reine Textregeln und Rechnung ohne Netz. Die Regeln brauchen jeweils mehrere Merkmale im selben Satz oder Umfeld, damit Buchhaltungs-
// Vokabular ("conversion price" in jeder Wandelanleihe, "market" in jedem Bericht) allein nichts meldet. Treffer sind Hinweise aus dem
// Wortlaut, kein Befund: Der Text eines Berichts kann ein beendetes Programm nennen.
object VerwaesserungText {

    // [0.90] Begriffe, die genehmigt() aus den companyfacts liest (FaktenFilter)
    val BEGRIFFE: Set<String> = setOf("CommonStockSharesAuthorized", "CommonStockSharesOutstanding", "EntityCommonStockSharesOutstanding")

    // Bitmaske der Funde
    const val ATM = 1
    const val WANDEL = 2
    const val GENEHMIGT = 4
    const val ERHOEHUNG = 8

    // Nur im gelesenen Dokument (nie in der Maske der Vertraege): der Text meldet das ATM-Programm als beendet
    const val BEENDET = 16

    // Anteil der genehmigten Aktien, ab dem der Fund gilt (ausgegeben durch genehmigt)
    const val GENEHMIGT_AB = 0.90

    // ------------------------------------------------------------ Text

    // Text in einer Zeile mit geraden Anfuehrungszeichen und Bindestrichen, Kleinschreibung (die Regeln sind klein geschrieben)
    internal fun glatt(text: String): String = text.lowercase()
        .replace(Regex("[\\u2010-\\u2015\\u2212]"), "-").replace(Regex("[\\u201C\\u201D\\u201E\\u00AB\\u00BB]"), "\"").replace(Regex("[\\u2018\\u2019]"), "'")
        .replace(Char(0xA0), ' ').replace(Regex("\\s+"), " ")
        // Punkte in Abkuerzungen und Anfangsbuchstaben ("Co.,", "H.C. Wainwright", "U.S.") enden keinen Satz; die Regeln suchen innerhalb eines Satzes
        .replace(Regex("\\b(co|inc|corp|ltd|llc|lp|no|nos)\\."), "\$1").replace(Regex("\\b([a-z])\\.(?=[ a-z])"), "\$1")

    private const val IM_MARKT = "at[- ]the[- ]market"
    private const val VERTRAG = "(?:sales|equity distribution|open market sale|controlled equity offering|at market issuance sales|equity offering sales|capital on demand(?:\\(tm\\))? sales|sales agency|equity sales|at-the-market issuance sales)(?: agency)? agreement"

    // Luecke innerhalb eines Satzes: kein Punkt, ausser in Zahlen ("$0.00001 per share" steht oft zwischen Programm und Vertrag)
    private const val LUECKE = "(?:[^.]|\\.(?=\\d))"

    private val ATM_MIT_VERTRAG = Regex("$IM_MARKT$LUECKE{0,400}$VERTRAG|$VERTRAG$LUECKE{0,400}$IM_MARKT")
    private val ATM_ABKUERZUNG = Regex("\\batm (?:program|offering|facility|agreement|sales agreement|equity program)\\b")
    private val ATM_VERTRAG_ALLEIN = Regex("\\b(?:open market sale agreement|equity distribution agreement|controlled equity offering(?:\\(sm\\))? sales agreement)\\b")
    private val ATM_VERKAUFSSTELLE = Regex("$IM_MARKT (?:offering|offerings|issuance|program)$LUECKE{0,300}(?:sales agent|placement agent|agent)")
    // Titelseite einer Prospektergaenzung: der Betrag steht vor der Aktiengattung ("Up to $8,000,000 Common Stock"); ein Kreditrahmen in einer 8-K zaehlt nicht
    private val KREDIT = Regex("credit|revolv|loan|borrow|drawn")
    private val BETRAG_TITEL = Regex("up to (?:an aggregate (?:offering price|amount) of )?\\$\\s?([\\d.,]+)\\s*(million|billion)?\\s*(?:of )?(?:our )?(?:shares of )?(?:common stock|ordinary shares|american depositary|class a)")
    private val BETRAG = Regex("up to (?:an aggregate (?:offering price|amount) of )?\\$\\s?([\\d.,]+)\\s*(million|billion)?")

    // ATM-Programm im Text einer Einreichung. betrag: Hoechstbetrag in Dollar, wenn genannt (null sonst). Gesucht wird in den ersten
    // 60 000 Zeichen (bei 424B5 und 8-K steht es auf der Titelseite oder im ersten Abschnitt, im Bericht in Liquiditaet und Anhang).
    class Atm(val betrag: Double?)

    fun atm(text: String): Atm? {
        val t = glatt(text.take(1_500_000))
        // Ein Satz, der "at the market" und einen Vertragsnamen verbindet, oder ein Vertragsname, der nur fuer ATM-Programme steht,
        // oder die Abkuerzung ATM mit Programm; ein bloßes "at the market" (etwa "Aufträge zum Marktpreis") zaehlt nicht
        val treffer = ATM_MIT_VERTRAG.find(t) ?: ATM_ABKUERZUNG.find(t) ?: ATM_VERTRAG_ALLEIN.find(t) ?: ATM_VERKAUFSSTELLE.find(t) ?: return null
        // Boersenhandel mit eigenen Aktien einer Bank oder Kurs "am Markt" ohne Verkauf neuer Aktien: Der Treffer braucht Aktien in der Naehe
        val umfeld = t.substring(maxOf(0, treffer.range.first - 600), minOf(t.length, treffer.range.last + 1200))
        if (!Regex("\\b(?:shares|common stock|ordinary shares|american depositary|ads)\\b").containsMatchIn(umfeld)) return null
        val b = BETRAG.find(umfeld)?.let { m ->
            // Ein Kreditrahmen ("up to $20 million may be drawn under the credit facility") ist kein Programm ueber neue Aktien
            if (KREDIT.containsMatchIn(umfeld.substring(m.range.last + 1).take(100))) return@let null
            val zahl = m.groupValues[1].trimEnd('.', ',').replace(",", "").toDoubleOrNull() ?: return@let null
            zahl * when (m.groupValues[2]) { "million" -> 1e6; "billion" -> 1e9; else -> 1.0 }
        }?.takeIf { it >= 1_000_000.0 }
        // Prospektergaenzung: der Hoechstbetrag steht auf der Titelseite ("Up to $5,000,000 Common Stock"), weit vor der Stelle des Vertrags
        ?: if (treffer.range.first < 12_000) BETRAG_TITEL.find(t.take(3_000))?.let { m ->
            val zahl = m.groupValues[1].trimEnd('.', ',').replace(",", "").toDoubleOrNull() ?: return@let null
            zahl * when (m.groupValues[2]) { "million" -> 1e6; "billion" -> 1e9; else -> 1.0 }
        }?.takeIf { it >= 1_000_000.0 } else null
        return Atm(b)
    }

    // ------------------------------------------------------------ Beendetes ATM-Programm
    // Beendigung steht in der 8-K (Item 1.02), im Bericht oder in einer Prospektergaenzung als Aussage in der Vergangenheit ("terminated the
    // Sales Agreement"). Vertragsklauseln ("may be terminated by either party", "until terminated") und Verneinungen zaehlen nicht, ebenso
    // nicht der Ersatz durch einen neuen Vertrag in derselben Meldung.
    private val BEENDET_VERB = Regex(
        "\\b(?:we|us|company|parties|issuer|registrant|agent|(?:[a-z.&,-]+ ){1,4}(?:and|&) (?:[a-z.&,-]+ ){0,3}[a-z.&,-]+) (?:have |has |had |hereby |mutually |each |both |voluntarily |also |subsequently |then )*terminated\\b" +
            "|\\b(?:was|were|been|hereby|now) (?:mutually |voluntarily |effectively |subsequently |duly )?terminated\\b" +
            "|\\b(?:delivered|gave|provided|sent|issued|received) (?:\\w+ ){0,3}notice of (?:its |our |their |the )?termination\\b" +
            "|\\b(?:are|is) no longer (?:offering|selling|issuing|able to (?:offer|sell))\\b",
    )
    private val BEENDET_VERNEINT = Regex("\\b(?:not|never|no|neither|nor|unless|until|if|once|upon|whether) (?:\\w+ ){0,4}$")
    private val BEENDET_ERSATZ = Regex("\\b(?:replac\\w+|supersed\\w+|in lieu|in place of|amended and restated|new (?:sales|equity distribution|at[- ]the[- ]market|open market|controlled equity|atm)|simultaneously|concurrently|successor)\\b")
    private val ATM_BEZUG = Regex("sales agreement|equity distribution|at[- ]the[- ]market|\\batm\\b|open market sale|controlled equity|sales agency|equity offering|offering agreement")

    // streng: der Text muss auch sonst ein ATM-Programm nennen (Bericht, Prospektergaenzung). Eine 8-K mit Item 1.02 steht fuer sich:
    // der Satz nennt den Vertrag, Aktien oder ein Verkaufsstelle muessen im Text vorkommen.
    fun atmBeendet(text: String, streng: Boolean = true): Boolean {
        val t = glatt(text.take(6_000_000))
        if (streng && atm(t) == null) return false
        if (!streng && !Regex("\\b(?:shares|common stock|ordinary shares|sales agent|placement agent|agent)\\b").containsMatchIn(t)) return false
        for ((n, m) in BEENDET_VERB.findAllSparsam(t).withIndex()) {
            if (n >= 40) break
            val r = satzUm(t, m.range.first)
            val satz = t.substring(r.first, minOf(t.length, r.last + 1))
            if (!ATM_BEZUG.containsMatchIn(satz)) continue
            // Verneinung oder Bedingung unmittelbar vor dem Verb ("has not terminated", "if the agreement is terminated")
            val vor = t.substring(maxOf(r.first, m.range.first - 40), m.range.first + m.value.indexOf("terminated").coerceAtLeast(0))
            if (BEENDET_VERNEINT.containsMatchIn(vor) || Regex("\\b(?:be|may|can|shall|will|would|could) (?:\\w+ ){0,2}$").containsMatchIn(vor)) continue
            val naechster = t.indexOf(". ", r.last + 1).let { e -> if (e < 0) t.length else minOf(t.length, e + 1) }
            if (BEENDET_ERSATZ.containsMatchIn(t.substring(r.first, maxOf(naechster, r.last + 1)))) continue
            return true
        }
        return false
    }

    // Wandelanleihen oder Warrants mit variablem Preis: der Satz nennt eine Wandlung oder Ausuebung und einen Preis, der aus Kursen der
    // letzten Tage mit Abschlag folgt, oder ausdruecklich einen variablen Wandlungspreis oder Full-Ratchet-Schutz bei Warrants.
    private val VARIABEL_AUSDRUECKLICH = Regex("\\bvariable (?:conversion|exercise) (?:price|rate)\\b|\\bfull[- ]ratchet\\b[^.]{0,200}(?:warrant|convertible|conversion)|(?:warrant|convertible)[^.]{0,200}\\bfull[- ]ratchet\\b")
    private val NUR_BEISPIEL = Regex("\\b(?:may|could|would|might) (?:also )?(?:be|become) convertible\\b|\\bnon-convertible\\b")
    private val ABSCHLAG = Regex("\\bdiscount\\b[^.]{0,60}\\b(?:to|of|from)\\b[^.]{0,40}\\b(?:lowest|volume[- ]weighted|vwap|average|closing|trading price|market price)|\\d{2,3}(?:\\.\\d+)?% of (?:the )?(?:lowest|average|volume[- ]weighted|vwap|closing|market|trading)")
    private val SCHULDTITEL = Regex("\\b(?:notes?|debentures?|preferred|convertible|warrants?)\\b")

    // Satz um die Stelle i: bis zum naechsten Punkt mit Leerzeichen davor und danach, hoechstens 500 Zeichen je Seite
    private fun satzUm(t: String, i: Int): IntRange {
        var von = maxOf(0, i - 500)
        val vp = t.lastIndexOf(". ", i)
        if (vp >= von) von = vp + 2
        var bis = minOf(t.length, i + 500)
        val np = t.indexOf(". ", i)
        if (np in 0 until bis) bis = np + 1
        return von until bis
    }

    fun variableWandlung(text: String): Boolean {
        val t = glatt(text.take(6_000_000))
        if (VARIABEL_AUSDRUECKLICH.containsMatchIn(t)) return true
        var i = t.indexOf("conver")
        while (i >= 0) {
            val r = satzUm(t, i)
            val s = t.substring(r.first, r.last + 1)
            if ((s.contains("price") || s.contains("rate")) && !NUR_BEISPIEL.containsMatchIn(s) && SCHULDTITEL.containsMatchIn(s) && ABSCHLAG.containsMatchIn(s)) return true
            i = t.indexOf("conver", maxOf(r.last + 1, i + 6))
        }
        return false
    }

    // Antrag auf mehr genehmigte Aktien in einer Einladung zur Hauptversammlung (DEF 14A, PRE 14A)
    private val ERHOEHUNG_ANTRAG = Regex(
        "(?:proposal|amend\\w*|vote)[^.]{0,300}\\bincrease (?:the )?(?:total |aggregate )?(?:number of )?(?:our )?(?:authorized|authorised)(?: number of)? shares(?: of (?:our )?common stock)?" +
            "|\\bincrease (?:the )?(?:total |aggregate )?(?:number of )?(?:our )?(?:authorized|authorised)(?: number of)? shares of (?:our )?common stock (?:from|by|to)\\b",
    )

    fun erhoehungGenehmigt(text: String): Boolean = ERHOEHUNG_ANTRAG.containsMatchIn(glatt(text))

    // ------------------------------------------------------------ Genehmigte gegen ausstehende Aktien (companyfacts)

    // anteil: ausgegebene durch genehmigte Aktien (0 bis 1); ende: Stichtag der Angabe
    class Genehmigt(val genehmigt: Double, val ausgegeben: Double, val anteil: Double, val ende: String)

    private val json = Json { ignoreUnknownKeys = true }

    private class P(val ende: String, val wert: Double, val konto: String, val eingang: String)

    private fun punkte(namensraum: JsonObject?, name: String): List<P> {
        val reihe = ((namensraum?.get(name) as? JsonObject)?.get("units") as? JsonObject)?.get("shares") as? JsonArray ?: return emptyList()
        return reihe.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val ende = (o["end"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.length >= 10 } ?: return@mapNotNull null
            val v = (o["val"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            P(ende, v, (o["accn"] as? JsonPrimitive)?.contentOrNull.orEmpty(), (o["filed"] as? JsonPrimitive)?.contentOrNull.orEmpty())
        }
    }

    // Juengste Bilanz, in der genehmigte und ausgegebene Aktien derselben Einreichung stehen. Ausgegeben: CommonStockSharesOutstanding,
    // sonst das Deckblatt (dei). Ein Anteil ueber 1,05 widerspricht sich (mehrere Gattungen, nur eine genannt) und gilt nicht. Stichtag
    // hoechstens 18 Monate vor heute (JJJJ-MM-TT).
    fun genehmigt(factsText: String, heute: String): Genehmigt? = runCatching {
        val facts = (json.parseToJsonElement(factsText) as? JsonObject)?.get("facts") as? JsonObject ?: return@runCatching null
        val gaap = facts["us-gaap"] as? JsonObject ?: return@runCatching null
        val dei = facts["dei"] as? JsonObject
        val genehmigt = punkte(gaap, "CommonStockSharesAuthorized")
        if (genehmigt.isEmpty()) return@runCatching null
        val aus = punkte(gaap, "CommonStockSharesOutstanding")
        val grenze = ExportRechnung.tage(heute)?.minus(548L)
        for (g in genehmigt.sortedWith(compareByDescending<P> { it.ende }.thenByDescending { it.eingang })) {
            if (grenze != null && (ExportRechnung.tage(g.ende) ?: 0L) < grenze) return@runCatching null
            val a = aus.firstOrNull { it.konto == g.konto && it.ende == g.ende }
                ?: punkte(dei, "EntityCommonStockSharesOutstanding").firstOrNull { it.konto == g.konto }
                ?: continue
            val anteil = a.wert / g.wert
            if (anteil > 1.05) return@runCatching null
            return@runCatching Genehmigt(g.wert, a.wert, anteil.coerceAtMost(1.0), g.ende)
        }
        null
    }.getOrNull()

    // ------------------------------------------------------------ Ergebnis

    // Funde einer Firma: maske (ATM, WANDEL, GENEHMIGT, ERHOEHUNG), Hoechstbetrag des ATM-Programms (0 unbekannt) und Anteil der
    // genehmigten Aktien (0 unbekannt)
    data class Vertraege(val maske: Int = 0, val atmBetrag: Double = 0.0, val genehmigtAnteil: Double = 0.0) {
        val leer: Boolean get() = maske == 0
    }

    fun vertraege(atm: Atm?, wandel: Boolean, genehmigt: Genehmigt?, erhoehung: Boolean): Vertraege {
        var m = 0
        if (atm != null) m = m or ATM
        if (wandel) m = m or WANDEL
        val voll = genehmigt != null && genehmigt.anteil >= GENEHMIGT_AB
        if (voll) m = m or GENEHMIGT
        // Ein Antrag auf mehr genehmigte Aktien zaehlt mit dem Stand der genehmigten Aktien, auch wenn er noch unter 90 % liegt
        if (erhoehung) m = m or ERHOEHUNG
        return Vertraege(m, atm?.betrag ?: 0.0, if (genehmigt != null && (voll || erhoehung)) genehmigt.anteil else 0.0)
    }
}
