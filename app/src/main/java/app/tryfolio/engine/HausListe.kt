package app.tryfolio.engine

// [0.88] Analysehaus zum 13F-Melder (CIK der SEC) und zurueck. Die Liste ist klein und gepflegt: Jede CIK wurde an den Meldungen der
// SEC (Form 13F Data Sets, Meldernamen) geprueft. Der Abgleich ist streng: Der Namenskern (AnalystenHalter.kern) muss einem der
// Namen des Hauses genau entsprechen. Ein Namensanfang genuegt nicht, damit ein Research-Haus nicht mit einem gleichnamigen
// Vermoegensverwalter zusammenfaellt (Oppenheimer & Co gegen Oppenheimer Asset Management, TD Cowen gegen TD Asset Management).
object HausListe {

    // name: Anzeigename; cik: Melder bei der SEC; namen: Namenskerne, unter denen Yahoo das Haus und die SEC den Melder fuehren.
    data class Haus(val name: String, val cik: String, val namen: List<String>)

    val LISTE: List<Haus> = listOf(
        Haus("Goldman Sachs", "886982", listOf("goldman sachs")),
        Haus("Morgan Stanley", "895421", listOf("morgan stanley")),
        Haus("JPMorgan", "19617", listOf("jpmorgan", "jpmorgan chase")),
        Haus("Bank of America", "70858", listOf("bank of america", "bank of america de", "b of a", "bank of america merrill lynch", "merrill lynch", "merrill")),
        Haus("Citigroup", "831001", listOf("citigroup")),
        Haus("UBS", "1610520", listOf("ubs")),
        Haus("Barclays", "312069", listOf("barclays", "barclays bank")),
        Haus("Deutsche Bank", "948046", listOf("deutsche bank")),
        Haus("Wells Fargo", "72971", listOf("wells fargo", "wells fargo mn")),
        Haus("RBC", "1000275", listOf("rbc", "royal bank of canada", "rbc dominion")),
        Haus("BMO", "927971", listOf("bmo", "bank of montreal", "bank of montreal can", "bmo nesbitt burns", "bmo nesbitt")),
        Haus("TD Cowen", "947263", listOf("td", "td cowen", "toronto dominion", "toronto dominion bank", "cowen")),
        Haus("Jefferies", "96223", listOf("jefferies", "jefferies financial")),
        Haus("Raymond James", "720005", listOf("raymond james", "raymond james financial", "raymond james associates")),
        Haus("Piper Sandler", "724683", listOf("piper sandler", "piper jaffray", "piper sandler cos", "piper sandler companies")),
        Haus("Stifel", "720672", listOf("stifel", "stifel nicolaus", "stifel financial")),
        Haus("Nomura", "1163653", listOf("nomura", "nomura instinet", "instinet")),
        Haus("HSBC", "873630", listOf("hsbc")),
        Haus("Macquarie", "1418333", listOf("macquarie")),
        Haus("Oppenheimer", "822581", listOf("oppenheimer")),
        Haus("Truist", "92230", listOf("truist", "truist financial")),
        Haus("BNP Paribas", "872786", listOf("bnp paribas", "bnp paribas exane", "exane bnp paribas")),
    )

    // Haus zu einem Namen (Analysehaus oder Melder); null, wenn der Name zu keinem Eintrag gehoert.
    fun finde(name: String): Haus? {
        val k = AnalystenHalter.kern(name)
        if (k.isBlank()) return null
        return LISTE.firstOrNull { k in it.namen }
    }

    fun nachCik(cik: String): Haus? = LISTE.firstOrNull { it.cik == cik.trimStart('0') }

    // Gehoeren das Analysehaus und der Halter oder Melder zusammen? Entweder derselbe Eintrag der Liste oder gleicher Namenskern.
    fun gleich(haus: String, halter: String): Boolean {
        val a = finde(haus)
        val b = finde(halter)
        if (a != null || b != null) return a != null && a == b
        val ka = AnalystenHalter.kern(haus)
        return ka.length >= 3 && ka == AnalystenHalter.kern(halter)
    }
}
