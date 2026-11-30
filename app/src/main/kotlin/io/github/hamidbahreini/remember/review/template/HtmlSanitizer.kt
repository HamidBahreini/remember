package io.github.hamidbahreini.remember.review.template

/**
 * Cleans the HTML of a note field before it is shown on a card.
 *
 * Field content comes from me, from imports and from AI, so it is treated as untrusted:
 * only harmless formatting tags and attributes are kept. Scripts, styles, frames, links and
 * event handlers are removed, and images may only point to files in the app's media folder.
 */
object HtmlSanitizer {
    private val AllowedTags = setOf(
        "b", "i", "u", "s", "em", "strong", "mark", "small", "sub", "sup", "br", "hr", "wbr",
        "div", "span", "p", "ul", "ol", "li", "blockquote", "code", "pre", "h2", "h3", "h4",
        "ruby", "rt", "rp", "table", "thead", "tbody", "tr", "td", "th", "img",
    )
    private val VoidTags = setOf("br", "hr", "wbr", "img")

    /** These are dropped together with everything inside them. */
    private val DroppedWithContent = setOf("script", "style", "iframe", "object", "embed", "noscript", "template", "svg", "math", "head", "title")
    private val AllowedAttributes = setOf("class", "dir", "lang", "alt", "colspan", "rowspan")

    private val Attribute = Regex("""([A-Za-z_:][-A-Za-z0-9_:.]*)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+)))?""")
    private val MediaFileName = Regex("""[^/\\:?#<>"'%\u0000-\u001f]+""")

    fun sanitize(html: String): String {
        val out = StringBuilder(html.length + 16)
        val open = ArrayDeque<String>()
        var i = 0
        while (i < html.length) {
            val c = html[i]
            if (c != '<') {
                out.append(if (c == '>') "&gt;" else c)
                i++
                continue
            }
            if (html.startsWith("<!--", i)) {
                val end = html.indexOf("-->", i + 4)
                i = if (end < 0) html.length else end + 3
                continue
            }
            val close = html.indexOf('>', i + 1)
            val tag = if (close < 0) null else parseTag(html.substring(i + 1, close))
            if (tag == null) { // a lone "<", not a tag
                out.append("&lt;")
                i++
                continue
            }
            i = close + 1
            when {
                tag.name in DroppedWithContent -> {
                    if (!tag.closing && !tag.selfClosing) {
                        val end = Regex("</\\s*${tag.name}\\s*>", RegexOption.IGNORE_CASE).find(html, i)
                        i = end?.range?.last?.plus(1) ?: html.length
                    }
                }
                tag.name !in AllowedTags -> Unit // the tag goes, its text stays
                tag.closing -> {
                    // Close it only if it is open; close anything opened inside it first.
                    if (tag.name in open) {
                        while (true) {
                            val top = open.removeLast()
                            out.append("</").append(top).append('>')
                            if (top == tag.name) break
                        }
                    }
                }
                else -> {
                    val attributes = cleanAttributes(tag)
                    if (tag.name == "img" && "src" !in attributes) continue // an image without a local file is dropped
                    out.append('<').append(tag.name)
                    for ((name, value) in attributes) out.append(' ').append(name).append("=\"").append(escapeAttribute(value)).append('"')
                    out.append('>')
                    if (tag.name !in VoidTags) open.addLast(tag.name)
                }
            }
        }
        while (open.isNotEmpty()) out.append("</").append(open.removeLast()).append('>')
        return out.toString()
    }

    /** The text of [html] without any tags, with the common entities turned back into characters. */
    fun plainText(html: String): String =
        sanitize(html)
            .replace(Regex("<(br|/div|/p|/li|hr)[^>]*>"), " ")
            .replace(Regex("<[^>]*>"), "")
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
            // Also the non-breaking spaces of French punctuation ("prêts ?"): plain text has plain spaces.
            .replace(Regex("[\\s\u00A0\u202F]+"), " ")
            .trim()

    fun escapeAttribute(value: String): String =
        value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")

    /** The address of a media file inside the card page, or null if [fileName] is not a plain file name. */
    fun mediaUrl(fileName: String): String? {
        val name = fileName.trim()
        if (name.isEmpty() || name == "." || name == ".." || !MediaFileName.matches(name)) return null
        return "/media/" + java.net.URLEncoder.encode(name, Charsets.UTF_8).replace("+", "%20")
    }

    private class Tag(val name: String, val closing: Boolean, val selfClosing: Boolean, val attributeText: String)

    private val TagPattern = Regex("""^(/?)([A-Za-z][A-Za-z0-9]*)(\s[\s\S]*?)?(/?)$""")

    /** Parses the text between "<" and ">"; null if it is not a tag (for example "3 < 5 > 2"). */
    private fun parseTag(inside: String): Tag? {
        val match = TagPattern.find(inside.trim()) ?: return null
        return Tag(
            name = match.groupValues[2].lowercase(),
            closing = match.groupValues[1] == "/",
            selfClosing = match.groupValues[4] == "/",
            attributeText = match.groupValues[3],
        )
    }

    private fun cleanAttributes(tag: Tag): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (match in Attribute.findAll(tag.attributeText)) {
            val name = match.groupValues[1].lowercase()
            val value = match.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty()
            when {
                name in AllowedAttributes -> result[name] = value
                name == "src" && tag.name == "img" -> mediaUrl(value.removePrefix("/media/"))?.let { result[name] = it }
            }
        }
        return result
    }
}
