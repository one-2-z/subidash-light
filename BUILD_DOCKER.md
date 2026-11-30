# Subidash Light: сборка release APK в Docker (инструкция для агента)

Задача: собрать `assembleRelease` и вернуть APK и его размер. Тесты, lint-отчёты и прочие проверки не нужны.

## Шаги

```bash
# 1. из корня проекта (где settings.gradle.kts)
docker build -f Dockerfile.build -t subidash-light-build .

# 2. сборка; кэш Gradle в томе, чтобы повторные сборки шли быстро
docker run --rm -m 6g \
  -v "$PWD":/src \
  -v subidash-gradle:/gradle \
  -v subidash-android:/root/.android \
  subidash-light-build
```

Результат: `app/build/outputs/apk/release/subidash-light-1.0-beta14.apk`.
Сообщить: размер файла в МБ (`ls -l app/build/outputs/apk/release/`).

## Подпись

- Без ключа релиз подписывается debug-ключом из `/root/.android/debug.keystore`. Том `subidash-android` нужен, чтобы ключ был один и тот же между сборками.
- Такой APK **не встанет поверх** установленной 1.0-beta14 (другая подпись): только с удалением старой версии.
- Чтобы подписать своим ключом, положить keystore в проект и добавить к `docker run`:
  ```bash
  -e GRADLE_ARGS="-PSUBARU_RELEASE_STORE=/src/release.jks -PSUBARU_RELEASE_ALIAS=<alias> -PSUBARU_RELEASE_PASSWORD=<пароль>"
  ```
  Keystore и пароль в git не коммитить.

## Если сборка упала

Вернуть первые строки с `e:` (ошибки Kotlin) или `FAILURE:` с именем задачи, файлом и номером строки. Ничего в коде не исправлять.

## Заметки

- Нужно ≥ 6 ГБ RAM контейнеру: `gradle.properties` задаёт `-Xmx3g`, плюс R8.
- Первая сборка скачивает Gradle 8.9 и зависимости (несколько минут).
- `lintVitalRelease` входит в `assembleRelease` и проверяет `NewApi`; ошибку из него тоже вернуть как есть.
