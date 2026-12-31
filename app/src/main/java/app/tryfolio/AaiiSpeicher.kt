package app.tryfolio

import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.plattform.SichereDatei
import java.io.File

// Last read weeks of the AAII survey on the device. The page does not always answer; without remembering, the tile would be missing
// after every restart and the overall sentiment would be computed with one component less.
internal object AaiiSpeicher {
    // Older than this many days the remembered state no longer applies (the survey appears weekly)
    const val HALTBAR_TAGE = 28

    fun writeOut(ordner: File, wochen: List<Fruehwarnung.Umfrage>) {
        if (wochen.isEmpty()) return
        val text = wochen.take(12).joinToString("\n") { "${it.zeit}\t${it.bullisch}\t${it.neutral}\t${it.baerisch}" }
        runCatching { SichereDatei(File(ordner, "stimmung-aaii.txt")).writeOut(text.toByteArray(Charsets.UTF_8)) }
    }

    fun readFrom(ordner: File, jetzt: Long): List<Fruehwarnung.Umfrage> = runCatching {
        val roh = SichereDatei(File(ordner, "stimmung-aaii.txt")).readFrom().toString(Charsets.UTF_8)
        parseSurveys(roh).takeIf { l -> l.firstOrNull()?.let { jetzt - it.zeit <= HALTBAR_TAGE * 86_400_000L } == true }.orEmpty()
    }.getOrDefault(emptyList())

    fun parseSurveys(text: String): List<Fruehwarnung.Umfrage> = text.lineSequence().mapNotNull { z ->
        val f = z.split('\t')
        if (f.size < 4) return@mapNotNull null
        val zeit = f[0].toLongOrNull() ?: return@mapNotNull null
        val b = f[1].toDoubleOrNull() ?: return@mapNotNull null
        val n = f[2].toDoubleOrNull() ?: return@mapNotNull null
        val s = f[3].toDoubleOrNull() ?: return@mapNotNull null
        Fruehwarnung.Umfrage(zeit, b, n, s)
    }.toList()
}
