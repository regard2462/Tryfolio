package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.DamodaranFirmen
import app.tryfolio.ui.IndustryCompaniesContent
import org.junit.Test

/*
 * Tryfolio 0.86: sheet for the row „Firmen in der Branche (USA)“ of the card P/E against the sector. Content without a window, made-up
 * companies, without network. Two scenes: number and list match, and a deviation with both dates. German and English, light and
 * dark, font scale 1.0 and 2.0.
 */
class BrancheFirmen0112BildTest : BildTestBasis() {

    private fun f(name: String, code: String): DamodaranFirmen.Firma {
        val i = code.indexOf(':')
        return if (i < 0) DamodaranFirmen.Firma(name, "", code) else DamodaranFirmen.Firma(name, code.substring(0, i), code.substring(i + 1))
    }

    private val firmen = listOf(
        f("Aurora Warenhaus AG", "NYSE:AWH"),
        f("Beispielmarkt Holding Inc.", "NasdaqGS:BSPM"),
        f("Eichenhof Versandhandel Gruppe International Beteiligungs Inc.", "NasdaqGM:EVGI"),
        f("Fjordkette Ltd.", "TSXV:FJK"),
        f("Granit Discount Corp.", "OTCPK:GRND"),
        f("Heidelbeer Einkauf Inc.", "NYSE:HBE.B"),
        f("Internet Muster Handel Inc.", "NasdaqGS:IMH"),
        f("Kornblume Outlet Inc.", "NasdaqCM:KBO"),
        f("Lindenallee Stores Inc.", "OTCPK:LDAL"),
        f("Mondschein Kaufhaus Corp.", "NYSE:MSK"),
        f("Nordwind Gruppe", ""),
        f("Ostsee Warenhandel Inc.", "NasdaqGS:OWH"),
    )

    @Test
    fun companySheetScene() {
        val gleich = DamodaranFirmen.matchUp(firmen.size, 2025, firmen, 2025)
        val abweichend = DamodaranFirmen.matchUp(firmen.size + 1, 2024, firmen, 2025)
        capture("BrancheFirmen0112", Varianten.barrierefrei) {
            Column {
                Box(Modifier.height(520.dp)) {
                    IndustryCompaniesContent("Retail (General)", firmen, DamodaranFirmen.position(firmen, "IMH"), gleich, {}, {})
                }
                Box(Modifier.height(300.dp)) {
                    IndustryCompaniesContent("Retail (General)", firmen, DamodaranFirmen.position(firmen, "ZZZ"), abweichend, {}, {})
                }
            }
        }
    }
}
