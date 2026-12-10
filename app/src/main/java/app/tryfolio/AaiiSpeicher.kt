package app.tryfolio

import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.plattform.SichereDatei
import java.io.File

// Letzte gelesene Wochen der AAII-Umfrage auf dem Geraet. Die Seite antwortet nicht immer; ohne Merken fehlte die Kachel
// nach jedem Neustart und die Gesamtstimmung rechnete mit einem Bestandteil weniger.
internal object AaiiSpeicher {
    // Aelter als so viele Tage gilt der gemerkte Stand nicht mehr (die Umfrage erscheint woechentlich)
    const val HALTBAR_TAGE = 28

    fun schreiben(ordner: File, wochen: List<Fruehwarnung.Umfrage>) {
        if (wochen.isEmpty()) return
        val text = wochen.take(12).joinToString("\n") { "${it.zeit}\t${it.bullisch}\t${it.neutral}\t${it.baerisch}" }
        runCatching { SichereDatei(File(ordner, "stimmung-aaii.txt")).schreiben(text.toByteArray(Charsets.UTF_8)) }
    }

    fun lesen(ordner: File, jetzt: Long): List<Fruehwarnung.Umfrage> = runCatching {
        val roh = SichereDatei(File(ordner, "stimmung-aaii.txt")).lesen().toString(Charsets.UTF_8)
        parsen(roh).takeIf { l -> l.firstOrNull()?.let { jetzt - it.zeit <= HALTBAR_TAGE * 86_400_000L } == true }.orEmpty()
    }.getOrDefault(emptyList())

    fun parsen(text: String): List<Fruehwarnung.Umfrage> = text.lineSequence().mapNotNull { z ->
        val f = z.split('\t')
        if (f.size < 4) return@mapNotNull null
        val zeit = f[0].toLongOrNull() ?: return@mapNotNull null
        val b = f[1].toDoubleOrNull() ?: return@mapNotNull null
        val n = f[2].toDoubleOrNull() ?: return@mapNotNull null
        val s = f[3].toDoubleOrNull() ?: return@mapNotNull null
        Fruehwarnung.Umfrage(zeit, b, n, s)
    }.toList()
}
