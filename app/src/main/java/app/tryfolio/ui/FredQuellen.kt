package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.FredRegeln
import app.tryfolio.i18n.I18n

// Source statement per FRED series, as FRED requires it, with link to the series page (duplicate series once).
internal fun fredQuelle(id: String): QuelleLink = QuelleLink(FredRegeln.zitat(id, I18n.lang == Lang.DE), FredRegeln.serienSeite(id))

internal fun fredQuellen(ids: Collection<String>): List<QuelleLink> = ids.distinct().map(::fredQuelle)
