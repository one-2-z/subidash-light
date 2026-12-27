# ActiveOBD 3.8.6 — каталог enum и внутренних режимов

Дата: 2026-12-27. Источник: ARM32 `libapp.so` из ActiveOBD 3.8.6, подтверждённый SHA-256 `e58f58940b7df5e5c7ae73173f594074272a836444c5f2d4c8eed6782d2fb4bc`; live Jadart snapshot `fr.instances` и `fr.arrays`, перепроверка 2026-12-21.

Полная структурированная выгрузка: `docs/activeobd-catalog-export-2026-12-26/activeobd-enum-catalog-3_8_6.json`.

## Найденные семейства

| Семейство | Значений | Что известно |
|---|---:|---|
| `OBD_PROTOCOL` | 11 | Перечень протоколов адаптера; подтверждены enum, порядок и связь выбора в UI с enum instance. Реальные protocol engines не доказаны. |
| `OBD_MODE` | 6 | Generic и пять SSM-режимов. Нет найденного immutable values array; связь с ROM/транспортом неизвестна. |
| `FETCH_MODE` | 9 | INVALID и FETCH_MODE1..8; enum array подтверждён, назначение режимов по wire неизвестно. |
| `STREAM_MODE` | 3 | NONE, MULTI_PID, SINGLE_PID; enum array подтверждён. |
| `PROFILE_OBD` | 2 | GENERIC и SUBARU; enum array подтверждён. |
| `SSM_LIBRARY_A/B/C` | 2 × 3 | Три самостоятельных enum family с SSM2LIB/SSM4LIB. Не объединять. |
| `SSM_LIBRARY_USER` | 2 | MONITOR_BLOC и LOGGING_BLOC. |
| `OBD_CLIENT_USER` | 3 | GAUGEVIEWBLOC, GRAPHVIEWBLOC, ANALYTICSBLOC. |
| `OBD_EXTPID_CACHE` | 2 | ECU и CVT cache selectors. |
| `OBD_REG_CACHE` | 1 | ECU register cache selector. |
| `SSM_OPERATION` | 5 | READY, SET_INFO_ITEM_LIST, SET_SSMLIB_FETCHING, READ_TROUBLE_CODES, CLEAR_TROUBLE_CODES. |
| `CONNECTIVITY_TYPE` | 5 | UNSET, WIFI, BLE, BT_RFCOMM, MFI. Enum branch ordinals recovered; downstream writer mapping has a conflict. |
| `SSM_AUTH_FAILURE` (`Sz`) | 7 | FAILURE_NONE, FAILURE_ALIVE, FAILURE_LEVEL3, FAILURE_AUTH_SEED, FAILURE_SERVICE_SEED_KEY, FAILURE_AUTH_KEY, WARNING_ZERO_KEY. Связь с конкретными полями Mode44 не доказана. |

Итого: **15 самостоятельных enum family, 62 enum values**. Три SSM library family посчитаны раздельно.

Отдельно сохранены строковые/частичные семейства, для которых нет достаточного подтверждения полного enum instance map: `DTC_TYPE` (четыре строковых anchor) и `UNIT_SYSTEM_VALUE_TYPE` (четыре подтверждённых индекса из шести; см. JSON).

## Важные границы

- Ordinal — внутренний индекс enum, а не CAN ID, PID, DID или байт команды.
- Наличие `OBD_PROTOCOL_*` не означает, что приложение реализует все перечисленные протоколы.
- Наличие `READ_TROUBLE_CODES`/`CLEAR_TROUBLE_CODES` подтверждает внутренние operation labels, но не полную доступную пользователю функцию и не точные wire bytes.
- `CONNECTIVITY_TYPE` enum branches не разрешают противоречие между ветвлением enum и фактической принадлежностью SPP/Wi-Fi writer closures.
- Три семейства `SSM2LIB`/`SSM4LIB` нельзя назначить конкретным полям версии библиотеки без прямого producer/consumer edge.
- `OBD_MODE` не имеет обнаруженного immutable values array. Прямую связь `ObdConnectionModeType` с классом enum не считать доказанной.
- `FETCH_MODE` не сопоставлен однозначно с service/PID/request; `STREAM_MODE` не доказывает фактический алгоритм планирования опроса.

## Первичные материалы

- `D:\Progects\REA\rea-work\ReverseAOBD\evidence\enum-metadata-revalidation-2026-12-21.md`
- `D:\Progects\REA\rea-work\ReverseAOBD\evidence\obd-ssm-enum-instance-graph-2026-12-21.txt`
- `D:\Progects\REA\rea-work\ReverseAOBD\evidence\obd-enum-pp-loads-2026-12-21.tsv`
- `D:\Progects\REA\rea-work\ReverseAOBD\evidence\protocol-support-matrix-2026-12-21.md`

Подробные instance refs, CIDs, array refs, pool slots и статусы каждой семьи сохранены в JSON. Предыдущие class-ref/row-index данные из старого enum graph не используются: текущая перепроверка предупреждает о schema drift Jadart.
