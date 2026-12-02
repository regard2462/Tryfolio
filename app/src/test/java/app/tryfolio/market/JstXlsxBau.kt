package app.tryfolio.market

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Baut aus einer Tabelle (Spalte zu Text, wie GdpNowAtlanta.zeilen sie liefert) eine kleine Excel-Datei mit einem Blatt: Texte als
// gemeinsame Zeichenketten, Zahlen als Zahlen. Nur fuer Tests; ersetzt den frueheren Auszug der Originaldatei.
internal object JstXlsxBau {

    private fun spaltenName(i: Int): String {
        var n = i + 1
        val sb = StringBuilder()
        while (n > 0) { val r = (n - 1) % 26; sb.insert(0, ('A' + r)); n = (n - 1) / 26 }
        return sb.toString()
    }

    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun bauen(zeilen: List<Map<Int, String>>): ByteArray {
        val texte = ArrayList<String>()
        val index = HashMap<String, Int>()
        val blatt = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
        zeilen.forEachIndexed { r, z ->
            blatt.append("<row r=\"").append(r + 1).append("\">")
            for ((sp, wert) in z.toSortedMap()) {
                val bezug = spaltenName(sp) + (r + 1)
                if (wert.toDoubleOrNull() != null) blatt.append("<c r=\"").append(bezug).append("\"><v>").append(wert).append("</v></c>")
                else {
                    val i = index.getOrPut(wert) { texte += wert; texte.size - 1 }
                    blatt.append("<c r=\"").append(bezug).append("\" t=\"s\"><v>").append(i).append("</v></c>")
                }
            }
            blatt.append("</row>")
        }
        blatt.append("</sheetData></worksheet>")
        val gemeinsam = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
            texte.joinToString("") { "<si><t>" + xml(it) + "</t></si>" } + "</sst>"
        val mappe = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"Data\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"
        val beziehungen = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>"
        val aus = ByteArrayOutputStream()
        ZipOutputStream(aus).use { z ->
            for ((name, inhalt) in listOf(
                "xl/workbook.xml" to mappe, "xl/_rels/workbook.xml.rels" to beziehungen,
                "xl/sharedStrings.xml" to gemeinsam, "xl/worksheets/sheet1.xml" to blatt.toString(),
            )) {
                z.putNextEntry(ZipEntry(name)); z.write(inhalt.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
        }
        return aus.toByteArray()
    }
}
