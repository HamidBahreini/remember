package io.github.hamidbahreini.remember.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as TextNode
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

/** One block of Markdown, ready to draw. [depth] is the list level (0 outside lists); [marker] is "•" or "3." on an item's first block. */
internal data class MarkdownBlock(val kind: Kind, val text: AnnotatedString, val depth: Int = 0, val marker: String? = null) {
    enum class Kind { Paragraph, Heading, Quote, Code, Rule }
}

/** The direction of [text]'s first letter with a direction (Persian: right to left; French and English: left to right); null if it has none. */
internal fun firstStrongDirection(text: CharSequence): LayoutDirection? {
    for (char in text) {
        when (Character.getDirectionality(char)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return LayoutDirection.Rtl
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return LayoutDirection.Ltr
        }
    }
    return null
}

/**
 * The blocks of [markdown]: paragraphs, headings, list items (with their level and marker), quotes, code and rules,
 * each as text with bold, italic, code and links styled. Raw HTML is shown as written, never run.
 */
internal fun markdownBlocks(markdown: String, codeBackground: Color = Color.Unspecified): List<MarkdownBlock> {
    val blocks = mutableListOf<MarkdownBlock>()
    val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)

    fun AnnotatedString.Builder.inlines(parent: Node) {
        var node = parent.firstChild
        while (node != null) {
            when (node) {
                is TextNode -> append(node.literal)
                is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { inlines(node) }
                is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { inlines(node) }
                is Code -> withStyle(codeStyle) { append(node.literal) }
                is Link -> withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { inlines(node) }
                is Image -> inlines(node) // its description
                is SoftLineBreak -> append(' ')
                is HardLineBreak -> append('\n')
                is HtmlInline -> append(node.literal)
                else -> inlines(node)
            }
            node = node.next
        }
    }

    fun text(node: Node) = buildAnnotatedString { inlines(node) }

    fun walk(parent: Node, depth: Int, quote: Boolean) {
        var node = parent.firstChild
        while (node != null) {
            when (node) {
                is Paragraph -> blocks += MarkdownBlock(if (quote) MarkdownBlock.Kind.Quote else MarkdownBlock.Kind.Paragraph, text(node), depth)
                is Heading -> blocks += MarkdownBlock(MarkdownBlock.Kind.Heading, text(node), depth)
                is BulletList, is OrderedList -> {
                    var number = (node as? OrderedList)?.markerStartNumber ?: 1
                    var item = node.firstChild
                    while (item != null) {
                        if (item is ListItem) {
                            val marker = if (node is OrderedList) "$number." else "•"
                            val first = blocks.size
                            walk(item, depth + 1, quote)
                            if (blocks.size > first) blocks[first] = blocks[first].copy(marker = marker)
                            number++
                        }
                        item = item.next
                    }
                }
                is BlockQuote -> walk(node, depth, quote = true)
                is FencedCodeBlock -> blocks += MarkdownBlock(MarkdownBlock.Kind.Code, AnnotatedString(node.literal.trimEnd('\n')), depth)
                is IndentedCodeBlock -> blocks += MarkdownBlock(MarkdownBlock.Kind.Code, AnnotatedString(node.literal.trimEnd('\n')), depth)
                is HtmlBlock -> blocks += MarkdownBlock(MarkdownBlock.Kind.Paragraph, AnnotatedString(node.literal.trimEnd('\n')), depth)
                is ThematicBreak -> blocks += MarkdownBlock(MarkdownBlock.Kind.Rule, AnnotatedString(""), depth)
                else -> walk(node, depth, quote)
            }
            node = node.next
        }
    }

    walk(Parser.builder().build().parse(markdown), depth = 0, quote = false)
    return blocks
}

/**
 * Markdown as Ask AI's answers come (SPEC §6.4). Each block takes the direction of its own text, so a Persian line
 * reads right to left and a French one left to right, whatever the app's language.
 */
@Composable
fun MarkdownText(markdown: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest
    val blocks = remember(markdown, codeBackground) { markdownBlocks(markdown, codeBackground) }
    val appDirection = LocalLayoutDirection.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (block in blocks) {
            val direction = if (block.kind == MarkdownBlock.Kind.Code) LayoutDirection.Ltr else firstStrongDirection(block.text) ?: appDirection
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Block(block, style)
            }
        }
    }
}

@Composable
private fun Block(block: MarkdownBlock, style: TextStyle) {
    val textStyle = style.copy(textDirection = TextDirection.Content)
    val indent = Modifier.padding(start = (16 * (block.depth - 1).coerceAtLeast(0)).dp)
    when (block.kind) {
        MarkdownBlock.Kind.Heading -> Text(block.text, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content), modifier = indent.fillMaxWidth())
        MarkdownBlock.Kind.Rule -> HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
        MarkdownBlock.Kind.Code -> Box(
            modifier = indent.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp))
                .horizontalScroll(rememberScrollState())
                .padding(12.dp),
        ) {
            Text(block.text, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr))
        }
        MarkdownBlock.Kind.Quote -> Row(modifier = indent.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
            Spacer(Modifier.width(12.dp))
            Item(block, textStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
        }
        MarkdownBlock.Kind.Paragraph -> Item(block, textStyle, indent)
    }
}

/**
 * A paragraph, with its list marker in front if it is the first block of a list item. It takes the whole width, so
 * that its own direction decides which side it starts on (a short English line in the Persian app starts on the left).
 */
@Composable
private fun Item(block: MarkdownBlock, style: TextStyle, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth()) {
        if (block.marker != null) {
            Text(block.marker, style = style, modifier = Modifier.width(24.dp))
        } else if (block.depth > 0) {
            Spacer(Modifier.width(24.dp))
        }
        Text(block.text, style = style, modifier = Modifier.weight(1f))
    }
}
