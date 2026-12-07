package com.paulo.elumem.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.paulo.elumem.chat.DiffLine
import com.paulo.elumem.chat.MdBlock
import com.paulo.elumem.chat.MdInline
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen

/** Renders the inline spans: bold, italic, code, links (open in the browser) and agent names (open their page). */
fun inlineText(spans: List<MdInline>, base: Color = Lumen.Ink, onAgent: (String) -> Unit = {}): AnnotatedString = buildAnnotatedString {
    for (s in spans) when (s) {
        is MdInline.Text -> append(s.text)
        is MdInline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = base)) { append(s.text) }
        is MdInline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(s.text) }
        is MdInline.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.88.em, background = Lumen.Chip, color = Lumen.Ink)) {
            append(" "); append(s.text); append(" ")
        }
        is MdInline.Link -> withLink(
            LinkAnnotation.Url(s.url, TextLinkStyles(SpanStyle(color = Lumen.Accent, textDecoration = TextDecoration.Underline))),
        ) { append(s.text) }
        is MdInline.Name -> withLink(
            LinkAnnotation.Clickable("agent:${s.text}", TextLinkStyles(SpanStyle(color = Lumen.Accent, fontWeight = FontWeight.Bold))) { onAgent(s.text) },
        ) { append(s.text) }
    }
}

/**
 * The markdown blocks of a reply. [style] is [Elumem.type.body] by default; the chat rows pass `reading` for the
 * assistant's replies. Spacing follows the text ([mdGap]): paragraphs breathe, a heading sits closer to what it
 * introduces than to what came before it.
 */
@Composable
fun MarkdownBlocks(blocks: List<MdBlock>, modifier: Modifier = Modifier, style: TextStyle = Elumem.type.body, color: Color = Lumen.Ink, onAgent: (String) -> Unit = {}) {
    Column(modifier) {
        var prev: MdBlock? = null
        for (b in blocks) {
            val gap = mdGap(prev, b)
            if (gap > 0.dp) Spacer(Modifier.height(gap))
            MdBlockView(b, style, color, onAgent)
            prev = b
        }
    }
}

/** The space above [b] when it follows [prev] (null: [b] is the first block, no space). */
internal fun mdGap(prev: MdBlock?, b: MdBlock): Dp = when {
    prev == null -> 0.dp
    b is MdBlock.Heading -> 18.dp
    prev is MdBlock.Heading -> 8.dp
    else -> 12.dp
}

@Composable
private fun MdBlockView(b: MdBlock, style: TextStyle, color: Color, onAgent: (String) -> Unit) {
    when (b) {
        is MdBlock.Para -> Text(
            inlineText(b.lines.flatMapIndexed { i, l -> if (i == 0) l else listOf(MdInline.Text("\n")) + l }, color, onAgent),
            style = style, color = color,
        )
        is MdBlock.Heading -> Text(
            inlineText(b.inlines, color, onAgent),
            style = style.copy(
                fontSize = when (b.level) { 1 -> 20.sp; 2 -> 18.sp; else -> style.fontSize },
                lineHeight = when (b.level) { 1 -> 28.sp; 2 -> 26.sp; else -> style.lineHeight },
                fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.01).em,
            ),
            color = color,
        )
        is MdBlock.Code -> CodeCard(b.label, b.text.lines())
        MdBlock.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Lumen.Hairline))
        is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(Lumen.AccentLine))
            MarkdownBlocks(b.blocks, Modifier.padding(start = 12.dp), style, Lumen.Ink2, onAgent)
        }
        is MdBlock.Bullets -> {
            // The type scale centers text in its line box, so the dot goes on the middle of the first line.
            val line = lineHeightDp(style)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                b.items.forEachIndexed { i, item ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (b.numbered) {
                            Text("${i + 1}.", style = style.copy(fontWeight = FontWeight.Bold), color = Lumen.Accent, modifier = Modifier.widthIn(min = 16.dp))
                        } else {
                            Box(Modifier.padding(top = ((line - 6.dp) / 2).coerceAtLeast(0.dp)).size(6.dp).background(Lumen.Accent, CircleShape))
                        }
                        Text(inlineText(item, color, onAgent), style = style, color = color, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        is MdBlock.Table -> TableView(b, onAgent)
        is MdBlock.Diff -> DiffCard(b.file, b.hunks)
        is MdBlock.File -> CodeCard(b.label, b.lines, first = b.first)
    }
}

/** The height of one line of [style] in dp, following the font scale. */
@Composable
private fun lineHeightDp(style: TextStyle): Dp {
    val density = LocalDensity.current
    return with(density) {
        when {
            style.lineHeight.isSp -> style.lineHeight.toDp()
            style.fontSize.isSp -> style.fontSize.toDp() * 1.4f
            else -> 22.dp
        }
    }
}

@Composable
private fun CodeCard(label: String, lines: List<String>, first: Int? = null) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Lumen.Code)) {
        if (label.isNotBlank()) Text(label, style = Elumem.type.meta, color = Lumen.Muted, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp)) {
            if (first != null) {
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 12.dp)) {
                    lines.indices.forEach { Text("${first + it}", style = Elumem.type.mono, color = Lumen.Muted.copy(alpha = .8f)) }
                }
            }
            Text(lines.joinToString("\n"), style = Elumem.type.mono, color = Lumen.Ink, softWrap = false)
        }
    }
}

@Composable
private fun DiffCard(file: String, hunks: List<List<DiffLine>>) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Lumen.Code)) {
        Text(file, style = Elumem.type.meta, color = Lumen.Ink2, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp))
        Column(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            hunks.forEachIndexed { h, hunk ->
                if (h > 0) Text("⋯", style = Elumem.type.mono, color = Lumen.Muted, modifier = Modifier.padding(horizontal = 12.dp))
                for (l in hunk) {
                    val bg = when (l.sign) { '+' -> Lumen.DiffAddBg; '-' -> Lumen.DiffDelBg; else -> Color.Transparent }
                    val fg = when (l.sign) { '+' -> Lumen.DiffAddInk; '-' -> Lumen.DiffDelInk; else -> Lumen.Ink2 }
                    Text("${l.sign} ${l.text}", style = Elumem.type.mono, color = fg, softWrap = false, modifier = Modifier.background(bg).padding(horizontal = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun TableView(b: MdBlock.Table, onAgent: (String) -> Unit) {
    val cols = b.rows.maxOfOrNull { it.size } ?: 0
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Lumen.Surface)
            .horizontalScroll(rememberScrollState()),
    ) {
        for (c in 0 until cols) {
            Column(Modifier.width(IntrinsicSize.Max)) {
                b.rows.forEachIndexed { r, row ->
                    val cell = row.getOrNull(c).orEmpty()
                    Text(
                        inlineText(cell, Lumen.Ink, onAgent),
                        style = if (r == 0) Elumem.type.label else Elumem.type.caption,
                        color = if (r == 0) Lumen.Ink else Lumen.Ink2,
                        softWrap = false,
                        modifier = Modifier.fillMaxWidth()
                            .background(if (r == 0) Lumen.Chip else if (r % 2 == 0) Lumen.Ground else Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}
