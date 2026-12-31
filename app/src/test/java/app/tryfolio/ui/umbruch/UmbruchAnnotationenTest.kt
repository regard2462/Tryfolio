package app.tryfolio.ui.umbruch

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.appendInlineContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class UmbruchAnnotationenTest {

    // Legend row as in the comparison table: dot as inline content, then the name with parenthesis
    private fun drawExportLegend() = buildAnnotatedString {
        appendInlineContent("punkt", "●")
        append(" ")
        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
        append("Depot")
        pop()
        append(" Rendite (hoechstens 80 %)")
        addLink(LinkAnnotation.Url("https://example.org"), 2, 7)
    }

    @Test fun textUnchangedWithoutPositions() {
        val t = drawExportLegend()
        assertSame(t, withLineBreaks(t, emptyList()))
    }

    @Test fun wrappingKeepsInlineContentSpansAndLinks() {
        val t = drawExportLegend()
        val stelle = t.text.indexOf("(") - 1
        val u = withLineBreaks(t, listOf(stelle))
        assertEquals(t.text.length, u.text.length)
        assertEquals('\n', u.text[stelle])
        val inline = u.getStringAnnotations(0, u.length)
        assertEquals(t.getStringAnnotations(0, t.length).map { Triple(it.tag, it.start, it.end) }, inline.map { Triple(it.tag, it.start, it.end) })
        assertEquals(1, inline.size)
        assertEquals("punkt", inline[0].item)
        assertEquals(t.spanStyles.map { it.start to it.end }, u.spanStyles.map { it.start to it.end })
        val links = u.getLinkAnnotations(0, u.length)
        assertEquals(1, links.size)
        assertEquals(2 to 7, links[0].start to links[0].end)
    }
}
