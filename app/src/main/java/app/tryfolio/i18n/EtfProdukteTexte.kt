package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Grundmenge "ETF-Produkte" im Aktienfinder (0.88). Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object EtfProdukteTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "chip" to "ETF-Produkte",
        "kopf" to "{0} von {1} Produkten",
        "kosten.bekannt" to "{0} Produkte mit Kostenquote",
        "laedt" to "Angaben werden geladen: {0} von {1}",
        "gesperrt" to "Yahoo Finance hat Abfragen abgelehnt. Die Suche zeigt, was schon geladen ist.",
        "aus" to "Yahoo Finance ist unter Datenquellen ausgeschaltet. Die Suche zeigt die mitgelieferten Angaben.",
        "weiter" to "Weitere Angaben laden",
        "kosten" to "Kostenquote",
        "volumen" to "Fondsvolumen",
        "hebel" to "Hebel",
        "anbieter" to "Anbieter",
        "ausschuettung" to "Ausschüttung",
        "sortierung" to "Sortierung",
        "alle" to "Alle",
        "kosten.bis" to "bis {0}",
        "volumen.ab" to "ab {0}",
        "hebel.ohne" to "Ohne Hebel",
        "hebel.gehebelt" to "Gehebelt",
        "hebel.invers" to "Invers",
        "aus.ausschuettend" to "Ausschüttend",
        "aus.thesaurierend" to "Thesaurierend",
        "sort.kosten" to "Kosten",
        "sort.volumen" to "Volumen",
        "sort.name" to "Name",
        "suche" to "Name, Kürzel, Index oder Anbieter",
        "leer" to "Keine Produkte für diese Auswahl",
        "mehr" to "Weitere {0} anzeigen",
        "pa" to "{0} p. a.",
        "vol" to "Volumen {0}",
        "vol.ganz" to "Fonds gesamt {0}",
        "bio" to "{0} Bio.",
        "mrd" to "{0} Mrd.",
        "mio" to "{0} Mio.",
        "index" to "Index {0}",
        "info.titel" to "ETF-Produkte",
        "info" to "Kostenquote und Volumen kommen aus dem Fondsprofil bei Yahoo Finance, bei den mitgelieferten Fonds zunächst aus der Meldung an die SEC. " +
            "Das Volumen steht in der Währung des Fonds. Bei Vanguard umfasst es den ganzen Fonds mit allen Anteilsklassen (Fonds gesamt), nicht nur den ETF. Gehebelt oder invers gilt, wenn der Fonds ein Vielfaches oder das Gegenteil eines Index verfolgt, der Hebel steht im Namen. " +
            "Der Referenzindex ist angegeben, wo der Name ihn eindeutig nennt. Produkte ohne Angabe zu einem gewählten Kriterium erscheinen nicht in der Liste.",
        "quelle" to "Angaben der Fonds, ungeprüft. Quellen: SEC Form N-CEN (Stand {0}), Katalog der App und Fondsprofile bei Yahoo Finance.",
        "zusatz" to "Zusätzliche Liste: {0}.",
    )

    private val EN = mapOf(
        "chip" to "ETF products",
        "kopf" to "{0} of {1} products",
        "kosten.bekannt" to "{0} products with expense ratio",
        "laedt" to "Loading details: {0} of {1}",
        "gesperrt" to "Yahoo Finance declined requests. The search shows what is already loaded.",
        "aus" to "Yahoo Finance is switched off under data sources. The search shows the bundled details.",
        "weiter" to "Load more details",
        "kosten" to "Expense ratio",
        "volumen" to "Fund size",
        "hebel" to "Leverage",
        "anbieter" to "Provider",
        "ausschuettung" to "Distribution",
        "sortierung" to "Sort by",
        "alle" to "All",
        "kosten.bis" to "up to {0}",
        "volumen.ab" to "from {0}",
        "hebel.ohne" to "Not leveraged",
        "hebel.gehebelt" to "Leveraged",
        "hebel.invers" to "Inverse",
        "aus.ausschuettend" to "Distributing",
        "aus.thesaurierend" to "Accumulating",
        "sort.kosten" to "Cost",
        "sort.volumen" to "Size",
        "sort.name" to "Name",
        "suche" to "Name, symbol, index or provider",
        "leer" to "No products for this selection",
        "mehr" to "Show {0} more",
        "pa" to "{0} p.a.",
        "vol" to "Size {0}",
        "vol.ganz" to "Whole fund {0}",
        "bio" to "{0} tn",
        "mrd" to "{0} bn",
        "mio" to "{0} m",
        "index" to "Index {0}",
        "info.titel" to "ETF products",
        "info" to "Expense ratio and size come from the fund profile at Yahoo Finance, for the bundled funds first from the filing with the SEC. " +
            "The size is in the fund's currency. For Vanguard it covers the whole fund with all share classes (whole fund), not only the ETF. Leveraged or inverse applies when the fund tracks a multiple or the opposite of an index, the leverage is in the name. " +
            "The reference index is shown where the name states it clearly. Products without a value for a chosen criterion are not listed.",
        "quelle" to "Fund data, unverified. Sources: SEC Form N-CEN (as of {0}), the app's catalog and fund profiles at Yahoo Finance.",
        "zusatz" to "Additional list: {0}.",
    )
}
