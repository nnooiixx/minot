package fr.minot.text

import org.junit.Assert.*
import org.junit.Test

class MarkdownTest {
    @Test fun blocks() {
        val blocks = markdown("""
            # Titre
            Un texte
            sur deux lignes.

            - une
              suite
              - deux
            3. trois
            > cité
            ---
            ```kotlin
            val a = "| pas un tableau |"
            ```
        """.trimIndent())
        assertEquals(Block.Heading(1, "Titre"), blocks[0])
        assertEquals(Block.Paragraph("Un texte\nsur deux lignes."), blocks[1])
        assertEquals(Block.Item(0, "•", "une\nsuite"), blocks[2])
        assertEquals(Block.Item(1, "•", "deux"), blocks[3])
        assertEquals(Block.Item(0, "3.", "trois"), blocks[4])
        assertEquals(Block.Quote("cité"), blocks[5])
        assertEquals(Block.Rule, blocks[6])
        assertEquals(Block.Code("kotlin", "val a = \"| pas un tableau |\""), blocks[7])
    }
    @Test fun tables() {
        val table = markdown("Avant\n| A | B |\n|:--|--:|\n| 1 | `x|y` |\n| 2 |\n\nAprès")
        assertEquals(Block.Table(listOf("A", "B"), listOf(listOf("1", "`x|y`"), listOf("2", "")), listOf(0, 2)), table[1])
        assertEquals(3, table.size)
        assertTrue(markdown("a | b").single() is Block.Paragraph)
    }
    @Test fun streamingNeverFails() {
        val text = "# T\n**gras** et *ital\n```py\nprint(1)\n```\n| a | b |\n|---|---|\n| 1 | 2 |\n- [x](https://a.org) [1]\n"
        for (end in 0..text.length) { markdown(text.take(end)).forEach { if (it is Block.Paragraph) spans(it.text, 3) }; highlight(text.take(end)) }
        assertTrue((markdown("```\n**texte**").single() as Block.Code).open)
    }
    @Test fun inline() {
        assertEquals(listOf(Span.Styled(Style.BOLD, listOf(Span.Text("Simple"))), Span.Text(" et "), Span.Code("précis")), spans("**Simple** et `précis`"))
        assertEquals(listOf(Span.Text("Vrai"), Span.Cite(2), Span.Text(" [9]")), spans("Vrai[2] [9]", 3))
        assertEquals(listOf(Span.Text("2 * 3 * 4 et nom_de_variable")), spans("2 * 3 * 4 et nom_de_variable"))
        assertEquals(Span.Link(listOf(Span.Text("Site")), "https://a.org/b_(c)"), spans("[Site](https://a.org/b_(c))").single())
        assertEquals("https://a.org/x", (spans("Voir https://a.org/x.")[1] as Span.Link).url)
        assertTrue(spans("[clic](javascript:alert(1))").none { it is Span.Link })
        assertEquals(listOf(Span.Text("**")), spans("**"))
    }
    @Test fun colours() {
        val source = "val x = \"for\" // if"
        assertEquals(listOf("val" to Ink.KEYWORD, "\"for\"" to Ink.STRING, "// if" to Ink.COMMENT), highlight(source).map { source.substring(it.first) to it.second })
    }
}
