package app.tryfolio.engine

import java.io.File

// Helpers of the tests for the interconnections: build small networks by hand, read the bundle from the assets.
internal object NetzTestHilfe {

    fun asset(name: String): File = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    val buendel: Netz.Ergebnis by lazy { Netz.readFrom(asset(Netz.DATEI).readText(Charsets.UTF_8))!! }

    fun nodeOf(id: String, typ: Netz.Typ = Netz.Typ.FIRMA, name: String = id, symbole: List<String> = emptyList()) =
        Netz.Knoten(id, typ, name, symbole = symbole)

    var zaehler = 0

    fun edgeOf(
        von: String, art: Netz.Art, nach: String, umfang: Netz.Umfang? = null, status: Netz.Status = Netz.Status.DEFINITIV,
        guete: Netz.Guete = Netz.Guete.A, bedingt: Boolean = false, teil: String? = null, schluessel: Boolean = false, ablauf: String? = null,
        rolle: String? = null, herkunft: Netz.Herkunft = Netz.Herkunft.GEPFLEGT,
    ) = Netz.Kante(
        "t${zaehler++}", von, nach, art, umfang, null, null, status, guete, Netz.Quelle("Quelle", "https://example.org/q", true), emptyList(), "2026-11-13",
        ablauf, null, null, bedingt, teil, schluessel, herkunft, rolle, null, null,
    )

    fun usd(mrd: Double, hoechstens: Boolean = false) = Netz.Umfang(mrd * 1e9, Netz.Einheit.USD, null, hoechstens)
    fun gw(x: Double) = Netz.Umfang(x, Netz.Einheit.GW)
    fun pct(x: Double, bezug: Netz.Bezug) = Netz.Umfang(x, Netz.Einheit.PCT, bezug)

    // Network of node IDs and edges; type per ID via typen (otherwise company)
    fun networkOf(vararg kanten: Netz.Kante, typen: Map<String, Netz.Typ> = emptyMap()): Netz.Graph {
        val ids = kanten.flatMap { listOf(it.von, it.nach) }.distinct()
        return Netz.Graph(ids.associateWith { nodeOf(it, typen[it] ?: Netz.Typ.FIRMA, it, listOf(it)) }, kanten.toList())
    }

    const val HEUTE = "2026-11-13"
}
