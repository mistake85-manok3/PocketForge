package space.pocketforge.workspace

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
fun WorkspaceScreen(
    agentMode: Boolean = false,
    onAgentModeChange: (Boolean) -> Unit = {},
    fullAccess: Boolean = false,
    onFullAccessChange: (Boolean) -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val repository = remember { WorkspaceRepository(context) }
    val preferences = remember { context.getSharedPreferences("workspace_preferences", 0) }
    val scope = rememberCoroutineScope()
    val directoryStack = remember { mutableStateListOf<Uri>() }
    var entries by remember { mutableStateOf<List<WorkspaceEntry>>(emptyList()) }
    var rootUri by remember { mutableStateOf(preferences.getString("root_uri", null)?.let(Uri::parse)) }
    var currentDirectory by remember { mutableStateOf<Uri?>(rootUri) }
    var selectedFile by remember { mutableStateOf<Uri?>(null) }
    var editorParent by remember { mutableStateOf<Uri?>(null) }
    var editorName by remember { mutableStateOf("") }
    var editorText by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Выбери папку проекта на устройстве.") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newFileName by remember { mutableStateOf("Новый файл.txt") }
    var showCreateDirDialog by remember { mutableStateOf(false) }
    var newDirName by remember { mutableStateOf("Новая папка") }
    var pendingDelete by remember { mutableStateOf<WorkspaceEntry?>(null) }

    /** Системный список программ: браузер, редактор, просмотрщик — что есть на телефоне. */
    fun openWithOtherApp(fileUri: Uri, name: String) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri, mimeOf(name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Открыть с помощью").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(chooser)
            status = "Выбери приложение для $name."
        } catch (_: Exception) {
            status = "Не нашлось приложения, которое откроет $name."
        }
    }

    fun refresh(uri: Uri) {
        scope.launch {
            isLoading = true
            try {
                entries = withContext(Dispatchers.IO) { repository.list(uri) }
                currentDirectory = uri
                status = "Элементов: ${entries.size}"
            } catch (error: Exception) {
                status = error.message ?: "Не удалось прочитать папку."
            } finally {
                isLoading = false
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                preferences.edit().putString("root_uri", uri.toString()).apply()
                rootUri = uri
                currentDirectory = uri
                directoryStack.clear()
                directoryStack.add(uri)
                selectedFile = null
                status = "Папка проекта подключена."
                refresh(uri)
            } catch (error: Exception) {
                status = "Не удалось получить доступ к папке: ${error.message ?: "ошибка"}"
            }
        }
    }

    LaunchedEffect(rootUri) {
        if (rootUri != null && directoryStack.isEmpty()) {
            directoryStack.add(rootUri!!)
            refresh(rootUri!!)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Проект", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onBack) { Text("К чату") }
        }

        if (selectedFile == null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Агент", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Доступ к файлам проекта из чата",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = agentMode, onCheckedChange = onAgentModeChange)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Полный доступ", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Применять изменения без подтверждения",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = fullAccess, onCheckedChange = onFullAccessChange)
                    }
                    if (fullAccess) {
                        Text(
                            "Включено: агент меняет файлы сам, резервные копии сохраняются.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { folderPicker.launch(rootUri) }) { Text(if (rootUri == null) "Выбрать папку" else "Сменить папку") }
                if (currentDirectory != null) {
                    TextButton(onClick = { showCreateDialog = true }) { Text("Новый файл") }
                    TextButton(onClick = { showCreateDirDialog = true }) { Text("Новая папка") }
                }
            }
            Text(status, style = MaterialTheme.typography.bodySmall)
            if (directoryStack.size > 1) {
                TextButton(onClick = {
                    directoryStack.removeAt(directoryStack.lastIndex)
                    refresh(directoryStack.last())
                }) { Text("← На уровень выше") }
            }
            if (isLoading) {
                CircularProgressIndicator()
            } else if (rootUri == null) {
                Text("Выбери папку, к которой PocketForge получит доступ. Разрешение можно отозвать в настройках Android.")
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(entries, key = { it.uri.toString() }) { entry ->
                        Card(modifier = Modifier.fillMaxWidth().clickable {
                            if (entry.isDirectory) {
                                directoryStack.add(entry.uri)
                                refresh(entry.uri)
                            } else {
                                val parent = currentDirectory
                                scope.launch {
                                    isLoading = true
                                    try {
                                        editorText = withContext(Dispatchers.IO) { repository.readText(entry.uri) }
                                        selectedFile = entry.uri
                                        editorParent = parent
                                        editorName = entry.name
                                        status = "Файл открыт. Перед сохранением будет создана резервная копия."
                                    } catch (error: Exception) {
                                        status = error.message ?: "Не удалось открыть файл."
                                    } finally {
                                        isLoading = false
                                    }
                                }
                            }
                        }) {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text((if (entry.isDirectory) "📁 " else "📄 ") + entry.name)
                                    if (!entry.isDirectory) Text("${entry.size} байт", style = MaterialTheme.typography.bodySmall)
                                }
                                if (!entry.isDirectory) {
                                    TextButton(onClick = { openWithOtherApp(entry.uri, entry.name) }) { Text("Открыть") }
                                }
                                TextButton(onClick = { pendingDelete = entry }) { Text("Удалить") }
                            }
                        }
                    }
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(editorName, style = MaterialTheme.typography.titleMedium)
                Row {
                    selectedFile?.let { file ->
                        TextButton(onClick = { openWithOtherApp(file, editorName) }) { Text("Открыть в…") }
                    }
                    TextButton(onClick = { selectedFile = null; currentDirectory?.let(::refresh) }) { Text("Закрыть") }
                }
            }
            Text("Изменения сохраняются в исходный файл. Перед записью создаётся копия в .pocketforge-backups.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = editorText,
                onValueChange = { editorText = it },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = { Text("Содержимое файла") },
                minLines = 8
            )
            Button(
                onClick = {
                    val file = selectedFile
                    val parent = editorParent
                    if (file != null && parent != null) {
                        scope.launch {
                            isLoading = true
                            try {
                                withContext(Dispatchers.IO) { repository.writeTextWithBackup(file, parent, editorText) }
                                status = "Файл сохранён. Резервная копия создана."
                                selectedFile = null
                                currentDirectory?.let(::refresh)
                            } catch (error: Exception) {
                                status = error.message ?: "Не удалось сохранить файл."
                            } finally {
                                isLoading = false
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isLoading
            ) { Text(if (isLoading) "Сохранение…" else "Сохранить") }
            Text(status, style = MaterialTheme.typography.bodySmall)
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Создать файл") },
            text = {
                OutlinedTextField(value = newFileName, onValueChange = { newFileName = it }, label = { Text("Имя файла") }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    val directory = currentDirectory
                    if (directory != null) {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { repository.createTextFile(directory, newFileName) }
                                showCreateDialog = false
                                status = "Файл создан."
                                refresh(directory)
                            } catch (error: Exception) {
                                status = error.message ?: "Не удалось создать файл."
                            }
                        }
                    }
                }) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Отмена") } }
        )
    }

    if (showCreateDirDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDirDialog = false },
            title = { Text("Создать папку") },
            text = {
                OutlinedTextField(
                    value = newDirName,
                    onValueChange = { newDirName = it },
                    label = { Text("Имя папки") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val directory = currentDirectory
                    if (directory != null) {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { repository.createDirectory(directory, newDirName) }
                                showCreateDirDialog = false
                                status = "Папка создана."
                                refresh(directory)
                            } catch (error: Exception) {
                                status = error.message ?: "Не удалось создать папку."
                            }
                        }
                    }
                }) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { showCreateDirDialog = false }) { Text("Отмена") } }
        )
    }

    val target = pendingDelete
    if (target != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(if (target.isDirectory) "Удалить папку?" else "Удалить файл?") },
            text = {
                Text(
                    if (target.isDirectory) {
                        "«${target.name}» будет удалена. Удаляются только пустые папки."
                    } else {
                        "«${target.name}» будет удалён. Копия содержимого сохранится в .pocketforge-backups."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val directory = currentDirectory
                    pendingDelete = null
                    scope.launch {
                        isLoading = true
                        try {
                            withContext(Dispatchers.IO) {
                                if (target.isDirectory) {
                                    repository.deleteEmptyDirectory(target.uri)
                                } else {
                                    val parent = directory ?: throw IOException("Не удалось определить папку файла.")
                                    repository.deleteFileWithBackup(target.uri, parent)
                                }
                            }
                            status = if (target.isDirectory) "Папка удалена."
                            else "Файл удалён, копия сохранена в .pocketforge-backups."
                            directory?.let(::refresh)
                        } catch (error: Exception) {
                            status = error.message ?: "Не удалось удалить."
                        } finally {
                            isLoading = false
                        }
                    }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Отмена") } }
        )
    }
}


/** MIME-тип по расширению: от него зависит, какие программы предложит система. */
private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "html", "htm" -> "text/html"
    "md" -> "text/markdown"
    "txt", "log", "kt", "kts", "java", "py", "js", "ts", "css", "sh", "bat", "ps1" -> "text/plain"
    "json" -> "application/json"
    "xml" -> "application/xml"
    "csv" -> "text/csv"
    "pdf" -> "application/pdf"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "mp3" -> "audio/mpeg"
    "mp4" -> "video/mp4"
    "zip" -> "application/zip"
    else -> "*/*"
}
