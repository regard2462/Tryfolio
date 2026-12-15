package app.tryfolio.engine

// [0.90] Eigenkapitalkosten aus einem Guss. Jedes Modell, das mit Eigenkapitalkosten abzinst (DCF, Gordon, Residualeinkommen,
// Ertragswert ueber den WACC, Entity-FCF, EVA, AFFO, H-Modell, Bank-Ampel) und die Graham-Formel (Anleihezins) rechnet mit
// diesem Satz:
//
//     Eigenkapitalkosten = sicherer Zins + Aktienrisikopraemie × Beta + Laenderrisikopraemie, begrenzt auf 7 bis 15 %.
//
//  - Sicherer Zins nach Handelswaehrung der Aktie: USD die Rendite zehnjaehriger US-Staatsanleihen (^TNX), EUR die zehnjaehrige
//    Bundesanleihe (EZB, Euroraum), die Waehrungen der FRED-Laender die OECD-Reihe der Zehnjaehrigen, sonst der Einlagesatz
//    der Einstellungen als Rueckfall (in der Annahmenzeile als Rueckfall gekennzeichnet).
//  - Aktienrisikopraemie waehlbar: fest 5 % (Vorgabe) oder die implizite Praemie des S&P 500 nach Damodaran (engine/Damodaran.kt).
//    Quelle der 5 %: Beta-Faktor-Konvention der App seit 0.81. Damodaran impliziert 4,62 % am 1.12.2026, seine Varianten
//    liegen bei 3,55 bis 6,08 % (https://pages.stern.nyu.edu/~adamodar/New_Home_Page/home.htm), 5 % ist also vertretbar.
//  - Laenderpraemie (Damodaran, engine/LaenderPraemie.kt) in allen Modellen gleich.
//  - Beta auf 0,6 bis 1,6 begrenzt, ohne Beta 1,0.
// Vorbild fuer den Aufbau: Simply Wall St (Zins, Damodaran-Praemie, Branchenbeta 0,8 bis 2)
// https://raw.githubusercontent.com/SimplyWallSt/Company-Analysis-Model/master/MODEL.markdown
// Reine Rechnung ohne Netzabruf; die Abrufe stehen in AppStateKapital.kt.
object Kapitalkosten {

    // Aktienrisikopraemie in Prozent je Beta-Punkt (Vorgabe)
    const val ERP_FEST = 5.0
    // Grenzen einer gelesenen impliziten Praemie; was ausserhalb liegt, ist ein Lesefehler und es gilt die feste Praemie
    const val ERP_MIN = 2.0
    const val ERP_MAX = 9.0

    // Grenzen der Eigenkapitalkosten in Prozent (einheitlich fuer alle Modelle)
    const val KOSTEN_MIN = 7.0
    const val KOSTEN_MAX = 15.0
    const val BETA_MIN = 0.6
    const val BETA_MAX = 1.6
    const val LAENDER_MAX = 15.0

    // Zins, wenn die Eingabe keinen brauchbaren sicheren Zins enthaelt (Prozent)
    const val ZINS_RUECKFALL = 2.0

    // Woher der sichere Zins kommt. EINSTELLUNG ist der Rueckfall (Einlagesatz der Einstellungen), kein langer Zins.
    // [0.90] LAND_AMT: die Rendite der Zehnjaehrigen vom Finanzministerium des Landes (Japan, Tageswert), vor der OECD-Monatsreihe bei FRED (LAND_RENDITE); am Ende
    // der Liste, weil der Index in den Annahmen steht
    enum class ZinsQuelle { US_RENDITE, EURO_RENDITE, LAND_RENDITE, EINSTELLUNG, LAND_AMT }

    enum class ErpModus { FEST, DAMODARAN }

    // Zins in Prozent mit Quelle
    data class Zins(val wert: Double, val quelle: ZinsQuelle)

    // Gelesene Marktzinsen fuer die Wahl nach Waehrung; null, wo die Quelle fehlt
    class Zinsen(val usRendite: Double?, val euroRendite: Double?, val landRendite: Double?, val einstellung: Double, val landAmtlich: Boolean = false)

    // Alle Bestandteile des Satzes; die Annahmenzeile der Modelle zeigt sie
    data class Satz(
        val zins: Double, val zinsQuelle: ZinsQuelle, val erp: Double, val beta: Double, val laenderPraemie: Double, val eigenkapital: Double,
    )

    // Unterwaehrungen (Pence, Agorot, Cent) zaehlen als Hauptwaehrung
    fun waehrungsCode(handel: String): String {
        val h = handel.trim()
        return when (h) {
            "GBp", "GBX" -> "GBP"
            "ILA" -> "ILS"
            "ZAc", "ZAC" -> "ZAR"
            else -> h.uppercase()
        }
    }

    // Sicherer Zins nach Handelswaehrung: USD die US-Rendite, EUR die Bund-Rendite, sonst die Landesrendite der Waehrung (FRED),
    // sonst der Einlagesatz der Einstellungen. Eine fehlende Quelle faellt auf den Einlagesatz zurueck (Quelle EINSTELLUNG).
    fun sichererZins(handelsWaehrung: String, z: Zinsen): Zins {
        fun brauchbar(x: Double?) = x?.takeIf { it.isFinite() && it > 0.0 && it < 30.0 }
        val code = waehrungsCode(handelsWaehrung)
        val gewaehlt = when (code) {
            "USD" -> brauchbar(z.usRendite)?.let { Zins(it, ZinsQuelle.US_RENDITE) }
            "EUR" -> brauchbar(z.euroRendite)?.let { Zins(it, ZinsQuelle.EURO_RENDITE) }
            "" -> null
            else -> brauchbar(z.landRendite)?.let { Zins(it, if (z.landAmtlich) ZinsQuelle.LAND_AMT else ZinsQuelle.LAND_RENDITE) }
        }
        return gewaehlt ?: Zins(z.einstellung.takeIf { it.isFinite() && it >= 0.0 } ?: ZINS_RUECKFALL, ZinsQuelle.EINSTELLUNG)
    }

    // Aktienrisikopraemie: fest oder die implizite Praemie (Prozent), wenn gewaehlt und lesbar
    fun erp(modus: ErpModus, damodaranImplizit: Double?): Double =
        if (modus == ErpModus.DAMODARAN) damodaranImplizit?.takeIf { it.isFinite() && it in ERP_MIN..ERP_MAX } ?: ERP_FEST else ERP_FEST

    fun beta(beta: Double?): Double = beta?.takeIf { it.isFinite() && it > 0.0 }?.coerceIn(BETA_MIN, BETA_MAX) ?: 1.0

    // Der Satz aus seinen Bestandteilen (Prozent)
    fun satz(zins: Double, zinsQuelle: ZinsQuelle, beta: Double?, erp: Double, laenderPraemie: Double): Satz {
        val z = zins.takeIf { it.isFinite() && it >= 0.0 } ?: ZINS_RUECKFALL
        val b = beta(beta)
        val e = erp.takeIf { it.isFinite() && it > 0.0 } ?: ERP_FEST
        val crp = laenderPraemie.takeIf { it.isFinite() && it >= 0.0 }?.coerceAtMost(LAENDER_MAX) ?: 0.0
        return Satz(z, zinsQuelle, e, b, crp, (z + e * b + crp).coerceIn(KOSTEN_MIN, KOSTEN_MAX))
    }

    // Der Satz der Eingabe eines Modells: eine Funktion fuer alle
    fun satz(e: Bewertungsmodelle.Eingabe): Satz = satz(e.risikofrei, e.zinsQuelle, e.beta, e.erp, e.laenderPraemie)

    // Eigenkapitalkosten der Eingabe in Prozent
    fun eigenkapital(e: Bewertungsmodelle.Eingabe): Double = satz(e).eigenkapital
}
