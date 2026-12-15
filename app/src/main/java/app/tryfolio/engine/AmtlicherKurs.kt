package app.tryfolio.engine

// [0.90] Laender, deren amtlicher Wechselkurs deutlich vom Marktkurs abweicht (Parallelmarkt). Auf der Laenderseite steht beim Kurs
// ein kurzer Hinweis. Ueber den ISO-Code (Alpha-3) gesteuert, die Liste laesst sich erweitern.
object AmtlicherKurs {
    val laender: List<String> = listOf("SDN", "YEM", "LBY", "MMR")

    fun gilt(a3: String?): Boolean = a3 != null && a3.uppercase() in laender
}
