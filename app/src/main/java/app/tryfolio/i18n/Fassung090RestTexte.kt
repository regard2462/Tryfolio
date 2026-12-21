package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the remaining points of 0.90 (loading note in the country sheet). One key per text, placeholders {0}, {1}.
internal object Fassung090RestTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    // [0.90] Countries with divided rule in war: the section Politisches System says so, because form of government, office holder and
    // parliament there show only one side or the state before the war.
    val GETEILT: Set<String> = setOf("YEM", "LBY", "SDN", "MMR")

    fun geteiltNotiz(a3: String): String? = if (a3 in GETEILT) t("geteilt.$a3").ifEmpty { null } else null

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "lb.langsam" to "Die Weltbank antwortet langsam. {0} von {1} Werten laden noch, die übrigen stehen schon da.",
        "lb.ausgefallen" to "Die Weltbank hat {0} von {1} Werten nicht geliefert. Sie fehlen, bis ein neuer Abruf gelingt.",
        "geteilt.YEM" to "Geteilte Herrschaft: Die Huthi regieren von Sanaa aus den Norden. Die international anerkannte Regierung sitzt in Aden und wird von einem achtköpfigen Präsidialrat geführt. Im Süden drängte Saudi-Arabien den Südlichen Übergangsrat im Januar 2026 zurück, seine Auflösung ist umstritten. Staatsform und Parlamentssitze stammen aus der Verfassung und der Wahl von 2003 und zeigen nicht, wer das Land kontrolliert. Quelle: Al Jazeera, Wikipedia.",
        "geteilt.LBY" to "Geteilte Herrschaft: Zwei Regierungen beanspruchen das Land. Die Regierung der Nationalen Einheit in Tripolis unter Abdulhamid Dabaiba ist von der UN anerkannt. Im Osten regiert die Regierung der Nationalen Stabilität unter Osama Hammad, gestützt vom Repräsentantenhaus und von der Armee unter Khalifa Haftar. Der Westen ist zusätzlich unter Milizen aufgeteilt. Staatsspitze, Regierungschef und Parlament unten gehören zu verschiedenen Lagern. Quelle: UN-Sicherheitsrat, Wikipedia.",
        "geteilt.SDN" to "Geteilte Herrschaft: Die Armee unter Burhan regiert seit Januar 2026 wieder von Chartum aus. Die RSF-Miliz kontrolliert große Teile von Darfur und Teile von Kordofan und hat eine Gegenregierung ausgerufen, die nicht anerkannt ist. Die Angaben unten beschreiben nur die offizielle Seite. Quelle: Al Jazeera, Wikipedia.",
        "geteilt.MMR" to "Geteilte Herrschaft: Die Regierung unter Präsident Min Aung Hlaing wird vom Militär dominiert, Erster Vizepräsident ist Nyo Saw. Sie kontrolliert nicht das ganze Land. Ethnische Armeen und Volksverteidigungskräfte halten große Gebiete, die Gegenregierung NUG sitzt überwiegend im Exil. Seit Ende 2025 gewinnt das Militär Gebiet zurück. Die Angaben unten beschreiben nur die offizielle Seite. Quelle: Al Jazeera, Wikipedia.",
    )

    private val EN = mapOf(
        "lb.langsam" to "The World Bank is slow to respond. {0} of {1} values are still loading, the rest are already shown.",
        "lb.ausgefallen" to "The World Bank did not deliver {0} of {1} values. They are missing until a new request succeeds.",
        "geteilt.YEM" to "Divided rule: the Houthis govern the north from Sanaa. The internationally recognised government sits in Aden and is led by an eight-member Presidential Leadership Council. In the south, Saudi Arabia pushed back the Southern Transitional Council in January 2026, and its dissolution is disputed. Form of state and parliament seats come from the constitution and the 2003 election and do not show who controls the country. Source: Al Jazeera, Wikipedia.",
        "geteilt.LBY" to "Divided rule: two governments claim the country. The Government of National Unity in Tripoli under Abdulhamid Dabaiba is recognised by the UN. In the east the Government of National Stability under Osama Hammad rules, backed by the House of Representatives and by the army under Khalifa Haftar. The west is further split among militias. Head of state, head of government and parliament below belong to different camps. Source: UN Security Council, Wikipedia.",
        "geteilt.SDN" to "Divided rule: the army under Burhan has governed from Khartoum again since January 2026. The RSF militia controls large parts of Darfur and parts of Kordofan and has declared a rival government that is not recognised. The details below describe only the official side. Source: Al Jazeera, Wikipedia.",
        "geteilt.MMR" to "Divided rule: the government under President Min Aung Hlaing is dominated by the military, First Vice President is Nyo Saw. It does not control the whole country. Ethnic armies and people's defence forces hold large areas, the opposition NUG government sits mostly in exile. Since late 2025 the military has been regaining ground. The details below describe only the official side. Source: Al Jazeera, Wikipedia.",
    )
}
