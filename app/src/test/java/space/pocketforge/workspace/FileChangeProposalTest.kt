package space.pocketforge.workspace

import org.junit.Assert.assertEquals
import org.junit.Test

class FileChangeProposalTest {

    @Test
    fun `заголовок описывает вид изменения`() {
        assertEquals("Создать", FileChangeProposal(FileChangeKind.CREATE, "a.txt").title)
        assertEquals("Изменить", FileChangeProposal(FileChangeKind.UPDATE, "a.txt").title)
        assertEquals("Удалить", FileChangeProposal(FileChangeKind.DELETE, "a.txt").title)
        assertEquals("Создать папку", FileChangeProposal(FileChangeKind.CREATE_DIRECTORY, "docs").title)
    }

    @Test
    fun `предложение папки не содержит содержимого`() {
        val proposal = FileChangeProposal(FileChangeKind.CREATE_DIRECTORY, "src/utils")
        assertEquals(null, proposal.newContent)
        assertEquals(null, proposal.originalContent)
    }
}
