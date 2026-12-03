package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.market.Catalog
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Wischbare Gruppenseiten der vollen Listen von Indizes, Rohstoffen und Waehrungen: jeder Wert steht auf genau einer Gruppenseite.
class Fassung080GruppenSeitenTest {

    private val katalog: Catalog.Data by lazy {
        val datei = listOf(File("src/main/assets/katalog.json"), File("app/src/main/assets/katalog.json"), File("../app/src/main/assets/katalog.json")).first { it.exists() }
        Json { ignoreUnknownKeys = true }.decodeFromString(Catalog.Data.serializer(), datei.readText())
    }

    private fun pruefen(kind: DiscoverKind) {
        val pillen = pillenFilter(kind)
        assertNotNull(kind.name, pillen)
        val (dim, optionen) = pillen!!
        val alle = discoverItems(kind, katalog, Lang.DE)
        assertTrue(kind.name, alle.size >= 8)
        val gruppen = optionen.filter { o -> alle.any { o in it.values(dim) } }
        // Jede Gruppe hat Werte, jeder Wert genau eine Gruppenseite
        assertTrue(kind.name, gruppen.isNotEmpty())
        for (i in alle) assertEquals(i.symbol, 1, gruppen.count { g -> g in i.values(dim) })
    }

    @Test fun rohstoffeNachKategorie() = pruefen(DiscoverKind.COMMODITIES)

    @Test fun waehrungenNachArt() = pruefen(DiscoverKind.CURRENCIES)
}
