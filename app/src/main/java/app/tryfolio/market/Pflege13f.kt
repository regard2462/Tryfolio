package app.tryfolio.market

// [0.81] Bestaende (13F) bei der SEC holen: eine Rechenregel fuer die Suche nach Fonds (neu) und die Pflege der mitgelieferten
// Fonds (aktualisieren). Die Auswertung der Meldung steht in Edgar13f (tabelle, quartalGekappt, kappung); tools/sec/investoren_holen.py
// rechnet gleich (Test mit einer Probe-Meldung). Alle Abrufe laufen ueber holen (AppState: SEC-Kennung, Quellen-Verwaltung,
// Pausen nach 429), in Abstaenden von mindestens Datenstand13f.MIN_ABSTAND_MS. Ohne Netz oder bei einer Ablehnung (403, 429) bricht der
// Lauf ab.
class Pflege13f(
    private val holen: suspend (url: String, max: Int) -> Daten.Abruf,
    private val kuerzel: (String) -> String?,
    private val warten: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val jetzt: () -> Long = { System.currentTimeMillis() },
    // Gemeinsamer Takt aller Abrufe dieser Art (Suche und Pflege laufen nie schneller als zwei Abrufe je Sekunde)
    private val takt: app.tryfolio.engine.Datenstand13f.Takt = app.tryfolio.engine.Datenstand13f.Takt(),
) {
    enum class Lage { OK, KEIN_NETZ, GESPERRT, FEHLER }

    sealed class Ergebnis {
        // Neuer Stand des Anlegers
        class Neu(val investor: Investoren.Investor) : Ergebnis()
        // Nichts Neueres bei der SEC (oder keine lesbare Tabelle): Stand bleibt
        object Aktuell : Ergebnis()
        // Abruf misslungen; bei KEIN_NETZ und GESPERRT soll der Lauf enden
        class Misslungen(val lage: Lage) : Ergebnis()
    }

    @Volatile var abrufe = 0
        private set

    // Lage nach dem letzten Abruf (GESPERRT bleibt, bis ein neuer Lauf beginnt)
    @Volatile var lage = Lage.OK
        private set

    private suspend fun text(url: String, max: Int): String? {
        takt.naechster(jetzt()).let { if (it > 0) warten(it) }
        abrufe++
        val a = runCatching { holen(url, max) }.getOrNull() ?: Daten.Abruf(0, null)
        when {
            a.code == 403 || a.code == 429 -> lage = Lage.GESPERRT
            a.code == 0 -> lage = Lage.KEIN_NETZ
            a.code !in 200..299 -> if (lage == Lage.OK) lage = Lage.FEHLER
        }
        return if (a.code in 200..299) a.text else null
    }

    private fun misslungen(): Ergebnis = Ergebnis.Misslungen(if (lage == Lage.OK) Lage.FEHLER else lage)

    // Tabelle einer Meldung; null bei Abruffehler, leere Liste ohne Positionen (Platzhalterzeile).
    private suspend fun tabelle(cik: String, m: Edgar13f.Meldung, referenz: List<Investoren.Position>): List<Investoren.Position>? {
        val index = text(SecInsider.verzeichnisAdresse(cik, m.accession), 1_000_000) ?: return null
        val datei = Edgar13f.tabellenDatei(index) ?: return null
        val xml = text(SecInsider.archivAdresse(cik, m.accession, datei), 16_000_000) ?: return null
        return Edgar13f.tabelle(xml, m.stichtag, kuerzel, referenz)
    }

    // [0.88 Welle 1] Berichtigungen 13F-HR/A zum selben Stichtag, eingereicht nach der ersten Meldung (hoechstens drei, aelteste zuerst):
    // Jede wird einmal kurz gelesen (Hauptdokument, eine Anfrage), bei NEW HOLDINGS auch die Tabelle. Ergebnis: die Positionen mit den
    // nachgemeldeten und der Tag der letzten verarbeiteten Berichtigung (sonst der Tag der ersten Meldung). Bei einem Fehler endet das Lesen,
    // der Tag bleibt dann der der ersten Meldung und die Berichtigung wird beim naechsten Lauf erneut versucht.
    private suspend fun mitNachtraegen(
        cik: String, m: Edgar13f.Meldung, alle: List<Edgar13f.Meldung>, voll: List<Investoren.Position>,
    ): Pair<List<Investoren.Position>, String> {
        var positionen = voll
        var tag = m.eingang
        for (n in alle.filter { it.stichtag == m.stichtag && it.eingang >= m.eingang }.take(3)) {
            val kopf = text(SecInsider.archivAdresse(cik, n.accession, "primary_doc.xml"), 400_000) ?: break
            if (Edgar13f.nachtragsArt(kopf) == "NEW HOLDINGS") {
                val zusatz = tabelle(cik, n, positionen) ?: break
                positionen = Edgar13f.mitNachtrag(positionen, zusatz)
            }
            tag = maxOf(tag, n.eingang)
        }
        return positionen to tag
    }

    // Erneuert einen Anleger: die juengste Meldung der SEC, wenn sie neuer ist als der gespeicherte Stand (Stichtag oder spaeter
    // eingereicht). Es bleiben zwei Quartale (neu und bisher juengstes); bei gekappten Anlegern traegt das Vorquartal dazu die
    // Positionen, die im neuen Quartal unter den groessten stehen.
    suspend fun aktualisieren(bisher: Investoren.Investor): Ergebnis {
        if (bisher.id in Edgar13f.GESCHUETZT) return Ergebnis.Aktuell
        lage = Lage.OK
        val subs = text(Investoren.secAdresse(bisher.cik), 4_000_000) ?: return misslungen()
        val liste = Edgar13f.meldungen(subs)
        val neu = liste.firstOrNull() ?: return Ergebnis.Aktuell
        val berichtigungen = Edgar13f.nachtraege(subs)
        // Eine Berichtigung nach der ersten Meldung zaehlt wie eine neuere Meldung (der Stand merkt sich den Tag der letzten gelesenen)
        val spaetester = berichtigungen.filter { it.stichtag == neu.stichtag && it.eingang >= neu.eingang }.maxOfOrNull { it.eingang } ?: neu.eingang
        val alt = bisher.quartale
        val a0 = alt.firstOrNull()
        if (a0 != null) {
            if (neu.stichtag < a0.stichtag) return Ergebnis.Aktuell
            if (neu.stichtag == a0.stichtag && maxOf(neu.eingang, spaetester) <= a0.eingereicht) return Ergebnis.Aktuell
        }
        val grenze = Edgar13f.kappung(bisher.id)
        val gleich = a0 != null && neu.stichtag == a0.stichtag
        val bezug = if (a0 == null) emptyList() else if (gleich && alt.size > 1) alt[1].positionen else a0.positionen
        val erste = tabelle(bisher.cik, neu, bezug) ?: return misslungen()
        if (erste.isEmpty()) return Ergebnis.Aktuell
        val (voll, eingegangen) = mitNachtraegen(bisher.cik, neu, berichtigungen, erste)
        val quartal = Edgar13f.quartalGekappt(neu.stichtag, eingegangen, voll, grenze)
        val rest: List<Investoren.Quartal> = when {
            a0 == null -> emptyList()
            gleich -> alt.drop(1).take(1)
            else -> listOf(vorquartal(bisher, a0, alt.getOrNull(1), quartal, voll.size > grenze, liste, grenze))
        }
        return Ergebnis.Neu(bisher.copy(quartale = listOf(quartal) + rest))
    }

    // Vorquartal eines gekappten Anlegers: die gespeicherte Liste plus die Positionen aus der Meldung des Vorquartals, die im neuen
    // Quartal unter den groessten stehen (sonst stuende jede als neu da).
    private suspend fun vorquartal(
        inv: Investoren.Investor, a0: Investoren.Quartal, a1: Investoren.Quartal?, neu: Investoren.Quartal, gekappt: Boolean,
        liste: List<Edgar13f.Meldung>, grenze: Int,
    ): Investoren.Quartal {
        if (!gekappt) return a0
        val gesucht = neu.positionen.mapTo(HashSet()) { it.cusip + it.art }
        val da = a0.positionen.mapTo(HashSet()) { it.cusip + it.art }
        if (gesucht.all { it in da } || a0.positionen.size < grenze) return a0
        val m = liste.firstOrNull { it.stichtag == a0.stichtag } ?: return a0
        val vv = tabelle(inv.cik, m, (a1 ?: a0).positionen) ?: return a0
        val extra = vv.drop(grenze).filter { it.cusip + it.art in gesucht }
        return a0.copy(positionen = vv.take(grenze) + extra)
    }

    // Suche nach einem Melder ohne gespeicherten Stand: die beiden juengsten Meldungen, aelteste zuerst gelesen (ihre Liste ist der
    // Bezug fuer die Erkennung von Tausend-Dollar-Werten der neueren). Null bei Abruffehler oder ohne lesbare Tabelle.
    suspend fun neu(cik: String, nameVorgabe: String): Investoren.Investor? {
        lage = Lage.OK
        val subs = text(Investoren.secAdresse(cik), 4_000_000) ?: return null
        val liste = Edgar13f.meldungen(subs).take(2)
        if (liste.isEmpty()) return null
        val berichtigungen = Edgar13f.nachtraege(subs)
        val grenze = Edgar13f.kappung(Edgar13f.id(cik))
        var bezug: List<Investoren.Position> = emptyList()
        val quartale = ArrayList<Investoren.Quartal>()
        for ((i, m) in liste.withIndex().reversed()) {
            val erste = tabelle(cik, m, bezug)
            if (erste.isNullOrEmpty()) { if (i == 0) return null else continue }
            val (voll, eingegangen) = mitNachtraegen(cik, m, berichtigungen, erste)
            val q = Edgar13f.quartalGekappt(m.stichtag, eingegangen, voll, grenze)
            quartale.add(0, q)
            bezug = q.positionen
        }
        if (quartale.isEmpty()) return null
        return Edgar13f.investor(Edgar13f.lesbar(Edgar13f.name(subs) ?: nameVorgabe), cik, quartale)
    }
}
