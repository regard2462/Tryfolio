package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.tryfolio.i18n.FirmaFaktenTexte

// Shared frame of the company blocks layoffs, patents and emissions: collapsed a header line with key message
// and arrow, explanation behind the info icon on the title, expanded the content. The state (open or closed) is in the page's
// memo so that it survives scrolling out of view.

// State of a section: expanded or not
@Composable
internal fun companySectionOpenState(merker: SeitenMerker?, schluessel: String): MutableState<Boolean> {
    val lokal = rememberSaveable(schluessel) { mutableStateOf(false) }
    return merker?.zustand<Boolean>("kern/$schluessel") { false } ?: lokal
}

@Composable
internal fun CompanySection(
    titel: String,
    kern: KernZeile,
    info: String,
    offen: MutableState<Boolean>,
    // true: title in the size of „Chancen und Risiken“ (Opportunities and risks) (titleLarge), also within a subcategory
    titelGross: Boolean = false,
    inhalt: @Composable ColumnScope.() -> Unit,
) {
    var auf by offen
    var infoOffen by rememberSheetOpen("FirmaAbschnitt:infoOffen#1")
    KeySectionHeader(titel, kern, auf, gross = true, onInfo = { infoOffen = true }, titelStil = if (titelGross) androidx.compose.material3.MaterialTheme.typography.titleLarge else null) { auf = !auf }
    if (auf) Column { inhalt() }
    if (infoOffen) MarketInfoSheet(titel, info) { infoOffen = false }
}

// Text of a company block in the app's language
internal fun companyFactText(key: String, vararg w: String): String = FirmaFaktenTexte.t(key, *w)
