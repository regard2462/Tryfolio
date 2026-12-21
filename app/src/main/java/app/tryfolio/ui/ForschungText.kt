package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.i18n.ForschungTexte
import app.tryfolio.i18n.I18n

// Text on the research data (i18n/ForschungTexte.kt) in the app's language
internal fun forschungText(key: String, vararg w: String): String = ForschungTexte.text(I18n.lang == Lang.DE, key, w.toList())
