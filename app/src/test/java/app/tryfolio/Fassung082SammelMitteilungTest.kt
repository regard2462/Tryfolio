package app.tryfolio

import app.tryfolio.data.WidgetZiel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Tap on „6 neue Schlagzeilen“ (6 new headlines): the target carries all headlines of the notification, the page shows exactly these.
class Fassung082SammelMitteilungTest {
    private val ids = (1..6).map { "https://beispiel.test/artikel/$it" }

    @Test
    fun targetWithSixIdsIsAccepted() {
        val ziel = WidgetZiel.messagesFor(ids)
        assertEquals(ziel, WidgetZiel.verify(ziel))
        assertEquals(6, ziel.substringAfter("nachricht/").split(',').size)
    }

    @Test
    fun singleTargetStaysSame() {
        assertEquals("nachricht/" + WidgetZiel.newsItemId(ids[0]), WidgetZiel.messageFor(ids[0]))
        assertEquals(WidgetZiel.messageFor(ids[0]), WidgetZiel.verify(WidgetZiel.messageFor(ids[0])))
    }

    @Test
    fun atMostTwentyIds() {
        val viele = (1..40).map { "https://beispiel.test/a/$it" }
        assertEquals(20, WidgetZiel.messagesFor(viele).substringAfter("nachricht/").split(',').size)
        assertEquals(WidgetZiel.messagesFor(viele), WidgetZiel.verify(WidgetZiel.messagesFor(viele)))
    }

    @Test
    fun invalidIdsAreDiscarded() {
        assertNull(WidgetZiel.verify("nachricht/abc,,def"))
        assertNull(WidgetZiel.verify("nachricht/ABC,def"))
        assertNull(WidgetZiel.verify("nachricht/"))
    }
}
