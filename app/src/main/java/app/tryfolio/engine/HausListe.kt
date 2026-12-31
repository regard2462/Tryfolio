package app.tryfolio.engine

// [0.88] Analyst firm to 13F filer (CIK of the SEC) and back. The list is small and maintained: every CIK was checked against the filings of the
// SEC (Form 13F Data Sets, filer names). The matching is strict: the name core (AnalystenHalter.kern) must correspond exactly to one of the
// names of the firm. A name prefix is not enough, so that a research firm does not get merged with an asset manager
// of the same name (Oppenheimer & Co versus Oppenheimer Asset Management, TD Cowen versus TD Asset Management).
object HausListe {

    // name: display name; cik: filer at the SEC; namen: name cores under which Yahoo lists the firm and the SEC the filer.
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

    // Firm for a name (analyst firm or filer); null if the name belongs to no entry.
    fun findMatch(name: String): Haus? {
        val k = AnalystenHalter.coreOf(name)
        if (k.isBlank()) return null
        return LISTE.firstOrNull { k in it.namen }
    }

    fun firmByCik(cik: String): Haus? = LISTE.firstOrNull { it.cik == cik.trimStart('0') }

    // Do the analyst firm and the holder or filer belong together? Either the same entry of the list or the same name core.
    fun isSameAs(haus: String, halter: String): Boolean {
        val a = findMatch(haus)
        val b = findMatch(halter)
        if (a != null || b != null) return a != null && a == b
        val ka = AnalystenHalter.coreOf(haus)
        return ka.length >= 3 && ka == AnalystenHalter.coreOf(halter)
    }
}
