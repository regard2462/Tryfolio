package app.tryfolio.desktop

import app.tryfolio.market.Kongress
import app.tryfolio.market.PdfText
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

// Manual stress test: read all filings of a folder (-Dkongress.ordner=<path>). Writes per filing the number
// of trades and the trades themselves to build/kongress-massen.tsv; without a folder nothing is done.
class KongressMassenTest {
    @Test
    fun alleMeldungen() {
        val ordner = System.getProperty("kongress.ordner")?.let { File(it) }
        assumeTrue(ordner != null && ordner.isDirectory)
        val aus = StringBuilder()
        ordner!!.listFiles { f -> f.name.endsWith(".pdf") }!!.sortedBy { it.name }.forEach { f ->
            val g = Kongress.geschaefte(PdfText.zeilen(f.readBytes()))
            aus.append(f.nameWithoutExtension).append('\t').append(g.size).append('\n')
            g.forEach { aus.append("\t").append(listOf(it.inhaber, it.kuerzel ?: "-", it.typ, it.art, it.datum, it.von, it.bis ?: "-", it.wert).joinToString("|")).append('\n') }
        }
        File("build/kongress-massen.tsv").writeText(aus.toString())
    }
}
