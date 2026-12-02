# Сборка прошивки SensorBox для ESP32-C3 SuperMini в Docker (для бота-сборщика)

Что собирается: `sensorbox.ino`, плата **ESP32-C3 SuperMini**, образ `bin/sensorbox-esp32c3.bin`. Образ ESP32-S3 и AVR **не пересобираются**
(в скетче для них ничего не менялось). Код не правится: при ошибке нужно вернуть строки с `error:` и последние 40 строк вывода.

Всё делается на dv6, Docker-демон тот же, что для сборки приложения. **Не использовать bind-mount** (`-v /путь:/work`): демон его не видит.
Исходники передаются потоком `tar` в контейнер, готовый файл забирается через `docker cp`. Том `subidash-gradle9` не трогать.

## 0. Что лежит в архиве

Архив `sensorbox-c3-0.5-src.zip` (распаковать, например, в `~/sbx`):

```
sensorbox/                 папка скетча (имя должно остаться sensorbox: arduino-cli требует, чтобы оно совпало с sensorbox.ino)
  sensorbox.ino
  build-bin.sh
  bin/sensorbox-esp32s3.bin, bin/sensorbox-esp32c3.bin (старый, будет заменён), bin/manifest.json
Dockerfile.sensorbox
BUILD_SENSORBOX_ESP32C3.md   этот файл
```

Сверить хеш архива с тем, что назвал пользователь, до распаковки: `sha256sum sensorbox-c3-0.5-src.zip`.

## 1. Образ (один раз; повторять только при смене Dockerfile)

```sh
cd ~/sbx
docker build -f Dockerfile.sensorbox -t sensorbox-c3-build .
docker run --rm sensorbox-c3-build arduino-cli version      # должно быть 1.6.0
```

Если ссылка на arduino-cli отвечает 404, прислать вывод: версию не менять без согласования.

## 2. Сборка C3 (том sensorbox-esp32-core хранит ядро esp32:esp32@3.3.10, первый раз качает около 500 МБ)

```sh
cd ~/sbx
docker rm -f sbx-c3 2>/dev/null
tar -cf - sensorbox | docker run -i --name sbx-c3 -v sensorbox-esp32-core:/cache sensorbox-c3-build \
  sh -c 'tar -xf - -C /work && cd /work/sensorbox && sh build-bin.sh esp32c3'
echo "exit=$?"
```

Ожидается: `exit=0` и в конце одна JSON-строка с обоими файлами в `files`. Если `exit` не 0: вернуть вывод и остановиться.

## 3. Забрать результат

```sh
rm -rf out && mkdir out
docker cp sbx-c3:/work/sensorbox/bin ./out/bin
docker rm sbx-c3
ls -l out/bin
sha256sum out/bin/*.bin
cat out/bin/manifest.json
```

## 4. Проверки (все обязательны, результаты вернуть пользователю)

1. `sensorbox-esp32s3.bin` в `out/bin` совпадает с исходным: sha256 `ca7385a17b6112f13a5cbbbc3231db05e1799fb4c4b872d743fa3ebec8da6f36`, 454656 байт.
2. `sensorbox-esp32c3.bin`: размер кратен 4096, не больше 1 310 720 байт. Байты 12 и 13 образа: `05 00` (код чипа ESP32-C3):
   `xxd -s 12 -l 2 out/bin/sensorbox-esp32c3.bin` должен показать `0500`. Первый байт `e9`: `xxd -l 1 out/bin/sensorbox-esp32c3.bin`.
3. В `manifest.json`: `core` = `esp32:esp32@3.3.10`, у `esp32c3` sha256 и bytes равны фактическим (`sha256sum`, `wc -c`), у `esp32s3` прежние.
4. Строка `ino_sha256` в манифесте равна `sha256sum sensorbox/sensorbox.ino`.
5. Контроль, что скетч для S3 по-прежнему собирается (только компиляция, файл НЕ копировать):
   ```sh
   tar -cf - sensorbox | docker run -i --rm -v sensorbox-esp32-core:/cache sensorbox-c3-build \
     sh -c 'tar -xf - -C /work && cd /work/sensorbox && arduino-cli compile --fqbn "esp32:esp32:esp32s3:USBMode=hwcdc,CDCOnBoot=cdc,FlashSize=4M,PartitionScheme=default,PSRAM=disabled" --output-dir /tmp/s3 . && ls -l /tmp/s3/*.merged.bin'
   ```
   Нужно: компиляция без ошибок. Хеш этого файла может отличаться от `bin/sensorbox-esp32s3.bin` (метки времени в сборке): это не ошибка.
6. Предупреждения компилятора про `sensorbox.ino` (не про библиотеки ядра): прислать список, если они есть.

## 5. Что вернуть пользователю

- `sensorbox-esp32c3.bin` (и новый `manifest.json`), их SHA-256 и размеры;
- результаты пунктов 4.1–4.6;
- вывод, если что-то не сошлось. Файлы в проект пользователя бот не копирует: это делаю я после проверки.

## Если что-то пошло не так

- `Platform 'esp32:esp32@3.3.10' not found`: нет интернета у контейнера или том пустой. Повторить пункт 2; при повторе вернуть вывод `arduino-cli core install`.
- `Sketch name must match folder`: папка не называется `sensorbox`.
- `driver/twai.h: No such file`: сборка пошла не для ESP32-C3. Вернуть полный вывод, ничего не менять.
