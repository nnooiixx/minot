package fr.minot.ui

import org.junit.Assert.*
import org.junit.Test

class ChatTest {
    private val exchanges = (1L..16L).map { ChatMessage(it, "Message $it", it % 2 == 1L) }

    @Test fun recentContextKeepsFourCompleteExchanges() {
        val pairs = exchanges.recentPairs()
        assertEquals(4, pairs.size)
        assertEquals(9L,pairs.first().first().id)
        assertEquals(16L,pairs.last().last().id)
        assertTrue(pairs.all { it.first().fromUser && !it.last().fromUser })
    }
    @Test fun retryHandlesFailuresAndCompleteReplies() {
        val earlier = exchanges.take(14)
        assertEquals(earlier,exchanges.beforeLastQuestion())
        assertEquals(earlier,exchanges.take(15).beforeLastQuestion())
        assertEquals(earlier.recentPairs(),exchanges.take(15).recentPairs())
        assertTrue(emptyList<ChatMessage>().beforeLastQuestion().isEmpty())
    }
    @Test fun longTitlesAndMultilineMessages() {
        val text = "Bonjour\n" + "Minot ".repeat(30)
        val chat = ThreadData(1L,listOf(ChatMessage(1L,text,true)))
        assertEquals(72,chat.title.length)
        assertFalse(chat.title.contains('\n'))
        assertTrue(ThreadData(2L,emptyList()).title.isEmpty())
    }
    @Test fun formattingPreservesCode() {
        assertEquals("Simple et précis",formatted("**Simple** et `précis`").text)
        assertEquals("• Une idée",formatted("- Une idée").text)
        assertEquals("**texte**",formatted("```\n**texte**\n```").text)
    }
}
