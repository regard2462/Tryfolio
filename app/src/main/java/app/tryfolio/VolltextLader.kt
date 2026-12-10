package app.tryfolio

import app.tryfolio.data.PriceAlert
import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Volltextwecker
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneOffset

// Abruf fuer den Volltext-Wecker (market/Volltextwecker.kt): eine Anfrage an die Volltextsuche der SEC je Stichwort-Alarm, hoechstens
// einmal am Handelstag (AppState.alarmDaten ruft nur bei gemeldetAm != heute). null: heute nicht versucht (keine Kontaktangabe oder
// die SEC hat abgelehnt, 403 oder 429), dann bleibt der Alarm unveraendert und der naechste Takt versucht es erneut. Leer: abgefragt
// ohne Treffer oder ohne Antwort; der Alarm gilt fuer heute als geprueft, damit ein Fehler die SEC nicht alle halbe Stunde belastet.
private val volltextApi by lazy { MarketApi() }

internal suspend fun AppState.volltextTreffer(a: PriceAlert): List<Volltextwecker.Treffer>? {
    val wort = Volltextwecker.wort(a.art) ?: return emptyList()
    val kennung = SecInsider.kennung(settingsFlow.value.secKontakt) ?: return null
    if (AbrufAblage.gesperrt("q:sec")) return null
    val cik = sec.value?.geschaefte?.firstOrNull { it.k.equals(a.symbol, true) }?.c?.ifBlank { null }
        ?: runCatching { ipoCik(a.symbol) }.getOrNull()
        ?: return emptyList()
    val heute = LocalDate.now(ZoneOffset.UTC).toString()
    delay(150)
    val antwort = runCatching {
        volltextApi.anfrage(Volltextwecker.adresse(cik, wort, Volltextwecker.abTag(a), heute), mapOf("User-Agent" to kennung, "Accept" to "*/*"), max = 600_000)
    }.getOrNull() ?: return emptyList()
    if (antwort.code == 403 || antwort.code == 429) return null
    return if (antwort.ok) Volltextwecker.treffer(antwort.text.orEmpty()) else emptyList()
}
