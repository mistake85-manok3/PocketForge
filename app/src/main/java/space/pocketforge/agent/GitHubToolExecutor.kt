package space.pocketforge.agent

import org.json.JSONObject
import space.pocketforge.extensions.GitHubClient
import java.io.IOException

/** Read-only GitHub tools. The token is injected locally and is never exposed to the model. */
class GitHubToolExecutor(private val token: String, private val client: GitHubClient = GitHubClient()) {
    suspend fun execute(tool: String, args: JSONObject): ToolExecutionResult {
        if (token.isBlank()) throw IOException("Добавь GitHub-токен в настройках PocketForge.")
        val owner = args.optString("owner").trim()
        val repo = args.optString("repo").trim()
        val fullName = args.optString("repository").trim()
        val parts = fullName.split('/')
        val resolvedOwner = owner.ifBlank { parts.getOrNull(0).orEmpty() }
        val resolvedRepo = repo.ifBlank { parts.getOrNull(1).orEmpty() }
        return when (tool) {
            "github_list_repositories" -> {
                val repositories = client.listRepositories(token, args.optInt("page", 1))
                val output = repositories.joinToString("\n") {
                    "${it.fullName} | ${if (it.isPrivate) "private" else "public"} | default branch: ${it.defaultBranch}\n" +
                        (it.description.takeIf { value -> value.isNotBlank() } ?: "Описание отсутствует")
                }
                ToolExecutionResult(tool, null, output.ifBlank { "Репозитории не найдены на этой странице." })
            }
            "github_get_repository" -> {
                val item = client.getRepository(token, resolvedOwner, resolvedRepo)
                ToolExecutionResult(tool, item.fullName,
                    "Репозиторий: ${item.fullName}\nОписание: ${item.description}\nВетка по умолчанию: ${item.defaultBranch}\nДоступ: ${if (item.isPrivate) "закрытый" else "публичный"}\nURL: ${item.htmlUrl}")
            }
            "github_list_files" -> {
                val repository = client.getRepository(token, resolvedOwner, resolvedRepo)
                val branch = args.optString("branch").ifBlank { repository.defaultBranch }
                val entries = client.listFiles(token, resolvedOwner, resolvedRepo, branch)
                val output = entries.take(MAX_ITEMS).joinToString("\n") {
                    "${if (it.type == "tree") "📁" else "📄"} ${it.path}" +
                        if (it.size > 0) " (${it.size} байт)" else ""
                }
                ToolExecutionResult(tool, "${repository.fullName}@${branch}",
                    output.ifBlank { "Ветка не содержит файлов." } +
                        if (entries.size > MAX_ITEMS) "\nПоказаны первые $MAX_ITEMS из ${entries.size} элементов." else "")
            }
            "github_read_file" -> {
                val path = args.optString("path")
                val ref = args.optString("ref").ifBlank {
                    client.getRepository(token, resolvedOwner, resolvedRepo).defaultBranch
                }
                val text = client.readFile(token, resolvedOwner, resolvedRepo, path, ref)
                ToolExecutionResult(tool, path, text.take(MAX_FILE_CHARS))
            }
            "github_search_code" -> {
                val results = client.searchCode(token, args.optString("query"), fullName.takeIf { it.isNotBlank() }, args.optInt("page", 1))
                ToolExecutionResult(tool, fullName.takeIf { it.isNotBlank() },
                    results.take(MAX_ITEMS).joinToString("\n") { it.path }.ifBlank { "Совпадений не найдено на этой странице." })
            }
            "github_list_branches" -> {
                val branches = client.listBranches(token, resolvedOwner, resolvedRepo, args.optInt("page", 1))
                ToolExecutionResult(tool, "${resolvedOwner}/${resolvedRepo}",
                    branches.take(MAX_ITEMS).joinToString("\n") {
                        "${it.name} | ${it.commitSha} | ${if (it.protected) "protected" else "unprotected"}"
                    }.ifBlank { "Ветки не найдены на этой странице." })
            }
            "github_list_commits" -> {
                val repository = client.getRepository(token, resolvedOwner, resolvedRepo)
                val branch = args.optString("branch").ifBlank { repository.defaultBranch }
                val commits = client.listCommits(token, resolvedOwner, resolvedRepo, branch, args.optInt("page", 1))
                ToolExecutionResult(tool, "${repository.fullName}@${branch}",
                    commits.take(MAX_ITEMS).joinToString("\n\n") {
                        "${it.sha}\n${it.message}\nАвтор: ${it.author}; дата: ${it.date}\n${it.url}"
                    }.ifBlank { "Коммиты не найдены на этой странице." })
            }
            else -> throw IOException("GitHub-инструмент не поддерживается в этой версии.")
        }
    }

    companion object {
        const val MAX_ITEMS = 100
        const val MAX_FILE_CHARS = 100_000
    }
}
