package space.pocketforge

import android.os.Bundle
import android.net.Uri
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import space.pocketforge.agent.AgentCoordinator
import space.pocketforge.agent.GitHubChangeProposal
import space.pocketforge.agent.AgentJournal
import space.pocketforge.ai.AnthropicMessagesClient
import space.pocketforge.ai.ChatTurn
import space.pocketforge.ai.OpenAiCompatibleClient
import space.pocketforge.ai.AvailabilityState
import space.pocketforge.ai.ModelAvailability
import space.pocketforge.ai.ModelAvailabilityClient
import space.pocketforge.ai.ModelCatalog
import space.pocketforge.data.AppPreferences
import space.pocketforge.data.ChatSession
import space.pocketforge.data.ChatStore
import space.pocketforge.data.ProviderPreset
import space.pocketforge.data.ProviderPresets
import space.pocketforge.data.StoredMessage
import space.pocketforge.security.EncryptedSecretStore
import space.pocketforge.security.SettingsBackupManager
import space.pocketforge.workspace.FileChangeProposal
import space.pocketforge.workspace.WorkspaceRepository
import space.pocketforge.workspace.WorkspaceScreen
import space.pocketforge.extensions.ExtensionManager
import space.pocketforge.extensions.InstalledExtension
import space.pocketforge.extensions.GitHubClient

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PocketForgeApp()
                }
            }
        }
    }
}

@Composable
private fun PocketForgeApp() {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val preferences = remember { AppPreferences(context) }
    val secretStore = remember { EncryptedSecretStore(context) }
    val client = remember { OpenAiCompatibleClient() }
    val anthropicClient = remember { AnthropicMessagesClient() }
    val availabilityClient = remember { ModelAvailabilityClient() }
    val scope = rememberCoroutineScope()

    var showSettings by remember { mutableStateOf(false) }
    var showExtensions by remember { mutableStateOf(false) }
    var showWorkspace by remember { mutableStateOf(false) }
    var projectRootUri by remember { mutableStateOf(context.getSharedPreferences("workspace_preferences", 0).getString("root_uri", null)?.let(Uri::parse)) }
    var agentMode by remember { mutableStateOf(preferences.agentMode) }
    var autoApplyAgentChanges by remember { mutableStateOf(preferences.autoApplyAgentChanges) }
    var baseUrl by remember { mutableStateOf(preferences.baseUrl) }
    var modelId by remember { mutableStateOf(preferences.modelId) }
    var protocol by remember { mutableStateOf(preferences.protocol) }
    var catalog by remember { mutableStateOf(ModelCatalog(emptyList(), "Список моделей ещё не загружен.")) }
    var isCatalogLoading by remember { mutableStateOf(false) }
    var apiKey by remember { mutableStateOf(secretStore.readApiKey().orEmpty()) }
    var githubToken by remember { mutableStateOf(secretStore.readGitHubToken().orEmpty()) }
    var draftGithubToken by remember { mutableStateOf(githubToken) }
    val backupManager = remember { SettingsBackupManager(context) }
    var draftKey by remember { mutableStateOf(apiKey) }
    var input by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Выбери провайдера и введи ключ, чтобы начать.") }
    val snackbarHostState = remember { SnackbarHostState() }
    var shownStatus by remember { mutableStateOf(status) }
    LaunchedEffect(status) {
        if (status != shownStatus) {
            shownStatus = status
            snackbarHostState.showSnackbar(status)
        }
    }
    var pendingProposals by remember { mutableStateOf<List<FileChangeProposal>>(emptyList()) }
    var pendingGitHubProposal by remember { mutableStateOf<GitHubChangeProposal?>(null) }
    var pendingPullRequestProposal by remember { mutableStateOf<GitHubChangeProposal?>(null) }
    var pendingPullRequestBranch by remember { mutableStateOf<String?>(null) }
    var isApplyingGitHubChange by remember { mutableStateOf(false) }
    var isCreatingGitHubPr by remember { mutableStateOf(false) }
    val journal = remember { AgentJournal(context) }
    val chatStore = remember { ChatStore(context) }
    val extensionManager = remember { ExtensionManager(context) }
    val githubClient = remember { GitHubClient() }
    var githubConnectionStatus by remember { mutableStateOf("GitHub ещё не проверен.") }
    var installedExtensions by remember { mutableStateOf(extensionManager.scanInstalled()) }
    var enabledSkillIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val extensionFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { extensionManager.importPackage(uri) }
                    installedExtensions = withContext(Dispatchers.IO) { extensionManager.scanInstalled() }
                    status = "Расширение установлено. Выбери нужные навыки для этого чата."
                } catch (error: Exception) {
                    status = "Не удалось импортировать расширение: ${error.message ?: "ошибка пакета"}"
                }
            }
        }
    }
    val sessions = remember { mutableStateListOf<ChatSession>().apply { addAll(chatStore.load()) } }
    var currentChatId by remember { mutableStateOf(sessions.firstOrNull()?.id) }
    var showChats by remember { mutableStateOf(false) }
    val messages = remember { mutableStateListOf<StoredMessage>() }
    val selectedMessageIndices = remember { mutableStateListOf<Int>() }
    val isSelectionMode = selectedMessageIndices.isNotEmpty()
    val chatListState = rememberLazyListState()

    fun openChat(session: ChatSession) {
        currentChatId = session.id
        messages.clear()
        messages.addAll(session.messages)
        selectedMessageIndices.clear()
        if (session.modelId.isNotBlank()) modelId = session.modelId
        if (session.baseUrl.isNotBlank()) baseUrl = session.baseUrl
        if (session.protocol.isNotBlank()) protocol = session.protocol
        projectRootUri = session.projectRootUri?.let(Uri::parse)
        agentMode = session.agentMode
        autoApplyAgentChanges = session.fullAccess
        enabledSkillIds = session.enabledSkillIds
    }

    val persistChat: () -> Unit = {
        val id = currentChatId
        if (id != null) {
            val index = sessions.indexOfFirst { it.id == id }
            if (index >= 0) {
                val existing = sessions[index]
                val stored = ChatStore.trim(messages.toList())
                val firstUser = stored.firstOrNull { it.role == "user" }?.text.orEmpty()
                sessions[index] = existing.copy(
                    title = if (existing.title.isBlank() || existing.title == ChatStore.DEFAULT_TITLE) {
                        ChatStore.titleFrom(firstUser)
                    } else existing.title,
                    projectRootUri = projectRootUri?.toString(),
                    modelId = modelId,
                    baseUrl = baseUrl,
                    protocol = protocol,
                    updatedAt = System.currentTimeMillis(),
                    messages = stored,
                    agentMode = agentMode,
                    fullAccess = autoApplyAgentChanges,
                    enabledSkillIds = enabledSkillIds
                )
                val snapshot = sessions.toList()
                scope.launch(Dispatchers.IO) { runCatching { chatStore.save(snapshot) } }
            }
        }
    }

    fun preserveChatOnSwitch() {
        if (currentChatId != null && messages.isNotEmpty()) persistChat()
    }

    fun createChat() {
        val now = System.currentTimeMillis()
        val session = ChatSession(
            id = ChatStore.newId(),
            title = ChatStore.DEFAULT_TITLE,
            projectRootUri = projectRootUri?.toString(),
            modelId = modelId,
            baseUrl = baseUrl,
            protocol = protocol,
            createdAt = now,
            updatedAt = now,
            messages = emptyList(),
            agentMode = agentMode,
            fullAccess = autoApplyAgentChanges
        )
        sessions.add(session)
        openChat(session)
        val snapshot = sessions.toList()
        scope.launch(Dispatchers.IO) { runCatching { chatStore.save(snapshot) } }
        status = "Создан новый чат."
    }

    fun deleteChat(id: String) {
        val index = sessions.indexOfFirst { it.id == id }
        if (index < 0) return
        sessions.removeAt(index)
        if (currentChatId == id) {
            val next = sessions.firstOrNull()
            if (next != null) {
                openChat(next)
            } else {
                messages.clear()
                currentChatId = null
                createChat()
            }
        }
        val snapshot = sessions.toList()
        scope.launch(Dispatchers.IO) { runCatching { chatStore.save(snapshot) } }
        status = "Чат удалён."
    }

    LaunchedEffect(Unit) {
        val session = sessions.firstOrNull()
        if (session != null) {
            openChat(session)
        } else {
            createChat()
        }
    }

    // Прокрутка к последнему сообщению при открытии чата и появлении новых.
    LaunchedEffect(currentChatId, messages.size) {
        if (messages.isNotEmpty()) {
            chatListState.scrollToItem(messages.lastIndex)
        }
    }

    // Применение предложений агента: всегда с резервной копией и записью в журнал.
    val applyProposals: (List<FileChangeProposal>) -> Unit = { items ->
        val rootUri = projectRootUri
        if (rootUri == null) {
            status = "Сначала выбери папку проекта."
        } else {
            scope.launch {
                val repository = WorkspaceRepository(context)
                val report = withContext(Dispatchers.IO) {
                    items.map { proposal ->
                        try {
                            val done = repository.applyProposal(rootUri, proposal)
                            journal.record(AgentJournal.STATUS_APPLIED, proposal.path, done)
                            "✓ $done"
                        } catch (error: Exception) {
                            val reason = error.message ?: "ошибка"
                            journal.record(AgentJournal.STATUS_FAILED, proposal.path, reason)
                            "✗ ${proposal.path}: $reason"
                        }
                    }
                }
                messages.add(StoredMessage("assistant", "Результат изменений:\n" + report.joinToString("\n"), System.currentTimeMillis()))
                persistChat()
                status = if (autoApplyAgentChanges) "Изменения применены автоматически." else "Изменения обработаны."

                // Если появилась HTML-презентация — сразу предлагаем открыть её в браузере.
                val deck = items.firstOrNull { it.path.endsWith(".html", ignoreCase = true) }
                if (deck != null) {
                    val uri = repository.uriOf(rootUri, deck.path)
                    if (uri != null) {
                        val answer = snackbarHostState.showSnackbar(
                            message = "Презентация готова: ${deck.path}",
                            actionLabel = "Открыть",
                            duration = SnackbarDuration.Long
                        )
                        if (answer == SnackbarResult.ActionPerformed) {
                            openInBrowser(context, uri)
                        }
                    }
                }
            }
        }
    }

    val applyGitHubChange: (GitHubChangeProposal) -> Unit = { proposal ->
        if (githubToken.isBlank()) status = "Сначала добавь GitHub-токен в настройках."
        else {
            isApplyingGitHubChange = true
            scope.launch {
                try {
                    val safeName = proposal.path.substringAfterLast('/').substringBeforeLast('.').lowercase()
                        .replace(Regex("[^a-z0-9-]+"), "-").trim('-').take(32).ifBlank { "change" }
                    val branchName = "pocketforge/$safeName-${System.currentTimeMillis()}"
                    withContext(Dispatchers.IO) {
                        githubClient.createWorkingBranch(githubToken, proposal.owner, proposal.repo, proposal.baseBranch, branchName)
                        githubClient.applyApprovedFileChange(githubToken, proposal.owner, proposal.repo, proposal.path,
                            proposal.content, branchName, proposal.expectedBlobSha, proposal.commitMessage)
                    }
                    pendingPullRequestProposal = proposal
                    pendingPullRequestBranch = branchName
                    status = "Изменение записано в отдельную ветку $branchName. Основная ветка не затронута."
                } catch (error: Exception) {
                    status = "Не удалось записать изменение в GitHub: ${error.message ?: "ошибка"}"
                } finally {
                    isApplyingGitHubChange = false
                    pendingGitHubProposal = null
                }
            }
        }
    }

    val createGitHubPullRequest: () -> Unit = {
        val proposal = pendingPullRequestProposal
        val head = pendingPullRequestBranch
        if (proposal != null && !head.isNullOrBlank()) {
            isCreatingGitHubPr = true
            scope.launch {
                try {
                    val pr = withContext(Dispatchers.IO) {
                        githubClient.createPullRequest(githubToken, proposal.owner, proposal.repo,
                            proposal.pullRequestTitle, proposal.pullRequestBody, head, proposal.baseBranch, draft = true)
                    }
                    status = "Draft Pull Request #${pr.number} создан: ${pr.url}"
                } catch (error: Exception) {
                    status = "Не удалось создать Pull Request: ${error.message ?: "ошибка"}"
                } finally {
                    isCreatingGitHubPr = false
                    pendingPullRequestProposal = null
                    pendingPullRequestBranch = null
                }
            }
        }
    }

    // Модели для выбора: каталог провайдера, а если он недоступен — набор пресета.
    val presetForModel = ProviderPresets.detect(baseUrl)
    val modelOptions = (catalog.models + presetForModel.models.map { it.id }).distinct()

    val availability = ModelAvailabilityClient.resolve(
        catalog,
        modelId,
        presetForModel.models.map { it.id }
    )

    val reloadCatalog: (String) -> Unit = { key ->
        if (!isCatalogLoading) {
            isCatalogLoading = true
            scope.launch {
                catalog = availabilityClient.fetchCatalog(baseUrl, key)
                isCatalogLoading = false
            }
        }
    }

    // Загружаем каталог при запуске, чтобы модели можно было выбирать прямо в чате.
    LaunchedEffect(Unit) {
        if (apiKey.isNotBlank()) {
            isCatalogLoading = true
            catalog = availabilityClient.fetchCatalog(baseUrl, apiKey)
            isCatalogLoading = false
        }
    }

    LaunchedEffect(showSettings) {
        if (showSettings) {
            if (presetForModel != null && modelId.isBlank()) {
                modelId = ProviderPresets.suggestModel(presetForModel, modelId)
            }
            if (catalog.isEmpty && apiKey.isNotBlank() && !isCatalogLoading) {
                reloadCatalog(apiKey)
            }
        }
    }

    if (showChats) {
        ChatsScreen(
            sessions = sessions.toList(),
            currentId = currentChatId,
            onCreate = {
                createChat()
                showChats = false
            },
            onOpen = { session ->
                openChat(session)
                showChats = false
            },
            onDelete = { id -> deleteChat(id) },
            onBack = { showChats = false }
        )
    } else if (showWorkspace) {
        WorkspaceScreen(
            agentMode = agentMode,
            onAgentModeChange = {
                agentMode = it
                preferences.agentMode = it
                persistChat()
            },
            fullAccess = autoApplyAgentChanges,
            onFullAccessChange = {
                autoApplyAgentChanges = it
                preferences.autoApplyAgentChanges = it
                persistChat()
                status = if (it) {
                    "Полный доступ включён: агент меняет файлы без подтверждения."
                } else {
                    "Полный доступ выключен: агент снова спрашивает подтверждение."
                }
            },
            onBack = {
                projectRootUri = context.getSharedPreferences("workspace_preferences", 0).getString("root_uri", null)?.let(Uri::parse)
                persistChat()
                showWorkspace = false
            }
        )
    } else if (showExtensions) {
        ExtensionsScreen(
            extensions = installedExtensions,
            enabledSkillIds = enabledSkillIds,
            onToggleSkill = { skillId, enabled ->
                enabledSkillIds = when {
                    skillId == "github.changes" && enabled -> enabledSkillIds + setOf("github.repository", "github.changes")
                    skillId == "github.repository" && !enabled -> enabledSkillIds - setOf("github.repository", "github.changes")
                    enabled -> enabledSkillIds + skillId
                    else -> enabledSkillIds - skillId
                }
                persistChat()
                status = if (enabled) "Навык включён для текущего чата." else "Навык выключен для текущего чата."
            },
            onImport = { extensionFilePicker.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) },
            onBack = { showExtensions = false }
        )
    } else if (showSettings) {
        SettingsScreen(
            baseUrl = baseUrl,
            onBaseUrlChange = { baseUrl = it },
            modelId = modelId,
            onModelIdChange = { modelId = it },
            protocol = protocol,
            preset = presetForModel,
            onPresetSelect = { selected ->
                if (selected.id == ProviderPresets.CUSTOM_ID) {
                    // Свой провайдер: начинаем с чистого адреса и пустого каталога.
                    protocol = "openai"
                    baseUrl = ""
                    modelId = ""
                    catalog = ModelCatalog(emptyList(), "Введи адрес API и ключ, затем обнови список моделей.")
                } else {
                    protocol = selected.protocol
                    baseUrl = selected.baseUrlFor(selected.protocol) ?: selected.baseUrl
                    modelId = ProviderPresets.suggestModel(selected, modelId)
                }
            },
            onProtocolChange = { newProtocol ->
                // Протокол — это диалект провайдера: у известного пресета берём его адрес,
                // у «Своего провайдера» введённый вручную адрес не трогаем.
                val currentPreset = ProviderPresets.detect(baseUrl)
                protocol = newProtocol
                if (currentPreset.id != ProviderPresets.CUSTOM_ID) {
                    currentPreset.baseUrlFor(newProtocol)?.let { baseUrl = it }
                }
            },
            apiKey = draftKey,
            onApiKeyChange = { draftKey = it },
            githubToken = draftGithubToken,
            onGitHubTokenChange = { draftGithubToken = it },
            githubConnectionStatus = githubConnectionStatus,
            onTestGitHub = {
                scope.launch {
                    githubConnectionStatus = "Проверяем токен GitHub…"
                    try {
                        val login = withContext(Dispatchers.IO) { githubClient.validateToken(draftGithubToken) }
                        githubConnectionStatus = "Подключено как @$login"
                    } catch (error: Exception) {
                        githubConnectionStatus = "Ошибка подключения: ${error.message ?: "не удалось проверить токен"}"
                    }
                }
            },
            availability = availability,
            catalog = catalog,
            isCatalogLoading = isCatalogLoading,
            modelOptions = modelOptions,
            onReloadCatalog = { reloadCatalog(draftKey) },
            onClearHistory = {
                messages.clear()
                selectedMessageIndices.clear()
                persistChat()
                status = "История текущего чата очищена."
            },
            autoApplyAgentChanges = autoApplyAgentChanges,
            onAutoApplyChange = { enabled ->
                autoApplyAgentChanges = enabled
                preferences.autoApplyAgentChanges = enabled
                persistChat()
                status = if (enabled) {
                    "Агент будет менять файлы без подтверждения."
                } else {
                    "Агент снова спрашивает подтверждение изменений."
                }
            },
            onSave = {
                preferences.baseUrl = baseUrl
                preferences.modelId = modelId
                preferences.protocol = protocol
                secretStore.saveApiKey(draftKey)
                secretStore.saveGitHubToken(draftGithubToken)
                apiKey = draftKey
                githubToken = draftGithubToken
                persistChat()
                status = "Настройки сохранены на устройстве."
                showSettings = false
            },
            onExportSettings = { uri, password ->
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { backupManager.exportTo(uri, password.toCharArray()) }
                        status = "Резервная копия настроек создана."
                    } catch (error: Exception) {
                        status = "Не удалось создать копию: ${error.message ?: "ошибка"}"
                    }
                }
            },
            onImportSettings = { uri, password ->
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { backupManager.importFrom(uri, password.toCharArray()) }
                        baseUrl = preferences.baseUrl
                        modelId = preferences.modelId
                        protocol = preferences.protocol
                        apiKey = secretStore.readApiKey().orEmpty()
                        draftKey = apiKey
                        catalog = ModelCatalog(emptyList(), "Настройки восстановлены. Обнови список моделей.")
                        status = "Настройки восстановлены."
                    } catch (error: Exception) {
                        status = "Не удалось восстановить настройки: ${error.message ?: "ошибка"}"
                    }
                }
            },
            onBack = { showSettings = false }
        )
    } else {
        Column(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Column {
                        Text("PocketForge", style = MaterialTheme.typography.headlineSmall)
                        Text("Облачный ИИ-помощник", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { showSettings = true }) {
                        Text("⚙", style = MaterialTheme.typography.titleLarge)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    TextButton(onClick = { showChats = true }) { Text("Чаты") }
                    TextButton(onClick = { showWorkspace = true }) { Text("Проект") }
                    TextButton(onClick = { installedExtensions = extensionManager.scanInstalled(); showExtensions = true }) { Text("Плагины") }
                }
            }

            if (isSelectionMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Text("Выбрано: ${selectedMessageIndices.size}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = {
                        val indices = selectedMessageIndices.sorted()
                        val copied = if (indices.size == 1) {
                            messages[indices.first()].text
                        } else {
                            indices.joinToString("\n\n") { index ->
                                val message = messages[index]
                                val author = if (message.role == "user") "Пользователь" else "ИИ"
                                "$author:\n${message.text}"
                            }
                        }
                        clipboardManager.setText(AnnotatedString(copied))
                        selectedMessageIndices.clear()
                    }) { Text("Копировать") }
                    TextButton(onClick = {
                        selectedMessageIndices.clear()
                        selectedMessageIndices.addAll(messages.indices)
                    }) { Text("Все") }
                    TextButton(onClick = { selectedMessageIndices.clear() }) { Text("Отмена") }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
        val availabilityDot = when (availability.state) {
                        AvailabilityState.AVAILABLE -> "🟢"
                        AvailabilityState.UNAVAILABLE -> "🔴"
                        AvailabilityState.UNKNOWN -> "🟡"
                    }
                    Text(
                        "$availabilityDot Модель: ${modelId.ifBlank { "не выбрана" }}",
                        modifier = Modifier.weight(1f)
                    )
                    if (modelOptions.isNotEmpty()) {
                        ModelSelector(
                            modelId = modelId,
                            options = modelOptions,
                            onSelect = {
                                modelId = it
                                preferences.modelId = it
                                persistChat()
                                status = "Модель изменена на $it."
                            }
                        )
                    }
                }
            }

            LazyColumn(
                state = chatListState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (messages.isEmpty()) {
                    item {
                        Text(
                            "Привет! Я помогу работать с твоими проектами. На первом этапе доступен облачный чат. Настрой API и отправь сообщение.",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                items(messages.indices.toList()) { index ->
                    val item = messages[index]
                    MessageBubble(
                        message = item,
                        selected = index in selectedMessageIndices,
                        onClick = {
                            if (isSelectionMode) {
                                if (index in selectedMessageIndices) selectedMessageIndices.remove(index)
                                else selectedMessageIndices.add(index)
                            }
                        },
                        onLongClick = {
                            if (index !in selectedMessageIndices) selectedMessageIndices.add(index)
                        }
                    )
                }
            }

            SnackbarHost(hostState = snackbarHostState)

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Напиши сообщение…") },
                minLines = 1,
                maxLines = 5,
                enabled = !isSending
            )
            Button(
                onClick = {
                    val prompt = input.trim()
                    if (prompt.isNotEmpty() && !isSending) {
                        if (apiKey.isBlank() || modelId.isBlank()) {
                            status = "Сначала укажи API-ключ и ID модели в настройках."
                        } else if (!baseUrl.startsWith("https://")) {
                            status = "Адрес API должен начинаться с https://."
                        } else {
                            input = ""
                            messages.add(StoredMessage("user", prompt, System.currentTimeMillis()))
                            val answerIndex = messages.size
                            messages.add(StoredMessage("assistant", "", System.currentTimeMillis()))
                            persistChat()
                            val history = messages.dropLast(1).map { ChatTurn(it.role, ChatStore.forModel(it)) }
                            isSending = true
                            status = "Модель отвечает…"
                            scope.launch {
                                try {
                                    val onToken: (String) -> Unit = { token ->
                                        val old = messages[answerIndex]
                                        messages[answerIndex] = old.copy(text = old.text + token)
                                    }
                                    if (agentMode) {
                                        val rootUri = projectRootUri ?: throw IllegalStateException("Сначала выбери папку проекта.")
                                        val repository = WorkspaceRepository(context)
                                        val applier: (suspend (FileChangeProposal) -> String)? =
                                            if (autoApplyAgentChanges) {
                                                { proposal ->
                                                    runCatching { repository.applyProposal(rootUri, proposal) }
                                                        .onSuccess { journal.record(AgentJournal.STATUS_APPLIED, proposal.path, it) }
                                                        .onFailure { journal.record(AgentJournal.STATUS_FAILED, proposal.path, it.message ?: "ошибка") }
                                                        .fold(
                                                            onSuccess = { "Готово: $it. Изменение уже применено на диске." },
                                                            onFailure = { "Не удалось применить изменение: ${it.message ?: "ошибка"}" }
                                                        )
                                                }
                                            } else null
                                        val result = AgentCoordinator(context, rootUri, client, anthropicClient, applier, enabledSkillIds, githubToken).run(
                                            protocol = protocol,
                                            baseUrl = baseUrl,
                                            apiKey = apiKey,
                                            model = modelId,
                                            conversation = history,
                                            onStatus = { stage -> status = stage }
                                        )
                                        val sources = if (result.usedFiles.isEmpty()) "" else
                                            "\n\nФайлы проекта: " + result.usedFiles.joinToString(", ")
                                        messages[answerIndex] = messages[answerIndex].copy(text = result.answer + sources)
                                        status = "Агент завершил анализ. Использовано файлов: ${result.usedFiles.size}."
                                        pendingProposals = result.proposals
                                        pendingGitHubProposal = result.githubProposals.lastOrNull()
                                    } else {
                                        if (protocol == "anthropic") {
                                            anthropicClient.send(baseUrl, apiKey, modelId, history, onToken)
                                        } else {
                                            client.send(baseUrl, apiKey, modelId, history, onToken)
                                        }
                                        status = "Ответ получен."
                                    }
                                } catch (error: Exception) {
                                    val old = messages[answerIndex]
                                    val detail = error.message?.take(500) ?: "Неизвестная ошибка."
                                    messages[answerIndex] = old.copy(
                                        text = if (old.text.isBlank()) "Не удалось получить ответ: $detail"
                                        else old.text + "\n\n[Ошибка: $detail]"
                                    )
                                    status = "Ошибка запроса."
                                } finally {
                                    isSending = false
                                    persistChat()
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isSending
            ) {
                if (isSending) CircularProgressIndicator() else Text("Отправить")
            }
        }
    }
    if (pendingProposals.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { pendingProposals = emptyList() },
            title = { Text("Агент предлагает изменения (${pendingProposals.size})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pendingProposals.forEach { proposal ->
                        Text("${proposal.title}: ${proposal.path}", style = MaterialTheme.typography.titleSmall)
                        proposal.newContent?.let { content ->
                            Text(
                                content.take(600) + if (content.length > 600) "\n…" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        "Файлы не изменены. Изменения применятся после подтверждения; перед записью создаётся резервная копия в .pocketforge-backups.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val items = pendingProposals
                    pendingProposals = emptyList()
                    applyProposals(items)
                }) { Text("Применить") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingProposals.forEach { journal.record(AgentJournal.STATUS_REJECTED, it.path, it.title) }
                    pendingProposals = emptyList()
                    status = "Предложения агента отклонены."
                }) { Text("Отклонить") }
            }
        )
    }

    pendingGitHubProposal?.let { proposal ->
        AlertDialog(
            onDismissRequest = { if (!isApplyingGitHubChange) pendingGitHubProposal = null },
            title = { Text("Проверка изменения GitHub") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${proposal.owner}/${proposal.repo} · ${proposal.path}", style = MaterialTheme.typography.titleSmall)
                    Text("Базовая ветка: ${proposal.baseBranch}. Будет создана отдельная ветка PocketForge; основная ветка не изменится.")
                    Text("Было:", style = MaterialTheme.typography.labelLarge)
                    Text(proposal.originalContent.ifBlank { "(пустой файл)" }, style = MaterialTheme.typography.bodySmall)
                    Text("Станет:", style = MaterialTheme.typography.labelLarge)
                    Text(proposal.content.ifBlank { "(пустой файл)" }, style = MaterialTheme.typography.bodySmall)
                    Text("Коммит: ${proposal.commitMessage}. Запись произойдёт только после подтверждения.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(enabled = !isApplyingGitHubChange, onClick = { applyGitHubChange(proposal) }) { Text(if (isApplyingGitHubChange) "Записываем…" else "Подтвердить запись") } },
            dismissButton = { TextButton(enabled = !isApplyingGitHubChange, onClick = { pendingGitHubProposal = null; status = "Предложение изменения GitHub отклонено." }) { Text("Отклонить") } }
        )
    }

    pendingPullRequestProposal?.let { proposal ->
        AlertDialog(
            onDismissRequest = { if (!isCreatingGitHubPr) { pendingPullRequestProposal = null; pendingPullRequestBranch = null } },
            title = { Text("Создать Pull Request?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(proposal.pullRequestTitle, style = MaterialTheme.typography.titleSmall)
                Text("Из ветки: ${pendingPullRequestBranch.orEmpty()}")
                Text("В базовую ветку: ${proposal.baseBranch}")
                Text("Будет создан Draft PR. Это отдельное действие и требует отдельного подтверждения.")
            } },
            confirmButton = { TextButton(enabled = !isCreatingGitHubPr, onClick = { createGitHubPullRequest() }) { Text(if (isCreatingGitHubPr) "Создаём…" else "Создать Draft PR") } },
            dismissButton = { TextButton(enabled = !isCreatingGitHubPr, onClick = { pendingPullRequestProposal = null; pendingPullRequestBranch = null; status = "Ветка сохранена на GitHub; создание Pull Request отменено." }) { Text("Не создавать") } }
        )
    }

}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: StoredMessage,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.role == "user") Arrangement.End else Arrangement.Start
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(0.9f).combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer
                else if (message.role == "user") MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(Modifier.padding(12.dp)) {
                if (selected) {
                    Text("✓ Выбрано", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Text(
                    text = message.text.ifBlank { "…" },
                    style = MaterialTheme.typography.bodyMedium
                )
                if (message.timestamp > 0) {
                    Text(
                        ChatStore.formatClock(message.timestamp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelSelector(
    modelId: String,
    options: List<String>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text("Выбрать ▾") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { id ->
                DropdownMenuItem(
                    text = { Text(if (id == modelId) "✓ $id" else id) },
                    onClick = {
                        onSelect(id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsScreen(
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    modelId: String,
    onModelIdChange: (String) -> Unit,
    protocol: String,
    onProtocolChange: (String) -> Unit,
    preset: ProviderPreset,
    onPresetSelect: (ProviderPreset) -> Unit,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    githubToken: String,
    onGitHubTokenChange: (String) -> Unit,
    githubConnectionStatus: String,
    onTestGitHub: () -> Unit,
    availability: ModelAvailability,
    catalog: ModelCatalog,
    isCatalogLoading: Boolean,
    modelOptions: List<String>,
    onReloadCatalog: () -> Unit,
    onExportSettings: (Uri, String) -> Unit,
    onImportSettings: (Uri, String) -> Unit,
    onClearHistory: () -> Unit,
    autoApplyAgentChanges: Boolean,
    onAutoApplyChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var backupUri by remember { mutableStateOf<Uri?>(null) }
    var backupMode by remember { mutableStateOf("") }
    var backupPassword by remember { mutableStateOf("") }
    var backupError by remember { mutableStateOf("") }
    var confirmClearHistory by remember { mutableStateOf(false) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) { backupUri = uri; backupMode = "export"; backupPassword = ""; backupError = "" }
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { backupUri = uri; backupMode = "import"; backupPassword = ""; backupError = "" }
    }

    Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Подключение ИИ", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Назад") }
        }
        Text("Провайдер", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ProviderPresets.all.forEach { item ->
                TextButton(onClick = { onPresetSelect(item) }) {
                    Text(if (preset.id == item.id) "✓ ${item.title}" else item.title)
                }
            }
        }
        Text(
            preset.hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("Протокол")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onProtocolChange("openai") }) { Text(if (protocol == "openai") "✓ OpenAI" else "OpenAI") }
            TextButton(onClick = { onProtocolChange("anthropic") }) { Text(if (protocol == "anthropic") "✓ Anthropic" else "Anthropic") }
        }
        OutlinedTextField(
            value = baseUrl,
            onValueChange = onBaseUrlChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Адрес API") },
            supportingText = { Text(preset.hint) },
            singleLine = true
        )
        OutlinedTextField(
            value = modelId,
            onValueChange = onModelIdChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("ID модели") },
            placeholder = { Text("Например, deepseek-v4-pro") },
            singleLine = true
        )
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(
                if (catalog.isEmpty) "Список моделей не загружен" else "Моделей в каталоге: ${catalog.models.size}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            if (modelOptions.isNotEmpty()) {
                ModelSelector(modelId = modelId, options = modelOptions, onSelect = onModelIdChange)
            }
        }
        if (preset.models.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                preset.models.forEach { model ->
                    TextButton(onClick = { onModelIdChange(model.id) }) {
                        Text(if (modelId == model.id) "✓ ${model.title}" else model.title)
                    }
                }
            }
        }
        OutlinedTextField(
            value = apiKey,
            onValueChange = onApiKeyChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(preset.keyLabel) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true
        )
        Text("Доступ к GitHub", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = githubToken,
            onValueChange = onGitHubTokenChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("GitHub Personal Access Token") },
            placeholder = { Text("github_pat_…") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true
        )
        Text(
            "Токен хранится отдельно от ключа ИИ и шифруется через Android Keystore. Он не передаётся модели. Для чтения репозиториев достаточно read-доступа; права записи будем запрашивать только для соответствующих операций.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(githubConnectionStatus, style = MaterialTheme.typography.bodySmall)
        Button(onClick = onTestGitHub, modifier = Modifier.fillMaxWidth(), enabled = githubToken.isNotBlank()) {
            Text("Проверить подключение к GitHub")
        }
        val availabilityDot = when (availability.state) {
            AvailabilityState.AVAILABLE -> "🟢"
            AvailabilityState.UNAVAILABLE -> "🔴"
            AvailabilityState.UNKNOWN -> "🟡"
        }
        Text("$availabilityDot ${availability.message}", style = MaterialTheme.typography.bodySmall)
        Text(catalog.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onReloadCatalog, modifier = Modifier.fillMaxWidth(), enabled = !isCatalogLoading) {
            Text(if (isCatalogLoading) "Загружаем список моделей…" else "Обновить список моделей")
        }
        Text(
            "Ключ хранится в зашифрованном виде с использованием Android Keystore. Не отправляй его в чат и не добавляй в исходники.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(onClick = onSave, modifier = Modifier.fillMaxWidth()) {
            Text("Сохранить")
        }
        Text("Резервная копия для переноса настроек после переустановки", style = MaterialTheme.typography.titleSmall)
        Button(onClick = { exportPicker.launch("PocketForge-settings.pfbackup") }, modifier = Modifier.fillMaxWidth()) {
            Text("Экспортировать настройки")
        }
        TextButton(onClick = { importPicker.launch(arrayOf("application/json", "text/*", "*/*")) }) {
            Text("Восстановить из резервной копии")
        }
        Text("Файл содержит API-ключ, но полностью зашифрован отдельным паролем. Не теряй пароль.", style = MaterialTheme.typography.bodySmall)
        if (backupMode.isNotBlank() && backupUri != null) {
            AlertDialog(
                onDismissRequest = { backupMode = ""; backupUri = null },
                title = { Text(if (backupMode == "export") "Защитить резервную копию" else "Восстановить настройки") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (backupMode == "export") "Придумай пароль длиной не менее 8 символов." else "Введи пароль, которым была защищена копия.")
                        OutlinedTextField(
                            value = backupPassword,
                            onValueChange = { backupPassword = it; backupError = "" },
                            label = { Text("Пароль резервной копии") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true
                        )
                        if (backupError.isNotBlank()) Text(backupError, color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (backupPassword.length < 8) {
                            backupError = "Пароль должен содержать не менее 8 символов."
                        } else {
                            val uri = backupUri
                            if (uri != null) {
                                if (backupMode == "export") onExportSettings(uri, backupPassword)
                                else onImportSettings(uri, backupPassword)
                            }
                            backupMode = ""
                            backupUri = null
                            backupPassword = ""
                        }
                    }) { Text(if (backupMode == "export") "Создать копию" else "Восстановить") }
                },
                dismissButton = { TextButton(onClick = { backupMode = ""; backupUri = null }) { Text("Отмена") } }
            )
        }
        Text("История чата", style = MaterialTheme.typography.titleSmall)
        Text(
            "Сообщения сохраняются на устройстве и восстанавливаются при запуске приложения.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = { confirmClearHistory = true }) { Text("Очистить историю чата") }
        Text("Права агента", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Применять изменения без подтверждения")
                Text(
                    "Если включено, агент сам создаёт, изменяет и удаляет файлы в папке проекта, не спрашивая. Резервные копии в .pocketforge-backups и журнал действий при этом сохраняются.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = autoApplyAgentChanges, onCheckedChange = onAutoApplyChange)
        }
        if (autoApplyAgentChanges) {
            Text(
                "Включено: агент меняет файлы без подтверждения.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (confirmClearHistory) {
            AlertDialog(
                onDismissRequest = { confirmClearHistory = false },
                title = { Text("Очистить историю чата?") },
                text = { Text("Все сообщения будут удалены с устройства. Настройки подключения останутся.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmClearHistory = false
                        onClearHistory()
                    }) { Text("Очистить") }
                },
                dismissButton = { TextButton(onClick = { confirmClearHistory = false }) { Text("Отмена") } }
            )
        }
    }
}








@Composable
private fun ChatsScreen(
    sessions: List<ChatSession>,
    currentId: String?,
    onCreate: () -> Unit,
    onOpen: (ChatSession) -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit
) {
    var pendingDelete by remember { mutableStateOf<ChatSession?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Чаты", style = MaterialTheme.typography.headlineSmall)
            Row {
                TextButton(onClick = onCreate) { Text("+ Новый") }
                TextButton(onClick = onBack) { Text("Назад") }
            }
        }
        Text(
            "У каждого чата своя история, своя папка проекта и своя модель.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (sessions.isEmpty()) {
            Text("Чатов пока нет. Создай первый.")
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sessions, key = { it.id }) { session ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onOpen(session) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (session.id == currentId) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    (if (session.id == currentId) "✓ " else "") + session.title,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    buildString {
                                        append(session.messages.size).append(" сообщ. · ")
                                        append(session.modelId.ifBlank { "модель не выбрана" })
                                        append(if (session.projectRootUri != null) " · папка выбрана" else " · без папки")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (session.lastActivity > 0) {
                                    Text(
                                        ChatStore.formatTimestamp(session.lastActivity) + " UTC",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = { pendingDelete = session }) { Text("−") }
                        }
                    }
                }
            }
        }
    }

    val target = pendingDelete
    if (target != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Удалить чат?") },
            text = { Text("«${target.title}» и его история будут удалены. Файлы проекта не затрагиваются.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDelete(target.id)
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Отмена") } }
        )
    }
}


/** Открывает созданную HTML-презентацию в браузере телефона. */
private fun openInBrowser(context: android.content.Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "text/html")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(intent) }
}
