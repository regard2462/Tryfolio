package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

// Collects the sources of a page's cards (0.73), so that at the end of the page there is a single appendix that names only what
// the page really shows. Cards report their source with ReportSources as soon as they display data of the source.
class SeitenQuellen {
    val liste = mutableStateListOf<QuelleLink>()

    fun reportIt(q: QuelleLink) {
        if (liste.none { it.name == q.name }) liste.add(q)
    }
}

val LocalSeitenQuellen = staticCompositionLocalOf<SeitenQuellen?> { null }

// Reports sources to the page's collector; without a collector nothing happens.
@Composable
fun ReportSources(vararg quellen: QuelleLink) {
    val sammler = LocalSeitenQuellen.current ?: return
    LaunchedEffect(quellen.map { it.name }) { quellen.forEach { sammler.reportIt(it) } }
}

// Provides a collector and shows the appendix after the content; for sheets and pages without their own list.
@Composable
fun WithSourcesAppendix(modifier: Modifier = Modifier, inhalt: @Composable () -> Unit) {
    val sammler = remember { SeitenQuellen() }
    CompositionLocalProvider(LocalSeitenQuellen provides sammler) {
        inhalt()
        SourcesAppendix(sammler.liste.toList(), modifier)
    }
}

// Sources that occur in several places and whose terms require attribution.
object NennQuellen {
    val BAFIN = QuelleLink("© Bundesanstalt für Finanzdienstleistungsaufsicht (BaFin)", "https://www.bafin.de")
    val AMF = QuelleLink("© Autorité des marchés financiers (Licence Ouverte 2.0)", "https://www.amf-france.org")
    val FCA = QuelleLink("Financial Conduct Authority (Open Government Licence v3.0)", "https://www.fca.org.uk")
    val FINANSINSPEKTIONEN = QuelleLink("Finansinspektionen", "https://www.fi.se")
    val FINANSTILSYNET_SSR = QuelleLink("Finanstilsynet, Short Sale Register", "https://ssr.finanstilsynet.no")
    val FSMA = QuelleLink("Financial Services and Markets Authority (CC BY 4.0)", "https://www.fsma.be")
    val CVM = QuelleLink("Comissão de Valores Mobiliários, Dados Abertos (ODbL)", "https://dados.cvm.gov.br")
    val TWSE = QuelleLink("Taiwan Stock Exchange, OpenAPI (Government Open Data License)", "https://openapi.twse.com.tw")
    val OSLO_NEWSWEB = QuelleLink("Euronext Oslo Børs, Newsweb", "https://newsweb.oslobors.no")
    val OSHA = QuelleLink("U.S. Department of Labor, OSHA Enforcement Data", "https://enforcedata.dol.gov")
    val WARN = QuelleLink("WARN Feed (CC BY 4.0)", "https://github.com/APVentureEngine/warn-act-notices")
    val WIKIMEDIA_COMMONS = QuelleLink("Wikimedia Commons", "https://commons.wikimedia.org")
    val GIE = QuelleLink("GIE AGSI+", "https://agsi.gie.eu")
    val DROUGHT = QuelleLink("U.S. Drought Monitor", "https://droughtmonitor.unl.edu")
    val CLINICALTRIALS = QuelleLink("ClinicalTrials.gov (U.S. National Library of Medicine)", "https://clinicaltrials.gov")

    // Supervision of a country, as far as its terms require attribution or are unclear.
    fun regulatorLink(land: String): QuelleLink? = when (land) {
        "FR" -> AMF
        "GB" -> FCA
        "SE" -> FINANSINSPEKTIONEN
        "DE" -> BAFIN
        "BE" -> FSMA
        "BR" -> CVM
        "NO" -> OSLO_NEWSWEB
        "TW" -> TWSE
        else -> null
    }
}
