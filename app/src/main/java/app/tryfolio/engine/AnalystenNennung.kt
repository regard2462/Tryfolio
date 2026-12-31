package app.tryfolio.engine

import app.tryfolio.i18n.Runde2Texte

// Attribution for analyst values of third parties (price targets, ratings, distribution): data provider, number of analysts or houses and
// status. What the source does not deliver is omitted.
object AnalystenNennung {
    const val ANBIETER = "Yahoo Finance"

    // anzahl 0 = unknown, stand 0 = unknown; haeuser: the number counts houses instead of analysts.
    fun zeile(deutsch: Boolean, anzahl: Int, haeuser: Boolean, stand: Long, datum: (Long) -> String): String {
        val teile = ArrayList<String>()
        teile += Runde2Texte.text(deutsch, "an.q.quelle", ANBIETER)
        if (anzahl > 0) {
            teile += when {
                haeuser && anzahl == 1 -> Runde2Texte.text(deutsch, "an.q.haus1")
                haeuser -> Runde2Texte.text(deutsch, "an.q.haeuser", anzahl.toString())
                anzahl == 1 -> Runde2Texte.text(deutsch, "an.q.analyst1")
                else -> Runde2Texte.text(deutsch, "an.q.analysten", anzahl.toString())
            }
        }
        if (stand > 0) teile += Runde2Texte.text(deutsch, "an.q.stand", datum(stand))
        return teile.joinToString("  ")
    }
}
