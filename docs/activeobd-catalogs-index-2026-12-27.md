# ActiveOBD 3.8.6 — каталог данных и навигация

**Полный пакет:** `docs/activeobd-catalog-export-2026-12-26/`  
**Подробный инвентарь:** `docs/activeobd-catalog-export-2026-12-26/CATALOGS_COMPLETE_2026-12-27.md`  
**Manifest и SHA-256:** `docs/activeobd-catalog-export-2026-12-26/catalogs-complete-manifest-2026-12-27.json`

Этот индекс — точка входа в собранные материалы ActiveOBD 3.8.6. Исходные каталоги, производные индексы, runtime snapshots и статические схемы перечислены отдельно; их пространства идентификаторов и происхождение не смешиваются.

## 1. Основные каталоги параметров

| Набор | Записей | Файл |
|---|---:|---|
| Subaru SSM2 Info Item | 164 | `activeobd_ssm2_catalog_3_8_6.json` / `.csv` / `activeobd_ssm2_info_item_catalog_164.tsv` |
| Subaru SSM4 Info Item | 86 | `activeobd_ssm4_catalog_3_8_6.json` / `activeobd_ssm4_info_item_catalog_86.tsv` |
| Generic OBD/CVT initializer | 45 | `activeobd_generic_obd_catalog_3_8_6.json` / `.csv` |
| Sensor/parameter metadata | 45 | `activeobd_sensor_catalog_45.tsv` |
| AA builder allocations | 52 | `activeobd_aa_catalog_3_8_6.json` / `.csv` |

Эти пять наборов не суммируются в одну таблицу: часть из них пересекается по allocation site или представляет разные слои данных.

## 2. Идентификация и возможности автомобиля

- Vehicle Identity: `docs/activeobd-vehicle-identity-catalog-2026-12-27.md`, `vehicle-identity-catalog.json`.
- Vehicle Capabilities: `docs/activeobd-capability-catalog-2026-12-27.md`, `vehicle-capability-catalog.json`, `static-capability-descriptors-export.json`.
- Runtime profile / feature map sample: `docs/activeobd-runtime-profile-catalog-2026-12-27.md`, `activeobd-runtime-profile-sample-6202154007.json` (216 numeric keys; значения строковые).
- Internal enums: `docs/activeobd-enum-catalog-2026-12-27.md`, `activeobd-enum-catalog-3_8_6.json` (15 families / 62 values).
- Dynamic availability lists: `docs/activeobd-dynamic-availability-list-catalog-2026-12-27.md`, `activeobd-dynamic-availability-list-schema-3_8_6.json`.

## 3. Связь, протоколы и инициализация

- Communication protocols, transports and adapters: `docs/activeobd-communication-protocol-catalog-2026-12-27.md`, `vehicle-communication-protocol-catalog.json`.
- BLE/GATT plugin schema: `docs/activeobd-ble-transport-schema-2026-12-27.md`, `activeobd-ble-transport-schema.proto` и `.json` (31 message / 72 fields).
- Session initialization and ELM bootstrap: `docs/activeobd-session-initialization-catalog-2026-12-27.md`, `activeobd-session-initialization-catalog-3_8_6.json`.
- DTC read/clear workflow: `docs/activeobd-dtc-workflow-catalog-2026-12-27.md`, `activeobd-dtc-workflow-catalog-3_8_6.json`.

## 4. Производные индексы и подтверждающие материалы

- Learning/Ignition/Knock scalar index: `docs/activeobd-learning-related-scalar-index-2026-12-27.md`, `activeobd-learning-related-scalar-index-3_8_6.json` (40 отдельных SSM2/SSM4 descriptors; не Learning Tables).
- Capability и A8/E8 dataflow audits: `capability-metadata-vs-ssm2-audit.md`, `capability-gate-to-ssm2-dataflow-2026-12-27.md`, `a8-address-list-builder-dataflow-2026-12-27.md`, `e8-request-consumer-dataflow-2026-12-27.md`.
- Raw E8/formula and protocol evidence: `raw-e8-formula-validation-2026-12-27.md`, `raw-protocol-evidence-a8-e8-inventory-2026-12-27.md`.
- Vehicle/capture evidence matrix: `ssm2-live-evidence-row-matrix-2026-12-27.csv` and related errata/audit files.
- CAN ISO-TP follow-up: `docs/activeobd-catalog-export-2026-12-26/can-isotp-a8-00-reassembly-11-logs-2026-12-27.md` (11 logs; 24 unique positive 52421A exchanges, 47 unique positive 620215 exchanges; raw-AA identity kept distinct from app-header-only evidence).

## 5. Что остаётся неизвестным

- Per-ROM applicability bridge от capability flags/Mode44 до каждого SSM2 descriptor и выбранного A8 address list.
- Значения callback-ответов C59 nested Map и фактический состав availability lists конкретной сессии.
- Полный DTC code decoder/schema и подтверждённая сериализация DTC запросов.
- Полноценные Learning Tables: RAM base/length, axes, matrix layout и decoder.
- Полный SSM4 live session/auth/wire path и отдельный SSM3 catalog/execution path.

## 6. Правила использования пакета

1. Сохранять CONFIRMED / INFERRED / UNKNOWN и provenance каждого источника.
2. Не смешивать SSM2 record index, `ecuReg`, SSM4 `mirror/ext`, generic `catalog_id` и внутренние enum ordinals.
3. Не трактовать runtime sample одного автомобиля как универсальную карту возможностей.
4. Не превращать статические строки, builder arguments или внутренние operation IDs в доказанные wire bytes.
5. Пакет является инвентаризацией и исследовательской базой; он сам по себе не разрешает расширение polling или изменение логики приложения.
