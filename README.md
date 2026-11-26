# PocketForge

PocketForge — нативная Android-среда для работы с облачными ИИ-моделями над локальными проектами.

## Цель первого этапа

Подготовить основу приложения на Kotlin и Jetpack Compose: русскоязычный интерфейс, экран настроек провайдера, подключение к API и чат с потоковыми ответами. Первый приоритет — Freepay (OpenAI-совместимый и Anthropic API).

## Текущий статус

Репозиторий содержит начальную документацию и каркас Android-приложения. Это не готовый APK. Сборка и проверка на устройстве должны выполняться в Android Studio или Gradle-среде с установленным Android SDK.

## Требования

- Android Studio с поддержкой Kotlin и Jetpack Compose.
- JDK 17.
- Android SDK 35.
- Gradle 8.9 (wrapper следует сгенерировать командой `gradle wrapper --gradle-version 8.9`).

## Сборка

После генерации Gradle Wrapper:

```bash
./gradlew assembleDebug
```

Windows:

```powershell
.\gradlew.bat assembleDebug
```

APK появится в `app/build/outputs/apk/debug/`.

## Безопасность

Не добавляйте API-ключи в исходники, Git, логи, скриншоты или сообщения. Ключ вводится непосредственно в приложении и хранится с использованием Android Keystore.

## Документы

- [Архитектура](docs/ARCHITECTURE.md)
- [План разработки](docs/ROADMAP.md)
- [Безопасность](docs/SECURITY.md)
- [Правила для ИИ-разработчика](AGENTS.md)
