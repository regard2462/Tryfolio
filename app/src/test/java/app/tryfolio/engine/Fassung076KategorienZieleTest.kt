package app.tryfolio.engine

import app.tryfolio.data.Backup
import app.tryfolio.data.Account
import app.tryfolio.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Own categories with target weights (0.76): targets per category, orders, buy only, targets without 100 %,
// positions without category, saving and loading.
class Fassung076KategorienZieleTest {

    private val werte = listOf("a" to 500.0, "b" to 300.0, "c" to 200.0)

    private fun stateOf(vararg ziele: Double, zuordnung: Map<String, String>): KategorienStand =
        KategorienStand(ziele.mapIndexed { i, z -> Kategorie("k${i + 1}", "K${i + 1}", z) }, zuordnung, vorgeschlagen = true)

    @Test(timeout = 5000)
    fun targetsPerCategoryAndOrders() {
        // k1 = a and b (value 800), k2 = c (200); target 50 to 50
        val s = stateOf(50.0, 50.0, zuordnung = mapOf("a" to "k1", "b" to "k1", "c" to "k2"))
        val p = Kategorien.planOf(s, werte, 0.0, true)
        val k1 = p.zeilen.first { it.id == "k1" }
        assertEquals(0.8, k1.ist, 1e-9)
        assertEquals(0.5, k1.ziel, 1e-9)
        assertEquals(300.0, k1.abweichungEuro, 1e-9)
        assertEquals(0.3, k1.abweichung, 1e-9)
        // within k1 in the ratio 5 to 3: target 500 in total
        val o = p.orders.associateBy { it.key }
        assertEquals(500.0 * 5 / 8 - 500.0, o.getValue("a").amount, 1e-9)
        assertEquals(500.0 * 3 / 8 - 300.0, o.getValue("b").amount, 1e-9)
        assertEquals(300.0, o.getValue("c").amount, 1e-9)
        assertEquals(0.0, p.orders.sumOf { it.amount }, 1e-9)
    }

    @Test(timeout = 5000)
    fun buyOnlyPutsNewMoneyWhereTargetIsMissing() {
        val s = stateOf(50.0, 50.0, zuordnung = mapOf("a" to "k1", "b" to "k1", "c" to "k2"))
        // Portfolio 1000 plus 1000 new money: target per category 1000, k1 needs 200 (a 125, b 75), k2 needs 800
        val p = Kategorien.planOf(s, werte, 1000.0, false)
        val o = p.orders.associateBy { it.key }
        assertEquals(125.0, o.getValue("a").amount, 1e-9)
        assertEquals(75.0, o.getValue("b").amount, 1e-9)
        assertEquals(800.0, o.getValue("c").amount, 1e-9)
        assertTrue(p.orders.none { it.amount < 0 })
        // If the money is not enough, buying is proportional
        val knapp = Kategorien.planOf(s, werte, 400.0, false)
        // Target per category 700: k1 has 800, k2 needs 500, money 400
        assertEquals(400.0, knapp.orders.sumOf { it.amount }, 1e-9)
        assertEquals(400.0, knapp.orders.first { it.key == "c" }.amount, 1e-9)
    }

    @Test(timeout = 5000)
    fun buyOnlyDistributesWithinCategoryByValue() {
        val s = stateOf(100.0, zuordnung = mapOf("a" to "k1", "b" to "k1", "c" to "k1"))
        val p = Kategorien.planOf(s, werte, 100.0, false)
        assertEquals(50.0, p.orders.first { it.key == "a" }.amount, 1e-9)
        assertEquals(30.0, p.orders.first { it.key == "b" }.amount, 1e-9)
        assertEquals(20.0, p.orders.first { it.key == "c" }.amount, 1e-9)
    }

    @Test(timeout = 5000)
    fun targetsNotSummingTo100AreProportional() {
        val a = Kategorien.planOf(stateOf(70.0, 30.0, zuordnung = mapOf("a" to "k1", "b" to "k1", "c" to "k2")), werte, 0.0, true)
        val b = Kategorien.planOf(stateOf(7.0, 3.0, zuordnung = mapOf("a" to "k1", "b" to "k1", "c" to "k2")), werte, 0.0, true)
        a.orders.zip(b.orders).forEach { (x, y) -> assertEquals(x.amount, y.amount, 1e-9) }
        assertEquals(0.7, a.zeilen.first { it.id == "k1" }.ziel, 1e-9)
        assertEquals(10.0, Kategorien.targetSum(stateOf(7.0, 3.0, zuordnung = emptyMap())), 1e-9)
        assertEquals(60.0, Kategorien.targetSum(stateOf(40.0, 20.0, zuordnung = emptyMap())), 1e-9)
    }

    @Test(timeout = 5000)
    fun positionWithoutCategoryStaysUnchanged() {
        val s = stateOf(60.0, 40.0, zuordnung = mapOf("a" to "k1", "b" to "k2"))
        val p = Kategorien.planOf(s, werte, 0.0, true, "Ohne")
        // c (200) stays, a and b share 800 in the ratio 60 to 40
        assertEquals(0.0, p.orders.first { it.key == "c" }.amount, 1e-9)
        assertEquals(480.0 - 500.0, p.orders.first { it.key == "a" }.amount, 1e-9)
        assertEquals(320.0 - 300.0, p.orders.first { it.key == "b" }.amount, 1e-9)
        val ohne = p.zeilen.first { it.id == null }
        assertEquals("Ohne", ohne.name)
        assertEquals(0.2, ohne.ist, 1e-9)
        assertEquals(0.0, ohne.abweichungEuro, 1e-9)
        // Assignment to a deleted category counts as without category
        val geloescht = Kategorien.deleteItem(s, "k2")
        assertNull(geloescht.zuordnung["b"])
        assertEquals(0.0, Kategorien.planOf(geloescht, werte, 0.0, true).orders.first { it.key == "b" }.amount, 1e-9)
    }

    @Test(timeout = 5000)
    fun emptyCategoryDoesNotCount() {
        val s = stateOf(50.0, 50.0, zuordnung = mapOf("a" to "k1", "b" to "k1", "c" to "k1"))
        val p = Kategorien.planOf(s, werte, 0.0, true)
        assertEquals(1, p.zeilen.size)
        assertTrue(p.orders.all { kotlin.math.abs(it.amount) < 1e-9 })
    }

    @Test(timeout = 5000)
    fun initialSuggestionByAssetClass() {
        val v = listOf(Kategorien.Wert("a", 500.0, "Aktien"), Kategorien.Wert("b", 300.0, "Aktien"), Kategorien.Wert("c", 200.0, "ETFs"))
        val s = Kategorien.suggestionFor(v)
        assertEquals(listOf("Aktien", "ETFs"), s.kategorien.map { it.name })
        assertEquals(80.0, s.kategorien[0].ziel, 1e-9)
        assertEquals(100.0, Kategorien.targetSum(s), 1e-9)
        assertEquals(s.zuordnung["a"], s.zuordnung["b"])
        assertTrue(s.vorgeschlagen)
        // Today's weights: the plan demands nothing
        assertTrue(Kategorien.planOf(s, werte, 0.0, true).orders.all { kotlin.math.abs(it.amount) < 1e-6 })
        // Three equal classes: the sum stays 100.0
        val drei = Kategorien.suggestionFor(listOf(Kategorien.Wert("a", 1.0, "X"), Kategorien.Wert("b", 1.0, "Y"), Kategorien.Wert("c", 1.0, "Z")))
        assertEquals(100.0, Kategorien.targetSum(drei), 1e-9)
    }

    @Test(timeout = 5000)
    fun editCreateRenameTargetDeleteAssign() {
        var s = KategorienStand()
        s = Kategorien.createNew(s, " Gold ", 10.0)
        s = Kategorien.createNew(s, "Welt", 90.0)
        assertEquals(listOf("Gold", "Welt"), s.kategorien.map { it.name })
        s = Kategorien.renameEntry(s, "k1", "Edelmetall")
        s = Kategorien.setCategoryTarget(s, "k1", 15.0)
        s = Kategorien.assignSymbols(s, "a", "k1")
        assertEquals("Edelmetall", s.kategorien[0].name)
        assertEquals(15.0, s.kategorien[0].ziel, 0.0)
        assertEquals("k1", s.zuordnung["a"])
        s = Kategorien.assignSymbols(s, "a", null)
        assertNull(s.zuordnung["a"])
        s = Kategorien.assignSymbols(s, "a", "k9")
        assertNull(s.zuordnung["a"])
        s = Kategorien.assignSymbols(s, "a", "k2")
        s = Kategorien.deleteItem(s, "k2")
        assertEquals(1, s.kategorien.size)
        assertNull(s.zuordnung["a"])
        // new number after deleting does not collide
        assertEquals("k2", Kategorien.createNew(s, "Neu", 0.0).kategorien.last().id)
        assertEquals(0.0, Kategorien.setCategoryTarget(s, "k1", -5.0).kategorien[0].ziel, 0.0)
    }

    @Test(timeout = 5000)
    fun saveAndLoad() {
        var s = Kategorien.createNew(KategorienStand(), "Gold", 10.0)
        s = Kategorien.assignSymbols(s, "a", "k1")
        s = Kategorien.saveTargets(s, mapOf("a" to 60.0, "b" to 40.0))
        val text = Kategorien.writeOut(s)
        assertEquals(s, Kategorien.readFrom(text))
        assertEquals(KategorienStand(), Kategorien.readFrom(""))
        assertEquals(KategorienStand(), Kategorien.readFrom("kein json"))
        assertEquals("", Kategorien.writeOut(KategorienStand()))
        // Sliders start with the saved targets, otherwise with today's share
        val start = Kategorien.initialWeights(s, listOf("a" to 500.0, "b" to 300.0, "c" to 200.0))
        assertEquals(60.0, start.getValue("a"), 0.0)
        assertEquals(40.0, start.getValue("b"), 0.0)
        assertEquals(20.0, start.getValue("c"), 1e-9)
    }

    @Test(timeout = 5000)
    fun backupIncludesCategories() {
        val s = Kategorien.writeOut(Kategorien.saveTargets(Kategorien.createNew(KategorienStand(), "Gold", 10.0), mapOf("a" to 25.0)))
        val text = Backup.export(Account(), Settings(kategorien = s), now = 1L)
        val ok = Backup.parse(text) as Backup.Outcome.Ok
        assertEquals(s, ok.payload.settings.kategorien)
        // Older files without the field are read with the default
        val alt = text.replace(Regex("\"kategorien\": \"(?:[^\"\\\\]|\\\\.)*\""), "\"fremd\": 0")
        assertEquals("", (Backup.parse(alt) as Backup.Outcome.Ok).payload.settings.kategorien)
    }
}
