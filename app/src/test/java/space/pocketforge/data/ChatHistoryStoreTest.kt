package space.pocketforge.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHistoryStoreTest {

    private fun history(count: Int): List<StoredMessage> =
        (1..count).map { index ->
            StoredMessage(if (index % 2 == 1) "user" else "assistant", "сообщение $index")
        }

    @Test
    fun `короткая история сохраняется целиком`() {
        val messages = history(5)
        assertEquals(messages, ChatHistoryStore.trim(messages, max = 10))
    }

    @Test
    fun `длинная история обрезается до последних сообщений`() {
        val messages = history(300)
        val trimmed = ChatHistoryStore.trim(messages, max = 200)
        assertEquals(200, trimmed.size)
        assertEquals("сообщение 101", trimmed.first().text)
        assertEquals("сообщение 300", trimmed.last().text)
    }

    @Test
    fun `нулевой лимит очищает историю`() {
        assertTrue(ChatHistoryStore.trim(history(10), max = 0).isEmpty())
    }

    @Test
    fun `лимит по умолчанию не меньше одной страницы диалога`() {
        assertTrue(ChatHistoryStore.MAX_MESSAGES >= 100)
        val messages = history(ChatHistoryStore.MAX_MESSAGES + 5)
        assertEquals(ChatHistoryStore.MAX_MESSAGES, ChatHistoryStore.trim(messages).size)
    }

    @Test
    fun `обрезка не меняет порядок ролей`() {
        val trimmed = ChatHistoryStore.trim(history(4), max = 2)
        assertEquals(listOf("user", "assistant"), trimmed.map { it.role })
    }
}
