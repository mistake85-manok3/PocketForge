package space.pocketforge.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresentationBuilderTest {

    private fun slide(heading: String, bullets: List<String> = listOf("тезис")) =
        DeckSlide(kicker = "раздел", heading = heading, text = "пояснение", bullets = bullets)

    @Test
    fun `страница содержит обложку, слайды и финал`() {
        val html = PresentationBuilder.build("Тестовая тема", "Короткое описание", listOf(slide("Первый"), slide("Второй")))
        assertTrue(html.contains("Тестовая тема"))
        assertTrue(html.contains("Короткое описание"))
        assertTrue(html.contains("Первый"))
        assertTrue(html.contains("Второй"))
        assertTrue(html.contains("Спасибо"))
        assertTrue(html.contains("<script>"))
    }

    @Test
    fun `спецсимволы экранируются`() {
        val html = PresentationBuilder.build("<b>Тема</b>", "\"кавычки\" & амперсанд", listOf(slide("<script>alert(1)</script>")))
        assertFalse(html.contains("<b>Тема</b>"))
        assertTrue(html.contains("&lt;b&gt;Тема&lt;/b&gt;"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertFalse(html.contains("\"кавычки\""))
    }

    @Test
    fun `число слайдов ограничено`() {
        val slides = (1..40).map { slide("Слайд $it") }
        val html = PresentationBuilder.build("Тема", "", slides)
        val sectionCount = Regex("<section class=\"slide").findAll(html).count()
        assertEquals(PresentationBuilder.MAX_SLIDES + 2, sectionCount)
    }

    @Test
    fun `число тезисов на слайде ограничено`() {
        val html = PresentationBuilder.build("Тема", "", listOf(slide("Много", (1..20).map { "тезис $it" })))
        val itemCount = Regex("<li>").findAll(html).count()
        assertEquals(PresentationBuilder.MAX_BULLETS, itemCount)
    }

    @Test
    fun `пустые тезисы и текст не ломают вёрстку`() {
        val html = PresentationBuilder.build("Тема", "  ", listOf(DeckSlide("", "Заголовок", "", listOf("", "  "))))
        assertTrue(html.contains("<h2>Заголовок</h2>"))
        assertFalse(html.contains("<li></li>"))
    }

    @Test
    fun `длинный заголовок обложки сокращается`() {
        val html = PresentationBuilder.build("о".repeat(200), "", emptyList())
        assertTrue(html.contains("…"))
    }
}
