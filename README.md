# PocketForge

PocketForge — самостоятельная нативная Android-среда для работы с облачными ИИ-моделями и проектами пользователя.

## Этап 1 — текущая реализация

В рабочей ветке `stage-1/implementation` подготовлен стартовый Android-проект:
- Kotlin + Jetpack Compose, минимальный русскоязычный интерфейс.
- Настройки Freepay: OpenAI-compatible и Anthropic Messages API.
- Ручной ввод Base URL и ID модели.
- Потоковый чат через SSE.
- Шифрование API-ключа AES-GCM с ключом в Android Keystore.
- Локальное хранение настроек подключения.
- GitHub Actions для сборки Debug APK.

**Важно:** это ранний каркас. Сборка ещё должна пройти CI, а API-запросы — проверку на реальном ключе и устройстве. Поддержка загрузки списка моделей, отмены генерации и постоянной истории чатов пока не завершена. APK пока не опубликован.

## Требования

- Android Studio с поддержкой Kotlin и Jetpack Compose.
- JDK 17.
- Android SDK Platform 35.
- Gradle 8.9.

## Сборка

Если Gradle установлен:

```bash
gradle assembleDebug
```

Либо сгенерировать Gradle Wrapper:

```bash
gradle wrapper --gradle-version 8.9
```

После этого:

Windows:
```powershell
.\gradlew.bat assembleDebug
```

Linux/macOS:
```bash
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Настройка Freepay

OpenAI-compatible Base URL: `https://api.freepay.space/v1`

Anthropic Base URL: `https://api.freepay.space`

В приложении нужно указать API-ключ и точный ID модели из личного кабинета Freepay. Не добавляйте ключ в исходники, Git, логи или сообщения.

## Документы

- [Архитектура](docs/ARCHITECTURE.md)
- [План разработки](docs/ROADMAP.md)
- [Безопасность](docs/SECURITY.md)
- [Правила для ИИ-разработчика](AGENTS.md)
