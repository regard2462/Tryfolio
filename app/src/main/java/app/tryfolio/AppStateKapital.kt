package app.tryfolio

import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.Kapitalkosten
import app.tryfolio.engine.LaenderMarkt
import app.tryfolio.market.ohneAbbruch
import java.util.concurrent.ConcurrentHashMap

// [0.90] Abrufe fuer den zentralen Kostensatz (engine/Kapitalkosten.kt): sicherer Zins nach Handelswaehrung der Aktie und
// Aktienrisikopraemie. Wertpapierseite, Aktienfinder, Bericht und Bank-Ampel rufen dieselben Funktionen auf und rechnen deshalb mit
// demselben Satz. Zwischenspeicher im Arbeitsspeicher, sechs Stunden.
internal object KapitalCache {
    private const val GUELTIG_MS = 6 * 3_600_000L
    private val zinsen = ConcurrentHashMap<String, Pair<Long, Kapitalkosten.Zins>>()

    fun holen(code: String, jetzt: Long): Kapitalkosten.Zins? = zinsen[code]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second
    fun merken(code: String, z: Kapitalkosten.Zins, jetzt: Long) { zinsen[code] = jetzt to z }

    val damodaran: Damodaran.Datei? by lazy { runCatching { Damodaran.lesen(app.tryfolio.market.Daten.text(Damodaran.DATEI)) }.getOrNull() }
}

// Ergebnis fuer eine Aktie: sicherer Zins mit Quelle und Aktienrisikopraemie
internal class KapitalUmfeld(val zins: Kapitalkosten.Zins, val erp: Double)

// Land (Kuerzel alpha-2) einer Waehrung, fuer die FRED die OECD-Reihe der Zehnjaehrigen fuehrt; null sonst
internal fun fredLandFuerWaehrung(code: String): String? =
    LaenderMarkt.WAEHRUNG.entries.firstOrNull { it.value == code && it.key in LaenderMarkt.FRED_LAENDER }?.key

// Sicherer Zins in Prozent nach Handelswaehrung (Kapitalkosten.sichererZins): USD ^TNX, EUR Bundesanleihe (EZB), FRED-Laender die Reihe der
// Zehnjaehrigen, sonst der Einlagesatz der Einstellungen als Rueckfall. Ohne Netz oder Antwort ebenfalls der Rueckfall.
internal suspend fun AppState.sichererZinsFuer(handelsWaehrung: String): Kapitalkosten.Zins {
    val code = Kapitalkosten.waehrungsCode(handelsWaehrung)
    val jetzt = System.currentTimeMillis()
    KapitalCache.holen(code, jetzt)?.let { return it }
    val einstellung = riskFree * 100.0
    val lm = LaenderMarkt
    val tag = 24 * 3_600_000L
    val us = if (code == "USD") ohneAbbruch { market.kurseRoh(listOf("^TNX"))["^TNX"]?.price }.getOrNull() else null
    val euro = if (code == "EUR") runCatching {
        globusMarktText("ezb-rendite", lm.EZB_ADRESSE, tag, 400_000, lm::ezbKuerzen)?.let { lm.ezbLesen(it)["DE"]?.wert }
    }.getOrNull() else null
    // [0.90] Yen: erst das Finanzministerium (Tageswert), dann die OECD-Reihe bei FRED
    val amt = if (code == "JPY") runCatching {
        globusMarktText("mof-rendite", lm.MOF_ADRESSE, 6 * 3_600_000L, 100_000, lm::mofKuerzen)?.let { lm.mofLesen(it) }
            ?.takeIf { it.monat != null && it.monat >= java.time.YearMonth.now().minusMonths(2) }?.wert
    }.getOrNull() else null
    val land = amt ?: fredLandFuerWaehrung(code)?.let { a2 ->
        runCatching {
            globusMarktText("fred-$a2", lm.fredAdresse(a2, java.time.LocalDate.now().minusMonths(18)), tag, 200_000, lm::fredKuerzen)
                ?.let { lm.fredLesen(it) }
                ?.takeIf { it.monat != null && it.monat >= java.time.YearMonth.now().minusMonths(lm.FRED_MAX_MONATE) }?.wert
        }.getOrNull()
    }
    val z = Kapitalkosten.sichererZins(handelsWaehrung, Kapitalkosten.Zinsen(us, euro, land, einstellung, landAmtlich = amt != null))
    // Nur eine gelesene Quelle wird gemerkt: der Rueckfall wird beim naechsten Aufruf erneut versucht
    if (z.quelle != Kapitalkosten.ZinsQuelle.EINSTELLUNG) KapitalCache.merken(code, z, jetzt)
    return z
}

// Aktienrisikopraemie in Prozent nach der Wahl der Einstellungen: fest 5 % oder die zuletzt gelesene implizite Praemie (Damodaran)
internal fun AppState.erpWahl(): Double {
    val modus = if (settingsFlow.value.erpDamodaran) Kapitalkosten.ErpModus.DAMODARAN else Kapitalkosten.ErpModus.FEST
    return Kapitalkosten.erp(modus, KapitalCache.damodaran?.praemie?.letzte()?.second)
}

internal suspend fun AppState.kapitalUmfeld(handelsWaehrung: String): KapitalUmfeld = KapitalUmfeld(sichererZinsFuer(handelsWaehrung), erpWahl())

// Anteil der Ueberrendite im Residualeinkommen nach der Einstellung (0,8 / 0,9 / 1,0); sonst die Vorgabe
internal fun AppState.residualBleibt(): Double =
    (settingsFlow.value.residualBleibtProzent / 100.0).takeIf { it in listOf(0.8, 0.9, 1.0) } ?: app.tryfolio.engine.Bewertungsmodelle.RESIDUAL_BLEIBT

// [0.90] Zielrendite des Bazin-Preisdachs in Prozent nach der Einstellung (5 bis 8), sonst 6
internal fun AppState.bazinZiel(): Double =
    settingsFlow.value.bazinZielProzent.takeIf { it in 5..8 }?.toDouble() ?: app.tryfolio.engine.Bewertungsmodelle090.BAZIN_ZIEL

// [0.90] Schalter "SBC abziehen" der Bewertungsmodelle: 0 automatisch (Vorgabe), 1 immer, 2 nie (engine/Aktienverguetung.kt)
internal fun AppState.sbcModus(): Int =
    settingsFlow.value.sbcModus.takeIf { it in 0..2 } ?: app.tryfolio.engine.Aktienverguetung.AUTO
