package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.FredRegeln
import app.tryfolio.i18n.I18n

// Source statement per FRED series, as FRED requires it, with link to the series page (duplicate series once).
internal fun fredSourceLink(id: String): QuelleLink = QuelleLink(FredRegeln.seriesCitation(id, I18n.lang == Lang.DE), FredRegeln.seriesPage(id))

internal fun fredSourceLinks(ids: Collection<String>): List<QuelleLink> = ids.distinct().map(::fredSourceLink)
