package space.pocketforge.extensions

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

data class ExtensionSkill(
    val id: String,
    val name: String,
    val description: String,
    val instructionsPath: String,
    val tools: List<String>
)

data class InstalledExtension(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val directory: File,
    val skills: List<ExtensionSkill>
)

/**
 * Безопасная установка декларативных .pfplugin-пакетов.
 *
 * Пакеты содержат только manifest.json и Markdown-инструкции.
 * Загруженный код никогда не исполняется. Реальные инструменты предоставляет
 * только встроенный и проверенный приложением provider.
 */
class ExtensionManager(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, EXTENSIONS_DIR)

    @Synchronized
    fun importPackage(uri: Uri): InstalledExtension {
        if (!root.exists() && !root.mkdirs()) throw IOException("Не удалось создать каталог расширений.")
        val staging = File(root, ".install-${System.nanoTime()}")
        if (!staging.mkdirs()) throw IOException("Не удалось создать временный каталог установки.")

        try {
            val seen = mutableSetOf<String>()
            var totalBytes = 0L
            var entries = 0
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IOException("Не удалось открыть выбранный файл.")

            input.use { raw ->
                ZipInputStream(raw).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        entries++
                        if (entries > MAX_ENTRIES) throw IOException("В архиве слишком много элементов.")
                        val name = normalizeEntryName(if (entry.isDirectory) entry.name.trimEnd('/') else entry.name)
                        if (!seen.add(name)) throw IOException("В архиве повторяется путь: $name")
                        if (entry.isDirectory) {
                            val directory = safeChild(staging, name)
                            if (!directory.exists() && !directory.mkdirs()) throw IOException("Не удалось создать каталог пакета.")
                            zip.closeEntry()
                            continue
                        }
                        if (!isAllowedPackageFile(name)) throw IOException("Недопустимый файл в пакете: $name")
                        val target = safeChild(staging, name)
                        target.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IOException("Не удалось создать каталог файла.") }
                        var entryBytes = 0L
                        target.outputStream().buffered().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                entryBytes += count
                                totalBytes += count
                                if (entryBytes > MAX_ENTRY_BYTES || totalBytes > MAX_TOTAL_BYTES) {
                                    throw IOException("Размер распакованных данных превышает допустимый лимит.")
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                        zip.closeEntry()
                    }
                }
            }

            val manifestFile = File(staging, MANIFEST_FILE)
            if (!manifestFile.isFile) throw IOException("В пакете отсутствует manifest.json.")
            val extension = parseExtension(manifestFile.readText(Charsets.UTF_8), staging)
            val destination = File(File(root, extension.id), extension.version)
            if (destination.exists()) throw IOException("Эта версия расширения уже установлена.")
            val parent = destination.parentFile ?: throw IOException("Некорректный каталог расширения.")
            if (!parent.exists() && !parent.mkdirs()) throw IOException("Не удалось создать каталог расширения.")
            if (!staging.renameTo(destination)) throw IOException("Не удалось завершить установку расширения.")
            return extension.copy(directory = destination)
        } catch (error: Exception) {
            staging.deleteRecursively()
            if (error is IOException) throw error
            throw IOException("Не удалось установить пакет: ${error.message ?: "ошибка чтения"}", error)
        }
    }

    @Synchronized
    fun scanInstalled(): List<InstalledExtension> {
        if (!root.isDirectory) return emptyList()
        return root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.flatMap { idDirectory ->
                idDirectory.listFiles()?.filter { it.isDirectory }?.mapNotNull { versionDirectory ->
                    runCatching {
                        val manifest = File(versionDirectory, MANIFEST_FILE)
                        if (!manifest.isFile) null else parseExtension(manifest.readText(Charsets.UTF_8), versionDirectory)
                    }.getOrNull()
                } ?: emptyList()
            }?.sortedWith(compareBy<InstalledExtension> { it.name.lowercase() }.thenBy { it.version })
            ?: emptyList()
    }

    fun loadSkillInstructions(enabledSkillIds: Set<String>): String {
        if (enabledSkillIds.isEmpty()) return ""
        val sections = mutableListOf<String>()
        var remaining = MAX_SKILL_CONTEXT_CHARS
        for (extension in scanInstalled()) {
            for (skill in extension.skills) {
                if (skill.id !in enabledSkillIds || remaining <= 0) continue
                val file = safeChild(extension.directory, skill.instructionsPath)
                if (!file.isFile || file.length() > MAX_SKILL_INSTRUCTION_BYTES) continue
                val instructions = runCatching { file.readText(Charsets.UTF_8).trim() }.getOrNull()
                if (!instructions.isNullOrBlank()) {
                    val section = "### Навык: ${skill.name} (${skill.id})\\n$instructions"
                    sections += section.take(remaining)
                    remaining -= section.length
                }
            }
        }
        return sections.joinToString("\\n\\n")
    }

    private fun parseExtension(raw: String, directory: File): InstalledExtension {
        val json = JSONObject(raw)
        if (json.optInt("formatVersion", -1) != 1) throw IOException("Неподдерживаемая версия формата плагина.")
        val id = json.optString("id")
        val version = json.optString("version")
        if (!ID_PATTERN.matches(id)) throw IOException("Некорректный идентификатор расширения.")
        if (!VERSION_PATTERN.matches(version)) throw IOException("Некорректная версия расширения.")
        val name = json.optString("name").trim()
        if (name.isBlank() || name.length > 100) throw IOException("Некорректное название расширения.")
        val description = json.optString("description").take(500)
        val skillsJson = json.optJSONArray("skills") ?: throw IOException("В manifest.json отсутствует список skills.")
        if (skillsJson.length() > MAX_SKILLS) throw IOException("Слишком много навыков в одном расширении.")
        val skills = (0 until skillsJson.length()).map { index ->
            val item = skillsJson.getJSONObject(index)
            val skillId = item.optString("id")
            val skillName = item.optString("name").trim()
            val instructions = normalizeEntryName(item.optString("instructions"))
            if (!ID_PATTERN.matches(skillId) || skillName.isBlank()) throw IOException("Некорректное описание навыка.")
            if (!instructions.startsWith("skills/") || !instructions.endsWith(".md")) {
                throw IOException("Инструкции навыка должны находиться в skills/ и иметь формат Markdown.")
            }
            if (!safeChild(directory, instructions).isFile) throw IOException("Не найден файл инструкций: $instructions")
            val toolsJson = item.optJSONArray("tools")
            val tools = if (toolsJson == null) emptyList() else (0 until toolsJson.length()).map { toolsJson.getString(it) }
            if (tools.any { !TOOL_PATTERN.matches(it) }) throw IOException("Некорректное имя инструмента в навыке.")
            ExtensionSkill(skillId, skillName, item.optString("description").take(300), instructions, tools)
        }
        if (skills.map { it.id }.distinct().size != skills.size) throw IOException("Идентификаторы навыков должны быть уникальными.")
        return InstalledExtension(id, name, version, description, directory, skills)
    }

    private fun normalizeEntryName(raw: String): String {
        if (raw.isBlank() || raw.startsWith("/") || raw.startsWith("\\") || raw.contains('\\')) {
            throw IOException("В архиве обнаружен небезопасный путь.")
        }
        val parts = raw.split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." || it.contains(':') }) {
            throw IOException("В архиве обнаружен небезопасный путь: $raw")
        }
        if (parts.size > MAX_PATH_DEPTH) throw IOException("Слишком глубокая структура архива.")
        return parts.joinToString("/")
    }

    private fun safeChild(base: File, relative: String): File {
        val child = File(base, relative)
        val basePath = base.canonicalFile.toPath()
        val childPath = child.canonicalFile.toPath()
        if (!childPath.startsWith(basePath) || childPath == basePath) throw IOException("Путь выходит за пределы каталога пакета.")
        return child
    }

    private fun isAllowedPackageFile(path: String): Boolean =
        path == MANIFEST_FILE || path == "README.md" ||
            (path.startsWith("skills/") && path.endsWith(".md", ignoreCase = true))

    companion object {
        const val EXTENSIONS_DIR = "extensions"
        const val MANIFEST_FILE = "manifest.json"
        const val MAX_ENTRIES = 100
        const val MAX_ENTRY_BYTES = 2L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 8L * 1024 * 1024
        const val MAX_SKILLS = 30
        const val MAX_SKILL_INSTRUCTION_BYTES = 64L * 1024
        const val MAX_SKILL_CONTEXT_CHARS = 24_000
        const val MAX_PATH_DEPTH = 8
        private val ID_PATTERN = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{1,79}")
        private val VERSION_PATTERN = Regex("[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][a-zA-Z0-9.-]+)?")
        private val TOOL_PATTERN = Regex("[a-z][a-z0-9_]{1,63}")
    }
}
