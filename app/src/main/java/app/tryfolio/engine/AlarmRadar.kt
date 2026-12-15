package app.tryfolio.engine

import app.tryfolio.market.IpoKalender
import kotlin.math.abs

// Radar der Merkliste: der Sigma-Alarm fuer jeden Wert der Merkliste, der keinen eigenen hat, einmal je Wert und Handelstag.
// Erst die Prozentschwelle am Kurs (kostet nichts), nur fuer die Treffer holt die App die Kerzen fuer die uebliche Schwankung.
object AlarmRadar {
    // Hoechstens so viele Werte je Lauf holen Kerzen
    const val MAX_ABRUFE = 12

    class Kandidat(val symbol: String, val name: String, val aenderungPct: Double, val kurs: Double)

    class Treffer(val symbol: String, val name: String, val aenderungPct: Double, val vielfaches: Double, val kurs: Double)

    // Kandidaten, die die Prozentschwelle erreichen, die staerksten zuerst, hoechstens MAX_ABRUFE
    fun vorfilter(kandidaten: List<Kandidat>, stufe: SigmaAlarm.Stufe): List<Kandidat> =
        kandidaten.filter { abs(it.aenderungPct) >= stufe.prozent }.sortedByDescending { abs(it.aenderungPct) }.take(MAX_ABRUFE)

    // Treffer, wenn auch das Vielfache der ueblichen Schwankung erreicht ist
    fun treffer(k: Kandidat, streuung: Double?, stufe: SigmaAlarm.Stufe): Treffer? =
        if (SigmaAlarm.ausgeloest(k.aenderungPct, streuung, stufe.prozent, stufe.sigma))
            Treffer(k.symbol, k.name, k.aenderungPct, SigmaAlarm.vielfaches(k.aenderungPct, streuung!!), k.kurs)
        else null

    // Mehrere Treffer in einem Lauf (zum Beispiel kurz nach der Eroeffnung) gehen als eine Mitteilung hinaus
    fun buendeln(anzahl: Int, buendel: Boolean): Boolean = buendel && anzahl >= 2
}

// Erinnerungen an Boersengaenge und Makrotermine am Tag, zur gewaehlten Uhrzeit. Reine Auswahl; die Abrufe macht AppState.
object TerminErinnerungen {
    // Boersengaenge erst ab dieser Groesse (Dollar), damit kleine Angebote nicht jeden Tag melden
    const val IPO_MIN_VOLUMEN = 100_000_000.0

    class Ipo(val schluessel: String, val angebot: IpoKalender.Angebot)

    // Preisfestsetzungen von heute: kein Mantelunternehmen, mit Kuerzel und Volumen ab IPO_MIN_VOLUMEN, noch nicht gemeldet.
    fun ipos(angebote: List<IpoKalender.Angebot>, heute: Long, minute: Int, e: AlarmEinstellung): List<Ipo> {
        if (!e.ipoErinnerung || minute < e.erinnerungMin) return emptyList()
        return angebote.filter { a ->
            a.status == IpoKalender.Status.PREIS && a.tag == heute && !a.spac && a.symbol != null &&
                (a.volumen ?: ((a.aktien ?: 0L) * (a.preisZahl ?: 0.0))) >= IPO_MIN_VOLUMEN
        }.map { Ipo("ipo|${it.deal}|$heute", it) }.filter { it.schluessel !in e.erinnert }
    }

    class Makro(val schluessel: String, val art: TradeCalendar.MakroArt, val zeitpunkt: Long?)

    // Zinsentscheide und Inflationszahl von heute, solange der Termin nicht vorbei ist
    fun makro(termine: List<TradeCalendar.Makro>, heute: java.time.LocalDate, jetzt: Long, minute: Int, e: AlarmEinstellung): List<Makro> {
        if (!e.makroErinnerung || minute < e.erinnerungMin) return emptyList()
        return termine.filter { it.datum == heute }.map { Makro("makro|${it.art}|$heute", it.art, app.tryfolio.market.NasdaqKalender.zeitpunkt(it.termin)) }
            .filter { it.schluessel !in e.erinnert && (it.zeitpunkt == null || it.zeitpunkt > jetzt) }
    }
}
