package space.pocketforge.agent

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Простой журнал действий агента: какие предложения были применены,
 * отклонены или не применились из-за ошибки. Хранится в приватном каталоге.
 */
class AgentJournal(context: Context) {
    private val file = File(context.filesDir, FILE_NAME)
    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun record(status: String, path: String, detail: String) {
        val line = "${format.format(Date())}\t$status\t$path\t$detail"
        runCatching { file.appendText(line + "\n", Charsets.UTF_8) }
    }

    fun read(maxLines: Int = 100): List<String> = try {
        if (file.exists()) file.readLines(Charsets.UTF_8).takeLast(maxLines) else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    companion object {
        const val FILE_NAME = "agent_journal.log"

        const val STATUS_APPLIED = "applied"
        const val STATUS_REJECTED = "rejected"
        const val STATUS_FAILED = "failed"
    }
}
