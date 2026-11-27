package space.pocketforge.agent

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.IOException

/** Builds a bounded, read-only overview of the SAF folder selected by the user. */
class ProjectContextProvider(context: Context, rootUri: Uri) {
    private val root = DocumentFile.fromTreeUri(context, rootUri)
        ?: throw IOException("Не удалось открыть корневую папку проекта.")

    fun buildOverview(maxEntries: Int = 200, maxDepth: Int = 5): String {
        if (!root.isDirectory) throw IOException("Корень проекта больше не является папкой.")
        val lines = mutableListOf<String>()
        var count = 0
        fun walk(directory: DocumentFile, relativePath: String, depth: Int) {
            if (depth > maxDepth || count >= maxEntries) return
            val children = try {
                directory.listFiles().sortedWith(compareBy<DocumentFile> { !it.isDirectory }.thenBy { it.name?.lowercase().orEmpty() })
            } catch (_: Exception) { emptyList() }
            for (child in children) {
                if (count >= maxEntries) break
                val name = child.name ?: continue
                if (name.startsWith(".") || name == ".pocketforge-backups") continue
                val path = if (relativePath.isEmpty()) name else "$" + "{relativePath}/$" + "{name}"
                lines += (if (child.isDirectory) "📁 " else "📄 ") + path +
                    if (child.isFile) " ($" + "{child.length()} байт)" else ""
                count++
                if (child.isDirectory) walk(child, path, depth + 1)
            }
        }
        walk(root, "", 1)
        val suffix = if (count >= maxEntries) "\n… дерево ограничено $maxEntries элементами." else ""
        return if (lines.isEmpty()) "(В выбранной папке пока нет доступных файлов.)"
        else lines.joinToString("\n") + suffix
    }
}
