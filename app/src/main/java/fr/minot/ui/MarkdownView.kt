package fr.minot.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.minot.ai.runs
import fr.minot.text.*
import fr.minot.ui.theme.*

internal fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Groak", text))
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copié", Toast.LENGTH_SHORT).show()
}

/** Ouvre le menu de partage d’Android. L’application choisie reçoit uniquement ce texte. */
internal fun shareText(context: Context, text: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(android.content.Intent.createChooser(send, null)) }
}

private class Palette(val link: Color, val code: Color, val onLink: Color)

private fun AnnotatedString.Builder.write(spans: List<Span>, palette: Palette, open: (String) -> Unit, cite: (Int) -> Unit) {
    for (span in spans) when (span) {
        is Span.Text -> append(span.text)
        is Span.Code -> withStyle(SpanStyle(fontFamily = Mono, background = palette.code, fontSize = 14.5.sp)) { append(span.text) }
        is Span.Styled -> withStyle(when (span.style) {
            Style.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
            Style.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
            Style.STRIKE -> SpanStyle(textDecoration = TextDecoration.LineThrough)
        }) { write(span.children, palette, open, cite) }
        is Span.Link -> withLink(LinkAnnotation.Clickable("lien", TextLinkStyles(SpanStyle(color = palette.link, textDecoration = TextDecoration.Underline))) { open(span.url) }) {
            write(span.children, palette, open, cite)
        }
        is Span.Cite -> withLink(LinkAnnotation.Clickable("source ${span.number}",
            TextLinkStyles(SpanStyle(color = palette.link, background = palette.onLink, fontWeight = FontWeight.Bold, fontSize = 12.5.sp))) { cite(span.number) }) {
            append("\u00a0${span.number}\u00a0")
        }
    }
}

@Composable
private fun rich(text: String, sources: Int, cite: (Int) -> Unit): AnnotatedString {
    val context = LocalContext.current
    val palette = Palette(colors.primary, colors.surfaceVariant, colors.primaryContainer)
    val go by rememberUpdatedState(cite)
    return remember(text, sources, palette.link, palette.code) {
        buildAnnotatedString { write(spans(text, sources), palette, { openPage(context, it) }, { go(it) }) }
    }
}

@Composable
internal fun MarkdownText(source: String, sources: Int = 0, cite: (Int) -> Unit = {}) {
    val blocks = remember(source) { markdown(source) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is Block.Heading -> Text(rich(block.text, sources, cite), Modifier.padding(top = 4.dp),
                    style = when (block.level) { 1 -> fonts.headlineSmall; 2 -> fonts.titleLarge; else -> fonts.titleMedium.copy(fontSize = 17.sp) })
                is Block.Paragraph -> Text(rich(block.text, sources, cite), style = fonts.bodyLarge)
                is Block.Item -> Row(Modifier.padding(start = (block.depth * 16).dp)) {
                    Text(block.marker, Modifier.widthIn(min = 18.dp).padding(end = 6.dp), style = fonts.bodyLarge, color = colors.primary)
                    Text(rich(block.text, sources, cite), Modifier.weight(1f), style = fonts.bodyLarge)
                }
                is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(4.dp).fillMaxHeight().background(colors.primary))
                    Text(rich(block.text, sources, cite), Modifier.padding(start = 12.dp), style = fonts.bodyLarge, color = colors.onSurfaceVariant)
                }
                is Block.Code -> if (block.runs() || block.open && block.language.equals("html", true)) AppCard(block.text, !block.open) { CodeBlock(block) } else CodeBlock(block)
                is Block.Table -> TableBlock(block, sources, cite)
                Block.Rule -> HorizontalDivider(Modifier.padding(vertical = 6.dp), color = colors.outlineVariant)
            }
        }
    }
}

@Composable
private fun CodeBlock(block: Block.Code) {
    val context = LocalContext.current
    val touch = rememberTouch()
    val dark = Night.current
    val text = remember(block.text, dark) {
        buildAnnotatedString {
            append(block.text)
            highlight(block.text).forEach { (range, ink) ->
                val tint = when (ink) {
                    Ink.KEYWORD -> if (dark) 0xFF7BE36E else 0xFF0B7A3E
                    Ink.STRING -> if (dark) 0xFFE4F24A else 0xFF6B7A00
                    Ink.NUMBER -> if (dark) 0xFF7FDDBE else 0xFF00786B
                    Ink.COMMENT -> if (dark) 0xFF9A959B else 0xFF766D66
                    Ink.PLAIN -> return@forEach
                }
                addStyle(SpanStyle(color = Color(tint)), range.first, range.last + 1)
            }
        }
    }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainerHigh)
        .border(1.dp, colors.outlineVariant, MaterialTheme.shapes.medium)) {
        DisableSelection {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Caption(block.language.ifBlank { "code" }) }
                Action(Glyph.COPY, "Copier le code", tint = colors.onSurfaceVariant) { touch.tick(); copyText(context, block.text) }
            }
        }
        Text(text, Modifier.horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            style = fonts.bodyMedium.copy(fontFamily = Mono, fontSize = 13.sp, lineHeight = 19.sp), softWrap = false)
    }
}

@Composable
private fun TableBlock(table: Block.Table, sources: Int, cite: (Int) -> Unit) {
    // Largeur fixée d’après le contenu : toutes les lignes restent alignées pendant le défilement.
    val widths = remember(table) {
        table.header.indices.map { column ->
            val longest = (table.rows.map { it[column] } + table.header[column]).maxOf { cell -> cell.replace(Regex("[*`_]"), "").length }
            (longest * 8 + 26).coerceIn(64, 220).dp
        }
    }
    Column(Modifier.clip(MaterialTheme.shapes.medium).border(1.dp, colors.outlineVariant, MaterialTheme.shapes.medium).horizontalScroll(rememberScrollState())) {
        (listOf(table.header) + table.rows).forEachIndexed { index, row ->
            if (index > 0) Box(Modifier.width(widths.fold(0.dp) { a, b -> a + b }).height(1.dp).background(colors.outlineVariant))
            Row(Modifier.background(if (index == 0) colors.surfaceVariant else Color.Transparent).height(IntrinsicSize.Min)) {
                row.forEachIndexed { column, cell ->
                    Text(rich(cell, sources, cite), Modifier.width(widths[column]).padding(horizontal = 12.dp, vertical = 9.dp),
                        style = if (index == 0) fonts.titleSmall else fonts.bodyMedium,
                        textAlign = when (table.align[column]) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start })
                }
            }
        }
    }
}
