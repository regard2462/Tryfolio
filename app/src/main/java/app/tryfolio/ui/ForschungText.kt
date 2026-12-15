package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.i18n.ForschungTexte
import app.tryfolio.i18n.I18n

// Text zu den Forschungsdaten (i18n/ForschungTexte.kt) in der Sprache der App
internal fun forschungText(key: String, vararg w: String): String = ForschungTexte.text(I18n.lang == Lang.DE, key, w.toList())
