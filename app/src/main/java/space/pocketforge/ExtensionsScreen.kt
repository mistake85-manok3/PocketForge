package space.pocketforge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import space.pocketforge.extensions.InstalledExtension

@Composable
internal fun ExtensionsScreen(
    extensions: List<InstalledExtension>,
    enabledSkillIds: Set<String>,
    onToggleSkill: (String, Boolean) -> Unit,
    onImport: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Расширения и навыки", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onBack) { Text("Назад") }
        }
        Text(
            "Установленные пакеты хранятся отдельно от проекта. Выбранные инструкции передаются агенту только в этом чате. Реальные инструменты расширений подключаются отдельно; сам навык не даёт доступ к сети или файлам.",
            style = MaterialTheme.typography.bodyMedium
        )
        Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
            Text("Импортировать .pfplugin")
        }
        if (extensions.isEmpty()) {
            Text("Пока нет установленных расширений. Импортируй файл .pfplugin.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(extensions, key = { "${it.id}:${it.version}" }) { extension ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(extension.name, style = MaterialTheme.typography.titleMedium)
                            Text("v${extension.version} · ${extension.id}", style = MaterialTheme.typography.bodySmall)
                            if (extension.description.isNotBlank()) Text(extension.description, style = MaterialTheme.typography.bodyMedium)
                            extension.skills.forEach { skill ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                                        Text(skill.name, style = MaterialTheme.typography.bodyLarge)
                                        if (skill.description.isNotBlank()) Text(skill.description, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Checkbox(
                                        checked = skill.id in enabledSkillIds,
                                        onCheckedChange = { checked -> onToggleSkill(skill.id, checked) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
