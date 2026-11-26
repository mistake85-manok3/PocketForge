package space.pocketforge

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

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

private data class ChatMessage(val text: String, val fromUser: Boolean)

@Composable
private fun PocketForgeApp() {
    var showSettings by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var apiBaseUrl by remember { mutableStateOf("https://api.freepay.space/v1") }
    var modelId by remember { mutableStateOf("") }
    val messages = remember { mutableStateListOf<ChatMessage>() }

    if (showSettings) {
        SettingsScreen(
            baseUrl = apiBaseUrl,
            onBaseUrlChange = { apiBaseUrl = it },
            modelId = modelId,
            onModelIdChange = { modelId = it },
            onBack = { showSettings = false }
        )
    } else {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("PocketForge", style = MaterialTheme.typography.headlineSmall)
                    Text("Мобильная среда разработки", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { showSettings = true }) {
                    Text("Настройки")
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Text(
                    text = if (modelId.isBlank()) "Модель не выбрана" else "Модель: $modelId",
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (messages.isEmpty()) {
                    item {
                        Text(
                            "Привет! Здесь будет чат с облачной ИИ-моделью. Сначала настрой подключение.",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                items(messages) { chatMessage ->
                    MessageBubble(chatMessage)
                }
            }

            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Напиши сообщение…") },
                minLines = 1,
                maxLines = 5
            )
            Button(
                onClick = {
                    if (message.isNotBlank()) {
                        messages.add(ChatMessage(message.trim(), true))
                        messages.add(ChatMessage("Подключение к API будет реализовано следующим шагом.", false))
                        message = ""
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Отправить")
            }
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(0.88f),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (message.fromUser) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            )
        ) {
            Text(message.text, modifier = Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun SettingsScreen(
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    modelId: String,
    onModelIdChange: (String) -> Unit,
    onBack: () -> Unit
) {
    var apiKey by remember { mutableStateOf("") }
    var protocol by remember { mutableStateOf("OpenAI API") }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Подключение ИИ", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Назад") }
        }
        Text("Провайдер: Freepay", style = MaterialTheme.typography.titleMedium)
        Text("Протокол")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                protocol = "OpenAI API"
                onBaseUrlChange("https://api.freepay.space/v1")
            }) { Text("OpenAI") }
            TextButton(onClick = {
                protocol = "Anthropic API"
                onBaseUrlChange("https://api.freepay.space")
            }) { Text("Anthropic") }
        }
        Text("Выбран: $protocol")
        OutlinedTextField(
            value = baseUrl,
            onValueChange = onBaseUrlChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Адрес API") },
            singleLine = true
        )
        OutlinedTextField(
            value = modelId,
            onValueChange = onModelIdChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("ID модели") },
            singleLine = true
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("API-ключ") },
            singleLine = true
        )
        Text(
            "На этом раннем каркасе настройки пока не сохраняются и запросы ещё не отправляются.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text("Сохранить (макет)")
        }
    }
}
