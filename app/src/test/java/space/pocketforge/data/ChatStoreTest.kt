package space.pocketforge.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatStoreTest {

    private fun history(count: Int): List<StoredMessage> =
        (1..count).map { index ->
            StoredMessage(if (index % 2 == 1) "user" else "assistant", "сообщение $index", index.toLong())
        }

    @Test
    fun `короткая история сохраняется целиком`() {
        val messages = history(5)
        assertEquals(messages, ChatStore.trim(messages, max = 10))
    }

    @Test
    fun `длинная история обрезается до последних сообщений`() {
        val trimmed = ChatStore.trim(history(300), max = 200)
        assertEquals(200, trimmed.size)
        assertEquals("сообщение 101", trimmed.first().text)
        assertEquals("сообщение 300", trimmed.last().text)
    }

    @Test
    fun `нулевой лимит очищает историю`() {
        assertTrue(ChatStore.trim(history(10), max = 0).isEmpty())
    }

    @Test
    fun `заголовок берётся из первого сообщения и обрезается`() {
        assertEquals("Привет", ChatStore.titleFrom("Привет"))
        assertEquals("Создай файл", ChatStore.titleFrom("Создай \n файл"))
        assertEquals(ChatStore.DEFAULT_TITLE, ChatStore.titleFrom("   "))
        val long = "а".repeat(100)
        val title = ChatStore.titleFrom(long)
        assertTrue(title.length <= ChatStore.MAX_TITLE_LENGTH + 1)
        assertTrue(title.endsWith("…"))
    }

    @Test
    fun `метка времени форматируется до секунд в UTC`() {
        // 2026-11-30 08:00:05 UTC
        assertEquals("2026-11-30 08:00:05", ChatStore.formatTimestamp(1796025605000L))
    }

    @Test
    fun `сообщение для модели содержит метку времени`() {
        val message = StoredMessage("user", "привет", 1796025605000L)
        assertEquals("[2026-11-30 08:00:05 UTC] привет", ChatStore.forModel(message))
        assertEquals("привет", ChatStore.forModel(StoredMessage("user", "привет", 0L)))
    }

    @Test
    fun `часы показывают время до секунд`() {
        val clock = ChatStore.formatClock(1796025605000L)
        assertTrue(Regex("\\d{2}:\\d{2}:\\d{2}").matches(clock))
    }

    @Test
    fun `свежие сообщения дают время последней активности чата`() {
        val session = ChatSession(
            id = "1", title = "Чат", projectRootUri = null,
            modelId = "m", baseUrl = "https://x", protocol = "openai",
            createdAt = 1, updatedAt = 2,
            messages = listOf(StoredMessage("user", "a", 5), StoredMessage("assistant", "b", 9))
        )
        assertEquals(9, session.lastActivity)
    }
}
