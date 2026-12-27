# ActiveOBD 3.8.6 — полный инвентарь найденных каталогов

Дата сводки: 2026-12-27. Назначение: собрать в одном месте все найденные наборы данных ActiveOBD 3.8.6, не объединяя разные пространства идентификаторов и не делая выводов об их применимости.

## Найденные семейства

| Семейство | Записей | Что содержит | Статус и границы |
|---|---:|---|---|
| Subaru SSM2 Info Item | 164 | title/alias, exportable, type/unit/precision, ecuReg, rsize, bytenr, bitnr, formula | Полный извлечённый embedded JSON; 164 уникальных ecuReg. Не означает поддержку всех записей каждым ROM. |
| Subaru SSM4 Info Item | 86 | title/alias, exportable, type/unit/precision, psize, mirror или ext, formula | Отдельный embedded JSON; ключи разрежены (0..300), 21 mirror и 65 ext. Не объединять с SSM2 по числовым ключам. |
| Generic OBD/CVT descriptor initializer | 45 | ID, allocation site, min/max, formula, label/description, unit metadata | Отдельный generic OBD/CVT набор. Не считать ID доказанным PID/DID или wire address. |
| Sensor/parameter metadata catalog | 45 | catalog_id, label, description, min/max, formula, unit, symbol, PID/service candidates | Самостоятельная более ранняя выгрузка. Кандидатные PID/service поля не доказывают сериализацию или wire mapping. Не склеивать с 45-row initializer только по числу строк. |
| AA builder allocations | 52 | allocation site, formula, raw byte/bit indexes, names, unit enum | Отдельный набор builder allocations. Первые 45 совпадают с generic OBD initializer по allocation site; оставшиеся 7 не являются дополнительными SSM2 descriptors. Не считать отдельным pollable catalog. |
| Vehicle identity catalog | 9 identity fields + 7 context fields | ECUID/ECUSYSID, TCUID/TCUSYSID, TPMS/VDC fields, CapsVer and adapter/app metadata | Схема полей и sample values одной сессии; имя поля/ELM header не доказывает физическую роль модуля. |
| Vehicle capability catalog | 8 flag fields + 28 Mode44 sample keys + 28 nested-map callback keys | Capability parser schema, flag conversion, Mode44 shape and separate C59 nested Map | Producer/meaning of multiple flags and Mode44 Hint remain UNKNOWN; no direct SSM2 applicability map. |
| Communication protocol catalog | 3 diagnostic protocol families + transport/adapter/interface groups | SSM2/SSM4/generic OBD, K-Line/CAN-ISO-TP, OpenPort/USB KKL/ELM327, USB/SPP links | Separates diagnostic protocol, physical transport, adapter and phone link; no inferred SSM2/SSM4 implementation. |
| Internal enum catalog | 15 families / 62 values | OBD protocols/modes, FETCH/STREAM, profiles, SSM library/user, client/cache, diagnostic operation, connectivity and auth-failure enums | Snapshot metadata with confirmed names/ordinals. Ordinals are not wire values; presence does not prove engine support or user-facing feature. |
| DTC workflow inventory | 2 service-0x19 request-object builds + 2 service-0x22 builder inputs | DTC operation labels, UI strings, static request-builder arguments and clear callback | Workflow-level static evidence only; exact request bytes and physical TX are UNKNOWN. Not an ECU Learning catalog. |
| Runtime profile / feature-map sample | 216 keys (70 `"true"`, 146 `"false"`) | `profile.json` and `iismc.json` captured alongside the S21 capability file | One vehicle/session sample; numeric key meanings UNKNOWN; values are JSON strings. |
| BLE/GATT transport schema | 31 messages / 72 fields | Packaged protobuf API for scan/connect/discovery/read/write/notify/MTU/RSSI | Generic BLE transport only; no OBD/SSM frames or fixed Subaru UUID mapping. |
| Session initialization catalog | 5 internal operations + 15 startup callsites + 4 service-0x22 builds | Internal init IDs/timeouts, capability validation, request-builder inputs and runtime ELM bootstrap | Static and runtime evidence kept separate; internal IDs are not wire values and startup callsites are branch-dependent. |
| Dynamic availability-list schema | 2 runtime GrowableLists | ObdServiceIsolate +0x4B/+0x4F, callback/filter and resolver structure | +0x4F uses SSM2 record-index keys 1..164, not ecuReg; per-session list contents are not preserved. |
| Learning-related scalar index | 40 derived records (31 SSM2 + 9 SSM4) | Individual descriptors selected by Learning/Ignition/Knock title text | Derived index only; no Learning Tables matrix, shared RAM base or axes established. |

## Дубликаты и перекрёстные таблицы

- `activeobd-obd-info-item-catalog-2026-12-21.json` — это та же 164-записная SSM2 таблица: SHA-256 совпадает с `activeobd_ssm2_catalog_3_8_6.json` (`20981D6C8A0B9F847972AE186B2A2B7224D0AB5BA7E9CDB822050005820C2214`). Отдельную копию не создавали.
- `activeobd_ssm2_ssm4_alias_crosswalk.tsv` содержит 86 строк для ручного сопоставления. В 43 строках есть точное нормализованное совпадение alias с SSM2 (41 уникальный alias); это candidate cross-reference, а не доказанный runtime join.
- SSM2 record index, SSM2 ecuReg, SSM4 record key, SSM4 mirror/ext и generic catalog_id — разные пространства идентификаторов.

## Дополнительные capability-данные (не каталоги параметров)

- `mode44-capability-records.json/.csv`: 28 записей из одного runtime snapshot (14 supported, 14 unsupported); это данные конкретной сессии, не универсальная карта.
- `c59-nested-map-key-inventory.json/.csv`: 28 статически найденных ключей callback Map; значения/смысл callback не восстановлены.
- `static-capability-descriptors-export.json`: схема полей capability-модели, преобразования и enum-инвентарь; не готовая per-ROM PID bitmap.
- `obdConnectionCaps.json` из тестового S21 — snapshot для ECUID `6202154007`, не шаблон для других автомобилей.
- `ssm2-live-evidence-row-matrix-2026-12-27.csv` — матрица наблюдений по конкретным capture; это evidence matrix, а не новый каталог.

## Важное исправление прежнего инвентаря SSM4

`ssm4-catalog-inventory.md` от 2026-12-27 утверждает, что в дереве `activeobd_3.8.6_recovered` не найдено SSM4 telemetry catalog. Это верно только для перечисленного в нём ограниченного дерева. В более ранней исследовательской базе `ReverseAOBD/evidence` уже находится воспроизводимо извлечённый второй embedded PP payload ActiveOBD 3.8.6: 86 SSM4 records. Его исходная реконструкция — `obd-info-item-catalog-reconstruction-2026-12-21.md`, разделы 55–91. Поэтому глобальный вывод «SSM4 каталог не извлечён» неверен; SSM4 каталог найден и включён в этот пакет.

## Файлы пакета

- `activeobd_ssm2_catalog_3_8_6.json/.csv` — исходная SSM2 JSON и плоская CSV-выгрузка.
- `activeobd_ssm2_info_item_catalog_164.tsv` — полная табличная выгрузка SSM2 с `record_json`.
- `activeobd_ssm4_catalog_3_8_6.json` — исходная SSM4 JSON.
- `activeobd_ssm4_info_item_catalog_86.tsv` — полная табличная выгрузка SSM4 с `record_json`.
- `activeobd_sensor_catalog_45.tsv` — отдельный 45-row sensor/parameter metadata catalog.
- `activeobd_generic_obd_catalog_3_8_6.json/.csv` — generic OBD/CVT initializer.
- `activeobd_aa_catalog_3_8_6.json/.csv` — AA builder allocations.
- `activeobd_ssm2_ssm4_alias_crosswalk.tsv` — candidate cross-reference.
- `mode44-capability-records.*`, `c59-nested-map-key-inventory.*`, `static-capability-descriptors-export.json` — capability metadata.
- `vehicle-communication-protocol-catalog.json` и `docs/activeobd-communication-protocol-catalog-2026-12-27.md` — отдельная карта диагностических протоколов, физических транспортов, адаптеров и подтверждающих capture.
- `activeobd-enum-catalog-3_8_6.json` и `docs/activeobd-enum-catalog-2026-12-27.md` — 15 самостоятельных enum family, 62 внутренних значения; ordinal не является wire value.
- `activeobd-dtc-workflow-catalog-3_8_6.json` и `docs/activeobd-dtc-workflow-catalog-2026-12-27.md` — статическая карта DTC read/clear workflow и аргументов построения запросов; точные wire bytes не подтверждены.
- `activeobd-runtime-profile-sample-6202154007.json` и `docs/activeobd-runtime-profile-catalog-2026-12-27.md` — отдельный sample profile + 216-key string-valued feature map; не универсальный шаблон.
- `activeobd-ble-transport-schema.proto/.json` и `docs/activeobd-ble-transport-schema-2026-12-27.md` — полный generic BLE/GATT protobuf schema export.
- `activeobd-session-initialization-catalog-3_8_6.json` и `docs/activeobd-session-initialization-catalog-2026-12-27.md` — карта внутренней инициализации, capability setup и наблюдавшегося ELM bootstrap.
- `activeobd-dynamic-availability-list-schema-3_8_6.json` и `docs/activeobd-dynamic-availability-list-catalog-2026-12-27.md` — схема двух динамических runtime availability lists; их ключи не приравниваются к PID/ecuReg.
- `activeobd-learning-related-scalar-index-3_8_6.json` и `docs/activeobd-learning-related-scalar-index-2026-12-27.md` — производный индекс 40 learning/ignition/knock-related scalar descriptors из SSM2 и SSM4.

## Происхождение

Основные первичные выгрузки: `D:\Progects\REA\rea-work\ReverseAOBD\evidence\` и копии, ранее размещённые в `D:\Progects\SubidashLAB\GPT\app\src\main\assets\activeobd\`. SSM2/SSM4 reconstruction report и sensor audit скопированы рядом с экспортами. Все добавленные TSV сохранены byte-for-byte из исследовательских assets; SHA-256 перечислены в `catalogs-complete-manifest-2026-12-27.json`.

## Что намеренно не объявлено каталогом

- `I_catalog_records.txt` (113 name→formula proximity hits) и `strings_categorized.json` — эвристические mining/index outputs, не доказанная sensor→formula или PID mapping. Не переносить в authoritative catalog.
- DTC code definitions и полный DTC decoder/record schema не извлечены. Есть только внутренние operation labels и частичная карта DTC read/clear workflow.
- Полноценные Learning Tables не обнаружены: нет подтверждённых table base/length, осей, matrix geometry или decoder. Выделен только индекс отдельных SSM2/SSM4 scalar records с learning/ignition/knock-related названиями.
- Отдельный SSM3 parameter catalog или SSM3-attributable execution path не подтверждён.
- Runtime availability lists B70 `+0x4B/+0x4F` описаны на уровне структуры и callback; `+0x4F` использует SSM2 record-index keys 1..164, но фактический набор элементов конкретной сессии не сохранён.
- В APK recovery layers не найден дополнительный скрытый параметрический каталог во Flutter assets; повторные apktool слои содержат копии одних и тех же ресурсов, а не независимые источники.

**Это инвентаризация данных, а не утверждение, что все записи доступны на любом Subaru или что все наборы используют один протокол. Применение каталогов будет определяться отдельно.**
