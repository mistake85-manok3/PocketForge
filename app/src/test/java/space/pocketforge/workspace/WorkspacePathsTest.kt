package space.pocketforge.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspacePathsTest {

    @Test
    fun `обычный путь разбирается на сегменты`() {
        assertEquals(listOf("src", "main", "App.kt"), WorkspacePaths.segments("src/main/App.kt"))
    }

    @Test
    fun `слэши по краям и обратные слэши нормализуются`() {
        assertEquals(listOf("docs", "readme.md"), WorkspacePaths.segments("/docs\\readme.md/"))
    }

    @Test
    fun `корень даёт пустой список сегментов`() {
        assertTrue(WorkspacePaths.segments("").isEmpty())
        assertTrue(WorkspacePaths.segments("   ").isEmpty())
        assertTrue(WorkspacePaths.segments("/").isEmpty())
    }

    @Test
    fun `выход за корень запрещён`() {
        assertFalse(WorkspacePaths.isValid("../secret.txt"))
        assertFalse(WorkspacePaths.isValid("src/../../etc/passwd"))
        assertFalse(WorkspacePaths.isValid("src/./file.txt"))
    }

    @Test
    fun `скрытые и служебные пути запрещены`() {
        assertFalse(WorkspacePaths.isValid(".git/config"))
        assertFalse(WorkspacePaths.isValid("src/.env"))
        assertFalse(WorkspacePaths.isValid(WorkspacePaths.BACKUP_DIRECTORY + "/x.bak"))
    }

    @Test
    fun `пустые сегменты запрещены`() {
        assertFalse(WorkspacePaths.isValid("src//file.txt"))
    }

    @Test
    fun `имя файла и родительский путь считаются верно`() {
        assertEquals("App.kt", WorkspacePaths.fileName("src/main/App.kt"))
        assertEquals("src/main", WorkspacePaths.parentPath("src/main/App.kt"))
        assertEquals("", WorkspacePaths.parentPath("readme.md"))
    }

    @Test
    fun `нормальные пути считаются допустимыми`() {
        assertTrue(WorkspacePaths.isValid("readme.md"))
        assertTrue(WorkspacePaths.isValid("src/main/java/App.kt"))
        assertTrue(WorkspacePaths.isValid("привет.txt"))
    }
}
