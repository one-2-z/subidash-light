# SubiDash Light: release APK в Docker

Единый актуальный образ использует JDK 17, Gradle 9.9.4 из wrapper, AGP 9.3.1,
Android Platform 37.1 и Build Tools 36.0.0. Старый рецепт для AGP 8.5 / Gradle 8.9
удалён: он больше не соответствует проекту.

```bash
# Из корня репозитория
docker build -f Dockerfile.build -t subidash-light-build .

docker run --rm -m 6g \
  -v "$PWD":/src \
  -v subidash-gradle9:/gradle \
  -v subidash-android:/root/.android \
  -v subidash-build:/src/app/build \
  subidash-light-build
```

Результат: `app/build/outputs/apk/release/subidash-light-<версия>.apk`.
В образе собирается universal APK (`-PnoSplits`); локальные per-ABI варианты
можно получить обычным `assembleRelease` без этого параметра.

## Подпись

- Без release-параметров Gradle использует debug signing config. Такой APK не
  гарантированно обновит установленную production-сборку.
- Для release key передайте `SUBARU_RELEASE_STORE`, `SUBARU_RELEASE_ALIAS` и
  `SUBARU_RELEASE_PASSWORD` через `GRADLE_ARGS` или Gradle properties.
- Не помещайте keystore и пароли в репозиторий, Docker build context или image.

## Проверка окружения

```bash
docker run --rm -v "$PWD":/src -v subidash-gradle9:/gradle \
  subidash-light-build bash -c "cd /src && ./gradlew --version"
```

Ожидаемая версия wrapper — Gradle 9.9.4. Для повторных сборок можно сохранять
тома `subidash-gradle9`, `subidash-android` и `subidash-build`.
