package app.tryfolio.engine

// Zahlt ein Wert gerade eine Dividende? Sonst gehoeren Angaben wie der Schnitt der Rendite ueber fuenf Jahre oder das
// Dividendenwachstum zu einer Zeit, die vorbei ist, und werden nicht gezeigt (Yahoo behaelt sie nach der Einstellung).
object Dividendenlage {
    fun zahlt(rendite: Double, jeAktie: Double): Boolean = (rendite.isFinite() && rendite > 0.0) || (jeAktie.isFinite() && jeAktie > 0.0)
}
