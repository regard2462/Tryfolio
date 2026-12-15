package app.tryfolio.engine

import app.tryfolio.engine.ImportKern.text
import app.tryfolio.i18n.ImportTexte
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

// Bestandslisten von UCITS-ETFs (iShares, Vanguard, Xtrackers) als CSV. Die Kopfzeile wird gesucht (iShares setzt einen
// Vorspann mit Fondsname und Stichtag davor), die Spalten ordnet das Schema assets/import/schema-etf.json zu. Das Ergebnis speist
// die Rueckwaertssuche (EtfRueckwaerts), eigene Daten haben dort Vorrang vor der mitgelieferten Datei.
object ImportEtf {
    const val FORMAT = "etf"

    class Position(val ticker: String, val name: String, val isin: String, val gewicht: Double, val sektor: String = "", val land: String = "")

    // etf: Kuerzel des ETFs in der App (vom Nutzer bestaetigt), stand: Tag der Liste (JJJJ-MM-TT) oder leer
    class Bestand(val etf: String, val name: String, val anbieter: String, val stand: String, val positionen: List<Position>, val uebersprungen: Int)

    // Vorschau vor dem Speichern: erkannte Voreinstellung, Spalten, Kopf des Vorspanns und die ersten Zeilen
    class Vorschau(val zuordnung: ImportKern.Zuordnung, val tabelle: ImportKern.Tabelle, val fondsname: String, val stand: String, val anbieter: String)

    private val SCHLUSSEL_STAND = setOf("fundholdingsasof", "holdingsasof", "asof", "fondsbestaendeper", "bestaendeper", "stichtag", "datum", "date")
    private val KEIN_WERTPAPIER = listOf("cash", "future", "termin", "geldmarkt", "money market", "devisen", "fx forward", "derivat")

    fun vorschau(daten: ByteArray, zuordnung: ImportKern.Zuordnung? = null): Vorschau? = vorschau(ImportKern.tabelle(daten), zuordnung)

    fun vorschau(t: ImportKern.Tabelle, zuordnung: ImportKern.Zuordnung? = null): Vorschau? {
        val z = zuordnung ?: ImportKern.zuordnen(t, ImportKern.schema(FORMAT)) ?: return null
        var stand = ""
        var name = ""
        for ((i, r) in ImportKern.vorspann(t, z).withIndex()) {
            if (i == 0 && r.size <= 2 && r.firstOrNull().orEmpty().length > 6 && ImportKern.norm(r[0]) !in SCHLUSSEL_STAND) name = r[0]
            if (r.size >= 2 && ImportKern.norm(r[0]) in SCHLUSSEL_STAND) ImportKern.tag(r[1], true)?.let { stand = ImportKern.tagText(it) }
        }
        return Vorschau(z, t, name, stand, z.voreinstellung?.name.orEmpty())
    }

    // Bestand lesen. etf ist das Kuerzel, unter dem die Liste gilt. Zeilen mit unlesbarem Gewicht werden als Fehler gemeldet.
    fun lesen(v: Vorschau, etf: String, anzeigename: String): ImportKern.Ergebnis<Bestand> {
        val z = v.zuordnung
        val dk = ImportKern.dezimalKomma(v.tabelle, z, listOf("gewicht"))
        val fehler = ArrayList<ImportKern.Fehler>()
        val roh = ArrayList<Position>()
        var uebersprungen = 0
        val mindest = maxOf(2, z.kopfNamen.count { it.isNotBlank() } / 2)
        val zeilen = ImportKern.datenzeilen(v.tabelle, z)
        for (r in zeilen) {
            // Fusszeilen (Hinweise unter der Liste) haben kaum Felder und zaehlen nicht als Fehler
            if (r.felder.count { it.isNotBlank() } < mindest) { uebersprungen++; continue }
            val klasse = z.wert(r, "anlageklasse").lowercase()
            if (klasse.isNotEmpty() && KEIN_WERTPAPIER.any { it in klasse }) { uebersprungen++; continue }
            val name = z.wert(r, "name")
            if (name.isEmpty()) { fehler += ImportKern.Fehler(r.nr, "name"); continue }
            val g = ImportKern.zahl(z.wert(r, "gewicht"), dk)
            if (g == null) { fehler += ImportKern.Fehler(r.nr, "gewicht", z.wert(r, "gewicht")); continue }
            if (g <= 0.0) { uebersprungen++; continue }
            val isin = ImportKern.kennung(z.wert(r, "isin"), 12).let { if (ImportKern.isinGueltig(it)) it else "" }
            if (z.hat("isin") && z.wert(r, "isin").isNotEmpty() && isin.isEmpty()) { fehler += ImportKern.Fehler(r.nr, "isin", z.wert(r, "isin")); continue }
            val ticker = ImportKern.kennung(z.wert(r, "ticker")).takeIf { it != "-" }.orEmpty()
            roh += Position(ticker, name, isin, g, z.wert(r, "sektor"), z.wert(r, "land"))
        }
        // Anteile als Bruchteile (Summe um 1): in Prozent umrechnen
        val summe = roh.sumOf { it.gewicht }
        val faktor = if (summe in 0.5..1.5 || (v.anbieter == "Xtrackers" && roh.isNotEmpty() && roh.maxOf { it.gewicht } <= 1.0)) 100.0 else 1.0
        val pos = roh.map { if (faktor == 1.0) it else Position(it.ticker, it.name, it.isin, it.gewicht * faktor, it.sektor, it.land) }
        val bestand = Bestand(ImportKern.kennung(etf), anzeigename.ifBlank { v.fondsname }.ifBlank { etf }, v.anbieter, v.stand, pos, uebersprungen)
        return ImportKern.Ergebnis(bestand, fehler, zeilen.size)
    }

    // Kuerzel aus dem Dateinamen: IVV_holdings.csv wird IVV, EUNL-holdings-20261120.csv wird EUNL
    fun kuerzelAusName(datei: String): String = ImportKern.kuerzelAusName(datei)

    // ------------------------------------------------------------ Speicherform

    fun kodieren(b: Bestand): String = buildJsonObject {
        put("etf", b.etf); put("name", b.name); put("anbieter", b.anbieter); put("stand", b.stand); put("uebersprungen", b.uebersprungen)
        put("pos", buildJsonArray {
            for (p in b.positionen) add(buildJsonArray {
                add(JsonPrimitive(p.ticker)); add(JsonPrimitive(p.name)); add(JsonPrimitive(p.isin)); add(JsonPrimitive(p.gewicht))
                add(JsonPrimitive(p.sektor)); add(JsonPrimitive(p.land))
            })
        })
    }.toString()

    fun dekodieren(text: String): Bestand? = runCatching {
        val o = ImportKern.json.parseToJsonElement(text).jsonObject
        val pos = o["pos"]!!.jsonArray.map { e ->
            val a = e.jsonArray
            Position(a[0].str(), a[1].str(), a[2].str(), (a[3] as JsonPrimitive).doubleOrNull ?: 0.0, a[4].str(), a[5].str())
        }
        Bestand(o.text("etf"), o.text("name"), o.text("anbieter"), o.text("stand"), pos, o.text("uebersprungen").toIntOrNull() ?: 0)
    }.getOrNull()

    // Sitzung fuer die Oberflaeche: Parameter etf (Kuerzel) und name
    fun sitzung(dateiname: String, daten: ByteArray): ImportFormate.Sitzung? {
        val t = ImportKern.tabelle(daten)
        val schema = ImportKern.schema(FORMAT)
        val v0 = vorschau(t) ?: return null
        return object : ImportFormate.Sitzung {
            override val format = ImportFormate.ETF
            var v = v0
            var etf = kuerzelAusName(dateiname)
            var name = v0.fondsname
            override fun spalte(feld: String, spalte: Int?) { v = vorschau(t, v.zuordnung.mit(feld, spalte)) ?: v }
            override fun parameter(id: String, wert: String) { if (id == "etf") etf = ImportKern.kennung(wert, 16) else name = wert.take(80) }
            private fun lesen() = lesen(v, etf, name)
            override fun modell(): ImportFormate.Modell {
                val e = lesen()
                val b = e.daten
                val summe = ArrayList<String>()
                summe += ImportTexte.t("etf.positionen", b.positionen.size.toString())
                if (b.positionen.isNotEmpty()) summe += ImportTexte.t("etf.gewicht", ImportTexte.zahl(b.positionen.sumOf { it.gewicht }, 1))
                if (b.stand.isNotEmpty()) summe += ImportTexte.t("etf.stand", b.stand)
                if (b.uebersprungen > 0) summe += ImportTexte.t("etf.uebersprungen", b.uebersprungen.toString())
                val felder = listOf("ticker", "name", "isin", "gewicht", "sektor").filter { v.zuordnung.hat(it) }
                return ImportFormate.modellMitTabelle(
                    FORMAT, v.zuordnung, t, schema,
                    listOf(ImportFormate.Param("etf", etf, true), ImportFormate.Param("name", name, false)),
                    summe, e.fehler, b.positionen.isNotEmpty() && etf.isNotBlank(), felder,
                )
            }
            override fun speichern(): Int {
                val b = lesen().daten
                if (b.positionen.isEmpty() || b.etf.isBlank()) return 0
                val ok = app.tryfolio.market.EigeneImporte.speichern(
                    app.tryfolio.market.EigeneImporte.Art.ETF, b.etf, b.name, b.etf, b.positionen.size, b.stand, kodieren(b),
                )
                return if (ok) b.positionen.size else 0
            }
        }
    }

    private fun kotlinx.serialization.json.JsonElement.str() = (this as JsonPrimitive).content
}
