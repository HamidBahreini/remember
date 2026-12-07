package io.github.hamidbahreini.remember.ui.components

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Ask AI's Markdown (SPEC §6.4): the blocks, the styles and the direction of each block. */
class MarkdownTest {

    private fun kinds(markdown: String) = markdownBlocks(markdown).map { it.kind }

    @Test
    fun `bold, italic and code are styled, and line breaks inside a paragraph become spaces`() {
        val block = markdownBlocks("Le mot **bref** veut dire *court*,\nnoté `adj.`").single()
        assertEquals(MarkdownBlock.Kind.Paragraph, block.kind)
        assertEquals("Le mot bref veut dire court, noté adj.", block.text.text)
        fun styleOf(word: String) = block.text.spanStyles.single { block.text.text.substring(it.start, it.end) == word }.item
        assertEquals(FontWeight.Bold, styleOf("bref").fontWeight)
        assertEquals(FontStyle.Italic, styleOf("court").fontStyle)
        assertEquals(FontFamily.Monospace, styleOf("adj.").fontFamily)
    }

    @Test
    fun `list items carry their marker and level`() {
        val blocks = markdownBlocks("- un\n- deux\n  - deux et demi\n\n3. trois\n4. quatre")
        assertEquals(listOf("un", "deux", "deux et demi", "trois", "quatre"), blocks.map { it.text.text })
        assertEquals(listOf("•", "•", "•", "3.", "4."), blocks.map { it.marker })
        assertEquals(listOf(1, 1, 2, 1, 1), blocks.map { it.depth })
    }

    @Test
    fun `a second paragraph in an item has no marker of its own`() {
        val blocks = markdownBlocks("1. first\n\n   more about it\n2. second")
        assertEquals(listOf("1.", null, "2."), blocks.map { it.marker })
        assertEquals(listOf(1, 1, 1), blocks.map { it.depth })
    }

    @Test
    fun `headings, quotes, code and rules are their own blocks`() {
        assertEquals(
            listOf(MarkdownBlock.Kind.Heading, MarkdownBlock.Kind.Quote, MarkdownBlock.Kind.Code, MarkdownBlock.Kind.Rule, MarkdownBlock.Kind.Paragraph),
            kinds("## Le passé composé\n\n> Une citation\n\n```\nj'ai mangé\n```\n\n---\n\nFin."),
        )
        assertEquals("j'ai mangé", markdownBlocks("```\nj'ai mangé\n```").single().text.text)
    }

    @Test
    fun `raw HTML is shown as written`() {
        assertEquals("<script>alert(1)</script>", markdownBlocks("<script>alert(1)</script>").single().text.text)
        assertEquals("a <b>b</b> c", markdownBlocks("a <b>b</b> c").single().text.text)
    }

    @Test
    fun `each block takes the direction of its first letter`() {
        assertEquals(LayoutDirection.Rtl, firstStrongDirection("سیب یعنی apple"))
        assertEquals(LayoutDirection.Ltr, firstStrongDirection("« pomme » یعنی سیب"))
        assertEquals(LayoutDirection.Rtl, firstStrongDirection("1. «سیب»"))
        assertNull(firstStrongDirection("1, 2, 3 ?"))
    }
}
