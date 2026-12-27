# ActiveOBD 3.8.6 — каталог возможностей и признаков поддержки

Дата: 2026-12-27  
Назначение: отдельно собрать найденные ActiveOBD сведения о возможностях ECU/других модулей: флаги, списки поддерживаемых функций, Mode44, потоковый режим и связанные структуры. Это каталог того, что приложение хранит и получает, а не готовая универсальная таблица «этот ROM поддерживает эти PID».

Машиночитаемая версия: `docs/activeobd-catalog-export-2026-12-26/vehicle-capability-catalog.json`.

## 1. Что найдено

| Семейство | Что содержит | Что подтверждено |
|---|---|---|
| `PIDFlags` и расширенные флаги | Булевы списки для ECU/CVT/TPMS/VDC и зеркальных PID | Парсер и размеры списков восстановлены; источник большинства полей и связь с конкретными PID не установлены |
| `ECUFlags` | Отдельный список/строковое поле | Источник входной строки частично прослежен; преобразование в значения не расшифровано |
| `Mode44` | 28 именованных записей с `Supported` и `Hint` | Назначение и сохранение результата в C59 подтверждены; смысл Hint и связь с SSM2 неизвестны |
| `ECUStream`, `TCUSSMAuth` | Признаки режима потокового чтения/авторизации | Поля и enum-подобные значения найдены; точное соответствие значений конкретным полям неизвестно |
| `TCUStream` | Строковое поле | Начальное пустое значение и копирование подтверждены; изменение до чтения неизвестно |
| C59 nested Map | 28 callback-ключей, включая 27 строковых | Построение Map и имена ключей подтверждены; значения callback и их смысл неизвестны |

## 2. Флаги PID

ActiveOBD использует общий преобразователь `0x3FCE34`: каждый символ входной строки превращается в отдельный Boolean. Только символ `1` даёт `true`; любой другой символ — `false`. Это **не** разбор шестнадцатеричной строки в биты и не побайтовое декодирование.

| Поле | C59 offset | Размер списка | Источник / потребитель |
|---|---:|---:|---|
| `ECUFlags` | `0x1F` | Не установлен | Отдельный `Jy / List<int>` путь; входная строка связана с CVT-labelled C67 response, преобразование неизвестно |
| `CVTFlags` | `0x23` | 128 | Producer UNKNOWN; связь с SSM2 UNKNOWN |
| `PIDFlags` | `0x27` | 1 408 | Producer UNKNOWN; preflight читает поле, но индексирование по SSM2 PID не найдено |
| `ECUExtPIDFlags` | `0x2B` | 1 408 | Producer и связь с SSM2 UNKNOWN |
| `CVTExtPIDFlags` | `0x2F` | 1 408 | Producer и связь с SSM2 UNKNOWN |
| `TPMSExtPIDFlags` | `0x33` | 128 | Обнаружено чтение отдельного входного `C5A+0x33`; запись в C59 не доказана |
| `VDCExtPIDFlags` | `0x37` | 128 | Producer UNKNOWN; preflight читает поле, связь с SSM2 UNKNOWN |
| `ECUMirrorPIDFlags` | `0x3B` | 128 | Producer и связь с SSM2 UNKNOWN |

Для одного сохранённого профиля `6202154007` строка `PIDFlags` имела 128 символов: только первый символ был `1`; после преобразования true был только индекс 0, остальные позиции, включая дополненные до 1 408, false. Это характеристика одного образца, не правило для других ROM.

## 3. Mode44 — образец поддерживаемых функций

В сохранённом runtime JSON есть 28 записей: 14 с `Supported=true` и 14 с `Supported=false`. Значения ниже сохранены как есть.

| Ключ | Supported | Hint | Ключ | Supported | Hint |
|---|---:|---:|---|---:|---:|
| OilTemp | Да | 4 | CoolantTemp | Да | 6 |
| CVTTemp | Да | 2 | CVTRatio | Нет | 0 |
| AWD | Да | 2 | AWDActCur | Нет | 0 |
| BattVolt | Да | 4 | IAM | Да | 2 |
| LockUp | Да | 2 | Alternator | Да | 3 |
| Accelerator | Да | 4 | EGR | Нет | 0 |
| MAF | Да | 4 | IntakeTemp | Да | 4 |
| Cruise | Да | 3 | CVTFDeter | Нет | 0 |
| TMPSFL | Нет | 0 | TMPSFR | Нет | 0 |
| TMPSRR | Нет | 0 | TMPSRL | Нет | 0 |
| VDCFR | Нет | 0 | VDCFL | Нет | 0 |
| VDCRR | Нет | 0 | VDCRL | Нет | 0 |
| CVTPrimRev | Нет | 0 | CVTSecRev | Нет | 0 |
| CVTTurbRev | Да | 2 | CVTFWSpeed | Да | 2 |

**Важно:** это один сохранённый профиль с тестового Samsung Galaxy S21, связанный с ROM `6202154007`. Он не доказывает поддержку на всех ROM. Значение `Hint` пока не расшифровано. Названия вроде `CVTTemp` или `CVTTurbRev` сами по себе не доказывают наличие CVT или физическую роль отвечающего блока.

## 4. Потоковый режим и авторизация

| Поле | C59 offset | Найденные значения / путь | Статус |
|---|---:|---|---|
| `TCUSSMAuth` | `0x67` | Связан с enum `Uz`: `STREAM_NONE`, `STREAM_MULTI_PID`, `STREAM_SINGLE_PID`; результат async helper записывается в C59 | Присваивание подтверждено, смысл конкретного значения для поля UNKNOWN |
| `ECUStream` | `0x6B` | Те же enum-значения `Uz`; отдельный async helper | Присваивание подтверждено, смысл конкретного значения для поля UNKNOWN |
| `TCUStream` | `0x07` | Nullable String; запрос инициализируется пустой строкой, затем копируется в C59 | Начальное значение и копирование подтверждены; возможное изменение до чтения UNKNOWN |

Найден также enum `Sz`: `FAILURE_NONE`, `FAILURE_ALIVE`, `FAILURE_LEVEL3`, `FAILURE_AUTH_SEED`, `FAILURE_SERVICE_SEED_KEY`, `FAILURE_AUTH_KEY`, `WARNING_ZERO_KEY`. Его точное сопоставление с `Mode44.Supported` или `Mode44.Hint` не доказано.

## 5. Вложенная карта возможностей

В C59 по смещению `0x3F` строится Map через callback-путь `0x5CA75C → 0x5CB49C → 0x3F8C34/0x3F8C74`. Есть 28 callback-ключей: один служебный нестроковый `_dzd` и 27 строковых. Среди строковых имён — `OilTemp`, `CoolantTemp`, `CVTTemp`, `AWD`, `BattVolt`, `IAM`, `MAF`, `Cruise`, TPMS/VDC-колёса и CVT-related имена.

Шесть строк (`Accelerator`, `Alternator`, `EGR`, `MAF`, `IAM`, `Cruise`) совпадают с названиями/алиасами SSM2 каталога. Это только совпадение имён: callback values неизвестны, адреса и ссылки на конкретные SSM2 descriptors не передаются доказанным путём.

## 6. Что это говорит о реальной поддержке PID

Пока нельзя считать эти структуры готовым фильтром поддерживаемых параметров:

1. Прямая цепочка `C59.PIDFlags → конкретная запись из 164 SSM2 descriptors → выбранный A8 address` не найдена.
2. Путь формирования списка адресов A8 и восстановленные C59 capability structures остаются разными data paths.
3. Сравнение координат `bytenr/bitnr` с RomRaider AA selector даёт совпадение для 162 из 164 descriptors, но оно построено на AA-векторах и RomRaider rule. Оно **не доказывает**, что ActiveOBD `PIDFlags` получен из тех же байтов или используется тем же способом.
4. Успешный E8-ответ на пакет адресов не доказывает поддержку каждого адреса в пакете.
5. Значения Mode44 подтверждены для одного snapshot; переносить их на другие ROM нельзя.

Практически этот каталог разделяет три вещи: **что ActiveOBD хранит**, **что реально наблюдалось в одном профиле**, и **что пока не связано с выбором PID**. Он не меняет polling, декодеры или выбор ECU/TCU endpoint.

## 7. Исходные материалы

- `docs/activeobd-catalog-export-2026-12-26/static-capability-descriptors-export.json`
- `docs/activeobd-catalog-export-2026-12-26/mode44-capability-records.json`
- `docs/activeobd-catalog-export-2026-12-26/c59-nested-map-key-inventory.json`
- `docs/activeobd-catalog-export-2026-12-26/capability-metadata-vs-ssm2-audit.md`
- `docs/activeobd-catalog-export-2026-12-26/static-capability-descriptors-evidence.md`
- `docs/activeobd-catalog-export-2026-12-26/remaining-ui-capability-metadata-families.md`

Подробный разбор producer/consumer границ и доказательств остаётся в исходных материалах; новый каталог — удобная сводка, а не замена этим отчётам.
