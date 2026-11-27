# PocketForge

PocketForge — самостоятельная нативная Android-среда для работы с облачными ИИ-моделями и проектами пользователя.

## Этапы 1–2 — текущая реализация

В рабочей ветке `stage-1/implementation` подготовлен стартовый Android-проект:
- Kotlin + Jetpack Compose, минимальный русскоязычный интерфейс.
- Настройки Freepay: OpenAI-compatible и Anthropic Messages API.
- Ручной ввод Base URL и ID модели.
- Потоковый чат через SSE.
- Шифрование API-ключа AES-GCM с ключом в Android Keystore.
- Локальное хранение настроек подключения.
- GitHub Actions для сборки Debug APK.

**Важно:** это ранний каркас. Сборка ещё должна пройти CI, а API-запросы — проверку на реальном ключе и устройстве. Поддержка загрузки списка моделей, отмены генерации и постоянной истории чатов пока не завершена. APK пока не опубликован.

## Этап 2 — проекты и редактор\n\nВ рабочей ветке `stage-2/workspace-editor` добавлен первый рабочий слой Workspace:\n- выбор папки через Android Storage Access Framework (SAF);\n- сохранение доступа к выбранной папке между запусками;\n- просмотр папок и файлов;\n- чтение и редактирование текстовых файлов до 2 МБ;\n- создание новых текстовых файлов;\n- резервная копия исходного файла перед сохранением в `.pocketforge-backups`.\n\nЭто базовый текстовый редактор, не IDE-редактор с подсветкой синтаксиса. Поиск, diff и отмена изменений остаются следующими задачами этапа.\n\n## Требования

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


## Перенос настроек и обновления

- В приложении доступны экспорт и импорт настроек подключения.
- Резервная копия включает Base URL, ID модели, протокол и API-ключ.
- Файл резервной копии шифруется паролем пользователя (PBKDF2-HMAC-SHA256 + AES-256-GCM). Пароль не хранится в приложении; без него восстановление невозможно.
- Для обычного обновления Android требует совпадения `applicationId` и сертификата подписи, а также более высокого `versionCode`. Сейчас `applicationId` остаётся `space.pocketforge`, версия повышена до `0.2.0` / code 2.
- Debug APK из разных CI-запусков может иметь разные debug-сертификаты. Для обновлений без удаления нужно один раз настроить постоянный ключ подписи в GitHub Actions Secrets: `POCKETFORGE_KEYSTORE_BASE64`, `POCKETFORGE_KEYSTORE_PASSWORD`, `POCKETFORGE_KEY_ALIAS`, `POCKETFORGE_KEY_PASSWORD`. После этого CI дополнительно публикует подписанный Release APK. Не коммить keystore или пароли в репозиторий.
