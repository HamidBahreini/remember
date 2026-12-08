package io.github.hamidbahreini.remember.ai

import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

/**
 * An AI answer (Markdown) as the text of a card field for "Save to card": bold, italics and line breaks only. Field
 * values are HTML on the card, and the note editor shows them as they are stored, so paragraphs and list items become
 * `<br>`-separated lines ("• " or "1. " in front of an item) instead of `<p>` and `<li>` blocks. Everything else is
 * kept as escaped text: an answer can't put markup of its own into a card.
 */
object AnswerHtml {
    private val parser: Parser = Parser.builder().build()

    fun of(markdown: String): String {
        val lines = mutableListOf<Line>()
        blocks(parser.parse(markdown), lines, gap = false)
        return buildString {
            lines.forEachIndexed { index, line ->
                if (index > 0) append(if (line.gapBefore) "<br><br>" else "<br>")
                append(line.html)
            }
        }
    }

    /** One line of the field, and whether an empty line comes before it (a new paragraph). */
    private data class Line(val html: String, val gapBefore: Boolean)

    private fun blocks(parent: Node, lines: MutableList<Line>, gap: Boolean) {
        var child = parent.firstChild
        var first = true
        while (child != null) {
            block(child, lines, gapBefore = gap || !first, prefix = "")
            first = false
            child = child.next
        }
    }

    private fun block(node: Node, lines: MutableList<Line>, gapBefore: Boolean, prefix: String) {
        when (node) {
            is Paragraph -> lines += Line(prefix + inline(node), gapBefore)
            is Heading -> lines += Line("$prefix<b>${inline(node)}</b>", gapBefore)
            is FencedCodeBlock -> literal(node.literal, lines, gapBefore)
            is IndentedCodeBlock -> literal(node.literal, lines, gapBefore)
            is HtmlBlock -> literal(node.literal, lines, gapBefore)
            is ThematicBreak -> Unit
            is BulletList -> items(node, lines, gapBefore) { "• " }
            is OrderedList -> {
                val start = node.markerStartNumber ?: 1
                items(node, lines, gapBefore) { index -> "${start + index}. " }
            }
            else -> blocks(node, lines, gapBefore) // a quote, or anything new: its blocks
        }
    }

    /** A list's items, one line each; the marker goes before the item's first line, and a nested list follows it. */
    private fun items(list: Node, lines: MutableList<Line>, gapBefore: Boolean, marker: (Int) -> String) {
        var item = list.firstChild
        var index = 0
        while (item != null) {
            if (item is ListItem) {
                var child = item.firstChild
                var first = true
                while (child != null) {
                    block(child, lines, gapBefore = gapBefore && index == 0 && first, prefix = if (first) marker(index) else "")
                    first = false
                    child = child.next
                }
                index++
            }
            item = item.next
        }
    }

    private fun literal(text: String, lines: MutableList<Line>, gapBefore: Boolean) {
        text.trimEnd('\n').lines().forEachIndexed { index, line -> lines += Line(escape(line), gapBefore && index == 0) }
    }

    private fun inline(node: Node): String = buildString {
        var child = node.firstChild
        while (child != null) {
            append(
                when (child) {
                    is Text -> escape(child.literal)
                    is Code -> escape(child.literal)
                    is HtmlInline -> escape(child.literal)
                    is StrongEmphasis -> "<b>${inline(child)}</b>"
                    is Emphasis -> "<i>${inline(child)}</i>"
                    is SoftLineBreak -> " "
                    is HardLineBreak -> "<br>"
                    else -> inline(child) // a link keeps its text; its address isn't kept
                },
            )
            child = child.next
        }
    }

    private fun escape(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
