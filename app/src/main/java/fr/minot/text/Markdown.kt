package fr.minot.text

sealed interface Block {
    data class Heading(val level: Int, val text: String) : Block
    data class Paragraph(val text: String) : Block
    data class Item(val depth: Int, val marker: String, val text: String) : Block
    data class Quote(val text: String) : Block
    /** [open] : le modèle n’a pas encore fermé le bloc. */
    data class Code(val language: String, val text: String, val open: Boolean = false) : Block
    data class Table(val header: List<String>, val rows: List<List<String>>, val align: List<Int>) : Block
    data object Rule : Block
}

private val heading = Regex("""^ {0,3}(#{1,6})\s+(.+?)\s*#*$""")
private val item = Regex("""^(\s*)([-*+•]|\d{1,3}[.)])\s+(.*)$""")
private val rule = Regex("""^ {0,3}(?:(?:-\s*){3,}|(?:\*\s*){3,}|(?:_\s*){3,})$""")
private val fence = Regex("""^\s*(`{3,}|~{3,})\s*([^`]*)$""")
private val separator = Regex("""^\s*\|?\s*:?-+:?\s*(?:\|\s*:?-+:?\s*)*\|?\s*$""")

/** Coupe une ligne de tableau. Les barres échappées ou dans du code ne séparent pas les cellules. */
internal fun cells(line: String): List<String> {
    val out = mutableListOf<String>()
    val cell = StringBuilder()
    var code = false
    var i = 0
    val text = line.trim().removePrefix("|")
    while (i < text.length) {
        val c = text[i]
        when {
            c == '\\' && text.getOrNull(i + 1) == '|' -> { cell.append('|'); i++ }
            c == '`' -> { code = !code; cell.append(c) }
            c == '|' && !code -> { out += cell.toString().trim(); cell.clear() }
            else -> cell.append(c)
        }
        i++
    }
    if (cell.isNotBlank()) out += cell.toString().trim()
    return out
}

fun markdown(source: String): List<Block> {
    val lines = source.lines()
    val out = mutableListOf<Block>()
    val paragraph = mutableListOf<String>()
    fun flush() { if (paragraph.isNotEmpty()) { out += Block.Paragraph(paragraph.joinToString("\n")); paragraph.clear() } }
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val opening = fence.find(line)
        if (opening != null) {
            flush()
            val mark = opening.groupValues[1]
            val body = mutableListOf<String>()
            i++
            while (i < lines.size && !(lines[i].trim().startsWith(mark) && lines[i].trim().all { it == mark[0] })) body += lines[i++]
            out += Block.Code(opening.groupValues[2].trim().substringBefore(' ').take(20), body.joinToString("\n"), i >= lines.size)
            i++
            continue
        }
        if ('|' in line && i + 1 < lines.size && '|' in lines[i + 1] && separator.matches(lines[i + 1])) {
            flush()
            val header = cells(line)
            val align = cells(lines[i + 1]).map { if (it.startsWith(":") && it.endsWith(":")) 1 else if (it.endsWith(":")) 2 else 0 }
            val rows = mutableListOf<List<String>>()
            i += 2
            while (i < lines.size && '|' in lines[i] && lines[i].isNotBlank()) {
                val row = cells(lines[i++])
                rows += List(header.size) { row.getOrElse(it) { "" } }
            }
            out += Block.Table(header, rows, List(header.size) { align.getOrElse(it) { 0 } })
            continue
        }
        val title = heading.find(line)
        val entry = item.find(line)
        when {
            line.isBlank() -> flush()
            rule.matches(line) -> { flush(); out += Block.Rule }
            title != null -> { flush(); out += Block.Heading(title.groupValues[1].length, title.groupValues[2]) }
            entry != null -> {
                flush()
                val mark = entry.groupValues[2]
                out += Block.Item((entry.groupValues[1].replace("\t", "    ").length / 2).coerceAtMost(4), if (mark[0].isDigit()) mark.dropLast(1) + "." else "•", entry.groupValues[3])
            }
            line.trimStart().startsWith(">") -> {
                flush()
                val text = line.trimStart().removePrefix(">").trim()
                val last = out.lastOrNull()
                if (last is Block.Quote && i > 0 && lines[i - 1].trimStart().startsWith(">")) out[out.lastIndex] = Block.Quote(last.text + "\n" + text)
                else out += Block.Quote(text)
            }
            // La suite indentée d’une puce appartient à cette puce.
            line.startsWith("  ") && paragraph.isEmpty() && out.lastOrNull() is Block.Item && lines[i - 1].isNotBlank() ->
                out[out.lastIndex] = (out.last() as Block.Item).let { it.copy(text = it.text + "\n" + line.trim()) }
            else -> paragraph += line.trim()
        }
        i++
    }
    flush()
    return out
}

sealed interface Span {
    data class Text(val text: String) : Span
    data class Code(val text: String) : Span
    data class Styled(val style: Style, val children: List<Span>) : Span
    data class Link(val children: List<Span>, val url: String) : Span
    data class Cite(val number: Int) : Span
}
enum class Style { BOLD, ITALIC, STRIKE }

private val tokens = Regex(
    """(`+)(.+?)\1""" +
        """|\*\*(?=\S)(.+?)(?<=\S)\*\*|(?<![\w])__(?=\S)(.+?)(?<=\S)__(?!\w)""" +
        """|~~(?=\S)(.+?)(?<=\S)~~""" +
        """|(?<![*\w])\*(?=[^\s*])([^*\n]+?)(?<=\S)\*(?![*\w])|(?<!\w)_(?=\S)([^_\n]+?)(?<=\S)_(?!\w)""" +
        """|\[([^\[\]]+)]\((https://[^\s()]*(?:\([^\s()]*\)[^\s()]*)*)\)""" +
        """|\[(\d{1,2})](?!\()""" +
        """|(https://[^\s<>«»"|]+)""", RegexOption.DOT_MATCHES_ALL)

/** [sources] est le nombre de sources citables. Au-delà, « [12] » reste du texte. */
fun spans(text: String, sources: Int = 0, depth: Int = 0): List<Span> {
    if (depth > 4) return listOf(Span.Text(text))
    val out = mutableListOf<Span>()
    var cursor = 0
    fun plain(value: String) { if (value.isNotEmpty()) (out.lastOrNull() as? Span.Text)?.let { out[out.lastIndex] = Span.Text(it.text + value) } ?: out.add(Span.Text(value)) }
    for (match in tokens.findAll(text)) {
        plain(text.substring(cursor, match.range.first))
        cursor = match.range.last + 1
        val g = match.groupValues
        fun inner(value: String) = spans(value, sources, depth + 1)
        when {
            g[2].isNotEmpty() -> out += Span.Code(g[2].trim())
            g[3].isNotEmpty() || g[4].isNotEmpty() -> out += Span.Styled(Style.BOLD, inner(g[3] + g[4]))
            g[5].isNotEmpty() -> out += Span.Styled(Style.STRIKE, inner(g[5]))
            g[6].isNotEmpty() || g[7].isNotEmpty() -> out += Span.Styled(Style.ITALIC, inner(g[6] + g[7]))
            g[8].isNotEmpty() -> out += Span.Link(inner(g[8]), g[9])
            g[10].isNotEmpty() -> g[10].toInt().let { if (it in 1..sources) out += Span.Cite(it) else plain(match.value) }
            else -> {
                val url = g[11].trimEnd('.', ',', ';', ':', '!', '?', ')', '*')
                out += Span.Link(listOf(Span.Text(url)), url)
                plain(g[11].drop(url.length))
            }
        }
    }
    plain(text.drop(cursor))
    return out
}

enum class Ink { PLAIN, KEYWORD, STRING, COMMENT, NUMBER }
private val code = Regex(
    """(//[^\n]*|#(?![0-9a-fA-F]{3,8}\b)[^\n]*|/\*.*?(?:\*/|$)|<!--.*?(?:-->|$)|--\s[^\n]*)""" +
        "|(\"\"\".*?(?:\"\"\"|$)|\"(?:\\\\.|[^\"\\\\\\n])*\"?|'(?:\\\\.|[^'\\\\\\n])*'?|`(?:\\\\.|[^`\\\\])*`?)" +
        """|\b(\d+(?:\.\d+)?)\b""" +
        """|\b(abstract|and|as|async|await|break|case|catch|class|const|continue|def|default|do|elif|else|enum|except|export|extends|false|False|final|finally|fn|for|from|fun|func|function|if|import|in|interface|is|lambda|let|match|mut|new|nil|None|not|null|object|or|override|package|pass|print|private|protected|pub|public|raise|return|self|static|struct|super|suspend|switch|this|throw|true|True|try|type|val|var|void|when|while|with|yield|SELECT|FROM|WHERE|INSERT|UPDATE|DELETE|JOIN|GROUP|ORDER|BY|INTO|VALUES)\b""",
    RegexOption.DOT_MATCHES_ALL)

/** Coloration légère, commune aux langages courants. */
fun highlight(source: String): List<Pair<IntRange, Ink>> = code.findAll(source.take(20_000)).map { m ->
    m.range to when {
        m.groupValues[1].isNotEmpty() -> Ink.COMMENT
        m.groupValues[2].isNotEmpty() -> Ink.STRING
        m.groupValues[3].isNotEmpty() -> Ink.NUMBER
        else -> Ink.KEYWORD
    }
}.toList()
