package io.github.hamidbahreini.remember.review

import io.github.hamidbahreini.remember.review.template.HtmlSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class HtmlSanitizerTest {
    private fun clean(html: String) = HtmlSanitizer.sanitize(html)

    @Test
    fun `plain text and harmless formatting are kept`() {
        assertEquals("la <b>pomme</b> est <i>rouge</i><br>سیب", clean("la <b>pomme</b> est <i>rouge</i><br/>سیب"))
        assertEquals("<div class=\"note\" dir=\"rtl\" lang=\"fa\">متن</div>", clean("<DIV CLASS=\"note\" dir='rtl' lang=fa>متن</div>"))
        assertEquals("l'œuf &amp; l'été", clean("l'œuf &amp; l'été"))
    }

    @Test
    fun `scripts, styles and frames are removed with their content`() {
        assertEquals("ab", clean("a<script>alert(1)</script>b"))
        assertEquals("ab", clean("a<STYLE>body{display:none}</style>b"))
        assertEquals("ab", clean("a<iframe src=\"https://example.com\"></iframe>b"))
        assertEquals("a", clean("a<script>never closed"))
        assertEquals("ab", clean("a<!-- a comment <b> -->b"))
    }

    @Test
    fun `event handlers, inline styles and links are removed, the text stays`() {
        assertEquals("<b>x</b>", clean("<b onclick=\"steal()\" style=\"position:fixed\">x</b>"))
        assertEquals("click", clean("<a href=\"javascript:alert(1)\">click</a>"))
        assertEquals("text", clean("<form action=\"https://example.com\"><input value=\"1\">text</form>"))
    }

    @Test
    fun `an image may only show a file from the media folder`() {
        assertEquals("<img src=\"/media/pomme.webp\" alt=\"apple\">", clean("<img src=\"pomme.webp\" alt=\"apple\" onerror=\"x()\">"))
        assertEquals("<img src=\"/media/ma%20photo.jpg\">", clean("<img src='ma photo.jpg'>"))
        assertEquals("<img src=\"/media/a.png\">", clean("<img src=\"/media/a.png\">"))
        for (bad in listOf("https://example.com/a.png", "//example.com/a.png", "../secret.png", "file:///etc/passwd", "data:image/png;base64,AAAA", "javascript:alert(1)", "a/b.png")) {
            assertEquals("for $bad", "x", clean("x<img src=\"$bad\">"))
        }
        assertNull(HtmlSanitizer.mediaUrl(""))
        assertNull(HtmlSanitizer.mediaUrl(".."))
    }

    @Test
    fun `tags are closed and stray closing tags are dropped`() {
        assertEquals("<div><b>bold</b></div>", clean("<div><b>bold"))
        assertEquals("text", clean("</div>text</b>"))
        assertEquals("<i><b>x</b></i>y", clean("<i><b>x</i>y"))
    }

    @Test
    fun `angle brackets that are not tags are shown as text`() {
        assertEquals("3 &lt; 5 and 7 &gt; 2", clean("3 < 5 and 7 > 2"))
        assertEquals("a &lt;", clean("a <"))
        assertFalse(clean("<scr<script>ipt>alert(1)</script>").contains("<script"))
    }

    @Test
    fun `plain text drops the tags and joins the lines`() {
        assertEquals("la pomme rouge", HtmlSanitizer.plainText("<div>la <b>pomme</b></div><div>rouge</div>"))
        assertEquals("a < b & c", HtmlSanitizer.plainText("a &lt; b &amp; c"))
        assertEquals("", HtmlSanitizer.plainText(" <br> &nbsp; <div></div>"))
    }
}
