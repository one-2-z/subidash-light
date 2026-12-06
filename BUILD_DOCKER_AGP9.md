# Subidash Light: сборка release APK на AGP 9.2 (инструкция для агента)

Задача: собрать `assembleRelease` и вернуть APK и его размер. Тесты и lint не нужны.

## Что изменено в проекте (сообщить боту)

- AGP **9.2.0**, Kotlin Gradle plugin **2.2.10** (`compose`-плагин), Gradle **9.4.1** (wrapper).
- Плагин `org.jetbrains.kotlin.android` удалён: Kotlin компилируется встроенным (built-in Kotlin, AGP 9.0+). Не добавлять его обратно.
- Переименование APK теперь в `doLast` у `assembleRelease` (файлы `app-release.apk` → `subidash-light-<версия>.apk`).
- `kotlinOptions {}` заменён на `kotlin { compilerOptions { jvmTarget.set(JVM_17) } }`.
- Версия приложения: **0.31**. В 0.30 образ и compileSdk 37.1 прошли; сборка остановилась на 4 ошибках в коде и манифесте (minSdk 23 против 24 у `material3-ripple` 1.5.0; `Shortcuts.kt`, `I18nText.kt`, `LensDial.kt`). В 0.31 они исправлены, `minSdk = 24`. Ожидаемый файл: `subidash-light-0.31.apk`. Образ тот же, пересобирать не нужно (если он остался от 0.30).

## Требования, которые должны выполниться

- Gradle 9.4.1: берётся из `gradle/wrapper/gradle-wrapper.properties` (`gradle-9.4.1-bin.zip`). Старый Gradle 8.9 не использовать: образ и том `subidash-gradle9` для него не предназначены.
- JDK 17, Platform 37.1, Build Tools 36.0.0 (в образе `Dockerfile.build.agp9`).

## Шаги

```bash
# 1. из корня проекта (где settings.gradle.kts)
docker build -f Dockerfile.build.agp9 -t subidash-light-build-agp9 .

# 2. сборка; отдельный том кэша Gradle 9, чтобы не смешивать с кэшем 8.9.
#    Том build/ сохраняет результаты между сборками: повторная сборка идёт только по изменённому.
#    Демон Gradle не выключаем (без --no-daemon), кэш и конфигурационный кэш включены в gradle.properties.
docker run --rm -m 6g \
  -v "$PWD":/src \
  -v subidash-gradle9:/gradle \
  -v subidash-android:/root/.android \
  -v subidash-build:/src/app/build \
  subidash-light-build-agp9
```

Для повторных сборок (после первой) отдельные действия не нужны: тома `subidash-gradle9`, `subidash-android`
и `subidash-build` переиспользуются. Контейнер не удаляйте между сборками. Если сборка пошла странно,
один раз удалите том `subidash-build` (`docker volume rm subidash-build`) и соберите заново.

Результат: `app/build/outputs/apk/release/subidash-light-<версия>.apk`.
Сообщить: имя файла, размер в МБ (`ls -l app/build/outputs/apk/release/`) и SHA-256.

## Проверка версии Gradle перед сборкой (обязательно)

```bash
docker run --rm -v "$PWD":/src -v subidash-gradle9:/gradle subidash-light-build-agp9 \
  bash -c "cd /src && ./gradlew --version"
```

В выводе должно быть `Gradle 9.4.1`. Если там `8.9` — остановиться и сообщить, не собирать.

## Подпись

Как в `BUILD_DOCKER.md`: без ключа релиз подписывается debug-ключом из тома `subidash-android`. Свой ключ через `-e GRADLE_ARGS="-PSUBARU_RELEASE_STORE=... -PSUBARU_RELEASE_ALIAS=... -PSUBARU_RELEASE_PASSWORD=..."`. Keystore и пароль не коммитить.

## Если сборка упала

Вернуть первые строки с `e:` (ошибки Kotlin), `FAILURE:` с именем задачи или сообщение про несовместимую версию AGP/Gradle. Ничего в коде не исправлять.

## Заметки

- Нужно не меньше 6 ГБ RAM контейнеру.
- Первая сборка скачивает Gradle 9.4.1 и зависимости (несколько минут).

## Если образ не собирается (0.30)

Если `sdkmanager "platforms;android-37.1"` отвечает «пакет не найден»: не менять файлы, выполнить в образе `sdkmanager --list | grep -i "platforms;android-3"` и вернуть вывод (нужны более новые `commandlinetools`: в Dockerfile стоит `commandlinetools-linux-11076708`; вернуть также строку `sdkmanager --version` и вывод шага `sdkmanager --list` из журнала сборки образа).

## Если сборка падает на compileSdk (0.28)

Если ошибка про `minCompileSdk` или `37.1` (в блоге Google для BOM 2026.11.01 назван compileSdk 37.1, а в метаданных его `ui` и `material3` стоит 37): вернуть строки ошибки, ничего не менять. Запасной вариант: BOM 2026.09.00 (Material 3 1.4.0, compileSdk 37).

## Что вернуть после успешной сборки (0.28)

- `./gradlew :app:dependencies --configuration releaseRuntimeClasspath | grep -E "material3|compose.ui:ui:|compose.foundation:foundation:"`
- Размер APK и SHA-256.

## Если сборка падает на compileSdk 37.1 (0.30)

Вернуть строки ошибки целиком, ничего не менять. Возможные причины: AGP 9.2 не принимает `minorApiLevel = 1` (поддерживает до 37.0); значение `android.suppressUnsupportedCompileSdk=37.1` записано не в том виде.

## Если сборка падает на ошибках кода (0.31)

Вернуть первые строки с `e:` целиком (файл:строка:столбец и текст). Ничего не менять. Предупреждения `w:` и «extractNativeLibs» не присылать.
