package app.tryfolio.engine

// Is a security currently paying a dividend? Otherwise data such as the five-year average yield or the
// dividend growth belong to a time that is over, and are not shown (Yahoo keeps them after the discontinuation).
object Dividendenlage {
    fun paysDividend(rendite: Double, jeAktie: Double): Boolean = (rendite.isFinite() && rendite > 0.0) || (jeAktie.isFinite() && jeAktie > 0.0)
}
