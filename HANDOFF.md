# SubiDash Light 0.71 · этап 8.8 · ModifierParameter

## 1. Цель и критерии готовности

Устранить восемь замечаний Compose `ModifierParameter` с сохранением смысла аргументов, затем проверить сборку, тесты и Lint. **Этап 8.8 завершён локально.**

Актуальная копия — `D:\Progects\subidash`, ветка `subidash-light-upgrade`, HEAD `78aa9bd`. В `D:\Subidash - codex\subidash-light` остаётся прежняя копия master.

## 2. Что изменено

Пути относительно `app/src/main/java/com/o2z/subidash/light/`.

- `ui/Components.kt` — перегрузки `T` и `Chip` с обязательными аргументами перед `modifier`. Сохранены короткие вызовы, размер по умолчанию 14 sp, цвет C.Text, обычное начертание и вариант без значка. Отрисовка у каждого компонента остаётся в одной функции. В `DemoPill` параметр `modifier` теперь первый. В `MainActivity.kt` ширина и `short` передаются по имени.
- `ui/Info.kt` — в короткой форме `InfoButton` заголовок используется как ключ, в полной форме ключ обязателен.
- `ui/HomeEditor.kt` и `ui/HomeScreen.kt` — у `FreeArea` первым модификатором идёт `modifier`, в обоих вызовах `modifier` и `longPress` указаны по имени. В `HomeCluster` передаётся цепочка `weight → fillMaxWidth → then(longPress)`, обработчик добавляется один раз.
- `ui/HomeWidgets.kt` — у `PlayerButton` модификатор перед флагами, передача состояния, источника взаимодействий и нажатия по имени. В `ui/components/SubieDashboard.kt` у `SubieDashboardScreen` модификатор сразу после обязательных параметров. Вызов с именованными аргументами сохранён.

## 3. Проверки и фактические результаты

Перед изменениями локальным парсером Kotlin PSI проверены формы вызовов, в том числе 1367 вызовов `T`, 447 вызовов `Chip` и 23 вызова `InfoButton`. Для анализа окончания строк CRLF нормализованы в памяти.

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --offline --console=plain --no-daemon --no-configuration-cache --continue
git -c core.safecrlf=false diff --check
```

**BUILD SUCCESSFUL за 4 мин 23 с**. По XML из `app/build/test-results/testDebugUnitTest/` прошли 2 052 теста в 226 наборах, без ошибок, отказов и пропусков. В `app/build/reports/lint-results-debug.xml` 0 ошибок, 23 предупреждения вместо 31 и 0 подсказок. `ModifierParameter` уменьшились с 8 до 0, `StaticFieldLeak` по-прежнему 0. Правила проверок не менялись. `git diff --check` прошёл.

## 4. Что осталось и откуда начать

**Следующий этап — 8.9 на компьютере.** Открыть `app/build/reports/lint-results-debug.xml`, сопоставить каждое замечание с местом вызова и проверить, какие штатные API доступны на Android 9 и поддерживаемых магнитолах. После изменений повторить команды из раздела 3 и сверить отчёты XML.

### Предлагаемый план после 8.8

| Этап | Задача и критерий проверки |
| --- | --- |
| 8.9 | Разобрать 5 `PrivateApi` и 1 `DiscouragedApi`. Сохранить совместимость с магнитолами, для оставшихся вызовов описать причины и поведение при недоступности API. |
| 8.10 | Проверить 2 `ExportedService`, 1 `HardwareIds` и 1 `BatteryLife`. Уточнить назначение внешних интеграций, идентификаторов и фоновой работы. |
| 8.11 | Разобрать по одному `UnusedAttribute`, `OldTargetApi` и `NewerVersionAvailable`. Оценить последствия обновления платформы и зависимостей до изменения версий. |
| 8.12 | Сверить 5 пар `ApplySharedPref` и `UseKtx` для TCU с выводами этапа 8.6. Сохранить синхронную запись и проверку результата `commit()`. |
| 8.13–8.14 | Проверить устаревшие API и совместимость с Gradle 10. Провести итоговый аудит этапов 8.1–8.13, повторить тесты и Lint. |
| 9 | На компьютере проверить отмену задач и остановку служб, длительную работу и кеши, восстановление USB и Bluetooth на моделях, целостность SQLite, CSV и резервных копий, расчёты интерфейса для разных экранов. Зафиксировать результаты полного прогона. |
| 10 | Провести согласованные испытания на тестовом Samsung по сценарию ниже. Отдельно перечислить проверки, для которых нужна магнитола или автомобиль. |
| 11 | Подготовить Release APK, проверить подпись и возможность обновления поверх установленной версии. Составить список изменений. Коммит, push и публикация требуют согласования владельца. |

### Этап 10 · автономные испытания на Samsung

Владелец планирует предоставить тестовый Samsung. **Этап не запущен.** После команды владельца на испытания выполнять доступные сценарии самостоятельно. Системные подтверждения, требующие действий на телефоне, могут потребовать участия владельца.

1. **Подготовка.** Нужны питание, доступный экран, USB-отладка и разрешение ADB для компьютера. Перед испытаниями проверить доступность именно тестового аппарата, версию Android, установленную сборку и совместимость подписи. Установку тестовой сборки выполнять в согласованных пределах. Сохранить данные приложения. Использовать деморежим и синтетические CSV.
2. **Исходные замеры.** Зафиксировать версию сборки, настройки экрана и условия теста. Измерить холодный запуск, память, CPU и время кадров в простое, при записи и после возврата из фона. Сравнивать повторы на одном устройстве при одинаковых настройках.
3. **Пункт 7.3 остаётся открытым.** Для повтора нужно отдельное согласование. На эмуляторе CSV был виден в «Загрузках», но не открылся в просмотрщике. На Samsung открыть небольшой синтетический CSV, один раз увеличить масштаб таблицы, сохранить видимый отрезок из трёх строк и построчно сверить экспорт с экраном. Проверить отмену импорта и повторный выбор того же файла.
4. **Интерфейс и жизненный цикл.** Проверить ориентацию и масштаб, графики, долгое нажатие в свободной раскладке, подсказки, кнопки плеера и демо-метку. Повторить сворачивание, пересоздание Activity, перезапуск службы и выход до и после начала воспроизведения. При наличии 2ГИС проверить закрытие карты при оставшихся подсказках.
5. **Длительная работа и отчёт.** При доступной сессии провести длительную запись, отслеживать рост памяти, сборку мусора, пропуски кадров, ANR и сбои. Проверить сохранность записей. Для воспроизводимых дефектов записать шаги, после исправлений повторить сценарии и сравнить показатели до и после. Отдельно отметить заблокированные и непроведённые проверки.

Работу с реальным ЭБУ, аппаратные функции FYT, сон и пробуждение по ACC и физическое переподключение USB проверять на соответствующем оборудовании. Результаты Samsung на них не распространять.

## 5. Ограничения и выводы

Сборка и проверки выполнены на компьютере. Отрисовка и обработка жестов на Android не проверялись. При отдельно согласованном проходе проверить долгое нажатие, свободную раскладку, подсказки, ширину кнопок плеера и демо-метку. Для новой попытки 7.3 требуется отдельное согласование.

Все изменения 8.1–8.8 локальные, без коммита, push, сборки APK и установки. Сохранить существующие файлы пользователя, в том числе неотслеживаемые `ui/LogImport.kt`, `SettingsPreferencesTest.kt` и `service/MediaLifecycleTest.kt`, перечисленные в этапе 8.7.

---

# История · SubiDash Light 0.71 · этап 8.7 · StaticFieldLeak

## 1. Цель и критерии готовности

Проверить 18 предупреждений `StaticFieldLeak`, убрать удержание экрана, кадров и ресурсов проигрывателя после завершения работы и подтвердить изменения JVM-тестами и Android Lint. **Этап 8.7 завершён локально.**

Актуальная рабочая копия — `D:\Progects\subidash`, ветка `subidash-light-upgrade`, HEAD `78aa9bd`. Каталог `D:\Subidash - codex\subidash-light` содержит старую копию master.

## 2. Что изменено

На каждое из девяти полей приходилось два сообщения Lint, одно об объекте Kotlin и одно о поле. Во все девять изначально записывался `applicationContext`. Прямого удержания `Activity`, `View` или экземпляра службы этими полями не обнаружено. Отдельно проверены очереди, корутины и освобождение ресурсов.

Пути относительно `app/src/main/java/com/o2z/subidash/light/`.

- `data/CustomGauges.kt`, `data/Scales.kt`, `service/AudioFx.kt` и `service/FmRadio.kt` хранят нужные `SharedPreferences`. В `FmRadio` текущий тюнер берётся из `AudioPlatforms.state`, поэтому учитывается результат фонового распознавания платформы.
- `service/Fyt.kt` и `service/EcuService.kt` передают в `Fyt.bind` только `Application`. Повторный запуск службы не дублирует активную привязку. При восстановлении связи отменяется отложенная попытка. При отказе и перед повторной привязкой освобождается старое подключение.
- `service/DgisDashboard.kt`, `ui/ClusterNav.kt`, `ui/HomeWidgets.kt` получают контекст приложения до постановки работы в очередь. У `DgisDashboard.start` и `requestFrames` отдельные функции отписки для `DisposableEffect`. При закрытии последней карты прекращается поток JPEG, даже если другой виджет продолжает показывать подсказки. `DashboardFrames` очищает изображение и отклоняет запоздавшие кадры. События подключения обрабатываются последовательно, обратные вызовы старой привязки игнорируются.
- `service/LocalMusic.kt`, `service/yandex/YaMusic.kt`, `service/Zaycev.kt`, `service/InternetRadio.kt` используют контекст приложения для фоновых задач. `LocalMusic.release` отменяет задачи воспроизведения, загрузки обложек и отложенные действия, очищает контекст плеера. Следующий запуск может снова использовать `playbackScope`. Поздний ответ «Моей волны» не создаёт плеер заново.
- `ui/Exit.kt` и `service/EcuService.kt` вызывают `LocalMusic.stopForExit` в главном потоке. Открытие файлов могло создать ExoPlayer до запуска `PlayerService`. Если при выходе через кнопку или уведомление служба отсутствует, плеер освобождается сразу. При запущенной службе сохранён порядок закрытия медиасессии и плеера в `PlayerService.onDestroy`.
- `app/src/test/java/com/o2z/subidash/light/DgisDashboardTest.kt` и новый `app/src/test/java/com/o2z/subidash/light/service/MediaLifecycleTest.kt` добавляют шесть тестов для очереди, запросов карт, запоздалых кадров, повторной привязки FYT, отмены задач и выхода с запущенной службой и без неё.

## 3. Проверки и фактические результаты

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest --tests '*DgisDashboardTest' --tests '*MediaLifecycleTest' --tests '*MediaTest' --tests '*MiniPlayerTest' --tests '*InternetRadioUrlTest' --tests '*YaMusicTest' --tests '*PlatformDetectTest' --tests '*SampleRateTest' --tests '*LogicTest' --tests '*GaugeStyleIdsTest' --tests '*SettingsPreferencesTest' :app:lintDebug --offline --console=plain --no-daemon --no-configuration-cache --continue
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --offline --console=plain --no-daemon --no-configuration-cache --continue
git -c core.safecrlf=false diff --check
```

- В первом тесте FYT параметр `Intent?` не соответствовал Android SDK, ошибка `'bindService' overrides nothing`. Сигнатура исправлена на `Intent`. После исправления прошли 106 целевых тестов в 11 наборах за один прогон с Lint, BUILD SUCCESSFUL за 3 мин 34 с. Шестой новый тест, для явного выхода, вошёл в последующий полный прогон.
- Полный прогон после исправления обоих путей выхода завершился с **BUILD SUCCESSFUL за 3 мин 56 с**. По XML в `app/build/test-results/testDebugUnitTest/` прошли 2 052 из 2 052 тестов в 226 наборах, без отказов, ошибок и пропусков.
- В `app/build/reports/lint-results-debug.xml` 0 ошибок, 31 предупреждение вместо 49, 0 подсказок. Число `StaticFieldLeak` по этапам проверки изменилось с 18 до 1 и затем до 0. Правила, подавления и зависимости не менялись. Остальные категории сохранили прежние количества. Остались предупреждения об устаревших API и возможностях Gradle.
- Через `javap -p -c` для классов из `app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes` проверены поля, получение контекста приложения до постановки задачи 2ГИС в очередь и ветвление `stopForExit`. `git diff --check` прошёл, новый файл тестов проверен отдельно.

## 4. Что осталось и откуда начать

По 8.7 локальные проверки пройдены. Предлагаемый следующий этап 8.8 — разобрать восемь оставшихся `ModifierParameter` в отчёте Lint. При перестановке или переименовании параметров проверить позиционные и именованные вызовы, затем запустить тесты и Lint. Пять пар `UseKtx` и `ApplySharedPref` для TCU сохранены по причинам из этапа 8.6.

## 5. Ограничения и выводы

Проверка на компьютере охватывает анализ кода, байткода и JVM-тесты с подменой Android API. Дамп кучи не снимался. На Android при отдельном согласовании проверить пересоздание Activity во время загрузки музыки, закрытие карты при активных подсказках 2ГИС, перезапуск FYT и выход до и после первого воспроизведения. Для повторения 7.3 по-прежнему нужно отдельное разрешение.

Изменения 8.1–8.7 локальные, индекс пуст. Учесть неотслеживаемые `app/src/main/java/com/o2z/subidash/light/ui/LogImport.kt`, `app/src/test/java/com/o2z/subidash/light/SettingsPreferencesTest.kt` и `app/src/test/java/com/o2z/subidash/light/service/MediaLifecycleTest.kt`. APK, установка, коммит, push и публикация на этом этапе не выполнялись.

---

# История · SubiDash Light 0.71 · этап 8.6 · SQLite и SharedPreferences

## 1. Цель и критерии готовности

Разобрать 31 оставшееся замечание `UseKtx`, сохранив откат SQLite, синхронность и результаты записи настроек, проверить затронутые сценарии тестами и Lint. **Этап 8.6 завершён локально.**

## 2. Что изменено

Пути основных исходников относительно `app/src/main/java/com/o2z/subidash/light/`.

- `data/Db.kt`: `Db.compact` использует `writableDatabase.transaction(exclusive = true)`. Сохранены `@Synchronized`, порядок удаления старых данных и укрупнения интервалов, SQL и параметры.
- `data/Repo.kt`, `data/DeviceId.kt`, `service/audio/PlatformDetect.kt`: четыре синхронные записи через `edit(commit = true)` для `relaysAllOff`, ключа устройства и двух отметок проверки аудиоплатформы. В `Settings` сохранены условия миграции валюты, сброса `fuelK` и обновления `otherTurbo` под блокировкой.
- `data/CanConfig.kt`, `data/TripMeters.kt`, `RunTrail.kt`, `service/BatteryMonitor.kt`, `service/FuelSensorCal.kt`, `service/RulesHost.kt`: условные записи, удаление и перенос значений через `edit`. Показания A и B записываются вместе, как и замена единицы измерения со сбросом калибровки.
- `service/audio/FytBackends.kt`, `service/InternetRadio.kt`, `service/LocalMusic.kt`, `service/RadioLogos.kt`, `service/yandex/YaAuth.kt`, `ui/HealthScreen.kt`, `ui/MediaRadio.kt`: сохранены условия и границы групповых записей. `SharedPreferences.Editor.putAccount` заполняет редактор, которым управляет вызывающий блок `edit`.
- `app/src/test/java/com/o2z/subidash/light/SettingsPreferencesTest.kt`: раздельный учёт `apply()` и `commit()`; два новых теста для синхронной записи состояния реле и однократной миграции/исправления настроек при повторном открытии.

## 3. Проверки и фактические результаты

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest --tests '*SettingsPreferencesTest' --tests '*DbLockTest' --tests '*DeviceIdTest' --tests '*RelaySafetyTest' --tests '*TripAndRecordingTest' --tests '*CanTransportTest' --tests '*RunTrailTest' --tests '*BatteryChargeTest' --tests '*IdleAndAfrTest' --tests '*KnockMapMigrationTest' --tests '*PlatformDetectTest' --tests '*MediaTest' --tests '*MiniPlayerTest' --tests '*InternetRadioUrlTest' --tests '*YaDeviceTest' --tests '*YaMusicTest.accountAndSubscription' :app:lintDebug --offline --console=plain --no-daemon --no-configuration-cache --continue
node --test tools/test-bucket-sql.mjs
javap -classpath app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes -c com.o2z.subidash.light.data.Db | Select-String -Pattern 'void compact\(' -Context 0,86
```

**BUILD SUCCESSFUL за 4 мин 26 с**. По XML прошли 143 из 143 JVM-тестов в 16 наборах, без пропусков. На настольной SQLite прошли 3 из 3 сценариев, включая откат при ошибке удаления. В байткоде `Db.compact` сохранены `synchronized`, `beginTransaction()`, два удаления, две команды `execSQL`, затем `setTransactionSuccessful()` и `endTransaction()`; путь исключения завершает транзакцию и повторно выбрасывает исключение.

Lint: 0 ошибок, 49 предупреждений (было 79), 0 подсказок. `UseKtx`: 31 → 5, `ApplySharedPref`: 9 → 5. Правила Lint не менялись.

## 4. Что осталось и откуда начать

Следующий предложенный этап 8.7 — разобрать 18 предупреждений `StaticFieldLeak` из `app/build/reports/lint-results-debug.xml`. Сначала определить, какие объекты действительно удерживают `Activity`, представления или службы дольше их жизненного цикла, затем исправить подтверждённые случаи и запустить целевые тесты с Lint.

## 5. Ограничения и выводы

Пять `UseKtx` намеренно оставлены в `ssm/TcuAdjustmentSnapshot.kt` (`deleteCorrupt`, `save`, `markRestoreAttempted`, `delete`) и `ssm/TcuPressure.kt` (`Archive.save`). Эти методы возвращают результат `commit()` для проверки успешности сохранения или удаления данных TCU. `edit(commit = true)` возвращает `Unit` и не передаёт этот результат.

Изменения 8.1–8.6 локальные, без коммита и push. Учесть новые `app/src/main/java/com/o2z/subidash/light/ui/LogImport.kt` и `app/src/test/java/com/o2z/subidash/light/SettingsPreferencesTest.kt`. Полный прогон и проверки на Android не запускались. Новые попытки по 7.3 требуют отдельного согласования.

---

# История · SubiDash Light 0.71 · этап 8.5 · Bitmap

## 1. Цель и критерии готовности

Устранить девять замечаний `UseKtx` для Bitmap с сохранением размеров, формата пикселей и фильтрации, проверить целевыми JVM-тестами и Lint. **Этап 8.5 завершён локально.**

## 2. Что изменено

Пути основных исходников относительно `app/src/main/java/com/o2z/subidash/light/`.

- `data/BrandLogos.kt`, `data/GaugeImages.kt`, `ui/BrandLogo.kt`: три вызова `Bitmap.scale` с `filter = true`. В `BrandLogos.isDark` чтение пикселя через `b[x, y]`. Размеры, последовательность уменьшения, обрезка и повышение резкости сохранены.
- `service/NavGuidance.kt`, `service/ScreenLink.kt`, `ui/ScreenRenderer.kt`, `app/src/debug/java/com/o2z/subidash/light/ScreenDump.kt`: пять вызовов `androidx.core.graphics.createBitmap` со стандартным форматом `ARGB_8888`. Повторное использование буферов и поворот экрана сохранены.

## 3. Проверки и фактические результаты

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest --tests '*SplashFrameTest' --tests '*CarKindTest.logo*' --tests '*BrandsTest.logos' --tests '*ScreenTest' --tests '*BigScreenTest' --tests '*GaugeStyleIdsTest' :app:lintDebug --offline --console=plain --no-daemon --no-configuration-cache --continue
```

**BUILD SUCCESSFUL за 4 мин 10 с**. По XML прошли 30 из 30 тестов в 6 наборах, без пропусков. Lint: 0 ошибок, 79 предупреждений (было 88), 0 подсказок. `UseKtx`: 40 → 31, в том числе Bitmap: 9 → 0.

## 4. Что осталось и откуда начать

Предложенный этап 8.6 — разобрать в `app/build/reports/lint-results-debug.xml` замечание `SQLiteDatabase.transaction` и оставшиеся 30 `SharedPreferences.edit`. Перед изменениями проверить условия фиксации и отката транзакции, синхронность и результаты `commit()`, условия записи и повторное использование редакторов.

## 5. Ограничения и выводы

На JVM проверялись логика логотипов и экранов, без визуального сравнения изображений на Android. Полный прогон и проверки на устройстве не запускались. Для новой попытки 7.3 нужно отдельное согласование. Изменения 8.1–8.5 в рабочей копии без коммита и push, включая новые `app/src/main/java/com/o2z/subidash/light/ui/LogImport.kt` и `app/src/test/java/com/o2z/subidash/light/SettingsPreferencesTest.kt`.

---

# История · SubiDash Light 0.71 · этап 8.4 · SharedPreferences.edit

## 1. Цель и критерии готовности

Перевести простые асинхронные записи на Android KTX, сохранив ключи, типы значений и группировку операций, проверить целевыми JVM-тестами и Lint. **Этап 8.4 завершён локально.**

## 2. Что изменено

Пути исходников относительно `app/src/main/java/com/o2z/subidash/light/`.

- `data/Repo.kt`: здесь расположен класс `Settings`. Для одиночных строк используется существующий `putStr` с `edit { putString(...) }`, для остальных значений — блоки `edit`. Пары `navOrder` / `navHidden` и `fastPollOffRoms` / `fastPollOffBuild` сохраняются за один `apply()` каждая. Для `textScale` в настройки и `Repo` передаётся одно и то же ограниченное значение.
- `data/CanConfig.kt`, `data/CustomGauges.kt`, `data/DeviceId.kt`, `data/GaugeImages.kt`, `data/Scales.kt`, `data/Shortcuts.kt`, `ssm/EngineId.kt`, `service/Alerts.kt`, `service/FuelSensorCal.kt`, `service/RulesHost.kt`: простые записи и удаление ключей через KTX. В `RulesHost.forgetCar` сохранены отдельные операции для двух хранилищ.
- `service/AudioFx.kt`, `service/FmRadio.kt`, `service/InternetRadio.kt`, `service/LocalMusic.kt`, `service/RadioLogos.kt`, `service/Zaycev.kt`, `service/audio/PlatformDetect.kt`, `service/yandex/YaAuth.kt`, `service/yandex/YaMusic.kt`, `ui/MediaScreen.kt`, `ui/MediaYandex.kt`, `ui/MediaZaycev.kt`: настройки звука, радио, очереди и интерфейса плеера. Сохранены проверки доступности хранилищ и совместная запись параметров воспроизведения.
- `app/src/test/java/com/o2z/subidash/light/SettingsPreferencesTest.kt` (новый): проверка ключей, типов, ограничения масштаба карты и группировки записей по вызовам `apply()`. Вместе с `service/MotionLifecycleTest.kt` использует `withHeadUnitSettings` для обхода определения устройства на JVM и восстановления исходного состояния.

## 3. Проверки и фактические результаты

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest --tests '*SettingsPreferencesTest' --tests '*MotionLifecycleTest' --tests '*SettingsMapTest' --tests '*KeepScreenOnTest' --tests '*TapSoundTest.theSettingIsOnByDefaultAndReachesThePlayer' --tests '*NavMenuTest' --tests '*FastPollTest' --tests '*CanTransportTest' --tests '*KnockMapMigrationTest' --tests '*IdleAndAfrTest' --tests '*MediaTest' --tests '*MiniPlayerTest' --tests '*YaMusicTest' --tests '*InternetRadioUrlTest' --tests '*DeviceIdTest' --tests '*EngineIdTest' :app:lintDebug --offline --console=plain --no-daemon --no-configuration-cache --continue
```

**BUILD SUCCESSFUL за 5 мин 28 с**. По XML прошли 150 из 150 тестов в 16 наборах, без пропусков. Lint: 0 ошибок, 88 предупреждений (было 281), 0 подсказок. `UseKtx`: 233 → 40, в том числе `SharedPreferences.edit`: 223 → 30. Правила проверок не менялись.

## 4. Что осталось и откуда начать

Для 8.4 дополнительных действий нет. В оставшихся 30 замечаниях `SharedPreferences.edit` есть синхронные `commit()`, записи по условию и редакторы, которые используются в нескольких местах или передаются в другие функции. В `data/Repo.kt` это миграция валюты, исправление `fuelK`, синхронное сохранение `relaysAllOff` и `updateOtherTurbo`. Если продолжать очистку `UseKtx`, в `app/build/reports/lint-results-debug.xml` отдельно остались 9 замечаний по Bitmap и одно по SQLite.

## 5. Ограничения и выводы

Изменения 8.1–8.4 в рабочей копии без коммита и push. Учесть новые `app/src/main/java/com/o2z/subidash/light/ui/LogImport.kt` и `app/src/test/java/com/o2z/subidash/light/SettingsPreferencesTest.kt`. Полный прогон и проверки на Android на этом этапе не запускались. Пункт 7.3 остаётся непроверенным; новая попытка требует отдельного согласования.

---

# История · SubiDash Light 0.71 · этап 8.3 · продолжение очистки кода

## 1. Цель и критерии готовности

Сократить количество замечаний Compose, Android KTX и Kotlin, сохранив порядок аргументов и поведение приложения в русском и английском интерфейсах, проверить затронутые участки тестами и Lint. **Этап 8.3 завершён локально.**

## 2. Что изменено

Ветка `subidash-light-upgrade`. Пути основных исходников относительно `app/src/main/java/com/o2z/subidash/light/`.

- `ui/CanWizard.kt`, `ui/CentreArc.kt`, `ui/ClusterNav.kt`, `ui/GaugePanels.kt`, `ui/HomeScreen.kt`, `ui/HomeWidgets.kt`, `ui/Overlays.kt`, `ui/RelaysUi.kt`: 29 параметров `m: Modifier` переименованы в `modifier`. Порядок аргументов сохранён.
- `ui/ClusterNav.kt`, `ui/LogSettingsScreens.kt`, `ui/MiniMap.kt`, `ui/SensorBoxUi.kt`, `data/Updater.kt`, `service/InternetRadio.kt`, `service/Zaycev.kt`, `service/yandex/YaMusic.kt`: `String.toUri()` для ссылок, настроек Android, потоков и обложек. Адреса и флаги интентов сохранены.
- `ui/components/SubieNavigation.kt`: `SubieTab.Tests` использует `Icons.AutoMirrored.Rounded.Assignment` с поддержкой письма справа налево.
- `app/src/test/java/com/o2z/subidash/light/CanToolsTest.kt`: `formatDetectedAndConverted` и `recorderWritesReadableCsv` используют `createTempDirectory` с сохранением очистки в `finally`.

## 3. Проверки и фактические результаты

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest --tests '*CanToolsTest' --tests '*HomeWidgetsTest' --tests '*PaletteTest' --tests '*GaugePanel*Test' --tests '*Updater*Test' --tests '*Radio*Test' --tests '*Zaycev*Test' --tests '*YaMusic*Test' --tests '*ClusterNav*Test' --tests '*Relay*Test' :app:lintDebug '-Pkotlin.incremental=false' --offline --console=plain --no-daemon --no-configuration-cache --continue
git -c core.safecrlf=false diff --check -- app/src
```

**BUILD SUCCESSFUL за 6 мин 18 с**. В XML прошли 99 из 99 тестов, 0 пропусков. Фактические наборы: `CanToolsTest`, `HomeWidgetsTest`, `PaletteTest`, `RelayTest`, `InternetRadioUrlTest`, `RelaySafetyTest`, `UpdaterResumeTest`, `UpdaterTest`, `YaMusicTest`. Отдельных наборов по фильтрам `GaugePanel`, `Zaycev` и `ClusterNav` не было. `git diff --check` прошёл.

Lint: 0 ошибок, 281 предупреждение (было 323), 0 подсказок. `ModifierParameter`: 37 → 8, `UseKtx`: 246 → 233. Предупреждения Kotlin: 30 → 29 в основных исходниках, 3 → 1 в тестах. `TcuResetTest.selectorMustBeFresh` намеренно проверяет совместимость устаревшей перегрузки. Настройки проверок не менялись.

## 4. Что осталось и откуда начать

Если продолжать очистку, следующий участок — `UseKtx` для `SharedPreferences.edit`. Сначала изучить вынесенные в `app/build/reports/lint-results-debug.xml` вызовы в `data/Settings.kt`. Начать с простых цепочек `edit().put…().apply()`, оставить в покое синхронные `commit()`, условные записи и совместное использование редактора. Проверить затронутые настройки целевыми JVM-тестами и `:app:lintDebug`. Смена порядка аргументов общих функций Compose затронет позиционные вызовы, её не начинали.

## 5. Ограничения и выводы

Изменения 8.1–8.3 в рабочей копии без коммита и push, включая новый неотслеживаемый `app/src/main/java/com/o2z/subidash/light/ui/LogImport.kt`. Сохранить остальные файлы владельца. Пользователь выбрал продолжение очистки на компьютере. Полный прогон после 8.1 не повторялся. Для новых попыток на Android нужно отдельное согласование. Пункт 7.3 остаётся непроверенным.

---

# История · SubiDash Light 0.71 · этап 8.2 · открытие и сравнение CSV

## 1. Цель и критерии готовности

Останавливать копирование внешнего CSV при выходе или отмене, удалять только временную копию этой операции и разрешать повторный выбор того же источника после ошибки сравнения. **Этап 8.2 выполнен в коде и проверен на JVM.**

## 2. Что изменено

Ветка `subidash-light-upgrade`. Изменения обоих этапов 8.1 и 8.2 остались в рабочей копии. Пути исходников относительно `app/src/main/java/com/o2z/subidash/light/ui/`.

- Новый `LogImport.kt` — `csvDisplayName` и общий `readImportedCsv` для просмотрщика и сравнения. Отдельный каталог для каждого запроса, проверка отмены между блоками по 64 КиБ и перед передачей файла. Потоки закрываются до чтения копии, каталог удаляется в `finally`.
- `LogSettingsScreens.kt` — `ImportedLogViewer` с кнопкой «Отмена» и обработкой «Назад». Открытый файл с исходным именем остаётся доступен для чтения страниц и экспорта до закрытия экрана. Копирование привязано к экрану импорта; отмена не вызывает уведомления об ошибке.
- `LogTables.kt` — `ComparisonRequest.Local` и `ComparisonRequest.Document` создаются на каждое нажатие и результат выбора URI. `LogComparison.complete` игнорирует опоздавшие результаты и освобождает запрос после успеха либо ошибки.
- `app/src/test/java/com/o2z/subidash/light/LogExportTest.kt` и `LogSamplesTest.kt` — два новых теста: одновременные одноимённые копии и повторный выбор после сбоя с запоздалым ответом.

## 3. Проверки и фактические результаты

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest --tests '*LogExportTest.*mport*' --tests '*LogSamplesTest.compar*' :app:lintDebug --offline --console=plain --no-daemon --no-configuration-cache --continue
```

**BUILD SUCCESSFUL за 6 мин 32 с.** По XML прошли 5 из 5 целевых тестов без пропусков. Включены оба новых сценария, отмена после первого блока, чтение последней строки без перевода строки и сопоставление каналов по времени. Lint: 0 ошибок, 323 предупреждения, 0 подсказок, как на 8.1. `git diff --check` прошёл для четырёх изменённых отслеживаемых файлов. Полный набор после 8.2 не запускался.

## 4. Что осталось и откуда начать

По 8.2 открытых замечаний в локальных проверках нет. При следующем согласованном проходе на Android проверить отмену через кнопку и «Назад», повторный выбор того же URI после ошибки провайдера и доступность файла до завершения экспорта. Пункт 7.3 по-прежнему не проверен. Отдельного разрешения на новый проход не было.

## 5. Ограничения и выводы

Уже начатый блокирующий вызов провайдера может задержать очистку до возврата из него. На JVM проверялись потоки, файлы и переходы состояния сравнения. Системный выбор документа, нажатия кнопок и внешний провайдер на Android не проверялись. Коммита, push и публикации не было. При последующей отправке учесть новый файл `app/src/main/java/com/o2z/subidash/light/ui/LogImport.kt`.

---

# История · SubiDash Light 0.71 · этап 8.1 · очистка кода

## 1. Цель и критерии готовности

Убрать избыточные проверки, импорты и простые предупреждения Kotlin и Compose с сохранением поведения приложения; штатные тесты должны пройти, Lint — завершиться без ошибок. **Этап 8.1 завершён локально.**

## 2. Что изменено

Ветка `subidash-light-upgrade`, изменения в 79 файлах под `app/src/main/java/com/o2z/subidash/light/`. В 45 из них менялись только импорты. Версия, зависимости и тесты сохранены.

- `data/TurboState.kt`: `TurboWatch.sample` проверяет отсутствие MAP и оборотов и диапазон показаний в одном условии. Пороги и накопление времени прежние.
- `service/UsbDeviceRegistry.kt`: удалены девять лишних импортов. В остальных исходниках также удалены неиспользуемые импорты, включая 56 импортов `collectAsState`.
- `data/I18n.kt`: общая `RussianLocale` через `Locale.forLanguageTag(I18n.RU)` заменила 15 вызовов устаревшего конструктора в `data/Displays.kt`, `data/SensorBox.kt`, `service/Analyzer.kt`, `service/RelayEngine.kt`, `ui/FuelScreen.kt`, `ui/SensorBoxUi.kt`.
- `ui/`: в 21 файле 49 числовых состояний Compose переведены на `mutableIntStateOf`, `mutableLongStateOf` и `mutableFloatStateOf`. В `SportDisplay.kt` функция `tachDrawing` стала расширением `Modifier`. В `ExtraCards.kt` функция `ExtraCard` переименована в `renderExtraCard`, обновлены вызовы в `DriveScreen.kt`, `MyScreen.kt` и `HomeScreen.kt`. В карточках, на спортивном экране и в `SensorBoxUi.kt` уточнены имена параметров `modifier`.

## 3. Проверки и фактические результаты

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug '-Pkotlin.incremental=false' --offline --console=plain --no-daemon --no-configuration-cache --continue
git -c core.safecrlf=false diff --check -- app/src/main
```

- Первый вызов без кавычек вокруг `-P` остановился до выполнения задач: `Task '.incremental=false' not found`. С кавычками — **BUILD SUCCESSFUL за 6 мин 8 с**. Полная компиляция Kotlin нужна была для сравнения предупреждений со сборкой до очистки.
- В `app/build/test-results/testDebugUnitTest/` прошёл 2041 из 2041 теста в 224 наборах, без ошибок и пропусков. В `app/build/reports/lint-results-debug.xml` 0 ошибок, 323 предупреждения (было 342), 0 подсказок (было 49). `git diff --check` прошёл.
- Предупреждения Kotlin в основных исходниках: 46 → 30, остались устаревшие API. Ещё три предупреждения в тестах. В Lint остались в том числе 246 `UseKtx`, 37 `ModifierParameter` и 18 `StaticFieldLeak`. Правила проверок не менялись.

## 4. Что осталось и откуда начать

По очистке обязательных действий нет. Отдельно можно рассмотреть отмену копирования при открытии CSV в `ui/LogSettingsScreens.kt` (`openCsv`, `copyTo`) и повторный выбор того же файла после ошибки в `ui/LogTables.kt` (`CompareLogs`, `LaunchedEffect(local, imported)`). Поведение этих операций на этапе 8.1 не менялось.

## 5. Ограничения и выводы

Проверки выполнены на компьютере. Пункт 7.3 остаётся непроверенным, новые попытки на Android требуют отдельного согласования. Дополнительные сценарии аудита и SQL не запускались. Коммита, push и публикации не было.

---

# История · SubiDash Light 0.71 · проверка кода и отправка на GitHub

## 1. Цель и критерии готовности

Проверить текущий код и отправить исходники и тесты в `one-2-z/subidash-light`: локальный и удалённый коммиты ветки `subidash-light-upgrade` должны совпадать.

## 2. Что изменено

В GitHub отправлен коммит `78aa9bd805dd15dbc215c48fd26bd798e39b0011` поверх `439b9d7`. В нём 45 файлов: `app/src/main/`, `app/src/test/`, `tools/audit-6-1/OptimizationAuditTest.kt`, `tools/audit-6-1/audit.init.gradle`, `tools/audit-6-1/check_sqlite.py`, `tools/test-bucket-sql.mjs`. Основные изменения до проверки описаны ниже в истории 6.2. При проверке кода исходники и версии зависимостей не менялись.

## 3. Проверки и фактические результаты

- `.\gradlew.bat -I tools/audit-6-1/audit.init.gradle :app:buildEnvironment :app:testDebugUnitTest :app:auditOptimizations :app:lintDebug --rerun-tasks --offline --continue --console=plain --no-daemon --no-configuration-cache --warning-mode all` — BUILD SUCCESSFUL за 5 мин 43 с. Прошли 2041 штатный тест и 11 сценариев аудита. Lint: 0 ошибок, 342 предупреждения и 49 подсказок. 46 предупреждений компилятора в основных исходниках.
- После компиляции `python tools/audit-6-1/check_sqlite.py` — `integrity_check: ok`, `node --test tools/test-bucket-sql.mjs` — 3 из 3. Во время перекомпиляции `javap` не видел `BucketSql`, поэтому запускать эти проверки следует после Gradle.
- `git diff --cached --check` прошёл. `git push origin refs/heads/subidash-light-upgrade:refs/heads/subidash-light-upgrade` выполнен. `git ls-remote --exit-code --heads origin refs/heads/subidash-light-upgrade` подтвердил полный хеш выше. Изменённых отслеживаемых файлов нет.

## 4. Что осталось и откуда начать

Задача отправки завершена. Если владелец согласует очистку, начать с `app/src/main/java/com/o2z/subidash/light/data/TurboState.kt:85` (дублирующая проверка `mapKpa == null`) и `service/UsbDeviceRegistry.kt` (неиспользуемые импорты). Проверить `:app:testDebugUnitTest :app:lintDebug` и предупреждения компилятора. Отдельно рассмотреть отмену копирования в `ui/LogSettingsScreens.kt:163–175` и повторный выбор того же файла после ошибки в `ui/LogTables.kt:188–220`.

## 5. Ограничения и выводы

Проверка 7.3 остаётся незавершённой, новых попыток на Android без разрешения не проводить. Не отправлялись `AGENTS.md`, `HANDOFF.md`, исторический `docs/audit-6-1.md`, `docs/carpulse-migration-plan.md`, `docs/ecu-firmware.md`, два снимка экрана, `testui-theme.patch` и `upgrade1.bundle`. Ветка по умолчанию, теги и релизы не менялись.

---

# История · SubiDash Light 0.71 · этап 7 · короткая проверка на Android

## 1. Цель и критерии готовности

За один проход до пяти минут проверить холодный запуск, возврат к живому графику после 10 секунд в фоне, экспорт трёх видимых строк CSV и штатный перезапуск службы. **Три пункта прошли, 7.3 остался непроверенным после отдельно разрешённого повтора через «Загрузки».**

## 2. Что изменено

- Обновлена эта памятка `HANDOFF.md`. Код приложения и тесты не менялись. Рабочая копия `D:\Progects\subidash`, ветка `subidash-light-upgrade`, HEAD `439b9d7`, с локальными правками по 6.2 включительно.
- На эмуляторе стояла более ранняя debug-сборка с тем же номером версии. С отдельного разрешения владельца собран `app/build/outputs/apk/debug/app-debug.apk` и обновлён только `com.o2z.subidash.light.debug` на эмуляторе Android 11 (API 30, x86_64, 1920×720). Данные сохранены. SHA-256 локального и установленного APK совпали: `b74095afdb4807dd6ba8e755d2282c3abd1ea77d4ad8b78baf81335a232174f5`.
- В `Download/sd7b740.csv` на эмуляторе оставлен синтетический CSV из пяти строк. Временные сценарии и кадры этого прохода находятся вне репозитория в `%LOCALAPPDATA%\Temp\opencode\subi7-439b9\`.

## 3. Проверки и фактические результаты

`.\gradlew.bat :app:assembleDebug --offline --console=plain --no-daemon --no-configuration-cache` — BUILD SUCCESSFUL за 51 с. `adb -t 1 install -r app\build\outputs\apk\debug\app-debug.apk` — Success. Подготовка до начала замера. От холодного запуска до последнего считывания показаний прошло 193 с.

| Пункт | Итог | Наблюдение |
| --- | --- | --- |
| 7.1 | Прошёл | `am start -W` с `--ez demo true --es openscreen Home`: COLD, TotalTime 2819 мс. На первом кадре с читаемой панелью 713 об/мин и 88 °C, кадр получен к 5,56 с от команды запуска. Это верхняя граница по снимкам с учётом заставки и передачи по ADB. |
| 7.2 | Прошёл | На «Динамике» AFR 15,0 → 14,9. Лаунчер на переднем плане 10 с, служба и процесс сохранились. Возврат HOT, 93 мс. После перехода на кадре через ~1,8 с легенда AFR 15,0 соответствует демо, линия продолжилась до правой границы, включая историю за время в фоне. |
| 7.3 | Не проверен | В первом проходе поиск ответил `No matches in Recent`. При отдельном повторе через «Загрузки» файл был виден, но в просмотрщике не открылся. Сверить строки не удалось. |
| 7.4 | Прошёл | Штатный «Exit» с подтверждением: `EcuService` исчезла из `dumpsys activity services`, окно закрылось. При запуске WARM за 430 мс в том же процессе создан новый экземпляр службы. Обороты 709 → 728, напряжение 14,0 → 14,2 В. Зависания и сбоя не наблюдалось. |

### Отдельный повтор 7.3 через «Загрузки»

На том же эмуляторе после `Open CSV…` в боковом меню Android выбрана папка `Downloads` без поиска. В ней виден `sd7b740.csv` (`CSV document`, 78 байт). После нажатий на файл в сетке и в списке на переднем плане оставался системный выбор файла (`com.android.documentsui.picker.PickActivity`). На отметке 109,62 с из 120 с ожидаемого файла `Download/SubiDash Light/sd7b740_0-01_0-03.csv` не было. Проверка остановлена. Причина, по которой файл не открылся, не установлена.

Таблица не открылась, масштаб не менялся, сохранение отрезка не запускалось. **Сверено 0 из 3 строк.** Заголовок `Time (s),RPM,Boost (kPa)` и строки `1,1211,103`, `2,2432,127`, `3,3673,159` подтверждены только в исходном CSV. Результат экспорта неизвестен.

## 4. Что осталось и откуда начать

Разрешённый повтор 7.3 завершён. Для завершения проверки нужно открыть синтетический файл в просмотрщике, один раз увеличить масштаб в таблице, сохранить отрезок и построчно сверить его с экраном. Новых попыток без отдельного согласования не проводить.

## 5. Ограничения и выводы

Один эмулятор, английский интерфейс, деморежим. Пункт 7.3 остановлен на системном выборе файла. Пункты 7.1, 7.2 и 7.4 не повторялись. Телефон, автомобиль и личные журналы не использовались. Без релизной сборки, отправки отчётов, коммита, push и публикации. Длительная стабильность не оценивалась. Работы по прошивкам 24–28 отложены.

---

# История · этап 6.2 · исправления после аудита

## 1. Цель и критерии готовности

**Этап 6.2 завершён в коде и проверен на компьютере.** Исправлены три P1 и четыре P2 из [аудита 6.1](docs/audit-6-1.md), добавлена отмена импорта между блоками. Все штатные тесты и 11 исходных сценариев аудита прошли, суммы в SQLite сохранились, Lint не нашёл ошибок. Этап 7 не начат.

## 2. Что изменено

Пути Kotlin относительно `app/src/main/java/com/o2z/subidash/light/`. Рабочая копия `D:\Progects\subidash`, ветка `subidash-light-upgrade`, HEAD `439b9d7`, версия 0.71 (71).

- P1 №1. `service/EventJournal.kt`, `ui/LogCsv.kt`, `ui/LogExport.kt`, `ui/LogViewer.kt`: у журнала отдельное поколение для замены и удаления. Индекс хранит поколение и длину исходного префикса. При чтении страницы и сохранении отрезка устаревший индекс отклоняется с `CSV_CHANGED`. Заголовок и строки читаются через один дескриптор. Очистка откладывается на время чтения, дописывание разрешено.
- P1 №2. `ui/Components.kt`: `rememberChart` отмечает первое чтение при возобновлении. `ChartLines.take` синхронизирует время, обновляет легенду и запрашивает перерисовку после перерыва, включая смену одного постоянного значения другим. Если в фоне показаний не было, правый край догоняет последнюю точку перед остановкой. При непрерывном потоке одинаковых значений пропуск кадров сохранён.
- P1 №3. `service/EcuService.kt`, `service/Motion.kt`: контекст приложения и отдельный объект владельца без ссылки на службу, проверка отмены под блокировкой перед запуском, проверка владельца у кадров и сбросов. Освобождение при остановке, после завершения дочерних задач до закрытия билета службы и при подготовке к восстановлению.
- P2. `service/CsvLogger.kt`, `ui/LogCsv.kt`: при открытии, в том числе для сравнения, граница определяется под блокировкой регистратора. Если запись занята, просмотрщик использует предыдущую полностью сброшенную на диск часть. Полный экспорт ждёт сброса. Внешние CSV могут заканчиваться без перевода строки.
- P2. `service/Motion.kt`, `service/EcuService.kt`: окно скорости 800 мс по `elapsedRealtime`, не более одной точки в миллисекунду и 801 точки всего. При скачке назад старые точки сбрасываются. `MutableStateFlow.update` объединяет кадр с последним состоянием, включая ручной сброс. Калибровка согласована с расчётом и обновлением `GravityTracker`.
- P2. `service/CsvPlan.kt`, `service/EcuService.kt`, `service/TelemetryWatch.kt`: `CsvSchemaCache.published` сохраняет текущие экземпляры строк, если `StateFlow` оставил старый равный список. При поиске происхождения приоритет у конкретного экземпляра, совпадение по всем полям допустимо только для единственной строки данного контроллера.
- `ui/LogTables.kt`: `readImportedCsv` проверяет отмену между блоками по 64 КиБ и перед индексацией, закрывает потоки и удаляет временный файл. `ui/LogViewer.kt`: `Modifier.recordedPlot` оформлен как расширение.
- Штатные проверки в `app/src/test/java/com/o2z/subidash/light/`: `LogExportTest.kt`, `LogPlotTest.kt`, `service/EventJournalTest.kt`, `service/CsvRecordersTest.kt`, `service/CsvSchemaCacheTest.kt`, `service/MotionGradeTest.kt`, новый `service/MotionLifecycleTest.kt`. Проверочные сценарии `tools/audit-6-1/` не менялись.

## 3. Проверки и фактические результаты

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat -I tools/audit-6-1/audit.init.gradle :app:testDebugUnitTest :app:auditOptimizations :app:lintDebug --continue --offline --console=plain --no-daemon --no-configuration-cache
python tools/audit-6-1/check_sqlite.py
node --test tools/test-bucket-sql.mjs
git diff --check
```

- Отдельно прошли все три ранее падавших сценария P1 и затем все четыре P2.
- Итоговый Gradle: **BUILD SUCCESSFUL за 4 мин 44 с**. По XML в `app/build/test-results/` при лимите кучи 256 МиБ прошли **2041 из 2041** штатных тестов в 224 наборах и **11 из 11** в `auditOptimizations`, без ошибок, отказов и пропусков. Все десять новых штатных проверок прошли. В тесте отмены после первого блока прочитано 65 536 из 4 194 304 байт, поток закрыт, временного файла нет.
- `app/build/reports/lint-results-debug.xml`: 0 ошибок, 342 предупреждения (было 343), 49 подсказок. `ModifierFactoryExtensionFunction` остался только в `ui/SportDisplay.kt`. Сохранились предупреждения о `TRIM_MEMORY_RUNNING_LOW`, нативном доступе Java и совместимости с Gradle 10.
- SQLite 3.42.0: проверены конкурирующая запись, откат и фиксация; 21 строка, 152,125 л и 1817,5 км, `integrity_check: ok`. Node: 3 из 3 тестов SQL.
- `git diff --check` прошёл с предупреждениями LF/CRLF. В 19 неотслеживаемых файлах проекта и проверок не найдено концевых пробелов или маркеров конфликтов. Индекс Git пуст.

## 4. Что осталось и откуда начать

Незакрытых замечаний 6.1 в локальных проверках нет. Следующий этап — только после отдельного согласования владельца.

### Этап 7

**Четыре короткие проверки на Android, до 5 минут суммарно.** Один проход на одном подготовленном устройстве с актуальной сборкой, деморежимом и небольшим синтетическим CSV.

| Пункт | Действие и ожидаемый результат | Лимит |
| --- | --- | ---: |
| 7.1 | Один холодный запуск. Засечь время до появления рабочей приборной панели. | 30 с |
| 7.2 | Свернуть приложение на 10 с при меняющихся показаниях. После возврата график и легенда показывают актуальное значение. | 1 мин |
| 7.3 | Открыть небольшой CSV, сохранить отрезок из трёх строк и сверить все три с показанными на экране. | 2 мин |
| 7.4 | Один раз штатно остановить службу и запустить заново. Показания возобновляются без зависания или сбоя. | 1 мин |

Оставшиеся 30 с — на запись результата по каждому пункту: «прошёл», «ошибка» или «не проверен» с причиной. По исчерпании лимита остановиться без повторов. Длительные, нагрузочные и дополнительные проверки из истории ниже в этот план не входят.

## 5. Ограничения и выводы

Проверки этапа 6.2 синтетические, JVM и настольная SQLite. Поколение журнала отслеживает операции приложения в одном процессе. При отмене импорта уже начатое блокирующее чтение провайдера может задержать возврат. Короткий этап 7 не оценивает утечки памяти и стабильность при длительной работе. Без личных журналов, поездок, отправки отчётов, APK, установки, коммита, push и публикации. Работы по прошивкам 24–28 отложены.

---

# История · этап 6.1 · контрольный аудит

## 1. Цель и критерии готовности

**Аудит шести оптимизаций на компьютере завершён, исправления не начаты.** Для приёмки исправлений нужны совпадение показанных и сохранённых строк, актуальный график после возврата, освобождение владельца службы, сохранение метаданных, ограниченная память, корректная отмена и успешные проверки из [отчёта 6.1](docs/audit-6-1.md).

## 2. Что изменено

- `docs/audit-6-1.md` — приоритеты, воспроизведение, последствия, связь с HEAD, разбор Lint и отдельный список проверок на устройстве.
- `tools/audit-6-1/OptimizationAuditTest.kt` — 11 независимых от устройства сценариев. `tools/audit-6-1/audit.init.gradle` подключает `:app:auditOptimizations` через `-I`, отчёты отделены от штатных. `tools/audit-6-1/check_sqlite.py` проверяет скомпилированный `BucketSql` в файловой БД с двумя соединениями.
- Обновлена эта памятка в `D:\Progects\subidash`. Код приложения и штатные тесты не менялись. Ветка `subidash-light-upgrade`, HEAD `439b9d7`. Сохранены 28 изменённых и 21 исходный неотслеживаемый файл, добавлены четыре файла аудита.

## 3. Проверки и фактические результаты

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat -I tools/audit-6-1/audit.init.gradle :app:testDebugUnitTest :app:auditOptimizations --continue --offline --console=plain --no-daemon --no-configuration-cache
python tools/audit-6-1/check_sqlite.py
```

- При 256 МиБ прошёл 2031 штатный тест в 223 наборах. В новом наборе 4 из 11 прошли, 7 `AssertionError`, без ошибок выполнения и пропусков. Итог Gradle — `BUILD FAILED` из-за `:app:auditOptimizations`. XML в `app/build/test-results/testDebugUnitTest/` и `app/build/test-results/auditOptimizations/`.
- P1: в отрезке после очистки 1001 вместо 1000 об/мин; после возврата `samples 1 -> 1; edge 64400 -> 64400; paint 1 -> 1`; при позднем старте `Motion.owner still references the destroyed service`.
- P2: 34 вместо 3456 об/мин при чтении посреди записи; в `speeds` 6009 вместо 9 значений после отката часов; сброс `maxAccel` перезаписан старым значением; происхождение определения соседней ROM сменилось на `UNKNOWN`. Отдельно в модели `input.copyTo` из `LogTables.kt` после отмены в первом блоке прочитаны все 4 МиБ.
- SQLite 3.42.0: проверены откат, фиксация и конкурирующая запись. Итог 21 строка, 152,125 л, 1817,5 км, `integrity_check: ok`. В сохранённом XML Lint этапа 6 — 0 ошибок, 343 предупреждения и 49 подсказок. Один новый `ModifierFactoryExtensionFunction` в `ui/LogViewer.kt:669`. `git diff --check` прошёл с предупреждениями LF/CRLF.

## 4. Что осталось и откуда начать

1. После согласования исправлений начать с P1 №1: согласовать `ui/LogCsv.kt` (`indexLog`, `readRows`, `writeWindow`) с заменой файла в `service/EventJournal.kt`, сохранив возможность дописывания. Проверка: `:app:auditOptimizations --tests '*OptimizationAuditTest.selectedJournalRowsSurviveTrimOrExportIsRejected'` с `-I` из команды выше.
2. Затем исправить возобновление графиков и завершение `Motion`, разобрать P2 и отмену импорта. После правок проверить оба набора, SQL и свежий `:app:lintDebug`. Не ослаблять проверки ради успешного прогона.
3. Этап 7 — только после отдельного согласования. [Актуальный короткий план](#этап-7).

## 5. Ограничения и выводы

Проверены JVM, исходники и настольная SQLite. Реальные Android-ресурсы и время кадров не измерялись. Сценарии с подставными контекстом, каталогом, писателем и паузами между потоками описаны в отчёте. Без личных журналов, поездок, отправки отчётов, APK, установки, коммита, push и публикации. Версия 0.71 (71); этапы прошивок 24–28 отложены.

---

# История · этап 6 · фоновые задачи и SQLite

## 1. Цель и критерии готовности

**Этап 6 завершён в коде.** Проверить на синтетической стоянке и подъёме, что память для высот ограничена и сессии разделены, сократить фоновый поиск USB-экрана и подтвердить сохранность топлива и пробега при обслуживании базы.

Актуальная копия — `D:\Progects\subidash`, ветка `subidash-light-upgrade`, HEAD `439b9d7`. В `D:\Subidash - codex\subidash-light` остаются исходники master и вторая копия этой памятки. Версия 0.71 (71). Все шесть этапов локальные, без индексации и коммита.

## 2. Что изменено

Пути Kotlin относительно `app/src/main/java/com/o2z/subidash/light/`.

- `service/Motion.kt` — `GpsGrade` хранит дистанции и высоты в двух массивах по 301 значению. Одинаковые координаты оставляют одну опорную точку, дрейф высоты при нулевом продвижении не меняет показание. Новые опоры разнесены минимум на 0,5 м. Малые перемещения накапливаются, для конца отрезка берётся текущая высота. Сохранены окно 150 м, порог строго более 60 м, отсечение от 40 % по модулю. `Motion.resetSession` очищает историю GPS, скорости и текущие перегрузки при смене `Repo.rrSession` перед следующим расчётом и при остановке, в том числе без акселерометра. Калибровка и ручные максимумы сохранены. В `service/EcuService.kt` отделены начало и завершение `demoLoop`.
- `service/ScreenLink.kt` — `ScreenDiscovery` объединяет уведомления в канале ёмкостью один. `service/WakeWatch.kt` сообщает о подключении и отключении до ограничения числа записей в лог. Поиск возобновляется также при пробуждении в `service/EcuService.kt` и после освобождения платы прошивальщиком. `service/SensorBoxLink.kt` — `screenDrivers` создаёт драйверы только для VID 0x303A, сохраняет фильтр внутренних чипов. Проверка разрешений и исключительный захват порта прежние. На пустой шине без событий расчётно 360 периодических проверок в час вместо 1 800. С платой или после ошибки перечисления остаются 2 с. Опрос адаптера ЭБУ не менялся.
- `data/Db.kt` — `BucketSql`, `Db.compact` и `Db.addBucket`. Транзакция удаляет просроченные строки и укрупняет только детали полных десятиминутных интервалов между границами 35 и 2 суток. Начало интервала хранит накопленную сумму. Метка последней обработки не требуется, поэтому запоздалые данные тоже учтены. `TripTracker.flushBucket` передаёт прирост, поэтому запись на совпадающей метке складывается с сохранёнными значениями. Схема v5, общий монитор БД, резервные копии и расписание сохранены.
- Новые проверки — `app/src/test/java/com/o2z/subidash/light/service/MotionGradeTest.kt` (5), `app/src/test/java/com/o2z/subidash/light/service/ScreenDiscoveryTest.kt` (3), `tools/test-bucket-sql.mjs` (3). Последний тест получает SQL из скомпилированного `BucketSql` через javap и выполняет его в SQLite в памяти. Нужен Node с node:sqlite и JDK.

## 3. Проверки и фактические результаты

До исправления на JVM через `Motion.process` за 1, 6 и 12 часов при 2 фиксациях/с без перемещения накопилось 7 199, 43 199 и 86 399 точек. Подъём 300 м дал 5 %, после смены сессии первая точка ошибочно дала 4,285714 %. После исправления 86 400 неподвижных фиксаций оставляют одну опору, подъём даёт 5 %, в новой сессии уклон пуст до накопления дистанции. Проверены 100 000 шагов по 1 см на спуске −3 %, переход через 150 м и сброс.

```powershell
$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --continue --offline --console=plain --no-daemon --no-configuration-cache
node --test tools/test-bucket-sql.mjs
git diff --check
```

- BUILD SUCCESSFUL за 3 мин 12 с. В XML из `app/build/test-results/testDebugUnitTest/` прошёл 2 031 тест в 223 наборах, без ошибок, отказов и пропусков. В `app/build/reports/lint-results-debug.xml` 0 ошибок, 343 предупреждения и 49 подсказок. В предыдущем отчёте до серии оптимизаций было 342 предупреждения. В шести затронутых на этом этапе исходниках остались прежние три UseKtx. Gradle сообщает об устаревших возможностях, Java о нативном доступе. `git diff --check` прошёл с предупреждениями LF/CRLF. У 13 новых файлов в app/src и tools проверены пробелы и маркеры конфликтов.
- Прошли 3 из 3 тестов SQL. В первом варианте теста отката было `Missing expected exception`. Node привязывал Number как REAL, деление временных границ не было целочисленным. После привязки BigInt, как Long на Android, проверено исключение триггера удаления и восстановление всех исходных строк при откате. Проверены также запоздалые вставки, перевод часов назад и вперёд и повторный запуск.
- Дополнительно в SQLite 3.54.1 на Node 26.15.1 проверены 302 400 строк за 35 суток. Осталось 22 032, сохранены 1 476,5576171875 л и 17 718,49609375 км. 100 циклов со случайным сдвигом границ и 10 000 поздних вставок сверены построчно с независимой моделью, 100 повторных обслуживаний без изменений. `PRAGMA integrity_check` — ok.
- Отдельный замер на временной файловой базе Windows, synchronous=FULL, 35 дней, таблицы buckets и volts, медиана 21 прогона после трёх прогревов. Сравнивались прежний SQL и скомпилированные команды. Без новых деталей время транзакции снизилось с 7,425 до 0,369 мс, изменённых строк с 9 504 до 0. При 360 десятисекундных записях за час — с 7,432 до 2,747 мс и с 9 858 до 360 строк. Ожидание в модели сериализации второго потока от начала транзакции до её завершения — с 7,396 до 0,327 мс и с 7,394 до 2,716 мс. Это модель на настольном SQLite, фактическая задержка записи на Android неизвестна.

## 4. Что осталось и откуда начать

Локальные проверки этапов 1–6 завершены. Итоги последующего аудита 6.1 см. в начале файла. Этап 7 не начат.

### Этап 6.1 · Контрольный аудит всех шести оптимизаций на компьютере

1. В `D:\Progects\subidash` сверить `git status --short --branch -uall` и `git log -1 --format=%h`. Сопоставить изменения всех шести этапов с результатами проверок ниже, включая новые файлы вне индекса.
2. Проверить совместную работу опроса, записи, экспорта и просмотра CSV, графиков Compose, фоновых задач и SQLite. Искать регрессии, утечки памяти и ошибки многопоточности, особенно при отмене операций, смене сессии и остановке службы. Разобрать оставшиеся предупреждения Lint, в первую очередь в изменённых файлах.
3. Для найденных проблем зафиксировать файл, сценарий воспроизведения, последствия и приоритет. Проверять новые сценарии на синтетических данных. Не повторять готовые проверки без изменений. В итогах отдельно перечислить вопросы, требующие проверки на устройстве.

Для этапа 6.1 телефон, магнитола и автомобиль не нужны.

Актуальный [план этапа 7](#этап-7) приведён в начале файла.

## 5. Ограничения и выводы

- Предел памяти действует и при дрожании координат. Шум GPS с ненулевым перемещением по-прежнему может влиять на оценку пути. Если USB-событие пропущено при отсутствии плат, следующее перечисление возможно через 10 с. Обслуживание БД по-прежнему читает диапазон старых строк, повторной перезаписи чистых интервалов нет.
- Сохранить 28 изменённых отслеживаемых файлов и 21 неотслеживаемый файл, в том числе прежние восемь. Для записи в актуальную папку и Gradle нужны расширенные права. Личные журналы, телефон и автомобиль не использовались. Без отправки отчётов, сборки APK, установки, коммита, push и публикации. Работы по прошивкам 24–28 отложены.

<details>
<summary>Этапы 1–5, аудит и история проекта</summary>

# SubiDash Light 0.71 · этап 5 · графики и подписки Compose

## 1. Цель и критерии готовности

**Этап 5 выполнен в коде и проверен на JVM.** Убрать повторные обходы CSV при движении курсора и дублирующие подписки дополнительных плиток, проверив сохранение пиков, разрывов, точного отсчёта, порядка истории и показаний всех 19 плиток.

Рабочая копия — `D:\Progects\subidash`, ветка `subidash-light-upgrade`, HEAD `439b9d7`. Версия 0.71 (71). Этапы 1–5 локальные, индекс пуст. В `D:\Subidash - codex\subidash-light` находятся старые исходники master и вторая копия этой памятки.

## 2. Что изменено

Пути относительно `app/src/main/java/com/o2z/subidash/light/`.

- `ui/LogViewer.kt` — `recordedPlot` и `PlotCanvas` сохраняют кривые, сетку и шкалу в графическом слое Compose. Положение курсора и маркеры по исходной строке рисуются поверх. При смене данных, диапазона, масштаба значений, цветов или размеров слой обновляется. В `OverlayLane` сохранён расчёт шкал по выбранным каналам и границам. У обзорной полосы отдельный слой, прямоугольник окна перемещается независимо. `ui/LogSamples.kt` — `LogData.forEachPlotBucket` сохраняет минимум и максимум на два пикселя, разрыв внутри одной группы, одиночные точки и правила `connectSamples`.
- `ui/HomeScreen.kt` — `homeMetricState` для включённых `MORE_VALUES` в обычной и свободной раскладках использует существующие состояния ЭБУ, коробки, поездки и GPS и одну подписку на `Repo.guard`. Выбор значения по-прежнему через `metricSlot`. Все 19 показателей проверены с полным контекстом. Для них не нужны карты RomRaider, SensorBox и LC-1. Пользовательские датчики и `rememberMetricCtx` на остальных экранах без изменений.
- `data/SampleLog.kt` — `since` ищет новые записи от конца кольца и отдаёт в хронологическом порядке. `ui/Smooth.kt` — `ChartRing.hasData` учитывает добавление, вытеснение и очистку. `ui/Components.kt` — `ChartLines.take` использует этот признак. `rememberChart` подписывается на версию истории в состоянии STARTED и выше. При возврате StateFlow выдаёт текущую версию, график дочитывает доступные отсчёты и учитывает сброс.
- `ui/LogSettingsScreens.kt` — `LogScreen` освобождает подписки списка и панели показаний при открытии просмотрщика. Обновление списка приостановлено и при остановке Activity. При возврате, удалении и смене активной записи запускается новое чтение. Видимый список проверяется раз в 5 секунд. `readLogListing` получает атрибуты один раз за обход для каждого элемента, сортирует без файловых запросов. Размер и состав публикуются вместе. Область корутин экспорта сохранена.
- Новый `app/src/test/java/com/o2z/subidash/light/LogPlotTest.kt` — `LogPlotTest` (5) и `ChartHistoryTest` (3). Синтетические данные и временные папки.

## 3. Проверки и фактические результаты

На Windows с OpenJDK 25.0.5.1, `java -Xms256m -Xmx256m`, классы debug до и после, kotlin-stdlib 2.4.21, медиана 5 серий после прогрева. Временный Java-файл замеров удалён.

| Вычисление на JVM | До | После |
| --- | ---: | ---: |
| Модель подготовки четырёх кривых, статистики и обзора для 120 перемещений курсора | 1 106,290 мс | 10,602 мс |
| `SampleLog.since`, одна новая запись из 300 | 456,74 нс | 40,03 нс |
| То же из 600 | 908,04 нс | 17,02 нс |

- Данные для графиков — 400 050 строк по 0,1 с, дополнительные паузы по 8 с каждые 140 003 строки, пропуски каждые 1999 строк, пики 12000, ширина 1000 пикселей и 1040 для обзора. Сравнивались повторные вычисления на каждом движении и одна подготовка при фиксированном окне с 120 обращениями к `logCursor` и исходным значениям. До правки группировка воспроизведена на Java с `connectSamples`, после вызван `forEachPlotBucket`. Совпали контрольные суммы групп и статистики `-6477579070231232025` и с курсором `-2542034697751422556`. Замер моделирует повторное использование результатов. В него не входят Compose, отрисовка Android, текст и карта GPS. Число реальных перестроений слоя и время кадра на устройстве неизвестны.
- В проверке истории 100 000 вызовов за серию, полный буфер, одна подходящая запись. Для четырёх дополнительных плиток по коду было 40 отдельных вызовов сбора потоков сверх четырёх общих, сейчас один дополнительный. На 12 синтетических значениях с одним конфликтом модель четырёх вызовов `RrValueAge.fresh` и фильтра доверия до правки выделяла 4928 байт за набор. Теперь эти плитки такую фильтрацию не вызывают. Это не замер всей памяти экрана.

```powershell
$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest --tests '*LogPlotTest' --tests '*ChartHistoryTest' --tests '*SmoothTest' --tests '*DeviceTierTest' --tests '*LogSamplesTest' --tests '*LogReviewTest' --tests '*LogDirsTest' --tests '*LargeCsvTest' --tests '*LogExportTest' --tests '*LogLabelTest' --tests '*LogScrubTest' --tests '*CsvReadTest' --tests '*CsvRecordersTest' --tests '*TelemetryCsvMetadataTest' --tests '*EventJournalTest' --tests '*LogUploadTest' --tests '*HomeWidgetsTest' --tests '*DisplayTest' --tests '*BigScreenTest' --tests '*ScreenTest' --tests '*GaugeLayoutTest' --tests '*GaugeMathTest' --tests '*GaugeStyleIdsTest' --tests '*PickerGroupsTest' --tests '*DistanceUnitsTest' --tests '*PaletteTest' --tests '*ReplaceWidgetTest' --tests '*AndroidCompatibilityTest' --tests '*I18nCoverageTest' --tests '*RrValueAgeTest' --tests '*DashboardReadingsTest' --tests '*EcuSnapshotFreshnessTest' --tests '*TcuSessionPollerTest' --tests '*SensorLayoutTest' --tests '*SensorExtremaTest' --tests '*MixtureDisplayTest' --tests '*Round1Test' --tests '*Round2Test' --tests '*Round3Test' --tests '*RoundCoverTest' --tests '*SettingsMapTest' --tests '*TapSoundTest' --tests '*KeepScreenOnTest' --tests '*CarberryTest' --offline --console=plain --no-daemon --no-configuration-cache
```

BUILD SUCCESSFUL за 51 с. По XML из `app/build/test-results/testDebugUnitTest/` прошли **475 из 475 тестов в 44 наборах**, без ошибок, отказов и пропусков. Включены все восемь новых тестов и 50 SmoothTest. Состав наборов совпал с фильтрами. `git diff --check` и проверка пробелов и маркеров конфликтов в десяти неотслеживаемых Kotlin-файлах прошли. Предупреждения о LF/CRLF, нативном доступе Java и совместимости Gradle 10 остались.

## 4. Что осталось и откуда начать

1. По этапу 5 открытых ошибок в целевых проверках нет. Только с отдельного разрешения владельца проверить на Android четыре графика на длинном синтетическом CSV, перемещение курсора, смену масштаба и темы, уход в фон и возврат с очисткой истории. Замерить кадры и память.
2. По отдельной команде следующий пункт аудита — фоновые задачи и SQLite. В актуальной копии сверить `git status --short --branch -uall` и HEAD. Начать с очереди `climb` в `service/Motion.kt` около строк 165–186. До изменений воспроизвести рост на синтетических GPS-фиксациях без перемещения, проверить подъём известного уклона и сброс сессии. Далее по аудиту оценить фоновый USB-опрос и обслуживание интервалов в БД.

## 5. Ограничения и выводы

- Настройки, частота опроса, свежесть показаний, защитные предупреждения, форматы CSV и версии не менялись. Список при показе по-прежнему проверяет все файлы, чтобы видеть изменения состава и общих журналов. Время первого построения при смене окна или размера и работа графических слоёв на Android требуют отдельной проверки.
- Сохранить 23 изменённых отслеживаемых файла, десять новых Kotlin-файлов и восемь исходных неотслеживаемых файлов. Для записи и Gradle в актуальной папке нужны расширенные права. Не повторять тесты без изменений. Без личных логов, телефона, автомобиля, отправки отчётов, сборки APK, установки, коммита, push и публикации. Этапы прошивок 24–28 отложены.

<details>
<summary>Этапы 1–4, аудит и история проекта</summary>

# SubiDash Light 0.71 · этап 4 · опрос ЭБУ и обработка параметров

## 1. Цель и критерии готовности

**Этап 4 выполнен и проверен на JVM.** Снизить выделения памяти при обработке 12 параметров из каталогов на 12 и 300 определений и подтвердить совпадение адресов, декодированных значений, правил свежести, расписания опроса и работы защит на целевых тестах.

Рабочая копия — `D:\Progects\subidash`, ветка `subidash-light-upgrade`, HEAD `439b9d7`. Этапы 1–4 локальные, без индексации и коммита. В `D:\Subidash - codex\subidash-light` остаются старые исходники master и вторая копия этой памятки.

## 2. Что изменено

Пути относительно `app/src/main/java/com/o2z/subidash/light/`.

- `ssm/RomRaider.kt` — `RrDefinitions.decode` и `readList` используют общий для текущего блока индекс определений. Для разовых вызовов и при отсутствии каталога индекс создаётся при первом обращении к зависимости. `RrParam.forEachAddress` и `raw` собирают число прямо из байтов в прежнем порядке. Карты байтов и сырых значений остаются в пределах вызова. Ограничение глубины, JECS IAM и отсечка расчёта нагрузки при оборотах ниже 300 сохранены.
- `ssm/TelemetryCatalog.kt` — `TelemetryEndpointCatalog.definitions` использует существующий индекс. ЭБУ и коробка имеют независимые каталоги. Для ссылок по повторяющемуся ID по-прежнему берётся последнее определение. Происхождение определяется по конкретному экземпляру строки.
- `service/TelemetryWatch.kt` — `TelemetrySelection` создаёт группы зависимостей и общий список адресов при выборе. Повторное использование в `addressesOf`, `prune` и `decodeFresh`. Новый каталог подменяет поиск при настройке, смене профиля или определений и очистке. Отметка времени обновляется только для конечных значений с полным набором свежих адресов.
- `service/EngineGuard.kt` — `GuardReadings` проверяет для нужных ролей возраст и конфликты ROMTrust на один момент расчёта. `targetBoost` получает тот же набор. Отсутствующее значение кадра остаётся пустым. Проверка ожидаемого FBKC по последнему успешному чтению сохранена. Идентификаторы ролей обновляются в `chooseRoles`.
- `service/CsvPlan.kt` и `service/EcuService.kt` — `CsvSchemaCache` хранит одну схему для `csvFrame`, проверяет выбор, роли, список опроса, сессию машины, коробку, версии и профиль. Сброс при `publishWatch` и `closeLogger`. Значения, конфликты и время по-прежнему проверяются на каждом кадре. `data/Repo.kt` — `IdSetPreference` повторно использует только последний результат разбора каждой строки watch и logOff. Сохранённая строка читается при каждом обращении.
- Новые `app/src/test/java/com/o2z/subidash/light/service/TelemetrySelectionTest.kt` (6) и `app/src/test/java/com/o2z/subidash/light/service/CsvSchemaCacheTest.kt` (3). В том числе смена каталога при тех же ID, источник и порядок колонок, неполные ответы, пропущенные байты, доверие и возраст, частота по состоявшимся чтениям, повторные и разнесённые адреса, циклы, 20 разных кадров с одним проходом по 300 определениям.

## 3. Проверки и фактические результаты

Замер до правок и после компиляции на OpenJDK 25.0.5.1 под Windows, `java -Xms256m -Xmx256m`, классы `app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes` и kotlin-stdlib 2.4.21. Счётчик `com.sun.management.ThreadMXBean.getCurrentThreadAllocatedBytes()`, медиана пяти серий после 10 000 прогревочных вызовов. В серии 10 000 вызовов декодирования или 5 000 построений списка. Результат каждого вызова записывался в volatile-поле. Синтетические STD, ID A0 и далее, адреса от 1, один байт, формула x, первые 12 параметров, значения 200–211 проверены. Создание каталога и выбор параметров за пределами замера.

| Операция, байт на вызов | До, 12 | После, 12 | До, 300 | После, 300 |
| --- | ---: | ---: | ---: | ---: |
| Декодирование в цикле, после изменений с подготовленным RrDefinitions | 3 856 | 2 112 | 17 296 | 2 112 |
| Разовый RomRaider.decode с передачей списка | 3 856 | 2 472 | 17 296 | 2 472 |
| Разовый RomRaider.readList | 2 760 | 864 | 16 520 | 832 |

В цикле снижение на 45,2 % и 87,8 %. В новом `TelemetrySelection.addressesOf` для 12 параметров по 640 байт при обоих размерах каталога. Измерены выделения потока на вызов. Пик кучи, удерживаемая память и расход RAM процесса на Android не измерялись.

Сравнение с имеющимися классами release до оптимизации и новыми debug. Для всех 615 ROM из `app/src/main/assets/romraider_ssm.json` взяты ECU и TCU с синтетическими битами возможностей, все доступные параметры и перемешанная выборка до 12 (java.util.Random с seed 7104). Нулевые, 0xFF, два случайных и один укороченный ответ. Сравнивались прежние `RomRaider.readList/decode` и новые `TelemetrySelection.addresses/RrDefinitions.decode`. Совпала контрольная сумма 2 460 упорядоченных списков адресов и 1 267 526 значений по ID для 12 300 кадров — `f894ff985cfc78027944d10bc0f75cc815ee3a81269c162248030c5ab0ff0825`.

```powershell
$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest --tests '*TelemetrySelectionTest' --tests '*CsvSchemaCacheTest' --tests '*RomRaiderStorageTest' --tests '*RomRaiderRomIsolationTest' --tests '*RomRaiderXmlTest' --tests '*UnifiedTelemetryCatalogTest' --tests '*FastPollTest' --tests '*SlowPollTest' --tests '*GentleKLinePollTest' --tests '*PollStatsTest' --tests '*SampleRateTest' --tests '*RateParityTest' --tests '*RrValueAgeTest' --tests '*EcuSnapshotFreshnessTest' --tests '*FrameReadingsTest' --tests '*TcuSessionPollerTest' --tests '*RomTrustTest' --tests '*RomIamReadTest' --tests '*DefogTriggerTest' --tests '*RoughnessMonitorTest' --tests '*AlertPolicyTest' --tests '*AlertSnapshotTest' --tests '*Round1Test' --tests '*Round2Test' --tests '*Round3Test' --tests '*RoundCoverTest' --tests '*TripAndRecordingTest' --tests '*TelemetryCsvMetadataTest' --tests '*CsvRecordersTest' --tests '*AvcsTest' --tests '*CarberryTest' --tests '*DashboardReadingsTest' --tests '*CapturedSsmDecoderComparisonTest' --tests '*ForesterSfMafTest' --tests '*BoostNormTest' --tests '*IdleAndAfrTest' --tests '*KnockBumpTest' --tests '*SensorRuleTest' --tests '*FuelRegulatorTest' --tests '*LockSlipTest' --tests '*ElmCapturedTranscriptTest' --tests '*CustomParamsRomScopeTest' --tests '*EcuDefsRoleRomScopeTest' --offline --console=plain --no-daemon --no-configuration-cache
```

BUILD SUCCESSFUL за 1 мин 4 с. По XML в `app/build/test-results/testDebugUnitTest/` прошли **342 из 342 тестов в 43 наборах**, ошибок, отказов и пропусков нет. В том числе 14 FastPollTest, 17 SlowPollTest, 11 GentleKLinePollTest, 7 SampleRateTest, 11 PollStatsTest, 6 RomTrustTest, 5 AlertPolicyTest и 8 AlertSnapshotTest. `git diff --check` и проверка пробелов в двух новых Kotlin-файлах прошли. Остались предупреждения Git о LF/CRLF, Java о нативном доступе, Gradle о совместимости с версией 10 и Kotlin об устаревшем TRIM_MEMORY_RUNNING_LOW в EcuService.

## 4. Что осталось и откуда начать

1. По этапу 4 открытых ошибок в целевых проверках нет. Для проверки расхода RAM и реальной частоты на Android или в автомобиле нужно отдельное разрешение владельца.
2. По отдельной команде следующий пункт аудита — графики и подписки Compose. Сначала проверить `git status --short --branch -uall` и HEAD в актуальной копии, найти чтение `Repo.live` и `Repo.history` в UI и снять исходные показатели перед правками.

## 5. Ограничения и выводы

- Не менялись интервалы, приоритеты, пределы запросов, условия Fast Poll, режим щадящего опроса, пороги и штатные предупреждения. Работа проверена на JVM и по коду, реальная частота на шине не замерялась. Синтетические ответы не подтверждают поддержку каналов на конкретном автомобиле.
- Сохранить версию 0.71 (71), правки этапов 1–4, девять новых Kotlin-файлов и восемь исходных неотслеживаемых файлов. Запись в актуальную папку и Gradle требуют расширенных прав. Не повторять тесты без правок. Без личных журналов, телефона, автомобиля, отправки отчётов, сборки APK, установки, коммита, push и публикации. Этапы прошивок 24–28 отложены.

<details>
<summary>Этапы 1–3, аудит и история проекта</summary>

# SubiDash Light 0.71 · этап 3 · обслуживание журналов АКБ и детонации

## 1. Цель и критерии готовности

**Этап 3 выполнен в коде и проверен на JVM.** Сохранять заголовок и последние 5000 событий АКБ и 2000 событий детонации с ограниченной памятью, без потери новых записей и подмены оригинала неполной копией.

Рабочая копия — `D:\Progects\subidash`, ветка `subidash-light-upgrade`, HEAD `439b9d7`. Версия 0.71 (71). Исходники в `D:\Subidash - codex\subidash-light` относятся к старой master. Обе памятки синхронизированы, история ниже сохранена. Этапы 1–3 локальные, без коммита.

## 2. Что изменено

Пути Kotlin относительно `app/src/main/java/com/o2z/subidash/light/`.

- Новый `service/EventJournal.kt` — `trim` и `tailStart` находят границу с конца блоками до 64 КиБ, сохраняют байты заголовка и хвоста. Подготовка идёт во временном файле в той же папке. Исходный файл закрывается между блоками. Перед атомарной заменой проверяются версия, длина и отсутствие экспорта. В случае конфликта одна повторная попытка, далее очистка откладывается. `change`, `rewrite`, `appendRow` и `export` согласуют операции отдельно для двух журналов.
- `service/Housekeeping.kt` — прежний расчёт по 80 байт на строку, readLines и перезапись на месте удалены. Период обслуживания остался прежним.
- `service/BatteryMonitor.kt` — `appendCsv` сохраняет старые форматы в отдельные файлы без перезаписи одноимённого архива. `service/KnockWatch.kt` — `append` и `ensureHeader` согласованы с очисткой, старый заголовок заменяется через временный файл. Логика предупреждений и записи в БД не менялась.
- `ui/LogExport.kt` — `copyLog` защищает открытый для экспорта журнал от очистки. `ui/LogViewer.kt` — подтверждённое удаление выполняется в Dispatchers.IO с учётом активных операций. `ui/LogSettingsScreens.kt` скрывает временные файлы обслуживания.
- Новый `app/src/test/java/com/o2z/subidash/light/service/EventJournalTest.kt` — 11 проверок, включая реальные функции записи событий из второго потока, оба лимита, старые заголовки, отмену устаревшей замены, ошибки накопителя, экспорт и удаление.

## 3. Проверки и фактические результаты

- Модель старого алгоритма на синтетических данных пропустила очистку 5001 и 2001 короткой записи. При моделировании перезаписи снимком добавленная между чтением и заменой строка отсутствовала.
- Первый прогон — 86 из 89. На Windows возникли `java.nio.file.AccessDeniedException` при замене открытого battery.csv и `AssertionError` в EventJournalTest.kt на строках 132 и 167 при миграции knock.csv и удалении. После учёта активного экспорта и перехода на FileChannel — 88 из 89. Windows по-прежнему запрещала замену при миграции. Итоговое решение закрывает дескриптор после каждого блока и проверяет версию перед чтением следующего.
- Итоговый прогон по XML — **89 из 89 в 10 наборах**, без ошибок, отказов и пропусков. Лимит JVM 268435456 байт, проверен журнал с разреженным участком 300 МиБ. git diff --check и проверка семи новых Kotlin-файлов прошли. У Git были предупреждения о LF/CRLF. Пробный запуск diff с отключённым autocrlf дал ложные сообщения на CRLF. Использовать штатный git diff --check.
- Для повторения после изменений создать временный `build/journals-256.init.gradle` с текстом `allprojects { tasks.withType(Test).configureEach { maxHeapSize = "256m" } }`. Файл текущей проверки удалён.

```powershell
$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest --tests '*EventJournalTest' --tests '*KnockBumpTest' --tests '*KnockMapMigrationTest' --tests '*BatteryChargeTest' --tests '*BatteryRestingTest' --tests '*LogDirsTest' --tests '*LargeCsvTest' --tests '*LogExportTest' --tests '*CsvRecordersTest' --tests '*I18nCoverageTest' --init-script build/journals-256.init.gradle --offline --console=plain --no-daemon --no-configuration-cache
```

## 4. Что осталось и откуда начать

1. После команды владельца перейти к этапу 4 — повторные вычисления опроса ЭБУ. Сверить git status и HEAD в актуальной папке, прочитать `ssm/RomRaider.kt` (decode), `service/TelemetryWatch.kt` (readList), затем `service/EcuService.kt` и `service/EngineGuard.kt`.
2. Сначала измерить выделения памяти при декодировании 12 параметров для каталогов из 12 и 300 определений. Проверить эквивалентность результатов и смену каталога. Не менять частоту опроса, различия текущих и сохранённых значений, Fast Poll и штатные предупреждения.
3. Работу файловой системы Android, разрешения и поведение интерфейса проверять только с отдельного разрешения.

## 5. Ограничения и выводы

- Синтетические данные и JVM под Windows. Реальный сбой питания, Android, телефон и автомобиль не проверялись. Согласование записей действует в одном процессе приложения. При активном экспорте или повторном конфликте журнал может временно превышать лимит до следующей ежечасной очистки. При отсутствии поддержки атомарной замены исходник сохраняется.
- Не повторять тесты без правок. Сохранить семь новых Kotlin-файлов и восемь исходных неотслеживаемых файлов. Запись и Gradle в актуальной папке требуют расширенных прав. Без личных логов, отправки отчётов, сборки APK, установки, коммита, push и публикации. Этапы прошивок 24–28 отложены.

<details>
<summary>Этапы 1–2, аудит и история проекта</summary>

# SubiDash Light 0.71 · этап 2 · скачивание и отправка CSV

## 1. Цель и критерии готовности

**Этап 2 выполнен в коде и проверен на JVM.** Перенести сброс буфера и копирование по кнопкам «Скачать» и «Поделиться» в фоновый поток, проверить точность данных, защиту от повторов и отмену без публикации неполного файла.

Рабочая копия — `D:\Progects\subidash`, ветка `subidash-light-upgrade`, HEAD `439b9d7`, версия 0.71 (71), minSdk 28, targetSdk 34. Изменения этапов 1 и 2 локальные, без индексации и коммита. В `D:\Subidash - codex\subidash-light` остаются старые исходники master и синхронная копия этой памятки.

## 2. Что изменено

Пути исходников относительно `app/src/main/java/com/o2z/subidash/light/`, тестов относительно `app/src/test/java/com/o2z/subidash/light/`.

- `service/CsvLogger.kt` — `exportSize` под блокировкой только выбранного регистратора сбрасывает буфер и фиксирует границу целой строки. На время копирования блокировка освобождена. Основной журнал и эпизод независимы.
- Новый `ui/LogExport.kt` — `LogExports` защищает от параллельных действий с одним файлом, `copyLog` читает по 64 КиБ до зафиксированной границы с проверкой отмены. `writePendingLog` публикует результат после успешного закрытия потока, при сбое пытается убрать заготовку. `writeLegacyLog` заменяет файл на Android 9 атомарным перемещением внутри одной папки. `shareLogCopy` готовит отдельную копию и URI в Dispatchers.IO. При следующей отправке очищаются копии старше суток только в `cache/share/logs`.
- `ui/LogViewer.kt` — `LogFileActions`, `saveLog`, `copyLogToDownloads`, `shareLog` и `saveWindow`. Разрешение Android 9, сообщения и системное окно отправки остаются в интерфейсе. На Android 10+ загрузка скрыта через MediaStore.IS_PENDING до успешной записи. Выделенный фрагмент пишется сразу в выходной поток. На время экспорта блокируются повторные действия и удаление этого файла.
- `ui/LogSettingsScreens.kt` — экспорт из списка привязан к экрану и продолжится при прокрутке. `ui/LogCsv.kt` — для заголовка графика используется размер из индекса, общий текст ошибки при усечении CSV. Перевод добавлен в `app/src/main/assets/i18n/en.tsv`.
- Новый `LogExportTest.kt` — 11 тестов. В `service/CsvRecordersTest.kt` добавлена проверка независимости при сбое записи. В `LogDirsTest.kt` обновлена проверка подключения кнопок.

## 3. Проверки и фактические результаты

- До изменения по исходникам подтверждены синхронный вызов `CsvLogger.flushOpen` и копирование из обработчика нажатия, игнорирование ошибки отправки и прямая перезапись на Android 9. Зависание на устройстве не измерялось.
- В рабочей копии дважды по мере изменений кода выполнено следующее.

```powershell
$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest --tests '*LogExportTest' --tests '*CsvRecordersTest' --tests '*LogDirsTest' --tests '*LargeCsvTest' --tests '*AndroidCompatibilityTest' --tests '*I18nCoverageTest' --tests '*FailureTest' --tests '*CancellationSafeResultTest' --offline --console=plain --no-daemon --no-configuration-cache
```

- Первый запуск — BUILD SUCCESSFUL за 47 с, 72 теста. После перехода к размеру из индекса и двух дополнительных проверок — BUILD SUCCESSFUL за 35 с. По XML **74 теста в 8 наборах, 0 отказов, ошибок и пропусков**. LogExportTest 11, CsvRecordersTest 16, LogDirsTest 7, LargeCsvTest 10, AndroidCompatibilityTest 8, I18nCoverageTest 4, FailureTest 13, CancellationSafeResultTest 5.
- Для синтетического CSV на 200 000 строк и 50 каналов проверены все 61 600 497 байт оригинала и загрузки относительно эталона. Проверены дописывание, усечение, повторные нажатия, отмена, нехватка места, отказ доступа, сбой открытия, записи, закрытия и публикации, сохранность предыдущей копии, поток подготовки файла и возврат в вызывающий поток, очистка старых копий.
- `git diff --check` и отдельная проверка пробелов в пяти новых Kotlin-файлах прошли. Остались предупреждения Git о LF/CRLF, Gradle о совместимости с версией 10 и Java о нативном доступе, при первой компиляции предупреждение об устаревшем Locale в FuelScreen.kt.

## 4. Что осталось и откуда начать

1. По команде владельца следующий этап 3 — обслуживание журналов АКБ и детонации. Сверить `git status --short --branch -uall` в актуальной копии. Изучить `service/Housekeeping.kt` (`trimCsv`), `service/BatteryMonitor.kt` (запись battery.csv) и `service/KnockWatch.kt` (`append` и смена заголовка).
2. На синтетических данных проверить одновременное сокращение и добавление записей, сохранность заголовка и последних 5000/2000 событий, сбой записи и ограничение памяти. Потеря записей пока не воспроизведена. До команды этап не начинать.
3. По отдельному разрешению проверить на Android 9 и 10+ разрешения, запись в «Загрузки», повторный экспорт, выбор приложения, читаемость вложения и отмену. Включить навигацию по диапазонам и сохранение отрезка этапа 1.

## 5. Ограничения и выводы

- Проверены JVM и связи в исходниках. Системный MediaStore, FileProvider, разрешения, интерфейс и скорость работы на Android не проверялись. Сбои хранилища смоделированы. Защита границы записи относится к активным CsvLogger. У журналов АКБ и детонации свои писатели. При уходе с экрана незавершённый экспорт может отмениться.
- Не повторять прогоны без изменений. Сохранить версию 0.71, все текущие изменения, пять новых Kotlin-файлов обоих этапов и восемь прежних неотслеживаемых файлов. Запись в актуальную папку и Gradle требуют расширенных прав. Личные логи, телефон и автомобиль не использовались. Отчёты не отправлялись. APK, установка, коммит, push и публикация не выполнялись. Этапы прошивок ЭБУ 24–28 отложены.

<details>
<summary>Этап 1, исходный аудит и история проекта</summary>

# SubiDash Light 0.71 · первый этап оптимизации CSV

## 1. Цель и критерии готовности

Открыть большой CSV без потери конца и лишних копий данных, получить 60 и 50 измерений с позиций 399990 и 400000, проверить время, значения, экспорт и неизменность оригинала на синтетических файлах в JVM с ограниченной памятью. **Этап выполнен.**

Рабочая копия — `D:\Progects\subidash`, ветка `subidash-light-upgrade`, HEAD `439b9d7`. Версия 0.71 (71) сохранена. Изменения локальные, без индексации и коммита. В `D:\Subidash - codex\subidash-light` находятся старые исходники master и вторая копия этой памятки.

## 2. Что изменено

Пути Kotlin относительно `app/src/main/java/com/o2z/subidash/light/`.

- Новый `ui/LogCsv.kt` — `indexLog`, `LogIndex.readRows` и `LogIndex.writeWindow`. В индекс попадают смещения диапазонов в UTF-8. Номер измерения отсчитывается с нуля, заголовок, комментарии, пустые и однопольные строки пропускаются. Разбиение выполняется после пропуска предыдущих поездок. При сохранении копируются вступительные метаданные, заголовок, исходные поля и комментарии между выбранными измерениями.
- Новый `ui/LogReader.kt` — `LogIndex.readPage` и `readWhole`. Разбор по одной строке, массивы создаются для заполненных каналов. Снимок текста для отчёта ограничен открытым диапазоном и остаётся неизменным при перезаписи файла. Сохранены журналы АКБ и детонации, старые форматы, единицы и дополнительные параметры.
- `data/CsvRead.kt` — `TimeColumn` на числовом массиве, включая переход через полночь. `ui/LogSamples.kt` — `LogContinuity` без таблицы строк и ячеек.
- `ui/LogViewer.kt` — `LogViewerPage`, выбор первого, предыдущего, следующего и последнего диапазона, общий отсчёт времени для штатных CSV, сохранение отрезка в Dispatchers.IO. `ui/LogTables.kt` — нумерация строк, отмена и обработка ошибок сравнения. Переводы в `app/src/main/assets/i18n/en.tsv`.
- Новый `app/src/test/java/com/o2z/subidash/light/LargeCsvTest.kt` — 10 тестов. Все три новых Kotlin-файла пока неотслеживаемые. Сохранить также прежние восемь неотслеживаемых файлов из аудита.

## 3. Проверки и фактические результаты

- До исправлений `:app:testDebugUnitTest --tests '*LargeCsvTest'` воспроизвёл все три отказа. Вместо 400050, 60 и 50 измерений получены 399999, 9 и 0 соответственно.
- В первом прогоне с 256 МиБ 68 из 69 тестов прошли. Проверка памяти при открытии второго файла вернула «Недостаточно памяти для этого CSV». Моментальный остаток зависел от сборки мусора. Расчёт изменён на четверть предельного размера кучи для одного диапазона. Добавлена проверка времени на следующих диапазонах поездки.
- Итоговый запуск из рабочей копии с `$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'` и временным init-скриптом Gradle `allprojects { tasks.withType(Test).configureEach { maxHeapSize = "256m" } }` (удалён после прогона).
  `.\gradlew.bat :app:testDebugUnitTest --tests '*LargeCsvTest' --tests '*CsvReadTest' --tests '*LogSamplesTest' --tests '*LogReviewTest' --tests '*LogDirsTest' --tests '*I18nCoverageTest' --tests '*KnockBumpTest' --tests '*KnockMapMigrationTest' --init-script build/csv-test-256m.init.gradle --offline --console=plain --no-daemon --no-configuration-cache`. BUILD SUCCESSFUL за 40 с. По XML прошли все **74 теста в 8 наборах**, ошибок и пропусков нет.
- Открыты все 400050 измерений. Для обеих начальных позиций получены точные 60 и 50 строк, проверены все значения и время, начало, середина, конец, CRC32 исходника и повторное чтение сохранённых последних 50 строк. Отдельно проверены принудительное деление на диапазоны, комментарии, пустые и неполные строки, UTF-8, кавычки, полночь, АКБ, отмена, дописывание и усечение.
- В одной тестовой JVM с лимитом 268435456 байт удерживался результат на 100000 строк при открытии файла на 200000 строк, по 50 заполненных каналов. Зафиксировано 32089414 байт и 476 мс, затем 64289414 байт и 794 мс. Это единичные наблюдения на OpenJDK 25 под Windows. Пик кучи и Android не измерялись.
- `git diff --check` успешен. Новые файлы проверены отдельно. Git предупреждает о преобразовании LF в CRLF при последующей обработке файлов в Windows.

## 4. Что осталось и откуда начать

1. По первому этапу проверок на JVM не осталось. При разрешении на проверку Android сверить навигацию по диапазонам, выбор отрезка и запись в «Загрузки» на устройстве.
2. Следующий этап аудита только после команды владельца — файловые операции обычных кнопок «Скачать» и «Поделиться», затем обслуживание журналов. Начать со сверки `git status --short --branch -uall` и чтения `LogFileActions` и `copyLogToDownloads` в `ui/LogViewer.kt`. Этапы прошивок ЭБУ 24–28 отложены.

## 5. Ограничения и выводы

- Размер диапазона зависит от лимита кучи, числа колонок, типа журнала и объёма сохраняемого текста. Просмотр, выделение и разбор работают внутри текущего диапазона. Для второго сравниваемого файла требуется полная шкала времени, при превышении бюджета выводится ошибка. Для сторонних CSV определение времени выполняется в текущем диапазоне. Есть защита от аномально длинных строк без перевода строки (около 1 МиБ).
- Применялись только синтетические данные и целевые тесты. Телефон и автомобиль не использовались, отчёты не отправлялись. APK, установка, коммит, push и публикация не выполнялись. Оставить версию 0.71. Не повторять проверки без изменений кода. Не использовать личные логи. Изменения в актуальной папке и запуск Gradle требуют расширенных прав.

<details>
<summary>Предыдущий аудит до исправлений и история проекта</summary>

# SubiDash Light 0.71 · аудит производительности · 01.01.2027

## 1. Цель и критерии готовности

**Аудит завершён. Исправления ещё не начаты.** Владелец отложил реализацию прошивок ЭБУ и переключился на оптимизацию кода и работы приложения. Последняя просьба — обновить HANDOFF.md. Следующее предлагаемое изменение после команды владельца — сделать доступным конец большого CSV и отрезок последней поездки без исчерпания памяти и изменения исходного файла.

**Рабочая копия** — `D:\Progects\subidash`, ветка `subidash-light-upgrade`. HEAD и локальная ссылка `origin/subidash-light-upgrade` указывают на [439b9d7](https://github.com/one-2-z/subidash-light/commit/439b9d727e6800d4e6caa3ab3b46f4c652576f44). Версия 0.71 (71), minSdk 28, targetSdk 34. В `D:\Subidash - codex\subidash-light` старые исходники ветки `master`. Обе копии HANDOFF.md относятся к актуальной рабочей папке.

## 2. Что изменено

- [Отчёт по аудиту 0.71](C:/Users/1/.codex/visualizations/2027/01/01/01a2d0a4-554c-7c02-9b7b-4b4850085ad4/SubiDash-Light-0.71-audit.md) сохранён локально вне репозитория. Проверены цепочки обработки замеров, записи и просмотра логов, отдельные экраны, фоновые задачи и БД. Исходники, тесты, настройки сборки и индекс Git не менялись.
- Обновлены обе копии [docs/ecu-firmware.md](docs/ecu-firmware.md). В плане закреплены самостоятельная разработка, использование имеющихся USB и SSM, таблица соответствия и сравнение с CarPulse от beta53. Код, тесты, ресурсы и программы ЭБУ из CarPulse не копировать. **Этапы 24–28 отложены по решению владельца.** Переходить к ним только по новой явной команде.
- Обновлены обе копии `HANDOFF.md`. Сведения о ранее выполненных работах по Android 9+, масштабированию, BLE, CSV и сборкам сохранены в конце документа.

### Где искать проблемы

Пути относительно `app/src/main/java/com/o2z/subidash/light/`. Далее описано текущее поведение до исправлений.

- `ui/LogViewer.kt:116–158,171–198,226–260` — `readLog` накапливает строки, разобранные ячейки и числовые массивы. На строке 151 `take(400_000)` учитывает заголовок и срабатывает до выбора `reportFromRow` в `logRows`. Похожее ограничение есть в `saveWindow` на строке 814. Начало последней поездки хранится в `service/CsvLogger.kt:84–85`, путь выбора фрагмента — `ui/LogUploadUi.kt:139,229`. `ui/LogTables.kt:161–188` использует тот же разбор для сравнения.
- `ui/LogViewer.kt:314–321,343–360,389–412,511–513,804–833` — кнопки вызывают сброс буфера, копирование и сохранение отрезка в потоке интерфейса. Само открытие файла уже вынесено в `Dispatchers.IO`. В `service/Housekeeping.kt:51–56` есть риск перезаписи `knock.csv` и `battery.csv` одновременно с добавлением событий в `KnockWatch.kt` и `BatteryMonitor.kt`. Потеря события на практике не подтверждена.
- `ssm/RomRaider.kt:641–668` и `service/TelemetryWatch.kt:85–90,349–370` — `decode` и `readList` повторно строят индекс по всему доступному каталогу. В `service/EcuService.kt:2185–2212` каждый раз формируется схема CSV, в `service/EngineGuard.kt:451–465,797–806` повторяется проверка свежести параметров. При оптимизации сохранить различия между текущим замером и последними известными данными.

## 3. Проверки и фактические результаты

- При обновлении выполнены `git status --short --branch -uall`, `git log -1` и `git rev-parse origin/subidash-light-upgrade` в актуальной папке. Отслеживаемые файлы чисты. Сохранить восемь неотслеживаемых файлов — `AGENTS.md`, `HANDOFF.md`, `docs/carpulse-migration-plan.md`, `docs/ecu-firmware.md`, `subidash-light-071-launch.png`, `subidash-samsung-check.png`, `testui-theme.patch` и `upgrade1.bundle`.
- [GitHub Actions для 439b9d7](https://github.com/one-2-z/subidash-light/actions/runs/53117573454) завершён. Модульные тесты и сборка проверочного APK успешны, подписанный GitHub Release пропущен. По прежним локальным XML прошли 1 973 теста в 214 наборах без пропусков. Android Lint — 0 ошибок, 342 предупреждения, 49 подсказок. После аудита Gradle не перезапускали.
- Изолированные замеры на OpenJDK 25.0.5.1 под Windows использовали готовые классы `app/build/intermediates/built_in_kotlinc/release/compileReleaseKotlin/classes` и синтетические CSV. Запуски `java -Xmx256m` и `java -Xmx512m` вызывали `LogViewerKt.readLog`. Временные программы и файлы измерений удалены. Методика есть в отчёте. Порог памяти, время и нагрузка на Android не измерены.

| Сценарий | Результат до исправления |
| --- | --- |
| 400 050 измерений, один канал, отдельно заголовок `Time,rpm,epoch_ms` | Открылись 399 999 измерений. Исходник цел |
| Тот же файл, `reportFromRow = 399990`, нумерация с нуля | 9 строк вместо 60 |
| Тот же файл, `reportFromRow = 400000` | 0 строк вместо 50 |
| 100 000 строк, 50 заполненных каналов, около 30 МиБ | При 256 МиБ — `OutOfMemoryError: Java heap space`. При 512 МиБ открылся за 1 129 мс. Суммарные выделения около 712 МиБ, после сборки мусора прирост около 20 МиБ. Пик не измерялся |
| 200 000 строк, 50 заполненных каналов, около 60 МиБ | При 512 МиБ — `OutOfMemoryError: Java heap space` |
| Декодирование 12 параметров из 12 и из 300 определений | 4 208 и 17 296 байт выделений за вызов соответственно |

## 4. Что осталось и откуда начать

1. После команды на оптимизацию сверить `git status` и HEAD в `D:\Progects\subidash`. Прочитать `ui/LogViewer.kt`, `ui/LogUploadUi.kt`, `ui/LogTables.kt`, `data/CsvRead.kt` и существующие `CsvReadTest`, `LogSamplesTest`, `LogReviewTest`. Начать с регрессионного примера на 400 050 строках и двух позициях из таблицы. Не использовать личные логи.
2. Сделать доступными отрезки за старой границей. Считать валидные строки данных отдельно от заголовка, пустых строк и комментариев. Согласовать правила просмотра, отчёта и сохранения отрезка. Разбирать данные потоком или блоками с ограниченной памятью. Простое удаление лимита повышает риск нехватки памяти. Сохранить форматы, метаданные, разрывы и переходы через полночь.
3. Проверить 60 и 50 строк с точными временем и значениями, доступ к началу, середине и концу файла, сохранность оригинала и работу при ограниченной памяти. Для выбранных тестов из актуальной папки с настроенным `ANDROID_HOME` использовать `.\gradlew.bat :app:testDebugUnitTest --tests '*CsvReadTest' --tests '*LogSamplesTest' --tests '*LogReviewTest' --offline --console=plain --no-daemon --no-configuration-cache`, добавив фильтр нового класса, если он появится. Проверить XML, `git diff --check` и новые файлы. Не объявлять проверку на устройстве выполненной по результатам JVM.

Дальнейшие предложения по порядку — экспорт и обслуживание журналов, повторные вычисления при опросе и записи, графики и подписки Compose, фоновые задачи и SQLite. Реализация этих изменений пока не согласована.

## 5. Ограничения и выводы

- По просьбе владельца ограничиваться необходимыми проверками, не повторять прогоны без изменений кода.
- Оставить версию 0.71. Без отдельного указания не использовать телефон и автомобиль, не запрашивать поездки, не отправлять отчёты, не делать новых сборок и коммитов, не выполнять push и публикацию. Сохранить существующие неотслеживаемые файлы. Для записи и Gradle в рабочей копии за пределами исходного каталога нужны расширенные права.
- Не увеличивать опрос, не переносить неподтверждённые пороги и адреса, сохранять защиту Fast Poll и штатные аварийные предупреждения.
- Проверка BLE, отмены поиска, значков и масштаба на устройствах остаётся отдельной задачей. Актуальный универсальный APK — `D:\Progects\subidash\app\build\outputs\apk\release\subidash-light-0.71.apk`. Перед разрешённой установкой сверить подписи. Локальная подпись Android Debug отличается от подписи CI 0.66. Не удалять приложение и не сбрасывать данные.
- Время для показателя «reading to screen» из `service/AgeLog.kt` снимается до публикации `Repo.live.value` в `service/EcuService.kt:2129–2138`. Для оценки отрисовки нужны отдельные измерения кадров.

<details>
<summary>История до аудита — совместимость Android, диагностика, сборки и проверки 0.71</summary>

Далее сохранены записи предыдущих этапов. Они относятся к указанным ревизиям и датам. Актуальное состояние и приоритеты приведены выше.

### Локальная сборка 0.71 · 01.01.2027, 16:02 (UTC+7)

В `D:\Progects\subidash\app\build\outputs\apk\release\` обновлены универсальный APK и варианты для arm64-v8a и armeabi-v7a. Они заменили одноимённые сборки 13:50 с minSdk 24. Обновлены обе копии `HANDOFF.md`. Исходники, настройки подписи и индекс Git не изменены.

### Android 9 и новее · продолжение проверки

Пути Kotlin ниже относительно `app/src/main/java/com/o2z/subidash/light/`, тестов — `app/src/test/java/com/o2z/subidash/light/`.

- `ui/BluetoothPickerSupport.kt`, `ui/CarSetup.kt`, `ui/CanAdapterUi.kt` — `pairedAdapters()` запрашивает только доступ к сопряжённым устройствам. На Android 9–11 для их списка разрешение во время работы не требуется. На Android 12+ нужен BLUETOOTH_CONNECT. Только кнопка «Найти BLE-адаптер» запрашивает дополнительно ACCESS_FINE_LOCATION до API 31 или BLUETOOTH_SCAN с API 31. Правила задаёт `bluetoothPermissions`. Это касается выбора адаптера, доступ к GPS регулируется отдельно.
- В `CanBluetoothPicker` при отказе в поиске остаётся список, если есть доступ к сопряжённым устройствам. Добавлена подсказка с переводом в `app/src/main/assets/i18n/en.tsv`. В `bleScan` ожидание через `delay` позволяет при выходе из композиции вызвать `stopScan` в `finally`, не дожидаясь всех восьми секунд. В `AndroidCompatibilityTest.kt` добавлены два теста для API 28–30, 31, 34 и 36.
- В `app/src/main/res/` оба XML из `mipmap-anydpi-v26/` перенесены без изменения содержимого в `mipmap-anydpi/`. Сохранены `drawable/ic_launcher_background.xml` и все пять размеров `ic_launcher_foreground.png`. Удалены 10 старых `ic_launcher.png` и `ic_launcher_round.png` для mdpi–xxxhdpi после сверки с HEAD. В `values/bools.xml` перенесён вариант из `values-v26/bools.xml`, значение `large_heap=true` сохранено. Уточнён комментарий к WRITE_EXTERNAL_STORAGE в `app/src/main/AndroidManifest.xml`.

### Изменения, которые уже были в рабочей копии при возобновлении

- После предыдущего HANDOFF в `app/build.gradle.kts` минимальный API поднят с 24 до 28, targetSdk 34, versionName 0.71 и versionCode 71 сохранены. Обновлены `README.md`, `README.ru.md`, `CHANGELOG.md`. Старые APK не отражают эти изменения.
- В `MainActivity.kt`, `data/Updater.kt`, `service/AudioWatch.kt`, `service/BtAudio.kt`, `service/MediaSessions.kt`, `service/EcuService.kt` и `service/EcuNotificationFactory.kt` убраны ветви для версий до Android 9. В `SubiDashApplication.kt` удалён вызов установки дополнительных корней TLS. Удалены `service/TlsRoots.kt`, записи в `app/src/main/baseline-prof.txt`, прежние ресурсы сертификатов и `TlsRootsTest.kt`. Используется системное хранилище доверия. Проверка текста причины ошибки перенесена в `MediaTest.kt`. Упоминания TlsRoots ниже описывают более раннюю ревизию.
- В `app/src/main/AndroidManifest.xml` READ_EXTERNAL_STORAGE ограничено API 32, добавлена видимость `android.microntek.service`. В `service/audio/PlatformDetect.kt` и `service/BtAudio.kt` используется список известных пакетов. В `service/Fyt.kt` путь к списку радиостанций определяется по основному тому. Общий выбор Bluetooth-устройств и обработка потери доступа в `readBluetooth` уже были добавлены вместе с первыми шестью проверками в `AndroidCompatibilityTest.kt`.

### Масштабирование интерфейса 0.71

Пути исходников относительно `app/src/main/java/com/o2z/subidash/light/`, тестов — `app/src/test/java/com/o2z/subidash/light/`.

- `MainActivity.kt` — в `ScaledDensity` размер окна в пикселях даёт `LocalWindowInfo.current.containerSize`. На телефоне расчёт учитывает место под вырез камеры, которое резервирует `App`. На магнитоле размер по-прежнему задаёт вся панель (`panelPx`) даже рядом с навигатором. В `onConfigurationChanged` осталась диагностическая запись конфигурации Android, она не участвует в расчёте.
- `ui/CarTokens.kt` — вынесен расчёт `phoneDensity`, сохранены нижняя граница автоматического масштаба, запас 920 dp и ограничения шрифта. `compactLayout` сравнивает ширину содержимого с порогом 900 dp в целых пикселях. При предельном увеличении 1920 / (1920 / 900f) давало 899,99994 dp и могло ошибочно переключить раскладку.
- `ui/ScrollCue.kt` — `canvasScreen` и `canvasDp` переводят пиксели окна в dp по действующей плотности холста. `ui/HealthScreen.kt` — `compactMonitor` сохраняет оба критерия компактного вида, до 840 пикселей окна или до 840 целых dp холста. При 420 dpi ширины 840 и 841 пиксель ранее округлялись до одних и тех же 320 системных dp.
- `DisplayTest.kt`, `ScrollCueTest.kt` — пять новых тестов и обновлённые проверки размеров диалогов. Покрыты обычные и узкие окна, портрет, вырез, масштаб текста и границы переключения.

### Проверка 0.71 · второй проход по CSV, жизненному циклу и Compose

Пути исходников относительно `app/src/main/java/com/o2z/subidash/light/`. Пути тестов относительно `app/src/test/java/com/o2z/subidash/light/`.

- `service/CsvLogger.kt` — ошибки сброса буфера и закрытия больше не скрываются. `csvIo` обрабатывает только IOException и SecurityException. Синхронизированы запись, сброс и закрытие. Признак `dirty` исключает повторный сброс на паузе без новых строк. Периодический сброс каждые 20 строк сохранён.
- `service/CsvRecorders.kt` — `Output.release` очищает имя и ссылку на файл даже при ошибке. `Output.close` сообщает о сбое один раз на файл, включая одновременный отказ при сбросе и закрытии. `stopMain` останавливает основной поток при неудаче на паузе или смене заголовка. Второй поток и новый запрос эпизода сохраняются.
- `ui/LogViewer.kt`, `app/src/main/assets/i18n/en.tsv` — перед просмотром, сохранением или отправкой `CsvLogger.flushOpen(file)` проверяет только выбранный файл. Если сброс не удался, операция прерывается с сообщением, её можно повторить. Это не гарантирует сохранность данных при физическом отказе накопителя.
- `service/CsvRecordersTest.kt`, `LogDirsTest.kt` — шесть новых тестов с подменой Writer и обновлённая проверка вызова из интерфейса. Покрыты пауза, повторный сброс, отключение обоих потоков, быстрый перезапуск эпизода, смена столбцов и повторный сброс буфера для экспорта.
- `ui/LogViewer.kt`, `ui/CanSnifferUi.kt`, `ui/Components.kt`, `ui/HealthScreen.kt` — состояния масштаба, центра, курсора и четырёх таймеров используют `mutableFloatStateOf` и `mutableLongStateOf`. Частоту обновления не меняли.
- Все 18 предупреждений StaticFieldLeak относятся к девяти объектам (AudioFx, CustomGauges, DgisDashboard, FmRadio, Fyt, LocalMusic, Scales, YaMusic, Zaycev). В указанные поля записывается applicationContext. Проверены парные вызовы DgisDashboard.start/stop и освобождение проигрывателя и эффектов через PlayerService.onDestroy. Удержания Activity этими полями не выявлено. Предупреждения не подавляли.
- Из прочих замечаний Lint проверены экспортируемые FytMusicService и PlayerService (интеграции FYT и Media3) и TlsRoots.Combined (проверки системными и дополнительными доверенными сертификатами). Настройки доступа и TLS не менялись. Массовую замену commit на apply не делали, в том числе для снимков восстановления TCU.

### Проверка 0.71 · первый проход по диагностике, CSV и интерфейсу

Пути исходников относительно `app/src/main/java/com/o2z/subidash/light/`. Пути тестов относительно `app/src/test/java/com/o2z/subidash/light/`.

- `service/EngineGuard.kt`, `GuardState.afterLinkLoss` — теперь обнуляет текущее сравнение давления масла, тип регулятора топлива и последнее показание обученного угла. IAM, таймер остывания и накопленные результаты сохранены. Расширен `Round1Test.kt`.
- `service/OilHistory.kt`, `OilHistory.observe` — сравнивает измерение с границей давления. Исправлена потеря точного снижения с 4,0 до 3,2 бар из-за округления. Условия 20 %, 0,4 бар и 5 секунд сохранены. В `service/OilHistoryTest.kt` проверены обе границы.
- `service/CsvRecorders.kt`, `service/EcuService.kt`, `app/src/main/assets/i18n/en.tsv` — при IOException или SecurityException открытия или записи CSV остановить только пострадавший поток и предупредить пользователя. Основной лог можно возобновить вручную или в следующей поездке. Не повторять неудачное открытие на каждом кадре. В `service/CsvRecordersTest.kt` проверены независимый эпизод и оба способа возобновления.
- `data/TripExtrema.kt` — в `include` копирование карты диапазонов только при выходе за прежние пределы. В `TripExtremaTest.kt` проверены неизменность старых снимков и повторное использование неизменившихся диапазонов. `data/TimedRole.kt` и `data/SensorBox.kt` — убраны повторное построение наборов единиц и промежуточный список для выбора датчика.
- `MainActivity.kt` и `ui/LogViewer.kt` — для видимости подсказок прокрутки используются `canScrollForward` и `canScrollBackward`. В обработчике нажатия остаётся чтение фактического положения.

### Завершённые этапы 16–22

Рабочая копия — `D:\Progects\subidash`, ветка `subidash-light-upgrade`. Поверх базы `6d18b2c` создан локальный коммит `e1edc35`. В `D:\Subidash - codex\subidash-light` старые исходники. Push и публикация не выполнялись. Прежние CI и APK для 6d18b2c этих изменений не содержат.

Реализованы все 16 выбранных пунктов этапов 16–20. №11 и №16 исключены по решению владельца. Обновлены `CHANGELOG.md` и `docs/light-after-071.md`. Сохранены `versionName = "0.71"` и `versionCode = 71`.

Пути ниже относительно `app/src/main/java/com/o2z/subidash/light/`.

- Этапы 16–19 — снимки тревог, блокировка ГДТ, счётчики пропусков, история DTC, таблица IAM, категории и правила тревог, параллельный CSV и кнопка обогрева, сброс экстремумов, заряд устройства и полоса переключения.
- №14 и №15 — `data/TimedRole.kt`, `service/FuelRegulator.kt`, `service/OilHistory.kt`, `service/EngineGuard.kt`, `service/Analyzer.kt` и `ui/HealthScreen.kt`. Сравнение синхронных замеров и отдельный профиль прогретого EJ. В EngineGuard.fuelPressure уточнён текст о снижении перепада без вывода о составе смеси.
- №17 — новые `service/Lc1Decoder.kt` (Lc1Decoder.read), `service/InnovateLink.kt` (выбор порта и чтение ISP2), `ui/InnovateButton.kt`. Включение из `ui/SensorPanel.kt`, показатели lc1Afr и lc1Lambda в `ui/Metrics.kt`. В `service/EcuService.kt`, `service/UsbDeviceRegistry.kt`, `service/UsbPermissions.kt`, `service/SensorBoxLink.kt` и `flash/FirmwareFlasher.kt` добавлены жизненный цикл, обработка отключения и защита занятого порта. Переводы в `app/src/main/assets/i18n/en.tsv`. Тесты в `app/src/test/java/com/o2z/subidash/light/service/Lc1DecoderTest.kt`.
- №18 — `service/LampNotes.kt`, `service/EcuService.kt`, `ui/LampNotesButton.kt`, `ui/LogSettingsScreens.kt`. Отметки на стоянке в «Настройки → Функции → Тонкая настройка». При потере подтверждения стоянки очищается несохранённый выбор.

### Отправка в GitHub · 01.01.2027, 16:11 (UTC+7)

- `git diff --cached --check` и `git diff --check 6d18b2c HEAD` прошли. Отправка командой `git push --no-follow-tags origin 439b9d727e6800d4e6caa3ab3b46f4c652576f44:refs/heads/subidash-light-upgrade` обновила ветку с `6d18b2c` до `439b9d7`. Команда `git ls-remote --refs origin refs/heads/subidash-light-upgrade` подтвердила SHA. Расхождение локальной и удалённой веток — 0/0. В коммите сохранены `versionName = "0.71"` и `versionCode = 71`. Запущен [GitHub Actions](https://github.com/one-2-z/subidash-light/actions/runs/53117573454).

### Локальная проверка release APK · 01.01.2027, 16:02 (UTC+7)

- В `D:\Progects\subidash` выполнено `$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'`, затем `.\gradlew.bat :app:mergeReleaseResources --rerun :app:packageReleaseResources --rerun :app:assembleRelease --offline --console=plain --no-daemon --no-configuration-cache`. BUILD SUCCESSFUL за 3 мин 36 с, включая `:app:lintVitalRelease`. Остались предупреждения об устаревших API и несовместимости части возможностей с Gradle 10. Предыдущие XML-отчёты JVM и Lint debug сверены, повторного прогона без изменения кода не было.
- Во всех трёх APK через Android SDK Build Tools 36.0.0 проверены `apksigner verify --verbose --print-certs` (v2, один и тот же сертификат Android Debug) и `zipalign -c -P 16 4`. Сертификат отличается от `ci-artifacts/subidash-light-apk/subidash-light-0.66.apk`. Установка поверх сборки с той подписью невозможна без соответствующей подписи.
- `aapt2 dump badging`, `dump resources` и `dump xmltree` для каждого APK подтвердили пакет `com.o2z.subidash.light`, версию 0.71 (71), API 28 и 34, ограничения разрешений хранилища и Bluetooth, `BLUETOOTH_SCAN` с `neverForLocation`, `large_heap=true`, оба адаптивных значка с фоном и пятью размерами переднего плана. В ZIP проверены архитектуры нативных библиотек, профиль запуска, заголовок и контрольная сумма DEX, наличие подсказки об отказе в поиске BLE в DEX и совпадение `assets/i18n/en.tsv` с исходником. `git diff --check` — код 0. Устройство и автомобиль не использовались. Установки, коммита и публикации не было.

| Файл | Байт | SHA-256 |
| --- | ---: | --- |
| `subidash-light-0.71.apk` | 12 014 808 | `C461FA5FF4CBDAE76734F183DC3EE562A19F7D5EFBE677CD42FC930982A297E2` |
| `subidash-light-0.71-arm64-v8a.apk` | 12 010 658 | `C69DCF948B2B3864BB4FD5453232F21A6F8F95E6A18AFB488B35B44208A379E9` |
| `subidash-light-0.71-armeabi-v7a.apk` | 12 010 408 | `3E9857F83FD31F72528FB16B1305AE1F25FA25A7D1419F7DC31570EFB0818B18` |

### Сверка при обновлении документа · 01.01.2027, 15:37 (UTC+7)

- `git status --short --branch -uall` и `git log -1 --format=%h` подтвердили ветку, HEAD и состав изменений из раздела 4. В индексе изменений нет. `git diff --check` завершился с кодом 0.
- Повторно сверены 214 XML-отчётов в `app/build/test-results/testDebugUnitTest/` за 15:33 и `app/build/reports/lint-results-debug.xml` за 15:35. Результаты совпали с итогами последнего прогона. При обновлении документа исходники не менялись, Gradle повторно не запускался.

### Android 9 и новее · проверка 01.01.2027

- На старте было 48 изменённых отслеживаемых файлов. По уже имевшимся отчётам прошёл 1 971 тест в 214 наборах, Lint показал 0 ошибок, 354 предупреждения и 49 подсказок. Прежние цифры по масштабированию ниже относятся к предыдущему этапу.
- Первый прогон после разделения разрешений и переноса XML — `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --continue --offline --console=plain --no-daemon --no-configuration-cache`. Прошли 1 973 теста. Lint показал 358 предупреждений, включая InlinedApi, IconXmlAndPng и ObsoleteSdkInt. После инкрементального переноса Gradle видел XML в merger.xml, но оба адаптивных значка отсутствовали в промежуточном пакете ресурсов. Проверка только по успешному завершению Gradle этого не обнаруживает.
- После удаления старых PNG и пустой папки `values-v26` и уточнения проверки API через `@ChecksSdkIntAtLeast` выполнено `$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'; .\gradlew.bat :app:mergeDebugResources --rerun :app:packageDebugResources --rerun :app:testDebugUnitTest :app:lintDebug --continue --offline --console=plain --no-daemon --no-configuration-cache`. BUILD SUCCESSFUL за 3 мин 7 с. По XML из `app/build/test-results/testDebugUnitTest/` прошли все 1 973 теста в 214 наборах, включая 8 AndroidCompatibilityTest. Нет ошибок, отказов и пропусков. В `app/build/reports/lint-results-debug.xml` 0 ошибок, 342 предупреждения и 49 подсказок. Относительно начала работы устранены 2 ObsoleteSdkInt, 5 IconDuplicates и 5 IconLauncherShape. Нет InlinedApi, IconXmlAndPng, NewApi и ConfigurationScreenWidthHeight. Из оставшихся предупреждений 246 относятся к UseKtx и 54 к ModifierParameter. Gradle предупреждает о несовместимости части устаревших возможностей с версией 10.
- В объединённом манифесте debug подтверждены API 28 и 34, ограничения WRITE_EXTERNAL_STORAGE до 28, READ_EXTERNAL_STORAGE до 32 и BLUETOOTH до 30, а также BLUETOOTH_SCAN с neverForLocation. В `app/build/intermediates/linked_resources_binary_format/debug/processDebugResources/linked-resources-binary-format-debug.ap_` проверены оба XML из `res/mipmap-anydpi-v21/` с элементами adaptive-icon, background и foreground. В объединённых значениях есть `large_heap=true`.
- `git diff --check` — код 0. Отдельно проверены четыре неотслеживаемых файла в `app/src/` и совпадение подсказки с ключом перевода. На устройстве не проверялись диалоги Android, реальная отмена BLE-поиска, работа лаунчера и TLS на магнитоле. APK не собирался, установок, коммитов и публикаций не было.

### Масштабирование 0.71

- В `D:\Progects\subidash` выполнено `$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'`, затем `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --continue --offline --console=plain --no-daemon --no-configuration-cache`. BUILD SUCCESSFUL за 3 мин 49 с. В XML прошли 1 970 тестов в 214 наборах, включая 41 DisplayTest и 12 ScrollCueTest. Нет отказов, ошибок и пропусков. `git diff --check` — код 0.
- По `app/build/reports/lint-results-debug.xml` 0 ошибок, 360 предупреждений вместо 372 и 49 подсказок. Устранены 9 предупреждений ConfigurationScreenWidthHeight в MainActivity, 2 в ScrollCue и 1 в HealthScreen. Подавлений нет. Число сообщений по остальным категориям не изменилось. Gradle по-прежнему сообщает об устаревших возможностях перед переходом на 10.
- Дополнительно в JShell на классах debug проверены 77 сочетаний 11 панелей от 800×480 до 3840×2160 и семи значений масштаба, включая 145 % для проверки ограничения. На «Авто» для всех 11 полная ширина даёт широкую раскладку, половина — компактную. На 1920×720 это 1760 и 880 dp соответственно. На 1024×600 при точной плотности 1024 / 1180 высота равна 691 целому dp, а в исходном примере с округлённой плотностью 0,867 — 692 dp.
- Проверены шесть размеров окна телефона при «Авто» и 145 %. При доступных 1840×1080 после выреза и 420 dpi остаётся 920×540 dp на 145 %. В портретном окне 1080×2400 при 480 dpi выбрана компактная раскладка.
- Все эти проверки относятся к расчётам и статическому анализу. Отрисовку, обрезку надписей, поведение системных отступов на устройстве и реальные переходы в разделённый экран не проверяли. APK, установку, коммит и публикацию не выполняли.

### Проверка кода 0.71 · второй проход

- Перед работой сверены ветка `subidash-light-upgrade`, HEAD `e1edc357cf51fd9b8d77c244d6be2a3bea89a10a` и 14 изменённых файлов первого прохода. Рабочая копия — `D:\Progects\subidash`. Для Gradle задано `$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'`.
- До исправления `.\gradlew.bat :app:testDebugUnitTest --tests '*CsvRecordersTest' --offline --console=plain --no-daemon --no-configuration-cache` — 14 тестов, 5 ожидаемых отказов. Паузу и смену заголовка сопровождало `expected null, but was:<…csv>`. При закрытии двух файлов получено `expected:<[false, true]> but was:<[]>`, при перезапуске эпизода `expected:<[true]> but was:<[]>`, для числа сбросов на паузе `expected:<2> but was:<3>`.
- После исправления `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --continue --offline --console=plain --no-daemon --no-configuration-cache` — BUILD SUCCESSFUL за 3 мин 27 с. По XML в `app/build/test-results/testDebugUnitTest/` прошли 1 965 тестов в 214 наборах, включая 15 CsvRecordersTest и 7 LogDirsTest. Ошибок и пропусков нет. `git diff --check` — код 0.
- `app/build/reports/lint-results-debug.html` — 0 ошибок, 372 предупреждения, 49 подсказок (было 56). Устранены семь AutoboxingStateCreation. Из предупреждений 246 — UseKtx, 54 — ModifierParameter. Gradle сообщает об использовании устаревших возможностей перед переходом на 10.
- Проверка ограничена JVM и статическим анализом. Ошибки накопителя моделировались в тестах. На устройстве не измерялись утечки памяти, скорость и поведение интерфейса. APK, установка, коммит, push и публикация не выполнялись.

### Проверка кода 0.71 · первый проход

- До исправлений `.\gradlew.bat :app:testDebugUnitTest --tests '*CsvRecordersTest' --tests '*OilHistoryTest' --tests '*Round1Test' --offline --console=plain --no-daemon --no-configuration-cache` — 35 тестов, 4 ожидаемых отказа. Два AssertionError при потере связи и падении давления ровно на 20 %, IOException и SecurityException при открытии основного CSV.
- После изменений `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --continue --offline --console=plain --no-daemon --no-configuration-cache` — BUILD SUCCESSFUL за 3 мин 58 с. В `app/build/test-results/testDebugUnitTest/` 1 959 тестов в 214 наборах, ошибок и пропусков нет. Сверен `git diff --check`, код возврата 0.
- `app/build/reports/lint-results-debug.html` — нет ошибок, 372 предупреждения и 56 подсказок. В предыдущем отчёте было 379 предупреждений и 56 подсказок. Все 5 сообщений `FrequentlyChangingValue` по прокрутке устранены. Сохраняются, в частности, рекомендации UseKtx и предупреждения StaticFieldLeak, их нужно проверять по контексту.
- Проверки ограничены JVM и статическим анализом. Скорость, расход памяти, поведение на головном устройстве, реальный отказ накопителя и связь с автомобилем не измерялись. APK после исправлений не собирался, установка, коммит и публикация не выполнялись.

### Исторические результаты этапов 20–22 без модуля прошивок ЭБУ

- На этапе 20 прошли 14 целевых тестов и `git diff --check`. Подробности в `docs/light-after-071.md`.
- На этапе 21 из рабочей копии с настроенным ANDROID_HOME один раз выполнено `gradlew.bat :app:testDebugUnitTest --offline --console=plain --no-daemon --no-configuration-cache`. За 1 мин 3 с прошли 1 954 теста в 214 наборах без ошибок и пропусков.
- На этапе 22 успешно выполнено `gradlew.bat :app:assembleRelease --offline --console=plain --no-daemon --no-configuration-cache`. Универсальный APK — `app/build/outputs/apk/release/subidash-light-0.71.apk`. В той же папке варианты arm64-v8a и armeabi-v7a. Отдельно Lint не запускался.
- Подпись универсального APK проверена. Это сертификат Android Debug, отличный от подписи локального CI APK 0.66. Для установки поверх версии с той подписью потребуется соответствующий ключ. Не удалять установленное приложение ради замены подписи.
- Установка APK, внешний вид на устройстве, автомобиль и физический LC-1 не проверялись.

- Следующая проверка на устройстве возможна только по отдельному разрешению владельца. На Android 9–11 при отказе в геолокации проверить доступность сопряжённого CAN-адаптера. На Android 12+ проверить доступ к списку с BLUETOOTH_CONNECT, запуск и отмену поиска, повторный вход и оба вида значка. Для масштаба проверить 800×480, полное и разделённое окно на 1920×720 и телефон с вырезом при 145 %, доступность меню и прокрутки, подписи диагностики при увеличенном тексте.
- Поддержан только один LC-1 с терминатором, отдельным USB–RS-232 и пакетами B2 82. Выбор на экране «Датчики → LC-1 USB» только вручную. Для USB-ЭБУ сначала нужен установленный контакт с ним. Адаптер не выбирается повторно после отсоединения. Штатный AFR и CSV не заменяются. Примеры пакетов и источники в плане. Данные проверялись программно, без физического контроллера.

</details>

</details>

</details>

</details>

</details>

</details>

</details>
