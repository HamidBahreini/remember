package io.github.hamidbahreini.remember.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerHtmlTest {
    @Test
    fun `paragraphs become lines with an empty line between them`() {
        assertEquals("First one.<br><br>Second one, still one line.", AnswerHtml.of("First one.\n\nSecond one,\nstill one line."))
    }

    @Test
    fun `bold and italics stay, headings become bold lines`() {
        assertEquals("<b>Bref</b><br><br><b>bref</b> means <i>short</i>.", AnswerHtml.of("## Bref\n\n**bref** means *short*."))
    }

    @Test
    fun `list items are lines with their marker, after an empty line`() {
        assertEquals(
            "Examples:<br><br>• un <b>bref</b> séjour<br>• en bref<br><br>2. two<br>3. three",
            AnswerHtml.of("Examples:\n\n- un **bref** séjour\n- en bref\n\n2. two\n3. three"),
        )
    }

    @Test
    fun `a nested list follows its item`() {
        assertEquals("• a<br>• b<br>• c", AnswerHtml.of("- a\n  - b\n- c"))
    }

    @Test
    fun `markup in the answer is kept as text, never as HTML`() {
        assertEquals(
            "&lt;script&gt;x&lt;/script&gt;<br><br>a &lt;b&gt; &amp; c, &lt;code&gt; stays text",
            AnswerHtml.of("<script>x</script>\n\na <b> & c, `<code>` stays text"),
        )
    }

    @Test
    fun `a link keeps its text only`() {
        assertEquals("see Larousse", AnswerHtml.of("see [Larousse](https://example.com)"))
    }
}
